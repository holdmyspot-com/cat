package com.holdmyspot.cat.common.installer.cli.internal.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.activation.HarnessCommand;
import com.holdmyspot.cat.common.installer.cli.internal.ProcessHarnessCli;
import com.holdmyspot.cat.common.installer.secrets.ProcessHarnessCliSecrets;
import com.holdmyspot.cat.common.test.NpmInstalls;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.testng.annotations.Test;

/**
 * Tests that the recorded harness program runs with exactly its recorded command and environment.
 */
public final class ProcessHarnessCliTest
{
	/**
	 * Creates the test.
	 */
	public ProcessHarnessCliTest()
	{
	}

	/**
	 * The harness program receives the recorded prefix followed by the arguments, runs in the harness home with only
	 * the recorded environment and a closed standard input, and its exit status and combined output are returned.
	 *
	 * @throws IOException if the fake program cannot be run
	 */
	@Test
	public void runsRecordedProgram() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("harness-cli-")).toRealPath();
			Path home = Files.createDirectory(root.resolve("home"));
			Map<String, String> environment = new HashMap<>();
			environment.put("CAT_TEST_VALUE", "recorded");
			String systemRoot = System.getenv("SystemRoot");
			if (systemRoot != null)
				environment.put("SystemRoot", systemRoot);
			Path java = Path.of(System.getProperty("java.home"), "bin", "java");
			HarnessCommand command = new HarnessCommand(List.of(java.toString(), "-XX:+PerfDisableSharedMem",
				"--illegal-native-access=deny", "-cp",
				testClasses().toString(),
				FakeHarnessProgram.class.getName(), "fixed"), environment);

			CommandResult result = new ProcessHarnessCli(command, home).run(List.of("plugin", "a b"));

			requireThat(result.exitCode(), "exitCode").isEqualTo(4);
			String output = result.output();
			requireThat(output, "output").contains("arg=fixed").contains("arg=plugin").contains("arg=a b").
				contains("directory=" + home).contains("value=recorded").contains("path=null").
				contains("input=-1").contains("diagnostic");
			requireThat(output.indexOf("arg=fixed"), "fixedPosition").isLessThan(output.indexOf("arg=plugin"));
			requireThat(output.indexOf("arg=plugin"), "pluginPosition").isLessThan(output.indexOf("arg=a b"));
		}
	}

	/**
	 * A started harness program receives the recorded prefix followed by the arguments and runs in the harness home
	 * with only the recorded environment. It reads what the caller writes to its standard input, and the caller reads
	 * its standard output, without its standard error.
	 *
	 * @throws IOException          if the fake program cannot be run
	 * @throws InterruptedException if the test is interrupted while the program runs
	 */
	@Test
	public void startsRecordedProgram() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("harness-cli-")).toRealPath();
			Path home = Files.createDirectory(root.resolve("home"));
			Map<String, String> environment = new HashMap<>();
			environment.put("CAT_TEST_VALUE", "recorded");
			String systemRoot = System.getenv("SystemRoot");
			if (systemRoot != null)
				environment.put("SystemRoot", systemRoot);
			Path java = Path.of(System.getProperty("java.home"), "bin", "java");
			HarnessCommand command = new HarnessCommand(List.of(java.toString(), "-XX:+PerfDisableSharedMem",
				"--illegal-native-access=deny", "-cp",
				testClasses().toString(), FakeHarnessProgram.class.getName(), "fixed"), environment);

			try (Process process = new ProcessHarnessCli(command, home).start(List.of("app-server")))
			{
				try (OutputStream input = process.getOutputStream())
				{
					input.write('x');
				}
				String output = new String(process.getInputStream().readAllBytes(), UTF_8);
				requireThat(process.waitFor(1, TimeUnit.MINUTES), "exited").isTrue();

				requireThat(process.exitValue(), "exitCode").isEqualTo(4);
				requireThat(output, "output").contains("arg=fixed").contains("arg=app-server").
					contains("directory=" + home).contains("value=recorded").contains("path=null").
					contains("input=" + (int) 'x').doesNotContain("diagnostic");
			}
		}
	}

	/**
	 * A recorded Codex that npm installed runs as its native program, without the command prefix that starts npm's
	 * batch file on Windows, with the variables that npm's launcher sets in place of the inherited ones, both when it
	 * runs to its end and when it is started for a conversation.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void runsNativeProgramOfNpmCodex() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("harness-cli-npm-")).toRealPath();
			Path home = Files.createDirectory(root.resolve("home"));
			Platform platform = Platform.current();
			Path commands = root.resolve("npm");
			Path packages = root.resolve("lib/node_modules");
			if (platform.isWindows())
				packages = commands.resolve("node_modules");
			NpmInstalls.Codex codex = NpmInstalls.codex(commands, packages, platform);
			List<String> recorded = List.of(codex.command().toString());
			if (platform.isWindows())
				recorded = List.of("C:\\Windows\\System32\\cmd.exe", "/d", "/s", "/c", codex.command().toString());
			HarnessCommand command = new HarnessCommand(recorded, Map.of("CAT_TEST_VALUE", "recorded",
				"CODEX_MANAGED_BY_PNPM", "1"));
			AtomicReference<ProcessBuilder> request = new AtomicReference<>();
			ProcessHarnessCli cli = ProcessHarnessCliSecrets.getProcessHarnessCliAccess().create(command, home,
				builder ->
				{
					request.set(builder);
					throw new IOException("not started");
				});

			expectThrows(IOException.class, () -> cli.run(List.of("plugin", "list")));
			requireStartsNative(request.get(), codex, List.of("plugin", "list"));
			expectThrows(IOException.class, () -> cli.start(List.of("app-server")));
			requireStartsNative(request.get(), codex, List.of("app-server"));

			Files.delete(codex.program());
			IOException missing = expectThrows(IOException.class, () -> cli.run(List.of("--version")));
			requireThat(missing.getMessage(), "missing").startsWith("Missing optional dependency @openai/codex-");
		}
	}

	/**
	 * Requires that a process request starts the native program of a Codex that npm installed.
	 *
	 * @param request   the process request
	 * @param codex     the installation
	 * @param arguments the arguments after the program
	 */
	private static void requireStartsNative(ProcessBuilder request, NpmInstalls.Codex codex, List<String> arguments)
	{
		List<String> expected = new ArrayList<>(List.of(codex.program().toString()));
		expected.addAll(arguments);
		requireThat(request.command(), "command").isEqualTo(expected);
		Map<String, String> environment = request.environment();
		requireThat(environment, "environment").isEqualTo(Map.of("CAT_TEST_VALUE", "recorded",
			"CODEX_MANAGED_PACKAGE_ROOT", codex.root().toString(), "CODEX_MANAGED_BY_NPM", "1"));
	}

	/**
	 * Returns the directory that holds the compiled test classes, which include the fake harness program.
	 *
	 * @return the directory
	 */
	private static Path testClasses()
	{
		try
		{
			return Path.of(FakeHarnessProgram.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		}
		catch (URISyntaxException e)
		{
			throw new AssertionError(e);
		}
	}
}
