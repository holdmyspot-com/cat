package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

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
}
