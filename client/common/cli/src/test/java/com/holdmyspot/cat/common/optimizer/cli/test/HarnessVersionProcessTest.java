package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.cli.HarnessVersion;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.test.NpmInstalls;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests the launcher that {@link HarnessVersion#process(ExecutableFiles)} returns, which starts a real process.
 */
public final class HarnessVersionProcessTest
{
	/**
	 * Creates the test.
	 */
	public HarnessVersionProcessTest()
	{
	}

	/**
	 * Verifies that the launcher starts a harness by a path without an extension, which on Windows names the batch file
	 * that npm installs, such as {@code codex.cmd}.
	 *
	 * @throws IOException if the test's files cannot be written
	 */
	@Test
	public void startsHarnessByPathWithoutExtension() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path programs = cleanup.add(Files.createTempDirectory("version-programs-")).
				toAbsolutePath();
			if (Platform.current().isWindows())
				Files.writeString(programs.resolve("harness.cmd"), "@echo harness 1.2.3\r\n");
			else
			{
				Path script = Files.writeString(programs.resolve("harness"), "#!/bin/sh\necho harness 1.2.3\n");
				requireThat(script.toFile().setExecutable(true, false), "executable").isTrue();
			}

			String version = HarnessVersion.read(programs.resolve("harness").toString(),
				HarnessVersion.process(Yielding.executableFiles()));
			requireThat(version, "version").isEqualTo("harness 1.2.3");
		}
	}

	/**
	 * Verifies that the launcher starts the native program of a Codex that npm installed, with the variables that npm's
	 * launcher sets.
	 *
	 * @throws IOException if the test's files cannot be written
	 */
	@Test
	public void startsNativeProgramOfNpmCodex() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("version-npm-")).toRealPath();
			Platform platform = Platform.current();
			Path commands = root.resolve("npm");
			Path packages = root.resolve("lib/node_modules");
			if (platform.isWindows())
				packages = commands.resolve("node_modules");
			NpmInstalls.Codex codex = NpmInstalls.codex(commands, packages, platform);
			AtomicReference<ProcessBuilder> request = new AtomicReference<>();
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {},
				new ManualClock(Instant.EPOCH), builder ->
				{
					request.set(builder);
					throw new IOException("not started");
				});

			expectThrows(IOException.class, () -> HarnessVersion.process(executables).run(
				List.of(codex.command().toString(), "--version")));

			requireThat(request.get().command(), "command").isEqualTo(List.of(codex.program().toString(),
				"--version"));
			requireThat(platform.environment(request.get().environment()).get("CODEX_MANAGED_PACKAGE_ROOT"), "root").
				isEqualTo(codex.root().toString());
		}
	}

	/**
	 * Verifies that the launcher reads the version of a harness that Linux refuses to run while a process holds it open
	 * for writing, once that process closes it.
	 * <p>
	 * The JVM opens files without close-on-exec, so a process that another thread starts while CAT writes a harness
	 * inherits the open file until it closes the descriptors that it inherited. A write channel that the test keeps
	 * open stands in for that process, and the pause between attempts closes it, as the inherited descriptor would close
	 * during the retries.
	 *
	 * @throws IOException          if the test's files cannot be written or the harness cannot run
	 * @throws InterruptedException if the thread is interrupted while the harness runs
	 */
	@Test
	public void readsVersionOnceHarnessWriterCloses() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path harness = linuxHarness(cleanup);
			try (FileChannel inherited = FileChannel.open(harness, StandardOpenOption.WRITE))
			{
				ExecutableFiles executables = new ExecutableFiles(inherited::close, new ManualClock(Instant.EPOCH));

				HarnessVersion.Output output = HarnessVersion.process(executables).run(List.of(harness.toString(),
					"--version"));

				requireThat(output.stdout(), "stdout").isEqualTo("harness 1.2.3\n");
				// Only a refused start pauses, so a closed channel shows that the first start was refused
				requireThat(inherited.isOpen(), "inherited.isOpen").isFalse();
			}
		}
	}

	/**
	 * Verifies that the launcher fails with the operating system's refusal once the retry limit passes while a process
	 * holds the harness open for writing.
	 *
	 * @throws IOException          if the test's files cannot be written, or, as expected, the harness cannot start
	 * @throws InterruptedException if the thread is interrupted while the harness runs
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*Text file busy.*")
	public void failsWhileHarnessWriterStaysOpen() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path harness = linuxHarness(cleanup);
			// Stands in for a process that never closes the descriptor that it inherited while CAT wrote the harness
			try (FileChannel _ = FileChannel.open(harness, StandardOpenOption.WRITE))
			{
				ManualClock clock = new ManualClock(Instant.EPOCH);
				ExecutableFiles executables = new ExecutableFiles(() -> clock.advance(Duration.ofMillis(400)), clock);

				HarnessVersion.process(executables).run(List.of(harness.toString(), "--version"));
			}
		}
	}

	/**
	 * Writes a harness that prints its version.
	 *
	 * @param cleanup removes the harness's directory
	 * @return the harness
	 * @throws IOException   if the harness cannot be written
	 * @throws SkipException if the platform is not Linux, the only platform that refuses to run a file that a process
	 *                       holds open for writing
	 */
	private static Path linuxHarness(TemporaryDirectories cleanup) throws IOException
	{
		if (!Platform.current().isLinux())
			throw new SkipException("Only Linux refuses to run a file that a process holds open for writing");
		Path programs = cleanup.add(Files.createTempDirectory("version-programs-")).toAbsolutePath();
		Path harness = Files.writeString(programs.resolve("harness"), "#!/bin/sh\necho harness 1.2.3\n");
		requireThat(harness.toFile().setExecutable(true, false), "executable").isTrue();
		return harness;
	}

	/**
	 * Verifies that the launcher returns what a command wrote although a process outside its process tree still holds
	 * both pipes open, and that it stops reading them.
	 *
	 * @throws IOException          if the process cannot be closed
	 * @throws ExecutionException   if the command cannot be run
	 * @throws InterruptedException if a wait is interrupted
	 * @throws TimeoutException     if the launcher does not return
	 */
	@Test
	public void returnsOutputWhilePipesStayOpen()
		throws IOException, ExecutionException, InterruptedException, TimeoutException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.holdPipesAfterExit();
			process.emit("harness 1.2.3");
			process.printError("warning");
			process.exit();
			try
			{
				HarnessVersion.Output output = BoundedCall.run(() -> starting(process).run(
					List.of("harness", "--version")));

				requireThat(output.stdout(), "stdout").isEqualTo("harness 1.2.3\n");
				requireThat(output.stderr(), "stderr").isEqualTo("warning");
				requireThat(process.awaitOutputClosed(BoundedCall.LIMIT), "outputClosed").isTrue();
				requireThat(process.awaitErrorClosed(BoundedCall.LIMIT), "errorClosed").isTrue();
			}
			finally
			{
				process.releasePipes();
			}
		}
	}

	/**
	 * Verifies that a command that does not end in time and cannot be stopped fails the check, instead of leaving it
	 * to wait for the command's output.
	 *
	 * @throws IOException if the process cannot be closed
	 */
	@Test
	public void failsWhenCommandSurvivesItsStop() throws IOException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.holdPipesAfterExit();
			process.outlastTimedWaits();
			process.surviveStops();
			try
			{
				ExecutionException failure = expectThrows(ExecutionException.class, () -> BoundedCall.run(() ->
					starting(process).run(List.of("harness", "--version"))));

				requireThat(failure.getCause().getMessage(), "message").contains("did not end");
			}
			finally
			{
				process.releasePipes();
				process.exit();
			}
		}
	}

	/**
	 * Verifies that an interrupted check stops the command and returns, instead of waiting for the command's output.
	 *
	 * @throws IOException if the process cannot be closed
	 */
	@Test
	public void interruptStopsCommand() throws IOException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.holdPipesAfterExit();
			try
			{
				ExecutionException failure = expectThrows(ExecutionException.class, () -> BoundedCall.run(() ->
				{
					Thread.currentThread().interrupt();
					return starting(process).run(List.of("harness", "--version"));
				}));

				requireThat(failure.getCause() instanceof InterruptedException, "interrupted").isTrue();
				requireThat(process.isAlive(), "process.isAlive()").isFalse();
			}
			finally
			{
				process.releasePipes();
				process.exit();
			}
		}
	}

	/**
	 * Returns a launcher that starts a given process in place of the command.
	 *
	 * @param process the process
	 * @return the launcher
	 */
	private static HarnessVersion.Launcher starting(Process process)
	{
		return HarnessVersion.process(ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {},
			new ManualClock(Instant.EPOCH), _ -> process));
	}
}
