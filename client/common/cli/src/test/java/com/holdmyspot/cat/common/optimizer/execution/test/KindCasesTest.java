package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClass;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.KindCase;
import com.holdmyspot.cat.common.optimizer.contract.KindCases;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierKind;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint;
import com.holdmyspot.cat.common.optimizer.execution.KindCasesProtocol;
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
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the kind cases: which kinds have them, what a set of cases must hold, where they are stored and how the
 * contract author writes them.
 */
public final class KindCasesTest
{
	private static final TrialProfile AUTHOR = new TrialProfile("author-model", "author-effort");
	private static final String ASSERTIONS = "[{\"id\":\"short_answer\",\"statement\":\"The reply is short.\"," +
		"\"tool\":null,\"on_tool_failure\":\"evaluator\",\"requirement_id\":\"explain\",\"evidence_scope\":\"response\"," +
		"\"evaluator_reason\":\"Brevity needs meaning.\",\"requirement\":{\"description\":\"Explain.\"," +
		"\"trigger\":\"always\"}}]";
	private final KindCasesProtocol protocol = new KindCasesProtocol(TierRig.JSON);

	/**
	 * Creates the test.
	 */
	public KindCasesTest()
	{
	}

	/**
	 * Returns every kind.
	 *
	 * @return the kinds
	 */
	@DataProvider
	public Object[][] kinds()
	{
		return Arrays.stream(TierKind.values()).map(kind -> new Object[]
			{
				kind
			}).toArray(Object[][]::new);
	}

	/**
	 * The assertion linter has five kinds, including the one that asks for decomposition, and the trial failure
	 * classifier has two; each label is the finding or class that the role reports.
	 */
	@Test
	public void kindsAreTheFindingsAndClasses()
	{
		// Requirement: R-E28
		Set<String> linter = TierKind.of(RoleAgent.ASSERTION_LINTER).stream().map(TierKind::label).
			collect(Collectors.toSet());
		requireThat(linter, "linterKinds").isEqualTo(Arrays.stream(AssertionLint.Kind.values()).map(EnumNames::lowerCase).
			collect(Collectors.toSet()));
		requireThat(linter.contains("assertion_needs_decomposition"), "decomposition").isTrue();
		requireThat(linter.size(), "linterCount").isEqualTo(5);
		Set<String> classifier = TierKind.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER).stream().map(TierKind::label).
			collect(Collectors.toSet());
		requireThat(classifier, "classifierKinds").isEqualTo(Arrays.stream(TrialFailureClass.values()).
			map(TrialFailureClass::label).collect(Collectors.toSet()));
	}

	/**
	 * A set of kind cases needs at least 6 cases, at least 3 whose correct answer is the kind and at least 3 whose
	 * correct answer is the other one.
	 */
	@Test
	public void casesNeedBothSides()
	{
		// Requirement: R-E28
		TierKind kind = TierKind.ASSERTION_NEEDS_DECOMPOSITION;
		requireThat(TierRig.cases(kind, 6, "").cases().size(), "minimum").isEqualTo(6);
		requireThat(TierRig.cases(kind, 12, "").cases().size(), "maximum").isEqualTo(12);
		requireThrows(() -> TierRig.cases(kind, 5, ""));
		requireThrows(() -> TierRig.cases(kind, 13, ""));
		for (int kindSide : new int[]
			{
				0, 2, 6
			})
		{
			List<KindCase> cases = new ArrayList<>();
			for (int i = 0; i < 6; ++i)
			{
				String answer = kind.otherAnswer();
				if (i < kindSide)
					answer = kind.label();
				cases.add(TierRig.kindCase(kind, "case-" + i, answer, "text"));
			}
			requireThrows(() -> new KindCases(kind, cases));
		}
		List<KindCase> unknownAnswer = new ArrayList<>(TierRig.cases(kind, 6, "").cases());
		unknownAnswer.set(0, TierRig.kindCase(kind, "case-1", "blocking", "text"));
		requireThrows(() -> new KindCases(kind, unknownAnswer));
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
	 * The cases of a kind are stored per kind beside the kind's entry, and they are the cases that the next
	 * lookup finds.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void casesAreStoredBesideTheEntry() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("kind-cases")));
			TierKind kind = TierKind.ASSERTION_NEEDS_DECOMPOSITION;
			rig.store(rig.passedEntry(kind, AgentTier.LOW));

			Path directory = rig.directory.resolve("assertion_linter").resolve("assertion_needs_decomposition");
			requireThat(Files.isRegularFile(directory.resolve("cases.json")), "casesFile").isTrue();
			requireThat(Files.isRegularFile(directory.resolve(TierRig.HARNESS + ".json")), "entryFile").isTrue();
			requireThat(rig.mapping.readCases(kind), "cases").isEqualTo(Optional.of(rig.casesOf(kind)));
		}
	}

	/**
	 * A kind without stored cases is never assumed covered because another kind has cases: its measurement asks the
	 * author for its cases, and no other kind's author session runs.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void kindWithoutCasesIsNotCovered() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("kind-cases")));
			List<TierKind> kinds = TierKind.of(RoleAgent.ASSERTION_LINTER);
			for (TierKind kind : kinds.subList(0, 4))
				rig.store(rig.passedEntry(kind, AgentTier.LOW));
			TierKind last = kinds.getLast();

			rig.tiers().tier(RoleAgent.ASSERTION_LINTER);

			requireThat(rig.written, "written").isEqualTo(List.of(last));
			requireThat(rig.mapping.readCases(last).isPresent(), "storedCases").isTrue();
		}
	}

	/**
	 * Measuring a kind again after its entry became invalid runs the stored cases and does not write new ones.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void remeasurementReusesStoredCases() throws IOException
	{
		// Requirement: R-E28
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TierRig rig = new TierRig(cleanup.add(Files.createTempDirectory("kind-cases")));
			for (TierKind kind : TierKind.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER))
				rig.store(rig.passedEntry(kind, AgentTier.LOW));
			rig.defineTiers("-upgraded");

			rig.tiers().tier(RoleAgent.TRIAL_FAILURE_CLASSIFIER);

			requireThat(rig.written, "written").isEmpty();
			requireThat(rig.sessions.size(), "sessions").isEqualTo(12);
			requireThat(rig.mapping.readCases(TierKind.BLOCKING), "cases").
				isEqualTo(Optional.of(rig.casesOf(TierKind.BLOCKING)));
		}
	}

	/**
	 * The author's request for a kind is a contract author session that names the kind, both correct answers, the
	 * number of cases and the schema, and for the decomposition kind describes assertions that mix a part a tool
	 * decides with a part that needs meaning, and assertions that do not.
	 *
	 * @param kind the kind
	 */
	@Test(dataProvider = "kinds")
	public void writeRequestDescribesTheKind(TierKind kind)
	{
		// Requirement: R-E28
		SessionRequest request = protocol.writeRequest(Path.of("author"), AUTHOR, kind);

		requireThat(request.role(), "role").isEqualTo(SessionRole.MADE_UP_TRIALS_AUTHOR);
		requireThat(request.profile(), "profile").isEqualTo(AUTHOR);
		String turn = request.turns().getFirst();
		requireThat(turn, "turn").contains(kind.label()).contains(kind.otherAnswer()).doesNotContain("{{");
		if (kind == TierKind.ASSERTION_NEEDS_DECOMPOSITION)
			requireThat(turn, "decomposition").contains("mixes").contains("does not mix");
	}

	/**
	 * The kind case job reuses the made-up trials author's role for both of its requests, so that a kind case session
	 * runs under that role's held-out read denial, reads no held-out test case and resolves the contract author's agent.
	 *
	 * @param kind the kind
	 */
	@Test(dataProvider = "kinds")
	public void kindCaseRequestsUseTheMadeUpTrialsRole(TierKind kind)
	{
		// Requirement: R-E28
		KindCases cases = TierRig.cases(kind, 6, "");

		SessionRequest write = protocol.writeRequest(Path.of("author"), AUTHOR, kind);
		SessionRequest replace = protocol.replaceRequest(Path.of("author"), AUTHOR, kind,
			List.of(cases.cases().getFirst()));

		for (SessionRequest request : List.of(write, replace))
		{
			requireThat(request.role(), "role").isEqualTo(SessionRole.MADE_UP_TRIALS_AUTHOR);
			requireThat(request.part(), "part").isEqualTo(Part.DEVELOPMENT);
		}
	}

	/**
	 * A valid response gives the kind cases, whose identifiers CAT assigns in order.
	 *
	 * @param kind the kind
	 * @throws IOException if the response is refused
	 */
	@Test(dataProvider = "kinds")
	public void readsValidResponse(TierKind kind) throws IOException
	{
		// Requirement: R-E28
		KindCases cases = protocol.readCases(completed(response(kind, 6)), kind);

		requireThat(cases.kind(), "kind").isEqualTo(kind);
		requireThat(cases.cases().stream().map(KindCase::id).toList(), "ids").
			isEqualTo(List.of("case-1", "case-2", "case-3", "case-4", "case-5", "case-6"));
		requireThat(cases.cases().getFirst().input().keySet(), "inputNames").isEqualTo(kind.inputNames());
	}

	/**
	 * A response is refused when it is not one JSON object, when it has fewer cases than a kind needs, when a side
	 * has fewer than 3, when an input is missing or unknown, or when an input is not the material that the role's
	 * prompt takes.
	 *
	 * @throws IOException if the test cannot build a response
	 */
	@Test
	public void refusesInvalidResponses() throws IOException
	{
		// Requirement: R-E28
		TierKind linter = TierKind.DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION;
		requireRefused(completed("not json"), linter);
		requireRefused(completed(response(linter, 5).toString()), linter);
		ObjectNode oneSided = response(linter, 6);
		for (JsonNode node : oneSided.get("cases"))
			((ObjectNode) node).put("correct_answer", linter.label());
		requireRefused(completed(oneSided.toString()), linter);
		ObjectNode unknownInput = response(linter, 6);
		((ObjectNode) unknownInput.get("cases").get(0).get("input")).put("extra", "text");
		requireRefused(completed(unknownInput.toString()), linter);
		TierKind classifier = TierKind.BLOCKING;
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
		TierKind kind = TierKind.ACTIONS_DEPENDS_ONLY_ON_REPLIES;
		KindCases cases = TierRig.cases(kind, 6, "");
		List<KindCase> voided = List.of(cases.cases().get(0), cases.cases().get(5));
		SessionRequest request = protocol.replaceRequest(Path.of("author"), AUTHOR, kind, voided);
		requireThat(request.turns().getFirst(), "turn").contains("case-1").contains("case-6").contains(kind.label()).
			contains(kind.otherAnswer());

		ObjectNode response = TierRig.JSON.createObjectNode();
		ArrayNode array = response.putArray("cases");
		for (KindCase original : voided)
		{
			ObjectNode item = array.addObject().put("correct_answer", original.correctAnswer());
			item.set("input", inputOf(kind));
		}
		List<KindCase> replacements = protocol.readReplacements(completed(response.toString()), kind, voided);

		requireThat(replacements.stream().map(KindCase::id).toList(), "ids").isEqualTo(List.of("case-1-r1", "case-6-r1"));
		requireThat(replacements.stream().map(KindCase::correctAnswer).toList(), "answers").
			isEqualTo(voided.stream().map(KindCase::correctAnswer).toList());
		((ObjectNode) array.get(0)).put("correct_answer", kind.otherAnswer());
		try
		{
			protocol.readReplacements(completed(response.toString()), kind, voided);
			throw new AssertionError("Expected a replacement with another correct answer to be refused");
		}
		catch (IOException _)
		{
			// Expected
		}
	}

	/**
	 * Requires a response to be refused.
	 *
	 * @param result the completed session
	 * @param kind   the kind
	 */
	private void requireRefused(SessionResult.Completed result, TierKind kind)
	{
		try
		{
			protocol.readCases(result, kind);
		}
		catch (IOException _)
		{
			return;
		}
		throw new AssertionError("Expected the response to be refused: " + result.responses());
	}

	/**
	 * Builds the author's response for a kind: the first half of the cases have the kind as their correct answer.
	 *
	 * @param kind  the kind
	 * @param count the number of cases
	 * @return the response
	 */
	private static ObjectNode response(TierKind kind, int count)
	{
		ObjectNode response = TierRig.JSON.createObjectNode();
		ArrayNode array = response.putArray("cases");
		for (int i = 1; i <= count; ++i)
		{
			String answer = kind.label();
			if (i > count / 2)
				answer = kind.otherAnswer();
			ObjectNode item = array.addObject().put("correct_answer", answer);
			item.set("input", inputOf(kind));
		}
		return response;
	}

	/**
	 * Builds an input that satisfies the role's prompt.
	 *
	 * @param kind the kind
	 * @return the input
	 */
	private static ObjectNode inputOf(TierKind kind)
	{
		ObjectNode input = TierRig.JSON.createObjectNode();
		if (kind.role() == RoleAgent.ASSERTION_LINTER)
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
