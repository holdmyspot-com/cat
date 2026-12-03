package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

/**
 * The lint repair loop of one prompt test that fails lint: its rounds, and whether the next round is due or the loop
 * waits for the user.
 * <p>
 * Each round is a contract author session. CAT announces a due round before it starts it. After
 * {@value #ROUNDS_BEFORE_PAUSE} consecutive rounds that leave the test failing, the loop pauses until the user
 * continues it for {@value #ROUNDS_BEFORE_PAUSE} more rounds, describes a change that becomes the next round's
 * feedback, or stops the campaign. A round's session that fails is started again up to
 * {@value #SESSION_RETRIES} more times; after that, the loop pauses until the user retries or stops. A round that
 * reports that a requirement must change pauses the loop as a test revision does.
 * <p>
 * <b>Thread Safety:</b> This class is immutable.
 *
 * @param test           the prompt test
 * @param rounds         the test's earlier rounds, in order
 * @param failingRounds  the number of consecutive rounds, up to the latest, that left the test failing
 * @param allowedRounds  the number of consecutive failing rounds after which the loop pauses
 * @param failedSessions the number of times that the due round's session failed
 * @param feedback       the user's feedback for the due round, or an empty string if there is none
 * @param state          whether the next round is due or the loop waits for the user
 */
public record LintRepair(String test, List<LintRound> rounds, int failingRounds, int allowedRounds,
	int failedSessions, String feedback, State state)
{
	/**
	 * The number of consecutive rounds that leave a test failing before the loop pauses, and the number of rounds that
	 * continuing the loop allows.
	 */
	public static final int ROUNDS_BEFORE_PAUSE = 3;
	/**
	 * The number of times that a round's failed session is started again before the loop pauses.
	 */
	public static final int SESSION_RETRIES = 3;

	/**
	 * Creates a loop.
	 *
	 * @param test           the prompt test
	 * @param rounds         the test's earlier rounds, in order
	 * @param failingRounds  the number of consecutive rounds, up to the latest, that left the test failing
	 * @param allowedRounds  the number of consecutive failing rounds after which the loop pauses
	 * @param failedSessions the number of times that the due round's session failed
	 * @param feedback       the user's feedback for the due round, or an empty string if there is none
	 * @param state          whether the next round is due or the loop waits for the user
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code test} is blank, a count is negative, {@code failingRounds} exceeds
	 *                                  the number of rounds, or the rounds are not numbered 1, 2 and so on
	 */
	public LintRepair
	{
		requireThat(test, "test").isNotBlank();
		rounds = List.copyOf(rounds);
		requireThat(failingRounds, "failingRounds").isNotNegative().isLessThanOrEqualTo(rounds.size(),
			"rounds.size()");
		requireThat(allowedRounds, "allowedRounds").isPositive();
		requireThat(failedSessions, "failedSessions").isNotNegative();
		requireThat(feedback, "feedback").isNotNull();
		requireThat(state, "state").isNotNull();
		for (int i = 0; i < rounds.size(); ++i)
			requireThat(rounds.get(i).number(), "rounds[" + i + "].number()").isEqualTo(i + 1);
	}

	/**
	 * Returns the loop of a test that has just failed lint, whose first round is due.
	 *
	 * @param test the prompt test
	 * @return the loop
	 * @throws NullPointerException     if {@code test} is null
	 * @throws IllegalArgumentException if {@code test} is blank
	 */
	public static LintRepair start(String test)
	{
		return new LintRepair(test, List.of(), 0, ROUNDS_BEFORE_PAUSE, 0, "", State.DUE);
	}

	/**
	 * Returns the number of the next round.
	 *
	 * @return the number, from 1
	 */
	public int nextRound()
	{
		return rounds.size() + 1;
	}

	/**
	 * Returns the summary that CAT returns before the next round starts.
	 *
	 * @param failures the test's lint check failures
	 * @param findings the test's lint trial findings
	 * @return the summary, which names the test, each failed check or finding with its evidence, and that the contract
	 *   author is revising the test
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if both lists are empty
	 */
	public String notice(List<LintFailure> failures, List<LintFinding> findings)
	{
		requireThat(failures, "failures").isNotNull();
		requireThat(findings, "findings").isNotNull();
		if (failures.isEmpty() && findings.isEmpty())
			throw new IllegalArgumentException("The test has no failure or finding to repair");
		StringJoiner evidence = new StringJoiner("; ");
		for (LintFailure failure : failures)
			evidence.add("the " + failure.check() + " check failed: " + failure.evidence());
		for (LintFinding finding : findings)
		{
			if (finding.assertionId().isEmpty())
				evidence.add(finding.reason());
			else
				evidence.add("assertion `" + finding.assertionId() + "`: " + finding.reason());
		}
		return "Lint: in prompt test `" + test + "`, " + evidence + " The contract author is revising the test " +
			"(round " + nextRound() + ").";
	}

	/**
	 * Returns the loop after the due round's session failed.
	 *
	 * @return the loop, which waits for the user to retry or stop once the session failed
	 *   {@value #SESSION_RETRIES} more times than its first start
	 * @throws IllegalStateException if no round is due
	 */
	public LintRepair sessionFailed()
	{
		requireDue();
		int failed = failedSessions + 1;
		State next = State.DUE;
		if (failed > SESSION_RETRIES)
			next = State.SESSION_FAILED;
		return new LintRepair(test, rounds, failingRounds, allowedRounds, failed, feedback, next);
	}

	/**
	 * Returns the loop after the due round ended.
	 *
	 * @param outcome how the round ended
	 * @param detail  the contract author's reasons, or the problems of a refused round
	 * @param failing {@code true} if the test still fails lint after the round
	 * @return the loop: done when the test passes, waiting for the user when the round reported that a requirement must
	 *   change or when the test failed {@link #allowedRounds()} consecutive rounds, and otherwise with the next round
	 *   due
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code detail} is blank, or the round was refused or reported a requirement
	 *                                  change and {@code failing} is {@code false}
	 * @throws IllegalStateException    if no round is due
	 */
	public LintRepair ended(LintRound.Outcome outcome, String detail, boolean failing)
	{
		requireDue();
		requireThat(outcome, "outcome").isNotNull();
		if (outcome == LintRound.Outcome.REFUSED || outcome == LintRound.Outcome.REQUIREMENT_CHANGE)
			requireThat(failing, "failing").isTrue();
		List<LintRound> after = new ArrayList<>(rounds);
		after.add(new LintRound(nextRound(), outcome, detail));
		if (!failing)
			return new LintRepair(test, after, 0, allowedRounds, 0, "", State.PASSED);
		int failed = failingRounds + 1;
		State next;
		if (outcome == LintRound.Outcome.REQUIREMENT_CHANGE)
			next = State.REQUIREMENT_CHANGE;
		else if (failed >= allowedRounds)
			next = State.STALLED;
		else
			next = State.DUE;
		return new LintRepair(test, after, failed, allowedRounds, 0, "", next);
	}

	/**
	 * Returns the loop after the user chose to continue it.
	 *
	 * @return the loop, whose next round is due and which pauses again after {@value #ROUNDS_BEFORE_PAUSE} more
	 *   consecutive rounds that leave the test failing
	 * @throws IllegalStateException if the loop does not wait for the user after its failing rounds
	 */
	public LintRepair continueRounds()
	{
		requireState(State.STALLED);
		return new LintRepair(test, rounds, failingRounds, failingRounds + ROUNDS_BEFORE_PAUSE, 0, feedback,
			State.DUE);
	}

	/**
	 * Returns the loop after the user described a change for the next round, or added feedback to the due round.
	 *
	 * @param change the user's feedback
	 * @return the loop, whose next round is due and receives the feedback. When the loop waited after its failing
	 *   rounds, it allows one more failing round before it pauses again.
	 * @throws NullPointerException     if {@code change} is null
	 * @throws IllegalArgumentException if {@code change} is blank
	 * @throws IllegalStateException    if no round is due and the loop does not wait after its failing rounds
	 */
	public LintRepair revise(String change)
	{
		requireThat(change, "change").isNotBlank();
		int allowed = allowedRounds;
		if (state == State.STALLED)
			allowed = failingRounds + 1;
		else
			requireDue();
		String combined = change.strip();
		if (!feedback.isEmpty())
			combined = feedback + "\n\n" + combined;
		return new LintRepair(test, rounds, failingRounds, allowed, failedSessions, combined, State.DUE);
	}

	/**
	 * Returns the loop after the user chose to retry the round whose session failed.
	 *
	 * @return the loop, whose round is due with {@value #SESSION_RETRIES} more retries
	 * @throws IllegalStateException if the loop does not wait after a failed session
	 */
	public LintRepair retry()
	{
		requireState(State.SESSION_FAILED);
		return new LintRepair(test, rounds, failingRounds, allowedRounds, 0, feedback, State.DUE);
	}

	/**
	 * Returns the message that the pause of the loop shows.
	 *
	 * @return the message, which names the test and the choices
	 * @throws IllegalStateException if the loop does not wait for the user
	 */
	public String pauseMessage()
	{
		return switch (state)
		{
			case STALLED -> "Lint paused: prompt test `" + test + "` still fails lint after " + failingRounds +
				" consecutive repair rounds. Continue for " + ROUNDS_BEFORE_PAUSE + " more rounds, describe a " +
				"change with `request-changes`, which becomes the next round's feedback, or `stop`.";
			case SESSION_FAILED -> "Lint paused: the contract author's session for repair round " + nextRound() +
				" of prompt test `" + test + "` failed " + failedSessions + " times. Choose `retry` to start it " +
				"again, or `stop`.";
			case REQUIREMENT_CHANGE -> "Lint paused: repair round " + rounds.size() + " of prompt test `" + test +
				"` reports that a requirement must change: " + rounds.getLast().detail();
			case DUE, PASSED -> throw new IllegalStateException("The loop of `" + test + "` does not wait for the " +
				"user: " + state);
		};
	}

	/**
	 * Throws if no round is due.
	 *
	 * @throws IllegalStateException if no round is due
	 */
	private void requireDue()
	{
		requireState(State.DUE);
	}

	/**
	 * Throws if the loop is in another state.
	 *
	 * @param expected the state that the loop must be in
	 * @throws IllegalStateException if the loop is in another state
	 */
	private void requireState(State expected)
	{
		if (state != expected)
		{
			throw new IllegalStateException("The lint repair loop of `" + test + "` is " + state + ", not " +
				expected);
		}
	}

	/**
	 * Whether the next round is due or the loop waits for the user.
	 */
	public enum State
	{
		/**
		 * The next round is due; CAT announces it, and the next call starts it.
		 */
		DUE,
		/**
		 * The test passed lint, which ends the loop.
		 */
		PASSED,
		/**
		 * The test failed {@link LintRepair#allowedRounds()} consecutive rounds; the user continues the loop,
		 * describes a change or stops.
		 */
		STALLED,
		/**
		 * The due round's session failed more than {@value LintRepair#SESSION_RETRIES} times; the user retries or
		 * stops.
		 */
		SESSION_FAILED,
		/**
		 * The latest round reported that a requirement must change; the loop pauses as a test revision does.
		 */
		REQUIREMENT_CHANGE
	}
}
