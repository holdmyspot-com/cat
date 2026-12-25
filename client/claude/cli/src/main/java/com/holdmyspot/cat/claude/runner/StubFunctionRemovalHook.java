package com.holdmyspot.cat.claude.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ShellQuoting;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The {@code SessionStart} hook of a session with stubs, which removes, from the shell of the session's commands, each
 * shell function that has the command name of a stub. A shell runs a function in place of the program of the same name
 * on its search path, and Claude Code defines functions such as {@code find} and {@code grep} in that shell, so their
 * stubs would never run.
 * <p>
 * The hook appends an {@code unset} command to the file that {@code CLAUDE_ENV_FILE} names, which Claude Code runs
 * before each Bash command.
 */
public final class StubFunctionRemovalHook
{
	/**
	 * Prevents instantiation.
	 */
	private StubFunctionRemovalHook()
	{
	}

	/**
	 * Returns the hook's command, which a POSIX shell such as Git Bash runs. Each name is quoted, so that no text of a
	 * name runs as a command.
	 *
	 * @param names the command names of the stubs
	 * @return the command
	 * @throws NullPointerException     if {@code names} is null
	 * @throws IllegalArgumentException if {@code names} is empty
	 */
	public static String command(List<String> names)
	{
		requireThat(names, "names").isNotEmpty();
		String removal = "unset -f -- " + names.stream().map(ShellQuoting::posix).collect(Collectors.joining(" ")) +
			" 2>/dev/null || true";
		// printf, unlike the echo of some shells, leaves a backslash of a name as it is
		return "if [ -n \"$CLAUDE_ENV_FILE\" ]; then printf '%s\\n' " + ShellQuoting.posix(removal) +
			" >> \"$CLAUDE_ENV_FILE\"; fi";
	}

	/**
	 * Adds the hook to a Claude Code settings file, after the {@code SessionStart} hooks that the file holds. The file's
	 * other settings stay.
	 *
	 * @param json         reads and writes the settings file
	 * @param settingsFile the settings file
	 * @param names        the command names of the stubs; an empty list leaves the file as it is
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the file cannot be read as a JSON object or written
	 */
	public static void addTo(JsonMapper json, Path settingsFile, List<String> names) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(settingsFile, "settingsFile").isNotNull();
		requireThat(names, "names").isNotNull();
		if (names.isEmpty())
			return;
		if (!(json.readTree(Files.readString(settingsFile)) instanceof ObjectNode settings))
			throw new IOException("The settings file " + settingsFile + " is not a JSON object.");
		ObjectNode hook = settings.withObject("/hooks").withArrayProperty("SessionStart").addObject().
			putArray("hooks").addObject();
		hook.put("type", "command");
		hook.put("command", command(names));
		Files.writeString(settingsFile, json.writeValueAsString(settings));
	}
}
