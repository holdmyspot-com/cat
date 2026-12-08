package com.holdmyspot.cat.common.optimizer.port;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;

import java.io.IOException;

/**
 * Chooses the tier that a role with tiers runs at.
 * <p>
 * <b>Thread Safety:</b> Implementations must be thread-safe.
 */
@FunctionalInterface
public interface RoleTiers
{
	/**
	 * The choice that gives every role its default tier.
	 */
	RoleTiers DEFAULT = role -> role.defaultTier().orElseThrow(() ->
		new IllegalArgumentException(role + " has one agent and no tiers"));

	/**
	 * Returns the tier that the next session of a role runs at.
	 *
	 * @param role a role that has tiers
	 * @return the tier
	 * @throws NullPointerException     if {@code role} is null
	 * @throws IllegalArgumentException if the role has one agent and no tiers
	 * @throws IOException              if the tier cannot be found or measured
	 */
	AgentTier tier(RoleAgent role) throws IOException;
}
