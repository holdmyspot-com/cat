package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Chooses the assertion evaluator that decides an assertion: the evaluator that the contract certified for the
 * assertion while the evaluator setting holds, and otherwise the xhigh-tier evaluator.
 * <p>
 * Each agent is resolved at most once, so that every trial of a driver's run is evaluated under the same model and
 * effort.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe. The driver's thread is its only user.
 */
final class CertifiedEvaluators
{
	private final Harness harness;
	private final AssertionEvaluatorTiers tiers;
	private final Map<String, Optional<AssertionEvaluatorTierResolution>> resolved = new HashMap<>();

	/**
	 * Creates the evaluator choice of one harness.
	 *
	 * @param harness the harness that runs the evaluator sessions
	 * @param tiers resolves the harness's assertion evaluator agents
	 * @throws NullPointerException if any argument is null
	 */
	CertifiedEvaluators(Harness harness, AssertionEvaluatorTiers tiers)
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(tiers, "tiers").isNotNull();
		this.harness = harness;
		this.tiers = tiers;
	}

	/**
	 * Returns the evaluator that decides an assertion.
	 * <p>
	 * An evaluator setting is used when the agent that it records still resolves to the recorded model and effort. A
	 * contract without a setting for the assertion, and a setting whose agent is gone or resolves to another model or
	 * effort, leave the assertion with the xhigh-tier evaluator.
	 *
	 * @param contract the campaign's contract
	 * @param testId the identifier of the assertion's test
	 * @param assertionId the identifier of the assertion
	 * @return the resolution of the evaluator agent that decides the assertion
	 * @throws NullPointerException if any argument is null
	 * @throws IOException if an agent cannot be resolved or the harness has no xhigh-tier evaluator
	 */
	AssertionEvaluatorTierResolution of(Contract contract, String testId, String assertionId) throws IOException
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(testId, "testId").isNotNull();
		requireThat(assertionId, "assertionId").isNotNull();
		Optional<AssertionEvaluatorSetting> setting = contract.evaluatorSetting(harness, testId, assertionId);
		if (setting.isPresent())
		{
			AssertionEvaluatorTierResolution recorded = setting.get().resolution();
			if (!Applicability.evaluatorSettingStale(recorded, resolve(recorded.agent())))
				return recorded;
		}
		return xhigh();
	}

	/**
	 * Returns the text that the certified tier of an assertion reads in place of the text that the user wrote.
	 * <p>
	 * The text is used while the evaluator setting holds, which is when {@link #of} returns the recorded agent.
	 *
	 * @param contract the campaign's contract
	 * @param testId the identifier of the assertion's test
	 * @param assertionId the identifier of the assertion
	 * @return the tuned text, or empty if the assertion is decided on the text that the user wrote
	 * @throws NullPointerException if any argument is null
	 * @throws IOException if an agent cannot be resolved
	 */
	Optional<String> tunedText(Contract contract, String testId, String assertionId) throws IOException
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(testId, "testId").isNotNull();
		requireThat(assertionId, "assertionId").isNotNull();
		Optional<AssertionEvaluatorSetting> setting = contract.evaluatorSetting(harness, testId, assertionId);
		if (setting.isEmpty() || setting.get().tunedText() == null)
			return Optional.empty();
		if (Applicability.evaluatorSettingStale(setting.get().resolution(), resolve(setting.get().resolution().agent())))
			return Optional.empty();
		return Optional.of(setting.get().tunedText());
	}

	/**
	 * Returns the xhigh-tier evaluator.
	 *
	 * @return the resolution of the xhigh-tier evaluator agent
	 * @throws IOException if the agent cannot be resolved or the harness defines none
	 */
	AssertionEvaluatorTierResolution xhigh() throws IOException
	{
		Optional<AssertionEvaluatorTierResolution> xhigh = resolve(AssertionEvaluatorTiers.XHIGH_AGENT);
		if (xhigh.isEmpty())
		{
			throw new IOException("The " + harness.commandName() + " harness defines no " +
				AssertionEvaluatorTiers.XHIGH_AGENT + " agent, which evaluates every assertion that has no valid " +
				"certified evaluator.");
		}
		return xhigh.get();
	}

	/**
	 * Resolves an agent, once.
	 *
	 * @param agent the agent's name
	 * @return the agent's resolution, or empty if the harness defines no such agent
	 * @throws IOException if the agent cannot be resolved
	 */
	private Optional<AssertionEvaluatorTierResolution> resolve(String agent) throws IOException
	{
		Optional<AssertionEvaluatorTierResolution> known = resolved.get(agent);
		if (known != null)
			return known;
		Optional<AssertionEvaluatorTierResolution> resolution;
		try
		{
			resolution = tiers.resolve(agent);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			InterruptedIOException interrupted = new InterruptedIOException("Interrupted while it resolved " + agent);
			interrupted.initCause(e);
			throw interrupted;
		}
		resolved.put(agent, resolution);
		return resolution;
	}
}
