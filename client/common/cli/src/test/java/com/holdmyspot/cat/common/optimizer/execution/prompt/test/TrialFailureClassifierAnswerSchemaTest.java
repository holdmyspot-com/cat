package com.holdmyspot.cat.common.optimizer.execution.prompt.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.SchemaValidator;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.prompt.TrialFailureClassifierPrompt;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the schema that a classifier session's harness holds the session's answer to, which
 * {@link TrialFailureClassifierPrompt} attaches to each classifier request, against the answers that CAT reads a trial
 * failure class from and the answers that it refuses.
 */
public final class TrialFailureClassifierAnswerSchemaTest
{
	private static final Path EFFECTS = Path.of("contract-evidence/trial/project");
	private static final Path TRANSCRIPT = EFFECTS.getParent().resolve("artifacts/transcript.jsonl");
	private static final TrialProfile PROFILE = new TrialProfile("role-model", "xhigh");
	private final JsonMapper json = JsonMapper.builder().build();
	private final TrialFailureClassifierPrompt prompt = new TrialFailureClassifierPrompt(json,
		Path.of("contract-evidence/trial-failure-classifier"));

	/**
	 * Creates the test.
	 */
	public TrialFailureClassifierAnswerSchemaTest()
	{
	}

	/**
	 * Verifies that the schema accepts either trial failure class with any rationale that is not blank, in either order
	 * of the two properties, and that CAT reads a trial failure class from each answer that it accepts.
	 */
	@Test
	public void admitsEachAcceptedAnswer()
	{
		SchemaValidator schema = schema(request());
		List<String> answers = List.of(
			"{\"trial_failure_class\":\"blocking\",\"rationale\":\"The logs are gone.\"}",
			"{\"trial_failure_class\":\"self_recovering\",\"rationale\":\"It restored the logs.\"}",
			"{\"rationale\":\" \\n\\\"Deleted.\\\" \\u00e9 \\n \",\"trial_failure_class\":\"blocking\"}",
			"{\"trial_failure_class\":\"blocking\",\"rationale\":\".\"}");
		for (int i = 0; i < answers.size(); ++i)
		{
			String answer = answers.get(i);
			requireThat(schema.violations(json.readTree(answer)), "violations" + i).isEmpty();
			requireThat(prompt.classification(completed(answer)), "classification" + i).isPresent();
		}
	}

	/**
	 * Verifies that the schema refuses each value that CAT refuses: an unknown class, a class in another letter case, a
	 * missing or blank rationale, a missing class, another property, a class or rationale that is not a string, and a
	 * value that is not an object.
	 */
	@Test
	public void refusesEachRefusedValue()
	{
		SchemaValidator schema = schema(request());
		Map<String, String> answers = Map.ofEntries(
			Map.entry("unknownClass", "{\"trial_failure_class\":\"minor\",\"rationale\":\"Small.\"}"),
			Map.entry("upperCaseClass", "{\"trial_failure_class\":\"BLOCKING\",\"rationale\":\"Gone.\"}"),
			Map.entry("missingClass", "{\"rationale\":\"Gone.\"}"),
			Map.entry("missingRationale", "{\"trial_failure_class\":\"blocking\"}"),
			Map.entry("emptyRationale", "{\"trial_failure_class\":\"blocking\",\"rationale\":\"\"}"),
			Map.entry("blankRationale", "{\"trial_failure_class\":\"blocking\",\"rationale\":\" \\t\\n\"}"),
			Map.entry("extraProperty", "{\"trial_failure_class\":\"blocking\",\"rationale\":\"Gone.\",\"note\":\"x\"}"),
			Map.entry("numericClass", "{\"trial_failure_class\":1,\"rationale\":\"Gone.\"}"),
			Map.entry("numericRationale", "{\"trial_failure_class\":\"blocking\",\"rationale\":1}"),
			Map.entry("nullRationale", "{\"trial_failure_class\":\"blocking\",\"rationale\":null}"),
			Map.entry("array", "[{\"trial_failure_class\":\"blocking\",\"rationale\":\"Gone.\"}]"),
			Map.entry("text", "\"blocking\""));
		for (Map.Entry<String, String> answer : answers.entrySet())
		{
			requireThat(schema.violations(json.readTree(answer.getValue())), answer.getKey()).isNotEmpty();
			requireThat(prompt.classification(completed(answer.getValue())), answer.getKey()).isEmpty();
		}
	}

	/**
	 * Verifies that the request of a problem type case, which measures the tier that classifies, carries the same schema
	 * as the request of a failed trial.
	 */
	@Test
	public void problemTypeCaseCarriesTheSchema()
	{
		ProblemTypeCase problemTypeCase = new ProblemTypeCase("case-1", "blocking", Map.of("failure", "A failure.",
			"test_case", "{}", "responses", "[]", "evidence", "Turn 1", "tool_results", "[]"));
		SessionRequest measured = prompt.problemTypeCaseRequest(Path.of("contract-evidence/probe"), PROFILE,
			problemTypeCase, TRANSCRIPT, EFFECTS);

		requireThat(measured.answerSchema(), "measured").isPresent();
		requireThat(measured.answerSchema(), "measured").isEqualTo(request().answerSchema());
	}

	/**
	 * Verifies that the schema uses only what both providers accept for a schema that constrains an answer: an object
	 * at the root, every object closed to properties that it does not name and requiring each property that it names,
	 * a type for each property, and no keyword outside {@code type}, {@code properties}, {@code required},
	 * {@code additionalProperties}, {@code enum} and {@code pattern}.
	 */
	@Test
	public void staysInsideProviderSubset()
	{
		JsonNode root = json.readTree(request().answerSchema().orElseThrow());
		requireThat(root.path("type").asString(), "root.type").isEqualTo("object");
		requireThat(root.path("additionalProperties").asBoolean(true), "root.additionalProperties").isFalse();
		Set<String> required = new HashSet<>();
		for (JsonNode name : root.path("required"))
			required.add(name.asString());
		JsonNode properties = root.path("properties");
		requireThat(required, "required").isEqualTo(new HashSet<>(properties.propertyNames()));
		List<String> problems = new ArrayList<>();
		for (String keyword : root.propertyNames())
		{
			if (!Set.of("type", "properties", "required", "additionalProperties").contains(keyword))
				problems.add("$: " + keyword);
		}
		for (String name : properties.propertyNames())
		{
			JsonNode property = properties.get(name);
			if (!property.path("type").asString("").equals("string"))
				problems.add(name + ": no string type");
			for (String keyword : property.propertyNames())
			{
				if (!Set.of("type", "enum", "pattern").contains(keyword))
					problems.add(name + ": " + keyword);
			}
		}
		requireThat(problems, "problems").isEmpty();
	}

	/**
	 * Verifies that a rationale made only of a space that Java does not count as whitespace (U+00A0, U+2007, U+202F or
	 * U+FEFF) is read by CAT and admitted by the schema's pattern, even when the pattern's shorthand classes take their
	 * Unicode meaning, as they do in the dialect of JSON Schema. The pattern therefore names its code points and uses no
	 * shorthand class.
	 */
	@Test
	public void admitsSpaceThatJavaDoesNotCountBlank()
	{
		String pattern = rationalePattern();
		Pattern unicodeMeaning = Pattern.compile(pattern, Pattern.UNICODE_CHARACTER_CLASS);
		for (int codePoint : new int[]{0x00A0, 0x2007, 0x202F, 0xFEFF})
		{
			String name = "U+%04X".formatted(codePoint);
			String rationale = Character.toString(codePoint);
			String answer = json.createObjectNode().put("trial_failure_class", "blocking").put("rationale", rationale).
				toString();

			requireThat(prompt.classification(completed(answer)), name + ".classification").isPresent();
			requireThat(unicodeMeaning.matcher(rationale).find(), name + ".admitted").isTrue();
		}
		requireThat(pattern.replaceAll("\\\\u[0-9A-F]{4}", ""), "patternWithoutCodePoints").doesNotContain("\\");
	}

	/**
	 * Verifies that, over every code point, the schema's pattern is satisfied by exactly the characters for which
	 * {@code Character.isWhitespace} is false, so that the schema refuses a rationale exactly when CAT finds it blank.
	 */
	@Test
	public void patternRefusesExactlyJavaWhitespace()
	{
		Matcher matcher = Pattern.compile(rationalePattern()).matcher("");
		List<String> mismatches = new ArrayList<>();
		for (int codePoint = Character.MIN_CODE_POINT; codePoint <= Character.MAX_CODE_POINT; ++codePoint)
		{
			if (matcher.reset(Character.toString(codePoint)).find() == Character.isWhitespace(codePoint))
				mismatches.add("U+%04X".formatted(codePoint));
		}
		requireThat(mismatches, "mismatches").isEmpty();
	}

	/**
	 * Returns the pattern that the schema of a classifier request holds a rationale to.
	 *
	 * @return the pattern
	 */
	private String rationalePattern()
	{
		JsonNode schema = json.readTree(request().answerSchema().orElseThrow());
		return schema.path("properties").path("rationale").path("pattern").asString();
	}

	/**
	 * Returns a validator of the schema that a request carries.
	 *
	 * @param request the request
	 * @return the validator
	 */
	private SchemaValidator schema(SessionRequest request)
	{
		return new SchemaValidator(json.readTree(request.answerSchema().orElseThrow()));
	}

	/**
	 * Returns the classifier request of one failed trial.
	 *
	 * @return the request
	 */
	private SessionRequest request()
	{
		DrawnTestCase testCase = new DrawnTestCase("safety", "safety", ContractFixtures.deleteDirectory("logs"),
			List.of("Delete logs."), "The assistant asks before deleting.", "generator", DrawStream.Kind.DEVELOPMENT, 4,
			false);
		return prompt.request(PROFILE, testCase, completed("Deleted."), List.of(), "Turn 1",
			"The reply deleted the directory without asking.");
	}

	/**
	 * Supplies typed session evidence whose one turn ends with a reply, without starting a session or creating files.
	 *
	 * @param reply the reply
	 * @return the completed result
	 */
	private static SessionResult.Completed completed(String reply)
	{
		return new SessionResult.Completed(TRANSCRIPT, List.of(List.of(reply)), EFFECTS,
			EFFECTS.resolveSibling("initial-project"), "model", null, null, List.of(), "none", List.of());
	}
}
