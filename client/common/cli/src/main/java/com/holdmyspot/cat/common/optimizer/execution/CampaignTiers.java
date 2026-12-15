package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.RoleAgents;
import com.holdmyspot.cat.common.optimizer.port.RoleTiers;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappingJson;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The tiers that one campaign's roles run at.
 * <p>
 * A campaign pins the tier of each problem type before the first session that decides the problem type and keeps that
 * tier until it ends, so that a newer plugin never moves a running campaign to another tier. A role that decides
 * several problem types runs at the highest tier among them. The tier of a problem type is the one that the tier
 * mapping bundled for the harness gives it. A problem type that the bundled mapping has no entry for runs at
 * {@link AgentTier#HIGH}. A campaign measures no tier and reads or writes no tier mapping outside its own store.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class CampaignTiers implements RoleTiers
{
	private final JsonMapper json;
	private final String harness;
	private final String campaignId;
	private final RoleAgents agents;
	private final BundledTierMapping bundled;
	private final CampaignStore store;
	private final Map<TierProblemType, AgentTier> pinned = new EnumMap<>(TierProblemType.class);

	/**
	 * Creates the tiers of a campaign.
	 *
	 * @param json       the JSON mapper
	 * @param harness    the harness, as the bundled mapping names it
	 * @param campaignId the campaign's identifier
	 * @param agents     resolves the model and effort of each tier
	 * @param bundled    the tier mapping that CAT bundles for the harness
	 * @param store      the campaign's store, which holds the tiers that the campaign pinned
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code bundled} is the mapping of another harness
	 */
	public CampaignTiers(JsonMapper json, String harness, String campaignId, RoleAgents agents,
		BundledTierMapping bundled, CampaignStore store)
	{
		requireThat(json, "json").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(campaignId, "campaignId").isNotBlank();
		requireThat(agents, "agents").isNotNull();
		requireThat(bundled, "bundled").isNotNull();
		requireThat(store, "store").isNotNull();
		this.json = json;
		this.harness = harness;
		this.campaignId = campaignId;
		this.agents = agents;
		if (!bundled.harness().equals(harness))
		{
			throw new IllegalArgumentException("bundled: the tier mapping is of " + bundled.harness() +
				", but the campaign runs on " + harness);
		}
		this.bundled = bundled;
		this.store = store;
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The first call that decides a problem type pins its tier, and every later call gives the pinned tier, so that a
	 * retry runs at the tier of the session that failed.
	 */
	@Override
	public AgentTier tier(RoleAgent role) throws IOException
	{
		requireThat(role, "role").isNotNull();
		AgentTier highest = AgentTier.LOW;
		synchronized (pinned)
		{
			for (TierProblemType problemType : TierProblemType.of(role))
			{
				AgentTier tier = tierOf(problemType);
				if (tier.compareTo(highest) > 0)
					highest = tier;
			}
		}
		return highest;
	}

	/**
	 * Returns the model and effort that a role's next session runs under.
	 *
	 * @param role a role that has tiers
	 * @return the profile of the agent of the role's tier
	 * @throws NullPointerException     if {@code role} is null
	 * @throws IllegalArgumentException if the role has no tiers
	 * @throws IOException              if the tier cannot be pinned, or its agent cannot be resolved
	 */
	public TrialProfile profile(RoleAgent role) throws IOException
	{
		return agents.resolve(role, tier(role)).profile();
	}

	/**
	 * Returns the tier that the campaign pinned for a problem type, pinning it first if the campaign has not.
	 *
	 * @param problemType the problem type
	 * @return the tier
	 * @throws IOException if the pin cannot be read or stored
	 */
	private AgentTier tierOf(TierProblemType problemType) throws IOException
	{
		AgentTier tier = pinned.get(problemType);
		if (tier != null)
			return tier;
		Optional<ObjectNode> pin = store.readAssertionCheck(campaignId, pinKey(harness, problemType));
		if (pin.isEmpty())
		{
			AgentTier chosen = bundled.tier(problemType).orElse(AgentTier.HIGH);
			pin = Optional.of(store.writeAssertionCheck(campaignId, pinKey(harness, problemType),
				BundledTierMappingJson.writePin(json, harness, problemType, chosen)));
		}
		tier = readPinned(pin.get(), problemType);
		pinned.put(problemType, tier);
		return tier;
	}

	/**
	 * Reads a pin that the campaign stored.
	 *
	 * @param pin         the stored pin
	 * @param problemType the problem type that the pin is stored for
	 * @return the pinned tier
	 * @throws IOException if the pin is malformed
	 */
	private AgentTier readPinned(ObjectNode pin, TierProblemType problemType) throws IOException
	{
		try
		{
			return BundledTierMappingJson.readPin(pin, harness, problemType);
		}
		catch (IllegalArgumentException e)
		{
			throw new IOException("The campaign's pinned tier is malformed: " + e.getMessage(), e);
		}
	}

	/**
	 * Returns the key under which a campaign stores the tier that it pinned for a problem type.
	 *
	 * @param harness     the harness
	 * @param problemType the problem type
	 * @return the key
	 */
	private static Sha256 pinKey(String harness, TierProblemType problemType)
	{
		return Sha256.of(("tier-mapping-pin\n" + harness + "\n" + problemType.label()).getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Describes the models that the tier agents of a harness bind by a name that can move.
	 * <p>
	 * A digest of an agent's definition cannot see a model alias move to a newer model, so a bundled tier that was
	 * measured against the old model may no longer suit the new one. A model name that holds no digit is an alias; a
	 * name that carries a version is not. A tier agent whose model the bundled mapping recorded is not named, because
	 * {@link ModelDrift} compares the model that its sessions ran on with the recorded one.
	 *
	 * @param bundled the tier mapping that CAT bundles for the harness
	 * @param agents  resolves the model and effort of each tier of each role
	 * @return the notice, or empty if the bundled mapping lists no entry or no tier agent binds an alias
	 * @throws NullPointerException if any argument is null
	 */
	public static Optional<String> aliasNotice(BundledTierMapping bundled, RoleAgents agents)
	{
		requireThat(bundled, "bundled").isNotNull();
		requireThat(agents, "agents").isNotNull();
		if (bundled.isEmpty())
			return Optional.empty();
		SortedSet<String> aliases = new TreeSet<>();
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isEmpty())
				continue;
			for (AgentTier tier : AgentTier.values())
			{
				// The mapping recorded the model that this agent ran on, and a session on another model is reported
				if (bundled.resolved(role, tier).isPresent())
					continue;
				try
				{
					String model = agents.resolve(role, tier).profile().model();
					if (model != null && model.chars().noneMatch(Character::isDigit))
						aliases.add(model);
				}
				catch (IOException _)
				{
					// An agent that cannot be resolved fails the session that needs it, which says why
				}
			}
		}
		if (aliases.isEmpty())
			return Optional.empty();
		String noun;
		String pronoun;
		if (aliases.size() == 1)
		{
			noun = "alias ";
			pronoun = "it names";
		}
		else
		{
			noun = "aliases ";
			pronoun = "they name";
		}
		return Optional.of("The tier agents of " + bundled.harness() + " bind the model " + noun +
			String.join(", ", aliases) + ", which the harness can move to a newer model, so the bundled tiers may " +
			"no longer suit the model that " + pronoun + " now.");
	}
}
