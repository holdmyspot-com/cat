package com.holdmyspot.cat.common.optimizer.adapter.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness.Turn;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.testng.annotations.Test;

/**
 * Tests that a session whose request carries an answer schema starts its runner with the option that names a file
 * holding that schema.
 */
public final class AnswerSchemaSessionTest
{
	private static final TrialProfile PROFILE = new TrialProfile("model-a", "low");
	private static final Duration LIMIT = Duration.ofMinutes(5);
	private static final String SCHEMA = "{\"type\":\"object\",\"required\":[\"assertions\"]}";

	/**
	 * Creates the test fixture.
	 */
	public AnswerSchemaSessionTest()
	{
	}

	/**
	 * Verifies that an evaluator session whose request carries an answer schema passes
	 * {@value RunnerArguments#ANSWER_SCHEMA_OPTION} to its runner, naming a file that holds the schema while the runner
	 * runs, and that a session without one passes nothing.
	 *
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void passesAnswerSchemaToRunner()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I220
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
			Path source = Files.createDirectories(root.resolve("source"));
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			List<String> schemas = new CopyOnWriteArrayList<>();
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			TestSessions sessions = new TestSessions(settings, (options, input, output) ->
			{
				arguments.add(options);
				int index = options.indexOf(RunnerArguments.ANSWER_SCHEMA_OPTION);
				if (index >= 0)
					schemas.add(Files.readString(Path.of(options.get(index + 1))));
				ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), TestSessions.HARNESS,
					List.of(Turn.replies("{}")), input, output);
			});
			SessionRequest free = new SessionRequest(SessionRole.EVALUATOR, Part.HELD_OUT, source, List.of("decide"),
				List.of(), LIMIT, PROFILE);

			sessions.start(free).completion().toCompletableFuture().get(60, TimeUnit.SECONDS);
			sessions.start(free.withAnswerSchema(SCHEMA)).completion().toCompletableFuture().get(60, TimeUnit.SECONDS);

			requireThat(arguments.get(0), "without").doesNotContain(RunnerArguments.ANSWER_SCHEMA_OPTION);
			requireThat(arguments.get(1), "with").contains(RunnerArguments.ANSWER_SCHEMA_OPTION);
			requireThat(schemas, "schemas").isEqualTo(List.of(SCHEMA));
		}
	}
}
