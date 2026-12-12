package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;

/**
 * The evaluator that decides one evaluated assertion in one harness, and what its evaluator setting counts. An
 * assertion that has no valid evaluator setting has no evaluator: it is not evaluated.
 * <p>
 * The statement claims only what the counts show: that the evaluator matched the expected verdicts of the assertion's
 * assertion certification and agreed with the xhigh-tier evaluator on the counted pilot and audited trials. It
 * says nothing about the user's wishes or about the campaign's real trials.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param harness the harness that runs the evaluator
 * @param test the identifier of the assertion's prompt test
 * @param assertion the identifier of the assertion
 * @param agent the evaluator agent, or {@code null} if the assertion is not evaluated
 * @param model the model that the agent resolved to, or {@code null} if the assertion is not evaluated
 * @param effort the effort that the agent resolved to, or {@code null} when {@code model} is
 * @param reason why the xhigh-tier evaluator decides the assertion, or {@code null} if a cheaper tier does, the
 *   assertion is not evaluated or no reason is recorded, in which case the statement of an xhigh-tier evaluator says
 *   that no reason is recorded
 * @param pilotTrials the guard pilot trials on which the evaluator gave the verdict that the xhigh-tier evaluator gave
 * @param auditedAgreements the audited trials on which the xhigh-tier evaluator gave the verdict that the evaluator
 *   gave
 * @param stale why the assertion's evaluator setting is stale, which is that its agent no longer exists or now resolves
 *   to another model or effort, or {@code null} if the setting is not known to be stale or the contract records none.
 *   An assertion with a stale evaluator setting is not evaluated
 * @param noTierTried {@code true} if the xhigh-tier evaluator decides the assertion because the harness defined no
 *   assertion evaluator agent cheaper than the xhigh-tier agent when evaluator selection ran, so that it tried no tier
 */
public record EvaluatorSettingEntry(Harness harness, String test, String assertion, String agent, String model,
	String effort, String reason, int pilotTrials, int auditedAgreements, String stale, boolean noTierTried)
{
	private static final String AGENT_PREFIX = "assertion-evaluator-";

	/**
	 * Creates an evaluator setting entry.
	 *
	 * @param harness the harness that runs the evaluator
	 * @param test the identifier of the assertion's prompt test
	 * @param assertion the identifier of the assertion
	 * @param agent the evaluator agent, or {@code null} if the assertion is not evaluated
	 * @param model the model that the agent resolved to, or {@code null} if the assertion is not evaluated
	 * @param effort the effort that the agent resolved to, or {@code null} when {@code model} is
	 * @param reason why the xhigh-tier evaluator decides the assertion, or {@code null} if there is none
	 * @param pilotTrials the guard pilot trials on which the evaluator agreed with the xhigh-tier evaluator
	 * @param auditedAgreements the audited trials on which the xhigh-tier evaluator agreed with the evaluator
	 * @param stale why the assertion's evaluator setting is stale, or {@code null} if it is not known to be stale
	 * @param noTierTried {@code true} if evaluator selection tried no tier below the xhigh tier
	 * @throws NullPointerException if {@code harness}, {@code test} or {@code assertion} are null
	 * @throws IllegalArgumentException if a text is blank, a count is negative, the agent, the model and the effort are
	 *   not all given or all {@code null}, the assertion is not evaluated and has a reason, a count, or
	 *   {@code noTierTried}, the evaluator setting is stale and the assertion is evaluated, or {@code noTierTried} is
	 *   {@code true} and the agent is not the xhigh-tier evaluator's
	 */
	public EvaluatorSettingEntry
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(test, "test").isNotBlank();
		requireThat(assertion, "assertion").isNotBlank();
		if (agent == null)
		{
			requireThat(model, "model").isNull();
			requireThat(effort, "effort").isNull();
			requireThat(reason, "reason").isNull();
			requireThat(pilotTrials, "pilotTrials").isEqualTo(0);
			requireThat(auditedAgreements, "auditedAgreements").isEqualTo(0);
			requireThat(noTierTried, "noTierTried").isFalse();
		}
		else
		{
			requireThat(agent, "agent").isNotBlank();
			requireThat(model, "model").isNotBlank();
			requireThat(effort, "effort").isNotBlank();
			requireThat(stale, "stale").isNull();
			requireThat(pilotTrials, "pilotTrials").isNotNegative();
			requireThat(auditedAgreements, "auditedAgreements").isNotNegative();
			if (noTierTried)
				requireThat(agent, "agent").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		}
		if (reason != null)
			requireThat(reason, "reason").isNotBlank();
		if (stale != null)
			requireThat(stale, "stale").isNotBlank();
	}

	/**
	 * Indicates whether an evaluator decides the assertion.
	 *
	 * @return {@code false} if the contract records no valid evaluator setting for the assertion
	 */
	public boolean evaluated()
	{
		return agent != null;
	}

	/**
	 * Indicates whether the xhigh-tier evaluator decides the assertion.
	 *
	 * @return {@code true} if it does
	 */
	public boolean xhigh()
	{
		return AssertionEvaluatorTiers.XHIGH_AGENT.equals(agent);
	}

	/**
	 * Returns the evaluator's tier.
	 *
	 * @return the agent's name without its family prefix, or {@code null} if the assertion is not evaluated
	 */
	public String tier()
	{
		if (agent == null)
			return null;
		if (agent.startsWith(AGENT_PREFIX))
			return agent.substring(AGENT_PREFIX.length());
		return agent;
	}

	/**
	 * Returns the trials on which the evaluator and the xhigh-tier evaluator gave one verdict.
	 *
	 * @return the pilot trials and the audited trials
	 */
	public int agreedTrials()
	{
		return pilotTrials + auditedAgreements;
	}

	/**
	 * Returns the statement of the evaluator setting.
	 *
	 * @return what decides the assertion, with its model and effort and either its agreement counts or its reason, or
	 *   that the assertion is not evaluated and why
	 */
	public String statement()
	{
		if (agent == null)
		{
			if (stale != null)
			{
				return "not evaluated, because its evaluator setting is stale: " + stale + ", so evaluator selection " +
					"must run again for it";
			}
			return "not evaluated, because the contract records no evaluator setting for it, so evaluator selection " +
				"must run for it";
		}
		if (xhigh())
		{
			String statement = "evaluated by the xhigh-tier evaluator (" + model + " at " + effort + " effort)";
			if (noTierTried)
			{
				return statement + ", because no cheaper tier was tried, as the harness defined no assertion " +
					"evaluator agent cheaper than xhigh when evaluator selection ran";
			}
			if (reason == null)
				return statement + "; no reason recorded";
			return statement + ", because " + reason;
		}
		return "evaluated by tier " + tier() + " (" + model + " at " + effort + " effort), which matched its " +
			"expected verdict on " + AssertionEvaluatorSetting.ASSERTION_CERTIFICATION_SIZE + " trials of assertion " +
			"certification (at most 5% disagreement at 95%) and the xhigh-tier evaluator on " + agreedTrials() + " pilot " +
			"trials and audited trials";
	}
}
