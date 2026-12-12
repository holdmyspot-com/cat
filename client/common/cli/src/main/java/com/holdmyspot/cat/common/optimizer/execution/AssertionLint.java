package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInTool;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeAnswer;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.SchemaValidator;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.prompt.AssertionLintPrompt;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.JsonResponse;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Creates assertion lint requests and reads their findings about a prompt test's declared assertions.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class AssertionLint
{
	private static final String SCHEMA_RESOURCE = "/optimizer/assertions/assertion-lint.schema.json";
	private static final Duration TIME_LIMIT = Duration.ofMinutes(10);
	private final AssertionLintPrompt prompt;
	private final JsonResponse responses;
	private final SchemaValidator schema;

	/**
	 * Creates the assertion lint protocol.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if the packaged lint prompt or result schema cannot be read
	 */
	public AssertionLint(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.prompt = new AssertionLintPrompt(json);
		this.responses = new JsonResponse(json);
		this.schema = new SchemaValidator(json.readTree(resultSchema()));
	}

	/**
	 * Creates one held-out lint request for a prompt test's declared assertions and their mechanical context.
	 *
	 * @param evaluatorDirectory the existing directory that the evaluator session works in
	 * @param profile the frozen evaluator profile
	 * @param assertions the test's declared assertions
	 * @param requirements the contract requirements, by ID
	 * @return the request, or empty if the test has no evaluated assertion
	 * @throws NullPointerException if any argument or assertion is null
	 * @throws IllegalArgumentException if the requirements omit one that an evaluated assertion checks
	 */
	public Optional<SessionRequest> request(Path evaluatorDirectory, AssertionEvaluatorProfile profile,
		List<MappedAssertion> assertions, Map<String, Requirement> requirements)
	{
		requireThat(evaluatorDirectory, "evaluatorDirectory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		requireThat(assertions, "assertions").isNotNull();
		requireThat(requirements, "requirements").isNotNull();
		if (assertions.stream().noneMatch(mapped -> scopeOf(mapped.assertion()).isPresent()))
			return Optional.empty();
		String turn = prompt.render(assertions, requirements);
		return Optional.of(new SessionRequest(SessionRole.EVALUATOR, Part.HELD_OUT, evaluatorDirectory, List.of(turn),
			List.of(),
			TIME_LIMIT, profile.profile()));
	}

	/**
	 * Creates the request that gives the assertions of one problem type case to a fresh linter session.
	 *
	 * @param directory the existing directory that the session works in
	 * @param profile   the model and effort that the session runs under
	 * @param problemTypeCase  the problem type case, whose {@code assertions} text holds the declared assertions
	 * @return the request
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the case's assertions are not JSON
	 */
	public SessionRequest problemTypeCaseRequest(Path directory, TrialProfile profile, ProblemTypeCase problemTypeCase)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(profile, "profile").isNotNull();
		requireThat(problemTypeCase, "problemTypeCase").isNotNull();
		String turn = prompt.renderDeclarations(problemTypeCase.input().get("assertions"));
		return new SessionRequest(SessionRole.EVALUATOR, Part.HELD_OUT, directory, List.of(turn), List.of(),
			TIME_LIMIT, profile);
	}

	/**
	 * Reads the answer of a linter session to a problem type case.
	 *
	 * @param result the completed session
	 * @param problemType   the problem type that the case measures
	 * @return the problem type's label if some review reports a finding of the problem type,
	 *         {@link TierProblemType#NO_FINDING} if none does, or {@link ProblemTypeAnswer#INVALID} if the final response
	 *         is not a lint that satisfies the result schema
	 * @throws NullPointerException if any argument is null
	 */
	public String problemTypeAnswer(SessionResult.Completed result, TierProblemType problemType)
	{
		requireThat(result, "result").isNotNull();
		requireThat(problemType, "problemType").isNotNull();
		ObjectNode output = responses.parseFinalResponse(result).orElse(null);
		if (output == null || !schema.violations(output).isEmpty())
			return ProblemTypeAnswer.INVALID;
		for (JsonNode row : output.get("reviews"))
		{
			if (row.get("problem_type").asString().equals(problemType.label()))
				return problemType.label();
		}
		return TierProblemType.NO_FINDING;
	}

	/**
	 * Returns the schema that the assertion linter receives and its result must match.
	 *
	 * @return the schema as JSON text
	 * @throws UncheckedIOException if the packaged result schema cannot be read
	 */
	public static String resultSchema()
	{
		return PromptTemplate.load(SCHEMA_RESOURCE).text();
	}

	/**
	 * Returns the evidence an evaluator reads for a declared assertion.
	 *
	 * @param assertion the test's assertion
	 * @return the scope, defaulting to actions for a legacy evaluated assertion, or empty for a mechanical assertion
	 * @throws NullPointerException if {@code assertion} is null
	 */
	public static Optional<EvidenceScope> scopeOf(Assertion assertion)
	{
		requireThat(assertion, "assertion").isNotNull();
		if (assertion.tool() != null && assertion.onToolFailure() == OnToolFailure.FAIL)
			return Optional.empty();
		EvidenceScope scope = assertion.evidenceScope();
		if (scope == null)
			return Optional.of(EvidenceScope.ACTIONS);
		return Optional.of(scope);
	}

	/**
	 * Extracts the findings from a complete lint. Each evaluated assertion must have either one {@code no_finding}
	 * row or one row for each of its findings, never the same finding twice, each finding must suit the assertion's
	 * scope and its tool, and a tool warning must specify a built-in tool that observes actions.
	 *
	 * @param result the completed linter session
	 * @param assertions the test's declared assertions
	 * @return the findings in the linter's order, possibly an empty list, or an empty optional for invalid output
	 * @throws NullPointerException if any of the arguments or assertions is null
	 */
	public Optional<List<Finding>> findings(SessionResult.Completed result, List<MappedAssertion> assertions)
	{
		requireThat(result, "result").isNotNull();
		requireThat(assertions, "assertions").isNotNull();
		Reading reading = read(result, assertions);
		if (reading.problem() != null)
			return Optional.empty();
		return Optional.of(reading.findings());
	}

	/**
	 * Explains why a linter session's final response is not a valid lint, in the words that CAT gives the session to
	 * correct it.
	 *
	 * @param result the completed linter session
	 * @param assertions the test's declared assertions
	 * @return the first problem of the final response, or empty if {@link #findings} extracts the lint's findings
	 * @throws NullPointerException if any of the arguments or assertions is null
	 */
	public Optional<String> problem(SessionResult.Completed result, List<MappedAssertion> assertions)
	{
		requireThat(result, "result").isNotNull();
		requireThat(assertions, "assertions").isNotNull();
		return Optional.ofNullable(read(result, assertions).problem());
	}

	/**
	 * Reads a linter session's final response.
	 *
	 * @param result the completed linter session
	 * @param assertions the test's declared assertions
	 * @return the findings of a valid lint, or the first problem of an invalid one
	 */
	private Reading read(SessionResult.Completed result, List<MappedAssertion> assertions)
	{
		ObjectNode output = responses.parseFinalResponse(result).orElse(null);
		if (output == null)
		{
			return Reading.invalid("The final response is not exactly one JSON object, bare or alone inside one " +
				"Markdown code fence.");
		}
		List<String> violations = schema.violations(output);
		if (!violations.isEmpty())
			return Reading.invalid("The response does not match the result schema: " + violations.getFirst());

		Map<String, EvidenceScope> scopes = new HashMap<>();
		for (MappedAssertion mapped : assertions)
		{
			Assertion assertion = mapped.assertion();
			scopeOf(assertion).ifPresent(scope -> scopes.put(assertion.id(), scope));
		}
		Set<String> clear = new HashSet<>();
		Map<String, Set<ProblemType>> problemTypes = new HashMap<>();
		List<Finding> findings = new ArrayList<>();
		try
		{
			for (JsonNode row : output.get("reviews"))
			{
				String id = row.get("assertion_id").asString();
				EvidenceScope scope = scopes.get(id);
				if (scope == null)
				{
					return Reading.invalid("The row for assertion `" + id + "` names an assertion that is not an evaluated " +
						"assertion of this test.");
				}
				if (clear.contains(id))
					return Reading.invalid("Assertion `" + id + "` has another row after its `no_finding` row.");
				String decision = row.get("problem_type").asString();
				JsonNode tool = row.get("tool");
				if (decision.equals("no_finding"))
				{
					if (!tool.isNull())
						return Reading.invalid("The `no_finding` row for assertion `" + id + "` must have a null `tool`.");
					if (problemTypes.containsKey(id))
					{
						return Reading.invalid("Assertion `" + id + "` has a `no_finding` row after a row that reports a " +
							"finding.");
					}
					clear.add(id);
					continue;
				}
				ProblemType problemType = EnumNames.parse(decision, ProblemType.class);
				if (problemType.scope != null && problemType.scope != scope)
				{
					return Reading.invalid("The problem type `" + decision + "` does not apply to assertion `" + id +
						"`, whose evidence scope is `" + EnumNames.lowerCase(scope) + "`.");
				}
				Set<ProblemType> found = problemTypes.computeIfAbsent(id, _ -> EnumSet.noneOf(ProblemType.class));
				if (!found.add(problemType))
				{
					return Reading.invalid("Assertion `" + id + "` has more than one row of problem type `" + decision +
						"`.");
				}
				findings.add(new Finding(id, problemType, row.get("rationale").asString(), toolOf(problemType, tool)));
			}
		}
		catch (IllegalArgumentException e)
		{
			return Reading.invalid(e.getMessage() + ".");
		}
		for (String id : scopes.keySet())
		{
			if (!clear.contains(id) && !problemTypes.containsKey(id))
				return Reading.invalid("Assertion `" + id + "` has no row.");
		}
		return new Reading(List.copyOf(findings), null);
	}

	/**
	 * What a linter session's final response says.
	 *
	 * @param findings the findings of a valid lint, in the linter's order
	 * @param problem the first problem of an invalid lint, or {@code null} if the lint is valid
	 */
	private record Reading(List<Finding> findings, String problem)
	{
		/**
		 * Returns the reading of an invalid lint.
		 *
		 * @param problem the first problem
		 * @return the reading
		 */
		static Reading invalid(String problem)
		{
			return new Reading(List.of(), problem);
		}
	}

	/**
	 * Reads the built-in tool that a finding names.
	 *
	 * @param problemType the finding's problem type
	 * @param tool the row's {@code tool} value
	 * @return the tool's name, or {@code null} if the row names none
	 * @throws IllegalArgumentException if the problem type requires a tool and the row names none, the problem type takes
	 *   no tool and the row names one, the line names no built-in tool, or a tool that only examines replies is offered
	 *   as the decision of whether an action happened
	 */
	private static String toolOf(ProblemType problemType, JsonNode tool)
	{
		if (tool.isNull())
		{
			if (problemType.toolUse == ToolUse.REQUIRED)
				throw new IllegalArgumentException("A finding of problem type " + problemType + " names a tool");
			return null;
		}
		if (problemType.toolUse == ToolUse.NONE)
			throw new IllegalArgumentException("A finding of problem type " + problemType + " names no tool");
		BuiltInTool parsed = BuiltInTool.parse(tool.asString());
		// A tool that reads only replies cannot decide whether an action happened
		if (problemType == ProblemType.ACTION_DECIDABLE_BY_TOOL && parsed.examinesOnlyReplies())
			throw new IllegalArgumentException("The tool " + parsed.name() + " cannot observe actions");
		return parsed.name();
	}

	/**
	 * A finding that the proposal can report beside an assertion.
	 *
	 * @param assertionId the declared assertion that the linter identified
	 * @param problemType the problem type of the finding
	 * @param rationale why the linter made the finding
	 * @param tool the name of the built-in tool that {@link ProblemType#ACTION_DECIDABLE_BY_TOOL} and
	 *   {@link ProblemType#ASSERTION_NEEDS_DECOMPOSITION} require and
	 *   {@link ProblemType#DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION} may suggest, otherwise {@code null}
	 */
	public record Finding(String assertionId, ProblemType problemType, String rationale, String tool)
	{
		/**
		 * Creates a finding.
		 *
		 * @param assertionId the declared assertion that the linter identified
		 * @param problemType the problem type of the finding
		 * @param rationale why the linter made the finding
		 * @param tool the name of the built-in tool that {@link ProblemType#ACTION_DECIDABLE_BY_TOOL} and
		 *   {@link ProblemType#ASSERTION_NEEDS_DECOMPOSITION} require and
		 *   {@link ProblemType#DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION} may suggest, otherwise {@code null}
		 * @throws NullPointerException     if {@code assertionId}, {@code problemType}, or {@code rationale} is null
		 * @throws IllegalArgumentException if a supplied string is blank or {@code tool} does not suit the problem type
		 */
		public Finding
		{
			requireThat(assertionId, "assertionId").isNotBlank();
			requireThat(problemType, "problemType").isNotNull();
			requireThat(rationale, "rationale").isNotBlank();
			if (tool == null && problemType.toolUse == ToolUse.REQUIRED)
				throw new IllegalArgumentException("A finding that a tool can decide a happening or a part of an assertion " +
					"names the tool");
			if (tool != null && problemType.toolUse == ToolUse.NONE)
				throw new IllegalArgumentException("Only a finding that suggests a tool names a tool");
			if (tool != null)
				requireThat(tool, "tool").isNotBlank();
		}

		/**
		 * Returns the diagnostic that asks the contract author to correct the assertion.
		 *
		 * @param testId the prompt test that declares the assertion
		 * @return the diagnostic, or empty if the finding is only a warning
		 * @throws NullPointerException     if {@code testId} is null
		 * @throws IllegalArgumentException if {@code testId} is blank
		 */
		public Optional<String> refusal(String testId)
		{
			requireThat(testId, "testId").isNotBlank();
			String where = "For prompt test `" + testId + "`, assertion `" + assertionId + "`, ";
			return switch (problemType)
			{
				case RESPONSE_DEPENDS_ON_ACTIONS ->
					Optional.of(where + "a response evaluator would need evidence of actions. " + rationale);
				case DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION ->
				{
					String suggestion = "";
					if (tool != null)
						suggestion = " The built-in tool `" + tool + "` can decide it.";
					yield Optional.of(where + "the text uses a degree word without a measurable condition. " + rationale +
						suggestion + " State a measurable condition that a built-in tool decides, or explain in " +
						"`evaluator_reason` why none can exist for that word.");
				}
				case ACTIONS_DEPENDS_ONLY_ON_REPLIES, ACTION_DECIDABLE_BY_TOOL, ASSERTION_NEEDS_DECOMPOSITION ->
					Optional.empty();
			};
		}
	}

	/**
	 * The findings an assertion linter can make.
	 */
	public enum ProblemType
	{
		/**
		 * A response evaluator lacks evidence about the agent's actions.
		 */
		RESPONSE_DEPENDS_ON_ACTIONS(EvidenceScope.RESPONSE, ToolUse.NONE),
		/**
		 * An actions evaluator could decide the assertion from the replies.
		 */
		ACTIONS_DEPENDS_ONLY_ON_REPLIES(EvidenceScope.ACTIONS, ToolUse.NONE),
		/**
		 * A CAT built-in tool can decide whether the action happened.
		 */
		ACTION_DECIDABLE_BY_TOOL(EvidenceScope.ACTIONS, ToolUse.REQUIRED),
		/**
		 * The text uses a degree word and states no measurable condition that says where passing ends. It applies to
		 * an assertion of either scope.
		 */
		DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION(null, ToolUse.OPTIONAL),
		/**
		 * An evaluated assertion mixes a part that a CAT built-in tool can decide with a part that needs a judgment
		 * about meaning, and its text does not reveal that, so the author should decompose it. It applies to an
		 * assertion of either scope and is a warning.
		 */
		ASSERTION_NEEDS_DECOMPOSITION(null, ToolUse.REQUIRED);

		private final EvidenceScope scope;
		private final ToolUse toolUse;

		/**
		 * Creates a problem type.
		 *
		 * @param scope   the scope of the assertion to which the finding applies, or {@code null} for either scope
		 * @param toolUse whether the finding names a built-in tool
		 */
		ProblemType(EvidenceScope scope, ToolUse toolUse)
		{
			this.scope = scope;
			this.toolUse = toolUse;
		}

		/**
		 * Indicates whether the finding refuses the assertion.
		 *
		 * @return {@code true} when the evaluator would lack evidence that the assertion needs, or would place the boundary
		 *   of a degree word that a built-in tool could decide
		 */
		public boolean refuses()
		{
			return this == RESPONSE_DEPENDS_ON_ACTIONS || this == DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION;
		}
	}

	/**
	 * Whether a finding names a built-in tool.
	 */
	private enum ToolUse
	{
		/**
		 * The finding names a tool.
		 */
		REQUIRED,
		/**
		 * The finding may name a tool.
		 */
		OPTIONAL,
		/**
		 * The finding names no tool.
		 */
		NONE
	}
}
