package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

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
	 * The component that holds the judge's rubric and decision rule.
	 */
	public static final String RUBRIC = "rubric";
	/**
	 * The component that holds the starting harness's judge version.
	 */
	public static final String JUDGE_VERSION = "judge_version";
	/**
	 * The prefix of a built-in tool's component, which is followed by the tool's name.
	 */
	public static final String TOOL_PREFIX = "tool_";
	/**
	 * The prefix of a test case's component, which is followed by the test case's position.
	 */
	public static final String TEST_CASE_PREFIX = LintRecord.TEST_CASE_PREFIX;

	/**
	 * Prevents instantiation.
	 */
	private LintComponents()
	{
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
		components.put(EXAMPLES, examples(inputs.exampleFiles()));
		List<TestCase> testCases = inputs.testCases();
		for (int i = 0; i < testCases.size(); ++i)
			components.put(TEST_CASE_PREFIX + i, testCase(testCases.get(i)));
		components.put(RUBRIC, new DigestEncoder().text(inputs.rubric()).text(inputs.decisionRule()).digest());
		for (Map.Entry<String, Integer> tool : inputs.toolVersions().entrySet())
		{
			components.put(TOOL_PREFIX + tool.getKey(),
				new DigestEncoder().text(tool.getKey()).number(tool.getValue()).digest());
		}
		components.put(JUDGE_VERSION, new DigestEncoder().number(inputs.judgeVersion()).digest());
		return new LintRecord(components);
	}

	/**
	 * Returns the digest of the workspace files. The place that CAT copied a file from is not part of it, because
	 * trials receive only the file.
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
		{
			String kind = "file";
			if (file.link())
				kind = "link";
			encoder.text(file.path()).text(kind).text(file.content());
		}
		return encoder.digest();
	}

	/**
	 * Returns the digest of the assertion examples' files.
	 *
	 * @param files the files, by path
	 * @return the digest
	 */
	private static Sha256 examples(Map<String, FileContent> files)
	{
		DigestEncoder encoder = new DigestEncoder().count(files.size());
		for (Map.Entry<String, FileContent> file : files.entrySet())
			encoder.text(file.getKey()).digest(file.getValue().hash());
		return encoder.digest();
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
		Map<String, TestValue> values = new TreeMap<>(testCase.values());
		DigestEncoder encoder = new DigestEncoder().count(values.size());
		for (Map.Entry<String, TestValue> value : values.entrySet())
		{
			encoder.text(value.getKey());
			switch (value.getValue())
			{
				case TestValue.Text text -> encoder.text("text").text(text.text());
				case TestValue.Generated generated ->
				{
					encoder.text("generated").text(generated.generator()).number(generated.version()).
						number(generated.seed());
					Map<String, Long> parameters = new TreeMap<>(generated.parameters());
					encoder.count(parameters.size());
					for (Map.Entry<String, Long> parameter : parameters.entrySet())
						encoder.text(parameter.getKey()).number(parameter.getValue());
				}
			}
		}
		return encoder.text(testCase.expectedOutcome()).text(testCase.boundaryClass()).digest();
	}
}
