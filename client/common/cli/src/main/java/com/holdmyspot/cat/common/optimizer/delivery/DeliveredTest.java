package com.holdmyspot.cat.common.optimizer.delivery;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.contract.AddedTestCase;
import com.holdmyspot.cat.common.optimizer.contract.AddedTestCases;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest.Draft;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations.Location;
import com.holdmyspot.cat.common.optimizer.contract.Scenario;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioParser;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import com.holdmyspot.cat.common.optimizer.lint.LintRecord;
import com.holdmyspot.cat.common.optimizer.lint.LintRecordFile;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A confirmed prompt test that delivery writes as a regression scenario.
 *
 * @param id             the prompt test's identifier
 * @param location       the prompt test's directory, relative to the project, and whether delivery creates it
 * @param scenario       the prompt test's scenario
 * @param designGoals    what a compliant response does, which a created scenario states as its design goals
 * @param testCases      every test case of the campaign for the prompt test, each once
 * @param workspaceFiles the files that the prompt test writes into each trial's workspace, as the contract author wrote
 *                       them; for a prompt test with a draft directory, each names its file there, which is also its
 *                       path relative to the project
 * @param draft          the test's draft with its scenario, copied workspace links and example files, or empty for a
 *                       prompt test that the contract author wrote into the proposal itself
 * @param lintRecord     the record of what the test held when it passed lint, which delivery writes as
 *                       {@value LintRecordFile#NAME} beside the scenario, or empty if the test did not pass lint, in
 *                       which case delivery removes a recorded file
 * @param calibration    the tuned-assertion cache of each evaluated assertion of the test that evaluator selection ran
 *                       for, by assertion identifier, which delivery writes as {@value TunedAssertionCacheFiles#FOLDER}
 *                       beside the scenario and which replaces every recorded cache of the test, or empty if evaluator
 *                       selection did not run for the test, in which case delivery leaves the recorded caches alone
 */
public record DeliveredTest(String id, Location location, Scenario scenario, String designGoals,
	List<TestCase> testCases, List<WorkspaceFile> workspaceFiles, Optional<Draft> draft,
	Optional<LintRecord> lintRecord, Optional<Map<String, TunedAssertionCache>> calibration)
{
	/**
	 * Creates a delivered test that the contract author wrote into the proposal itself.
	 *
	 * @param id             the prompt test's identifier
	 * @param location       the prompt test's directory, relative to the project, and whether delivery creates it
	 * @param scenario       the prompt test's scenario
	 * @param designGoals    what a compliant response does, which a created scenario states as its design goals
	 * @param testCases      every test case of the campaign for the prompt test, each once
	 * @param workspaceFiles the files that the prompt test writes into each trial's workspace
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code id} is blank, {@code designGoals} is blank or {@code testCases} is
	 *                                  empty
	 */
	public DeliveredTest(String id, Location location, Scenario scenario, String designGoals,
		List<TestCase> testCases, List<WorkspaceFile> workspaceFiles)
	{
		this(id, location, scenario, designGoals, testCases, workspaceFiles, Optional.empty());
	}

	/**
	 * Creates a delivered test that did not pass lint.
	 *
	 * @param id             the prompt test's identifier
	 * @param location       the prompt test's directory, relative to the project, and whether delivery creates it
	 * @param scenario       the prompt test's scenario
	 * @param designGoals    what a compliant response does, which a created scenario states as its design goals
	 * @param testCases      every test case of the campaign for the prompt test, each once
	 * @param workspaceFiles the files that the prompt test writes into each trial's workspace; for a prompt test with a
	 *                       draft directory, each names its file there
	 * @param draft          the test's draft with its scenario, copied workspace links and example files, or empty for a
	 *                       prompt test that the contract author wrote into the proposal itself
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code id} is blank, {@code designGoals} is blank, {@code testCases} is
	 *                                  empty, or the draft directory differs from the delivery location
	 */
	public DeliveredTest(String id, Location location, Scenario scenario, String designGoals,
		List<TestCase> testCases, List<WorkspaceFile> workspaceFiles, Optional<Draft> draft)
	{
		this(id, location, scenario, designGoals, testCases, workspaceFiles, draft, Optional.empty());
	}

	/**
	 * Creates a delivered test that evaluator selection did not run for.
	 *
	 * @param id             the prompt test's identifier
	 * @param location       the prompt test's directory, relative to the project, and whether delivery creates it
	 * @param scenario       the prompt test's scenario
	 * @param designGoals    what a compliant response does, which a created scenario states as its design goals
	 * @param testCases      every test case of the campaign for the prompt test, each once
	 * @param workspaceFiles the files that the prompt test writes into each trial's workspace; for a prompt test with a
	 *                       draft directory, each names its file there
	 * @param draft          the test's draft with its scenario, copied workspace links and example files, or empty for a
	 *                       prompt test that the contract author wrote into the proposal itself
	 * @param lintRecord     the record of what the test held when it passed lint, or empty if it did not pass lint
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code id} is blank, {@code designGoals} is blank, {@code testCases} is
	 *                                  empty, or the draft directory differs from the delivery location
	 */
	public DeliveredTest(String id, Location location, Scenario scenario, String designGoals,
		List<TestCase> testCases, List<WorkspaceFile> workspaceFiles, Optional<Draft> draft,
		Optional<LintRecord> lintRecord)
	{
		this(id, location, scenario, designGoals, testCases, workspaceFiles, draft, lintRecord, Optional.empty());
	}

	/**
	 * Creates a delivered test.
	 *
	 * @param id             the prompt test's identifier
	 * @param location       the prompt test's directory, relative to the project, and whether delivery creates it
	 * @param scenario       the prompt test's scenario
	 * @param designGoals    what a compliant response does, which a created scenario states as its design goals
	 * @param testCases      every test case of the campaign for the prompt test, each once
	 * @param workspaceFiles the files that the prompt test writes into each trial's workspace; for a prompt test with a
	 *                       draft directory, each names its file there
	 * @param draft          the test's draft with its scenario, copied workspace links and example files, or empty for a
	 *                       prompt test that the contract author wrote into the proposal itself
	 * @param lintRecord     the record of what the test held when it passed lint, or empty if it did not pass lint
	 * @param calibration    the tuned-assertion cache of each assertion that evaluator selection ran for, or empty if it
	 *                       did not run for the test
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code id} is blank, {@code designGoals} is blank, {@code testCases} is
	 *                                  empty, the draft directory differs from the delivery location, or a cache is
	 *                                  held under another assertion's identifier
	 */
	public DeliveredTest
	{
		requireThat(id, "id").isNotBlank();
		requireThat(location, "location").isNotNull();
		requireThat(scenario, "scenario").isNotNull();
		requireThat(designGoals, "designGoals").isNotBlank();
		requireThat(testCases, "testCases").isNotEmpty();
		testCases = List.copyOf(testCases);
		requireThat(workspaceFiles, "workspaceFiles").isNotNull();
		workspaceFiles = List.copyOf(workspaceFiles);
		requireThat(draft, "draft").isNotNull();
		requireThat(lintRecord, "lintRecord").isNotNull();
		requireThat(calibration, "calibration").isNotNull();
		if (calibration.isPresent())
		{
			for (Map.Entry<String, TunedAssertionCache> cache : calibration.get().entrySet())
				requireThat(cache.getValue().assertionId(), "cache.assertionId()").isEqualTo(cache.getKey(), "key");
			calibration = Optional.of(Map.copyOf(calibration.get()));
		}
		if (draft.isPresent())
			requireThat(draft.get().directory(), "draft.directory()").isEqualTo(location.directory(),
				"location.directory()");
	}

	/**
	 * Returns this test with the record of what it held when it passed lint.
	 *
	 * @param record the lint record, or {@code null} if the test did not pass lint
	 * @return the test with the record
	 */
	public DeliveredTest withLintRecord(LintRecord record)
	{
		return new DeliveredTest(id, location, scenario, designGoals, testCases, workspaceFiles, draft,
			Optional.ofNullable(record), calibration);
	}

	/**
	 * Returns this test with the tuned-assertion caches that evaluator selection produced.
	 *
	 * @param caches the cache of each assertion that evaluator selection ran for, by assertion identifier
	 * @return the test with the caches
	 * @throws NullPointerException     if {@code caches} is null
	 * @throws IllegalArgumentException if a cache is held under another assertion's identifier
	 */
	public DeliveredTest withCalibration(Map<String, TunedAssertionCache> caches)
	{
		return new DeliveredTest(id, location, scenario, designGoals, testCases, workspaceFiles, draft, lintRecord,
			Optional.of(caches));
	}

	/**
	 * Returns the {@value PromptTestFiles#SCENARIO} that delivery writes for this prompt test: the file of its draft
	 * directory with the retired assertion omitted, if it has one. For an existing test without a draft, delivery
	 * rewrites a recorded file that the scenario format reads. Otherwise, delivery writes a new file.
	 *
	 * @param recorded the content of the {@value PromptTestFiles#SCENARIO} recorded in this test's directory, or null
	 *                 if there is none
	 * @return the file's content
	 */
	public String scenarioFile(String recorded)
	{
		if (draft.isPresent())
			return ScenarioParser.withoutRetiredAssertion(draft.get().scenario());
		if (!location.created() && recorded != null)
		{
			try
			{
				return scenario.rewrite(recorded);
			}
			catch (ScenarioFormatException _)
			{
				// A recorded file that the scenario format cannot read is replaced by a new scenario
			}
		}
		return scenario.renderFile(id, designGoals);
	}

	/**
	 * Returns the prompt tests of a confirmed contract as delivery writes them.
	 *
	 * @param contract the confirmed contract
	 * @param added    the test cases that the campaign added beyond the contract
	 * @param target   the campaign target, relative to the project
	 * @return one delivered test per prompt test, in contract order, each holding the prompt test's committed and new
	 *   test cases followed by the added ones; a prompt test with a draft directory lies at its directory there, which
	 *   delivery edits if the test keeps the recorded {@value PromptTestFiles#SCENARIO} in it and creates otherwise
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code target} is absolute, or a prompt test cannot be written as a scenario
	 */
	public static List<DeliveredTest> of(Contract contract, AddedTestCases added, Path target)
	{
		requireThat(added, "added").isNotNull();
		Map<String, Location> locations = PromptTestLocations.of(contract, target);
		List<DeliveredTest> tests = new ArrayList<>();
		for (PromptTest test : contract.tests())
		{
			Set<TestCase> testCases = new LinkedHashSet<>(test.allTestCases());
			for (AddedTestCase addedTestCase : added.of(test.id()))
				testCases.add(addedTestCase.testCase());
			Location location = locations.get(test.id());
			Optional<Draft> draft = test.draft();
			if (draft.isPresent())
			{
				Path directory = draft.get().directory();
				String recorded = PortablePaths.text(directory.resolve(PromptTestFiles.SCENARIO));
				location = new Location(directory, !test.regressionScenarios().contains(recorded));
			}
			tests.add(new DeliveredTest(test.id(), location, test.scenario(), test.expectedBehaviour(),
				List.copyOf(testCases), test.workspaceFiles(), draft));
		}
		return tests;
	}
}
