package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.optimizer.cli.AssertionEvaluatorTierResolver;
import com.holdmyspot.cat.common.optimizer.cli.RoleAgentResolver;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.port.RoleAgents;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link RoleAgentResolver}, with a fake runner, and the agent names of {@link RoleAgent}.
 */
public final class RoleAgentResolutionTest
{
	/**
	 * The artifact whose definitions the resolver reads.
	 */
	private static final Path ARTIFACT = Path.of("/artifact");

	/**
	 * Creates the test.
	 */
	public RoleAgentResolutionTest()
	{
	}

	/**
	 * Returns the ten role agents with the model and effort that a runner prints for each.
	 *
	 * @return the agent's name, model and effort in each row
	 */
	@DataProvider
	public Object[][] agents()
	{
		return new Object[][]
			{
				{"assertion-linter-low", "haiku", "medium"},
				{"assertion-linter-medium", "sonnet", "medium"},
				{"assertion-linter-high", "sonnet", "high"},
				{"trial-failure-classifier-low", "haiku", "medium"},
				{"trial-failure-classifier-medium", "sonnet", "medium"},
				{"trial-failure-classifier-high", "sonnet", "high"},
				{"prompt-approach-ranker", "haiku", "medium"},
				{"contract-author", "sonnet", "high"},
				{"prompt-author", "sonnet", "high"},
				{"evaluator-refusal-analyst", "sonnet", "high"}
			};
	}

	/**
	 * Verifies that the resolver asks the runner to resolve the role agent in the artifact, with
	 * {@code --resolve-profile}, and returns the agent's name with the model and effort that the runner printed.
	 *
	 * @param agent the agent's name
	 * @param model the model that the runner prints
	 * @param effort the effort that the runner prints
	 * @throws IOException if the fake runner fails
	 */
	@Test(dataProvider = "agents")
	public void resolvesAgentThroughRunner(String agent, String model, String effort) throws IOException
	{
		// Requirement: R-E27
		List<List<String>> commands = new ArrayList<>();
		RoleAgents resolver = new RoleAgentResolver(new AssertionEvaluatorTierResolver("claude-runner", ARTIFACT,
			command ->
			{
				commands.add(command);
				return new AssertionEvaluatorTierResolver.Output(0, "harness=claude\nowner=agent:" + agent + "\nmodel=" +
					model + "\neffort=" + effort + "\n", "");
			}));

		RoleAgentResolution resolution = resolver.resolve(agent);

		requireThat(resolution, "resolution").isEqualTo(new RoleAgentResolution(agent, model, effort));
		requireThat(commands, "commands").isEqualTo(List.of(List.of("claude-runner", "--resolve-profile", "--artifact",
			ARTIFACT.toString(), "--agent", agent)));
	}

	/**
	 * Returns what a runner does when a role agent's definition is gone, names no model, names no effort or the runner
	 * fails.
	 *
	 * @return the output of the runner in each row
	 */
	@DataProvider
	public Object[][] unresolvable()
	{
		return new Object[][]
			{
				{new AssertionEvaluatorTierResolver.Output(HarnessRunnerOptions.ABSENT_AGENT_STATUS, "",
					"CAT claude agent does not exist: contract-author\n")},
				{new AssertionEvaluatorTierResolver.Output(HarnessRunnerOptions.FAILED_LAUNCH_STATUS, "",
					"no model in contract-author")},
				{new AssertionEvaluatorTierResolver.Output(0, "harness=claude\nowner=agent:contract-author\neffort=high\n",
					"")},
				{new AssertionEvaluatorTierResolver.Output(0, "harness=claude\nowner=agent:contract-author\nmodel=sonnet\n",
					"")}
			};
	}

	/**
	 * Verifies that an agent whose definition is gone, or names no model or no effort, is an error that names the
	 * agent, and not a profile that the caller could replace.
	 *
	 * @param output what the runner printed
	 */
	@Test(dataProvider = "unresolvable")
	public void unresolvableAgentIsAnErrorThatNamesIt(AssertionEvaluatorTierResolver.Output output)
	{
		// Requirement: R-E27
		RoleAgents resolver = new RoleAgentResolver(new AssertionEvaluatorTierResolver("claude-runner", ARTIFACT,
			_ -> output));

		IOException e = expectThrows(IOException.class, () -> resolver.resolve(RoleAgent.CONTRACT_AUTHOR));

		requireThat(e.getMessage(), "message").contains("contract-author");
	}

	/**
	 * Verifies the agent that each role and tier names, and the tier that a role runs at when no tier is given.
	 */
	@Test
	public void rolesNameTheirAgents()
	{
		// Requirement: R-E27
		requireThat(RoleAgent.ASSERTION_LINTER.agentName(AgentTier.LOW), "linter.low").isEqualTo("assertion-linter-low");
		requireThat(RoleAgent.ASSERTION_LINTER.agentName(AgentTier.MEDIUM), "linter.medium").
			isEqualTo("assertion-linter-medium");
		requireThat(RoleAgent.ASSERTION_LINTER.agentName(AgentTier.HIGH), "linter.high").
			isEqualTo("assertion-linter-high");
		requireThat(RoleAgent.TRIAL_FAILURE_CLASSIFIER.agentName(AgentTier.LOW), "classifier.low").
			isEqualTo("trial-failure-classifier-low");
		requireThat(RoleAgent.PROMPT_APPROACH_RANKER.agentName(), "ranker").isEqualTo("prompt-approach-ranker");
		requireThat(RoleAgent.CONTRACT_AUTHOR.agentName(), "contractAuthor").isEqualTo("contract-author");
		requireThat(RoleAgent.PROMPT_AUTHOR.agentName(), "promptAuthor").isEqualTo("prompt-author");
		requireThat(RoleAgent.ASSERTION_LINTER.defaultTier().orElseThrow(), "linter.default").isEqualTo(AgentTier.MEDIUM);
		requireThat(RoleAgent.TRIAL_FAILURE_CLASSIFIER.defaultTier().orElseThrow(), "classifier.default").
			isEqualTo(AgentTier.LOW);
		requireThat(RoleAgent.CONTRACT_AUTHOR.defaultTier().isEmpty(), "contractAuthor.hasNoTiers").isTrue();
	}

	/**
	 * Verifies that a role with one agent has no tier suffix and a role with tiers has no agent without one.
	 */
	@Test
	public void tierSuffixOnlyForRolesWithTiers()
	{
		// Requirement: R-E27
		expectThrows(IllegalStateException.class, () -> RoleAgent.CONTRACT_AUTHOR.agentName(AgentTier.LOW));
		expectThrows(IllegalStateException.class, () -> RoleAgent.PROMPT_AUTHOR.agentName(AgentTier.HIGH));
		expectThrows(IllegalStateException.class, () -> RoleAgent.PROMPT_APPROACH_RANKER.agentName(AgentTier.LOW));
		expectThrows(IllegalStateException.class, RoleAgent.ASSERTION_LINTER::agentName);
		expectThrows(IllegalStateException.class, RoleAgent.TRIAL_FAILURE_CLASSIFIER::agentName);
	}
}
