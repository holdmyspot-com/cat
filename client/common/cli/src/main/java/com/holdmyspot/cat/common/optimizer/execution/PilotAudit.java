package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.EvaluatorVerdict;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.util.List;

/**
 * What the audit of one guard pilot trial reads: the trial and, for each of its assertions that a certified non-xhigh
 * tier checked, the two verdicts of that tier and the verdict of the pilot's xhigh-tier evaluator.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param harness    the harness whose trial it is, or {@code null} if the pilot does not name one
 * @param testId     the identifier of the trial's prompt test
 * @param trialName  a description of the trial
 * @param trial      the trial's session result, whose final response and project copies are the trial's evidence
 * @param assertions the trial's checked assertions, in the order of the trial's assertions
 */
public record PilotAudit(Harness harness, String testId, String trialName, SessionResult.Completed trial,
	List<Assertion> assertions)
{
	/**
	 * The verdicts on one checked assertion of the trial.
	 *
	 * @param assertionId the identifier of the assertion
	 * @param first       the verdict of the certified evaluator's first session
	 * @param second      the verdict of the certified evaluator's second session
	 * @param xhigh       the verdict of the pilot's xhigh-tier evaluator, which decided the trial's pass
	 */
	public record Assertion(String assertionId, EvaluatorVerdict first, EvaluatorVerdict second,
		EvaluatorVerdict xhigh)
	{
		/**
		 * Creates the verdicts on an assertion.
		 *
		 * @param assertionId the identifier of the assertion
		 * @param first       the verdict of the certified evaluator's first session
		 * @param second      the verdict of the certified evaluator's second session
		 * @param xhigh       the verdict of the pilot's xhigh-tier evaluator
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code assertionId} is blank
		 */
		public Assertion
		{
			requireThat(assertionId, "assertionId").isNotBlank();
			requireThat(first, "first").isNotNull();
			requireThat(second, "second").isNotNull();
			requireThat(xhigh, "xhigh").isNotNull();
		}

		/**
		 * Indicates whether the certified evaluator's two verdicts differ.
		 *
		 * @return {@code true} if one session passed the trial and the other failed it
		 */
		public boolean isInconsistent()
		{
			return first.verdict() != second.verdict();
		}

		/**
		 * Returns the certified evaluator's verdict that the audit compares with the xhigh-tier evaluator's: the first
		 * session's verdict that differs from it, or the first session's verdict if neither does.
		 *
		 * @return the verdict
		 */
		public EvaluatorVerdict certified()
		{
			if (first.verdict() != xhigh.verdict())
				return first;
			if (second.verdict() != xhigh.verdict())
				return second;
			return first;
		}
	}

	/**
	 * Creates the audit of a trial.
	 *
	 * @param harness    the harness whose trial it is, or {@code null} if the pilot does not name one
	 * @param testId     the identifier of the trial's prompt test
	 * @param trialName  a description of the trial
	 * @param trial      the trial's session result
	 * @param assertions the trial's checked assertions
	 * @throws NullPointerException     if any argument other than {@code harness} is null
	 * @throws IllegalArgumentException if {@code assertions} is empty, or {@code testId} or {@code trialName} are blank
	 */
	public PilotAudit
	{
		requireThat(testId, "testId").isNotBlank();
		requireThat(trialName, "trialName").isNotBlank();
		requireThat(trial, "trial").isNotNull();
		requireThat(assertions, "assertions").isNotEmpty();
		assertions = List.copyOf(assertions);
	}
}
