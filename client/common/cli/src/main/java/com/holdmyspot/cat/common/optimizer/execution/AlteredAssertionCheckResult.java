package com.holdmyspot.cat.common.optimizer.execution;

/**
 * What the altered-assertion check decided for a tuned-assertion cache entry's set of assertion tuning trials.
 */
public enum AlteredAssertionCheckResult
{
	/**
	 * The check has not run on the entry. A later campaign may reuse the entry.
	 */
	NOT_RUN,
	/**
	 * Each altered text drew a verdict that differs from its trial's expected verdict. A later campaign may reuse the
	 * entry.
	 */
	PASSED,
	/**
	 * Some altered text drew no verdict that differs from its trial's expected verdict. No later campaign reuses the
	 * entry.
	 */
	FAILED;

	/**
	 * Indicates whether a later campaign may reuse an entry with this result.
	 *
	 * @return {@code true} unless the check failed
	 */
	public boolean allowsReuse()
	{
		return this != FAILED;
	}
}
