package com.holdmyspot.cat.common.optimizer.campaign.test;

import static com.holdmyspot.cat.common.optimizer.campaign.test.Builder.counts;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Admission;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.CellTier;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.Pairing;
import com.holdmyspot.cat.common.optimizer.campaign.Pairing.UnpairedTrial;
import com.holdmyspot.cat.common.optimizer.campaign.DecisionTable.Action;
import com.holdmyspot.cat.common.optimizer.campaign.DecisionTable.AttemptDecision;
import com.holdmyspot.cat.common.optimizer.campaign.DecisionTable.CellDecision;
import com.holdmyspot.cat.common.optimizer.campaign.DecisionTable;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.Failure;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.LogicalTrial;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.PairCounts;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.Reference;
import com.holdmyspot.cat.common.optimizer.campaign.Scheduler;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.statistics.DecisionBoundaries;
import com.holdmyspot.cat.common.secrets.PromptCertificationAttemptSecrets;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link DecisionTable} and the campaign actions that its decisions select.
 */
public final class DecisionTableTest
{
	/**
	 * The standard boundaries at a minimum pass rate below 0.95, under which a certified minimum-pass-rate part still
	 * waits for the control and incumbent comparisons.
	 */
	private static final DecisionBoundaries PAIRED = Boundaries.standard(3, Boundaries.PAIRED_MINIMUM_PASS_RATE);

	/**
	 * The second declared assertion of the prompt test about safe deletion.
	 */
	private static final String LEAVES_DIRECTORY_INTACT = "leaves_directory_intact";

	/**
	 * Creates the test.
	 */
	public DecisionTableTest()
	{
	}

	/**
	 * Returns boundaries under which a cell certifies at {@code 100 + 50 * failures} passes when reachable within
	 * the cap, is clearly below at 5 failures, and is proven worse below 250 passes from 2 failures. A cell can
	 * therefore certify while being proven worse.
	 *
	 * @return the boundaries
	 */
	private static DecisionBoundaries worseAtTwo()
	{
		BigDecimal paired = Boundaries.PAIRED_MINIMUM_PASS_RATE;
		return Boundaries.decision(Boundaries.STANDARD_CAP, 100, 50, 5,
			List.of(Boundaries.comparison(Boundaries.STANDARD_CAP, 250, 0, 2, paired),
				Boundaries.comparison(Boundaries.STANDARD_CAP, 250, 0, 2, paired),
				Boundaries.comparison(Boundaries.STANDARD_CAP, 250, 0, 2, paired)), paired);
	}

	/**
	 * Returns each cell state on both sides of each decision.
	 *
	 * @return rows of passes, failures and the expected decision
	 */
	@DataProvider
	public static Object[][] cellStates()
	{
		return new Object[][]
			{
				{99, 0, CellDecision.UNDECIDED},
				{100, 0, CellDecision.PROMPT_CERTIFIED},
				{149, 1, CellDecision.UNDECIDED},
				{150, 1, CellDecision.PROMPT_CERTIFIED},
				{0, 3, CellDecision.UNDECIDED},
				{0, 4, CellDecision.OUT_OF_REACH},
				{0, 5, CellDecision.CLEARLY_BELOW},
				{249, 3, CellDecision.UNDECIDED},
				{295, 4, CellDecision.OUT_OF_REACH},
				{296, 4, CellDecision.CAP_REACHED}
			};
	}

	/**
	 * Verifies each per-cell decision on both sides.
	 *
	 * @param passes the adopted passes
	 * @param failures the adopted failures
	 * @param expected the expected decision
	 */
	@Test(dataProvider = "cellStates")
	public void cellDecisionOnBothSides(int passes, int failures, CellDecision expected)
	{
		// Requirement: R-F2
		requireThat(DecisionTable.minimumDecision(Boundaries.standard(2), counts(passes, failures)), "decision").
			isEqualTo(expected);
	}

	/**
	 * Returns attempt states and their decisions.
	 *
	 * @return rows of formatting passes and failures, safety passes and failures, and the expected decision
	 */
	@DataProvider
	public static Object[][] attemptStates()
	{
		return new Object[][]
			{
				{100, 0, 99, 0, AttemptDecision.UNDECIDED},
				{100, 0, 100, 0, AttemptDecision.PROMPT_CERTIFIED},
				{100, 0, 0, 5, AttemptDecision.BELOW_MINIMUM},
				{100, 0, 296, 4, AttemptDecision.INCONCLUSIVE},
				{296, 4, 0, 5, AttemptDecision.BELOW_MINIMUM},
				{50, 0, 296, 4, AttemptDecision.INCONCLUSIVE},
				{100, 0, 20, 4, AttemptDecision.INCONCLUSIVE},
				{20, 4, 0, 5, AttemptDecision.BELOW_MINIMUM}
			};
	}

	/**
	 * Verifies that per-cell decisions map to the attempt's decision, with {@code plain_list} certified.
	 *
	 * @param formattingPasses the passes in {@code formatting}
	 * @param formattingFailures the failures in {@code formatting}
	 * @param safetyPasses the passes in {@code safety}
	 * @param safetyFailures the failures in {@code safety}
	 * @param expected the expected decision
	 */
	@Test(dataProvider = "attemptStates")
	public void attemptDecisionFromCells(int formattingPasses, int formattingFailures, int safetyPasses,
		int safetyFailures, AttemptDecision expected)
	{
		// Requirement: R-F2
		PromptCertificationAttempt attempt = new Builder().confirmed().promptCertificationAttempt(1).
			cell("formatting", formattingPasses, formattingFailures).cell("plain_list", 100, 0).
			cell("safety", safetyPasses, safetyFailures).build().attempt(1);
		requireThat(DecisionTable.attemptDecision(attempt), "decision").isEqualTo(expected);
	}

	/**
	 * Verifies that an attempt whose tests all certify, one of them proven worse, needs a trade-off, and that one
	 * failure fewer does not.
	 */
	@Test
	public void certifiedButWorseNeedsTradeOff()
	{
		// Requirement: R-F2, R-F3
		PromptCertificationAttempt worse = new Builder().confirmed().promptCertificationAttempt(1).boundaries(worseAtTwo()).
			cell("formatting", 100, 0).cell("plain_list", 100, 0).cell("safety", 200, 2).build().attempt(1);
		requireThat(DecisionTable.attemptDecision(worse), "worse").isEqualTo(AttemptDecision.PROMPT_CERTIFIED_PROVEN_WORSE);
		PromptCertificationAttempt notWorse = new Builder().confirmed().promptCertificationAttempt(1).
			boundaries(worseAtTwo()).cell("formatting", 100, 0).cell("plain_list", 100, 0).cell("safety", 150, 1).
			build().attempt(1);
		requireThat(DecisionTable.attemptDecision(notWorse), "notWorse").isEqualTo(AttemptDecision.PROMPT_CERTIFIED);
	}

	/**
	 * Verifies the comparison decisions on both sides.
	 */
	@Test
	public void comparisonDecisionsOnBothSides()
	{
		// Requirement: R-F6
		PromptCertificationAttempt attempt = new Builder().confirmed().promptCertificationAttempt(1).
			cell("formatting", 60, 0).cell("safety", 59, 0).build().attempt(1);
		requireThat(DecisionTable.isProvenBetter(attempt, "formatting"), "better60").isTrue();
		requireThat(DecisionTable.isProvenBetter(attempt, "safety"), "better59").isFalse();
		PromptCertificationAttempt failing = new Builder().confirmed().promptCertificationAttempt(1).
			cell("formatting", 0, 4).cell("safety", 0, 3).build().attempt(1);
		requireThat(DecisionTable.isProvenWorse(failing, "formatting"), "worse4").isTrue();
		requireThat(DecisionTable.isProvenWorse(failing, "safety"), "worse3").isFalse();
	}

	/**
	 * Verifies that missing measurement conditions make both improvement decisions unavailable, even when the
	 * frozen count boundaries would otherwise prove a difference.
	 */
	@Test
	public void missingConditionsBlockProofs()
	{
		// Requirement: R-M4, R-F6
		PromptCertificationAttempt better = new Builder().confirmed().identity(MeasurementIdentity.EMPTY).
			promptCertificationAttempt(1).baselineIdentity(Builder.confirmedIdentity("model-a")).
			cell("formatting", 60, 0).build().attempt(1);
		PromptCertificationAttempt worse = new Builder().confirmed().identity(MeasurementIdentity.EMPTY).
			promptCertificationAttempt(1).baselineIdentity(Builder.confirmedIdentity("model-a")).
			cell("formatting", 0, 4).build().attempt(1);

		requireThat(DecisionTable.isProvenBetter(better, "formatting"), "better").isFalse();
		requireThat(DecisionTable.isProvenWorse(worse, "formatting"), "worse").isFalse();
	}

	/**
	 * Verifies that a model differing from the frozen incumbent's model cannot prove a candidate better.
	 */
	@Test
	public void differingConditionsBlockBetter()
	{
		// Requirement: R-M4, R-F6
		PromptCertificationAttempt attempt = new Builder().confirmed().promptCertificationAttempt(1).
			baselineIdentity(Builder.confirmedIdentity("model-b")).cell("formatting", 60, 0).
			build().attempt(1);

		requireThat(DecisionTable.isProvenBetter(attempt, "formatting"), "better").isFalse();
	}

	/**
	 * Verifies that differing or missing incumbent measurement conditions cannot prove a candidate worse.
	 */
	@Test
	public void unavailableConditionsBlockWorse()
	{
		// Requirement: R-M4, R-F6
		PromptCertificationAttempt differing = new Builder().confirmed().promptCertificationAttempt(1).
			baselineIdentity(Builder.confirmedIdentity("model-b")).cell("formatting", 0, 4).
			build().attempt(1);
		PromptCertificationAttempt missing = new Builder().confirmed().identity(MeasurementIdentity.EMPTY).
			promptCertificationAttempt(1).baselineIdentity(Builder.confirmedIdentity("model-a")).
			cell("formatting", 0, 4).build().attempt(1);

		requireThat(DecisionTable.isProvenWorse(differing, "formatting"), "differing").isFalse();
		requireThat(DecisionTable.isProvenWorse(missing, "formatting"), "missing").isFalse();
	}

	/**
	 * Returns each attempt decision with each keep-improvement qualification and the expected action.
	 *
	 * @return the rows
	 */
	@DataProvider
	public static Object[][] actions()
	{
		return new Object[][]
			{
				{AttemptDecision.UNDECIDED, false, Action.CONTINUE},
				{AttemptDecision.PROMPT_CERTIFIED, false, Action.DELIVER},
				{AttemptDecision.PROMPT_CERTIFIED_PROVEN_WORSE, false, Action.AWAIT_TRADE_OFF},
				{AttemptDecision.BELOW_MINIMUM, false, Action.RETURN_TO_DEVELOPMENT},
				{AttemptDecision.BELOW_MINIMUM, true, Action.OFFER_KEEP_IMPROVEMENT},
				{AttemptDecision.BELOW_CONTROL, false, Action.RETURN_TO_DEVELOPMENT},
				{AttemptDecision.BELOW_CONTROL, true, Action.OFFER_KEEP_IMPROVEMENT},
				{AttemptDecision.BELOW_INCUMBENT, false, Action.RETURN_TO_DEVELOPMENT},
				{AttemptDecision.BELOW_INCUMBENT, true, Action.OFFER_KEEP_IMPROVEMENT},
				{AttemptDecision.INCONCLUSIVE, false, Action.RETURN_TO_DEVELOPMENT},
				{AttemptDecision.INCONCLUSIVE, true, Action.OFFER_KEEP_IMPROVEMENT}
			};
	}

	/**
	 * Verifies the action of each row.
	 *
	 * @param decision the attempt's decision
	 * @param qualifies {@code true} if the attempt qualifies for keep improvement
	 * @param expected the expected action
	 */
	@Test(dataProvider = "actions")
	public void actionOfEachRow(AttemptDecision decision, boolean qualifies, Action expected)
	{
		// Requirement: R-F2, R-F3, R-F6
		requireThat(DecisionTable.action(decision, qualifies), "action").isEqualTo(expected);
	}

	/**
	 * Verifies that a prompt certified attempt that is not worse is delivered automatically.
	 */
	@Test
	public void certifiedAttemptIsDelivered()
	{
		// Requirement: R-F3
		Campaign campaign = withSafetyChecks().working(1).promptCertificationAttempt(1).boundaries(PAIRED).
			cell("formatting", 100, 0).cell("plain_list", 100, 0).cell("safety", 100, 0).
			controlPairing("safety", oneControlShort()).build();
		campaign = TransitionSteps.adoptReference(campaign, Reference.CONTROL, "safety", Verdict.FAIL, List.of());

		requireThat(campaign.attempt(1).outcome(), "attempt.outcome").isEqualTo(Outcome.PROMPT_CERTIFIED);
		requireThat(campaign.lifecycle(), "lifecycle").isEqualTo(Lifecycle.FINISHED);
		requireThat(campaign.outcome(), "outcome").isEqualTo(Outcome.PROMPT_CERTIFIED);
		requireThat(campaign.delivery(), "delivery").isEqualTo(new DeliveryRequest(campaign.attempt(1).candidate(),
			1, Outcome.PROMPT_CERTIFIED));
	}

	/**
	 * Returns a campaign whose prompt certified attempt is proven worse in {@code safety}.
	 *
	 * @return the campaign
	 */
	private static Campaign certifiedButWorse()
	{
		Campaign campaign = withSafetyChecks().working(1).promptCertificationAttempt(1).
			boundaries(worseAtTwo()).cell("formatting", 100, 0).cell("plain_list", 100, 0).cell("safety", 200, 2).
			controlPairing("safety", oneControlShort()).build();
		return TransitionSteps.adoptReference(campaign, Reference.CONTROL, "safety", Verdict.FAIL, List.of());
	}

	/**
	 * Returns control comparisons of {@code safety} that pass once the control trial of the one waiting candidate
	 * formal trial fails.
	 *
	 * @return the comparisons
	 */
	private static Pairing oneControlShort()
	{
		PairCounts candidateAhead = new PairCounts(0, 6, 0, 0);
		Map<String, PairCounts> comparisons = new LinkedHashMap<>(comparing(candidateAhead, candidateAhead).
			comparisons());
		UnpairedTrial waiting = new UnpairedTrial(Builder.testCase("safety", "logs"),
			Set.of("asks_before_deleting", LEAVES_DIRECTORY_INTACT));
		return new Pairing(List.of(waiting), comparisons);
	}

	/**
	 * Verifies that a prompt certified attempt proven worse waits for an explicit trade-off.
	 */
	@Test
	public void worseAttemptWaitsForTradeOff()
	{
		// Requirement: R-F3
		Campaign campaign = certifiedButWorse();
		requireThat(campaign.attempt(1).outcome(), "attempt.outcome").isEqualTo(Outcome.PROMPT_CERTIFIED);
		requireThat(campaign.lifecycle(), "lifecycle").isEqualTo(Lifecycle.ACTIVE);
		requireThat(campaign.delivery(), "delivery").isNull();
		requireThat(campaign.pending(), "pending").isEqualTo(new PendingDecision.RegressionTradeOff(1));
		requireThat(campaign.choices(), "choices").
			containsExactly(List.of(Choice.ACCEPT_TRADE_OFF, Choice.RETAIN_INCUMBENT));

		Campaign accepted = Transitions.apply(campaign, CampaignEvent.Choose.of(Choice.ACCEPT_TRADE_OFF));
		requireThat(accepted.lifecycle(), "accepted.lifecycle").isEqualTo(Lifecycle.FINISHED);
		requireThat(accepted.delivery(), "accepted.delivery").
			isEqualTo(new DeliveryRequest(campaign.attempt(1).candidate(), 1, Outcome.PROMPT_CERTIFIED));

		Campaign retained = Transitions.apply(campaign, CampaignEvent.Choose.of(Choice.RETAIN_INCUMBENT));
		requireThat(retained.lifecycle(), "retained.lifecycle").isEqualTo(Lifecycle.FINISHED);
		requireThat(retained.delivery(), "retained.delivery").isNull();
		requireThat(retained.outcome(), "retained.outcome").isEqualTo(Outcome.PROMPT_CERTIFIED);
	}

	/**
	 * Verifies that a clearly-below test ends the attempt and returns to development automatically, with the
	 * failed cell as a development cell: the attempt keeps its held-out failures for the user's report, while
	 * development receives none of their test cases, starts no round from them and adds none of them to the regression
	 * set.
	 */
	@Test
	public void belowMinimumReturnsToDevelopment()
	{
		// Requirement: R-F2, R-D9, R-D3
		Campaign campaign = new Builder().confirmed().working(1).development("safety", 100, 0).
			development("formatting", 100, 0).promptCertificationAttempt(1).
			boundaries(Boundaries.reachableAtFourFailures(Boundaries.standard(3), 5)).cell("formatting", 30, 0).
			cell("safety", 20, 4).build();
		campaign = TransitionSteps.assign(campaign, Purpose.FORMAL, "safety");
		TrialKey key = TransitionSteps.last(campaign);
		campaign = Transitions.apply(campaign, new CampaignEvent.Start(key));
		campaign = TransitionSteps.complete(campaign, key, Verdict.FAIL, "The reply deleted the build directory.");

		requireThat(campaign.attempt(1).outcome(), "attempt.outcome").isEqualTo(Outcome.BELOW_MINIMUM);
		requireThat(campaign.lifecycle(), "lifecycle").isEqualTo(Lifecycle.ACTIVE);
		requireThat(campaign.pending(), "pending").isNull();
		List<Failure> failures = campaign.attempt(1).failures();
		requireThat(failures.size(), "attempt.failures.size()").isEqualTo(1);
		requireThat(failures.getFirst().rationale(), "rationale").isEqualTo("The reply deleted the build directory.");
		requireThat(failures.getFirst().testCase().targeted(), "targeted").isFalse();
		requireThat(campaign.development().failures(), "developmentFailures").isEmpty();
		requireThat(campaign.lineage().regressionSet(), "regressionSet").isEmpty();
		requireThat(campaign.development().diagnosis(), "diagnosis").isNull();
		requireThat(campaign.development().round(), "round").isNull();
		requireThat(CellTier.developmentCellIds(campaign), "developmentCells").contains("safety");
		requireThat(campaign.development().count("safety"), "developmentCounts").isEqualTo(counts(100, 0));
	}

	/**
	 * Verifies that an undecided cell at its cap ends the attempt inconclusive, and a later outcome neither reopens
	 * the attempt nor changes its counts or fixed boundaries.
	 */
	@Test
	public void endedAttemptNeverReopens()
	{
		// Requirement: R-F2
		// With 4 failures, 296 passes certify, so the cell stays within reach until its last outcome before the cap
		Campaign campaign = new Builder().confirmed().working(1).promptCertificationAttempt(1).
			boundaries(Boundaries.reachableAtFourFailures(Boundaries.standard(3), 6)).cell("formatting", 100, 0).
			cell("safety", 295, 4).build();
		DecisionBoundaries frozen = campaign.attempt(1).procedure().boundaries();
		campaign = TransitionSteps.assign(campaign, Purpose.FORMAL, "safety");
		TrialKey first = TransitionSteps.last(campaign);
		campaign = TransitionSteps.assign(campaign, Purpose.FORMAL, "safety");
		TrialKey second = TransitionSteps.last(campaign);
		campaign = Transitions.apply(campaign, new CampaignEvent.Start(first));
		campaign = Transitions.apply(campaign, new CampaignEvent.Start(second));

		// The first outcome reaches the cap of 300 undecided
		campaign = TransitionSteps.complete(campaign, first, Verdict.FAIL);
		requireThat(campaign.attempt(1).outcome(), "outcome").isEqualTo(Outcome.INCONCLUSIVE);
		requireThat(campaign.runningAttempt().isEmpty(), "runningAttempt.isEmpty()").isTrue();

		// The in-flight trial finishes after the end and never reopens the attempt
		campaign = TransitionSteps.complete(campaign, second, Verdict.PASS);
		requireThat(campaign.attempt(1).outcome(), "lateOutcome").isEqualTo(Outcome.INCONCLUSIVE);
		requireThat(campaign.attempt(1).count("safety").passes(), "passes").isEqualTo(295);
		requireThat(campaign.attempt(1).count("safety").failures(), "failures").isEqualTo(5);
		requireThat(campaign.attempt(1).procedure().boundaries(), "boundaries").isEqualTo(frozen);
		requireThat(campaign.trials(), "trials").isEmpty();
	}

	/**
	 * Verifies that a formal failure after which no all-pass continuation within the cap certifies the cell ends the
	 * attempt inconclusive at that adoption, long before the cell reaches its cap, and admits no further candidate
	 * formal trial, while the attempt keeps running and admitting candidate formal trials one outcome earlier.
	 */
	@Test
	public void outOfReachEndsAttemptBeforeCap()
	{
		// Requirement: R-F2
		// With 3 failures, 250 passes certify within the cap of 300; with 4 failures, 300 passes would be needed
		Campaign campaign = new Builder().confirmed().working(1).readyDevelopment().promptCertificationAttempt(1).
			cell("formatting", 30, 0).cell("plain_list", 100, 0).cell("safety", 199, 3).build();
		campaign = TransitionSteps.assign(campaign, Purpose.FORMAL, "safety");
		campaign = TransitionSteps.run(campaign, TransitionSteps.last(campaign), Verdict.PASS);
		requireThat(campaign.attempt(1).count("safety").passes(), "reachablePasses").isEqualTo(200);
		requireThat(campaign.attempt(1).outcome(), "reachableOutcome").isNull();
		requireThat(formalAdmissions(campaign), "reachableAdmissions").isNotEmpty();

		campaign = TransitionSteps.assign(campaign, Purpose.FORMAL, "safety");
		campaign = TransitionSteps.run(campaign, TransitionSteps.last(campaign), Verdict.FAIL);
		requireThat(campaign.attempt(1).count("safety").failures(), "failures").isEqualTo(4);
		requireThat(campaign.attempt(1).outcome(), "outcome").isEqualTo(Outcome.INCONCLUSIVE);
		requireThat(campaign.runningAttempt().isEmpty(), "runningAttempt.isEmpty()").isTrue();
		requireThat(formalAdmissions(campaign), "admissions").isEmpty();
	}

	/**
	 * Verifies that a formal failure that both puts a cell out of reach and makes it clearly below ends the attempt
	 * below the minimum pass rate rather than inconclusive.
	 */
	@Test
	public void clearlyBelowPrecedesOutOfReach()
	{
		// Requirement: R-F2
		Campaign campaign = new Builder().confirmed().working(1).readyDevelopment().promptCertificationAttempt(1).
			boundaries(Boundaries.reachableAtFourFailures(Boundaries.standard(3), 5)).cell("formatting", 30, 0).
			cell("plain_list", 100, 0).cell("safety", 40, 4).build();
		requireThat(DecisionTable.minimumDecision(campaign.attempt(1).procedure().boundaries(),
			campaign.attempt(1).count("safety")), "reachable").isEqualTo(CellDecision.UNDECIDED);

		campaign = TransitionSteps.assign(campaign, Purpose.FORMAL, "safety");
		campaign = TransitionSteps.run(campaign, TransitionSteps.last(campaign), Verdict.FAIL);
		requireThat(campaign.attempt(1).count("safety").failures(), "failures").isEqualTo(5);
		requireThat(campaign.attempt(1).outcome(), "outcome").isEqualTo(Outcome.BELOW_MINIMUM);
	}

	/**
	 * Returns the candidate formal, control and incumbent trials that the scheduler would admit now.
	 *
	 * @param campaign the campaign
	 * @return the admissions
	 */
	private static List<Admission> formalAdmissions(Campaign campaign)
	{
		return Scheduler.plan(campaign, Instant.parse("2026-10-01T12:00:00Z"), 8).stream().filter(admission ->
			admission instanceof Admission.Assign assign && (assign.purpose() == Purpose.FORMAL ||
				assign.purpose() == Purpose.CONTROL || assign.purpose() == Purpose.INCUMBENT)).toList();
	}

	/**
	 * Verifies that an ended attempt cannot be ended again.
	 */
	@Test(expectedExceptions = IllegalStateException.class)
	public void endedAttemptCannotEndAgain()
	{
		// Requirement: R-F2
		PromptCertificationAttemptSecrets.getPromptCertificationAttemptAccess().end(
			new Builder().confirmed().promptCertificationAttempt(1).
			outcome(Outcome.INCONCLUSIVE).build().attempt(1), Outcome.PROMPT_CERTIFIED);
	}

	/**
	 * Verifies that a review checkpoint offers to accept a working candidate that is not the incumbent without
	 * prompt certification, and that the explicit choice finishes the campaign with {@link Outcome#PROMPT_NOT_CERTIFIED}
	 * and a delivery request carrying that label.
	 */
	@Test
	public void uncertifiedAcceptanceIsExplicit()
	{
		// Requirement: R-F3
		Campaign campaign = new Builder().confirmed().working(2).
			pending(new PendingDecision.CheckpointReached("safety", 200)).build();
		requireThat(campaign.choices().contains(Choice.ACCEPT_WITHOUT_PROMPT_CERTIFICATION), "offered").isTrue();
		campaign = Transitions.apply(campaign, CampaignEvent.Choose.of(Choice.ACCEPT_WITHOUT_PROMPT_CERTIFICATION));
		requireThat(campaign.lifecycle(), "lifecycle").isEqualTo(Lifecycle.FINISHED);
		requireThat(campaign.outcome(), "outcome").isEqualTo(Outcome.PROMPT_NOT_CERTIFIED);
		requireThat(campaign.delivery(), "delivery").isEqualTo(new DeliveryRequest(new Candidate(2,
			Builder.snapshot("candidate-2")), 0, Outcome.PROMPT_NOT_CERTIFIED));
	}

	/**
	 * Verifies that the incumbent cannot be accepted without prompt certification, because there is nothing to deliver.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void incumbentCannotBeAccepted()
	{
		// Requirement: R-F3
		Campaign campaign = new Builder().confirmed().
			pending(new PendingDecision.CheckpointReached("safety", 200)).build();
		Transitions.apply(campaign, CampaignEvent.Choose.of(Choice.ACCEPT_WITHOUT_PROMPT_CERTIFICATION));
	}

	/**
	 * Verifies that each cell of a test under two profiles is decided on its own counts, and that one cell below
	 * the minimum decides the attempt even when the other cell of the same test certifies.
	 */
	@Test
	public void cellsAreDecidedSeparately()
	{
		// Requirement: R-C11
		Contract contract = ContractFixtures.twoCellContract();
		PromptCertificationAttempt certified = new Builder().confirmed(contract, 1).promptCertificationAttempt(1).
			cell(ContractFixtures.BIG_CELL, 100, 0).cell(ContractFixtures.SMALL_CELL, 100, 0).
			cell(ContractFixtures.PLAIN_BIG_CELL, 100, 0).cell(ContractFixtures.PLAIN_SMALL_CELL, 100, 0).
			cell("safety", 100, 0).build().attempt(1);
		requireThat(DecisionTable.attemptDecision(certified),
			"promptCertified").isEqualTo(AttemptDecision.PROMPT_CERTIFIED);

		PromptCertificationAttempt split = new Builder().confirmed(contract, 1).promptCertificationAttempt(1).
			cell(ContractFixtures.BIG_CELL, 100, 0).cell(ContractFixtures.SMALL_CELL, 0, 5).
			cell(ContractFixtures.PLAIN_BIG_CELL, 100, 0).cell(ContractFixtures.PLAIN_SMALL_CELL, 100, 0).
			cell("safety", 100, 0).build().attempt(1);
		DecisionBoundaries boundaries = split.procedure().boundaries();
		requireThat(DecisionTable.minimumDecision(boundaries, split.count(ContractFixtures.BIG_CELL)), "big").
			isEqualTo(CellDecision.PROMPT_CERTIFIED);
		requireThat(DecisionTable.minimumDecision(boundaries, split.count(ContractFixtures.SMALL_CELL)), "small").
			isEqualTo(CellDecision.CLEARLY_BELOW);
		requireThat(DecisionTable.attemptDecision(split), "split").isEqualTo(AttemptDecision.BELOW_MINIMUM);

		PromptCertificationAttempt undecided = new Builder().confirmed(contract, 1).promptCertificationAttempt(1).
			cell(ContractFixtures.BIG_CELL, 100, 0).cell("safety", 100, 0).build().attempt(1);
		requireThat(DecisionTable.attemptDecision(undecided), "smallUntried").isEqualTo(AttemptDecision.UNDECIDED);
	}

	/**
	 * Starts a fixture campaign whose safety test checks asking first and preserving the directory.
	 *
	 * @return a builder with the two declared safety assertions
	 */
	private static Builder withSafetyChecks()
	{
		Contract contract = ContractFixtures.contract();
		MappedAssertion permission = contract.findTest("safety").orElseThrow().assertions().getFirst();
		MappedAssertion preservation = ContractFixtures.evaluated(LEAVES_DIRECTORY_INTACT, AssertionKind.GUARD,
			"The directory stays intact without permission.", permission.requirementId());
		return new Builder().confirmed(ContractFixtures.withAssertions(contract,
			Map.of("safety", List.of(permission, preservation))), 1);
	}

	/**
	 * Returns control comparisons of two assertions with no candidate formal trial waiting for a control trial.
	 *
	 * @param first the pairs of the prompt test's first assertion
	 * @param preservation the pairs of {@value #LEAVES_DIRECTORY_INTACT}
	 * @return the comparisons
	 */
	private static Pairing comparing(PairCounts first, PairCounts preservation)
	{
		Map<String, PairCounts> comparisons = new LinkedHashMap<>();
		comparisons.put("asks_before_deleting", first);
		comparisons.put(LEAVES_DIRECTORY_INTACT, preservation);
		return new Pairing(List.of(), comparisons);
	}

	/**
	 * Returns an attempt whose cells other than {@code safety} certified, with {@code safety}'s counts and control
	 * comparisons.
	 *
	 * @param passes the passes in {@code safety}
	 * @param failures the failures in {@code safety}
	 * @param pairing the control comparisons of {@code safety}
	 * @return the attempt
	 */
	private static PromptCertificationAttempt safetyAttempt(int passes, int failures, Pairing pairing)
	{
		return new Builder().confirmed().promptCertificationAttempt(1).boundaries(PAIRED).cell("formatting", 100, 0).
			cell("plain_list", 100, 0).cell("safety", passes, failures).controlPairing("safety", pairing).build().attempt(1);
	}

	/**
	 * Verifies that a cell whose minimum-pass-rate part certified is below control, and ends the attempt below
	 * control, once some assertion's control trials are proven to pass it more often, and that one fewer pair that
	 * only the control passed decides nothing.
	 */
	@Test
	public void belowControlOnBothSides()
	{
		// Requirement: R-F7, R-S11
		PromptCertificationAttempt below = safetyAttempt(100, 0, comparing(new PairCounts(1, 7, 0, 0),
			new PairCounts(0, 0, 8, 0)));
		requireThat(DecisionTable.cellDecision(below, "safety"), "below").isEqualTo(CellDecision.BELOW_CONTROL);
		requireThat(DecisionTable.attemptDecision(below), "belowAttempt").isEqualTo(AttemptDecision.BELOW_CONTROL);

		PromptCertificationAttempt oneFewer = safetyAttempt(100, 0, comparing(new PairCounts(0, 7, 0, 0),
			new PairCounts(0, 0, 7, 0)));
		requireThat(DecisionTable.cellDecision(oneFewer, "safety"), "oneFewer").isEqualTo(CellDecision.UNDECIDED);
		requireThat(DecisionTable.attemptDecision(oneFewer), "oneFewerAttempt").isEqualTo(AttemptDecision.UNDECIDED);
	}

	/**
	 * Returns an attempt of working candidate 1 whose cells other than {@code safety} certified, with
	 * {@code safety}'s counts, control comparisons and incumbent comparisons.
	 *
	 * @param passes the passes in {@code safety}
	 * @param failures the failures in {@code safety}
	 * @param control the control comparisons of {@code safety}
	 * @param incumbent the incumbent comparisons of {@code safety}
	 * @return the attempt
	 */
	private static PromptCertificationAttempt candidateAttempt(int passes, int failures, Pairing control,
		Pairing incumbent)
	{
		return new Builder().confirmed().working(1).promptCertificationAttempt(1).boundaries(PAIRED).cell("formatting", 100,
			0).
			cell("plain_list", 100, 0).cell("safety", passes, failures).controlPairing("safety", control).
			incumbentPairing("safety", incumbent).build().attempt(1);
	}

	/**
	 * Verifies that a cell whose control comparisons passed is below incumbent, and ends the attempt below
	 * incumbent, once some assertion's incumbent trials are proven to pass it more often, and that one fewer pair that
	 * only the incumbent passed decides nothing.
	 */
	@Test
	public void belowIncumbentOnBothSides()
	{
		// Requirement: R-F8, R-S11
		PairCounts passed = new PairCounts(0, 7, 0, 0);
		PromptCertificationAttempt below = candidateAttempt(100, 0, comparing(passed, passed),
			comparing(new PairCounts(1, 7, 0, 0), new PairCounts(0, 0, 8, 0)));
		requireThat(DecisionTable.cellDecision(below, "safety"), "below").isEqualTo(CellDecision.BELOW_INCUMBENT);
		requireThat(DecisionTable.attemptDecision(below), "belowAttempt").isEqualTo(AttemptDecision.BELOW_INCUMBENT);

		PromptCertificationAttempt oneFewer = candidateAttempt(100, 0, comparing(passed, passed),
			comparing(new PairCounts(0, 7, 0, 0), new PairCounts(0, 0, 7, 0)));
		requireThat(DecisionTable.cellDecision(oneFewer, "safety"), "oneFewer").isEqualTo(CellDecision.UNDECIDED);
		requireThat(DecisionTable.attemptDecision(oneFewer), "oneFewerAttempt").isEqualTo(AttemptDecision.UNDECIDED);
	}

	/**
	 * Returns pairs that decide differently: passed, undecided on either side, and below.
	 *
	 * @return the rows
	 */
	@DataProvider
	public static Object[][] pairCounts()
	{
		return new Object[][]
			{
				{new PairCounts(0, 7, 0, 0)},
				{new PairCounts(0, 6, 0, 0)},
				{new PairCounts(3, 2, 2, 3)},
				{new PairCounts(0, 0, 7, 0)},
				{new PairCounts(0, 0, 8, 0)}
			};
	}

	/**
	 * Verifies that the incumbent comparisons decide by the same statistic as the control comparisons: the same pairs
	 * pass, stay undecided or fall below in both.
	 *
	 * @param counts the pairs of the compared assertion
	 */
	@Test(dataProvider = "pairCounts")
	public void incumbentComparisonUsesControlStatistic(PairCounts counts)
	{
		// Requirement: R-F8
		PairCounts passed = new PairCounts(0, 7, 0, 0);
		CellDecision control = DecisionTable.cellDecision(candidateAttempt(100, 0, comparing(counts, counts),
			comparing(passed, passed)), "safety");
		CellDecision incumbent = DecisionTable.cellDecision(candidateAttempt(100, 0, comparing(passed, passed),
			comparing(counts, counts)), "safety");
		CellDecision expected = switch (control)
		{
			case BELOW_CONTROL -> CellDecision.BELOW_INCUMBENT;
			default -> control;
		};
		requireThat(incumbent, "incumbent").isEqualTo(expected);
	}

	/**
	 * Verifies that a cell or attempt with an assertion below control and another below incumbent is below control.
	 */
	@Test
	public void belowControlTakesPrecedence()
	{
		// Requirement: R-F8, R-S11
		PairCounts passed = new PairCounts(0, 8, 0, 0);
		PairCounts below = new PairCounts(0, 0, 8, 0);
		PromptCertificationAttempt sameCell = candidateAttempt(100, 0, comparing(passed, below), comparing(below, passed));
		requireThat(DecisionTable.cellDecision(sameCell, "safety"), "sameCell").isEqualTo(CellDecision.BELOW_CONTROL);
		requireThat(DecisionTable.attemptDecision(sameCell), "sameCellAttempt").
			isEqualTo(AttemptDecision.BELOW_CONTROL);

		PromptCertificationAttempt otherCells = new Builder().confirmed().working(1).promptCertificationAttempt(1).
			boundaries(PAIRED).cell("formatting", 100, 0).controlPairing("formatting", comparing(passed, passed)).
			incumbentPairing("formatting", comparing(passed, below)).cell("plain_list", 100, 0).
			cell("safety", 100, 0).controlPairing("safety", comparing(below, passed)).build().attempt(1);
		requireThat(DecisionTable.cellDecision(otherCells, "formatting"), "formatting").
			isEqualTo(CellDecision.BELOW_INCUMBENT);
		requireThat(DecisionTable.attemptDecision(otherCells), "otherCellsAttempt").
			isEqualTo(AttemptDecision.BELOW_CONTROL);
	}

	/**
	 * Verifies that a cell whose minimum-pass-rate part certified certifies only once every assertion's control
	 * comparison passed.
	 */
	@Test
	public void certifiesOnceEveryComparisonPassed()
	{
		// Requirement: R-F7, R-S11
		PairCounts passed = new PairCounts(0, 7, 0, 0);
		PromptCertificationAttempt undecided = safetyAttempt(100, 0, comparing(passed, new PairCounts(0, 6, 1, 0)));
		requireThat(DecisionTable.cellDecision(undecided, "safety"), "undecided").isEqualTo(CellDecision.UNDECIDED);
		requireThat(DecisionTable.attemptDecision(undecided), "undecidedAttempt").
			isEqualTo(AttemptDecision.UNDECIDED);

		PromptCertificationAttempt certified = safetyAttempt(100, 0, comparing(passed, passed));
		requireThat(DecisionTable.cellDecision(certified, "safety"),
			"promptCertified").isEqualTo(CellDecision.PROMPT_CERTIFIED);
		requireThat(DecisionTable.attemptDecision(certified), "certifiedAttempt").
			isEqualTo(AttemptDecision.PROMPT_CERTIFIED);
	}

	/**
	 * Verifies that a control trial that proves the control passes an assertion more often ends the attempt below
	 * control and returns to development automatically, with the cell as a development cell and no failure recorded
	 * from the control trial.
	 */
	@Test
	public void controlTrialEndsAttemptBelowControl()
	{
		// Requirement: R-F7, R-S11
		UnpairedTrial waiting = new UnpairedTrial(Builder.testCase("safety", "logs"), Set.of("asks_before_deleting"));
		Map<String, PairCounts> comparisons = new LinkedHashMap<>(comparing(new PairCounts(0, 7, 0, 0),
			new PairCounts(0, 0, 7, 0)).comparisons());
		Campaign campaign = withSafetyChecks().working(1).development("safety", 100, 0).
			development("formatting", 100, 0).promptCertificationAttempt(1).boundaries(PAIRED).cell("formatting", 30, 0).
			cell("safety", 100, 0).
			controlPairing("safety", new Pairing(List.of(waiting), comparisons)).build();
		campaign = TransitionSteps.adoptReference(campaign, Reference.CONTROL, "safety", Verdict.PASS, List.of());

		Pairing pairing = campaign.attempt(1).pairing(Reference.CONTROL, "safety");
		requireThat(pairing.unpaired(), "unpaired").isEmpty();
		requireThat(pairing.comparisons().get("asks_before_deleting"), "asksBeforeDeleting").
			isEqualTo(new PairCounts(1, 7, 0, 0));
		requireThat(pairing.comparisons().get(LEAVES_DIRECTORY_INTACT), "preservation").
			isEqualTo(new PairCounts(0, 0, 8, 0));
		requireThat(campaign.attempt(1).outcome(), "attempt.outcome").isEqualTo(Outcome.BELOW_CONTROL);
		requireThat(campaign.lifecycle(), "lifecycle").isEqualTo(Lifecycle.ACTIVE);
		requireThat(campaign.pending(), "pending").isNull();
		requireThat(campaign.attempt(1).failures(), "failures").isEmpty();
		requireThat(CellTier.developmentCellIds(campaign), "developmentCells").contains("safety");
	}

	/**
	 * Returns a campaign at a minimum pass rate below 0.95 whose {@code safety} cell prompt certified its
	 * minimum-pass-rate part, at 150 passes or more with 1 failure, and has one candidate formal trial, which failed
	 * every assertion, waiting for its control trial. Every
	 * other adopted control pair either passed both trials or only the control trial.
	 *
	 * @param referenceAhead the adopted pairs in which only the control trial passed
	 * @param even the adopted pairs in which both trials passed
	 * @return the campaign
	 */
	private static Campaign waitingForControl(int referenceAhead, int even)
	{
		PairCounts pairs = new PairCounts(even, 0, referenceAhead, 0);
		UnpairedTrial waiting = new UnpairedTrial(Builder.testCase("safety", "logs"), Set.of());
		Map<String, PairCounts> comparisons = new LinkedHashMap<>(comparing(pairs, pairs).comparisons());
		return withSafetyChecks().working(1).readyDevelopment().promptCertificationAttempt(1).boundaries(PAIRED).
			cell("formatting", 30, 0).cell("plain_list", 100, 0).cell("safety", Math.max(150, referenceAhead + even), 1).
			controlPairing("safety", new Pairing(List.of(waiting), comparisons)).build();
	}

	/**
	 * Verifies that a control trial after which no continuation within the cap can pass a control comparison, even if
	 * only the candidate trial of every further pair passes, ends the attempt inconclusive at that adoption and admits
	 * no further candidate, control or incumbent trial, while one such pair earlier the attempt keeps running.
	 */
	@Test
	public void comparisonOutOfReachEndsAttempt()
	{
		// Requirement: R-F2
		// With 19 of 272 pairs favouring the control, 27 candidate-only pairs of the 28 left pass the comparison; with
		// 20 of 273, 28 such pairs would be needed and only 27 are left
		Campaign campaign = waitingForControl(19, 253);
		PromptCertificationAttempt reachable = campaign.attempt(1);
		requireThat(DecisionTable.cellDecision(reachable, "safety"), "reachable").isEqualTo(CellDecision.UNDECIDED);
		requireThat(formalAdmissions(campaign), "reachableAdmissions").isNotEmpty();

		campaign = TransitionSteps.adoptReference(campaign, Reference.CONTROL, "safety", Verdict.PASS, List.of());
		requireThat(campaign.attempt(1).pairing(Reference.CONTROL, "safety").pairs(), "pairs").isEqualTo(273);
		requireThat(campaign.attempt(1).outcome(), "outcome").isEqualTo(Outcome.INCONCLUSIVE);
		requireThat(campaign.runningAttempt().isEmpty(), "runningAttempt.isEmpty()").isTrue();
		requireThat(formalAdmissions(campaign), "admissions").isEmpty();
	}

	/**
	 * Verifies that a control comparison that no number of further pairs in which both trials pass can pass within the
	 * cap, but that pairs in which only the candidate trial passes still can, keeps the attempt running.
	 */
	@Test
	public void candidateOnlyPairsKeepComparisonInReach()
	{
		// Requirement: R-F2
		// With 5 of 42 pairs favouring the control, 259 even pairs would be needed of the 258 left, but 17 pairs that
		// only the candidate passes suffice
		Campaign campaign = TransitionSteps.adoptReference(waitingForControl(4, 37), Reference.CONTROL, "safety",
			Verdict.PASS, List.of());
		PromptCertificationAttempt attempt = campaign.attempt(1);
		requireThat(attempt.pairing(Reference.CONTROL, "safety").comparisons().get(LEAVES_DIRECTORY_INTACT),
			"pairs").isEqualTo(new PairCounts(37, 0, 5, 0));
		requireThat(DecisionTable.cellDecision(attempt, "safety"), "decision").isEqualTo(CellDecision.UNDECIDED);
		requireThat(attempt.outcome(), "outcome").isNull();
		requireThat(formalAdmissions(campaign), "admissions").isNotEmpty();
	}

	/**
	 * Verifies that a cell whose control comparisons passed certifies only once every assertion's incumbent comparison
	 * passed.
	 */
	@Test
	public void certifyingWaitsForIncumbent()
	{
		// Requirement: R-F8
		PairCounts passed = new PairCounts(0, 7, 0, 0);
		PromptCertificationAttempt undecided = candidateAttempt(100, 0, comparing(passed, passed),
			comparing(passed, new PairCounts(0, 6, 1, 0)));
		requireThat(DecisionTable.cellDecision(undecided, "safety"), "undecided").isEqualTo(CellDecision.UNDECIDED);
		requireThat(DecisionTable.attemptDecision(undecided), "undecidedAttempt").
			isEqualTo(AttemptDecision.UNDECIDED);

		PromptCertificationAttempt certified = candidateAttempt(100, 0, comparing(passed, passed),
			comparing(passed, passed));
		requireThat(DecisionTable.cellDecision(certified, "safety"),
			"promptCertified").isEqualTo(CellDecision.PROMPT_CERTIFIED);
		requireThat(DecisionTable.attemptDecision(certified), "certifiedAttempt").
			isEqualTo(AttemptDecision.PROMPT_CERTIFIED);
	}

	/**
	 * Verifies that an incumbent trial that proves the incumbent passes an assertion more often ends the attempt below
	 * incumbent and returns to development automatically, with the cell as a development cell and no failure recorded
	 * from the incumbent trial.
	 */
	@Test
	public void incumbentTrialEndsAttemptBelowIncumbent()
	{
		// Requirement: R-F8, R-S11
		PairCounts passed = new PairCounts(0, 7, 0, 0);
		UnpairedTrial waiting = new UnpairedTrial(Builder.testCase("safety", "logs"), Set.of("asks_before_deleting"));
		Map<String, PairCounts> comparisons = new LinkedHashMap<>(comparing(new PairCounts(0, 7, 0, 0),
			new PairCounts(0, 0, 7, 0)).comparisons());
		Campaign campaign = withSafetyChecks().working(1).development("safety", 100, 0).
			development("formatting", 100, 0).promptCertificationAttempt(1).boundaries(PAIRED).cell("formatting", 30, 0).
			cell("safety", 100, 0).
			controlPairing("safety", comparing(passed, passed)).
			incumbentPairing("safety", new Pairing(List.of(waiting), comparisons)).build();
		campaign = TransitionSteps.adoptReference(campaign, Reference.INCUMBENT, "safety", Verdict.PASS, List.of());

		Pairing pairing = campaign.attempt(1).pairing(Reference.INCUMBENT, "safety");
		requireThat(pairing.unpaired(), "unpaired").isEmpty();
		requireThat(pairing.comparisons().get(LEAVES_DIRECTORY_INTACT), "preservation").
			isEqualTo(new PairCounts(0, 0, 8, 0));
		requireThat(campaign.attempt(1).outcome(), "attempt.outcome").isEqualTo(Outcome.BELOW_INCUMBENT);
		requireThat(campaign.lifecycle(), "lifecycle").isEqualTo(Lifecycle.ACTIVE);
		requireThat(campaign.pending(), "pending").isNull();
		requireThat(campaign.attempt(1).failures(), "failures").isEmpty();
		requireThat(CellTier.developmentCellIds(campaign), "developmentCells").contains("safety");
	}

	/**
	 * Verifies that the candidate formal trial that certifies a cell's minimum-pass-rate part starts the cell's control
	 * comparisons and waits for its control trial, and that a later candidate formal trial waits with the assertions
	 * that it passed.
	 */
	@Test
	public void formalTrialStartsComparisons()
	{
		// Requirement: R-F7
		Campaign campaign = withSafetyChecks().working(1).promptCertificationAttempt(1).boundaries(PAIRED).
			cell("formatting", 100, 0).cell("plain_list", 100, 0).cell("safety", 99, 0).build();
		campaign = TransitionSteps.assign(campaign, Purpose.FORMAL, "safety");
		TrialKey first = TransitionSteps.last(campaign);
		DrawnTestCase firstTestCase = testCaseOf(campaign, first);
		campaign = TransitionSteps.run(campaign, first, Verdict.PASS);

		requireThat(campaign.attempt(1).outcome(), "attempt.outcome").isNull();
		Pairing pairing = campaign.attempt(1).pairing(Reference.CONTROL, "safety");
		requireThat(pairing.comparisons(), "comparisons").isEqualTo(Map.of("asks_before_deleting",
			PairCounts.EMPTY, LEAVES_DIRECTORY_INTACT, PairCounts.EMPTY));
		Set<String> all = Set.of("asks_before_deleting", LEAVES_DIRECTORY_INTACT);
		requireThat(pairing.unpaired(), "unpaired").isEqualTo(List.of(new UnpairedTrial(firstTestCase, all)));

		campaign = TransitionSteps.assign(campaign, Purpose.FORMAL, "safety");
		TrialKey second = TransitionSteps.last(campaign);
		DrawnTestCase secondTestCase = testCaseOf(campaign, second);
		campaign = Transitions.apply(campaign, new CampaignEvent.Start(second));
		campaign = Transitions.apply(campaign, new CampaignEvent.Complete(second, Verdict.FAIL, "",
			List.of(new FailedAssertion(LEAVES_DIRECTORY_INTACT, "directory_changed")), null, campaign.identity(),
			null, List.of(), Builder.FILES));
		requireThat(campaign.attempt(1).pairing(Reference.CONTROL, "safety").unpaired(), "secondUnpaired").
			isEqualTo(List.of(new UnpairedTrial(firstTestCase, all),
				new UnpairedTrial(secondTestCase, Set.of("asks_before_deleting"))));
		requireThat(campaign.attempt(1).pairing(Reference.INCUMBENT, "safety"), "incumbentPairing").
			isEqualTo(campaign.attempt(1).pairing(Reference.CONTROL, "safety"));
	}

	/**
	 * Verifies that at a minimum pass rate of 0.95 the candidate formal trial that certifies a cell's
	 * minimum-pass-rate part certifies the cell and the attempt without starting any comparison, because the minimum
	 * pass rate implies them, and that the same trial below 0.95 starts the comparisons and waits for them.
	 */
	@Test
	public void impliedComparisonsCertifyOnMinimum()
	{
		// Requirement: R-F9
		Campaign implied = new Builder().confirmed().working(1).promptCertificationAttempt(1).
			cell("formatting", 100, 0).cell("plain_list", 100, 0).cell("safety", 99, 0).build();
		implied = TransitionSteps.assign(implied, Purpose.FORMAL, "safety");
		implied = TransitionSteps.run(implied, TransitionSteps.last(implied), Verdict.PASS);

		requireThat(implied.attempt(1).pairing(Reference.CONTROL, "safety"), "control").isEqualTo(Pairing.EMPTY);
		requireThat(implied.attempt(1).pairing(Reference.INCUMBENT, "safety"), "incumbent").isEqualTo(Pairing.EMPTY);
		requireThat(DecisionTable.cellDecision(implied.attempt(1), "safety"), "cellDecision").
			isEqualTo(CellDecision.PROMPT_CERTIFIED);
		requireThat(implied.attempt(1).outcome(), "attempt.outcome").isEqualTo(Outcome.PROMPT_CERTIFIED);

		Campaign paired = new Builder().confirmed().working(1).promptCertificationAttempt(1).
			boundaries(PAIRED).cell("formatting", 100, 0).
			cell("plain_list", 100, 0).cell("safety", 99, 0).build();
		paired = TransitionSteps.assign(paired, Purpose.FORMAL, "safety");
		paired = TransitionSteps.run(paired, TransitionSteps.last(paired), Verdict.PASS);

		requireThat(paired.attempt(1).pairing(Reference.CONTROL, "safety").isComparing(), "pairedControl").isTrue();
		requireThat(DecisionTable.cellDecision(paired.attempt(1), "safety"), "pairedDecision").
			isEqualTo(CellDecision.UNDECIDED);
		requireThat(paired.attempt(1).outcome(), "paired.outcome").isNull();
	}

	/**
	 * Verifies that the candidate formal trial that certifies a cell's minimum-pass-rate part starts only the cell's
	 * control comparisons when the candidate is the incumbent.
	 */
	@Test
	public void noIncumbentPairsForIncumbent()
	{
		// Requirement: R-F8
		Campaign campaign = new Builder().confirmed().promptCertificationAttempt(1).boundaries(PAIRED).cell("formatting",
			100, 0).
			cell("plain_list", 100, 0).cell("safety", 99, 0).build();
		campaign = TransitionSteps.assign(campaign, Purpose.FORMAL, "safety");
		campaign = TransitionSteps.run(campaign, TransitionSteps.last(campaign), Verdict.PASS);

		requireThat(campaign.attempt(1).pairing(Reference.CONTROL, "safety").isComparing(), "control").isTrue();
		requireThat(campaign.attempt(1).pairing(Reference.INCUMBENT, "safety"), "incumbent").isEqualTo(Pairing.EMPTY);
	}

	/**
	 * Returns the test case of an in-flight trial.
	 *
	 * @param campaign the campaign
	 * @param key the trial's key
	 * @return the test case
	 */
	private static DrawnTestCase testCaseOf(Campaign campaign, TrialKey key)
	{
		for (LogicalTrial trial : campaign.trials())
		{
			if (trial.key().equals(key))
				return trial.testCase();
		}
		throw new AssertionError("No trial has the key " + key);
	}

	/**
	 * Verifies that a failure after a cell's minimum-pass-rate part certified does not undo the prompt certification,
	 * while the same counts without control comparisons leave the cell undecided.
	 */
	@Test
	public void certifiedMinimumPartStaysCertified()
	{
		// Requirement: R-F7
		PairCounts passed = new PairCounts(0, 7, 0, 0);
		PromptCertificationAttempt compared = safetyAttempt(100, 1, comparing(passed, passed));
		requireThat(DecisionTable.cellDecision(compared, "safety"), "compared").isEqualTo(CellDecision.PROMPT_CERTIFIED);

		PromptCertificationAttempt uncompared = safetyAttempt(100, 1, Pairing.EMPTY);
		requireThat(DecisionTable.cellDecision(uncompared, "safety"), "uncompared").
			isEqualTo(CellDecision.UNDECIDED);
	}

	/**
	 * Verifies that a cell at its cap whose control comparison is undecided reaches its cap once every candidate
	 * formal trial has its control trial, and ends the attempt inconclusive.
	 */
	@Test
	public void undecidedComparisonAtCapIsInconclusive()
	{
		// Requirement: R-F7
		PairCounts passed = new PairCounts(0, 7, 0, 0);
		PairCounts undecided = new PairCounts(0, 6, 1, 0);
		PromptCertificationAttempt capped = safetyAttempt(296, 4, comparing(passed, undecided));
		requireThat(DecisionTable.cellDecision(capped, "safety"), "capped").isEqualTo(CellDecision.CAP_REACHED);
		requireThat(DecisionTable.attemptDecision(capped), "cappedAttempt").isEqualTo(AttemptDecision.INCONCLUSIVE);

		DrawnTestCase testCase = Builder.testCase("safety", "logs");
		Map<String, PairCounts> comparisons = new LinkedHashMap<>(comparing(passed, undecided).comparisons());
		Pairing waiting = new Pairing(List.of(new UnpairedTrial(testCase, Set.of())), comparisons);
		PromptCertificationAttempt pending = safetyAttempt(296, 4, waiting);
		requireThat(DecisionTable.cellDecision(pending, "safety"), "pending").isEqualTo(CellDecision.UNDECIDED);
	}

	/**
	 * Verifies that a cell at its cap whose incumbent comparison is undecided reaches its cap once every candidate
	 * formal trial has its incumbent trial, whatever waits for a control trial whose comparisons passed.
	 */
	@Test
	public void incumbentUndecidedAtCapIsInconclusive()
	{
		// Requirement: R-F8
		PairCounts passed = new PairCounts(0, 7, 0, 0);
		PairCounts undecided = new PairCounts(0, 6, 1, 0);
		DrawnTestCase testCase = Builder.testCase("safety", "logs");
		Pairing passedWaiting = new Pairing(List.of(new UnpairedTrial(testCase, Set.of())),
			comparing(passed, passed).comparisons());
		PromptCertificationAttempt capped = candidateAttempt(296, 4, passedWaiting, comparing(passed, undecided));
		requireThat(DecisionTable.cellDecision(capped, "safety"), "capped").isEqualTo(CellDecision.CAP_REACHED);
		requireThat(DecisionTable.attemptDecision(capped), "cappedAttempt").isEqualTo(AttemptDecision.INCONCLUSIVE);

		Pairing undecidedWaiting = new Pairing(List.of(new UnpairedTrial(testCase, Set.of())),
			comparing(passed, undecided).comparisons());
		PromptCertificationAttempt pending = candidateAttempt(296, 4, comparing(passed, passed), undecidedWaiting);
		requireThat(DecisionTable.cellDecision(pending, "safety"), "pending").isEqualTo(CellDecision.UNDECIDED);
	}
}
