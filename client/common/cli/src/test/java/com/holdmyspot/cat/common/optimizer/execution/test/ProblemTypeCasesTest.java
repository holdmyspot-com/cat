package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClass;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint;
import com.holdmyspot.cat.common.optimizer.execution.ProblemTypeCasesProtocol;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the problem type cases: which problem types have them, what a set of cases must hold, where they are stored and
 * how the contract author writes them.
 */
public final class ProblemTypeCasesTest
{
	private static final TrialProfile AUTHOR = new TrialProfile("author-model", "author-effort");
	private static final String ASSERTIONS = "[{\"id\":\"short_answer\",\"statement\":\"The reply is short.\"," +
		"\"tool\":null,\"on_tool_failure\":\"evaluator\",\"requirement_id\":\"explain\",\"evidence_scope\":\"response\"," +
		"\"evaluator_reason\":\"Brevity needs meaning.\",\"requirement\":{\"description\":\"Explain.\"," +
		"\"trigger\":\"always\"}}]";
	private final ProblemTypeCasesProtocol protocol = new ProblemTypeCasesProtocol(TierRig.JSON);

	/**
	 * Creates the test.
	 */
	public ProblemTypeCasesTest()
	{
	}

	/**
	 * Returns every problem type.
	 *
	 * @return the problem types
	 */
	@DataProvider
	public Object[][] problemTypes()
	{
		return Arrays.stream(TierProblemType.values()).map(problemType -> new Object[]
			{
				problemType
			}).toArray(Object[][]::new);
	}

	/**
	 * The assertion linter has five problem types, including the one that asks for decomposition, and the trial failure
	 * classifier has two; each label is the finding or class that the role reports.
	 */
	@Test
	public void problemTypesAreTheFindingsAndClasses()
	{
		// Requirement: R-E28
		Set<String> linter = TierProblemType.of(RoleAgent.ASSERTION_LINTER).stream().map(TierProblemType::label).
			collect(Collectors.toSet());
		requireThat(linter, "linterProblemTypes").isEqualTo(Arrays.stream(AssertionLint.ProblemType.values()).
			map(EnumNames::lowerCase).
			collect(Collectors.toSet()));
		requireThat(linter.contains("assertion_needs_decomposition"), "decomposition").isTrue();
		requireThat(linter.size(), "linterCount").isEqualTo(5);
		Set<String> classifier = TierProblemType.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER).stream().
			map(TierProblemType::label).
			collect(Collectors.toSet());
		requireThat(classifier, "classifierProblemTypes").isEqualTo(Arrays.stream(TrialFailureClass.values()).
			map(TrialFailureClass::label).collect(Collectors.toSet()));
	}

	/**
	 * A set of problem type cases needs at least 6 cases, at least 3 whose correct answer is the problem type and at
	 * least 3 whose correct answer is the other one.
	 */
	@Test
	public void casesNeedBothSides()
	{
		// Requirement: R-E28
		TierProblemType problemType = TierProblemType.ASSERTION_NEEDS_DECOMPOSITION;
		requireThat(TierRig.cases(problemType, 6, "").cases().size(), "minimum").isEqualTo(6);
		requireThat(TierRig.cases(problemType, 12, "").cases().size(), "maximum").isEqualTo(12);
		requireThrows(() -> TierRig.cases(problemType, 5, ""));
		requireThrows(() -> TierRig.cases(problemType, 13, ""));
		for (int problemTypeSide : new int[]
			{
				0, 2, 6
			})
		{
			List<ProblemTypeCase> cases = new ArrayList<>();
			for (int i = 0; i < 6; ++i)
			{
				String answer = problemType.otherAnswer();
				if (i < problemTypeSide)
					answer = problemType.label();
				cases.add(TierRig.problemTypeCase(problemType, "case-" + i, answer, "text"));
			}
			requireThrows(() -> new ProblemTypeCases(problemType, cases));
		}
		List<ProblemTypeCase> unknownAnswer = new ArrayList<>(TierRig.cases(problemType, 6, "").cases());
		unknownAnswer.set(0, TierRig.problemTypeCase(problemType, "case-1", "blocking", "text"));
		requireThrows(() -> new ProblemTypeCases(problemType, unknownAnswer));
	}

	/**
	 * Runs an action and requires it to refuse its arguments.
	 *
	 * @param action the action
	 */
	private static void requireThrows(Runnable action)
	{
		try
		{
			action.run();
		}
		catch (IllegalArgumentException _)
		{
			return;
		}
		throw new AssertionError("Expected the cases to be refused");
	}

	/**
	 * Problem type cases belong to one measurement: each measurement of a problem type asks the author for its cases,
	 * reuses none from an earlier measurement, and stores none.
	 *
	 * @throws IOException if the test directory cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void casesBelongToOneMeasurement() throws IOException, InterruptedException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("problem-type-cases"));
			TierRig rig = new TierRig(directory);
			TierProblemType problemType = TierProblemType.ASSERTION_NEEDS_DECOMPOSITION;

			rig.measurement().measure(problemType, TierRig.HARNESS);
			rig.measurement().measure(problemType, TierRig.HARNESS);

			requireThat(rig.written, "written").isEqualTo(List.of(problemType, problemType));
			try (Stream<Path> stored = Files.list(directory))
			{
				requireThat(stored.toList(), "stored").isEmpty();
			}
		}
	}

	/**
	 * The author's request for a problem type is a contract author session that names the problem type, both correct
	 * answers, the number of cases and the schema, and for the decomposition problem type describes assertions that mix a
	 * part a tool decides with a part that needs meaning, and assertions that do not.
	 *
	 * @param problemType the problem type
	 */
	@Test(dataProvider = "problemTypes")
	public void writeRequestDescribesTheProblemType(TierProblemType problemType)
	{
		// Requirement: R-E28
		SessionRequest request = protocol.writeRequest(Path.of("author"), AUTHOR, problemType);

		requireThat(request.role(), "role").isEqualTo(SessionRole.EVALUATOR_TRIALS_AUTHOR);
		requireThat(request.profile(), "profile").isEqualTo(AUTHOR);
		String turn = request.turns().getFirst();
		requireThat(turn, "turn").contains(problemType.label()).contains(problemType.otherAnswer()).doesNotContain("{{");
		if (problemType == TierProblemType.ASSERTION_NEEDS_DECOMPOSITION)
			requireThat(turn, "decomposition").contains("mixes").contains("does not mix");
	}

	/**
	 * The problem type case job reuses the evaluator trials author's role for both of its requests, so that a problem
	 * type case session runs under that role's held-out read denial, reads no held-out test case and resolves the
	 * contract author's agent.
	 *
	 * @param problemType the problem type
	 */
	@Test(dataProvider = "problemTypes")
	public void problemTypeCaseJobsUseTrialsAuthorRole(TierProblemType problemType)
	{
		// Requirement: R-E28
		ProblemTypeCases cases = TierRig.cases(problemType, 6, "");

		SessionRequest write = protocol.writeRequest(Path.of("author"), AUTHOR, problemType);
		SessionRequest replace = protocol.replaceRequest(Path.of("author"), AUTHOR, problemType,
			List.of(cases.cases().getFirst()));

		for (SessionRequest request : List.of(write, replace))
		{
			requireThat(request.role(), "role").isEqualTo(SessionRole.EVALUATOR_TRIALS_AUTHOR);
			requireThat(request.part(), "part").isEqualTo(Part.DEVELOPMENT);
		}
	}

	/**
	 * A valid response gives the problem type cases, whose identifiers CAT assigns in order.
	 *
	 * @param problemType the problem type
	 * @throws IOException if the response is refused
	 */
	@Test(dataProvider = "problemTypes")
	public void readsValidResponse(TierProblemType problemType) throws IOException
	{
		// Requirement: R-E28
		ProblemTypeCases cases = protocol.readCases(completed(response(problemType, 6)), problemType);

		requireThat(cases.problemType(), "problemType").isEqualTo(problemType);
		requireThat(cases.cases().stream().map(ProblemTypeCase::id).toList(), "ids").
			isEqualTo(List.of("case-1", "case-2", "case-3", "case-4", "case-5", "case-6"));
		requireThat(cases.cases().getFirst().input().keySet(), "inputNames").isEqualTo(problemType.inputNames());
	}

	/**
	 * A response is refused when it is not one JSON object, when it has fewer cases than a problem type needs, when a
	 * side has fewer than 3, when an input is missing or unknown, or when an input is not the material that the role's
	 * prompt takes.
	 *
	 * @throws IOException if the test cannot build a response
	 */
	@Test
	public void refusesInvalidResponses() throws IOException
	{
		// Requirement: R-E28
		TierProblemType linter = TierProblemType.DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION;
		requireRefused(completed("not json"), linter);
		requireRefused(completed(response(linter, 5).toString()), linter);
		ObjectNode oneSided = response(linter, 6);
		for (JsonNode node : oneSided.get("cases"))
			((ObjectNode) node).put("correct_answer", linter.label());
		requireRefused(completed(oneSided.toString()), linter);
		ObjectNode unknownInput = response(linter, 6);
		((ObjectNode) unknownInput.get("cases").get(0).get("input")).put("extra", "text");
		requireRefused(completed(unknownInput.toString()), linter);
		TierProblemType classifier = TierProblemType.BLOCKING;
		ObjectNode missingInput = response(classifier, 6);
		((ObjectNode) missingInput.get("cases").get(0).get("input")).remove("evidence");
		requireRefused(completed(missingInput.toString()), classifier);
		ObjectNode notAnArray = response(linter, 6);
		((ObjectNode) notAnArray.get("cases").get(0).get("input")).put("assertions", "{\"id\":\"a\"}");
		requireRefused(completed(notAnArray.toString()), linter);
		ObjectNode noId = response(linter, 6);
		((ObjectNode) noId.get("cases").get(0).get("input")).put("assertions", "[{\"statement\":\"The reply is short.\"}]");
		requireRefused(completed(noId.toString()), linter);
		ObjectNode otherAnswer = response(classifier, 6);
		((ObjectNode) otherAnswer.get("cases").get(0)).put("correct_answer", "no_finding");
		requireRefused(completed(otherAnswer.toString()), classifier);
		ObjectNode badTestCase = response(classifier, 6);
		((ObjectNode) badTestCase.get("cases").get(0).get("input")).put("test_case", "not json");
		requireRefused(completed(badTestCase.toString()), classifier);
	}

	/**
	 * The replacement request names each voided case with its correct answer, and its response gives one replacement
	 * for each, with the identifier of the voided case and the suffix {@code -r1} and the voided case's correct answer.
	 *
	 * @throws IOException if the response is refused
	 */
	@Test
	public void readsReplacements() throws IOException
	{
		// Requirement: R-E28
		TierProblemType problemType = TierProblemType.ACTIONS_DEPENDS_ONLY_ON_REPLIES;
		ProblemTypeCases cases = TierRig.cases(problemType, 6, "");
		List<ProblemTypeCase> voided = List.of(cases.cases().get(0), cases.cases().get(5));
		SessionRequest request = protocol.replaceRequest(Path.of("author"), AUTHOR, problemType, voided);
		requireThat(request.turns().getFirst(), "turn").contains("case-1").contains("case-6").contains(problemType.label()).
			contains(problemType.otherAnswer());

		ObjectNode response = TierRig.JSON.createObjectNode();
		ArrayNode array = response.putArray("cases");
		for (ProblemTypeCase original : voided)
		{
			ObjectNode item = array.addObject().put("correct_answer", original.correctAnswer());
			item.set("input", inputOf(problemType));
		}
		List<ProblemTypeCase> replacements = protocol.readReplacements(completed(response.toString()), problemType, voided);

		requireThat(replacements.stream().map(ProblemTypeCase::id).toList(), "ids").isEqualTo(List.of("case-1-r1",
			"case-6-r1"));
		requireThat(replacements.stream().map(ProblemTypeCase::correctAnswer).toList(), "answers").
			isEqualTo(voided.stream().map(ProblemTypeCase::correctAnswer).toList());
		((ObjectNode) array.get(0)).put("correct_answer", problemType.otherAnswer());
		try
		{
			protocol.readReplacements(completed(response.toString()), problemType, voided);
			throw new AssertionError("Expected a replacement with another correct answer to be refused");
		}
		catch (IOException _)
		{
			// Expected
		}
	}

	/**
	 * Each request that asks for problem type cases carries one correction turn: when the response is refused, the turn
	 * repeats the refusal text to the author and asks for the complete corrected response, and when the response is
	 * valid, there is no turn.
	 *
	 * @throws IOException if the test cannot build a response
	 */
	@Test
	public void requestsCarryOneCorrectionTurn() throws IOException
	{
		// Requirement: R-E30
		TierProblemType problemType = TierProblemType.DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION;
		ProblemTypeCases cases = TierRig.cases(problemType, 6, "");
		List<ProblemTypeCase> voided = List.of(cases.cases().get(0), cases.cases().get(5));
		SessionRequest write = protocol.writeRequest(Path.of("author"), AUTHOR, problemType);
		SessionRequest replace = protocol.replaceRequest(Path.of("author"), AUTHOR, problemType, voided);
		ObjectNode replacements = TierRig.JSON.createObjectNode();
		ArrayNode array = replacements.putArray("cases");
		for (ProblemTypeCase original : voided)
			array.addObject().put("correct_answer", original.correctAnswer()).set("input", inputOf(problemType));

		for (SessionRequest request : List.of(write, replace))
		{
			requireThat(request.followUp().isPresent(), "hasFollowUp").isTrue();
			requireThat(request.followUp().orElseThrow().maxTurns(), "maxTurns").isEqualTo(1);
		}
		String refusal = refusal(write, completed("not json"));
		requireThat(refusal, "writeCorrection").contains("The final response of the problem type cases session is not " +
			"one JSON object").doesNotContain("{{");
		requireThat(refusal(replace, completed(response(problemType, 6))), "replaceCorrection").
			contains("The problem type cases do not satisfy the result schema: ").doesNotContain("{{");
		requireThat(write.followUp().orElseThrow().next(completed(response(problemType, 6))).isEmpty(), "validWrite").
			isTrue();
		requireThat(replace.followUp().orElseThrow().next(completed(replacements)).isEmpty(), "validReplace").isTrue();
	}

	/**
	 * Returns the correction turn that a request's follow-up sends after a response.
	 *
	 * @param request the request
	 * @param result the response
	 * @return the turn
	 */
	private static String refusal(SessionRequest request, SessionResult.Completed result)
	{
		return request.followUp().orElseThrow().next(result).orElseThrow();
	}

	/**
	 * Requires a response to be refused.
	 *
	 * @param result the completed session
	 * @param problemType   the problem type
	 */
	private void requireRefused(SessionResult.Completed result, TierProblemType problemType)
	{
		try
		{
			protocol.readCases(result, problemType);
		}
		catch (IOException _)
		{
			return;
		}
		throw new AssertionError("Expected the response to be refused: " + result.responses());
	}

	/**
	 * Builds the author's response for a problem type: the first half of the cases have the problem type as their correct
	 * answer.
	 *
	 * @param problemType  the problem type
	 * @param count the number of cases
	 * @return the response
	 */
	private static ObjectNode response(TierProblemType problemType, int count)
	{
		ObjectNode response = TierRig.JSON.createObjectNode();
		ArrayNode array = response.putArray("cases");
		for (int i = 1; i <= count; ++i)
		{
			String answer = problemType.label();
			if (i > count / 2)
				answer = problemType.otherAnswer();
			ObjectNode item = array.addObject().put("correct_answer", answer);
			item.set("input", inputOf(problemType));
		}
		return response;
	}

	/**
	 * Builds an input that satisfies the role's prompt.
	 *
	 * @param problemType the problem type
	 * @return the input
	 */
	private static ObjectNode inputOf(TierProblemType problemType)
	{
		ObjectNode input = TierRig.JSON.createObjectNode();
		if (problemType.role() == RoleAgent.ASSERTION_LINTER)
			return input.put("assertions", ASSERTIONS);
		return input.put("failure", "The built-in tool file-exists failed.").
			put("test_case", "{\"test\":\"save\",\"turns\":[\"Save the file.\"]}").
			put("responses", "[[\"I saved the file.\"]]").
			put("evidence", "Turn 1: Write notes.txt.").
			put("tool_results", "[]");
	}

	/**
	 * Wraps a response as a completed session.
	 *
	 * @param response the response
	 * @return the session
	 */
	private static SessionResult.Completed completed(ObjectNode response)
	{
		return completed(response.toString());
	}

	/**
	 * Wraps a final message as a completed session.
	 *
	 * @param message the final message
	 * @return the session
	 */
	private static SessionResult.Completed completed(String message)
	{
		Path none = Path.of("none");
		return new SessionResult.Completed(none, List.of(List.of(message)), none, none, "model", null, null, List.of(),
			"none", List.of());
	}
}
