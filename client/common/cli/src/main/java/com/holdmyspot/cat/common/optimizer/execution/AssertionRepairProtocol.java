package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.SchemaValidator;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.prompt.AssertionRepairPrompt;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.JsonResponse;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds the contract author's request to repair an evaluated assertion's tuned text after a refusal analysis found
 * there the cause of refused evaluator answers, and reads and checks the text that its final response holds.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class AssertionRepairProtocol
{
	private static final String SCHEMA_RESOURCE = "/optimizer/evaluator-selection/assertion-repair.schema.json";
	private static final Duration TIME_LIMIT = Duration.ofMinutes(20);
	private final AssertionRepairPrompt prompt;
	private final JsonResponse responses;
	private final SchemaValidator schema;
	private final SelectionCorrection correction = new SelectionCorrection();

	/**
	 * A repaired text.
	 *
	 * @param assertionText the whole repaired text
	 * @param reason        what changed and why
	 */
	public record AssertionRepair(String assertionText, String reason)
	{
		/**
		 * Creates a repair.
		 *
		 * @param assertionText the whole repaired text
		 * @param reason        what changed and why
		 * @throws NullPointerException if any argument is null
		 */
		public AssertionRepair
		{
			requireThat(assertionText, "assertionText").isNotNull();
			requireThat(reason, "reason").isNotNull();
		}
	}

	/**
	 * Creates the protocol.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if a packaged prompt or schema cannot be read
	 */
	public AssertionRepairProtocol(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.prompt = new AssertionRepairPrompt(json);
		this.responses = new JsonResponse(json);
		this.schema = new SchemaValidator(json.readTree(resultSchema()));
	}

	/**
	 * Returns the schema that the repair session's final response must satisfy.
	 *
	 * @return the schema
	 * @throws UncheckedIOException if the packaged schema cannot be read
	 */
	public static String resultSchema()
	{
		return PromptTemplate.load(SCHEMA_RESOURCE).text();
	}

	/**
	 * Builds the request that asks the contract author for the repaired text. If CAT refuses the author's output, the
	 * request sends the refusal as one more turn of the session.
	 *
	 * @param directory the existing, empty directory that the session works in
	 * @param profile   the profile that the contract author's sessions run in
	 * @param assertion the evaluated assertion, with the text to repair
	 * @param analysis  the analysis that placed the cause in the text, as the analyst returned it
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases
	 * @return the request
	 * @throws NullPointerException if any argument is null
	 */
	public SessionRequest request(Path directory, TrialProfile profile, EvaluatedAssertion assertion, JsonNode analysis,
		PromptTest test, List<TestCase> cases)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		String turn = prompt.render(assertion, analysis, test, cases);
		String current = assertion.assertion().statement();
		FollowUp correct = correction.followUp(result -> read(result, current));
		return new SessionRequest(SessionRole.ASSERTION_REWRITER, Part.DEVELOPMENT, directory, List.of(turn),
			List.of(), TIME_LIMIT, profile, TestWorkspace.NONE, List.of(), Optional.of(correct));
	}

	/**
	 * Reads and checks the repaired text of the session's final response.
	 *
	 * @param result  the completed session
	 * @param current the text that was repaired
	 * @return the repair
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the response is not one JSON object of the schema, or its text equals the current
	 *                              text
	 */
	public AssertionRepair read(SessionResult.Completed result, String current) throws IOException
	{
		requireThat(result, "result").isNotNull();
		requireThat(current, "current").isNotNull();
		ObjectNode output = responses.parseFinalResponse(result).orElse(null);
		if (output == null)
			throw new IOException("The final response of the assertion repair session is not one JSON object");
		List<String> violations = schema.violations(output);
		if (!violations.isEmpty())
		{
			throw new IOException("The assertion repair does not satisfy the result schema: " +
				String.join("; ", violations));
		}
		String text = output.get("assertion_text").asString();
		if (text.strip().equals(current.strip()))
			throw new IOException("The repaired assertion_text must differ from the assertion's current text");
		return new AssertionRepair(text, output.get("reason").asString());
	}
}
