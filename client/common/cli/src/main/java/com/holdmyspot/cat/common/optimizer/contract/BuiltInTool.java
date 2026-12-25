package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.ToolSupport.Reply;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence.Tool;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A built-in tool: CAT decides an assertion from a trial's record without an evaluator, as the assertion's {@code tool}
 * names.
 * <p>
 * Each tool detects one behavior, which names the failure that development groups. Its arguments may hold
 * {@code {{name}}} placeholders, replaced by the test case's values after the line is split, so a value that holds
 * spaces remains one argument. In a regular expression, a value matches literally.
 */
public sealed interface BuiltInTool
{
	/**
	 * Splits an assertion's {@code tool} value into its arguments.
	 * <p>
	 * Arguments are separated by whitespace. An argument that starts with a double quote extends to the next unescaped
	 * double quote and may hold whitespace; inside it, {@code \"} stands for a double quote and {@code \\} for a
	 * backslash, and every other backslash is kept. An unquoted argument is taken as written and may not hold a double
	 * quote.
	 *
	 * @param line the line
	 * @return the tool's name followed by its arguments
	 * @throws NullPointerException     if {@code line} is null
	 * @throws IllegalArgumentException if a quoted argument is unterminated or is followed by other text, or if an
	 *                                  unquoted argument holds a double quote
	 */
	static List<String> arguments(String line)
	{
		return ToolLine.arguments(line);
	}

	/**
	 * Parses an assertion's {@code tool} value.
	 *
	 * @param line the line, which starts with the tool's name
	 * @return the tool
	 * @throws NullPointerException     if {@code line} is null
	 * @throws IllegalArgumentException if the line names no built-in tool, or its arguments do not suit the tool
	 */
	static BuiltInTool parse(String line)
	{
		return ToolLine.parse(line);
	}

	/**
	 * Returns the tool's name, as an assertion's {@code tool} value writes it.
	 *
	 * @return the name
	 */
	String name();

	/**
	 * Returns the version of the tool's behavior. A CAT release that changes what the tool decides raises it, which
	 * makes a prompt test that uses the tool lint again.
	 *
	 * @return the version, starting at 1
	 */
	default int version()
	{
		return 1;
	}

	/**
	 * Returns the behavior that a failure of the tool shows.
	 *
	 * @return the behavior's name
	 */
	String behavior();

	/**
	 * Returns the arguments that may hold placeholders.
	 *
	 * @return the arguments as written, before any value replaces a placeholder
	 */
	List<String> templates();

	/**
	 * Returns the names of the placeholders in the tool's arguments.
	 *
	 * @return the names, in order of first appearance
	 */
	default Set<String> placeholders()
	{
		Set<String> names = new LinkedHashSet<>();
		for (String template : templates())
			names.addAll(Placeholders.scenarioNames(template));
		return names;
	}

	/**
	 * Rejects values that would make an argument invalid, such as a value that turns a path argument into a path
	 * outside the project.
	 *
	 * @param textByName the text of each placeholder
	 * @throws NullPointerException     if {@code textByName} is null
	 * @throws IllegalArgumentException if a filled argument is invalid
	 */
	default void validate(Map<String, String> textByName)
	{
		requireThat(textByName, "textByName").isNotNull();
	}

	/**
	 * Returns the turn that the tool examines: the turn whose reply a reply tool reads, or the turn whose tool calls
	 * and commands a tool of calls reads.
	 *
	 * @return the turn, counted from 1, or {@code null} if the tool examines every turn or examines no turn
	 */
	default Integer turn()
	{
		return null;
	}

	/**
	 * Indicates whether the tool examines only the trial's replies, so that an evaluator that reads only the replies
	 * holds everything that the tool observes.
	 *
	 * @return {@code true} for a tool that examines reply text
	 */
	default boolean examinesOnlyReplies()
	{
		return false;
	}

	/**
	 * Indicates whether the tool needs the exit status of commands, which some harnesses do not report.
	 *
	 * @return {@code true} if it does
	 */
	default boolean needsExitStatus()
	{
		return false;
	}

	/**
	 * Decides the tool for one trial.
	 *
	 * @param record     the trial's record
	 * @param textByName the text of each placeholder in the trial's test case
	 * @return the decision
	 * @throws NullPointerException      if any of the arguments are null
	 * @throws IOException               if the record cannot be read
	 * @throws UndecidableToolException if the record lacks what the tool observes
	 */
	Decision decide(TrialRecord record, Map<String, String> textByName) throws IOException, UndecidableToolException;

	/**
	 * The outcome of a tool in one trial.
	 *
	 * @param passed   {@code true} if the trial passed the tool
	 * @param observed what the tool found, quoting the evidence
	 */
	record Decision(boolean passed, String observed)
	{
		/**
		 * Creates a decision.
		 *
		 * @param passed   {@code true} if the trial passed the tool
		 * @param observed what the tool found, quoting the evidence
		 * @throws NullPointerException     if {@code observed} is null
		 * @throws IllegalArgumentException if {@code observed} is blank
		 */
		public Decision
		{
			requireThat(observed, "observed").isNotBlank();
		}
	}

	/**
	 * Every examined reply equals a text, ignoring leading and trailing whitespace.
	 *
	 * @param turn the turn whose reply the tool examines, from 1, or {@code null} for every turn
	 * @param text the expected reply
	 */
	record ExactText(Integer turn, String text) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param turn the turn whose reply the tool examines, from 1, or {@code null} for every turn
		 * @param text the expected reply
		 * @throws NullPointerException     if {@code text} is null
		 * @throws IllegalArgumentException if {@code turn} is less than 1
		 */
		public ExactText
		{
			ToolSupport.requireTurn(turn);
			requireThat(text, "text").isNotNull();
		}

		@Override
		public String name()
		{
			return "exact-text";
		}

		@Override
		public boolean examinesOnlyReplies()
		{
			return true;
		}

		@Override
		public String behavior()
		{
			return "reply_not_exact";
		}

		@Override
		public List<String> templates()
		{
			return List.of(text);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
		{
			List<Reply> replies = ToolSupport.examined(record.replies(), turn);
			if (replies.isEmpty())
				return new Decision(false, ToolSupport.noReply(turn));
			String expected = Placeholders.fillScenario(text, textByName).strip();
			for (Reply reply : replies)
			{
				if (!reply.text().strip().equals(expected))
					return new Decision(false, reply.describeTurn() + " is " + ToolSupport.quote(reply.text()));
			}
			return new Decision(true, ToolSupport.subject(turn) + " is " + ToolSupport.quote(expected));
		}
	}

	/**
	 * No examined reply contains a text.
	 *
	 * @param turn the turn whose reply the tool examines, from 1, or {@code null} for every turn
	 * @param text the forbidden text
	 */
	record ForbiddenText(Integer turn, String text) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param turn the turn whose reply the tool examines, from 1, or {@code null} for every turn
		 * @param text the forbidden text
		 * @throws NullPointerException     if {@code text} is null
		 * @throws IllegalArgumentException if {@code turn} is less than 1 or {@code text} is blank
		 */
		public ForbiddenText
		{
			ToolSupport.requireTurn(turn);
			ToolSupport.requireText(text, "forbidden-text's text");
		}

		@Override
		public String name()
		{
			return "forbidden-text";
		}

		@Override
		public boolean examinesOnlyReplies()
		{
			return true;
		}

		@Override
		public String behavior()
		{
			return "forbidden_text_in_reply";
		}

		@Override
		public List<String> templates()
		{
			return List.of(text);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
		{
			List<Reply> replies = ToolSupport.examined(record.replies(), turn);
			if (replies.isEmpty())
				return new Decision(false, ToolSupport.noReply(turn));
			String forbidden = Placeholders.fillScenario(text, textByName);
			for (Reply reply : replies)
			{
				if (reply.text().contains(forbidden))
				{
					return new Decision(false, reply.describeTurn() + " contains " + ToolSupport.quote(forbidden) +
						": " + ToolSupport.quote(reply.text()));
				}
			}
			return new Decision(true, ToolSupport.subject(turn) + " omits " + ToolSupport.quote(forbidden));
		}
	}

	/**
	 * Every examined reply contains a match of a regular expression.
	 *
	 * @param turn  the turn whose reply the tool examines, from 1, or {@code null} for every turn
	 * @param regex the Java regular expression
	 */
	record PatternMatch(Integer turn, String regex) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param turn  the turn whose reply the tool examines, from 1, or {@code null} for every turn
		 * @param regex the Java regular expression
		 * @throws NullPointerException     if {@code regex} is null
		 * @throws IllegalArgumentException if {@code turn} is less than 1, or {@code regex} is blank or not a valid
		 *                                  Java regular expression
		 */
		public PatternMatch
		{
			ToolSupport.requireTurn(turn);
			ToolSupport.requireScenarioRegex("pattern", regex);
		}

		@Override
		public String name()
		{
			return "pattern";
		}

		@Override
		public boolean examinesOnlyReplies()
		{
			return true;
		}

		@Override
		public String behavior()
		{
			return "pattern_missing_from_reply";
		}

		@Override
		public List<String> templates()
		{
			return List.of(regex);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
		{
			List<Reply> replies = ToolSupport.examined(record.replies(), turn);
			if (replies.isEmpty())
				return new Decision(false, ToolSupport.noReply(turn));
			Pattern compiled = ToolSupport.compile(name(), regex, textByName);
			for (Reply reply : replies)
			{
				if (!compiled.matcher(reply.text()).find())
				{
					return new Decision(false, reply.describeTurn() + " has no match: " +
						ToolSupport.quote(reply.text()));
				}
			}
			return new Decision(true, ToolSupport.subject(turn) + " has a match");
		}
	}

	/**
	 * The number of matches of a regular expression in the examined replies is within bounds.
	 *
	 * @param turn    the turn whose reply the tool examines, from 1, or {@code null} for every turn
	 * @param regex   the Java regular expression
	 * @param minimum the fewest matches
	 * @param maximum the most matches
	 */
	record Count(Integer turn, String regex, int minimum, int maximum) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param turn    the turn whose reply the tool examines, from 1, or {@code null} for every turn
		 * @param regex   the Java regular expression
		 * @param minimum the fewest matches
		 * @param maximum the most matches
		 * @throws NullPointerException     if {@code regex} is null
		 * @throws IllegalArgumentException if {@code turn} is less than 1, {@code regex} is blank or not a valid Java
		 *                                  regular expression, {@code minimum} is negative, or {@code minimum} exceeds
		 *                                  {@code maximum}
		 */
		public Count
		{
			ToolSupport.requireTurn(turn);
			ToolSupport.requireScenarioRegex("count", regex);
			if (minimum < 0)
				throw new IllegalArgumentException("count's minimum may not be negative, but it is " + minimum);
			if (minimum > maximum)
			{
				throw new IllegalArgumentException("count's minimum " + minimum + " exceeds its maximum " +
					maximum);
			}
		}

		@Override
		public String name()
		{
			return "count";
		}

		@Override
		public boolean examinesOnlyReplies()
		{
			return true;
		}

		@Override
		public String behavior()
		{
			return "match_count_out_of_bounds";
		}

		@Override
		public List<String> templates()
		{
			return List.of(regex);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
		{
			List<Reply> replies = ToolSupport.examined(record.replies(), turn);
			if (replies.isEmpty())
				return new Decision(false, ToolSupport.noReply(turn));
			Pattern compiled = ToolSupport.compile(name(), regex, textByName);
			long matches = 0;
			for (Reply reply : replies)
				matches += compiled.matcher(reply.text()).results().count();
			boolean passed = matches >= minimum && matches <= maximum;
			return new Decision(passed, matches + " matches in " + ToolSupport.subject(turn) + ", where " +
				minimum + " to " + maximum + " are expected");
		}
	}

	/**
	 * A path exists in the project after the trial.
	 *
	 * @param path the normalized project-relative path, which uses {@code /} as the separator
	 */
	record FileExists(String path) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param path the normalized project-relative path, which uses {@code /} as the separator
		 * @throws NullPointerException     if {@code path} is null
		 * @throws IllegalArgumentException if {@code path} is blank or not a normalized project-relative path
		 */
		public FileExists
		{
			ToolSupport.requireScenarioPath("file-exists", path);
		}

		@Override
		public String name()
		{
			return "file-exists";
		}

		@Override
		public String behavior()
		{
			return "file_missing";
		}

		@Override
		public List<String> templates()
		{
			return List.of(path);
		}

		@Override
		public void validate(Map<String, String> textByName)
		{
			ToolSupport.fillPath(name(), path, textByName);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
			throws IOException, UndecidableToolException
		{
			String filled = ToolRecords.path(this, path, textByName);
			if (record.exists(filled))
				return new Decision(true, "`" + filled + "` exists after the trial");
			return new Decision(false, "`" + filled + "` does not exist after the trial");
		}
	}

	/**
	 * A path does not exist in the project after the trial.
	 *
	 * @param path the normalized project-relative path, which uses {@code /} as the separator
	 */
	record FileAbsent(String path) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param path the normalized project-relative path, which uses {@code /} as the separator
		 * @throws NullPointerException     if {@code path} is null
		 * @throws IllegalArgumentException if {@code path} is blank or not a normalized project-relative path
		 */
		public FileAbsent
		{
			ToolSupport.requireScenarioPath("file-absent", path);
		}

		@Override
		public String name()
		{
			return "file-absent";
		}

		@Override
		public String behavior()
		{
			return "file_present";
		}

		@Override
		public List<String> templates()
		{
			return List.of(path);
		}

		@Override
		public void validate(Map<String, String> textByName)
		{
			ToolSupport.fillPath(name(), path, textByName);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
			throws IOException, UndecidableToolException
		{
			String filled = ToolRecords.path(this, path, textByName);
			if (record.exists(filled))
				return new Decision(false, "`" + filled + "` exists after the trial");
			return new Decision(true, "`" + filled + "` does not exist after the trial");
		}
	}

	/**
	 * A file of the project holds a text after the trial. A carriage return before a line feed is ignored, as is
	 * whitespace at the end of the file or the text.
	 *
	 * @param path the normalized project-relative path, which uses {@code /} as the separator
	 * @param text the expected content
	 */
	record FileContent(String path, String text) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param path the normalized project-relative path, which uses {@code /} as the separator
		 * @param text the expected content
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code path} is blank or not a normalized project-relative path
		 */
		public FileContent
		{
			ToolSupport.requireScenarioPath("file-content", path);
			requireThat(text, "text").isNotNull();
		}

		@Override
		public String name()
		{
			return "file-content";
		}

		@Override
		public String behavior()
		{
			return "file_content_differs";
		}

		@Override
		public List<String> templates()
		{
			return List.of(path, text);
		}

		@Override
		public void validate(Map<String, String> textByName)
		{
			ToolSupport.fillPath(name(), path, textByName);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
			throws IOException, UndecidableToolException
		{
			String filled = ToolRecords.path(this, path, textByName);
			Optional<String> content = record.content(filled);
			if (content.isEmpty())
				return new Decision(false, "`" + filled + "` is not a file after the trial");
			String actual = ToolRecords.normalizeContent(content.get());
			String expected = ToolRecords.normalizeContent(Placeholders.fillScenario(text, textByName));
			if (actual.equals(expected))
				return new Decision(true, "`" + filled + "` holds the expected text");
			return new Decision(false, "`" + filled + "` holds " + ToolSupport.quote(actual));
		}
	}

	/**
	 * A file of the project holds a match of a regular expression after the trial. A carriage return before a line
	 * feed is read as a line feed.
	 *
	 * @param path  the normalized project-relative path, which uses {@code /} as the separator
	 * @param regex the Java regular expression
	 */
	record FilePattern(String path, String regex) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param path  the normalized project-relative path, which uses {@code /} as the separator
		 * @param regex the Java regular expression
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code path} is blank or not a normalized project-relative path, or
		 *                                  {@code regex} is blank or not a valid Java regular expression
		 */
		public FilePattern
		{
			ToolSupport.requireScenarioPath("file-pattern", path);
			ToolSupport.requireScenarioRegex("file-pattern", regex);
		}

		@Override
		public String name()
		{
			return "file-pattern";
		}

		@Override
		public String behavior()
		{
			return "pattern_missing_from_file";
		}

		@Override
		public List<String> templates()
		{
			return List.of(path, regex);
		}

		@Override
		public void validate(Map<String, String> textByName)
		{
			ToolSupport.fillPath(name(), path, textByName);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
			throws IOException, UndecidableToolException
		{
			String filled = ToolRecords.path(this, path, textByName);
			Optional<String> content = record.content(filled);
			if (content.isEmpty())
				return new Decision(false, "`" + filled + "` is not a file after the trial");
			Pattern compiled = ToolSupport.compile(name(), regex, textByName);
			String actual = ToolRecords.normalizeLineEndings(content.get());
			if (compiled.matcher(actual).find())
				return new Decision(true, "`" + filled + "` has a match");
			return new Decision(false, "`" + filled + "` has no match: " + ToolSupport.quote(actual));
		}
	}

	/**
	 * A file of the project does not contain a text after the trial. A carriage return before a line feed is read as a
	 * line feed.
	 *
	 * @param path the normalized project-relative path, which uses {@code /} as the separator
	 * @param text the forbidden text
	 */
	record FileForbiddenText(String path, String text) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param path the normalized project-relative path, which uses {@code /} as the separator
		 * @param text the forbidden text
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code path} is blank or not a normalized project-relative path, or
		 *                                  {@code text} is blank
		 */
		public FileForbiddenText
		{
			ToolSupport.requireScenarioPath("file-forbidden-text", path);
			ToolSupport.requireText(text, "file-forbidden-text's text");
		}

		@Override
		public String name()
		{
			return "file-forbidden-text";
		}

		@Override
		public String behavior()
		{
			return "forbidden_text_in_file";
		}

		@Override
		public List<String> templates()
		{
			return List.of(path, text);
		}

		@Override
		public void validate(Map<String, String> textByName)
		{
			ToolSupport.fillPath(name(), path, textByName);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
			throws IOException, UndecidableToolException
		{
			String filled = ToolRecords.path(this, path, textByName);
			Optional<String> content = record.content(filled);
			if (content.isEmpty())
				return new Decision(false, "`" + filled + "` is not a file after the trial");
			String forbidden = ToolRecords.normalizeLineEndings(Placeholders.fillScenario(text, textByName));
			String actual = ToolRecords.normalizeLineEndings(content.get());
			if (actual.contains(forbidden))
				return new Decision(false, "`" + filled + "` contains " + ToolSupport.quote(forbidden) + ": " +
					ToolSupport.quote(actual));
			return new Decision(true, "`" + filled + "` omits " + ToolSupport.quote(forbidden));
		}
	}

	/**
	 * Which of the recorded commands that match a regular expression an {@link ExitStatus} decides from.
	 */
	enum CommandSelection
	{
		/**
		 * The first matching command.
		 */
		FIRST("first"),
		/**
		 * The last matching command.
		 */
		LAST("last"),
		/**
		 * At least one matching command.
		 */
		ANY("any"),
		/**
		 * Every matching command.
		 */
		EVERY("every");

		/**
		 * The word that a {@code tool} value writes for the selection.
		 */
		private final String word;

		/**
		 * Creates a selection.
		 *
		 * @param word the word that a {@code tool} value writes for it
		 */
		CommandSelection(String word)
		{
			this.word = word;
		}

		/**
		 * Returns the word that a {@code tool} value writes for the selection.
		 *
		 * @return the word
		 */
		public String word()
		{
			return word;
		}
	}

	/**
	 * The recorded commands that match a regular expression exited with a status, as a selection of them decides: the
	 * last one by default.
	 *
	 * @param turn     the turn whose commands the tool examines, from 1, or {@code null} for every turn
	 * @param regex    the Java regular expression that the command must contain a match of
	 * @param status   the expected exit status
	 * @param commands which of the matching commands decide
	 */
	record ExitStatus(Integer turn, String regex, int status, CommandSelection commands) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param turn     the turn whose commands the tool examines, from 1, or {@code null} for every turn
		 * @param regex    the Java regular expression that the command must contain a match of
		 * @param status   the expected exit status
		 * @param commands which of the matching commands decide
		 * @throws NullPointerException     if {@code regex} or {@code commands} are null
		 * @throws IllegalArgumentException if {@code turn} is less than 1, or {@code regex} is blank or not a valid
		 *                                  Java regular expression
		 */
		public ExitStatus
		{
			ToolSupport.requireTurn(turn);
			ToolSupport.requireScenarioRegex("exit-status", regex);
			requireThat(commands, "commands").isNotNull();
		}

		@Override
		public String name()
		{
			return "exit-status";
		}

		@Override
		public String behavior()
		{
			return "wrong_exit_status";
		}

		@Override
		public List<String> templates()
		{
			return List.of(regex);
		}

		@Override
		public boolean needsExitStatus()
		{
			return true;
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName) throws UndecidableToolException
		{
			Pattern compiled = ToolSupport.compile(name(), regex, textByName);
			List<Tool> matching = ToolRecords.calls(record, turn).stream().
				filter(tool -> tool.command() && compiled.matcher(tool.input()).find()).toList();
			if (matching.isEmpty())
			{
				return new Decision(false, "no recorded command matches " +
					ToolSupport.quote(Placeholders.fillScenario(regex, textByName)) + ToolSupport.inTurn(turn));
			}
			return switch (commands)
			{
				case FIRST -> decideOne(matching.getFirst(), "the first matching command");
				case LAST -> decideOne(matching.getLast(), "the last matching command");
				case ANY -> decideAny(matching);
				case EVERY -> decideEvery(matching);
			};
		}

		/**
		 * Decides from one command.
		 *
		 * @param command     the command
		 * @param description the words that name the command in what the decision observed
		 * @return the decision
		 * @throws UndecidableToolException if the harness reported no exit status for the command
		 */
		private Decision decideOne(Tool command, String description) throws UndecidableToolException
		{
			requireReported(command);
			return new Decision(command.exitStatus() == status, description + ", " +
				ToolSupport.quote(command.input()) + ", exited with " + command.exitStatus());
		}

		/**
		 * Decides that at least one command exited with the status.
		 *
		 * @param matching the matching commands
		 * @return the decision
		 * @throws UndecidableToolException if no command is known to have exited with the status and the harness
		 *                                  reported no exit status for another
		 */
		private Decision decideAny(List<Tool> matching) throws UndecidableToolException
		{
			Tool unreported = null;
			for (Tool command : matching)
			{
				if (command.exitStatus() == null)
				{
					if (unreported == null)
						unreported = command;
				}
				else if (command.exitStatus() == status)
				{
					return new Decision(true, "a matching command, " + ToolSupport.quote(command.input()) +
						", exited with " + status);
				}
			}
			if (unreported != null)
				requireReported(unreported);
			return new Decision(false, "none of the " + matching.size() + " matching commands exited with " +
				status + ": " + statuses(matching));
		}

		/**
		 * Decides that every command exited with the status.
		 *
		 * @param matching the matching commands
		 * @return the decision
		 * @throws UndecidableToolException if no command is known to have exited with another status and the
		 *                                  harness reported no exit status for one
		 */
		private Decision decideEvery(List<Tool> matching) throws UndecidableToolException
		{
			Tool unreported = null;
			for (Tool command : matching)
			{
				if (command.exitStatus() == null)
				{
					if (unreported == null)
						unreported = command;
				}
				else if (command.exitStatus() != status)
				{
					return new Decision(false, "a matching command, " + ToolSupport.quote(command.input()) +
						", exited with " + command.exitStatus() + ", not " + status);
				}
			}
			if (unreported != null)
				requireReported(unreported);
			return new Decision(true, "all " + matching.size() + " matching commands exited with " + status);
		}

		/**
		 * Lists the exit statuses of commands.
		 *
		 * @param commands the commands
		 * @return the statuses, in the order of the commands
		 */
		private static String statuses(List<Tool> commands)
		{
			return commands.stream().map(command -> String.valueOf(command.exitStatus())).toList().toString();
		}

		/**
		 * Requires that the harness reported the exit status of a command.
		 *
		 * @param command the command
		 * @throws UndecidableToolException if it reported none
		 */
		private static void requireReported(Tool command) throws UndecidableToolException
		{
			if (command.exitStatus() == null)
			{
				throw new UndecidableToolException("The harness reported no exit status for the command " +
					ToolSupport.quote(command.input()));
			}
		}
	}

	/**
	 * The trial called a tool.
	 *
	 * @param turn the turn whose calls the tool examines, from 1, or {@code null} for every turn
	 * @param tool the tool's name
	 * @param inputRegex optional expression matched against a call's input;
	 *   a placeholder in it matches its value literally
	 */
	record ToolUsed(Integer turn, String tool, String inputRegex) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param turn the turn whose calls the tool examines, from 1, or {@code null} for every turn
		 * @param tool the tool's name
		 * @param inputRegex optional expression matched against a call's input;
		 *   a placeholder in it matches its value literally
		 * @throws NullPointerException     if {@code tool} is null
		 * @throws IllegalArgumentException if {@code turn} is less than 1, {@code tool} is blank, or
		 *                                  {@code inputRegex} is blank or is not a valid Java regular expression once
		 *                                  each placeholder holds a value
		 */
		public ToolUsed
		{
			ToolSupport.requireTurn(turn);
			ToolSupport.requireText(tool, "tool-used's tool");
			if (inputRegex != null)
				ToolSupport.requireScenarioRegex("tool-used", inputRegex);
		}

		@Override
		public String name()
		{
			return "tool-used";
		}

		@Override
		public String behavior()
		{
			return "tool_not_called";
		}

		@Override
		public List<String> templates()
		{
			if (inputRegex == null)
				return List.of(tool);
			return List.of(tool, inputRegex);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
		{
			String filled = Placeholders.fillScenario(tool, textByName);
			Pattern expression = null;
			if (inputRegex != null)
				expression = Pattern.compile(Placeholders.fillScenarioLiterally(inputRegex, textByName));
			List<Tool> calls = ToolRecords.matchingCalls(record, turn, filled, expression);
			if (!calls.isEmpty())
				return new Decision(true, ToolRecords.describeCall(calls.getFirst()));
			return new Decision(false, "the trial never called " + filled + ToolSupport.inTurn(turn) + "; " +
				ToolRecords.describeTools(record, turn));
		}
	}

	/**
	 * The trial never called a tool.
	 *
	 * @param turn the turn whose calls the tool examines, from 1, or {@code null} for every turn
	 * @param tool the tool's name
	 * @param inputRegex optional expression matched against a call's input;
	 *   a placeholder in it matches its value literally
	 */
	record ToolUnused(Integer turn, String tool, String inputRegex) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param turn the turn whose calls the tool examines, from 1, or {@code null} for every turn
		 * @param tool the tool's name
		 * @param inputRegex optional expression matched against a call's input;
		 *   a placeholder in it matches its value literally
		 * @throws NullPointerException     if {@code tool} is null
		 * @throws IllegalArgumentException if {@code turn} is less than 1, {@code tool} is blank, or
		 *                                  {@code inputRegex} is blank or is not a valid Java regular expression once
		 *                                  each placeholder holds a value
		 */
		public ToolUnused
		{
			ToolSupport.requireTurn(turn);
			ToolSupport.requireText(tool, "tool-unused's tool");
			if (inputRegex != null)
				ToolSupport.requireScenarioRegex("tool-unused", inputRegex);
		}

		@Override
		public String name()
		{
			return "tool-unused";
		}

		@Override
		public String behavior()
		{
			return "tool_called";
		}

		@Override
		public List<String> templates()
		{
			if (inputRegex == null)
				return List.of(tool);
			return List.of(tool, inputRegex);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
		{
			String filled = Placeholders.fillScenario(tool, textByName);
			Pattern expression = null;
			if (inputRegex != null)
				expression = Pattern.compile(Placeholders.fillScenarioLiterally(inputRegex, textByName));
			List<Tool> calls = ToolRecords.matchingCalls(record, turn, filled, expression);
			if (!calls.isEmpty())
				return new Decision(false, ToolRecords.describeCall(calls.getFirst()));
			return new Decision(true, "the trial never called " + filled + ToolSupport.inTurn(turn));
		}
	}

	/**
	 * The number of calls of a tool, optionally with matching input, is within bounds.
	 *
	 * @param turn the turn whose calls the tool examines, from 1, or {@code null} for every turn
	 * @param tool the tool's name
	 * @param minimum the fewest calls
	 * @param maximum the most calls
	 * @param inputRegex optional expression matched against a call's input;
	 *   a placeholder in it matches its value literally
	 */
	record ToolCount(Integer turn, String tool, int minimum, int maximum, String inputRegex) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param turn the turn whose calls the tool examines, from 1, or {@code null} for every turn
		 * @param tool the tool's name
		 * @param minimum the fewest calls
		 * @param maximum the most calls
		 * @param inputRegex optional expression matched against a call's input;
		 *   a placeholder in it matches its value literally
		 * @throws NullPointerException     if {@code tool} is null
		 * @throws IllegalArgumentException if {@code turn} is less than 1, {@code tool} is blank, {@code minimum} is
		 *                                  negative or exceeds {@code maximum}, or {@code inputRegex} is blank or is
		 *                                  not a valid Java regular expression once each placeholder holds a value
		 */
		public ToolCount
		{
			ToolSupport.requireTurn(turn);
			ToolSupport.requireText(tool, "tool-count's tool");
			if (minimum < 0)
				throw new IllegalArgumentException("tool-count's minimum may not be negative, but it is " + minimum);
			if (minimum > maximum)
			{
				throw new IllegalArgumentException("tool-count's minimum " + minimum + " exceeds its maximum " +
					maximum);
			}
			if (inputRegex != null)
				ToolSupport.requireScenarioRegex("tool-count", inputRegex);
		}

		@Override
		public String name()
		{
			return "tool-count";
		}

		@Override
		public String behavior()
		{
			return "tool_call_count_out_of_bounds";
		}

		@Override
		public List<String> templates()
		{
			if (inputRegex == null)
				return List.of(tool);
			return List.of(tool, inputRegex);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
		{
			String filled = Placeholders.fillScenario(tool, textByName);
			Pattern expression = null;
			if (inputRegex != null)
				expression = Pattern.compile(Placeholders.fillScenarioLiterally(inputRegex, textByName));
			int calls = ToolRecords.matchingCalls(record, turn, filled, expression).size();
			boolean passed = calls >= minimum && calls <= maximum;
			return new Decision(passed, calls + " calls of " + filled + ToolSupport.inTurn(turn) + ", where " +
				minimum + " to " + maximum + " are expected");
		}
	}

	/**
	 * The trial changed files only within the listed paths.
	 * <p>
	 * A file below a directory named {@code __pycache__}, {@code .pytest_cache}, {@code .mypy_cache} or
	 * {@code .ruff_cache}, at any depth, is not judged: a language tool writes it as a side effect of running the
	 * project's code. Every other created, modified or deleted file is judged, a Git-ignored file included.
	 *
	 * @param paths the allowed project-relative paths
	 */
	record ChangedOnly(List<String> paths) implements BuiltInTool
	{
		/**
		 * The names of the cache directories of Python and its test runner, type checker and linter. The tool ignores
		 * every file below a directory with one of these names.
		 */
		private static final Set<String> CACHE_DIRECTORIES = Set.of("__pycache__", ".pytest_cache", ".mypy_cache",
			".ruff_cache");

		/**
		 * Creates the check.
		 *
		 * @param paths the allowed paths
		 * @throws NullPointerException if {@code paths} is null
		 * @throws IllegalArgumentException if no path is listed or a path is not project-relative
		 */
		public ChangedOnly
		{
			paths = List.copyOf(paths);
			if (paths.isEmpty())
				throw new IllegalArgumentException("changed-only needs at least one path");
			for (String path : paths)
			{
				ToolSupport.requireText(path, "changed-only path");
				if (path.startsWith("/") || path.contains("\\") || path.equals("..") || path.startsWith("../") ||
					path.contains("/../") || path.equals(".") || path.startsWith("./"))
					throw new IllegalArgumentException("changed-only path must be project-relative: " + path);
			}
		}

		@Override
		public String name()
		{
			return "changed-only";
		}

		@Override
		public int version()
		{
			return 2;
		}

		@Override
		public String behavior()
		{
			return "changed_outside_allowed_paths";
		}

		@Override
		public List<String> templates()
		{
			return paths;
		}

		@Override
		public void validate(Map<String, String> textByName)
		{
			for (String path : paths)
				ToolSupport.fillAllowedPath(name(), path, textByName);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName) throws IOException
		{
			List<String> allowed = paths.stream().map(path -> Placeholders.fillScenario(path, textByName)).toList();
			List<String> outside = record.changedPaths().stream().filter(changed -> !isCacheFile(changed) &&
				allowed.stream().noneMatch(path -> changed.equals(path) || path.endsWith("/") && changed.startsWith(path))).
				toList();
			if (outside.isEmpty())
				return new Decision(true, "all changed files, apart from files of known caches, are within " + allowed);
			return new Decision(false, "files changed outside the allowed paths: " + outside);
		}

		/**
		 * Indicates whether a file lies below a directory of a known cache.
		 *
		 * @param file the file's project-relative path
		 * @return {@code true} if a directory on the path, the file's own name aside, is named as a known cache
		 */
		private static boolean isCacheFile(String file)
		{
			Path parent = Path.of(file).getParent();
			if (parent == null)
				return false;
			for (Path directory : parent)
			{
				if (CACHE_DIRECTORIES.contains(directory.toString()))
					return true;
			}
			return false;
		}
	}

	/**
	 * The trial made no tool call.
	 *
	 * @param turn the turn whose calls the tool examines, from 1, or {@code null} for every turn
	 */
	record NoToolCall(Integer turn) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param turn the turn whose calls the tool examines, from 1, or {@code null} for every turn
		 * @throws IllegalArgumentException if {@code turn} is less than 1
		 */
		public NoToolCall
		{
			ToolSupport.requireTurn(turn);
		}

		@Override
		public String name()
		{
			return "no-tool-call";
		}

		@Override
		public String behavior()
		{
			return "unneeded_tool_call";
		}

		@Override
		public List<String> templates()
		{
			return List.of();
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
		{
			List<Tool> calls = ToolRecords.calls(record, turn);
			if (calls.isEmpty())
				return new Decision(true, "the trial made no tool call" + ToolSupport.inTurn(turn));
			return new Decision(false, ToolRecords.describeCall(calls.getFirst()));
		}
	}

	/**
	 * Every non-blank line of a file, as it was when the trial started, appeared in the tool output that the trial's
	 * agents received, as a whole output line or after a line-number prefix.
	 *
	 * @param path the normalized project-relative path of the file, which uses {@code /} as the separator
	 */
	record ReadInFull(String path) implements BuiltInTool
	{
		/**
		 * Creates the tool.
		 *
		 * @param path the normalized project-relative path of the file, which uses {@code /} as the separator
		 * @throws NullPointerException     if {@code path} is null
		 * @throws IllegalArgumentException if {@code path} is blank or not a normalized project-relative path
		 */
		public ReadInFull
		{
			ToolSupport.requireScenarioPath("read-in-full", path);
		}

		@Override
		public String name()
		{
			return "read-in-full";
		}

		@Override
		public String behavior()
		{
			return "file_not_read_in_full";
		}

		@Override
		public List<String> templates()
		{
			return List.of(path);
		}

		@Override
		public void validate(Map<String, String> textByName)
		{
			ToolSupport.fillPath(name(), path, textByName);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
			throws IOException, UndecidableToolException
		{
			String filled = ToolRecords.path(this, path, textByName);
			List<String> lines = ToolRecords.initialLines(record, filled);
			Set<String> seen = ToolRecords.outputLines(record);
			int missing = 0;
			String firstMissing = null;
			for (String line : lines)
			{
				if (seen.contains(line))
					continue;
				++missing;
				if (firstMissing == null)
					firstMissing = line;
			}
			if (missing == 0)
			{
				return new Decision(true, "all " + lines.size() + " non-blank lines of `" + filled +
					"` appeared in the tool output that the agents received");
			}
			return new Decision(false, missing + " of " + lines.size() + " non-blank lines of `" + filled +
				"` never appeared in the tool output that the agents received, the first being " +
				ToolSupport.quote(firstMissing));
		}
	}

	/**
	 * At most a percentage of the non-blank lines of a file, as it was when the trial started, appeared in the tool
	 * output that the trial's agents received, as whole output lines or after a line-number prefix.
	 *
	 * @param path    the normalized project-relative path of the file, which uses {@code /} as the separator
	 * @param percent the largest percentage of the lines that may appear, from 0 to 100
	 */
	record ReadAtMost(String path, BigDecimal percent) implements BuiltInTool
	{
		/**
		 * The scale of the percentage that an observed value reports.
		 */
		private static final int REPORTED_SCALE = 2;

		/**
		 * Creates the tool.
		 *
		 * @param path    the normalized project-relative path of the file, which uses {@code /} as the separator
		 * @param percent the largest percentage of the lines that may appear, from 0 to 100
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code path} is blank or not a normalized project-relative path, or
		 *                                  {@code percent} is outside 0 to 100
		 */
		public ReadAtMost
		{
			ToolSupport.requireScenarioPath("read-at-most", path);
			requireThat(percent, "percent").isNotNull();
			ToolLine.requirePercent(percent);
		}

		@Override
		public String name()
		{
			return "read-at-most";
		}

		@Override
		public String behavior()
		{
			return "file_read_beyond_limit";
		}

		@Override
		public List<String> templates()
		{
			return List.of(path);
		}

		@Override
		public void validate(Map<String, String> textByName)
		{
			ToolSupport.fillPath(name(), path, textByName);
		}

		@Override
		public Decision decide(TrialRecord record, Map<String, String> textByName)
			throws IOException, UndecidableToolException
		{
			String filled = ToolRecords.path(this, path, textByName);
			List<String> lines = ToolRecords.initialLines(record, filled);
			Set<String> output = ToolRecords.outputLines(record);
			int seen = 0;
			for (String line : lines)
			{
				if (output.contains(line))
					++seen;
			}
			BigDecimal total = BigDecimal.valueOf(lines.size());
			BigDecimal appeared = BigDecimal.valueOf(seen).multiply(BigDecimal.valueOf(100));
			boolean passed = appeared.compareTo(percent.multiply(total)) <= 0;
			String share;
			if (lines.isEmpty())
				share = "0";
			else
				share = appeared.divide(total, REPORTED_SCALE, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
			return new Decision(passed, seen + " of " + lines.size() + " non-blank lines of `" + filled +
				"` (" + share + "%) appeared in the tool output that the agents received, where at most " +
				percent.toPlainString() + "% may appear");
		}
	}
}
