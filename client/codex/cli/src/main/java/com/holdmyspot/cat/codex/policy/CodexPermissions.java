package com.holdmyspot.cat.codex.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.installer.CodexReleaseFacts;
import com.holdmyspot.cat.codex.installer.CodexReleaseFacts.WorkspaceWrite;
import com.holdmyspot.cat.codex.policy.CodexConfiguration.Layer;
import com.holdmyspot.cat.codex.policy.PermissionEntry.Access;
import com.holdmyspot.cat.common.facts.VersionDifferences;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Resolves the sandbox of a Codex session from its configuration and command line.
 * <p>
 * Codex reads one of two syntaxes. The legacy one is {@code sandbox_mode} with {@code [sandbox_workspace_write]}. The
 * profile one is {@code default_permissions}, which names a built-in profile ({@code :read-only},
 * {@code :workspace} or {@code :danger-full-access}) or a {@code [permissions.<name>]} profile that may extend
 * another. {@code -s} selects the legacy syntax. Otherwise a {@code default_permissions} override selects the profile
 * syntax, and else the highest layer that sets either key decides. Without either, the session gets {@code :workspace}
 * with the legacy settings if the user's configuration decides the working directory's trust, and
 * {@code :read-only} otherwise.
 * <p>
 * A sandbox mode or built-in profile that the resolver does not know, one that a profile extends included, is refused
 * at any release. An access or a relative path that it does not know is refused where the session's release is a
 * scanned one or unknown. For another release it is noted for the session's notice and read as narrowly as the rest of
 * the configuration allows: an unknown access denies its path, and a profile's path that is relative, a special path
 * that the resolver does not know, or a path below the workspace roots where it cannot read the profile's
 * {@code workspace_roots}, could be any path. Where a {@code deny} entry names such a path, the sandbox lets the
 * commands read nothing; where a {@code deny} or {@code read} entry names it, the sandbox says that they may write less
 * than its {@code write} entries; and where a {@code write} entry names it, the entry is left out. The sandbox also
 * says that the commands may write more than its {@code write} entries after such a {@code write} entry or an unknown
 * access.
 */
public final class CodexPermissions
{
	private static final String READ_ONLY = ":read-only";
	private static final String WORKSPACE = ":workspace";
	private static final String DANGER_FULL_ACCESS = ":danger-full-access";
	/**
	 * The {@code glob_scan_max_depth} that applies when a profile sets none.
	 */
	private static final int DEFAULT_GLOB_DEPTH = 64;
	private final CodexConfiguration configuration;
	private final CodexLaunch launch;
	private final Path cwd;
	private final Map<String, String> environment;
	private final Path slashTmp;
	private final VersionDifferences differences;
	private final List<Path> workspaceRoots = new ArrayList<>();

	/**
	 * Creates a resolver.
	 *
	 * @param configuration the session's configuration
	 * @param launch        the session's command line
	 * @param cwd           the session's working directory
	 * @param environment   the environment of the session's Codex process
	 * @param slashTmp      the folder that Codex's {@code :slash_tmp} names, or {@code null} if the machine has none
	 * @param differences   the facts to read the session by, which collects the differences from them
	 */
	private CodexPermissions(CodexConfiguration configuration, CodexLaunch launch, Path cwd,
		Map<String, String> environment, Path slashTmp, VersionDifferences differences)
	{
		this.configuration = configuration;
		this.launch = launch;
		this.cwd = cwd;
		this.environment = environment;
		this.slashTmp = slashTmp;
		this.differences = differences;
	}

	/**
	 * Resolves a session's sandbox.
	 *
	 * @param configuration the session's configuration
	 * @param launch        the session's command line
	 * @param cwd           the session's working directory
	 * @param environment   the environment of the session's Codex process
	 * @param slashTmp      the folder that Codex's {@code :slash_tmp} names, or {@code null} if the machine has none
	 * @param differences   the facts to read the session by, which collects the differences from them
	 * @return the sandbox, and the name of the permissions profile that it comes from, or empty for the legacy syntax
	 *   and for a built-in profile
	 * @throws IOException   if a folder cannot be read
	 * @throws PolicyRefusal if a profile is undefined, its inheritance has a cycle, an entry cannot be resolved, or the
	 *                       command line or configuration names a sandbox mode or built-in profile that the reader does
	 *                       not know; or, where the release is scanned or unknown, the configuration names an access that
	 *                       the reader does not know, or a relative path
	 */
	public static Resolved resolve(CodexConfiguration configuration, CodexLaunch launch, Path cwd,
		Map<String, String> environment, Path slashTmp, VersionDifferences differences) throws IOException, PolicyRefusal
	{
		return new CodexPermissions(configuration, launch, cwd, environment, slashTmp, differences).resolve();
	}

	/**
	 * A resolved sandbox.
	 *
	 * @param sandbox the sandbox
	 * @param profile the name of the user permissions profile that the sandbox comes from, or empty if none
	 */
	public record Resolved(CodexSandbox sandbox, Optional<String> profile)
	{
	}

	/**
	 * Resolves the sandbox.
	 *
	 * @return the sandbox
	 * @throws IOException   if a folder cannot be read
	 * @throws PolicyRefusal as {@link #resolve(CodexConfiguration, CodexLaunch, Path, Map, Path, VersionDifferences)}
	 *                       does
	 */
	private Resolved resolve() throws IOException, PolicyRefusal
	{
		if (launch.bypassSandbox())
			return new Resolved(CodexSandbox.UNSANDBOXED, Optional.empty());
		ObjectNode merged = configuration.merged();
		workspaceRoots.add(cwd);
		for (String added : launch.addDirs())
			workspaceRoots.add(cwd.resolve(path(added, "--add-dir")).normalize());

		if (usesLegacySyntax(configuration, launch))
		{
			String mode = launch.sandboxMode().orElse(merged.path("sandbox_mode").asString(""));
			if (mode.isEmpty())
			{
				if (configuration.trustDecision())
					mode = "workspace-write";
				else
					mode = "read-only";
			}
			return switch (mode)
			{
				case "danger-full-access" -> new Resolved(CodexSandbox.UNSANDBOXED, Optional.empty());
				case "read-only" -> new Resolved(readOnly(), Optional.empty());
				case "workspace-write" -> new Resolved(workspace(true), Optional.empty());
				default -> throw unknownMode(mode);
			};
		}
		JsonNode selected = merged.path("default_permissions");
		if (!selected.isString())
		{
			if (configuration.trustDecision())
				return new Resolved(workspace(true), Optional.empty());
			return new Resolved(readOnly(), Optional.empty());
		}
		String name = selected.stringValue();
		return switch (name)
		{
			case DANGER_FULL_ACCESS -> new Resolved(CodexSandbox.UNSANDBOXED, Optional.empty());
			case READ_ONLY -> new Resolved(readOnly(), Optional.empty());
			case WORKSPACE -> new Resolved(workspace(false), Optional.empty());
			// Codex reserves names that start with ":" for its built-in profiles
			case String builtIn when builtIn.startsWith(":") && !merged.path("permissions").has(builtIn) ->
				throw unknownBuiltIn(builtIn);
			default -> new Resolved(userProfile(name), Optional.of(name));
		};
	}

	/**
	 * Returns the refusal of a session whose selected sandbox mode the reader does not know.
	 *
	 * @param mode the mode
	 * @return the refusal
	 */
	private PolicyRefusal unknownMode(String mode)
	{
		if (launch.sandboxMode().isPresent())
		{
			return differences.refusal("Codex runs with the sandbox mode \"" + mode + "\", which CAT does not know",
				"Start Codex with --sandbox read-only, workspace-write or danger-full-access, or without it, then " +
					"start a new Codex session");
		}
		return differences.refusal("the Codex configuration sets sandbox_mode = \"" + mode + "\", which CAT does not " +
			"know", "Set sandbox_mode to read-only, workspace-write or danger-full-access, then start a new Codex session");
	}

	/**
	 * Returns the refusal of a session whose {@code default_permissions} names a built-in profile that the reader does
	 * not know.
	 *
	 * @param name the profile's name
	 * @return the refusal
	 */
	private PolicyRefusal unknownBuiltIn(String name)
	{
		return differences.refusal("the Codex configuration sets default_permissions = \"" + name + "\", a built-in " +
			"permissions profile that CAT does not know", "Set default_permissions to " + READ_ONLY + ", " +
			WORKSPACE + ", " + DANGER_FULL_ACCESS + " or a profile that Codex's config.toml defines, then start a new " +
			"Codex session");
	}

	/**
	 * Returns the permissions profile that a session's {@code default_permissions} selects with the profile syntax, as
	 * {@code codex sandbox -P} takes it.
	 *
	 * @param configuration the session's configuration
	 * @param launch        the session's command line
	 * @return the profile's name, or empty if the legacy {@code sandbox_mode}, or neither syntax, selects the
	 *   session's sandbox
	 * @throws NullPointerException if any argument is null
	 */
	public static Optional<String> selectedProfile(CodexConfiguration configuration, CodexLaunch launch)
	{
		requireThat(configuration, "configuration").isNotNull();
		requireThat(launch, "launch").isNotNull();
		if (usesLegacySyntax(configuration, launch))
			return Optional.empty();
		JsonNode selected = configuration.merged().path("default_permissions");
		if (!selected.isString())
			return Optional.empty();
		return Optional.of(selected.stringValue());
	}

	/**
	 * Indicates whether a session uses the legacy syntax.
	 *
	 * @param configuration the session's configuration
	 * @param launch        the session's command line
	 * @return {@code true} for the legacy syntax, {@code false} for the profile syntax or neither
	 */
	private static boolean usesLegacySyntax(CodexConfiguration configuration, CodexLaunch launch)
	{
		if (launch.sandboxMode().isPresent())
			return true;
		for (Layer layer : configuration.layers())
		{
			if (layer.flags() && layer.values().has("default_permissions"))
				return false;
		}
		boolean legacy = false;
		for (Layer layer : configuration.layers())
		{
			if (layer.values().has("default_permissions"))
				legacy = false;
			else if (layer.values().has("sandbox_mode"))
				legacy = true;
		}
		return legacy;
	}

	/**
	 * Returns the built-in {@code :read-only} sandbox.
	 *
	 * @return the sandbox
	 */
	private CodexSandbox readOnly()
	{
		List<PermissionEntry> entries = new ArrayList<>();
		for (Path root : FileSystems.getDefault().getRootDirectories())
			entries.add(new PermissionEntry(root, Access.READ));
		return new CodexSandbox(true, entries, HostAccess.NONE, false);
	}

	/**
	 * Returns the built-in {@code :workspace} sandbox.
	 *
	 * @param legacySettings {@code true} if the {@code [sandbox_workspace_write]} settings apply, which they do when
	 *                       the legacy syntax or no syntax selects the profile, but not when
	 *                       {@code default_permissions} names it
	 * @return the sandbox
	 * @throws PolicyRefusal if a writable root is not a path
	 */
	private CodexSandbox workspace(boolean legacySettings) throws PolicyRefusal
	{
		JsonNode settings;
		if (legacySettings)
			settings = configuration.merged().path("sandbox_workspace_write");
		else
			settings = JsonNodeFactory.instance.objectNode();
		List<WorkspaceWrite> writes = differences.selection().values(CodexReleaseFacts.WORKSPACE_WRITES);
		List<Path> writeRoots = new ArrayList<>();
		if (writes.contains(WorkspaceWrite.WORKSPACE_ROOTS))
			writeRoots.addAll(workspaceRoots);
		for (JsonNode root : settings.path("writable_roots"))
			writeRoots.add(cwd.resolve(path(root.asString(""), "writable_roots")).normalize());
		List<PermissionEntry> entries = new ArrayList<>();
		for (Path root : FileSystems.getDefault().getRootDirectories())
			entries.add(new PermissionEntry(root, Access.READ));
		for (Path root : writeRoots)
			entries.add(new PermissionEntry(root, Access.WRITE));
		if (writes.contains(WorkspaceWrite.SLASH_TMP) && !settings.path("exclude_slash_tmp").asBoolean(false))
		{
			slashTmp().ifPresent(tmp -> entries.add(new PermissionEntry(tmp, Access.WRITE)));
		}
		if (writes.contains(WorkspaceWrite.TMPDIR) && !settings.path("exclude_tmpdir_env_var").asBoolean(false))
		{
			tmpdir().ifPresent(tmp -> entries.add(new PermissionEntry(tmp, Access.WRITE)));
		}
		if (settings.path("network_access").asBoolean(false))
			return new CodexSandbox(true, entries, HostAccess.ALL, true);
		return new CodexSandbox(true, entries, HostAccess.NONE, false);
	}

	/**
	 * Returns the sandbox of a {@code [permissions.<name>]} profile.
	 *
	 * @param name the profile's name
	 * @return the sandbox
	 * @throws IOException   if a folder cannot be listed
	 * @throws PolicyRefusal if the profile is undefined, its inheritance has a cycle, or an entry cannot be resolved
	 */
	private CodexSandbox userProfile(String name) throws IOException, PolicyRefusal
	{
		ProfileEntries entries = new ProfileEntries();
		ObjectNode profile = resolveProfile(name);
		addWorkspaceRoots(profile.path("workspace_roots"), entries);
		JsonNode filesystem = profile.path("filesystem");
		int globDepth = filesystem.path("glob_scan_max_depth").asInt(DEFAULT_GLOB_DEPTH);
		for (Entry<String, JsonNode> entry : filesystem.properties())
		{
			String key = entry.getKey();
			JsonNode value = entry.getValue();
			if (key.equals("glob_scan_max_depth"))
				continue;
			if (value.isObject())
			{
				for (Entry<String, JsonNode> scoped : value.properties())
					addEntries(key, scoped.getKey(), access(scoped.getValue(), entries), globDepth, entries);
			}
			else
				addEntries(key, ".", access(value, entries), globDepth, entries);
		}
		return withNetwork(entries, profile.path("network"));
	}

	/**
	 * Adds the folders that a profile's {@code workspace_roots} table turns on to the workspace roots.
	 *
	 * @param roots   the profile's {@code workspace_roots}
	 * @param entries the profile's entries, which record a workspace root that the reader cannot read
	 * @throws PolicyRefusal if a root is not a path; or if it is relative, where the release is scanned or unknown
	 */
	private void addWorkspaceRoots(JsonNode roots, ProfileEntries entries) throws PolicyRefusal
	{
		if (!roots.isMissingNode() && !roots.isObject())
			noteUnreadableWorkspaceRoots(entries);
		for (Entry<String, JsonNode> root : roots.properties())
		{
			JsonNode enabled = root.getValue();
			if (!enabled.isBoolean())
				noteUnreadableWorkspaceRoots(entries);
			else if (enabled.booleanValue())
			{
				absolutePath(root.getKey(), "workspace_roots").ifPresentOrElse(
					folder -> workspaceRoots.add(folder.normalize()), entries::addUnreadableWorkspaceRoot);
			}
		}
	}

	/**
	 * Notes a {@code workspace_roots} value that the reader cannot read, where the release is neither scanned nor
	 * unknown. A scanned release's Codex rejects such a value.
	 *
	 * @param entries the profile's entries, which record the unreadable workspace root
	 * @throws PolicyRefusal never, since a scanned or unknown release is not refused for the value
	 */
	private void noteUnreadableWorkspaceRoots(ProfileEntries entries) throws PolicyRefusal
	{
		if (!differences.selection().keepsRefusals())
		{
			differences.refuseOrNote("a Codex permissions profile gives workspace_roots a value that CAT cannot read",
				"Give workspace_roots a table of paths that are true or false, then start a new Codex session");
			entries.addUnreadableWorkspaceRoot();
		}
	}

	/**
	 * Merges a profile with the profiles that it extends, the most distant parent first.
	 *
	 * @param name the profile's name
	 * @return the merged profile
	 * @throws PolicyRefusal if a profile is undefined, the inheritance has a cycle, or a profile extends a built-in
	 *                       profile that the reader does not know
	 */
	private ObjectNode resolveProfile(String name) throws PolicyRefusal
	{
		JsonNode permissions = configuration.merged().path("permissions");
		List<JsonNode> chain = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		String next = name;
		while (true)
		{
			if (!seen.add(next))
			{
				throw new PolicyRefusal("the Codex permissions profile \"" + name + "\" extends itself",
					"Fix the profile's extends chain, then start a new Codex session");
			}
			JsonNode profile = permissions.get(next);
			if (profile == null || !profile.isObject())
				profile = builtinParent(next, name);
			chain.add(profile);
			JsonNode parent = profile.path("extends");
			if (!parent.isString())
				break;
			next = parent.stringValue();
		}
		ObjectNode merged = JsonNodeFactory.instance.objectNode();
		for (JsonNode profile : chain.reversed())
		{
			if (profile instanceof ObjectNode table)
				CodexConfiguration.mergeInto(merged, table);
		}
		return merged;
	}

	/**
	 * Returns a built-in profile in the form that a profile which extends it merges with.
	 *
	 * @param name    the built-in profile's name
	 * @param profile the profile whose chain names it
	 * @return the built-in profile's entries
	 * @throws PolicyRefusal if {@code name} is not the name of a built-in profile that the reader knows
	 */
	private ObjectNode builtinParent(String name, String profile) throws PolicyRefusal
	{
		ObjectNode parent = JsonNodeFactory.instance.objectNode();
		ObjectNode filesystem = parent.putObject("filesystem");
		filesystem.put(":root", "read");
		String undefined = "the Codex permissions profile \"" + profile + "\" is not defined, or extends \"" + name +
			"\", which is not defined";
		String fix = "Define the profile in Codex's config.toml, then start a new Codex session";
		switch (name)
		{
			case READ_ONLY ->
			{
			}
			case WORKSPACE -> addWorkspaceWrites(filesystem);
			case String builtIn when builtIn.startsWith(":") -> throw differences.refusal(undefined, fix);
			default -> throw new PolicyRefusal(undefined, fix);
		}
		return parent;
	}

	/**
	 * Adds the entries of the folders that the built-in {@code :workspace} profile writes.
	 *
	 * @param filesystem the profile's {@code filesystem} table
	 */
	private void addWorkspaceWrites(ObjectNode filesystem)
	{
		for (WorkspaceWrite write : differences.selection().values(CodexReleaseFacts.WORKSPACE_WRITES))
		{
			switch (write)
			{
				// A profile that extends this one merges its own subpaths of the workspace roots with this one
				case WORKSPACE_ROOTS -> filesystem.putObject(write.specialPath()).put(".", "write");
				case SLASH_TMP, TMPDIR -> filesystem.put(write.specialPath(), "write");
			}
		}
	}

	/**
	 * Adds the entries of one filesystem key and subpath.
	 *
	 * @param key       the key: a special path, an absolute path, or a path below {@code ~}
	 * @param subpath   the path below the key, or {@code .} for the key itself
	 * @param access    the access
	 * @param globDepth the number of folder levels that {@code **} reaches
	 * @param entries   the entries to add to
	 * @throws IOException   if a folder cannot be listed
	 * @throws PolicyRefusal if a path or pattern is not one that the file system can name or match; or if the key is a
	 *                       relative path, where the release is scanned or unknown
	 */
	private void addEntries(String key, String subpath, Access access, int globDepth, ProfileEntries entries)
		throws IOException, PolicyRefusal
	{
		List<Path> bases = new ArrayList<>();
		if (key.startsWith(":"))
		{
			switch (key)
			{
				case ":root" -> bases.addAll(rootDirectories());
				case ":workspace_roots", ":project_roots" ->
				{
					entries.addWorkspaceRootEntry(access);
					bases.addAll(workspaceRoots);
				}
				case ":tmpdir" -> tmpdir().ifPresent(bases::add);
				case ":slash_tmp" -> slashTmp().ifPresent(bases::add);
				case ":minimal" ->
				{
					// Codex ignores :minimal on Linux and macOS for writes; leaving it out is narrower
				}
				default -> noteUnknownSpecialPath(key, access, entries);
			}
		}
		else
			absolutePath(key, "filesystem").ifPresentOrElse(bases::add, () -> entries.addUnreadablePath(access));
		for (Path base : bases)
		{
			String target;
			if (subpath.equals("."))
				target = base.toString();
			else
				target = base.toString().replaceAll("/+$", "") + "/" + subpath;
			if (!GlobDenials.isGlob(target))
			{
				entries.add(path(target, "filesystem").normalize(), access);
				continue;
			}
			if (access == Access.DENY)
			{
				try
				{
					for (Path match : GlobDenials.expand(target, globDepth))
						entries.add(match, Access.DENY);
				}
				catch (IllegalArgumentException e)
				{
					throw new PolicyRefusal("the Codex filesystem pattern \"" + target + "\" is one that CAT cannot " +
						"match: " + e.getMessage(), "Write a pattern that the file system can match, then start a new " +
						"Codex session");
				}
				continue;
			}
			String subtree = target.replaceAll("/\\*\\*$", "");
			if (!GlobDenials.isGlob(subtree))
				entries.add(path(subtree, "filesystem").normalize(), access);
			// Codex does not fully enforce other read or write globs; leaving them out is narrower
		}
	}

	/**
	 * Notes a special path that the reader does not know, where the release is neither scanned nor unknown, and records
	 * it as a path that the reader cannot read. A scanned release's Codex ignores such a path with a warning.
	 *
	 * @param key     the special path
	 * @param access  the access that the profile gives the path
	 * @param entries the profile's entries
	 * @throws PolicyRefusal never, since a scanned or unknown release is not refused for the path
	 */
	private void noteUnknownSpecialPath(String key, Access access, ProfileEntries entries) throws PolicyRefusal
	{
		if (!differences.selection().keepsRefusals())
		{
			differences.refuseOrNote("a Codex permissions profile names the special path \"" + key + "\", which CAT " +
				"does not know", "Remove the path from the profile, then start a new Codex session");
			entries.addUnreadablePath(access);
		}
	}

	/**
	 * Returns the sandbox of some entries and a profile's network settings.
	 *
	 * @param entries the entries
	 * @param network the profile's {@code network} table
	 * @return the sandbox
	 */
	private CodexSandbox withNetwork(ProfileEntries entries, JsonNode network)
	{
		if (!network.path("enabled").asBoolean(false))
			return entries.toSandbox(HostAccess.NONE, false);
		JsonNode proxy = configuration.merged().path("features").path("network_proxy");
		boolean proxied = proxy.asBoolean(false) || proxy.path("enabled").asBoolean(false);
		if (!proxied)
			return entries.toSandbox(HostAccess.ALL, true);
		Set<String> allowed = new LinkedHashSet<>();
		Set<String> denied = new LinkedHashSet<>();
		for (Entry<String, JsonNode> domain : network.path("domains").properties())
		{
			Set<String> target;
			if (domain.getValue().asString("").equals("allow"))
				target = allowed;
			else
				target = denied;
			target.addAll(hostPatterns(domain.getKey()));
		}
		Set<String> kept = new LinkedHashSet<>();
		for (String pattern : allowed)
		{
			HostAccess one = HostAccess.listed(Set.of(pattern));
			boolean overlaps = false;
			for (String deny : denied)
				overlaps |= one.covers(deny) || HostAccess.listed(Set.of(deny)).covers(pattern);
			if (!overlaps)
				kept.add(pattern);
		}
		boolean allowLocalBinding = network.path("allow_local_binding").asBoolean(false);
		return entries.toSandbox(CodexAssumptions.managedProxyHosts(kept, allowLocalBinding), allowLocalBinding);
	}

	/**
	 * Returns the host patterns of a Codex domain pattern that CAT can express.
	 *
	 * @param domain a domain, {@code *.domain} for its subdomains, or {@code **.domain} for the domain and its
	 *               subdomains
	 * @return the patterns, or none if CAT cannot express the domain pattern
	 */
	private static Set<String> hostPatterns(String domain)
	{
		String normalized = domain.strip();
		if (normalized.startsWith("**."))
		{
			String name = normalized.substring(3);
			if (name.isEmpty() || name.contains("*"))
				return Set.of();
			return Set.of(name, "*." + name);
		}
		String rest = normalized;
		if (normalized.startsWith("*."))
			rest = normalized.substring(2);
		if (rest.isEmpty() || rest.contains("*"))
			return Set.of();
		return Set.of(normalized);
	}

	/**
	 * Returns the access that an entry's value names.
	 *
	 * @param value   the value
	 * @param entries the profile's entries, which record that an unknown access may let the commands write
	 * @return the access; {@code deny} for a value that names none that the reader knows
	 * @throws PolicyRefusal if the value names no access that the reader knows, where the release is scanned or unknown
	 */
	private Access access(JsonNode value, ProfileEntries entries) throws PolicyRefusal
	{
		Access access = Access.ofName(value.asString(""));
		if (access == null)
		{
			differences.refuseOrNote("a Codex permissions profile gives a path the access \"" + value + "\", which " +
				"CAT does not know", "Use read, write or none, then start a new Codex session");
			entries.addUncertainty(WriteUncertainty.MAY_WRITE_MORE);
			return Access.DENY;
		}
		return access;
	}

	/**
	 * Resolves an absolute path, or a path below the user's home that starts with {@code ~}.
	 *
	 * @param text the path
	 * @param key  the configuration key that holds it
	 * @return the absolute path, or empty if the path is relative
	 * @throws PolicyRefusal if the text is not a path; or if the path is relative, where the release is scanned or
	 *                       unknown
	 */
	private Optional<Path> absolutePath(String text, String key) throws PolicyRefusal
	{
		String home = environment.getOrDefault("HOME", "");
		if ((text.equals("~") || text.startsWith("~/")) && !home.isBlank())
			return Optional.of(path(home, "HOME").resolve(text.substring(1).replaceAll("^/+", "")));
		Path path = path(text, key);
		if (!path.isAbsolute())
		{
			differences.refuseOrNote("the Codex configuration's " + key + " names the relative path \"" + text +
				"\", which CAT cannot resolve the way Codex does", "Use an absolute path, then start a new Codex " +
				"session");
			return Optional.empty();
		}
		return Optional.of(path);
	}

	/**
	 * Parses a path.
	 *
	 * @param text the path
	 * @param key  the configuration key or option that holds it
	 * @return the path
	 * @throws PolicyRefusal if the text is not a path
	 */
	private static Path path(String text, String key) throws PolicyRefusal
	{
		try
		{
			return Path.of(text);
		}
		catch (InvalidPathException e)
		{
			throw new PolicyRefusal("the Codex " + key + " \"" + text + "\" is not a path: " + e.getReason(),
				"Fix the path, then start a new Codex session");
		}
	}

	/**
	 * Returns the file system roots.
	 *
	 * @return the roots
	 */
	private static List<Path> rootDirectories()
	{
		List<Path> roots = new ArrayList<>();
		FileSystems.getDefault().getRootDirectories().forEach(roots::add);
		return roots;
	}

	/**
	 * Returns the folder that {@code TMPDIR} names.
	 *
	 * @return the folder, or empty if {@code TMPDIR} names no absolute folder
	 */
	private Optional<Path> tmpdir()
	{
		String tmpdir = environment.getOrDefault("TMPDIR", "");
		try
		{
			Path path = Path.of(tmpdir);
			if (!tmpdir.isBlank() && path.isAbsolute())
				return Optional.of(path.normalize());
		}
		catch (InvalidPathException _)
		{
			// Codex ignores a TMPDIR that is not a path
		}
		return Optional.empty();
	}

	/**
	 * Returns the folder that {@code :slash_tmp} names.
	 *
	 * @return the folder, or empty on a machine without one
	 */
	private Optional<Path> slashTmp()
	{
		return Optional.ofNullable(slashTmp);
	}
}
