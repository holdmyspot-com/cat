package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.runner.ClaudeAuthentication;
import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the check that {@link ClaudeConnectionSettings} makes of the programs and files of a source's
 * {@code apiKeyHelper} against the sandbox of the new session, whose commands must not be able to change what Claude
 * Code runs outside every sandbox. No test runs a helper.
 */
public final class ClaudeKeyHelperChildCheckTest
{
	/**
	 * Writes the fixtures' settings files.
	 */
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public ClaudeKeyHelperChildCheckTest()
	{
	}

	/**
	 * Returns helper commands that run or name a file that the new session's commands may change.
	 *
	 * @return each command, with {@code %1$s} in place of a program that the session's commands may write and
	 *         {@code %2$s} in place of a file that they may write, followed by whether the runner's {@code PATH} also
	 *         names the folder that they may write
	 */
	@DataProvider
	public static Object[][] commandsThatSessionMayChange()
	{
		return new Object[][]{{"%1$s", false}, {"%1$s --key", false}, {"print-key", true}, {"exec print-key", true},
			{"print-key | print-key", true}, {". env.sh", true}, {"sh %2$s", false}, {"print-key %2$s", false},
			{"print-key <%2$s", false}, {"print-key -K%2$s", false}, {"print-key bin/script", false},
			{"print-key --file=bin/script", false}, {"print-key -Fbin/script", false}, {"print-key <bin/script", false},
			{"print-key bin", false}, {"print-key -Fbin", false}};
	}

	/**
	 * Verifies that a launch of a sandboxed session is refused when its commands may change a program or a file that the
	 * helper runs or names, or create one that a bare name of the helper would lead to.
	 *
	 * @param command          the command, with {@code %1$s} in place of the program and {@code %2$s} in place of the
	 *                         file
	 * @param changeableOnPath whether {@code PATH} names the folder that the session's commands may write
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandsThatSessionMayChange")
	public void refusesKeyHelperThatSessionMayChange(String command, boolean changeableOnPath)
		throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup, jvm);
			Path program = ClaudeRunnerCliTest.installProgram(fixture.changeable(), "other-key");
			Path file = SourceHomes.secret(fixture.changeable().resolve("script"));
			// The session's commands could create a file under either name ahead of these two on PATH
			ClaudeRunnerCliTest.installProgram(fixture.programs(), "print-key");
			Files.writeString(fixture.programs().resolve("env.sh"), "true\n");
			Path source = fixture.source(command.formatted(word(program), word(file)));

			String searchPath = fixture.programs().toString();
			if (changeableOnPath)
				searchPath = fixture.changeable() + File.pathSeparator + searchPath;
			String runnerPath = searchPath;
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> fixture.writeSettings(scope, source, true, runnerPath));

			// Of -Fbin/script, CAT also reads /script, which on Windows names no drive, so it refuses the helper for that
			// before it looks for what the session may change
			String reason = fixture.changeable().toString();
			if (Platform.current().isWindows() && command.contains(" -Fbin/"))
				reason = "The argument -Fbin/script holds the path /script, which names no drive";
			requireThat(refusal.getMessage(), "message").contains(reason).
				contains(source.resolve(".claude/settings.json").toString());
		}
	}

	/**
	 * Verifies that a path under {@code ~/}, which names the source home, is checked against the new session's sandbox.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesChangeableKeyFileUnderHome() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(fixture.programs(), "print-key");
			Path source = SourceHomes.create(fixture.changeable(), "source");
			Path key = SourceHomes.secret(source.resolve("key"));
			fixture.settings(source, "print-key ~/key");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> fixture.writeSettings(scope, source, true, fixture.programs().toString()));

			requireThat(refusal.getMessage(), "message").contains(key.toString());
		}
	}

	/**
	 * Returns helper commands whose programs and files the new session's commands may not change.
	 *
	 * @return the commands, with {@code %s} in place of a file that the session's commands may not write
	 */
	@DataProvider
	public static Object[][] commandsThatSessionMayNotChange()
	{
		return new Object[][]{{"print-key"}, {"print-key %s"}, {". env.sh"}, {"source env.sh"}, {"bash -c 'source env.sh'"},
			{"print-key 2>/dev/null"}, {"print-key missing -Fmissing"}};
	}

	/**
	 * Verifies that a sandboxed session starts with a helper whose programs and files its commands may not change, and
	 * that the helper gets the runner's {@code PATH}, which holds no folder that the session's commands may write.
	 *
	 * @param command the command, with {@code %s} in place of the file
	 * @throws IOException if the fixture cannot be written or read
	 */
	@Test(dataProvider = "commandsThatSessionMayNotChange")
	public void startsKeyHelperThatSessionMayNotChange(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(fixture.programs(), "print-key");
			ClaudeRunnerCliTest.installProgram(fixture.programs(), "bash");
			Files.writeString(fixture.programs().resolve("env.sh"), "true\n");
			Path file = SourceHomes.secret(fixture.root().resolve("key"));
			Path source = fixture.source(command.formatted(word(file)));

			String helper = fixture.writeSettings(scope, source, true, fixture.programs().toString());

			requireThat(helper, "helper").contains(" PATH='");
		}
	}

	/**
	 * Verifies that a session with no sandbox starts with a helper that runs a program that its commands may write,
	 * because they may write everything.
	 *
	 * @throws IOException if the fixture cannot be written or read
	 */
	@Test
	public void startsUnsandboxedSessionUnchecked() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup, jvm);
			Path program = ClaudeRunnerCliTest.installProgram(fixture.changeable(), "print-key");
			Path source = fixture.source(word(program));

			String helper = fixture.writeSettings(scope, source, false);

			requireThat(helper, "helper").contains(word(program));
		}
	}

	/**
	 * Returns helper commands that name a program through an expansion.
	 *
	 * @return each command
	 */
	@DataProvider
	public static Object[][] expandingPrograms()
	{
		return new Object[][]{{"\"$PWD/print-key\""}, {"sh -c '\"$PWD/print-key\"'"}, {"~+/print-key"},
			{"\"${PWD:+echo}\" fixture-token"}};
	}

	/**
	 * Verifies that a launch of a sandboxed session is refused when the helper names a program through an expansion,
	 * because CAT cannot tell which file runs.
	 *
	 * @param command the command
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "expandingPrograms")
	public void refusesExpandingProgram(String command) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup, jvm);
			ClaudeRunnerCliTest.installProgram(fixture.programs(), "sh");
			Path source = fixture.source(command);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> fixture.writeSettings(scope, source, true, fixture.programs().toString()));

			requireThat(refusal.getMessage(), "message").contains("names a program or script through an expansion").
				contains(source.resolve(".claude/settings.json").toString());
		}
	}

	/**
	 * Verifies that a session with no sandbox starts with a helper that names its program through an expansion.
	 *
	 * @throws IOException if the fixture cannot be written or read
	 */
	@Test
	public void startsUnsandboxedExpandingProgram() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup, jvm);
			Path source = fixture.source("\"$PWD/print-key\"");

			String helper = fixture.writeSettings(scope, source, false);

			requireThat(helper, "helper").contains("$PWD/print-key");
		}
	}

	/**
	 * Verifies that the rules of a session with no sandbox deny reading a key file that the helper names by a relative
	 * path, both the file of the folder that the session's project is a copy of and the copy that the helper reads.
	 *
	 * @throws IOException if the fixture cannot be written or read
	 */
	@Test
	public void deniesReadingKeyFileNamedByRelativePath() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup, jvm);
			Path project = Files.createDirectories(fixture.root().resolve("project"));
			Path original = SourceHomes.secret(project.resolve("keys/api.key"));
			Path copy = SourceHomes.secret(fixture.session().directory().resolve("project/keys/api.key"));
			Path source = fixture.source("cat keys/api.key");
			ClaudeAuthentication authentication = fixture.authentication(source, fixture.programs().toString()).
				withTrustedHelper(JSON, List.of(ParentPolicy.UNSANDBOXED), List.of(project));

			JsonNode settings = fixture.writeSettings(scope, authentication, false);

			List<String> denials = new ArrayList<>();
			for (JsonNode rule : settings.path("permissions").path("deny"))
				denials.add(rule.asString());
			requireThat(ReadRules.denies(denials, original), "originalDenied").isTrue();
			requireThat(ReadRules.denies(denials, copy), "copyDenied").isTrue();
		}
	}

	/**
	 * Verifies that a key file that the helper names by a path that leads out of the session's project is denied to the
	 * session when its owner alone may read it, and refuses the session when its group and other users may.
	 *
	 * @throws IOException if the fixture cannot be written or read
	 */
	@Test
	public void checksKeyFileNamedByPathOutOfProject() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Fixture fixture = Fixture.create(cleanup, jvm);
			Path key = SourceHomes.secret(fixture.session().directory().resolve("shared.key"));
			Path source = fixture.source("cat ../shared.key");
			ClaudeAuthentication authentication = fixture.authentication(source, fixture.programs().toString()).
				withTrustedHelper(JSON, List.of(ParentPolicy.UNSANDBOXED), List.of(fixture.root().resolve("project")));

			JsonNode settings = fixture.writeSettings(scope, authentication, false);

			List<String> denials = new ArrayList<>();
			for (JsonNode rule : settings.path("permissions").path("deny"))
				denials.add(rule.asString());
			requireThat(ReadRules.denies(denials, key), "denied").isTrue();

			SourceHomes.readableByOthers(key);
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> fixture.writeSettings(scope, authentication, false));
			requireThat(refusal.getMessage(), "message").contains(key.toAbsolutePath().normalize().toString());
		}
	}

	/**
	 * Returns a path as a word of a helper's command, which a POSIX shell reads.
	 *
	 * @param path the path
	 * @return the path with {@code /} as its separator
	 */
	private static String word(Path path)
	{
		return path.toString().replace('\\', '/');
	}

	/**
	 * The folders of one test's session.
	 *
	 * @param root       the test's directory
	 * @param programs   a folder of {@code PATH} that the session's commands may not write, which holds stand-ins for
	 *                   {@code env}, {@code sh} and {@code cat}
	 * @param session    the session
	 * @param changeable a folder of the session's project, which its commands may write
	 */
	private record Fixture(Path root, Path programs, NestedSession session, Path changeable)
	{
		/**
		 * Creates the folders.
		 *
		 * @param cleanup removes the test's directory
		 * @param jvm     the test's process scope
		 * @return the folders
		 * @throws IOException if a folder or a program cannot be written
		 */
		private static Fixture create(TemporaryDirectories cleanup, TestJvmScope jvm) throws IOException
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "key-helper-child-")).
				toRealPath();
			Path programs = Files.createDirectories(root.resolve("programs"));
			for (String name : List.of("env", "sh", "cat"))
				ClaudeRunnerCliTest.installProgram(programs, name);
			NestedSession session = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"), Clock.systemUTC(),
				Yielding.fileReplacer()).create("claude");
			Files.createDirectories(session.directory().resolve("project/.git"));
			Path changeable = Files.createDirectories(session.directory().resolve("project/bin"));
			return new Fixture(root, programs, session, changeable);
		}

		/**
		 * Creates a source home that selects a helper.
		 *
		 * @param command the helper's command
		 * @return the source home
		 * @throws IOException if the settings cannot be written
		 */
		private Path source(String command) throws IOException
		{
			Path source = SourceHomes.create(root, "source");
			settings(source, command);
			return source;
		}

		/**
		 * Sets a source home's {@code apiKeyHelper}.
		 *
		 * @param source  the source home
		 * @param command the helper's command
		 * @throws IOException if the settings cannot be written
		 */
		private void settings(Path source, String command) throws IOException
		{
			SourceHomes.settings(source, """
				{"apiKeyHelper": %s}
				""".formatted(JSON.writeValueAsString(command)));
		}

		/**
		 * Writes the session's settings, with a {@code PATH} whose first folder the session's commands may write. A
		 * session without a sandbox is offered only a tool that runs no command, as CAT requires of one.
		 *
		 * @param scope     the runner's scope
		 * @param source    the source home
		 * @param sandboxed whether the session's commands are sandboxed
		 * @return the {@code apiKeyHelper} of the settings
		 * @throws IOException if the settings cannot be written or read
		 */
		private String writeSettings(HarnessRunnerScope scope, Path source, boolean sandboxed) throws IOException
		{
			return writeSettings(scope, source, sandboxed, changeable + File.pathSeparator + programs);
		}

		/**
		 * Writes the session's settings.
		 *
		 * @param scope      the runner's scope
		 * @param source     the source home
		 * @param sandboxed  whether the session's commands are sandboxed
		 * @param searchPath the runner's {@code PATH}
		 * @return the {@code apiKeyHelper} of the settings
		 * @throws IOException if the settings cannot be written or read
		 */
		private String writeSettings(HarnessRunnerScope scope, Path source, boolean sandboxed, String searchPath)
			throws IOException
		{
			return writeSettings(scope, authentication(source, searchPath), sandboxed).path("apiKeyHelper").asString("");
		}

		/**
		 * Reads a source home's authentication.
		 *
		 * @param source     the source home
		 * @param searchPath the runner's {@code PATH}
		 * @return the authentication
		 * @throws IOException if the source home cannot be read
		 */
		private ClaudeAuthentication authentication(Path source, String searchPath) throws IOException
		{
			Map<String, String> environment = Map.of("PATH", searchPath, Platform.current().homeVariable(),
				SourceHomes.create(root, "runner").toString());
			return ClaudeAuthentication.read(JSON, new AuthenticationOptions(Optional.of(source), false), environment,
				Platform.current(), SourceHomes.PLUGIN);
		}

		/**
		 * Writes the session's settings.
		 *
		 * @param scope          the runner's scope
		 * @param authentication the session's authentication
		 * @param sandboxed      whether the session's commands are sandboxed
		 * @return the settings
		 * @throws IOException if the settings cannot be written or read
		 */
		private JsonNode writeSettings(HarnessRunnerScope scope, ClaudeAuthentication authentication, boolean sandboxed)
			throws IOException
		{
			Path directory = session.directory();
			List<String> tools = List.of();
			if (!sandboxed)
				tools = List.of("Read");
			Path settingsFile = directory.resolve("home/.claude/settings.json");
			ClaudeConnectionSettings.writeIsolatedSettings(scope, root.resolve("missing.json"), settingsFile,
				directory.resolve("claude"), directory.resolve("home"), List.of(), directory, List.of(), List.of(), "",
				null, directory.resolve("project"), directory, null, ExtraPermissions.NONE, "api.anthropic.com", "",
				sandboxed, tools, authentication);
			return JSON.readTree(Files.readString(settingsFile));
		}
	}
}
