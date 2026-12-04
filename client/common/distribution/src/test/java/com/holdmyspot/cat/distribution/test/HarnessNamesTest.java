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
import java.util.List;
import java.util.Locale;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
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
			Path plugin = new PluginArtifactBuilder(PluginVersion.parse("1.0+b0123456789ab")).build(
				List.of(new ArtifactLayer(harness + "-plugin", jar)), Files.createDirectories(temporary.resolve("bin")),
				Files.createDirectories(temporary.resolve("legal")), List.of(), temporary.resolve("artifact"));

			Path agents = plugin.resolve("agents");
			List<String> agentNames = new ArrayList<>();
			try (Stream<Path> entries = Files.list(agents))
			{
				for (Path entry : entries.toList())
				{
					requireThat(entry, "entry").isRegularFile();
					String fileName = entry.getFileName().toString();
					requireThat(fileName, "agentFile").endsWith(extension);
					requireThat(Files.readString(entry), fileName).doesNotContain("cat:include");
					agentNames.add(fileName.substring(0, fileName.length() - extension.length()));
				}
			}
			requireThat(agentNames, "agentNames").contains("executor-high").contains("requirements-medium");

			List<String> names = new ArrayList<>(agentNames);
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
			names.addAll(skillNames(harness));
			requireThat(names, "names").size().isGreaterThan(agentNames.size());
			for (String name : names)
			{
				for (String harnessName : HARNESS_NAMES)
					requireThat(name.toLowerCase(Locale.ROOT), name).doesNotContain(harnessName);
			}
		}
	}

	/**
	 * Returns the names of the skills that a harness's plugin ships.
	 *
	 * @param harness the harness
	 * @return the skill folders' names, from the shared skills and the harness's own
	 * @throws IOException        if the class path cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	private static List<String> skillNames(String harness) throws IOException, URISyntaxException
	{
		List<String> names = new ArrayList<>();
		for (URL url : roots("skills", "(common|" + harness + ")[-/]skills"))
		{
			URI root = url.toURI();
			if (!root.getScheme().equals("jar"))
			{
				names.addAll(folderNames(Path.of(root)));
				continue;
			}
			String location = root.getSchemeSpecificPart();
			try (FileSystem contents = FileSystems.newFileSystem(Path.of(new URI(location.substring(0,
				location.indexOf("!/"))))))
			{
				names.addAll(folderNames(contents.getPath("/skills")));
			}
		}
		requireThat(names, "skillNames").isNotEmpty();
		return names;
	}

	/**
	 * Returns the names of the folders directly below a folder.
	 *
	 * @param folder the folder
	 * @return the names
	 * @throws IOException if the folder cannot be read
	 */
	private static List<String> folderNames(Path folder) throws IOException
	{
		try (Stream<Path> entries = Files.list(folder))
		{
			return entries.filter(Files::isDirectory).map(path -> path.getFileName().toString()).toList();
		}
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
