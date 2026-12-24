package com.holdmyspot.cat.codex.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.optimizer.AppServerEvents;
import com.holdmyspot.cat.codex.secrets.AppServerEventsSecrets;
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
 * Tests {@link AppServerEvents} against harness lines that the Codex runner recorded, and against synthetic lines for
 * the shapes that no probe observed.
 */
public final class AppServerEventsTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public AppServerEventsTest()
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
		try (InputStream stream = AppServerEventsTest.class.getResourceAsStream("/optimizer/" + name))
		{
			requireThat(stream, "resource").isNotNull();
			return new String(stream.readAllBytes(), UTF_8).lines().toList();
		}
	}

	/**
	 * Returns a {@code thread/started} notification.
	 *
	 * @param id        the thread's identifier
	 * @param model     the thread's default model
	 * @param reasoning the thread's default reasoning effort
	 * @return the notification line
	 */
	private static String threadStarted(String id, String model, String reasoning)
	{
		return "{\"method\":\"thread/started\",\"params\":{\"thread\":{\"id\":\"" + id +
			"\",\"parentThreadId\":null,\"modelProvider\":\"openai\",\"model\":\"" + model +
			"\",\"reasoningEffort\":\"" + reasoning + "\"}}}";
	}

	/**
	 * Returns a {@code thread/settings/updated} notification.
	 *
	 * @param threadId the thread's identifier
	 * @param model    the model that the thread's turn runs
	 * @param effort   the reasoning effort that the thread's turn runs at
	 * @return the notification line
	 */
	private static String threadSettings(String threadId, String model, String effort)
	{
		return "{\"method\":\"thread/settings/updated\",\"params\":{\"threadId\":\"" + threadId +
			"\",\"threadSettings\":{\"model\":\"" + model + "\",\"modelProvider\":\"openai\",\"effort\":\"" +
			effort + "\"}}}";
	}

	/**
	 * Parses recorded lines.
	 *
	 * @param lines the harness event lines
	 * @return the parsed events
	 */
	private static HarnessEvents parse(List<String> lines)
	{
		HarnessEvents events = AppServerEventsSecrets.getAppServerEventsAccess().newAppServerEvents(JSON);
		for (String line : lines)
			events.accept(line);
		return events;
	}

	/**
	 * Returns the event reader contract over Codex's app-server notifications.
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
				return item("item/started", "reasoning");
			}

			@Override
			public String withoutOutput()
			{
				return item("item/started", "userMessage");
			}

			@Override
			public String hookStarted(String id)
			{
				return hook("hook/started", id);
			}

			@Override
			public String hookCompleted(String id)
			{
				return hook("hook/completed", id);
			}

			@Override
			public List<String> rejection()
			{
				return List.of("{\"method\":\"account/rateLimits/updated\",\"params\":{\"rateLimits\":" +
					"{\"primary\":null,\"secondary\":null," +
					"\"rateLimitReachedType\":\"workspace_member_usage_limit_reached\"}}}");
			}

			@Override
			public List<String> refusal()
			{
				try
				{
					return recorded("codex-refusal.jsonl");
				}
				catch (IOException e)
				{
					throw new AssertionError(e);
				}
			}
		});
	}

	/**
	 * Verifies that start and completion describe one root command, retaining its shell wrapper and exit code.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void recordsSuccessfulCommandOnce() throws IOException
	{
		// Requirement: R-C9
		HarnessEvents events = parse(recorded("codex-command-success.jsonl"));
		requireThat(events.toolCalls(), "toolCalls").isEqualTo(List.of(new ToolCall("commandExecution",
			"/bin/bash -lc \"ls -la && rg --files -g '\"'!*node_modules*'\"'" +
				" | sed -n '1,160p' && find .. -name AGENTS.md -print\"",
			0)));
	}

	/**
	 * Verifies that a started command has an absent status until the harness reports its completion.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void leavesStartedCommandExitStatusAbsent() throws IOException
	{
		// Requirement: R-C9
		List<String> lines = recorded("codex-tool-calls.jsonl");
		HarnessEvents events = parse(lines.subList(0, 2));
		requireThat(events.toolCalls(), "toolCalls").isEqualTo(
			List.of(new ToolCall("commandExecution", "/bin/bash -lc true", null)));
	}

	/**
	 * Verifies that failed command completions update their calls, without duplicating them or adding child calls.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void recordsOnlyRootToolCalls() throws IOException
	{
		// Requirement: R-C9
		HarnessEvents events = parse(recorded("codex-tool-calls.jsonl"));
		requireThat(events.toolCalls(), "toolCalls").isEqualTo(List.of(
			new ToolCall("commandExecution", "/bin/bash -lc true", 1),
			new ToolCall("commandExecution", "/bin/bash -lc false", 1), new ToolCall("wait", null, null)));
	}

	/**
	 * Verifies that the number of all agents' tool calls of a recorded trial with two children counts each child's
	 * command and the root's call that started each child, besides the root's commands and wait, and counts each call
	 * once when the harness events report it again, as the events of a resumed session's earlier turns do.
	 *
	 * @throws IOException if the recording cannot be read
	 */
	@Test
	public void countsChildCallsOnce() throws IOException
	{
		List<String> lines = new ArrayList<>(recorded("two-children/transcript.jsonl"));
		lines.addAll(List.copyOf(lines));

		HarnessEvents events = parse(lines);

		requireThat(events.allAgentsToolCallCount(), "allAgentsToolCallCount").isEqualTo(7);
		requireThat(events.toolCalls().size(), "rootToolCalls").isEqualTo(3);
	}

	/**
	 * Verifies that the number of all agents' tool calls counts a message that an agent sends to another agent, both
	 * one that the root sends and one that a child sends.
	 *
	 * @throws IOException if the recording cannot be read
	 */
	@Test
	public void countsMessagesBetweenAgents() throws IOException
	{
		HarnessEvents events = parse(recorded("running-command/transcript.jsonl"));

		requireThat(events.allAgentsToolCallCount(), "allAgentsToolCallCount").isEqualTo(13);
		requireThat(events.toolCalls().size(), "rootToolCalls").isEqualTo(7);
	}

	/**
	 * Verifies that the number of all agents' tool calls counts a wait for a child and an interrupt of a child once
	 * each, and that the interrupt does not join the root tool calls. The lines are synthetic: the wait item has the
	 * shape that {@code codex-tool-calls.jsonl} records, and the interrupted activity is the one that the
	 * {@code interrupt_agent} handler of Codex 0.179.0 emits, which no recording holds.
	 */
	@Test
	public void countsWaitsAndInterrupts()
	{
		String waitItem = "{\"type\":\"collabAgentToolCall\",\"id\":\"call-wait\",\"tool\":\"wait\"}";
		String interruptItem = "{\"type\":\"subAgentActivity\",\"id\":\"call-interrupt\",\"kind\":\"interrupted\"," +
			"\"agentThreadId\":\"child\",\"agentPath\":\"/root/child\"}";
		List<String> lines = new ArrayList<>();
		lines.add(threadStarted("root", "model-a", "low"));
		for (String item : List.of(waitItem, interruptItem))
		{
			for (String method : List.of("item/started", "item/completed"))
			{
				lines.add("{\"method\":\"" + method + "\",\"params\":{\"threadId\":\"root\",\"turnId\":\"turn\"," +
					"\"item\":" + item + "}}");
			}
		}

		HarnessEvents events = parse(lines);

		requireThat(events.allAgentsToolCallCount(), "allAgentsToolCallCount").isEqualTo(2);
		requireThat(events.toolCalls(), "toolCalls").isEqualTo(List.of(new ToolCall("wait", null, null)));
	}

	/**
	 * Verifies that file-change start and completion describe one non-command root call with no exit status.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void recordsFileChangeOnce() throws IOException
	{
		// Requirement: R-C9
		HarnessEvents events = parse(recorded("codex-file-change.jsonl"));
		requireThat(events.toolCalls(), "toolCalls").isEqualTo(List.of(new ToolCall("fileChange", null, null)));
	}

	/**
	 * Verifies that a recorded web search is counted once and has no command or inferred exit status.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void recordsWebSearchOnce() throws IOException
	{
		// Requirement: R-C9
		HarnessEvents events = parse(recorded("codex-web-search.jsonl"));
		requireThat(events.toolCalls(), "toolCalls").isEqualTo(List.of(new ToolCall("webSearch", null, null)));
	}

	/**
	 * Verifies that a dynamic tool keeps its reported name and does not turn its success flag into an exit code.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void recordsDynamicToolWithoutExitStatus() throws IOException
	{
		// Requirement: R-C9
		HarnessEvents events = parse(recorded("codex-dynamic-tool.jsonl"));
		requireThat(events.toolCalls(), "toolCalls").isEqualTo(List.of(new ToolCall("recording_echo", null, null)));
	}

	/**
	 * Verifies that the model and reasoning effort come from the root thread's {@code thread/started} notification.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void readsObservedModelAndReasoning() throws IOException
	{
		// Requirement: R-E16
		HarnessEvents events = parse(recorded("codex-children.jsonl"));
		requireThat(events.model(), "model").isEqualTo("gpt-6-luna");
		requireThat(events.reasoning(), "reasoning").isEqualTo("medium");
	}

	/**
	 * Verifies that the model and reasoning effort of the root thread's settings update replace the defaults that
	 * {@code thread/started} reported, and that a later update replaces an earlier one.
	 */
	@Test
	public void takesModelAndEffortFromSettings()
	{
		// Requirement: R-E16
		HarnessEvents events = parse(List.of(threadStarted("T1", "gpt-6-luna", "medium"),
			threadSettings("T1", "gpt-6-luna", "low")));
		requireThat(events.model(), "model").isEqualTo("gpt-6-luna");
		requireThat(events.reasoning(), "reasoning").isEqualTo("low");

		events = parse(List.of(threadStarted("T1", "gpt-6-luna", "medium"), threadSettings("T1", "gpt-6-luna", "low"),
			threadSettings("T1", "gpt-6-terra", "high")));
		requireThat(events.model(), "model").isEqualTo("gpt-6-terra");
		requireThat(events.reasoning(), "reasoning").isEqualTo("high");
	}

	/**
	 * Verifies that a settings update of a thread other than the root changes neither the model nor the reasoning
	 * effort.
	 */
	@Test
	public void ignoresSettingsOfOtherThreads()
	{
		// Requirement: R-E16
		HarnessEvents events = parse(List.of(threadStarted("T1", "gpt-6-luna", "medium"),
			threadSettings("T2", "gpt-6-terra", "high")));
		requireThat(events.model(), "model").isEqualTo("gpt-6-luna");
		requireThat(events.reasoning(), "reasoning").isEqualTo("medium");
	}

	/**
	 * Verifies that a settings update names the root thread when no root is known yet, and that a blank value keeps
	 * the value that was already observed.
	 */
	@Test
	public void takesRootFromFirstSettingsUpdate()
	{
		// Requirement: R-E16
		HarnessEvents events = parse(List.of(threadSettings("T1", "gpt-6-luna", "low"),
			threadSettings("T2", "gpt-6-terra", "high"), threadSettings("T1", " ", "")));
		requireThat(events.model(), "model").isEqualTo("gpt-6-luna");
		requireThat(events.reasoning(), "reasoning").isEqualTo("low");
	}

	/**
	 * Verifies that the usage is the sum of every thread's latest cumulative total, so that the usage of child threads
	 * counts toward the session.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void sumsLatestTotalOfEveryThread() throws IOException
	{
		// Requirement: R-E16
		HarnessEvents events = parse(recorded("codex-children.jsonl"));
		requireThat(events.usage(), "usage").isEqualTo(new TokenUsage(203_636, 148_992, 1_626, 531));
	}

	/**
	 * Verifies that each model request of every thread is reported once with the token counts of the request alone,
	 * and that a notification that repeats a thread's total adds no request. The recorded session holds 18
	 * notifications, one of which repeats the one before it, and every request was reported, so the 17 requests add up
	 * to the session's usage.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void readsUsageOfEachRequest() throws IOException
	{
		HarnessEvents events = parse(recorded("codex-children.jsonl"));
		List<RequestUsage> requests = events.requests();
		requireThat(requests.size(), "requests.size()").isEqualTo(17);
		requireThat(requests.getFirst().usage(), "first.usage").isEqualTo(new TokenUsage(12_716, 0, 191, 0));
		long input = 0;
		long cached = 0;
		long output = 0;
		long reasoning = 0;
		for (RequestUsage request : requests)
		{
			input += request.usage().input();
			cached += request.usage().cachedInput();
			output += request.usage().output();
			reasoning += request.usage().reasoningOutput();
		}
		requireThat(new TokenUsage(input, cached, output, reasoning), "sum").isEqualTo(events.usage());
	}

	/**
	 * Verifies that a notification that carries a thread's total without the counts of its latest request reports no
	 * request, so that what was not observed stays unknown.
	 */
	@Test
	public void reportsNoRequestWithoutItsCounts()
	{
		HarnessEvents events = parse(List.of("{\"method\":\"thread/tokenUsage/updated\",\"params\":{\"threadId\":" +
			"\"root\",\"turnId\":\"turn\",\"tokenUsage\":{\"total\":{\"inputTokens\":10,\"cachedInputTokens\":0," +
			"\"outputTokens\":1,\"reasoningOutputTokens\":0}}}}"));
		requireThat(events.usage(), "usage").isEqualTo(new TokenUsage(10, 0, 1, 0));
		requireThat(events.requests(), "requests").isEmpty();
	}

	/**
	 * Returns a {@code thread/tokenUsage/updated} notification.
	 *
	 * @param total the content of the {@code total} object
	 * @param last  the content of the {@code last} object
	 * @return the notification
	 */
	private static String tokenUsageUpdated(String total, String last)
	{
		return "{\"method\":\"thread/tokenUsage/updated\",\"params\":{\"threadId\":\"root\",\"turnId\":\"turn\"," +
			"\"tokenUsage\":{\"total\":{" + total + "},\"last\":{" + last + "}}}}";
	}

	/**
	 * Verifies that a request whose {@code last} object lacks any one of the counts is not reported, so that a missing
	 * count is not taken for zero: the request has no record, and the session's usage, which comes from the
	 * {@code total} object, does not change.
	 */
	@Test
	public void reportsNoRequestWhenOneCountIsMissing()
	{
		String total = "\"inputTokens\":10,\"cachedInputTokens\":4,\"outputTokens\":3,\"reasoningOutputTokens\":1";
		List<String> counts = List.of("\"inputTokens\":10", "\"cachedInputTokens\":4", "\"outputTokens\":3",
			"\"reasoningOutputTokens\":1");
		HarnessEvents complete = parse(List.of(tokenUsageUpdated(total, String.join(",", counts))));
		requireThat(complete.requests().size(), "completeRequests").isEqualTo(1);

		for (int missing = 0; missing < counts.size(); ++missing)
		{
			List<String> remaining = new ArrayList<>(counts);
			String removed = remaining.remove(missing);
			HarnessEvents events = parse(List.of(tokenUsageUpdated(total, String.join(",", remaining))));
			requireThat(events.requests(), "requestsWithout(" + removed + ")").isEmpty();
			requireThat(events.usage(), "usageWithout(" + removed + ")").isEqualTo(new TokenUsage(10, 4, 3, 1));
		}
	}

	/**
	 * Verifies that a count that the {@code last} object reports as 0 is reported as 0, as a request that read nothing
	 * from the cache did.
	 */
	@Test
	public void reportsZeroCountsThatTheHarnessReported()
	{
		HarnessEvents events = parse(List.of(tokenUsageUpdated(
			"\"inputTokens\":10,\"cachedInputTokens\":0,\"outputTokens\":3,\"reasoningOutputTokens\":0",
			"\"inputTokens\":10,\"cachedInputTokens\":0,\"outputTokens\":3,\"reasoningOutputTokens\":0")));
		requireThat(events.requests().getFirst().usage(), "usage").isEqualTo(new TokenUsage(10, 0, 3, 0));
	}

	/**
	 * Verifies that the window comes from the latest {@code account/rateLimits/updated} notification, with usage as a
	 * fraction, and that an absent {@code secondary} window is not reported.
	 *
	 * @throws IOException if the recorded lines cannot be read
	 */
	@Test
	public void readsWindowsFromRateLimitsUpdated() throws IOException
	{
		// Requirement: R-E6
		HarnessEvents events = parse(recorded("codex-children.jsonl"));
		requireThat(events.windows(), "windows").isEqualTo(List.of(
			new RateLimitWindow(0.36, Instant.ofEpochSecond(1_791_046_710L))));
		requireThat(events.rejection(), "rejection").isEqualTo(Optional.empty());
		requireThat(events.error(), "error").isNull();
	}

	/**
	 * Verifies that a session without events reports nothing, and that lines that are not JSON objects are skipped.
	 */
	@Test
	public void reportsNothingForUnrecognizedLines()
	{
		// Requirement: R-E16
		HarnessEvents events = parse(List.of("", "not json", "[1,2]", "{\"method\":\"item/started\"}"));
		requireThat(events.model(), "model").isNull();
		requireThat(events.reasoning(), "reasoning").isNull();
		requireThat(events.usage(), "usage").isNull();
		requireThat(events.windows(), "windows").isEqualTo(List.of());
		requireThat(events.rejection(), "rejection").isEqualTo(Optional.empty());
	}

	/**
	 * Verifies that a reached rate limit is reported as a rejection that resets when the exhausted window does, and
	 * that both windows are reported.
	 */
	@Test
	public void reportsReachedRateLimit()
	{
		// Requirement: R-E6
		HarnessEvents events = parse(List.of("{\"method\":\"account/rateLimits/updated\",\"params\":{\"rateLimits\":" +
			"{\"primary\":{\"usedPercent\":100,\"windowDurationMins\":300,\"resetsAt\":1791000000}," +
			"\"secondary\":{\"usedPercent\":40,\"windowDurationMins\":10080,\"resetsAt\":1791500000}," +
			"\"rateLimitReachedType\":\"primary\"}}}"));
		requireThat(events.rejection(), "rejection").isEqualTo(
			Optional.of(new HarnessEvents.Rejection(Instant.ofEpochSecond(1_791_000_000L))));
		requireThat(events.windows(), "windows").isEqualTo(List.of(
			new RateLimitWindow(1.0, Instant.ofEpochSecond(1_791_000_000L)),
			new RateLimitWindow(0.4, Instant.ofEpochSecond(1_791_500_000L))));
	}

	/**
	 * Runs the contract check that a reached limit that names no exhausted window is a rejection without a reset time,
	 * and not a refusal.
	 */
	@Test
	public void reportsReachedRateLimitWithoutResetTime()
	{
		// Requirement: R-E6
		contract().reportsARejectionWithoutAResetTime();
	}

	/**
	 * Verifies that the root thread's turn that did not complete is an error, while a child thread's does not count
	 * and a completed or interrupted turn is not an error.
	 */
	@Test
	public void reportsRootTurnThatDidNotComplete()
	{
		// Requirement: R-E7
		String started = "{\"method\":\"thread/started\",\"params\":{\"thread\":{\"id\":\"root\"," +
			"\"parentThreadId\":null,\"model\":\"gpt-6-luna\",\"reasoningEffort\":\"medium\"}}}";
		HarnessEvents child = parse(List.of(started, "{\"method\":\"turn/completed\",\"params\":{\"threadId\":\"child\"," +
			"\"turn\":{\"status\":\"failed\"}}}"));
		requireThat(child.error(), "child.error").isNull();

		HarnessEvents interrupted = parse(List.of(started, "{\"method\":\"turn/completed\",\"params\":{\"threadId\":" +
			"\"root\",\"turn\":{\"status\":\"interrupted\"}}}"));
		requireThat(interrupted.error(), "interrupted.error").isNull();

		HarnessEvents failed = parse(List.of(started, "{\"method\":\"turn/completed\",\"params\":{\"threadId\":\"root\"," +
			"\"turn\":{\"status\":\"failed\",\"error\":{\"message\":\"secret details\"}}}}"));
		requireThat(failed.error(), "failed.error").isEqualTo("Codex turn finished with status failed");
	}

	/**
	 * Returns the recorded refused turn with the HTTP status of its final error replaced.
	 *
	 * @param status the HTTP status that the final error reports
	 * @return the notification lines
	 * @throws IOException if the recording cannot be read
	 */
	private static List<String> finalErrorWithStatus(int status) throws IOException
	{
		List<String> lines = new ArrayList<>();
		for (String line : recorded("codex-refusal.jsonl"))
		{
			if (line.contains("\"willRetry\":false"))
				line = line.replace("\"httpStatusCode\":403", "\"httpStatusCode\":" + status);
			lines.add(line);
		}
		return lines;
	}

	/**
	 * Runs the contract check that an error that Codex does not retry after the provider answered with HTTP status 403
	 * is a refusal, not a rate-limit rejection.
	 */
	@Test
	public void reportsFinalRefusal()
	{
		// Requirement: R-E6
		contract().reportsARefusal();
	}

	/**
	 * Verifies that errors with HTTP status 403 that Codex retries are not a refusal.
	 *
	 * @throws IOException if the recording cannot be read
	 */
	@Test
	public void ignoresRetriedRefusal() throws IOException
	{
		// Requirement: R-E6
		List<String> retried = new ArrayList<>();
		for (String line : recorded("codex-refusal.jsonl"))
		{
			if (!line.contains("\"willRetry\":false"))
				retried.add(line);
		}
		HarnessEvents events = parse(retried);

		requireThat(events.refused(), "refused").isFalse();
		requireThat(events.rejection(), "rejection").isEqualTo(Optional.empty());
	}

	/**
	 * Verifies that an error that Codex does not retry after the provider answered with HTTP status 429 is a
	 * rate-limit rejection without a reset time.
	 *
	 * @throws IOException if the recording cannot be read
	 */
	@Test
	public void reportsFinalRateLimitErrorAsRejection() throws IOException
	{
		// Requirement: R-E6
		HarnessEvents events = parse(finalErrorWithStatus(429));

		requireThat(events.rejection(), "rejection").isEqualTo(Optional.of(new HarnessEvents.Rejection(null)));
		requireThat(events.refused(), "refused").isFalse();
	}

	/**
	 * Verifies that an error that Codex does not retry after the provider answered with HTTP status 500 stays an
	 * error: neither a refusal nor a rate-limit rejection.
	 *
	 * @throws IOException if the recording cannot be read
	 */
	@Test
	public void keepsFinalServerErrorAsError() throws IOException
	{
		// Requirement: R-E7
		HarnessEvents events = parse(finalErrorWithStatus(500));

		requireThat(events.refused(), "refused").isFalse();
		requireThat(events.rejection(), "rejection").isEqualTo(Optional.empty());
		requireThat(events.error(), "error").isEqualTo("Codex turn finished with status failed");
	}

	/**
	 * Returns an item notification.
	 *
	 * @param method the notification's method
	 * @param itemType the item's type
	 * @return the notification line
	 */
	private static String item(String method, String itemType)
	{
		return "{\"method\":\"" + method + "\",\"params\":{\"threadId\":\"root\",\"turnId\":\"turn\",\"item\":" +
			"{\"type\":\"" + itemType + "\",\"id\":\"item-1\"}}}";
	}

	/**
	 * Returns a hook notification.
	 *
	 * @param method the notification's method
	 * @param id the hook run's identifier
	 * @return the notification line
	 */
	private static String hook(String method, String id)
	{
		return "{\"method\":\"" + method + "\",\"params\":{\"threadId\":\"root\",\"turnId\":\"turn\",\"run\":" +
			"{\"id\":\"" + id + "\",\"eventName\":\"userPromptSubmit\",\"status\":\"running\"}}}";
	}

	/**
	 * Returns the notifications that show the model working on a turn.
	 *
	 * @return the notification line
	 */
	@DataProvider
	public Object[][] outputNotifications()
	{
		return new Object[][]
			{
				{item("item/started", "reasoning")},
				{"{\"method\":\"item/started\",\"params\":{\"item\":{\"type\":\"reasoning\",\"id\":\"rs_1\"}}}"},
				{item("item/completed", "reasoning")},
				{item("item/started", "agentMessage")},
				{item("item/completed", "agentMessage")},
				{item("item/started", "commandExecution")},
				{item("item/completed", "mcpToolCall")},
				{"{\"method\":\"item/agentMessage/delta\",\"params\":{\"threadId\":\"root\",\"turnId\":\"turn\"," +
					"\"itemId\":\"item-1\",\"delta\":\"Hel\"}}"},
				{"{\"method\":\"thread/tokenUsage/updated\",\"params\":{\"threadId\":\"root\",\"turnId\":\"turn\"," +
					"\"tokenUsage\":{\"total\":{\"inputTokens\":10,\"cachedInputTokens\":0,\"outputTokens\":1," +
					"\"reasoningOutputTokens\":0}}}}"}
			};
	}

	/**
	 * Verifies that each kind of model output sets the turn's output state.
	 *
	 * @param line the notification
	 */
	@Test(dataProvider = "outputNotifications")
	public void recordsModelOutput(String line)
	{
		// Requirement: R-E13
		HarnessEvents events = parse(List.of());
		requireThat(events.outputProduced(), "before").isFalse();

		events.accept(line);

		requireThat(events.outputProduced(), "after").isTrue();
	}

	/**
	 * Returns the notifications that the model did not produce.
	 *
	 * @return the notification line
	 */
	@DataProvider
	public Object[][] notificationsWithoutOutput()
	{
		return new Object[][]
			{
				{item("item/started", "userMessage")},
				{item("item/completed", "userMessage")},
				{"{\"method\":\"item/started\",\"params\":{\"item\":{\"type\":\"userMessage\",\"id\":\"u1\"," +
					"\"content\":[{\"type\":\"text\",\"text\":\"Do the task\"}]}}}"},
				{"{\"method\":\"account/rateLimits/updated\",\"params\":{\"rateLimits\":{\"primary\":" +
					"{\"usedPercent\":12.0,\"resetsAt\":1790851200},\"secondary\":null,\"rateLimitReachedType\":null}}}"},
				{"{\"method\":\"thread/started\",\"params\":{\"thread\":{\"id\":\"root\",\"model\":\"gpt-6-luna\"," +
					"\"reasoningEffort\":\"low\"}}}"},
				{"{\"method\":\"turn/started\",\"params\":{\"threadId\":\"root\",\"turn\":{\"id\":\"turn\"}}}"},
				{"{\"method\":\"turn/completed\",\"params\":{\"threadId\":\"root\",\"turn\":" +
					"{\"status\":\"interrupted\",\"items\":[]}}}"},
				{hook("hook/started", "hook-1")},
				{hook("hook/completed", "hook-1")}
			};
	}

	/**
	 * Verifies that a user message, a status notification, a rate-limit update and a hook are not model output.
	 *
	 * @param line the notification
	 */
	@Test(dataProvider = "notificationsWithoutOutput")
	public void ignoresNonModelNotifications(String line)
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
	 * Runs the contract check that a hook is running from its start until its completion, that one hook's completion
	 * leaves another running, and that a running hook keeps running across turns.
	 */
	@Test
	public void tracksRunningHooks()
	{
		// Requirement: R-E13
		contract().aHookRunsFromItsStartUntilItsCompletion();
	}
}
