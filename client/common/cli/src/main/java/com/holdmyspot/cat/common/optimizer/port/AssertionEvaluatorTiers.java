package com.holdmyspot.cat.common.optimizer.port;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import java.io.IOException;
import java.util.Optional;

/**
 * Resolves the assertion evaluator agents of one harness to the model and effort that their definitions name.
 * <p>
 * <b>Thread Safety:</b> Implementations need not be thread-safe.
 */
@FunctionalInterface
public interface AssertionEvaluatorTiers
{
	/**
	 * The agent of the strongest tier, which decides every assertion that has no valid certified evaluator.
	 */
	String XHIGH_AGENT = "assertion-evaluator-xhigh";

	/**
	 * Resolves an assertion evaluator agent.
	 *
	 * @param agent the agent's name, such as {@code assertion-evaluator-low}
	 * @return the agent's resolution, or empty if the harness defines no such agent
	 * @throws NullPointerException if {@code agent} is null
	 * @throws IllegalArgumentException if {@code agent} is blank
	 * @throws IOException if the agent cannot be resolved
	 * @throws InterruptedException if the thread is interrupted while it waits
	 */
	Optional<AssertionEvaluatorTierResolution> resolve(String agent) throws IOException, InterruptedException;
}
