package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.PilotCheck;
import com.holdmyspot.cat.common.optimizer.execution.PilotChecks;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionPlan;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionPlan.Pending;
import org.testng.annotations.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Tests which recorded evaluator selections a proposal keeps and which assertions have none that is valid.
 */
public final class SelectionPlanTest
{
	private static final String SECOND_ID = "states_the_tone";
	private static final SelectionPlan.CurrentTiers UNCHANGED = (harness, agent) ->
	{
		if (agent.equals(SelectionFixtures.MEDIUM.agent()))
			return Optional.of(SelectionFixtures.MEDIUM);
		return Optional.of(SelectionFixtures.XHIGH);
	};

	/**
	 * Creates the test.
	 */
	public SelectionPlanTest()
	{
	}

	/**
	 * Verifies that a selection stays valid while the assertion and the certified agent are unchanged, and that the
	 * assertions that have no selection are pending.
	 *
	 * @throws IOException if a tier cannot be resolved
	 */
	@Test
	public void validSelectionIsKept() throws IOException
	{
		// Requirement: R-L28
		Contract contract = SelectionFixtures.contractWithSecondAssertion("The summary states its tone.");
		RecordedSelection first = SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 0);

		SelectionPlan plan = SelectionPlan.of(contract, Set.of(Harness.CLAUDE), List.of(first), UNCHANGED);

		requireThat(plan.valid(), "valid").isEqualTo(List.of(first));
		requireThat(plan.stale(), "stale").isEmpty();
		requireThat(plan.pending().stream().map(Pending::assertionId).filter(id -> id.equals(SECOND_ID)).
			toList(), "pendingSecond").isEqualTo(List.of(SECOND_ID));
		requireThat(plan.pending().stream().map(Pending::assertionId).toList(), "pending").
			doesNotContain(SelectionFixtures.ASSERTION_ID);
	}

	/**
	 * Verifies that the pilot checks the assertions that a certified evaluator that runs below the xhigh tier decides,
	 * with the tier and the tuned text, and checks no assertion that the xhigh tier decides or that has no valid
	 * selection.
	 *
	 * @throws IOException if a tier cannot be resolved
	 */
	@Test
	public void pilotChecksTheCertifiedEvaluators() throws IOException
	{
		// Requirement: R-L28
		Contract contract = SelectionFixtures.contractWithSecondAssertion("The summary states its tone.");
		RecordedSelection certified = SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 0);
		RecordedSelection fallback = SelectionFixtures.fellBack(contract, SECOND_ID, "no tier passed",
			Harness.CLAUDE);

		SelectionPlan plan = SelectionPlan.of(contract, Set.of(Harness.CLAUDE), List.of(certified, fallback),
			UNCHANGED);

		PilotChecks checks = plan.pilotChecks();
		Map<String, PilotCheck> forTest = checks.forTest(Harness.CLAUDE, SelectionFixtures.TEST_ID);
		requireThat(forTest.keySet(), "assertions").isEqualTo(Set.of(SelectionFixtures.ASSERTION_ID));
		PilotCheck check = forTest.get(SelectionFixtures.ASSERTION_ID);
		requireThat(check.resolution(), "resolution").isEqualTo(certified.resolution());
		requireThat(check.text(), "text").isEqualTo(certified.tunedText());
		requireThat(SelectionPlan.NONE.pilotChecks().forTest(Harness.CLAUDE, SelectionFixtures.TEST_ID), "none").
			isEmpty();
	}

	/**
	 * Verifies that a revision that changes only one assertion leaves the other's selection valid and makes the
	 * changed assertion pending, with no change to the unchanged assertion's record.
	 *
	 * @throws IOException if a tier cannot be resolved
	 */
	@Test
	public void changingOneAssertionLeavesTheOtherValid() throws IOException
	{
		// Requirement: R-L28
		Contract before = SelectionFixtures.contractWithSecondAssertion("The summary states its tone.");
		RecordedSelection first = SelectionFixtures.certified(before, SelectionFixtures.ASSERTION_ID, 0);
		RecordedSelection second = SelectionFixtures.certified(before, SECOND_ID, 1);
		Contract after = SelectionFixtures.contractWithSecondAssertion("The summary states its tone in one word.");

		SelectionPlan plan = SelectionPlan.of(after, Set.of(Harness.CLAUDE), List.of(first, second), UNCHANGED);

		requireThat(plan.valid(), "valid").isEqualTo(List.of(first));
		requireThat(plan.stale(), "stale").isEqualTo(List.of(second));
		List<Pending> pending = plan.pending().stream().
			filter(candidate -> candidate.testId().equals(SelectionFixtures.TEST_ID)).toList();
		requireThat(pending.stream().map(Pending::assertionId).toList(), "pending").isEqualTo(List.of(SECOND_ID));
		requireThat(pending.getFirst().reason(), "reason").contains("changed");
	}

	/**
	 * Verifies that an assertion with the same identity in a changed test keeps its selection.
	 *
	 * @throws IOException if a tier cannot be resolved
	 */
	@Test
	public void sameIdentityKeepsItsSelection() throws IOException
	{
		// Requirement: R-L28
		Contract before = ContractFixtures.contract();
		RecordedSelection first = SelectionFixtures.certified(before, SelectionFixtures.ASSERTION_ID, 0);
		Contract after = SelectionFixtures.contractWithSecondAssertion("The summary states its tone.");

		SelectionPlan plan = SelectionPlan.of(after, Set.of(Harness.CLAUDE), List.of(first), UNCHANGED);

		requireThat(plan.valid(), "valid").isEqualTo(List.of(first));
		requireThat(plan.stale(), "stale").isEmpty();
		requireThat(SelectionFixtures.identity(after, SelectionFixtures.ASSERTION_ID), "identity").
			isEqualTo(first.identity());
	}

	/**
	 * Verifies that the identity follows the assertion's wording.
	 */
	@Test
	public void identityFollowsTheWording()
	{
		// Requirement: R-L28
		Contract original = ContractFixtures.contract();
		Contract reworded = SelectionFixtures.withFirstAssertionText(original, "The summary is in the tone asked for.");

		String before = SelectionFixtures.identity(original, SelectionFixtures.ASSERTION_ID);
		String after = SelectionFixtures.identity(reworded, SelectionFixtures.ASSERTION_ID);

		requireThat(after, "after").isNotEqualTo(before);
		requireThat(SelectionFixtures.identity(ContractFixtures.contract(), SelectionFixtures.ASSERTION_ID),
			"again").isEqualTo(before);
	}

	/**
	 * Verifies that the identity follows what the tuning identity covers besides the wording: the test cases' values and
	 * boundary classes, and a workspace file only when the assertion's evidence scope reads it.
	 */
	@Test
	public void identityFollowsWhatTheTuningReads()
	{
		// Requirement: R-L28
		Contract actions = ContractFixtures.withEvidenceScope(ContractFixtures.contract(), EvidenceScope.ACTIONS);
		Contract response = ContractFixtures.withEvidenceScope(ContractFixtures.contract(), EvidenceScope.RESPONSE);
		List<WorkspaceFile> files = List.of(new WorkspaceFile("data/input.txt", "first content"));
		List<WorkspaceFile> changed = List.of(new WorkspaceFile("data/input.txt", "second content"));

		requireThat(SelectionFixtures.identity(SelectionFixtures.withChangedTestCases(actions),
			SelectionFixtures.ASSERTION_ID), "testCases").
			isNotEqualTo(SelectionFixtures.identity(actions, SelectionFixtures.ASSERTION_ID));
		requireThat(SelectionFixtures.identity(
			ContractFixtures.withWorkspaceFiles(actions, SelectionFixtures.TEST_ID, changed),
			SelectionFixtures.ASSERTION_ID), "actionsWorkspace").
			isNotEqualTo(SelectionFixtures.identity(
				ContractFixtures.withWorkspaceFiles(actions, SelectionFixtures.TEST_ID, files),
				SelectionFixtures.ASSERTION_ID));
		requireThat(SelectionFixtures.identity(
			ContractFixtures.withWorkspaceFiles(response, SelectionFixtures.TEST_ID, changed),
			SelectionFixtures.ASSERTION_ID), "responseWorkspace").
			isEqualTo(SelectionFixtures.identity(
				ContractFixtures.withWorkspaceFiles(response, SelectionFixtures.TEST_ID, files),
				SelectionFixtures.ASSERTION_ID));
	}

	/**
	 * Verifies that the identity follows the assertion's tool and evaluator reason, and that a change to another
	 * assertion's tool or reason leaves the identity as it was.
	 */
	@Test
	public void identityFollowsTheToolAndTheReason()
	{
		// Requirement: R-L25
		Contract original = SelectionFixtures.contractWithSecondAssertion("The summary states its tone.");
		Contract withTool = SelectionFixtures.withToolAndReason(original, SelectionFixtures.ASSERTION_ID,
			"forbidden-text tone", "A pattern cannot tell.");
		Contract otherTool = SelectionFixtures.withToolAndReason(original, SelectionFixtures.ASSERTION_ID,
			"forbidden-text mood", "A pattern cannot tell.");
		Contract otherReason = SelectionFixtures.withToolAndReason(original, SelectionFixtures.ASSERTION_ID,
			"forbidden-text tone", "A pattern misses synonyms.");

		String plain = SelectionFixtures.identity(original, SelectionFixtures.ASSERTION_ID);
		String tooled = SelectionFixtures.identity(withTool, SelectionFixtures.ASSERTION_ID);

		requireThat(tooled, "withTool").isNotEqualTo(plain);
		requireThat(SelectionFixtures.identity(otherTool, SelectionFixtures.ASSERTION_ID), "otherTool").
			isNotEqualTo(tooled);
		requireThat(SelectionFixtures.identity(otherReason, SelectionFixtures.ASSERTION_ID), "otherReason").
			isNotEqualTo(tooled);
		requireThat(SelectionFixtures.identity(withTool, SECOND_ID), "second").
			isEqualTo(SelectionFixtures.identity(original, SECOND_ID));
	}

	/**
	 * Verifies that a change to what a tool failure means, with the tool and the evaluator reason unchanged, makes no
	 * recorded selection stale: the assertion that its tool decides on a failure is no longer evaluated, so it has no
	 * evaluator setting to keep, and the assertion that stays evaluated keeps its own.
	 *
	 * @throws IOException if a tier cannot be resolved
	 */
	@Test
	public void toolFailureMeaningDoesNotStaleASelection() throws IOException
	{
		// Requirement: R-L25
		Contract before = SelectionFixtures.withToolFailure(
			SelectionFixtures.contractWithSecondAssertion("The summary states its tone."),
			SelectionFixtures.ASSERTION_ID, "forbidden-text tone", OnToolFailure.EVALUATOR);
		RecordedSelection first = SelectionFixtures.certified(before, SelectionFixtures.ASSERTION_ID, 0);
		RecordedSelection second = SelectionFixtures.certified(before, SECOND_ID, 1);
		Contract after = SelectionFixtures.withToolFailure(before, SelectionFixtures.ASSERTION_ID,
			"forbidden-text tone", OnToolFailure.FAIL);

		SelectionPlan plan = SelectionPlan.of(after, Set.of(Harness.CLAUDE), List.of(first, second), UNCHANGED);

		requireThat(plan.valid(), "valid").isEqualTo(List.of(second));
		requireThat(plan.stale(), "stale").isEmpty();
		requireThat(plan.pending().stream().map(Pending::assertionId).toList(), "pending").
			doesNotContain(SelectionFixtures.ASSERTION_ID);
	}

	/**
	 * Verifies that a selection stays valid when only another assertion of its test changes its tool and evaluator
	 * reason, and that the changed assertion's own selection becomes stale.
	 *
	 * @throws IOException if a tier cannot be resolved
	 */
	@Test
	public void selectionSurvivesAnotherToolChange() throws IOException
	{
		// Requirement: R-L25
		Contract before = SelectionFixtures.contractWithSecondAssertion("The summary states its tone.");
		RecordedSelection first = SelectionFixtures.certified(before, SelectionFixtures.ASSERTION_ID, 0);
		RecordedSelection second = SelectionFixtures.certified(before, SECOND_ID, 1);
		Contract after = SelectionFixtures.withToolAndReason(before, SECOND_ID, "forbidden-text tone",
			"A pattern cannot tell.");

		SelectionPlan plan = SelectionPlan.of(after, Set.of(Harness.CLAUDE), List.of(first, second), UNCHANGED);

		requireThat(plan.valid(), "valid").isEqualTo(List.of(first));
		requireThat(plan.stale(), "stale").isEqualTo(List.of(second));
	}

	/**
	 * Verifies that an evaluator setting whose agent now resolves to another model is stale, is not valid, and leaves the
	 * assertion pending, and that so is one whose agent is gone.
	 *
	 * @throws IOException if a tier cannot be resolved
	 */
	@Test
	public void staleEvaluatorSettingIsNotReused() throws IOException
	{
		// Requirement: R-L32
		Contract contract = ContractFixtures.contract();
		RecordedSelection first = SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 0);
		SelectionPlan.CurrentTiers swapped = (harness, agent) -> Optional.of(
			new AssertionEvaluatorTierResolution(agent, "another-model", "medium"));
		SelectionPlan.CurrentTiers gone = (harness, agent) -> Optional.empty();

		for (SelectionPlan.CurrentTiers tiers : List.of(swapped, gone))
		{
			SelectionPlan plan = SelectionPlan.of(contract, Set.of(Harness.CLAUDE), List.of(first), tiers);

			requireThat(plan.valid(), "valid").isEmpty();
			requireThat(plan.stale(), "stale").isEqualTo(List.of(first));
			requireThat(plan.pending().stream().map(Pending::assertionId).toList(), "pending").
				contains(SelectionFixtures.ASSERTION_ID);
		}
	}

	/**
	 * Verifies that a recorded selection of a harness that does not evaluate the campaign is not used.
	 *
	 * @throws IOException if a tier cannot be resolved
	 */
	@Test
	public void selectionOfAnotherHarnessIsNotUsed() throws IOException
	{
		// Requirement: R-L28
		Contract contract = ContractFixtures.contract();
		RecordedSelection first = SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 0);

		SelectionPlan plan = SelectionPlan.of(contract, Set.of(Harness.CODEX), List.of(first), UNCHANGED);

		requireThat(plan.valid(), "valid").isEmpty();
		requireThat(plan.pending().stream().map(Pending::harness).distinct().toList(), "pendingHarnesses").
			isEqualTo(List.of(Harness.CODEX));
	}
}
