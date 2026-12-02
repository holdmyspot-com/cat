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
	 * Returns the findings of a prompt test's lint trials. Each failed trial is a failure. A flag is raised for an
	 * effect assertion that every control trial decided and passed, and for an assertion that every trial decided and
	 * failed; a trial without a decision leaves the assertion unflagged, because its failure already sends the test
	 * to the contract author.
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
		if (ordered.isEmpty())
			return findings;
		List<LintTrialOutcome> controls = ordered.stream().filter(outcome -> outcome.role() == LintRole.CONTROL).toList();
		for (Assertion assertion : test.allAssertions())
		{
			String id = assertion.id();
			if (assertion.kind() == AssertionKind.EFFECT && !controls.isEmpty() && every(controls, id, true))
			{
				findings.add(new LintFinding(LintFinding.Kind.PASSES_WITHOUT_PROMPT, id, positions(controls),
					"The effect assertion `" + id + "` passed the control trial of every test case (" + controls.size() +
						" of " + controls.size() + "), although control trials run without the target prompt"));
			}
			if (every(ordered, id, false))
			{
				findings.add(new LintFinding(LintFinding.Kind.NEVER_PASSES, id, positions(ordered),
					"The assertion `" + id + "` never passed (0 of " + ordered.size() + " lint trials)"));
			}
		}
		return findings;
	}

	/**
	 * Indicates whether every trial decided an assertion with the same verdict.
	 *
	 * @param outcomes the trials
	 * @param id       the assertion's identifier
	 * @param passed   the verdict
	 * @return {@code true} if every trial has that verdict
	 */
	private static boolean every(List<LintTrialOutcome> outcomes, String id, boolean passed)
	{
		for (LintTrialOutcome outcome : outcomes)
		{
			Boolean verdict = outcome.assertions().get(id);
			if (verdict == null || verdict != passed)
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
