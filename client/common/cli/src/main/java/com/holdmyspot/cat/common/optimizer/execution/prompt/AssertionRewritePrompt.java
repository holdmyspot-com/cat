package com.holdmyspot.cat.common.optimizer.execution.prompt;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewriteProtocol;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.TuningRecord;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Renders the contract author's job of settling the disagreements on an evaluated assertion's assertion tuning
 * trials.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class AssertionRewritePrompt
{
	private static final String PROMPT_RESOURCE = "/optimizer/evaluator-selection/assertion-rewrite.md";
	private final JsonMapper json;
	private final PromptTemplate template;

	/**
	 * Creates the prompt.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if the packaged prompt cannot be read
	 */
	public AssertionRewritePrompt(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.json = json;
		this.template = PromptTemplate.load(PROMPT_RESOURCE);
	}

	/**
	 * Renders the job.
	 *
	 * @param assertion the evaluated assertion, with its current text
	 * @param trials    every assertion tuning trial with its expected verdict and the two verdicts of each harness
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases, in the order of their numbers
	 * @return the author's prompt
	 * @throws NullPointerException if any argument is null
	 */
	public String render(EvaluatedAssertion assertion, List<TuningRecord> trials, PromptTest test, List<TestCase> cases)
	{
		requireThat(assertion, "assertion").isNotNull();
		requireThat(trials, "trials").isNotNull();
		requireThat(test, "test").isNotNull();
		requireThat(cases, "cases").isNotNull();
		ArrayNode array = json.createArrayNode();
		for (TuningRecord record : trials)
		{
			EvaluatorTrial trial = record.trial();
			ObjectNode node = array.addObject().
				put("id", trial.id()).
				put("test_case", trial.testCase()).
				put("class", trial.trialClass()).
				put("kind", EnumNames.lowerCase(trial.kind())).
				put("expected_verdict", EnumNames.lowerCase(trial.expectedVerdict())).
				put("intent", trial.intent());
			if (trial.story() == null)
				node.set("trial_response", json.valueToTree(trial.responses()));
			else
			{
				node.set("trial_story", trial.story().toJson(json));
				ArrayNode changes = node.putArray("project_changes");
				for (EvaluatorTrial.ProjectChange change : trial.projectChanges())
					changes.addObject().put("path", change.path()).put("content", change.content());
			}
			ArrayNode verdicts = node.putArray("verdicts");
			for (Map.Entry<String, List<AssertionVerdict>> harness : record.verdicts().entrySet())
			{
				for (AssertionVerdict verdict : harness.getValue())
				{
					verdicts.addObject().put("harness", harness.getKey()).
						put("verdict", EnumNames.lowerCase(verdict.verdict())).put("rationale", verdict.rationale());
				}
			}
			node.put("disagreement", record.disagrees());
		}
		return template.fill(Map.of(
			"assertion", SelectionJson.assertion(json, assertion),
			"trials", SelectionJson.pretty(json, array),
			"test_cases", SelectionJson.testCases(json, test, cases, assertion.scope()),
			"result_schema", AssertionRewriteProtocol.resultSchema()));
	}
}
