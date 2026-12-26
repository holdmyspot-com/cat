package com.holdmyspot.cat.common.optimizer.lint.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.lint.LintComponents;
import com.holdmyspot.cat.common.optimizer.lint.LintInputs;
import com.holdmyspot.cat.common.optimizer.lint.LintMatch;
import com.holdmyspot.cat.common.optimizer.lint.LintRecord;

import org.testng.annotations.Test;

import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tests {@link LintComponents} and {@link LintInputs}.
 */
public final class LintComponentsTest
{
	private static final List<WorkspaceFile> WORKSPACE = List.of(new WorkspaceFile("notes/a.md", "Alpha"),
		new WorkspaceFile("notes/shared.md", "Shared", "docs/shared.md"),
		new WorkspaceFile("notes/link.md", "shared.md", "notes/link.md", true));

	/**
	 * Creates the test fixture.
	 */
	public LintComponentsTest()
	{
	}

	/**
	 * Returns the {@code formatting} test of the fixture contract.
	 *
	 * @return the test
	 */
	private static PromptTest test()
	{
		return formatting(ContractFixtures.contract());
	}

	/**
	 * Returns the {@code formatting} test of a contract, with the workspace files that the other tests use.
	 *
	 * @param contract the contract
	 * @return the test
	 */
	private static PromptTest formatting(Contract contract)
	{
		Contract withFiles = ContractFixtures.withWorkspaceFiles(contract, "formatting", WORKSPACE);
		for (PromptTest test : withFiles.tests())
		{
			if (test.id().equals("formatting"))
				return test;
		}
		throw new AssertionError("The fixture has no formatting test.");
	}

	/**
	 * Returns the inputs of a test with a linked shared file, example files, a built-in tool and an evaluator.
	 *
	 * @return the inputs
	 */
	private static LintInputs baseline()
	{
		return inputsOf(test());
	}

	/**
	 * Returns the inputs of a test, as a caller builds them, with example files, a built-in tool and an evaluator.
	 *
	 * @param test the test
	 * @return the inputs
	 */
	private static LintInputs inputsOf(PromptTest test)
	{
		Map<String, FileContent> examples = new LinkedHashMap<>();
		examples.put("tone/pass_formal/reply.md", new FileContent("A formal summary.".getBytes(StandardCharsets.UTF_8)));
		examples.put("tone/fail_casual/reply.md", new FileContent("A casual summary.".getBytes(StandardCharsets.UTF_8)));
		LintInputs inputs = LintInputs.of(test, examples, test.allTestCases(), ContractFixtures.evaluator(), 3);
		return new LintInputs(inputs.scenario(), inputs.workspaceFiles(), inputs.exampleFiles(), inputs.testCases(),
			inputs.rubric(), inputs.decisionRule(), Map.of("forbidden-text", 1, "pattern", 1), inputs.evaluatorVersion());
	}

	/**
	 * Returns the components that differ between two sets of inputs, in the way that a later campaign compares a
	 * recorded test with the test it holds then.
	 *
	 * @param recorded the inputs when the test passed lint
	 * @param current  the inputs of the test now
	 * @return the names of the changed components, or an empty list if the record still matches
	 */
	private static List<String> changed(LintInputs recorded, LintInputs current)
	{
		LintMatch match = LintComponents.of(recorded).compare(LintComponents.of(current));
		return switch (match)
		{
			case LintMatch.Matches _ -> List.of();
			case LintMatch.Changed changed -> changed.components();
			case LintMatch.Unreadable unreadable -> throw new AssertionError(unreadable.reason());
		};
	}

	/**
	 * Returns inputs with different test cases.
	 *
	 * @param inputs    the inputs
	 * @param testCases the test cases
	 * @return the inputs with {@code testCases}
	 */
	private static LintInputs withTestCases(LintInputs inputs, List<TestCase> testCases)
	{
		return new LintInputs(inputs.scenario(), inputs.workspaceFiles(), inputs.exampleFiles(), testCases,
			inputs.rubric(), inputs.decisionRule(), inputs.toolVersions(), inputs.evaluatorVersion());
	}


	/**
	 * Verifies that identical inputs match and that every digest is stable.
	 */
	@Test
	public void identicalInputsMatch()
	{
		requireThat(changed(baseline(), baseline()), "changed").isEmpty();
		requireThat(LintComponents.of(baseline()), "components").isEqualTo(LintComponents.of(baseline()));
	}

	/**
	 * Verifies that the record holds one component for each part of the test that the design lists.
	 */
	@Test
	public void recordsOneComponentPerPart()
	{
		LintRecord record = LintComponents.of(baseline());
		List<String> expected = new ArrayList<>(List.of("scenario", "workspace", "examples", "rubric",
			"evaluator_version", "tool_forbidden-text", "tool_pattern"));
		for (int i = 0; i < baseline().testCases().size(); ++i)
			expected.add("test_case_" + i);
		requireThat(List.copyOf(record.components().keySet()).stream().sorted().toList(), "names").
			isEqualTo(expected.stream().sorted().toList());
	}

	/**
	 * Verifies that a change to the scenario changes only the scenario's component.
	 */
	@Test
	public void scenarioChangesItsComponent()
	{
		LintInputs base = baseline();
		LintInputs other = new LintInputs(base.scenario() + "\nAnother turn.", base.workspaceFiles(),
			base.exampleFiles(), base.testCases(), base.rubric(), base.decisionRule(), base.toolVersions(),
			base.evaluatorVersion());
		requireThat(changed(base, other), "changed").isEqualTo(List.of("scenario"));
	}

	/**
	 * Verifies that a change to a workspace file's content, to its path or to a link's target changes only the
	 * workspace component.
	 */
	@Test
	public void workspaceFileChangesItsComponent()
	{
		LintInputs base = baseline();
		List<WorkspaceFile> edited = new ArrayList<>(base.workspaceFiles());
		edited.set(0, new WorkspaceFile("notes/a.md", "Alpha edited"));
		List<WorkspaceFile> renamed = new ArrayList<>(base.workspaceFiles());
		renamed.set(0, new WorkspaceFile("notes/b.md", "Alpha"));
		List<WorkspaceFile> added = new ArrayList<>(base.workspaceFiles());
		added.add(new WorkspaceFile("notes/c.md", "Gamma"));
		for (List<WorkspaceFile> files : List.of(edited, renamed, added))
		{
			LintInputs other = new LintInputs(base.scenario(), files, base.exampleFiles(), base.testCases(),
				base.rubric(), base.decisionRule(), base.toolVersions(), base.evaluatorVersion());
			requireThat(changed(base, other), "changed").isEqualTo(List.of("workspace"));
		}
	}

	/**
	 * Verifies that a change to a shared file that a link reaches changes the workspace component, and that the
	 * place that CAT copied the shared file from does not.
	 */
	@Test
	public void sharedFileChangesWorkspace()
	{
		LintInputs base = baseline();
		List<WorkspaceFile> edited = new ArrayList<>(base.workspaceFiles());
		edited.set(1, new WorkspaceFile("notes/shared.md", "Shared and edited", "docs/shared.md"));
		LintInputs other = new LintInputs(base.scenario(), edited, base.exampleFiles(), base.testCases(),
			base.rubric(), base.decisionRule(), base.toolVersions(), base.evaluatorVersion());
		requireThat(changed(base, other), "changed").isEqualTo(List.of("workspace"));

		List<WorkspaceFile> moved = new ArrayList<>(base.workspaceFiles());
		moved.set(1, new WorkspaceFile("notes/shared.md", "Shared", "elsewhere/shared.md"));
		LintInputs sameContent = new LintInputs(base.scenario(), moved, base.exampleFiles(), base.testCases(),
			base.rubric(), base.decisionRule(), base.toolVersions(), base.evaluatorVersion());
		requireThat(changed(base, sameContent), "changed").isEmpty();
	}

	/**
	 * Verifies that a changed workspace file that is not text changes the workspace component, which digests the file
	 * by its bytes, so that a text file that holds the same Base64 text does not match it.
	 */
	@Test
	public void binaryFileChangesWorkspace()
	{
		// Requirement: R-I95
		LintInputs base = baseline();
		byte[] logo = {(byte) 0x89, 'P', 'N', 'G', 0, (byte) 0xFF, (byte) 0xFE, '\n'};
		WorkspaceFile binary = WorkspaceFile.binary("images/logo.png", logo, "images/logo.png");
		LintInputs withLogo = withWorkspaceFile(base, binary);

		byte[] changedLogo = logo.clone();
		changedLogo[changedLogo.length - 2] = 0;
		LintInputs changed = withWorkspaceFile(base, WorkspaceFile.binary("images/logo.png", changedLogo,
			"images/logo.png"));
		requireThat(changed(withLogo, changed), "changed").isEqualTo(List.of("workspace"));
		requireThat(changed(withLogo, withWorkspaceFile(base, WorkspaceFile.binary("images/logo.png", logo,
			"elsewhere/logo.png"))), "moved").isEmpty();

		LintInputs asText = withWorkspaceFile(base, new WorkspaceFile("images/logo.png", binary.content(),
			"images/logo.png"));
		requireThat(changed(withLogo, asText), "asText").isEqualTo(List.of("workspace"));
	}

	/**
	 * Verifies that a workspace file that becomes executable, text or not, changes the workspace component, because
	 * trials receive it as executable.
	 */
	@Test
	public void executableFileChangesWorkspace()
	{
		// Requirement: R-I95
		LintInputs base = baseline();
		for (boolean binary : List.of(false, true))
		{
			WorkspaceFile file = new WorkspaceFile("mvnw", "AP8=", "mvnw", false, binary, false);
			WorkspaceFile executable = new WorkspaceFile("mvnw", "AP8=", "mvnw", false, binary, true);
			requireThat(changed(withWorkspaceFile(base, file), withWorkspaceFile(base, executable)), "changed").
				withContext(binary, "binary").isEqualTo(List.of("workspace"));
		}
	}

	/**
	 * Returns inputs with one more workspace file.
	 *
	 * @param inputs the inputs
	 * @param file   the workspace file
	 * @return the inputs with {@code file}
	 */
	private static LintInputs withWorkspaceFile(LintInputs inputs, WorkspaceFile file)
	{
		List<WorkspaceFile> files = new ArrayList<>(inputs.workspaceFiles());
		files.add(file);
		return new LintInputs(inputs.scenario(), files, inputs.exampleFiles(), inputs.testCases(), inputs.rubric(),
			inputs.decisionRule(), inputs.toolVersions(), inputs.evaluatorVersion());
	}

	/**
	 * Verifies that a change to an example file, or an added or removed one, changes only the examples' component.
	 */
	@Test
	public void exampleFileChangesItsComponent()
	{
		LintInputs base = baseline();
		Map<String, FileContent> edited = new LinkedHashMap<>(base.exampleFiles());
		edited.put("tone/pass_formal/reply.md", new FileContent("A different summary.".getBytes(StandardCharsets.UTF_8)));
		Map<String, FileContent> added = new LinkedHashMap<>(base.exampleFiles());
		added.put("tone/pass_formal/extra.md", new FileContent(new byte[]
			{
				1, 2, 3
			}));
		Map<String, FileContent> removed = new LinkedHashMap<>(base.exampleFiles());
		removed.remove("tone/fail_casual/reply.md");
		for (Map<String, FileContent> files : List.of(edited, added, removed))
		{
			LintInputs other = new LintInputs(base.scenario(), base.workspaceFiles(), files, base.testCases(),
				base.rubric(), base.decisionRule(), base.toolVersions(), base.evaluatorVersion());
			requireThat(changed(base, other), "changed").isEqualTo(List.of("examples"));
		}
	}

	/**
	 * Verifies that the examples' component digests each example as its test case fills it: a reorder that changes a
	 * class's first test case or the first test case of all changes it, and one that leaves the first test case and
	 * each class's first test case first does not.
	 */
	@Test
	public void examplesFollowTheirFillingTestCases()
	{
		// Requirement: R-I95
		LintInputs base = baseline();
		Map<String, FileContent> examples = new LinkedHashMap<>(base.exampleFiles());
		examples.put("tone/pass_casual/reply.md", new FileContent("A casual summary.".getBytes(StandardCharsets.UTF_8)));
		TestCase formalOne = ContractFixtures.testCase("formal one", "formal",
			Map.of("tone", "a formal", "audience", "an expert"));
		TestCase formalTwo = ContractFixtures.testCase("formal two", "formal",
			Map.of("tone", "a formal", "audience", "a novice"));
		TestCase casualOne = ContractFixtures.testCase("casual one", "casual",
			Map.of("tone", "a casual", "audience", "an expert"));
		TestCase casualTwo = ContractFixtures.testCase("casual two", "casual",
			Map.of("tone", "a casual", "audience", "a novice"));
		LintInputs tagged = new LintInputs(base.scenario(), base.workspaceFiles(), examples,
			List.of(formalOne, formalTwo, casualOne, casualTwo), base.rubric(), base.decisionRule(),
			base.toolVersions(), base.evaluatorVersion());

		LintInputs sameFirsts = withTestCases(tagged, List.of(formalOne, casualOne, casualTwo, formalTwo));
		LintInputs otherCasualFirst = withTestCases(tagged, List.of(formalOne, formalTwo, casualTwo, casualOne));
		LintInputs otherFirst = withTestCases(tagged, List.of(casualOne, formalOne, formalTwo, casualTwo));

		requireThat(changed(tagged, sameFirsts), "sameFirsts").isEmpty();
		requireThat(changed(tagged, otherCasualFirst), "otherCasualFirst").isEqualTo(List.of("examples"));
		requireThat(changed(tagged, otherFirst), "otherFirst").isEqualTo(List.of("examples"));
	}

	/**
	 * Verifies that a linted test case's value, seed, expected outcome or boundary class changes only that test
	 * case's component when the test case fills no example, and that a change to the first test case, which fills the
	 * failing example, also changes the examples' component.
	 */
	@Test
	public void lintedTestCaseChangesItsComponent()
	{
		LintInputs base = baseline();
		TestCase second = base.testCases().get(1);
		Map<String, TestValue> otherValues = new LinkedHashMap<>(second.values());
		otherValues.put("tone", new TestValue.Text("changed tone"));
		Map<String, TestValue> generated = new LinkedHashMap<>(second.values());
		generated.put("tone", new TestValue.Generated("log_lines", 1, 5L, Map.of("count", 4L)));
		Map<String, TestValue> reseeded = new LinkedHashMap<>(second.values());
		reseeded.put("tone", new TestValue.Generated("log_lines", 1, 6L, Map.of("count", 4L)));
		Map<String, TestValue> otherCount = new LinkedHashMap<>(second.values());
		otherCount.put("tone", new TestValue.Generated("log_lines", 1, 5L, Map.of("count", 5L)));
		List<TestCase> variants = List.of(
			new TestCase(otherValues, second.expectedOutcome(), second.boundaryClass()),
			new TestCase(second.values(), "another outcome", second.boundaryClass()),
			new TestCase(second.values(), second.expectedOutcome(), "another_class"),
			new TestCase(generated, second.expectedOutcome(), second.boundaryClass()));
		for (TestCase variant : variants)
		{
			LintInputs other = withTestCases(base, replacing(base, 1, variant));
			requireThat(changed(base, other), "changed").isEqualTo(List.of("test_case_1"));
		}
		LintInputs seeded = withTestCases(base, replacing(base, 1, variants.get(3)));
		for (Map<String, TestValue> values : List.of(reseeded, otherCount))
		{
			TestCase variant = new TestCase(values, second.expectedOutcome(), second.boundaryClass());
			LintInputs other = withTestCases(seeded, replacing(seeded, 1, variant));
			requireThat(changed(seeded, other), "changed").isEqualTo(List.of("test_case_1"));
		}
		TestCase first = base.testCases().getFirst();
		Map<String, TestValue> otherFirstValues = new LinkedHashMap<>(first.values());
		otherFirstValues.put("tone", new TestValue.Text("changed tone"));
		LintInputs refilled = withTestCases(base, replacing(base, 0,
			new TestCase(otherFirstValues, first.expectedOutcome(), first.boundaryClass())));
		requireThat(changed(base, refilled), "refilled").isEqualTo(List.of("examples", "test_case_0"));
	}

	/**
	 * Returns the test cases of inputs with one replaced.
	 *
	 * @param inputs      the inputs
	 * @param index       the position of the test case to replace
	 * @param replacement the test case that replaces it
	 * @return the test cases
	 */
	private static List<TestCase> replacing(LintInputs inputs, int index, TestCase replacement)
	{
		List<TestCase> testCases = new ArrayList<>(inputs.testCases());
		testCases.set(index, replacement);
		return testCases;
	}

	/**
	 * Verifies that the evaluator's rubric and its decision rule each change only the rubric's component.
	 */
	@Test
	public void rubricAndRuleChangeRubric()
	{
		LintInputs base = baseline();
		LintInputs otherRubric = new LintInputs(base.scenario(), base.workspaceFiles(), base.exampleFiles(),
			base.testCases(), base.rubric() + " Also this.", base.decisionRule(), base.toolVersions(),
			base.evaluatorVersion());
		LintInputs otherRule = new LintInputs(base.scenario(), base.workspaceFiles(), base.exampleFiles(),
			base.testCases(), base.rubric(), base.decisionRule() + " Also that.", base.toolVersions(),
			base.evaluatorVersion());
		requireThat(changed(base, otherRubric), "rubric").isEqualTo(List.of("rubric"));
		requireThat(changed(base, otherRule), "rule").isEqualTo(List.of("rubric"));
	}

	/**
	 * Verifies that an evaluated assertion's own rubric and its own decision rule each change only the rubric's
	 * component, since the evaluator sessions of the test receive them with the evaluator's rubric and decision rule.
	 */
	@Test
	public void ownCriteriaChangeRubric()
	{
		// Requirement: R-I204
		LintInputs base = baseline();
		LintInputs ownRubric = inputsOf(withOwnCriteria("A formal summary has no contractions.", null));
		LintInputs ownRule = inputsOf(withOwnCriteria(null, "A formal summary has no contractions."));
		requireThat(changed(base, ownRubric), "ownRubric").isEqualTo(List.of("rubric"));
		requireThat(changed(base, ownRule), "ownRule").isEqualTo(List.of("rubric"));
		requireThat(changed(ownRubric, ownRule), "rubricOrRule").isEqualTo(List.of("rubric"));
	}

	/**
	 * Returns the {@code formatting} test whose evaluated assertions have their own rubric and decision rule.
	 *
	 * @param rubric       each evaluated assertion's own rubric, or {@code null} for none
	 * @param decisionRule each evaluated assertion's own decision rule, or {@code null} for none
	 * @return the test
	 */
	private static PromptTest withOwnCriteria(String rubric, String decisionRule)
	{
		Contract contract = ContractFixtures.contract();
		PromptTest plain = contract.findTest("formatting").orElseThrow();
		List<MappedAssertion> assertions = new ArrayList<>();
		for (MappedAssertion mapped : plain.assertions())
		{
			Assertion assertion = mapped.assertion();
			if (assertion.tool() == null || assertion.onToolFailure() == OnToolFailure.EVALUATOR)
			{
				assertion = new Assertion(assertion.id(), assertion.kind(), assertion.tool(), assertion.onToolFailure(),
					assertion.statement(), assertion.evaluatorReason(), assertion.evidenceScope(), rubric, decisionRule);
			}
			assertions.add(new MappedAssertion(assertion, mapped.requirementId()));
		}
		return formatting(ContractFixtures.withAssertions(contract, Map.of("formatting", assertions)));
	}

	/**
	 * Verifies that a built-in tool's version changes only that tool's component, and that a tool that the test
	 * starts to use changes the record.
	 */
	@Test
	public void toolVersionChangesItsComponent()
	{
		LintInputs base = baseline();
		LintInputs upgraded = new LintInputs(base.scenario(), base.workspaceFiles(), base.exampleFiles(),
			base.testCases(), base.rubric(), base.decisionRule(), Map.of("forbidden-text", 2, "pattern", 1),
			base.evaluatorVersion());
		requireThat(changed(base, upgraded), "upgraded").isEqualTo(List.of("tool_forbidden-text"));
		LintInputs extra = new LintInputs(base.scenario(), base.workspaceFiles(), base.exampleFiles(),
			base.testCases(), base.rubric(), base.decisionRule(),
			Map.of("forbidden-text", 1, "pattern", 1, "count", 1), base.evaluatorVersion());
		requireThat(changed(base, extra), "extra").isEqualTo(List.of("tool_count"));
	}

	/**
	 * Verifies that a different evaluator version changes only the evaluator version's component.
	 */
	@Test
	public void evaluatorVersionChangesItsComponent()
	{
		LintInputs base = baseline();
		LintInputs other = new LintInputs(base.scenario(), base.workspaceFiles(), base.exampleFiles(),
			base.testCases(), base.rubric(), base.decisionRule(), base.toolVersions(), base.evaluatorVersion() + 1);
		requireThat(changed(base, other), "changed").isEqualTo(List.of("evaluator_version"));
	}

	/**
	 * Verifies that a test case that a later campaign added, and a reorder that leaves the first test case first, leave
	 * the record in force.
	 */
	@Test
	public void addedTestCaseLeavesTheRecordInForce()
	{
		LintInputs base = baseline();
		List<TestCase> grown = new ArrayList<>(base.testCases());
		grown.add(ContractFixtures.testCase("a new outcome", Map.of("tone", "new", "audience", "new")));
		requireThat(changed(base, withTestCases(base, grown)), "changed").isEmpty();
		List<TestCase> reordered = new ArrayList<>(base.testCases());
		Collections.reverse(reordered.subList(1, reordered.size()));
		requireThat(changed(base, withTestCases(base, reordered)), "reordered").isEmpty();
	}

	/**
	 * Verifies that a recorded test case that the test no longer holds is a change.
	 */
	@Test
	public void removedTestCaseChangesTheRecord()
	{
		LintInputs base = baseline();
		List<TestCase> shrunk = new ArrayList<>(base.testCases());
		shrunk.remove(shrunk.size() - 1);
		requireThat(changed(base, withTestCases(base, shrunk)), "changed").
			isEqualTo(List.of("test_case_" + (base.testCases().size() - 1)));
	}

	/**
	 * Verifies that the trial profile of the evaluator, which the target prompt, harness versions and other CAT changes
	 * cannot reach, leaves the components as they are.
	 */
	@Test
	public void evaluatorProfileLeavesTheRecordInForce()
	{
		PromptTest test = test();
		AssertionEvaluatorProfile evaluator = ContractFixtures.evaluator();
		AssertionEvaluatorProfile other = evaluator.withProfile(new TrialProfile("another-evaluator-model", "low"));
		LintInputs first = LintInputs.of(test, Map.of(), test.allTestCases(), evaluator, 3);
		LintInputs second = LintInputs.of(test, Map.of(), test.allTestCases(), other, 3);
		requireThat(LintComponents.of(first), "components").isEqualTo(LintComponents.of(second));
	}

	/**
	 * Verifies that the factory records the built-in tools that the test's assertions use, each with its version,
	 * and no tool for a test whose assertions the evaluator decides.
	 */
	@Test
	public void factoryRecordsTheToolsThatTheTestUses()
	{
		PromptTest evaluated = test();
		requireThat(LintInputs.of(evaluated, Map.of(), evaluated.allTestCases(), ContractFixtures.evaluator(), 1).
			toolVersions(), "evaluated").isEmpty();
		Contract tools = ContractFixtures.withToolsLeftToEvaluate(ContractFixtures.contract());
		PromptTest withTool = tools.tests().get(0);
		requireThat(LintInputs.of(withTool, Map.of(), withTool.allTestCases(), ContractFixtures.evaluator(), 1).
			toolVersions(), "withTool").isEqualTo(Map.of("forbidden-text", 1));
	}

	/**
	 * Verifies that the trial profiles of the contract leave the components as they are: the same test, drawn from
	 * contracts whose trial profiles and cells differ, has the same components.
	 */
	@Test
	public void trialProfilesLeaveTheRecordInForce()
	{
		Contract one = ContractFixtures.withWorkspaceFiles(ContractFixtures.contract(), "formatting", WORKSPACE);
		Contract two = ContractFixtures.withWorkspaceFiles(ContractFixtures.twoCellContract(), "formatting",
			WORKSPACE);
		requireThat(two.profiles(), "profiles").isNotEqualTo(one.profiles());
		LintInputs first = inputsOf(formatting(ContractFixtures.contract()));
		LintInputs second = inputsOf(formatting(ContractFixtures.twoCellContract()));
		requireThat(LintComponents.of(first), "components").isEqualTo(LintComponents.of(second));
		requireThat(changed(first, second), "changed").isEmpty();
	}

	/**
	 * Verifies that nothing else of a campaign can reach a lint record. The target prompt's bytes, the harness
	 * versions, the session environment version and the CAT version are not parameters of the factory that builds the
	 * inputs, not components of the inputs and not parameters of the function that turns the inputs into a record, so
	 * none of them can change a component.
	 */
	@Test
	public void campaignStateCannotReachTheRecord()
	{
		requireThat(Arrays.stream(LintInputs.class.getRecordComponents()).map(RecordComponent::getName).toList(),
			"inputComponents").isEqualTo(List.of("scenario", "workspaceFiles", "exampleFiles", "testCases", "rubric",
			"decisionRule", "toolVersions", "evaluatorVersion"));
		requireThat(parameterTypes(LintInputs.class, "of"), "factoryParameters").
			isEqualTo(List.of(List.of(PromptTest.class, Map.class, List.class, AssertionEvaluatorProfile.class, int.class)));
		requireThat(parameterTypes(LintComponents.class, "of"), "componentsParameters").
			isEqualTo(List.of(List.of(LintInputs.class)));
	}

	/**
	 * Returns the parameter types of every method of a type that has a name.
	 *
	 * @param type the type
	 * @param name the method's name
	 * @return the parameter types of each declared method with that name
	 */
	private static List<List<Class<?>>> parameterTypes(Class<?> type, String name)
	{
		List<List<Class<?>>> parameters = new ArrayList<>();
		for (Method method : type.getDeclaredMethods())
		{
			if (method.getName().equals(name))
				parameters.add(List.of(method.getParameterTypes()));
		}
		return parameters;
	}
}
