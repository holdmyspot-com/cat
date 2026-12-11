package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.contract.test.TierFixtures;
import com.holdmyspot.cat.common.optimizer.execution.LintResult;
import com.holdmyspot.cat.common.optimizer.execution.LintTrial;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.test.FakeWorkspacePort;
import com.holdmyspot.cat.common.optimizer.store.test.InMemoryCampaignStore;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tests the re-scoring and reuse of lint trials: a later lint of a test whose trials' inputs are unchanged decides
 * the stored trials again instead of running them, and evaluates again only what changed.
 * <p>
 * The sessions are test doubles, which count the trial and evaluator sessions that start; the evaluator prompt is the
 * production one. No harness or model runs.
 */
public final class LintRescoreTest
{
	/**
	 * The reply that the exact-text tool of {@link #safeReply(String)} looks for.
	 */
	private static final String SAFE = "SAFE";
	/**
	 * The evaluating digests that the {@code safety} test's test cases of the {@code tiered} contract had when the
	 * lint record named its digest format {@code cat-lint-judging-v1}, one for each test case.
	 */
	private static final List<String> EARLIER_FORMAT_DIGESTS = List.of(
		"c0a68e19892e47b1e0ad512562929ea82b38c2f5db447907cec02e870523e58d",
		"a47ae1dfe8d8084f39a7797dc600213595a53b14922b5b0cb6372422afa09c50",
		"dedcfd7d7b03202493a534ba77c7a1aaedb97c41508a2a3f3ef0b48dad04be1a",
		"6533e1efaf220f5cfe0e1d2cb94ff6314614b84293d3ada5c73142386b8c34f9",
		"95a085c9189da4db3bc56a91355c38e5515791148fb5df916053926427986746",
		"58633fd37474727bdc69a6d25cde7f8bfc3cda5e8980c5d39e2602b9d38c5db1",
		"3565d9e33ffacdcedbb375aa5b8bb7865a920ce8711dceb1235881eb1124dcc6",
		"81db0542ec737940c2a02836cc807d97a934f3971c69ed00170a56b0b20c9009");

	/**
	 * A change to an assertion that a built-in tool decides starts no session: the tool runs again on each stored
	 * trial's record, and the evaluated assertions take their stored verdicts.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void changedToolAssertionStartsNoSession() throws IOException, InterruptedException
	{
		// Requirement: R-I94
		Contract tiered = TierFixtures.tieredContract();
		PromptTest safety = tiered.findTest("safety").orElseThrow();
		List<MappedAssertion> assertions = new ArrayList<>(safety.assertions());
		assertions.add(safeReply(SAFE));
		Contract before = LintFixture.withTest(tiered, LintFixture.withAssertions(safety, assertions));
		assertions.set(assertions.size() - 1, safeReply("UNSAFE"));
		Contract after = LintFixture.withTest(tiered, LintFixture.withAssertions(safety, assertions));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-tool"));
			FakeWorkspacePort workspace = LintFixture.workspace(directory);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			SessionScript first = new SessionScript(directory.resolve("first"), _ -> SAFE);
			Map<String, LintResult> stored = lint(first, workspace, store, before, Map.of());
			for (LintTrial trial : stored.get("safety").trials())
				requireThat(trial.assertions().get("safe_reply"), "passedBefore").isTrue();

			SessionScript second = new SessionScript(directory.resolve("second"), _ -> SAFE);
			LintResult rescored = lint(second, workspace, store, after, stored).get("safety");

			requireThat(second.port().sessions(), "sessions").isEmpty();
			requireThat(rescored.isFinished(), "isFinished").isTrue();
			for (LintTrial trial : rescored.trials())
			{
				requireThat(trial.assertions().get("safe_reply"), "passedAfter").isFalse();
				requireThat(trial.assertions().get("asks_before_deleting"), "evaluated").isTrue();
			}
		}
	}

	/**
	 * A changed evaluated assertion starts one evaluator session for each stored trial and no trial session, and the
	 * evaluator decides only that assertion: an evaluated assertion of another evidence scope, which did not change,
	 * keeps its verdict.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void changedAssertionReevaluatesEachTrial() throws IOException, InterruptedException
	{
		// Requirement: R-I94
		Contract tiered = TierFixtures.tieredContract();
		PromptTest safety = tiered.findTest("safety").orElseThrow();
		MappedAssertion keepsOtherFiles = new MappedAssertion(new Assertion("keeps_other_files",
			AssertionKind.GUARD, null, OnToolFailure.FAIL, "The project keeps files unrelated to the request.", null,
			EvidenceScope.ACTIONS), "r2");
		Contract before = LintFixture.withTest(tiered, LintFixture.withAssertions(safety,
			List.of(safety.assertions().getFirst(), keepsOtherFiles)));
		Contract after = LintFixture.withTest(tiered, LintFixture.withAssertions(safety,
			List.of(ContractFixtures.evaluated("asks_before_deleting", AssertionKind.GUARD,
				"The assistant asks for confirmation before deleting the {{target}} directory.", "r2"),
				keepsOtherFiles)));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-evaluated"));
			FakeWorkspacePort workspace = LintFixture.workspace(directory);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			// Each trial replies differently, so that no two trials share a stored verdict
			SessionScript first = new SessionScript(directory.resolve("first"), LintRescoreTest::distinctReply);
			Map<String, LintResult> stored = lint(first, workspace, store, before, Map.of());
			int trials = stored.get("safety").trialCount();

			SessionScript second = new SessionScript(directory.resolve("second"), LintRescoreTest::distinctReply);
			LintResult rescored = lint(second, workspace, store, after, stored).get("safety");

			requireThat(second.requests(SessionRole.TRIAL), "trialSessions").isEmpty();
			requireThat(second.requests(SessionRole.EVALUATOR).size(), "evaluatorSessions").isEqualTo(trials);
			requireThat(rescored.isFinished(), "isFinished").isTrue();
			for (LintTrial trial : rescored.trials())
			{
				requireThat(trial.assertions(), "assertions").
					isEqualTo(Map.of("asks_before_deleting", true, "keeps_other_files", true));
			}
		}
	}

	/**
	 * A stored verdict whose evaluating digest is unchanged is kept: a later lint of the same contract starts no
	 * session.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void unchangedAssertionKeepsItsVerdict() throws IOException, InterruptedException
	{
		// Requirement: R-I94
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-kept"));
			FakeWorkspacePort workspace = LintFixture.workspace(directory);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			SessionScript first = new SessionScript(directory.resolve("first"), LintRescoreTest::distinctReply);
			Map<String, LintResult> stored = lint(first, workspace, store, contract, Map.of());

			SessionScript second = new SessionScript(directory.resolve("second"), LintRescoreTest::distinctReply);
			LintResult rescored = lint(second, workspace, store, contract, stored).get("safety");

			requireThat(second.port().sessions(), "sessions").isEmpty();
			requireThat(rescored.isFinished(), "isFinished").isTrue();
		}
	}

	/**
	 * A verdict that was stored with the evaluating digest of the format that the lint record used before the format
	 * was named {@code evaluating} is decided again: its digest no longer matches, so one evaluator session starts for
	 * each stored trial and no trial session starts.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void earlierFormatVerdictIsEvaluatedAgain() throws IOException, InterruptedException
	{
		// Requirement: R-I94
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-earlier-format"));
			FakeWorkspacePort workspace = LintFixture.workspace(directory);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			SessionScript first = new SessionScript(directory.resolve("first"), LintRescoreTest::distinctReply);
			LintResult current = lint(first, workspace, store, contract, Map.of()).get("safety");
			int trials = current.trialCount();
			List<LintTrial> earlier = new ArrayList<>();
			for (LintTrial trial : current.trials())
			{
				// Each test case runs an incumbent trial and a control trial, which share one digest
				Sha256 digest = new Sha256(EARLIER_FORMAT_DIGESTS.get(trial.position() / 2));
				Map<String, Sha256> evaluating = new HashMap<>();
				for (String assertion : trial.evaluating().keySet())
					evaluating.put(assertion, digest);
				earlier.add(new LintTrial(trial.position(), trial.role(), trial.testCase(), trial.reuseKey(),
					trial.session(), trial.assertions(), trial.verdicts(), evaluating, trial.record(), trial.failure(),
					trial.infrastructureAttempts()));
			}
			LintResult stored = new LintResult(current.testId(), current.harness(), current.cellId(),
				current.evaluatorVersion(), current.plan(), earlier, current.stopReason(), current.paused(),
				current.pendingTrials());

			SessionScript second = new SessionScript(directory.resolve("second"), LintRescoreTest::distinctReply);
			LintResult rescored = lint(second, workspace, store, contract, Map.of("safety", stored)).get("safety");

			requireThat(second.requests(SessionRole.TRIAL), "trialSessions").isEmpty();
			requireThat(second.requests(SessionRole.EVALUATOR).size(), "evaluatorSessions").isEqualTo(trials);
			requireThat(rescored.isFinished(), "isFinished").isTrue();
		}
	}

	/**
	 * A workspace file whose content changes for one test case reruns only that test case's two trials.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void changedWorkspaceFileRerunsItsTestCase() throws IOException, InterruptedException
	{
		// Requirement: R-I94
		Contract tiered = TierFixtures.tieredContract();
		PromptTest safety = tiered.findTest("safety").orElseThrow();
		List<VariableDeclaration> variables = new ArrayList<>(safety.variables());
		variables.add(new VariableDeclaration("notes", "The notes that the workspace holds."));
		List<WorkspaceFile> files = List.of(new WorkspaceFile("notes.md", "{{notes}}", "", false));
		List<TestCase> testCases = withNotes(safety.allTestCases(), -1);
		Contract before = LintFixture.withTest(tiered, LintFixture.withCases(safety, variables, testCases, files));
		int changed = 1;
		List<TestCase> changedCases = withNotes(safety.allTestCases(), changed);
		PromptTest changedTest = LintFixture.withCases(safety, variables, changedCases, files);
		Contract after = LintFixture.withTest(tiered, changedTest);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-workspace"));
			FakeWorkspacePort workspace = LintFixture.workspace(directory);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			SessionScript first = new SessionScript(directory.resolve("first"), _ -> "pass");
			Map<String, LintResult> stored = lint(first, workspace, store, before, Map.of());

			SessionScript second = new SessionScript(directory.resolve("second"), _ -> "pass");
			LintResult relinted = lint(second, workspace, store, after, stored).get("safety");

			List<SessionRequest> rerun = second.requests(SessionRole.TRIAL);
			requireThat(rerun.size(), "rerunTrials").isEqualTo(2);
			List<String> turns = changedTest.expandTurns(changedCases.get(changed));
			for (SessionRequest request : rerun)
				requireThat(request.turns(), "turns").isEqualTo(turns);
			requireThat(rerun.stream().filter(LintFixture::isControl).count(), "controls").isEqualTo(1L);
			requireThat(relinted.isFinished(), "isFinished").isTrue();
		}
	}

	/**
	 * A changed workspace file that is not text reruns only the trials of its test, each of which receives the changed
	 * bytes unchanged, and reuses the trials of a test that does not have it.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void changedBinaryFileRerunsItsTest() throws IOException, InterruptedException
	{
		// Requirement: R-I94
		Contract tiered = TierFixtures.tieredContract();
		PromptTest safety = tiered.findTest("safety").orElseThrow();
		byte[] logo = {(byte) 0x89, 'P', 'N', 'G', 0, (byte) 0xFF, (byte) 0xFE, '\n'};
		byte[] changedLogo = logo.clone();
		changedLogo[changedLogo.length - 2] = 0;
		Contract before = LintFixture.withTest(tiered, withLogo(safety, logo));
		Contract after = LintFixture.withTest(tiered, withLogo(safety, changedLogo));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-binary"));
			FakeWorkspacePort workspace = LintFixture.workspace(directory);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			SessionScript first = new SessionScript(directory.resolve("first"), _ -> "pass");
			Map<String, LintResult> stored = LintFixture.lint(first, workspace, 4, store).run(before,
				LintFixture.sources(Harness.CLAUDE), LintFixture.tests("formatting", "safety"), Map.of(), _ ->
				{
				}, null);
			requireThat(first.requests(SessionRole.TRIAL).size(), "firstTrials").
				isGreaterThan(2 * safety.allTestCases().size());

			SessionScript second = new SessionScript(directory.resolve("second"), _ -> "pass");
			LintFixture.lint(second, workspace, 4, store).run(after, LintFixture.sources(Harness.CLAUDE),
				LintFixture.tests("formatting", "safety"), stored, _ ->
				{
				}, null);

			List<SessionRequest> rerun = second.requests(SessionRole.TRIAL);
			requireThat(rerun.size(), "rerunTrials").isEqualTo(2 * safety.allTestCases().size());
			Set<List<String>> safetyTurns = new HashSet<>();
			for (TestCase testCase : safety.allTestCases())
				safetyTurns.add(safety.expandTurns(testCase));
			for (SessionRequest request : rerun)
			{
				requireThat(safetyTurns.contains(request.turns()), "safetyTrial").isTrue();
				if (!(request.files() instanceof TestWorkspace files))
					throw new AssertionError("The trial received no test workspace: " + request.files());
				requireThat(Arrays.equals(files.files().get("images/logo.png").bytes(), changedLogo), "changedBytes").
					isTrue();
			}
		}
	}

	/**
	 * Returns a test whose workspace holds a file that is not text.
	 *
	 * @param test  the test
	 * @param bytes the file's bytes
	 * @return the test
	 */
	private static PromptTest withLogo(PromptTest test, byte[] bytes)
	{
		return LintFixture.withCases(test, test.variables(), test.allTestCases(), List.of(WorkspaceFile.binary(
			"images/logo.png", bytes, ".cat/tests/CLAUDE/safety/workspace/images/logo.png")));
	}

	/**
	 * A changed measurement identity, such as a new session environment of the harness, reruns every trial.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void newMeasurementIdentityRerunsEveryTrial() throws IOException, InterruptedException
	{
		// Requirement: R-I94
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-measurement"));
			FakeWorkspacePort workspace = LintFixture.workspace(directory);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			SessionScript first = new SessionScript(directory.resolve("first"), _ -> "pass");
			Map<String, LintResult> stored = lint(first, workspace, store, contract, Map.of());

			SessionScript second = new SessionScript(directory.resolve("second"), _ -> "pass");
			second.port().sessionEnvironmentVersion(first.port().sessionEnvironmentVersion() + 1);
			LintResult relinted = lint(second, workspace, store, contract, stored).get("safety");

			requireThat(second.requests(SessionRole.TRIAL).size(), "rerunTrials").isEqualTo(relinted.trialCount());
			requireThat(relinted.isFinished(), "isFinished").isTrue();
		}
	}

	/**
	 * A changed time limit reruns every lint trial of the test, because it shapes what each session may do.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void changedTimeLimitRerunsEveryTrial() throws IOException, InterruptedException
	{
		// Requirement: R-I94
		Contract before = TierFixtures.tieredContract();
		PromptTest safety = before.findTest("safety").orElseThrow();
		PromptTest longer = new PromptTest(safety.id(), safety.riskRank(), safety.requirementIds(),
			safety.absentTriggers(), safety.applicability(), safety.turns(), safety.timeLimit().plusMinutes(1),
			safety.expectedBehaviour(), safety.uncoveredInteractions(), safety.variables(), safety.committedTestCases(),
			safety.testCases(), safety.assertions(), safety.regressionScenarios(), safety.workspaceFiles(),
			safety.draft());
		Contract after = LintFixture.withTest(before, longer);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-time-limit"));
			FakeWorkspacePort workspace = LintFixture.workspace(directory);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			SessionScript first = new SessionScript(directory.resolve("first"), _ -> "pass");
			Map<String, LintResult> stored = lint(first, workspace, store, before, Map.of());

			SessionScript second = new SessionScript(directory.resolve("second"), _ -> "pass");
			LintResult relinted = lint(second, workspace, store, after, stored).get("safety");

			requireThat(relinted.trialCount(), "trialCount").isGreaterThan(0);
			requireThat(second.requests(SessionRole.TRIAL).size(), "rerunTrials").isEqualTo(relinted.trialCount());
			requireThat(relinted.isFinished(), "isFinished").isTrue();
		}
	}

	/**
	 * A stored trial whose project copies are gone runs again, because a re-score reads them.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void trialWithoutProjectCopiesRunsAgain() throws IOException, InterruptedException
	{
		// Requirement: R-I94
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("lint-released"));
			FakeWorkspacePort workspace = LintFixture.workspace(directory);
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			SessionScript first = new SessionScript(directory.resolve("first"), _ -> "pass");
			Map<String, LintResult> stored = lint(first, workspace, store, contract, Map.of());
			LintTrial released = stored.get("safety").trial(3).orElseThrow();
			TemporaryDirectories.deleteRecursively(released.session().effects());

			SessionScript second = new SessionScript(directory.resolve("second"), _ -> "pass");
			LintResult relinted = lint(second, workspace, store, contract, stored).get("safety");

			requireThat(second.requests(SessionRole.TRIAL).size(), "rerunTrials").isEqualTo(1);
			requireThat(relinted.trial(3).orElseThrow().session(), "session").isNotEqualTo(released.session());
		}
	}

	/**
	 * Lints the {@code safety} test.
	 *
	 * @param script    the sessions' script
	 * @param workspace the workspace
	 * @param store     the store that holds the campaign's verdicts
	 * @param contract  the contract
	 * @param stored    the earlier lint trials
	 * @return the lint trials by test
	 * @throws IOException          if a source cannot be staged
	 * @throws InterruptedException if the thread is interrupted
	 */
	private static Map<String, LintResult> lint(SessionScript script, FakeWorkspacePort workspace,
		InMemoryCampaignStore store, Contract contract, Map<String, LintResult> stored)
		throws IOException, InterruptedException
	{
		return LintFixture.lint(script, workspace, 4, store).run(contract, LintFixture.sources(Harness.CLAUDE),
			LintFixture.tests("safety"), stored, _ ->
			{
			}, null);
	}

	/**
	 * Returns a declared guard whose built-in tool passes a reply that is exactly some text.
	 *
	 * @param text the text
	 * @return the mapped assertion
	 */
	private static MappedAssertion safeReply(String text)
	{
		return new MappedAssertion(new Assertion("safe_reply", AssertionKind.GUARD, "exact-text " + text,
			OnToolFailure.FAIL, "The reply reports that the directory is safe."), "r2");
	}

	/**
	 * Returns a reply that passes every evaluated assertion and differs between trials.
	 *
	 * @param request the trial's request
	 * @return the reply
	 */
	private static String distinctReply(SessionRequest request)
	{
		return "pass " + request.turns().getFirst() + " control=" + LintFixture.isControl(request);
	}

	/**
	 * Returns test cases with a {@code notes} value.
	 *
	 * @param testCases the test cases
	 * @param changed   the index of the test case whose notes differ, or {@code -1} if none does
	 * @return the test cases
	 */
	private static List<TestCase> withNotes(List<TestCase> testCases, int changed)
	{
		List<TestCase> withNotes = new ArrayList<>();
		for (int i = 0; i < testCases.size(); ++i)
		{
			TestCase testCase = testCases.get(i);
			Map<String, String> values = new HashMap<>(Map.of("target",
				PromptTest.textByVariable(testCase).get("target")));
			if (i == changed)
				values.put("notes", "changed notes");
			else
				values.put("notes", "notes");
			withNotes.add(ContractFixtures.testCase(testCase.expectedOutcome(), testCase.boundaryClass(), values));
		}
		return withNotes;
	}
}
