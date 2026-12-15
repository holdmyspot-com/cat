package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageLog;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;

import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests {@link SessionUsageRecord} and {@link SessionUsageLog}.
 */
public final class SessionUsageRecordTest
{
	private static final TokenUsage USAGE = new TokenUsage(1_000, 400, 200, 50);

	/**
	 * Creates the test.
	 */
	public SessionUsageRecordTest()
	{
	}

	/**
	 * Returns the record that the driver writes when an evaluator session starts.
	 *
	 * @param harness the harness
	 * @param sessionId the harness's session ID
	 * @return the record, without token counts
	 */
	private static SessionUsageRecord started(Harness harness, String sessionId)
	{
		return new SessionUsageRecord(harness, OptimizationStage.PROMPT_CERTIFICATION, "evaluator",
			"assertion-evaluator-low",
			sessionId, "model-a", "effort-a", null);
	}

	/**
	 * Verifies that a record holds its stage, role, agent, session ID, model and effort and no token counts before the
	 * session produces output.
	 */
	@Test
	public void recordExistsBeforeOutput()
	{
		// Requirement: R-E17
		SessionUsageRecord record = started(Harness.CLAUDE, "session-1");
		requireThat(record.harness(), "harness").isEqualTo(Harness.CLAUDE);
		requireThat(record.stage(), "stage").isEqualTo(OptimizationStage.PROMPT_CERTIFICATION);
		requireThat(record.role(), "role").isEqualTo("evaluator");
		requireThat(record.agent(), "agent").isEqualTo("assertion-evaluator-low");
		requireThat(record.sessionId(), "sessionId").isEqualTo("session-1");
		requireThat(record.model(), "model").isEqualTo("model-a");
		requireThat(record.effort(), "effort").isEqualTo("effort-a");
		requireThat(record.usage(), "usage").isNull();
		SessionUsageLog log = SessionUsageLog.EMPTY.with(record);
		requireThat(log.records(), "records").isEqualTo(List.of(record));
	}

	/**
	 * Verifies that the record of a session that ended gets the session's counts, and that an interrupted session's
	 * record is completed the same way.
	 */
	@Test
	public void recordGetsCountsAtEndAndInterruption()
	{
		// Requirement: R-E17
		SessionUsageRecord start = started(Harness.CODEX, "ended");
		SessionUsageRecord end = new SessionUsageRecord(Harness.CODEX, OptimizationStage.PROMPT_CERTIFICATION, "evaluator",
			"assertion-evaluator-low", "ended", "model-a", "effort-a", USAGE);
		SessionUsageLog ended = SessionUsageLog.EMPTY.with(start).with(end);
		requireThat(ended.records(), "ended").isEqualTo(List.of(end));

		TokenUsage partial = new TokenUsage(30, 0, 4, 0);
		SessionUsageRecord interrupted = new SessionUsageRecord(Harness.CODEX, OptimizationStage.PROMPT_CERTIFICATION,
			"evaluator", "assertion-evaluator-low", "cut", "model-a", "effort-a", partial);
		SessionUsageLog cut = SessionUsageLog.EMPTY.with(started(Harness.CODEX, "cut")).with(interrupted);
		requireThat(cut.records(), "cut").isEqualTo(List.of(interrupted));
	}

	/**
	 * Verifies that the counts reach the record whichever of its two writes arrives first.
	 */
	@Test
	public void completionMayArriveBeforeStart()
	{
		// Requirement: R-E17
		SessionUsageRecord end = new SessionUsageRecord(Harness.CODEX, OptimizationStage.PROMPT_CERTIFICATION, "evaluator",
			"assertion-evaluator-low", "early", "model-a", "effort-a", USAGE);
		SessionUsageLog log = SessionUsageLog.EMPTY.with(end).with(started(Harness.CODEX, "early"));
		requireThat(log.records(), "records").isEqualTo(List.of(end));
	}

	/**
	 * Verifies that a retry that starts a new session adds a record, and that a repeated session ID adds none.
	 */
	@Test
	public void retryAddsAndRepeatedIdDoesNot()
	{
		// Requirement: R-E17
		SessionUsageRecord first = started(Harness.CLAUDE, "first");
		SessionUsageRecord retry = started(Harness.CLAUDE, "retry");
		SessionUsageLog log = SessionUsageLog.EMPTY.with(first).with(retry);
		requireThat(log.records(), "afterRetry").isEqualTo(List.of(first, retry));

		SessionUsageLog repeated = log.with(first).with(retry).with(first);
		requireThat(repeated.records(), "afterRepeats").isEqualTo(List.of(first, retry));
	}

	/**
	 * Verifies that a session that two phases ran in, such as a contract author that a correction turn resumed, is one
	 * session whose counts are the later phase's cumulative counts, not the first phase's counts and not their sum.
	 */
	@Test
	public void resumedSessionKeepsItsCumulativeCounts()
	{
		// Requirement: R-E17
		TokenUsage firstPhase = new TokenUsage(10, 0, 5, 0);
		TokenUsage cumulative = new TokenUsage(13, 0, 8, 0);
		SessionUsageRecord first = started(Harness.CLAUDE, "author").withUsage(firstPhase);
		SessionUsageRecord second = started(Harness.CLAUDE, "author").withUsage(cumulative);

		SessionUsageLog log = SessionUsageLog.EMPTY.with(started(Harness.CLAUDE, "author")).with(first).
			with(started(Harness.CLAUDE, "author")).with(second);

		requireThat(log.records(), "records").isEqualTo(List.of(second));
	}

	/**
	 * Verifies that the same session ID under two harnesses names two sessions, and that records without a session
	 * ID are never taken to repeat one another.
	 */
	@Test
	public void idIsPerHarnessMissingIdsNeverMerge()
	{
		// Requirement: R-E17
		SessionUsageRecord claude = started(Harness.CLAUDE, "same");
		SessionUsageRecord codex = started(Harness.CODEX, "same");
		requireThat(SessionUsageLog.EMPTY.with(claude).with(codex).records(), "perHarness").
			isEqualTo(List.of(claude, codex));

		SessionUsageRecord unidentified = started(Harness.CLAUDE, null);
		requireThat(SessionUsageLog.EMPTY.with(unidentified).with(unidentified).records(), "unidentified").
			isEqualTo(List.of(unidentified, unidentified));
	}

	/**
	 * Verifies that a record rejects values that cannot describe a session.
	 */
	@Test
	public void recordRejectsInvalidValues()
	{
		// Requirement: R-E17
		boolean rejected = true;
		try
		{
			new SessionUsageRecord(null, OptimizationStage.LINT, "evaluator", null, "id", "model", "effort", null);
			rejected = false;
		}
		catch (NullPointerException _)
		{
			// Expected
		}
		requireThat(rejected, "nullHarnessRejected").isTrue();
		try
		{
			new SessionUsageRecord(Harness.CLAUDE, null, "evaluator", null, "id", "model", "effort", null);
			rejected = false;
		}
		catch (NullPointerException _)
		{
			// Expected
		}
		requireThat(rejected, "nullStageRejected").isTrue();
		try
		{
			new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.LINT, " ", null, "id", "model", "effort", null);
			rejected = false;
		}
		catch (IllegalArgumentException _)
		{
			// Expected
		}
		requireThat(rejected, "blankRoleRejected").isTrue();
		try
		{
			new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.LINT, "evaluator", "", "id", "model", "effort", null);
			rejected = false;
		}
		catch (IllegalArgumentException _)
		{
			// Expected
		}
		requireThat(rejected, "blankAgentRejected").isTrue();
	}

	/**
	 * Verifies that the records of one harness session, which a resumed trial writes again, describe one session of
	 * one task: the record keeps the trial and the first action that were recorded first, and holds each model request
	 * once, where a request that the later record reports again takes the later counts.
	 */
	@Test
	public void resumedSessionCountsEachRequestOnce()
	{
		TrialKey trial = new TrialKey(Purpose.DEVELOPMENT, 1, Sha256.of(new byte[]{1}), "formatting", 1);
		SessionUsageRecord started = new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT, "trial",
			null, "session-1", "model-a", "effort-a", null).withTask(trial);
		RequestUsage first = new RequestUsage("request-1", new TokenUsage(100, 0, 10, 2));
		RequestUsage second = new RequestUsage("request-2", new TokenUsage(120, 100, 5, 0));
		RequestUsage secondAgain = new RequestUsage("request-2", new TokenUsage(120, 100, 8, 0));
		RequestUsage third = new RequestUsage("request-3", new TokenUsage(140, 120, 6, 1));
		SessionUsageRecord interrupted = started.withUsage(new TokenUsage(220, 100, 15, 2)).
			withObserved("Read", List.of(first, second));
		SessionUsageRecord resumed = new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT, "trial",
			null, "session-1", "model-a", "effort-a", new TokenUsage(360, 220, 24, 3)).
			withObserved("Bash", List.of(secondAgain, third));

		SessionUsageLog log = SessionUsageLog.EMPTY.with(started).with(interrupted).with(resumed);

		requireThat(log.records().size(), "sessions").isEqualTo(1);
		SessionUsageRecord merged = log.records().getFirst();
		requireThat(merged.task(), "task").isEqualTo(trial);
		requireThat(merged.firstAction(), "firstAction").isEqualTo("Read");
		requireThat(merged.usage(), "usage").isEqualTo(new TokenUsage(360, 220, 24, 3));
		requireThat(merged.requests(), "requests").isEqualTo(List.of(first, secondAgain, third));
	}

	/**
	 * Verifies that the records of one harness session, which a resumed trial writes again, hold the tool call count of
	 * the latest record that shows one: a later count replaces an earlier one, and a record that shows none, such as
	 * that of an interrupted session, does not erase one that an earlier record showed.
	 */
	@Test
	public void resumedSessionKeepsLatestToolCallCount()
	{
		SessionUsageRecord started = new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT, "trial",
			null, "session-1", "model-a", "effort-a", null);
		requireThat(started.toolCalls(), "startedToolCalls").isNull();
		SessionUsageRecord first = started.withToolCalls(3);
		SessionUsageRecord interrupted = started.withUsage(new TokenUsage(10, 0, 5, 0));
		SessionUsageRecord resumed = started.withToolCalls(7);

		SessionUsageRecord replaced = SessionUsageLog.EMPTY.with(started).with(first).with(resumed).records().
			getFirst();
		requireThat(replaced.toolCalls(), "replaced").isEqualTo(7);
		SessionUsageRecord kept = SessionUsageLog.EMPTY.with(started).with(first).with(interrupted).records().
			getFirst();
		requireThat(kept.toolCalls(), "kept").isEqualTo(3);
		requireThat(SessionUsageLog.EMPTY.with(started).with(interrupted).records().getFirst().toolCalls(),
			"neverShown").isNull();
	}

	/**
	 * Verifies that a negative tool call count is rejected.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void negativeToolCallCountIsRejected()
	{
		new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT, "trial", null, "session-1", "model-a",
			"effort-a", null).withToolCalls(-1);
	}

	/**
	 * Verifies that the model and the effort that a session was observed to run under are kept when the records of the
	 * session merge, that a record that shows none does not erase them, and that a blank value is rejected.
	 */
	@Test
	public void observedModelSurvivesMerge()
	{
		// Requirement: R-I197
		SessionUsageRecord started = started(Harness.CLAUDE, "session-1");
		SessionUsageRecord observed = started.withObservedModel("concrete-model", "high");
		SessionUsageRecord interrupted = started.withUsage(new TokenUsage(10, 0, 5, 0));

		SessionUsageRecord merged = SessionUsageLog.EMPTY.with(started).with(observed).with(interrupted).records().
			getFirst();

		requireThat(started.observedModel(), "startedModel").isNull();
		requireThat(merged.observedModel(), "model").isEqualTo("concrete-model");
		requireThat(merged.observedEffort(), "effort").isEqualTo("high");
		requireThat(merged.model(), "configuredModel").isEqualTo("model-a");
		requireThat(started.withObservedModel(null, null).observedModel(), "none").isNull();
	}

	/**
	 * Verifies that a blank observed model is rejected.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void blankObservedModelIsRejected()
	{
		started(Harness.CLAUDE, "session-1").withObservedModel(" ", null);
	}
}
