package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.execution.LintResult;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * How far lint got with the prompt tests of a campaign's current proposal or revised contract.
 * <p>
 * <b>Thread Safety:</b> This class is immutable.
 *
 * @param changed           for each test that had a lint record when lint started on it, the components that
 *                          changed since that record, by name; an empty list says that the test was unchanged since
 *                          it
 * @param failures          for each test that lint checked, the failures of its latest checks that run no trial; an
 *                          empty list says that the test passed them
 * @param trials            the lint trials of each test that has them, by test
 * @param findings          for each test whose lint trials all ended, the failures and flags that they show
 * @param sound             for each test that the contract author reported sound, its reasons, which clear the
 *                          test's flags
 * @param passed            the tests that passed lint
 * @param repair            the repair loop
 * @param announced         {@code true} if the command that last ran lint announced the repair round that is due, so
 *                          that the next command starts it
 * @param pending           how the latest round ended for each test that it repaired, which the loop records once
 *                          lint has checked those tests again; empty if no round waits for that
 * @param revisions         each change that a round made to a test, in order
 * @param trialCheck        why the proposal's lint trials cannot run, as the latest trial check found it, in order;
 *                          empty if they can run or the check has not run
 * @param proposalRevisions each change that a round made to the whole proposal so that its lint trials can run, in
 *                          order
 */
public record LintState(Map<String, List<String>> changed, Map<String, List<LintFailure>> failures,
	Map<String, LintResult> trials, Map<String, List<LintFinding>> findings, Map<String, String> sound,
	Set<String> passed, LintRepair repair, boolean announced, List<LintRound> pending, List<LintRevision> revisions,
	List<TrialCheckFailure> trialCheck, List<ProposalRevision> proposalRevisions)
{
	/**
	 * Creates a state.
	 *
	 * @param changed           for each test that had a lint record when lint started on it, the components that
	 *                          changed since that record
	 * @param failures          for each test that lint checked, the failures of its latest checks that run no trial
	 * @param trials            the lint trials of each test that has them, by test
	 * @param findings          for each test whose lint trials all ended, the failures and flags that they show
	 * @param sound             for each test that the contract author reported sound, its reasons
	 * @param passed            the tests that passed lint
	 * @param repair            the repair loop
	 * @param announced         {@code true} if the repair round that is due was announced
	 * @param pending           how the latest round ended for each test that it repaired, until lint checked them
	 *                          again
	 * @param revisions         each change that a round made to a test, in order
	 * @param trialCheck        why the proposal's lint trials cannot run, in order; empty if they can run or the check
	 *                          has not run
	 * @param proposalRevisions each change that a round made to the whole proposal, in order
	 * @throws NullPointerException     if any of the arguments or their elements are null
	 * @throws IllegalArgumentException if a test's trials are stored under another test, or a sound report is blank
	 */
	public LintState
	{
		requireThat(changed, "changed").isNotNull();
		requireThat(failures, "failures").isNotNull();
		requireThat(trials, "trials").isNotNull();
		requireThat(findings, "findings").isNotNull();
		requireThat(sound, "sound").isNotNull();
		requireThat(passed, "passed").isNotNull();
		requireThat(repair, "repair").isNotNull();
		changed = copy(changed);
		failures = copy(failures);
		findings = copy(findings);
		for (Map.Entry<String, LintResult> entry : trials.entrySet())
		{
			requireThat(entry.getValue().testId(), "trials.get(" + entry.getKey() + ").testId()").
				isEqualTo(entry.getKey());
		}
		trials = Collections.unmodifiableMap(new LinkedHashMap<>(trials));
		for (String reasons : sound.values())
			requireThat(reasons, "reasons").isNotBlank();
		sound = Collections.unmodifiableMap(new LinkedHashMap<>(sound));
		passed = Collections.unmodifiableSet(new LinkedHashSet<>(passed));
		pending = List.copyOf(pending);
		revisions = List.copyOf(revisions);
		trialCheck = List.copyOf(trialCheck);
		proposalRevisions = List.copyOf(proposalRevisions);
	}

	/**
	 * Returns the state of a campaign that has not linted yet.
	 *
	 * @return the state
	 */
	public static LintState start()
	{
		return new LintState(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Set.of(), LintRepair.start(), false,
			List.of(), List.of(), List.of(), List.of());
	}

	/**
	 * Returns the state of a new proposal or contract revision, which lints again every test but those that already
	 * passed. The lint trials are kept so that unchanged ones can be reused.
	 *
	 * @param passed the tests that keep their pass, such as the tests that a test revision leaves unchanged
	 * @return the state
	 * @throws NullPointerException if {@code passed} is null
	 */
	public LintState renewed(Set<String> passed)
	{
		return new LintState(Map.of(), Map.of(), trials, Map.of(), Map.of(), passed, LintRepair.start(), false,
			List.of(), List.of(), List.of(), List.of());
	}

	/**
	 * Returns the state with other lint trials, such as after the user chose to retry the paused ones.
	 *
	 * @param trials the lint trials of each test that has them, by test
	 * @return the state
	 * @throws NullPointerException if {@code trials} is null
	 */
	public LintState withTrials(Map<String, LintResult> trials)
	{
		return new LintState(changed, failures, trials, findings, sound, passed, repair, announced, pending,
			revisions, trialCheck, proposalRevisions);
	}

	/**
	 * Returns the state with another repair loop, such as after the user's choice or feedback.
	 *
	 * @param repair the repair loop
	 * @return the state
	 * @throws NullPointerException if {@code repair} is null
	 */
	public LintState withRepair(LintRepair repair)
	{
		return new LintState(changed, failures, trials, findings, sound, passed, repair, announced, pending,
			revisions, trialCheck, proposalRevisions);
	}

	/**
	 * Indicates whether lint ended for every test of a contract.
	 *
	 * @param tests the identifiers of the contract's tests
	 * @return {@code true} if every test passed lint and no repair round waits for its tests' lint
	 * @throws NullPointerException if {@code tests} is null
	 */
	public boolean passedAll(Collection<String> tests)
	{
		return pending.isEmpty() && passed.containsAll(tests);
	}

	/**
	 * Indicates whether lint has work left that the next command runs without a user decision: a repair round that was
	 * announced, or lint trials that a slice left undecided for a test that neither passed lint nor failed its checks.
	 *
	 * @return {@code true} if lint is unfinished
	 */
	public boolean unfinished()
	{
		if (announced)
			return true;
		for (Map.Entry<String, LintResult> entry : trials.entrySet())
		{
			String test = entry.getKey();
			if (!entry.getValue().isFinished() && !passed.contains(test) && !findings.containsKey(test) &&
				failures.getOrDefault(test, List.of()).isEmpty())
			{
				return true;
			}
		}
		return false;
	}

	/**
	 * Returns an unmodifiable copy of lists by test, which keeps the order of the tests.
	 *
	 * @param <T>    the type of the lists' elements
	 * @param values the lists
	 * @return the copy
	 */
	private static <T> Map<String, List<T>> copy(Map<String, List<T>> values)
	{
		Map<String, List<T>> copy = new LinkedHashMap<>();
		for (Map.Entry<String, List<T>> entry : values.entrySet())
			copy.put(entry.getKey(), List.copyOf(entry.getValue()));
		return Collections.unmodifiableMap(copy);
	}

	/**
	 * Returns the failures and the flags that still stand of a test: its check failures, and the findings of its lint
	 * trials less the flags that a sound report cleared.
	 *
	 * @param test the test's identifier
	 * @return what the contract author must repair; empty if the test has nothing to repair
	 * @throws NullPointerException if {@code test} is null
	 */
	public Optional<TestLint> open(String test)
	{
		requireThat(test, "test").isNotNull();
		List<LintFinding> standing = new ArrayList<>();
		for (LintFinding finding : findings.getOrDefault(test, List.of()))
		{
			if (finding.isFailure() || !sound.containsKey(test))
				standing.add(finding);
		}
		List<LintFailure> checks = failures.getOrDefault(test, List.of());
		if (checks.isEmpty() && standing.isEmpty())
			return Optional.empty();
		return Optional.of(new TestLint(test, checks, standing));
	}

	/**
	 * Returns the state with a test's lint started again, as after a change to the test: its checks, trial findings,
	 * sound report and pass are dropped, and its lint trials are kept so that they can be reused.
	 *
	 * @param test the test's identifier
	 * @return the state
	 * @throws NullPointerException if {@code test} is null
	 */
	public LintState restarted(String test)
	{
		requireThat(test, "test").isNotNull();
		Map<String, List<LintFailure>> keptFailures = new LinkedHashMap<>(failures);
		keptFailures.remove(test);
		Map<String, List<LintFinding>> keptFindings = new LinkedHashMap<>(findings);
		keptFindings.remove(test);
		Map<String, String> keptSound = new LinkedHashMap<>(sound);
		keptSound.remove(test);
		Set<String> keptPassed = new LinkedHashSet<>(passed);
		keptPassed.remove(test);
		return new LintState(changed, keptFailures, trials, keptFindings, keptSound, keptPassed, repair, announced,
			pending, revisions, trialCheck, proposalRevisions);
	}
}
