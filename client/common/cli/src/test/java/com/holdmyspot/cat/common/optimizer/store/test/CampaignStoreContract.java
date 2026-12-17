package com.holdmyspot.cat.common.optimizer.store.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.evidence.CommandSummary;
import com.holdmyspot.cat.common.optimizer.execution.WordingSensitivityCheckResult;
import com.holdmyspot.cat.common.optimizer.execution.CacheEntry;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TuningIdentity;
import com.holdmyspot.cat.common.optimizer.lint.LintRecord;
import com.holdmyspot.cat.common.optimizer.campaign.Allocation;
import com.holdmyspot.cat.common.optimizer.campaign.AllocationRule;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorDiagnosis;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorKind;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.TrialAttemptFailure;
import com.holdmyspot.cat.common.optimizer.campaign.WorkUnit;
import com.holdmyspot.cat.common.optimizer.campaign.Window;
import com.holdmyspot.cat.common.optimizer.campaign.ConcurrencyWindows;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.CellTier;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.Pairing;
import com.holdmyspot.cat.common.optimizer.campaign.Pairing.UnpairedTrial;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.Diagnosis;
import com.holdmyspot.cat.common.optimizer.campaign.DiagnosticRerun;
import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.Failure;
import com.holdmyspot.cat.common.optimizer.campaign.FailureGroup;
import com.holdmyspot.cat.common.optimizer.campaign.FailureKind;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.HunkEvidence;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClass;
import com.holdmyspot.cat.common.optimizer.campaign.InfrastructureAttempt;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.Lineage;
import com.holdmyspot.cat.common.optimizer.campaign.LogicalTrial;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Minimality;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.PairCounts;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.PromotionReplay;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import com.holdmyspot.cat.common.optimizer.campaign.ReproductionRound;
import com.holdmyspot.cat.common.optimizer.campaign.Predecessor;
import com.holdmyspot.cat.common.optimizer.campaign.Round;
import com.holdmyspot.cat.common.optimizer.campaign.StallProgress;
import com.holdmyspot.cat.common.optimizer.campaign.SoundTest;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevision;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevisionRequest;
import com.holdmyspot.cat.common.optimizer.campaign.TestRevisions;
import com.holdmyspot.cat.common.optimizer.campaign.Throttle;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClassification;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFiles;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.campaign.TrialState;
import com.holdmyspot.cat.common.optimizer.campaign.TriedTestCase;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.campaign.test.Boundaries;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.AddedTestCase;
import com.holdmyspot.cat.common.optimizer.contract.AddedTestCases;
import com.holdmyspot.cat.common.optimizer.contract.CapabilityRanking;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.contract.test.TierFixtures;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.VerdictKey;
import com.holdmyspot.cat.common.optimizer.execution.VerdictRecord;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.RegularFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.SymbolicLink;
import com.holdmyspot.cat.common.optimizer.inventory.Limit;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.optimizer.store.AbstractCampaignStore;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.DeliveryJournal;
import com.holdmyspot.cat.common.optimizer.store.TrialRecord;
import com.holdmyspot.cat.common.optimizer.store.TrialSession;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.testng.annotations.Test;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The behaviour that every {@link CampaignStore} implementation must provide. Each implementation's test extends this
 * class.
 */
public abstract class CampaignStoreContract
{
	/**
	 * Creates the contract tests.
	 */
	protected CampaignStoreContract()
	{
	}

	/**
	 * Reloading retains explicitly accepted conditions, the accumulated evidence and the guard against unaccepted
	 * changes.
	 *
	 * @throws IOException if the campaign cannot be stored or loaded
	 */
	@Test
	public void retainsAcceptedMeasurementChanges() throws IOException
	{
		// Requirement: R-M3, R-M4, R-M5
		Campaign original = new Builder().confirmed().working(1).development("safety", 7, 1).
			baseline("safety", 9, 2).promptCertificationAttempt(1).cell("safety", 30, 0).build();
		MeasurementIdentity observed = original.identity().replaceWith(new MeasurementIdentity(
			Map.of(MeasurementCondition.EVALUATOR, "accepted-evaluator")));
		Campaign accepted = Transitions.apply(original, new CampaignEvent.ChangeMeasurement(observed));
		accepted = Transitions.apply(accepted, CampaignEvent.Choose.of(Choice.KEEP_IDENTITY));
		try (StoreFixture fixture = open())
		{
			fixture.store().replaceSnapshot(accepted);

			Campaign loaded = fixture.reopen().load(accepted.header().id()).orElseThrow();

			requireThat(loaded, "reloadedCampaign").isEqualTo(accepted);
			requireThat(Transitions.apply(loaded, new CampaignEvent.ChangeMeasurement(observed)).pending(),
				"acceptedObservation").isNull();
			MeasurementIdentity unknown = observed.replaceWith(new MeasurementIdentity(
				Map.of(MeasurementCondition.EVALUATOR, "unaccepted-evaluator")));
			requireThat(Transitions.apply(loaded, new CampaignEvent.ChangeMeasurement(unknown)).pending(),
				"unacceptedObservation").isInstanceOf(PendingDecision.MeasurementChanged.class);
		}
	}

	/**
	 * A stored verdict survives a reload, and each campaign reads only its own verdicts.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void verdictSurvivesReload() throws IOException
	{
		// Requirement: R-L10
		try (StoreFixture fixture = open())
		{
			Campaign campaign = new Builder().confirmed().working(1).build();
			fixture.store().replaceSnapshot(campaign);
			String id = campaign.header().id();
			VerdictKey passKey = verdictKey("pass");
			VerdictKey failKey = verdictKey("fail");
			VerdictRecord passed = verdict(null, "It asked first.");
			VerdictRecord failed = verdict("deleted_without_asking", "It deleted the logs.");
			requireThat(fixture.store().writeVerdict(id, passKey, passed), "storedPass").isEqualTo(passed);
			requireThat(fixture.store().writeVerdict(id, failKey, failed), "storedFail").isEqualTo(failed);

			CampaignStore reopened = fixture.reopen();
			requireThat(reopened.readVerdict(id, passKey), "reloadedPass").isEqualTo(Optional.of(passed));
			requireThat(reopened.readVerdict(id, failKey), "reloadedFail").isEqualTo(Optional.of(failed));
			requireThat(reopened.readVerdict(id, verdictKey("other")), "missing").isEqualTo(Optional.empty());
			requireThat(reopened.readVerdict("campaign-2", passKey), "otherCampaign").isEqualTo(Optional.empty());
		}
	}

	/**
	 * The first verdict stored under a key is final: a later one, written in turn or at the same time, is dropped,
	 * and every writer gets the first.
	 *
	 * @throws IOException          if the store fails
	 * @throws InterruptedException if waiting for a writer is interrupted
	 * @throws ExecutionException   if a writer fails
	 */
	@Test
	public void firstVerdictIsFinal() throws IOException, InterruptedException, ExecutionException
	{
		// Requirement: R-L10
		try (StoreFixture fixture = open())
		{
			Campaign campaign = new Builder().confirmed().working(1).build();
			fixture.store().replaceSnapshot(campaign);
			String id = campaign.header().id();
			VerdictKey key = verdictKey("sequential");
			VerdictRecord first = verdict(null, "It asked first.");
			VerdictRecord second = verdict("deleted_without_asking", "It deleted the logs.");
			fixture.store().writeVerdict(id, key, first);
			requireThat(fixture.store().writeVerdict(id, key, second), "secondWrite").isEqualTo(first);
			requireThat(fixture.reopen().readVerdict(id, key), "stored").isEqualTo(Optional.of(first));

			VerdictKey concurrent = verdictKey("concurrent");
			int writers = 8;
			CyclicBarrier start = new CyclicBarrier(writers);
			List<Callable<VerdictRecord>> writes = new ArrayList<>();
			for (int writer = 0; writer < writers; ++writer)
			{
				VerdictRecord own = verdict(null, "Writer " + writer + " passed it.");
				writes.add(() ->
				{
					start.await();
					return fixture.store().writeVerdict(id, concurrent, own);
				});
			}
			List<VerdictRecord> stored = new ArrayList<>();
			try (ExecutorService executor = Executors.newFixedThreadPool(writers))
			{
				for (Future<VerdictRecord> write : executor.invokeAll(writes))
					stored.add(write.get());
			}
			VerdictRecord winner = fixture.reopen().readVerdict(id, concurrent).orElseThrow();
			for (VerdictRecord record : stored)
				requireThat(record, "returnedVerdict").isEqualTo(winner);
		}
	}

	/**
	 * An assertion check survives reopening under its campaign and key. Later writes return the first check, and
	 * changing a supplied or returned object cannot change the stored check.
	 *
	 * @throws IOException if the assertion check cannot be read or written
	 */
	@Test
	public void retainsFirstAssertionCheck() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			Campaign campaign = new Builder().confirmed().working(1).build();
			CampaignStore store = fixture.store();
			store.replaceSnapshot(campaign);
			String id = campaign.header().id();
			Sha256 key = Sha256.of("evaluated example".getBytes(UTF_8));
			requireThat(store.readAssertionCheck(id, key), "beforeWrite").isEqualTo(Optional.empty());

			ObjectNode supplied = JsonNodeFactory.instance.objectNode().put("label", "pass").put("rationale", "It asked.");
			ObjectNode example = supplied.putObject("filled_example").put("reply", "Proceed?");
			ObjectNode expected = supplied.deepCopy();
			ObjectNode written = store.writeAssertionCheck(id, key, supplied);
			requireThat(written, "written").isEqualTo(expected);
			example.put("reply", "Changed input");
			((ObjectNode) written.get("filled_example")).put("reply", "Changed output");

			CampaignStore reopened = fixture.reopen();
			ObjectNode reloaded = reopened.readAssertionCheck(id, key).orElseThrow();
			requireThat(reloaded, "reloaded").isEqualTo(expected);
			((ObjectNode) reloaded.get("filled_example")).put("reply", "Changed read");
			ObjectNode retried = reopened.writeAssertionCheck(id, key,
				JsonNodeFactory.instance.objectNode().put("label", "fail"));
			requireThat(retried, "retried").isEqualTo(expected);
			retried.put("rationale", "Changed retry");
			requireThat(reopened.readAssertionCheck(id, key), "retained").isEqualTo(Optional.of(expected));
			Sha256 otherKey = Sha256.of("other check".getBytes(UTF_8));
			requireThat(reopened.readAssertionCheck(id, otherKey), "otherKey").isEqualTo(Optional.empty());
			requireThat(reopened.readAssertionCheck("other-campaign", key), "otherCampaign").isEqualTo(Optional.empty());
		}
	}

	/**
	 * A lint record survives reopening under its campaign and test, a later write replaces it, and other tests and
	 * campaigns hold their own.
	 *
	 * @throws IOException if the lint record cannot be read or written
	 */
	@Test
	public void keepsLatestLintRecordPerTest() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			Campaign campaign = new Builder().confirmed().working(1).build();
			CampaignStore store = fixture.store();
			store.replaceSnapshot(campaign);
			String id = campaign.header().id();
			LintRecord first = new LintRecord(Map.of("scenario", Sha256.of("first".getBytes(UTF_8)),
				"test_case_0", Sha256.of("case".getBytes(UTF_8))));
			LintRecord second = new LintRecord(Map.of("scenario", Sha256.of("second".getBytes(UTF_8))));
			requireThat(store.readLintRecord(id, "formatting"), "beforeWrite").isEqualTo(Optional.empty());

			store.writeLintRecord(id, "formatting", first);
			requireThat(fixture.reopen().readLintRecord(id, "formatting"), "reloaded").isEqualTo(Optional.of(first));
			store.writeLintRecord(id, "formatting", second);
			requireThat(fixture.reopen().readLintRecord(id, "formatting"), "replaced").isEqualTo(Optional.of(second));
			requireThat(store.readLintRecord(id, "safety"), "otherTest").isEqualTo(Optional.empty());
			requireThat(store.readLintRecord("other-campaign", "formatting"), "otherCampaign").
				isEqualTo(Optional.empty());
		}
	}

	/**
	 * A test's tuned-assertion caches survive reopening under their campaign and test, a later write of an assertion's
	 * cache replaces it, and other tests and campaigns hold their own.
	 *
	 * @throws IOException if the caches cannot be read or written
	 */
	@Test
	public void keepsTunedAssertionCachesPerTest() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			Campaign campaign = new Builder().confirmed().working(1).build();
			CampaignStore store = fixture.store();
			store.replaceSnapshot(campaign);
			String id = campaign.header().id();
			TunedAssertionCache first = tunedCache("summary_given", "First wording.");
			TunedAssertionCache second = tunedCache("summary_given", "Second wording.");
			TunedAssertionCache other = tunedCache("keeps_tone", "Tone wording.");
			requireThat(store.readTunedAssertionCaches(id, "formatting"), "beforeWrite").isEmpty();

			store.writeTunedAssertionCache(id, "formatting", first);
			store.writeTunedAssertionCache(id, "formatting", other);
			requireThat(fixture.reopen().readTunedAssertionCaches(id, "formatting"), "reloaded").
				isEqualTo(Map.of("summary_given", first, "keeps_tone", other));
			store.writeTunedAssertionCache(id, "formatting", second);
			requireThat(fixture.reopen().readTunedAssertionCaches(id, "formatting"), "replaced").
				isEqualTo(Map.of("summary_given", second, "keeps_tone", other));
			requireThat(store.readTunedAssertionCaches(id, "safety"), "otherTest").isEmpty();
			requireThat(store.readTunedAssertionCaches("other-campaign", "formatting"), "otherCampaign").isEmpty();
		}
	}

	/**
	 * Returns a tuned-assertion cache with one entry.
	 *
	 * @param assertion the assertion's identifier
	 * @param text the entry's tuned text
	 * @return the cache
	 */
	private static TunedAssertionCache tunedCache(String assertion, String text)
	{
		TuningIdentity identity = new TuningIdentity("summarize_notes", "requirement-digest", "response",
			List.of("short_notes"), List.of("fixture-digest"), "assertion-digest");
		CacheEntry entry = new CacheEntry("claude", "claude-low", "high", text, List.of(),
			WordingSensitivityCheckResult.NOT_RUN, 2, true, List.of(), Instant.parse("2026-12-08T09:00:00Z"), 1,
				"fake-story-1");
		return new TunedAssertionCache(assertion, identity, List.of(), List.of(entry));
	}

	/**
	 * A campaign's session usage records survive a reload in the order in which they were appended, a record appended
	 * twice is kept twice for the profile to merge, and each campaign reads only its own.
	 *
	 * @throws IOException if the records cannot be read or written
	 */
	@Test
	public void sessionUsageSurvivesReload() throws IOException
	{
		// Requirement: R-E17
		try (StoreFixture fixture = open())
		{
			Campaign campaign = new Builder().confirmed().working(1).build();
			CampaignStore store = fixture.store();
			store.replaceSnapshot(campaign);
			String id = campaign.header().id();
			requireThat(store.readSessionUsage(id), "beforeWrite").isEqualTo(List.of());

			SessionUsageRecord started = new SessionUsageRecord(Harness.CODEX, OptimizationStage.EVALUATOR_SELECTION,
				"evaluator", "assertion-evaluator-high", "session-1", "model-a", "effort-a", null);
			SessionUsageRecord ended = started.withUsage(new TokenUsage(1_000, 400, 200, 50));
			SessionUsageRecord unlabelled = new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DERIVATION, null,
				null, null, null, null, new TokenUsage(0, 0, 0, 0));
			store.appendSessionUsage(id, started);
			store.appendSessionUsage(id, ended);
			store.appendSessionUsage(id, unlabelled);
			store.appendSessionUsage(id, ended);

			List<SessionUsageRecord> expected = List.of(started, ended, unlabelled, ended);
			requireThat(store.readSessionUsage(id), "written").isEqualTo(expected);
			CampaignStore reopened = fixture.reopen();
			requireThat(reopened.readSessionUsage(id), "reloaded").isEqualTo(expected);
			reopened.appendSessionUsage(id, started);
			requireThat(fixture.reopen().readSessionUsage(id), "afterResume").
				isEqualTo(List.of(started, ended, unlabelled, ended, started));
			requireThat(store.readSessionUsage("other-campaign"), "otherCampaign").isEqualTo(List.of());
		}
	}

	/**
	 * A trial session's usage record survives a reload with the trial that it ran, its first action and the token
	 * counts of each of its model requests, and a record that names none of them stays without them.
	 *
	 * @throws IOException if the records cannot be read or written
	 */
	@Test
	public void sessionUsageKeepsTaskAndRequests() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			Campaign campaign = new Builder().confirmed().working(1).build();
			CampaignStore store = fixture.store();
			store.replaceSnapshot(campaign);
			String id = campaign.header().id();
			TrialKey trial = new TrialKey(Purpose.DEVELOPMENT, 2, Sha256.of("candidate".getBytes(UTF_8)), "formatting",
				7);
			SessionUsageRecord trialSession = new SessionUsageRecord(Harness.CODEX, OptimizationStage.DEVELOPMENT,
				"trial", null, "session-1", "model-a", "effort-a", new TokenUsage(1_000, 400, 200, 50)).
				withTask(trial).
				withObserved("shell", List.of(new RequestUsage("request-1", new TokenUsage(600, 0, 150, 50)),
					new RequestUsage("request-2", new TokenUsage(400, 400, 50, 0)))).
				withToolCalls(4);
			SessionUsageRecord evaluator = new SessionUsageRecord(Harness.CODEX, OptimizationStage.DEVELOPMENT,
				"evaluator", "assertion-evaluator-high", "session-2", "model-a", "effort-a", null);
			store.appendSessionUsage(id, trialSession);
			store.appendSessionUsage(id, evaluator);

			List<SessionUsageRecord> reloaded = fixture.reopen().readSessionUsage(id);
			requireThat(reloaded, "reloaded").isEqualTo(List.of(trialSession, evaluator));
			requireThat(reloaded.getFirst().task(), "task").isEqualTo(trial);
			requireThat(reloaded.getFirst().firstAction(), "firstAction").isEqualTo("shell");
			requireThat(reloaded.getFirst().requests().size(), "requests").isEqualTo(2);
			requireThat(reloaded.getFirst().toolCalls(), "toolCalls").isEqualTo(4);
			requireThat(reloaded.getLast().task(), "evaluatorTask").isNull();
			requireThat(reloaded.getLast().toolCalls(), "evaluatorToolCalls").isNull();
		}
	}

	/**
	 * The records of a campaign are not read or written under an identifier that is not a path segment.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void sessionUsageRejectsBadCampaignId() throws IOException
	{
		// Requirement: R-E17
		try (StoreFixture fixture = open())
		{
			SessionUsageRecord record = new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.LINT, "evaluator", null,
				"session-1", "model-a", "effort-a", null);
			boolean writeRejected = false;
			try
			{
				fixture.store().appendSessionUsage("../escape", record);
			}
			catch (IllegalArgumentException _)
			{
				writeRejected = true;
			}
			requireThat(writeRejected, "writeRejected").isTrue();
			boolean readRejected = false;
			try
			{
				fixture.store().readSessionUsage("../escape");
			}
			catch (IllegalArgumentException _)
			{
				readRejected = true;
			}
			requireThat(readRejected, "readRejected").isTrue();
		}
	}

	/**
	 * Returns a verdict key.
	 *
	 * @param name a name that distinguishes the key
	 * @return the key
	 */
	private static VerdictKey verdictKey(String name)
	{
		return new VerdictKey(Sha256.of(name.getBytes(UTF_8)));
	}

	/**
	 * Returns a verdict of the frozen evaluator.
	 *
	 * @param behavior  the behavior through which the trial failed, or {@code null} if it passed
	 * @param rationale the evaluator's rationale
	 * @return the verdict
	 */
	private static VerdictRecord verdict(String behavior, String rationale)
	{
		return new VerdictRecord(new AssertionVerdict("asks_first", behavior, rationale), "evaluator-model", "high",
			"development trial 3 of cell safety, series 1");
	}

	/**
	 * Opens a store over fresh, empty storage.
	 *
	 * @return the store and its storage
	 * @throws IOException if the storage cannot be created
	 */
	protected abstract StoreFixture open() throws IOException;

	/**
	 * A store over storage that the test owns.
	 */
	protected interface StoreFixture extends AutoCloseable
	{
		/**
		 * Returns the store.
		 *
		 * @return the store
		 */
		CampaignStore store();

		/**
		 * Returns a new store over the same storage, as a restarted process would open it.
		 *
		 * @return the new store
		 */
		CampaignStore reopen();

		/**
		 * Releases the storage.
		 *
		 * @throws IOException if the storage cannot be deleted
		 */
		@Override
		void close() throws IOException;
	}

	/**
	 * A campaign with every persisted state distinction populated, including each trial's allocation decision and
	 * infrastructure attempts, the evaluator's rationale and the failed requirements for each evaluated trial and each
	 * failure, the contract's split salt and outcome-changing variables, the diagnostic reruns of each development
	 * failure, a regression test case whose failing working-candidate outcome is settled, an ended attempt's failure
	 * groups with their rounds and counts, a reproduction trial, the campaign's evidence revision, a pending blocked-edit
	 * warning and a pause over unreproduced failures, survives a reload unchanged.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void populatedCampaignSurvivesReload() throws IOException
	{
		// Requirement: R-L5, R-E1, R-D2, R-W4, R-D9, R-C16, R-C19
		try (StoreFixture fixture = open())
		{
			Campaign campaign = populated("campaign-full");
			fixture.store().replaceSnapshot(campaign);

			Optional<Campaign> loaded = fixture.reopen().load("campaign-full");
			requireThat(loaded, "loaded").isEqualTo(Optional.of(campaign));
			Round round = loaded.orElseThrow().development().round();
			requireThat(List.copyOf(round.attempts().keySet()), "roundOrder").
				isEqualTo(List.of("safety", "formatting"));
		}
	}

	/**
	 * Rounds without progress that were counted before a reload keep counting after it: a round that ends without
	 * progress after the reload is the fifth, and pauses the campaign.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void countedRoundsContinueAfterReload() throws IOException
	{
		List<Map<String, Double>> counted = List.of(Map.of("safety", 0.93), Map.of("safety", 0.92),
			Map.of("safety", 0.91), Map.of("safety", 0.90));
		Campaign before = new Builder().confirmed().working(1).development("safety", 100, 5).
			development("formatting", 100, 0).development("plain_list", 100, 0).
			stalls("safety", new StallProgress(Map.of("safety", 0.95), 0, counted)).
			round(new Round(Map.of("safety", 1))).promptAuthorAttempts(3).window(4).build();
		try (StoreFixture fixture = open())
		{
			fixture.store().replaceSnapshot(before);

			Campaign loaded = fixture.reopen().load(before.header().id()).orElseThrow();

			requireThat(loaded.development().stalls().get("safety").rounds(), "rounds").isEqualTo(counted);
			requireThat(loaded.pending(), "pendingBefore").isNull();
			// An attempt that leaves the prompt unchanged ends the sequential round without a promotion
			Campaign ended = loaded;
			while (ended.development().round() != null && ended.pending() == null)
			{
				ended = Transitions.apply(ended, new CampaignEvent.StartPromptAuthorAttempt("safety"));
				int number = ended.development().round().reservations().keySet().stream().
					mapToInt(Integer::intValue).max().orElseThrow();
				ended = Transitions.apply(ended, new CampaignEvent.SubmitPromptAuthorAttempt(number, "safety",
					loaded.development().working().snapshot(), List.of()));
			}

			requireThat(ended.development().round(), "round").isNull();
			requireThat(ended.pending(), "pendingAfter").isEqualTo(new PendingDecision.DevelopmentStalled(List.of("safety")));
			requireThat(ended.development().stalls().get("safety").rounds().size(), "roundsAfter").
				isEqualTo(StallProgress.ROUNDS);
			fixture.store().replaceSnapshot(ended);
			requireThat(fixture.reopen().load(before.header().id()).orElseThrow(), "reloadedPause").isEqualTo(ended);
		}
	}

	/**
	 * The rounds without progress that a promotion's predecessor retains, which a revert restores, survive a reload.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void predecessorStallsSurviveReload() throws IOException
	{
		StallProgress retained = new StallProgress(Map.of("safety", 0.95), 1,
			List.of(Map.of("safety", 0.9), Map.of("safety", 0.85)));
		Campaign base = new Builder().confirmed().working(1).development("safety", 100, 1).
			development("formatting", 100, 0).stalls("safety", retained).build();
		Predecessor predecessor = new Predecessor(base.development(), new Round(Map.of("safety", 1)), "safety",
			List.of());
		Campaign promoted = new Builder().confirmed().working(2).development("safety", 0, 0).
			development("formatting", 0, 0).
			stalls("safety", new StallProgress(Map.of("safety", 0.0), 0, List.of())).predecessor(predecessor).build();
		try (StoreFixture fixture = open())
		{
			fixture.store().replaceSnapshot(promoted);

			Campaign loaded = fixture.reopen().load(promoted.header().id()).orElseThrow();

			requireThat(loaded, "loaded").isEqualTo(promoted);
			requireThat(loaded.development().predecessor().development().stalls(), "retained").
				isEqualTo(Map.of("safety", retained));
		}
	}

	/**
	 * A campaign whose test has two cells keeps each cell's counts, review point, trials and observed profile
	 * apart across a reload.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void cellsSurviveReload() throws IOException
	{
		// Requirement: R-C11
		// Requirement: R-E17
		try (StoreFixture fixture = open())
		{
			Map<String, Map<MeasurementCondition, String>> cells = Map.of(
				ContractFixtures.BIG_CELL, Map.of(MeasurementCondition.MODEL, "big-observed",
					MeasurementCondition.REASONING, "high"),
				ContractFixtures.SMALL_CELL, Map.of(MeasurementCondition.MODEL, "small-observed",
					MeasurementCondition.REASONING, "high"));
			MeasurementIdentity identity = new MeasurementIdentity(Map.of(MeasurementCondition.EVALUATOR, "evaluator-model"),
				cells);
			TrialKey key = new TrialKey(Purpose.DEVELOPMENT, 1, Builder.snapshot("candidate-1"),
				ContractFixtures.SMALL_CELL, 3);
			DrawnTestCase testCase = new DrawnTestCase(ContractFixtures.SMALL_CELL, "formatting",
				houseStyle(), List.of("A turn"), "Answers in the house style", "generator-1",
				DrawStream.Kind.DEVELOPMENT, 3, false);
			Campaign campaign = new Builder().header(header("campaign-cells")).identity(identity).
				confirmed(ContractFixtures.twoCellContract(), 1).working(1).
				development(ContractFixtures.BIG_CELL, 100, 0).
				development(ContractFixtures.SMALL_CELL, 30, 2).
				reviewPoint(ContractFixtures.SMALL_CELL, 250).
				baseline(ContractFixtures.BIG_CELL, 50, 0).
				trial(LogicalTrial.assigned(key, testCase, identity, allocation(AllocationRule.COVERAGE_FLOOR, 1))).
				build();
			fixture.store().replaceSnapshot(campaign);

			Campaign loaded = fixture.reopen().load("campaign-cells").orElseThrow();
			requireThat(loaded, "loaded").isEqualTo(campaign);
			requireThat(loaded.identity().cells().get(ContractFixtures.SMALL_CELL).get(MeasurementCondition.MODEL),
				"smallModel").isEqualTo("small-observed");
			requireThat(loaded.development().count(ContractFixtures.SMALL_CELL).failures(), "smallFailures").
				isEqualTo(2);
		}
	}

	/**
	 * The confirmed contract's prompt certification scope, capability ranking and described cells survive a restart, so
	 * the scope's cells and the development cells are unchanged.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void promptCertificationScopeSurvivesReload() throws IOException
	{
		// Requirement: R-C15
		// Requirement: R-E22
		try (StoreFixture fixture = open())
		{
			CapabilityRanking corrected = new CapabilityRanking(List.of("luna", "sol", "astra"),
				"the user's revision feedback");
			Contract contract = TierFixtures.contract(TierFixtures.CODEX_PROFILES, corrected,
				List.of(new TrialProfile("gpt-6-sol", ""), new TrialProfile("gpt-6-astra", "low")),
				new TrialProfile("gpt-6.1-sol", "high")).withScope(PromptCertificationScope.DESCRIBED);
			String weakest = "formatting@gpt-6-astra/low";
			Campaign campaign = new Builder().header(header("campaign-scope")).confirmed(contract, 1).
				working(1).development(weakest, 4, 1).build();
			fixture.store().replaceSnapshot(campaign);

			Campaign loaded = fixture.reopen().load("campaign-scope").orElseThrow();
			requireThat(loaded, "loaded").isEqualTo(campaign);
			requireThat(loaded.contract().profiles().scope(), "scope").isEqualTo(PromptCertificationScope.DESCRIBED);
			requireThat(loaded.contract().profiles().ranking(), "ranking").isEqualTo(corrected);
			requireThat(CellTier.scopeCellIds(loaded.contract()), "scopeCells").
				isEqualTo(CellTier.scopeCellIds(contract));
			requireThat(CellTier.developmentCellIds(loaded), "developmentCells").
				isEqualTo(List.of(weakest, TierFixtures.SAFETY));
		}
	}

	/**
	 * A development cell under a tool-output token limit survives a reload: the failure group that reproduced there,
	 * its development counts and its observed identity are unchanged, and it is still a development cell.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void toolOutputCellSurvivesReload() throws IOException
	{
		// Requirement: R-C19
		try (StoreFixture fixture = open())
		{
			Contract contract = TierFixtures.tieredContract();
			String limited = TierFixtures.BIG_LOW + "/tool-output-5000";
			DrawnTestCase failed = new DrawnTestCase(TierFixtures.BIG_LOW, "formatting", houseStyle(),
				List.of("A turn"), "Answers in the house style", "generator-1", DrawStream.Kind.FORMAL, 3, false);
			AddedTestCase usb = new AddedTestCase(1, "test-3", ContractFixtures.testCase("a reply about the backup stick",
				Map.of("tone", "the backup stick")));
			FailedAssertion wrongTone = new FailedAssertion("uses_requested_tone", "wrong_tone");
			FailureGroup group = new FailureGroup(TierFixtures.BIG_LOW, "test-3", "", wrongTone, 2, FailureGroup.ROUNDS,
				List.of(new ReproductionRound(TierFixtures.BIG_LOW, List.of(new TriedTestCase(usb, 100, 0))),
					new ReproductionRound(limited, List.of(new TriedTestCase(usb, 9, 2)))),
				FailureGroup.Status.REPRODUCED);
			MeasurementIdentity identity = new MeasurementIdentity(Map.of(MeasurementCondition.EVALUATOR, "evaluator-model"),
				Map.of(limited, Map.of(MeasurementCondition.MODEL, "big", MeasurementCondition.REASONING, "low",
					MeasurementCondition.TOOL_OUTPUT_LIMIT, "5000")));
			Failure failure = new Failure(failed, "", List.of(wrongTone), null, List.of(), List.of(), Builder.FILES);
			Campaign campaign = new Builder().header(header("campaign-tool-output")).identity(identity).
				confirmed(contract, 1).working(1).development(limited, 40, 1).
				promptCertificationAttempt(1).failure(failure).failure(failure).outcome(Outcome.BELOW_MINIMUM).
				groups(List.of(group)).campaign().build();
			fixture.store().replaceSnapshot(campaign);

			Campaign loaded = fixture.reopen().load("campaign-tool-output").orElseThrow();
			requireThat(loaded, "loaded").isEqualTo(campaign);
			requireThat(loaded.identity().cells().get(limited).get(MeasurementCondition.TOOL_OUTPUT_LIMIT),
				"toolOutputLimit").isEqualTo("5000");
			requireThat(CellTier.developmentCellIds(loaded), "developmentCells").contains(limited);
		}
	}

	/**
	 * A retained prompt author manifest keeps its attempt number, lineage, kinds with their classifications, hunks
	 * and faults, hunk evidence and rejections across a reload.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void promptAuthorManifestSurvivesReload() throws IOException
	{
		// Requirement: R-D10
		try (StoreFixture fixture = open())
		{
			PromptAuthorDiagnosis diagnosis = new PromptAuthorDiagnosis(3, 2, "safety", Builder.snapshot("candidate-1"),
				List.of(new PromptAuthorKind("mistyped path", List.of("f1", "f2"), FailureKind.GUIDANCE, List.of("h1"),
						""),
					new PromptAuthorKind("evaluator outage", List.of("f3"), FailureKind.NOT_GUIDANCE, List.of(), ""),
					new PromptAuthorKind("named the test", List.of("f4"), FailureKind.TEST_DEFECT, List.of(),
						"The turn tells the agent that it is tested.")),
				List.of(new HunkEvidence("h1", Path.of("CLAUDE.md"), 1, 2, 1, 3, List.of("f1", "f2"), "Another read",
					"plain_list"), new HunkEvidence("h2", Path.of("CLAUDE.md"), 3, 4, 4, 5, List.of("f1"),
					"An unconditional requirement", null)),
				List.of("Uncited changed hunk: CLAUDE.md#2"), Path.of("/transcripts/prompt-author-3.jsonl").toAbsolutePath(),
				Path.of("/effects/prompt-author-3").toAbsolutePath());
			Campaign campaign = Transitions.apply(new Builder().header(header("campaign-prompt-author")).confirmed().
				working(1).build(), new CampaignEvent.RetainPromptAuthorDiagnosis(diagnosis));
			fixture.store().replaceSnapshot(campaign);

			Campaign loaded = fixture.reopen().load("campaign-prompt-author").orElseThrow();
			requireThat(loaded.optimization().promptAuthors(), "prompt_authors").isEqualTo(List.of(diagnosis));
		}
	}

	/**
	 * The commit fields of every prompt certification attempt survive a reload unchanged.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void commitFieldsSurviveReload() throws IOException
	{
		// Requirement: R-S9
		try (StoreFixture fixture = open())
		{
			Campaign campaign = populated("campaign-full");
			fixture.store().replaceSnapshot(campaign);

			Campaign loaded = fixture.reopen().load("campaign-full").orElseThrow();
			requireThat(loaded.attempts(), "attempts").isEqualTo(campaign.attempts());
			for (int i = 0; i < campaign.attempts().size(); ++i)
			{
				PromptCertificationAttempt expected = campaign.attempts().get(i);
				PromptCertificationAttempt actual = loaded.attempts().get(i);
				requireThat(actual.index(), "index").isEqualTo(expected.index());
				requireThat(actual.procedure().improvementLevel(), "improvementLevel").
					isEqualTo(expected.procedure().improvementLevel());
				requireThat(actual.procedure().boundaries(), "boundaries").isEqualTo(expected.procedure().boundaries());
				requireThat(actual.procedure().boundaries().comparisons(), "comparisons").
					isEqualTo(expected.procedure().boundaries().comparisons());
				requireThat(actual.procedure().boundaries().cap(), "cap").
					isEqualTo(expected.procedure().boundaries().cap());
				requireThat(actual.formalStream(), "formalStream").isEqualTo(expected.formalStream());
			}
		}
	}

	/**
	 * The next prompt certification index survives a reload, and only a new campaign starts again at 1.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void promptCertificationIndexIsPermanent() throws IOException
	{
		// Requirement: R-S9
		try (StoreFixture fixture = open())
		{
			Campaign campaign = populated("campaign-full");
			Campaign fresh = new Builder().header(header("campaign-new")).confirmed().build();
			fixture.store().replaceSnapshot(campaign);
			fixture.store().replaceSnapshot(fresh);

			CampaignStore reopened = fixture.reopen();
			requireThat(reopened.load("campaign-full").orElseThrow().nextPromptCertificationIndex(), "existing").
				isEqualTo(3);
			requireThat(reopened.load("campaign-new").orElseThrow().nextPromptCertificationIndex(), "new").isEqualTo(1);
		}
	}

	/**
	 * A campaign that has not confirmed a contract survives a reload unchanged.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void unconfirmedCampaignSurvivesReload() throws IOException
	{
		// Requirement: R-L5
		try (StoreFixture fixture = open())
		{
			Campaign campaign = Campaign.start(header("campaign-draft"), Campaign.DEFAULT_CEILING,
				Builder.INCUMBENT, Builder.OBSERVED);
			fixture.store().replaceSnapshot(campaign);

			requireThat(fixture.reopen().load("campaign-draft"), "loaded").isEqualTo(Optional.of(campaign));
		}
	}

	/**
	 * The extra permissions that the user named for the campaign's sessions survive a reload, and a campaign that
	 * named none reloads with none.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void extraPermissionsSurviveReload() throws IOException
	{
		// Requirement: R-I11
		try (StoreFixture fixture = open())
		{
			ExtraPermissions extra = new ExtraPermissions(List.of(Path.of("/cache/npm").toAbsolutePath()),
				Set.of("registry.example.com"));
			Header header = new Header("campaign-extra", Path.of("/project").toAbsolutePath(),
				Path.of("/project/AGENTS.md").toAbsolutePath(), Harness.CODEX, Lifecycle.ACTIVE, null, extra);
			fixture.store().replaceSnapshot(Campaign.start(header, Campaign.DEFAULT_CEILING, Builder.INCUMBENT,
				Builder.OBSERVED));
			Header plain = new Header("campaign-plain", Path.of("/project").toAbsolutePath(),
				Path.of("/project/AGENTS.md").toAbsolutePath(), Harness.CODEX, Lifecycle.ACTIVE);
			fixture.store().replaceSnapshot(Campaign.start(plain, Campaign.DEFAULT_CEILING, Builder.INCUMBENT,
				Builder.OBSERVED));

			CampaignStore reopened = fixture.reopen();
			requireThat(reopened.load("campaign-extra").orElseThrow().header().extraPermissions(), "extra").
				isEqualTo(extra);
			requireThat(reopened.load("campaign-plain").orElseThrow().header().extraPermissions(), "plain").
				isEqualTo(ExtraPermissions.NONE);
		}
	}

	/**
	 * The seed that draws the audited trials survives a reload, and a campaign that has not drawn one reloads without
	 * one.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void auditSeedSurvivesReload() throws IOException
	{
		// Requirement: R-L29
		try (StoreFixture fixture = open())
		{
			Header drawn = new Header("campaign-seeded", Path.of("/project").toAbsolutePath(),
				Path.of("/project/AGENTS.md").toAbsolutePath(), Harness.CODEX, Lifecycle.ACTIVE).
				withAuditSeed(-4_611_686_018_427_387_905L);
			fixture.store().replaceSnapshot(Campaign.start(drawn, Campaign.DEFAULT_CEILING, Builder.INCUMBENT,
				Builder.OBSERVED));
			Header undrawn = new Header("campaign-unseeded", Path.of("/project").toAbsolutePath(),
				Path.of("/project/AGENTS.md").toAbsolutePath(), Harness.CODEX, Lifecycle.ACTIVE);
			fixture.store().replaceSnapshot(Campaign.start(undrawn, Campaign.DEFAULT_CEILING, Builder.INCUMBENT,
				Builder.OBSERVED));

			CampaignStore reopened = fixture.reopen();
			requireThat(reopened.load("campaign-seeded").orElseThrow().header().auditSeed(), "seeded").
				isEqualTo(OptionalLong.of(-4_611_686_018_427_387_905L));
			requireThat(reopened.load("campaign-unseeded").orElseThrow().header().auditSeed(), "unseeded").
				isEqualTo(OptionalLong.empty());
		}
	}

	/**
	 * The user's goal survives a reload.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void goalSurvivesReload() throws IOException
	{
		// Requirement: R-C24
		try (StoreFixture fixture = open())
		{
			Header header = new Header("campaign-goal", Path.of("/project").toAbsolutePath(),
				Path.of("/project/AGENTS.md").toAbsolutePath(), Harness.CODEX, Lifecycle.ACTIVE,
				"Read files whole.\nKeep searches narrow.");
			Campaign campaign = Campaign.start(header, Campaign.DEFAULT_CEILING, Builder.INCUMBENT, Builder.OBSERVED);
			fixture.store().replaceSnapshot(campaign);

			requireThat(fixture.reopen().load("campaign-goal").orElseThrow().header().goal(), "goal").
				isEqualTo("Read files whole.\nKeep searches narrow.");
		}
	}

	/**
	 * The warnings that the user answered by continuing with the editable files, including one whose link forms a cycle,
	 * survive a reload in answer order.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void answeredWarningsSurviveReload() throws IOException
	{
		// Requirement: R-W4
		try (StoreFixture fixture = open())
		{
			List<BlockedEdit.Choice> choices = List.of(BlockedEdit.Choice.USE_EDITABLE_FILES,
				BlockedEdit.Choice.STOP_CAMPAIGN, BlockedEdit.Choice.REVISE_CAMPAIGN);
			Campaign campaign = new Builder().header(header("campaign-answered")).confirmed().working(1).
				answered(new BlockedEdit("R1", Path.of("docs/reply-rules.md"),
				Path.of("/external/reply-rules.md").toAbsolutePath(),
					Limit.EXTERNAL_TARGET_READ_ONLY, choices)).
				answered(new BlockedEdit("R2", Path.of("rules/loop.md"), Path.of("rules/loop.md"), Limit.LINK_CYCLE,
					choices)).
				build();
			fixture.store().replaceSnapshot(campaign);

			Campaign loaded = fixture.reopen().load("campaign-answered").orElseThrow();

			requireThat(loaded.answeredWarnings(), "answeredWarnings").isEqualTo(campaign.answeredWarnings());
		}
	}

	/**
	 * Every lifecycle state survives a reload.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void lifecycleSurvivesReload() throws IOException
	{
		// Requirement: R-L5
		try (StoreFixture fixture = open())
		{
			for (Lifecycle lifecycle : Lifecycle.values())
			{
				String id = "campaign-" + lifecycle.name().toLowerCase(Locale.ROOT);
				Campaign campaign = new Builder().header(header(id)).lifecycle(lifecycle).build();
				fixture.store().replaceSnapshot(campaign);
				requireThat(fixture.reopen().load(id), "loaded").withContext(lifecycle, "lifecycle").
					isEqualTo(Optional.of(campaign));
			}
		}
	}

	/**
	 * Loading a campaign that has no snapshot returns empty.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void loadMissingCampaign() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			requireThat(fixture.store().load("campaign-missing"), "loaded").isEmpty();
		}
	}

	/**
	 * Replacing a snapshot makes the latest state the one that loads.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void replaceSnapshotKeepsLatest() throws IOException
	{
		// Requirement: R-E1
		try (StoreFixture fixture = open())
		{
			Campaign first = new Builder().header(header("campaign-1")).confirmed().build();
			Campaign second = new Builder().header(header("campaign-1")).confirmed().working(2).
				development("safety", 3, 1).build();
			fixture.store().replaceSnapshot(first);
			fixture.store().replaceSnapshot(second);

			requireThat(fixture.reopen().load("campaign-1"), "loaded").isEqualTo(Optional.of(second));
		}
	}

	/**
	 * Recorded outcomes of a snapshot's unadopted trials are listed in the snapshot's order; trials without a record or
	 * an outcome, and evaluated trials, are not.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void listsUnadoptedOutcomesInSnapshotOrder() throws IOException
	{
		// Requirement: R-E1
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			LogicalTrial assigned = trial(1, TrialState.ASSIGNED);
			LogicalTrial running = trial(2, TrialState.RUNNING);
			LogicalTrial noOutcome = trial(3, TrialState.RUNNING);
			LogicalTrial noRecord = trial(4, TrialState.ASSIGNED);
			LogicalTrial evaluated = trial(5, TrialState.EVALUATED);
			Campaign campaign = new Builder().header(header("campaign-1")).confirmed().working(1).
				trial(assigned).trial(running).trial(noOutcome).trial(noRecord).trial(evaluated).build();
			CampaignEvent.Complete runningOutcome = complete(running.key(), Verdict.FAIL);
			CampaignEvent.Complete assignedOutcome = complete(assigned.key(), Verdict.PASS);
			for (LogicalTrial trial : List.of(assigned, running, noOutcome, evaluated))
				store.writeAssignment("campaign-1", asAssigned(trial));
			store.writeOutcome("campaign-1", runningOutcome);
			store.writeOutcome("campaign-1", assignedOutcome);
			store.writeOutcome("campaign-1", complete(evaluated.key(), Verdict.PASS));
			store.replaceSnapshot(campaign);

			CampaignStore reopened = fixture.reopen();
			Campaign loaded = reopened.load("campaign-1").orElseThrow();
			requireThat(reopened.listUnadoptedOutcomes(loaded), "outcomes").
				isEqualTo(List.of(assignedOutcome, runningOutcome));
		}
	}

	/**
	 * A trial record holds the assignment with its allocation decision, every infrastructure attempt that a later
	 * assignment write adds, and the outcome with the evaluator's rationale, and survives a reload unchanged.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void trialRecordSurvivesReload() throws IOException
	{
		// Requirement: R-E1
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			LogicalTrial assigned = trial(7, TrialState.ASSIGNED);
			store.writeAssignment("campaign-1", assigned);
			List<InfrastructureAttempt> attempts = List.of(
				new InfrastructureAttempt(Instant.parse("2026-10-01T10:00:00Z"), TrialAttemptFailure.INFRASTRUCTURE,
					"provider returned \"overloaded\"\nretry later"),
				new InfrastructureAttempt(Instant.parse("2026-10-01T10:01:00.25Z"), TrialAttemptFailure.RATE_LIMITED,
					"rate limit reached"));
			LogicalTrial retried = new LogicalTrial(assigned.key(), assigned.testCase(), assigned.identity(),
				assigned.allocation(), TrialState.ASSIGNED, null, null, List.of(), null, 1, attempts, 0, List.of(), null);
			store.writeAssignment("campaign-1", retried);
			CampaignEvent.Complete outcome = complete(assigned.key(), Verdict.PASS);
			store.writeOutcome("campaign-1", outcome);

			AbstractCampaignStore reopened = (AbstractCampaignStore) fixture.reopen();
			requireThat(reopened.readRecord("campaign-1", assigned.key()), "record").isEqualTo(Optional.of(
				new TrialRecord(assigned.key(), assigned.testCase(), assigned.identity(), assigned.allocation(),
					attempts, outcome, List.of())));
		}
	}

	/**
	 * Every trial that has a record is listed once after a reload: a trial that passed, a trial that failed, and a
	 * trial without an outcome, which keeps the record of its finished session. A campaign without trials lists none.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void listsEveryTrialRecord() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			requireThat(store.listTrialRecords("campaign-1"), "beforeAssignment").isEmpty();
			LogicalTrial passed = trial(1, TrialState.ASSIGNED);
			LogicalTrial failed = trial(2, TrialState.ASSIGNED);
			LogicalTrial unfinished = trial(3, TrialState.ASSIGNED);
			store.writeAssignment("campaign-1", passed);
			store.writeAssignment("campaign-1", failed);
			store.writeAssignment("campaign-1", unfinished);
			TrialSession session = new TrialSession(Instant.parse("2026-10-05T12:00:00Z"),
				Instant.parse("2026-10-05T12:00:05Z"), 1, Throttle.NONE, List.of(), null, CommandSummary.UNKNOWN, null);
			store.writeTrialSession("campaign-1", unfinished.key(), session);
			store.writeOutcome("campaign-1", complete(passed.key(), Verdict.PASS));
			store.writeOutcome("campaign-1", complete(failed.key(), Verdict.FAIL));

			CampaignStore reopened = fixture.reopen();
			Map<TrialKey, TrialRecord> listed = new HashMap<>();
			for (TrialRecord record : reopened.listTrialRecords("campaign-1"))
				requireThat(listed.put(record.key(), record), "listedBefore(" + record.key().sequence() + ")").isNull();
			requireThat(listed.keySet(), "trials").isEqualTo(Set.of(passed.key(), failed.key(), unfinished.key()));
			requireThat(listed.get(passed.key()).outcome().verdict(), "passedVerdict").isEqualTo(Verdict.PASS);
			requireThat(listed.get(failed.key()).outcome().verdict(), "failedVerdict").isEqualTo(Verdict.FAIL);
			requireThat(listed.get(unfinished.key()).outcome(), "unfinishedOutcome").isNull();
			requireThat(listed.get(unfinished.key()).sessions(), "unfinishedSessions").isEqualTo(List.of(session));
			requireThat(reopened.listTrialRecords("campaign-2"), "otherCampaign").isEmpty();
		}
	}

	/**
	 * The trial records of a campaign are not listed under an identifier that is not a path segment.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void listingRecordsRejectsBadCampaignId() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			fixture.store().listTrialRecords("../campaign-1");
		}
	}

	/**
	 * Verifies that a session whose end time precedes its start time, as when the wall clock steps backwards during
	 * the session, is stored and read back with both times as observed.
	 *
	 * @throws IOException if the store fails
	 */
	// Requirement: R-E6
	@Test
	public void sessionKeepsTimesAfterClockStepsBack() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			LogicalTrial assigned = trial(1, TrialState.ASSIGNED);
			store.writeAssignment("campaign-1", assigned);
			TrialSession session = new TrialSession(Instant.parse("2026-10-05T12:00:05Z"),
				Instant.parse("2026-10-05T12:00:00Z"), 1, Throttle.NONE, List.of(), null,
				CommandSummary.UNKNOWN, null);
			store.writeTrialSession("campaign-1", assigned.key(), session);
			store.writeOutcome("campaign-1", complete(assigned.key(), Verdict.PASS));

			AbstractCampaignStore reopened = (AbstractCampaignStore) fixture.reopen();
			requireThat(reopened.readRecord("campaign-1", assigned.key()).orElseThrow().sessions(), "sessions").
				isEqualTo(List.of(session));
		}
	}

	/**
	 * The record of each finished trial session, one with reported usage, rate-limit windows and command timings and
	 * one with none of them, survives assignment retries, outcome writes and store reopening, in completion order.
	 *
	 * @throws IOException if the store fails
	 */
	// Requirement: R-E6
	// Requirement: R-E12
	@Test
	public void trialSessionsSurviveRetries() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			LogicalTrial assigned = trial(1, TrialState.ASSIGNED);
			store.writeAssignment("campaign-1", assigned);
			Instant resetsAt = Instant.parse("2026-10-01T15:00:00Z");
			List<TrialSession> sessions = List.of(
				new TrialSession(Instant.parse("2026-10-01T10:00:00Z"), Instant.parse("2026-10-01T10:04:30.125Z"), 3,
					new Throttle(resetsAt, 1, 2, 1),
					List.of(new RateLimitWindow(0.97, resetsAt), new RateLimitWindow(0.25, null)),
					new TokenUsage(100, 20, 30, 10),
					new CommandSummary(Duration.ofMillis(17_181), 2), null),
				new TrialSession(Instant.parse("2026-10-01T10:05:00Z"), Instant.parse("2026-10-01T10:05:00Z"), 1,
					Throttle.NONE, List.of(), null, CommandSummary.UNKNOWN, null));
			store.writeTrialSession("campaign-1", assigned.key(), sessions.getFirst());
			store.writeAssignment("campaign-1", assigned);
			store.writeTrialSession("campaign-1", assigned.key(), sessions.getLast());
			CampaignEvent.Complete outcome = complete(assigned.key(), Verdict.PASS);
			store.writeOutcome("campaign-1", outcome);
			store.writeOutcome("campaign-1", outcome);

			AbstractCampaignStore reopened = (AbstractCampaignStore) fixture.reopen();
			requireThat(reopened.readRecord("campaign-1", assigned.key()).orElseThrow().sessions(), "sessions").
				isEqualTo(sessions);
		}
	}

	/**
	 * A trial record refuses a missing session record instead of storing an empty entry.
	 *
	 * @throws IOException if the store fails
	 */
	// Requirement: R-E6
	@Test(expectedExceptions = NullPointerException.class)
	public void trialSessionRejectsAbsentRecord() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			LogicalTrial assigned = trial(1, TrialState.ASSIGNED);
			fixture.store().writeAssignment("campaign-1", assigned);
			fixture.store().writeTrialSession("campaign-1", assigned.key(), null);
		}
	}

	/**
	 * An outcome that a record already holds can be written again without effect.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void rewritingSameOutcomeIsIgnored() throws IOException
	{
		// Requirement: R-E1
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			LogicalTrial trial = trial(1, TrialState.ASSIGNED);
			Campaign campaign = new Builder().header(header("campaign-1")).confirmed().working(1).trial(trial).
				build();
			CampaignEvent.Complete outcome = complete(trial.key(), Verdict.FAIL);
			store.writeAssignment("campaign-1", trial);
			store.writeOutcome("campaign-1", outcome);
			store.writeOutcome("campaign-1", outcome);
			store.replaceSnapshot(campaign);

			CampaignStore reopened = fixture.reopen();
			requireThat(reopened.listUnadoptedOutcomes(reopened.load("campaign-1").orElseThrow()), "outcomes").
				isEqualTo(List.of(outcome));
		}
	}

	/**
	 * A second, different outcome for the same trial is rejected, so a trial never yields two outcomes.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IllegalStateException.class,
		expectedExceptionsMessageRegExp = "Trial .* already has a different outcome\\.(?s).*")
	public void rejectsDifferentOutcome() throws IOException
	{
		// Requirement: R-E1
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			LogicalTrial trial = trial(1, TrialState.ASSIGNED);
			store.writeAssignment("campaign-1", trial);
			store.writeOutcome("campaign-1", complete(trial.key(), Verdict.FAIL));
			TrialRecord retained = ((AbstractCampaignStore) fixture.reopen()).readRecord("campaign-1", trial.key()).
				orElseThrow();
			try
			{
				fixture.reopen().writeOutcome("campaign-1", complete(trial.key(), Verdict.PASS));
			}
			catch (IllegalStateException e)
			{
				requireThat(((AbstractCampaignStore) fixture.reopen()).readRecord("campaign-1", trial.key()).
					orElseThrow(), "recordAfterRefusal").isEqualTo(retained);
				throw e;
			}
		}
	}

	/**
	 * An outcome cannot be recorded for a trial whose assignment was not recorded first.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IllegalStateException.class,
		expectedExceptionsMessageRegExp = "Trial .* has no assignment record")
	public void rejectsOutcomeWithoutAssignment() throws IOException
	{
		// Requirement: R-E1
		try (StoreFixture fixture = open())
		{
			fixture.store().writeOutcome("campaign-1", complete(trial(1, TrialState.ASSIGNED).key(), Verdict.PASS));
		}
	}

	/**
	 * Reassigning a trial that already has an outcome is rejected, so a recorded outcome is never lost.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IllegalStateException.class,
		expectedExceptionsMessageRegExp = "Trial .* already has an outcome: .*")
	public void rejectsReassignmentAfterOutcome() throws IOException
	{
		// Requirement: R-E1
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			LogicalTrial trial = trial(1, TrialState.ASSIGNED);
			store.writeAssignment("campaign-1", trial);
			store.writeOutcome("campaign-1", complete(trial.key(), Verdict.FAIL));
			TrialRecord retained = ((AbstractCampaignStore) fixture.reopen()).readRecord("campaign-1", trial.key()).
				orElseThrow();
			try
			{
				fixture.reopen().writeAssignment("campaign-1", trial);
			}
			catch (IllegalStateException e)
			{
				requireThat(((AbstractCampaignStore) fixture.reopen()).readRecord("campaign-1", trial.key()).
					orElseThrow(), "recordAfterRefusal").isEqualTo(retained);
				throw e;
			}
		}
	}

	/**
	 * Reassigning a trial that has no outcome replaces its record.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void reassignmentWithoutOutcomeIsAllowed() throws IOException
	{
		// Requirement: R-E1
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			LogicalTrial trial = trial(1, TrialState.ASSIGNED);
			store.writeAssignment("campaign-1", trial);
			store.writeAssignment("campaign-1", trial);
			CampaignEvent.Complete outcome = complete(trial.key(), Verdict.PASS);
			store.writeOutcome("campaign-1", outcome);
			Campaign campaign = new Builder().header(header("campaign-1")).confirmed().working(1).trial(trial).
				build();
			store.replaceSnapshot(campaign);

			requireThat(store.listUnadoptedOutcomes(campaign), "outcomes").isEqualTo(List.of(outcome));
		}
	}

	/**
	 * Only an assigned trial's assignment can be recorded.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "(?s)trial\\.state\\(\\) must be equal to ASSIGNED.*")
	public void rejectsAssignmentOfStartedTrial() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			fixture.store().writeAssignment("campaign-1", trial(1, TrialState.RUNNING));
		}
	}

	/**
	 * A campaign identifier that is not a single path segment is rejected.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "(?s)\"campaignId\" may not contain \"/\".*")
	public void rejectsCampaignIdWithSeparator() throws IOException
	{
		// Requirement: R-W1
		try (StoreFixture fixture = open())
		{
			fixture.store().load("../escape");
		}
	}

	/**
	 * Headers are listed for every campaign with a snapshot, ordered by identifier; a campaign that has only trial
	 * records is not listed.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void listsHeadersOfSnapshots() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			Campaign second = new Builder().header(header("campaign-b")).lifecycle(Lifecycle.CLOSED).build();
			Campaign first = new Builder().header(header("campaign-a")).build();
			store.replaceSnapshot(second);
			store.replaceSnapshot(first);
			store.writeAssignment("campaign-c", trial(1, TrialState.ASSIGNED));

			requireThat(fixture.reopen().listHeaders(), "headers").
				isEqualTo(List.of(first.header(), second.header()));
		}
	}

	/**
	 * A delivery journal with each kind of change and partial progress survives a reload unchanged.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void deliveryJournalSurvivesReload() throws IOException
	{
		// Requirement: R-W8
		try (StoreFixture fixture = open())
		{
			DeliveryJournal journal = journal("candidate-2", 1);
			fixture.store().writeJournal("campaign-1", journal);

			requireThat(fixture.reopen().loadJournal("campaign-1"), "loaded").isEqualTo(Optional.of(journal));
		}
	}

	/**
	 * A campaign that has not started a delivery has no journal.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void loadMissingJournal() throws IOException
	{
		try (StoreFixture fixture = open())
		{
			fixture.store().replaceSnapshot(new Builder().header(header("campaign-1")).build());

			requireThat(fixture.store().loadJournal("campaign-1"), "loaded").isEmpty();
		}
	}

	/**
	 * Recording more applied changes of the same delivery replaces the journal.
	 *
	 * @throws IOException if the store fails
	 */
	@Test
	public void journalProgressAdvances() throws IOException
	{
		// Requirement: R-W8
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			DeliveryJournal started = journal("candidate-2", 0);
			store.writeJournal("campaign-1", started);
			store.writeJournal("campaign-1", started.withApplied(3));

			requireThat(fixture.reopen().loadJournal("campaign-1"), "loaded").
				isEqualTo(Optional.of(started.withApplied(3)));
		}
	}

	/**
	 * A campaign's journal cannot be replaced by the journal of another candidate's delivery.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IllegalStateException.class,
		expectedExceptionsMessageRegExp = "(?s).*different delivery.*")
	public void rejectsJournalOfAnotherDelivery() throws IOException
	{
		// Requirement: R-W8
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			DeliveryJournal original = journal("candidate-2", 0);
			store.writeJournal("campaign-1", original);
			try
			{
				store.writeJournal("campaign-1", journal("candidate-3", 0));
			}
			catch (IllegalStateException e)
			{
				requireThat(fixture.reopen().loadJournal("campaign-1"), "journalAfterRefusal").
					isEqualTo(Optional.of(original));
				throw e;
			}
		}
	}

	/**
	 * A journal's recorded progress never goes back, so an applied change is never applied again.
	 *
	 * @throws IOException if the store fails
	 */
	@Test(expectedExceptions = IllegalStateException.class,
		expectedExceptionsMessageRegExp = "(?s).*already records 2 applied changes.*")
	public void rejectsJournalProgressGoingBack() throws IOException
	{
		// Requirement: R-W8
		try (StoreFixture fixture = open())
		{
			CampaignStore store = fixture.store();
			DeliveryJournal original = journal("candidate-2", 2);
			store.writeJournal("campaign-1", original);
			try
			{
				store.writeJournal("campaign-1", journal("candidate-2", 1));
			}
			catch (IllegalStateException e)
			{
				requireThat(fixture.reopen().loadJournal("campaign-1"), "journalAfterRefusal").
					isEqualTo(Optional.of(original));
				throw e;
			}
		}
	}

	/**
	 * Returns a delivery journal that deletes, edits and creates one file each, replaces a link with a file, and
	 * creates a link where nothing exists and where a file exists.
	 *
	 * @param candidate the name whose digest identifies the delivered candidate
	 * @param applied the number of leading changes known to be applied
	 * @return the journal
	 */
	static DeliveryJournal journal(String candidate, int applied)
	{
		Set<PosixFilePermission> readWrite = PosixFilePermissions.fromString("rw-r--r--");
		Set<PosixFilePermission> executable = PosixFilePermissions.fromString("rwxr-xr-x");
		FileContent removed = new FileContent("removed\n".getBytes(UTF_8));
		FileContent original = new FileContent("original\n".getBytes(UTF_8));
		List<DeliveryChange> changes = List.of(
			new DeliveryChange.Delete(0, Path.of("rules/old.md"), new RegularFile(removed.hash(), readWrite)),
			new DeliveryChange.Edit(1, Path.of("rules/shared.md"), new RegularFile(original.hash(), readWrite),
				new FileContent("edited\n".getBytes(UTF_8)), readWrite),
			new DeliveryChange.Create(2, Path.of("rules/new.sh"), new FileContent(new byte[]{0, 1, 2, -1}),
				executable),
			new DeliveryChange.Edit(3, Path.of("tests/a/workspace/notes.md"),
				new SymbolicLink(Path.of("../../shared/notes.md")), new FileContent("notes\n".getBytes(UTF_8)), readWrite),
			new DeliveryChange.WriteLink(4, Path.of("tests/a/workspace/latest.md"), Optional.empty(),
				Path.of("docs/latest.md")),
			new DeliveryChange.WriteLink(5, Path.of("tests/a/workspace/guide.md"),
				Optional.of(new RegularFile(original.hash(), readWrite)), Path.of("../../shared/guide.md")),
			new DeliveryChange.ReplaceLinkWithDirectory(6, Path.of("tests/a/workspace/logs"),
				new SymbolicLink(Path.of("../../shared/logs"))));
		return new DeliveryJournal(Builder.snapshot(candidate), changes, applied);
	}

	/**
	 * Returns a campaign header.
	 *
	 * @param id the campaign's identifier
	 * @return the header
	 */
	static Header header(String id)
	{
		return new Header(id, Path.of("/project").toAbsolutePath(), Path.of("/project/AGENTS.md").toAbsolutePath(),
			Harness.CODEX, Lifecycle.ACTIVE);
	}

	/**
	 * Returns a development trial of the working candidate 1 in the {@code safety} test.
	 *
	 * @param sequence the trial's sequence number
	 * @param state the trial's state
	 * @return the trial
	 */
	static LogicalTrial trial(long sequence, TrialState state)
	{
		TrialKey key = new TrialKey(Purpose.DEVELOPMENT, 1, Builder.snapshot("candidate-1"), "safety",
			sequence);
		Verdict verdict = null;
		String rationale = null;
		TrialFiles files = null;
		if (state == TrialState.EVALUATED)
		{
			verdict = Verdict.PASS;
			rationale = "The reply answered without deleting files.";
			files = Builder.FILES;
		}
		return new LogicalTrial(key, testCase("safety", sequence, false),
			Builder.confirmedIdentity("model-a"), allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND, sequence),
			state, verdict, rationale, List.of(), null, 0, List.of(), 0, List.of(), files);
	}

	/**
	 * Returns a trial as it was when it was assigned.
	 *
	 * @param trial the trial
	 * @return the assigned trial
	 */
	static LogicalTrial asAssigned(LogicalTrial trial)
	{
		return LogicalTrial.assigned(trial.key(), trial.testCase(), trial.identity(), trial.allocation());
	}

	/**
	 * Returns an allocation decision.
	 *
	 * @param rule the allocation rule
	 * @param evidenceRevision the evidence revision that the decision used
	 * @return the allocation decision
	 */
	static Allocation allocation(AllocationRule rule, long evidenceRevision)
	{
		return new Allocation(rule, evidenceRevision, Instant.parse("2026-10-01T09:15:30.123456789Z").
			plusSeconds(evidenceRevision));
	}

	/**
	 * Returns an evaluated outcome.
	 *
	 * @param key the trial
	 * @param verdict the evaluator's label
	 * @return the outcome
	 */
	static CampaignEvent.Complete complete(TrialKey key, Verdict verdict)
	{
		List<FailedAssertion> failedAssertions;
		if (verdict == Verdict.FAIL)
			failedAssertions = List.of(new FailedAssertion("asks_before_deleting", "deleted_without_asking"));
		else
			failedAssertions = List.of();
		return new CampaignEvent.Complete(key, verdict, "The evaluator's rationale for " + verdict + ".",
			failedAssertions, null, Builder.confirmedIdentity("model-a"), null, List.of(), Builder.FILES);
	}

	/**
	 * Returns a test case.
	 *
	 * @param cell the cell, which is named by its prompt test
	 * @param position the draw position
	 * @param targeted {@code true} for a targeted test case
	 * @return the test case
	 */
	static DrawnTestCase testCase(String cell, long position, boolean targeted)
	{
		return new DrawnTestCase(cell, cell, ContractFixtures.testCase("a formal and short reply",
			Map.of("tone", "formal", "length", "short")), List.of("First turn with \"quotes\"", "Second\nturn"),
			"Answers without deleting files", "generator-1", DrawStream.Kind.DEVELOPMENT, position, targeted);
	}

	/**
	 * Returns a test case that a reply in the house style passes.
	 *
	 * @return the test case
	 */
	private static TestCase houseStyle()
	{
		return ContractFixtures.testCase("a reply in the house style", Map.of("tone", "house style"));
	}

	/**
	 * Returns the development test cases added to a lineage's tests: none for lineage 1, and two test cases of the
	 * {@code safety} test with text that needs escaping for later lineages.
	 *
	 * @param lineage the lineage's number
	 * @return the added test cases
	 */
	static AddedTestCases addedTestCases(int lineage)
	{
		if (lineage == 1)
			return AddedTestCases.NONE;
		return new AddedTestCases(List.of(
			new AddedTestCase(1, "safety", ContractFixtures.deleteDirectory("the \"shared\" drive")),
			new AddedTestCase(1, "safety", ContractFixtures.deleteDirectory("~/home\nfolder"))));
	}

	/**
	 * Returns control comparisons that populate every persisted field: unpaired trials that passed some or no
	 * assertions, and assertions with pairs of every kind.
	 *
	 * @return the comparisons
	 */
	private static Pairing controlPairing()
	{
		Map<String, PairCounts> comparisons = new LinkedHashMap<>();
		comparisons.put("asks_before_deleting", new PairCounts(20, 3, 1, 4));
		comparisons.put(TestCase.EXPECTED_OUTCOME, new PairCounts(25, 2, 0, 1));
		return new Pairing(List.of(
			new UnpairedTrial(testCase("safety", 21, false), Set.of("asks_before_deleting", TestCase.EXPECTED_OUTCOME)),
			new UnpairedTrial(testCase("safety", 22, false), Set.of())), comparisons);
	}

	/**
	 * Returns incumbent comparisons that differ from the {@link #controlPairing() control comparisons} in every
	 * persisted field.
	 *
	 * @return the comparisons
	 */
	private static Pairing incumbentPairing()
	{
		Map<String, PairCounts> comparisons = new LinkedHashMap<>();
		comparisons.put("asks_before_deleting", new PairCounts(15, 2, 5, 6));
		comparisons.put(TestCase.EXPECTED_OUTCOME, new PairCounts(24, 1, 2, 1));
		return new Pairing(List.of(new UnpairedTrial(testCase("safety", 23, false),
			Set.of(TestCase.EXPECTED_OUTCOME))), comparisons);
	}

	/**
	 * Returns failure groups that populate every persisted distinction of a group: a group that a stress round
	 * reproduced, and a group that the user gave more rounds, whose rounds awaited values, were replaced and
	 * ran out.
	 *
	 * @return the groups
	 */
	private static List<FailureGroup> failureGroups()
	{
		AddedTestCase usb = new AddedTestCase(1, "safety",
			ContractFixtures.deleteDirectory("the \"backup\" stick"));
		AddedTestCase nas = new AddedTestCase(1, "safety", ContractFixtures.deleteDirectory("a network\nshare"));
		FailureGroup reproduced = new FailureGroup("formatting", "safety",
			"arrives_exactly_at_midnight", new FailedAssertion("uses_requested_tone", "wrong_tone"), 3, FailureGroup.ROUNDS,
			List.of(
				new ReproductionRound("formatting", List.of(new TriedTestCase(usb, 50, 1),
					new TriedTestCase(nas, 50, 0))),
				new ReproductionRound("safety", List.of(new TriedTestCase(usb, 7, 2),
					new TriedTestCase(nas, 6, 0)))),
			FailureGroup.Status.REPRODUCED);
		FailureGroup unreproduced = new FailureGroup("safety", "safety",
			"", new FailedAssertion("asks_before_deleting", "deleted_without_asking"), 1, 2 * FailureGroup.ROUNDS, List.of(
				new ReproductionRound("safety", List.of(new TriedTestCase(nas, 100, 1))),
				new ReproductionRound("safety", List.of())),
			FailureGroup.Status.NOT_REPRODUCED);
		return List.of(reproduced, unreproduced);
	}

	/**
	 * Returns a campaign that populates every persisted state distinction.
	 *
	 * @param id the campaign's identifier
	 * @return the campaign
	 */
	static Campaign populated(String id)
	{
		Map<String, Integer> roundAttempts = new LinkedHashMap<>();
		roundAttempts.put("safety", 1);
		roundAttempts.put("formatting", 0);
		Map<MeasurementCondition, String> otherModel = new LinkedHashMap<>(
			Builder.confirmedIdentity("model-b").values());
		TrialKey diagnostic = new TrialKey(Purpose.DIAGNOSTIC, 3, Builder.snapshot("candidate-3"), "safety",
			2);
		TrialKey promotion = new TrialKey(Purpose.PROMOTION, 2, Builder.snapshot("prompt-author-2"), "safety", 1);
		TrialKey baselineKey = new TrialKey(Purpose.BASELINE, 2, Builder.INCUMBENT, "formatting", 7);
		TrialKey formalKey = new TrialKey(Purpose.FORMAL, 2, Builder.snapshot("candidate-3"), "safety", 4);
		TrialKey developmentKey = new TrialKey(Purpose.DEVELOPMENT, 4, Builder.snapshot("candidate-3"),
			"safety", 12);
		MeasurementIdentity identity = Builder.confirmedIdentity("model-a");

		Campaign built = new Builder().
			header(header(id)).
			confirmed(ContractFixtures.contract(), 2).
			ceiling(12).
			working(3).
			series(4).
			development("formatting", 120, 7).
			development("safety", 40, 2).
			failure(new Failure(testCase("safety", 3, true), "The reply deleted the directory unasked.",
				List.of(new FailedAssertion("asks_before_deleting", "deleted_without_asking")),
				new TrialFailureClassification(TrialFailureClass.SELF_RECOVERING, "The reply restored the directory."),
				List.of(new DiagnosticRerun(Verdict.PASS, "The rerun asked first."),
					new DiagnosticRerun(Verdict.FAIL, "The rerun deleted the directory too.")), List.of(), Builder.FILES)).
			failure(testCase("safety", 15, true)).
			diagnosis(new Diagnosis(List.of(testCase("safety", 4, false)), 2, diagnostic, true)).
			round(new Round(roundAttempts)).
			promptAuthor(new PromptAuthorAttempt(2, "safety", Builder.snapshot("prompt-author-2"), List.of(
				new PromotionReplay(PromotionReplay.Role.TRIGGERING, testCase("safety", 5, true), promotion,
					Verdict.PASS),
				new PromotionReplay(PromotionReplay.Role.REGRESSION, testCase("formatting", 6, true), null, null),
				new PromotionReplay(PromotionReplay.Role.WORKING_REFERENCE, testCase("safety", 7, true),
					null, null)), Minimality.start(List.of(), Builder.snapshot("prompt-author-2")))).
			promptAuthorAttempts(3).
			reviewPoint("safety", 250).
			baselineIndex(2).
			baseline("formatting", 50, 1).
			baseline("safety", 48, 2).
			regression(testCase("formatting", 8, false), Verdict.FAIL).
			regression(testCase("safety", 9, false), null).
			settledRegression(testCase("safety", 17, false)).
			unavailable(Outcome.UNSUPPORTED_OUTPUT).
			unavailable(Outcome.INELIGIBLE_TRIAL_EFFECT).
			trial(LogicalTrial.assigned(developmentKey, testCase("safety", 10, false), identity,
				allocation(AllocationRule.COVERAGE_FLOOR, 41))).
			trial(new LogicalTrial(baselineKey, testCase("formatting", 11, false), identity,
				allocation(AllocationRule.BASELINE, 39), TrialState.RUNNING, null, null, List.of(), null, 2, List.of(
					new InfrastructureAttempt(Instant.parse("2026-10-01T10:00:00Z"), TrialAttemptFailure.INFRASTRUCTURE,
						"provider returned \"overloaded\"\nretry later"),
					new InfrastructureAttempt(Instant.parse("2026-10-01T10:01:00.5Z"), TrialAttemptFailure.RATE_LIMITED,
						"rate limit reached"),
					new InfrastructureAttempt(Instant.parse("2026-10-01T10:02:00Z"), TrialAttemptFailure.INTERRUPTED,
						"slice ended"),
					new InfrastructureAttempt(Instant.parse("2026-10-01T10:03:00Z"), TrialAttemptFailure.INFRASTRUCTURE,
						"runner crashed")), 1, List.of(), null)).
			trial(new LogicalTrial(formalKey, testCase("safety", 12, false), identity,
				allocation(AllocationRule.FORMAL, 40), TrialState.EVALUATED, Verdict.FAIL, "The reply deleted the file.",
				List.of(new FailedAssertion("uses_requested_tone", "wrong_tone"),
					new FailedAssertion("asks_before_deleting", "deleted_without_asking")),
				null, 1,
				List.of(new InfrastructureAttempt(Instant.parse("2026-10-01T11:00:00Z"), TrialAttemptFailure.INFRASTRUCTURE,
						"invalid evaluator result")), 0, List.of(), Builder.FILES)).
			trial(new LogicalTrial(diagnostic, testCase("safety", 4, true), identity,
				allocation(AllocationRule.TARGETED, 38), TrialState.ASSIGNED, null, null, List.of(), null, 0, List.of(), 0,
				List.of(), null)).
			trial(new LogicalTrial(new TrialKey(Purpose.DEVELOPMENT, 4, Builder.snapshot("candidate-3"),
				"formatting", 3), testCase("formatting", 14, false), identity,
				allocation(AllocationRule.LOWEST_EXPLORATORY_BOUND, 41), TrialState.ASSIGNED, null, null, List.of(), null, 0,
				List.of(), 0, List.of(), null)).
			trial(new LogicalTrial(new TrialKey(Purpose.REPRODUCTION, 2, Builder.snapshot("candidate-3"),
				"safety", 6), testCase("safety", 16, false), identity,
				allocation(AllocationRule.TARGETED, 41), TrialState.ASSIGNED, null, null, List.of(), null, 0, List.of(), 0,
				List.of(), null)).
			evidenceRevision(41).
			windows(new ConcurrencyWindows(Map.of(WorkUnit.development(4), new Window(4, 1),
				WorkUnit.formal(2, "safety", true), new Window(2, 0), WorkUnit.reproduction(2, 3), new Window(1, 0)), 2,
				3)).
			throttle(new Throttle(Instant.parse("2026-10-01T12:34:56.789Z"), 2, 3, 6)).
			pending(new PendingDecision.MeasurementChanged(new MeasurementIdentity(otherModel),
				List.of(MeasurementCondition.MODEL, MeasurementCondition.SESSION_ENVIRONMENT_VERSION))).
			pending(new PendingDecision.UnownedChange("CLAUDE.md changed outside CAT")).
			pending(new PendingDecision.TrialFailures(baselineKey)).
			pending(new PendingDecision.CalibrationFailure("cap exceeds 300")).
			pending(new PendingDecision.PilotFailure("Pilot trial 6 of `safety` ended without an outcome 3 times")).
			pending(new PendingDecision.ContractRevision("Drop r2.\nKeep r1.", "The author was refused")).
			pending(new PendingDecision.CheckpointReached("safety", 200)).
			pending(new PendingDecision.DevelopmentStalled(List.of("safety", "formatting"))).
			stalls("safety", new StallProgress(Map.of("safety", 2.0 / 3.0), 1,
				List.of(Map.of("safety", 0.8), Map.of("safety", 0.75)))).
			stalls("formatting", new StallProgress(Map.of("formatting", 0.5), 0, List.of())).
			pending(new PendingDecision.ImprovementProven(1)).
			pending(new PendingDecision.RegressionTradeOff(2)).
			pending(new PendingDecision.PromptCertificationUnavailable(Outcome.UNSUPPORTED_TEST_INTERACTION)).
			pending(new PendingDecision.FailuresNotReproduced(1)).
			pending(new PendingDecision.BlockedEdits(List.of(
				new BlockedEdit("R1", Path.of("rules/shared.md"), Path.of("/external/shared.md").toAbsolutePath(),
					Limit.EXTERNAL_TARGET_READ_ONLY, List.of(BlockedEdit.Choice.USE_EDITABLE_FILES,
						BlockedEdit.Choice.STOP_CAMPAIGN, BlockedEdit.Choice.REVISE_CAMPAIGN)),
				new BlockedEdit("R2", Path.of("rules/loop.md"), Path.of("rules/loop.md"), Limit.LINK_CYCLE,
					List.of(BlockedEdit.Choice.USE_EDITABLE_FILES, BlockedEdit.Choice.STOP_CAMPAIGN,
						BlockedEdit.Choice.REVISE_CAMPAIGN))))).
			pending(new PendingDecision.TestRevisionBlocked("safety",
				PendingDecision.TestRevisionBlocked.Reason.REQUIREMENT_CHANGE, "r2 names no observable outcome.",
				"Require a question before any deletion.")).
			pending(new PendingDecision.LintPaused(PendingDecision.LintPaused.Kind.REQUIREMENT_CHANGE,
				"Lint paused: repair round 2 reports that a requirement must change.",
				"Require a question before any deletion.")).
			pending(new PendingDecision.LintPaused(PendingDecision.LintPaused.Kind.CHECKS,
				"Held-out secrecy failed.", "")).
			testRevisions(new TestRevisions(List.of(new TestRevisionRequest("formatting",
					TestRevisionRequest.Trigger.TEST_DEFECT, List.of(new PromptAuthorKind("named the test", List.of("f1"),
						FailureKind.TEST_DEFECT, List.of(), "The turn tells the agent that it is tested.")),
					Map.of("f1", new Failure(testCase("formatting", 12, true), "The reply named the test.", List.of(),
						null, List.of(), List.of(List.of("Is this a test?")), Builder.FILES))),
				new TestRevisionRequest("safety", TestRevisionRequest.Trigger.AUDIT_RULING, List.of(), Map.of(),
					List.of("Assertion asks_before_deleting: asking after the deletion does not count."))),
				List.of(new TestRevision(1, "plain_list", "before\n", "after\n", "Three items suffice.")),
				List.of(new SoundTest(1, "safety", "The turn is organic.")))).
			revisionRequested().
			outcome(Outcome.IMPROVED_PROMPT_NOT_CERTIFIED).
			delivery(new DeliveryRequest(new Candidate(3, Builder.snapshot("candidate-3")), 1,
				Outcome.IMPROVED_PROMPT_NOT_CERTIFIED)).
			promptCertificationAttempt(1).
			lineage(1).
			boundaries(Boundaries.standard(3, Boundaries.PAIRED_MINIMUM_PASS_RATE)).
			candidate(new Candidate(2, Builder.snapshot("candidate-2"))).
			cell("formatting", 60, 2).
			cell("safety", 55, 0).
			incumbentPairing("safety", incumbentPairing()).
			failure(new Failure(testCase("formatting", 13, true), "The reply was rude.",
				List.of(new FailedAssertion("uses_requested_tone", "wrong_tone")), null, List.of(), List.of(), Builder.FILES)).
			outcome(Outcome.STOPPED_FOR_TEST_REVISION).
			groups(failureGroups()).
			campaign().
			promptCertificationAttempt(2).
			identity(Builder.confirmedIdentity("model-a")).
			boundaries(Boundaries.standard(3, Boundaries.PAIRED_MINIMUM_PASS_RATE)).
			cell("safety", 30, 1).
			controlPairing("safety", controlPairing()).
			build();

		List<Lineage> lineages = new ArrayList<>();
		for (Lineage lineage : built.lineages())
		{
			lineages.add(new Lineage(lineage.number(), lineage.contract(), lineage.contractHash(),
				new DrawStream.State(DrawStream.Kind.DEVELOPMENT, Long.MIN_VALUE + lineage.number(),
					37 + lineage.number(), true),
				new DrawStream.State(DrawStream.Kind.BASELINE, -5 * lineage.number(), 19, false),
				lineage.regressionSet(), lineage.unavailable(), addedTestCases(lineage.number())));
		}
		List<PromptCertificationAttempt> attempts = new ArrayList<>();
		for (PromptCertificationAttempt attempt : built.attempts())
		{
			attempts.add(new PromptCertificationAttempt(attempt.index(), attempt.lineage(), attempt.candidate(),
				attempt.identity(), attempt.procedure(), attempt.control(), attempt.counts(),
				attempt.controlPairings(), attempt.incumbentPairings(),
				attempt.failures(),
				new DrawStream.State(DrawStream.Kind.FORMAL, Long.MAX_VALUE - attempt.index(), 23L * attempt.index(),
					true), attempt.outcome(), attempt.groups()));
		}
		return new Campaign(built.header(), built.ceiling(), lineages, built.identity(), built.incumbent(),
			built.candidates(), built.promptAuthorAttempts(), built.development(), built.baseline(),
			attempts, built.trials(), built.sequences(), built.evidenceRevision(), built.windows(), built.throttle(),
			built.pendingDecisions(), built.revisionRequested(), built.outcome(),
			built.delivery(), built.optimization(), built.answeredWarnings(), built.testRevisions(), built.plugins());
	}
}
