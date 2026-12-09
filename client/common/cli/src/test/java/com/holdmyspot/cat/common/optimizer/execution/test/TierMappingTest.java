package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.execution.CampaignTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.store.TierMappingJson;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;

import org.testng.annotations.Test;

/**
 * Tests the stored tier mapping and how a campaign looks up the tier of a role.
 */
public final class TierMappingTest
{
	/**
	 * Creates the test.
	 */
	public TierMappingTest()
	{
	}

	/**
	 * An entry that was stored is read back unchanged, and so are the problem type cases that it was measured with.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void entryAndCasesRoundTrip() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			TierMappingEntry entry = rig.noPassEntry(TierProblemType.BLOCKING);
			rig.store(entry);

			requireThat(rig.mapping.readEntry(TierProblemType.BLOCKING, TierRig.HARNESS), "entry").
				isEqualTo(Optional.of(entry));
			requireThat(rig.mapping.readCases(TierProblemType.BLOCKING), "cases").
				isEqualTo(Optional.of(rig.casesOf(TierProblemType.BLOCKING)));
			requireThat(TierMappingJson.readEntry(TierMappingJson.writeEntry(TierRig.JSON, entry)), "jsonRoundTrip").
				isEqualTo(entry);
		}
	}

	/**
	 * Every entry that is stored for a harness is read back, and the entries of another harness are not.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void entriesOfAHarnessAreAllRead() throws IOException
	{
		// Requirement: R-E29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			TierMappingEntry blocking = rig.noPassEntry(TierProblemType.BLOCKING);
			TierMappingEntry recovering = rig.passedEntry(TierProblemType.SELF_RECOVERING, AgentTier.MEDIUM);
			rig.store(blocking);
			rig.store(recovering);

			requireThat(rig.mapping.readEntries(TierRig.HARNESS), "entries").isEqualTo(List.of(blocking, recovering));
			requireThat(rig.mapping.readEntries("other-harness"), "otherHarness").isEmpty();
		}
	}

	/**
	 * A problem type that has a valid entry starts no measurement: no author session and no session of any tier runs.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void existingEntryStartsNoMeasurement() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER))
				rig.store(rig.passedEntry(problemType, AgentTier.MEDIUM));

			AgentTier tier = rig.tiers().tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(tier, "tier").isEqualTo(AgentTier.MEDIUM);
			requireThat(rig.sessions, "sessions").isEmpty();
			requireThat(rig.written, "written").isEmpty();
		}
	}

	/**
	 * A problem type that has no entry is measured before the first session that decides it: looking up the role's tier
	 * measures every problem type that the role decides, stores each entry, and gives the tier that the measurement
	 * found.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void missingEntryMeasuresBeforeFirstSession() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			rig.wrong(TierProblemType.BLOCKING, AgentTier.LOW, "case-1");

			AgentTier tier = rig.tiers().tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(tier, "tier").isEqualTo(AgentTier.MEDIUM);
			requireThat(rig.written, "written").isEqualTo(List.of(TierProblemType.BLOCKING, TierProblemType.SELF_RECOVERING));
			requireThat(rig.sessions.stream().map(SessionRequest::role).distinct().toList(), "roles").
				isEqualTo(List.of(SessionRole.TRIAL_FAILURE_CLASSIFIER));
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER))
			{
				requireThat(rig.mapping.readEntry(problemType, TierRig.HARNESS).isPresent(), problemType + "Entry").isTrue();
				requireThat(rig.mapping.readCases(problemType).isPresent(), problemType + "Cases").isTrue();
			}
		}
	}

	/**
	 * A campaign keeps the entry that it started with until it ends, even when another campaign measures the problem type
	 * again and replaces the stored entry.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void campaignKeepsItsPinnedTier() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-mapping")));
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER))
				rig.store(rig.passedEntry(problemType, AgentTier.LOW));
			requireThat(rig.tiers().tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER), "first").isEqualTo(AgentTier.LOW);

			for (TierProblemType problemType : TierProblemType.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER))
				rig.mapping.writeEntry(rig.passedEntry(problemType, AgentTier.HIGH));
			CampaignTiers resumed = rig.tiers();

			requireThat(resumed.tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER), "afterResume").isEqualTo(AgentTier.LOW);
			requireThat(rig.sessions, "sessions").isEmpty();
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
			List<AgentTier> tiers = List.of(AgentTier.LOW, AgentTier.MEDIUM, AgentTier.LOW, AgentTier.HIGH,
				AgentTier.LOW);
			for (int i = 0; i < problemTypes.size(); ++i)
				rig.store(rig.passedEntry(problemTypes.get(i), tiers.get(i)));

			CampaignTiers campaignTiers = rig.tiers();

			requireThat(campaignTiers.tier(RoleAgent.ASSERTION_LINTER), "tier").isEqualTo(AgentTier.HIGH);
			requireThat(campaignTiers.profile(RoleAgent.ASSERTION_LINTER), "profile").
				isEqualTo(rig.profile(RoleAgent.ASSERTION_LINTER, AgentTier.HIGH));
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
			rig.store(rig.passedEntry(TierProblemType.BLOCKING, AgentTier.LOW));
			rig.store(rig.passedEntry(TierProblemType.SELF_RECOVERING, AgentTier.MEDIUM));

			requireThat(rig.tiers().tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER), "tier").isEqualTo(AgentTier.MEDIUM);
		}
	}

	/**
	 * A session that failed and is retried runs at the same tier: asking again for the tier of a role gives the
	 * tier that the first session ran at, and measures nothing again.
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
			rig.wrong(TierProblemType.SELF_RECOVERING, AgentTier.LOW, "case-1");
			CampaignTiers campaignTiers = rig.tiers();

			AgentTier first = campaignTiers.tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);
			int sessionsAfterFirst = rig.sessions.size();
			AgentTier retry = campaignTiers.tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(first, "first").isEqualTo(AgentTier.MEDIUM);
			requireThat(retry, "retry").isEqualTo(first);
			requireThat(rig.sessions.size(), "sessionsAfterRetry").isEqualTo(sessionsAfterFirst);
		}
	}
}
