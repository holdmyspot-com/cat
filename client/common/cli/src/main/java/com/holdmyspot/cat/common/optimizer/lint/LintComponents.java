package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AssertionExamples;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Computes the components of a lint record.
 */
public final class LintComponents
{
	/**
	 * The component that holds the scenario.
	 */
	public static final String SCENARIO = "scenario";
	/**
	 * The component that holds the workspace files.
	 */
	public static final String WORKSPACE = "workspace";
	/**
	 * The component that holds the assertion examples' files.
	 */
	public static final String EXAMPLES = "examples";
	/**
	 * The component that holds the evaluator's rubric and decision rule.
	 */
	public static final String RUBRIC = "rubric";
	/**
	 * The component that holds the lint harness's evaluator version.
	 */
	public static final String EVALUATOR_VERSION = "evaluator_version";
	/**
	 * The name that earlier versions stored for {@link #EVALUATOR_VERSION}.
	 */
	private static final String EARLIER_EVALUATOR_VERSION = "judge_version";
	/**
	 * The prefix of a built-in tool's component, which is followed by the tool's name.
	 */
	public static final String TOOL_PREFIX = "tool_";
	/**
	 * The prefix of a test case's component, which is followed by the test case's position.
	 */
	public static final String TEST_CASE_PREFIX = LintRecord.TEST_CASE_PREFIX;
	/**
	 * The prefix of a passing example's identifier, which is followed by its boundary class.
	 */
	private static final String PASSING_PREFIX = "pass_";

	/**
	 * Prevents instantiation.
	 */
	private LintComponents()
	{
	}

	/**
	 * Returns the current name of a component that a stored record or lint state holds.
	 *
	 * @param name the component's stored name
	 * @return the component's current name, which is {@code name} unless an earlier version stored it under another
	 * @throws NullPointerException if {@code name} is null
	 */
	public static String currentName(String name)
	{
		requireThat(name, "name").isNotNull();
		if (name.equals(EARLIER_EVALUATOR_VERSION))
			return EVALUATOR_VERSION;
		return name;
	}

	/**
	 * Returns the lint record of a prompt test's inputs.
	 *
	 * @param inputs the inputs
	 * @return one digest for each component
	 * @throws NullPointerException if {@code inputs} is null
	 */
	public static LintRecord of(LintInputs inputs)
	{
		requireThat(inputs, "inputs").isNotNull();
		Map<String, Sha256> components = new TreeMap<>();
		components.put(SCENARIO, new DigestEncoder().text(inputs.scenario()).digest());
		components.put(WORKSPACE, workspace(inputs.workspaceFiles()));
		components.put(EXAMPLES, examples(inputs.exampleFiles(), inputs.testCases()));
		List<TestCase> testCases = inputs.testCases();
		for (int i = 0; i < testCases.size(); ++i)
			components.put(TEST_CASE_PREFIX + i, testCase(testCases.get(i)));
		components.put(RUBRIC, new DigestEncoder().text(inputs.rubric()).text(inputs.decisionRule()).digest());
		for (Map.Entry<String, Integer> tool : inputs.toolVersions().entrySet())
		{
			components.put(TOOL_PREFIX + tool.getKey(),
				new DigestEncoder().text(tool.getKey()).number(tool.getValue()).digest());
		}
		components.put(EVALUATOR_VERSION, new DigestEncoder().number(inputs.evaluatorVersion()).digest());
		return new LintRecord(components);
	}

	/**
	 * Returns the digest of the workspace files, each file that is not text by its bytes. The place that CAT copied a
	 * file from is not part of it, because trials receive only the file.
	 *
	 * @param files the workspace files
	 * @return the digest
	 */
	private static Sha256 workspace(List<WorkspaceFile> files)
	{
		List<WorkspaceFile> sorted = files.stream().
			sorted(Comparator.comparing(WorkspaceFile::path).thenComparing(WorkspaceFile::link)).toList();
		DigestEncoder encoder = new DigestEncoder().count(sorted.size());
		for (WorkspaceFile file : sorted)
			LintKeys.encode(encoder, file.path(), file);
		return encoder.digest();
	}

	/**
	 * Returns the digest of the assertion examples as their test cases fill them: each file, and the values and
	 * expected outcome of the test case that fills each example. A passing example of a boundary class is filled by
	 * the class's first test case and a failing example by the first test case, as
	 * {@link AssertionExamples#selectCase(List, String)} selects them, so a reorder changes the digest only when it
	 * changes one of those test cases.
	 *
	 * @param files     the files, by their path relative to {@code examples}
	 * @param testCases the test cases, in the order that the test lists them
	 * @return the digest
	 */
	private static Sha256 examples(Map<String, FileContent> files, List<TestCase> testCases)
	{
		DigestEncoder encoder = new DigestEncoder().count(files.size());
		Set<String> examples = new TreeSet<>();
		for (Map.Entry<String, FileContent> file : files.entrySet())
		{
			encoder.text(file.getKey()).digest(file.getValue().hash());
			String[] segments = file.getKey().split("/", 3);
			if (segments.length == 3)
				examples.add(segments[0] + "/" + segments[1]);
		}
		encoder.count(examples.size());
		for (String example : examples)
		{
			encoder.text(example);
			String id = example.substring(example.indexOf('/') + 1);
			String boundaryClass = null;
			if (id.startsWith(PASSING_PREFIX))
				boundaryClass = id.substring(PASSING_PREFIX.length());
			Optional<TestCase> filling = filling(testCases, boundaryClass);
			if (filling.isEmpty())
				encoder.text("unfilled");
			else
				encoder.text("filled").values(filling.get().values()).text(filling.get().expectedOutcome());
		}
		return encoder.digest();
	}

	/**
	 * Returns the test case that fills an example.
	 *
	 * @param testCases     the test cases, in the order that the test lists them
	 * @param boundaryClass the passing example's boundary class, or {@code null} for a failing example
	 * @return the first test case of the class, or the first test case for a failing example; empty if there is none
	 */
	private static Optional<TestCase> filling(List<TestCase> testCases, String boundaryClass)
	{
		for (TestCase testCase : testCases)
		{
			if (boundaryClass == null || boundaryClass.equals(testCase.boundaryClass()))
				return Optional.of(testCase);
		}
		return Optional.empty();
	}

	/**
	 * Returns the digest of a test case: its values with their seeds and generator versions, its expected outcome
	 * and its boundary class.
	 *
	 * @param testCase the test case
	 * @return the digest
	 */
	private static Sha256 testCase(TestCase testCase)
	{
		return new DigestEncoder().values(testCase.values()).text(testCase.expectedOutcome()).
			text(testCase.boundaryClass()).digest();
	}
}
