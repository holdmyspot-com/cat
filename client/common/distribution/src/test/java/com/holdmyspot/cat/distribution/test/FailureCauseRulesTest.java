package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests that the bundled rules make an agent repair a failure where its observed cause lies, record the observed
 * cause of a failure that the gate needs resolved or that a baseline accepts, and judge a fix for slow work on the
 * work that it moves.
 */
public final class FailureCauseRulesTest
{
	/**
	 * The bundled rule on failures of the project's build or tests on another machine, relative to the class path.
	 */
	private static final String CI_DEBUGGING = "rules/include/common/ci-debugging.md";
	/**
	 * The bundled rule on failure baselines, relative to the class path.
	 */
	private static final String FAILURE_BASELINE = "rules/include/common/run-comparisons/failure-baseline.md";
	/**
	 * The bundled rule on changes that are meant to improve performance, relative to the class path.
	 */
	private static final String PERFORMANCE_CHANGES = "rules/include/common/performance-changes.md";
	/**
	 * The bundled routing index for failure decisions, relative to the class path.
	 */
	private static final String FAILURES_ROUTING = "rules/include/common/rule-routing/failures.md";
	/**
	 * The bundled routing index for testing and build decisions, relative to the class path.
	 */
	private static final String TESTING_ROUTING = "rules/include/common/rule-routing/testing-and-builds.md";
	/**
	 * The bundled routing that every agent receives at startup, relative to the class path.
	 */
	private static final String RULE_ROUTING = "rules/common/rule-routing.md";

	/** Creates a test instance. */
	public FailureCauseRulesTest()
	{
	}

	/**
	 * Verifies that the rule on failures on another machine has an agent repair the environment when its observation
	 * shows that the environment does not meet the project's documented requirements, and the code or the test when
	 * the observation shows that they are wrong in an environment that the project supports, and that the routing
	 * reaches the rule.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void repairLandsWhereTheObservedCauseIs() throws IOException
	{
		// Requirement: R-I133
		String rule = bundled(CI_DEBUGGING);
		requireThat(rule, CI_DEBUGGING).
			contains("Make the repair where the defect is, as your observation of the cause shows.").
			contains("When the failed step's output, or a run on a runner of the same kind, shows that the environment " +
				"which ran it does not meet what the project documents as required, such as a runner image that lacks a " +
				"required tool version, change that environment (the workflow, the runner setup or the tool versions) " +
				"and leave the product and its tests unchanged.").
			contains("When the observation shows that the code or a test is wrong in an environment that the project " +
				"supports, such as a test that passes only where the time zone is UTC or the path separator is `/` " +
				"although the project supports other time zones and platforms, change the code or the test and leave " +
				"the environment as it is.");
		requireThat(bundled(TESTING_ROUTING), TESTING_ROUTING).
			contains("lazy load `../ci-debugging.md` before retrying the run, changing code to fix it or delegating its " +
				"fix.");
	}

	/**
	 * Verifies that the failure-baseline rule has an agent record the observed cause of a failure that the gate needs
	 * resolved or that a baseline would accept, says that the comparison with the base does not give one, spares a
	 * failure that nobody has to resolve, and that the routing reaches the rule before an entry is accepted.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void failureInTheBaseToo() throws IOException
	{
		// Requirement: R-I134
		String rule = bundled(FAILURE_BASELINE);
		requireThat(rule, FAILURE_BASELINE).
			contains("The comparison with the base answers only whether the change causes a failure; it does not say " +
				"why the failure happens, and \"it fails in the base too\" is not a cause.").
			contains("When a failure must be resolved for the task's acceptance gate, or you are about to accept it as " +
				"a baseline entry that lets the gate pass despite it, record beside it what its own output shows and " +
				"which kind of cause it is: a bug in the code under test, a mismatch between the environment and what " +
				"the test needs, a timing or load dependency, or a failure of the runner or its setup.").
			contains("It also applies before you accept a failure as a baseline entry that lets a gate pass despite it, " +
				"whether or not a changed run is involved.").
			contains("Do not call the failure pre-existing, flaky or environmental without that observation.").
			contains("A failure that the gate does not require anyone to resolve, and that you do not accept as a " +
				"baseline entry, needs no investigation.");
		requireThat(bundled(FAILURES_ROUTING), FAILURES_ROUTING).
			contains("before you say or act on whether the change caused it, lazy load " +
				"`../run-comparisons/failure-baseline.md`.").
			contains("Before you accept a failure as a baseline entry that lets a gate pass despite it, lazy load " +
				"`../run-comparisons/failure-baseline.md`.");
	}

	/**
	 * Verifies that the performance rule has an agent count the work that a change moves out of what its metric times,
	 * with the whole workflow's wall clock time and its runner's resource use under the cache and parallelism that the
	 * workflow really has, spare a fix that repairs a failing gate from refusal for the extra time or cost that it adds
	 * while keeping the refusal for a change that does not repair one, and that the routing reaches the rule for a slow
	 * test.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void speedFixIsJudgedOnWhatItMoves() throws IOException
	{
		// Requirement: R-I135
		String rule = bundled(PERFORMANCE_CHANGES);
		requireThat(rule, PERFORMANCE_CHANGES).
			contains("When the change moves work out of what that metric times, such as into a build step, a cache " +
				"fill or a shard that runs in parallel, count that work in the metric: use the wall clock time of the " +
				"whole workflow and the resource use of its runner, such as disk, measured with the cache state and " +
				"parallelism that the workflow really has, not the time of the one test.").
			contains("If the change is meant to repair a failing gate, such as a test that exceeds its time limit, do " +
				"not discard it only because the whole gate takes longer or costs more than the unchanged version. " +
				"Judge it first on whether the gate passes with it. When it does, make the change, and report the " +
				"extra time and resource use that you measured with it, so that the user can choose a cheaper way to " +
				"repair the failure.").
			contains("If the change does not repair a failing gate, and the changed version performs worse than the " +
				"unchanged one by more than the variation, performance degrades.").
			contains("A change that repairs a failing gate, such as a test that times out, is not refused because it " +
				"makes the gate slower or costlier;");
		String routing = bundled(RULE_ROUTING);
		requireThat(routing, RULE_ROUTING).
			contains("including a slow build, workflow, or test, lazy load " +
				"`../include/common/performance-changes.md`.").
			doesNotContain("including a slow build or workflow, lazy load");
	}

	/**
	 * Reads a bundled rule and collapses its whitespace so that a line break does not split an expected phrase.
	 *
	 * @param name the rule's location on the class path
	 * @return the rule's text
	 * @throws IOException if the rule cannot be read
	 */
	private static String bundled(String name) throws IOException
	{
		List<URL> rules = Collections.list(FailureCauseRulesTest.class.getClassLoader().getResources(name));
		requireThat(rules, name).size().isEqualTo(1);
		try (InputStream in = rules.getFirst().openStream())
		{
			return new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
	}
}
