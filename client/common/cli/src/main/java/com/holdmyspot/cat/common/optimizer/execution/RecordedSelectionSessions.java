package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Records each completed session of evaluator selection as soon as it ends, so that a command that runs again after it
 * stopped replays the recorded sessions and pays for none of them twice.
 * <p>
 * A request is identified by its role, working directory, turns and profile, and by how many identical requests this
 * instance ran before it. A selection that runs the same steps in the same order therefore finds each of its earlier
 * sessions. Only a completed session is recorded: a session that was refused, rate limited, interrupted or failed has
 * no result worth keeping, so it runs again.
 * <p>
 * {@link #reserve(SessionRequest) Reserving} a session places it among the identical requests at that call, so a
 * caller that reserves sessions in a fixed order finds the same session for each place however fast they run.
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
	private final Map<String, Integer> occurrences = new ConcurrentHashMap<>();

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
		String key = key(request);
		int occurrence = occurrences.merge(key, 1, Integer::sum) - 1;
		Path file = directory.resolve(key + "-" + occurrence + ".json");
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
		};
	}

	/**
	 * Returns the identity of a request.
	 *
	 * @param request the request
	 * @return the identity
	 * @throws IOException if the request cannot be serialized
	 */
	private String key(SessionRequest request) throws IOException
	{
		ObjectNode node = json.createObjectNode();
		node.put("role", request.role().name());
		node.put("source", request.source().toString());
		ArrayNode turns = node.putArray("turns");
		for (String turn : request.turns())
			turns.add(turn);
		node.put("model", request.profile().model());
		node.put("effort", request.profile().effort());
		return Sha256.of(json.writeValueAsString(node).getBytes(StandardCharsets.UTF_8)).hex();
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
		Files.createDirectories(directory);
		Path temporary = file.resolveSibling(file.getFileName() + "." + UUID.randomUUID() + ".tmp");
		Files.writeString(temporary, json.writerWithDefaultPrettyPrinter().writeValueAsString(node),
			StandardCharsets.UTF_8);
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
