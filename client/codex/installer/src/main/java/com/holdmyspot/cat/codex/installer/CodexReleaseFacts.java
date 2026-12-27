package com.holdmyspot.cat.codex.installer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.facts.FactSelection;
import com.holdmyspot.cat.common.facts.HarnessFact;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import com.holdmyspot.cat.common.facts.ScannedReleases;
import com.holdmyspot.cat.common.facts.VersionLimit;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What CAT knows of Codex's sandbox, its configuration and its answers to the installer, each with the range of
 * releases that it applies to.
 * <p>
 * A limit of a range is observed unless a release is known to have made the change: it is then only the oldest scanned
 * or observed release that shows it.
 */
public final class CodexReleaseFacts
{
	/**
	 * The name of the harness that the facts describe, as the user knows it.
	 */
	public static final String HARNESS = "Codex";
	/**
	 * What precedes the release number in the line that {@code codex --version} prints.
	 */
	public static final String VERSION_PREFIX = "codex-cli ";
	private static final VersionLimit SINCE_160 = VersionLimit.observed("0.160.0");
	/**
	 * The releases whose behavior was read to record the facts.
	 */
	public static final ScannedReleases SCANNED = new ScannedReleases(HARNESS, List.of(SINCE_160.release()));
	/**
	 * Where Codex finds its configuration, and how it ranks the layers of it.
	 */
	public static final List<HarnessFact<ConfigurationLayout>> CONFIGURATION_LAYOUTS = List.of(HarnessFact.since(
		HARNESS, new ConfigurationLayout("config.toml", ".config.toml", Path.of(".codex/config.toml"),
			List.of(ConfigurationScope.SYSTEM, ConfigurationScope.USER, ConfigurationScope.PROFILE,
				ConfigurationScope.PROJECT, ConfigurationScope.COMMAND_LINE, ConfigurationScope.MANAGED)),
		SINCE_160));
	/**
	 * The folders that the built-in workspace-write sandbox lets commands write without a setting that names them.
	 */
	public static final List<HarnessFact<WorkspaceWrite>> WORKSPACE_WRITES = facts(SINCE_160,
		List.of(WorkspaceWrite.WORKSPACE_ROOTS, WorkspaceWrite.SLASH_TMP, WorkspaceWrite.TMPDIR));
	/**
	 * The names of the folders that the sandbox keeps commands from writing inside a folder that commands may write.
	 */
	public static final List<HarnessFact<String>> FOLDER_WRITE_DENIALS = facts(SINCE_160,
		List.of(".git", ".codex", ".agents", ".aws"));
	/**
	 * What Codex's answer to {@code plugin remove} or {@code plugin marketplace remove} holds when what the command
	 * removes is not registered.
	 */
	public static final List<HarnessFact<Pattern>> ABSENCE_ANSWERS = List.of(HarnessFact.since(HARNESS,
		Pattern.compile("(?i)\\bnot (installed|configured|found)\\b"), SINCE_160));

	/**
	 * Prevents instantiation.
	 */
	private CodexReleaseFacts()
	{
	}

	/**
	 * Returns the release that the line that {@code codex --version} prints names.
	 *
	 * @param versionLine the line, such as {@code codex-cli 1.2.3}
	 * @return the release, or empty if the line does not name one
	 * @throws NullPointerException if {@code versionLine} is null
	 */
	public static Optional<HarnessRelease> release(String versionLine)
	{
		requireThat(versionLine, "versionLine").isNotNull();
		if (!versionLine.startsWith(VERSION_PREFIX))
			return Optional.empty();
		return HarnessRelease.parse(versionLine.substring(VERSION_PREFIX.length()));
	}

	/**
	 * Returns the facts to read a session by.
	 *
	 * @param running the release of the Codex that runs the session, or {@code null} if it is not known
	 * @return the selection
	 */
	public static FactSelection select(HarnessRelease running)
	{
		return new FactSelection(SCANNED, Optional.ofNullable(running));
	}

	/**
	 * Returns where Codex finds its configuration.
	 *
	 * @param selection the facts to read a session by
	 * @return the layout
	 * @throws NullPointerException if {@code selection} is null
	 */
	public static ConfigurationLayout layout(FactSelection selection)
	{
		requireThat(selection, "selection").isNotNull();
		return selection.values(CONFIGURATION_LAYOUTS).getLast();
	}

	/**
	 * Returns one fact for each value, each applying from the same release on.
	 *
	 * @param <T>    the type of the values
	 * @param from   the oldest release that the values apply to
	 * @param values the values
	 * @return the facts in the order of the values
	 */
	private static <T> List<HarnessFact<T>> facts(VersionLimit from, List<T> values)
	{
		List<HarnessFact<T>> facts = new ArrayList<>();
		for (T value : values)
			facts.add(HarnessFact.since(HARNESS, value, from));
		return List.copyOf(facts);
	}

	/**
	 * A layer of Codex's configuration.
	 */
	public enum ConfigurationScope
	{
		/**
		 * The machine's configuration file.
		 */
		SYSTEM,
		/**
		 * The user's configuration file.
		 */
		USER,
		/**
		 * The file of the configuration profile that {@code -p} selects.
		 */
		PROFILE,
		/**
		 * The configuration files of the trusted project folders.
		 */
		PROJECT,
		/**
		 * The {@code -c} overrides of the command line.
		 */
		COMMAND_LINE,
		/**
		 * The machine's managed configuration file.
		 */
		MANAGED
	}

	/**
	 * A folder that a sandbox lets commands write without a setting that names it.
	 */
	public enum WorkspaceWrite
	{
		/**
		 * The session's working folder and the folders that {@code --add-dir} adds.
		 */
		WORKSPACE_ROOTS(":workspace_roots"),
		/**
		 * {@code /tmp}.
		 */
		SLASH_TMP(":slash_tmp"),
		/**
		 * The folder that {@code TMPDIR} names.
		 */
		TMPDIR(":tmpdir");

		private final String specialPath;

		/**
		 * Creates a folder.
		 *
		 * @param specialPath the name that a permissions profile gives the folder
		 */
		WorkspaceWrite(String specialPath)
		{
			this.specialPath = specialPath;
		}

		/**
		 * Returns the name that a permissions profile gives the folder.
		 *
		 * @return the name
		 */
		public String specialPath()
		{
			return specialPath;
		}
	}

	/**
	 * Where Codex finds its configuration, and how it ranks the layers of it.
	 *
	 * @param userConfiguration    the user's configuration file, inside Codex's home
	 * @param profileSuffix        what follows a configuration profile's name in the name of its file, inside Codex's
	 *                             home
	 * @param projectConfiguration the configuration file, relative to a project folder
	 * @param scopesLowestFirst    the layers, from the one that every other layer overrides
	 */
	public record ConfigurationLayout(String userConfiguration, String profileSuffix, Path projectConfiguration,
		List<ConfigurationScope> scopesLowestFirst)
	{
		/**
		 * Creates a layout.
		 *
		 * @param userConfiguration    the user's configuration file
		 * @param profileSuffix        what follows a profile's name in the name of its file
		 * @param projectConfiguration the configuration file, relative to a project folder
		 * @param scopesLowestFirst    the layers, from the one that every other layer overrides
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if a name is blank or the list is empty
		 */
		public ConfigurationLayout
		{
			requireThat(userConfiguration, "userConfiguration").isNotBlank();
			requireThat(profileSuffix, "profileSuffix").isNotBlank();
			requireThat(projectConfiguration, "projectConfiguration").isNotNull();
			requireThat(scopesLowestFirst, "scopesLowestFirst").isNotEmpty();
			scopesLowestFirst = List.copyOf(scopesLowestFirst);
		}
	}
}
