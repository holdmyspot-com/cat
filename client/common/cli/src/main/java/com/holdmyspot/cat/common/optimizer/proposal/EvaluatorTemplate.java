package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;

import java.io.UncheckedIOException;
import java.util.List;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The fields of every evaluator profile that CAT supplies: the model and effort used by contract author, evaluator and
 * prompt author sessions (the role profile), the evaluator prompt, the prompt of sessions that evaluate only replies
 * and the result schema.
 * <p>
 * The contract author proposes only the rubric and the decision rule. CAT adds its own fields before it validates the
 * proposal, so a prompt system cannot choose how it is evaluated, and confirmation freezes the complete profile in the
 * contract.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class EvaluatorTemplate
{
	/**
	 * The names of the {@code evaluator} properties that CAT supplies.
	 */
	static final List<String> OWNED_FIELDS = List.of("model", "effort", "prompt", "response_prompt",
		"result_schema");
	private static final String PROMPT_RESOURCE = "/optimizer/evaluator/evaluator.md";
	private static final String RESPONSE_PROMPT_RESOURCE = "/optimizer/evaluator/response.md";
	private static final String SCHEMA_RESOURCE = "/optimizer/evaluator/verdict.schema.json";
	private final JsonMapper json;
	private final TrialProfile role;
	private final String prompt;
	private final String responsePrompt;
	private final String resultSchema;

	/**
	 * Creates a template.
	 *
	 * @param json the operation-owned JSON mapper
	 * @param role the harness's role profile, which the contract author, evaluator and prompt author sessions run under
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code role} does not name both a model and an effort
	 * @throws UncheckedIOException if a packaged evaluator prompt or the result schema cannot be read
	 */
	public EvaluatorTemplate(JsonMapper json, TrialProfile role)
	{
		requireThat(json, "json").isNotNull();
		requireThat(role, "role").isNotNull();
		requireThat(role.isComplete(), "role.isComplete()").withContext(role, "role").isTrue();
		this.json = json;
		this.role = role;
		this.prompt = PromptTemplate.readResource(PROMPT_RESOURCE);
		this.responsePrompt = PromptTemplate.readResource(RESPONSE_PROMPT_RESOURCE);
		// The compact form is the form that a parsed contract holds, so a profile equals the confirmed one
		this.resultSchema = json.readTree(PromptTemplate.readResource(SCHEMA_RESOURCE)).toString();
	}

	/**
	 * Returns the evaluator profile for a rubric and a decision rule.
	 *
	 * @param rubric the semantic criteria that the evaluator applies
	 * @param decisionRule when a trial passes and when it fails
	 * @return the profile
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if any of the arguments are blank
	 */
	public AssertionEvaluatorProfile profile(String rubric, String decisionRule)
	{
		requireThat(rubric, "rubric").isNotBlank();
		requireThat(decisionRule, "decisionRule").isNotBlank();
		return new AssertionEvaluatorProfile(role, prompt, rubric, decisionRule, resultSchema, responsePrompt);
	}

	/**
	 * Returns the role profile.
	 *
	 * @return the profile that the contract author, evaluator and prompt author sessions run under
	 */
	TrialProfile role()
	{
		return role;
	}

	/**
	 * Adds CAT's fields to the {@code evaluator} object of a proposal.
	 *
	 * @param evaluator the {@code evaluator} object, which holds none of CAT's fields
	 */
	void complete(ObjectNode evaluator)
	{
		evaluator.put("model", role.model());
		evaluator.put("effort", role.effort());
		evaluator.put("prompt", prompt);
		evaluator.put("response_prompt", responsePrompt);
		evaluator.set("result_schema", json.readTree(resultSchema));
	}
}
