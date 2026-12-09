package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.SelectionEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.PilotDisagreement;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionFile;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Tests the file that keeps what evaluator selection decided.
 */
public final class SelectionFileTest
{
	/**
	 * Creates the test.
	 */
	public SelectionFileTest()
	{
	}

	/**
	 * Verifies that a stored selection reads back with everything that the proposal shows, and that a campaign that
	 * stored none reads none.
	 *
	 * @throws IOException if the file cannot be written or read
	 */
	@Test
	public void roundTripsEverySelectionDetail() throws IOException
	{
		// Requirement: R-L28
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "selection"));
			SelectionFile file = new SelectionFile(directory, JsonMapper.builder().build(), Yielding.fileReplacer());
			requireThat(file.read(), "empty").isEmpty();
			Contract contract = SelectionFixtures.contractWithSecondAssertion("The summary states its tone.");
			List<RecordedSelection> stored = List.of(
				SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 4),
				SelectionFixtures.fellBack(contract, "states_the_tone", "refinement_exhausted", Harness.CLAUDE));

			file.write(stored);

			requireThat(new SelectionFile(directory, JsonMapper.builder().build(), Yielding.fileReplacer()).read(),
				"read").isEqualTo(stored);
		}
	}

	/**
	 * Verifies that the evaluator setting that a selection yields holds the number of rewrites and attempts, N, whether
	 * the weaker cross-check ran and each voided trial with its replacement, and that the setting of the xhigh-tier
	 * evaluator holds none of it.
	 */
	@Test
	public void settingCarriesWhatValidationDecided()
	{
		// Requirement: R-L28
		Contract contract = SelectionFixtures.contractWithSecondAssertion("The summary states its tone.");

		AssertionEvaluatorSetting certified = SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 4).
			setting();

		requireThat(certified.evidence(), "evidence").isEqualTo(new SelectionEvidence(1, 2, 59, true,
			List.of(new SelectionEvidence.ReplacedTrial("c1-t112", "c1-t10001"))));
		requireThat(SelectionFixtures.fellBack(contract, "states_the_tone", "refinement_exhausted", Harness.CLAUDE).
			setting().evidence(), "xhighEvidence").isNull();
	}

	/**
	 * Verifies that the pilot trials on which the two cheapest verdicts differed replace the ones that a selection
	 * held, and that nothing else of the selection changes.
	 */
	@Test
	public void pilotDisagreementsReplaceTheEarlierOnes()
	{
		// Requirement: R-L28
		Contract contract = SelectionFixtures.contractWithSecondAssertion("The summary states its tone.");
		RecordedSelection certified = SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 4);
		List<PilotDisagreement> later = List.of(new PilotDisagreement("p7", Verdict.FAIL, Verdict.PASS));

		RecordedSelection updated = certified.withPilotDisagreements(later);

		requireThat(updated.pilotDisagreements(), "disagreements").isEqualTo(later);
		requireThat(updated.withPilotDisagreements(certified.pilotDisagreements()), "restored").
			isEqualTo(certified);
		requireThat(certified.withPilotDisagreements(List.of()).pilotDisagreements(), "none").isEmpty();
	}
}
