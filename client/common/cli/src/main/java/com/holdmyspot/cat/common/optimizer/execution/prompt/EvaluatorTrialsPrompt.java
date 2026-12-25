package com.holdmyspot.cat.common.optimizer.execution.prompt;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Scenario;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsJob;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Renders the contract author's job of writing evaluator trials for one evaluated assertion.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class EvaluatorTrialsPrompt
{
	private static final String PROMPT_RESOURCE = "/optimizer/evaluator-selection/evaluator-trials.md";
	private static final String STORY_FORMAT = """
		### Trial story

		Write `trial_story` as an array with one element for each turn of the test case. Each element is an array of \
		steps, in the order in which they happened. CAT turns the story into the record that each harness makes of the \
		trial, and takes the main agent's messages from it: a turn ends with a `write_message` step of the main agent, \
		which is its final message. Write the command and the report as the agent saw them, because CAT adds what \
		each harness adds around them.

		Each step is an object whose `step` field names its kind. There are four kinds, and no others:

		- `write_message`: a message. `text` is the message. `by` is the label of the child that wrote it, and is left \
		out for the main agent. Write every message that the main agent sent in the turn.
		- `run_command`: a shell command. `command` is the command text alone, without a `bash -lc` wrapper. `output` \
		is what it printed, and is left out for no output. `exit_status` is its exit status as an integer, and is left \
		out for 0. `received` is what the agent was shown, and is left out when that is `output`. `by` is the label of \
		the child that ran it, and is left out for the main agent.
		- `start_child`: the main agent starts a child and waits for its report. `child` is a label that you choose and \
		use in every later step of that child. `name` is the name that the main agent gave the child, and may be left \
		out. `prompt` is the assignment.
		- `receive_reply`: the main agent receives the child's report. `child` is the label. `text` is the report, and \
		is left out when it is the text of the child's last `write_message`, which is the usual case. `usage` is an \
		object with the integers `subagent_tokens` and `duration_ms`, and is left out unless the trial turns on it.

		A child acts only after its `start_child` and before its `receive_reply`, and replies once. Write nothing \
		else that happened: a tool other than a shell command, a question to the user and a message sent to a child \
		have no step.

		A harness records some of these fields as empty. Codex records the `prompt` of a child as empty, and the \
		evaluator on Codex reads no assignment. Never rest a verdict on a field that a harness records as empty: \
		CAT drops it for that harness, and the trial would then get a verdict that you did not build it to get.""";
	private static final String CLASS_SPREAD = " Write at least 3 evaluator trials of every boundary class of the " +
		"development test cases and of every behavior of the requirement through which this assertion can fail, " +
		"including a class that you find hard to build trials for. In each of these classes, write at least one " +
		"evaluator trial that expects `pass` and at least one that expects `fail`.";
	private static final String KIND_SPREAD = " Write at least 3 evaluator trials of each kind.";
	private final JsonMapper json;
	private final PromptTemplate template;

	/**
	 * Creates the prompt.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if a packaged resource cannot be read
	 */
	public EvaluatorTrialsPrompt(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.json = json;
		this.template = PromptTemplate.load(PROMPT_RESOURCE);
	}

	/**
	 * Renders the job.
	 *
	 * @param job       the job, which fixes how many evaluator trials to write
	 * @param assertion the evaluated assertion, with the text that the evaluator trials are written from
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases, in the order of their numbers
	 * @return the author's prompt
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the test declares no assertion with the assertion's identifier, or the job is
	 *                                  {@link EvaluatorTrialsJob#REPLACEMENT}, which {@link #renderReplacement}
	 *                                  renders
	 */
	public String render(EvaluatorTrialsJob job, EvaluatedAssertion assertion, PromptTest test, List<TestCase> cases)
	{
		requireThat(job, "job").isNotNull();
		if (job == EvaluatorTrialsJob.REPLACEMENT)
			throw new IllegalArgumentException("A replacement names the class and kind that it replaces");
		return render(job, job.countRule(), assertion, test, cases);
	}

	/**
	 * Renders the job that writes the one trial that takes the place of a faulty or repeated trial. The prompt names
	 * the class and kind of that trial, and the expected verdict that the replacement must have if the set needs one, and
	 * holds none of the trial's content and no evaluator's verdict.
	 *
	 * @param assertion  the evaluated assertion, with the text that the replacement is written from
	 * @param test       the assertion's prompt test
	 * @param cases      the development test cases, in the order of their numbers
	 * @param trialClass the class that the replacement must have
	 * @param kind       the kind that the replacement must have
	 * @param required   the expected verdict that the replacement must have, or empty if the set allows either
	 * @return the author's prompt
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the test declares no assertion with the assertion's identifier
	 */
	public String renderReplacement(EvaluatedAssertion assertion, PromptTest test, List<TestCase> cases,
		String trialClass, EvaluatorTrial.Kind kind, Optional<Verdict> required)
	{
		requireThat(trialClass, "trialClass").isNotBlank();
		requireThat(kind, "kind").isNotNull();
		requireThat(required, "required").isNotNull();
		String countRule = EvaluatorTrialsJob.REPLACEMENT.countRule() + " Its class is `" + trialClass +
			"` and its kind is `" + EnumNames.lowerCase(kind) + "`.";
		if (required.isPresent())
			countRule += " Its expected verdict is `" + EnumNames.lowerCase(required.orElseThrow()) + "`.";
		return render(EvaluatorTrialsJob.REPLACEMENT, countRule, assertion, test, cases);
	}

	/**
	 * Renders the job that writes a new set of evaluator trials in place of a set that failed the wording sensitivity
	 * check. The prompt holds the altered texts that drew no differing verdict and no verdict of any evaluator.
	 *
	 * @param job       the job that wrote the failed set, which is the job of the new set
	 * @param assertion the evaluated assertion, with the text that the evaluator trials are written from
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases, in the order of their numbers
	 * @param unmoved   the altered texts that drew no verdict that differs from an expected verdict on the failed set
	 * @return the author's prompt
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code job} is {@link EvaluatorTrialsJob#REPLACEMENT}, or {@code unmoved} is
	 *                                  empty
	 */
	public String renderReplacementSet(EvaluatorTrialsJob job, EvaluatedAssertion assertion, PromptTest test,
		List<TestCase> cases, List<String> unmoved)
	{
		requireThat(job, "job").isNotNull();
		requireThat(unmoved, "unmoved").isNotEmpty();
		if (job == EvaluatorTrialsJob.REPLACEMENT)
			throw new IllegalArgumentException("A replacement trial does not replace a set");
		StringBuilder countRule = new StringBuilder(job.countRule()).append("""
			 An earlier set of evaluator trials that you wrote for this assertion did not depend on its wording, so it is \
			discarded. An evaluator that read the assertion with each of the texts below in its place still gave every \
			trial the verdict that you built the trial to get. Each text differs from the assertion's text in one \
			condition.
			""");
		for (String text : unmoved)
			countRule.append("\n- ").append(text);
		countRule.append("""


			Write the set anew, and keep nothing of the discarded one. Build the set so that, under each of those texts, \
			at least one evaluator trial no longer gets the verdict that you built it to get, because an evaluator can \
			decide that trial only by reading the condition that the text changed.""");
		return render(job, countRule.toString(), assertion, test, cases);
	}

	/**
	 * Renders a job.
	 *
	 * @param job       the job
	 * @param countRule the sentences that tell the author how many evaluator trials to write
	 * @param assertion the evaluated assertion
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases
	 * @return the author's prompt
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the test declares no assertion with the assertion's identifier
	 */
	private String render(EvaluatorTrialsJob job, String countRule, EvaluatedAssertion assertion, PromptTest test,
		List<TestCase> cases)
	{
		requireThat(assertion, "assertion").isNotNull();
		requireThat(test, "test").isNotNull();
		requireThat(cases, "cases").isNotNull();
		EvidenceScope scope = assertion.scope();
		String story = "";
		if (scope == EvidenceScope.ACTIONS)
			story = STORY_FORMAT;
		String classSpread = "";
		String kindSpread = "";
		if (job.spread())
		{
			classSpread = CLASS_SPREAD;
			kindSpread = KIND_SPREAD;
		}
		return template.fill(Map.of(
			"assertion", SelectionJson.assertion(json, assertion),
			"scenario", scenario(test, assertion.assertion()),
			"test_cases", SelectionJson.testCases(json, test, cases, scope),
			"count_rule", countRule,
			"class_spread", classSpread,
			"kind_spread", kindSpread,
			"story_format", story,
			"result_schema", EvaluatorTrialsProtocol.resultSchema(job)));
	}

	/**
	 * Renders the test's scenario with the assertion's text in place of the declared one.
	 *
	 * @param test      the prompt test
	 * @param assertion the assertion with the text to show
	 * @return the scenario
	 * @throws IllegalArgumentException if the test declares no assertion with the assertion's identifier
	 */
	private static String scenario(PromptTest test, Assertion assertion)
	{
		Scenario declared = test.scenario();
		List<Assertion> assertions = new ArrayList<>(declared.assertions().size());
		boolean found = false;
		for (Assertion candidate : declared.assertions())
		{
			if (candidate.id().equals(assertion.id()))
			{
				assertions.add(assertion.withoutCriteria());
				found = true;
			}
			else
				assertions.add(candidate);
		}
		if (!found)
		{
			throw new IllegalArgumentException("The test '" + test.id() + "' declares no assertion '" + assertion.id() +
				"'");
		}
		return new Scenario(declared.variables(), declared.turns(), declared.expectedBehavior(), assertions).render();
	}
}
