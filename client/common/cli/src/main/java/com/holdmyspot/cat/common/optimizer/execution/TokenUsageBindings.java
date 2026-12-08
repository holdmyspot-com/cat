package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Map;
import java.util.Optional;

/**
 * Binds a harness's xhigh row of the token usage profile to the model and effort that the harness's xhigh-tier
 * assertion evaluator agent resolves to.
 * <p>
 * <b>Thread Safety:</b> This class is stateless.
 */
public final class TokenUsageBindings
{
	/**
	 * Prevents instantiation.
	 */
	private TokenUsageBindings()
	{
	}

	/**
	 * Returns a harness's xhigh binding.
	 *
	 * @param harness the harness
	 * @param tiers resolves the harness's assertion evaluator agents
	 * @return the harness's binding, or none if the harness defines no xhigh-tier assertion evaluator agent
	 * @throws NullPointerException if any argument is null
	 * @throws IOException if the agent cannot be resolved
	 */
	public static Map<Harness, TrialProfile> of(Harness harness, AssertionEvaluatorTiers tiers) throws IOException
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(tiers, "tiers").isNotNull();
		Optional<AssertionEvaluatorTierResolution> xhigh;
		try
		{
			xhigh = tiers.resolve(AssertionEvaluatorTiers.XHIGH_AGENT);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			InterruptedIOException interrupted = new InterruptedIOException(
				"Interrupted while it resolved " + AssertionEvaluatorTiers.XHIGH_AGENT);
			interrupted.initCause(e);
			throw interrupted;
		}
		if (xhigh.isEmpty())
			return Map.of();
		return Map.of(harness, xhigh.get().profile());
	}
}
