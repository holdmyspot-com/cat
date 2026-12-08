package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.optimizer.cli.JudgeTierResolver;
import com.holdmyspot.cat.common.optimizer.contract.JudgeTierResolution;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link JudgeTierResolver} and {@link JudgeTierResolution}.
 */
public final class JudgeTierResolutionTest
{
	/**
	 * The artifact whose definitions the resolver reads.
	 */
	private static final Path ARTIFACT = Path.of("/artifact");
	/**
	 * What {@code claude-runner --resolve-profile} prints for {@code judge-low}.
	 */
	private static final String PROFILE = "harness=claude\nowner=agent:judge-low\nmodel=haiku\neffort=medium\n";
	/**
	 * The resolution of {@code judge-low} that {@link #PROFILE} names.
	 */
	private static final JudgeTierResolution RESOLVED = new JudgeTierResolution("judge-low", "haiku", "medium");

	/**
	 * Creates the test.
	 */
	public JudgeTierResolutionTest()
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
		JudgeTierResolver resolver = new JudgeTierResolver("claude-runner", ARTIFACT, command ->
		{
			commands.add(command);
			return new JudgeTierResolver.Output(0, PROFILE, "");
		});

		Optional<JudgeTierResolution> resolution = resolver.resolve("judge-low");

		requireThat(resolution, "resolution").isEqualTo(Optional.of(RESOLVED));
		requireThat(commands, "commands").isEqualTo(List.of(List.of("claude-runner", "--resolve-profile",
			"--artifact", ARTIFACT.toString(), "--agent", "judge-low")));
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
		JudgeTierResolver resolver = new JudgeTierResolver("claude-runner", ARTIFACT, command ->
			new JudgeTierResolver.Output(HarnessRunnerOptions.ABSENT_AGENT_STATUS, "",
				"CAT claude agent does not exist: judge-low\n"));

		requireThat(resolver.resolve("judge-low"), "resolution").isEqualTo(Optional.empty());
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
				{new JudgeTierResolver.Output(HarnessRunnerOptions.FAILED_LAUNCH_STATUS, "", "no model in judge-low")},
				{new JudgeTierResolver.Output(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS, "", "unsupported option")},
				{new JudgeTierResolver.Output(0, "", "")},
				{new JudgeTierResolver.Output(0, "harness=claude\nowner=agent:judge-low\nmodel=haiku\n", "")},
				{new JudgeTierResolver.Output(0, "harness=claude\nowner=agent:judge-high\nmodel=sonnet\neffort=high\n",
					"")}
			};
	}

	/**
	 * Verifies that a runner that fails, or prints a profile that is incomplete or another agent's, is an error and
	 * not an absent agent, so that a failure never makes a certification stale.
	 *
	 * @param output what the runner printed
	 */
	@Test(dataProvider = "failures")
	public void failedRunnerIsNotAnAbsentAgent(JudgeTierResolver.Output output)
	{
		// Requirement: R-L32
		JudgeTierResolver resolver = new JudgeTierResolver("claude-runner", ARTIFACT, command -> output);

		expectThrows(IOException.class, () -> resolver.resolve("judge-low"));
	}

	/**
	 * Returns the current resolution of {@code judge-low} per row, with whether a certification that recorded
	 * {@link #RESOLVED} holds for it.
	 *
	 * @return the rows
	 */
	@DataProvider
	public Object[][] currentResolutions()
	{
		return new Object[][]
			{
				{Optional.of(new JudgeTierResolution("judge-low", "haiku", "medium")), true},
				{Optional.of(new JudgeTierResolution("judge-low", "sonnet", "medium")), false},
				{Optional.of(new JudgeTierResolution("judge-low", "haiku", "high")), false},
				{Optional.empty(), false}
			};
	}

	/**
	 * Verifies that a recorded resolution that equals the current one keeps the certification valid, and that a
	 * different model, a different effort or an agent whose definition is gone does not.
	 *
	 * @param current the agent's resolution now
	 * @param holds {@code true} if the certification stays valid
	 */
	@Test(dataProvider = "currentResolutions")
	public void recordedResolutionHoldsWhileEqual(Optional<JudgeTierResolution> current,
		boolean holds)
	{
		// Requirement: R-L32
		requireThat(RESOLVED.holdsFor(current), "holdsFor").isEqualTo(holds);
	}

	/**
	 * Verifies that a resolution is the profile that a judge session runs under.
	 */
	@Test
	public void resolutionIsTheJudgeProfile()
	{
		// Requirement: R-L32
		requireThat(RESOLVED.profile().model(), "model").isEqualTo("haiku");
		requireThat(RESOLVED.profile().effort(), "effort").isEqualTo("medium");
	}
}
