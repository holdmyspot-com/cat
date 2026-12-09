package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.execution.CampaignTiers;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.testng.annotations.Test;

/**
 * Tests how a campaign looks up the tier of a role when CAT bundles a tier mapping: the bundled tier first, and a local
 * measurement only for a problem type that the bundled mapping has no entry for.
 */
public final class BundledTierLookupTest
{
	/**
	 * Creates the test.
	 */
	public BundledTierLookupTest()
	{
	}

	/**
	 * Builds a bundled mapping that gives some problem types a tier.
	 *
	 * @param tiers the tiers by problem type
	 * @return the mapping
	 */
	private static BundledTierMapping bundled(Map<TierProblemType, AgentTier> tiers)
	{
		return bundled(TierRig.HARNESS, tiers);
	}

	/**
	 * Builds a bundled mapping for a harness that gives some problem types a tier.
	 *
	 * @param harness the harness
	 * @param tiers   the tiers by problem type
	 * @return the mapping
	 */
	private static BundledTierMapping bundled(String harness, Map<TierProblemType, AgentTier> tiers)
	{
		Map<String, Sha256> definitions = new TreeMap<>();
		Map<RoleAgent, Sha256> prompts = new EnumMap<>(RoleAgent.class);
		for (TierProblemType problemType : tiers.keySet())
		{
			RoleAgent role = problemType.role();
			prompts.put(role, Sha256.of(role.name().getBytes(StandardCharsets.UTF_8)));
			for (AgentTier tier : AgentTier.values())
				definitions.put(role.agentName(tier), Sha256.of(role.agentName(tier).getBytes(StandardCharsets.UTF_8)));
		}
		return new BundledTierMapping(harness, tiers, definitions, prompts);
	}

	/**
	 * Returns a mapping that gives every problem type of a role one tier.
	 *
	 * @param role the role
	 * @param tier the tier
	 * @return the tiers by problem type
	 */
	private static Map<TierProblemType, AgentTier> allOf(RoleAgent role, AgentTier tier)
	{
		Map<TierProblemType, AgentTier> tiers = new EnumMap<>(TierProblemType.class);
		for (TierProblemType problemType : TierProblemType.of(role))
			tiers.put(problemType, tier);
		return tiers;
	}

	/**
	 * A role whose problem types the bundled mapping lists is not measured: no session runs, nothing is stored locally,
	 * and the role gets the highest bundled tier of its problem types.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void bundledTierStartsNoMeasurement() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			Map<TierProblemType, AgentTier> tiers = allOf(RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.LOW);
			tiers.put(TierProblemType.SELF_RECOVERING, AgentTier.HIGH);

			AgentTier tier = rig.tiers(bundled(tiers)).tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(tier, "tier").isEqualTo(AgentTier.HIGH);
			requireThat(rig.sessions, "sessions").isEmpty();
			requireThat(rig.written, "written").isEmpty();
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER))
				requireThat(rig.mapping.readEntry(problemType, TierRig.HARNESS).isPresent(), problemType + "Entry").isFalse();
		}
	}

	/**
	 * The bundled tier wins over a tier that an earlier local measurement stored.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void bundledTierIsReadBeforeLocalEntry() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER))
				rig.store(rig.passedEntry(problemType, AgentTier.HIGH));

			AgentTier tier = rig.tiers(bundled(allOf(RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.LOW))).
				tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(tier, "tier").isEqualTo(AgentTier.LOW);
		}
	}

	/**
	 * A problem type that the bundled mapping has no entry for is measured locally, and the problem types that it has
	 * entries for are not.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void onlyMissingProblemTypeIsMeasured() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			rig.wrong(TierProblemType.SELF_RECOVERING, AgentTier.LOW, "case-1");
			Map<TierProblemType, AgentTier> tiers = new EnumMap<>(TierProblemType.class);
			tiers.put(TierProblemType.BLOCKING, AgentTier.LOW);

			AgentTier tier = rig.tiers(bundled(tiers)).tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(tier, "tier").isEqualTo(AgentTier.MEDIUM);
			requireThat(rig.written, "written").isEqualTo(List.of(TierProblemType.SELF_RECOVERING));
			requireThat(rig.mapping.readEntry(TierProblemType.BLOCKING, TierRig.HARNESS).isPresent(), "blockingEntry").
				isFalse();
			requireThat(rig.mapping.readEntry(TierProblemType.SELF_RECOVERING, TierRig.HARNESS).isPresent(),
				"selfRecoveringEntry").isTrue();
		}
	}

	/**
	 * A bundled mapping that lists no entry leaves every problem type to the local measurement, as before CAT bundled
	 * a mapping.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void emptyBundleMeasuresLocally() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));

			AgentTier tier = rig.tiers(BundledTierMapping.empty(TierRig.HARNESS)).tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(tier, "tier").isEqualTo(AgentTier.LOW);
			requireThat(rig.written, "written").isEqualTo(List.of(TierProblemType.BLOCKING, TierProblemType.SELF_RECOVERING));
		}
	}

	/**
	 * A campaign keeps the bundled tier that it started with, even when a newer plugin bundles another tier.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void campaignKeepsItsBundledTier() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			requireThat(rig.tiers(bundled(allOf(RoleAgent.ASSERTION_LINTER, AgentTier.LOW))).
				tier(RoleAgent.ASSERTION_LINTER), "first").isEqualTo(AgentTier.LOW);

			CampaignTiers resumed = rig.tiers(bundled(allOf(RoleAgent.ASSERTION_LINTER, AgentTier.HIGH)));

			requireThat(resumed.tier(RoleAgent.ASSERTION_LINTER), "afterResume").isEqualTo(AgentTier.LOW);
			requireThat(rig.sessions, "sessions").isEmpty();
		}
	}

	/**
	 * A bundled mapping of another harness is refused, because its tiers say nothing about this harness's models.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void bundledMappingOfAnotherHarnessIsRefused() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));

			IllegalArgumentException thrown = expectThrows(IllegalArgumentException.class, () ->
				rig.tiers(bundled("codex", allOf(RoleAgent.ASSERTION_LINTER, AgentTier.LOW))));

			requireThat(thrown.getMessage(), "message").contains("codex").contains(TierRig.HARNESS);
		}
	}

	/**
	 * The notices of problem types where no tier passed come from measured entries, so a bundled pin has none and does
	 * not make the notices fail.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void bundledPinHasNoNotice() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			Map<TierProblemType, AgentTier> tiers = allOf(RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM);
			tiers.putAll(allOf(RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.LOW));
			CampaignTiers campaignTiers = rig.tiers(bundled(tiers));
			campaignTiers.tier(RoleAgent.ASSERTION_LINTER);
			campaignTiers.tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			List<String> notices = CampaignTiers.noPassNotices(TierRig.JSON, rig.store, TierRig.CAMPAIGN,
				TierRig.HARNESS);

			requireThat(notices, "notices").isEmpty();
		}
	}
}
