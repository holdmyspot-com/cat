package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationParameter;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationParameters;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord;
import com.holdmyspot.cat.common.optimizer.campaign.ContractIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.CellCounts;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationProcedure;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.statistics.ErrorBudget;
import com.holdmyspot.cat.common.optimizer.statistics.PairedComparison;
import com.holdmyspot.cat.common.optimizer.statistics.SignificanceLevel;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link Applicability}.
 */
public final class ApplicabilityTest
{
	/**
	 * Creates the test.
	 */
	public ApplicabilityTest()
	{
	}

	/**
	 * Returns one material change kind per row: the condition that records it.
	 *
	 * @return the rows
	 */
	@DataProvider
	public static Object[][] changeKinds()
	{
		return new Object[][]
			{
				{MeasurementCondition.CONTRACT},
				{MeasurementCondition.GENERATOR},
				{MeasurementCondition.EVALUATOR},
				{MeasurementCondition.MODEL},
				{MeasurementCondition.REASONING},
				{MeasurementCondition.PROVIDER},
				{MeasurementCondition.HARNESS_VERSION},
				{MeasurementCondition.SESSION_ENVIRONMENT_VERSION},
				{MeasurementCondition.LOADER_CONFIGURATION},
				{MeasurementCondition.PROMPT_SOURCES}
			};
	}

	/**
	 * Returns a full identity in which one condition has another value.
	 *
	 * @param condition the condition to change
	 * @return the identity
	 */
	private static MeasurementIdentity changed(MeasurementCondition condition)
	{
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		values.putAll(Builder.confirmedIdentity("model-a").values());
		values.put(condition, "changed");
		return new MeasurementIdentity(values);
	}

	/**
	 * Verifies that a result is current while no recorded condition or prompt content changed.
	 */
	@Test
	public void unchangedResultIsCurrent()
	{
		// Requirement: R-M2
		Sha256 snapshot = Builder.snapshot("candidate");
		Applicability applicability = Applicability.of(snapshot, Builder.OBSERVED, snapshot,
			Builder.observed("model-a"));
		requireThat(applicability.status(), "status").isEqualTo(Applicability.Status.CURRENT);
		requireThat(applicability.promptContentChanged(), "promptContentChanged").isFalse();
		requireThat(applicability.changed(), "changed").isEmpty();
	}

	/**
	 * Verifies that each material condition change makes a result historical and names the condition.
	 *
	 * @param condition the condition that changes
	 */
	@Test(dataProvider = "changeKinds")
	public void conditionChangeMakesResultHistorical(MeasurementCondition condition)
	{
		// Requirement: R-M2
		Sha256 snapshot = Builder.snapshot("candidate");
		Applicability applicability = Applicability.of(snapshot, Builder.confirmedIdentity("model-a"),
			snapshot, changed(condition));
		requireThat(applicability.status(), "status").isEqualTo(Applicability.Status.HISTORICAL);
		requireThat(applicability.changed(), "changed").containsExactly(List.of(condition));
		requireThat(applicability.promptContentChanged(), "promptContentChanged").isFalse();
	}

	/**
	 * Verifies that a change to the behavioural prompt content makes a result historical.
	 */
	@Test
	public void promptContentChangeMakesResultHistorical()
	{
		// Requirement: R-M2
		Applicability applicability = Applicability.of(Builder.snapshot("candidate"),
			Builder.OBSERVED, Builder.snapshot("edited"), Builder.OBSERVED);
		requireThat(applicability.status(), "status").isEqualTo(Applicability.Status.HISTORICAL);
		requireThat(applicability.promptContentChanged(), "promptContentChanged").isTrue();
		requireThat(applicability.changed(), "changed").isEmpty();
	}

	/**
	 * Verifies that a condition missing from the current observation does not make a result historical, and is named
	 * as unchecked.
	 */
	@Test
	public void missingConditionIsNotAChange()
	{
		// Requirement: R-M2, R-M6
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		values.putAll(Builder.OBSERVED.values());
		values.remove(MeasurementCondition.PROMPT_SOURCES);
		Sha256 snapshot = Builder.snapshot("candidate");
		Applicability applicability = Applicability.of(snapshot, Builder.OBSERVED, snapshot,
			new MeasurementIdentity(values));
		requireThat(applicability.status(), "status").isEqualTo(Applicability.Status.CURRENT);
		requireThat(applicability.changed(), "changed").isEmpty();
		requireThat(applicability.unchecked(), "unchecked").
			containsExactly(List.of(MeasurementCondition.PROMPT_SOURCES));
	}

	/**
	 * Verifies that a historical prompt certification attempt is kept, with its outcome, after a material change.
	 */
	@Test
	public void historicalAttemptIsKept()
	{
		// Requirement: R-M2
		PromptCertificationAttempt attempt = certifiedAttempt();
		MeasurementIdentity observed = changed(MeasurementCondition.MODEL);
		requireThat(attempt.outcome(), "outcome").isEqualTo(Outcome.PROMPT_CERTIFIED);
		Applicability applicability = Applicability.of(attempt.candidate().snapshot(), attempt.identity(),
			attempt.candidate().snapshot(), observed);
		requireThat(applicability.status(), "status").isEqualTo(Applicability.Status.HISTORICAL);
		requireThat(applicability.changed(), "changed").containsExactly(List.of(MeasurementCondition.MODEL));
	}

	/**
	 * Returns one information-only condition per row.
	 *
	 * @return the rows
	 */
	@DataProvider
	public static Object[][] informationOnly()
	{
		return new Object[][]
			{
				{MeasurementCondition.RUNNER_VERSION},
				{MeasurementCondition.CAT_VERSION}
			};
	}

	/**
	 * Verifies that a change to the runner or CAT version alone keeps a result current.
	 *
	 * @param condition the condition that changes
	 */
	@Test(dataProvider = "informationOnly")
	public void versionChangeAloneKeepsResultCurrent(MeasurementCondition condition)
	{
		// Requirement: R-M2
		Sha256 snapshot = Builder.snapshot("candidate");
		Applicability applicability = Applicability.of(snapshot, Builder.confirmedIdentity("model-a"),
			snapshot, changed(condition));
		requireThat(applicability.status(), "status").isEqualTo(Applicability.Status.CURRENT);
		requireThat(applicability.changed(), "changed").isEmpty();
	}

	/**
	 * Returns the current evaluator version per row, with the applicability of a prompt certification whose recorded
	 * evaluator version is {@code evaluator-1}.
	 *
	 * @return the rows
	 */
	@DataProvider
	public static Object[][] evaluatorVersions()
	{
		return new Object[][]
			{
				{"evaluator-1", Applicability.Status.CURRENT},
				{"evaluator-2", Applicability.Status.HISTORICAL}
			};
	}

	/**
	 * Verifies that a prompt certification stays current while its evaluator version is unchanged and is historical under
	 * a new evaluator version.
	 *
	 * @param currentEvaluator the current evaluator version
	 * @param expected the prompt certification's applicability
	 */
	@Test(dataProvider = "evaluatorVersions")
	public void evaluatorVersionDecidesApplicability(String currentEvaluator, Applicability.Status expected)
	{
		// Requirement: R-M2
		PromptCertificationAttempt attempt = certifiedAttempt();
		requireThat(attempt.identity().values().get(MeasurementCondition.EVALUATOR), "recordedEvaluator").
			isEqualTo("evaluator-1");
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		values.putAll(attempt.identity().values());
		values.put(MeasurementCondition.EVALUATOR, currentEvaluator);
		Applicability applicability = Applicability.of(attempt, attempt.candidate().snapshot(),
			new MeasurementIdentity(values, attempt.identity().cells()),
			PromptCertificationParameters.current(1, Contract.DEFAULT_MINIMUM_PASS_RATE));
		requireThat(applicability.status(), "status").isEqualTo(expected);
	}

	/**
	 * Returns the current resolution of the assertion evaluator agent per row, with whether an evaluator setting that
	 * recorded {@code assertion-evaluator-low} at {@code haiku} and {@code medium} is stale under it.
	 *
	 * @return the rows
	 */
	@DataProvider
	public static Object[][] evaluatorResolutions()
	{
		return new Object[][]
			{
				{Optional.of(new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium")), false},
				{Optional.of(new AssertionEvaluatorTierResolution("assertion-evaluator-low", "sonnet", "medium")), true},
				{Optional.of(new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "high")), true},
				{Optional.empty(), true}
			};
	}

	/**
	 * Verifies that an evaluator setting is stale when its assertion evaluator agent no longer exists or now resolves to
	 * a different model or effort, and valid while the resolution is unchanged.
	 *
	 * @param current the agent's resolution now
	 * @param stale {@code true} if the evaluator setting is stale
	 */
	@Test(dataProvider = "evaluatorResolutions")
	public void resolutionMismatchStalesEvaluatorSetting(Optional<AssertionEvaluatorTierResolution> current,
		boolean stale)
	{
		// Requirement: R-L32
		AssertionEvaluatorTierResolution recorded = new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku",
			"medium");
		requireThat(Applicability.evaluatorSettingStale(recorded, current), "stale").isEqualTo(stale);
	}

	/**
	 * Verifies that a verdict that was recorded under the earlier model and effort stays current after the evaluator
	 * agent's resolution changes, while the evaluator setting that used the agent is stale.
	 */
	@Test
	public void verdictOutlivesResolutionMismatch()
	{
		// Requirement: R-L32
		AssertionEvaluatorTierResolution recorded = new AssertionEvaluatorTierResolution(
			"assertion-evaluator-low", "haiku", "medium");
		Optional<AssertionEvaluatorTierResolution> current = Optional.of(new AssertionEvaluatorTierResolution(
			"assertion-evaluator-low", "sonnet", "medium"));
		Sha256 snapshot = Builder.snapshot("candidate");

		Applicability verdict = Applicability.of(snapshot, Builder.confirmedIdentity("model-a"), snapshot,
			Builder.confirmedIdentity("model-a"));

		requireThat(Applicability.evaluatorSettingStale(recorded, current), "stale").isTrue();
		requireThat(verdict.status(), "verdict.status").isEqualTo(Applicability.Status.CURRENT);
		requireThat(verdict.changed(), "verdict.changed").isEmpty();
	}

	/**
	 * Verifies that a changed evaluator setting makes a prompt certification historical through the contract identity,
	 * and that an unchanged setting keeps it current.
	 */
	@Test
	public void changedSettingMakesResultHistorical()
	{
		// Requirement: R-L25
		ProposalSchema schema = new ProposalSchema(JsonMapper.builder().build());
		AssertionEvaluatorSetting low = new AssertionEvaluatorSetting(Harness.CLAUDE, "plain_list",
			"keeps_requested_tone", new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium"),
			null);
		AssertionEvaluatorSetting medium = new AssertionEvaluatorSetting(Harness.CLAUDE, "plain_list",
			"keeps_requested_tone", new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "sonnet", "medium"),
			null);
		Contract certified = ContractFixtures.withEvaluatorSettings(ContractFixtures.contract(), List.of(low));
		Contract changed = ContractFixtures.withEvaluatorSettings(ContractFixtures.contract(), List.of(medium));
		Sha256 snapshot = Builder.snapshot("candidate");

		Applicability unchanged = Applicability.of(snapshot, withContract(ContractIdentity.of(schema, certified)),
			snapshot, withContract(ContractIdentity.of(schema, certified)));
		Applicability edited = Applicability.of(snapshot, withContract(ContractIdentity.of(schema, certified)),
			snapshot, withContract(ContractIdentity.of(schema, changed)));

		requireThat(unchanged.status(), "unchanged.status").isEqualTo(Applicability.Status.CURRENT);
		requireThat(edited.status(), "edited.status").isEqualTo(Applicability.Status.HISTORICAL);
		requireThat(edited.changed(), "edited.changed").containsExactly(List.of(MeasurementCondition.CONTRACT));
	}

	/**
	 * Returns the fixture identity with another contract identity.
	 *
	 * @param contract the contract identity
	 * @return the identity
	 */
	private static MeasurementIdentity withContract(Sha256 contract)
	{
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		values.putAll(Builder.confirmedIdentity("model-a").values());
		values.put(MeasurementCondition.CONTRACT, contract.hex());
		return new MeasurementIdentity(values);
	}

	/**
	 * Returns a current minimum pass rate per row, with whether a prompt certification recorded at
	 * {@link Contract#DEFAULT_MINIMUM_PASS_RATE} stays current under it.
	 *
	 * @return the rows
	 */
	@DataProvider
	public static Object[][] currentPassRates()
	{
		BigDecimal recorded = Contract.DEFAULT_MINIMUM_PASS_RATE;
		return new Object[][]
			{
				// The recorded threshold is above the current one
				{recorded.subtract(new BigDecimal("0.01")), true},
				{recorded, true},
				// The recorded threshold is below the current one
				{recorded.add(new BigDecimal("0.01")), false}
			};
	}

	/**
	 * Verifies that a prompt certification stays current while its recorded pass-probability threshold is at least the
	 * current one, and is historical, naming the parameter, otherwise.
	 *
	 * @param currentPassRate the current minimum pass rate
	 * @param staysCurrent {@code true} if the prompt certification stays current
	 */
	@Test(dataProvider = "currentPassRates")
	public void passRateDecidesApplicability(BigDecimal currentPassRate, boolean staysCurrent)
	{
		// Requirement: R-M2
		SignificanceLevel level = ErrorBudget.promptCertificationLevel(1);
		assertParameterApplicability(new PromptCertificationParameters(currentPassRate, PairedComparison.MARGIN, level),
			staysCurrent,
			PromptCertificationParameter.MINIMUM_PASS_RATE);
	}

	/**
	 * Returns a current prompt certification level per row, with whether a prompt certification recorded at the level of
	 * the first attempt stays current under it.
	 *
	 * @return the rows
	 */
	@DataProvider
	public static Object[][] currentLevels()
	{
		BigInteger recorded = ErrorBudget.promptCertificationLevel(1).threshold();
		return new Object[][]
			{
				// The recorded level is below the current one
				{new SignificanceLevel(recorded.subtract(BigInteger.ONE)), true},
				{new SignificanceLevel(recorded), true},
				// The recorded level is above the current one
				{new SignificanceLevel(recorded.add(BigInteger.ONE)), false}
			};
	}

	/**
	 * Verifies that a prompt certification stays current while its recorded prompt certification level is at most the
	 * current level for its attempt index, and is historical, naming the parameter, otherwise.
	 *
	 * @param currentLevel the current prompt certification level
	 * @param staysCurrent {@code true} if the prompt certification stays current
	 */
	@Test(dataProvider = "currentLevels")
	public void levelDecidesApplicability(SignificanceLevel currentLevel, boolean staysCurrent)
	{
		// Requirement: R-M2
		PromptCertificationParameters current = new PromptCertificationParameters(Contract.DEFAULT_MINIMUM_PASS_RATE,
			PairedComparison.MARGIN, currentLevel);
		assertParameterApplicability(current, staysCurrent, PromptCertificationParameter.PROMPT_CERTIFICATION_LEVEL);
	}

	/**
	 * A prompt certification record compared with a changed prompt file, evaluator version and session environment
	 * version is historical and names each change. The trial model, which only a session observes, is unchecked rather
	 * than changed.
	 */
	@Test
	public void recordNamesEachChangedCondition()
	{
		// Requirement: R-M6
		PromptCertificationRecord record = record();
		Map<MeasurementCondition, String> known = new EnumMap<>(MeasurementCondition.class);
		known.put(MeasurementCondition.PROVIDER, "claude");
		known.put(MeasurementCondition.EVALUATOR, "evaluator-2");
		known.put(MeasurementCondition.SESSION_ENVIRONMENT_VERSION, "environment-2");

		Applicability applicability = record.applicability(Map.of(Path.of("CLAUDE.md"), hash("prompt v3")),
			new MeasurementIdentity(known), Contract.DEFAULT_MINIMUM_PASS_RATE);

		requireThat(applicability.status(), "status").isEqualTo(Applicability.Status.HISTORICAL);
		requireThat(applicability.promptContentChanged(), "promptContentChanged").isTrue();
		requireThat(applicability.changed(), "changed").containsExactly(List.of(MeasurementCondition.EVALUATOR,
			MeasurementCondition.SESSION_ENVIRONMENT_VERSION));
		requireThat(applicability.unchecked(), "unchecked").containsExactly(List.of(MeasurementCondition.MODEL));
		requireThat(applicability.parameters(), "parameters").isEmpty();
	}

	/**
	 * A prompt certification record compared with unchanged prompt files and conditions stays current, even though the
	 * trial model that only a session observes is unchecked.
	 */
	@Test
	public void uncheckedConditionKeepsRecordCurrent()
	{
		// Requirement: R-M6
		PromptCertificationRecord record = record();
		Map<MeasurementCondition, String> known = new EnumMap<>(MeasurementCondition.class);
		known.put(MeasurementCondition.PROVIDER, "claude");
		known.put(MeasurementCondition.EVALUATOR, "evaluator-1");
		known.put(MeasurementCondition.SESSION_ENVIRONMENT_VERSION, "environment-1");

		Applicability applicability = record.applicability(Map.of(Path.of("CLAUDE.md"), hash("prompt v2")),
			new MeasurementIdentity(known), Contract.DEFAULT_MINIMUM_PASS_RATE);

		requireThat(applicability.status(), "status").isEqualTo(Applicability.Status.CURRENT);
		requireThat(applicability.promptContentChanged(), "promptContentChanged").isFalse();
		requireThat(applicability.changed(), "changed").isEmpty();
		requireThat(applicability.unchecked(), "unchecked").containsExactly(List.of(MeasurementCondition.MODEL));
	}

	/**
	 * A prompt certification record of another harness is compared with the prompt files alone: the harness's own
	 * conditions are unchecked rather than changed, so the record stays current until a prompt file changes, and the
	 * history that keeps one latest record per harness can tell each harness whether its own record applies.
	 */
	@Test
	public void otherHarnessRecordChecksOnlyPromptFiles()
	{
		// Requirement: R-M6
		PromptCertificationRecord record = record("codex");
		Map<MeasurementCondition, String> known = new EnumMap<>(MeasurementCondition.class);
		known.put(MeasurementCondition.PROVIDER, "claude");
		known.put(MeasurementCondition.EVALUATOR, "evaluator-2");
		known.put(MeasurementCondition.SESSION_ENVIRONMENT_VERSION, "environment-2");
		MeasurementIdentity identity = new MeasurementIdentity(known);

		Applicability unchanged = record.applicability(Map.of(Path.of("CLAUDE.md"), hash("prompt v2")), identity,
			Contract.DEFAULT_MINIMUM_PASS_RATE);
		Applicability edited = record.applicability(Map.of(Path.of("CLAUDE.md"), hash("prompt v3")), identity,
			Contract.DEFAULT_MINIMUM_PASS_RATE);

		requireThat(unchanged.status(), "unchangedStatus").isEqualTo(Applicability.Status.CURRENT);
		requireThat(unchanged.changed(), "unchangedChanged").isEmpty();
		requireThat(unchanged.unchecked(), "unchecked").contains(MeasurementCondition.EVALUATOR).
			contains(MeasurementCondition.PROVIDER).contains(MeasurementCondition.SESSION_ENVIRONMENT_VERSION);
		requireThat(edited.status(), "editedStatus").isEqualTo(Applicability.Status.HISTORICAL);
		requireThat(edited.promptContentChanged(), "promptContentChanged").isTrue();
		requireThat(edited.changed(), "editedChanged").isEmpty();
	}

	/**
	 * Returns the record of a first prompt certification of {@code CLAUDE.md} by Claude Code under the current
	 * parameters, measured with the trial model {@code model-a}, evaluator version {@code evaluator-1} and session
	 * environment version {@code environment-1}.
	 *
	 * @return the record
	 */
	private static PromptCertificationRecord record()
	{
		return record("claude");
	}

	/**
	 * Returns the record of a first prompt certification of {@code CLAUDE.md} under the current parameters, measured with
	 * the trial model {@code model-a}, evaluator version {@code evaluator-1} and session environment version
	 * {@code environment-1}.
	 *
	 * @param harness the model provider that the record names
	 * @return the record
	 */
	private static PromptCertificationRecord record(String harness)
	{
		Map<MeasurementCondition, String> recorded = new EnumMap<>(MeasurementCondition.class);
		recorded.put(MeasurementCondition.PROVIDER, harness);
		recorded.put(MeasurementCondition.EVALUATOR, "evaluator-1");
		recorded.put(MeasurementCondition.SESSION_ENVIRONMENT_VERSION, "environment-1");
		recorded.put(MeasurementCondition.MODEL, "model-a");
		return new PromptCertificationRecord(Path.of("CLAUDE.md"), 1, PromptCertificationScope.LATEST_VERSIONS,
			PromptCertificationParameters.current(1, Contract.DEFAULT_MINIMUM_PASS_RATE),
			List.of(new PromptCertificationRecord.CellResult("formatting", "formatting",
			100, 0, Map.of(), Map.of())), Map.of(Path.of("CLAUDE.md"), hash("prompt v2")),
			new MeasurementIdentity(recorded));
	}

	/**
	 * Returns the hash of a text.
	 *
	 * @param text the text
	 * @return the hash of its UTF-8 bytes
	 */
	private static Sha256 hash(String text)
	{
		return Sha256.of(text.getBytes(UTF_8));
	}

	/**
	 * Checks the applicability of an unchanged prompt certification of the first attempt under the current parameters.
	 *
	 * @param current the current parameters
	 * @param staysCurrent {@code true} if the prompt certification must stay current
	 * @param parameter the parameter that must be named if it does not
	 */
	private static void assertParameterApplicability(PromptCertificationParameters current, boolean staysCurrent,
		PromptCertificationParameter parameter)
	{
		PromptCertificationAttempt attempt = certifiedAttempt();
		Applicability applicability = Applicability.of(attempt, attempt.candidate().snapshot(), attempt.identity(),
			current);
		requireThat(applicability.changed(), "changed").isEmpty();
		requireThat(applicability.promptContentChanged(), "promptContentChanged").isFalse();
		if (staysCurrent)
		{
			requireThat(applicability.status(), "status").isEqualTo(Applicability.Status.CURRENT);
			requireThat(applicability.parameters(), "parameters").isEmpty();
		}
		else
		{
			requireThat(applicability.status(), "status").isEqualTo(Applicability.Status.HISTORICAL);
			requireThat(applicability.parameters(), "parameters").containsExactly(List.of(parameter));
		}
	}

	/**
	 * Returns a certified first attempt with no reference trials or formal failures.
	 *
	 * @return the attempt
	 */
	private static PromptCertificationAttempt certifiedAttempt()
	{
		MeasurementIdentity identity = Builder.confirmedIdentity("model-a");
		PromptCertificationProcedure procedure = new PromptCertificationProcedure(ErrorBudget.improvementLevel(1, 1), 1,
			identity, List.of("formatting"), Boundaries.standard(1), PromptCertificationProcedure.BETS,
			PromptCertificationProcedure.ALLOCATION_POLICY);
		return new PromptCertificationAttempt(1, 1, new Candidate(1, Builder.snapshot("candidate")), identity, procedure,
			Builder.CONTROL, Map.of("formatting", new CellCounts(100, 0, List.of(0, 0))), Map.of(), Map.of(), List.of(),
			new DrawStream.State(DrawStream.Kind.FORMAL, 1, 0, true), Outcome.PROMPT_CERTIFIED, List.of());
	}
}
