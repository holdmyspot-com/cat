package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.execution.LintResult;

import java.util.ArrayList;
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
 * @param changed   for each test that had a lint record when lint started on it, the components that changed since
 *                  that record, by name; an empty list says that the test was unchanged since it
 * @param failures  for each test that lint checked, the failures of its latest checks that run no trial; an empty
 *                  list says that the test passed them
 * @param trials    the lint trials of each test that has them, by test
 * @param findings  for each test whose lint trials all ended, the failures and flags that they show
 * @param sound     for each test that the contract author reported sound, its reasons, which clear the test's flags
 * @param passed    the tests that passed lint
 * @param repair    the repair loop
 * @param announced {@code true} if the command that last ran lint announced the repair round that is due, so that
 *                  the next command starts it
 */
public record LintState(Map<String, List<String>> changed, Map<String, List<LintFailure>> failures,
	Map<String, LintResult> trials, Map<String, List<LintFinding>> findings, Map<String, String> sound,
	Set<String> passed, LintRepair repair, boolean announced)
{
	/**
	 * Creates a state.
	 *
	 * @param changed   for each test that had a lint record when lint started on it, the components that changed
	 *                  since that record
	 * @param failures  for each test that lint checked, the failures of its latest checks that run no trial
	 * @param trials    the lint trials of each test that has them, by test
	 * @param findings  for each test whose lint trials all ended, the failures and flags that they show
	 * @param sound     for each test that the contract author reported sound, its reasons
	 * @param passed    the tests that passed lint
	 * @param repair    the repair loop
	 * @param announced {@code true} if the repair round that is due was announced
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
	}

	/**
	 * Returns the state of a campaign that has not linted yet.
	 *
	 * @return the state
	 */
	public static LintState start()
	{
		return new LintState(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Set.of(), LintRepair.start(), false);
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
		return new LintState(changed, keptFailures, trials, keptFindings, keptSound, keptPassed, repair, announced);
	}
}
