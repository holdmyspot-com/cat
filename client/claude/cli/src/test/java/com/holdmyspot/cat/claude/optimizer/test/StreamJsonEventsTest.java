package com.holdmyspot.cat.claude.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.optimizer.StreamJsonEvents;
import com.holdmyspot.cat.claude.secrets.StreamJsonEventsSecrets;
import com.holdmyspot.cat.common.optimizer.adapter.HarnessEvents;
import com.holdmyspot.cat.common.optimizer.adapter.contract.test.HarnessEventsContract;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link StreamJsonEvents} against harness lines that the Claude runner recorded, and against synthetic lines for
 * the shapes that no probe observed.
 */
public final class StreamJsonEventsTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public StreamJsonEventsTest()
	{
	}

	/**
	 * Reads the lines of a recorded harness event file.
	 *
	 * @param name the resource name below {@code optimizer}
	 * @return the lines
	 * @throws IOException if the resource cannot be read
	 */
	private static List<String> recorded(String name) throws IOException
	{
		try (InputStream stream = StreamJsonEventsTest.class.getResourceAsStream("/optimizer/" + name))
		{
			requireThat(stream, "resource").isNotNull();
			return new String(stream.readAllBytes(), UTF_8).lines().toList();
		}
	}

	/**
	 * Parses recorded lines.
	 *
	 * @param lines the harness event lines
	 * @return the parsed events
	 */
	private static HarnessEvents parse(List<String> lines)
	{
		HarnessEvents events = StreamJsonEventsSecrets.getStreamJsonEventsAccess().newStreamJsonEvents(JSON);
		for (String line : lines)
			events.accept(line);
		return events;
	}

	/**
	 * Returns the event reader contract over Claude's {@code stream-json} records.
	 *
	 * @return the contract
	 */
	private static HarnessEventsContract contract()
	{
		return new HarnessEventsContract(new HarnessEventsContract.Subject()
		{
			@Override
			public HarnessEvents newEvents()
			{
				return parse(List.of());
			}

			@Override
			public String modelOutput()
			{
				return "{\"type\":\"assistant\",\"parent_tool_use_id\":null,\"message\":{\"id\":\"msg_1\"," +
					"\"content\":[{\"type\":\"text\",\"text\":\"Hello\"}]}}";
			}

			@Override
			public String withoutOutput()
			{
				return "{\"type\":\"user\",\"parent_tool_use_id\":null,\"message\":{\"role\":\"user\",\"content\":" +
					"[{\"type\":\"text\",\"text\":\"Do the task\"}]}}";
			}

			@Override
			public String hookStarted(String id)
			{
				return hook("hook_started", id);
			}

			@Override
			public String hookCompleted(String id)
			{
				return hook("hook_response", id);
			}

			@Override
			public List<String> rejection()
			{
				return List.of("{\"type\":\"rate_limit_event\",\"rate_limit_info\":{\"status\":\"rejected\"}}");
			}

			@Override
			public List<String> refusal()
			{
				return List.of("{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":true," +
					"\"api_error_status\":403,\"terminal_reason\":\"model_error\",\"result\":\"forbidden\"}");
			}
		});
	}

	/**
	 * Verifies that the model is the one that the session's {@code init} record names, not the alias that was
	 * requested, and that an effort the record does not name stays unobserved.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void readsObservedModelFromInit() throws IOException
	{
		// Requirement: R-E16
		HarnessEvents events = parse(recorded("claude-single-turn.jsonl"));
		requireThat(events.model(), "model").isEqualTo("claude-haiku-4-5-20251001");
		requireThat(events.reasoning(), "reasoning").isNull();
	}

	/**
	 * Verifies that an effort that the {@code init} record names is the observed reasoning configuration.
	 */
	@Test
	public void readsObservedReasoningWhenInitNamesIt()
	{
		// Requirement: R-E16
		HarnessEvents events = parse(List.of(
			"{\"type\":\"system\",\"subtype\":\"init\",\"model\":\"claude-haiku-4-5-20251001\",\"effort\":\"medium\"}"));
		requireThat(events.reasoning(), "reasoning").isEqualTo("medium");
	}

	/**
	 * Verifies that both rate-limit windows come from the {@code rate_limit_event} record, with utilization as a
	 * fraction and the reset time as an instant.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void readsWindowsFromRateLimitEvent() throws IOException
	{
		// Requirement: R-E6
		HarnessEvents events = parse(recorded("claude-single-turn.jsonl"));
		requireThat(events.windows(), "windows").isEqualTo(List.of(
			new RateLimitWindow(0.3, Instant.ofEpochSecond(1_790_851_200L)),
			new RateLimitWindow(0.04, Instant.ofEpochSecond(1_791_064_800L))));
		requireThat(events.rejection(), "rejection").isEqualTo(Optional.empty());
	}

	/**
	 * Verifies that the usage of the last {@code result} record is the session's usage. Claude reports the model's
	 * usage cumulatively, including the usage of background children, while the per-reply {@code usage} object of the
	 * follow-up reply is smaller than the first reply's.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void readsCumulativeUsageFromLastResult() throws IOException
	{
		// Requirement: R-E16
		HarnessEvents single = parse(recorded("claude-single-turn.jsonl"));
		requireThat(single.usage(), "single.usage").isEqualTo(new TokenUsage(56_055, 40_099, 565, 397));

		HarnessEvents background = parse(recorded("claude-background-child.jsonl"));
		requireThat(background.usage(), "background.usage").isEqualTo(new TokenUsage(94_995, 69_217, 566, 349));
		requireThat(background.windows().size(), "background.windows.size()").isEqualTo(2);
	}

	/**
	 * Verifies that each model request is reported once, under the identity of its message and with the token counts
	 * of its last usage report, where cached input is part of input and reasoning is part of output. Every request of
	 * the recorded session was streamed, so the requests add up to the session's usage.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void readsUsageOfEachRequest() throws IOException
	{
		HarnessEvents events = parse(recorded("sessions/two-turn-trial-turn-1.jsonl"));
		requireThat(events.requests(), "requests").isEqualTo(List.of(
			new RequestUsage("msg_011CgCjVdhRtmwWJvWpxrw9L", new TokenUsage(27_255, 9_529, 457, 317)),
			new RequestUsage("msg_011CgCjVuHJJbK78tBwG4H9b", new TokenUsage(30_480, 27_253, 99, 20)),
			new RequestUsage("msg_011CgCjVzezcS3VupukhZJJF", new TokenUsage(30_682, 30_478, 40, 0))));
		requireThat(events.usage(), "usage").isEqualTo(new TokenUsage(88_417, 67_260, 596, 337));
	}

	/**
	 * Verifies that a request whose records arrive again, as when a resumed session replays them, counts once.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void countsReplayedRequestOnce() throws IOException
	{
		List<String> lines = new ArrayList<>(recorded("sessions/two-turn-trial-turn-1.jsonl"));
		lines.addAll(recorded("sessions/two-turn-trial-turn-1.jsonl"));
		HarnessEvents events = parse(lines);
		requireThat(events.requests().size(), "requests.size()").isEqualTo(3);
	}

	/**
	 * Verifies that a session whose records report its usage without streaming its requests reports no request, so
	 * that what was not observed stays unknown.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void reportsNoRequestWithoutStreamedUsage() throws IOException
	{
		HarnessEvents events = parse(recorded("claude-single-turn.jsonl"));
		requireThat(events.usage(), "usage").isNotNull();
		requireThat(events.requests(), "requests").isEmpty();
	}

	/**
	 * Returns the records of one streamed model request.
	 *
	 * @param id    the message's identity
	 * @param usage the content of the {@code usage} object of the message's last {@code message_delta} event
	 * @return the records
	 */
	private static List<String> streamedRequest(String id, String usage)
	{
		return List.of(
			"{\"type\":\"stream_event\",\"event\":{\"type\":\"message_start\",\"message\":{\"id\":\"" + id + "\"}}}",
			"{\"type\":\"stream_event\",\"event\":{\"type\":\"message_delta\",\"usage\":{" + usage + "}}}");
	}

	/**
	 * Returns the result line that carries the counts of a whole session: 12 input tokens of which 3 were cached, 5
	 * output tokens of which 1 was reasoning.
	 *
	 * @return the line
	 */
	private static String sessionResult()
	{
		return "{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":false,\"result\":\"\",\"modelUsage\":" +
			"{\"model-a\":{\"inputTokens\":7,\"cacheReadInputTokens\":3,\"cacheCreationInputTokens\":2," +
			"\"outputTokens\":5,\"thinkingTokens\":1}}}";
	}

	/**
	 * Parses the lines of one streamed request followed by the result line that carries the session's counts.
	 *
	 * @param usage the usage object of the request
	 * @return the events
	 */
	private static HarnessEvents parseWithSessionResult(String usage)
	{
		List<String> lines = new ArrayList<>(streamedRequest("msg_1", usage));
		lines.add(sessionResult());
		return parse(lines);
	}

	/**
	 * Verifies that a request whose usage object lacks any one of the counts that the adapter reads is not reported,
	 * so that a missing count is not taken for zero: the request has no record, and the session's own counts, which
	 * come from elsewhere, do not change.
	 */
	@Test
	public void reportsNoRequestWhenOneCountIsMissing()
	{
		String inputTokens = "\"input_tokens\":2";
		String cacheCreation = "\"cache_creation_input_tokens\":17";
		String cacheRead = "\"cache_read_input_tokens\":95";
		String outputTokens = "\"output_tokens\":45";
		String thinking = "\"output_tokens_details\":{\"thinking_tokens\":31}";
		List<String> counts = List.of(inputTokens, cacheCreation, cacheRead, outputTokens, thinking);
		HarnessEvents complete = parseWithSessionResult(String.join(",", counts));
		requireThat(complete.requests(), "complete").
			isEqualTo(List.of(new RequestUsage("msg_1", new TokenUsage(114, 95, 45, 31))));
		TokenUsage sessionCounts = new TokenUsage(12, 3, 5, 1);
		requireThat(complete.usage(), "completeUsage").isEqualTo(sessionCounts);

		// Each usage object lacks one count, or has a thinking object that lacks its count
		List<String> withOneCountMissing = new ArrayList<>();
		for (int missing = 0; missing < counts.size(); ++missing)
		{
			List<String> remaining = new ArrayList<>(counts);
			remaining.remove(missing);
			withOneCountMissing.add(String.join(",", remaining));
		}
		withOneCountMissing.add(String.join(",", List.of(inputTokens, cacheCreation, cacheRead, outputTokens,
			"\"output_tokens_details\":{}")));
		for (String usage : withOneCountMissing)
		{
			HarnessEvents events = parseWithSessionResult(usage);
			requireThat(events.requests(), usage).isEmpty();
			requireThat(events.usage(), "usageWithout(" + usage + ")").isEqualTo(sessionCounts);
		}
	}

	/**
	 * Verifies that a count that the usage object reports as 0 is reported as 0, as a request that read nothing from
	 * the cache did.
	 */
	@Test
	public void reportsZeroCountsThatTheHarnessReported()
	{
		HarnessEvents events = parse(streamedRequest("msg_1", "\"input_tokens\":0,\"cache_creation_input_tokens\":0," +
			"\"cache_read_input_tokens\":0,\"output_tokens\":0,\"output_tokens_details\":{\"thinking_tokens\":0}"));
		requireThat(events.requests(), "requests").isEqualTo(List.of(new RequestUsage("msg_1",
			new TokenUsage(0, 0, 0, 0))));
	}

	/**
	 * Verifies that a session without events reports nothing, and that lines that are not JSON objects are skipped.
	 */
	@Test
	public void reportsNothingForUnrecognizedLines()
	{
		// Requirement: R-E16
		HarnessEvents events = parse(List.of("", "not json", "[1,2]", "{\"type\":\"assistant\"}"));
		requireThat(events.model(), "model").isNull();
		requireThat(events.usage(), "usage").isNull();
		requireThat(events.windows(), "windows").isEqualTo(List.of());
		requireThat(events.rejection(), "rejection").isEqualTo(Optional.empty());
		requireThat(events.error(), "error").isNull();
	}

	/**
	 * Verifies that a rejected rate-limit event is reported with its reset time.
	 */
	@Test
	public void reportsRejectedRateLimit()
	{
		// Requirement: R-E6
		HarnessEvents events = parse(List.of(
			"{\"type\":\"rate_limit_event\",\"rate_limit_info\":{\"status\":\"rejected\",\"resetsAt\":1790851200," +
				"\"rateLimitType\":\"five_hour\",\"unifiedWindows\":{\"five_hour\":{\"utilization\":1.0," +
				"\"resetsAt\":1790851200}}}}"));
		requireThat(events.rejection(), "rejection").isEqualTo(
			Optional.of(new HarnessEvents.Rejection(Instant.ofEpochSecond(1_790_851_200L))));
		requireThat(events.windows(), "windows").isEqualTo(List.of(
			new RateLimitWindow(1.0, Instant.ofEpochSecond(1_790_851_200L))));
	}

	/**
	 * Runs the contract check that a rejection without a reset time is still a rejection, and not a refusal.
	 */
	@Test
	public void reportsRejectionWithoutResetTime()
	{
		// Requirement: R-E6
		contract().reportsARejectionWithoutAResetTime();
	}

	/**
	 * Runs the contract check that a refused request is a refusal, and not a rate-limit rejection.
	 */
	@Test
	public void reportsRefusal()
	{
		// Requirement: R-E6
		contract().reportsARefusal();
	}

	/**
	 * Verifies that an error result is a rate-limit rejection when its status is 429, a refusal when its status is 403,
	 * and otherwise an error that names the status and terminal reason without including the result text.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void classifiesErrorResults() throws IOException
	{
		// Requirement: R-E7
		HarnessEvents limited = parse(List.of(
			"{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":true,\"api_error_status\":429," +
				"\"terminal_reason\":\"completed\",\"result\":\"limit reached\"}"));
		requireThat(limited.rejection().isPresent(), "limited.rejection.isPresent()").isTrue();
		requireThat(limited.refused(), "limited.refused").isFalse();
		requireThat(limited.error(), "limited.error").isNull();

		HarnessEvents refused = parse(List.of(
			"{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":true,\"api_error_status\":403," +
				"\"terminal_reason\":\"model_error\",\"result\":\"forbidden\"}"));
		requireThat(refused.refused(), "refused.refused").isTrue();
		requireThat(refused.rejection().isPresent(), "refused.rejection.isPresent()").isFalse();
		requireThat(refused.error(), "refused.error").isNull();

		HarnessEvents failed = parse(List.of(
			"{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":true,\"api_error_status\":500," +
				"\"terminal_reason\":\"model_error\",\"result\":\"secret details\"}"));
		requireThat(failed.rejection().isPresent(), "failed.rejection.isPresent()").isFalse();
		requireThat(failed.refused(), "failed.refused").isFalse();
		requireThat(failed.error(), "failed.error").isEqualTo(
			"Claude reported an error result (api_error_status=500, terminal_reason=model_error)");

		HarnessEvents fine = parse(recorded("claude-single-turn.jsonl"));
		requireThat(fine.error(), "fine.error").isNull();
	}

	/**
	 * Verifies that the parser selects tool-use blocks and preserves their invocation order.
	 *
	 * @throws IOException if the recording cannot be read
	 */
	@Test
	public void recordsCallsInInvocationOrder() throws IOException
	{
		// Requirement: R-C9
		HarnessEvents events = parse(recorded("claude-tool-calls.jsonl"));

		requireThat(events.toolCalls(), "toolCalls").isEqualTo(List.of(
			new ToolCall("Bash", "true", 0), new ToolCall("Bash", "false", 1),
			new ToolCall("Read", null, null)));
	}

	/**
	 * Verifies that a command Claude reports as successful, with no interpretation of its exit code, exited with 0.
	 *
	 * @throws IOException if the recording cannot be read
	 */
	@Test
	public void readsZeroForSuccessfulCommand() throws IOException
	{
		// Requirement: R-C9
		HarnessEvents events = parse(recorded("claude-exit-statuses.jsonl"));

		requireThat(events.toolCalls().getFirst(), "successfulCommand").isEqualTo(new ToolCall("Bash", "true", 0));
	}

	/**
	 * Verifies that a failed command's status comes from the exit code that leads Claude's error result.
	 *
	 * @throws IOException if the recording cannot be read
	 */
	@Test
	public void readsExitCodeOfFailedCommand() throws IOException
	{
		// Requirement: R-C9
		HarnessEvents events = parse(recorded("claude-exit-statuses.jsonl"));

		requireThat(events.toolCalls().subList(1, 3), "failedCommands").isEqualTo(List.of(
			new ToolCall("Bash", "false", 1), new ToolCall("Bash", "sh -c \"exit 42\"", 42)));
	}

	/**
	 * Verifies that an exit code of 1 that Claude interprets as success, such as {@code grep} finding no match, is still
	 * recorded as 1 rather than 0.
	 *
	 * @throws IOException if the recording cannot be read
	 */
	@Test
	public void readsOneWhenClaudeInterpretsTheExitCode() throws IOException
	{
		// Requirement: R-C9
		HarnessEvents events = parse(recorded("claude-exit-statuses.jsonl"));

		requireThat(events.toolCalls().get(3), "interpretedCommand").
			isEqualTo(new ToolCall("Bash", "grep zzz sample.txt", 1));
	}

	/**
	 * Verifies that a background command, whose status is unknown when Claude returns the tool result, and a command
	 * that Claude never ran have no exit status.
	 *
	 * @throws IOException if the recording cannot be read
	 */
	@Test
	public void leavesStatusOfUnfinishedCommandsNull() throws IOException
	{
		// Requirement: R-C9
		HarnessEvents events = parse(recorded("claude-exit-statuses.jsonl"));

		requireThat(events.toolCalls().subList(4, 6), "unfinishedCommands").isEqualTo(List.of(
			new ToolCall("Bash", "sh -c \"sleep 1; exit 4\"", null), new ToolCall("Bash", "rm -f missing.txt", null)));
	}

	/**
	 * Verifies that an error result whose text does not start with the recorded exit-code form leaves the status
	 * unreported, so that a check that needs it cannot be decided.
	 */
	@Test
	public void leavesUnrecognizedErrorStatusNull()
	{
		// Requirement: R-C9
		HarnessEvents events = parse(List.of(
			"{\"type\":\"assistant\",\"parent_tool_use_id\":null,\"message\":{\"content\":[{\"type\":\"tool_use\"," +
				"\"id\":\"toolu_1\",\"name\":\"Bash\",\"input\":{\"command\":\"make\"}}]}}",
			"{\"type\":\"user\",\"parent_tool_use_id\":null,\"message\":{\"content\":[{\"type\":\"tool_result\"," +
				"\"tool_use_id\":\"toolu_1\",\"is_error\":true,\"content\":\"Exited with status 2\"}]}," +
				"\"tool_use_result\":\"Error: Exited with status 2\"}"));

		requireThat(events.toolCalls(), "toolCalls").isEqualTo(List.of(new ToolCall("Bash", "make", null)));
	}

	/**
	 * Verifies that the root's Agent call counts while the child's Bash call does not.
	 *
	 * @throws IOException if the recording cannot be read
	 */
	@Test
	public void excludesChildToolCalls() throws IOException
	{
		// Requirement: R-C9
		HarnessEvents events = parse(recorded("claude-child-tool-calls.jsonl"));

		requireThat(events.toolCalls(), "toolCalls").isEqualTo(List.of(new ToolCall("Agent", null, null)));
	}

	/**
	 * Verifies that the number of all agents' tool calls counts the root's Agent call and the child's Bash call once
	 * each, also when the harness events report them again, as the events of a resumed session's earlier turns do.
	 *
	 * @throws IOException if the recording cannot be read
	 */
	@Test
	public void countsChildToolCallsOnce() throws IOException
	{
		List<String> lines = new ArrayList<>(recorded("claude-child-tool-calls.jsonl"));
		lines.addAll(List.copyOf(lines));

		HarnessEvents events = parse(lines);

		requireThat(events.allAgentsToolCallCount(), "allAgentsToolCallCount").isEqualTo(2);
	}

	/**
	 * Returns a hook record.
	 *
	 * @param subtype {@code hook_started} or {@code hook_response}
	 * @param id the hook's identifier
	 * @return the record line
	 */
	private static String hook(String subtype, String id)
	{
		return "{\"type\":\"system\",\"subtype\":\"" + subtype + "\",\"hook_id\":\"" + id +
			"\",\"hook_name\":\"UserPromptSubmit:check\",\"hook_event\":\"UserPromptSubmit\"}";
	}

	/**
	 * Returns the records that show the model working on a turn.
	 *
	 * @return the record line
	 */
	@DataProvider
	public Object[][] outputRecords()
	{
		return new Object[][]
			{
				{"{\"type\":\"assistant\",\"parent_tool_use_id\":null,\"message\":{\"id\":\"msg_1\",\"content\":" +
					"[{\"type\":\"text\",\"text\":\"Hello\"}]}}"},
				{"{\"type\":\"assistant\",\"parent_tool_use_id\":null,\"message\":{\"id\":\"msg_1\",\"content\":" +
					"[{\"type\":\"thinking\",\"thinking\":\"Hmm\"}]}}"},
				{"{\"type\":\"assistant\",\"parent_tool_use_id\":null,\"message\":{\"id\":\"msg_1\",\"content\":" +
					"[{\"type\":\"tool_use\",\"id\":\"toolu_1\",\"name\":\"Bash\",\"input\":{\"command\":\"ls\"}}]}}"},
				{"{\"type\":\"assistant\",\"parent_tool_use_id\":null,\"message\":{\"id\":\"msg_1\",\"content\":[]," +
					"\"usage\":{\"input_tokens\":3,\"output_tokens\":1}}}"},
				{"{\"type\":\"stream_event\",\"event\":{\"type\":\"content_block_delta\",\"delta\":" +
					"{\"type\":\"text_delta\",\"text\":\"Hel\"}}}"},
				{"{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":false,\"result\":\"\",\"modelUsage\":" +
					"{\"claude-haiku-4-5-20251001\":{\"inputTokens\":10,\"outputTokens\":2}}}"}
			};
	}

	/**
	 * Verifies that each kind of model output sets the turn's output state.
	 *
	 * @param line the record
	 */
	@Test(dataProvider = "outputRecords")
	public void recordsModelOutput(String line)
	{
		// Requirement: R-E13
		HarnessEvents events = parse(List.of());
		requireThat(events.outputProduced(), "before").isFalse();

		events.accept(line);

		requireThat(events.outputProduced(), "after").isTrue();
	}

	/**
	 * Returns the records that the model did not produce.
	 *
	 * @return the record line
	 */
	@DataProvider
	public Object[][] recordsWithoutOutput()
	{
		return new Object[][]
			{
				{"{\"type\":\"user\",\"parent_tool_use_id\":null,\"message\":{\"role\":\"user\",\"content\":" +
					"[{\"type\":\"text\",\"text\":\"Do the task\"}]}}"},
				{"{\"type\":\"rate_limit_event\",\"rate_limit_info\":{\"status\":\"allowed\",\"resetsAt\":1790851200}}"},
				{"{\"type\":\"system\",\"subtype\":\"init\",\"model\":\"claude-haiku-4-5-20251001\"}"},
				{"{\"type\":\"result\",\"subtype\":\"error_during_execution\",\"is_error\":true,\"modelUsage\":{}}"},
				{hook("hook_started", "hook-1")},
				{hook("hook_response", "hook-1")}
			};
	}

	/**
	 * Verifies that a user message, a rate-limit update, a status record and a hook are not model output.
	 *
	 * @param line the record
	 */
	@Test(dataProvider = "recordsWithoutOutput")
	public void ignoresNonModelRecords(String line)
	{
		// Requirement: R-E13
		HarnessEvents events = parse(List.of(line));

		requireThat(events.outputProduced(), "outputProduced").isFalse();
	}

	/**
	 * Runs the contract check that a new turn starts with no model output while an earlier turn's output stays out of
	 * it.
	 */
	@Test
	public void clearsOutputWhenATurnBegins()
	{
		// Requirement: R-E13
		contract().modelOutputMarksTheTurnUntilTheNextTurn();
	}

	/**
	 * Runs the contract check that a hook is running from its start until its response, that one hook's response
	 * leaves another running, and that a running hook keeps running across turns; and verifies that no hook is left
	 * running after a recorded turn.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void tracksRunningHooks() throws IOException
	{
		// Requirement: R-E13
		contract().aHookRunsFromItsStartUntilItsCompletion();

		requireThat(parse(recorded("claude-single-turn.jsonl")).hookRunning(), "recorded").isFalse();
	}
}
