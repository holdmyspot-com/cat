package com.holdmyspot.cat.common.optimizer.adapter.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness.Turn;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.testng.annotations.Test;

/**
 * Tests that a trial whose workspace has a stub directory starts its runner with the option that names it, and that
 * the workspace that the runner receives holds the stub programs, runnable.
 */
public final class StubDirectorySessionTest
{
	private static final TrialProfile PROFILE = new TrialProfile("model-a", "low");
	private static final Duration LIMIT = Duration.ofMinutes(5);

	/**
	 * Creates the test fixture.
	 */
	public StubDirectorySessionTest()
	{
	}

	/**
	 * Verifies that a trial with a stub directory passes {@value RunnerArguments#STUB_DIRECTORY_OPTION} to its runner,
	 * after writing the stub program into the workspace as a runnable file, and that a trial without one passes
	 * nothing.
	 *
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void passesStubDirectoryToRunner()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I186
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
			Path source = Files.createDirectories(root.resolve("source"));
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			List<Boolean> runnable = new CopyOnWriteArrayList<>();
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			TestSessions sessions = new TestSessions(settings, (options, input, output) ->
			{
				arguments.add(options);
				Path workspace = Path.of(ScriptedHarness.optionValue(options, "--workspace"));
				runnable.add(PortableFiles.mode(workspace.resolve("stubs/find.cmd")).
					contains(PosixFilePermission.OWNER_EXECUTE));
				ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), TestSessions.HARNESS,
					List.of(Turn.replies("ok")), input, output);
			});
			Map<String, WorkspaceFile> files = Map.of("stubs/find.cmd", new WorkspaceFile("stubs/find.cmd", "exit 0\n"));

			sessions.start(request(source, new TestWorkspace(files, Map.<String, TestValue>of(), "done",
				Optional.empty()))).completion().toCompletableFuture().get(60, TimeUnit.SECONDS);
			sessions.start(request(source, new TestWorkspace(files, Map.<String, TestValue>of(), "done",
				Optional.of("stubs")))).completion().toCompletableFuture().get(60, TimeUnit.SECONDS);

			requireThat(arguments.get(0), "without").doesNotContain(RunnerArguments.STUB_DIRECTORY_OPTION);
			List<String> with = arguments.get(1);
			requireThat(with.get(with.indexOf(RunnerArguments.STUB_DIRECTORY_OPTION) + 1), "stubDirectory").
				isEqualTo("stubs");
			requireThat(runnable.get(1), "runnable").isTrue();
		}
	}

	/**
	 * Returns the request of a trial.
	 *
	 * @param source    the project that the trial copies
	 * @param workspace the trial's workspace files
	 * @return the request
	 */
	private static SessionRequest request(Path source, TestWorkspace workspace)
	{
		return new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT, source, List.of("go"), List.of(), LIMIT, PROFILE,
			workspace, List.of());
	}
}
