package com.holdmyspot.cat.claude.policy;

import com.holdmyspot.cat.claude.installer.ClaudeReleaseFacts;
import com.holdmyspot.cat.claude.installer.ClaudeReleaseFacts.SettingsLayout;
import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.facts.FactSelection;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * A Claude Code session whose sandbox policy CAT reads, as a command of the session finds it.
 *
 * @param processId               the ID of the session's Claude Code process
 * @param version                 the version of Claude Code that runs the session, or empty if it is not known
 * @param projectDirectory        the absolute project folder, which is the folder that the session started in
 * @param userHome                the user's absolute home folder
 * @param configurationDirectory  the absolute folder of Claude Code's configuration and user settings
 * @param temporaryDirectory      the absolute temporary folder that Claude Code gives commands, if the environment
 *                                names one
 * @param managedDirectory        the absolute folder of the managed settings
 * @param otherManagedDirectories the absolute folders of managed settings that Claude Code reads only in some
 *                                configurations, so that their effect is uncertain
 * @param unreadableManagedSources the absolute files that may hold managed settings in a form that CAT cannot read
 */
public record ClaudeSession(long processId, Optional<HarnessRelease> version, Path projectDirectory, Path userHome,
	Path configurationDirectory, Optional<Path> temporaryDirectory, Path managedDirectory,
	List<Path> otherManagedDirectories, List<Path> unreadableManagedSources)
{
	/**
	 * Creates a session.
	 *
	 * @param processId                the ID of the session's Claude Code process
	 * @param version                  the version of Claude Code that runs the session, or empty if it is not known
	 * @param projectDirectory         the absolute project folder, which is the folder that the session started in
	 * @param userHome                 the user's absolute home folder
	 * @param configurationDirectory   the absolute folder of Claude Code's configuration and user settings
	 * @param temporaryDirectory       the absolute temporary folder that Claude Code gives commands, if the
	 *                                 environment names one
	 * @param managedDirectory         the absolute folder of the managed settings
	 * @param otherManagedDirectories  the absolute folders of managed settings that Claude Code reads only in some
	 *                                 configurations, so that their effect is uncertain
	 * @param unreadableManagedSources the absolute files that may hold managed settings in a form that CAT cannot
	 *                                 read
	 * @throws NullPointerException     if any of the arguments are null, or a list contains null
	 * @throws IllegalArgumentException if {@code processId} is not positive, or a path is not absolute
	 */
	public ClaudeSession
	{
		requireThat(processId, "processId").isPositive();
		requireThat(version, "version").isNotNull();
		requireAbsolute(projectDirectory, "projectDirectory");
		requireAbsolute(userHome, "userHome");
		requireAbsolute(configurationDirectory, "configurationDirectory");
		requireThat(temporaryDirectory, "temporaryDirectory").isNotNull();
		temporaryDirectory.ifPresent(path -> requireAbsolute(path, "temporaryDirectory"));
		requireAbsolute(managedDirectory, "managedDirectory");
		otherManagedDirectories = List.copyOf(otherManagedDirectories);
		otherManagedDirectories.forEach(path -> requireAbsolute(path, "otherManagedDirectories"));
		unreadableManagedSources = List.copyOf(unreadableManagedSources);
		unreadableManagedSources.forEach(path -> requireAbsolute(path, "unreadableManagedSources"));
	}

	/**
	 * Returns the facts to read the session by: those of its release of Claude Code.
	 *
	 * @return the selection
	 */
	public FactSelection facts()
	{
		return ClaudeReleaseFacts.select(version.orElse(null));
	}

	/**
	 * Checks that a path is absolute.
	 *
	 * @param path the path
	 * @param name the name of the path
	 * @throws NullPointerException     if {@code path} is null
	 * @throws IllegalArgumentException if {@code path} is not absolute
	 */
	private static void requireAbsolute(Path path, String name)
	{
		requireThat(path, name).isNotNull();
		if (!path.isAbsolute())
			throw new IllegalArgumentException(name + " must be absolute: " + path);
	}

	/**
	 * Returns the session that runs a command, from the command's environment, the session's process and project
	 * folder, and the computer's operating system.
	 *
	 * @param environment            the command's environment variables
	 * @param processId              the identifier of the session's Claude Code process
	 * @param version                the version of Claude Code that runs the session, or null if it is not known
	 * @param projectDirectory       the session's absolute project folder
	 * @param configurationDirectory the session's configuration folder, as
	 *                               {@link #configurationDirectory(Map, Path)} returns it
	 * @param userHome               the user's absolute home folder
	 * @param userName               the user's login name
	 * @return the session
	 * @throws NullPointerException          if any of the arguments other than {@code version} are null
	 * @throws IllegalArgumentException      if {@code processId} is not positive, or a folder is not absolute
	 * @throws UnsupportedOperationException if CAT does not support the computer's operating system
	 */
	public static ClaudeSession of(Map<String, String> environment, long processId, HarnessRelease version,
		Path projectDirectory, Path configurationDirectory, Path userHome, String userName)
	{
		return of(environment, processId, version, projectDirectory, configurationDirectory, userHome, userName,
			Platform.current());
	}

	/**
	 * Returns the session that runs a command, from the command's environment, the session's process and project
	 * folder, and the platform that the session runs on.
	 *
	 * @param environment            the command's environment variables
	 * @param processId              the identifier of the session's Claude Code process
	 * @param version                the version of Claude Code that runs the session, or null if it is not known
	 * @param projectDirectory       the session's absolute project folder
	 * @param configurationDirectory the session's configuration folder, as
	 *                               {@link #configurationDirectory(Map, Path)} returns it
	 * @param userHome               the user's absolute home folder
	 * @param userName               the user's login name
	 * @param platform               the platform that the session runs on
	 * @return the session
	 * @throws NullPointerException     if any of the arguments other than {@code version} are null
	 * @throws IllegalArgumentException if {@code processId} is not positive, or a folder is not absolute
	 */
	public static ClaudeSession of(Map<String, String> environment, long processId, HarnessRelease version,
		Path projectDirectory, Path configurationDirectory, Path userHome, String userName, Platform platform)
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(userName, "userName").isNotNull();
		requireThat(platform, "platform").isNotNull();
		Optional<Path> temporaryDirectory = absolute(environment, ClaudeWriteGrants.TEMPORARY_DIRECTORY_VARIABLE);
		SettingsLayout layout = ClaudeReleaseFacts.layout(ClaudeReleaseFacts.select(version));

		Path managedDirectory;
		List<Path> otherManagedDirectories = new ArrayList<>();
		List<Path> unreadableManagedSources = new ArrayList<>();
		if (platform.isMacos())
		{
			managedDirectory = layout.macosManagedDirectory();
			// A property list that is not an absolute path on this machine's filesystem names no file here
			unreadableManagedSources.addAll(ClaudeWriteGrants.managedPropertyLists(platform, userName).stream().
				filter(Path::isAbsolute).toList());
		}
		else if (platform.isWindows())
			managedDirectory = layout.windowsManagedDirectory();
		else
		{
			managedDirectory = layout.linuxManagedDirectory();
			otherManagedDirectories.add(layout.wslWindowsManagedDirectory());
		}
		return new ClaudeSession(processId, Optional.ofNullable(version), projectDirectory, userHome,
			configurationDirectory, temporaryDirectory, managedDirectory, otherManagedDirectories,
			unreadableManagedSources);
	}

	/**
	 * Returns the folder that {@code CLAUDE_TMPDIR} names in a command's environment. Claude Code sets it to the
	 * temporary folder that the sandbox lets commands write, unless the variable was already set, so the folder may
	 * be writable.
	 *
	 * @param environment the command's environment variables
	 * @return the absolute folder, or empty if the variable is absent, blank, or not an absolute path
	 * @throws NullPointerException if {@code environment} is null
	 */
	public static Optional<Path> fallbackTemporaryDirectory(Map<String, String> environment)
	{
		requireThat(environment, "environment").isNotNull();
		return absolute(environment, ClaudeWriteGrants.FALLBACK_TEMPORARY_DIRECTORY_VARIABLE);
	}

	/**
	 * Returns the configuration folder of the session that an environment belongs to: the folder that
	 * {@code CLAUDE_CONFIG_DIR} names, or {@code .claude} in the user's home folder.
	 *
	 * @param environment the environment of the session's hook or command
	 * @param userHome    the user's absolute home folder
	 * @return the absolute folder
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code userHome} is not absolute
	 * @throws PolicyRefusal            if {@code CLAUDE_CONFIG_DIR} names a path that is not absolute
	 */
	public static Path configurationDirectory(Map<String, String> environment, Path userHome) throws PolicyRefusal
	{
		requireThat(environment, "environment").isNotNull();
		requireAbsolute(userHome, "userHome");
		String configuration = environment.get("CLAUDE_CONFIG_DIR");
		if (configuration == null || configuration.isBlank())
			return userHome.resolve(".claude");
		return absolute(environment, "CLAUDE_CONFIG_DIR").orElseThrow(() ->
			new PolicyRefusal("the session's CLAUDE_CONFIG_DIR \"" + configuration + "\" is not an absolute path",
				"Set CLAUDE_CONFIG_DIR to an absolute path, then start a new session"));
	}

	/**
	 * Returns the absolute path that an environment variable names.
	 *
	 * @param environment the environment variables
	 * @param name        the name of the variable
	 * @return the path, or empty if the variable is absent, blank, or not an absolute path
	 */
	private static Optional<Path> absolute(Map<String, String> environment, String name)
	{
		String value = environment.get(name);
		if (value == null || value.isBlank())
			return Optional.empty();
		try
		{
			Path path = Path.of(value);
			if (path.isAbsolute())
				return Optional.of(path.normalize());
		}
		catch (InvalidPathException _)
		{
			// Treated as absent
		}
		return Optional.empty();
	}
}
