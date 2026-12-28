package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.runner.fakes.test.EscapedWriter;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.WaitUntil;
import com.holdmyspot.cat.common.secrets.WaitUntilSecrets;
import com.holdmyspot.cat.common.secrets.WaitUntilTimer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.testng.annotations.Test;

/**
 * Tests {@link WaitUntil}.
 * <p>
 * Every test of a wait except {@link #systemTimerRunsCheckAgain()} measures the wait's time through a
 * {@link ManualTimer}, so that a deadline or an interval passes when the wait would otherwise block, without waiting in
 * real time, and starts its commands through a {@link FakeStarter}. The {@link WaitUntilTimerContract} runs on the
 * manual timer. The {@link CommandStarterContract} checks the command adapter with an
 * already-exited process, while {@link CommandProcessContract} checks the same live-process behavior through the fake
 * and shell starters.
 */
public final class WaitUntilTest
{
	/**
	 * Creates a test instance.
	 */
	public WaitUntilTest()
	{
	}

	/**
	 * Verifies that a check that reports a pending operation runs again one interval after each run ends, until it
	 * reports success, and that the wait then prints the check's last output and exits with 0.
	 */
	@Test
	public void checkRunsUntilOperationSucceeds() throws InterruptedException
	{
		FakeStarter starter = new FakeStarter();
		starter.add("status", FakeProcess.exits(75, "running"), FakeProcess.exits(75, "running"),
			FakeProcess.exits(0, "deployed"));
		Outcome outcome = run(starter, "--deadline", "5s", "--interval", "10ms", "--check", "status");

		requireThat(outcome.status(), "status").isEqualTo(0);
		requireThat(outcome.output(), "output").contains("succeeded: status").contains("deployed");
		requireThat(starter.startTimes("status"), "startTimes").isEqualTo(List.of(Duration.ZERO,
			Duration.ofMillis(10), Duration.ofMillis(20)));
	}

	/**
	 * Verifies that a wait that measures real time runs a pending check again and reports the operation's success.
	 * This is the end-to-end check of the system timer: it shows only that the real wait ends and its result reaches
	 * the caller.
	 */
	@Test
	public void systemTimerRunsCheckAgain() throws InterruptedException
	{
		FakeStarter starter = new FakeStarter();
		starter.add("status", FakeProcess.exits(75, "running"), FakeProcess.exits(0, "deployed"));
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		int status = new WaitUntil(starter, new PrintStream(output, true, UTF_8),
			new PrintStream(OutputStream.nullOutputStream(), true, UTF_8)).
			run(List.of("--deadline", "5s", "--interval", "1ms", "--check", "status"));

		requireThat(status, "status").isEqualTo(0);
	}

	/**
	 * Verifies that the wait closes the process of every run that ended, which releases the run's output pipe.
	 */
	@Test
	public void endedRunsAreClosed() throws InterruptedException
	{
		FakeStarter starter = new FakeStarter();
		starter.add("status", FakeProcess.exits(75, "running"), FakeProcess.exits(0, "deployed"));
		run(starter, "--deadline", "5s", "--interval", "10ms", "--check", "status");

		requireThat(starter.allOutputEndpointsClosed("status"), "allOutputEndpointsClosed").isTrue();
	}

	/**
	 * Verifies that a check that reports an unsuccessful operation ends the wait with 1.
	 */
	@Test
	public void checkReportsFailure() throws InterruptedException
	{
		FakeStarter starter = new FakeStarter();
		starter.add("status", FakeProcess.exits(1, "health check timed out"));
		Outcome outcome = run(starter, "--deadline", "5s", "--check", "status");

		requireThat(outcome.status(), "status").isEqualTo(1);
		requireThat(outcome.output(), "output").contains("failed: status").contains("health check timed out");
	}

	/**
	 * Verifies that a watch's exit status decides the result: 0 succeeds and any other status fails.
	 */
	@Test
	public void watchExitStatusDecidesResult() throws InterruptedException
	{
		FakeStarter succeeded = new FakeStarter();
		succeeded.add("gh run watch", FakeProcess.exitsAfter(succeeded.timer, Duration.ofMillis(20), 0, "completed"));
		requireThat(run(succeeded, "--deadline", "5s", "--watch", "gh run watch").status(), "succeeded").isEqualTo(0);

		FakeStarter failed = new FakeStarter();
		failed.add("gh run watch", FakeProcess.exitsAfter(failed.timer, Duration.ofMillis(20), 8, "failure"));
		Outcome outcome = run(failed, "--deadline", "5s", "--watch", "gh run watch");
		requireThat(outcome.status(), "failed").isEqualTo(1);
		requireThat(outcome.output(), "output").contains("failed: gh run watch").contains("failure");
	}

	/**
	 * Verifies that the first operation to finish ends the wait at once and that the other commands are stopped.
	 */
	@Test
	public void firstOperationEndsWait() throws InterruptedException
	{
		FakeStarter starter = new FakeStarter();
		starter.add("web", FakeProcess.running("web: running"));
		starter.add("api", FakeProcess.exits(75, "running"), FakeProcess.exits(1, "test_invoice_totals failed"));
		Outcome outcome = run(starter, "--deadline", "5s", "--interval", "10ms", "--watch", "web", "--check", "api");

		requireThat(outcome.status(), "status").isEqualTo(1);
		requireThat(outcome.output(), "output").contains("failed: api").contains("test_invoice_totals failed");
		requireThat(starter.destroyed("web"), "destroyed").isTrue();
	}

	/**
	 * Verifies that when the deadline passes first, the wait ends at the deadline, prints each command with its last
	 * output, stops the commands, and exits with 124.
	 */
	@Test
	public void deadlineEndsWait() throws InterruptedException
	{
		FakeStarter starter = new FakeStarter();
		starter.add("watch", FakeProcess.running("queued"));
		starter.repeat("status", () -> FakeProcess.exits(75, "running"));
		Outcome outcome = run(starter, "--deadline", "150ms", "--interval", "20ms", "--watch", "watch", "--check",
			"status");

		requireThat(outcome.status(), "status").isEqualTo(124);
		requireThat(outcome.output(), "output").contains("pending: watch").contains("queued").
			contains("pending: status").contains("running");
		requireThat(starter.destroyed("watch"), "destroyed").isTrue();
		requireThat(starter.timer.elapsed(), "elapsed").isEqualTo(Duration.ofMillis(150));
	}

	/**
	 * Verifies that when the deadline passes, the wait prints output that a watched command wrote and nothing had read
	 * yet, both of a command that exits when asked to stop and of one that must be stopped forcibly.
	 */
	@Test
	public void deadlineKeepsUnreadOutput() throws InterruptedException, IOException
	{
		try (FakeProcess stubborn = FakeProcess.runningWithUnreadOutput("api: unread"))
		{
			stubborn.ignoresStopRequest = true;
			FakeStarter starter = new FakeStarter();
			starter.add("web", FakeProcess.runningWithUnreadOutput("web: unread"));
			starter.add("api", stubborn);
			Outcome outcome = run(starter, "--deadline", "150ms", "--watch", "web", "--watch", "api");

			requireThat(outcome.status(), "status").isEqualTo(124);
			requireThat(outcome.output(), "output").contains("web: unread").contains("api: unread");
		}
	}

	/**
	 * Verifies that the wait ends only once every process of its watched and checked commands has exited, also a
	 * command and a child of it that ignore the request to stop.
	 */
	@Test
	public void waitStopsCommandsThatIgnoreStopRequest() throws InterruptedException, IOException
	{
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true).ignoringStopRequests().exitingWhenAwaited();
		try (FakeProcess watch = FakeProcess.ignoringStopRequest("watching", child);
			FakeProcess check = FakeProcess.ignoringStopRequest("checking"))
		{
			FakeStarter starter = new FakeStarter();
			starter.add("watch", watch);
			starter.add("status", check);
			Outcome outcome = run(starter, "--deadline", "150ms", "--watch", "watch", "--check", "status");

			requireThat(outcome.status(), "status").isEqualTo(124);
			requireThat(watch.isAlive(), "watch.alive").isFalse();
			requireThat(child.isAlive(), "child.alive").isFalse();
			requireThat(check.isAlive(), "check.alive").isFalse();
		}
	}

	/**
	 * Verifies that a command that does not exit after it is stopped forcibly does not hang the wait: the wait prints
	 * the outcome, names the command on standard error and exits with 3, after stopping the other commands.
	 */
	@Test
	public void reportsCommandThatDoesNotExit() throws InterruptedException, IOException
	{
		try (FakeProcess other = FakeProcess.running("db: running"))
		{
			FakeStarter starter = new FakeStarter();
			starter.add("web", FakeProcess.neverExiting("web: running"));
			starter.add("db", other);
			starter.add("api", FakeProcess.exits(0, "deployed"));
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			ByteArrayOutputStream error = new ByteArrayOutputStream();
			int status = WaitUntilSecrets.getWaitUntilAccess().create(starter, starter.timer,
				new PrintStream(output, true, UTF_8), new PrintStream(error, true, UTF_8)).
				run(List.of("--deadline", "5s", "--watch", "web", "--watch", "db", "--check", "api"));

			requireThat(status, "status").isEqualTo(3);
			requireThat(output.toString(UTF_8), "output").contains("succeeded: api");
			requireThat(error.toString(UTF_8), "error").contains("web").contains("did not exit");
			requireThat(other.isAlive(), "other.alive").isFalse();
		}
	}

	/**
	 * Verifies that every command has been asked to stop by the time the wait waits for any command to exit, so that a
	 * {@code wait-until} that is killed during that wait has left no command unasked.
	 */
	@Test
	public void asksEveryCommandToStopBeforeWaiting() throws InterruptedException, IOException
	{
		try (FakeProcess web = FakeProcess.ignoringStopRequest("web: running");
			FakeProcess db = FakeProcess.ignoringStopRequest("db: running"))
		{
			Queue<Boolean> otherAsked = new ConcurrentLinkedQueue<>();
			web.whileAwaited = () -> otherAsked.add(db.askedToStop);
			db.whileAwaited = () -> otherAsked.add(web.askedToStop);
			FakeStarter starter = new FakeStarter();
			starter.add("web", web);
			starter.add("db", db);
			starter.add("api", FakeProcess.exits(0, "deployed"));
			// Each wait runs where it is submitted, so one submitted before the next command is asked runs before it
			WaitUntilSecrets.getWaitUntilAccess().create(starter, starter.timer, Runnable::run,
				new PrintStream(OutputStream.nullOutputStream(), true, UTF_8),
				new PrintStream(OutputStream.nullOutputStream(), true, UTF_8)).
				run(List.of("--deadline", "5s", "--watch", "web", "--watch", "db", "--check", "api"));

			requireThat(List.copyOf(otherAsked), "otherAsked").isEqualTo(List.of(true, true));
		}
	}

	/**
	 * Verifies that the wait for one command that ignores the request to stop does not delay stopping another one
	 * forcibly.
	 */
	@Test
	public void stopsStubbornCommandsTogether() throws InterruptedException, IOException
	{
		try (FakeProcess web = FakeProcess.ignoringStopRequest("web: running");
			FakeProcess db = FakeProcess.ignoringStopRequest("db: running"))
		{
			CompletableFuture<Boolean> stoppedMeanwhile = new CompletableFuture<>();
			// Returns as soon as db ends; the time limit only ends the test if db is left running
			web.whileAwaited = () -> stoppedMeanwhile.complete(db.exitsWithin(Duration.ofSeconds(2)));
			FakeStarter starter = new FakeStarter();
			starter.add("web", web);
			starter.add("db", db);
			starter.add("api", FakeProcess.exits(0, "deployed"));
			run(starter, "--deadline", "5s", "--watch", "web", "--watch", "db", "--check", "api");

			requireThat(stoppedMeanwhile.getNow(false), "stoppedMeanwhile").isTrue();
		}
	}

	/**
	 * Verifies that once {@link WaitUntil#terminate()} is called during a wait, as when the harness stops
	 * {@code wait-until}, the wait starts no further run and reports no outcome for a command that it stopped.
	 */
	@Test
	public void terminatedWaitStartsNoRun() throws InterruptedException
	{
		FakeStarter starter = new FakeStarter();
		starter.add("watch", FakeProcess.running("queued"));
		starter.add("status", FakeProcess.exits(75, "running"), FakeProcess.exits(0, "deployed"));
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		WaitUntil wait = WaitUntilSecrets.getWaitUntilAccess().create(starter, starter.timer,
			new PrintStream(output, true, UTF_8), new PrintStream(OutputStream.nullOutputStream(), true, UTF_8));
		starter.timer.schedule(Duration.ofMillis(5), wait::terminate);
		try
		{
			wait.run(List.of("--deadline", "5s", "--interval", "10ms", "--watch", "watch", "--check", "status"));
		}
		catch (InterruptedException _)
		{
			// A terminated wait ends this way
		}

		requireThat(starter.starts("status"), "starts").isEqualTo(1);
		requireThat(output.toString(UTF_8), "output").isEmpty();
	}

	/**
	 * Verifies that a check that exits with an unexpected status three times in a row ends the wait with 3, and that
	 * a pending result in between restarts the count.
	 */
	@Test
	public void repeatedUnexpectedStatusEndsWait() throws InterruptedException
	{
		FakeStarter starter = new FakeStarter();
		starter.add("status", FakeProcess.exits(127, "gh: not found"), FakeProcess.exits(127, "gh: not found"),
			FakeProcess.exits(75, "running"), FakeProcess.exits(127, "gh: not found"),
			FakeProcess.exits(127, "gh: not found"), FakeProcess.exits(127, "gh: not found"));
		Outcome outcome = run(starter, "--deadline", "5s", "--interval", "10ms", "--check", "status");

		requireThat(outcome.status(), "status").isEqualTo(3);
		requireThat(outcome.output(), "output").contains("status").contains("gh: not found");
		requireThat(starter.starts("status"), "starts").isEqualTo(6);
	}

	/**
	 * Verifies that a command that cannot start ends the wait with 3.
	 */
	@Test
	public void commandThatCannotStartEndsWait() throws InterruptedException
	{
		WaitUntil.CommandStarter starter = command ->
		{
			throw new IOException("Cannot run program \"gh\"");
		};
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		int status = new WaitUntil(starter, new PrintStream(output, true, UTF_8),
			new PrintStream(OutputStream.nullOutputStream(), true, UTF_8)).
			run(List.of("--deadline", "5s", "--watch", "gh run watch 1"));

		requireThat(status, "status").isEqualTo(3);
		requireThat(output.toString(UTF_8), "output").contains("gh run watch 1").contains("Cannot run program");
	}

	/**
	 * Verifies that a missing deadline, a malformed duration and a wait without commands are usage errors.
	 */
	@Test
	public void rejectsInvalidUsage() throws InterruptedException
	{
		FakeStarter starter = new FakeStarter();
		requireThat(run(starter, "--check", "status").status(), "missingDeadline").isEqualTo(2);
		requireThat(run(starter, "--deadline", "5x", "--check", "status").status(), "malformedDuration").isEqualTo(2);
		requireThat(run(starter, "--deadline", "5s").status(), "noCommand").isEqualTo(2);
		requireThat(starter.starts("status"), "starts").isEqualTo(0);
	}

	/**
	 * Verifies that the shell starter runs the shell's program in the given folder and delivers its standard error
	 * with its standard output.
	 */
	@Test
	public void shellStarterRunsShellProgram() throws IOException, InterruptedException
	{
		String java = ProcessHandle.current().info().command().orElseThrow();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("wait-until-shell-")).toAbsolutePath();
			WaitUntil.CommandStarter starter = WaitUntil.shellStarter(
				command -> List.of(java, "-XX:+PerfDisableSharedMem", "-version"),
				folder);
			try (Process process = starter.start("ignored"))
			{
				String output = new String(process.getInputStream().readAllBytes(), UTF_8);

				requireThat(process.waitFor(), "exitStatus").isEqualTo(0);
				requireThat(output, "output").contains("version");
			}
		}
	}

	/**
	 * Verifies that the manual timer of these tests hands a wait each run that ends and measures the wait's time as the
	 * timer of a real wait does.
	 *
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void manualTimerMeasuresWait() throws InterruptedException
	{
		ManualTimer timer = new ManualTimer();
		verifyTimer(new WaitUntilTimerContract(new WaitUntilTimerContract.Subject()
		{
			@Override
			public WaitUntilTimer timer()
			{
				return timer;
			}

			@Override
			public void endAfter(BlockingQueue<String> ended, String run, Duration delay)
			{
				timer.schedule(delay, () -> ended.add(run));
			}
		}));
	}

	/**
	 * Verifies that the fake starter of these tests starts a command's process as the shell starter does.
	 *
	 * @throws IOException          if the command cannot start
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void fakeStarterStartsCommand() throws IOException, InterruptedException
	{
		new CommandStarterContract((command, status, stdout, stderr) ->
		{
			FakeStarter starter = new FakeStarter();
			starter.add(command, FakeProcess.exits(status, stdout + stderr));
			return starter;
		}).startsCommand();
	}

	/**
	 * Verifies that the shell starter runs a command in the shell, in its folder, with the shell's standard error
	 * delivered with its standard output. The shell process is replaced by one that has already exited, so no shell
	 * starts; a process that the starter configures any other way fails the test.
	 *
	 * @throws IOException          if the command cannot start
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void shellStarterStartsCommand() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("wait-until-shell-")).toAbsolutePath();
			new CommandStarterContract((command, status, stdout, stderr) -> WaitUntilSecrets.getWaitUntilAccess().
				shellStarter(text -> List.of("sh", "-c", text), folder, builder ->
				{
					if (!builder.command().equals(List.of("sh", "-c", command)))
						throw new AssertionError("Unexpected program: " + builder.command());
					if (!folder.toFile().equals(builder.directory()))
						throw new AssertionError("The shell runs in " + builder.directory() + " instead of " + folder);
					return new ExitedProcess(builder, status, stdout, stderr);
				})).startsCommand();
		}
	}

	/**
	 * Verifies that the fake starter's live process remains pending, publishes completion and releases its output.
	 *
	 * @throws IOException if a process stream cannot be read or closed
	 * @throws InterruptedException if a process wait is interrupted
	 */
	@Test
	public void fakeStarterRunsLiveProcessContract() throws IOException, InterruptedException
	{
		new CommandProcessContract(FakeProcess::running).verify();
	}

	/**
	 * Verifies that the shell starter's live child JVM remains pending, publishes completion and releases its output.
	 * <p>
	 * The case starts a real child JVM for each of the contract's four checks and waits for each to be ready and to
	 * complete. The checks run at the same time, so the JVM startups overlap. The test keeps the real child because the
	 * shell starter's live process is the boundary it checks.
	 *
	 * @throws IOException if child setup, completion or cleanup fails
	 * @throws InterruptedException if process startup or completion is interrupted
	 */
	@Test
	public void shellStarterRunsLiveProcessContract() throws IOException, InterruptedException
	{
		new CommandProcessContract(ShellProcessFixture::start).verifyConcurrently();
	}

	/**
	 * Runs every case of the timer contract.
	 *
	 * @param contract the contract of one timer
	 * @throws InterruptedException if the thread is interrupted
	 */
	private static void verifyTimer(WaitUntilTimerContract contract) throws InterruptedException
	{
		contract.returnsEndedRun();
		contract.returnsRunThatEndsDuringWait();
		contract.returnsNothingAfterTimeout();
	}

	/**
	 * Runs a wait.
	 *
	 * @param starter starts the commands, and supplies the timer that measures the wait's time
	 * @param args    the command-line arguments
	 * @return the exit status and output
	 * @throws InterruptedException if the thread is interrupted
	 */
	private static Outcome run(FakeStarter starter, String... args) throws InterruptedException
	{
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		int status = WaitUntilSecrets.getWaitUntilAccess().create(starter, starter.timer,
			new PrintStream(output, true, UTF_8), new PrintStream(OutputStream.nullOutputStream(), true, UTF_8)).
			run(List.of(args));
		return new Outcome(status, output.toString(UTF_8));
	}

	/**
	 * The result of a wait.
	 *
	 * @param status the exit status
	 * @param output what the wait printed
	 */
	private record Outcome(int status, String output)
	{
	}

	/**
	 * Starts and owns a live child JVM through the shell starter.
	 */
	private static final class ShellProcessFixture implements CommandProcessContract.Fixture
	{
		/**
		 * Bounds child startup, completion and cleanup waits.
		 */
		private static final Duration PROCESS_WAIT = Duration.ofSeconds(10);
		/**
		 * The prefix of the private folder that contains this fixture's completion file.
		 */
		private static final String DIRECTORY_PREFIX = "wait-until-command-";
		/**
		 * The file that the test creates to release the child from its ready state.
		 */
		private static final String COMPLETION_FILE_NAME = "completion";
		private final TemporaryDirectories cleanup;
		private final Path completionFile;
		private final Process process;

		/**
		 * Creates a fixture that owns its child and completion file.
		 *
		 * @param cleanup removes the fixture's temporary folder
		 * @param completionFile the file that releases the child
		 * @param process the child started by the shell starter
		 */
		private ShellProcessFixture(TemporaryDirectories cleanup, Path completionFile, Process process)
		{
			this.cleanup = cleanup;
			this.completionFile = completionFile;
			this.process = process;
		}

		/**
		 * Starts a child JVM that announces readiness before waiting for the completion file.
		 *
		 * @param status the child's selected exit status
		 * @param stdout the child's standard-output payload
		 * @param stderr the child's standard-error payload
		 * @return an owned, ready child process fixture
		 * @throws IOException if the child cannot start or announce readiness
		 * @throws InterruptedException if readiness is interrupted
		 */
		private static ShellProcessFixture start(int status, String stdout, String stderr) throws IOException,
			InterruptedException
		{
			TemporaryDirectories cleanup = new TemporaryDirectories();
			Process process = null;
			try
			{
				Path directory = cleanup.add(Files.createTempDirectory(DIRECTORY_PREFIX)).toAbsolutePath();
				Path completionFile = directory.resolve(COMPLETION_FILE_NAME);
				// The child only waits for a file, so the cheapest compiler and collector shorten its startup
				List<String> command = ChildJvm.command(List.of("-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC",
					"-Djava.io.tmpdir=" + System.getProperty("java.io.tmpdir"), "-Duser.home="),
					WaitUntilCommandProcess.class, completionFile.toString(), stdout, stderr, Integer.toString(status));
				WaitUntil.CommandStarter starter = WaitUntil.shellStarter(ignored -> command, directory);
				process = starter.start("fixture");
				awaitReady(process);
				return new ShellProcessFixture(cleanup, completionFile, process);
			}
			catch (IOException | InterruptedException | RuntimeException failure)
			{
				stopAfterSetupFailure(process, failure);
				try
				{
					cleanup.close();
				}
				catch (IOException cleanupFailure)
				{
					failure.addSuppressed(cleanupFailure);
				}
				throw failure;
			}
		}

		/**
		 * Returns the child whose readiness line was consumed.
		 *
		 * @return the ready child
		 */
		@Override
		public Process process()
		{
			return process;
		}

		/**
		 * Creates the completion file that releases the child to write its output and exit.
		 *
		 * @throws IOException if the completion file cannot be created
		 */
		@Override
		public void complete() throws IOException
		{
			Files.createFile(completionFile);
		}

		/**
		 * Kills the child, waits for it to stop and removes its private folder.
		 *
		 * @throws IOException if the child does not stop or its private folder cannot be removed
		 */
		@Override
		public void close() throws IOException
		{
			IOException failure = null;
			process.destroyForcibly();
			try
			{
				if (!process.waitFor(PROCESS_WAIT.toMillis(), TimeUnit.MILLISECONDS))
					failure = new IOException("The process fixture did not stop during cleanup");
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				failure = new InterruptedIOException("Interrupted while stopping the process fixture");
				failure.initCause(e);
			}
			try
			{
				cleanup.close();
			}
			catch (IOException cleanupFailure)
			{
				if (failure == null)
					failure = cleanupFailure;
				else
					failure.addSuppressed(cleanupFailure);
			}
			if (failure != null)
				throw failure;
		}

		/**
		 * Reads exactly the child's readiness line before the contract receives its process.
		 *
		 * @param process the child whose stdout carries the readiness line
		 * @throws IOException if the child exits early, announces another line or exceeds the wait
		 * @throws InterruptedException if readiness is interrupted
		 */
		private static void awaitReady(Process process) throws IOException, InterruptedException
		{
			CompletableFuture<Void> ready = CompletableFuture.runAsync(() ->
			{
				try
				{
					readReadyLine(process.getInputStream());
				}
				catch (IOException e)
				{
					throw new UncheckedIOException(e);
				}
			}, Thread::startVirtualThread);
			try
			{
				ready.get(PROCESS_WAIT.toMillis(), TimeUnit.MILLISECONDS);
			}
			catch (ExecutionException e)
			{
				Throwable cause = e.getCause();
				if (cause instanceof UncheckedIOException ioFailure)
					throw ioFailure.getCause();
				throw new IOException("The process fixture failed before readiness", cause);
			}
			catch (TimeoutException e)
			{
				throw new IOException("The process fixture did not become ready", e);
			}
		}

		/**
		 * Stops a child whose setup did not finish and records any failed cleanup on the setup error.
		 *
		 * @param process the child to stop
		 * @param failure the setup error receiving cleanup details
		 */
		private static void stopAfterSetupFailure(Process process, Exception failure)
		{
			if (process == null)
				return;
			process.destroyForcibly();
			try
			{
				if (!process.waitFor(PROCESS_WAIT.toMillis(), TimeUnit.MILLISECONDS))
					failure.addSuppressed(new IOException("The process fixture did not stop after setup failed"));
				process.close();
			}
			catch (InterruptedException e)
			{
				failure.addSuppressed(e);
				Thread.currentThread().interrupt();
			}
			catch (IOException e)
			{
				failure.addSuppressed(e);
			}
		}

		/**
		 * Reads only the readiness line, leaving the later process output available to the contract.
		 *
		 * @param output the child's standard output
		 * @throws IOException if the readiness line is missing or differs from the fixture protocol
		 */
		private static void readReadyLine(InputStream output) throws IOException
		{
			ByteArrayOutputStream line = new ByteArrayOutputStream();
			while (true)
			{
				int next = output.read();
				if (next < 0)
					throw new IOException("The process fixture exited before readiness");
				if (next == '\n')
					break;
				line.write(next);
			}
			byte[] bytes = line.toByteArray();
			int contentLength = bytes.length;
			if (contentLength > 0 && bytes[contentLength - 1] == '\r')
				contentLength -= 1;
			String actual = new String(bytes, 0, contentLength, UTF_8);
			requireThat(actual, "readiness").isEqualTo(WaitUntilCommandProcess.READY);
		}
	}

	/**
	 * A timer whose time passes only when the wait would block.
	 * <p>
	 * It stands in for the monotonic clock and the blocking queue wait of a real wait. When the wait asks to block
	 * until a run ends or a timeout passes, the timer moves its time to the earliest scheduled process exit within the
	 * timeout and performs it, or else to the end of the timeout. A wait under this timer uses it from one thread.
	 */
	private static final class ManualTimer implements WaitUntilTimer
	{
		/**
		 * The scheduled process exits, earliest first.
		 */
		private final Queue<ScheduledExit> exits = new PriorityQueue<>();
		/**
		 * The time that passed since the timer was created, in nanoseconds.
		 */
		private long now;

		/**
		 * Returns the time that passed since the timer was created.
		 *
		 * @return the time
		 */
		Duration elapsed()
		{
			return Duration.ofNanos(now);
		}

		/**
		 * Schedules a process exit.
		 *
		 * @param delay the time from now until the exit
		 * @param exit  performs the exit
		 */
		void schedule(Duration delay, Runnable exit)
		{
			exits.add(new ScheduledExit(now + delay.toNanos(), exit));
		}

		@Override
		public long nanoTime()
		{
			return now;
		}

		@Override
		public <E> E poll(BlockingQueue<E> queue, Duration timeout)
		{
			long until = now + timeout.toNanos();
			while (true)
			{
				E head = queue.poll();
				if (head != null)
					return head;
				ScheduledExit next = exits.peek();
				if (next == null || next.at() > until)
				{
					now = until;
					return null;
				}
				exits.remove();
				now = next.at();
				next.exit().run();
			}
		}

		/**
		 * A process exit at a time.
		 *
		 * @param at   the timer's reading at which the exit happens, in nanoseconds
		 * @param exit performs the exit
		 */
		private record ScheduledExit(long at, Runnable exit) implements Comparable<ScheduledExit>
		{
			@Override
			public int compareTo(ScheduledExit other)
			{
				return Long.compare(at, other.at);
			}
		}
	}

	/**
	 * Starts the scripted processes of each command in order.
	 */
	private static final class FakeStarter implements WaitUntil.CommandStarter
	{
		/**
		 * Measures the time of the wait that uses this starter.
		 */
		final ManualTimer timer = new ManualTimer();
		private final Map<String, Deque<FakeProcess>> processes = new HashMap<>();
		private final Map<String, Supplier<FakeProcess>> repeated = new HashMap<>();
		private final Map<String, Integer> starts = new HashMap<>();
		/**
		 * The timer's reading at each start of each command, in order.
		 */
		private final Map<String, List<Duration>> startTimes = new HashMap<>();
		/**
		 * The processes that each command's runs started, in order.
		 */
		private final Map<String, List<FakeProcess>> started = new HashMap<>();

		/**
		 * Adds the processes that a command's runs start, in order.
		 *
		 * @param command the command
		 * @param runs the processes
		 */
		void add(String command, FakeProcess... runs)
		{
			processes.computeIfAbsent(command, key -> new ArrayDeque<>()).addAll(List.of(runs));
		}

		/**
		 * Makes every run of a command start a new process.
		 *
		 * @param command the command
		 * @param run creates each run's process
		 */
		void repeat(String command, Supplier<FakeProcess> run)
		{
			repeated.put(command, run);
		}

		/**
		 * Returns how many times a command started.
		 *
		 * @param command the command
		 * @return the number of starts
		 */
		int starts(String command)
		{
			synchronized (starts)
			{
				return starts.getOrDefault(command, 0);
			}
		}

		/**
		 * Returns when a command started.
		 *
		 * @param command the command
		 * @return the time since the wait began at each start, in order
		 */
		List<Duration> startTimes(String command)
		{
			synchronized (starts)
			{
				return List.copyOf(startTimes.getOrDefault(command, List.of()));
			}
		}

		/**
		 * Returns whether the wait destroyed a run of a command.
		 *
		 * @param command the command
		 * @return {@code true} if any of the command's runs was destroyed
		 */
		boolean destroyed(String command)
		{
			synchronized (starts)
			{
				return started.getOrDefault(command, List.of()).stream().anyMatch(process -> process.destroyed);
			}
		}

		/**
		 * Returns whether the wait closed every run's retained output endpoint.
		 *
		 * @param command the command
		 * @return {@code true} if the command started and each of its output endpoints is closed
		 */
		boolean allOutputEndpointsClosed(String command)
		{
			synchronized (starts)
			{
				List<FakeProcess> runs = started.getOrDefault(command, List.of());
				return !runs.isEmpty() && runs.stream().allMatch(process -> process.output.isClosed());
			}
		}

		@Override
		public Process start(String command) throws IOException
		{
			synchronized (starts)
			{
				starts.merge(command, 1, Integer::sum);
				startTimes.computeIfAbsent(command, key -> new ArrayList<>()).add(timer.elapsed());
				FakeProcess process;
				Supplier<FakeProcess> run = repeated.get(command);
				if (run != null)
					process = run.get();
				else
				{
					Deque<FakeProcess> runs = processes.get(command);
					if (runs == null || runs.isEmpty())
						throw new AssertionError("Unexpected run of " + command);
					process = runs.removeFirst();
				}
				started.computeIfAbsent(command, key -> new ArrayList<>()).add(process);
				return process;
			}
		}
	}

	/**
	 * Verifies that stopping a command at the deadline closes its output, although a process that left the command's
	 * process tree still holds it.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the wait is interrupted
	 */
	@Test(timeOut = 8_000)
	public void closesOutputThatAnEscapedProcessHolds() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path writer = cleanup.add(Files.createTempDirectory("cat-wait-escaped-"));
			String command = EscapedWriter.start(1, writer) + "; exec sleep 30";
			ByteArrayOutputStream output = new ByteArrayOutputStream();

			new WaitUntil(text -> new ProcessBuilder("sh", "-c", text).redirectErrorStream(true).start(),
				new PrintStream(output, true, UTF_8), new PrintStream(output, true, UTF_8)).
				run(List.of("--deadline", "200ms", "--watch", command));

			requireThat(EscapedWriter.foundPipeClosed(writer), "pipeClosed").isTrue();
			EscapedWriter.foundPipeClosedLater(writer);
		}
	}

	/**
	 * A process whose output, exit status and duration a test controls.
	 */
	private static final class FakeProcess extends Process implements CommandProcessContract.Fixture
	{
		/**
		 * The longest that a delayed reader waits for the process to be destroyed.
		 */
		private static final Duration READER_WAIT = Duration.ofSeconds(10);
		/**
		 * The stable merged output endpoint that the wait reads.
		 */
		private final FakeOutputEndpoint output;
		/**
		 * The stable endpoint through which a caller writes to the child process.
		 */
		private final OutputStream childInput = OutputStream.nullOutputStream();
		/**
		 * The stable standard-error endpoint when the fake has no separate error stream.
		 */
		private final InputStream error = InputStream.nullInputStream();
		/**
		 * {@code true} if the process wrote its output but nothing can read it until the process is destroyed.
		 */
		private final CompletableFuture<Process> exit = new CompletableFuture<>();
		/**
		 * Released when the process is destroyed.
		 */
		private final CountDownLatch destroyedLatch = new CountDownLatch(1);
		/**
		 * The status published by the fixture's normal completion operation.
		 */
		private final int completionStatus;
		private volatile int status;
		/**
		 * {@code true} if the process ignores a request to stop, so that only a forced stop ends it.
		 */
		private volatile boolean ignoresStopRequest;
		/**
		 * {@code true} if the process never exits, however it is stopped.
		 */
		private volatile boolean neverExits;
		/**
		 * The processes that this process started.
		 */
		private volatile List<FakeProcessHandle> startedProcesses = List.of();
		/**
		 * Records whether a test stopped this fake process.
		 */
		volatile boolean destroyed;
		/**
		 * Records whether the process was asked to stop, as opposed to stopped forcibly.
		 */
		volatile boolean askedToStop;
		/**
		 * Runs while a caller waits a limited time for the process to exit.
		 */
		volatile Runnable whileAwaited = () ->
		{
		};

		/**
		 * Creates a process.
		 *
		 * @param output the process's combined stdout and stderr
		 * @param status the exit status
		 * @param outputUnread {@code true} if the output can be read only once the process is destroyed
		 * @param completionStatus the status the fixture publishes on normal completion
		 */
		private FakeProcess(String output, int status, boolean outputUnread, int completionStatus)
		{
			this.output = new FakeOutputEndpoint(output.getBytes(UTF_8), outputUnread, this);
			this.status = status;
			this.completionStatus = completionStatus;
		}

		/**
		 * Returns a process that has already exited.
		 *
		 * @param status the exit status
		 * @param output the process's output
		 * @return the process
		 */
		static FakeProcess exits(int status, String output)
		{
			FakeProcess process = new FakeProcess(output, status, false, status);
			process.complete(status);
			return process;
		}

		/**
		 * Returns a process that exits once a delay passes on a timer.
		 *
		 * @param timer  the timer that measures the delay
		 * @param delay  the time until the process exits
		 * @param status the exit status
		 * @param output the process's output
		 * @return the process
		 */
		static FakeProcess exitsAfter(ManualTimer timer, Duration delay, int status, String output)
		{
			FakeProcess process = new FakeProcess(output, status, false, status);
			timer.schedule(delay, () -> process.complete(status));
			return process;
		}

		/**
		 * Returns a process that runs until it is destroyed.
		 *
		 * @param output the process's output
		 * @return the process
		 */
		static FakeProcess running(String output)
		{
			return new FakeProcess(output, 143, false, 143);
		}

		/**
		 * Returns a process that ignores a request to stop, so that it runs until it is stopped forcibly.
		 *
		 * @param output   the process's output
		 * @param children the processes that it started
		 * @return the process
		 */
		static FakeProcess ignoringStopRequest(String output, FakeProcessHandle... children)
		{
			FakeProcess process = running(output);
			process.ignoresStopRequest = true;
			process.startedProcesses = List.of(children);
			return process;
		}

		/**
		 * Returns a process that does not exit however it is stopped.
		 *
		 * @param output the process's output
		 * @return the process
		 */
		static FakeProcess neverExiting(String output)
		{
			FakeProcess process = running(output);
			process.neverExits = true;
			return process;
		}

		/**
		 * Returns a live process with selected output and normal completion status.
		 *
		 * @param status the terminal status
		 * @param stdout the standard-output payload
		 * @param stderr the standard-error payload
		 * @return a live process fixture
		 */
		static FakeProcess running(int status, String stdout, String stderr)
		{
			return new FakeProcess(stdout + stderr, 143, false, status);
		}

		/**
		 * Returns a process that runs until it is destroyed and has already written its output into its pipe, which
		 * the wait's reader has not taken in. This models a reader that the operating system schedules late, as the
		 * wait would see under load: the reader takes in the pipe's content only after the process is destroyed.
		 *
		 * @param output the process's output
		 * @return the process
		 */
		static FakeProcess runningWithUnreadOutput(String output)
		{
			return new FakeProcess(output, 143, true, 143);
		}

		@Override
		public OutputStream getOutputStream()
		{
			return childInput;
		}

		@Override
		public InputStream getInputStream()
		{
			return output;
		}

		/**
		 * Blocks until the process is destroyed.
		 *
		 * @throws IOException if the process is not destroyed within {@link #READER_WAIT}
		 */
		private void awaitDestroyed() throws IOException
		{
			try
			{
				if (!destroyedLatch.await(READER_WAIT.toMillis(), TimeUnit.MILLISECONDS))
					throw new IOException("The process was not destroyed within " + READER_WAIT);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				throw new IOException("Interrupted while waiting for the process to be destroyed", e);
			}
		}

		@Override
		public InputStream getErrorStream()
		{
			return error;
		}

		@Override
		public int waitFor()
		{
			// Such a wait, which Process.close() also performs on a live process, might never return
			if (!exit.isDone() && (ignoresStopRequest || neverExits))
				throw new AssertionError("Waits without a time limit for a process that does not exit");
			exit.join();
			return status;
		}

		@Override
		public boolean waitFor(long timeout, TimeUnit unit)
		{
			whileAwaited.run();
			return exit.isDone();
		}

		@Override
		public int exitValue()
		{
			if (!exit.isDone())
				throw new IllegalThreadStateException("The process is running");
			return status;
		}

		/**
		 * Asks the process to stop and discards the output that was not read yet, as {@link Process#destroy()} does on
		 * Linux, where it closes the process's streams.
		 */
		@Override
		public void destroy()
		{
			output.close();
			stop(false);
		}

		@Override
		public Process destroyForcibly()
		{
			output.close();
			stop(true);
			return this;
		}

		/**
		 * Stops the process and leaves its output readable.
		 *
		 * @param forced {@code true} for a forced stop, which the process cannot ignore
		 */
		private void stop(boolean forced)
		{
			destroyed = true;
			if (!forced)
				askedToStop = true;
			if (neverExits || ignoresStopRequest && !forced)
				return;
			end();
		}

		/**
		 * Waits for the process to exit.
		 *
		 * @param limit the longest wait
		 * @return {@code true} if the process exited within {@code limit}
		 */
		boolean exitsWithin(Duration limit)
		{
			try
			{
				exit.get(limit.toMillis(), TimeUnit.MILLISECONDS);
				return true;
			}
			catch (TimeoutException _)
			{
				return false;
			}
			catch (InterruptedException | ExecutionException e)
			{
				throw new AssertionError(e);
			}
		}

		/**
		 * Ends the process as a stop does.
		 */
		private void end()
		{
			status = 143;
			exit.complete(this);
			destroyedLatch.countDown();
		}

		@Override
		public ProcessHandle toHandle()
		{
			return new FakeProcessHandle(1, "1", !exit.isDone(), startedProcesses.toArray(FakeProcessHandle[]::new)).
				stoppedBy(this::stop);
		}

		/**
		 * Returns this fixture's process to the live-process contract.
		 *
		 * @return this process
		 */
		@Override
		public Process process()
		{
			return this;
		}

		/**
		 * Publishes the status selected when this process fixture was created.
		 *
		 * @throws IOException if this fixture cannot be completed
		 */
		@Override
		public void complete() throws IOException
		{
			complete(completionStatus);
		}

		/**
		 * Publishes a process's terminal status.
		 *
		 * @param status the status to publish
		 */
		void complete(int status)
		{
			this.status = status;
			exit.complete(this);
		}

		@Override
		public boolean isAlive()
		{
			return !exit.isDone();
		}

		@Override
		public CompletableFuture<Process> onExit()
		{
			if (neverExits)
				return new ExpiredExit<>();
			return exit;
		}

		/**
		 * A stable process output endpoint that reports closure through its read behavior.
		 */
		private static final class FakeOutputEndpoint extends InputStream
		{
			/**
			 * The bytes written by this fake process.
			 */
			private final ByteArrayInputStream bytes;
			/**
			 * Whether this endpoint delays reads until process termination.
			 */
			private final boolean outputUnread;
			/**
			 * The process whose termination releases delayed reads.
			 */
			private final FakeProcess process;
			/**
			 * The endpoint's readable state after its owner closes it.
			 */
			private boolean closed;

			/**
			 * Creates the endpoint for one process.
			 *
			 * @param bytes the process output
			 * @param outputUnread whether reads wait until process termination
			 * @param process the process that owns this endpoint
			 */
			private FakeOutputEndpoint(byte[] bytes, boolean outputUnread, FakeProcess process)
			{
				this.bytes = new ByteArrayInputStream(bytes);
				this.outputUnread = outputUnread;
				this.process = process;
			}

			/**
			 * Indicates whether process closure closed this output endpoint.
			 *
			 * @return {@code true} if the endpoint is closed
			 */
			boolean isClosed()
			{
				return closed;
			}

			/**
			 * Returns nothing for a delayed output until the process is destroyed, as a reader that runs late sees it.
			 */
			@Override
			public int available() throws IOException
			{
				if (closed)
					throw new IOException("Stream closed");
				if (outputUnread && !process.destroyed)
					return 0;
				return bytes.available();
			}

			@Override
			public int read() throws IOException
			{
				if (closed)
					throw new IOException("Stream closed");
				awaitReadable();
				return bytes.read();
			}

			@Override
			public int read(byte[] buffer, int offset, int length) throws IOException
			{
				if (closed)
					throw new IOException("Stream closed");
				awaitReadable();
				return bytes.read(buffer, offset, length);
			}

			/**
			 * Waits until a delayed read may take the output.
			 *
			 * @throws IOException if the endpoint was closed meanwhile, which loses the unread output
			 */
			private void awaitReadable() throws IOException
			{
				if (outputUnread)
					process.awaitDestroyed();
				if (closed)
					throw new IOException("Stream closed");
			}

			@Override
			public void close()
			{
				closed = true;
			}
		}
	}
}
