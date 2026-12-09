package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageLog;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * The tiers of the multi-tier roles that no problem type maps to, each a candidate to merge into the tier below it.
 * <p>
 * A tier is mapped when the tier mapping that CAT bundles for the harness gives it to a problem type of the role. A
 * problem type that the bundled mapping lacks runs at {@link AgentTier#HIGH} and so maps it, but only for a role that
 * the bundled mapping has some entry for. The lowest tier is never a candidate, because no tier is below it. A role
 * that the bundled mapping has no entry for has no candidate for that harness, and a role with one agent and no tiers
 * has none at all.
 * <p>
 * The report compares no stored answers of two tiers, because a measurement stops at the first tier that answers every
 * problem type case correctly and never runs a higher tier for comparison. It only recommends: it merges no tiers and
 * changes no tier mapping.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param candidates the tiers that no problem type maps to, in the order of the roles, then the harnesses, then the
 *     tiers
 */
public record TierMergeReport(List<Candidate> candidates)
{
	/**
	 * A tier that no problem type maps to, with the tokens of the sessions that ran at it.
	 * <p>
	 * <b>Thread Safety:</b> This class is immutable and thread-safe.
	 *
	 * @param role the multi-tier role
	 * @param harness the harness
	 * @param tier the tier that no problem type maps to
	 * @param below the tier below it, which it could merge into
	 * @param counted the sessions at the tier that have token counts
	 * @param input the input tokens, including cached ones, of those sessions
	 * @param output the output tokens, including reasoning ones, of those sessions
	 */
	public record Candidate(RoleAgent role, Harness harness, AgentTier tier, AgentTier below, int counted, long input,
		long output)
	{
		/**
		 * Creates a candidate.
		 *
		 * @param role the multi-tier role
		 * @param harness the harness
		 * @param tier the tier that no problem type maps to
		 * @param below the tier below it
		 * @param counted the sessions at the tier that have token counts
		 * @param input the input tokens of those sessions
		 * @param output the output tokens of those sessions
		 * @throws NullPointerException if any argument is null
		 * @throws IllegalArgumentException if the role has no tiers, the lower tier is not directly below the tier, or
		 *   a count is negative
		 */
		public Candidate
		{
			requireThat(role, "role").isNotNull();
			requireThat(harness, "harness").isNotNull();
			requireThat(tier, "tier").isNotNull();
			requireThat(below, "below").isNotNull();
			requireThat(role.defaultTier().isPresent(), "role.hasTiers").withContext(role, "role").isTrue();
			requireThat(below.ordinal() + 1, "belowPlusOne").isEqualTo(tier.ordinal(), "tierOrdinal");
			requireThat(counted, "counted").isNotNegative();
			requireThat(input, "input").isNotNegative();
			requireThat(output, "output").isNotNegative();
		}

		/**
		 * Returns the mean input tokens per session that has token counts.
		 *
		 * @return the mean, or empty if no session at the tier has token counts
		 */
		public OptionalDouble meanInput()
		{
			if (counted == 0)
				return OptionalDouble.empty();
			return OptionalDouble.of((double) input / counted);
		}

		/**
		 * Returns the mean output tokens per session that has token counts.
		 *
		 * @return the mean, or empty if no session at the tier has token counts
		 */
		public OptionalDouble meanOutput()
		{
			if (counted == 0)
				return OptionalDouble.empty();
			return OptionalDouble.of((double) output / counted);
		}

		/**
		 * Returns the role as the report names it.
		 *
		 * @return the lower-case name with spaces
		 */
		public String roleLabel()
		{
			return role.label();
		}
	}

	/**
	 * Creates a report.
	 *
	 * @param candidates the tiers that no problem type maps to
	 * @throws NullPointerException if {@code candidates} is null
	 */
	public TierMergeReport
	{
		requireThat(candidates, "candidates").isNotNull();
		candidates = List.copyOf(candidates);
	}

	/**
	 * Builds the report of a campaign.
	 *
	 * @param bundled the tier that the bundled tier mapping of each harness gives to the problem types that it has an
	 *   entry for
	 * @param records every session usage record of the campaign, in the order in which they were written. A session
	 *   counts once for each harness session ID, as in {@link TokenUsageProfile}.
	 * @return the report
	 * @throws NullPointerException if an argument is null or contains null
	 */
	public static TierMergeReport of(Map<Harness, Map<TierProblemType, AgentTier>> bundled,
		List<SessionUsageRecord> records)
	{
		requireThat(bundled, "bundled").isNotNull();
		requireThat(records, "records").isNotNull();
		Map<RoleAgent, Map<Harness, Set<AgentTier>>> mapped = new EnumMap<>(RoleAgent.class);
		for (Map.Entry<Harness, Map<TierProblemType, AgentTier>> harnessTiers : bundled.entrySet())
		{
			Harness harness = harnessTiers.getKey();
			Map<TierProblemType, AgentTier> tiers = harnessTiers.getValue();
			for (RoleAgent role : RoleAgent.values())
			{
				if (role.defaultTier().isEmpty())
					continue;
				List<TierProblemType> problemTypes = TierProblemType.of(role);
				if (problemTypes.stream().noneMatch(tiers::containsKey))
					continue;
				Set<AgentTier> roleTiers = mapped.computeIfAbsent(role, _ -> new EnumMap<>(Harness.class)).
					computeIfAbsent(harness, _ -> EnumSet.noneOf(AgentTier.class));
				for (TierProblemType problemType : problemTypes)
					roleTiers.add(tiers.getOrDefault(problemType, AgentTier.HIGH));
			}
		}
		SessionUsageLog log = SessionUsageLog.EMPTY;
		for (SessionUsageRecord record : records)
			log = log.with(record);
		Map<String, AgentTier> tierOfAgent = new HashMap<>();
		for (RoleAgent role : mapped.keySet())
		{
			for (AgentTier tier : AgentTier.values())
				tierOfAgent.put(role.agentName(tier), tier);
		}

		List<Candidate> candidates = new ArrayList<>();
		for (RoleAgent role : RoleAgent.values())
		{
			Map<Harness, Set<AgentTier>> byHarness = mapped.get(role);
			if (byHarness == null)
				continue;
			for (Harness harness : Harness.values())
			{
				Set<AgentTier> tiers = byHarness.get(harness);
				if (tiers == null)
					continue;
				for (AgentTier tier : AgentTier.values())
				{
					if (tier == AgentTier.LOW || tiers.contains(tier))
						continue;
					int counted = 0;
					long input = 0;
					long output = 0;
					String agent = role.agentName(tier);
					for (SessionUsageRecord record : log.records())
					{
						TokenUsage usage = record.usage();
						if (record.harness() != harness || !agent.equals(record.agent()) || usage == null)
							continue;
						++counted;
						input += usage.input();
						output += usage.output();
					}
					candidates.add(new Candidate(role, harness, tier, AgentTier.values()[tier.ordinal() - 1], counted,
						input, output));
				}
			}
		}
		return new TierMergeReport(candidates);
	}

	/**
	 * Renders the report as text.
	 *
	 * @return the lines, or none if no tier is a candidate
	 */
	public List<String> render()
	{
		if (candidates.isEmpty())
			return List.of();
		List<String> lines = new ArrayList<>();
		lines.add("Tier merge candidates, a recommendation only: no tier is merged and no tier mapping changes. A " +
			"candidate is a tier that no problem type maps to in the bundled tier mapping:");
		for (Candidate candidate : candidates)
		{
			String subject = candidate.roleLabel() + " on " + candidate.harness().commandName() + ": " +
				candidate.tier().suffix() + " is a candidate to merge into " + candidate.below().suffix();
			OptionalDouble meanInput = candidate.meanInput();
			if (meanInput.isEmpty())
			{
				lines.add("  " + subject + "; it has no session with token counts, so it has no mean");
				continue;
			}
			String noun = "sessions";
			if (candidate.counted() == 1)
				noun = "session";
			lines.add("  " + subject + "; mean input " + meanInput.getAsDouble() + " and mean output " +
				candidate.meanOutput().getAsDouble() + " tokens per session over " + candidate.counted() + " " + noun +
				" with token counts");
		}
		return lines;
	}
}
