package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.cli.HookCheck;
import com.holdmyspot.cat.common.optimizer.port.HookInspection;
import com.holdmyspot.cat.common.optimizer.port.HookInvocation;
import com.holdmyspot.cat.common.optimizer.port.HookPair;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport;
import com.holdmyspot.cat.common.runner.HookRead;
import com.holdmyspot.cat.common.runner.fakes.test.EscapedWriter;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.runner.fakes.test.FakeNanoTime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests how {@link HookCheck} stops a hook that does not end in time, and reads what hooks print.
 */
public final class HookCheckTest
{
	/**
	 * Verifies that the error output that a hook wrote before it was stopped at its timeout, and that had not been read
	 * yet, is part of the reported failure.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(timeOut = 10_000)
	public void keepsUnreadOutputOfTimedOutHook() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli session = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli trial = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-check-"));
			Path project = Files.createDirectory(directory.resolve("project"));
			session.exit();
			trial.keepRunningWhenInputCloses();
			trial.leaveUnreadError("cannot find the hook's configuration\n");
			HookInvocation hook = new HookInvocation("The hook", List.of("hook"), Map.of(), "{}",
				Duration.ofMillis(20));
			HookInspection inspection = new HookInspection(List.of(new HookPair(hook, hook)), Optional.empty());

			HookCheck.Result result = HookCheck.comparePrepared(inspection,
				(_, _, trialHome) ->
				{
					if (trialHome.isPresent())
						return trial;
					return session;
				}, project, project, directory.resolve("home"), directory, System::nanoTime);

			requireThat(result.failures().toString(), "failures").contains("cannot find the hook's configuration");
		}
	}

	/**
	 * Verifies that a process that left a timed-out hook's process tree, and holds the hook's output open, does not
	 * keep the comparison waiting, that the hook then fails as one whose output is unfinished, and that the comparison
	 * closes the pipe once its read of the pipe returns, which it does when that process writes.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(timeOut = 8_000)
	public void endsWhileEscapedProcessHoldsOutput() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-check-"));
			Path project = Files.createDirectory(directory.resolve("project"));
			Path writer = Files.createDirectory(directory.resolve("writer"));
			HookInvocation quick = new HookInvocation("The hook", List.of("sh", "-c", "exit 0"), Map.of(), "{}",
				Duration.ofSeconds(5));
			HookInvocation hanging = new HookInvocation("The hook",
				List.of("sh", "-c", EscapedWriter.start(1, writer) + "; exec sleep 30"), Map.of(), "{}",
				Duration.ofMillis(200));
			HookInspection inspection = new HookInspection(List.of(new HookPair(quick, hanging)), Optional.empty());

			HookCheck.Result result = HookCheck.comparePrepared(inspection, (builder, _, _) -> builder.start(), project,
				project, directory.resolve("home"), directory, new FakeNanoTime(Duration.ofMinutes(1)));

			requireThat(result.unfinished(), "unfinished").
				isEqualTo(List.of("The hook did not finish its standard output in a trial's workspace"));
			// The read of the held pipe lasts until the writer writes, so only a write after this one can find it closed
			EscapedWriter.foundPipeClosed(writer);
			requireThat(EscapedWriter.foundPipeClosedLater(writer), "pipeClosed").isTrue();
		}
	}

	/**
	 * Verifies that the comparison ends although the JDK's drain of an exited hook's output, which does not end while a
	 * process outside the process tree keeps writing, started before the comparison read that output, and that the hook
	 * then fails as one whose output is unfinished.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the wait for the comparison is interrupted
	 * @throws ExecutionException   if the comparison fails
	 * @throws TimeoutException     if the comparison does not end
	 */
	@Test(timeOut = 10_000)
	public void endsWhileDrainHoldsHookOutput()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli session = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli trial = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-check-"));
			Path project = Files.createDirectory(directory.resolve("project"));
			session.drainForeverAfterExit();
			session.exit();
			trial.exit();
			HookInvocation hook = new HookInvocation("The hook", List.of("hook"), Map.of(), "{}",
				Duration.ofMillis(20));
			HookInspection inspection = new HookInspection(List.of(new HookPair(hook, hook)), Optional.empty());
			FutureTask<HookCheck.Result> comparison = new FutureTask<>(() -> HookCheck.comparePrepared(inspection,
				(_, _, trialHome) ->
				{
					if (trialHome.isPresent())
						return trial;
					return session;
				}, project, project, directory.resolve("home"), directory, new FakeNanoTime(Duration.ofMinutes(1))));
			try
			{
				Thread.ofVirtual().start(comparison);

				requireThat(comparison.get(8, TimeUnit.SECONDS).unfinished(), "unfinished").isEqualTo(List.of(
					"The hook did not finish its standard output in your sessions"));
			}
			finally
			{
				session.releasePipes();
			}
		}
	}

	/**
	 * Verifies that a hook whose output could not be read in one of the two runs fails as one whose output is
	 * unfinished, and is not compared as printing no output there.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the wait for the comparison is interrupted
	 * @throws ExecutionException   if the comparison fails
	 * @throws TimeoutException     if the comparison does not end
	 */
	@Test(timeOut = 10_000)
	public void failsHookUnfinishedInOneRun()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		requireUnfinished(false, true, "The hook did not finish its standard output in a trial's workspace");
	}

	/**
	 * Verifies that a hook whose different outputs could be read in neither run fails as one whose output is
	 * unfinished, and does not pass as printing the same output.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the wait for the comparison is interrupted
	 * @throws ExecutionException   if the comparison fails
	 * @throws TimeoutException     if the comparison does not end
	 */
	@Test(timeOut = 10_000)
	public void failsHookUnfinishedInBothRuns()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		requireUnfinished(true, true, "The hook did not finish its standard output in your sessions, and its " +
			"standard output in a trial's workspace");
	}

	/**
	 * Compares a hook that prints {@code A} in the user's sessions and {@code B} in the trial, and requires it to fail
	 * as one whose output is unfinished without being compared.
	 *
	 * @param sessionUnread whether the output of the run in the user's sessions cannot be read
	 * @param trialUnread   whether the output of the trial run cannot be read
	 * @param unfinished    the expected description of the unfinished output
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the wait for the comparison is interrupted
	 * @throws ExecutionException   if the comparison fails
	 * @throws TimeoutException     if the comparison does not end
	 */
	private static void requireUnfinished(boolean sessionUnread, boolean trialUnread, String unfinished)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli session = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli trial = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-check-"));
			Path project = Files.createDirectory(directory.resolve("project"));
			session.emit("A");
			trial.emit("B");
			if (sessionUnread)
				session.drainForeverAfterExit();
			if (trialUnread)
				trial.drainForeverAfterExit();
			session.exit();
			trial.exit();
			HookInvocation hook = new HookInvocation("The hook", List.of("hook"), Map.of(), "{}",
				Duration.ofMillis(20));
			HookInspection inspection = new HookInspection(List.of(new HookPair(hook, hook)), Optional.empty());
			FutureTask<HookCheck.Result> comparison = new FutureTask<>(() -> HookCheck.comparePrepared(inspection,
				(_, _, trialHome) ->
				{
					if (trialHome.isPresent())
						return trial;
					return session;
				}, project, project, directory.resolve("home"), directory, new FakeNanoTime(Duration.ofMinutes(1))));
			try
			{
				Thread.ofVirtual().start(comparison);

				HookCheck.Result result = comparison.get(8, TimeUnit.SECONDS);
				requireThat(result.unfinished(), "unfinished").isEqualTo(List.of(unfinished));
				requireThat(result.report().differences(), "differences").isEmpty();
			}
			finally
			{
				session.releasePipes();
				trial.releasePipes();
			}
		}
	}

	/**
	 * Verifies that a read of output that a process holds for more than 1 second after the hook exits, and then closes,
	 * is recorded with the hook, the run, the stream and the read's times, and that quick reads are not recorded.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(timeOut = 10_000)
	public void recordsSlowReadOfHeldOutput() throws IOException, InterruptedException
	{
		// Requirement: R-I254
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli session = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli trial = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-check-"));
			Path project = Files.createDirectory(directory.resolve("project"));
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			session.emit("done");
			session.exit();
			trial.holdPipesAfterExit();
			trial.emit("done");
			trial.closeError();
			trial.exit();
			trial.whenExitStatusRead(() -> closeOutputLater(trial, time, Duration.ofMillis(1_500)));
			HookInvocation hook = new HookInvocation("The hook", List.of("hook"), Map.of(), "{}",
				Duration.ofSeconds(5));
			HookInspection inspection = new HookInspection(List.of(new HookPair(hook, hook)), Optional.empty());

			HookCheck.Result result = HookCheck.comparePrepared(inspection, (_, _, trialHome) ->
			{
				if (trialHome.isPresent())
					return trial;
				return session;
			}, project, project, directory.resolve("home"), directory, time);

			requireThat(result.report().differences(), "differences").isEmpty();
			requireThat(result.report().slowReads(), "slowReads").isEqualTo(List.of(new HookReport.SlowRead("The hook",
				true, HookReport.RunKind.TRIAL, HookReport.StreamKind.OUTPUT, Duration.ofSeconds(5),
				new HookRead(Optional.of(Duration.ZERO), Duration.ZERO, Optional.of(Duration.ZERO), Optional.empty(),
					Duration.ofMillis(1_500), HookRead.EndedBy.CLOSED, Optional.empty(), Optional.empty()))));
		}
	}

	/**
	 * Closes the output of an exited child once its error output was read and its standard output is being waited for,
	 * after moving the time on.
	 *
	 * @param child the child
	 * @param time  the clock
	 * @param delay how far the time moves before the output closes
	 */
	private static void closeOutputLater(FakeHarnessCli child, FakeNanoTime time, Duration delay)
	{
		try
		{
			requireThat(child.awaitErrorClosed(Duration.ofSeconds(5)), "errorClosed").isTrue();
			requireThat(child.awaitPendingRead(Duration.ofSeconds(5)), "readPending").isTrue();
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
		}
		time.advance(delay);
		child.closeOutput();
	}

	/**
	 * Verifies that each time of a read counts from the start of its own hook: the clock moves before the hook starts,
	 * and then between the start, each reader's hold of its pipe, the last output, the exit and the end of each read.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(timeOut = 10_000)
	public void countsReadTimesFromHookStart() throws IOException, InterruptedException
	{
		// Requirement: R-I254
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli session = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli trial = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-check-"));
			Path project = Files.createDirectory(directory.resolve("project"));
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			session.emit("done");
			session.printError("warned\n");
			session.exit();
			trial.holdPipesAfterExit();
			trial.keepRunningWhenInputCloses();
			trial.whenOutputOpened(() -> time.advance(Duration.ofMillis(10)));
			trial.whenErrorOpened(() -> time.advance(Duration.ofMillis(20)));
			trial.whenExitAwaited(() -> exitAfterOutput(trial, time));
			trial.whenExitStatusRead(() -> closeStreamsApart(trial, time));
			HookInvocation hook = new HookInvocation("The hook", List.of("hook"), Map.of(), "{}",
				Duration.ofSeconds(5));
			HookInspection inspection = new HookInspection(List.of(new HookPair(hook, hook)), Optional.empty());

			HookCheck.Result result = HookCheck.comparePrepared(inspection, (_, _, trialHome) ->
			{
				if (trialHome.isEmpty())
					return session;
				// Time that passes before the hook starts is not part of its reads
				time.advance(Duration.ofSeconds(7));
				return trial;
			}, project, project, directory.resolve("home"), directory, time);

			requireThat(result.report().slowReads(), "slowReads").isEqualTo(List.of(
				new HookReport.SlowRead("The hook", true, HookReport.RunKind.TRIAL, HookReport.StreamKind.OUTPUT,
					Duration.ofSeconds(5), new HookRead(Optional.of(Duration.ofMillis(10)), Duration.ofMillis(120),
						Optional.of(Duration.ofMillis(70)), Optional.empty(), Duration.ofMillis(1_220),
						HookRead.EndedBy.CLOSED, Optional.empty(), Optional.empty())),
				new HookReport.SlowRead("The hook", true, HookReport.RunKind.TRIAL, HookReport.StreamKind.ERROR,
					Duration.ofSeconds(5), new HookRead(Optional.of(Duration.ofMillis(30)), Duration.ofMillis(120),
						Optional.of(Duration.ofMillis(70)), Optional.empty(), Duration.ofMillis(1_250),
						HookRead.EndedBy.CLOSED, Optional.empty(), Optional.empty()))));
		}
	}

	/**
	 * Makes a child whose pipes stay open print on both outputs 40 milliseconds later, and exit 50 milliseconds after
	 * both were read.
	 *
	 * @param child the child
	 * @param time  the clock
	 */
	private static void exitAfterOutput(FakeHarnessCli child, FakeNanoTime time)
	{
		time.advance(Duration.ofMillis(40));
		child.emit("done");
		child.printError("warned\n");
		child.exit();
		// A read waits again only once it has handed over what it read before
		awaitPendingReads(child);
		time.advance(Duration.ofMillis(50));
	}

	/**
	 * Closes an exited child's standard output 1.1 seconds later, and its standard error 30 milliseconds after that
	 * output was read to its end.
	 *
	 * @param child the child
	 * @param time  the clock
	 */
	private static void closeStreamsApart(FakeHarnessCli child, FakeNanoTime time)
	{
		time.advance(Duration.ofMillis(1_100));
		child.closeOutput();
		try
		{
			requireThat(child.awaitOutputClosed(Duration.ofSeconds(5)), "outputClosed").isTrue();
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
		}
		time.advance(Duration.ofMillis(30));
		child.closeError();
	}

	/**
	 * Verifies that for a hook stopped at its time limit, the exit of a read is when CAT saw the stopped hook end, and
	 * the request to end the read is when CAT was about to stop it.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the wait for the comparison is interrupted
	 * @throws ExecutionException   if the comparison fails
	 * @throws TimeoutException     if the comparison does not end
	 */
	@Test(timeOut = 10_000)
	public void recordsExitOfHookStoppedAtTimeLimit()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I254
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli session = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli trial = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-check-"));
			Path project = Files.createDirectory(directory.resolve("project"));
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			session.emit("done");
			session.exit();
			trial.keepRunningWhenInputCloses();
			trial.outlastTimedWaits();
			// The output's reader is held up, so that its read is still open after the hook was stopped
			trial.stallReads();
			trial.emit("done");
			trial.whenExitAwaited(() -> time.advance(Duration.ofMillis(40)));
			trial.whenExited(() -> time.advance(Duration.ofMillis(60)));
			HookInvocation hook = new HookInvocation("The hook", List.of("hook"), Map.of(), "{}",
				Duration.ofSeconds(5));
			HookInspection inspection = new HookInspection(List.of(new HookPair(hook, hook)), Optional.empty());
			AtomicReference<Thread> comparing = new AtomicReference<>();
			CountDownLatch exitSeen = new CountDownLatch(1);
			// The first time that the comparison's thread reads after the hook ended is when it saw the end
			LongSupplier nanoTime = () ->
			{
				long now = time.getAsLong();
				if (Thread.currentThread() == comparing.get() && !trial.isAlive())
					exitSeen.countDown();
				return now;
			};
			FutureTask<HookCheck.Result> comparison = new FutureTask<>(() -> HookCheck.comparePrepared(inspection,
				(_, _, trialHome) ->
				{
					if (trialHome.isPresent())
						return trial;
					return session;
				}, project, project, directory.resolve("home"), directory, nanoTime));
			try
			{
				comparing.set(Thread.ofVirtual().unstarted(comparison));
				comparing.get().start();
				requireThat(exitSeen.await(5, TimeUnit.SECONDS), "exitSeen").isTrue();
				requireThat(trial.awaitErrorClosed(Duration.ofSeconds(5)), "errorReadEnded").isTrue();
				time.advance(Duration.ofSeconds(2));
				trial.resumeReads();

				List<HookReport.SlowRead> slowReads = comparison.get(5, TimeUnit.SECONDS).report().slowReads();

				requireThat(slowReads.stream().map(HookReport.SlowRead::read).toList(), "reads").isEqualTo(List.of(
					new HookRead(Optional.of(Duration.ZERO), Duration.ofMillis(100),
						Optional.of(Duration.ofMillis(2_100)), Optional.of(Duration.ofMillis(40)),
						Duration.ofMillis(2_100), HookRead.EndedBy.CLOSED, Optional.empty(), Optional.empty())));
			}
			finally
			{
				trial.resumeReads();
			}
		}
	}

	/**
	 * Verifies that CAT asks both outputs of a run to end at the same moment, so that a run whose two outputs are stuck
	 * ends once 30 seconds have passed, not 60: both are asked before either ends, and 31 seconds on the clock end both.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the wait for the comparison is interrupted
	 * @throws ExecutionException   if the comparison fails
	 * @throws TimeoutException     if the comparison does not end
	 */
	@Test(timeOut = 10_000)
	public void asksBothStreamsToEndTogether()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I254
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli session = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli trial = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-check-"));
			Path project = Files.createDirectory(directory.resolve("project"));
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			session.exit();
			trial.holdPipesAfterExit();
			trial.exit();
			AtomicReference<Thread> comparing = new AtomicReference<>();
			Set<Thread> limitCheckers = ConcurrentHashMap.newKeySet();
			CountDownLatch bothAsked = new CountDownLatch(2);
			trial.whenExitStatusRead(() ->
			{
				awaitPendingReads(trial);
				comparing.set(Thread.currentThread());
			});
			// A thread that waits for a read reads the clock only once the read was asked to end, to learn whether it may
			// give up on it, so two such threads besides the comparison's own mean that both reads were asked
			LongSupplier nanoTime = () ->
			{
				long now = time.getAsLong();
				Thread current = Thread.currentThread();
				if (comparing.get() != null && current != comparing.get() && limitCheckers.add(current))
					bothAsked.countDown();
				return now;
			};
			HookInvocation hook = new HookInvocation("The hook", List.of("hook"), Map.of(), "{}",
				Duration.ofMillis(100));
			HookInspection inspection = new HookInspection(List.of(new HookPair(hook, hook)), Optional.empty());
			FutureTask<HookCheck.Result> comparison = new FutureTask<>(() -> HookCheck.comparePrepared(inspection,
				(_, _, trialHome) ->
				{
					if (trialHome.isPresent())
						return trial;
					return session;
				}, project, project, directory.resolve("home"), directory, nanoTime));
			try
			{
				Thread.ofVirtual().start(comparison);
				requireThat(bothAsked.await(5, TimeUnit.SECONDS), "bothAsked").isTrue();
				time.advance(Duration.ofSeconds(31));

				List<HookRead> reads = comparison.get(5, TimeUnit.SECONDS).report().slowReads().stream().
					filter(read -> read.run() == HookReport.RunKind.TRIAL).
					map(HookReport.SlowRead::read).toList();

				requireThat(reads.size(), "reads.size()").isEqualTo(2);
				for (HookRead read : reads)
				{
					requireThat(read.endAsked(), "endAsked").isEqualTo(Optional.of(Duration.ZERO));
					requireThat(read.end(), "end").isEqualTo(Duration.ofSeconds(31));
					requireThat(read.endedBy(), "endedBy").isEqualTo(HookRead.EndedBy.ABANDONED);
				}
			}
			finally
			{
				trial.releasePipes();
			}
		}
	}

	/**
	 * Waits until the reads of both of an exited child's outputs wait for the child to write. A read waits only once
	 * what was read before it was handed over, and a time limit that passes afterwards finds both reads stuck.
	 *
	 * @param child the child
	 */
	private static void awaitPendingReads(FakeHarnessCli child)
	{
		try
		{
			requireThat(child.awaitPendingRead(Duration.ofSeconds(5)), "outputReadPending").isTrue();
			requireThat(child.awaitPendingErrorRead(Duration.ofSeconds(5)), "errorReadPending").isTrue();
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Verifies that output that a hook's background child prints after the hook exits counts in the comparison.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(timeOut = 10_000)
	public void comparesLateOutputOfBackgroundChild() throws IOException, InterruptedException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Needs a POSIX shell");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-check-"));
			Path project = Files.createDirectory(directory.resolve("project"));
			HookInvocation silent = new HookInvocation("The hook", List.of("sh", "-c", "echo early"), Map.of(), "{}",
				Duration.ofSeconds(5));
			HookInvocation late = new HookInvocation("The hook",
				List.of("sh", "-c", "sleep 0.2; echo early; (sleep 0.1; echo late) &"), Map.of(), "{}",
				Duration.ofSeconds(5));
			HookInspection inspection = new HookInspection(List.of(new HookPair(silent, late)), Optional.empty());

			HookCheck.Result result = HookCheck.comparePrepared(inspection, (builder, _, _) -> builder.start(), project,
				project, directory.resolve("home"), directory, System::nanoTime);

			requireThat(result.report().differences().toString(), "differences").contains("late");
		}
	}

	/**
	 * Verifies that a process that left the process tree of a hook that exited, and holds the hook's output open, keeps
	 * the comparison waiting no longer than the time limits, and that the hook fails as one whose output is unfinished.
	 * The hook is a fake child that exits only once its output is being waited for, so that a stalled reading thread
	 * cannot change the result.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(timeOut = 8_000)
	public void failsHookWhoseOutputStaysOpen() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli quickChild = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli escapingChild = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-check-"));
			Path project = Files.createDirectory(directory.resolve("project"));
			quickChild.emit("done");
			quickChild.exit();
			escapingChild.holdPipesAfterExit();
			escapingChild.keepRunningWhenInputCloses();
			escapingChild.exitWhenAwaited();
			escapingChild.emit("done");
			HookInvocation quick = new HookInvocation("The hook", List.of("quick"), Map.of(), "{}",
				Duration.ofSeconds(5));
			HookInvocation escaping = new HookInvocation("The hook", List.of("escaping"), Map.of(), "{}",
				Duration.ofMillis(100));
			HookInspection inspection = new HookInspection(List.of(new HookPair(quick, escaping)), Optional.empty());

			try
			{
				HookCheck.Result result = HookCheck.comparePrepared(inspection, (builder, _, _) ->
				{
					if (builder.command().equals(quick.command()))
						return quickChild;
					return escapingChild;
				}, project, project, directory.resolve("home"), directory, new FakeNanoTime(Duration.ofMinutes(1)));

				requireThat(result.failures(), "failures").isEmpty();
				requireThat(result.report().differences(), "differences").isEmpty();
				requireThat(result.unfinished(), "unfinished").isEqualTo(List.of(
					"The hook did not finish its standard output and standard error in a trial's workspace"));
			}
			finally
			{
				escapingChild.releasePipes();
			}
		}
	}
}
