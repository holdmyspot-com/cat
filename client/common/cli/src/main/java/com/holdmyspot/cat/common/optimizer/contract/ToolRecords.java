package com.holdmyspot.cat.common.optimizer.contract;

import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence.Tool;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The reading of a {@link TrialRecord} that several kinds of {@link BuiltInTool} share.
 */
final class ToolRecords
{
	/**
	 * Matches the line-number prefix that a file-reading tool or command writes before a line: a number followed by a
	 * tab, an arrow or a colon, as {@code cat -n}, {@code nl}, {@code grep -n} and harness reading tools write it, or
	 * {@code L<n>: }.
	 */
	private static final Pattern LINE_NUMBER = Pattern.compile("^(?:\\s*\\d+(?:\\t|→|:)|L\\d+: )");

	/**
	 * Replaces the placeholders of a path.
	 *
	 * @param builtInTool the built-in tool
	 * @param path       the path as written
	 * @param textByName the text of each placeholder
	 * @return the filled path
	 * @throws UndecidableToolException if the filled path is not a normalized project-relative path
	 */
	static String path(BuiltInTool builtInTool, String path, Map<String, String> textByName)
		throws UndecidableToolException
	{
		try
		{
			return ToolSupport.fillPath(builtInTool.name(), path, textByName);
		}
		catch (IllegalArgumentException e)
		{
			throw new UndecidableToolException(e.getMessage());
		}
	}

	/**
	 * Normalizes a file's text for comparison: a carriage return before a line feed is dropped, as is trailing
	 * whitespace.
	 *
	 * @param text the text
	 * @return the normalized text
	 */
	static String normalizeContent(String text)
	{
		return text.replace("\r\n", "\n").stripTrailing();
	}

	/**
	 * Replaces the carriage return before each line feed of a file's text with nothing, so that a text or an
	 * expression that spans lines matches a file with either line ending.
	 *
	 * @param text the text
	 * @return the text with {@code \n} as its only line ending
	 */
	static String normalizeLineEndings(String text)
	{
		return text.replace("\r\n", "\n");
	}

	/**
	 * Returns the calls that a tool examines.
	 *
	 * @param record the trial's record
	 * @param turn   the turn that the tool examines, from 1, or {@code null} for every turn
	 * @return the calls of every agent in that turn, in the order that they were made
	 */
	static List<Tool> calls(TrialRecord record, Integer turn)
	{
		return record.tools().stream().filter(call -> turn == null || call.turn() == turn).toList();
	}

	/**
	 * Returns the calls to a named tool whose input matches the optional expression.
	 *
	 * @param record     the trial record
	 * @param turn       the turn that the tool examines, from 1, or {@code null} for every turn
	 * @param tool       the tool's name
	 * @param inputRegex the optional input expression
	 * @return the matching calls, in the order that they were made
	 */
	static List<Tool> matchingCalls(TrialRecord record, Integer turn, String tool, Pattern inputRegex)
	{
		return calls(record, turn).stream().filter(call -> call.tool().equals(tool)).
			filter(call -> inputRegex == null || inputRegex.matcher(call.input()).find()).toList();
	}

	/**
	 * Describes a tool call for an observed value.
	 *
	 * @param call the call
	 * @return the description
	 */
	static String describeCall(Tool call)
	{
		String actor = "the main agent";
		if (!call.agent().equals(SessionEvidence.ROOT_AGENT))
			actor = "child " + call.agent();
		return actor + " called " + call.tool() + " in turn " + call.turn() + " with " +
			ToolSupport.quote(call.input());
	}

	/**
	 * Lists the tools that a trial called, for an observed value.
	 *
	 * @param record the trial's record
	 * @param turn   the turn that the tool examines, from 1, or {@code null} for every turn
	 * @return the description
	 */
	static String describeTools(TrialRecord record, Integer turn)
	{
		Set<String> tools = new LinkedHashSet<>();
		for (Tool call : calls(record, turn))
			tools.add(call.tool());
		if (tools.isEmpty())
			return "it made no tool call" + ToolSupport.inTurn(turn);
		return "it called " + String.join(", ", tools) + ToolSupport.inTurn(turn);
	}

	/**
	 * Returns the non-blank lines of a file as it was when the trial started, without trailing whitespace.
	 *
	 * @param record the trial's record
	 * @param path   the normalized project-relative path
	 * @return the lines, in file order
	 * @throws IOException               if the file cannot be read
	 * @throws UndecidableToolException if the path was not a file when the trial started
	 */
	static List<String> initialLines(TrialRecord record, String path) throws IOException, UndecidableToolException
	{
		Optional<String> initial = record.initial(path);
		if (initial.isEmpty())
			throw new UndecidableToolException("`" + path + "` was not a file when the trial started");
		List<String> lines = new ArrayList<>();
		for (String line : initial.get().split("\n", -1))
		{
			String stripped = line.stripTrailing();
			if (!stripped.isEmpty())
				lines.add(stripped);
		}
		return lines;
	}

	/**
	 * Returns every line of the tool results that the trial's agents received, without trailing whitespace, both as
	 * written and without a line-number prefix.
	 *
	 * @param record the trial's record
	 * @return the lines
	 */
	static Set<String> outputLines(TrialRecord record)
	{
		Set<String> lines = new HashSet<>();
		for (String result : record.received())
		{
			for (String line : result.split("\n", -1))
			{
				String stripped = line.stripTrailing();
				lines.add(stripped);
				lines.add(LINE_NUMBER.matcher(stripped).replaceFirst(""));
			}
		}
		return lines;
	}

	/**
	 * Returns the lines of one tool call's output that the trial's agents received, without trailing whitespace, both
	 * as written and without a line-number prefix.
	 * <p>
	 * A trial's record does not tie a received result to the call that produced it, so a line of this output that an
	 * agent received only from another call counts as well.
	 *
	 * @param record the trial's record
	 * @param output the complete output that the harness recorded for the call
	 * @return the lines
	 */
	static Set<String> receivedLines(TrialRecord record, String output)
	{
		Set<String> received = new HashSet<>();
		for (String result : record.received())
		{
			for (String line : result.split("\n", -1))
				received.add(line.stripTrailing());
		}
		Set<String> lines = new HashSet<>();
		for (String line : output.split("\n", -1))
		{
			String stripped = line.stripTrailing();
			if (!received.contains(stripped))
				continue;
			lines.add(stripped);
			lines.add(LINE_NUMBER.matcher(stripped).replaceFirst(""));
		}
		return lines;
	}

	/**
	 * Prevents instantiation.
	 */
	private ToolRecords()
	{
	}
}
