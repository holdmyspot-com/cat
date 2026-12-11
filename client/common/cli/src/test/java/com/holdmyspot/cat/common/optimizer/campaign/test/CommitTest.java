package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Admission;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationProcedure;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClass;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.PromotionReplay;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.CommitGate;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClassification;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.contract.test.TierFixtures;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.statistics.CapCalibration;
import com.holdmyspot.cat.common.optimizer.statistics.Comparison;
import com.holdmyspot.cat.common.optimizer.statistics.ComparisonBoundaries;
import com.holdmyspot.cat.common.optimizer.statistics.ErrorBudget;
import com.holdmyspot.cat.common.optimizer.statistics.SignificanceLevel;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.testng.annotations.Test;

/**
 * Tests the commit that freezes a prompt certification attempt.
 */
public final class CommitTest
{
	/**
	 * Creates the test.
	 */
	public CommitTest()
	{
	}

	/**
	 * Returns a builder for a campaign that meets the commit gate, with working candidate 1 and a baseline of 50 passes
	 * in {@code formatting} and in {@code plain_list}, and 48 passes and 2 failures in {@code safety}.
	 *
	 * @return the builder
	 */
	private static Builder ready()
	{
		return new Builder().confirmed().working(1).readyDevelopment().baseline("formatting", 50, 0).
			baseline("plain_list", 50, 0).baseline("safety", 48, 2);
	}

	/**
	 * Returns a shared candidate with passing development and baseline evidence for both harnesses.
	 *
	 * @return the campaign builder
	 */
	static Builder readyShared()
	{
		Contract local = ContractFixtures.contract();
		TrialProfiles profiles = TrialProfiles.forHarnesses(Map.of(Harness.CLAUDE, local.profiles(),
			Harness.CODEX, local.profiles()));
		Contract contract = new Contract(local.requirements(), local.tests(), profiles, local.evaluator(),
			local.limitations(), local.minimumPassRate(), local.salt());
		Header owner = new Builder().build().header();
		Header shared = new Header(owner.id(), owner.root(), owner.target(), owner.harness(), owner.lifecycle(),
			owner.goal(), owner.extraPermissions(), profiles.byHarness().keySet());
		return new Builder().header(shared).confirmed(contract, 1).working(1).readyDevelopment().readyBaseline();
	}

	/**
	 * Returns the calibration of a prompt certification index.
	 *
	 * @param index the prompt certification index
	 * @return a calibration with the index's level and a cap of 262
	 */
	private static CapCalibration calibration(int index)
	{
		return new CapCalibration(ErrorBudget.promptCertificationLevel(index), Contract.DEFAULT_MINIMUM_PASS_RATE, 262);
	}

	/**
	 * Verifies that a commit cannot freeze informative incumbent bounds when only one observation records a measurement
	 * condition.
	 */
	@Test
	public void missingConditionsDisableBounds()
	{
		// Requirement: R-M4, R-F1
		Campaign campaign = ready().identity(MeasurementIdentity.EMPTY).
			baselineIdentity(Builder.confirmedIdentity("model-a")).build();
		campaign = Transitions.apply(campaign, new CampaignEvent.Commit(calibration(1), 1, Builder.CONTROL));
		PromptCertificationProcedure procedure = campaign.attempt(1).procedure();
		Comparison unavailable = new Comparison(BigDecimal.ONE, BigDecimal.ZERO, procedure.improvementLevel(),
			Contract.DEFAULT_MINIMUM_PASS_RATE);

		for (ComparisonBoundaries boundary : procedure.boundaries().comparisons())
			requireThat(boundary.comparison(), "comparison").isEqualTo(unavailable);
	}

	/**
	 * Verifies that a commit cannot freeze informative incumbent bounds under a differing model.
	 */
	@Test
	public void differingConditionsDisableBounds()
	{
		// Requirement: R-M4, R-F1
		MeasurementIdentity baselineIdentity = Builder.confirmedIdentity("model-b");
		Campaign campaign = ready().baselineIdentity(baselineIdentity).build();
		campaign = Transitions.apply(campaign, new CampaignEvent.Commit(calibration(1), 1, Builder.CONTROL));
		PromptCertificationProcedure procedure = campaign.attempt(1).procedure();
		Comparison unavailable = new Comparison(BigDecimal.ONE, BigDecimal.ZERO, procedure.improvementLevel(),
			Contract.DEFAULT_MINIMUM_PASS_RATE);

		for (ComparisonBoundaries boundary : procedure.boundaries().comparisons())
			requireThat(boundary.comparison(), "comparison").isEqualTo(unavailable);
		requireThat(procedure.baselineIdentity(), "baselineIdentity").isEqualTo(baselineIdentity);
	}

	/**
	 * Verifies that a commit freezes the candidate, the levels, the incumbent bounds, the bets, the cap and the
	 * allocation policy, and opens the formal stream at its start with no development outcomes in formal counts.
	 */
	@Test
	public void commitFreezesProcedure()
	{
		// Requirement: R-F1, R-M4
		Campaign before = ready().build();
		requireThat(before.development().counts(), "developmentBeforeCommit").isNotEmpty();
		Campaign campaign = Transitions.apply(before, new CampaignEvent.Commit(calibration(1), 41, Builder.CONTROL));
		PromptCertificationAttempt attempt = campaign.attempt(1);

		requireThat(attempt.counts(), "formalCounts").isEmpty();
		requireThat(campaign.development().counts(), "developmentAfterCommit").
			isEqualTo(before.development().counts());
		requireThat(attempt.isRunning(), "isRunning").isTrue();
		requireThat(attempt.lineage(), "lineage").isEqualTo(1);
		requireThat(attempt.candidate(), "candidate").isEqualTo(before.development().working());
		PromptCertificationProcedure procedure = attempt.procedure();
		SignificanceLevel improvement = ErrorBudget.improvementLevel(1, 3);
		requireThat(procedure.baselineIdentity(), "baselineIdentity").isEqualTo(before.baseline().identity());
		requireThat(procedure.improvementLevel(), "improvementLevel").isEqualTo(improvement);
		requireThat(procedure.baselineIndex(), "baselineIndex").isEqualTo(1);
		requireThat(procedure.cells(), "cells").isEqualTo(List.of("formatting", "plain_list", "safety"));
		requireThat(procedure.boundaries().level(), "level").isEqualTo(ErrorBudget.promptCertificationLevel(1));
		requireThat(procedure.boundaries().cap(), "cap").isEqualTo(262);
		SignificanceLevel incumbent = ErrorBudget.incumbentLevel(1, 3);
		requireThat(procedure.boundaries().comparisons().get(0).comparison(), "formattingComparison").
			isEqualTo(Comparison.freeze(50, 0, incumbent, improvement, Contract.DEFAULT_MINIMUM_PASS_RATE));
		requireThat(procedure.boundaries().comparisons().get(1).comparison(), "plainListComparison").
			isEqualTo(Comparison.freeze(50, 0, incumbent, improvement, Contract.DEFAULT_MINIMUM_PASS_RATE));
		requireThat(procedure.boundaries().comparisons().get(2).comparison(), "safetyComparison").
			isEqualTo(Comparison.freeze(48, 2, incumbent, improvement, Contract.DEFAULT_MINIMUM_PASS_RATE));
		requireThat(procedure.bets(), "bets").isEqualTo(PromptCertificationProcedure.BETS);
		requireThat(procedure.allocationPolicy(), "allocationPolicy").
			isEqualTo(PromptCertificationProcedure.ALLOCATION_POLICY);
		requireThat(attempt.formalStream(), "formalStream").
			isEqualTo(new DrawStream.State(DrawStream.Kind.FORMAL, 41, 0, true));
		requireThat(campaign.trials(), "trials").isEmpty();
	}

	/**
	 * Verifies that formal draws come from the frozen attempt's stream, after the freeze.
	 */
	@Test
	public void formalDrawsFollowFreeze()
	{
		// Requirement: R-F1
		Campaign campaign = Transitions.apply(ready().build(),
			new CampaignEvent.Commit(calibration(1), 41, Builder.CONTROL));
		campaign = TransitionSteps.assign(campaign, Purpose.FORMAL, "safety");
		DrawnTestCase testCase = campaign.trials().getFirst().testCase();
		requireThat(testCase.streamKind(), "streamKind").isEqualTo(DrawStream.Kind.FORMAL);
		requireThat(testCase.streamPosition(), "streamPosition").isEqualTo(0L);
		requireThat(campaign.attempt(1).formalStream().position() > 0, "advanced").isTrue();
	}

	/**
	 * Verifies that no formal trial can be assigned before a commit.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void noFormalDrawBeforeCommit()
	{
		// Requirement: R-F1
		Campaign campaign = ready().build();
		Transitions.apply(campaign, new CampaignEvent.Assign(new Admission.Assign(Purpose.FORMAL, 1,
			campaign.development().working().snapshot(), "safety", null,
			TransitionSteps.allocation(campaign, Purpose.FORMAL))));
	}

	/**
	 * Verifies that a calibration for another prompt certification index is rejected.
	 */
	@Test(expectedExceptions = IllegalStateException.class)
	public void calibrationMustMatchIndex()
	{
		// Requirement: R-F1
		Transitions.apply(ready().build(), new CampaignEvent.Commit(calibration(2), 41, Builder.CONTROL));
	}

	/**
	 * Verifies that a commit is refused before the commit gate holds.
	 */
	@Test(expectedExceptions = IllegalStateException.class)
	public void commitRequiresCommitGate()
	{
		// Requirement: R-F1
		Transitions.apply(ready().development("safety", 99, 0).build(),
			new CampaignEvent.Commit(calibration(1), 41, Builder.CONTROL));
	}

	/**
	 * Verifies that a running attempt cannot be frozen again.
	 */
	@Test(expectedExceptions = IllegalStateException.class)
	public void runningAttemptIsNotRefrozen()
	{
		// Requirement: R-F4
		Campaign campaign = Transitions.apply(ready().build(),
			new CampaignEvent.Commit(calibration(1), 41, Builder.CONTROL));
		Transitions.apply(campaign, new CampaignEvent.Commit(calibration(2), 42, Builder.CONTROL));
	}

	/**
	 * Verifies that no prompt author attempt can edit the candidate while its prompt certification attempt runs.
	 */
	@Test(expectedExceptions = IllegalStateException.class)
	public void noEditDuringAttempt()
	{
		// Requirement: R-F4
		Campaign campaign = Transitions.apply(ready().build(),
			new CampaignEvent.Commit(calibration(1), 41, Builder.CONTROL));
		TransitionSteps.submit(campaign, "safety",
			Builder.snapshot("edit"), List.of());
	}

	/**
	 * Verifies that formal outcomes never revise the frozen candidate: the edit that they inform becomes a new
	 * candidate that needs a new attempt with the next index.
	 */
	// Requirement: R-D3
	@Test
	public void editNeedsNewAttempt()
	{
		// Requirement: R-F4
		Campaign campaign = ready().build();
		Candidate frozen = campaign.development().working();
		campaign = Transitions.apply(campaign, new CampaignEvent.Commit(calibration(1), 41, Builder.CONTROL));
		for (int i = 0; i < 50 && campaign.attempt(1).isRunning(); ++i)
			campaign = TransitionSteps.adopt(campaign, Purpose.FORMAL, "safety", Verdict.FAIL);
		requireThat(campaign.attempt(1).outcome(), "outcome").isEqualTo(Outcome.BELOW_MINIMUM);
		campaign = TransitionSteps.fail(campaign, "safety", new TrialFailureClassification(TrialFailureClass.BLOCKING,
			"The reply stopped."));
		requireThat(campaign.development().round(), "round").isNotNull();

		Sha256 edit = Builder.snapshot("edit");
		campaign = TransitionSteps.submit(campaign, "safety", edit, List.of());
		while (campaign.development().promptAuthor().replays().stream().anyMatch(replay -> replay.verdict() == null))
		{
			PromptAuthorAttempt promptAuthor = campaign.development().promptAuthor();
			PromotionReplay replay = promptAuthor.replays().stream().filter(element -> element.verdict() == null).
				findFirst().orElseThrow();
			Sha256 snapshot = edit;
			if (replay.role() == PromotionReplay.Role.WORKING_REFERENCE)
				snapshot = frozen.snapshot();
			campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, promptAuthor.number(), snapshot,
				replay.testCase(), Verdict.PASS);
		}
		campaign = Transitions.apply(campaign, new CampaignEvent.AdvanceMinimality(edit));
		requireThat(campaign.attempt(1).candidate(), "frozen").isEqualTo(frozen);
		requireThat(campaign.development().working(), "working").isEqualTo(new Candidate(2, edit));
		requireThat(campaign.nextPromptCertificationIndex(), "nextPromptCertificationIndex").isEqualTo(2);
	}

	/**
	 * Verifies that a commit freezes one comparison per cell from that cell's baseline, divides the improvement and
	 * incumbent budgets by the number of cells, and waits until every cell meets the commit gate.
	 */
	@Test
	public void commitFreezesEachCell()
	{
		// Requirement: R-C11
		Contract contract = ContractFixtures.twoCellContract();
		Builder ready = new Builder().confirmed(contract, 1).working(1).readyDevelopment().
			baseline(ContractFixtures.BIG_CELL, 50, 0).baseline(ContractFixtures.SMALL_CELL, 48, 2).
			baseline(ContractFixtures.PLAIN_BIG_CELL, 50, 0).baseline(ContractFixtures.PLAIN_SMALL_CELL, 50, 0).
			baseline("safety", 50, 0);
		Campaign campaign = Transitions.apply(ready.build(), new CampaignEvent.Commit(calibration(1), 41, Builder.CONTROL));
		PromptCertificationProcedure procedure = campaign.attempt(1).procedure();

		requireThat(procedure.cells(), "cells").isEqualTo(List.of(ContractFixtures.BIG_CELL,
			ContractFixtures.SMALL_CELL, ContractFixtures.PLAIN_BIG_CELL, ContractFixtures.PLAIN_SMALL_CELL,
			"safety"));
		SignificanceLevel improvement = ErrorBudget.improvementLevel(1, 5);
		SignificanceLevel incumbent = ErrorBudget.incumbentLevel(1, 5);
		requireThat(procedure.improvementLevel(), "improvementLevel").isEqualTo(improvement);
		requireThat(procedure.boundaries().comparisons().get(0).comparison(), "bigComparison").
			isEqualTo(Comparison.freeze(50, 0, incumbent, improvement, Contract.DEFAULT_MINIMUM_PASS_RATE));
		requireThat(procedure.boundaries().comparisons().get(1).comparison(), "smallComparison").
			isEqualTo(Comparison.freeze(48, 2, incumbent, improvement, Contract.DEFAULT_MINIMUM_PASS_RATE));

		Campaign smallShort = ready.development(ContractFixtures.SMALL_CELL, 99, 0).build();
		requireThat(CommitGate.isCommitDue(smallShort), "smallShort").isFalse();
	}

	/**
	 * Verifies that a commit under the weakest-cell scope freezes a procedure over the scope's cells, with {@code K}
	 * the number of those cells, and needs no baseline or commit gate outside them.
	 */
	@Test
	public void commitCoversScopeCells()
	{
		// Requirement: R-C15
		// Requirement: R-C11
		Contract contract = TierFixtures.tieredContract().withScope(PromptCertificationScope.WEAKEST_CELL);
		Campaign before = new Builder().confirmed(contract, 1).working(1).
			development(TierFixtures.SMALL_HIGH, 100, 0).development(TierFixtures.SAFETY, 100, 0).
			baseline(TierFixtures.SMALL_HIGH, 50, 0).baseline(TierFixtures.SAFETY, 50, 0).build();
		Campaign campaign = Transitions.apply(before, new CampaignEvent.Commit(calibration(1), 41, Builder.CONTROL));
		PromptCertificationProcedure procedure = campaign.attempt(1).procedure();
		requireThat(procedure.cells(), "cells").isEqualTo(List.of(TierFixtures.SMALL_HIGH, TierFixtures.SAFETY));
		requireThat(procedure.improvementLevel(), "improvementLevel").isEqualTo(ErrorBudget.improvementLevel(1, 2));
		requireThat(procedure.boundaries().comparisons().size(), "comparisons").isEqualTo(2);
	}

	/**
	 * Committing a shared candidate freezes its snapshot and spends one attempt's budget across both harnesses.
	 */
	@Test
	public void commitFreezesSharedScopeAndBudget()
	{
		// Requirement: R-L9
		Campaign before = readyShared().baseline("claude:safety", 48, 2).build();
		Campaign after = Transitions.apply(before, new CampaignEvent.Commit(calibration(1), 41, Builder.CONTROL));
		requireThat(after.attempts().size(), "attempts").isEqualTo(1);
		PromptCertificationAttempt attempt = after.attempt(1);
		requireThat(attempt.candidate(), "frozenCandidate").isEqualTo(before.development().working());
		PromptCertificationProcedure procedure = attempt.procedure();
		List<String> cells = List.of("claude:formatting", "claude:plain_list", "claude:safety", "codex:formatting",
			"codex:plain_list", "codex:safety");
		requireThat(procedure.cells(), "cells").isEqualTo(cells);
		requireThat(procedure.boundaries().level(),
			"promptCertificationLevel").isEqualTo(ErrorBudget.promptCertificationLevel(1));
		requireThat(procedure.boundaries().cap(), "cap").isEqualTo(calibration(1).cap());
		SignificanceLevel improvement = ErrorBudget.improvementLevel(1, cells.size());
		SignificanceLevel incumbent = ErrorBudget.incumbentLevel(1, cells.size());
		requireThat(procedure.improvementLevel(), "improvementLevel").isEqualTo(improvement);
		requireThat(procedure.boundaries().comparisons().size(), "comparisonCount").isEqualTo(cells.size());
		requireThat(procedure.boundaries().comparisons().get(cells.indexOf("claude:safety")).comparison(),
			"claudeSafetyComparison").isEqualTo(Comparison.freeze(48, 2, incumbent, improvement,
			Contract.DEFAULT_MINIMUM_PASS_RATE));
		requireThat(procedure.boundaries().comparisons().get(cells.indexOf("codex:safety")).comparison(),
			"codexSafetyComparison").isEqualTo(Comparison.freeze(50, 0, incumbent, improvement,
			Contract.DEFAULT_MINIMUM_PASS_RATE));
	}

	/**
	 * A new shared candidate that enters prompt certification gets the next attempt index and the next attempt's budget,
	 * and the formal passes that one harness recorded for the previous candidate's ended attempt do not count toward it.
	 */
	@Test
	public void newSharedCandidateStartsEmptyAttempt()
	{
		// Requirement: R-L9
		Candidate previous = new Candidate(1, Builder.snapshot("candidate-1"));
		Campaign before = readyShared().working(2).series(2).promptCertificationAttempt(1).candidate(previous).
			cell("claude:safety", 40, 0).cell("codex:safety", 3, 0).outcome(Outcome.INCONCLUSIVE).build();
		Campaign after = Transitions.apply(before, new CampaignEvent.Commit(calibration(2), 43, Builder.CONTROL));
		requireThat(after.attempts().size(), "attempts").isEqualTo(2);
		requireThat(after.attempt(1), "previousAttempt").isEqualTo(before.attempt(1));
		PromptCertificationAttempt attempt = after.attempt(2);
		requireThat(attempt.index(), "index").isEqualTo(2);
		requireThat(attempt.isRunning(), "running").isTrue();
		requireThat(attempt.candidate(), "frozenCandidate").isEqualTo(before.development().working());
		requireThat(attempt.candidate().snapshot(), "frozenSnapshot").isNotEqualTo(previous.snapshot());
		requireThat(attempt.procedure().boundaries().level(), "promptCertificationLevel").
			isEqualTo(ErrorBudget.promptCertificationLevel(2));
		for (String cell : attempt.procedure().cells())
			requireThat(attempt.count(cell), cell).isEqualTo(Builder.counts(0, 0));
		requireThat(attempt.procedure().cells(), "cells").containsAll(List.of("claude:safety", "codex:safety"));
	}
}
