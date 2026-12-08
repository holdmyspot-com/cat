package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The trial failure classifier's decision: the impact of a failed development trial and the reason for it.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param impact the failure's impact
 * @param rationale the classifier session's explanation of {@code impact} or, when the classifier failed, why the
 *   failure counts as {@link Impact#BLOCKING blocking}
 */
public record TrialFailureClassification(Impact impact, String rationale)
{
	/**
	 * Creates a classification.
	 *
	 * @param impact the failure's impact
	 * @param rationale the classifier session's explanation of {@code impact} or, when the classifier failed, why the
	 *   failure counts as {@link Impact#BLOCKING blocking}
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code rationale} is blank
	 */
	public TrialFailureClassification
	{
		requireThat(impact, "impact").isNotNull();
		requireThat(rationale, "rationale").isNotBlank();
	}
}
