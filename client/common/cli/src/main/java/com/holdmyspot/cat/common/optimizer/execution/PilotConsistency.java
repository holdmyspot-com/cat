package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;

/**
 * The two verdicts that an assertion's certified evaluator gave on one guard pilot trial, in two fresh sessions, as a
 * consistency check. They decide no pilot rate and no prompt certification.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param first  the verdict of the first session
 * @param second the verdict of the second session
 */
public record PilotConsistency(Verdict first, Verdict second)
{
	/**
	 * Creates the verdicts of a check.
	 *
	 * @param first  the verdict of the first session
	 * @param second the verdict of the second session
	 * @throws NullPointerException if any argument is null
	 */
	public PilotConsistency
	{
		requireThat(first, "first").isNotNull();
		requireThat(second, "second").isNotNull();
	}

	/**
	 * Indicates whether the two verdicts are the same.
	 *
	 * @return {@code true} if the evaluator gave the same verdict twice
	 */
	public boolean isConsistent()
	{
		return first == second;
	}
}
