package com.holdmyspot.cat.common.optimizer.measurement.test;

/**
 * How an evaluator trials author session ended.
 */
public enum SessionOutcome
{
	/**
	 * The session completed and CAT accepted its final answer.
	 */
	ACCEPTED,
	/**
	 * The session completed and CAT refused its final answer.
	 */
	REFUSED,
	/**
	 * The session did not complete: it failed, was refused a start, hit a rate limit or was interrupted.
	 */
	NOT_COMPLETED
}
