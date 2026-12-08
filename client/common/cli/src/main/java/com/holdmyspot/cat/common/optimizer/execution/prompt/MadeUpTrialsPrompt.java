package com.holdmyspot.cat.common.optimizer.execution.prompt;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Scenario;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.execution.MadeUpTrial;
import com.holdmyspot.cat.common.optimizer.execution.MadeUpTrialsJob;
import com.holdmyspot.cat.common.optimizer.execution.MadeUpTrialsProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/**
 * Renders the contract author's job of writing made-up trials for one evaluated assertion.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class MadeUpTrialsPrompt
{
	private static final String PROMPT_RESOURCE = "/optimizer/evaluator-selection/made-up-trials.md";
	private static final String RULES_RESOURCE = "/optimizer/proposal/prompt-tests.md";
	private static final String ACTIVITY_HEADING = "### Activity format";
	private static final String ACTIVITY_INTRODUCTION = """
		Write `trial_activity` as one object of CAT's version 1 activity format: an integer `format_version` of 1, an \
		`entries` array of records with `type` and `entry` fields, and a `received` array of the tool results as \
		strings. Where the rules below say `activity.json`, they mean your `trial_activity`, and where they say \
		`replies.json`, they mean your `trial_response`. Name the main agent `root` and write its messages in \
		`trial_response` alone, never in an entry of `root`.

		""";
	private static final String CLASS_SPREAD = " Write at least 3 made-up trials of every boundary class of the " +
		"development test cases and of every behavior of the requirement through which this assertion can fail, " +
		"including a class that you find hard to build trials for.";
	private static final String KIND_SPREAD = " Write at least 3 made-up trials of each kind.";
	private final JsonMapper json;
	private final PromptTemplate template;
	private final String activityFormat;

	/**
	 * Creates the prompt.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if a packaged resource cannot be read
	 */
	public MadeUpTrialsPrompt(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.json = json;
		this.template = PromptTemplate.load(PROMPT_RESOURCE);
		this.activityFormat = activityFormat();
	}

	/**
	 * Renders the job.
	 *
	 * @param job       the job, which fixes how many made-up trials to write
	 * @param assertion the evaluated assertion, with the text that the made-up trials are written from
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases, in the order of their numbers
	 * @return the author's prompt
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the test declares no assertion with the assertion's identifier, or the job
	 *                                  is {@link MadeUpTrialsJob#REPLACEMENT}, which {@link #renderReplacement} renders
	 */
	public String render(MadeUpTrialsJob job, EvaluatedAssertion assertion, PromptTest test, List<TestCase> cases)
	{
		requireThat(job, "job").isNotNull();
		if (job == MadeUpTrialsJob.REPLACEMENT)
			throw new IllegalArgumentException("A replacement names the class and kind that it replaces");
		return render(job, job.countRule(), assertion, test, cases);
	}

	/**
	 * Renders the job that writes the one trial that takes the place of a voided or repeated trial. The prompt names
	 * the class and kind of that trial and holds none of its content or verdicts.
	 *
	 * @param assertion  the evaluated assertion, with the text that the replacement is written from
	 * @param test       the assertion's prompt test
	 * @param cases      the development test cases, in the order of their numbers
	 * @param trialClass the class that the replacement must have
	 * @param kind       the kind that the replacement must have
	 * @return the author's prompt
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the test declares no assertion with the assertion's identifier
	 */
	public String renderReplacement(EvaluatedAssertion assertion, PromptTest test, List<TestCase> cases,
		String trialClass, MadeUpTrial.Kind kind)
	{
		requireThat(trialClass, "trialClass").isNotBlank();
		requireThat(kind, "kind").isNotNull();
		String countRule = MadeUpTrialsJob.REPLACEMENT.countRule() + " Its class is `" + trialClass +
			"` and its kind is `" + EnumNames.lowerCase(kind) + "`.";
		return render(MadeUpTrialsJob.REPLACEMENT, countRule, assertion, test, cases);
	}

	/**
	 * Renders the job that writes a new set of made-up trials in place of a set that failed the altered-assertion check.
	 * The prompt holds the altered texts that drew no differing verdict and no verdict of any evaluator.
	 *
	 * @param job       the job that wrote the failed set, which is the job of the new set
	 * @param assertion the evaluated assertion, with the text that the made-up trials are written from
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases, in the order of their numbers
	 * @param unmoved   the altered texts that drew no verdict that differs from an expected verdict on the failed set
	 * @return the author's prompt
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code job} is {@link MadeUpTrialsJob#REPLACEMENT}, or {@code unmoved} is empty
	 */
	public String renderReplacementSet(MadeUpTrialsJob job, EvaluatedAssertion assertion, PromptTest test,
		List<TestCase> cases, List<String> unmoved)
	{
		requireThat(job, "job").isNotNull();
		requireThat(unmoved, "unmoved").isNotEmpty();
		if (job == MadeUpTrialsJob.REPLACEMENT)
			throw new IllegalArgumentException("A replacement trial does not replace a set");
		StringBuilder countRule = new StringBuilder(job.countRule()).append("""
			 An earlier set of made-up trials that you wrote for this assertion did not depend on its wording, so it is \
			discarded. An evaluator that read the assertion with each of the texts below in its place still gave every \
			trial the verdict that you built the trial to get. Each text differs from the assertion's text in one \
			condition.
			""");
		for (String text : unmoved)
			countRule.append("\n- ").append(text);
		countRule.append("""


			Write the set anew, and keep nothing of the discarded one. Build the set so that, under each of those texts, \
			at least one made-up trial no longer gets the verdict that you built it to get, because an evaluator can \
			decide that trial only by reading the condition that the text changed.""");
		return render(job, countRule.toString(), assertion, test, cases);
	}

	/**
	 * Renders a job.
	 *
	 * @param job       the job
	 * @param countRule the sentences that tell the author how many made-up trials to write
	 * @param assertion the evaluated assertion
	 * @param test      the assertion's prompt test
	 * @param cases     the development test cases
	 * @return the author's prompt
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the test declares no assertion with the assertion's identifier
	 */
	private String render(MadeUpTrialsJob job, String countRule, EvaluatedAssertion assertion, PromptTest test,
		List<TestCase> cases)
	{
		requireThat(assertion, "assertion").isNotNull();
		requireThat(test, "test").isNotNull();
		requireThat(cases, "cases").isNotNull();
		EvidenceScope scope = assertion.scope();
		String activity = "";
		if (scope == EvidenceScope.ACTIONS)
			activity = activityFormat;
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
			"activity_format", activity,
			"result_schema", MadeUpTrialsProtocol.resultSchema(job)));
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
				assertions.add(assertion);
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

	/**
	 * Returns the activity format that CAT's prompt test rules describe, as the made-up trials of an actions
	 * assertion write it.
	 *
	 * @return the section
	 * @throws UncheckedIOException if the rules cannot be read
	 */
	private static String activityFormat()
	{
		String rules = PromptTemplate.load(RULES_RESOURCE).text();
		int start = rules.indexOf(ACTIVITY_HEADING);
		if (start == -1)
			throw new IllegalStateException(RULES_RESOURCE + " has no section '" + ACTIVITY_HEADING + "'");
		int bodyStart = rules.indexOf("\n\n", start) + 2;
		int end = rules.indexOf("\n### ", bodyStart);
		if (end == -1)
			end = rules.length();
		return ACTIVITY_HEADING + "\n\n" + ACTIVITY_INTRODUCTION + rules.substring(bodyStart, end).strip();
	}
}
