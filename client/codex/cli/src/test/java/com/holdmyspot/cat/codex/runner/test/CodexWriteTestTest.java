package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.policy.test.CodexParentSession;
import com.holdmyspot.cat.codex.runner.CodexWriteTest;
import com.holdmyspot.cat.codex.runner.CodexWriteTest.Selection;
import com.holdmyspot.cat.codex.runner.CodexWriteTest.Session;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SandboxWrites;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WritabilityProbe;
import com.holdmyspot.cat.common.WritabilityProbe.Result;
import com.holdmyspot.cat.common.WritablePathEntries;
import com.holdmyspot.cat.common.WritablePathEntries.Writable;
import com.holdmyspot.cat.common.WriteGrant;
import com.holdmyspot.cat.common.WriteProbeCommand;
import com.holdmyspot.cat.common.WriteProbeResult;
import com.holdmyspot.cat.common.WriteProbeResult.Created;
import com.holdmyspot.cat.common.WriteProbeResult.Refused;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.test.NpmInstalls;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the write test that runs CAT's write-probe command under {@code codex sandbox}, with a double for the
 * {@code codex} program only: it records its arguments and its standard input, and prints what the test says that
 * the command printed.
 */
public final class CodexWriteTestTest
{
	private static final Duration PIPE_CLOSE_LIMIT = Duration.ofSeconds(5);
	private static final Duration TIMEOUT = Duration.ofSeconds(30);
	private static final String FIXED_SUFFIX = "0123456789abcdef0123456789abcdef";

	/**
	 * Creates the test fixture.
	 */
	public CodexWriteTestTest()
	{
	}

	/**
	 * Writes a double {@code codex} that records its arguments in {@code args.txt} and its standard input in
	 * {@code stdin.txt}, prints {@code stdout.txt} to its standard output and {@code stderr.txt} to its standard
	 * error, and exits with the status that {@code exit.txt} holds.
	 *
	 * @param directory the folder that receives the double and its files
	 * @param stdout    what the double prints to its standard output
	 * @param stderr    what the double prints to its standard error
	 * @param exit      the double's exit status
	 * @return the double
	 * @throws IOException if the files cannot be written
	 */
	private static Path writeCodex(Path directory, String stdout, String stderr, int exit) throws IOException
	{
		Files.writeString(directory.resolve("stdout.txt"), stdout, UTF_8);
		Files.writeString(directory.resolve("stderr.txt"), stderr, UTF_8);
		Files.writeString(directory.resolve("exit.txt"), Integer.toString(exit), UTF_8);
		if (Platform.current().isWindows())
		{
			Path script = directory.resolve("codex.cmd");
			Files.writeString(script, """
				@echo off\r
				echo %*> "%~dp0args.txt"\r
				findstr "^" > "%~dp0stdin.txt"\r
				type "%~dp0stderr.txt" 1>&2\r
				type "%~dp0stdout.txt"\r
				set /p code=<"%~dp0exit.txt"\r
				exit /b %code%\r
				""", UTF_8);
			return script;
		}
		Path script = Files.writeString(directory.resolve("codex"), """
			#!/bin/sh
			directory=$(dirname "$0")
			printf '%s\\n' "$@" > "$directory/args.txt"
			cat > "$directory/stdin.txt"
			cat "$directory/stderr.txt" >&2
			cat "$directory/stdout.txt"
			exit $(cat "$directory/exit.txt")
			""", UTF_8);
		requireThat(script.toFile().setExecutable(true, false), "executable").isTrue();
		return script;
	}

	/**
	 * Writes a double {@code codex} that does not end.
	 *
	 * @param directory the folder that receives the double
	 * @return the double
	 * @throws IOException if the file cannot be written
	 */
	private static Path writeHangingCodex(Path directory) throws IOException
	{
		if (Platform.current().isWindows())
		{
			Path script = directory.resolve("codex.cmd");
			Files.writeString(script, "@echo off\r\nping -n 30 127.0.0.1 >nul\r\n", UTF_8);
			return script;
		}
		Path script = Files.writeString(directory.resolve("codex"), "#!/bin/sh\nsleep 30\n", UTF_8);
		requireThat(script.toFile().setExecutable(true, false), "executable").isTrue();
		return script;
	}

	/**
	 * Returns the arguments that the double recorded.
	 *
	 * @param directory the double's folder
	 * @return the arguments, in order
	 * @throws IOException if the record cannot be read
	 */
	private static List<String> recordedArguments(Path directory) throws IOException
	{
		String record = Files.readString(directory.resolve("args.txt"), UTF_8);
		if (Platform.current().isWindows())
		{
			// Windows passes the arguments as one line, each argument quoted by the caller
			List<String> arguments = new ArrayList<>();
			for (String argument : record.strip().split(" "))
				arguments.add(argument.replace("\"", ""));
			return arguments;
		}
		return record.lines().toList();
	}

	/**
	 * Returns the folders that the double received on its standard input.
	 *
	 * @param directory the double's folder
	 * @return the folders, one for each line
	 * @throws IOException if the record cannot be read
	 */
	private static List<String> recordedFolders(Path directory) throws IOException
	{
		return Files.readString(directory.resolve("stdin.txt"), UTF_8).lines().toList();
	}

	/**
	 * Returns what the write-probe command prints for results.
	 *
	 * @param scope   the scope that holds the JSON mapper
	 * @param results the results
	 * @return the output, one line for each result
	 */
	private static String printed(TestJvmScope scope, WriteProbeResult... results)
	{
		StringBuilder output = new StringBuilder();
		for (WriteProbeResult result : results)
			output.append(result.toLine(scope.json())).append('\n');
		return output.toString();
	}

	/**
	 * Returns the environment of the double: the search path that the shell script or batch file needs to find its
	 * tools, and the Windows system folder that the batch file needs.
	 *
	 * @return the environment
	 */
	private static Map<String, String> environment()
	{
		Map<String, String> environment = new HashMap<>();
		String path = System.getenv("PATH");
		if (path != null)
			environment.put("PATH", path);
		String systemRoot = System.getenv("SystemRoot");
		if (systemRoot != null)
			environment.put("SystemRoot", systemRoot);
		return environment;
	}

	/**
	 * Returns a write test of a session that selects a permissions profile.
	 *
	 * @param scope     the scope
	 * @param codex     the double
	 * @param session   the session
	 * @param timeout   how long the test waits for {@code codex sandbox} to end
	 * @return the write test
	 */
	private static CodexWriteTest writeTest(TestJvmScope scope, Path codex, Session session, Duration timeout)
	{
		Path probe = codex.resolveSibling("write-probe");
		return new CodexWriteTest(scope, codex, probe, session, environment(), timeout);
	}

	/**
	 * The test starts {@code codex sandbox} with the session's permissions profile, working directory, overrides in
	 * their order, configuration profile and the managed configuration, then {@code --} and the write-probe command
	 * that reads its folders from standard input, and gives the command the folders one for each line.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void sessionSelectionsReachTheCommandLine() throws IOException
	{
		// Requirement: R-I57
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-double-"));
			Path first = Files.createDirectory(directory.resolve("first folder"));
			Path second = Files.createDirectory(directory.resolve("second"));
			Path codex = writeCodex(directory, printed(scope, new Created(first.toString(), "x", true),
				new Created(second.toString(), "x", true)), "", 0);
			Path cwd = Files.createDirectory(directory.resolve("work"));
			Session session = new Session(new Selection.Profile("project-profile"), cwd,
				List.of("sandbox_workspace_write.network_access=true", "model_provider=local"), Optional.of("fast"));

			writeTest(scope, codex, session, TIMEOUT).test(List.of(first, second));

			requireThat(recordedArguments(directory), "arguments").isEqualTo(List.of("sandbox", "-P", "project-profile",
				"-C", cwd.toString(), "-c", "sandbox_workspace_write.network_access=true", "-c",
				"model_provider=local", "-p", "fast", "--include-managed-config", "--",
				directory.resolve("write-probe").toString(), "--stdin"));
			requireThat(recordedFolders(directory), "folders").isEqualTo(List.of(first.toString(),
				second.toString()));
		}
	}

	/**
	 * A session with no configuration profile and no overrides passes neither {@code -p} nor {@code -c}.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void absentSelectionsAreNotPassed() throws IOException
	{
		// Requirement: R-I57
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-double-"));
			Path folder = Files.createDirectory(directory.resolve("folder"));
			Path codex = writeCodex(directory, printed(scope, new Created(folder.toString(), "x", true)), "", 0);
			Path cwd = Files.createDirectory(directory.resolve("work"));
			Session session = new Session(new Selection.Profile(":workspace"), cwd, List.of(), Optional.empty());

			writeTest(scope, codex, session, TIMEOUT).test(List.of(folder));

			requireThat(recordedArguments(directory), "arguments").isEqualTo(List.of("sandbox", "-P", ":workspace",
				"-C", cwd.toString(), "--include-managed-config", "--", directory.resolve("write-probe").toString(),
				"--stdin"));
		}
	}

	/**
	 * A created file makes a folder writable for certain, with the setting that grants it, and a refused write drops
	 * the folder, when the answers go through the {@code PATH} check.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void createdIsWritableRefusedIsDropped() throws IOException
	{
		// Requirement: R-I57
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-path-")).toRealPath();
			Path granted = Files.createDirectories(root.resolve("granted/bin"));
			Path refused = Files.createDirectories(root.resolve("refused/bin"));
			Path codex = writeCodex(root, printed(scope, new Created(granted.toString(), "x", true),
				new Refused(refused.toString(), "Read-only file system")), "", 0);
			Session session = new Session(new Selection.Profile("p"), root, List.of(), Optional.empty());
			List<WriteGrant> grants = List.of(new WriteGrant(root.resolve("granted"), "a pattern in config.toml", true),
				new WriteGrant(root.resolve("refused"), "another pattern in config.toml", true));

			List<Writable> found = WritablePathEntries.find(granted + File.pathSeparator + refused, root,
				new SandboxWrites(grants, List.of()), writeTest(scope, codex, session, TIMEOUT));

			requireThat(found, "found").size().isEqualTo(1);
			requireThat(found.getFirst().folder(), "folder").isEqualTo(granted);
			requireThat(found.getFirst().grant().possible(), "possible").isFalse();
			requireThat(found.getFirst().grant().setting(), "setting").isEqualTo("a pattern in config.toml");
			requireThat(found.getFirst().couldNotTest(), "couldNotTest").isEqualTo(Optional.empty());
		}
	}

	/**
	 * The answer for each folder is the command's result for it: created, or refused with the operating system's
	 * reason.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void answersAreTheCommandsResults() throws IOException
	{
		// Requirement: R-I57
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-double-"));
			Path created = Files.createDirectory(directory.resolve("created"));
			Path refused = Files.createDirectory(directory.resolve("refused"));
			Path silent = Files.createDirectory(directory.resolve("silent"));
			Path codex = writeCodex(directory, printed(scope, new Created(created.toString(), "x", true),
				new Refused(refused.toString(), "Permission denied")), "", 0);
			Session session = new Session(new Selection.Profile("p"), directory, List.of(), Optional.empty());

			Map<Path, Result> answers = writeTest(scope, codex, session, TIMEOUT).test(
				List.of(created, refused, silent));

			requireThat(answers.get(created), "created").isEqualTo(Result.Created.INSTANCE);
			requireThat(answers.get(refused), "refused").isEqualTo(new Result.Refused("Permission denied"));
			requireThat(answers.containsKey(silent), "silentAnswered").isFalse();
		}
	}

	/**
	 * A session that selects its sandbox with {@code sandbox_mode} and no permissions profile is not tested:
	 * {@code codex} is not started, and the answer names the setting, so its folders stay "may be writable".
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void legacySessionIsNotTested() throws IOException
	{
		// Requirement: R-I57
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-legacy-")).toRealPath();
			Path bin = Files.createDirectories(root.resolve("tools/bin"));
			Path codex = writeCodex(root, "", "", 0);
			Session session = new Session(new Selection.Legacy("sandbox_mode"), root, List.of(), Optional.empty());
			WriteGrant possible = new WriteGrant(root.resolve("tools"), "sandbox_mode", true);

			List<Writable> found = WritablePathEntries.find(bin.toString(), root, new SandboxWrites(List.of(possible),
				List.of()), writeTest(scope, codex, session, TIMEOUT));

			requireThat(Files.exists(root.resolve("args.txt")), "codexStarted").isFalse();
			requireThat(found, "found").size().isEqualTo(1);
			requireThat(found.getFirst().grant().possible(), "possible").isTrue();
			String cause = found.getFirst().couldNotTest().orElseThrow();
			requireThat(cause, "cause").contains("sandbox_mode");
			requireThat(cause, "cause").contains("permissions profile");
		}
	}

	/**
	 * A Codex that does not accept an option of {@code codex sandbox} makes the test answer that it could not run,
	 * naming the option, and the folder stays "may be writable".
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void missingOptionIsNamedInTheCause() throws IOException
	{
		// Requirement: R-I57
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-old-")).toRealPath();
			Path bin = Files.createDirectories(root.resolve("tools/bin"));
			Path codex = writeCodex(root, "", "error: unexpected argument '--include-managed-config' found\n", 2);
			Session session = new Session(new Selection.Profile("p"), root, List.of(), Optional.empty());
			WriteGrant possible = new WriteGrant(root.resolve("tools"), "a pattern in config.toml", true);

			List<Writable> found = WritablePathEntries.find(bin.toString(), root, new SandboxWrites(List.of(possible),
				List.of()), writeTest(scope, codex, session, TIMEOUT));

			requireThat(found, "found").size().isEqualTo(1);
			requireThat(found.getFirst().grant().possible(), "possible").isTrue();
			String cause = found.getFirst().couldNotTest().orElseThrow();
			requireThat(cause, "cause").contains("--include-managed-config");
			requireThat(cause, "cause").contains("does not accept");
		}
	}

	/**
	 * A {@code codex sandbox} that fails for another reason, or whose output is not the command's results, is
	 * reported with its exit status and the start of its error output, and answers nothing for any folder.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void failedRunNamesTheCause() throws IOException
	{
		// Requirement: R-I57
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-fail-"));
			Path folder = Files.createDirectory(directory.resolve("folder"));
			Session session = new Session(new Selection.Profile("p"), directory, List.of(), Optional.empty());

			Path failing = writeCodex(directory, printed(scope, new Created(folder.toString(), "x", true)),
				"sandbox setup failed: no namespaces\n", 3);
			IOException failed = expectThrows(IOException.class,
				() -> writeTest(scope, failing, session, TIMEOUT).test(List.of(folder)));
			requireThat(failed.getMessage(), "failedMessage").contains("status 3");
			requireThat(failed.getMessage(), "failedMessage").contains("sandbox setup failed: no namespaces");

			Path noise = writeCodex(directory, "WARNING: something else\n", "", 0);
			IOException other = expectThrows(IOException.class,
				() -> writeTest(scope, noise, session, TIMEOUT).test(List.of(folder)));
			requireThat(other.getMessage(), "otherMessage").contains("WARNING: something else");
		}
	}

	/**
	 * A {@code codex} that cannot be started, or that does not end in time, makes the test answer that it could not
	 * run, naming the cause.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void startFailureAndTimeoutNameTheCause() throws IOException
	{
		// Requirement: R-I57
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-start-"));
			Path folder = Files.createDirectory(directory.resolve("folder"));
			Session session = new Session(new Selection.Profile("p"), directory, List.of(), Optional.empty());

			Path missing = directory.resolve("no-such-codex");
			IOException notStarted = expectThrows(IOException.class,
				() -> writeTest(scope, missing, session, TIMEOUT).test(List.of(folder)));
			requireThat(notStarted.getMessage(), "notStarted").contains("could not start").contains("no-such-codex");

			Path hanging = writeHangingCodex(directory);
			IOException timedOut = expectThrows(IOException.class,
				() -> writeTest(scope, hanging, session, Duration.ofMillis(300)).test(List.of(folder)));
			requireThat(timedOut.getMessage(), "timedOut").contains("did not end");
		}
	}

	/**
	 * A {@code codex} that npm installed starts as its native program, with the variables that npm's launcher sets,
	 * and one whose platform package is missing makes the test answer that it could not run, with Codex's reason.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void npmCodexStartsItsNativeProgram() throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("codex-npm-")).toRealPath();
			Platform platform = Platform.current();
			Path commands = directory.resolve("npm");
			Path packages = directory.resolve("lib/node_modules");
			if (platform.isWindows())
				packages = commands.resolve("node_modules");
			NpmInstalls.Codex codex = NpmInstalls.codex(commands, packages, platform);
			Path folder = Files.createDirectory(directory.resolve("folder"));
			AtomicReference<ProcessBuilder> request = new AtomicReference<>();
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {},
				new ManualClock(Instant.EPOCH), builder ->
				{
					request.set(builder);
					throw new IOException("not started");
				});
			Session session = new Session(new Selection.Profile("p"), directory, List.of(), Optional.empty());
			try (TestJvmScope scope = new TestJvmScope(Files.createDirectory(directory.resolve("tmp")), executables))
			{
				IOException notStarted = expectThrows(IOException.class,
					() -> writeTest(scope, codex.command(), session, TIMEOUT).test(List.of(folder)));
				requireThat(notStarted.getMessage(), "notStarted").contains("not started");
				requireThat(request.get().command().getFirst(), "program").isEqualTo(codex.program().toString());
				Map<String, String> started = platform.environment(request.get().environment());
				requireThat(started.get("CODEX_MANAGED_PACKAGE_ROOT"), "root").isEqualTo(codex.root().toString());
				requireThat(started.get("CODEX_MANAGED_BY_NPM"), "npm").isEqualTo("1");

				Files.delete(codex.program());
				IOException missing = expectThrows(IOException.class,
					() -> writeTest(scope, codex.command(), session, TIMEOUT).test(List.of(folder)));
				requireThat(missing.getMessage(), "missing").contains("could not start").
					contains("Missing optional dependency @openai/codex-");
			}
		}
	}

	/**
	 * A {@code codex} that does not end in time is stopped together with what it started, so that nothing that it
	 * started goes on running in the session's working directory.
	 *
	 * @throws IOException          if the test filesystem cannot be used
	 * @throws InterruptedException if the wait for a process is interrupted
	 * @throws ExecutionException   if a process's end cannot be awaited
	 * @throws TimeoutException     if a process that the program started is still running after the test ended
	 */
	@Test
	public void timeoutStopsWhatCodexStarted() throws IOException, InterruptedException, ExecutionException,
		TimeoutException
	{
		// Requirement: R-I57
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("codex-hang-"));
			Path folder = Files.createDirectory(directory.resolve("folder"));
			Session session = new Session(new Selection.Profile("p"), directory, List.of(), Optional.empty());
			List<ProcessHandle> started = new CopyOnWriteArrayList<>();
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {},
				new ManualClock(Instant.EPOCH), builder -> new SamplingProcess(builder.start(), started));
			Path hanging = writeHangingCodex(directory);
			try (TestJvmScope scope = new TestJvmScope(Files.createDirectory(directory.resolve("tmp")), executables))
			{
				IOException timedOut = expectThrows(IOException.class,
					() -> writeTest(scope, hanging, session, Duration.ofMillis(300)).test(List.of(folder)));

				requireThat(timedOut.getMessage(), "timedOut").contains("did not end");
				requireThat(started, "started").isNotEmpty();
				for (ProcessHandle handle : started)
					handle.onExit().get(10, TimeUnit.SECONDS);
			}
		}
	}

	/**
	 * A process that records the processes below it when it is still running after a wait for it.
	 */
	private static final class SamplingProcess extends Process
	{
		private static final Duration SAMPLE_LIMIT = Duration.ofSeconds(10);
		private final Process process;
		private final List<ProcessHandle> found;

		/**
		 * Creates a process.
		 *
		 * @param process the process
		 * @param found   receives the processes below the process when a wait for it times out
		 */
		private SamplingProcess(Process process, List<ProcessHandle> found)
		{
			this.process = process;
			this.found = found;
		}

		@Override
		public OutputStream getOutputStream()
		{
			return process.getOutputStream();
		}

		@Override
		public InputStream getInputStream()
		{
			return process.getInputStream();
		}

		@Override
		public InputStream getErrorStream()
		{
			return process.getErrorStream();
		}

		@Override
		public int waitFor() throws InterruptedException
		{
			return process.waitFor();
		}

		@Override
		public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException
		{
			boolean ended = process.waitFor(timeout, unit);
			if (!ended)
			{
				// The program may not have started what it waits for yet, so look until it has
				long deadline = System.nanoTime() + SAMPLE_LIMIT.toNanos();
				List<ProcessHandle> below = process.descendants().toList();
				while (below.isEmpty() && System.nanoTime() < deadline)
				{
					Thread.yield();
					below = process.descendants().toList();
				}
				found.addAll(below);
			}
			return ended;
		}

		@Override
		public int exitValue()
		{
			return process.exitValue();
		}

		@Override
		public void destroy()
		{
			process.destroy();
		}

		@Override
		public Process destroyForcibly()
		{
			process.destroyForcibly();
			return this;
		}

		@Override
		public boolean isAlive()
		{
			return process.isAlive();
		}

		@Override
		public ProcessHandle toHandle()
		{
			return process.toHandle();
		}
	}

	/**
	 * The code that starts the command, outside the sandbox, deletes a file that the command created and could not
	 * delete, and the folder still counts as writable.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void deletesAFileThatTheCommandCouldNotDelete() throws IOException
	{
		// Requirement: R-I57, R-I56
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-left-"));
			Path folder = Files.createDirectory(directory.resolve("folder"));
			String name = WriteProbeCommand.NAME_PREFIX + FIXED_SUFFIX;
			Path leftover = Files.writeString(folder.resolve(name), "", UTF_8);
			Path codex = writeCodex(directory, printed(scope, new Created(folder.toString(), name, false)), "", 0);
			Session session = new Session(new Selection.Profile("p"), directory, List.of(), Optional.empty());

			Map<Path, Result> answers = writeTest(scope, codex, session, TIMEOUT).test(List.of(folder));

			requireThat(answers.get(folder), "answer").isEqualTo(Result.Created.INSTANCE);
			requireThat(Files.exists(leftover), "leftoverExists").isFalse();
		}
	}

	/**
	 * A folder whose name holds a line break cannot be passed on standard input, one folder for each line, so it is
	 * not tested and answers that it could not run, and the others are tested.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void folderWithALineBreakIsNotTested() throws IOException
	{
		// Requirement: R-I57
		if (Platform.current().isWindows())
			throw new SkipException("Windows file names cannot hold a line break");
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-lines-"));
			Path odd = Files.createDirectory(directory.resolve("odd\nname"));
			Path plain = Files.createDirectory(directory.resolve("plain"));
			Path codex = writeCodex(directory, printed(scope, new Created(plain.toString(), "x", true)), "", 0);
			Session session = new Session(new Selection.Profile("p"), directory, List.of(), Optional.empty());

			Map<Path, Result> answers = writeTest(scope, codex, session, TIMEOUT).test(List.of(odd, plain));

			requireThat(recordedFolders(directory), "folders").isEqualTo(List.of(plain.toString()));
			requireThat(answers.get(plain), "plain").isEqualTo(Result.Created.INSTANCE);
			requireThat(answers.get(odd), "odd").isInstanceOf(Result.CouldNotRun.class);
			requireThat(((Result.CouldNotRun) answers.get(odd)).cause(), "cause").contains("line break");
		}
	}

	/**
	 * The test runs {@code codex} only for the folders that the grants leave uncertain: a folder that a certain grant
	 * covers, and a folder that no grant covers, are never given to it, and when no folder is uncertain it is not
	 * started.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void testsOnlyTheUncertainFolders() throws IOException
	{
		// Requirement: R-I59
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-only-")).toRealPath();
			Path certain = Files.createDirectories(root.resolve("certain/bin"));
			Path uncertain = Files.createDirectories(root.resolve("uncertain/bin"));
			Path uncovered = Files.createDirectories(root.resolve("uncovered/bin"));
			Path codex = writeCodex(root, printed(scope, new Created(uncertain.toString(), "x", true)), "", 0);
			Session session = new Session(new Selection.Profile("p"), root, List.of(), Optional.empty());
			WriteGrant certainGrant = new WriteGrant(root.resolve("certain"), "writable_roots in config.toml");
			WriteGrant possibleGrant = new WriteGrant(root.resolve("uncertain"), "a pattern in config.toml", true);
			String searchPath = certain + File.pathSeparator + uncertain + File.pathSeparator + uncovered;
			WritabilityProbe test = writeTest(scope, codex, session, TIMEOUT);

			List<Writable> found = WritablePathEntries.find(searchPath, root,
				new SandboxWrites(List.of(certainGrant, possibleGrant), List.of()), test);

			requireThat(recordedFolders(root), "folders").isEqualTo(List.of(uncertain.toString()));
			requireThat(found.stream().map(Writable::folder).toList(), "writable").isEqualTo(
				List.of(certain, uncertain));
			requireThat(found.get(0).grant().possible(), "certainStaysCertain").isFalse();
			requireThat(found.get(1).grant().possible(), "uncertainSettled").isFalse();

			Files.delete(root.resolve("args.txt"));
			List<Writable> none = WritablePathEntries.find(certain + File.pathSeparator + uncovered, root,
				new SandboxWrites(List.of(certainGrant, possibleGrant), List.of()), test);

			requireThat(none.stream().map(Writable::folder).toList(), "writableWithoutUncertain").isEqualTo(
				List.of(certain));
			requireThat(Files.exists(root.resolve("args.txt")), "codexStarted").isFalse();
		}
	}

	/**
	 * Returns the user's configurations and machine-wide requirements under which CAT cannot tell which sandbox
	 * implementation Codex applies on native Windows.
	 *
	 * @return each configuration and requirements, empty if absent
	 */
	@DataProvider
	public static Object[][] implementationsThatCannotBeTold()
	{
		String mxc = "[windows]\nsandbox = \"mxc\"\n";
		return new Object[][]{{mxc + "allow_mxc = true\n", ""}, {mxc + "[features]\nprefer_mxc = true\n", ""},
			{"[windows]\nsandbox = \"elevated\"\n", "[windows]\nallow_mxc = true\n"},
			{mxc, "[windows]\nallowed_sandbox_implementations = [\"elevated\", \"unelevated\"]\n"}};
	}

	/**
	 * On native Windows, a folder that the reading leaves uncertain in a session whose implementation CAT cannot tell,
	 * because the configuration sets {@code allow_mxc} or {@code prefer_mxc}, or the requirements set
	 * {@code allow_mxc} or list {@code allowed_sandbox_implementations}, takes the write test's answer: a created file
	 * makes it writable and a refused write drops it. The reading lists no problem for the implementation, and the
	 * recommendation of {@code mxc} still says that CAT cannot tell.
	 *
	 * @param configuration the user's configuration
	 * @param requirements  the machine-wide requirements
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "implementationsThatCannotBeTold")
	public void unknownWindowsSandboxIsTested(String configuration,
		String requirements) throws IOException
	{
		// Requirement: R-I57, R-I47
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexParentSession session = new CodexParentSession(cleanup.add(Files.createTempDirectory(
				scope.temporaryDirectory(), "codex-windows-")));
			session.onWindows((key, name) -> Optional.empty());
			Path allowed = session.folder("other/allowed");
			Path refused = session.folder("other/refused");
			Path allowedBin = Files.createDirectories(allowed.resolve("bin"));
			Path refusedBin = Files.createDirectories(refused.resolve("bin"));
			// Layers that disagree on the sandbox mode leave each configured root uncertain
			session.write("home/.codex/config.toml", """
				sandbox_mode = "read-only"
				[profiles.dev]
				sandbox_mode = "workspace-write"
				[sandbox_workspace_write]
				writable_roots = [%s, %s]
				""".formatted(CodexParentSession.toml(allowed), CodexParentSession.toml(refused)) + configuration);
			if (!requirements.isEmpty())
				session.writeSystem("requirements.toml", requirements);
			SandboxWrites writes = session.readWideWrites("exec", "task");
			requireThat(writes.problems(), "problems").isEmpty();
			Path directory = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "codex-double-"));
			Path codex = writeCodex(directory, printed(scope, new Created(allowedBin.toString(), "x", true),
				new Refused(refusedBin.toString(), "Access is denied.")), "", 0);
			Session windows = new Session(new Selection.Profile("windows-profile"), session.project(), List.of(),
				Optional.empty());
			String searchPath = allowedBin + File.pathSeparator + refusedBin;

			List<Writable> found = WritablePathEntries.find(searchPath, session.project(), writes,
				writeTest(scope, codex, windows, TIMEOUT));

			requireThat(recordedFolders(directory), "folders").isEqualTo(List.of(allowedBin.toString(),
				refusedBin.toString()));
			requireThat(found.stream().map(Writable::folder).toList(), "writable").isEqualTo(List.of(allowedBin));
			requireThat(found.getFirst().grant().possible(), "settled").isFalse();
			requireThat(found.getFirst().couldNotTest(), "couldNotTest").isEmpty();
			requireThat(session.sandboxRecommendation("exec", "task").orElse(""), "recommendation").
				contains("CAT cannot tell which one Codex applies here").contains("[windows] sandbox = \"mxc\"");
		}
	}

	/**
	 * The results that a finished command printed count although a process outside its process tree still holds both
	 * pipes open, and the test stops reading them.
	 *
	 * @throws IOException          if the test filesystem cannot be used
	 * @throws InterruptedException if a wait is interrupted
	 */
	@Test(timeOut = 10_000)
	public void readsResultsWhilePipesStayOpen() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli process = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path directory = cleanup.add(Files.createTempDirectory("codex-pipes-")).toRealPath();
			Path folder = Files.createDirectory(directory.resolve("folder"));
			Session session = new Session(new Selection.Profile("p"), directory, List.of(), Optional.empty());
			process.holdPipesAfterExit();
			try (TestJvmScope scope = new TestJvmScope(Files.createDirectory(directory.resolve("tmp")),
				starting(process)))
			{
				process.emit(printed(scope, new Created(folder.toString(), "x", true)).strip());
				process.exit();

				Map<Path, Result> answers = writeTest(scope, directory.resolve("codex"), session, TIMEOUT).
					test(List.of(folder));

				requireThat(answers, "answers").isEqualTo(Map.of(folder, Result.Created.INSTANCE));
				requireThat(process.awaitOutputClosed(PIPE_CLOSE_LIMIT), "outputClosed").isTrue();
				requireThat(process.awaitErrorClosed(PIPE_CLOSE_LIMIT), "errorClosed").isTrue();
			}
			finally
			{
				process.releasePipes();
			}
		}
	}

	/**
	 * The test stops reading the pipes of a {@code codex} that does not end in time and cannot be stopped.
	 *
	 * @throws IOException          if the test filesystem cannot be used
	 * @throws InterruptedException if a wait is interrupted
	 */
	@Test(timeOut = 10_000)
	public void stopsReadingCodexThatSurvivesItsStop() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli process = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path directory = cleanup.add(Files.createTempDirectory("codex-survives-")).toRealPath();
			Path folder = Files.createDirectory(directory.resolve("folder"));
			Session session = new Session(new Selection.Profile("p"), directory, List.of(), Optional.empty());
			process.holdPipesAfterExit();
			process.keepRunningWhenInputCloses();
			process.outlastTimedWaits();
			process.surviveStops();
			try (TestJvmScope scope = new TestJvmScope(Files.createDirectory(directory.resolve("tmp")),
				starting(process)))
			{
				expectThrows(IOException.class, () -> writeTest(scope, directory.resolve("codex"), session, TIMEOUT).
					test(List.of(folder)));

				requireThat(process.awaitOutputClosed(PIPE_CLOSE_LIMIT), "outputClosed").isTrue();
				requireThat(process.awaitErrorClosed(PIPE_CLOSE_LIMIT), "errorClosed").isTrue();
			}
			finally
			{
				process.releasePipes();
				process.exit();
			}
		}
	}

	/**
	 * Returns what starts a given process in place of {@code codex}.
	 *
	 * @param process the process
	 * @return the executable-file runner
	 */
	private static ExecutableFiles starting(Process process)
	{
		return ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {}, new ManualClock(Instant.EPOCH),
			_ -> process);
	}
}
