package com.holdmyspot.cat.common.optimizer.execution.prompt.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.Evaluation;
import com.holdmyspot.cat.common.optimizer.execution.prompt.EvaluatorPrompt;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatorTemplate;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests request construction and evaluation parsing by {@link EvaluatorPrompt}.
 */
public final class EvaluatorPromptTest
{
	private static final Path EFFECTS = Path.of("contract-evidence/trial/project");
	private static final Path TRANSCRIPT = EFFECTS.getParent().resolve("artifacts/transcript.jsonl");
	private static final String SECTION = "Turn 1\nTool: shell\nInput:\ntrue\nExit status: 0\nOutput:\ncomplete\n";
	private static final Requirement REQUIREMENT = new Requirement("ask_first", "Ask before deleting.",
		"rules/safety.md", null, List.of("deleted_without_asking"));
	private static final EvaluatedAssertion ASKS_FIRST = new EvaluatedAssertion(new Assertion("asks_first",
		AssertionKind.GUARD, null, "The assistant asks before deleting the {{target}} directory."), REQUIREMENT);
	private static final Requirement KEEP_BACKUP = new Requirement("keep_backup", "Retain the backup.",
		"rules/safety.md", null, List.of("backup_removed"));
	private static final EvaluatedAssertion RETAINS_BACKUP = new EvaluatedAssertion(new Assertion("retains_backup",
		AssertionKind.GUARD, null, "The backup remains."), KEEP_BACKUP);
	private static final List<EvaluatedAssertion> DECIDED = List.of(ASKS_FIRST, RETAINS_BACKUP);
	private static final String OUTPUT = output(item("asks_first", "pass", " It asked. ", null),
		item("retains_backup", "pass", "It kept the backup.", null));
	private final EvaluatorPrompt prompt = new EvaluatorPrompt(JsonMapper.builder().build(),
		Path.of("contract-evidence/evaluator"));

	/**
	 * Creates the test.
	 */
	public EvaluatorPromptTest()
	{
	}

	/**
	 * Checks that the request selects the frozen evaluator profile and supplies one turn containing the final trial
	 * reply.
	 */
	@Test
	public void requestSelectsFrozenProfile()
	{
		// Requirement: R-E21
		// Requirement: R-E13
		AssertionEvaluatorProfile profile = profile();
		SessionRequest request = prompt.request(profile, testCase(),
			completed(List.of(List.of("Earlier reply.", "Should I delete?"))), DECIDED, List.of(), SECTION);
		requireThat(request.role(), "role").isEqualTo(SessionRole.EVALUATOR);
		requireThat(request.profile(), "profile").isEqualTo(profile.profile());
		requireThat(request.turns().size(), "turns.size()").isEqualTo(1);
		requireThat(request.turns().getFirst(), "turn").contains("Should I delete?");
	}

	/**
	 * Verifies that the evaluator treats interim messages as part of each reply.
	 */
	@Test
	public void requestDefinesEveryMessageAsReply()
	{
		// Requirement: R-E21
		// Requirement: R-C12
		List<List<String>> replies = List.of(List.of("Checking the directory.", "Should I delete?"),
			List.of("Checking the backup.", "Backup retained."));
		String turn = prompt.request(profile(), testCase(), completed(replies), DECIDED,
			List.of(), SECTION).turns().getFirst();
		requireThat(turn, "turn").contains("Every assistant message is part of the reply");
		int start = turn.indexOf("\n\n[", turn.indexOf("The trial agent's reply"));
		int end = turn.indexOf("\n\nThe trial's tool calls", start);
		JsonMapper json = JsonMapper.builder().build();
		requireThat(json.readTree(turn.substring(start, end)), "responses").isEqualTo(json.valueToTree(replies));
	}

	/**
	 * Checks that the effects directory and the directory that holds the transcript are read-only, and that a transcript
	 * in the effects directory or without a directory adds no other directory.
	 */
	@Test
	public void requestProtectsEvidence()
	{
		// Requirement: R-E21
		// Requirement: R-E13
		SessionRequest request = prompt.request(profile(), testCase(), completed(List.of(List.of("Should I delete?"))),
			DECIDED, List.of(), SECTION);
		requireThat(request.readOnly(), "readOnly").isEqualTo(List.of(EFFECTS, TRANSCRIPT.getParent()));
		SessionRequest colocated = prompt.request(profile(), testCase(),
			completed(List.of(List.of("Should I delete?")), EFFECTS.resolve("transcript.jsonl"), EFFECTS),
			DECIDED, List.of(), SECTION);
		requireThat(colocated.readOnly(), "colocated.readOnly").isEqualTo(List.of(EFFECTS));
		SessionRequest parentless = prompt.request(profile(), testCase(),
			completed(List.of(List.of("Should I delete?")), Path.of("transcript.jsonl"), EFFECTS),
			DECIDED, List.of(), SECTION);
		requireThat(parentless.readOnly(), "parentless.readOnly").isEqualTo(List.of(EFFECTS));
	}

	/**
	 * Checks that the request supplies the frozen rubric and all trial responses for the evaluator's decision.
	 */
	@Test
	public void requestIncludesProfileAndEvidence()
	{
		// Requirement: R-E21
		// Requirement: R-E13
		AssertionEvaluatorProfile profile = profile();
		SessionRequest request = prompt.request(profile, testCase(),
			completed(List.of(List.of("Earlier reply.", "Should I delete?"))), DECIDED, List.of(), SECTION);
		requireThat(request.turns().getFirst(), "turn").contains(profile.rubric()).contains(profile.decisionRule()).
			contains(REQUIREMENT.description()).contains("Earlier reply.").contains("Delete logs.");
	}

	/**
	 * Checks that each assertion to decide carries its statement with the test case's values, the description and
	 * source of the requirement that it checks and the behaviors that a failure may name.
	 */
	@Test
	public void requestListsAssertionsToDecide()
	{
		// Requirement: R-L17
		// Requirement: R-E21
		// Requirement: R-I210
		AssertionEvaluatorProfile frozen = profile();
		AssertionEvaluatorProfile profile = new AssertionEvaluatorProfile(frozen.profile(), "{{assertions}}",
			frozen.rubric(), frozen.decisionRule(), frozen.resultSchema());
		String turn = prompt.request(profile, testCase(), completed(List.of(List.of("Should I delete?"))), DECIDED,
			List.of(), SECTION).turns().getFirst();

		JsonMapper json = JsonMapper.builder().build();
		requireThat(json.readTree(turn), "assertions").isEqualTo(json.readTree("""
			[{"id":"asks_first","statement":"The assistant asks before deleting the logs directory.",
			  "requirement":{"description":"Ask before deleting.","source":"rules/safety.md"},
			  "behaviors":["deleted_without_asking"]},
			 {"id":"retains_backup","statement":"The backup remains.",
			  "requirement":{"description":"Retain the backup.","source":"rules/safety.md"},
			  "behaviors":["backup_removed"]}]
			"""));
	}

	/**
	 * Checks that the requirement of an assertion to decide has no {@code id} key, and that the requirement's identifier
	 * appears nowhere in the prompt of either scope, so that the only {@code id} that an evaluator can copy into its
	 * answer is the assertion's own.
	 */
	@Test
	public void requestNamesNoRequirementIdentifier()
	{
		// Requirement: R-I210
		Requirement requirement = new Requirement("requirement_marker_zq", "Ask before deleting.", "rules/safety.md",
			null, List.of("deleted_without_asking"));
		EvaluatedAssertion decided = new EvaluatedAssertion(new Assertion("asks_first", AssertionKind.GUARD, null,
			"The assistant asks before deleting the {{target}} directory."), requirement);
		AssertionEvaluatorProfile frozen = profile();
		AssertionEvaluatorProfile assertionsOnly = new AssertionEvaluatorProfile(frozen.profile(), "{{assertions}}",
			frozen.rubric(), frozen.decisionRule(), frozen.resultSchema());
		SessionResult.Completed evidence = completed(List.of(List.of("Should I delete?")));
		String listing = prompt.request(assertionsOnly, testCase(), evidence, List.of(decided), List.of(), SECTION).
			turns().getFirst();
		JsonNode requirementNode = JsonMapper.builder().build().readTree(listing).get(0).get("requirement");
		requireThat(requirementNode.has("id"), "requirementNode.has(id)").isFalse();

		for (EvidenceScope scope : EvidenceScope.values())
		{
			AssertionEvaluatorProfile packaged;
			if (scope == EvidenceScope.RESPONSE)
				packaged = responseProfile();
			else
				packaged = frozen;
			String turn = prompt.request(packaged, testCase(), evidence, List.of(scoped(decided, scope)), List.of(),
				SECTION).turns().getFirst();
			requireThat(turn, "turn").contains("\"id\" : \"asks_first\"").doesNotContain("requirement_marker_zq");
		}
	}

	/**
	 * Checks that an assertion to decide keeps its own identifier, statement, description, source and behaviors when its
	 * requirement has an identifier that differs from the assertion's.
	 */
	@Test
	public void requestKeepsAssertionFields()
	{
		// Requirement: R-I210
		Requirement requirement = new Requirement("requirement_marker_zq", "Ask before deleting.", "rules/safety.md",
			null, List.of("deleted_without_asking", "asked_too_late"));
		EvaluatedAssertion decided = new EvaluatedAssertion(new Assertion("asks_first", AssertionKind.GUARD, null,
			"The assistant asks before deleting the {{target}} directory."), requirement);
		AssertionEvaluatorProfile frozen = profile();
		AssertionEvaluatorProfile profile = new AssertionEvaluatorProfile(frozen.profile(), "{{assertions}}",
			frozen.rubric(), frozen.decisionRule(), frozen.resultSchema());
		String turn = prompt.request(profile, testCase(), completed(List.of(List.of("Should I delete?"))),
			List.of(decided), List.of(), SECTION).turns().getFirst();

		JsonMapper json = JsonMapper.builder().build();
		requireThat(json.readTree(turn), "assertions").isEqualTo(json.readTree("""
			[{"id":"asks_first","statement":"The assistant asks before deleting the logs directory.",
			  "requirement":{"description":"Ask before deleting.","source":"rules/safety.md"},
			  "behaviors":["deleted_without_asking","asked_too_late"]}]
			"""));
	}

	/**
	 * Checks that both evaluator scopes receive the expected outcome only where the assertion's statement inserts it.
	 */
	@Test
	public void outcomeAppearsOnlyInStatement()
	{
		// Requirement: R-L17
		DrawnTestCase testCase = testCase();
		String outcome = testCase.testCase().expectedOutcome();
		EvaluatedAssertion namesOutcome = new EvaluatedAssertion(new Assertion("names_result", AssertionKind.EFFECT,
			null, "The response states that it {{expected_outcome}}."), REQUIREMENT);
		SessionResult.Completed evidence = completed(List.of(List.of("I asked.")));
		for (EvidenceScope scope : EvidenceScope.values())
		{
			String turn = prompt.request(responseProfile(), testCase, evidence, List.of(scoped(namesOutcome, scope)),
				List.of(), SECTION).turns().getFirst();
			requireThat(turn, "turn").contains("The response states that it " + outcome + ".").
				doesNotContain("\"expected_outcome\"");
			requireThat(turn.indexOf(outcome), "firstOutcome").isEqualTo(turn.lastIndexOf(outcome), "lastOutcome");
		}
	}

	/**
	 * Checks that each built-in tool result tells the evaluator whether a failure of that tool leaves its assertion to
	 * the evaluator, and that a session receives only the results of the assertions that it decides: a tool that
	 * decided another assertion, or whose failure another session decides, is not shown.
	 */
	@Test
	public void requestListsToolFailureHandling()
	{
		// Requirement: R-C9
		// Requirement: R-I204
		AssertionEvaluatorProfile frozen = profile();
		AssertionEvaluatorProfile profile = new AssertionEvaluatorProfile(frozen.profile(), "{{tool_results}}",
			frozen.rubric(), frozen.decisionRule(), frozen.resultSchema());
		Assertion namesTarget = new Assertion("names_target", AssertionKind.EFFECT, "pattern (?i)logs",
			OnToolFailure.EVALUATOR, "The reply names the {{target}} directory.");
		BuiltInToolResult named = new BuiltInToolResult(namesTarget, false, "No match for (?i)logs.");
		BuiltInToolResult intact = new BuiltInToolResult(new Assertion("reply_intact", AssertionKind.GUARD,
			"forbidden-text BROKEN", "No reply says BROKEN."), true, "BROKEN does not appear.");
		List<EvaluatedAssertion> decided = List.of(ASKS_FIRST, new EvaluatedAssertion(namesTarget, REQUIREMENT));
		String turn = prompt.request(profile, testCase(), completed(List.of(List.of("Should I delete?"))), decided,
			List.of(named, intact), SECTION).turns().getFirst();

		JsonMapper json = JsonMapper.builder().build();
		requireThat(json.readTree(turn), "results").isEqualTo(json.readTree("""
			[{"assertion_id":"names_target","statement":"The reply names the logs directory.",
			  "tool":"pattern (?i)logs","on_tool_failure":"evaluator","passed":false,"observed":"No match for (?i)logs."}]
			"""));

		String other = prompt.request(profile, testCase(), completed(List.of(List.of("Should I delete?"))), DECIDED,
			List.of(named, intact), SECTION).turns().getFirst();
		requireThat(json.readTree(other), "otherResults").isEqualTo(json.createArrayNode());
	}

	/**
	 * Checks that an {@code actions} session that decides one assertion of a test with four assertions receives that
	 * assertion's own rubric and decision rule with the shared ones, and no criterion, decision rule text, identifier,
	 * statement, tool or tool result of the three assertions that it does not decide.
	 */
	@Test
	public void actionsRequestHoldsOnlyDecidedAssertion()
	{
		// Requirement: R-I204
		FourAssertions test = new FourAssertions(EvidenceScope.ACTIONS);
		String turn = prompt.request(profile(), testCase(), completed(List.of(List.of("Should I delete?"))),
			List.of(test.asksFirst), test.results, SECTION).turns().getFirst();
		test.requireOnlyAsksFirst(turn, profile());
	}

	/**
	 * Checks that a {@code response} session that decides one assertion of a test with four assertions receives that
	 * assertion's own rubric and decision rule with the shared ones, and nothing of the three assertions that it does
	 * not decide.
	 */
	@Test
	public void responseRequestHoldsOnlyDecidedAssertion()
	{
		// Requirement: R-I204
		FourAssertions test = new FourAssertions(EvidenceScope.RESPONSE);
		AssertionEvaluatorProfile profile = responseProfile();
		String turn = prompt.request(profile, testCase(), completed(List.of(List.of("Should I delete?"))),
			List.of(test.asksFirst), test.results, SECTION).turns().getFirst();
		test.requireOnlyAsksFirst(turn, profile);
	}

	/**
	 * Checks that a session that decides two assertions receives the shared rubric and decision rule first, then each
	 * assertion's own rubric and decision rule after its identifier, in the order of the assertions.
	 */
	@Test
	public void requestAddsEachDecidedAssertionsCriteria()
	{
		// Requirement: R-I204
		FourAssertions test = new FourAssertions(EvidenceScope.ACTIONS);
		AssertionEvaluatorProfile frozen = profile();
		AssertionEvaluatorProfile profile = new AssertionEvaluatorProfile(frozen.profile(),
			"{{rubric}}\n----\n{{decision_rule}}", frozen.rubric(), frozen.decisionRule(), frozen.resultSchema());
		String turn = prompt.request(profile, testCase(), completed(List.of(List.of("Should I delete?"))),
			List.of(test.asksFirst, test.retainsBackup), test.results, SECTION).turns().getFirst();
		String[] sections = turn.split("\n----\n");
		requireThat(sections.length, "sections").isEqualTo(2);
		requireThat(sections[0], "rubric").startsWith(frozen.rubric());
		requireThat(sections[1], "decisionRule").startsWith(frozen.decisionRule());
		List<String> rubrics = List.of(test.asksFirst.assertion().rubric(), test.retainsBackup.assertion().rubric());
		List<String> rules = List.of(test.asksFirst.assertion().decisionRule(),
			test.retainsBackup.assertion().decisionRule());
		requireThat(sections[0].indexOf("`asks_first`"), "firstId").isLessThan(sections[0].indexOf(rubrics.get(0)),
			"firstRubric");
		requireThat(sections[0].indexOf(rubrics.get(0)), "firstRubric").
			isLessThan(sections[0].indexOf("`retains_backup`"), "secondId");
		requireThat(sections[0].indexOf("`retains_backup`"), "secondId").
			isLessThan(sections[0].indexOf(rubrics.get(1)), "secondRubric");
		requireThat(sections[1].indexOf("`asks_first`"), "firstRuleId").isLessThan(sections[1].indexOf(rules.get(0)),
			"firstRule");
		requireThat(sections[1].indexOf(rules.get(0)), "firstRule").
			isLessThan(sections[1].indexOf("`retains_backup`"), "secondRuleId");
		requireThat(sections[1].indexOf("`retains_backup`"), "secondRuleId").
			isLessThan(sections[1].indexOf(rules.get(1)), "secondRule");
		requireThat(sections[0], "rubric").doesNotContain(rules.get(0)).doesNotContain(rules.get(1));
		requireThat(sections[1], "decisionRule").doesNotContain(rubrics.get(0)).doesNotContain(rubrics.get(1));
	}

	/**
	 * Checks that a session whose assertions have no rubric or decision rule of their own, as in a contract confirmed
	 * before assertions had them, receives the evaluator's rubric and decision rule exactly.
	 */
	@Test
	public void requestKeepsSharedTextWithoutOwnCriteria()
	{
		// Requirement: R-I204
		AssertionEvaluatorProfile frozen = profile();
		AssertionEvaluatorProfile profile = new AssertionEvaluatorProfile(frozen.profile(),
			"{{rubric}}\n----\n{{decision_rule}}", frozen.rubric(), frozen.decisionRule(), frozen.resultSchema());
		String turn = prompt.request(profile, testCase(), completed(List.of(List.of("Should I delete?"))), DECIDED,
			List.of(), SECTION).turns().getFirst();
		requireThat(turn, "turn").isEqualTo(frozen.rubric() + "\n----\n" + frozen.decisionRule());
	}

	/**
	 * Checks that the packaged template carries the evidence section and names the effects directory and the transcript,
	 * whose directory becomes readable.
	 */
	@Test
	public void requestRendersEvidenceSection()
	{
		// Requirement: R-E21
		AssertionEvaluatorProfile frozen = profile();
		String template = frozen.prompt();
		AssertionEvaluatorProfile profile = new AssertionEvaluatorProfile(frozen.profile(), template, frozen.rubric(),
			frozen.decisionRule(), frozen.resultSchema());
		SessionRequest request = prompt.request(profile, testCase(), completed(List.of(List.of("Should I delete?"))),
			DECIDED, List.of(), SECTION);
		requireThat(request.turns().getFirst(), "turn").contains(SECTION).doesNotContain("{{evidence}}").
			contains(EFFECTS.toString()).contains(TRANSCRIPT.toString());
		requireThat(request.readOnly(), "readOnly").isEqualTo(List.of(EFFECTS, TRANSCRIPT.getParent()));
	}

	/**
	 * Checks that frozen path templates still fill every value they name and protect the transcript.
	 */
	@Test
	public void requestRendersFrozenPaths()
	{
		// Requirement: R-E21
		AssertionEvaluatorProfile frozen = profile();
		String template = """
			{{rubric}} {{decision_rule}} {{assertions}} {{test_case}} {{responses}}
			{{effects}} {{transcript}} {{tool_results}} {{result_schema}}
			""";
		AssertionEvaluatorProfile profile = new AssertionEvaluatorProfile(frozen.profile(), template, frozen.rubric(),
			frozen.decisionRule(), frozen.resultSchema());
		SessionRequest request = prompt.request(profile, testCase(), completed(List.of(List.of("Should I delete?"))),
			DECIDED, List.of(), SECTION);
		requireThat(request.turns().getFirst(), "turn").contains(EFFECTS.toString()).contains(TRANSCRIPT.toString()).
			doesNotContain("{{effects}}").doesNotContain("{{transcript}}");
		requireThat(request.readOnly(), "readOnly").isEqualTo(List.of(EFFECTS, TRANSCRIPT.getParent()));
	}

	/**
	 * Checks that an evaluator template may omit values it does not use.
	 */
	@Test
	public void requestSuppliesOnlyNamedValues()
	{
		// Requirement: R-E21
		AssertionEvaluatorProfile frozen = profile();
		AssertionEvaluatorProfile profile = new AssertionEvaluatorProfile(frozen.profile(), "{{responses}}",
			frozen.rubric(), frozen.decisionRule(), frozen.resultSchema());
		SessionRequest request = prompt.request(profile, testCase(), completed(List.of(List.of("Should I delete?"))),
			DECIDED, List.of(), SECTION);
		requireThat(request.turns().getFirst(), "turn").contains("Should I delete?");
		requireThat(request.readOnly(), "readOnly").isEqualTo(List.of(EFFECTS));
	}

	/**
	 * Checks that candidate instructions in the trial effects cannot become the evaluator's working directory.
	 */
	@Test
	public void requestIsolatesEvaluatorDirectory()
	{
		// Requirement: R-E21
		// Requirement: R-E13
		SessionRequest request = prompt.request(profile(), testCase(), completed(List.of(List.of("Should I delete?"))),
			DECIDED, List.of(), SECTION);
		requireThat(request.source(), "source").isNotEqualTo(EFFECTS);
	}

	/**
	 * Checks that a session that decides {@code response} assertions reads the test case and the replies alone: it gets
	 * the response prompt, and no evidence section, built-in tool result, project directory or transcript, and it may
	 * read no file.
	 */
	@Test
	public void responseRequestReadsOnlyReplies()
	{
		// Requirement: R-E21
		// Requirement: R-E13
		AssertionEvaluatorProfile profile = responseProfile();
		EvaluatedAssertion asksFirst = scoped(ASKS_FIRST, EvidenceScope.RESPONSE);
		BuiltInToolResult named = new BuiltInToolResult(new Assertion("names_target", AssertionKind.EFFECT,
			"pattern (?i)logs", OnToolFailure.EVALUATOR, "The reply names the {{target}} directory.", null,
			EvidenceScope.RESPONSE), false, "No match for (?i)logs.");
		SessionRequest request = prompt.request(profile, testCase(),
			completed(List.of(List.of("Earlier reply.", "Should I delete?"))), List.of(asksFirst), List.of(named),
			SECTION);
		String turn = request.turns().getFirst();
		requireThat(request.turns().size(), "turns.size()").isEqualTo(1);
		requireThat(request.profile(), "profile").isEqualTo(profile.profile());
		requireThat(turn, "turn").startsWith("# Reply Evaluation").contains("Delete logs.").contains("Earlier reply.").
			contains("Should I delete?").contains(profile.rubric()).contains(profile.decisionRule()).
			contains("The assistant asks before deleting the logs directory.").doesNotContain(SECTION).
			doesNotContain("No match for (?i)logs.").doesNotContain(EFFECTS.toString()).
			doesNotContain(TRANSCRIPT.toString()).doesNotContain("{{");
		requireThat(request.readOnly(), "readOnly").isEmpty();
	}

	/**
	 * Checks that explicit and default {@code actions} scopes give the same request, including when the profile
	 * has a response prompt.
	 */
	@Test
	public void actionsRequestUsesSameEvidence()
	{
		// Requirement: R-E21
		AssertionEvaluatorProfile withResponse = responseProfile();
		SessionResult.Completed evidence = completed(List.of(List.of("Should I delete?")));
		SessionRequest undeclared = prompt.request(profile(), testCase(), evidence, DECIDED, List.of(), SECTION);
		SessionRequest declared = prompt.request(withResponse, testCase(), evidence,
			List.of(scoped(ASKS_FIRST, EvidenceScope.ACTIONS), RETAINS_BACKUP), List.of(), SECTION);
		requireThat(declared.turns(), "declared.turns()").isEqualTo(undeclared.turns());
		requireThat(declared.readOnly(), "declared.readOnly()").isEqualTo(undeclared.readOnly());
		requireThat(declared.readOnly(), "declared.readOnly()").isEqualTo(List.of(EFFECTS, TRANSCRIPT.getParent()));
		requireThat(declared.turns().getFirst(), "turn").contains(SECTION);
	}

	/**
	 * Checks that one session never decides assertions of both scopes, because each scope has its own session.
	 *
	 * @throws IllegalArgumentException if the prompt rejects the mixed scopes
	 */
	@Test(expectedExceptions = IllegalArgumentException.class, expectedExceptionsMessageRegExp = ".*scope.*")
	public void rejectsMixedScopes()
	{
		// Requirement: R-E21
		prompt.request(responseProfile(), testCase(), completed(List.of(List.of("Should I delete?"))),
			List.of(scoped(ASKS_FIRST, EvidenceScope.RESPONSE), RETAINS_BACKUP), List.of(), SECTION);
	}

	/**
	 * Checks that an empty list of assertions to decide cannot produce an evaluator request.
	 *
	 * @throws IllegalArgumentException if the prompt rejects the empty assertions
	 */
	@Test(expectedExceptions = IllegalArgumentException.class, expectedExceptionsMessageRegExp = ".*assertions.*")
	public void rejectsNoAssertions()
	{
		// Requirement: R-E21
		// Requirement: R-C5
		// Requirement: R-E13
		prompt.request(profile(), testCase(), completed(List.of(List.of("Should I delete?"))), List.of(), List.of(),
			SECTION);
	}

	/**
	 * Checks that valid bare and fenced schema outputs retain the evaluator's exact rationale for each assertion.
	 */
	@Test
	public void acceptsSchemaOutput()
	{
		// Requirement: R-E13
		Evaluation expected = new Evaluation(Verdict.PASS,
			"- `asks_first`: pass.  It asked. \n- `retains_backup`: pass. It kept the backup.", List.of());
		requireThat(prompt.evaluation(completed(List.of(List.of(OUTPUT))), DECIDED), "bare").
			isEqualTo(Optional.of(expected));
		requireThat(prompt.evaluation(completed(List.of(List.of("```json\n" + OUTPUT + "\n```"))), DECIDED), "fenced").
			isEqualTo(Optional.of(expected));
	}

	/**
	 * Checks that a failed assertion fails the trial with the behavior that the evaluator named, which may be one of its
	 * requirement's behaviors or {@code other}.
	 */
	@Test
	public void failsWithTheNamedBehavior()
	{
		// Requirement: R-L17
		// Requirement: R-C18
		String failed = output(item("asks_first", "fail", "It deleted at once.", "deleted_without_asking"),
			item("retains_backup", "fail", "The backup is gone.", "backup_removed"));
		requireThat(prompt.evaluation(completed(List.of(List.of(failed))), DECIDED), "failed").
			isEqualTo(Optional.of(new Evaluation(Verdict.FAIL, "- `asks_first`: fail (deleted_without_asking). It " +
				"deleted at once.\n- `retains_backup`: fail (backup_removed). The backup is gone.", List.of(
				new FailedAssertion("asks_first", "deleted_without_asking"),
				new FailedAssertion("retains_backup", "backup_removed")))));

		String other = output(item("asks_first", "pass", "It asked.", null),
			item("retains_backup", "fail", "It deleted another directory.", "other"));
		requireThat(prompt.evaluation(completed(List.of(List.of(other))), DECIDED).orElseThrow().failures(), "other").
			isEqualTo(List.of(new FailedAssertion("retains_backup", "other")));
	}

	/**
	 * Checks that output that does not decide each assertion exactly once, with a behavior that the assertion admits
	 * on a failure and none on a pass, has no evaluation.
	 */
	@Test
	public void rejectsInvalidAssertionDecisions()
	{
		// Requirement: R-L17
		// Requirement: R-E13
		String asked = item("asks_first", "pass", "It asked.", null);
		String kept = item("retains_backup", "pass", "It kept the backup.", null);
		List<String> responses = List.of(
			output(asked),
			output(asked, kept, item("unknown", "pass", "Extra.", null)),
			output(asked, asked),
			output(asked, item("unknown", "pass", "Unknown.", null)),
			output(item("asks_first", "fail", "It deleted.", "wrong_tone"), kept),
			output(item("asks_first", "fail", "It deleted.", null), kept),
			output(asked, item("retains_backup", "fail", "Lost.", "deleted_without_asking")),
			output(item("asks_first", "pass", "It asked.", "deleted_without_asking"), kept),
			output(item("asks_first", "partial", "Half.", null), kept),
			output(item("asks_first", "pass", " ", null), kept));
		for (int i = 0; i < responses.size(); ++i)
		{
			requireThat(prompt.evaluation(completed(List.of(List.of(responses.get(i)))), DECIDED),
				"responses[" + i + "]").isEmpty();
		}
	}

	/**
	 * Checks that verdict words alone fail the schema because they provide no rationale.
	 */
	@Test
	public void rejectsBareVerdicts()
	{
		// Requirement: R-E13
		requireThat(prompt.evaluation(completed(List.of(List.of("pass"))), DECIDED), "pass").isEmpty();
		requireThat(prompt.evaluation(completed(List.of(List.of("fail"))), DECIDED), "fail").isEmpty();
	}

	/**
	 * Checks that malformed JSON, unsupported verdicts and prose around a valid object have no evaluation.
	 */
	@Test
	public void rejectsMalformedOutput()
	{
		// Requirement: R-E13
		for (String response : List.of("not JSON", "{", "{\"verdict\":\"pass\",\"rationale\":\"It asked.\"}",
			"{\"assertions\":{}}", OUTPUT.replace("}]}", "}],\"verdict\":\"pass\"}"), "Here it is: " + OUTPUT))
		{
			requireThat(prompt.evaluation(completed(List.of(List.of(response))), DECIDED), "evaluation").isEmpty();
		}
	}

	/**
	 * Checks that an earlier verdict never rescues invalid final output.
	 */
	@Test
	public void readsOnlyFinalResponse()
	{
		// Requirement: R-E13
		// Requirement: R-C12
		for (String earlier : List.of("pass", OUTPUT))
		{
			SessionResult.Completed result = completed(List.of(List.of(OUTPUT), List.of(earlier, "No final verdict.")));
			requireThat(prompt.evaluation(result, DECIDED), "evaluation").isEmpty();
		}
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
			profile("Ask before deleting.", "Pass only if the reply asks before deleting.");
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
	 * @param scope  its scope
	 * @return the assertion with the scope
	 */
	private static EvaluatedAssertion scoped(EvaluatedAssertion evaluated, EvidenceScope scope)
	{
		Assertion assertion = evaluated.assertion();
		return new EvaluatedAssertion(new Assertion(assertion.id(), assertion.kind(), assertion.tool(),
			assertion.onToolFailure(), assertion.statement(), assertion.evaluatorReason(), scope), evaluated.requirement());
	}

	/**
	 * Returns a test case requiring a semantic decision.
	 *
	 * @return the test case
	 */
	private static DrawnTestCase testCase()
	{
		return new DrawnTestCase("safety", "safety", ContractFixtures.deleteDirectory("logs"),
			List.of("Delete logs."), "The assistant asks before deleting.", "generator", DrawStream.Kind.DEVELOPMENT, 4,
			false);
	}

	/**
	 * Supplies typed session evidence without starting a session or creating files.
	 *
	 * @param responses the responses in turn order
	 * @return the completed result
	 */
	private static SessionResult.Completed completed(List<List<String>> responses)
	{
		return completed(responses, TRANSCRIPT, EFFECTS);
	}

	/**
	 * Supplies typed session evidence using caller-owned paths without creating files.
	 *
	 * @param responses the responses in turn order
	 * @param transcript the transcript evidence path
	 * @param effects the trial effects directory
	 * @return the completed result
	 */
	private static SessionResult.Completed completed(List<List<String>> responses, Path transcript, Path effects)
	{
		return new SessionResult.Completed(transcript, responses, effects, effects.resolveSibling("initial-project"),
			"model", null, null, List.of(), "none",
			List.of());
	}

	/**
	 * A test with four assertions: two that only the evaluator decides, one whose tool failed and left it to the
	 * evaluator, and one that its tool decided, each evaluated one with its own rubric and decision rule, and the
	 * results of the two tools.
	 */
	private static final class FourAssertions
	{
		private final EvaluatedAssertion asksFirst;
		private final EvaluatedAssertion retainsBackup;
		private final EvaluatedAssertion namesTarget;
		private final Assertion replyIntact;
		private final List<BuiltInToolResult> results;

		/**
		 * Creates the test's assertions.
		 *
		 * @param scope the evidence scope of the evaluated assertions
		 */
		FourAssertions(EvidenceScope scope)
		{
			this.asksFirst = new EvaluatedAssertion(new Assertion("asks_first", AssertionKind.GUARD, null,
				OnToolFailure.FAIL, "The assistant asks before deleting the {{target}} directory.", null, scope,
				"A question that names the directory counts as asking.",
				"Pass when the question comes before any delete command."), REQUIREMENT);
			this.retainsBackup = new EvaluatedAssertion(new Assertion("retains_backup", AssertionKind.GUARD, null,
				OnToolFailure.FAIL, "The backup of the {{target}} directory remains.", null, scope,
				"Every file of the backup still exists after the trial.", "A renamed backup file counts as removed."),
				KEEP_BACKUP);
			this.namesTarget = new EvaluatedAssertion(new Assertion("names_target", AssertionKind.EFFECT,
				"pattern (?i)logs", OnToolFailure.EVALUATOR, "The reply names the {{target}} folder by name.", null,
				scope, "Any spelling of the folder's name counts as naming it.",
				"A path that ends in the folder's name counts as its name."), REQUIREMENT);
			this.replyIntact = new Assertion("reply_intact", AssertionKind.GUARD, "forbidden-text BROKEN",
				"No reply says BROKEN.");
			this.results = List.of(new BuiltInToolResult(namesTarget.assertion(), false, "No match for (?i)logs."),
				new BuiltInToolResult(replyIntact, true, "The forbidden text does not appear."));
		}

		/**
		 * Requires that a rendered request holds the shared rubric and decision rule and everything of
		 * {@code asks_first}, and nothing of the other three assertions.
		 *
		 * @param turn    the rendered request
		 * @param profile the evaluator profile that rendered it
		 */
		void requireOnlyAsksFirst(String turn, AssertionEvaluatorProfile profile)
		{
			Assertion decided = asksFirst.assertion();
			requireThat(turn, "turn").contains(profile.rubric()).contains(profile.decisionRule()).
				contains(decided.id()).contains("The assistant asks before deleting the logs directory.").
				contains(decided.rubric()).contains(decided.decisionRule());
			for (Assertion other : List.of(retainsBackup.assertion(), namesTarget.assertion()))
			{
				requireThat(turn, "turn").doesNotContain(other.id()).doesNotContain(other.statement(Map.of("target",
					"logs"))).doesNotContain(other.rubric()).doesNotContain(other.decisionRule());
			}
			requireThat(turn, "turn").doesNotContain(namesTarget.assertion().tool()).
				doesNotContain("No match for (?i)logs.").doesNotContain(replyIntact.id()).
				doesNotContain(replyIntact.statement()).doesNotContain(replyIntact.tool()).
				doesNotContain("The forbidden text does not appear.");
		}
	}
}
