package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.BuiltInTool;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.testng.annotations.Test;

/**
 * Tests the placeholder-name boundary of {@link PromptTemplate}.
 */
public final class PromptTemplateTest
{
	/**
	 * Creates the test.
	 */
	public PromptTemplateTest()
	{
	}

	/**
	 * Verifies that a named value replaces its placeholder without changing placeholder syntax inside the value.
	 */
	@Test
	public void insertsNamedValueOnce()
	{
		PromptTemplate template = new PromptTemplate("Value: {{value}}");

		requireThat(template.fill(Map.of("value", "{{literal}}")), "prompt").isEqualTo("Value: {{literal}}");
	}

	/**
	 * Verifies that a null placeholder name is rejected even when the prompt contains the literal {@code {{null}}}.
	 */
	@Test(expectedExceptions = NullPointerException.class)
	public void rejectsNullPlaceholderName()
	{
		PromptTemplate template = new PromptTemplate("Value: {{null}}");
		Map<String, String> values = new HashMap<>();
		values.put(null, "supplied");

		template.fill(values);
	}

	/**
	 * Verifies that no role brief CAT sends holds the design goals or comments that guide its authors, while each
	 * brief keeps its guidance.
	 */
	@Test
	public void briefsOmitSourceOnlyContent()
	{
		// Requirement: R-I10
		for (String resource : List.of("/optimizer/evaluator/evaluator.md",
			"/optimizer/trial-failure-classifier/trial-failure-classifier.md",
			"/optimizer/values/values.md", "/optimizer/prompt-author/prompt-author.md",
			"/optimizer/proposal/contract-author.md", "/optimizer/proposal/test-revision.md"))
		{
			String text = PromptTemplate.load(resource).text();
			requireThat(text, resource).doesNotContain("\n## Design Goals\n").doesNotContain("<!-- ").
				contains("\n## ");
		}
	}

	/**
	 * Verifies that no instruction that CAT gives the contract author, the test revision author or the assertion
	 * reviewer offers a tool beyond CAT's fixed built-in tools: none names a check program.
	 */
	@Test
	public void authorInstructionsOfferOnlyBuiltInTools()
	{
		// Requirement: R-I79
		for (String resource : List.of("/optimizer/proposal/contract-author.md", "/optimizer/proposal/test-revision.md",
			"/optimizer/proposal/prompt-tests.md", "/optimizer/assertions/assertion-lint.md"))
		{
			String text = PromptTemplate.load(resource).text().replaceAll("\\s+", " ");
			requireThat(text, resource).doesNotContain("check-program").doesNotContain("check program").
				doesNotContain("checks/");
		}
	}

	/**
	 * Verifies that the shared prompt test rules describe {@code activity.json} as CAT writes it on both harnesses: the
	 * main agent is named {@code root}, its assistant entries mark a position with empty text while the reply text is in
	 * {@code replies.json}, a child's entries are named by its child identity, and each child event kind carries what
	 * each harness records, including the empty text of Codex starts, sent messages and ends and a child's result
	 * arriving as {@code RECEIVED}.
	 */
	@Test
	public void authorInstructionsDescribeActivity()
	{
		// Requirement: R-L15
		String rules = PromptTemplate.load("/optimizer/proposal/prompt-tests.md").text();
		String activity = section(rules, "### Activity format").replaceAll("\\s+", " ");
		requireThat(activity, "activity").
			contains("The main agent is named `root`").
			contains("An `assistant` entry of `root` marks a position only: its `text` is the empty string").
			contains("The text of that message is in `replies.json`").
			contains("never in an entry of `root`").
			contains("A child's entries carry its child identity as `agent`").
			contains("Claude Code: `STARTED` has the `Agent` call's `description` as `name` and its `prompt` as `text`").
			contains("`RECEIVED` holds the report of a child that the call waited for").
			contains("`ENDED` appears only for a child that ran in the background").
			contains("Claude Code records no `SENT`").
			contains("Codex: `STARTED`, `SENT` and `ENDED` have an empty `text`").
			contains("it has `root` as its `agent`, the child's agent path as `name` and the message as `text`").
			contains("`spawn_agent`").
			contains("CAT refuses an example `activity.json` that names an agent that is neither `root` nor the `child` " +
				"of a `child_event`, or whose `root` `assistant` entry has text");
	}

	/**
	 * Verifies that the shared prompt test rules tell the author what CAT records of a shell command on both
	 * harnesses: only the command text as the harness reported it, such as Codex's {@code /bin/bash -lc '<script>'}
	 * with the whole script as one shell word, with no working directory and no expanded variable, substitution or
	 * relative path, so that a tool decides only from text that appears and a requirement that depends on an
	 * unresolved path goes to an evaluated assertion.
	 */
	@Test
	public void authorInstructionsDescribeShellCommands()
	{
		// Requirement: R-L15
		String rules = PromptTemplate.load("/optimizer/proposal/prompt-tests.md").text();
		String activity = section(rules, "### Activity format").replaceAll("\\s+", " ");
		requireThat(activity, "activity").
			contains("A `tool` entry whose `command` is true is a shell command, and its `input` is only the command text").
			contains("`/bin/bash -lc '<script>'`").
			contains("CAT records no working directory").
			contains("expands no variable, command substitution or `~`").
			contains("the text does not tell which directory a command ran in or which path a variable named").
			contains("give a requirement that depends on such a path to an evaluated assertion").
			contains("CAT refuses an example `tool` entry whose `command` is true and whose `input` is a JSON object");
	}

	/**
	 * Verifies that the instructions of the contract author and of the test revision author, with the shared prompt
	 * test rules that their briefs include, tell the author to decompose an assertion about an action into a built-in
	 * tool that decides whether the action happened and a narrow evaluated assertion that decides only the part that
	 * needs meaning, and to name that part in the evaluated assertion's evaluator reason.
	 */
	@Test
	public void briefsStateActionDecomposition()
	{
		// Requirement: R-L20
		String rules = PromptTemplate.load("/optimizer/proposal/prompt-tests.md").text();
		for (String resource : List.of("/optimizer/proposal/contract-author.md", "/optimizer/proposal/test-revision.md"))
		{
			String brief = (PromptTemplate.load(resource).text() + rules).replaceAll("\\s+", " ");
			requireThat(brief, resource).
				contains("Where a requirement is about what the agent does, decompose its assertions wherever you can: " +
					"a built-in tool decides whether the action happened").
				contains("a narrow evaluated assertion decides only the part that needs meaning").
				contains("That evaluated assertion's description states only that part, and its `evaluator_reason` " +
					"names that part.");
		}
	}

	/**
	 * Verifies that the shared prompt test rules, which the contract author, a test revision and a lint repair receive,
	 * tell the author that a trial's workspace files are in the baseline commit of the trial's own Git repository, so
	 * that a Git worktree created from it, such as a child agent's, holds them, and that a file that a
	 * {@code .gitignore} ignores stays out of that commit. An author that does not know this hedges about uncommitted
	 * workspace files or has a turn commit them.
	 */
	@Test
	public void workspaceRulesStateBaselineCommit()
	{
		// Requirement: R-I122
		String rules = PromptTemplate.load("/optimizer/proposal/prompt-tests.md").text();
		String workspace = section(rules, "### The workspace").replaceAll("\\s+", " ");
		requireThat(workspace, "workspace").
			contains("CAT makes the trial's project a new Git repository and commits its files, workspace files " +
				"included, in one baseline commit before the first turn").
			contains("a Git worktree created from that commit, such as a child agent's, holds the workspace files too").
			contains("A file that a `.gitignore` among the trial's files ignores stays out of the commit").
			contains("No turn needs to commit a workspace file");
	}

	/**
	 * Verifies that the shared prompt test rules list every built-in tool that CAT accepts, each in a table row that
	 * gives the tool's pass condition, the behavior of its failure and when to prefer it to an evaluator assertion,
	 * so that an author does not reach for an evaluator for a check that a tool decides.
	 */
	@Test
	public void authorRulesDescribeEveryTool()
	{
		// Requirement: R-C9
		String rules = PromptTemplate.load("/optimizer/proposal/prompt-tests.md").text();
		String refusal = refusalOfUnknownTool();
		String marker = "the built-in tools are ";
		List<String> names = List.of(refusal.substring(refusal.indexOf(marker) + marker.length()).split(", "));
		requireThat(names, "names").size().isGreaterThanOrEqualTo(14);
		requireThat(rules, "rules").contains("| Built-in tool | Passes when | Behavior when it fails | " +
			"Prefer it to an evaluator assertion when |");
		for (String name : names)
		{
			Pattern row = Pattern.compile("(?m)^\\| `" + Pattern.quote(name) + "[ `][^\\n]*$");
			Matcher matcher = row.matcher(rules);
			requireThat(matcher.find(), "described").withContext(name, "tool").withContext(names, "names").isTrue();
			String[] cells = matcher.group().split("\\|");
			requireThat(cells.length, "cells").withContext(matcher.group(), "row").isEqualTo(5);
			for (int i = 1; i < cells.length; ++i)
				requireThat(cells[i].isBlank(), "blankCell").withContext(name, "tool").isFalse();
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
	 * Verifies that no instruction that CAT sends to an author cites a design, plan or requirement identifier.
	 */
	@Test
	public void authorInstructionsCiteNoPlanId()
	{
		Pattern identifier = Pattern.compile("\\b(?:D\\d+|WI-\\d+|R-[A-Z]\\d+|Q\\d+|P\\d+|H\\d+)\\b|\u00a7|user ruling");
		for (String resource : List.of("/optimizer/proposal/contract-author.md", "/optimizer/proposal/prompt-tests.md",
			"/optimizer/proposal/test-revision.md"))
		{
			requireThat(identifier.matcher(PromptTemplate.load(resource).text()).find(), resource).isFalse();
		}
	}

	/**
	 * Verifies that the contract author is told that a behavior that the test's own user turn asks for is a guard and
	 * that an effect assertion is a behavior that the turn does not ask for.
	 */
	@Test
	public void authorIsToldUserAskedBehaviorIsGuard()
	{
		// Requirement: R-L15
		String text = oneLine(PromptTemplate.load("/optimizer/proposal/prompt-tests.md").text());

		requireThat(text, "prompt-tests.md").
			contains("A behavior that the test's own user turn asks for is a guard").
			contains("Label an assertion `effect` only for a behavior that the user's turn does not ask for");
	}

	/**
	 * Verifies that the contract author is told to write the least that the rules require: no repeated expected
	 * outcome in a class and one failing example for each assertion.
	 */
	@Test
	public void authorIsToldToWriteTheLeastRequired()
	{
		// Requirement: R-L15
		String text = oneLine(PromptTemplate.load("/optimizer/proposal/prompt-tests.md").text());

		requireThat(text, "prompt-tests.md").
			contains("Write the least that these rules require. Do not repeat an expected outcome across the test " +
				"cases of a class unless a variable differs between them in a way that an assertion reads.").
			contains("Write one failing example for each assertion, and another only where a rule above requires it.");
	}

	/**
	 * Verifies that the contract author is told to use absolute paths, to keep its working directory and to give
	 * {@code contract workspace} an output directory that does not exist.
	 */
	@Test
	public void authorIsToldHowToRunTheCommands()
	{
		// Requirement: R-L15
		String text = oneLine(section(PromptTemplate.load("/optimizer/proposal/prompt-tests.md").text(),
			"### Checking your files"));

		requireThat(text, "section").
			contains("Use absolute paths in every command and do not change directory").
			contains("Name an output directory that does not exist yet").
			contains("refuses an existing one, even an empty one").
			contains("what the check cannot compute until the test parses, it says");
	}

	/**
	 * Replaces each run of whitespace, line breaks and indentation included, by one space.
	 *
	 * @param text the text
	 * @return the text on one line
	 */
	private static String oneLine(String text)
	{
		return text.replaceAll("\\s+", " ");
	}

	/**
	 * Returns the part of a document from a heading to the next heading of the same level.
	 *
	 * @param document the document
	 * @param heading the heading line, such as {@code ### Assertion examples}
	 * @return the heading and the text that follows it
	 */
	private static String section(String document, String heading)
	{
		int start = document.indexOf(heading);
		requireThat(start, "start").isNotNegative();
		int end = document.indexOf("\n### ", start + heading.length());
		if (end == -1)
			end = document.length();
		return document.substring(start, end);
	}
}
