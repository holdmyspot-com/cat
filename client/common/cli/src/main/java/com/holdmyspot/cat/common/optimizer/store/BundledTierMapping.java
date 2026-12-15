package com.holdmyspot.cat.common.optimizer.store;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The tier mapping that CAT bundles for a harness: the tier of each problem type, keyed by the agent that decides the
 * problem type and by the problem type. The mapping binds no model and no effort, because a user cannot change the
 * model or the effort that a tier of an agent binds: only the agent definitions of the shipped plugin bind them.
 * <p>
 * The digests of those definitions and of the prompts that the tiers were measured with let the build tell that an
 * agent changed after the tiers were generated. A digest cannot see a model alias that the harness moved to a newer
 * model, so the mapping also records the model and the effort that the harness reported for the tiers that the entries
 * name, and a later session that ran on another model shows the move.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param harness     the harness that the tiers were measured on
 * @param tiers       the tier of each problem type that the mapping has an entry for
 * @param definitions the digest of the definition of each tier of each agent that has an entry, by agent name
 * @param prompts     the digest of the prompt of each agent that has an entry
 * @param models      the model and effort that the harness reported for the sessions of each tier agent that an entry
 *                    names, by agent name. A tier agent that is absent was not observed, so a session of it is not
 *                    compared.
 */
public record BundledTierMapping(String harness, Map<TierProblemType, AgentTier> tiers,
	Map<String, Sha256> definitions, Map<RoleAgent, Sha256> prompts, Map<String, ResolvedModel> models)
{
	/**
	 * Creates a mapping that records no model.
	 *
	 * @param harness     the harness that the tiers were measured on
	 * @param tiers       the tier of each problem type that the mapping has an entry for
	 * @param definitions the digest of the definition of each tier of each agent that has an entry, by agent name
	 * @param prompts     the digest of the prompt of each agent that has an entry
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code harness} is blank, or the mapping has an entry for an agent but lacks
	 *                                  the digest of one of the agent's definitions or of its prompt
	 */
	public BundledTierMapping(String harness, Map<TierProblemType, AgentTier> tiers, Map<String, Sha256> definitions,
		Map<RoleAgent, Sha256> prompts)
	{
		this(harness, tiers, definitions, prompts, Map.of());
	}

	/**
	 * Creates a mapping.
	 *
	 * @param harness     the harness that the tiers were measured on
	 * @param tiers       the tier of each problem type that the mapping has an entry for
	 * @param definitions the digest of the definition of each tier of each agent that has an entry, by agent name
	 * @param prompts     the digest of the prompt of each agent that has an entry
	 * @param models      the model and effort that the harness reported for each tier agent that was observed, by agent
	 *                    name
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code harness} is blank, the mapping has an entry for an agent but lacks the
	 *                                  digest of one of the agent's definitions or of its prompt, or {@code models}
	 *                                  names an agent that has no definition digest
	 */
	public BundledTierMapping
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(tiers, "tiers").isNotNull();
		requireThat(definitions, "definitions").isNotNull();
		requireThat(prompts, "prompts").isNotNull();
		requireThat(models, "models").isNotNull();
		Map<TierProblemType, AgentTier> tiersCopy = new EnumMap<>(TierProblemType.class);
		tiersCopy.putAll(tiers);
		tiers = Collections.unmodifiableMap(tiersCopy);
		definitions = Collections.unmodifiableMap(new TreeMap<>(definitions));
		Map<RoleAgent, Sha256> promptsCopy = new EnumMap<>(RoleAgent.class);
		promptsCopy.putAll(prompts);
		prompts = Collections.unmodifiableMap(promptsCopy);
		models = Collections.unmodifiableMap(new TreeMap<>(models));
		for (String name : models.keySet())
		{
			if (!definitions.containsKey(name))
			{
				throw new IllegalArgumentException("resolved_models: the mapping records a model for " + name +
					" but has no digest of its definition");
			}
		}
		for (TierProblemType problemType : tiers.keySet())
		{
			RoleAgent role = problemType.role();
			for (AgentTier tier : AgentTier.values())
			{
				String name = role.agentName(tier);
				if (!definitions.containsKey(name))
				{
					throw new IllegalArgumentException("definition_digests: the mapping has an entry for " +
						problemType.label() + " but no digest of the definition of " + name);
				}
			}
			if (!prompts.containsKey(role))
			{
				throw new IllegalArgumentException("prompt_digests: the mapping has an entry for " +
					problemType.label() + " but no digest of the prompt of " + EnumNames.lowerCase(role));
			}
		}
	}

	/**
	 * Returns a mapping that has no entry, so that a campaign measures every problem type locally.
	 *
	 * @param harness the harness
	 * @return the mapping
	 * @throws NullPointerException     if {@code harness} is null
	 * @throws IllegalArgumentException if {@code harness} is blank
	 */
	public static BundledTierMapping empty(String harness)
	{
		return new BundledTierMapping(harness, Map.of(), Map.of(), Map.of());
	}

	/**
	 * Indicates whether the mapping has no entry.
	 *
	 * @return {@code true} if it has none
	 */
	public boolean isEmpty()
	{
		return tiers.isEmpty();
	}

	/**
	 * Returns the tier of a problem type.
	 *
	 * @param problemType the problem type
	 * @return the tier, or empty if the mapping has no entry for the problem type
	 * @throws NullPointerException if {@code problemType} is null
	 */
	public Optional<AgentTier> tier(TierProblemType problemType)
	{
		requireThat(problemType, "problemType").isNotNull();
		return Optional.ofNullable(tiers.get(problemType));
	}

	/**
	 * Returns the model and effort that the harness reported for the sessions of a tier agent when the tiers were
	 * measured.
	 *
	 * @param role the agent's role
	 * @param tier the tier
	 * @return the model, or empty if the mapping recorded none for the tier agent
	 * @throws NullPointerException if any argument is null
	 */
	public Optional<ResolvedModel> resolved(RoleAgent role, AgentTier tier)
	{
		requireThat(role, "role").isNotNull();
		requireThat(tier, "tier").isNotNull();
		return Optional.ofNullable(models.get(role.agentName(tier)));
	}

	/**
	 * Returns the problem types that the mapping has no entry for.
	 *
	 * @return the problem types, in the order of {@link TierProblemType}
	 */
	public List<TierProblemType> missing()
	{
		List<TierProblemType> missing = new ArrayList<>();
		for (TierProblemType problemType : TierProblemType.values())
		{
			if (!tiers.containsKey(problemType))
				missing.add(problemType);
		}
		return missing;
	}
}
