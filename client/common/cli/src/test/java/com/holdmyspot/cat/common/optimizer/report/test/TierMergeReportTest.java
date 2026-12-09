package com.holdmyspot.cat.common.optimizer.report.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.report.TierMergeReport;
import com.holdmyspot.cat.common.optimizer.report.TierMergeReport.Candidate;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import org.testng.annotations.Test;

/**
 * Tests {@link TierMergeReport}.
 */
public final class TierMergeReportTest
{
	/**
	 * Creates the test.
	 */
	public TierMergeReportTest()
	{
	}

	/**
	 * Returns the bundled tiers of a harness that give the same tier to every problem type of a role.
	 *
	 * @param harness the harness
	 * @param role the role
	 * @param tier the tier that every problem type of the role maps to
	 * @return the tiers that the bundled mapping of each harness gives, modifiable
	 */
	private static Map<Harness, Map<TierProblemType, AgentTier>> bundled(Harness harness, RoleAgent role,
		AgentTier tier)
	{
		Map<Harness, Map<TierProblemType, AgentTier>> bundled = new EnumMap<>(Harness.class);
		addRole(bundled, harness, role, tier);
		return bundled;
	}

	/**
	 * Adds the bundled tiers of every problem type of a role.
	 *
	 * @param bundled the tiers that the bundled mapping of each harness gives
	 * @param harness the harness
	 * @param role the role
	 * @param tier the tier that every problem type of the role maps to
	 */
	private static void addRole(Map<Harness, Map<TierProblemType, AgentTier>> bundled, Harness harness,
		RoleAgent role, AgentTier tier)
	{
		Map<TierProblemType, AgentTier> tiers = bundled.computeIfAbsent(harness,
			_ -> new EnumMap<>(TierProblemType.class));
		for (TierProblemType problemType : TierProblemType.of(role))
			tiers.put(problemType, tier);
	}

	/**
	 * Returns the record of a session of a role agent.
	 *
	 * @param harness the harness
	 * @param role the role
	 * @param tier the tier of the agent
	 * @param sessionId the harness session ID
	 * @param usage the counts, or {@code null}
	 * @return the record
	 */
	private static SessionUsageRecord session(Harness harness, RoleAgent role, AgentTier tier, String sessionId,
		TokenUsage usage)
	{
		return new SessionUsageRecord(harness, OptimizationStage.LINT, "assertion linter", role.agentName(tier),
			sessionId, "model", "effort", usage);
	}

	/**
	 * Returns the candidate of a tier.
	 *
	 * @param report the report
	 * @param role the role
	 * @param harness the harness
	 * @param tier the tier
	 * @return the candidate, or {@code null} if the report has none
	 */
	private static Candidate candidate(TierMergeReport report, RoleAgent role, Harness harness, AgentTier tier)
	{
		for (Candidate candidate : report.candidates())
		{
			if (candidate.role() == role && candidate.harness() == harness && candidate.tier() == tier)
				return candidate;
		}
		return null;
	}

	/**
	 * A tier that no entry of the role and harness names is reported with the role, the harness, the tier, the tier
	 * below it and the mean input and output tokens per session over the sessions that have counts.
	 */
	@Test
	public void unmappedTierIsReportedWithItsMean()
	{
		// Requirement: R-E29
		Map<Harness, Map<TierProblemType, AgentTier>> bundled = bundled(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER,
			AgentTier.LOW);
		List<SessionUsageRecord> records = List.of(
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s1", new TokenUsage(1_000, 0, 200, 0)),
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s2", new TokenUsage(3_000, 0, 400, 0)),
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s3", null),
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.LOW, "s4", new TokenUsage(9_000, 0, 900, 0)));

		TierMergeReport report = TierMergeReport.of(bundled, records);

		Candidate medium = candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.MEDIUM);
		requireThat(medium, "medium").isNotNull();
		requireThat(medium.below(), "below").isEqualTo(AgentTier.LOW);
		requireThat(medium.counted(), "counted").isEqualTo(2);
		requireThat(medium.meanInput(), "meanInput").isEqualTo(OptionalDouble.of(2_000.0));
		requireThat(medium.meanOutput(), "meanOutput").isEqualTo(OptionalDouble.of(300.0));
		Candidate high = candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.HIGH);
		requireThat(high, "high").isNotNull();
		requireThat(high.below(), "highBelow").isEqualTo(AgentTier.MEDIUM);
		requireThat(report.candidates().size(), "candidates").isEqualTo(2);
	}

	/**
	 * A tier that the bundled mapping gives to some problem type of the role is not reported, even if it gives
	 * another tier to the others.
	 */
	@Test
	public void tierThatAnEntryNamesIsNotReported()
	{
		// Requirement: R-E29
		Map<Harness, Map<TierProblemType, AgentTier>> bundled = bundled(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER,
			AgentTier.LOW);
		bundled.get(Harness.CLAUDE).put(TierProblemType.of(RoleAgent.ASSERTION_LINTER).getFirst(), AgentTier.MEDIUM);

		TierMergeReport report = TierMergeReport.of(bundled, List.of());

		requireThat(candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.MEDIUM), "medium").isNull();
		requireThat(candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.HIGH), "high").isNotNull();
		requireThat(report.candidates().size(), "candidates").isEqualTo(1);
	}

	/**
	 * A problem type that the bundled mapping lacks runs at {@code high}, so {@code high} is not reported for a role
	 * that the bundled mapping has another entry for.
	 */
	@Test
	public void lackingProblemTypeMapsHigh()
	{
		// Requirement: R-E29
		Map<Harness, Map<TierProblemType, AgentTier>> bundled = new EnumMap<>(Harness.class);
		bundled.put(Harness.CLAUDE, new EnumMap<>(Map.of(TierProblemType.BLOCKING, AgentTier.LOW)));
		requireThat(TierProblemType.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER).size(), "problemTypes").isGreaterThan(1);

		TierMergeReport report = TierMergeReport.of(bundled, List.of());

		requireThat(candidate(report, RoleAgent.TRIAL_FAILURE_CLASSIFIER, Harness.CLAUDE, AgentTier.HIGH), "high").
			isNull();
		requireThat(candidate(report, RoleAgent.TRIAL_FAILURE_CLASSIFIER, Harness.CLAUDE, AgentTier.MEDIUM), "medium").
			isNotNull();
		requireThat(report.candidates().size(), "candidates").isEqualTo(1);
	}

	/**
	 * {@code low} is never reported, even if no entry names it.
	 */
	@Test
	public void lowIsNeverReported()
	{
		// Requirement: R-E29
		Map<Harness, Map<TierProblemType, AgentTier>> bundled = bundled(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER,
			AgentTier.HIGH);

		TierMergeReport report = TierMergeReport.of(bundled, List.of());

		requireThat(candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.LOW), "low").isNull();
		requireThat(candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.MEDIUM), "medium").
			isNotNull();
		requireThat(report.candidates().size(), "candidates").isEqualTo(1);
	}

	/**
	 * An unmapped tier with no session that has token counts is reported with the statement that it has none and with
	 * no mean.
	 */
	@Test
	public void unmappedTierWithoutCountsHasNoMean()
	{
		// Requirement: R-E29
		Map<Harness, Map<TierProblemType, AgentTier>> bundled = bundled(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER,
			AgentTier.LOW);
		List<SessionUsageRecord> records = List.of(
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s1", null));

		TierMergeReport report = TierMergeReport.of(bundled, records);

		Candidate medium = candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.MEDIUM);
		requireThat(medium.counted(), "counted").isEqualTo(0);
		requireThat(medium.meanInput(), "meanInput").isEqualTo(OptionalDouble.empty());
		requireThat(medium.meanOutput(), "meanOutput").isEqualTo(OptionalDouble.empty());
		String text = String.join("\n", report.render());
		requireThat(text, "text").contains("assertion linter on claude: medium").contains("merge into low").
			contains("no session with token counts");
	}

	/**
	 * A role with no entry for a harness is not reported for that harness, and the records of another harness do not
	 * count.
	 */
	@Test
	public void roleWithoutEntryIsNotReported()
	{
		// Requirement: R-E29
		Map<Harness, Map<TierProblemType, AgentTier>> bundled = bundled(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER,
			AgentTier.LOW);
		addRole(bundled, Harness.CODEX, RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.LOW);
		List<SessionUsageRecord> records = List.of(
			session(Harness.CODEX, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s1", new TokenUsage(500, 0, 50, 0)),
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s2", new TokenUsage(100, 0, 10, 0)));

		TierMergeReport report = TierMergeReport.of(bundled, records);

		requireThat(candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CODEX, AgentTier.MEDIUM), "codexLinter").
			isNull();
		requireThat(candidate(report, RoleAgent.TRIAL_FAILURE_CLASSIFIER, Harness.CLAUDE, AgentTier.MEDIUM),
			"claudeClassifier").isNull();
		Candidate claudeLinter = candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.MEDIUM);
		requireThat(claudeLinter.counted(), "claudeLinterCounted").isEqualTo(1);
		requireThat(claudeLinter.meanInput(), "claudeLinterMean").isEqualTo(OptionalDouble.of(100.0));
		requireThat(candidate(report, RoleAgent.TRIAL_FAILURE_CLASSIFIER, Harness.CODEX, AgentTier.MEDIUM),
			"codexClassifier").isNotNull();
		requireThat(report.candidates().size(), "candidates").isEqualTo(4);
	}

	/**
	 * A role that has one agent and no tiers is never reported, however many sessions it ran, and a session counts once
	 * for each harness session ID.
	 */
	@Test
	public void singleTierRolesAreNeverReported()
	{
		// Requirement: R-E29
		Map<Harness, Map<TierProblemType, AgentTier>> bundled = bundled(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER,
			AgentTier.LOW);
		SessionUsageRecord repeated = session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s1",
			new TokenUsage(100, 0, 10, 0));
		List<SessionUsageRecord> records = List.of(repeated, repeated,
			new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DERIVATION, "contract author",
				RoleAgent.CONTRACT_AUTHOR.agentName(), "s2", "model", "effort", new TokenUsage(5_000, 0, 500, 0)));

		TierMergeReport report = TierMergeReport.of(bundled, records);

		for (Candidate candidate : report.candidates())
			requireThat(candidate.role(), "role").isEqualTo(RoleAgent.ASSERTION_LINTER);
		Candidate medium = candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.MEDIUM);
		requireThat(medium.counted(), "counted").isEqualTo(1);
		requireThat(medium.meanInput(), "meanInput").isEqualTo(OptionalDouble.of(100.0));
	}

	/**
	 * The report names the role, the harness, the tier, the tier below it and the mean in its text, says that it only
	 * recommends, and leaves the bundled tiers as they were.
	 */
	@Test
	public void reportOnlyRecommends()
	{
		// Requirement: R-E29
		Map<Harness, Map<TierProblemType, AgentTier>> bundled = bundled(Harness.CLAUDE,
			RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.LOW);
		Map<TierProblemType, AgentTier> before = new EnumMap<>(bundled.get(Harness.CLAUDE));
		List<SessionUsageRecord> records = List.of(
			session(Harness.CLAUDE, RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.MEDIUM, "s1",
				new TokenUsage(1_200, 0, 80, 0)));

		TierMergeReport report = TierMergeReport.of(bundled, records);

		String text = String.join("\n", report.render());
		requireThat(text, "text").contains("trial failure classifier on claude: medium").
			contains("merge into low").contains("mean input 1200.0").contains("mean output 80.0").
			contains("recommendation only");
		requireThat(bundled.get(Harness.CLAUDE), "after").isEqualTo(before);
		requireThat(TierMergeReport.of(Map.of(), records).render().isEmpty(), "withoutEntries").isTrue();
	}
}
