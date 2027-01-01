package com.holdmyspot.cat.claude.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.ClaudeSessionEndHook;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests what the Claude hook {@link ClaudeSessionEndHook} does when a link stands where one of the folders of its
 * session's CAT session directory belongs.
 */
public final class ClaudeSessionEndLinkTest
{
	private static final String SESSION_ID = "2d7e9a40-8c1b-4b6f-a2d3-7f5c9e0b4a16";

	/**
	 * Creates a test instance.
	 */
	public ClaudeSessionEndLinkTest()
	{
	}

	/**
	 * Verifies that the end of a session whose temporary folder is a link creates nothing where the link led, and
	 * reports the removed link on standard error.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsReplacedLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-hook-link-")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			Path temp = Files.createDirectories(project.resolve(".cat/sessions").resolve(SESSION_ID)).resolve("temp");
			Path outside = Files.createDirectory(root.resolve("outside"));
			Files.createSymbolicLink(temp, outside);
			Map<String, String> environment = Map.of("CLAUDE_PLUGIN_ROOT",
				Files.createDirectory(root.resolve("plugin")).toString(), "CLAUDE_PROJECT_DIR", project.toString(),
				Platform.current().homeVariable(), Files.createDirectory(root.resolve("home")).toString());
			String input = "{\"cwd\":\"" + project.toString().replace("\\", "\\\\") + "\",\"session_id\":\"" + SESSION_ID +
				"\"}";
			ByteArrayOutputStream error = new ByteArrayOutputStream();

			ClaudeSessionEndHook.run(new String[0], new ByteArrayInputStream(input.getBytes(UTF_8)),
				new PrintStream(error, true, UTF_8), environment, Yielding.waiting());

			try (Stream<Path> entries = Files.list(outside))
			{
				requireThat(entries.toList(), "outsideEntries").isEmpty();
			}
			requireThat(error.toString(UTF_8), "error").contains("CAT SessionEnd: ").contains(temp.toString());
		}
	}
}
