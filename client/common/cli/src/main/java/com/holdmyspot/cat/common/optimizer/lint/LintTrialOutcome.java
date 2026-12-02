package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * How one lint trial ended: decided, with whether it passed each assertion, or failed.
 *
 * @param position   the trial's position among its test's lint trials
 * @param role       what the trial ran on
 * @param assertions whether the trial passed each assertion, by assertion identifier; empty for a failed trial
 * @param failure    the failure that the trial ended with, or empty if it was decided
 */
public record LintTrialOutcome(int position, LintRole role, Map<String, Boolean> assertions,
	Optional<LintFinding> failure)
{
	/**
	 * Creates an outcome.
	 *
	 * @param position   the trial's position among its test's lint trials
	 * @param role       what the trial ran on
	 * @param assertions whether the trial passed each assertion, by assertion identifier; empty for a failed trial
	 * @param failure    the failure that the trial ended with, or empty if it was decided
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code position} is negative, a failed trial has assertions, or
	 *                                  {@code failure} is a flag
	 */
	public LintTrialOutcome
	{
		requireThat(position, "position").isNotNegative();
		requireThat(role, "role").isNotNull();
		requireThat(assertions, "assertions").isNotNull();
		requireThat(failure, "failure").isNotNull();
		if (failure.isPresent())
		{
			requireThat(failure.get().isFailure(), "failure.isFailure()").isTrue();
			requireThat(assertions, "assertions").isEmpty();
		}
		assertions = Collections.unmodifiableMap(new LinkedHashMap<>(assertions));
	}
}
