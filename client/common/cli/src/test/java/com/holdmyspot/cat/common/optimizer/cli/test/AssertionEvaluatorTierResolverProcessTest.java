package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.cli.AssertionEvaluatorTierResolver;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import org.testng.annotations.Test;

/**
 * Tests the resolver that {@link AssertionEvaluatorTierResolver#installed} returns, which starts the harness's runner
 * launcher as a process.
 */
public final class AssertionEvaluatorTierResolverProcessTest
{
	/**
	 * Creates the test.
	 */
	public AssertionEvaluatorTierResolverProcessTest()
	{
	}

	/**
	 * Verifies that the resolver starts the artifact's runner launcher with {@code --resolve-profile}, the artifact and
	 * the agent, and reads the model and effort that the launcher prints.
	 *
	 * @throws IOException if the test's files cannot be written or the launcher cannot run
	 * @throws InterruptedException if the thread is interrupted while the launcher runs
	 */
	@Test
	public void resolvesThroughTheLauncher() throws IOException, InterruptedException
	{
		// Requirement: R-L32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = launcher(cleanup);
			AssertionEvaluatorTierResolver resolver = AssertionEvaluatorTierResolver.installed(artifact,
				Harness.CLAUDE, Yielding.executableFiles());

			Optional<AssertionEvaluatorTierResolution> resolution = resolver.resolve("assertion-evaluator-low");

			requireThat(resolution, "resolution").isEqualTo(Optional.of(
				new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium")));
		}
	}

	/**
	 * Verifies that a launcher that exits with the absent-agent status makes the resolver report no such agent.
	 *
	 * @throws IOException if the test's files cannot be written or the launcher cannot run
	 * @throws InterruptedException if the thread is interrupted while the launcher runs
	 */
	@Test
	public void absentAgentResolvesToNothing() throws IOException, InterruptedException
	{
		// Requirement: R-L32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = launcher(cleanup);
			AssertionEvaluatorTierResolver resolver = AssertionEvaluatorTierResolver.installed(artifact,
				Harness.CLAUDE, Yielding.executableFiles());

			requireThat(resolver.resolve("gone"), "resolution").isEqualTo(Optional.empty());
		}
	}

	/**
	 * Verifies that a launcher that fails for another reason fails the resolution with what it printed to stderr.
	 *
	 * @throws IOException if the test's files cannot be written
	 */
	@Test
	public void failedLauncherFailsResolution() throws IOException
	{
		// Requirement: R-L32
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path artifact = launcher(cleanup);
			AssertionEvaluatorTierResolver resolver = AssertionEvaluatorTierResolver.installed(artifact,
				Harness.CLAUDE, Yielding.executableFiles());

			IOException failure = expectThrows(IOException.class, () -> resolver.resolve("broken"));

			requireThat(failure.getMessage(), "message").contains("oops");
		}
	}

	/**
	 * Writes an artifact whose {@code claude-runner} launcher answers {@code --resolve-profile} for the agent that is
	 * its fifth argument: {@code gone} has no definition, {@code broken} fails, and any other agent resolves to
	 * {@code haiku} at {@code medium}.
	 *
	 * @param cleanup removes the artifact
	 * @return the artifact
	 * @throws IOException if the artifact cannot be written
	 */
	private static Path launcher(TemporaryDirectories cleanup) throws IOException
	{
		Path artifact = cleanup.add(Files.createTempDirectory("evaluator-artifact-")).toAbsolutePath();
		Path bin = Files.createDirectories(artifact.resolve("bin"));
		if (Platform.current().isWindows())
		{
			Files.writeString(bin.resolve("claude-runner.cmd"), """
				@echo off\r
				if "%5"=="gone" exit /b 3\r
				if "%5"=="broken" (echo oops 1>&2 & exit /b 1)\r
				echo harness=claude\r
				echo owner=agent:%5\r
				echo model=haiku\r
				echo effort=medium\r
				""");
		}
		else
		{
			Path script = Files.writeString(bin.resolve("claude-runner"), """
				#!/bin/sh
				if [ "$1" != "--resolve-profile" ] || [ "$2" != "--artifact" ] || [ "$4" != "--agent" ]; then
				  echo "unexpected arguments: $*" >&2
				  exit 2
				fi
				if [ "$3" != "%s" ]; then
				  echo "unexpected artifact: $3" >&2
				  exit 2
				fi
				if [ "$5" = "gone" ]; then exit 3; fi
				if [ "$5" = "broken" ]; then echo oops >&2; exit 1; fi
				echo harness=claude
				echo owner=agent:$5
				echo model=haiku
				echo effort=medium
				""".formatted(artifact));
			requireThat(script.toFile().setExecutable(true, false), "executable").isTrue();
		}
		return artifact;
	}

	/**
	 * Verifies that the resolver reads the profile that the launcher printed although a process outside its process
	 * tree still holds both pipes open, and that it stops reading them.
	 *
	 * @throws IOException          if the process cannot be closed
	 * @throws ExecutionException   if the launcher cannot be run
	 * @throws InterruptedException if a wait is interrupted
	 * @throws TimeoutException     if the resolver does not return
	 */
	@Test
	public void resolvesWhilePipesStayOpen()
		throws IOException, ExecutionException, InterruptedException, TimeoutException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli process = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-tier-resolver-"));
			process.holdPipesAfterExit();
			process.emit("owner=agent:assertion-evaluator-low", "model=haiku", "effort=medium");
			process.exit();
			try
			{
				Optional<AssertionEvaluatorTierResolution> resolution = BoundedCall.run(() ->
					starting(artifact, process).resolve("assertion-evaluator-low"));

				requireThat(resolution, "resolution").isEqualTo(Optional.of(
					new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium")));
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
	 * Verifies that a launcher that does not end in time and cannot be stopped fails the resolution, instead of leaving
	 * it to wait for the launcher's output.
	 *
	 * @throws IOException if the process cannot be closed
	 */
	@Test
	public void failsWhenLauncherSurvivesItsStop() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli process = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-tier-resolver-"));
			process.holdPipesAfterExit();
			process.outlastTimedWaits();
			process.surviveStops();
			try
			{
				ExecutionException failure = expectThrows(ExecutionException.class, () -> BoundedCall.run(() ->
					starting(artifact, process).resolve("assertion-evaluator-low")));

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
	 * Verifies that an interrupted resolution stops the launcher and returns, instead of waiting for the launcher's
	 * output.
	 *
	 * @throws IOException if the process cannot be closed
	 */
	@Test
	public void interruptStopsLauncher() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			FakeHarnessCli process = new FakeHarnessCli(_ ->
			{
			}))
		{
			Path artifact = cleanup.add(Files.createTempDirectory("cat-tier-resolver-"));
			process.holdPipesAfterExit();
			try
			{
				ExecutionException failure = expectThrows(ExecutionException.class, () -> BoundedCall.run(() ->
				{
					Thread.currentThread().interrupt();
					return starting(artifact, process).resolve("assertion-evaluator-low");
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
	 * Returns a resolver that starts a given process in place of the artifact's launcher.
	 *
	 * @param artifact the artifact's directory
	 * @param process  the process
	 * @return the resolver
	 */
	private static AssertionEvaluatorTierResolver starting(Path artifact, Process process)
	{
		return AssertionEvaluatorTierResolver.installed(artifact, Harness.CLAUDE,
			ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {}, new ManualClock(Instant.EPOCH),
				_ -> process));
	}
}
