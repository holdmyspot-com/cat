package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.execution.CampaignTiers;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.ResolvedModel;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests how a campaign looks up the tier of a role: the tier that the bundled tier mapping gives each problem type, and
 * {@code high} for a problem type that it has no entry for, with no measurement and nothing stored outside the
 * campaign.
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
			Path directory = cleanup.add(Files.createTempDirectory("tier-mapping"));
			TierRig rig = new TierRig(directory);
			Map<TierProblemType, AgentTier> tiers = allOf(RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.LOW);
			tiers.put(TierProblemType.SELF_RECOVERING, AgentTier.MEDIUM);

			AgentTier tier = rig.tiers(bundled(tiers)).tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(tier, "tier").isEqualTo(AgentTier.MEDIUM);
			requireThat(rig.sessions, "sessions").isEmpty();
			requireThat(rig.written, "written").isEmpty();
			requireEmpty(directory);
		}
	}

	/**
	 * A role whose problem types the bundled mapping lacks runs at {@code high}: no measurement session runs, no problem
	 * type case is written, and nothing is stored in the tier mapping folder.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void missingBundledEntryRunsAtHighWritesNone() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("tier-mapping"));
			TierRig rig = new TierRig(directory);

			AgentTier tier = rig.tiers(BundledTierMapping.empty(TierRig.HARNESS)).
				tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(tier, "tier").isEqualTo(AgentTier.HIGH);
			requireThat(rig.sessions, "sessions").isEmpty();
			requireThat(rig.written, "written").isEmpty();
			requireEmpty(directory);
		}
	}

	/**
	 * A problem type that the bundled mapping has no entry for runs at {@code high} while the problem types that it has
	 * entries for keep their tiers, so the role runs at the highest of them.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void onlyMissingProblemTypeRunsAtHigh() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("tier-mapping"));
			TierRig rig = new TierRig(directory);
			Map<TierProblemType, AgentTier> tiers = new EnumMap<>(TierProblemType.class);
			tiers.put(TierProblemType.BLOCKING, AgentTier.LOW);

			AgentTier tier = rig.tiers(bundled(tiers)).tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(tier, "tier").isEqualTo(AgentTier.HIGH);
			requireThat(rig.sessions, "sessions").isEmpty();
			requireEmpty(directory);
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
	 * A campaign keeps {@code high} for a problem type that the bundled mapping lacked when it started, even when a
	 * newer plugin bundles a lower tier for it.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void campaignKeepsHighForMissingEntry() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			requireThat(rig.tiers(BundledTierMapping.empty(TierRig.HARNESS)).tier(RoleAgent.ASSERTION_LINTER), "first").
				isEqualTo(AgentTier.HIGH);

			CampaignTiers resumed = rig.tiers(bundled(allOf(RoleAgent.ASSERTION_LINTER, AgentTier.LOW)));

			requireThat(resumed.tier(RoleAgent.ASSERTION_LINTER), "afterResume").isEqualTo(AgentTier.HIGH);
		}
	}

	/**
	 * A session that decides several problem types runs at the highest tier among them.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void severalProblemTypesRunAtHighestTier() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			List<TierProblemType> problemTypes = TierProblemType.of(RoleAgent.ASSERTION_LINTER);
			List<AgentTier> tiers = List.of(AgentTier.LOW, AgentTier.MEDIUM, AgentTier.LOW, AgentTier.MEDIUM,
				AgentTier.LOW);
			Map<TierProblemType, AgentTier> bundledTiers = new EnumMap<>(TierProblemType.class);
			for (int i = 0; i < problemTypes.size(); ++i)
				bundledTiers.put(problemTypes.get(i), tiers.get(i));

			CampaignTiers campaignTiers = rig.tiers(bundled(bundledTiers));

			requireThat(campaignTiers.tier(RoleAgent.ASSERTION_LINTER), "tier").isEqualTo(AgentTier.MEDIUM);
			requireThat(campaignTiers.profile(RoleAgent.ASSERTION_LINTER), "profile").
				isEqualTo(rig.profile(RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM));
		}
	}

	/**
	 * The classifier runs at the higher tier of the {@code blocking} and {@code self_recovering} entries.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void classifierRunsAtHigherOfItsProblemTypes() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			Map<TierProblemType, AgentTier> tiers = new EnumMap<>(TierProblemType.class);
			tiers.put(TierProblemType.BLOCKING, AgentTier.LOW);
			tiers.put(TierProblemType.SELF_RECOVERING, AgentTier.MEDIUM);

			requireThat(rig.tiers(bundled(tiers)).tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER), "tier").
				isEqualTo(AgentTier.MEDIUM);
		}
	}

	/**
	 * A session that failed and is retried runs at the same tier: asking again for the tier of a role gives the tier
	 * that the first session ran at.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void retryRunsAtSameTier() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			CampaignTiers campaignTiers = rig.tiers(bundled(allOf(RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.MEDIUM)));

			AgentTier first = campaignTiers.tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);
			AgentTier retry = campaignTiers.tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(first, "first").isEqualTo(AgentTier.MEDIUM);
			requireThat(retry, "retry").isEqualTo(first);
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
	 * A harness whose tier agents bind a model alias, which the harness can move to a newer model, gets a notice that
	 * the bundled tiers may no longer suit the model that the alias names.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void aliasModelGetsStaleBindingNotice() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			rig.agents.define(new RoleAgentResolution(RoleAgent.ASSERTION_LINTER.agentName(AgentTier.LOW), "haiku",
				"low"));
			rig.agents.define(new RoleAgentResolution(RoleAgent.ASSERTION_LINTER.agentName(AgentTier.MEDIUM), "sonnet",
				"medium"));

			Optional<String> notice = CampaignTiers.aliasNotice(bundled(allOf(RoleAgent.ASSERTION_LINTER, AgentTier.LOW)),
				rig.agents);

			requireThat(notice.isPresent(), "present").isTrue();
			requireThat(notice.get(), "notice").contains("haiku").contains("sonnet").contains("no longer suit");
		}
	}

	/**
	 * An alias whose tier agent the bundled mapping recorded the model for is checked against that model when sessions
	 * run, so the notice that the alias may have moved names only the aliases of the agents that recorded no model.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void recordedAliasGetsNoStaleNotice() throws IOException
	{
		// Requirement: R-I197
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			rig.defineTiers("-1");
			rig.agents.define(new RoleAgentResolution(RoleAgent.ASSERTION_LINTER.agentName(AgentTier.LOW), "haiku",
				"low"));
			rig.agents.define(new RoleAgentResolution(RoleAgent.ASSERTION_LINTER.agentName(AgentTier.MEDIUM), "sonnet",
				"medium"));
			BundledTierMapping plain = bundled(allOf(RoleAgent.ASSERTION_LINTER, AgentTier.LOW));
			Map<String, ResolvedModel> models = new TreeMap<>();
			models.put(RoleAgent.ASSERTION_LINTER.agentName(AgentTier.LOW), new ResolvedModel("claude-haiku-4-5", "low"));
			BundledTierMapping recorded = new BundledTierMapping(TierRig.HARNESS, plain.tiers(), plain.definitions(),
				plain.prompts(), models);

			Optional<String> notice = CampaignTiers.aliasNotice(recorded, rig.agents);

			requireThat(notice.isPresent(), "present").isTrue();
			requireThat(notice.get(), "notice").contains("alias sonnet").doesNotContain("haiku");
			models.put(RoleAgent.ASSERTION_LINTER.agentName(AgentTier.MEDIUM), new ResolvedModel("claude-sonnet-5",
				"medium"));
			BundledTierMapping allRecorded = new BundledTierMapping(TierRig.HARNESS, plain.tiers(), plain.definitions(),
				plain.prompts(), models);
			requireThat(CampaignTiers.aliasNotice(allRecorded, rig.agents), "allRecorded").isEqualTo(Optional.empty());
		}
	}

	/**
	 * A harness whose tier agents bind model names that carry a version gets no notice, because a version does not
	 * move.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void versionedModelGetsNoNotice() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			rig.defineTiers("-1");

			Optional<String> notice = CampaignTiers.aliasNotice(bundled(allOf(RoleAgent.ASSERTION_LINTER, AgentTier.LOW)),
				rig.agents);

			requireThat(notice.isPresent(), "present").isFalse();
		}
	}

	/**
	 * A bundled mapping that lists no entry has no tier that an alias can make stale, so it gets no notice.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void emptyBundleGetsNoAliasNotice() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			rig.agents.define(new RoleAgentResolution(RoleAgent.ASSERTION_LINTER.agentName(AgentTier.LOW), "haiku",
				"low"));

			Optional<String> notice = CampaignTiers.aliasNotice(BundledTierMapping.empty(TierRig.HARNESS), rig.agents);

			requireThat(notice.isPresent(), "present").isFalse();
		}
	}

	/**
	 * Requires that a folder holds nothing, which is how a test shows that no code stored a tier mapping in it.
	 *
	 * @param directory the folder
	 * @throws IOException if the folder cannot be listed
	 */
	private static void requireEmpty(Path directory) throws IOException
	{
		try (Stream<Path> stored = Files.list(directory))
		{
			requireThat(stored.toList(), "stored").isEmpty();
		}
	}
}
