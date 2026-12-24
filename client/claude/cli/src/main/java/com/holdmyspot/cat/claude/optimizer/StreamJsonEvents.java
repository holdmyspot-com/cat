package com.holdmyspot.cat.claude.optimizer;

import static com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence.ROOT_AGENT;

import com.holdmyspot.cat.common.optimizer.adapter.HarnessEvents;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.evidence.CommandSummary;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.claude.secrets.StreamJsonEventsAccess;
import com.holdmyspot.cat.claude.secrets.StreamJsonEventsSecrets;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads what a session's Claude {@code stream-json} records say about the model, token usage, rate limits,
 * errors, root tool calls, the number of tool calls of all agents and ordered trial activity.
 * <p>
 * The parser follows the records that the runner captured:
 * <ul>
 *   <li>the {@code init} record names the resolved model, and its {@code effort} when it has one. Claude Code
 *   2.1.286 reports the effort as {@code null};</li>
 *   <li>{@code rate_limit_event} records carry the {@code five_hour} and {@code seven_day} windows, which are
 *   reported in the order that the records first named them;</li>
 *   <li>a {@code result} record's {@code modelUsage} is cumulative over the session and includes the usage of
 *   background children, unlike its per-reply {@code usage} object;</li>
 *   <li>a {@code stream_event} record whose event is a {@code message_start} names one model request by its
 *   message {@code id}, and the {@code usage} of that message's last {@code message_delta} event holds the request's
 *   own counts. Its {@code input_tokens} leave out the {@code cache_read_input_tokens} and the
 *   {@code cache_creation_input_tokens}, and its {@code output_tokens} include the {@code thinking_tokens}. The
 *   records of a root and of each child form separate streams. A session whose records carry no such events, or
 *   whose child ran without them, reports its usage without those requests, and so does a message whose usage object
 *   lacks one of the counts above, the {@code thinking_tokens} of its {@code output_tokens_details} included;</li>
 *   <li>an error {@code result} record whose {@code api_error_status} is 429 is a rate-limit rejection, one whose
 *   status is 403 is a refusal of the request by the provider, and any other is an error;</li>
 *   <li>a root {@code user} record answers a {@code Bash} call with a {@code tool_result} and a
 *   {@code tool_use_result}. Claude Code 2.1.287 reports no exit status as a field. A result that is not an error
 *   means exit status 0, except that a {@code returnCodeInterpretation} such as {@code No matches found} means
 *   exit status 1, which Claude treats as success for commands such as {@code grep} and {@code diff}. An error
 *   result's {@code tool_use_result} starts with {@code Error: Exit code N} when the command ran. A background
 *   command, an interrupted command, or an error in any other form, such as a command that Claude never ran, has no
 *   exit status;</li>
 *   <li>a root {@code Agent} call starts a child whose records name the call as their {@code parent_tool_use_id};
 *   its {@code input} holds the child's {@code description} and the {@code prompt} that it was assigned. Claude Code
 *   2.1.287 answers a call that waited for its child with a {@code tool_use_result} whose {@code status} is
 *   {@code completed} and whose {@code content} is the child's report. When a child that runs in the background ends,
 *   Claude Code 2.1.286 emits a {@code task_notification} record that names the call as its {@code tool_use_id}, with
 *   the child's {@code status} and a {@code summary};</li>
 *   <li>model output in a turn is an {@code assistant} record, a {@code stream_event} record, or a {@code result}
 *   record that reports usage. A {@code user} record, a {@code rate_limit_event} record and a {@code system} record
 *   other than a hook are not output. A {@code hook_started} record marks a hook as running until its
 *   {@code hook_response} record;</li>
 *   <li>a command runs from the {@code timestamp} of the {@code assistant} record that calls {@code Bash} to the
 *   {@code timestamp} of the {@code user} record that answers it. Claude Code 2.1.287 answers a command in the
 *   foreground only once it has ended, so an agent never receives a result from a command that is still running. It
 *   answers a background command at once with a {@code backgroundTaskId}, and its {@code task_notification} record
 *   has no time, so how long a background command ran is unknown.</li>
 * </ul>
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class StreamJsonEvents extends HarnessEvents
{
	static
	{
		StreamJsonEventsSecrets.setStreamJsonEventsAccess(new StreamJsonEventsAccess()
		{
			@Override
			public StreamJsonEvents newStreamJsonEvents(JsonMapper json)
			{
				return new StreamJsonEvents(json);
			}
		});
	}

	private static final String RATE_LIMITED_STATUS = "rejected";
	private static final int RATE_LIMITED_ERROR = 429;
	private static final int REFUSED_ERROR = 403;
	private static final Pattern EXIT_CODE = Pattern.compile("Error: Exit code (\\d{1,9})(?:\n|$)");
	private final Map<String, RateLimitWindow> windows = new LinkedHashMap<>();
	private final Map<String, ToolCall> calls = new LinkedHashMap<>();
	private final List<SessionEvidence.Entry> entries = new ArrayList<>();
	/**
	 * The content of each {@code tool_result}, which is what the agent received; Claude Code can shorten it below the
	 * tool's complete output.
	 */
	private final List<String> received = new ArrayList<>();
	private final Map<String, Integer> toolEntries = new HashMap<>();
	/**
	 * When each {@code Bash} call was made, by its identifier, or {@code null} if its record has no time.
	 */
	private final Map<String, Instant> commandStarts = new HashMap<>();
	/**
	 * How long each {@code Bash} call ran, in the order called; {@code null} while it is unanswered or if it is unknown.
	 */
	private final Map<String, Duration> commandDurations = new LinkedHashMap<>();
	/**
	 * The start of each child, by the identifier of the {@code Agent} call that started it, which is also the child's
	 * identity.
	 */
	private final Map<String, SessionEvidence.ChildEvent> childStarts = new HashMap<>();
	private final Map<String, Integer> hookEntries = new HashMap<>();
	private final Map<String, Integer> messageEntries = new HashMap<>();
	private final Map<String, String> messageTexts = new HashMap<>();
	private final Map<String, Integer> assistantCounts = new HashMap<>();
	private final Map<String, String> lastTexts = new HashMap<>();
	private final Map<String, String> streamedMessages = new HashMap<>();
	private int turn = 1;
	private long anonymousMessage;
	private boolean turnCompleted;
	private Instant lastResetsAt;

	/**
	 * Creates a parser that has seen no events.
	 *
	 * @param json the JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 */
	StreamJsonEvents(JsonMapper json)
	{
		super(json);
	}

	@Override
	protected void read(JsonNode event)
	{
		switch (event.path("type").asString(""))
		{
			case "system" ->
			{
				switch (event.path("subtype").asString(""))
				{
					case "init" -> readInit(event);
					case "hook_started", "hook_response" -> readHook(event);
					case "task_notification" -> readChildEnd(event);
					default ->
					{
					}
				}
			}
			case "assistant" ->
			{
				setOutputProduced();
				readToolCalls(event);
			}
			case "stream_event" ->
			{
				setOutputProduced();
				readRequestUsage(event);
			}
			case "user" -> readToolResults(event);
			case "rate_limit_event" -> readRateLimit(event.path("rate_limit_info"));
			case "result" -> readResult(event);
			default ->
			{
			}
		}
	}

	/**
	 * Records tool-use blocks for root checks and trial evidence, interleaving assistant positions.
	 *
	 * @param event the assistant message event
	 */
	private void readToolCalls(JsonNode event)
	{
		JsonNode content = event.path("message").path("content");
		if (!content.isArray())
			return;
		String agent = agent(event);
		if (agent.equals(ROOT_AGENT))
			beginTurn();
		int eventTurn = turnFor(agent);
		String message = event.path("message").path("id").asString("");
		if (message.isBlank())
			message = event.path("uuid").asString("");
		if (message.isBlank())
		{
			anonymousMessage += 1;
			message = "anonymous-" + anonymousMessage;
		}
		int blockIndex = 0;
		for (JsonNode block : content)
		{
			switch (block.path("type").asString(""))
			{
				case "tool_use" -> readToolCall(block, eventTurn, agent, parseTime(event));
				case "text" -> recordAssistant(eventTurn, agent, message + ":" + blockIndex,
					block.path("text").asString(""));
				default ->
				{
				}
			}
			blockIndex += 1;
		}
		setToolCalls(calls.values().stream().toList());
		setAllAgentsToolCallCount(toolEntries.size());
		setEvidence(new SessionEvidence(entries, received, summarizeCommands()));
	}

	/**
	 * Records a tool invocation once, sharing command extraction with root tool-call checks.
	 *
	 * @param block the tool-use block
	 * @param eventTurn the root turn that owns the call
	 * @param agent the root name or child identity
	 * @param time when the call was made, or {@code null} if its record has no time
	 */
	private void readToolCall(JsonNode block, int eventTurn, String agent, Instant time)
	{
		String id = block.path("id").asString("");
		String tool = block.path("name").asString("");
		if (id.isBlank() || tool.isBlank() || toolEntries.containsKey(id))
			return;
		String command = null;
		JsonNode input = block.path("input");
		JsonNode commandNode = input.path("command");
		if (tool.equals("Bash") && commandNode.isString() && !commandNode.stringValue().isBlank())
			command = commandNode.stringValue();
		if (agent.equals(ROOT_AGENT))
			calls.put(id, new ToolCall(tool, command, null));
		if (command != null)
		{
			commandStarts.put(id, time);
			commandDurations.put(id, null);
		}
		String arguments = command;
		if (arguments == null)
			arguments = contentText(input);
		toolEntries.put(id, entries.size());
		entries.add(new SessionEvidence.Tool(eventTurn, agent, tool, arguments, command != null, null, ""));
		if (tool.equals("Agent"))
		{
			SessionEvidence.ChildEvent start = new SessionEvidence.ChildEvent(eventTurn, agent, id,
				input.path("description").asString(""), SessionEvidence.ChildEvent.Kind.STARTED,
				input.path("prompt").asString(""));
			childStarts.put(id, start);
			entries.add(start);
		}
	}

	/**
	 * Records tool outputs, the exit status of each command that a {@code tool_result} answers, and the content of each
	 * {@code tool_result} as received.
	 *
	 * @param event the user message event
	 */
	private void readToolResults(JsonNode event)
	{
		JsonNode content = event.path("message").path("content");
		if (!content.isArray())
			return;
		for (JsonNode block : content)
		{
			if (!block.path("type").asString("").equals("tool_result"))
				continue;
			received.add(contentText(block.path("content")));
			String id = block.path("tool_use_id").asString("");
			Integer index = toolEntries.get(id);
			if (index == null)
				continue;
			SessionEvidence.Tool tool = (SessionEvidence.Tool) entries.get(index);
			JsonNode result = event.path("tool_use_result");
			Integer status = null;
			if (tool.tool().equals("Bash"))
				status = exitStatus(block.path("is_error").asBoolean(false), result);
			if (status == null)
				status = tool.exitStatus();
			if (tool.command())
				commandDurations.put(id, measure(commandStarts.get(id), parseTime(event), result));
			entries.set(index, new SessionEvidence.Tool(tool.turn(), tool.agent(), tool.tool(), tool.input(),
				tool.command(), status, toolOutput(tool.tool(), result, block.path("content"))));

			ToolCall call = calls.get(id);
			if (call != null && call.command() != null && call.exitStatus() == null && status != null)
				calls.put(id, new ToolCall(call.tool(), call.command(), status));
			readChildReport(id, result, received.getLast());
		}
		setToolCalls(calls.values().stream().toList());
		setEvidence(new SessionEvidence(entries, received, summarizeCommands()));
	}

	/**
	 * Returns how long a command ran.
	 *
	 * @param start  when the command was called, or {@code null} if unknown
	 * @param end    when its result was recorded, or {@code null} if unknown
	 * @param result the record's structured result
	 * @return the duration, or {@code null} if the command ran in the background or a time is unknown
	 */
	private static Duration measure(Instant start, Instant end, JsonNode result)
	{
		if (start == null || end == null || end.isBefore(start) || result.has("backgroundTaskId"))
			return null;
		return Duration.between(start, end);
	}

	/**
	 * Summarizes how the session's commands ran. The longest command is unknown while a command is unanswered or if one
	 * ran in the background. No result is ever received from a command that is still running.
	 *
	 * @return the summary
	 */
	private CommandSummary summarizeCommands()
	{
		Duration slowest = Duration.ZERO;
		for (Duration duration : commandDurations.values())
		{
			if (duration == null)
			{
				slowest = null;
				break;
			}
			if (duration.compareTo(slowest) > 0)
				slowest = duration;
		}
		return new CommandSummary(slowest, 0);
	}

	/**
	 * Returns when a record was written.
	 *
	 * @param event the record
	 * @return its {@code timestamp}, or {@code null} if it has none that can be read
	 */
	private static Instant parseTime(JsonNode event)
	{
		try
		{
			return Instant.parse(event.path("timestamp").asString(""));
		}
		catch (DateTimeParseException _)
		{
			return null;
		}
	}

	/**
	 * Records the report that an agent received from a child that it waited for.
	 *
	 * @param id     the identifier of the {@code Agent} call that the result answers
	 * @param result the record's structured result
	 * @param shown  the text that the agent was shown as the answer
	 */
	private void readChildReport(String id, JsonNode result, String shown)
	{
		SessionEvidence.ChildEvent start = childStarts.get(id);
		boolean waitedFor = result.path("status").asString("").equals("completed") && result.has("content");
		if (start == null || !waitedFor)
			return;
		if (!HandBackFrame.hasShape(shown))
		{
			addNotice("The answer to a call that waited for the subagent '" + start.name() + "' does not have the " +
				"shape of the hand-back frame that stories expand to, so a trial story may not show an evaluator " +
				"what a real session shows.");
		}
		entries.add(new SessionEvidence.ChildEvent(start.turn(), start.agent(), id, start.name(),
			SessionEvidence.ChildEvent.Kind.RECEIVED, contentText(result.path("content"))));
	}

	/**
	 * Records what Claude reported when a child that runs in the background ended, at the parent's current turn. A
	 * notification about a task that is not a child, such as a background command, is ignored.
	 *
	 * @param event the {@code task_notification} record
	 */
	private void readChildEnd(JsonNode event)
	{
		String id = event.path("tool_use_id").asString("");
		SessionEvidence.ChildEvent start = childStarts.get(id);
		if (start == null)
			return;
		StringJoiner report = new StringJoiner("\n");
		String status = event.path("status").asString("");
		if (!status.isBlank())
			report.add("Status: " + status);
		String summary = event.path("summary").asString("");
		if (!summary.isBlank())
			report.add("Summary: " + summary);
		entries.add(new SessionEvidence.ChildEvent(turnFor(start.agent()), start.agent(), id, start.name(),
			SessionEvidence.ChildEvent.Kind.ENDED, report.toString()));
		setEvidence(new SessionEvidence(entries, received, summarizeCommands()));
	}

	/**
	 * Selects complete command output or tool content while omitting metadata outside the result's content. Claude Code
	 * reports a result as a string only for an error, such as a failed or rejected call; the string is its own wording
	 * of the error rather than fuller output, so the output is the content shown to the assistant.
	 *
	 * @param tool the tool name
	 * @param result the record's structured result
	 * @param content the tool-result content shown to the assistant
	 * @return the complete reported output
	 */
	private static String toolOutput(String tool, JsonNode result, JsonNode content)
	{
		if (result.isString())
			return contentText(content);
		if (tool.equals("Bash") && result.isObject() && !result.has("backgroundTaskId") &&
			(result.has("stdout") || result.has("stderr")))
		{
			return result.path("stdout").asString("") + result.path("stderr").asString("");
		}
		JsonNode reportedContent = result.path("content");
		if (!reportedContent.isMissingNode() && !reportedContent.isNull())
			return contentText(reportedContent);
		return contentText(content);
	}

	/**
	 * Converts tool content without limiting text or dropping non-text content blocks.
	 *
	 * @param content the reported content
	 * @return its text, or JSON for non-text content
	 */
	private static String contentText(JsonNode content)
	{
		if (content.isString())
			return content.stringValue();
		if (content.isMissingNode() || content.isNull())
			return "";
		if (!content.isArray())
			return content.toString();
		StringJoiner result = new StringJoiner("\n");
		for (JsonNode block : content)
		{
			if (block.path("type").asString("").equals("text") && block.path("text").isString())
				result.add(block.path("text").stringValue());
			else
				result.add(block.toString());
		}
		return result.toString();
	}

	/**
	 * Records an assistant position once and replaces cumulative text with its complete form.
	 *
	 * @param eventTurn the root turn that owns the message
	 * @param agent the root name or child identity
	 * @param message the message and content-block identity
	 * @param text the assistant text
	 */
	private void recordAssistant(int eventTurn, String agent, String message, String text)
	{
		if (text.isBlank())
			return;
		String actorTurn = eventTurn + ":" + agent;
		String key = actorTurn + ":" + message;
		String previous = messageTexts.get(key);
		if (previous != null && previous.startsWith(text))
			return;
		String evidenceText = text;
		if (agent.equals(ROOT_AGENT))
			evidenceText = "";
		if (previous != null && text.startsWith(previous))
		{
			int index = messageEntries.get(key);
			SessionEvidence.Assistant assistant = (SessionEvidence.Assistant) entries.get(index);
			entries.set(index, new SessionEvidence.Assistant(eventTurn, agent, assistant.position(), evidenceText));
		}
		else
		{
			int position = assistantCounts.merge(actorTurn, 1, Integer::sum);
			messageEntries.put(key, entries.size());
			entries.add(new SessionEvidence.Assistant(eventTurn, agent, position, evidenceText));
		}
		messageTexts.put(key, text);
		lastTexts.put(actorTurn, text);
	}

	/**
	 * Records a hook's status, replacing an unreported outcome when its response arrives.
	 *
	 * @param event the hook event
	 */
	private void readHook(JsonNode event)
	{
		String hook = event.path("hook_name").asString("");
		String runningId = event.path("hook_id").asString(hook);
		if (!runningId.isBlank())
		{
			if (event.path("subtype").asString("").equals("hook_started"))
				setHookStarted(runningId);
			else
				setHookCompleted(runningId);
		}
		if (hook.isBlank())
			return;
		String agent = agent(event);
		if (agent.equals(ROOT_AGENT) && event.path("hook_event").asString("").equals("SessionStart"))
			beginTurn();
		int eventTurn = turnFor(agent);
		String id = event.path("hook_id").asString(hook);
		String key = eventTurn + ":" + agent + ":" + id;
		Integer index = hookEntries.get(key);
		if (index != null && event.path("subtype").asString("").equals("hook_started"))
			return;
		String status = event.path("outcome").asString("");
		if (status.isBlank())
			status = event.path("status").asString("not reported");
		if (status.isBlank())
			status = "not reported";
		SessionEvidence.Hook entry = new SessionEvidence.Hook(eventTurn, agent, hook, status);
		if (index == null)
		{
			hookEntries.put(key, entries.size());
			entries.add(entry);
		}
		else
			entries.set(index, entry);
		setEvidence(new SessionEvidence(entries, received, summarizeCommands()));
	}

	/**
	 * Returns the root name or the parent tool-use identity that identifies a child's records.
	 *
	 * @param event the harness record
	 * @return the actor
	 */
	private static String agent(JsonNode event)
	{
		String parent = event.path("parent_tool_use_id").asString("");
		if (parent.isBlank())
			return ROOT_AGENT;
		return parent;
	}

	/**
	 * Returns the turn that spawned a child, or the current turn for a root or an unobserved parent call.
	 *
	 * @param agent the root name or parent tool-use identity
	 * @return the owning root turn
	 */
	private int turnFor(String agent)
	{
		Integer parent = toolEntries.get(agent);
		if (parent == null)
			return turn;
		return entries.get(parent).turn();
	}

	/**
	 * Advances to the next root turn after a completed result, without advancing for background child records.
	 */
	private void beginTurn()
	{
		if (!turnCompleted)
			return;
		turn += 1;
		turnCompleted = false;
	}

	/**
	 * Returns the exit status that a {@code Bash} tool result reports.
	 *
	 * @param error  {@code true} if Claude marked the result as an error
	 * @param result the record's {@code tool_use_result}
	 * @return the exit status, or {@code null} if the result does not report one
	 */
	private static Integer exitStatus(boolean error, JsonNode result)
	{
		if (error)
		{
			if (!result.isString())
				return null;
			Matcher matcher = EXIT_CODE.matcher(result.stringValue());
			if (!matcher.lookingAt())
				return null;
			return Integer.valueOf(matcher.group(1));
		}
		if (!result.isObject() || result.path("interrupted").asBoolean(false) || result.has("backgroundTaskId"))
			return null;
		if (result.has("returnCodeInterpretation"))
			return 1;
		return 0;
	}

	/**
	 * Reads a session's {@code init} record.
	 *
	 * @param event the record
	 */
	private void readInit(JsonNode event)
	{
		if (agent(event).equals(ROOT_AGENT))
			beginTurn();
		JsonNode modelNode = event.path("model");
		if (modelNode.isString() && !modelNode.stringValue().isBlank())
			setModel(modelNode.stringValue());
		JsonNode effort = event.path("effort");
		if (effort.isString() && !effort.stringValue().isBlank())
			setReasoning(effort.stringValue());
	}

	/**
	 * Reads what a {@code stream_event} record says about the model request that its stream is receiving: the
	 * request's identity when its message starts, and its token counts whenever the message reports every one of them.
	 * A message whose {@code usage} object lacks a count that this method reads gives no request, because a count that
	 * the harness did not report is unknown, not zero.
	 *
	 * @param event the record
	 */
	private void readRequestUsage(JsonNode event)
	{
		JsonNode streamed = event.path("event");
		String agent = agent(event);
		switch (streamed.path("type").asString(""))
		{
			case "message_start" ->
			{
				String id = streamed.path("message").path("id").asString("");
				if (id.isBlank())
					streamedMessages.remove(agent);
				else
					streamedMessages.put(agent, id);
			}
			case "message_delta" ->
			{
				String id = streamedMessages.get(agent);
				JsonNode used = streamed.path("usage");
				if (id == null || !used.isObject())
					return;
				readTokenUsage(used).ifPresent(usage -> addRequest(new RequestUsage(id, usage)));
			}
			default ->
			{
			}
		}
	}

	/**
	 * Reads the token counts of one model request from a {@code usage} object in Claude's form. Its
	 * {@code input_tokens} leave out the {@code cache_read_input_tokens} and the {@code cache_creation_input_tokens}, and
	 * its {@code output_tokens} include the {@code thinking_tokens} of its {@code output_tokens_details}.
	 *
	 * @param used the {@code usage} object
	 * @return the counts, or empty if the object lacks one of them as an integer, because a count that Claude did not
	 *   report is unknown, not zero
	 * @throws IllegalArgumentException if a count is negative
	 * @throws tools.jackson.core.JacksonException if a count is too large for a {@code long}
	 */
	static Optional<TokenUsage> readTokenUsage(JsonNode used)
	{
		JsonNode uncachedInput = used.path("input_tokens");
		JsonNode cacheRead = used.path("cache_read_input_tokens");
		JsonNode cacheCreation = used.path("cache_creation_input_tokens");
		JsonNode output = used.path("output_tokens");
		JsonNode thinking = used.path("output_tokens_details").path("thinking_tokens");
		boolean reportsEveryCount = uncachedInput.isIntegralNumber() && cacheRead.isIntegralNumber() &&
			cacheCreation.isIntegralNumber() && output.isIntegralNumber() && thinking.isIntegralNumber();
		if (!reportsEveryCount)
			return Optional.empty();
		long input = uncachedInput.asLong() + cacheRead.asLong() + cacheCreation.asLong();
		return Optional.of(new TokenUsage(input, cacheRead.asLong(), output.asLong(), thinking.asLong()));
	}

	/**
	 * Reads the {@code rate_limit_info} of a {@code rate_limit_event} record.
	 *
	 * @param info the {@code rate_limit_info} object
	 */
	private void readRateLimit(JsonNode info)
	{
		Instant resetsAt = epochSeconds(info.path("resetsAt"));
		if (resetsAt != null)
			lastResetsAt = resetsAt;
		JsonNode unified = info.path("unifiedWindows");
		if (unified.isObject())
		{
			for (Map.Entry<String, JsonNode> entry : unified.properties())
			{
				JsonNode window = entry.getValue();
				Instant windowReset = epochSeconds(window.path("resetsAt"));
				if (!window.path("utilization").isNumber() || windowReset == null)
					continue;
				double utilization = Math.clamp(window.path("utilization").asDouble(), 0.0, 1.0);
				windows.put(entry.getKey(), new RateLimitWindow(utilization, windowReset));
			}
			setWindows(windows.values().stream().toList());
		}
		if (info.path("status").asString("").equals(RATE_LIMITED_STATUS))
			setRejection(new Rejection(resetsAt));
	}

	/**
	 * Reads a {@code result} record.
	 *
	 * @param event the record
	 */
	private void readResult(JsonNode event)
	{
		String agent = agent(event);
		int eventTurn = turnFor(agent);
		String text = event.path("result").asString("");
		if (!text.isBlank() && !text.equals(lastTexts.get(eventTurn + ":" + agent)))
			recordAssistant(eventTurn, agent, "result", text);
		if (agent.equals(ROOT_AGENT))
			turnCompleted = true;
		setEvidence(new SessionEvidence(entries, received, summarizeCommands()));

		JsonNode models = event.path("modelUsage");
		if (models.isObject() && !models.isEmpty())
		{
			setOutputProduced();
			long input = 0;
			long cached = 0;
			long output = 0;
			long reasoningOutput = 0;
			for (Map.Entry<String, JsonNode> entry : models.properties())
			{
				JsonNode used = entry.getValue();
				long cacheRead = used.path("cacheReadInputTokens").asLong(0);
				input += used.path("inputTokens").asLong(0) + cacheRead + used.path("cacheCreationInputTokens").asLong(0);
				cached += cacheRead;
				output += used.path("outputTokens").asLong(0);
				reasoningOutput += used.path("thinkingTokens").asLong(0);
			}
			setUsage(new TokenUsage(input, cached, output, reasoningOutput));
		}
		if (!event.path("is_error").asBoolean(false))
			return;
		JsonNode status = event.path("api_error_status");
		if (status.isNumber() && status.asInt() == RATE_LIMITED_ERROR)
		{
			if (rejection().isEmpty())
				setRejection(new Rejection(lastResetsAt));
			return;
		}
		if (status.isNumber() && status.asInt() == REFUSED_ERROR)
		{
			setRefused();
			return;
		}
		String statusText = "none";
		if (!status.isNull() && !status.isMissingNode())
			statusText = status.asString("none");
		setError("Claude reported an error result (api_error_status=" + statusText + ", terminal_reason=" +
			event.path("terminal_reason").asString("none") + ")");
	}

	/**
	 * Converts a JSON number of epoch seconds to an instant.
	 *
	 * @param node the JSON node
	 * @return the instant, or {@code null} if the node is not a number
	 */
	private static Instant epochSeconds(JsonNode node)
	{
		if (!node.isNumber())
			return null;
		return Instant.ofEpochSecond(node.asLong());
	}
}
