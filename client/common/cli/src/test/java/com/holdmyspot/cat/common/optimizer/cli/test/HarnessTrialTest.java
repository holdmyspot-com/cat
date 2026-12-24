package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.secrets.HarnessTrialSecrets;

import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.testng.annotations.Test;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the record with which the installed harness's trial delivers a finished trial to the owner.
 */
public final class HarnessTrialTest
{
	/**
	 * Verifies that the record carries the number of tool calls of the root agent and its subagents, which is more than
	 * the root agent's calls that the result lists.
	 */
	@Test
	public void resultCarriesCallsOfAllAgents()
	{
		ObjectNode message = resultMessage(OptionalInt.of(3));

		requireThat(message.path("type").asString(), "type").isEqualTo("result");
		requireThat(message.path("session").path("tool_calls").size(), "rootCalls").isEqualTo(1);
		requireThat(message.path("all_agents_tool_calls").asInt(), "allAgentsToolCalls").isEqualTo(3);
	}

	/**
	 * Verifies that the record states no number of tool calls, rather than zero, when the trial cannot tell it.
	 */
	@Test
	public void resultOmitsUnknownCallCount()
	{
		ObjectNode message = resultMessage(OptionalInt.empty());

		requireThat(message.has("all_agents_tool_calls"), "hasAllAgentsToolCalls").isFalse();
	}

	/**
	 * Builds the record of a completed trial whose root agent made one tool call.
	 *
	 * @param toolCallCount the number of tool calls that the trial reports
	 * @return the record
	 */
	private static ObjectNode resultMessage(OptionalInt toolCallCount)
	{
		SessionResult result = new SessionResult.Completed(Path.of("transcript.jsonl"), List.of(List.of("reply")),
			Path.of("effects"), Path.of("initial-project"), "model", "low", null, List.of(), "harness",
			List.of(new ToolCall("Agent", null, null)));
		try (TestJvmScope scope = new TestJvmScope())
		{
			return HarnessTrialSecrets.getHarnessTrialAccess().resultMessage(scope.json(),
				new FinishedTrial(result, toolCallCount), result);
		}
	}

	/**
	 * A trial that has ended.
	 *
	 * @param result        how the trial ended
	 * @param toolCallCount the number of tool calls of the root agent and its subagents, or empty if unknown
	 */
	private record FinishedTrial(SessionResult result, OptionalInt toolCallCount) implements SessionHandle
	{
		@Override
		public CompletionStage<SessionResult> completion()
		{
			return CompletableFuture.completedStage(result);
		}

		@Override
		public void interrupt()
		{
			// The trial has ended, so there is nothing to stop.
		}
	}
}
