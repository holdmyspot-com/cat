package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.cli.HookCheck;
import com.holdmyspot.cat.common.optimizer.port.HookInspection;
import com.holdmyspot.cat.common.optimizer.port.HookInvocation;
import com.holdmyspot.cat.common.optimizer.port.HookPair;
import com.holdmyspot.cat.common.runner.fakes.test.EscapedWriter;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;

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
				}, project, project, directory.resolve("home"), directory);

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
				directory.resolve("home"), directory);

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
				}, project, project, directory.resolve("home"), directory));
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
				}, project, project, directory.resolve("home"), directory));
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
				project, directory.resolve("home"), directory);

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
				}, project, project, directory.resolve("home"), directory);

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
