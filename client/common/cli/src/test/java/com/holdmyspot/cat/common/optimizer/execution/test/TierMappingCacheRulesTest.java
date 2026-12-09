package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests when a stored entry stays valid and what happens to an entry that no longer is.
 */
public final class TierMappingCacheRulesTest
{
	private static final TierProblemType PROBLEM_TYPE = TierProblemType.DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION;

	/**
	 * Creates the test.
	 */
	public TierMappingCacheRulesTest()
	{
	}

	/**
	 * Returns what a tier's agent can change in its definition that affects an entry.
	 *
	 * @return the changed field, as the model, or the effort
	 */
	@DataProvider
	public Object[][] changes()
	{
		return new Object[][]
			{
				{"model"},
				{"effort"}
			};
	}

	/**
	 * Changes the model or the effort that a tier resolves to.
	 *
	 * @param rig    the rig whose agents change
	 * @param tier   the tier
	 * @param change {@code model} or {@code effort}
	 */
	private static void change(TierRig rig, AgentTier tier, String change)
	{
		String model = TierRig.model(tier);
		String effort = TierRig.effort(tier);
		if (change.equals("model"))
			model = model + "-next";
		else
			effort = effort + "-next";
		rig.agents.define(new RoleAgentResolution(RoleAgent.ASSERTION_LINTER.agentName(tier), model, effort));
	}

	/**
	 * A passed entry is invalid when the model or the effort of its tier changed.
	 *
	 * @param change the changed field
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "changes")
	public void passedEntryInvalidWhenItsTierChanges(String change) throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-cache")));
			rig.store(rig.passedEntry(PROBLEM_TYPE, AgentTier.MEDIUM));
			requireThat(rig.mapping.validEntry(PROBLEM_TYPE, TierRig.HARNESS, rig.agents).isPresent(), "beforeChange").
				isTrue();

			change(rig, AgentTier.MEDIUM, change);

			requireThat(rig.mapping.validEntry(PROBLEM_TYPE, TierRig.HARNESS, rig.agents).isPresent(), "afterChange").
				isFalse();
		}
	}

	/**
	 * A passed entry stays valid when a tier other than its own changes.
	 *
	 * @param change the changed field
	 * @throws IOException if the test directory cannot be used
	 */
	@Test(dataProvider = "changes")
	public void passedEntryIgnoresOtherTiers(String change) throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-cache")));
			rig.store(rig.passedEntry(PROBLEM_TYPE, AgentTier.MEDIUM));

			change(rig, AgentTier.LOW, change);
			change(rig, AgentTier.HIGH, change);

			requireThat(rig.mapping.validEntry(PROBLEM_TYPE, TierRig.HARNESS, rig.agents).isPresent(), "valid").isTrue();
		}
	}

	/**
	 * An entry that found no passing tier is invalid when the model or the effort of any tier that it measured changed.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void noPassEntryInvalidWhenAnyTierChanges() throws IOException
	{
		// Requirement: R-E28
		for (AgentTier tier : AgentTier.values())
		{
			for (String change : List.of("model", "effort"))
			{
				try (TemporaryDirectories cleanup = new TemporaryDirectories())
				{
					TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-cache")));
					rig.store(rig.noPassEntry(PROBLEM_TYPE));
					requireThat(rig.mapping.validEntry(PROBLEM_TYPE, TierRig.HARNESS, rig.agents).isPresent(),
						"before" + tier + change).isTrue();

					change(rig, tier, change);

					requireThat(rig.mapping.validEntry(PROBLEM_TYPE, TierRig.HARNESS, rig.agents).isPresent(),
						"after" + tier + change).isFalse();
				}
			}
		}
	}

	/**
	 * An entry that found no passing tier is invalid when the problem type cases changed after it was measured.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void noPassEntryInvalidWhenCasesChange() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-cache")));
			rig.store(rig.noPassEntry(PROBLEM_TYPE));
			List<ProblemTypeCase> changed = new ArrayList<>(rig.casesOf(PROBLEM_TYPE).cases());
			changed.set(0, TierRig.problemTypeCase(PROBLEM_TYPE, "case-1", changed.getFirst().correctAnswer(), "changed"));
			rig.mapping.writeCases(new ProblemTypeCases(PROBLEM_TYPE, changed));

			requireThat(rig.mapping.validEntry(PROBLEM_TYPE, TierRig.HARNESS, rig.agents).isPresent(), "valid").isFalse();
		}
	}

	/**
	 * An entry whose problem type has no stored cases is invalid.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void entryWithoutCasesIsInvalid() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-cache")));
			rig.mapping.writeEntry(rig.passedEntry(PROBLEM_TYPE, AgentTier.LOW));

			requireThat(rig.mapping.readEntry(PROBLEM_TYPE, TierRig.HARNESS).isPresent(), "stored").isTrue();
			requireThat(rig.mapping.validEntry(PROBLEM_TYPE, TierRig.HARNESS, rig.agents).isPresent(), "valid").isFalse();
		}
	}

	/**
	 * An invalid entry is measured again with the stored problem type cases and replaced, and the campaign that found it
	 * invalid runs at the tier that the new measurement found.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void invalidEntryIsMeasuredAgainAndReplaced() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-cache")));
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.ASSERTION_LINTER))
				rig.store(rig.passedEntry(problemType, AgentTier.MEDIUM));
			change(rig, AgentTier.MEDIUM, "model");

			AgentTier tier = rig.tiers().tier(RoleAgent.ASSERTION_LINTER);

			requireThat(tier, "tier").isEqualTo(AgentTier.LOW);
			requireThat(rig.written, "written").isEmpty();
			TierMappingEntry replaced = rig.mapping.readEntry(PROBLEM_TYPE, TierRig.HARNESS).orElseThrow();
			requireThat(replaced.tier(), "replacedTier").isEqualTo(AgentTier.LOW);
			requireThat(rig.mapping.validEntry(PROBLEM_TYPE, TierRig.HARNESS, rig.agents).isPresent(), "valid").isTrue();
		}
	}

	/**
	 * Editing an agent's description or body changes neither its model nor its effort, so the entries stay valid and
	 * nothing is measured again.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void agentDefinitionEditsChangeNothing() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-cache")));
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER))
				rig.store(rig.passedEntry(problemType, AgentTier.HIGH));
			for (AgentTier tier : AgentTier.values())
			{
				rig.agents.define(new RoleAgentResolution(RoleAgent.TRIAL_FAILURE_CLASSIFIER.agentName(tier),
					TierRig.model(tier), TierRig.effort(tier)));
			}

			requireThat(rig.tiers().tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER), "tier").isEqualTo(AgentTier.HIGH);

			requireThat(rig.sessions, "sessions").isEmpty();
			requireThat(rig.written, "written").isEmpty();
		}
	}

	/**
	 * The directory of a problem type that no longer exists is deleted with its entry and cases, and the entry and cases
	 * of every other problem type are not touched.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void removedProblemTypesAreDeleted() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-cache")));
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.ASSERTION_LINTER))
				rig.store(rig.passedEntry(problemType, AgentTier.LOW));
			Path removed = rig.directory.resolve("assertion_linter").resolve("removed_problem_type");
			Files.createDirectories(removed);
			Files.writeString(removed.resolve("cases.json"), "{}");
			Files.writeString(removed.resolve(TierRig.HARNESS + ".json"), "{}");
			Path kept = rig.directory.resolve("assertion_linter").resolve(PROBLEM_TYPE.label()).resolve(TierRig.HARNESS +
				".json");
			byte[] before = Files.readAllBytes(kept);
			Optional<TierMappingEntry> entryBefore = rig.mapping.readEntry(PROBLEM_TYPE, TierRig.HARNESS);

			rig.mapping.deleteRemovedProblemTypes();

			requireThat(Files.exists(removed), "removedExists").isFalse();
			requireThat(Files.readAllBytes(kept), "keptBytes").isEqualTo(before);
			requireThat(rig.mapping.readEntry(PROBLEM_TYPE, TierRig.HARNESS), "keptEntry").isEqualTo(entryBefore);
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.ASSERTION_LINTER))
				requireThat(rig.mapping.readCases(problemType).isPresent(), problemType + "Cases").isTrue();
		}
	}

	/**
	 * A campaign's first lookup deletes the directories of removed problem types before it reads any entry.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void lookupDeletesRemovedProblemTypes() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-cache")));
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER))
				rig.store(rig.passedEntry(problemType, AgentTier.LOW));
			Path removed = rig.directory.resolve("trial_failure_classifier").resolve("removed_problem_type");
			Files.createDirectories(removed);
			Files.writeString(removed.resolve("cases.json"), "{}");

			rig.tiers().tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(Files.exists(removed), "removedExists").isFalse();
		}
	}
}
