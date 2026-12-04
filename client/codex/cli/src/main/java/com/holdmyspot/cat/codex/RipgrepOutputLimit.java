package com.holdmyspot.cat.codex;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Cuts the lines of an {@code rg} search that {@code run-part} runs in PowerShell, because the agent reads the
 * saved output and a search that matches a line of hundreds of kilobytes would fill the agent's context. The search
 * prints every line it finds; {@code run-part} pages long output.
 * <p>
 * In a POSIX shell, the plugin's {@code run-part-overrides/rg} script does this for every {@code rg} that writes
 * straight into the saved output. PowerShell cannot run that script, and cannot tell a program whether its output
 * reaches the saved output, so on Windows {@code run-part} does this itself, for a command that is one {@code rg}
 * search and nothing else, whose output is the whole saved output. Output that goes anywhere else, such as a pipe or a
 * file that the command names, is ripgrep's own. Keep the cut the same as the script's.
 */
public final class RipgrepOutputLimit
{
	/**
	 * The longest line, in bytes, that the agent receives whole; a longer line keeps its first 500 bytes.
	 */
	private static final int LINE_WIDTH = 500;
	/**
	 * The options that ask ripgrep for something other than a search, whose output is not search results.
	 */
	private static final Set<String> OTHER_OUTPUT = Set.of("-h", "--help", "-V", "--version", "--type-list");

	/**
	 * Prevents construction.
	 */
	private RipgrepOutputLimit()
	{
	}

	/**
	 * Returns the PowerShell command that runs a search with each line of its output cut to its first 500 bytes.
	 *
	 * @param command the agent's PowerShell command
	 * @return the command with ripgrep's options to cut lines after {@code rg}, or empty if the command is not one
	 *   {@code rg} search and nothing else
	 * @throws NullPointerException if {@code command} is null
	 */
	public static Optional<String> limitedCommand(String command)
	{
		requireThat(command, "command").isNotNull();
		String stripped = command.strip();
		Optional<List<String>> words = CommandShell.POWERSHELL.simpleCommandWords(stripped);
		// PowerShell finds a program by its name in any letter case
		if (words.isEmpty() || !words.get().getFirst().equalsIgnoreCase("rg") ||
			!stripped.regionMatches(true, 0, "rg", 0, 2))
		{
			return Optional.empty();
		}
		for (String argument : words.get())
		{
			if (argument.equals("--"))
				break;
			if (OTHER_OUTPUT.contains(argument))
				return Optional.empty();
		}
		return Optional.of(stripped.substring(0, 2) + " --max-columns=" + LINE_WIDTH + " --max-columns-preview" +
			stripped.substring(2));
	}
}
