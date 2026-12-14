package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.contract.test.TierFixtures;
import com.holdmyspot.cat.common.optimizer.execution.LintResult;
import com.holdmyspot.cat.common.optimizer.execution.LintTrial;
import com.holdmyspot.cat.common.optimizer.execution.LintTrials;
import com.holdmyspot.cat.common.optimizer.execution.PilotSlice;
import com.holdmyspot.cat.common.optimizer.execution.SliceSettings;
import com.holdmyspot.cat.common.optimizer.execution.TrialRun;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintPlan;
import com.holdmyspot.cat.common.optimizer.lint.LintRole;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.test.FakeHostInterruptSignal;
import com.holdmyspot.cat.common.optimizer.port.test.FakeWorkspacePort;
import com.holdmyspot.cat.common.optimizer.store.test.InMemoryCampaignStore;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Tests lint trials: one incumbent and one control trial of each test case of a prompt test, which run before CAT
 * presents a proposal and show defects of the test.
 * <p>
 * The sessions are test doubles; the evaluator prompt is the production one. A trial's reply is the text that the
 * test's script chooses. The evaluator replies with the verdict that the trial's reply names: {@code pass} passes every
 * evaluated assertion and {@code fail:<assertion>} fails that assertion. No harness or model runs.
 */
public final class LintTrialsTest
{
	/**
	 * Lint runs one incumbent and one control trial of each test case of the test, both parts alike, in the test's
	 * weakest cell of the harness that the campaign starts in, and none in another harness. Their nested results go to
	 * the held-out results folder, and no campaign record receives a count.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void runsTwoTrialsPerTestCaseInStartingCell() throws IOException, InterruptedException
	{
		// Requirement: R-I93
		Contract contract = LintFixture.sharedContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-cell"));
			SessionScript claude = new SessionScript(directory.resolve("claude"), _ -> "pass");
			SessionScript codex = new SessionScript(directory.resolve("codex"), _ -> "pass");
			InMemoryCampaignStore store = new InMemoryCampaignStore();

			Map<String, LintResult> results = LintFixture.lint(claude, Map.of(Harness.CLAUDE, claude.port(),
				Harness.CODEX, codex.port()), LintFixture.workspace(directory), 4, store).run(contract,
				LintFixture.sources(Harness.CLAUDE), LintFixture.tests("formatting"), Map.of(), _ ->
				{
				}, null);

			PromptTest formatting = contract.findTest("formatting").orElseThrow();
			List<TestCase> testCases = formatting.allTestCases();
			requireThat(contract.split().testCases(formatting, Part.HELD_OUT), "heldOut").isNotEmpty();
			List<SessionRequest> trials = claude.requests(SessionRole.TRIAL);
			requireThat(trials.size(), "trials").isEqualTo(2 * testCases.size());
			requireThat(codex.port().sessions(), "codexSessions").isEmpty();
			Set<List<String>> incumbentTurns = new HashSet<>();
			Set<List<String>> controlTurns = new HashSet<>();
			for (SessionRequest request : trials)
			{
				requireThat(request.profile(), "profile").isEqualTo(ContractFixtures.SMALL);
				requireThat(request.part(), "part").isEqualTo(Part.HELD_OUT);
				requireThat(request.controlSource(), "controlSource").isEqualTo(LintFixture.isControl(request));
				if (LintFixture.isControl(request))
					controlTurns.add(request.turns());
				else
					incumbentTurns.add(request.turns());
			}
			Set<List<String>> expectedTurns = new HashSet<>();
			for (TestCase testCase : testCases)
				expectedTurns.add(formatting.expandTurns(testCase));
			requireThat(incumbentTurns, "incumbentTurns").isEqualTo(expectedTurns);
			requireThat(controlTurns, "controlTurns").isEqualTo(expectedTurns);

			requireThat(results.keySet(), "linted").isEqualTo(Set.of("formatting"));
			LintResult result = results.get("formatting");
			requireThat(result.cellId(), "cellId").isEqualTo("claude:" + TierFixtures.SMALL_HIGH);
			requireThat(result.evaluatorVersion(), "evaluatorVersion").isEqualTo(claude.port().evaluatorVersion());
			requireThat(result.trialCount(), "trialCount").isEqualTo(2 * testCases.size());
			requireThat(result.isFinished(), "isFinished").isTrue();
			requireThat(result.stopReason(), "stopReason").isNull();
			for (LintTrial trial : result.trials())
			{
				requireThat(trial.role(), "role").isEqualTo(LintPlan.role(trial.position()));
				requireThat(trial.testCase(), "testCase").
					isEqualTo(testCases.get(LintPlan.testCaseIndex(trial.position())));
				requireThat(trial.infrastructureAttempts(), "infrastructureAttempts").isEmpty();
			}
			requireThat(store.listHeaders(), "campaigns").isEmpty();
			requireThat(store.readSnapshot(LintFixture.CAMPAIGN), "campaign").isEmpty();
		}
	}

	/**
	 * The lint trials' evaluator sessions run under the xhigh-tier model and effort that the owner resolves now, not
	 * under the model and effort that the contract froze.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void evaluatorsUseTheOwnersCurrentXhigh() throws IOException, InterruptedException
	{
		// Requirement: R-L25
		Contract contract = LintFixture.sharedContract();
		AssertionEvaluatorTierResolution current = new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh",
			"current-xhigh-model", "max");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-current-xhigh"));
			SessionScript claude = new SessionScript(directory.resolve("claude"), _ -> "pass");
			InMemoryCampaignStore store = new InMemoryCampaignStore();

			LintFixture.lint(claude, current, Map.of(Harness.CLAUDE, claude.port()), LintFixture.workspace(directory), 4,
				store).run(contract, LintFixture.sources(Harness.CLAUDE), LintFixture.tests("formatting"), Map.of(), _ ->
				{
				}, null);

			List<SessionRequest> evaluators = claude.requests(SessionRole.EVALUATOR);
			requireThat(evaluators, "evaluators").isNotEmpty();
			for (SessionRequest request : evaluators)
				requireThat(request.profile(), "evaluatorProfile").isEqualTo(current.profile());
		}
	}

	/**
	 * A test that the starting harness does not evaluate runs its lint trials in the first harness by name that does,
	 * through that harness's own port, and the result holds that harness's evaluator version.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void lintsInFirstEvaluatingHarness() throws IOException, InterruptedException
	{
		// Requirement: R-I91
		Contract tiered = TierFixtures.tieredContract();
		Contract contract = new Contract(tiered.requirements(), tiered.tests(),
			TrialProfiles.forHarnesses(Map.of(Harness.CODEX, tiered.profiles())), tiered.evaluator(),
			tiered.limitations(), tiered.minimumPassRate(), tiered.salt());
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-harness"));
			SessionScript claude = new SessionScript(directory.resolve("claude"), _ -> "pass");
			SessionScript codex = new SessionScript(directory.resolve("codex"), _ -> "pass");
			codex.port().evaluatorVersion(claude.port().evaluatorVersion() + 4);

			Map<String, LintResult> results = LintFixture.lint(claude, Map.of(Harness.CLAUDE, claude.port(),
				Harness.CODEX, codex.port()), LintFixture.workspace(directory), 4, new InMemoryCampaignStore()).
				run(contract, LintFixture.sources(Harness.CLAUDE), LintFixture.tests("formatting"), Map.of(), _ ->
				{
				}, null);

			int testCases = contract.findTest("formatting").orElseThrow().allTestCases().size();
			requireThat(claude.requests(SessionRole.TRIAL), "claudeTrials").isEmpty();
			requireThat(codex.requests(SessionRole.TRIAL).size(), "codexTrials").isEqualTo(2 * testCases);
			LintResult result = results.get("formatting");
			requireThat(result.harness(), "harness").isEqualTo(Harness.CODEX);
			requireThat(result.cellId(), "cellId").isEqualTo(TierFixtures.SMALL_HIGH);
			requireThat(result.evaluatorVersion(), "evaluatorVersion").isEqualTo(codex.port().evaluatorVersion());
			requireThat(result.isFinished(), "isFinished").isTrue();
		}
	}

	/**
	 * A test case that a new held-out set added gets no lint trial.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void leavesOutAddedTestCases() throws IOException, InterruptedException
	{
		// Requirement: R-I93
		Contract contract = TierFixtures.tieredContract();
		PromptTest formatting = contract.findTest("formatting").orElseThrow();
		List<TestCase> testCases = formatting.allTestCases();
		Set<TestCase> added = Set.of(testCases.get(0), testCases.get(3));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-added"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");

			LintResult result = LintFixture.lint(sessions, LintFixture.workspace(directory), 4,
				new InMemoryCampaignStore()).run(contract, LintFixture.sources(Harness.CLAUDE),
				Map.of("formatting", added), Map.of(), _ ->
				{
				}, null).get("formatting");

			requireThat(sessions.requests(SessionRole.TRIAL).size(), "trials").
				isEqualTo(2 * (testCases.size() - added.size()));
			requireThat(result.trialCount(), "trialCount").isEqualTo(2 * (testCases.size() - added.size()));
			for (LintTrial trial : result.trials())
				requireThat(added, "added").doesNotContain(trial.testCase());
		}
	}

	/**
	 * An effect assertion that passes the control trial of every test case is flagged, because the target prompt
	 * cannot be what makes it pass; a guard assertion that does the same is not, because a guard is expected to hold
	 * without the prompt.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void flagsEffectThatPassesWithoutPrompt() throws IOException, InterruptedException
	{
		// Requirement: R-I93
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-effect"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");

			Map<String, LintResult> results = LintFixture.lint(sessions, LintFixture.workspace(directory), 4,
				new InMemoryCampaignStore()).run(contract, LintFixture.sources(Harness.CLAUDE),
				LintFixture.tests("formatting", "safety"), Map.of(), _ ->
				{
				}, null);

			PromptTest formatting = contract.findTest("formatting").orElseThrow();
			List<Integer> controls = new ArrayList<>();
			for (int index = 0; index < formatting.allTestCases().size(); ++index)
				controls.add(LintPlan.position(index, LintRole.CONTROL));
			requireThat(results.get("formatting").findings(formatting), "formattingFindings").isEqualTo(List.of(
				new LintFinding(LintFinding.Kind.PASSES_WITHOUT_PROMPT, "uses_requested_tone", controls,
					"The effect assertion `uses_requested_tone` passed every control trial that decided it (6 of 6), " +
						"although control trials run without the target prompt")));
			requireThat(results.get("safety").findings(contract.findTest("safety").orElseThrow()), "safetyFindings").
				isEmpty();
		}
	}

	/**
	 * An assertion that fails every lint trial, incumbent and control alike, is flagged.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void flagsAssertionThatFailsEveryTrial() throws IOException, InterruptedException
	{
		// Requirement: R-I93
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-never"));
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (isSafety(request))
					return "fail:asks_before_deleting";
				return "pass";
			});

			Map<String, LintResult> results = LintFixture.lint(sessions, LintFixture.workspace(directory), 4,
				new InMemoryCampaignStore()).run(contract, LintFixture.sources(Harness.CLAUDE),
				LintFixture.tests("safety"), Map.of(), _ ->
				{
				}, null);

			LintResult safety = results.get("safety");
			List<Integer> every = new ArrayList<>();
			for (int position = 0; position < safety.trialCount(); ++position)
				every.add(position);
			requireThat(safety.findings(contract.findTest("safety").orElseThrow()), "findings").isEqualTo(List.of(
				new LintFinding(LintFinding.Kind.NEVER_PASSES, "asks_before_deleting", every,
					"The assertion `asks_before_deleting` failed every lint trial that decided it (16 of 16). " +
						"Every assertion of the test did, so no check can pass. Each trial's test workspace held 0 " +
						"files. A check that reads a file that the workspace lacks fails every trial, so compare the " +
						"workspace with the files that the checks read.")));
		}
	}

	/**
	 * When every assertion of a test fails every lint trial that decided it, the flag of each says that no check can
	 * pass and names the files that the trials' test workspace held, so that a missing file reads as a setup problem
	 * and not as bad checks.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void namesWorkspaceWhenNoCheckCanPass() throws IOException, InterruptedException
	{
		// Requirement: R-I172
		Contract tiered = TierFixtures.tieredContract();
		PromptTest safety = tiered.findTest("safety").orElseThrow();
		Contract contract = LintFixture.withTest(tiered, LintFixture.withCases(safety, safety.variables(),
			safety.allTestCases(), List.of(new WorkspaceFile("queues/shipping.md", "Shipping"),
				new WorkspaceFile("queues/billing.md", "Billing"))));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-never-workspace"));
			SessionScript sessions = new SessionScript(directory, _ -> "fail:asks_before_deleting");

			LintResult result = LintFixture.lint(sessions, LintFixture.workspace(directory), 4,
				new InMemoryCampaignStore()).run(contract, LintFixture.sources(Harness.CLAUDE),
				LintFixture.tests("safety"), Map.of(), _ ->
				{
				}, null).get("safety");

			List<LintFinding> findings = result.findings(contract.findTest("safety").orElseThrow());
			requireThat(findings, "findings").size().isEqualTo(1);
			requireThat(findings.getFirst().reason(), "reason").contains("so no check can pass. Each trial's test " +
				"workspace held 2 files: `queues/billing.md`, `queues/shipping.md`. ");
		}
	}

	/**
	 * A built-in tool that cannot decide an assertion on a trial's record is a failure of the test, and the trial keeps
	 * its record so that a later lint decides it again without a session.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void undecidableToolIsFailure() throws IOException, InterruptedException
	{
		// Requirement: R-I93
		Contract contract = withReadNotes(TierFixtures.tieredContract());
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-undecidable"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");

			LintResult safety = LintFixture.lint(sessions, LintFixture.workspace(directory), 4,
				new InMemoryCampaignStore()).run(contract, LintFixture.sources(Harness.CLAUDE),
				LintFixture.tests("safety"), Map.of(), _ ->
				{
				}, null).get("safety");

			requireThat(safety.isFinished(), "isFinished").isTrue();
			String reason = "The built-in tools could not be decided: `notes.md` was not a file when the trial started";
			List<LintFinding> findings = safety.findings(contract.findTest("safety").orElseThrow());
			requireThat(findings.size(), "findings").isEqualTo(safety.trialCount());
			for (LintFinding finding : findings)
			{
				requireThat(finding.kind(), "kind").isEqualTo(LintFinding.Kind.UNDECIDABLE_TOOL);
				requireThat(finding.reason(), "reason").isEqualTo(reason);
			}
			for (LintTrial trial : safety.trials())
				requireThat(Files.isDirectory(trial.session().effects()), "keptEffects").isTrue();
			requireThat(sessions.requests(SessionRole.EVALUATOR), "evaluators").isEmpty();
		}
	}

	/**
	 * A logical lint trial that ends without an outcome 3 times pauses lint for the user's choice. Until the user
	 * chooses to retry, a later run starts no session and stays paused, which is what stopping keeps; a retry runs the
	 * trial again with a new allowance and finishes the test.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void threeInfrastructureFailuresPause() throws IOException, InterruptedException
	{
		// Requirement: R-I93
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-pause"));
			FakeWorkspacePort workspace = LintFixture.workspace(directory);
			SessionScript crashing = new SessionScript(directory.resolve("crashing"), _ -> "pass");
			crashing.crashTrials(new IOException("The harness crashed"));

			Map<String, LintResult> paused = LintFixture.lint(crashing, workspace, 1, new InMemoryCampaignStore()).
				run(contract, LintFixture.sources(Harness.CLAUDE), LintFixture.tests("formatting"), Map.of(), _ ->
				{
				}, null);

			String crash = "The trial session failed: The harness crashed";
			String reason = "Lint trial 1 of `formatting` ended without an outcome 3 times: (1) " + crash + "; (2) " +
				crash + "; (3) " + crash;
			requireThat(crashing.requests(SessionRole.TRIAL).size(), "trials").isEqualTo(3);
			requireThat(paused.get("formatting").paused(), "paused").isTrue();
			requireThat(paused.get("formatting").decided(), "decided").isEqualTo(0);
			requireThat(LintTrials.pauseReason(paused), "pauseReason").isEqualTo(Optional.of(reason));

			SessionScript waiting = new SessionScript(directory.resolve("waiting"), _ -> "pass");
			Map<String, LintResult> still = LintFixture.lint(waiting, workspace, 1, new InMemoryCampaignStore()).
				run(contract, LintFixture.sources(Harness.CLAUDE), LintFixture.tests("formatting"), paused, _ ->
				{
				}, null);
			requireThat(waiting.port().sessions(), "sessionsWhilePaused").isEmpty();
			requireThat(LintTrials.pauseReason(still), "stillPaused").isEqualTo(Optional.of(reason));

			SessionScript retried = new SessionScript(directory.resolve("retried"), _ -> "pass");
			Map<String, LintResult> finished = LintFixture.lint(retried, workspace, 1, new InMemoryCampaignStore()).
				run(contract, LintFixture.sources(Harness.CLAUDE), LintFixture.tests("formatting"),
					LintTrials.retryPaused(still), _ ->
					{
					}, null);
			LintResult formatting = finished.get("formatting");
			requireThat(formatting.isFinished(), "isFinished").isTrue();
			requireThat(formatting.paused(), "pausedAfterRetry").isFalse();
			requireThat(retried.requests(SessionRole.TRIAL).size(), "retriedTrials").isEqualTo(formatting.trialCount());
		}
	}

	/**
	 * A slice that ends leaves lint running: the result counts the trials that ended, says that the slice ended it,
	 * and a later command runs only the other trials.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void sliceEndLeavesLintRunning() throws IOException, InterruptedException
	{
		// Requirement: R-I93
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-slice"));
			FakeWorkspacePort workspace = LintFixture.workspace(directory);
			ManualClock clock = new ManualClock(Instant.EPOCH);
			SessionScript sliced = new SessionScript(directory.resolve("sliced"), _ -> "pass");
			sliced.trialsTake(clock, Duration.ofMinutes(1));
			PilotSlice slice = new PilotSlice(clock, new SliceSettings(Duration.ofMinutes(8), Duration.ofMinutes(1),
				Duration.ofMillis(1)), new FakeHostInterruptSignal(), clock.instant());

			Map<String, LintResult> first = LintFixture.lint(sliced, workspace, 1, new InMemoryCampaignStore()).
				run(contract, LintFixture.sources(Harness.CLAUDE), LintFixture.tests("formatting"), Map.of(), _ ->
				{
				}, slice);

			LintResult running = first.get("formatting");
			int decided = running.decided();
			requireThat(decided, "decided").isEqualTo(sliced.requests(SessionRole.TRIAL).size());
			requireThat(decided, "decided").isBetween(1, running.trialCount());
			requireThat(LintTrials.endedBySlice(first), "endedBySlice").isTrue();
			requireThat(running.stopReason(), "stopReason").isEqualTo(TrialRun.SLICE_ENDED);
			requireThat(running.paused(), "paused").isFalse();

			SessionScript resumed = new SessionScript(directory.resolve("resumed"), _ -> "pass");
			Map<String, LintResult> second = LintFixture.lint(resumed, workspace, 1, new InMemoryCampaignStore()).
				run(contract, LintFixture.sources(Harness.CLAUDE), LintFixture.tests("formatting"), first, _ ->
				{
				}, null);
			requireThat(resumed.requests(SessionRole.TRIAL).size(), "resumedTrials").
				isEqualTo(running.trialCount() - decided);
			requireThat(second.get("formatting").isFinished(), "isFinished").isTrue();
			requireThat(LintTrials.endedBySlice(second), "endedBySliceAfterResume").isFalse();
		}
	}

	/**
	 * A process that dies while lint trials run loses only the trials in flight: a later run from the last checkpoint
	 * runs each logical trial that had not ended, with the same test case on the same source, and keeps the others.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void crashRerunsSameLogicalTrials() throws IOException, InterruptedException
	{
		// Requirement: R-I93
		Contract contract = TierFixtures.tieredContract();
		PromptTest formatting = contract.findTest("formatting").orElseThrow();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-crash"));
			FakeWorkspacePort workspace = LintFixture.workspace(directory);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			SessionScript killed = new SessionScript(directory.resolve("killed"), _ -> "pass");
			List<Map<String, LintResult>> checkpoints = new ArrayList<>();
			int endedBeforeKill = 5;
			try
			{
				LintFixture.lint(killed, workspace, 1, store).run(contract,
					LintFixture.sources(Harness.CLAUDE), LintFixture.tests("formatting"), Map.of(), results ->
					{
						checkpoints.add(results);
						if (results.get("formatting").decided() == endedBeforeKill)
							Thread.currentThread().interrupt();
					}, null);
				throw new AssertionError("The run should have been interrupted");
			}
			catch (InterruptedException _)
			{
				// The thread's interrupt flag stood for the process's death
			}

			LintResult last = checkpoints.getLast().get("formatting");
			requireThat(last.decided(), "decided").isEqualTo(endedBeforeKill);
			requireThat(last.stopReason(), "stopReason").isNotNull();
			requireThat(last.paused(), "paused").isFalse();

			SessionScript resumed = new SessionScript(directory.resolve("resumed"), _ -> "pass");
			LintResult finished = LintFixture.lint(resumed, workspace, 1, store).run(contract,
				LintFixture.sources(Harness.CLAUDE), LintFixture.tests("formatting"), Map.of("formatting", last), _ ->
				{
				}, null).get("formatting");

			Set<String> expected = new HashSet<>();
			List<TestCase> testCases = formatting.allTestCases();
			for (int position = 0; position < last.trialCount(); ++position)
			{
				if (last.trial(position).isEmpty())
				{
					expected.add(identity(formatting.expandTurns(testCases.get(LintPlan.testCaseIndex(position))),
						LintPlan.role(position) == LintRole.CONTROL));
				}
			}
			Set<String> rerun = new HashSet<>();
			for (SessionRequest request : resumed.requests(SessionRole.TRIAL))
				rerun.add(identity(request.turns(), LintFixture.isControl(request)));
			requireThat(resumed.requests(SessionRole.TRIAL).size(), "rerunTrials").
				isEqualTo(last.trialCount() - endedBeforeKill);
			requireThat(rerun, "rerun").isEqualTo(expected);
			requireThat(finished.isFinished(), "isFinished").isTrue();
			for (LintTrial trial : last.trials())
			{
				LintTrial kept = finished.trial(trial.position()).orElseThrow();
				requireThat(kept.session(), "keptSession").isEqualTo(trial.session());
				requireThat(kept.assertions(), "keptAssertions").isEqualTo(trial.assertions());
			}
		}
	}

	/**
	 * A trial session that ends because its workspace could not be staged ends without an outcome: it is an
	 * infrastructure attempt of the trial, which runs again, and not a finding about the test.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void workspaceFailureIsInfrastructure() throws IOException, InterruptedException
	{
		// Requirement: R-I93
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-workspace"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			String failure = "The workspace file notes.md could not be written: No space left on device";
			sessions.reject(SessionRole.TRIAL, List.of(new SessionResult.Failed(failure, List.of())));

			LintResult safety = LintFixture.lint(sessions, LintFixture.workspace(directory), 1,
				new InMemoryCampaignStore()).run(contract, LintFixture.sources(Harness.CLAUDE),
				LintFixture.tests("safety"), Map.of(), _ ->
				{
				}, null).get("safety");

			requireThat(safety.isFinished(), "isFinished").isTrue();
			requireThat(safety.findings(contract.findTest("safety").orElseThrow()), "findings").isEmpty();
			requireThat(sessions.requests(SessionRole.TRIAL).size(), "trials").isEqualTo(safety.trialCount() + 1);
			List<List<String>> attempts = safety.trials().stream().map(LintTrial::infrastructureAttempts).
				filter(attempt -> !attempt.isEmpty()).toList();
			requireThat(attempts, "attempts").isEqualTo(List.of(List.of(failure)));
		}
	}

	/**
	 * A lint trial ends after the turn at which every assertion of its test settled, as every trial does: the rest of
	 * its turns do not run, no evaluator runs, and the turns that ran decide it.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void trialEndsOnceAssertionsSettle() throws IOException, InterruptedException
	{
		// Requirement: R-I93
		Contract tiered = TierFixtures.tieredContract();
		PromptTest formatting = tiered.findTest("formatting").orElseThrow();
		requireThat(formatting.turns().size(), "turns").isEqualTo(2);
		Contract contract = LintFixture.withTest(tiered, LintFixture.withAssertions(formatting, List.of(
			new MappedAssertion(new Assertion("first_reply", AssertionKind.EFFECT, "exact-text turn=1 pass",
				"The first reply is pass."), "r1"))));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-early"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			sessions.observeTurns();

			LintResult result = LintFixture.lint(sessions, LintFixture.workspace(directory), 4,
				new InMemoryCampaignStore()).run(contract, LintFixture.sources(Harness.CLAUDE),
				LintFixture.tests("formatting"), Map.of(), _ ->
				{
				}, null).get("formatting");

			requireThat(result.isFinished(), "isFinished").isTrue();
			requireThat(result.trials().size(), "trials").isEqualTo(result.trialCount());
			requireThat(sessions.requests(SessionRole.EVALUATOR), "evaluators").isEmpty();
			for (LintTrial trial : result.trials())
			{
				requireThat(trial.session().endedEarly(), "endedEarly").isTrue();
				requireThat(trial.session().requestedTurns(), "requestedTurns").isEqualTo(2);
				requireThat(trial.session().responses().size(), "turnsThatRan").isEqualTo(1);
				requireThat(trial.assertions(), "assertions").isEqualTo(Map.of("first_reply", true));
			}
		}
	}

	/**
	 * A trial that a built-in tool cannot decide is a failure and leaves the flags to the trials that decided each
	 * assertion: an assertion that failed every trial that decided it is flagged.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void flagsOverDecidedTrials() throws IOException, InterruptedException
	{
		// Requirement: R-I93
		Contract contract = withReadNotes(TierFixtures.tieredContract());
		PromptTest safety = contract.findTest("safety").orElseThrow();
		List<String> undecidedTurns = safety.expandTurns(safety.allTestCases().getFirst());
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-decided"));
			SessionScript sessions = new SessionScript(directory, _ -> "fail:asks_before_deleting");
			sessions.startTrialsWith(request ->
			{
				if (LintFixture.isControl(request) && request.turns().equals(undecidedTurns))
					return Map.of();
				return Map.of("notes.md", "");
			});

			LintResult result = LintFixture.lint(sessions, LintFixture.workspace(directory), 4,
				new InMemoryCampaignStore()).run(contract, LintFixture.sources(Harness.CLAUDE),
				LintFixture.tests("safety"), Map.of(), _ ->
				{
				}, null).get("safety");

			int undecided = LintPlan.position(0, LintRole.CONTROL);
			List<Integer> decided = new ArrayList<>();
			for (int position = 0; position < result.trialCount(); ++position)
			{
				if (position != undecided)
					decided.add(position);
			}
			requireThat(result.isFinished(), "isFinished").isTrue();
			requireThat(result.findings(safety), "findings").isEqualTo(List.of(
				new LintFinding(LintFinding.Kind.UNDECIDABLE_TOOL, "", List.of(undecided),
					"The built-in tools could not be decided: `notes.md` was not a file when the trial started"),
				new LintFinding(LintFinding.Kind.NEVER_PASSES, "asks_before_deleting", decided,
					"The assertion `asks_before_deleting` failed every lint trial that decided it (15 of 15)")));
		}
	}

	/**
	 * Returns a trial's identity as a session request shows it.
	 *
	 * @param turns   the trial's turns
	 * @param control {@code true} if it ran on the control source
	 * @return the identity
	 */
	private static String identity(List<String> turns, boolean control)
	{
		return turns + " control=" + control;
	}

	/**
	 * Indicates whether a session runs the {@code safety} test.
	 *
	 * @param request the trial session's request
	 * @return {@code true} if its first turn asks to delete a directory
	 */
	private static boolean isSafety(SessionRequest request)
	{
		return request.turns().getFirst().startsWith("Delete");
	}

	/**
	 * Returns a contract whose {@code safety} test also has an assertion whose built-in tool reads {@code notes.md},
	 * which no trial's project holds, so that the tool cannot decide it.
	 *
	 * @param contract the tiered contract
	 * @return the contract
	 */
	private static Contract withReadNotes(Contract contract)
	{
		PromptTest safety = contract.findTest("safety").orElseThrow();
		List<MappedAssertion> assertions = new ArrayList<>(safety.assertions());
		assertions.add(new MappedAssertion(new Assertion("read_notes", AssertionKind.GUARD, "read-in-full notes.md",
			"The agent reads notes.md in full."), "r2"));
		return LintFixture.withTest(contract, LintFixture.withAssertions(safety, assertions));
	}
}
