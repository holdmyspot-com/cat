package com.holdmyspot.cat.common.optimizer.report.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;
import com.holdmyspot.cat.common.optimizer.report.TierMergeReport;
import com.holdmyspot.cat.common.optimizer.report.TierMergeReport.Candidate;
import com.holdmyspot.cat.common.optimizer.store.TierMapping;
import com.holdmyspot.cat.common.optimizer.store.test.TierMappingFixture;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link TierMergeReport}.
 */
public final class TierMergeReportTest
{
	private static final String CLAUDE = Harness.CLAUDE.commandName();
	private static final FakeRoleAgents AGENTS = new FakeRoleAgents();

	/**
	 * Creates the test.
	 */
	public TierMergeReportTest()
	{
	}

	/**
	 * Returns an entry that names a tier for a problem type.
	 *
	 * @param harness the harness
	 * @param problemType the problem type
	 * @param tier the tier that the entry names
	 * @return the entry
	 * @throws IOException if an agent cannot be resolved
	 */
	private static TierMappingEntry entry(String harness, TierProblemType problemType, AgentTier tier) throws IOException
	{
		return TierMappingFixture.passedEntry(harness, TierMappingFixture.cases(problemType, ProblemTypeCases.MINIMUM, ""),
			tier,
			AGENTS);
	}

	/**
	 * Returns an entry for each problem type of a role, each naming the same tier.
	 *
	 * @param harness the harness
	 * @param role the role
	 * @param tier the tier that every entry names
	 * @return the entries
	 * @throws IOException if an agent cannot be resolved
	 */
	private static List<TierMappingEntry> entries(String harness, RoleAgent role, AgentTier tier) throws IOException
	{
		List<TierMappingEntry> entries = new ArrayList<>();
		for (TierProblemType problemType : TierProblemType.of(role))
			entries.add(entry(harness, problemType, tier));
		return entries;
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
	 *
	 * @throws IOException if an agent cannot be resolved
	 */
	@Test
	public void unmappedTierIsReportedWithItsMean() throws IOException
	{
		// Requirement: R-E29
		List<TierMappingEntry> entries = entries(CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.LOW);
		List<SessionUsageRecord> records = List.of(
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s1", new TokenUsage(1_000, 0, 200, 0)),
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s2", new TokenUsage(3_000, 0, 400, 0)),
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s3", null),
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.LOW, "s4", new TokenUsage(9_000, 0, 900, 0)));

		TierMergeReport report = TierMergeReport.of(entries, records);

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
	 * A tier that some entry of the role names is not reported, even if the other entries name another tier.
	 *
	 * @throws IOException if an agent cannot be resolved
	 */
	@Test
	public void tierThatAnEntryNamesIsNotReported() throws IOException
	{
		// Requirement: R-E29
		List<TierMappingEntry> entries = new ArrayList<>(entries(CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.LOW));
		entries.set(0, entry(CLAUDE, TierProblemType.of(RoleAgent.ASSERTION_LINTER).getFirst(), AgentTier.MEDIUM));

		TierMergeReport report = TierMergeReport.of(entries, List.of());

		requireThat(candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.MEDIUM), "medium").isNull();
		requireThat(candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.HIGH), "high").isNotNull();
		requireThat(report.candidates().size(), "candidates").isEqualTo(1);
	}

	/**
	 * An entry that records that no tier passed maps {@code high}, so {@code high} is not reported.
	 *
	 * @throws IOException if an agent cannot be resolved
	 */
	@Test
	public void noPassEntryMapsHigh() throws IOException
	{
		// Requirement: R-E29
		List<TierMappingEntry> entries = new ArrayList<>(entries(CLAUDE, RoleAgent.TRIAL_FAILURE_CLASSIFIER,
			AgentTier.LOW));
		TierProblemType blocking = TierProblemType.BLOCKING;
		entries.set(0, TierMappingFixture.noPassEntry(CLAUDE, TierMappingFixture.cases(blocking, ProblemTypeCases.MINIMUM,
			""),
			AGENTS));
		requireThat(entries.get(0).passed(), "passed").isFalse();

		TierMergeReport report = TierMergeReport.of(entries, List.of());

		requireThat(candidate(report, RoleAgent.TRIAL_FAILURE_CLASSIFIER, Harness.CLAUDE, AgentTier.HIGH), "high").
			isNull();
		requireThat(candidate(report, RoleAgent.TRIAL_FAILURE_CLASSIFIER, Harness.CLAUDE, AgentTier.MEDIUM), "medium").
			isNotNull();
		requireThat(report.candidates().size(), "candidates").isEqualTo(1);
	}

	/**
	 * {@code low} is never reported, even if no entry names it.
	 *
	 * @throws IOException if an agent cannot be resolved
	 */
	@Test
	public void lowIsNeverReported() throws IOException
	{
		// Requirement: R-E29
		List<TierMappingEntry> entries = entries(CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.HIGH);

		TierMergeReport report = TierMergeReport.of(entries, List.of());

		requireThat(candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.LOW), "low").isNull();
		requireThat(candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.MEDIUM), "medium").
			isNotNull();
		requireThat(report.candidates().size(), "candidates").isEqualTo(1);
	}

	/**
	 * An unmapped tier with no session that has token counts is reported with the statement that it has none and with
	 * no mean.
	 *
	 * @throws IOException if an agent cannot be resolved
	 */
	@Test
	public void unmappedTierWithoutCountsHasNoMean() throws IOException
	{
		// Requirement: R-E29
		List<TierMappingEntry> entries = entries(CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.LOW);
		List<SessionUsageRecord> records = List.of(
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s1", null));

		TierMergeReport report = TierMergeReport.of(entries, records);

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
	 *
	 * @throws IOException if an agent cannot be resolved
	 */
	@Test
	public void roleWithoutEntryIsNotReported() throws IOException
	{
		// Requirement: R-E29
		List<TierMappingEntry> entries = new ArrayList<>(entries(CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.LOW));
		entries.addAll(entries(Harness.CODEX.commandName(), RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.LOW));
		List<SessionUsageRecord> records = List.of(
			session(Harness.CODEX, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s1", new TokenUsage(500, 0, 50, 0)),
			session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s2", new TokenUsage(100, 0, 10, 0)));

		TierMergeReport report = TierMergeReport.of(entries, records);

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
	 *
	 * @throws IOException if an agent cannot be resolved
	 */
	@Test
	public void singleTierRolesAreNeverReported() throws IOException
	{
		// Requirement: R-E29
		List<TierMappingEntry> entries = entries(CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.LOW);
		SessionUsageRecord repeated = session(Harness.CLAUDE, RoleAgent.ASSERTION_LINTER, AgentTier.MEDIUM, "s1",
			new TokenUsage(100, 0, 10, 0));
		List<SessionUsageRecord> records = List.of(repeated, repeated,
			new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DERIVATION, "contract author",
				RoleAgent.CONTRACT_AUTHOR.agentName(), "s2", "model", "effort", new TokenUsage(5_000, 0, 500, 0)));

		TierMergeReport report = TierMergeReport.of(entries, records);

		for (Candidate candidate : report.candidates())
			requireThat(candidate.role(), "role").isEqualTo(RoleAgent.ASSERTION_LINTER);
		Candidate medium = candidate(report, RoleAgent.ASSERTION_LINTER, Harness.CLAUDE, AgentTier.MEDIUM);
		requireThat(medium.counted(), "counted").isEqualTo(1);
		requireThat(medium.meanInput(), "meanInput").isEqualTo(OptionalDouble.of(100.0));
	}

	/**
	 * The report names the role, the harness, the tier, the tier below it and the mean in its text, says that it only
	 * recommends, and leaves every stored entry as it was.
	 *
	 * @throws IOException if the mapping cannot be written or read
	 */
	@Test
	public void reportOnlyRecommends() throws IOException
	{
		// Requirement: R-E29
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			TierMapping mapping = new TierMapping(JsonMapper.builder().build(), Yielding.fileReplacer(),
				scope.add(Files.createTempDirectory("tier-merge")));
			for (TierProblemType problemType : TierProblemType.values())
				TierMappingFixture.seed(mapping, CLAUDE, AGENTS, problemType, AgentTier.LOW);
			List<TierMappingEntry> stored = new ArrayList<>();
			for (TierProblemType problemType : TierProblemType.values())
				stored.add(mapping.readEntry(problemType, CLAUDE).orElseThrow());
			List<SessionUsageRecord> records = List.of(
				session(Harness.CLAUDE, RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.MEDIUM, "s1",
					new TokenUsage(1_200, 0, 80, 0)));

			TierMergeReport report = TierMergeReport.of(stored, records);

			String text = String.join("\n", report.render());
			requireThat(text, "text").contains("trial failure classifier on claude: medium").
				contains("merge into low").contains("mean input 1200.0").contains("mean output 80.0").
				contains("recommendation only");
			Map<TierProblemType, TierMappingEntry> after = new EnumMap<>(TierProblemType.class);
			for (TierProblemType problemType : TierProblemType.values())
				after.put(problemType, mapping.readEntry(problemType, CLAUDE).orElseThrow());
			for (TierMappingEntry entry : stored)
				requireThat(after.get(entry.problemType()), "entry").isEqualTo(entry);
			requireThat(TierMergeReport.of(List.of(), records).render().isEmpty(), "withoutEntries").isTrue();
		}
	}
}
