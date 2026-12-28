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
 * Tests that the bundled rules make an agent spend the smallest check before work that depends on a model's output,
 * before a long run, before a model judgment, and before a measurement that a stored result already answers, and that
 * they have it start independent units together.
 */
public final class CheckBeforeSpendingTest
{
	/**
	 * The bundled rule on workflow data transfers and agent handoffs, relative to the class path.
	 */
	private static final String AGENT_HANDOFFS = "rules/include/common/agent-handoffs.md";
	/**
	 * The bundled rule on assigning operations to code or to a model, relative to the class path.
	 */
	private static final String PROMPT_VS_CLI = "rules/include/common/prompt-vs-cli.md";
	/**
	 * The bundled rule on expensive verification runs, relative to the class path.
	 */
	private static final String EXPENSIVE_RUNS = "rules/include/common/expensive-verification-runs.md";
	/**
	 * The bundled rule on monotonic progress and concurrent units, relative to the class path.
	 */
	private static final String MONOTONIC_PROGRESS = "rules/include/common/monotonic-progress.md";
	/**
	 * The bundled rule on failure analysis and prevention, relative to the class path.
	 */
	private static final String FAILURE_PREVENTION = "rules/include/common/failure-prevention.md";
	/**
	 * The bundled routing index for agent and workflow decisions, relative to the class path.
	 */
	private static final String WORKFLOWS_ROUTING = "rules/include/common/rule-routing/workflows.md";
	/**
	 * The bundled routing that every agent receives at startup, relative to the class path.
	 */
	private static final String RULE_ROUTING = "rules/common/rule-routing.md";
	/**
	 * The bundled routing index for tests, builds and evidence, relative to the class path.
	 */
	private static final String BUILD_ROUTING = "rules/include/common/rule-routing/tests-and-builds.md";
	/**
	 * The bundled routing index for changes, relative to the class path.
	 */
	private static final String CHANGE_ROUTING = "rules/include/common/rule-routing/changes.md";

	/** Creates a test instance. */
	public CheckBeforeSpendingTest()
	{
	}

	/**
	 * Verifies that the handoff rule has an agent run the consumer's own checker over the whole output of a session
	 * before it starts work that depends on that output.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void dependentWorkWaitsForTheConsumersChecker() throws IOException
	{
		// Requirement: R-I127
		String rule = bundled(AGENT_HANDOFFS);
		requireThat(rule, AGENT_HANDOFFS).
			contains("When a session writes something that later sessions or jobs consume, such as a plan, a schema, " +
				"test data, a set of test cases or a brief, run the checker that the consumer uses over the whole " +
				"output before you start any work that depends on it.").
			contains("Check every record, not one record or a sample, and use the consumer's own checker or code that " +
				"calls its parser, not a model's reading of the output.").
			contains("Work that starts on an earlier record spends its cost before the defect of a later record is " +
				"found, and a refusal found afterwards discards that work.");
	}

	/**
	 * Verifies that the handoff rule gives a refused output exactly one correction turn that carries the refusal text
	 * word for word, fails the step when the second output is refused too, and shows the user the refusal text itself.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void refusedOutputGetsOneCorrectionTurn() throws IOException
	{
		// Requirement: R-I128
		String rule = bundled(AGENT_HANDOFFS);
		requireThat(rule, AGENT_HANDOFFS).
			contains("When the checker refuses the output, send the refusal text, word for word, to the session that " +
				"wrote it as one correction turn, and run the checker over the corrected output.").
			contains("Do not paraphrase, shorten or reorder the refusal text.").
			contains("When the second output is refused too, fail the step and start no work that depends on it.").
			contains("When the writing session can no longer receive a message, start a new session with its brief, " +
				"the refused output and the refusal text, and count that session's output as the corrected output.").
			contains("Whenever you tell the user that the checker refused an output, include its refusal text itself, " +
				"not a paraphrase.");
	}

	/**
	 * Verifies that the rule on assigning operations to code has an agent look for a program that decides a check
	 * before it gives the check to a model, say so when no tool can express it, and extend the tool instead of
	 * silently falling back to a model.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void deterministicToolIsUsedBeforeAModel() throws IOException
	{
		// Requirement: R-I129
		String rule = bundled(PROMPT_VS_CLI);
		requireThat(rule, PROMPT_VS_CLI).
			contains("Before you give a check to a model evaluator, decide whether a program can decide it: look for " +
				"a tool that decides it, and when none does, for a tool that can be extended to express it.").
			contains("Use the tool that decides the check.").
			contains("When a tool cannot express the check, say so, naming the check and what the tool lacks, and " +
				"extend the tool; do not use a model for that check without saying that the tool could not decide it.").
			contains("A model decides a check only when it needs judgment, such as whether a text is clear or " +
				"complete, or after you report that you cannot extend the tool and why.").
			contains("A check that a tool refuses only because of how it is written, such as a placeholder in its " +
				"input expression, is a gap in the tool, not a check that needs judgment.");
	}

	/**
	 * Verifies that the expensive-run rule has an agent run one unit through every stage, checking each stage's output
	 * with the next stage's checker, before a long campaign or a large fan-out, and exempts a run that has one stage or
	 * costs about as much as the unit.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void oneUnitRunsThroughEveryStageFirst() throws IOException
	{
		// Requirement: R-I130
		String rule = bundled(EXPENSIVE_RUNS);
		requireThat(rule, EXPENSIVE_RUNS).
			contains("Before a long campaign or a large fan-out of model sessions, run one unit, such as one " +
				"assertion, one trial or one item, through every stage, and check each stage's output against the " +
				"format that the next stage reads, using the checker that the next stage uses.").
			contains("This costs a few sessions and shows a format defect in minutes; a defect found after the " +
				"fan-out has run costs the fan-out.").
			contains("Repair a defect that the unit shows, and run the unit through every stage again, before you " +
				"start the full run, and again after any change to a stage's prompt or output format.").
			contains("A run with one stage, or one whose full run costs about as much as the unit, needs no separate " +
				"unit.");
	}

	/**
	 * Verifies that the monotonic-progress rule has an agent launch independent units together up to the concurrency
	 * bound, start a unit's next stage when its own input is ready, and run units one after another only for a
	 * stated reason, and that the routing loads the rule when an agent launches such units one after another too.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void independentUnitsRunSideBySide() throws IOException
	{
		// Requirement: R-I131
		String rule = bundled(MONOTONIC_PROGRESS);
		requireThat(rule, MONOTONIC_PROGRESS).
			contains("This applies to the work that you launch yourself, such as subagents and background runs, as " +
				"well as to a workflow that you design.").
			contains("Launch independent units, such as assertions, tiers or trials, together, up to the concurrency " +
				"bound above.").
			contains("Start a unit's next stage when that unit's own input is ready; hold it back for other units only " +
				"when it reads their results.").
			contains("Run units one after another only when one needs another's output, when they write the same " +
				"files at once, or when the bound is one, and say which of these applies when you report your plan.");

		String workflows = bundled(WORKFLOWS_ROUTING);
		requireThat(workflows, WORKFLOWS_ROUTING).
			contains("or before launching independent work units, such as subagents or background runs, whether they " +
				"would run concurrently or one after another, lazy load `../monotonic-progress.md`.").
			doesNotContain("to run concurrently, lazy load `../monotonic-progress.md`");
		String routing = bundled(RULE_ROUTING);
		requireThat(routing, RULE_ROUTING).
			contains("running work units in parallel or in sequence").
			doesNotContain("when dispatching independent work units to run concurrently;");
	}

	/**
	 * Verifies that the expensive-run rule has an agent check for a stored result of the same inputs before it runs a
	 * measurement again, store each result under the digest of every input that decides it, run only the units
	 * whose digest has no stored result, and treat a stored result as a recorded outcome.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void storedResultIsKeyedByInputDigest() throws IOException
	{
		// Requirement: R-I132
		String rule = bundled(EXPENSIVE_RUNS);
		requireThat(rule, EXPENSIVE_RUNS).
			contains("Before you run a measurement or another expensive operation again, check whether a result for " +
				"the same inputs already exists.").
			contains("Store each such result under the digest of every input that decides it, such as the text of each " +
				"prompt or brief, the data, the model and its settings, and the version of the tool that decides the " +
				"result, and store the list of those inputs beside it.").
			contains("Compute the digest of the current inputs, reuse the stored result when a result with that " +
				"digest exists, and run only the units whose digest has no stored result.").
			contains("A digest changes only when a byte of the inputs it covers changes: a setting that the digest " +
				"leaves out can change the result without changing the digest, so list every input that decides the " +
				"result before you rely on a match.").
			contains("A stored result is the recorded outcome of one run, not proof that another run would give it " +
				"again.");
	}

	/**
	 * Verifies that the rules which start a stage of a run or a correction turn send the agent to the failure-analysis
	 * rule before it chooses a retry, resume or continue that a tool offers, and do not repeat that rule's text, and
	 * that the routes reach the rules that carry the new guidance.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void investigationRulingIsLinkedNotRepeated() throws IOException
	{
		// Requirement: R-I128
		String link = "lazy load `./failure-prevention.md` before you choose a retry, resume or continue that the tool " +
			"offers";
		requireThat(bundled(AGENT_HANDOFFS), AGENT_HANDOFFS).
			contains("Before you choose a retry, resume or continue that a tool offers after a failed step, lazy " +
				"load `./failure-prevention.md`.");
		requireThat(bundled(EXPENSIVE_RUNS), EXPENSIVE_RUNS).
			contains("When a stage fails unexpectedly, " + link + ".");
		String repeated = "A recovery choice that a tool, campaign or workflow offers after it reports a failure";
		requireThat(bundled(AGENT_HANDOFFS), AGENT_HANDOFFS).doesNotContain(repeated);
		requireThat(bundled(EXPENSIVE_RUNS), EXPENSIVE_RUNS).doesNotContain(repeated);
		requireThat(bundled(FAILURE_PREVENTION), FAILURE_PREVENTION).contains(repeated);

		// The routes that load the changed rules
		requireThat(bundled(WORKFLOWS_ROUTING), WORKFLOWS_ROUTING).
			contains("to another step, program, or model, or before defining the format of a structured input that a " +
				"model reads or of a structured output that a model writes, lazy load `../agent-handoffs.md`.");
		requireThat(bundled(BUILD_ROUTING), BUILD_ROUTING).
			contains("lazy load `../expensive-verification-runs.md`.");
		requireThat(bundled(CHANGE_ROUTING), CHANGE_ROUTING).
			contains("Before designing, implementing, reviewing, or auditing a workflow that assigns operations to a " +
				"model, lazy load `../prompt-vs-cli.md`");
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
		List<URL> rules = Collections.list(CheckBeforeSpendingTest.class.getClassLoader().getResources(name));
		requireThat(rules, name).size().isEqualTo(1);
		try (InputStream in = rules.getFirst().openStream())
		{
			return new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
	}
}
