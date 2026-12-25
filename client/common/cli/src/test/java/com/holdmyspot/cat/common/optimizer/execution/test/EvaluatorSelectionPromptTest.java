package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsJob;
import com.holdmyspot.cat.common.optimizer.execution.TuningRecord;
import com.holdmyspot.cat.common.optimizer.execution.prompt.AssertionRewritePrompt;
import com.holdmyspot.cat.common.optimizer.execution.prompt.EvaluatorTrialsPrompt;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryStep;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.lang.reflect.RecordComponent;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Tests the instructions of the contract author's evaluator selection jobs.
 */
public final class EvaluatorSelectionPromptTest
{
	private final SelectionFixture fixture = new SelectionFixture();

	/**
	 * Creates the test.
	 */
	public EvaluatorSelectionPromptTest()
	{
	}

	/**
	 * Returns the packaged instructions.
	 *
	 * @return the resources
	 */
	@DataProvider
	public Object[][] resources()
	{
		return new Object[][]
			{
				{"/optimizer/evaluator-selection/evaluator-trials.md"},
				{"/optimizer/evaluator-selection/assertion-rewrite.md"},
				{"/optimizer/evaluator-selection/altered-texts.md"},
				{"/optimizer/evaluator-selection/refusal-analysis.md"},
				{"/optimizer/evaluator-selection/assertion-repair.md"}
			};
	}

	/**
	 * Verifies that the packaged instructions keep no design goals, name no design or plan identifier and ask the
	 * session to read, change and run nothing.
	 *
	 * @param resource the resource
	 */
	@Test(dataProvider = "resources")
	public void instructionsStandAlone(String resource)
	{
		// Requirement: R-L26
		// Requirement: R-L35
		// Requirement: R-I213
		// Requirement: R-I214
		String text = PromptTemplate.load(resource).text();
		requireThat(text, resource).doesNotContain("Design Goals").contains("Read no file, change no file and run no " +
			"command");
		requireThat(text.matches("(?s).*(\\bD\\d+\\b|\\bWI-\\d+|\\bR-[A-Z]\\d+).*"), "namesAnIdentifier").isFalse();
	}

	/**
	 * Verifies that an evaluator trials prompt for a response assertion holds the assertion, its requirement, the
	 * scenario, the development test cases and the count rule of its job, and no activity format.
	 */
	@Test
	public void evaluatorTrialsPromptHoldsTheMaterial()
	{
		// Requirement: R-L26
		EvaluatorTrialsPrompt prompt = new EvaluatorTrialsPrompt(fixture.json);
		String tuning = prompt.render(EvaluatorTrialsJob.TUNING, fixture.evaluated(), fixture.test,
			fixture.developmentCases());
		requireThat(tuning, "tuning").doesNotContain("{{count_rule}}").doesNotContain("{{assertion}}").
			doesNotContain("{{result_schema}}").contains("Write at least 40 evaluator trials.").
			contains(SelectionFixture.ORIGINAL_TEXT).contains("\"evidence_scope\"").contains("\"response\"").
			contains("\"evaluator_reason\"").contains("No tool can say what short means for this answer.").
			contains("\"too_long\"").contains("Explain the topic briefly.").contains("Explain {{topic}}.").
			contains("\"number\"").contains("\"expected_outcome\"").contains("\"boundary_class\"").
			doesNotContain("The main agent is named `root`");
		fixture.developmentCases().forEach(testCase -> requireThat(tuning, "tuning").
			contains(testCase.expectedOutcome()));
		String assertionCertification = prompt.render(EvaluatorTrialsJob.ASSERTION_CERTIFICATION, fixture.evaluated(),
			fixture.test,
			fixture.developmentCases());
		requireThat(assertionCertification, "assertionCertification").doesNotContain("{{count_rule}}").
			contains("The assertion's text is final. Write exactly 59 evaluator trials from it as it stands.").
			doesNotContain("Write at least 40 evaluator trials.");
	}

	/**
	 * Verifies that a replacement prompt asks for one trial of a named class and kind from the text as it stands, and
	 * that a replacement job cannot be rendered without them.
	 */
	@Test
	public void replacementPromptNamesClassAndKind()
	{
		// Requirement: R-L27
		EvaluatorTrialsPrompt prompt = new EvaluatorTrialsPrompt(fixture.json);
		String replacement = prompt.renderReplacement(fixture.evaluated(), fixture.test, fixture.developmentCases(),
			"too_long", EvaluatorTrial.Kind.CLEAR_FAIL, Optional.empty());
		requireThat(replacement, "replacement").doesNotContain("{{count_rule}}").doesNotContain("{{class_spread}}").
			doesNotContain("{{kind_spread}}").contains("Write exactly 1 evaluator trial from it as it stands.").
			contains("class is `too_long` and its kind is `clear_fail`").contains(SelectionFixture.ORIGINAL_TEXT).
			doesNotContain("Its expected verdict is");
		requireThat(prompt.renderReplacement(fixture.evaluated(), fixture.test, fixture.developmentCases(), "too_long",
			EvaluatorTrial.Kind.NEAR_BOUNDARY, Optional.of(Verdict.FAIL)), "required").
			contains("its kind is `near_boundary`. Its expected verdict is `fail`.");
		try
		{
			prompt.render(EvaluatorTrialsJob.REPLACEMENT, fixture.evaluated(), fixture.test, fixture.developmentCases());
			throw new AssertionError("A replacement without a class and kind was rendered");
		}
		catch (IllegalArgumentException _)
		{
			// Expected
		}
	}

	/**
	 * Verifies that the prompt for an actions assertion asks for a {@code trial_story} and not for a
	 * {@code trial_activity}, so that the author writes no activity in CAT's activity format, and that it tells the
	 * author not to rest a verdict on a field that a harness records as empty.
	 */
	@Test
	public void actionsPromptAsksForAStory()
	{
		// Requirement: R-I209
		String prompt = new EvaluatorTrialsPrompt(fixture.json).render(EvaluatorTrialsJob.TUNING,
			fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS), fixture.test,
			fixture.developmentCases());
		requireThat(prompt, "prompt").doesNotContain("{{activity_format}}").doesNotContain("{{story_format}}").
			doesNotContain("`trial_activity`").doesNotContain("`format_version`").contains("`trial_story`").
			contains("`trial_response`").contains("records as empty").doesNotContain("### Assertion examples");
	}

	/**
	 * Verifies that the prompt for an actions assertion names every kind of step that a trial story has and every field
	 * that a step has. The names come from the step types, so that a step or field that is added is named too. This
	 * test takes the place of the tests that the activity format's tool entry fields and question fields were named in
	 * the prompt, because the prompt no longer holds the activity format.
	 */
	@Test
	public void actionsPromptNamesEveryStoryStep()
	{
		// Requirement: R-I209
		String prompt = new EvaluatorTrialsPrompt(fixture.json).render(EvaluatorTrialsJob.TUNING,
			fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS), fixture.test,
			fixture.developmentCases());
		Set<String> fields = new LinkedHashSet<>();
		for (Class<?> type : StoryStep.class.getPermittedSubclasses())
		{
			try
			{
				String name = (String) type.getField("NAME").get(null);
				requireThat(prompt, "prompt").contains("`" + name + "`");
			}
			catch (ReflectiveOperationException e)
			{
				throw new AssertionError(e);
			}
			for (RecordComponent component : type.getRecordComponents())
				fields.add(component.getName().replaceAll("([A-Z])", "_$1").toLowerCase(Locale.ROOT));
		}
		fields.add(StoryStep.STEP_FIELD);
		fields.addAll(List.of("subagent_tokens", "duration_ms"));
		requireThat(fields, "fields").contains("exit_status").contains("by").contains("usage");
		for (String field : fields)
			requireThat(prompt, "prompt").contains("`" + field + "`");
	}

	/**
	 * Verifies that the prompt for an actions assertion says that {@code trial_response} is an array of arrays of
	 * strings, and that the result schema says so.
	 */
	@Test
	public void trialResponseIsAnArrayOfArrays()
	{
		// Requirement: R-L26
		String prompt = new EvaluatorTrialsPrompt(fixture.json).render(EvaluatorTrialsJob.TUNING,
			fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS), fixture.test,
			fixture.developmentCases());
		requireThat(prompt, "prompt").contains("an array of arrays of strings").
			contains("even when a turn has one message");
	}

	/**
	 * Verifies that the rewrite prompt holds the assertion, each trial with its expected verdict, both verdicts and
	 * whether it disagrees, and the development test cases.
	 */
	@Test
	public void rewritePromptHoldsEveryTrial()
	{
		// Requirement: R-L26
		EvaluatorTrial agreeing = new EvaluatorTrial("agreeing_trial", 1, "too_long", EvaluatorTrial.Kind.CLEAR_PASS,
			Verdict.PASS, "Meets the limit.", List.of(List.of("Two sentences.")), null, null);
		EvaluatorTrial disagreeing = new EvaluatorTrial("disagreeing_trial", 2, "too_long",
			EvaluatorTrial.Kind.NEAR_BOUNDARY, Verdict.PASS, "Sits on the limit.", List.of(List.of("Four sentences.")), null,
			null);
		List<TuningRecord> trials = List.of(
			new TuningRecord(agreeing, Map.of("claude", List.of(verdict(null, "Fine one."), verdict(null, "Fine two.")))),
			new TuningRecord(disagreeing, Map.of("claude", List.of(verdict(null, "Short enough."),
				verdict(null, "Short, too.")), "codex", List.of(verdict(null, "Short enough here."),
				verdict("too_long", "Too long.")))));
		String prompt = new AssertionRewritePrompt(fixture.json).render(fixture.evaluated(), trials, fixture.test,
			fixture.developmentCases());
		requireThat(prompt, "prompt").doesNotContain("{{").contains(SelectionFixture.ORIGINAL_TEXT).
			contains("agreeing_trial").contains("Fine one.").contains("disagreeing_trial").contains("Too long.").
			contains("Sits on the limit.").contains("\"harness\" : \"claude\"").contains("\"harness\" : \"codex\"").
			contains("\"disagreement\"").contains("\"expected_verdict\"");
		requireThat(prompt.indexOf("\"disagreement\" : false"), "agreeingFlag").isGreaterThan(-1);
		requireThat(prompt.indexOf("\"disagreement\" : true"), "disagreeingFlag").isGreaterThan(
			prompt.indexOf("\"disagreeing_trial\""));
		fixture.developmentCases().forEach(testCase -> requireThat(prompt, "prompt").
			contains(testCase.expectedOutcome()));
	}

	/**
	 * Verifies that the rewrite prompt holds the project changes of a trial of an assertion that reads the agent's
	 * actions.
	 */
	@Test
	public void rewritePromptHoldsProjectChanges()
	{
		// Requirement: R-L26
		TrialStory story = new TrialStory(List.of(List.of(new StoryStep.WriteMessage(null, "Done."))));
		EvaluatorTrial trial = new EvaluatorTrial("acting_trial", 1, "too_long", EvaluatorTrial.Kind.NEAR_BOUNDARY,
			Verdict.PASS, "Edits a file.", List.of(List.of("Done.")), story,
			List.of(new EvaluatorTrial.ProjectChange("notes.md", "changed"), new EvaluatorTrial.ProjectChange("old.md",
			null)));
		List<TuningRecord> trials = List.of(new TuningRecord(trial,
			Map.of("claude", List.of(verdict(null, "Fine one."), verdict("too_long", "Too long.")))));

		String prompt = new AssertionRewritePrompt(fixture.json).render(fixture.evaluated("Edits only notes.md.",
			EvidenceScope.ACTIONS), trials, fixture.test, fixture.developmentCases());

		requireThat(prompt, "prompt").contains("\"project_changes\"").contains("\"path\" : \"notes.md\"").
			contains("\"content\" : \"changed\"").contains("\"path\" : \"old.md\"");
	}

	/**
	 * Returns a verdict.
	 *
	 * @param behavior  the failure behavior, or {@code null} for a pass
	 * @param rationale the rationale
	 * @return the verdict
	 */
	private static AssertionVerdict verdict(String behavior, String rationale)
	{
		return new AssertionVerdict(SelectionFixture.ASSERTION_ID, behavior, rationale);
	}
}
