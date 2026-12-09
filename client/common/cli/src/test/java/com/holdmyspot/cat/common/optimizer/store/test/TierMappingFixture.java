package com.holdmyspot.cat.common.optimizer.store.test;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.KindAnswer;
import com.holdmyspot.cat.common.optimizer.contract.KindCase;
import com.holdmyspot.cat.common.optimizer.contract.KindCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierKind;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierMeasurementRecord;
import com.holdmyspot.cat.common.optimizer.contract.TierRun;
import com.holdmyspot.cat.common.optimizer.port.RoleAgents;
import com.holdmyspot.cat.common.optimizer.store.TierMapping;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Builds the kind cases and the tier mapping entries that tests store, so that a test that is not about measuring a
 * tier starts with a valid entry for every kind.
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
	 * Builds kind cases whose first half have the kind as their correct answer and whose second half have the other
	 * answer.
	 *
	 * @param kind   the kind
	 * @param count  the number of cases
	 * @param prefix text that each case's identifier starts with
	 * @return the cases
	 */
	public static KindCases cases(TierKind kind, int count, String prefix)
	{
		List<KindCase> list = new ArrayList<>();
		for (int i = 1; i <= count; ++i)
		{
			String answer = kind.label();
			if (i > count / 2)
				answer = kind.otherAnswer();
			list.add(kindCase(kind, prefix + "case-" + i, answer, "text"));
		}
		return new KindCases(kind, list);
	}

	/**
	 * Builds one kind case.
	 *
	 * @param kind    the kind
	 * @param id      the case's identifier
	 * @param answer  the correct answer
	 * @param content text that each input value holds
	 * @return the case
	 */
	public static KindCase kindCase(TierKind kind, String id, String answer, String content)
	{
		Map<String, String> input = new TreeMap<>();
		for (String name : kind.inputNames())
			input.put(name, content + " of " + name + " in " + id);
		return new KindCase(id, answer, input);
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
	public static TierMappingEntry passedEntry(String harness, KindCases cases, AgentTier tier, RoleAgents agents)
		throws IOException
	{
		TierKind kind = cases.kind();
		List<TierRun> runs = new ArrayList<>();
		for (AgentTier candidate : AgentTier.values())
		{
			runs.add(run(kind, cases, candidate, candidate != tier, agents));
			if (candidate == tier)
				break;
		}
		RoleAgentResolution resolution = agents.resolve(kind.role(), tier);
		return new TierMappingEntry(kind, harness, tier, resolution.model(), resolution.effort(),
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
	public static TierMappingEntry noPassEntry(String harness, KindCases cases, RoleAgents agents) throws IOException
	{
		TierKind kind = cases.kind();
		List<TierRun> runs = new ArrayList<>();
		for (AgentTier candidate : AgentTier.values())
			runs.add(run(kind, cases, candidate, true, agents));
		RoleAgentResolution high = agents.resolve(kind.role(), AgentTier.HIGH);
		return new TierMappingEntry(kind, harness, AgentTier.HIGH, high.model(), high.effort(),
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
	public static TierMappingEntry noPassAfterReplacementEntry(String harness, KindCases cases, RoleAgents agents)
		throws IOException
	{
		TierKind kind = cases.kind();
		KindCase voided = cases.cases().getFirst();
		KindCase replacement = kindCase(kind, voided.id() + "-r1", voided.correctAnswer(), "replacement");
		KindCases replaced = cases.replacing(List.of(voided), List.of(replacement));
		List<TierRun> first = new ArrayList<>();
		List<TierRun> second = new ArrayList<>();
		for (AgentTier candidate : AgentTier.values())
		{
			first.add(run(kind, cases, candidate, true, agents));
			second.add(run(kind, replaced, candidate, true, agents));
		}
		RoleAgentResolution high = agents.resolve(kind.role(), AgentTier.HIGH);
		return new TierMappingEntry(kind, harness, AgentTier.HIGH, high.model(), high.effort(),
			new TierMeasurementRecord(List.of(first, second), List.of(voided), replaced.digest()));
	}

	/**
	 * Stores, for every kind, cases and a passed entry at the default tier of the kind's role.
	 *
	 * @param mapping the tier mapping
	 * @param harness the harness
	 * @param agents  resolves the model and effort of each tier
	 * @throws IOException if the mapping cannot be written or an agent cannot be resolved
	 */
	public static void seed(TierMapping mapping, String harness, RoleAgents agents) throws IOException
	{
		for (TierKind kind : TierKind.values())
		{
			AgentTier tier = kind.role().defaultTier().orElseThrow();
			seed(mapping, harness, agents, kind, tier);
		}
	}

	/**
	 * Stores cases and a passed entry for one kind.
	 *
	 * @param mapping the tier mapping
	 * @param harness the harness
	 * @param agents  resolves the model and effort of each tier
	 * @param kind    the kind
	 * @param tier    the tier that the entry names
	 * @throws IOException if the mapping cannot be written or an agent cannot be resolved
	 */
	public static void seed(TierMapping mapping, String harness, RoleAgents agents, TierKind kind, AgentTier tier)
		throws IOException
	{
		KindCases cases = mapping.readCases(kind).orElseGet(() -> cases(kind, KindCases.MINIMUM, ""));
		mapping.writeCases(cases);
		mapping.writeEntry(passedEntry(harness, cases, tier, agents));
	}

	/**
	 * Builds the run of a tier.
	 *
	 * @param kind   the kind
	 * @param cases  the cases
	 * @param tier   the tier
	 * @param misses whether the tier answers the first case wrongly
	 * @param agents resolves the model and effort of the tier
	 * @return the run
	 * @throws IOException if the agent cannot be resolved
	 */
	private static TierRun run(TierKind kind, KindCases cases, AgentTier tier, boolean misses, RoleAgents agents)
		throws IOException
	{
		RoleAgent role = kind.role();
		RoleAgentResolution resolution = agents.resolve(role, tier);
		List<KindAnswer> answers = new ArrayList<>();
		for (int i = 0; i < cases.cases().size(); ++i)
		{
			KindCase kindCase = cases.cases().get(i);
			String answer = kindCase.correctAnswer();
			if (misses && i == 0)
			{
				if (answer.equals(kind.label()))
					answer = kind.otherAnswer();
				else
					answer = kind.label();
			}
			answers.add(new KindAnswer(kindCase.id(), kindCase.correctAnswer(), answer));
		}
		return new TierRun(tier, resolution.model(), resolution.effort(), answers);
	}
}
