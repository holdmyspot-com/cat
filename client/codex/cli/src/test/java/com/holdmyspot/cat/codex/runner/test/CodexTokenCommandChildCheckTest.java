package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.runner.CodexAuthentication;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexSessionLogin;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the check of the source's token command against what the commands of the launched session may write, which
 * {@link CodexRunner} makes through {@link CodexSessionLogin#requireUnchangeableBy}. The login service runs that
 * command outside every sandbox.
 */
public final class CodexTokenCommandChildCheckTest
{
	/**
	 * Writes the fixtures' files.
	 */
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public CodexTokenCommandChildCheckTest()
	{
	}

	/**
	 * A file of the token command that the launched session's commands may write.
	 */
	public enum Writable
	{
		/**
		 * The script that the command's argument names.
		 */
		SCRIPT,
		/**
		 * The program that {@code PATH} leads the command's bare program name to.
		 */
		PROGRAM
	}

	/**
	 * Returns whether the launched session has a sandbox whose commands may write only a folder that holds no file of the
	 * command, or no sandbox.
	 *
	 * @return each state
	 */
	@DataProvider
	public static Object[][] sessionsThatCannotChangeCommand()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that a login accepts a session whose commands cannot change what the token command uses, and a session
	 * without a sandbox, whose commands may write everything.
	 *
	 * @param sandboxed whether the session is sandboxed
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "sessionsThatCannotChangeCommand", timeOut = 60_000)
	public void acceptsSessionThatCannotChangeCommand(boolean sandboxed) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-command-child-")).
				toRealPath();
			Path programs = Files.createDirectory(root.resolve("programs"));
			Path scripts = Files.createDirectory(root.resolve("scripts"));
			TokenCommand command = TokenCommand.install(programs, scripts);
			Path source = command.source(root);
			Map<String, String> environment = command.environment(service, root);

			try (CodexSessionLogin login = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.current()).
				open(environment))
			{
				ParentPolicy child = ParentPolicy.UNSANDBOXED;
				if (sandboxed)
				{
					child = new ParentPolicy(true, List.of(root.resolve("written")), List.of(), List.of(), List.of(),
						HostAccess.ALL, false, List.of());
				}

				login.requireUnchangeableBy(child);
			}
		}
	}

	/**
	 * Returns each file of the token command that the launched session's commands may write.
	 *
	 * @return the file
	 */
	@DataProvider
	public static Object[][] writableFiles()
	{
		return new Object[][]{{Writable.SCRIPT}, {Writable.PROGRAM}};
	}

	/**
	 * Verifies that a launch is refused when the launched session's commands may write a file that the token command runs
	 * or reads outside every sandbox.
	 *
	 * @param writable the file that they may write
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "writableFiles", timeOut = 60_000)
	public void refusesFileThatSessionMayWrite(Writable writable) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-command-child-")).
				toRealPath();
			Path written = Files.createDirectory(root.resolve("written"));
			Path programs = Files.createDirectory(root.resolve("programs"));
			Path scripts = Files.createDirectory(root.resolve("scripts"));
			switch (writable)
			{
				case SCRIPT -> scripts = written;
				case PROGRAM -> programs = written;
			}
			TokenCommand command = TokenCommand.install(programs, scripts);
			Path source = command.source(root);
			Map<String, String> environment = command.environment(service, root);

			Path project = Files.createDirectory(root.resolve("project"));
			Files.writeString(project.resolve("README.md"), "project");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			// The refusal comes before the runner starts Codex, so no Codex program is needed
			String codex = root.resolve("missing-codex").toString();

			try (CodexSessionLogin login = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.current()).
				open(environment))
			{
				ChildPolicy bound = new ChildPolicy(List.of(root), List.of(), List.of(), List.of(), login.modelHosts(),
					false);
				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> new CodexRunner(Yielding.waiting(), artifact -> artifact, new PrintWriter(Writer.nullWriter())).
						start(root.resolve("artifact"), project, null, List.of(), manager, codex, environment,
							"gpt-6-luna", "low", false, null, List.of(), List.of(), 0, false, 0, bound, _ ->
							{
							}, new ExtraPermissions(List.of(written), ExtraPermissions.NONE.hosts()), null, login, false,
							null, null));

				Path named = command.script();
				if (writable == Writable.PROGRAM)
					named = command.program();
				requireThat(refusal.getMessage(), "message").contains(named.toString()).
					contains("model_providers.gateway.auth");
			}
		}
	}

	/**
	 * Verifies that a launch is refused when the launched session's commands may write a file that an argument of the
	 * token command names by a relative path, in the source home that the command runs in.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(timeOut = 60_000)
	public void refusesRelativeNameThatSessionMayWrite() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-command-child-")).
				toRealPath();
			Path programs = Files.createDirectory(root.resolve("programs"));
			Path scripts = Files.createDirectory(root.resolve("scripts"));
			TokenCommand installed = TokenCommand.install(programs, scripts);
			List<String> arguments = new ArrayList<>(installed.arguments());
			arguments.add("notes");
			TokenCommand command = new TokenCommand(installed.program(), installed.script(), arguments);
			Path source = command.source(root);
			// The command may read a key from a file that it names, so CAT refuses one that other users may read
			Path notes = CodexSourceHomes.ownerOnly(Files.writeString(source.resolve("notes"), "notes\n"));
			Map<String, String> environment = command.environment(service, root);

			try (CodexSessionLogin login = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.current()).
				open(environment))
			{
				ParentPolicy child = new ParentPolicy(true, List.of(notes), List.of(), List.of(), List.of(), HostAccess.ALL,
					false, List.of());

				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> login.requireUnchangeableBy(child));

				requireThat(refusal.getMessage(), "message").contains(notes.toString()).
					contains("model_providers.gateway.auth");
			}
		}
	}

	/**
	 * Returns launched sessions, each with code of a token command that names a program through an expansion.
	 *
	 * @return whether the session is sandboxed, and the code
	 */
	@DataProvider
	public static Object[][] expandingCommands()
	{
		return new Object[][]{{true, "\"${PWD:+echo}\" fixture-token"}, {true, "~+/print-key"},
			{false, "\"${PWD:+echo}\" fixture-token"}};
	}

	/**
	 * Verifies that a launch of a sandboxed session is refused when the code of the token command names a program
	 * through an expansion, because CAT cannot tell which file runs, and that a session without a sandbox starts.
	 *
	 * @param sandboxed whether the launched session is sandboxed
	 * @param code      the command's inline code
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "expandingCommands", timeOut = 60_000)
	public void refusesExpandingProgramIfSandboxed(boolean sandboxed, String code) throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("The token command's code is that of a POSIX shell");
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(null)))
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-command-child-")).
				toRealPath();
			Path programs = Files.createDirectory(root.resolve("programs"));
			Path scripts = Files.createDirectory(root.resolve("scripts"));
			Path shell = Files.createSymbolicLink(programs.resolve("sh"), Path.of("/bin/sh"));
			// The first code's expansion leads to echo, so that command prints a token when the login service runs it
			TokenCommand command = new TokenCommand(shell, Files.writeString(scripts.resolve("unused"), ""),
				List.of("-c", code));
			Path source = command.source(root);
			Map<String, String> environment = command.environment(service, root);

			try (CodexSessionLogin login = CodexAuthentication.read(
				new AuthenticationOptions(Optional.of(source), false), environment, Platform.current()).
				open(environment))
			{
				if (sandboxed)
				{
					ParentPolicy child = new ParentPolicy(true, List.of(root.resolve("written")), List.of(), List.of(),
						List.of(), HostAccess.ALL, false, List.of());

					SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
						() -> login.requireUnchangeableBy(child));

					requireThat(refusal.getMessage(), "message").
						contains("names a program or script through an expansion").
						contains("model_providers.gateway.auth");
				}
				else
					login.requireUnchangeableBy(ParentPolicy.UNSANDBOXED);
			}
		}
	}

	/**
	 * A token command: a stand-in program under another name, which prints the token by the script that its argument
	 * names. The stand-in is the platform's shell, which runs the script, except on Windows: there it is findstr.exe,
	 * which prints the script's line that holds the token, because CAT refuses the switch /c of cmd.exe, a path that
	 * names no drive.
	 *
	 * @param program   the program, which the command names by its bare name
	 * @param script    the script
	 * @param arguments the command's arguments
	 */
	private record TokenCommand(Path program, Path script, List<String> arguments)
	{
		/**
		 * Writes the program and the script.
		 *
		 * @param programs the folder that receives the program
		 * @param scripts  the folder that receives the script
		 * @return the command
		 * @throws IOException if they cannot be written
		 */
		private static TokenCommand install(Path programs, Path scripts) throws IOException
		{
			if (Platform.current().isWindows())
			{
				Path program = Files.copy(Path.of("C:/Windows/System32/findstr.exe"), programs.resolve("print-token.exe"));
				Path script = Files.writeString(scripts.resolve("token.txt"), "fixture-token\r\n");
				return new TokenCommand(program, script, List.of("fixture-token", script.toString()));
			}
			Path program = Files.createSymbolicLink(programs.resolve("print-token"), Path.of("/bin/sh"));
			Path script = Files.writeString(scripts.resolve("token.sh"), "echo fixture-token\n");
			return new TokenCommand(program, script, List.of(script.toString()));
		}

		/**
		 * Creates a source home whose custom provider runs the command.
		 *
		 * @param root the folder that receives the source home
		 * @return the source home
		 * @throws IOException if the files cannot be written
		 */
		private Path source(Path root) throws IOException
		{
			Path source = CodexSourceHomes.create(root, "source");
			CodexSourceHomes.ownerOnly(script);
			CodexSourceHomes.ownerOnly(CodexSourceHomes.configuration(source.resolve(".codex"), """
				model_provider = "gateway"
				[model_providers.gateway]
				base_url = "https://gateway.example/v1"
				[model_providers.gateway.auth]
				command = %s
				args = %s
				""".formatted(JSON.writeValueAsString(program.getFileName().toString()),
				JSON.writeValueAsString(arguments))));
			return source;
		}

		/**
		 * Returns a runner's environment whose {@code PATH} leads to the program.
		 *
		 * @param service the login service
		 * @param root    the folder that receives the runner's home folder
		 * @return the environment
		 * @throws IOException if the home folder cannot be written
		 */
		private Map<String, String> environment(CodexLoginService service, Path root) throws IOException
		{
			Map<String, String> environment = new HashMap<>(CodexLoginServices.runnerEnvironment(service, Map.of()));
			environment.put("PATH", program.getParent() + File.pathSeparator + environment.get("PATH"));
			environment.put(Platform.current().homeVariable(),
				Files.createDirectory(root.resolve("runner-home")).toString());
			return environment;
		}
	}
}
