package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.SchemaValidator;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.prompt.AlteredTextsPrompt;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.JsonResponse;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds the contract author's request to write altered texts for one assertion text, and reads and checks the
 * altered texts that its final response holds.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class AlteredTextsProtocol
{
	private static final String SCHEMA_RESOURCE = "/optimizer/evaluator-selection/altered-texts.schema.json";
	private static final Duration TIME_LIMIT = Duration.ofMinutes(20);
	private final AlteredTextsPrompt prompt;
	private final JsonResponse responses;
	private final SchemaValidator schema;
	private final SelectionCorrection correction = new SelectionCorrection();

	/**
	 * Creates the protocol.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if a packaged prompt or schema cannot be read
	 */
	public AlteredTextsProtocol(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.prompt = new AlteredTextsPrompt(json);
		this.responses = new JsonResponse(json);
		this.schema = new SchemaValidator(json.readTree(resultSchema()));
	}

	/**
	 * Returns the schema that the altered-text session's final response must satisfy.
	 *
	 * @return the schema
	 * @throws UncheckedIOException if the packaged schema cannot be read
	 */
	public static String resultSchema()
	{
		return PromptTemplate.load(SCHEMA_RESOURCE).text();
	}

	/**
	 * Builds the request that asks the contract author for the altered texts. The request holds the assertion's text with
	 * its requirement and evidence scope, and no evaluator trial and no test case. If CAT refuses the author's output,
	 * the request sends the refusal as one more turn of the session.
	 *
	 * @param directory the existing, empty directory that the session works in
	 * @param profile   the profile that the contract author's sessions run in
	 * @param assertion the evaluated assertion, with the text that the altered texts are written from
	 * @return the request
	 * @throws NullPointerException if any argument is null
	 */
	public SessionRequest request(Path directory, TrialProfile profile, EvaluatedAssertion assertion)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		String turn = prompt.render(assertion);
		FollowUp correct = correction.followUp(result -> read(result, assertion.assertion().statement()));
		return new SessionRequest(SessionRole.ALTERED_TEXT_AUTHOR, Part.DEVELOPMENT, directory, List.of(turn),
			List.of(), TIME_LIMIT, profile, TestWorkspace.NONE, List.of(), Optional.of(correct));
	}

	/**
	 * Reads and checks the altered texts of the session's final response.
	 *
	 * @param result  the completed session
	 * @param current the assertion text that the altered texts were written from
	 * @return the altered texts, in the order that the response gives them
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the response is not one JSON object of the schema, an altered text equals the
	 *                              current text, or two altered texts or two conditions are equal
	 */
	public List<AlteredText> read(SessionResult.Completed result, String current) throws IOException
	{
		requireThat(result, "result").isNotNull();
		requireThat(current, "current").isNotNull();
		ObjectNode output = responses.parseFinalResponse(result).orElse(null);
		if (output == null)
			throw new IOException("The final response of the altered-text session is not one JSON object");
		List<String> violations = schema.violations(output);
		if (!violations.isEmpty())
		{
			throw new IOException("The altered texts do not satisfy the result schema: " +
				String.join("; ", violations));
		}
		Set<String> texts = new HashSet<>();
		Set<String> conditions = new HashSet<>();
		List<AlteredText> altered = new ArrayList<>();
		for (JsonNode node : output.get("altered_texts"))
		{
			AlteredText text = new AlteredText(node.get("condition").asString(),
				EnumNames.parse(node.get("change").asString(), AlteredText.Kind.class), node.get("text").asString());
			String stripped = text.text().strip();
			if (stripped.equals(current.strip()))
			{
				throw new IOException("The altered text for the condition '" + text.condition() + "' must differ from " +
					"the assertion's text");
			}
			if (!texts.add(stripped))
				throw new IOException("The altered text for the condition '" + text.condition() + "' appears twice");
			if (!conditions.add(text.condition().strip()))
				throw new IOException("The condition '" + text.condition() + "' appears twice");
			altered.add(text);
		}
		return altered;
	}
}
