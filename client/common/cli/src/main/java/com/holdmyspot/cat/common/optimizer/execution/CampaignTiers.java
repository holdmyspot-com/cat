package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierRun;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.RoleAgents;
import com.holdmyspot.cat.common.optimizer.port.RoleTiers;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappingJson;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.TierMapping;
import com.holdmyspot.cat.common.optimizer.store.TierMappingJson;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The tiers that one campaign's roles run at.
 * <p>
 * A campaign pins the tier of each problem type before the first session that decides the problem type and keeps that
 * tier until it ends, so that another campaign's measurement, or a newer plugin, never moves a running campaign to
 * another tier. A role that decides several problem types runs at the highest tier among them. The tier that CAT
 * bundles for the harness comes first. A problem type that the bundled mapping has no entry for takes the valid entry
 * that a local measurement stored. A problem type without either is measured first, with the stored problem type cases
 * if there are any, and the entry that the measurement found is stored and pinned.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class CampaignTiers implements RoleTiers
{
	private final JsonMapper json;
	private final String harness;
	private final String campaignId;
	private final RoleAgents agents;
	private final TierMapping mapping;
	private final BundledTierMapping bundled;
	private final CampaignStore store;
	private final TierMeasurement measurement;
	private final Map<TierProblemType, AgentTier> pinned = new EnumMap<>(TierProblemType.class);
	private boolean removedProblemTypesDeleted;

	/**
	 * Creates the tiers of a campaign.
	 *
	 * @param json        the JSON mapper
	 * @param harness     the harness, as the stored entries name it
	 * @param campaignId  the campaign's identifier
	 * @param agents      resolves the model and effort of each tier
	 * @param mapping     the stored tier mapping
	 * @param bundled     the tier mapping that CAT bundles for the harness
	 * @param store       the campaign's store, which holds the tiers that the campaign pinned
	 * @param measurement measures a problem type that has no bundled tier and no valid entry
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code bundled} is the mapping of another harness
	 */
	public CampaignTiers(JsonMapper json, String harness, String campaignId, RoleAgents agents, TierMapping mapping,
		BundledTierMapping bundled, CampaignStore store, TierMeasurement measurement)
	{
		requireThat(json, "json").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(campaignId, "campaignId").isNotBlank();
		requireThat(agents, "agents").isNotNull();
		requireThat(mapping, "mapping").isNotNull();
		requireThat(bundled, "bundled").isNotNull();
		requireThat(store, "store").isNotNull();
		requireThat(measurement, "measurement").isNotNull();
		this.json = json;
		this.harness = harness;
		this.campaignId = campaignId;
		this.agents = agents;
		if (!bundled.harness().equals(harness))
		{
			throw new IllegalArgumentException("bundled: the tier mapping is of " + bundled.harness() +
				", but the campaign runs on " + harness);
		}
		this.mapping = mapping;
		this.bundled = bundled;
		this.store = store;
		this.measurement = measurement;
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The first call that decides a problem type pins its entry, measuring the problem type first if it has no valid
	 * entry, and every later call gives the pinned tier, so that a retry runs at the tier of the session that failed.
	 *
	 * @throws InterruptedIOException if the thread is interrupted while a problem type is measured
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
	 * @throws IOException              if the tier cannot be found or measured, or its agent cannot be resolved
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
	 * @throws IOException if the pin cannot be read or stored, or the problem type cannot be measured, or the folder of
	 *   the tier mapping cannot be written, which is checked before the measurement spends a session
	 */
	private AgentTier tierOf(TierProblemType problemType) throws IOException
	{
		AgentTier tier = pinned.get(problemType);
		if (tier != null)
			return tier;
		Optional<ObjectNode> pin = store.readAssertionCheck(campaignId, pinKey(harness, problemType));
		if (pin.isPresent())
			tier = readPinned(pin.get(), problemType);
		else
		{
			Optional<AgentTier> bundledTier = bundled.tier(problemType);
			if (bundledTier.isPresent())
			{
				tier = readPinned(store.writeAssertionCheck(campaignId, pinKey(harness, problemType),
					BundledTierMappingJson.writePin(json, harness, problemType, bundledTier.get())), problemType);
			}
			else
				tier = pinMeasured(problemType);
		}
		pinned.put(problemType, tier);
		return tier;
	}

	/**
	 * Takes the valid entry that a local measurement stored for a problem type, or measures the problem type, and pins
	 * the entry.
	 *
	 * @param problemType the problem type
	 * @return the entry's tier
	 * @throws IOException if the problem type cannot be measured, stored or pinned, or the folder of the tier mapping
	 *   cannot be written, which is checked before the measurement spends a session
	 */
	private AgentTier pinMeasured(TierProblemType problemType) throws IOException
	{
		if (!removedProblemTypesDeleted)
		{
			mapping.deleteRemovedProblemTypes();
			removedProblemTypesDeleted = true;
		}
		TierMappingEntry entry;
		Optional<TierMappingEntry> valid = mapping.validEntry(problemType, harness, agents);
		if (valid.isPresent())
			entry = valid.get();
		else
		{
			mapping.requireWritable();
			entry = measure(problemType);
		}
		return read(store.writeAssertionCheck(campaignId, pinKey(harness, problemType),
			TierMappingJson.writeEntry(json, entry))).tier();
	}

	/**
	 * Reads a pin that the campaign stored.
	 *
	 * @param pin         the stored pin, of a bundled tier or of a measured entry
	 * @param problemType the problem type that the pin is stored for
	 * @return the pinned tier
	 * @throws IOException if the pin is malformed
	 */
	private AgentTier readPinned(ObjectNode pin, TierProblemType problemType) throws IOException
	{
		if (!BundledTierMappingJson.isPin(pin))
			return read(pin).tier();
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
	 * Measures a problem type and stores the entry and the problem type cases that the measurement ran.
	 *
	 * @param problemType the problem type
	 * @return the entry
	 * @throws IOException if a session fails or the result cannot be stored
	 */
	private TierMappingEntry measure(TierProblemType problemType) throws IOException
	{
		TierMeasurement.Measured measured;
		try
		{
			measured = measurement.measure(problemType, harness, mapping.readCases(problemType));
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			InterruptedIOException wrapper = new InterruptedIOException("The measurement of the " + problemType.label() +
				" tier was interrupted");
			wrapper.initCause(e);
			throw wrapper;
		}
		mapping.writeCases(measured.cases());
		mapping.writeEntry(measured.entry());
		return measured.entry();
	}

	/**
	 * Reads a pinned entry.
	 *
	 * @param pin the stored pin
	 * @return the entry
	 * @throws IOException if the pin is not a valid entry
	 */
	private static TierMappingEntry read(ObjectNode pin) throws IOException
	{
		try
		{
			return TierMappingJson.readEntry(pin);
		}
		catch (IllegalArgumentException e)
		{
			throw new IOException("The campaign's pinned tier is malformed: " + e.getMessage(), e);
		}
	}

	/**
	 * Returns the key under which a campaign stores the entry that it pinned for a problem type.
	 *
	 * @param harness the harness
	 * @param problemType    the problem type
	 * @return the key
	 */
	private static Sha256 pinKey(String harness, TierProblemType problemType)
	{
		return Sha256.of(("tier-mapping-pin\n" + harness + "\n" + problemType.label()).getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Describes a problem type whose measurement found no tier that answered every problem type case correctly.
	 * <p>
	 * The notice covers the last round only, the round that decided the entry. When a replacement round ran, that is
	 * the second round, so the notice names the replacement cases and not the void cases that they replaced.
	 *
	 * @param entry the problem type's entry
	 * @return the notice, which names the problem type, each tier's number of correct answers in the last round and the
	 *         cases that it answered wrongly in that round
	 * @throws NullPointerException     if {@code entry} is null
	 * @throws IllegalArgumentException if the entry passed
	 */
	public static String noPassNotice(TierMappingEntry entry)
	{
		requireThat(entry, "entry").isNotNull();
		if (entry.passed())
			throw new IllegalArgumentException("The entry of " + entry.problemType().label() + " passed");
		List<String> counts = new ArrayList<>();
		for (TierRun run : entry.measurement().lastRound())
		{
			counts.add(run.tier().suffix() + " " + run.correctCount() + " of " + run.answers().size() + " (wrong: " +
				String.join(", ", run.failedCaseIds()) + ")");
		}
		return "No tier answered every problem type case of " + entry.problemType().label() +
			" correctly, so its sessions run at " +
			AgentTier.HIGH.suffix() + ". Correct answers: " + String.join("; ", counts) + ".";
	}

	/**
	 * Returns the notices for the problem types that a campaign pinned without a tier that answered every problem type
	 * case correctly.
	 *
	 * @param json       the JSON mapper
	 * @param store      the campaign's store
	 * @param campaignId the campaign's identifier
	 * @param harness    the harness
	 * @return the notices, one per such problem type, in the order of the problem types
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a pin cannot be read
	 */
	public static List<String> noPassNotices(JsonMapper json, CampaignStore store, String campaignId, String harness)
		throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(store, "store").isNotNull();
		requireThat(campaignId, "campaignId").isNotBlank();
		requireThat(harness, "harness").isNotBlank();
		List<String> notices = new ArrayList<>();
		for (TierProblemType problemType : TierProblemType.values())
		{
			Optional<ObjectNode> pin = store.readAssertionCheck(campaignId, pinKey(harness, problemType));
			if (pin.isEmpty())
				continue;
			if (BundledTierMappingJson.isPin(pin.get()))
				continue;
			TierMappingEntry entry = read(pin.get());
			if (!entry.passed())
				notices.add(noPassNotice(entry));
		}
		return notices;
	}
}
