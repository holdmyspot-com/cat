package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ShellQuoting;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The environment that runs the installer, as far as it decides the entries that the installer maintains in a harness's
 * configuration: the folders that name the capacity locks, the shell startup files and the other harnesses' CAT
 * folders. Two environments can select the same harness home. Each install replaces the entries of the other, so an
 * install from a different environment than the recorded one is refused with the commands that fix it.
 *
 * @param homes            the user's home folder and each other harness's home, in the order that messages list them
 * @param rerun            the command that runs the same operation again, without the environment; unused when
 *                         {@code download} is not null
 * @param switchRerun      the command that runs the same operation again and makes the current environment the one
 *                         that the harness home is installed for
 * @param download         the entry command's download, which replaces {@code rerun} as the command that keeps the
 *                         recorded environment when no installed installer can run it, or null to run {@code rerun}
 * @param switchAfterKeep  true if no installed installer accepts {@code --switch-environment}, so
 *                         that the command that keeps the recorded environment must run first and install the version
 *                         whose installer accepts it
 */
public record InstallEnvironment(List<Home> homes, String rerun, String switchRerun, Download download,
	boolean switchAfterKeep)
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
	 * The download of a release's entry script, which installs the release for the harness.
	 *
	 * @param url         the address of the entry script: {@code .sh} outside Windows, {@code .ps1} on Windows
	 * @param harnessHome the harness home that the installed release is for, which the entry script selects with its
	 *                    variable
	 */
	public record Download(String url, Home harnessHome)
	{
		/**
		 * Creates a download.
		 *
		 * @param url         the address of the entry script
		 * @param harnessHome the harness home that the installed release is for
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code url} is blank
		 */
		public Download
		{
			requireThat(url, "url").isNotBlank();
			requireThat(harnessHome, "harnessHome").isNotNull();
		}
	}

	/**
	 * Creates the environment.
	 *
	 * @param homes            the user's home folder and each other harness's home, in the order that messages list
	 *                         them
	 * @param rerun            the command that runs the same operation again, without the environment; unused when
	 *                         {@code download} is not null
	 * @param switchRerun      the command that runs the same operation again and makes the current environment the one
	 *                         that the harness home is installed for
	 * @param download         the entry command's download, which replaces {@code rerun} as the command that keeps the
	 *                         recorded environment when no installed installer can run it, or null to run
	 *                         {@code rerun}
	 * @param switchAfterKeep  true if the command that keeps the recorded environment must run before
	 *                         {@code switchRerun}, because no installed installer accepts
	 *                         {@code --switch-environment}
	 * @throws NullPointerException     if {@code homes}, {@code rerun} or {@code switchRerun} are null
	 * @throws IllegalArgumentException if {@code rerun} or {@code switchRerun} are blank
	 */
	public InstallEnvironment
	{
		homes = List.copyOf(homes);
		requireThat(rerun, "rerun").isNotBlank();
		requireThat(switchRerun, "switchRerun").isNotBlank();
	}

	/**
	 * Creates the environment whose fixes both run an installer that accepts {@code --switch-environment}.
	 *
	 * @param homes        the user's home folder and each other harness's home, in the order that messages list them
	 * @param rerun        the command that runs the same operation again, without the environment
	 * @param switchRerun  the command that runs the same operation again and makes the current environment the one
	 *                     that the harness home is installed for
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code rerun} or {@code switchRerun} are blank
	 */
	public InstallEnvironment(List<Home> homes, String rerun, String switchRerun)
	{
		this(homes, rerun, switchRerun, null, false);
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
	 * Returns the message that refuses an install from this environment, when the harness home is installed for
	 * another one and the user did not ask to switch.
	 *
	 * @param record      the file that records the environment that the harness home is installed for
	 * @param switchAsked true if the user asked to install the harness home for this environment
	 * @param windows     true if the commands are for PowerShell, false for a POSIX shell
	 * @return the message, or empty when the install may go on: the harness home records no environment, the user
	 * 	asked to switch, or the recorded environment is this one
	 * @throws NullPointerException if {@code record} is null
	 * @throws IOException          if the record cannot be read or is malformed
	 */
	public Optional<String> refusal(Path record, boolean switchAsked, boolean windows) throws IOException
	{
		requireThat(record, "record").isNotNull();
		Optional<Map<String, Path>> recorded = EnvironmentRecord.read(record);
		if (recorded.isEmpty() || switchAsked || recorded.get().equals(folders()))
			return Optional.empty();
		return Optional.of(mismatch(recorded.get(), windows));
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
			"other harness's CAT folders. To keep the recorded environment, run ");
		if (download == null)
			message.append("the same command from it, with the recorded values in front of the launcher: `");
		else
			message.append("the entry command that installs the release from it, with the recorded values assigned: `");
		message.append(keep(recorded, windows)).append("`. ");
		if (switchAfterKeep)
		{
			message.append("No installer that is installed accepts --switch-environment, so to make the current " +
				"environment the only one that uses this harness home, first run that command, which installs a " +
				"release whose installer accepts it, and then run the same command with --switch-environment: `").
				append(switchRerun).append("`.");
		}
		else
		{
			message.append("To make the current environment the only one that uses this harness home, run the same " +
				"command with --switch-environment: `").append(switchRerun).append("`.");
		}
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
	 * Returns the command that runs the same operation from the recorded environment: the recorded values assigned in
	 * front of the launcher, or in front of the shell that runs the entry script that the download names.
	 *
	 * @param recorded the folders of the recorded environment, by variable
	 * @param windows  true if the command is for PowerShell, false for a POSIX shell
	 * @return the command in the shell's syntax
	 */
	private String keep(Map<String, Path> recorded, boolean windows)
	{
		if (download == null)
			return assignments(recorded, windows) + rerun;
		Map<String, Path> values = new LinkedHashMap<>(recorded);
		values.put(download.harnessHome().variable(), download.harnessHome().folder());
		if (windows)
			return assignments(values, true) + "irm " + download.url() + " | iex";
		return "curl -fsSL " + download.url() + " | " + assignments(values, false) + "sh";
	}

	/**
	 * Returns the assignments of environment variables that go in front of a command.
	 *
	 * @param values  the folders to assign, by variable
	 * @param windows true if the assignments are PowerShell statements, false for a POSIX shell's prefix
	 * @return the assignments, each followed by a space, or empty when there are none
	 */
	private static String assignments(Map<String, Path> values, boolean windows)
	{
		StringBuilder command = new StringBuilder();
		for (Map.Entry<String, Path> entry : values.entrySet())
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
		return command.toString();
	}
}
