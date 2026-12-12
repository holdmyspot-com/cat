package com.holdmyspot.cat.common.optimizer.execution.prompt.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInTool;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint;
import com.holdmyspot.cat.common.optimizer.execution.prompt.AssertionLintPrompt;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;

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
 * Tests the instructions for linting a test's assertion scopes.
 */
public final class AssertionLintPromptTest
{
	/**
	 * Creates the test.
	 */
	public AssertionLintPromptTest()
	{
	}

	/**
	 * Verifies that the packaged lint instructions give the linter the evidence boundaries and each decision.
	 */
	@Test
	public void directsAllThreeDecisions()
	{
		// Requirement: R-L16
		// Requirement: R-L19
		// Requirement: R-L20
		String prompt = PromptTemplate.load("/optimizer/assertions/assertion-lint.md").fill(Map.of(
			"assertions", "[{\"id\":\"ask_first\"}]", "result_schema", "{}"));
		requireThat(prompt, "prompt").contains("\"id\":\"ask_first\"").
			contains("response_depends_on_actions").contains("actions_depends_only_on_replies").
			contains("action_decidable_by_tool").contains("assistant messages").contains("test case");
	}

	/**
	 * Checks that the lint instructions ask the linter to decompose an assertion and never use the word of the earlier
	 * name for that, and that every finding name that the instructions tell the linter to report is one that the
	 * result schema lists.
	 */
	@Test
	public void directsDecomposition()
	{
		JsonMapper json = JsonMapper.builder().build();
		String pattern = json.readTree(AssertionLint.resultSchema()).get("properties").get("reviews").get("items").
			get("properties").get("problem_type").get("pattern").asString();
		Set<String> listed = Set.of(pattern.substring(2, pattern.length() - 2).split("\\|"));
		String prompt = PromptTemplate.load("/optimizer/assertions/assertion-lint.md").fill(Map.of(
			"assertions", "[]", "result_schema", "{}")).replaceAll("\\s+", " ");
		requireThat(prompt, "prompt").contains("decompose");
		requireThat(Pattern.compile("(?i)\\bsplit").matcher(prompt).find(), "mentionsSplit").isFalse();
		Set<String> reported = new HashSet<>();
		Matcher matcher = Pattern.compile("report `([a-z_]+)`").matcher(prompt);
		while (matcher.find())
			reported.add(matcher.group(1));
		requireThat(reported, "reported").isNotEmpty();
		requireThat(listed.containsAll(reported), "reportedAreListed").withContext(reported, "reported").
			withContext(listed, "listed").isTrue();
	}

	/**
	 * Checks that the lint prompt tells the linter that every row carries every key that the result schema requires,
	 * the {@code tool} key included, and that a row whose decision no tool makes sets it to null, because a reply
	 * that omits the key is discarded as a whole.
	 */
	@Test
	public void requiresEveryRowKeyIncludingNullTool()
	{
		JsonMapper json = JsonMapper.builder().build();
		JsonNode rowSchema = json.readTree(AssertionLint.resultSchema()).get("properties").get("reviews").get("items");
		String prompt = PromptTemplate.load("/optimizer/assertions/assertion-lint.md").fill(Map.of(
			"assertions", "[]", "result_schema", "{}")).replaceAll("\\s+", " ");
		JsonNode required = rowSchema.get("required");
		requireThat(required.size(), "requiredKeys").isEqualTo(4);
		for (JsonNode key : required)
			requireThat(prompt, "prompt").contains("`" + key.asString() + "`");
		requireThat(prompt, "prompt").contains("Every row carries all four keys").
			contains("set `tool` to null").contains("`no_finding` rows included");
	}

	/**
	 * Checks that the lint instructions direct the linter to refuse a degree word that has no measurable condition
	 * and to accept one that the assertion's {@code evaluator_reason} explains, and to give one row for each finding.
	 */
	@Test
	public void directsDegreeWordFinding()
	{
		// Requirement: R-L24
		String prompt = PromptTemplate.load("/optimizer/assertions/assertion-lint.md").fill(Map.of(
			"assertions", "[]", "result_schema", "{}")).replaceAll("\\s+", " ");
		requireThat(prompt, "prompt").contains("`degree_word_without_measurable_condition`").
			contains("a measurable condition").contains("Name the word in `rationale`").
			contains("`evaluator_reason` explains why no measurable condition").
			contains("one row for each finding of each evaluated assertion").
			contains("one `no_finding` row for an evaluated assertion with none");
	}

	/**
	 * Checks that the lint instructions tell the linter to report an evaluated assertion that mixes a part that a
	 * built-in tool decides with a part that needs meaning as a finding of its own, different from the finding for an
	 * assertion that asks only whether something happened, and to name the part and the tool.
	 */
	@Test
	public void directsDecompositionFinding()
	{
		// Requirement: R-L36
		String prompt = PromptTemplate.load("/optimizer/assertions/assertion-lint.md").fill(Map.of(
			"assertions", "[]", "result_schema", "{}")).replaceAll("\\s+", " ");
		requireThat(prompt, "prompt").contains("report `assertion_needs_decomposition`").
			contains("Name the part that the tool can decide in `rationale`").
			contains("when the assertion asks only whether something happened (that is `action_decidable_by_tool`)").
			contains("when a separate assertion's built-in tool already checks the happening and this assertion " +
				"checks only meaning").
			contains("For `action_decidable_by_tool` and `assertion_needs_decomposition`, put the applicable " +
				"built-in tool with representative arguments in `tool`").
			doesNotContain("combines an observable happening");
	}

	/**
	 * Checks that the lint instructions and the tier mapping input that describes the same tools name every built-in
	 * tool that CAT knows, the {@code turn=<n>} argument that five of them take, the four commands that
	 * {@code exit-status} can select, and the arguments of the tools that count calls and decide a file's text.
	 */
	@Test
	public void namesEveryBuiltInTool()
	{
		// Requirement: R-C30
		// Requirement: R-C31
		// Requirement: R-C32
		String prompt = PromptTemplate.load("/optimizer/assertions/assertion-lint.md").fill(Map.of(
			"assertions", "[]", "result_schema", "{}")).replaceAll("\\s+", " ");
		String input = PromptTemplate.load("/optimizer/tier-mapping/inputs/assertion-linter.txt").text().
			replaceAll("\\s+", " ");
		String refusal = refusalOfUnknownTool();
		String marker = "the built-in tools are ";
		List<String> names = List.of(refusal.substring(refusal.indexOf(marker) + marker.length()).split(", "));
		requireThat(names, "names").size().isGreaterThanOrEqualTo(17);
		for (String name : names)
		{
			requireThat(prompt, "prompt").withContext(name, "tool").contains("`" + name);
			requireThat(input, "input").withContext(name, "tool").contains("`" + name);
		}
		for (String text : List.of("`tool-count [turn=<n>] <tool> <minimum> <maximum> [<input-regex>]`",
			"`file-pattern <path> <regex>`", "`file-forbidden-text <path> <text>`", "`turn=<n>`", "`first`",
			"`last`", "`any`", "`every`"))
		{
			requireThat(prompt, "prompt").withContext(text, "text").contains(text);
			requireThat(input, "input").withContext(text, "text").contains(text);
		}
	}

	/**
	 * Returns the refusal that CAT gives for a tool name that it does not know, which lists the built-in tools.
	 *
	 * @return the refusal
	 */
	private static String refusalOfUnknownTool()
	{
		try
		{
			BuiltInTool.parse("no-such-tool");
		}
		catch (IllegalArgumentException e)
		{
			return e.getMessage();
		}
		throw new AssertionError("An unknown tool was accepted");
	}

	/**
	 * Checks that the request holds each evaluated assertion's {@code evaluator_reason}, null for an evaluated assertion
	 * that has none, and none for a mechanical assertion.
	 */
	@Test
	public void rendersEachEvaluatorReason()
	{
		// Requirement: R-L24
		Requirement brevity = new Requirement("brevity", "Answer briefly.", "rules/answers.md", null,
			List.of("rambling"));
		MappedAssertion reasoned = new MappedAssertion(new Assertion("short_answer", AssertionKind.EFFECT, null,
			OnToolFailure.FAIL, "The reply is short.", "No tool can say what brevity means here.",
			EvidenceScope.RESPONSE), "brevity");
		MappedAssertion unreasoned = new MappedAssertion(new Assertion("tone", AssertionKind.EFFECT, null,
			"The reply is polite."), "brevity");
		MappedAssertion mechanical = new MappedAssertion(new Assertion("delegated", AssertionKind.EFFECT,
			"tool-used delegate", "The delegation happened."), "brevity");

		JsonMapper json = JsonMapper.builder().build();
		String prompt = new AssertionLintPrompt(json).render(List.of(reasoned, unreasoned, mechanical),
			Map.of("brevity", brevity));
		int start = prompt.indexOf("<assertions>") + "<assertions>".length();
		JsonNode assertions = json.readTree(prompt.substring(start, prompt.indexOf("</assertions>", start)));

		requireThat(assertions.get(0).get("evaluator_reason").asString(), "reasoned").
			isEqualTo("No tool can say what brevity means here.");
		requireThat(assertions.get(1).get("evaluator_reason").isNull(), "unreasoned").isTrue();
		requireThat(assertions.get(2).has("evaluator_reason"), "mechanical").isFalse();
	}

	/**
	 * Checks that rendering includes tools and scopes without expanding placeholders or including unrelated requirements.
	 */
	@Test
	public void rendersOnlyLintDeclarations()
	{
		// Requirement: R-L16
		// Requirement: R-L19
		// Requirement: R-L20
		Requirement explain = new Requirement("explain", "Explain why a backup is required.", "rules/backup.md",
			"The user requests a deletion.", List.of("unexplained"));
		Requirement unused = new Requirement("unrelated", "sentinel unrelated requirement", "rules/other.md",
			null, List.of("unrelated_failure"));
		MappedAssertion evaluated = new MappedAssertion(new Assertion("explain_backup", AssertionKind.EFFECT,
			"pattern {{target}}", OnToolFailure.EVALUATOR, "Explain {{target}} using {{expected_outcome}}.", null,
			EvidenceScope.RESPONSE), "explain");
		MappedAssertion legacy = new MappedAssertion(new Assertion("brief", AssertionKind.EFFECT, null,
			"The tool call's brief is sufficient."), "explain");
		MappedAssertion mechanical = new MappedAssertion(new Assertion("delegated", AssertionKind.EFFECT,
			"tool-used delegate", "The delegation happened."), "explain");

		JsonMapper json = JsonMapper.builder().build();
		String prompt = new AssertionLintPrompt(json).render(List.of(evaluated, legacy, mechanical),
			Map.of("explain", explain, "unrelated", unused));
		int start = prompt.indexOf("<assertions>") + "<assertions>".length();
		int end = prompt.indexOf("</assertions>", start);
		JsonNode assertions = json.readTree(prompt.substring(start, end));
		requireThat(assertions.size(), "assertionCount").isEqualTo(3);
		JsonNode response = assertions.get(0);
		requireThat(response.get("id").asString(), "responseId").isEqualTo("explain_backup");
		requireThat(response.get("statement").asString(), "statement").
			isEqualTo("Explain {{target}} using {{expected_outcome}}.");
		requireThat(response.get("tool").asString(), "fallbackTool").isEqualTo("pattern {{target}}");
		requireThat(response.get("on_tool_failure").asString(), "fallback").isEqualTo("evaluator");
		requireThat(response.get("evidence_scope").asString(), "responseScope").isEqualTo("response");
		requireThat(response.get("requirement").get("description").asString(), "description").
			isEqualTo(explain.description());
		requireThat(response.get("requirement").get("trigger").asString(), "trigger").isEqualTo(explain.trigger());
		requireThat(assertions.get(1).get("evidence_scope").asString(), "legacyScope").isEqualTo("actions");
		JsonNode tool = assertions.get(2);
		requireThat(tool.get("tool").asString(), "mechanicalTool").isEqualTo("tool-used delegate");
		requireThat(tool.has("evidence_scope"), "mechanicalScope").isFalse();
		requireThat(tool.has("requirement"), "mechanicalRequirementText").isFalse();
		requireThat(prompt.contains(unused.description()), "unrelatedRequirement").isFalse();
	}
}
