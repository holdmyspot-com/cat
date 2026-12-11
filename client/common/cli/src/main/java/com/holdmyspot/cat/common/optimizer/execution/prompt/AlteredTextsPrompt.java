package com.holdmyspot.cat.common.optimizer.execution.prompt;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.execution.AlteredTextsProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;

import java.io.UncheckedIOException;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/**
 * Renders the contract author's job of writing altered texts for an evaluated assertion's text.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class AlteredTextsPrompt
{
	private static final String PROMPT_RESOURCE = "/optimizer/evaluator-selection/altered-texts.md";
	private final JsonMapper json;
	private final PromptTemplate template;

	/**
	 * Creates the prompt.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if the packaged prompt cannot be read
	 */
	public AlteredTextsPrompt(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.json = json;
		this.template = PromptTemplate.load(PROMPT_RESOURCE);
	}

	/**
	 * Renders the job. The prompt holds the assertion's text with its requirement and evidence scope, and no evaluator
	 * trial and no test case.
	 *
	 * @param assertion the evaluated assertion, with the text that the altered texts are written from
	 * @return the author's prompt
	 * @throws NullPointerException if {@code assertion} is null
	 */
	public String render(EvaluatedAssertion assertion)
	{
		requireThat(assertion, "assertion").isNotNull();
		return template.fill(Map.of(
			"assertion", SelectionJson.assertion(json, assertion),
			"result_schema", AlteredTextsProtocol.resultSchema()));
	}
}
