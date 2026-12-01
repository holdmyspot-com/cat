package com.holdmyspot.cat.common.installer.cli.internal.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.cli.internal.InstallerProcess;
import com.holdmyspot.cat.common.installer.fakes.test.ExitedProgram;
import com.holdmyspot.cat.common.installer.secrets.InstallerProcessSecrets;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests the command line, environment and streams with which the installer of another version folder is started, and
 * what its run returns, through the process builder that would start it.
 */
public final class InstallerProcessTest
{
	/**
	 * Creates the test.
	 */
	public InstallerProcessTest()
	{
	}

	/**
	 * On Linux and macOS the launcher itself is started with the arguments, with the installer's environment and
	 * {@code CAT_INSTALLER_NO_QUESTIONS}, which makes it ask no question, the installer's standard error and its
	 * standard output read as the result, and the exit status and output are returned.
	 *
	 * @throws IOException if the test directory cannot be created or the run fails
	 */
	@Test
	public void startsLauncherOnPosix() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("installer-process-posix-"));
			List<ProcessBuilder> started = new ArrayList<>();
			Map<String, String> environment = Map.of("HOME", root.toString(), "PATH", root.resolve("bin").toString());
			InstallerProcess installers = InstallerProcessSecrets.getInstallerProcessAccess().create(Platform.LINUX_X64,
				environment, builder ->
				{
					started.add(builder);
					return new ExitedProgram(new CommandResult(10, "{\"result\":\"failed\"}\n"));
				});
			Path launcher = root.resolve("cache/cat/1.2+b0123456789ab/bin/installer");

			CommandResult result = installers.run(launcher, List.of("install", "--harness", "claude-code", "v1.2"));

			requireThat(result.exitCode(), "exitCode").isEqualTo(10);
			requireThat(result.output(), "output").isEqualTo("{\"result\":\"failed\"}\n");
			requireThat(started, "started").size().isEqualTo(1);
			ProcessBuilder builder = started.getFirst();
			requireThat(builder.command(), "command").
				isEqualTo(List.of(launcher.toString(), "install", "--harness", "claude-code", "v1.2"));
			requireThat(Map.copyOf(builder.environment()), "environment").isEqualTo(Map.of("HOME", root.toString(),
				"PATH", root.resolve("bin").toString(), "CAT_INSTALLER_NO_QUESTIONS", "1"));
			requireThat(builder.redirectError(), "redirectError").isEqualTo(ProcessBuilder.Redirect.INHERIT);
			requireThat(builder.redirectOutput(), "redirectOutput").isEqualTo(ProcessBuilder.Redirect.PIPE);
		}
	}

	/**
	 * On Windows the PowerShell launcher is started through the Windows PowerShell of the Windows folder that the
	 * environment names, with the options that the installer's permission entries name it with.
	 *
	 * @throws IOException if the test directory cannot be created or the run fails
	 */
	@Test
	public void startsLauncherThroughPowerShellOnWindows() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("installer-process-windows-"));
			List<List<String>> started = new ArrayList<>();
			Path systemRoot = root.resolve("Windows");
			InstallerProcess installers = InstallerProcessSecrets.getInstallerProcessAccess().create(
				Platform.WINDOWS_X64, Map.of("SystemRoot", systemRoot.toString()), builder ->
				{
					started.add(builder.command());
					return new ExitedProgram(new CommandResult(0, ""));
				});
			Path launcher = root.resolve("cache/cat/1.2+b0123456789ab/bin/installer.ps1");

			installers.run(launcher, List.of("install", "--harness", "codex"));

			Path powershell = systemRoot.resolve("System32/WindowsPowerShell/v1.0/powershell.exe");
			requireThat(started, "started").isEqualTo(List.of(List.of(powershell.toString(), "-NoProfile",
				"-NonInteractive", "-ExecutionPolicy", "Bypass", "-File", launcher.toString(), "install", "--harness",
				"codex")));
		}
	}

	/**
	 * On Windows an environment that does not name the Windows folder fails the run without starting anything.
	 *
	 * @throws IOException if the test directory cannot be created
	 */
	@Test
	public void windowsWithoutSystemRootFails() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("installer-process-unnamed-"));
			List<List<String>> started = new ArrayList<>();
			InstallerProcess installers = InstallerProcessSecrets.getInstallerProcessAccess().create(
				Platform.WINDOWS_X64, Map.of(), builder ->
				{
					started.add(builder.command());
					return new ExitedProgram(new CommandResult(0, ""));
				});
			Path launcher = root.resolve("installer.ps1");
			try
			{
				installers.run(launcher, List.of("install", "--harness", "codex"));
				throw new AssertionError("The run did not fail");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("SystemRoot");
			}
			requireThat(started, "started").isEmpty();
		}
	}

	/**
	 * On Linux, a launcher that the installer has just extracted runs once no process holds it open for writing any
	 * more, although the first start is refused while one does.
	 * <p>
	 * The JVM opens files without close-on-exec, so a process that the installer starts while it extracts the launcher
	 * inherits the open file until it closes the descriptors that it inherited. A write channel that the test keeps
	 * open stands in for that process, and the pause between start attempts closes it, as the inherited descriptor
	 * would close during the retries.
	 *
	 * @throws IOException if the fixture cannot be created or the run fails
	 */
	@Test
	public void runsLauncherOnceItsWriterCloses() throws IOException
	{
		if (!Platform.current().isLinux())
			throw new SkipException("Only Linux refuses to run a file that a process holds open for writing");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("installer-process-busy-")).toRealPath();
			Path launcher = launcherReporting(root.resolve("bin"), root.resolve("missing"));
			try (FileChannel inherited = FileChannel.open(launcher, StandardOpenOption.WRITE))
			{
				InstallerProcess installers = new InstallerProcess(Platform.current(), Map.of(),
					new ExecutableFiles(inherited::close, new ManualClock(Instant.EPOCH)));

				CommandResult result = installers.run(launcher, List.of());

				requireThat(result.exitCode(), "exitCode").withContext(result.output(), "output").isEqualTo(0);
				requireThat(result.output().strip(), "output").isEqualTo("absent");
				// Only a refused start pauses, so a closed channel shows that the first start was refused
				requireThat(inherited.isOpen(), "inherited.isOpen").isFalse();
			}
		}
	}

	/**
	 * On Linux, starting a launcher fails with the operating system's refusal once the retry limit passes while a
	 * process holds the launcher open for writing.
	 *
	 * @throws IOException if the fixture cannot be created, or, as expected, the launcher cannot start
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*Text file busy.*")
	public void launcherFailsWhileWriterStaysOpen() throws IOException
	{
		if (!Platform.current().isLinux())
			throw new SkipException("Only Linux refuses to run a file that a process holds open for writing");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("installer-process-stays-busy-")).toRealPath();
			Path launcher = launcherReporting(root.resolve("bin"), root.resolve("missing"));
			// Stands in for a process that never closes the descriptor that it inherited during the extraction
			try (FileChannel _ = FileChannel.open(launcher, StandardOpenOption.WRITE))
			{
				ManualClock clock = new ManualClock(Instant.EPOCH);
				InstallerProcess installers = new InstallerProcess(Platform.current(), Map.of(),
					new ExecutableFiles(() -> clock.advance(Duration.ofMillis(400)), clock));

				installers.run(launcher, List.of());
			}
		}
	}

	/**
	 * A relayed run starts the launcher with the installer's own standard input, output and error, the installer's
	 * environment and the added variables, without {@code CAT_INSTALLER_NO_QUESTIONS}, so that the started installer
	 * asks the user on the terminal that the two share, and returns the started installer's exit status.
	 *
	 * @throws IOException if the test directory cannot be created or the run fails
	 */
	@Test
	public void relayedRunSharesStreams() throws IOException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("installer-process-relay-"));
			List<ProcessBuilder> started = new ArrayList<>();
			Map<String, String> environment = Map.of("HOME", root.toString());
			InstallerProcess installers = InstallerProcessSecrets.getInstallerProcessAccess().create(Platform.LINUX_X64,
				environment, builder ->
				{
					started.add(builder);
					return new ExitedProgram(new CommandResult(10, ""));
				});
			Path launcher = root.resolve("state/codex/installers/a/plugin/bin/installer");

			int status = installers.relay(launcher, List.of("install", "--harness", "codex"),
				Map.of("CAT_INSTALLER_STARTED_FROM", root.resolve("cache/1.0+b0123456789ab").toString()));

			requireThat(status, "status").isEqualTo(10);
			requireThat(started, "started").size().isEqualTo(1);
			ProcessBuilder builder = started.getFirst();
			requireThat(builder.command(), "command").
				isEqualTo(List.of(launcher.toString(), "install", "--harness", "codex"));
			requireThat(Map.copyOf(builder.environment()), "environment").isEqualTo(Map.of("HOME", root.toString(),
				"CAT_INSTALLER_STARTED_FROM", root.resolve("cache/1.0+b0123456789ab").toString()));
			requireThat(builder.redirectInput(), "redirectInput").isEqualTo(ProcessBuilder.Redirect.INHERIT);
			requireThat(builder.redirectOutput(), "redirectOutput").isEqualTo(ProcessBuilder.Redirect.INHERIT);
			requireThat(builder.redirectError(), "redirectError").isEqualTo(ProcessBuilder.Redirect.INHERIT);
		}
	}

	/**
	 * A relayed run on Windows starts the PowerShell launcher through Windows PowerShell, as every other run does.
	 *
	 * @throws IOException if the test directory cannot be created or the run fails
	 */
	@Test
	public void relayedRunUsesPowerShellOnWindows() throws IOException
	{
		// Requirement: R-I69
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(testDirectory("installer-process-relay-windows-"));
			List<List<String>> started = new ArrayList<>();
			Path systemRoot = root.resolve("Windows");
			InstallerProcess installers = InstallerProcessSecrets.getInstallerProcessAccess().create(
				Platform.WINDOWS_X64, Map.of("SystemRoot", systemRoot.toString()), builder ->
				{
					started.add(builder.command());
					return new ExitedProgram(new CommandResult(0, ""));
				});
			Path launcher = root.resolve("state/codex/installers/a/plugin/bin/installer.ps1");

			int status = installers.relay(launcher, List.of("install", "--harness", "codex"), Map.of());

			requireThat(status, "status").isEqualTo(0);
			Path powershell = systemRoot.resolve("System32/WindowsPowerShell/v1.0/powershell.exe");
			requireThat(started, "started").isEqualTo(List.of(List.of(powershell.toString(), "-NoProfile",
				"-NonInteractive", "-ExecutionPolicy", "Bypass", "-File", launcher.toString(), "install", "--harness",
				"codex")));
		}
	}

	/**
	 * Writes an installer launcher that prints whether a folder exists when it runs.
	 *
	 * @param bin    the folder of the launcher
	 * @param folder the folder
	 * @return the launcher
	 * @throws IOException if the launcher cannot be written
	 */
	private static Path launcherReporting(Path bin, Path folder) throws IOException
	{
		Files.createDirectories(bin);
		if (Platform.current().isWindows())
		{
			String literal = folder.toString().replace("'", "''");
			return Files.writeString(bin.resolve("installer.ps1"), "if (Test-Path -LiteralPath '" + literal +
				"') { 'present' } else { 'absent' }\n");
		}
		String literal = folder.toString().replace("'", "'\\''");
		Path launcher = Files.writeString(bin.resolve("installer"), "#!/bin/sh\nif [ -e '" + literal +
			"' ]; then echo present; else echo absent; fi\n");
		if (Files.getFileStore(launcher).supportsFileAttributeView(PosixFileAttributeView.class))
			Files.setPosixFilePermissions(launcher, PosixFilePermissions.fromString("rwx------"));
		return launcher;
	}
}
