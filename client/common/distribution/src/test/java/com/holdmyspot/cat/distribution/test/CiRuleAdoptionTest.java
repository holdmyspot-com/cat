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
	private static final String BUILD_ROUTING = "rules/include/common/rule-routing/tests-and-builds.md";
	/**
	 * The bundled routing index for commands and waiting, relative to the class path.
	 */
	private static final String COMMAND_ROUTING = "rules/include/common/rule-routing/commands.md";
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
	 * The bundled main routing rule, relative to the class path.
	 */
	private static final String MAIN_ROUTING = "rules/common/rule-routing.md";
	/**
	 * The bundled routing index for failures and workarounds, relative to the class path.
	 */
	private static final String FAILURE_ROUTING = "rules/include/common/rule-routing/failures.md";
	/**
	 * The bundled routing index for writing code, relative to the class path.
	 */
	private static final String CODE_ROUTING = "rules/include/common/rule-routing/code.md";
	/**
	 * The bundled rule on external bug workarounds, relative to the class path.
	 */
	private static final String EXTERNAL_WORKAROUNDS = "rules/include/common/external-workarounds.md";
	/**
	 * The bundled rule on distinguishing causes, relative to the class path.
	 */
	private static final String DISTINGUISHING_CAUSES = "rules/include/common/distinguishing-causes.md";
	/**
	 * The bundled rule on background commands, relative to the class path.
	 */
	private static final String BACKGROUND_COMMANDS = "rules/include/common/background-commands.md";
	/**
	 * The bundled reply-writing rule, relative to the class path.
	 */
	private static final String REPLIES = "rules/include/common/write-clearly/replies.md";
	/**
	 * The bundled rule on consistent terminology, relative to the class path.
	 */
	private static final String CONSISTENT_TERMINOLOGY = "rules/include/common/consistent-terminology.md";
	/**
	 * The bundled rule on flaky tests, relative to the class path.
	 */
	private static final String FLAKY_TESTS = "rules/include/common/flaky-tests.md";
	/**
	 * The bundled rule on safe work delegation, relative to the class path.
	 */
	private static final String DELEGATION = "rules/include/common/delegation.md";
	private static final String DELEGATION_ACCEPTANCE = "rules/include/common/delegation/acceptance.md";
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
	/**
	 * The bundled rule on build verification, relative to the class path.
	 */
	private static final String BUILD_VERIFICATION = "rules/include/common/build-verification.md";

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
			contains("does not clear it");
		String upstream = bundled(EXTERNAL_WORKAROUNDS);
		requireThat(upstream, EXTERNAL_WORKAROUNDS).
			contains("do not call the failure upstream's until you show how its configuration ignored that failure").
			contains("`continue-on-error`").
			contains("cite the workflow file, line and run").
			contains("When upstream's history or logs are no longer available, say so");
	}

	/**
	 * Verifies that the check of how an upstream project's CI treats a failing test lives in the external-defect rule,
	 * that the flaky-test rule keeps only a pointer to it, and that the failure index loads it before a failure is
	 * classified as upstream's, accepted in a baseline or excluded from a gate.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void upstreamClassificationReachable() throws IOException
	{
		requireThat(bundled(EXTERNAL_WORKAROUNDS), EXTERNAL_WORKAROUNDS).
			contains("Before you classify a failure as an upstream project's own, accept it in a baseline, or exclude it " +
				"from a gate");
		String flaky = bundled(FLAKY_TESTS);
		requireThat(flaky, FLAKY_TESTS).
			contains("`external-workarounds.md`").
			doesNotContain("check how that project's CI treats the test at the same commit or tag").
			doesNotContain("compare the two workflows for runner type and size");
		requireThat(bundled(FAILURE_ROUTING), FAILURE_ROUTING).
			contains("Before classifying a failure or other behavior as an external or upstream defect, accepting it in a " +
				"baseline, or excluding it from a gate, when considering a workaround for an external defect").
			contains("lazy load `../external-workarounds.md`");
	}

	/**
	 * Verifies that a test that fails under load is fixed by changing how it waits, and that the paragraph is in the
	 * flaky-test rule that the testing index loads.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void loadFailureFixesReadinessNotTimeout() throws IOException
	{
		requireThat(bundled(FLAKY_TESTS), FLAKY_TESTS).
			contains("fix how it waits rather than how long").
			contains("several times the slowest observed passing time").
			contains("Raising a timeout or lowering parallelism does not fix a race").
			contains("Sample memory and swap during those runs").
			contains("is no evidence against the fix");
		requireThat(bundled(BUILD_ROUTING), BUILD_ROUTING).contains("lazy load `../flaky-tests.md`");
	}

	/**
	 * Verifies that a change that CI will verify is first checked locally with every check CI would run, and that the
	 * paragraph is in the rule that the index loads before such a push.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void localChecksMatchCiBeforePush() throws IOException
	{
		requireThat(bundled(EXPENSIVE_RUNS), EXPENSIVE_RUNS).
			contains("Before pushing a change that CI will verify, run locally every check CI would run on it").
			contains("Compiling is not a substitute for running the tests");
		requireThat(bundled(BUILD_ROUTING), BUILD_ROUTING).
			contains("before pushing integrated work that needs a slow or queued hosted run").
			contains("lazy load `../expensive-verification-runs.md`");
	}

	/**
	 * Verifies that a CI job runs its cheap independent checks before its expensive steps.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void cheapChecksRunFirst() throws IOException
	{
		requireThat(bundled(BUILD_WORKFLOW), BUILD_WORKFLOW).
			contains("Order each CI job so that its cheap, independent checks").
			contains("so a defect they catch fails the run in minutes");
		requireThat(bundled(BUILD_ROUTING), BUILD_ROUTING).contains("lazy load `../build-workflow.md`");
	}

	/**
	 * Verifies that a registry or other service that many jobs call is checked against its limits before it is relied
	 * on, and that the caching index trigger covers it.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void sharedServiceCheckedAtFullScale() throws IOException
	{
		requireThat(bundled(BUILD_CACHING), BUILD_CACHING).
			contains("compare its request rate (concurrent jobs times per-job parallelism times requests per transfer)").
			contains("backoff that honours `retry-after`").
			contains("as a warning that never fails the job");
		requireThat(bundled(BUILD_ROUTING), BUILD_ROUTING).
			contains("or reusing a build or workflow cache, or relying on a registry or other service that many jobs call, " +
				"or building a dependency once");
	}

	/**
	 * Verifies that a test that fails on every run only because its machine is slower or more loaded is routed to the
	 * flaky-test rule, and that the rule's scope names that exception to its platform-decided case.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void slowMachineFailureReachesWaitGuidance() throws IOException
	{
		requireThat(bundled(BUILD_ROUTING), BUILD_ROUTING).
			contains("a test fails or times out under load or on a slower machine while it passes on a faster or less " +
				"loaded one, a test that should reproduce a problem").
			contains("lazy load `../flaky-tests.md`");
		requireThat(bundled(FLAKY_TESTS), FLAKY_TESTS).
			contains("this rule does not govern it, except that a test that fails on every run only because its machine " +
				"is slower or more loaded follows the paragraph below on how a test waits");
	}

	/**
	 * Verifies that the shared-environment paragraph follows the paragraph that limits sessions and diagnostic runs,
	 * and that the local-first paragraph is directly followed by the paragraph on a failure that does not reproduce.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void sharedEnvironmentParagraphPlacement() throws IOException
	{
		String rule = bundled(CI_DEBUGGING);
		requireThat(rule, CI_DEBUGGING).
			contains("passed. If the local run does not reproduce the failure");
		requireThat(rule.indexOf("A change to the environment every test shares"), "environmentIndex").
			isGreaterThan(rule.indexOf("the jobs whose output they consume."));
	}

	/**
	 * Verifies that a change to the environment every test shares is treated as suite-wide.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void sharedEnvironmentChangeIsSuiteWide() throws IOException
	{
		requireThat(bundled(CI_DEBUGGING), CI_DEBUGGING).
			contains("fixes or breaks the whole suite, not only the failing test").
			contains("confirm its premise on each runner type it affects").
			contains("compare one full-suite run on each affected platform with the baseline");
		requireThat(bundled(BUILD_ROUTING), BUILD_ROUTING).contains("lazy load `../ci-debugging.md`");
	}

	/**
	 * Verifies that code that chooses between behaviors from a probe's result is routed to the rule that says to decide
	 * from what the probe reports.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void probeResultDecidesNotExitStatus() throws IOException
	{
		requireThat(bundled(DISTINGUISHING_CAUSES), DISTINGUISHING_CAUSES).
			contains("decide from what the probe reports, not from its exit status").
			contains("Check both outcomes on the real target before relying on the script");
		requireThat(bundled(CODE_ROUTING), CODE_ROUTING).
			contains("When writing or changing code that chooses between behaviours from a probe command's result, " +
				"lazy load `../distinguishing-causes.md`.");
	}

	/**
	 * Verifies that the rule on distinguishing causes has an agent confirm, from the version that the producing process
	 * recorded, that a run carried a change before it judges the change or asks for another build, and that the failure
	 * routing reaches the rule when a change is judged.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void runCarriedChangeBeforeJudgingIt() throws IOException
	{
		requireThat(bundled(DISTINGUISHING_CAUSES), DISTINGUISHING_CAUSES).
			contains("read the version that the process which produced the result recorded").
			contains("the installed version does not show what ran").
			contains("the result says nothing about the change").
			contains("before you call the change ineffective or ask for another build").
			contains("Skip this check when the run read the changed files directly, with no installed, deployed, cached " +
				"or built copy between the change and the run.").
			doesNotContain("edited the code and ran it in the same command");
		requireThat(bundled(FAILURE_ROUTING), FAILURE_ROUTING).
			contains("judging whether a change fixed a failure, or proposing another change after a run that should " +
				"have carried the change, lazy load `../distinguishing-causes.md`.");
	}

	/**
	 * Verifies that an agent confirms that it owns a background task before stopping it, and that stopping one is a
	 * trigger of the background-command rule.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void backgroundTaskOwnerConfirmed() throws IOException
	{
		requireThat(bundled(BACKGROUND_COMMANDS), BACKGROUND_COMMANDS).
			contains("Before stopping a background task, confirm that you started it and no longer need it").
			contains("ask that subagent instead of stopping them").
			contains("Never judge a task stale from its output file's timestamp alone");
		requireThat(bundled(COMMAND_ROUTING), COMMAND_ROUTING).
			contains("before stopping a background task, and when a notice says that a background command, a monitor " +
				"or a subagent did not finish before the previous session ended, lazy load " +
				"`../background-commands.md`");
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
			contains("reports its result once, after all its work and cleanup are finished");
		requireThat(bundled(DELEGATION_ACCEPTANCE), DELEGATION_ACCEPTANCE).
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
	 * Verifies that the main routing names the failure, testing and build, workflow and command indexes, and that
	 * those indexes hold the added triggers, so that a task reaches each index before it acts.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void mainRoutingReachesAddedTriggers() throws IOException
	{
		String routing = bundled(MAIN_ROUTING);
		requireThat(routing, MAIN_ROUTING).
			contains("read `../include/common/rule-routing/failures.md`").
			contains("read `../include/common/rule-routing/tests-and-builds.md`").
			contains("read `../include/common/rule-routing/workflows.md`").
			contains("stopping a process or background task").
			contains("read `../include/common/rule-routing/commands.md`");
		requireThat(bundled(FAILURE_ROUTING), FAILURE_ROUTING).
			contains("Before classifying a failure or other behavior as an external or upstream defect, accepting it " +
				"in a baseline, or excluding it from a gate");
		requireThat(bundled(BUILD_ROUTING), BUILD_ROUTING).
			contains("relying on a registry or other service that many jobs call");
	}

	/**
	 * Verifies that a word with two externally defined meanings in one project is qualified at every use, that the
	 * project's own meaning gets a different term instead, and that the terminology rule points to the same
	 * qualification.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void ambiguousExternalWordQualifiedEveryUse() throws IOException
	{
		requireThat(bundled(REPLIES), REPLIES).
			contains("qualify the word at every use, not only the first, with the source or kind it belongs to").
			contains("\"Bazel test shard\" (a test process) and \"CI job shard\" (a job on its own runner)").
			contains("Do this even when the context seems to select one meaning, because the reader may hold the other").
			contains("When the project owns one of the meanings, give that one a different term instead");
		requireThat(bundled(CONSISTENT_TERMINOLOGY), CONSISTENT_TERMINOLOGY).
			contains("When one term denotes two concepts that external vocabularies require, keep both terms and " +
				"qualify each use as `write-clearly/replies.md` directs.");
	}

	/**
	 * Verifies that a local check stands in for CI's only when it runs in CI's environment, and that a workflow that
	 * assembles files by a list has its changed scripts tested from the assembled layout.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void localChecksRunInCiEnvironment() throws IOException
	{
		requireThat(bundled(EXPENSIVE_RUNS), EXPENSIVE_RUNS).
			contains("Run those local checks with the inputs that CI gives them, rather than inheriting the agent's " +
				"settings").
			contains("use the same working directory, and match CI's network access").
			contains("A test that passes only because of a local setting has not been checked").
			contains("assembles files into a separate layout by listing them").
			contains("run the changed scripts' tests from a local copy of that assembled layout before you push or " +
				"dispatch").
			contains("so that a file the list omits fails locally instead of on the runner");
	}

	/**
	 * Verifies that an acceptance run that costs much more than a test-only run is preceded by repeated test-only runs
	 * that find the intermittent failures together, and that the concurrency guidance counts jobs, not runs, and serves
	 * the critical path first.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void acceptanceRunFollowsTestOnlyRuns() throws IOException
	{
		requireThat(bundled(EXPENSIVE_RUNS), EXPENSIVE_RUNS).
			contains("Before the first full acceptance run on a new base or dependency version, when that run costs " +
				"much more than a test-only run of the suite").
			contains("two or three times per platform in parallel and fix every intermittent failure found together").
			contains("When those runs cost money, ask first").
			contains("count the jobs each run needs: jobs beyond the limit queue, so an extra run can delay the one it " +
				"was meant to speed up, and queue time is not parallelism").
			contains("Give runners first to the run that must finish first and, within a workflow, to the job with the " +
				"longest chain of dependent jobs");
	}

	/**
	 * Verifies that a test run is judged by its test results and not by the job's status, that a reported build
	 * duration states the cache state and checks each step against the work it had to do, and that the testing and
	 * build index loads the rule for a CI run offered as evidence that the tests pass.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void testRunJudgedByResultsNotJobStatus() throws IOException
	{
		requireThat(bundled(BUILD_VERIFICATION), BUILD_VERIFICATION).
			contains("Judge a test run by its test results, not by the job's status").
			contains("a passing job can hide failed tests, such as through a step allowed to fail, an ignored exit " +
				"status or a retry").
			contains("When you record a pass, name the run and the test counts").
			contains("also state the cache state it started from (cold, a partial restore or an exact hit) and how much " +
				"it compiled, checked against the tool's own summary").
			contains("a step with nothing to do that takes more than a few seconds is a defect to find");
		requireThat(bundled(BUILD_ROUTING), BUILD_ROUTING).
			contains("Before selecting or reporting a command or a CI run as evidence that a project's build or tests " +
				"pass, lazy load `../build-verification.md`");
	}

	/**
	 * Verifies that a build that still compiles after an exact cache hit is treated as a defective cache, that the
	 * helpers that selected tests start are part of a filtered run's built set, and that a slow setup step is
	 * replaced by a cache only after the outputs and side effects that later steps consume are accounted for.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void cacheHitsAndSetupCachesAreChecked() throws IOException
	{
		requireThat(bundled(BUILD_CACHING), BUILD_CACHING).
			contains("treat the cache as defective until shown otherwise").
			contains("use the build tool's explanation output to find which units rebuilt and why before you call the " +
				"build time unavoidable").
			contains("After an exact hit, do not save, upload or rebuild what the hit restored").
			contains("include every helper program or artifact the selected tests start or read at run time").
			contains("A test that fails because a helper is missing is inconclusive, not a failure of the code").
			contains("Before you replace or skip a slow setup step with a cache, list the outputs and side effects that " +
				"later steps consume from it").
			contains("run the full step, not the cache, for every gate that requires it").
			contains("confirm that a producer saves that key");
	}

	/**
	 * Verifies that an infrastructure failure is retried by rerunning only the failed jobs of the same run when its
	 * gate accepts a later attempt.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void infrastructureFailureRerunsFailedJobs() throws IOException
	{
		requireThat(bundled(BUILD_ROUTING), BUILD_ROUTING).
			contains("For such an infrastructure failure, rerun only the failed jobs of the same run, when its gate " +
				"accepts a later attempt, instead of starting a new full run");
	}

	/**
	 * Verifies that a test's wait covers the whole state that the next step needs and observes it directly.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void waitCoversWholeStateObservedDirectly() throws IOException
	{
		requireThat(bundled(FLAKY_TESTS), FLAKY_TESTS).
			contains("Make the wait cover the whole state that the next step needs").
			contains("not its first sign").
			contains("observe that state directly from the system under test rather than through a side channel").
			contains("unless the side channel is the only way the test can observe that state").
			doesNotContain("Remove a side channel that the direct wait makes unnecessary");
	}

	/**
	 * Verifies that a local patch to another project's code has a test that decides whether it is still needed, and
	 * that writing such a patch or updating what it targets reaches the external-workaround rule from the source
	 * code index.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void patchToAnotherProjectHasRemovalTest() throws IOException
	{
		requireThat(bundled(EXTERNAL_WORKAROUNDS), EXTERNAL_WORKAROUNDS).
			contains("Give every local patch or workaround to another project's code a test that fails without it and " +
				"passes with it").
			contains("run each such test with its patch left out").
			contains("deciding from that run rather than from the changelog or the code").
			contains("so that its own later fix replaces yours instead of conflicting");
		String trigger = "When writing a local patch or workaround to another project's code, including an edit to " +
			"a vendored copy that this project keeps of a library, or updating a dependency or upstream base that such " +
			"a patch targets, lazy load `../external-workarounds.md`";
		requireThat(bundled(CODE_ROUTING), CODE_ROUTING).contains(trigger);
	}

	/**
	 * Verifies that every adopted paragraph is covered by a Design Goals bullet in its file.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void adoptedParagraphsHaveDesignGoals() throws IOException
	{
		requireThat(designGoals(EXPENSIVE_RUNS), EXPENSIVE_RUNS).
			contains("with the inputs that CI gives them").
			contains("from a local copy of the layout that the workflow assembles").
			contains("Before the first acceptance run on a new base").
			contains("counted in the jobs that each run needs");
		requireThat(designGoals(BUILD_VERIFICATION), BUILD_VERIFICATION).
			contains("by its test results and not by the job's status").
			contains("the cache state that it started from");
		requireThat(designGoals(BUILD_CACHING), BUILD_CACHING).
			contains("A build that still compiles after an exact cache hit").
			contains("the helpers that the selected tests start").
			contains("listing what the cache does not restore");
		requireThat(designGoals(BUILD_ROUTING), BUILD_ROUTING).
			contains("rerun only the failed jobs");
		requireThat(designGoals(FLAKY_TESTS), FLAKY_TESTS).
			contains("covers the whole state");
		requireThat(designGoals(EXTERNAL_WORKAROUNDS), EXTERNAL_WORKAROUNDS).
			contains("a test that decides whether it is still needed");
	}

	/**
	 * Verifies that the adopted paragraphs name no project of origin and no planning identifier, so that they stay
	 * actionable in an unrelated project.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void adoptedParagraphsNameNoProjectOfOrigin() throws IOException
	{
		for (String name : List.of(EXPENSIVE_RUNS, BUILD_VERIFICATION, BUILD_CACHING, BUILD_ROUTING, FLAKY_TESTS,
			EXTERNAL_WORKAROUNDS))
		{
			requireThat(bundled(name), name).doesNotContain("unleashed").doesNotContain("nextest").
				doesNotContain("WI-").doesNotContain("patch queue");
		}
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

	/**
	 * Returns the Design Goals section of a bundled rule.
	 *
	 * @param name the rule's location on the class path
	 * @return the text between the Design Goals heading and the Guidance heading
	 * @throws IOException if the rule cannot be read
	 */
	private static String designGoals(String name) throws IOException
	{
		String rule = bundled(name);
		int start = rule.indexOf("## Design Goals");
		int end = rule.indexOf("## Guidance");
		requireThat(start, "start").isNotNegative();
		requireThat(end, "end").isGreaterThan(start);
		return rule.substring(start, end);
	}
}
