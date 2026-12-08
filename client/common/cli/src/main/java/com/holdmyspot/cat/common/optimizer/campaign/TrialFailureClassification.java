package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The trial failure classifier's decision: the trial failure class of a failed development trial and the reason for it.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param trialFailureClass the failure's trial failure class
 * @param rationale the classifier session's explanation of {@code trialFailureClass} or, when the classifier failed,
 *   why the failure counts as {@link TrialFailureClass#BLOCKING blocking}
 */
public record TrialFailureClassification(TrialFailureClass trialFailureClass, String rationale)
{
	/**
	 * Creates a classification.
	 *
	 * @param trialFailureClass the failure's trial failure class
	 * @param rationale the classifier session's explanation of {@code trialFailureClass} or, when the classifier
	 *   failed, why the failure counts as {@link TrialFailureClass#BLOCKING blocking}
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code rationale} is blank
	 */
	public TrialFailureClassification
	{
		requireThat(trialFailureClass, "trialFailureClass").isNotNull();
		requireThat(rationale, "rationale").isNotBlank();
	}
}
