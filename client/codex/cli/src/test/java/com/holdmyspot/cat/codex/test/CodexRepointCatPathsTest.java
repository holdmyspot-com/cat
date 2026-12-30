package com.holdmyspot.cat.codex.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.CodexRepointCatPaths;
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
 * Tests {@link CodexRepointCatPaths}.
 */
public final class CodexRepointCatPathsTest
{
	/**
	 * Creates a test instance.
	 */
	public CodexRepointCatPathsTest()
	{
	}

	/**
	 * Verifies that Codex's command finds Codex's installation from its own folder, takes the installed version from
	 * Codex's plugin cache, and repairs paths into it.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void findsInstallationOfItsFolder() throws IOException
	{
		// Requirement: R-I279
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-repoint-")).toRealPath();
			Path home = root.resolve("user/.codex");
			Path plugin = install(home);
			Path project = Files.createDirectory(root.resolve("project"));
			String content = "#!/bin/sh\n" +
				"$CODEX_HOME/plugins/cache/cat/cat/1.0+bfedcba987654/bin/tool\n" +
				"~/.codex/plugins/cache/cat/cat/1.0+bfedcba987654/bin/tool\n";
			Path script = Files.writeString(project.resolve("build.sh"), content, UTF_8);
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			ByteArrayOutputStream err = new ByteArrayOutputStream();

			int status = CodexRepointCatPaths.run(plugin,
				Map.of("HOME", root.resolve("user").toString(), "CODEX_HOME", home.toString()),
				List.of(project.toString()), Yielding.fileReplacer(), new PrintStream(out, true, UTF_8),
				new PrintStream(err, true, UTF_8));

			requireThat(err.toString(UTF_8), "err").isEmpty();
			requireThat(status, "status").isEqualTo(0);
			requireThat(Files.readString(script, UTF_8), "script").
				isEqualTo(content.replace("1.0+bfedcba987654", "1.0+b0123456789ab"));
		}
	}

	/**
	 * Verifies that Codex's command changes nothing in a configuration directory of Codex or Claude Code that the
	 * project holds, whether a variable names it or it is the default one in the user's home, while it repairs the
	 * project's own {@code .codex} and {@code .claude} folders.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void skipsEveryHarnessHome() throws IOException
	{
		// Requirement: R-I278
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-repoint-")).toRealPath();
			// The project is the user's home. The installation is outside it, so that only the variables and the defaults
			// decide what the project holds.
			Path project = Files.createDirectory(root.resolve("user"));
			Path home = root.resolve("installation");
			Path plugin = install(home);
			String content = "#!/bin/sh\n" + home + "/plugins/cache/cat/cat/1.0+bfedcba987654/bin/tool\n";
			List<Path> skipped = List.of(write(project.resolve(".codex/a.sh"), content),
				write(project.resolve(".claude/a.sh"), content), write(project.resolve("named-codex/a.sh"), content),
				write(project.resolve("named-claude/a.sh"), content));
			List<Path> searched = List.of(write(project.resolve("sub/.codex/a.sh"), content),
				write(project.resolve("sub/.claude/a.sh"), content));
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			ByteArrayOutputStream err = new ByteArrayOutputStream();

			int status = CodexRepointCatPaths.run(plugin,
				Map.of(Platform.current().homeVariable(), project.toString(),
					"CODEX_HOME", project.resolve("named-codex").toString(),
					"CLAUDE_CONFIG_DIR", project.resolve("named-claude").toString()),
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
	 * Installs CAT's version {@code 1.0+b0123456789ab} in a configuration directory's plugin cache.
	 *
	 * @param home the configuration directory
	 * @return the version folder, which holds {@code bin/tool}
	 * @throws IOException if the files cannot be written
	 */
	private static Path install(Path home) throws IOException
	{
		Path plugin = home.resolve("plugins/cache/cat/cat/1.0+b0123456789ab");
		write(plugin.resolve("bin/VERSION"), "1.0+b0123456789ab\n");
		write(plugin.resolve("bin/tool"), "tool");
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
