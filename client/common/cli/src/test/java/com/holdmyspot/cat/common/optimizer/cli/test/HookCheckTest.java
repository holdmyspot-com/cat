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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests how {@link HookCheck} stops a hook that does not end in time.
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
	 * keep the comparison waiting, and that the comparison closes the pipe.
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

			HookCheck.comparePrepared(inspection, (builder, _, _) -> builder.start(), project, project,
				directory.resolve("home"), directory, new FakeNanoTime(Duration.ofMinutes(1)));

			requireThat(EscapedWriter.foundPipeClosed(writer), "pipeClosed").isTrue();
		}
	}

	/**
	 * Verifies that the comparison ends although the JDK's drain of an exited hook's output, which does not end while a
	 * process outside the process tree keeps writing, started before the comparison read that output.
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

				requireThat(comparison.get(8, TimeUnit.SECONDS).failures(), "failures").isEmpty();
			}
			finally
			{
				session.releasePipes();
			}
		}
	}

	/**
	 * Verifies that a hook whose output could not be read in one of the two runs is listed as not compared, not as
	 * printing no output there.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the wait for the comparison is interrupted
	 * @throws ExecutionException   if the comparison fails
	 * @throws TimeoutException     if the comparison does not end
	 */
	@Test(timeOut = 10_000)
	public void doesNotCompareOutputUnreadInOneRun()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		requireUncompared(false, true);
	}

	/**
	 * Verifies that a hook whose different outputs could be read in neither run is listed as not compared, not left out
	 * as printing the same output.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the wait for the comparison is interrupted
	 * @throws ExecutionException   if the comparison fails
	 * @throws TimeoutException     if the comparison does not end
	 */
	@Test(timeOut = 10_000)
	public void doesNotCompareOutputUnreadInBothRuns()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		requireUncompared(true, true);
	}

	/**
	 * Compares a hook that prints {@code A} in the user's sessions and {@code B} in the trial, and requires it to be
	 * listed as not compared.
	 *
	 * @param sessionUnread whether the output of the run in the user's sessions cannot be read
	 * @param trialUnread   whether the output of the trial run cannot be read
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the wait for the comparison is interrupted
	 * @throws ExecutionException   if the comparison fails
	 * @throws TimeoutException     if the comparison does not end
	 */
	private static void requireUncompared(boolean sessionUnread, boolean trialUnread)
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
				requireThat(result.report().uncompared(), "uncompared").isEqualTo(List.of("The hook"));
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
	 * Verifies that CAT asks both outputs of a run to end at the same moment, so that a run whose two outputs are stuck
	 * ends once 30 seconds have passed, not 60.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the wait for the comparison is interrupted
	 * @throws ExecutionException   if the comparison fails
	 */
	@Test(timeOut = 10_000)
	public void asksBothStreamsToEndTogether() throws IOException, InterruptedException, ExecutionException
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
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			session.exit();
			trial.holdPipesAfterExit();
			trial.exit();
			trial.whenExitStatusRead(() -> awaitPendingReads(trial));
			HookInvocation hook = new HookInvocation("The hook", List.of("hook"), Map.of(), "{}",
				Duration.ofMillis(100));
			HookInspection inspection = new HookInspection(List.of(new HookPair(hook, hook)), Optional.empty());
			FutureTask<HookCheck.Result> comparison = new FutureTask<>(() -> HookCheck.comparePrepared(inspection,
				(_, _, trialHome) ->
				{
					if (trialHome.isPresent())
						return trial;
					return session;
				}, project, project, directory.resolve("home"), directory, time));
			try
			{
				Thread.ofVirtual().start(comparison);

				List<HookRead> reads = runToEnd(comparison, time).report().slowReads().stream().
					filter(read -> read.run() == HookReport.RunKind.TRIAL).
					map(HookReport.SlowRead::read).toList();

				requireThat(reads.size(), "reads.size()").isEqualTo(2);
				Duration firstAsked = reads.get(0).endAsked().orElseThrow();
				Duration secondAsked = reads.get(1).endAsked().orElseThrow();
				requireThat(firstAsked.minus(secondAsked).abs(), "betweenRequests").isLessThan(Duration.ofSeconds(30));
				for (HookRead read : reads)
				{
					requireThat(read.end().minus(read.endAsked().orElseThrow()), "waited").
						isGreaterThanOrEqualTo(Duration.ofSeconds(30));
					requireThat(read.end().minus(firstAsked), "runWaited").isLessThan(Duration.ofSeconds(60));
				}
			}
			finally
			{
				trial.releasePipes();
			}
		}
	}

	/**
	 * Waits until the reads of both of a child's outputs wait for the child to write, so that a time limit that passes
	 * afterwards finds them stuck.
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
	 * Lets a comparison run to its end while its clock moves 1 second each 20 milliseconds.
	 *
	 * @param comparison the running comparison
	 * @param time       the comparison's clock
	 * @return the comparison's result
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the comparison fails
	 */
	private static HookCheck.Result runToEnd(FutureTask<HookCheck.Result> comparison, FakeNanoTime time)
		throws InterruptedException, ExecutionException
	{
		while (true)
		{
			time.advance(Duration.ofSeconds(1));
			try
			{
				return comparison.get(20, TimeUnit.MILLISECONDS);
			}
			catch (TimeoutException _)
			{
				// Still running
			}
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
	 * the comparison waiting no longer than the hook's time limit, and that the hook's output counts as read. The hook is
	 * a fake child that exits only once its output is being waited for, so that a stalled reading thread cannot change
	 * the result.
	 *
	 * @throws IOException          if a fixture cannot be written
	 * @throws InterruptedException if the comparison is interrupted
	 */
	@Test(timeOut = 8_000)
	public void endsAtLimitDespiteEscapedHolder() throws IOException, InterruptedException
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
				requireThat(result.report().uncompared(), "uncompared").isEmpty();
			}
			finally
			{
				escapingChild.releasePipes();
			}
		}
	}
}
