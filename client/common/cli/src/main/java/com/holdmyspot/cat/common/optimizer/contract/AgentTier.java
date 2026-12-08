package com.holdmyspot.cat.common.optimizer.contract;

import java.util.Locale;

/**
 * A tier of a role that has several agents, such as the assertion linter and the trial failure classifier. The tier
 * ends the name of the role's agent: {@code assertion-linter-low}.
 */
public enum AgentTier
{
	/**
	 * The cheapest tier.
	 */
	LOW,
	/**
	 * The middle tier.
	 */
	MEDIUM,
	/**
	 * The strongest tier.
	 */
	HIGH;

	/**
	 * Returns the tier as an agent name spells it.
	 *
	 * @return the lower-case name
	 */
	public String suffix()
	{
		return name().toLowerCase(Locale.ROOT);
	}
}
