package com.holdmyspot.cat.codex.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.CodexRepointCatPaths;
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
			Path plugin = home.resolve("plugins/cache/cat/cat/1.0+b0123456789ab");
			Files.createDirectories(plugin.resolve("bin"));
			Files.writeString(plugin.resolve("bin/VERSION"), "1.0+b0123456789ab\n", UTF_8);
			Files.writeString(plugin.resolve("bin/tool"), "tool", UTF_8);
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
}
