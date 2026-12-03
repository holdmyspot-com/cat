package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.OptionalInt;

/**
 * Why the lint trials of a proposal cannot run: a scope condition makes a required trial path write outside the trial
 * copy, or control trials cannot remove a dependent that the proposal lists. The failure concerns the whole proposal,
 * not one prompt test, so a lint repair round receives it in a section of its own and no test is failing for it.
 *
 * @param scopeCondition the position of the scope condition in the proposal file's {@code scope_conditions}, or empty
 *                       if the failure concerns the dependents
 * @param evidence       what the failure is, with its evidence
 */
public record TrialCheckFailure(OptionalInt scopeCondition, String evidence)
{
	/**
	 * Creates a failure.
	 *
	 * @param scopeCondition the position of the scope condition, or empty if the failure concerns the dependents
	 * @param evidence       what the failure is, with its evidence
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code scopeCondition} is negative or {@code evidence} is blank
	 */
	public TrialCheckFailure
	{
		requireThat(scopeCondition, "scopeCondition").isNotNull();
		if (scopeCondition.isPresent())
			requireThat(scopeCondition.getAsInt(), "scopeCondition").isNotNegative();
		requireThat(evidence, "evidence").isNotBlank();
	}
}
