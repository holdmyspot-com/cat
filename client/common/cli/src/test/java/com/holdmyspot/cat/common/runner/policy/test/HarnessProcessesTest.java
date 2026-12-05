package com.holdmyspot.cat.common.runner.policy.test;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.ProcessFolder;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.secrets.HarnessProcessesSecrets;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.SkipException;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests that the system's process lookup reports a Linux harness's whole command line, which a policy reader parses,
 * and a start that every process reads alike.
 * <p>
 * A temporary folder stands for Linux's process folder {@code /proc}: its {@code <pid>/cmdline} file holds the
 * NUL-separated command line of the test's own process, as the kernel reports it, where {@link ProcessHandle} would
 * report no arguments for a command line longer than 4 KiB, and its {@code <pid>/stat} file holds the process's
 * start.
 */
public final class HarnessProcessesTest
{
	/**
	 * Creates the test.
	 */
	public HarnessProcessesTest()
	{
	}

	/**
	 * Verifies that a Linux process whose command line is longer than 4 KiB reports every argument after its
	 * program.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void reportsLongLinuxCommandLine() throws IOException
	{
		// Requirement: R-I11, R-I35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path processFolder = cleanup.add(Files.createTempDirectory("cat-proc-"));
			long processId = ProcessHandle.current().pid();
			String settings = "{\"sandbox\":{\"enabled\":true,\"note\":\"" + "x".repeat(5000) + "\"}}";
			Path commandLine = Files.createDirectories(processFolder.resolve(String.valueOf(processId))).
				resolve("cmdline");
			Files.write(commandLine, ("claude\0--settings\0" + settings + "\0-p\0").getBytes(StandardCharsets.UTF_8));
			HarnessProcesses processes = HarnessProcessesSecrets.getHarnessProcessesAccess().system(processFolder);

			Optional<ProcessDescription> process = processes.find(processId);

			requireThat(process.flatMap(ProcessDescription::argumentZero), "argumentZero").
				isEqualTo(Optional.of("claude"));
			requireThat(process.flatMap(ProcessDescription::arguments), "arguments").
				isEqualTo(Optional.of(List.of("--settings", settings, "-p")));
		}
	}

	/**
	 * Verifies that a Linux process whose command line cannot be read reports no arguments, so that a policy reader
	 * refuses it rather than reading a partial command line.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void noArgumentsWithoutLinuxCommandLine() throws IOException
	{
		// Requirement: R-I11, R-I35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path processFolder = cleanup.add(Files.createTempDirectory("cat-proc-"));
			long processId = ProcessHandle.current().pid();
			HarnessProcesses processes = HarnessProcessesSecrets.getHarnessProcessesAccess().system(processFolder);

			Optional<ProcessDescription> process = processes.find(processId);

			requireThat(process.flatMap(ProcessDescription::argumentZero), "argumentZero").isEmpty();
			requireThat(process.flatMap(ProcessDescription::arguments), "arguments").isEmpty();
		}
	}

	/**
	 * Verifies that a Linux process's start is the boot's identifier and the clock ticks between the boot and the
	 * process's start, read past a program name that holds a parenthesis and spaces, so that it does not depend on the
	 * boot time that the kernel derives from the wall clock.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void reportsLinuxStartFromBootAndTicks() throws IOException
	{
		// Requirement: R-I35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			ProcessFolder folder = new ProcessFolder(cleanup.add(Files.createTempDirectory("cat-proc-")), 1_794_069_622);
			long processId = ProcessHandle.current().pid();
			folder.start(processId, "a) S 1 (b", 123_456);
			HarnessProcesses processes = HarnessProcessesSecrets.getHarnessProcessesAccess().system(folder.path());

			Optional<String> start = processes.find(processId).flatMap(ProcessDescription::start);

			requireThat(start, "start").isEqualTo(Optional.of("0f1e2d3c4b5a69788796a5b4c3d2e1f0t123456"));
		}
	}

	/**
	 * Verifies that a Linux process whose start cannot be read reports none, so that no reader takes another
	 * process's identity for it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void noStartWithoutLinuxStat() throws IOException
	{
		// Requirement: R-I35
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			ProcessFolder folder = new ProcessFolder(cleanup.add(Files.createTempDirectory("cat-proc-")), 1_794_069_622);
			long processId = ProcessHandle.current().pid();
			HarnessProcesses processes = HarnessProcessesSecrets.getHarnessProcessesAccess().system(folder.path());

			Optional<String> start = processes.find(processId).flatMap(ProcessDescription::start);

			requireThat(start, "start").isEmpty();
		}
	}

	/**
	 * Verifies that on Windows a child that the test started reports its program as argument zero and the arguments
	 * after it, quoted as Windows holds them, which {@link ProcessHandle} does not report there.
	 *
	 * @throws IOException   if the child cannot be started
	 * @throws SkipException if the platform is not Windows
	 */
	@Test
	// destroyForcibly ends the child, whose streams the test never opens
	@SuppressWarnings("PMD.CloseResource")
	public void reportsWindowsChildArguments() throws IOException
	{
		// Requirement: R-I35
		requireWindows();
		Process child = new ProcessBuilder("findstr.exe", "two words").start();
		try
		{
			Optional<ProcessDescription> process = HarnessProcesses.system().find(child.pid());

			Optional<String> program = process.flatMap(ProcessDescription::argumentZero).map(Path::of).
				map(Path::getFileName).map(Path::toString).map(name -> name.toLowerCase(Locale.ROOT));
			requireThat(program, "argumentZero").isEqualTo(Optional.of("findstr.exe"));
			requireThat(process.flatMap(ProcessDescription::arguments), "arguments").
				isEqualTo(Optional.of(List.of("two words")));
		}
		finally
		{
			child.destroyForcibly();
		}
	}

	/**
	 * Verifies that on Windows the ancestors of a child, the test's own JVM among them, report their arguments, so that
	 * a reader of a harness's launch finds them.
	 *
	 * @throws IOException   if the child cannot be started
	 * @throws SkipException if the platform is not Windows
	 */
	@Test
	// destroyForcibly ends the child, whose streams the test never opens
	@SuppressWarnings("PMD.CloseResource")
	public void reportsWindowsAncestorArguments() throws IOException
	{
		// Requirement: R-I35
		requireWindows();
		Process child = new ProcessBuilder("findstr.exe", "two words").start();
		try
		{
			List<ProcessDescription> ancestors = HarnessProcesses.ancestorsOf(child.toHandle());

			ProcessDescription parent = ancestors.getFirst();
			requireThat(parent.processId(), "parent.processId").isEqualTo(ProcessHandle.current().pid());
			requireThat(parent.argumentZero(), "parent.argumentZero").isPresent();
			requireThat(parent.arguments(), "parent.arguments").isPresent();
		}
		finally
		{
			child.destroyForcibly();
		}
	}

	/**
	 * Verifies that a Linux process reports the named variables of the environment that it started with, as the kernel
	 * reports that environment, and no other variable.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void reportsNamedStartingVariables() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path processFolder = cleanup.add(Files.createTempDirectory("cat-proc-"));
			long processId = ProcessHandle.current().pid();
			Path environment = Files.createDirectories(processFolder.resolve(String.valueOf(processId))).
				resolve("environ");
			Files.write(environment, "FIRST=one\0OTHER=hidden\0SECOND=a=b,c\0EMPTY=\0".
				getBytes(StandardCharsets.UTF_8));
			HarnessProcesses processes = HarnessProcessesSecrets.getHarnessProcessesAccess().system(processFolder);

			Optional<Map<String, String>> variables = processes.startingEnvironment(processId,
				Set.of("FIRST", "SECOND", "EMPTY", "ABSENT"));

			requireThat(variables, "variables").isEqualTo(Optional.of(Map.of("FIRST", "one", "SECOND", "a=b,c",
				"EMPTY", "")));
		}
	}

	/**
	 * Verifies that a process whose environment the system does not report has no starting variables, rather than an
	 * empty environment.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void noStartingVariablesWithoutEnviron() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path processFolder = cleanup.add(Files.createTempDirectory("cat-proc-"));
			long processId = ProcessHandle.current().pid();
			HarnessProcesses processes = HarnessProcessesSecrets.getHarnessProcessesAccess().system(processFolder);

			requireThat(processes.startingEnvironment(processId, Set.of("FIRST")), "variables").isEmpty();
		}
	}

	/**
	 * Verifies that a Linux process whose environment the system hides, so that reading its {@code environ} fails,
	 * has no starting variables, rather than an environment without the named variables.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void noStartingVariablesFromUnreadableEnviron() throws IOException
	{
		// Requirement: R-I112
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path processFolder = cleanup.add(Files.createTempDirectory("cat-proc-"));
			long processId = ProcessHandle.current().pid();
			// Reading a folder fails as reading the environ of a process that the kernel hides does
			Files.createDirectories(processFolder.resolve(String.valueOf(processId)).resolve("environ"));
			HarnessProcesses processes = HarnessProcessesSecrets.getHarnessProcessesAccess().system(processFolder);

			requireThat(processes.startingEnvironment(processId, Set.of("FIRST")), "variables").isEmpty();
		}
	}

	/**
	 * Verifies that this computer's operating system reports a variable of the environment that a child started with
	 * on Linux and macOS, and reports no starting variables on Windows, where a process's environment does not show
	 * whether the process removed a variable that it started with.
	 *
	 * @throws IOException if the child cannot be started or its output cannot be read
	 */
	@Test
	// destroyForcibly ends the child, which closes its streams
	@SuppressWarnings("PMD.CloseResource")
	public void reportsChildStartingVariable() throws IOException
	{
		// Requirement: R-I112
		String name = "CAT_TEST_STARTING_VARIABLE";
		Set<String> names = Set.of(name, "CAT_TEST_ABSENT_VARIABLE");
		HarnessProcesses processes = HarnessProcesses.system();
		if (Platform.current().isWindows())
		{
			ProcessBuilder builder = new ProcessBuilder("findstr.exe", "x");
			builder.environment().put(name, "on,isStrict");
			Process child = builder.start();
			try
			{
				requireThat(processes.startingEnvironment(child.pid(), names), "variables").isEmpty();
			}
			finally
			{
				child.destroyForcibly();
			}
			return;
		}
		ProcessBuilder builder = new ProcessBuilder("sh", "-c", "echo ready && exec sleep 30");
		builder.environment().put(name, "on,isStrict");
		Process child = builder.start();
		try
		{
			// Once the child prints, it runs the program that it started with the environment that the test gave it
			BufferedReader output = new BufferedReader(new InputStreamReader(child.getInputStream(),
				StandardCharsets.UTF_8));
			requireThat(output.readLine(), "output").isEqualTo("ready");

			requireThat(processes.startingEnvironment(child.pid(), names), "variables").
				isEqualTo(Optional.of(Map.of(name, "on,isStrict")));
		}
		finally
		{
			child.destroyForcibly();
		}
	}

	/**
	 * Skips the test unless the platform is Windows.
	 *
	 * @throws SkipException if the platform is not Windows
	 */
	private static void requireWindows()
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows reports a process's command line through its own call");
	}
}
