package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.execution.InFlight.Evaluating;

/**
 * An evaluated unit of a trial whose verdict waits until the audits of its assertions end. The trial's evidence stays
 * on disk until the trial completes, and an audit reads it, so the trial completes only after its audits.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe. The driver's thread is its only user.
 */
final class AuditHold
{
	private final Evaluating evaluating;
	private final Evaluation evaluation;
	private int remaining;

	/**
	 * Creates a hold without an audit.
	 *
	 * @param evaluating the evaluated unit
	 * @param evaluation the verdict that the unit's certified evaluator gave, which the audits never change
	 * @throws NullPointerException if any argument is null
	 */
	AuditHold(Evaluating evaluating, Evaluation evaluation)
	{
		requireThat(evaluating, "evaluating").isNotNull();
		requireThat(evaluation, "evaluation").isNotNull();
		this.evaluating = evaluating;
		this.evaluation = evaluation;
	}

	/**
	 * Returns the evaluated unit.
	 *
	 * @return the unit
	 */
	Evaluating evaluating()
	{
		return evaluating;
	}

	/**
	 * Returns the verdict that the unit's certified evaluator gave.
	 *
	 * @return the verdict
	 */
	Evaluation evaluation()
	{
		return evaluation;
	}

	/**
	 * Returns the number of audits that have not ended.
	 *
	 * @return the number of audits
	 */
	int remaining()
	{
		return remaining;
	}

	/**
	 * Adds an audit that the hold waits for.
	 */
	void add()
	{
		++remaining;
	}

	/**
	 * Records that an audit ended.
	 *
	 * @return {@code true} if no audit remains
	 * @throws IllegalStateException if no audit remains
	 */
	boolean finishOne()
	{
		if (remaining == 0)
			throw new IllegalStateException("The unit has no audit that remains");
		--remaining;
		return remaining == 0;
	}
}
