package com.holdmyspot.cat.common.optimizer.report.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.SliceReports;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.report.ReportEvidence;
import com.holdmyspot.cat.common.optimizer.report.StatusReport;
import com.holdmyspot.cat.common.optimizer.report.TaskProgress;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile;
import com.holdmyspot.cat.common.optimizer.report.TrialProgress;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that the status report carries the token usage profile.
 */
public final class TokenUsageReportTest
{
	private static final Map<Harness, TrialProfile> BINDINGS = Map.of(Harness.CLAUDE, new TrialProfile("m1", "e1"));
	private static final Sha256 SNAPSHOT = Sha256.of("candidate".getBytes(UTF_8));

	/**
	 * Creates the test.
	 */
	public TokenUsageReportTest()
	{
	}

	/**
	 * Returns a profile of three sessions: an evaluator and a trial with counts, and a trial without counts or an ID.
	 *
	 * @return the profile
	 */
	private static TokenUsageProfile profile()
	{
		return TokenUsageProfile.of(BINDINGS, List.of(
			new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.PROMPT_CERTIFICATION, "evaluator", null, "s1", "m1",
			"e1",
				new TokenUsage(1_000, 400, 200, 0)),
			new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT, "trial", null, "s2", "m2", "e2",
				new TokenUsage(3_000, 0, 500, 0)),
			new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT, "trial", null, null, "m2", "e2",
				null)));
	}

	/**
	 * The status report holds the evidence's profile, and holds none if the evidence has none.
	 */
	@Test
	public void reportHoldsTheEvidencesProfile()
	{
		// Requirement: R-E17
		TokenUsageProfile profile = profile();
		StatusReport with = StatusReport.of(new Builder().build(), ReportEvidence.NONE.withTokenUsage(profile));
		requireThat(with.tokenUsage(), "tokenUsage").isEqualTo(profile);

		StatusReport without = StatusReport.of(new Builder().build(), ReportEvidence.NONE);
		requireThat(without.tokenUsage(), "withoutTokenUsage").isNull();

		StatusReport awaiting = SliceReports.awaiting(with, with.status(), "a decision");
		requireThat(awaiting.tokenUsage(), "awaitingTokenUsage").isEqualTo(profile);
	}

	/**
	 * The text status shows the profile, and shows none without sessions.
	 */
	@Test
	public void summaryShowsTheProfile()
	{
		// Requirement: R-E17
		StatusReport report = StatusReport.of(new Builder().build(), ReportEvidence.NONE.withTokenUsage(profile()));
		String summary = report.summary(ZoneOffset.UTC);
		requireThat(summary, "summary").contains("Token usage profile: 2 of 3 sessions reported token counts").
			contains("  prompt certification: 1 session").contains("  development: 2 sessions").
			contains("Sessions without token counts").contains("Sessions on the claude xhigh binding, m1 at e1:");

		StatusReport empty = StatusReport.of(new Builder().build(),
			ReportEvidence.NONE.withTokenUsage(TokenUsageProfile.of(BINDINGS, List.of())));
		requireThat(empty.summary(ZoneOffset.UTC), "emptySummary").doesNotContain("Token usage profile");
		StatusReport none = StatusReport.of(new Builder().build(), ReportEvidence.NONE);
		requireThat(none.summary(ZoneOffset.UTC), "noneSummary").doesNotContain("Token usage profile");
	}

	/**
	 * The JSON status carries the profile's totals, stages, subjects, sessions without counts and xhigh counts, and
	 * carries null without a profile.
	 */
	@Test
	public void jsonCarriesTheProfile()
	{
		// Requirement: R-E17
		StatusReport report = StatusReport.of(new Builder().build(), ReportEvidence.NONE.withTokenUsage(profile()));
		JsonNode json = report.toJson(JsonMapper.builder().build()).get("token_usage");

		JsonNode total = json.get("total");
		requireThat(total.get("sessions").asInt(), "totalSessions").isEqualTo(3);
		requireThat(total.get("counted").asInt(), "totalCounted").isEqualTo(2);
		requireThat(total.get("input").asLong(), "totalInput").isEqualTo(4_000L);
		requireThat(total.get("cached_input").asLong(), "totalCachedInput").isEqualTo(400L);
		requireThat(total.get("output").asLong(), "totalOutput").isEqualTo(700L);
		requireThat(total.get("tokens").asLong(), "totalTokens").isEqualTo(4_700L);

		List<String> stages = json.get("stages").valueStream().map(stage -> stage.get("stage").asString()).toList();
		requireThat(stages, "stages").isEqualTo(List.of("development", "prompt_certification"));
		JsonNode development = json.get("stages").get(0);
		requireThat(development.get("sessions").asInt(), "developmentSessions").isEqualTo(2);
		requireThat(Math.abs(development.get("token_share").asDouble() - 3_500.0 / 4_700.0), "tokenShareError").
			isLessThan(1e-9);

		JsonNode stageSubject = json.get("stage_subjects").get(0);
		requireThat(stageSubject.get("stage").asString(), "stageSubjectStage").isEqualTo("development");
		requireThat(stageSubject.get("role").asString(), "stageSubjectRole").isEqualTo("trial");
		requireThat(stageSubject.get("agent").isNull(), "stageSubjectAgent").isTrue();
		requireThat(stageSubject.get("model").asString(), "stageSubjectModel").isEqualTo("m2");
		requireThat(stageSubject.get("effort").asString(), "stageSubjectEffort").isEqualTo("e2");

		requireThat(json.get("subjects").size(), "subjects").isEqualTo(2);

		JsonNode without = json.get("without_counts");
		requireThat(without.size(), "withoutCounts").isEqualTo(1);
		requireThat(without.get(0).get("stage").asString(), "withoutStage").isEqualTo("development");
		requireThat(without.get(0).get("session_id").isNull(), "withoutSessionId").isTrue();
		requireThat(json.get("without_session_id").asInt(), "withoutSessionIdCount").isEqualTo(1);

		JsonNode xhigh = json.get("xhigh").get("claude");
		requireThat(xhigh.get("model").asString(), "xhighModel").isEqualTo("m1");
		requireThat(xhigh.get("effort").asString(), "xhighEffort").isEqualTo("e1");
		JsonNode xhighTotal = xhigh.get("total");
		requireThat(xhighTotal.get("started").asInt(), "xhighStarted").isEqualTo(3);
		requireThat(xhighTotal.get("xhigh").asInt(), "xhighXhigh").isEqualTo(1);
		requireThat(xhighTotal.get("unclassified").asInt(), "xhighUnclassified").isEqualTo(0);
		requireThat(xhigh.get("roles").get("evaluator").get("xhigh").asInt(), "evaluatorXhigh").isEqualTo(1);
		requireThat(xhigh.get("roles").get("trial").get("started").asInt(), "trialStarted").isEqualTo(2);

		StatusReport none = StatusReport.of(new Builder().build(), ReportEvidence.NONE);
		requireThat(none.toJson(JsonMapper.builder().build()).get("token_usage").isNull(), "noneNull").isTrue();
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
	 * Creates a record of a trial session.
	 *
	 * @param sessionId   the harness session ID
	 * @param task        the trial that the session ran
	 * @param usage       the counts that the session reported
	 * @param firstAction the first thing that the session did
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
	 * Returns a profile of four tasks in two workloads: in the {@code safety} cell a task that passed and whose two
	 * requests add up to its session's counts, a task that failed and whose harness reported no request, and a task
	 * without an outcome or a usage record whose trial record says that a session ended; in the {@code formatting}
	 * cell a task that passed. An evaluator session belongs to none of them.
	 *
	 * @return the profile
	 */
	private static TokenUsageProfile profileWithTasks()
	{
		TrialKey passed = task("safety", 1);
		TrialKey failed = task("safety", 2);
		TrialKey unrecorded = task("safety", 3);
		TrialKey other = task("formatting", 1);
		return TokenUsageProfile.of(BINDINGS, List.of(
			trialSession("t1", passed, new TokenUsage(300, 100, 40, 6), "Read", List.of(
				new RequestUsage("r1", new TokenUsage(100, 0, 10, 2)),
				new RequestUsage("r2", new TokenUsage(200, 100, 30, 4)))).withToolCalls(3),
			trialSession("t2", failed, new TokenUsage(500, 0, 60, 0), SessionUsageRecord.ANSWER, List.of()).
				withToolCalls(2),
			trialSession("t3", other, new TokenUsage(100, 0, 10, 0), "Read", List.of()),
			new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT, "evaluator", null, "s1", "m1", "e1",
				new TokenUsage(1_000, 400, 200, 0))),
			Map.of(), Map.of(passed, TaskProgress.of(Verdict.PASS, 1), failed, TaskProgress.of(Verdict.FAIL, 1),
				unrecorded, TaskProgress.of(null, 1), other, TaskProgress.of(Verdict.PASS, 1)));
	}

	/**
	 * The text status shows the usage by task after the breakdown by stage and by role.
	 */
	@Test
	public void summaryShowsTheTasks()
	{
		StatusReport report = StatusReport.of(new Builder().build(),
			ReportEvidence.NONE.withTokenUsage(profileWithTasks()));
		String summary = report.summary(ZoneOffset.UTC);
		requireThat(summary, "summary").contains("Token usage profile: 4 of 4 sessions reported token counts").
			contains("Tasks: 4. Completed correctly: 2. Failed: 1. Without an outcome: 1. Without a trial record: 0.").
			contains("  Workload formatting (development, snapshot " + SNAPSHOT.hex() + "): tokens per task completed " +
				"correctly 110.0. That is the 110 input and output tokens that the sessions of the tasks counted " +
				"reported, failed and unfinished tasks included, divided by the 1 completed correctly. Tasks counted: " +
				"1.").
			contains("  Workload safety (development, snapshot " + SNAPSHOT.hex() + "): tokens per task completed " +
				"correctly 900.0. That is the 900 input and output tokens that the sessions of the tasks counted " +
				"reported, failed and unfinished tasks included, divided by the 1 completed correctly. Tasks counted: " +
				"3.").
			contains("  Tool calls of those sessions: 5, from the 2 sessions whose records show how many. Sessions whose " +
				"records show no tool call count, which add none: 1.").
			contains("  Workload safety (development, snapshot " + SNAPSHOT.hex() + "): tool calls 5, from the 2 " +
				"sessions whose records show how many; sessions that show none: 0. Model requests whose counts the " +
				"harness reported: 2. Variation is the least and most input and output tokens of one task completed " +
				"correctly whose every session has counts; a task that failed or has no outcome is left out. Tasks " +
				"compared: 1, least 340, most 340.").
			doesNotContain("505.0").doesNotContain("over every workload");
	}

	/**
	 * The JSON status carries the usage by task for the campaign and for each workload: every count with the tasks
	 * and sessions that it is out of, the session counts and the request counts apart, and null where nothing was
	 * observed.
	 */
	@Test
	public void jsonCarriesTheTasks()
	{
		StatusReport report = StatusReport.of(new Builder().build(),
			ReportEvidence.NONE.withTokenUsage(profileWithTasks()));
		JsonNode json = report.toJson(JsonMapper.builder().build()).get("token_usage").path("tasks");
		requireThat(json.isObject(), "hasTasks").isTrue();
		requireThat(json.get("sessions_without_task").asInt(), "sessionsWithoutTask").isEqualTo(0);

		JsonNode total = json.get("total");
		requireThat(total.get("tasks").asInt(), "tasks").isEqualTo(4);
		requireThat(total.get("completed_correctly").asInt(), "completedCorrectly").isEqualTo(2);
		requireThat(total.get("failed").asInt(), "failed").isEqualTo(1);
		requireThat(total.get("incomplete").asInt(), "incomplete").isEqualTo(1);
		requireThat(total.get("unknown_outcome").asInt(), "unknownOutcome").isEqualTo(0);
		requireThat(total.get("without_usage_record").asInt(), "withoutUsageRecord").isEqualTo(1);
		requireThat(total.get("ended_without_usage_record").asInt(), "endedWithoutUsageRecord").isEqualTo(1);
		requireThat(total.get("with_session_without_counts").asInt(), "withSessionWithoutCounts").isEqualTo(0);
		requireThat(total.get("sessions").asInt(), "sessions").isEqualTo(3);
		requireThat(total.get("sessions_without_counts").asInt(), "sessionsWithoutCounts").isEqualTo(0);
		JsonNode reported = total.get("reported");
		requireThat(reported.get("input").asLong(), "reportedInput").isEqualTo(900L);
		requireThat(reported.get("cached_input").asLong(), "reportedCachedInput").isEqualTo(100L);
		requireThat(reported.get("uncached_input").asLong(), "reportedUncachedInput").isEqualTo(800L);
		requireThat(reported.get("output").asLong(), "reportedOutput").isEqualTo(110L);
		requireThat(reported.get("reasoning_output").asLong(), "reportedReasoningOutput").isEqualTo(6L);
		requireThat(total.get("requests").asInt(), "requests").isEqualTo(2);
		JsonNode observed = total.get("observed");
		requireThat(observed.get("input").asLong(), "observedInput").isEqualTo(300L);
		requireThat(observed.get("cached_input").asLong(), "observedCachedInput").isEqualTo(100L);
		requireThat(observed.get("uncached_input").asLong(), "observedUncachedInput").isEqualTo(200L);
		requireThat(observed.get("output").asLong(), "observedOutput").isEqualTo(40L);
		requireThat(observed.get("reasoning_output").asLong(), "observedReasoningOutput").isEqualTo(6L);
		JsonNode reconciliation = total.get("reconciliation");
		requireThat(reconciliation.get("equal").asInt(), "equal").isEqualTo(1);
		requireThat(reconciliation.get("different").asInt(), "different").isEqualTo(0);
		requireThat(reconciliation.get("no_requests").asInt(), "noRequests").isEqualTo(2);
		requireThat(reconciliation.get("no_counts").asInt(), "noCounts").isEqualTo(1);
		requireThat(total.get("tokens_per_success").asDouble(), "tokensPerSuccess").isEqualTo(505.0);
		JsonNode cache = total.get("cache");
		requireThat(cache.get("cold_start").asInt(), "coldStart").isEqualTo(1);
		requireThat(cache.get("reused_prefix").asInt(), "reusedPrefix").isEqualTo(0);
		requireThat(cache.get("unknown").asInt(), "unknownCache").isEqualTo(3);
		List<String> firstActions = total.get("first_actions").valueStream().
			map(action -> action.get("action").asString() + "=" + action.get("tasks").asInt()).
			toList();
		requireThat(firstActions, "firstActions").isEqualTo(List.of("Read=2", "answer=1"));
		requireThat(total.get("without_first_action").asInt(), "withoutFirstAction").isEqualTo(1);
		requireThat(total.get("with_complete_counts").asInt(), "withCompleteCounts").isEqualTo(3);
		requireThat(total.get("variation_tasks").asInt(), "variationTasks").isEqualTo(2);
		requireThat(total.get("least_tokens").asLong(), "leastTokens").isEqualTo(110L);
		requireThat(total.get("most_tokens").asLong(), "mostTokens").isEqualTo(340L);
		requireThat(total.get("tool_calls").asInt(), "toolCalls").isEqualTo(5);
		requireThat(total.get("sessions_without_tool_calls").asInt(), "sessionsWithoutToolCalls").isEqualTo(1);

		JsonNode workloads = json.get("workloads");
		requireThat(workloads.size(), "workloads").isEqualTo(2);
		JsonNode formatting = workloads.get(0);
		requireThat(formatting.get("cell").asString(), "formattingCell").isEqualTo("formatting");
		requireThat(formatting.get("purpose").asString(), "formattingPurpose").isEqualTo("development");
		requireThat(formatting.get("snapshot").asString(), "formattingSnapshot").isEqualTo(SNAPSHOT.hex());
		requireThat(formatting.get("tasks").asInt(), "formattingTasks").isEqualTo(1);
		requireThat(formatting.get("tokens_per_success").asDouble(), "formattingTokensPerSuccess").isEqualTo(110.0);
		JsonNode safety = workloads.get(1);
		requireThat(safety.get("cell").asString(), "safetyCell").isEqualTo("safety");
		requireThat(safety.get("tasks").asInt(), "safetyTasks").isEqualTo(3);
		requireThat(safety.get("completed_correctly").asInt(), "safetyCompletedCorrectly").isEqualTo(1);
		requireThat(safety.get("tokens_per_success").asDouble(), "safetyTokensPerSuccess").isEqualTo(900.0);
		requireThat(safety.get("variation_tasks").asInt(), "safetyVariationTasks").isEqualTo(1);
		requireThat(safety.get("least_tokens").asLong(), "safetyLeastTokens").isEqualTo(340L);
		requireThat(safety.get("most_tokens").asLong(), "safetyMostTokens").isEqualTo(340L);
		requireThat(safety.get("tool_calls").asInt(), "safetyToolCalls").isEqualTo(5);
	}

	/**
	 * The JSON status lists the model requests of each task that has any, each with its own counts, so that the counts
	 * of the requests can be added up and compared with the observed total, and lists no request for a task whose
	 * harness reported none.
	 */
	@Test
	public void jsonListsTheRequestsOfEachTask()
	{
		StatusReport report = StatusReport.of(new Builder().build(),
			ReportEvidence.NONE.withTokenUsage(profileWithTasks()));
		JsonNode tasks = report.toJson(JsonMapper.builder().build()).get("token_usage").path("tasks");
		JsonNode byTask = tasks.path("by_task");
		requireThat(byTask.size(), "tasks").isEqualTo(4);

		JsonNode formatting = byTask.get(0);
		requireThat(formatting.get("cell").asString(), "formattingCell").isEqualTo("formatting");
		requireThat(formatting.get("requests").size(), "formattingRequests").isEqualTo(0);
		requireThat(formatting.get("model_requests").asInt(), "formattingModelRequests").isEqualTo(0);
		requireThat(formatting.get("tool_calls").asInt(), "formattingToolCalls").isEqualTo(0);
		requireThat(formatting.get("sessions_without_tool_calls").asInt(), "formattingSessionsWithout").isEqualTo(1);
		JsonNode passed = byTask.get(1);
		requireThat(passed.get("cell").asString(), "passedCell").isEqualTo("safety");
		requireThat(passed.get("sequence").asLong(), "passedSequence").isEqualTo(1L);
		requireThat(passed.get("outcome").asString(), "passedOutcome").isEqualTo("completed_correctly");
		JsonNode requests = passed.get("requests");
		requireThat(requests.size(), "passedRequests").isEqualTo(2);
		requireThat(passed.get("model_requests").asInt(), "passedModelRequests").isEqualTo(2);
		requireThat(passed.get("tool_calls").asInt(), "passedToolCalls").isEqualTo(3);
		requireThat(passed.get("sessions_without_tool_calls").asInt(), "passedSessionsWithout").isEqualTo(0);
		JsonNode first = requests.get(0);
		requireThat(first.get("id").asString(), "firstId").isEqualTo("r1");
		requireThat(first.get("input").asLong(), "firstInput").isEqualTo(100L);
		requireThat(first.get("cached_input").asLong(), "firstCachedInput").isEqualTo(0L);
		requireThat(first.get("uncached_input").asLong(), "firstUncachedInput").isEqualTo(100L);
		requireThat(first.get("output").asLong(), "firstOutput").isEqualTo(10L);
		requireThat(first.get("reasoning_output").asLong(), "firstReasoningOutput").isEqualTo(2L);
		JsonNode second = requests.get(1);
		requireThat(second.get("id").asString(), "secondId").isEqualTo("r2");
		requireThat(second.get("cached_input").asLong(), "secondCachedInput").isEqualTo(100L);
		requireThat(second.get("uncached_input").asLong(), "secondUncachedInput").isEqualTo(100L);

		JsonNode observed = tasks.get("total").get("observed");
		for (String count : List.of("input", "cached_input", "uncached_input", "output", "reasoning_output"))
		{
			long sum = 0;
			for (JsonNode row : byTask.valueStream().flatMap(task -> task.get("requests").valueStream()).toList())
				sum += row.get(count).asLong();
			requireThat(sum, "sum(" + count + ")").isEqualTo(observed.get(count).asLong());
		}
	}

	/**
	 * The JSON status states how many tasks the tokens per task completed correctly leaves out because their requests
	 * add up to other counts than their sessions reported, for the campaign and for the workload that holds them.
	 */
	@Test
	public void jsonStatesTasksLeftOutOfCost()
	{
		TrialKey replayed = task("safety", 1);
		TrialKey whole = task("safety", 2);
		RequestUsage replay = new RequestUsage("r1", new TokenUsage(100, 0, 10, 0));
		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, List.of(
			trialSession("t1", replayed, new TokenUsage(100, 0, 10, 0), "Read", List.of(replay)),
			trialSession("t2", replayed, new TokenUsage(100, 0, 10, 0), "Read", List.of(replay)),
			trialSession("t3", whole, new TokenUsage(300, 100, 40, 6), "Read",
				List.of(new RequestUsage("r2", new TokenUsage(300, 100, 40, 6))))),
			Map.of(), Map.of(replayed, TaskProgress.of(Verdict.PASS, 2), whole, TaskProgress.of(Verdict.PASS, 1)));
		StatusReport report = StatusReport.of(new Builder().build(), ReportEvidence.NONE.withTokenUsage(profile));
		JsonNode json = report.toJson(JsonMapper.builder().build()).get("token_usage").path("tasks");

		JsonNode total = json.get("total");
		requireThat(total.get("excluded_from_tokens_per_success").asInt(), "excluded").isEqualTo(1);
		requireThat(total.get("tokens_per_success").asDouble(), "tokensPerSuccess").isEqualTo(340.0);
		JsonNode safety = json.get("workloads").get(0);
		requireThat(safety.get("excluded_from_tokens_per_success").asInt(), "safetyExcluded").isEqualTo(1);
		requireThat(safety.get("tokens_per_success").asDouble(), "safetyTokensPerSuccess").isEqualTo(340.0);
	}

	/**
	 * Trial records that could not be read leave every task without an outcome, and both forms of the report state that
	 * with the reason while the rest of the usage report still shows.
	 */
	@Test
	public void statesUnreadableTrialRecords()
	{
		TrialKey first = task("safety", 1);
		TrialKey second = task("safety", 2);
		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, List.of(
			trialSession("t1", first, new TokenUsage(300, 100, 40, 6), "Read",
				List.of(new RequestUsage("r1", new TokenUsage(300, 100, 40, 6)))),
			trialSession("t2", second, new TokenUsage(500, 0, 60, 0), "Read", List.of())),
			Map.of(), TrialProgress.unreadable("The trial record bad.json is not valid JSON"));
		StatusReport report = StatusReport.of(new Builder().build(), ReportEvidence.NONE.withTokenUsage(profile));

		String summary = report.summary(ZoneOffset.UTC);
		requireThat(summary, "summary").contains("Token usage profile: 2 of 2 sessions reported token counts").
			contains("Without a trial record: 2.").
			contains("The trial records could not be read, so no task has an outcome").
			contains("The trial record bad.json is not valid JSON").
			contains("no task completed correctly, so no tokens per task completed correctly are computed");
		JsonNode json = report.toJson(JsonMapper.builder().build()).get("token_usage").path("tasks");
		requireThat(json.get("trial_records_unreadable").asString(), "unreadable").
			isEqualTo("The trial record bad.json is not valid JSON");
		requireThat(json.get("total").get("tasks").asInt(), "tasks").isEqualTo(2);
		requireThat(json.get("total").get("unknown_outcome").asInt(), "unknown").isEqualTo(2);
	}

	/**
	 * The JSON status carries null, not a number, for the tokens per task completed correctly when no task completed
	 * correctly, and for the counts that nothing reported, while the task counts and the tokens stay.
	 */
	@Test
	public void jsonKeepsUnobservedTaskValuesNull()
	{
		TrialKey failed = task("safety", 1);
		TrialKey uncounted = task("safety", 2);
		TokenUsageProfile profile = TokenUsageProfile.of(BINDINGS, List.of(
			trialSession("t1", failed, new TokenUsage(500, 0, 60, 0), "Read", List.of()),
			trialSession("t2", uncounted, null, null, List.of())),
			Map.of(), Map.of(failed, TaskProgress.of(Verdict.FAIL, 1), uncounted, TaskProgress.of(null, 1)));
		StatusReport report = StatusReport.of(new Builder().build(), ReportEvidence.NONE.withTokenUsage(profile));
		JsonNode json = report.toJson(JsonMapper.builder().build()).get("token_usage").path("tasks");
		requireThat(json.isObject(), "hasTasks").isTrue();

		JsonNode total = json.get("total");
		requireThat(total.get("tasks").asInt(), "tasks").isEqualTo(2);
		requireThat(total.get("completed_correctly").asInt(), "completedCorrectly").isEqualTo(0);
		requireThat(total.get("failed").asInt(), "failed").isEqualTo(1);
		requireThat(total.get("tokens_per_success").isNull(), "tokensPerSuccessIsNull").isTrue();
		requireThat(total.get("reported").get("input").asLong(), "reportedInput").isEqualTo(500L);
		requireThat(total.get("observed").isNull(), "observedIsNull").isTrue();
		requireThat(total.get("sessions_without_counts").asInt(), "sessionsWithoutCounts").isEqualTo(1);
		requireThat(total.get("with_complete_counts").asInt(), "withCompleteCounts").isEqualTo(1);

		TokenUsageProfile uncountedOnly = TokenUsageProfile.of(BINDINGS, List.of(
			trialSession("t2", uncounted, null, null, List.of())), Map.of(), Map.of());
		JsonNode none = StatusReport.of(new Builder().build(), ReportEvidence.NONE.withTokenUsage(uncountedOnly)).
			toJson(JsonMapper.builder().build()).get("token_usage").get("tasks").get("total");
		requireThat(none.get("unknown_outcome").asInt(), "unknownOutcome").isEqualTo(1);
		requireThat(none.get("reported").isNull(), "reportedIsNull").isTrue();
		requireThat(none.get("least_tokens").isNull(), "leastTokensIsNull").isTrue();
		requireThat(none.get("most_tokens").isNull(), "mostTokensIsNull").isTrue();
		requireThat(none.get("first_actions").size(), "firstActions").isEqualTo(0);
	}
}
