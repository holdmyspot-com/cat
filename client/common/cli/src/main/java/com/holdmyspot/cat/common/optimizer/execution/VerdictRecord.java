package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The stored verdict of one evaluated assertion: the evaluator's decision, the evaluator that made it, and the trial
 * whose evaluator session made it.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param verdict     the evaluator's decision of the assertion
 * @param evaluatorModel  the model of the evaluator that made the decision
 * @param evaluatorEffort the reasoning effort of the evaluator that made the decision
 * @param trial       a description of the trial whose evaluator session made the decision
 */
public record VerdictRecord(AssertionVerdict verdict, String evaluatorModel, String evaluatorEffort, String trial)
{
	/**
	 * Creates a record.
	 *
	 * @param verdict     the evaluator's decision of the assertion
	 * @param evaluatorModel  the model of the evaluator that made the decision
	 * @param evaluatorEffort the reasoning effort of the evaluator that made the decision
	 * @param trial       a description of the trial whose evaluator session made the decision
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code evaluatorModel}, {@code evaluatorEffort} or {@code trial} are blank
	 */
	public VerdictRecord
	{
		requireThat(verdict, "verdict").isNotNull();
		requireThat(evaluatorModel, "evaluatorModel").isNotBlank();
		requireThat(evaluatorEffort, "evaluatorEffort").isNotBlank();
		requireThat(trial, "trial").isNotBlank();
	}
}
