package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport.HookDifference;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport.SlowRead;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The observations returned by an authenticated native hook comparison.
 *
 * @param report     the number of hooks that ran, their output differences and the slow reads of their outputs
 * @param failures   the hooks that succeeded in production and failed in the trial
 * @param unfinished the hooks whose output was unfinished
 * @param unapproved staged plugin hooks that lacked verified approval
 */
public record HookComparisonResult(HookReport report, List<String> failures, List<String> unfinished,
	List<String> unapproved)
{
	/**
	 * The most bytes in one comparison response, including captured hook output.
	 */
	public static final int MAXIMUM_BYTES = 16 * 1024 * 1024;
	private static final Set<String> RESULT_FIELDS = Set.of("checked", "differences", "slow_reads",
		"failures", "unfinished", "unapproved");
	private static final Set<String> DIFFERENCE_FIELDS = Set.of("hook", "trial", "session");
	/**
	 * The fields that a stored slow read may have. A report that an earlier build of CAT stored can hold
	 * {@code held_ms}, when the reader took hold of the pipe, which CAT accepts and ignores.
	 */
	private static final Set<String> SLOW_READ_FIELDS = Set.of("hook", "compared", "run", "stream", "limit_ms",
		"held_ms", "exit_ms", "last_output_ms", "end_asked_ms", "end_ms", "ended_by", "waiting_for", "reader_state");

	/**
	 * Creates an immutable comparison result.
	 *
	 * @param report the completed comparison report
	 * @param failures the hooks that fail only in the trial
	 * @param unfinished the hooks whose output was unfinished
	 * @param unapproved plugin hooks that lack verified approval
	 * @throws NullPointerException if an argument or list element is null
	 */
	public HookComparisonResult
	{
		Objects.requireNonNull(report);
		failures = List.copyOf(failures);
		unfinished = List.copyOf(unfinished);
		unapproved = List.copyOf(unapproved);
	}

	/**
	 * Writes only the observations, without native commands, paths or policy fields for the receiver to act on.
	 *
	 * @param json the document mapper
	 * @return the observations document
	 */
	public ObjectNode document(JsonMapper json)
	{
		ObjectNode root = json.createObjectNode().put("checked", report.checked());
		ArrayNode differences = root.putArray("differences");
		for (HookDifference difference : report.differences())
		{
			ObjectNode item = differences.addObject().put("hook", difference.hook());
			difference.trial().forEach(item.putArray("trial")::add);
			difference.session().forEach(item.putArray("session")::add);
		}
		writeSlowReads(root.putArray("slow_reads"), report.slowReads());
		failures.forEach(root.putArray("failures")::add);
		unfinished.forEach(root.putArray("unfinished")::add);
		unapproved.forEach(root.putArray("unapproved")::add);
		return root;
	}

	/**
	 * Validates a complete result from the selected native runner.
	 *
	 * @param root the result document
	 * @return the observations
	 * @throws IOException if any field is missing, unsupported or invalid
	 */
	public static HookComparisonResult parse(JsonNode root) throws IOException
	{
		requireFields(root, RESULT_FIELDS);
		JsonNode checked = root.path("checked");
		JsonNode differences = root.path("differences");
		if (!checked.isInt() || !differences.isArray() || checked.intValue() < differences.size())
			throw new IOException("Invalid checked count or differences in the hook comparison result");
		List<HookDifference> result = new ArrayList<>();
		for (JsonNode item : differences)
		{
			requireFields(item, DIFFERENCE_FIELDS);
			JsonNode hook = item.path("hook");
			if (!hook.isString() || hook.asString().isBlank())
				throw new IOException("A hook comparison difference requires a hook name");
			result.add(new HookDifference(hook.asString(), strings(item.path("trial")), strings(item.path("session"))));
		}
		return new HookComparisonResult(new HookReport(checked.intValue(), result,
			parseSlowReads(root.path("slow_reads"))), strings(root.path("failures")),
			strings(root.path("unfinished")), strings(root.path("unapproved")));
	}

	/**
	 * Writes slow reads of hooks' outputs, as this result and a campaign's stored report hold them. A time is written in
	 * whole milliseconds, and one that never came is left out.
	 *
	 * @param array receives one object for each read
	 * @param reads the reads
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static void writeSlowReads(ArrayNode array, List<SlowRead> reads)
	{
		Objects.requireNonNull(array);
		for (SlowRead slow : reads)
		{
			HookRead read = slow.read();
			ObjectNode item = array.addObject().put("hook", slow.hook()).put("compared", slow.compared()).
				put("run", name(slow.run())).put("stream", name(slow.stream())).put("limit_ms", slow.limit().toMillis());
			item.put("exit_ms", read.exit().toMillis());
			read.lastOutput().ifPresent(time -> item.put("last_output_ms", time.toMillis()));
			read.endAsked().ifPresent(time -> item.put("end_asked_ms", time.toMillis()));
			item.put("end_ms", read.end().toMillis()).put("ended_by", name(read.endedBy()));
			read.waitingFor().ifPresent(waitingFor -> item.put("waiting_for", name(waitingFor)));
			read.readerState().ifPresent(state -> item.put("reader_state", state));
		}
	}

	/**
	 * Reads slow reads that {@link #writeSlowReads(ArrayNode, List)} wrote.
	 *
	 * @param array the value to read
	 * @return the reads
	 * @throws IOException if the value is not an array of slow reads
	 */
	public static List<SlowRead> parseSlowReads(JsonNode array) throws IOException
	{
		if (!array.isArray())
			throw new IOException("Expected a list of slow reads of hook output");
		List<SlowRead> reads = new ArrayList<>();
		for (JsonNode item : array)
			reads.add(parseSlowRead(item));
		return reads;
	}

	/**
	 * Reads the answer for an exact request.
	 *
	 * @param json the response mapper
	 * @param directory the response directory named by the original request
	 * @return the result, or empty while the broker has not answered
	 * @throws IOException if the request failed or an answer cannot be validated
	 */
	public static Optional<HookComparisonResult> read(JsonMapper json, Path directory) throws IOException
	{
		Path file = directory.resolve(WorktreeResponse.FILE_NAME);
		if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS))
			return Optional.empty();
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
			throw new IOException("The hook comparison response is not a regular file");
		JsonNode root;
		try
		{
			root = json.readTree(BoundedInput.readUtf8(file, MAXIMUM_BYTES, "Hook comparison response"));
		}
		catch (JacksonException e)
		{
			throw new IOException("The hook comparison response is not valid JSON", e);
		}
		if (!root.path("format_version").isInt() || root.path("format_version").intValue() != 1 ||
			!directory.getFileName().toString().equals(root.path("id").asString("")))
		{
			throw new IOException("The hook comparison response does not identify the request");
		}
		String status = root.path("status").asString("");
		if (status.equals(WorktreeRequest.REFUSED) || status.equals(WorktreeRequest.FAILED))
		{
			requireFields(root, Set.of("format_version", "id", "status", "reason"));
			if (!root.path("reason").isString())
				throw new IOException("Missing reason for a failed hook comparison");
			throw new IOException(root.path("reason").asString());
		}
		requireFields(root, Set.of("format_version", "id", "status", "result"));
		if (!status.equals(WorktreeRequest.DONE))
			throw new IOException("Invalid hook comparison response status");
		return Optional.of(parse(root.path("result")));
	}

	/**
	 * Publishes the completed comparison after its inputs are released.
	 *
	 * @param json the response mapper
	 * @param id the original request identity
	 * @param directory the response directory
	 * @throws IOException if the response exceeds the bound or cannot be published
	 */
	void write(JsonMapper json, String id, Path directory) throws IOException
	{
		ObjectNode response = json.createObjectNode().put("format_version", 1).put("id", id).
			put("status", WorktreeRequest.DONE);
		response.set("result", document(json));
		if (json.writeValueAsBytes(response).length > MAXIMUM_BYTES)
			throw new IOException("The hook comparison output exceeds the response size limit");
		SessionRequestCli.write(json, directory.resolve(WorktreeResponse.FILE_NAME), response);
	}

	/**
	 * Requires exactly the declared contract fields.
	 *
	 * @param object the object to validate
	 * @param fields the required fields
	 * @throws IOException if the object has different fields
	 */
	private static void requireFields(JsonNode object, Set<String> fields) throws IOException
	{
		if (!object.isObject() || !Set.copyOf(object.propertyNames()).equals(fields))
			throw new IOException("Unexpected fields in a hook comparison response");
	}

	/**
	 * Reads a list of strings without coercion.
	 *
	 * @param array the value to read
	 * @return its text elements
	 * @throws IOException if the value is not an array or contains other types
	 */
	private static List<String> strings(JsonNode array) throws IOException
	{
		if (!array.isArray() || array.valueStream().anyMatch(value -> !value.isString()))
			throw new IOException("Expected a list of text values in the hook comparison result");
		return array.valueStream().map(JsonNode::stringValue).toList();
	}

	/**
	 * Reads one slow read.
	 *
	 * @param item the value to read
	 * @return the read
	 * @throws IOException if a field is missing, unsupported or invalid
	 */
	private static SlowRead parseSlowRead(JsonNode item) throws IOException
	{
		if (!item.isObject() || !SLOW_READ_FIELDS.containsAll(item.propertyNames()))
			throw new IOException("Unexpected fields in a slow read of hook output");
		JsonNode compared = item.path("compared");
		if (!compared.isBoolean())
			throw new IOException("A slow read of hook output must state whether the hook was compared");
		Optional<HookRead.WaitingFor> waitingFor = Optional.empty();
		if (item.has("waiting_for"))
			waitingFor = Optional.of(parseWaitingFor(item));
		Optional<String> readerState = Optional.empty();
		if (item.has("reader_state"))
			readerState = Optional.of(text(item, "reader_state"));
		try
		{
			HookRead read = new HookRead(millis(item, "exit_ms"),
				optionalMillis(item, "last_output_ms"), optionalMillis(item, "end_asked_ms"), millis(item, "end_ms"),
				constant(HookRead.EndedBy.class, item, "ended_by"), waitingFor, readerState);
			return new SlowRead(text(item, "hook"), compared.booleanValue(),
				constant(HookReport.RunKind.class, item, "run"), constant(HookReport.StreamKind.class, item, "stream"),
				millis(item, "limit_ms"), read);
		}
		catch (IllegalArgumentException e)
		{
			throw new IOException("Invalid slow read of hook output", e);
		}
	}

	/**
	 * Reads what the reader of an abandoned read was waiting for.
	 *
	 * @param item the slow read, which has the field {@code waiting_for}
	 * @return what the reader was waiting for
	 * @throws IOException if the field names nothing that a reader waits for
	 */
	private static HookRead.WaitingFor parseWaitingFor(JsonNode item) throws IOException
	{
		// A report that an earlier build of CAT stored can hold "pipe", for a reader that waited in a call for the JDK
		// to finish reading the pipe
		if (text(item, "waiting_for").equals("pipe"))
			return HookRead.WaitingFor.CALL;
		return constant(HookRead.WaitingFor.class, item, "waiting_for");
	}

	/**
	 * Returns the name under which a document holds an enum constant.
	 *
	 * @param value the constant
	 * @return the name
	 */
	private static String name(Enum<?> value)
	{
		return value.name().toLowerCase(Locale.ROOT);
	}

	/**
	 * Reads an enum constant.
	 *
	 * @param <E>   the enum
	 * @param type  the enum's class
	 * @param item  the object that holds the field
	 * @param field the field's name
	 * @return the constant that the field names
	 * @throws IOException if the field names none
	 */
	private static <E extends Enum<E>> E constant(Class<E> type, JsonNode item, String field) throws IOException
	{
		String text = text(item, field);
		for (E value : type.getEnumConstants())
		{
			if (name(value).equals(text))
				return value;
		}
		throw new IOException("Unsupported " + field + " in a slow read of hook output");
	}

	/**
	 * Reads a text field without coercion.
	 *
	 * @param item  the object that holds the field
	 * @param field the field's name
	 * @return the text
	 * @throws IOException if the field is missing or holds no text
	 */
	private static String text(JsonNode item, String field) throws IOException
	{
		JsonNode value = item.path(field);
		if (!value.isString())
			throw new IOException("Expected text in " + field + " of a slow read of hook output");
		return value.stringValue();
	}

	/**
	 * Reads a time in whole milliseconds.
	 *
	 * @param item  the object that holds the field
	 * @param field the field's name
	 * @return the time
	 * @throws IOException if the field is missing or holds no whole number
	 */
	private static Duration millis(JsonNode item, String field) throws IOException
	{
		JsonNode value = item.path(field);
		if (!value.isIntegralNumber() || !value.canConvertToLong())
			throw new IOException("Expected milliseconds in " + field + " of a slow read of hook output");
		return Duration.ofMillis(value.longValue());
	}

	/**
	 * Reads a time that is left out if it never came.
	 *
	 * @param item  the object that may hold the field
	 * @param field the field's name
	 * @return the time, or empty if the object has no such field
	 * @throws IOException if the field holds no whole number
	 */
	private static Optional<Duration> optionalMillis(JsonNode item, String field) throws IOException
	{
		if (!item.has(field))
			return Optional.empty();
		return Optional.of(millis(item, field));
	}
}
