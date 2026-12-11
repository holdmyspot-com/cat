package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Admission;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.LogicalTrial;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.statistics.CapCalibration;
import com.holdmyspot.cat.common.optimizer.statistics.ErrorBudget;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.testng.annotations.Test;

/**
 * Tests {@link MeasurementIdentity} and that every trial and result records one.
 */
public final class MeasurementIdentityTest
{
	/**
	 * Creates the test.
	 */
	public MeasurementIdentityTest()
	{
	}

	/**
	 * Explicit acceptance retains the original values, permits only accepted observations, and never supplies missing
	 * observations. Starting a new identity drops the earlier acceptances.
	 */
	@Test
	public void acceptsOnlyObservedChanges()
	{
		// Requirement: R-M3, R-M4
		MeasurementIdentity original = identity(MeasurementCondition.EVALUATOR, "evaluator-original");
		MeasurementIdentity observed = identity(MeasurementCondition.EVALUATOR, "evaluator-accepted");
		MeasurementIdentity accepted = original.acceptChanges(observed);

		requireThat(accepted.values(), "originalValues").isEqualTo(original.values());
		requireThat(accepted.acceptedChanges(), "acceptedChanges").containsExactly(List.of(observed));
		requireThat(accepted.differences(observed), "acceptedDifference").isEmpty();
		requireThat(accepted.differences(original), "originalDifference").isEmpty();
		requireThat(accepted.differences(identity(MeasurementCondition.EVALUATOR, "evaluator-unknown")), "unknownChange").
			containsExactly(List.of(MeasurementCondition.EVALUATOR));
		requireThat(accepted.missing(MeasurementIdentity.EMPTY), "missingObservation").
			containsExactly(List.of(MeasurementCondition.EVALUATOR));
		requireThat(accepted.extendWith(observed).acceptedChanges(), "extendedAcceptances").
			isEqualTo(accepted.acceptedChanges());
		requireThat(accepted.replaceWith(original).differences(observed), "newIdentityDifference").
			containsExactly(List.of(MeasurementCondition.EVALUATOR));
		MeasurementIdentity later = identity(MeasurementCondition.EVALUATOR, "evaluator-later");
		MeasurementIdentity twice = accepted.acceptChanges(later);
		requireThat(twice.differences(observed), "earlierAcceptance").isEmpty();
		requireThat(twice.differences(later), "laterAcceptance").isEmpty();
		requireThat(twice.values(), "originalAfterTwoChanges").isEqualTo(original.values());
	}

	/**
	 * A value accepted for one cell does not authorize the same change in another cell.
	 */
	@Test
	public void acceptanceRemainsCellSpecific()
	{
		// Requirement: R-M3, R-M4
		MeasurementIdentity original = identity(MeasurementCondition.MODEL, "original");
		MeasurementIdentity observed = new MeasurementIdentity(original.values(),
			Map.of("first", Map.of(MeasurementCondition.MODEL, "accepted")));
		MeasurementIdentity accepted = original.acceptChanges(observed);
		MeasurementIdentity elsewhere = new MeasurementIdentity(original.values(),
			Map.of("second", Map.of(MeasurementCondition.MODEL, "accepted")));

		requireThat(accepted.withoutAcceptedChanges(), "originalCellConditions").isEqualTo(original);
		requireThat(accepted.extendWith(observed).withoutAcceptedChanges(), "extendedCellConditions").
			isEqualTo(original);
		requireThat(accepted.differences(observed), "acceptedCell").isEmpty();
		requireThat(accepted.differences(original), "earlierCellEvidence").isEmpty();
		requireThat(accepted.differences(elsewhere), "differentCell").
			containsExactly(List.of(MeasurementCondition.MODEL));
	}

	/**
	 * A changed loader configuration cannot be accepted within a retained identity.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = ".*loader configuration.*")
	public void refusesAcceptedLoaderChange()
	{
		// Requirement: R-M3
		identity(MeasurementCondition.LOADER_CONFIGURATION, "original").acceptChanges(
			identity(MeasurementCondition.LOADER_CONFIGURATION, "changed"));
	}

	/**
	 * Returns an identity with the given values.
	 *
	 * @param entries alternating conditions and values
	 * @return the identity
	 */
	static MeasurementIdentity identity(Object... entries)
	{
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		for (int i = 0; i < entries.length; i += 2)
			values.put((MeasurementCondition) entries[i], (String) entries[i + 1]);
		return new MeasurementIdentity(values);
	}

	/**
	 * Verifies that the differences name each condition that both identities record with different values, and only
	 * those.
	 */
	@Test
	public void differencesNameEachDifferingCondition()
	{
		// Requirement: R-M1
		MeasurementIdentity first = identity(MeasurementCondition.MODEL, "model-a", MeasurementCondition.EVALUATOR, "j1",
			MeasurementCondition.PROMPT_SOURCES, "CLAUDE.md");
		MeasurementIdentity second = identity(MeasurementCondition.MODEL, "model-b", MeasurementCondition.EVALUATOR, "j1",
			MeasurementCondition.REASONING, "high");

		requireThat(first.differences(second), "differences").containsExactly(List.of(MeasurementCondition.MODEL));
		requireThat(first.missing(second), "missing").
			containsExactly(List.of(MeasurementCondition.REASONING, MeasurementCondition.PROMPT_SOURCES));
		requireThat(first.changes(second), "changes").containsExactly(List.of(MeasurementCondition.MODEL,
			MeasurementCondition.REASONING, MeasurementCondition.PROMPT_SOURCES));
		requireThat(first.differences(first), "differences(first)").isEmpty();
	}

	/**
	 * Verifies that extending an identity records newly observed conditions and keeps recorded ones.
	 */
	@Test
	public void extendKeepsRecordedValues()
	{
		// Requirement: R-M1
		MeasurementIdentity recorded = identity(MeasurementCondition.MODEL, "model-a");
		MeasurementIdentity observed = identity(MeasurementCondition.MODEL, "model-b", MeasurementCondition.EVALUATOR,
			"j1");

		requireThat(recorded.extendWith(observed), "extended").isEqualTo(identity(MeasurementCondition.MODEL,
			"model-a", MeasurementCondition.EVALUATOR, "j1"));
		requireThat(recorded.replaceWith(observed), "replaced").isEqualTo(observed);
	}

	/**
	 * Verifies that replacing an identity keeps the conditions that the observation does not report.
	 */
	@Test
	public void replaceKeepsUnreportedValues()
	{
		// Requirement: R-M1
		MeasurementIdentity recorded = identity(MeasurementCondition.MODEL, "model-a", MeasurementCondition.CONTRACT,
			"c1");
		MeasurementIdentity observed = identity(MeasurementCondition.MODEL, "model-b");

		requireThat(recorded.replaceWith(observed), "replaced").isEqualTo(identity(MeasurementCondition.MODEL,
			"model-b", MeasurementCondition.CONTRACT, "c1"));
	}

	/**
	 * Verifies that a blank value is rejected.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void blankValueIsRejected()
	{
		// Requirement: R-M1
		identity(MeasurementCondition.MODEL, " ");
	}

	/**
	 * Verifies that a blank value of a cell is rejected, as a blank campaign-wide value is.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void blankCellValueIsRejected()
	{
		// Requirement: R-M1
		new MeasurementIdentity(Map.of(), Map.of("formatting", Map.of(MeasurementCondition.MODEL, " ")));
	}

	/**
	 * Verifies that a blank cell identifier is rejected.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void blankCellIsRejected()
	{
		// Requirement: R-M1
		new MeasurementIdentity(Map.of(), Map.of(" ", Map.of(MeasurementCondition.MODEL, "model-a")));
	}

	/**
	 * Verifies that an assigned trial records the campaign's measurement identity, and that a completed trial
	 * records the conditions that its run newly observed.
	 */
	@Test
	public void trialRecordsIdentity()
	{
		// Requirement: R-M1
		MeasurementIdentity partial = identity(MeasurementCondition.MODEL, "model-a");
		Campaign campaign = new Builder().confirmed().identity(partial).build();
		campaign = Transitions.apply(campaign, new CampaignEvent.Assign(new Admission.Assign(
			Purpose.DEVELOPMENT, 1, Builder.INCUMBENT, "safety", null,
			TransitionSteps.allocation(campaign, Purpose.DEVELOPMENT))));
		LogicalTrial trial = campaign.trials().getFirst();
		requireThat(trial.identity(), "assigned.identity()").isEqualTo(partial);

		campaign = Transitions.apply(campaign, new CampaignEvent.Start(trial.key()));
		MeasurementIdentity observed = identity(MeasurementCondition.MODEL, "model-a", MeasurementCondition.REASONING,
			"high");
		campaign = Transitions.apply(campaign, new CampaignEvent.Complete(trial.key(), Verdict.PASS, "", List.of(), null,
			observed, null, List.of(), Builder.FILES));
		requireThat(campaign.identity(), "campaign.identity()").isEqualTo(observed);
	}

	/**
	 * Verifies that a prompt certification attempt records the measurement identity it was committed under.
	 */
	@Test
	public void attemptRecordsIdentity()
	{
		// Requirement: R-M1
		Campaign campaign = new Builder().confirmed().readyDevelopment().readyBaseline().build();
		campaign = Transitions.apply(campaign, new CampaignEvent.Commit(
			new CapCalibration(ErrorBudget.promptCertificationLevel(1), Contract.DEFAULT_MINIMUM_PASS_RATE, 262), 11,
			Builder.CONTROL));
		requireThat(campaign.attempt(1).identity(), "attempt.identity()").isEqualTo(campaign.identity());
	}

	/**
	 * Returns an identity that records one cell's observed model and reasoning configuration.
	 *
	 * @param cell the cell's identifier
	 * @param model the observed model
	 * @param reasoning the observed reasoning configuration
	 * @return the identity
	 */
	private static MeasurementIdentity cell(String cell, String model, String reasoning)
	{
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		values.put(MeasurementCondition.MODEL, model);
		values.put(MeasurementCondition.REASONING, reasoning);
		return new MeasurementIdentity(Map.of(MeasurementCondition.EVALUATOR, "evaluator-model"), Map.of(cell, values));
	}

	/**
	 * Verifies that the observed model and reasoning are recorded and compared per cell: two cells that observe
	 * different models do not differ, while a change within one cell does.
	 */
	@Test
	public void observedProfileIsComparedPerCell()
	{
		// Requirement: R-E17
		MeasurementIdentity big = cell("formatting@big/high", "big-observed", "high");
		MeasurementIdentity small = cell("formatting@small/high", "small-observed", "high");
		requireThat(big.differences(small), "differentCells").isEmpty();

		MeasurementIdentity recorded = big.extendWith(small);
		requireThat(recorded.cells().keySet(), "cells").
			isEqualTo(Set.of("formatting@big/high", "formatting@small/high"));
		requireThat(recorded.cells().get("formatting@big/high").get(MeasurementCondition.MODEL), "bigModel").
			isEqualTo("big-observed");

		MeasurementIdentity changed = cell("formatting@small/high", "other-observed", "medium");
		requireThat(recorded.differences(changed), "sameCell").
			containsExactly(List.of(MeasurementCondition.MODEL, MeasurementCondition.REASONING));
		requireThat(recorded.missing(small), "missing").
			containsExactly(List.of(MeasurementCondition.MODEL, MeasurementCondition.REASONING));
		requireThat(recorded.changes(recorded), "changes").isEmpty();

		MeasurementIdentity replaced = recorded.replaceWith(changed);
		requireThat(replaced.cells().get("formatting@small/high").get(MeasurementCondition.MODEL), "smallModel").
			isEqualTo("other-observed");
		requireThat(replaced.cells().get("formatting@big/high").get(MeasurementCondition.MODEL), "keptModel").
			isEqualTo("big-observed");
	}

	/**
	 * Verifies that a condition recorded for the whole campaign applies to every cell that records no value of its
	 * own, and that a cell value equal to it is not kept.
	 */
	@Test
	public void campaignWideValueAppliesToEveryCell()
	{
		// Requirement: R-E17
		MeasurementIdentity campaignWide = identity(MeasurementCondition.MODEL, "model-a");
		MeasurementIdentity sameInCell = new MeasurementIdentity(Map.of(MeasurementCondition.MODEL, "model-a"),
			Map.of("formatting", Map.of(MeasurementCondition.MODEL, "model-a")));
		requireThat(sameInCell, "sameInCell").isEqualTo(campaignWide);

		MeasurementIdentity otherInCell = cell("formatting", "model-b", "high");
		requireThat(campaignWide.differences(otherInCell), "differences").
			containsExactly(List.of(MeasurementCondition.MODEL));
	}

	/**
	 * Verifies that each trial plugin condition is material and records its own part of the plugins: their names,
	 * each base's identity, each project-built plugin's build and its mappings.
	 */
	@Test
	public void eachPluginConditionIsMaterial()
	{
		// Requirement: R-M2
		TrialPlugin.Mapping rules = new TrialPlugin.Mapping(Path.of("rules"), Path.of("rules/codex"));
		TrialPlugin.Build build = new TrialPlugin.Build(List.of("./build"), Path.of("out"));
		TrialPlugin installed = new TrialPlugin("tools@market", "b".repeat(64), new TrialPlugin.Installed(), List.of(),
			null);
		MeasurementIdentity recorded = MeasurementIdentity.ofPlugins(List.of(
			new TrialPlugin("cat", "a".repeat(64), build, List.of(rules), null), installed), Map.of());

		Map<MeasurementCondition, List<TrialPlugin>> changed = new EnumMap<>(MeasurementCondition.class);
		changed.put(MeasurementCondition.PLUGIN_BASES, List.of(
			new TrialPlugin("cat", "c".repeat(64), build, List.of(rules), null), installed));
		changed.put(MeasurementCondition.PLUGIN_BUILDS, List.of(new TrialPlugin("cat", "a".repeat(64),
			new TrialPlugin.Build(List.of("./build", "--release"), Path.of("out")), List.of(rules), null), installed));
		changed.put(MeasurementCondition.PLUGIN_MAPPINGS, List.of(new TrialPlugin("cat", "a".repeat(64), build,
			List.of(new TrialPlugin.Mapping(Path.of("rules"), Path.of("rules/claude"))), null), installed));
		for (Map.Entry<MeasurementCondition, List<TrialPlugin>> entry : changed.entrySet())
		{
			requireThat(entry.getKey().isMaterial(), "isMaterial").withContext(entry.getKey(), "condition").isTrue();
			requireThat(recorded.differences(MeasurementIdentity.ofPlugins(entry.getValue(), Map.of())),
				"differences").containsExactly(List.of(entry.getKey()));
		}
		requireThat(MeasurementCondition.TRIAL_PLUGINS.isMaterial(), "trialPlugins").isTrue();
		requireThat(recorded.differences(MeasurementIdentity.ofPlugins(List.of(installed), Map.of())), "withoutCat").
			containsExactly(List.of(MeasurementCondition.TRIAL_PLUGINS, MeasurementCondition.PLUGIN_BASES,
				MeasurementCondition.PLUGIN_VERSIONS, MeasurementCondition.PLUGIN_BUILDS,
				MeasurementCondition.PLUGIN_MAPPINGS));
		requireThat(MeasurementIdentity.ofPlugins(List.of(), Map.of()).values().
			get(MeasurementCondition.TRIAL_PLUGINS), "none").isEqualTo("none");
	}
}
