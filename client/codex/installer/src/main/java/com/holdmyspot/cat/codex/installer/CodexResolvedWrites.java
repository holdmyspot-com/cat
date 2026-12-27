package com.holdmyspot.cat.codex.installer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.installer.CodexReleaseFacts.ConfigurationLayout;
import com.holdmyspot.cat.codex.installer.CodexReleaseFacts.WorkspaceWrite;
import com.holdmyspot.cat.codex.installer.CodexWriteGrants.Launch;
import com.holdmyspot.cat.codex.installer.CodexWriteGrants.Session;
import com.holdmyspot.cat.common.WriteGrant;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Works out, the way Codex 0.172.0 does, the folders that a session's sandbox lets commands write, once CAT knows the
 * session's command line and can read every configuration file that Codex may apply.
 * <p>
 * Codex layers its configuration, lowest first: the machine-wide {@code config.toml}, the user's {@code config.toml},
 * the file of the profile that {@code -p} names, the {@code .codex/config.toml} of each folder from the project root
 * down to the working directory whose project the user's configuration trusts, the {@code -c} overrides, the
 * machine-wide {@code managed_config.toml} and, on macOS, the managed preferences. Tables merge key by key, and any
 * other value, an array included, replaces the lower layers'. A relative path in a file is relative to the file's
 * folder, one in an override to the working directory, and one in the managed preferences to Codex's home.
 * <p>
 * The session then selects its sandbox one of two ways. {@code --sandbox}, or the highest layer that sets
 * {@code sandbox_mode} and no {@code default_permissions}, selects the legacy mode, whose grants are the working
 * directory, {@code --add-dir}, {@code sandbox_workspace_write.writable_roots}, {@code /tmp} and the temporary folder.
 * Otherwise {@code default_permissions} names a built-in profile or a {@code [permissions.<name>]} profile, which may
 * extend another, and whose entries are the grants. A session that sets neither gets the workspace-write mode if the
 * user's configuration trusts its working directory, and no grant otherwise.
 * <p>
 * Codex rejects a configuration with a value of the wrong type, or a profile with an entry that it cannot read, when
 * it loads it, so the session would not start and grants nothing.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe.
 */
final class CodexResolvedWrites
{
	/**
	 * Bounds a configuration file to 1 MiB.
	 */
	private static final int MAX_BYTES = 1024 * 1024;
	/**
	 * The characters that make a path of the legacy mode a pattern.
	 */
	private static final String GLOB_CHARACTERS = "*?[{";
	/**
	 * The name of a profile whose file Codex reads.
	 */
	private static final Pattern PROFILE_NAME = Pattern.compile("[A-Za-z0-9_-]+");
	/**
	 * The sandbox modes that Codex knows.
	 */
	private static final Set<String> MODES = Set.of("read-only", "workspace-write", "danger-full-access");
	/**
	 * The key of the table that configures the workspace-write mode.
	 */
	private static final String WORKSPACE_TABLE = "sandbox_workspace_write";
	/**
	 * The key of the setting that selects a permissions profile.
	 */
	private static final String DEFAULT_PERMISSIONS = "default_permissions";
	/**
	 * The key of the setting that selects the legacy mode.
	 */
	private static final String SANDBOX_MODE = "sandbox_mode";
	/**
	 * The key of a profile's filesystem table.
	 */
	private static final String FILESYSTEM = "filesystem";
	/**
	 * The key of a profile's table of workspace roots.
	 */
	private static final String WORKSPACE_ROOTS = "workspace_roots";
	/**
	 * The mode that grants the working directory and the temporary folders.
	 */
	private static final String WORKSPACE_WRITE = "workspace-write";

	/**
	 * A configuration that Codex applies.
	 *
	 * @param source the file or override that holds it, as a setting names it
	 * @param values the content
	 * @param base   the folder that a relative path in it is relative to
	 * @param flags  {@code true} if the layer holds a {@code -c} override
	 */
	record Layer(String source, ObjectNode values, Path base, boolean flags)
	{
	}

	/**
	 * What the session's sandbox lets commands write.
	 *
	 * @param grants         the grants, each certain unless it comes from a pattern
	 * @param protectedRoots the roots of the workspace-write mode, inside which Codex protects some names
	 * @param denials        the folders that the sandbox denies
	 * @param layers         the layers that Codex applies
	 * @param workspaceWrite {@code true} if the session selects the workspace-write mode
	 */
	record Resolved(List<WriteGrant> grants, List<Path> protectedRoots, List<Path> denials, List<Layer> layers,
		boolean workspaceWrite)
	{
		/**
		 * Creates the result.
		 *
		 * @param grants         the grants, each certain unless it comes from a pattern
		 * @param protectedRoots the roots of the workspace-write mode, inside which Codex protects some names
		 * @param denials        the folders that the sandbox denies
		 * @param layers         the layers that Codex applies
		 * @param workspaceWrite {@code true} if the session selects the workspace-write mode
		 * @throws NullPointerException if any argument is null
		 */
		Resolved
		{
			grants = List.copyOf(grants);
			protectedRoots = List.copyOf(protectedRoots);
			denials = List.copyOf(denials);
			layers = List.copyOf(layers);
		}
	}

	/**
	 * A permissions profile of a chain of {@code extends}.
	 *
	 * @param name    the profile's name
	 * @param values  the profile's table
	 * @param builtIn {@code true} if Codex defines the profile
	 */
	private record Member(String name, JsonNode values, boolean builtIn)
	{
	}

	/**
	 * A path that CAT cannot work out the way Codex does.
	 */
	private static final class Unresolvable extends Exception
	{
		private static final long serialVersionUID = 0L;

		/**
		 * Creates the exception.
		 *
		 * @param message what CAT cannot work out
		 */
		private Unresolvable(String message)
		{
			super(message);
		}
	}

	private final Session session;
	private final Launch launch;
	private final List<Layer> layers = new ArrayList<>();
	private final Map<Path, WriteGrant> grants = new LinkedHashMap<>();
	private final Set<Path> protectedRoots = new LinkedHashSet<>();
	private final List<Path> denials = new ArrayList<>();
	private ObjectNode merged = TomlText.table();
	private CodexProjectTrust trust;
	private boolean workspaceWrite;

	/**
	 * Creates a resolver.
	 *
	 * @param session what CAT knows of the session
	 * @param launch  the session's command line
	 */
	private CodexResolvedWrites(Session session, Launch launch)
	{
		this.session = session;
		this.launch = launch;
	}

	/**
	 * Works out the folders that the session's sandbox lets commands write.
	 *
	 * @param session what CAT knows of the session
	 * @param launch  the session's command line
	 * @return the folders, or empty if CAT cannot read a file that Codex may apply, or cannot work out a setting the
	 *   way Codex does
	 * @throws NullPointerException if any argument is null
	 */
	static Optional<Resolved> resolve(Session session, Launch launch)
	{
		requireThat(session, "session").isNotNull();
		requireThat(launch, "launch").isNotNull();
		return new CodexResolvedWrites(session, launch).run();
	}

	/**
	 * Indicates whether a path of the legacy mode is a pattern.
	 *
	 * @param path the path
	 * @return {@code true} if it holds a wildcard
	 */
	static boolean isPattern(String path)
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
	 * @return the folder, which is {@code .} if the pattern is relative and starts with a wildcard
	 */
	static String literalAncestor(String pattern)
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
		int separator = Math.max(pattern.lastIndexOf('/', firstGlob), pattern.lastIndexOf('\\', firstGlob));
		if (separator < 0)
			return ".";
		return pattern.substring(0, separator + 1);
	}

	/**
	 * Works out the folders.
	 *
	 * @return the folders, or empty if CAT cannot work them out the way Codex does
	 */
	private Optional<Resolved> run()
	{
		try
		{
			if (!load())
				return Optional.empty();
			if (isValid())
			{
				try
				{
					if (!select())
						return Optional.empty();
				}
				catch (CodexProfileEntries.Rejected _)
				{
					clear();
				}
			}
			else
				clear();
			return Optional.of(new Resolved(new ArrayList<>(grants.values()), List.copyOf(protectedRoots),
				List.copyOf(denials), List.copyOf(layers), workspaceWrite));
		}
		catch (IOException | Unresolvable _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Drops every grant, because Codex rejects the configuration and the session would not start.
	 */
	private void clear()
	{
		grants.clear();
		protectedRoots.clear();
		denials.clear();
		workspaceWrite = false;
	}

	/**
	 * Reads the layers that Codex applies.
	 *
	 * @return {@code false} if a file or override cannot be read, or a layer holds a {@code profile} or {@code profiles}
	 *   setting, whose effect CAT does not know
	 * @throws IOException if a folder's real path cannot be read
	 */
	private boolean load() throws IOException
	{
		Path system = session.system().folder();
		Path codexHome = session.codexHome();
		ConfigurationLayout layout = CodexReleaseFacts.layout(session.selection());
		List<Layer> lower = new ArrayList<>();
		if (!addFile(session.system().config(), system, lower))
			return false;
		if (!launch.ignoreUserConfig() && !addFile(codexHome.resolve(layout.userConfiguration()), codexHome, lower))
			return false;
		if (launch.profile().isPresent())
		{
			String profile = launch.profile().get();
			if (!PROFILE_NAME.matcher(profile).matches() ||
				!addFile(codexHome.resolve(profile + layout.profileSuffix()), codexHome, lower))
			{
				return false;
			}
		}
		List<Layer> upper = new ArrayList<>();
		for (String override : launch.overrides())
		{
			Optional<Layer> layer = overrideLayer(override);
			if (layer.isEmpty())
				return false;
			upper.add(layer.get());
		}
		Optional<Path> managed = session.system().managedConfig();
		if (managed.isPresent() && !addFile(managed.get(), system, upper))
			return false;
		try
		{
			Optional<CodexManagedPreferences.Layer> preferences = CodexManagedPreferences.read(session.managedPreferences());
			preferences.ifPresent(layer -> upper.add(new Layer(layer.file().toString(), layer.values(), codexHome,
				false)));
		}
		catch (CodexManagedPreferences.Unreadable _)
		{
			return false;
		}

		List<Layer> withoutProjects = new ArrayList<>(lower);
		withoutProjects.addAll(upper);
		trust = CodexProjectTrust.of(merge(withoutProjects), session.workingDirectory());
		layers.addAll(lower);
		for (Path folder : trust.projectFolders())
		{
			Path configuration = folder.resolve(layout.projectConfiguration());
			Path dotCodex = configuration.getParent();
			if (!Files.isDirectory(dotCodex) || sameFile(dotCodex, codexHome))
				continue;
			boolean trusted = trust.trusts(folder);
			List<Layer> target = layers;
			if (!trusted)
				target = new ArrayList<>();
			// A file that CAT cannot read leaves the reading open even in a project that Codex does not trust
			if (!addFile(configuration, dotCodex, target))
				return false;
		}
		layers.addAll(upper);
		for (Layer layer : layers)
		{
			if (layer.values().has("profiles") || layer.values().has("profile"))
				return false;
		}
		merged = merge(layers);
		return true;
	}

	/**
	 * Adds the layer that a file holds, if the file exists.
	 *
	 * @param file   the file
	 * @param base   the folder that a relative path in the file is relative to
	 * @param target the layers to add to
	 * @return {@code false} if the file exists and CAT cannot read it
	 */
	private static boolean addFile(Path file, Path base, List<Layer> target)
	{
		if (!Files.isRegularFile(file))
			return true;
		try
		{
			if (Files.size(file) > MAX_BYTES)
				return false;
			JsonNode document = TomlText.tryParse(Files.readString(file, StandardCharsets.UTF_8));
			if (!(document instanceof ObjectNode values))
				return false;
			target.add(new Layer(file.toString(), values, base, false));
			return true;
		}
		catch (IOException _)
		{
			return false;
		}
	}

	/**
	 * Reads the layer that a {@code -c} override holds. Codex reads the value as TOML and falls back to a string.
	 *
	 * @param override the override, as {@code key=value}
	 * @return the layer, or empty if the override is not {@code key=value}
	 */
	private Optional<Layer> overrideLayer(String override)
	{
		int equals = override.indexOf('=');
		if (equals <= 0)
			return Optional.empty();
		String key = override.substring(0, equals).strip();
		String value = override.substring(equals + 1).strip();
		JsonNode document = TomlText.tryParse(key + " = " + value);
		if (document == null)
			document = TomlText.tryParse(key + " = " + TomlText.quote(value));
		if (document instanceof ObjectNode values)
			return Optional.of(new Layer("the -c override " + key, values, session.workingDirectory(), true));
		return Optional.empty();
	}

	/**
	 * Merges layers.
	 *
	 * @param toMerge the layers, the lowest first
	 * @return the merged values
	 */
	private static ObjectNode merge(List<Layer> toMerge)
	{
		ObjectNode result = TomlText.table();
		for (Layer layer : toMerge)
			mergeInto(result, layer.values());
		return result;
	}

	/**
	 * Merges a table into another, key by key.
	 *
	 * @param target the table that receives the values
	 * @param source the table whose values win
	 */
	static void mergeInto(ObjectNode target, ObjectNode source)
	{
		for (Entry<String, JsonNode> entry : source.properties())
		{
			JsonNode existing = target.get(entry.getKey());
			if (existing instanceof ObjectNode existingTable && entry.getValue() instanceof ObjectNode table)
				mergeInto(existingTable, table);
			else
				target.set(entry.getKey(), entry.getValue().deepCopy());
		}
	}

	/**
	 * Indicates whether two paths name the same existing file.
	 *
	 * @param first  a path
	 * @param second another path
	 * @return {@code true} if both exist and are the same file
	 * @throws IOException if a file's attributes cannot be read
	 */
	private static boolean sameFile(Path first, Path second) throws IOException
	{
		return Files.exists(first) && Files.exists(second) && Files.isSameFile(first, second);
	}

	/**
	 * Indicates whether Codex accepts the layers' settings that decide the sandbox, because it loads every layer, a
	 * profile that the session does not select included, and rejects a value of the wrong type.
	 *
	 * @return {@code true} if it accepts them
	 */
	private boolean isValid()
	{
		if (launch.sandboxMode().isPresent() && !MODES.contains(launch.sandboxMode().get()))
			return false;
		for (Layer layer : layers)
		{
			JsonNode values = layer.values();
			JsonNode mode = values.path(SANDBOX_MODE);
			if (!mode.isMissingNode() && !(mode.isString() && MODES.contains(mode.stringValue())))
				return false;
			JsonNode permissions = values.path("permissions");
			if (!permissions.isMissingNode() && !permissions.isObject())
				return false;
			for (JsonNode profile : permissions)
			{
				if (!profile.isObject())
					return false;
			}
			JsonNode table = values.path(WORKSPACE_TABLE);
			if (table.isMissingNode())
				continue;
			if (!table.isObject())
				return false;
			JsonNode roots = table.path("writable_roots");
			if (!roots.isMissingNode())
			{
				if (!roots.isArray())
					return false;
				for (JsonNode root : roots)
				{
					if (!root.isString())
						return false;
				}
			}
			for (String key : List.of("exclude_slash_tmp", "exclude_tmpdir_env_var", "network_access"))
			{
				if (table.has(key) && !table.path(key).isBoolean())
					return false;
			}
		}
		return true;
	}

	/**
	 * Works out the grants of the sandbox that the session selects.
	 *
	 * @return {@code false} if CAT cannot work out how Codex reads a setting
	 * @throws Unresolvable                  if CAT cannot work out a path the way Codex does
	 * @throws CodexProfileEntries.Rejected if Codex rejects the selected profile
	 * @throws IOException                   if a folder's real path cannot be read
	 */
	private boolean select() throws Unresolvable, CodexProfileEntries.Rejected, IOException
	{
		JsonNode selected = merged.path(DEFAULT_PERMISSIONS);
		if (!selected.isMissingNode() && !selected.isString())
			return false;
		if (usesLegacySyntax())
		{
			String mode = launch.sandboxMode().orElse(merged.path(SANDBOX_MODE).asString(""));
			if (mode.equals(WORKSPACE_WRITE))
			{
				workspaceWrite = true;
				addWorkspaceWrite();
			}
			return true;
		}
		if (selected.isMissingNode())
		{
			if (trust.trusts(session.workingDirectory()))
			{
				workspaceWrite = true;
				addWorkspaceWrite();
			}
			return true;
		}
		switch (selected.stringValue())
		{
			case ":danger-full-access", ":read-only" ->
			{
			}
			case ":workspace" -> addBuiltInWorkspace();
			default -> addUserProfile(selected.stringValue());
		}
		return true;
	}

	/**
	 * Indicates whether the session selects its sandbox the legacy way: {@code --sandbox} does, a {@code -c} override of
	 * {@code default_permissions} does not, and otherwise the highest layer that sets either key decides.
	 *
	 * @return {@code true} for the legacy mode
	 */
	private boolean usesLegacySyntax()
	{
		if (launch.sandboxMode().isPresent())
			return true;
		for (Layer layer : layers)
		{
			if (layer.flags() && layer.values().has(DEFAULT_PERMISSIONS))
				return false;
		}
		boolean legacy = false;
		for (Layer layer : layers)
		{
			if (layer.values().has(DEFAULT_PERMISSIONS))
				legacy = false;
			else if (layer.values().has(SANDBOX_MODE))
				legacy = true;
		}
		return legacy;
	}

	/**
	 * Adds the grants of the legacy workspace-write mode.
	 *
	 * @throws Unresolvable if a path cannot be worked out
	 */
	private void addWorkspaceWrite() throws Unresolvable
	{
		JsonNode settings = merged.path(WORKSPACE_TABLE);
		Path workingDirectory = session.workingDirectory();
		List<WorkspaceWrite> writes = session.selection().values(CodexReleaseFacts.WORKSPACE_WRITES);
		if (writes.contains(WorkspaceWrite.WORKSPACE_ROOTS))
		{
			add(workingDirectory, "the workspace-write mode's grant of the working directory", true);
			protectedRoots.add(workingDirectory);
		}
		Optional<Layer> rootsLayer = definingLayer(WORKSPACE_TABLE, "writable_roots");
		if (rootsLayer.isPresent())
		{
			String setting = WORKSPACE_TABLE + ".writable_roots in " + rootsLayer.get().source();
			for (JsonNode root : settings.path("writable_roots"))
				addRoot(root.stringValue(), rootsLayer.get().base(), setting);
		}
		if (writes.contains(WorkspaceWrite.SLASH_TMP) && !settings.path("exclude_slash_tmp").asBoolean(false))
		{
			session.slashTmp().ifPresent(folder -> add(folder, "the workspace-write mode's grant of /tmp", true));
			session.slashTmp().ifPresent(protectedRoots::add);
		}
		if (writes.contains(WorkspaceWrite.TMPDIR) && !settings.path("exclude_tmpdir_env_var").asBoolean(false))
		{
			tmpdir().ifPresent(folder -> add(folder, "the workspace-write mode's grant of the TMPDIR folder", true));
			tmpdir().ifPresent(protectedRoots::add);
		}
		for (String added : launch.addDirs())
		{
			Path folder = resolve(added, workingDirectory);
			add(folder, "--add-dir", true);
			protectedRoots.add(folder);
		}
	}

	/**
	 * Adds a root of the legacy mode. A pattern is a possible grant of the folder that it spells out before its first
	 * wildcard, because CAT does not know how Codex reads it.
	 *
	 * @param text    the root
	 * @param base    the folder that a relative root is relative to
	 * @param setting what grants it
	 * @throws Unresolvable if the root is not a path
	 */
	private void addRoot(String text, Path base, String setting) throws Unresolvable
	{
		boolean pattern = isPattern(text);
		String spelled = text;
		if (pattern)
			spelled = literalAncestor(text);
		Path folder = resolve(spelled, base);
		add(folder, setting, !pattern);
		if (!pattern)
			protectedRoots.add(folder);
	}

	/**
	 * Adds the grants of the built-in {@code :workspace} profile, which ignores {@code [sandbox_workspace_write]}.
	 *
	 * @throws Unresolvable if a path cannot be worked out
	 */
	private void addBuiltInWorkspace() throws Unresolvable
	{
		String profile = "the :workspace permissions profile's grant of ";
		List<WorkspaceWrite> writes = session.selection().values(CodexReleaseFacts.WORKSPACE_WRITES);
		if (writes.contains(WorkspaceWrite.WORKSPACE_ROOTS))
			add(session.workingDirectory(), profile + "the working directory", true);
		for (String added : launch.addDirs())
			add(resolve(added, session.workingDirectory()), "--add-dir", true);
		if (writes.contains(WorkspaceWrite.SLASH_TMP))
			session.slashTmp().ifPresent(folder -> add(folder, profile + "/tmp", true));
		if (writes.contains(WorkspaceWrite.TMPDIR))
			tmpdir().ifPresent(folder -> add(folder, profile + "the TMPDIR folder", true));
	}

	/**
	 * Adds the grants of a permissions profile that a configuration defines.
	 *
	 * @param name the profile's name
	 * @throws Unresolvable                  if a path cannot be worked out
	 * @throws CodexProfileEntries.Rejected if Codex rejects the profile
	 */
	private void addUserProfile(String name) throws Unresolvable, CodexProfileEntries.Rejected
	{
		ObjectNode filesystem = TomlText.table();
		ObjectNode workspaceRootTable = TomlText.table();
		Map<String, Member> memberOfKey = new LinkedHashMap<>();
		for (Member member : chain(name))
		{
			JsonNode memberFilesystem = member.values().path(FILESYSTEM);
			if (!memberFilesystem.isMissingNode() && !memberFilesystem.isObject())
				throw new CodexProfileEntries.Rejected(member.name() + " has a filesystem that is not a table");
			if (memberFilesystem instanceof ObjectNode table)
			{
				mergeInto(filesystem, table);
				for (String key : table.propertyNames())
					memberOfKey.put(key, member);
			}
			JsonNode roots = member.values().path(WORKSPACE_ROOTS);
			if (!roots.isMissingNode())
			{
				if (!(roots instanceof ObjectNode table))
					throw new CodexProfileEntries.Rejected(member.name() + " has workspace_roots that is not a table");
				for (JsonNode flag : table)
				{
					if (!flag.isBoolean())
						throw new CodexProfileEntries.Rejected(member.name() + " has a workspace root that is not a boolean");
				}
				mergeInto(workspaceRootTable, table);
			}
			JsonNode network = member.values().path("network");
			if (!network.isMissingNode() && !network.isObject())
				throw new CodexProfileEntries.Rejected(member.name() + " has a network that is not a table");
		}
		List<Path> workspaceRoots = new ArrayList<>();
		workspaceRoots.add(session.workingDirectory());
		for (String added : launch.addDirs())
			workspaceRoots.add(resolve(added, session.workingDirectory()));
		for (Entry<String, JsonNode> root : workspaceRootTable.properties())
		{
			if (root.getValue().asBoolean(false))
				workspaceRoots.add(absolute(root.getKey()));
		}
		CodexProfileEntries.Result entries = CodexProfileEntries.read(filesystem, session.userHome(), workspaceRoots,
			session.slashTmp(), tmpdir(), key -> settingOf(memberOfKey.get(key)));
		for (Entry<Path, String> write : entries.writes().entrySet())
			add(write.getKey(), write.getValue(), true);
		denials.addAll(entries.denials());
	}

	/**
	 * Returns the setting that grants a folder through a profile's entry.
	 *
	 * @param member the profile that holds the entry
	 * @return the setting
	 */
	private String settingOf(Member member)
	{
		if (member.builtIn())
			return "the built-in permissions profile " + member.name();
		String name = "permissions." + member.name() + "." + FILESYSTEM;
		Optional<Layer> layer = definingLayer("permissions", member.name(), FILESYSTEM);
		if (layer.isPresent())
			return name + " in " + layer.get().source();
		return name;
	}

	/**
	 * Returns a profile and the profiles that it extends, the most distant parent first.
	 *
	 * @param name the profile's name
	 * @return the profiles
	 * @throws Unresolvable                  if a profile extends a built-in profile that CAT does not know
	 * @throws CodexProfileEntries.Rejected if a profile is undefined or extends itself
	 */
	private List<Member> chain(String name) throws Unresolvable, CodexProfileEntries.Rejected
	{
		JsonNode permissions = merged.path("permissions");
		List<Member> chain = new ArrayList<>();
		Set<String> seen = new LinkedHashSet<>();
		String next = name;
		while (true)
		{
			if (!seen.add(next))
				throw new CodexProfileEntries.Rejected("the permissions profile " + name + " extends itself");
			JsonNode profile = permissions.get(next);
			if (profile == null || !profile.isObject())
			{
				chain.add(builtIn(next, name));
				break;
			}
			chain.add(new Member(next, profile, false));
			JsonNode parent = profile.path("extends");
			if (parent.isMissingNode())
				break;
			if (!parent.isString())
				throw new CodexProfileEntries.Rejected("the permissions profile " + next + " extends a value that " +
					"is not a name");
			next = parent.stringValue();
		}
		return chain.reversed();
	}

	/**
	 * Returns a built-in profile in the form of a profile that a configuration defines.
	 *
	 * @param name    the built-in profile's name
	 * @param profile the profile whose chain names it
	 * @return the built-in profile
	 * @throws Unresolvable                  if {@code name} is a special name that CAT does not know
	 * @throws CodexProfileEntries.Rejected if {@code name} is no profile at all
	 */
	private Member builtIn(String name, String profile) throws Unresolvable, CodexProfileEntries.Rejected
	{
		ObjectNode values = TomlText.table();
		ObjectNode filesystem = values.putObject(FILESYSTEM);
		switch (name)
		{
			case ":read-only" -> filesystem.put(":root", "read");
			case ":workspace" ->
			{
				filesystem.put(":root", "read");
				for (WorkspaceWrite write : session.selection().values(CodexReleaseFacts.WORKSPACE_WRITES))
				{
					switch (write)
					{
						case WORKSPACE_ROOTS -> filesystem.putObject(write.specialPath()).put(".", "write");
						case SLASH_TMP, TMPDIR -> filesystem.put(write.specialPath(), "write");
					}
				}
			}
			default ->
			{
				if (name.startsWith(":"))
					throw new Unresolvable("the permissions profile " + profile + " extends " + name);
				throw new CodexProfileEntries.Rejected("the permissions profile " + profile + " is not defined, or " +
					"extends " + name + ", which is not defined");
			}
		}
		return new Member(name, values, true);
	}

	/**
	 * Returns the highest layer that sets a key.
	 *
	 * @param path the key, one name for each level of tables
	 * @return the layer, or empty if none sets it
	 */
	private Optional<Layer> definingLayer(String... path)
	{
		for (Layer layer : layers.reversed())
		{
			JsonNode node = layer.values();
			for (String name : path)
				node = node.path(name);
			if (!node.isMissingNode())
				return Optional.of(layer);
		}
		return Optional.empty();
	}

	/**
	 * Returns the folder that {@code TMPDIR} names.
	 *
	 * @return the folder, or empty if {@code TMPDIR} names no absolute folder
	 */
	private Optional<Path> tmpdir()
	{
		String tmpdir = session.environment().getOrDefault("TMPDIR", "");
		if (tmpdir.isBlank())
			return Optional.empty();
		try
		{
			Path folder = Path.of(tmpdir);
			if (folder.isAbsolute())
				return Optional.of(folder.normalize());
		}
		catch (InvalidPathException _)
		{
			// Codex ignores a TMPDIR that is not a path
		}
		return Optional.empty();
	}

	/**
	 * Resolves a path of a setting: {@code ~} and {@code ~/} start at the user's home, an absolute path stands, and
	 * any other text is a path relative to the base, {@code ~user} and a variable included.
	 *
	 * @param text the path
	 * @param base the folder that a relative path is relative to
	 * @return the folder
	 * @throws Unresolvable if the text is not a path
	 */
	private Path resolve(String text, Path base) throws Unresolvable
	{
		try
		{
			if (text.equals("~") || text.startsWith("~/"))
				return session.userHome().resolve(text.substring(1).replaceAll("^/+", "")).normalize();
			Path path = Path.of(text);
			if (path.isAbsolute())
				return path.normalize();
			return base.resolve(path).normalize();
		}
		catch (InvalidPathException e)
		{
			throw new Unresolvable(text + " is not a path: " + e.getReason());
		}
	}

	/**
	 * Resolves the key of a workspace root, which Codex reads as an absolute path or one below the user's home.
	 *
	 * @param text the key
	 * @return the folder
	 * @throws Unresolvable if the key is relative, which CAT does not know how Codex reads
	 */
	private Path absolute(String text) throws Unresolvable
	{
		Path path = resolve(text, session.workingDirectory());
		if (!text.equals("~") && !text.startsWith("~/") && !Path.of(text).isAbsolute())
			throw new Unresolvable("the workspace root " + text + " is relative");
		return path;
	}

	/**
	 * Adds a grant, keeping a certain grant in preference to a possible one at the same folder.
	 *
	 * @param folder  the folder
	 * @param setting what grants it
	 * @param certain {@code true} if the grant is certain
	 */
	private void add(Path folder, String setting, boolean certain)
	{
		WriteGrant existing = grants.get(folder);
		if (existing != null && (!existing.possible() || !certain))
			return;
		grants.put(folder, new WriteGrant(folder, setting, !certain));
	}
}
