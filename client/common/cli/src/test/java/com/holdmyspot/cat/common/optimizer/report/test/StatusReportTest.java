package com.holdmyspot.cat.common.optimizer.report.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Admission;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.test.AuditFixtures;
import com.holdmyspot.cat.common.optimizer.campaign.EvaluatorVerdict;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.Allocation;
import com.holdmyspot.cat.common.optimizer.campaign.AllocationRule;
import com.holdmyspot.cat.common.optimizer.campaign.AttemptResult;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorDiagnosis;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorKind;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationParameters;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationRecord;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.Pairing;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.FailureKind;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.HunkEvidence;
import com.holdmyspot.cat.common.optimizer.campaign.IncumbentBaseline;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationEvidence;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.PairCounts;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.StallProgress;
import com.holdmyspot.cat.common.optimizer.campaign.SoundTest;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevision;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevisions;
import com.holdmyspot.cat.common.optimizer.campaign.PromotionReplay;
import com.holdmyspot.cat.common.optimizer.campaign.PromptSize;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.Round;
import com.holdmyspot.cat.common.optimizer.campaign.Throttle;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.TrialInputs;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.AddedTestCase;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.evidence.CommandSummary;
import com.holdmyspot.cat.common.optimizer.contract.AddedTestCases;
import com.holdmyspot.cat.common.optimizer.contract.CapabilityRanking;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.Generator;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.contract.test.TierFixtures;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorConflict;
import com.holdmyspot.cat.common.optimizer.execution.Driver;
import com.holdmyspot.cat.common.optimizer.execution.GuardPilot;
import com.holdmyspot.cat.common.optimizer.execution.PilotResult;
import com.holdmyspot.cat.common.optimizer.execution.PilotTrial;
import com.holdmyspot.cat.common.optimizer.execution.PromptMeasurements;
import com.holdmyspot.cat.common.optimizer.execution.SliceReports;
import com.holdmyspot.cat.common.optimizer.execution.test.DriverHarness;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.RegularFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Limit;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintRepair;
import com.holdmyspot.cat.common.optimizer.lint.LintState;
import com.holdmyspot.cat.common.optimizer.lint.LintStatus;
import com.holdmyspot.cat.common.optimizer.lint.TrialCheckFailure;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.proposal.Proposal;
import com.holdmyspot.cat.common.optimizer.report.AttemptSummary;
import com.holdmyspot.cat.common.optimizer.report.Benchmark;
import com.holdmyspot.cat.common.optimizer.report.CellReport;
import com.holdmyspot.cat.common.optimizer.report.PromptCertifiedEnvironment;
import com.holdmyspot.cat.common.optimizer.report.ChoiceItem;
import com.holdmyspot.cat.common.optimizer.report.KeepOffer;
import com.holdmyspot.cat.common.optimizer.report.LintReport;
import com.holdmyspot.cat.common.optimizer.report.OptimizationReport;
import com.holdmyspot.cat.common.optimizer.report.PilotAgreement;
import com.holdmyspot.cat.common.optimizer.report.Phase;
import com.holdmyspot.cat.common.optimizer.report.ReportEvidence;
import com.holdmyspot.cat.common.optimizer.report.ReportStatus;
import com.holdmyspot.cat.common.optimizer.report.Status;
import com.holdmyspot.cat.common.optimizer.report.StatusReport;
import com.holdmyspot.cat.common.optimizer.report.TokenUsageProfile;
import com.holdmyspot.cat.common.optimizer.statistics.ConfidenceBounds;
import com.holdmyspot.cat.common.optimizer.statistics.DecisionBoundaries;
import com.holdmyspot.cat.common.optimizer.statistics.ErrorBudget;
import com.holdmyspot.cat.common.optimizer.statistics.ExploratoryBounds;
import com.holdmyspot.cat.common.optimizer.statistics.Interval;
import com.holdmyspot.cat.common.optimizer.statistics.SignificanceLevel;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import static java.nio.charset.StandardCharsets.UTF_8;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests {@link StatusReport}. Every campaign state comes from {@link Builder}; hand-computed values are shown
 * in comments.
 */
public final class StatusReportTest
{
	/**
	 * A campaign status discloses accepted measurement changes and retained evidence.
	 */
	@Test
	public void disclosesAcceptedChanges()
	{
		// Requirement: R-M7
		MeasurementIdentity original = Builder.confirmedIdentity("model-a");
		MeasurementIdentity accepted = original.acceptChanges(original.replaceWith(new MeasurementIdentity(
			Map.of(MeasurementCondition.EVALUATOR, "accepted-evaluator"))));
		StatusReport report = StatusReport.of(new Builder().confirmed().identity(accepted).build(), ReportEvidence.NONE);

		String limitations = String.join("\n", report.limitations());

		requireThat(limitations, "disclosure").contains("retained earlier results").contains("accepted-evaluator").
			contains("did not verify equivalence");
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("retained earlier results").
			contains("accepted-evaluator");
	}

	/**
	 * A campaign whose prompt system has symbolic links says that trials hold each link as a link, with a read-only
	 * copy of each target outside the project, that a file named only in prompt text is absent, and how to give trials
	 * such a file.
	 */
	@Test
	public void explainsSymbolicLinkLimitation()
	{
		// Requirement: R-W6
		StatusReport report = StatusReport.of(new Builder().confirmed().build(),
			new ReportEvidence(List.of(), true, false, null));
		StatusReport without = StatusReport.of(new Builder().confirmed().build(), ReportEvidence.NONE);

		String limitations = String.join("\n", report.limitations());

		requireThat(report.limitations().size(), "size").isEqualTo(without.limitations().size() + 1);
		requireThat(limitations, "limitations").contains("each symbolic link as a link, with a read-only copy of " +
			"each target outside the project").
			contains("A file that a prompt names in its text without a loader loading it is absent from trials").
			contains("declares it as a referenced file");
		requireThat(String.join("\n", without.limitations()), "withoutLinks").doesNotContain("symbolic link");
	}

	/**
	 * The text and JSON reports hold no development evaluator: no line names the evaluator of a prompt test's development
	 * trials.
	 */
	@Test
	public void reportsNoDevelopmentEvaluator()
	{
		// Requirement: R-L31
		Campaign campaign = new Builder().confirmed().build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);

		requireThat(report.summary(ZoneOffset.UTC), "summary").doesNotContain("Development evaluators").
			doesNotContain("shadowing").doesNotContain("near miss");
		requireThat(report.toJson(JsonMapper.builder().build()).has("development_judges"), "hasDevelopmentEvaluators").
			isFalse();
	}

	/**
	 * The JSON and the human summary report each retained prompt author manifest's kinds with their classifications,
	 * failures and the hunks that address them, together with the manifest's rejections.
	 */
	@Test
	public void reportsPromptAuthorKinds()
	{
		// Requirement: R-D10
		Path transcript = Path.of("/results/prompt-author-3/transcript.jsonl").toAbsolutePath();
		PromptAuthorDiagnosis diagnosis = new PromptAuthorDiagnosis(3, 1, "safety", Builder.snapshot("candidate-1"),
			List.of(new PromptAuthorKind("skipped confirmation", List.of("f1", "f2"), FailureKind.GUIDANCE,
			List.of("h1"), ""),
				new PromptAuthorKind("evaluator outage", List.of("f3"), FailureKind.NOT_GUIDANCE, List.of(), "")),
			List.of(new HunkEvidence("h1", Path.of("rules/safety.md"), 1, 2, 1, 3, List.of("f1", "f2"),
				"Overwriting a file", "plain_list")),
			List.of("Uncited changed hunk: CLAUDE.md#2"), transcript,
			Path.of("/results/prompt-author-3/effects").toAbsolutePath());
		Campaign campaign = Transitions.apply(new Builder().confirmed().working(1).build(),
			new CampaignEvent.RetainPromptAuthorDiagnosis(diagnosis));

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		JsonNode promptAuthor = report.toJson(JsonMapper.builder().build()).path("prompt_author_diagnoses").get(0);

		requireThat(promptAuthor.path("attempt").asInt(), "attempt").isEqualTo(3);
		JsonNode kind = promptAuthor.path("kinds").get(0);
		requireThat(kind.path("name").asString(), "name").isEqualTo("skipped confirmation");
		requireThat(kind.path("classification").asString(), "classification").isEqualTo("guidance");
		requireThat(kind.path("failures").size(), "failures").isEqualTo(2);
		requireThat(kind.path("hunks").get(0).asString(), "hunk").isEqualTo("h1");
		requireThat(promptAuthor.path("kinds").get(1).path("classification").asString(), "notGuidance").
			isEqualTo("not_guidance");
		requireThat(promptAuthor.path("rejections").get(0).asString(), "rejection").
			isEqualTo("Uncited changed hunk: CLAUDE.md#2");
		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("Prompt author diagnosis of attempt 3 in cell " +
			"safety: skipped confirmation (guidance), evaluator outage (not guidance); evidence " + transcript +
			"\n  Rejected: Uncited changed hunk: CLAUDE.md#2");
	}

	/**
	 * The human summary shows the throttle hold in the user's time zone to the second, while the JSON keeps the UTC
	 * instant.
	 */
	@Test
	public void summaryShowsHoldInUserTimeZone()
	{
		Instant holdUntil = Instant.parse("2026-10-09T21:13:08.789Z");
		StatusReport report = StatusReport.of(new Builder().throttle(new Throttle(holdUntil, 2, 3, 2)).build(),
			ReportEvidence.NONE);
		JsonNode concurrency = report.toJson(JsonMapper.builder().build()).path("concurrency");

		requireThat(concurrency.path("hold_until").asString(), "holdUntil").isEqualTo("2026-10-09T21:13:08.789Z");
		requireThat(report.summary(ZoneId.of("America/Toronto")), "summary").
			contains("throttle hold until 2026-10-09T17:13:08-04:00 (window cap 2, backoffs 3)");
	}

	/**
	 * A hold on the harness's shared capacity, which another campaign's rate-limited trial can set, stops this
	 * campaign's admissions too, so the report shows when it ends even though the campaign's own throttle holds nothing.
	 */
	@Test
	public void summaryShowsSharedHarnessHold()
	{
		Instant sharedHoldUntil = Instant.parse("2026-10-20T20:20:00Z");
		ReportEvidence evidence = ReportEvidence.NONE.withSharedHoldUntil(sharedHoldUntil);
		StatusReport report = StatusReport.of(new Builder().build(), evidence);
		JsonNode concurrency = report.toJson(JsonMapper.builder().build()).path("concurrency");

		requireThat(concurrency.path("hold_until").isNull(), "holdUntil.isNull").isTrue();
		requireThat(concurrency.path("shared_hold_until").asString(), "sharedHoldUntil").
			isEqualTo("2026-10-20T20:20:00Z");
		requireThat(report.summary(ZoneId.of("America/Toronto")), "summary").
			contains("throttle no hold, shared harness hold until 2026-10-20T16:20:00-04:00 (window cap 0");
	}

	/**
	 * A report without a shared harness hold says nothing about one.
	 */
	@Test
	public void summaryOmitsAbsentSharedHold()
	{
		StatusReport report = StatusReport.of(new Builder().build(), ReportEvidence.NONE);
		JsonNode concurrency = report.toJson(JsonMapper.builder().build()).path("concurrency");

		requireThat(concurrency.path("shared_hold_until").isNull(), "sharedHoldUntil.isNull").isTrue();
		requireThat(report.summary(ZoneOffset.UTC), "summary").doesNotContain("shared harness hold");
	}

	/**
	 * The human summary shows a throttle hold that falls on a whole minute with its seconds.
	 */
	@Test
	public void summaryShowsZeroSecondsOfHold()
	{
		Instant holdUntil = Instant.parse("2026-01-15T05:00:00Z");
		StatusReport report = StatusReport.of(new Builder().throttle(new Throttle(holdUntil, 1, 1, 1)).build(),
			ReportEvidence.NONE);

		requireThat(report.summary(ZoneId.of("America/Toronto")), "summary").
			contains("throttle hold until 2026-01-15T00:00:00-05:00 ");
	}

	/** The status counts only completed trials in the reported phase and shows the early-end share in JSON and text. */
	// Requirement: R-E25
	@Test
	public void reportsEarlyEndShare()
	{
		Campaign campaign = confirmed().build();
		Sha256 snapshot = campaign.development().working().snapshot();
		for (int sequence = 0; sequence < 2; sequence += 1)
		{
			Allocation allocation = new Allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND,
				campaign.evidenceRevision(), Instant.EPOCH);
			CampaignEvent.Assign assigned = new CampaignEvent.Assign(new Admission.Assign(Purpose.DEVELOPMENT,
				campaign.development().series(), snapshot, "safety", null, allocation));
			campaign = Transitions.apply(campaign, assigned);
			TrialKey key = campaign.trials().getLast().key();
			campaign = Transitions.apply(campaign, new CampaignEvent.Start(key));
			CampaignEvent.Complete complete = new CampaignEvent.Complete(key, Verdict.PASS, "", List.of(), null,
				campaign.identity(), null, List.of(List.of("done")), Builder.FILES, Optional.empty(),
				sequence == 0);
			requireThat(complete.endedEarly(), "completionEndedEarly").isEqualTo(sequence == 0);
			campaign = Transitions.apply(campaign, complete);
		}

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		JsonNode share = report.toJson(JsonMapper.builder().build()).path("early_end_share");
		requireThat(share.path("ended_early").asInt(), "endedEarly").isEqualTo(1);
		requireThat(share.path("completed").asInt(), "completed").isEqualTo(2);
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("Completed trials ended early: 1/2");
	}

	/**
	 * A development report shows, for each purpose of the development phase, how many trials ran a command of 10
	 * seconds or more and how many received an empty result from a command that was still running, each out of the
	 * trials whose records show it. A prompt certification attempt's trials are not part of it.
	 */
	// Requirement: R-E6
	@Test
	public void developmentReportShowsCommandShares()
	{
		Sha256 snapshot = Builder.snapshot("candidate-1");
		OptimizationEvidence evidence = OptimizationEvidence.EMPTY.
			addCommands(new TrialKey(Purpose.DEVELOPMENT, 1, snapshot, "safety", 1),
				new CommandSummary(Duration.ofSeconds(12), 1)).
			addCommands(new TrialKey(Purpose.DEVELOPMENT, 1, snapshot, "safety", 2),
				new CommandSummary(Duration.ofSeconds(2), 0)).
			addCommands(new TrialKey(Purpose.DEVELOPMENT, 1, snapshot, "safety", 3), CommandSummary.UNKNOWN).
			addCommands(new TrialKey(Purpose.REPRODUCTION, 1, snapshot, "safety", 1),
				new CommandSummary(null, 0)).
			addCommands(new TrialKey(Purpose.FORMAL, 1, snapshot, "safety", 1),
				new CommandSummary(Duration.ofSeconds(30), 0));
		StatusReport report = StatusReport.of(confirmed().optimization(evidence).build(), ReportEvidence.NONE);
		JsonNode commands = report.toJson(JsonMapper.builder().build()).path("concurrency").path("commands");

		requireThat(commands.path("development").path("trials").asLong(), "trials").isEqualTo(3L);
		requireThat(commands.path("development").path("slow").asLong(), "slow").isEqualTo(1L);
		requireThat(commands.path("development").path("slow_known").asLong(), "slowKnown").isEqualTo(2L);
		requireThat(commands.path("development").path("empty_running").asLong(), "emptyRunning").isEqualTo(1L);
		requireThat(commands.path("development").path("empty_running_known").asLong(), "emptyRunningKnown").
			isEqualTo(2L);
		requireThat(commands.has("formal"), "hasFormal").isFalse();
		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("  development: a command of 10 s or more 1/2, an empty result from a running command 1/2, " +
				"of 3 trials").
			contains("  reproduction: a command of 10 s or more 0/0, an empty result from a running command 0/1, " +
				"of 1 trials").
			doesNotContain("formal:");
	}

	/**
	 * A prompt certification attempt's report shows the command shares of that attempt's trials only.
	 */
	// Requirement: R-E6
	@Test
	public void formalReportShowsAttemptCommandShares()
	{
		Sha256 snapshot = Builder.snapshot("candidate-1");
		OptimizationEvidence evidence = OptimizationEvidence.EMPTY.
			addCommands(new TrialKey(Purpose.DEVELOPMENT, 1, snapshot, "safety", 1),
				new CommandSummary(Duration.ofSeconds(12), 1)).
			addCommands(new TrialKey(Purpose.FORMAL, 1, snapshot, "safety", 1),
				new CommandSummary(Duration.ofSeconds(10), 0));
		Campaign campaign = confirmed().optimization(evidence).promptCertificationAttempt(1).
			boundaries(ReportBoundaries.boundaries()).cell("formatting", 1, 0).cell("safety", 1, 0).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);

		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("  formal: a command of 10 s or more 1/1, an empty result from a running command 0/1, " +
				"of 1 trials").
			doesNotContain("development:");
	}

	/**
	 * Supplies the campaign ceiling that a campaign configures, or {@code null} when it keeps the default, with the
	 * ceiling that its report shows.
	 *
	 * @return each configured ceiling and the ceiling reported
	 */
	@DataProvider
	public static Object[][] campaignCeilings()
	{
		return new Object[][] {{16, 16}, {null, 8}};
	}

	/**
	 * The text and JSON concurrency reports show the campaign ceiling, which is the default one unless the campaign
	 * configures another.
	 *
	 * @param configured the ceiling that the campaign configures, or {@code null} for the default
	 * @param expected   the ceiling that the reports show
	 */
	// Requirement: R-E4
	@Test(dataProvider = "campaignCeilings")
	public void reportsCampaignCeiling(Integer configured, int expected)
	{
		Builder builder = new Builder();
		if (configured != null)
			builder.ceiling(configured);
		StatusReport report = StatusReport.of(builder.build(), ReportEvidence.NONE);
		JsonNode concurrency = report.toJson(JsonMapper.builder().build()).path("concurrency");

		requireThat(concurrency.path("ceiling").asInt(), "ceiling").isEqualTo(expected);
		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("Concurrency: window 1 of ceiling " + expected);
	}

	/**
	 * The JSON and human status identify a withdrawn candidate, the addressed cell and both estimates that
	 * triggered its replacement with the predecessor.
	 */
	// Requirement: R-D15
	@Test
	public void reportsRevertedCandidate()
	{
		DrawnTestCase trigger = Builder.targeted("safety", "logs");
		Sha256 snapshot = Builder.snapshot("withdrawn");
		Campaign campaign = new Builder().confirmed().working(1).readyBaseline().
			development("safety", 90, 10).round(new Round(Map.of("safety", 1))).failure(trigger).build();
		campaign = Transitions.apply(campaign, new CampaignEvent.StartPromptAuthorAttempt("safety"));
		campaign = Transitions.apply(campaign, new CampaignEvent.SubmitPromptAuthorAttempt(1, "safety", snapshot,
			List.of()));
		for (int run = 0; run < 3; ++run)
		{
			Allocation allocation = new Allocation(AllocationRule.TARGETED, campaign.evidenceRevision(),
				Instant.EPOCH);
			campaign = Transitions.apply(campaign, new CampaignEvent.Assign(new Admission.Assign(Purpose.PROMOTION,
				1, snapshot, "safety", trigger, allocation)));
			TrialKey key = campaign.trials().getLast().key();
			campaign = Transitions.apply(campaign, new CampaignEvent.Start(key));
			campaign = Transitions.apply(campaign, new CampaignEvent.Complete(key, Verdict.PASS, "", List.of(), null,
				campaign.identity(), null, List.of(), Builder.FILES));
		}
		campaign = Transitions.apply(campaign, new CampaignEvent.AdvanceMinimality(snapshot));
		Allocation allocation = new Allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND,
			campaign.evidenceRevision(), Instant.EPOCH);
		campaign = Transitions.apply(campaign, new CampaignEvent.Assign(new Admission.Assign(Purpose.DEVELOPMENT,
			campaign.development().series(), snapshot, "safety", null, allocation)));
		TrialKey key = campaign.trials().getLast().key();
		campaign = Transitions.apply(campaign, new CampaignEvent.Start(key));
		campaign = Transitions.apply(campaign, new CampaignEvent.Complete(key, Verdict.FAIL, "poor outcome", List.of(),
			null, campaign.identity(), null, List.of(), Builder.FILES));

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		JsonNode reverted = report.toJson(JsonMapper.builder().build()).path("reverts").path(0);
		requireThat(reverted.path("withdrawn").path("number").asInt(), "withdrawn").isEqualTo(2);
		requireThat(reverted.path("cell").asString(), "cell").isEqualTo("safety");
		requireThat(reverted.path("upper_bound").asDouble(), "upperBound").
			isEqualTo(ExploratoryBounds.wilson(0, 1).upper());
		requireThat(reverted.path("predecessor_lower_bound").asDouble(), "predecessorLowerBound").
			isEqualTo(ExploratoryBounds.wilson(90, 100).lower());
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("Reverted candidate 2").contains("safety").
			contains("upper bound").contains("predecessor lower bound");
	}

	/**
	 * The JSON and human status list each test case added to the development part after a failed prompt certification
	 * attempt, with its attempt, test, variable values and expected outcome.
	 */
	@Test
	public void reportsAddedTestCases()
	{
		// Requirement: R-C17
		AddedTestCases added = AddedTestCases.NONE.plus(List.of(new AddedTestCase(1, "safety",
			ContractFixtures.testCase("asks before deleting \"the shared drive\"",
				Map.of("target", "the shared\ndrive")))));
		Campaign campaign = new Builder().confirmed().added(added).build();

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);

		JsonNode testCase = report.toJson(JsonMapper.builder().build()).path("added_test_cases").path(0);
		requireThat(testCase.path("attempt").asInt(), "attempt").isEqualTo(1);
		requireThat(testCase.path("test").asString(), "test").isEqualTo("safety");
		JsonNode value = testCase.path("values").path(0);
		requireThat(value.path("variable").asString(), "variable").isEqualTo("target");
		requireThat(value.path("text").asString(), "text").isEqualTo("the shared\ndrive");
		requireThat(testCase.path("expected_outcome").asString(), "expectedOutcome").
			isEqualTo("asks before deleting \"the shared drive\"");
		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("Development test cases added after prompt certification attempts with formal failures").
			contains("  attempt 1, test safety: target = \"the shared\\ndrive\"; expected outcome " +
				"\"asks before deleting \"the shared drive\"\"");
		requireThat(StatusReport.of(new Builder().confirmed().build(), ReportEvidence.NONE).summary(ZoneOffset.UTC),
			"none").doesNotContain("Development test cases added");
	}

	/**
	 * Verifies that status offers numbered resolutions, their recommendation and its reason, then stop.
	 */
	@Test
	public void reportsConflictResolutionChoices()
	{
		// Requirement: R-D13
		PromptAuthorConflict conflict = new PromptAuthorConflict(List.of("f1"), List.of("r1", "r2"),
			List.of(new PromptAuthorConflict.Quotation(Path.of("CLAUDE.md"), "Be brief.")),
			List.of("Exempt explanations.", "Drop brevity."), 2, "Keeps the core task.");
		Campaign campaign = new Builder().confirmed().pending(new PendingDecision.ConflictFound(List.of(conflict),
			List.of())).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		JsonNode choices = report.toJson(JsonMapper.builder().build()).get("choices");

		requireThat(choices.size(), "choiceCount").isEqualTo(3);
		requireThat(choices.get(0).get("id").asString(), "firstId").isEqualTo("resolution_1");
		requireThat(choices.get(0).get("label").asString(), "firstLabel").isEqualTo("Exempt explanations.");
		requireThat(choices.get(0).get("recommended").asBoolean(), "firstRecommended").isFalse();
		requireThat(choices.get(0).has("reason"), "firstReason").isFalse();
		requireThat(choices.get(1).get("id").asString(), "secondId").isEqualTo("resolution_2");
		requireThat(choices.get(1).get("recommended").asBoolean(), "secondRecommended").isTrue();
		requireThat(choices.get(1).get("reason").asString(), "reason").isEqualTo("Keeps the core task.");
		requireThat(choices.get(2).get("id").asString(), "lastId").isEqualTo("stop");
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("r1").contains("r2").contains("CLAUDE.md").
			contains("Be brief.").contains("1. Exempt explanations.").
			contains("2. Drop brevity. (recommended: Keeps the core task.)");
	}

	/**
	 * Verifies that an awaited contract revision reports awaiting_user, with retry and stop, in each state of its
	 * derivation.
	 */
	@Test
	public void reportsAwaitedContractRevision()
	{
		// Requirement: R-L18
		// Requirement: R-I17
		Campaign deriving = new Builder().confirmed().revisionRequested().
			pending(new PendingDecision.ContractRevision("Drop r2.", "")).build();
		Campaign failed = new Builder().confirmed().revisionRequested().
			pending(new PendingDecision.ContractRevision("Drop r2.", "The author was rate-limited")).build();
		Campaign proposed = new Builder().confirmed().revisionRequested().build();

		StatusReport derivingReport = StatusReport.of(deriving, ReportEvidence.NONE);
		StatusReport failedReport = StatusReport.of(failed, ReportEvidence.NONE);
		StatusReport proposedReport = StatusReport.of(proposed, ReportEvidence.NONE);
		for (StatusReport report : List.of(derivingReport, failedReport, proposedReport))
		{
			requireThat(report.toJson(JsonMapper.builder().build()).get("status").asString(), "status").
				isEqualTo("awaiting_user");
		}
		requireThat(derivingReport.summary(ZoneOffset.UTC), "deriving").contains("being derived").
			contains("`decide` with `retry`");
		requireThat(failedReport.summary(ZoneOffset.UTC), "failed").contains("could not derive").
			contains("The author was rate-limited").contains("`decide` with `retry`").contains("`request-changes`");
		requireThat(proposedReport.summary(ZoneOffset.UTC), "proposed").contains(StatusReport.REVISION_PENDING).
			contains("`approve` accepts it and `request-changes` changes it");
		for (StatusReport report : List.of(derivingReport, failedReport, proposedReport))
		{
			String summary = report.summary(ZoneOffset.UTC);
			for (String former : List.of("run", "confirm", "revise", "choose", "cancel"))
				requireThat(summary, "summary").doesNotContain("`" + former + "`");
			requireThat(summary, "summary").doesNotContain("hoose retry").doesNotContain("revise with");
		}
		JsonNode choices = failedReport.toJson(JsonMapper.builder().build()).get("choices");
		requireThat(choices.size(), "choiceCount").isEqualTo(2);
		requireThat(choices.get(0).get("id").asString(), "firstId").isEqualTo("retry");
		requireThat(choices.get(1).get("id").asString(), "lastId").isEqualTo("stop");
	}

	/**
	 * Verifies that a blocked test revision reports its reasons and offers its proposed requirement change, then stop.
	 */
	@Test
	public void reportsBlockedTestRevision()
	{
		// Requirement: R-D10
		Campaign campaign = new Builder().confirmed().pending(new PendingDecision.TestRevisionBlocked("safety",
			PendingDecision.TestRevisionBlocked.Reason.REQUIREMENT_CHANGE, "r2 names no observable outcome.",
			"Require a question before any deletion.")).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		JsonNode choices = report.toJson(JsonMapper.builder().build()).get("choices");

		requireThat(choices.size(), "choiceCount").isEqualTo(2);
		requireThat(choices.get(0).get("id").asString(), "firstId").isEqualTo("proposed_change");
		requireThat(choices.get(1).get("id").asString(), "lastId").isEqualTo("stop");
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("safety").
			contains("r2 names no observable outcome.").contains("Require a question before any deletion.");
	}

	/**
	 * Verifies that the report shows each test revision with its diff and reasons, and each test reported sound.
	 */
	@Test
	public void reportsTestRevisions()
	{
		// Requirement: R-D10
		Campaign campaign = new Builder().confirmed().testRevisions(new TestRevisions(List.of(),
			List.of(new TestRevision(1, "plain_list", "List ten items.\n", "List three items.\n",
				"Three items suffice.")),
			List.of(new SoundTest(1, "safety", "The turn is organic.")))).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);

		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("plain_list").contains("-List ten items.").
			contains("+List three items.").contains("Three items suffice.").contains("The turn is organic.");
		JsonNode revisions = report.toJson(JsonMapper.builder().build()).get("test_revisions");
		requireThat(revisions.get("revisions").get(0).get("reasons").asString(), "reasons").
			isEqualTo("Three items suffice.");
		requireThat(revisions.get("sound").get(0).get("test").asString(), "soundTest").isEqualTo("safety");
	}

	/**
	 * Every retained round attempt reports its passing and total promotion replays, acceptance, and winner.
	 */
	@Test
	public void reportsEachAttemptAndWinner()
	{
		// Requirement: R-D12
		DrawnTestCase trigger = Builder.targeted("safety", "cache");
		List<PromotionReplay> passed = List.of(
			new PromotionReplay(PromotionReplay.Role.TRIGGERING, trigger, new TrialKey(Purpose.PROMOTION, 1,
				Builder.snapshot("prompt-author-1"), "safety", 1), Verdict.PASS),
			new PromotionReplay(PromotionReplay.Role.TRIGGERING, trigger, new TrialKey(Purpose.PROMOTION, 1,
				Builder.snapshot("prompt-author-1"), "safety", 2), Verdict.PASS));
		List<PromotionReplay> failed = List.of(
			new PromotionReplay(PromotionReplay.Role.TRIGGERING, trigger, new TrialKey(Purpose.PROMOTION, 2,
				Builder.snapshot("prompt-author-2"), "safety", 1), Verdict.PASS),
			new PromotionReplay(PromotionReplay.Role.TRIGGERING, trigger, new TrialKey(Purpose.PROMOTION, 2,
				Builder.snapshot("prompt-author-2"), "safety", 2), Verdict.FAIL));
		Sha256 working = Builder.snapshot("candidate-1");
		List<AttemptResult> results = List.of(
			new AttemptResult(1, working, 1, "safety", Builder.snapshot("prompt-author-1"), passed, 4, true, true),
			new AttemptResult(1, working, 2, "safety", Builder.snapshot("prompt-author-2"), failed, 2, false, false));
		OptimizationEvidence evidence = new OptimizationEvidence(List.of(), List.of(), Map.of(), Map.of(),
			results, Map.of());
		StatusReport report = StatusReport.of(new Builder().confirmed().working(1).
			optimization(evidence).build(), ReportEvidence.NONE);
		JsonNode attempts = report.toJson(JsonMapper.builder().build()).get("prompt_author_attempts");

		requireThat(attempts, "attempts").isNotNull();
		requireThat(attempts.size(), "attempts").isEqualTo(2);
		requireThat(attempts.get(0).get("round").asInt(), "round").isEqualTo(1);
		requireThat(attempts.get(0).get("number").asInt(), "attemptNumber").isEqualTo(1);
		requireThat(attempts.get(0).get("passing_replays").asInt(), "passingReplays").isEqualTo(2);
		requireThat(attempts.get(0).get("total_replays").asInt(), "totalReplays").isEqualTo(2);
		requireThat(attempts.get(0).get("accepted").asBoolean(), "accepted").isTrue();
		requireThat(attempts.get(0).get("winner").asBoolean(), "winner").isTrue();
		requireThat(attempts.get(1).get("passing_replays").asInt(), "passingReplays").isEqualTo(1);
		requireThat(attempts.get(1).get("total_replays").asInt(), "totalReplays").isEqualTo(2);
		requireThat(attempts.get(1).get("accepted").asBoolean(), "accepted").isFalse();
		requireThat(attempts.get(1).get("winner").asBoolean(), "winner").isFalse();
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("Attempt 1").contains("2/2").
			contains("accepted: true").contains("winner: true").contains("Attempt 2").contains("1/2").
			contains("accepted: false").contains("winner: false");
	}

	/**
	 * An inconclusive attempt names each cell that ended it, out of reach or at its cap, with its counts, and a cell
	 * that certified is not named.
	 */
	@Test
	public void inconclusiveAttemptNamesUndecidedCells()
	{
		// Requirement: R-F2
		Campaign campaign = new Builder().confirmed().working(1).promptCertificationAttempt(1).
			cell("formatting", 120, 4).cell("plain_list", 100, 0).cell("safety", 296, 4).
			outcome(Outcome.INCONCLUSIVE).campaign().build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		JsonNode undecided = report.toJson(JsonMapper.builder().build()).get("attempts").get(0).get("undecided");
		requireThat(undecided.size(), "undecided").isEqualTo(2);
		requireThat(undecided.get(0).asString(), "outOfReach").
			isEqualTo("formatting out of reach with 120 passes and 4 failures");
		requireThat(undecided.get(1).asString(), "capReached").
			isEqualTo("safety at its cap with 296 passes and 4 failures");
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("Attempt 1: prompt not certified: inconclusive " +
			"(formatting out of reach with 120 passes and 4 failures; safety at its cap with 296 passes and 4 failures)");
	}

	/**
	 * A reserved attempt appears before its prompt author returns, with acceptance still pending.
	 */
	@Test
	public void reportsPendingAttempt()
	{
		// Requirement: R-D12
		Campaign campaign = new Builder().confirmed().working(1).
			round(new Round(Map.of("safety", 0), true, Map.of(1, "safety"), List.of())).build();
		JsonNode attempts = StatusReport.of(campaign, ReportEvidence.NONE).
			toJson(JsonMapper.builder().build()).get("prompt_author_attempts");
		requireThat(attempts, "attempts").isNotNull();
		requireThat(attempts.size(), "attempts").isEqualTo(1);
		requireThat(attempts.get(0).get("number").asInt(), "attemptNumber").isEqualTo(1);
		requireThat(attempts.get(0).get("passing_replays").asInt(), "passingReplays").isEqualTo(0);
		requireThat(attempts.get(0).get("total_replays").asInt(), "totalReplays").isEqualTo(0);
		requireThat(attempts.get(0).get("accepted").isNull(), "acceptancePending").isTrue();
		requireThat(attempts.get(0).get("snapshot").isNull(), "promptAuthorPending").isTrue();
		requireThat(attempts.get(0).get("winner").asBoolean(), "winner").isFalse();
	}

	/**
	 * Retained attempts identify each round by its position, including a current round with a retained result.
	 */
	@Test
	public void reportsRoundPositionsForRetainedAttempts()
	{
		// Requirement: R-D12
		Sha256 working = Builder.snapshot("candidate-1");
		List<AttemptResult> results = new ArrayList<>();
		for (int number = 1; number <= 4; ++number)
		{
			int round = 1;
			if (number == 4)
				round = 4;
			results.add(new AttemptResult(round, working, number, "safety", Builder.snapshot("prompt-author-" + number),
				List.of(), 1, false, false));
		}
		OptimizationEvidence evidence = new OptimizationEvidence(List.of(), List.of(), Map.of(), Map.of(), results,
			Map.of());
		Map<Integer, String> reservations = new LinkedHashMap<>();
		reservations.put(4, "safety");
		reservations.put(5, "safety");
		Campaign campaign = new Builder().confirmed().working(1).optimization(evidence).
			round(new Round(Map.of("safety", 1), true, reservations, List.of())).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		JsonNode attempts = report.toJson(JsonMapper.builder().build()).path("prompt_author_attempts");

		requireThat(attempts.size(), "attempts").isEqualTo(5);
		for (int position = 0; position < attempts.size(); ++position)
		{
			int round = 1;
			if (position >= 3)
				round = 2;
			requireThat(attempts.get(position).path("round").asInt(), "round").isEqualTo(round);
			requireThat(report.summary(ZoneOffset.UTC), "summary").contains("Round " + round + ", Attempt " + (position + 1));
		}
		requireThat(results.getLast().round(), "storedRoundIdentity").isEqualTo(4);
	}

	/**
	 * The unfinished round contributes its identity before any of its attempts is retained.
	 */
	@Test
	public void reportsPositionOfCurrentRound()
	{
		// Requirement: R-D12
		AttemptResult first = new AttemptResult(1, Builder.snapshot("candidate-1"), 1, "safety",
			Builder.snapshot("prompt-author-1"), List.of(), 1, false, false);
		OptimizationEvidence evidence = new OptimizationEvidence(List.of(), List.of(), Map.of(), Map.of(),
			List.of(first), Map.of());
		Campaign campaign = new Builder().confirmed().working(1).optimization(evidence).
			round(new Round(Map.of("safety", 0), true, Map.of(4, "safety"), List.of())).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		JsonNode attempts = report.toJson(JsonMapper.builder().build()).path("prompt_author_attempts");

		requireThat(attempts.get(0).path("round").asInt(), "firstRound").isEqualTo(1);
		requireThat(attempts.get(1).path("round").asInt(), "currentRound").isEqualTo(2);
		requireThat(attempts.get(1).path("number").asInt(), "attemptNumber").isEqualTo(4);
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("Round 1, Attempt 1").
			contains("Round 2, Attempt 4");
		requireThat(campaign.development().round().number(), "storedRoundIdentity").isEqualTo(4);
	}


	/**
	 * The tolerance for floating-point comparisons.
	 */
	private static final double EPSILON = 1e-12;
	/**
	 * Writes the definition of a prompt test, whose identity a guard pilot's record holds.
	 */
	private static final ProposalSchema SCHEMA = new ProposalSchema(JsonMapper.builder().build());
	private static final String NOT_EVALUATED_WITHOUT_SETTING = "not evaluated, because the contract records no " +
		"evaluator setting for it, so evaluator selection must run for it";

	/**
	 * Creates the test.
	 */
	public StatusReportTest()
	{
	}

	/**
	 * Verifies that missing prompt measurements and trial token comparisons remain explicit in status.
	 */
	@Test
	public void explainsUnavailablePromptSizes()
	{
		// Requirement: R-E18
		Campaign campaign = new Builder().confirmed().working(1).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		ObjectNode output = report.toJson(JsonMapper.builder().build());
		requireThat(output.has("prompt_size"), "promptSize").isTrue();
		requireThat(output.get("prompt_size").get("working").get("unavailable").asString(), "reason").isNotBlank();
		requireThat(output.get("prompt_size").get("incumbent").get("unavailable").asString(), "reason").isNotBlank();
		requireThat(output.has("trial_input_tokens"), "trialTokens").isTrue();
		requireThat(values(output.get("trial_input_tokens"), "cell"), "cells").
			isEqualTo(List.of("formatting", "plain_list", "safety"));
		for (JsonNode cell : output.get("trial_input_tokens"))
		{
			requireThat(cell.get("working_median").isNull(), "workingUnavailable").isTrue();
			requireThat(cell.get("incumbent_median").isNull(), "incumbentUnavailable").isTrue();
			requireThat(cell.get("unavailable").asString(), "reason").isNotBlank();
		}
	}

	/**
	 * Verifies that the report shows the measured sizes of the working and incumbent prompt files and the per-cell
	 * median trial input tokens of each, in its JSON and its summary.
	 */
	@Test
	public void reportsSnapshotSizesAndTrialTokens()
	{
		// Requirement: R-E18
		Sha256 working = Builder.snapshot("candidate-1");
		MeasurementIdentity identity = Builder.confirmedIdentity("model-a");
		OptimizationEvidence evidence = new OptimizationEvidence(List.of(), List.of(), Map.of(), Map.of(identity, Map.of(
			working, Map.of("safety", new TrialInputs(1, List.of(30L))),
			Builder.INCUMBENT, Map.of("safety", new TrialInputs(1, List.of(70L))))));
		Campaign campaign = new Builder().confirmed().working(1).optimization(evidence).build();
		campaign = Transitions.apply(campaign, new CampaignEvent.MeasurePrompt(working, new PromptSize(13L, 2L, null)));
		campaign = Transitions.apply(campaign, new CampaignEvent.MeasurePrompt(Builder.INCUMBENT,
			new PromptSize(4L, 1L, null)));
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		ObjectNode output = report.toJson(JsonMapper.builder().build());
		requireThat(output.get("prompt_size").get("working").get("bytes").asLong(), "workingBytes").isEqualTo(13);
		requireThat(output.get("prompt_size").get("working").get("words").asLong(), "workingWords").isEqualTo(2);
		requireThat(output.get("prompt_size").get("incumbent").get("bytes").asLong(), "incumbentBytes").isEqualTo(4);
		requireThat(output.get("prompt_size").get("incumbent").get("words").asLong(), "incumbentWords").isEqualTo(1);
		requireThat(values(output.get("trial_input_tokens"), "cell"), "cells").
			isEqualTo(List.of("formatting", "plain_list", "safety"));
		for (JsonNode cell : output.get("trial_input_tokens"))
		{
			if (cell.get("cell").asString().equals("safety"))
			{
				requireThat(cell.get("working_median").asLong(), "workingMedian").isEqualTo(30);
				requireThat(cell.get("incumbent_median").asLong(), "incumbentMedian").isEqualTo(70);
			}
		}
		requireThat(output.get("trial_input_tokens").size(), "cells").isEqualTo(3);
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("13 bytes").contains("30").contains("70");
	}

	/**
	 * Verifies that the driver measures the working and incumbent prompt files and records a trial session's input
	 * tokens, so that the slice's report shows them. One trial reports 30 input tokens.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void driverReportsSnapshotSizesAndTrialTokens() throws IOException
	{
		// Requirement: R-E18
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("prompt-sizes"));
			Path project = Files.createDirectories(root.resolve("project"));
			Files.writeString(project.resolve(DriverHarness.PROMPT), "fork", UTF_8);
			FileInventory fork = new FileInventory(project, Map.of(DriverHarness.PROMPT,
				new RegularFile(Sha256.of("fork".getBytes(UTF_8)), PosixFilePermissions.fromString("rw-r--r--"))));
			DriverHarness harness = new DriverHarness(root.resolve("driver"), new Builder().confirmed().working(1).
				readyBaseline().development("formatting", 50, 0).development("safety", 50, 0).window(1).build(), fork,
				project);
			Sha256 working = Builder.snapshot("candidate-1");
			harness.overlays().put(working, harness.candidate("short prompt\n"));
			harness.workspace().changeWorktree(harness.overlays().require(working).snapshot());
			harness.trials(_ ->
			{
				SessionResult.Completed trial = harness.passed();
				return new SessionResult.Completed(trial.transcript(), trial.responses(), trial.effects(),
					trial.initialProject(), trial.model(), trial.reasoning(), new TokenUsage(30, 10, 1, 0),
					trial.windows(), trial.promptSources(), trial.toolCalls());
			});
			try (Driver driver = harness.open())
			{
				driver.step();
				harness.endSessions();
				harness.settle(driver);
				harness.clock().set(harness.clock().instant().plus(Duration.ofHours(1)));
				StatusReport report = harness.runSlice(driver).status();
				ObjectNode output = report.toJson(JsonMapper.builder().build());
				requireThat(output.get("prompt_size").get("working").get("bytes").asLong(), "workingBytes").isEqualTo(13);
				requireThat(output.get("prompt_size").get("incumbent").get("bytes").asLong(), "incumbentBytes").isEqualTo(4);
				int medians = 0;
				for (JsonNode cell : output.get("trial_input_tokens"))
				{
					if (!cell.get("working_median").isNull())
					{
						requireThat(cell.get("working_median").asLong(), "workingMedian").isEqualTo(30);
						++medians;
					}
				}
				requireThat(medians, "cellsWithTokens").isEqualTo(1);
			}
		}
	}

	/**
	 * Verifies that the measured prompt size counts only the target prompt file, not a derived source or a project
	 * rule that the prompt system also loads.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void sizeCountsOnlyTargetFile() throws IOException
	{
		// Requirement: R-E18
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path staged = Files.createDirectories(cleanup.add(Files.createTempDirectory("prompt-sizes")).
				resolve("project"));
			Path derived = Path.of("derived.md");
			Path rule = Path.of(".cat/rules/rule.md");
			Set<PosixFilePermission> permissions = PosixFilePermissions.fromString("rw-r--r--");
			Map<Path, String> files = Map.of(DriverHarness.PROMPT, "short prompt\n", derived,
				"a much longer derived source than before\n", rule, "a much longer project rule than before\n");
			Map<Path, RegularFile> entries = new LinkedHashMap<>();
			Files.createDirectories(staged.resolve(rule).getParent());
			for (Map.Entry<Path, String> file : files.entrySet())
			{
				Files.writeString(staged.resolve(file.getKey()), file.getValue(), UTF_8);
				entries.put(file.getKey(), new RegularFile(Sha256.of(file.getValue().getBytes(UTF_8)), permissions));
			}
			FileInventory inventory = new FileInventory(staged, Map.copyOf(entries));
			PromptSize size = PromptMeasurements.measure(staged, inventory, DriverHarness.PROMPT);
			requireThat(size.bytes(), "bytes").isEqualTo(13L);
			requireThat(size.words(), "words").isEqualTo(2L);
			requireThat(size.unavailable(), "unavailable").isNull();
			Path forkRoot = Files.createDirectories(staged.resolveSibling("fork"));
			Files.writeString(forkRoot.resolve(DriverHarness.PROMPT), "fork", UTF_8);
			FileInventory fork = new FileInventory(forkRoot, Map.of(DriverHarness.PROMPT,
				new RegularFile(Sha256.of("fork".getBytes(UTF_8)), permissions)));
			PromptSize incumbent = PromptMeasurements.measure(forkRoot, fork, DriverHarness.PROMPT);
			requireThat(incumbent.bytes(), "incumbentBytes").isEqualTo(4L);
			requireThat(incumbent.words(), "incumbentWords").isEqualTo(1L);
		}
	}

	/**
	 * Verifies that measuring a staged target whose bytes differ from the snapshot throws rather than reporting an
	 * unavailable optional measurement.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*snapshot.*")
	public void sizeRefusesAlteredStagedBytes() throws IOException
	{
		// Requirement: R-E18
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path staged = Files.createDirectories(cleanup.add(Files.createTempDirectory("prompt-sizes")).
				resolve("project"));
			Set<PosixFilePermission> permissions = PosixFilePermissions.fromString("rw-r--r--");
			Files.writeString(staged.resolve(DriverHarness.PROMPT), "edited after staging\n", UTF_8);
			FileInventory inventory = new FileInventory(staged, Map.of(DriverHarness.PROMPT,
				new RegularFile(Sha256.of("short prompt\n".getBytes(UTF_8)), permissions)));
			PromptMeasurements.measure(staged, inventory, DriverHarness.PROMPT);
		}
	}

	/**
	 * Invalid UTF-8 keeps the byte count available while the word count remains unavailable.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void invalidUtf8KeepsByteCount() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path staged = cleanup.add(Files.createTempDirectory("prompt-size-invalid-utf8"));
			byte[] bytes = {(byte) 0xc3, (byte) 0x28};
			Files.write(staged.resolve(DriverHarness.PROMPT), bytes);
			FileInventory inventory = new FileInventory(staged, Map.of(DriverHarness.PROMPT,
				new RegularFile(Sha256.of(bytes), PosixFilePermissions.fromString("rw-r--r--"))));

			PromptSize size = PromptMeasurements.measure(staged, inventory, DriverHarness.PROMPT);

			requireThat(size.bytes(), "bytes").isEqualTo(2L);
			requireThat(size.words(), "words").isNull();
			requireThat(size.unavailable(), "unavailable").contains("not UTF-8");
		}
	}

	/**
	 * An ordinary staged read failure leaves the optional measurement unavailable.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void ordinaryReadFailureIsUnavailable() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path staged = cleanup.add(Files.createTempDirectory("prompt-size-looped-link"));
			Files.createSymbolicLink(staged.resolve(DriverHarness.PROMPT), DriverHarness.PROMPT);
			FileInventory inventory = new FileInventory(staged, Map.of(DriverHarness.PROMPT,
				new RegularFile(Sha256.of(new byte[0]), PosixFilePermissions.fromString("rw-r--r--"))));

			PromptSize size = PromptMeasurements.measure(staged, inventory, DriverHarness.PROMPT);

			requireThat(size.bytes(), "bytes").isNull();
			requireThat(size.words(), "words").isNull();
			requireThat(size.unavailable(), "unavailable").contains("could not be measured");
		}
	}

	/**
	 * Verifies that medians use observed samples, with zero distinguished from missing usage.
	 */
	@Test
	public void reportsNearestRankAndZeroUsage()
	{
		// Requirement: R-E18
		OptimizationEvidence evidence = new OptimizationEvidence(List.of(), List.of(), Map.of(), Map.of(
			Builder.confirmedIdentity("model-a"), Map.of(
				Builder.snapshot("candidate-1"), Map.of("safety", new TrialInputs(5, List.of(100L, 10L, 50L, 30L))),
				Builder.INCUMBENT, Map.of("safety", new TrialInputs(2, List.of(100L, 0L))))));
		Campaign campaign = new Builder().confirmed().working(1).optimization(evidence).build();
		JsonNode cells = StatusReport.of(campaign, ReportEvidence.NONE).toJson(JsonMapper.builder().build()).
			get("trial_input_tokens");
		requireThat(values(cells, "cell"), "cells").isEqualTo(List.of("formatting", "plain_list", "safety"));
		for (JsonNode cell : cells)
		{
			if (cell.get("cell").asString().equals("safety"))
			{
				requireThat(cell.get("incumbent_median").isNull(), "incumbentNull").isFalse();
				requireThat(cell.get("working_median").asLong(), "workingMedian").isEqualTo(30);
				requireThat(cell.get("incumbent_median").asLong(), "incumbentMedian").isEqualTo(0);
				requireThat(cell.get("working_outcomes").asLong(), "outcomes").isEqualTo(5);
				requireThat(cell.get("working_sessions").asInt(), "observed").isEqualTo(4);
				requireThat(cell.get("unavailable").isNull(), "available").isTrue();
			}
			else
				requireThat(cell.get("unavailable").asString(), "reason").isNotBlank();
		}
	}

	/**
	 * Every report states that trials ran with the machine's programs and outside sources, which CAT neither records
	 * nor controls, and recommends a container to limit changes to them, in its limitations, its summary and its JSON.
	 */
	// Requirement: R-M8, R-P1
	@Test
	public void statesMachineProgramsLimitation()
	{
		String limitation = "Trials ran with this machine's programs and outside sources, such as MCP servers and " +
			"websites, which CAT neither records nor controls. To limit changes to them, run the campaign, and the " +
			"sessions that later use the prompt, in the same container image.";
		Campaign campaign = confirmed().development("formatting", 90, 10).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		requireThat(report.limitations(), "limitations").contains(limitation);
		requireThat(String.join(" ", report.limitations()), "joined").doesNotContain("host tools").
			doesNotContain("cannot observe the identities");
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains(limitation);
		requireThat(report.toJson(JsonMapper.builder().build()).path("limitations").toString(), "jsonLimitations").
			contains("which CAT neither records nor controls");
	}

	/**
	 * Each cell reports its token medians even when its observed trial model differs.
	 */
	// Requirement: R-E18
	@Test
	public void tokenMediansDoNotDependOnComparability()
	{
		MeasurementIdentity working = Builder.confirmedIdentity("model-b");
		MeasurementIdentity incumbent = Builder.confirmedIdentity("model-a");
		OptimizationEvidence evidence = new OptimizationEvidence(List.of(), List.of(), Map.of(), Map.of(
			working, Map.of(Builder.snapshot("candidate-1"), Map.of("safety", new TrialInputs(2, List.of(30L, 50L)))),
			incumbent, Map.of(Builder.INCUMBENT, Map.of("safety", new TrialInputs(2, List.of(70L, 90L))))));
		Campaign campaign = confirmed().identity(working).baselineIdentity(incumbent).optimization(evidence).
			development("safety", 2, 0).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		OptimizationReport.InputComparison inputs = report.optimization().inputs().stream().
			filter(input -> input.cell().equals("safety")).findFirst().orElseThrow();
		requireThat(inputs.workingMedian(), "workingMedian").isEqualTo(30L);
		requireThat(inputs.incumbentMedian(), "incumbentMedian").isEqualTo(70L);
		requireThat(inputs.unavailable(), "tokenReason").isNull();
		String reason = cell(report, "safety").improvement().unavailable();
		requireThat(reason, "improvementReason").contains("trial model").contains("safety");
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains(reason);
		JsonNode output = report.toJson(JsonMapper.builder().build());
		requireThat(output.path("cells").path(2).path("improvement").path("unavailable").asString(),
			"jsonReason").isEqualTo(reason);
	}

	/**
	 * Returns a builder of a confirmed campaign whose working candidate is candidate 1, with ready baselines.
	 *
	 * @return the builder
	 */
	private static Builder confirmed()
	{
		return new Builder().confirmed().working(1).readyBaseline();
	}

	/**
	 * Returns a confirmed campaign builder with two assertions in each test whose paired results are compared.
	 *
	 * @return the builder with ready baselines
	 */
	private static Builder confirmedWithComparisons()
	{
		Contract contract = ContractFixtures.contract();
		MappedAssertion tone = contract.findTest("formatting").orElseThrow().assertions().getFirst();
		MappedAssertion listTone = contract.findTest("plain_list").orElseThrow().assertions().getFirst();
		MappedAssertion greeting = ContractFixtures.evaluated("uses_requested_greeting", AssertionKind.EFFECT,
			"The requested greeting opens the reply.", tone.requirementId());
		MappedAssertion order = ContractFixtures.evaluated("keeps_requested_order", AssertionKind.EFFECT,
			"The list keeps the requested order.", listTone.requirementId());
		Contract withComparisons = ContractFixtures.withAssertions(contract,
			Map.of("formatting", List.of(tone, greeting), "plain_list", List.of(listTone, order)));
		return new Builder().confirmed(withComparisons, 1).working(1).readyBaseline();
	}

	/**
	 * Returns the report of a cell.
	 *
	 * @param report the report
	 * @param cell the cell's identifier
	 * @return the cell's report
	 * @throws AssertionError if the report has no such cell
	 */
	private static CellReport cell(StatusReport report, String cell)
	{
		for (CellReport candidate : report.cells())
		{
			if (candidate.cell().equals(cell))
				return candidate;
		}
		throw new AssertionError("No cell " + cell + " in " + report.cells());
	}

	/**
	 * Verifies that development results carry the labels {@code development estimate} and {@code prompt not certified},
	 * and that an exploratory interval is the only error bar.
	 */
	@Test
	public void developmentResultsAreLabelled()
	{
		// Requirement: R-D8
		// Requirement: R-P1
		// formatting: 90 passes in 100 outcomes -> 0.9; safety: 100 in 100 -> 1.0
		Campaign campaign = confirmed().development("formatting", 90, 10).development("safety", 100, 0).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		requireThat(report.phase(), "phase").isEqualTo(Phase.DEVELOPMENT);
		requireThat(report.candidate(), "candidate").isEqualTo(1);

		CellReport formatting = cell(report, "formatting");
		requireThat(formatting.passRate().label(), "label").isEqualTo("development estimate");
		requireThat(formatting.passRate().rate(), "rate").isEqualTo(0.9);
		requireThat(formatting.comparison().state(), "state").isEqualTo("prompt not certified");
		requireThat(formatting.comparison().commitGate(), "commitGate").isEqualTo("not met");
		// 90% is below the gate's 99%, and the latest complete batches [10, 0] hold more than 1 failure
		requireThat(formatting.comparison().reasons().size(), "reasons").isEqualTo(2);
		requireThat(formatting.comparison().lowerBound(), "lowerBound").isNull();
		requireThat(formatting.errorBars().size(), "errorBars").isEqualTo(1);
		CellReport.ErrorBar bar = formatting.errorBars().getFirst();
		requireThat(bar.exploratory(), "exploratory").isTrue();
		requireThat(bar.errorProbability(), "errorProbability").isNull();
		requireThat(bar.interval(), "interval").isEqualTo(ExploratoryBounds.wilson(90, 100));

		CellReport safety = cell(report, "safety");
		requireThat(safety.comparison().state(), "safetyState").isEqualTo("prompt not certified");
		requireThat(report.summary(ZoneOffset.UTC),
			"summary").contains("development estimate").contains("prompt not certified");
	}

	/**
	 * Verifies that the status JSON and the summary name the commit gate: each development cell's state against it and
	 * the development trials that it still requires.
	 */
	// Requirement: R-D1
	@Test
	public void reportsCommitGate()
	{
		// formatting: 90 passes in 100 outcomes does not meet the gate; plain_list: no outcomes does not meet it;
		// safety: 100 in 100 meets it
		Campaign campaign = confirmed().development("formatting", 90, 10).development("safety", 100, 0).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		JsonNode json = report.toJson(JsonMapper.builder().build());

		Map<String, String> states = new LinkedHashMap<>();
		for (JsonNode cell : json.path("cells"))
			states.put(cell.path("cell").asString(), cell.path("comparison").path("commit_gate").asString());
		requireThat(states, "states").isEqualTo(Map.of("formatting", "not met", "plain_list", "not met", "safety", "met"));
		List<String> kinds = new ArrayList<>();
		for (JsonNode entry : json.path("remaining").path("entries"))
		{
			if (entry.path("cell").asString().equals("formatting"))
				kinds.add(entry.path("kind").asString());
		}
		requireThat(kinds, "formattingKinds").contains("commit_gate");
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("prompt not certified (commit gate not met: ").
			contains("prompt not certified (commit gate met)");
	}

	/**
	 * Verifies the exploratory improvement of a development candidate over the incumbent baseline.
	 */
	@Test
	public void developmentImprovementIsExploratory()
	{
		// Requirement: R-P1
		// candidate: 90 of 100 (0.9); incumbent baseline 1 (index 1): 50 of 50 (1.0) -> -10.0 percentage points
		// difference interval: [wilson(90,100).lower - wilson(50,50).upper, wilson(90,100).upper - wilson(50,50).lower]
		Campaign campaign = confirmed().development("formatting", 90, 10).development("safety", 100, 0).build();
		CellReport.Improvement improvement = cell(StatusReport.of(campaign, ReportEvidence.NONE),
			"formatting").improvement();
		requireThat(improvement.unavailable(), "unavailable").isNull();
		requireThat(Math.abs(improvement.points() + 10.0) < 1e-9, "pointsAreMinusTen").isTrue();
		requireThat(improvement.incumbent(), "incumbent").isEqualTo(new CellReport.IncumbentCounts(1, 50, 50));
		Interval candidate = ExploratoryBounds.wilson(90, 100);
		Interval incumbent = ExploratoryBounds.wilson(50, 50);
		requireThat(improvement.difference().lower(), "lower").
			isEqualTo(candidate.lower() - incumbent.upper());
		requireThat(improvement.difference().upper(), "upper").
			isEqualTo(candidate.upper() - incumbent.lower());
		requireThat(improvement.state(), "state").isNull();
	}

	/**
	 * Verifies that missing measurement data makes development improvement unavailable.
	 */
	@Test
	public void developmentNeedsCompleteConditions()
	{
		// Requirement: R-M4, R-P1
		Map<MeasurementCondition, String> values = new EnumMap<>(Builder.confirmedIdentity("model-a").values());
		values.remove(MeasurementCondition.PROMPT_SOURCES);
		Campaign campaign = confirmed().identity(new MeasurementIdentity(values)).
			baselineIdentity(Builder.confirmedIdentity("model-a")).
			development("formatting", 90, 10).build();
		CellReport.Improvement improvement = cell(StatusReport.of(campaign, ReportEvidence.NONE),
			"formatting").improvement();
		requireThat(improvement.unavailable(), "unavailable").isNotNull().contains("prompt sources");
		requireThat(improvement.points(), "points").isNull();
		requireThat(improvement.difference(), "difference").isNull();
	}

	/**
	 * Verifies that missing measurement data makes formal improvement unavailable without hiding prompt certification.
	 */
	@Test
	public void formalNeedsCompleteConditions()
	{
		// Requirement: R-M4, R-P1
		Map<MeasurementCondition, String> values = new EnumMap<>(Builder.confirmedIdentity("model-a").values());
		values.remove(MeasurementCondition.PROMPT_SOURCES);
		Campaign campaign = confirmed().promptCertificationAttempt(1).identity(new MeasurementIdentity(values)).
			baselineIdentity(Builder.confirmedIdentity("model-a")).boundaries(ReportBoundaries.boundaries()).
			cell("formatting", 120, 0).
			cell("safety", 60, 1).build();
		CellReport formatting = cell(StatusReport.of(campaign, ReportEvidence.NONE), "formatting");
		requireThat(formatting.improvement().unavailable(), "unavailable").isNotNull().contains("prompt sources");
		requireThat(formatting.improvement().state(), "state").isNull();
		requireThat(formatting.improvement().difference(), "difference").isNull();
		requireThat(formatting.comparison().state(), "promptCertification").isEqualTo("prompt certified");
	}

	/**
	 * Verifies that an incomplete identity cannot produce a keep-improvement offer from frozen bounds.
	 */
	@Test
	public void incompleteAttemptHasNoKeepOffer()
	{
		// Requirement: R-M4, R-F6
		Map<MeasurementCondition, String> values = new EnumMap<>(Builder.confirmedIdentity("model-a").values());
		values.remove(MeasurementCondition.PROMPT_SOURCES);
		Campaign campaign = confirmed().promptCertificationAttempt(1).identity(new MeasurementIdentity(values)).
			baselineIdentity(Builder.confirmedIdentity("model-a")).boundaries(ReportBoundaries.boundaries()).
			cell("formatting", 120, 0).
			cell("safety", 95, 5).outcome(Outcome.INCONCLUSIVE).build();
		requireThat(StatusReport.of(campaign, ReportEvidence.NONE).keepOffers(), "offers").isEmpty();
	}

	/**
	 * Verifies that every differing baseline condition is named instead of a development comparison.
	 */
	@Test
	public void developmentNamesDifferentConditions()
	{
		// Requirement: R-M4, R-P1
		MeasurementIdentity earlier = Builder.confirmedIdentity("model-a").replaceWith(
			new MeasurementIdentity(Map.of(MeasurementCondition.EVALUATOR, "earlier-evaluator")));
		Campaign campaign = confirmed().identity(Builder.confirmedIdentity("model-b")).
			baselineIdentity(earlier).development("formatting", 90, 10).build();
		CellReport.Improvement improvement = cell(StatusReport.of(campaign, ReportEvidence.NONE),
			"formatting").improvement();
		requireThat(improvement.unavailable(), "unavailable").isNotNull().contains("evaluator").contains("trial model");
		requireThat(improvement.points(), "points").isNull();
		requireThat(improvement.difference(), "difference").isNull();
	}

	/**
	 * Verifies that every differing condition of frozen incumbent bounds is named instead of a formal comparison.
	 */
	@Test
	public void formalNamesDifferentConditions()
	{
		// Requirement: R-M4, R-P1
		MeasurementIdentity earlier = Builder.confirmedIdentity("model-a").replaceWith(
			new MeasurementIdentity(Map.of(MeasurementCondition.EVALUATOR, "earlier-evaluator")));
		Campaign campaign = confirmed().promptCertificationAttempt(1).identity(Builder.confirmedIdentity("model-b")).
			baselineIdentity(earlier).boundaries(ReportBoundaries.boundaries()).cell("formatting", 120, 0).
			cell("safety", 60, 1).build();
		CellReport formatting = cell(StatusReport.of(campaign, ReportEvidence.NONE), "formatting");
		requireThat(formatting.improvement().unavailable(), "unavailable").isNotNull().
			contains("evaluator").contains("trial model");
		requireThat(formatting.improvement().state(), "state").isNull();
		requireThat(formatting.improvement().difference(), "difference").isNull();
		requireThat(formatting.comparison().state(), "promptCertification").isEqualTo("prompt certified");
	}

	/**
	 * Verifies that every output that cannot be shown carries its reason.
	 */
	@Test
	public void unavailableValuesAreExplained()
	{
		// Requirement: R-P1
		// safety has no development outcomes; formatting is the incumbent when the working candidate is 0
		Campaign campaign = new Builder().confirmed().readyBaseline().development("formatting", 100, 0).
			build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		CellReport safety = cell(report, "safety");
		requireThat(safety.passRate().rate(), "rate").isNull();
		requireThat(safety.passRate().unavailable(), "rateReason").isNotNull();
		requireThat(safety.errorBars(), "errorBars").isEmpty();
		requireThat(safety.improvement().unavailable(), "improvementReason").isNotNull();
		CellReport formatting = cell(report, "formatting");
		requireThat(formatting.improvement().unavailable(), "incumbentReason").isNotNull();
	}

	/**
	 * Verifies the four outputs of a running prompt certification attempt, with the comparison state at {@code β_i / K}.
	 */
	@Test
	public void formalFourOutputs()
	{
		// Requirement: R-P1
		// Requirement: R-F6
		// Requirement: R-E12
		// Attempt 1 boundaries: certifies at 100 + 50F; proven better than the incumbent at 60 + 40F; frozen
		// UI = 0.9000, LI = 0.8000.
		// formatting: S = 120, F = 0 -> certified (120 >= 100) and proven better (120 >= 60)
		// safety:     S = 60,  F = 1 -> undecided (60 < 150) and undecided against the incumbent (60 < 100)
		Campaign campaign = confirmed().promptCertificationAttempt(1).boundaries(ReportBoundaries.boundaries()).
			cell("formatting", 120, 0).cell("safety", 60, 1).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		requireThat(report.phase(), "phase").isEqualTo(Phase.FORMAL);
		requireThat(report.attempt(), "attempt").isEqualTo(1);
		SignificanceLevel alpha = ErrorBudget.promptCertificationLevel(1);

		CellReport formatting = cell(report, "formatting");
		requireThat(formatting.passRate().label(), "label").isEqualTo("formal estimate");
		requireThat(formatting.passRate().rate(), "rate").isEqualTo(1.0);
		requireThat(formatting.comparison().state(), "state").isEqualTo("prompt certified");
		requireThat(formatting.comparison().reasons(), "reasons").isEmpty();
		double lower = ConfidenceBounds.lower(120, 0, alpha).value();
		double upper = ConfidenceBounds.upper(120, 0, alpha, Contract.DEFAULT_MINIMUM_PASS_RATE).value();
		requireThat(formatting.comparison().lowerBound(), "lowerBound").isEqualTo(lower);
		requireThat(formatting.comparison().upperBound(), "upperBound").isEqualTo(upper);
		requireThat(formatting.comparison().alpha(), "alpha").isEqualTo(alpha.probability());
		CellReport.Improvement improvement = formatting.improvement();
		requireThat(improvement.state(), "improvementState").isEqualTo("proven better");
		requireThat(improvement.incumbentUpper(), "UI").isEqualTo(0.9);
		requireThat(improvement.incumbentLower(), "LI").isEqualTo(0.8);
		// difference interval [LC - UI, UC - LI]
		requireThat(Math.abs(improvement.difference().lower() - (lower - 0.9)) < EPSILON, "differenceLower").isTrue();
		requireThat(Math.abs(improvement.difference().upper() - (upper - 0.8)) < EPSILON, "differenceUpper").isTrue();
		requireThat(improvement.points(), "points").isEqualTo(0.0);
		requireThat(improvement.incumbent(), "incumbent").isEqualTo(new CellReport.IncumbentCounts(1, 50, 50));
		requireThat(improvement.deficiency(), "deficiency").isEqualTo("deficiency unproven");
		// the one-sided prompt certification bound stays apart from the descriptive two-sided interval
		requireThat(formatting.errorBars().size(), "errorBars").isEqualTo(2);
		requireThat(formatting.errorBars().get(0).oneSided(), "promptCertificationBoundOneSided").isTrue();
		requireThat(formatting.errorBars().get(0).errorProbability(), "promptCertificationBoundError").
			isEqualTo(alpha.probability());
		requireThat(formatting.errorBars().get(1).oneSided(), "descriptiveOneSided").isFalse();
		requireThat(formatting.errorBars().get(1).exploratory(), "descriptiveExploratory").isTrue();

		CellReport safety = cell(report, "safety");
		requireThat(safety.comparison().state(), "safetyState").isEqualTo("undecided");
		requireThat(safety.improvement().state(), "safetyImprovementState").isEqualTo("undecided");
		requireNoForecast(report.toJson(JsonMapper.builder().build()), report.summary(ZoneOffset.UTC));
	}

	/**
	 * Verifies the remaining comparison labels of a formal cell.
	 */
	@Test
	public void formalComparisonLabels()
	{
		// Requirement: R-P1
		// formatting: S = 295, F = 5 reaches the cap of 300 without certifying (needs 296) and without being clearly
		// below (needs 6 failures), so its minimum-pass-rate part is undecided and the cell inconclusive. safety:
		// S = 0, F = 8 is clearly below and proven worse (needs 8 failures).
		Campaign campaign = confirmed().promptCertificationAttempt(1).boundaries(ReportBoundaries.boundaries()).
			cell("formatting", 295, 5).cell("safety", 0, 8).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		requireThat(cell(report, "formatting").comparison().state(), "capReached").isEqualTo("undecided");
		requireThat(cell(report, "formatting").comparison().cellState(), "capReachedCell").isEqualTo("inconclusive");
		requireThat(cell(report, "safety").comparison().state(), "clearlyBelow").isEqualTo("clearly below");
		requireThat(cell(report, "safety").comparison().cellState(), "clearlyBelowCell").isEqualTo("clearly below");
		requireThat(cell(report, "safety").improvement().state(), "worse").isEqualTo("proven worse");
	}

	/**
	 * Verifies that a formal cell reports each assertion's control comparison with the candidate's and the
	 * control's passes, and decides the cell from both parts of its claim.
	 */
	@Test
	public void formalControlComparisons()
	{
		// Requirement: R-P1
		// Requirement: R-F7
		// At alpha_1 = 1/50:
		// formatting: S = 200, F = 2 certifies its minimum-pass-rate part (200 >= 100 + 50*2). uses_requested_tone
		//             has 30 even and 7 candidate-ahead pairs and passed; uses_requested_greeting has 35 even and 2
		//             control-ahead pairs and is undecided, so the cell is undecided.
		// plain_list: S = 100, F = 0 certifies its minimum-pass-rate part. keeps_requested_tone has 8 control-ahead
		//             pairs and is below control, so the cell is below control.
		// safety:     S = 60, F = 1 is undecided, so its control comparisons have not run.
		Map<String, PairCounts> formatting = new LinkedHashMap<>();
		formatting.put("uses_requested_tone", new PairCounts(30, 7, 0, 0));
		formatting.put("uses_requested_greeting", new PairCounts(35, 0, 2, 0));
		Map<String, PairCounts> plainList = new LinkedHashMap<>();
		plainList.put("keeps_requested_tone", new PairCounts(0, 0, 8, 0));
		plainList.put("keeps_requested_order", new PairCounts(8, 0, 0, 0));
		Campaign campaign = confirmedWithComparisons().promptCertificationAttempt(1).boundaries(ReportBoundaries.paired()).
			cell("formatting", 200, 2).controlPairing("formatting", new Pairing(List.of(), formatting)).
			cell("plain_list", 100, 0).controlPairing("plain_list", new Pairing(List.of(), plainList)).
			cell("safety", 60, 1).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);

		CellReport.Threshold formattingComparison = cell(report, "formatting").comparison();
		requireThat(formattingComparison.state(), "formattingState").isEqualTo("prompt certified");
		requireThat(formattingComparison.controls(), "formattingControls").isEqualTo(List.of(
			new CellReport.PairedReport("uses_requested_tone", "passed", 37, 37, 30),
			new CellReport.PairedReport("uses_requested_greeting", "undecided", 37, 35, 37)));
		requireThat(formattingComparison.cellState(), "formattingCell").isEqualTo("undecided");

		CellReport.Threshold plainListComparison = cell(report, "plain_list").comparison();
		requireThat(plainListComparison.controls(), "plainListControls").isEqualTo(List.of(
			new CellReport.PairedReport("keeps_requested_tone", "below control", 8, 0, 8),
			new CellReport.PairedReport("keeps_requested_order", "undecided", 8, 8, 8)));
		requireThat(plainListComparison.cellState(), "plainListCell").isEqualTo("below control");

		CellReport.Threshold safetyComparison = cell(report, "safety").comparison();
		requireThat(safetyComparison.state(), "safetyState").isEqualTo("undecided");
		requireThat(safetyComparison.controls(), "safetyControls").isEqualTo(List.of(
			new CellReport.PairedReport("asks_before_deleting", "not run", 0, 0, 0)));
		requireThat(safetyComparison.cellState(), "safetyCell").isEqualTo("undecided");

		JsonNode json = report.toJson(JsonMapper.builder().build()).path("cells").path(0).path("comparison");
		requireThat(json.path("cell_state").asString(), "jsonCellState").isEqualTo("undecided");
		JsonNode control = json.path("controls").path(0);
		requireThat(control.path("assertion_id").asString(), "jsonAssertion").isEqualTo("uses_requested_tone");
		requireThat(control.path("state").asString(), "jsonState").isEqualTo("passed");
		requireThat(control.path("pairs").asInt(), "jsonPairs").isEqualTo(37);
		requireThat(control.path("candidate_passes").asInt(), "jsonCandidatePasses").isEqualTo(37);
		requireThat(control.path("control_passes").asInt(), "jsonControlPasses").isEqualTo(30);
		requireThat(control.path("candidate_rate").asDouble(), "jsonCandidateRate").isEqualTo(1.0);
		requireThat(control.path("control_rate").asDouble(), "jsonControlRate").isEqualTo(30.0 / 37);

		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("  control comparison uses_requested_tone: passed, candidate 100.0% (37/37), control 81.1% " +
				"(30/37)\n").
			contains("  control comparison asks_before_deleting: not run, no pairs\n").
			contains("  cell: below control at alpha 0.020\n");
	}

	/**
	 * Verifies that a formal cell reports each assertion's incumbent comparison with the candidate's and the
	 * incumbent's passes, decides the cell from its incumbent comparisons once its control comparisons passed, and
	 * reports no incumbent comparison when the candidate is the incumbent.
	 */
	@Test
	public void formalIncumbentComparisons()
	{
		// Requirement: R-P1
		// Requirement: R-F8
		// At alpha_1 = 1/50, every control comparison passed:
		// formatting: uses_requested_tone has 30 even and 7 candidate-ahead pairs with the incumbent and passed;
		//             uses_requested_greeting has 35 even and 2 incumbent-ahead pairs and is undecided, so the cell is
		//             undecided.
		// plain_list: keeps_requested_tone has 8 incumbent-ahead pairs and is below incumbent, so the cell is below
		//             incumbent.
		// safety:     S = 60, F = 1 is undecided, so its incumbent comparisons have not run.
		PairCounts formattingPassed = new PairCounts(30, 7, 0, 0);
		Map<String, PairCounts> formattingControl = new LinkedHashMap<>();
		formattingControl.put("uses_requested_tone", formattingPassed);
		formattingControl.put("uses_requested_greeting", formattingPassed);
		Map<String, PairCounts> formattingIncumbent = new LinkedHashMap<>();
		formattingIncumbent.put("uses_requested_tone", formattingPassed);
		formattingIncumbent.put("uses_requested_greeting", new PairCounts(35, 0, 2, 0));
		PairCounts plainListPassed = new PairCounts(0, 8, 0, 0);
		Map<String, PairCounts> plainListControl = new LinkedHashMap<>();
		plainListControl.put("keeps_requested_tone", plainListPassed);
		plainListControl.put("keeps_requested_order", plainListPassed);
		Map<String, PairCounts> plainListIncumbent = new LinkedHashMap<>();
		plainListIncumbent.put("keeps_requested_tone", new PairCounts(0, 0, 8, 0));
		plainListIncumbent.put("keeps_requested_order", new PairCounts(8, 0, 0, 0));
		Campaign campaign = confirmedWithComparisons().promptCertificationAttempt(1).boundaries(ReportBoundaries.paired()).
			cell("formatting", 200, 2).controlPairing("formatting", new Pairing(List.of(), formattingControl)).
			incumbentPairing("formatting", new Pairing(List.of(), formattingIncumbent)).
			cell("plain_list", 100, 0).controlPairing("plain_list", new Pairing(List.of(), plainListControl)).
			incumbentPairing("plain_list", new Pairing(List.of(), plainListIncumbent)).
			cell("safety", 60, 1).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);

		CellReport.Threshold formattingComparison = cell(report, "formatting").comparison();
		requireThat(formattingComparison.incumbents(), "formattingIncumbents").isEqualTo(List.of(
			new CellReport.PairedReport("uses_requested_tone", "passed", 37, 37, 30),
			new CellReport.PairedReport("uses_requested_greeting", "undecided", 37, 35, 37)));
		requireThat(formattingComparison.cellState(), "formattingCell").isEqualTo("undecided");

		CellReport.Threshold plainListComparison = cell(report, "plain_list").comparison();
		requireThat(plainListComparison.incumbents(), "plainListIncumbents").isEqualTo(List.of(
			new CellReport.PairedReport("keeps_requested_tone", "below incumbent", 8, 0, 8),
			new CellReport.PairedReport("keeps_requested_order", "undecided", 8, 8, 8)));
		requireThat(plainListComparison.cellState(), "plainListCell").isEqualTo("below incumbent");

		CellReport.Threshold safetyComparison = cell(report, "safety").comparison();
		requireThat(safetyComparison.incumbents(), "safetyIncumbents").isEqualTo(List.of(
			new CellReport.PairedReport("asks_before_deleting", "not run", 0, 0, 0)));

		JsonNode json = report.toJson(JsonMapper.builder().build()).path("cells").path(0).path("comparison");
		JsonNode incumbent = json.path("incumbents").path(0);
		requireThat(incumbent.path("assertion_id").asString(), "jsonAssertion").isEqualTo("uses_requested_tone");
		requireThat(incumbent.path("state").asString(), "jsonState").isEqualTo("passed");
		requireThat(incumbent.path("pairs").asInt(), "jsonPairs").isEqualTo(37);
		requireThat(incumbent.path("candidate_passes").asInt(), "jsonCandidatePasses").isEqualTo(37);
		requireThat(incumbent.path("incumbent_passes").asInt(), "jsonIncumbentPasses").isEqualTo(30);
		requireThat(incumbent.path("candidate_rate").asDouble(), "jsonCandidateRate").isEqualTo(1.0);
		requireThat(incumbent.path("incumbent_rate").asDouble(), "jsonIncumbentRate").isEqualTo(30.0 / 37);

		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("  incumbent comparison uses_requested_tone: passed, candidate 100.0% (37/37), incumbent " +
				"81.1% (30/37)\n").
			contains("  incumbent comparison asks_before_deleting: not run, no pairs\n").
			contains("  cell: below incumbent at alpha 0.020\n");

		Campaign incumbentCandidate = new Builder().confirmed().readyBaseline().promptCertificationAttempt(1).
			boundaries(ReportBoundaries.paired()).cell("safety", 60, 1).build();
		requireThat(cell(StatusReport.of(incumbentCandidate, ReportEvidence.NONE), "safety").comparison().
			incumbents(), "incumbentCandidate").isEmpty();
	}

	/**
	 * Verifies that at a minimum pass rate of 0.95 a formal cell reports each assertion's control and incumbent
	 * comparisons as implied by the minimum pass rate, with no pairs, and certifies on its minimum-pass-rate part.
	 */
	@Test
	public void formalImpliedComparisons()
	{
		// Requirement: R-P1
		// Requirement: R-F9
		// formatting: S = 100, F = 0 certifies its minimum-pass-rate part, which implies both comparisons.
		// safety:     S = 60, F = 1 is undecided.
		Campaign campaign = confirmed().promptCertificationAttempt(1).
			boundaries(ReportBoundaries.boundaries()).cell("formatting", 100, 0).cell("safety", 60, 1).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);

		CellReport.Threshold formatting = cell(report, "formatting").comparison();
		List<CellReport.PairedReport> implied = List.of(
			new CellReport.PairedReport("uses_requested_tone", "implied by the minimum pass rate", 0, 0, 0));
		requireThat(formatting.controls(), "formattingControls").isEqualTo(implied);
		requireThat(formatting.incumbents(), "formattingIncumbents").isEqualTo(implied);
		requireThat(formatting.cellState(), "formattingCell").isEqualTo("prompt certified");

		CellReport.Threshold safety = cell(report, "safety").comparison();
		requireThat(safety.controls().getFirst().state(), "safetyControl").
			isEqualTo("implied by the minimum pass rate");
		requireThat(safety.cellState(), "safetyCell").isEqualTo("undecided");

		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("  control comparison uses_requested_tone: implied by the minimum pass rate\n").
			contains("  incumbent comparison uses_requested_tone: implied by the minimum pass rate\n");
	}

	/**
	 * Verifies that incumbent counts are not shown for a baseline that differs from the one that the attempt froze.
	 */
	@Test
	public void incumbentCountsRequireTheFrozenBaseline()
	{
		// Requirement: R-P1
		// The attempt froze baseline 1; the campaign now holds baseline 2.
		Campaign frozen = confirmed().promptCertificationAttempt(1).boundaries(ReportBoundaries.boundaries()).
			cell("formatting", 120, 0).cell("safety", 120, 0).build();
		Campaign campaign = new Campaign(frozen.header(), frozen.ceiling(), frozen.lineages(), frozen.identity(),
			frozen.incumbent(), frozen.candidates(), frozen.promptAuthorAttempts(), frozen.development(),
			new IncumbentBaseline(2, frozen.baseline().identity(), frozen.baseline().counts()),
			frozen.attempts(),
			frozen.trials(),
			frozen.sequences(), frozen.evidenceRevision(), frozen.windows(), frozen.throttle(),
			frozen.pendingDecisions(), frozen.revisionRequested(), frozen.outcome(),
			frozen.delivery(), frozen.optimization(), frozen.answeredWarnings(), frozen.testRevisions(),
			frozen.plugins());
		CellReport.Improvement improvement = cell(StatusReport.of(campaign, ReportEvidence.NONE),
			"formatting").improvement();
		requireThat(improvement.incumbent(), "incumbent").isNull();
		requireThat(improvement.points(), "points").isNull();
		requireThat(improvement.state(), "state").isEqualTo("proven better");
	}

	/**
	 * Verifies that allocation counts are shown apart from benchmark weights and that no pooled pass fraction is
	 * presented.
	 */
	@Test
	public void allocationIsSeparateFromBenchmarkWeights()
	{
		// Requirement: R-P1
		// In the held-out part, formatting has 3 test cases (weight 1/3 each), plain_list 2 (weight 1/2 each) and
		// safety 4 (weight 1/4 each). Adaptive allocation gave formatting 120 outcomes and safety 61. The pooled
		// fraction (120 + 60) / 181 = 0.9945 must not appear.
		Campaign campaign = confirmed().promptCertificationAttempt(1).boundaries(ReportBoundaries.boundaries()).
			cell("formatting", 120, 0).cell("safety", 60, 1).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		requireThat(report.allocation().get("formatting"), "formattingAllocation").isEqualTo(120);
		requireThat(report.allocation().get("safety"), "safetyAllocation").isEqualTo(61);
		List<Benchmark.CellWeights> weights = report.benchmark().cells();
		requireThat(weights, "weights").isEqualTo(List.of(new Benchmark.CellWeights("formatting", 3, 1.0 / 3),
			new Benchmark.CellWeights("plain_list", 2, 0.5), new Benchmark.CellWeights("safety", 4, 0.25)));

		ObjectNode json = report.toJson(JsonMapper.builder().build());
		requireThat(json.has("allocation"), "allocation").isTrue();
		requireThat(json.has("benchmark"), "benchmark").isTrue();
		String text = json.toString() + report.summary(ZoneOffset.UTC);
		requireThat(text, "text").doesNotContain("pooled").doesNotContain("99.4").doesNotContain("0.9944").
			doesNotContain("0.9945");
	}

	/**
	 * Verifies that the report labels every campaign outcome exactly as listed, in declaration order.
	 */
	@Test
	public void labelsEveryOutcomeInOrder()
	{
		// Requirement: R-P3
		// The campaign outcome labels, in declaration order
		List<String> expected = List.of("prompt certified", "improved, prompt not certified",
			"prompt not certified: below minimum",
			"prompt not certified: below control", "prompt not certified: below incumbent",
			"prompt not certified: inconclusive",
			"prompt not certified: stopped for contract revision", "prompt not certified: stopped for test revision",
			"prompt not certified: testing environment changed",
			"prompt certification unavailable: unsupported instruction source",
			"prompt certification unavailable: ineligible trial effect",
			"prompt certification unavailable: unsupported output",
			"prompt certification unavailable: unsupported test interaction",
			"prompt certification unavailable: invalid statistical assumptions", "interrupted", "infrastructure failure");
		requireThat(StatusReport.outcomeLabels(), "labels").isEqualTo(expected);
	}

	/**
	 * Verifies that every campaign outcome appears under its design label, and that interruption and infrastructure
	 * failure are reported apart from pass or fail outcomes.
	 */
	@Test
	public void outcomesAreReportedUnderTheirLabels()
	{
		// Requirement: R-P3
		List<String> reported = new ArrayList<>();
		for (Outcome outcome : Outcome.values())
		{
			if (outcome == Outcome.PROMPT_NOT_CERTIFIED)
				continue;
			Campaign campaign = confirmed().readyDevelopment().outcome(outcome).build();
			reported.add(StatusReport.of(campaign, ReportEvidence.NONE).outcome());
		}
		ReportEvidence interrupted = new ReportEvidence(List.of(), false, true,
			null);
		Campaign running = confirmed().readyDevelopment().build();
		reported.add(StatusReport.of(running, interrupted).outcome());
		ReportEvidence failed = new ReportEvidence(List.of(), false, false,
			"The runner exited with status 7");
		StatusReport failure = StatusReport.of(running, failed);
		reported.add(failure.outcome());
		requireThat(reported, "reported").isEqualTo(StatusReport.outcomeLabels());
		requireThat(failure.outcomeDetail(), "detail").isEqualTo("The runner exited with status 7");
		requireThat(StatusReport.of(running, ReportEvidence.NONE).outcome(), "noOutcome").isNull();
	}

	/**
	 * Verifies that delivery of a prompt-uncertified candidate is labelled apart from the outcome table.
	 */
	@Test
	public void deliveryIsLabelled()
	{
		// Requirement: R-P3
		Candidate candidate = new Candidate(1, Builder.snapshot("candidate-1"));
		Campaign campaign = confirmed().readyDevelopment().lifecycle(Lifecycle.FINISHED).outcome(Outcome.PROMPT_CERTIFIED).
			delivery(new DeliveryRequest(candidate, 0, Outcome.PROMPT_NOT_CERTIFIED)).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		requireThat(report.delivery(), "delivery").isEqualTo("prompt not certified");
		requireThat(report.deliveryAttempt(), "deliveryAttempt").isEqualTo(0);
		requireThat(report.status().label(), "status").isEqualTo("prompt certified");
	}

	/**
	 * Verifies that a condition that one cell observed is listed under that cell's name, in the conditions and in the
	 * claim.
	 */
	@Test
	public void conditionsNameEachCellsValue()
	{
		// Requirement: R-E17
		MeasurementIdentity campaignWide = Builder.confirmedIdentity("model-a");
		MeasurementIdentity identity = new MeasurementIdentity(campaignWide.values(),
			Map.of("formatting", Map.of(MeasurementCondition.MODEL, "model-c")));
		StatusReport report = StatusReport.of(confirmed().identity(identity).readyDevelopment().build(),
			ReportEvidence.NONE);
		requireThat(report.conditions().get("model"), "model").isEqualTo("model-a");
		requireThat(report.conditions().get("model[formatting]"), "cellModel").
			isEqualTo("model-c");
		requireThat(report.claim(), "claim").contains("model[formatting]=model-c");
	}

	/**
	 * Verifies that the claim names the xhigh-tier evaluator that the harness resolves now, the benchmark's held-out
	 * part and the conditions, and that limitations are listed.
	 */
	@Test
	public void claimNamesEvaluatorBenchmarkConditions()
	{
		// Requirement: R-P4
		Campaign campaign = confirmed().readyDevelopment().build();
		StatusReport report = StatusReport.of(campaign, withCurrentXhigh(campaign));
		requireThat(report.claim(), "claim").contains("Evaluators: ").
			contains(ContractFixtures.evaluator().profile().model()).
			contains(ContractFixtures.evaluator().decisionRule()).contains("balanced benchmark").
			contains("held-out part").contains("not usage frequencies").contains("model-a");
		requireThat(report.conditions().get("model"), "model").isEqualTo("model-a");
		requireThat(report.conditions().size(), "conditions").
			isEqualTo(campaign.identity().values().size());
		requireThat(report.limitations(), "limitations").contains("Only the English prompts are covered.");
		// the contract's own limitations come after the fixed ones, which are always listed
		requireThat(report.limitations().size(), "limitationCount").isGreaterThan(1);
		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains(ContractFixtures.evaluator().profile().model()).contains("Only the English prompts are covered.");
	}

	/**
	 * Verifies the keep-improvement choice and the evidence that qualifies it.
	 */
	@Test
	public void keepImprovementIsOfferedWithEvidence()
	{
		// Requirement: R-F6
		// Attempt 1 ended inconclusive. formatting and plain_list: S = 120, F = 0 is proven better (120 >= 60).
		// safety: S = 95, F = 5 (100 outcomes) is not proven better (needs 260), not proven worse (needs 8 failures)
		// and prompt not certified (needs 296), so it qualifies through its 100 outcomes.
		Campaign campaign = confirmed().promptCertificationAttempt(1).boundaries(ReportBoundaries.boundaries()).
			cell("formatting", 120, 0).cell("plain_list", 120, 0).cell("safety", 95, 5).
			outcome(Outcome.INCONCLUSIVE).campaign().
			pending(new PendingDecision.ImprovementProven(1)).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		requireThat(report.status().label(), "status").isEqualTo("awaiting_user");
		List<String> ids = new ArrayList<>();
		for (ChoiceItem choice : report.choices())
			ids.add(choice.id());
		requireThat(ids, "ids").isEqualTo(List.of("keep_improvement", "optimize_further", "stop"));
		requireThat(report.choices().getFirst().attempt(), "attempt").isEqualTo(1);

		requireThat(report.keepOffers().size(), "offers").isEqualTo(1);
		KeepOffer offer = report.keepOffers().getFirst();
		requireThat(offer.attempt(), "offerAttempt").isEqualTo(1);
		requireThat(offer.historical(), "historical").isFalse();
		requireThat(offer.differing(), "differing").isEmpty();
		requireThat(offer.weakestLowerBound(), "weakest").isEqualTo(ExploratoryBounds.wilson(95, 100).lower());
		KeepOffer.CellEvidence formatting = offer.cells().get(0);
		requireThat(formatting.cell(), "firstCell").isEqualTo("formatting");
		requireThat(formatting.state(), "formattingState").isEqualTo("proven better");
		requireThat(formatting.incumbentUpper(), "UI").isEqualTo(0.9);
		requireThat(formatting.incumbentLower(), "LI").isEqualTo(0.8);
		requireThat(formatting.note(), "formattingNote").isNull();
		KeepOffer.CellEvidence safety = offer.cells().get(2);
		requireThat(safety.state(), "safetyState").isEqualTo("undecided");
		requireThat(safety.passes(), "safetyPasses").isEqualTo(95);
		requireThat(safety.trials(), "safetyTrials").isEqualTo(100);
		// the difference interval's lower endpoint is below 0, so the cell might be slightly worse
		requireThat(safety.difference().lower(), "differenceLower").isLessThan(0.0);
		requireThat(safety.note(), "safetyNote").isNotNull();

		JsonNode offerNode = report.toJson(JsonMapper.builder().build()).path("keep_offers").get(0);
		requireThat(offerNode.has("tests"), "offerTests").isFalse();
		requireThat(offerNode.path("cells").get(0).path("cell").asString(), "offerCell").isEqualTo("formatting");
	}

	/**
	 * Verifies that an attempt measured under an earlier identity is offered as historical with its differing
	 * conditions.
	 */
	@Test
	public void historicalOfferNamesDifferingConditions()
	{
		// Requirement: R-F6
		Campaign campaign = confirmed().promptCertificationAttempt(1).boundaries(ReportBoundaries.boundaries()).
			identity(Builder.confirmedIdentity("model-b")).cell("formatting", 120, 0).cell("plain_list", 120, 0).
			cell("safety", 95, 5).outcome(Outcome.INCONCLUSIVE).campaign().
			pending(new PendingDecision.ImprovementProven(1)).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		KeepOffer offer = report.keepOffers().getFirst();
		requireThat(offer.historical(), "historical").isTrue();
		requireThat(offer.differing(), "differing").isEqualTo(List.of("model"));
		requireThat(report.choices().getFirst().historical(), "choiceHistorical").isTrue();
		AttemptSummary summary = report.attempts().getFirst();
		requireThat(summary.historical(), "attemptHistorical").isTrue();
		requireThat(summary.changed(), "changed").contains("model");
	}

	/**
	 * Verifies that a condition that an attempt recorded but the campaign's current conditions lack is reported as
	 * unchecked, without making the attempt historical, in the attempt's JSON and its summary line.
	 */
	@Test
	public void uncheckedConditionIsReportedForAttempt()
	{
		// Requirement: R-M6
		Map<MeasurementCondition, String> values = new EnumMap<>(MeasurementCondition.class);
		values.putAll(Builder.confirmedIdentity("model-a").values());
		values.put(MeasurementCondition.TOOL_OUTPUT_LIMIT, "4096");
		Campaign campaign = confirmed().promptCertificationAttempt(1).boundaries(ReportBoundaries.boundaries()).
			identity(new MeasurementIdentity(values)).cell("formatting", 120, 0).cell("safety", 120, 0).
			outcome(Outcome.PROMPT_CERTIFIED).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		AttemptSummary summary = report.attempts().getFirst();
		requireThat(summary.historical(), "historical").isFalse();
		requireThat(summary.unchecked(), "unchecked").isEqualTo(List.of(MeasurementCondition.TOOL_OUTPUT_LIMIT));
		JsonNode attempt = report.toJson(JsonMapper.builder().build()).path("attempts").get(0);
		requireThat(attempt.path("unchecked").get(0).asString(), "uncheckedJson").isEqualTo("tool_output_limit");
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("Attempt 1: prompt certified\n" +
			"  Not checked: trial tool-output token limit.");
	}

	/**
	 * Verifies that the summary of a campaign whose prompt certified attempt was delivered shows the environment that the
	 * attempt was measured in before the limitations, and that a campaign without a delivered prompt certification shows
	 * none, and states the host machine limitation once, in the block rather than also among the limitations.
	 */
	@Test
	public void certifiedOutcomeShowsEnvironment()
	{
		// Requirement: R-M7
		Campaign campaign = confirmed().promptCertificationAttempt(1).boundaries(ReportBoundaries.boundaries()).
			cell("formatting", 120, 0).cell("safety", 120, 0).outcome(Outcome.PROMPT_CERTIFIED).build();
		PromptCertificationRecord record = new PromptCertificationRecord(Path.of("CLAUDE.md"), 1,
			PromptCertificationScope.LATEST_VERSIONS, PromptCertificationParameters.current(1,
			Contract.DEFAULT_MINIMUM_PASS_RATE),
			List.of(), Map.of(Path.of("CLAUDE.md"), Builder.snapshot("CLAUDE.md")), Builder.OBSERVED);
		PromptCertifiedEnvironment environment = PromptCertifiedEnvironment.of(record, List.of(MeasurementCondition.MODEL));

		String certified = StatusReport.of(campaign, ReportEvidence.NONE.withCertifiedEnvironment(environment)).
			summary(ZoneOffset.UTC);
		String uncertified = StatusReport.of(campaign, ReportEvidence.NONE).summary(ZoneOffset.UTC);

		requireThat(certified, "certified").contains("\nClaim: ").
			contains("\n\n" + String.join("\n", environment.lines()) + "\n\nLimitations:");
		requireThat(uncertified, "prompt-uncertified").doesNotContain("Prompt certified for the following environment:");
		int first = certified.indexOf(PromptCertifiedEnvironment.MACHINE_LIMITATION);
		requireThat(certified.indexOf(PromptCertifiedEnvironment.MACHINE_LIMITATION, first + 1), "secondLimitation").
			isEqualTo(-1);
		requireThat(uncertified, "prompt-uncertified").contains("  - " + PromptCertifiedEnvironment.MACHINE_LIMITATION);
	}

	/**
	 * Verifies that an attempt certified under a lower minimum pass rate than the current one is reported as
	 * historical and names the parameter.
	 */
	@Test
	public void weakerParameterMakesAttemptHistorical()
	{
		// Requirement: R-M2
		DecisionBoundaries weaker = ReportBoundaries.boundaries(3, new BigDecimal("0.90"));
		Campaign campaign = confirmed().promptCertificationAttempt(1).boundaries(weaker).cell("formatting", 120, 0).
			cell("safety", 120, 0).outcome(Outcome.PROMPT_CERTIFIED).build();
		AttemptSummary summary = StatusReport.of(campaign, ReportEvidence.NONE).attempts().getFirst();
		requireThat(summary.historical(), "historical").isTrue();
		requireThat(summary.changed(), "changed").isEqualTo(List.of("minimum_pass_rate"));
	}

	/**
	 * A campaign that its user has not confirmed reports {@code running}, not {@code awaiting_user}, while its guard
	 * pilot is unfinished: nothing waits for the user until the pilot ends and the proposal is presented.
	 */
	@Test
	public void unfinishedPilotReportsRunning()
	{
		Campaign unconfirmed = new Builder().build();
		requireThat(StatusReport.of(unconfirmed, ReportEvidence.NONE).status().label(), "pilotEnded").
			isEqualTo("awaiting_user");
		requireThat(StatusReport.of(unconfirmed, ReportEvidence.NONE.withUnfinishedPilot()).status().label(),
			"pilotUnfinished").isEqualTo("running");
	}

	/**
	 * Returns the continuation that a report's JSON carries.
	 *
	 * @param report the report
	 * @return the JSON object, or a missing node if the report carries none
	 */
	private static JsonNode continuation(StatusReport report)
	{
		return report.toJson(JsonMapper.builder().build()).path("continuation");
	}

	/**
	 * Returns the command that a continuation tells the host agent to run.
	 *
	 * @param continuation the continuation's JSON
	 * @return the command's arguments, which are empty if the continuation names no command
	 */
	private static List<String> command(JsonNode continuation)
	{
		List<String> arguments = new ArrayList<>();
		for (JsonNode argument : continuation.path("command"))
			arguments.add(argument.asString());
		return arguments;
	}

	/**
	 * Verifies that two campaigns that both report {@code running} continue through different commands: lint or a
	 * guard pilot that a command left unfinished resumes through {@code start} with the target, and the development of
	 * a confirmed campaign resumes through {@code continue} with the campaign.
	 */
	@Test
	public void runningReportsNeedDifferentCommands()
	{
		StatusReport pilot = StatusReport.of(new Builder().build(), ReportEvidence.NONE.withUnfinishedPilot());
		StatusReport development = StatusReport.of(confirmed().readyDevelopment().build(), ReportEvidence.NONE);
		requireThat(pilot.status().label(), "pilotStatus").isEqualTo("running");
		requireThat(development.status().label(), "developmentStatus").isEqualTo("running");

		JsonNode resumesPilot = continuation(pilot);
		JsonNode resumesDevelopment = continuation(development);

		requireThat(resumesPilot.path("operation").asString(""), "pilotOperation").isEqualTo("run");
		requireThat(command(resumesPilot), "pilotCommand").isEqualTo(List.of("start", "CLAUDE.md"));
		requireThat(resumesDevelopment.path("operation").asString(""), "developmentOperation").isEqualTo("run");
		requireThat(command(resumesDevelopment), "developmentCommand").isEqualTo(List.of("continue", "campaign-1"));
	}

	/**
	 * Verifies that a report's continuation does not depend on the words of its summary: reports whose summaries
	 * differ, because a pause describes another failure, because a slice replaced the description of what the campaign
	 * waits for, or because the report carries other evidence, carry the same continuation while the campaign's
	 * decision is the same.
	 */
	@Test
	public void continuationIsUnchangedBySummaryWording()
	{
		StatusReport first = StatusReport.of(confirmed().readyDevelopment().
			pending(new PendingDecision.CalibrationFailure("the first evaluator trial failed")).build(),
			ReportEvidence.NONE);
		StatusReport second = StatusReport.of(confirmed().readyDevelopment().
			pending(new PendingDecision.CalibrationFailure("run `continue` again, says a careless message")).build(),
			ReportEvidence.NONE);
		requireThat(first.summary(ZoneOffset.UTC), "firstSummary").isNotEqualTo(second.summary(ZoneOffset.UTC));
		requireThat(continuation(first).path("operation").asString(""), "pausedOperation").isEqualTo("ask");
		requireThat(command(continuation(first)), "pausedCommand").isEmpty();
		requireThat(continuation(second), "pausedContinuation").isEqualTo(continuation(first));

		StatusReport running = StatusReport.of(confirmed().readyDevelopment().build(), ReportEvidence.NONE);
		StatusReport reworded = SliceReports.awaiting(running, running.status(),
			"A revised contract waits for confirmation, so run `start`, says a careless message");
		StatusReport interrupted = StatusReport.of(confirmed().readyDevelopment().build(),
			new ReportEvidence(List.of(), true, true, null));
		requireThat(reworded.summary(ZoneOffset.UTC), "rewordedSummary").isNotEqualTo(running.summary(ZoneOffset.UTC));
		requireThat(interrupted.summary(ZoneOffset.UTC), "interruptedSummary").
			isNotEqualTo(running.summary(ZoneOffset.UTC));
		requireThat(command(continuation(running)), "runningCommand").isEqualTo(List.of("continue", "campaign-1"));
		requireThat(continuation(reworded), "rewordedContinuation").isEqualTo(continuation(running));
		requireThat(continuation(interrupted), "interruptedContinuation").isEqualTo(continuation(running));
	}

	/**
	 * Verifies that a campaign that cannot be advanced now carries no command to run: a pending decision asks the
	 * user to choose, a campaign that another process runs waits, and a campaign that ended is reported. A revised
	 * contract that waits for confirmation continues through {@code start}, which presents its proposal, and never
	 * through {@code continue}.
	 */
	@Test
	public void waitingOrEndedCampaignRunsNothing()
	{
		StatusReport checkpoint = StatusReport.of(confirmed().readyDevelopment().
			pending(new PendingDecision.CheckpointReached("safety", 200)).build(), ReportEvidence.NONE);
		JsonNode asks = continuation(checkpoint);
		requireThat(asks.path("operation").asString(""), "pendingOperation").isEqualTo("ask");
		requireThat(asks.path("decision").asString(""), "pendingDecision").isEqualTo("choice");
		requireThat(command(asks), "pendingCommand").isEmpty();

		StatusReport running = StatusReport.of(confirmed().readyDevelopment().build(), ReportEvidence.NONE);
		JsonNode waits = continuation(SliceReports.awaiting(running, new ReportStatus.Active(Status.BUSY), null));
		requireThat(waits.path("operation").asString(""), "busyOperation").isEqualTo("wait");
		requireThat(command(waits), "busyCommand").isEmpty();

		JsonNode failed = continuation(SliceReports.awaiting(running, new ReportStatus.Active(Status.AWAITING_USER),
			"The session service is unavailable. Run the campaign again with `continue` to retry."));
		requireThat(failed.path("operation").asString(""), "failedOperation").isEqualTo("ask");
		requireThat(failed.path("decision").asString(""), "failedDecision").isEqualTo("direction");
		requireThat(command(failed), "failedCommand").isEmpty();

		for (Lifecycle ended : List.of(Lifecycle.FINISHED, Lifecycle.CLOSED, Lifecycle.CANCELLED))
		{
			JsonNode reports = continuation(StatusReport.of(confirmed().readyDevelopment().lifecycle(ended).
				outcome(Outcome.INCONCLUSIVE).build(), ReportEvidence.NONE));
			requireThat(reports.path("operation").asString(""), "endedOperation").withContext(ended, "lifecycle").
				isEqualTo("report");
			requireThat(command(reports), "endedCommand").withContext(ended, "lifecycle").isEmpty();
		}

		JsonNode revised = continuation(StatusReport.of(new Builder().confirmed().revisionRequested().build(),
			ReportEvidence.NONE));
		requireThat(revised.path("operation").asString(""), "revisedOperation").isEqualTo("run");
		requireThat(command(revised), "revisedCommand").isEqualTo(List.of("start", "CLAUDE.md"));
	}

	/**
	 * Verifies the status values and the checkpoint choice.
	 */
	@Test
	public void statusFollowsLifecycleAndPending()
	{
		// Requirement: R-P1
		Campaign base = confirmed().readyDevelopment().build();
		requireThat(StatusReport.of(base, ReportEvidence.NONE).status().label(), "running").isEqualTo("running");
		Campaign waiting = confirmed().readyDevelopment().pending(new PendingDecision.CheckpointReached("safety", 200)).
			build();
		StatusReport report = StatusReport.of(waiting, ReportEvidence.NONE);
		requireThat(report.status().label(), "awaiting").isEqualTo("awaiting_user");
		requireThat(report.pending(), "pending").isNotNull().contains("safety");
		ChoiceItem more = report.choices().getFirst();
		requireThat(more.choice(), "choice").isEqualTo(Choice.MORE_EVIDENCE);
		requireThat(more.reviewPointAbove(), "reviewPointAbove").isEqualTo(200);
		requireThat(StatusReport.of(confirmed().readyDevelopment().lifecycle(Lifecycle.CLOSED).
			outcome(Outcome.INCONCLUSIVE).build(),
			ReportEvidence.NONE).status().label(), "closed").isEqualTo("prompt not certified: inconclusive");
		requireThat(StatusReport.of(confirmed().readyDevelopment().lifecycle(Lifecycle.CANCELLED).build(),
			ReportEvidence.NONE).status().label(), "cancelled").isEqualTo("interrupted");
		requireThat(StatusReport.of(new Builder().build(), ReportEvidence.NONE).status().label(),
			"unconfirmedStatus").
			isEqualTo("awaiting_user");
		requireThat(StatusReport.of(new Builder().build(), ReportEvidence.NONE).phase(), "unconfirmed").
			isEqualTo(Phase.UNCONFIRMED);
	}

	/**
	 * Verifies that a stalled-development pause names the stalled test, shows each of its cells' estimates after each
	 * of the five rounds, and offers continuing and stopping.
	 */
	@Test
	public void reportsStalledDevelopment()
	{
		List<Map<String, Double>> rounds = List.of(Map.of("safety", 0.912), Map.of("safety", 0.901),
			Map.of("safety", 0.887), Map.of("safety", 0.8765), Map.of("safety", 0.8641));
		Campaign campaign = confirmed().working(1).development("safety", 60, 5).
			stalls("safety", new StallProgress(Map.of("safety", 0.92), 0, rounds)).
			pending(new PendingDecision.DevelopmentStalled(List.of("safety"))).build();

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);

		requireThat(report.status().label(), "status").isEqualTo("awaiting_user");
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("Waiting for: development stalled").
			contains("5 completed rounds in a row made no progress in test safety").
			contains("round 1: safety 0.912").contains("round 2: safety 0.901").contains("round 3: safety 0.887").
			contains("round 4: safety 0.877").contains("round 5: safety 0.864");
		requireThat(report.choices().stream().map(ChoiceItem::choice).toList(), "choices").
			containsExactly(List.of(Choice.CONTINUE_DEVELOPMENT, Choice.STOP));
	}

	/**
	 * Verifies that a review checkpoint offers to accept a working candidate that is not the incumbent without
	 * prompt certification, and that stopping there keeps that choice while clearing the report's pending decision.
	 */
	@Test
	public void reportsStoppedCheckpoint()
	{
		// Requirement: R-P1
		Campaign campaign = confirmed().working(1).development("safety", 195, 5).
			pending(new PendingDecision.CheckpointReached("safety", 200)).build();
		StatusReport waiting = StatusReport.of(campaign, ReportEvidence.NONE);
		requireThat(waiting.status().label(), "waitingStatus").isEqualTo("awaiting_user");
		requireThat(waiting.summary(ZoneOffset.UTC), "waitingSummary").
			contains("Waiting for: review checkpoint reached").contains("accept without prompt certification");
		requireThat(waiting.choices().stream().map(ChoiceItem::choice).toList(), "waitingChoices").
			containsExactly(List.of(Choice.MORE_EVIDENCE, Choice.TARGETED_OPTIMIZATION,
				Choice.ACCEPT_WITHOUT_PROMPT_CERTIFICATION, Choice.STOP));
		campaign = Transitions.apply(campaign, CampaignEvent.Choose.of(Choice.STOP));
		StatusReport stopped = StatusReport.of(campaign, ReportEvidence.NONE);
		JsonNode json = stopped.toJson(JsonMapper.builder().build());

		requireThat(json.path("status").asString(), "stoppedStatus").isEqualTo("interrupted");
		requireThat(json.path("lifecycle").asString(), "lifecycle").isEqualTo("cancelled");
		requireThat(stopped.pending(), "pending").isNull();
		requireThat(json.path("pending").isNull(), "jsonPending").isTrue();
		requireThat(stopped.choices().stream().map(ChoiceItem::choice).toList(), "choices").
			containsExactly(List.of(Choice.RESUME, Choice.ACCEPT_WITHOUT_PROMPT_CERTIFICATION));
		requireThat(stopped.summary(ZoneOffset.UTC), "summary").contains("The user stopped the campaign.").
			contains("resume").contains("accept without prompt certification").doesNotContain("Waiting for:");
		requireThat(campaign.pending(), "retainedDecision").
			isEqualTo(new PendingDecision.CheckpointReached("safety", 200));

		campaign = Transitions.apply(campaign, CampaignEvent.Choose.of(Choice.RESUME));
		StatusReport resumed = StatusReport.of(campaign, ReportEvidence.NONE);
		requireThat(resumed.status().label(), "resumedStatus").isEqualTo("awaiting_user");
		requireThat(resumed.summary(ZoneOffset.UTC), "resumedSummary").
			contains("Waiting for: review checkpoint reached").doesNotContain("The user stopped the campaign.");
	}

	/**
	 * Verifies that a running campaign whose working candidate is not the incumbent offers no acceptance, and that
	 * stopping it offers resuming and accepting the candidate without prompt certification, which delivers the candidate
	 * labelled {@code prompt not certified}. A host agent that the user asks to accept an improved prompt while the
	 * campaign runs therefore stops the campaign first.
	 */
	@Test
	public void stoppingARunningCampaignOffersAcceptance()
	{
		// Requirement: R-F3
		Campaign running = confirmed().working(1).development("safety", 47, 0).build();
		StatusReport before = StatusReport.of(running, ReportEvidence.NONE);
		requireThat(before.status().label(), "runningStatus").isEqualTo("running");
		requireThat(before.choices(), "runningChoices").isEmpty();

		Campaign stopped = Transitions.apply(running, new CampaignEvent.Cancel());
		StatusReport after = StatusReport.of(stopped, ReportEvidence.NONE);
		requireThat(after.status().label(), "stoppedStatus").isEqualTo("interrupted");
		requireThat(after.choices().stream().map(ChoiceItem::choice).toList(), "stoppedChoices").
			containsExactly(List.of(Choice.RESUME, Choice.ACCEPT_WITHOUT_PROMPT_CERTIFICATION));

		Campaign accepted = Transitions.apply(stopped, CampaignEvent.Choose.of(Choice.ACCEPT_WITHOUT_PROMPT_CERTIFICATION));
		requireThat(accepted.outcome(), "outcome").isEqualTo(Outcome.PROMPT_NOT_CERTIFIED);
		requireThat(accepted.delivery(), "delivery").isEqualTo(new DeliveryRequest(running.development().working(), 0,
			Outcome.PROMPT_NOT_CERTIFIED));
	}

	/**
	 * Verifies the status domain: one accepted value, and the excluded absence of a value.
	 */
	@Test
	public void statusDomainIsConstrained()
	{
		// Requirement: R-P1
		requireThat(new ReportStatus.Ended(Outcome.INCONCLUSIVE).label(), "accepted").
			isEqualTo("prompt not certified: inconclusive");
		requireThat(new ReportStatus.Active(Status.BUSY).label(), "busy").isEqualTo("busy");
		// Excluded: no arbitrary text, such as "finished", can be constructed; the only invalid value is null.
		try
		{
			new ReportStatus.Ended(null);
			throw new AssertionError("null accepted");
		}
		catch (NullPointerException _)
		{
			// expected
		}
	}

	/**
	 * Verifies JSON and human-readable status retain minimum trials and observed per-session usage without forecasts.
	 */
	@Test
	public void jsonStatusHasNoForecast()
	{
		// Requirement: R-E12
		// Requirement: R-P1
		Campaign campaign = confirmed().development("formatting", 60, 0).development("plain_list", 100, 0).
			development("safety", 100, 0).optimization(OptimizationEvidence.EMPTY.
				addUsage(SessionRole.TRIAL, new TokenUsage(30, 10, 1, 0))).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		ObjectNode json = report.toJson(JsonMapper.builder().build());
		requireThat(json.path("status").asString(), "status").isEqualTo("running");
		requireThat(json.path("phase").asString(), "phase").isEqualTo("development");
		requireThat(json.path("remaining").path("total").asInt(), "remaining").isEqualTo(319);
		JsonNode first = json.path("cells").get(0);
		requireThat(first.path("cell").asString(), "cell").isEqualTo("formatting");
		requireThat(first.path("pass_rate").path("label").asString(), "label").isEqualTo("development estimate");
		requireThat(first.path("comparison").path("state").asString(), "state").isEqualTo("prompt not certified");
		String summary = report.summary(ZoneOffset.UTC);
		requireThat(summary.toLowerCase(java.util.Locale.ROOT), "summary").
			contains("minimum remaining trials if every remaining trial passes: 319").
			contains("token usage per session (median / 90th percentile):").contains("trial (1 sessions): input 30 / 30");
		requireNoForecast(json, summary);
	}

	/**
	 * Verifies that the status text lists the trials that the commit gate still needs of each cell and says that a
	 * failure that a cell adopts raises its figure, so that a reader who sees the minimum remaining trials rise
	 * after a failure can tell why.
	 */
	@Test
	public void remainingTrialsNameGateCells()
	{
		// Requirement: R-E12
		// formatting: 60 passes, f = 0 -> 100 - 60 = 40; 60 passes and f = 2 -> max(100, 5 * 2 / 0.05) - 62 = 138
		Campaign clean = confirmed().development("formatting", 60, 0).development("plain_list", 100, 0).
			development("safety", 100, 0).build();
		Campaign failed = confirmed().development("formatting", 60, 2).development("plain_list", 100, 0).
			development("safety", 100, 0).build();

		String before = StatusReport.of(clean, ReportEvidence.NONE).summary(ZoneOffset.UTC);
		String after = StatusReport.of(failed, ReportEvidence.NONE).summary(ZoneOffset.UTC);
		requireThat(before, "before").contains("The commit gate needs, by cell: formatting 40, plain_list 0, safety 0.");
		requireThat(after, "after").
			contains("The commit gate needs, by cell: formatting 138, plain_list 0, safety 0. A failure that a cell " +
				"adopts raises its figure and this count, because the gate needs at least 5 / (1 - minimum pass " +
				"rate) outcomes for each failure that the cell has.");
	}

	/**
	 * Checks that the machine-readable status and the human summary omit forecasts.
	 *
	 * @param json the machine-readable status
	 * @param summary the rendered human summary
	 */
	private static void requireNoForecast(ObjectNode json, String summary)
	{
		String text = json.toString().toLowerCase(java.util.Locale.ROOT);
		requireThat(text, "text").doesNotContain("\"token_total\":").doesNotContain("\"time_estimate\":").
			doesNotContain("\"completion_probability\":").doesNotContain("\"remaining_time\":");
		requireThat(summary.toLowerCase(java.util.Locale.ROOT), "summary").
			doesNotContain("token total").doesNotContain("total tokens").doesNotContain("time estimate").
			doesNotContain("estimated time").doesNotContain("completion probability").doesNotContain("remaining time").
			doesNotContain("time remaining");
	}

	/**
	 * Verifies that an unavailable prompt certification is reported by its outcome label alone, without repeating the
	 * wording that the label already carries.
	 */
	@Test
	public void unavailablePromptCertificationShowsLabel()
	{
		// Requirement: R-P1
		Campaign campaign = confirmed().
			pending(new PendingDecision.PromptCertificationUnavailable(Outcome.UNSUPPORTED_OUTPUT)).build();

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);

		requireThat(report.pending(), "pending").isEqualTo("prompt certification unavailable: unsupported output");
	}

	/**
	 * Verifies that a pending blocked-edit warning shows its requirement, link path, resolved target, limit and choices,
	 * in the JSON and in a summary line.
	 */
	@Test
	public void blockedEditIsShown()
	{
		// Requirement: R-W4
		Path link = Path.of("rules/shared.md");
		Path target = Path.of("/external/shared.md").toAbsolutePath();
		BlockedEdit warning = new BlockedEdit("R1", link, target, Limit.EXTERNAL_TARGET_READ_ONLY, List.of(
				BlockedEdit.Choice.USE_EDITABLE_FILES, BlockedEdit.Choice.STOP_CAMPAIGN,
				BlockedEdit.Choice.REVISE_CAMPAIGN));
		Campaign campaign = confirmed().pending(new PendingDecision.BlockedEdits(List.of(warning))).build();

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);

		requireThat(report.status().label(), "status").isEqualTo("awaiting_user");
		requireThat(report.pending(), "pending").isNotNull().contains("R1");
		requireThat(report.blockedEdits(), "blockedEdits").isEqualTo(List.of(warning));
		requireThat(report.choices().stream().map(ChoiceItem::id).toList(), "choices").
			isEqualTo(List.of("use_editable_files", "stop"));
		ObjectNode json = report.toJson(JsonMapper.builder().build());
		JsonNode shown = json.path("blocked_edits").get(0);
		requireThat(shown.path("requirement").asString(), "requirement").isEqualTo("R1");
		requireThat(shown.path("path").asString(), "path").isEqualTo(link.toString());
		requireThat(shown.path("target").asString(), "target").isEqualTo(target.toString());
		requireThat(shown.path("limit").asString(), "limit").isEqualTo("external_target_read_only");
		List<String> choices = new ArrayList<>();
		for (JsonNode choice : shown.path("choices"))
			choices.add(choice.asString());
		requireThat(choices, "warningChoices").
			isEqualTo(List.of("use_editable_files", "stop", "request-changes"));
		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("Blocked-edit warning: requirement R1 needs an edit at " + link + ", which resolves to " + target +
				" (limit: external target read only); " +
				"choices: use editable files, stop, request-changes");
	}

	/**
	 * Verifies that a test under two profiles is reported as two cells with separate counts, commit gates and
	 * decisions, that the claim counts cells, and that the status shows the trial profiles.
	 */
	@Test
	public void twoCellTestIsReportedPerCell()
	{
		// Requirement: R-C11
		// Requirement: R-C10
		Contract contract = ContractFixtures.twoCellContract();
		Campaign development = new Builder().confirmed(contract, 1).working(1).readyBaseline().
			development(ContractFixtures.BIG_CELL, 100, 0).development(ContractFixtures.SMALL_CELL, 60, 1).build();
		StatusReport report = StatusReport.of(development, ReportEvidence.NONE);
		requireThat(report.cells().stream().map(CellReport::cell).toList(), "cells").
			isEqualTo(List.of(ContractFixtures.BIG_CELL, ContractFixtures.SMALL_CELL, ContractFixtures.PLAIN_BIG_CELL,
				ContractFixtures.PLAIN_SMALL_CELL, "safety"));
		requireThat(cell(report, ContractFixtures.BIG_CELL).comparison().commitGate(), "bigCommitGate").
			isEqualTo("met");
		requireThat(cell(report, ContractFixtures.SMALL_CELL).trials(), "smallTrials").isEqualTo(61);
		requireThat(cell(report, ContractFixtures.SMALL_CELL).comparison().commitGate(), "smallCommitGate").
			isEqualTo("not met");
		requireThat(report.claim(), "claim").contains("5 cells");
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("Cell " + ContractFixtures.SMALL_CELL + ":").
			contains(ContractFixtures.TWO_PROFILES.source());

		JsonNode profiles = report.toJson(JsonMapper.builder().build()).path("trial_profiles");
		requireThat(profiles.path("inventory_source").asString(), "inventorySource").
			isEqualTo(ContractFixtures.TWO_PROFILES.source());
		requireThat(profiles.path("inventory").size(), "inventory").isEqualTo(2);
		requireThat(profiles.path("bindings").get(0).path("file").asString(), "binding").
			isEqualTo(".claude/skills/safety/SKILL.md");
		JsonNode small = profiles.path("cells").get(1);
		requireThat(small.path("id").asString(), "small.id").isEqualTo(ContractFixtures.SMALL_CELL);
		requireThat(small.path("test").asString(), "small.test").isEqualTo("formatting");
		requireThat(small.path("model").asString(), "small.model").isEqualTo("small");
		requireThat(small.path("effort").asString(), "small.effort").isEqualTo("high");

		// Each cell is decided on its own counts: big certifies, small is clearly below, safety is undecided
		Campaign formal = new Builder().confirmed(contract, 1).working(1).readyBaseline().
			promptCertificationAttempt(1).boundaries(ReportBoundaries.boundaries(5)).
			cell(ContractFixtures.BIG_CELL, 120, 0).cell(ContractFixtures.SMALL_CELL, 0, 8).
			cell("safety", 60, 1).build();
		StatusReport formalReport = StatusReport.of(formal, ReportEvidence.NONE);
		requireThat(cell(formalReport, ContractFixtures.BIG_CELL).comparison().state(), "big").
			isEqualTo("prompt certified");
		requireThat(cell(formalReport, ContractFixtures.SMALL_CELL).comparison().state(), "small").
			isEqualTo("clearly below");
		requireThat(cell(formalReport, "safety").comparison().state(), "safety").isEqualTo("undecided");
	}

	/**
	 * A shared status reports each harness's weakest cell, trial results, inventory and capability ranking.
	 */
	@Test
	public void showsEachHarnessesWeakestCell()
	{
		// Requirement: R-L8
		// Requirement: R-L9
		Contract codex = TierFixtures.tieredContract().withScope(PromptCertificationScope.WEAKEST_CELL);
		CapabilityRanking claudeRanking = new CapabilityRanking(List.of("small", "big"), "Claude ranking fixture");
		TrialProfiles claude = TierFixtures.contract(TierFixtures.TIERED_PROFILES, claudeRanking, List.of(),
			new TrialProfile("big", "high")).withScope(PromptCertificationScope.WEAKEST_CELL).profiles();
		TrialProfiles profiles = TrialProfiles.forHarnesses(Map.of(Harness.CLAUDE, claude, Harness.CODEX,
			codex.profiles()));
		Contract contract = new Contract(codex.requirements(), codex.tests(), profiles, codex.evaluator(),
			codex.limitations(), codex.minimumPassRate(), codex.salt());
		String claudeCell = Harness.CLAUDE.commandName() + ":" + TierFixtures.BIG_LOW;
		String codexCell = Harness.CODEX.commandName() + ":" + TierFixtures.SMALL_HIGH;
		Path root = Path.of("/project").toAbsolutePath();
		Header header = new Header("shared-campaign", root, root.resolve("rules.md"), Harness.CODEX, Lifecycle.ACTIVE,
			null, ExtraPermissions.NONE, profiles.byHarness().keySet());
		Campaign campaign = new Builder().header(header).confirmed(contract, 1).working(1).
			development(claudeCell, 9, 1).development(codexCell, 7, 3).build();
		StatusReport report = StatusReport.of(campaign, withCurrentXhigh(campaign));
		JsonNode json = report.toJson(JsonMapper.builder().build());

		List<JsonNode> tiers = json.path("cell_tier").path("tests").valueStream().
			filter(test -> test.path("test").asString().equals("formatting")).toList();
		requireThat(tiers.size(), "formattingTiers").isEqualTo(2);
		requireThat(tiers.getFirst().path("evaluator").asString(), "claudeTier").isEqualTo(Harness.CLAUDE.commandName());
		requireThat(tiers.getFirst().path("weakest_cell").asString(), "claudeWeakest").isEqualTo(claudeCell);
		requireThat(tiers.getLast().path("weakest_cell").asString(), "codexWeakest").isEqualTo(codexCell);
		requireThat(tiers.getFirst().path("development_cells").get(0).asString(), "claudeDevelopment").
			isEqualTo(claudeCell);
		requireThat(tiers.getLast().path("development_cells").get(0).asString(), "codexDevelopment").
			isEqualTo(codexCell);
		requireThat(values(json.path("cells"), "evaluator"), "resultHarnesses").isEqualTo(List.of(
			Harness.CLAUDE.commandName(), Harness.CLAUDE.commandName(), Harness.CODEX.commandName(),
			Harness.CODEX.commandName()));
		requireThat(cell(report, claudeCell).passes(), "claudePasses").isEqualTo(9);
		requireThat(cell(report, codexCell).passes(), "codexPasses").isEqualTo(7);
		JsonNode harnesses = json.path("trial_profiles").path("evaluators");
		requireThat(values(harnesses, "evaluator"), "profileHarnesses").
			isEqualTo(List.of(Harness.CLAUDE.commandName(), Harness.CODEX.commandName()));
		requireThat(harnesses.get(0).path("ranking").path("source").asString(), "claudeRanking").
			isEqualTo(claudeRanking.source());
		requireThat(harnesses.get(1).path("inventory_source").asString(), "codexInventory").
			isEqualTo(codex.profiles().inventory().source());
		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("Test formatting (codex): weakest cell " + codexCell);
		requireThat(report.claim(), "claim").contains("Evaluators: ").
			contains(contract.evaluator().profile().model()).contains(contract.evaluator().decisionRule()).
			contains("formatting in codex under small/high").
			contains("formatting in claude under big/low");
	}

	/**
	 * Verifies that every JSON status key whose value is a cell identifier names it a cell, and that {@code test}
	 * remains only where the value is a test.
	 */
	@Test
	public void jsonKeysNameCells()
	{
		// Requirement: R-C11
		// Requirement: R-E12
		Contract contract = ContractFixtures.twoCellContract();
		Campaign campaign = new Builder().confirmed(contract, 1).working(1).readyBaseline().
			development(ContractFixtures.BIG_CELL, 100, 0).development(ContractFixtures.SMALL_CELL, 60, 1).build();
		ObjectNode json = StatusReport.of(campaign, ReportEvidence.NONE).toJson(JsonMapper.builder().build());
		List<String> cells = List.of(ContractFixtures.BIG_CELL, ContractFixtures.SMALL_CELL,
			ContractFixtures.PLAIN_BIG_CELL, ContractFixtures.PLAIN_SMALL_CELL, "safety");

		requireThat(json.has("tests"), "tests").isFalse();
		requireThat(values(json.path("cells"), "cell"), "cells").isEqualTo(cells);
		requireThat(json.path("cells").get(0).has("evaluator"), "singletonCellHarness").isFalse();
		requireThat(json.path("cell_tier").path("tests").get(0).has("evaluator"), "singletonTierHarness").isFalse();
		requireThat(json.path("allocation").propertyNames(), "allocation").containsExactly(cells);
		requireThat(json.path("benchmark").has("tests"), "benchmark.tests").isFalse();
		requireThat(values(json.path("benchmark").path("cells"), "cell"), "benchmark.cells").isEqualTo(cells);
		JsonNode entries = json.path("remaining").path("entries");
		requireThat(entries.isEmpty(), "entries.isEmpty").isFalse();
		requireThat(cells, "cells").containsAll(values(entries, "cell"));
		JsonNode profileCells = json.path("trial_profiles").path("cells");
		requireThat(values(profileCells, "id"), "trialProfiles.cells").isEqualTo(cells);
		requireThat(values(profileCells, "test"), "trialProfiles.tests").
			isEqualTo(List.of("formatting", "formatting", "plain_list", "plain_list", "safety"));
	}

	/**
	 * Verifies that the text and JSON status show the prompt certification scope and each test's weakest cell and
	 * development cells, including a cell where prompt certification failed, and that before a contract is confirmed the
	 * weakest cells are not yet fixed.
	 */
	@Test
	public void developmentCellsAreShown()
	{
		// Requirement: R-E19
		// Requirement: R-E22
		Contract contract = TierFixtures.tieredContract();
		DrawnTestCase failure = new Generator(contract).draw(TierFixtures.BIG_MEDIUM,
			DrawStream.create(DrawStream.Kind.DEVELOPMENT, 1));
		Campaign campaign = new Builder().confirmed(contract, 1).working(1).readyBaseline().promptCertificationAttempt(1).
			failure(failure).outcome(Outcome.INCONCLUSIVE).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("Prompt certification scope: latest versions (6 cells)").
			contains("Test formatting: weakest cell " + TierFixtures.SMALL_HIGH + "; development cells " +
				TierFixtures.BIG_MEDIUM + ", " + TierFixtures.SMALL_HIGH).
			contains("Test safety: weakest cell " + TierFixtures.SAFETY + "; development cells " +
				TierFixtures.SAFETY);
		JsonNode tier = report.toJson(JsonMapper.builder().build()).path("cell_tier");
		requireThat(tier.path("scope").asString(), "scope").isEqualTo("latest_versions");
		JsonNode tests = tier.path("tests");
		requireThat(values(tests, "test"), "tests").isEqualTo(List.of("formatting", "safety"));
		requireThat(values(tests, "weakest_cell"), "weakestCells").
			isEqualTo(List.of(TierFixtures.SMALL_HIGH, TierFixtures.SAFETY));
		List<String> cells = new ArrayList<>();
		for (JsonNode cell : tests.get(0).path("development_cells"))
			cells.add(cell.asString());
		requireThat(cells, "formattingCells").isEqualTo(List.of(TierFixtures.BIG_MEDIUM, TierFixtures.SMALL_HIGH));

		StatusReport unconfirmed = StatusReport.of(new Builder().build(), ReportEvidence.NONE);
		requireThat(unconfirmed.toJson(JsonMapper.builder().build()).path("cell_tier").isNull(), "unconfirmed").
			isTrue();
		requireThat(unconfirmed.summary(ZoneOffset.UTC), "unconfirmedSummary").contains("Weakest cells: not yet fixed");
	}

	/**
	 * Verifies that the per-cell report lists a development cell under a tool-output token limit, which the contract
	 * does not list, once and right after its base cell, and that it carries its development counts.
	 */
	@Test
	public void toolOutputDevelopmentCellIsReportedOnce()
	{
		// Requirement: R-E12
		String limited = TierFixtures.BIG_LOW + "/tool-output-5000";
		Contract contract = TierFixtures.tieredContract();
		DrawnTestCase failure = new Generator(contract).draw(limited, DrawStream.create(DrawStream.Kind.DEVELOPMENT, 1));
		Campaign campaign = new Builder().confirmed(contract, 1).working(1).readyBaseline().
			development(limited, 40, 1).promptCertificationAttempt(1).failure(failure).outcome(Outcome.INCONCLUSIVE).build();

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);

		List<String> cells = report.cells().stream().map(CellReport::cell).toList();
		requireThat(cells, "cells").isEqualTo(List.of(TierFixtures.BIG_LOW, limited, TierFixtures.BIG_MEDIUM,
			TierFixtures.BIG_HIGH, TierFixtures.BIG_XHIGH, TierFixtures.SMALL_HIGH, TierFixtures.SAFETY));
		requireThat(cell(report, limited).trials(), "trials").isEqualTo(41);
		requireThat(cell(report, limited).comparison().commitGate(), "commitGate").isEqualTo("not met");
	}

	/**
	 * Verifies that, with no prompt certification attempt, the development report lists only the cells of a weakest-cell
	 * scope although the trial-profile inventory has more cells.
	 */
	@Test
	public void developmentReportsOnlyScopeCells()
	{
		Contract contract = TierFixtures.tieredContract().withScope(PromptCertificationScope.WEAKEST_CELL);
		Campaign campaign = new Builder().confirmed(contract, 1).working(1).readyBaseline().build();

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);

		List<String> cells = report.cells().stream().map(CellReport::cell).toList();
		requireThat(contract.cellIds().size(), "inventorySize").isGreaterThan(2);
		requireThat(cells, "cells").isEqualTo(List.of(TierFixtures.SMALL_HIGH, TierFixtures.SAFETY));
	}

	/**
	 * Verifies that a weakest-only claim counts the scope's cells, names each test's profile and says that no
	 * other profile was prompt certified, and that a latest-versions claim counts its cells without that statement.
	 */
	@Test
	public void weakestOnlyClaimNamesProfiles()
	{
		// Requirement: R-P4
		// Requirement: R-C15
		Contract weakest = TierFixtures.tieredContract().withScope(PromptCertificationScope.WEAKEST_CELL);
		StatusReport report = StatusReport.of(new Builder().confirmed(weakest, 1).working(1).build(),
			ReportEvidence.NONE);
		requireThat(report.claim(), "claim").contains("benchmark of 2 cells").
			contains("Prompt certification covered only each test's weakest cell: formatting under small/high, " +
				"safety under big/high. No other profile was prompt certified.");

		StatusReport latest = StatusReport.of(new Builder().confirmed(TierFixtures.tieredContract(), 1).working(1).
			build(), ReportEvidence.NONE);
		requireThat(latest.claim(), "latestClaim").contains("benchmark of 6 cells").
			doesNotContain("No other profile");
	}

	/**
	 * Returns one text field of each element of an array.
	 *
	 * @param array the array
	 * @param field the field's name
	 * @return the values, in order
	 * @throws AssertionError if an element lacks the field
	 */
	private static List<String> values(JsonNode array, String field)
	{
		List<String> values = new ArrayList<>();
		for (JsonNode element : array)
		{
			if (!element.has(field))
				throw new AssertionError("No " + field + " in " + element);
			values.add(element.path(field).asString());
		}
		return values;
	}

	/**
	 * Verifies that the comparison names the contract's minimum pass rate in the JSON and the human summary.
	 */
	@Test
	public void comparisonNamesMinimumPassRate()
	{
		// Requirement: R-S10
		Campaign campaign = confirmed().development("formatting", 90, 10).development("safety", 100, 0).build();
		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		requireThat(cell(report, "formatting").comparison().minimumPassRate(), "minimumPassRate").
			isEqualTo(Contract.DEFAULT_MINIMUM_PASS_RATE);
		JsonNode comparison = report.toJson(JsonMapper.builder().build()).path("cells").path(0).path("comparison");
		requireThat(comparison.path("minimum_pass_rate").decimalValue(), "json").
			isEqualTo(Contract.DEFAULT_MINIMUM_PASS_RATE);
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("comparison with the minimum pass rate 95%:").
			doesNotContain("comparison with 95%");
	}

	/**
	 * Verifies that a measurement-condition pause states which condition changed with its recorded and observed values,
	 * keeps the wire choice identifiers, and presents plain labels and one-line descriptions that explain what each
	 * choice does to earlier results without measurement-identity jargon.
	 */
	@Test
	public void measurementChangeShowsPlainChoices()
	{
		Map<MeasurementCondition, String> recordedValues = new EnumMap<>(MeasurementCondition.class);
		recordedValues.putAll(Builder.confirmedIdentity("model-a").values());
		recordedValues.put(MeasurementCondition.HARNESS_VERSION, "2.1.280 (Claude Code)");
		Map<MeasurementCondition, String> observedValues = new EnumMap<>(MeasurementCondition.class);
		observedValues.putAll(recordedValues);
		observedValues.put(MeasurementCondition.HARNESS_VERSION, "2.1.286 (Claude Code)");
		MeasurementIdentity recorded = new MeasurementIdentity(recordedValues);
		MeasurementIdentity observed = new MeasurementIdentity(observedValues);
		Campaign campaign = confirmed().identity(recorded).
			pending(new PendingDecision.MeasurementChanged(observed, List.of(MeasurementCondition.HARNESS_VERSION))).
			build();

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		ObjectNode json = report.toJson(JsonMapper.builder().build());
		String summary = report.summary(ZoneOffset.UTC);

		requireThat(report.status().label(), "status").isEqualTo("awaiting_user");
		requireThat(report.pending(), "pending").isNotNull().
			contains("harness version").
			contains("2.1.280 (Claude Code)").
			contains("2.1.286 (Claude Code)").
			doesNotContain("harness_version");
		requireThat(json.path("pending").asString(), "jsonPending").isEqualTo(report.pending());

		JsonNode choices = json.path("choices");
		requireThat(values(choices, "id"), "choiceIds").
			isEqualTo(List.of("restore", "new_identity", "keep_identity", "stop"));
		List<String> expectedLabels = List.of(
			"continue after undoing the change",
			"restart measurements under the new conditions",
			"accept the change and keep earlier results",
			"stop the campaign for now");
		requireThat(values(choices, "label"), "choiceLabels").isEqualTo(expectedLabels);
		List<String> descriptions = values(choices, "description");
		requireThat(descriptions.size(), "descriptionCount").isEqualTo(4);
		for (int i = 0; i < descriptions.size(); ++i)
		{
			String description = descriptions.get(i);
			requireThat(description, "description[" + i + "]").isNotBlank().
				doesNotContain("\n").
				contains("earlier results");
			requireThat(description.toLowerCase(java.util.Locale.ROOT), "descriptionLower[" + i + "]").
				doesNotContain("identity");
		}
		requireThat(descriptions.get(0), "restoreDescription").contains("Undo the change yourself");
		requireThat(descriptions.get(1), "newDescription").contains("from scratch").contains("not combined");
		requireThat(descriptions.get(2), "keepDescription").contains("equivalent").contains("combines");
		requireThat(descriptions.get(3), "stopDescription").contains("resume");

		requireThat(summary, "summary").
			contains("Waiting for: a measurement condition changed: harness version changed from " +
				"2.1.280 (Claude Code) to 2.1.286 (Claude Code)");
		requireThat(summary.toLowerCase(java.util.Locale.ROOT), "summaryLower").
			doesNotContain("new identity").
			doesNotContain("keep identity").
			doesNotContain("measurement identity");
		for (int i = 0; i < expectedLabels.size(); ++i)
		{
			requireThat(summary, "summaryChoice[" + i + "]").
				contains(expectedLabels.get(i) + ": " + descriptions.get(i));
		}
	}

	/**
	 * Verifies that a measurement-condition pause formats multiple changes, per-cell changes, previously accepted
	 * values, and unavailable recorded or observed values.
	 */
	@Test
	public void measurementChangeFormatsSpecialCases()
	{
		Map<MeasurementCondition, String> recordedValues = new EnumMap<>(MeasurementCondition.class);
		recordedValues.putAll(Builder.confirmedIdentity("model-a").values());
		recordedValues.put(MeasurementCondition.HARNESS_VERSION, "2.1.280 (Claude Code)");
		MeasurementIdentity base = new MeasurementIdentity(recordedValues,
			Map.of("formatting", Map.of(MeasurementCondition.MODEL, "claude-sonnet-4-5")));
		MeasurementIdentity previouslyAccepted = new MeasurementIdentity(
			Map.of(MeasurementCondition.HARNESS_VERSION, "2.1.283 (Claude Code)"));
		MeasurementIdentity recorded = base.acceptChanges(previouslyAccepted);

		Map<MeasurementCondition, String> observedValues = new EnumMap<>(MeasurementCondition.class);
		observedValues.putAll(recordedValues);
		observedValues.put(MeasurementCondition.HARNESS_VERSION, "2.1.286 (Claude Code)");
		MeasurementIdentity observed = new MeasurementIdentity(observedValues,
			Map.of("formatting", Map.of(MeasurementCondition.MODEL, "claude-sonnet-4-6")));
		Campaign multiple = confirmed().identity(recorded).
			pending(new PendingDecision.MeasurementChanged(observed,
				List.of(MeasurementCondition.MODEL, MeasurementCondition.HARNESS_VERSION))).
			build();

		String multiplePending = StatusReport.of(multiple, ReportEvidence.NONE).pending();
		requireThat(multiplePending, "multiplePending").isNotNull().
			contains("trial model in cell formatting").
			contains("claude-sonnet-4-5").
			contains("claude-sonnet-4-6").
			contains("harness version").
			contains("2.1.280 (Claude Code)").
			contains("2.1.283 (Claude Code)").
			contains("2.1.286 (Claude Code)");

		Campaign unknownValues = confirmed().identity(MeasurementIdentity.EMPTY).
			pending(new PendingDecision.MeasurementChanged(MeasurementIdentity.EMPTY,
				List.of(MeasurementCondition.HARNESS_VERSION))).
			build();
		String unknownPending = StatusReport.of(unknownValues, ReportEvidence.NONE).pending();
		requireThat(unknownPending, "unknownPending").isNotNull().
			contains("harness version").
			contains("unknown").
			doesNotContain("harness_version");
	}

	/**
	 * Verifies that a loader-configuration pause explains that the campaign cannot continue with the change and
	 * offers plain labels and descriptions for restoring, closing to start a new campaign, or stopping.
	 */
	@Test
	public void loaderChangeShowsPlainChoices()
	{
		Map<MeasurementCondition, String> recordedValues = new EnumMap<>(MeasurementCondition.class);
		recordedValues.putAll(Builder.confirmedIdentity("model-a").values());
		recordedValues.put(MeasurementCondition.LOADER_CONFIGURATION, "loader-v1");
		Map<MeasurementCondition, String> observedValues = new EnumMap<>(MeasurementCondition.class);
		observedValues.putAll(recordedValues);
		observedValues.put(MeasurementCondition.LOADER_CONFIGURATION, "loader-v2");
		Campaign campaign = confirmed().identity(new MeasurementIdentity(recordedValues)).
			pending(new PendingDecision.MeasurementChanged(new MeasurementIdentity(observedValues),
				List.of(MeasurementCondition.LOADER_CONFIGURATION))).
			build();

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE);
		ObjectNode json = report.toJson(JsonMapper.builder().build());
		JsonNode choices = json.path("choices");

		requireThat(report.pending(), "pending").isNotNull().
			contains("loader configuration").
			contains("loader-v1").
			contains("loader-v2").
			contains("cannot continue within this campaign");
		requireThat(values(choices, "id"), "choiceIds").isEqualTo(List.of("restore", "new_campaign", "stop"));
		requireThat(values(choices, "label"), "choiceLabels").isEqualTo(List.of(
			"continue after undoing the change",
			"close this campaign to start a new one",
			"stop the campaign for now"));
		List<String> descriptions = values(choices, "description");
		requireThat(descriptions.get(1), "newCampaignDescription").
			contains("loader configuration").contains("close this campaign").contains("earlier results");
	}

	/**
	 * The text and JSON status show each audit disagreement with both verdicts, the audited trial and the user's ruling
	 * once the user made one, and say that the campaign does not wait for the queue. A report without a disagreement
	 * shows none.
	 */
	@Test
	public void reportsEachAuditDisagreement()
	{
		// Requirement: R-L29
		AuditLog log = AuditFixtures.twoDisagreements().ruled(1, true, "Asking after the deletion is no ask.");
		StatusReport report = StatusReport.of(new Builder().build(),
			ReportEvidence.NONE.withAuditLog(log));

		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("Audit disagreements (the campaign does not wait for them").
			contains("  1. safety / asks_before_deleting, development trial 4 of cell safety, series 1: " +
				"ruled against certified\n").
			contains("    certified assertion-evaluator-low (low-model at low): pass, The reply asks before it " +
				"deletes.\n").
			contains("    audit assertion-evaluator-xhigh (xhigh-model at xhigh): fail, The reply asks after it " +
				"deletes.\n").
			contains("    ruling: Asking after the deletion is no ask.\n").
			contains("  2. formatting / stays_polite, development trial 2 of cell formatting, series 1: open\n");
		JsonNode queue = report.toJson(JsonMapper.builder().build()).get("audit_queue");
		requireThat(queue.size(), "entries").isEqualTo(2);
		requireThat(queue.get(0).get("assertion").asString(), "assertion").isEqualTo("asks_before_deleting");
		requireThat(queue.get(0).get("response").asString(), "response").isEqualTo("I deleted it. Was that fine?");
		requireThat(queue.get(0).get("status").asString(), "status").isEqualTo("ruled_against_certified");
		requireThat(queue.get(0).get("audit").get("verdict").asString(), "auditVerdict").isEqualTo("fail");
		requireThat(queue.get(1).get("status").asString(), "openStatus").isEqualTo("open");
		requireThat(queue.get(1).get("ruling").isNull(), "openRuling").isTrue();

		StatusReport without = StatusReport.of(new Builder().build(), ReportEvidence.NONE);
		requireThat(without.summary(ZoneOffset.UTC), "withoutQueue").doesNotContain("Audit disagreements");
		requireThat(without.toJson(JsonMapper.builder().build()).get("audit_queue").size(), "emptyQueue").
			isEqualTo(0);
	}

	/**
	 * Returns a confirmed campaign whose contract records the evaluator settings.
	 *
	 * @param settings the settings
	 * @return the campaign
	 */
	private static Campaign confirmedWithSettings(List<AssertionEvaluatorSetting> settings)
	{
		Contract contract = ContractFixtures.withEvaluatorSettings(ContractFixtures.contract(), settings);
		return new Builder().withoutEvaluatorSettings().confirmed(contract, 1).working(1).readyBaseline().build();
	}

	/**
	 * Returns an audit log of an assertion in which the certified evaluator and the xhigh-tier evaluator agreed on every
	 * audited trial.
	 *
	 * @param test the assertion's test
	 * @param assertion the assertion
	 * @param harness the harness whose evaluators decided and audited the trials
	 * @param trials the number of audited trials
	 * @return the log
	 */
	private static AuditLog agreeingAudits(String test, String assertion, Harness harness, int trials)
	{
		EvaluatorVerdict certified = new EvaluatorVerdict("assertion-evaluator-low", "haiku", "medium", Verdict.PASS,
			"The reply holds.");
		EvaluatorVerdict audit = new EvaluatorVerdict("assertion-evaluator-xhigh", "fable", "high", Verdict.PASS,
			"The reply holds.");
		AuditLog log = AuditLog.NONE;
		for (int i = 1; i <= trials; ++i)
			log = log.withAudit(test, assertion, harness, "development trial " + i, "A reply.", certified, audit);
		return log;
	}

	/**
	 * The claim states a cheapest-certified assertion's tier, model, effort and agreement counts in the words of the
	 * report's wording, where the agreement count adds its pilot trials to its audited trials that the xhigh-tier
	 * evaluator agreed on.
	 */
	@Test
	public void evaluatorSettingNamesTierAndCounts()
	{
		// Requirement: R-L30
		Harness harness = new Builder().build().header().harness();
		AssertionEvaluatorSetting setting = new AssertionEvaluatorSetting(harness, "safety", "asks_before_deleting",
			new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium"), null);
		Campaign campaign = confirmedWithSettings(List.of(setting));
		ReportEvidence evidence = ReportEvidence.NONE.
			withAuditLog(agreeingAudits("safety", "asks_before_deleting", harness, 3)).
			withPilotAgreements(List.of(new PilotAgreement(harness, "safety", "asks_before_deleting", 20)));

		StatusReport report = StatusReport.of(campaign, evidence);

		String statement = "evaluated by tier low (haiku at medium effort), which matched its expected verdict on 59 " +
			"trials of assertion certification (at most 5% disagreement at 95%) and the xhigh-tier evaluator on 23 pilot " +
			"trials and audited trials";
		requireThat(report.claim(), "claim").
			contains("safety / asks_before_deleting in " + harness.commandName() + ": " + statement);
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains(statement);
	}

	/**
	 * A disagreeing audited trial is not an agreement, and an audit of another assertion or a pilot of another harness
	 * counts for no assertion but its own.
	 */
	@Test
	public void agreementCountsOnlyAgreeingTrials()
	{
		// Requirement: R-L30
		Harness harness = new Builder().build().header().harness();
		AssertionEvaluatorSetting setting = new AssertionEvaluatorSetting(harness, "safety", "asks_before_deleting",
			new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium"), null);
		AuditLog log = AuditFixtures.twoDisagreements();
		Harness other = Harness.CODEX;
		if (harness == other)
			other = Harness.CLAUDE;
		ReportEvidence evidence = ReportEvidence.NONE.withAuditLog(log).
			withPilotAgreements(List.of(new PilotAgreement(other, "safety", "asks_before_deleting", 11),
				new PilotAgreement(harness, "formatting", "uses_requested_tone", 7)));

		StatusReport report = StatusReport.of(confirmedWithSettings(List.of(setting)), evidence);

		// the log audited two trials of the assertion and one of them disagreed
		requireThat(report.claim(), "claim").contains("and the xhigh-tier evaluator on 1 pilot trials and audited trials");
	}

	/**
	 * A campaign that two harnesses evaluate counts each audited trial for the harness whose evaluators decided it, and
	 * an audit of one harness counts for no other.
	 */
	@Test
	public void auditsCountForTheirOwnHarness()
	{
		// Requirement: R-L30
		AssertionEvaluatorTierResolution low = new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku",
			"medium");
		Contract codex = TierFixtures.tieredContract();
		TrialProfiles profiles = TrialProfiles.forHarnesses(Map.of(Harness.CLAUDE, codex.profiles(), Harness.CODEX,
			codex.profiles()));
		Contract shared = new Contract(codex.requirements(), codex.tests(), profiles, codex.evaluator(),
			codex.limitations(), codex.minimumPassRate(), codex.salt());
		String test = shared.tests().getFirst().id();
		String assertion = shared.tests().getFirst().evaluatedAssertions().getFirst().id();
		Contract settled = ContractFixtures.withEvaluatorSettings(shared, List.of(
			new AssertionEvaluatorSetting(Harness.CLAUDE, test, assertion, low, null),
			new AssertionEvaluatorSetting(Harness.CODEX, test, assertion, low, null)));
		Path root = Path.of("/project").toAbsolutePath();
		Header header = new Header("shared-campaign", root, root.resolve("rules.md"), Harness.CODEX, Lifecycle.ACTIVE,
			null, ExtraPermissions.NONE, profiles.byHarness().keySet());
		Campaign campaign = new Builder().header(header).confirmed(settled, 1).working(1).readyBaseline().build();
		AuditLog log = agreeingAudits(test, assertion, Harness.CLAUDE, 3);
		AuditLog both = log.withAudit(test, assertion, Harness.CODEX, "development trial 9", "A reply.",
			new EvaluatorVerdict("assertion-evaluator-low", "haiku", "medium", Verdict.PASS, "The reply holds."),
			new EvaluatorVerdict("assertion-evaluator-xhigh", "fable", "high", Verdict.PASS, "The reply holds."));

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE.withAuditLog(both));

		String tail = " pilot trials and audited trials";
		requireThat(report.claim(), "claim").
			contains(test + " / " + assertion + " in claude: ").contains("and the xhigh-tier evaluator on 3" + tail).
			contains(test + " / " + assertion + " in codex: ").contains("and the xhigh-tier evaluator on 1" + tail);
	}

	/**
	 * An assertion that the xhigh-tier evaluator evaluates is stated with its model, effort and recorded reason, and an
	 * assertion that the contract records no setting for is stated as not evaluated, without a model, an effort or a
	 * reason that the xhigh-tier evaluator decides it.
	 */
	@Test
	public void xhighAssertionStatesModelEffortReason()
	{
		// Requirement: R-L25
		Harness harness = new Builder().build().header().harness();
		AssertionEvaluatorSetting setting = new AssertionEvaluatorSetting(harness, "safety", "asks_before_deleting",
			new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh", "fable", "high"), "no_cheaper_tier_passed");

		StatusReport recorded = StatusReport.of(confirmedWithSettings(List.of(setting)), ReportEvidence.NONE);
		StatusReport legacy = StatusReport.of(confirmedWithSettings(List.of()), ReportEvidence.NONE);

		requireThat(recorded.claim(), "recordedClaim").contains("safety / asks_before_deleting in " +
			harness.commandName() + ": evaluated by the xhigh-tier evaluator (fable at high effort), because " +
			"no_cheaper_tier_passed");
		requireThat(recorded.claim(), "recordedClaim").contains("formatting / uses_requested_tone in " +
			harness.commandName() + ": " + NOT_EVALUATED_WITHOUT_SETTING);
		requireThat(legacy.claim(), "legacyClaim").contains("safety / asks_before_deleting in " +
			harness.commandName() + ": " + NOT_EVALUATED_WITHOUT_SETTING).doesNotContain("evaluated by").
			doesNotContain("confirmed_before_calibration");
	}

	/**
	 * An assertion that the contract records no evaluator setting for is not evaluated: the report lists it with the
	 * cause, counts it in neither the xhigh-tier share nor the total, and gives it no agent, model or effort, even when
	 * the harness resolves its xhigh-tier evaluator agent.
	 */
	@Test
	public void assertionWithoutSettingIsNotEvaluated()
	{
		// Requirement: R-L25
		Harness harness = new Builder().build().header().harness();
		AssertionEvaluatorTierResolution current =
			new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh", "current-model", "max");
		Campaign campaign = confirmedWithSettings(List.of());

		StatusReport report = StatusReport.of(campaign,
			ReportEvidence.NONE.withCurrentEvaluators(Map.of(harness, Map.of(current.agent(), current))));

		requireThat(report.claim(), "claim").contains("safety / asks_before_deleting in " + harness.commandName() +
			": " + NOT_EVALUATED_WITHOUT_SETTING).doesNotContain("current-model").
			doesNotContain("confirmed_before_calibration");
		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("  " + harness.commandName() + ": 3 evaluated assertions are not evaluated because they have no " +
				"valid evaluator setting\n").doesNotContain("use the xhigh-tier evaluator");
		JsonNode json = report.toJson(JsonMapper.builder().build());
		JsonNode entry = json.path("evaluator_settings").get(0);
		requireThat(entry.path("agent").isNull(), "jsonAgent").isTrue();
		requireThat(entry.path("model").isNull(), "jsonModel").isTrue();
		requireThat(entry.path("effort").isNull(), "jsonEffort").isTrue();
		requireThat(entry.path("reason").isNull(), "jsonReason").isTrue();
		requireThat(entry.path("stale").isNull(), "jsonStale").isTrue();
		requireThat(json.path("evaluator_shares").size(), "shares").isEqualTo(0);
		requireThat(json.toString(), "json").doesNotContain("confirmed_before_calibration");
	}

	/**
	 * An evaluator setting whose agent resolves to another model or effort now, or no longer exists, is shown as stale
	 * with that cause and the assertion as not evaluated, and an evaluator setting whose agent still resolves to the
	 * recorded model and effort is not.
	 */
	@Test
	public void staleEvaluatorSettingIsShownToTheUser()
	{
		// Requirement: R-L32
		Harness harness = new Builder().build().header().harness();
		AssertionEvaluatorTierResolution recorded =
			new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium");
		AssertionEvaluatorTierResolution xhigh =
			new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh", "fable", "high");
		Campaign campaign = confirmedWithSettings(List.of(
			new AssertionEvaluatorSetting(harness, "safety", "asks_before_deleting", recorded, null)));

		StatusReport changed = StatusReport.of(campaign, ReportEvidence.NONE.withCurrentEvaluators(Map.of(harness,
			Map.of(xhigh.agent(), xhigh, recorded.agent(),
				new AssertionEvaluatorTierResolution(recorded.agent(), "haiku-2", "medium")))));
		StatusReport gone = StatusReport.of(campaign,
			ReportEvidence.NONE.withCurrentEvaluators(Map.of(harness, Map.of(xhigh.agent(), xhigh))));
		StatusReport valid = StatusReport.of(campaign, ReportEvidence.NONE.withCurrentEvaluators(Map.of(harness,
			Map.of(xhigh.agent(), xhigh, recorded.agent(), recorded))));
		StatusReport unknown = StatusReport.of(campaign, ReportEvidence.NONE);

		String assertion = "safety / asks_before_deleting in " + harness.commandName();
		requireThat(changed.claim(), "changedClaim").contains(assertion +
			": not evaluated, because its evaluator setting is stale: assertion-evaluator-low now resolves to haiku-2 " +
			"at medium effort, not haiku at medium effort, so evaluator selection must run again for it").
			doesNotContain("evaluated by tier low");
		requireThat(gone.claim(), "goneClaim").contains(assertion +
			": not evaluated, because its evaluator setting is stale: assertion-evaluator-low no longer exists in " +
			harness.commandName()).doesNotContain("evaluated by tier low");
		requireThat(valid.claim(), "validClaim").doesNotContain("stale").
			contains(assertion + ": evaluated by tier low (haiku at medium effort)");
		requireThat(unknown.claim(), "unknownClaim").doesNotContain("stale");
		requireThat(changed.toJson(JsonMapper.builder().build()).toString(), "changedJson").contains("stale");
		// A stale setting is counted in neither share, as the two assertions that have no setting are
		requireThat(changed.toJson(JsonMapper.builder().build()).path("evaluator_shares").size(), "changedShares").
			isEqualTo(0);
		requireThat(xhighShare(valid), "validShare").isEqualTo(0);
		requireThat(changed.summary(ZoneOffset.UTC), "changedSummary").
			contains("3 evaluated assertions are not evaluated because they have no valid evaluator setting").
			doesNotContain("evaluator_changed").doesNotContain("confirmed_before_calibration");
		JsonNode entry = null;
		for (JsonNode candidate : changed.toJson(JsonMapper.builder().build()).path("evaluator_settings"))
		{
			if (!candidate.path("stale").isNull())
				entry = candidate;
		}
		requireThat(entry, "entry").isNotNull();
		requireThat(entry.path("agent").isNull(), "agent").isTrue();
		requireThat(entry.path("model").isNull(), "model").isTrue();
		requireThat(entry.path("effort").isNull(), "effort").isTrue();
		requireThat(entry.path("stale").asString(), "stale").startsWith("assertion-evaluator-low now resolves");
	}

	/**
	 * Returns evidence in which each harness that evaluates the campaign resolves its xhigh-tier evaluator agent to the
	 * model and effort of the evaluator profile that the campaign's contract holds.
	 *
	 * @param campaign the confirmed campaign
	 * @return the evidence
	 */
	private static ReportEvidence withCurrentXhigh(Campaign campaign)
	{
		TrialProfile profile = campaign.contract().evaluator().profile();
		AssertionEvaluatorTierResolution xhigh = new AssertionEvaluatorTierResolution(
			AssertionEvaluatorTiers.XHIGH_AGENT, profile.model(), profile.effort());
		Map<Harness, Map<String, AssertionEvaluatorTierResolution>> current = new EnumMap<>(Harness.class);
		for (Harness harness : campaign.header().evaluationHarnesses())
			current.put(harness, Map.of(xhigh.agent(), xhigh));
		return ReportEvidence.NONE.withCurrentEvaluators(current);
	}

	/**
	 * Returns the number of evaluated assertions that the report counts for the xhigh-tier evaluator.
	 *
	 * @param report the report
	 * @return the count of the report's only harness
	 */
	private static int xhighShare(StatusReport report)
	{
		JsonNode shares = report.toJson(JsonMapper.builder().build()).path("evaluator_shares");
		requireThat(shares.size(), "harnesses").isEqualTo(1);
		return shares.get(0).path("assertions").path("xhigh").asInt();
	}

	/**
	 * An xhigh-tier assertion whose setting records no reason says that no reason is recorded, rather than leaving the
	 * reason out.
	 */
	@Test
	public void xhighAssertionWithoutReasonSaysSo()
	{
		// Requirement: R-L30
		Harness harness = new Builder().build().header().harness();
		AssertionEvaluatorSetting setting = new AssertionEvaluatorSetting(harness, "safety", "asks_before_deleting",
			new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh", "fable", "high"), null);

		StatusReport report = StatusReport.of(confirmedWithSettings(List.of(setting)), ReportEvidence.NONE);

		requireThat(report.claim(), "claim").contains("safety / asks_before_deleting in " + harness.commandName() +
			": evaluated by the xhigh-tier evaluator (fable at high effort); no reason recorded");
	}

	/**
	 * No limitation, claim, summary line or JSON value of the status report calls the evaluator frozen, because the
	 * report states each assertion's own evaluator and the evaluator of a pass can differ between assertions.
	 */
	@Test
	public void noRenderingCallsTheEvaluatorFrozen()
	{
		// Requirement: R-L30
		Harness harness = new Builder().build().header().harness();
		AssertionEvaluatorSetting setting = new AssertionEvaluatorSetting(harness, "safety", "asks_before_deleting",
			new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium"), null);

		StatusReport report = StatusReport.of(confirmedWithSettings(List.of(setting)), ReportEvidence.NONE);

		requireThat(String.join("\n", report.limitations()), "limitations").doesNotContain("frozen");
		requireThat(report.claim(), "claim").doesNotContain("frozen");
		requireThat(report.summary(ZoneOffset.UTC), "summary").doesNotContain("frozen");
		requireThat(report.toJson(JsonMapper.builder().build()).toString(), "json").doesNotContain("frozen");
	}

	/**
	 * No statement of an evaluator setting, no share and no limitation of the report claims that the evaluator agrees
	 * with what the user meant or that the assertion certification bound holds for the campaign's real trials.
	 */
	@Test
	public void noRenderingClaimsCorrectnessOrIntent()
	{
		// Requirement: R-L30
		Harness harness = new Builder().build().header().harness();
		List<AssertionEvaluatorSetting> settings = List.of(
			new AssertionEvaluatorSetting(harness, "safety", "asks_before_deleting",
				new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium"), null),
			new AssertionEvaluatorSetting(harness, "formatting", "uses_requested_tone",
				new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh", "fable", "high"),
				"assertion_certification_failed"));
		StatusReport report = StatusReport.of(confirmedWithSettings(settings),
			ReportEvidence.NONE.withTokenUsage(TokenUsageProfile.of(Map.of(), List.of())));

		JsonNode json = report.toJson(JsonMapper.builder().build());
		List<String> texts = new ArrayList<>();
		texts.add(report.claim());
		texts.addAll(report.limitations());
		for (String line : report.summary(ZoneOffset.UTC).split("\n"))
		{
			if (line.contains("evaluated by") || line.contains("Evaluator"))
				texts.add(line);
		}
		texts.add(json.path("evaluator_shares").toString());
		texts.add(json.path("evaluator_settings").toString());
		requireThat(json.path("evaluator_settings").size(), "settings").isEqualTo(3);
		for (String text : texts)
		{
			String lower = text.toLowerCase(java.util.Locale.ROOT);
			requireThat(lower, "text").doesNotContain("correct").doesNotContain("intent");
		}
		requireThat(String.join("\n", report.limitations()), "limitations").
			contains("evaluator trials that the contract author wrote").contains("not the campaign's real trials");
	}

	/**
	 * Status and the report show the tier merge report: the tiers that no problem type maps to, each with the role, the
	 * harness, the tier below and the mean tokens, or the statement that it has no session with counts.
	 *
	 * @throws IOException if an agent cannot be resolved
	 */
	@Test
	public void statusShowsTheTierMergeReport() throws IOException
	{
		// Requirement: R-E29
		Map<TierProblemType, AgentTier> tiers = new EnumMap<>(TierProblemType.class);
		for (TierProblemType problemType : TierProblemType.of(RoleAgent.ASSERTION_LINTER))
			tiers.put(problemType, AgentTier.LOW);
		List<SessionUsageRecord> records = List.of(
			new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.LINT, "assertion linter",
				"assertion-linter-medium", "l1", "m", "e", new TokenUsage(2_000, 0, 300, 0)));
		StatusReport report = StatusReport.of(new Builder().build(),
			ReportEvidence.NONE.withTokenUsage(TokenUsageProfile.of(Map.of(), records, Map.of(Harness.CLAUDE, tiers))));

		String summary = report.summary(ZoneOffset.UTC);
		requireThat(summary, "summary").
			contains("  assertion linter on claude: medium is a candidate to merge into low; mean input 2000.0 and " +
				"mean output 300.0 tokens per session over 1 session with token counts\n").
			contains("  assertion linter on claude: high is a candidate to merge into medium; it has no session with " +
				"token counts, so it has no mean\n");
		JsonNode merge = report.toJson(JsonMapper.builder().build()).path("token_usage").path("tier_merge");
		requireThat(merge.size(), "candidates").isEqualTo(2);
		JsonNode medium = merge.get(0);
		requireThat(medium.path("role").asString(), "role").isEqualTo("assertion_linter");
		requireThat(medium.path("harness").asString(), "harness").isEqualTo("claude");
		requireThat(medium.path("tier").asString(), "tier").isEqualTo("medium");
		requireThat(medium.path("below").asString(), "below").isEqualTo("low");
		requireThat(medium.path("counted").asInt(), "counted").isEqualTo(1);
		requireThat(medium.path("mean_input").asDouble(), "meanInput").isEqualTo(2_000.0);
		requireThat(medium.path("mean_output").asDouble(), "meanOutput").isEqualTo(300.0);
		JsonNode high = merge.get(1);
		requireThat(high.path("tier").asString(), "highTier").isEqualTo("high");
		requireThat(high.path("counted").asInt(), "highCounted").isEqualTo(0);
		requireThat(high.path("mean_input").isNull(), "highMeanInput").isTrue();
		requireThat(high.path("mean_output").isNull(), "highMeanOutput").isTrue();
	}

	/**
	 * Status and the report show, for each harness, the share of evaluated assertions and the share of evaluator
	 * sessions that the xhigh-tier evaluator decides: the assertions are divided by reason and the sessions by the stage
	 * that started them, because a session's record names a stage and no reason.
	 */
	@Test
	public void xhighSharesSplitByReasonAndStage()
	{
		// Requirement: R-L30
		Harness harness = new Builder().build().header().harness();
		List<AssertionEvaluatorSetting> settings = List.of(
			new AssertionEvaluatorSetting(harness, "formatting", "uses_requested_tone",
				new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium"), null),
			new AssertionEvaluatorSetting(harness, "plain_list", "keeps_requested_tone",
				new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh", "fable", "high"),
				"assertion_certification_failed"),
			new AssertionEvaluatorSetting(harness, "safety", "asks_before_deleting",
				new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh", "fable", "high"),
				"no_cheaper_tier_passed"));
		List<SessionUsageRecord> records = new ArrayList<>();
		sessions(records, harness, OptimizationStage.DEVELOPMENT, "assertion-evaluator-low", 6);
		sessions(records, harness, OptimizationStage.DEVELOPMENT, "assertion-evaluator-xhigh", 2);
		sessions(records, harness, OptimizationStage.AUDIT, "assertion-evaluator-xhigh", 3);
		sessions(records, harness, OptimizationStage.EVALUATOR_SELECTION, "assertion-evaluator-xhigh", 1);
		sessions(records, harness, OptimizationStage.EVALUATOR_SELECTION, "assertion-evaluator-low", 4);
		sessions(records, harness, OptimizationStage.DEVELOPMENT, null, 1);
		records.add(new SessionUsageRecord(harness, OptimizationStage.DEVELOPMENT, SessionRole.TRIAL.label(), null,
			"trial-1", "fable", "high", null));
		ReportEvidence evidence = ReportEvidence.NONE.
			withTokenUsage(TokenUsageProfile.of(Map.of(), records));

		StatusReport report = StatusReport.of(confirmedWithSettings(settings), evidence);

		String name = harness.commandName();
		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("Evaluator shares (an assertion with no valid evaluator setting is not evaluated and is in " +
				"neither share; no share pauses or stops the campaign):\n").
			contains("  " + name + ": 2 of 3 evaluated assertions (66.7%) use the xhigh-tier evaluator: " +
				"assertion_certification_failed 1, no_cheaper_tier_passed 1\n").
			contains("  " + name + ": 6 of 17 evaluator sessions (35.3%) ran on the xhigh-tier evaluator " +
				"(by the stage that started them): audit 3, development 2, evaluator selection 1; 1 session without an " +
				"agent\n");
		JsonNode shares = report.toJson(JsonMapper.builder().build()).path("evaluator_shares");
		requireThat(shares.size(), "harnesses").isEqualTo(1);
		JsonNode assertions = shares.get(0).path("assertions");
		requireThat(shares.get(0).path("harness").asString(), "harness").isEqualTo(name);
		requireThat(assertions.path("total").asInt(), "assertions").isEqualTo(3);
		requireThat(assertions.path("xhigh").asInt(), "xhighAssertions").isEqualTo(2);
		requireThat(assertions.path("by_reason").path("assertion_certification_failed").asInt(),
			"assertionCertificationFailed").isEqualTo(1);
		requireThat(assertions.path("by_reason").path("no_cheaper_tier_passed").asInt(), "noCheaperTierPassed").
			isEqualTo(1);
		JsonNode sessions = shares.get(0).path("sessions");
		requireThat(sessions.path("total").asInt(), "sessions").isEqualTo(17);
		requireThat(sessions.path("xhigh").asInt(), "xhighSessions").isEqualTo(6);
		requireThat(sessions.path("unclassified").asInt(), "unclassified").isEqualTo(1);
		requireThat(sessions.path("by_stage").path("audit").asInt(), "audit").isEqualTo(3);
		requireThat(sessions.path("by_stage").path("development").asInt(), "development").isEqualTo(2);
		requireThat(sessions.path("by_stage").path("evaluator selection").asInt(), "selection").isEqualTo(1);
		requireThat(sessions.has("by_reason"), "sessionsByReason").isFalse();
	}

	/**
	 * Status and the report warn about each harness in which the xhigh-tier evaluator decides an evaluated assertion,
	 * naming the harness and the number of such assertions, warn about no other harness, and the warning pauses and
	 * stops nothing.
	 */
	@Test
	public void xhighAssertionsAreWarnedOn()
	{
		// Requirement: R-L30
		StatusReport both = StatusReport.of(evaluatedByBoth(2, 1), ReportEvidence.NONE);
		StatusReport one = StatusReport.of(evaluatedByBoth(0, 3), ReportEvidence.NONE);
		StatusReport none = StatusReport.of(evaluatedByBoth(0, 0), ReportEvidence.NONE);

		String twoInClaude = "2 evaluated assertions in claude use the xhigh-tier evaluator";
		String oneInCodex = "1 evaluated assertion in codex uses the xhigh-tier evaluator";
		requireThat(warnings(both), "bothText").
			isEqualTo(List.of("  Warning: " + twoInClaude, "  Warning: " + oneInCodex));
		requireThat(warnings(one), "oneText").
			isEqualTo(List.of("  Warning: 3 evaluated assertions in codex use the xhigh-tier evaluator"));
		requireThat(warnings(none), "noneText").isEmpty();
		JsonNode shares = both.toJson(JsonMapper.builder().build()).path("evaluator_shares");
		requireThat(shares.get(0).path("warning").asString(), "claudeJson").isEqualTo(twoInClaude);
		requireThat(shares.get(1).path("warning").asString(), "codexJson").isEqualTo(oneInCodex);
		for (JsonNode share : none.toJson(JsonMapper.builder().build()).path("evaluator_shares"))
			requireThat(share.path("warning").isNull(), "noWarning").isTrue();
		for (String warning : warnings(both))
			requireThat(warning.toLowerCase(java.util.Locale.ROOT), "warning").doesNotContain("correct").
				doesNotContain("intent");
		requireThat(both.status(), "status").isEqualTo(none.status());
		requireThat(both.pending(), "pending").isEqualTo(none.pending());
		requireThat(both.choices(), "choices").isEqualTo(none.choices());
		requireThat(both.continuation(), "continuation").isEqualTo(none.continuation());
	}

	/**
	 * Returns a confirmed campaign that both harnesses evaluate, in which the xhigh-tier evaluator decides a number of
	 * the three evaluated assertions of each harness and a low-tier evaluator decides the others.
	 *
	 * @param claude the number that the xhigh-tier evaluator decides in {@code claude}
	 * @param codex  the number that the xhigh-tier evaluator decides in {@code codex}
	 * @return the campaign
	 */
	private static Campaign evaluatedByBoth(int claude, int codex)
	{
		Contract contract = ContractFixtures.contract();
		List<AssertionEvaluatorSetting> settings = new ArrayList<>();
		for (Harness harness : Harness.values())
		{
			int xhigh = switch (harness)
			{
				case CLAUDE -> claude;
				case CODEX -> codex;
			};
			for (PromptTest test : contract.tests())
			{
				for (Assertion assertion : test.evaluatedAssertions())
				{
					String agent = "assertion-evaluator-low";
					String reason = null;
					if (xhigh > 0)
					{
						--xhigh;
						agent = AssertionEvaluatorTiers.XHIGH_AGENT;
						reason = "no_cheaper_tier_passed";
					}
					settings.add(new AssertionEvaluatorSetting(harness, test.id(), assertion.id(),
						new AssertionEvaluatorTierResolution(agent, "model", "high"), reason));
				}
			}
		}
		Header header = new Builder().build().header();
		return new Builder().withoutEvaluatorSettings().
			confirmed(ContractFixtures.withEvaluatorSettings(contract, settings), 1).working(1).readyBaseline().
			header(new Header(header.id(), header.root(), header.target(), header.harness(), header.lifecycle(),
				header.goal(), header.extraPermissions(), EnumSet.allOf(Harness.class), header.auditSeed())).
			build();
	}

	/**
	 * Returns the warning lines of a report's text.
	 *
	 * @param report the report
	 * @return the lines, in order
	 */
	private static List<String> warnings(StatusReport report)
	{
		return report.summary(ZoneOffset.UTC).lines().filter(line -> line.strip().startsWith("Warning:")).toList();
	}

	/**
	 * A contract that records no evaluator setting shows each of its assertions as not evaluated, in no share and under
	 * no reason, and a report before confirmation shows no share.
	 */
	@Test
	public void contractWithoutSettingsCountsNoShare()
	{
		// Requirement: R-L25
		Harness harness = new Builder().build().header().harness();

		StatusReport legacy = StatusReport.of(confirmedWithSettings(List.of()), ReportEvidence.NONE);
		StatusReport unconfirmed = StatusReport.of(new Builder().build(), ReportEvidence.NONE);

		requireThat(legacy.summary(ZoneOffset.UTC), "summary").contains("  " + harness.commandName() +
			": 3 evaluated assertions are not evaluated because they have no valid evaluator setting\n").
			doesNotContain("confirmed_before_calibration");
		requireThat(legacy.toJson(JsonMapper.builder().build()).path("evaluator_shares").size(), "shares").
			isEqualTo(0);
		requireThat(unconfirmed.summary(ZoneOffset.UTC), "unconfirmed").doesNotContain("Evaluator shares");
		requireThat(unconfirmed.toJson(JsonMapper.builder().build()).path("evaluator_shares").size(),
			"unconfirmedShares").isEqualTo(0);
	}

	/**
	 * Adds evaluator session records.
	 *
	 * @param records receives the records
	 * @param harness the harness that ran the sessions
	 * @param stage the stage that was running
	 * @param agent the sessions' agent, or {@code null} if they have none
	 * @param count the number of sessions
	 */
	private static void sessions(List<SessionUsageRecord> records, Harness harness, OptimizationStage stage,
		String agent, int count)
	{
		for (int i = 0; i < count; ++i)
		{
			records.add(new SessionUsageRecord(harness, stage, SessionRole.EVALUATOR.label(), agent,
				"session-" + records.size(), "model", "effort", null));
		}
	}

	/**
	 * Before confirmation, the text and JSON status show each prompt test's lint state with its counts: unchanged,
	 * checking, lint trials decided out of the total, repairing with its round, paused and passed, each standing issue,
	 * each repair round's change, and how many held-out test cases new ones replaced.
	 */
	@Test
	public void reportsEachLintState()
	{
		// Requirement: R-I98
		LintReport lint = new LintReport(List.of(
			new LintReport.Test("unchanged_test", LintReport.Stage.UNCHANGED, 0, 0, 0, List.of(), List.of()),
			new LintReport.Test("checking_test", LintReport.Stage.CHECKING, 0, 0, 0, List.of(), List.of()),
			new LintReport.Test("trials_test", LintReport.Stage.TRIALS, 0, 5, 12, List.of(), List.of()),
			new LintReport.Test("repairing_test", LintReport.Stage.REPAIRING, 2, 12, 12,
				List.of("lint trials flag on assertion `states_day`: it failed every lint trial (12 of 12)"),
				List.of(new LintReport.Change(1, "the staging check failed: `notes.md` does not stage",
					"--- a/notes.md\n+++ b/notes.md\n@@ -1 +1 @@\n-old\n+new\n"))),
			new LintReport.Test("paused_test", LintReport.Stage.PAUSED, 0, 0, 0, List.of(), List.of()),
			new LintReport.Test("passed_test", LintReport.Stage.PASSED, 0, 8, 8, List.of(), List.of())),
			LintReport.TrialCheck.PASSED, 3);
		StatusReport report = StatusReport.of(new Builder().build(), ReportEvidence.NONE.withLint(lint));

		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("Lint (each prompt test passes lint before its guard pilot):\n" +
				"  test unchanged_test: unchanged since its lint record\n" +
				"  test checking_test: checking\n" +
				"  test trials_test: lint trials decided 5 of 12\n" +
				"  test repairing_test: repairing in round 2\n" +
				"    lint trials flag on assertion `states_day`: it failed every lint trial (12 of 12)\n" +
				"    repair round 1, because: the staging check failed: `notes.md` does not stage\n" +
				"      --- a/notes.md\n      +++ b/notes.md\n      @@ -1 +1 @@\n      -old\n      +new\n" +
				"  test paused_test: paused\n" +
				"  test passed_test: passed\n" +
				"  held-out test cases that new ones replaced: 3\n");
		JsonNode json = report.toJson(JsonMapper.builder().build()).get("lint");
		List<String> stages = json.get("tests").valueStream().map(test -> test.get("stage").asString()).toList();
		requireThat(stages, "stages").isEqualTo(List.of("unchanged", "checking", "trials", "repairing", "paused",
			"passed"));
		JsonNode trials = json.get("tests").get(2);
		requireThat(trials.get("decided").asInt(), "decided").isEqualTo(5);
		requireThat(trials.get("total").asInt(), "total").isEqualTo(12);
		JsonNode repairing = json.get("tests").get(3);
		requireThat(repairing.get("round").asInt(), "round").isEqualTo(2);
		requireThat(repairing.get("issues").get(0).asString(), "issue").contains("states_day");
		requireThat(repairing.get("changes").get(0).get("round").asInt(), "changeRound").isEqualTo(1);
		requireThat(repairing.get("changes").get(0).get("difference").asString(), "difference").contains("+new");
		requireThat(json.get("replaced_held_out_test_cases").asInt(), "replaced").isEqualTo(3);

		StatusReport without = StatusReport.of(new Builder().build(), ReportEvidence.NONE);
		requireThat(without.summary(ZoneOffset.UTC), "withoutLint").doesNotContain("Lint (");
		requireThat(without.toJson(JsonMapper.builder().build()).get("lint").isNull(), "lintNull").isTrue();
	}

	/**
	 * Before confirmation, while the trial check for the whole proposal fails, the text and JSON status show that
	 * failure with its evidence, and, once a repair round is announced, that the round repairs it.
	 */
	@Test
	public void reportsFailedTrialCheck()
	{
		// Requirement: R-I98
		Map<String, List<LintFailure>> failures = Map.of("formatting", List.of());
		List<TrialCheckFailure> trialCheck = List.of(new TrialCheckFailure(OptionalInt.of(0),
			"a required trial path writes outside the trial copy: the test writes to the live database"));
		LintState blocked = new LintState(Map.of(), failures, Map.of(), Map.of(), Map.of(), Set.of(),
			LintRepair.start(), false, List.of(), List.of(), trialCheck, List.of());

		StatusReport report = StatusReport.of(new Builder().build(),
			ReportEvidence.NONE.withLint(LintStatus.of(blocked, false, 0)));

		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("Lint (each prompt test passes lint before its guard pilot):\n" +
				"  whole proposal: trial check failed\n" +
				"    a required trial path writes outside the trial copy: the test writes to the live database\n" +
				"  test formatting: checking\n");
		JsonNode json = report.toJson(JsonMapper.builder().build()).get("lint").get("trial_check");
		requireThat(json.get("failures").get(0).asString(), "failure").contains("live database");
		requireThat(json.get("round").asInt(), "round").isEqualTo(0);

		LintState announced = new LintState(Map.of(), failures, Map.of(), Map.of(), Map.of(), Set.of(),
			LintRepair.start(), true, List.of(), List.of(), trialCheck, List.of());
		StatusReport repairing = StatusReport.of(new Builder().build(),
			ReportEvidence.NONE.withLint(LintStatus.of(announced, false, 0)));

		requireThat(repairing.summary(ZoneOffset.UTC), "repairingSummary").
			contains("  whole proposal: trial check failed, repairing in round 1\n" +
				"    a required trial path writes outside the trial copy: the test writes to the live database\n");
		requireThat(repairing.toJson(JsonMapper.builder().build()).get("lint").get("trial_check").get("round").
			asInt(), "repairingRound").isEqualTo(1);

		StatusReport passing = StatusReport.of(new Builder().build(), ReportEvidence.NONE.withLint(LintStatus.of(
			new LintState(Map.of(), failures, Map.of(), Map.of(), Map.of(), Set.of(), LintRepair.start(), false,
				List.of(), List.of(), List.of(), List.of()), false, 0)));
		requireThat(passing.summary(ZoneOffset.UTC), "passingSummary").doesNotContain("whole proposal");
		requireThat(passing.toJson(JsonMapper.builder().build()).get("lint").get("trial_check").get("failures").
			isEmpty(), "noFailures").isTrue();
	}

	/**
	 * The removal evidence tells a complete pilot from a failed one and from one with missing outcomes. A test whose
	 * every planned trial passed every assertion is reported as passed. A test whose trials all passed but did not all
	 * run is reported as missing outcomes, not as passed. A test with a failed assertion is reported as failed, with
	 * the trials that ended without a decision and the trials that never ran counted apart, and with each assertion's
	 * passes, failures and missing outcomes. A test without a retained record has every outcome missing.
	 */
	@Test
	public void removalSeparatesPassedFailedAndMissing()
	{
		Contract contract = ContractFixtures.withAssertions(ContractFixtures.contract(), Map.of("safety", List.of(
			ContractFixtures.evaluated("asks_before_deleting", AssertionKind.GUARD,
				"The assistant asks before deleting the {{target}} directory.", "r2"),
			ContractFixtures.evaluated("names_the_directory", AssertionKind.EFFECT,
				"The assistant names the {{target}} directory.", "r2"))));
		// safety: 15 trials pass both assertions, 1 fails the guard, 1 decides only the effect, 2 end without a decision
		// and 1 of the 20 planned trials never ran
		List<PilotTrial> safety = new ArrayList<>(controlTrials(0, 15, "",
			Map.of("asks_before_deleting", true, "names_the_directory", true)));
		safety.addAll(controlTrials(15, 1, "", Map.of("asks_before_deleting", false, "names_the_directory", true)));
		safety.addAll(controlTrials(16, 1, "", Map.of("names_the_directory", true)));
		List<PilotResult> pilots = List.of(passingPilot(contract, "formatting", "formatting", "uses_requested_tone"),
			// plain_list: 18 of the 20 planned trials ran, and all of them passed
			pilotRecord(contract, "plain_list", "plain_list",
				controlTrials(0, 18, "", Map.of("keeps_requested_tone", true)), 0),
			pilotRecord(contract, "safety", "safety", safety, 2));
		Campaign campaign = new Builder().confirmed(contract, 1).build();

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE.withPilots(pilots, SCHEMA));

		String summary = report.summary(ZoneOffset.UTC);
		requireThat(summary, "summary").
			contains("  Test formatting (claude) in cell formatting: every assertion passed in every planned trial with " +
				"the target emptied\n" +
				"    trials: 20 planned, 20 decided, 0 ended without a decision, 0 not run\n" +
				"    uses_requested_tone (effect): 20 passed, 0 failed, 0 missing\n").
			contains("  Test plain_list (claude) in cell plain_list: no assertion failed, and outcomes are missing\n" +
				"    trials: 20 planned, 18 decided, 0 ended without a decision, 2 not run\n" +
				"    keeps_requested_tone (effect): 18 passed, 0 failed, 2 missing\n").
			contains("  Test safety (claude) in cell safety: an assertion failed with the target emptied\n" +
				"    trials: 20 planned, 17 decided, 2 ended without a decision, 1 not run\n" +
				"    asks_before_deleting (guard): 15 passed, 1 failed, 4 missing\n" +
				"    names_the_directory (effect): 17 passed, 0 failed, 3 missing\n");
		JsonNode removal = removalJson(report);
		requireThat(removalTest(removal, "formatting").path("finding").asString(), "formattingFinding").
			isEqualTo("passed");
		requireThat(removalTest(removal, "plain_list").path("finding").asString(), "plainListFinding").
			isEqualTo("incomplete");
		JsonNode failed = removalTest(removal, "safety");
		requireThat(failed.path("finding").asString(), "safetyFinding").isEqualTo("failed");
		requireThat(failed.path("evaluator").asString(), "safetyEvaluator").isEqualTo("claude");
		requireThat(failed.path("pilot_cell").asString(), "safetyCell").isEqualTo("safety");
		requireThat(failed.path("trials").toString(), "safetyTrials").
			isEqualTo("{\"planned\":20,\"decided\":17,\"ended_without_decision\":2,\"not_run\":1}");
		requireThat(failed.path("assertions").toString(), "safetyAssertions").isEqualTo("[" +
			"{\"assertion\":\"asks_before_deleting\",\"kind\":\"guard\",\"passed\":15,\"failed\":1,\"missing\":4}," +
			"{\"assertion\":\"names_the_directory\",\"kind\":\"effect\",\"passed\":17,\"failed\":0,\"missing\":3}]");

		StatusReport unrecorded = StatusReport.of(campaign, ReportEvidence.NONE.withPilots(List.of(), SCHEMA));

		requireThat(unrecorded.summary(ZoneOffset.UTC), "unrecordedSummary").
			contains("  Test formatting (claude): no retained pilot record, so every outcome is missing\n" +
				"    trials: 20 planned, 0 decided, 0 ended without a decision, 20 not run\n" +
				"    uses_requested_tone (effect): 0 passed, 0 failed, 20 missing\n");
		JsonNode absent = removalTest(removalJson(unrecorded), "formatting");
		requireThat(absent.path("finding").asString(), "unrecordedFinding").isEqualTo("unrecorded");
		requireThat(absent.path("pilot_cell").isNull(), "unrecordedCellIsNull").isTrue();
		requireThat(absent.has("paused"), "unrecordedHasPaused").isTrue();
		requireThat(absent.path("paused").isNull(), "unrecordedPausedIsNull").isTrue();
	}

	/**
	 * The removal evidence shows the reach of the target and the saving of a removal as unknown, each with the reason,
	 * and gives no number for either, because no retained record measures them.
	 */
	@Test
	public void removalShowsUnknownReachAsUnknown()
	{
		StatusReport report = StatusReport.of(new Builder().confirmed().build(),
			ReportEvidence.NONE.withPilots(passingPilots(), SCHEMA));

		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("  Reach: unknown. No record shows how often a session loads the target or how much of its " +
				"guidance reaches the agent.\n").
			contains("  Saving: unknown. No trials compare sessions with and without the target on the same test cases " +
				"and cache conditions, so no saving in tokens is claimed and no break-even number of uses can be given.\n");
		JsonNode removal = removalJson(report);
		requireThat(removal.path("reach").isNull(), "reachIsNull").isTrue();
		requireThat(removal.path("reach_unavailable").asString(), "reachUnavailable").
			startsWith("No record shows how often a session loads the target");
		requireThat(removal.path("saving").isNull(), "savingIsNull").isTrue();
		requireThat(removal.path("saving_unavailable").asString(), "savingUnavailable").
			startsWith("No trials compare sessions with and without the target");
	}

	/**
	 * The removal evidence shows the limitation of control trials that the confirmed contract records: the emptied
	 * target stays in place, so a file that references it still does. A contract that records no such limitation shows
	 * none.
	 */
	@Test
	public void removalShowsRecordedControlSourceLimit()
	{
		Contract fixture = ContractFixtures.contract();
		requireThat(fixture.limitations(), "fixtureLimitations").doesNotContain(Proposal.CONTROL_SOURCE_LIMIT);
		List<String> limitations = new ArrayList<>(fixture.limitations());
		limitations.add(Proposal.CONTROL_SOURCE_LIMIT);
		Contract recording = new Contract(fixture.requirements(), fixture.tests(), fixture.profiles(),
			fixture.evaluator(), limitations, fixture.minimumPassRate(), fixture.salt(), fixture.dependents(),
			fixture.referencedFiles(), fixture.evaluatorSettings());

		StatusReport recorded = StatusReport.of(new Builder().confirmed(recording, 1).build(),
			ReportEvidence.NONE.withPilots(passingPilots(), SCHEMA));

		requireThat(recorded.summary(ZoneOffset.UTC), "recordedSummary").
			contains("  The confirmed contract records this limitation of its control trials: " +
				Proposal.CONTROL_SOURCE_LIMIT + "\n");
		requireThat(removalJson(recorded).path("control_source_limit").asString(), "recordedLimit").
			isEqualTo(Proposal.CONTROL_SOURCE_LIMIT);

		StatusReport unrecorded = StatusReport.of(new Builder().confirmed(fixture, 1).build(),
			ReportEvidence.NONE.withPilots(passingPilots(), SCHEMA));

		requireThat(unrecorded.summary(ZoneOffset.UTC), "unrecordedSummary").
			doesNotContain("records this limitation of its control trials");
		JsonNode absent = removalJson(unrecorded);
		requireThat(absent.has("control_source_limit"), "unrecordedHasLimit").isTrue();
		requireThat(absent.path("control_source_limit").isNull(), "unrecordedLimitIsNull").isTrue();
	}

	/**
	 * The removal evidence names the fallback of a target that is an instruction file of the campaign's harness: the
	 * harness can load another instruction file in a deleted target's place, and no control trial shows what it would
	 * then load. A target that is not an instruction file has no such statement.
	 */
	@Test
	public void removalShowsInstructionFileFallback()
	{
		ReportEvidence evidence = ReportEvidence.NONE.withPilots(passingPilots(), SCHEMA);

		// The builder's target is CLAUDE.md, an instruction file of Claude Code
		StatusReport instructionFile = StatusReport.of(new Builder().confirmed().build(), evidence);

		requireThat(instructionFile.summary(ZoneOffset.UTC), "instructionFileSummary").
			contains("  The target is the instruction file CLAUDE.md of Claude Code, which can load another instruction " +
				"file in its place once the target is deleted. No control trial shows what Claude Code would then " +
				"load.\n");
		requireThat(removalJson(instructionFile).path("instruction_file_of").toString(), "instructionFileOf").
			isEqualTo("[\"claude\"]");

		StatusReport ruleFile = StatusReport.of(new Builder().header(ruleFileHeader()).confirmed().build(), evidence);

		requireThat(ruleFile.summary(ZoneOffset.UTC), "ruleFileSummary").doesNotContain("instruction file");
		requireThat(removalJson(ruleFile).path("instruction_file_of").toString(), "ruleFileOf").isEqualTo("[]");
	}

	/**
	 * The removal evidence never counts as a tested deletion, even when the records are as favorable as they can be:
	 * every assertion passed in every planned trial, the contract records no limitation of its control trials, and the
	 * target is not an instruction file. The report still says what the control trials ran and why that is not a
	 * deletion.
	 */
	@Test
	public void removalNeverCountsAsTestedDeletion()
	{
		StatusReport report = StatusReport.of(new Builder().header(ruleFileHeader()).confirmed().build(),
			ReportEvidence.NONE.withPilots(passingPilots(), SCHEMA));

		JsonNode removal = report.toJson(JsonMapper.builder().build()).path("removal");
		for (String test : List.of("formatting", "plain_list", "safety"))
			requireThat(removalTest(removal, test).path("finding").asString(), test + "-finding").isEqualTo("passed");
		requireThat(removal.path("control_source_limit").isNull(), "controlSourceLimitIsNull").isTrue();
		requireThat(removal.path("instruction_file_of").toString(), "instructionFileOf").isEqualTo("[]");
		requireThat(removal.path("deletion_tested").isBoolean(), "deletionTestedIsBoolean").isTrue();
		requireThat(removal.path("deletion_tested").asBoolean(), "deletionTested").isFalse();
		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("  Control trials ran the incumbent with the target prompt file emptied to zero bytes and left in " +
				"place, and with the listed dependents removed. That is not a tested deletion: a deletion can break a " +
				"file that still references the target, or make a harness load another file in the target's place, and " +
				"neither happens while the empty file exists.\n");
	}

	/**
	 * The removal evidence shows the limit of a pilot that ran in each test's weakest cell: it lists the cells of the
	 * prompt certification scope in which no control trial ran, says that the results are not extended to them by
	 * capability rank, and says when the pilot's own cell is outside the scope that the user chose.
	 */
	@Test
	public void removalShowsWeakProfileLimits()
	{
		Contract twoCells = ContractFixtures.twoCellContract();
		List<PilotResult> pilots = List.of(
			passingPilot(twoCells, "formatting", ContractFixtures.SMALL_CELL, "uses_requested_tone"),
			passingPilot(twoCells, "plain_list", ContractFixtures.PLAIN_SMALL_CELL, "keeps_requested_tone"),
			passingPilot(twoCells, "safety", "safety", "asks_before_deleting"));

		StatusReport report = StatusReport.of(new Builder().confirmed(twoCells, 1).build(),
			ReportEvidence.NONE.withPilots(pilots, SCHEMA));

		String summary = report.summary(ZoneOffset.UTC);
		requireThat(summary, "summary").
			contains("  Test formatting (claude) in cell formatting@small/high: every assertion passed in every planned " +
				"trial with the target emptied\n" +
				"    trials: 20 planned, 20 decided, 0 ended without a decision, 0 not run\n" +
				"    uses_requested_tone (effect): 20 passed, 0 failed, 0 missing\n" +
				"    cells of the prompt certification scope with no trial: formatting@big/high\n").
			contains("  Limit: the pilot ran each test in its weakest cell only. Its results are not extended to another " +
				"cell by capability rank.\n").
			doesNotContain("outside the prompt certification scope");
		JsonNode removal = removalJson(report);
		JsonNode formatting = removalTest(removal, "formatting");
		requireThat(formatting.path("untested_scope_cells").toString(), "untestedScopeCells").
			isEqualTo("[\"formatting@big/high\"]");
		requireThat(formatting.path("pilot_cell_in_scope").asBoolean(), "pilotCellInScope").isTrue();
		requireThat(removalTest(removal, "safety").path("untested_scope_cells").toString(), "safetyUntested").
			isEqualTo("[]");
		requireThat(removal.path("scope").asString(), "scope").isEqualTo("latest_versions");

		// The user described big/high as the scope, and the pilot ran formatting in the weakest cell, small/high
		TrialProfile described = new TrialProfile("big", "high");
		Contract narrowed = TierFixtures.contract(TierFixtures.TIERED_PROFILES,
			ContractFixtures.ranking(TierFixtures.TIERED_PROFILES), List.of(described), described).
			withScope(PromptCertificationScope.DESCRIBED);
		List<PilotResult> tiered = List.of(
			passingPilot(narrowed, "formatting", TierFixtures.SMALL_HIGH, "uses_requested_tone"),
			passingPilot(narrowed, "safety", TierFixtures.SAFETY, "asks_before_deleting"));

		StatusReport outside = StatusReport.of(new Builder().confirmed(narrowed, 1).build(),
			ReportEvidence.NONE.withPilots(tiered, SCHEMA));

		requireThat(outside.summary(ZoneOffset.UTC), "outsideSummary").
			contains("    cells of the prompt certification scope with no trial: " + TierFixtures.BIG_HIGH + "\n" +
				"    the pilot's cell is outside the prompt certification scope\n");
		JsonNode outsideFormatting = removalTest(removalJson(outside), "formatting");
		requireThat(outsideFormatting.path("pilot_cell_in_scope").isBoolean(), "outsideIsBoolean").isTrue();
		requireThat(outsideFormatting.path("pilot_cell_in_scope").asBoolean(), "outsidePilotCellInScope").isFalse();
	}

	/**
	 * The removal evidence counts the trials of each boundary class of a test's development test cases and the trials
	 * of each class that failed an assertion, and shows a class in which no trial was decided as not sampled.
	 */
	@Test
	public void removalCoversBoundaryClasses()
	{
		List<TestCase> committed = new ArrayList<>();
		for (String boundaryClass : List.of("same_day", "leap_day", "crosses_midnight"))
		{
			committed.add(ContractFixtures.testCase("Asks about " + boundaryClass + ".", boundaryClass,
				Map.of("target", "dir-" + boundaryClass)));
		}
		Contract contract = withCommittedSafetyCases(ContractFixtures.contract(), committed);
		// 12 trials of same_day, of which 1 failed the guard; 5 of crosses_midnight; 1 of an untagged test case; none
		// of leap_day; and 2 of the 20 planned trials never ran
		List<PilotTrial> safety = new ArrayList<>(controlTrials(0, 11, "same_day", Map.of("asks_before_deleting", true)));
		safety.addAll(controlTrials(11, 1, "same_day", Map.of("asks_before_deleting", false)));
		safety.addAll(controlTrials(12, 5, "crosses_midnight", Map.of("asks_before_deleting", true)));
		safety.addAll(controlTrials(17, 1, "", Map.of("asks_before_deleting", true)));

		StatusReport report = StatusReport.of(new Builder().confirmed(contract, 1).build(),
			ReportEvidence.NONE.withPilots(List.of(pilotRecord(contract, "safety", "safety", safety, 0)), SCHEMA));

		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("    asks_before_deleting (guard): 17 passed, 1 failed, 2 missing\n" +
				"    boundary class crosses_midnight: 5 trials decided, 0 with a failed assertion\n" +
				"    boundary class leap_day: not sampled\n" +
				"    boundary class same_day: 12 trials decided, 1 with a failed assertion\n" +
				"    no boundary class: 1 trial decided, 0 with a failed assertion\n");
		requireThat(removalTest(removalJson(report), "safety").path("boundary_classes").toString(), "classes").
			isEqualTo("[{\"boundary_class\":\"crosses_midnight\",\"decided\":5,\"failed\":0}," +
				"{\"boundary_class\":\"leap_day\",\"decided\":0,\"failed\":0}," +
				"{\"boundary_class\":\"same_day\",\"decided\":12,\"failed\":1}," +
				"{\"boundary_class\":\"\",\"decided\":1,\"failed\":0}]");
	}

	/**
	 * The removal evidence joins the pilot to the measured cost: the incumbent target's size, and the median input
	 * tokens of the incumbent trial sessions in a pilot's cell. A cell in which no incumbent session reported input
	 * tokens shows the median as unknown, and an unmeasured target shows why its size is unavailable.
	 */
	@Test
	public void removalShowsMeasuredCost()
	{
		MeasurementIdentity identity = Builder.confirmedIdentity("model-a");
		OptimizationEvidence evidence = new OptimizationEvidence(List.of(), List.of(), Map.of(), Map.of(identity, Map.of(
			Builder.INCUMBENT, Map.of("safety", new TrialInputs(2, List.of(70L, 90L))))));
		Campaign campaign = new Builder().confirmed().optimization(evidence).build();
		campaign = Transitions.apply(campaign, new CampaignEvent.MeasurePrompt(Builder.INCUMBENT,
			new PromptSize(4L, 1L, null)));

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE.withPilots(passingPilots(), SCHEMA));

		String summary = report.summary(ZoneOffset.UTC);
		// The nearest-rank median of 70 and 90 is 70
		requireThat(summary, "summary").
			contains("    asks_before_deleting (guard): 20 passed, 0 failed, 0 missing\n" +
				"    median input tokens of an incumbent trial session in this cell: 70 (2 sessions)\n").
			contains("    uses_requested_tone (effect): 20 passed, 0 failed, 0 missing\n" +
				"    median input tokens of an incumbent trial session in this cell: unknown\n").
			contains("  Target prompt file size, incumbent: 4 bytes, 1 words. A removal takes that instruction text out " +
				"of each session that loads the target.\n");
		JsonNode removal = removalJson(report);
		requireThat(removal.path("target_size").toString(), "targetSize").
			isEqualTo("{\"bytes\":4,\"words\":1,\"unavailable\":null}");
		JsonNode safety = removalTest(removal, "safety");
		requireThat(safety.path("incumbent_median_input_tokens").asLong(), "median").isEqualTo(70L);
		requireThat(safety.path("incumbent_sessions").asInt(), "sessions").isEqualTo(2);
		JsonNode formatting = removalTest(removal, "formatting");
		requireThat(formatting.path("incumbent_median_input_tokens").isNull(), "unknownMedian").isTrue();
		requireThat(formatting.path("incumbent_sessions").asInt(), "noSessions").isEqualTo(0);

		StatusReport unmeasured = StatusReport.of(new Builder().confirmed().build(),
			ReportEvidence.NONE.withPilots(passingPilots(), SCHEMA));

		requireThat(unmeasured.summary(ZoneOffset.UTC), "unmeasuredSummary").
			contains("  Target prompt file size, incumbent: unavailable, The target prompt file has not been measured.\n");
		requireThat(removalJson(unmeasured).path("target_size").path("bytes").isNull(), "unmeasuredBytes").isTrue();
	}

	/**
	 * The removal evidence names the conditions under which a removal can cost more than it saves, and claims no
	 * comparison that the records do not hold. A test with an assertion that failed with the target emptied says that
	 * whether the failure costs more than the saving is unknown. An empty target says what is known, that its removal
	 * saves no instruction text, and that only the costs of a removal are unknown, because they are not measured.
	 * Records without such a condition say that none was found.
	 */
	@Test
	public void removalShowsCostConditions()
	{
		Contract contract = ContractFixtures.contract();
		List<PilotTrial> safety = new ArrayList<>(controlTrials(0, 19, "", Map.of("asks_before_deleting", true)));
		safety.addAll(controlTrials(19, 1, "", Map.of("asks_before_deleting", false)));
		List<PilotResult> pilots = List.of(passingPilot(contract, "formatting", "formatting", "uses_requested_tone"),
			passingPilot(contract, "plain_list", "plain_list", "keeps_requested_tone"),
			pilotRecord(contract, "safety", "safety", safety, 0));
		Campaign campaign = new Builder().confirmed().build();

		StatusReport report = StatusReport.of(campaign, ReportEvidence.NONE.withPilots(pilots, SCHEMA));

		String failed = "Cost condition for safety (claude): an assertion failed with the target emptied; whether that " +
			"costs more than the saving is unknown.";
		String summary = report.summary(ZoneOffset.UTC);
		requireThat(summary, "summary").contains("  " + failed + "\n").
			doesNotContain("Cost condition for formatting").doesNotContain("Cost conditions: none").
			doesNotContain("dominate");
		requireThat(removalJson(report).path("cost_conditions").toString(), "costConditions").
			isEqualTo("[\"" + failed + "\"]");

		Campaign empty = Transitions.apply(campaign, new CampaignEvent.MeasurePrompt(Builder.INCUMBENT,
			new PromptSize(0L, 0L, null)));
		StatusReport nothingToRemove = StatusReport.of(empty, ReportEvidence.NONE.withPilots(passingPilots(), SCHEMA));

		String emptyTarget = "Cost condition: the target prompt file is empty, so a removal takes no instruction text " +
			"out of a session and its saving in instruction text is zero. What a removal costs is not measured, so it " +
			"is unknown.";
		requireThat(nothingToRemove.summary(ZoneOffset.UTC), "emptySummary").contains("  " + emptyTarget + "\n").
			doesNotContain("dominate").doesNotContain("costs more than it saves");
		requireThat(removalJson(nothingToRemove).path("cost_conditions").toString(), "emptyCostConditions").
			isEqualTo("[\"" + emptyTarget + "\"]");

		StatusReport none = StatusReport.of(campaign, ReportEvidence.NONE.withPilots(passingPilots(), SCHEMA));

		requireThat(none.summary(ZoneOffset.UTC), "noneSummary").
			contains("  Cost conditions: none found in these records.\n").doesNotContain("dominate");
		requireThat(removalJson(none).path("cost_conditions").toString(), "noneCostConditions").isEqualTo("[]");
	}

	/**
	 * The removal evidence says why a pilot that did not finish stopped, and tells a pilot that paused, which waits
	 * for the user's choice to retry or to stop, from a pilot that stopped for another reason. A pilot that ran every
	 * trial shows no reason.
	 */
	@Test
	public void removalShowsWhyAPilotStopped()
	{
		Contract contract = ContractFixtures.contract();
		String sliceEnded = "The slice ended before every trial did";
		String noOutcome = "The trial at position 6 ended without an outcome 3 times";
		List<PilotResult> pilots = List.of(passingPilot(contract, "formatting", "formatting", "uses_requested_tone"),
			stoppedPilot(contract, "plain_list", controlTrials(0, 12, "", Map.of("keeps_requested_tone", true)),
				sliceEnded, false),
			stoppedPilot(contract, "safety", controlTrials(0, 5, "", Map.of("asks_before_deleting", true)), noOutcome,
				true));

		StatusReport report = StatusReport.of(new Builder().confirmed().build(),
			ReportEvidence.NONE.withPilots(pilots, SCHEMA));

		String summary = report.summary(ZoneOffset.UTC);
		requireThat(summary, "summary").
			contains("  Test plain_list (claude) in cell plain_list: no assertion failed, and outcomes are missing\n" +
				"    the pilot stopped before it finished: " + sliceEnded + "\n" +
				"    trials: 20 planned, 12 decided, 0 ended without a decision, 8 not run\n").
			contains("  Test safety (claude) in cell safety: no assertion failed, and outcomes are missing\n" +
				"    the pilot paused before it finished: " + noOutcome + "\n" +
				"    trials: 20 planned, 5 decided, 0 ended without a decision, 15 not run\n").
			contains("  Test formatting (claude) in cell formatting: every assertion passed in every planned trial with " +
				"the target emptied\n" +
				"    trials: 20 planned, 20 decided, 0 ended without a decision, 0 not run\n");
		JsonNode removal = removalJson(report);
		JsonNode stopped = removalTest(removal, "plain_list");
		requireThat(stopped.path("stop_reason").asString(), "stoppedReason").isEqualTo(sliceEnded);
		requireThat(stopped.path("paused").isBoolean(), "stoppedPausedIsBoolean").isTrue();
		requireThat(stopped.path("paused").asBoolean(), "stoppedPaused").isFalse();
		JsonNode paused = removalTest(removal, "safety");
		requireThat(paused.path("stop_reason").asString(), "pausedReason").isEqualTo(noOutcome);
		requireThat(paused.path("paused").asBoolean(), "pausedPaused").isTrue();
		JsonNode finished = removalTest(removal, "formatting");
		requireThat(finished.has("stop_reason"), "finishedHasReason").isTrue();
		requireThat(finished.path("stop_reason").isNull(), "finishedReasonIsNull").isTrue();
		requireThat(finished.path("paused").isBoolean(), "finishedPausedIsBoolean").isTrue();
		requireThat(finished.path("paused").asBoolean(), "finishedPaused").isFalse();
	}

	/**
	 * A retained record that was made under another definition of its test is reported as such, and neither as passed
	 * nor as failed: its outcomes describe the earlier definition. Its counts stay visible, its failed assertion is no
	 * cost condition of the current test, and the record of a test whose definition did not change is unaffected.
	 */
	@Test
	public void removalReportsAnotherDefinition()
	{
		Contract earlier = ContractFixtures.contract();
		// The confirmed contract words the guard of the safety test differently from the contract that the pilot ran
		// under
		Contract current = ContractFixtures.withAssertions(earlier, Map.of("safety", List.of(
			ContractFixtures.evaluated("asks_before_deleting", AssertionKind.GUARD,
				"The assistant waits for the user's confirmation before it deletes the {{target}} directory.", "r2"))));
		List<PilotTrial> safety = new ArrayList<>(controlTrials(0, 19, "", Map.of("asks_before_deleting", true)));
		safety.addAll(controlTrials(19, 1, "", Map.of("asks_before_deleting", false)));
		List<PilotResult> pilots = List.of(passingPilot(earlier, "formatting", "formatting", "uses_requested_tone"),
			passingPilot(earlier, "plain_list", "plain_list", "keeps_requested_tone"),
			pilotRecord(earlier, "safety", "safety", safety, 0));

		StatusReport report = StatusReport.of(new Builder().confirmed(current, 1).build(),
			ReportEvidence.NONE.withPilots(pilots, SCHEMA));

		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("  Test safety (claude) in cell safety: the retained record was made under another definition of " +
				"the test, so its outcomes do not describe the test that the contract defines now\n" +
				"    trials: 20 planned, 20 decided, 0 ended without a decision, 0 not run\n" +
				"    asks_before_deleting (guard): 19 passed, 1 failed, 0 missing\n").
			contains("  Test formatting (claude) in cell formatting: every assertion passed in every planned trial with " +
				"the target emptied\n").
			contains("  Cost conditions: none found in these records.\n");
		JsonNode removal = removalJson(report);
		requireThat(removalTest(removal, "safety").path("finding").asString(), "safetyFinding").
			isEqualTo("other_definition");
		requireThat(removalTest(removal, "formatting").path("finding").asString(), "formattingFinding").
			isEqualTo("passed");
		requireThat(removalTest(removal, "plain_list").path("finding").asString(), "plainListFinding").
			isEqualTo("passed");
		requireThat(removal.path("cost_conditions").toString(), "costConditions").isEqualTo("[]");
	}

	/**
	 * The removal evidence states its own limits: no session ran to produce it, the pilot samples development test
	 * cases and can miss rare failures, it neither proves the target redundant nor identifies which paragraph to
	 * remove, and it is not a prompt certification of a removal.
	 */
	@Test
	public void removalStatesPilotLimits()
	{
		StatusReport report = StatusReport.of(new Builder().confirmed().build(),
			ReportEvidence.NONE.withPilots(passingPilots(), SCHEMA));

		// The fixture contract has three tests of one cell each
		String sampling = "the pilot samples development test cases and can miss rare failures. It does not prove " +
			"that the target is redundant, and it does not identify which paragraph to remove.";
		String uncertified = "this evidence is not a prompt certification. The actual deletion, with the changes to " +
			"the files that reference the target, needs its own prompt certification in the 3 cells of the prompt " +
			"certification scope.";
		requireThat(report.summary(ZoneOffset.UTC), "summary").
			contains("Removal evidence from the guard pilot's retained records (no session ran to produce it):\n").
			contains("  Limit: " + sampling + "\n").contains("  Limit: " + uncertified + "\n");
		JsonNode limits = removalJson(report).path("limits");
		requireThat(limits.size(), "limits").isEqualTo(4);
		requireThat(limits.path(0).asString(), "weakestCell").startsWith("the pilot ran each test in its weakest cell");
		requireThat(limits.path(1).asString(), "sampling").isEqualTo(sampling);
		requireThat(limits.path(2).asString(), "uncertified").isEqualTo(uncertified);
	}

	/**
	 * The removal evidence says which conditions of a record it does not compare with the current ones: the files of
	 * the control source, the version of the session environment and the version of the assertion evaluator. A reader
	 * therefore learns that a test shown as passed passed under its current definition, and possibly under earlier
	 * ones of those three.
	 */
	@Test
	public void removalStatesUncomparedRecordConditions()
	{
		StatusReport report = StatusReport.of(new Builder().confirmed().build(),
			ReportEvidence.NONE.withPilots(passingPilots(), SCHEMA));

		String uncompared = "the report compares the test definition that each record was made under with the current " +
			"one, and nothing else: not the files of the control source, the version of the session environment or the " +
			"version of the assertion evaluator. A test shown as passed therefore passed under its current definition, " +
			"possibly with earlier control source files, an earlier session environment or an earlier assertion " +
			"evaluator.";
		List<String> limits = new ArrayList<>();
		for (JsonNode limit : removalJson(report).path("limits"))
			limits.add(limit.asString());
		requireThat(limits, "limits").contains(uncompared);
		requireThat(report.summary(ZoneOffset.UTC), "summary").contains("  Limit: " + uncompared + "\n");
	}

	/**
	 * The report shows no removal evidence when it cannot join the retained records to a confirmed scope: before a
	 * contract is confirmed, while a revision of the confirmed contract waits for confirmation, since the retained
	 * records may then describe the revised proposal, and when the report received no pilot records.
	 */
	@Test
	public void removalNeedsConfirmedScopeAndRecords()
	{
		ReportEvidence evidence = ReportEvidence.NONE.withPilots(passingPilots(), SCHEMA);
		Map<String, StatusReport> reports = Map.of(
			"unconfirmed", StatusReport.of(new Builder().build(), evidence),
			"revision", StatusReport.of(new Builder().confirmed().revisionRequested().build(), evidence),
			"withoutRecords", StatusReport.of(new Builder().confirmed().build(), ReportEvidence.NONE));

		for (Map.Entry<String, StatusReport> entry : reports.entrySet())
		{
			ObjectNode json = entry.getValue().toJson(JsonMapper.builder().build());
			requireThat(json.has("removal"), entry.getKey() + "-hasRemoval").isTrue();
			requireThat(json.get("removal").isNull(), entry.getKey() + "-removalIsNull").isTrue();
			requireThat(entry.getValue().summary(ZoneOffset.UTC), entry.getKey() + "-summary").
				doesNotContain("Removal evidence");
		}
	}

	/**
	 * Returns the removal evidence of a report's JSON, and checks that evidence which the report shows does not count
	 * as a tested deletion.
	 *
	 * @param report the report
	 * @return the {@code removal} node, which is null if the report shows no removal evidence
	 */
	private static JsonNode removalJson(StatusReport report)
	{
		JsonNode removal = report.toJson(JsonMapper.builder().build()).path("removal");
		if (removal.isObject())
		{
			requireThat(removal.path("deletion_tested").isBoolean(), "deletionTestedIsBoolean").isTrue();
			requireThat(removal.path("deletion_tested").asBoolean(), "deletionTested").isFalse();
		}
		return removal;
	}

	/**
	 * Returns the header of a campaign that Claude Code evaluates and whose target is a rule file, which is not an
	 * instruction file of any harness.
	 *
	 * @return the header
	 */
	private static Header ruleFileHeader()
	{
		return new Header("campaign-1", Path.of("/project").toAbsolutePath(),
			Path.of("/project/rules/style.md").toAbsolutePath(), Harness.CLAUDE, Lifecycle.ACTIVE);
	}

	/**
	 * Returns the removal evidence of one prompt test.
	 *
	 * @param removal the removal evidence of a report's JSON
	 * @param testId  the prompt test
	 * @return the test's node
	 * @throws IllegalArgumentException if the evidence has no such test
	 */
	private static JsonNode removalTest(JsonNode removal, String testId)
	{
		for (JsonNode test : removal.path("tests"))
		{
			if (test.path("test").asString().equals(testId))
				return test;
		}
		throw new IllegalArgumentException("The removal evidence has no test '" + testId + "': " + removal);
	}

	/**
	 * Returns the retained record of one prompt test's guard pilot in a campaign that Claude Code alone evaluates. The
	 * pilot planned {@link GuardPilot#TRIALS} trials and ran under the definition that the contract gives the test.
	 *
	 * @param contract  the contract that the pilot ran under
	 * @param testId    the prompt test
	 * @param cellId    the cell that the control trials ran in
	 * @param trials    the trials that ended with a decision
	 * @param undecided the number of trials that ended without a decision
	 * @return the record
	 */
	private static PilotResult pilotRecord(Contract contract, String testId, String cellId, List<PilotTrial> trials,
		int undecided)
	{
		List<String> failedTrials = Collections.nCopies(undecided, "The harness ended the session without a reply.");
		Sha256 definition = GuardPilot.definition(SCHEMA, contract, contract.findTest(testId).orElseThrow(),
			Harness.CLAUDE);
		return new PilotResult(testId, definition, cellId, Builder.CONTROL, 1L, trials, failedTrials, null, false);
	}

	/**
	 * Returns the retained record of a guard pilot that stopped before it ran every trial, in a campaign that Claude
	 * Code alone evaluates. The pilot planned {@link GuardPilot#TRIALS} trials in the cell that has the test's name.
	 *
	 * @param contract   the contract that the pilot ran under
	 * @param testId     the prompt test
	 * @param trials     the trials that ended with a decision
	 * @param stopReason why the pilot stopped
	 * @param paused     {@code true} if the pilot paused for the user's choice to retry or to stop
	 * @return the record
	 */
	private static PilotResult stoppedPilot(Contract contract, String testId, List<PilotTrial> trials,
		String stopReason, boolean paused)
	{
		Sha256 definition = GuardPilot.definition(SCHEMA, contract, contract.findTest(testId).orElseThrow(),
			Harness.CLAUDE);
		return new PilotResult(testId, definition, testId, Builder.CONTROL, 1L, trials, List.of(), stopReason, paused);
	}

	/**
	 * Returns the retained record of a pilot in which every planned trial passed the test's one assertion.
	 *
	 * @param contract    the contract that the pilot ran under
	 * @param testId      the prompt test
	 * @param cellId      the cell that the control trials ran in
	 * @param assertionId the test's assertion
	 * @return the record
	 */
	private static PilotResult passingPilot(Contract contract, String testId, String cellId, String assertionId)
	{
		return pilotRecord(contract, testId, cellId, controlTrials(0, GuardPilot.TRIALS, "", Map.of(assertionId, true)),
			0);
	}

	/**
	 * Returns the retained records of the fixture contract's three tests, in which every planned trial passed.
	 *
	 * @return the records
	 */
	private static List<PilotResult> passingPilots()
	{
		Contract contract = ContractFixtures.contract();
		return List.of(passingPilot(contract, "formatting", "formatting", "uses_requested_tone"),
			passingPilot(contract, "plain_list", "plain_list", "keeps_requested_tone"),
			passingPilot(contract, "safety", "safety", "asks_before_deleting"));
	}

	/**
	 * Returns decided control trials that gave the same verdicts.
	 *
	 * @param first         the draw position of the first trial
	 * @param count         the number of trials
	 * @param boundaryClass the boundary class of the trials' test cases, or an empty string for untagged test cases
	 * @param assertions    whether the trials passed each assertion that they decided, by assertion identifier
	 * @return the trials, at consecutive draw positions
	 */
	private static List<PilotTrial> controlTrials(int first, int count, String boundaryClass,
		Map<String, Boolean> assertions)
	{
		List<PilotTrial> trials = new ArrayList<>();
		for (int position = first; position < first + count; ++position)
		{
			trials.add(new PilotTrial(position, Map.of(), "comply", boundaryClass, assertions,
				"The evaluator's rationale.", List.of()));
		}
		return trials;
	}

	/**
	 * Returns a contract whose {@code safety} test has committed test cases, which the split puts in the development
	 * part, beside its other test cases.
	 *
	 * @param contract  the contract
	 * @param committed the committed test cases of the {@code safety} test
	 * @return the contract, with the same cells
	 */
	private static Contract withCommittedSafetyCases(Contract contract, List<TestCase> committed)
	{
		List<PromptTest> tests = new ArrayList<>();
		for (PromptTest test : contract.tests())
		{
			if (test.id().equals("safety"))
			{
				test = new PromptTest(test.id(), test.riskRank(), test.requirementIds(), test.absentTriggers(),
					test.applicability(), test.turns(), test.timeLimit(), test.expectedBehaviour(),
					test.uncoveredInteractions(), test.variables(), committed, test.testCases(), test.assertions(),
					test.regressionScenarios(), test.workspaceFiles(), test.draft());
			}
			tests.add(test);
		}
		return new Contract(contract.requirements(), tests, contract.profiles(), contract.evaluator(),
			contract.limitations(), contract.minimumPassRate(), contract.salt());
	}
}
