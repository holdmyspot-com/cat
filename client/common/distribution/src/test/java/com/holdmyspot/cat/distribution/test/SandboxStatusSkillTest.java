package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installation.PluginVersion;
import com.holdmyspot.cat.common.runner.RequestServer;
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
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests that both plugins hold the {@code sandbox-status} skill, which reports what the session's sandbox lets its
 * commands do with each folder on {@code PATH} through the session's request server, and changes nothing.
 */
public final class SandboxStatusSkillTest
{
	/**
	 * The skill's name.
	 */
	private static final String SKILL = "sandbox-status";

	/**
	 * Creates the test.
	 */
	public SandboxStatusSkillTest()
	{
	}

	/**
	 * Supplies each harness whose plugin to assemble.
	 *
	 * @return the harness's name
	 */
	@DataProvider
	public Object[][] harnesses()
	{
		return new Object[][]{{"claude"}, {"codex"}};
	}

	/**
	 * Verifies that a harness's plugin, assembled from the skill layers, holds the {@code sandbox-status} skill with a
	 * routing description, its own harness's frontmatter and way of starting a background command, and the shared
	 * body, which runs the {@code sandbox-status} command, starts the request server that a refusal names and runs the
	 * command again, relays the report word for word, and never tests a folder or changes the sandbox itself.
	 *
	 * @param harness the harness whose plugin to assemble
	 * @throws IOException        if a skill cannot be read, or the plugin cannot be assembled
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test(dataProvider = "harnesses")
	public void pluginHoldsSandboxStatusSkill(String harness) throws IOException, URISyntaxException
	{
		// Requirement: R-I60
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path temporary = cleanup.add(Files.createTempDirectory("cat-sandbox-status-skill-"));
			Path commonSkills = skillJar("common", temporary.resolve("common-skills.jar"));
			Path harnessSkills = skillJar(harness, temporary.resolve(harness + "-skills.jar"));
			Path legal = Files.createDirectories(temporary.resolve("legal"));
			Path plugin = new PluginArtifactBuilder(PluginVersion.parse("1.0+b0123456789ab")).build(
				List.of(new ArtifactLayer("common-skills", commonSkills),
					new ArtifactLayer(harness + "-skills", harnessSkills)),
				Files.createDirectories(temporary.resolve("bin")), legal, List.of(), temporary.resolve("plugin"));

			String manifest = Files.readString(plugin.resolve("skills/" + SKILL + "/SKILL.md"));
			requireThat(description(manifest), "description").startsWith("Use when").contains("sandbox").
				contains("PATH");
			requireThat(manifest, "manifest").contains("two levels above this skill's directory").
				contains("Read `first-use.md`").contains("never with shell `&` or `nohup`").
				doesNotContain("cat:include");
			if (harness.equals("claude"))
				requireThat(manifest, "manifest").contains("allowed-tools: [Bash]").contains("Bash tool's own background");
			else
				requireThat(manifest, "manifest").doesNotContain("allowed-tools").contains("keeps running");

			String body = Files.readString(plugin.resolve("skills/" + SKILL + "/first-use.md"));
			// The skill's source wraps lines, so phrases are matched across line breaks
			String flattened = body.replaceAll("\\s+", " ");
			requireThat(flattened, "body").contains("`bin/sandbox-status`").contains("`bin\\sandbox-status.cmd`").
				contains("by its absolute path").contains("word for word").
				contains("no request server serves this session").contains("once in the background").
				contains("run `sandbox-status` again, once").
				contains("do not run `codex sandbox`, `claude` or the `write-probe` command").
				contains("Do not change sandbox settings").doesNotContain("${CAT_PLUGIN_ROOT}");
			// Codex runs a skill's commands in PowerShell on Windows and in a POSIX shell elsewhere
			requireThat(body, "body").doesNotContain("$").doesNotContain(" | ").doesNotContain("```");

			// The body acts on the refusal that the command prints when no request server serves the session
			Path installed = temporary.resolve("installed");
			requireThat(RequestServer.missingStatusServer(installed, List.of(installed), Platform.LINUX_X64),
				"missingServer").startsWith("No request server serves this session").
				contains(installed.resolve("bin/request-server").toString());
		}
	}

	/**
	 * Verifies that each harness's plugin holds the {@code sandbox-status} skill over one shared body.
	 *
	 * @throws IOException if the class path cannot be read
	 */
	@Test
	public void sandboxStatusSharesOneBody() throws IOException
	{
		// Requirement: R-I60
		List<URL> bodies = resources("skills/" + SKILL + "/first-use.md");
		requireThat(bodies, "bodies").size().isEqualTo(1);
		requireThat(bodies.getFirst().toString(), "body").matches(".*common[-/]skills.*");
		List<String> manifests = new ArrayList<>();
		for (URL manifest : resources("skills/" + SKILL + "/SKILL.md"))
			manifests.add(manifest.toString().replaceAll(".*(claude|codex)[-/]skills.*", "$1"));
		requireThat(manifests, "manifests").containsExactly(List.of("claude", "codex"));
	}

	/**
	 * Returns the {@code description} of a skill's frontmatter.
	 *
	 * @param manifest the skill's {@code SKILL.md}
	 * @return the description
	 */
	private static String description(String manifest)
	{
		for (String line : manifest.lines().toList())
		{
			if (line.startsWith("description: "))
				return line.substring("description: ".length());
		}
		throw new AssertionError("No description in:\n" + manifest);
	}

	/**
	 * Writes a JAR that holds the shared skill bodies and the {@code sandbox-status} skill of one skill module on the
	 * class path.
	 *
	 * @param module the module's harness, {@code claude}, {@code codex} or {@code common}
	 * @param jar    the JAR to write
	 * @return {@code jar}
	 * @throws IOException        if the module cannot be read or the JAR cannot be written
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	private static Path skillJar(String module, Path jar) throws IOException, URISyntaxException
	{
		URL skills = null;
		for (URL url : resources("skills"))
		{
			if (url.toString().matches(".*" + module + "[-/]skills.*"))
				skills = url;
		}
		requireThat(skills, "skills").withContext(module, "module").isNotNull();
		URI root = skills.toURI();
		if (!root.getScheme().equals("jar"))
			return writeSkillJar(Path.of(root), jar);
		String location = root.getSchemeSpecificPart();
		try (FileSystem contents = FileSystems.newFileSystem(Path.of(new URI(location.substring(0,
			location.indexOf("!/"))))))
		{
			return writeSkillJar(contents.getPath("/skills"), jar);
		}
	}

	/**
	 * Writes a JAR that holds the shared skill bodies and the {@code sandbox-status} skill of a {@code skills} tree.
	 *
	 * @param skills the {@code skills} tree
	 * @param jar    the JAR to write
	 * @return {@code jar}
	 * @throws IOException if the tree cannot be read or the JAR cannot be written
	 */
	private static Path writeSkillJar(Path skills, Path jar) throws IOException
	{
		try (OutputStream output = Files.newOutputStream(jar);
			JarOutputStream out = new JarOutputStream(output);
			Stream<Path> files = Files.walk(skills))
		{
			for (Path file : files.filter(Files::isRegularFile).toList())
			{
				String name = skills.relativize(file).toString().replace(file.getFileSystem().getSeparator(), "/");
				if (!name.startsWith("shared-") && !name.startsWith(SKILL + "/"))
					continue;
				out.putNextEntry(new JarEntry("skills/" + name));
				out.write(Files.readAllBytes(file));
				out.closeEntry();
			}
		}
		return jar;
	}

	/**
	 * Returns every class path location of a resource.
	 *
	 * @param name the resource's name
	 * @return the locations
	 * @throws IOException if the class path cannot be read
	 */
	private static List<URL> resources(String name) throws IOException
	{
		return new ArrayList<>(Collections.list(SandboxStatusSkillTest.class.getClassLoader().getResources(name)));
	}
}
