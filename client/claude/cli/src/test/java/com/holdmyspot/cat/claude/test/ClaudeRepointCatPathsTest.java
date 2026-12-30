package com.holdmyspot.cat.claude.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.ClaudeRepointCatPaths;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.testng.annotations.Test;

/**
 * Tests {@link ClaudeRepointCatPaths}.
 */
public final class ClaudeRepointCatPathsTest
{
	/**
	 * Creates a test instance.
	 */
	public ClaudeRepointCatPathsTest()
	{
	}

	/**
	 * Verifies that Claude's command finds Claude Code's installation from its own folder, reads the installed version
	 * from Claude Code's record, and repairs paths into both of Claude Code's copies of the plugin.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void findsInstallationOfItsFolder() throws IOException
	{
		// Requirement: R-I279
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-claude-repoint-")).toRealPath();
			Path home = root.resolve("user/.claude");
			Path plugin = install(home);
			Path copy = Files.createDirectories(home.resolve("plugins/cache/cat/cat/1.0-b0123456789ab/bin"));
			Files.writeString(copy.resolve("tool"), "tool", UTF_8);
			Path project = Files.createDirectory(root.resolve("project"));
			String content = "#!/bin/sh\n" +
				"$CLAUDE_CONFIG_DIR/plugins/cat-marketplace/plugins/cat/1.0+bfedcba987654/bin/tool\n" +
				home + "/plugins/cache/cat/cat/1.0-bfedcba987654/bin/tool\n";
			Path script = Files.writeString(project.resolve("build.sh"), content, UTF_8);
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			ByteArrayOutputStream err = new ByteArrayOutputStream();

			int status = ClaudeRepointCatPaths.run(plugin,
				Map.of("HOME", root.resolve("user").toString(), "CLAUDE_CONFIG_DIR", home.toString()),
				List.of(project.toString()), Yielding.fileReplacer(), new PrintStream(out, true, UTF_8),
				new PrintStream(err, true, UTF_8));

			requireThat(err.toString(UTF_8), "err").isEmpty();
			requireThat(status, "status").isEqualTo(0);
			requireThat(Files.readString(script, UTF_8), "script").isEqualTo(content.
				replace("1.0+bfedcba987654", "1.0+b0123456789ab").replace("1.0-bfedcba987654", "1.0-b0123456789ab"));
		}
	}

	/**
	 * Verifies that Claude's command changes nothing in a configuration directory of Claude Code or Codex that the
	 * project holds, whether a variable names it or it is the default one in the user's home, while it repairs the
	 * project's own {@code .claude} and {@code .codex} folders.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void skipsEveryHarnessHome() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-claude-repoint-")).toRealPath();
			// The project is the user's home. The installation is outside it, so that only the variables and the defaults
			// decide what the project holds.
			Path project = Files.createDirectory(root.resolve("user"));
			Path home = root.resolve("installation");
			Path plugin = install(home);
			String content = "#!/bin/sh\n" + home + "/plugins/cat-marketplace/plugins/cat/1.0+bfedcba987654/bin/tool\n";
			List<Path> skipped = List.of(write(project.resolve(".claude/a.sh"), content),
				write(project.resolve(".codex/a.sh"), content), write(project.resolve("named-claude/a.sh"), content),
				write(project.resolve("named-codex/a.sh"), content));
			List<Path> searched = List.of(write(project.resolve("sub/.claude/a.sh"), content),
				write(project.resolve("sub/.codex/a.sh"), content));
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			ByteArrayOutputStream err = new ByteArrayOutputStream();

			int status = ClaudeRepointCatPaths.run(plugin,
				Map.of(Platform.current().homeVariable(), project.toString(),
					"CLAUDE_CONFIG_DIR", project.resolve("named-claude").toString(),
					"CODEX_HOME", project.resolve("named-codex").toString()),
				List.of(project.toString()), Yielding.fileReplacer(), new PrintStream(out, true, UTF_8),
				new PrintStream(err, true, UTF_8));

			requireThat(err.toString(UTF_8), "err").isEmpty();
			requireThat(status, "status").isEqualTo(0);
			for (Path file : skipped)
				requireThat(Files.readString(file, UTF_8), "skipped").isEqualTo(content);
			for (Path file : searched)
			{
				requireThat(Files.readString(file, UTF_8), "searched").
					isEqualTo(content.replace("1.0+bfedcba987654", "1.0+b0123456789ab"));
			}
		}
	}

	/**
	 * Installs CAT's version {@code 1.0+b0123456789ab} in a configuration directory, as Claude Code records it.
	 *
	 * @param home the configuration directory
	 * @return the version folder, which holds {@code bin/tool}
	 * @throws IOException if the files cannot be written
	 */
	private static Path install(Path home) throws IOException
	{
		Path plugin = home.resolve("plugins/cat-marketplace/plugins/cat/1.0+b0123456789ab");
		write(plugin.resolve("bin/VERSION"), "1.0+b0123456789ab\n");
		write(plugin.resolve("bin/tool"), "tool");
		write(home.resolve("plugins/installed_plugins.json"), """
			{"plugins": {"cat@cat": [{"scope": "user", "version": "1.0+b0123456789ab"}]}}
			""");
		return plugin;
	}

	/**
	 * Writes a file, creating its folders.
	 *
	 * @param file    the file
	 * @param content its content
	 * @return the file
	 * @throws IOException if the file cannot be written
	 */
	private static Path write(Path file, String content) throws IOException
	{
		Files.createDirectories(file.getParent());
		return Files.writeString(file, content, UTF_8);
	}
}
