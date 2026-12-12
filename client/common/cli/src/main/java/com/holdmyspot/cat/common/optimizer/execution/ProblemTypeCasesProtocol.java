package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.SchemaValidator;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds the contract author's requests to write the problem type cases of a problem type and to replace voided ones,
 * and reads and checks the cases that its final response holds. CAT, not the author, assigns the identifiers of the
 * cases.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class ProblemTypeCasesProtocol
{
	private static final String RESOURCES = "/optimizer/tier-mapping/";
	private static final Duration TIME_LIMIT = Duration.ofMinutes(30);
	private static final String REPLACEMENT_SUFFIX = "-r1";
	private final JsonMapper json;
	private final PromptTemplate writePrompt;
	private final PromptTemplate replacePrompt;
	private final PromptTemplate correctionPrompt;
	private final JsonResponse responses;

	/**
	 * Creates the protocol.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if a packaged prompt or schema cannot be read
	 */
	public ProblemTypeCasesProtocol(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.json = json;
		this.writePrompt = PromptTemplate.load(RESOURCES + "problem-type-cases.md");
		this.replacePrompt = PromptTemplate.load(RESOURCES + "problem-type-case-replacements.md");
		this.correctionPrompt = PromptTemplate.load(RESOURCES + "problem-type-cases-correction.md");
		this.responses = new JsonResponse(json);
	}

	/**
	 * Returns the schema that the author's final response must satisfy.
	 *
	 * @param problemType  the problem type
	 * @param least the fewest cases
	 * @param most  the most cases
	 * @return the schema, whose answers are the two answers of the problem type and whose input names are the problem
	 *     type's
	 * @throws NullPointerException if {@code problemType} is null
	 * @throws UncheckedIOException if the packaged schema cannot be read
	 */
	public static String resultSchema(TierProblemType problemType, int least, int most)
	{
		requireThat(problemType, "problemType").isNotNull();
		JsonMapper mapper = JsonMapper.builder().build();
		JsonNode schema = mapper.readTree(PromptTemplate.load(RESOURCES + "problem-type-cases.schema.json").text());
		ObjectNode cases = (ObjectNode) schema.get("properties").get("cases");
		cases.put("minItems", least);
		cases.put("maxItems", most);
		ObjectNode itemProperties = (ObjectNode) cases.get("items").get("properties");
		itemProperties.putObject("correct_answer").
			put("description", "The answer of a correct session.").
			putArray("enum").add(problemType.label()).add(problemType.otherAnswer());
		ObjectNode input = (ObjectNode) itemProperties.get("input");
		input.put("additionalProperties", false);
		ArrayNode required = input.putArray("required");
		ObjectNode properties = input.putObject("properties");
		for (String name : problemType.inputNames().stream().sorted().toList())
		{
			required.add(name);
			properties.putObject(name).put("type", "string").put("pattern", "\\S");
		}
		return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(schema);
	}

	/**
	 * Builds the request that asks for the problem type cases of a problem type. If the author's response is refused,
	 * the session sends one more turn that gives the author the refusal's text and asks for the complete corrected
	 * response.
	 *
	 * @param directory the existing, empty directory that the session works in
	 * @param profile   the profile that the contract author's sessions run in
	 * @param problemType      the problem type
	 * @return the request
	 * @throws NullPointerException if any argument is null
	 * @throws UncheckedIOException if a packaged description cannot be read
	 */
	public SessionRequest writeRequest(Path directory, TrialProfile profile, TierProblemType problemType)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		requireThat(problemType, "problemType").isNotNull();
		String turn = writePrompt.fill(Map.of(
			"problem_type", problemType.label(),
			"other_answer", problemType.otherAnswer(),
			"problem_type_description", description(problemType),
			"input_description", inputDescription(problemType),
			"minimum", String.valueOf(ProblemTypeCases.MINIMUM),
			"maximum", String.valueOf(ProblemTypeCases.MAXIMUM),
			"per_side", String.valueOf(ProblemTypeCases.MINIMUM_PER_SIDE),
			"result_schema", resultSchema(problemType, ProblemTypeCases.MINIMUM, ProblemTypeCases.MAXIMUM)));
		return request(directory, profile, turn, result -> readCases(result, problemType));
	}

	/**
	 * Builds the request that asks for a replacement of each voided case. The request holds no tier's answer. If the
	 * author's response is refused, the session sends one more turn that gives the author the refusal's text and asks for
	 * the complete corrected response.
	 *
	 * @param directory the existing, empty directory that the session works in
	 * @param profile   the profile that the contract author's sessions run in
	 * @param problemType      the problem type
	 * @param voided    the voided cases
	 * @return the request
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code voided} is empty
	 * @throws UncheckedIOException     if a packaged description cannot be read
	 */
	public SessionRequest replaceRequest(Path directory, TrialProfile profile, TierProblemType problemType,
		List<ProblemTypeCase> voided)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		requireThat(problemType, "problemType").isNotNull();
		requireThat(voided, "voided").isNotEmpty();
		ArrayNode array = json.createArrayNode();
		for (ProblemTypeCase problemTypeCase : voided)
		{
			ObjectNode item = array.addObject().
				put("id", problemTypeCase.id()).
				put("correct_answer", problemTypeCase.correctAnswer());
			ObjectNode input = item.putObject("input");
			new TreeMap<>(problemTypeCase.input()).forEach(input::put);
		}
		String turn = replacePrompt.fill(Map.of(
			"problem_type", problemType.label(),
			"other_answer", problemType.otherAnswer(),
			"problem_type_description", description(problemType),
			"input_description", inputDescription(problemType),
			"voided", json.writerWithDefaultPrettyPrinter().writeValueAsString(array),
			"result_schema", resultSchema(problemType, voided.size(), voided.size())));
		return request(directory, profile, turn, result -> readReplacements(result, problemType, voided));
	}

	/**
	 * Reads and checks the problem type cases of the author's final response.
	 *
	 * @param result the completed session
	 * @param problemType   the problem type
	 * @return the cases, whose identifiers are {@code case-1}, {@code case-2} and so on, in the author's order
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the response is not one JSON object of the schema, a case's input does not suit
	 *                              the role's prompt, or the cases do not have enough of each correct answer
	 */
	public ProblemTypeCases readCases(SessionResult.Completed result, TierProblemType problemType) throws IOException
	{
		requireThat(result, "result").isNotNull();
		requireThat(problemType, "problemType").isNotNull();
		JsonNode array = items(result, problemType, ProblemTypeCases.MINIMUM, ProblemTypeCases.MAXIMUM);
		List<ProblemTypeCase> cases = new ArrayList<>();
		for (int i = 0; i < array.size(); ++i)
			cases.add(readCase(array.get(i), problemType, "case-" + (i + 1)));
		try
		{
			return new ProblemTypeCases(problemType, cases);
		}
		catch (IllegalArgumentException e)
		{
			throw new IOException("The problem type cases of " + problemType.label() + " are invalid: " + e.getMessage(), e);
		}
	}

	/**
	 * Reads and checks the replacements of the author's final response.
	 *
	 * @param result the completed session
	 * @param problemType   the problem type
	 * @param voided the voided cases that the author replaced
	 * @return the replacements, in the order of {@code voided}, each with the identifier of the case that it replaces
	 *         followed by {@code -r1}
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the response is not one JSON object of the schema with one replacement for each
	 *                              voided case, a replacement's input does not suit the role's prompt, or a replacement's
	 *                              correct answer differs from the voided case's
	 */
	public List<ProblemTypeCase> readReplacements(SessionResult.Completed result, TierProblemType problemType,
		List<ProblemTypeCase> voided)
		throws IOException
	{
		requireThat(result, "result").isNotNull();
		requireThat(problemType, "problemType").isNotNull();
		requireThat(voided, "voided").isNotEmpty();
		JsonNode array = items(result, problemType, voided.size(), voided.size());
		List<ProblemTypeCase> replacements = new ArrayList<>();
		for (int i = 0; i < array.size(); ++i)
		{
			ProblemTypeCase original = voided.get(i);
			ProblemTypeCase replacement = readCase(array.get(i), problemType, original.id() + REPLACEMENT_SUFFIX);
			if (!replacement.correctAnswer().equals(original.correctAnswer()))
			{
				throw new IOException("The replacement " + (i + 1) + " has the correct answer '" +
					replacement.correctAnswer() + "', but the case '" + original.id() + "' that it replaces has '" +
					original.correctAnswer() + "'");
			}
			replacements.add(replacement);
		}
		return replacements;
	}

	/**
	 * Builds a request for the contract author. The request's one correction turn gives the author the text of the
	 * refusal that reading its response ends with, and sends nothing if the response is valid.
	 *
	 * @param directory the directory that the session works in
	 * @param profile   the author's profile
	 * @param turn      the prompt
	 * @param reading   reads the author's response, and refuses it if it is not valid
	 * @return the request
	 */
	private SessionRequest request(Path directory, TrialProfile profile, String turn, Reading reading)
	{
		FollowUp correct = result ->
		{
			try
			{
				reading.read(result);
				return Optional.empty();
			}
			catch (IOException e)
			{
				return Optional.of(correctionPrompt.fill(Map.of("refusal", e.getMessage())));
			}
		};
		return new SessionRequest(SessionRole.EVALUATOR_TRIALS_AUTHOR, Part.DEVELOPMENT, directory, List.of(turn),
			List.of(), TIME_LIMIT, profile, TestWorkspace.NONE, List.of(), Optional.of(correct));
	}

	/**
	 * Returns the description of a problem type.
	 *
	 * @param problemType the problem type
	 * @return the text
	 */
	private static String description(TierProblemType problemType)
	{
		return PromptTemplate.load(RESOURCES + "problem-types/" + problemType.label() + ".txt").text().strip();
	}

	/**
	 * Returns the description of the input that a problem type's role takes.
	 *
	 * @param problemType the problem type
	 * @return the text
	 */
	private static String inputDescription(TierProblemType problemType)
	{
		String name = "trial-failure-classifier";
		if (problemType.role() == RoleAgent.ASSERTION_LINTER)
			name = "assertion-linter";
		return PromptTemplate.load(RESOURCES + "inputs/" + name + ".txt").text().strip();
	}

	/**
	 * Returns the cases array of a final response after the schema accepted it.
	 *
	 * @param result the completed session
	 * @param problemType   the problem type
	 * @param least  the fewest cases
	 * @param most   the most cases
	 * @return the array
	 * @throws IOException if the response is not one JSON object that satisfies the schema
	 */
	private JsonNode items(SessionResult.Completed result, TierProblemType problemType, int least,
		int most) throws IOException
	{
		ObjectNode output = responses.parseFinalResponse(result).orElse(null);
		if (output == null)
			throw new IOException("The final response of the problem type cases session is not one JSON object");
		List<String> violations = new SchemaValidator(json.readTree(resultSchema(problemType, least, most))).
			violations(output);
		if (!violations.isEmpty())
			throw new IOException("The problem type cases do not satisfy the result schema: " + String.join("; ",
				violations));
		return output.get("cases");
	}

	/**
	 * Reads one case after the schema accepted it.
	 *
	 * @param node the case's JSON
	 * @param problemType the problem type
	 * @param id   the identifier to give the case
	 * @return the case
	 * @throws IOException if an input does not suit the role's prompt
	 */
	private ProblemTypeCase readCase(JsonNode node, TierProblemType problemType, String id) throws IOException
	{
		Map<String, String> input = new TreeMap<>();
		node.get("input").propertyNames().forEach(name -> input.put(name, node.get("input").get(name).asString()));
		requireInput(problemType, id, input);
		return new ProblemTypeCase(id, node.get("correct_answer").asString(), input);
	}

	/**
	 * Requires the texts of an input to be what the role's prompt takes.
	 *
	 * @param problemType  the problem type
	 * @param id    the case's identifier
	 * @param input the case's texts
	 * @throws IOException if a text is not the JSON that the prompt expects
	 */
	private void requireInput(TierProblemType problemType, String id, Map<String, String> input) throws IOException
	{
		String where = "The problem type case '" + id + "' of " + problemType.label() + " ";
		if (problemType.role() == RoleAgent.ASSERTION_LINTER)
		{
			JsonNode assertions = parse(input.get("assertions"), where, "assertions");
			if (!assertions.isArray() || assertions.isEmpty())
				throw new IOException(where + "has `assertions` that is not a non-empty JSON array");
			Set<String> ids = new HashSet<>();
			for (JsonNode assertion : assertions)
			{
				if (!assertion.isObject() || !text(assertion, "id") || !text(assertion, "statement"))
					throw new IOException(where + "has an assertion without an `id` and a `statement`");
				if (!ids.add(assertion.get("id").asString()))
					throw new IOException(where + "has two assertions with the id '" + assertion.get("id").asString() + "'");
			}
			return;
		}
		if (!parse(input.get("test_case"), where, "test_case").isObject())
			throw new IOException(where + "has a `test_case` that is not a JSON object");
		requireArray(parse(input.get("responses"), where, "responses"), where, "responses", true);
		requireArray(parse(input.get("tool_results"), where, "tool_results"), where, "tool_results", false);
	}

	/**
	 * Requires a JSON array.
	 *
	 * @param node    the value
	 * @param where   names the case
	 * @param name    the input's name
	 * @param nesting whether each element must be an array
	 * @throws IOException if the value is not such an array
	 */
	private static void requireArray(JsonNode node, String where, String name, boolean nesting) throws IOException
	{
		if (!node.isArray())
			throw new IOException(where + "has `" + name + "` that is not a JSON array");
		if (nesting)
		{
			for (JsonNode element : node)
			{
				if (!element.isArray())
					throw new IOException(where + "has `" + name + "` that is not an array of arrays");
			}
		}
	}

	/**
	 * Parses an input's text as JSON.
	 *
	 * @param text  the text
	 * @param where names the case
	 * @param name  the input's name
	 * @return the value
	 * @throws IOException if the text is not JSON
	 */
	private JsonNode parse(String text, String where, String name) throws IOException
	{
		try
		{
			return json.readTree(text);
		}
		catch (JacksonException e)
		{
			throw new IOException(where + "has `" + name + "` that is not JSON: " + e.getOriginalMessage(), e);
		}
	}

	/**
	 * Indicates whether an object has a non-blank text.
	 *
	 * @param object the object
	 * @param name   the name of the value
	 * @return {@code true} if the value is a string with a character other than whitespace
	 */
	private static boolean text(JsonNode object, String name)
	{
		JsonNode value = object.get(name);
		return value != null && value.isString() && !value.asString().isBlank();
	}

	/**
	 * Reads the author's response.
	 */
	@FunctionalInterface
	private interface Reading
	{
		/**
		 * Reads and checks a response.
		 *
		 * @param result the completed session
		 * @throws IOException if the response is refused
		 */
		void read(SessionResult.Completed result) throws IOException;
	}
}
