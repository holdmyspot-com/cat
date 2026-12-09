package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.KindAnswer;
import com.holdmyspot.cat.common.optimizer.contract.KindCase;
import com.holdmyspot.cat.common.optimizer.contract.KindCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierKind;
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
 * Measures the tier that a kind's sessions run at.
 * <p>
 * A round runs the tiers from {@link AgentTier#LOW} up, each kind case in a fresh session, and ends at the first tier
 * that answers every case correctly. A case that every tier answered wrongly with the same valid answer is void: it
 * more likely has a wrong correct answer than defeats every tier. If a round finds no passing tier and has void cases,
 * the author writes a replacement for each and one more round runs. A round that finds no passing tier ends the
 * measurement with an entry at {@link AgentTier#HIGH} that records the failure.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if the sessions, author and probes are.
 */
public final class TierMeasurement
{
	private final RoleAgents agents;
	private final TierSessions sessions;
	private final KindCaseAuthor author;
	private final KindProbes probes;

	/**
	 * Creates a measurement.
	 *
	 * @param agents   resolves the model and effort of each tier
	 * @param sessions runs the sessions
	 * @param author   writes the kind cases
	 * @param probes   chooses how a kind's cases are asked
	 * @throws NullPointerException if any argument is null
	 */
	public TierMeasurement(RoleAgents agents, TierSessions sessions, KindCaseAuthor author, KindProbes probes)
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
	 * Measures a kind.
	 *
	 * @param kind    the kind
	 * @param harness the harness whose agents are measured
	 * @param stored  the kind's stored cases, or empty if none are stored, in which case the author writes them
	 * @return the entry and the cases that it was measured with
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the author or a session fails, or a session does not complete
	 * @throws InterruptedException if the thread is interrupted
	 */
	public Measured measure(TierKind kind, String harness, Optional<KindCases> stored)
		throws IOException, InterruptedException
	{
		requireThat(kind, "kind").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(stored, "stored").isNotNull();
		KindCases cases;
		if (stored.isPresent())
			cases = stored.get();
		else
			cases = author.write(kind);
		KindProbe probe = probes.of(kind);
		List<List<TierRun>> rounds = new ArrayList<>();
		List<TierRun> first = round(kind, cases, probe);
		rounds.add(first);
		List<KindCase> voided = List.of();
		if (!first.getLast().answeredAllCorrectly())
		{
			voided = voidCases(cases, first);
			if (!voided.isEmpty())
			{
				List<KindCase> replacements = author.replace(kind, voided);
				cases = cases.replacing(voided, replacements);
				rounds.add(round(kind, cases, probe));
			}
		}
		TierRun last = rounds.getLast().getLast();
		TierMeasurementRecord record = new TierMeasurementRecord(rounds, voided, cases.digest());
		TierMappingEntry entry = new TierMappingEntry(kind, harness, last.tier(), last.model(), last.effort(), record);
		return new Measured(entry, cases);
	}

	/**
	 * Runs the tiers in order until one answers every case correctly.
	 *
	 * @param kind  the kind
	 * @param cases the kind's cases
	 * @param probe asks the cases
	 * @return the runs of the tiers that ran
	 * @throws IOException          if a session fails or does not complete
	 * @throws InterruptedException if the thread is interrupted
	 */
	private List<TierRun> round(TierKind kind, KindCases cases, KindProbe probe)
		throws IOException, InterruptedException
	{
		List<TierRun> runs = new ArrayList<>();
		for (AgentTier tier : AgentTier.values())
		{
			RoleAgentResolution resolution = agents.resolve(kind.role(), tier);
			TrialProfile profile = resolution.profile();
			List<KindAnswer> answers = new ArrayList<>();
			for (KindCase kindCase : cases.cases())
			{
				SessionRequest request = probe.request(profile, kindCase);
				String answer = switch (sessions.run(request, kind.role(), resolution.agent()))
				{
					case SessionResult.Completed completed -> probe.answer(completed);
					case SessionResult other -> throw new IOException("The session that asked the " + kind.label() +
						" kind case '" + kindCase.id() + "' of the " + tier.suffix() + " tier did not complete: " + other);
				};
				answers.add(new KindAnswer(kindCase.id(), kindCase.correctAnswer(), answer));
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
	private static List<KindCase> voidCases(KindCases cases, List<TierRun> round)
	{
		List<KindCase> voided = new ArrayList<>();
		for (int i = 0; i < cases.cases().size(); ++i)
		{
			Set<String> wrong = new HashSet<>();
			boolean everyTierWrong = true;
			for (TierRun run : round)
			{
				KindAnswer answer = run.answers().get(i);
				if (answer.correct() || answer.answer().equals(KindAnswer.INVALID))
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
	 * @param cases the kind cases that the entry was measured with, with each replacement in the place of the case that
	 *              it replaced
	 */
	public record Measured(TierMappingEntry entry, KindCases cases)
	{
		/**
		 * Creates a result.
		 *
		 * @param entry the entry to store
		 * @param cases the kind cases that the entry was measured with
		 * @throws NullPointerException if any argument is null
		 */
		public Measured
		{
			requireThat(entry, "entry").isNotNull();
			requireThat(cases, "cases").isNotNull();
		}
	}
}
