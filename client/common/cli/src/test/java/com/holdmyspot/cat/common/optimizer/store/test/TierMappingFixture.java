package com.holdmyspot.cat.common.optimizer.store.test;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeAnswer;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierMeasurementRecord;
import com.holdmyspot.cat.common.optimizer.contract.TierRun;
import com.holdmyspot.cat.common.optimizer.port.RoleAgents;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Builds the problem type cases and the tier mapping entries that a measurement would have found, so that a test
 * that is not about measuring a tier starts with a valid entry.
 */
public final class TierMappingFixture
{
	/**
	 * Prevents instantiation.
	 */
	private TierMappingFixture()
	{
	}

	/**
	 * Builds problem type cases whose first half have the problem type as their correct answer and whose second half have
	 * the other answer.
	 *
	 * @param problemType   the problem type
	 * @param count  the number of cases
	 * @param prefix text that each case's identifier starts with
	 * @return the cases
	 */
	public static ProblemTypeCases cases(TierProblemType problemType, int count, String prefix)
	{
		List<ProblemTypeCase> list = new ArrayList<>();
		for (int i = 1; i <= count; ++i)
		{
			String answer = problemType.label();
			if (i > count / 2)
				answer = problemType.otherAnswer();
			list.add(problemTypeCase(problemType, prefix + "case-" + i, answer, "text"));
		}
		return new ProblemTypeCases(problemType, list);
	}

	/**
	 * Builds one problem type case.
	 *
	 * @param problemType    the problem type
	 * @param id      the case's identifier
	 * @param answer  the correct answer
	 * @param content text that each input value holds
	 * @return the case
	 */
	public static ProblemTypeCase problemTypeCase(TierProblemType problemType, String id, String answer, String content)
	{
		Map<String, String> input = new TreeMap<>();
		for (String name : problemType.inputNames())
			input.put(name, content + " of " + name + " in " + id);
		return new ProblemTypeCase(id, answer, input);
	}

	/**
	 * Builds the entry that a measurement that passed at a tier would have stored, with each tier below it answering
	 * the first case wrongly.
	 *
	 * @param harness the harness
	 * @param cases   the cases that the measurement ran
	 * @param tier    the tier that passed
	 * @param agents  resolves the model and effort of each tier
	 * @return the entry
	 * @throws IOException if an agent cannot be resolved
	 */
	public static TierMappingEntry passedEntry(String harness, ProblemTypeCases cases, AgentTier tier, RoleAgents agents)
		throws IOException
	{
		TierProblemType problemType = cases.problemType();
		List<TierRun> runs = new ArrayList<>();
		for (AgentTier candidate : AgentTier.values())
		{
			runs.add(run(problemType, cases, candidate, candidate != tier, agents));
			if (candidate == tier)
				break;
		}
		RoleAgentResolution resolution = agents.resolve(problemType.role(), tier);
		return new TierMappingEntry(problemType, harness, tier, resolution.model(), resolution.effort(),
			new TierMeasurementRecord(List.of(runs), List.of(), cases.digest()));
	}

	/**
	 * Builds the entry that a measurement that passed at a tier would have stored, whose tiers' sessions the harness
	 * reported to run on the given model and effort.
	 *
	 * @param harness        the harness
	 * @param cases          the cases that the measurement ran
	 * @param tier           the tier that passed
	 * @param agents         resolves the model and effort of each tier
	 * @param observedModel  the model that the harness reported, or {@code null} if it reported none
	 * @param observedEffort the effort that the harness reported, or {@code null} if it reported none
	 * @return the entry
	 * @throws IOException if an agent cannot be resolved
	 */
	public static TierMappingEntry observedEntry(String harness, ProblemTypeCases cases, AgentTier tier,
		RoleAgents agents, String observedModel, String observedEffort) throws IOException
	{
		TierMappingEntry entry = passedEntry(harness, cases, tier, agents);
		List<TierRun> runs = new ArrayList<>();
		for (TierRun run : entry.measurement().lastRound())
			runs.add(new TierRun(run.tier(), run.model(), run.effort(), run.answers(), observedModel, observedEffort));
		return new TierMappingEntry(entry.problemType(), harness, tier, entry.model(), entry.effort(),
			new TierMeasurementRecord(List.of(runs), List.of(), cases.digest()));
	}

	/**
	 * Builds the entry that a measurement that found no passing tier would have stored: every tier answers the first
	 * case wrongly.
	 *
	 * @param harness the harness
	 * @param cases   the cases that the measurement ran
	 * @param agents  resolves the model and effort of each tier
	 * @return the entry
	 * @throws IOException if an agent cannot be resolved
	 */
	public static TierMappingEntry noPassEntry(String harness, ProblemTypeCases cases,
		RoleAgents agents) throws IOException
	{
		TierProblemType problemType = cases.problemType();
		List<TierRun> runs = new ArrayList<>();
		for (AgentTier candidate : AgentTier.values())
			runs.add(run(problemType, cases, candidate, true, agents));
		RoleAgentResolution high = agents.resolve(problemType.role(), AgentTier.HIGH);
		return new TierMappingEntry(problemType, harness, AgentTier.HIGH, high.model(), high.effort(),
			new TierMeasurementRecord(List.of(runs), List.of(), cases.digest()));
	}

	/**
	 * Builds the entry that a measurement with a replacement round that still found no passing tier would have stored:
	 * the first case is void and the replacement round replaces it, and in each round every tier answers the first case
	 * wrongly.
	 *
	 * @param harness the harness
	 * @param cases   the cases that the first round ran
	 * @param agents  resolves the model and effort of each tier
	 * @return the entry, whose last round ran the cases that {@link TierMappingEntry#measurement()} digests: the cases
	 *         with the first replaced by a case whose identifier ends with {@code -r1}
	 * @throws IOException if an agent cannot be resolved
	 */
	public static TierMappingEntry noPassAfterReplacementEntry(String harness, ProblemTypeCases cases, RoleAgents agents)
		throws IOException
	{
		TierProblemType problemType = cases.problemType();
		ProblemTypeCase voided = cases.cases().getFirst();
		ProblemTypeCase replacement = problemTypeCase(problemType, voided.id() + "-r1", voided.correctAnswer(),
			"replacement");
		ProblemTypeCases replaced = cases.replacing(List.of(voided), List.of(replacement));
		List<TierRun> first = new ArrayList<>();
		List<TierRun> second = new ArrayList<>();
		for (AgentTier candidate : AgentTier.values())
		{
			first.add(run(problemType, cases, candidate, true, agents));
			second.add(run(problemType, replaced, candidate, true, agents));
		}
		RoleAgentResolution high = agents.resolve(problemType.role(), AgentTier.HIGH);
		return new TierMappingEntry(problemType, harness, AgentTier.HIGH, high.model(), high.effort(),
			new TierMeasurementRecord(List.of(first, second), List.of(voided), replaced.digest()));
	}

	/**
	 * Builds the run of a tier.
	 *
	 * @param problemType   the problem type
	 * @param cases  the cases
	 * @param tier   the tier
	 * @param misses whether the tier answers the first case wrongly
	 * @param agents resolves the model and effort of the tier
	 * @return the run
	 * @throws IOException if the agent cannot be resolved
	 */
	private static TierRun run(TierProblemType problemType, ProblemTypeCases cases, AgentTier tier, boolean misses,
		RoleAgents agents)
		throws IOException
	{
		RoleAgent role = problemType.role();
		RoleAgentResolution resolution = agents.resolve(role, tier);
		List<ProblemTypeAnswer> answers = new ArrayList<>();
		for (int i = 0; i < cases.cases().size(); ++i)
		{
			ProblemTypeCase problemTypeCase = cases.cases().get(i);
			String answer = problemTypeCase.correctAnswer();
			if (misses && i == 0)
			{
				if (answer.equals(problemType.label()))
					answer = problemType.otherAnswer();
				else
					answer = problemType.label();
			}
			answers.add(new ProblemTypeAnswer(problemTypeCase.id(), problemTypeCase.correctAnswer(), answer));
		}
		return new TierRun(tier, resolution.model(), resolution.effort(), answers);
	}
}
