package com.holdmyspot.cat.common.optimizer.port;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.List;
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
	 * The agent of the strongest tier, which audits the verdicts of the cheaper evaluators, classifies trial failures
	 * and is the evaluator that an assertion records when no cheaper tier passed evaluator selection.
	 */
	String XHIGH_AGENT = "assertion-evaluator-xhigh";
	/**
	 * The agents of the tiers below the xhigh tier, from the cheapest, which evaluator selection tries in turn.
	 */
	List<String> CHEAPER_AGENTS = List.of("assertion-evaluator-low", "assertion-evaluator-medium",
		"assertion-evaluator-high");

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
	 * Indicates whether the harness defines every agent that is cheaper than the xhigh-tier agent.
	 *
	 * @return {@code true} if every agent in {@link #CHEAPER_AGENTS} resolves
	 * @throws IOException          if an agent cannot be resolved
	 * @throws InterruptedException if the thread is interrupted while it waits
	 */
	default boolean definesCheaperAgents() throws IOException, InterruptedException
	{
		for (String agent : CHEAPER_AGENTS)
		{
			if (resolve(agent).isEmpty())
				return false;
		}
		return true;
	}

	/**
	 * Resolves the xhigh-tier agent, whose model and effort the contract's evaluator profile holds.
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
