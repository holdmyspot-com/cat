package com.holdmyspot.cat.claude.optimizer.test;

import static com.holdmyspot.cat.common.optimizer.adapter.fakes.test.SessionRequestFixtures.partOf;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.optimizer.ClaudeSessions;
import com.holdmyspot.cat.claude.secrets.ClaudeSessionsSecrets;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.adapter.fakes.test.RoleRuleFixtures;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness.Turn;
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
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the options with which Claude Code's evaluator sessions launch.
 */
public final class EvaluatorLaunchTest
{
	/**
	 * The profile that the frozen evaluator was written under, which an assertion evaluator agent's resolution replaces.
	 */
	private static final TrialProfile FROZEN_PROFILE = new TrialProfile("frozen-model", "frozen-effort");

	/**
	 * Creates the test.
	 */
	public EvaluatorLaunchTest()
	{
	}

	/**
	 * Returns the resolution of each assertion evaluator agent.
	 *
	 * @return the resolutions
	 */
	@DataProvider
	public Object[][] resolutions()
	{
		return new Object[][]
			{
				{new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium")},
				{new AssertionEvaluatorTierResolution("assertion-evaluator-medium", "sonnet", "medium")},
				{new AssertionEvaluatorTierResolution("assertion-evaluator-high", "sonnet", "high")},
				{new AssertionEvaluatorTierResolution("assertion-evaluator-xhigh", "fable", "high")}
			};
	}

	/**
	 * Verifies that an evaluator that runs under an assertion evaluator agent's resolution launches with {@code --model}
	 * and {@code --effort} equal to the resolved values, and never with {@code --agent}.
	 *
	 * @param resolution the resolution of the assertion evaluator agent
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(dataProvider = "resolutions", timeOut = 120_000)
	public void launchesWithResolvedModelAndEffort(AssertionEvaluatorTierResolution resolution)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-L32
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-evaluator-launch-"));
			Path source = Files.createDirectories(root.resolve("source"));
			Path artifact = RoleRuleFixtures.write(root.resolve("artifact"));
			Files.createDirectories(artifact.resolve(".claude-plugin"));
			Files.writeString(artifact.resolve(".claude-plugin/plugin.json"), "{\"name\": \"cat\"}\n");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, root.resolve("results"),
				List::of, true, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(),
				Yielding.fileReplacer());
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			ClaudeSessions sessions = ClaudeSessionsSecrets.getClaudeSessionsAccess().
				newClaudeSessions(settings, (options, input, output) ->
			{
				arguments.add(options);
				ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "claude",
					List.of(Turn.replies("ok")), input, output);
			});
			AssertionEvaluatorProfile frozen = new AssertionEvaluatorProfile(FROZEN_PROFILE, "prompt", "rubric",
				"decision rule", "{}");
			AssertionEvaluatorProfile evaluator = frozen.withResolution(resolution);

			sessions.start(new SessionRequest(SessionRole.EVALUATOR, partOf(SessionRole.EVALUATOR), source, List.of("go"),
				List.of(), Duration.ofMinutes(5), evaluator.profile(), TestWorkspace.NONE, List.of())).completion().
				toCompletableFuture().get(60, TimeUnit.SECONDS);

			requireThat(arguments.size(), "arguments.size()").isEqualTo(1);
			List<String> options = arguments.getFirst();
			requireThat(ScriptedHarness.optionValue(options, "--model"), "model").isEqualTo(resolution.model());
			requireThat(ScriptedHarness.optionValue(options, "--effort"), "effort").isEqualTo(resolution.effort());
			requireThat(options, "options").doesNotContain("--agent");
		}
	}
}
