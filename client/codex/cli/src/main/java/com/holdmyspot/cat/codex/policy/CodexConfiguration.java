package com.holdmyspot.cat.codex.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.installer.CodexProjectTrust;
import com.holdmyspot.cat.codex.installer.CodexReleaseFacts;
import com.holdmyspot.cat.codex.installer.CodexReleaseFacts.ConfigurationLayout;
import com.holdmyspot.cat.codex.installer.CodexReleaseFacts.ConfigurationScope;
import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.common.facts.VersionDifferences;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * The configuration layers of a Codex session, merged the way Codex merges them.
 * <p>
 * The layers are the machine's configuration file, the user's configuration file, the profile file that {@code -p}
 * selects, the configuration files of trusted project folders from the project root down to the working directory,
 * the {@code -c} overrides, and the machine's managed configuration file. The facts of the session's release give the
 * names of the files and which layer overrides which. Tables merge key by key; other values replace those of lower
 * layers.
 *
 * @param layers          the layers that exist, the lowest first
 * @param merged          the merged values
 * @param trustDecision   {@code true} if the user's configuration trusts or distrusts the working directory
 * @param sources         the files that the layers and the requirements come from
 * @param possibleSources each file that a layer or the requirements come from if it exists: the files of
 *                        {@code sources} and those that do not exist, whose creation would change the configuration
 * @param projectSources  the files of {@code possibleSources} that are configuration files of trusted project folders
 */
public record CodexConfiguration(List<Layer> layers, ObjectNode merged, boolean trustDecision, List<Path> sources,
	List<Path> possibleSources, List<Path> projectSources)
{
	private static final TomlMapper TOML = TomlMapper.builder().build();
	/**
	 * The requirements keys that can change the sandbox, which the reader does not interpret.
	 */
	private static final Set<String> SANDBOX_REQUIREMENTS = Set.of("allowed_sandbox_modes",
		"allowed_permission_profiles", "default_permissions", "remote_sandbox_config", "experimental_network",
		"permissions");
	/**
	 * The names that {@code -p} accepts.
	 */
	private static final Pattern PROFILE_NAME = Pattern.compile("[A-Za-z0-9_-]+");

	/**
	 * Creates a configuration.
	 *
	 * @param layers          the layers that exist, the lowest first
	 * @param merged          the merged values
	 * @param trustDecision   {@code true} if the user's configuration trusts or distrusts the working directory
	 * @param sources         the files that the layers and the requirements come from
	 * @param possibleSources each file that a layer or the requirements come from if it exists
	 * @param projectSources  the files of {@code possibleSources} that are configuration files of trusted project
	 *                        folders
	 * @throws NullPointerException if any argument is null
	 */
	public CodexConfiguration
	{
		layers = List.copyOf(layers);
		requireThat(merged, "merged").isNotNull();
		sources = List.copyOf(sources);
		possibleSources = List.copyOf(possibleSources);
		projectSources = List.copyOf(projectSources);
	}

	/**
	 * A configuration layer.
	 *
	 * @param values the layer's values, with relative paths resolved
	 * @param flags  {@code true} if the layer holds the {@code -c} overrides
	 * @param file   the layer's file, or empty for the {@code -c} overrides
	 */
	public record Layer(ObjectNode values, boolean flags, Optional<Path> file)
	{
		/**
		 * Creates a layer.
		 *
		 * @param values the layer's values, with relative paths resolved
		 * @param flags  {@code true} if the layer holds the {@code -c} overrides
		 * @param file   the layer's file, or empty for the {@code -c} overrides
		 * @throws NullPointerException if any argument is null
		 */
		public Layer
		{
			requireThat(values, "values").isNotNull();
			requireThat(file, "file").isNotNull();
		}
	}

	/**
	 * Loads a session's configuration.
	 *
	 * @param systemFiles the machine-wide files
	 * @param codexHome   Codex's home
	 * @param cwd         the session's working directory
	 * @param launch      the session's command line
	 * @param differences the facts to read the session by, which collects the differences from them: a profile name
	 *                    that names no file of its own, whose file is read, and an override that is not
	 *                    {@code key=value}, which is left out
	 * @return the configuration
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if a file cannot be parsed or the requirements constrain the sandbox in a way that the
	 *                       reader does not interpret; or, where the release is scanned or unknown, the profile's name
	 *                       or an override is malformed
	 */
	public static CodexConfiguration load(CodexSystemFiles systemFiles, Path codexHome, Path cwd, CodexLaunch launch,
		VersionDifferences differences) throws IOException, PolicyRefusal
	{
		ConfigurationLayout layout = CodexReleaseFacts.layout(differences.selection());
		List<Path> sources = new ArrayList<>();
		List<Path> possibleSources = new ArrayList<>();
		CodexSystemFolder system = systemFiles.system();
		Optional<String> unsure = system.fallbackCause();
		if (unsure.isPresent())
		{
			throw new PolicyRefusal("CAT cannot tell where Codex reads its machine-wide files from: " + unsure.get(),
				"Set the ProgramData environment variable to the absolute program data folder, such as " +
					"C:\\ProgramData, then start a new Codex session");
		}
		Path requirements;
		try
		{
			requirements = system.requirements();
		}
		catch (IOException e)
		{
			throw new PolicyRefusal("CAT cannot tell where Codex reads its requirements file from: " + e.getMessage(),
				"Make the registry value readable, or remove it, then start a new Codex session");
		}
		Optional<ObjectNode> requirementValues = readFile(requirements, sources, possibleSources);
		if (requirementValues.isPresent())
			requireUninterpretedRequirements(requirements, requirementValues.get());

		Map<ConfigurationScope, List<Layer>> scopes = new EnumMap<>(ConfigurationScope.class);
		for (ConfigurationScope scope : ConfigurationScope.values())
			scopes.put(scope, new ArrayList<>());
		addFileLayer(system.config(), system.folder(), scopes.get(ConfigurationScope.SYSTEM), sources, possibleSources);
		if (!launch.ignoreUserConfig())
		{
			addFileLayer(codexHome.resolve(layout.userConfiguration()), codexHome, scopes.get(ConfigurationScope.USER),
				sources, possibleSources);
		}
		if (launch.profile().isPresent())
		{
			String profile = launch.profile().get();
			if (!PROFILE_NAME.matcher(profile).matches())
			{
				differences.refuseOrNote("Codex runs with the profile \"" + profile + "\", whose file CAT cannot " +
					"find", "Name a profile of letters, digits, \"_\" and \"-\", then start a new Codex session");
			}
			addFileLayer(codexHome.resolve(profile + layout.profileSuffix()), codexHome,
				scopes.get(ConfigurationScope.PROFILE), sources, possibleSources);
		}
		Layer flags = new Layer(overrideLayer(launch.overrides(), cwd, differences), true, Optional.empty());
		scopes.get(ConfigurationScope.COMMAND_LINE).add(flags);
		Optional<Path> managed = system.managedConfig();
		if (managed.isPresent())
		{
			addFileLayer(managed.get(), system.folder(), scopes.get(ConfigurationScope.MANAGED), sources,
				possibleSources);
		}

		// No project layer is loaded yet: the other layers decide which project folders are trusted
		ObjectNode beforeProjects = merge(inOrder(layout, scopes));
		CodexProjectTrust trust = CodexProjectTrust.of(beforeProjects, cwd);
		List<Path> projectSources = new ArrayList<>();
		for (Path folder : trust.projectFolders())
		{
			Path file = folder.resolve(layout.projectConfiguration());
			Path base = file.getParent();
			if (sameFile(base, codexHome) || !trust.trusts(folder))
				continue;
			Optional<ObjectNode> values = readFile(file, sources, possibleSources);
			projectSources.add(file);
			if (values.isEmpty())
				continue;
			resolveRelativePaths(values.get(), base);
			scopes.get(ConfigurationScope.PROJECT).add(new Layer(values.get(), false, Optional.of(file)));
		}
		List<Layer> layers = inOrder(layout, scopes);
		return new CodexConfiguration(layers, merge(layers), trust.decides(cwd), sources, possibleSources,
			projectSources);
	}

	/**
	 * Returns the layers in the order in which Codex applies them.
	 *
	 * @param layout which scope of the configuration overrides which
	 * @param scopes the layers of each scope
	 * @return the layers, the lowest first
	 */
	private static List<Layer> inOrder(ConfigurationLayout layout, Map<ConfigurationScope, List<Layer>> scopes)
	{
		List<Layer> layers = new ArrayList<>();
		for (ConfigurationScope scope : layout.scopesLowestFirst())
			layers.addAll(scopes.get(scope));
		return layers;
	}

	/**
	 * Refuses requirements that constrain the sandbox.
	 *
	 * @param file   the requirements file
	 * @param values its values
	 * @throws PolicyRefusal if the requirements constrain the sandbox
	 */
	private static void requireUninterpretedRequirements(Path file, ObjectNode values) throws PolicyRefusal
	{
		for (String key : values.propertyNames())
		{
			boolean proxyFeature = (key.equals("features") || key.equals("feature_requirements")) &&
				values.path(key).has("network_proxy");
			if (SANDBOX_REQUIREMENTS.contains(key) || proxyFeature)
			{
				throw new PolicyRefusal("the Codex requirements file " + file + " sets \"" + key + "\", which " +
					"changes the session's sandbox in a way that CAT does not read", "Ask the administrator who " +
					"manages Codex on this machine to remove \"" + key + "\" from " + file + ", or run CAT from a " +
					"Codex installation without it");
			}
		}
	}

	/**
	 * Adds the layer of a configuration file if the file exists.
	 *
	 * @param file            the file
	 * @param base            the folder that the file's relative paths are relative to
	 * @param layers          the layers to add to
	 * @param sources         the source files, which the file joins if it exists
	 * @param possibleSources the possible source files, which the file joins
	 * @throws IOException   if the file cannot be read
	 * @throws PolicyRefusal if the file cannot be parsed
	 */
	private static void addFileLayer(Path file, Path base, List<Layer> layers, List<Path> sources,
		List<Path> possibleSources) throws IOException, PolicyRefusal
	{
		Optional<ObjectNode> values = readFile(file, sources, possibleSources);
		if (values.isEmpty())
			return;
		resolveRelativePaths(values.get(), base);
		layers.add(new Layer(values.get(), false, Optional.of(file)));
	}

	/**
	 * Reads a TOML file if it exists.
	 *
	 * @param file            the file
	 * @param sources         the source files, which the file joins if it exists
	 * @param possibleSources the possible source files, which the file joins
	 * @return the file's values, or empty if it does not exist
	 * @throws IOException   if the file cannot be read
	 * @throws PolicyRefusal if the file cannot be parsed
	 */
	private static Optional<ObjectNode> readFile(Path file, List<Path> sources, List<Path> possibleSources)
		throws IOException, PolicyRefusal
	{
		possibleSources.add(file);
		if (!Files.exists(file))
			return Optional.empty();
		sources.add(file);
		String text = Files.readString(file);
		try
		{
			JsonNode values = TOML.readTree(text);
			if (values instanceof ObjectNode table)
				return Optional.of(table);
			return Optional.of(JsonNodeFactory.instance.objectNode());
		}
		catch (JacksonException e)
		{
			throw new PolicyRefusal("CAT cannot parse the Codex configuration file " + file + ": " +
				e.getOriginalMessage(), "Fix the file so that it is valid TOML, then start a new Codex session");
		}
	}

	/**
	 * Builds the layer of the {@code -c} overrides.
	 *
	 * @param overrides   the overrides, in {@code key=value} form
	 * @param cwd         the folder that relative paths are relative to
	 * @param differences the facts to read the session by, which collects the differences from them
	 * @return the layer's values
	 * @throws PolicyRefusal if an override has no {@code =} or no key, where the release is scanned or unknown
	 */
	private static ObjectNode overrideLayer(List<String> overrides, Path cwd, VersionDifferences differences)
		throws PolicyRefusal
	{
		ObjectNode root = JsonNodeFactory.instance.objectNode();
		for (String override : overrides)
		{
			int equals = override.indexOf('=');
			String key;
			if (equals < 0)
				key = "";
			else
				key = override.substring(0, equals).strip();
			if (key.isEmpty())
			{
				differences.refuseOrNote("Codex runs with the override \"-c " + override + "\", which is not " +
					"key=value", "Start Codex without that override, then start a new Codex session");
				continue;
			}

			if (key.equals("use_legacy_landlock"))
				key = "features.use_legacy_landlock";
			applyOverride(root, key, overrideValue(override.substring(equals + 1).strip()));
		}
		resolveRelativePaths(root, cwd);
		return root;
	}

	/**
	 * Parses an override's value the way Codex does: as a TOML value, or else as a string without its quotes.
	 *
	 * @param raw the text after the {@code =}
	 * @return the value
	 */
	private static JsonNode overrideValue(String raw)
	{
		try
		{
			JsonNode wrapped = TOML.readTree("_x_ = " + raw);
			JsonNode value = wrapped.get("_x_");
			if (value != null)
				return value;
		}
		catch (JacksonException _)
		{
			// Codex reads a value that is not TOML as a string
		}
		String trimmed = raw.replaceAll("^[\"']+|[\"']+$", "");
		return JsonNodeFactory.instance.stringNode(trimmed);
	}

	/**
	 * Sets a dotted key, creating the tables on its way. A feature that is a table takes a {@code true} or
	 * {@code false} value as its {@code enabled} key.
	 *
	 * @param root  the layer
	 * @param key   the dotted key
	 * @param value the value
	 */
	private static void applyOverride(ObjectNode root, String key, JsonNode value)
	{
		String[] segments = key.split("\\.", -1);
		ObjectNode current = root;
		for (int index = 0; index < segments.length - 1; ++index)
		{
			JsonNode next = current.get(segments[index]);
			if (next instanceof ObjectNode table)
				current = table;
			else
				current = current.putObject(segments[index]);
		}
		String last = segments[segments.length - 1];
		JsonNode existing = current.get(last);
		boolean feature = segments.length == 2 && segments[0].equals("features");
		if (feature && existing instanceof ObjectNode table && value.isBoolean())
		{
			table.set("enabled", value);
			return;
		}
		current.set(last, value);
	}

	/**
	 * Merges layers.
	 *
	 * @param layers the layers, the lowest first
	 * @return the merged values
	 */
	private static ObjectNode merge(List<Layer> layers)
	{
		ObjectNode merged = JsonNodeFactory.instance.objectNode();
		for (Layer layer : layers)
			mergeInto(merged, layer.values());
		return merged;
	}

	/**
	 * Merges a table into another, key by key.
	 *
	 * @param target the table that receives the values
	 * @param source the table whose values win
	 */
	public static void mergeInto(ObjectNode target, ObjectNode source)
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
	 * Resolves the relative {@code writable_roots} of a layer against the layer's folder, as Codex does.
	 *
	 * @param values the layer's values
	 * @param base   the layer's folder
	 */
	private static void resolveRelativePaths(ObjectNode values, Path base)
	{
		if (!(values.path("sandbox_workspace_write").path("writable_roots") instanceof ArrayNode roots))
			return;
		for (int index = 0; index < roots.size(); ++index)
		{
			JsonNode root = roots.get(index);
			if (!root.isString())
				continue;
			try
			{
				Path path = Path.of(root.stringValue());
				if (!path.isAbsolute())
					roots.set(index, JsonNodeFactory.instance.stringNode(base.resolve(path).normalize().toString()));
			}
			catch (InvalidPathException _)
			{
				// CodexPermissions refuses the root
			}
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
}
