package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.runner.CodexRunnerCli;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.runner.policy.CheckedProgramFile;
import com.holdmyspot.cat.common.runner.policy.PolicyBoundFile;
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the checks that {@link CodexRunnerCli} makes, for a launch under a sandboxed requesting session, of the program
 * of the source's token command, which the login service runs outside every sandbox. No test runs a command: a launch
 * that passes the checks ends when it opens its login, for which the runner's environment names no login service.
 */
public final class CodexTokenCommandCheckTest
{
	/**
	 * Writes the fixtures' files.
	 */
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/**
	 * The words of the refusal with which a launch that passed the checks ends.
	 */
	private static final String NO_LOGIN_SERVICE = "the runner was started without one";
	/**
	 * The setting of a custom provider's own token command.
	 */
	private static final String AUTH = "model_providers.gateway.auth";

	/**
	 * Creates the test.
	 */
	public CodexTokenCommandCheckTest()
	{
	}

	/**
	 * Returns each way in which a source home sets a command that prints the session's token.
	 *
	 * @return the setting, and the TOML text of the provider's table with {@code %s} in place of the program
	 */
	@DataProvider
	public static Object[][] commandSettings()
	{
		return new Object[][]
		{
			{AUTH, """
				[model_providers.gateway.auth]
				command = %s
				"""},
			// Header secrets make CAT's forwarder run the command
			{AUTH, """
				http_headers = {"X-Secret" = "value"}
				[model_providers.gateway.auth]
				command = %s
				"""},
			{"model_providers.gateway.gateway_oauth.credential_export", """
				[model_providers.gateway.gateway_oauth]
				[model_providers.gateway.gateway_oauth.credential_export]
				command = %s
				"""}
		};
	}

	/**
	 * Verifies that a launch is refused when the command's {@code PATH} names a folder by a relative path, under which a
	 * bare program name could lead to a file of the command's working folder.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesCommandOnRelativePath() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			useCommand(folders.home(), "print-key");
			Map<String, String> environment = folders.environment();
			environment.put("PATH", folders.programs() + File.pathSeparator + ".");

			SessionRefusedException refusal = refusal(jvm, folders, environment, List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains("PATH names . by a relative path").
				contains(command(AUTH, folders.home()));
		}
	}

	/**
	 * Verifies that a launch is refused when the command's {@code PATH} names a folder that the requesting session's
	 * commands may write, into which they could put a program that the command runs.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesCommandInWritablePathFolder() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			useCommand(folders.home(), "print-key");
			Path changeable = Files.createDirectories(folders.written().resolve("bin"));
			Map<String, String> environment = folders.environment();
			environment.put("PATH", folders.programs() + File.pathSeparator + changeable);

			SessionRefusedException refusal = refusal(jvm, folders, environment, List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(changeable.toString()).
				contains(command(AUTH, folders.home()));
		}
	}

	/**
	 * Returns the ways in which the requesting session's commands may change the program that a bare name leads to.
	 *
	 * @return whether {@code PATH} leads to the changeable file through a link
	 */
	@DataProvider
	public static Object[][] changeablePrograms()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a launch that names a source home is refused when the requesting session's commands may change the
	 * file that the command's bare program name leads to, directly or through a link.
	 *
	 * @param linked whether {@code PATH} leads to the changeable file through a link
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "changeablePrograms")
	public void refusesCommandProgramThatMayChange(boolean linked) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path named = CodexSourceHomes.create(folders.root(), "named");
			useCommand(named, "print-key");
			Path onPath;
			Path writable;
			if (linked)
			{
				Path target = installProgram(folders.written(), "print-key");
				onPath = Files.createSymbolicLink(folders.programs().resolve(target.getFileName()), target);
				writable = folders.written();
			}
			else
			{
				onPath = installProgram(folders.programs(), "print-key");
				writable = onPath;
			}

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(writable),
				"--home", named.toString());

			requireThat(refusal.getMessage(), "message").contains(onPath.toString()).contains(command(AUTH, named));
		}
	}

	/**
	 * Verifies that, for each setting of a command, a launch that takes the default source home is refused when the
	 * requesting session's commands may change the program that the command names by its path.
	 *
	 * @param setting the command's setting
	 * @param table   the provider's table, with {@code %s} in place of the program
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandSettings")
	public void refusesAbsoluteCommandProgram(String setting, String table) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path program = installProgram(folders.written(), "print-key");
			useProvider(folders.home(), table.formatted(JSON.writeValueAsString(program.toString())));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(program.toString()).
				contains(command(setting, folders.home()));
		}
	}

	/**
	 * Verifies that a launch is refused when the command names by its path a program that does not exist and that the
	 * requesting session's commands could create.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesMissingCommandProgram() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path missing = folders.written().resolve("missing");
			useCommand(folders.home(), missing.toString());

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(missing.toString()).
				contains(command(AUTH, folders.home()));
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the platform cannot name the command's
	 * program as a file, so that CAT cannot check it.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesUnnameableCommandProgram() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			// No platform accepts a file name that holds a null character
			useCommand(folders.home(), "print\0key");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains("a program that this platform cannot name").
				contains(command(AUTH, folders.home()));
		}
	}

	/**
	 * Returns programs that a command names by a path relative to its working folder. CAT runs the command without a
	 * shell, so {@code ~} names no home folder there.
	 *
	 * @return the programs
	 */
	@DataProvider
	public static Object[][] relativePrograms()
	{
		return new Object[][]{{"bin/print-key"}, {"./print-key"}, {"~/bin/print-key"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the command names its program by a
	 * relative path, naming the setting, the settings file and the program.
	 *
	 * @param program the program
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "relativePrograms")
	public void refusesRelativeCommandProgram(String program) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useCommand(folders.home(), program);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").isEqualTo("CAT does not start the session: " +
				command(AUTH, folders.home()) + " runs " + program + ", a path relative to the command's working " +
				"folder, which CAT does not accept for a session that a sandboxed session requests. Name the program by " +
				"its absolute path, then start the session again.");
		}
	}

	/**
	 * Returns the ways in which {@code PATH} can lead a bare program name to no file.
	 *
	 * @return whether {@code PATH} is unset rather than naming folders that do not hold the program
	 */
	@DataProvider
	public static Object[][] pathsWithoutProgram()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when {@code PATH} leads the command's bare
	 * program name to no file, so that CAT cannot check what the login service would run.
	 *
	 * @param unset whether {@code PATH} is unset
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "pathsWithoutProgram")
	public void refusesCommandThatPathDoesNotFind(boolean unset) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useCommand(folders.home(), "print-key");
			Map<String, String> environment = folders.environment();
			if (unset)
				environment.remove("PATH");

			SessionRefusedException refusal = refusal(jvm, folders, environment, List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains("CAT cannot tell which file print-key names").
				contains(command(AUTH, folders.home()));
		}
	}

	/**
	 * Returns how a command can name a program that the requesting session's commands may not change.
	 *
	 * @return whether the command names the program by its path rather than by a name on {@code PATH}
	 */
	@DataProvider
	public static Object[][] trustedPrograms()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a launch whose command runs a program that the requesting session's commands may not change goes on
	 * to open its login.
	 *
	 * @param byPath whether the command names the program by its path
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "trustedPrograms")
	public void startsTrustedTokenCommand(boolean byPath) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path program = installProgram(folders.programs(), "print-key");
			String word = "print-key";
			if (byPath)
				word = program.toString();
			useCommand(folders.home(), word);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Verifies that a launch with no sandboxed requesting session goes on to open its login with a command that names
	 * its program by a relative path and a {@code PATH} that names a folder by a relative path.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void startsUnsandboxedTokenCommand() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useCommand(folders.home(), "./print-key");
			Map<String, String> environment = folders.environment();
			environment.put("PATH", folders.programs() + File.pathSeparator + ".");

			SessionRefusedException refusal = refusal(jvm, folders, environment, List.of());

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Returns the words with which a refusal names a source home's command.
	 *
	 * @param setting the command's setting
	 * @param home    the source home
	 * @return the words
	 */
	private static String command(String setting, Path home)
	{
		return "the token command of " + setting + " in " + home.resolve(".codex").resolve("config.toml");
	}

	/**
	 * Writes a stand-in for a native program into a folder. No test runs it.
	 *
	 * @param folder the folder
	 * @param name   the program's name
	 * @return the program's path
	 * @throws IOException if the program cannot be written
	 */
	private static Path installProgram(Path folder, String name) throws IOException
	{
		String file = name;
		if (Platform.current().isWindows())
			file += ".exe";
		// The zero byte makes the file read as a native program rather than a script that starts another one
		Path program = Files.writeString(folder.resolve(file), "native\0");
		requireThat(program.toFile().setExecutable(true), "executable").isTrue();
		return program;
	}

	/**
	 * Sets the token command of a source home's custom provider.
	 *
	 * @param home    the source home
	 * @param program the command's program
	 * @throws IOException if the configuration cannot be written
	 */
	private static void useCommand(Path home, String program) throws IOException
	{
		useProvider(home, """
			[model_providers.gateway.auth]
			command = %s
			""".formatted(JSON.writeValueAsString(program)));
	}

	/**
	 * Writes a source home's {@code config.toml} that selects a custom provider.
	 *
	 * @param home  the source home
	 * @param table the provider's settings
	 * @throws IOException if the configuration cannot be written
	 */
	private static void useProvider(Path home, String table) throws IOException
	{
		CodexSourceHomes.ownerOnly(CodexSourceHomes.configuration(home.resolve(".codex"), """
			model_provider = "gateway"
			[model_providers.gateway]
			base_url = "https://gateway.example/v1"
			""" + table));
	}

	/**
	 * Runs a launch that must be refused before it asks for a capacity slot.
	 *
	 * @param jvm              the launch's process scope
	 * @param folders          the launch's folders
	 * @param environment      the runner's environment
	 * @param parentWriteRoots the folders and files that the requesting session's commands may write, or an empty list if
	 *                         it has no sandbox
	 * @param options          the launch's further options
	 * @return the refusal
	 * @throws IOException if the fixture cannot be written
	 */
	private static SessionRefusedException refusal(TestJvmScope jvm, Folders folders, Map<String, String> environment,
		List<Path> parentWriteRoots, String... options) throws IOException
	{
		String[] args = folders.arguments(parentWriteRoots, options);
		return expectThrows(SessionRefusedException.class, () -> CodexRunnerCli.serve(jvm, args, new StringReader(""),
			new StringWriter(), new PrintWriter(Writer.nullWriter()), environment, _ ->
			{
				throw new IllegalStateException("Capacity requested");
			}));
	}

	/**
	 * The folders of one test's launch.
	 *
	 * @param root     the test's directory
	 * @param home     the runner's home folder, which is the default source home
	 * @param programs the folder that {@code PATH} names
	 * @param written  a folder that the requesting session's commands may write
	 */
	private record Folders(Path root, Path home, Path programs, Path written)
	{
		/**
		 * Creates the folders.
		 *
		 * @param cleanup removes the test's directory
		 * @param jvm     the test's process scope
		 * @return the folders
		 * @throws IOException if a folder cannot be written
		 */
		private static Folders create(TemporaryDirectories cleanup, TestJvmScope jvm) throws IOException
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "token-command-")).toRealPath();
			return new Folders(root, CodexSourceHomes.create(root, "runner-home"),
				Files.createDirectories(root.resolve("programs")), Files.createDirectories(root.resolve("written")));
		}

		/**
		 * Returns the runner's environment, which names no login service.
		 *
		 * @return the variables, which the caller may change
		 */
		private Map<String, String> environment()
		{
			return new HashMap<>(Map.of("PATH", programs.toString(), Platform.current().homeVariable(), home.toString()));
		}

		/**
		 * Returns a launch's arguments, with a bound whose requesting session is sandboxed if it may write some path.
		 *
		 * @param parentWriteRoots the folders and files that the requesting session's commands may write, or an empty list
		 *                         if it has no sandbox
		 * @param options          the launch's further options
		 * @return the arguments
		 * @throws IOException if the files that the arguments name cannot be written
		 */
		private String[] arguments(List<Path> parentWriteRoots, String... options) throws IOException
		{
			List<String> writeRoots = new ArrayList<>();
			for (Path writeRoot : parentWriteRoots)
				writeRoots.add(JSON.writeValueAsString(writeRoot.toString()));
			String parentWrites = "";
			if (!writeRoots.isEmpty())
			{
				parentWrites = """
					{"write_roots": [%s], "write_denials": [], "protected_sources": [], "write_uncertainties": []}
					""".formatted(String.join(", ", writeRoots));
			}
			Path bound = Files.writeString(root.resolve("policy-bound.json"), """
				{"format_version": 4, "sandboxed": true, "write_roots": [%s], "write_denials": [], "read_denials": [],
				 "parent_read_denials": [], "read_reallowances": [], "parent_read_reallowances": [],
				 "hosts": ["api.openai.com"], "allow_local_binding": false, "sandbox_selection": {}, "parent_writes": [%s]}
				""".formatted(JSON.writeValueAsString(root.toString()), parentWrites));

			List<String> arguments = new ArrayList<>(List.of("serve", "--artifact", root.resolve("artifact").toString(),
				"--project", root.resolve("project").toString(), "--results", root.resolve("results").toString(), "--model",
				"gpt-6-luna", "--effort", "low", PolicyBoundFile.OPTION, bound.toString(),
				RunnerInputFile.digestOption(PolicyBoundFile.OPTION), Sha256.of(Files.readAllBytes(bound)).hex()));
			arguments.addAll(List.of(options));
			// A runner under a sandbox starts only a codex program that a request server checked
			return CheckedProgramFile.runnerArguments(arguments, root.resolve("request"), root.resolve("program")).
				toArray(String[]::new);
		}
	}
}
