package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeAnswer;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierRun;
import com.holdmyspot.cat.common.optimizer.execution.TierMeasurement.Measured;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappingGenerator;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.testng.annotations.Test;

/**
 * Tests how a problem type's tier is measured: the tiers that run, the cases that void, the replacement round and what
 * an entry that found no passing tier records.
 */
public final class TierMeasurementTest
{
	private static final TierProblemType PROBLEM_TYPE = TierProblemType.ACTION_DECIDABLE_BY_TOOL;

	/**
	 * Creates the test.
	 */
	public TierMeasurementTest()
	{
	}

	/**
	 * A tier that answers a case wrongly is passed over: the cheapest tier that answers every case correctly is
	 * saved, and the tiers above it do not run.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void cheapestCorrectTierWins() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));
			rig.wrong(PROBLEM_TYPE, AgentTier.LOW, "case-1");

			TierMappingEntry entry = rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS).entry();

			requireThat(entry.tier(), "tier").isEqualTo(AgentTier.MEDIUM);
			requireThat(entry.passed(), "passed").isTrue();
			requireThat(entry.model(), "model").isEqualTo(TierRig.model(AgentTier.MEDIUM));
			requireThat(rig.sessionsAt(AgentTier.LOW), "lowSessions").isEqualTo(6L);
			requireThat(rig.sessionsAt(AgentTier.MEDIUM), "mediumSessions").isEqualTo(6L);
			requireThat(rig.sessionsAt(AgentTier.HIGH), "highSessions").isEqualTo(0L);
		}
	}

	/**
	 * The run of the tier that decided the entry records the model and the effort that the harness reported for its
	 * sessions, apart from the model and effort that the tier's agent names, because an alias resolves to a concrete
	 * model that only the harness's events show.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void runRecordsTheObservedModel() throws IOException, InterruptedException
	{
		// Requirement: R-I197
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));
			rig.wrong(PROBLEM_TYPE, AgentTier.LOW, "case-1").observed(AgentTier.LOW, "concrete-low").
				observed(AgentTier.MEDIUM, "concrete-medium");

			TierMappingEntry entry = rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS).entry();

			List<TierRun> runs = entry.measurement().lastRound();
			requireThat(runs.size(), "runs").isEqualTo(2);
			requireThat(runs.get(0).observedModel(), "lowObserved").isEqualTo("concrete-low");
			requireThat(runs.get(1).observedModel(), "mediumObserved").isEqualTo("concrete-medium");
			requireThat(runs.get(1).observedEffort(), "mediumEffort").isEqualTo(TierRig.effort(AgentTier.MEDIUM));
			requireThat(entry.model(), "configuredModel").isEqualTo(TierRig.model(AgentTier.MEDIUM));
		}
	}

	/**
	 * A tier whose sessions' harness events name no model records none, and the measurement still finds its tier.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void unobservedTierRecordsNoModel() throws IOException, InterruptedException
	{
		// Requirement: R-I197
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));
			rig.unobserved(AgentTier.LOW);

			TierMappingEntry entry = rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS).entry();

			requireThat(entry.tier(), "tier").isEqualTo(AgentTier.LOW);
			requireThat(entry.measurement().lastRound().getLast().observedModel(), "observedModel").isNull();
			requireThat(entry.measurement().lastRound().getLast().observedEffort(), "observedEffort").isNull();
		}
	}

	/**
	 * Sessions of one tier that report different models, which is what a moved alias looks like when it moves during the
	 * measurement, fail the measurement, because no one model describes the tier.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void sessionsOnDifferentModelsFail() throws IOException
	{
		// Requirement: R-I197
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));
			rig.movedAfter(3);

			IOException thrown = expectThrows(IOException.class, () ->
				rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS));

			requireThat(thrown.getMessage(), "message").contains("low").contains(TierRig.model(AgentTier.LOW)).
				contains(TierRig.model(AgentTier.LOW) + "-moved");
		}
	}

	/**
	 * Each session of a measurement is run for the problem type's role under the agent of the tier that it measures, so
	 * that its usage record names them.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void sessionsNameTheirRoleAndTierAgent() throws IOException, InterruptedException
	{
		// Requirement: R-E17
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));
			rig.wrong(PROBLEM_TYPE, AgentTier.LOW, "case-1");

			rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS);

			requireThat(rig.roles.stream().distinct().toList(), "roles").isEqualTo(List.of(PROBLEM_TYPE.role()));
			List<String> expected = new ArrayList<>();
			for (int i = 0; i < 6; ++i)
				expected.add(PROBLEM_TYPE.role().agentName(AgentTier.LOW));
			for (int i = 0; i < 6; ++i)
				expected.add(PROBLEM_TYPE.role().agentName(AgentTier.MEDIUM));
			requireThat(rig.agentNames, "agents").isEqualTo(expected);
		}
	}

	/**
	 * A tier that answers every case correctly on the first try ends the measurement: neither of the tiers above
	 * it runs.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void lowestTierPassingEndsMeasurement() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));

			TierMappingEntry entry = rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS).entry();

			requireThat(entry.tier(), "tier").isEqualTo(AgentTier.LOW);
			requireThat(rig.sessionsAt(AgentTier.MEDIUM), "mediumSessions").isEqualTo(0L);
			requireThat(rig.sessionsAt(AgentTier.HIGH), "highSessions").isEqualTo(0L);
			requireThat(rig.replaced, "replaced").isEmpty();
		}
	}

	/**
	 * The record holds each measured tier's model and effort and each answer beside the correct one, and every case
	 * runs in a fresh session of its own.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void recordHoldsModelEffortAndAnswers() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));
			rig.wrong(PROBLEM_TYPE, AgentTier.LOW, "case-2");

			TierMappingEntry entry = rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS).entry();

			List<TierRun> runs = entry.measurement().lastRound();
			requireThat(runs.size(), "runs").isEqualTo(2);
			TierRun low = runs.getFirst();
			requireThat(low.tier(), "lowTier").isEqualTo(AgentTier.LOW);
			requireThat(low.model(), "lowModel").isEqualTo(TierRig.model(AgentTier.LOW));
			requireThat(low.effort(), "lowEffort").isEqualTo(TierRig.effort(AgentTier.LOW));
			requireThat(low.answers().size(), "lowAnswers").isEqualTo(6);
			ProblemTypeAnswer wrong = low.answers().get(1);
			requireThat(wrong.caseId(), "wrongCase").isEqualTo("case-2");
			requireThat(wrong.correctAnswer(), "correct").isEqualTo(PROBLEM_TYPE.label());
			requireThat(wrong.answer(), "answer").isEqualTo(PROBLEM_TYPE.otherAnswer());
			requireThat(low.correctCount(), "lowCorrect").isEqualTo(5);
			requireThat(runs.getLast().answeredAllCorrectly(), "mediumCorrect").isTrue();
			requireThat(rig.sessions.size(), "sessions").isEqualTo(12);
			requireThat(rig.sessions.stream().map(request -> request.turns().getFirst()).distinct().count(),
				"distinctTurns").isEqualTo(6L);
		}
	}

	/**
	 * Every measurement of a problem type runs exactly one author session that writes its cases, and none reuses cases
	 * from an earlier measurement.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void authorRunsOncePerMeasurement() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));

			Measured measured = rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS);
			requireThat(rig.written, "writtenFirst").isEqualTo(List.of(PROBLEM_TYPE));
			requireThat(measured.cases(), "cases").isEqualTo(rig.casesOf(PROBLEM_TYPE));

			rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS);

			requireThat(rig.written, "written").isEqualTo(List.of(PROBLEM_TYPE, PROBLEM_TYPE));
		}
	}

	/**
	 * A case is void when all three tiers answered it wrongly with the same answer. A case that the tiers answered
	 * wrongly with different answers, or that no tier answered validly, is not void.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void voidCaseIsWrongAtEveryTierWithOneAnswer() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));
			for (AgentTier tier : AgentTier.values())
			{
				rig.wrong(PROBLEM_TYPE, tier, "case-1");
				rig.answer(PROBLEM_TYPE, TierRig.model(tier), "case-2", ProblemTypeAnswer.INVALID);
				rig.wrong(PROBLEM_TYPE, tier, "case-4");
			}
			rig.answer(PROBLEM_TYPE, TierRig.model(AgentTier.LOW), "case-5", "other");
			rig.answer(PROBLEM_TYPE, TierRig.model(AgentTier.MEDIUM), "case-5", PROBLEM_TYPE.label());
			rig.answer(PROBLEM_TYPE, TierRig.model(AgentTier.HIGH), "case-5", "other");
			rig.answer(PROBLEM_TYPE, TierRig.model(AgentTier.LOW), "case-6", PROBLEM_TYPE.label());
			rig.answer(PROBLEM_TYPE, TierRig.model(AgentTier.MEDIUM), "case-6", PROBLEM_TYPE.label());
			rig.answer(PROBLEM_TYPE, TierRig.model(AgentTier.HIGH), "case-6", PROBLEM_TYPE.otherAnswer());

			rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS);

			requireThat(rig.replaced.size(), "replacementRounds").isEqualTo(1);
			List<String> voided = rig.replaced.getFirst().stream().map(ProblemTypeCase::id).toList();
			requireThat(voided, "voided").isEqualTo(List.of("case-1", "case-4"));
		}
	}

	/**
	 * Exactly one replacement round runs: the author receives the voided cases and nothing about any tier's answers,
	 * writes a replacement with the same correct answer for each, and the measurement runs once more with the
	 * replacements in the voided cases' places. A tier that passes then is saved with the voided cases.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void replacementRoundCanPass() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));
			for (AgentTier tier : AgentTier.values())
				rig.wrong(PROBLEM_TYPE, tier, "case-1");

			Measured measured = rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS);

			requireThat(rig.replaced.size(), "replacementRounds").isEqualTo(1);
			TierMappingEntry entry = measured.entry();
			requireThat(entry.passed(), "passed").isTrue();
			requireThat(entry.tier(), "tier").isEqualTo(AgentTier.LOW);
			requireThat(entry.measurement().rounds().size(), "rounds").isEqualTo(2);
			requireThat(entry.measurement().rounds().getFirst().size(), "firstRound").isEqualTo(3);
			requireThat(entry.measurement().voidedCases().stream().map(ProblemTypeCase::id).toList(), "voided").
				isEqualTo(List.of("case-1"));
			List<String> ids = measured.cases().cases().stream().map(ProblemTypeCase::id).toList();
			requireThat(ids.getFirst(), "replacement").isEqualTo("case-1-r1");
			requireThat(ids.contains("case-1"), "keepsVoided").isFalse();
			requireThat(measured.cases().cases().getFirst().correctAnswer(), "correctAnswer").
				isEqualTo(rig.casesOf(PROBLEM_TYPE).cases().getFirst().correctAnswer());
			requireThat(entry.measurement().casesDigest(), "digest").isEqualTo(measured.cases().digest());
		}
	}

	/**
	 * A problem type that no tier answers correctly after its one replacement round is saved at {@code high} with no pass
	 * and the voided cases, even when a lower tier scored better than {@code high}.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void noPassAfterReplacementSavesHigh() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));
			for (AgentTier tier : AgentTier.values())
				rig.wrong(PROBLEM_TYPE, tier, "case-1");
			rig.wrong(PROBLEM_TYPE, AgentTier.HIGH, "case-2");
			rig.wrong(PROBLEM_TYPE, AgentTier.HIGH, "case-3");
			rig.answer(PROBLEM_TYPE, TierRig.model(AgentTier.LOW), "case-1-r1", PROBLEM_TYPE.otherAnswer());
			rig.answer(PROBLEM_TYPE, TierRig.model(AgentTier.MEDIUM), "case-1-r1", PROBLEM_TYPE.otherAnswer());
			rig.answer(PROBLEM_TYPE, TierRig.model(AgentTier.HIGH), "case-1-r1", PROBLEM_TYPE.otherAnswer());

			TierMappingEntry entry = rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS).entry();

			requireThat(rig.replaced.size(), "replacementRounds").isEqualTo(1);
			requireThat(entry.passed(), "passed").isFalse();
			requireThat(entry.tier(), "tier").isEqualTo(AgentTier.HIGH);
			requireThat(entry.measurement().rounds().size(), "rounds").isEqualTo(2);
			requireThat(entry.measurement().voidedCases().size(), "voided").isEqualTo(1);
			requireThat(entry.measurement().lastRound().size(), "tiersRun").isEqualTo(3);
		}
	}

	/**
	 * When a replacement round also finds no passing tier, the notice names the counts and the failed cases of the last
	 * round, which ran the replacement, and nothing of the first round, whose void case the replacement replaced.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void noPassNoticeCoversTheLastRound() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));
			for (AgentTier tier : AgentTier.values())
				rig.wrong(PROBLEM_TYPE, tier, "case-1");
			rig.wrong(PROBLEM_TYPE, AgentTier.HIGH, "case-2");
			for (AgentTier tier : AgentTier.values())
				rig.answer(PROBLEM_TYPE, TierRig.model(tier), "case-1-r1", PROBLEM_TYPE.otherAnswer());

			TierMappingEntry entry = rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS).entry();

			requireThat(entry.measurement().rounds().size(), "rounds").isEqualTo(2);
			String notice = BundledTierMappingGenerator.noPassNotice(entry);
			requireThat(notice, "notice").contains("low 5 of 6 (wrong: case-1-r1)").
				contains("medium 5 of 6 (wrong: case-1-r1)").contains("high 4 of 6 (wrong: case-1-r1, case-2)").
				doesNotContain("(wrong: case-1)").doesNotContain("wrong: case-1, ");
		}
	}

	/**
	 * A problem type with no void case has no replacement round: when no tier answers every case correctly it is saved at
	 * {@code high} with no pass, and not at the tier that scored best.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void noPassWithoutVoidCaseSavesHigh() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));
			rig.wrong(PROBLEM_TYPE, AgentTier.LOW, "case-1");
			rig.wrong(PROBLEM_TYPE, AgentTier.LOW, "case-2");
			rig.wrong(PROBLEM_TYPE, AgentTier.MEDIUM, "case-3");
			rig.wrong(PROBLEM_TYPE, AgentTier.HIGH, "case-1");
			rig.wrong(PROBLEM_TYPE, AgentTier.HIGH, "case-2");
			rig.wrong(PROBLEM_TYPE, AgentTier.HIGH, "case-3");

			TierMappingEntry entry = rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS).entry();

			requireThat(rig.replaced, "replaced").isEmpty();
			requireThat(entry.passed(), "passed").isFalse();
			requireThat(entry.tier(), "tier").isEqualTo(AgentTier.HIGH);
			requireThat(entry.measurement().voidedCases(), "voided").isEmpty();
			requireThat(entry.measurement().rounds().size(), "rounds").isEqualTo(1);
			requireThat(entry.model(), "model").isEqualTo(TierRig.model(AgentTier.HIGH));
		}
	}

	/**
	 * The report names the problem type that found no passing tier and each tier's number of correct answers, and the
	 * problem type's sessions run at {@code high}.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the measurement is interrupted
	 */
	@Test
	public void reportNamesProblemTypeAndCounts() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("tier-measurement")));
			rig.wrong(PROBLEM_TYPE, AgentTier.LOW, "case-1");
			rig.wrong(PROBLEM_TYPE, AgentTier.LOW, "case-2");
			rig.wrong(PROBLEM_TYPE, AgentTier.MEDIUM, "case-3");
			rig.wrong(PROBLEM_TYPE, AgentTier.HIGH, "case-1");
			rig.wrong(PROBLEM_TYPE, AgentTier.HIGH, "case-2");
			rig.wrong(PROBLEM_TYPE, AgentTier.HIGH, "case-3");
			TierMappingEntry entry = rig.measurement().measure(PROBLEM_TYPE, TierRig.HARNESS).entry();

			requireThat(entry.tier(), "tier").isEqualTo(AgentTier.HIGH);
			String notice = BundledTierMappingGenerator.noPassNotice(entry);

			requireThat(notice, "notice").contains(PROBLEM_TYPE.label()).contains("low 4 of 6").contains("medium 5 of 6").
				contains("high 3 of 6").contains("case-1");
		}
	}
}
