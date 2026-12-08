package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;

import java.util.List;

/**
 * An evaluator's output for one trial: the verdict, the evidence that decided it, and the behavior through which each
 * failed assertion failed.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param verdict indicates whether the trial passed every assertion that the evaluator decided
 * @param rationale the evidence that decided each assertion, in the evaluator's words
 * @param failures each assertion that the trial failed, with its behavior; empty when the trial passed
 */
public record Evaluation(Verdict verdict, String rationale, List<FailedAssertion> failures)
{
	/**
	 * Creates an evaluation.
	 *
	 * @param verdict whether the trial passed every assertion that the evaluator decided
	 * @param rationale the evidence that decided each assertion, in the evaluator's words
	 * @param failures each assertion that the trial failed, with its behavior; empty when the trial passed
	 * @throws NullPointerException if any of the arguments are null or {@code failures} contains null
	 * @throws IllegalArgumentException if {@code rationale} is blank, or {@code failures} is empty for a failed verdict
	 *   or not empty for a passing one
	 */
	public Evaluation
	{
		requireThat(verdict, "verdict").isNotNull();
		requireThat(rationale, "rationale").isNotBlank();
		requireThat(failures, "failures").isNotNull();
		failures = List.copyOf(failures);
		if (failures.isEmpty() == (verdict == Verdict.FAIL))
		{
			throw new IllegalArgumentException("A failed verdict names at least one failure and a passing verdict none. " +
				"verdict: " + verdict + ", failures: " + failures);
		}
	}
}
