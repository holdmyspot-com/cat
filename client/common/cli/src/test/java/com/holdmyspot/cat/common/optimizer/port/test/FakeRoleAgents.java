package com.holdmyspot.cat.common.optimizer.port.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.port.RoleAgents;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A {@link RoleAgents} that resolves the agents that a test defines.
 * <p>
 * A fresh fake defines every role agent with the model and effort of {@link ContractFixtures#evaluator()}, so that a
 * fixture campaign starts each role under the profile that it carried before roles had agents.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class FakeRoleAgents implements RoleAgents
{
	private final Map<String, RoleAgentResolution> agents = new ConcurrentHashMap<>();
	private final AtomicInteger resolutions = new AtomicInteger();

	/**
	 * Creates a fake that defines every role agent.
	 */
	public FakeRoleAgents()
	{
		TrialProfile profile = ContractFixtures.evaluator().profile();
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isPresent())
			{
				for (AgentTier tier : AgentTier.values())
					define(new RoleAgentResolution(role.agentName(tier), profile.model(), profile.effort()));
			}
			else
				define(new RoleAgentResolution(role.agentName(), profile.model(), profile.effort()));
		}
	}

	/**
	 * Defines an agent, or changes the model and effort of an agent that is defined.
	 *
	 * @param resolution the agent with the model and effort that it resolves to
	 * @return this fake
	 * @throws NullPointerException if {@code resolution} is null
	 */
	public FakeRoleAgents define(RoleAgentResolution resolution)
	{
		requireThat(resolution, "resolution").isNotNull();
		agents.put(resolution.agent(), resolution);
		return this;
	}

	/**
	 * Removes an agent's definition.
	 *
	 * @param agent the agent's name
	 * @return this fake
	 * @throws NullPointerException if {@code agent} is null
	 */
	public FakeRoleAgents remove(String agent)
	{
		requireThat(agent, "agent").isNotNull();
		agents.remove(agent);
		return this;
	}

	/**
	 * Returns the number of times that an agent was resolved.
	 *
	 * @return the number of calls to {@link #resolve(String)}
	 */
	public int resolutions()
	{
		return resolutions.get();
	}

	@Override
	public RoleAgentResolution resolve(String agent) throws IOException
	{
		requireThat(agent, "agent").isNotBlank();
		resolutions.incrementAndGet();
		RoleAgentResolution resolution = agents.get(agent);
		if (resolution == null)
			throw new IOException("The harness defines no " + agent + " agent.");
		return resolution;
	}
}
