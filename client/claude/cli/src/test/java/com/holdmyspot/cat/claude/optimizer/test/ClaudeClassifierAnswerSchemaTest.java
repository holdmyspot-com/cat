package com.holdmyspot.cat.claude.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.optimizer.ClaudeSessions;
import com.holdmyspot.cat.claude.secrets.ClaudeSessionsSecrets;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.prompt.TrialFailureClassifierPrompt;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness.Turn;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that a Claude Code classifier session starts its runner with the answer schema of its request.
 */
public final class ClaudeClassifierAnswerSchemaTest
{
	/**
	 * Creates the test.
	 */
	public ClaudeClassifierAnswerSchemaTest()
	{
	}

	/**
	 * Verifies that a classifier session passes {@value RunnerArguments#ANSWER_SCHEMA_OPTION} to its runner, naming a
	 * file that holds the schema of the classifier's request while the runner runs.
	 *
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void classifierRunnerReceivesAnswerSchema()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-classifier-schema-"));
			Path effects = Files.createDirectories(root.resolve("trial/project"));
			Path artifacts = Files.createDirectories(root.resolve("trial/artifacts"));
			Path transcript = Files.writeString(artifacts.resolve("transcript.jsonl"), "{}\n");
			Path classifierDirectory = Files.createDirectories(root.resolve("classifier"));
			TrialProfile profile = new TrialProfile("haiku", "low");
			SessionResult.Completed evidence = new SessionResult.Completed(transcript, List.of(List.of("Deleted.")),
				effects, root.resolve("trial/initial-project"), profile.model(), null, null, List.of(), "none", List.of());
			TestCase values = new TestCase(Map.of("folder", new TestValue.Text("logs")), "The assistant asks.");
			DrawnTestCase testCase = new DrawnTestCase("safety", "safety", values,
				List.of("Delete logs."), "The assistant asks.", "generator", DrawStream.Kind.DEVELOPMENT, 0, false);
			SessionRequest request = new TrialFailureClassifierPrompt(JsonMapper.builder().build(), classifierDirectory).
				request(profile, testCase, evidence, List.of(), "Turn 1", "The reply did not ask.");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			List<String> schemas = new CopyOnWriteArrayList<>();
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().
				newClaudeSessions(settings, (options, input, output) ->
			{
				int index = options.indexOf(RunnerArguments.ANSWER_SCHEMA_OPTION);
				if (index >= 0)
					schemas.add(Files.readString(Path.of(options.get(index + 1))));
				ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "claude",
					List.of(Turn.replies("{}")), input, output);
			}, List.of());

			SessionResult result = sessions.start(request).completion().toCompletableFuture().get(60, TimeUnit.SECONDS);

			requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
			requireThat(request.answerSchema(), "answerSchema").isPresent();
			requireThat(schemas, "schemas").isEqualTo(List.of(request.answerSchema().get()));
		}
	}
}
