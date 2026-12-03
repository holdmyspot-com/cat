package com.holdmyspot.cat.common.optimizer.lint.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintRepair;
import com.holdmyspot.cat.common.optimizer.lint.LintRepair.SessionFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintRound;
import com.holdmyspot.cat.common.optimizer.lint.LintRound.Outcome;
import com.holdmyspot.cat.common.optimizer.lint.TestLint;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.testng.annotations.Test;

/**
 * Tests the lint repair loop of a campaign's failing prompt tests: its notice, its rounds, its pauses and the user's
 * choices.
 */
public final class LintRepairTest
{
	private static final String TEST = "shipment_time";
	private static final String OTHER = "delivery_window";
	private static final LintFinding NEVER_PASSES = new LintFinding(LintFinding.Kind.NEVER_PASSES, "states_day",
		List.of(0, 1, 2, 3), "never passed (0 of 4 lint trials; the replies state only the time)");
	private static final LintFailure SUFFICIENCY = new LintFailure(TEST, LintCheck.SUFFICIENCY,
		"Boundary class `late` has too few test cases for a verdict.");
	private static final LintFailure OTHER_SUFFICIENCY = new LintFailure(OTHER, LintCheck.SUFFICIENCY,
		"The test has too few distinct expected outcomes to reach a verdict.");

	/**
	 * Creates the test.
	 */
	public LintRepairTest()
	{
	}

	/**
	 * Returns how a round ended for a test.
	 *
	 * @param repair  the loop whose due round ended
	 * @param test    the prompt test
	 * @param outcome how the round ended for the test
	 * @param detail  the reasons or problems
	 * @return the round's ending
	 */
	private static LintRound result(LintRepair repair, String test, Outcome outcome, String detail)
	{
		return new LintRound(repair.nextRound(), test, outcome, detail);
	}

	/**
	 * Returns the loop after a round that revised one test and left it failing.
	 *
	 * @param repair the loop whose round is due
	 * @return the loop
	 */
	private static LintRepair failedAgain(LintRepair repair)
	{
		return repair.ended(List.of(result(repair, TEST, Outcome.REVISED, "Tried again.")), Set.of(TEST));
	}

	/**
	 * Verifies that the summary before a round names the test, each check and finding with its evidence in sentences,
	 * the round and that the contract author is revising the test, and names no part.
	 */
	@Test
	public void noticeNamesTestCheckAndEvidence()
	{
		// Requirement: R-I96
		LintRepair repair = LintRepair.start();
		String notice = repair.notice(List.of(new TestLint(TEST, List.of(SUFFICIENCY), List.of(NEVER_PASSES))));
		requireThat(notice, "notice").isEqualTo("Lint: in prompt test `shipment_time`, the sufficiency check " +
			"failed: Boundary class `late` has too few test cases for a verdict. Lint trials showed: never passed " +
			"(0 of 4 lint trials; the replies state only the time). The contract author is revising the test " +
			"(round 1).");
		requireThat(notice, "notice").doesNotContain("held-out").doesNotContain("development").doesNotContain(".;");

		LintRepair second = failedAgain(repair);
		requireThat(second.notice(List.of(new TestLint(TEST, List.of(), List.of(NEVER_PASSES)))), "second").
			endsWith("(round 2).");
	}

	/**
	 * Verifies that one round repairs every failing test, so that its summary names each of them.
	 */
	@Test
	public void noticeNamesEveryFailingTest()
	{
		// Requirement: R-I96
		String notice = LintRepair.start().notice(List.of(new TestLint(TEST, List.of(SUFFICIENCY), List.of()),
			new TestLint(OTHER, List.of(OTHER_SUFFICIENCY), List.of())));
		requireThat(notice, "notice").isEqualTo("Lint: in prompt test `shipment_time`, the sufficiency check " +
			"failed: Boundary class `late` has too few test cases for a verdict. In prompt test `delivery_window`, " +
			"the sufficiency check failed: The test has too few distinct expected outcomes to reach a verdict. The " +
			"contract author is revising the tests (round 1).");
	}

	/**
	 * Verifies that a round that leaves no test failing ends the loop, and that each test's earlier rounds hold only
	 * its own endings.
	 */
	@Test
	public void passingRoundEndsTheLoop()
	{
		// Requirement: R-I96
		LintRepair start = LintRepair.start();
		LintRound fixed = result(start, TEST, Outcome.REVISED, "Fixed the turns.");
		LintRound other = result(start, OTHER, Outcome.SOUND, "The flag shows what the prompt makes the agent do.");
		LintRepair repair = start.ended(List.of(fixed, other), Set.of());
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.PASSED);
		requireThat(repair.rounds(), "rounds").isEqualTo(List.of(fixed, other));
		requireThat(repair.earlier(TEST), "earlier").isEqualTo(List.of(fixed));
		requireThat(repair.earlier(OTHER), "earlierOther").isEqualTo(List.of(other));
	}

	/**
	 * Verifies that the loop pauses after three consecutive rounds that leave one test failing, counting each test's
	 * rounds on their own, and that a test that passed a round counts again from 1 when it fails again.
	 */
	@Test
	public void threeRoundsFailingOneTestPause()
	{
		// Requirement: R-I96
		LintRepair repair = LintRepair.start();
		repair = repair.ended(List.of(result(repair, TEST, Outcome.REVISED, "Tried."),
			result(repair, OTHER, Outcome.REVISED, "Tried.")), Set.of(TEST, OTHER));
		requireThat(repair.failingRounds(), "failingRounds").isEqualTo(Map.of(TEST, 1, OTHER, 1));
		repair = repair.ended(List.of(result(repair, TEST, Outcome.REVISED, "Tried again."),
			result(repair, OTHER, Outcome.REVISED, "Fixed.")), Set.of(TEST));
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.DUE);
		repair = repair.ended(List.of(result(repair, TEST, Outcome.REFUSED, "The round changed a requirement.")),
			Set.of(TEST, OTHER));
		requireThat(repair.failingRounds(), "failingRounds").isEqualTo(Map.of(TEST, 3, OTHER, 1));
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.STALLED);
		requireThat(repair.pauseMessage(), "pauseMessage").contains("`shipment_time`").
			doesNotContain("`delivery_window`").contains("3 consecutive").contains("3 more rounds").
			contains("request-changes").contains("`stop`");
	}

	/**
	 * Verifies that continuing the paused loop allows three more rounds, and that a described change reaches the next
	 * round as its feedback and also allows three more.
	 */
	@Test
	public void eachChoiceAllowsThreeMoreRounds()
	{
		// Requirement: R-I96
		LintRepair repair = LintRepair.start();
		for (int i = 0; i < LintRepair.ROUNDS_BEFORE_PAUSE; ++i)
			repair = failedAgain(repair);
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.STALLED);

		LintRepair continued = repair.continueRounds();
		requireThat(continued.state(), "continued").isEqualTo(LintRepair.State.DUE);
		for (int i = 1; i < LintRepair.ROUNDS_BEFORE_PAUSE; ++i)
		{
			continued = failedAgain(continued);
			requireThat(continued.state(), "continuedState").isEqualTo(LintRepair.State.DUE);
		}
		continued = failedAgain(continued);
		requireThat(continued.state(), "continuedState").isEqualTo(LintRepair.State.STALLED);

		LintRepair revised = repair.revise("Let the turns ask for the weekday.");
		requireThat(revised.state(), "revised").isEqualTo(LintRepair.State.DUE);
		requireThat(revised.feedback(), "feedback").isEqualTo("Let the turns ask for the weekday.");
		LintRepair afterFeedback = failedAgain(revised);
		requireThat(afterFeedback.feedback(), "afterFeedback").isEmpty();
		requireThat(afterFeedback.state(), "afterFeedbackState").isEqualTo(LintRepair.State.DUE);
		afterFeedback = failedAgain(afterFeedback);
		requireThat(afterFeedback.state(), "afterFeedbackState").isEqualTo(LintRepair.State.DUE);
		afterFeedback = failedAgain(afterFeedback);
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
		LintRepair repair = LintRepair.start().revise("Use weekdays.").revise("Keep the time zone.");
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.DUE);
		requireThat(repair.feedback(), "feedback").isEqualTo("Use weekdays.\n\nKeep the time zone.");
	}

	/**
	 * Verifies that a round's failed session is started again 3 times, then the loop offers retry and stop, and that
	 * retry allows 3 more retries.
	 */
	@Test
	public void failedSessionRetriesThreeTimes()
	{
		// Requirement: R-I96
		LintRepair repair = LintRepair.start();
		for (int i = 0; i < LintRepair.SESSION_RETRIES; ++i)
		{
			repair = repair.sessionFailed(SessionFailure.REPEATABLE, "The session crashed.");
			requireThat(repair.state(), "state").isEqualTo(LintRepair.State.DUE);
		}
		repair = repair.sessionFailed(SessionFailure.REPEATABLE, "The session crashed.");
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.SESSION_FAILED);
		requireThat(repair.pauseMessage(), "pauseMessage").contains("round 1").contains("The session crashed.").
			contains("`retry`").contains("`stop`");
		requireThat(repair.rounds(), "rounds").isEmpty();

		LintRepair retried = repair.retry();
		requireThat(retried.state(), "retried").isEqualTo(LintRepair.State.DUE);
		requireThat(retried.failedSessions(), "failedSessions").isEqualTo(0);
	}

	/**
	 * Verifies that an interruption by CAT records no failure, so that the round stays due with all of its retries.
	 */
	@Test
	public void interruptionRecordsNoFailure()
	{
		// Requirement: R-I96
		LintRepair repair = LintRepair.start();
		for (int i = 0; i <= LintRepair.SESSION_RETRIES; ++i)
			repair = repair.sessionFailed(SessionFailure.INTERRUPTED, "CAT interrupted the session.");
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.DUE);
		requireThat(repair.failedSessions(), "failedSessions").isEqualTo(0);
		requireThat(repair.sessionFailure(), "sessionFailure").isEmpty();
	}

	/**
	 * Verifies that a failure that no new session can change offers retry and stop at once.
	 */
	@Test
	public void finalFailurePausesAtOnce()
	{
		// Requirement: R-I96
		LintRepair repair = LintRepair.start().sessionFailed(SessionFailure.FINAL,
			"The harness does not support the binding.");
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.SESSION_FAILED);
		requireThat(repair.failedSessions(), "failedSessions").isEqualTo(1);
		requireThat(repair.pauseMessage(), "pauseMessage").contains("does not support the binding").
			contains("`retry`").contains("`stop`");
		requireThat(repair.retry().state(), "retried").isEqualTo(LintRepair.State.DUE);
	}

	/**
	 * Verifies that a round that reports that a requirement must change pauses the loop with the round's reasons.
	 */
	@Test
	public void requirementChangePausesTheLoop()
	{
		// Requirement: R-I96
		LintRepair start = LintRepair.start();
		LintRepair repair = start.ended(List.of(result(start, TEST, Outcome.REQUIREMENT_CHANGE,
			"The requirement names an hour that no reply can state."), result(start, OTHER, Outcome.REVISED,
			"Fixed.")), Set.of(TEST));
		requireThat(repair.state(), "state").isEqualTo(LintRepair.State.REQUIREMENT_CHANGE);
		requireThat(repair.pauseMessage(), "pauseMessage").contains("requirement must change").
			contains("`shipment_time`").contains("no reply can state").doesNotContain("`delivery_window`");
	}

	/**
	 * Verifies that a refused round cannot leave its test passing.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void refusedRoundLeavesTheTestFailing()
	{
		// Requirement: R-I96
		LintRepair start = LintRepair.start();
		start.ended(List.of(result(start, TEST, Outcome.REFUSED, "The round changed `p_min`.")), Set.of());
	}
}
