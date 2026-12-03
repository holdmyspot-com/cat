package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;

/**
 * The lint repair loop of a campaign's prompt tests that fail lint: its rounds, and whether the next round is due or
 * the loop waits for the user.
 * <p>
 * Each round is one contract author session for every test that fails lint. CAT announces a due round before it
 * starts it. After {@value #ROUNDS_BEFORE_PAUSE} consecutive rounds that leave a test failing, the loop pauses until
 * the user continues it, describes a change that becomes the next round's feedback, or stops the campaign; after
 * either of the first two, rounds count again from the choice. A round's session that fails is started again up to
 * {@value #SESSION_RETRIES} more times, and then the loop pauses until the user retries or stops; an interruption by
 * CAT records no failure, and a failure that no new session can change pauses the loop at once. A round that reports
 * that a requirement must change pauses the loop as a test revision does.
 * <p>
 * <b>Thread Safety:</b> This class is immutable.
 *
 * @param rounds         how each earlier round ended for each test that it repaired, in order
 * @param failingRounds  for each test that the latest round left failing, the number of consecutive rounds since the
 *                       loop started or the user's latest choice that left it failing; {@link LintRound#PROPOSAL}
 *                       counts the rounds that left the proposal's lint trials unable to run
 * @param failedSessions the number of times that the due round's session failed
 * @param sessionFailure why the due round's session last failed, or an empty string if it has not failed
 * @param feedback       the user's feedback for the due round, or an empty string if there is none
 * @param state          whether the next round is due or the loop waits for the user
 */
public record LintRepair(List<LintRound> rounds, Map<String, Integer> failingRounds, int failedSessions,
	String sessionFailure, String feedback, State state)
{
	/**
	 * The number of consecutive rounds that leave a test failing before the loop pauses, and the number of rounds that
	 * each of the user's choices to go on allows.
	 */
	public static final int ROUNDS_BEFORE_PAUSE = 3;
	/**
	 * The number of times that a round's failed session is started again before the loop pauses.
	 */
	public static final int SESSION_RETRIES = 3;

	/**
	 * Creates a loop.
	 *
	 * @param rounds         how each earlier round ended for each test that it repaired, in order
	 * @param failingRounds  for each test that the latest round left failing, the number of consecutive rounds since
	 *                       the loop started or the user's latest choice that left it failing
	 * @param failedSessions the number of times that the due round's session failed
	 * @param sessionFailure why the due round's session last failed, or an empty string if it has not failed
	 * @param feedback       the user's feedback for the due round, or an empty string if there is none
	 * @param state          whether the next round is due or the loop waits for the user
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if a count is negative, a failing round count is not positive or exceeds the
	 *                                  number of rounds, or the rounds are not numbered 1, 2 and so on
	 */
	public LintRepair
	{
		rounds = List.copyOf(rounds);
		failingRounds = Map.copyOf(failingRounds);
		requireThat(failedSessions, "failedSessions").isNotNegative();
		requireThat(sessionFailure, "sessionFailure").isNotNull();
		requireThat(feedback, "feedback").isNotNull();
		requireThat(state, "state").isNotNull();
		int number = 0;
		for (int i = 0; i < rounds.size(); ++i)
		{
			int current = rounds.get(i).number();
			if (current != number)
			{
				requireThat(current, "rounds[" + i + "].number()").isEqualTo(number + 1);
				number = current;
			}
		}
		for (Map.Entry<String, Integer> entry : failingRounds.entrySet())
		{
			requireThat(entry.getKey(), "test").isNotBlank();
			requireThat(entry.getValue(), "failingRounds").isPositive().isLessThanOrEqualTo(number, "rounds");
		}
	}

	/**
	 * Returns the loop of a campaign whose tests have just failed lint, whose first round is due.
	 *
	 * @return the loop
	 */
	public static LintRepair start()
	{
		return new LintRepair(List.of(), Map.of(), 0, "", "", State.DUE);
	}

	/**
	 * Returns the number of the next round.
	 *
	 * @return the number, from 1
	 */
	public int nextRound()
	{
		if (rounds.isEmpty())
			return 1;
		return rounds.getLast().number() + 1;
	}

	/**
	 * Returns a test's earlier rounds.
	 *
	 * @param test the prompt test
	 * @return how each earlier round that repaired the test ended for it, in order
	 * @throws NullPointerException if {@code test} is null
	 */
	public List<LintRound> earlier(String test)
	{
		requireThat(test, "test").isNotNull();
		return rounds.stream().filter(round -> round.test().equals(test)).toList();
	}

	/**
	 * Returns the summary that CAT returns before the next round starts.
	 *
	 * @param tests what lint found about each test that the round repairs, in order
	 * @return the summary, which names each test, each failed check or finding with its evidence, and that the
	 *   contract author is revising the tests
	 * @throws NullPointerException     if {@code tests} is null
	 * @throws IllegalArgumentException if {@code tests} is empty
	 */
	public String notice(List<TestLint> tests)
	{
		requireThat(tests, "tests").isNotEmpty();
		return notice(tests, List.of());
	}

	/**
	 * Returns the summary that CAT returns before the next round starts.
	 *
	 * @param tests    what lint found about each test that the round repairs, in order
	 * @param failures why the proposal's lint trials cannot run, in order
	 * @return the summary, which names each failure of the trial check with its evidence, each test, each failed check
	 *   or finding with its evidence, and that the contract author is revising the proposal or the tests
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code tests} and {@code failures} are both empty
	 */
	public String notice(List<TestLint> tests, List<TrialCheckFailure> failures)
	{
		requireThat(tests, "tests").isNotNull();
		requireThat(failures, "failures").isNotNull();
		if (tests.isEmpty() && failures.isEmpty())
			throw new IllegalArgumentException("The round repairs nothing");
		StringJoiner summary = new StringJoiner(" ", "Lint: ", "");
		boolean first = true;
		for (TrialCheckFailure failure : failures)
		{
			String opening = "the proposal's lint trials cannot run: " + failure.evidence();
			if (first)
				summary.add(sentence(opening));
			else
				summary.add(sentence(capitalized(opening)));
			first = false;
		}
		for (TestLint test : tests)
		{
			List<String> items = new ArrayList<>();
			for (LintFailure failure : test.failures())
				items.add("the " + failure.check() + " check failed: " + failure.evidence());
			for (LintFinding finding : test.findings())
				items.add("lint trials showed: " + finding.reason());
			String opening = "in prompt test `" + test.test() + "`, " + items.getFirst();
			if (first)
				summary.add(sentence(opening));
			else
				summary.add(sentence(capitalized(opening)));
			for (String item : items.subList(1, items.size()))
				summary.add(sentence(capitalized(item)));
			first = false;
		}
		String revised;
		if (tests.isEmpty())
			revised = "the proposal";
		else if (tests.size() > 1)
			revised = "the tests";
		else
			revised = "the test";
		if (!failures.isEmpty() && !tests.isEmpty())
			revised = "the proposal and " + revised;
		summary.add("The contract author is revising " + revised + " (round " + nextRound() + ").");
		return summary.toString();
	}

	/**
	 * Returns text whose first letter is upper case.
	 *
	 * @param text text that starts with one of this class's own lower-case words
	 * @return the text
	 */
	private static String capitalized(String text)
	{
		return Character.toUpperCase(text.charAt(0)) + text.substring(1);
	}

	/**
	 * Returns text that ends a sentence.
	 *
	 * @param text the text
	 * @return the text, with a period added unless it ends with one
	 */
	private static String sentence(String text)
	{
		String stripped = text.strip();
		if (stripped.endsWith(".") || stripped.endsWith("?") || stripped.endsWith("!"))
			return stripped;
		return stripped + ".";
	}

	/**
	 * Returns the loop after the due round's session ended without a result.
	 *
	 * @param failure how the session ended
	 * @param reason  why the session ended without a result
	 * @return the loop: unchanged after an interruption by CAT, whose round stays due; waiting for the user to retry
	 *   or stop after a failure that no new session can change, or once the session failed
	 *   {@value #SESSION_RETRIES} more times than its first start; and otherwise with the round due again
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code reason} is blank
	 * @throws IllegalStateException    if no round is due
	 */
	public LintRepair sessionFailed(SessionFailure failure, String reason)
	{
		requireThat(failure, "failure").isNotNull();
		requireThat(reason, "reason").isNotBlank();
		requireDue();
		int failed = failedSessions + 1;
		State next = switch (failure)
		{
			case INTERRUPTED -> null;
			case FINAL -> State.SESSION_FAILED;
			case REPEATABLE ->
			{
				if (failed > SESSION_RETRIES)
					yield State.SESSION_FAILED;
				yield State.DUE;
			}
		};
		if (next == null)
			return this;
		return new LintRepair(rounds, failingRounds, failed, reason.strip(), feedback, next);
	}

	/**
	 * Returns the loop after the due round ended.
	 *
	 * @param results how the round ended for each test that it repaired
	 * @param failing the tests that fail lint after the round, with {@link LintRound#PROPOSAL} if the proposal's lint
	 *                trials still cannot run
	 * @return the loop: done when no test fails, waiting for the user when the round reported that a requirement must
	 *   change or when a test failed {@value #ROUNDS_BEFORE_PAUSE} consecutive rounds since the loop started or the
	 *   user's latest choice, and otherwise with the next round due
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code results} is empty, a result is not numbered {@link #nextRound()} or
	 *                                  repeats a test, or a test that the round refused or for which it reported a
	 *                                  requirement change is not failing
	 * @throws IllegalStateException    if no round is due
	 */
	public LintRepair ended(List<LintRound> results, Set<String> failing)
	{
		requireThat(results, "results").isNotEmpty();
		requireThat(failing, "failing").isNotNull();
		requireDue();
		Set<String> tests = new HashSet<>();
		boolean requirementChange = false;
		for (LintRound result : results)
		{
			requireThat(result.number(), "result.number()").isEqualTo(nextRound(), "nextRound()");
			requireThat(tests.add(result.test()), "uniqueTest").isTrue();
			if (result.outcome() == LintRound.Outcome.REFUSED ||
				result.outcome() == LintRound.Outcome.REQUIREMENT_CHANGE)
			{
				requireThat(failing.contains(result.test()), "failing.contains(" + result.test() + ")").isTrue();
			}
			if (result.outcome() == LintRound.Outcome.REQUIREMENT_CHANGE)
				requirementChange = true;
		}
		List<LintRound> after = new ArrayList<>(rounds);
		after.addAll(results);
		if (failing.isEmpty())
			return new LintRepair(after, Map.of(), 0, "", "", State.PASSED);
		Map<String, Integer> counts = new HashMap<>();
		boolean stalled = false;
		for (String test : failing)
		{
			int count = failingRounds.getOrDefault(test, 0) + 1;
			counts.put(test, count);
			if (count >= ROUNDS_BEFORE_PAUSE)
				stalled = true;
		}
		State next;
		if (requirementChange)
			next = State.REQUIREMENT_CHANGE;
		else if (stalled)
			next = State.STALLED;
		else
			next = State.DUE;
		return new LintRepair(after, counts, 0, "", "", next);
	}

	/**
	 * Returns the loop after the user chose to continue it.
	 *
	 * @return the loop, whose next round is due and which counts rounds again from the choice, so that it pauses
	 *   again after {@value #ROUNDS_BEFORE_PAUSE} more consecutive rounds that leave a test failing
	 * @throws IllegalStateException if the loop does not wait for the user after its failing rounds
	 */
	public LintRepair continueRounds()
	{
		requireState(State.STALLED);
		return new LintRepair(rounds, Map.of(), 0, "", feedback, State.DUE);
	}

	/**
	 * Returns the loop after the user described a change for the next round, or added feedback to the due round.
	 *
	 * @param change the user's feedback
	 * @return the loop, whose next round is due and receives the feedback. When the loop waited after its failing
	 *   rounds, it counts rounds again from the choice, as {@link #continueRounds()} does.
	 * @throws NullPointerException     if {@code change} is null
	 * @throws IllegalArgumentException if {@code change} is blank
	 * @throws IllegalStateException    if no round is due and the loop does not wait after its failing rounds
	 */
	public LintRepair revise(String change)
	{
		requireThat(change, "change").isNotBlank();
		Map<String, Integer> counts = failingRounds;
		if (state == State.STALLED)
			counts = Map.of();
		else
			requireDue();
		String combined = change.strip();
		if (!feedback.isEmpty())
			combined = feedback + "\n\n" + combined;
		return new LintRepair(rounds, counts, failedSessions, sessionFailure, combined, State.DUE);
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
		return new LintRepair(rounds, failingRounds, 0, "", feedback, State.DUE);
	}

	/**
	 * Returns the message that the pause of the loop shows.
	 *
	 * @return the message, which names the tests and the choices
	 * @throws IllegalStateException if the loop does not wait for the user
	 */
	public String pauseMessage()
	{
		return switch (state)
		{
			case STALLED ->
			{
				List<String> stalled = new ArrayList<>();
				boolean proposal = false;
				for (String test : new TreeSet<>(failingRounds.keySet()))
				{
					if (failingRounds.get(test) < ROUNDS_BEFORE_PAUSE)
						continue;
					if (test.equals(LintRound.PROPOSAL))
						proposal = true;
					else
						stalled.add("`" + test + "`");
				}
				StringJoiner failing = new StringJoiner(" and ");
				if (proposal)
					failing.add("the proposal's lint trials still cannot run");
				if (stalled.size() == 1)
					failing.add("prompt test " + stalled.getFirst() + " still fails lint");
				else if (stalled.size() > 1)
					failing.add("prompt tests " + String.join(", ", stalled) + " still fail lint");
				yield "Lint paused: " + failing + " after " + ROUNDS_BEFORE_PAUSE + " consecutive repair " +
					"rounds. Continue for " + ROUNDS_BEFORE_PAUSE + " more rounds, describe a change with " +
					"`request-changes`, which becomes the next round's feedback, or `stop`.";
			}
			case SESSION_FAILED -> "Lint paused: the contract author's session for repair round " + nextRound() +
				" failed " + failedSessions + " times: " + sentence(sessionFailure) + " Choose `retry` to start it " +
				"again, or `stop`.";
			case REQUIREMENT_CHANGE ->
			{
				StringJoiner changes = new StringJoiner(" ");
				for (LintRound round : rounds)
				{
					if (round.number() == rounds.getLast().number() &&
						round.outcome() == LintRound.Outcome.REQUIREMENT_CHANGE)
					{
						changes.add("Prompt test `" + round.test() + "`: " + sentence(round.detail()));
					}
				}
				yield "Lint paused: repair round " + rounds.getLast().number() + " reports that a requirement " +
					"must change. " + changes;
			}
			case DUE, PASSED -> throw new IllegalStateException("The lint repair loop does not wait for the user: " +
				state);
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
			throw new IllegalStateException("The lint repair loop is " + state + ", not " + expected);
	}

	/**
	 * How a round's session ended without a result.
	 */
	public enum SessionFailure
	{
		/**
		 * CAT interrupted the session, which records no failure and starts no further session.
		 */
		INTERRUPTED,
		/**
		 * The session failed in a way that another session may not, such as a crash, a refusal by the provider or an
		 * invalid result.
		 */
		REPEATABLE,
		/**
		 * The session failed in a way that no new session can change, such as an unsupported binding.
		 */
		FINAL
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
		 * No test fails lint, which ends the loop.
		 */
		PASSED,
		/**
		 * A test failed {@value LintRepair#ROUNDS_BEFORE_PAUSE} consecutive rounds since the loop started or the
		 * user's latest choice; the user continues the loop, describes a change or stops.
		 */
		STALLED,
		/**
		 * The due round's session failed in a way that no new session can change, or more than
		 * {@value LintRepair#SESSION_RETRIES} times; the user retries or stops.
		 */
		SESSION_FAILED,
		/**
		 * The latest round reported that a requirement must change; the loop pauses as a test revision does.
		 */
		REQUIREMENT_CHANGE
	}
}
