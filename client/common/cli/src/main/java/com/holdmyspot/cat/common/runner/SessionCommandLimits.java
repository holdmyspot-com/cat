package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.login.WindowsCredentials;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The limits of the commands that a session runs, the same in every harness. A session's commands run with the nested
 * session's isolated home as their home directory, and cannot read any harness's login or configuration files, in the
 * nested session's home or the user's, except the session's own, nor any nested session under the results folder except
 * their own. A Codex session's own file is the {@code config.toml} in its home's {@code .codex} folder, which holds no
 * secret and from which CAT's {@code read-part} command reads the session's tool output limit; the copy of its
 * source home's {@code auth.json} that its runner puts beside it stays unreadable. A Claude session has no readable
 * file of its own: its Claude Code takes its credential from a key file that its runner writes, which its commands
 * cannot read. The user's own logins and the other harness's files in the nested session's home stay unreadable. The
 * commands of a session of either harness receive none of the {@link #CREDENTIAL_VARIABLES}, so a harness that a
 * session starts from a command authenticates only through a request to the session's runner.
 * <p>
 * The user's harness directories stay readable apart from those files, because the plugins installed in a session
 * link to files there. Each runner applies these limits through its harness's own sandbox settings and environment.
 */
public final class SessionCommandLimits
{
	/**
	 * The environment variables that carry a harness's credentials: Claude Code's API key, authentication token and
	 * OAuth token, and the Codex and OpenAI API keys that Codex reads. The commands of a session receive none of them,
	 * because neither runner gives them to the session's harness.
	 */
	public static final Set<String> CREDENTIAL_VARIABLES = Set.of("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN",
		"CLAUDE_CODE_OAUTH_TOKEN", "CODEX_API_KEY", "OPENAI_API_KEY");
	/**
	 * The path of CAT's Claude credential file, which holds one long-lived token, relative to its source home, with
	 * {@code /} between its names on every platform.
	 */
	public static final String CLAUDE_CREDENTIAL_FILE = ".cat/claude/.credentials.json";
	/**
	 * The file of Claude Code's login store that holds its login, where no system credential store holds it.
	 */
	private static final String CLAUDE_LOGIN = ".credentials.json";
	/**
	 * The files of Claude Code's configuration directory that hold its login and settings.
	 */
	private static final List<String> CLAUDE_FILES = List.of(CLAUDE_LOGIN, "settings.json", "settings.local.json");
	/**
	 * The file that holds Claude Code's account state and per-project configuration: in the home directory, or in the
	 * configuration directory when {@code CLAUDE_CONFIG_DIR} names it.
	 */
	private static final String CLAUDE_STATE = ".claude.json";
	/**
	 * The files of the Codex home that hold its login and configuration.
	 */
	private static final List<String> CODEX_FILES = List.of("auth.json", "config.toml");
	/**
	 * Claude Code's configuration directory in a home directory.
	 */
	private static final String CLAUDE_FOLDER = ".claude";
	/**
	 * The variable with which Claude Code moves its configuration directory.
	 */
	private static final String CLAUDE_CONFIG_VARIABLE = "CLAUDE_CONFIG_DIR";
	/**
	 * The folder of Claude Code's configuration directory in which it keeps earlier versions of its
	 * {@code .claude.json}, which can hold API keys, as
	 * <a href="https://code.claude.com/docs/en/claude-directory">its documentation</a> states.
	 */
	private static final String CLAUDE_BACKUPS = "backups";
	/**
	 * The Codex home in a home directory.
	 */
	private static final String CODEX_FOLDER = ".codex";
	/**
	 * The variable with which Codex moves its home.
	 */
	private static final String CODEX_HOME_VARIABLE = "CODEX_HOME";

	/**
	 * Returns the variables that make a nested session's isolated home the home directory of a session's commands: {@code
	 * HOME} and, on Windows, also {@code USERPROFILE} and {@code LOCALAPPDATA}.
	 *
	 * @param sessionHome the nested session's isolated home
	 * @param platform    the platform that the session runs on
	 * @return each variable's name mapped to its value
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Map<String, String> homeEnvironment(Path sessionHome, Platform platform)
	{
		return HarnessEnvironment.homeVariables(sessionHome, platform);
	}

	/**
	 * Returns the login and configuration files of every harness that an environment names, which a session's
	 * commands must not read, apart from the session's own files that a runner leaves readable, as
	 * {@link SessionCommandLimits} describes: Claude Code's {@code .credentials.json}, {@code settings.json},
	 * {@code settings.local.json} and the {@code backups} folder in its configuration directory and its
	 * {@code .claude.json}, Claude Code's
	 * {@code .credentials.json} in the directory that {@code CLAUDE_SECURESTORAGE_CONFIG_DIR} names, whose login
	 * store Claude Code then uses, and Codex's {@code auth.json} and {@code config.toml} in its home. The configuration
	 * directory is both the one that {@code CLAUDE_CONFIG_DIR} names and {@code .claude} in the home directory, and the
	 * Codex home is both the one that {@code CODEX_HOME} names and {@code .codex} in the home directory, so that a file
	 * stays denied whichever of them a harness started from a command would use. The result names files whether or not
	 * they exist; a runner leaves out those that its harness's sandbox cannot deny while they are missing.
	 *
	 * @param environment the environment of the user or of a session's harness, whose home variable on
	 *                    {@code platform} names the home directory
	 * @param platform    the platform whose home variable names the home directory
	 * @return the files, each once, absolute and normalized; empty if the environment names no home and no harness
	 *   directory
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static List<Path> harnessFiles(Map<String, String> environment, Platform platform)
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(platform, "platform").isNotNull();
		Set<Path> files = new LinkedHashSet<>();
		Path home = directory(environment, platform.homeVariable());
		Path claudeDirectory = directory(environment, CLAUDE_CONFIG_VARIABLE);
		if (claudeDirectory != null)
		{
			addAll(files, claudeDirectory, CLAUDE_FILES);
			files.add(claudeDirectory.resolve(CLAUDE_STATE));
			files.add(claudeDirectory.resolve(CLAUDE_BACKUPS));
		}
		Path loginStore = directory(environment, "CLAUDE_SECURESTORAGE_CONFIG_DIR");
		if (loginStore != null)
			files.add(loginStore.resolve(CLAUDE_LOGIN));
		Path codexHome = directory(environment, CODEX_HOME_VARIABLE);
		if (codexHome != null)
			addAll(files, codexHome, CODEX_FILES);
		if (home != null)
		{
			addAll(files, home.resolve(CLAUDE_FOLDER), CLAUDE_FILES);
			files.add(home.resolve(CLAUDE_STATE));
			files.add(home.resolve(CLAUDE_FOLDER).resolve(CLAUDE_BACKUPS));
			addAll(files, home.resolve(CODEX_FOLDER), CODEX_FILES);
		}
		return List.copyOf(files);
	}

	/**
	 * Returns the files that can hold a login of either harness in a source home, whatever each file holds and whether or
	 * not it exists: the files that {@link #harnessFiles(Map, Platform)} names for a home that the launch names, or for
	 * the runner's environment when it names none, together with {@value #CLAUDE_CREDENTIAL_FILE} of the source home and,
	 * both in the source home's {@code .claude} and {@code .codex} and in the harness folders that the launch reads,
	 * Claude Code's {@code .claude.json} and the file in which Codex keeps a keyring login. A runner gives its session's
	 * project no copy of them and denies the session those that exist: a project that holds the source home would
	 * otherwise give a session of one harness the login of the other.
	 *
	 * @param source      the source home of the launch
	 * @param environment the runner's environment, whose harness folder variables move the folders of a home that the
	 *                    launch does not name
	 * @param platform    the platform whose home variable names the home directory
	 * @return the files, each once, absolute and normalized
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static List<Path> sourceHomeLoginFiles(SourceHome source, Map<String, String> environment,
		Platform platform)
	{
		requireThat(source, "source").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(platform, "platform").isNotNull();
		Map<String, String> folders = environment;
		if (source.named())
			folders = homeEnvironment(source.directory(), platform);
		Set<Path> files = new LinkedHashSet<>(harnessFiles(folders, platform));
		files.add(source.directory().resolve(CLAUDE_CREDENTIAL_FILE));
		Path claudeDirectory = source.folder(CLAUDE_FOLDER, CLAUDE_CONFIG_VARIABLE, environment);
		files.add(source.directory().resolve(CLAUDE_FOLDER).resolve(CLAUDE_STATE));
		files.add(claudeDirectory.resolve(CLAUDE_STATE));
		Path codexHome = source.folder(CODEX_FOLDER, CODEX_HOME_VARIABLE, environment);
		files.add(source.directory().resolve(CODEX_FOLDER).resolve(WindowsCredentials.AGE_FILE));
		files.add(codexHome.resolve(WindowsCredentials.AGE_FILE));
		return List.copyOf(files);
	}

	/**
	 * Returns the files that a launch treats as login files when its session's login comes from another folder than the
	 * runner's own: those of that folder, and those of the runner's own home and harness folders, as
	 * {@link #sourceHomeLoginFiles} names them for a launch that names no home. A project that holds the runner's home or
	 * one of those folders would otherwise give the session the runner's own login.
	 *
	 * @param folderFiles the files of the source home or the harness home of the launch that can hold a login
	 * @param environment the runner's environment, which names the runner's home and harness folders
	 * @param platform    the platform whose home variable names the home directory
	 * @return the files of {@code folderFiles}, then the runner's own, each once
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static List<Path> withRunnerLoginFiles(List<Path> folderFiles, Map<String, String> environment,
		Platform platform)
	{
		requireThat(folderFiles, "folderFiles").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(platform, "platform").isNotNull();
		Set<Path> files = new LinkedHashSet<>(folderFiles);
		Path home = directory(environment, platform.homeVariable());
		if (home == null)
			files.addAll(harnessFiles(environment, platform));
		else
			files.addAll(sourceHomeLoginFiles(new SourceHome(home, false), environment, platform));
		return List.copyOf(files);
	}

	/**
	 * Adds files of a directory.
	 *
	 * @param files     the files
	 * @param directory the directory
	 * @param names     the names of the files in the directory
	 */
	private static void addAll(Set<Path> files, Path directory, List<String> names)
	{
		assert files != null;
		assert directory != null;
		assert names != null;
		for (String name : names)
			files.add(directory.resolve(name));
	}

	/**
	 * Returns the directory that a variable names.
	 *
	 * @param environment the environment
	 * @param variable    the variable
	 * @return the absolute, normalized directory, or {@code null} if the variable is unset or blank
	 */
	private static Path directory(Map<String, String> environment, String variable)
	{
		assert environment != null;
		assert variable != null;
		String value = environment.get(variable);
		if (value == null || value.isBlank())
			return null;
		return Path.of(value.strip()).toAbsolutePath().normalize();
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private SessionCommandLimits()
	{
	}
}
