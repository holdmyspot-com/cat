package com.holdmyspot.cat.common.optimizer.port;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import java.io.IOException;

/**
 * Resolves the optimizer's role agents of one harness to the model and effort that their definitions name.
 * <p>
 * <b>Thread Safety:</b> Implementations need not be thread-safe.
 */
@FunctionalInterface
public interface RoleAgents
{
	/**
	 * Resolves an agent.
	 *
	 * @param agent the agent's name, such as {@code contract-author}
	 * @return the agent's name with its model and effort
	 * @throws NullPointerException if {@code agent} is null
	 * @throws IllegalArgumentException if {@code agent} is blank
	 * @throws IOException if the harness defines no such agent, the definition names no model or no effort, or the
	 *   agent cannot be resolved. The message names the agent.
	 */
	RoleAgentResolution resolve(String agent) throws IOException;

	/**
	 * Resolves the agent that a role runs under when the caller gives no tier: the one agent of a role that has no
	 * tiers, or the agent of the default tier of a role that has tiers.
	 *
	 * @param role the role
	 * @return the agent's name with its model and effort
	 * @throws NullPointerException if {@code role} is null
	 * @throws IOException if the harness defines no such agent, the definition names no model or no effort, or the
	 *   agent cannot be resolved. The message names the agent.
	 */
	default RoleAgentResolution resolve(RoleAgent role) throws IOException
	{
		requireThat(role, "role").isNotNull();
		if (role.defaultTier().isPresent())
			return resolve(role, role.defaultTier().get());
		return resolve(role.agentName());
	}

	/**
	 * Resolves the agent of a tier of a role that has tiers.
	 *
	 * @param role the role
	 * @param tier the tier
	 * @return the agent's name with its model and effort
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalStateException if the role has one agent and no tiers
	 * @throws IOException if the harness defines no such agent, the definition names no model or no effort, or the
	 *   agent cannot be resolved. The message names the agent.
	 */
	default RoleAgentResolution resolve(RoleAgent role, AgentTier tier) throws IOException
	{
		requireThat(role, "role").isNotNull();
		requireThat(tier, "tier").isNotNull();
		return resolve(role.agentName(tier));
	}
}
