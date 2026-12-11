package com.holdmyspot.cat.common.optimizer.execution;

/**
 * What the wording sensitivity check decided for a tuned-assertion cache entry's set of assertion tuning trials.
 */
public enum WordingSensitivityCheckResult
{
	/**
	 * The check has not run on the entry, because tuning ended before the tier agreed with every assertion tuning trial
	 * or before the check started. No later campaign reuses the entry.
	 */
	NOT_RUN,
	/**
	 * Each altered text drew a verdict that differs from its trial's expected verdict. A later campaign may reuse the
	 * entry. Only an entry with this result is reused.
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
	 * @return {@code true} if the check passed
	 */
	public boolean allowsReuse()
	{
		return this == PASSED;
	}
}
