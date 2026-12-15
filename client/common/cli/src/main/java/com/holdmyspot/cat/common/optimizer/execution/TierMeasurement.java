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
import com.holdmyspot.cat.common.optimizer.port.RoleAgents;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Measures the tier that a problem type's sessions run at.
 * <p>
 * A round runs the tiers from {@link AgentTier#LOW} up, each problem type case in a fresh session, and ends at the
 * first tier that answers every case correctly. A case that every tier answered wrongly with the same valid answer is
 * void: it more likely has a wrong correct answer than defeats every tier. If a round finds no passing tier and has
 * void cases, the author writes a replacement for each and one more round runs. A round that finds no passing tier ends
 * the measurement with an entry at {@link AgentTier#HIGH} that records the failure.
 * <p>
 * The sessions of one tier are independent, so a measurement runs them at the same time, up to its limit. Tiers still
 * run in order, and each tier's answers are recorded in the order of the cases whichever session ends first, so the
 * entry does not depend on the limit. When a session fails, no further session starts, the sessions that are running
 * finish, and the measurement reports the failure of the first case in the order of the cases.
 * <p>
 * The measurement records each completed session in its journal, under a key that names the problem type, the round,
 * the tier's model and effort and the case, and asks the journal before it starts a session or the author. A
 * measurement that runs again on the journal of a failed one repeats no session that completed.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if the sessions, author, probes and journal are. Only the sessions
 * run on other threads: the probes and the author are called from the thread that calls {@link #measure}.
 */
public final class TierMeasurement
{
	private final RoleAgents agents;
	private final ProblemTypeCaseAuthor author;
	private final ProblemTypeProbes probes;
	private final TierJournal journal;
	private final TierAsker asker;

	/**
	 * Creates a measurement that runs one session at a time and remembers none of them.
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
		this(agents, sessions, author, probes, TierJournal.none(), 1);
	}

	/**
	 * Creates a measurement that remembers its completed sessions and runs the sessions of a tier at once.
	 *
	 * @param agents   resolves the model and effort of each tier
	 * @param sessions runs the sessions
	 * @param author   writes the problem type cases
	 * @param probes   chooses how a problem type's cases are asked
	 * @param journal  remembers the results of the sessions that completed
	 * @param limit    the most sessions that run at once
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code limit} is not positive
	 */
	public TierMeasurement(RoleAgents agents, TierSessions sessions, ProblemTypeCaseAuthor author,
		ProblemTypeProbes probes, TierJournal journal, int limit)
	{
		requireThat(agents, "agents").isNotNull();
		requireThat(sessions, "sessions").isNotNull();
		requireThat(author, "author").isNotNull();
		requireThat(probes, "probes").isNotNull();
		requireThat(journal, "journal").isNotNull();
		requireThat(limit, "limit").isPositive();
		this.journal = journal;
		this.asker = new TierAsker(sessions, journal, limit);
		this.agents = agents;
		this.author = author;
		this.probes = probes;
	}

	/**
	 * Measures a problem type.
	 *
	 * @param problemType    the problem type
	 * @param harness the harness whose agents are measured
	 * @return the entry and the cases that it was measured with
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the author, a session or the journal fails, or a session does not complete
	 * @throws InterruptedException if the thread is interrupted
	 */
	public Measured measure(TierProblemType problemType, String harness) throws IOException, InterruptedException
	{
		requireThat(problemType, "problemType").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		ProblemTypeCases cases = write(problemType);
		ProblemTypeProbe probe = probes.of(problemType);
		List<List<TierRun>> rounds = new ArrayList<>();
		List<TierRun> first = round(problemType, cases, probe, 1);
		rounds.add(first);
		List<ProblemTypeCase> voided = List.of();
		if (!first.getLast().answeredAllCorrectly())
		{
			voided = voidCases(cases, first);
			if (!voided.isEmpty())
			{
				List<ProblemTypeCase> replacements = replace(problemType, voided);
				cases = cases.replacing(voided, replacements);
				rounds.add(round(problemType, cases, probe, 2));
			}
		}
		TierRun last = rounds.getLast().getLast();
		TierMeasurementRecord record = new TierMeasurementRecord(rounds, voided, cases.digest());
		TierMappingEntry entry = new TierMappingEntry(problemType, harness, last.tier(), last.model(), last.effort(),
			record);
		return new Measured(entry, cases);
	}

	/**
	 * Returns the problem type cases from the journal, or from the author if the journal has none.
	 *
	 * @param problemType the problem type
	 * @return the cases
	 * @throws IOException          if the author or the journal fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	private ProblemTypeCases write(TierProblemType problemType) throws IOException, InterruptedException
	{
		String key = "write|" + problemType.label();
		Optional<List<ProblemTypeCase>> known = journal.cases(key);
		if (known.isPresent())
			return new ProblemTypeCases(problemType, known.get());
		ProblemTypeCases cases = author.write(problemType);
		journal.recordCases(key, cases.cases());
		return cases;
	}

	/**
	 * Returns the replacements of void cases from the journal, or from the author if the journal has none.
	 *
	 * @param problemType the problem type
	 * @param voided      the void cases
	 * @return the replacements, in the order of {@code voided}
	 * @throws IOException          if the author or the journal fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	private List<ProblemTypeCase> replace(TierProblemType problemType, List<ProblemTypeCase> voided)
		throws IOException, InterruptedException
	{
		String key = "replace|" + problemType.label() + "|" + ProblemTypeCases.digest(problemType, voided);
		Optional<List<ProblemTypeCase>> known = journal.cases(key);
		if (known.isPresent())
			return known.get();
		List<ProblemTypeCase> replacements = author.replace(problemType, voided);
		journal.recordCases(key, replacements);
		return replacements;
	}

	/**
	 * Runs the tiers in order until one answers every case correctly.
	 *
	 * @param problemType  the problem type
	 * @param cases the problem type's cases
	 * @param probe asks the cases
	 * @param round the number of the round, which is 1 for the first round and 2 for the replacement round
	 * @return the runs of the tiers that ran
	 * @throws IOException          if a session fails or does not complete
	 * @throws InterruptedException if the thread is interrupted
	 */
	private List<TierRun> round(TierProblemType problemType, ProblemTypeCases cases, ProblemTypeProbe probe, int round)
		throws IOException, InterruptedException
	{
		List<TierRun> runs = new ArrayList<>();
		for (AgentTier tier : AgentTier.values())
		{
			RoleAgentResolution resolution = agents.resolve(problemType.role(), tier);
			List<ProblemTypeCase> list = cases.cases();
			String[] answers = new String[list.size()];
			TierAsker.Observed[] observed = new TierAsker.Observed[answers.length];
			List<TierAsker.Ask> pending = new ArrayList<>();
			for (int i = 0; i < answers.length; ++i)
			{
				ProblemTypeCase problemTypeCase = list.get(i);
				String key = "answer|" + problemType.label() + "|round-" + round + "|" + resolution.model() + "|" +
					resolution.effort() + "|" + ProblemTypeCases.digest(problemType, List.of(problemTypeCase));
				Optional<String> known = journal.answer(key);
				if (known.isPresent())
				{
					answers[i] = known.get();
					observed[i] = new TierAsker.Observed(journal.answer(observedModelKey(key)).orElse(null),
						journal.answer(observedEffortKey(key)).orElse(null));
				}
				else
					pending.add(new TierAsker.Ask(i, key, problemTypeCase,
						probe.request(resolution.profile(), problemTypeCase)));
			}
			asker.ask(problemType, tier, resolution.agent(), probe, pending, answers, observed);
			List<ProblemTypeAnswer> tierAnswers = new ArrayList<>();
			for (int i = 0; i < answers.length; ++i)
			{
				ProblemTypeCase problemTypeCase = list.get(i);
				tierAnswers.add(new ProblemTypeAnswer(problemTypeCase.id(), problemTypeCase.correctAnswer(), answers[i]));
			}
			TierRun run = new TierRun(tier, resolution.model(), resolution.effort(), tierAnswers,
				agreed(problemType, tier, observed, TierAsker.Observed::model, "model"),
				agreed(problemType, tier, observed, TierAsker.Observed::effort, "effort"));
			runs.add(run);
			if (run.answeredAllCorrectly())
				break;
		}
		return runs;
	}

	/**
	 * Returns the journal key under which a session's observed model is kept beside its answer.
	 *
	 * @param answerKey the answer's key
	 * @return the key
	 */
	static String observedModelKey(String answerKey)
	{
		return answerKey + "|observed-model";
	}

	/**
	 * Returns the journal key under which a session's observed effort is kept beside its answer.
	 *
	 * @param answerKey the answer's key
	 * @return the key
	 */
	static String observedEffortKey(String answerKey)
	{
		return answerKey + "|observed-effort";
	}

	/**
	 * Returns the one model or effort that the harness reported for the sessions of a tier.
	 *
	 * @param problemType the problem type
	 * @param tier        the tier
	 * @param observed    what the harness reported for each session, where it reported anything
	 * @param value       reads the model or the effort of an observation
	 * @param what        {@code model} or {@code effort}
	 * @return the value, or {@code null} if no session's events named one
	 * @throws IOException if the sessions' events named more than one value, because no one value describes the tier
	 */
	private static String agreed(TierProblemType problemType, AgentTier tier, TierAsker.Observed[] observed,
		Function<TierAsker.Observed, String> value, String what) throws IOException
	{
		Set<String> values = new TreeSet<>();
		for (TierAsker.Observed each : observed)
		{
			if (each != null && value.apply(each) != null)
				values.add(value.apply(each));
		}
		if (values.size() > 1)
		{
			throw new IOException("The sessions of the " + tier.suffix() + " tier of the " + problemType.label() +
				" problem type reported different values of the " + what + ": " + String.join(", ", values) +
				". A model alias may have moved during the measurement. Measure again.");
		}
		if (values.isEmpty())
			return null;
		return values.iterator().next();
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
