package com.holdmyspot.cat.common.optimizer.execution.prompt;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRepairProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Renders the contract author's job of repairing an evaluated assertion's tuned text after a refusal analysis found
 * there the cause of refused evaluator answers.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class AssertionRepairPrompt
{
	private static final String PROMPT_RESOURCE = "/optimizer/evaluator-selection/assertion-repair.md";
	private final JsonMapper json;
	private final PromptTemplate template;

	/**
	 * Creates the prompt.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if the packaged prompt cannot be read
	 */
	public AssertionRepairPrompt(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.json = json;
		this.template = PromptTemplate.load(PROMPT_RESOURCE);
	}

	/**
	 * Renders the job. The prompt holds the assertion with its current text, the analysis, and the development test
	 * cases, and no refused answer and no evaluator prompt.
	 *
	 * @param assertion the evaluated assertion, with the text to repair
	 * @param analysis  the analysis as the analyst returned it
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases
	 * @return the author's prompt
	 * @throws NullPointerException if any argument is null
	 */
	public String render(EvaluatedAssertion assertion, JsonNode analysis, PromptTest test, List<TestCase> cases)
	{
		requireThat(assertion, "assertion").isNotNull();
		requireThat(analysis, "analysis").isNotNull();
		requireThat(test, "test").isNotNull();
		requireThat(cases, "cases").isNotNull();
		return template.fill(Map.of(
			"assertion", SelectionJson.assertion(json, assertion),
			"analysis", SelectionJson.pretty(json, analysis),
			"test_cases", SelectionJson.testCases(json, test, cases, assertion.scope()),
			"result_schema", AssertionRepairProtocol.resultSchema()));
	}
}
