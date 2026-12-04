package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.runner.ClaudeAuthentication;
import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.port.HostLogin;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests a Claude Code session that runs in a harness home of the caller's choice: Claude Code's configuration
 * directory is the folder, the settings that the runner adds reach it through {@code --settings}, and the runner
 * writes, moves and removes nothing in the folder.
 */
public final class ClaudeHarnessHomeTest
{
	/**
	 * Creates the test.
	 */
	public ClaudeHarnessHomeTest()
	{
	}

	/**
	 * Verifies that the session's environment names the harness home as Claude Code's configuration directory while the
	 * home folder stays the nested session's, and that a session without a harness home keeps its configuration
	 * directory in its own home.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	// Requirement: R-I108
	@Test
	public void environmentNamesHome() throws IOException
	{
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-claude-harness-home-")).toRealPath();
			Path home = harnessHome(cleanup);
			Path sessionHome = Files.createDirectories(root.resolve("session/home"));
			ClaudeAuthentication authentication = ClaudeAuthentication.ofHarnessHome(scope.json(), home,
				Platform.current());
			Map<String, String> environment = new HashMap<>(Map.of("PATH", ""));

			Map<String, String> inHome = ClaudeRunner.processEnvironment(scope, environment,
				HarnessDependencyCaches.NONE, home.resolve("settings.json"), sessionHome, home, null, authentication);
			Map<String, String> isolated = ClaudeRunner.processEnvironment(scope, environment,
				HarnessDependencyCaches.NONE, home.resolve("settings.json"), sessionHome, null,
				SourceHomes.keyHelper(root));

			requireThat(inHome.get("CLAUDE_CONFIG_DIR"), "inHome").isEqualTo(home.toString());
			requireThat(isolated.get("CLAUDE_CONFIG_DIR"), "isolated").
				isEqualTo(sessionHome.resolve(".claude").toString());
		}
	}

	/**
	 * Verifies that the authentication of a harness home holds no credential for the runner to write: it writes no key
	 * file, adds no helper to the session's settings, records the folder with an unknown login class, and takes the model
	 * host from the folder's own settings.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	// Requirement: R-I108
	@Test
	public void authenticationWritesNothing() throws IOException
	{
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = harnessHome(cleanup);
			Files.writeString(ClaudeAuthentication.keyFile(home), "the user's own file");
			Map<String, String> before = snapshot(home);
			ClaudeAuthentication authentication = ClaudeAuthentication.ofHarnessHome(scope.json(), home,
				Platform.current());
			ObjectNode sessionSettings = scope.json().createObjectNode();

			authentication.writeKeyFile(home);
			authentication.addTo(sessionSettings, home);

			requireThat(authentication.isHarnessHome(), "isHarnessHome").isTrue();
			requireThat(sessionSettings.isEmpty(), "sessionSettingsEmpty").isTrue();
			requireThat(authentication.loginClass(), "loginClass").isEqualTo(HostLogin.UNKNOWN);
			requireThat(authentication.modelHost(), "modelHost").isEqualTo("gateway.example");
			requireThat(snapshot(home), "afterWrites").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the settings that the runner adds are written to the file that it names, with the plugins folder that
	 * an isolated home would hold left out, and that the harness home's folder is as it was: nothing was created,
	 * changed or removed in it.
	 *
	 * @throws IOException if the fixture or the settings cannot be written
	 */
	// Requirement: R-I108
	@Test
	public void settingsFileLiesOutsideHome() throws IOException
	{
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-claude-harness-home-")).
				toRealPath();
			Path home = harnessHome(cleanup);
			Map<String, String> before = snapshot(home);
			Path sessionHome = Files.createDirectories(root.resolve("session/home"));
			Path settings = sessionHome.resolve("cat-session-settings.json");
			ClaudeAuthentication authentication = ClaudeAuthentication.ofHarnessHome(scope.json(), home,
				Platform.current());

			ClaudeConnectionSettings.writeIsolatedSettings(scope, home.resolve("settings.json"), settings,
				root.resolve("session/claude"), sessionHome, List.of(), root.resolve("session"), List.of(), List.of(),
				"", null, root.resolve("session/project"), root.resolve("session"), null, ExtraPermissions.NONE,
				"gateway.example", "", true, List.of(), authentication, false, true);

			JsonNode written = scope.json().readTree(Files.readString(settings));
			requireThat(written.path("sandbox").path("enabled").asBoolean(), "sandboxEnabled").isTrue();
			requireThat(written.has("apiKeyHelper"), "helper").isFalse();
			requireThat(Files.exists(sessionHome.resolve(".claude"), LinkOption.NOFOLLOW_LINKS), "isolatedFolder").
				isFalse();
			requireThat(snapshot(home), "afterSettings").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the paths that a harness home session's commands are denied reading include neither the isolated
	 * home's settings file nor its key file, which the runner never writes there, and that computing them creates nothing
	 * in the folder.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	// Requirement: R-I108
	@Test
	public void deniedReadsNameNoRunnerFile() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-claude-harness-home-")).
				toRealPath();
			Path home = harnessHome(cleanup);
			Map<String, String> before = snapshot(home);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("claude");
			Path isolated = nestedSession.directory().resolve("home/.claude");

			List<Path> own = ClaudeRunner.sessionDeniedReads(manager, nestedSession, List.of(), Map.of("PATH", ""));
			List<Path> inHome = ClaudeRunner.sessionDeniedReads(manager, nestedSession, List.of(), Map.of("PATH", ""),
				true);

			requireThat(own, "own").contains(isolated.resolve("settings.json"));
			requireThat(inHome, "inHome").doesNotContain(isolated.resolve("settings.json")).
				doesNotContain(ClaudeAuthentication.keyFile(isolated));
			requireThat(snapshot(home), "afterDenial").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the command of a harness home session names the settings file with {@code --settings}.
	 */
	// Requirement: R-I108
	@Test
	public void commandNamesSettingsFile()
	{
		Path file = Path.of("/session/home/cat-session-settings.json").toAbsolutePath();

		List<String> command = ClaudeRunner.withSettings(List.of("claude", "--print"), file);

		requireThat(command, "command").isEqualTo(List.of("claude", "--print", "--settings", file.toString()));
	}

	/**
	 * Creates a harness home that holds the files of a user's own Claude Code configuration directory.
	 *
	 * @param cleanup removes the folder when the test ends
	 * @return the folder
	 * @throws IOException if the folder cannot be created
	 */
	private static Path harnessHome(TemporaryDirectories cleanup) throws IOException
	{
		Path home = cleanup.add(Files.createTempDirectory("harness-home-")).toRealPath();
		Files.writeString(home.resolve("settings.json"), """
			{"env": {"ANTHROPIC_BASE_URL": "https://gateway.example/v1"}, "permissions": {"deny": ["Read(./secret)"]}}
			""");
		Files.writeString(home.resolve(".credentials.json"), "{\"login\":\"mine\"}");
		Files.writeString(Files.createDirectories(home.resolve("plugins/cache")).resolve("hook.sh"), "echo hook");
		Files.createDirectories(home.resolve("projects"));
		return home;
	}

	/**
	 * Returns the content of every file of a folder, and a marker for every directory.
	 *
	 * @param folder the folder
	 * @return the content by relative path, in path order
	 * @throws IOException if the folder cannot be read
	 */
	private static Map<String, String> snapshot(Path folder) throws IOException
	{
		Map<String, String> entries = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(folder))
		{
			for (Path path : paths.toList())
			{
				String name = folder.relativize(path).toString();
				if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
					entries.put(name, "<directory>");
				else
					entries.put(name, Files.readString(path));
			}
		}
		return entries;
	}
}
