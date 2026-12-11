package com.holdmyspot.cat.common.optimizer.port.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link EvaluatorVersionContent}.
 */
public final class EvaluatorVersionContentTest
{
	private static final TrialProfile ROLE = new TrialProfile("evaluator-model", "high");
	private static final AssertionEvaluatorProfile EVALUATOR = new AssertionEvaluatorProfile(ROLE, "Evaluate the trial.",
		"The reply is brief.", "Pass only if every rubric item holds.", "{\"type\":\"object\"}", "Evaluate the replies.");
	private static final String SECTION = "Effects directory: <effects>\n\nNo tool calls\n";

	/**
	 * Creates the test.
	 */
	public EvaluatorVersionContentTest()
	{
	}

	/**
	 * Returns the evaluator and evidence section with one field changed, per row.
	 *
	 * @return the rows
	 */
	@DataProvider
	public static Object[][] changes()
	{
		return new Object[][]
			{
				{"prompt", new AssertionEvaluatorProfile(ROLE, "Evaluate the reply.", EVALUATOR.rubric(),
					EVALUATOR.decisionRule(),
					EVALUATOR.resultSchema(), EVALUATOR.responsePrompt()), SECTION},
				{"rubric", new AssertionEvaluatorProfile(ROLE, EVALUATOR.prompt(), "The reply is polite.",
					EVALUATOR.decisionRule(),
					EVALUATOR.resultSchema(), EVALUATOR.responsePrompt()), SECTION},
				{"decisionRule", new AssertionEvaluatorProfile(ROLE, EVALUATOR.prompt(), EVALUATOR.rubric(),
					"Pass if any rubric item holds.", EVALUATOR.resultSchema(), EVALUATOR.responsePrompt()), SECTION},
				{"resultSchema", new AssertionEvaluatorProfile(ROLE, EVALUATOR.prompt(), EVALUATOR.rubric(),
					EVALUATOR.decisionRule(),
					"{\"type\":\"array\"}", EVALUATOR.responsePrompt()), SECTION},
				{"responsePrompt", new AssertionEvaluatorProfile(ROLE, EVALUATOR.prompt(), EVALUATOR.rubric(),
					EVALUATOR.decisionRule(),
					EVALUATOR.resultSchema(), "Evaluate the answers."), SECTION},
				{"evidenceSection", EVALUATOR, SECTION + "File changes\n"}
			};
	}

	/**
	 * Verifies that a change to any text field of the evaluator profile, or to the rendered evidence section, changes the
	 * hash that an evaluator version registry records.
	 *
	 * @param field the changed field
	 * @param evaluator the evaluator profile
	 * @param section the evidence section
	 */
	@Test(dataProvider = "changes")
	public void changeAltersHash(String field, AssertionEvaluatorProfile evaluator, String section)
	{
		// Requirement: R-M1
		String original = VersionRegistry.hash(EvaluatorVersionContent.of(EVALUATOR, SECTION));
		requireThat(VersionRegistry.hash(EvaluatorVersionContent.of(evaluator, section)), field).isNotEqualTo(original);
	}

	/**
	 * Verifies that a change to the evaluator profile's model or effort leaves the hash unchanged, because each evaluator
	 * setting records them and a stale evaluator setting does not raise the evaluator version.
	 */
	@Test
	public void modelAndEffortLeaveTheHashUnchanged()
	{
		// Requirement: R-L32
		String original = VersionRegistry.hash(EvaluatorVersionContent.of(EVALUATOR, SECTION));
		AssertionEvaluatorProfile otherModel = EVALUATOR.withProfile(new TrialProfile("other-model", "high"));
		AssertionEvaluatorProfile otherEffort = EVALUATOR.withProfile(new TrialProfile("evaluator-model", "low"));

		requireThat(VersionRegistry.hash(EvaluatorVersionContent.of(otherModel, SECTION)), "otherModel").
			isEqualTo(original);
		requireThat(VersionRegistry.hash(EvaluatorVersionContent.of(otherEffort, SECTION)), "otherEffort").
			isEqualTo(original);
	}
}
