package com.holdmyspot.cat.claude.policy;

import com.holdmyspot.cat.claude.installer.ClaudeWriteGrants;
import com.holdmyspot.cat.claude.installer.LinkedWorkTree;
import com.holdmyspot.cat.claude.policy.ClaudePaths.Syntax;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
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
 * release merges and applies them. Where the release's behavior is not certain, the computed policy is narrower than
 * the session's, never wider.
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
	 * Whether the session's process started with a relaunch hold that may keep its sandbox on.
	 */
	private final RelaunchHold relaunchHold;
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
	 * Creates a computation.
	 *
	 * @param layers      the settings, from the highest precedence to the lowest
	 * @param commandLine the command line
	 * @param session     the session
	 * @param platform    the platform that the session runs on
	 * @param relaunchHold whether the session's process started with a relaunch hold that may keep its sandbox on
	 */
	private ClaudePolicyComputation(List<SettingsLayer> layers, ClaudeCommandLine commandLine, ClaudeSession session,
		Platform platform, RelaunchHold relaunchHold)
	{
		this.layers = layers;
		this.platform = platform;
		this.relaunchHold = relaunchHold;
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
	 * @param relaunchHold whether the session's process started with a relaunch hold that may keep its sandbox on
	 * @return the policy, and the allowed domains that it leaves out because they limit a host to one port
	 * @throws IOException   if a folder cannot be listed while matching a denied pattern
	 * @throws PolicyRefusal if a setting has a value that CAT cannot read safely, the settings may turn on Claude Code's
	 *                       sandbox on native Windows, a relaunch hold, or an environment that the operating system
	 *                       does not report, may keep the sandbox on while the settings turn it off, or a git file
	 *                       of a work tree that holds the project folder or a folder that commands may write cannot
	 *                       be read
	 */
	static Computed compute(List<SettingsLayer> layers, ClaudeCommandLine commandLine, ClaudeSession session,
		Platform platform, RelaunchHold relaunchHold) throws IOException, PolicyRefusal
	{
		ClaudePolicyComputation computation = new ClaudePolicyComputation(List.copyOf(layers), commandLine, session,
			platform, relaunchHold);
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
			if (bool(layer, ClaudeRelease.WSL_INHERITS_WINDOWS_SETTINGS).orElse(false))
			{
				throw new PolicyRefusal(layer.source() + " sets " + ClaudeRelease.WSL_INHERITS_WINDOWS_SETTINGS +
					", which applies Windows registry policies that CAT cannot read", SETTING_FIX);
			}
			for (String port : List.of("httpProxyPort", "socksProxyPort"))
			{
				if (!at(layer, "sandbox", "network", port).isMissingNode())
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
		boolean enabled = sandboxEnabled(projectRestricted);
		if (!platformEnabled())
			return ParentPolicy.UNSANDBOXED;
		if (!enabled)
		{
			// Whether a hold keeps the sandbox on also depends on a switch that Claude Code's servers set
			if (relaunchHold == RelaunchHold.HELD && !trustedSetsEnabled())
			{
				throw new PolicyRefusal("the session's Claude Code process started with " +
					ClaudeRelease.RELAUNCH_SANDBOX_HOLD + " set, which Claude Code sets when it restarts itself and " +
					"which may keep its sandbox on although the session's settings turn it off, so CAT does not know " +
					"whether the session has a sandbox", "Start a new Claude Code session");
			}
			if (relaunchHold == RelaunchHold.UNKNOWN && !trustedSetsEnabled())
			{
				throw new PolicyRefusal("the operating system does not report the environment that the session's " +
					"Claude Code process started with, so CAT cannot tell whether it started with " +
					ClaudeRelease.RELAUNCH_SANDBOX_HOLD + " set, which Claude Code sets when it restarts itself and " +
					"which may keep its sandbox on although the session's settings turn it off",
					"Start a new Claude Code session with --settings '{\"sandbox\": {\"enabled\": false}}', " +
						"whose setting outranks " + ClaudeRelease.RELAUNCH_SANDBOX_HOLD);
			}
			return ParentPolicy.UNSANDBOXED;
		}
		if (platform.isWindows())
		{
			// Whether Claude Code runs its Windows sandbox also depends on a switch that its servers set
			throw new PolicyRefusal("the session's settings turn on Claude Code's sandbox, which Claude Code may run " +
				"on native Windows, and CAT cannot read yet what Claude Code's Windows sandbox lets commands do",
				"Start Claude Code in WSL2, whose sandbox CAT reads, or set sandbox.enabled to false and start a new " +
					"session, which then runs without a sandbox");
		}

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
		for (String inside : ClaudeRelease.BUILT_IN_HOME_WRITES)
		{
			Path folder = session.userHome().resolve(inside);
			// Claude Code drops a folder that a setting keeps commands from reading. The policy drops it even when
			// another setting lets commands read it again, which may deny more than Claude Code does.
			if (!isInsideAny(folder, readDenials))
				writeRoots.add(folder);
		}
		addWorkTreeDenials(writeRoots, writeDenials);
		Path projectSettings = session.projectDirectory().resolve(".claude");
		protectedSources.add(projectSettings.resolve("settings.json"));
		protectedSources.add(projectSettings.resolve("settings.local.json"));
		protectedSources.add(session.configurationDirectory().resolve("settings.json"));
		for (SettingsLayer layer : layers)
		{
			if (layer.scope() == FLAG && layer.file().isPresent())
				protectedSources.add(layer.file().get());
		}
		return new ParentPolicy(true, distinct(writeRoots), distinct(writeDenials), distinct(readDenials),
			distinct(readReallowances), hosts(projectRestricted, managedDomainsOnly, managedRulesOnly),
			allowLocalBinding(projectRestricted), allowLocalServices(projectRestricted), distinct(protectedSources));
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
	 * or {@code --settings} may forbid unsandboxed commands and neither sets {@code sandbox.enabled}.
	 *
	 * @param projectRestricted {@code true} if the managed settings or {@code --settings} may forbid unsandboxed
	 *                          commands
	 * @return {@code true} if the sandbox is enabled
	 * @throws PolicyRefusal if a setting has the wrong type
	 */
	private boolean sandboxEnabled(boolean projectRestricted) throws PolicyRefusal
	{
		if (projectRestricted && !trustedSetsEnabled() && anyTrue(Set.of(USER), "sandbox", "enabled"))
			return true;
		for (SettingsLayer layer : layers)
		{
			Optional<Boolean> enabled = bool(layer, "sandbox", "enabled");
			if (enabled.isPresent())
				return enabled.get();
		}
		return false;
	}

	/**
	 * Indicates whether the managed settings or {@code --settings} set {@code sandbox.enabled}, to any value, which
	 * keeps the user's {@code true} and a relaunch hold from turning the sandbox on.
	 *
	 * @return {@code true} if one of them sets it
	 * @throws PolicyRefusal if the settings hold {@code sandbox} as a value that is not an object
	 */
	private boolean trustedSetsEnabled() throws PolicyRefusal
	{
		for (SettingsLayer layer : layers)
		{
			if ((layer.scope() == MANAGED || layer.scope() == FLAG) && !at(layer, "sandbox", "enabled").isMissingNode())
				return true;
		}
		return false;
	}

	/**
	 * Indicates whether the managed settings may let the sandbox run on the session's platform. Claude Code reads
	 * {@code sandbox.enabledPlatforms} only from the managed source that it ranks first: when that source does not set
	 * it, the sandbox may run on every platform, when it lists no platform, on none, and otherwise only on the
	 * platforms that it lists. The files of one managed folder are one source.
	 *
	 * @return {@code false} if every managed source sets a list that leaves out the session's platform
	 * @throws PolicyRefusal if a managed source sets the list to a value that is not a list of strings
	 */
	private boolean platformEnabled() throws PolicyRefusal
	{
		Set<String> names = ClaudeWriteGrants.enabledPlatformNames(platform);
		// Whether each source lists the platform, or empty if it sets no list
		Map<Path, Optional<Boolean>> sources = new LinkedHashMap<>();
		for (SettingsLayer layer : layers)
		{
			if (layer.scope() != MANAGED)
				continue;
			Optional<Boolean> listed = sources.getOrDefault(layer.root(), Optional.empty());
			if (!at(layer, "sandbox", "enabledPlatforms").isMissingNode())
			{
				boolean lists = strings(layer, "sandbox", "enabledPlatforms").stream().anyMatch(names::contains);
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
			if (layer.scope() == MANAGED && !at(layer, "sandbox", "filesystem").isMissingNode())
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
			Optional<Boolean> disabled = bool(layer, "sandbox", "filesystem", "disabled");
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
			for (String entry : strings(layer, "sandbox", "filesystem", "denyWrite"))
				writeDenials.addAll(paths.denied(entry, Syntax.SANDBOX, layer.root(), layer.source()));
			for (String rule : strings(layer, "permissions", "deny"))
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
				for (String entry : strings(layer, "permissions", "additionalDirectories"))
				{
					Optional<Path> path = paths.granted(entry, Syntax.SANDBOX, layer.root());
					if (path.isPresent())
						writeRoots.add(path.get());
				}
			}
			if (layer.scope() == PROJECT && projectRestricted)
				continue;
			for (String entry : strings(layer, "sandbox", "filesystem", "allowWrite"))
			{
				Optional<Path> path = paths.granted(entry, Syntax.SANDBOX, layer.root());
				// The release ignores a project entry that would reopen a denied path
				if (path.isPresent() && (layer.scope() != PROJECT || !isInsideAny(path.get(), writeDenials)))
					writeRoots.add(path.get());
			}
			if (!grants)
				continue;
			for (String rule : strings(layer, "permissions", "allow"))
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
		writeRoots.addAll(ClaudeRelease.BUILT_IN_WRITES);
		if (session.temporaryDirectory().isPresent())
			writeRoots.add(session.temporaryDirectory().get());

		List<Path> protectedFolders = new ArrayList<>(writeRoots);
		// Claude Code also protects these paths in each ancestor of the working folder and of the user's home folder
		for (Path folder = session.projectDirectory(); folder != null; folder = folder.getParent())
			protectedFolders.add(folder);
		for (Path folder = session.userHome(); folder != null; folder = folder.getParent())
			protectedFolders.add(folder);
		for (Path folder : distinct(protectedFolders))
		{
			// Claude Code also protects paths in .claude that it names only while it runs, such as the record of its
			// own writes, so the policy protects the whole folder
			writeDenials.add(folder.resolve(".claude"));
			for (String inside : ClaudeRelease.FOLDER_WRITE_DENIALS)
				writeDenials.add(folder.resolve(inside));
			for (String inside : ClaudeRelease.GIT_WRITE_DENIALS)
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
			for (String entry : strings(layer, "sandbox", "filesystem", "denyRead"))
				denials.addAll(paths.denied(entry, Syntax.SANDBOX, layer.root(), layer.source()));
			for (String rule : strings(layer, "permissions", "deny"))
				denials.addAll(ruleDenials(rule, "Read", layer.root(), layer.source()));
			for (String entry : credentialFiles(layer))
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
			for (String entry : strings(layer, "sandbox", "filesystem", "allowRead"))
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
			denied.addAll(strings(layer, "sandbox", "network", "deniedDomains"));
			deniedRules.addAll(strings(layer, "permissions", "deny"));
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
		if (deniesAll)
			return HostAccess.NONE;

		Set<String> allowed = new LinkedHashSet<>();
		for (SettingsLayer layer : layers)
		{
			if (managedDomainsOnly && layer.scope() != MANAGED)
				continue;
			if (layer.scope() == PROJECT && (projectRestricted || strict))
				continue;
			allowed.addAll(strings(layer, "sandbox", "network", "allowedDomains"));
			if (managedRulesOnly && layer.scope() != MANAGED)
				continue;
			for (String rule : strings(layer, "permissions", "allow"))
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
			Optional<Boolean> allow = bool(layer, "sandbox", "network", "allowLocalBinding");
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
			Optional<Boolean> allow = bool(layer, "sandbox", "network", "allowAllUnixSockets");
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
		return paths.denied(specifier, Syntax.RULE, settingsRoot, source);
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
	 * Returns the credential files that the settings keep from commands.
	 *
	 * @param layer the settings
	 * @return the paths of the files
	 * @throws PolicyRefusal if the setting has the wrong type
	 */
	private static List<String> credentialFiles(SettingsLayer layer) throws PolicyRefusal
	{
		JsonNode files = at(layer, "sandbox", "credentials", "files");
		if (files.isMissingNode())
			return List.of();
		if (!files.isArray())
			throw wrongType(layer, "sandbox.credentials.files", "a list");
		List<String> paths = new ArrayList<>();
		for (JsonNode file : files.values())
		{
			JsonNode path = file;
			if (file.isObject())
				path = file.path("path");
			if (!path.isString())
				throw wrongType(layer, "sandbox.credentials.files", "a list of paths");
			paths.add(path.stringValue());
		}
		return paths;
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
			if (scopes.contains(layer.scope()) && bool(layer, keys).orElse(false))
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
			if (scopes.contains(layer.scope()) && !bool(layer, keys).orElse(true))
				return true;
		}
		return false;
	}

	/**
	 * Returns a setting.
	 *
	 * @param layer the settings
	 * @param keys  the keys of the setting
	 * @return the value, or a missing node if a key is absent or its value is null
	 * @throws PolicyRefusal if a key's parent is not an object
	 */
	private static JsonNode at(SettingsLayer layer, String... keys) throws PolicyRefusal
	{
		JsonNode node = layer.settings();
		StringBuilder name = new StringBuilder();
		for (String key : keys)
		{
			if (!node.isObject())
				throw wrongType(layer, name.toString(), "an object");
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
	 * @param layer the settings
	 * @param keys  the keys of the setting
	 * @return the value, or empty if it is absent
	 * @throws PolicyRefusal if the setting has the wrong type
	 */
	private static Optional<Boolean> bool(SettingsLayer layer, String... keys) throws PolicyRefusal
	{
		JsonNode node = at(layer, keys);
		if (node.isMissingNode())
			return Optional.empty();
		if (!node.isBoolean())
			throw wrongType(layer, String.join(".", keys), "true or false");
		return Optional.of(node.booleanValue());
	}

	/**
	 * Returns a setting that lists strings.
	 *
	 * @param layer the settings
	 * @param keys  the keys of the setting
	 * @return the strings, empty if the setting is absent
	 * @throws PolicyRefusal if the setting has the wrong type
	 */
	private static List<String> strings(SettingsLayer layer, String... keys) throws PolicyRefusal
	{
		JsonNode node = at(layer, keys);
		if (node.isMissingNode())
			return List.of();
		if (!node.isArray())
			throw wrongType(layer, String.join(".", keys), "a list of strings");
		List<String> strings = new ArrayList<>();
		for (JsonNode element : node.values())
		{
			if (!element.isString())
				throw wrongType(layer, String.join(".", keys), "a list of strings");
			strings.add(element.stringValue());
		}
		return strings;
	}

	/**
	 * Returns the refusal of a setting whose value has the wrong type.
	 *
	 * @param layer    the settings
	 * @param name     the name of the setting
	 * @param expected the type that the release expects
	 * @return the refusal
	 */
	private static PolicyRefusal wrongType(SettingsLayer layer, String name, String expected)
	{
		return new PolicyRefusal("the setting " + name + " in " + layer.source() + " is not " + expected,
			SETTING_FIX);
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
