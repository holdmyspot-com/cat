package com.holdmyspot.cat.common.optimizer.report.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.SliceReports;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.report.ReportEvidence;
import com.holdmyspot.cat.common.optimizer.report.StatusReport;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile;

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
}
