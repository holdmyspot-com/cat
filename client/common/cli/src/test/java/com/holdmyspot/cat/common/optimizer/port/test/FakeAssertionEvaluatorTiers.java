package com.holdmyspot.cat.common.optimizer.port.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * An {@link AssertionEvaluatorTiers} that resolves the agents that a test defines.
 * <p>
 * A fresh fake defines only the xhigh agent, with the model and effort of {@link ContractFixtures#evaluator()}. A test
 * that runs evaluator selection defines the other three agents too, because a harness that lacks any of the four fails
 * evaluator selection.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class FakeAssertionEvaluatorTiers implements AssertionEvaluatorTiers
{
	private final Map<String, AssertionEvaluatorTierResolution> agents = new ConcurrentHashMap<>();
	private final AtomicInteger resolutions = new AtomicInteger();

	/**
	 * Creates a fake that defines the xhigh agent.
	 */
	public FakeAssertionEvaluatorTiers()
	{
		TrialProfile xhigh = ContractFixtures.evaluator().profile();
		define(new AssertionEvaluatorTierResolution(XHIGH_AGENT, xhigh.model(), xhigh.effort()));
	}

	/**
	 * Defines an agent, or changes the model and effort of an agent that is defined.
	 *
	 * @param resolution the agent with the model and effort that it resolves to
	 * @return this fake
	 * @throws NullPointerException if {@code resolution} is null
	 */
	public FakeAssertionEvaluatorTiers define(AssertionEvaluatorTierResolution resolution)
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
	public FakeAssertionEvaluatorTiers remove(String agent)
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
	public Optional<AssertionEvaluatorTierResolution> resolve(String agent)
	{
		requireThat(agent, "agent").isNotBlank();
		resolutions.incrementAndGet();
		return Optional.ofNullable(agents.get(agent));
	}
}
