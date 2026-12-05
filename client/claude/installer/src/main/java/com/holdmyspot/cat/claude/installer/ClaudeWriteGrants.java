package com.holdmyspot.cat.claude.installer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PropertyList;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.WriteGrant;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads where Claude Code's sandbox lets commands write, or may let them write, from the settings that apply to a
 * session.
 * <p>
 * The reading overestimates. A grant that the settings give in a form that CAT interprets for certain is a certain
 * grant. A grant that CAT cannot interpret for certain, or whose settings may not apply to the session, is a possible
 * grant. A denial counts only when CAT is certain of it. What CAT cannot read is listed as a problem.
 * <p>
 * A session whose settings never enable the sandbox has no grant to report, not even for its project folder: the
 * missing sandbox already lets commands write anywhere. Settings that disagree on whether the sandbox is enabled leave
 * it possibly on, so their grants are possible.
 * <p>
 * The reading follows Claude Code 2.1.337. The settings of the highest scope that sets a value decide it, in the order
 * managed, command line, local, project, user. A path that starts with {@code //} is the absolute path after the first
 * slash, and a path that starts with {@code ~/} is below the user's home folder. Any other path, including one that
 * starts with {@code ~user} or holds {@code $VAR}, is literal text: a relative path. A relative path of the sandbox's
 * file settings is relative to the user's configuration folder for the user's settings, to the file's folder for a
 * settings file of the command line, and to the working folder for every other scope. Only {@code *}, {@code ?},
 * {@code [} and {@code ]} make a path a pattern. On Linux and WSL the sandbox drops a pattern, and on macOS and Windows
 * it matches what the pattern spells. On Windows a path of the sandbox's file settings that starts with {@code ~\},
 * {@code %USERPROFILE%}, {@code %APPDATA%} or {@code %LOCALAPPDATA%}, and holds neither {@code %HOMEDRIVE%} nor
 * {@code %HOMEPATH%}, names the folder that those forms stand for. CAT takes {@code %APPDATA%} and
 * {@code %LOCALAPPDATA%} as the folders in the user's home folder that Claude Code uses when the variables name no
 * absolute folder, so a path that holds them names a possible folder.
 * <p>
 * The managed settings come from up to three sources: the settings that the organization manages from its server, the
 * settings of the macOS managed property list, and the managed settings file with its drop-ins, in that order of
 * rank. Unless the highest of them sets {@code managedSourcesBehavior} to {@code merge}, it alone supplies the managed
 * settings, apart from the {@code allowManaged...Only} restrictions, which bind whichever source sets them. Claude
 * Code reads the property list of the user before the one of the device and stops at the first one that it can
 * read, so a list that it can read decides even when it holds no settings. A source whose settings are only the
 * restrictive values that Claude Code puts in place of values that it cannot read binds beside the next source
 * instead of in its place.
 * <p>
 * A setting of the wrong type is read as Claude Code reads it, which {@link ClaudeSettingsDocument} describes. Claude
 * Code takes such a settings file out of effect, apart from a managed one, so that no layer holds its settings, and
 * the reading has no value of the wrong type to guess at.
 */
public final class ClaudeWriteGrants
{
	/**
	 * The folder of the managed settings on Linux.
	 */
	public static final Path LINUX_MANAGED_DIRECTORY = Path.of("/etc/claude-code");
	/**
	 * The folder of the managed settings on macOS.
	 */
	public static final Path MACOS_MANAGED_DIRECTORY = Path.of("/Library/Application Support/ClaudeCode");
	/**
	 * The folder of the managed settings on native Windows.
	 */
	public static final Path WINDOWS_MANAGED_DIRECTORY = Path.of("C:\\Program Files\\ClaudeCode");
	/**
	 * The folder of the Windows managed settings, which Claude Code also reads on WSL.
	 */
	public static final Path WSL_WINDOWS_MANAGED_DIRECTORY = Path.of("/mnt/c/Program Files/ClaudeCode");
	/**
	 * The managed settings file, inside a managed settings folder.
	 */
	public static final String MANAGED_FILE = "managed-settings.json";
	/**
	 * The folder of managed settings drop-in files, inside a managed settings folder.
	 */
	public static final String MANAGED_DROP_INS = "managed-settings.d";
	/**
	 * The macOS managed preferences that may hold managed settings, as {@code %s} for the user's name, in the order
	 * that Claude Code reads them.
	 */
	public static final List<String> MACOS_MANAGED_PREFERENCES = List.of(
		"/Library/Managed Preferences/%s/com.anthropic.claudecode.plist",
		"/Library/Managed Preferences/com.anthropic.claudecode.plist");
	/**
	 * The copy of the settings that the user's organization manages from its server, inside Claude Code's
	 * configuration folder.
	 */
	public static final String REMOTE_SETTINGS = "remote-settings.json";
	/**
	 * The folders that the sandbox lets commands write without any setting, other than the working directories.
	 */
	public static final List<Path> BUILT_IN_WRITES = List.of(Path.of("/tmp/claude").toAbsolutePath(),
		Path.of("/private/tmp/claude").toAbsolutePath());
	/**
	 * The folders inside the user's home folder that the sandbox lets commands write without any setting, unless a
	 * setting keeps commands from reading them and no setting lets them read them again.
	 */
	public static final List<String> BUILT_IN_HOME_WRITES = List.of(".npm/_logs", ".claude/debug");
	/**
	 * The paths that the sandbox keeps commands from writing inside the working folder, inside its ancestors up to
	 * the user's home folder and inside each folder that commands may write.
	 */
	public static final List<String> FOLDER_WRITE_DENIALS = List.of(".claude/launch.json", ".claude/workflows",
		".claude/routines", ".claude/output-styles", ".claude/scheduled_tasks.json", ".claude/loop.md", ".mcp.json",
		".claude/skills", ".claude/commands", ".claude/agents", ".claude/hooks", ".claude/settings.json",
		".claude/settings.local.json");
	/**
	 * The paths of a Git repository that the sandbox keeps commands from writing.
	 */
	public static final List<String> GIT_WRITE_DENIALS = List.of(".git/hooks", ".git/config");
	/**
	 * The paths inside Claude Code's configuration folder that the sandbox keeps commands from writing whatever the
	 * settings say.
	 */
	public static final List<String> CONFIGURATION_WRITE_DENIALS = List.of("local", "jobs", "seed-admin", "daemon",
		"shell-snapshots", "session-env", "plugins", "hooks", "skills", "workflows", "commands", "agents", "routines",
		"rules", "output-styles", "scheduled_tasks.json", "launch.json", "CLAUDE.md", "projects", "daemon.json",
		"policy-limits.json", "backups", "loop.md", "cowork_plugins", "sessions", "mcp-skill-archives",
		"mcp-discovery-cache", "shares", "remote-settings-helper-consent", "remote-settings-consent.json",
		"remote-settings.json", "state");
	/**
	 * The environment variable that names the temporary folder that Claude Code gives commands, which the sandbox
	 * lets them write.
	 */
	public static final String TEMPORARY_DIRECTORY_VARIABLE = "CLAUDE_CODE_TMPDIR";
	/**
	 * The environment variable that Claude Code sets for sandboxed commands, unless it is already set, to the
	 * temporary folder that it gives them: {@code claude-<uid>} inside the folder that
	 * {@value #TEMPORARY_DIRECTORY_VARIABLE} names or else the system's temporary folder, or {@code claude-<uid>}
	 * inside the system's temporary folder when that path is longer than 44 bytes. The sandbox lets commands write
	 * that folder.
	 */
	public static final String FALLBACK_TEMPORARY_DIRECTORY_VARIABLE = "CLAUDE_TMPDIR";
	/**
	 * The settings key that makes Claude Code on WSL apply the Windows policy chain, including registry policies that
	 * CAT cannot read.
	 */
	public static final String WSL_INHERITS_WINDOWS_SETTINGS = "wslInheritsWindowsSettings";
	private static final JsonMapper MAPPER = JsonMapper.builder().build();
	/**
	 * The keys of a managed property list that say how Claude Code reads the settings and are not settings themselves.
	 */
	private static final Set<String> META_SETTINGS = Set.of("managedSourcesBehavior", "wslInheritsWindowsSettings");
	private static final List<Scope> SCOPES_HIGHEST_FIRST = List.of(Scope.MANAGED, Scope.FLAG, Scope.LOCAL, Scope.PROJECT,
		Scope.USER);
	private static final Pattern RULE = Pattern.compile("([A-Za-z][A-Za-z0-9_]*)(?:\\((.*)\\))?");
	private static final String GLOB_CHARACTERS = "*?[]";
	private static final Pattern WINDOWS_ABSOLUTE = Pattern.compile("^(?:[A-Za-z]:[\\\\/]|\\\\\\\\[^\\\\])");
	private static final Pattern RULE_DRIVE = Pattern.compile("^/([A-Za-z])(/.*)?$");
	/**
	 * The start of a path that Claude Code on Windows expands with the user's folders, after any white space.
	 */
	private static final Pattern WINDOWS_HOME_FORM = Pattern.compile(
		"^\\s*(?:~\\\\|%(?:USERPROFILE|APPDATA|LOCALAPPDATA)%)", Pattern.CASE_INSENSITIVE);
	/**
	 * The variables whose presence anywhere in a path keeps Claude Code on Windows from expanding the user's folders
	 * in it.
	 */
	private static final Pattern WINDOWS_HOME_PARTS = Pattern.compile("%HOME(?:DRIVE|PATH)%",
		Pattern.CASE_INSENSITIVE);
	private static final Pattern APP_DATA = Pattern.compile("%APPDATA%", Pattern.CASE_INSENSITIVE);
	private static final Pattern LOCAL_APP_DATA = Pattern.compile("%LOCALAPPDATA%", Pattern.CASE_INSENSITIVE);
	private static final Pattern USER_PROFILE = Pattern.compile("%USERPROFILE%", Pattern.CASE_INSENSITIVE);
	private static final Pattern LEADING_HOME = Pattern.compile("^\\s*~\\\\");
	/**
	 * The characters that keep a user's name from naming a folder of its own: a slash or a control character.
	 */
	private static final Pattern NOT_A_FOLDER_NAME = Pattern.compile("[/\\x00-\\x1f\\x7f]");

	/**
	 * Prevents instantiation.
	 */
	private ClaudeWriteGrants()
	{
	}

	/**
	 * The options of the command line that start a session and that decide which settings apply to it, and what the
	 * environment that the session started with does to its sandbox.
	 *
	 * @param addDirectories   the values of {@code --add-dir}, in order
	 * @param settings         the value of {@code --settings}, which is JSON or the path of a settings file, or empty if
	 *                         the option is absent
	 * @param settingSources   the names of the scopes that {@code --setting-sources} lists ({@code user},
	 *                         {@code project} and {@code local}), or empty if the option is absent
	 * @param deniedTools      the permission rules that {@code --disallowedTools} lists, in order
	 * @param restricted       {@code true} if {@code --restricted} is present, which loads no user, project or local
	 *                         settings
	 * @param sandboxMayBeHeld {@code true} if the session started as a restart of Claude Code that may keep its
	 *                         sandbox on whatever the user, project and local settings say, or the operating system
	 *                         does not report whether it did
	 */
	public record Launch(List<String> addDirectories, Optional<String> settings, Optional<Set<String>> settingSources,
		List<String> deniedTools, boolean restricted, boolean sandboxMayBeHeld)
	{
		/**
		 * Creates the options.
		 *
		 * @param addDirectories   the values of {@code --add-dir}, in order
		 * @param settings         the value of {@code --settings}, or empty if the option is absent
		 * @param settingSources   the scopes that {@code --setting-sources} lists, or empty if the option is absent
		 * @param deniedTools      the permission rules that {@code --disallowedTools} lists, in order
		 * @param restricted       {@code true} if {@code --restricted} is present
		 * @param sandboxMayBeHeld {@code true} if the session started as a restart that may keep its sandbox on, or
		 *                         the operating system does not report whether it did
		 * @throws NullPointerException if any argument is null
		 */
		public Launch
		{
			addDirectories = List.copyOf(addDirectories);
			requireThat(settings, "settings").isNotNull();
			requireThat(settingSources, "settingSources").isNotNull();
			settingSources = settingSources.map(Set::copyOf);
			deniedTools = List.copyOf(deniedTools);
		}

		/**
		 * Creates the options of a session that did not start as a restart that may keep its sandbox on.
		 *
		 * @param addDirectories   the values of {@code --add-dir}, in order
		 * @param settings         the value of {@code --settings}, or empty if the option is absent
		 * @param settingSources   the scopes that {@code --setting-sources} lists, or empty if the option is absent
		 * @param deniedTools      the permission rules that {@code --disallowedTools} lists, in order
		 * @param restricted       {@code true} if {@code --restricted} is present
		 * @throws NullPointerException if any argument is null
		 */
		public Launch(List<String> addDirectories, Optional<String> settings, Optional<Set<String>> settingSources,
			List<String> deniedTools, boolean restricted)
		{
			this(addDirectories, settings, settingSources, deniedTools, restricted, false);
		}
	}

	/**
	 * What is known of the session.
	 *
	 * @param userHome                   the user's absolute home folder
	 * @param configurationDirectory     the absolute folder that holds the user's settings
	 * @param projectDirectories         the absolute project folders whose settings may apply: the session's project
	 *                                   folder alone when it is known, otherwise every folder that may be the project
	 * @param projectKnown               {@code true} if the first of {@code projectDirectories} is the session's
	 *                                   project folder
	 * @param temporaryDirectory         the temporary folder that Claude Code gives commands, if one is named
	 * @param fallbackTemporaryDirectory the folder that {@value #FALLBACK_TEMPORARY_DIRECTORY_VARIABLE} names, which
	 *                                   may be the temporary folder that the sandbox lets commands write, if one is
	 *                                   named
	 * @param managedDirectories         the folders that may hold managed settings
	 * @param managedPropertyLists       the macOS property lists that may hold managed settings, in the order that
	 *                                   Claude Code reads them
	 * @param launch                     the command line options, or empty if the command line is not known
	 * @param platform                   the platform that Claude Code runs on, which decides how its sandbox reads a
	 *                                   path that holds a pattern
	 */
	public record Session(Path userHome, Path configurationDirectory, List<Path> projectDirectories,
		boolean projectKnown, Optional<Path> temporaryDirectory, Optional<Path> fallbackTemporaryDirectory,
		List<Path> managedDirectories, List<Path> managedPropertyLists, Optional<Launch> launch, Platform platform)
	{
		/**
		 * Creates the description.
		 *
		 * @param userHome                   the user's absolute home folder
		 * @param configurationDirectory     the absolute folder that holds the user's settings
		 * @param projectDirectories         the absolute project folders whose settings may apply
		 * @param projectKnown               {@code true} if the first of {@code projectDirectories} is the session's
		 *                                   project folder
		 * @param temporaryDirectory         the temporary folder that Claude Code gives commands, if one is named
		 * @param fallbackTemporaryDirectory the folder that {@value #FALLBACK_TEMPORARY_DIRECTORY_VARIABLE} names, if
		 *                                   one is named
		 * @param managedDirectories         the folders that may hold managed settings
		 * @param managedPropertyLists       the macOS property lists that may hold managed settings, in the order that
		 *                                   Claude Code reads them
		 * @param launch                     the command line options, or empty if the command line is not known
		 * @param platform                   the platform that Claude Code runs on
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if a path is relative
		 */
		public Session
		{
			requireThat(userHome, "userHome").isAbsolute();
			requireThat(configurationDirectory, "configurationDirectory").isAbsolute();
			projectDirectories = List.copyOf(projectDirectories);
			requireThat(temporaryDirectory, "temporaryDirectory").isNotNull();
			requireThat(fallbackTemporaryDirectory, "fallbackTemporaryDirectory").isNotNull();
			managedDirectories = List.copyOf(managedDirectories);
			managedPropertyLists = List.copyOf(managedPropertyLists);
			requireThat(launch, "launch").isNotNull();
			requireThat(platform, "platform").isNotNull();
			for (Path project : projectDirectories)
				requireThat(project, "project").isAbsolute();
			temporaryDirectory.ifPresent(path -> requireThat(path, "temporaryDirectory").isAbsolute());
			fallbackTemporaryDirectory.ifPresent(path -> requireThat(path, "fallbackTemporaryDirectory").isAbsolute());
			for (Path directory : managedDirectories)
				requireThat(directory, "managedDirectory").isAbsolute();
			for (Path source : managedPropertyLists)
				requireThat(source, "managedPropertyList").isAbsolute();
		}
	}

	/**
	 * Returns the folders that may hold Claude Code's managed settings on a platform.
	 *
	 * @param platform the platform that Claude Code runs on
	 * @return the folders, leaving out those that are not absolute paths on this machine's filesystem
	 * @throws NullPointerException if {@code platform} is null
	 */
	public static List<Path> managedDirectories(Platform platform)
	{
		requireThat(platform, "platform").isNotNull();
		List<Path> directories;
		if (platform.isMacos())
			directories = List.of(MACOS_MANAGED_DIRECTORY);
		else if (platform.isWindows())
			directories = List.of(WINDOWS_MANAGED_DIRECTORY);
		else
			directories = List.of(LINUX_MANAGED_DIRECTORY, WSL_WINDOWS_MANAGED_DIRECTORY);
		return directories.stream().filter(Path::isAbsolute).toList();
	}

	/**
	 * Returns the property lists of a platform that may hold Claude Code's managed settings.
	 *
	 * @param platform the platform that Claude Code runs on
	 * @param userName the user's login name, which is blank if it is not known
	 * @return the lists in the order that Claude Code reads them: on macOS the list of the user, unless the user's
	 *         name is blank, {@code .} or {@code ..} or holds a slash or a control character, and then the list of the
	 *         device, and no list on any other platform
	 * @throws NullPointerException if any argument is null
	 */
	public static List<Path> managedPropertyLists(Platform platform, String userName)
	{
		requireThat(platform, "platform").isNotNull();
		requireThat(userName, "userName").isNotNull();
		if (!platform.isMacos())
			return List.of();
		List<Path> lists = new ArrayList<>();
		for (String preference : MACOS_MANAGED_PREFERENCES)
		{
			if (preference.contains("%s"))
			{
				if (isFolderName(userName))
					lists.add(Path.of(preference.formatted(userName)));
			}
			else
				lists.add(Path.of(preference));
		}
		return lists;
	}

	/**
	 * Returns whether a user's name names a folder of its own below the managed preferences.
	 *
	 * @param userName the user's login name
	 * @return {@code false} if the name is blank, {@code .} or {@code ..}, or holds a slash or a control character
	 */
	private static boolean isFolderName(String userName)
	{
		return !userName.isBlank() && !userName.equals(".") && !userName.equals("..") &&
			!NOT_A_FOLDER_NAME.matcher(userName).find();
	}

	/**
	 * Reads the sandbox's writes.
	 *
	 * @param session what is known of the session
	 * @return the grants, the certain denials and what could not be read
	 * @throws NullPointerException if {@code session} is null
	 */
	public static SandboxWrites read(Session session)
	{
		requireThat(session, "session").isNotNull();
		return new Reading(session).read();
	}

	/**
	 * Indicates whether the settings that may apply to a session may turn on Claude Code's sandbox. A settings file
	 * that CAT cannot read may turn it on, and so may a relaunch hold that the session started with. The sandbox stays
	 * off when a setting turns it on but the managed {@code sandbox.enabledPlatforms} leaves out the session's
	 * platform.
	 *
	 * @param session what is known of the session
	 * @return {@code true} if the sandbox may be on
	 * @throws NullPointerException if {@code session} is null
	 */
	public static boolean mayEnableSandbox(Session session)
	{
		requireThat(session, "session").isNotNull();
		return new Reading(session).mayEnableSandbox();
	}

	/**
	 * Returns the names by which the managed {@code sandbox.enabledPlatforms} may list a platform: Claude Code lets its
	 * sandbox run only on the platforms that the list names, and calls Linux in WSL {@code wsl}, which CAT does not
	 * tell from other Linux.
	 *
	 * @param platform the platform that Claude Code runs on
	 * @return {@code windows}, {@code macos}, or {@code linux} and {@code wsl}
	 * @throws NullPointerException if {@code platform} is null
	 */
	public static Set<String> enabledPlatformNames(Platform platform)
	{
		requireThat(platform, "platform").isNotNull();
		if (platform.isWindows())
			return Set.of("windows");
		if (platform.isMacos())
			return Set.of("macos");
		return Set.of("linux", "wsl");
	}

	/**
	 * The scope of a settings layer.
	 */
	private enum Scope
	{
		/**
		 * Settings that an administrator manages.
		 */
		MANAGED,
		/**
		 * Settings that the command line gives.
		 */
		FLAG,
		/**
		 * The project's local settings.
		 */
		LOCAL,
		/**
		 * The project's shared settings.
		 */
		PROJECT,
		/**
		 * The user's settings.
		 */
		USER
	}

	/**
	 * The syntax that a path of the settings uses.
	 */
	private enum Syntax
	{
		/**
		 * The syntax of the sandbox's file settings.
		 */
		SANDBOX,
		/**
		 * The syntax of {@code permissions.additionalDirectories}: the sandbox's syntax, without the Windows forms of
		 * the user's folders.
		 */
		DIRECTORY,
		/**
		 * The syntax of the specifier of a permission rule.
		 */
		RULE
	}

	/**
	 * A settings layer.
	 *
	 * @param scope    the scope of the settings
	 * @param source   the source as the user knows it
	 * @param settings the settings
	 * @param root     the folder that relative paths of the settings are relative to, or {@code null} if they are
	 *                 relative to the session's working folder
	 * @param certain  {@code true} if CAT is certain that the settings apply to the session
	 */
	private record Layer(Scope scope, String source, JsonNode settings, Path root, boolean certain)
	{
	}

	/**
	 * A folder that a settings path may name.
	 *
	 * @param path    the folder
	 * @param certain {@code true} if the settings name this folder and no other
	 */
	private record Named(Path path, boolean certain)
	{
	}

	/**
	 * The folders that a relative path may be relative to.
	 *
	 * @param folders the folders
	 * @param exact   {@code true} if the path is relative to this one folder and no other
	 */
	private record Bases(List<Path> folders, boolean exact)
	{
	}

	/**
	 * What the settings decide about a Boolean setting.
	 *
	 * @param mayBeTrue  {@code true} if the settings may set it to {@code true}
	 * @param mayBeFalse {@code true} if the settings may set it to {@code false} or leave it unset
	 * @param source     the first layer that may set it to {@code true}, or {@code null} if none does
	 */
	private record Decision(boolean mayBeTrue, boolean mayBeFalse, Layer source)
	{
	}

	/**
	 * One reading of a session's settings.
	 */
	private static final class Reading
	{
		private final Session session;
		private final boolean windows;
		private final Set<String> problems = new LinkedHashSet<>();
		private final List<Layer> layers = new ArrayList<>();
		/**
		 * The layers of the managed sources that Claude Code does not take its settings from, whose restrictions still
		 * bind.
		 */
		private final List<Layer> ignoredManaged = new ArrayList<>();
		/**
		 * The layer of the managed property list when Claude Code takes managed settings from it and ranks it first, or
		 * {@code null} if it does not.
		 */
		private Layer firstManaged;
		/**
		 * {@code true} if the settings of the managed property list may be only restrictive values that Claude Code put
		 * in place of values that it could not read.
		 */
		private boolean propertyListSubstituted;
		private final List<WriteGrant> grants = new ArrayList<>();
		private final List<Path> denials = new ArrayList<>();
		private boolean uncertainEverything;
		private boolean projectRestricted;
		private boolean managedRulesOnly;

		/**
		 * Creates a reading.
		 *
		 * @param session what is known of the session
		 */
		private Reading(Session session)
		{
			this.session = session;
			this.windows = session.userHome().getFileSystem().getSeparator().equals("\\");
		}

		/**
		 * Reads the settings.
		 *
		 * @return the grants, the certain denials and the problems
		 */
		private SandboxWrites read()
		{
			collectLayers();
			for (Layer layer : layers)
			{
				if (bool(layer, WSL_INHERITS_WINDOWS_SETTINGS).orElse(false))
				{
					problems.add(layer.source() + " sets " + WSL_INHERITS_WINDOWS_SETTINGS + ", which applies Windows " +
						"registry policies that CAT cannot read, so they may grant writes that CAT does not know");
				}
			}
			managedRulesOnly = anyTrue(Scope.MANAGED, "allowManagedPermissionRulesOnly") ||
				anyIgnoredTrue("allowManagedPermissionRulesOnly");
			projectRestricted = mayForbidUnsandboxed();
			Decision enabled = sandboxEnabled();
			// The sandbox does not run on a platform that the managed settings leave out
			if (!enabled.mayBeTrue() || !platformMayBeEnabled())
				return new SandboxWrites(List.of(), List.of(), List.copyOf(problems));
			uncertainEverything = enabled.mayBeFalse();
			addGrants();
			addDenials();
			return new SandboxWrites(distinct(grants), List.copyOf(new LinkedHashSet<>(denials)),
				List.copyOf(problems));
		}

		/**
		 * Indicates whether the settings may turn on the sandbox.
		 *
		 * @return {@code true} if a setting or a relaunch hold may turn it on and the managed settings may let it run
		 * 	on the session's platform, or a settings file cannot be read
		 */
		private boolean mayEnableSandbox()
		{
			collectLayers();
			projectRestricted = mayForbidUnsandboxed();
			return !problems.isEmpty() || sandboxEnabled().mayBeTrue() && platformMayBeEnabled();
		}

		/**
		 * Indicates whether the managed settings or {@code --settings} may forbid unsandboxed commands, which makes
		 * Claude Code ignore some project settings.
		 *
		 * @return {@code true} if they may
		 */
		private boolean mayForbidUnsandboxed()
		{
			return anyTrue(Scope.MANAGED, "sandbox", "network", "allowManagedDomainsOnly") ||
				anyIgnoredTrue("sandbox", "network", "allowManagedDomainsOnly") ||
				anyFalse(Scope.MANAGED, "sandbox", "allowUnsandboxedCommands") ||
				anyFalse(Scope.FLAG, "sandbox", "allowUnsandboxedCommands");
		}

		/**
		 * Indicates whether the managed settings or {@code --settings} surely forbid unsandboxed commands. Claude Code
		 * takes {@code sandbox.allowUnsandboxedCommands} from the managed settings, and from {@code --settings} only
		 * when the managed settings do not set it.
		 *
		 * @return {@code true} if they surely do
		 */
		private boolean surelyForbidsUnsandboxed()
		{
			boolean managedSets = false;
			boolean managedMayAllow = anyIgnoredTrue("sandbox", "allowUnsandboxedCommands");
			boolean managedForbids = false;
			for (Layer layer : layers)
			{
				if (layer.scope() != Scope.MANAGED)
					continue;
				if (layer.certain() && bool(layer, "sandbox", "network", "allowManagedDomainsOnly").orElse(false))
					return true;
				if (at(layer, "sandbox", "allowUnsandboxedCommands").isMissingNode())
					continue;
				managedSets = true;
				Optional<Boolean> allow = bool(layer, "sandbox", "allowUnsandboxedCommands");
				if (allow.orElse(true))
					managedMayAllow = true;
				else if (layer.certain())
					managedForbids = true;
			}
			if (managedSets)
				return managedForbids && !managedMayAllow;
			boolean flagForbids = false;
			for (Layer layer : layers)
			{
				if (layer.scope() != Scope.FLAG || at(layer, "sandbox", "allowUnsandboxedCommands").isMissingNode())
					continue;
				if (bool(layer, "sandbox", "allowUnsandboxedCommands").orElse(true) || !layer.certain())
					return false;
				flagForbids = true;
			}
			return flagForbids;
		}

		/**
		 * Decides whether the settings turn the sandbox on. The highest scope that sets {@code sandbox.enabled}
		 * decides, except that the user's {@code true} outranks the local and project settings while the managed
		 * settings or {@code --settings} forbid unsandboxed commands and neither sets {@code sandbox.enabled}, and that
		 * a relaunch hold may keep the sandbox on unless they set it.
		 *
		 * @return what the settings may decide
		 */
		private Decision sandboxEnabled()
		{
			Decision settings = decide(layer -> bool(layer, "sandbox", "enabled"));
			boolean mayBeTrue = settings.mayBeTrue();
			boolean mayBeFalse = settings.mayBeFalse();
			Layer source = settings.source();
			boolean trustedMaySet = false;
			boolean trustedSurelySets = false;
			Layer userEnable = null;
			for (Layer layer : layers)
			{
				boolean trusted = layer.scope() == Scope.MANAGED || layer.scope() == Scope.FLAG;
				if (trusted && !at(layer, "sandbox", "enabled").isMissingNode())
				{
					trustedMaySet = true;
					trustedSurelySets |= layer.certain();
				}
				if (layer.scope() == Scope.USER && userEnable == null && bool(layer, "sandbox", "enabled").orElse(false))
					userEnable = layer;
			}
			if (userEnable != null && projectRestricted && !trustedSurelySets)
			{
				mayBeTrue = true;
				if (source == null)
					source = userEnable;
				if (!trustedMaySet && surelyForbidsUnsandboxed())
					mayBeFalse = false;
			}
			// Whether a relaunch hold keeps the sandbox on also depends on a switch that Claude Code's servers set
			if (session.launch().map(Launch::sandboxMayBeHeld).orElse(false) && !trustedSurelySets)
				mayBeTrue = true;
			return new Decision(mayBeTrue, mayBeFalse, source);
		}

		/**
		 * Indicates whether the managed settings may let the sandbox run on the session's platform. Claude Code reads
		 * {@code sandbox.enabledPlatforms} only from the managed source that it ranks first: when that source does not
		 * set it, the sandbox may run on every platform, when it lists no platform, on none, and otherwise only on the
		 * platforms that it lists.
		 *
		 * @return {@code true} if the sandbox may run on the session's platform
		 */
		private boolean platformMayBeEnabled()
		{
			Set<String> names = enabledPlatformNames(session.platform());
			List<Layer> managed = new ArrayList<>();
			if (firstManaged == null)
			{
				for (Layer layer : layers)
				{
					if (layer.scope() == Scope.MANAGED)
						managed.add(layer);
				}
			}
			else
				managed.add(firstManaged);
			boolean listed = false;
			for (Layer layer : managed)
			{
				// When CAT does not know which source ranks first, one that sets no list may let every platform
				if (!layer.certain())
					return true;
				JsonNode list = at(layer, "sandbox", "enabledPlatforms");
				if (list.isMissingNode())
					continue;
				if (!list.isArray())
				{
					wrongType(layer, new String[]{"sandbox", "enabledPlatforms"}, "a list of strings");
					return true;
				}
				listed = true;
				// The layers of one source merge into one list
				for (String name : strings(layer, "sandbox", "enabledPlatforms"))
				{
					if (names.contains(name))
						return true;
				}
			}
			return !listed;
		}

		/**
		 * Decides a Boolean setting from the layers. The scopes rank managed, command line, local, project and user from
		 * the highest, and the highest scope that sets the setting decides it. A scope whose layers may not apply, or
		 * that disagree among themselves, leaves the lower scopes' values possible too. A setting that no scope sets
		 * stays {@code false}.
		 *
		 * @param value returns the value that a layer sets, or empty if it does not set it
		 * @return what the layers may decide
		 */
		private Decision decide(Function<Layer, Optional<Boolean>> value)
		{
			boolean mayBeTrue = false;
			boolean mayBeFalse = false;
			Layer source = null;
			boolean decided = false;
			for (Scope scope : SCOPES_HIGHEST_FIRST)
			{
				boolean sets = false;
				boolean allCertain = true;
				for (Layer layer : layers)
				{
					if (layer.scope() != scope)
						continue;
					Optional<Boolean> set = value.apply(layer);
					if (set.isEmpty())
						continue;
					sets = true;
					if (set.get())
					{
						mayBeTrue = true;
						if (source == null)
							source = layer;
					}
					else
						mayBeFalse = true;
					if (!layer.certain())
						allCertain = false;
				}
				if (sets && allCertain)
				{
					decided = true;
					break;
				}
			}
			if (!decided)
				mayBeFalse = true;
			return new Decision(mayBeTrue, mayBeFalse, source);
		}

		/**
		 * Collects the layers whose settings may apply to the session.
		 */
		private void collectLayers()
		{
			List<List<Layer>> managed = new ArrayList<>();
			for (Path directory : session.managedDirectories())
			{
				List<Layer> group = managedLayers(directory);
				if (!group.isEmpty())
					managed.add(group);
			}
			Path remote = session.configurationDirectory().resolve(REMOTE_SETTINGS);
			boolean remoteFound = false;
			if (Files.exists(remote))
			{
				List<Layer> group = new ArrayList<>();
				fileLayer(Scope.MANAGED, remote, null, true, group);
				if (!group.isEmpty())
				{
					managed.add(group);
					remoteFound = true;
				}
			}
			Layer propertyList = propertyListLayer();
			addManagedLayers(managed, propertyList, remoteFound);
			Optional<Launch> launch = session.launch();
			boolean projectCertain = session.projectKnown() && launch.isPresent();
			if (launch.isPresent() && launch.get().settings().isPresent())
				flagLayers(launch.get().settings().get(), projectCertain);
			if (include("local"))
			{
				for (Path project : session.projectDirectories())
				{
					fileLayer(Scope.LOCAL, project.resolve(".claude").resolve("settings.local.json"), project,
						projectCertain && project.equals(session.projectDirectories().getFirst()), layers);
				}
			}
			if (include("project"))
			{
				for (Path project : session.projectDirectories())
				{
					fileLayer(Scope.PROJECT, project.resolve(".claude").resolve("settings.json"), project,
						projectCertain && project.equals(session.projectDirectories().getFirst()), layers);
				}
			}
			if (include("user"))
			{
				fileLayer(Scope.USER, session.configurationDirectory().resolve("settings.json"),
					session.configurationDirectory(), true, layers);
			}
		}

		/**
		 * Adds the layers of the managed settings, which Claude Code takes from one source, or from all of them when the
		 * highest source asks for it.
		 *
		 * @param files         the groups of layers of the managed settings files and of the settings that the
		 *                      organization manages from its server, which rank below the property list
		 * @param propertyList  the layer of the managed property list, or {@code null} if there is none
		 * @param remoteFound   {@code true} if the settings that the organization manages from its server are among
		 *                      {@code files}
		 */
		private void addManagedLayers(List<List<Layer>> files, Layer propertyList, boolean remoteFound)
		{
			if (propertyList == null)
			{
				// Which managed source wins when several exist is not certain
				addCertainly(files, files.size() <= 1);
				return;
			}
			List<List<Layer>> all = new ArrayList<>();
			all.add(List.of(propertyList));
			all.addAll(files);
			JsonNode behavior = propertyList.settings().path("managedSourcesBehavior");
			boolean merge = behavior.isString() && behavior.stringValue().equals("merge");
			boolean firstWins = behavior.isMissingNode() ||
				behavior.isString() && behavior.stringValue().equals("first-wins");
			if (remoteFound || !merge && !firstWins)
			{
				// The server's settings outrank the list, and a behavior that Claude Code does not define may be read
				// either way
				addCertainly(all, false);
			}
			else if (merge)
			{
				addCertainly(all, files.size() <= 1);
				firstManaged = propertyList;
			}
			else if (propertyListSubstituted)
			{
				// A list whose settings are only restrictive values that Claude Code put in place binds beside the next
				// source, and CAT does not know whether the list holds other settings
				addCertainly(all, files.isEmpty());
			}
			else
			{
				// The list alone supplies the settings, but the restrictions of the other sources still bind
				layers.add(propertyList);
				firstManaged = propertyList;
				for (List<Layer> group : files)
					ignoredManaged.addAll(group);
			}
		}

		/**
		 * Adds groups of managed layers.
		 *
		 * @param groups  the groups
		 * @param certain {@code true} if CAT is certain that the settings of every group apply
		 */
		private void addCertainly(List<List<Layer>> groups, boolean certain)
		{
			for (List<Layer> group : groups)
			{
				for (Layer layer : group)
					layers.add(new Layer(layer.scope(), layer.source(), layer.settings(), layer.root(), certain));
			}
		}

		/**
		 * Reads the managed property lists as Claude Code reads them. It tries each list in turn and goes on to the next
		 * only when a list does not exist, cannot be opened or holds a value that JSON cannot hold. The first list that
		 * it can read is the only one that it uses, even when that list holds no settings, and a list that is not a valid
		 * property list ends the search.
		 *
		 * @return the layer of the list that holds settings, or {@code null} if no list does
		 */
		private Layer propertyListLayer()
		{
			for (Path source : session.managedPropertyLists())
			{
				if (Files.notExists(source))
					continue;
				byte[] content;
				try
				{
					content = Files.readAllBytes(source);
				}
				catch (IOException e)
				{
					problems.add("CAT cannot read the managed settings in " + source + ": " + e.getMessage() +
						", so CAT does not know what they grant");
					continue;
				}
				JsonNode settings;
				try
				{
					settings = PropertyList.toJson(content);
				}
				catch (PropertyList.UnconvertibleException e)
				{
					problems.add("CAT cannot read the managed settings in " + source + ": " + e.getMessage() +
						", so CAT does not know what they grant");
					continue;
				}
				catch (IOException e)
				{
					problems.add("CAT cannot read the managed settings in " + source + ": " + e.getMessage() +
						", so CAT does not know what they grant");
					return null;
				}
				if (!settings.isObject())
				{
					problems.add("CAT cannot read the managed settings in " + source + ": the property list is not a " +
						"dictionary, so CAT does not know what they grant");
					return null;
				}
				for (String name : settings.propertyNames())
				{
					if (!META_SETTINGS.contains(name))
					{
						propertyListSubstituted = ClaudeSettingsDocument.substitutes(settings);
						return new Layer(Scope.MANAGED, source.toString(),
							ClaudeSettingsDocument.accept(settings, true).orElseThrow(), null, true);
					}
				}
				return null;
			}
			return null;
		}

		/**
		 * Indicates whether the session may load the settings of a scope.
		 *
		 * @param scope the name that {@code --setting-sources} gives the scope
		 * @return {@code false} only if the command line is known and leaves the scope out
		 */
		private boolean include(String scope)
		{
			if (session.launch().isEmpty())
				return true;
			Launch launch = session.launch().get();
			return !launch.restricted() && launch.settingSources().map(sources -> sources.contains(scope)).orElse(true);
		}

		/**
		 * Adds the layers that the command line option {@code --settings} gives.
		 *
		 * @param value   the option's value
		 * @param certain {@code true} if CAT is certain of the project folder that a relative path names
		 */
		private void flagLayers(String value, boolean certain)
		{
			if (value.strip().startsWith("{"))
			{
				String source = "the settings of Claude Code's option --settings";
				JsonNode settings = parse(value, source);
				if (settings != null)
				{
					ClaudeSettingsDocument.accept(settings, false).ifPresent(accepted ->
						layers.add(new Layer(Scope.FLAG, source, accepted, null, true)));
				}
				return;
			}
			List<Path> files = new ArrayList<>();
			try
			{
				Path given = Path.of(value);
				if (given.isAbsolute())
					files.add(given.normalize());
				else
				{
					for (Path project : session.projectDirectories())
						files.add(project.resolve(given).normalize());
				}
			}
			catch (InvalidPathException _)
			{
				problems.add("CAT cannot read the settings file of Claude Code's option --settings: " + value +
					" is not a path");
				return;
			}
			boolean found = false;
			for (Path file : files)
			{
				if (Files.exists(file))
				{
					found = true;
					fileLayer(Scope.FLAG, file, file.getParent(), certain || Path.of(value).isAbsolute(), layers);
				}
			}
			if (!found)
			{
				problems.add("CAT cannot find the settings file " + value + " of Claude Code's option --settings, so " +
					"it does not know what that file grants");
			}
		}

		/**
		 * Returns the layers of a managed settings folder.
		 *
		 * @param directory the folder
		 * @return the layers: the drop-in files, then the managed settings file
		 */
		private List<Layer> managedLayers(Path directory)
		{
			List<Layer> group = new ArrayList<>();
			Path dropIns = directory.resolve(MANAGED_DROP_INS);
			if (Files.isDirectory(dropIns))
			{
				List<Path> files = new ArrayList<>();
				try (DirectoryStream<Path> stream = Files.newDirectoryStream(dropIns, "*.json"))
				{
					for (Path file : stream)
						files.add(file);
				}
				catch (IOException e)
				{
					problems.add("CAT cannot list the managed settings in " + dropIns + ": " + e.getMessage());
				}
				files.sort(Comparator.comparing((Path file) -> file.getFileName().toString()));
				for (Path file : files)
					fileLayer(Scope.MANAGED, file, null, true, group);
			}
			Path file = directory.resolve(MANAGED_FILE);
			if (Files.exists(file))
				fileLayer(Scope.MANAGED, file, null, true, group);
			return group;
		}

		/**
		 * Reads a settings file into a layer, if it exists.
		 *
		 * @param scope   the scope of the settings
		 * @param file    the file
		 * @param root    the folder that relative paths of the settings are relative to, or {@code null} if they are
		 *                relative to the session's working folder
		 * @param certain {@code true} if CAT is certain that the settings apply to the session
		 * @param into    the list that receives the layer
		 */
		private void fileLayer(Scope scope, Path file, Path root, boolean certain, List<Layer> into)
		{
			if (!Files.exists(file))
				return;
			String text;
			try
			{
				text = Files.readString(file);
			}
			catch (IOException e)
			{
				problems.add("CAT cannot read the settings file " + file + ": " + e.getMessage());
				return;
			}
			JsonNode settings;
			if (text.isBlank())
				settings = MAPPER.createObjectNode();
			else
			{
				settings = parse(text, file.toString());
				if (settings == null)
					return;
			}
			ClaudeSettingsDocument.accept(settings, scope == Scope.MANAGED).ifPresent(accepted ->
				into.add(new Layer(scope, file.toString(), accepted, root, certain)));
		}

		/**
		 * Parses settings.
		 *
		 * @param text   the JSON
		 * @param source the source as the user knows it
		 * @return the settings, or {@code null} after listing a problem
		 */
		private JsonNode parse(String text, String source)
		{
			try
			{
				JsonNode settings = MAPPER.readTree(text);
				if (settings != null && settings.isObject())
					return settings;
				problems.add("CAT cannot read the settings in " + source + ": they are not a JSON object");
			}
			catch (JacksonException e)
			{
				problems.add("CAT cannot read the settings in " + source + ": " + e.getOriginalMessage());
			}
			return null;
		}

		/**
		 * Adds every grant that the settings and the command line give.
		 */
		private void addGrants()
		{
			List<Path> projects = session.projectDirectories();
			for (int i = 0; i < projects.size(); ++i)
			{
				grant(projects.get(i), "the session's project folder", !(session.projectKnown() && i == 0));
			}
			if (session.launch().isPresent())
			{
				for (String directory : session.launch().get().addDirectories())
				{
					for (int i = 0; i < projects.size(); ++i)
					{
						try
						{
							grant(projects.get(i).resolve(directory), "Claude Code's option --add-dir",
								!(session.projectKnown() && i == 0));
						}
						catch (InvalidPathException _)
						{
							problems.add("CAT cannot read the --add-dir value " + directory + ": it is not a path");
						}
					}
				}
			}
			for (Path root : BUILT_IN_WRITES)
				grant(root, "Claude Code's built-in write folders", false);
			// Claude Code drops a folder that a setting keeps commands from reading, which CAT does not weigh
			for (String inside : BUILT_IN_HOME_WRITES)
				grant(session.userHome().resolve(inside), "Claude Code's built-in write folders", true);
			session.temporaryDirectory().ifPresent(directory -> grant(directory, "the session's temporary folder",
				false));
			// The variable names another folder if it was set before Claude Code started
			session.fallbackTemporaryDirectory().ifPresent(directory -> grant(directory,
				"the session's temporary folder that " + FALLBACK_TEMPORARY_DIRECTORY_VARIABLE + " names", true));
			for (Layer layer : layers)
			{
				boolean untrusted = (layer.scope() == Scope.PROJECT || layer.scope() == Scope.LOCAL) && projectRestricted;
				boolean notManaged = managedRulesOnly && layer.scope() != Scope.MANAGED;
				for (String entry : strings(layer, "sandbox", "filesystem", "allowWrite"))
				{
					addEntry(entry, Syntax.SANDBOX, layer, "sandbox.filesystem.allowWrite in " + layer.source(),
						layer.certain() && !untrusted);
				}
				for (String entry : strings(layer, "permissions", "additionalDirectories"))
				{
					addEntry(entry, Syntax.DIRECTORY, layer, "permissions.additionalDirectories in " + layer.source(),
						layer.certain() && !notManaged);
				}
				for (String rule : strings(layer, "permissions", "allow"))
				{
					Optional<String> specifier = specifier(rule, "Edit");
					if (specifier.isPresent())
					{
						addEntry(specifier.get(), Syntax.RULE, layer, "permissions.allow in " + layer.source(),
							layer.certain() && !notManaged && !untrusted);
					}
				}
			}
			Decision filesystemLifted = decide(layer -> bool(layer, "sandbox", "filesystem", "disabled"));
			if (filesystemLifted.mayBeTrue())
			{
				for (Path root : FileSystems.getDefault().getRootDirectories())
				{
					grant(root, "sandbox.filesystem.disabled in " + filesystemLifted.source().source(),
						filesystemLifted.mayBeFalse());
				}
			}
		}

		/**
		 * Adds the grants that an entry of the settings may give.
		 *
		 * @param entry   the entry
		 * @param syntax  the syntax of the entry
		 * @param layer   the layer that holds the entry
		 * @param setting the setting that holds the entry, as the user knows it
		 * @param certain {@code true} if CAT is certain that the setting applies
		 */
		private void addEntry(String entry, Syntax syntax, Layer layer, String setting, boolean certain)
		{
			for (Named named : name(entry, syntax, layer))
				grant(named.path(), setting, !certain || !named.certain());
		}

		/**
		 * Adds a grant.
		 *
		 * @param path     the folder
		 * @param setting  the setting that gives it, as the user knows it
		 * @param possible {@code true} if CAT cannot tell that the sandbox applies it
		 */
		private void grant(Path path, String setting, boolean possible)
		{
			if (!path.isAbsolute())
				return;
			grants.add(new WriteGrant(path.normalize(), setting, possible || uncertainEverything));
		}

		/**
		 * Adds the denials that CAT is certain of.
		 */
		private void addDenials()
		{
			for (Layer layer : layers)
			{
				if (!layer.certain())
					continue;
				for (String entry : strings(layer, "sandbox", "filesystem", "denyWrite"))
					addDenial(entry, Syntax.SANDBOX, layer);
				for (String rule : strings(layer, "permissions", "deny"))
				{
					Optional<String> specifier = specifier(rule, "Edit");
					if (specifier.isPresent())
						addDenial(specifier.get(), Syntax.RULE, layer);
				}
			}
			if (session.launch().isPresent() && session.projectKnown() && !session.projectDirectories().isEmpty())
			{
				Layer commandLine = new Layer(Scope.FLAG, "Claude Code's option --disallowedTools",
					MAPPER.createObjectNode(), null, true);
				for (String rule : session.launch().get().deniedTools())
				{
					Optional<String> specifier = specifier(rule, "Edit");
					if (specifier.isPresent())
						addDenial(specifier.get(), Syntax.RULE, commandLine);
				}
			}
			for (String inside : CONFIGURATION_WRITE_DENIALS)
				denials.add(session.configurationDirectory().resolve(inside));
			denials.addAll(session.managedDirectories());
			for (WriteGrant grant : grants)
			{
				if (grant.possible())
					continue;
				for (String inside : FOLDER_WRITE_DENIALS)
					denials.add(grant.path().resolve(inside));
				for (String inside : GIT_WRITE_DENIALS)
					denials.add(grant.path().resolve(inside));
			}
			if (session.projectKnown() && !session.projectDirectories().isEmpty())
			{
				addAncestorDenials(session.projectDirectories().getFirst());
				addWorkTreeDenials(session.projectDirectories().getFirst());
			}
		}

		/**
		 * Adds the shared git folder of a working folder that is a linked work tree of git, when Claude Code recognizes
		 * it as one: Claude Code lets commands write the shared folder, apart from its hooks and its configuration.
		 *
		 * @param project the session's working folder
		 */
		private void addWorkTreeDenials(Path project)
		{
			// Claude Code reads only a .git file in the working folder itself
			if (!Files.isRegularFile(project.resolve(".git")))
				return;
			try
			{
				Optional<LinkedWorkTree> tree = LinkedWorkTree.enclosing(project);
				if (tree.isEmpty() || !tree.get().claudeCodeRecognizes())
					return;
				Path common = tree.get().commonDirectory().orElseThrow();
				// Claude Code does not deny them when a setting lets commands write the shared folder itself
				for (WriteGrant grant : grants)
				{
					if (grant.path().equals(common))
						return;
				}
				denials.add(common.resolve("hooks"));
				denials.add(common.resolve("config"));
				// Claude Code may leave the grant out when the links do not spell the folders' real paths
				grant(common, "the shared git folder of the session's linked git work tree", true);
			}
			catch (IOException _)
			{
				// A denial that CAT cannot confirm does not count
			}
		}

		/**
		 * Adds the denials that Claude Code applies outside the folders that commands may write: those of
		 * {@link #FOLDER_WRITE_DENIALS} in the working folder and each of its ancestors up to the user's home folder,
		 * and {@code .mcp.json} in every ancestor of the working folder and of the user's home folder.
		 *
		 * @param project the session's working folder
		 */
		private void addAncestorDenials(Path project)
		{
			Path home = session.userHome();
			boolean belowHome = true;
			for (Path folder = project; folder != null; folder = folder.getParent())
			{
				if (mayBeAutomountRoot(folder))
					continue;
				denials.add(folder.resolve(".mcp.json"));
				if (belowHome)
				{
					for (String inside : FOLDER_WRITE_DENIALS)
						denials.add(folder.resolve(inside));
				}
				if (folder.equals(home))
					belowHome = false;
			}
			for (Path folder = home; folder != null; folder = folder.getParent())
			{
				if (mayBeAutomountRoot(folder))
					continue;
				denials.add(folder.resolve(".mcp.json"));
				if (folder.equals(home))
				{
					for (String inside : FOLDER_WRITE_DENIALS)
						denials.add(folder.resolve(inside));
				}
			}
		}

		/**
		 * Indicates whether a folder may be the root of an automounter map, in which Claude Code applies none of the
		 * denials of {@link #addAncestorDenials(Path)}: on Linux and WSL, a folder directly inside the filesystem's
		 * root folder may be one.
		 *
		 * @param folder a folder
		 * @return {@code true} if it may be
		 */
		private boolean mayBeAutomountRoot(Path folder)
		{
			Path parent = folder.getParent();
			return session.platform().isLinux() && parent != null && parent.getParent() == null;
		}

		/**
		 * Adds a denial if the entry names exactly one folder.
		 *
		 * @param entry  the entry
		 * @param syntax the syntax of the entry
		 * @param layer  the layer that holds the entry
		 */
		private void addDenial(String entry, Syntax syntax, Layer layer)
		{
			if (entry.isBlank() || entry.equals("**") || entry.equals("//**"))
				return;
			List<Named> named = name(entry, syntax, layer);
			if (named.size() == 1 && named.getFirst().certain() && !isPattern(entry))
				denials.add(named.getFirst().path());
		}

		/**
		 * Returns the folders that an entry may name.
		 *
		 * @param entry  the entry
		 * @param syntax the syntax of the entry
		 * @param layer  the layer that holds the entry
		 * @return the folders, which are none if the sandbox drops the entry
		 */
		private List<Named> name(String entry, Syntax syntax, Layer layer)
		{
			if (syntax != Syntax.SANDBOX || !session.platform().isWindows() ||
				!WINDOWS_HOME_FORM.matcher(entry).find() || WINDOWS_HOME_PARTS.matcher(entry).find())
			{
				return nameSpelled(entry, syntax, layer);
			}
			// Claude Code on Windows expands the user's folders in a path that starts with one of them
			Path home = session.userHome();
			boolean certain = true;
			String expanded = entry;
			// The variables of Claude Code's process may name other folders, which CAT cannot see
			if (APP_DATA.matcher(expanded).find() || LOCAL_APP_DATA.matcher(expanded).find())
				certain = false;
			expanded = APP_DATA.matcher(expanded).replaceAll(Matcher.quoteReplacement(
				home.resolve("AppData").resolve("Roaming").toString()));
			expanded = LOCAL_APP_DATA.matcher(expanded).replaceAll(Matcher.quoteReplacement(
				home.resolve("AppData").resolve("Local").toString()));
			expanded = USER_PROFILE.matcher(expanded).replaceAll(Matcher.quoteReplacement(home.toString()));
			expanded = LEADING_HOME.matcher(expanded).replaceFirst("~/");
			String stripped = expanded.stripLeading();
			// CAT does not know how Claude Code reads the white space that is left before the path
			if (!stripped.equals(expanded))
				certain = false;
			List<Named> named = nameSpelled(stripped, syntax, layer);
			if (certain)
				return named;
			return named.stream().map(folder -> new Named(folder.path(), false)).toList();
		}

		/**
		 * Returns the folders that an entry may name, after Claude Code has expanded the Windows forms of the user's
		 * folders in it.
		 *
		 * @param entry  the entry
		 * @param syntax the syntax of the entry
		 * @param layer  the layer that holds the entry
		 * @return the folders, which are none if the sandbox drops the entry
		 */
		private List<Named> nameSpelled(String entry, Syntax syntax, Layer layer)
		{
			if (entry.isBlank())
				return List.of();
			String spelled = entry;
			if (windows)
			{
				if (WINDOWS_ABSOLUTE.matcher(entry).find())
					return place(List.of(entry.replace('\\', '/')), true);
				spelled = entry.replace('\\', '/');
			}
			if (spelled.equals("~") || spelled.startsWith("~/"))
				return place(List.of(join(session.userHome(), spelled.substring(1))), true);
			if (spelled.startsWith("//"))
			{
				String absolute = spelled.substring(1);
				if (syntax == Syntax.RULE)
					absolute = ruleDrive(absolute);
				return place(List.of(absolute), true);
			}
			if (spelled.startsWith("/") && syntax != Syntax.RULE)
				return place(List.of(spelled), true);
			// The other paths are literal text, even one that starts with ~user or holds $VAR
			Bases bases;
			String relative;
			if (spelled.startsWith("/"))
			{
				bases = settingsFolders(layer);
				relative = spelled;
			}
			else if (syntax != Syntax.RULE)
			{
				bases = settingsFolders(layer);
				relative = "/" + spelled;
			}
			else
			{
				bases = workingFolders(layer);
				relative = "/" + spelled;
				if (spelled.startsWith("./"))
					relative = spelled.substring(1);
			}
			if (bases.folders().isEmpty())
			{
				problems.add("CAT does not know the working folder, so it cannot tell what the path " + entry + " in " +
					layer.source() + " names");
				return List.of();
			}
			Set<String> paths = new LinkedHashSet<>();
			for (Path folder : bases.folders())
				paths.add(join(folder, relative));
			return place(List.copyOf(paths), bases.exact());
		}

		/**
		 * Returns the folders that a relative path of the settings is relative to.
		 *
		 * @param layer the layer that holds the path
		 * @return the folders
		 */
		private Bases settingsFolders(Layer layer)
		{
			if (layer.root() != null)
				return new Bases(List.of(layer.root()), true);
			return workingFolders(layer);
		}

		/**
		 * Returns the folders that the session's working folder may be.
		 *
		 * @param layer the layer that holds the path
		 * @return the folders
		 */
		private Bases workingFolders(Layer layer)
		{
			if ((layer.scope() == Scope.LOCAL || layer.scope() == Scope.PROJECT) && layer.root() != null)
				return new Bases(List.of(layer.root()), true);
			List<Path> projects = session.projectDirectories();
			return new Bases(projects, projects.size() == 1 && session.projectKnown());
		}

		/**
		 * Returns the folders that spelled paths grant, after the sandbox has read them.
		 *
		 * @param candidates the spelled absolute paths that the entry may name
		 * @param exact      {@code true} if the entry names these paths and no others
		 * @return the folders
		 */
		private List<Named> place(List<String> candidates, boolean exact)
		{
			List<Named> named = new ArrayList<>();
			for (String candidate : candidates)
			{
				String path = candidate;
				if (path.endsWith("/**"))
					path = path.substring(0, path.length() - "/**".length());
				if (path.isEmpty())
					path = "/";
				boolean certain = exact && candidates.size() == 1;
				try
				{
					if (isPattern(path))
					{
						if (session.platform().isLinux())
						{
							// The sandbox drops a pattern on Linux and WSL, unless a path is named like the pattern
							Path literal = Path.of(path).normalize();
							if (Files.exists(literal))
								named.add(new Named(literal, false));
							continue;
						}
						certain = false;
						path = literalAncestor(path);
					}
					named.add(new Named(Path.of(path).normalize(), certain));
				}
				catch (InvalidPathException _)
				{
					if (!isPattern(path))
						problems.add("CAT cannot read the path " + candidate + ": it is not a path");
				}
			}
			return named;
		}

		/**
		 * Returns a path of a permission rule that starts with {@code //} in the form of the platform.
		 *
		 * @param path the path
		 * @return the path
		 */
		private String ruleDrive(String path)
		{
			if (!windows)
				return path;
			Matcher drive = RULE_DRIVE.matcher(path);
			if (!drive.matches())
				return path;
			String rest = drive.group(2);
			if (rest == null)
				rest = "/";
			return Character.toUpperCase(drive.group(1).charAt(0)) + ":" + rest;
		}

		/**
		 * Joins a folder and a path that starts with a slash.
		 *
		 * @param folder the folder
		 * @param path   the path
		 * @return the joined path, spelled with forward slashes
		 */
		private String join(Path folder, String path)
		{
			String prefix = folder.toString();
			if (windows)
				prefix = prefix.replace('\\', '/');
			if (prefix.endsWith("/"))
				prefix = prefix.substring(0, prefix.length() - 1);
			String joined = prefix + path;
			if (joined.isEmpty())
				return "/";
			return joined;
		}

		/**
		 * Returns the value of a Boolean setting.
		 *
		 * @param layer the layer
		 * @param keys  the keys that lead to the setting
		 * @return the value, or empty if the layer does not set it or sets it to another type
		 */
		private Optional<Boolean> bool(Layer layer, String... keys)
		{
			JsonNode node = at(layer, keys);
			if (node.isMissingNode())
				return Optional.empty();
			if (node.isBoolean())
				return Optional.of(node.booleanValue());
			wrongType(layer, keys, "true or false");
			return Optional.empty();
		}

		/**
		 * Indicates whether a managed source that Claude Code does not take its settings from sets a restriction, which
		 * binds whichever source supplies the rest.
		 *
		 * @param keys the path of the setting
		 * @return {@code true} if such a source sets it to {@code true}
		 */
		private boolean anyIgnoredTrue(String... keys)
		{
			for (Layer layer : ignoredManaged)
			{
				if (bool(layer, keys).orElse(false))
					return true;
			}
			return false;
		}

		/**
		 * Indicates whether a layer of a scope sets a Boolean setting to {@code true}.
		 *
		 * @param scope the scope
		 * @param keys  the keys that lead to the setting
		 * @return {@code true} if one does
		 */
		private boolean anyTrue(Scope scope, String... keys)
		{
			for (Layer layer : layers)
			{
				if (layer.scope() == scope && bool(layer, keys).orElse(false))
					return true;
			}
			return false;
		}

		/**
		 * Indicates whether a layer of a scope sets a Boolean setting to {@code false}.
		 *
		 * @param scope the scope
		 * @param keys  the keys that lead to the setting
		 * @return {@code true} if one does
		 */
		private boolean anyFalse(Scope scope, String... keys)
		{
			for (Layer layer : layers)
			{
				if (layer.scope() == scope && !bool(layer, keys).orElse(true))
					return true;
			}
			return false;
		}

		/**
		 * Returns a setting's value.
		 *
		 * @param layer the layer
		 * @param keys  the keys that lead to the setting
		 * @return the value, or a missing node if the layer does not set it
		 */
		private JsonNode at(Layer layer, String... keys)
		{
			JsonNode node = layer.settings();
			for (String key : keys)
			{
				node = node.path(key);
				if (node.isNull())
					return MAPPER.missingNode();
			}
			return node;
		}

		/**
		 * Returns the strings that a setting lists.
		 *
		 * @param layer the layer
		 * @param keys  the keys that lead to the setting
		 * @return the strings
		 */
		private List<String> strings(Layer layer, String... keys)
		{
			List<String> strings = new ArrayList<>();
			for (JsonNode element : at(layer, keys).values())
			{
				if (element.isString())
					strings.add(element.stringValue());
			}
			return strings;
		}

		/**
		 * Lists a setting that has the wrong type as a problem.
		 *
		 * @param layer    the layer
		 * @param keys     the keys that lead to the setting
		 * @param expected what the setting should be
		 */
		private void wrongType(Layer layer, String[] keys, String expected)
		{
			problems.add("CAT cannot read " + String.join(".", keys) + " in " + layer.source() + ": it is not " +
				expected);
		}
	}

	/**
	 * Returns the specifier of a permission rule for a tool.
	 *
	 * @param rule the rule
	 * @param tool the tool's name
	 * @return the specifier, or empty if the rule is for another tool or has none
	 */
	private static Optional<String> specifier(String rule, String tool)
	{
		Matcher matcher = RULE.matcher(rule.strip());
		if (!matcher.matches() || !matcher.group(1).equals(tool) || matcher.group(2) == null)
			return Optional.empty();
		return Optional.of(matcher.group(2));
	}

	/**
	 * Indicates whether a path holds a pattern.
	 *
	 * @param path the path
	 * @return {@code true} if it does
	 */
	private static boolean isPattern(String path)
	{
		for (int i = 0; i < path.length(); ++i)
		{
			if (GLOB_CHARACTERS.indexOf(path.charAt(i)) >= 0)
				return true;
		}
		return false;
	}

	/**
	 * Returns the longest folder that a pattern spells out before its first wildcard.
	 *
	 * @param pattern the pattern
	 * @return the folder
	 */
	private static String literalAncestor(String pattern)
	{
		int firstGlob = pattern.length();
		for (int i = 0; i < pattern.length(); ++i)
		{
			if (GLOB_CHARACTERS.indexOf(pattern.charAt(i)) >= 0)
			{
				firstGlob = i;
				break;
			}
		}
		String literal = pattern.substring(0, pattern.lastIndexOf('/', firstGlob) + 1);
		if (literal.isEmpty())
			literal = "/";
		return literal;
	}

	/**
	 * Removes the duplicate grants, keeping the order.
	 *
	 * @param grants the grants
	 * @return the distinct grants
	 */
	private static List<WriteGrant> distinct(List<WriteGrant> grants)
	{
		return List.copyOf(new LinkedHashSet<>(grants));
	}
}
