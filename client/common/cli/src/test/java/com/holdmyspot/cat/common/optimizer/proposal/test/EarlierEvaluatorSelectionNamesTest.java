package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.EarlierEvaluatorReasons;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.SelectionEvidence;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionFile;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that the stored contract and the evaluator selection file write the names of an evaluator trial, of a
 * faulty evaluator-trial, of the wording sensitivity check and of the reasons for an xhigh-tier setting, and that
 * the names that earlier versions stored still load.
 */
public final class EarlierEvaluatorSelectionNamesTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final AssertionEvaluatorTierResolution XHIGH =
		new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh", "fable", "high");

	/**
	 * Creates the test.
	 */
	public EarlierEvaluatorSelectionNamesTest()
	{
	}

	/**
	 * Returns each reason for an xhigh-tier setting that earlier versions stored under another name.
	 *
	 * @return the earlier reason and the reason that CAT now writes
	 */
	@DataProvider(name = "renamedReasons")
	public static Object[][] renamedReasons()
	{
		return new Object[][]
			{
				{"refinement_exhausted", "no_cheaper_tier_passed"},
				{"validation_failed", "assertion_certification_failed"},
				{"void_trial_cap", "too_many_faulty_trials"},
				{"altered_check_failed", "trials_ignore_wording"}
			};
	}

	/**
	 * Verifies that the reason of an evaluator setting that an earlier version stored in a contract reads as the
	 * reason that CAT now writes, and that writing the contract again stores only the current reason.
	 *
	 * @param earlier the reason that earlier versions stored
	 * @param current the reason that CAT now writes
	 * @throws InvalidProposalException if the stored contract is rejected
	 */
	@Test(dataProvider = "renamedReasons")
	public void readsEarlierContractReason(String earlier, String current) throws InvalidProposalException
	{
		// Requirement: R-L25
		ProposalSchema schema = new ProposalSchema(JSON);
		List<AssertionEvaluatorSetting> settings = List.of(
			new AssertionEvaluatorSetting(Harness.CLAUDE, "safety", "asks_before_deleting", XHIGH, current));
		Contract original = ContractFixtures.withEvaluatorSettings(ContractFixtures.contract(), settings);
		String stored = schema.toJson(original);
		requireThat(stored, "stored").contains("\"" + current + "\"").doesNotContain("\"" + earlier + "\"");

		Contract loaded = schema.parse(stored.replace("\"" + current + "\"", "\"" + earlier + "\""));

		requireThat(loaded.evaluatorSettings(), "evaluatorSettings").isEqualTo(settings);
		requireThat(schema.toJson(loaded), "rewritten").isEqualTo(stored);
	}

	/**
	 * Verifies that a contract writes the identifier of a faulty evaluator-trial as {@code faulty_id}, and that a
	 * contract that an earlier version stored under {@code voided_id} reads and is written under the current name.
	 *
	 * @throws InvalidProposalException if the stored contract is rejected
	 */
	@Test
	public void readsEarlierFaultyTrialIdentifier() throws InvalidProposalException
	{
		// Requirement: R-L25
		ProposalSchema schema = new ProposalSchema(JSON);
		SelectionEvidence evidence = new SelectionEvidence(2, 2, 59, true,
			List.of(new SelectionEvidence.ReplacedTrial("c1-t112", "c1-t10001")));
		List<AssertionEvaluatorSetting> settings = List.of(new AssertionEvaluatorSetting(Harness.CLAUDE, "plain_list",
			"keeps_requested_tone", new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium"),
			null, "The reply is friendly.", evidence));
		Contract original = ContractFixtures.withEvaluatorSettings(ContractFixtures.contract(), settings);
		String stored = schema.toJson(original);
		requireThat(stored, "stored").contains("\"faulty_id\"").doesNotContain("\"voided_id\"");

		Contract loaded = schema.parse(stored.replace("\"faulty_id\"", "\"voided_id\""));

		requireThat(loaded.evaluatorSettings(), "evaluatorSettings").isEqualTo(settings);
		requireThat(schema.toJson(loaded), "rewritten").isEqualTo(stored);
	}

	/**
	 * Verifies that the evaluator selection file writes the reason of each selection under its current name, and the
	 * names of the wording sensitivity check and of a faulty trial, and that a file that an earlier version wrote
	 * reads equal and is written again under the current names.
	 *
	 * @param earlier the reason that earlier versions stored
	 * @param current the reason that CAT now writes
	 * @throws IOException if the file cannot be written or read
	 */
	@Test(dataProvider = "renamedReasons")
	public void readsEarlierSelectionFile(String earlier, String current) throws IOException
	{
		// Requirement: R-L28
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "selection"));
			SelectionFile file = new SelectionFile(directory, JSON, Yielding.fileReplacer());
			Contract contract = SelectionFixtures.contractWithSecondAssertion("The summary states its tone.");
			List<RecordedSelection> stored = List.of(
				SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 4),
				SelectionFixtures.fellBack(contract, "states_the_tone", current, Harness.CLAUDE));
			file.write(stored);
			Path path = FileCampaignStore.heldOutDirectory(directory).resolve(SelectionFile.NAME);
			String currentText = Files.readString(path, UTF_8);
			requireThat(currentText, "current").contains("\"wording_sensitivity_check\"").
				contains("\"faulty\"").contains("\"" + current + "\"").doesNotContain("\"altered_check\"").
				doesNotContain("\"voided\"").doesNotContain("\"VOID\"").doesNotContain("\"" + earlier + "\"");
			String earlierText = earlierNames(currentText, current, earlier);
			requireThat(currentText, "current").contains("\"FAULTY\"");
			requireThat(earlierText, "earlier").contains("\"VOID\"").doesNotContain("\"FAULTY\"");

			Files.writeString(directory.resolve(SelectionFile.NAME), earlierText, UTF_8);

			requireThat(file.read(), "read").isEqualTo(stored);
			file.write(file.read());
			requireThat(Files.readString(path, UTF_8), "rewritten").isEqualTo(currentText);
		}
	}

	/**
	 * Verifies that an attempt that ended at the cap on faulty trials stores the current reason in the selection file
	 * and reads back from the reason that earlier versions stored.
	 *
	 * @throws IOException if the file cannot be written or read
	 */
	@Test
	public void readsEarlierReasonOfACappedAttempt() throws IOException
	{
		// Requirement: R-L28
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "selection"));
			SelectionFile file = new SelectionFile(directory, JSON, Yielding.fileReplacer());
			Contract contract = SelectionFixtures.contractWithSecondAssertion("The summary states its tone.");
			List<RecordedSelection> stored = List.of(SelectionFixtures.capped(contract, SelectionFixtures.ASSERTION_ID));
			file.write(stored);
			Path path = FileCampaignStore.heldOutDirectory(directory).resolve(SelectionFile.NAME);
			String currentText = Files.readString(path, UTF_8);
			requireThat(currentText, "current").contains("\"too_many_faulty_trials\"").
				doesNotContain("\"void_trial_cap\"");

			Files.writeString(directory.resolve(SelectionFile.NAME),
				earlierNames(currentText, "too_many_faulty_trials", "void_trial_cap"), UTF_8);

			requireThat(file.read(), "read").isEqualTo(stored);
			file.write(file.read());
			requireThat(Files.readString(path, UTF_8), "rewritten").isEqualTo(currentText);
		}
	}

	/**
	 * Verifies that each reason that the contract and the selection file convert to is the reason that evaluator
	 * selection records.
	 */
	@Test
	public void convertsToTheReasonsThatSelectionRecords()
	{
		// Requirement: R-L28
		requireThat(EarlierEvaluatorReasons.current("refinement_exhausted"), "noCheaperTierPassed").
			isEqualTo(EvaluatorSelection.NO_CHEAPER_TIER_PASSED);
		requireThat(EarlierEvaluatorReasons.current("validation_failed"), "assertionCertificationFailed").
			isEqualTo(EvaluatorSelection.ASSERTION_CERTIFICATION_FAILED);
		requireThat(EarlierEvaluatorReasons.current("void_trial_cap"), "tooManyFaultyTrials").
			isEqualTo(EvaluatorSelection.TOO_MANY_FAULTY_TRIALS);
		requireThat(EarlierEvaluatorReasons.current("altered_check_failed"), "trialsIgnoreWording").
			isEqualTo(EvaluatorSelection.TRIALS_IGNORE_WORDING);
		requireThat(EarlierEvaluatorReasons.current("evaluator_changed"), "unchanged").
			isEqualTo("evaluator_changed");
	}

	/**
	 * Returns a selection file as an earlier version wrote it.
	 *
	 * @param text    the file that CAT writes
	 * @param current the reason that CAT now writes
	 * @param earlier the reason that earlier versions stored
	 * @return the file with the names that earlier versions stored
	 */
	private static String earlierNames(String text, String current, String earlier)
	{
		return text.replace("\"wording_sensitivity_check\"", "\"altered_check\"").
			replaceAll("\"faulty\"(\\s*:)", "\"voided\"$1").
			replaceAll("(\"kind\"\\s*:\\s*)\"FAULTY\"", "$1\"VOID\"").
			replace("\"" + current + "\"", "\"" + earlier + "\"");
	}
}
