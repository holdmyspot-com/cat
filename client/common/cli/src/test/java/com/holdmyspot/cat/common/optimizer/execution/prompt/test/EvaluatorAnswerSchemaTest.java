package com.holdmyspot.cat.common.optimizer.execution.prompt.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.SchemaValidator;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.prompt.EvaluatorPrompt;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatorTemplate;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the schema that an evaluator session's harness holds the session's answer to, which {@link EvaluatorPrompt}
 * attaches to each evaluator request, against the answers that evaluators wrote and CAT refused.
 */
public final class EvaluatorAnswerSchemaTest
{
	private static final Path EFFECTS = Path.of("contract-evidence/trial/project");
	private static final String SECTION = "Turn 1\nTool: shell\nInput:\ntrue\nExit status: 0\nOutput:\ncomplete\n";
	/**
	 * The requirement and the assertion of the refused evaluator session that answered with the requirement's
	 * identifier.
	 */
	private static final Requirement SAVED = new Requirement("answer_saved_to_file", "Save the answer to a file.",
		"rules/answers.md", null, List.of("answer_not_saved"));
	private static final EvaluatedAssertion GOOD_ANSWER = new EvaluatedAssertion(new Assertion(
		"answer_file_is_good_answer", AssertionKind.EFFECT, null, "The answer file holds a good answer."), SAVED);
	/**
	 * Another assertion of the same test, which the evaluator was not asked to decide.
	 */
	private static final Requirement CONCISE = new Requirement("answer_is_concise", "Keep the answer short.",
		"rules/answers.md", null, List.of("answer_too_long"));
	private static final EvaluatedAssertion SHORT_ANSWER = new EvaluatedAssertion(new Assertion("answer_is_short",
		AssertionKind.GUARD, null, "The answer is at most three sentences."), CONCISE);
	private final JsonMapper json = JsonMapper.builder().build();
	private final EvaluatorPrompt prompt = new EvaluatorPrompt(json, Path.of("contract-evidence/evaluator"));

	/**
	 * Creates the test.
	 */
	public EvaluatorAnswerSchemaTest()
	{
	}

	/**
	 * Verifies that the schema of a session that decides one assertion refuses each form of answer that evaluator
	 * sessions wrote and CAT refused: the identifier of the assertion's requirement in place of the assertion's, with a
	 * pass and with a failure; an item for another assertion of the test beside the one asked; a failure that names no
	 * behavior; and two answers where one is asked.
	 */
	@Test
	public void refusesRecordedBadAnswers()
	{
		// Requirement: R-I220
		SchemaValidator schema = schema(List.of(GOOD_ANSWER));
		String asked = item("answer_file_is_good_answer", "pass", "The file holds the answer.", null);
		Map<String, String> answers = Map.of(
			"requirementIdPassed", output(item("answer_saved_to_file", "pass", "The file exists.", null)),
			"requirementIdFailed", output(item("answer_saved_to_file", "fail", "No file.", "answer_not_saved")),
			"otherAssertionBesideAsked", output(asked,
				item("answer_is_short", "pass", "The answer is short.", null)),
			"failedWithoutBehavior", output(item("answer_file_is_good_answer", "fail",
				"The answer is right, so it passes.", null)),
			"twoAnswers", "[" + output(item("answer_file_is_good_answer", "fail", "Wrong.", "answer_not_saved")) +
				"," + output(asked) + "]");
		for (Map.Entry<String, String> answer : answers.entrySet())
			requireThat(schema.violations(json.readTree(answer.getValue())), answer.getKey()).isNotEmpty();
	}

	/**
	 * Verifies that the schema accepts a pass, a failure through a behavior of the assertion's requirement and a failure
	 * through {@code other}, and that CAT reads a verdict from each answer that the schema accepts.
	 */
	@Test
	public void acceptsValidAnswers()
	{
		// Requirement: R-I220
		List<EvaluatedAssertion> decided = List.of(GOOD_ANSWER);
		SchemaValidator schema = schema(decided);
		List<String> answers = List.of(
			output(item("answer_file_is_good_answer", "pass", "The file holds the answer.", null)),
			output(item("answer_file_is_good_answer", "fail", "No file.", "answer_not_saved")),
			output(item("answer_file_is_good_answer", "fail", "The file holds a question.", "other")));
		for (int i = 0; i < answers.size(); ++i)
		{
			String answer = answers.get(i);
			requireThat(schema.violations(json.readTree(answer)), "violations" + i).isEmpty();
			requireThat(prompt.verdicts(completed(answer), decided), "verdicts" + i).isPresent();
		}
	}

	/**
	 * Verifies that the schema of a session that decides two assertions accepts one item for each in either order,
	 * and refuses an answer that leaves one out, adds a third item, names an assertion that was not asked, fails an
	 * assertion through a behavior of the other assertion's requirement, or passes an assertion with a behavior.
	 */
	@Test
	public void holdsEachItemToItsAssertion()
	{
		// Requirement: R-I220
		List<EvaluatedAssertion> decided = List.of(GOOD_ANSWER, SHORT_ANSWER);
		SchemaValidator schema = schema(decided);
		String good = item("answer_file_is_good_answer", "pass", "The file holds the answer.", null);
		String shortFailed = item("answer_is_short", "fail", "Five sentences.", "answer_too_long");
		List<String> accepted = List.of(output(good, shortFailed), output(shortFailed, good));
		for (int i = 0; i < accepted.size(); ++i)
		{
			String answer = accepted.get(i);
			requireThat(schema.violations(json.readTree(answer)), "acceptedViolations" + i).isEmpty();
			requireThat(prompt.verdicts(completed(answer), decided), "verdicts" + i).isPresent();
		}
		List<String> refused = List.of(
			output(good),
			output(good, shortFailed, good),
			output(good, item("answer_saved_to_file", "pass", "Saved.", null)),
			output(good, item("answer_is_short", "fail", "Five sentences.", "answer_not_saved")),
			output(good, item("answer_is_short", "pass", "Short.", "answer_too_long")),
			output(good, item("answer_is_short", "pass", " ", null)));
		for (int i = 0; i < refused.size(); ++i)
			requireThat(schema.violations(json.readTree(refused.get(i))), "refusedViolations" + i).isNotEmpty();
	}

	/**
	 * Verifies that a session that decides assertions of the response scope, which CAT asks through the response
	 * prompt, carries the same schema as a session of the actions scope that decides the same assertion.
	 */
	@Test
	public void bothScopesCarryTheSchema()
	{
		// Requirement: R-I220
		SessionRequest actions = request(profile(), List.of(GOOD_ANSWER));
		SessionRequest response = request(responseProfile(), List.of(scoped(GOOD_ANSWER, EvidenceScope.RESPONSE)));
		requireThat(actions.answerSchema(), "actions").isPresent();
		requireThat(response.answerSchema(), "response").isEqualTo(actions.answerSchema());
	}

	/**
	 * Verifies that the schema uses only what both providers accept for a schema that constrains an answer: an object
	 * at the root, every object closed to properties that it does not name and requiring each property that it names,
	 * and no keyword outside {@code type}, {@code properties}, {@code required}, {@code additionalProperties},
	 * {@code items}, {@code minItems}, {@code maxItems}, {@code anyOf}, {@code enum} and {@code pattern}.
	 */
	@Test
	public void staysInsideProviderSubset()
	{
		// Requirement: R-I220
		JsonNode root = json.readTree(request(profile(), List.of(GOOD_ANSWER, SHORT_ANSWER)).answerSchema().
			orElseThrow());
		requireThat(root.path("type").asString(), "root.type").isEqualTo("object");
		List<String> problems = new ArrayList<>();
		collectProblems(root, "$", problems);
		requireThat(problems, "problems").isEmpty();
	}

	/**
	 * Lists each place where a schema leaves the subset that both providers accept.
	 *
	 * @param schema   the schema
	 * @param location the schema's location
	 * @param problems receives each problem
	 */
	private static void collectProblems(JsonNode schema, String location, List<String> problems)
	{
		Set<String> allowed = Set.of("type", "properties", "required", "additionalProperties", "items", "minItems",
			"maxItems", "anyOf", "enum", "pattern");
		for (String keyword : schema.propertyNames())
		{
			if (!allowed.contains(keyword))
				problems.add(location + ": " + keyword);
		}
		JsonNode properties = schema.get("properties");
		if (properties != null)
		{
			if (!schema.path("additionalProperties").isBoolean() || schema.get("additionalProperties").asBoolean())
				problems.add(location + ": open object");
			Set<String> required = new HashSet<>();
			for (JsonNode name : schema.path("required"))
				required.add(name.asString());
			if (!required.equals(new HashSet<>(properties.propertyNames())))
				problems.add(location + ": required " + required + " differs from " + properties.propertyNames());
			for (String name : properties.propertyNames())
				collectProblems(properties.get(name), location + "." + name, problems);
		}
		if (schema.has("items"))
			collectProblems(schema.get("items"), location + "[]", problems);
		int index = 0;
		for (JsonNode branch : schema.path("anyOf"))
		{
			collectProblems(branch, location + "|" + index, problems);
			++index;
		}
	}

	/**
	 * Returns a validator of the schema that the request of a session deciding some assertions carries.
	 *
	 * @param decided the assertions that the session decides
	 * @return the validator
	 */
	private SchemaValidator schema(List<EvaluatedAssertion> decided)
	{
		return new SchemaValidator(json.readTree(request(profile(), decided).answerSchema().orElseThrow()));
	}

	/**
	 * Returns the request of an evaluator session.
	 *
	 * @param profile the evaluator profile
	 * @param decided the assertions that the session decides
	 * @return the request
	 */
	private SessionRequest request(AssertionEvaluatorProfile profile, List<EvaluatedAssertion> decided)
	{
		return prompt.request(profile, testCase(), completed("The answer is in answer.txt."), decided, List.of(),
			SECTION);
	}

	/**
	 * Returns the evaluator's output for the decided assertions.
	 *
	 * @param items the JSON of each assertion's decision
	 * @return the output
	 */
	private static String output(String... items)
	{
		return "{\"assertions\":[" + String.join(",", items) + "]}";
	}

	/**
	 * Returns the JSON of the evaluator's decision of one assertion.
	 *
	 * @param id        the assertion's identifier
	 * @param verdict   {@code pass} or {@code fail}
	 * @param rationale the evidence that decided it
	 * @param behavior  the behavior through which the trial failed it, or {@code null}
	 * @return the JSON
	 */
	private static String item(String id, String verdict, String rationale, String behavior)
	{
		String behaviorJson;
		if (behavior == null)
			behaviorJson = "null";
		else
			behaviorJson = "\"" + behavior + "\"";
		return "{\"id\":\"" + id + "\",\"verdict\":\"" + verdict + "\",\"rationale\":\"" + rationale +
			"\",\"behavior\":" + behaviorJson + "}";
	}

	/**
	 * Returns the frozen profile used by the tests.
	 *
	 * @return the profile
	 */
	private static AssertionEvaluatorProfile profile()
	{
		return new EvaluatorTemplate(JsonMapper.builder().build(), new TrialProfile("evaluator-model", "high")).
			profile("Save the answer.", "Pass only if the file holds a good answer.");
	}

	/**
	 * Returns the frozen profile used by the tests, with the packaged response prompt.
	 *
	 * @return the profile
	 */
	private static AssertionEvaluatorProfile responseProfile()
	{
		AssertionEvaluatorProfile frozen = profile();
		return new AssertionEvaluatorProfile(frozen.profile(), frozen.prompt(), frozen.rubric(), frozen.decisionRule(),
			frozen.resultSchema(), PromptTemplate.load("/optimizer/evaluator/response.md").text());
	}

	/**
	 * Returns an evaluated assertion that declares an evidence scope.
	 *
	 * @param evaluated the assertion
	 * @param scope     its scope
	 * @return the assertion with the scope
	 */
	private static EvaluatedAssertion scoped(EvaluatedAssertion evaluated, EvidenceScope scope)
	{
		Assertion assertion = evaluated.assertion();
		return new EvaluatedAssertion(new Assertion(assertion.id(), assertion.kind(), assertion.tool(),
			OnToolFailure.FAIL, assertion.statement(), null, scope), evaluated.requirement());
	}

	/**
	 * Returns a test case of the assertions.
	 *
	 * @return the test case
	 */
	private static DrawnTestCase testCase()
	{
		return new DrawnTestCase("answers", "answers", ContractFixtures.deleteDirectory("logs"),
			List.of("Answer the question."), "The answer is saved.", "generator", DrawStream.Kind.DEVELOPMENT, 4, false);
	}

	/**
	 * Supplies typed session evidence whose one turn ends with a reply, without starting a session or creating files.
	 *
	 * @param reply the reply
	 * @return the completed result
	 */
	private static SessionResult.Completed completed(String reply)
	{
		return new SessionResult.Completed(EFFECTS.resolveSibling("artifacts/transcript.jsonl"),
			List.of(List.of(reply)), EFFECTS, EFFECTS.resolveSibling("initial-project"), "model", null, null, List.of(),
			"none", List.of());
	}
}
