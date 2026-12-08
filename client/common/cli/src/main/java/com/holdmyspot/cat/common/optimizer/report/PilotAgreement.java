package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;

/**
 * The guard pilot trials of one assertion in one harness on which the assertion's certified evaluator gave the verdict
 * that the xhigh-tier evaluator gave.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param harness the harness that ran the evaluators
 * @param test the identifier of the assertion's prompt test
 * @param assertion the identifier of the assertion
 * @param trials the number of pilot trials on which the two evaluators agreed
 */
public record PilotAgreement(Harness harness, String test, String assertion, int trials)
{
	/**
	 * Creates the agreement.
	 *
	 * @param harness the harness that ran the evaluators
	 * @param test the identifier of the assertion's prompt test
	 * @param assertion the identifier of the assertion
	 * @param trials the number of pilot trials on which the two evaluators agreed
	 * @throws NullPointerException if {@code harness}, {@code test} or {@code assertion} are null
	 * @throws IllegalArgumentException if {@code test} or {@code assertion} are blank, or {@code trials} is negative
	 */
	public PilotAgreement
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(test, "test").isNotBlank();
		requireThat(assertion, "assertion").isNotBlank();
		requireThat(trials, "trials").isNotNegative();
	}
}
