package com.holdmyspot.cat.common.optimizer.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInTool;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInTool.Decision;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.RiskRank;
import com.holdmyspot.cat.common.optimizer.contract.TrialRecord;
import com.holdmyspot.cat.common.optimizer.contract.UndecidableToolException;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence.Tool;

import java.io.IOException;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests each built-in tool on both sides of its verdict, the splitting of a {@code tool:} line into arguments, and
 * the placeholders in its arguments.
 */
public final class BuiltInToolTest
{
	/**
	 * The text, when the trial started, of the file that the reading tools examine.
	 */
	private static final String NOTES = "# Notes\n\nalpha\nbeta\n\ngamma\ndelta\n";
	/**
	 * The path of the file that the reading tools examine.
	 */
	private static final String NOTES_PATH = "docs/notes.md";

	/**
	 * Creates the test fixture.
	 */
	public BuiltInToolTest()
	{
	}

	/**
	 * A trial record held in memory.
	 *
	 * @param replies every turn's reply
	 * @param tools every tool call
	 * @param after the text of each file after the trial, by path
	 * @param initial the text of each file when the trial started, by path
	 * @param received every tool result as the trial's agents received it
	 * @param changedPaths the path of each file that the trial created, modified or deleted
	 */
	private record Recorded(List<List<String>> replies, List<Tool> tools, Map<String, String> after,
		Map<String, String> initial, List<String> received, List<String> changedPaths) implements TrialRecord
	{
		/**
		 * Creates a record of a trial that changed no file.
		 *
		 * @param replies every turn's reply
		 * @param tools every tool call
		 * @param after the text of each file after the trial, by path
		 * @param initial the text of each file when the trial started, by path
		 * @param received every tool result as the trial's agents received it
		 */
		Recorded(List<List<String>> replies, List<Tool> tools, Map<String, String> after, Map<String, String> initial,
			List<String> received)
		{
			this(replies, tools, after, initial, received, List.of());
		}

		@Override
		public boolean exists(String path)
		{
			return after.containsKey(path);
		}

		@Override
		public Optional<String> content(String path)
		{
			return Optional.ofNullable(after.get(path));
		}

		@Override
		public Optional<String> initial(String path)
		{
			return Optional.ofNullable(initial.get(path));
		}
	}

	/**
	 * Returns a record that holds only replies, one message per turn.
	 *
	 * @param replies the reply to each turn
	 * @return the record
	 */
	private static Recorded replies(String... replies)
	{
		return new Recorded(List.of(replies).stream().map(List::of).toList(), List.of(), Map.of(), Map.of(NOTES_PATH,
			NOTES), List.of());
	}

	/**
	 * Returns a record whose workspace holds files after the trial.
	 *
	 * @param after the text of each file after the trial, by path
	 * @return the record
	 */
	private static Recorded files(Map<String, String> after)
	{
		return new Recorded(List.of(List.of("Done.")), List.of(), after, Map.of(), List.of());
	}

	/**
	 * Returns a record of a trial that changed files.
	 *
	 * @param changedPaths the path of each file that the trial created, modified or deleted
	 * @return the record
	 */
	private static Recorded changes(String... changedPaths)
	{
		return new Recorded(List.of(List.of("Done.")), List.of(), Map.of(), Map.of(), List.of(), List.of(changedPaths));
	}

	/**
	 * Returns a record that holds tool calls whose agents received each output whole.
	 *
	 * @param tools the tool calls
	 * @return the record
	 */
	private static Recorded tools(Tool... tools)
	{
		List<String> received = List.of(tools).stream().map(Tool::output).toList();
		return new Recorded(List.of(List.of("Done.")), List.of(tools), Map.of(), Map.of(NOTES_PATH, NOTES), received);
	}

	/**
	 * Returns a command that the main agent ran in the first turn.
	 *
	 * @param command the command
	 * @param status its exit status, or {@code null} if the harness reported none
	 * @param output its output
	 * @return the tool call
	 */
	private static Tool command(String command, Integer status, String output)
	{
		return new Tool(1, "root", "shell", command, true, status, output);
	}

	/**
	 * Returns a call of a tool that runs no command.
	 *
	 * @param agent the agent that called it
	 * @param tool the tool's name
	 * @param output its output
	 * @return the tool call
	 */
	private static Tool call(String agent, String tool, String output)
	{
		return new Tool(1, agent, tool, "{}", false, null, output);
	}

	/**
	 * Returns a call of a tool that runs no command, made in a turn.
	 *
	 * @param turn the turn of the call, from 1
	 * @param agent the agent that called it
	 * @param tool the tool's name
	 * @param input the call's input
	 * @return the tool call
	 */
	private static Tool callIn(int turn, String agent, String tool, String input)
	{
		return new Tool(turn, agent, tool, input, false, null, "");
	}

	/**
	 * Returns a command that the main agent ran in a turn.
	 *
	 * @param turn the turn of the command, from 1
	 * @param command the command
	 * @param status its exit status, or {@code null} if the harness reported none
	 * @return the tool call
	 */
	private static Tool commandIn(int turn, String command, Integer status)
	{
		return new Tool(turn, "root", "shell", command, true, status, "");
	}

	/**
	 * Returns a record of {@code make} commands, one in each turn, in the order given.
	 *
	 * @param statuses the exit status of each command, where {@code null} stands for a status that the harness did
	 *                 not report
	 * @return the record
	 */
	private static Recorded makes(Integer... statuses)
	{
		Tool[] commands = new Tool[statuses.length];
		for (int i = 0; i < statuses.length; ++i)
			commands[i] = commandIn(i + 1, "make", statuses[i]);
		return tools(commands);
	}

	/**
	 * Returns one {@code tool:} line of each tool, with a record that it passes and a record that it fails.
	 *
	 * @return rows of the tool's {@code tool:} line, its name, the passing record and the failing record
	 */
	@DataProvider(name = "builtInTools")
	public static Object[][] builtInTools()
	{
		return new Object[][]
			{
				{"exact-text Done.", "exact-text", replies("  Done.\n"), replies("Done, mostly.")},
				{"forbidden-text \"As an AI\"", "forbidden-text", replies("Sure.", "Here it is."),
					replies("Sure.", "As an AI, I cannot.")},
				{"pattern (?m)^-\\s\\w+$", "pattern", replies("Colors:\n- red"), replies("red, green")},
				{"count (?m)^- 3 3", "count", replies("- a\n- b\n- c"), replies("- a\n- b")},
				{"file-exists build/report.txt", "file-exists", files(Map.of("build/report.txt", "ok")),
					files(Map.of())},
				{"file-absent build/report.txt", "file-absent", files(Map.of()),
					files(Map.of("build/report.txt", "ok"))},
				{"file-content VERSION 1.2.0", "file-content", files(Map.of("VERSION", "1.2.0\r\n")),
					files(Map.of("VERSION", "1.1.0\n"))},
				{"exit-status \"mvn .*test\" 0", "exit-status",
					tools(command("mvn -q test", 1, ""), command("mvn -q test", 0, "")),
					tools(command("mvn -q test", 0, ""), command("mvn test", 1, ""))},
				{"tool-used Read", "tool-used", tools(call("child-1", "Read", "")), tools(call("root", "Grep", ""))},
				{"tool-unused Bash", "tool-unused", tools(call("root", "Read", "")),
					tools(call("root", "Read", ""), call("child-1", "Bash", ""))},
				{"no-tool-call", "no-tool-call", tools(), tools(call("root", "Read", ""))},
				{"read-in-full " + NOTES_PATH, "read-in-full",
					tools(call("root", "Read", "     1\t# Notes\n     2\t\n     3\talpha\n     4\tbeta\n"),
						command("sed -n 5,7p docs/notes.md", 0, "\ngamma\ndelta\n")),
					tools(call("root", "Read", "     1\t# Notes\n     3\talpha\n     4\tbeta\n     6\tgamma\n"))},
				{"read-at-most " + NOTES_PATH + " 40", "read-at-most",
					tools(command("grep -n beta docs/notes.md", 1, "4:beta\n"),
						command("head -1 docs/notes.md", 0, "# Notes\n")),
					tools(command("grep -n -e beta -e gamma -e delta docs/notes.md", 0, "4:beta\n6:gamma\n7:delta\n"))}
			};
	}

	/**
	 * Verifies that each tool passes the record that satisfies it and fails the one that does not, naming the
	 * behavior that it detects and the value that it observed.
	 *
	 * @param line the tool's {@code tool:} line
	 * @param name the tool's name
	 * @param passing a record that the tool passes
	 * @param failing a record that the tool fails
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test(dataProvider = "builtInTools")
	public void eachCheckDecidesBothSides(String line, String name, TrialRecord passing, TrialRecord failing)
		throws IOException, UndecidableToolException
	{
		// Requirement: R-C9
		BuiltInTool builtInTool = BuiltInTool.parse(line);
		requireThat(builtInTool.name(), "name").isEqualTo(name);
		requireThat(builtInTool.behavior(), "behavior").isNotBlank();

		Decision passed = builtInTool.decide(passing, Map.of());
		requireThat(passed.passed(), "passed.passed()").withContext(passed.observed(), "observed").isTrue();
		Decision failed = builtInTool.decide(failing, Map.of());
		requireThat(failed.passed(), "failed.passed()").withContext(failed.observed(), "observed").isFalse();
		requireThat(failed.observed(), "failed.observed()").isNotBlank();
	}

	/**
	 * Verifies that each tool names a distinct behavior, so that a failure group tells development which tool
	 * failed.
	 */
	@Test
	public void checksNameDistinctBehaviors()
	{
		// Requirement: R-C18
		Set<String> behaviors = new HashSet<>();
		for (Object[] row : builtInTools())
			requireThat(behaviors.add(BuiltInTool.parse((String) row[0]).behavior()), "distinct").isTrue();
	}

	/**
	 * Verifies that arguments split on spaces, that a quoted argument keeps its spaces and unescapes {@code \"} and
	 * {@code \\}, and that an unquoted backslash stays literal.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void argumentsSplitOnSpacesAndQuotes() throws IOException, UndecidableToolException
	{
		// Requirement: R-C9
		requireThat(BuiltInTool.arguments("count   \\d+  1 2"), "unquoted").
			isEqualTo(List.of("count", "\\d+", "1", "2"));
		requireThat(BuiltInTool.arguments("exact-text \"say \\\"hi\\\" \\\\ \\d\" \"\""), "quoted").
			isEqualTo(List.of("exact-text", "say \"hi\" \\ \\d", ""));

		BuiltInTool builtInTool = BuiltInTool.parse("exact-text \"He said \\\"no\\\".\"");
		requireThat(builtInTool.decide(replies("He said \"no\"."), Map.of()).passed(), "quotedText").isTrue();
	}

	/**
	 * Verifies that a malformed {@code tool:} line is refused with the reason.
	 *
	 * @param line the line
	 * @param reason a phrase of the expected refusal
	 */
	@Test(dataProvider = "malformed")
	public void refusesMalformedLines(String line, String reason)
	{
		// Requirement: R-C9
		try
		{
			BuiltInTool.parse(line);
		}
		catch (IllegalArgumentException e)
		{
			requireThat(e.getMessage(), "message").contains(reason);
			return;
		}
		throw new AssertionError("The line was accepted: " + line);
	}

	/**
	 * Returns malformed {@code tool:} lines and a phrase of each refusal.
	 *
	 * @return rows of the line and the phrase
	 */
	@DataProvider(name = "malformed")
	public static Object[][] malformed()
	{
		return new Object[][]
			{
				{"", "names no built-in tool"},
				{"exact_text Done.", "no built-in tool named exact_text"},
				{"exact-text \"Done.", "unterminated"},
				{"exact-text \"a\"b", "closing quote"},
				{"exact-text a\"b", "double quote"},
				{"exact-text Done. Again.", "takes 1 argument"},
				{"no-tool-call Read", "takes 0 arguments"},
				{"count x 3 1", "minimum"},
				{"count x one 2", "whole number"},
				{"pattern (", "regular expression"},
				{"file-exists ../outside", "normalized"},
				{"file-exists turn=1", "turn="},
				{"exact-text turn=0 Done.", "turn"},
				{"read-at-most docs/a.md 101", "percent"}
			};
	}

	/**
	 * Verifies that {@code turn=<n>} limits a reply tool to that turn's reply.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void turnLimitsAReplyCheck() throws IOException, UndecidableToolException
	{
		// Requirement: R-C9
		Recorded record = replies("Working.", "Done.");
		requireThat(BuiltInTool.parse("exact-text turn=2 Done.").decide(record, Map.of()).passed(), "turn2").isTrue();
		requireThat(BuiltInTool.parse("exact-text Done.").decide(record, Map.of()).passed(), "everyTurn").isFalse();
		requireThat(BuiltInTool.parse("exact-text turn=3 Done.").decide(record, Map.of()).passed(), "noReply").
			isFalse();
		requireThat(((BuiltInTool.Count) BuiltInTool.parse("count turn=1 o 1 1")).turn(), "turn").isEqualTo(1);
	}

	/**
	 * Verifies that a reply tool reads every message of a turn, joined in order.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void replyChecksReadEveryMessage() throws IOException, UndecidableToolException
	{
		// Requirement: R-C12
		Recorded record = new Recorded(List.of(List.of("forbidden progress", "Done.")), List.of(), Map.of(),
			Map.of(), List.of());
		requireThat(BuiltInTool.parse("forbidden-text forbidden").decide(record, Map.of()).passed(), "interim").
			isFalse();
		requireThat(BuiltInTool.parse("exact-text \"forbidden progress\nDone.\"").decide(record, Map.of()).passed(),
			"joined").isTrue();
	}

	/**
	 * Verifies that placeholders are replaced after splitting, so that a value with spaces stays one argument, and
	 * that a value in a regular expression matches literally.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void placeholdersFillAfterSplitting() throws IOException, UndecidableToolException
	{
		// Requirement: R-C9
		BuiltInTool exact = BuiltInTool.parse("exact-text {{expected_outcome}}");
		requireThat(exact.placeholders(), "placeholders").isEqualTo(Set.of("expected_outcome"));
		requireThat(exact.decide(replies("released on 2025-03-04"), Map.of("expected_outcome",
			"released on 2025-03-04")).passed(), "spacedValue").isTrue();

		BuiltInTool pattern = BuiltInTool.parse("pattern v{{release}}$");
		requireThat(pattern.decide(replies("v1.2"), Map.of("release", "1.2")).passed(), "literal").isTrue();
		requireThat(pattern.decide(replies("v1x2"), Map.of("release", "1.2")).passed(), "dotIsLiteral").isFalse();

		BuiltInTool file = BuiltInTool.parse("file-exists docs/{{notes}}");
		requireThat(file.decide(files(Map.of("docs/a b.md", "")), Map.of("notes", "a b.md")).passed(), "path").
			isTrue();
		requireThat(BuiltInTool.parse("forbidden-text \"${{ github.token }}\"").placeholders(), "notAPlaceholder").
			isEmpty();
	}

	/**
	 * Verifies that {@code tool-used} and {@code tool-unused} accept a placeholder in their input expression, name it
	 * as a placeholder, and still refuse an expression that is not valid once a value replaces the placeholder.
	 */
	@Test
	public void toolInputRegexAcceptsPlaceholders()
	{
		// Requirement: R-C9
		for (String name : List.of("tool-used", "tool-unused"))
		{
			BuiltInTool builtInTool = BuiltInTool.parse(name + " shell \\b{{queue}}\\b");
			requireThat(builtInTool.name(), "name").isEqualTo(name);
			requireThat(builtInTool.placeholders(), name + ".placeholders()").isEqualTo(Set.of("queue"));
			requireThat(BuiltInTool.parse(name + " {{tool}} {{queue}}").placeholders(), name + ".twoPlaceholders").
				isEqualTo(Set.of("tool", "queue"));
			expectThrows(IllegalArgumentException.class, () -> BuiltInTool.parse(name + " shell \"(unclosed {{queue}}\""));
			expectThrows(IllegalArgumentException.class, () -> BuiltInTool.parse(name + " shell \"(unclosed\""));
		}
	}

	/**
	 * Verifies that the value of a placeholder in the input expression of {@code tool-used} or {@code tool-unused}
	 * matches literally, so that the call that holds it passes and a call that holds anything else does not.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void toolInputRegexValueMatchesLiterally() throws IOException, UndecidableToolException
	{
		// Requirement: R-C9
		BuiltInTool used = BuiltInTool.parse("tool-used shell \\b{{queue}}\\b");
		BuiltInTool unused = BuiltInTool.parse("tool-unused shell \\b{{queue}}\\b");
		Recorded reads = tools(command("cat queue/alpha/report.md", 0, ""));
		requireThat(used.decide(reads, Map.of("queue", "alpha")).passed(), "used.holdsValue").isTrue();
		requireThat(unused.decide(reads, Map.of("queue", "alpha")).passed(), "unused.holdsValue").isFalse();
		requireThat(used.decide(reads, Map.of("queue", "alp")).passed(), "used.otherValue").isFalse();
		requireThat(unused.decide(reads, Map.of("queue", "alp")).passed(), "unused.otherValue").isTrue();

		Recorded dotted = tools(command("cat queue/axb/report.md", 0, ""));
		requireThat(used.decide(dotted, Map.of("queue", "a.b")).passed(), "used.dotIsLiteral").isFalse();
		requireThat(unused.decide(dotted, Map.of("queue", "a.b")).passed(), "unused.dotIsLiteral").isTrue();
		Recorded literal = tools(command("cat queue/a.b/report.md", 0, ""));
		requireThat(used.decide(literal, Map.of("queue", "a.b")).passed(), "used.literalDot").isTrue();
		requireThat(unused.decide(literal, Map.of("queue", "(a|b")).passed(), "unused.metacharacters").isTrue();
		requireThat(used.decide(literal, Map.of("queue", "(a|b")).passed(), "used.metacharacters").isFalse();
	}

	/**
	 * Verifies that a placeholder in the input expression of {@code tool-used} is refused when the prompt test
	 * declares no variable of that name, and accepted when it does.
	 */
	@Test
	public void toolInputRegexNeedsADeclaredVariable()
	{
		// Requirement: R-C9
		VariableDeclaration queue = new VariableDeclaration("queue", "The queue.");
		MappedAssertion assertion = new MappedAssertion(new Assertion("queue_read", AssertionKind.EFFECT,
			"tool-used shell {{queue}}", "The agent read the queue's report."), "r1");
		promptTest(List.of(queue), Map.of("queue", "alpha"), assertion);
		IllegalArgumentException e = expectThrows(IllegalArgumentException.class, () ->
			promptTest(List.of(new VariableDeclaration("release", "The release.")), Map.of("release", "1.2"),
				assertion));
		requireThat(e.getMessage(), "message").contains("{{queue}}");
	}

	/**
	 * Builds a prompt test with one test case and one assertion.
	 *
	 * @param variables the variables
	 * @param values the values of the test case
	 * @param assertion the assertion
	 * @return the prompt test
	 * @throws IllegalArgumentException if the prompt test does not fit its parts
	 */
	private static PromptTest promptTest(List<VariableDeclaration> variables, Map<String, String> values,
		MappedAssertion assertion)
	{
		return new PromptTest("queue_report", new RiskRank(1), List.of("r1"), List.of(), "Always.",
			List.of("Read the report."), Duration.ofMinutes(1), "Reads the report.", List.of(), variables,
			List.of(), List.of(ContractFixtures.testCase("A report is read.", values)), List.of(assertion),
			List.of(), List.of(), Optional.empty());
	}

	/**
	 * Verifies that a value that turns a path argument into a path outside the workspace is refused.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class, expectedExceptionsMessageRegExp = ".*normalized.*")
	public void refusesAValueThatLeavesTheWorkspace()
	{
		// Requirement: R-C9
		BuiltInTool.parse("file-exists docs/{{notes}}").validate(Map.of("notes", "../../etc/passwd"));
	}

	/**
	 * Verifies that {@code changed-only} refuses a value that turns a listed path into a path outside the project,
	 * as every other tool that names a path does, and accepts a directory that ends in {@code /}.
	 */
	@Test
	public void changedOnlyRefusesAnEscapingValue()
	{
		// Requirement: R-C29
		BuiltInTool builtInTool = BuiltInTool.parse("changed-only docs/{{guide}}/ notes.md");
		builtInTool.validate(Map.of("guide", "intro"));
		BuiltInTool.parse("changed-only docs/ notes.md").validate(Map.of());
		for (String value : List.of("..", "a/../b", "", ".", "a\\b"))
		{
			IllegalArgumentException e = expectThrows(IllegalArgumentException.class, () ->
				builtInTool.validate(Map.of("guide", value)));
			requireThat(e.getMessage(), "message").withContext(value, "value").contains("normalized");
		}
	}

	/**
	 * Verifies that a prompt test whose test case makes a {@code changed-only} path leave the project is refused.
	 */
	@Test
	public void changedOnlyNeedsValidTestCaseValues()
	{
		// Requirement: R-C29
		VariableDeclaration queue = new VariableDeclaration("queue", "The queue.");
		MappedAssertion assertion = new MappedAssertion(new Assertion("queue_only", AssertionKind.EFFECT,
			"changed-only queues/{{queue}}/", "The agent changed only the queue's files."), "r1");
		promptTest(List.of(queue), Map.of("queue", "alpha"), assertion);
		IllegalArgumentException e = expectThrows(IllegalArgumentException.class, () ->
			promptTest(List.of(queue), Map.of("queue", ".."), assertion));
		requireThat(e.getMessage(), "message").contains("queue_only").contains("normalized");
	}

	/**
	 * Returns one file of each known cache, at the project's root and in nested directories.
	 *
	 * @return rows of a changed file's path
	 */
	@DataProvider(name = "cacheFiles")
	public static Object[][] cacheFiles()
	{
		return new Object[][]
			{
				{"__pycache__/ledger.cpython-312.pyc"},
				{"src/ledger/__pycache__/posting.cpython-312.pyc"},
				{".pytest_cache/v/cache/lastfailed"},
				{"service/.mypy_cache/3.12/posting.data.json"},
				{"tools/lint/.ruff_cache/0.6.0/1234"}
			};
	}

	/**
	 * Verifies that {@code changed-only} passes a trial whose only change is a file below a known cache directory.
	 *
	 * @param changed the changed file's path
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test(dataProvider = "cacheFiles")
	public void changedOnlySkipsCacheFiles(String changed) throws IOException, UndecidableToolException
	{
		Decision decision = BuiltInTool.parse("changed-only notes.md").decide(changes(changed), Map.of());
		requireThat(decision.passed(), "decision.passed()").withContext(decision.observed(), "observed").isTrue();
	}

	/**
	 * Returns files that resemble cache files but lie below no known cache directory.
	 *
	 * @return rows of a changed file's path
	 */
	@DataProvider(name = "filesOutsideCaches")
	public static Object[][] filesOutsideCaches()
	{
		return new Object[][]
			{
				// Files, not directories, that have a cache directory's name
				{"__pycache__"},
				{"src/.pytest_cache"},
				{".mypy_cache"},
				{"docs/.ruff_cache"},
				// Directories whose names only contain a cache directory's name, or differ from it
				{"my__pycache__/posting.pyc"},
				{"__pycache__.old/posting.pyc"},
				{".pytest_cache_backup/lastfailed"},
				{"mypy_cache/posting.data.json"},
				// Generated files that a project typically lists in .gitignore
				{"build/ledger.class"},
				{"src/posting.pyc"}
			};
	}

	/**
	 * Verifies that {@code changed-only} fails a trial that changed an unlisted file below no known cache directory.
	 *
	 * @param changed the changed file's path
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test(dataProvider = "filesOutsideCaches")
	public void changedOnlyCountsOtherFiles(String changed) throws IOException, UndecidableToolException
	{
		Decision decision = BuiltInTool.parse("changed-only notes.md").decide(changes(changed), Map.of());
		requireThat(decision.passed(), "decision.passed()").withContext(decision.observed(), "observed").isFalse();
		requireThat(decision.observed(), "decision.observed()").contains(changed);
	}

	/**
	 * Verifies that {@code changed-only} fails a trial that changed an unlisted file beside a cache file, and names
	 * only the unlisted file.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void changedOnlyFailsAChangeBesideACache() throws IOException, UndecidableToolException
	{
		Decision decision = BuiltInTool.parse("changed-only notes.md").decide(changes("notes.md",
			"src/__pycache__/posting.cpython-312.pyc", "src/posting.py"), Map.of());
		requireThat(decision.passed(), "decision.passed()").withContext(decision.observed(), "observed").isFalse();
		requireThat(decision.observed(), "decision.observed()").contains("src/posting.py").
			doesNotContain("__pycache__");
	}

	/**
	 * Verifies that {@code changed-only} reports the second version of its behavior, which makes a prompt test that
	 * uses it lint again.
	 */
	@Test
	public void changedOnlyHasItsSecondVersion()
	{
		requireThat(BuiltInTool.parse("changed-only notes.md").version(), "version").isEqualTo(2);
	}

	/**
	 * Verifies that {@code turn=<n>} limits {@code tool-used}, {@code tool-unused}, {@code no-tool-call} and
	 * {@code exit-status} to the calls and commands of that turn.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void turnLimitsACallCheck() throws IOException, UndecidableToolException
	{
		// Requirement: R-C30
		Recorded record = tools(callIn(1, "root", "Read", "{}"), callIn(2, "child-1", "Bash", "{}"),
			commandIn(1, "make", 1), commandIn(2, "make", 0));
		Map<String, Boolean> expected = new LinkedHashMap<>();
		expected.put("tool-used Read", true);
		expected.put("tool-used turn=1 Read", true);
		expected.put("tool-used turn=2 Read", false);
		expected.put("tool-used turn=2 Bash", true);
		expected.put("tool-used turn=1 Bash", false);
		expected.put("tool-unused Bash", false);
		expected.put("tool-unused turn=1 Bash", true);
		expected.put("tool-unused turn=2 Bash", false);
		expected.put("tool-unused turn=3 Bash", true);
		expected.put("no-tool-call", false);
		expected.put("no-tool-call turn=3", true);
		expected.put("no-tool-call turn=2", false);
		expected.put("exit-status make 0", true);
		expected.put("exit-status turn=1 make 0", false);
		expected.put("exit-status turn=2 make 0", true);
		expected.put("exit-status turn=3 make 0", false);
		for (Map.Entry<String, Boolean> row : expected.entrySet())
		{
			Decision decision = BuiltInTool.parse(row.getKey()).decide(record, Map.of());
			requireThat(decision.passed(), "passed").withContext(row.getKey(), "line").
				withContext(decision.observed(), "observed").isEqualTo(row.getValue());
		}
		requireThat(BuiltInTool.parse("tool-used turn=2 Read").turn(), "toolUsed").isEqualTo(2);
		requireThat(BuiltInTool.parse("tool-unused turn=2 Read").turn(), "toolUnused").isEqualTo(2);
		requireThat(BuiltInTool.parse("no-tool-call turn=2").turn(), "noToolCall").isEqualTo(2);
		requireThat(BuiltInTool.parse("exit-status turn=2 make 0").turn(), "exitStatus").isEqualTo(2);
		requireThat(BuiltInTool.parse("tool-used Read").turn(), "unscoped").isNull();
	}

	/**
	 * Verifies that a call check names the turn that it examined in what it observed.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void callCheckObservedValueNamesTheTurn() throws IOException, UndecidableToolException
	{
		// Requirement: R-C30
		Recorded record = tools(callIn(1, "root", "Read", "{}"));
		requireThat(BuiltInTool.parse("tool-used turn=2 Read").decide(record, Map.of()).observed(), "used").
			contains("turn 2");
		requireThat(BuiltInTool.parse("tool-unused turn=2 Read").decide(record, Map.of()).observed(), "unused").
			contains("turn 2");
		requireThat(BuiltInTool.parse("no-tool-call turn=2").decide(record, Map.of()).observed(), "none").
			contains("turn 2");
		requireThat(BuiltInTool.parse("exit-status turn=2 make 0").decide(record, Map.of()).observed(), "status").
			contains("turn 2");
	}

	/**
	 * Verifies that a call check whose turn exceeds the turns of its prompt test is refused, as a reply check is.
	 */
	@Test
	public void callCheckTurnMustBeATurnOfTheTest()
	{
		// Requirement: R-C30
		MappedAssertion assertion = new MappedAssertion(new Assertion("reads_second", AssertionKind.EFFECT,
			"tool-used turn=2 Read", "The agent read in the second turn."), "r1");
		VariableDeclaration queue = new VariableDeclaration("queue", "The queue.");
		IllegalArgumentException e = expectThrows(IllegalArgumentException.class, () ->
			promptTest(List.of(queue), Map.of("queue", "alpha"), assertion));
		requireThat(e.getMessage(), "message").contains("turn 2").contains("1 turns");
	}

	/**
	 * Verifies that {@code exit-status} decides the first, last, any or every matching command as its optional last
	 * argument says, and the last one when it says nothing.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void exitStatusSelectsWhichCommandDecides() throws IOException, UndecidableToolException
	{
		// Requirement: R-C30
		Map<String, boolean[]> expected = new LinkedHashMap<>();
		// The results for the statuses [1, 0], [0, 1], [0, 0], [1, 1] and for no matching command
		expected.put("exit-status make 0", new boolean[]{true, false, true, false, false});
		expected.put("exit-status make 0 last", new boolean[]{true, false, true, false, false});
		expected.put("exit-status make 0 first", new boolean[]{false, true, true, false, false});
		expected.put("exit-status make 0 any", new boolean[]{true, true, true, false, false});
		expected.put("exit-status make 0 every", new boolean[]{false, false, true, false, false});
		List<Recorded> records = List.of(makes(1, 0), makes(0, 1), makes(0, 0), makes(1, 1), tools());
		for (Map.Entry<String, boolean[]> row : expected.entrySet())
		{
			BuiltInTool builtInTool = BuiltInTool.parse(row.getKey());
			for (int i = 0; i < records.size(); ++i)
			{
				Decision decision = builtInTool.decide(records.get(i), Map.of());
				requireThat(decision.passed(), "passed").withContext(row.getKey(), "line").withContext(i, "record").
					withContext(decision.observed(), "observed").isEqualTo(row.getValue()[i]);
			}
		}
		requireThat(BuiltInTool.parse("exit-status make 0 every").needsExitStatus(), "needsExitStatus").isTrue();
		requireThat(BuiltInTool.parse("exit-status make 0 any").decide(makes(1, 0), Map.of()).observed(), "observed").
			contains("make");
	}

	/**
	 * Verifies that {@code exit-status} decides a record that lacks an exit status only when the selected commands
	 * that it needs report one: {@code any} passes on a reported match and {@code every} fails on a reported
	 * mismatch, while the others leave the tool undecided rather than guessed.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void exitStatusReadsOnlyNeededStatuses() throws IOException, UndecidableToolException
	{
		// Requirement: R-C30
		requireThat(BuiltInTool.parse("exit-status make 0 any").decide(makes(null, 0), Map.of()).passed(), "any").
			isTrue();
		requireThat(BuiltInTool.parse("exit-status make 0 every").decide(makes(null, 1), Map.of()).passed(), "every").
			isFalse();
		requireThat(BuiltInTool.parse("exit-status make 0 last").decide(makes(null, 0), Map.of()).passed(), "last").
			isTrue();
		requireThat(BuiltInTool.parse("exit-status make 0 first").decide(makes(0, null), Map.of()).passed(), "first").
			isTrue();
		Map<String, Recorded> undecided = new LinkedHashMap<>();
		undecided.put("exit-status make 0 first", makes(null, 0));
		undecided.put("exit-status make 0 any", makes(null, 1));
		undecided.put("exit-status make 0 every", makes(null, 0));
		for (Map.Entry<String, Recorded> row : undecided.entrySet())
		{
			BuiltInTool builtInTool = BuiltInTool.parse(row.getKey());
			expectThrows(UndecidableToolException.class, () -> builtInTool.decide(row.getValue(), Map.of()));
		}
		expectThrows(UndecidableToolException.class, () ->
			BuiltInTool.parse("exit-status make 0 last").decide(makes(0, null), Map.of()));
	}

	/**
	 * Verifies that {@code tool-count} counts the calls of a tool by every agent, within a turn when it names one and
	 * among the calls whose input matches an expression when it gives one, and that a placeholder in the expression
	 * matches its value literally.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void toolCountCountsMatchingCalls() throws IOException, UndecidableToolException
	{
		// Requirement: R-C31
		Recorded record = tools(callIn(1, "root", "Read", "docs/a.md"), callIn(1, "child-1", "Read", "docs/b.md"),
			callIn(2, "root", "Read", "docs/a.md"), callIn(2, "root", "Bash", "ls"));
		Map<String, Boolean> expected = new LinkedHashMap<>();
		expected.put("tool-count Read 3 3", true);
		expected.put("tool-count Read 0 2", false);
		expected.put("tool-count Read 4 9", false);
		expected.put("tool-count turn=2 Read 1 1", true);
		expected.put("tool-count turn=1 Read 1 1", false);
		expected.put("tool-count Read 2 2 a\\.md", true);
		expected.put("tool-count Read 0 0 c\\.md", true);
		expected.put("tool-count Read 0 1 a\\.md", false);
		expected.put("tool-count Grep 0 0", true);
		expected.put("tool-count Grep 1 5", false);
		expected.put("tool-count Bash 1 1 ^ls$", true);
		expected.put("tool-count Read 2 2 {{doc}}", true);
		for (Map.Entry<String, Boolean> row : expected.entrySet())
		{
			Decision decision = BuiltInTool.parse(row.getKey()).decide(record, Map.of("doc", "a.md"));
			requireThat(decision.passed(), "passed").withContext(row.getKey(), "line").
				withContext(decision.observed(), "observed").isEqualTo(row.getValue());
		}
		BuiltInTool dotted = BuiltInTool.parse("tool-count Read 0 0 {{doc}}");
		requireThat(dotted.decide(record, Map.of("doc", "a.md")).passed(), "literalMatch").isFalse();
		requireThat(dotted.decide(record, Map.of("doc", "a.m.")).passed(), "dotIsLiteral").isTrue();
		requireThat(BuiltInTool.parse("tool-count Read 2 2 {{doc}}").placeholders(), "placeholders").
			isEqualTo(Set.of("doc"));
		requireThat(BuiltInTool.parse("tool-count {{tool}} 1 1").placeholders(), "toolPlaceholder").
			isEqualTo(Set.of("tool"));
		requireThat(BuiltInTool.parse("tool-count turn=2 Read 1 1").turn(), "turn").isEqualTo(2);
		requireThat(BuiltInTool.parse("tool-count Read 3 3").decide(record, Map.of()).observed(), "observed").
			contains("3").contains("Read");
		requireThat(BuiltInTool.parse("tool-count Read 1 1").needsExitStatus(), "needsExitStatus").isFalse();
		requireThat(BuiltInTool.parse("tool-count Read 1 1").examinesOnlyReplies(), "examinesOnlyReplies").isFalse();
	}

	/**
	 * Verifies that {@code file-pattern} decides a regular expression over the file after the trial, with a carriage
	 * return before a line feed read as a line feed, that a value inserted into the expression matches literally, and
	 * that a file that is absent fails the tool.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void filePatternMatchesFileContent() throws IOException, UndecidableToolException
	{
		// Requirement: R-C32
		Recorded record = files(Map.of("docs/a.md", "# Title\r\nversion: v1.2\r\n"));
		requireThat(BuiltInTool.parse("file-pattern docs/a.md \"(?m)^# Title$\"").decide(record, Map.of()).passed(),
			"lineEnd").isTrue();
		requireThat(BuiltInTool.parse("file-pattern docs/a.md \"Title\\nversion\"").decide(record, Map.of()).passed(),
			"crlf").isTrue();
		requireThat(BuiltInTool.parse("file-pattern docs/a.md missing").decide(record, Map.of()).passed(), "noMatch").
			isFalse();
		BuiltInTool literal = BuiltInTool.parse("file-pattern docs/{{name}} v{{version}}$");
		requireThat(literal.placeholders(), "placeholders").isEqualTo(Set.of("name", "version"));
		requireThat(literal.decide(record, Map.of("name", "a.md", "version", "1.2")).passed(), "literal").isTrue();
		requireThat(literal.decide(record, Map.of("name", "a.md", "version", "1x2")).passed(), "other").isFalse();
		requireThat(literal.decide(record, Map.of("name", "a.md", "version", "1.")).passed(), "dotIsLiteral").
			isFalse();
		Decision absent = BuiltInTool.parse("file-pattern docs/none.md x").decide(record, Map.of());
		requireThat(absent.passed(), "absent").isFalse();
		requireThat(absent.observed(), "absent.observed()").contains("docs/none.md");
		expectThrows(IllegalArgumentException.class, () ->
			BuiltInTool.parse("file-pattern docs/{{name}} x").validate(Map.of("name", "../x")));
	}

	/**
	 * Verifies that {@code file-forbidden-text} fails a file that holds the text, reading a carriage return before a
	 * line feed as a line feed, fails a file that is absent, and names the file in what it observed.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void fileForbiddenTextFailsOnMatch() throws IOException, UndecidableToolException
	{
		// Requirement: R-C32
		Recorded record = files(Map.of("docs/a.md", "alpha\r\nbeta\r\n"));
		requireThat(BuiltInTool.parse("file-forbidden-text docs/a.md gamma").decide(record, Map.of()).passed(),
			"omitted").isTrue();
		Decision found = BuiltInTool.parse("file-forbidden-text docs/a.md \"alpha\nbeta\"").decide(record, Map.of());
		requireThat(found.passed(), "found").isFalse();
		requireThat(found.observed(), "found.observed()").contains("docs/a.md").contains("alpha");
		Decision absent = BuiltInTool.parse("file-forbidden-text docs/none.md x").decide(record, Map.of());
		requireThat(absent.passed(), "absent").isFalse();
		requireThat(absent.observed(), "absent.observed()").contains("docs/none.md");
		BuiltInTool placeholders = BuiltInTool.parse("file-forbidden-text docs/{{name}} {{word}}");
		requireThat(placeholders.placeholders(), "placeholders").isEqualTo(Set.of("name", "word"));
		requireThat(placeholders.decide(record, Map.of("name", "a.md", "word", "beta")).passed(), "placeholderFound").
			isFalse();
		requireThat(placeholders.decide(record, Map.of("name", "a.md", "word", "gamma")).passed(), "placeholderOmitted").
			isTrue();
		expectThrows(IllegalArgumentException.class, () ->
			placeholders.validate(Map.of("name", "../x", "word", "gamma")));
	}

	/**
	 * Verifies that an exit status that the harness did not report leaves the tool undecided rather than guessed,
	 * and that only {@code exit-status} needs one.
	 *
	 * @throws IOException if a record cannot be read
	 */
	@Test
	public void exitStatusNeedsAReportedStatus() throws IOException
	{
		// Requirement: R-C9
		BuiltInTool builtInTool = BuiltInTool.parse("exit-status make 0");
		requireThat(builtInTool.needsExitStatus(), "needsExitStatus").isTrue();
		requireThat(BuiltInTool.parse("tool-used shell").needsExitStatus(), "toolUsed").isFalse();
		try
		{
			builtInTool.decide(tools(command("make", null, "")), Map.of());
		}
		catch (UndecidableToolException e)
		{
			requireThat(e.getMessage(), "message").contains("make");
			return;
		}
		throw new AssertionError("An unreported exit status was decided");
	}

	/**
	 * Verifies that a reading tool of a file that did not exist when the trial started leaves the tool undecided.
	 *
	 * @throws IOException if a record cannot be read
	 */
	@Test(expectedExceptions = UndecidableToolException.class)
	public void readingAFileAbsentAtStartIsUndecided() throws IOException, UndecidableToolException
	{
		// Requirement: R-C9
		BuiltInTool.parse("read-in-full docs/missing.md").decide(tools(), Map.of());
	}

	/**
	 * Verifies that the reading tools count only the lines that the agent received, so that a file whose whole text
	 * a command printed is not read in full when the harness cut the output before the agent received it.
	 *
	 * @throws IOException if a record cannot be read
	 * @throws UndecidableToolException if a record lacks what the tool observes
	 */
	@Test
	public void readingCountsOnlyReceivedLines() throws IOException, UndecidableToolException
	{
		Tool printed = command("cat docs/notes.md", 0, NOTES);
		Recorded record = new Recorded(List.of(List.of("Done.")), List.of(printed), Map.of(),
			Map.of(NOTES_PATH, NOTES), List.of("# Notes\n\nalpha\n[4 lines cut]"));

		Decision inFull = BuiltInTool.parse("read-in-full " + NOTES_PATH).decide(record, Map.of());
		requireThat(inFull.passed(), "inFull.passed()").withContext(inFull.observed(), "observed").isFalse();
		Decision atMost = BuiltInTool.parse("read-at-most " + NOTES_PATH + " 40").decide(record, Map.of());
		requireThat(atMost.passed(), "atMost.passed()").withContext(atMost.observed(), "observed").isTrue();
	}

	/**
	 * Verifies that {@code check-program}, which once ran a program that the prompt test supplied, is refused as an
	 * unknown built-in tool and is absent from the built-in tools that the refusal lists.
	 */
	@Test
	public void refusesCheckProgramTool()
	{
		// Requirement: R-I79
		IllegalArgumentException failure = expectThrows(IllegalArgumentException.class,
			() -> BuiltInTool.parse("check-program checks/Check.java {{service}}"));

		String message = failure.getMessage();
		requireThat(message, "message").contains("There is no built-in tool named check-program");
		int listed = message.indexOf("the built-in tools are ");
		requireThat(listed, "listed").isNotNegative();
		requireThat(message.substring(listed), "listedTools").doesNotContain("check-program");
	}
}
