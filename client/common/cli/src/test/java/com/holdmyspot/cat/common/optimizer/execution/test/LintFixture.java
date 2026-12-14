package com.holdmyspot.cat.common.optimizer.execution.test;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.contract.test.TierFixtures;
import com.holdmyspot.cat.common.optimizer.execution.LintResult;
import com.holdmyspot.cat.common.optimizer.execution.LintSources;
import com.holdmyspot.cat.common.optimizer.execution.LintTrials;
import com.holdmyspot.cat.common.optimizer.execution.VerdictRecords;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.RegularFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SourceSelection;
import com.holdmyspot.cat.common.optimizer.port.test.FakeWorkspacePort;
import com.holdmyspot.cat.common.optimizer.store.test.InMemoryCampaignStore;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the tests of lint trials share: a fork whose only file is the target prompt, its incumbent and control sources,
 * and runners whose sessions follow a {@link SessionScript}.
 */
final class LintFixture
{
	/**
	 * The target prompt file.
	 */
	static final Path PROMPT = Path.of("prompt.md");
	/**
	 * The content of the target prompt file in the incumbent.
	 */
	static final String INCUMBENT_PROMPT = "fork";
	/**
	 * The identifier of the campaign whose verdicts lint takes and writes.
	 */
	static final String CAMPAIGN = "lint-campaign";
	/**
	 * The files that the staged sources hold.
	 */
	private static final SourceSelection SELECTION = new SourceSelection(Set.of(PROMPT), Set.of(), List.of());
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Prevents instantiation.
	 */
	private LintFixture()
	{
	}

	/**
	 * Returns an in-memory workspace whose project holds the incumbent's target prompt file.
	 *
	 * @param directory a directory that the test owns
	 * @return the workspace
	 */
	static FakeWorkspacePort workspace(Path directory)
	{
		try
		{
			Path project = Files.createDirectories(directory.resolve("project"));
			Files.writeString(project.resolve(PROMPT), INCUMBENT_PROMPT, UTF_8);
			return new FakeWorkspacePort(directory.resolve("workspace"), fork(), project);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Returns the sources of lint trials that start in a harness, without trial plugins.
	 *
	 * @param starting the harness that the campaign starts in
	 * @return the sources
	 */
	static LintSources sources(Harness starting)
	{
		return sources(starting, Set.of());
	}

	/**
	 * Returns the sources of lint trials that start in a harness, without trial plugins, whose staged sources leave
	 * out some paths.
	 *
	 * @param starting the harness that the campaign starts in
	 * @param excluded the project-relative paths that the staged sources leave out
	 * @return the sources
	 */
	static LintSources sources(Harness starting, Set<Path> excluded)
	{
		Overlay control = Overlay.of(fork()).write(PROMPT, new FileContent(new byte[0]),
			PosixFilePermissions.fromString("rw-r--r--"));
		return new LintSources(starting, Map.of(Harness.CLAUDE, List.of(), Harness.CODEX, List.of()), Overlay.of(fork()),
			control, excluded, SELECTION);
	}

	/**
	 * Returns a runner whose trials and evaluators follow one script.
	 *
	 * @param script    the script
	 * @param workspace the workspace
	 * @param ceiling   the most sessions that run at a time
	 * @param store     the store that holds the campaign's verdicts
	 * @return the runner
	 */
	static LintTrials lint(SessionScript script, FakeWorkspacePort workspace, int ceiling, InMemoryCampaignStore store)
	{
		return lint(script, Map.of(), workspace, ceiling, store);
	}

	/**
	 * Returns a runner whose evaluators follow a script and whose harnesses start trials on their own ports.
	 *
	 * @param evaluators     the script of the evaluators
	 * @param harnesses the port of each harness
	 * @param workspace  the workspace
	 * @param ceiling    the most sessions that run at a time
	 * @param store      the store that holds the campaign's verdicts
	 * @return the runner
	 */
	static LintTrials lint(SessionScript evaluators, Map<Harness, SessionPort> harnesses, FakeWorkspacePort workspace,
		int ceiling, InMemoryCampaignStore store)
	{
		TrialProfile frozen = ContractFixtures.evaluator().profile();
		return lint(evaluators, new AssertionEvaluatorTierResolution(AssertionEvaluatorTiers.XHIGH_AGENT, frozen.model(),
			frozen.effort()), harnesses, workspace, ceiling, store);
	}

	/**
	 * Returns a runner whose evaluators follow a script and decide under an xhigh-tier evaluator that the owner
	 * resolves.
	 *
	 * @param evaluators the script of the evaluators
	 * @param xhigh      the owner's xhigh-tier evaluator
	 * @param harnesses  the port of each harness
	 * @param workspace  the workspace
	 * @param ceiling    the most sessions that run at a time
	 * @param store      the store that holds the campaign's verdicts
	 * @return the runner
	 */
	static LintTrials lint(SessionScript evaluators, AssertionEvaluatorTierResolution xhigh,
		Map<Harness, SessionPort> harnesses, FakeWorkspacePort workspace, int ceiling, InMemoryCampaignStore store)
	{
		return new LintTrials(evaluators.port(), xhigh, harnesses, workspace, PROMPT, evaluators.evaluator(),
			new VerdictRecords(store, CAMPAIGN, Harness.CLAUDE, 1), JSON, ceiling);
	}

	/**
	 * Returns the tiered contract with the same profiles in Claude and Codex.
	 *
	 * @return the contract
	 */
	static Contract sharedContract()
	{
		Contract contract = TierFixtures.tieredContract();
		TrialProfiles profiles = TrialProfiles.forHarnesses(Map.of(Harness.CLAUDE, contract.profiles(),
			Harness.CODEX, contract.profiles()));
		return new Contract(contract.requirements(), contract.tests(), profiles, contract.evaluator(),
			contract.limitations(), contract.minimumPassRate(), contract.salt());
	}

	/**
	 * Returns the tests to lint, none of which a new held-out set added test cases to.
	 *
	 * @param testIds the tests
	 * @return each test with no added test cases
	 */
	static Map<String, Set<TestCase>> tests(String... testIds)
	{
		Map<String, Set<TestCase>> tests = new LinkedHashMap<>();
		for (String testId : testIds)
			tests.put(testId, Set.of());
		return tests;
	}

	/**
	 * Indicates whether a trial ran on the control source.
	 *
	 * @param request the trial's request
	 * @return {@code true} if its target prompt file is empty
	 */
	static boolean isControl(SessionRequest request)
	{
		try
		{
			return Files.readString(request.source().resolve(PROMPT), UTF_8).isEmpty();
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Returns the test case of each trial that ended, by position.
	 *
	 * @param result a test's lint trials
	 * @return the test cases
	 */
	static Map<Integer, TestCase> testCases(LintResult result)
	{
		Map<Integer, TestCase> testCases = new LinkedHashMap<>();
		result.trials().forEach(trial -> testCases.put(trial.position(), trial.testCase()));
		return testCases;
	}

	/**
	 * Returns a test with other assertions.
	 *
	 * @param test       the test
	 * @param assertions every assertion of the test
	 * @return the test
	 */
	static PromptTest withAssertions(PromptTest test, List<MappedAssertion> assertions)
	{
		return new PromptTest(test.id(), test.riskRank(), test.requirementIds(), test.absentTriggers(),
			test.applicability(), test.turns(), test.timeLimit(), test.expectedBehaviour(), test.uncoveredInteractions(),
			test.variables(), test.committedTestCases(), test.testCases(), assertions, test.regressionScenarios(),
			test.workspaceFiles(), test.draft());
	}

	/**
	 * Returns a test with other variables, test cases and workspace files.
	 *
	 * @param test           the test
	 * @param variables      every variable of the test
	 * @param testCases      every test case of the test, none of them committed
	 * @param workspaceFiles every workspace file of the test
	 * @return the test
	 */
	static PromptTest withCases(PromptTest test, List<VariableDeclaration> variables, List<TestCase> testCases,
		List<WorkspaceFile> workspaceFiles)
	{
		return new PromptTest(test.id(), test.riskRank(), test.requirementIds(), test.absentTriggers(),
			test.applicability(), test.turns(), test.timeLimit(), test.expectedBehaviour(), test.uncoveredInteractions(),
			variables, List.of(), testCases, test.assertions(), test.regressionScenarios(), workspaceFiles, test.draft());
	}

	/**
	 * Returns a contract with a changed test.
	 *
	 * @param contract the contract
	 * @param test     the changed test, which replaces the contract's test of the same identifier
	 * @return the contract, with the same cells
	 */
	static Contract withTest(Contract contract, PromptTest test)
	{
		List<PromptTest> tests = contract.tests().stream().map(existing ->
		{
			if (existing.id().equals(test.id()))
				return test;
			return existing;
		}).toList();
		return new Contract(contract.requirements(), tests, contract.profiles(), contract.evaluator(),
			contract.limitations(), contract.minimumPassRate(), contract.salt(), contract.dependents(),
			contract.referencedFiles());
	}

	/**
	 * Returns the files of the fork: one prompt file.
	 *
	 * @return the inventory
	 */
	private static FileInventory fork()
	{
		return new FileInventory(Path.of("/project").toAbsolutePath(), Map.of(PROMPT,
			new RegularFile(Sha256.of(INCUMBENT_PROMPT.getBytes(UTF_8)), PosixFilePermissions.fromString("rw-r--r--"))));
	}
}
