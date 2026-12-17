package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.Locale;
import java.util.Optional;

/**
 * An optimizer role that each harness ships an agent for. The optimizer reads the model and effort of the role's agent
 * and launches the role under them.
 * <p>
 * The assertion linter and the trial failure classifier have one agent for each {@link AgentTier}. The other roles have
 * one agent and no tier suffix. A role has a default tier until a stored tier mapping gives it one for a problem type.
 */
public enum RoleAgent
{
	/**
	 * Reviews an evaluated assertion's text.
	 */
	ASSERTION_LINTER("assertion-linter", AgentTier.MEDIUM),
	/**
	 * Decides whether a failed development trial left the user without the turn's result.
	 */
	TRIAL_FAILURE_CLASSIFIER("trial-failure-classifier", AgentTier.LOW),
	/**
	 * Ranks the editing approaches for one cell.
	 */
	PROMPT_APPROACH_RANKER("prompt-approach-ranker", null),
	/**
	 * Writes the contract, writes evaluator trials, rewrites an assertion, writes altered texts and repairs an
	 * assertion's tuned text.
	 */
	CONTRACT_AUTHOR("contract-author", null),
	/**
	 * Edits a copy of the working candidate in response to failure evidence.
	 */
	PROMPT_AUTHOR("prompt-author", null),
	/**
	 * Finds where the cause of an assertion evaluator's answer that CAT refused lies.
	 */
	EVALUATOR_REFUSAL_ANALYST("evaluator-refusal-analyst", null);

	private final String agentPrefix;
	private final AgentTier defaultTier;

	/**
	 * Creates a role.
	 *
	 * @param agentPrefix the name of the role's agent, without a tier suffix
	 * @param defaultTier the tier that the role runs at when none is given, or null if the role has no tiers
	 */
	RoleAgent(String agentPrefix, AgentTier defaultTier)
	{
		this.agentPrefix = agentPrefix;
		this.defaultTier = defaultTier;
	}

	/**
	 * Returns the tier that the role runs at until a stored tier mapping gives it one.
	 *
	 * @return the tier, or empty if the role has one agent and no tiers
	 */
	public Optional<AgentTier> defaultTier()
	{
		return Optional.ofNullable(defaultTier);
	}

	/**
	 * Returns the role's name as session usage records and reports spell it.
	 *
	 * @return the lower-case name, with a space between words, such as {@code assertion linter}
	 */
	public String label()
	{
		return name().toLowerCase(Locale.ROOT).replace('_', ' ');
	}

	/**
	 * Returns the name of the agent of a role that has one agent.
	 *
	 * @return the agent's name, such as {@code contract-author}
	 * @throws IllegalStateException if the role has tiers
	 */
	public String agentName()
	{
		if (defaultTier != null)
			throw new IllegalStateException(agentPrefix + " has an agent for each tier; give the tier.");
		return agentPrefix;
	}

	/**
	 * Returns the name of the agent of a tier of a role that has tiers.
	 *
	 * @param tier the tier
	 * @return the agent's name, such as {@code assertion-linter-low}
	 * @throws NullPointerException if {@code tier} is null
	 * @throws IllegalStateException if the role has one agent and no tiers
	 */
	public String agentName(AgentTier tier)
	{
		requireThat(tier, "tier").isNotNull();
		if (defaultTier == null)
			throw new IllegalStateException(agentPrefix + " has one agent and no tiers.");
		return agentPrefix + "-" + tier.suffix();
	}
}
