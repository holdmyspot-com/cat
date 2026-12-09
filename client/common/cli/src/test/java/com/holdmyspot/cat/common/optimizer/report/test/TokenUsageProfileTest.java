package com.holdmyspot.cat.common.optimizer.report.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;
import com.holdmyspot.cat.common.optimizer.store.test.TierMappingFixture;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile.StageSubjectUsage;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile.StageUsage;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile.Subject;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile.SubjectUsage;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile.Usage;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile.XhighCounts;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.testng.annotations.Test;

/**
 * Tests {@link TokenUsageProfile}.
 */
public final class TokenUsageProfileTest
{
	private static final Map<Harness, TrialProfile> BINDINGS = Map.of(Harness.CLAUDE, new TrialProfile("m1", "e1"));
	private static final double TOLERANCE = 1e-9;

	/**
	 * Creates the test.
	 */
	public TokenUsageProfileTest()
	{
	}

	/**
	 * Creates a record of a session of the first harness.
	 *
	 * @param sessionId the harness session ID, or {@code null}
	 * @param stage the stage
	 * @param role the role label, or {@code null}
	 * @param agent the agent, or {@code null}
	 * @param model the model, or {@code null}
	 * @param effort the effort, or {@code null}
	 * @param usage the counts, or {@code null}
	 * @return the record
	 */
	private static SessionUsageRecord record(String sessionId, OptimizationStage stage, String role, String agent,
		String model, String effort, TokenUsage usage)
	{
		return new SessionUsageRecord(Harness.CLAUDE, stage, role, agent, sessionId, model, effort, usage);
	}

	/**
	 * Returns the fixed records of the breakdown tests: eight sessions, one of them reported no counts, one with no
	 * harness session ID, and one session that appears twice.
	 *
	 * @return the records
	 */
	private static List<SessionUsageRecord> fixedRecords()
	{
		SessionUsageRecord duplicated = record("s7", OptimizationStage.BASELINE, "trial", null, "m1", "e1", null);
		return List.of(
			record("s1", OptimizationStage.CERTIFICATION, "evaluator", "assertion-evaluator-low", "m1", "e1",
				new TokenUsage(1_000, 400, 200, 0)),
			record("s2", OptimizationStage.CERTIFICATION, "evaluator", "assertion-evaluator-low", "m1", "e1",
				new TokenUsage(2_000, 0, 300, 0)),
			record("s3", OptimizationStage.CERTIFICATION, "evaluator", "assertion-evaluator-xhigh", "m2", "e2",
				new TokenUsage(5_000, 1_000, 700, 0)),
			record("s4", OptimizationStage.DEVELOPMENT, "trial", null, "m1", "e1",
				new TokenUsage(3_000, 100, 500, 0)),
			record("s5", OptimizationStage.DEVELOPMENT, "prompt author", null, "m2", "e2",
				new TokenUsage(4_000, 0, 1_000, 0)),
			record("s6", OptimizationStage.BASELINE, "trial", null, "m1", "e1", new TokenUsage(1_000, 0, 100, 0)),
			duplicated,
			duplicated,
			record(null, OptimizationStage.LINT, "assertion linter", null, "m1", "e1", new TokenUsage(10, 0, 5, 0)));
	}

	/**
	 * Returns whether two shares are equal.
	 *
	 * @param actual the share
	 * @param expected the expected share
	 * @return {@code true} if they differ by less than a rounding error
	 */
	private static boolean sameShare(double actual, double expected)
	{
		return Math.abs(actual - expected) < TOLERANCE;
	}

	/**
	 * Verifies the tokens and sessions of each stage, with shares, and that a session counts once however many records
	 * name it.
	 */
	@Test
	public void tokensAndSessionsPerStage()
	{
		// Requirement: R-E17
		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, fixedRecords());
		requireThat(profile.total(), "total").isEqualTo(new Usage(8, 7, 16_010, 1_500, 2_805));
		requireThat(profile.total().tokens(), "totalTokens").isEqualTo(18_815L);
		requireThat(profile.stages(), "stages").isEqualTo(List.of(
			new StageUsage(OptimizationStage.LINT, new Usage(1, 1, 10, 0, 5)),
			new StageUsage(OptimizationStage.DEVELOPMENT, new Usage(2, 2, 7_000, 100, 1_500)),
			new StageUsage(OptimizationStage.BASELINE, new Usage(2, 1, 1_000, 0, 100)),
			new StageUsage(OptimizationStage.CERTIFICATION, new Usage(3, 3, 8_000, 1_400, 1_200))));
		Usage certification = profile.stages().get(3).usage();
		requireThat(sameShare(profile.tokenShare(certification), 9_200.0 / 18_815), "certificationTokenShare").
			isTrue();
		requireThat(sameShare(profile.sessionShare(certification), 3.0 / 8), "certificationSessionShare").isTrue();
		double tokenShares = 0;
		for (StageUsage stage : profile.stages())
			tokenShares += profile.tokenShare(stage.usage());
		requireThat(sameShare(tokenShares, 1), "tokenSharesSumToOne").isTrue();
	}

	/**
	 * Verifies the usage of each agent or role within each stage, and that a role without an agent breaks down by
	 * model and effort.
	 */
	@Test
	public void subjectsWithinEachStage()
	{
		// Requirement: R-E17
		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, fixedRecords());
		Subject linter = new Subject("assertion linter", null, "m1", "e1");
		Subject trial = new Subject("trial", null, "m1", "e1");
		Subject promptAuthor = new Subject("prompt author", null, "m2", "e2");
		Subject low = new Subject("evaluator", "assertion-evaluator-low", null, null);
		Subject xhigh = new Subject("evaluator", "assertion-evaluator-xhigh", null, null);
		requireThat(profile.stageSubjects(), "stageSubjects").isEqualTo(List.of(
			new StageSubjectUsage(OptimizationStage.LINT, linter, new Usage(1, 1, 10, 0, 5)),
			new StageSubjectUsage(OptimizationStage.DEVELOPMENT, promptAuthor, new Usage(1, 1, 4_000, 0, 1_000)),
			new StageSubjectUsage(OptimizationStage.DEVELOPMENT, trial, new Usage(1, 1, 3_000, 100, 500)),
			new StageSubjectUsage(OptimizationStage.BASELINE, trial, new Usage(2, 1, 1_000, 0, 100)),
			new StageSubjectUsage(OptimizationStage.CERTIFICATION, xhigh, new Usage(1, 1, 5_000, 1_000, 700)),
			new StageSubjectUsage(OptimizationStage.CERTIFICATION, low, new Usage(2, 2, 3_000, 400, 500))));
		requireThat(low.byAgent(), "lowByAgent").isTrue();
		requireThat(trial.byAgent(), "trialByAgent").isFalse();
		requireThat(low.label(), "lowLabel").isEqualTo("evaluator assertion-evaluator-low");
		requireThat(trial.label(), "trialLabel").isEqualTo("trial on m1 at e1");
	}

	/**
	 * Verifies the usage of each agent or role across all stages: the evaluator rows by tier, the other roles by role and
	 * model and effort, each with its share.
	 */
	@Test
	public void subjectsAcrossStages()
	{
		// Requirement: R-E17
		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, fixedRecords());
		requireThat(profile.subjects(), "subjects").isEqualTo(List.of(
			new SubjectUsage(new Subject("evaluator", "assertion-evaluator-xhigh", null, null),
				new Usage(1, 1, 5_000, 1_000, 700)),
			new SubjectUsage(new Subject("prompt author", null, "m2", "e2"), new Usage(1, 1, 4_000, 0, 1_000)),
			new SubjectUsage(new Subject("trial", null, "m1", "e1"), new Usage(3, 2, 4_000, 100, 600)),
			new SubjectUsage(new Subject("evaluator", "assertion-evaluator-low", null, null),
				new Usage(2, 2, 3_000, 400, 500)),
			new SubjectUsage(new Subject("assertion linter", null, "m1", "e1"), new Usage(1, 1, 10, 0, 5))));
		Usage xhigh = profile.subjects().getFirst().usage();
		requireThat(sameShare(profile.tokenShare(xhigh), 5_700.0 / 18_815), "xhighTokenShare").isTrue();
		requireThat(sameShare(profile.sessionShare(xhigh), 1.0 / 8), "xhighSessionShare").isTrue();
	}

	/**
	 * Verifies that a session with no token counts is listed apart, that it counts in the sessions but adds no tokens,
	 * and that the report gives the denominator of the shares.
	 */
	@Test
	public void sessionsWithoutCountsAreListedApart()
	{
		// Requirement: R-E17
		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, fixedRecords());
		requireThat(profile.withoutCounts(), "withoutCounts").isEqualTo(List.of(
			record("s7", OptimizationStage.BASELINE, "trial", null, "m1", "e1", null)));
		requireThat(profile.withoutSessionId(), "withoutSessionId").isEqualTo(1);
		List<String> text = profile.render();
		requireThat(text.stream().anyMatch(line -> line.contains("7 of 8 sessions reported token counts")),
			"denominator").isTrue();
		requireThat(text.stream().anyMatch(line -> line.startsWith("Sessions without token counts") &&
			line.contains("(1 of 8)")), "listingHeading").isTrue();
		requireThat(text.stream().anyMatch(line -> line.startsWith("  s7: claude, baseline, trial on m1 at e1")),
			"listing").isTrue();
		requireThat(text.stream().anyMatch(line -> line.contains("by role and by model and effort")),
			"noAgentNote").isTrue();
		requireThat(text.stream().anyMatch(line -> line.contains("evaluator assertion-evaluator-xhigh") &&
			line.contains("30.3%")), "xhighRow").isTrue();
	}

	/**
	 * Verifies that sessions that all reported no counts give no share instead of a division by zero.
	 */
	@Test
	public void noCountsGiveNoShare()
	{
		// Requirement: R-E17
		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, List.of(
			record("a", OptimizationStage.DEVELOPMENT, "trial", null, "m1", "e1", null)));
		requireThat(profile.total(), "total").isEqualTo(new Usage(1, 0, 0, 0, 0));
		requireThat(Double.isNaN(profile.tokenShare(profile.total())), "tokenShareIsNaN").isTrue();
		requireThat(sameShare(profile.sessionShare(profile.total()), 1), "sessionShare").isTrue();
		requireThat(TokenUsageProfile.of(BINDINGS, List.of()).render().isEmpty(), "emptyRendersNothing").isTrue();
	}

	/**
	 * Verifies the xhigh row for the fixed records: sessions that ran on the harness's binding, by role.
	 */
	@Test
	public void xhighRowFromRecords()
	{
		// Requirement: R-E17
		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, fixedRecords());
		requireThat(profile.bindings(), "bindings").isEqualTo(BINDINGS);
		Map<String, XhighCounts> roles = profile.xhigh().get(Harness.CLAUDE);
		requireThat(roles.get("evaluator"), "evaluator").isEqualTo(new XhighCounts(3, 2, 0));
		requireThat(roles.get("trial"), "trial").isEqualTo(new XhighCounts(3, 3, 0));
		requireThat(roles.get("prompt author"), "promptAuthor").isEqualTo(new XhighCounts(1, 0, 0));
		requireThat(roles.get("assertion linter"), "linter").isEqualTo(new XhighCounts(1, 1, 0));
		requireThat(profile.render().stream().anyMatch(line -> line.contains("claude") &&
			line.contains("6 xhigh of 8 started")), "renderedRow").isTrue();
	}

	/**
	 * Verifies that the xhigh row reproduces the count and share of the retained benchmark campaigns: 1,021 of the 2,369
	 * directly started sessions, 43.1 percent, of which 917 are labelled evaluator and 104 carry no role label, with one
	 * more session whose effort is not retained and each session ID counted once.
	 */
	@Test
	public void xhighRowReproducesBenchmark()
	{
		// Requirement: R-E17
		Map<Harness, TrialProfile> bindings = Map.of(Harness.CLAUDE, new TrialProfile("fable", "high"));
		List<SessionUsageRecord> records = new ArrayList<>();
		for (int i = 0; i < 917; ++i)
			records.add(record("evaluator-" + i, OptimizationStage.CERTIFICATION, "evaluator", null, "fable", "high", null));
		for (int i = 0; i < 104; ++i)
			records.add(record("bare-" + i, OptimizationStage.CERTIFICATION, null, null, "fable", "high", null));
		records.add(record("no-effort", OptimizationStage.CERTIFICATION, "evaluator", null, "fable", null, null));
		for (int i = 0; i < 1_347; ++i)
			records.add(record("other-" + i, OptimizationStage.CERTIFICATION, "trial", null, "other", "high", null));
		// Retained copies of sessions that are already counted
		records.addAll(new ArrayList<>(records.subList(0, 50)));

		TokenUsageProfile profile = TokenUsageProfile.of(bindings, records);
		Map<String, XhighCounts> roles = profile.xhigh().get(Harness.CLAUDE);
		requireThat(roles.get("evaluator"), "evaluator").isEqualTo(new XhighCounts(918, 917, 1));
		requireThat(roles.get("unlabelled"), "unlabelled").isEqualTo(new XhighCounts(104, 104, 0));
		int started = 0;
		int xhigh = 0;
		for (XhighCounts counts : roles.values())
		{
			started += counts.started();
			xhigh += counts.xhigh();
		}
		requireThat(started, "started").isEqualTo(2_369);
		requireThat(xhigh, "xhigh").isEqualTo(1_021);
		requireThat(String.format("%.1f%%", 100.0 * xhigh / started), "roundedShare").isEqualTo("43.1%");
		requireThat(profile.render().stream().anyMatch(line -> line.contains("1021 xhigh of 2369 started (43.1%)")),
			"renderedHarnessRow").isTrue();
	}

	/**
	 * Verifies that the profile holds the tier merge report that its records and the stored tier mapping give, renders
	 * it, renders it even when no session started, and holds an empty report when it is given no entries.
	 *
	 * @throws IOException if an agent cannot be resolved
	 */
	@Test
	public void profileHoldsTheTierMergeReport() throws IOException
	{
		// Requirement: R-E29
		FakeRoleAgents agents = new FakeRoleAgents();
		List<TierMappingEntry> entries = new ArrayList<>();
		for (TierProblemType problemType : TierProblemType.of(RoleAgent.ASSERTION_LINTER))
			entries.add(TierMappingFixture.passedEntry("claude", TierMappingFixture.cases(problemType,
				ProblemTypeCases.MINIMUM, ""),
				AgentTier.LOW, agents));
		List<SessionUsageRecord> records = new ArrayList<>(fixedRecords());
		records.add(record("l1", OptimizationStage.LINT, "assertion linter", "assertion-linter-medium", "m1", "e1",
			new TokenUsage(2_000, 0, 300, 0)));

		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, records, entries);

		requireThat(profile.tierMerge().candidates().size(), "candidates").isEqualTo(2);
		requireThat(profile.tierMerge().candidates().getFirst().meanInput().getAsDouble(), "meanInput").
			isEqualTo(2_000.0);
		requireThat(profile.render().containsAll(profile.tierMerge().render()), "rendered").isTrue();
		requireThat(TokenUsageProfile.of(BINDINGS, List.of(), entries).render().size(), "withoutSessions").
			isEqualTo(profile.tierMerge().render().size());
		requireThat(TokenUsageProfile.of(BINDINGS, records).tierMerge().candidates().isEmpty(), "withoutEntries").
			isTrue();
	}
}
