package com.holdmyspot.cat.common.optimizer.execution.prompt;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Scenario;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.execution.MadeUpTrialsJob;
import com.holdmyspot.cat.common.optimizer.execution.MadeUpTrialsProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;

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
	 * @throws IllegalArgumentException if the test declares no assertion with the assertion's identifier
	 */
	public String render(MadeUpTrialsJob job, EvaluatedAssertion assertion, PromptTest test, List<TestCase> cases)
	{
		requireThat(job, "job").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		requireThat(test, "test").isNotNull();
		requireThat(cases, "cases").isNotNull();
		EvidenceScope scope = assertion.scope();
		String activity = "";
		if (scope == EvidenceScope.ACTIONS)
			activity = activityFormat;
		return template.fill(Map.of(
			"assertion", SelectionJson.assertion(json, assertion),
			"scenario", scenario(test, assertion.assertion()),
			"test_cases", SelectionJson.testCases(json, test, cases, scope),
			"count_rule", job.countRule(),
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
