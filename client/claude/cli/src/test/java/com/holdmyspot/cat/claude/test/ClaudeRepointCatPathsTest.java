package com.holdmyspot.cat.claude.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.ClaudeRepointCatPaths;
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
			Path versions = home.resolve("plugins/cat-marketplace/plugins/cat");
			Path plugin = versions.resolve("1.0+b0123456789ab");
			Files.createDirectories(plugin.resolve("bin"));
			Files.writeString(plugin.resolve("bin/VERSION"), "1.0+b0123456789ab\n", UTF_8);
			Path copy = Files.createDirectories(home.resolve("plugins/cache/cat/cat/1.0-b0123456789ab/bin"));
			Files.writeString(plugin.resolve("bin/tool"), "tool", UTF_8);
			Files.writeString(copy.resolve("tool"), "tool", UTF_8);
			Files.writeString(home.resolve("plugins/installed_plugins.json"), """
				{"plugins": {"cat@cat": [{"scope": "user", "version": "1.0+b0123456789ab"}]}}
				""", UTF_8);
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
}
