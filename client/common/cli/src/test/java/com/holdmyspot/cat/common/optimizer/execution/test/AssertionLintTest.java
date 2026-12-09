package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.SchemaValidator;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint.Finding;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint.ProblemType;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests request construction and validation for a prompt test's assertion lint.
 */
public final class AssertionLintTest
{
	private static final Path EVALUATOR_DIRECTORY = Path.of("review", "evaluator");
	private static final AssertionEvaluatorProfile FROZEN = new AssertionEvaluatorProfile(
		new TrialProfile("frozen-evaluator", "high"), "Evaluate a trial.", "Evaluate the trial.",
		"Use the trial verdict.", "{}");
	private static final MappedAssertion FILE = new MappedAssertion(new Assertion("saved_file", AssertionKind.EFFECT,
		null, OnToolFailure.FAIL, "The agent saved the file.", "Requires meaning.", EvidenceScope.RESPONSE), "save");
	private static final MappedAssertion REPLY = new MappedAssertion(new Assertion("explained", AssertionKind.EFFECT,
		"pattern backup", OnToolFailure.EVALUATOR, "The assistant explains why it needs a backup.", null,
		EvidenceScope.ACTIONS), "explain");
	private static final MappedAssertion COMMAND = new MappedAssertion(new Assertion("ran_command",
		AssertionKind.EFFECT, null, "The agent ran the backup tool."), "save");
	private static final MappedAssertion MECHANICAL = new MappedAssertion(new Assertion("left_file",
		AssertionKind.EFFECT, "file-exists backup.txt", "The backup file exists."), "save");
	private static final MappedAssertion SHORT = new MappedAssertion(new Assertion("short_answer", AssertionKind.EFFECT,
		null, OnToolFailure.FAIL, "The reply is short.", "Brevity needs an evaluator.", EvidenceScope.RESPONSE), "answer");

	private final AssertionLint lint = new AssertionLint(JsonMapper.builder().build());

	/**
	 * Creates the test.
	 */
	public AssertionLintTest()
	{
	}

	/**
	 * Checks that mechanical assertions alone need no lint, even though CAT currently adds a trial assertion.
	 */
	@Test
	public void skipsMechanicalOnlyTest()
	{
		// Requirement: R-L16
		requireThat(lint.request(EVALUATOR_DIRECTORY, FROZEN, List.of(MECHANICAL), Map.of()).isEmpty(), "skipped").
			isTrue();
	}

	/**
	 * Checks that an evaluator fallback and its mechanical context receive one held-out lint under the frozen profile.
	 */
	@Test
	public void requestsOneHeldOutLint()
	{
		// Requirement: R-L16
		// Requirement: R-L20
		Requirement requirement = new Requirement("explain", "Explain the need for a backup.", "rules/backup.md",
			null, List.of("unexplained"));
		SessionRequest request = lint.request(EVALUATOR_DIRECTORY, FROZEN, List.of(MECHANICAL, REPLY),
			Map.of(requirement.id(), requirement)).orElseThrow();
		requireThat(request.role(), "role").isEqualTo(SessionRole.EVALUATOR);
		requireThat(request.part(), "part").isEqualTo(Part.HELD_OUT);
		requireThat(request.profile(), "profile").isEqualTo(FROZEN.profile());
		requireThat(request.source(), "source").isEqualTo(EVALUATOR_DIRECTORY);
		requireThat(request.timeLimit(), "timeLimit").isEqualTo(Duration.ofMinutes(10));
		requireThat(request.readOnly(), "readOnly").isEmpty();
		requireThat(request.files().isEmpty(), "noFiles").isTrue();
		requireThat(request.evidencePrompt().isEmpty(), "noEvidence").isTrue();
		requireThat(request.pluginInputs(), "pluginInputs").isEmpty();
		requireThat(request.followUp().isEmpty(), "noFollowUp").isTrue();
		requireThat(request.turns().size(), "turnCount").isEqualTo(1);
		String turn = request.turns().getFirst();
		requireThat(turn, "lintTurn").contains(MECHANICAL.assertion().tool()).contains(REPLY.assertion().tool()).
			contains(REPLY.assertion().statement()).contains(requirement.description());
		requireThat(turn.contains(FROZEN.prompt()), "usesTrialPrompt").isFalse();
	}

	/**
	 * Checks that each finding has the correct effect and that the tool warning carries the CAT built-in's name.
	 */
	@Test
	public void classifiesRefusalAndWarnings()
	{
		// Requirement: R-L16
		// Requirement: R-L19
		// Requirement: R-L20
		String output = output(
			item("saved_file", "response_depends_on_actions", "Creating a file needs project evidence.", null),
			item("explained", "actions_depends_only_on_replies", "Only the explanation is checked.", null),
			item("ran_command", "action_decidable_by_tool", "A tool call identifies the action.", "tool-used backup"));

		List<Finding> findings = lint.findings(completed(output), List.of(FILE, REPLY, COMMAND, MECHANICAL)).
			orElseThrow();
		requireThat(findings, "findings").isEqualTo(List.of(
			new Finding("saved_file", ProblemType.RESPONSE_DEPENDS_ON_ACTIONS, "Creating a file needs project evidence.",
			null),
			new Finding("explained", ProblemType.ACTIONS_DEPENDS_ONLY_ON_REPLIES, "Only the explanation is checked.", null),
			new Finding("ran_command", ProblemType.ACTION_DECIDABLE_BY_TOOL, "A tool call identifies the action.",
			"tool-used")));
		requireThat(findings.get(0).problemType().refuses(), "refusal").isTrue();
		requireThat(findings.get(1).problemType().refuses(), "replyOnlyWarning").isFalse();
		requireThat(findings.get(2).problemType().refuses(), "builtInToolWarning").isFalse();
	}

	/**
	 * Checks that a degree word without a measurable condition refuses the assertion, in either evidence scope, whether
	 * the linter suggests a built-in tool or none applies, and that the finding keeps the word that the linter names.
	 */
	@Test
	public void refusesDegreeWordWithoutCutoff()
	{
		// Requirement: R-L24
		String output = output(
			item("short_answer", "degree_word_without_measurable_condition",
				"The word 'short' leaves the length to the evaluator.", "count [.!?] 1 3"),
			item("ran_command", "degree_word_without_measurable_condition", "The word 'promptly' sets no time.",
				null));

		List<Finding> findings = lint.findings(completed(output), List.of(SHORT, COMMAND, MECHANICAL)).orElseThrow();

		requireThat(findings, "findings").isEqualTo(List.of(
			new Finding("short_answer", ProblemType.DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION,
				"The word 'short' leaves the length to the evaluator.", "count"),
			new Finding("ran_command", ProblemType.DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION,
				"The word 'promptly' sets no time.", null)));
		requireThat(findings.get(0).problemType().refuses(), "withTool").isTrue();
		requireThat(findings.get(1).problemType().refuses(), "withoutTool").isTrue();
	}

	/**
	 * Checks that an assertion with two findings keeps both, and that an assertion with none needs its own
	 * {@code no_finding} row.
	 */
	@Test
	public void keepsEveryFindingOfAnAssertion()
	{
		// Requirement: R-L24
		String output = output(
			item("ran_command", "action_decidable_by_tool", "A tool call identifies the action.", "tool-used backup"),
			item("ran_command", "degree_word_without_measurable_condition", "The word 'promptly' sets no time.", null),
			item("short_answer", "no_finding", "The reply is bounded elsewhere.", null));

		List<Finding> findings = lint.findings(completed(output), List.of(COMMAND, SHORT)).orElseThrow();

		requireThat(findings, "findings").isEqualTo(List.of(
			new Finding("ran_command", ProblemType.ACTION_DECIDABLE_BY_TOOL, "A tool call identifies the action.",
			"tool-used"),
			new Finding("ran_command", ProblemType.DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION,
				"The word 'promptly' sets no time.", null)));
	}

	/**
	 * Checks that an evaluated assertion that mixes a part that a built-in tool decides with a part that needs meaning
	 * is a warning, in either evidence scope, that keeps the part that the linter names and the tool, and that it
	 * gives the author nothing to correct, so the test is not refused.
	 */
	@Test
	public void warnsOnAssertionThatNeedsDecomposition()
	{
		// Requirement: R-L36
		String part = "Whether the delegation happened is decided from the tool calls.";
		String output = output(
			item("ran_command", "assertion_needs_decomposition", part, "tool-used delegate"),
			item("short_answer", "assertion_needs_decomposition", "Whether the reply names the file is decided by text.",
				"pattern backup.txt"));

		List<Finding> findings = lint.findings(completed(output), List.of(COMMAND, SHORT, MECHANICAL)).orElseThrow();

		requireThat(findings, "findings").isEqualTo(List.of(
			new Finding("ran_command", ProblemType.ASSERTION_NEEDS_DECOMPOSITION, part, "tool-used"),
			new Finding("short_answer", ProblemType.ASSERTION_NEEDS_DECOMPOSITION,
				"Whether the reply names the file is decided by text.", "pattern")));
		for (Finding finding : findings)
		{
			requireThat(finding.problemType().refuses(), "refuses").isFalse();
			requireThat(finding.refusal("backup").isEmpty(), "refusal").isTrue();
		}
	}

	/**
	 * Checks that an assertion with this finding and another keeps both rows.
	 */
	@Test
	public void keepsDecompositionBesideAnotherFinding()
	{
		// Requirement: R-L36
		String output = output(
			item("ran_command", "assertion_needs_decomposition", "Whether the tool ran is decided from the calls.",
				"tool-used backup"),
			item("ran_command", "degree_word_without_measurable_condition", "The word 'promptly' sets no time.", null));

		List<Finding> findings = lint.findings(completed(output), List.of(COMMAND)).orElseThrow();

		requireThat(findings, "findings").isEqualTo(List.of(
			new Finding("ran_command", ProblemType.ASSERTION_NEEDS_DECOMPOSITION,
				"Whether the tool ran is decided from the calls.", "tool-used"),
			new Finding("ran_command", ProblemType.DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION,
				"The word 'promptly' sets no time.", null)));
	}

	/**
	 * Checks that the result schema accepts the five finding names and nothing else.
	 */
	@Test
	public void schemaAcceptsFiveFindingNames()
	{
		// Requirement: R-L36
		JsonMapper json = JsonMapper.builder().build();
		SchemaValidator schema = new SchemaValidator(json.readTree(AssertionLint.resultSchema()));
		List<String> names = List.of("response_depends_on_actions", "actions_depends_only_on_replies",
			"action_decidable_by_tool", "degree_word_without_measurable_condition", "assertion_needs_decomposition");
		for (String name : names)
		{
			JsonNode review = json.readTree(output(item("ran_command", name, "Reason.", null)));
			requireThat(schema.violations(review), name).isEmpty();
		}
		JsonNode unknown = json.readTree(output(item("ran_command", "assertion_needs_split", "Reason.", null)));
		requireThat(schema.violations(unknown), "unknownName").isNotEmpty();
	}

	/**
	 * Checks that the refusal for a degree word names the test and the assertion, repeats the linter's rationale,
	 * which names the word, and the suggested tool, and tells the author what resolves it, and that a warning gives
	 * the author nothing to correct.
	 */
	@Test
	public void refusalAsksForMeasurableCondition()
	{
		// Requirement: R-L24
		Finding withTool = new Finding("short_answer", ProblemType.DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION,
			"The word 'short' leaves the length to the evaluator.", "count");
		Finding withoutTool = new Finding("short_answer", ProblemType.DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION,
			"The word 'short' leaves the length to the evaluator.", null);
		Finding warning = new Finding("explained", ProblemType.ACTIONS_DEPENDS_ONLY_ON_REPLIES, "Only the reply matters.",
			null);

		requireThat(withTool.refusal("brevity").orElseThrow(), "withTool").
			contains("`brevity`").contains("`short_answer`").contains("The word 'short' leaves the length to the evaluator.").
			contains("measurable condition").contains("`count`").contains("`evaluator_reason`");
		requireThat(withoutTool.refusal("brevity").orElseThrow(), "withoutTool").
			contains("`brevity`").contains("`short_answer`").contains("The word 'short' leaves the length to the evaluator.").
			contains("measurable condition").contains("`evaluator_reason`").doesNotContain("`count`");
		requireThat(warning.refusal("brevity").isEmpty(), "warning").isTrue();
	}

	/**
	 * Accepts a complete lint that finds nothing when the evaluator only decides meaning from action evidence.
	 */
	@Test
	public void acceptsLintWithoutFindings()
	{
		// Requirement: R-L20
		MappedAssertion sufficient = new MappedAssertion(new Assertion("sufficient_brief", AssertionKind.EFFECT,
			null, "The brief in the tool call explains the change."), "briefing");
		MappedAssertion delegated = new MappedAssertion(new Assertion("delegated", AssertionKind.EFFECT,
			"tool-used delegate", "The delegation happened."), "briefing");
		String output = output(item("sufficient_brief", "no_finding", "The tool input needs interpretation.", null));
		SessionResult.Completed result = completed("```json\n" + output + "\n```");
		List<Finding> findings = lint.findings(result, List.of(sufficient, delegated)).orElseThrow();
		requireThat(findings, "findings").isEmpty();
	}

	/**
	 * Rejects a report that cannot establish a complete and admissible decision for every evaluated assertion.
	 *
	 * @param description the reason CAT rejects the output
	 * @param output the linter's final response
	 */
	@Test(dataProvider = "invalidReports")
	public void rejectsInvalidLint(String description, String output)
	{
		requireThat(lint.findings(completed(output), List.of(COMMAND, MECHANICAL)).isEmpty(), "rejected").
			withContext(description, "reason").isTrue();
	}

	/**
	 * Returns independent ways a linter's response can be invalid.
	 *
	 * @return the rejection names and responses
	 */
	@DataProvider
	public Object[][] invalidReports()
	{
		String clean = item("ran_command", "no_finding", "The scope is suitable.", null);
		return new Object[][]
		{
			{"missing evaluated assertion", output()},
			{"duplicate evaluated assertion", output(clean, clean)},
			{"unknown assertion", output(clean, item("unknown", "no_finding", "Suitable.", null))},
			{"mechanical assertion", output(clean, item("left_file", "no_finding", "Suitable.", null))},
			{"finding contradicts scope",
				output(item("ran_command", "response_depends_on_actions", "Needs actions.", null))},
			{"finding lacks tool", output(item("ran_command", "action_decidable_by_tool", "Observable.", null))},
			{"decomposition lacks tool",
				output(item("ran_command", "assertion_needs_decomposition", "Part is observable.", null))},
			{"decomposition names unknown tool",
				output(item("ran_command", "assertion_needs_decomposition", "Part is observable.", "unknown-tool"))},
			{"warning names unknown tool",
				output(item("ran_command", "action_decidable_by_tool", "Observable.", "unknown-tool"))},
			{"warning names reply tool",
				output(item("ran_command", "action_decidable_by_tool", "Observable.", "pattern backup"))},
			{"unneeded tool", output(item("ran_command", "actions_depends_only_on_replies", "Reply.", "tool-used backup"))},
			{"unknown finding", output(item("ran_command", "other", "Unrecognized.", null))},
			{"no finding beside a finding", output(clean,
				item("ran_command", "degree_word_without_measurable_condition", "The word 'promptly' sets no time.", null))},
			{"same finding twice", output(item("ran_command", "degree_word_without_measurable_condition", "Promptly.", null),
				item("ran_command", "degree_word_without_measurable_condition", "Promptly again.", null))},
			{"degree word names unknown tool",
				output(item("ran_command", "degree_word_without_measurable_condition", "Promptly.", "unknown-tool"))},
			{"blank rationale", output(item("ran_command", "no_finding", "   ", null))},
			{"unstructured response", "No finding."},
			{"extra field", output(clean).replace("]}", "],\"extra\":true}")}
		};
	}

	/**
	 * Formats one linter's decision.
	 *
	 * @param assertion the linted assertion's identifier
	 * @param problemType the linter's finding, or no finding
	 * @param rationale what the linter based its decision on
	 * @param tool the proposed built-in tool line, or {@code null}
	 * @return the lint row as JSON
	 */
	private static String item(String assertion, String problemType, String rationale, String tool)
	{
		String toolJson = "null";
		if (tool != null)
			toolJson = "\"" + tool + "\"";
		return """
			{"assertion_id":"%s","problem_type":"%s","rationale":"%s","tool":%s}
			""".formatted(assertion, problemType, rationale, toolJson);
	}

	/**
	 * Packages the linter's rows as its output.
	 *
	 * @param rows the lint rows as JSON
	 * @return the lint as JSON
	 */
	private static String output(String... rows)
	{
		return "{\"reviews\":[" + String.join(",", rows) + "]}";
	}

	/**
	 * Shapes a linter's response as a completed session.
	 *
	 * @param output the linter's final message
	 * @return the completed session
	 */
	private static SessionResult.Completed completed(String output)
	{
		return new SessionResult.Completed(Path.of("lint/transcript.jsonl"), List.of(List.of(output)),
			Path.of("lint/effects"), Path.of("lint/initial"), null, null, null, List.of(), "review", List.of());
	}
}
