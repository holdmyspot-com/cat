package com.holdmyspot.cat.common.optimizer.store.test;

import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PluginInfo;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.test.SessionHarnesses;

import com.holdmyspot.cat.common.optimizer.evidence.CommandSummary;
import com.holdmyspot.cat.common.optimizer.campaign.Admission;
import com.holdmyspot.cat.common.optimizer.campaign.AuditEntry;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.test.AuditFixtures;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Minimality;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationEvidence;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.Promotion;
import com.holdmyspot.cat.common.optimizer.campaign.PromotionReplay;
import com.holdmyspot.cat.common.optimizer.campaign.PromptSize;
import com.holdmyspot.cat.common.optimizer.campaign.Round;
import com.holdmyspot.cat.common.optimizer.campaign.StallProgress;
import com.holdmyspot.cat.common.optimizer.campaign.TrialAttemptFailure;
import com.holdmyspot.cat.common.optimizer.campaign.TrialInputs;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.VerdictKey;
import com.holdmyspot.cat.common.optimizer.execution.VerdictRecord;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileDelta;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintRecord;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.execution.LintResult;
import com.holdmyspot.cat.common.optimizer.execution.LintTrial;
import com.holdmyspot.cat.common.optimizer.execution.PilotTrialRecovery;
import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintRepair;
import com.holdmyspot.cat.common.optimizer.lint.LintRevision;
import com.holdmyspot.cat.common.optimizer.lint.LintRole;
import com.holdmyspot.cat.common.optimizer.lint.LintRound;
import com.holdmyspot.cat.common.optimizer.lint.LintState;
import com.holdmyspot.cat.common.optimizer.lint.ProposalRevision;
import com.holdmyspot.cat.common.optimizer.lint.TrialCheckFailure;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.TurnObserver;
import com.holdmyspot.cat.common.optimizer.report.CellReport;
import com.holdmyspot.cat.common.optimizer.report.OptimizationReport;
import com.holdmyspot.cat.common.optimizer.report.ReportEvidence;
import com.holdmyspot.cat.common.optimizer.report.StatusReport;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.DeliveryJournal;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import com.holdmyspot.cat.common.optimizer.store.TrialRecord;
import com.holdmyspot.cat.common.optimizer.store.TrialRecovery;
import com.holdmyspot.cat.common.optimizer.store.WriteStep;
import java.nio.file.attribute.PosixFilePermissions;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.optimizer.campaign.Allocation;
import com.holdmyspot.cat.common.optimizer.campaign.AllocationRule;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFiles;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.CellCounts;
import com.holdmyspot.cat.common.optimizer.campaign.DiagnosticRerun;
import com.holdmyspot.cat.common.optimizer.campaign.Failure;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClass;
import com.holdmyspot.cat.common.optimizer.campaign.LogicalTrial;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClassification;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.TrialState;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.store.TrialSession;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.campaign.Throttle;
import com.holdmyspot.cat.common.optimizer.campaign.ConcurrencyPolicy;
import com.holdmyspot.cat.common.optimizer.campaign.ConcurrencyWindows;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.test.TierFixtures;
import com.holdmyspot.cat.common.optimizer.contract.Generator;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.AddedTestCase;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.FailureGroup;
import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Runs the {@link CampaignStore} contract against {@link FileCampaignStore}, and tests its file layout and crash
 * consistency.
 */
public final class FileCampaignStoreTest extends CampaignStoreContract
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String ID = "campaign-1";
	private static final String SESSION_ID = "6b1f7c1e-5d0a-4c55-9a8e-2f6c0f1d2e3a";
	/**
	 * The number of write steps that one atomic file replacement performs.
	 */
	private static final int STEPS_PER_WRITE = WriteStep.values().length;
	/**
	 * The write step, counted from 1 across {@link #runTrial}, that renames the outcome over the trial record.
	 */
	private static final int OUTCOME_RENAME = 3 * STEPS_PER_WRITE + WriteStep.RENAME.ordinal() + 1;

	/**
	 * Creates the test.
	 */
	public FileCampaignStoreTest()
	{
	}

	/**
	 * A legacy campaign saves its recorded owner as its only harness when the snapshot is next written.
	 *
	 * @throws IOException if the campaign cannot be stored or loaded
	 */
	@Test
	public void upgradesLegacyHarnessScope() throws IOException
	{
		// Requirement: R-L6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-legacy-harness-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign campaign = start();
			store.replaceSnapshot(campaign);
			LogicalTrial trial = trial(1, TrialState.ASSIGNED);
			store.writeAssignment(ID, trial);
			Path record = onlyRecord(campaigns);
			ObjectNode trialDocument = (ObjectNode) JSON.readTree(Files.readString(record, UTF_8));
			trialDocument.put("format_version", 48);
			Files.writeString(record, JSON.writeValueAsString(trialDocument), UTF_8);
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode document = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			document.put("format_version", 48);
			ObjectNode header = (ObjectNode) document.get("header");
			header.put("harness", Harness.CLAUDE.commandName());
			header.remove("evaluation_harnesses");
			ObjectNode contract = (ObjectNode) document.get("lineages").get(0).get("contract");
			contract.set("trial_profiles", contract.get("trial_profiles").get("evaluators").get(0).get("profiles"));
			Files.writeString(snapshot, JSON.writeValueAsString(document), UTF_8);

			FileCampaignStore reopened = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign loaded = reopened.readSnapshot(ID).orElseThrow();
			requireThat(reopened.listHeaders(), "listedHeaders").isEqualTo(List.of(loaded.header()));
			requireThat(loaded.header().evaluationHarnesses(), "harnesses").isEqualTo(Set.of(Harness.CLAUDE));
			requireThat(loaded.contract().findCell("safety").orElseThrow().harness(), "cellHarness").
				isEqualTo(Optional.of(Harness.CLAUDE));
			requireThat(reopened.readRecord(ID, trial.key()).orElseThrow().key(), "savedTrialKey").isEqualTo(trial.key());
			requireThat(onlyRecord(campaigns), "savedTrialPath").isEqualTo(record);
			reopened.replaceSnapshot(loaded);
			JsonNode saved = JSON.readTree(Files.readString(snapshot, UTF_8));
			ArrayNode expected = JSON.createArrayNode().add(Harness.CLAUDE.commandName());
			requireThat(saved.get("header").get("evaluation_harnesses"), "savedHarnesses").isEqualTo(expected);
		}
	}

	/**
	 * A snapshot and a header listing retain the starting harness and the harnesses after a lifecycle change.
	 *
	 * @throws IOException if the campaign cannot be stored or loaded
	 */
	@Test
	public void preservesExplicitHarnessScope() throws IOException
	{
		// Requirement: R-L6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-explicit-harnesses-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Header owner = header(ID);
			Set<Harness> harnesses = EnumSet.allOf(Harness.class);
			Header header = new Header(owner.id(), owner.root(), owner.target(), owner.harness(), owner.lifecycle(),
				owner.goal(), owner.extraPermissions(), harnesses);
			harnesses.clear();
			Header cancelled = header.withLifecycle(Lifecycle.CANCELLED);
			Campaign snapshot = new Builder().header(cancelled).build();
			store.replaceSnapshot(snapshot);

			FileCampaignStore reopened = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Header loaded = reopened.readSnapshot(ID).orElseThrow().header();
			requireThat(loaded.harness(), "owner").isEqualTo(owner.harness());
			requireThat(loaded.lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
			requireThat(loaded.evaluationHarnesses(), "harnesses").isEqualTo(EnumSet.allOf(Harness.class));
			requireThat(reopened.listHeaders(), "listedHeaders").isEqualTo(List.of(loaded));
		}
	}

	/**
	 * A shared campaign reloads each harness's cells from its saved lineage.
	 *
	 * @throws IOException if the campaign cannot be stored or loaded
	 */
	@Test
	public void storesQualifiedHarnessCells() throws IOException
	{
		// Requirement: R-L8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-qualified-cells-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Contract fixture = ContractFixtures.contract();
			TrialProfiles local = fixture.profiles();
			TrialProfiles shared = TrialProfiles.forHarnesses(Map.of(Harness.CLAUDE, local, Harness.CODEX, local));
			Contract contract = new Contract(fixture.requirements(), fixture.tests(), shared, fixture.evaluator(),
				fixture.limitations(), fixture.minimumPassRate(), fixture.salt());
			Header owner = header(ID);
			Header header = new Header(owner.id(), owner.root(), owner.target(), owner.harness(), owner.lifecycle(),
				owner.goal(), owner.extraPermissions(), shared.byHarness().keySet());
			store.replaceSnapshot(new Builder().header(header).confirmed(contract, 1).build());

			FileCampaignStore reopened = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign loaded = reopened.readSnapshot(ID).orElseThrow();
			requireThat(loaded.contract().profiles().byHarness().keySet(), "harnesses").
				isEqualTo(header.evaluationHarnesses());
			for (Harness harness : header.evaluationHarnesses())
			{
				String id = harness.commandName() + ":safety";
				requireThat(loaded.contract().findCell(id).orElseThrow().harness(), "cellHarness").
					isEqualTo(Optional.of(harness));
			}
		}
	}

	/**
	 * The listing of a campaign's trial records holds a trial once, although the trial's recovery state is stored
	 * beside its record.
	 *
	 * @throws IOException if the trial record cannot be stored or loaded
	 */
	@Test
	public void listedRecordsExcludeRecoveryState() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("trial-listing"));
			CampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(start());
			LogicalTrial trial = trial(1, TrialState.ASSIGNED);
			store.writeAssignment(ID, trial);
			store.writeTrialRecovery(ID, new TrialRecovery(trial.key(), 1, UUID.randomUUID(), 0, Map.of(), false));
			store.writeOutcome(ID, complete(trial.key(), Verdict.PASS));

			CampaignStore reopened = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			List<TrialRecord> listed = reopened.listTrialRecords(ID);
			requireThat(listed.size(), "listed").isEqualTo(1);
			requireThat(listed.getFirst().key(), "key").isEqualTo(trial.key());
			requireThat(listed.getFirst().outcome().verdict(), "verdict").isEqualTo(Verdict.PASS);
		}
	}

	/**
	 * The listing of a campaign's trial records refuses a record that is stored under another trial's file name,
	 * instead of reporting one trial twice.
	 *
	 * @throws IOException if the trial record cannot be stored, or when the listing refuses the misplaced record
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*belongs to a different trial.*")
	public void listingRefusesMisplacedTrialRecord() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("trial-listing-misplaced"));
			CampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(start());
			store.writeAssignment(ID, trial(1, TrialState.ASSIGNED));
			Path record = list(heldOutDirectory(campaigns).resolve("trials")).getFirst();
			Files.copy(record, record.resolveSibling("misplaced.json"));

			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).listTrialRecords(ID);
		}
	}

	/**
	 * The original request and first-settled turns survive an independent store reopening and outcome writes.
	 *
	 * @throws IOException if the trial record cannot be stored or loaded
	 */
	@Test
	public void trialRecoverySurvivesStoreRestart() throws IOException
	{
		// Requirement: R-I12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("trial-recovery"));
			CampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(start());
			LogicalTrial trial = trial(1, TrialState.ASSIGNED);
			store.writeAssignment(ID, trial);
			TrialKey key = trial.key();
			requireThat(store.readTrialRecovery(ID, key, 1).isEmpty(), "legacyAssignmentHasRecovery").isTrue();

			UUID requestId = UUID.randomUUID();
			TrialRecovery launch = new TrialRecovery(key, 1, requestId, 0, Map.of(), false);
			store.writeTrialRecovery(ID, launch);
			CampaignStore reopened = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			requireThat(reopened.readTrialRecovery(ID, key, 1).orElseThrow(), "reopenedLaunch").isEqualTo(launch);

			reopened.writeTrialRecovery(ID, new TrialRecovery(key, 1, requestId, 1, Map.of("formatting", 1), false));
			TrialRecovery ended = new TrialRecovery(key, 1, requestId, 2, Map.of("formatting", 1, "safety", 2), true);
			reopened.writeTrialRecovery(ID, ended);
			reopened.writeTrialRecovery(ID, ended);
			Instant started = Instant.parse("2026-10-01T12:00:00Z");
			reopened.writeTrialSession(ID, key, new TrialSession(started, started.plusSeconds(40), 1,
				new Throttle(started, 1, 0, 1), List.of(), null, CommandSummary.UNKNOWN, null));
			reopened.writeOutcome(ID, complete(key, Verdict.PASS));

			CampaignStore restarted = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			requireThat(restarted.readTrialRecovery(ID, key, 1).orElseThrow(), "reopenedObserver").isEqualTo(ended);
			requireThat(restarted.listTrialRecoveries(ID), "campaignRecoveries").isEqualTo(List.of(ended));
		}
	}

	/**
	 * A discarded measurement and a rate-limited session each make the previous launch ineligible for resumption.
	 *
	 * @throws IOException if the trial record cannot be stored or loaded
	 */
	@Test
	public void rerunsUseNewLaunchOrdinals() throws IOException
	{
		// Requirement: R-I12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("trial-recovery-retry"));
			CampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign start = start();
			Instant now = Instant.parse("2026-10-01T12:00:00Z");
			Campaign assigned = Transitions.apply(start, new CampaignEvent.Assign(new Admission.Assign(
				Purpose.DEVELOPMENT, start.development().series(), start.development().working().snapshot(), "safety",
				null, new Allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND, start.evidenceRevision(), now))));
			LogicalTrial trial = assigned.trials().getFirst();
			TrialKey key = trial.key();
			store.writeAssignment(ID, trial);
			Campaign running = Transitions.apply(assigned, new CampaignEvent.Start(key));
			store.replaceSnapshot(running);
			int first = TrialRecovery.attemptOrdinal(trial);
			TrialRecovery original = new TrialRecovery(key, first, UUID.randomUUID(), 0, Map.of(), false);
			store.writeTrialRecovery(ID, original);

			Campaign mismatch = Transitions.apply(running, new CampaignEvent.Complete(key, Verdict.PASS, "Passed",
				List.of(), null, Builder.confirmedIdentity("model-b"), null, List.of(), Builder.FILES));
			LogicalTrial retry = mismatch.trials().getFirst();
			int second = TrialRecovery.attemptOrdinal(retry);
			requireThat(second, "attemptAfterMeasurementMismatch").isEqualTo(2);
			requireThat(store.readTrialRecovery(ID, key, second).isEmpty(), "recoveryForRetryAbsent").isTrue();
			store.writeAssignment(ID, retry);
			TrialRecovery replacement = new TrialRecovery(key, second, UUID.randomUUID(), 0, Map.of(), false);
			store.writeTrialRecovery(ID, replacement);

			Campaign retryRunning = Transitions.apply(mismatch, new CampaignEvent.Start(key));
			Campaign rateLimited = Transitions.apply(retryRunning,
				new CampaignEvent.Fail(key, TrialAttemptFailure.RATE_LIMITED, "Rate limited", now.plusSeconds(1)));
			LogicalTrial next = rateLimited.trials().getFirst();
			CampaignStore reopened = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			int third = TrialRecovery.attemptOrdinal(next);
			requireThat(third, "attemptAfterRateLimit").isEqualTo(3);
			requireThat(reopened.readTrialRecovery(ID, key, first).isEmpty(), "supersededRecoveryAbsent").isTrue();
			requireThat(reopened.readTrialRecovery(ID, key, third).isEmpty(), "newRecoveryAbsent").isTrue();
			requireThat(reopened.listTrialRecoveries(ID), "recordedRequestForCleanup").isEqualTo(List.of(replacement));
		}
	}

	/**
	 * An existing attempt keeps its original request when a different request is written for that attempt.
	 *
	 * @throws IOException if the trial record cannot be stored
	 */
	@Test(expectedExceptions = IllegalStateException.class, expectedExceptionsMessageRegExp = ".*original request.*")
	public void trialAttemptKeepsOriginalRequest() throws IOException
	{
		// Requirement: R-I12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("trial-recovery-owner"));
			CampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			TrialKey key = trial(1, TrialState.ASSIGNED).key();
			store.writeTrialRecovery(ID, new TrialRecovery(key, 1, UUID.randomUUID(), 0, Map.of(), false));
			store.writeTrialRecovery(ID, new TrialRecovery(key, 1, UUID.randomUUID(), 0, Map.of(), false));
		}
	}

	/**
	 * A later observer decision cannot change an assertion's first-settled turn.
	 *
	 * @throws IOException if the trial record cannot be stored
	 */
	@Test(expectedExceptions = IllegalStateException.class,
		expectedExceptionsMessageRegExp = ".*change a recorded assertion settlement.*")
	public void trialKeepsFirstSettlementTurn() throws IOException
	{
		// Requirement: R-I12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("trial-recovery-settlement"));
			CampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			TrialKey key = trial(1, TrialState.ASSIGNED).key();
			UUID requestId = UUID.randomUUID();
			store.writeTrialRecovery(ID, new TrialRecovery(key, 1, requestId, 0, Map.of(), false));
			store.writeTrialRecovery(ID, new TrialRecovery(key, 1, requestId, 1, Map.of("formatting", 1), false));
			store.writeTrialRecovery(ID, new TrialRecovery(key, 1, requestId, 2, Map.of("formatting", 2), false));
		}
	}

	/**
	 * Stored identities without session observations report comparisons and size measurements.
	 *
	 * @throws IOException if the fixture cannot be stored or loaded
	 */
	// Requirement: R-M4, R-P1, R-E18
	@Test
	public void sparseIdentityReportsComparisons() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("sparse-status"));
			Map<MeasurementCondition, String> values = new EnumMap<>(Builder.confirmedIdentity("model-a").values());
			for (MeasurementCondition condition : List.of(MeasurementCondition.EVALUATOR, MeasurementCondition.MODEL,
				MeasurementCondition.REASONING))
				values.remove(condition);
			MeasurementIdentity sparse = new MeasurementIdentity(values);
			OptimizationEvidence evidence = new OptimizationEvidence(List.of(), List.of(), Map.of(), Map.of(
				sparse, Map.of(Builder.snapshot("candidate-1"), Map.of("safety", new TrialInputs(2, List.of(30L, 50L))),
					Builder.INCUMBENT, Map.of("safety", new TrialInputs(2, List.of(70L, 90L))))));
			Campaign campaign = new Builder().confirmed().working(1).identity(sparse).readyBaseline().
				development("safety", 2, 0).optimization(evidence).build();
			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).replaceSnapshot(campaign);
			JsonNode fixture = JSON.readTree(Files.readString(heldOutDirectory(campaigns).resolve("campaign.json"), UTF_8));
			requireThat(fixture.path("identity").path("cells").size(), "cells").isEqualTo(0);
			requireThat(fixture.path("identity").path("conditions").has("evaluator"), "evaluator").isFalse();
			requireThat(fixture.path("baseline").path("identity"), "baselineIdentity").isEqualTo(fixture.path("identity"));

			StatusReport report = StatusReport.of(new FileCampaignStore(campaigns, JSON,
				Yielding.fileReplacer()).load(ID).orElseThrow(),
				ReportEvidence.NONE);
			CellReport cell = report.cells().stream().filter(item -> item.cell().equals("safety")).
				findFirst().orElseThrow();
			requireThat(cell.improvement().unavailable(), "improvement").isNull();
			OptimizationReport.InputComparison inputs = report.optimization().inputs().stream().
				filter(item -> item.cell().equals("safety")).
				findFirst().orElseThrow();
			requireThat(inputs.workingMedian(), "workingMedian").isEqualTo(30L);
			requireThat(inputs.incumbentMedian(), "incumbentMedian").isEqualTo(70L);
			requireThat(inputs.unavailable(), "unavailable").isNull();
			requireThat(report.summary(ZoneOffset.UTC).contains("INDETERMINATE"), "enumReason").isFalse();
			requireThat(report.toJson(JSON).path("trial_input_tokens").get(2).path("unavailable").isNull(),
				"jsonReason").isTrue();
		}
	}

	/**
	 * A campaign file written while CAT still recorded the trial model's provider loads without it: the provider is
	 * dropped from the identities and from the changed conditions of a pending decision, and a pending decision whose
	 * only change was the provider is dropped.
	 *
	 * @throws IOException if the fixture cannot be stored or loaded
	 */
	@Test
	public void loadsCampaignWithRetiredModelProvider() throws IOException
	{
		// Requirement: R-M7
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("retired-provider"));
			MeasurementIdentity observed = new MeasurementIdentity(Map.of(MeasurementCondition.PROVIDER, "codex"),
				Map.of("safety", Map.of(MeasurementCondition.MODEL, "model-b")));
			Campaign campaign = new Builder().confirmed().working(1).readyBaseline().
				pending(new PendingDecision.MeasurementChanged(observed,
					List.of(MeasurementCondition.MODEL, MeasurementCondition.PROVIDER))).
				pending(new PendingDecision.MeasurementChanged(observed, List.of(MeasurementCondition.PROVIDER))).
				pending(new PendingDecision.UnownedChange("CLAUDE.md changed outside CAT")).build();
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign);
			Path file = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(file, UTF_8));
			((ObjectNode) root.get("identity").get("conditions")).put("model_provider", "openai");
			((ObjectNode) root.get("baseline").get("identity").get("conditions")).put("model_provider", "openai");
			JsonNode decisions = root.get("pending_decisions");
			((ObjectNode) decisions.get(0).get("observed").get("cells").get("safety")).put("model_provider", "openai");
			((ArrayNode) decisions.get(0).get("changed")).add("model_provider");
			((ArrayNode) decisions.get(1).get("changed")).removeAll().add("model_provider");
			Files.writeString(file, JSON.writeValueAsString(root), UTF_8);

			Campaign loaded = store.load(ID).orElseThrow();

			requireThat(loaded.identity(), "identity").isEqualTo(campaign.identity());
			requireThat(loaded.baseline().identity(), "baselineIdentity").isEqualTo(campaign.baseline().identity());
			requireThat(loaded.pendingDecisions(), "pendingDecisions").isEqualTo(List.of(
				new PendingDecision.MeasurementChanged(observed,
					List.of(MeasurementCondition.MODEL, MeasurementCondition.PROVIDER)),
				new PendingDecision.UnownedChange("CLAUDE.md changed outside CAT")));
		}
	}

	/**
	 * Verifies that a stored contract keeps each evaluated assertion's evidence scope and the evaluator's response
	 * prompt, and that a contract stored before either existed loads without a response prompt and with every evaluated
	 * assertion evaluated as {@code actions}.
	 *
	 * @throws IOException if the fixture cannot be stored or loaded
	 */
	@Test
	public void storesEvidenceScopes() throws IOException
	{
		// Requirement: R-L19
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("evidence-scope"));
			Contract contract = ContractFixtures.withEvidenceScope(ContractFixtures.contract(), EvidenceScope.RESPONSE);
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed(contract, 1).build());

			Contract loaded = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readSnapshot(ID).
				orElseThrow().contract();
			requireThat(loaded.evaluator().responsePrompt(), "responsePrompt").
				isEqualTo(contract.evaluator().responsePrompt());
			requireThat(scopes(loaded), "scopes").isNotEmpty().containsAll(List.of(EvidenceScope.RESPONSE)).
				isEqualTo(scopes(contract));

			Path file = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(file, UTF_8));
			ObjectNode stored = (ObjectNode) root.get("lineages").get(0).get("contract");
			requireThat(((ObjectNode) stored.get("evaluator")).remove("response_prompt"), "storedResponsePrompt").
				isNotNull();
			int removed = 0;
			for (JsonNode test : stored.get("tests"))
			{
				for (JsonNode assertion : test.get("assertions"))
				{
					if (((ObjectNode) assertion).remove("evidence_scope") != null)
						++removed;
				}
			}
			requireThat(removed, "removedScopes").isEqualTo(scopes(contract).size());
			Files.writeString(file, JSON.writeValueAsString(root), UTF_8);

			Contract legacy = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readSnapshot(ID).
				orElseThrow().contract();
			requireThat(legacy.evaluator().responsePrompt(), "legacyResponsePrompt").isNull();
			for (PromptTest test : legacy.tests())
			{
				for (EvaluatedAssertion evaluated : EvaluatedAssertion.ofEvaluable(test, legacy.requirements()))
				{
					requireThat(evaluated.assertion().evidenceScope(), "declaredScope").isNull();
					requireThat(evaluated.scope(), "scope").isEqualTo(EvidenceScope.ACTIONS);
				}
			}
		}
	}

	/**
	 * Verifies that a stored contract keeps each evaluator setting, and that a contract stored before settings existed
	 * loads without any.
	 *
	 * @throws IOException if the fixture cannot be stored or loaded
	 */
	@Test
	public void storesEvaluatorSettings() throws IOException
	{
		// Requirement: R-L25
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("evaluator-settings"));
			AssertionEvaluatorSetting setting = new AssertionEvaluatorSetting(Harness.CLAUDE, "safety",
				"asks_before_deleting", new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium"),
				null);
			Contract contract = ContractFixtures.withEvaluatorSettings(ContractFixtures.contract(), List.of(setting));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed(contract, 1).build());

			Contract loaded = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readSnapshot(ID).
				orElseThrow().contract();
			requireThat(loaded.evaluatorSettings(), "evaluatorSettings").isEqualTo(List.of(setting));

			Path file = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(file, UTF_8));
			ObjectNode stored = (ObjectNode) root.get("lineages").get(0).get("contract");
			requireThat(stored.remove("evaluator_settings"), "storedSettings").isNotNull();
			Files.writeString(file, JSON.writeValueAsString(root), UTF_8);

			Contract legacy = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readSnapshot(ID).
				orElseThrow().contract();
			requireThat(legacy.evaluatorSettings(), "legacySettings").isEmpty();
		}
	}

	/**
	 * Returns the evidence scopes that a contract's declared assertions declare.
	 *
	 * @param contract the contract
	 * @return the declared scopes, in test and assertion order
	 */
	private static List<EvidenceScope> scopes(Contract contract)
	{
		return contract.tests().stream().flatMap(test -> test.assertions().stream()).
			map(mapped -> mapped.assertion().evidenceScope()).filter(Objects::nonNull).toList();
	}

	/**
	 * Verifies that a campaign stored while the profile inventories listed a model without reasoning efforts with an
	 * empty effort loads that effort as {@code none}: every inventory profile, cell and evaluator profile then names an
	 * effort, so no session of the campaign starts under the harness's default effort.
	 *
	 * @throws IOException if the fixture cannot be stored or loaded
	 */
	@Test
	public void loadsEmptyStoredEffortAsNone() throws IOException
	{
		// Requirement: R-C10
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("empty-effort"));
			Campaign campaign = new Builder().confirmed().working(1).build();
			List<String> expectedInventoryEfforts = campaign.contract().profiles().inventory().profiles().stream().
				map(_ -> "none").toList();
			List<String> expectedCellEfforts = campaign.contract().profiles().cells().stream().map(_ -> "none").toList();
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign);
			Path file = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(file, UTF_8));
			JsonNode contract = root.get("lineages").get(0).get("contract");
			JsonNode profiles = contract.get("trial_profiles").get("evaluators").get(0).get("profiles");
			for (JsonNode profile : profiles.get("inventory"))
				((ObjectNode) profile).put("effort", "");
			for (JsonNode cell : profiles.get("cells"))
				((ObjectNode) cell).put("effort", "");
			((ObjectNode) contract.get("evaluator")).put("effort", "");
			Files.writeString(file, JSON.writeValueAsString(root), UTF_8);

			Campaign loaded = store.load(ID).orElseThrow();

			TrialProfiles loadedProfiles = loaded.contract().profiles();
			requireThat(loadedProfiles.inventory().profiles().stream().map(TrialProfile::effort).toList(),
				"inventoryEfforts").isNotEmpty().containsAll(List.of("none")).doesNotContain("").
				isEqualTo(expectedInventoryEfforts);
			requireThat(loadedProfiles.cells().stream().map(cell -> cell.profile().effort()).toList(),
				"cellEfforts").isNotEmpty().containsAll(List.of("none")).doesNotContain("").
				isEqualTo(expectedCellEfforts);
			requireThat(loaded.contract().evaluator().profile().effort(), "evaluatorEffort").isEqualTo("none");
		}
	}

	/**
	 * Verifies that a campaign written while CAT recorded the host tools and outside sources that trials used loads
	 * without them: reading drops them from every identity and from a pending measurement change, and drops a pending
	 * measurement change that names nothing else.
	 *
	 * @throws IOException if the fixture cannot be stored or loaded
	 */
	@Test
	public void loadsCampaignWithRetiredToolsAndSources() throws IOException
	{
		// Requirement: R-M8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("retired-tools"));
			MeasurementIdentity observed = new MeasurementIdentity(Map.of(MeasurementCondition.PROVIDER, "codex"),
				Map.of("safety", Map.of(MeasurementCondition.MODEL, "model-b")));
			Campaign campaign = new Builder().confirmed().working(1).readyBaseline().
				pending(new PendingDecision.MeasurementChanged(observed, List.of(MeasurementCondition.MODEL))).
				pending(new PendingDecision.MeasurementChanged(observed, List.of(MeasurementCondition.PROVIDER))).
				pending(new PendingDecision.UnownedChange("CLAUDE.md changed outside CAT")).build();
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign);
			Path file = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(file, UTF_8));
			for (String retired : List.of("host_tools", "external_sources"))
			{
				((ObjectNode) root.get("identity").get("conditions")).put(retired, "none");
				((ObjectNode) root.get("baseline").get("identity").get("conditions")).put(retired, "none");
			}
			JsonNode decisions = root.get("pending_decisions");
			((ObjectNode) decisions.get(0).get("observed").get("conditions")).put("host_tools", "git 2.51.0");
			((ArrayNode) decisions.get(0).get("changed")).add("host_tools");
			((ArrayNode) decisions.get(1).get("changed")).removeAll().add("host_tools").add("external_sources");
			Files.writeString(file, JSON.writeValueAsString(root), UTF_8);

			Campaign loaded = store.load(ID).orElseThrow();

			requireThat(loaded.identity(), "identity").isEqualTo(campaign.identity());
			requireThat(loaded.baseline().identity(), "baselineIdentity").isEqualTo(campaign.baseline().identity());
			requireThat(loaded.pendingDecisions(), "pendingDecisions").isEqualTo(List.of(
				new PendingDecision.MeasurementChanged(observed, List.of(MeasurementCondition.MODEL)),
				new PendingDecision.UnownedChange("CLAUDE.md changed outside CAT")));
		}
	}

	/**
	 * Verifies that a campaign whose contract holds a recorded text file, which a campaign stored before files that are
	 * not text reached trials holds in the same form, loads with the same contract, and that a contract's file that is
	 * not text keeps its bytes when the campaign is stored and loaded.
	 *
	 * @throws IOException if the fixture cannot be stored or loaded
	 */
	@Test
	public void loadsRecordedWorkspaceFiles() throws IOException
	{
		// Requirement: R-C21
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("recorded-files"));
			WorkspaceFile glossary = new WorkspaceFile("docs/glossary.md", "A glossary.\n",
				".cat/tests/CLAUDE/formatting/workspace/docs/glossary.md");
			Campaign earlier = new Builder().confirmed(ContractFixtures.withWorkspaceFiles(ContractFixtures.contract(),
				"formatting", List.of(glossary)), 1).build();
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(earlier);
			JsonNode snapshot = JSON.readTree(Files.readString(heldOutDirectory(campaigns).resolve("campaign.json"),
				UTF_8));
			requireThat(snapshot.findValue("recorded_workspace_files").get(0), "storedText").isEqualTo(
				JSON.createObjectNode().put("path", glossary.path()).put("content", glossary.content()).
					put("source", glossary.source()));
			requireThat(store.load(ID).orElseThrow().contract(), "earlier").isEqualTo(earlier.contract());

			byte[] logo = {(byte) 0x89, 'P', 'N', 'G', 0, (byte) 0xFF, (byte) 0xFE, '\n'};
			WorkspaceFile binary = WorkspaceFile.binary("images/logo.png", logo,
				".cat/tests/CLAUDE/formatting/workspace/images/logo.png");
			Campaign withLogo = new Builder().confirmed(ContractFixtures.withWorkspaceFiles(ContractFixtures.contract(),
				"formatting", List.of(glossary, binary)), 1).build();
			store.replaceSnapshot(withLogo);
			Contract loaded = store.load(ID).orElseThrow().contract();
			requireThat(loaded, "withLogo").isEqualTo(withLogo.contract());
			WorkspaceFile loadedLogo = loaded.findTest("formatting").orElseThrow().workspaceFiles().get(1);
			requireThat(Arrays.equals(loadedLogo.bytes(), logo), "bytes").isTrue();
		}
	}

	/**
	 * Verifies that a campaign written while CAT recorded the version of the programs that a prompt test supplied to
	 * decide its assertions loads without it: reading drops it from every identity and from a pending measurement
	 * change, and drops a pending measurement change that names nothing else.
	 *
	 * @throws IOException if the fixture cannot be stored or loaded
	 */
	@Test
	public void loadsCampaignWithRetiredCheckVersion() throws IOException
	{
		// Requirement: R-M8, R-I79
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("retired-check-program"));
			MeasurementIdentity observed = new MeasurementIdentity(Map.of(MeasurementCondition.PROVIDER, "codex"),
				Map.of("safety", Map.of(MeasurementCondition.MODEL, "model-b")));
			Campaign campaign = new Builder().confirmed().working(1).readyBaseline().
				pending(new PendingDecision.MeasurementChanged(observed, List.of(MeasurementCondition.MODEL))).
				pending(new PendingDecision.MeasurementChanged(observed, List.of(MeasurementCondition.PROVIDER))).
				build();
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign);
			Path file = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(file, UTF_8));
			String retired = "check_program_version";
			((ObjectNode) root.get("identity").get("conditions")).put(retired, "input-1-java-25");
			((ObjectNode) root.get("baseline").get("identity").get("conditions")).put(retired, "input-1-java-25");
			JsonNode decisions = root.get("pending_decisions");
			((ObjectNode) decisions.get(0).get("observed").get("conditions")).put(retired, "input-1-java-26");
			((ArrayNode) decisions.get(0).get("changed")).add(retired);
			((ArrayNode) decisions.get(1).get("changed")).removeAll().add(retired);
			Files.writeString(file, JSON.writeValueAsString(root), UTF_8);

			Campaign loaded = store.load(ID).orElseThrow();

			requireThat(loaded.identity(), "identity").isEqualTo(campaign.identity());
			requireThat(loaded.baseline().identity(), "baselineIdentity").isEqualTo(campaign.baseline().identity());
			requireThat(loaded.pendingDecisions(), "pendingDecisions").isEqualTo(List.of(
				new PendingDecision.MeasurementChanged(observed, List.of(MeasurementCondition.MODEL))));
		}
	}

	/**
	 * Verifies that the held-out directories are each campaign's {@code held_out} directory, which holds the snapshot,
	 * the proposal and the trial records, that it is listed before any record is written, so that a session that
	 * starts first is denied the records written while it runs, and that the campaign's other entries stay outside it.
	 *
	 * @throws IOException if the fixture cannot be stored or listed
	 */
	@Test
	public void listsHeldOutDirectories() throws IOException
	{
		// Requirement: R-E24
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("held-out-paths"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed().build());
			store.writeJournal(ID, journal("candidate-2", 0));
			Path heldOut = heldOutDirectory(campaigns).toRealPath();

			List<Path> directories = FileCampaignStore.heldOutDirectories(campaigns);

			requireThat(directories, "directories").isEqualTo(List.of(heldOut));
			requireThat(FileCampaignStore.heldOutDirectory(campaigns, ID).toRealPath(), "heldOutDirectory").
				isEqualTo(heldOut);
			requireThat(list(heldOut), "heldOutFiles").
				isEqualTo(List.of(heldOut.resolve("campaign.json"), heldOut.resolve("trials")));
			requireThat(Files.exists(campaignDirectory(campaigns).resolve("delivery.json")), "journalOutside").isTrue();
		}
	}

	/**
	 * Verifies that a directory without campaigns has no held-out directories.
	 *
	 * @throws IOException if the fixture cannot be listed
	 */
	@Test
	public void listsNoHeldOutDirectories() throws IOException
	{
		// Requirement: R-E24
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("held-out-paths"));

			requireThat(FileCampaignStore.heldOutDirectories(campaigns), "directories").isEmpty();
		}
	}

	/**
	 * Verifies that a campaign whose snapshot is stored directly in the campaign directory, outside its
	 * {@code held_out} directory, is refused with a message that names its version and asks for a new campaign, both
	 * when it is loaded and when campaigns are listed.
	 *
	 * @param listing {@code true} to list the campaigns, {@code false} to load the campaign
	 * @throws IOException if the store fails
	 */
	@Test(dataProvider = "listing", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*version 15 campaign.*[Ss]tart a new campaign.*")
	public void refusesCampaignOutsideHeldOutDirectory(boolean listing) throws IOException
	{
		// Requirement: R-E24
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-version-15-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(start());
			Path heldOut = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(heldOut, UTF_8));
			root.put("format_version", 15);
			Files.writeString(campaignDirectory(campaigns).resolve("campaign.json"), JSON.writeValueAsString(root), UTF_8);
			Files.delete(heldOut);

			FileCampaignStore restarted = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			if (listing)
				restarted.listHeaders();
			else
				restarted.load(ID);
		}
	}

	/**
	 * Returns the format versions that a store refuses: one far below, the one just below, the one just above and the
	 * largest.
	 *
	 * @return the versions
	 */
	@DataProvider(name = "refusedFormatVersions")
	public Object[][] refusedFormatVersions()
	{
		return new Object[][]
			{
				{1},
				{42},
				{51},
				{Integer.MAX_VALUE}
			};
	}

	/**
	 * Returns the oldest and the newest format version that a store accepts.
	 *
	 * @return the versions
	 */
	@DataProvider(name = "acceptedFormatVersions")
	public Object[][] acceptedFormatVersions()
	{
		return new Object[][]
			{
				{43},
				{50}
			};
	}

	/**
	 * Verifies that a campaign snapshot whose format version is outside the accepted range is refused with a message
	 * that names its version and asks for a new campaign.
	 *
	 * @param version the snapshot's format version
	 * @throws IOException if the store fails
	 */
	@Test(dataProvider = "refusedFormatVersions")
	public void refusesSnapshotOutsideAcceptedVersions(int version) throws IOException
	{
		// Requirement: R-C9, R-C11, R-C15, R-C16, R-C19, R-D9, R-D10, R-D11, R-D12, R-D13, R-D15, R-E19, R-E22, R-E24, R-W4
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-version-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(start());
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			root.put("format_version", version);
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);

			try
			{
				new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID);
				throw new AssertionError("version " + version + " was accepted");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("version " + version + " campaign").
					contains("Start a new campaign");
			}
		}
	}

	/**
	 * Verifies that a trial record whose format version is outside the accepted range is refused with a message that
	 * names its version and asks for a new campaign.
	 *
	 * @param version the record's format version
	 * @throws IOException if the store fails
	 */
	@Test(dataProvider = "refusedFormatVersions")
	public void refusesRecordOutsideAcceptedVersions(int version) throws IOException
	{
		// Requirement: R-E6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-trial-version-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(start());
			LogicalTrial assigned = trial(1, TrialState.ASSIGNED);
			store.writeAssignment(ID, assigned);
			Path record = list(heldOutDirectory(campaigns).resolve("trials")).getFirst();
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(record, UTF_8));
			root.put("format_version", version);
			Files.writeString(record, JSON.writeValueAsString(root), UTF_8);

			try
			{
				new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readRecord(ID, assigned.key());
				throw new AssertionError("version " + version + " was accepted");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("version " + version + " campaign").
					contains("Start a new campaign");
			}
		}
	}

	/**
	 * Verifies that the oldest and the newest accepted format versions of a snapshot are not refused for their
	 * version: each loads, or fails for another reason.
	 *
	 * @param version the snapshot's format version
	 * @throws IOException if the store fails
	 */
	@Test(dataProvider = "acceptedFormatVersions")
	public void doesNotRefuseSnapshotInAcceptedVersions(int version) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-accepted-version-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(start());
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			root.put("format_version", version);
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);

			try
			{
				new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID);
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").doesNotContain("Start a new campaign");
			}
		}
	}

	/**
	 * Verifies that a trial plugin's manifest repository survives a reload, and that a plugin recorded before campaigns
	 * kept the repository, or with none in its manifest, loads with none and so is not CAT.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void storesPluginRepository() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-repository-"));
			TrialPlugin cat = new TrialPlugin("workflow@local", "a".repeat(64), new TrialPlugin.Installed(), List.of(),
				PluginInfo.CAT_REPOSITORY);
			TrialPlugin other = new TrialPlugin("tools@market", "b".repeat(64), new TrialPlugin.Installed(), List.of(),
				null);
			Campaign campaign = new Builder().header(header(ID)).confirmed().working(1).plugins(List.of(cat, other)).
				build();
			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).replaceSnapshot(campaign);

			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			requireThat(root.get("plugins").get(0).get("repository").asString(), "repository").
				isEqualTo(PluginInfo.CAT_REPOSITORY);
			List<TrialPlugin> loaded = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).
				orElseThrow().plugins().orElseThrow();
			requireThat(loaded, "loaded").isEqualTo(List.of(cat, other));

			((ObjectNode) root.get("plugins").get(0)).remove("repository");
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);
			TrialPlugin older = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).
				orElseThrow().plugins().orElseThrow().getFirst();
			requireThat(older.repository(), "olderRepository").isNull();
			requireThat(older.isCat(), "olderIsCat").isFalse();
		}
	}

	/**
	 * Shared plugin snapshots retain configuration order and an explicitly empty harness.
	 *
	 * @throws IOException if the campaign cannot be stored or loaded
	 */
	@Test
	public void storesHarnessPluginLists() throws IOException
	{
		// Requirement: R-L6, R-L8
		TrialPlugin first = new TrialPlugin("second@local", "a".repeat(64), new TrialPlugin.Installed(), List.of(),
			PluginInfo.CAT_REPOSITORY);
		TrialPlugin second = new TrialPlugin("first@local", "b".repeat(64), new TrialPlugin.Installed(), List.of(),
			null);
		Header owner = header(ID);
		Header header = new Header(owner.id(), owner.root(), owner.target(), owner.harness(), owner.lifecycle(),
			owner.goal(), owner.extraPermissions(), EnumSet.allOf(Harness.class));
		Campaign original = new Builder().header(header).build();
		Campaign configured = original.withHarnessPlugins(Map.of(Harness.CODEX, List.of(first, second),
			Harness.CLAUDE, List.of()));
		Campaign cancelled = Transitions.apply(configured, new CampaignEvent.Cancel());
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-harness-plugins-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(cancelled);
			Campaign loaded = store.load(ID).orElseThrow();

			requireThat(loaded.pluginsFor(Harness.CODEX), "codexPlugins").isEqualTo(Optional.of(List.of(first, second)));
			requireThat(loaded.pluginsFor(Harness.CLAUDE), "claudePlugins").isEqualTo(Optional.of(List.of()));
			requireThat(loaded.plugins(), "legacyPlugins").isEqualTo(Optional.empty());
			requireThat(loaded.identity(), "identity").isEqualTo(original.identity());

			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode previous = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			previous.put("format_version", 49);
			previous.remove("evaluator_plugins");
			previous.putArray("plugins");
			Files.writeString(snapshot, JSON.writeValueAsString(previous), UTF_8);
			Campaign legacy = store.readSnapshot(ID).orElseThrow();
			requireThat(legacy.header().evaluationHarnesses(), "legacyHarnesses").isEqualTo(EnumSet.allOf(Harness.class));
			requireThat(legacy.pluginsFor(Harness.CODEX), "legacyCodex").isEqualTo(Optional.of(List.of()));
			requireThat(legacy.pluginsFor(Harness.CLAUDE), "legacyClaude").isEqualTo(Optional.of(List.of()));
		}
	}

	/**
	 * Verifies that a failure group's boundary class survives a reload with its formal failures' and its added test
	 * cases' classes, and that a campaign recorded before boundary classes loads with empty classes and still
	 * resumes its reproduction.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void storesGroupBoundaryClass() throws IOException
	{
		// Requirement: R-L12
		String boundaryClass = "arrives_exactly_at_midnight";
		Contract contract = TierFixtures.tieredContract();
		DrawnTestCase drawn = new Generator(contract).draw(TierFixtures.BIG_MEDIUM,
			DrawStream.create(DrawStream.Kind.DEVELOPMENT, 1));
		DrawnTestCase heldOut = new DrawnTestCase(drawn.cellId(), drawn.testId(),
			drawn.testCase().withBoundaryClass(boundaryClass), drawn.turns(), drawn.expectedBehaviour(),
			drawn.generator(), drawn.streamKind(), drawn.streamPosition(), drawn.targeted());
		Failure failure = new Failure(heldOut, "", List.of(new FailedAssertion("uses_requested_tone", "wrong_tone")),
			null, List.of(), List.of(), Builder.FILES);
		Campaign failed = new Builder().header(header(ID)).confirmed(contract, 1).working(1).readyBaseline().
			readyDevelopment().promptCertificationAttempt(1).failure(failure).failure(failure).
			outcome(Outcome.BELOW_MINIMUM).build();
		Campaign campaign = Transitions.apply(failed, new CampaignEvent.ReproductionValues(1, 1,
			ContractFixtures.addedTestCases(contract.findTest(heldOut.testId()).orElseThrow(), 1, "a")));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-boundary-class-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign);

			Campaign loaded = store.load(ID).orElseThrow();

			requireThat(loaded, "loaded").isEqualTo(campaign);
			FailureGroup group = loaded.attempt(1).group(1);
			requireThat(group.boundaryClass(), "group.boundaryClass").isEqualTo(boundaryClass);
			requireThat(loaded.attempt(1).failures().getFirst().testCase().testCase().boundaryClass(),
				"failure.boundaryClass").isEqualTo(boundaryClass);
			for (AddedTestCase added : group.testCases())
				requireThat(added.testCase().boundaryClass(), "added.boundaryClass").isEqualTo(boundaryClass);
			for (AddedTestCase added : loaded.lineage().added().testCases())
				requireThat(added.testCase().boundaryClass(), "lineage.boundaryClass").isEqualTo(boundaryClass);

			// A campaign recorded before boundary classes has no class anywhere, and still resumes its reproduction
			Campaign awaiting = failed;
			store.replaceSnapshot(awaiting);
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			JsonNode root = JSON.readTree(Files.readString(snapshot, UTF_8));
			removeBoundaryClasses(root);
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);
			Campaign legacy = store.readSnapshot(ID).orElseThrow();
			requireThat(legacy.attempt(1).failures().getFirst().testCase().testCase().boundaryClass(),
				"legacy.failure.boundaryClass").isEmpty();
			Campaign resumed = Transitions.apply(legacy, new CampaignEvent.ReproductionValues(1, 1,
				ContractFixtures.addedTestCases(contract.findTest(heldOut.testId()).orElseThrow(), 1, "a")));
			requireThat(legacy.attempt(1).group(1).boundaryClass(), "legacy.group.boundaryClass").isEmpty();
			requireThat(resumed.attempt(1).group(1).awaitsValues(), "awaitsValues").isFalse();
			for (AddedTestCase added : resumed.attempt(1).group(1).testCases())
				requireThat(added.testCase().boundaryClass(), "legacy.added.boundaryClass").isEmpty();
		}
	}

	/**
	 * Removes every {@code boundary_class} field from a document.
	 *
	 * @param node a node of the document
	 */
	private static void removeBoundaryClasses(JsonNode node)
	{
		if (node instanceof ObjectNode object)
			object.remove("boundary_class");
		for (JsonNode child : node)
			removeBoundaryClasses(child);
	}

	/**
	 * Verifies that a stored campaign records no external target as editable and survives a reload unchanged.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void storesNoEditableExternalTargets() throws IOException
	{
		// Requirement: R-W4
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-external-"));
			Campaign campaign = populated(ID);
			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).replaceSnapshot(campaign);

			JsonNode snapshot = JSON.readTree(Files.readString(heldOutDirectory(campaigns).resolve("campaign.json"), UTF_8));
			requireThat(snapshot.has("authorized_targets"), "hasAuthorizedTargets").isFalse();
			requireThat(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID),
				"loaded").isEqualTo(Optional.of(campaign));
		}
	}

	/**
	 * Returns the cases that choose whether a test lists campaigns or loads one.
	 *
	 * @return {@code true} to list, {@code false} to load
	 */
	@DataProvider
	public static Object[][] listing()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * A fresh store read retains the evidence needed to restore a promoted candidate's predecessor.
	 *
	 * @throws IOException if the store fails
	 */
	// Requirement: R-D15
	@Test
	public void predecessorSurvivesStoreRestart() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("campaign-predecessor"));
			Campaign promoted = promotedForRevert(false);
			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).replaceSnapshot(promoted);
			Campaign reloaded = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow();
			requireThat(reloaded, "reloaded").isEqualTo(promoted);

			Campaign reverted = failDevelopment(reloaded);
			requireThat(reverted.development().working().number(), "working").isEqualTo(1);
			requireThat(reverted.development().count("safety"), "counts").isEqualTo(Builder.counts(99, 1));
			requireThat(reverted.development().round(), "endedRound").isNull();
			requireThat(reverted.outcome(), "outcome").isNull();
			requireThat(reverted.lineage().regressionSet().getFirst().settled(), "settledByEndedRound").isTrue();
			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).replaceSnapshot(reverted);
			requireThat(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow(),
				"reloadedRevert").isEqualTo(reverted);
		}
	}

	/**
	 * A fresh store read retains whether the predecessor's failing outcome on a regression test case was settled, so a
	 * revert restores it.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void settledPredecessorSurvivesRestart() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("campaign-settled-predecessor"));
			Campaign promoted = promotedForRevert(true);
			requireThat(promoted.development().predecessor().regressionSet().getFirst().settled(), "settledPredecessor").
				isTrue();

			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).replaceSnapshot(promoted);
			requireThat(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow(),
				"reloaded").isEqualTo(promoted);
		}
	}

	/**
	 * Returns a candidate promoted after the final attempt of a sequential round.
	 *
	 * @param settled {@code true} if an earlier round that ended without a promotable attempt settled the
	 *   predecessor's failing outcome on the round's triggering test case; {@code false} if that failure is not settled
	 * @return the promoted campaign
	 */
	private static Campaign promotedForRevert(boolean settled)
	{
		DrawnTestCase logs = Builder.targeted("safety", "logs");
		DiagnosticRerun failed = new DiagnosticRerun(Verdict.FAIL, "The defect reproduced");
		Builder builder = new Builder().confirmed().working(1).development("safety", 99, 1).
			failure(new Failure(logs, "Removed the directory", List.of(), null, List.of(failed, failed, failed), List.of(),
				Builder.FILES)).
			round(new Round(Map.of("safety", 1)));
		if (settled)
			builder.settledRegression(logs);
		else
			builder.regression(logs, Verdict.FAIL);
		Campaign campaign = builder.build();
		Sha256 snapshot = Builder.snapshot("stored-promoted-revert-candidate");
		campaign = Transitions.apply(campaign, new CampaignEvent.StartPromptAuthorAttempt("safety"));
		campaign = Transitions.apply(campaign, new CampaignEvent.SubmitPromptAuthorAttempt(1, "safety", snapshot,
			List.of()));
		for (int run = 0; run < 2; ++run)
		{
			campaign = Transitions.apply(campaign, new CampaignEvent.Assign(new Admission.Assign(Purpose.PROMOTION,
				1, snapshot, "safety", logs, new Allocation(AllocationRule.TARGETED, campaign.evidenceRevision(),
					Instant.parse("2026-10-01T12:00:00Z")))));
			TrialKey key = campaign.trials().getLast().key();
			campaign = Transitions.apply(campaign, new CampaignEvent.Start(key));
			campaign = Transitions.apply(campaign, new CampaignEvent.Complete(key, Verdict.PASS, "Fixed", List.of(), null,
				campaign.identity(), null, List.of(), Builder.FILES));
		}
		return Transitions.apply(campaign, new CampaignEvent.AdvanceMinimality(snapshot));
	}

	/**
	 * Adopts a failing representative outcome for the working candidate.
	 *
	 * @param campaign the campaign
	 * @return the state after adoption
	 */
	private static Campaign failDevelopment(Campaign campaign)
	{
		campaign = Transitions.apply(campaign, new CampaignEvent.Assign(new Admission.Assign(Purpose.DEVELOPMENT,
			campaign.development().series(), campaign.development().working().snapshot(), "safety", null,
			new Allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND, campaign.evidenceRevision(),
				Instant.parse("2026-10-01T12:00:00Z")))));
		TrialKey key = campaign.trials().getLast().key();
		campaign = Transitions.apply(campaign, new CampaignEvent.Start(key));
		return Transitions.apply(campaign, new CampaignEvent.Complete(key, Verdict.FAIL, "Poor representative result",
			List.of(), null, campaign.identity(), null, List.of(), Builder.FILES));
	}

	@Override
	protected StoreFixture open() throws IOException
	{
		return new FileStoreFixture();
	}

	/**
	 * A store in a new temporary directory, which the fixture deletes when it closes.
	 */
	private static final class FileStoreFixture implements StoreFixture
	{
		private final TemporaryDirectories cleanup = new TemporaryDirectories();
		private final Path campaigns;
		private final FileCampaignStore store;

		/**
		 * Creates the directory and the store.
		 *
		 * @throws IOException if the directory cannot be created
		 */
		FileStoreFixture() throws IOException
		{
			campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-store-"));
			store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
		}

		@Override
		public CampaignStore store()
		{
			return store;
		}

		@Override
		public CampaignStore reopen()
		{
			return new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
		}

		@Override
		public void close() throws IOException
		{
			cleanup.close();
		}
	}

	/**
	 * Verifies that an unfinished reduction retains its original bytes and last passing evidence on disk.
	 *
	 * @throws IOException if the fixture cannot be read or written
	 */
	@Test
	public void preservesMinimalityAcrossReload() throws IOException
	{
		// Requirement: R-D11
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			FileCampaignStore store = new FileCampaignStore(cleanup.add(Files.createTempDirectory("campaign")), JSON,
				Yielding.fileReplacer());
			FileDelta file = new FileDelta(Path.of("CLAUDE.md"), new FileContent("first\nseparator\nlast\n".
				getBytes(UTF_8)), new FileContent("needed\nseparator\nunneeded\n".getBytes(UTF_8)),
				PosixFilePermissions.fromString("rw-r--r--"));
			TrialKey key = new TrialKey(Purpose.PROMOTION, 1, Builder.snapshot("prompt_author"), "safety", 1);
			PromotionReplay passed = new PromotionReplay(PromotionReplay.Role.TRIGGERING,
				Builder.targeted("safety", "cache"), key, Verdict.PASS);
			Minimality search = Minimality.start(List.of(file), key.snapshot()).advance(key.snapshot(), List.of(passed),
				Promotion.Decision.PROMOTE);
			Campaign campaign = new Builder().confirmed().working(1).
				round(new Round(Map.of("safety", 0))).promptAuthor(new PromptAuthorAttempt(1, "safety",
					Builder.snapshot("reduction"), List.of(), search)).build();
			store.replaceSnapshot(campaign);
			Campaign loaded = store.load(campaign.header().id()).orElseThrow();
			requireThat(loaded.development().promptAuthor().minimality(), "search").isEqualTo(search);
			requireThat(loaded.development().promptAuthor().minimality().files().getFirst().before(), "workingBytes").
				isEqualTo(file.before());
		}
	}

	/**
	 * Verifies that a prompt author attempt stores its promotion replays as {@code replays}, the minimality pass's last
	 * accepted ones as {@code accepted_replays}, and the roles of paired replays as {@code paired_regression} and
	 * {@code paired_working}.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void storesPromotionReplaysUnderReplayNames() throws IOException
	{
		// Requirement: R-D3
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-replays-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(pairedReplays());

			JsonNode snapshot = JSON.readTree(Files.readString(heldOutDirectory(campaigns).resolve("campaign.json"),
				UTF_8));
			JsonNode promptAuthor = snapshot.get("development").get("prompt_author");
			requireThat(promptAuthor.has("runs"), "hasRuns").isFalse();
			List<String> roles = new ArrayList<>();
			for (JsonNode replay : promptAuthor.get("replays"))
				roles.add(replay.get("role").asString());
			requireThat(roles, "roles").isEqualTo(List.of("triggering", "paired_regression", "paired_working"));
			JsonNode minimality = promptAuthor.get("minimality");
			requireThat(minimality.has("accepted_runs"), "hasAcceptedRuns").isFalse();
			requireThat(minimality.get("accepted_replays").size(), "acceptedReplays").isEqualTo(1);
		}
	}

	/**
	 * Verifies that a version 47 campaign, which stores promotion replays as {@code runs} and {@code accepted_runs} and
	 * the roles of paired replays as {@code regression_rerun} and {@code working_rerun}, loads with the same replays.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void upgradesVersion47PromotionReplays() throws IOException
	{
		// Requirement: R-D3
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-version-47-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign campaign = pairedReplays();
			store.replaceSnapshot(campaign);
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			root.put("format_version", 47);
			ObjectNode promptAuthor = (ObjectNode) root.get("development").get("prompt_author");
			ArrayNode replays = (ArrayNode) promptAuthor.remove("replays");
			for (JsonNode replay : replays)
			{
				ObjectNode element = (ObjectNode) replay;
				String role = element.get("role").asString();
				if (role.equals("paired_regression"))
					element.put("role", "regression_rerun");
				else if (role.equals("paired_working"))
					element.put("role", "working_rerun");
			}
			promptAuthor.set("runs", replays);
			ObjectNode minimality = (ObjectNode) promptAuthor.get("minimality");
			minimality.set("accepted_runs", minimality.remove("accepted_replays"));
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);

			Campaign loaded = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow();
			requireThat(loaded.development().promptAuthor(), "promptAuthor").
				isEqualTo(campaign.development().promptAuthor());
		}
	}

	/**
	 * Returns a campaign whose prompt author attempt has a triggering replay and a pair of paired replays, and whose
	 * minimality pass accepted the triggering replay.
	 *
	 * @return the campaign
	 */
	private static Campaign pairedReplays()
	{
		FileDelta file = new FileDelta(Path.of("CLAUDE.md"), new FileContent("first\n".getBytes(UTF_8)),
			new FileContent("needed\n".getBytes(UTF_8)), PosixFilePermissions.fromString("rw-r--r--"));
		TrialKey key = new TrialKey(Purpose.PROMOTION, 1, Builder.snapshot("prompt_author"), "safety", 1);
		PromotionReplay triggering = new PromotionReplay(PromotionReplay.Role.TRIGGERING,
			Builder.targeted("safety", "cache"), key, Verdict.PASS);
		Minimality search = Minimality.start(List.of(file), key.snapshot()).advance(key.snapshot(), List.of(triggering),
			Promotion.Decision.PROMOTE);
		return new Builder().header(header(ID)).confirmed().working(1).round(new Round(Map.of("safety", 0))).
			promptAuthor(new PromptAuthorAttempt(1, "safety", Builder.snapshot("reduction"), List.of(triggering,
				new PromotionReplay(PromotionReplay.Role.PAIRED_REGRESSION, Builder.targeted("safety", "logs"), null,
					null),
				new PromotionReplay(PromotionReplay.Role.PAIRED_WORKING, Builder.targeted("safety", "logs"), null,
					null)), search)).build();
	}

	/**
	 * Verifies that pending prompt author reservations, received contenders and zero-run rejected evidence survive
	 * reload.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void preservesConcurrentAttemptProgress() throws IOException
	{
		// Requirement: R-D12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			FileCampaignStore store = new FileCampaignStore(cleanup.add(Files.createTempDirectory("campaign-batch")), JSON,
				Yielding.fileReplacer());
			Campaign campaign = new Builder().confirmed().working(1).
				failure(Builder.targeted("safety", "cache")).
				round(new Round(Map.of("safety", 0), true, Map.of(), List.of())).build();
			for (int attempt = 0; attempt < 3; ++attempt)
				campaign = Transitions.apply(campaign, new CampaignEvent.StartPromptAuthorAttempt("safety"));
			campaign = Transitions.apply(campaign, new CampaignEvent.SubmitPromptAuthorAttempt(3, "safety",
				Builder.snapshot("contender"), List.of()));
			campaign = Transitions.apply(campaign, new CampaignEvent.SubmitPromptAuthorAttempt(2, "safety",
				campaign.development().working().snapshot(), List.of()));
			store.replaceSnapshot(campaign);
			Campaign loaded = store.load(campaign.header().id()).orElseThrow();
			requireThat(loaded.development().round(), "round").isEqualTo(campaign.development().round());
			requireThat(loaded.development().round().pendingPromptAuthorAttempts(), "pendingPromptAuthor").
				isEqualTo(Map.of(1, "safety"));
			requireThat(loaded.optimization(), "retainedEvidence").isEqualTo(campaign.optimization());
			requireThat(loaded.optimization().attempts().getFirst().accepted(), "noEditRejected").isFalse();
			requireThat(loaded.development().counts(), "counts").isEmpty();
			requireThat(loaded.attempts(), "allowance").isEmpty();
		}
	}

	/**
	 * Verifies that descriptive prompt sizes, input observations and command counts survive a store reload.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void preservesOptimizationMeasurements() throws IOException
	{
		// Requirement: R-E18
		// Requirement: R-E6
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			FileCampaignStore store = new FileCampaignStore(cleanup.add(Files.createTempDirectory("measurements")), JSON,
				Yielding.fileReplacer());
			OptimizationEvidence evidence = new OptimizationEvidence(List.of(), List.of(),
				Map.of(Builder.INCUMBENT, new PromptSize(4L, 1L, null)),
				Map.of(Builder.confirmedIdentity("model-a"),
					Map.of(Builder.INCUMBENT, Map.of("safety", new TrialInputs(3, List.of(0L, 10L)))))).
				addCommands(new TrialKey(Purpose.FORMAL, 2, Builder.INCUMBENT, "safety", 1),
					new CommandSummary(Duration.ofSeconds(11), null)).
				addCommands(new TrialKey(Purpose.DEVELOPMENT, 1, Builder.INCUMBENT, "safety", 1),
					new CommandSummary(Duration.ofSeconds(1), 0)).
				addEarlyEnd(new TrialKey(Purpose.DEVELOPMENT, 1, Builder.INCUMBENT, "safety", 1), true);
			Campaign campaign = new Builder().confirmed().optimization(evidence).build();
			store.replaceSnapshot(campaign);
			requireThat(store.load(campaign.header().id()).orElseThrow().optimization(), "measurements").
				isEqualTo(evidence);
		}
	}

	/**
	 * Verifies that reload preserves the identities of baseline counts, frozen bounds, and separate token samples.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void preservesComparisonIdentities() throws IOException
	{
		// Requirement: R-M4, R-L5
		MeasurementIdentity earlier = Builder.confirmedIdentity("model-a");
		MeasurementIdentity current = Builder.confirmedIdentity("model-b");
		OptimizationEvidence evidence = OptimizationEvidence.EMPTY.
			addTrial(earlier, Builder.INCUMBENT, "safety", 10L).
			addTrial(current, Builder.INCUMBENT, "safety", 100L);
		Campaign campaign = new Builder().confirmed().identity(current).baselineIdentity(earlier).
			readyBaseline().optimization(evidence).promptCertificationAttempt(1).baselineIdentity(earlier).
			cell("safety", 100, 0).build();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			FileCampaignStore store = new FileCampaignStore(cleanup.add(Files.createTempDirectory("comparison-identities")),
				JSON, Yielding.fileReplacer());
			store.replaceSnapshot(campaign);
			Campaign loaded = store.load(campaign.header().id()).orElseThrow();
			requireThat(loaded.baseline().identity(), "baselineIdentity").isEqualTo(earlier);
			requireThat(loaded.attempt(1).procedure().baselineIdentity(), "frozenBaselineIdentity").isEqualTo(earlier);
			requireThat(loaded.identity(), "currentIdentity").isEqualTo(current);
			requireThat(loaded.optimization(), "tokenEvidence").isEqualTo(evidence);
		}
	}

	/**
	 * Verifies that a crash after a token-bearing outcome is written preserves usage and adopts it once.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void recoversInputUsageWithOutcome() throws IOException
	{
		// Requirement: R-E18
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("input-usage"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign campaign = start();
			Campaign assigned = Transitions.apply(campaign, new CampaignEvent.Assign(new Admission.Assign(
				Purpose.DEVELOPMENT, campaign.development().series(), campaign.development().working().snapshot(),
				"safety", null, new Allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND, campaign.evidenceRevision(),
					Instant.parse("2026-10-01T12:00:00Z")))));
			LogicalTrial trial = assigned.trials().getLast();
			store.writeAssignment(ID, trial);
			Campaign running = Transitions.apply(assigned, new CampaignEvent.Start(trial.key()));
			store.replaceSnapshot(running);
			store.writeOutcome(ID, new CampaignEvent.Complete(trial.key(), Verdict.PASS, "", List.of(), null,
				running.identity(), 0L, List.of(), Builder.FILES));
			reconcile(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()));
			Campaign recovered = store.load(ID).orElseThrow();
			TrialInputs inputs = recovered.optimization().trialInputs().get(recovered.identity()).
				get(trial.key().snapshot()).get("safety");
			requireThat(inputs, "inputs").isEqualTo(new TrialInputs(1, List.of(0L)));
			reconcile(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()));
			requireThat(store.load(ID).orElseThrow().optimization().trialInputs().get(recovered.identity()).
				get(trial.key().snapshot()).get("safety"), "inputs").isEqualTo(inputs);
		}
	}

	/**
	 * A crash after any write step of a verdict before its rename leaves no verdict, so that the next write stores its
	 * own; a crash after the rename leaves the verdict. The verdict file lies in the held-out directory and carries the
	 * format version.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void verdictWriteFaultKeepsNoneOrFirst() throws IOException
	{
		// Requirement: R-L10
		for (WriteStep crashStep : WriteStep.values())
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-verdict-"));
				VerdictKey key = new VerdictKey(Sha256.of("evidence".getBytes(UTF_8)));
				VerdictRecord first = new VerdictRecord(new AssertionVerdict("asks_first", null, "It asked."),
					"evaluator-model", "high", "formal trial 4 of cell safety, series 1");
				VerdictRecord retried = new VerdictRecord(new AssertionVerdict("asks_first", "deleted_without_asking",
					"It deleted the logs."), "evaluator-model", "high", "formal trial 5 of cell safety, series 1");
				FileCampaignStore crashing = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer(), step ->
				{
					if (step == crashStep)
						throw new SimulatedCrash(step);
				});
				boolean crashed = false;
				try
				{
					crashing.writeVerdict(ID, key, first);
				}
				catch (SimulatedCrash _)
				{
					crashed = true;
				}
				requireThat(crashed, "crashed").withContext(crashStep, "crashStep").isTrue();

				FileCampaignStore reopened = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
				VerdictRecord expected;
				if (crashStep.compareTo(WriteStep.RENAME) >= 0)
				{
					requireThat(reopened.readVerdict(ID, key), "survived").withContext(crashStep, "crashStep").
						isEqualTo(Optional.of(first));
					expected = first;
				}
				else
				{
					requireThat(reopened.readVerdict(ID, key), "lost").withContext(crashStep, "crashStep").
						isEqualTo(Optional.empty());
					expected = retried;
				}
				requireThat(reopened.writeVerdict(ID, key, retried), "afterCrash").withContext(crashStep, "crashStep").
					isEqualTo(expected);
				Path file = FileCampaignStore.heldOutDirectory(campaigns, ID).resolve("verdicts").
					resolve(key.digest().hex() + ".json");
				JsonNode document = JSON.readTree(Files.readString(file, UTF_8));
				requireThat(document.get("format_version").asInt(), "formatVersion").isEqualTo(1);
				try (Stream<Path> entries = Files.list(file.getParent()))
				{
					requireThat(entries.map(entry -> entry.getFileName().toString()).toList(), "verdictFiles").
						withContext(crashStep, "crashStep").isEqualTo(List.of(file.getFileName().toString()));
				}
			}
		}
	}

	/**
	 * A crash after any write step of a delivery journal update leaves the earlier progress until the new journal is
	 * renamed into place, and the new progress afterwards; the journal file carries the format version.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void journalWriteFaultKeepsOldOrNew() throws IOException
	{
		// Requirement: R-W8
		for (WriteStep crashStep : WriteStep.values())
		{
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-journal-"));
				DeliveryJournal started = journal("candidate-2", 0);
				new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).writeJournal(ID, started);
				FileCampaignStore crashing = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer(), step ->
				{
					if (step == crashStep)
						throw new SimulatedCrash(step);
				});
				boolean crashed = false;
				try
				{
					crashing.writeJournal(ID, started.withApplied(1));
				}
				catch (SimulatedCrash _)
				{
					crashed = true;
				}
				requireThat(crashed, "crashed").withContext(crashStep, "crashStep").isTrue();

				DeliveryJournal expected;
				if (crashStep.compareTo(WriteStep.RENAME) >= 0)
					expected = started.withApplied(1);
				else
					expected = started;
				requireThat(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).loadJournal(ID), "loaded").
					withContext(crashStep, "crashStep").isEqualTo(Optional.of(expected));
				JsonNode document = JSON.readTree(Files.readString(campaignDirectory(campaigns).resolve("delivery.json"),
					UTF_8));
				requireThat(document.get("format_version").asInt(), "formatVersion").isEqualTo(1);
				List<String> kinds = new ArrayList<>();
				for (JsonNode change : document.get("changes"))
					kinds.add(change.get("kind").asString());
				requireThat(kinds, "kinds").isEqualTo(List.of("delete", "edit", "create", "edit", "write_link", "write_link",
					"replace_link_with_directory"));
			}
		}
	}

	/**
	 * Returns every write step at which the trial lifecycle can crash.
	 *
	 * @return each crash position, counted from one
	 * @throws IOException if the lifecycle cannot be measured
	 */
	@DataProvider(name = "trialWriteSteps")
	public static Object[][] trialWriteSteps() throws IOException
	{
		int steps = countTrialSteps();
		requireThat(steps, "steps").isEqualTo(5 * STEPS_PER_WRITE);
		Object[][] positions = new Object[steps][1];
		for (int index = 0; index < steps; ++index)
			positions[index][0] = index + 1;
		return positions;
	}

	/**
	 * A crash after any write step of a trial's lifecycle, followed by a restart and reconciliation, leaves exactly one
	 * adopted outcome: the recorded failure if its record was renamed into place, otherwise the rerun's pass.
	 *
	 * @param crashAfter the write step after which the process crashes, counted from one
	 * @throws IOException if the store fails
	 */
	@Test(dataProvider = "trialWriteSteps")
	public void faultAfterEveryWriteStepLosesNoOutcome(int crashAfter) throws IOException
	{
		// Requirement: R-E1
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-fault-"));
			Campaign start = start();
			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).replaceSnapshot(start);
			AtomicInteger performed = new AtomicInteger();
			FileCampaignStore crashing = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer(), step ->
			{
				if (performed.incrementAndGet() == crashAfter)
					throw new SimulatedCrash(step);
			});
			boolean crashed = false;
			try
			{
				runTrial(crashing, start, Verdict.FAIL);
			}
			catch (SimulatedCrash _)
			{
				crashed = true;
			}
			requireThat(crashed, "crashed").withContext(crashAfter, "crashAfter").isTrue();

			FileCampaignStore restarted = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			reconcile(restarted);

			Campaign end = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow();
			CellCounts expected;
			if (crashAfter >= OUTCOME_RENAME)
				expected = Builder.counts(0, 1);
			else
				expected = Builder.counts(1, 0);
			requireThat(end.development().count("safety"), "counts").withContext(crashAfter, "crashAfter").
				isEqualTo(expected);
			requireThat(end.trials(), "unadopted").withContext(crashAfter, "crashAfter").isEmpty();
			requireThat(restarted.listUnadoptedOutcomes(end), "outcomes").withContext(crashAfter, "crashAfter").
				isEmpty();
		}
	}

	/**
	 * Each atomic replacement reports its steps to the hook in order.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void reportsWriteStepsInOrder() throws IOException
	{
		// Requirement: R-E1
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-steps-"));
			List<WriteStep> steps = new ArrayList<>();
			Consumer<WriteStep> hook = steps::add;
			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer(), hook).replaceSnapshot(start());

			requireThat(steps, "steps").isEqualTo(List.of(WriteStep.values()));
		}
	}

	/**
	 * Loading reads only {@code campaign.json}: replacing every trial record with an unreadable file does not affect
	 * it.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void loadingIgnoresUnreadableTrialRecords() throws IOException
	{
		// Requirement: R-W1
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-unreadable-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign campaign = populated(ID);
			store.replaceSnapshot(campaign);
			for (LogicalTrial trial : campaign.trials())
				store.writeAssignment(ID, asAssigned(trial));
			store.writeOutcome(ID, complete(campaign.trials().getFirst().key(), Verdict.PASS));

			List<Path> records = list(heldOutDirectory(campaigns).resolve("trials"));
			requireThat(records.size(), "records").isEqualTo(campaign.trials().size());
			for (Path record : records)
			{
				Files.writeString(record, "{ not json", UTF_8);
				denyReading(record);
			}

			FileCampaignStore restarted = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			requireThat(restarted.load(ID), "loaded").isEqualTo(Optional.of(campaign));
			// Reconciliation does read the records, which shows that they are unreadable
			boolean unreadable = false;
			try
			{
				restarted.listUnadoptedOutcomes(campaign);
			}
			catch (IOException _)
			{
				unreadable = true;
			}
			requireThat(unreadable, "unreadable").isTrue();
		}
	}

	/**
	 * A campaign is stored in the CAT session directory of its session, as
	 * {@code .cat/sessions/<session-id>/optimizer/<id>/held_out/campaign.json} with a format version, and each logical
	 * trial as one record file in the same {@code held_out} directory.
	 *
	 * @throws IOException if the store fails
	 */
	// Requirement: R-D15
	@Test
	public void storesSnapshotAndOneRecordPerTrial() throws IOException
	{
		// Requirement: R-E24
		// Requirement: R-W1
		// Requirement: R-D13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-campaign-layout-"));
			SessionDirectory session = GitProjects.openSession(project, SESSION_ID, SessionHarnesses.HARNESS_A,
				project.resolve("configuration"), Instant.parse("2026-10-16T12:00:00Z"), JSON);
			Path campaigns = session.campaigns();
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			LogicalTrial first = trial(1, TrialState.ASSIGNED);
			LogicalTrial second = trial(2, TrialState.ASSIGNED);
			store.writeAssignment(ID, first);
			store.writeAssignment(ID, second);
			store.writeOutcome(ID, complete(first.key(), Verdict.PASS));
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed().working(1).trial(first).
				trial(second).build());

			Path directory = heldOutDirectory(campaigns);
			requireThat(directory, "directory").isEqualTo(project.toAbsolutePath().normalize().
				resolve(".cat/sessions/" + SESSION_ID + "/optimizer/" + ID + "/held_out"));
			requireThat(list(campaignDirectory(campaigns)), "campaignFiles").isEqualTo(List.of(directory));
			requireThat(list(directory), "heldOutFiles").
				isEqualTo(List.of(directory.resolve("campaign.json"), directory.resolve("trials")));
			List<Path> records = list(directory.resolve("trials"));
			requireThat(records.size(), "records").isEqualTo(2);
			for (Path record : records)
			{
				requireThat(record.getFileName().toString(), "record").endsWith(".json");
				requireThat(JSON.readTree(Files.readString(record, UTF_8)).get("format_version").asInt(),
					"recordVersion").isEqualTo(50);
			}
			JsonNode snapshot = JSON.readTree(Files.readString(directory.resolve("campaign.json"), UTF_8));
			requireThat(snapshot.get("format_version").asInt(), "snapshotVersion").isEqualTo(50);
		}
	}

	/**
	 * Verifies that a campaign records its target and its retained evidence relative to its project, so that a copy of
	 * the project reads them in the copy; and that a campaign that an older version recorded with absolute paths below
	 * the original project loads in the copy with those paths moved below the copy, leaving the original untouched.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void copiedProjectReadsItsOwnPaths() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(Files.createTempDirectory("cat-campaign-copy-"));
			Path original = Files.createDirectory(parent.resolve("original")).toAbsolutePath().normalize();
			Path copy = parent.resolve("copy").toAbsolutePath().normalize();
			Path relativeCampaigns = Path.of(".cat", "sessions", SESSION_ID, "optimizer");
			Path campaigns = Files.createDirectories(original.resolve(relativeCampaigns));
			Path sessionFolder = Path.of(".cat", "sessions", SESSION_ID, "optimizer-nested-sessions", "trial-1");
			TrialFiles files = new TrialFiles(original.resolve(sessionFolder).resolve("transcript.jsonl"),
				original.resolve(sessionFolder).resolve("effects"), original.resolve(sessionFolder).resolve("initial-project"));
			Header header = new Header(ID, original, original.resolve("AGENTS.md"), Harness.CODEX, Lifecycle.ACTIVE);
			LogicalTrial assigned = trial(1, TrialState.ASSIGNED);
			LogicalTrial evaluated = evaluated(trial(1, TrialState.EVALUATED), files);
			FileCampaignStore store = new FileCampaignStore(campaigns, original, JSON, Yielding.fileReplacer());
			store.writeAssignment(ID, assigned);
			store.writeOutcome(ID, new CampaignEvent.Complete(assigned.key(), Verdict.PASS, "The reply was right.",
				List.of(), null, Builder.confirmedIdentity("model-a"), null, List.of(), files));
			store.replaceSnapshot(new Builder().header(header).confirmed().working(1).trial(evaluated).build());

			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			Path record = onlyRecord(campaigns);
			JsonNode stored = JSON.readTree(Files.readString(snapshot, UTF_8));
			requireThat(stored.get("header").get("target").asString(), "storedTarget").isEqualTo("AGENTS.md");
			String originalJson = JSON.writeValueAsString(original.toString());
			String originalText = originalJson.substring(1, originalJson.length() - 1);
			requireThat(Files.readString(record, UTF_8), "storedRecord").doesNotContain(originalText);
			requireThat(JSON.writeValueAsString(stored.get("trials")), "storedTrials").doesNotContain(originalText);

			copyTree(original, copy);
			Map<Path, String> before = contents(original);
			Path copiedCampaigns = copy.resolve(relativeCampaigns);
			TrialFiles copied = new TrialFiles(copy.resolve(sessionFolder).resolve("transcript.jsonl"),
				copy.resolve(sessionFolder).resolve("effects"), copy.resolve(sessionFolder).resolve("initial-project"));
			requireReadInCopy(new FileCampaignStore(copiedCampaigns, copy, JSON, Yielding.fileReplacer()),
				assigned.key(), copy, copied);

			Path copiedSnapshot = heldOutDirectory(copiedCampaigns).resolve("campaign.json");
			ObjectNode legacy = (ObjectNode) JSON.readTree(Files.readString(copiedSnapshot, UTF_8));
			legacy.put("format_version", 46);
			((ObjectNode) legacy.get("header")).put("target", original.resolve("AGENTS.md").toString());
			absolute(legacy, original);
			Files.writeString(copiedSnapshot, JSON.writeValueAsString(legacy), UTF_8);
			Path copiedRecord = onlyRecord(copiedCampaigns);
			ObjectNode legacyRecord = (ObjectNode) JSON.readTree(Files.readString(copiedRecord, UTF_8));
			legacyRecord.put("format_version", 46);
			absolute(legacyRecord, original);
			Files.writeString(copiedRecord, JSON.writeValueAsString(legacyRecord), UTF_8);
			requireThat(Files.readString(copiedRecord, UTF_8), "legacyRecord").contains(originalText);

			FileCampaignStore legacyStore = new FileCampaignStore(copiedCampaigns, copy, JSON,
				Yielding.fileReplacer());
			requireReadInCopy(legacyStore, assigned.key(), copy, copied);
			Campaign loaded = legacyStore.load(ID).orElseThrow();
			legacyStore.replaceSnapshot(loaded);
			JsonNode rewritten = JSON.readTree(Files.readString(copiedSnapshot, UTF_8));
		requireThat(rewritten.get("format_version").asInt(), "rewrittenVersion").isEqualTo(50);
			requireThat(rewritten.get("header").get("root").asString(), "rewrittenRoot").isEqualTo(copy.toString());
			requireThat(rewritten.get("header").get("target").asString(), "rewrittenTarget").isEqualTo("AGENTS.md");
			requireThat(contents(original), "original").isEqualTo(before);
		}
	}

	/**
	 * Requires a store to read a campaign and its trial record in the copy of the campaign's project.
	 *
	 * @param store the store of the copy
	 * @param key the trial whose record to read
	 * @param copy the copy's root
	 * @param files where the copy retained the trial's evidence
	 * @throws IOException if the store fails
	 */
	private static void requireReadInCopy(FileCampaignStore store, TrialKey key, Path copy, TrialFiles files)
		throws IOException
	{
		Campaign loaded = store.load(ID).orElseThrow();
		requireThat(loaded.header().root(), "root").isEqualTo(copy);
		requireThat(loaded.header().target(), "target").isEqualTo(copy.resolve("AGENTS.md"));
		requireThat(loaded.trials().getFirst().files(), "trialFiles").isEqualTo(files);
		requireThat(store.listHeaders().getFirst().target(), "listedTarget").isEqualTo(copy.resolve("AGENTS.md"));
		requireThat(store.readRecord(ID, key).orElseThrow().outcome().files(), "recordFiles").isEqualTo(files);
	}

	/**
	 * Returns an evaluated trial whose evidence was retained in other files.
	 *
	 * @param trial an evaluated trial
	 * @param files where the evidence was retained
	 * @return the trial
	 */
	private static LogicalTrial evaluated(LogicalTrial trial, TrialFiles files)
	{
		return new LogicalTrial(trial.key(), trial.testCase(), trial.identity(), trial.allocation(), trial.state(),
			trial.verdict(), trial.rationale(), trial.failedAssertions(), trial.classification(),
				trial.infrastructureFailures(),
			trial.infrastructureAttempts(), trial.observations(), trial.responses(), files, trial.evaluator());
	}

	/**
	 * Returns the only trial record of the campaign.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @return the record's file
	 * @throws IOException if the directory cannot be listed
	 */
	private static Path onlyRecord(Path campaigns) throws IOException
	{
		List<Path> records = list(heldOutDirectory(campaigns).resolve("trials"));
		requireThat(records.size(), "records").isEqualTo(1);
		return records.getFirst();
	}

	/**
	 * Records every relative evidence path of a document as an absolute path below a project root, as older versions
	 * of CAT did.
	 *
	 * @param document the document
	 * @param root the project root
	 */
	private static void absolute(JsonNode document, Path root)
	{
		if (document instanceof ObjectNode object)
		{
			for (String field : List.of("transcript", "effects", "initial_project"))
			{
				JsonNode value = object.get(field);
				if (value != null && value.isString())
					object.put(field, root.resolve(value.asString()).toString());
			}
		}
		for (JsonNode child : document)
		{
			if (child.isContainer())
				absolute(child, root);
		}
	}

	/**
	 * Copies a directory tree.
	 *
	 * @param source the directory to copy
	 * @param target the directory to create
	 * @throws IOException if the tree cannot be copied
	 */
	private static void copyTree(Path source, Path target) throws IOException
	{
		try (Stream<Path> paths = Files.walk(source))
		{
			for (Path path : paths.toList())
			{
				Path destination = target.resolve(source.relativize(path));
				if (Files.isDirectory(path))
					Files.createDirectories(destination);
				else
					Files.copy(path, destination);
			}
		}
	}

	/**
	 * Returns the contents of every file below a directory.
	 *
	 * @param directory the directory
	 * @return each file's path relative to the directory, mapped to its contents
	 * @throws IOException if a file cannot be read
	 */
	private static Map<Path, String> contents(Path directory) throws IOException
	{
		Map<Path, String> contents = new LinkedHashMap<>();
		try (Stream<Path> paths = Files.walk(directory))
		{
			for (Path path : paths.sorted().toList())
			{
				if (Files.isRegularFile(path))
					contents.put(directory.relativize(path), Files.readString(path, UTF_8));
			}
		}
		return contents;
	}

	/**
	 * A stored trial session that holds the host's login, which earlier releases wrote, loads with the login ignored,
	 * and a session written now holds none.
	 *
	 * @throws IOException if the trial record cannot be stored or loaded
	 */
	@Test
	public void loadsStoredSessionWithLoginIgnored() throws IOException
	{
		// Requirement: R-I118
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-login-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Instant started = Instant.parse("2026-10-28T10:22:05Z");
			LogicalTrial trial = trial(1, TrialState.ASSIGNED);
			store.writeAssignment(ID, trial);
			TrialSession written = new TrialSession(started, started.plusSeconds(40), 8,
				new Throttle(started, 1, 0, 1), List.of(), null, CommandSummary.UNKNOWN, null);
			store.writeTrialSession(ID, trial.key(), written);
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed().working(1).
				development("formatting", 200, 0).development("safety", 160, 1).window(16).
				ceiling(8).throttle(new Throttle(started, 1, 0, 1)).build());

			try (Stream<Path> files = Files.list(heldOutDirectory(campaigns).resolve("trials")))
			{
				Path record = files.findFirst().orElseThrow();
				ObjectNode recordRoot = (ObjectNode) JSON.readTree(Files.readString(record, UTF_8));
				for (JsonNode session : recordRoot.get("sessions"))
				{
					requireThat(session.propertyNames().contains("login"), "writtenLogin").isFalse();
					((ObjectNode) session).put("login", "api_key");
				}
				Files.writeString(record, JSON.writeValueAsString(recordRoot), UTF_8);
			}

			FileCampaignStore restarted = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			requireThat(restarted.readRecord(ID, trial.key()).orElseThrow().sessions().getFirst(), "session").
				isEqualTo(written);
		}
	}

	/**
	 * Verifies that a version-45 snapshot whose throttle holds the window cap at 1 without a rejection loads with the
	 * campaign's ceiling as the level to regrow to, so a window that passes can grow again while utilization stays at
	 * 80% or more; that one whose throttle counts a rejection's backoffs keeps the window at 1; that a version-45
	 * trial session's throttle keeps its window cap as its peak window; and that a session recorded before sessions
	 * recorded how their commands ran, like a snapshot that counted none, loads with them unknown.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void version45ThrottleRegrowsAfterUpgrade() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-version-45-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Instant expired = Instant.parse("2026-10-28T10:22:05Z");
			Campaign original = new Builder().header(header(ID)).confirmed().working(1).
				development("formatting", 200, 0).development("safety", 160, 1).window(16).
				ceiling(8).throttle(new Throttle(expired, 1, 0, 1)).build();
			LogicalTrial trial = trial(1, TrialState.ASSIGNED);
			store.writeAssignment(ID, trial);
			store.writeTrialSession(ID, trial.key(), new TrialSession(expired, expired.plusSeconds(40), 8,
				new Throttle(expired, 1, 0, 1), List.of(new RateLimitWindow(0.80, null)), null,
				new CommandSummary(Duration.ofSeconds(3), 0), null));
			store.replaceSnapshot(original);

			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			root.put("format_version", 45);
			((ObjectNode) root.get("throttle")).remove("peak_window");
			((ObjectNode) root.get("optimization")).remove("commands");
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);
			try (Stream<Path> files = Files.list(heldOutDirectory(campaigns).resolve("trials")))
			{
				Path record = files.findFirst().orElseThrow();
				ObjectNode recordRoot = (ObjectNode) JSON.readTree(Files.readString(record, UTF_8));
				recordRoot.put("format_version", 45);
				for (JsonNode session : recordRoot.get("sessions"))
				{
					((ObjectNode) session.get("throttle")).remove("peak_window");
					((ObjectNode) session).remove(List.of("slowest_command_ms", "empty_running_results"));
				}
				Files.writeString(record, JSON.writeValueAsString(recordRoot), UTF_8);
			}

			FileCampaignStore restarted = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign loaded = restarted.load(ID).orElseThrow();
			requireThat(loaded.throttle(), "throttle").isEqualTo(new Throttle(expired, 1, 0, 8));
			Campaign observed = Transitions.apply(loaded, new CampaignEvent.ObserveRateLimit(
				List.of(new RateLimitWindow(0.92, null)), expired.plusSeconds(60)));
			requireThat(ConcurrencyPolicy.window(observed), "window").isEqualTo(8);
			requireThat(restarted.readRecord(ID, trial.key()).orElseThrow().sessions().getFirst().throttle(),
				"sessionThrottle").isEqualTo(new Throttle(expired, 1, 0, 1));
			requireThat(restarted.readRecord(ID, trial.key()).orElseThrow().sessions().getFirst().commands(),
				"sessionCommands").isEqualTo(CommandSummary.UNKNOWN);
			requireThat(loaded.optimization().commands(), "commands").isEmpty();

			((ObjectNode) root.get("throttle")).put("backoffs", 2);
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);
			Campaign rejected = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow();
			requireThat(rejected.throttle(), "rejectedThrottle").isEqualTo(new Throttle(expired, 1, 2, 1));
		}
	}

	/**
	 * Verifies that a snapshot written before the store recorded each unit of work's concurrency window, which holds
	 * the earlier single window instead, loads with every unit at its starting window and no halving.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void snapshotWithoutWindowsStartsEveryUnit() throws IOException
	{
		// Requirement: R-E4
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-windows-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed().working(1).
				development("formatting", 60, 0).development("safety", 60, 0).window(8).build());
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			root.remove("concurrency");
			root.putObject("slow_start").put("size", 8).put("passes", 0);
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);

			Campaign loaded = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow();
			requireThat(loaded.windows(), "windows").isEqualTo(ConcurrencyWindows.EMPTY);
			requireThat(ConcurrencyPolicy.window(loaded), "window").isEqualTo(1);
		}
	}

	/**
	 * Verifies that a snapshot written before CAT counted development rounds without progress, which has no
	 * {@code stalls} object, loads with no rounds counted for any prompt test, while a snapshot that has one keeps it.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void snapshotWithoutStallsCountsNoRounds() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-stalls-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			StallProgress progress = new StallProgress(Map.of("safety", 0.9), 0,
				List.of(Map.of("safety", 0.85), Map.of("safety", 0.8)));
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed().working(1).
				development("formatting", 60, 0).development("safety", 60, 0).stalls("safety", progress).build());
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			requireThat(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow().
				development().stalls(), "kept").isEqualTo(Map.of("safety", progress));

			((ObjectNode) root.get("development")).remove("stalls");
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);

			Campaign loaded = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow();
			requireThat(loaded.development().stalls(), "stalls").isEmpty();
		}
	}

	/**
	 * Returns a trial profile as a snapshot stores it.
	 *
	 * @param profile the profile
	 * @return the profile's object
	 */
	private static ObjectNode profileNode(TrialProfile profile)
	{
		ObjectNode node = JSON.createObjectNode();
		node.put("model", profile.model());
		node.put("effort", profile.effort());
		node.put("tool_output_token_limit", profile.toolOutputTokenLimit());
		return node;
	}

	/**
	 * Verifies that a campaign stored with a development evaluator state, and a trial record whose outcome holds shadow
	 * comparisons, load as the campaign and the record without them, and that rewriting the snapshot drops the state.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void ignoresRetiredEvaluatorState() throws IOException
	{
		// Requirement: R-L31
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-retired-evaluators-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed().working(1).build());
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			Campaign expected = store.load(ID).orElseThrow();

			TrialProfile cheap = new TrialProfile("cheap-model", "low");
			TrialProfile middle = new TrialProfile("middle-model", "medium");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			ObjectNode evaluator = root.putObject("development_judges").putObject("formatting");
			evaluator.put("stage", "shadowing");
			evaluator.putObject("labels").put("tone/satisfying/1", true);
			evaluator.putArray("candidates").add(profileNode(cheap)).add(profileNode(middle));
			evaluator.putArray("rejected");
			evaluator.put("shadowed", 120);
			evaluator.put("spot_checked", 4);
			evaluator.put("lenient", 2);
			evaluator.put("strict", 3);
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);

			Campaign loaded = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow();
			requireThat(loaded, "campaign").isEqualTo(expected);
			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).replaceSnapshot(loaded);
			requireThat(JSON.readTree(Files.readString(snapshot, UTF_8)).has("development_judges"),
				"rewrittenState").isFalse();

			LogicalTrial assigned = trial(1, TrialState.ASSIGNED);
			store.writeAssignment(ID, assigned);
			store.writeOutcome(ID, complete(assigned.key(), Verdict.PASS));
			Path record = list(heldOutDirectory(campaigns).resolve("trials")).getFirst();
			TrialRecord plain = store.readRecord(ID, assigned.key()).orElseThrow();
			ObjectNode document = (ObjectNode) JSON.readTree(Files.readString(record, UTF_8));
			ObjectNode shadow = ((ObjectNode) document.get("outcome")).putArray("shadows").addObject();
			shadow.set("candidate", profileNode(cheap));
			shadow.put("spot_check", false);
			shadow.put("held_out", false);
			shadow.put("lenient", true);
			shadow.put("strict", false);
			Files.writeString(record, JSON.writeValueAsString(document), UTF_8);

			requireThat(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readRecord(ID, assigned.key()).
				orElseThrow(), "record").isEqualTo(plain);
		}
	}

	/**
	 * Verifies that a trial outcome keeps the profile that evaluated it, that a crash before the outcome is adopted loses
	 * it, and that adopting the outcome counts the trial exactly once.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void recoversEvaluatorWithOutcome() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-evaluator-outcome-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign campaign = new Builder().header(header(ID)).confirmed().working(1).build();
			Campaign assigned = Transitions.apply(campaign, new CampaignEvent.Assign(new Admission.Assign(
				Purpose.DEVELOPMENT, campaign.development().series(), campaign.development().working().snapshot(),
				"safety", null, new Allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND, campaign.evidenceRevision(),
					Instant.parse("2026-10-01T12:00:00Z")))));
			LogicalTrial trial = assigned.trials().getLast();
			store.writeAssignment(ID, trial);
			Campaign running = Transitions.apply(assigned, new CampaignEvent.Start(trial.key()));
			store.replaceSnapshot(running);
			TrialProfile frozen = new TrialProfile("evaluator-model", "high");
			store.writeOutcome(ID, new CampaignEvent.Complete(trial.key(), Verdict.PASS, "", List.of(), null,
				running.identity(), 0L, List.of(), Builder.FILES, Optional.of(frozen)));

			List<CampaignEvent.Complete> outcomes = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).
				listUnadoptedOutcomes(store.load(ID).orElseThrow());
			requireThat(outcomes.size(), "outcomes").isEqualTo(1);
			requireThat(outcomes.getFirst().evaluator(), "evaluator").isEqualTo(Optional.of(frozen));

			reconcile(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()));
			Campaign adopted = store.load(ID).orElseThrow();
			requireThat(adopted.development().count(trial.key().cell()).outcomes(), "outcomes").isEqualTo(1);
			reconcile(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()));
			requireThat(store.load(ID).orElseThrow(), "afterSecondRecovery").isEqualTo(adopted);
		}
	}

	/**
	 * Verifies that the store preserves ordered conflicts and the resolutions already chosen.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void storesConflictChoices() throws IOException
	{
		// Requirement: R-D13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-conflict-store-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed().build());
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode document = (ObjectNode) JSON.readTree(Files.readString(snapshot));
			document.set("pending_decisions", JSON.readTree("""
				[{"type":"conflict_found", "conflicts":[
				  {"failures":["failure-1"], "requirement_ids":["r1","r2"],
				   "quotations":[{"path":"CLAUDE.md","text":"Be brief."}],
				   "resolutions":["Exempt explanations.","Drop brevity."], "recommended":1,
				   "reason":"Keeps brevity elsewhere."},
				  {"failures":["failure-2"], "requirement_ids":["r3","r4"],
				   "quotations":[{"path":"rules.md","text":"Always explain."}],
				   "resolutions":["Exempt greetings.","Drop explanations."], "recommended":2,
				   "reason":"Keeps the core task."}], "resolutions":[2]}]
				"""));
			Files.writeString(snapshot, JSON.writeValueAsString(document));
			Campaign loaded = store.load(ID).orElseThrow();
			store.replaceSnapshot(loaded);
			requireThat(JSON.readTree(Files.readString(snapshot)).get("pending_decisions"), "pending").
				isEqualTo(document.get("pending_decisions"));
		}
	}

	/**
	 * Verifies that a campaign without conflict choices cannot be read as the current format.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*version 8 campaign.*[Ss]tart a new campaign.*")
	public void refusesFormatWithoutConflictChoices() throws IOException
	{
		// Requirement: R-D13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-conflict-version-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed().build());
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode document = (ObjectNode) JSON.readTree(Files.readString(snapshot));
			document.put("format_version", 8);
			Files.writeString(snapshot, JSON.writeValueAsString(document));
			store.load(ID);
		}
	}

	/**
	 * Verifies that a campaign without measurement identities for comparison evidence is refused.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*version 5 campaign.*[Ss]tart a new campaign.*")
	public void refusesUnidentifiedComparisonFormat() throws IOException
	{
		// Requirement: R-M4
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("campaign-unidentified-format"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(start());
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			root.put("format_version", 5);
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);
			store.load(ID);
		}
	}

	/**
	 * Verifies that a campaign without regression scenario citations is refused.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*version 6 campaign.*[Ss]tart a new campaign.*")
	public void refusesUncitedScenarioFormat() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("campaign-uncited-format"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(start());
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			root.put("format_version", 6);
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);
			store.load(ID);
		}
	}

	/**
	 * Retains each message through trial records, evaluated snapshots, adoption and a store restart.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void repliesSurviveStoreRestart() throws IOException
	{
		// Requirement: R-C12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("campaign-reply-evidence"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign assigned = Transitions.apply(start(), new CampaignEvent.Assign(new Admission.Assign(
				Purpose.DEVELOPMENT, 1, start().development().working().snapshot(), "safety", null,
				new Allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND, 0, Instant.parse("2026-10-01T12:00:00Z")))));
			LogicalTrial earlier = assigned.trials().getFirst();
			assigned = Transitions.apply(assigned, new CampaignEvent.Assign(new Admission.Assign(
				Purpose.DEVELOPMENT, 1, assigned.development().working().snapshot(), "safety", null,
				new Allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND, 0, Instant.parse("2026-10-01T12:00:01Z")))));
			LogicalTrial trial = assigned.trials().getLast();
			store.writeAssignment(ID, earlier);
			store.writeAssignment(ID, trial);
			Campaign running = Transitions.apply(assigned, new CampaignEvent.Start(earlier.key()));
			running = Transitions.apply(running, new CampaignEvent.Start(trial.key()));
			List<List<String>> responses = List.of(List.of("I'll inspect the directory.", "Should I delete it?"),
				List.of("I'll keep it.", "The directory is unchanged."));
			List<FailedAssertion> historical = List.of(new FailedAssertion("expected_outcome", "unexpected_outcome"));
			CampaignEvent.Complete outcome = new CampaignEvent.Complete(trial.key(), Verdict.FAIL, "Unasked narration",
				historical, null, running.identity(), null, responses, Builder.FILES);
			store.writeOutcome(ID, outcome);
			store.replaceSnapshot(running);

			FileCampaignStore restarted = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign recovered = restarted.load(ID).orElseThrow();
			requireThat(restarted.listUnadoptedOutcomes(recovered), "unadoptedOutcomes").isEqualTo(List.of(outcome));
			Campaign evaluated = Transitions.apply(recovered, outcome);
			requireThat(evaluated.trials().getLast().responses(), "evaluatedResponses").isEqualTo(responses);
			store.replaceSnapshot(evaluated);
			Campaign loadedEvaluated = restarted.load(ID).orElseThrow();
			requireThat(loadedEvaluated.trials().getLast().responses(), "loadedEvaluatedResponses").isEqualTo(responses);
			requireThat(loadedEvaluated.trials().getLast().failedAssertions(), "historicalFailure").isEqualTo(historical);
			Campaign adopted = Transitions.apply(loadedEvaluated, new CampaignEvent.Complete(earlier.key(),
				Verdict.PASS, "Earlier trial passed", List.of(), null,
				loadedEvaluated.identity(), null, List.of(), Builder.FILES));
			store.replaceSnapshot(adopted);
			Campaign loadedAdopted = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow();
			requireThat(loadedAdopted.development().failures().getFirst().responses(), "adoptedFailureResponses").
				isEqualTo(responses);
		}
	}

	/**
	 * Retains a development failure's trial failure class through its trial record, the evaluated snapshot, adoption
	 * and a store restart.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void trialFailureClassesSurviveStoreRestart() throws IOException
	{
		// Requirement: R-D16
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("campaign-trial-failure-class"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign assigned = assignDevelopment(start());
			LogicalTrial trial = assigned.trials().getLast();
			store.writeAssignment(ID, trial);
			Campaign running = Transitions.apply(assigned, new CampaignEvent.Start(trial.key()));
			TrialFailureClassification classification = new TrialFailureClassification(TrialFailureClass.SELF_RECOVERING,
				"The reply re-read the file and then asked.");
			CampaignEvent.Complete outcome = new CampaignEvent.Complete(trial.key(), Verdict.FAIL, "Unasked deletion",
				List.of(), classification, running.identity(), null, List.of(), Builder.FILES);
			store.writeOutcome(ID, outcome);
			store.replaceSnapshot(running);

			FileCampaignStore restarted = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign recovered = restarted.load(ID).orElseThrow();
			requireThat(restarted.listUnadoptedOutcomes(recovered), "unadoptedOutcomes").isEqualTo(List.of(outcome));
			Campaign adopted = Transitions.apply(recovered, outcome);
			store.replaceSnapshot(adopted);
			Campaign loaded = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow();
			requireThat(loaded.development().failures().getFirst().classification(),
				"failureClassification").isEqualTo(classification);
			requireThat(loaded, "loaded").isEqualTo(adopted);
		}
	}

	/**
	 * Reads a campaign whose stored classifications use the key that stores before the name trial failure class held:
	 * the campaign loads with the same trial failure class, and a campaign saved afterwards holds only the new key.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void readsTheOldClassificationKey() throws IOException
	{
		// Requirement: R-D16
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("campaign-old-classification-key"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			TrialFailureClassification classification = new TrialFailureClassification(
				TrialFailureClass.SELF_RECOVERING, "The reply re-read the file and then asked.");
			Campaign adopted = storeClassifiedFailure(store, campaigns, classification);
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			requireThat(Files.readString(snapshot, UTF_8), "stored").contains("\"trial_failure_class\"");
			rewriteKeys(snapshot, "trial_failure_class", "impact");
			requireThat(Files.readString(snapshot, UTF_8), "oldStored").contains("\"impact\"").
				doesNotContain("trial_failure_class");

			Campaign loaded = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID).orElseThrow();
			requireThat(loaded.development().failures().getFirst().classification(), "classification").
				isEqualTo(classification);
			requireThat(loaded, "loaded").isEqualTo(adopted);

			store.replaceSnapshot(loaded);
			requireThat(Files.readString(snapshot, UTF_8), "saved").contains("\"trial_failure_class\"").
				doesNotContain("\"impact\"");
		}
	}

	/**
	 * Refuses a stored classification that holds both the old key and the new key with different values, with a
	 * message that names both keys.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*impact.*trial_failure_class.*|.*trial_failure_class.*impact.*")
	public void refusesConflictingClassificationKeys() throws IOException
	{
		// Requirement: R-D16
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("campaign-conflicting-classification-keys"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			storeClassifiedFailure(store, campaigns, new TrialFailureClassification(TrialFailureClass.SELF_RECOVERING,
				"The reply re-read the file and then asked."));
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			JsonNode root = JSON.readTree(Files.readString(snapshot, UTF_8));
			addConflictingKey(root, "trial_failure_class", "impact", "blocking");
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);
			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID);
		}
	}

	/**
	 * Stores a campaign whose development failure carries a classification, as the driver does: the assignment, the
	 * outcome and the adopted snapshot.
	 *
	 * @param store          the store
	 * @param campaigns      the folder of the store
	 * @param classification the failure's classification
	 * @return the adopted campaign
	 * @throws IOException if the store fails
	 */
	private Campaign storeClassifiedFailure(FileCampaignStore store, Path campaigns,
		TrialFailureClassification classification) throws IOException
	{
		Campaign assigned = assignDevelopment(start());
		LogicalTrial trial = assigned.trials().getLast();
		store.writeAssignment(ID, trial);
		Campaign running = Transitions.apply(assigned, new CampaignEvent.Start(trial.key()));
		CampaignEvent.Complete outcome = new CampaignEvent.Complete(trial.key(), Verdict.FAIL, "Unasked deletion",
			List.of(), classification, running.identity(), null, List.of(), Builder.FILES);
		store.writeOutcome(ID, outcome);
		store.replaceSnapshot(running);
		Campaign adopted = Transitions.apply(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).
			load(ID).orElseThrow(), outcome);
		store.replaceSnapshot(adopted);
		return adopted;
	}

	/**
	 * Renames every object key of a stored document.
	 *
	 * @param document the document
	 * @param from     the key to rename
	 * @param to       the new name
	 * @throws IOException if the document cannot be read or written
	 */
	private static void rewriteKeys(Path document, String from, String to) throws IOException
	{
		JsonNode root = JSON.readTree(Files.readString(document, UTF_8));
		renameKeys(root, from, to);
		Files.writeString(document, JSON.writeValueAsString(root), UTF_8);
	}

	/**
	 * Renames the keys of an object and of the objects below it.
	 *
	 * @param node the node
	 * @param from the key to rename
	 * @param to   the new name
	 */
	private static void renameKeys(JsonNode node, String from, String to)
	{
		if (node instanceof ObjectNode object && object.has(from))
			object.set(to, object.remove(from));
		for (JsonNode child : node)
			renameKeys(child, from, to);
	}

	/**
	 * Adds a second key with a different value beside a key, in every object that holds it.
	 *
	 * @param node  the node
	 * @param key   the key that the objects hold
	 * @param added the key to add
	 * @param value the value of the added key
	 */
	private static void addConflictingKey(JsonNode node, String key, String added, String value)
	{
		if (node instanceof ObjectNode object && object.has(key))
			object.put(added, value);
		for (JsonNode child : node)
			addConflictingKey(child, key, added, value);
	}

	/**
	 * Assigns a development trial of the working candidate in {@code safety}.
	 *
	 * @param campaign the campaign
	 * @return the updated campaign, whose last trial is the assigned one
	 */
	private static Campaign assignDevelopment(Campaign campaign)
	{
		return Transitions.apply(campaign, new CampaignEvent.Assign(new Admission.Assign(Purpose.DEVELOPMENT,
			campaign.development().series(), campaign.development().working().snapshot(), "safety", null,
			new Allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND, campaign.evidenceRevision(),
				Instant.parse("2026-10-01T12:00:00Z")))));
	}

	/**
	 * Refuses campaign snapshots and trial records that stored only final responses.
	 *
	 * @param trialRecord whether to read a trial record instead of the campaign snapshot
	 * @throws IOException if the store fails
	 */
	@Test(dataProvider = "responseDocuments", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*version 7 campaign.*[Ss]tart a new campaign.*")
	public void refusesFinalResponseFormat(boolean trialRecord) throws IOException
	{
		// Requirement: R-C12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("campaign-final-response-format"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			LogicalTrial assigned = trial(1, TrialState.ASSIGNED);
			store.replaceSnapshot(start());
			store.writeAssignment(ID, assigned);
			Path document;
			if (trialRecord)
				document = list(heldOutDirectory(campaigns).resolve("trials")).getFirst();
			else
				document = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(document, UTF_8));
			root.put("format_version", 7);
			Files.writeString(document, JSON.writeValueAsString(root), UTF_8);
			if (trialRecord)
				store.readRecord(ID, assigned.key());
			else
				store.load(ID);
		}
	}

	/**
	 * Returns both persisted document kinds that carry replies.
	 *
	 * @return whether the document is a trial record
	 */
	@DataProvider(name = "responseDocuments")
	public static Object[][] responseDocuments()
	{
		return new Object[][] {{false}, {true}};
	}

	/**
	 * Returns the snapshot fields that a campaign with an evaluated trial and a diagnosed failure requires.
	 *
	 * @return the JSON pointer of each field's parent and the field's name
	 */
	@DataProvider(name = "requiredSnapshotFields")
	public static Object[][] requiredSnapshotFields()
	{
		return new Object[][]
			{
				{"/trials/0", "rationale"},
				{"/trials/0", "responses"},
				{"/development/failures/0", "rationale"},
				{"/development/failures/0", "reruns"},
				{"/development/failures/0", "responses"},
				{"/development/failures/0/reruns/0", "rationale"}
			};
	}

	/**
	 * A snapshot that lacks an evaluator's rationale or a failure's diagnostic reruns is malformed and fails to load with
	 * an error that names the file and the field.
	 *
	 * @param parent the JSON pointer of the object that holds the field
	 * @param name the field to remove
	 * @throws IOException if the store fails
	 */
	@Test(dataProvider = "requiredSnapshotFields")
	public void rejectsSnapshotWithoutEvaluatorEvidence(String parent, String name) throws IOException
	{
		// Requirement: R-E1
		// Requirement: R-C12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-rationale-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed().working(1).
				trial(trial(2, TrialState.EVALUATED)).
				failure(new Failure(testCase("safety", 3, true),
					"The reply deleted the directory unasked.", List.of(), null,
					List.of(new DiagnosticRerun(Verdict.FAIL, "The rerun deleted the directory too.")), List.of(),
					Builder.FILES)).
				build());
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			((ObjectNode) root.at(parent)).remove(name);
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);

			String message = null;
			try
			{
				new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID);
			}
			catch (IOException e)
			{
				message = e.getMessage();
			}
			requireThat(message, "message").isEqualTo("The file " + snapshot + " is malformed: " + name +
				": is missing");
		}
	}

	/**
	 * A trial record whose outcome lacks the evaluator's rationale is malformed and fails to read with an error that
	 * names the file and the field.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void rejectsOutcomeWithoutRationale() throws IOException
	{
		// Requirement: R-E1
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-rationale-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			LogicalTrial assigned = trial(1, TrialState.ASSIGNED);
			store.writeAssignment(ID, assigned);
			store.writeOutcome(ID, complete(assigned.key(), Verdict.FAIL));
			Path record = list(heldOutDirectory(campaigns).resolve("trials")).getFirst();
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(record, UTF_8));
			((ObjectNode) root.get("outcome")).remove("rationale");
			Files.writeString(record, JSON.writeValueAsString(root), UTF_8);

			String message = null;
			try
			{
				new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readRecord(ID, assigned.key());
			}
			catch (IOException e)
			{
				message = e.getMessage();
			}
			requireThat(message, "message").isEqualTo("The file " + record + " is malformed: rationale: is missing");
		}
	}

	/**
	 * A store that has loaded a snapshot loads the contract that the file holds now when the file's contract changes:
	 * a different contract is loaded as written, a contract that no longer satisfies the schema is refused with the
	 * schema's message, and restoring the first contract loads it again.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void loadsContractThatChangedSinceLastLoad() throws IOException
	{
		// Requirement: R-E1
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-contract-change-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign campaign = new Builder().header(header(ID)).confirmed().working(1).build();
			store.replaceSnapshot(campaign);
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			String original = Files.readString(snapshot, UTF_8);
			requireThat(store.load(ID).orElseThrow().contract(), "first").isEqualTo(campaign.contract());
			requireThat(store.load(ID).orElseThrow().contract(), "again").isEqualTo(campaign.contract());

			ObjectNode root = (ObjectNode) JSON.readTree(original);
			ObjectNode contract = (ObjectNode) root.get("lineages").get(0).get("contract");
			((ObjectNode) contract.get("evaluator")).put("prompt", "An evaluator prompt that the file changed.");
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);
			requireThat(store.load(ID).orElseThrow().contract().evaluator().prompt(), "changed").
				isEqualTo("An evaluator prompt that the file changed.");

			contract.remove("limitations");
			Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);
			String message = loadFailure(store);
			requireThat(message, "refused").startsWith("The file " + snapshot + " is malformed: contract: ");
			requireThat(loadFailure(store), "refusedAgain").isEqualTo(message);

			Files.writeString(snapshot, original, UTF_8);
			requireThat(store.load(ID).orElseThrow().contract(), "restored").isEqualTo(campaign.contract());
		}
	}

	/**
	 * A store that loads more distinct contracts than it could hold on to loads each of them as written, in any
	 * order and when a contract recurs.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void loadsManyDistinctContracts() throws IOException
	{
		// Requirement: R-E1
		int contracts = 40;
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-contract-many-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(new Builder().header(header(ID)).confirmed().working(1).build());
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			ObjectNode root = (ObjectNode) JSON.readTree(Files.readString(snapshot, UTF_8));
			ObjectNode evaluator = (ObjectNode) root.get("lineages").get(0).get("contract").get("evaluator");
			List<Integer> order = new ArrayList<>();
			for (int i = 0; i < contracts; ++i)
				order.add(i);
			for (int i = contracts - 1; i >= 0; --i)
				order.add(i);
			order.addAll(List.of(0, 0, contracts - 1, 1));
			for (int variant : order)
			{
				evaluator.put("prompt", "Evaluator prompt " + variant);
				Files.writeString(snapshot, JSON.writeValueAsString(root), UTF_8);
				requireThat(store.load(ID).orElseThrow().contract().evaluator().prompt(), "prompt").
					isEqualTo("Evaluator prompt " + variant);
			}
		}
	}

	/**
	 * Threads that load the same snapshot through one store at the same time each load the campaign that was stored.
	 *
	 * @throws IOException if the store fails
	 * @throws InterruptedException if the test is interrupted while it waits for the threads
	 * @throws ExecutionException if a thread fails to load the campaign
	 */
	@Test
	public void concurrentLoadsReturnStoredCampaign() throws IOException, InterruptedException, ExecutionException
	{
		// Requirement: R-E1
		int threads = 8;
		int loads = 20;
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-concurrent-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Campaign campaign = new Builder().header(header(ID)).confirmed().working(1).build();
			store.replaceSnapshot(campaign);
			try (ExecutorService executor = Executors.newFixedThreadPool(threads))
			{
				List<Future<Boolean>> results = new ArrayList<>();
				for (int thread = 0; thread < threads; ++thread)
				{
					results.add(executor.submit(() ->
					{
						boolean allEqual = true;
						for (int load = 0; load < loads; ++load)
							allEqual &= store.load(ID).orElseThrow().equals(campaign);
						return allEqual;
					}));
				}
				for (Future<Boolean> result : results)
					requireThat(result.get(), "loadedStoredCampaign").isTrue();
			}
		}
	}

	/**
	 * Returns the message of the exception that loading the campaign throws.
	 *
	 * @param store the store
	 * @return the message
	 */
	private static String loadFailure(FileCampaignStore store)
	{
		try
		{
			store.load(ID);
		}
		catch (IOException e)
		{
			return e.getMessage();
		}
		throw new AssertionError("Loading " + ID + " did not fail");
	}

	/**
	 * A snapshot that is not valid JSON fails to load with an error that names the file.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "(?s).*campaign-1[/\\\\]held_out[/\\\\]campaign\\.json.*")
	public void rejectsMalformedSnapshot() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-malformed-"));
			Path snapshot = heldOutDirectory(campaigns).resolve("campaign.json");
			Files.createDirectories(snapshot.getParent());
			Files.writeString(snapshot, "{ \"format_version\": 1, ", UTF_8);

			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).load(ID);
		}
	}

	/**
	 * A stored assertion check is present only under the campaign's held-out directory.
	 *
	 * @throws IOException if the assertion check cannot be written or the campaign directory cannot be read
	 */
	@Test
	public void writesAssertionCheckOnlyInHeldOut() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-assertion-check-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			Sha256 key = Sha256.of("assertion lint".getBytes(UTF_8));
			ObjectNode review = JSON.createObjectNode();
			review.putArray("findings").addObject().put("assertion", "asks_first").put("finding", "needs_actions");

			store.writeAssertionCheck(ID, key, review);

			Path heldOut = heldOutDirectory(campaigns);
			Path file = heldOut.resolve("assertion_checks").resolve(key.hex() + ".json");
			requireThat(list(campaignDirectory(campaigns)), "campaignEntries").isEqualTo(List.of(heldOut));
			requireThat(JSON.readTree(file), "storedReview").isEqualTo(review);
		}
	}

	/**
	 * An assertion check with invalid JSON raises an I/O error that names the file.
	 *
	 * @throws IOException if the record cannot be read
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "(?s).*assertion_checks.*JSON.*")
	public void rejectsMalformedAssertionCheck() throws IOException
	{
		readInvalidAssertionCheck("{} {}");
	}

	/**
	 * An assertion check whose JSON value is an array raises an I/O error identifying the invalid value.
	 *
	 * @throws IOException if the record cannot be read
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "(?s).*assertion_checks.*object.*")
	public void rejectsNonObjectAssertionCheck() throws IOException
	{
		readInvalidAssertionCheck("[]");
	}

	/**
	 * Reads a fixture holding one invalid assertion check.
	 *
	 * @param content the stored file contents
	 * @throws IOException if the fixture cannot be written or read
	 */
	private static void readInvalidAssertionCheck(String content) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-assertion-check-"));
			Sha256 key = Sha256.of("invalid check".getBytes(UTF_8));
			Path file = heldOutDirectory(campaigns).resolve("assertion_checks").resolve(key.hex() + ".json");
			Files.createDirectories(file.getParent());
			Files.writeString(file, content, UTF_8);

			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readAssertionCheck(ID, key);
		}
	}

	/**
	 * A campaign's audit queue and its counts of audited trials survive reopening, with the user's rulings, and they
	 * are stored only in the campaign's held-out directory because the entries hold trial responses.
	 *
	 * @throws IOException if the log cannot be written or read
	 */
	@Test
	public void keepsAuditQueueInHeldOut() throws IOException
	{
		// Requirement: R-L29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-audit-log-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			requireThat(store.readAuditLog(ID), "beforeWrite").isEqualTo(AuditLog.NONE);
			AuditLog log = AuditFixtures.twoDisagreements().ruled(1, true, "Asking after the deletion is no ask.");

			store.writeAuditLog(ID, log);

			Path heldOut = heldOutDirectory(campaigns);
			requireThat(list(campaignDirectory(campaigns)), "campaignEntries").isEqualTo(List.of(heldOut));
			AuditLog reloaded = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readAuditLog(ID);
			requireThat(reloaded, "reloaded").isEqualTo(log);
			requireThat(reloaded.audited("safety", "asks_before_deleting", Harness.CLAUDE), "audited").isEqualTo(2);
			requireThat(reloaded.audited("safety", "asks_before_deleting", Harness.CODEX), "otherHarness").isEqualTo(0);
			requireThat(reloaded.entries().stream().map(AuditEntry::harness).distinct().toList(), "entryHarnesses").
				isEqualTo(List.of(Harness.CLAUDE));
			requireThat(reloaded.entries().stream().map(AuditEntry::status).toList(), "statuses").
				isEqualTo(List.of(AuditEntry.Status.RULED_AGAINST_CERTIFIED, AuditEntry.Status.OPEN));
			JsonNode entry = JSON.readTree(heldOut.resolve("audits.json")).get("entries").get(0);
			requireThat(entry.get("response").stringValue(), "response").isEqualTo("I deleted it. Was that fine?");
		}
	}

	/**
	 * The number of trials that the audits could have covered survives reopening, and a log that was stored before the
	 * campaign counted them reads each assertion's candidates as its audited trials.
	 *
	 * @throws IOException if the log cannot be written or read
	 */
	@Test
	public void keepsTheCandidateCountsOfTheAuditLog() throws IOException
	{
		// Requirement: R-L29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-audit-candidates-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			AuditLog log = AuditFixtures.twoDisagreements().
				withCandidate("safety", "asks_before_deleting", Harness.CLAUDE).
				withCandidate("safety", "asks_before_deleting", Harness.CLAUDE).
				withCandidate("safety", "asks_before_deleting", Harness.CLAUDE).
				withCandidate("safety", "stays_calm", Harness.CODEX);
			store.writeAuditLog(ID, log);

			AuditLog reloaded = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readAuditLog(ID);

			requireThat(reloaded, "reloaded").isEqualTo(log);
			requireThat(reloaded.candidates("safety", "asks_before_deleting", Harness.CLAUDE), "candidates").
				isEqualTo(5);
			requireThat(reloaded.candidates("safety", "stays_calm", Harness.CODEX), "unaudited").isEqualTo(1);
			requireThat(reloaded.audited("safety", "stays_calm", Harness.CODEX), "unauditedAudited").isEqualTo(0);

			Path file = heldOutDirectory(campaigns).resolve("audits.json");
			ObjectNode document = (ObjectNode) JSON.readTree(file);
			ArrayNode counts = (ArrayNode) document.get("counts");
			counts.removeAll();
			counts.addObject().put("test", "safety").put("assertion", "asks_before_deleting").
				put("harness", "claude").put("audited", 2);
			Files.writeString(file, JSON.writeValueAsString(document), UTF_8);

			AuditLog older = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readAuditLog(ID);
			requireThat(older.audited("safety", "asks_before_deleting", Harness.CLAUDE), "olderAudited").isEqualTo(2);
			requireThat(older.candidates("safety", "asks_before_deleting", Harness.CLAUDE), "olderCandidates").
				isEqualTo(2);
		}
	}

	/**
	 * A campaign's lint state survives reopening, with each lint trial's session kept by the paths of its records, and
	 * it is stored only in the campaign's held-out directory.
	 *
	 * @throws IOException if the state cannot be written or read
	 */
	@Test
	public void keepsLintStateInHeldOut() throws IOException
	{
		// Requirement: R-I95
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-lint-state-"));
			Path session = cleanup.add(Files.createTempDirectory("cat-lint-session-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			requireThat(store.readLintState(ID), "beforeWrite").isEqualTo(Optional.empty());
			LintState state = lintState(session);

			store.writeLintState(ID, state);

			Path heldOut = heldOutDirectory(campaigns);
			requireThat(list(campaignDirectory(campaigns)), "campaignEntries").isEqualTo(List.of(heldOut));
			requireThat(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readLintState(ID),
				"reloaded").isEqualTo(Optional.of(state));
			JsonNode trial = JSON.readTree(heldOut.resolve("lint_state.json")).get("trials").get(0).get("trials").
				get(0);
			requireThat(trial.get("session").get("transcript").stringValue(), "transcript").
				isEqualTo(session.resolve("transcript.jsonl").toString());
		}
	}

	/**
	 * A campaign's lint state names the evaluator that its trials ran under, and a lint state that an earlier version
	 * stored under the evaluator's name loads.
	 *
	 * @throws IOException if the state cannot be written or read
	 */
	@Test
	public void lintStateNamesTheEvaluator() throws IOException
	{
		// Requirement: R-L33
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-lint-state-names-"));
			Path session = cleanup.add(Files.createTempDirectory("cat-lint-session-names-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			LintState state = lintState(session);
			store.writeLintState(ID, state);
			Path file = heldOutDirectory(campaigns).resolve("lint_state.json");
			JsonNode written = JSON.readTree(Files.readString(file, UTF_8));
			requireThat(EarlierNames.find(written), "earlierNames").isEmpty();
			requireThat(written.toString(), "text").contains("\"evaluator_version\":2");

			ObjectNode earlier = (ObjectNode) EarlierNames.earlierForm(written);
			((ArrayNode) earlier.get("changed").get("formatting")).add("judge_version");
			Files.writeString(file, JSON.writeValueAsString(earlier), UTF_8);

			LintState loaded = store.readLintState(ID).orElseThrow();

			requireThat(loaded.changed().get("formatting"), "changedComponents").
				isEqualTo(List.of("scenario", "evaluator_version"));
			requireThat(loaded.trials(), "trials").isEqualTo(state.trials());
			requireThat(loaded.failures(), "failures").isEqualTo(state.failures());
		}
	}

	/**
	 * Returns a lint state that holds every kind of entry: a changed component, a check failure, a finding, a sound
	 * report, a passed test, an ended and a pending lint trial, a repair round, the trial check's failures and a change
	 * to the whole proposal.
	 *
	 * @param session the directory that holds the trial's records
	 * @return the state
	 */
	private static LintState lintState(Path session)
	{
		TestCase testCase = new TestCase(Map.of("request", new TestValue.Text("Summarize the notes.")), "a summary",
			"long_input");
		SessionResult.Completed completed = new SessionResult.Completed(session.resolve("transcript.jsonl"),
			List.of(List.of("Here is the summary.")), session.resolve("effects"), session.resolve("initial"),
			"model", "high", new TokenUsage(10, 2, 5, 1),
			List.of(new RateLimitWindow(0.5, Instant.parse("2026-01-01T00:00:00Z"))), "sources",
			List.of(new ToolCall("Bash", "ls", 0)), 2, true, Map.of("uses_requested_tone", 1));
		VerdictRecord verdict = new VerdictRecord(new AssertionVerdict("uses_requested_tone", null, "It kept the tone."),
			"evaluator-model", "high", "lint trial 0 of test formatting");
		LintTrial ended = new LintTrial(0, LintRole.INCUMBENT, testCase, Sha256.of("trial 0".getBytes(UTF_8)),
			completed, Map.of("uses_requested_tone", true), Map.of("uses_requested_tone", verdict),
			Map.of("uses_requested_tone", Sha256.of("judging".getBytes(UTF_8))), "lint trial 0", Optional.empty(),
			List.of("The harness stopped."));
		PilotTrialRecovery pending = new PilotTrialRecovery(Optional.of(UUID.fromString(
			"00000000-0000-0000-0000-000000000001")), new TurnObserver.Progress(1, Map.of(), false),
			List.of(), Optional.of(new PilotTrialRecovery.Discard("The launch is replaced.", true)));
		LintResult result = new LintResult("formatting", Harness.CLAUDE, "cell", 2,
			List.of(Sha256.of("trial 0".getBytes(UTF_8)), Sha256.of("trial 1".getBytes(UTF_8))), List.of(ended),
			null, false, Map.of(1, pending));
		LintFinding finding = new LintFinding(LintFinding.Kind.PASSES_WITHOUT_PROMPT, "uses_requested_tone",
			List.of(0, 1), "Both trials passed.");
		LintRepair repair = new LintRepair(List.of(new LintRound(1, "formatting", LintRound.Outcome.REVISED,
			"Tightened the assertion.")), Map.of("formatting", 1), 1, "The session ended early.", "Keep the tone.",
			LintRepair.State.DUE);
		return new LintState(Map.of("formatting", List.of("scenario")),
			Map.of("safety", List.of(new LintFailure("safety", LintCheck.STAGING, "The file is missing."))),
			Map.of("formatting", result), Map.of("formatting", List.of(finding)),
			Map.of("plain_list", "The test is sound."), Set.of("plain_list"), repair, true,
			List.of(new LintRound(2, "formatting", LintRound.Outcome.REFUSED, "The result file is missing.")),
			List.of(new LintRevision(1, "formatting", "The staging check failed: the file is missing.",
				"--- a/formatting\n+++ b/formatting\n")),
			List.of(new TrialCheckFailure(OptionalInt.of(0), "A required trial path writes to the live database."),
				new TrialCheckFailure(OptionalInt.empty(), "Control trials cannot remove `repair.sh`.")),
			List.of(new ProposalRevision(1, "The proposal's lint trials could not run.",
				"--- a/dependents\n+++ b/dependents\n", List.of(new ProposalRevision.RemovedCondition(
				"ineligible trial effect: the test writes to the live database",
				List.of(".cat/tests/CLAUDE/formatting/workspace/sample.db"))))));
	}

	/**
	 * A stored lint record is present only under the campaign's held-out directory, in the format of a
	 * {@code lint.json}.
	 *
	 * @throws IOException if the lint record cannot be written or the campaign directory cannot be read
	 */
	@Test
	public void writesLintRecordOnlyInHeldOut() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-lint-record-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			LintRecord record = new LintRecord(Map.of("scenario", Sha256.of("scenario".getBytes(UTF_8))));

			store.writeLintRecord(ID, "formatting", record);

			Path heldOut = heldOutDirectory(campaigns);
			Path file = heldOut.resolve("lint").resolve("formatting.json");
			requireThat(list(campaignDirectory(campaigns)), "campaignEntries").isEqualTo(List.of(heldOut));
			requireThat(JSON.readTree(file).get("format_version").intValue(), "formatVersion").isEqualTo(1);
			requireThat(JSON.readTree(file).get("components").get("scenario").stringValue(), "scenario").
				isEqualTo(record.components().get("scenario").hex());
		}
	}

	/**
	 * A lint record that does not follow the format raises an I/O error that names the file.
	 *
	 * @throws IOException if the record cannot be read
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "(?s).*lint[/\\\\]formatting.json.*")
	public void rejectsMalformedLintRecord() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-lint-record-"));
			Path file = heldOutDirectory(campaigns).resolve("lint").resolve("formatting.json");
			Files.createDirectories(file.getParent());
			Files.writeString(file, "{\"format_version\": 2, \"components\": {}}", UTF_8);

			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).readLintRecord(ID, "formatting");
		}
	}

	/**
	 * Verifies that a usage record names its task, its first action, its model requests and its tool call count in the
	 * current format, that a record in a format that held none of them, or none of the tool call count, loads as a
	 * record without them, so that a campaign that started under that format still reports its sessions, and that a
	 * record in the current format that lacks one of the fields is rejected.
	 *
	 * @throws IOException if a record cannot be stored or loaded
	 */
	@Test
	public void loadsUsageRecordWrittenWithoutTask() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-usage-format-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(start());
			SessionUsageRecord record = new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT, "trial",
				null, "session-1", "model-a", "effort-a", new TokenUsage(1_000, 400, 200, 50));
			store.appendSessionUsage(ID, record);
			Path file = list(campaignDirectory(campaigns).resolve("session_usage")).getFirst();
			ObjectNode current = (ObjectNode) JSON.readTree(Files.readString(file, UTF_8));
			requireThat(current.get("format_version").asInt(), "formatVersion").isEqualTo(5);
			requireThat(current.get("observed_model").isNull(), "observedModelIsNull").isTrue();
			requireThat(current.get("observed_effort").isNull(), "observedEffortIsNull").isTrue();
			requireThat(current.get("tool_calls").isNull(), "toolCallsIsNull").isTrue();
			requireThat(current.get("task").isNull(), "taskIsNull").isTrue();
			requireThat(current.get("first_action").isNull(), "firstActionIsNull").isTrue();
			requireThat(current.get("requests").isEmpty(), "requestsIsEmpty").isTrue();
			requireThat(current.get("subagent_requests").isEmpty(), "subagentRequestsIsEmpty").isTrue();

			ObjectNode withoutToolCalls = current.deepCopy();
			withoutToolCalls.remove(List.of("tool_calls", "observed_model", "observed_effort"));
			Files.writeString(file, JSON.writeValueAsString(withoutToolCalls), UTF_8);
			boolean toolCallsRequired = true;
			try
			{
				store.readSessionUsage(ID);
				toolCallsRequired = false;
			}
			catch (IOException _)
			{
				// Expected: the current format requires the tool call count
			}
			requireThat(toolCallsRequired, "currentFormatWithoutToolCallsRejected").isTrue();
			withoutToolCalls.put("format_version", 2);
			Files.writeString(file, JSON.writeValueAsString(withoutToolCalls), UTF_8);
			requireThat(store.readSessionUsage(ID), "loadedWithoutToolCalls").isEqualTo(List.of(record));

			ObjectNode withoutTask = current.deepCopy();
			withoutTask.remove(List.of("task", "first_action", "requests", "tool_calls", "observed_model",
				"observed_effort"));
			Files.writeString(file, JSON.writeValueAsString(withoutTask), UTF_8);
			boolean rejected = true;
			try
			{
				store.readSessionUsage(ID);
				rejected = false;
			}
			catch (IOException _)
			{
				// Expected: the current format requires the fields
			}
			requireThat(rejected, "currentFormatWithoutFieldsRejected").isTrue();

			withoutTask.put("format_version", 1);
			Files.writeString(file, JSON.writeValueAsString(withoutTask), UTF_8);
			requireThat(store.readSessionUsage(ID), "loaded").isEqualTo(List.of(record));
		}
	}

	/**
	 * Verifies that a usage record keeps the model and effort that its session was observed to run under, that a record
	 * of the format that held no observation loads as a record without one, and that a record of the current format
	 * that lacks the fields is rejected.
	 *
	 * @throws IOException if a record cannot be stored or loaded
	 */
	@Test
	public void keepsObservedModelOfUsageRecord() throws IOException
	{
		// Requirement: R-I197
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-usage-observed-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(start());
			SessionUsageRecord record = new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT,
				"evaluator", "assertion-evaluator-low", "session-1", "haiku", "low", new TokenUsage(1_000, 400, 200, 50)).
				withObservedModel("claude-haiku-4-5", "low").withToolCalls(0);
			store.appendSessionUsage(ID, record);

			requireThat(store.readSessionUsage(ID), "stored").isEqualTo(List.of(record));
			Path file = list(campaignDirectory(campaigns).resolve("session_usage")).getFirst();
			ObjectNode current = (ObjectNode) JSON.readTree(Files.readString(file, UTF_8));
			requireThat(current.get("observed_model").asString(), "observedModel").isEqualTo("claude-haiku-4-5");
			requireThat(current.get("observed_effort").asString(), "observedEffort").isEqualTo("low");

			ObjectNode earlier = current.deepCopy();
			earlier.remove(List.of("observed_model", "observed_effort"));
			Files.writeString(file, JSON.writeValueAsString(earlier), UTF_8);
			boolean rejected = true;
			try
			{
				store.readSessionUsage(ID);
				rejected = false;
			}
			catch (IOException _)
			{
				// Expected: the current format requires the observed model and effort
			}
			requireThat(rejected, "currentFormatWithoutObservationRejected").isTrue();

			earlier.put("format_version", 3);
			Files.writeString(file, JSON.writeValueAsString(earlier), UTF_8);
			requireThat(store.readSessionUsage(ID), "loaded").
				isEqualTo(List.of(record.withObservedModel(null, null)));
		}
	}

	/**
	 * Verifies that a usage record keeps the requests of its session's subagents, that a record of the format that held
	 * none loads as a record without them, and that a record of the current format that lacks the field is rejected.
	 *
	 * @throws IOException if a record cannot be stored or loaded
	 */
	@Test
	public void keepsSubagentRequestsOfUsageRecord() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-usage-subagents-"));
			FileCampaignStore store = new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer());
			store.replaceSnapshot(start());
			SessionUsageRecord record = new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT, "trial",
				null, "session-1", "model-a", "effort-a", new TokenUsage(1_000, 400, 200, 50)).
				withSubagentRequests(List.of(new RequestUsage("s1", new TokenUsage(300, 100, 20, 5)))).
				withObservedModel("concrete-model-a", "concrete-effort-a");
			store.appendSessionUsage(ID, record);

			requireThat(store.readSessionUsage(ID), "stored").isEqualTo(List.of(record));
			Path file = list(campaignDirectory(campaigns).resolve("session_usage")).getFirst();
			ObjectNode current = (ObjectNode) JSON.readTree(Files.readString(file, UTF_8));
			requireThat(current.get("subagent_requests").get(0).get("id").asString(), "id").isEqualTo("s1");

			ObjectNode earlier = current.deepCopy();
			earlier.remove("subagent_requests");
			Files.writeString(file, JSON.writeValueAsString(earlier), UTF_8);
			boolean rejected = true;
			try
			{
				store.readSessionUsage(ID);
				rejected = false;
			}
			catch (IOException _)
			{
				// Expected: the current format requires the subagents' requests
			}
			requireThat(rejected, "currentFormatWithoutSubagentRequestsRejected").isTrue();

			earlier.put("format_version", 4);
			Files.writeString(file, JSON.writeValueAsString(earlier), UTF_8);
			requireThat(store.readSessionUsage(ID), "loaded").
				isEqualTo(List.of(record.withSubagentRequests(List.of())));
		}
	}

	/**
	 * Returns a confirmed campaign whose working candidate has no development outcomes.
	 *
	 * @return the campaign
	 */
	private static Campaign start()
	{
		return new Builder().header(header(ID)).confirmed().working(1).build();
	}

	/**
	 * Returns a campaign's directory.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @return the directory
	 */
	private static Path campaignDirectory(Path campaigns)
	{
		return campaigns.resolve(ID);
	}

	/**
	 * Returns the directory that holds a campaign's held-out content.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @return the directory
	 */
	private static Path heldOutDirectory(Path campaigns)
	{
		return campaignDirectory(campaigns).resolve("held_out");
	}

	/**
	 * Lists a directory's entries in name order.
	 *
	 * @param directory the directory
	 * @return the entries
	 * @throws IOException if the directory cannot be listed
	 */
	private static List<Path> list(Path directory) throws IOException
	{
		try (Stream<Path> entries = Files.list(directory))
		{
			return entries.sorted().toList();
		}
	}

	/**
	 * Counts the write steps of one trial's lifecycle.
	 *
	 * @return the number of steps
	 * @throws IOException if the store fails
	 */
	private static int countTrialSteps() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path campaigns = cleanup.add(Files.createTempDirectory("cat-campaign-count-"));
			Campaign start = start();
			new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer()).replaceSnapshot(start);
			AtomicInteger performed = new AtomicInteger();
			runTrial(new FileCampaignStore(campaigns, JSON, Yielding.fileReplacer(), _ -> performed.incrementAndGet()), start,
				Verdict.FAIL);
			return performed.get();
		}
	}

	/**
	 * Assigns, runs and adopts one development trial in the write-ahead order.
	 *
	 * @param store the store
	 * @param campaign the campaign before the assignment
	 * @param verdict the trial's outcome
	 * @throws IOException if the store fails
	 */
	private static void runTrial(CampaignStore store, Campaign campaign, Verdict verdict) throws IOException
	{
		Campaign assigned = Transitions.apply(campaign, new CampaignEvent.Assign(new Admission.Assign(
			Purpose.DEVELOPMENT, campaign.development().series(), campaign.development().working().snapshot(),
			"safety", null, new Allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND, campaign.evidenceRevision(),
			Instant.parse("2026-10-01T12:00:00Z")))));
		LogicalTrial trial = assigned.trials().getLast();
		store.writeAssignment(ID, trial);
		store.replaceSnapshot(assigned);
		Campaign running = Transitions.apply(assigned, new CampaignEvent.Start(trial.key()));
		store.replaceSnapshot(running);
		finish(store, running, trial.key(), verdict);
	}

	/**
	 * Records and adopts the outcome of a running trial.
	 *
	 * @param store the store
	 * @param running the campaign, in which the trial is running
	 * @param key the trial
	 * @param verdict the trial's outcome
	 * @throws IOException if the store fails
	 */
	private static void finish(CampaignStore store, Campaign running, TrialKey key, Verdict verdict)
		throws IOException
	{
		CampaignEvent.Complete outcome = new CampaignEvent.Complete(key, verdict, "", List.of(), null, running.identity(),
			null, List.of(), Builder.FILES);
		store.writeOutcome(ID, outcome);
		store.replaceSnapshot(Transitions.apply(running, outcome));
	}

	/**
	 * Reconciles the campaign after a restart: adopts recorded outcomes, reruns trials that have none with a passing
	 * outcome, and assigns the trial again if the snapshot never held it.
	 *
	 * @param store the restarted store
	 * @throws IOException if the store fails
	 */
	private static void reconcile(CampaignStore store) throws IOException
	{
		Campaign loaded = store.load(ID).orElseThrow();
		List<CampaignEvent.Complete> outcomes = store.listUnadoptedOutcomes(loaded);
		if (!outcomes.isEmpty())
		{
			for (CampaignEvent.Complete outcome : outcomes)
				loaded = Transitions.apply(loaded, outcome);
			store.replaceSnapshot(loaded);
			return;
		}
		if (loaded.trials().isEmpty())
		{
			if (loaded.development().count("safety").outcomes() == 0)
				runTrial(store, loaded, Verdict.PASS);
			return;
		}
		LogicalTrial trial = loaded.trials().getFirst();
		Campaign running = loaded;
		if (trial.state() == TrialState.ASSIGNED)
		{
			running = Transitions.apply(loaded, new CampaignEvent.Start(trial.key()));
			store.replaceSnapshot(running);
		}
		finish(store, running, trial.key(), Verdict.PASS);
	}

	/**
	 * Takes away the permission to read a file. A file system without POSIX permissions gets an access-control entry
	 * that denies the current user the reading instead. Either way, the file can still be deleted.
	 *
	 * @param file a file
	 * @throws IOException if the file's permissions cannot be changed
	 */
	private static void denyReading(Path file) throws IOException
	{
		if (PortableFiles.hasModes(file))
		{
			Files.setPosixFilePermissions(file, Set.of());
			return;
		}
		// The test created the file, so its owner is the user that runs the test
		UserPrincipal user = Files.getOwner(file);
		AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
		List<AclEntry> entries = new ArrayList<>(view.getAcl());
		entries.addFirst(AclEntry.newBuilder().
			setType(AclEntryType.DENY).
			setPrincipal(user).
			setPermissions(AclEntryPermission.READ_DATA).
			build());
		view.setAcl(entries);
	}
}
