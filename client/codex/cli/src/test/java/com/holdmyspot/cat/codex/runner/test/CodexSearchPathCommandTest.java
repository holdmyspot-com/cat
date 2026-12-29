package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.runner.CodexKeyFileCommand;
import com.holdmyspot.cat.codex.runner.CodexSearchPathCommand;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the token command of a model provider that runs another command with a given command search path.
 */
public final class CodexSearchPathCommandTest
{
	private static final Path JAVA_HOME = Path.of(System.getProperty("java.home"));

	/**
	 * Verifies that on a platform with {@code env}, {@code env} sets {@code PATH} and starts the command.
	 *
	 * @throws SessionRefusedException if the command is refused
	 */
	@Test
	public void startsCommandThroughEnv() throws SessionRefusedException
	{
		Path env = JAVA_HOME.resolve("env");

		CodexKeyFileCommand.Invocation invocation = CodexSearchPathCommand.invocation("the command", env,
			"/usr/bin:/bin", List.of("/programs/print-key", "two words"), Platform.LINUX_X64, JAVA_HOME, null);

		requireThat(invocation.program(), "program").isEqualTo(env.toString());
		requireThat(invocation.arguments(), "arguments").
			isEqualTo(List.of("PATH=/usr/bin:/bin", "/programs/print-key", "two words"));
	}

	/**
	 * Verifies that a program that {@code env} would read as a variable is refused.
	 */
	@Test
	public void refusesProgramThatEnvReadsAsVariable()
	{
		SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
			() -> CodexSearchPathCommand.invocation("the command", JAVA_HOME.resolve("env"), "/usr/bin",
				List.of("/a=b/print-key"), Platform.LINUX_X64, JAVA_HOME, null));

		requireThat(refusal.getMessage(), "message").contains("the command").contains("/a=b/print-key");
	}

	/**
	 * Provides arguments that {@code cmd.exe} can change in the arguments of a batch file.
	 *
	 * @return the arguments
	 */
	@DataProvider
	public static Object[][] argumentsThatCmdChanges()
	{
		return new Object[][]
		{
			{"%PATH%"},
			{"a&b"},
			{"say \"x\""},
			{"a|b"},
			{"a<b"},
			{"a>b"},
			{"a^b"}
		};
	}

	/**
	 * Verifies that on Windows a batch file with an argument that {@code cmd.exe} can change is refused.
	 *
	 * @param argument the argument
	 */
	@Test(dataProvider = "argumentsThatCmdChanges")
	public void refusesBatchArgumentThatCmdChanges(String argument)
	{
		SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
			() -> CodexSearchPathCommand.invocation("the command", null, "C:\\tools", List.of("C:\\tools\\key.CMD",
				argument), Platform.WINDOWS_X64, JAVA_HOME, null));

		requireThat(refusal.getMessage(), "message").contains("the command").contains(argument);
	}

	/**
	 * Verifies that on Windows the runtime's Java program runs the command, and that a native program may receive an
	 * argument that {@code cmd.exe} would change.
	 *
	 * @throws SessionRefusedException if the command is refused
	 */
	@Test
	public void startsCommandThroughJavaOnWindows() throws SessionRefusedException
	{
		CodexKeyFileCommand.Invocation invocation = CodexSearchPathCommand.invocation("the command", null,
			"C:\\tools", List.of("C:\\tools\\key.exe", "%PATH%"), Platform.WINDOWS_X64, JAVA_HOME, null);

		requireThat(invocation.program(), "program").
			isEqualTo(JAVA_HOME.resolve("bin").resolve("java.exe").toString());
		requireThat(invocation.arguments(), "arguments").doesNotContain("%PATH%").doesNotContain("C:\\tools");
	}

	/**
	 * Verifies that the program that Windows runs starts the command with the search path, passes its argument on, and
	 * exits with its status. Other platforms run the same program, with their own command script.
	 *
	 * @throws IOException             if the command cannot be written or started
	 * @throws InterruptedException    if the wait for the command is interrupted
	 * @throws SessionRefusedException if the command is refused
	 */
	@Test(timeOut = 60_000)
	public void runsCommandWithSearchPath() throws IOException, InterruptedException, SessionRefusedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-search-path-")).toRealPath();
			Platform platform = Platform.current();
			Path script;
			if (platform.isWindows())
			{
				script = Files.writeString(root.resolve("print.cmd"),
					"@echo off\r\necho %PATH%\r\necho %~1\r\nexit /b 3\r\n");
			}
			else
			{
				script = Files.writeString(root.resolve("print.sh"), "#!/bin/sh\nprintf '%s\\n' \"$PATH\" \"$1\"\nexit 3\n");
				requireThat(script.toFile().setExecutable(true), "executable").isTrue();
			}
			String searchPath = root.resolve("searched").toString();
			CodexKeyFileCommand.Invocation invocation = CodexSearchPathCommand.invocation("the command", null,
				searchPath, List.of(script.toString(), "two words"), Platform.WINDOWS_X64, JAVA_HOME,
				System.getProperty("jdk.module.path"));
			List<String> command = new ArrayList<>(List.of(JAVA_HOME.resolve("bin/java").toString()));
			command.addAll(invocation.arguments());

			try (Process process = new ProcessBuilder(command).redirectErrorStream(true).start())
			{
				String printed = new String(process.getInputStream().readAllBytes(), UTF_8);
				requireThat(process.waitFor(), "exitStatus").isEqualTo(3);
				requireThat(printed.lines().toList(), "printed").isEqualTo(List.of(searchPath, "two words"));
			}
		}
	}
}
