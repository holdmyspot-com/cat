package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageLog;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.ResolvedModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Finds the tier agents whose sessions ran on another model or effort than the one that the bundled tier mapping
 * recorded.
 * <p>
 * An agent definition names its model by an alias, such as {@code haiku}, that the harness resolves to a concrete
 * model. A harness update can move the alias, which no digest of the definition shows. The bundled mapping records
 * the model and effort that each tier agent resolved to when its tiers were measured, and each session records what
 * its harness reported, so the two can be compared from records that already exist, without a model call.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class ModelDrift
{
	/**
	 * Prevents instantiation.
	 */
	private ModelDrift()
	{
	}

	/**
	 * Describes the tier agents whose sessions ran on another model or effort than the bundled mapping recorded.
	 * <p>
	 * A session is compared only if it is of the mapping's harness, names one of the tier agents that the mapping
	 * recorded a model for, and its harness reported a model. The effort is compared only if both the mapping and the
	 * harness gave one, because a harness can report none.
	 *
	 * @param bundled  the tier mapping that CAT bundles for the harness
	 * @param sessions the session usage records of a campaign
	 * @return the notice, or empty if every compared session ran on the recorded model and effort, or none could be
	 *   compared
	 * @throws NullPointerException if any argument is null, or {@code sessions} contains null
	 */
	public static Optional<String> notice(BundledTierMapping bundled, List<SessionUsageRecord> sessions)
	{
		requireThat(bundled, "bundled").isNotNull();
		requireThat(sessions, "sessions").isNotNull();
		if (bundled.models().isEmpty())
			return Optional.empty();
		SessionUsageLog log = SessionUsageLog.EMPTY;
		for (SessionUsageRecord record : sessions)
			log = log.with(record);
		Map<String, Comparison> byAgent = new TreeMap<>();
		for (SessionUsageRecord record : log.records())
		{
			if (!record.harness().commandName().equals(bundled.harness()) || record.agent() == null ||
				record.observedModel() == null)
			{
				continue;
			}
			ResolvedModel recorded = recorded(bundled, record.agent());
			if (recorded == null)
				continue;
			byAgent.computeIfAbsent(record.agent(), _ -> new Comparison(recorded)).add(record);
		}
		List<String> moved = new ArrayList<>();
		for (Map.Entry<String, Comparison> entry : byAgent.entrySet())
		{
			Optional<String> description = entry.getValue().describe(entry.getKey());
			description.ifPresent(moved::add);
		}
		if (moved.isEmpty())
			return Optional.empty();
		return Optional.of("The sessions of tier agents of " + bundled.harness() + " ran on a different model or " +
			"effort than the one that the bundled tiers were measured on: " + String.join("; ", moved) + ". The " +
			"harness moved what an agent's model alias resolves to, so the bundled tiers may no longer suit the " +
			"model that it runs on now.");
	}

	/**
	 * Returns the model that the mapping recorded for a tier agent.
	 *
	 * @param bundled the mapping
	 * @param agent   the agent's name
	 * @return the recorded model, or {@code null} if the agent is not a tier agent or the mapping recorded none
	 */
	private static ResolvedModel recorded(BundledTierMapping bundled, String agent)
	{
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isEmpty())
				continue;
			for (AgentTier tier : AgentTier.values())
			{
				if (role.agentName(tier).equals(agent))
					return bundled.models().get(agent);
			}
		}
		return null;
	}

	/**
	 * The sessions of one tier agent compared with its recorded model.
	 */
	private static final class Comparison
	{
		private final ResolvedModel recorded;
		private int sessions;
		private int otherModel;
		private int otherEffort;
		private final SortedSet<String> models = new TreeSet<>();
		private final SortedSet<String> efforts = new TreeSet<>();

		/**
		 * Creates a comparison.
		 *
		 * @param recorded the model and effort that the mapping recorded for the agent
		 */
		private Comparison(ResolvedModel recorded)
		{
			this.recorded = recorded;
		}

		/**
		 * Compares a session.
		 *
		 * @param record the session's record, whose model was reported
		 */
		private void add(SessionUsageRecord record)
		{
			++sessions;
			if (!record.observedModel().equals(recorded.model()))
			{
				++otherModel;
				models.add(record.observedModel());
			}
			String effort = record.observedEffort();
			if (effort != null && recorded.effort() != null && !effort.equals(recorded.effort()))
			{
				++otherEffort;
				efforts.add(effort);
			}
		}

		/**
		 * Describes how the agent's sessions differ from the recorded model.
		 *
		 * @param agent the agent's name
		 * @return the description, or empty if no session differs
		 */
		private Optional<String> describe(String agent)
		{
			List<String> parts = new ArrayList<>();
			if (otherModel > 0)
			{
				parts.add("on " + String.join(", ", models) + " in " + count(otherModel) + " (recorded " +
					recorded.model() + ")");
			}
			if (otherEffort > 0)
			{
				parts.add("at effort " + String.join(", ", efforts) + " in " + count(otherEffort) +
					" (recorded effort " + recorded.effort() + ")");
			}
			if (parts.isEmpty())
				return Optional.empty();
			return Optional.of(agent + " ran " + String.join(" and ", parts));
		}

		/**
		 * Returns how many of the agent's compared sessions a count is.
		 *
		 * @param count the count
		 * @return the text, such as {@code 2 of 3 sessions}
		 */
		private String count(int count)
		{
			String noun = "sessions";
			if (sessions == 1)
				noun = "session";
			return count + " of " + sessions + " " + noun;
		}
	}
}
