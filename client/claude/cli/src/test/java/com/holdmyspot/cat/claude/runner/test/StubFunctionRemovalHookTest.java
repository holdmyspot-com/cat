package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.runner.StubFunctionRemovalHook;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.testng.SkipException;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the hook of a Claude session that removes the shell functions which would run in place of its stubs, by running
 * the hook's command and the file that it writes in a shell.
 */
public final class StubFunctionRemovalHookTest
{
	/**
	 * Creates a test instance.
	 */
	public StubFunctionRemovalHookTest()
	{
	}

	/**
	 * Verifies that, after the hook ran, a shell that defines functions of the stubbed names runs the stubs of the
	 * search path, and still runs its function of a name that has no stub.
	 *
	 * @throws IOException          if a fixture cannot be written or a shell cannot be run
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void runsStubInPlaceOfFunction() throws IOException, InterruptedException
	{
		requirePosixShell();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-stub-function-"));
			Path stubs = Files.createDirectories(root.resolve("stubs"));
			for (String name : List.of("find", "cat-fixture-tool"))
			{
				Path stub = Files.writeString(stubs.resolve(name), "#!/bin/sh\necho stub " + name + "\n");
				Files.setPosixFilePermissions(stub, PosixFilePermissions.fromString("rwxr-xr-x"));
			}
			Path environmentFile = Files.createFile(root.resolve("environment.sh"));
			String search = stubs + ":/usr/bin:/bin";

			run(root, Map.of("PATH", search, "CLAUDE_ENV_FILE", environmentFile.toString()), "sh", "-c",
				StubFunctionRemovalHook.command(List.of("cat-fixture-tool", "find")));
			String output = run(root, Map.of("PATH", search), "bash", "-c", """
				find() { echo function find; }
				cat-fixture-tool() { echo function tool; }
				grep() { echo function grep; }
				. "$1" && find && cat-fixture-tool && grep
				""", "bash", environmentFile.toString());

			requireThat(output, "output").isEqualTo("stub find\nstub cat-fixture-tool\nfunction grep\n");
		}
	}

	/**
	 * Verifies that a stub name that holds shell syntax reaches the shell as one word, so that no text of the name runs
	 * as a command, both when the hook runs and when a shell runs the file that it writes.
	 *
	 * @throws IOException          if a fixture cannot be written or a shell cannot be run
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void quotesNamesThatHoldShellSyntax() throws IOException, InterruptedException
	{
		requirePosixShell();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-stub-function-"));
			Path work = Files.createDirectories(root.resolve("work"));
			Path environmentFile = Files.createFile(root.resolve("environment.sh"));
			List<String> names = List.of("x; touch a", "$(touch b)", "`touch c`", "it's; touch d", "e\ntouch e",
				"-v", "f\" \\n");

			run(work, Map.of("PATH", "/usr/bin:/bin", "CLAUDE_ENV_FILE", environmentFile.toString()), "sh", "-c",
				StubFunctionRemovalHook.command(names));
			String output = run(work, Map.of("PATH", "/usr/bin:/bin"), "bash", "-c", ". \"$1\" && echo ran", "bash",
				environmentFile.toString());

			requireThat(Files.readString(environmentFile), "environmentFile").isEqualTo("""
				unset -f -- 'x; touch a' '$(touch b)' '`touch c`' 'it'"'"'s; touch d' 'e
				touch e' -v 'f" \\n' 2>/dev/null || true
				""");
			requireThat(output, "output").isEqualTo("ran\n");
			try (Stream<Path> files = Files.list(work))
			{
				requireThat(files.toList(), "filesThatNamesCreated").isEmpty();
			}
		}
	}

	/**
	 * Verifies that adding the hook to a settings file keeps every setting and hook that the file holds.
	 *
	 * @throws IOException if the settings file cannot be written
	 */
	@Test
	public void keepsExistingSettingsAndHooks() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-stub-function-"));
			Path settings = Files.writeString(root.resolve("settings.json"), """
				{"permissions": {"deny": ["Read(/a)"]},
				 "hooks": {"Stop": [{"hooks": [{"type": "command", "command": "echo stop"}]}],
				  "SessionStart": [{"matcher": "startup", "hooks": [{"type": "command", "command": "echo start"}]}]}}
				""");
			JsonMapper json = JsonMapper.builder().build();

			StubFunctionRemovalHook.addTo(json, settings, List.of("find"));

			requireThat(json.readTree(Files.readString(settings)), "settings").isEqualTo(json.readTree("""
				{"permissions": {"deny": ["Read(/a)"]},
				 "hooks": {"Stop": [{"hooks": [{"type": "command", "command": "echo stop"}]}],
				  "SessionStart": [{"matcher": "startup", "hooks": [{"type": "command", "command": "echo start"}]},
				   {"hooks": [{"type": "command", "command": "if [ -n \\"$CLAUDE_ENV_FILE\\" ]; then \
				printf '%s\\\\n' 'unset -f -- find 2>/dev/null || true' >> \\"$CLAUDE_ENV_FILE\\"; fi"}]}]}}
				"""));
		}
	}

	/**
	 * Verifies that a session whose stub directory holds no stub gets no hook, so its settings file stays as it was.
	 *
	 * @throws IOException if the settings file cannot be written
	 */
	@Test
	public void leavesSettingsAloneWithoutStubs() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-stub-function-"));
			Path settings = Files.writeString(root.resolve("settings.json"), "{ \"env\" : { } }\n");

			StubFunctionRemovalHook.addTo(JsonMapper.builder().build(), settings, List.of());

			requireThat(Files.readString(settings), "settings").isEqualTo("{ \"env\" : { } }\n");
		}
	}

	/**
	 * Skips a test on Windows, where the {@code sh} and {@code bash} that a process search finds need not be those of
	 * Git Bash.
	 *
	 * @throws SkipException if the platform is Windows
	 */
	private static void requirePosixShell()
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows has no POSIX shell that every installation provides");
	}

	/**
	 * Runs a program with only the given environment variables and returns its standard output.
	 *
	 * @param directory   the program's working directory
	 * @param environment the program's environment
	 * @param command     the program and its arguments
	 * @return the program's standard output
	 * @throws IOException          if the program cannot be run, does not exit, or exits with a nonzero status
	 * @throws InterruptedException if the thread is interrupted while it waits for the program
	 */
	private static String run(Path directory, Map<String, String> environment, String... command)
		throws IOException, InterruptedException
	{
		ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile());
		builder.environment().clear();
		builder.environment().putAll(environment);
		builder.redirectError(ProcessBuilder.Redirect.DISCARD);
		try (Process process = builder.start())
		{
			process.getOutputStream().close();
			String output = new String(process.getInputStream().readAllBytes(), UTF_8);
			if (!process.waitFor(60, TimeUnit.SECONDS))
			{
				process.destroyForcibly();
				throw new IOException(command[0] + " did not exit");
			}
			if (process.exitValue() != 0)
				throw new IOException(command[0] + " exited with status " + process.exitValue() + ": " + output);
			return output;
		}
	}
}
