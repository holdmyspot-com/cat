package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * An assertion tuning trial with the two verdicts that the cheapest assertion evaluator tier gave it.
 *
 * @param trial    the trial, with its current expected verdict
 * @param verdicts the two verdicts, each from its own fresh session
 */
public record TuningRecord(MadeUpTrial trial, List<AssertionVerdict> verdicts)
{
	/**
	 * Creates a record.
	 *
	 * @param trial    the trial
	 * @param verdicts the two verdicts
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code verdicts} does not hold exactly two verdicts
	 */
	public TuningRecord
	{
		requireThat(trial, "trial").isNotNull();
		requireThat(verdicts, "verdicts").size().isEqualTo(2);
		verdicts = List.copyOf(verdicts);
	}

	/**
	 * Indicates whether either verdict differs from the expected verdict.
	 *
	 * @return {@code true} if the trial is a disagreement
	 */
	public boolean disagrees()
	{
		return verdicts.stream().anyMatch(verdict -> verdict.verdict() != trial.expectedVerdict());
	}
}
