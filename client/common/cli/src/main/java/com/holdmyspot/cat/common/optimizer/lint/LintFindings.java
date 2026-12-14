package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntFunction;

/**
 * Derives the failures and flags of a prompt test from how its lint trials ended.
 */
public final class LintFindings
{
	/**
	 * Prevents instantiation.
	 */
	private LintFindings()
	{
	}

	/**
	 * Returns the findings of a prompt test's lint trials. Each failed trial is a failure. Each flag rests on the
	 * trials that decided its assertion, of which there is at least one: an effect assertion is flagged if it passed
	 * every control trial that decided it, and any assertion is flagged if it failed every trial that decided it. A
	 * trial that did not decide an assertion, such as a failed trial, neither raises nor blocks its flags.
	 * <p>
	 * If every assertion of the test is flagged because it failed every trial that decided it, no check can pass, and
	 * each such flag says so and names the files that the trials' test workspace held, so that an author can tell a
	 * workspace that lacks what the checks read from checks that are wrong.
	 *
	 * @param test       the prompt test
	 * @param outcomes   how every lint trial of the test ended
	 * @param workspaces returns the paths of the files that a trial's test workspace held, below the workspace, given
	 *                   the trial's position; it is called only when no check can pass
	 * @return the failures in trial order, then the flags in assertion order
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static List<LintFinding> of(PromptTest test, List<LintTrialOutcome> outcomes,
		IntFunction<Set<String>> workspaces)
	{
		requireThat(test, "test").isNotNull();
		requireThat(outcomes, "outcomes").isNotNull();
		requireThat(workspaces, "workspaces").isNotNull();
		List<LintTrialOutcome> ordered = outcomes.stream().
			sorted(Comparator.comparingInt(LintTrialOutcome::position)).
			toList();
		List<LintFinding> findings = new ArrayList<>();
		for (LintTrialOutcome outcome : ordered)
			outcome.failure().ifPresent(findings::add);
		String noCheckCanPass = "";
		if (neverPasses(test, ordered))
			noCheckCanPass = noCheckCanPass(ordered, workspaces);
		for (Assertion assertion : test.allAssertions())
		{
			String id = assertion.id();
			if (assertion.kind() == AssertionKind.EFFECT)
			{
				List<LintTrialOutcome> controls = decided(ordered.stream().
					filter(outcome -> outcome.role() == LintRole.CONTROL).toList(), id);
				if (!controls.isEmpty() && every(controls, id, true))
				{
					findings.add(new LintFinding(LintFinding.Kind.PASSES_WITHOUT_PROMPT, id, positions(controls),
						"The effect assertion `" + id + "` passed every control trial that decided it (" +
							controls.size() + " of " + controls.size() + "), although control trials run without the " +
							"target prompt"));
				}
			}
			List<LintTrialOutcome> trials = decided(ordered, id);
			if (!trials.isEmpty() && every(trials, id, false))
			{
				findings.add(new LintFinding(LintFinding.Kind.NEVER_PASSES, id, positions(trials),
					"The assertion `" + id + "` failed every lint trial that decided it (" + trials.size() + " of " +
						trials.size() + ")" + noCheckCanPass));
			}
		}
		return findings;
	}

	/**
	 * Indicates whether every assertion of a test failed every lint trial that decided it.
	 *
	 * @param test    the prompt test
	 * @param ordered the trials, in order
	 * @return {@code true} if the test has an assertion and each assertion was decided by a trial and failed every
	 *   trial that decided it
	 */
	private static boolean neverPasses(PromptTest test, List<LintTrialOutcome> ordered)
	{
		List<Assertion> assertions = test.allAssertions();
		if (assertions.isEmpty())
			return false;
		for (Assertion assertion : assertions)
		{
			List<LintTrialOutcome> trials = decided(ordered, assertion.id());
			if (trials.isEmpty() || !every(trials, assertion.id(), false))
				return false;
		}
		return true;
	}

	/**
	 * Returns what a flag adds when no check can pass: that, and the files that the trials' test workspace held.
	 *
	 * @param ordered    the trials, in order
	 * @param workspaces returns the paths of the files that a trial's test workspace held, given its position
	 * @return the sentences, which follow the flag's own text
	 */
	private static String noCheckCanPass(List<LintTrialOutcome> ordered, IntFunction<Set<String>> workspaces)
	{
		Set<String> files = new TreeSet<>();
		int fewest = Integer.MAX_VALUE;
		int most = 0;
		for (LintTrialOutcome outcome : ordered)
		{
			Set<String> trialFiles = workspaces.apply(outcome.position());
			files.addAll(trialFiles);
			fewest = Math.min(fewest, trialFiles.size());
			most = Math.max(most, trialFiles.size());
		}
		if (fewest == Integer.MAX_VALUE)
			fewest = 0;
		String held = count(most);
		if (fewest != most)
			held = fewest + " to " + held;
		String names = "";
		if (!files.isEmpty())
		{
			Set<String> quoted = new LinkedHashSet<>();
			for (String file : files)
				quoted.add("`" + file + "`");
			names = ": " + String.join(", ", quoted);
		}
		return ". Every assertion of the test did, so no check can pass. Each trial's test workspace held " + held +
			names + ". A check that reads a file that the workspace lacks fails every trial, so compare the " +
			"workspace with the files that the checks read.";
	}

	/**
	 * Returns a number of files as text.
	 *
	 * @param count the number
	 * @return the number and {@code file} or {@code files}
	 */
	private static String count(int count)
	{
		if (count == 1)
			return "1 file";
		return count + " files";
	}

	/**
	 * Returns the trials that decided an assertion.
	 *
	 * @param outcomes the trials
	 * @param id       the assertion's identifier
	 * @return the trials with a verdict of the assertion, in order
	 */
	private static List<LintTrialOutcome> decided(List<LintTrialOutcome> outcomes, String id)
	{
		return outcomes.stream().filter(outcome -> outcome.assertions().containsKey(id)).toList();
	}

	/**
	 * Indicates whether every trial has the same verdict of an assertion.
	 *
	 * @param outcomes trials that decided the assertion
	 * @param id       the assertion's identifier
	 * @param passed   the verdict
	 * @return {@code true} if every trial has that verdict
	 */
	private static boolean every(List<LintTrialOutcome> outcomes, String id, boolean passed)
	{
		for (LintTrialOutcome outcome : outcomes)
		{
			if (outcome.assertions().get(id) != passed)
				return false;
		}
		return true;
	}

	/**
	 * Returns the positions of trials.
	 *
	 * @param outcomes the trials
	 * @return their positions, in order
	 */
	private static List<Integer> positions(List<LintTrialOutcome> outcomes)
	{
		return outcomes.stream().map(LintTrialOutcome::position).toList();
	}
}
