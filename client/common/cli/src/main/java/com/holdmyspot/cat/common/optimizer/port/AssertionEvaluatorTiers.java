package com.holdmyspot.cat.common.optimizer.port;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import java.io.IOException;
import java.io.InterruptedIOException;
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

	/**
	 * Resolves the xhigh-tier agent, whose model and effort the frozen assertion evaluator of every new contract holds.
	 *
	 * @return the agent's resolution
	 * @throws IOException if the agent cannot be resolved, the thread is interrupted while it waits, or the harness
	 *   defines no such agent
	 */
	default AssertionEvaluatorTierResolution xhigh() throws IOException
	{
		Optional<AssertionEvaluatorTierResolution> xhigh;
		try
		{
			xhigh = resolve(XHIGH_AGENT);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			InterruptedIOException interrupted = new InterruptedIOException("Interrupted while it resolved " + XHIGH_AGENT);
			interrupted.initCause(e);
			throw interrupted;
		}
		if (xhigh.isEmpty())
			throw new IOException("The harness defines no " + XHIGH_AGENT + " agent.");
		return xhigh.get();
	}
}
