package com.holdmyspot.cat.claude.policy;

import com.holdmyspot.cat.claude.installer.ClaudeReleaseFacts;
import com.holdmyspot.cat.claude.installer.ClaudeReleaseFacts.SandboxBehavior;
import com.holdmyspot.cat.claude.installer.ClaudeReleaseFacts.SettingsLayout;
import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants;
import com.holdmyspot.cat.claude.installer.LinkedWorkTree;
import com.holdmyspot.cat.claude.policy.ClaudePaths.Syntax;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.facts.FactSelection;
import com.holdmyspot.cat.common.facts.VersionDifferences;
import com.holdmyspot.cat.common.installation.NestedSessionFolders;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

import static com.holdmyspot.cat.claude.policy.SettingsScope.FLAG;
import static com.holdmyspot.cat.claude.policy.SettingsScope.MANAGED;
import static com.holdmyspot.cat.claude.policy.SettingsScope.PROJECT;
import static com.holdmyspot.cat.claude.policy.SettingsScope.USER;

/**
 * Computes the sandbox policy that a Claude Code session's settings and command line give its commands, as the
 * session's release of Claude Code merges and applies them by {@link ClaudeReleaseFacts}. Where the behavior of a
 * scanned release is not certain, the computed policy is narrower than the session's, never wider.
 * <p>
 * A release that was not scanned is read with the facts of a scanned one, which may not all hold for it, so its policy
 * may be wider or narrower than the computed one. A setting whose form those facts do not list is refused where the
 * release is scanned or unknown. Otherwise it is noted, and read so that the setting never widens the policy:
 * <ul>
 *   <li>A switch takes its narrower value.</li>
 *   <li>An element of a list that grants access is left out. Where the list grants writes, the policy also says that
 *   commands may write more than its write roots ({@link WriteUncertainty#MAY_WRITE_MORE}).</li>
 *   <li>Where CAT cannot read all of {@code sandbox.network.deniedDomains}, commands reach no host.</li>
 *   <li>Where it cannot read all of {@code sandbox.filesystem.denyWrite}, the policy says that commands may be unable
 *   to write any of its write roots ({@link WriteUncertainty#MAY_WRITE_LESS}).</li>
 *   <li>An object of {@code sandbox.filesystem.denyRead} that has a path denies reading the path.</li>
 * </ul>
 * <p>
 * A list that may keep commands from reading a file is the exception: where CAT cannot tell every path or rule that
 * {@code sandbox.filesystem.denyRead}, {@code sandbox.credentials.files} or {@code permissions.deny} lists, it
 * refuses the session of every release.
 * <p>
 * The bundled program leaves these facts open, because Claude Code decides them while it runs:
 * <ul>
 *   <li>Which further paths the sandbox keeps commands from writing. It names some only while it runs, such as paths
 *   in {@code .claude} and in the configuration folder and, inside a Git repository's folders, more than the hooks
 *   and the configuration. The policy therefore protects the whole {@code .claude} folder of each protected folder
 *   and the whole configuration folder, but protects no Git path other than
 *   {@link ClaudeReleaseFacts#GIT_WRITE_DENIALS} in each protected folder and, in a linked worktree that holds the
 *   working folder or a write root, its {@code .git} file, its {@code commondir} file, and the hooks and the
 *   configuration of the folder that it shares with its main worktree.</li>
 *   <li>Whether the sandbox runs on native Windows. It runs there only while a switch that an environment variable or
 *   Claude Code's servers set is on, so CAT refuses a session on native Windows whose settings turn the sandbox on,
 *   unless the managed {@code sandbox.enabledPlatforms} leaves Windows out.</li>
 *   <li>Which write roots get {@link ClaudeReleaseFacts#FOLDER_WRITE_DENIALS} and
 *   {@link ClaudeReleaseFacts#GIT_WRITE_DENIALS}. The program applies the first to the working folder, its ancestors,
 *   the user's home folder and the added folders, and the second to the repository of the working folder; CAT applies
 *   both to every write root as well.</li>
 *   <li>Whether a built-in rule keeps commands from reading a folder of
 *   {@link ClaudeReleaseFacts#BUILT_IN_HOME_WRITES}, which would take it away.</li>
 *   <li>Whether Claude Code's servers set the sandbox switches {@code disableNoSandbox},
 *   {@code forbidUnsandboxedCommands} and {@code requireSandboxedAttempt}. The program's reader of them is stubbed in
 *   2.1.337 and returns no switch, so CAT models none of them; a later release may fill it in.</li>
 *   <li>Where the system's temporary folder of Claude Code's process is. The sandbox lets commands write
 *   {@code claude-<uid>} in it when the temporary folder inside {@code CLAUDE_CODE_TMPDIR} has a path longer than 44
 *   bytes; only {@link ClaudeWriteGrants#FALLBACK_TEMPORARY_DIRECTORY_VARIABLE} may name it.</li>
 * </ul>
 */
final class ClaudePolicyComputation
{
	/**
	 * A permission rule: a tool name, followed by its specifier in parentheses.
	 */
	private static final Pattern RULE = Pattern.compile("([A-Za-z][A-Za-z0-9_]*)(?:\\((.*)\\))?");
	/**
	 * A host pattern that CAT can compare: a host name, optionally preceded by {@code *.}.
	 */
	private static final Pattern HOST_PATTERN = Pattern.compile("(\\*\\.)?[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*");
	/**
	 * A host pattern that is limited to one port: a host name, optionally preceded by {@code *.}, or an IPv6 address in
	 * brackets, followed by {@code :} and the port.
	 */
	private static final Pattern PORT_PATTERN = Pattern.compile(
		"((?:\\*\\.)?[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*|\\[[0-9A-Fa-f:.]+\\]):[0-9]{1,5}");
	/**
	 * The fix of a refusal that a setting causes.
	 */
	private static final String SETTING_FIX = "Correct or remove that setting, then start a new session";
	/**
	 * The settings, from the highest precedence to the lowest.
	 */
	private final List<SettingsLayer> layers;
	/**
	 * The command line.
	 */
	private final ClaudeCommandLine commandLine;
	/**
	 * The session.
	 */
	private final ClaudeSession session;
	/**
	 * The platform that the session runs on.
	 */
	private final Platform platform;
	/**
	 * The path resolver of the session.
	 */
	private final ClaudePaths paths;
	/**
	 * The allowed domains that limit a host to one port, as the settings spell them. The settings give commands a host
	 * on every port, so such an entry gives them no host.
	 */
	private final Set<String> portLimitedDomains = new LinkedHashSet<>();
	/**
	 * How the paths that commands may write can differ from the policy's, because CAT cannot read all of a list that
	 * grants or denies writes.
	 */
	private final Set<WriteUncertainty> writeUncertainties = EnumSet.noneOf(WriteUncertainty.class);
	/**
	 * {@code true} if CAT cannot read all of a list that keeps hosts from commands, which then reach none.
	 */
	private boolean unreadableHostDenial;
	/**
	 * {@code true} if a command of the session showed that the sandbox confines it.
	 */
	private final boolean confined;
	/**
	 * The facts to read the session by, which collects the differences from them.
	 */
	private final VersionDifferences differences;
	/**
	 * How the sandbox of the session's release treats the session.
	 */
	private final Set<SandboxBehavior> behaviors = EnumSet.noneOf(SandboxBehavior.class);
	/**
	 * Where the session's release finds its settings.
	 */
	private final SettingsLayout layout;

	/**
	 * Creates a computation.
	 *
	 * @param layers      the settings, from the highest precedence to the lowest
	 * @param commandLine the command line
	 * @param session     the session
	 * @param platform    the platform that the session runs on
	 * @param confined    {@code true} if a command of the session showed that the sandbox confines it, so that the
	 *                    policy is the sandbox's whatever {@code sandbox.enabled} says
	 * @param differences the facts to read the session by
	 */
	private ClaudePolicyComputation(List<SettingsLayer> layers, ClaudeCommandLine commandLine, ClaudeSession session,
		Platform platform, boolean confined, VersionDifferences differences)
	{
		FactSelection facts = differences.selection();
		this.differences = differences;
		this.behaviors.addAll(facts.values(ClaudeReleaseFacts.SANDBOX_BEHAVIORS));
		this.layout = ClaudeReleaseFacts.layout(facts);
		this.layers = layers;
		this.confined = confined;
		this.platform = platform;
		this.commandLine = commandLine;
		this.session = session;
		this.paths = new ClaudePaths(session.projectDirectory(), session.userHome());
	}

	/**
	 * Computes the policy of a session.
	 *
	 * @param layers      the settings, from the highest precedence to the lowest
	 * @param commandLine the command line
	 * @param session     the session
	 * @param platform    the platform that the session runs on
	 * @param confined    {@code true} for the policy of the sandbox that confines a command of the session, which a
	 *                    command shows by its probe, whatever {@code sandbox.enabled} says; {@code false} for the
	 *                    policy that the settings give, with the sandbox on only where they turn it on
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the policy, and the allowed domains that it leaves out because they limit a host to one port; a policy
	 *   without a sandbox where the sandbox is off, or where the managed settings keep it from running on the platform
	 * @throws IOException   if a folder cannot be listed while matching a denied pattern
	 * @throws PolicyRefusal if a setting has a value that CAT cannot read safely, a setting has a form that the facts
	 *                       of a scanned or unknown release do not list, CAT cannot read all of a list that may keep
	 *                       commands from reading a file, or a git file of a work tree that holds the project folder or
	 *                       a folder that commands may write cannot be read
	 */
	static Computed compute(List<SettingsLayer> layers, ClaudeCommandLine commandLine, ClaudeSession session,
		Platform platform, boolean confined, VersionDifferences differences) throws IOException, PolicyRefusal
	{
		ClaudePolicyComputation computation = new ClaudePolicyComputation(List.copyOf(layers), commandLine, session,
			platform, confined, differences);
		ParentPolicy policy = computation.compute();
		return new Computed(policy, Set.copyOf(computation.portLimitedDomains));
	}

	/**
	 * A computed policy.
	 *
	 * @param policy             the policy
	 * @param portLimitedDomains the allowed domains that the policy leaves out because they limit a host to one port,
	 *                           as the settings spell them
	 */
	record Computed(ParentPolicy policy, Set<String> portLimitedDomains)
	{
		/**
		 * Creates a computed policy.
		 *
		 * @param policy             the policy
		 * @param portLimitedDomains the allowed domains that the policy leaves out
		 */
		Computed
		{
			portLimitedDomains = Set.copyOf(portLimitedDomains);
		}
	}

	/**
	 * The elements that a list setting may hold.
	 */
	private enum ListElements
	{
		/**
		 * Strings.
		 */
		STRINGS,
		/**
		 * Paths as strings. The facts list no object among them, and an object that has a {@code path} string stands
		 * for that path.
		 */
		DENIED_PATHS,
		/**
		 * Paths, each a string or an object that has a {@code path} string.
		 */
		CREDENTIAL_FILES
	}

	/**
	 * A list setting as CAT reads it.
	 *
	 * @param strings  the strings that CAT can read
	 * @param complete {@code true} if the settings leave the list out, or CAT can read everything that it lists
	 */
	private record ListedStrings(List<String> strings, boolean complete)
	{
		/**
		 * Creates a list.
		 *
		 * @param strings  the strings that CAT can read
		 * @param complete {@code true} if CAT can read everything that the setting lists
		 */
		private ListedStrings
		{
			strings = List.copyOf(strings);
		}
	}

	/**
	 * Computes the policy.
	 *
	 * @return the policy
	 * @throws IOException   if a folder cannot be listed while matching a denied pattern
	 * @throws PolicyRefusal if a setting has a value that CAT cannot read safely
	 */
	private ParentPolicy compute() throws IOException, PolicyRefusal
	{
		for (SettingsLayer layer : layers)
		{
			if (bool(layer, false, layout.wslInheritsKey()).orElse(false))
			{
				throw new PolicyRefusal(layer.source() + " sets " + layout.wslInheritsKey() +
					", which applies Windows registry policies that CAT cannot read", SETTING_FIX);
			}
			for (String port : List.of("httpProxyPort", "socksProxyPort"))
			{
				JsonNode proxy = at(layer, "sandbox", "network", port);
				if (proxy != null && !proxy.isMissingNode())
				{
					throw new PolicyRefusal(layer.source() + " sets sandbox.network." + port + ", which sends the " +
						"session's network traffic through a proxy whose rules CAT cannot read", SETTING_FIX);
				}
			}
		}
		boolean managedDomainsOnly = anyTrue(Set.of(MANAGED), "sandbox", "network", "allowManagedDomainsOnly");
		boolean managedRulesOnly = anyTrue(Set.of(MANAGED), "allowManagedPermissionRulesOnly");
		// The release ignores some project settings when a more trusted scope forbids unsandboxed commands
		boolean projectRestricted = managedDomainsOnly ||
			anyFalse(Set.of(MANAGED, FLAG), "sandbox", "allowUnsandboxedCommands");
		// A command that the sandbox confines shows that the sandbox runs, whatever the settings say about turning it on,
		// as when a self-relaunch holds it on
		boolean enabled = sandboxEnabled(projectRestricted);
		boolean runsOnPlatform = confined || !platform.isWindows() ||
			behaviors.contains(SandboxBehavior.NATIVE_WINDOWS);
		if (!(enabled || confined) || !runsOnPlatform || !platformEnabled())
			return ParentPolicy.UNSANDBOXED;

		List<Path> writeRoots = new ArrayList<>();
		List<Path> writeDenials = new ArrayList<>();
		List<Path> readDenials = new ArrayList<>();
		List<Path> readReallowances = new ArrayList<>();
		List<Path> protectedSources = new ArrayList<>();
		if (filesystemDisabled())
		{
			// Commands may read and write every file, and nothing says that the settings files stay protected
			writeRoots.addAll(everyFile());
			return new ParentPolicy(true, writeRoots, writeDenials, readDenials, readReallowances,
				hosts(projectRestricted, managedDomainsOnly, managedRulesOnly), allowLocalBinding(projectRestricted),
				allowLocalServices(projectRestricted), protectedSources);
		}
		addWrites(writeRoots, writeDenials, projectRestricted, managedRulesOnly || managedDomainsOnly);
		addReads(readDenials, readReallowances);
		for (String inside : differences.selection().values(ClaudeReleaseFacts.BUILT_IN_HOME_WRITES))
		{
			Path folder = session.userHome().resolve(inside);
			// Claude Code drops a folder that a setting keeps commands from reading. The policy drops it even when
			// another setting lets commands read it again, which may deny more than Claude Code does.
			if (!isInsideAny(folder, readDenials))
				writeRoots.add(folder);
		}
		if (behaviors.contains(SandboxBehavior.LINKED_WORK_TREE_PROTECTION))
			addWorkTreeDenials(writeRoots, writeDenials);
		protectedSources.add(session.projectDirectory().resolve(layout.projectSettings()));
		protectedSources.add(session.projectDirectory().resolve(layout.localSettings()));
		protectedSources.add(session.configurationDirectory().resolve(layout.userSettings()));
		for (SettingsLayer layer : layers)
		{
			if (layer.scope() == FLAG && layer.file().isPresent())
				protectedSources.add(layer.file().get());
		}
		return new ParentPolicy(true, distinct(writeRoots), distinct(writeDenials), distinct(readDenials),
			distinct(readReallowances), hosts(projectRestricted, managedDomainsOnly, managedRulesOnly),
			allowLocalBinding(projectRestricted), allowLocalServices(projectRestricted), distinct(protectedSources),
			writeUncertainties);
	}

	/**
	 * Adds the paths that keep commands from changing the hooks that git runs and the configuration that it reads in a
	 * linked work tree that holds the project folder or a folder that commands may write.
	 *
	 * @param writeRoots   the folders that commands may write
	 * @param writeDenials the denied paths
	 * @throws PolicyRefusal if a git file of such a work tree cannot be read, so that its shared git folder is unknown
	 */
	private void addWorkTreeDenials(List<Path> writeRoots, List<Path> writeDenials) throws PolicyRefusal
	{
		List<Path> folders = new ArrayList<>();
		folders.add(session.projectDirectory());
		folders.addAll(writeRoots);
		for (Path folder : distinct(folders))
		{
			try
			{
				LinkedWorkTree.enclosing(folder).ifPresent(tree -> writeDenials.addAll(tree.protectedPaths()));
			}
			catch (IOException e)
			{
				throw new PolicyRefusal("CAT cannot read the git files of the work tree that holds " + folder + ", " +
					"so it does not know which git hooks commands could change: " + e.getMessage(),
					"Make those files readable, then start a new session");
			}
		}
	}

	/**
	 * Indicates whether the session's settings turn its sandbox on. The highest layer that sets {@code sandbox.enabled}
	 * decides, except that the user's {@code true} outranks the local and project settings while the managed settings
	 * or {@code --settings} may forbid unsandboxed commands and neither sets {@code sandbox.enabled}; and, in a release
	 * that skips a project's {@code false}, while they may forbid unsandboxed commands and a more trusted scope turns
	 * the sandbox on, the project's {@code false} is passed over.
	 *
	 * @param projectRestricted {@code true} if the managed settings or {@code --settings} may forbid unsandboxed
	 *                          commands
	 * @return {@code true} if the sandbox is enabled
	 * @throws PolicyRefusal if a setting has the wrong type
	 */
	private boolean sandboxEnabled(boolean projectRestricted) throws PolicyRefusal
	{
		if (behaviors.contains(SandboxBehavior.USER_ENABLE_OUTRANKS_PROJECT) && projectRestricted &&
			!trustedSetsEnabled() && anyTrue(Set.of(USER), "sandbox", "enabled"))
		{
			return true;
		}
		boolean skipsProjectDisable = behaviors.contains(SandboxBehavior.PROJECT_DISABLE_SKIPPED) &&
			projectRestricted && anyTrue(Set.of(MANAGED, FLAG, USER), "sandbox", "enabled");
		for (SettingsLayer layer : layers)
		{
			Optional<Boolean> enabled = bool(layer, true, "sandbox", "enabled");
			if (enabled.isEmpty() || (skipsProjectDisable && layer.scope() == PROJECT && !enabled.get()))
				continue;
			return enabled.get();
		}
		return false;
	}

	/**
	 * Indicates whether the managed settings or {@code --settings} set {@code sandbox.enabled}, to any value, which
	 * keeps the user's {@code true} from turning the sandbox on.
	 *
	 * @return {@code true} if one of them sets it
	 * @throws PolicyRefusal if the settings hold {@code sandbox} as a value that is not an object
	 */
	private boolean trustedSetsEnabled() throws PolicyRefusal
	{
		for (SettingsLayer layer : layers)
		{
			if (layer.scope() != MANAGED && layer.scope() != FLAG)
				continue;
			JsonNode enabled = at(layer, "sandbox", "enabled");
			if (enabled != null && !enabled.isMissingNode())
				return true;
		}
		return false;
	}

	/**
	 * Indicates whether the managed settings may let the sandbox run on the session's platform. Claude Code reads
	 * {@code sandbox.enabledPlatforms} only from the managed source that it ranks first: when that source does not set
	 * it, the sandbox may run on every platform, when it lists no platform, on none, and otherwise only on the
	 * platforms that it lists. The files of one managed folder are one source. A release that does not read the list runs
	 * the sandbox whatever it says, and a list that CAT cannot read is taken to name the platform.
	 *
	 * @return {@code false} if every managed source sets a list that leaves out the session's platform
	 * @throws PolicyRefusal if a managed source sets the list to a value that is not a list of strings
	 */
	private boolean platformEnabled() throws PolicyRefusal
	{
		if (!behaviors.contains(SandboxBehavior.ENABLED_PLATFORMS))
			return true;
		Set<String> names = ClaudeWriteGrants.enabledPlatformNames(platform);
		// Whether each source lists the platform, or empty if it sets no list
		Map<Path, Optional<Boolean>> sources = new LinkedHashMap<>();
		for (SettingsLayer layer : layers)
		{
			if (layer.scope() != MANAGED)
				continue;
			Optional<Boolean> listed = sources.getOrDefault(layer.root(), Optional.empty());
			JsonNode platforms = at(layer, "sandbox", "enabledPlatforms");
			if (platforms == null || !platforms.isMissingNode())
			{
				ListedStrings named = strings(layer, "sandbox", "enabledPlatforms");
				boolean lists = !named.complete() || named.strings().stream().anyMatch(names::contains);
				listed = Optional.of(listed.orElse(false) || lists);
			}
			sources.put(layer.root(), listed);
		}
		if (sources.isEmpty())
			return true;
		// CAT does not know which source Claude Code ranks first, so each must leave the platform out
		for (Optional<Boolean> listed : sources.values())
		{
			if (listed.orElse(true))
				return true;
		}
		return false;
	}

	/**
	 * Indicates whether the settings lift the sandbox's file restrictions.
	 *
	 * @return {@code true} if commands may read and write every file
	 * @throws PolicyRefusal if a setting has the wrong type
	 */
	private boolean filesystemDisabled() throws PolicyRefusal
	{
		boolean managedFilesystem = false;
		for (SettingsLayer layer : layers)
		{
			if (layer.scope() != MANAGED)
				continue;
			JsonNode filesystem = at(layer, "sandbox", "filesystem");
			if (filesystem == null || !filesystem.isMissingNode())
				managedFilesystem = true;
		}
		Set<SettingsScope> scopes;
		if (managedFilesystem)
			scopes = Set.of(MANAGED);
		else
			scopes = Set.of(MANAGED, FLAG, USER);
		for (SettingsLayer layer : layers)
		{
			if (!scopes.contains(layer.scope()))
				continue;
			Optional<Boolean> disabled = bool(layer, false, "sandbox", "filesystem", "disabled");
			if (disabled.isPresent())
				return disabled.get();
		}
		return false;
	}

	/**
	 * Adds the folders that commands may write, and the paths inside them that they may not.
	 *
	 * @param writeRoots        the folders
	 * @param writeDenials      the denied paths
	 * @param projectRestricted {@code true} if the release ignores some project settings
	 * @param managedRulesOnly  {@code true} if only managed permission rules grant access
	 * @throws IOException   if a folder cannot be listed while matching a denied pattern
	 * @throws PolicyRefusal if a setting has a value that CAT cannot read safely
	 */
	private void addWrites(List<Path> writeRoots, List<Path> writeDenials, boolean projectRestricted,
		boolean managedRulesOnly) throws IOException, PolicyRefusal
	{
		for (SettingsLayer layer : layers)
		{
			ListedStrings deniedWrites = strings(layer, "sandbox", "filesystem", "denyWrite");
			if (!deniedWrites.complete())
				writeUncertainties.add(WriteUncertainty.MAY_WRITE_LESS);
			for (String entry : deniedWrites.strings())
				writeDenials.addAll(paths.denied(entry, Syntax.SANDBOX, layer.root(), layer.source()));
			for (String rule : denyRules(layer))
				writeDenials.addAll(ruleDenials(rule, "Edit", layer.root(), layer.source()));
		}
		for (String rule : commandLine.deniedTools())
		{
			writeDenials.addAll(ruleDenials(rule, "Edit", session.projectDirectory(),
				"Claude Code's option --disallowedTools"));
		}

		writeRoots.add(session.projectDirectory());
		for (String directory : commandLine.addDirectories())
		{
			try
			{
				writeRoots.add(session.projectDirectory().resolve(directory).normalize());
			}
			catch (InvalidPathException _)
			{
				// No file has such a name, so the option grants no folder
			}
		}
		for (SettingsLayer layer : layers)
		{
			boolean grants = !managedRulesOnly || layer.scope() == MANAGED;
			if (grants)
			{
				for (String entry : writeGrants(layer, "permissions", "additionalDirectories"))
				{
					Optional<Path> path = paths.granted(entry, Syntax.SANDBOX, layer.root());
					if (path.isPresent())
						writeRoots.add(path.get());
				}
			}
			if (layer.scope() == PROJECT && projectRestricted)
				continue;
			for (String entry : writeGrants(layer, "sandbox", "filesystem", "allowWrite"))
			{
				Optional<Path> path = paths.granted(entry, Syntax.SANDBOX, layer.root());
				// The release ignores a project entry that would reopen a denied path
				if (path.isPresent() && (layer.scope() != PROJECT || !isInsideAny(path.get(), writeDenials)))
					writeRoots.add(path.get());
			}
			if (!grants)
				continue;
			for (String rule : writeGrants(layer, "permissions", "allow"))
			{
				Optional<String> specifier = specifier(rule, "Edit");
				if (specifier.isPresent())
				{
					Optional<Path> path = paths.granted(specifier.get(), Syntax.RULE, layer.root());
					if (path.isPresent())
						writeRoots.add(path.get());
				}
			}
		}
		writeRoots.addAll(differences.selection().values(ClaudeReleaseFacts.BUILT_IN_WRITES));
		if (session.temporaryDirectory().isPresent())
			writeRoots.add(session.temporaryDirectory().get());

		List<Path> protectedFolders = new ArrayList<>(writeRoots);
		if (behaviors.contains(SandboxBehavior.ANCESTOR_PROTECTION))
		{
			// Claude Code also protects these paths in each ancestor of the working folder and of the user's home folder
			for (Path folder = session.projectDirectory(); folder != null; folder = folder.getParent())
				protectedFolders.add(folder);
			for (Path folder = session.userHome(); folder != null; folder = folder.getParent())
				protectedFolders.add(folder);
		}
		List<String> inFolderDenials = new ArrayList<>(differences.selection().values(
			ClaudeReleaseFacts.FOLDER_WRITE_DENIALS));
		inFolderDenials.addAll(differences.selection().values(ClaudeReleaseFacts.GIT_WRITE_DENIALS));
		for (Path folder : distinct(protectedFolders))
		{
			// Claude Code also protects paths in .claude that it names only while it runs, such as the record of its
			// own writes, so the policy protects the whole folder
			writeDenials.add(folder.resolve(".claude"));
			for (String inside : inFolderDenials)
				writeDenials.add(folder.resolve(inside));
		}
		writeDenials.add(session.configurationDirectory());
		writeDenials.add(session.managedDirectory());
		writeDenials.addAll(session.otherManagedDirectories());
		for (SettingsLayer layer : layers)
		{
			if (layer.scope() == FLAG && layer.file().isPresent())
				writeDenials.add(layer.file().get());
		}
	}

	/**
	 * Returns a setting that lists what commands may write. Where CAT cannot read all of it, the policy says that
	 * commands may write more than its write roots.
	 *
	 * @param layer the settings
	 * @param keys  the keys of the setting
	 * @return the strings that CAT can read
	 * @throws PolicyRefusal if the setting has the wrong type and the session's release is scanned or unknown
	 */
	private List<String> writeGrants(SettingsLayer layer, String... keys) throws PolicyRefusal
	{
		ListedStrings grants = strings(layer, keys);
		if (!grants.complete())
			writeUncertainties.add(WriteUncertainty.MAY_WRITE_MORE);
		return grants.strings();
	}

	/**
	 * Returns the deny rules of the settings.
	 *
	 * @param layer the settings
	 * @return the rules
	 * @throws PolicyRefusal if CAT cannot read all of them, because a rule may keep commands from reading a file
	 */
	private List<String> denyRules(SettingsLayer layer) throws PolicyRefusal
	{
		return completeList(layer, ListElements.STRINGS, "permissions", "deny");
	}

	/**
	 * Adds the paths that commands may not read, and the paths inside them that they may read nonetheless.
	 *
	 * @param readDenials      the denied paths
	 * @param readReallowances the re-allowed paths
	 * @throws IOException   if a folder cannot be listed while matching a denied pattern
	 * @throws PolicyRefusal if a setting has a value that CAT cannot read safely
	 */
	private void addReads(List<Path> readDenials, List<Path> readReallowances) throws IOException, PolicyRefusal
	{
		List<Path> trustedDenials = new ArrayList<>();
		for (SettingsLayer layer : layers)
		{
			List<Path> denials = new ArrayList<>();
			List<String> deniedReads = completeList(layer, ListElements.DENIED_PATHS, "sandbox", "filesystem",
				"denyRead");
			List<String> credentialFiles = completeList(layer, ListElements.CREDENTIAL_FILES, "sandbox", "credentials",
				"files");
			for (String entry : deniedReads)
				denials.addAll(paths.denied(entry, Syntax.SANDBOX, layer.root(), layer.source()));
			for (String rule : denyRules(layer))
				denials.addAll(ruleDenials(rule, "Read", layer.root(), layer.source()));
			for (String entry : credentialFiles)
				denials.addAll(paths.denied(entry, Syntax.SANDBOX, layer.root(), layer.source()));
			readDenials.addAll(denials);
			if (layer.scope() != PROJECT)
				trustedDenials.addAll(denials);
		}
		for (String rule : commandLine.deniedTools())
		{
			List<Path> denials = ruleDenials(rule, "Read", session.projectDirectory(),
				"Claude Code's option --disallowedTools");
			readDenials.addAll(denials);
			trustedDenials.addAll(denials);
		}

		boolean managedReadsOnly = anyTrue(Set.of(MANAGED), "sandbox", "filesystem", "allowManagedReadPathsOnly");
		for (SettingsLayer layer : layers)
		{
			if (managedReadsOnly && layer.scope() != MANAGED)
				continue;
			for (String entry : strings(layer, "sandbox", "filesystem", "allowRead").strings())
			{
				Optional<Path> path = paths.granted(entry, Syntax.SANDBOX, layer.root());
				// The release ignores a project entry that would reopen a more trusted scope's denial
				if (path.isPresent() && (layer.scope() != PROJECT || !isInsideAny(path.get(), trustedDenials)))
					readReallowances.add(path.get());
			}
		}
	}

	/**
	 * Returns the hosts that commands may reach.
	 *
	 * @param projectRestricted  {@code true} if the release ignores some project settings
	 * @param managedDomainsOnly {@code true} if only managed settings allow hosts
	 * @param managedRulesOnly   {@code true} if only managed permission rules grant access
	 * @return the hosts
	 * @throws PolicyRefusal if a setting has a value that CAT cannot read safely
	 */
	private HostAccess hosts(boolean projectRestricted, boolean managedDomainsOnly, boolean managedRulesOnly)
		throws PolicyRefusal
	{
		boolean strict = anyTrue(Set.of(MANAGED, FLAG, USER), "sandbox", "network", "strictAllowlist");
		Set<String> denied = new LinkedHashSet<>();
		boolean deniesAll = false;
		List<String> deniedRules = new ArrayList<>(commandLine.deniedTools());
		for (SettingsLayer layer : layers)
		{
			ListedStrings deniedDomains = strings(layer, "sandbox", "network", "deniedDomains");
			if (!deniedDomains.complete())
				unreadableHostDenial = true;
			denied.addAll(deniedDomains.strings());
			deniedRules.addAll(denyRules(layer));
		}
		for (String rule : deniedRules)
		{
			Matcher matcher = RULE.matcher(rule.strip());
			if (!matcher.matches() || !matcher.group(1).equals("WebFetch"))
				continue;
			String specifier = matcher.group(2);
			if (specifier == null || specifier.isBlank())
				deniesAll = true;
			else if (specifier.startsWith("domain:"))
				denied.add(specifier.substring("domain:".length()));
			else
				deniesAll = true;
		}
		if (deniesAll || unreadableHostDenial)
			return HostAccess.NONE;

		Set<String> allowed = new LinkedHashSet<>();
		for (SettingsLayer layer : layers)
		{
			if (managedDomainsOnly && layer.scope() != MANAGED)
				continue;
			if (layer.scope() == PROJECT && (projectRestricted || strict))
				continue;
			allowed.addAll(strings(layer, "sandbox", "network", "allowedDomains").strings());
			if (managedRulesOnly && layer.scope() != MANAGED)
				continue;
			for (String rule : strings(layer, "permissions", "allow").strings())
			{
				Optional<String> specifier = specifier(rule, "WebFetch");
				if (specifier.isPresent() && specifier.get().startsWith("domain:"))
					allowed.add(specifier.get().substring("domain:".length()));
			}
		}
		Set<String> patterns = new LinkedHashSet<>();
		boolean everyHost = false;
		for (String pattern : allowed)
		{
			String host = pattern.strip().toLowerCase(Locale.ROOT);
			// Commands that the policy bounds reach a host on every port, which this entry does not allow
			if (PORT_PATTERN.matcher(host).matches())
			{
				portLimitedDomains.add(pattern.strip());
				continue;
			}
			// "*" lets commands reach every host; a denial leaves an unknown subset of them, so it then gives none
			if (host.equals("*"))
			{
				if (denied.isEmpty())
					everyHost = true;
				continue;
			}
			if (!HOST_PATTERN.matcher(host).matches())
				continue;
			boolean overlaps = false;
			for (String denial : denied)
			{
				if (overlap(host, denial.strip().toLowerCase(Locale.ROOT)))
				{
					overlaps = true;
					break;
				}
			}
			if (!overlaps)
				patterns.add(host);
		}
		if (everyHost)
			return HostAccess.ALL;
		if (patterns.isEmpty())
			return HostAccess.NONE;
		return HostAccess.listed(patterns);
	}

	/**
	 * Indicates whether two host patterns match a common host.
	 *
	 * @param first  a host pattern
	 * @param second another host pattern, in any form
	 * @return {@code true} if a host may match both
	 */
	private static boolean overlap(String first, String second)
	{
		if (second.equals("*"))
			return true;
		boolean firstWildcard = first.startsWith("*.");
		boolean secondWildcard = second.startsWith("*.");
		String firstName = first;
		if (firstWildcard)
			firstName = first.substring(2);
		String secondName = second;
		if (secondWildcard)
			secondName = second.substring(2);
		int port = secondName.indexOf(':');
		if (port >= 0)
			secondName = secondName.substring(0, port);
		if (firstName.equals(secondName))
			return true;
		return firstWildcard && secondName.endsWith("." + firstName) ||
			secondWildcard && firstName.endsWith("." + secondName);
	}

	/**
	 * Indicates whether commands may listen on local network addresses.
	 *
	 * @param projectRestricted {@code true} if the release ignores some project settings
	 * @return {@code true} if they may
	 * @throws PolicyRefusal if a setting has the wrong type
	 */
	private boolean allowLocalBinding(boolean projectRestricted) throws PolicyRefusal
	{
		for (SettingsLayer layer : layers)
		{
			Optional<Boolean> allow = bool(layer, false, "sandbox", "network", "allowLocalBinding");
			if (allow.isEmpty())
				continue;
			if (layer.scope() == PROJECT && allow.get() && projectRestricted)
				continue;
			return allow.get();
		}
		return false;
	}

	/**
	 * Indicates whether commands may reach the operating system's local services, such as the session bus or the
	 * Keychain. On macOS they always may, because Claude Code's Seatbelt profile lets a sandboxed command reach the
	 * Keychain's service whatever the network settings say. On Linux they may when
	 * {@code sandbox.network.allowAllUnixSockets} is true, which project settings may set only where they may set
	 * {@code allowLocalBinding}.
	 *
	 * @param projectRestricted {@code true} if the release ignores some project settings
	 * @return {@code true} if they may
	 * @throws PolicyRefusal if a setting has the wrong type
	 */
	private boolean allowLocalServices(boolean projectRestricted) throws PolicyRefusal
	{
		if (platform.isMacos())
			return true;
		if (!platform.isLinux())
			return false;
		for (SettingsLayer layer : layers)
		{
			Optional<Boolean> allow = bool(layer, false, "sandbox", "network", "allowAllUnixSockets");
			if (allow.isEmpty())
				continue;
			if (layer.scope() == PROJECT && allow.get() && projectRestricted)
				continue;
			return allow.get();
		}
		return false;
	}

	/**
	 * Returns the folders that hold every file: {@code /} on a POSIX file system and the root of each drive on Windows
	 * that holds a file system, which leaves out the drive of a card reader that has no card.
	 *
	 * @return the file system roots
	 */
	private static List<Path> everyFile()
	{
		List<Path> roots = new ArrayList<>();
		for (Path root : FileSystems.getDefault().getRootDirectories())
		{
			if (Files.isDirectory(root))
				roots.add(root);
		}
		return roots;
	}

	/**
	 * Returns the paths that a deny rule denies to a tool.
	 *
	 * @param rule         the rule
	 * @param tool         the tool, {@code Read} or {@code Edit}
	 * @param settingsRoot the root of the settings that hold the rule
	 * @param source       the source of the rule, as the user knows it
	 * @return the paths, every file system root if the rule denies the tool everywhere
	 * @throws IOException   if a folder cannot be listed while matching a denied pattern
	 * @throws PolicyRefusal if the rule names a path that CAT cannot resolve
	 */
	private List<Path> ruleDenials(String rule, String tool, Path settingsRoot, String source)
		throws IOException, PolicyRefusal
	{
		Matcher matcher = RULE.matcher(rule.strip());
		if (!matcher.matches() || !matcher.group(1).equals(tool))
			return List.of();
		String specifier = matcher.group(2);
		if (specifier == null || specifier.isBlank() || specifier.equals("**") || specifier.equals("//**"))
			return everyFile();
		if (tool.equals("Edit"))
		{
			Optional<Path> nestedRoot = requestedSessionsFolder(specifier, settingsRoot, source);
			if (nestedRoot.isPresent())
				return List.of(nestedRoot.get());
		}
		return paths.denied(specifier, Syntax.RULE, settingsRoot, source);
	}

	/**
	 * Returns the folder of all requested sessions, if the path of a rule names everything in that folder.
	 * <p>
	 * Such a rule denies the folder itself. Naming instead the files that exist in it would also deny a requested
	 * session, whose own folder lies there, the files that its folder already holds.
	 *
	 * @param specifier    the path that the rule names
	 * @param settingsRoot the root of the settings that hold the rule
	 * @param source       the source of the rule, as the user knows it
	 * @return the folder as the rule names it, or empty if the rule's path is another
	 * @throws IOException   if a folder cannot be listed while matching a pattern, or a symbolic link cannot be read
	 * @throws PolicyRefusal if the path names another user's home folder, which CAT cannot resolve
	 */
	private Optional<Path> requestedSessionsFolder(String specifier, Path settingsRoot, String source)
		throws IOException, PolicyRefusal
	{
		Path nestedRoot = NestedSessionFolders.root(session.userHome());
		if (!specifier.endsWith("/" + nestedRoot.getFileName() + "/**"))
			return Optional.empty();
		String folder = specifier.substring(0, specifier.length() - "/**".length());
		List<Path> named = paths.denied(folder, Syntax.RULE, settingsRoot, source);
		boolean namesNestedRoot = named.size() == 1 &&
			RealPaths.resolve(named.getFirst()).equals(RealPaths.resolve(nestedRoot));
		if (!namesNestedRoot)
			return Optional.empty();
		return Optional.of(named.getFirst());
	}

	/**
	 * Returns the specifier of a rule for a tool.
	 *
	 * @param rule the rule
	 * @param tool the tool
	 * @return the specifier, or empty if the rule is for another tool or has no specifier
	 */
	private static Optional<String> specifier(String rule, String tool)
	{
		Matcher matcher = RULE.matcher(rule.strip());
		if (!matcher.matches() || !matcher.group(1).equals(tool) || matcher.group(2) == null)
			return Optional.empty();
		return Optional.of(matcher.group(2));
	}

	/**
	 * Indicates whether a layer of some scopes sets a setting to {@code true}.
	 *
	 * @param scopes the scopes
	 * @param keys   the keys of the setting
	 * @return {@code true} if one does
	 * @throws PolicyRefusal if the setting has the wrong type
	 */
	private boolean anyTrue(Set<SettingsScope> scopes, String... keys) throws PolicyRefusal
	{
		for (SettingsLayer layer : layers)
		{
			if (scopes.contains(layer.scope()) && bool(layer, true, keys).orElse(false))
				return true;
		}
		return false;
	}

	/**
	 * Indicates whether a layer of some scopes sets a setting to {@code false}.
	 *
	 * @param scopes the scopes
	 * @param keys   the keys of the setting
	 * @return {@code true} if one does
	 * @throws PolicyRefusal if the setting has the wrong type
	 */
	private boolean anyFalse(Set<SettingsScope> scopes, String... keys) throws PolicyRefusal
	{
		for (SettingsLayer layer : layers)
		{
			if (scopes.contains(layer.scope()) && !bool(layer, false, keys).orElse(true))
				return true;
		}
		return false;
	}

	/**
	 * Returns a setting.
	 *
	 * @param layer the settings
	 * @param keys  the keys of the setting
	 * @return the value, a missing node if a key is absent or its value is null, or {@code null} if a key's parent is
	 *   not an object and the session's release is one that was not scanned
	 * @throws PolicyRefusal if a key's parent is not an object and the session's release is scanned or unknown
	 */
	private JsonNode at(SettingsLayer layer, String... keys) throws PolicyRefusal
	{
		JsonNode node = layer.settings();
		StringBuilder name = new StringBuilder();
		for (String key : keys)
		{
			if (!node.isObject())
			{
				wrongType(layer, name.toString(), "an object");
				return null;
			}
			if (!name.isEmpty())
				name.append('.');
			name.append(key);
			node = node.path(key);
			if (node.isNull())
				return node.path(key);
			if (node.isMissingNode())
				return node;
		}
		return node;
	}

	/**
	 * Returns a boolean setting.
	 *
	 * @param layer     the settings
	 * @param narrowest the value that gives commands the least, which stands for a value that CAT cannot read
	 * @param keys      the keys of the setting
	 * @return the value, empty if it is absent, or {@code narrowest} if CAT cannot read it and the session's release
	 *   is one that was not scanned
	 * @throws PolicyRefusal if the setting has the wrong type and the session's release is scanned or unknown
	 */
	private Optional<Boolean> bool(SettingsLayer layer, boolean narrowest, String... keys) throws PolicyRefusal
	{
		JsonNode node = at(layer, keys);
		if (node == null)
			return Optional.of(narrowest);
		if (node.isMissingNode())
			return Optional.empty();
		if (!node.isBoolean())
		{
			wrongType(layer, String.join(".", keys), "true or false");
			return Optional.of(narrowest);
		}
		return Optional.of(node.booleanValue());
	}

	/**
	 * Returns a setting that lists strings.
	 *
	 * @param layer the settings
	 * @param keys  the keys of the setting
	 * @return the strings that CAT can read
	 * @throws PolicyRefusal if the setting has the wrong type and the session's release is scanned or unknown
	 */
	private ListedStrings strings(SettingsLayer layer, String... keys) throws PolicyRefusal
	{
		return list(layer, ListElements.STRINGS, keys);
	}

	/**
	 * Returns a setting that lists strings, or paths that may be spelled as objects.
	 *
	 * @param layer    the settings
	 * @param elements the elements that the setting may hold
	 * @param keys     the keys of the setting
	 * @return the strings that CAT can read, incomplete if the setting, or a setting that holds it, has a type that
	 *   keeps CAT from reading all of it
	 * @throws PolicyRefusal if the setting has the wrong type and the session's release is scanned or unknown
	 */
	private ListedStrings list(SettingsLayer layer, ListElements elements, String... keys) throws PolicyRefusal
	{
		JsonNode node = at(layer, keys);
		if (node == null)
			return new ListedStrings(List.of(), false);
		if (node.isMissingNode())
			return new ListedStrings(List.of(), true);
		String name = String.join(".", keys);
		String expected = "a list of strings";
		if (elements == ListElements.CREDENTIAL_FILES)
			expected = "a list of paths";
		if (!node.isArray())
		{
			wrongType(layer, name, expected);
			return new ListedStrings(List.of(), false);
		}
		List<String> strings = new ArrayList<>();
		boolean complete = true;
		for (JsonNode element : node.values())
		{
			JsonNode text = element;
			if (element.isObject() && elements != ListElements.STRINGS)
				text = element.path("path");
			boolean hasListedForm = element.isString() ||
				elements == ListElements.CREDENTIAL_FILES && text.isString();
			if (!hasListedForm)
				wrongType(layer, name, expected);
			if (text.isString())
				strings.add(text.stringValue());
			else
				complete = false;
		}
		return new ListedStrings(strings, complete);
	}

	/**
	 * Returns a setting that lists what may keep commands from reading files.
	 *
	 * @param layer    the settings
	 * @param elements the elements that the setting may hold
	 * @param keys     the keys of the setting
	 * @return everything that the setting lists
	 * @throws PolicyRefusal if CAT cannot read all of the setting
	 */
	private List<String> completeList(SettingsLayer layer, ListElements elements, String... keys) throws PolicyRefusal
	{
		ListedStrings listed = list(layer, elements, keys);
		if (!listed.complete())
		{
			throw differences.refusal("CAT cannot read all of the setting " + String.join(".", keys) + " in " +
				layer.source() + ", which may keep commands from reading files", SETTING_FIX);
		}
		return listed.strings();
	}

	/**
	 * Handles a setting whose value has the wrong type.
	 *
	 * @param layer    the settings
	 * @param name     the name of the setting
	 * @param expected the type that Claude Code expects
	 * @throws PolicyRefusal if the session's release is scanned or unknown
	 */
	private void wrongType(SettingsLayer layer, String name, String expected) throws PolicyRefusal
	{
		differences.refuseOrNote("the setting " + name + " in " + layer.source() + " is not " + expected, SETTING_FIX);
	}

	/**
	 * Indicates whether a path lies inside, or is, one of some paths.
	 *
	 * @param path    a path
	 * @param folders the paths
	 * @return {@code true} if it does
	 */
	private static boolean isInsideAny(Path path, List<Path> folders)
	{
		for (Path folder : folders)
		{
			if (path.startsWith(folder))
				return true;
		}
		return false;
	}

	/**
	 * Returns each path of a list once.
	 *
	 * @param paths the paths
	 * @return the distinct paths, in their first order
	 */
	private static List<Path> distinct(List<Path> paths)
	{
		return List.copyOf(new LinkedHashSet<>(paths));
	}
}
