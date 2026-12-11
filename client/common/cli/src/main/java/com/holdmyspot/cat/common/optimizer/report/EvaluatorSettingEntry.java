package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;

/**
 * The evaluator that decides one evaluated assertion in one harness, and what its evaluator setting counts.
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
 * @param agent the evaluator agent
 * @param model the model that the agent resolved to, or {@code null} if the xhigh-tier evaluator's model and effort are
 *   unknown because its agent cannot be resolved
 * @param effort the effort that the agent resolved to, or {@code null} when {@code model} is
 * @param reason why the xhigh-tier evaluator decides the assertion, or {@code null} if a cheaper tier does or no reason
 *   is recorded, in which case the statement of an xhigh-tier evaluator says that no reason is recorded
 * @param pilotTrials the guard pilot trials on which the evaluator gave the verdict that the xhigh-tier evaluator gave
 * @param auditedAgreements the audited trials on which the xhigh-tier evaluator gave the verdict that the evaluator
 *   gave
 * @param stale why the assertion's evaluator setting is stale, which is that its agent no longer exists or now resolves
 *   to another model or effort, or {@code null} if it is not known to be stale. The xhigh-tier evaluator decides an
 *   assertion with a stale evaluator setting, so its {@code agent} is the xhigh-tier evaluator's and its {@code model}
 *   and {@code effort} are what that agent resolves to now
 */
public record EvaluatorSettingEntry(Harness harness, String test, String assertion, String agent, String model,
	String effort, String reason, int pilotTrials, int auditedAgreements, String stale)
{
	private static final String AGENT_PREFIX = "assertion-evaluator-";

	/**
	 * Creates an evaluator setting entry.
	 *
	 * @param harness the harness that runs the evaluator
	 * @param test the identifier of the assertion's prompt test
	 * @param assertion the identifier of the assertion
	 * @param agent the evaluator agent
	 * @param model the model that the agent resolved to, or {@code null} if the xhigh-tier evaluator's model and effort
	 *   are unknown
	 * @param effort the effort that the agent resolved to, or {@code null} when {@code model} is
	 * @param reason why the xhigh-tier evaluator decides the assertion, or {@code null} if there is none
	 * @param pilotTrials the guard pilot trials on which the evaluator agreed with the xhigh-tier evaluator
	 * @param auditedAgreements the audited trials on which the xhigh-tier evaluator agreed with the evaluator
	 * @param stale why the assertion's evaluator setting is stale, or {@code null} if it is not known to be stale
	 * @throws NullPointerException if {@code harness}, {@code test}, {@code assertion} or {@code agent} are null
	 * @throws IllegalArgumentException if a text is blank, a count is negative, the model and the effort are not both
	 *   known or both unknown, a cheaper tier than the xhigh tier has an unknown model, or the evaluator setting is stale
	 *   and its agent is not the xhigh-tier evaluator's
	 */
	public EvaluatorSettingEntry
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(test, "test").isNotBlank();
		requireThat(assertion, "assertion").isNotBlank();
		requireThat(agent, "agent").isNotBlank();
		if (model == null)
			requireThat(effort, "effort").isNull();
		else
		{
			requireThat(model, "model").isNotBlank();
			requireThat(effort, "effort").isNotBlank();
		}
		if (reason != null)
			requireThat(reason, "reason").isNotBlank();
		if (stale != null)
		{
			requireThat(stale, "stale").isNotBlank();
			requireThat(agent, "agent").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		}
		if (model == null)
			requireThat(agent, "agent").isEqualTo(AssertionEvaluatorTiers.XHIGH_AGENT);
		requireThat(pilotTrials, "pilotTrials").isNotNegative();
		requireThat(auditedAgreements, "auditedAgreements").isNotNegative();
	}

	/**
	 * Indicates whether the xhigh-tier evaluator decides the assertion.
	 *
	 * @return {@code true} if it does
	 */
	public boolean xhigh()
	{
		return agent.equals(AssertionEvaluatorTiers.XHIGH_AGENT);
	}

	/**
	 * Returns the evaluator's tier.
	 *
	 * @return the agent's name without its family prefix
	 */
	public String tier()
	{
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
	 *   the cause of a stale evaluator setting
	 */
	public String statement()
	{
		if (xhigh())
		{
			String statement = "evaluated by the xhigh-tier evaluator (" + xhighModelAndEffort() + ")";
			if (stale != null)
			{
				return statement + ", because the assertion's evaluator setting is stale: " + stale + ", so the " +
					"assertion has no valid evaluator setting until evaluator selection runs again at the next " +
					"campaign's confirmation";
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

	/**
	 * Returns the model and effort of the xhigh-tier evaluator.
	 *
	 * @return the model and effort, or the statement that they are unknown
	 */
	private String xhighModelAndEffort()
	{
		if (model == null)
		{
			return "its model and effort are unknown because the harness's xhigh-tier evaluator agent cannot be " +
				"resolved";
		}
		return model + " at " + effort + " effort";
	}
}
