package com.holdmyspot.cat.common.optimizer.port;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;

import java.io.IOException;
import java.util.Map;

/**
 * Reads the tiers that the tier mapping bundled with CAT gives to the problem types of the harness that owns a
 * campaign.
 */
@FunctionalInterface
public interface BundledTiers
{
	/**
	 * Reads no tiers.
	 */
	BundledTiers NONE = Map::of;

	/**
	 * Returns the bundled tiers.
	 *
	 * @return the tier of each problem type that the bundled mapping has an entry for, by harness; empty if the mapping
	 *   has none
	 * @throws IOException if the bundled mapping cannot be read
	 */
	Map<Harness, Map<TierProblemType, AgentTier>> read() throws IOException;
}
