package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * A disagreement between an assertion's certified evaluator and the xhigh-tier evaluator that audited one trial. The
 * entry waits for the user, who rules on it. It never pauses or blocks the campaign, and its audit verdict never
 * counted for the trial.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param id the entry's position in the queue, from 1
 * @param test the identifier of the assertion's prompt test
 * @param assertion the identifier of the audited assertion
 * @param harness the harness whose evaluators decided and audited the trial
 * @param trial a description of the audited trial
 * @param response the trial's final response, which only the user reads
 * @param certified the verdict that the assertion's certified evaluator gave, which counted for the trial
 * @param audit the verdict that the xhigh-tier evaluator gave, which counted for nothing
 * @param status where the user's ruling on the disagreement stands
 * @param ruling the user's ruling text, or {@code null} while the entry is {@link Status#OPEN}
 */
public record AuditEntry(int id, String test, String assertion, Harness harness, String trial, String response,
	EvaluatorVerdict certified, EvaluatorVerdict audit, Status status, String ruling)
{
	/**
	 * Where the user's ruling on a disagreement stands.
	 */
	public enum Status
	{
		/**
		 * The user has not ruled.
		 */
		OPEN,
		/**
		 * The user ruled for the certified evaluator's verdict.
		 */
		RULED_FOR_CERTIFIED,
		/**
		 * The user ruled against the certified evaluator's verdict.
		 */
		RULED_AGAINST_CERTIFIED
	}

	/**
	 * Creates an entry.
	 *
	 * @param id the entry's position in the queue, from 1
	 * @param test the identifier of the assertion's prompt test
	 * @param assertion the identifier of the audited assertion
	 * @param harness the harness whose evaluators decided and audited the trial
	 * @param trial a description of the audited trial
	 * @param response the trial's final response
	 * @param certified the verdict that the assertion's certified evaluator gave
	 * @param audit the verdict that the xhigh-tier evaluator gave
	 * @param status where the user's ruling stands
	 * @param ruling the user's ruling text, or {@code null} while the entry is {@link Status#OPEN}
	 * @throws NullPointerException if an argument other than {@code ruling} is null, or {@code ruling} is null for a
	 *   ruled entry
	 * @throws IllegalArgumentException if {@code id} is not positive, a text is blank, the verdicts agree, or the
	 *   entry is {@link Status#OPEN} and has a ruling
	 */
	public AuditEntry
	{
		requireThat(id, "id").isPositive();
		requireThat(test, "test").isNotBlank();
		requireThat(assertion, "assertion").isNotBlank();
		requireThat(harness, "harness").isNotNull();
		requireThat(trial, "trial").isNotBlank();
		requireThat(response, "response").isNotNull();
		requireThat(certified, "certified").isNotNull();
		requireThat(audit, "audit").isNotNull();
		requireThat(audit.verdict() != certified.verdict(), "disagree").withContext(certified, "certified").
			withContext(audit, "audit").isTrue();
		requireThat(status, "status").isNotNull();
		if (status == Status.OPEN)
			requireThat(ruling, "ruling").isNull();
		else
			requireThat(ruling, "ruling").isNotBlank();
	}

	/**
	 * Returns this entry after the user ruled on it.
	 *
	 * @param againstCertified {@code true} if the user ruled against the certified evaluator's verdict
	 * @param ruling the user's ruling text
	 * @return the ruled entry
	 * @throws NullPointerException if {@code ruling} is null
	 * @throws IllegalArgumentException if {@code ruling} is blank
	 * @throws IllegalStateException if the user already ruled on the entry
	 */
	public AuditEntry ruled(boolean againstCertified, String ruling)
	{
		requireThat(ruling, "ruling").isNotBlank();
		if (status != Status.OPEN)
			throw new IllegalStateException("The user already ruled on audit entry " + id + ": " + status);
		Status ruled;
		if (againstCertified)
			ruled = Status.RULED_AGAINST_CERTIFIED;
		else
			ruled = Status.RULED_FOR_CERTIFIED;
		return new AuditEntry(id, test, assertion, harness, trial, response, certified, audit, ruled, ruling);
	}
}
