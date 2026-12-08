package com.holdmyspot.cat.common.optimizer.lint;

import com.holdmyspot.cat.common.optimizer.contract.PromptTest;

import java.util.List;

/**
 * Runs the evaluated checks of a prompt test: the evaluator's verdicts on its assertion examples and the review of its
 * assertion declarations. They run no trial.
 * <p>
 * <b>Thread Safety:</b> Implementations are used by one caller at a time.
 */
@FunctionalInterface
public interface EvaluatedChecks
{
	/**
	 * Checks one test.
	 *
	 * @param test the test, which passed the checks that run before it
	 * @return one diagnostic for each refusal, or an empty list if the test passes
	 * @throws NullPointerException if {@code test} is null
	 */
	List<String> refusals(PromptTest test);
}
