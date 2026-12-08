package com.holdmyspot.cat.common.optimizer.execution.prompt;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Renders the material that both jobs of the contract author's evaluator selection read: the assertion and the
 * development test cases.
 */
final class SelectionJson
{
	/**
	 * Prevents instantiation.
	 */
	private SelectionJson()
	{
	}

	/**
	 * Renders an evaluated assertion with its requirement.
	 *
	 * @param json      the mapper
	 * @param assertion the assertion
	 * @return the assertion as pretty-printed JSON
	 */
	static String assertion(JsonMapper json, EvaluatedAssertion assertion)
	{
		Assertion declared = assertion.assertion();
		Requirement requirement = assertion.requirement();
		ObjectNode node = json.createObjectNode().
			put("id", declared.id()).
			put("text", declared.statement()).
			put("tool", declared.tool()).
			put("on_tool_failure", EnumNames.lowerCase(declared.onToolFailure())).
			put("evidence_scope", EnumNames.lowerCase(assertion.scope())).
			put("evaluator_reason", declared.evaluatorReason());
		ObjectNode requirementNode = node.putObject("requirement").
			put("description", requirement.description()).
			put("trigger", requirement.trigger());
		ArrayNode behaviors = requirementNode.putArray("behaviors");
		assertion.behaviors().forEach(behaviors::add);
		return pretty(json, node);
	}

	/**
	 * Renders the development test cases, numbered from one.
	 *
	 * @param json  the mapper
	 * @param test  the prompt test
	 * @param cases the development test cases
	 * @param scope the evidence scope of the assertion
	 * @return the test cases as pretty-printed JSON
	 */
	static String testCases(JsonMapper json, PromptTest test, List<TestCase> cases, EvidenceScope scope)
	{
		ArrayNode array = json.createArrayNode();
		for (int i = 0; i < cases.size(); ++i)
		{
			TestCase testCase = cases.get(i);
			ObjectNode node = array.addObject().put("number", i + 1);
			ObjectNode values = node.putObject("values");
			for (Map.Entry<String, String> value : testCase.describedValues().entrySet())
				values.put(value.getKey(), value.getValue());
			ArrayNode turns = node.putArray("turns");
			test.expandTurns(testCase).forEach(turns::add);
			node.put("expected_outcome", testCase.expectedOutcome()).put("boundary_class", testCase.boundaryClass());
			if (scope == EvidenceScope.ACTIONS)
			{
				ArrayNode files = node.putArray("workspace_files");
				test.workspaceTargets(testCase).keySet().forEach(files::add);
			}
		}
		return pretty(json, array);
	}

	/**
	 * Renders a JSON value.
	 *
	 * @param json  the mapper
	 * @param value the value
	 * @return the value as pretty-printed JSON
	 */
	static String pretty(JsonMapper json, JsonNode value)
	{
		return json.writerWithDefaultPrettyPrinter().writeValueAsString(value);
	}
}
