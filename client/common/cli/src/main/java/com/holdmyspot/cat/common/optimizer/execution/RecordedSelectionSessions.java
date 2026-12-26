package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Records each completed session of evaluator selection as soon as it ends, so that a command that runs again after it
 * stopped replays the recorded sessions and pays for none of them twice, as long as nothing that the session saw has
 * changed.
 * <p>
 * The sessions of a {@link #series(String, int) series} are recorded in a directory of their own, so the sessions that
 * a series holds are those that completed in any run that used the same directory, and a full series still reads them.
 * Whether a series was full at a point of the selection's work is recorded there too, so a run that reaches the point
 * again does not count the sessions that completed after it.
 * <p>
 * A session is read again only when every input that its model sees is identical. A request is identified by its role,
 * working directory, turns, model, effort and tool output limit, by the content of every file and directory that the
 * session may read ({@link SessionRequest#readOnly()}), and by how many identical requests this instance ran before it.
 * The location of a file that the session may read is not an input: CAT stages that evidence in a directory whose name
 * is random and different in each run, so a turn names it, and the key names it by its position among the evidence
 * instead. A request that differs in any other input, such as the assertion, the rubric, the prompt, the model or the
 * content of an evidence file, has another identity and runs again; its old record stays in the directory and is never
 * read for it. Only a completed session is recorded: a session that was refused, rate limited, interrupted or failed
 * has no result worth keeping, so it runs again.
 * <p>
 * {@link #reserve(SessionRequest) Reserving} a session places it among the identical requests at that call, so a
 * caller that reserves sessions in a fixed order finds the same session for each place however fast they run. A
 * session that {@link Reserved#again() asks again} after CAT refused an answer is recorded next to the session that it
 * follows, under that record's name with {@code .again} before its extension, and takes no place among the identical
 * requests, so asking again moves no other session's record.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class RecordedSelectionSessions implements SelectionSessions
{
	private static final int FORMAT_VERSION = 1;
	private final JsonMapper json;
	private final FileReplacer replacer;
	private final Path directory;
	private final SelectionSessions delegate;
	private final Map<Path, Integer> occurrences = new ConcurrentHashMap<>();

	/**
	 * Creates the recorder.
	 *
	 * @param json     the JSON mapper
	 * @param replacer replaces a file with its new version
	 * @param directory the directory that holds the recorded sessions; it is created when the first session is
	 *                  recorded
	 * @param delegate runs the sessions that are not recorded
	 * @throws NullPointerException if any argument is null
	 */
	public RecordedSelectionSessions(JsonMapper json, FileReplacer replacer, Path directory, SelectionSessions delegate)
	{
		requireThat(json, "json").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(directory, "directory").isNotNull();
		requireThat(delegate, "delegate").isNotNull();
		this.json = json;
		this.replacer = replacer;
		this.directory = directory;
		this.delegate = delegate;
	}

	@Override
	public SessionResult run(SessionRequest request) throws IOException, InterruptedException
	{
		return reserve(request).run();
	}

	@Override
	public Reserved reserve(SessionRequest request) throws IOException
	{
		requireThat(request, "request").isNotNull();
		return placed(request, place(directory, key(request)));
	}

	@Override
	public Series series(String name, int maximum)
	{
		requireThat(name, "name").isNotBlank();
		requireThat(maximum, "maximum").isNotNegative();
		Path folder = directory.resolve("series-" + Sha256.of(name.getBytes(StandardCharsets.UTF_8)).hex());
		return new Series()
		{
			@Override
			public boolean wasFull(String point) throws IOException
			{
				requireThat(point, "point").isNotBlank();
				Path place = place(folder, Sha256.of(point.getBytes(StandardCharsets.UTF_8)).hex());
				Path answer = place.resolveSibling(place.getFileName() + ".full");
				if (Files.isRegularFile(answer))
					return Boolean.parseBoolean(Files.readString(answer, StandardCharsets.UTF_8));
				boolean full = recordedSessions(folder) >= maximum;
				writeFile(answer, Boolean.toString(full));
				return full;
			}

			@Override
			public Optional<Reserved> reserve(SessionRequest request) throws IOException
			{
				requireThat(request, "request").isNotNull();
				Path place = place(folder, key(request));
				if (Files.notExists(record(place)) && recordedSessions(folder) >= maximum)
					return Optional.empty();
				return Optional.of(placed(request, place));
			}
		};
	}

	/**
	 * Places a session among the identical requests of a directory, or a point of the selection's work among the
	 * identical points of a series.
	 *
	 * @param folder   the directory that keeps the records
	 * @param identity the identity of the request or of the point
	 * @return the place: the path of its records, without their extension
	 */
	private Path place(Path folder, String identity)
	{
		Path identical = folder.resolve(identity);
		int occurrence = occurrences.merge(identical, 1, Integer::sum) - 1;
		return identical.resolveSibling(identical.getFileName() + "-" + occurrence);
	}

	/**
	 * Returns the file that records the session of a place.
	 *
	 * @param place the session's place
	 * @return the file
	 */
	private static Path record(Path place)
	{
		return place.resolveSibling(place.getFileName() + ".json");
	}

	/**
	 * Returns the session of a place.
	 *
	 * @param request the session's request
	 * @param place   the session's place
	 * @return the session
	 */
	private Reserved placed(SessionRequest request, Path place)
	{
		return recorded(request, record(place), place.resolveSibling(place.getFileName() + ".again.json"));
	}

	/**
	 * Returns the number of sessions that a directory records, without those that asked a session's request again.
	 *
	 * @param folder the directory, which may not exist
	 * @return the number
	 * @throws IOException if the directory cannot be listed
	 */
	private static int recordedSessions(Path folder) throws IOException
	{
		if (Files.notExists(folder))
			return 0;
		try (Stream<Path> files = Files.list(folder))
		{
			return (int) files.map(file -> file.getFileName().toString()).
				filter(name -> name.endsWith(".json") && !name.endsWith(".again.json")).
				count();
		}
	}

	/**
	 * Returns a session that is recorded in a file.
	 *
	 * @param request the session's request
	 * @param file    the file that records the session
	 * @param again   the file that records the session that asks again, or {@code null} if a session that asks again
	 *                is this session
	 * @return the session
	 */
	private Reserved recorded(SessionRequest request, Path file, Path again)
	{
		return new Reserved()
		{
			@Override
			public SessionResult run() throws IOException, InterruptedException
			{
				if (Files.isRegularFile(file))
					return read(file);
				SessionResult result = delegate.run(request);
				if (result instanceof SessionResult.Completed completed)
					write(file, completed);
				return result;
			}

			@Override
			public Optional<Path> record()
			{
				return Optional.of(file);
			}

			@Override
			public Reserved again()
			{
				if (again == null)
					return this;
				return recorded(request, again, null);
			}
		};
	}

	/**
	 * Returns the identity of a request.
	 *
	 * @param request the request
	 * @return the identity
	 * @throws IOException if the request cannot be serialized or an evidence file cannot be read
	 */
	private String key(SessionRequest request) throws IOException
	{
		List<Path> locations = locations(request);
		ObjectNode node = json.createObjectNode();
		node.put("role", request.role().name());
		node.put("source", request.source().toString());
		ArrayNode turns = node.putArray("turns");
		for (String turn : request.turns())
			turns.add(withoutLocations(turn, locations));
		node.put("model", request.profile().model());
		node.put("effort", request.profile().effort());
		node.put("tool_output_token_limit", request.profile().toolOutputTokenLimit());
		ArrayNode evidence = node.putArray("evidence");
		for (Path readable : request.readOnly())
			evidence.add(digest(readable));
		// The schema constrains the answer, so a session recorded without it, or with another, is a different session;
		// a request without one keeps the identity that it had before requests carried schemas
		request.answerSchema().ifPresent(schema -> node.put("answer_schema", schema));
		return Sha256.of(json.writeValueAsString(node).getBytes(StandardCharsets.UTF_8)).hex();
	}

	/**
	 * Returns the places where a request keeps the evidence that its session may read, in a fixed order: the paths that
	 * the session may read, then the transcript and the effects that the prompt names.
	 *
	 * @param request the request
	 * @return the places, without duplicates
	 */
	static List<Path> locations(SessionRequest request)
	{
		Set<Path> locations = new LinkedHashSet<>(request.readOnly());
		request.evidencePrompt().ifPresent(prompt ->
		{
			locations.add(prompt.transcript());
			locations.add(prompt.effects());
		});
		return new ArrayList<>(locations);
	}

	/**
	 * Replaces the place of each piece of evidence in a turn with a label that does not depend on where the evidence is,
	 * so that two turns that differ only in where CAT staged the evidence are equal. Both the path as it was given and
	 * its absolute, normalized form are replaced, because a prompt names a file that it cannot show by its absolute path.
	 *
	 * @param turn      the turn
	 * @param locations the places, in a fixed order
	 * @return the turn
	 */
	static String withoutLocations(String turn, List<Path> locations)
	{
		Map<String, String> labels = new HashMap<>();
		for (int i = 0; i < locations.size(); ++i)
		{
			Path location = locations.get(i);
			String label = "evidence-location-" + i;
			labels.putIfAbsent(location.toString(), label);
			labels.putIfAbsent(location.toAbsolutePath().normalize().toString(), label);
		}
		// A place that contains another place is replaced first, so that the inner place is not left half replaced
		List<String> places = new ArrayList<>(labels.keySet());
		places.sort(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));
		String result = turn;
		for (String place : places)
			result = result.replace(place, labels.get(place));
		return result;
	}

	/**
	 * Returns the digest of what a session may read at a path.
	 *
	 * @param path the file or directory
	 * @return the digest of the file's content, of the directory's files with their paths below it, content and modes,
	 *         or {@code absent} if the path does not exist
	 * @throws IOException if a file cannot be read
	 */
	private static String digest(Path path) throws IOException
	{
		if (Files.isDirectory(path))
			return InventoryScanner.scan(path, Set.of()).identity().hex();
		if (Files.isRegularFile(path))
			return Sha256.of(Files.readAllBytes(path)).hex();
		return "absent";
	}

	/**
	 * Records a completed session.
	 *
	 * @param file      the record's file
	 * @param completed the result
	 * @throws IOException if the file cannot be written
	 */
	private void write(Path file, SessionResult.Completed completed) throws IOException
	{
		ObjectNode node = json.createObjectNode();
		node.put("format_version", FORMAT_VERSION);
		node.put("transcript", completed.transcript().toString());
		ArrayNode responses = node.putArray("responses");
		for (List<String> turn : completed.responses())
		{
			ArrayNode messages = responses.addArray();
			for (String message : turn)
				messages.add(message);
		}
		node.put("effects", completed.effects().toString());
		node.put("initial_project", completed.initialProject().toString());
		node.put("model", completed.model());
		node.put("reasoning", completed.reasoning());
		TokenUsage usage = completed.usage();
		if (usage != null)
		{
			node.putObject("usage").put("input", usage.input()).put("cached_input", usage.cachedInput()).
				put("output", usage.output()).put("reasoning_output", usage.reasoningOutput());
		}
		ArrayNode windows = node.putArray("windows");
		for (RateLimitWindow window : completed.windows())
			windows.addObject().put("utilization", window.utilization()).put("resets_at", window.resetsAt().toString());
		node.put("prompt_sources", completed.promptSources());
		ArrayNode calls = node.putArray("tool_calls");
		for (ToolCall call : completed.toolCalls())
		{
			ObjectNode callNode = calls.addObject();
			callNode.put("tool", call.tool());
			callNode.put("command", call.command());
			if (call.exitStatus() != null)
				callNode.put("exit_status", call.exitStatus());
		}
		node.put("requested_turns", completed.requestedTurns());
		node.put("ended_early", completed.endedEarly());
		node.put("timed_out", completed.timedOut());
		ObjectNode settled = node.putObject("settled_assertions");
		for (Map.Entry<String, Integer> entry : new TreeMap<>(completed.settledAssertions()).entrySet())
			settled.put(entry.getKey(), entry.getValue());
		writeFile(file, json.writerWithDefaultPrettyPrinter().writeValueAsString(node));
	}

	/**
	 * Writes a file of the record, so that no reader sees a part of it.
	 *
	 * @param file    the file
	 * @param content the file's content
	 * @throws IOException if the file cannot be written
	 */
	private void writeFile(Path file, String content) throws IOException
	{
		Files.createDirectories(file.getParent());
		Path temporary = file.resolveSibling(file.getFileName() + "." + UUID.randomUUID() + ".tmp");
		Files.writeString(temporary, content, StandardCharsets.UTF_8);
		replacer.replace(temporary, file);
	}

	/**
	 * Reads a recorded session.
	 *
	 * @param file the record's file
	 * @return the result
	 * @throws IOException if the file cannot be read or is not a record of this version
	 */
	private SessionResult.Completed read(Path file) throws IOException
	{
		JsonNode node = json.readTree(Files.readString(file, StandardCharsets.UTF_8));
		if (node.path("format_version").asInt() != FORMAT_VERSION)
			throw new IOException(file + " is not a recorded session of this version");
		List<List<String>> responses = new ArrayList<>();
		for (JsonNode turn : node.path("responses"))
		{
			List<String> messages = new ArrayList<>();
			for (JsonNode message : turn)
				messages.add(message.asString());
			responses.add(messages);
		}
		TokenUsage usage = null;
		JsonNode usageNode = node.path("usage");
		if (usageNode.isObject())
		{
			usage = new TokenUsage(usageNode.path("input").asLong(), usageNode.path("cached_input").asLong(),
				usageNode.path("output").asLong(), usageNode.path("reasoning_output").asLong());
		}
		List<RateLimitWindow> windows = new ArrayList<>();
		for (JsonNode window : node.path("windows"))
		{
			windows.add(new RateLimitWindow(window.path("utilization").asDouble(),
				Instant.parse(window.path("resets_at").asString())));
		}
		List<ToolCall> calls = new ArrayList<>();
		for (JsonNode call : node.path("tool_calls"))
		{
			Integer exitStatus = null;
			if (call.has("exit_status"))
				exitStatus = call.path("exit_status").asInt();
			calls.add(new ToolCall(call.path("tool").asString(), text(call, "command"), exitStatus));
		}
		Map<String, Integer> settled = new HashMap<>();
		for (Map.Entry<String, JsonNode> entry : node.path("settled_assertions").properties())
			settled.put(entry.getKey(), entry.getValue().asInt());
		return new SessionResult.Completed(Path.of(node.path("transcript").asString()), responses,
			Path.of(node.path("effects").asString()), Path.of(node.path("initial_project").asString()),
			text(node, "model"), text(node, "reasoning"), usage, windows, node.path("prompt_sources").asString(), calls,
			node.path("requested_turns").asInt(), node.path("ended_early").asBoolean(), settled,
			node.path("timed_out").asBoolean(false));
	}

	/**
	 * Returns an optional text field.
	 *
	 * @param node the object
	 * @param name the field's name
	 * @return the text, or {@code null} if the field is missing or null
	 */
	private static String text(JsonNode node, String name)
	{
		JsonNode field = node.path(name);
		if (field.isNull() || field.isMissingNode())
			return null;
		return field.asString();
	}
}
