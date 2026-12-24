package com.holdmyspot.cat.common.optimizer.report.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.SequenceGroup;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.report.TaskOutcome;
import com.holdmyspot.cat.common.optimizer.report.TaskProgress;
import com.holdmyspot.cat.common.optimizer.report.TaskUsageProfile;
import com.holdmyspot.cat.common.optimizer.report.TaskUsageProfile.CacheCondition;
import com.holdmyspot.cat.common.optimizer.report.TaskUsageProfile.Reconciliation;
import com.holdmyspot.cat.common.optimizer.report.TaskUsageProfile.TaskGroup;
import com.holdmyspot.cat.common.optimizer.report.TaskUsageProfile.TaskUsage;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile.StageSubjectUsage;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile.StageUsage;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile.Subject;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile.SubjectUsage;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile.Usage;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile.XhighCounts;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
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
	private static final Sha256 SNAPSHOT = Sha256.of("candidate".getBytes(UTF_8));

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
			record("s1", OptimizationStage.PROMPT_CERTIFICATION, "evaluator", "assertion-evaluator-low", "m1", "e1",
				new TokenUsage(1_000, 400, 200, 0)),
			record("s2", OptimizationStage.PROMPT_CERTIFICATION, "evaluator", "assertion-evaluator-low", "m1", "e1",
				new TokenUsage(2_000, 0, 300, 0)),
			record("s3", OptimizationStage.PROMPT_CERTIFICATION, "evaluator", "assertion-evaluator-xhigh", "m2", "e2",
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
			new StageUsage(OptimizationStage.PROMPT_CERTIFICATION, new Usage(3, 3, 8_000, 1_400, 1_200))));
		Usage promptCertification = profile.stages().get(3).usage();
		requireThat(sameShare(profile.tokenShare(promptCertification), 9_200.0 / 18_815), "promptCertificationTokenShare").
			isTrue();
		requireThat(sameShare(profile.sessionShare(promptCertification), 3.0 / 8),
			"promptCertificationSessionShare").isTrue();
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
			new StageSubjectUsage(OptimizationStage.PROMPT_CERTIFICATION, xhigh, new Usage(1, 1, 5_000, 1_000, 700)),
			new StageSubjectUsage(OptimizationStage.PROMPT_CERTIFICATION, low, new Usage(2, 2, 3_000, 400, 500))));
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
			records.add(record("evaluator-" + i, OptimizationStage.PROMPT_CERTIFICATION, "evaluator", null, "fable", "high",
				null));
		for (int i = 0; i < 104; ++i)
			records.add(record("bare-" + i, OptimizationStage.PROMPT_CERTIFICATION, null, null, "fable", "high", null));
		records.add(record("no-effort", OptimizationStage.PROMPT_CERTIFICATION, "evaluator", null, "fable", null, null));
		for (int i = 0; i < 1_347; ++i)
			records.add(record("other-" + i, OptimizationStage.PROMPT_CERTIFICATION, "trial", null, "other", "high", null));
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
		Map<TierProblemType, AgentTier> tiers = new EnumMap<>(TierProblemType.class);
		for (TierProblemType problemType : TierProblemType.of(RoleAgent.ASSERTION_LINTER))
			tiers.put(problemType, AgentTier.LOW);
		Map<Harness, Map<TierProblemType, AgentTier>> bundled = Map.of(Harness.CLAUDE, tiers);
		List<SessionUsageRecord> records = new ArrayList<>(fixedRecords());
		records.add(record("l1", OptimizationStage.LINT, "assertion linter", "assertion-linter-medium", "m1", "e1",
			new TokenUsage(2_000, 0, 300, 0)));

		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, records, bundled);

		requireThat(profile.tierMerge().candidates().size(), "candidates").isEqualTo(2);
		requireThat(profile.tierMerge().candidates().getFirst().meanInput().getAsDouble(), "meanInput").
			isEqualTo(2_000.0);
		requireThat(profile.render().containsAll(profile.tierMerge().render()), "rendered").isTrue();
		requireThat(TokenUsageProfile.of(BINDINGS, List.of(), bundled).render().size(), "withoutSessions").
			isEqualTo(profile.tierMerge().render().size());
		requireThat(TokenUsageProfile.of(BINDINGS, records).tierMerge().candidates().isEmpty(), "withoutEntries").
			isTrue();
	}

	/**
	 * Returns a development trial of the fixed snapshot.
	 *
	 * @param cell     the trial's cell
	 * @param sequence the trial's number within its cell
	 * @return the trial's key
	 */
	private static TrialKey task(String cell, long sequence)
	{
		return new TrialKey(Purpose.DEVELOPMENT, 1, SNAPSHOT, cell, sequence);
	}

	/**
	 * Creates a record of a trial session of the first harness.
	 *
	 * @param sessionId   the harness session ID
	 * @param task        the trial that the session ran
	 * @param usage       the counts that the session reported, or {@code null}
	 * @param firstAction the first thing that the session did, or {@code null}
	 * @param requests    the requests whose counts the harness reported
	 * @return the record
	 */
	private static SessionUsageRecord trialSession(String sessionId, TrialKey task, TokenUsage usage,
		String firstAction, List<RequestUsage> requests)
	{
		return new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT, "trial", null, sessionId, "m1",
			"e1", usage, task, firstAction, requests);
	}

	/**
	 * Creates a model request with its counts.
	 *
	 * @param id              the request's identity
	 * @param input           the input tokens, including cached ones
	 * @param cachedInput     the cached input tokens
	 * @param output          the output tokens, including reasoning ones
	 * @param reasoningOutput the reasoning output tokens
	 * @return the request
	 */
	private static RequestUsage request(String id, long input, long cachedInput, long output, long reasoningOutput)
	{
		return new RequestUsage(id, new TokenUsage(input, cachedInput, output, reasoningOutput));
	}

	/**
	 * Adds up the counts of requests, as a reader of the original records would.
	 *
	 * @param requests the requests
	 * @return the sum of each count
	 */
	private static TokenUsage sum(List<RequestUsage> requests)
	{
		long input = 0;
		long cachedInput = 0;
		long output = 0;
		long reasoningOutput = 0;
		for (RequestUsage request : requests)
		{
			input += request.usage().input();
			cachedInput += request.usage().cachedInput();
			output += request.usage().output();
			reasoningOutput += request.usage().reasoningOutput();
		}
		return new TokenUsage(input, cachedInput, output, reasoningOutput);
	}

	/**
	 * Returns what each task of a campaign used.
	 *
	 * @param records  the campaign's session usage records
	 * @param progress what the campaign's trial records say about each trial
	 * @return the usage by task
	 */
	private static TaskUsageProfile tasks(List<SessionUsageRecord> records, Map<TrialKey, TaskProgress> progress)
	{
		return TokenUsageProfile.of(BINDINGS, records, Map.of(), progress).tasks();
	}

	/**
	 * Verifies one completed task from its records to the report: its session counts once although two records
	 * describe it, its counts are the sum of the requests in the original records, the evaluator and author sessions
	 * add nothing to the task, and the breakdown by stage and by role is the same as without the tasks.
	 */
	@Test
	public void completedTaskAddsUpToItsRequests()
	{
		TrialKey task = task("safety", 1);
		List<RequestUsage> requests = List.of(request("r1", 100, 0, 10, 2), request("r2", 200, 100, 30, 4));
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", task, null, null, List.of()),
			trialSession("t1", task, new TokenUsage(300, 100, 40, 6), "Read", requests),
			record("e1", OptimizationStage.DEVELOPMENT, "evaluator", "assertion-evaluator-low", "m1", "e1",
				new TokenUsage(1_000, 0, 200, 0)),
			record("a1", OptimizationStage.DEVELOPMENT, "prompt author", null, "m2", "e2",
				new TokenUsage(4_000, 0, 1_000, 0)));
		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, records, Map.of(),
			Map.of(task, TaskProgress.of(Verdict.PASS, 1)));

		TaskUsageProfile tasks = profile.tasks();
		requireThat(tasks.tasks().size(), "tasks").isEqualTo(1);
		TaskUsage traced = tasks.tasks().getFirst();
		requireThat(traced.task(), "task").isEqualTo(task);
		requireThat(traced.outcome(), "outcome").isEqualTo(TaskOutcome.COMPLETED_CORRECTLY);
		requireThat(traced.sessions().size(), "sessions").isEqualTo(1);
		requireThat(traced.requests(), "requests").isEqualTo(requests);
		requireThat(traced.reported(), "reported").isEqualTo(new TokenUsage(300, 100, 40, 6));
		requireThat(traced.observed(), "observed").isEqualTo(sum(requests));
		requireThat(traced.reconciliation(), "reconciliation").isEqualTo(Reconciliation.EQUAL);

		TaskGroup total = tasks.total();
		requireThat(total.sessions(), "totalSessions").isEqualTo(1);
		requireThat(total.requests(), "totalRequests").isEqualTo(2);
		requireThat(total.reported(), "totalReported").isEqualTo(new TokenUsage(300, 100, 40, 6));
		requireThat(total.observed(), "totalObserved").isEqualTo(sum(requests));
		requireThat(total.tokensPerSuccess().orElseThrow(), "tokensPerSuccess").isEqualTo(340.0);
		requireThat(tasks.sessionsWithoutTask(), "sessionsWithoutTask").isEqualTo(0);

		TokenUsageProfile withoutTasks = TokenUsageProfile.of(BINDINGS, records);
		requireThat(profile.total(), "total").isEqualTo(new Usage(3, 3, 5_300, 100, 1_240));
		requireThat(profile.total(), "totalWithTasks").isEqualTo(withoutTasks.total());
		requireThat(profile.stages(), "stages").isEqualTo(withoutTasks.stages());
		requireThat(profile.stageSubjects(), "stageSubjects").isEqualTo(withoutTasks.stageSubjects());
		requireThat(profile.subjects(), "subjects").isEqualTo(withoutTasks.subjects());
	}

	/**
	 * Verifies that missing usage stays among the tasks: a task whose session has no counts, a task that no usage
	 * record names although its trial record says that a session ended, and a task that has not started are all
	 * counted, and none of them adds tokens.
	 */
	@Test
	public void missingUsageStaysVisible()
	{
		TrialKey counted = task("safety", 1);
		TrialKey uncounted = task("safety", 2);
		TrialKey unrecorded = task("safety", 3);
		TrialKey waiting = task("safety", 4);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", counted, new TokenUsage(300, 0, 40, 0), "Read", List.of()),
			trialSession("t2", uncounted, null, null, List.of()));
		TaskUsageProfile tasks = tasks(records, Map.of(counted, TaskProgress.of(Verdict.PASS, 1),
			uncounted, TaskProgress.of(null, 1), unrecorded, TaskProgress.of(null, 1),
			waiting, TaskProgress.of(null, 0)));

		requireThat(tasks.tasks().stream().map(TaskUsage::task).toList(), "tasks").
			isEqualTo(List.of(counted, uncounted, unrecorded, waiting));
		TaskGroup total = tasks.total();
		requireThat(total.count(TaskOutcome.COMPLETED_CORRECTLY), "completedCorrectly").isEqualTo(1);
		requireThat(total.count(TaskOutcome.INCOMPLETE), "incomplete").isEqualTo(3);
		requireThat(total.withoutUsageRecord(), "withoutUsageRecord").isEqualTo(2);
		requireThat(total.endedWithoutUsageRecord(), "endedWithoutUsageRecord").isEqualTo(1);
		requireThat(total.sessions(), "sessions").isEqualTo(2);
		requireThat(total.sessionsWithoutCounts(), "sessionsWithoutCounts").isEqualTo(1);
		requireThat(total.withSessionWithoutCounts(), "withSessionWithoutCounts").isEqualTo(1);
		requireThat(total.count(Reconciliation.NO_COUNTS), "withoutCounts").isEqualTo(3);
		requireThat(total.withCompleteCounts(), "withCompleteCounts").isEqualTo(1);
		requireThat(total.reported(), "reported").isEqualTo(new TokenUsage(300, 0, 40, 0));
		requireThat(tasks.tasks().get(1).reported(), "uncountedReported").isNull();
		requireThat(tasks.tasks().get(2).reported(), "unrecordedReported").isNull();
	}

	/**
	 * Verifies that the cost of a task completed correctly divides the usage of every task, the failed one and the
	 * unfinished one included, by the tasks completed correctly.
	 */
	@Test
	public void costPerSuccessIncludesFailedTasks()
	{
		TrialKey passed = task("safety", 1);
		TrialKey failed = task("safety", 2);
		TrialKey unfinished = task("safety", 3);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", passed, new TokenUsage(300, 100, 40, 6), "Read", List.of()),
			trialSession("t2", failed, new TokenUsage(500, 0, 60, 0), "Read", List.of()),
			trialSession("t3", unfinished, new TokenUsage(100, 0, 10, 0), "Read", List.of()));
		TaskGroup total = tasks(records, Map.of(passed, TaskProgress.of(Verdict.PASS, 1),
			failed, TaskProgress.of(Verdict.FAIL, 1), unfinished, TaskProgress.of(null, 1))).total();

		requireThat(total.count(TaskOutcome.COMPLETED_CORRECTLY), "completedCorrectly").isEqualTo(1);
		requireThat(total.count(TaskOutcome.FAILED), "failed").isEqualTo(1);
		requireThat(total.count(TaskOutcome.INCOMPLETE), "incomplete").isEqualTo(1);
		requireThat(total.reported(), "reported").isEqualTo(new TokenUsage(900, 100, 110, 6));
		requireThat(total.tokensPerSuccess().orElseThrow(), "tokensPerSuccess").isEqualTo(1_010.0);
	}

	/**
	 * Verifies that a campaign in which no task completed correctly has no cost of a task completed correctly: the
	 * totals and the counts are reported apart, and no ratio is computed or shown.
	 */
	@Test
	public void zeroSuccessesGiveNoRatio()
	{
		TrialKey failed = task("safety", 1);
		TrialKey unfinished = task("safety", 2);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", failed, new TokenUsage(500, 0, 60, 0), "Read", List.of()),
			trialSession("t2", unfinished, new TokenUsage(100, 0, 10, 0), "Read", List.of()));
		TaskUsageProfile tasks = tasks(records, Map.of(failed, TaskProgress.of(Verdict.FAIL, 1),
			unfinished, TaskProgress.of(null, 1)));

		TaskGroup total = tasks.total();
		requireThat(total.count(TaskOutcome.COMPLETED_CORRECTLY), "completedCorrectly").isEqualTo(0);
		requireThat(total.count(TaskOutcome.FAILED), "failed").isEqualTo(1);
		requireThat(total.tokensPerSuccess().isPresent(), "hasTokensPerSuccess").isFalse();
		requireThat(total.reported(), "reported").isEqualTo(new TokenUsage(600, 0, 70, 0));

		List<String> lines = tasks.render();
		requireThat(lines, "lines").contains("  Workload safety (development, snapshot " + SNAPSHOT.hex() + "): no " +
			"task completed correctly, so no tokens per task completed correctly are computed. Tasks counted: 2, " +
			"whose sessions reported 670 input and output tokens. Tasks left out of that ratio because their " +
			"requests add up to other counts than their sessions reported: 0.");
		requireThat(lines.getFirst(), "firstLine").contains("Tasks: 2. Completed correctly: 0. Failed: 1. " +
			"Without an outcome: 1.");
		requireThat(String.join("\n", lines), "text").doesNotContain("NaN").doesNotContain("Infinity").
			doesNotContain("tokens per task completed correctly 0");
	}

	/**
	 * Verifies that a trial that ran again after an interruption is one task with two sessions, each counted once
	 * however many records describe it.
	 */
	@Test
	public void retriedTaskCountsEachSessionOnce()
	{
		TrialKey task = task("safety", 1);
		SessionUsageRecord interrupted = trialSession("t1", task, new TokenUsage(100, 0, 10, 0), "Read",
			List.of(request("r1", 100, 0, 10, 0)));
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", task, null, null, List.of()),
			interrupted,
			trialSession("t2", task, null, null, List.of()),
			trialSession("t2", task, new TokenUsage(200, 50, 20, 0), "Read", List.of(request("r2", 200, 50, 20, 0))),
			interrupted);
		TaskUsageProfile tasks = tasks(records, Map.of(task, TaskProgress.of(Verdict.PASS, 2)));

		requireThat(tasks.tasks().size(), "tasks").isEqualTo(1);
		TaskUsage retried = tasks.tasks().getFirst();
		requireThat(retried.sessions().stream().map(SessionUsageRecord::sessionId).toList(), "sessions").
			isEqualTo(List.of("t1", "t2"));
		requireThat(retried.reported(), "reported").isEqualTo(new TokenUsage(300, 50, 30, 0));
		requireThat(retried.requests().size(), "requests").isEqualTo(2);
		requireThat(retried.observed(), "observed").isEqualTo(new TokenUsage(300, 50, 30, 0));
		requireThat(retried.reconciliation(), "reconciliation").isEqualTo(Reconciliation.EQUAL);
		requireThat(retried.hasCompleteCounts(), "hasCompleteCounts").isTrue();
		requireThat(tasks.total().tokensPerSuccess().orElseThrow(), "tokensPerSuccess").isEqualTo(330.0);
	}

	/**
	 * Verifies that a session that was interrupted and then resumed is charged once: its later, cumulative counts
	 * replace its earlier ones, and a request that both of its records report counts once.
	 */
	@Test
	public void resumedSessionIsChargedOnce()
	{
		TrialKey task = task("safety", 1);
		RequestUsage first = request("r1", 100, 0, 5, 1);
		RequestUsage second = request("r2", 120, 100, 10, 1);
		RequestUsage third = request("r3", 140, 120, 9, 1);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", task, null, null, List.of()),
			trialSession("t1", task, new TokenUsage(220, 100, 15, 2), "Read", List.of(first, second)),
			trialSession("t1", task, new TokenUsage(360, 220, 24, 3), "Read", List.of(second, third)));
		TaskUsageProfile tasks = tasks(records, Map.of(task, TaskProgress.of(Verdict.PASS, 1)));

		TaskUsage resumed = tasks.tasks().getFirst();
		requireThat(resumed.sessions().size(), "sessions").isEqualTo(1);
		requireThat(resumed.requests(), "requests").isEqualTo(List.of(first, second, third));
		requireThat(resumed.reported(), "reported").isEqualTo(new TokenUsage(360, 220, 24, 3));
		requireThat(resumed.observed(), "observed").isEqualTo(sum(List.of(first, second, third)));
		requireThat(resumed.reconciliation(), "reconciliation").isEqualTo(Reconciliation.EQUAL);
		requireThat(tasks.total().tokensPerSuccess().orElseThrow(), "tokensPerSuccess").isEqualTo(384.0);
	}

	/**
	 * Verifies that a request that two sessions of one task both report counts once among the task's requests, and
	 * that the difference from the sessions' counts that follows is shown, not removed.
	 */
	@Test
	public void requestOfTwoSessionsCountsOnce()
	{
		TrialKey task = task("safety", 1);
		RequestUsage first = request("r1", 100, 0, 10, 0);
		RequestUsage second = request("r2", 220, 100, 20, 0);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", task, new TokenUsage(100, 0, 10, 0), "Read", List.of(first)),
			trialSession("t2", task, new TokenUsage(320, 100, 30, 0), "Read", List.of(first, second)));
		TaskUsage repeated = tasks(records, Map.of(task, TaskProgress.of(Verdict.PASS, 2))).tasks().getFirst();

		requireThat(repeated.requests(), "requests").isEqualTo(List.of(first, second));
		requireThat(repeated.observed(), "observed").isEqualTo(new TokenUsage(320, 100, 30, 0));
		requireThat(repeated.reported(), "reported").isEqualTo(new TokenUsage(420, 100, 40, 0));
		requireThat(repeated.reconciliation(), "reconciliation").isEqualTo(Reconciliation.DIFFERENT);
	}

	/**
	 * Verifies that the cost of a task completed correctly leaves out a task whose requests add up to other counts than
	 * its sessions reported, which is a task whose request two of its sessions both report, so that the request is not
	 * charged twice. The report counts the tasks that it leaves out and says why, and the ratio is that of the tasks
	 * that remain.
	 */
	@Test
	public void costLeavesOutTaskWithReplayedRequest()
	{
		TrialKey replayed = task("safety", 1);
		TrialKey whole = task("safety", 2);
		RequestUsage replay = request("r1", 100, 0, 10, 0);
		RequestUsage single = request("r2", 300, 100, 40, 6);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", replayed, new TokenUsage(100, 0, 10, 0), "Read", List.of(replay)),
			trialSession("t2", replayed, new TokenUsage(100, 0, 10, 0), "Read", List.of(replay)),
			trialSession("t3", whole, new TokenUsage(300, 100, 40, 6), "Read", List.of(single)));
		TaskUsageProfile tasks = tasks(records, Map.of(replayed, TaskProgress.of(Verdict.PASS, 2),
			whole, TaskProgress.of(Verdict.PASS, 1)));

		TaskGroup total = tasks.total();
		requireThat(total.count(Reconciliation.DIFFERENT), "different").isEqualTo(1);
		requireThat(total.count(Reconciliation.EQUAL), "equal").isEqualTo(1);
		requireThat(total.tokensPerSuccess().orElseThrow(), "tokensPerSuccess").isEqualTo(340.0);
		requireThat(String.join("\n", tasks.render()), "text").
			contains("tokens per task completed correctly 340.0.").
			contains("Tasks left out of that ratio because their requests add up to other counts than their sessions " +
				"reported: 1.");
	}

	/**
	 * Verifies that a workload whose every task is left out of the cost of a task completed correctly, because its
	 * requests add up to other counts than its sessions reported, says that no task remains and how many it left out,
	 * although its sessions reported counts and its task completed correctly.
	 */
	@Test
	public void excludingEveryTaskIsReported()
	{
		TrialKey replayed = task("safety", 1);
		RequestUsage replay = request("r1", 100, 0, 10, 0);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", replayed, new TokenUsage(100, 0, 10, 0), "Read", List.of(replay)),
			trialSession("t2", replayed, new TokenUsage(100, 0, 10, 0), "Read", List.of(replay)));

		List<String> lines = tasks(records, Map.of(replayed, TaskProgress.of(Verdict.PASS, 2))).render();

		requireThat(lines, "lines").contains("  Workload safety (development, snapshot " + SNAPSHOT.hex() + "): " +
			"every task was left out because its requests add up to other counts than its sessions reported, so no " +
			"task remains and no tokens per task completed correctly are computed. Tasks left out: 1.");
		requireThat(String.join("\n", lines), "text").doesNotContain("no session reported token counts").
			doesNotContain("0 of 0");
	}

	/**
	 * Verifies that a workload whose sessions reported no counts says so, with the tasks completed correctly.
	 */
	@Test
	public void workloadWithoutCountsSaysSo()
	{
		TrialKey uncounted = task("safety", 1);
		List<SessionUsageRecord> records = List.of(trialSession("t1", uncounted, null, "Read", List.of()));

		List<String> lines = tasks(records, Map.of(uncounted, TaskProgress.of(Verdict.PASS, 1))).render();

		requireThat(lines, "lines").contains("  Workload safety (development, snapshot " + SNAPSHOT.hex() + "): no " +
			"session reported token counts, so no tokens per task completed correctly are computed. Tasks completed " +
			"correctly: 1 of 1. Tasks left out of that ratio because their requests add up to other counts than their " +
			"sessions reported: 0.");
	}

	/**
	 * Verifies that a task whose requests add up to less than its session reported, and a task whose harness reported
	 * no request, are counted as such: the requests keep the counts of the original records, and nothing spreads a
	 * session's counts over them.
	 */
	@Test
	public void differingTotalsStayVisible()
	{
		TrialKey partial = task("safety", 1);
		TrialKey whole = task("safety", 2);
		List<RequestUsage> requests = List.of(request("r1", 300, 0, 30, 0));
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", partial, new TokenUsage(500, 0, 50, 0), "Read", requests),
			trialSession("t2", whole, new TokenUsage(200, 0, 20, 0), "Read", List.of()));
		TaskUsageProfile tasks = tasks(records, Map.of(partial, TaskProgress.of(Verdict.PASS, 1),
			whole, TaskProgress.of(Verdict.PASS, 1)));

		TaskUsage first = tasks.tasks().getFirst();
		requireThat(first.requests(), "requests").isEqualTo(requests);
		requireThat(first.observed(), "observed").isEqualTo(new TokenUsage(300, 0, 30, 0));
		requireThat(first.reported(), "reported").isEqualTo(new TokenUsage(500, 0, 50, 0));
		requireThat(first.reconciliation(), "reconciliation").isEqualTo(Reconciliation.DIFFERENT);
		TaskUsage second = tasks.tasks().getLast();
		requireThat(second.observed(), "observedWithoutRequests").isNull();
		requireThat(second.reconciliation(), "reconciliationWithoutRequests").isEqualTo(Reconciliation.NO_REQUESTS);

		TaskGroup total = tasks.total();
		requireThat(total.count(Reconciliation.EQUAL), "equal").isEqualTo(0);
		requireThat(total.count(Reconciliation.DIFFERENT), "different").isEqualTo(1);
		requireThat(total.count(Reconciliation.NO_REQUESTS), "withoutRequests").isEqualTo(1);
		requireThat(total.reported(), "totalReported").isEqualTo(new TokenUsage(700, 0, 70, 0));
		requireThat(total.observed(), "totalObserved").isEqualTo(new TokenUsage(300, 0, 30, 0));
	}

	/**
	 * Verifies that a task whose requests add up to less than its session reported counts the requests that the harness
	 * recorded for the session's subagents, each once, when the task's requests then add up to the session's counts, so
	 * that the task enters the cost of a task completed correctly.
	 */
	@Test
	public void subagentRequestsCompleteTaskCounts()
	{
		TrialKey delegated = task("safety", 1);
		RequestUsage root = request("r1", 100, 0, 10, 2);
		RequestUsage first = request("s1", 200, 100, 30, 4);
		RequestUsage second = request("s2", 50, 0, 5, 0);
		TokenUsage reported = sum(List.of(root, first, second));
		List<SessionUsageRecord> records = List.of(trialSession("t1", delegated, reported, "Agent", List.of(root)).
			withSubagentRequests(List.of(root, first, second)));

		TaskUsageProfile tasks = tasks(records, Map.of(delegated, TaskProgress.of(Verdict.PASS, 1)));

		TaskUsage traced = tasks.tasks().getFirst();
		requireThat(traced.requests(), "requests").isEqualTo(List.of(root, first, second));
		requireThat(traced.observed(), "observed").isEqualTo(reported);
		requireThat(traced.reconciliation(), "reconciliation").isEqualTo(Reconciliation.EQUAL);
		requireThat(tasks.total().tokensPerSuccess().orElseThrow(), "tokensPerSuccess").
			isEqualTo((double) (reported.input() + reported.output()));
	}

	/**
	 * Verifies that the requests of a session's subagents are left out of a task unless the task's requests add up to
	 * its sessions' counts with them: a task whose counts differ with and without them stays left out of the cost with
	 * the requests that its harness reported, and a task whose requests already add up gains none.
	 */
	@Test
	public void incompleteSubagentRequestsAreLeftOut()
	{
		TrialKey short1 = task("safety", 1);
		TrialKey whole = task("safety", 2);
		RequestUsage root = request("r1", 300, 0, 30, 0);
		RequestUsage partial = request("s1", 100, 0, 10, 0);
		RequestUsage complete = request("r2", 200, 0, 20, 0);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", short1, new TokenUsage(500, 0, 50, 0), "Agent", List.of(root)).
				withSubagentRequests(List.of(partial)),
			trialSession("t2", whole, new TokenUsage(200, 0, 20, 0), "Agent", List.of(complete)).
				withSubagentRequests(List.of(request("s2", 40, 0, 4, 0))));

		TaskUsageProfile tasks = tasks(records, Map.of(short1, TaskProgress.of(Verdict.PASS, 1),
			whole, TaskProgress.of(Verdict.PASS, 1)));

		TaskUsage first = tasks.tasks().getFirst();
		requireThat(first.requests(), "differingRequests").isEqualTo(List.of(root));
		requireThat(first.reconciliation(), "differingReconciliation").isEqualTo(Reconciliation.DIFFERENT);
		TaskUsage second = tasks.tasks().getLast();
		requireThat(second.requests(), "equalRequests").isEqualTo(List.of(complete));
		requireThat(second.reconciliation(), "equalReconciliation").isEqualTo(Reconciliation.EQUAL);
		requireThat(tasks.total().excludedFromCost(), "excluded").isEqualTo(1);
		requireThat(tasks.total().tokensPerSuccess().orElseThrow(), "tokensPerSuccess").isEqualTo(220.0);
	}

	/**
	 * Verifies that a session recorded before and after it was resumed counts each request of its subagents once,
	 * although both records hold the requests that the subagents made before the resume.
	 */
	@Test
	public void resumedSessionCountsSubagentRequestsOnce()
	{
		TrialKey resumed = task("safety", 1);
		RequestUsage rootBefore = request("r1", 100, 0, 10, 0);
		RequestUsage subagentBefore = request("s1", 200, 0, 20, 0);
		RequestUsage rootAfter = request("r2", 400, 100, 40, 0);
		RequestUsage subagentAfter = request("s2", 800, 0, 80, 0);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", resumed, sum(List.of(rootBefore, subagentBefore)), "Agent", List.of(rootBefore)).
				withSubagentRequests(List.of(subagentBefore)),
			trialSession("t1", resumed, sum(List.of(rootBefore, subagentBefore, rootAfter, subagentAfter)), "Agent",
				List.of(rootAfter)).withSubagentRequests(List.of(subagentBefore, subagentAfter)));

		TaskUsage traced = tasks(records, Map.of(resumed, TaskProgress.of(Verdict.PASS, 1))).tasks().getFirst();

		requireThat(traced.requests(), "requests").
			isEqualTo(List.of(rootBefore, rootAfter, subagentBefore, subagentAfter));
		requireThat(traced.reconciliation(), "reconciliation").isEqualTo(Reconciliation.EQUAL);
	}

	/**
	 * Verifies that each task records whether its first request started cold or reused a cached prefix, and the first
	 * thing that its first session did, and that both stay unknown where no record shows them.
	 */
	@Test
	public void recordsCacheAndFirstAction()
	{
		TrialKey cold = task("safety", 1);
		TrialKey warm = task("safety", 2);
		TrialKey unknown = task("safety", 3);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", cold, new TokenUsage(250, 100, 15, 0), "Read",
				List.of(request("r1", 100, 0, 10, 0), request("r2", 150, 100, 5, 0))),
			trialSession("t2", cold, new TokenUsage(100, 90, 10, 0), "Bash", List.of(request("r3", 100, 90, 10, 0))),
			trialSession("t3", warm, new TokenUsage(100, 80, 10, 0), SessionUsageRecord.ANSWER,
				List.of(request("r4", 100, 80, 10, 0))),
			trialSession("t4", unknown, new TokenUsage(50, 0, 5, 0), null, List.of()));
		TaskUsageProfile tasks = tasks(records, Map.of());

		requireThat(tasks.tasks().get(0).cache(), "coldCache").isEqualTo(CacheCondition.COLD_START);
		requireThat(tasks.tasks().get(0).firstAction(), "coldFirstAction").isEqualTo("Read");
		requireThat(tasks.tasks().get(1).cache(), "warmCache").isEqualTo(CacheCondition.REUSED_PREFIX);
		requireThat(tasks.tasks().get(1).firstAction(), "warmFirstAction").isEqualTo(SessionUsageRecord.ANSWER);
		requireThat(tasks.tasks().get(2).cache(), "unknownCache").isEqualTo(CacheCondition.UNKNOWN);
		requireThat(tasks.tasks().get(2).firstAction(), "unknownFirstAction").isNull();

		TaskGroup total = tasks.total();
		requireThat(total.count(CacheCondition.COLD_START), "coldStart").isEqualTo(1);
		requireThat(total.count(CacheCondition.REUSED_PREFIX), "reusedPrefix").isEqualTo(1);
		requireThat(total.count(CacheCondition.UNKNOWN), "unknownCacheCount").isEqualTo(1);
		requireThat(total.firstActions(), "firstActions").isEqualTo(Map.of("Read", 1, SessionUsageRecord.ANSWER, 1));
		requireThat(total.withoutFirstAction(), "withoutFirstAction").isEqualTo(1);
	}

	/**
	 * Verifies that the tasks of one workload are reported together, with how far the tokens of its tasks vary, so
	 * that only comparable tasks are compared.
	 */
	@Test
	public void workloadsHoldComparableTasks()
	{
		TrialKey safetyPassed = task("safety", 1);
		TrialKey safetyFailed = task("safety", 2);
		TrialKey formatting = task("formatting", 1);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", safetyPassed, new TokenUsage(300, 0, 40, 0), "Read", List.of()),
			trialSession("t2", safetyFailed, new TokenUsage(500, 0, 60, 0), "Read", List.of()),
			trialSession("t3", formatting, new TokenUsage(100, 0, 10, 0), "Read", List.of()));
		TaskUsageProfile tasks = tasks(records, Map.of(safetyPassed, TaskProgress.of(Verdict.PASS, 1),
			safetyFailed, TaskProgress.of(Verdict.FAIL, 1), formatting, TaskProgress.of(Verdict.PASS, 1)));

		Map<SequenceGroup, TaskGroup> workloads = tasks.workloads();
		SequenceGroup safetyWorkload = new SequenceGroup("safety", Purpose.DEVELOPMENT, SNAPSHOT);
		SequenceGroup formattingWorkload = new SequenceGroup("formatting", Purpose.DEVELOPMENT, SNAPSHOT);
		requireThat(List.copyOf(workloads.keySet()), "workloads").
			isEqualTo(List.of(formattingWorkload, safetyWorkload));
		TaskGroup safety = workloads.get(safetyWorkload);
		requireThat(safety.tasks().size(), "safetyTasks").isEqualTo(2);
		requireThat(safety.tokensPerSuccess().orElseThrow(), "safetyTokensPerSuccess").isEqualTo(900.0);
		requireThat(safety.withCompleteCounts(), "safetyWithCompleteCounts").isEqualTo(2);
		requireThat(safety.variationTasks(), "safetyVariationTasks").isEqualTo(1);
		requireThat(safety.leastTokens().orElseThrow(), "safetyLeastTokens").isEqualTo(340L);
		requireThat(safety.mostTokens().orElseThrow(), "safetyMostTokens").isEqualTo(340L);
		TaskGroup other = workloads.get(formattingWorkload);
		requireThat(other.tokensPerSuccess().orElseThrow(), "formattingTokensPerSuccess").isEqualTo(110.0);
		requireThat(other.leastTokens().orElseThrow(), "formattingLeastTokens").isEqualTo(110L);
		requireThat(other.mostTokens().orElseThrow(), "formattingMostTokens").isEqualTo(110L);
		requireThat(tasks.total().tokensPerSuccess().orElseThrow(), "tokensPerSuccess").isEqualTo(505.0);
	}

	/**
	 * Verifies that a task records the tool calls of its sessions and its model requests: the tool calls of a
	 * session that two records describe count once, a retry adds its own, and a session whose records show no count
	 * adds none and is counted apart instead of being counted as no tool call.
	 */
	@Test
	public void taskRecordsToolCallsAndRequests()
	{
		TrialKey retried = task("safety", 1);
		TrialKey unobserved = task("safety", 2);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", retried, null, null, List.of()),
			trialSession("t1", retried, new TokenUsage(300, 100, 40, 6), "Read",
				List.of(request("r1", 100, 0, 10, 2), request("r2", 200, 100, 30, 4))).withToolCalls(3),
			trialSession("t2", retried, new TokenUsage(100, 0, 10, 0), "Bash", List.of(request("r3", 100, 0, 10, 0))).
				withToolCalls(2),
			trialSession("t3", unobserved, new TokenUsage(50, 0, 5, 0), null, List.of()));
		TaskUsageProfile tasks = tasks(records, Map.of());

		TaskUsage first = tasks.tasks().get(0);
		requireThat(first.toolCalls(), "toolCalls").isEqualTo(5);
		requireThat(first.sessionsWithoutToolCalls(), "sessionsWithoutToolCalls").isEqualTo(0);
		requireThat(first.modelRequests(), "modelRequests").isEqualTo(3);
		TaskUsage second = tasks.tasks().get(1);
		requireThat(second.toolCalls(), "unobservedToolCalls").isEqualTo(0);
		requireThat(second.sessionsWithoutToolCalls(), "unobservedSessions").isEqualTo(1);
		requireThat(second.modelRequests(), "unobservedRequests").isEqualTo(0);
		TaskGroup total = tasks.total();
		requireThat(total.toolCalls(), "totalToolCalls").isEqualTo(5);
		requireThat(total.sessionsWithoutToolCalls(), "totalSessionsWithout").isEqualTo(1);
		requireThat(total.requests(), "totalRequests").isEqualTo(3);
	}

	/**
	 * Verifies that variation is the least and most tokens among the tasks of a workload that completed correctly:
	 * a task that failed or has no outcome is left out however many tokens it used, and so is a completed task with a
	 * session without counts.
	 */
	@Test
	public void variationIsAmongTasksCompletedCorrectly()
	{
		TrialKey cheap = task("safety", 1);
		TrialKey dear = task("safety", 2);
		TrialKey failed = task("safety", 3);
		TrialKey unfinished = task("safety", 4);
		TrialKey partial = task("safety", 5);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", cheap, new TokenUsage(100, 0, 10, 0), "Read", List.of()),
			trialSession("t2", dear, new TokenUsage(300, 0, 40, 0), "Read", List.of()),
			trialSession("t3", failed, new TokenUsage(5_000, 0, 600, 0), "Read", List.of()),
			trialSession("t4", unfinished, new TokenUsage(9_000, 0, 900, 0), "Read", List.of()),
			trialSession("t5", partial, null, null, List.of()));
		TaskUsageProfile tasks = tasks(records, Map.of(cheap, TaskProgress.of(Verdict.PASS, 1),
			dear, TaskProgress.of(Verdict.PASS, 1), failed, TaskProgress.of(Verdict.FAIL, 1),
			unfinished, TaskProgress.of(null, 1), partial, TaskProgress.of(Verdict.PASS, 1)));

		TaskGroup safety = tasks.workloads().values().iterator().next();
		requireThat(safety.variationTasks(), "variationTasks").isEqualTo(2);
		requireThat(safety.leastTokens().orElseThrow(), "least").isEqualTo(110L);
		requireThat(safety.mostTokens().orElseThrow(), "most").isEqualTo(340L);
		requireThat(safety.withCompleteCounts(), "withCompleteCounts").isEqualTo(4);

		List<SessionUsageRecord> onlyFailed = List.of(
			trialSession("t3", failed, new TokenUsage(5_000, 0, 600, 0), "Read", List.of()));
		TaskGroup none = tasks(onlyFailed, Map.of(failed, TaskProgress.of(Verdict.FAIL, 1))).total();
		requireThat(none.variationTasks(), "noneVariationTasks").isEqualTo(0);
		requireThat(none.leastTokens().isPresent(), "noneLeastPresent").isFalse();
		requireThat(none.mostTokens().isPresent(), "noneMostPresent").isFalse();
	}

	/**
	 * Verifies that a trial session whose record names no trial belongs to no task and is counted apart, and that an
	 * evaluator session is not counted with it.
	 */
	@Test
	public void trialSessionWithoutTaskCountsApart()
	{
		List<SessionUsageRecord> records = List.of(
			record("s1", OptimizationStage.DEVELOPMENT, "trial", null, "m1", "e1", new TokenUsage(300, 0, 40, 0)),
			record("e1", OptimizationStage.DEVELOPMENT, "evaluator", "assertion-evaluator-low", "m1", "e1",
				new TokenUsage(1_000, 0, 200, 0)));
		TaskUsageProfile tasks = tasks(records, Map.of());

		requireThat(tasks.tasks(), "tasks").isEmpty();
		requireThat(tasks.sessionsWithoutTask(), "sessionsWithoutTask").isEqualTo(1);
		requireThat(tasks.render(), "lines").isEqualTo(List.of(
			"Usage by task. A task is one trial with every session that ran it; an evaluator or author session " +
				"belongs to no task. Tasks: 0. Completed correctly: 0. Failed: 0. Without an outcome: 0. Without a " +
				"trial record: 0.",
			"  Trial sessions whose records name no task, which no task counts: 1."));
	}

	/**
	 * Verifies that a task that a usage record names and no trial record describes keeps an unknown outcome, which
	 * is not taken for a failure or a success.
	 */
	@Test
	public void taskWithoutTrialRecordIsUnknown()
	{
		TrialKey task = task("safety", 1);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", task, new TokenUsage(300, 0, 40, 0), "Read", List.of()));
		TaskUsageProfile tasks = tasks(records, Map.of());

		TaskUsage unknown = tasks.tasks().getFirst();
		requireThat(unknown.outcome(), "outcome").isEqualTo(TaskOutcome.UNKNOWN);
		requireThat(unknown.endedSessions(), "endedSessions").isNull();
		TaskGroup total = tasks.total();
		requireThat(total.count(TaskOutcome.UNKNOWN), "unknown").isEqualTo(1);
		requireThat(total.count(TaskOutcome.FAILED), "failed").isEqualTo(0);
		requireThat(total.count(TaskOutcome.COMPLETED_CORRECTLY), "completedCorrectly").isEqualTo(0);
		requireThat(total.tokensPerSuccess().isPresent(), "hasTokensPerSuccess").isFalse();
	}

	/**
	 * Verifies the lines that the text report adds for the tasks, each number with what it is out of, and that the
	 * lines of the breakdown by stage and by role stay as they are without the tasks.
	 */
	@Test
	public void rendersTaskLines()
	{
		TrialKey passed = task("safety", 1);
		TrialKey failed = task("safety", 2);
		TrialKey unrecorded = task("safety", 3);
		List<SessionUsageRecord> records = List.of(
			trialSession("t1", passed, new TokenUsage(300, 100, 40, 6), "Read",
				List.of(request("r1", 100, 0, 10, 2), request("r2", 200, 100, 30, 4))).withToolCalls(3),
			trialSession("t2", failed, new TokenUsage(500, 0, 60, 0), SessionUsageRecord.ANSWER, List.of()));
		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, records, Map.of(),
			Map.of(passed, TaskProgress.of(Verdict.PASS, 1), failed, TaskProgress.of(Verdict.FAIL, 1),
				unrecorded, TaskProgress.of(null, 1)));

		requireThat(profile.tasks().render(), "lines").isEqualTo(List.of(
			"Usage by task. A task is one trial with every session that ran it; an evaluator or author session " +
				"belongs to no task. Tasks: 3. Completed correctly: 1. Failed: 1. Without an outcome: 1. Without a " +
				"trial record: 0.",
			"  Trial sessions of those tasks: 2. Sessions without token counts: 0. Tasks without a usage record: 1, " +
				"of which the trial record of 1 says that a session ended.",
			"  Tokens that those sessions reported: input 800 (cached 100, uncached 700), output 100 (reasoning 6).",
			"  Requests whose own counts the harnesses reported: 2, with input 300 (cached 100, uncached 200), " +
				"output 40 (reasoning 6).",
			"  Tool calls of those sessions: 3, from the 1 sessions whose records show how many. Sessions whose " +
				"records show no tool call count, which add none: 1.",
			"  Tasks whose requests add up to their sessions' counts: 1. Whose requests add up to other counts: 0. " +
				"With session counts and no request counts: 1. Without session counts: 1.",
			"  Workload safety (development, snapshot " + SNAPSHOT.hex() + "): tokens per task completed correctly " +
				"900.0. That is the 900 input and output tokens that the sessions of the tasks counted reported, " +
				"failed and unfinished tasks included, divided by the 1 completed correctly. Tasks counted: 3. A " +
				"session without counts and a task without a usage record add no tokens. Tasks left out of that " +
				"ratio because their requests add up to other counts than their sessions reported: 0.",
			"  Workload safety (development, snapshot " + SNAPSHOT.hex() + "): tool calls 3, from the 1 sessions " +
				"whose records show how many; sessions that show none: 1. Model requests whose counts the harness " +
				"reported: 2. Variation is the least and most input and output tokens of one task completed " +
				"correctly whose every session has counts; a task that failed or has no outcome is left out. Tasks " +
				"compared: 1, least 340, most 340.",
			"  Cache at the first request of each task's first session: cold start 1, reused cached prefix 0, " +
				"unknown 2.",
			"  First action of each task's first session, by number of tasks: Read 1, answer 1, unknown 1.",
			"  Workloads: 1. A workload is the tasks that share a cell (prompt test and trial profile), a purpose and " +
				"a snapshot. The JSON status holds these numbers for each workload."));

		List<String> lines = profile.render();
		List<String> taskLines = profile.tasks().render();
		int start = Collections.indexOfSubList(lines, taskLines);
		requireThat(start, "start").isPositive();
		List<String> otherLines = new ArrayList<>(lines.subList(0, start));
		otherLines.addAll(lines.subList(start + taskLines.size(), lines.size()));
		TokenUsageProfile withoutTasks = TokenUsageProfile.of(BINDINGS, List.of(
			record("t1", OptimizationStage.DEVELOPMENT, "trial", null, "m1", "e1", new TokenUsage(300, 100, 40, 6)),
			record("t2", OptimizationStage.DEVELOPMENT, "trial", null, "m1", "e1", new TokenUsage(500, 0, 60, 0))));
		List<String> expected = new ArrayList<>(withoutTasks.render());
		expected.removeAll(withoutTasks.tasks().render());
		requireThat(otherLines, "otherLines").isEqualTo(expected);
	}
}
