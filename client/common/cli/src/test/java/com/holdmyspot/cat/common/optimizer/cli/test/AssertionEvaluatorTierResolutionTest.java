package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.optimizer.cli.AssertionEvaluatorTierResolver;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link AssertionEvaluatorTierResolver} and {@link AssertionEvaluatorTierResolution}.
 */
public final class AssertionEvaluatorTierResolutionTest
{
	/**
	 * The artifact whose definitions the resolver reads.
	 */
	private static final Path ARTIFACT = Path.of("/artifact");
	/**
	 * What {@code claude-runner --resolve-profile} prints for {@code assertion-evaluator-low}.
	 */
	private static final String PROFILE =
		"harness=claude\nowner=agent:assertion-evaluator-low\nmodel=haiku\neffort=medium\n";
	/**
	 * The resolution of {@code assertion-evaluator-low} that {@link #PROFILE} names.
	 */
	private static final AssertionEvaluatorTierResolution RESOLVED = new AssertionEvaluatorTierResolution(
		"assertion-evaluator-low", "haiku", "medium");

	/**
	 * Creates the test.
	 */
	public AssertionEvaluatorTierResolutionTest()
	{
	}

	/**
	 * Verifies that the resolver asks the runner to resolve the agent in the artifact, with {@code --resolve-profile},
	 * and returns the agent's name with the model and effort that the runner printed.
	 *
	 * @throws IOException          if the fake runner fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void resolvesAgentThroughRunner() throws IOException, InterruptedException
	{
		// Requirement: R-L32
		List<List<String>> commands = new ArrayList<>();
		AssertionEvaluatorTierResolver resolver = new AssertionEvaluatorTierResolver("claude-runner", ARTIFACT, command ->
		{
			commands.add(command);
			return new AssertionEvaluatorTierResolver.Output(0, PROFILE, "");
		});

		Optional<AssertionEvaluatorTierResolution> resolution = resolver.resolve("assertion-evaluator-low");

		requireThat(resolution, "resolution").isEqualTo(Optional.of(RESOLVED));
		requireThat(commands, "commands").isEqualTo(List.of(List.of("claude-runner", "--resolve-profile",
			"--artifact", ARTIFACT.toString(), "--agent", "assertion-evaluator-low")));
	}

	/**
	 * Verifies that an agent that the artifact does not define resolves to nothing, rather than failing, so that the
	 * caller sees that the agent is gone.
	 *
	 * @throws IOException          if the fake runner fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void absentAgentResolvesToNothing() throws IOException, InterruptedException
	{
		// Requirement: R-L32
		AssertionEvaluatorTierResolver resolver = new AssertionEvaluatorTierResolver("claude-runner", ARTIFACT, command ->
			new AssertionEvaluatorTierResolver.Output(HarnessRunnerOptions.ABSENT_AGENT_STATUS, "",
				"CAT claude agent does not exist: assertion-evaluator-low\n"));

		requireThat(resolver.resolve("assertion-evaluator-low"), "resolution").isEqualTo(Optional.empty());
	}

	/**
	 * Returns a runner result that is neither a profile nor an absent agent.
	 *
	 * @return the output of each failing runner
	 */
	@DataProvider
	public Object[][] failures()
	{
		return new Object[][]
			{
				{new AssertionEvaluatorTierResolver.Output(HarnessRunnerOptions.FAILED_LAUNCH_STATUS, "",
					"no model in assertion-evaluator-low")},
				{new AssertionEvaluatorTierResolver.Output(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS, "",
					"unsupported option")},
				{new AssertionEvaluatorTierResolver.Output(0, "", "")},
				{new AssertionEvaluatorTierResolver.Output(0,
					"harness=claude\nowner=agent:assertion-evaluator-low\nmodel=haiku\n", "")},
				{new AssertionEvaluatorTierResolver.Output(0,
					"harness=claude\nowner=agent:assertion-evaluator-high\nmodel=sonnet\neffort=high\n", "")}
			};
	}

	/**
	 * Verifies that a runner that fails, or prints a profile that is incomplete or another agent's, is an error and
	 * not an absent agent, so that a failure never makes an evaluator setting stale.
	 *
	 * @param output what the runner printed
	 */
	@Test(dataProvider = "failures")
	public void failedRunnerIsNotAnAbsentAgent(AssertionEvaluatorTierResolver.Output output)
	{
		// Requirement: R-L32
		AssertionEvaluatorTierResolver resolver = new AssertionEvaluatorTierResolver("claude-runner", ARTIFACT,
			command -> output);

		expectThrows(IOException.class, () -> resolver.resolve("assertion-evaluator-low"));
	}

	/**
	 * Returns the current resolution of {@code assertion-evaluator-low} per row, with whether an evaluator setting that
	 * recorded {@link #RESOLVED} holds for it.
	 *
	 * @return the rows
	 */
	@DataProvider
	public Object[][] currentResolutions()
	{
		return new Object[][]
			{
				{Optional.of(new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "medium")), true},
				{Optional.of(new AssertionEvaluatorTierResolution("assertion-evaluator-low", "sonnet", "medium")), false},
				{Optional.of(new AssertionEvaluatorTierResolution("assertion-evaluator-low", "haiku", "high")), false},
				{Optional.empty(), false}
			};
	}

	/**
	 * Verifies that a recorded resolution that equals the current one keeps the evaluator setting valid, and that a
	 * different model, a different effort or an agent whose definition is gone does not.
	 *
	 * @param current the agent's resolution now
	 * @param holds {@code true} if the evaluator setting stays valid
	 */
	@Test(dataProvider = "currentResolutions")
	public void recordedResolutionHoldsWhileEqual(Optional<AssertionEvaluatorTierResolution> current,
		boolean holds)
	{
		// Requirement: R-L32
		requireThat(RESOLVED.holdsFor(current), "holdsFor").isEqualTo(holds);
	}

	/**
	 * Verifies that a resolution is the profile that an assertion evaluator session runs under.
	 */
	@Test
	public void resolutionIsTheEvaluatorProfile()
	{
		// Requirement: R-L32
		requireThat(RESOLVED.profile().model(), "model").isEqualTo("haiku");
		requireThat(RESOLVED.profile().effort(), "effort").isEqualTo("medium");
	}
}
