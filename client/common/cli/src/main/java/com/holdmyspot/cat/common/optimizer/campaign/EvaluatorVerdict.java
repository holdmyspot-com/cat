package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The verdict that one assertion evaluator gave on one assertion of one trial, with the evaluator that gave it.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param agent the assertion evaluator agent, such as {@code assertion-evaluator-low}
 * @param model the model that the agent resolved to
 * @param effort the reasoning effort that the agent resolved to
 * @param verdict whether the trial passed the assertion
 * @param rationale the evidence that decided it, in the evaluator's words
 */
public record EvaluatorVerdict(String agent, String model, String effort, Verdict verdict, String rationale)
{
	/**
	 * Creates a verdict.
	 *
	 * @param agent the assertion evaluator agent
	 * @param model the model that the agent resolved to
	 * @param effort the reasoning effort that the agent resolved to
	 * @param verdict whether the trial passed the assertion
	 * @param rationale the evidence that decided it, in the evaluator's words
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code agent}, {@code model}, {@code effort} or {@code rationale} is blank
	 */
	public EvaluatorVerdict
	{
		requireThat(agent, "agent").isNotBlank();
		requireThat(model, "model").isNotBlank();
		requireThat(effort, "effort").isNotBlank();
		requireThat(verdict, "verdict").isNotNull();
		requireThat(rationale, "rationale").isNotBlank();
	}
}
