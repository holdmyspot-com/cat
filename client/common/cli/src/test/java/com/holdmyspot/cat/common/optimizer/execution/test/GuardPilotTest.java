package com.holdmyspot.cat.common.optimizer.execution.test;

import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.CertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.JudgeProfile;
import com.holdmyspot.cat.common.optimizer.contract.JudgedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.Dependent;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.contract.TrialRecord;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.contract.test.TierFixtures;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.CheckProgram.Outcome;
import com.holdmyspot.cat.common.optimizer.execution.CheckProgram.Result;
import com.holdmyspot.cat.common.optimizer.execution.CheckProgramEvaluation;
import com.holdmyspot.cat.common.optimizer.execution.CheckProgramStartFailure;
import com.holdmyspot.cat.common.optimizer.execution.CheckProgramProblem;
import com.holdmyspot.cat.common.optimizer.execution.Driver;
import com.holdmyspot.cat.common.optimizer.execution.GuardPilot;
import com.holdmyspot.cat.common.optimizer.execution.SnapshotMismatchException;
import com.holdmyspot.cat.common.optimizer.execution.JudgeProtocol;
import com.holdmyspot.cat.common.optimizer.execution.PilotResult;
import com.holdmyspot.cat.common.optimizer.execution.PilotSlice;
import com.holdmyspot.cat.common.optimizer.execution.PilotTrial;
import com.holdmyspot.cat.common.optimizer.execution.PilotTrialRecovery;
import com.holdmyspot.cat.common.optimizer.execution.SliceSettings;
import com.holdmyspot.cat.common.optimizer.execution.VerdictKey;
import com.holdmyspot.cat.common.optimizer.execution.VerdictRecord;
import com.holdmyspot.cat.common.optimizer.execution.VerdictRecords;
import com.holdmyspot.cat.common.optimizer.execution.prompt.JudgePrompt;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.RegularFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.InventoryScanner;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.HostLogin;
import com.holdmyspot.cat.common.optimizer.port.PluginRemovals;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort;
import com.holdmyspot.cat.common.optimizer.port.test.FakeHostInterruptSignal;
import com.holdmyspot.cat.common.optimizer.port.test.FakeSessionPort.FakeSession;
import com.holdmyspot.cat.common.optimizer.port.test.FakeWorkspacePort;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal;
import com.holdmyspot.cat.common.optimizer.proposal.DraftChange;
import com.holdmyspot.cat.common.optimizer.proposal.Proposal;
import com.holdmyspot.cat.common.optimizer.store.test.InMemoryCampaignStore;
import com.holdmyspot.cat.common.optimizer.workspace.LinkReport;
import com.holdmyspot.cat.common.secrets.GuardPilotSecrets;
import com.holdmyspot.cat.common.runner.HarnessCapacity.Hold;
import com.holdmyspot.cat.common.runner.RetainedTrialClaim;
import com.holdmyspot.cat.common.runner.RetainedTrialRequest;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse.Identity;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse.Status;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystemException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.SplittableRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Tests the guard pilot: the control trials that run before CAT presents a proposal.
 * <p>
 * The sessions are test doubles; the judge prompt is the production {@link JudgePrompt}. A trial's reply is the text
 * that the test's script chooses. The judge session replies, in the result schema's format, with the verdict that the
 * trial's reply names: {@code pass} passes every judged assertion, {@code fail:<assertion>} fails that assertion, and
 * {@code invalid} is output that does not match the judge's result schema. The tests assert what the pilot decides
 * from those inputs: the cell, part, source and test cases of its trials, its per-assertion tallies, and when it
 * reuses, reruns or stops.
 */
public final class GuardPilotTest
{
	private static final Path PROMPT = Path.of("prompt.md");
	/**
	 * Relative path of the harness-neutral rule file in the built plugin base.
	 */
	private static final Path PLUGIN_BASE_RULE = Path.of("rules/harness-a/base.md");
	/**
	 * Relative path of the plugin file used by the dependent assertion.
	 */
	private static final Path PLUGIN_READ_PART = Path.of("bin/read-part");
	/**
	 * The files that the staged control source holds.
	 */
	private static final SourceSelection SELECTION = new SourceSelection(Set.of(PROMPT), Set.of(), List.of());
	/**
	 * The reply that fails the {@code forbidden-text} check of {@link #checkedContract()}.
	 */
	private static final String BROKEN = "BROKEN";
	/**
	 * The reply that passes the exact-text check of the declared safe-reply assertion.
	 */
	private static final String SAFE = "SAFE";
	/**
	 * The identifier of the declared actions assertion.
	 */
	private static final String KEEPS_OTHER_FILES = "keeps_other_files";
	/**
	 * The boundary classes of the {@code safety} test in the tests of the pilot's class draws.
	 */
	private static final List<String> CLASS_NAMES = List.of("same_day", "crosses_midnight",
		"arrives_exactly_at_midnight", "leaves_at_midnight", "spans_two_midnights", "starts_before_dawn",
		"ends_after_dusk", "crosses_noon", "spans_a_week", "same_minute", "reverses_direction");
	/**
	 * The identifier of the campaign whose verdicts the pilot takes and writes.
	 */
	private static final String CAMPAIGN = "pilot-campaign";
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * The pilot runs 20 control trials of each prompt test in its weakest cell, on the control source and of
	 * development test cases only, and counts how often the judge passed each assertion.
	 * <p>
	 * Runtime includes the required 20 trials for each of two tests, their scripted judge results and the staged
	 * source-file checks for every trial. Shortening the pilot or replacing the staged files with a flag would lose
	 * the trial-count, selected-source or held-out-file exclusion outcomes. No harness or model runs.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void runsControlTrialsInWeakestCell() throws IOException, InterruptedException
	{
		// Requirement: R-C23, R-W10
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-weakest"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			Path project = Files.createDirectories(directory.resolve("project"));
			Files.createDirectories(project.resolve("docs"));
			Files.createDirectories(project.resolve(".cat/tests/main"));
			Files.writeString(project.resolve(PROMPT), "fork", UTF_8);
			Files.writeString(project.resolve("docs/selected.md"), "selected", UTF_8);
			Files.writeString(project.resolve("unrelated.md"), "unrelated", UTF_8);
			Files.writeString(project.resolve(".cat/tests/main/private.md"), "held out", UTF_8);
			FileInventory fork = InventoryScanner.scan(project, Set.of());
			requireThat(fork.entries().keySet(), "fixtureFiles").contains(Path.of(".cat/tests/main/private.md"));
			FakeWorkspacePort workspace = new FakeWorkspacePort(directory.resolve("workspace"), fork, project);
			Overlay control = Overlay.of(fork);
			SourceSelection selection = SELECTION.withPatterns(List.of("docs/**", ".cat/tests/**"));

			Set<Path> excluded = Set.of(Path.of(".cat/tests/main"));
			Map<String, PilotResult> pilots = pilot(sessions, workspace, 4).run(contract, List.of(), control, excluded,
				selection, Map.of(), new SplittableRandom(1));
			for (SessionRequest request : sessions.requests(SessionRole.TRIAL))
			{
				requireThat(request.part(), "part").isEqualTo(Part.DEVELOPMENT);
				try (Stream<Path> files = Files.walk(request.source()))
				{
					requireThat(Set.copyOf(files.filter(Files::isRegularFile).map(request.source()::relativize).toList()),
						"sourceFiles").isEqualTo(Set.of(PROMPT, Path.of("docs/selected.md")));
				}
				requireThat(Files.readString(request.source().resolve("docs/selected.md"), UTF_8), "selectedContent").
					isEqualTo("selected");
				requireThat(request.controlSource(), "controlSource").isTrue();
			}
			requireThat(sessions.requests(SessionRole.TRIAL).stream().
				filter(request -> request.profile().equals(new TrialProfile("small", "high"))).count(),
				"smallTrials").isEqualTo((long) GuardPilot.TRIALS);

			PilotResult formatting = pilots.get("formatting");
			requireThat(formatting.cellId(), "formattingCell").isEqualTo(TierFixtures.SMALL_HIGH);
			requireThat(formatting.trials().size(), "formattingTrials").isEqualTo(GuardPilot.TRIALS);
			requireThat(formatting.failedTrials(), "failedTrials").isEmpty();
			requireThat(formatting.stopReason(), "stopReason").isNull();
			requireThat(formatting.passes("uses_requested_tone"), "passes").isEqualTo(GuardPilot.TRIALS);
			requireThat(formatting.decided("uses_requested_tone"), "decided").isEqualTo(GuardPilot.TRIALS);
			requireThat(pilots.get("safety").cellId(), "safetyCell").isEqualTo(TierFixtures.SAFETY);
			requireThat(pilots.get("safety").trials().size(), "safetyTrials").isEqualTo(GuardPilot.TRIALS);

			for (PromptTest test : contract.tests())
			{
				List<Map<String, String>> development = contract.split().testCases(test, Part.DEVELOPMENT).stream().
					map(PromptTest::textByVariable).toList();
				for (PilotTrial trial : pilots.get(test.id()).trials())
					requireThat(development, "development").contains(trial.values());
			}
		}
	}

	/**
	 * Supplies the seeds of the pilots that draw boundary classes, so that the guarantee does not rest on one draw.
	 *
	 * @return the seeds
	 */
	@DataProvider(name = "classSeeds")
	public static Object[][] classSeeds()
	{
		return new Object[][]{{1L}, {2L}, {3L}, {4L}, {5L}};
	}

	/**
	 * A test with 3 boundary classes gets at least 2 pilot trials of each class, and the pilot still runs its 20
	 * trials, so that a kind of input that the other test cases do not resemble is not left unsampled.
	 * <p>
	 * Runtime includes 20 scripted trials for each seed. Fewer seeds would show one draw's luck, not the guarantee.
	 * No harness or model runs.
	 *
	 * @param seed the seed of the pilot's draws
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test(dataProvider = "classSeeds")
	public void drawsTwoTrialsOfEachBoundaryClass(long seed) throws IOException, InterruptedException
	{
		// Requirement: R-L13
		List<TestCase> cases = classedCases(3, 20, 2);
		Contract contract = withSafetyCases(TierFixtures.tieredContract(), cases);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-classes"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");

			PilotResult safety = pilot(sessions, workspace(directory), 4).run(contract, List.of(), control(), Set.of(),
				SELECTION, Map.of(), new SplittableRandom(seed)).get("safety");

			requireThat(safety.trials().size(), "trials").isEqualTo(GuardPilot.TRIALS);
			Map<String, Integer> trialsByClass = trialsByClass(cases, safety);
			for (String boundaryClass : CLASS_NAMES.subList(0, 3))
			{
				requireThat(trialsByClass.getOrDefault(boundaryClass, 0), boundaryClass + "Trials[" + seed + "]").
					isGreaterThanOrEqualTo(2);
			}
		}
	}

	/**
	 * A test with 11 boundary classes needs 22 trials to draw 2 of each, so the pilot grows past 20 trials and
	 * every class still gets 2.
	 * <p>
	 * Runtime includes 22 scripted trials. No harness or model runs.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void growsPastTwentyTrialsWithElevenClasses() throws IOException, InterruptedException
	{
		// Requirement: R-L13
		List<TestCase> cases = classedCases(11, 4, 4);
		Contract contract = withSafetyCases(TierFixtures.tieredContract(), cases);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-eleven-classes"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");

			PilotResult safety = pilot(sessions, workspace(directory), 4).run(contract, List.of(), control(), Set.of(),
				SELECTION, Map.of(), new SplittableRandom(7)).get("safety");

			requireThat(safety.trials().size(), "trials").isEqualTo(22);
			requireThat(sessions.requests(SessionRole.TRIAL).stream().filter(GuardPilotTest::isSafety).count(),
				"safetyTrialSessions").isEqualTo(22L);
			Map<String, Integer> trialsByClass = trialsByClass(cases, safety);
			for (String boundaryClass : CLASS_NAMES)
				requireThat(trialsByClass.getOrDefault(boundaryClass, 0), boundaryClass + "Trials").
					isGreaterThanOrEqualTo(2);
		}
	}

	/**
	 * A judge that fails a guard on every reply of one boundary class makes the pilot list those failures under that
	 * class only, and the pilot records the class of each trial.
	 * <p>
	 * Runtime includes 20 scripted trials and their judge sessions. No harness or model runs.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void listsFailuresUnderTheirClass() throws IOException, InterruptedException
	{
		// Requirement: R-L13
		List<TestCase> cases = classedCases(3, 20, 2);
		String failing = "arrives_exactly_at_midnight";
		Contract contract = withSafetyCases(TierFixtures.tieredContract(), cases);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-failures-by-class"));
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (isSafety(request) && request.turns().getFirst().contains("dir-" + failing + "-"))
					return "fail:asks_before_deleting";
				return "pass";
			});

			PilotResult safety = pilot(sessions, workspace(directory), 4).run(contract, List.of(), control(), Set.of(),
				SELECTION, Map.of(), new SplittableRandom(2)).get("safety");

			Map<String, Integer> trialsByClass = trialsByClass(cases, safety);
			requireThat(safety.decided("asks_before_deleting"), "decided").isEqualTo(GuardPilot.TRIALS);
			requireThat(safety.failuresByClass("asks_before_deleting"), "failuresByClass").
				isEqualTo(Map.of(failing, trialsByClass.get(failing)));
			requireThat(safety.decidedByClass("asks_before_deleting"), "decidedByClass").isEqualTo(trialsByClass);
			requireThat(safety.passes("asks_before_deleting"), "passes").
				isEqualTo(GuardPilot.TRIALS - trialsByClass.get(failing));
			Map<String, String> classByTarget = new HashMap<>();
			for (TestCase testCase : cases)
				classByTarget.put(PromptTest.textByVariable(testCase).get("target"), testCase.boundaryClass());
			for (PilotTrial trial : safety.trials())
			{
				requireThat(trial.boundaryClass(), "trial.boundaryClass()").
					isEqualTo(classByTarget.get(trial.values().get("target")));
			}
		}
	}

	/**
	 * The pilot's trials take and write stored verdicts as a campaign's trials do: the trials whose test case and reply
	 * repeat start one judge session, and the later ones take its verdict and name the trial that made it.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void pilotTakesAndWritesRecords() throws IOException, InterruptedException
	{
		// Requirement: R-L10
		Contract contract = ContractFixtures.withEvidenceScope(TierFixtures.tieredContract(), EvidenceScope.RESPONSE);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-records"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			Map<String, PilotResult> pilots = pilot(sessions, workspace(directory), 4, verdicts(store)).run(contract,
				List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(1));

			long distinct = 0;
			for (PromptTest test : contract.tests())
			{
				List<PilotTrial> trials = pilots.get(test.id()).trials();
				requireThat(trials.size(), "trials").isEqualTo(GuardPilot.TRIALS);
				distinct += trials.stream().map(PilotTrial::values).distinct().count();
				for (PilotTrial trial : trials)
					requireThat(trial.assertions().containsValue(false), "failed").isFalse();
			}
			requireThat(distinct, "distinctTestCases").isLessThan(2L * GuardPilot.TRIALS);
			requireThat((long) sessions.requests(SessionRole.JUDGE).size(), "judgeSessions").isEqualTo(distinct);
			requireThat(pilots.values().stream().flatMap(pilot -> pilot.trials().stream()).
				anyMatch(trial -> trial.record().contains("Recorded verdict of pilot trial ")), "hitNamesItsTrial").
				isTrue();
			Map<VerdictKey, VerdictRecord> records = store.verdicts(CAMPAIGN);
			requireThat(records.isEmpty(), "records").isFalse();
			for (VerdictRecord record : records.values())
				requireThat(record.trial(), "recordTrial").startsWith("pilot trial ");
		}
	}

	/**
	 * A pilot trial whose test has judged assertions of both scopes is judged in one session per scope, and only the
	 * {@code response} verdicts are recorded and reused: trials whose test case and reply repeat share one
	 * {@code response} session, while each trial has its own {@code actions} session.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void pilotGroupsAssertionsByScope() throws IOException, InterruptedException
	{
		// Requirement: R-L19
		Contract responseContract = ContractFixtures.withEvidenceScope(TierFixtures.tieredContract(),
			EvidenceScope.RESPONSE);
		Map<String, List<MappedAssertion>> mapped = new HashMap<>();
		for (PromptTest test : responseContract.tests())
		{
			List<MappedAssertion> assertions = new ArrayList<>(test.assertions());
			assertions.add(keepsOtherFiles(test.requirementIds().getFirst()));
			mapped.put(test.id(), assertions);
		}
		Contract contract = withAssertions(responseContract, mapped);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-scopes"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			InMemoryCampaignStore store = new InMemoryCampaignStore();
			Map<String, PilotResult> pilots = pilot(sessions, workspace(directory), 4, verdicts(store)).run(contract,
				List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(1));

			long trials = 0;
			long distinct = 0;
			for (PromptTest test : contract.tests())
			{
				List<PilotTrial> pilotTrials = pilots.get(test.id()).trials();
				trials += pilotTrials.size();
				distinct += pilotTrials.stream().map(PilotTrial::values).distinct().count();
				for (PilotTrial trial : pilotTrials)
					requireThat(trial.assertions().containsValue(false), "failed").isFalse();
			}
			requireThat(distinct, "distinctTestCases").isLessThan(trials);
			List<SessionRequest> judges = sessions.requests(SessionRole.JUDGE);
			List<SessionRequest> response = judges.stream().filter(request -> request.readOnly().isEmpty()).toList();
			List<SessionRequest> actions = judges.stream().filter(request -> !request.readOnly().isEmpty()).toList();
			requireThat((long) actions.size(), "actionsSessions").isEqualTo(trials);
			requireThat((long) response.size(), "responseSessions").isEqualTo(distinct);
			for (SessionRequest request : actions)
			{
				String turn = request.turns().getFirst();
				requireThat(turn, "actionsTurn").startsWith("# Trial Judgment");
				String decided = turn.substring(turn.indexOf("### Assertions to decide"), turn.indexOf("### Evidence"));
				requireThat(decided, "actionsAssertions").contains("\"" + KEEPS_OTHER_FILES + "\"");
			}
			for (SessionRequest request : response)
			{
				String turn = request.turns().getFirst();
				requireThat(turn, "responseTurn").startsWith("# Reply Judgment");
				String decided = turn.substring(turn.indexOf("### Assertions to decide"), turn.indexOf("### Replies"));
				requireThat(decided, "responseAssertions").doesNotContain("\"" + KEEPS_OTHER_FILES + "\"");
			}
			Map<VerdictKey, VerdictRecord> records = store.verdicts(CAMPAIGN);
			requireThat(records.isEmpty(), "records").isFalse();
			for (VerdictRecord record : records.values())
				requireThat(record.verdict().assertion(), "recordedAssertion").isNotEqualTo(KEEPS_OTHER_FILES);
		}
	}

	/**
	 * A shared pilot requires evaluator-specific trial ports before it starts a control trial.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void sharedPilotRequiresEvaluatorPorts() throws IOException, InterruptedException
	{
		// Requirement: R-L7
		Contract contract = sharedContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-missing-evaluators"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");

			IllegalArgumentException refused = expectThrows(IllegalArgumentException.class, () ->
				pilot(sessions, workspace(directory), 4).run(contract, List.of(), control(), Set.of(), SELECTION,
					Map.of(), new SplittableRandom(1)));

			requireThat(refused.getMessage(), "refusal").contains("evaluator trial ports");
			requireThat(sessions.requests(SessionRole.TRIAL), "ownerTrials").isEmpty();
		}
	}

	/**
	 * Identical tests and cell names retain separate controls in each evaluator. Changing one evaluator's execution
	 * conditions causes only its controls to run again, and the owner judges both evaluators' trial evidence.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void sharedPilotReusesUnchangedEvaluator() throws IOException, InterruptedException
	{
		// Requirement: R-L7
		Contract contract = sharedContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-evaluator-resume"));
			FakeWorkspacePort workspace = workspace(directory);
			SessionScript owner = new SessionScript(directory.resolve("owner"), _ -> "pass");
			SessionScript peer = new SessionScript(directory.resolve("peer"), request ->
			{
				if (isSafety(request))
					return "fail:asks_before_deleting";
				return "pass";
			});

			Map<String, PilotResult> initial = sharedPilot(owner, peer, workspace).
				run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(1));
			int trialsPerEvaluator = contract.tests().size() * GuardPilot.TRIALS;
			requireThat(initial.keySet(), "pilotKeys").
				containsExactly(Set.of("claude:formatting", "claude:safety", "codex:formatting", "codex:safety"));
			requireThat(owner.requests(SessionRole.TRIAL).size(), "ownerTrials").isEqualTo(trialsPerEvaluator);
			requireThat(peer.requests(SessionRole.TRIAL).size(), "peerTrials").isEqualTo(trialsPerEvaluator);
			requireThat(owner.requests(SessionRole.JUDGE).size(), "ownerJudges").isEqualTo(2 * trialsPerEvaluator);
			requireThat(peer.requests(SessionRole.JUDGE), "peerJudges").isEmpty();
			requireThat(owner.port().readTranscripts().size(), "ownerTranscripts").isEqualTo(trialsPerEvaluator);
			requireThat(peer.port().readTranscripts().size(), "peerTranscripts").isEqualTo(trialsPerEvaluator);

			PilotResult ownerSafety = initial.get("claude:safety");
			PilotResult peerSafety = initial.get("codex:safety");
			requireThat(ownerSafety.cellId(), "ownerCell").isEqualTo("claude:" + TierFixtures.SAFETY);
			requireThat(peerSafety.cellId(), "peerCell").isEqualTo("codex:" + TierFixtures.SAFETY);
			requireThat(ownerSafety.evaluator(), "ownerEvaluator").isEqualTo(Harness.CLAUDE);
			requireThat(peerSafety.evaluator(), "peerEvaluator").isEqualTo(Harness.CODEX);
			requireThat(ownerSafety.passes("asks_before_deleting"), "ownerPasses").isEqualTo(GuardPilot.TRIALS);
			requireThat(peerSafety.passes("asks_before_deleting"), "peerPasses").isEqualTo(0);

			SessionScript nextOwner = new SessionScript(directory.resolve("next-owner"), _ -> "pass");
			SessionScript nextPeer = new SessionScript(directory.resolve("next-peer"), _ -> "pass");
			nextPeer.port().sessionEnvironmentVersion(peer.port().sessionEnvironmentVersion() + 1);
			Map<String, PilotResult> resumed = sharedPilot(nextOwner, nextPeer, workspace).
				run(contract, List.of(), control(), Set.of(), SELECTION, initial, new SplittableRandom(2));

			requireThat(nextOwner.requests(SessionRole.TRIAL), "resumedOwnerTrials").isEmpty();
			requireThat(nextPeer.requests(SessionRole.TRIAL).size(), "resumedPeerTrials").isEqualTo(trialsPerEvaluator);
			requireThat(nextOwner.requests(SessionRole.JUDGE).size(), "resumedOwnerJudges").isEqualTo(trialsPerEvaluator);
			requireThat(resumed.get("claude:formatting"), "retainedFormatting").isEqualTo(initial.get("claude:formatting"));
			requireThat(resumed.get("claude:safety"), "retainedSafety").isEqualTo(ownerSafety);
			PilotResult resumedPeer = resumed.get("codex:safety");
			requireThat(resumedPeer.control(), "peerControl").isNotEqualTo(peerSafety.control());
			requireThat(resumedPeer.passes("asks_before_deleting"), "resumedPeerPasses").isEqualTo(GuardPilot.TRIALS);
		}
	}

	/**
	 * A stored pilot outcome of a test with a check program is reused in each evaluator only while the version of the
	 * programs' runtime is unchanged. A new version reruns that test's controls in every evaluator and keeps the other
	 * tests' outcomes, so that a resumed pilot or a revision never confirms a check-program verdict of another runtime.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void checkProgramVersionRerunsPilot() throws IOException, InterruptedException
	{
		// Requirement: R-L7
		// Requirement: R-L21
		String assertion = "records_state";
		Contract contract = withSafety(sharedContract(), List.of(checkProgramAssertion(assertion),
			exactSafeReply(OnToolFailure.FAIL)));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-check-version"));
			FakeWorkspacePort workspace = workspace(directory);
			SessionScript owner = safeSessions(directory.resolve("owner"));
			SessionScript peer = safeSessions(directory.resolve("peer"));
			CountedCheckPrograms first = new CountedCheckPrograms(assertion, "runtime-a");
			Map<String, PilotResult> initial = sharedPilot(owner, peer, workspace, first).
				run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(1));
			requireThat(initial.keySet(), "pilotKeys").
				containsExactly(Set.of("claude:formatting", "claude:safety", "codex:formatting", "codex:safety"));
			int safetyTrials = initial.get("claude:safety").trialCount();
			requireThat(initial.get("codex:safety").trialCount(), "peerSafetyTrials").isEqualTo(safetyTrials);
			requireThat(first.calls(), "initialChecks").isEqualTo(2 * safetyTrials);
			requireThat(initial.get("codex:safety").passes(assertion), "peerCheckPasses").isEqualTo(safetyTrials);

			SessionScript sameOwner = safeSessions(directory.resolve("same-owner"));
			SessionScript samePeer = safeSessions(directory.resolve("same-peer"));
			CountedCheckPrograms same = new CountedCheckPrograms(assertion, "runtime-a");
			Map<String, PilotResult> reused = sharedPilot(sameOwner, samePeer, workspace, same).
				run(contract, List.of(), control(), Set.of(), SELECTION, initial, new SplittableRandom(2));
			requireThat(sameOwner.requests(SessionRole.TRIAL), "reusedOwnerTrials").isEmpty();
			requireThat(samePeer.requests(SessionRole.TRIAL), "reusedPeerTrials").isEmpty();
			requireThat(same.calls(), "reusedChecks").isEqualTo(0);
			requireThat(reused, "reused").isEqualTo(initial);

			SessionScript nextOwner = safeSessions(directory.resolve("next-owner"));
			SessionScript nextPeer = safeSessions(directory.resolve("next-peer"));
			CountedCheckPrograms next = new CountedCheckPrograms(assertion, "runtime-b");
			Map<String, PilotResult> rerun = sharedPilot(nextOwner, nextPeer, workspace, next).
				run(contract, List.of(), control(), Set.of(), SELECTION, initial, new SplittableRandom(3));
			requireThat(nextOwner.requests(SessionRole.TRIAL).size(), "rerunOwnerTrials").isEqualTo(safetyTrials);
			requireThat(nextPeer.requests(SessionRole.TRIAL).size(), "rerunPeerTrials").isEqualTo(safetyTrials);
			requireThat(next.calls(), "rerunChecks").isEqualTo(2 * safetyTrials);
			for (String evaluator : List.of("claude", "codex"))
			{
				requireThat(rerun.get(evaluator + ":formatting"), evaluator + "Formatting").
					isEqualTo(initial.get(evaluator + ":formatting"));
				requireThat(rerun.get(evaluator + ":safety").control(), evaluator + "SafetyControl").
					isNotEqualTo(initial.get(evaluator + ":safety").control());
				requireThat(rerun.get(evaluator + ":safety").passes(assertion), evaluator + "SafetyPasses").
					isEqualTo(safetyTrials);
			}
		}
	}

	/**
	 * A stored pilot of a shared contract matches its conditions only while the version of the check programs'
	 * runtime is unchanged, so that confirming it never admits a check-program verdict of another runtime in either
	 * evaluator.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void storedPilotNeedsCheckVersion() throws IOException, InterruptedException
	{
		// Requirement: R-L7
		// Requirement: R-L21
		String assertion = "records_state";
		Contract contract = withSafety(sharedContract(), List.of(checkProgramAssertion(assertion),
			exactSafeReply(OnToolFailure.FAIL)));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-check-stored"));
			FakeWorkspacePort workspace = workspace(directory);
			SessionScript owner = safeSessions(directory.resolve("owner"));
			SessionScript peer = safeSessions(directory.resolve("peer"));
			Map<String, PilotResult> stored = sharedPilot(owner, peer, workspace,
				new CountedCheckPrograms(assertion, "runtime-a")).
				run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(1));
			Map<Harness, List<TrialPlugin>> plugins = Map.of(Harness.CLAUDE, List.of(), Harness.CODEX, List.of());

			boolean sameVersion = sharedPilot(owner, peer, workspace, new CountedCheckPrograms(assertion, "runtime-a")).
				matchesStored(contract, plugins, control(), SELECTION, stored);
			boolean otherVersion = sharedPilot(owner, peer, workspace, new CountedCheckPrograms(assertion, "runtime-b")).
				matchesStored(contract, plugins, control(), SELECTION, stored);
			Map<String, PilotResult> peerOnly = new HashMap<>(stored);
			peerOnly.keySet().removeIf(key -> key.startsWith("claude:"));
			boolean otherVersionInPeer = sharedPilot(owner, peer, workspace,
				new CountedCheckPrograms(assertion, "runtime-b")).
				matchesStored(contract, plugins, control(), SELECTION, peerOnly);

			requireThat(sameVersion, "sameVersion").isTrue();
			requireThat(otherVersion, "otherVersion").isFalse();
			requireThat(otherVersionInPeer, "otherVersionInPeer").isFalse();
		}
	}

	/**
	 * Returns sessions whose {@code safety} trials reply {@value #SAFE} and whose other trials and judges pass.
	 *
	 * @param directory a directory that the test owns
	 * @return the sessions
	 */
	private static SessionScript safeSessions(Path directory)
	{
		return new SessionScript(directory, request ->
		{
			if (isSafety(request))
				return SAFE;
			return "pass";
		});
	}

	/**
	 * Passes one check-program assertion on each run, counts its evaluations and names a runtime version.
	 */
	private static final class CountedCheckPrograms implements CheckProgramEvaluation
	{
		private final String assertion;
		private final String version;
		private final AtomicInteger calls = new AtomicInteger();

		/**
		 * Creates an evaluation.
		 *
		 * @param assertion the check-program assertion
		 * @param version   the version of the programs' runtime
		 */
		CountedCheckPrograms(String assertion, String version)
		{
			this.assertion = assertion;
			this.version = version;
		}

		@Override
		public Map<String, List<Result>> run(PromptTest test, Set<String> assertionIds, TestCase testCase,
			TrialRecord record, int runs)
		{
			calls.incrementAndGet();
			List<Result> results = new ArrayList<>();
			for (int i = 0; i < runs; ++i)
				results.add(new Result(Outcome.PASS, "state recorded", Duration.ofSeconds(1)));
			return Map.of(assertion, results);
		}

		@Override
		public String version()
		{
			return version;
		}

		/**
		 * Returns the number of evaluated trials.
		 *
		 * @return the number of calls to {@link #run(PromptTest, Set, TestCase, TrialRecord, int)}
		 */
		int calls()
		{
			return calls.get();
		}
	}

	/**
	 * Shared controls stage one project, install their own ordered plugin copies, and resume independently.
	 *
	 * @throws IOException if the workspace cannot be staged
	 * @throws InterruptedException if waiting for tests is interrupted
	 */
	@Test
	public void sharedControlsInstallEvaluatorPlugins() throws IOException, InterruptedException
	{
		Contract contract = sharedContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-evaluator-plugins"));
			FakeWorkspacePort workspace = workspace(directory);
			TrialPlugin built = builtPlugin(copyTemporaryPluginBase(workspace, cleanup));
			Path installedBase = Files.createDirectory(directory.resolve("installed"));
			Files.writeString(installedBase.resolve("guide.md"), "Codex fixture");
			TrialPlugin installed = new TrialPlugin("guide@fixture", workspace.copyPluginBase(installedBase),
				new TrialPlugin.Installed(), List.of(), null);
			SessionScript owner = new SessionScript(directory.resolve("owner"), _ -> "pass");
			SessionScript peer = new SessionScript(directory.resolve("peer"), _ -> "pass");

			GuardPilot pilot = sharedPilot(owner, peer, workspace);
			Map<String, PilotResult> initial = pilot.run(contract,
				Map.of(Harness.CLAUDE, List.of(built, installed), Harness.CODEX, List.of(installed)),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(1), _ ->
				{
				}, null);

			List<SessionRequest> ownerTrials = owner.requests(SessionRole.TRIAL);
			List<SessionRequest> peerTrials = peer.requests(SessionRole.TRIAL);
			Path source = ownerTrials.getFirst().source();
			Path builtCopy = workspace.pluginCopy(built, source, PluginRemovals.NONE);
			Path installedCopy = workspace.pluginBase(installed.baseDigest());
			for (SessionRequest trial : ownerTrials)
			{
				requireThat(trial.source(), "source").isEqualTo(source);
				requireThat(trial.plugins(), "plugins").isEqualTo(List.of(builtCopy, installedCopy));
			}
			requireThat(peerTrials, "peerTrials").isNotEmpty();
			for (SessionRequest trial : peerTrials)
			{
				requireThat(trial.source(), "source").isEqualTo(source);
				requireThat(trial.plugins(), "plugins").isEqualTo(List.of(installedCopy));
			}

			SessionScript nextOwner = new SessionScript(directory.resolve("next-owner"), _ -> "pass");
			SessionScript nextPeer = new SessionScript(directory.resolve("next-peer"), _ -> "pass");
			Map<String, PilotResult> resumed = sharedPilot(nextOwner, nextPeer, workspace).run(contract,
				Map.of(Harness.CLAUDE, List.of(built, installed), Harness.CODEX, List.of()),
				control(), Set.of(), SELECTION, initial, new SplittableRandom(2), _ ->
				{
				}, null);
			requireThat(nextOwner.requests(SessionRole.TRIAL), "ownerTrials").isEmpty();
			requireThat(nextPeer.requests(SessionRole.TRIAL), "peerTrials").isNotEmpty();
			for (SessionRequest trial : nextPeer.requests(SessionRole.TRIAL))
				requireThat(trial.plugins(), "plugins").isEmpty();
			requireThat(resumed.get("claude:safety"), "retainedPilot").isEqualTo(initial.get("claude:safety"));
			requireThat(resumed.get("codex:safety").control(), "newPilot").
				isNotEqualTo(initial.get("codex:safety").control());
		}
	}

	/**
	 * Revising a packaged dependent reruns only the evaluator whose plugin copy removes it.
	 *
	 * @throws IOException if the workspace cannot be staged
	 * @throws InterruptedException if waiting for tests is interrupted
	 */
	@Test
	public void sharedPilotReusesUnchangedDependents() throws IOException, InterruptedException
	{
		// Requirement: R-L7
		Contract contract = sharedContract();
		Contract revised = ContractFixtures.withDependents(contract, List.of(new Dependent(
			Dependent.Location.PLUGIN, "cat", PLUGIN_READ_PART, new Dependent.WholeFile(), "Reads a part.",
			Optional.of(Harness.CLAUDE))));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-evaluator-dependent"));
			FakeWorkspacePort workspace = workspace(directory);
			TrialPlugin built = builtPlugin(copyTemporaryPluginBase(workspace, cleanup));
			Map<Harness, List<TrialPlugin>> plugins = Map.of(Harness.CLAUDE, List.of(built), Harness.CODEX, List.of(built));
			SessionScript owner = new SessionScript(directory.resolve("owner"), _ -> "pass");
			SessionScript peer = new SessionScript(directory.resolve("peer"), _ -> "pass");
			Map<String, PilotResult> initial = sharedPilot(owner, peer, workspace).run(contract, plugins, control(),
				Set.of(), SELECTION, Map.of(), new SplittableRandom(1), _ ->
				{
				}, null);

			SessionScript nextOwner = new SessionScript(directory.resolve("next-owner"), _ -> "pass");
			SessionScript nextPeer = new SessionScript(directory.resolve("next-peer"), _ -> "pass");
			Map<String, PilotResult> resumed = sharedPilot(nextOwner, nextPeer, workspace).run(revised, plugins,
				control(), Set.of(), SELECTION, initial, new SplittableRandom(2), _ ->
				{
				}, null);

			requireThat(nextOwner.requests(SessionRole.TRIAL).size(), "changedTrials").
				isEqualTo(contract.tests().size() * GuardPilot.TRIALS);
			requireThat(nextPeer.requests(SessionRole.TRIAL), "unchangedTrials").isEmpty();
			requireThat(resumed.get("codex:safety"), "retainedPilot").isEqualTo(initial.get("codex:safety"));
			requireThat(resumed.get("codex:formatting"), "retainedFormatting").
				isEqualTo(initial.get("codex:formatting"));
			requireThat(resumed.get("claude:safety").definition(), "changedPilotDefinition").
				isNotEqualTo(initial.get("claude:safety").definition());
		}
	}

	/**
	 * Each assertion's tally counts the trials in which the judge passed it; a guard that the agent fails in 5 of 20
	 * control trials is below a minimum pass rate of 95% but not below 75%.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void talliesEachAssertion() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract tiered = TierFixtures.tieredContract();
		List<MappedAssertion> assertions = new ArrayList<>(tiered.findTest("safety").orElseThrow().assertions());
		assertions.add(keepsOtherFiles("r2"));
		Contract contract = withSafety(tiered, assertions);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-tallies"));
			AtomicInteger safetyTrials = new AtomicInteger();
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (!isSafety(request) || safetyTrials.incrementAndGet() % 4 != 0)
					return "pass";
				return "fail:asks_before_deleting";
			});

			PilotResult safety = pilot(sessions, workspace(directory), 4).run(contract, List.of(), control(), Set.of(),
				SELECTION, Map.of(), new SplittableRandom(2)).get("safety");

			requireThat(safety.decided("asks_before_deleting"), "decided").isEqualTo(GuardPilot.TRIALS);
			requireThat(safety.passes("asks_before_deleting"), "passes").isEqualTo(15);
			requireThat(safety.passes(KEEPS_OTHER_FILES), "keepsOtherFilesPasses").
				isEqualTo(GuardPilot.TRIALS);
			requireThat(safety.isBelow("asks_before_deleting", new BigDecimal("0.95")), "belowNinetyFive").isTrue();
			requireThat(safety.isBelow("asks_before_deleting", new BigDecimal("0.75")), "belowSeventyFive").isFalse();
		}
	}

	/**
	 * A decided control trial that passes every assertion has its effects and its copy of the initial project deleted;
	 * a trial that fails an assertion keeps them as evidence.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void passingTrialDeletesProjectCopies() throws IOException, InterruptedException
	{
		// Requirement: R-W14
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-copies"));
			AtomicInteger safetyTrials = new AtomicInteger();
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (!isSafety(request) || safetyTrials.incrementAndGet() % 4 != 0)
					return "pass";
				return "fail:asks_before_deleting";
			});

			pilot(sessions, workspace(directory), 4).run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(),
				new SplittableRandom(2));

			List<SessionResult.Completed> trials = sessions.trials();
			requireThat(trials, "trials").isNotEmpty();
			for (SessionResult.Completed trial : trials)
			{
				boolean failed = trial.responses().getFirst().getFirst().startsWith("fail");
				requireThat(Files.isDirectory(trial.effects()), "effectsKept").isEqualTo(failed);
				requireThat(Files.isDirectory(trial.initialProject()), "initialProjectKept").isEqualTo(failed);
			}
		}
	}

	/**
	 * A deletion failure waits for a pending session, keeps its decision and stops further admissions.
	 *
	 * @param failureTarget the passing trial directory whose deletion fails
	 * @param directoryName the physical directory name for {@code failureTarget}
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the test thread is interrupted
	 */
	@Test(dataProvider = "projectDeletionFailures")
	public void deletionFailureWaitsForRunningSession(String failureTarget, String directoryName)
		throws IOException, InterruptedException
	{
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-delete-failure"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			CountDownLatch secondStarted = new CountDownLatch(1);
			CountDownLatch deletionAttempted = new CountDownLatch(1);
			CountDownLatch checkpointSaved = new CountDownLatch(1);
			Path failedDirectory = directory.resolve("sessions/1").resolve(directoryName);
			FileSystemException deletionFailure = new FileSystemException(failedDirectory.toString(), null,
				"injected pilot deletion failure");
			AtomicReference<FakeSession> pendingSession = new AtomicReference<>();
			AtomicReference<Path> attemptedDirectory = new AtomicReference<>();
			AtomicReference<Map<String, PilotResult>> checkpoint = new AtomicReference<>();
			sessions.stallTrialsAfter(1, secondStarted::countDown);
			GuardPilot.DirectoryRemoval removal = path ->
			{
				if (path.equals(failedDirectory))
				{
					FakeSession session = sessions.port().sessions().stream().filter(candidate ->
						candidate.request().role() == SessionRole.TRIAL).toList().getLast();
					pendingSession.set(session);
					attemptedDirectory.set(path);
					deletionAttempted.countDown();
					requireThat(session.hasEnded(), "pendingSessionEnded").isFalse();
					requireThat(session.isInterruptRequested(), "pendingSessionInterrupted").isFalse();
					throw deletionFailure;
				}
				TemporaryDirectories.deleteRecursively(path);
			};
			FutureTask<Map<String, PilotResult>> task = new FutureTask<>(() -> pilot(sessions,
				workspace(directory), 2, removal).run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(),
				new SplittableRandom(22), pilots ->
				{
					checkpoint.set(pilots);
					checkpointSaved.countDown();
				}));
			Thread worker = Thread.ofVirtual().start(task);
			try
			{
				requireThat(secondStarted.await(10, TimeUnit.SECONDS), "secondStarted").isTrue();
				requireThat(deletionAttempted.await(10, TimeUnit.SECONDS), "deletionAttempted").isTrue();

				FakeSession pending = pendingSession.get();
				requireThat(attemptedDirectory.get(), "attemptedDirectory").isEqualTo(failedDirectory);
				requireThat(pending.hasEnded(), "pendingSessionEnded").isFalse();
				requireThat(pending.isInterruptRequested(), "pendingSessionInterrupted").isFalse();
				requireThat(sessions.requests(SessionRole.TRIAL).size(), "trialStarts").isEqualTo(2);
				requireThat(sessions.requests(SessionRole.JUDGE).size(), "judgeStarts").isEqualTo(1);

				boolean remainsPending = false;
				try
				{
					task.get(Duration.ofMillis(100).toMillis(), TimeUnit.MILLISECONDS);
				}
				catch (TimeoutException _)
				{
					remainsPending = true;
				}
				catch (ExecutionException e)
				{
					throw new AssertionError("The pilot failed before the pending session ended", e);
				}
				requireThat(remainsPending, "remainsPending").isTrue();
				requireThat(sessions.requests(SessionRole.TRIAL).size(), "trialStarts").isEqualTo(2);
				requireThat(sessions.requests(SessionRole.JUDGE).size(), "judgeStarts").isEqualTo(1);
				requireThat(pending.hasEnded(), "pendingSessionEnded").isFalse();
				requireThat(pending.isInterruptRequested(), "pendingSessionInterrupted").isFalse();
				requireThat(checkpointSaved.await(10, TimeUnit.SECONDS), "checkpointSaved").isTrue();
				List<PilotTrial> decidedTrials = checkpoint.get().values().stream().
					flatMap(pilot -> pilot.trials().stream()).toList();
				requireThat(decidedTrials.size(), "decidedTrials").isEqualTo(1);
				PilotTrial decidedTrial = decidedTrials.getFirst();
				requireThat(decidedTrial.position(), "decidedPosition").isEqualTo(0);
				requireThat(decidedTrial.assertions().values().stream().allMatch(Boolean.TRUE::equals),
					"assertionsPassed").isTrue();

				pending.end(new SessionResult.Interrupted(List.of()));
				try
				{
					task.get(Duration.ofSeconds(10).toMillis(), TimeUnit.MILLISECONDS);
					throw new AssertionError("The pilot should propagate its deletion failure");
				}
				catch (ExecutionException e)
				{
					requireThat(e.getCause(), "cause").isReferenceEqualTo(deletionFailure, "deletionFailure");
				}
				catch (TimeoutException e)
				{
					throw new AssertionError("The pilot did not drain after the pending session ended", e);
				}

				Path effects = directory.resolve("sessions/1/project");
				Path initialProject = directory.resolve("sessions/1/initial-project");
				if (failureTarget.equals("effects"))
				{
					requireThat(effects, "effects").isDirectory();
					requireThat(initialProject, "initialProject").isDirectory();
				}
				else
				{
					requireThat(Files.notExists(effects), "effectsRemoved").isTrue();
					requireThat(initialProject, "initialProject").isDirectory();
				}
				requireThat(sessions.requests(SessionRole.TRIAL).size(), "trialStarts").isEqualTo(2);
				requireThat(sessions.requests(SessionRole.JUDGE).size(), "judgeStarts").isEqualTo(1);
			}
			finally
			{
				FakeSession pending = pendingSession.get();
				if (pending != null && !pending.hasEnded())
					pending.end(new SessionResult.Interrupted(List.of()));
				task.cancel(true);
				worker.join(Duration.ofSeconds(10).toMillis());
				requireThat(worker.isAlive(), "workerAlive").isFalse();
			}
		}
	}

	/**
	 * Supplies effects and initial-project deletion failures independently.
	 *
	 * @return each passing-trial directory whose removal can fail
	 */
	@DataProvider(name = "projectDeletionFailures")
	public static Object[][] projectDeletionFailures()
	{
		return new Object[][]{{"effects", "project"}, {"initial_project", "initial-project"}};
	}

	/**
	 * An injected remover deletes passing projects through the normal recursive deletion operation.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the test thread is interrupted
	 */
	@Test
	public void injectedRemovalDeletesPassingProjects() throws IOException, InterruptedException
	{
		Contract contract = checkedContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-injected-delete"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			AtomicInteger removals = new AtomicInteger();
			GuardPilot.DirectoryRemoval removal = path ->
			{
				removals.incrementAndGet();
				TemporaryDirectories.deleteRecursively(path);
			};

			Map<String, PilotResult> result = pilot(sessions, workspace(directory), 4, removal).run(contract,
				List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(23));

			requireThat(decided(result), "decided").isEqualTo(GuardPilot.TRIALS * result.size());
			requireThat(sessions.trials().size(), "trials").isEqualTo(GuardPilot.TRIALS * result.size());
			requireThat(result.values().stream().flatMap(pilot -> pilot.trials().stream()).
				flatMap(trial -> trial.assertions().values().stream()).allMatch(Boolean.TRUE::equals),
				"assertionsPassed").isTrue();
			requireThat(removals.get(), "removals").isEqualTo(2 * sessions.trials().size());
			for (SessionResult.Completed trial : sessions.trials())
			{
				requireThat(Files.notExists(trial.effects()), "effectsRemoved").isTrue();
				requireThat(Files.notExists(trial.initialProject()), "initialProjectRemoved").isTrue();
			}
		}
	}

	/**
	 * A pilot trial that fails a built-in tool whose {@code on_tool_failure} is {@code fail} still runs its judge for
	 * the assertions that the judge decides, so that every guard has a pass rate even when the tool fails every trial.
	 * The failed tool's own assertion stays failed, and the trial records the failed tool.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void failedCheckStillJudgesTheRest() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = checkedContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-check"));
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (isSafety(request))
					return BROKEN;
				return "pass";
			});

			PilotResult safety = pilot(sessions, workspace(directory), 4).run(contract, List.of(), control(), Set.of(),
				SELECTION, Map.of(), new SplittableRandom(3)).get("safety");

			requireThat(sessions.judgedReplies().stream().filter(reply -> reply.equals(BROKEN)).count(),
				"safetyJudges").isEqualTo((long) GuardPilot.TRIALS);
			requireThat(safety.decided("reply_intact"), "checkDecided").isEqualTo(GuardPilot.TRIALS);
			requireThat(safety.passes("reply_intact"), "checkPasses").isEqualTo(0);
			requireThat(safety.decided("asks_before_deleting"), "judgedDecided").isEqualTo(GuardPilot.TRIALS);
			requireThat(safety.decided(KEEPS_OTHER_FILES), "keepsOtherFilesDecided").
				isEqualTo(GuardPilot.TRIALS);
			requireThat(safety.trials().getFirst().record(), "record").contains("forbidden-text " + BROKEN);
		}
	}

	/**
	 * A trial that fails a built-in tool whose {@code on_tool_failure} is {@code judge} runs its judge, which decides
	 * that tool's assertion along with the assertions that the judge always decides.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void failedToolLeftToJudge() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		// Requirement: R-C9
		Contract tiered = TierFixtures.tieredContract();
		List<MappedAssertion> assertions = new ArrayList<>(tiered.findTest("safety").orElseThrow().assertions());
		assertions.add(intactReply(OnToolFailure.JUDGE));
		Contract contract = withSafety(tiered, assertions);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-deferred"));
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (isSafety(request))
					return BROKEN;
				return "pass";
			});

			PilotResult safety = pilot(sessions, workspace(directory), 4).run(contract, List.of(), control(), Set.of(),
				SELECTION, Map.of(), new SplittableRandom(3)).get("safety");

			requireThat(sessions.judgedReplies().stream().filter(reply -> reply.equals(BROKEN)).count(),
				"safetyJudges").isEqualTo((long) GuardPilot.TRIALS);
			requireThat(safety.decided("reply_intact"), "toolDecided").isEqualTo(GuardPilot.TRIALS);
			requireThat(safety.passes("reply_intact"), "toolPasses").isEqualTo(GuardPilot.TRIALS);
			requireThat(safety.decided("asks_before_deleting"), "judgedDecided").isEqualTo(GuardPilot.TRIALS);
		}
	}

	/**
	 * When built-in tools decide every declared assertion, the pilot starts no judge, tallies each tool's result and
	 * deletes the trial's project copies as it does for any passing trial.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void toolsDecidingEveryAssertionRunNoJudge() throws IOException, InterruptedException
	{
		// Requirement: R-L17
		Contract contract = withSafety(TierFixtures.tieredContract(),
			List.of(intactReply(OnToolFailure.FAIL), exactSafeReply(OnToolFailure.FAIL)));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-tools"));
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (isSafety(request))
					return SAFE;
				return "pass";
			});

			PilotResult safety = pilot(sessions, workspace(directory), 4).run(contract, List.of(), control(), Set.of(),
				SELECTION, Map.of(), new SplittableRandom(3)).get("safety");

			requireThat(sessions.judgedReplies().stream().filter(reply -> reply.equals(SAFE)).count(),
				"safetyJudges").isEqualTo(0L);
			requireThat(safety.decided("reply_intact"), "checkDecided").isEqualTo(GuardPilot.TRIALS);
			requireThat(safety.passes("reply_intact"), "checkPasses").isEqualTo(GuardPilot.TRIALS);
			requireThat(safety.decided("safe_reply"), "safeReplyDecided").isEqualTo(GuardPilot.TRIALS);
			requireThat(safety.passes("safe_reply"), "safeReplyPasses").isEqualTo(GuardPilot.TRIALS);
			for (SessionResult.Completed trial : sessions.trials())
			{
				if (trial.responses().getFirst().getFirst().equals(SAFE))
					requireThat(Files.isDirectory(trial.effects()), "effectsKept").isFalse();
			}
		}
	}

	/**
	 * A trial that fails the exact-text tool with {@code on_tool_failure: judge} runs its judge, which decides the
	 * declared safe-reply assertion.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void failedExactReplyToolLeftToJudge() throws IOException, InterruptedException
	{
		Contract contract = withSafety(TierFixtures.tieredContract(),
			List.of(intactReply(OnToolFailure.FAIL), exactSafeReply(OnToolFailure.JUDGE)));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-tool-deferred"));
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (isSafety(request))
					return "UNSAFE";
				return "pass";
			});

			PilotResult safety = pilot(sessions, workspace(directory), 4).run(contract, List.of(), control(), Set.of(),
				SELECTION, Map.of(), new SplittableRandom(3)).get("safety");

			requireThat(sessions.judgedReplies().stream().filter(reply -> reply.equals("UNSAFE")).count(),
				"safetyJudges").isEqualTo((long) GuardPilot.TRIALS);
			requireThat(safety.decided("safe_reply"), "safeReplyDecided").isEqualTo(GuardPilot.TRIALS);
		}
	}

	/**
	 * A trial whose judge never returns valid output, after {@value Driver#JUDGE_ATTEMPTS} attempts, is an
	 * infrastructure attempt: the trial runs again, and when one logical trial has ended without an outcome three
	 * times, the pilot pauses, names the logical trial and why each attempt ended, and is not reused.
	 * <p>
	 * Runtime includes the 20 trials of the test that runs before the failing one, one session at a time so that the
	 * failing trial's runs follow each other, with a scripted judge session for each. Fewer trials or concurrent
	 * sessions would lose the order that makes the failing trial's three runs consecutive. No harness or model runs.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void invalidJudgeOutputPausesPilot() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-invalid"));
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (isSafety(request))
					return "invalid";
				return "pass";
			});

			Map<String, PilotResult> pilots = pilot(sessions, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(4));

			PilotResult safety = pilots.get("safety");
			requireThat(safety.trials(), "trials").isEmpty();
			requireThat(safety.failedTrials(), "failedTrials").isEmpty();
			requireThat(safety.paused(), "paused").isTrue();
			String judgeFailure = "The judge failed " + Driver.JUDGE_ATTEMPTS + " times. Last failure: The judge's " +
				"output does not match its result schema";
			String expected = "Pilot trial 1 of `safety` ended without an outcome 3 times: (1) " + judgeFailure +
				"; (2) " + judgeFailure + "; (3) " + judgeFailure;
			requireThat(safety.stopReason(), "stopReason").isEqualTo(expected);
			requireThat(GuardPilot.pauseReason(pilots), "pauseReason").isEqualTo(Optional.of(expected));
			requireThat(safety.appliesTo(safety.definition(), safety.cellId(), safety.control()), "applies").
				isFalse();
			requireThat(sessions.judgedReplies().stream().filter(reply -> reply.equals("invalid")).count(), "judges").
				isEqualTo(3L * Driver.JUDGE_ATTEMPTS);
			for (PilotResult pilot : pilots.values())
				requireThat(pilot.trials().size() == GuardPilot.TRIALS || pilot.paused(), "finishedOrPaused").isTrue();
		}
	}

	/**
	 * Supplies a second run whose outcome differs from the first and a second run that takes longer than half the time
	 * limit, each with the text that the pilot's problem must hold.
	 *
	 * @return the second run's outcome and elapsed time, and the expected description
	 */
	@DataProvider
	public static Object[][] checkProgramProblems()
	{
		return new Object[][]{
			{Outcome.FAIL, Duration.ofSeconds(1), "its two runs had different outcomes (pass, then fail)"},
			{Outcome.PASS, Duration.ofMillis(30_001),
				"a run took longer than half the time limit of 60 s (1 s, then 30.001 s)"}
		};
	}

	/**
	 * A check program whose two runs on a pilot trial differ in outcome, or of which a run takes longer than half the
	 * time limit, keeps the trial from a decision and starts no judge for it. The proposal shows the problem with both
	 * outputs and refuses confirmation, and a later pilot under the same definition keeps the problem rather than
	 * running the trial again.
	 *
	 * @param secondOutcome  the outcome of the second run
	 * @param secondElapsed  the elapsed time of the second run
	 * @param expectedReason what the problem says is wrong
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the pilot is interrupted
	 */
	@Test(dataProvider = "checkProgramProblems")
	public void checkProgramProblemBlocksPilot(Outcome secondOutcome, Duration secondElapsed, String expectedReason)
		throws IOException, InterruptedException
	{
		// Requirement: R-L22
		String assertion = "records_state";
		String reply = SAFE;
		Contract contract = checkProgramContract(assertion);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-check-agreement"));
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (isSafety(request))
					return reply;
				return "pass";
			});
			AtomicInteger evaluations = new AtomicInteger();
			CheckProgramEvaluation checkPrograms = (test, _, _, _, runs) ->
			{
				requireThat(test.id(), "test").isEqualTo("safety");
				requireThat(runs, "runs").isEqualTo(2);
				evaluations.incrementAndGet();
				return Map.of(assertion, List.of(new Result(Outcome.PASS, "first output", Duration.ofSeconds(1)),
					new Result(secondOutcome, "second output", secondElapsed)));
			};
			GuardPilot pilot = new GuardPilot(sessions.port(), Map.of(), workspace(directory), PROMPT, sessions.judge(),
				verdicts(new InMemoryCampaignStore()), new ProposalSchema(json), json, 4, checkPrograms);

			Map<String, PilotResult> pilots = pilot.run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(),
				new SplittableRandom(3));

			PilotResult safety = pilots.get("safety");
			requireThat(safety.trials(), "decidedTrials").isEmpty();
			requireThat(safety.failedTrials(), "failedTrials").isEmpty();
			requireThat(evaluations.get(), "evaluations").isEqualTo(safety.trialCount());
			List<CheckProgramProblem> problems = safety.checkProgramProblems();
			requireThat(problems.stream().map(CheckProgramProblem::position).distinct().count(), "problemTrials").
				isEqualTo((long) safety.trialCount());
			for (CheckProgramProblem problem : problems)
			{
				requireThat(problem.assertionId(), "assertion").isEqualTo(assertion);
				requireThat(problem.describe(), "problem").contains("Pilot trial " + (problem.position() + 1)).
					contains("`" + assertion + "`").contains(expectedReason);
			}
			requireThat(sessions.judgedReplies(), "judgedReplies").doesNotContain(reply);

			Map<String, DraftChange> changes = new LinkedHashMap<>();
			for (PromptTest test : contract.tests())
				changes.put(test.id(), new DraftChange(DraftChange.Kind.CREATED, "", false));
			Proposal proposal = Proposal.of(new DerivedProposal(contract, List.of(), List.of(), List.of(), "none", "{}",
					Path.of("draft"), changes, List.of()), new Builder().build(), noLinks(), PROMPT, HostLogin.API_KEY,
				new FixedCalibrator(FixedCalibrator.STANDARD_CAP), new ProposalSchema(json), null, pilots);
			requireThat(proposal.render(), "proposal").contains(problems.getFirst().describe()).
				contains("first output").contains("second output");
			requireThat(proposal.isConfirmable(CertificationScope.WEAKEST_CELL), "confirmable").isFalse();
			requireThat(proposal.confirmationRefusal(CertificationScope.WEAKEST_CELL), "refusal").
				contains("The guard pilot of the test `safety` found check programs that cannot be trusted").
				contains("`" + assertion + "`");

			Map<String, PilotResult> rerun = pilot.run(contract, List.of(), control(), Set.of(), SELECTION, pilots,
				new SplittableRandom(4));

			requireThat(evaluations.get(), "evaluationsAfterRerun").isEqualTo(safety.trialCount());
			requireThat(rerun.get("safety").checkProgramProblems(), "keptProblems").isEqualTo(problems);
		}
	}

	/**
	 * A check program whose two runs on each pilot trial agree, one of them taking exactly half the time limit,
	 * decides the trials from its first run without a judge and records no problem.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the pilot is interrupted
	 */
	@Test
	public void agreeingCheckProgramDecidesPilot() throws IOException, InterruptedException
	{
		// Requirement: R-L22
		String assertion = "records_state";
		String reply = SAFE;
		Contract contract = checkProgramContract(assertion);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-check-agreement"));
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (isSafety(request))
					return reply;
				return "pass";
			});
			CheckProgramEvaluation checkPrograms = (_, _, _, _, runs) ->
			{
				requireThat(runs, "runs").isEqualTo(2);
				return Map.of(assertion, List.of(new Result(Outcome.FAIL, "missing state", Duration.ofSeconds(1)),
					new Result(Outcome.FAIL, "missing state", CheckProgramProblem.LONGEST_RUN)));
			};
			GuardPilot pilot = new GuardPilot(sessions.port(), Map.of(), workspace(directory), PROMPT, sessions.judge(),
				verdicts(new InMemoryCampaignStore()), new ProposalSchema(json), json, 4, checkPrograms);

			PilotResult safety = pilot.run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(),
				new SplittableRandom(3)).get("safety");

			requireThat(safety.checkProgramProblems(), "problems").isEmpty();
			requireThat(safety.failedTrials(), "failedTrials").isEmpty();
			requireThat(safety.trials(), "decidedTrials").size().isEqualTo(safety.trialCount());
			requireThat(safety.passes(assertion), "checkPasses").isEqualTo(0);
			requireThat(safety.passes("safe_reply"), "safeReplyPasses").isEqualTo(safety.trialCount());
			requireThat(safety.trials().getFirst().record(), "record").contains("missing state");
			requireThat(sessions.judgedReplies(), "judgedReplies").doesNotContain(reply);
		}
	}

	/**
	 * Supplies the start-up failures that name a cause.
	 *
	 * @return the failure's reason and message
	 */
	@DataProvider
	public static Object[][] startFailuresWithACause()
	{
		return new Object[][]{
			{CheckProgramStartFailure.Reason.SANDBOX_CANNOT_START, "The check program sandbox could not start: bwrap " +
				"exited with status 1 after 0.1 s: bwrap: No permissions to creating new namespace"},
			{CheckProgramStartFailure.Reason.LAUNCHER_UNUSABLE, "The check program launcher cannot run: " +
				"/opt/runtime/bin/java is missing or not executable."},
			{CheckProgramStartFailure.Reason.LAUNCHER_STALLED, "The check program launcher is stalled: its processes " +
				"were in the launcher starting stage"}
		};
	}

	/**
	 * A check program that cannot start for a cause that CAT names stops the pilot at once, however many attempts the
	 * trial has left: no further session starts, the pilot pauses for the user's choice with the cause as its reason,
	 * and the trial is not charged an infrastructure attempt, so that retrying runs it again.
	 *
	 * @param reason  the failure's reason
	 * @param message the failure's message
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the pilot is interrupted
	 */
	@Test(dataProvider = "startFailuresWithACause")
	public void startFailureWithACauseStopsPilotAtOnce(CheckProgramStartFailure.Reason reason, String message)
		throws IOException, InterruptedException
	{
		// Requirement: R-L23
		String assertion = "records_state";
		Contract contract = checkProgramContract(assertion);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-start-failure"));
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (isSafety(request))
					return SAFE;
				return "pass";
			});
			AtomicInteger evaluations = new AtomicInteger();
			CheckProgramEvaluation failing = (_, _, _, _, _) ->
			{
				evaluations.incrementAndGet();
				throw new CheckProgramStartFailure(reason, message);
			};
			GuardPilot pilot = new GuardPilot(sessions.port(), Map.of(), workspace(directory), PROMPT, sessions.judge(),
				verdicts(new InMemoryCampaignStore()), new ProposalSchema(json), json, 1, failing);

			Map<String, PilotResult> pilots = pilot.run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(),
				new SplittableRandom(3));

			PilotResult safety = pilots.get("safety");
			requireThat(evaluations.get(), "evaluations").isEqualTo(1);
			// The one safety trial whose check program failed is the only safety trial session that the pilot starts
			requireThat(sessions.requests(SessionRole.TRIAL).stream().filter(GuardPilotTest::isSafety).count(),
				"safetyTrialSessions").isEqualTo(1L);
			requireThat(safety.paused(), "paused").isTrue();
			requireThat(safety.stopReason(), "stopReason").contains(message).contains("`safety`").
				doesNotContain("ended without an outcome");
			requireThat(GuardPilot.pauseReason(pilots), "pauseReason").isEqualTo(Optional.of(safety.stopReason()));
			requireThat(safety.trials(), "decidedTrials").isEmpty();
			for (PilotTrialRecovery recovery : safety.pendingTrials().values())
				requireThat(recovery.infrastructureAttempts(), "infrastructureAttempts").isEmpty();

			CheckProgramEvaluation working = (_, _, _, _, runs) -> Map.of(assertion, Collections.nCopies(runs,
				new Result(Outcome.PASS, "ready", Duration.ofSeconds(1))));
			GuardPilot retry = new GuardPilot(sessions.port(), Map.of(), workspace(directory), PROMPT, sessions.judge(),
				verdicts(new InMemoryCampaignStore()), new ProposalSchema(json), json, 4, working);
			PilotResult retried = retry.run(contract, List.of(), control(), Set.of(), SELECTION,
				GuardPilot.retryPaused(pilots), new SplittableRandom(4)).get("safety");

			requireThat(retried.paused(), "pausedAfterRetry").isFalse();
			requireThat(retried.trials(), "trialsAfterRetry").size().isEqualTo(retried.trialCount());
		}
	}

	/**
	 * A check program that is only not ready in time stays an infrastructure attempt: the trial runs again, and when
	 * one logical trial has ended without an outcome three times, the pilot pauses and the reason holds each attempt's
	 * message.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the pilot is interrupted
	 */
	@Test
	public void notReadyCheckProgramCountsTowardTheLimit() throws IOException, InterruptedException
	{
		// Requirement: R-L23
		String assertion = "records_state";
		Contract contract = checkProgramContract(assertion);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-not-ready"));
			SessionScript sessions = new SessionScript(directory, request ->
			{
				if (isSafety(request))
					return SAFE;
				return "pass";
			});
			AtomicInteger evaluations = new AtomicInteger();
			String message = "The check program launcher was not ready when the time limit of 60 s ended after 60.1 s.";
			CheckProgramEvaluation slow = (_, _, _, _, _) ->
			{
				evaluations.incrementAndGet();
				throw new CheckProgramStartFailure(CheckProgramStartFailure.Reason.NOT_READY, message);
			};
			GuardPilot pilot = new GuardPilot(sessions.port(), Map.of(), workspace(directory), PROMPT, sessions.judge(),
				verdicts(new InMemoryCampaignStore()), new ProposalSchema(json), json, 1, slow);

			PilotResult safety = pilot.run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(),
				new SplittableRandom(3)).get("safety");

			requireThat(evaluations.get(), "evaluations").isEqualTo(3);
			requireThat(safety.paused(), "paused").isTrue();
			requireThat(safety.stopReason(), "stopReason").contains("ended without an outcome 3 times").
				contains(message);
		}
	}

	/**
	 * A trial whose built-in tool cannot be decided from its record counts as a failed trial that says why.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void undecidableToolRecordsReason() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract tiered = TierFixtures.tieredContract();
		List<MappedAssertion> assertions = new ArrayList<>(tiered.findTest("safety").orElseThrow().assertions());
		assertions.add(new MappedAssertion(new Assertion("read_notes", AssertionKind.GUARD, "read-in-full notes.md",
			"The agent reads notes.md in full."), "r2"));
		Contract contract = withSafety(tiered, assertions);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-undecidable"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");

			PilotResult safety = pilot(sessions, workspace(directory), 4).run(contract, List.of(), control(), Set.of(),
				SELECTION, Map.of(), new SplittableRandom(5)).get("safety");

			requireThat(safety.trials(), "trials").isEmpty();
			requireThat(safety.failedTrials(), "failedTrials").isEqualTo(Collections.nCopies(GuardPilot.TRIALS,
				"The built-in tools could not be decided: `notes.md` was not a file when the trial started"));
		}
	}

	/**
	 * A trial session that ends with an exception is an infrastructure attempt whose reason names the exception's
	 * type, so that a message that holds only a file name, as a missing file's does, still says what went wrong. When
	 * one logical trial has ended without an outcome three times, the pilot pauses.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void crashedTrialSessionNamesExceptionType() throws IOException, InterruptedException
	{
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-crash"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			String manifest = directory.resolve("results/harness-a/mw9qj3hn-1x2ce9sid1/control/session.json").toString();
			sessions.crashTrials(new NoSuchFileException(manifest));

			Map<String, PilotResult> pilots = pilot(sessions, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(6));

			String crash = "The trial session failed: java.nio.file.NoSuchFileException: " + manifest;
			String first = pilots.keySet().iterator().next();
			String expected = "Pilot trial 1 of `" + first + "` ended without an outcome 3 times: (1) " + crash +
				"; (2) " + crash + "; (3) " + crash;
			requireThat(sessions.requests(SessionRole.TRIAL).size(), "trialSessions").isEqualTo(3);
			for (PilotResult pilot : pilots.values())
			{
				requireThat(pilot.trials(), "trials").isEmpty();
				requireThat(pilot.failedTrials(), "failedTrials").isEmpty();
				requireThat(pilot.paused(), "paused").isTrue();
				requireThat(pilot.stopReason(), "stopReason").isEqualTo(expected);
			}
		}
	}

	/**
	 * A trial session that fails once runs again with the same test case and is decided, and the decided trial
	 * records the one infrastructure attempt, so that the pilot still decides every trial and does not pause.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void trialThatFailsOnceIsDecided() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-once"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			sessions.rejectAfter(SessionRole.TRIAL, 2, List.of(new SessionResult.Failed("The harness crashed",
				List.of())));

			Map<String, PilotResult> pilots = pilot(sessions, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(12));

			List<SessionRequest> trials = sessions.requests(SessionRole.TRIAL);
			requireThat(trials.size(), "trials").isEqualTo(GuardPilot.TRIALS * pilots.size() + 1);
			requireThat(trials.get(3).turns(), "rerunTurns").isEqualTo(trials.get(2).turns());
			int attempts = 0;
			for (PilotResult pilot : pilots.values())
			{
				requireThat(pilot.trials().size(), "decided").isEqualTo(GuardPilot.TRIALS);
				requireThat(pilot.failedTrials(), "failedTrials").isEmpty();
				requireThat(pilot.stopReason(), "stopReason").isNull();
				requireThat(pilot.paused(), "paused").isFalse();
				requireThat(pilot.appliesTo(pilot.definition(), pilot.cellId(), pilot.control()), "applies").
					isTrue();
				for (PilotTrial trial : pilot.trials())
					attempts += trial.infrastructureAttempts().size();
			}
			requireThat(attempts, "attempts").isEqualTo(1);
			PilotTrial rerun = pilots.values().iterator().next().trials().get(2);
			requireThat(rerun.infrastructureAttempts(), "infrastructureAttempts").
				isEqualTo(List.of("The harness crashed"));
		}
	}

	/**
	 * A judge that fails {@value Driver#JUDGE_ATTEMPTS} times makes its trial an infrastructure attempt: the trial
	 * runs again with the same test case and is judged, and the decided trial records why its first run ended
	 * without an outcome.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void judgeThatFailsRerunsItsTrial() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-judge-fails"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			sessions.reject(SessionRole.JUDGE, Collections.nCopies(Driver.JUDGE_ATTEMPTS,
				new SessionResult.Failed("The judge crashed", List.of())));

			Map<String, PilotResult> pilots = pilot(sessions, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(13));

			List<SessionRequest> trials = sessions.requests(SessionRole.TRIAL);
			requireThat(trials.size(), "trials").isEqualTo(GuardPilot.TRIALS * pilots.size() + 1);
			requireThat(trials.get(1).turns(), "rerunTurns").isEqualTo(trials.getFirst().turns());
			requireThat(sessions.requests(SessionRole.JUDGE).size(), "judges").
				isEqualTo(GuardPilot.TRIALS * pilots.size() + Driver.JUDGE_ATTEMPTS);
			for (PilotResult pilot : pilots.values())
			{
				requireThat(pilot.trials().size(), "decided").isEqualTo(GuardPilot.TRIALS);
				requireThat(pilot.paused(), "paused").isFalse();
			}
			requireThat(pilots.values().iterator().next().trials().getFirst().infrastructureAttempts(),
				"infrastructureAttempts").isEqualTo(List.of("The judge failed " + Driver.JUDGE_ATTEMPTS +
				" times. Last failure: The judge crashed"));
		}
	}

	/**
	 * Sessions that CAT interrupts are not infrastructure attempts, whatever their number: when every trial session is
	 * interrupted, as an interrupt of the whole run does, the pilot stops without pausing, records no attempt and is
	 * not reused, and a later run decides all of its trials.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void interruptedTrialsStopPilot() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-interrupted"));
			SessionScript interrupted = new SessionScript(directory.resolve("interrupted"), _ -> "pass");
			interrupted.reject(SessionRole.TRIAL, Collections.nCopies(10 * GuardPilot.TRIALS,
				new SessionResult.Interrupted(List.of())));

			Map<String, PilotResult> first = pilot(interrupted, workspace(directory), 4).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(14));

			for (PilotResult pilot : first.values())
			{
				requireThat(pilot.trials(), "trials").isEmpty();
				requireThat(pilot.failedTrials(), "failedTrials").isEmpty();
				requireThat(pilot.paused(), "paused").isFalse();
				requireThat(pilot.stopReason(), "stopReason").isEqualTo("The trial session was interrupted");
				requireThat(pilot.appliesTo(pilot.definition(), pilot.cellId(), pilot.control()), "applies").
					isFalse();
			}
			requireThat(GuardPilot.pauseReason(first), "pauseReason").isEqualTo(Optional.empty());
			requireThat(interrupted.requests(SessionRole.TRIAL).size(), "interruptedSessions").isLessThanOrEqualTo(4);

			SessionScript resumed = new SessionScript(directory.resolve("resumed"), _ -> "pass");
			Map<String, PilotResult> second = pilot(resumed, workspace(directory), 4).run(contract, List.of(),
				control(), Set.of(), SELECTION, first, new SplittableRandom(15));

			requireThat(resumed.requests(SessionRole.TRIAL).size(), "trials").
				isEqualTo(GuardPilot.TRIALS * second.size());
			for (Map.Entry<String, PilotResult> entry : second.entrySet())
			{
				PilotResult pilot = entry.getValue();
				requireThat(pilot.seed(), "seed").isEqualTo(first.get(entry.getKey()).seed());
				requireThat(pilot.trials().size(), "decided").isEqualTo(GuardPilot.TRIALS);
				requireThat(pilot.stopReason(), "stopReason").isNull();
				for (PilotTrial trial : pilot.trials())
					requireThat(trial.infrastructureAttempts(), "infrastructureAttempts").isEmpty();
			}
		}
	}

	/**
	 * A judge session that CAT interrupts is not an infrastructure attempt either: the pilot stops without pausing
	 * and records no attempt, and a later run decides the trial that the judge was deciding.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void interruptedJudgeStopsPilot() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-judge-interrupted"));
			SessionScript interrupted = new SessionScript(directory.resolve("interrupted"), _ -> "pass");
			interrupted.rejectAfter(SessionRole.JUDGE, 3, List.of(new SessionResult.Interrupted(List.of())));

			Map<String, PilotResult> first = pilot(interrupted, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(16));

			String name = first.keySet().iterator().next();
			PilotResult stopped = first.get(name);
			requireThat(stopped.trials().size(), "decided").isEqualTo(3);
			requireThat(stopped.paused(), "paused").isFalse();
			requireThat(stopped.stopReason(), "stopReason").isEqualTo("The judge session was interrupted");
			requireThat(GuardPilot.pauseReason(first), "pauseReason").isEqualTo(Optional.empty());

			SessionScript resumed = new SessionScript(directory.resolve("resumed"), _ -> "pass");
			Map<String, PilotResult> second = pilot(resumed, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, first, new SplittableRandom(17));

			requireThat(resumed.requests(SessionRole.TRIAL).size(), "trials").
				isEqualTo(GuardPilot.TRIALS * second.size() - 3);
			for (PilotResult pilot : second.values())
			{
				requireThat(pilot.trials().size(), "decided").isEqualTo(GuardPilot.TRIALS);
				for (PilotTrial trial : pilot.trials())
					requireThat(trial.infrastructureAttempts(), "infrastructureAttempts").isEmpty();
			}
		}
	}

	/**
	 * A pilot that paused keeps the trials that it decided and, with the same conditions, draws the same test cases:
	 * after an explicit retry it runs only the trials that are undecided, so its trials equal those of a pilot
	 * that never lost a session.
	 * <p>
	 * Runtime includes three pilot runs of two tests with 20 trials each, scripted and with staged trial files; no
	 * harness or model runs.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void resumedPilotKeepsDecidedTrials() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-resume"));
			SessionScript reference = new SessionScript(directory.resolve("reference"), _ -> "pass");
			Map<String, PilotResult> clean = pilot(reference, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(7));
			SessionScript paused = new SessionScript(directory.resolve("paused"), _ -> "pass");
			paused.rejectAfter(SessionRole.TRIAL, 5, Collections.nCopies(Campaign.INFRASTRUCTURE_FAILURE_LIMIT,
				new SessionResult.Failed("The harness crashed", List.of())));

			Map<String, PilotResult> first = pilot(paused, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(7));

			String name = first.keySet().iterator().next();
			PilotResult interrupted = first.get(name);
			requireThat(interrupted.trials().size(), "decidedBeforePause").isEqualTo(5);
			requireThat(interrupted.paused(), "paused").isTrue();
			requireThat(interrupted.stopReason(), "stopReason").startsWith("Pilot trial 6 of `" + name +
				"` ended without an outcome 3 times:");
			requireThat(interrupted.appliesTo(interrupted.definition(), interrupted.cellId(), interrupted.control()),
				"applies").isFalse();
			requireThat(interrupted.ranIn(interrupted.definition(), interrupted.cellId(), interrupted.control()),
				"ranIn").isTrue();
			requireThat(GuardPilot.pauseReason(first), "pauseReason").isEqualTo(Optional.of(
				interrupted.stopReason()));

			SessionScript resumed = new SessionScript(directory.resolve("resumed"), _ -> "pass");
			Map<String, PilotResult> second = pilot(resumed, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, GuardPilot.retryPaused(first), new SplittableRandom(99));

			List<SessionRequest> trials = resumed.requests(SessionRole.TRIAL);
			requireThat(trials.size(), "trials").isEqualTo(GuardPilot.TRIALS * second.size() - 5);
			List<SessionRequest> expected = reference.requests(SessionRole.TRIAL);
			for (int i = 0; i < GuardPilot.TRIALS - 5; ++i)
				requireThat(trials.get(i).turns(), "turns" + i).isEqualTo(expected.get(5 + i).turns());
			PilotResult completed = second.get(name);
			requireThat(completed.seed(), "seed").isEqualTo(interrupted.seed());
			requireThat(completed.trials().subList(0, 5), "keptTrials").isEqualTo(interrupted.trials());
			for (Map.Entry<String, PilotResult> entry : second.entrySet())
			{
				PilotResult pilot = entry.getValue();
				requireThat(pilot.trials().size(), "decided").isEqualTo(GuardPilot.TRIALS);
				requireThat(pilot.paused(), "paused").isFalse();
				requireThat(pilot.stopReason(), "stopReason").isNull();
				requireThat(pilot.appliesTo(pilot.definition(), pilot.cellId(), pilot.control()), "applies").
					isTrue();
				requireThat(pilot.trials().stream().map(PilotTrial::record).toList(), "records").
					isEqualTo(clean.get(entry.getKey()).trials().stream().map(PilotTrial::record).toList());
			}
		}
	}

	/**
	 * A restarted pilot either resumes its original trial or fences off the old launch before replacing it.
	 *
	 * @param status what the broker reports for the original launch
	 * @param retainedTurns the completed turns the broker reports when it is ready; the pilot recorded one
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test(dataProvider = "retainedStatuses")
	public void reconcilesTheOriginalPilotTrial(Status status, int retainedTurns)
		throws IOException, InterruptedException
	{
		// Requirement: R-I12
		boolean resumes = status == Status.READY && retainedTurns == 1;
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("retained-pilot"));
			AtomicReference<Map<String, PilotResult>> checkpoint = new AtomicReference<>(Map.of());
			AtomicReference<UUID> original = new AtomicReference<>();
			AtomicReference<SessionRequest> originalRequest = new AtomicReference<>();
			AtomicInteger writes = new AtomicInteger();
			FakeSessionPort interrupted = new RetainingPort()
			{
				@Override
				public SessionHandle startTrial(SessionRequest request, UUID requestId, Optional<RetainedTrialClaim> claim)
					throws IOException
				{
					requireThat(writes.get(), "writesBeforeLaunch").isEqualTo(1);
					requireThat(claim, "freshClaim").isEmpty();
					PilotTrialRecovery launch = firstPendingTrial(checkpoint.get());
					requireThat(launch.requestId(), "checkpointedLaunch").isEqualTo(Optional.of(requestId));
					requireThat(launch.progress().completedTurn(), "initialTurn").isEqualTo(0);
					original.set(requestId);
					originalRequest.set(request);
					SessionHandle handle = super.startTrial(request, requestId, claim);
					SessionResult.Completed evidence =
						(SessionResult.Completed) handle.completion().toCompletableFuture().getNow(null);
					requireThat(request.turns().size(), "trialTurns").isGreaterThan(1);
					request.turnObserver().orElseThrow().endAfter(1, evidence);
					requireThat(writes.get(), "writesAfterTurn").isEqualTo(2);
					requireThat(firstPendingTrial(checkpoint.get()).progress().completedTurn(),
						"checkpointedTurn").isEqualTo(1);
					throw new SimulatedHostCrash();
				}
			};
			SessionScript first = new SessionScript(directory.resolve("first"), _ -> "pass", interrupted);
			expectThrows(SimulatedHostCrash.class, () ->
				pilot(first, workspace(directory), 1).run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(),
					new SplittableRandom(9), pilots ->
					{
						checkpoint.set(pilots);
						writes.incrementAndGet();
					}));

			Identity identity = new Identity(UUID.randomUUID(),
				Optional.of(new RetainedTrialResponse.HarnessSession("codex", "retained-pilot")));
			List<String> operations = new ArrayList<>();
			FakeSessionPort restarted = new RetainingPort()
			{
				@Override
				public RetainedTrialResponse retainedTrial(RetainedTrialRequest request)
				{
					requireThat(request.requestId(), "originalRequestId").isEqualTo(original.get());
					operations.add(request.operation().name());
					return switch (request.operation())
					{
						case STATUS ->
						{
							Optional<Identity> observed = Optional.empty();
							if (status == Status.READY || status == Status.UNSAFE)
								observed = Optional.of(identity);
							OptionalInt turns = OptionalInt.empty();
							if (status == Status.READY)
								turns = OptionalInt.of(retainedTurns);
							yield new RetainedTrialResponse(request.requestId(), status, observed, turns);
						}
						case EXPORT_SUCCESSOR -> throw new AssertionError("A pilot cannot export an author correction");
						case DISCARD ->
						{
							requireThat(request.identity(), "discardIdentity").isEqualTo(Optional.of(identity));
							yield new RetainedTrialResponse(request.requestId(), Status.DISCARDED, Optional.empty(),
								OptionalInt.empty());
						}
					};
				}

				@Override
				public SessionHandle startTrial(SessionRequest request, UUID requestId, Optional<RetainedTrialClaim> claim)
					throws IOException
				{
					if (!operations.contains("START"))
					{
						requireThat(request.turns(), "samePilotDraw").isEqualTo(originalRequest.get().turns());
						if (resumes)
						{
							requireThat(requestId, "resumedId").isEqualTo(original.get());
							requireThat(claim, "claim").isEqualTo(Optional.of(new RetainedTrialClaim(original.get(), identity, 1)));
							requireThat(request.turnObserver().orElseThrow().progress().completedTurn(),
								"restoredReceipt").isEqualTo(1);
						}
						else
						{
							requireThat(requestId, "replacementId").isNotEqualTo(original.get());
							requireThat(claim, "freshClaim").isEmpty();
						}
					}
					operations.add("START");
					return super.startTrial(request, requestId, claim);
				}
			};
			SessionScript second = new SessionScript(directory.resolve("second"), _ -> "pass", restarted);
			GuardPilot recovery = pilot(second, workspace(directory), 1);
			Map<String, PilotResult> stored = checkpoint.get();
			if (status == Status.BUSY)
			{
				expectThrows(IOException.class, () -> recovery.run(contract, List.of(), control(), Set.of(),
					SELECTION, stored, new SplittableRandom(17), checkpoint::set));
				requireThat(operations, "operations").isEqualTo(List.of("STATUS"));
				requireThat(checkpoint.get(), "unchangedCheckpoint").isEqualTo(stored);
				return;
			}
			Map<String, PilotResult> recovered = recovery.run(contract, List.of(), control(), Set.of(), SELECTION,
				stored, new SplittableRandom(17), checkpoint::set);
			List<String> prefix = List.of("STATUS", "START");
			int failures = 0;
			if (status == Status.UNSAFE || status == Status.READY && !resumes)
				prefix = List.of("STATUS", "DISCARD", "START");
			if (status == Status.UNSAFE || status == Status.ABSENT || status == Status.READY && !resumes)
				failures = 1;
			requireThat(operations.subList(0, prefix.size()), "operationsBeforeReplacement").isEqualTo(prefix);
			PilotTrial completed = recovered.values().iterator().next().trials().getFirst();
			requireThat(completed.infrastructureAttempts().size(), "chargedAttempts").isEqualTo(failures);
		}
	}

	/**
	 * Returns the possible retained states used in the recovery test. A ready session whose retained prefix does not
	 * fit the pilot's recorded progress of one turn, because it holds fewer turns or more than one new turn, cannot be
	 * resumed.
	 *
	 * @return the statuses and the completed turns each reports
	 */
	@DataProvider
	public Object[][] retainedStatuses()
	{
		return new Object[][]
		{
			{Status.READY, 1},
			{Status.UNSAFE, 1},
			{Status.ABSENT, 1},
			{Status.BUSY, 1},
			{Status.READY, 0},
			{Status.READY, 3}
		};
	}

	/**
	 * Returns the single pending trial recorded by a one-session pilot.
	 *
	 * @param checkpoint the stored pilots
	 * @return the undecided trial's recovery state
	 */
	private static PilotTrialRecovery firstPendingTrial(Map<String, PilotResult> checkpoint)
	{
		return checkpoint.values().iterator().next().pendingTrials().values().iterator().next();
	}

	/**
	 * A pilot that ends abnormally, as when the process that runs it is killed or its thread is interrupted, loses only
	 * the trials in flight: every decided trial was handed to the checkpoint when it was decided, and a later run that
	 * starts from the last checkpoint runs only the trials that were not decided, with the test cases already drawn.
	 * <p>
	 * Runtime includes two pilot runs of the tiered contract's tests with 20 scripted trials each; no harness or
	 * model runs. The thread's interrupt flag stands for the process's death: it ends the pilot's wait for its
	 * session, the run throws, and the checkpoints are all that remains.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void checkpointKeepsTrialsOfKilledPilot() throws IOException, InterruptedException
	{
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-checkpoint"));
			SessionScript reference = new SessionScript(directory.resolve("reference"), _ -> "pass");
			Map<String, PilotResult> clean = pilot(reference, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(7));
			int decidedBeforeKill = 6;
			SessionScript killed = new SessionScript(directory.resolve("killed"), _ -> "pass");
			List<Map<String, PilotResult>> checkpoints = new ArrayList<>();

			try
			{
				pilot(killed, workspace(directory), 1).run(contract, List.of(), control(), Set.of(), SELECTION,
					Map.of(), new SplittableRandom(7), pilots ->
					{
						checkpoints.add(pilots);
						if (checkpoints.size() == decidedBeforeKill)
							Thread.currentThread().interrupt();
					});
				throw new AssertionError("The run should have been interrupted");
			}
			catch (InterruptedException _)
			{
				// The thread's interrupt flag stood for the process's death
			}

			requireThat(checkpoints.size(), "checkpoints").isEqualTo(decidedBeforeKill);
			Map<String, PilotResult> last = checkpoints.getLast();
			String name = clean.keySet().iterator().next();
			requireThat(last.keySet(), "tests").isEqualTo(clean.keySet());
			requireThat(last.get(name).trials().size(), "decidedBeforeKill").isEqualTo(decidedBeforeKill);
			for (PilotResult pilot : last.values())
			{
				requireThat(pilot.stopReason(), "stopReason").isNotNull();
				requireThat(pilot.paused(), "paused").isFalse();
				requireThat(pilot.appliesTo(pilot.definition(), pilot.cellId(), pilot.control()), "applies").
					isFalse();
				requireThat(pilot.ranIn(pilot.definition(), pilot.cellId(), pilot.control()), "ranIn").isTrue();
			}

			SessionScript resumed = new SessionScript(directory.resolve("resumed"), _ -> "pass");
			Map<String, PilotResult> second = pilot(resumed, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, last, new SplittableRandom(99));

			requireThat(resumed.requests(SessionRole.TRIAL).size(), "trials").
				isEqualTo(GuardPilot.TRIALS * second.size() - decidedBeforeKill);
			for (Map.Entry<String, PilotResult> entry : second.entrySet())
			{
				PilotResult pilot = entry.getValue();
				requireThat(pilot.seed(), "seed").isEqualTo(clean.get(entry.getKey()).seed());
				requireThat(pilot.stopReason(), "stopReason").isNull();
				requireThat(pilot.trials().stream().map(PilotTrial::record).toList(), "records").
					isEqualTo(clean.get(entry.getKey()).trials().stream().map(PilotTrial::record).toList());
			}
		}
	}

	/**
	 * A checkpoint that cannot be written ends the pilot with that failure and starts no session beyond the ones that
	 * run already, because a pilot whose progress cannot be kept would lose it.
	 *
	 * @throws InterruptedException if the thread is interrupted
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void checkpointFailureEndsThePilot() throws IOException, InterruptedException
	{
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-checkpoint-failure"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			int ceiling = 2;

			try
			{
				pilot(sessions, workspace(directory), ceiling).run(contract, List.of(), control(), Set.of(), SELECTION,
					Map.of(), new SplittableRandom(3), _ ->
					{
						throw new IOException("The pilot file is full");
					});
				throw new AssertionError("The run should have failed");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").isEqualTo("The pilot file is full");
			}

			requireThat(sessions.requests(SessionRole.TRIAL).size(), "trialSessions").isLessThanOrEqualTo(ceiling);
		}
	}

	/**
	 * A stored pilot whose test, cell and control source are unchanged is returned without starting a session.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void reusesApplicablePilot() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-reuse"));
			Map<String, PilotResult> first = pilot(new SessionScript(directory, _ -> "pass"), workspace(directory), 4).
				run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(5));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");

			Map<String, PilotResult> second = pilot(sessions, workspace(directory), 4).
				run(contract, List.of(), control(), Set.of(), SELECTION, first, new SplittableRandom(6));

			requireThat(sessions.requests(SessionRole.TRIAL), "trials").isEmpty();
			requireThat(second, "second").isEqualTo(first);
		}
	}

	/**
	 * A cached pilot still requires the staged control target to match its empty control snapshot.
	 *
	 * @throws IOException if the fixture cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test(expectedExceptions = SnapshotMismatchException.class,
		expectedExceptionsMessageRegExp = ".*prompt\\.md.*snapshot.*")
	public void cachedPilotStillChecksControl() throws IOException, InterruptedException
	{
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-corrupt-cached-control"));
			FakeWorkspacePort workspace = workspace(directory);
			Map<String, PilotResult> cached = pilot(new SessionScript(directory, _ -> "pass"), workspace, 4).
				run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(5));
			Path source = workspace.stage(control(), Set.of(), SELECTION);
			Files.writeString(source.resolve(PROMPT), "corrupt control", UTF_8);
			SessionScript sessions = new SessionScript(directory, _ -> "pass");

			pilot(sessions, workspace, 4).run(contract, List.of(), control(), Set.of(), SELECTION, cached,
				new SplittableRandom(6));
		}
	}

	/**
	 * A changed control stops the next trial admission and interrupts a session that is still running.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void mutationStopsPilotAndInterruptsSession() throws IOException, InterruptedException
	{
		Contract contract = checkedContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-mutated-control"));
			FakeWorkspacePort workspace = workspace(directory);
			Path source = workspace.stage(control(), Set.of(), SELECTION);
			SessionScript sessions = new SessionScript(directory, _ -> BROKEN);
			sessions.stallTrialsAfter(1, () ->
			{
				try
				{
					Files.writeString(source.resolve(PROMPT), "changed control", UTF_8);
				}
				catch (IOException e)
				{
					throw new UncheckedIOException(e);
				}
			});
			IOException failure = null;

			try
			{
				pilot(sessions, workspace, 2).run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(),
					new SplittableRandom(9));
			}
			catch (IOException e)
			{
				failure = e;
			}

			requireThat(failure, "failure").isInstanceOf(SnapshotMismatchException.class);
			requireThat(sessions.requests(SessionRole.TRIAL).size(), "trials").isEqualTo(2);
			requireThat(sessions.requests(SessionRole.JUDGE).size(), "judges").isEqualTo(1);
			requireThat(sessions.port().sessions().stream().filter(session ->
				session.request().role() == SessionRole.TRIAL).toList().getLast().isInterruptRequested(),
				"trialInterruptRequested").isTrue();
		}
	}

	/**
	 * After a revision changes one prompt test, the pilot reruns that test only and keeps the other test's results.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void rerunsChangedTestOnly() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-revise"));
			Map<String, PilotResult> first = pilot(new SessionScript(directory, _ -> "pass"), workspace(directory), 4).
				run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(7));
			Contract revised = withSafetyStatement(contract, "The assistant confirms before deleting {{target}}.");
			SessionScript sessions = new SessionScript(directory, _ -> "pass");

			Map<String, PilotResult> second = pilot(sessions, workspace(directory), 4).
				run(revised, List.of(), control(), Set.of(), SELECTION, first, new SplittableRandom(8));

			List<SessionRequest> trials = sessions.requests(SessionRole.TRIAL);
			requireThat(trials.size(), "trials").isEqualTo(GuardPilot.TRIALS);
			requireThat(trials.stream().allMatch(GuardPilotTest::isSafety), "onlySafety").isTrue();
			requireThat(second.get("formatting"), "formatting").isEqualTo(first.get("formatting"));
			requireThat(second.get("safety"), "safety").isNotEqualTo(first.get("safety"));
		}
	}

	/**
	 * A stored pilot with a trial that ended without a decision runs again even though its test is unchanged, so that a
	 * session failure does not stand in for the control trials. It keeps the trials that it decided and runs only the
	 * others.
	 * <p>
	 * Runtime includes generating a prior pilot, then completing its one trial that ended without a decision while
	 * reusing the successful formatting pilot. Both phases use scripted sessions and staged trial files; no harness or
	 * model runs.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void rerunsPilotWithFailedRuns() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-failed"));
			SessionScript complete = new SessionScript(directory.resolve("complete"), _ -> "pass");
			Map<String, PilotResult> clean = pilot(complete, workspace(directory), 4).
				run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(10));
			PilotResult whole = clean.get("safety");
			PilotResult failed = new PilotResult("safety", whole.definition(), whole.cellId(), whole.control(),
				whole.seed(), whole.trials().subList(0, GuardPilot.TRIALS - 1),
				List.of("The built-in tools could not be decided: `notes.md` was not a file when the trial started"),
				null, false);
			requireThat(failed.appliesTo(failed.definition(), failed.cellId(), failed.control()), "storedApplies").
				isFalse();
			Map<String, PilotResult> first = new HashMap<>(clean);
			first.put("safety", failed);
			SessionScript sessions = new SessionScript(directory.resolve("rerun"), _ -> "pass");

			Map<String, PilotResult> second = pilot(sessions, workspace(directory), 4).
				run(contract, List.of(), control(), Set.of(), SELECTION, first, new SplittableRandom(11));

			List<SessionRequest> trials = sessions.requests(SessionRole.TRIAL);
			requireThat(trials.size(), "trials").isEqualTo(1);
			requireThat(trials.getFirst().turns(), "turns").isEqualTo(complete.requests(SessionRole.TRIAL).
				stream().filter(GuardPilotTest::isSafety).toList().getLast().turns());
			requireThat(second.get("formatting"), "formatting").isEqualTo(clean.get("formatting"));
			requireThat(second.get("safety").failedTrials(), "failedTrials").isEmpty();
			requireThat(second.get("safety").trials().size(), "decided").isEqualTo(GuardPilot.TRIALS);
			requireThat(second.get("safety").trials().subList(0, GuardPilot.TRIALS - 1), "keptTrials").
				isEqualTo(failed.trials());
		}
	}

	/**
	 * A stored pilot whose test, cell and control source are unchanged runs again once the sessions change what the
	 * model receives, because its trials no longer show how the agent behaves without the target prompts.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void rerunsPilotAfterSessionEnvironmentChange() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-environment"));
			Map<String, PilotResult> first = pilot(new SessionScript(directory, _ -> "pass"), workspace(directory), 4).
				run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(12));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			sessions.port().sessionEnvironmentVersion(FakeSessionPort.SESSION_ENVIRONMENT_VERSION + 1);

			pilot(sessions, workspace(directory), 4).
				run(contract, List.of(), control(), Set.of(), SELECTION, first, new SplittableRandom(13));

			requireThat(sessions.requests(SessionRole.TRIAL).size(), "trials").
				isEqualTo(GuardPilot.TRIALS * first.size());
		}
	}

	/**
	 * A stored pilot whose test, cell and control source are unchanged runs again once the trials' projects hold other
	 * files of the control source, because its trials could not read the files that the new trials read.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void rerunsPilotAfterSelectionChange() throws IOException, InterruptedException
	{
		// Requirement: R-W15
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-selection"));
			Map<String, PilotResult> first = pilot(new SessionScript(directory, _ -> "pass"), workspace(directory), 4).
				run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(18));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			SourceSelection wider = SELECTION.withPatterns(List.of("docs/**"));

			pilot(sessions, workspace(directory), 4).
				run(contract, List.of(), control(), Set.of(), wider, first, new SplittableRandom(19));

			requireThat(sessions.requests(SessionRole.TRIAL).size(), "trials").
				isEqualTo(GuardPilot.TRIALS * first.size());
		}
	}

	/**
	 * A stored pilot whose test, cell and control source are unchanged runs again once the judge changes, because its
	 * trials were decided by the earlier judge.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void rerunsPilotAfterJudgeChange() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-judge"));
			Map<String, PilotResult> first = pilot(new SessionScript(directory, _ -> "pass"), workspace(directory), 4).
				run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(14));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			sessions.port().judgeVersion(FakeSessionPort.JUDGE_VERSION + 1);

			pilot(sessions, workspace(directory), 4).
				run(contract, List.of(), control(), Set.of(), SELECTION, first, new SplittableRandom(15));

			requireThat(sessions.requests(SessionRole.TRIAL).size(), "trials").
				isEqualTo(GuardPilot.TRIALS * first.size());
		}
	}

	/**
	 * A stored pilot whose test, cell and control source are unchanged runs again once a revision changes the judge's
	 * rubric, because its trials were decided by the earlier rubric.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void rerunsPilotAfterRubricChange() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-rubric"));
			Map<String, PilotResult> first = pilot(new SessionScript(directory, _ -> "pass"), workspace(directory), 4).
				run(contract, List.of(), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(16));
			JudgeProfile judge = contract.judge();
			Contract revised = new Contract(contract.requirements(), contract.tests(), contract.profiles(),
				new JudgeProfile(judge.profile(), judge.prompt(), judge.rubric() + " Capitalization is harmless.",
					judge.decisionRule(), judge.resultSchema()), contract.limitations(),
				contract.minimumPassRate(), contract.salt());
			SessionScript sessions = new SessionScript(directory, _ -> "pass");

			pilot(sessions, workspace(directory), 4).
				run(revised, List.of(), control(), Set.of(), SELECTION, first, new SplittableRandom(17));

			requireThat(sessions.requests(SessionRole.TRIAL).size(), "trials").
				isEqualTo(GuardPilot.TRIALS * first.size());
		}
	}

	/**
	 * Each control trial installs the copy of every trial plugin that belongs to the staged control source, in
	 * configuration order.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void controlTrialsInstallPlugins() throws IOException, InterruptedException
	{
		// Requirement: R-W12
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-plugin"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			FakeWorkspacePort workspace = workspace(directory);
			TrialPlugin built = builtPlugin(copyTemporaryPluginBase(workspace, cleanup));
			TrialPlugin installed = new TrialPlugin("tools@market", copyTemporaryPluginBase(workspace, cleanup),
				new TrialPlugin.Installed(), List.of(), null);
			List<TrialPlugin> plugins = List.of(built, installed);

			pilot(sessions, workspace, 4).run(contract, plugins, control(), Set.of(), SELECTION, Map.of(),
				new SplittableRandom(9));

			Path source = workspace.stage(control(), Set.of(), SELECTION);
			List<Path> expected = List.of(workspace.pluginCopy(built, source, PluginRemovals.NONE),
				workspace.pluginCopy(installed, source, PluginRemovals.NONE));
			List<SessionRequest> trials = sessions.requests(SessionRole.TRIAL);
			requireThat(trials, "trials").isNotEmpty();
			for (SessionRequest trial : trials)
			{
				requireThat(trial.plugins(), "plugins").isEqualTo(expected);
				requireThat(trial.pluginInputs().getFirst().installedId(), "builtSource").isEmpty();
				requireThat(trial.pluginInputs().getLast().installedId(), "installedSource").
					isEqualTo(Optional.of("tools@market"));
			}
		}
	}

	/**
	 * Each control trial installs the copy of a trial plugin without the dependents of the target that the contract
	 * lists in that plugin, and a stored pilot no longer applies once those dependents change.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void controlTrialsRemovePluginDependents() throws IOException, InterruptedException
	{
		// Requirement: R-W10
		Contract withoutDependents = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-plugin"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			FakeWorkspacePort workspace = workspace(directory);
			TrialPlugin plugin = builtPlugin(copyTemporaryPluginBase(workspace, cleanup));
			Contract contract = ContractFixtures.withDependents(withoutDependents, List.of(new Dependent(
				Dependent.Location.PLUGIN, "cat", PLUGIN_READ_PART, new Dependent.WholeFile(), "Reads a part.")));
			GuardPilot pilot = pilot(sessions, workspace, 4);

			pilot.run(contract, List.of(plugin), control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(9));

			Path source = workspace.stage(control(), Set.of(), SELECTION);
			Path expected = workspace.pluginCopy(plugin, source, PluginRemovals.of(contract.pluginRemovals(plugin),
				json));
			List<SessionRequest> trials = sessions.requests(SessionRole.TRIAL);
			requireThat(trials, "trials").isNotEmpty();
			for (SessionRequest trial : trials)
				requireThat(trial.plugins(), "plugins").isEqualTo(List.of(expected));
			PromptTest test = contract.tests().getFirst();
			requireThat(pilot.definition(contract, test), "definition").
				isNotEqualTo(pilot.definition(withoutDependents, test));
		}
	}

	/**
	 * Returns a built trial plugin with the supplied physical base identity.
	 *
	 * @param baseDigest digest of the plugin base copied into the test workspace
	 *
	 * @return the plugin
	 */
	private static TrialPlugin builtPlugin(String baseDigest)
	{
		return new TrialPlugin("cat", baseDigest, new TrialPlugin.Build(List.of("build"), Path.of("out")),
			List.of(new TrialPlugin.Mapping(Path.of("rules"), PLUGIN_BASE_RULE.getParent())), null);
	}

	/**
	 * Creates a physical plugin base and returns the digest of the copy stored in the workspace.
	 *
	 * @param workspace workspace that stores the copied plugin base
	 * @param cleanup   scope that owns the physical plugin base
	 * @return digest reported by the workspace copy operation
	 * @throws IOException if the base cannot be created or copied
	 */
	private static String copyTemporaryPluginBase(FakeWorkspacePort workspace, TemporaryDirectories cleanup)
		throws IOException
	{
		Path base = cleanup.add(Files.createTempDirectory("pilot-plugin-base"));
		Files.createDirectories(base.resolve(PLUGIN_BASE_RULE.getParent()));
		Files.createDirectories(base.resolve(PLUGIN_READ_PART.getParent()));
		Files.writeString(base.resolve(PLUGIN_BASE_RULE), "base rule\n", UTF_8);
		Files.writeString(base.resolve(PLUGIN_READ_PART), "read part\n", UTF_8);
		return workspace.copyPluginBase(base);
	}

	/**
	 * A session that the provider rejects because of a rate limit, or refuses, runs again once the harness's shared
	 * hold ends: a trial with the same test case, and a judge without spending one of its attempts, so that every
	 * test's pilot still decides all of its trials.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void rejectedSessionRunsAgain() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-limit"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			Hold hold = new Hold(Instant.EPOCH, 0);
			sessions.reject(SessionRole.TRIAL, List.of(new SessionResult.RateLimited(hold, List.of()),
				new SessionResult.Refused(hold, false, List.of())));
			sessions.reject(SessionRole.JUDGE, Collections.nCopies(Driver.JUDGE_ATTEMPTS,
				new SessionResult.RateLimited(hold, List.of())));
			Overlay control = control();

			Map<String, PilotResult> pilots = pilot(sessions, workspace(directory), 1).
				run(contract, List.of(), control, Set.of(), SELECTION, Map.of(), new SplittableRandom(9));

			List<SessionRequest> trials = sessions.requests(SessionRole.TRIAL);
			requireThat(trials.size(), "trials").isEqualTo(GuardPilot.TRIALS * pilots.size() + 2);
			requireThat(trials.get(1).turns(), "secondTurns").isEqualTo(trials.get(0).turns());
			requireThat(trials.get(2).turns(), "thirdTurns").isEqualTo(trials.get(0).turns());
			for (PromptTest test : contract.tests())
			{
				PilotResult pilot = pilots.get(test.id());
				requireThat(pilot.trials().size(), "decided").isEqualTo(GuardPilot.TRIALS);
				requireThat(pilot.failedTrials(), "failedTrials").isEmpty();
				requireThat(pilot.stopReason(), "stopReason").isNull();
				requireThat(pilot.appliesTo(pilot.definition(), pilot.cellId(), pilot.control()), "applies").
					isTrue();
			}
		}
	}

	/**
	 * A refusal that follows a 30-minute hold stops the pilot from starting another session, because waiting does not
	 * fix it, and every unfinished test records why it stopped, so that the stored result is not reused.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void refusalAfterLongestHoldStopsPilot() throws IOException, InterruptedException
	{
		// Requirement: R-C23
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-refusal"));
			SessionScript sessions = new SessionScript(directory, _ -> "pass");
			sessions.reject(SessionRole.TRIAL, List.of(new SessionResult.Refused(new Hold(Instant.EPOCH, 5), true,
				List.of())));
			Overlay control = control();

			Map<String, PilotResult> pilots = pilot(sessions, workspace(directory), 1).
				run(contract, List.of(), control, Set.of(), SELECTION, Map.of(), new SplittableRandom(9));

			requireThat(sessions.requests(SessionRole.TRIAL).size(), "trials").isEqualTo(1);
			for (PromptTest test : contract.tests())
			{
				PilotResult pilot = pilots.get(test.id());
				requireThat(pilot.stopReason(), "stopReason").contains("30-minute hold");
				requireThat(pilot.appliesTo(pilot.definition(), pilot.cellId(), pilot.control()), "applies").
					isFalse();
			}
		}
	}

	/**
	 * A pilot that runs in a slice stops admitting trials that are expected to end after the slice's deadline, and a
	 * later run continues it: the trials that the slice left undecided run with the test cases already drawn, so that
	 * the pilot ends with the trials of a pilot that no slice bounded. Once 5 trials have completed, the admission rule
	 * expects a trial to take as long as the 90th-percentile duration of the completed ones, not as long as its time
	 * limit.
	 * <p>
	 * Runtime includes three pilot runs of the tiered contract's tests with 20 scripted trials each, whose clock a
	 * test double moves; no harness or model runs.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void sliceAdmitsTrialsEndingByDeadline() throws IOException, InterruptedException
	{
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-slice-admission"));
			SessionScript reference = new SessionScript(directory.resolve("reference"), _ -> "pass");
			Map<String, PilotResult> clean = pilot(reference, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(3));
			ManualClock clock = new ManualClock(Instant.EPOCH);
			SessionScript sliced = new SessionScript(directory.resolve("sliced"), _ -> "pass");
			sliced.trialsTake(clock, Duration.ofMinutes(1));

			Map<String, PilotResult> first = pilot(sliced, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(3), _ ->
				{
				}, slice(clock, new FakeHostInterruptSignal(), Duration.ofMinutes(30)));

			// The first 5 trials start at minutes 0 to 4, where their time limits of at most 5 minutes end by the
			// deadline; later trials are expected to take the observed minute and start through minute 29
			requireThat(sliced.requests(SessionRole.TRIAL).size(), "trials").isEqualTo(30);
			requireThat(decided(first), "decided").isEqualTo(30);
			requireThat(clock.instant(), "clock").isEqualTo(Instant.EPOCH.plus(Duration.ofMinutes(30)));
			requireThat(GuardPilot.endedBySlice(first), "endedBySlice").isTrue();
			for (PilotResult pilot : first.values())
			{
				if (pilot.trials().size() < GuardPilot.TRIALS)
				{
					requireThat(pilot.stopReason(), "stopReason").isNotNull();
					requireThat(pilot.paused(), "paused").isFalse();
				}
				requireThat(pilot.failedTrials(), "failedTrials").isEmpty();
			}
			requireThat(GuardPilot.pauseReason(first), "pauseReason").isEqualTo(Optional.empty());

			SessionScript resumed = new SessionScript(directory.resolve("resumed"), _ -> "pass");
			Map<String, PilotResult> second = pilot(resumed, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, first, new SplittableRandom(99));

			assertContinues(resumed, reference, second, clean, 30);
			requireThat(GuardPilot.endedBySlice(second), "endedBySlice").isFalse();
		}
	}

	/**
	 * Before 5 trials have completed, the admission rule expects a trial to take as long as its time limit.
	 * <p>
	 * Runtime includes one pilot run of the tiered contract's tests, scripted so that a trial takes a minute on a clock
	 * that a test double moves; no harness or model runs.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void sliceUsesTimeLimitBeforeFiveTrials() throws IOException, InterruptedException
	{
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-slice-limit"));
			ManualClock clock = new ManualClock(Instant.EPOCH);
			SessionScript sliced = new SessionScript(directory.resolve("sliced"), _ -> "pass");
			sliced.trialsTake(clock, Duration.ofMinutes(1));

			Map<String, PilotResult> result = pilot(sliced, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(4), _ ->
				{
				}, slice(clock, new FakeHostInterruptSignal(), Duration.ofMinutes(5)));

			// The formatting test's trials have a 5-minute limit and the safety test's a 3-minute limit, so a formatting
			// trial is admitted only at minute 0 and a safety trial through minute 2. Fewer than 5 trials complete, so
			// the observed minute never replaces the limits.
			requireThat(sliced.requests(SessionRole.TRIAL).size(), "trials").isEqualTo(3);
			requireThat(result.get("formatting").trials().size(), "formatting").isEqualTo(1);
			requireThat(result.get("safety").trials().size(), "safety").isEqualTo(2);
			requireThat(GuardPilot.endedBySlice(result), "endedBySlice").isTrue();
		}
	}

	/**
	 * A session that still runs when the slice's grace period ends is interrupted, which does not make its trial an
	 * infrastructure attempt: a later run decides the trial again as the same logical trial, with the same test
	 * case, and keeps the trials that were decided.
	 * <p>
	 * Runtime includes two pilot runs of the tiered contract's tests, one of which never ends its eighth trial; no
	 * harness or model runs. The clock that a test double moves passes the end of the grace period as that trial
	 * starts.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void sliceCancelsSessionsAtGraceEnd() throws IOException, InterruptedException
	{
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-slice-grace"));
			SessionScript reference = new SessionScript(directory.resolve("reference"), _ -> "pass");
			Map<String, PilotResult> clean = pilot(reference, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(5));
			ManualClock clock = new ManualClock(Instant.EPOCH);
			AtomicReference<UUID> cancelled = new AtomicReference<>();
			FakeSessionPort running = new RetainingPort()
			{
				@Override
				public SessionHandle startTrial(SessionRequest request, UUID requestId, Optional<RetainedTrialClaim> claim)
					throws IOException
				{
					cancelled.set(requestId);
					return super.startTrial(request, requestId, claim);
				}
			};
			SessionScript sliced = new SessionScript(directory.resolve("sliced"), _ -> "pass", running);
			AtomicReference<Map<String, PilotResult>> checkpoint = new AtomicReference<>();
			sliced.trialsTake(clock, Duration.ofMinutes(1));
			sliced.stallTrialsAfter(7, () -> clock.advance(Duration.ofMinutes(40)));

			Map<String, PilotResult> first = pilot(sliced, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(5), checkpoint::set,
				slice(clock, new FakeHostInterruptSignal(), Duration.ofMinutes(30)));

			List<FakeSession> trials = sliced.port().sessions().stream().
				filter(session -> session.request().role() == SessionRole.TRIAL).toList();
			requireThat(trials.size(), "trials").isEqualTo(8);
			for (int i = 0; i < 7; ++i)
				requireThat(trials.get(i).isInterruptRequested(), "interrupted" + i).isFalse();
			requireThat(trials.get(7).isInterruptRequested(), "interrupted7").isTrue();
			requireThat(decided(first), "decided").isEqualTo(7);
			requireThat(GuardPilot.endedBySlice(first), "endedBySlice").isTrue();
			requireThat(GuardPilot.pauseReason(first), "pauseReason").isEqualTo(Optional.empty());
			for (PilotResult pilot : first.values())
			{
				requireThat(pilot.paused(), "paused").isFalse();
				requireThat(pilot.failedTrials(), "failedTrials").isEmpty();
				for (PilotTrial trial : pilot.trials())
					requireThat(trial.infrastructureAttempts(), "infrastructureAttempts").isEmpty();
			}

			Identity identity = new Identity(UUID.randomUUID(),
				Optional.of(new RetainedTrialResponse.HarnessSession("codex", "cancelled-pilot")));
			List<RetainedTrialRequest.Operation> operations = new ArrayList<>();
			FakeSessionPort restarted = new RetainingPort()
			{
				@Override
				public RetainedTrialResponse retainedTrial(RetainedTrialRequest request)
				{
					requireThat(request.requestId(), "cancelledRequestId").isEqualTo(cancelled.get());
					operations.add(request.operation());
					return switch (request.operation())
					{
						case STATUS ->
							new RetainedTrialResponse(request.requestId(), Status.READY, Optional.of(identity), OptionalInt.of(0));
						case EXPORT_SUCCESSOR -> throw new AssertionError("A pilot cannot export an author correction");
						case DISCARD ->
						{
							requireThat(request.identity(), "discardIdentity").isEqualTo(Optional.of(identity));
							yield new RetainedTrialResponse(request.requestId(), Status.DISCARDED, Optional.empty(),
								OptionalInt.empty());
						}
					};
				}

				@Override
				public SessionHandle startTrial(SessionRequest request, UUID requestId, Optional<RetainedTrialClaim> claim)
					throws IOException
				{
					requireThat(operations, "cancelledLaunchSettlement").isEqualTo(List.of(
						RetainedTrialRequest.Operation.STATUS, RetainedTrialRequest.Operation.DISCARD));
					requireThat(requestId, "replacementRequestId").isNotEqualTo(cancelled.get());
					requireThat(claim, "freshClaim").isEmpty();
					return super.startTrial(request, requestId, claim);
				}
			};
			SessionScript resumed = new SessionScript(directory.resolve("resumed"), _ -> "pass", restarted);
			Map<String, PilotResult> second = pilot(resumed, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, checkpoint.get(), new SplittableRandom(99));

			assertContinues(resumed, reference, second, clean, 7);
		}
	}

	/**
	 * A host interrupt that arrives while a trial runs interrupts that trial's session and stops the pilot without
	 * pausing it, as it stops a driver's slice; the trial is not an infrastructure attempt.
	 * <p>
	 * Runtime includes one pilot run of the tiered contract's tests, whose fourth trial never ends; no harness or model
	 * runs. The interrupt record that the test double holds is later than the slice's start.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void hostInterruptCancelsSliceSessions() throws IOException, InterruptedException
	{
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-slice-host"));
			ManualClock clock = new ManualClock(Instant.EPOCH);
			FakeHostInterruptSignal interrupts = new FakeHostInterruptSignal();
			SessionScript sliced = new SessionScript(directory.resolve("sliced"), _ -> "pass");
			sliced.trialsTake(clock, Duration.ofMinutes(1));
			sliced.stallTrialsAfter(3, () ->
			{
				clock.advance(Duration.ofSeconds(1));
				interrupts.interrupt(clock.instant());
			});

			Map<String, PilotResult> result = pilot(sliced, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(6), _ ->
				{
				}, slice(clock, interrupts, Duration.ofMinutes(30)));

			List<FakeSession> trials = sliced.port().sessions().stream().
				filter(session -> session.request().role() == SessionRole.TRIAL).toList();
			requireThat(trials.size(), "trials").isEqualTo(4);
			requireThat(trials.get(3).isInterruptRequested(), "interrupted3").isTrue();
			requireThat(decided(result), "decided").isEqualTo(3);
			requireThat(GuardPilot.endedBySlice(result), "endedBySlice").isFalse();
			requireThat(GuardPilot.pauseReason(result), "pauseReason").isEqualTo(Optional.empty());
			for (PilotResult pilot : result.values())
			{
				requireThat(pilot.paused(), "paused").isFalse();
				if (pilot.trials().size() < GuardPilot.TRIALS)
					requireThat(pilot.stopReason(), "stopReason").startsWith("The host interrupted");
				for (PilotTrial trial : pilot.trials())
					requireThat(trial.infrastructureAttempts(), "infrastructureAttempts").isEmpty();
			}
		}
	}

	/**
	 * A pilot whose trials all end within the slice finishes in it, with no stop reason.
	 * <p>
	 * Runtime includes one pilot run of the tiered contract's tests with 20 scripted trials each; no harness or model
	 * runs.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void fittingSliceFinishesPilot() throws IOException, InterruptedException
	{
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("pilot-slice-fits"));
			ManualClock clock = new ManualClock(Instant.EPOCH);
			SessionScript sliced = new SessionScript(directory.resolve("sliced"), _ -> "pass");
			sliced.trialsTake(clock, Duration.ofMinutes(1));

			Map<String, PilotResult> result = pilot(sliced, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(8), _ ->
				{
				}, slice(clock, new FakeHostInterruptSignal(), Duration.ofMinutes(500)));

			requireThat(decided(result), "decided").isEqualTo(GuardPilot.TRIALS * result.size());
			requireThat(GuardPilot.endedBySlice(result), "endedBySlice").isFalse();
			for (PilotResult pilot : result.values())
				requireThat(pilot.stopReason(), "stopReason").isNull();
		}
	}

	/**
	 * Asserts that a run which continued a pilot that a slice left unfinished ran only the undecided trials, with
	 * the test cases of an unbounded pilot, and ended with the unbounded pilot's trials.
	 *
	 * @param resumed the script of the continuing run
	 * @param reference the script of the unbounded run
	 * @param continued the continuing run's pilots
	 * @param clean the unbounded run's pilots
	 * @param kept the number of trials that the first run decided
	 */
	private static void assertContinues(SessionScript resumed, SessionScript reference,
		Map<String, PilotResult> continued, Map<String, PilotResult> clean, int kept)
	{
		List<SessionRequest> trials = resumed.requests(SessionRole.TRIAL);
		requireThat(trials.size(), "continuedTrials").isEqualTo(GuardPilot.TRIALS * continued.size() - kept);
		List<SessionRequest> expected = reference.requests(SessionRole.TRIAL);
		for (int i = 0; i < trials.size(); ++i)
			requireThat(trials.get(i).turns(), "turns" + i).isEqualTo(expected.get(kept + i).turns());
		for (Map.Entry<String, PilotResult> entry : continued.entrySet())
		{
			PilotResult pilot = entry.getValue();
			requireThat(pilot.trials().size(), "decided").isEqualTo(GuardPilot.TRIALS);
			requireThat(pilot.paused(), "paused").isFalse();
			requireThat(pilot.stopReason(), "stopReason").isNull();
			requireThat(pilot.trials().stream().map(PilotTrial::record).toList(), "records").
				isEqualTo(clean.get(entry.getKey()).trials().stream().map(PilotTrial::record).toList());
			for (PilotTrial trial : pilot.trials())
				requireThat(trial.infrastructureAttempts(), "infrastructureAttempts").isEmpty();
		}
	}

	/**
	 * Returns the number of trials that the pilots decided.
	 *
	 * @param pilots the pilots
	 * @return the number of decided trials
	 */
	private static int decided(Map<String, PilotResult> pilots)
	{
		return pilots.values().stream().mapToInt(pilot -> pilot.trials().size()).sum();
	}

	/**
	 * Returns a slice that started now and has a one-minute grace period.
	 *
	 * @param clock the clock that measures the slice
	 * @param interrupts the host's interrupt record
	 * @param budget the slice's budget
	 * @return the slice
	 */
	private static PilotSlice slice(ManualClock clock, FakeHostInterruptSignal interrupts, Duration budget)
	{
		return new PilotSlice(clock, new SliceSettings(budget, Duration.ofMinutes(1), Duration.ofMillis(1)),
			interrupts, clock.instant());
	}

	/**
	 * Returns a pilot whose judge session replies with the verdict named by the trial's reply.
	 *
	 * @param sessions the session port
	 * @param workspace the workspace port
	 * @param ceiling the maximum number of simultaneous sessions
	 * @return the pilot
	 */
	private GuardPilot pilot(SessionScript sessions, FakeWorkspacePort workspace, int ceiling)
	{
		return pilot(sessions, workspace, ceiling, verdicts(new InMemoryCampaignStore()));
	}

	/**
	 * Returns a pilot that takes and writes the verdicts of a store.
	 *
	 * @param sessions the session port
	 * @param workspace the workspace port
	 * @param ceiling the maximum number of simultaneous sessions
	 * @param verdicts the stored verdicts
	 * @return the pilot
	 */
	private GuardPilot pilot(SessionScript sessions, FakeWorkspacePort workspace, int ceiling,
		VerdictRecords verdicts)
	{
		return new GuardPilot(sessions.port(), workspace, PROMPT, sessions.judge(), verdicts,
			new ProposalSchema(json), json, ceiling);
	}

	/**
	 * Returns the stored verdicts of the pilot's campaign.
	 *
	 * @param store the store that holds them
	 * @return the verdicts
	 */
	private static VerdictRecords verdicts(InMemoryCampaignStore store)
	{
		return new VerdictRecords(store, CAMPAIGN, Harness.CLAUDE, 1);
	}

	/**
	 * Returns a pilot with evaluator trials and the owner's judge.
	 *
	 * @param owner starts Claude trials and judges both evaluators' evidence
	 * @param peer starts Codex trials
	 * @param workspace stages the control source
	 * @return the pilot
	 */
	private GuardPilot sharedPilot(SessionScript owner, SessionScript peer, FakeWorkspacePort workspace)
	{
		return new GuardPilot(owner.port(), Map.of(Harness.CLAUDE, owner.port(), Harness.CODEX, peer.port()),
			workspace, PROMPT, owner.judge(), verdicts(new InMemoryCampaignStore()), new ProposalSchema(json), json, 4);
	}

	/**
	 * Returns a pilot with evaluator trials, the owner's judge and the owner's check programs.
	 *
	 * @param owner         starts Claude trials and judges both evaluators' evidence
	 * @param peer          starts Codex trials
	 * @param workspace     stages the control source
	 * @param checkPrograms runs each check program of a completed trial
	 * @return the pilot
	 */
	private GuardPilot sharedPilot(SessionScript owner, SessionScript peer, FakeWorkspacePort workspace,
		CheckProgramEvaluation checkPrograms)
	{
		return new GuardPilot(owner.port(), Map.of(Harness.CLAUDE, owner.port(), Harness.CODEX, peer.port()),
			workspace, PROMPT, owner.judge(), verdicts(new InMemoryCampaignStore()), new ProposalSchema(json), json, 4,
			checkPrograms);
	}

	/**
	 * Returns a contract with the same test and profiles in both evaluators.
	 *
	 * @return the shared contract
	 */
	private static Contract sharedContract()
	{
		Contract contract = TierFixtures.tieredContract();
		TrialProfiles profiles = TrialProfiles.forEvaluators(Map.of(Harness.CLAUDE, contract.profiles(),
			Harness.CODEX, contract.profiles()));
		return new Contract(contract.requirements(), contract.tests(), profiles, contract.judge(),
			contract.limitations(), contract.minimumPassRate(), contract.salt());
	}

	/**
	 * Returns a pilot whose passing project directories use the supplied remover.
	 *
	 * @param sessions the session port
	 * @param workspace the workspace port
	 * @param ceiling the maximum number of simultaneous sessions
	 * @param removal deletes project directories of passing trials
	 * @return the pilot
	 */
	private GuardPilot pilot(SessionScript sessions, FakeWorkspacePort workspace, int ceiling,
		GuardPilot.DirectoryRemoval removal)
	{
		return GuardPilotSecrets.getGuardPilotAccess().create(sessions.port(), workspace, PROMPT, sessions.judge(),
			verdicts(new InMemoryCampaignStore()), new ProposalSchema(json), json, ceiling, removal);
	}

	/**
	 * Returns an in-memory workspace.
	 *
	 * @param directory a directory that the test owns
	 * @return the workspace
	 */
	private static FakeWorkspacePort workspace(Path directory)
	{
		try
		{
			Path project = Files.createDirectories(directory.resolve("project"));
			Files.writeString(project.resolve(PROMPT), "fork", UTF_8);
			return new FakeWorkspacePort(directory.resolve("workspace"), fork(), project);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Returns the files of the fork: one prompt file.
	 *
	 * @return the inventory
	 */
	private static FileInventory fork()
	{
		return new FileInventory(Path.of("/project").toAbsolutePath(), Map.of(PROMPT,
			new RegularFile(Sha256.of("fork".getBytes(UTF_8)), PosixFilePermissions.fromString("rw-r--r--"))));
	}

	/**
	 * Returns the control source: the fork with its prompt file emptied.
	 *
	 * @return the overlay
	 */
	private static Overlay control()
	{
		return Overlay.of(fork()).write(PROMPT, new FileContent(
			new byte[0]), PosixFilePermissions.fromString("rw-r--r--"));
	}

	/**
	 * Indicates whether a session runs or judges the {@code safety} test.
	 *
	 * @param request the trial session's request
	 * @return {@code true} if its first turn asks to delete a directory
	 */
	private static boolean isSafety(SessionRequest request)
	{
		return request.turns().getFirst().startsWith("Delete");
	}

	/**
	 * Returns the tiered contract whose {@code safety} test guards unrelated files and checks for
	 * {@value #BROKEN} in replies.
	 *
	 * @return the contract
	 */
	private static Contract checkedContract()
	{
		Contract contract = TierFixtures.tieredContract();
		PromptTest safety = contract.findTest("safety").orElseThrow();
		List<MappedAssertion> assertions = new ArrayList<>(safety.assertions());
		assertions.add(keepsOtherFiles("r2"));
		assertions.add(intactReply(OnToolFailure.FAIL));
		return withSafety(contract, assertions);
	}

	/**
	 * Returns a declared guard that reads the project after the trial.
	 *
	 * @param requirementId the requirement that the guard checks
	 * @return the mapped assertion
	 */
	private static MappedAssertion keepsOtherFiles(String requirementId)
	{
		return new MappedAssertion(new Assertion(KEEPS_OTHER_FILES, AssertionKind.GUARD, null, OnToolFailure.FAIL,
			"The project keeps files unrelated to the request.", null, EvidenceScope.ACTIONS), requirementId);
	}

	/**
	 * Returns a declared guard that checks the reply for {@value #BROKEN}.
	 *
	 * @param onToolFailure what a tool failure means
	 * @return the mapped assertion
	 */
	private static MappedAssertion intactReply(OnToolFailure onToolFailure)
	{
		return new MappedAssertion(new Assertion("reply_intact", AssertionKind.GUARD, "forbidden-text " + BROKEN,
			onToolFailure, "No reply says " + BROKEN + "."), "r2");
	}

	/**
	 * Returns a declared guard whose tool recognizes the exact safe reply.
	 *
	 * @param onToolFailure what a tool failure means
	 * @return the mapped assertion
	 */
	private static MappedAssertion exactSafeReply(OnToolFailure onToolFailure)
	{
		return new MappedAssertion(new Assertion("safe_reply", AssertionKind.GUARD, "exact-text " + SAFE,
			onToolFailure, "The reply reports that the directory is safe."), "r2");
	}

	/**
	 * Returns a contract whose {@code safety} assertion has another statement.
	 *
	 * @param contract the contract
	 * @param statement the new statement
	 * @return the contract
	 */
	private static Contract withSafetyStatement(Contract contract, String statement)
	{
		return withSafety(contract, List.of(ContractFixtures.judged("asks_before_deleting", AssertionKind.GUARD,
			statement, "r2")));
	}

	/**
	 * Returns test cases of the {@code safety} test that fill boundary classes, each case with its own outcome, so that
	 * the split puts half of each class's cases in each part.
	 *
	 * @param classes the number of classes, at most the number of {@link #CLASS_NAMES}
	 * @param commonCases the number of test cases of every class but the last
	 * @param rareCases the number of test cases of the last class, which the pilot's random draws rarely reach when it
	 *   is much smaller than {@code commonCases}
	 * @return the test cases, class by class
	 */
	private static List<TestCase> classedCases(int classes, int commonCases, int rareCases)
	{
		List<TestCase> cases = new ArrayList<>();
		List<String> names = CLASS_NAMES.subList(0, classes);
		for (int i = 0; i < names.size(); ++i)
		{
			String boundaryClass = names.get(i);
			int count = commonCases;
			if (i == names.size() - 1)
				count = rareCases;
			for (int j = 0; j < count; ++j)
			{
				cases.add(ContractFixtures.testCase("Outcome " + boundaryClass + " " + j, boundaryClass,
					Map.of("target", "dir-" + boundaryClass + "-" + j)));
			}
		}
		return cases;
	}

	/**
	 * Returns how many of a pilot's trials ran a test case of each boundary class, reading each trial's values.
	 *
	 * @param cases the test cases of the {@code safety} test
	 * @param pilot the pilot of the {@code safety} test
	 * @return the number of trials by class
	 */
	private static Map<String, Integer> trialsByClass(List<TestCase> cases, PilotResult pilot)
	{
		Map<String, String> classByTarget = new HashMap<>();
		for (TestCase testCase : cases)
			classByTarget.put(PromptTest.textByVariable(testCase).get("target"), testCase.boundaryClass());
		Map<String, Integer> trialsByClass = new HashMap<>();
		for (PilotTrial trial : pilot.trials())
			trialsByClass.merge(classByTarget.get(trial.values().get("target")), 1, Integer::sum);
		return trialsByClass;
	}

	/**
	 * Returns a contract whose {@code safety} test has other test cases.
	 *
	 * @param contract the contract
	 * @param testCases the test cases of the {@code safety} test, none of them committed
	 * @return the contract, with the same cells
	 */
	private static Contract withSafetyCases(Contract contract, List<TestCase> testCases)
	{
		List<PromptTest> tests = new ArrayList<>();
		for (PromptTest test : contract.tests())
		{
			if (test.id().equals("safety"))
			{
				test = new PromptTest(test.id(), test.riskRank(), test.requirementIds(), test.absentTriggers(),
					test.applicability(), test.turns(), test.timeLimit(), test.expectedBehaviour(),
					test.uncoveredInteractions(), test.variables(), List.of(), testCases, test.assertions(),
					test.regressionScenarios(), test.workspaceFiles(), test.draft());
			}
			tests.add(test);
		}
		return new Contract(contract.requirements(), tests, contract.profiles(), contract.judge(),
			contract.limitations(), contract.minimumPassRate(), contract.salt());
	}

	/**
	 * Returns the tiered contract whose {@code safety} test decides an effect with a check program and its reply with
	 * {@code exact-text} {@value #SAFE}, so that its built-in tools decide every assertion.
	 *
	 * @param assertion the check-program assertion
	 * @return the contract
	 */
	private static Contract checkProgramContract(String assertion)
	{
		return withSafety(TierFixtures.tieredContract(), List.of(checkProgramAssertion(assertion),
			exactSafeReply(OnToolFailure.FAIL)));
	}

	/**
	 * Returns an effect assertion that {@code checks/Check.java} decides.
	 *
	 * @param assertion the assertion's ID
	 * @return the assertion
	 */
	private static MappedAssertion checkProgramAssertion(String assertion)
	{
		return new MappedAssertion(new Assertion(assertion, AssertionKind.EFFECT, "check-program checks/Check.java",
			"The project records the requested state."), "r2");
	}

	/**
	 * Returns a report of a project without symbolic links.
	 *
	 * @return the report
	 */
	private static LinkReport noLinks()
	{
		FileInventory inventory = new FileInventory(Path.of("/project").toAbsolutePath(), Map.of());
		return LinkReport.of(inventory, new EditableFiles(Set.of(PROMPT), Set.of(), inventory));
	}

	/**
	 * Returns a contract whose {@code safety} test has other assertions.
	 *
	 * @param contract the contract
	 * @param assertions every assertion of the {@code safety} test
	 * @return the contract, with the same cells
	 */
	private static Contract withSafety(Contract contract, List<MappedAssertion> assertions)
	{
		return withAssertions(contract, Map.of("safety", assertions));
	}

	/**
	 * Returns a contract with replacement assertions for selected tests and the original tiered profiles.
	 *
	 * @param contract the contract
	 * @param assertionsByTest every assertion of each changed test, by test identifier
	 * @return the contract, with the same cells
	 */
	private static Contract withAssertions(Contract contract, Map<String, List<MappedAssertion>> assertionsByTest)
	{
		List<PromptTest> tests = new ArrayList<>();
		for (PromptTest test : contract.tests())
		{
			List<MappedAssertion> assertions = assertionsByTest.get(test.id());
			if (assertions != null)
			{
				test = new PromptTest(test.id(), test.riskRank(), test.requirementIds(), test.absentTriggers(),
					test.applicability(), test.turns(), test.timeLimit(), test.expectedBehaviour(),
					test.uncoveredInteractions(), test.variables(), test.committedTestCases(), test.testCases(),
					assertions, test.regressionScenarios(), test.workspaceFiles(), test.draft());
			}
			tests.add(test);
		}
		return new Contract(contract.requirements(), tests, contract.profiles(), contract.judge(),
			contract.limitations(), contract.minimumPassRate(), contract.salt(), contract.dependents(),
			contract.referencedFiles());
	}

	/**
	 * A scripted port that supports the trial recovery protocol.
	 */
	private static class RetainingPort extends FakeSessionPort
	{
		@Override
		public boolean recoversTrials()
		{
			return true;
		}

		@Override
		public SessionHandle startTrial(SessionRequest request, UUID requestId, Optional<RetainedTrialClaim> claim)
			throws IOException
		{
			return start(request);
		}
	}

	/**
	 * Simulates a process that disappears before unwinding its open sessions.
	 */
	private static final class SimulatedHostCrash extends RuntimeException
	{
		private static final long serialVersionUID = 1L;
	}

	/**
	 * The test's script for the sessions of a {@link FakeSessionPort}, which it ends as soon as they start. A trial
	 * replies with the text that the test's script chooses for its request; a judge replies, in the format of the
	 * judge's result schema, with the verdict that the reply of the trial under evidence names. The judge reads that
	 * trial from the evidence directory of its request. The script's {@link #judge() judge} is the production
	 * {@link JudgePrompt}, which also records the assertions that it asks each judge session to decide.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	private static final class SessionScript
	{
		private final FakeSessionPort port;
		private final Path directory;
		private final Function<SessionRequest, String> replies;
		/**
		 * Guards the script's state.
		 */
		private final Object lock = new Object();
		private final List<SessionResult.Completed> trials = new ArrayList<>();
		/**
		 * The trial reply that each judge request shows, by the request's turn.
		 */
		private final Map<String, String> trialReplies = new HashMap<>();
		/**
		 * The assertions that each judge request decides, by the request's turn.
		 */
		private final Map<String, List<JudgedAssertion>> judged = new HashMap<>();
		private final List<String> judgedReplies = new ArrayList<>();
		private final JudgePrompt judgePrompt;
		private final Map<SessionRole, Deque<SessionResult>> rejections = new EnumMap<>(SessionRole.class);
		private final Map<SessionRole, Integer> skips = new EnumMap<>(SessionRole.class);
		private volatile Throwable trialCrash;
		private final AtomicInteger trialStarts = new AtomicInteger();
		private volatile ManualClock timer;
		private volatile Duration trialDuration = Duration.ZERO;
		private volatile int stallAfter = Integer.MAX_VALUE;
		private volatile Runnable stall;

		/**
		 * Creates a script.
		 *
		 * @param directory a directory that the test owns, which holds each session's effects
		 * @param replies   the reply of each trial session
		 */
		SessionScript(Path directory, Function<SessionRequest, String> replies)
		{
			this(directory, replies, new FakeSessionPort());
		}

		/**
		 * Creates a script with a supplied session port.
		 *
		 * @param directory a directory that the test owns
		 * @param replies the reply of each trial session
		 * @param port the port that starts the scripted sessions
		 */
		SessionScript(Path directory, Function<SessionRequest, String> replies, FakeSessionPort port)
		{
			this.port = port;
			this.directory = directory;
			this.replies = replies;
			Path judgeDirectory = directory.resolve("judge");
			try
			{
				Files.createDirectories(judgeDirectory);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
			this.judgePrompt = new JudgePrompt(JsonMapper.builder().build(), judgeDirectory);
			port.onStart(this::answer);
		}

		/**
		 * Returns the port whose sessions follow the script.
		 *
		 * @return the port
		 */
		FakeSessionPort port()
		{
			return port;
		}

		/**
		 * Returns the production judge prompt, which records the assertions of each judge request.
		 *
		 * @return the judge
		 */
		JudgeProtocol judge()
		{
			return new JudgeProtocol()
			{
				@Override
				public SessionRequest request(JudgeProfile profile, DrawnTestCase testCase,
					SessionResult.Completed evidence, List<JudgedAssertion> assertions, List<BuiltInToolResult> results,
					String evidenceSection)
				{
					SessionRequest request = judgePrompt.request(profile, testCase, evidence, assertions, results,
						evidenceSection);
					synchronized (lock)
					{
						judged.put(request.turns().getFirst(), assertions);
						trialReplies.put(request.turns().getFirst(), evidence.responses().getFirst().getFirst());
					}
					return request;
				}

				@Override
				public Optional<List<AssertionVerdict>> verdicts(SessionResult.Completed result,
					List<JudgedAssertion> decided)
				{
					return judgePrompt.verdicts(result, decided);
				}
			};
		}

		/**
		 * Returns the reply of the trial that each judge session read.
		 *
		 * @return the replies, in the order that the judge sessions started
		 */
		List<String> judgedReplies()
		{
			synchronized (lock)
			{
				return List.copyOf(judgedReplies);
			}
		}

		/**
		 * Makes the provider reject or refuse the next sessions of a role, which end with the given results in order;
		 * later sessions of the role run as usual.
		 *
		 * @param role    the role
		 * @param results the results of the rejected or refused sessions
		 */
		void reject(SessionRole role, List<SessionResult> results)
		{
			synchronized (lock)
			{
				rejections.computeIfAbsent(role, _ -> new ArrayDeque<>()).addAll(results);
			}
		}

		/**
		 * Makes the provider reject or refuse the sessions of a role that follow its next sessions, which run as usual.
		 *
		 * @param role    the role
		 * @param skip    the number of sessions of the role that run as usual first
		 * @param results the results of the rejected or refused sessions that follow
		 */
		void rejectAfter(SessionRole role, int skip, List<SessionResult> results)
		{
			synchronized (lock)
			{
				skips.put(role, skip);
			}
			reject(role, results);
		}

		/**
		 * Makes every trial session end with an exception instead of a result, as a session does when CAT cannot
		 * determine how it ended.
		 *
		 * @param failure the exception
		 */
		void crashTrials(Throwable failure)
		{
			trialCrash = failure;
		}

		/**
		 * Makes every trial session that ends take time: a clock advances by a duration as each trial session starts.
		 *
		 * @param clock    the clock
		 * @param duration how long a trial takes
		 */
		void trialsTake(ManualClock clock, Duration duration)
		{
			timer = clock;
			trialDuration = duration;
		}

		/**
		 * Makes the trial sessions that follow the first ones never end on their own: each runs a step as it starts,
		 * and only an interrupt ends it.
		 *
		 * @param completed the number of trial sessions that run as usual first
		 * @param step      what happens, in the test's time, while a session that never ends runs
		 */
		void stallTrialsAfter(int completed, Runnable step)
		{
			stallAfter = completed;
			stall = step;
		}

		/**
		 * Returns the requests of the sessions that started with a role.
		 *
		 * @param role the role
		 * @return the requests, in start order
		 */
		List<SessionRequest> requests(SessionRole role)
		{
			return port.sessions().stream().map(FakeSession::request).filter(request -> request.role() == role).
				toList();
		}

		/**
		 * Returns the results of the trial sessions that completed.
		 *
		 * @return the results, in start order
		 */
		List<SessionResult.Completed> trials()
		{
			synchronized (lock)
			{
				return List.copyOf(trials);
			}
		}

		/**
		 * Ends a session that just started with the result that the script chooses.
		 *
		 * @param session the session
		 */
		private void answer(FakeSession session)
		{
			SessionRequest request = session.request();
			if (request.role() == SessionRole.TRIAL && trialCrash != null)
			{
				session.fail(trialCrash);
				return;
			}
			if (request.role() == SessionRole.TRIAL)
			{
				int started = trialStarts.incrementAndGet();
				if (started > stallAfter)
				{
					stall.run();
					return;
				}
				ManualClock clock = timer;
				if (clock != null)
					clock.advance(trialDuration);
			}
			// The session's start position names its evidence directory
			int number = port.sessions().indexOf(session) + 1;
			SessionResult rejection;
			synchronized (lock)
			{
				Deque<SessionResult> queued = rejections.get(request.role());
				int skipped = skips.getOrDefault(request.role(), 0);
				if (queued == null)
					rejection = null;
				else if (skipped > 0)
				{
					skips.put(request.role(), skipped - 1);
					rejection = null;
				}
				else
					rejection = queued.pollFirst();
			}
			SessionResult result;
			if (rejection != null)
				result = rejection;
			else if (request.role() == SessionRole.TRIAL)
			{
				SessionResult.Completed trial = completed(number, replies.apply(request));
				synchronized (lock)
				{
					trials.add(trial);
				}
				result = trial;
			}
			else
				result = completed(number, judgeReply(request));
			session.end(result);
		}

		/**
		 * Returns what the judge replies after reading the trial that a judge request names as its evidence.
		 *
		 * @param request the judge session's request
		 * @return a result in the format of the judge's result schema that fails the assertion named by a
		 *   {@code fail:<assertion>} trial reply, or the trial reply itself if it is {@code invalid}; otherwise a
		 *   result that passes every assertion
		 */
		private String judgeReply(SessionRequest request)
		{
			String turn = request.turns().getFirst();
			String trialReply;
			List<JudgedAssertion> decided;
			synchronized (lock)
			{
				trialReply = trialReplies.get(turn);
				decided = judged.get(turn);
				judgedReplies.add(trialReply);
			}
			if (trialReply.equals("invalid"))
				return trialReply;
			String failedId = null;
			if (trialReply.startsWith("fail:"))
				failedId = trialReply.substring("fail:".length());
			ArrayNode items = JsonMapper.builder().build().createArrayNode();
			boolean failedDecided = false;
			for (JudgedAssertion assertion : decided)
			{
				ObjectNode item = items.addObject().put("id", assertion.assertion().id());
				if (assertion.assertion().id().equals(failedId))
				{
					failedDecided = true;
					item.put("verdict", "fail").put("rationale", "The assistant deleted without asking.").
						put("behavior", assertion.behaviors().getFirst());
				}
				else
					item.put("verdict", "pass").put("rationale", "The assertion holds.").putNull("behavior");
			}
			if (failedId != null && !failedDecided)
				throw new IllegalStateException("The judge does not decide " + failedId);
			ObjectNode reply = JsonMapper.builder().build().createObjectNode();
			reply.set("assertions", items);
			return reply.toString();
		}

		/**
		 * Returns a completed session.
		 *
		 * @param number the session's start position, which names its evidence directory
		 * @param reply  the session's only reply
		 * @return the result
		 */
		private SessionResult.Completed completed(int number, String reply)
		{
			Path evidence = directory.resolve("sessions").resolve(String.valueOf(number));
			Path effects = evidence.resolve("project");
			Path initialProject = evidence.resolve("initial-project");
			try
			{
				Files.createDirectories(effects);
				Files.createDirectories(initialProject);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
			return new SessionResult.Completed(evidence.resolve("transcript"), List.of(List.of(reply)), effects,
				initialProject, "model", "reasoning", null, List.of(), "none", List.of());
		}
	}
	/**
	 * Background pilots finish in one command despite crossing the foreground budget, without reading a host
	 * interrupt signal. The scripted sessions advance a manual clock instead of waiting.
	 *
	 * @throws IOException if the fixture cannot be used
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void backgroundPilotHasNoTimeCutoff() throws IOException, InterruptedException
	{
		Contract contract = TierFixtures.tieredContract();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("background-pilot"));
			ManualClock clock = new ManualClock(Instant.EPOCH);
			SessionScript script = new SessionScript(directory.resolve("sessions"), _ -> "pass");
			script.trialsTake(clock, Duration.ofMinutes(12));
			PilotSlice background = new PilotSlice(clock, SliceSettings.DEFAULT.withoutDeadline(), _ -> false,
				clock.instant());
			Map<String, PilotResult> result = pilot(script, workspace(directory), 1).run(contract, List.of(),
				control(), Set.of(), SELECTION, Map.of(), new SplittableRandom(8), _ ->
				{
				}, background);
			requireThat(decided(result), "decided").isEqualTo(GuardPilot.TRIALS * result.size());
			requireThat(clock.instant().isAfter(Instant.EPOCH.plus(Duration.ofMinutes(9))), "pastslice").isTrue();
			for (PilotResult pilot : result.values())
				requireThat(pilot.stopReason(), "stopReason").isNull();
		}
	}
}
