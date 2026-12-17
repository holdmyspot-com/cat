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
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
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
 * Tests the options with which Claude Code's optimizer role sessions launch.
 */
public final class RoleAgentLaunchTest
{
	/**
	 * Creates the test.
	 */
	public RoleAgentLaunchTest()
	{
	}

	/**
	 * Returns each optimizer role that runs under a role agent, with the resolution of its agent.
	 *
	 * @return the role and the resolution of its agent
	 */
	@DataProvider
	public Object[][] roles()
	{
		return new Object[][]
			{
				{SessionRole.TRIAL_FAILURE_CLASSIFIER,
					new RoleAgentResolution("trial-failure-classifier-low", "haiku", "medium")},
				{SessionRole.PROMPT_APPROACH_RANKER, new RoleAgentResolution("prompt-approach-ranker", "haiku", "medium")},
				{SessionRole.PROMPT_AUTHOR, new RoleAgentResolution("prompt-author", "sonnet", "high")},
				{SessionRole.CONTRACT_AUTHOR, new RoleAgentResolution("contract-author", "sonnet", "high")},
				{SessionRole.EVALUATOR_TRIALS_AUTHOR, new RoleAgentResolution("contract-author", "sonnet", "high")},
				{SessionRole.ASSERTION_REWRITER, new RoleAgentResolution("contract-author", "sonnet", "high")},
				{SessionRole.ALTERED_TEXT_AUTHOR, new RoleAgentResolution("contract-author", "sonnet", "high")},
				{SessionRole.EVALUATOR_REFUSAL_ANALYST,
					new RoleAgentResolution("evaluator-refusal-analyst", "sonnet", "high")}
			};
	}

	/**
	 * Verifies that a role that runs under its role agent's resolution launches with {@code --model} and
	 * {@code --effort} equal to the resolved values, and never with {@code --agent}.
	 *
	 * @param role the role of the session
	 * @param resolution the resolution of the role's agent
	 * @throws IOException          if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(dataProvider = "roles", timeOut = 120_000)
	public void launchesWithResolvedModelAndEffort(SessionRole role, RoleAgentResolution resolution)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-E27
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-role-launch-"));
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
			sessions.start(new SessionRequest(role, partOf(role), source, List.of("go"), List.of(), Duration.ofMinutes(5),
				resolution.profile(), TestWorkspace.NONE, List.of())).completion().
				toCompletableFuture().get(60, TimeUnit.SECONDS);

			requireThat(arguments.size(), "arguments.size()").isEqualTo(1);
			List<String> options = arguments.getFirst();
			requireThat(ScriptedHarness.optionValue(options, "--model"), "model").isEqualTo(resolution.model());
			requireThat(ScriptedHarness.optionValue(options, "--effort"), "effort").isEqualTo(resolution.effort());
			requireThat(options, "options").doesNotContain("--agent");
		}
	}
}
