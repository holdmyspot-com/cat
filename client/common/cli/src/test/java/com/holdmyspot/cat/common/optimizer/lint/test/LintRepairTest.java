package com.holdmyspot.cat.common.optimizer.lint.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintRepair;
import com.holdmyspot.cat.common.optimizer.lint.LintRound;
import com.holdmyspot.cat.common.optimizer.lint.LintRound.Outcome;

import java.util.List;

import org.testng.annotations.Test;

/**
 * Tests the lint repair loop of a prompt test: its notice, its rounds, its pauses and the user's choices.
 */
public final class LintRepairTest
{
	private static final String TEST = "shipment_time";
	private static final LintFinding NEVER_PASSES = new LintFinding(LintFinding.Kind.NEVER_PASSES, "states_day",
		List.of(0, 1, 2, 3), "never passed (0 of 4 lint trials; the replies state only the time)");
	private static final LintFailure SUFFICIENCY = new LintFailure(TEST, LintCheck.SUFFICIENCY,
		"Boundary class `late` has too few test cases for a verdict.");

	/**
	 * Creates the test.
	 */
	public LintRepairTest()
	{
	}

	/**
	 * Verifies that the summary before a round names the test, each check and finding with its evidence, the round and
	 * that the contract author is revising the test, and names no part.
	 */
	@Test
	public void noticeNamesTestCheckAndEvidence()
	{
		// Requirement: R-I96
		LintRepair repair = LintRepair.start(TEST);
		String notice = repair.notice(List.of(SUFFICIENCY), List.of(NEVER_PASSES));
		requireThat(notice, "notice").isEqualTo("Lint: in prompt test `shipment_time`, the sufficiency check " +
			"failed: Boundary class `late` has too few test cases for a verdict.; assertion `states_day`: never " +
			"passed (0 of 4 lint trials; the replies state only the time) The contract author is revising the test " +
			"(round 1).");
		requireThat(notice, "notice").doesNotContain("held-out").doesNotContain("development");

		LintRepair second = repair.ended(Outcome.REVISED, "The turns no longer hide the day.", true);
		requireThat(second.notice(List.of(), List.of(NEVER_PASSES)), "second").endsWith("(round 2).");
	}

	/**
	 * Verifies that a round that leaves the test passing ends the loop.
	 */
	@Test
	public void passingRoundEndsTheLoop()
	{
		// Requirement: R-I96
		LintRepair repair = LintRepair.start(TEST).ended(Outcome.REVISED, "Fixed the turns.", false);
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.PASSED);
		requireThat(repair.rounds(), "rounds").isEqualTo(List.of(new LintRound(1, Outcome.REVISED,
			"Fixed the turns.")));
	}

	/**
	 * Verifies that three consecutive failing rounds pause the loop, that continuing allows three more, and that a
	 * described change reaches the next round as its feedback.
	 */
	@Test
	public void threeFailingRoundsPauseTheLoop()
	{
		// Requirement: R-I96
		LintRepair repair = LintRepair.start(TEST);
		for (int i = 0; i < 2; ++i)
		{
			repair = repair.ended(Outcome.REVISED, "Tried again.", true);
			requireThat(repair.state(), "state").isEqualTo(LintRepair.State.DUE);
		}
		repair = repair.ended(Outcome.REFUSED, "The round changed a requirement.", true);
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.STALLED);
		requireThat(repair.pauseMessage(), "pauseMessage").contains("`shipment_time`").contains("3 consecutive").
			contains("3 more rounds").contains("request-changes").contains("`stop`");

		LintRepair continued = repair.continueRounds();
		requireThat(continued.state(), "continued").isEqualTo(LintRepair.State.DUE);
		for (int i = 0; i < 2; ++i)
		{
			continued = continued.ended(Outcome.REVISED, "Tried again.", true);
			requireThat(continued.state(), "continuedState").isEqualTo(LintRepair.State.DUE);
		}
		continued = continued.ended(Outcome.REVISED, "Tried again.", true);
		requireThat(continued.state(), "continuedState").isEqualTo(LintRepair.State.STALLED);

		LintRepair revised = repair.revise("Let the turns ask for the weekday.");
		requireThat(revised.state(), "revised").isEqualTo(LintRepair.State.DUE);
		requireThat(revised.feedback(), "feedback").isEqualTo("Let the turns ask for the weekday.");
		LintRepair afterFeedback = revised.ended(Outcome.REVISED, "Asked for the weekday.", true);
		requireThat(afterFeedback.feedback(), "afterFeedback").isEmpty();
		requireThat(afterFeedback.state(), "afterFeedbackState").isEqualTo(LintRepair.State.STALLED);
	}

	/**
	 * Verifies that feedback that the user gives while a round is due reaches that round, and adds to earlier
	 * feedback.
	 */
	@Test
	public void feedbackReachesTheDueRound()
	{
		// Requirement: R-I96
		LintRepair repair = LintRepair.start(TEST).revise("Use weekdays.").revise("Keep the time zone.");
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.DUE);
		requireThat(repair.feedback(), "feedback").isEqualTo("Use weekdays.\n\nKeep the time zone.");
		requireThat(repair.allowedRounds(), "allowedRounds").isEqualTo(LintRepair.ROUNDS_BEFORE_PAUSE);
	}

	/**
	 * Verifies that a round's failed session is started again 3 times, then the loop offers retry and stop, and that
	 * retry allows 3 more retries.
	 */
	@Test
	public void failedSessionRetriesThreeTimes()
	{
		// Requirement: R-I96
		LintRepair repair = LintRepair.start(TEST);
		for (int i = 0; i < LintRepair.SESSION_RETRIES; ++i)
		{
			repair = repair.sessionFailed();
			requireThat(repair.state(), "state").isEqualTo(LintRepair.State.DUE);
		}
		repair = repair.sessionFailed();
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.SESSION_FAILED);
		requireThat(repair.pauseMessage(), "pauseMessage").contains("round 1").contains("`retry`").
			contains("`stop`");
		requireThat(repair.rounds(), "rounds").isEmpty();

		LintRepair retried = repair.retry();
		requireThat(retried.state(), "retried").isEqualTo(LintRepair.State.DUE);
		requireThat(retried.failedSessions(), "failedSessions").isEqualTo(0);
	}

	/**
	 * Verifies that a round that reports that a requirement must change pauses the loop with the round's reasons.
	 */
	@Test
	public void requirementChangePausesTheLoop()
	{
		// Requirement: R-I96
		LintRepair repair = LintRepair.start(TEST).ended(Outcome.REQUIREMENT_CHANGE,
			"The requirement names an hour that no reply can state.", true);
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.REQUIREMENT_CHANGE);
		requireThat(repair.pauseMessage(), "pauseMessage").contains("requirement must change").
			contains("no reply can state");
	}

	/**
	 * Verifies that a refused round cannot leave the test passing.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void refusedRoundLeavesTheTestFailing()
	{
		// Requirement: R-I96
		LintRepair.start(TEST).ended(Outcome.REFUSED, "The round changed `p_min`.", false);
	}
}
