package com.holdmyspot.cat.claude.installer;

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

/**
 * What CAT knows of Claude Code's sandbox, its settings and its answers to the installer, each with the range of
 * releases that it applies to.
 * <p>
 * A limit of a range is observed unless a release is known to have made the change: it is then only the oldest scanned
 * or observed release that shows it.
 */
public final class ClaudeReleaseFacts
{
	/**
	 * The name of the harness that the facts describe, as the user knows it.
	 */
	public static final String HARNESS = "Claude Code";
	private static final VersionLimit SINCE_318 = VersionLimit.observed("2.1.318");
	private static final VersionLimit SINCE_337 = VersionLimit.observed("2.1.337");
	/**
	 * The releases whose bundled program was read to record the facts.
	 */
	public static final ScannedReleases SCANNED = new ScannedReleases(HARNESS,
		List.of(SINCE_318.release(), SINCE_337.release()));
	/**
	 * Where Claude Code finds its settings, and how it ranks them.
	 */
	public static final List<HarnessFact<SettingsLayout>> SETTINGS_LAYOUTS = List.of(HarnessFact.since(HARNESS,
		new SettingsLayout(Path.of("/etc/claude-code"), Path.of("/Library/Application Support/ClaudeCode"),
			Path.of("C:\\Program Files\\ClaudeCode"), Path.of("/mnt/c/Program Files/ClaudeCode"),
			"managed-settings.json", "managed-settings.d",
			List.of("/Library/Managed Preferences/%s/com.anthropic.claudecode.plist",
				"/Library/Managed Preferences/com.anthropic.claudecode.plist"),
			"remote-settings.json", ".claude/settings.local.json", ".claude/settings.json", "settings.json",
			List.of("managed", "flag", "local", "project", "user"), "wslInheritsWindowsSettings"),
		SINCE_318));
	/**
	 * The folders that the sandbox lets commands write without any setting, other than the working directories.
	 */
	public static final List<HarnessFact<Path>> BUILT_IN_WRITES = facts(SINCE_318, List.of(
		Path.of("/tmp/claude").toAbsolutePath(), Path.of("/private/tmp/claude").toAbsolutePath()));
	/**
	 * The folders inside the user's home folder that the sandbox lets commands write without any setting, unless a
	 * setting keeps commands from reading them and no setting lets them read them again.
	 */
	public static final List<HarnessFact<String>> BUILT_IN_HOME_WRITES = facts(SINCE_337,
		List.of(".npm/_logs", ".claude/debug"));
	/**
	 * The paths that the sandbox keeps commands from writing inside a folder that commands may write, the working
	 * folder included.
	 */
	public static final List<HarnessFact<String>> FOLDER_WRITE_DENIALS = concatenate(
		List.of(HarnessFact.between(HARNESS, ".claude", SINCE_318, SINCE_337)),
		facts(SINCE_337, List.of(".claude/launch.json", ".claude/workflows", ".claude/routines",
			".claude/output-styles", ".claude/scheduled_tasks.json", ".claude/loop.md", ".mcp.json", ".claude/skills",
			".claude/commands", ".claude/agents", ".claude/hooks", ".claude/settings.json",
			".claude/settings.local.json")));
	/**
	 * The paths of a Git repository that the sandbox keeps commands from writing.
	 */
	public static final List<HarnessFact<String>> GIT_WRITE_DENIALS = facts(SINCE_318,
		List.of(".git/hooks", ".git/config"));
	/**
	 * The paths inside Claude Code's configuration folder that the sandbox keeps commands from writing whatever the
	 * settings say, where the empty path is the whole folder.
	 */
	public static final List<HarnessFact<String>> CONFIGURATION_WRITE_DENIALS = concatenate(
		List.of(HarnessFact.between(HARNESS, "", SINCE_318, SINCE_337)),
		facts(SINCE_337, List.of("local", "jobs", "seed-admin", "daemon", "shell-snapshots", "session-env", "plugins",
			"hooks", "skills", "workflows", "commands", "agents", "routines", "rules", "output-styles",
			"scheduled_tasks.json", "launch.json", "CLAUDE.md", "projects", "daemon.json", "policy-limits.json",
			"backups", "loop.md", "cowork_plugins", "sessions", "mcp-skill-archives", "mcp-discovery-cache", "shares",
			"remote-settings-helper-consent", "remote-settings-consent.json", "remote-settings.json", "state")));
	/**
	 * How the sandbox of a release treats a session, beyond the paths that it allows and denies.
	 */
	public static final List<HarnessFact<SandboxBehavior>> SANDBOX_BEHAVIORS = List.of(
		HarnessFact.since(HARNESS, SandboxBehavior.ANCESTOR_PROTECTION, SINCE_337),
		HarnessFact.since(HARNESS, SandboxBehavior.LINKED_WORK_TREE_PROTECTION, SINCE_337),
		HarnessFact.since(HARNESS, SandboxBehavior.ENABLED_PLATFORMS, SINCE_337),
		HarnessFact.since(HARNESS, SandboxBehavior.USER_ENABLE_OUTRANKS_PROJECT, SINCE_337),
		HarnessFact.since(HARNESS, SandboxBehavior.NATIVE_WINDOWS, SINCE_337),
		HarnessFact.since(HARNESS, SandboxBehavior.FALLBACK_TEMPORARY_DIRECTORY, SINCE_337),
		HarnessFact.since(HARNESS, SandboxBehavior.NON_OBJECT_SANDBOX_KEEPS_LOCKS, SINCE_337),
		HarnessFact.since(HARNESS, SandboxBehavior.SUBSTITUTED_SOURCE_RANKS_BESIDE, SINCE_337),
		HarnessFact.between(HARNESS, SandboxBehavior.PROJECT_DISABLE_SKIPPED, SINCE_318, SINCE_337));
	/**
	 * The text of Claude Code's answer to {@code plugin uninstall cat@cat} when CAT is not installed. Its other answers
	 * that name CAT without finding it do not say that CAT is absent.
	 */
	public static final List<HarnessFact<String>> PLUGIN_ABSENCE_ANSWERS = List.of(
		HarnessFact.between(HARNESS, "Plugin \"cat@cat\" not found", SINCE_318, SINCE_337),
		HarnessFact.since(HARNESS, "Plugin \"cat@cat\" not found in installed plugins", SINCE_337));
	/**
	 * The text of Claude Code's answer to {@code plugin marketplace remove cat} when the marketplace is not added.
	 */
	public static final List<HarnessFact<String>> MARKETPLACE_ABSENCE_ANSWERS = List.of(
		HarnessFact.since(HARNESS, "Marketplace 'cat' not found", SINCE_318));

	/**
	 * Prevents instantiation.
	 */
	private ClaudeReleaseFacts()
	{
	}

	/**
	 * Returns the facts to read a session by.
	 *
	 * @param running the release of the Claude Code that runs the session, or {@code null} if it is not known
	 * @return the selection
	 */
	public static FactSelection select(HarnessRelease running)
	{
		return new FactSelection(SCANNED, Optional.ofNullable(running));
	}

	/**
	 * Returns where Claude Code finds its settings.
	 *
	 * @param selection the facts to read a session by
	 * @return the layout
	 * @throws NullPointerException if {@code selection} is null
	 */
	public static SettingsLayout layout(FactSelection selection)
	{
		requireThat(selection, "selection").isNotNull();
		return selection.values(SETTINGS_LAYOUTS).getLast();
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
	 * Returns the facts of two lists.
	 *
	 * @param <T>    the type of the values
	 * @param first  the facts that come first
	 * @param second the facts that follow them
	 * @return the facts of both lists, in order
	 */
	private static <T> List<HarnessFact<T>> concatenate(List<HarnessFact<T>> first, List<HarnessFact<T>> second)
	{
		List<HarnessFact<T>> facts = new ArrayList<>(first);
		facts.addAll(second);
		return List.copyOf(facts);
	}

	/**
	 * A way in which the sandbox of a release treats a session.
	 */
	public enum SandboxBehavior
	{
		/**
		 * It keeps commands from writing protected paths in the ancestors of the working folder and of the user's home
		 * folder, not only in the folders that commands may write.
		 */
		ANCESTOR_PROTECTION,
		/**
		 * In a linked Git work tree, it lets commands write the shared Git folder, apart from its hooks and
		 * configuration.
		 */
		LINKED_WORK_TREE_PROTECTION,
		/**
		 * It runs only on the platforms that the managed {@code sandbox.enabledPlatforms} lists.
		 */
		ENABLED_PLATFORMS,
		/**
		 * The user's {@code sandbox.enabled} of {@code true} outranks the local and project settings while the managed
		 * settings or {@code --settings} forbid unsandboxed commands and neither sets {@code sandbox.enabled}.
		 */
		USER_ENABLE_OUTRANKS_PROJECT,
		/**
		 * While the managed settings or {@code --settings} forbid unsandboxed commands, a project's
		 * {@code sandbox.enabled} of {@code false} does not turn off a sandbox that the managed settings,
		 * {@code --settings} or the user's settings turn on.
		 */
		PROJECT_DISABLE_SKIPPED,
		/**
		 * It runs on native Windows.
		 */
		NATIVE_WINDOWS,
		/**
		 * It gives commands the temporary folder that {@code CLAUDE_TMPDIR} names.
		 */
		FALLBACK_TEMPORARY_DIRECTORY,
		/**
		 * A managed {@code sandbox} or {@code sandbox.filesystem} that is not an object keeps its locks at their
		 * restrictive values, apart from {@code sandbox.enabled}, instead of being dropped.
		 */
		NON_OBJECT_SANDBOX_KEEPS_LOCKS,
		/**
		 * A managed property list whose settings may be only the restrictive values put in place of values that it
		 * could not read binds beside the next managed source instead of in its place.
		 */
		SUBSTITUTED_SOURCE_RANKS_BESIDE
	}

	/**
	 * Where Claude Code finds its settings, and how it ranks them.
	 *
	 * @param linuxManagedDirectory      the folder of the managed settings on Linux
	 * @param macosManagedDirectory      the folder of the managed settings on macOS
	 * @param windowsManagedDirectory    the folder of the managed settings on native Windows
	 * @param wslWindowsManagedDirectory the folder of the Windows managed settings, which Claude Code also reads on WSL
	 * @param managedFile                the managed settings file, inside a managed settings folder
	 * @param managedDropIns             the folder of managed settings drop-in files, inside a managed settings folder
	 * @param macosManagedPreferences    the macOS managed preferences that may hold managed settings, as {@code %s} for
	 *                                   the user's name, in the order that Claude Code reads them
	 * @param remoteSettings             the copy of the settings that the user's organization manages from its server,
	 *                                   inside Claude Code's configuration folder
	 * @param localSettings              the local settings file, inside the project folder
	 * @param projectSettings            the shared settings file, inside the project folder
	 * @param userSettings               the user's settings file, inside Claude Code's configuration folder
	 * @param scopesHighestFirst         the scopes of the settings, from the one that decides first: {@code managed},
	 *                                   {@code flag} (the command line), {@code local}, {@code project} and
	 *                                   {@code user}
	 * @param wslInheritsKey             the settings key that makes Claude Code on WSL apply the Windows policy chain,
	 *                                   including registry policies that CAT cannot read
	 */
	public record SettingsLayout(Path linuxManagedDirectory, Path macosManagedDirectory, Path windowsManagedDirectory,
		Path wslWindowsManagedDirectory, String managedFile, String managedDropIns, List<String> macosManagedPreferences,
		String remoteSettings, String localSettings, String projectSettings, String userSettings,
		List<String> scopesHighestFirst, String wslInheritsKey)
	{
		/**
		 * Creates a layout.
		 *
		 * @param linuxManagedDirectory      the folder of the managed settings on Linux
		 * @param macosManagedDirectory      the folder of the managed settings on macOS
		 * @param windowsManagedDirectory    the folder of the managed settings on native Windows
		 * @param wslWindowsManagedDirectory the folder of the Windows managed settings that WSL also reads
		 * @param managedFile                the managed settings file
		 * @param managedDropIns             the folder of managed settings drop-in files
		 * @param macosManagedPreferences    the macOS managed preferences, in reading order
		 * @param remoteSettings             the copy of the settings managed from the organization's server
		 * @param localSettings              the local settings file, inside the project folder
		 * @param projectSettings            the shared settings file, inside the project folder
		 * @param userSettings               the user's settings file
		 * @param scopesHighestFirst         the scopes of the settings, from the one that decides first
		 * @param wslInheritsKey             the key that applies the Windows policy chain on WSL
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if a name is blank or a list is empty
		 */
		public SettingsLayout
		{
			requireThat(linuxManagedDirectory, "linuxManagedDirectory").isNotNull();
			requireThat(macosManagedDirectory, "macosManagedDirectory").isNotNull();
			requireThat(windowsManagedDirectory, "windowsManagedDirectory").isNotNull();
			requireThat(wslWindowsManagedDirectory, "wslWindowsManagedDirectory").isNotNull();
			requireThat(managedFile, "managedFile").isNotBlank();
			requireThat(managedDropIns, "managedDropIns").isNotBlank();
			requireThat(macosManagedPreferences, "macosManagedPreferences").isNotEmpty();
			requireThat(remoteSettings, "remoteSettings").isNotBlank();
			requireThat(localSettings, "localSettings").isNotBlank();
			requireThat(projectSettings, "projectSettings").isNotBlank();
			requireThat(userSettings, "userSettings").isNotBlank();
			requireThat(scopesHighestFirst, "scopesHighestFirst").isNotEmpty();
			requireThat(wslInheritsKey, "wslInheritsKey").isNotBlank();
			macosManagedPreferences = List.copyOf(macosManagedPreferences);
			scopesHighestFirst = List.copyOf(scopesHighestFirst);
		}
	}
}
