package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.execution.ModelDrift;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.ResolvedModel;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.testng.annotations.Test;

/**
 * Tests the comparison of the model that each tier agent's sessions ran on with the model that the bundled tier mapping
 * recorded, which is how a harness that moved a model alias is noticed without a model call.
 */
public final class ModelDriftTest
{
	private static final String LOW_AGENT = RoleAgent.ASSERTION_LINTER.agentName(AgentTier.LOW);
	private static final String MEDIUM_AGENT = RoleAgent.ASSERTION_LINTER.agentName(AgentTier.MEDIUM);

	/**
	 * Creates the test.
	 */
	public ModelDriftTest()
	{
	}

	/**
	 * Builds a mapping of the Claude harness that gives every assertion linter problem type the low tier and records
	 * the models of the given tier agents.
	 *
	 * @param models the recorded model of each tier agent, by agent name
	 * @return the mapping
	 */
	private static BundledTierMapping mapping(Map<String, ResolvedModel> models)
	{
		Map<TierProblemType, AgentTier> tiers = new EnumMap<>(TierProblemType.class);
		for (TierProblemType problemType : TierProblemType.of(RoleAgent.ASSERTION_LINTER))
			tiers.put(problemType, AgentTier.LOW);
		Map<String, Sha256> definitions = new TreeMap<>();
		for (AgentTier tier : AgentTier.values())
		{
			String name = RoleAgent.ASSERTION_LINTER.agentName(tier);
			definitions.put(name, Sha256.of(name.getBytes(StandardCharsets.UTF_8)));
		}
		Map<RoleAgent, Sha256> prompts = new EnumMap<>(RoleAgent.class);
		prompts.put(RoleAgent.ASSERTION_LINTER, Sha256.of("prompt".getBytes(StandardCharsets.UTF_8)));
		return new BundledTierMapping("claude", tiers, definitions, prompts, models);
	}

	/**
	 * Builds the record of a session that ended.
	 *
	 * @param harness  the harness that ran the session
	 * @param agent    the session's agent, or {@code null}
	 * @param id       the harness session ID
	 * @param model    the model that the session was observed to run on, or {@code null}
	 * @param effort   the effort that the session was observed to run at, or {@code null}
	 * @return the record
	 */
	private static SessionUsageRecord session(Harness harness, String agent, String id, String model, String effort)
	{
		return new SessionUsageRecord(harness, OptimizationStage.DEVELOPMENT, "evaluator", agent, id, "haiku", "low",
			new TokenUsage(10, 0, 5, 0)).withObservedModel(model, effort);
	}

	/**
	 * Sessions that ran on the recorded model get no notice.
	 */
	@Test
	public void recordedModelGetsNoNotice()
	{
		// Requirement: R-I197
		BundledTierMapping bundled = mapping(Map.of(LOW_AGENT, new ResolvedModel("claude-haiku-4-5", "low")));

		Optional<String> notice = ModelDrift.notice(bundled, List.of(
			session(Harness.CLAUDE, LOW_AGENT, "s1", "claude-haiku-4-5", "low"),
			session(Harness.CLAUDE, LOW_AGENT, "s2", "claude-haiku-4-5", null)));

		requireThat(notice, "notice").isEqualTo(Optional.empty());
	}

	/**
	 * A session that ran on another model than the one that the tier was measured on gets a notice that names the agent,
	 * both models and how many sessions ran on the other one.
	 */
	@Test
	public void movedModelGetsNotice()
	{
		// Requirement: R-I197
		BundledTierMapping bundled = mapping(Map.of(LOW_AGENT, new ResolvedModel("claude-haiku-4-5", "low")));

		Optional<String> notice = ModelDrift.notice(bundled, List.of(
			session(Harness.CLAUDE, LOW_AGENT, "s1", "claude-haiku-5-5", "low"),
			session(Harness.CLAUDE, LOW_AGENT, "s2", "claude-haiku-5-5", "low"),
			session(Harness.CLAUDE, LOW_AGENT, "s3", "claude-haiku-4-5", "low")));

		requireThat(notice.isPresent(), "present").isTrue();
		requireThat(notice.get(), "notice").contains(LOW_AGENT).contains("claude-haiku-5-5").
			contains("claude-haiku-4-5").contains("2 of 3 sessions").contains("no longer suit");
	}

	/**
	 * A session that ran at another effort than the one that the tier was measured at gets a notice, and a session
	 * whose harness reported no effort is not compared on it.
	 */
	@Test
	public void movedEffortGetsNotice()
	{
		// Requirement: R-I197
		BundledTierMapping bundled = mapping(Map.of(LOW_AGENT, new ResolvedModel("claude-haiku-4-5", "low")));

		Optional<String> notice = ModelDrift.notice(bundled, List.of(
			session(Harness.CLAUDE, LOW_AGENT, "s1", "claude-haiku-4-5", "high"),
			session(Harness.CLAUDE, LOW_AGENT, "s2", "claude-haiku-4-5", null)));

		requireThat(notice.isPresent(), "present").isTrue();
		requireThat(notice.get(), "notice").contains(LOW_AGENT).contains("effort").contains("high").contains("low");
	}

	/**
	 * A recorded effort that the harness does not report, or a session that reports an effort for a tier that recorded
	 * none, is not a difference.
	 */
	@Test
	public void unreportedEffortIsNotADifference()
	{
		// Requirement: R-I197
		BundledTierMapping bundled = mapping(Map.of(LOW_AGENT, new ResolvedModel("claude-haiku-4-5", null),
			MEDIUM_AGENT, new ResolvedModel("claude-sonnet-5", "medium")));

		Optional<String> notice = ModelDrift.notice(bundled, List.of(
			session(Harness.CLAUDE, LOW_AGENT, "s1", "claude-haiku-4-5", "low"),
			session(Harness.CLAUDE, MEDIUM_AGENT, "s2", "claude-sonnet-5", null)));

		requireThat(notice, "notice").isEqualTo(Optional.empty());
	}

	/**
	 * Each agent that moved is named once, in the order of its name, and an agent that did not move is not named.
	 */
	@Test
	public void eachMovedAgentIsNamedOnce()
	{
		// Requirement: R-I197
		BundledTierMapping bundled = mapping(Map.of(LOW_AGENT, new ResolvedModel("claude-haiku-4-5", "low"),
			MEDIUM_AGENT, new ResolvedModel("claude-sonnet-5", "medium"),
			RoleAgent.ASSERTION_LINTER.agentName(AgentTier.HIGH), new ResolvedModel("claude-opus-5", "high")));

		Optional<String> notice = ModelDrift.notice(bundled, List.of(
			session(Harness.CLAUDE, MEDIUM_AGENT, "s1", "claude-sonnet-6", "medium"),
			session(Harness.CLAUDE, LOW_AGENT, "s2", "claude-haiku-5-5", "low"),
			session(Harness.CLAUDE, LOW_AGENT, "s3", "claude-haiku-5-5", "low"),
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER.agentName(AgentTier.HIGH), "s4", "claude-opus-5",
				"high")));

		requireThat(notice.isPresent(), "present").isTrue();
		String text = notice.get();
		requireThat(text.indexOf(LOW_AGENT), "lowFirst").isLessThan(text.indexOf(MEDIUM_AGENT));
		requireThat(text.indexOf(LOW_AGENT), "lowOnce").isEqualTo(text.lastIndexOf(LOW_AGENT));
		requireThat(text, "text").doesNotContain("claude-opus-5");
	}

	/**
	 * A session that cannot be compared is skipped: one whose harness events named no model, one of another harness than
	 * the mapping's, one without an agent, one of an agent that has no tiers, and one of a tier agent that the mapping
	 * recorded no model for.
	 */
	@Test
	public void uncomparableSessionsAreSkipped()
	{
		// Requirement: R-I197
		BundledTierMapping bundled = mapping(Map.of(LOW_AGENT, new ResolvedModel("claude-haiku-4-5", "low")));
		List<SessionUsageRecord> sessions = new ArrayList<>();
		sessions.add(session(Harness.CLAUDE, LOW_AGENT, "s1", null, null));
		sessions.add(session(Harness.CODEX, LOW_AGENT, "s2", "gpt-6-luna", "low"));
		sessions.add(session(Harness.CLAUDE, null, "s3", "claude-haiku-5-5", "low"));
		sessions.add(session(Harness.CLAUDE, "executor-low", "s4", "claude-haiku-5-5", "low"));
		sessions.add(session(Harness.CLAUDE, MEDIUM_AGENT, "s5", "claude-sonnet-6", "medium"));

		requireThat(ModelDrift.notice(bundled, sessions), "notice").isEqualTo(Optional.empty());
	}

	/**
	 * A mapping that lists no entry, or that recorded no model, has nothing to compare, so it gets no notice.
	 */
	@Test
	public void unrecordedMappingGetsNoNotice()
	{
		// Requirement: R-I197
		List<SessionUsageRecord> sessions = List.of(
			session(Harness.CLAUDE, LOW_AGENT, "s1", "claude-haiku-5-5", "low"));

		requireThat(ModelDrift.notice(BundledTierMapping.empty("claude"), sessions), "empty").
			isEqualTo(Optional.empty());
		requireThat(ModelDrift.notice(mapping(Map.of()), sessions), "unrecorded").isEqualTo(Optional.empty());
	}

	/**
	 * The records of one session count once, so a session that wrote a record when it started and another when it ended
	 * is not counted twice.
	 */
	@Test
	public void recordsOfOneSessionCountOnce()
	{
		// Requirement: R-I197
		BundledTierMapping bundled = mapping(Map.of(LOW_AGENT, new ResolvedModel("claude-haiku-4-5", "low")));
		SessionUsageRecord started = new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT, "evaluator",
			LOW_AGENT, "s1", "haiku", "low", null);

		Optional<String> notice = ModelDrift.notice(bundled, List.of(started,
			started.withObservedModel("claude-haiku-5-5", "low")));

		requireThat(notice.isPresent(), "present").isTrue();
		requireThat(notice.get(), "notice").contains("1 of 1 session ").doesNotContain("2 of");
	}
}
