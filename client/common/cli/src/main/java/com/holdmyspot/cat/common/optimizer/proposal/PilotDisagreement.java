package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;

/**
 * A pilot trial on which the two verdicts of the cheapest evaluator tier differed.
 * <p>
 * The difference is shown to the user and never fails a prompt certification.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param trialId the identifier of the pilot trial
 * @param first   the first verdict
 * @param second  the second verdict
 */
public record PilotDisagreement(String trialId, Verdict first, Verdict second)
{
	/**
	 * Creates a disagreement.
	 *
	 * @param trialId the identifier of the pilot trial
	 * @param first   the first verdict
	 * @param second  the second verdict
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code trialId} is blank or the verdicts are equal
	 */
	public PilotDisagreement
	{
		requireThat(trialId, "trialId").isNotBlank();
		requireThat(first, "first").isNotNull();
		requireThat(second, "second").isNotNull().isNotEqualTo(first);
	}
}
