package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.secrets.HarnessProcessTerminationAccess.DescendantWait;
import com.holdmyspot.cat.common.secrets.HarnessProcessTerminationSecrets;
import com.holdmyspot.cat.common.test.ChildJvm;
import com.holdmyspot.cat.common.test.FakeProcess;
import com.holdmyspot.cat.common.test.FakeProcessHandle;
import com.holdmyspot.cat.common.test.WaitUntilCommandProcess;
import org.testng.SkipException;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Tests that a terminated nested session's process tree stops, using fake processes, and that the output of a real
 * child process stays readable after the stops that promise it.
 */
public final class HarnessProcessTerminationTest
{
	/**
	 * Creates the test fixture.
	 */
	public HarnessProcessTerminationTest()
	{
	}

	/**
	 * Verifies that ending a nested session stops its process, children and grandchildren.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	public void terminatesVisibleChildren() throws IOException
	{
		FakeProcessHandle grandchild = new FakeProcessHandle(3, "1", true);
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true, grandchild);
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true, child);

		HarnessProcessTermination.terminate(new FakeProcess(parent), "harness");

		requireThat(parent.isAlive(), "parent.alive").isFalse();
		requireThat(child.isAlive(), "child.alive").isFalse();
		requireThat(grandchild.isAlive(), "grandchild.alive").isFalse();
	}

	/**
	 * Verifies that ending a nested session returns only once its children and grandchildren have exited, not merely
	 * once they were asked to stop: until then, a child keeps its working directory open, which on Windows cannot be
	 * deleted.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	public void terminateWaitsForDescendants() throws IOException
	{
		FakeProcessHandle grandchild = new FakeProcessHandle(3, "1", true).exitingWhenAwaited();
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true, grandchild).exitingWhenAwaited();
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true, child);

		HarnessProcessTermination.terminate(new FakeProcess(parent), "harness");

		requireThat(child.isAlive(), "child.alive").isFalse();
		requireThat(grandchild.isAlive(), "grandchild.alive").isFalse();
	}

	/**
	 * Verifies that a forced stop returns only once the process's children have exited, including one that the process
	 * started after its children were first listed.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	public void forcedStopWaitsForDescendants() throws IOException
	{
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true).exitingWhenAwaited();
		FakeProcessHandle late = new FakeProcessHandle(3, "1", true).exitingWhenAwaited();
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true, child).startingWhenStopped(late);

		HarnessProcessTermination.terminateForcibly(new FakeProcess(parent), "harness");

		requireThat(parent.isAlive(), "parent.alive").isFalse();
		requireThat(child.isAlive(), "child.alive").isFalse();
		requireThat(late.isAlive(), "late.alive").isFalse();
	}

	/**
	 * Verifies that a forced stop returns only once the process has ended, not merely once its exit status is known:
	 * Windows publishes the status first, and until the process has ended, its working directory cannot be deleted.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	// The in-memory process has no streams to close
	@SuppressWarnings("PMD.CloseResource")
	public void forcedStopWaitsForProcessEnd() throws IOException
	{
		FakeProcess process = new FakeProcess(new FakeProcessHandle(1, "1", true)).endingAfterExitStatus();

		HarnessProcessTermination.terminateForcibly(process, "harness");

		requireThat(process.isAlive(), "process.alive").isFalse();
	}

	/**
	 * Verifies that ending a nested session whose process ignores the request to stop returns only once the process has
	 * ended, not merely once its exit status is known.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	// The in-memory process has no streams to close
	@SuppressWarnings("PMD.CloseResource")
	public void terminateWaitsForStubbornProcessEnd() throws IOException
	{
		FakeProcess process = new FakeProcess(new FakeProcessHandle(1, "1", true).ignoringStopRequests()).
			endingAfterExitStatus();

		HarnessProcessTermination.terminate(process, "harness");

		requireThat(process.isAlive(), "process.alive").isFalse();
	}

	/**
	 * Verifies that stopping a runner that ignores the request to stop returns only once the runner has ended, not merely
	 * once its exit status is known.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	// The in-memory process has no streams to close
	@SuppressWarnings("PMD.CloseResource")
	public void stopRunnerWaitsForStubbornRunnerEnd() throws IOException
	{
		FakeProcess runner = new FakeProcess(new FakeProcessHandle(1, "1", true).ignoringStopRequests()).
			endingAfterExitStatus();

		HarnessProcessTermination.stopRunner(runner);

		requireThat(runner.isAlive(), "runner.alive").isFalse();
	}

	/**
	 * Verifies that a forced stop by an interrupted thread still returns only once the process has ended, and leaves the
	 * thread interrupted.
	 *
	 * @throws InterruptedException if waiting for the stopping thread is interrupted
	 */
	@Test(timeOut = 10_000)
	// The in-memory process has no streams to close
	@SuppressWarnings("PMD.CloseResource")
	public void interruptedForcedStopWaitsForProcessEnd() throws InterruptedException
	{
		FakeProcess process = new FakeProcess(new FakeProcessHandle(1, "1", true)).endingAfterExitStatus();
		AtomicReference<IOException> failure = new AtomicReference<>();
		AtomicBoolean interrupted = new AtomicBoolean();
		Thread stopper = Thread.ofPlatform().start(() ->
		{
			Thread.currentThread().interrupt();
			try
			{
				HarnessProcessTermination.terminateForcibly(process, "harness");
			}
			catch (IOException e)
			{
				failure.set(e);
			}
			interrupted.set(Thread.currentThread().isInterrupted());
		});

		stopper.join();

		requireThat(failure.get(), "failure").isNull();
		requireThat(process.isAlive(), "process.alive").isFalse();
		requireThat(interrupted.get(), "interrupted").isTrue();
	}

	/**
	 * Verifies that a forced stop on Windows returns only once a child that already has an exit status has ended. Until
	 * then the child, whose exit its process handle reports, holds its working directory open.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	public void forcedStopWaitsForExitedChildEnd() throws IOException
	{
		FakeProcessHandle child = new FakeProcessHandle(2, "1", false);
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true, child);
		Set<Long> holdingFolder = ConcurrentHashMap.newKeySet();
		holdingFolder.add(child.pid());

		HarnessProcessTerminationSecrets.getHarnessProcessTerminationAccess().terminateForcibly(new FakeProcess(parent),
			"harness", Platform.WINDOWS_X64, releasing(holdingFolder));

		requireThat(holdingFolder, "holdingFolder").isEmpty();
	}

	/**
	 * Verifies that stopping a runner on Windows returns only once a child that already has an exit status has ended.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	public void stopRunnerWaitsForExitedChildEnd() throws IOException
	{
		FakeProcessHandle child = new FakeProcessHandle(2, "1", false);
		FakeProcessHandle runner = new FakeProcessHandle(1, "1", true, child);
		Set<Long> holdingFolder = ConcurrentHashMap.newKeySet();
		holdingFolder.add(child.pid());

		HarnessProcessTerminationSecrets.getHarnessProcessTerminationAccess().stopRunner(new FakeProcess(runner),
			Platform.WINDOWS_X64, releasing(holdingFolder));

		requireThat(holdingFolder, "holdingFolder").isEmpty();
	}

	/**
	 * Returns a wait that lasts until a descendant has ended, and so has released its working directory.
	 *
	 * @param holdingFolder the identifiers of the processes that hold their working directory, from which the wait
	 *                      removes the descendant that it waited for
	 * @return the wait
	 */
	private static DescendantWait releasing(Set<Long> holdingFolder)
	{
		return (processId, _, _) ->
		{
			holdingFolder.remove(processId);
			return true;
		};
	}

	/**
	 * Verifies that a forced stop on Windows reports a child that has an exit status and does not end within the time
	 * limit.
	 *
	 * @throws IOException when the child does not end, as the test expects
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "harness.*did not exit.*")
	public void forcedStopReportsUnendedChild() throws IOException
	{
		FakeProcessHandle child = new FakeProcessHandle(2, "1", false);
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true, child);

		HarnessProcessTerminationSecrets.getHarnessProcessTerminationAccess().terminateForcibly(new FakeProcess(parent),
			"harness", Platform.WINDOWS_X64, (_, _, _) -> false);
	}

	/**
	 * Verifies that stopping a runner on Windows reports a child that has an exit status and does not end within the time
	 * limit.
	 *
	 * @throws IOException when the child does not end, as the test expects
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = "The runner.*did not exit.*")
	public void stopRunnerReportsUnendedChild() throws IOException
	{
		FakeProcessHandle child = new FakeProcessHandle(2, "1", false);
		FakeProcessHandle runner = new FakeProcessHandle(1, "1", true, child);

		HarnessProcessTerminationSecrets.getHarnessProcessTerminationAccess().stopRunner(new FakeProcess(runner),
			Platform.WINDOWS_X64, (_, _, _) -> false);
	}

	/**
	 * Verifies that a forced stop on Windows waits for the child that it found, not for a later process that Windows gave
	 * the child's identifier: the wait receives the start that the child reported while it ran, although a process that
	 * has exited reports none.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	public void forcedStopWaitsForChildByStart() throws IOException
	{
		Instant start = Instant.parse("2026-12-01T10:15:30.123Z");
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true).startedAt(start);
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true, child);
		AtomicReference<Instant> awaited = new AtomicReference<>();

		HarnessProcessTerminationSecrets.getHarnessProcessTerminationAccess().terminateForcibly(new FakeProcess(parent),
			"harness", Platform.WINDOWS_X64, recordingStart(awaited));

		requireThat(awaited.get(), "awaited").isEqualTo(start);
	}

	/**
	 * Verifies that stopping a runner on Windows waits for the child that it found, not for a later process that Windows
	 * gave the child's identifier.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	public void stopRunnerWaitsForChildByStart() throws IOException
	{
		Instant start = Instant.parse("2026-12-01T10:15:30.123Z");
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true).startedAt(start);
		FakeProcessHandle runner = new FakeProcessHandle(1, "1", true, child);
		AtomicReference<Instant> awaited = new AtomicReference<>();

		HarnessProcessTerminationSecrets.getHarnessProcessTerminationAccess().stopRunner(new FakeProcess(runner),
			Platform.WINDOWS_X64, recordingStart(awaited));

		requireThat(awaited.get(), "awaited").isEqualTo(start);
	}

	/**
	 * Returns a wait for a descendant that has ended.
	 *
	 * @param awaited receives the start of the descendant that is waited for
	 * @return the wait
	 */
	private static DescendantWait recordingStart(AtomicReference<Instant> awaited)
	{
		return (_, start, _) ->
		{
			awaited.set(start);
			return true;
		};
	}

	/**
	 * Verifies that a forced stop on a platform other than Windows, where a process that has an exit status has ended,
	 * does not use the wait that only Windows offers.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	public void forcedStopElsewhereNeedsOnlyExitStatus() throws IOException
	{
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true);
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true, child);

		HarnessProcessTerminationSecrets.getHarnessProcessTerminationAccess().terminateForcibly(new FakeProcess(parent),
			"harness", Platform.LINUX_X64, (_, _, _) ->
			{
				throw new IOException("Only Windows can be asked");
			});

		requireThat(child.isAlive(), "child.alive").isFalse();
	}

	/**
	 * Verifies that a forced stop frees the working directory of a real process and of the child that it started, so
	 * that the directory can be deleted at once.
	 *
	 * @throws IOException   if the processes cannot be started or stopped, or the directory cannot be deleted
	 * @throws SkipException if the platform is not Windows, which alone refuses to delete a working directory
	 */
	@Test
	public void forcedStopFreesWorkingDirectory() throws IOException
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows refuses to delete a running process's working directory");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("stop-frees-directory-"));
			Path working = Files.createDirectory(directory.resolve("working"));
			// The command interpreter waits for the program that it starts, and both have the same working directory
			ProcessBuilder command = new ProcessBuilder("cmd.exe", "/d", "/c", "ping -n 60 127.0.0.1 >nul").
				directory(working.toFile()).redirectErrorStream(true);
			try (Process parent = command.start())
			{
				try
				{
					Pause poll = Yielding.waiting().every(Duration.ofMillis(5));
					long limit = System.nanoTime() + Duration.ofSeconds(10).toNanos();
					while (parent.descendants().findAny().isEmpty() && System.nanoTime() < limit)
						poll.pause();
					requireThat(parent.descendants().toList(), "descendants").isNotEmpty();

					HarnessProcessTermination.terminateForcibly(parent, "command");

					Files.delete(working);
				}
				finally
				{
					parent.descendants().forEach(ProcessHandle::destroyForcibly);
					parent.destroyForcibly();
				}
			}
		}
	}

	/**
	 * Verifies that ending a nested session reports a process that does not exit after it is stopped forcibly, instead
	 * of waiting for it without a time limit.
	 *
	 * @throws IOException when the process does not exit, as the test expects
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*did not exit.*")
	public void terminateBoundsWaitForExit() throws IOException
	{
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true).neverExiting();

		HarnessProcessTermination.terminate(new FakeProcess(parent), "harness");
	}

	/**
	 * Verifies that stopping a runner reports a runner that does not exit after it is stopped forcibly, instead of
	 * waiting for it without a time limit.
	 *
	 * @throws IOException when the runner does not exit, as the test expects
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*did not exit.*")
	public void stopRunnerBoundsWaitForExit() throws IOException
	{
		FakeProcessHandle runner = new FakeProcessHandle(1, "1", true).neverExiting();

		HarnessProcessTermination.stopRunner(new FakeProcess(runner));
	}

	/**
	 * Verifies that stopping a runner returns only once a child that outlives the runner and ignores the request to
	 * stop has exited.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	public void stopRunnerWaitsForStubbornChild() throws IOException
	{
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true).ignoringStopRequests().exitingWhenAwaited();
		FakeProcessHandle runner = new FakeProcessHandle(1, "1", true, child);

		HarnessProcessTermination.stopRunner(new FakeProcess(runner));

		requireThat(runner.isAlive(), "runner.alive").isFalse();
		requireThat(child.isAlive(), "child.alive").isFalse();
	}

	/**
	 * Verifies that stopping a runner from an interrupted thread stops forcibly a runner that ignores the request to
	 * stop, and reports the interruption.
	 *
	 * @throws InterruptedException if waiting for the stopping thread is interrupted
	 * @throws IOException          if the process cannot be closed
	 */
	@Test(timeOut = 10_000)
	public void interruptedStopRunnerIsForced() throws InterruptedException, IOException
	{
		try (FakeHarnessCli runner = new FakeHarnessCli(_ ->
		{
		}))
		{
			runner.ignoreNormalStops();
			AtomicReference<IOException> failure = new AtomicReference<>();
			AtomicBoolean interrupted = new AtomicBoolean();

			stopRunnerInterrupted(runner, failure, interrupted);

			requireThat(runner.isAlive(), "runner.alive").isFalse();
			requireThat(failure.get(), "failure").isNotNull();
			requireThat(interrupted.get(), "interrupted").isTrue();
		}
	}

	/**
	 * Verifies that stopping a runner from an interrupted thread stops forcibly a child that outlives the runner and
	 * ignores the request to stop.
	 *
	 * @throws InterruptedException if waiting for the stopping thread is interrupted
	 */
	@Test(timeOut = 10_000)
	public void interruptedStopRunnerStopsStubbornChild() throws InterruptedException
	{
		CountDownLatch childEnded = new CountDownLatch(1);
		// Ignores the request to stop, and its exit stays pending, so the interrupt reaches the wait for it
		FakeProcessHandle child = new FakeProcessHandle(2, "1", childEnded).stoppedBy(forced ->
		{
			if (forced)
				childEnded.countDown();
		});
		FakeProcessHandle runner = new FakeProcessHandle(1, "1", true, child);
		AtomicReference<IOException> failure = new AtomicReference<>();
		AtomicBoolean interrupted = new AtomicBoolean();

		stopRunnerInterrupted(new FakeProcess(runner), failure, interrupted);

		requireThat(child.isAlive(), "child.alive").isFalse();
		requireThat(failure.get(), "failure").isNotNull();
		requireThat(interrupted.get(), "interrupted").isTrue();
	}

	/**
	 * Stops a runner on a thread that is already interrupted, and waits for that thread.
	 *
	 * @param runner      the runner
	 * @param failure     receives the failure of the stop
	 * @param interrupted receives whether the thread is still interrupted afterwards
	 * @throws InterruptedException if waiting for the stopping thread is interrupted
	 */
	private static void stopRunnerInterrupted(Process runner, AtomicReference<IOException> failure,
		AtomicBoolean interrupted) throws InterruptedException
	{
		Thread stopper = Thread.ofPlatform().start(() ->
		{
			Thread.currentThread().interrupt();
			try
			{
				HarnessProcessTermination.stopRunner(runner);
			}
			catch (IOException e)
			{
				failure.set(e);
			}
			interrupted.set(Thread.currentThread().isInterrupted());
		});
		stopper.join();
	}

	/**
	 * Verifies that a stop requested by a thread that is already interrupted stops forcibly a process that ignores the
	 * request to stop, and reports the interruption.
	 *
	 * @throws InterruptedException if waiting for the stopping thread is interrupted
	 * @throws IOException          if the process cannot be closed
	 */
	@Test(timeOut = 10_000)
	public void interruptedStopIsForced() throws InterruptedException, IOException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.ignoreNormalStops();
			AtomicReference<IOException> failure = new AtomicReference<>();
			AtomicBoolean interrupted = new AtomicBoolean();
			Thread stopper = Thread.ofPlatform().start(() ->
			{
				Thread.currentThread().interrupt();
				stopKeepingOutput(process, failure);
				interrupted.set(Thread.currentThread().isInterrupted());
			});

			stopper.join();

			requireThat(process.isAlive(), "process.isAlive()").isFalse();
			requireThat(failure.get(), "failure").isNotNull();
			requireThat(interrupted.get(), "interrupted").isTrue();
		}
	}

	/**
	 * Verifies that an interrupt that arrives while a stop waits for a process that ignores the request to stop makes
	 * the stop forced.
	 *
	 * @throws InterruptedException if waiting for the stopping thread is interrupted
	 * @throws IOException          if the process cannot be closed
	 */
	@Test(timeOut = 10_000)
	public void interruptDuringStopForcesIt() throws InterruptedException, IOException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.ignoreNormalStops();
			// Only the interrupt ends the wait, however late this thread sends it
			process.ignoreWaitLimits();
			AtomicReference<IOException> failure = new AtomicReference<>();
			Thread stopper = Thread.ofPlatform().start(() -> stopKeepingOutput(process, failure));
			requireThat(process.awaitExitWait(Duration.ofSeconds(5)), "waiting").isTrue();

			stopper.interrupt();
			stopper.join();

			requireThat(process.isAlive(), "process.isAlive()").isFalse();
			requireThat(failure.get(), "failure").isNotNull();
		}
	}

	/**
	 * Stops a process tree, keeping its output readable.
	 *
	 * @param process the process
	 * @param failure receives the failure of the stop
	 */
	private static void stopKeepingOutput(Process process, AtomicReference<IOException> failure)
	{
		try
		{
			HarnessProcessTermination.terminateKeepingOutput(process, "harness");
		}
		catch (IOException e)
		{
			failure.set(e);
		}
	}

	/**
	 * Verifies that shutdown stops the nested session's process, children and grandchildren.
	 */
	@Test
	public void immediatelyTerminatesVisibleChildren()
	{
		FakeProcessHandle grandchild = new FakeProcessHandle(3, "1", true);
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true, grandchild);
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true, child);

		HarnessProcessTermination.terminateImmediately(new FakeProcess(parent));

		requireThat(parent.isAlive(), "parent.alive").isFalse();
		requireThat(child.isAlive(), "child.alive").isFalse();
		requireThat(grandchild.isAlive(), "grandchild.alive").isFalse();
	}

	/**
	 * Verifies that a real child process that is asked to stop leaves the output that nothing has read yet readable.
	 *
	 * @throws IOException          if the child cannot start, print or stop
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void terminateKeepsUnreadOutput() throws IOException, InterruptedException
	{
		verifyUnreadOutputSurvives(HarnessProcessTermination::terminateKeepingOutput);
	}

	/**
	 * Verifies that a real child process that is stopped forcibly leaves the output that nothing has read yet readable.
	 *
	 * @throws IOException          if the child cannot start, print or stop
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void terminateForciblyKeepsUnreadOutput() throws IOException, InterruptedException
	{
		verifyUnreadOutputSurvives(HarnessProcessTermination::terminateForciblyKeepingOutput);
	}

	/**
	 * Starts a child JVM, waits until its output is waiting to be read, stops it and then reads that output.
	 *
	 * @param termination stops the child
	 * @throws IOException          if the child cannot start, print or stop
	 * @throws InterruptedException if the thread is interrupted
	 */
	private static void verifyUnreadOutputSurvives(Termination termination) throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("stop-keeps-output-")).toAbsolutePath();
			// The child prints its line and then waits for a file that is never created
			List<String> command = ChildJvm.command(List.of("-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC",
				"-Djava.io.tmpdir=" + System.getProperty("java.io.tmpdir"), "-Duser.home="), WaitUntilCommandProcess.class,
				directory.resolve("completion").toString(), "", "", "0");
			try (Process child = new ProcessBuilder(command).redirectErrorStream(true).start())
			{
				try
				{
					Pause poll = Yielding.waiting().every(Duration.ofMillis(5));
					long limit = System.nanoTime() + Duration.ofSeconds(10).toNanos();
					while (child.getInputStream().available() == 0 && System.nanoTime() < limit)
						poll.pause();

					termination.stop(child, "child");

					requireThat(new String(child.getInputStream().readAllBytes(), UTF_8), "output").
						contains(WaitUntilCommandProcess.READY);
				}
				finally
				{
					child.destroyForcibly();
				}
			}
		}
	}

	/**
	 * Stops a process tree.
	 */
	@FunctionalInterface
	private interface Termination
	{
		/**
		 * Stops a process tree.
		 *
		 * @param process the process whose tree is stopped
		 * @param name    what the process is, for diagnostics
		 * @throws IOException if the tree cannot be stopped
		 */
		void stop(Process process, String name) throws IOException;
	}
}
