package com.holdmyspot.cat.common.optimizer.execution.prompt;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.execution.RefusalAnalysisProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.json.JsonMapper;

/**
 * Renders the evaluator refusal analyst's job of finding why CAT refused assertion evaluators' answers.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class RefusalAnalysisPrompt
{
	private static final String PROMPT_RESOURCE = "/optimizer/evaluator-selection/refusal-analysis.md";
	private static final Pattern BACKTICKS = Pattern.compile("`+");
	private final JsonMapper json;
	private final PromptTemplate template;

	/**
	 * One refused answer, with what drew it.
	 *
	 * @param record   the name of the file that records the session, or {@code none} when it is not recorded
	 * @param harness  the name of the harness that ran the session
	 * @param model    the model of the session
	 * @param effort   the effort of the session
	 * @param trial    the identifier of the evaluator trial that the session read
	 * @param testCase the number of the trial's development test case, from one
	 * @param reason   CAT's reason for refusing the answer, as the analysis names it
	 * @param refusal  CAT's refusal of the answer
	 * @param prompt   the whole prompt that the session received, with the places of its evidence replaced by labels
	 * @param answer   the session's final message
	 */
	public record RefusedAnswer(String record, String harness, String model, String effort, String trial, int testCase,
		String reason, String refusal, String prompt, String answer)
	{
		/**
		 * Creates a refused answer.
		 *
		 * @param record   the name of the file that records the session, or {@code none} when it is not recorded
		 * @param harness  the name of the harness that ran the session
		 * @param model    the model of the session
		 * @param effort   the effort of the session
		 * @param trial    the identifier of the evaluator trial that the session read
		 * @param testCase the number of the trial's development test case, from one
		 * @param reason   CAT's reason for refusing the answer, as the analysis names it
		 * @param refusal  CAT's refusal of the answer
		 * @param prompt   the whole prompt that the session received, with the places of its evidence replaced by
		 *                 labels
		 * @param answer   the session's final message
		 * @throws NullPointerException if any argument is null
		 */
		public RefusedAnswer
		{
			requireThat(record, "record").isNotNull();
			requireThat(harness, "harness").isNotNull();
			requireThat(model, "model").isNotNull();
			requireThat(effort, "effort").isNotNull();
			requireThat(trial, "trial").isNotNull();
			requireThat(reason, "reason").isNotNull();
			requireThat(refusal, "refusal").isNotNull();
			requireThat(prompt, "prompt").isNotNull();
			requireThat(answer, "answer").isNotNull();
		}
	}

	/**
	 * Why CAT asks for an analysis, and the refused answers that it holds.
	 *
	 * @param trigger {@code second_refusal}, {@code refusal_rate} or {@code pre_check}
	 * @param asked   the number of first answers that the harness gave for the text
	 * @param refused the number of those first answers that CAT refused
	 * @param answers the refused answers, in the order in which their sessions were prepared
	 */
	public record RefusalEvidence(String trigger, int asked, int refused, List<RefusedAnswer> answers)
	{
		/**
		 * Creates the evidence.
		 *
		 * @param trigger {@code second_refusal}, {@code refusal_rate} or {@code pre_check}
		 * @param asked   the number of first answers that the harness gave for the text
		 * @param refused the number of those first answers that CAT refused
		 * @param answers the refused answers, in the order in which their sessions were prepared
		 * @throws NullPointerException     if {@code trigger} or {@code answers} are null
		 * @throws IllegalArgumentException if {@code trigger} is blank or {@code answers} is empty
		 */
		public RefusalEvidence
		{
			requireThat(trigger, "trigger").isNotBlank();
			requireThat(answers, "answers").isNotEmpty();
			answers = List.copyOf(answers);
		}
	}

	/**
	 * Creates the prompt.
	 *
	 * @param json the operation-owned JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 * @throws UncheckedIOException if the packaged prompt cannot be read
	 */
	public RefusalAnalysisPrompt(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.json = json;
		this.template = PromptTemplate.load(PROMPT_RESOURCE);
	}

	/**
	 * Renders the job.
	 *
	 * @param assertion    the evaluated assertion, with the text that the refused answers decided
	 * @param rubric       the rubric that the evaluator prompt gives for the assertion
	 * @param decisionRule the decision rule that the evaluator prompt gives for the assertion
	 * @param test         the assertion's prompt test
	 * @param cases        the development test cases
	 * @param evidence     why CAT asks, and the refused answers
	 * @return the analyst's prompt
	 * @throws NullPointerException if any argument is null
	 */
	public String render(EvaluatedAssertion assertion, String rubric, String decisionRule, PromptTest test,
		List<TestCase> cases, RefusalEvidence evidence)
	{
		requireThat(assertion, "assertion").isNotNull();
		requireThat(rubric, "rubric").isNotNull();
		requireThat(decisionRule, "decisionRule").isNotNull();
		requireThat(test, "test").isNotNull();
		requireThat(cases, "cases").isNotNull();
		requireThat(evidence, "evidence").isNotNull();
		String trigger = SelectionJson.pretty(json, json.createObjectNode().
			put("trigger", evidence.trigger()).
			put("asked", evidence.asked()).
			put("refused", evidence.refused()));
		return template.fill(Map.of(
			"assertion", SelectionJson.assertion(json, assertion),
			"rubric", rubric,
			"decision_rule", decisionRule,
			"trigger", trigger,
			"refusals", refusals(evidence.answers()),
			"test_cases", SelectionJson.testCases(json, test, cases, assertion.scope()),
			"result_schema", RefusalAnalysisProtocol.resultSchema()));
	}

	/**
	 * Renders the refused answers, each under a heading of its own, with each prompt and answer in a fence that no run
	 * of backticks in it closes.
	 *
	 * @param answers the refused answers
	 * @return the rendered answers
	 */
	private static String refusals(List<RefusedAnswer> answers)
	{
		StringBuilder rendered = new StringBuilder(4096);
		for (int i = 0; i < answers.size(); ++i)
		{
			RefusedAnswer answer = answers.get(i);
			if (i > 0)
				rendered.append("\n\n");
			rendered.append("#### Refused answer ").append(i + 1).append("\n\n").
				append("- record: `").append(answer.record()).append("`\n").
				append("- harness: `").append(answer.harness()).append("`, model: `").append(answer.model()).
				append("`, effort: `").append(answer.effort()).append("`\n").
				append("- evaluator trial: `").append(answer.trial()).append("`, test case: ").append(answer.testCase()).
				append('\n').
				append("- reason: `").append(answer.reason()).append("`\n").
				append("- refusal: ").append(answer.refusal()).append("\n\n").
				append("The prompt that the evaluator received:\n\n").
				append(fenced(answer.prompt())).append("\n\n").
				append("The evaluator's final message:\n\n").
				append(fenced(answer.answer()));
		}
		return rendered.toString();
	}

	/**
	 * Returns a text in a fence that is longer than every run of backticks in it.
	 *
	 * @param text the text
	 * @return the fenced text
	 */
	private static String fenced(String text)
	{
		int longest = 2;
		Matcher run = BACKTICKS.matcher(text);
		while (run.find())
			longest = Math.max(longest, run.end() - run.start());
		String fence = "`".repeat(longest + 1);
		return fence + "text\n" + text + "\n" + fence;
	}
}
