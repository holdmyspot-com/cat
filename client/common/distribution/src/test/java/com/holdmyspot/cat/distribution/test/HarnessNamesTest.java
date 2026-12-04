package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.distribution.bundle.ArtifactLayer;
import com.holdmyspot.cat.distribution.bundle.PluginArtifactBuilder;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests that the plugin that CAT ships for a harness names none of its features after that harness: Claude Code and
 * Codex show the folder that holds an agent, a skill's name and a hook's command to the user, so none of them may hold
 * a harness name.
 */
public final class HarnessNamesTest
{
	/**
	 * The names of the harnesses, as the folders and files of a plugin spell them.
	 */
	private static final List<String> HARNESS_NAMES = List.of("claude", "codex");
	/**
	 * The {@code name} entry of a skill's or Claude Code agent's frontmatter, or a Codex agent's {@code name} field.
	 */
	private static final Pattern DECLARED_NAME = Pattern.compile("(?m)^name\\s*[:=]\\s*\"?([^\"\\s]+)\"?\\s*$");

	/**
	 * Creates the test.
	 */
	public HarnessNamesTest()
	{
	}

	/**
	 * Supplies each harness whose plugin to assemble, with the extension of its agent definitions and the folder that
	 * holds its plugin manifest.
	 *
	 * @return the harness's name, the extension and the manifest folder
	 */
	@DataProvider
	public Object[][] harnesses()
	{
		return new Object[][]{{"claude", ".md", ".claude-plugin"}, {"codex", ".toml", ".codex-plugin"}};
	}

	/**
	 * Verifies that a harness's plugin holds its agent definitions directly in {@code agents}, with no folder there, and
	 * that no agent, skill or hook command that the plugin declares has a name that contains a harness name.
	 *
	 * @param harness        the harness whose plugin to assemble
	 * @param extension      the extension of the harness's agent definitions
	 * @param manifestFolder the folder that holds the harness's plugin manifest
	 * @throws IOException        if the plugin cannot be assembled or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test(dataProvider = "harnesses")
	public void pluginNamesNoHarness(String harness, String extension, String manifestFolder)
		throws IOException, URISyntaxException
	{
		// Requirement: R-I107
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); TestJvmScope scope = new TestJvmScope())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("cat-harness-names-"));
			Path jar = layerJar(harness, manifestFolder, temporary.resolve("plugin.jar"));
			Path commonSkills = temporary.resolve("common-skills.jar");
			skillJar("common", commonSkills);
			Path harnessSkills = temporary.resolve(harness + "-skills.jar");
			Set<String> overrides = skillJar(harness, harnessSkills);
			Path plugin = new PluginArtifactBuilder(PluginVersion.parse("1.0+b0123456789ab")).build(
				List.of(new ArtifactLayer("common-skills", commonSkills),
					new ArtifactLayer(harness + "-skills", harnessSkills, overrides),
					new ArtifactLayer(harness + "-plugin", jar)), Files.createDirectories(temporary.resolve("bin")),
				Files.createDirectories(temporary.resolve("legal")), List.of(), temporary.resolve("artifact"));

			Path agents = plugin.resolve("agents");
			List<String> agentNames = new ArrayList<>();
			List<String> names = new ArrayList<>();
			try (Stream<Path> entries = Files.list(agents))
			{
				for (Path entry : entries.toList())
				{
					requireThat(entry, "entry").isRegularFile();
					String fileName = entry.getFileName().toString();
					requireThat(fileName, "agentFile").endsWith(extension);
					requireThat(Files.readString(entry), fileName).doesNotContain("cat:include");
					agentNames.add(fileName.substring(0, fileName.length() - extension.length()));
					String declared = declaredName(entry);
					requireThat(declared, fileName + "Name").isNotEmpty();
					names.add(declared);
				}
			}
			requireThat(agentNames, "agentNames").contains("executor-high").contains("requirements-medium");

			names.addAll(agentNames);
			JsonNode hooks = scope.json().readTree(Files.readString(plugin.resolve("hooks/hooks.json")));
			for (JsonNode event : hooks.path("hooks"))
			{
				for (JsonNode group : event)
				{
					for (JsonNode hook : group.path("hooks"))
					{
						String command = hook.path("command").asString();
						// The harness's plugin-root variable is the harness's own, not a name that the plugin declares
						names.add(command.substring(command.lastIndexOf('/') + 1).replace("\"", ""));
					}
				}
			}
			Path skills = plugin.resolve("skills");
			try (Stream<Path> entries = Files.list(skills))
			{
				for (Path skill : entries.filter(Files::isDirectory).toList())
				{
					names.add(skill.getFileName().toString());
					Path manifest = skill.resolve("SKILL.md");
					if (Files.isRegularFile(manifest) && !declaredName(manifest).isEmpty())
						names.add(declaredName(manifest));
				}
			}
			requireThat(names, "names").size().isGreaterThan(agentNames.size());
			for (String name : names)
			{
				for (String harnessName : HARNESS_NAMES)
					requireThat(name.toLowerCase(Locale.ROOT), name).doesNotContain(harnessName);
			}
		}
	}

	/**
	 * Writes a JAR that holds the skills of one skill module on the class path.
	 *
	 * @param module the module's name, {@code common} or a harness
	 * @param jar    the JAR to write
	 * @return the artifact-relative path of each file that the JAR holds
	 * @throws IOException        if a resource cannot be read or the JAR cannot be written
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	private static Set<String> skillJar(String module, Path jar) throws IOException, URISyntaxException
	{
		try (OutputStream output = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(output))
		{
			addTree(out, "skills", module + "[-/]skills", "");
		}
		Set<String> entries = new HashSet<>();
		try (JarFile file = new JarFile(jar.toFile()))
		{
			file.stream().filter(entry -> !entry.isDirectory()).forEach(entry -> entries.add(entry.getName()));
		}
		return entries;
	}

	/**
	 * Returns the value of a declared name in an agent definition or a skill manifest: the {@code name:} entry of
	 * Markdown frontmatter, or the {@code name} field of a TOML file.
	 *
	 * @param file the file
	 * @return the name, or an empty string if the file declares none, as a skill may, which then takes its folder's name
	 * @throws IOException if the file cannot be read
	 */
	private static String declaredName(Path file) throws IOException
	{
		Matcher matcher = DECLARED_NAME.matcher(Files.readString(file));
		if (!matcher.find())
			return "";
		return matcher.group(1);
	}

	/**
	 * Writes a JAR that holds the resources of one harness's plugin: the shared agent bodies and the rules that they
	 * include, the harness's agent definitions, its hooks declaration and its plugin manifest.
	 *
	 * @param harness        the harness
	 * @param manifestFolder the folder that holds the harness's plugin manifest
	 * @param jar            the JAR to write
	 * @return {@code jar}
	 * @throws IOException        if a resource cannot be read or the JAR cannot be written
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	private static Path layerJar(String harness, String manifestFolder, Path jar) throws IOException, URISyntaxException
	{
		try (OutputStream output = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(output))
		{
			String agentRoots = "(common[-/]agents|" + harness + "[-/]plugin)";
			addTree(out, "agents", agentRoots, "");
			addTree(out, "rules", "common[-/]rules", "");
			addTree(out, "hooks", harness + "[-/]plugin", "hooks.json");
			addTree(out, manifestFolder, harness + "[-/]plugin", "");
		}
		return jar;
	}

	/**
	 * Adds the files of a class-path folder to a JAR.
	 *
	 * @param out          the JAR
	 * @param folder       the class-path folder
	 * @param modules      a pattern for the locations whose copy of the folder to add
	 * @param onlyFileName the name of the one file to add, or an empty string to add every file
	 * @throws IOException        if a file cannot be read or written
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	private static void addTree(JarOutputStream out, String folder, String modules, String onlyFileName)
		throws IOException, URISyntaxException
	{
		for (URL url : roots(folder, modules))
		{
			URI root = url.toURI();
			if (!root.getScheme().equals("jar"))
			{
				addFiles(out, folder, Path.of(root), onlyFileName);
				continue;
			}
			String location = root.getSchemeSpecificPart();
			try (FileSystem contents = FileSystems.newFileSystem(Path.of(new URI(location.substring(0,
				location.indexOf("!/"))))))
			{
				addFiles(out, folder, contents.getPath("/" + folder), onlyFileName);
			}
		}
	}

	/**
	 * Adds the files below a folder to a JAR.
	 *
	 * @param out          the JAR
	 * @param folder       the folder's name in the JAR
	 * @param source       the folder to read
	 * @param onlyFileName the name of the one file to add, or an empty string to add every file
	 * @throws IOException if a file cannot be read or written
	 */
	private static void addFiles(JarOutputStream out, String folder, Path source, String onlyFileName)
		throws IOException
	{
		try (Stream<Path> files = Files.walk(source))
		{
			for (Path file : files.filter(Files::isRegularFile).toList())
			{
				if (!onlyFileName.isEmpty() && !file.getFileName().toString().equals(onlyFileName))
					continue;
				String relative = source.relativize(file).toString().replace(file.getFileSystem().getSeparator(), "/");
				out.putNextEntry(new JarEntry(folder + "/" + relative));
				out.write(Files.readAllBytes(file));
				out.closeEntry();
			}
		}
	}

	/**
	 * Returns the class-path locations of a folder that belong to the modules that a pattern names.
	 *
	 * @param folder  the folder's name
	 * @param modules a pattern that matches the location of each module to keep
	 * @return the locations
	 * @throws IOException if the class path cannot be read
	 */
	private static List<URL> roots(String folder, String modules) throws IOException
	{
		return Collections.list(HarnessNamesTest.class.getClassLoader().getResources(folder)).stream().
			filter(url -> url.toString().matches(".*" + modules + ".*")).toList();
	}
}
