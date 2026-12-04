package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ShellQuoting;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * The environment that runs the installer, as far as it decides the entries that the installer maintains in a harness's
 * configuration: the folders that name the capacity locks, the shell startup files and the other harnesses' CAT
 * folders. Two environments can select the same harness home. Each install replaces the entries of the other, so an
 * install from a different environment than the recorded one is refused with the commands that fix it.
 *
 * @param homes        the user's home folder and each other harness's home, in the order that messages list them
 * @param rerun        the command that runs the same operation again, without the environment
 * @param switchRerun  the command that runs the same operation again and makes the current environment the one that
 *                     the harness home is installed for
 */
public record InstallEnvironment(List<Home> homes, String rerun, String switchRerun)
{
	/**
	 * A folder that the environment selects with a variable.
	 *
	 * @param variable    the environment variable that selects the folder
	 * @param description what the folder is, for a message to a person
	 * @param folder      the absolute folder
	 */
	public record Home(String variable, String description, Path folder)
	{
		/**
		 * Creates a home.
		 *
		 * @param variable    the environment variable that selects the folder
		 * @param description what the folder is, for a message to a person
		 * @param folder      the absolute folder
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code variable} or {@code description} are blank or {@code folder}
		 *                                  is relative
		 */
		public Home
		{
			requireThat(variable, "variable").isNotBlank();
			requireThat(description, "description").isNotBlank();
			requireThat(folder, "folder").isAbsolute();
		}
	}

	/**
	 * Creates the environment.
	 *
	 * @param homes        the user's home folder and each other harness's home, in the order that messages list them
	 * @param rerun        the command that runs the same operation again, without the environment
	 * @param switchRerun  the command that runs the same operation again and makes the current environment the one
	 *                     that the harness home is installed for
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code rerun} or {@code switchRerun} are blank
	 */
	public InstallEnvironment
	{
		homes = List.copyOf(homes);
		requireThat(rerun, "rerun").isNotBlank();
		requireThat(switchRerun, "switchRerun").isNotBlank();
	}

	/**
	 * Returns the folders that this environment selects.
	 *
	 * @return each folder, by the variable that selects it, in the order of {@link #homes()}
	 */
	public Map<String, Path> folders()
	{
		Map<String, Path> folders = new LinkedHashMap<>();
		for (Home home : homes)
			folders.put(home.variable(), home.folder());
		return folders;
	}

	/**
	 * Returns the message that refuses an install from this environment when the harness home is installed for another
	 * one. It names each recorded and current folder, says what the recorded environment's sessions would lose, and
	 * gives the two commands that fix it.
	 *
	 * @param recorded the folders of the environment that the harness home is installed for, by variable
	 * @param windows  true if the commands are for PowerShell, false for a POSIX shell
	 * @return the message
	 * @throws NullPointerException if {@code recorded} is null
	 */
	public String mismatch(Map<String, Path> recorded, boolean windows)
	{
		requireThat(recorded, "recorded").isNotNull();
		StringBuilder message = new StringBuilder(1024);
		message.append("This harness home is installed for a different environment than the one that runs this " +
			"command. ");
		for (Home home : homes)
		{
			message.append(home.description()).append(" (").append(home.variable()).append("): recorded ").
				append(Objects.toString(recorded.get(home.variable()), "none")).append(", current ").append(home.folder()).
				append(". ");
		}
		message.append("Installing from the current environment would replace the entries that sessions started with " +
			"the recorded values need, so those sessions would lose the protection of their startup files and of the " +
			"other harness's CAT folders. To keep the recorded environment, run the same command from it, with the " +
			"recorded values in front of the launcher: `").append(withRecorded(recorded, windows)).
			append("`. To make the current environment the only one that uses this harness home, run the same " +
				"command with --switch-environment: `").append(switchRerun).append("`.");
		return message.toString();
	}

	/**
	 * Returns the warning that follows an install that replaced the recorded environment with this one.
	 *
	 * @param recorded the folders of the environment that the install replaced, by variable
	 * @return the warning
	 * @throws NullPointerException if {@code recorded} is null
	 */
	public String switched(Map<String, Path> recorded)
	{
		requireThat(recorded, "recorded").isNotNull();
		String earlier = recorded.entrySet().stream().map(entry -> entry.getKey() + "=" + entry.getValue()).
			collect(Collectors.joining(", "));
		return "CAT now installs this harness home for the current environment. Sessions started with the earlier " +
			"values (" + earlier + ") are no longer protected.";
	}

	/**
	 * Returns the command that runs the same operation from the recorded environment.
	 *
	 * @param recorded the folders of the recorded environment, by variable
	 * @param windows  true if the command is for PowerShell, false for a POSIX shell
	 * @return the command: the recorded values assigned in front of the launcher in the shell's syntax
	 */
	private String withRecorded(Map<String, Path> recorded, boolean windows)
	{
		StringBuilder command = new StringBuilder();
		for (Map.Entry<String, Path> entry : recorded.entrySet())
		{
			if (windows)
			{
				command.append("$env:").append(entry.getKey()).append(" = ").
					append(ShellQuoting.powerShellString(entry.getValue().toString())).append("; ");
			}
			else
			{
				command.append(entry.getKey()).append('=').append(ShellQuoting.posix(entry.getValue().toString())).
					append(' ');
			}
		}
		return command.append(rerun).toString();
	}
}
