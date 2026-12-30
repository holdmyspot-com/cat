package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.runner.CodexAuthentication;
import com.holdmyspot.cat.codex.runner.CodexKeyFileCommand;
import com.holdmyspot.cat.codex.runner.CodexRunnerCli;
import com.holdmyspot.cat.codex.runner.CodexSearchPathCommand;
import com.holdmyspot.cat.codex.runner.CodexSessionLogin;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.policy.CheckedProgramFile;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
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
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Tests the checks that {@link CodexRunnerCli} makes of the source's token command, which the login service runs
 * outside every sandbox. No test runs a command: a launch that passes the checks ends when it opens its login, for
 * which the runner's environment names no login service.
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
	 * A provider's table whose token command is {@code print-key}.
	 */
	private static final String PRINT_KEY_TABLE = """
		[model_providers.gateway.auth]
		command = "print-key"
		""";
	/**
	 * The words with which a refusal tells the user how to replace a command that CAT does not accept. A user who moves
	 * a command into a script passes it each file that holds a secret, because CAT checks no file that only a script
	 * names.
	 */
	private static final String SCRIPT_RECOVERY = "Move the command's logic into one script file, name that file by " +
		"its absolute path, and pass it each file that holds a secret as an argument";

	/**
	 * What a refusal says of a program that CAT does not approve.
	 */
	private static final String NOT_APPROVED =
		", which is neither an approved program nor a script file named by its absolute path";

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
	 * Returns whether the requesting session is sandboxed, for a refusal that every launch makes.
	 *
	 * @return each state
	 */
	@DataProvider
	public static Object[][] sandboxStates()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a launch is refused when the command's {@code PATH} names a folder by a relative path, under which a
	 * bare program name could lead to a file of the command's working folder.
	 *
	 * @param sandboxed whether the requesting session is sandboxed
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "sandboxStates")
	public void refusesCommandOnRelativePath(boolean sandboxed) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			useCommand(folders.home(), "print-key");
			Map<String, String> environment = folders.environment();
			environment.put("PATH", folders.programs() + File.pathSeparator + ".");

			SessionRefusedException refusal = refusal(jvm, folders, environment, folders.parentWrites(sandboxed));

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
			approve(folders.home(), "missing");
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
	 * Returns programs that a command names by a path relative to its working folder, with whether the requesting session
	 * is sandboxed. CAT runs the command without a shell, so {@code ~} names no home folder there.
	 *
	 * @return the programs, each with each state
	 */
	@DataProvider
	public static Object[][] relativePrograms()
	{
		return new Object[][]{{"bin/print-key", false}, {"./print-key", false}, {"~/bin/print-key", false},
			{"bin/print-key", true}, {"./print-key", true}, {"~/bin/print-key", true}};
	}

	/**
	 * Verifies that a launch is refused when the command names its program by a relative path, naming the setting, the
	 * settings file, the program and what to do.
	 *
	 * @param program   the program
	 * @param sandboxed whether the requesting session is sandboxed
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "relativePrograms")
	public void refusesRelativeCommandProgram(String program, boolean sandboxed) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useCommand(folders.home(), program);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.parentWrites(sandboxed));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains(" runs " + program + ", a path relative to").contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Returns commands that name their script file, or the program that another program runs for them, by a relative
	 * path.
	 *
	 * @return the program followed by its arguments, and the relative path
	 */
	@DataProvider
	public static Object[][] relativeScripts()
	{
		return new Object[][]{{List.of("sh", "./token.sh"), "./token.sh"}, {List.of("bash", "token.sh"), "token.sh"},
			{List.of("python3", "scripts/token.py"), "scripts/token.py"},
			{List.of("eval", "./print-key"), "./print-key"}, {List.of("nohup", "./print-key"), "./print-key"},
			{List.of("timeout", "5", "./print-key"), "./print-key"}, {List.of("python3.12", "gen.py"), "gen.py"},
			{List.of("php", "gen.php"), "gen.php"}, {List.of("ksh", "x.sh"), "x.sh"},
			{List.of("awk", "-f", "x.awk"), "x.awk"}, {List.of("sh", "-c", "sh < ./key.sh"), "./key.sh"}};
	}

	/**
	 * Verifies that a launch is refused when the command's program runs a script file, or another program, that the
	 * command names by a relative path.
	 *
	 * @param commandLine the command's program followed by its arguments
	 * @param script      the relative path
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "relativeScripts")
	public void refusesRelativeCommandScript(List<String> commandLine, String script) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			String[] arguments = commandLine.subList(1, commandLine.size()).toArray(String[]::new);
			useCommand(folders.home(), commandLine.getFirst(), arguments);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of());

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains(" runs " + script + ", a path relative to").contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Returns programs that run code that their arguments hold or name, rather than doing one fixed thing.
	 *
	 * @return the programs
	 */
	@DataProvider
	public static Object[][] programsThatRunOtherCode()
	{
		return new Object[][]{{"sh"}, {"bash"}, {"env"}, {"nohup"}, {"timeout"}, {"xargs"}, {"eval"}, {"node"},
			{"python"}, {"ruby"}, {"perl"}, {"/usr/bin/env"}, {"setarch"}, {"prlimit"}, {"systemd-run"}, {"go"}, {"git"},
			{"ssh"}, {"docker"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the command's program runs other code
	 * and the user did not add it to the approved programs.
	 *
	 * @param program the program
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "programsThatRunOtherCode")
	public void refusesCommandThatRunsCode(String program) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useCommand(folders.home(), program, "token");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains(" runs " + program + NOT_APPROVED).contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Returns the ways in which the requesting session's commands may change a file that the command names.
	 */
	public enum Change
	{
		/**
		 * The commands may write the file.
		 */
		FILE,
		/**
		 * The commands may write the folder that holds the file.
		 */
		FOLDER,
		/**
		 * The name is a symbolic link to a folder that the commands may write.
		 */
		LINK,
		/**
		 * The file does not exist and the commands may create it.
		 */
		MISSING
	}

	/**
	 * Returns each way in which a requesting session's commands may change a file that the command names, with each way
	 * of naming it.
	 *
	 * @return the change, and the argument with {@code %s} in place of the file
	 */
	@DataProvider
	public static Object[][] changeableFiles()
	{
		return new Object[][]{{Change.FILE, "%s"}, {Change.FOLDER, "%s"}, {Change.LINK, "%s"}, {Change.MISSING, "%s"},
			{Change.FILE, "--key=%s"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when its commands may change a file that
	 * the command names in an argument.
	 *
	 * @param change   how the commands may change the file
	 * @param argument the argument with {@code %s} in place of the file
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "changeableFiles")
	public void refusesChangeableCommandFile(Change change, String argument) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Path keys = Files.createDirectories(folders.root().resolve("keys"));
			Path key = keys.resolve("key");
			Path writable = keys;
			switch (change)
			{
				case FILE -> writable = CodexSourceHomes.secret(key);
				case FOLDER -> CodexSourceHomes.secret(key);
				case LINK ->
				{
					// Every launch refuses a link to a key file, so only a link to a folder reaches this check
					writable = folders.written();
					Files.createSymbolicLink(key, Files.createDirectory(writable.resolve("target")));
				}
				case MISSING ->
				{
					// The command reads whatever the commands create under the name
				}
			}
			useCommand(folders.home(), "print-key", argument.formatted(key));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(writable));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).contains(key.toString());
		}
	}

	/**
	 * Verifies that a launch goes on to open its login when the command names a key file that only its owner may read
	 * and no requesting session's commands may change.
	 *
	 * @param sandboxed whether the requesting session is sandboxed
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "sandboxStates")
	public void startsCommandWithKeyFile(boolean sandboxed) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Path key = CodexSourceHomes.secret(folders.root().resolve("key"));
			useCommand(folders.home(), "print-key", key.toString());

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), folders.parentWrites(sandboxed));

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on to open its login with a command whose program
	 * is a script file that the command names by its full path, although the script runs {@code git}.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void startsScriptFileCommand() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path script = Files.writeString(folders.programs().resolve("print-key.sh"), "#!/bin/sh\ngit credential fill\n");
			requireThat(script.toFile().setExecutable(true), "executable").isTrue();
			useCommand(folders.home(), script.toString());

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Returns the tools that run the commands that their arguments or their configuration give them, and whose other
	 * words name no script.
	 *
	 * @return the tools' names
	 */
	@DataProvider
	public static Object[][] commandRunningTools()
	{
		return new Object[][]{{"git"}, {"ssh"}, {"docker"}};
	}

	/**
	 * Verifies that a launch with no sandboxed requesting session goes on to open its login with a command whose program
	 * is such a tool.
	 *
	 * @param tool the tool's name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandRunningTools")
	public void startsUnsandboxedToolCommand(String tool) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), tool);
			useCommand(folders.home(), tool, "token");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of());

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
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
			useCommand(folders.home(), word, "--name", "Jane Doe", "a=b", "$x", ";");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Verifies that a launch with no sandboxed requesting session goes on to open its login with a command that runs a
	 * shell with a pipeline.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void startsUnsandboxedShellCommand() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			useCommand(folders.home(), "sh", "-c", "cat ~/key | tr -d ' '");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of());

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Returns arguments that name an entry of the source home, the folder that the command runs in: by a relative name
	 * or by a path that is attached to a short option. A path under {@code ~/} that is attached to an option is also
	 * checked as a file of the home folder, and the refusal of such a file asks for a copy that cannot change.
	 *
	 * @return each argument, the entry's name, and the words with which the refusal tells the user how to recover
	 */
	@DataProvider
	public static Object[][] argumentsNamingEntries()
	{
		return new Object[][]{{"key", "key", SCRIPT_RECOVERY}, {"--file=key", "key", SCRIPT_RECOVERY},
			{"-Fkey", "key", SCRIPT_RECOVERY}, {"-F~/key", "key", "name a copy that they cannot change"},
			{"conf", "conf", SCRIPT_RECOVERY}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when an argument of the command names a file
	 * or folder that the session's commands may write.
	 *
	 * @param argument the argument
	 * @param name     the entry's name, which is a folder's if it is {@code conf}
	 * @param recovery the words with which the refusal tells the user how to recover
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "argumentsNamingEntries")
	public void refusesArgumentNamingEntry(String argument, String name, String recovery) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Path entry = createEntry(folders.home(), name);
			useCommand(folders.home(), "print-key", argument);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(entry));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains(entry.toString()).contains(recovery);
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when an argument of the command names by
	 * an absolute path a folder that the session's commands may write.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesFolderNamedByAbsolutePath() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Path entry = createEntry(folders.home(), "conf");
			useCommand(folders.home(), "print-key", entry.toString());

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(entry));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains(entry.toString());
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when an argument of the command starts with
	 * {@code ~}, which the program receives unchanged, and the file of that name in the command's folder is one that the
	 * session's commands may write.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesLiteralTildeArgument() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Path entry = createEntry(Files.createDirectories(folders.home().resolve("~")), "key");
			useCommand(folders.home(), "print-key", "~/key");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(entry));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains("The argument ./~/key names ").contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when an argument of the command starts with
	 * {@code ~} and the file of that name in the home folder, which the program may read, is one that the session's
	 * commands may write.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesTildeArgumentOfHomeEntry() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Path entry = createEntry(folders.home(), "key");
			useCommand(folders.home(), "print-key", "~/key");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(entry));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains(entry.toString());
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when an argument of the command starts with
	 * {@code ~}, which the program receives unchanged, and the session's commands may create the file of that name in the
	 * command's folder, which does not exist yet.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesLiteralTildeArgumentOfNewFile() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			useProvider(folders.home(), """
				[model_providers.gateway.auth]
				command = "print-key"
				args = ["~/key"]
				cwd = %s
				""".formatted(JSON.writeValueAsString(folders.written().toString())));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains("The argument ./~/key names ").contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on when an argument of the command that does not
	 * start with {@code ~} names nothing, although the session's commands may write the command's folder.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void startsNewNamesOfWrittenCommandFolder() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			useProvider(folders.home(), """
				[model_providers.gateway.auth]
				command = "print-key"
				args = ["missing", "op://vault/item"]
				cwd = %s
				""".formatted(JSON.writeValueAsString(folders.written().toString())));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Verifies that a relative name of an argument is read in the folder that the command's {@code cwd} names.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesEntryOfCommandFolder() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Path entry = createEntry(folders.written(), "key");
			useProvider(folders.home(), """
				[model_providers.gateway.auth]
				command = "print-key"
				args = ["key"]
				cwd = %s
				""".formatted(JSON.writeValueAsString(folders.written().toString())));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains(entry.toString());
		}
	}

	/**
	 * Returns arguments that name nothing that the requesting session's commands may write.
	 *
	 * @return each argument list: one of names that no entry has, and one of names of entries that the session's commands
	 *         may not write
	 */
	@DataProvider
	public static Object[][] argumentsNamingNothingWritable()
	{
		return new Object[][]{{List.of("missing", "print-key")}, {List.of("key", "conf")}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on when no argument of the command names a file or
	 * folder that the session's commands may write.
	 *
	 * @param arguments the command's arguments
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "argumentsNamingNothingWritable")
	public void startsArgumentsNamingNothingWritable(List<String> arguments) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			createEntry(folders.home(), "key");
			createEntry(folders.home(), "conf");
			useCommand(folders.home(), "print-key", arguments.toArray(String[]::new));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Returns how a command can name a program that is a link to a program that runs other code.
	 *
	 * @return whether the command names the link by its path rather than by a name on {@code PATH}, and the name of the
	 *         link's target
	 */
	@DataProvider
	public static Object[][] linkedPrograms()
	{
		return new Object[][]{{false, "python3"}, {true, "python3"}, {false, "git"}, {true, "ssh"}, {false, "docker"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the command's program is a link whose
	 * final target runs other code.
	 *
	 * @param byPath whether the command names the link by its path
	 * @param name   the name of the link's target
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "linkedPrograms")
	public void refusesCommandLinkedToCodeRunner(boolean byPath, String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path target = installProgram(folders.programs(), name);
			// Windows names the link with the program's extension, as it does the target
			Path link = Files.createSymbolicLink(folders.programs().resolve(target.getFileName().toString().
				replace(name, "print-key")), target);
			String program = "print-key";
			if (byPath)
				program = link.toString();
			useCommand(folders.home(), program, "token");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains(" runs " + program + ", which links to " + target + ", and " + name +
					" is not an approved program").
				contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Returns commands that a sandboxed requester's configuration may run without the user adding their programs.
	 *
	 * @return each program, followed by its arguments
	 */
	@DataProvider
	public static Object[][] builtInPrograms()
	{
		return new Object[][]{{List.of("cat", "token")}, {List.of("security", "find-generic-password", "-w")},
			{List.of("security", "find-internet-password", "-w")}, {List.of("secret-tool", "lookup", "service", "key")},
			{List.of("op", "read", "op://vault/key")}, {List.of("op", "item", "get", "key")}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on to open its login with a command that CAT
	 * approves, although the user added no program.
	 *
	 * @param line the program, followed by its arguments
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "builtInPrograms")
	public void startsBuiltInCommand(List<String> line) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Files.delete(additions(folders.home()));
			installProgram(folders.programs(), line.getFirst());
			useCommand(folders.home(), line.getFirst(), line.subList(1, line.size()).toArray(String[]::new));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Returns commands that run a program which can run other programs in a form other than reading a value.
	 *
	 * @return each program, followed by its arguments, with the forms of the program that CAT accepts
	 */
	@DataProvider
	public static Object[][] unacceptedForms()
	{
		String op = "`op read ...` or `op item get ...`";
		String security = "`security find-generic-password ...` or `security find-internet-password ...`";
		return new Object[][]{{List.of("op", "run", "--", "sh"), op}, {List.of("op"), op},
			{List.of("op", "item", "delete", "key"), op}, {List.of("op", "read op://vault/key"), op},
			{List.of("security", "delete-generic-password"), security}, {List.of("security", "-i"), security}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the command runs a program that can
	 * run other programs in a form other than reading a value, naming the forms that CAT accepts.
	 *
	 * @param line  the program, followed by its arguments
	 * @param forms the forms that CAT accepts
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "unacceptedForms")
	public void refusesUnacceptedForm(List<String> line, String forms) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), line.getFirst());
			useCommand(folders.home(), line.getFirst(), line.subList(1, line.size()).toArray(String[]::new));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).contains(forms).
				contains("add \"" + line.getFirst() + "\" to \"programs\" in " + additions(folders.home())).
				contains(SCRIPT_RECOVERY);
		}
	}

	/**
	 * Returns the approved programs that a sandboxed requester's command may run only to read a value.
	 *
	 * @return the programs' names
	 */
	@DataProvider
	public static Object[][] limitedPrograms()
	{
		return new Object[][]{{"op"}, {"secret-tool"}, {"security"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on to open its login with any command of a
	 * program that passes only to read a value, when the user added that program.
	 *
	 * @param name the program's name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "limitedPrograms")
	public void startsAddedProgramInAnyForm(String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), name);
			approve(folders.home(), name);
			useCommand(folders.home(), name, "run");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on to open its login with a script file that the
	 * command names by its full path, whatever arguments the command gives it, when the script has the name of a program
	 * that passes only to read a value.
	 *
	 * @param name the script's name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "limitedPrograms")
	public void startsScriptNamedLikeLimitedProgram(String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path script = Files.writeString(folders.programs().resolve(name), "#!/bin/sh\n");
			requireThat(script.toFile().setExecutable(true), "executable").isTrue();
			useCommand(folders.home(), script.toString(), "run");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the session's commands may write a
	 * script file that has the name of a program that passes only to read a value, and that the refusal is about that
	 * file rather than about the command's form.
	 *
	 * @param name the script's name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "limitedPrograms")
	public void refusesChangeableLimitedNameScript(String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path script = Files.writeString(folders.written().resolve(name), "#!/bin/sh\n");
			requireThat(script.toFile().setExecutable(true), "executable").isTrue();
			useCommand(folders.home(), script.toString(), "run");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains(script.toString()).doesNotContain(" only as ");
		}
	}

	/**
	 * Returns how a command names a program that CAT does not approve.
	 *
	 * @return whether the command names the program by its path rather than by a name on {@code PATH}
	 */
	@DataProvider
	public static Object[][] unapprovedPrograms()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when the command's program is neither
	 * approved nor a script file, naming the program, the file that approves programs and that a program there runs
	 * outside the sandbox.
	 *
	 * @param byPath whether the command names the program by its path
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "unapprovedPrograms")
	public void refusesUnapprovedCommand(boolean byPath) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path program = installProgram(folders.programs(), "print-other");
			String named = "print-other";
			if (byPath)
				named = program.toString();
			useCommand(folders.home(), named);

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains(" runs " + named + NOT_APPROVED).contains(SCRIPT_RECOVERY).
				contains("add \"print-other\" to \"programs\" in " + additions(folders.home())).
				contains("which lets " + named + " run outside every sandbox");
		}
	}

	/**
	 * Returns programs that CAT approves only when the user adds them, tools and interpreters included.
	 *
	 * @return the programs' names
	 */
	@DataProvider
	public static Object[][] addablePrograms()
	{
		return new Object[][]{{"git"}, {"ssh"}, {"docker"}, {"python3"}, {"print-other"}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session goes on to open its login with a command whose program
	 * the user added to the approved programs.
	 *
	 * @param name the program's name
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "addablePrograms")
	public void startsAddedCommand(String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), name);
			approve(folders.home(), name);
			useCommand(folders.home(), name, "--token");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()));

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Returns what a requesting session's commands may write that would let them change the file of added programs.
	 *
	 * @return the file or folder, relative to the runner's home folder, which the empty path names
	 */
	@DataProvider
	public static Object[][] changeableAdditions()
	{
		return new Object[][]{{".cat/key_helper_programs.json"}, {".cat"}, {""}};
	}

	/**
	 * Verifies that a launch under a sandboxed requesting session is refused when only an added program approves the
	 * command and the session's commands may change the file that adds it.
	 *
	 * @param writable what the commands may write, relative to the runner's home folder
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "changeableAdditions")
	public void refusesCommandAddedInChangeableFile(String writable) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			useCommand(folders.home(), "print-key");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(),
				List.of(folders.written(), folders.home().resolve(writable)));

			requireThat(refusal.getMessage(), "message").contains(command(AUTH, folders.home())).
				contains(" runs print-key").contains(additions(folders.home()).toString()).
				contains("CAT does not read that file");
		}
	}

	/**
	 * Verifies that a launch with no sandboxed requesting session goes on to open its login with a command whose program
	 * CAT does not approve.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void startsUnsandboxedUnapprovedCommand() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-other");
			useCommand(folders.home(), "print-other");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of());

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Verifies that under a sandboxed requester the command of a harness home passes the checks of a source home's
	 * command: a program that the requester's commands may change is refused.
	 *
	 * @param setting the command's setting
	 * @param table   the provider's table
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandSettings")
	public void refusesHarnessHomeCommand(String setting, String table) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path program = installProgram(folders.written(), "print-key");
			Path harnessHome = harnessHome(folders, table.formatted(JSON.writeValueAsString(program.toString())));
			CodexAuthentication authentication = CodexAuthentication.ofHarnessHome(harnessHome, Map.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> authentication.withTrustedCommand(JSON, writing(folders.written()), false, List.of(),
					folders.environment()));

			requireThat(refusal.getMessage(), "message").contains(harnessCommand(setting, harnessHome)).
				contains(program.toString());
		}
	}

	/**
	 * Verifies that under a sandboxed requester the harness is told to run the program's file that the checks passed with
	 * the runner's {@code PATH}, in the folder that they read the command's relative names in, and that the harness home
	 * stays as it was.
	 *
	 * @param setting the command's setting
	 * @param table   the provider's table
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandSettings")
	public void startsHarnessHomeCommand(String setting, String table) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			Path program = installProgram(folders.programs(), "print-key");
			Path harnessHome = harnessHome(folders, table.formatted("\"print-key\"") + "args = [\"keys/api.key\"]\n");
			Files.createDirectories(harnessHome.resolve("keys"));
			createEntry(harnessHome.resolve("keys"), "api.key");
			String configuration = Files.readString(harnessHome.resolve("config.toml"));
			Path env = null;
			if (!Platform.current().isWindows())
				env = folders.system().resolve("env");
			CodexKeyFileCommand.Invocation expected = CodexSearchPathCommand.invocation("the command", env,
				folders.environment().get("PATH"), List.of(program.toString(), "keys/api.key"), Platform.current(),
				Path.of(System.getProperty("java.home")), System.getProperty("jdk.module.path"));

			try (CodexSessionLogin login = CodexAuthentication.ofHarnessHome(harnessHome, Map.of()).
				withTrustedCommand(JSON, writing(folders.written()), false, List.of(), folders.environment()).
				open(folders.environment()))
			{
				JsonNode command = new TomlMapper().readTree(login.settings(harnessHome));
				for (String name : setting.split("\\."))
					command = command.path(name);
				requireThat(command.path("command").asString(""), "command").isEqualTo(expected.program());
				List<String> arguments = new ArrayList<>();
				for (JsonNode argument : command.path("args"))
					arguments.add(argument.asString());
				requireThat(arguments, "arguments").isEqualTo(expected.arguments());
				requireThat(command.path("cwd").asString(""), "cwd").isEqualTo(harnessHome.toString());
			}
			requireThat(Files.readString(harnessHome.resolve("config.toml")), "configuration").isEqualTo(configuration);
		}
	}

	/**
	 * Verifies that a launch refuses the command of a harness home when the sessions' commands may change the file that
	 * {@code env} links to, which would start the command: both for a sandboxed requester and for the session itself.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesEnvTheSessionsMayChange() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows starts a harness home's command without env");
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Path env = folders.system().resolve("env");
			Files.delete(env);
			Files.createSymbolicLink(env, installProgram(folders.written(), "env"));
			Path harnessHome = harnessHome(folders, PRINT_KEY_TABLE);
			CodexAuthentication authentication = CodexAuthentication.ofHarnessHome(harnessHome, Map.of());
			ParentPolicy writer = writing(folders.written()).getFirst();

			SessionRefusedException requested = expectThrows(SessionRefusedException.class,
				() -> authentication.withTrustedCommand(JSON, List.of(writer), false, List.of(), folders.environment()));
			requireThat(requested.getMessage(), "message").contains(env.toString());

			try (CodexSessionLogin login = authentication.
				withTrustedCommand(JSON, List.of(), true, List.of(), folders.environment()).
				open(folders.environment()))
			{
				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> login.requireUnchangeableBy(writer));

				requireThat(refusal.getMessage(), "message").contains(env.toString());
			}
		}
	}

	/**
	 * Verifies that a launch of a sandboxed session refuses the command of a harness home when {@code PATH} leads to no
	 * {@code env}, without which the session's commands could choose what the command runs.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesCommandWithoutEnv() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows starts a harness home's command without env");
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Files.delete(folders.system().resolve("env"));
			Path harnessHome = harnessHome(folders, PRINT_KEY_TABLE);
			CodexAuthentication authentication = CodexAuthentication.ofHarnessHome(harnessHome, Map.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> authentication.withTrustedCommand(JSON, List.of(), true, List.of(), folders.environment()));

			requireThat(refusal.getMessage(), "message").contains("needs env").contains("PATH");
		}
	}

	/**
	 * Verifies that a launch whose requester has no sandbox refuses the command of a harness home for a confined session
	 * whose commands may change the program.
	 *
	 * @param setting the command's setting
	 * @param table   the provider's table
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "commandSettings")
	public void refusesCommandTheSessionMayChange(String setting, String table) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Path harnessHome = harnessHome(folders, table.formatted("\"print-key\""));
			ParentPolicy session = writing(folders.programs()).getFirst();

			try (CodexSessionLogin login = CodexAuthentication.ofHarnessHome(harnessHome, Map.of()).
				withTrustedCommand(JSON, List.of(), true, List.of(), folders.environment()).open(folders.environment()))
			{
				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> login.requireUnchangeableBy(session));

				requireThat(refusal.getMessage(), "message").contains(harnessCommand(setting, harnessHome)).
					contains(folders.programs().toString());
			}
		}
	}

	/**
	 * Returns the settings of a token command, each for a launch whose requesting session has a sandbox and for one in
	 * which only the launched session has one.
	 *
	 * @return the setting, the provider's table, and whether the requesting session is sandboxed
	 */
	@DataProvider
	public static Object[][] sandboxedCommandSettings()
	{
		List<Object[]> cases = new ArrayList<>();
		for (Object[] command : commandSettings())
		{
			cases.add(new Object[]{command[0], command[1], false});
			cases.add(new Object[]{command[0], command[1], true});
		}
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Verifies that a launch that a sandbox applies to refuses a source home's command that names, by a relative path, a
	 * file in a subfolder of the project.
	 *
	 * @param setting            the command's setting
	 * @param table              the provider's table
	 * @param sandboxedRequester whether the requesting session is sandboxed
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "sandboxedCommandSettings")
	public void refusesCommandOfSubfolderKey(String setting, String table, boolean sandboxedRequester)
		throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Path project = folders.root().resolve("project");
			createEntry(Files.createDirectories(project.resolve("keys")), "api.key");
			useProvider(folders.home(), table.formatted("\"print-key\"") + relativeArgument("keys/api.key", project));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(),
				folders.parentWrites(sandboxedRequester));

			requireThat(refusal.getMessage(), "message").
				contains(command(setting, folders.home()) + " names keys/api.key,").
				contains("Move the key outside the project and name it by its full path");
		}
	}

	/**
	 * Verifies that a launch that a sandbox applies to refuses a harness home's command that names, by a relative path
	 * from the harness home, a file in a subfolder of the project.
	 *
	 * @param setting            the command's setting
	 * @param table              the provider's table
	 * @param sandboxedRequester whether the requesting session is sandboxed
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "sandboxedCommandSettings")
	public void refusesHarnessCommandOfSubfolderKey(String setting, String table, boolean sandboxedRequester)
		throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			createEntry(Files.createDirectories(folders.root().resolve("project/keys")), "api.key");
			Path harnessHome = harnessHome(folders, table.formatted("\"print-key\"") +
				"args = [\"../project/keys/api.key\"]\n");

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(),
				folders.parentWrites(sandboxedRequester), RunnerArguments.HARNESS_HOME_OPTION, harnessHome.toString());

			requireThat(refusal.getMessage(), "message").
				contains(harnessCommand(setting, harnessHome) + " names ../project/keys/api.key,");
		}
	}

	/**
	 * Verifies that a launch whose project is a copy that a request carried refuses a command that names, by a relative
	 * path, a file in a subfolder of the folder that the copy was made of.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesSubfolderKeyOfOriginalProject() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Path original = folders.root().resolve("original");
			createEntry(Files.createDirectories(original.resolve("keys")), "api.key");
			useProvider(folders.home(), PRINT_KEY_TABLE + relativeArgument("keys/api.key", original));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of(folders.written()),
				RunnerArguments.ORIGINAL_PROJECT_OPTION, original.toString());

			requireThat(refusal.getMessage(), "message").
				contains(command(AUTH, folders.home()) + " names keys/api.key,");
		}
	}

	/**
	 * Returns relative names that a sandbox's launch accepts, each with the folder that the command runs in.
	 *
	 * @return the folder, below the test's directory, and the file's path below the folder
	 */
	@DataProvider
	public static Object[][] acceptedRelativeFiles()
	{
		return new Object[][]{
			// A file directly in the project
			{"project", "api.key"},
			// A file in a subfolder of a folder outside the project
			{"runner-home", "keys/api.key"}};
	}

	/**
	 * Verifies that a launch of a sandboxed session goes on to open its login with a command that names, by a relative
	 * path, a file directly in the project or a file outside the project.
	 *
	 * @param folder the folder that the command runs in, below the test's directory
	 * @param file   the file's path below that folder
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "acceptedRelativeFiles")
	public void startsCommandOfRelativeFile(String folder, String file) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Folders folders = Folders.create(cleanup, jvm);
			installProgram(folders.programs(), "print-key");
			Path directory = folders.root().resolve(folder);
			Path key = directory.resolve(file);
			createEntry(Files.createDirectories(key.getParent()), key.getFileName().toString());
			useProvider(folders.home(), PRINT_KEY_TABLE + relativeArgument(file, directory));

			SessionRefusedException refusal = refusal(jvm, folders, folders.environment(), List.of());

			requireThat(refusal.getMessage(), "message").contains(NO_LOGIN_SERVICE);
		}
	}

	/**
	 * Returns the settings of a token command's table by which it names a file relative to a folder that it runs in.
	 *
	 * @param name      the file's relative path
	 * @param directory the folder
	 * @return the TOML text of the {@code args} and {@code cwd} settings
	 */
	private static String relativeArgument(String name, Path directory)
	{
		return "args = [%s]\ncwd = %s\n".formatted(JSON.writeValueAsString(name),
			JSON.writeValueAsString(directory.toString()));
	}

	/**
	 * Writes a harness home whose {@code config.toml} selects a custom provider.
	 *
	 * @param folders the launch's folders
	 * @param table   the provider's settings
	 * @return the harness home
	 * @throws IOException if the home cannot be written
	 */
	private static Path harnessHome(Folders folders, String table) throws IOException
	{
		Path harnessHome = Files.createDirectories(folders.root().resolve("harness-home"));
		CodexSourceHomes.ownerOnly(CodexSourceHomes.configuration(harnessHome, """
			model_provider = "gateway"
			[model_providers.gateway]
			base_url = "https://gateway.example/v1"
			""" + table));
		return harnessHome;
	}

	/**
	 * Returns the words with which a refusal names a harness home's command.
	 *
	 * @param setting     the command's setting
	 * @param harnessHome the harness home
	 * @return the words
	 */
	private static String harnessCommand(String setting, Path harnessHome)
	{
		return "the token command of " + setting + " in " + harnessHome.resolve("config.toml");
	}

	/**
	 * Returns the policy of one sandboxed session whose commands may write a folder.
	 *
	 * @param folder the folder
	 * @return the policy, as the only one of a list
	 */
	private static List<ParentPolicy> writing(Path folder)
	{
		return List.of(new ParentPolicy(true, List.of(folder), List.of(), List.of(), List.of(), HostAccess.ALL, false,
			List.of()));
	}

	/**
	 * Returns the file in which a user adds approved programs.
	 *
	 * @param home the runner's home folder
	 * @return the file
	 */
	private static Path additions(Path home)
	{
		return home.resolve(".cat").resolve("key_helper_programs.json");
	}

	/**
	 * Adds programs to the approved ones.
	 *
	 * @param home     the runner's home folder
	 * @param programs the programs' names, which replace those that the user added before
	 * @throws IOException if the file cannot be written
	 */
	private static void approve(Path home, String... programs) throws IOException
	{
		Path file = additions(home);
		Files.createDirectories(file.getParent());
		Files.writeString(file, JSON.writeValueAsString(Map.of("format_version", 1, "programs", List.of(programs))));
	}

	/**
	 * Creates the file or folder of an argument. A file is one that its owner alone may use, so that the check of a key
	 * file's mode passes it.
	 *
	 * @param folder the folder that holds it
	 * @param name   its name, which is a folder's if it is {@code conf}
	 * @return its path
	 * @throws IOException if it cannot be written
	 */
	private static Path createEntry(Path folder, String name) throws IOException
	{
		if (name.equals("conf"))
			return Files.createDirectories(folder.resolve(name));
		return CodexSourceHomes.ownerOnly(Files.writeString(folder.resolve(name), "key\n"));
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
	 * @param home      the source home
	 * @param program   the command's program
	 * @param arguments the command's arguments
	 * @throws IOException if the configuration cannot be written
	 */
	private static void useCommand(Path home, String program, String... arguments) throws IOException
	{
		useProvider(home, """
			[model_providers.gateway.auth]
			command = %s
			args = %s
			""".formatted(JSON.writeValueAsString(program), JSON.writeValueAsString(arguments)));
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
	 * @param programs the folder that {@code PATH} names first, before that of {@code env}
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
			Path home = CodexSourceHomes.create(root, "runner-home");
			// The fixtures' own token command is one that the user added
			approve(home, "print-key");
			installProgram(Files.createDirectories(root.resolve("system")), "env");
			return new Folders(root, home, Files.createDirectories(root.resolve("programs")),
				Files.createDirectories(root.resolve("written")));
		}

		/**
		 * Returns the folder of {@code PATH} that holds a stand-in for {@code env}, which starts a harness home's
		 * command.
		 *
		 * @return the folder
		 */
		private Path system()
		{
			return root.resolve("system");
		}

		/**
		 * Returns what a requesting session's commands may write.
		 *
		 * @param sandboxed whether the requesting session is sandboxed
		 * @return the folder that the commands may write, or an empty list if the session has no sandbox
		 */
		private List<Path> parentWrites(boolean sandboxed)
		{
			if (sandboxed)
				return List.of(written);
			return List.of();
		}

		/**
		 * Returns the runner's environment, which names no login service.
		 *
		 * @return the variables, which the caller may change
		 */
		private Map<String, String> environment()
		{
			return new HashMap<>(Map.of("PATH", programs + File.pathSeparator + system(),
				Platform.current().homeVariable(), home.toString()));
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
				{"format_version": 5, "sandboxed": true, "write_roots": [%s], "write_denials": [], "read_denials": [],
				 "parent_read_denials": [], "read_reallowances": [], "parent_read_reallowances": [],
				 "hosts": ["api.openai.com"], "allow_local_binding": false, "sandbox_selection": {},
				 "confining_session_folders": [], "parent_writes": [%s]}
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
