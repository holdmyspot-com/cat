package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Admission;
import com.holdmyspot.cat.common.optimizer.campaign.Allocation;
import com.holdmyspot.cat.common.optimizer.campaign.AllocationRule;
import com.holdmyspot.cat.common.optimizer.campaign.AttemptResult;
import com.holdmyspot.cat.common.optimizer.campaign.AttemptSelection;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.CellCounts;
import com.holdmyspot.cat.common.optimizer.campaign.DiagnosticRerun;
import com.holdmyspot.cat.common.optimizer.campaign.EditOrContinue;
import com.holdmyspot.cat.common.optimizer.campaign.Failure;
import com.holdmyspot.cat.common.optimizer.campaign.TestCaseOutcomes;
import com.holdmyspot.cat.common.optimizer.campaign.Minimality;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.Promotion;
import com.holdmyspot.cat.common.optimizer.campaign.PromotionReplay;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.RaceDecision;
import com.holdmyspot.cat.common.optimizer.campaign.Round;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.Generator;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileDelta;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.secrets.TrialAdoptionSecrets;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.ArrayList;

import org.testng.annotations.Test;
import java.util.List;

/**
 * Tests the number of prompt author attempts and selection of a weak round's winner.
 */
public final class AttemptSelectionTest
{
	/**
	 * Creates the test.
	 */
	public AttemptSelectionTest()
	{
	}

	/**
	 * A weak round selects no winner until every contender's required streak extension is adopted.
	 */
	// Requirement: R-D3
	@Test
	public void winnerWaitsForStreakExtensions()
	{
		DrawnTestCase testCase = Builder.targeted("safety", "logs");
		Failure failure = new Failure(testCase, "representative failure", List.of(), null, List.of(
			new DiagnosticRerun(Verdict.PASS, "pass"), new DiagnosticRerun(Verdict.FAIL, "fail"),
			new DiagnosticRerun(Verdict.FAIL, "fail")), List.of(), Builder.FILES);
		Campaign campaign = new Builder().confirmed().working(1).failure(failure).
			round(new Round(Map.of("safety", 0), true, Map.of(), List.of())).build();
		for (int attempt = 1; attempt <= 3; ++attempt)
			campaign = TransitionSteps.submit(campaign, "safety", Builder.snapshot("attempt" + attempt), List.of());
		for (int attempt = 1; attempt <= 3; ++attempt)
		{
			for (int completed = 0; completed < 2; ++completed)
				campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, attempt,
					Builder.snapshot("attempt" + attempt), testCase, Verdict.PASS);
		}
		requireThat(campaign.development().promptAuthor(), "pendingWinner").isNull();
		requireThat(campaign.outcome(), "pendingOutcome").isNull();
		for (int attempt = 1; attempt <= 3; ++attempt)
			campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, attempt,
				Builder.snapshot("attempt" + attempt), testCase, Verdict.PASS);
		requireThat(campaign.development().race().racers().size(), "racerCount").isEqualTo(3);
		requireThat(campaign.development().race().winner(), "winner").isNull();
	}

	/**
	 * Verifies that two rejected attempts do not complete a round whose working candidate is weak.
	 */
	@Test
	public void weakRoundReceivesThreeAttempts()
	{
		// Requirement: R-D12
		Campaign campaign = new Builder().confirmed().working(1).build();
		campaign = TransitionSteps.adopt(campaign, Purpose.DEVELOPMENT, "safety", Verdict.FAIL);
		campaign = TransitionSteps.adopt(campaign, Purpose.DIAGNOSTIC, campaign.development().series(),
			campaign.development().working().snapshot(), campaign.development().diagnosis().pending().getFirst(),
			Verdict.FAIL);
		Sha256 working = campaign.development().working().snapshot();
		for (int attempt = 0; attempt < 2; ++attempt)
			campaign = TransitionSteps.submit(campaign, "safety", working, List.of());
		requireThat(campaign.outcome(), "roundOutcome").isNull();
		requireThat(campaign.development().round().nextCell().orElseThrow(), "thirdAttempt").isEqualTo("safety");
	}

	/**
	 * Verifies that every cell above the threshold keeps the sequential two-attempt policy: two attempts complete the
	 * round.
	 */
	@Test
	public void strongRoundKeepsSequentialAttempts()
	{
		// Requirement: R-D12
		Campaign campaign = new Builder().confirmed().working(1).development("safety", 60, 1).
			development("formatting", 100, 0).round(TrialAdoptionSecrets.getTrialAdoptionAccess().failingRound(
				Map.of("safety", Builder.counts(60, 1), "formatting", Builder.counts(100, 0)),
				ContractFixtures.contract().cells(), null)).build();
		for (int attempt = 0; attempt < 2; ++attempt)
			campaign = TransitionSteps.submit(campaign, "safety",
				campaign.development().working().snapshot(), List.of());
		requireThat(campaign.development().round(), "endedRound").isNull();
	}

	/**
	 * Verifies that an unsampled development cell in an addressed test makes the round weak.
	 */
	@Test
	public void cellWithoutOutcomeMakesRoundWeak()
	{
		// Requirement: R-D12
		// Requirement: R-E19
		Contract contract = ContractFixtures.twoCellContract();
		Map<String, CellCounts> counts = Map.of(ContractFixtures.SMALL_CELL, Builder.counts(100, 1));
		// A prompt certification failure makes the big cell a development cell
		DrawnTestCase promptCertificationFailure = new Generator(contract).draw(ContractFixtures.BIG_CELL,
			DrawStream.create(DrawStream.Kind.DEVELOPMENT, 1));
		Round round = TrialAdoptionSecrets.getTrialAdoptionAccess().failingRound(counts, contract.cells(), null);
		requireThat(round.weak(), "weak").isTrue();
		Campaign campaign = new Builder().confirmed(contract, 1).working(1).
			development(ContractFixtures.SMALL_CELL, 100, 1).round(round).promptCertificationAttempt(1).
			failure(promptCertificationFailure).outcome(Outcome.INCONCLUSIVE).build();
		for (int attempt = 0; attempt < 2; ++attempt)
			campaign = TransitionSteps.submit(campaign,
				ContractFixtures.SMALL_CELL, campaign.development().working().snapshot(), List.of());
		requireThat(campaign.outcome(), "roundOutcome").isNull();
	}

	/**
	 * Verifies that the weak test covers only the addressed test's development cells: an empty cell of the test
	 * that is not a development cell does not make the round weak.
	 */
	@Test
	public void emptyNonDevelopmentCellIsNotWeak()
	{
		// Requirement: R-E19
		// Requirement: R-D12
		Campaign campaign = new Builder().confirmed(ContractFixtures.twoCellContract(), 1).working(1).
			development(ContractFixtures.SMALL_CELL, 100, 0).development("safety", 100, 0).build();
		campaign = TransitionSteps.adopt(campaign, Purpose.DEVELOPMENT, ContractFixtures.SMALL_CELL, Verdict.FAIL);
		DrawnTestCase failure = campaign.development().diagnosis().pending().getFirst();
		campaign = TransitionSteps.adopt(campaign, Purpose.DIAGNOSTIC, campaign.development().series(),
			campaign.development().working().snapshot(), failure, Verdict.FAIL);
		Round round = campaign.development().round();
		requireThat(round.attempts().keySet(), "addressed").containsExactly(List.of(ContractFixtures.SMALL_CELL));
		requireThat(round.weak(), "weak").isFalse();
	}

	/**
	 * Verifies that the accepted contender with more passing replays wins: every contender fixes {@code cache}, and only
	 * the second also fixes {@code tmp}.
	 */
	// Requirement: R-D3
	@Test
	public void mostPassingReplaysWins()
	{
		// Requirement: R-D12
		Campaign campaign = contenders(List.of(1, 1, 1), List.of("cache", "tmp"));
		for (int attempt = 3; attempt >= 1; --attempt)
		{
			Sha256 snapshot = Builder.snapshot("attempt" + attempt);
			Verdict tmp = Verdict.FAIL;
			if (attempt == 2)
				tmp = Verdict.PASS;
			for (int replay = 0; replay < Promotion.STARTING_TRIGGERING_REPLAYS; ++replay)
			{
				campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, attempt, snapshot,
					Builder.targeted("safety", "cache"), Verdict.PASS);
			}
			for (int replay = 0; replay < Promotion.STARTING_TRIGGERING_REPLAYS; ++replay)
			{
				campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, attempt, snapshot,
					Builder.targeted("safety", "tmp"), tmp);
			}
			campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, attempt, snapshot,
				Builder.targeted("safety", "logs"), Verdict.PASS);
		}
		requireThat(campaign.development().promptAuthor().number(), "winner").isEqualTo(2);
	}

	/**
	 * A partial fix wins when it passes more of its own promotion replays, excluding reference replays.
	 */
	// Requirement: R-D3
	@Test
	public void partialFixWithMorePassingReplaysWins()
	{
		DrawnTestCase logs = Builder.targeted("safety", "logs");
		DrawnTestCase cache = Builder.targeted("safety", "cache");
		DrawnTestCase tmp = Builder.targeted("safety", "tmp");
		List<PromptAuthorAttempt> attempts = new ArrayList<>();
		for (int number = 1; number <= 2; ++number)
		{
			Sha256 snapshot = Builder.snapshot("attempt" + number);
			List<PromotionReplay> replays = new ArrayList<>();
			for (DrawnTestCase testCase : List.of(logs, cache, tmp))
			{
				Verdict verdict = Verdict.FAIL;
				if (testCase.equals(logs) || number == 2 && testCase.equals(cache))
					verdict = Verdict.PASS;
				for (int replay = 0; replay < Promotion.STARTING_TRIGGERING_REPLAYS; ++replay)
					replays.add(new PromotionReplay(PromotionReplay.Role.TRIGGERING, testCase,
						new TrialKey(Purpose.PROMOTION, number, snapshot, "safety", replays.size() + 1), verdict));
			}
			replays.add(new PromotionReplay(PromotionReplay.Role.REGRESSION, Builder.targeted("formatting", "formal"),
				new TrialKey(Purpose.PROMOTION, number, snapshot, "formatting", 1), Verdict.PASS));
			replays.add(new PromotionReplay(PromotionReplay.Role.WORKING_REFERENCE, Builder.targeted("formatting", "formal"),
				new TrialKey(Purpose.PROMOTION, number, Builder.snapshot("working"), "formatting", 2), Verdict.PASS));
			attempts.add(new PromptAuthorAttempt(number, "safety", snapshot, replays, Minimality.start(List.of(),
				snapshot)));
		}
		List<TestCaseOutcomes> workingOutcomes = List.of(new TestCaseOutcomes(logs, 0, 4),
			new TestCaseOutcomes(cache, 0, 4), new TestCaseOutcomes(tmp, 0, 4));
		for (PromptAuthorAttempt attempt : attempts)
		{
			requireThat(Promotion.decide(attempt, Builder.snapshot("working"), List.of(), workingOutcomes),
				"accepted").isEqualTo(Promotion.Decision.PROMOTE);
		}
		requireThat(AttemptSelection.select(attempts).orElseThrow().number(), "winner").isEqualTo(2);
		requireThat(AttemptSelection.passingReplays(attempts.getLast().replays()), "ownPasses").isEqualTo(5L);
		requireThat(AttemptSelection.plannedReplays(attempts.getLast().replays()), "ownReplays").isEqualTo(7L);
	}

	/**
	 * A weak round's winner is ranked without paired replays: the first attempt fixes one triggering test case, fails its
	 * regression replay and passes 15 paired replays, so it has more passing replays of its own only because of its
	 * paired replays; the second fixes both triggering test cases and passes its regression replay, and wins. The status
	 * still counts every replay the first attempt ran.
	 */
	// Requirement: R-D12
	@Test
	public void pairedReplaysDoNotRankWinner()
	{
		DrawnTestCase logs = Builder.targeted("safety", "logs");
		DrawnTestCase cache = Builder.targeted("safety", "cache");
		DrawnTestCase formal = Builder.targeted("formatting", "formal");
		List<DiagnosticRerun> failed = List.of(new DiagnosticRerun(Verdict.FAIL, "fail"),
			new DiagnosticRerun(Verdict.FAIL, "fail"), new DiagnosticRerun(Verdict.FAIL, "fail"));
		Campaign campaign = new Builder().confirmed().working(1).
			development("safety", 0, EditOrContinue.failureLimit(Contract.DEFAULT_MINIMUM_PASS_RATE) + 1).
			failure(new Failure(logs, "failure", List.of(), null, failed, List.of(), Builder.FILES)).
			failure(new Failure(cache, "failure", List.of(), null, failed, List.of(), Builder.FILES)).
			regression(formal, Verdict.PASS).round(new Round(Map.of("safety", 0), true, Map.of(), List.of())).build();
		for (int number = 1; number <= 3; ++number)
			campaign = TransitionSteps.submit(campaign, "safety", Builder.snapshot("attempt" + number), List.of());
		Sha256 working = campaign.development().working().snapshot();

		Sha256 rerun = Builder.snapshot("attempt1");
		for (int replay = 0; replay < Promotion.STARTING_TRIGGERING_REPLAYS; ++replay)
			campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, 1, rerun, logs, Verdict.PASS);
		for (int replay = 0; replay < Promotion.STARTING_TRIGGERING_REPLAYS; ++replay)
			campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, 1, rerun, cache, Verdict.FAIL);
		campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, 1, rerun, formal, Verdict.FAIL);
		for (int pair = 0; pair < Promotion.MAXIMUM_PAIRED_REPLAYS; ++pair)
		{
			campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, 1, rerun, formal, Verdict.PASS);
			campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, 1, working, formal, Verdict.PASS);
		}

		Sha256 firstPass = Builder.snapshot("attempt2");
		for (DrawnTestCase testCase : List.of(logs, cache))
		{
			for (int replay = 0; replay < Promotion.STARTING_TRIGGERING_REPLAYS; ++replay)
				campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, 2, firstPass, testCase, Verdict.PASS);
		}
		campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, 2, firstPass, formal, Verdict.PASS);

		campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, 3, Builder.snapshot("attempt3"), logs,
			Verdict.FAIL);
		campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, 3, Builder.snapshot("attempt3"), cache,
			Verdict.FAIL);

		List<AttemptResult> retained = campaign.optimization().attempts();
		AttemptResult reran = retained.stream().filter(result -> result.number() == 1).findFirst().orElseThrow();
		requireThat(reran.accepted(), "rerunAccepted").isTrue();
		requireThat(reran.passingReplays(), "statusPassingReplays").isEqualTo(2L + Promotion.MAXIMUM_PAIRED_REPLAYS);
		requireThat(campaign.development().promptAuthor().number(), "winner").isEqualTo(2);
	}

	/**
	 * Verifies that equally successful contenders are ranked by fewer added and removed lines.
	 */
	// Requirement: R-D3
	@Test
	public void fewerChangedLinesBreaksTie()
	{
		// Requirement: R-D12
		Campaign campaign = selection(List.of(3, 1, 2), List.of(Verdict.PASS, Verdict.PASS, Verdict.PASS));
		requireThat(campaign.development().race().racers().size(), "racerCount").isEqualTo(3);
		requireThat(campaign.development().race().winner(), "winner").isNull();
		Map<Integer, Integer> changedLinesByAttempt = new HashMap<>();
		for (RaceDecision.Racer racer : campaign.development().race().racers())
			changedLinesByAttempt.put(racer.attempt(), racer.changedLines());
		requireThat(changedLinesByAttempt, "changedLinesByAttempt").isEqualTo(Map.of(1, 6, 2, 2, 3, 4));

		campaign = finishTiedRace(campaign);
		requireThat(campaign.development().race().winner(), "winner").isEqualTo(2);
		requireThat(campaign.development().promptAuthor().number(), "promptAuthor").isEqualTo(2);
	}

	/**
	 * Verifies that the earlier attempt wins when passing replays and changed lines tie.
	 */
	// Requirement: R-D3
	@Test
	public void earlierAttemptBreaksTie()
	{
		// Requirement: R-D12
		Campaign campaign = selection(List.of(1, 1, 1), List.of(Verdict.PASS, Verdict.PASS, Verdict.PASS));
		requireThat(campaign.development().race().racers().size(), "racerCount").isEqualTo(3);
		requireThat(campaign.development().race().winner(), "winner").isNull();
		Map<Integer, Integer> changedLinesByAttempt = new HashMap<>();
		for (RaceDecision.Racer racer : campaign.development().race().racers())
			changedLinesByAttempt.put(racer.attempt(), racer.changedLines());
		requireThat(changedLinesByAttempt, "changedLinesByAttempt").isEqualTo(Map.of(1, 2, 2, 2, 3, 2));

		campaign = finishTiedRace(campaign);
		requireThat(campaign.development().race().winner(), "winner").isEqualTo(1);
		requireThat(campaign.development().promptAuthor().number(), "promptAuthor").isEqualTo(1);
	}

	/**
	 * Verifies that an attempt's passing replays exclude the working candidate's reference replays, which measure the
	 * working candidate rather than the attempt.
	 */
	@Test
	public void referenceReplaysDoNotCountForAttempt()
	{
		// Requirement: R-D12
		Sha256 snapshot = Builder.snapshot("attempt1");
		PromptAuthorAttempt attempt = new PromptAuthorAttempt(1, "safety", snapshot, List.of(
			new PromotionReplay(PromotionReplay.Role.TRIGGERING, Builder.targeted("safety", "cache"),
				new TrialKey(Purpose.PROMOTION, 1, snapshot, "safety", 1), Verdict.PASS),
			new PromotionReplay(PromotionReplay.Role.WORKING_REFERENCE, Builder.targeted("safety", "logs"),
				new TrialKey(Purpose.PROMOTION, 1, snapshot, "safety", 2), Verdict.PASS)),
			Minimality.start(List.of(), snapshot));
		requireThat(AttemptSelection.passingReplays(attempt.replays()), "passingReplays").isEqualTo(1L);
	}

	/**
	 * Verifies that no accepted attempt means no winner, and that the round ends only once it is complete.
	 */
	// Requirement: R-D3
	@Test
	public void noAcceptedAttemptHasNoWinner()
	{
		// Requirement: R-D12
		Campaign campaign = contenders(List.of(1, 1, 1));
		for (int attempt = 1; attempt <= 3; ++attempt)
		{
			// The first failure rejects the contender and cancels its queued runs
			campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, attempt,
				Builder.snapshot("attempt" + attempt), Builder.targeted("safety", "cache"), Verdict.FAIL);
			if (attempt < 3)
				requireThat(campaign.development().round(), "incompleteRound").isNotNull();
		}
		requireThat(campaign.development().promptAuthor(), "winner").isNull();
		requireThat(campaign.development().round(), "completedRound").isNull();
		requireThat(campaign.development().working().number(), "working").isEqualTo(1);
	}

	/**
	 * Verifies that a missing outcome in an unaddressed test does not trigger concurrent attempts.
	 */
	@Test
	public void unaddressedEmptyCellIsNotWeak()
	{
		// Requirement: R-D12
		Round round = TrialAdoptionSecrets.getTrialAdoptionAccess().failingRound(Map.of("safety", Builder.counts(60, 1)),
			ContractFixtures.contract().cells(), null);
		requireThat(round.weak(), "weak").isFalse();
		requireThat(round.maxAttempts(), "attempts").isEqualTo(2);
	}

	/**
	 * Verifies that failures in two development cells of one test receive three attempts for the test.
	 */
	@Test
	public void failingProfilesShareThreeAttempts()
	{
		// Requirement: R-D12
		Round round = TrialAdoptionSecrets.getTrialAdoptionAccess().
			failingRound(Map.of(ContractFixtures.BIG_CELL, Builder.counts(0, 1),
			ContractFixtures.SMALL_CELL, Builder.counts(100, 1)), ContractFixtures.twoCellContract().cells(), null);
		requireThat(round.attempts().keySet(), "addressedCells").containsExactly(List.of(ContractFixtures.BIG_CELL));
		requireThat(round.maxAttempts(), "attemptsPerCell").isEqualTo(3);
	}

	/**
	 * Creates a weak round with three edited contenders that address {@code cache} and one previously failing
	 * regression test case.
	 *
	 * @param sizes the number of changed source lines in each contender
	 * @return the campaign awaiting promotion trials
	 */
	private static Campaign contenders(List<Integer> sizes)
	{
		return contenders(sizes, List.of("cache"));
	}

	/**
	 * Creates a weak round with three edited contenders and one previously failing regression test case.
	 *
	 * @param sizes the number of changed source lines in each contender
	 * @param targets the {@code safety} targets that the working candidate failed, which trigger the contenders
	 * @return the campaign awaiting promotion trials
	 */
	private static Campaign contenders(List<Integer> sizes, List<String> targets)
	{
		Campaign campaign = new Builder().confirmed().working(1).build();
		campaign = TransitionSteps.adopt(campaign, Purpose.DEVELOPMENT, "safety", Verdict.FAIL);
		DrawnTestCase failure = campaign.development().diagnosis().pending().getFirst();
		campaign = TransitionSteps.adopt(campaign, Purpose.DIAGNOSTIC, campaign.development().series(),
			campaign.development().working().snapshot(), failure, Verdict.FAIL);
		Builder builder = new Builder().confirmed().working(1).development("safety", 0, 1);
		for (String target : targets)
		{
			builder.failure(new Failure(Builder.targeted("safety", target), "failure", List.of(), null, List.of(
				new DiagnosticRerun(Verdict.FAIL, "fail"), new DiagnosticRerun(Verdict.FAIL, "fail"),
				new DiagnosticRerun(Verdict.FAIL, "fail")), List.of(), Builder.FILES));
		}
		campaign = builder.regression(Builder.targeted("safety", "logs"), Verdict.FAIL).
			round(campaign.development().round()).build();
		for (int index = 0; index < sizes.size(); ++index)
		{
			String original = "old\n".repeat(sizes.get(index));
			String edited = "new\n".repeat(sizes.get(index));
			campaign = TransitionSteps.submit(campaign, "safety",
				Builder.snapshot("attempt" + (index + 1)), List.of(new FileDelta(Path.of("CLAUDE.md"),
					new FileContent(original.getBytes(UTF_8)), new FileContent(edited.getBytes(UTF_8)),
					PosixFilePermissions.fromString("rw-r--r--"))));
		}
		return campaign;
	}

	/**
	 * Completes all contenders in reverse order, supplying their regression outcomes.
	 *
	 * @param sizes the number of changed source lines
	 * @param regressions each contender's regression outcome
	 * @return the campaign with its selected winner awaiting minimality
	 */
	private static Campaign selection(List<Integer> sizes, List<Verdict> regressions)
	{
		Campaign campaign = contenders(sizes);
		for (int attempt = 3; attempt >= 1; --attempt)
		{
			Sha256 snapshot = Builder.snapshot("attempt" + attempt);
			for (int replay = 0; replay < Promotion.STARTING_TRIGGERING_REPLAYS; ++replay)
				campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, attempt, snapshot,
					Builder.targeted("safety", "cache"), Verdict.PASS);
			campaign = TransitionSteps.adopt(campaign, Purpose.PROMOTION, attempt, snapshot,
				Builder.targeted("safety", "logs"), regressions.get(attempt - 1));
		}
		return campaign;
	}

	/**
	 * Completes a tied campaign race at the per-cell sample cap using actual race admissions and transitions.
	 *
	 * @param campaign the campaign awaiting race outcomes
	 * @return the campaign after race adoption
	 */
	private static Campaign finishTiedRace(Campaign campaign)
	{
		List<String> cells = campaign.development().race().cells();
		List<RaceDecision.Racer> racers = campaign.development().race().racers();
		for (int draw = 0; draw < RaceDecision.CELL_LIMIT; ++draw)
		{
			for (String cell : cells)
			{
				for (RaceDecision.Racer racer : racers)
				{
					Admission.Assign admission = new Admission.Assign(Purpose.RACE, racer.attempt(),
						Builder.snapshot("attempt" + racer.attempt()), cell, null,
						new Allocation(AllocationRule.RACER, campaign.evidenceRevision(), Instant.EPOCH));
					campaign = Transitions.apply(campaign, new CampaignEvent.Assign(admission));
					campaign = TransitionSteps.run(campaign, TransitionSteps.last(campaign), Verdict.PASS);
				}
			}
		}
		return campaign;
	}
}
