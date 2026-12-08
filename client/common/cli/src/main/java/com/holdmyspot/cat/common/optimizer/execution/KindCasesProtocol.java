package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.KindCase;
import com.holdmyspot.cat.common.optimizer.contract.KindCases;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.SchemaValidator;
import com.holdmyspot.cat.common.optimizer.contract.TierKind;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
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
import java.util.Set;
import java.util.TreeMap;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds the contract author's requests to write the kind cases of a kind and to replace voided ones, and reads and
 * checks the cases that its final response holds. CAT, not the author, assigns the identifiers of the cases.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class KindCasesProtocol
{
	private static final String RESOURCES = "/optimizer/tier-mapping/";
	private static final Duration TIME_LIMIT = Duration.ofMinutes(30);
	private static final String REPLACEMENT_SUFFIX = "-r1";
	private final JsonMapper json;
	private final PromptTemplate writePrompt;
	private final PromptTemplate replacePrompt;
	private final JsonResponse responses;

	/**
	 * Creates the protocol.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if a packaged prompt or schema cannot be read
	 */
	public KindCasesProtocol(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.json = json;
		this.writePrompt = PromptTemplate.load(RESOURCES + "kind-cases.md");
		this.replacePrompt = PromptTemplate.load(RESOURCES + "kind-case-replacements.md");
		this.responses = new JsonResponse(json);
	}

	/**
	 * Returns the schema that the author's final response must satisfy.
	 *
	 * @param kind  the kind
	 * @param least the fewest cases
	 * @param most  the most cases
	 * @return the schema, whose answers are the two answers of the kind and whose input names are the kind's
	 * @throws NullPointerException if {@code kind} is null
	 * @throws UncheckedIOException if the packaged schema cannot be read
	 */
	public static String resultSchema(TierKind kind, int least, int most)
	{
		requireThat(kind, "kind").isNotNull();
		JsonMapper mapper = JsonMapper.builder().build();
		JsonNode schema = mapper.readTree(PromptTemplate.load(RESOURCES + "kind-cases.schema.json").text());
		ObjectNode cases = (ObjectNode) schema.get("properties").get("cases");
		cases.put("minItems", least);
		cases.put("maxItems", most);
		ObjectNode itemProperties = (ObjectNode) cases.get("items").get("properties");
		itemProperties.putObject("correct_answer").
			put("description", "The answer of a correct session.").
			putArray("enum").add(kind.label()).add(kind.otherAnswer());
		ObjectNode input = (ObjectNode) itemProperties.get("input");
		input.put("additionalProperties", false);
		ArrayNode required = input.putArray("required");
		ObjectNode properties = input.putObject("properties");
		for (String name : kind.inputNames().stream().sorted().toList())
		{
			required.add(name);
			properties.putObject(name).put("type", "string").put("pattern", "\\S");
		}
		return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(schema);
	}

	/**
	 * Builds the request that asks for the kind cases of a kind.
	 *
	 * @param directory the existing, empty directory that the session works in
	 * @param profile   the profile that the contract author's sessions run in
	 * @param kind      the kind
	 * @return the request
	 * @throws NullPointerException if any argument is null
	 * @throws UncheckedIOException if a packaged description cannot be read
	 */
	public SessionRequest writeRequest(Path directory, TrialProfile profile, TierKind kind)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		requireThat(kind, "kind").isNotNull();
		String turn = writePrompt.fill(Map.of(
			"kind", kind.label(),
			"other_answer", kind.otherAnswer(),
			"kind_description", description(kind),
			"input_description", inputDescription(kind),
			"minimum", String.valueOf(KindCases.MINIMUM),
			"maximum", String.valueOf(KindCases.MAXIMUM),
			"per_side", String.valueOf(KindCases.MINIMUM_PER_SIDE),
			"result_schema", resultSchema(kind, KindCases.MINIMUM, KindCases.MAXIMUM)));
		return request(directory, profile, turn);
	}

	/**
	 * Builds the request that asks for a replacement of each voided case. The request holds no tier's answer.
	 *
	 * @param directory the existing, empty directory that the session works in
	 * @param profile   the profile that the contract author's sessions run in
	 * @param kind      the kind
	 * @param voided    the voided cases
	 * @return the request
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code voided} is empty
	 * @throws UncheckedIOException     if a packaged description cannot be read
	 */
	public SessionRequest replaceRequest(Path directory, TrialProfile profile, TierKind kind, List<KindCase> voided)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		requireThat(kind, "kind").isNotNull();
		requireThat(voided, "voided").isNotEmpty();
		ArrayNode array = json.createArrayNode();
		for (KindCase kindCase : voided)
		{
			ObjectNode item = array.addObject().
				put("id", kindCase.id()).
				put("correct_answer", kindCase.correctAnswer());
			ObjectNode input = item.putObject("input");
			new TreeMap<>(kindCase.input()).forEach(input::put);
		}
		String turn = replacePrompt.fill(Map.of(
			"kind", kind.label(),
			"other_answer", kind.otherAnswer(),
			"kind_description", description(kind),
			"input_description", inputDescription(kind),
			"voided", json.writerWithDefaultPrettyPrinter().writeValueAsString(array),
			"result_schema", resultSchema(kind, voided.size(), voided.size())));
		return request(directory, profile, turn);
	}

	/**
	 * Reads and checks the kind cases of the author's final response.
	 *
	 * @param result the completed session
	 * @param kind   the kind
	 * @return the cases, whose identifiers are {@code case-1}, {@code case-2} and so on, in the author's order
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the response is not one JSON object of the schema, a case's input does not suit
	 *                              the role's prompt, or the cases do not have enough of each correct answer
	 */
	public KindCases readCases(SessionResult.Completed result, TierKind kind) throws IOException
	{
		requireThat(result, "result").isNotNull();
		requireThat(kind, "kind").isNotNull();
		JsonNode array = items(result, kind, KindCases.MINIMUM, KindCases.MAXIMUM);
		List<KindCase> cases = new ArrayList<>();
		for (int i = 0; i < array.size(); ++i)
			cases.add(readCase(array.get(i), kind, "case-" + (i + 1)));
		try
		{
			return new KindCases(kind, cases);
		}
		catch (IllegalArgumentException e)
		{
			throw new IOException("The kind cases of " + kind.label() + " are invalid: " + e.getMessage(), e);
		}
	}

	/**
	 * Reads and checks the replacements of the author's final response.
	 *
	 * @param result the completed session
	 * @param kind   the kind
	 * @param voided the voided cases that the author replaced
	 * @return the replacements, in the order of {@code voided}, each with the identifier of the case that it replaces
	 *         followed by {@code -r1}
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the response is not one JSON object of the schema with one replacement for each
	 *                              voided case, a replacement's input does not suit the role's prompt, or a replacement's
	 *                              correct answer differs from the voided case's
	 */
	public List<KindCase> readReplacements(SessionResult.Completed result, TierKind kind, List<KindCase> voided)
		throws IOException
	{
		requireThat(result, "result").isNotNull();
		requireThat(kind, "kind").isNotNull();
		requireThat(voided, "voided").isNotEmpty();
		JsonNode array = items(result, kind, voided.size(), voided.size());
		List<KindCase> replacements = new ArrayList<>();
		for (int i = 0; i < array.size(); ++i)
		{
			KindCase original = voided.get(i);
			KindCase replacement = readCase(array.get(i), kind, original.id() + REPLACEMENT_SUFFIX);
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
	 * Builds a request for the contract author.
	 *
	 * @param directory the directory that the session works in
	 * @param profile   the author's profile
	 * @param turn      the prompt
	 * @return the request
	 */
	private static SessionRequest request(Path directory, TrialProfile profile, String turn)
	{
		return new SessionRequest(SessionRole.MADE_UP_TRIALS_AUTHOR, Part.DEVELOPMENT, directory, List.of(turn),
			List.of(), TIME_LIMIT, profile);
	}

	/**
	 * Returns the description of a kind.
	 *
	 * @param kind the kind
	 * @return the text
	 */
	private static String description(TierKind kind)
	{
		return PromptTemplate.load(RESOURCES + "kinds/" + kind.label() + ".txt").text().strip();
	}

	/**
	 * Returns the description of the input that a kind's role takes.
	 *
	 * @param kind the kind
	 * @return the text
	 */
	private static String inputDescription(TierKind kind)
	{
		String name = "trial-failure-classifier";
		if (kind.role() == RoleAgent.ASSERTION_LINTER)
			name = "assertion-linter";
		return PromptTemplate.load(RESOURCES + "inputs/" + name + ".txt").text().strip();
	}

	/**
	 * Returns the cases array of a final response after the schema accepted it.
	 *
	 * @param result the completed session
	 * @param kind   the kind
	 * @param least  the fewest cases
	 * @param most   the most cases
	 * @return the array
	 * @throws IOException if the response is not one JSON object that satisfies the schema
	 */
	private JsonNode items(SessionResult.Completed result, TierKind kind, int least, int most) throws IOException
	{
		ObjectNode output = responses.parseFinalResponse(result).orElse(null);
		if (output == null)
			throw new IOException("The final response of the kind cases session is not one JSON object");
		List<String> violations = new SchemaValidator(json.readTree(resultSchema(kind, least, most))).violations(output);
		if (!violations.isEmpty())
			throw new IOException("The kind cases do not satisfy the result schema: " + String.join("; ", violations));
		return output.get("cases");
	}

	/**
	 * Reads one case after the schema accepted it.
	 *
	 * @param node the case's JSON
	 * @param kind the kind
	 * @param id   the identifier to give the case
	 * @return the case
	 * @throws IOException if an input does not suit the role's prompt
	 */
	private KindCase readCase(JsonNode node, TierKind kind, String id) throws IOException
	{
		Map<String, String> input = new TreeMap<>();
		node.get("input").propertyNames().forEach(name -> input.put(name, node.get("input").get(name).asString()));
		requireInput(kind, id, input);
		return new KindCase(id, node.get("correct_answer").asString(), input);
	}

	/**
	 * Requires the texts of an input to be what the role's prompt takes.
	 *
	 * @param kind  the kind
	 * @param id    the case's identifier
	 * @param input the case's texts
	 * @throws IOException if a text is not the JSON that the prompt expects
	 */
	private void requireInput(TierKind kind, String id, Map<String, String> input) throws IOException
	{
		String where = "The kind case '" + id + "' of " + kind.label() + " ";
		if (kind.role() == RoleAgent.ASSERTION_LINTER)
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
}
