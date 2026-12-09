package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeAnswer;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierMeasurementRecord;
import com.holdmyspot.cat.common.optimizer.contract.TierRun;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.RoleAgents;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Measures the tier that a problem type's sessions run at.
 * <p>
 * A round runs the tiers from {@link AgentTier#LOW} up, each problem type case in a fresh session, and ends at the
 * first tier that answers every case correctly. A case that every tier answered wrongly with the same valid answer is
 * void: it more likely has a wrong correct answer than defeats every tier. If a round finds no passing tier and has
 * void cases, the author writes a replacement for each and one more round runs. A round that finds no passing tier ends
 * the measurement with an entry at {@link AgentTier#HIGH} that records the failure.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if the sessions, author and probes are.
 */
public final class TierMeasurement
{
	private final RoleAgents agents;
	private final TierSessions sessions;
	private final ProblemTypeCaseAuthor author;
	private final ProblemTypeProbes probes;

	/**
	 * Creates a measurement.
	 *
	 * @param agents   resolves the model and effort of each tier
	 * @param sessions runs the sessions
	 * @param author   writes the problem type cases
	 * @param probes   chooses how a problem type's cases are asked
	 * @throws NullPointerException if any argument is null
	 */
	public TierMeasurement(RoleAgents agents, TierSessions sessions, ProblemTypeCaseAuthor author,
		ProblemTypeProbes probes)
	{
		requireThat(agents, "agents").isNotNull();
		requireThat(sessions, "sessions").isNotNull();
		requireThat(author, "author").isNotNull();
		requireThat(probes, "probes").isNotNull();
		this.agents = agents;
		this.sessions = sessions;
		this.author = author;
		this.probes = probes;
	}

	/**
	 * Measures a problem type.
	 *
	 * @param problemType    the problem type
	 * @param harness the harness whose agents are measured
	 * @param stored  the problem type's stored cases, or empty if none are stored, in which case the author writes them
	 * @return the entry and the cases that it was measured with
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the author or a session fails, or a session does not complete
	 * @throws InterruptedException if the thread is interrupted
	 */
	public Measured measure(TierProblemType problemType, String harness, Optional<ProblemTypeCases> stored)
		throws IOException, InterruptedException
	{
		requireThat(problemType, "problemType").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(stored, "stored").isNotNull();
		ProblemTypeCases cases;
		if (stored.isPresent())
			cases = stored.get();
		else
			cases = author.write(problemType);
		ProblemTypeProbe probe = probes.of(problemType);
		List<List<TierRun>> rounds = new ArrayList<>();
		List<TierRun> first = round(problemType, cases, probe);
		rounds.add(first);
		List<ProblemTypeCase> voided = List.of();
		if (!first.getLast().answeredAllCorrectly())
		{
			voided = voidCases(cases, first);
			if (!voided.isEmpty())
			{
				List<ProblemTypeCase> replacements = author.replace(problemType, voided);
				cases = cases.replacing(voided, replacements);
				rounds.add(round(problemType, cases, probe));
			}
		}
		TierRun last = rounds.getLast().getLast();
		TierMeasurementRecord record = new TierMeasurementRecord(rounds, voided, cases.digest());
		TierMappingEntry entry = new TierMappingEntry(problemType, harness, last.tier(), last.model(), last.effort(),
			record);
		return new Measured(entry, cases);
	}

	/**
	 * Runs the tiers in order until one answers every case correctly.
	 *
	 * @param problemType  the problem type
	 * @param cases the problem type's cases
	 * @param probe asks the cases
	 * @return the runs of the tiers that ran
	 * @throws IOException          if a session fails or does not complete
	 * @throws InterruptedException if the thread is interrupted
	 */
	private List<TierRun> round(TierProblemType problemType, ProblemTypeCases cases, ProblemTypeProbe probe)
		throws IOException, InterruptedException
	{
		List<TierRun> runs = new ArrayList<>();
		for (AgentTier tier : AgentTier.values())
		{
			RoleAgentResolution resolution = agents.resolve(problemType.role(), tier);
			TrialProfile profile = resolution.profile();
			List<ProblemTypeAnswer> answers = new ArrayList<>();
			for (ProblemTypeCase problemTypeCase : cases.cases())
			{
				SessionRequest request = probe.request(profile, problemTypeCase);
				String answer = switch (sessions.run(request, problemType.role(), resolution.agent()))
				{
					case SessionResult.Completed completed -> probe.answer(completed);
					case SessionResult other -> throw new IOException("The session that asked the " + problemType.label() +
						" problem type case '" + problemTypeCase.id() + "' of the " + tier.suffix() + " tier did not complete: " +
						other);
				};
				answers.add(new ProblemTypeAnswer(problemTypeCase.id(), problemTypeCase.correctAnswer(), answer));
			}
			TierRun run = new TierRun(tier, resolution.model(), resolution.effort(), answers);
			runs.add(run);
			if (run.answeredAllCorrectly())
				break;
		}
		return runs;
	}

	/**
	 * Returns the cases that every tier answered wrongly with the same answer. A case that a session answered with an
	 * invalid response is never void, because an invalid response says nothing about the case.
	 *
	 * @param cases the cases
	 * @param round the runs of a round that found no passing tier, which holds every tier
	 * @return the void cases, in the order of {@code cases}
	 */
	private static List<ProblemTypeCase> voidCases(ProblemTypeCases cases, List<TierRun> round)
	{
		List<ProblemTypeCase> voided = new ArrayList<>();
		for (int i = 0; i < cases.cases().size(); ++i)
		{
			Set<String> wrong = new HashSet<>();
			boolean everyTierWrong = true;
			for (TierRun run : round)
			{
				ProblemTypeAnswer answer = run.answers().get(i);
				if (answer.correct() || answer.answer().equals(ProblemTypeAnswer.INVALID))
				{
					everyTierWrong = false;
					break;
				}
				wrong.add(answer.answer());
			}
			if (everyTierWrong && round.size() == AgentTier.values().length && wrong.size() == 1)
				voided.add(cases.cases().get(i));
		}
		return voided;
	}

	/**
	 * The result of a measurement.
	 *
	 * @param entry the entry to store
	 * @param cases the problem type cases that the entry was measured with, with each replacement in the place of the
	 *              case that it replaced
	 */
	public record Measured(TierMappingEntry entry, ProblemTypeCases cases)
	{
		/**
		 * Creates a result.
		 *
		 * @param entry the entry to store
		 * @param cases the problem type cases that the entry was measured with
		 * @throws NullPointerException if any argument is null
		 */
		public Measured
		{
			requireThat(entry, "entry").isNotNull();
			requireThat(cases, "cases").isNotNull();
		}
	}
}
