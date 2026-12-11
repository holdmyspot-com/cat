package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;

/**
 * How the guard pilot checks one evaluated assertion's certified evaluator for consistency: the tier that evaluates
 * the assertion and the text that it reads.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param resolution the model and effort of the tier of the certified evaluator, which the check's sessions run under
 * @param text       the assertion's frozen text, which the tier reads
 */
public record PilotCheck(AssertionEvaluatorTierResolution resolution, String text)
{
	/**
	 * Creates a check.
	 *
	 * @param resolution the model and effort of the tier of the certified evaluator
	 * @param text       the assertion's frozen text
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code text} is blank
	 */
	public PilotCheck
	{
		requireThat(resolution, "resolution").isNotNull();
		requireThat(text, "text").isNotBlank();
	}
}
