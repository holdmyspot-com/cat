package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.adapter.test.TestSessions;
import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.DeliveryRequest;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.cli.test.GitlessForks;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult;
import com.holdmyspot.cat.common.optimizer.execution.CacheEntry;
import com.holdmyspot.cat.common.optimizer.execution.Cleanup;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import com.holdmyspot.cat.common.optimizer.execution.WordingSensitivityCheckResult;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.DeliveredCalibration;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionFile;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionRun;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tests that a campaign selects the evaluator of each evaluated assertion that has no valid selection, stores what it
 * selected, and resumes a selection that stopped without repeating a completed session.
 */
public final class SelectionRunTest
{
	private static final String CAMPAIGN = "campaign";
	private static final Pattern CERTIFICATION_ID = Pattern.compile("c\\d+-t\\d+");
	private static final Pattern THIRD_SET_TRIAL = Pattern.compile("\\[t3\\d\\d] Reply");
	/**
	 * A turn of a trial of the second set of assertion certification, whose trials the script numbers from 200.
	 */
	private static final Pattern SECOND_SET_TRIAL = Pattern.compile("\\[t2\\d\\d] Reply");
	/**
	 * A turn of a trial of the fourth set of assertion certification, whose trials the script numbers from 400.
	 */
	private static final Pattern FOURTH_SET_TRIAL = Pattern.compile("\\[t4\\d\\d] Reply");
	/**
	 * A final message of the contract author that holds no trials, which CAT refuses.
	 */
	private static final String REFUSED_TRIALS = "The trials are not ready.";
	/**
	 * The intent of a trial of the first set of assertion certification, whose trials the script numbers from 100.
	 */
	private static final Pattern CERTIFICATION_TRIAL = Pattern.compile("Intent number 1\\d\\d\\.");
	/**
	 * The id, the intent or the prompt of the trial number 150, which a session of assertion certification writes.
	 */
	private static final Pattern CERTIFICATION_CONTENT =
		Pattern.compile("c1-t150|Reply number 150 |Intent number 150\\.");
	/**
	 * The id, the intent or the prompt of a trial that a session of assertion certification or its replacement writes.
	 */
	private static final Pattern CERTIFICATION_SESSION =
		Pattern.compile("c\\d+-t\\d{3}|number [1-9]\\d\\d[. ]|number 100\\d\\d[. ]");
	/**
	 * What the record of an assertion evaluator's session holds: the field of its answer that lists the verdicts, quoted
	 * inside the record's JSON.
	 */
	private static final String RECORDED_VERDICTS = "\\\"assertions\\\"";
	/**
	 * How long a session that waits for another assertion's step waits before the test fails.
	 */
	private static final int PATIENCE_SECONDS = 10;
	private final SelectionFixture fixture = new SelectionFixture();

	/**
	 * A pending assertion is selected, its selection and cache are stored, and a second run starts no session.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void pendingAssertionIsSelectedAndStored() throws IOException, InterruptedException
	{
		// Requirement: R-L28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig rig = new Rig(root, script, CAMPAIGN);

			SelectionRun.Result first = rig.run(script);

			requireThat(first.notices(), "notices").isEmpty();
			requireThat(first.selections().size(), "selections").isEqualTo(1);
			RecordedSelection selection = first.selections().getFirst();
			requireThat(selection.harness(), "harness").isEqualTo(Harness.CLAUDE);
			requireThat(selection.assertionId(), "assertion").isEqualTo(SelectionFixture.ASSERTION_ID);
			requireThat(new SelectionFile(rig.directory, fixture.json, Yielding.fileReplacer()).read(),
				"stored").isEqualTo(first.selections());
			requireThat(rig.store.readTunedAssertionCaches(CAMPAIGN, fixture.test.id()).keySet(), "caches").
				isEqualTo(Set.of(SelectionFixture.ASSERTION_ID));
			int sessions = script.everything.size();

			SelectionRun.Result second = rig.run(script);

			requireThat(second.selections(), "secondSelections").isEqualTo(first.selections());
			requireThat(script.everything.size(), "sessionsAfterSecondRun").isEqualTo(sessions);
		}
	}

	/**
	 * A selection that stops after some sessions leaves the assertion without a valid selection and says so, and the
	 * run that follows repeats no session that completed.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void restartRepeatsNoCompletedSession() throws IOException, InterruptedException
	{
		// Requirement: R-L28
		// Requirement: R-L25
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig rig = new Rig(root, script, CAMPAIGN);
			AtomicBoolean stopped = new AtomicBoolean(true);
			SelectionSessions flaky = request ->
			{
				if (request.role() == SessionRole.EVALUATOR && stopped.get())
					return new SessionResult.Failed("The provider is unavailable.", List.of());
				return script.run(request);
			};

			SelectionRun.Result first = rig.run(flaky);

			requireThat(first.selections(), "selections").isEmpty();
			requireThat(first.notices().size(), "notices").isEqualTo(1);
			requireThat(first.notices().getFirst(), "notice").contains(fixture.test.id()).
				contains(SelectionFixture.ASSERTION_ID).contains("The provider is unavailable.").
				contains("`start`").doesNotContain("xhigh");
			requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authoredBefore").isEqualTo(1);
			stopped.set(false);

			SelectionRun.Result second = rig.run(flaky);

			requireThat(second.notices(), "secondNotices").isEmpty();
			requireThat(second.selections().size(), "secondSelections").isEqualTo(1);
			requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authoredAfter").isEqualTo(1);
		}
	}

	/**
	 * A campaign whose store holds no cache for an assertion reuses the cache that an earlier campaign delivered in the
	 * project's calibration folder, and tunes nothing.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void anotherCampaignReusesDeliveredCache() throws IOException, InterruptedException
	{
		// Requirement: R-L28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig earlier = new Rig(Files.createDirectory(root.resolve("earlier")), script, CAMPAIGN);
			earlier.run(script);
			int authored = script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size();
			requireThat(authored, "authored").isEqualTo(1);
			TunedAssertionCache cache = earlier.store.readTunedAssertionCaches(CAMPAIGN, fixture.test.id()).
				get(SelectionFixture.ASSERTION_ID);
			Path project = Files.createDirectory(root.resolve("delivered"));
			Path testDirectory = Path.of("prompts");
			Path folder = project.resolve(testDirectory).resolve(TunedAssertionCacheFiles.FOLDER).
				resolve(SelectionFixture.ASSERTION_ID);
			for (Map.Entry<String, byte[]> file : TunedAssertionCacheFiles.write(fixture.json, cache).entrySet())
			{
				Path target = folder.resolve(file.getKey());
				Files.createDirectories(target.getParent());
				Files.write(target, file.getValue());
			}
			DeliveredCalibration delivered = DeliveredCalibration.ofProject(fixture.json, project,
				Map.of(fixture.test.id(), testDirectory));
			Rig later = new Rig(Files.createDirectory(root.resolve("later")), script, "later-campaign");

			SelectionRun.Result result = later.run(script, delivered);

			requireThat(result.notices(), "notices").isEmpty();
			requireThat(result.selections().size(), "selections").isEqualTo(1);
			requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authoredAfter").
				isEqualTo(authored);
		}
	}

	/**
	 * A campaign whose store holds a cache for an assertion keeps it, whatever the project's calibration folder holds.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void campaignCacheWinsOverDeliveredCache() throws IOException, InterruptedException
	{
		// Requirement: R-L28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig rig = new Rig(Files.createDirectory(root.resolve("campaign")), script, CAMPAIGN);
			rig.run(script, DeliveredCalibration.none());
			int authored = script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size();
			Files.delete(FileCampaignStore.heldOutDirectory(rig.directory).resolve(SelectionFile.NAME));
			Path project = Files.createDirectory(root.resolve("delivered"));
			Path folder = Files.createDirectories(project.resolve("prompts").resolve(
				TunedAssertionCacheFiles.FOLDER).resolve(SelectionFixture.ASSERTION_ID));
			Files.writeString(folder.resolve(TunedAssertionCacheFiles.TUNING), "not json");
			DeliveredCalibration delivered = DeliveredCalibration.ofProject(fixture.json, project,
				Map.of(fixture.test.id(), Path.of("prompts")));

			SelectionRun.Result result = rig.run(script, delivered);

			requireThat(result.notices(), "notices").isEmpty();
			requireThat(result.selections().size(), "selections").isEqualTo(1);
			requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authoredAfter").
				isEqualTo(authored);
		}
	}

	/**
	 * A malformed delivered calibration folder keeps the xhigh tier deciding the assertion and says where the folder is.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void malformedDeliveredCacheIsReported() throws IOException, InterruptedException
	{
		// Requirement: R-L28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Path project = Files.createDirectory(root.resolve("delivered"));
			Path folder = Files.createDirectories(project.resolve("prompts").resolve(
				TunedAssertionCacheFiles.FOLDER).resolve(SelectionFixture.ASSERTION_ID));
			Files.writeString(folder.resolve(TunedAssertionCacheFiles.TUNING), "not json");
			DeliveredCalibration delivered = DeliveredCalibration.ofProject(fixture.json, project,
				Map.of(fixture.test.id(), Path.of("prompts")));
			Rig rig = new Rig(Files.createDirectory(root.resolve("campaign")), script, CAMPAIGN);

			SelectionRun.Result result = rig.run(script, delivered);

			requireThat(result.selections(), "selections").isEmpty();
			requireThat(result.notices().size(), "notices").isEqualTo(1);
			requireThat(result.notices().getFirst(), "notice").contains(TunedAssertionCacheFiles.TUNING);
		}
	}

	/**
	 * A selection that stops at assertion certification after the cheapest tier was tuned and checked leaves the tuned
	 * entry in the project's tuning store with the assertion tuning trials, and nothing in the campaign's own store.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void unfinishedSelectionKeepsTunedEntry() throws IOException, InterruptedException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = tuning();
			Rig rig = new Rig(root, script, CAMPAIGN);

			SelectionRun.Result result = rig.run(failing(script, SelectionRunTest::certifies));

			requireThat(result.selections(), "selections").isEmpty();
			requireThat(result.unfinished().size(), "unfinished").isEqualTo(1);
			TunedAssertionCache kept = stored(rig);
			requireThat(kept.trials().size(), "trials").isEqualTo(SelectionFixture.TRIALS);
			requireThat(kept.entries().size(), "entries").isEqualTo(1);
			CacheEntry entry = kept.entries().getFirst();
			requireThat(entry.check(), "check").isEqualTo(WordingSensitivityCheckResult.PASSED);
			requireThat(entry.text(), "text").contains("version 1");
			requireThat(rig.store.readTunedAssertionCaches(CAMPAIGN, fixture.test.id()).keySet(), "campaignCaches").
				isEmpty();
		}
	}

	/**
	 * A later campaign that has no calibration folder beside the scenario reuses the entry that the tuning store holds:
	 * no session writes assertion tuning trials, no tier is tuned again, the stored text is the one that the evaluator
	 * reads, and the campaign starts one session that writes assertion certification trials and evaluates the 59
	 * trials.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void laterCampaignReusesUndeliveredEntry() throws IOException, InterruptedException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript first = tuning();
			Rig earlier = new Rig(Files.createDirectory(root.resolve("earlier")), first, CAMPAIGN);
			earlier.run(failing(first, SelectionRunTest::certifies));
			String text = stored(earlier).entries().getFirst().text();
			SelectionScript second = agreeing();
			Rig later = sharing(Files.createDirectory(root.resolve("later")), second, "later-campaign", earlier);

			SelectionRun.Result result = later.run(second);

			requireThat(result.notices(), "notices").isEmpty();
			requireThat(result.selections().size(), "selections").isEqualTo(1);
			requireThat(result.selections().getFirst().tunedText(), "tunedText").isEqualTo(text);
			requireThat(tuningSessions(second), "tuningSessions").isEqualTo(0);
			requireThat(second.requests(SessionRole.ASSERTION_REWRITER), "rewriteSessions").isEmpty();
			requireThat(second.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authorSessions").isEqualTo(1);
			requireThat(second.requests(SessionRole.EVALUATOR).size(), "evaluatorSessions").isEqualTo(59);
			for (SessionRequest request : second.requests(SessionRole.EVALUATOR))
				requireThat(request.turns().getFirst(), "evaluatorRequest").contains(text);
		}
	}

	/**
	 * A selection that stops after the assertion tuning trials were checked and before any tier's tuning ended keeps
	 * the trials in the tuning store and no entry, so that a later campaign writes no new trials and tunes from the text
	 * in the scenario.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void unfinishedLaneKeepsTuningTrials() throws IOException, InterruptedException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript first = agreeing();
			Rig earlier = new Rig(Files.createDirectory(root.resolve("earlier")), first, CAMPAIGN);

			SelectionRun.Result result = earlier.run(failing(first,
				request -> request.role() == SessionRole.EVALUATOR));

			requireThat(result.unfinished().size(), "unfinished").isEqualTo(1);
			TunedAssertionCache kept = stored(earlier);
			requireThat(kept.trials().size(), "trials").isEqualTo(SelectionFixture.TRIALS);
			requireThat(kept.entries(), "entries").isEmpty();
			SelectionScript second = agreeing();
			Rig later = sharing(Files.createDirectory(root.resolve("later")), second, "later-campaign", earlier);

			SelectionRun.Result next = later.run(second);

			requireThat(next.notices(), "notices").isEmpty();
			requireThat(next.selections().size(), "selections").isEqualTo(1);
			requireThat(tuningSessions(second), "tuningSessions").isEqualTo(0);
			requireThat(next.selections().getFirst().tunedText(), "tunedText").isEqualTo(SelectionFixture.ORIGINAL_TEXT);
			for (SessionRequest request : second.requests(SessionRole.EVALUATOR))
				requireThat(request.turns().getFirst(), "evaluatorRequest").contains(SelectionFixture.ORIGINAL_TEXT);
			requireThat(stored(later).trials().size(), "laterTrials").isEqualTo(SelectionFixture.TRIALS);
		}
	}

	/**
	 * An entry that the tuning store holds with a wording sensitivity check that never ran, because its tuning stopped at
	 * the rewrite limit, is kept as a record and tuned again from the text in the scenario by a later campaign.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void storedNotRunEntryIsNotReused() throws IOException, InterruptedException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript.Evaluator stubborn = evaluation ->
			{
				String expected = SelectionFixture.expectedOf(evaluation.trial());
				if (evaluation.model().equals("model-low") && evaluation.trial() == 0)
					return SelectionFixture.opposite(expected);
				return expected;
			};
			SelectionScript first = new SelectionScript(fixture, stubborn,
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig earlier = new Rig(Files.createDirectory(root.resolve("earlier")), first, CAMPAIGN);
			earlier.run(first);
			CacheEntry unchecked = stored(earlier).entries().stream().
				filter(entry -> entry.model().equals("model-low")).findFirst().orElseThrow();
			requireThat(unchecked.check(), "check").isEqualTo(WordingSensitivityCheckResult.NOT_RUN);
			requireThat(unchecked.agreed(), "agreed").isFalse();
			List<SelectionScript.Rewriting> rewritings = new ArrayList<>();
			SelectionScript second = new SelectionScript(fixture, stubborn, rewriting ->
			{
				rewritings.add(rewriting);
				return SelectionScript.rewriteAll(fixture, rewriting);
			});
			Rig later = sharing(Files.createDirectory(root.resolve("later")), second, "later-campaign", earlier);

			later.run(second);

			requireThat(rewritings, "rewritings").isNotEmpty();
			requireThat(rewritings.getFirst().version(), "startVersion").isEqualTo(0);
			requireThat(tuningSessions(second), "tuningSessions").isEqualTo(0);
		}
	}

	/**
	 * The tuning store never holds a trial of assertion certification, not while an attempt runs and not when the
	 * selection ends: after a passed attempt it holds only the assertion tuning trials, and after a failed attempt it
	 * also holds the mismatched trials, which joined the assertion tuning trials.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void storeHoldsNoValidationTrial() throws IOException, InterruptedException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript passing = agreeing();
			Rig passed = new Rig(Files.createDirectory(root.resolve("passed")), passing, CAMPAIGN);
			Set<String> watched = new LinkedHashSet<>();

			SelectionRun.Result first = passed.run(watching(passing, passed, watched));

			requireThat(first.selections().size(), "passedSelections").isEqualTo(1);
			requireThat(certificationIds(stored(passed)), "passedIds").isEmpty();
			requireThat(watched, "passedWatched").isEmpty();
			SelectionScript.Evaluator mismatching = evaluation ->
			{
				String expected = SelectionFixture.expectedOf(evaluation.trial());
				if (evaluation.model().equals("model-low") && evaluation.trial() == 105 && evaluation.version() == 0)
					return SelectionFixture.opposite(expected);
				return expected;
			};
			SelectionScript failing = new SelectionScript(fixture, mismatching,
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig failed = new Rig(Files.createDirectory(root.resolve("failed")), failing, CAMPAIGN);
			Set<String> seen = new LinkedHashSet<>();

			SelectionRun.Result second = failed.run(watching(failing, failed, seen));

			requireThat(second.selections().size(), "failedSelections").isEqualTo(1);
			requireThat(certificationIds(stored(failed)), "failedIds").isEqualTo(List.of("c1-t105"));
			requireThat(seen, "failedWatched").isEqualTo(Set.of("c1-t105"));
		}
	}

	/**
	 * After a selection finishes, the campaign's held-out directory still holds the trials of assertion certification and
	 * the verdict of every evaluator session, and no file of the campaign outside it holds either.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void finishedSelectionKeepsCertification() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = agreeing();
			Rig rig = new Rig(root, script, CAMPAIGN);

			SelectionRun.Result result = rig.run(script);

			requireThat(result.selections().size(), "selections").isEqualTo(1);
			requireHeldOut(rig, script);
		}
	}

	/**
	 * A selection that stops among the verdicts on the trials of assertion certification keeps the trials and the
	 * verdicts in the campaign's held-out directory only, and the run that follows repeats no session that completed.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void unfinishedSelectionKeepsCertification() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// Requirement: R-L28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = agreeing();
			Rig rig = new Rig(root, script, CAMPAIGN);

			SelectionRun.Result first = rig.run(failing(script, request -> request.role() == SessionRole.EVALUATOR &&
				request.turns().getFirst().contains("Reply number 150 ")));

			requireThat(first.selections(), "selections").isEmpty();
			requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authoredBefore").isEqualTo(2);
			requireHeldOut(rig, script);

			SelectionRun.Result second = rig.run(script);

			requireThat(second.selections().size(), "secondSelections").isEqualTo(1);
			requireThat(script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).size(), "authoredAfter").isEqualTo(2);
			// A session that ran again would have replaced its record, leaving fewer records than sessions
			requireHeldOut(rig, script);
		}
	}

	/**
	 * The record of what selection decided keeps each mismatch on a trial of assertion certification, with its trial,
	 * class, kind and verdicts, in the campaign's held-out directory only, both while another assertion's selection is
	 * unfinished and after every selection finished.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void certificationMismatchesAreHeldOut() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// Requirement: R-L28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = mistakingCertificationTrials();
			List<PromptTest> tests = assertionTests();
			Rig rig = new Rig(root, script, tests, 1);

			SelectionRun.Result first = rig.run(failing(script, request ->
				request.role() == SessionRole.EVALUATOR_TRIALS_AUTHOR && laneOf(tests, request) == tests.getLast()));

			requireThat(first.unfinished().stream().map(SelectionRun.Unfinished::testId).toList(), "unfinished").
				isEqualTo(List.of(tests.getLast().id()));
			requireMismatchesHeldOut(rig, root, first.selections(), 2);

			SelectionRun.Result second = rig.run(script);

			requireThat(second.unfinished(), "secondUnfinished").isEmpty();
			requireMismatchesHeldOut(rig, root, second.selections(), 3);
		}
	}

	/**
	 * Removing a campaign's files, as happens after a prompt certified delivery, removes the trials of assertion
	 * certification and the verdicts on them.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void cleanupRemovesCertification() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// Requirement: R-I13
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run")).toRealPath();
			SelectionScript script = agreeing();
			Rig rig = new Rig(root, script, CAMPAIGN);
			rig.run(script);
			requireHeldOut(rig, script);
			Campaign campaign = new Builder().outcome(Outcome.PROMPT_CERTIFIED).
				delivery(new DeliveryRequest(new Candidate(2, Builder.snapshot("candidate-2")), 1,
					Outcome.PROMPT_CERTIFIED)).
				header(new Header(CAMPAIGN, rig.project, rig.project.resolve("CLAUDE.md"), Harness.CLAUDE,
					Lifecycle.FINISHED)).
				build();
			Cleanup removing = new Cleanup(new FileLocks(), rig.project, rig.directory.getParent(),
				new GitlessForks(Set.of(), Yielding.fileReplacer()), List.of(), fixture.json, Yielding.fileReplacer());

			Cleanup.Removal removal = removing.end(campaign, new DeliveryResult.Delivered(Outcome.PROMPT_CERTIFIED,
				new Applicability(Applicability.Status.CURRENT, false, List.of()), List.of(), List.of(), List.of(), ""));

			requireThat(removal, "removal").isEqualTo(new Cleanup.Removal.Removed());
			requireThat(holding(root, CERTIFICATION_TRIAL.asPredicate()), "trialsLeft").isEmpty();
			requireThat(holding(root, text -> text.contains(RECORDED_VERDICTS)), "verdictsLeft").isEmpty();
		}
	}

	/**
	 * When the project's tuning store and the calibration folder beside the scenario both hold the current tuning
	 * identity, the campaign uses the one whose entries were used later, whole and not merged, whichever one it is.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void lookupTakesLaterOfStoreAndDelivered() throws IOException, InterruptedException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript first = tuning();
			Rig earlier = new Rig(Files.createDirectory(root.resolve("earlier")), first, CAMPAIGN);
			earlier.run(failing(first, SelectionRunTest::certifies));
			TunedAssertionCache kept = stored(earlier);
			CacheEntry entry = kept.entries().getFirst();
			String storedText = entry.text();
			String deliveredText = "Delivered text, version 9.";
			Instant start = fixture.clock.instant();
			Path project = Files.createDirectory(root.resolve("delivered"));
			DeliveredCalibration delivered = DeliveredCalibration.ofProject(fixture.json, project,
				Map.of(fixture.test.id(), Path.of("prompts")));
			deliver(project, kept, entry, deliveredText, start.minus(Duration.ofHours(1)));
			fixture.clock.advance(Duration.ofHours(1));
			SelectionScript second = agreeing();
			Rig storeLater = sharing(Files.createDirectory(root.resolve("store-later")), second, "store-later",
				earlier);

			storeLater.run(second, delivered);

			requireThat(second.requests(SessionRole.EVALUATOR), "storeLaterRequests").isNotEmpty();
			for (SessionRequest request : second.requests(SessionRole.EVALUATOR))
			{
				requireThat(request.turns().getFirst(), "storeLaterRequest").contains(storedText).
					doesNotContain(deliveredText);
			}
			deliver(project, kept, entry, deliveredText, start.plus(Duration.ofHours(10)));
			fixture.clock.advance(Duration.ofHours(1));
			SelectionScript third = agreeing();
			Rig deliveredLater = sharing(Files.createDirectory(root.resolve("delivered-later")), third,
				"delivered-later", earlier);

			deliveredLater.run(third, delivered);

			requireThat(third.requests(SessionRole.EVALUATOR), "deliveredLaterRequests").isNotEmpty();
			for (SessionRequest request : third.requests(SessionRole.EVALUATOR))
			{
				requireThat(request.turns().getFirst(), "deliveredLaterRequest").contains(deliveredText).
					doesNotContain(storedText);
			}
		}
	}

	/**
	 * A tuning store that cannot be read does not end the selection: the campaign says that it ignored the store, tunes
	 * the assertion from the text in the scenario, and replaces what it could not read.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void unreadableStoreIsIgnoredWithNotice() throws IOException, InterruptedException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = agreeing();
			Rig rig = new Rig(root, script, CAMPAIGN);
			Path folder = Files.createDirectories(rig.tuningFolder());
			Files.writeString(folder.resolve(TunedAssertionCacheFiles.TUNING), "not json");

			SelectionRun.Result result = rig.run(script);

			requireThat(result.unfinished(), "unfinished").isEmpty();
			requireThat(result.selections().size(), "selections").isEqualTo(1);
			requireThat(result.notices().size(), "notices").isEqualTo(1);
			requireThat(result.notices().getFirst(), "notice").contains(TunedAssertionCacheFiles.TUNING).
				contains(fixture.test.id());
			requireThat(tuningSessions(script), "tuningSessions").isEqualTo(1);
			requireThat(stored(rig).entries().size(), "entries").isEqualTo(1);
		}
	}

	/**
	 * A campaign that stopped during assertion certification, after the tuning store was written, resumes without
	 * starting any session that it recorded: the sessions of the stopped run and of the resumed run add up to those of
	 * a run that did not stop.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeWithTuningStoreRepeatsNoSession() throws IOException, InterruptedException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript whole = tuning();
			new Rig(Files.createDirectory(root.resolve("whole")), whole, CAMPAIGN).run(whole);
			SelectionScript script = tuning();
			Rig rig = new Rig(Files.createDirectory(root.resolve("stopped")), script, CAMPAIGN);
			AtomicBoolean stopped = new AtomicBoolean(true);
			SelectionSessions flaky = request ->
			{
				if (stopped.get() && certifies(request))
					return new SessionResult.Failed("The provider is unavailable.", List.of());
				return script.run(request);
			};

			SelectionRun.Result first = rig.run(flaky);

			requireThat(first.unfinished().size(), "unfinished").isEqualTo(1);
			requireThat(stored(rig).entries().size(), "storedEntries").isEqualTo(1);
			stopped.set(false);

			SelectionRun.Result second = rig.run(flaky);

			requireThat(second.notices(), "secondNotices").isEmpty();
			requireThat(second.selections().size(), "secondSelections").isEqualTo(1);
			requireThat(script.everything.size(), "sessions").isEqualTo(whole.everything.size());
		}
	}

	/**
	 * A campaign that stopped during assertion certification after its entry got two replacement sets of assertion
	 * tuning trials resumes with none left for the entry, so the first set of assertion certification that fails the
	 * wording sensitivity check is not replaced.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeKeepsReplacementCount() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			// The first two tuning sets and every set of assertion certification fail the check
			SelectionScript script = agreeing().altering(evaluation ->
			{
				String expected = SelectionFixture.expectedOf(evaluation.trial());
				if (evaluation.condition() == 2 && evaluation.trial() < 2000)
					return expected;
				return SelectionFixture.opposite(expected);
			});
			Rig rig = new Rig(root, script, CAMPAIGN);
			AtomicBoolean stopped = new AtomicBoolean(true);
			SelectionSessions flaky = request ->
			{
				if (stopped.get() && request.role() == SessionRole.EVALUATOR_TRIALS_AUTHOR &&
					request.turns().getFirst().contains("Write exactly 59"))
				{
					return new SessionResult.Failed("The provider is unavailable.", List.of());
				}
				return script.run(request);
			};
			requireThat(rig.run(flaky).unfinished().size(), "unfinished").isEqualTo(1);
			stopped.set(false);

			SelectionRun.Result resumed = rig.run(flaky);

			requireThat(resumed.selections().size(), "selections").isEqualTo(1);
			requireThat(resumed.selections().getFirst().reason(), "reason").
				isEqualTo(EvaluatorSelection.TRIALS_IGNORE_WORDING);
			requireThat(tuningSessions(script), "tuningSessions").isEqualTo(3);
			requireThat(certificationSets(script), "certificationSets").isEqualTo(1);
		}
	}

	/**
	 * A campaign that stopped after its entry got two replacement sets of trials of assertion certification resumes by
	 * reading both again, and neither counts twice: the sessions of the stopped run and of the resumed run add up to
	 * those of a run that did not stop.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeReplaysReplacementSets() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript.AlteredEvaluator twoSetsFail = evaluation ->
			{
				String expected = SelectionFixture.expectedOf(evaluation.trial());
				if (evaluation.condition() == 2 && evaluation.trial() >= 100 && evaluation.trial() < 300)
					return expected;
				return SelectionFixture.opposite(expected);
			};
			SelectionScript whole = agreeing().altering(twoSetsFail);
			new Rig(Files.createDirectory(root.resolve("whole")), whole, CAMPAIGN).run(whole);
			SelectionScript script = agreeing().altering(twoSetsFail);
			Rig rig = new Rig(Files.createDirectory(root.resolve("stopped")), script, CAMPAIGN);
			AtomicBoolean stopped = new AtomicBoolean(true);
			SelectionSessions flaky = request ->
			{
				// Stop once both replacement sets are recorded, at the first session that reads a trial of the third set
				if (stopped.get() && request.role() == SessionRole.EVALUATOR &&
					THIRD_SET_TRIAL.matcher(request.turns().getFirst()).find())
				{
					return new SessionResult.Failed("The provider is unavailable.", List.of());
				}
				return script.run(request);
			};
			requireThat(rig.run(flaky).unfinished().size(), "unfinished").isEqualTo(1);
			stopped.set(false);

			SelectionRun.Result resumed = rig.run(flaky);

			requireThat(resumed.selections().size(), "selections").isEqualTo(1);
			requireThat(resumed.selections().getFirst().reason(), "reason").isNull();
			requireThat(certificationSets(script), "certificationSets").isEqualTo(3);
			requireThat(script.everything.size(), "sessions").isEqualTo(whole.everything.size());
		}
	}

	/**
	 * A campaign that stopped after its entry got two replacement sets of trials of assertion certification resumes by
	 * deciding the first validation attempt's failed check as it did when the entry could still get a replacement set.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeRepeatsFailedAttempt() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));

			// Stop once both replacement sets are recorded, at the first session that reads a trial of the second one
			Resumption resumption = resume(root, this::firstAttemptFailsRecheck, request ->
				request.role() == SessionRole.EVALUATOR && FOURTH_SET_TRIAL.matcher(request.turns().getFirst()).find());

			requireThat(resumption.uninterrupted().selections().getFirst().reason(), "reason").isNull();
			resumption.requireSame();
		}
	}

	/**
	 * A campaign that stopped after a mismatched trial of assertion certification joined the assertion tuning trials
	 * resumes without adding that trial again.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeJoinsMismatchOnce() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));

			// The cheapest tier reads trial 106 wrongly under the original text, and the stop is at the rewrite that follows
			Resumption resumption = resume(root, () -> new SelectionScript(fixture, evaluation ->
			{
				String expected = SelectionFixture.expectedOf(evaluation.trial());
				if (evaluation.model().equals("model-low") && evaluation.trial() == 106 && evaluation.version() == 0)
					return SelectionFixture.opposite(expected);
				return expected;
			}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting)),
				request -> request.role() == SessionRole.ASSERTION_REWRITER);

			requireThat(resumption.uninterrupted().selections().getFirst().reason(), "reason").isNull();
			resumption.requireSame();
		}
	}

	/**
	 * A campaign that stopped during a tier's second validation attempt resumes with that one attempt left, so the tier
	 * that failed both attempts gets no third one and the next tier is tried.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeKeepsAttemptCount() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));

			// The cheapest tier reads a trial of each of its two sets of assertion certification wrongly
			Resumption resumption = resume(root, () -> new SelectionScript(fixture, evaluation ->
			{
				String expected = SelectionFixture.expectedOf(evaluation.trial());
				if (evaluation.model().equals("model-low") && (evaluation.trial() == 106 && evaluation.version() == 0 ||
					evaluation.trial() == 206 && evaluation.version() == 1))
				{
					return SelectionFixture.opposite(expected);
				}
				return expected;
			}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting)), request ->
				request.role() == SessionRole.EVALUATOR && SECOND_SET_TRIAL.matcher(request.turns().getFirst()).find());

			requireThat(resumption.uninterrupted().selections().getFirst().resolution().agent(), "agent").
				isEqualTo("assertion-evaluator-medium");
			resumption.requireSame();
		}
	}

	/**
	 * A campaign that stopped after the text of an entry was repaired resumes with that repair counted, so the entry
	 * gets no more repairs than in a run that did not stop, and the selection stops at the same refused answer.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeKeepsRepairCount() throws IOException, InterruptedException
	{
		// Requirement: R-I214
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));

			// One refused answer on an assertion tuning trial, then one on a trial of assertion certification that two
			// repairs of the text do not end. The stop is at the first set of assertion certification
			Resumption resumption = resume(root, () ->
			{
				SelectionScript script = new SelectionScript(fixture, evaluation ->
				{
					if (evaluation.trial() == 0 && evaluation.version() == 0 ||
						evaluation.trial() == 105 && evaluation.version() < 3)
					{
						return SelectionScript.REFUSED;
					}
					return SelectionFixture.expectedOf(evaluation.trial());
				}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
				return script.analyzing((_, _) -> script.analysis("tuned_text"));
			}, request -> request.role() == SessionRole.EVALUATOR_TRIALS_AUTHOR &&
				request.turns().getFirst().contains("Write exactly 59"));

			String limit = "already repaired 2 times";
			requireThat(resumption.uninterrupted().unfinished().getFirst().cause(), "cause").contains(limit);
			requireThat(resumption.resumed().unfinished().size(), "unfinished").isEqualTo(1);
			requireThat(resumption.resumed().unfinished().getFirst().cause(), "resumedCause").contains(limit);
			resumption.requireSame();
		}
	}

	/**
	 * A campaign that stopped before any session of an assertion completed resumes from what the project's tuning store
	 * holds by then, so it uses the tuning that another campaign of the project did in the meantime.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeBeforeAnySessionReusesTuning() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = agreeing();
			Rig stopped = new Rig(Files.createDirectory(root.resolve("stopped")), script, CAMPAIGN);
			stopped.run(_ -> new SessionResult.Failed("The provider is unavailable.", List.of()));
			SelectionScript other = agreeing();
			sharing(Files.createDirectory(root.resolve("other")), other, "other-campaign", stopped).run(other);

			SelectionRun.Result resumed = stopped.run(script);

			requireThat(resumed.unfinished(), "unfinished").isEmpty();
			requireThat(tuningSessions(script), "tuningSessions").isZero();
		}
	}

	/**
	 * A resumed selection keeps in the project's tuning store what another campaign added while it was stopped: the
	 * entry of another harness and the trials of assertion certification that joined the assertion tuning trials.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeKeepsWhatAnotherCampaignStored() throws IOException, InterruptedException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = tuning();
			Rig stopped = new Rig(Files.createDirectory(root.resolve("stopped")), script, CAMPAIGN);
			stopped.run(failing(script, SelectionRunTest::certifies));
			// Only the cheapest tier of the other harness misreads one trial of assertion certification, which is therefore
			// a real mismatch
			SelectionScript other = new SelectionScript(fixture, evaluation ->
			{
				String expected = SelectionFixture.expectedOf(evaluation.trial());
				if (evaluation.model().equals("codex-low") && evaluation.trial() == 150 && evaluation.version() == 0)
					return SelectionFixture.opposite(expected);
				return expected;
			}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			sharing(Files.createDirectory(root.resolve("other")), other, "other-campaign", stopped).
				requesting(Harness.CODEX).run(other);
			TunedAssertionCache added = stored(stopped);
			requireThat(certificationIds(added), "joinedByOtherCampaign").isNotEmpty();

			SelectionRun.Result resumed = stopped.run(script);

			requireThat(resumed.unfinished(), "unfinished").isEmpty();
			TunedAssertionCache kept = stored(stopped);
			requireThat(harnessesOf(kept), "harnesses").isEqualTo(Set.of("claude", "codex"));
			requireThat(certificationIds(kept), "certificationIds").isEqualTo(certificationIds(added));
			requireThat(kept.trials().size(), "trials").isEqualTo(added.trials().size());
		}
	}

	/**
	 * A resumed selection that requests fewer harnesses than the stopped one keeps in the project's tuning store the
	 * entry of the harness that it no longer requests.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void narrowedResumeKeepsOtherHarnessEntry() throws IOException, InterruptedException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = agreeing();
			Rig rig = new Rig(root, script, CAMPAIGN);
			rig.requesting(Harness.CLAUDE, Harness.CODEX).run(failing(script,
				request -> request.role() == SessionRole.EVALUATOR && request.profile().model().startsWith("codex-")));
			requireThat(harnessesOf(stored(rig)), "harnessesBefore").isEqualTo(Set.of("claude"));

			SelectionRun.Result resumed = rig.requesting(Harness.CODEX).run(script);

			requireThat(resumed.unfinished(), "unfinished").isEmpty();
			requireThat(harnessesOf(stored(rig)), "harnesses").isEqualTo(Set.of("claude", "codex"));
		}
	}

	/**
	 * A resumed selection whose tier's model changed takes the entry of the new model, which the stopped run never
	 * tried, from what the project holds now.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeLooksUpUntriedPair() throws IOException, InterruptedException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = tuning();
			Rig rig = new Rig(Files.createDirectory(root.resolve("stopped")), script, CAMPAIGN);
			rig.run(failing(script, SelectionRunTest::certifies));
			AssertionEvaluatorTiers changed = SelectionFixture.tiersOf("claude");
			SelectionScript other = tuning();
			sharing(Files.createDirectory(root.resolve("other")), other, "other-campaign", rig).resolving(changed).
				run(other);
			SelectionScript resuming = tuning();

			SelectionRun.Result resumed = rig.resolving(changed).run(resuming);

			requireThat(resumed.unfinished(), "unfinished").isEmpty();
			requireThat(resumed.selections().getFirst().cacheUses().getFirst().reused(), "reused").isTrue();
			requireThat(resuming.requests(SessionRole.ASSERTION_REWRITER), "rewriteSessions").isEmpty();
		}
	}

	/**
	 * The sessions that an earlier tuning identity recorded do not make a selection that completed no session of its own
	 * resume from what it found before: it uses the tuning that another campaign did in the meantime.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void resumeIgnoresAnotherIdentitysSessions() throws IOException, InterruptedException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = agreeing();
			Rig rig = new Rig(Files.createDirectory(root.resolve("stopped")), script, CAMPAIGN);
			rig.run(failing(script, SelectionRunTest::certifies));
			Rig changed = rig.testing(fixture.test("brief_answer", "The answer is brief."));
			changed.run(_ -> new SessionResult.Failed("The provider is unavailable.", List.of()));
			SelectionScript other = agreeing();
			sharing(Files.createDirectory(root.resolve("other")), other, "other-campaign", rig).
				testing(fixture.test("brief_answer", "The answer is brief.")).run(other);
			SelectionScript resuming = agreeing();

			SelectionRun.Result resumed = changed.run(resuming);

			requireThat(resumed.unfinished(), "unfinished").isEmpty();
			requireThat(tuningSessions(resuming), "tuningSessions").isZero();
		}
	}

	/**
	 * A selection whose record cannot be written keeps the records of its sessions, so that the run that follows repeats
	 * none of them.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void unwrittenSelectionRepeatsNoSession() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = agreeing();
			Rig rig = new Rig(root, script, CAMPAIGN);
			// A directory that holds a file cannot be replaced by a file
			Path selectionFile = FileCampaignStore.heldOutDirectory(rig.directory).resolve(SelectionFile.NAME);
			SelectionRun.Result first = rig.run(request ->
			{
				if (certifies(request))
					Files.createDirectories(selectionFile.resolve("blocker"));
				return script.run(request);
			});
			requireThat(first.unfinished().size(), "unfinished").isEqualTo(1);
			int sessions = script.everything.size();
			Files.delete(selectionFile.resolve("blocker"));
			Files.delete(selectionFile);

			SelectionRun.Result second = rig.run(script);

			requireThat(second.unfinished(), "secondUnfinished").isEmpty();
			requireThat(second.selections().size(), "selections").isEqualTo(1);
			requireThat(script.everything.size(), "sessions").isEqualTo(sessions);
		}
	}

	/**
	 * A command that stopped after it wrote a selection and before it retired the records of the selection's sessions
	 * leaves records that the run that follows retires, so that no later selection reads them.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void nextRunRetiresWrittenSelectionRecords() throws IOException, InterruptedException
	{
		// Requirement: R-L35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = agreeing();
			Rig rig = new Rig(root, script, CAMPAIGN);
			rig.run(script);
			Path records = FileCampaignStore.heldOutDirectory(rig.directory).resolve("selection").
				resolve(fixture.test.id()).resolve(SelectionFixture.ASSERTION_ID);
			// The state that a stop between the two steps leaves
			Files.move(records.resolve("finished-1"), records.resolve("sessions"));
			int sessions = script.everything.size();

			rig.run(script);

			requireThat(Files.exists(records.resolve("sessions")), "sessionsExist").isFalse();
			requireThat(script.everything.size(), "sessions").isEqualTo(sessions);
		}
	}

	/**
	 * Runs selection without a stop, and runs it again with a stop at the first session that a condition names followed
	 * by a run that resumes it, each in a campaign of its own.
	 *
	 * @param root    an existing, empty directory
	 * @param scripts returns a new script of the selection's sessions
	 * @param stopAt  names the session at which the stopped run ends
	 * @return what the two selections gave
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	private Resumption resume(Path root, Supplier<SelectionScript> scripts, Predicate<SessionRequest> stopAt)
		throws IOException, InterruptedException
	{
		SelectionScript whole = scripts.get();
		Rig wholeRig = new Rig(Files.createDirectory(root.resolve("whole")), whole, CAMPAIGN);
		SelectionRun.Result uninterrupted = wholeRig.run(whole);
		SelectionScript script = scripts.get();
		Rig rig = new Rig(Files.createDirectory(root.resolve("stopped")), script, CAMPAIGN);
		AtomicBoolean stopping = new AtomicBoolean(true);
		AtomicBoolean stopped = new AtomicBoolean();
		SelectionSessions flaky = request ->
		{
			if (stopping.get() && stopAt.test(request))
			{
				stopped.set(true);
				return new SessionResult.Failed("The provider is unavailable.", List.of());
			}
			return script.run(request);
		};
		rig.run(flaky);
		requireThat(stopped.get(), "stopped").isTrue();
		stopping.set(false);
		SelectionRun.Result resumed = rig.run(flaky);
		return new Resumption(uninterrupted, resumed, whole.everything.size(), script.everything.size(),
			wholeRig.tuningTrials(), rig.tuningTrials());
	}

	/**
	 * Returns a script in which the first validation attempt of the cheapest tier fails: trial 105 is faulty, the tier
	 * reads trial 106 wrongly under the original text, and the set without its faulty trial fails the wording
	 * sensitivity check. The second and third sets of assertion certification fail the check too, and the fourth passes
	 * it.
	 *
	 * @return the script
	 */
	private SelectionScript firstAttemptFailsRecheck()
	{
		return new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			boolean cheapest = evaluation.model().equals("model-low");
			if (evaluation.trial() == 105 && (cheapest || evaluation.model().endsWith("xhigh")))
				return SelectionFixture.opposite(expected);
			if (evaluation.trial() == 106 && cheapest && evaluation.version() == 0)
				return SelectionFixture.opposite(expected);
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).conditions(2).altering(evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			int trial = evaluation.trial();
			boolean unmoved = trial >= 100 && trial < 400 && trial != 105 || trial >= SelectionFixture.REPLACEMENT_BASE;
			if (evaluation.condition() == 2 && unmoved)
				return expected;
			return SelectionFixture.opposite(expected);
		});
	}

	/**
	 * Returns the number of sessions that wrote a set of trials of assertion certification.
	 *
	 * @param script the script
	 * @return the number
	 */
	private static int certificationSets(SelectionScript script)
	{
		return (int) script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).stream().
			filter(request -> request.turns().getFirst().contains("Write exactly 59")).count();
	}

	/**
	 * The four assertion evaluator agents of a harness.
	 *
	 * @return one row for each agent
	 */
	@DataProvider
	public Object[][] agents()
	{
		return new Object[][]
			{
				{"assertion-evaluator-low"},
				{"assertion-evaluator-medium"},
				{"assertion-evaluator-high"},
				{"assertion-evaluator-xhigh"}
			};
	}

	/**
	 * A harness that lacks any of the four assertion evaluator agents fails evaluator selection with a notice that names
	 * the missing agent, before any session starts, and records no selection, so no assertion is evaluated by the xhigh
	 * tier alone.
	 *
	 * @param missing the agent that the harness does not define
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "agents")
	public void harnessMissingAnAgentFails(String missing) throws IOException, InterruptedException
	{
		// Requirement: R-L32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			AssertionEvaluatorTiers lacking = agent ->
			{
				if (agent.equals(missing))
					return Optional.empty();
				return fixture.tiers.resolve(agent);
			};
			Rig rig = new Rig(root, script, CAMPAIGN, lacking);

			SelectionRun.Result result = rig.run(script);

			requireThat(result.selections(), "selections").isEmpty();
			requireThat(result.notices().size(), "notices").isEqualTo(1);
			requireThat(result.notices().getFirst(), "notice").contains(missing);
			requireThat(script.everything, "sessions").isEmpty();
			requireThat(rig.store.readTunedAssertionCaches(CAMPAIGN, fixture.test.id()).keySet(), "caches").
				isEmpty();
			requireThat(new SelectionFile(rig.directory, fixture.json, Yielding.fileReplacer()).read(),
				"stored").isEmpty();
		}
	}

	/**
	 * The selections of different assertions run side by side: the probe holds the first two sessions of the contract
	 * author that write evaluator trials until both have started, which sessions of one assertion at a time cannot do.
	 * Each assertion's selection and cache are stored.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void assertionsAreSelectedSideBySide() throws IOException, InterruptedException
	{
		// Requirement: R-L40
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			Rig rig = new Rig(root, script, assertionTests(), 2);
			ConcurrencyProbe probe = new ConcurrencyProbe(script, SessionRole.EVALUATOR_TRIALS_AUTHOR, 2,
				Duration.ofSeconds(5));

			SelectionRun.Result result = rig.run(probe);

			requireThat(result.notices(), "notices").isEmpty();
			requireThat(result.selections().size(), "selections").isEqualTo(3);
			requireThat(probe.highest(), "highest").isEqualTo(2);
			for (PromptTest test : assertionTests())
			{
				requireThat(rig.store.readTunedAssertionCaches(CAMPAIGN, test.id()).keySet(), test.id()).
					isEqualTo(Set.of(SelectionFixture.ASSERTION_ID));
			}
			requireThat(new SelectionFile(rig.directory, fixture.json, Yielding.fileReplacer()).read(),
				"stored").isEqualTo(result.selections());
		}
	}

	/**
	 * Assertions whose selections run side by side end with the selections, the notices and the stored file that they
	 * end with when the assertions run one after another, in the order of the plan, whichever assertion finishes first.
	 * The first and the third assertion cannot finish because CAT refuses the trials that the contract author wrote for
	 * them, which ends only their own selection, and the second one can.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void parallelRunEndsWithSerialSelections() throws IOException, InterruptedException
	{
		// Requirement: R-L41
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			List<String> serial = outcomeOf(cleanup.add(Files.createTempDirectory("selection-run")), 1);
			List<String> parallel = outcomeOf(cleanup.add(Files.createTempDirectory("selection-run")), 4);

			requireThat(parallel, "parallel").isEqualTo(serial);
			requireThat(serial.size(), "lines").isEqualTo(3);
			requireThat(serial.getFirst(), "selected").contains("selected");
		}
	}

	/**
	 * Runs selection for three assertions, of which the first and the third cannot finish because CAT refuses the
	 * trials that the contract author wrote for them.
	 *
	 * @param root   an existing directory that holds the campaign
	 * @param window the most sessions that run at once
	 * @return the selected assertions in order, then each notice in order, then the stored selections, as text
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	private List<String> outcomeOf(Path root, int window) throws IOException, InterruptedException
	{
		SelectionScript script = new SelectionScript(fixture, _ -> "pass",
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
		List<PromptTest> tests = assertionTests();
		Rig rig = new Rig(root, script, tests, window);
		SelectionSessions failing = request ->
		{
			if (request.role() == SessionRole.EVALUATOR_TRIALS_AUTHOR && laneOf(tests, request) != tests.get(1))
				return SelectionFixture.completed(REFUSED_TRIALS);
			return script.run(request);
		};

		SelectionRun.Result result = rig.run(failing);

		List<String> lines = new ArrayList<>();
		lines.add("selected " + result.selections().stream().map(selection -> selection.testId() + "/" +
			selection.assertionId() + "/" + selection.harness() + "/" + selection.resolution().model()).
			toList());
		lines.add("notices " + result.notices().stream().map(notice -> notice.replaceAll("'t[0-9]+'", "'t'")).
			toList());
		lines.add("stored " + new SelectionFile(rig.directory, fixture.json, Yielding.fileReplacer()).read().equals(
			result.selections()));
		return lines;
	}

	/**
	 * When CAT refuses the evaluator's verdict in the selection of one assertion, asks once more, is refused again and
	 * the analysis of the refusals finds the cause outside the assertion's tuned text, no further session of any other
	 * assertion starts: the session of the second assertion that runs at that moment finishes and is recorded, the
	 * second and third assertions are reported as stopped by the first one instead of as unable to finish, and the
	 * analysis is kept in the campaign's directory.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void refusedVerdictStopsTheOthers() throws IOException, InterruptedException
	{
		// Requirement: R-I206
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			List<PromptTest> tests = assertionTests();
			Rig rig = new Rig(root, script, tests, 2);
			Overlap overlap = new Overlap(script, tests, SessionRole.EVALUATOR,
				SelectionFixture.completed(failWithoutBehavior()));

			SelectionRun.Result result = rig.run(overlap, overlap.delivered());

			requireThat(result.unfinished().stream().map(SelectionRun.Unfinished::testId).toList(), "unfinished").
				isEqualTo(List.of(tests.getFirst().id()));
			requireThat(result.unfinished().getFirst().cause(), "cause").contains("does not decide the assertion");
			requireThat(result.stopped().stream().map(SelectionRun.Stopped::testId).toList(), "stopped").
				isEqualTo(List.of(tests.get(1).id(), tests.get(2).id()));
			for (SelectionRun.Stopped stopped : result.stopped())
				requireThat(stopped.endedBy(), "endedBy").isEqualTo(result.unfinished().getFirst());
			requireThat(result.selections(), "selections").isEmpty();
			requireThat(overlap.later(), "laterSessions").isEqualTo(0);
			requireThat(records(rig, tests.get(1), "author").size(), "secondRecorded").isEqualTo(1);
			// Requirement: R-I213
			requireThat(analysis(rig, tests.getFirst()), "analysis").isRegularFile();
		}
	}

	/**
	 * When CAT refuses the trials that the contract author wrote in the selection of one assertion, the selections of
	 * the other assertions are not stopped and finish.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void refusedAuthorOutputStopsOnlyItsOwn() throws IOException, InterruptedException
	{
		// Requirement: R-I206
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			List<PromptTest> tests = assertionTests();
			Rig rig = new Rig(root, script, tests, 2);
			Overlap overlap = new Overlap(script, tests, SessionRole.EVALUATOR_TRIALS_AUTHOR,
				SelectionFixture.completed(REFUSED_TRIALS));

			SelectionRun.Result result = rig.run(overlap, overlap.delivered());

			requireThat(result.unfinished().stream().map(SelectionRun.Unfinished::testId).toList(), "unfinished").
				isEqualTo(List.of(tests.getFirst().id()));
			requireThat(result.stopped(), "stopped").isEmpty();
			requireThat(result.selections().stream().map(RecordedSelection::testId).toList(), "selections").
				isEqualTo(List.of(tests.get(1).id(), tests.get(2).id()));
		}
	}

	/**
	 * A selection that stopped because the provider ended a session of another assertion resumes in the next run at its
	 * first session that is not recorded: the session that finished while the selections stopped does not run again, and
	 * every assertion finishes.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void stoppedSelectionResumes() throws IOException, InterruptedException
	{
		// Requirement: R-I206
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			List<PromptTest> tests = assertionTests();
			Rig rig = new Rig(root, script, tests, 2);
			Overlap overlap = new Overlap(script, tests, SessionRole.EVALUATOR,
				new SessionResult.Failed("The provider ended the session.", List.of()));
			SelectionRun.Result first = rig.run(overlap, overlap.delivered());
			requireThat(first.unfinished().getFirst().cause(), "cause").contains("The provider ended the session.");
			requireThat(first.stopped().size(), "stopped").isEqualTo(2);

			SelectionRun.Result second = rig.run(script);

			requireThat(second.notices(), "notices").isEmpty();
			requireThat(second.stopped(), "secondStopped").isEmpty();
			requireThat(second.selections().size(), "selections").isEqualTo(3);
			List<SessionRequest> secondAuthors = script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).stream().
				filter(request -> laneOf(tests, request) == tests.get(1)).toList();
			requireThat(secondAuthors.size(), "secondAuthorSessions").isEqualTo(1);
		}
	}

	/**
	 * The summary that a run gives when it ends awaiting the user names the selection that could not finish, the
	 * analysis of the refused verdicts, and the selections that stopped because of it, and the selection's notice names
	 * the analysis and the record of the last session whose verdict CAT refused.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void summaryNamesRefusedRecordAndStopped() throws IOException, InterruptedException
	{
		// Requirement: R-I206
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = new SelectionScript(fixture, _ -> "pass",
				rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
			List<PromptTest> tests = assertionTests();
			Rig rig = new Rig(root, script, tests, 2);
			Overlap overlap = new Overlap(script, tests, SessionRole.EVALUATOR,
				SelectionFixture.completed(failWithoutBehavior()));

			SelectionRun.Result result = rig.run(overlap, overlap.delivered());

			// Requirement: R-I212
			List<Path> refused = records(rig, tests.getFirst(), "claude").stream().sorted().toList();
			requireThat(refused.size(), "refusedRecords").isEqualTo(2);
			Path again = refused.stream().filter(file -> file.getFileName().toString().endsWith(".again.json")).
				findFirst().orElseThrow();
			// Requirement: R-I213
			Path analysis = analysis(rig, tests.getFirst());
			requireThat(result.summary(), "summary").isNotNull().
				contains("`" + tests.getFirst().id() + "` / `" + SelectionFixture.ASSERTION_ID + "`").
				contains(analysis.getFileName().toString()).
				contains("`" + tests.get(1).id() + "`").contains("`" + tests.get(2).id() + "`").contains("stopped");
			requireThat(result.unfinished().getFirst().notice(), "notice").contains(again.toString()).
				contains(analysis.toString());
			String second = "`" + tests.get(1).id() + "` / `" + SelectionFixture.ASSERTION_ID + "`";
			requireThat(result.notices().get(1), "stoppedNotice").contains(second).
				contains("`" + tests.getFirst().id() + "`").contains("stopped").
				doesNotContain(second + " could not finish");
		}
	}

	/**
	 * The analysis of a refused verdict on a trial of assertion certification is kept in the campaign's held-out
	 * directory, and no other file and no message of the run holds the trial's id or prompt, while the cause that
	 * stops the selection names the analysis file where it is.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void certificationAnalysisIsHeldOut() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// Requirement: R-I213
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = refusingCertification().
				analyzing((_, _) -> analysisQuotingCertification("evaluator_prompt"));
			Rig rig = new Rig(root, script, CAMPAIGN);

			SelectionRun.Result result = rig.run(script);

			Path analysis = heldOutAnalyses(rig).resolve("refusal-analysis-claude-1.json");
			requireThat(analysis, "analysis").isRegularFile();
			requireThat(result.unfinished().getFirst().cause(), "cause").contains(analysis.toString()).
				contains("evaluator_prompt");
			String messages = result.unfinished().getFirst().cause() + result.summary() + result.notices();
			requireThat(CERTIFICATION_CONTENT.matcher(messages).find(), "messagesHoldTheTrial").isFalse();
			requireOnlyHeldOut(rig, root);
		}
	}

	/**
	 * The repair that follows an analysis of a refused verdict on a trial of assertion certification is kept next to
	 * the analysis in the campaign's held-out directory.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void certificationRepairIsHeldOut() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		// Requirement: R-I214
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("selection-run"));
			SelectionScript script = refusingCertification().
				analyzing((_, _) -> analysisQuotingCertification("tuned_text"));
			Rig rig = new Rig(root, script, CAMPAIGN);

			SelectionRun.Result result = rig.run(script);

			requireThat(result.selections().size(), "selections").isEqualTo(1);
			requireThat(heldOutAnalyses(rig).resolve("refusal-analysis-claude-1-repair.json"), "repair").
				isRegularFile();
			requireOnlyHeldOut(rig, root);
		}
	}

	/**
	 * Each session that writes a trial of assertion certification, or that reads one after CAT refused a verdict on it,
	 * keeps its results in the held-out results folder only and is denied reading both results folders, while the other
	 * sessions of the contract author keep their results in the ordinary folder.
	 *
	 * @throws IOException          if a directory cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void certificationResultsAreHeldOut() throws IOException, InterruptedException
	{
		// Requirement: R-L27
		try (TestJvmScope jvm = new TestJvmScope();
		     TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "selection-run")).toRealPath();
			SelectionScript script = refusingCertification().
				analyzing((_, _) -> analysisQuotingCertification("tuned_text")).
				certifying(output ->
				{
					// The eleventh trial repeats the first one, so a replacement session writes a trial in its place
					ArrayNode trials = (ArrayNode) output.get("trials");
					ObjectNode repeat = (ObjectNode) trials.get(10);
					repeat.put("test_case", trials.get(0).get("test_case").asInt());
					repeat.set("trial_response", trials.get(0).get("trial_response").deepCopy());
					return output;
				});
			Rig rig = new Rig(root, script, CAMPAIGN);
			List<Launch> launches = new CopyOnWriteArrayList<>();

			SelectionRun.Result result = rig.run(served(jvm, root, script, launches));

			requireThat(result.selections().size(), "selections").isEqualTo(1);
			Path ordinary = root.resolve("results");
			Path heldOut = root.resolve("results-held_out");
			requireThat(holding(ordinary, CERTIFICATION_SESSION.asPredicate()), "inOrdinaryResults").isEmpty();
			requireThat(holding(heldOut, CERTIFICATION_SESSION.asPredicate()), "inHeldOutResults").isNotEmpty();
			Set<SessionRole> held = new LinkedHashSet<>();
			Set<SessionRole> others = new LinkedHashSet<>();
			for (Launch launch : launches)
			{
				boolean certification = CERTIFICATION_SESSION.matcher(launch.content()).find();
				List<Path> denied = new ArrayList<>();
				for (int i = 0; i < launch.options().size() - 1; ++i)
				{
					String option = launch.options().get(i);
					if (option.equals("--deny-read") || option.equals(RunnerArguments.CAT_DENY_READ_OPTION))
						denied.add(Path.of(launch.options().get(i + 1)));
				}
				Path results = ordinary;
				if (certification)
				{
					results = heldOut;
					held.add(launch.role());
					requireThat(denied, "denied").contains(ordinary);
				}
				else
				{
					others.add(launch.role());
					requireThat(denied.contains(ordinary), "deniesOrdinary").withContext(launch.content(), "session").isFalse();
				}
				requireThat(ScriptedHarness.optionValue(launch.options(), "--results"), "results").
					isEqualTo(results.toString());
				requireThat(launch.options().contains("--held-out"), "heldOutSlot").isEqualTo(certification);
				requireThat(denied, "denied").contains(heldOut);
			}
			requireThat(held, "heldOutRoles").containsAll(List.of(SessionRole.EVALUATOR_TRIALS_AUTHOR,
				SessionRole.EVALUATOR_REFUSAL_ANALYST, SessionRole.ASSERTION_REWRITER));
			requireThat(others, "otherRoles").contains(SessionRole.EVALUATOR_TRIALS_AUTHOR);
			requireThat(launches.stream().filter(launch -> launch.content().contains("Intent number 10000.")).count(),
				"replacements").isEqualTo(1L);
		}
	}

	/**
	 * Returns sessions of evaluator selection whose contract author and refusal analyst sessions run through the real
	 * adapter and runner bridge, which keep each session's prompt and reply in its results, while the script decides
	 * every reply.
	 *
	 * @param jvm      the scope of the sessions
	 * @param root     the directory that holds the results folders
	 * @param script   decides every reply
	 * @param launches receives each session that the runner launched
	 * @return the sessions
	 */
	private SelectionSessions served(TestJvmScope jvm, Path root, SelectionScript script, List<Launch> launches)
	{
		RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
			false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
		return request ->
		{
			SessionResult scripted = script.run(request);
			if (request.role() == SessionRole.EVALUATOR)
				return scripted;
			String prompt = request.turns().getFirst();
			String reply = ((SessionResult.Completed) scripted).responses().getLast().getLast();
			String event = fixture.json.writeValueAsString(fixture.json.createObjectNode().put("type", "note").
				put("prompt", prompt).put("reply", reply));
			TestSessions port = new TestSessions("claude", settings, (options, input, output) ->
			{
				launches.add(new Launch(request.role(), prompt + reply, List.copyOf(options)));
				ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "claude",
					List.of(ScriptedHarness.Turn.replies(reply, event)), input, output);
			});
			try
			{
				return port.start(request).completion().toCompletableFuture().get(PATIENCE_SECONDS, TimeUnit.SECONDS);
			}
			catch (ExecutionException | TimeoutException e)
			{
				throw new IOException(e);
			}
		};
	}

	/**
	 * Returns sessions whose evaluators agree with every trial, except that CAT refuses each verdict that they give
	 * on one trial of assertion certification under the text that the user wrote.
	 *
	 * @return the sessions
	 */
	private SelectionScript refusingCertification()
	{
		return new SelectionScript(fixture, evaluation ->
		{
			if (evaluation.trial() == 150 && evaluation.version() == 0)
				return SelectionScript.REFUSED;
			return SelectionFixture.expectedOf(evaluation.trial());
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
	}

	/**
	 * Returns a script whose evaluators give the wrong verdict, under the text that the user wrote, on the trial number
	 * 50 of each set of assertion certification, whose numbers start at a multiple of 100. Each is a mismatch.
	 *
	 * @return the script
	 */
	private SelectionScript mistakingCertificationTrials()
	{
		return new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.trial() >= 100 && evaluation.trial() % 100 == 50 && evaluation.version() == 0)
				return SelectionFixture.opposite(expected);
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
	}

	/**
	 * Requires the campaign's record to hold the mismatches of each selection, and every file that holds the detail of
	 * a mismatch to be in the campaign's held-out directory.
	 *
	 * @param rig        the campaign
	 * @param root       the directory that holds the campaign, the project and the project's tuning store
	 * @param selections the selections that finished
	 * @param count      how many selections must have finished
	 * @throws IOException if a file cannot be read
	 */
	private void requireMismatchesHeldOut(Rig rig, Path root, List<RecordedSelection> selections, int count)
		throws IOException
	{
		requireThat(selections.size(), "selections").isEqualTo(count);
		for (RecordedSelection selection : selections)
		{
			requireThat(selection.validation().attempts().stream().flatMap(attempt -> attempt.mismatches().stream()).
				toList(), "mismatches").isNotEmpty();
		}
		requireThat(new SelectionFile(rig.directory, fixture.json, Yielding.fileReplacer()).read(), "stored").
			isEqualTo(selections);
		Path heldOut = FileCampaignStore.heldOutDirectory(rig.directory.getParent(), rig.campaign);
		List<Path> files = holding(root, text -> text.contains("\"cross_check\""));
		requireThat(files, "filesWithMismatches").isNotEmpty();
		requireThat(files.stream().filter(file -> !file.startsWith(heldOut)).toList(), "outsideHeldOut").isEmpty();
	}

	/**
	 * Returns the final message of a refusal analyst whose cause quotes the refused trial of assertion certification.
	 *
	 * @param location the place of the cause, as the analysis names it
	 * @return the message
	 */
	private String analysisQuotingCertification(String location)
	{
		return fixture.json.writeValueAsString(fixture.json.createObjectNode().
			put("cause_location", location).
			put("cause", "The trial c1-t150 holds 'Reply number 150 ', which names another identifier.").
			put("evidence", "The refused answer's item has the id 'explain_briefly'.").
			put("candidate_text", "Show the assertion's identifier alone."));
	}

	/**
	 * Returns the directory that holds the analyses of refused verdicts on trials of assertion certification.
	 *
	 * @param rig the campaign
	 * @return the directory
	 */
	private Path heldOutAnalyses(Rig rig)
	{
		return FileCampaignStore.heldOutDirectory(rig.directory.getParent(), rig.campaign).
			resolve("refusal-analyses").resolve(fixture.test.id()).resolve(SelectionFixture.ASSERTION_ID);
	}

	/**
	 * Requires every file that holds the id or the prompt of the refused trial of assertion certification to be in the
	 * campaign's held-out directory.
	 *
	 * @param rig  the campaign
	 * @param root the directory that holds the campaign, the project and the project's tuning store
	 * @throws IOException if a file cannot be read
	 */
	private static void requireOnlyHeldOut(Rig rig, Path root) throws IOException
	{
		Path heldOut = FileCampaignStore.heldOutDirectory(rig.directory.getParent(), rig.campaign);
		List<Path> files = holding(root, CERTIFICATION_CONTENT.asPredicate());
		requireThat(files, "filesWithTheTrial").isNotEmpty();
		requireThat(files.stream().filter(file -> !file.startsWith(heldOut)).toList(), "outsideHeldOut").isEmpty();
	}

	/**
	 * Returns the final message of an assertion evaluator that fails the assertion without naming a behavior, which
	 * CAT refuses.
	 *
	 * @return the message
	 */
	private String failWithoutBehavior()
	{
		ObjectNode item = fixture.json.createObjectNode().put("id", SelectionFixture.ASSERTION_ID).put("verdict", "fail").
			put("rationale", "The answer is too long.").putNull("behavior");
		ObjectNode message = fixture.json.createObjectNode();
		message.putArray("assertions").add(item);
		return fixture.json.writeValueAsString(message);
	}

	/**
	 * Returns the first analysis of the refused verdicts of one assertion's selection on the harness {@code claude}.
	 *
	 * @param rig  the campaign
	 * @param test the assertion's prompt test
	 * @return the analysis file
	 */
	private static Path analysis(Rig rig, PromptTest test)
	{
		return rig.directory.resolve("refusal-analyses").resolve(test.id()).resolve(SelectionFixture.ASSERTION_ID).
			resolve("refusal-analysis-claude-1.json");
	}

	/**
	 * Returns the recorded sessions of one assertion's selection that one journal holds.
	 *
	 * @param rig     the campaign
	 * @param test    the assertion's prompt test
	 * @param journal the journal: {@code author}, or the name of a harness
	 * @return the record files
	 * @throws IOException if the campaign's directory cannot be read
	 */
	private static List<Path> records(Rig rig, PromptTest test, String journal) throws IOException
	{
		try (Stream<Path> files = Files.walk(rig.directory))
		{
			return files.filter(Files::isRegularFile).filter(file ->
			{
				List<String> names = new ArrayList<>();
				for (Path name : rig.directory.relativize(file))
					names.add(name.toString());
				return names.contains(test.id()) && names.contains("sessions") &&
					names.get(names.size() - 2).equals(journal);
			}).toList();
		}
	}

	/**
	 * Returns the prompt test whose assertion a session of the contract author writes trials for, which its working
	 * directory names.
	 *
	 * @param tests   the prompt tests of the run
	 * @param request the session's request
	 * @return the prompt test
	 */
	private static PromptTest laneOf(List<PromptTest> tests, SessionRequest request)
	{
		for (Path name : request.source())
		{
			for (PromptTest test : tests)
			{
				if (name.toString().equals(test.id()))
					return test;
			}
		}
		throw new AssertionError("The session works on no assertion of the run: " + request.source());
	}

	/**
	 * Sessions of three assertions, with a window of two, in which the first assertion's selection ends while a session
	 * of the second one runs. The contract author's first session for the second assertion runs until the third
	 * assertion's selection begins, which needs the place that the first assertion's selection frees when it ends. The
	 * first assertion's contract author session waits until that session runs, so every other session that starts
	 * before the third assertion's selection begins is one of the first assertion, and each of those that has a given
	 * role ends with a given result.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	private static final class Overlap implements SelectionSessions
	{
		private final SelectionScript script;
		private final List<PromptTest> tests;
		private final SessionRole ending;
		private final SessionResult result;
		private final CountDownLatch secondRunning = new CountDownLatch(1);
		private final CountDownLatch thirdBegan = new CountDownLatch(1);
		private final AtomicInteger later = new AtomicInteger();

		/**
		 * Creates the sessions.
		 *
		 * @param script runs every other session
		 * @param tests  the three prompt tests, in the order of the plan
		 * @param ending the role of the first assertion's sessions that end with {@code result}
		 * @param result how those sessions end
		 */
		Overlap(SelectionScript script, List<PromptTest> tests, SessionRole ending, SessionResult result)
		{
			this.script = script;
			this.tests = tests;
			this.ending = ending;
			this.result = result;
		}

		@Override
		public SessionResult run(SessionRequest request) throws InterruptedException
		{
			if (thirdBegan.getCount() == 0)
			{
				later.incrementAndGet();
				return script.run(request);
			}
			boolean authoring = request.role() == SessionRole.EVALUATOR_TRIALS_AUTHOR;
			if (authoring && laneOf(tests, request) == tests.get(1))
			{
				secondRunning.countDown();
				await(thirdBegan, "The third assertion's selection did not begin");
				return script.run(request);
			}
			if (authoring)
				await(secondRunning, "The second assertion's first session did not start");
			if (request.role() == ending)
				return result;
			return script.run(request);
		}

		/**
		 * Returns the calibration that the project delivered, which holds none and notes when the third assertion's
		 * selection begins.
		 *
		 * @return the calibration
		 */
		DeliveredCalibration delivered()
		{
			return (testId, _) ->
			{
				if (testId.equals(tests.get(2).id()))
					thirdBegan.countDown();
				return Optional.empty();
			};
		}

		/**
		 * Returns the number of sessions that started after the third assertion's selection began, which is after the
		 * first assertion's selection ended.
		 *
		 * @return the number
		 */
		int later()
		{
			return later.get();
		}

		/**
		 * Waits until a step of another assertion happened.
		 *
		 * @param step    counts down when the step happens
		 * @param missing the failure when the step does not happen
		 * @throws InterruptedException if the thread is interrupted
		 */
		private static void await(CountDownLatch step, String missing) throws InterruptedException
		{
			if (!step.await(PATIENCE_SECONDS, TimeUnit.SECONDS))
				throw new AssertionError(missing);
		}
	}

	/**
	 * Returns three prompt tests that differ in their identifiers and in the text of their assertion.
	 *
	 * @return the prompt tests
	 */
	private List<PromptTest> assertionTests()
	{
		return List.of(fixture.test("brief_answer_first", "The first answer is short."),
			fixture.test("brief_answer_second", "The second answer is brief."),
			fixture.test("brief_answer_third", "The third answer is concise."));
	}

	/**
	 * Returns a script whose evaluator reads trial 0 wrongly under the user's text only, so that the cheapest tier tunes
	 * a text.
	 *
	 * @return the script
	 */
	private SelectionScript tuning()
	{
		return new SelectionScript(fixture, evaluation ->
		{
			String expected = SelectionFixture.expectedOf(evaluation.trial());
			if (evaluation.trial() == 0 && evaluation.version() == 0)
				return SelectionFixture.opposite(expected);
			return expected;
		}, rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
	}

	/**
	 * Returns a script whose evaluator agrees with every trial, so that the cheapest tier keeps the user's text.
	 *
	 * @return the script
	 */
	private SelectionScript agreeing()
	{
		return new SelectionScript(fixture, evaluation -> SelectionFixture.expectedOf(evaluation.trial()),
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
	}

	/**
	 * Indicates whether a session writes the trials of assertion certification.
	 *
	 * @param request the session's request
	 * @return {@code true} if the session writes them
	 */
	private static boolean certifies(SessionRequest request)
	{
		return request.role() == SessionRole.EVALUATOR_TRIALS_AUTHOR &&
			request.turns().getFirst().contains("Write exactly 59 evaluator trials");
	}

	/**
	 * Returns sessions that fail the sessions that a condition names and run the others.
	 *
	 * @param script the sessions that run
	 * @param fails  tells which sessions fail
	 * @return the sessions
	 */
	private static SelectionSessions failing(SelectionScript script, Predicate<SessionRequest> fails)
	{
		return request ->
		{
			if (fails.test(request))
				return new SessionResult.Failed("The provider is unavailable.", List.of());
			return script.run(request);
		};
	}

	/**
	 * Requires the campaign's held-out directory to hold the trials of assertion certification and a record of the
	 * verdicts of each evaluator session that ran, and no file of the campaign outside it to hold either.
	 *
	 * @param rig    the campaign
	 * @param script the sessions that ran
	 * @throws IOException if the campaign's directory cannot be read
	 */
	private static void requireHeldOut(Rig rig, SelectionScript script) throws IOException
	{
		Path heldOut = FileCampaignStore.heldOutDirectory(rig.directory.getParent(), rig.campaign);
		List<Path> trials = holding(rig.directory, CERTIFICATION_TRIAL.asPredicate());
		requireThat(trials, "filesWithCertificationTrials").isNotEmpty();
		requireThat(trials.stream().filter(file -> !file.startsWith(heldOut)).toList(), "trialsOutsideHeldOut").
			isEmpty();
		List<Path> verdicts = holding(rig.directory, text -> text.contains(RECORDED_VERDICTS));
		long evaluated = script.everything.stream().filter(request -> request.role() == SessionRole.EVALUATOR).count();
		requireThat((long) verdicts.size(), "filesWithVerdicts").isEqualTo(evaluated);
		requireThat(verdicts.stream().filter(file -> !file.startsWith(heldOut)).toList(), "verdictsOutsideHeldOut").
			isEmpty();
	}

	/**
	 * Returns the files below a folder whose content a condition accepts.
	 *
	 * @param folder  the folder
	 * @param content the condition
	 * @return the files
	 * @throws IOException if a file cannot be read
	 */
	private static List<Path> holding(Path folder, Predicate<String> content) throws IOException
	{
		List<Path> found = new ArrayList<>();
		try (Stream<Path> files = Files.walk(folder))
		{
			for (Path file : files.filter(Files::isRegularFile).sorted().toList())
			{
				if (content.test(Files.readString(file)))
					found.add(file);
			}
		}
		return found;
	}

	/**
	 * Returns sessions that, before each session runs, read the ids of the trials of assertion certification that the
	 * tuning store holds into a set.
	 *
	 * @param script  the sessions that run
	 * @param rig     the campaign
	 * @param watched receives the ids
	 * @return the sessions
	 */
	private SelectionSessions watching(SelectionScript script, Rig rig, Set<String> watched)
	{
		return request ->
		{
			try
			{
				watched.addAll(certificationIds(rig.tuningFolder()));
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
			return script.run(request);
		};
	}

	/**
	 * Returns the ids of the trials of assertion certification that the files of a folder name.
	 *
	 * @param folder the folder, which may not exist
	 * @return the ids, in order of first appearance
	 * @throws IOException if a file cannot be read
	 */
	private static List<String> certificationIds(Path folder) throws IOException
	{
		if (!Files.isDirectory(folder))
			return List.of();
		Set<String> ids = new LinkedHashSet<>();
		try (Stream<Path> files = Files.walk(folder))
		{
			for (Path file : files.filter(Files::isRegularFile).sorted().toList())
			{
				Matcher found = CERTIFICATION_ID.matcher(Files.readString(file));
				while (found.find())
					ids.add(found.group());
			}
		}
		return List.copyOf(ids);
	}

	/**
	 * Returns the ids of the assertion tuning trials of a cache that are trials of assertion certification.
	 *
	 * @param cache the cache
	 * @return the ids
	 */
	private static List<String> certificationIds(TunedAssertionCache cache)
	{
		return cache.trials().stream().map(EvaluatorTrial::id).filter(id -> CERTIFICATION_ID.matcher(id).matches()).
			toList();
	}

	/**
	 * Returns the harnesses that the entries of a cache are for.
	 *
	 * @param cache the cache
	 * @return the harnesses' names
	 */
	private static Set<String> harnessesOf(TunedAssertionCache cache)
	{
		return cache.entries().stream().map(CacheEntry::harness).collect(Collectors.toSet());
	}

	/**
	 * Returns the cache that the tuning store holds for the assertion.
	 *
	 * @param rig the campaign whose tuning store is read
	 * @return the cache
	 * @throws IOException if the store holds no folder for the assertion or its files cannot be read
	 */
	private TunedAssertionCache stored(Rig rig) throws IOException
	{
		Path folder = rig.tuningFolder();
		requireThat(Files.isDirectory(folder), "tuningStoreHoldsTheAssertion").isTrue();
		return TunedAssertionCacheFiles.readFolder(fixture.json, SelectionFixture.ASSERTION_ID, folder);
	}

	/**
	 * Returns the rig of another campaign of the same project, which shares the tuning store of an earlier campaign.
	 *
	 * @param root     an existing directory that holds the campaign
	 * @param script   the sessions of the harness's evaluator
	 * @param campaign the campaign's identifier
	 * @param earlier  the campaign whose tuning store is shared
	 * @return the rig
	 * @throws IOException if a directory cannot be created
	 */
	private Rig sharing(Path root, SelectionScript script, String campaign, Rig earlier) throws IOException
	{
		return new Rig(root, script, campaign, fixture.tiers, List.of(fixture.test), 1, earlier.tuningStore);
	}

	/**
	 * Writes the calibration folder that a delivery would write beside the scenario, with the text and the last use of
	 * one entry changed.
	 *
	 * @param project the project's root
	 * @param cache   the cache whose trials and identity are written
	 * @param entry   the entry that is changed
	 * @param text    the entry's text
	 * @param lastUse when the entry was last used
	 * @throws IOException if a file cannot be written
	 */
	private void deliver(Path project, TunedAssertionCache cache, CacheEntry entry, String text, Instant lastUse)
		throws IOException
	{
		CacheEntry changed = new CacheEntry(entry.harness(), entry.model(), entry.effort(), text, entry.alteredTexts(),
			entry.check(), entry.firstRoundDisagreements(), entry.agreed(), entry.trialIds(), lastUse, 1, "fake-story-1");
		TunedAssertionCache delivered = new TunedAssertionCache(cache.assertionId(), cache.identity(), cache.trials(),
			List.of(changed));
		Path folder = project.resolve("prompts").resolve(TunedAssertionCacheFiles.FOLDER).
			resolve(SelectionFixture.ASSERTION_ID);
		for (Map.Entry<String, byte[]> file : TunedAssertionCacheFiles.write(fixture.json, delivered).entrySet())
		{
			Path target = folder.resolve(file.getKey());
			Files.createDirectories(target.getParent());
			Files.write(target, file.getValue());
		}
	}

	/**
	 * Returns the number of sessions that wrote assertion tuning trials.
	 *
	 * @param script the script
	 * @return the number
	 */
	private static int tuningSessions(SelectionScript script)
	{
		return (int) script.requests(SessionRole.EVALUATOR_TRIALS_AUTHOR).stream().
			filter(request -> !request.turns().getFirst().contains("Write exactly")).count();
	}

	/**
	 * What a selection that did not stop and a selection that stopped and was resumed gave.
	 *
	 * @param uninterrupted         the result of the run that did not stop
	 * @param resumed               the result of the run that resumed the stopped one
	 * @param uninterruptedSessions the sessions of the run that did not stop
	 * @param sessions              the sessions of the stopped run and of the resumed run together
	 * @param uninterruptedTrials   the assertion tuning trials that the run that did not stop left
	 * @param trials                the assertion tuning trials that the resumed run left
	 */
	private record Resumption(SelectionRun.Result uninterrupted, SelectionRun.Result resumed, int uninterruptedSessions,
		int sessions, List<EvaluatorTrial> uninterruptedTrials, List<EvaluatorTrial> trials)
	{
		/**
		 * Requires the resumed selection to have selected, tuned and run what the uninterrupted one did.
		 */
		void requireSame()
		{
			requireThat(resumed.selections(), "selections").isEqualTo(uninterrupted.selections());
			requireThat(trials, "trials").isEqualTo(uninterruptedTrials);
			requireThat(sessions, "sessions").isEqualTo(uninterruptedSessions);
		}
	}

	/**
	 * A session that the runner launched.
	 *
	 * @param role    the session's role
	 * @param content the session's prompt followed by its reply
	 * @param options the runner's options
	 */
	private record Launch(SessionRole role, String content, List<String> options)
	{
	}

	/**
	 * The harnesses, store and directories of one campaign.
	 */
	private final class Rig
	{
		private final String campaign;
		private final Path directory;
		private final Path tuningStore;
		private final Path project;
		private final FileCampaignStore store;
		private final Contract contract;
		/**
		 * What runs each harness's evaluator sessions, whether or not a run requests it.
		 */
		private final Map<Harness, SelectionHarness> harnesses;
		private final List<Harness> requested;
		private final int window;

		/**
		 * Creates the rig.
		 *
		 * @param root   an existing directory that holds the campaign
		 * @param script   the sessions of the harness's evaluator
		 * @param campaign the campaign's identifier
		 * @throws IOException if a directory cannot be created
		 */
		Rig(Path root, SelectionScript script, String campaign) throws IOException
		{
			this(root, script, campaign, fixture.tiers);
		}

		/**
		 * Creates the rig for a contract of several prompt tests.
		 *
		 * @param root     an existing directory that holds the campaign
		 * @param script   the sessions of the harness's evaluator
		 * @param tests    the contract's prompt tests
		 * @param window   the most sessions that run at once
		 * @throws IOException if a directory cannot be created
		 */
		Rig(Path root, SelectionScript script, List<PromptTest> tests, int window) throws IOException
		{
			this(root, script, CAMPAIGN, fixture.tiers, tests, window);
		}

		/**
		 * Creates the rig.
		 *
		 * @param root     an existing directory that holds the campaign
		 * @param script   the sessions of the harness's evaluator
		 * @param campaign the campaign's identifier
		 * @param tiers    resolves the harness's assertion evaluator agents
		 * @throws IOException if a directory cannot be created
		 */
		Rig(Path root, SelectionScript script, String campaign, AssertionEvaluatorTiers tiers) throws IOException
		{
			this(root, script, campaign, tiers, List.of(fixture.test), 1);
		}

		/**
		 * Creates the rig.
		 *
		 * @param root     an existing directory that holds the campaign
		 * @param script   the sessions of the harness's evaluator
		 * @param campaign the campaign's identifier
		 * @param tiers    resolves the harness's assertion evaluator agents
		 * @param tests    the contract's prompt tests
		 * @param window   the most sessions that run at once
		 * @throws IOException if a directory cannot be created
		 */
		Rig(Path root, SelectionScript script, String campaign, AssertionEvaluatorTiers tiers, List<PromptTest> tests,
			int window) throws IOException
		{
			this(root, script, campaign, tiers, tests, window, root.resolve("tuning"));
		}

		/**
		 * Creates the rig.
		 *
		 * @param root        an existing directory that holds the campaign
		 * @param script      the sessions of the harness's evaluator
		 * @param campaign    the campaign's identifier
		 * @param tiers       resolves the harness's assertion evaluator agents
		 * @param tests       the contract's prompt tests
		 * @param window      the most sessions that run at once
		 * @param tuningStore the project's tuning store, which another rig may share
		 * @throws IOException if a directory cannot be created
		 */
		Rig(Path root, SelectionScript script, String campaign, AssertionEvaluatorTiers tiers, List<PromptTest> tests,
			int window, Path tuningStore) throws IOException
		{
			this.campaign = campaign;
			this.tuningStore = tuningStore;
			this.window = window;
			Path campaigns = Files.createDirectory(root.resolve("campaigns"));
			this.directory = Files.createDirectory(campaigns.resolve(campaign));
			this.project = Files.createDirectory(root.resolve("project"));
			this.store = new FileCampaignStore(campaigns, fixture.json, Yielding.fileReplacer());
			this.contract = contractOf(tests);
			this.harnesses = Map.of(Harness.CLAUDE, fixture.harness("claude", tiers, script, root), Harness.CODEX,
				fixture.harness("codex", SelectionFixture.tiersOf("codex"), script, root));
			this.requested = List.of(Harness.CLAUDE);
		}

		/**
		 * Creates the rig of the same campaign with another contract or other harnesses.
		 *
		 * @param earlier   the rig whose campaign and project are used
		 * @param contract  the contract
		 * @param harnesses what runs each harness's evaluator sessions
		 * @param requested the harnesses that a run requests, in order
		 */
		private Rig(Rig earlier, Contract contract, Map<Harness, SelectionHarness> harnesses, List<Harness> requested)
		{
			this.campaign = earlier.campaign;
			this.directory = earlier.directory;
			this.tuningStore = earlier.tuningStore;
			this.project = earlier.project;
			this.store = earlier.store;
			this.window = earlier.window;
			this.contract = contract;
			this.harnesses = harnesses;
			this.requested = requested;
		}

		/**
		 * Returns this rig with a contract of one prompt test.
		 *
		 * @param test the prompt test
		 * @return the rig
		 */
		Rig testing(PromptTest test)
		{
			return new Rig(this, contractOf(List.of(test)), harnesses, requested);
		}

		/**
		 * Returns this rig with other harnesses requested.
		 *
		 * @param names the harnesses, in the order that they are tried
		 * @return the rig
		 */
		Rig requesting(Harness... names)
		{
			return new Rig(this, contract, harnesses, List.of(names));
		}

		/**
		 * Returns this rig with other tiers of Claude Code.
		 *
		 * @param tiers resolves the assertion evaluator agents
		 * @return the rig
		 */
		Rig resolving(AssertionEvaluatorTiers tiers)
		{
			SelectionHarness claude = harnesses.get(Harness.CLAUDE);
			Map<Harness, SelectionHarness> changed = new LinkedHashMap<>(harnesses);
			changed.put(Harness.CLAUDE, new SelectionHarness(claude.name(), claude.protocol(), claude.evaluator(), tiers,
				claude.sessions(), claude.expander()));
			return new Rig(this, contract, changed, requested);
		}

		/**
		 * Returns the contract of some prompt tests.
		 *
		 * @param tests the prompt tests
		 * @return the contract
		 */
		private Contract contractOf(List<PromptTest> tests)
		{
			return new Contract(List.of(fixture.requirement), tests,
				ContractFixtures.profiles(List.of(fixture.requirement), tests), fixture.evaluator,
				List.of(), Contract.DEFAULT_MINIMUM_PASS_RATE, 7);
		}

		/**
		 * Returns the assertion tuning trials that the project's tuning store holds.
		 *
		 * @return the trials
		 * @throws IOException if the store cannot be read
		 */
		List<EvaluatorTrial> tuningTrials() throws IOException
		{
			return TunedAssertionCacheFiles.readFolder(fixture.json, SelectionFixture.ASSERTION_ID, tuningFolder()).trials();
		}

		/**
		 * Returns the folder that the project's tuning store holds for the assertion.
		 *
		 * @return the folder, which may not exist
		 */
		Path tuningFolder()
		{
			return tuningStore.resolve(fixture.test.id()).resolve(SelectionFixture.ASSERTION_ID);
		}

		/**
		 * Runs selection for the campaign's contract.
		 *
		 * @param sessions runs every session
		 * @return the result
		 * @throws IOException          if a directory cannot be used
		 * @throws InterruptedException if the test is interrupted
		 */
		SelectionRun.Result run(SelectionSessions sessions) throws IOException, InterruptedException
		{
			return run(sessions, DeliveredCalibration.none());
		}

		/**
		 * Runs selection for the campaign's contract.
		 *
		 * @param sessions  runs every session
		 * @param delivered the calibration that the project delivered
		 * @return the result
		 * @throws IOException          if a directory cannot be used
		 * @throws InterruptedException if the test is interrupted
		 */
		SelectionRun.Result run(SelectionSessions sessions, DeliveredCalibration delivered)
			throws IOException, InterruptedException
		{
			Map<Harness, SelectionHarness> running = new LinkedHashMap<>();
			for (Harness name : requested)
			{
				SelectionHarness harness = harnesses.get(name);
				running.put(name, new SelectionHarness(harness.name(), harness.protocol(), harness.evaluator(),
					harness.tiers(), sessions, harness.expander()));
			}
			return new SelectionRun(fixture.json, Yielding.fileReplacer(), fixture.clock, store, campaign, directory,
				tuningStore, delivered, window).
				run(contract, sessions, running, () -> project, (name, agent) ->
			{
				try
				{
					return harnesses.get(name).tiers().resolve(agent);
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
					throw new IOException(e);
				}
			});
		}
	}
}
