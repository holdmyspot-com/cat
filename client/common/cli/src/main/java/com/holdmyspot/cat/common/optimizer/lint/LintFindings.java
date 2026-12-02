package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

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
	 *
	 * @param test     the prompt test
	 * @param outcomes how every lint trial of the test ended
	 * @return the failures in trial order, then the flags in assertion order
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static List<LintFinding> of(PromptTest test, List<LintTrialOutcome> outcomes)
	{
		requireThat(test, "test").isNotNull();
		requireThat(outcomes, "outcomes").isNotNull();
		List<LintTrialOutcome> ordered = outcomes.stream().
			sorted(Comparator.comparingInt(LintTrialOutcome::position)).
			toList();
		List<LintFinding> findings = new ArrayList<>();
		for (LintTrialOutcome outcome : ordered)
			outcome.failure().ifPresent(findings::add);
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
						trials.size() + ")"));
			}
		}
		return findings;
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
