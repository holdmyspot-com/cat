package com.holdmyspot.cat.claude.runner.test;

import com.holdmyspot.cat.claude.runner.ClaudeProcess;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.runner.fakes.test.ServedConversation;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import java.io.IOException;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests what a session that launched a Claude Code session reads from {@code request-session --session-id}, which
 * answers for every harness in the same way. Each test plays the Claude CLI with a {@link FakeHarnessCli} that prints
 * stream-json lines shaped like those of Claude Code 2.1.286, which reports the session's ID only in the {@code init}
 * event that starts its first turn.
 */
public final class ClaudeSessionIdTest
{
	private static final String NOT_REPORTED = "75|the harness has not reported the session ID yet\n";
	private static final String STATE_RUNNING = "{\"type\":\"system\",\"subtype\":\"session_state_changed\"," +
		"\"state\":\"running\",\"session_id\":\"s\"}";
	private static final String STATE_IDLE = "{\"type\":\"system\",\"subtype\":\"session_state_changed\"," +
		"\"state\":\"idle\",\"session_id\":\"s\"}";
	private static final String INIT = "{\"type\":\"system\",\"subtype\":\"init\"," +
		"\"claude_code_version\":\"2.1.286\",\"session_id\":\"s\"}";
	private static final String MESSAGE_START = "{\"type\":\"stream_event\",\"event\":{\"type\":\"message_start\"}," +
		"\"parent_tool_use_id\":null,\"session_id\":\"s\"}";
	private static final String ROOT_REPLY = "{\"type\":\"assistant\",\"message\":{\"role\":\"assistant\"," +
		"\"content\":[{\"type\":\"text\",\"text\":\"LAUNCHED\"}]},\"parent_tool_use_id\":null,\"session_id\":\"s\"}";
	private static final String ROOT_RESULT = "{\"type\":\"result\",\"subtype\":\"success\",\"is_error\":false," +
		"\"result\":\"LAUNCHED\",\"result_index\":0,\"session_id\":\"s\"}";

	/**
	 * Creates the test fixture.
	 */
	public ClaudeSessionIdTest()
	{
	}

	/**
	 * Verifies that a Claude Code session answers that its harness has not reported the ID until its first turn begins,
	 * and then gives the ID that the {@code init} event reported, as every harness's session does.
	 *
	 * @throws IOException if the conversation cannot be served
	 */
	@Test(timeOut = 30_000)
	public void givesIdOnceFirstTurnBegins() throws IOException
	{
		// Requirement: R-I12
		FakeHarnessCli claude = new FakeHarnessCli(_ ->
		{
		});
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ClaudeProcess process = new ClaudeProcess(new TestHarnessRunnerScope(), claude);
			ServedConversation conversation = ServedConversation.start(cleanup, process))
		{
			requireThat(conversation.sessionId(), "beforeFirstTurn").isEqualTo(NOT_REPORTED);
			claude.emit(STATE_RUNNING, INIT, MESSAGE_START, ROOT_REPLY, ROOT_RESULT, STATE_IDLE);

			conversation.send("{\"turn\": \"Reply LAUNCHED.\"}");

			requireThat(conversation.awaitSessionIdOtherThan(NOT_REPORTED), "afterFirstTurn").isEqualTo("0|s\n");
		}
	}

	/**
	 * Verifies that a Claude Code session whose conversation ended before its first turn says that its harness reported
	 * no ID and fails, so that a caller never waits for an ID that cannot come.
	 *
	 * @throws IOException if the conversation cannot be served
	 */
	@Test(timeOut = 30_000)
	public void failsWhenEndedBeforeFirstTurn() throws IOException
	{
		// Requirement: R-I12
		FakeHarnessCli claude = new FakeHarnessCli(_ ->
		{
		});
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ClaudeProcess process = new ClaudeProcess(new TestHarnessRunnerScope(), claude);
			ServedConversation conversation = ServedConversation.start(cleanup, process))
		{
			conversation.send("{\"end\": true}");

			requireThat(conversation.awaitSessionIdOtherThan(NOT_REPORTED), "afterEnd").
				isEqualTo("1|the conversation ended as completed before the harness reported a session ID\n");
		}
	}
}
