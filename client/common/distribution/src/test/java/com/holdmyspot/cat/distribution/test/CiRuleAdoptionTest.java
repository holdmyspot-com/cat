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
 * Tests that the bundled rules carry the generic decisions adopted from an external project's CI and delegation rules,
 * and route each to the situation that needs it.
 */
public final class CiRuleAdoptionTest
{
	/**
	 * The bundled routing index for testing and builds, relative to the class path.
	 */
	private static final String BUILD_ROUTING = "rules/include/common/rule-routing/testing-and-builds.md";
	/**
	 * The bundled rule on build and workflow caching, relative to the class path.
	 */
	private static final String BUILD_CACHING = "rules/include/common/build-caching.md";
	/**
	 * The bundled rule on CI debugging, relative to the class path.
	 */
	private static final String CI_DEBUGGING = "rules/include/common/ci-debugging.md";
	/**
	 * The bundled rule on expensive verification runs, relative to the class path.
	 */
	private static final String EXPENSIVE_RUNS = "rules/include/common/expensive-verification-runs.md";
	/**
	 * The bundled rule on flaky tests, relative to the class path.
	 */
	private static final String FLAKY_TESTS = "rules/include/common/flaky-tests.md";
	/**
	 * The bundled rule on safe work delegation, relative to the class path.
	 */
	private static final String DELEGATION = "rules/include/common/delegation.md";
	/**
	 * The bundled rule on build workflow development, relative to the class path.
	 */
	private static final String BUILD_WORKFLOW = "rules/include/common/build-workflow.md";
	/**
	 * The bundled rule on runner disk space, relative to the class path.
	 */
	private static final String DISK_SPACE = "rules/include/common/runner-disk-space.md";
	/**
	 * The bundled rule on performance changes, relative to the class path.
	 */
	private static final String PERFORMANCE_CHANGES = "rules/include/common/performance-changes.md";

	/** Creates a test instance. */
	public CiRuleAdoptionTest()
	{
	}

	/**
	 * Verifies that a run that must execute tests again keeps the build cache, that a cold build after a cache-key
	 * edit is expected, and that the build's cache-hit summary is read before a slow run is blamed on a cache miss.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void freshTestExecutionKeepsBuildCache() throws IOException
	{
		String rule = bundled(BUILD_CACHING);
		requireThat(rule, BUILD_CACHING).
			contains("disable only the build tool's test-result reuse and keep its build cache").
			contains("`--nocache_test_results`").
			contains("cache-hit summary before you attribute a slow run to a cache miss").
			contains("check whether the edit changes a cache key").
			contains("expect a cold build");
	}

	/**
	 * Verifies that an agent that triages several runs' failures writes one reusable script instead of searching logs
	 * by hand each time.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void failureTriageUsesOneScript() throws IOException
	{
		String rule = bundled(CI_DEBUGGING);
		requireThat(rule, CI_DEBUGGING).
			contains("given a run's identifier, lists each failed job with its failures").
			contains("instead of searching logs by hand each time");
	}

	/**
	 * Verifies that dispatch inputs are followed through the code that consumes them at the dispatched ref, and that
	 * an invalid input fails in the first cheap job.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void dispatchInputsCheckedAgainstConsumers() throws IOException
	{
		String rule = bundled(EXPENSIVE_RUNS);
		requireThat(rule, EXPENSIVE_RUNS).
			contains("at the exact ref that you dispatch").
			contains("compare the final payload with the format its consumer accepts").
			contains("rejects invalid inputs in its first, cheapest job, before any job waits for a scarce runner");
	}

	/**
	 * Verifies that two consecutive gate failures of one test are treated as reproducible, and that a failure is
	 * called an upstream project's own only after that project's CI is shown to have the same failure unignored.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void sharedFailureNeedsUpstreamEvidence() throws IOException
	{
		String rule = bundled(FLAKY_TESTS);
		requireThat(rule, FLAKY_TESTS).
			contains("failed the same gate in two consecutive runs on unchanged code").
			contains("does not clear it").
			contains("do not call the failure upstream's until you show how its configuration ignored that failure").
			contains("`continue-on-error`").
			contains("cite the workflow file, line and run").
			contains("When upstream's history or logs are no longer available, say so");
	}

	/**
	 * Verifies that a delegate's evidence is written to a persistent directory as it works, survives cleanup, is
	 * reported once after cleanup, and is read before a result is called missing.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void delegateEvidenceSurvivesInterruption() throws IOException
	{
		String rule = bundled(DELEGATION);
		requireThat(rule, DELEGATION).
			contains("names a persistent evidence directory").
			contains("as it works, so that its evidence survives a failure, an interruption or a lost report").
			contains("never that directory or the logs in it").
			contains("reports its result once, after all its work and cleanup are finished").
			contains("read its evidence directory and then the agent's own transcript");
	}

	/**
	 * Verifies that an agent that debugs a failing build fixes every reported error before running it again and reruns
	 * with normal output when quiet output lacks the next action, and that the routing index loads the rule then.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void failingBuildFixesEveryReportedError() throws IOException
	{
		String rule = bundled(BUILD_WORKFLOW);
		requireThat(rule, BUILD_WORKFLOW).
			contains("fix all of them before running the build again").
			contains("rerun the same command once with the tool's normal output");
		String routing = bundled(BUILD_ROUTING);
		requireThat(routing, BUILD_ROUTING).contains("or when a build run fails with errors to fix, lazy load " +
			"`../build-workflow.md`");
	}

	/**
	 * Verifies that freeing disk space on a runner is decided from a measurement, keeps the selected toolchain, and is
	 * routed from the testing and build index.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void diskCleanupFollowsMeasurement() throws IOException
	{
		String rule = bundled(DISK_SPACE);
		requireThat(rule, DISK_SPACE).
			contains("measure the free space on the filesystem that holds the build outputs").
			contains("skip the deletion").
			contains("one at a time and recheck the free space after each removal").
			contains("Never remove the toolchain or SDK that the job selects");
		String routing = bundled(BUILD_ROUTING);
		requireThat(routing, BUILD_ROUTING).contains("lazy load `../runner-disk-space.md`");
	}

	/**
	 * Verifies that a compiled-state cache is keyed on the steps and inputs that produce its output and not on the
	 * whole workflow file, and that a step that changes the cached output still belongs in the key.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void cacheKeyCoversProducingSteps() throws IOException
	{
		String rule = bundled(BUILD_CACHING);
		requireThat(rule, BUILD_CACHING).
			contains("not on the whole workflow file").
			contains("so that an unrelated step edit does not force a cold build").
			contains("A step that changes the cached output belongs in the key").
			doesNotContain("and the workflow definition itself");
	}

	/**
	 * Verifies that splitting a slow job into shards is driven by a target job duration of about 30 minutes, capped
	 * at the concurrent runner limit and estimated from a recent comparable run's step durations.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void shardCountFollowsTargetJobDuration() throws IOException
	{
		String rule = bundled(PERFORMANCE_CHANGES);
		requireThat(rule, PERFORMANCE_CHANGES).
			contains("target job duration of about 30 minutes, including compile, cache restore and tests").
			contains("Split a job that exceeds it, up to the cap").
			contains("estimating from a recent comparable run's step durations").
			contains("Cap the count at the platform's concurrent runner limit");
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
		List<URL> rules = Collections.list(CiRuleAdoptionTest.class.getClassLoader().getResources(name));
		requireThat(rules, name).size().isEqualTo(1);
		try (InputStream in = rules.getFirst().openStream())
		{
			return new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
	}
}
