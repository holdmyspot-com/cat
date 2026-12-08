package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInTool;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileContent;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Everything about a prompt test that its lint record covers. Nothing else, such as the target prompt, the trial
 * profiles, the harness versions or the CAT version, is an input, so none of it can change a component.
 *
 * @param scenario      the scenario's canonical text
 * @param workspaceFiles the files that each trial's workspace receives, with the shared files that its links reach
 * @param exampleFiles  the assertion examples' files, by their path relative to {@code examples}
 * @param testCases     the test cases that the record covers, in the order that the test lists them, which decides
 *                      the test case that fills each example: when the test passes lint, the test cases that its
 *                      lint trials ran; when a record is compared, the test's current test cases
 * @param rubric        the judge's rubric
 * @param decisionRule  the judge's decision rule
 * @param toolVersions  the version of each built-in tool that the test uses, by the tool's name
 * @param judgeVersion  the lint harness's judge version
 */
public record LintInputs(String scenario, List<WorkspaceFile> workspaceFiles, Map<String, FileContent> exampleFiles,
	List<TestCase> testCases, String rubric, String decisionRule, Map<String, Integer> toolVersions, int judgeVersion)
{
	/**
	 * Creates the inputs of a lint record.
	 *
	 * @param scenario       the scenario's canonical text
	 * @param workspaceFiles the files that each trial's workspace receives
	 * @param exampleFiles   the assertion examples' files, by their path relative to {@code examples}
	 * @param testCases      the test cases that the record covers
	 * @param rubric         the judge's rubric
	 * @param decisionRule   the judge's decision rule
	 * @param toolVersions   the version of each built-in tool that the test uses, by name
	 * @param judgeVersion   the lint harness's judge version
	 * @throws NullPointerException if any of the arguments or their elements are null
	 */
	public LintInputs
	{
		requireThat(scenario, "scenario").isNotNull();
		requireThat(workspaceFiles, "workspaceFiles").isNotNull();
		requireThat(exampleFiles, "exampleFiles").isNotNull();
		requireThat(testCases, "testCases").isNotNull();
		requireThat(rubric, "rubric").isNotNull();
		requireThat(decisionRule, "decisionRule").isNotNull();
		requireThat(toolVersions, "toolVersions").isNotNull();
		workspaceFiles = List.copyOf(workspaceFiles);
		exampleFiles = Collections.unmodifiableMap(new TreeMap<>(exampleFiles));
		testCases = List.copyOf(testCases);
		toolVersions = Collections.unmodifiableMap(new TreeMap<>(toolVersions));
	}

	/**
	 * Returns the inputs of a prompt test.
	 *
	 * @param test         the prompt test
	 * @param exampleFiles the test's assertion examples' files, by their path relative to {@code examples}
	 * @param testCases    the test cases that the record covers
	 * @param judge        the judge that decides the test's judged assertions
	 * @param judgeVersion the lint harness's judge version
	 * @return the inputs, whose tool versions are those of the built-in tools that the test's assertions use
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static LintInputs of(PromptTest test, Map<String, FileContent> exampleFiles, List<TestCase> testCases,
		AssertionEvaluatorProfile judge, int judgeVersion)
	{
		requireThat(test, "test").isNotNull();
		requireThat(judge, "judge").isNotNull();
		Map<String, Integer> toolVersions = new TreeMap<>();
		for (Assertion assertion : test.allAssertions())
		{
			BuiltInTool tool = assertion.builtInTool().orElse(null);
			if (tool != null)
				toolVersions.put(tool.name(), tool.version());
		}
		return new LintInputs(test.scenario().render(), test.workspaceFiles(), exampleFiles, testCases, judge.rubric(),
			judge.decisionRule(), toolVersions, judgeVersion);
	}
}
