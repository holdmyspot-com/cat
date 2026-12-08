package com.holdmyspot.cat.common.optimizer.port.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link JudgeVersionContent}.
 */
public final class JudgeVersionContentTest
{
	private static final TrialProfile ROLE = new TrialProfile("judge-model", "high");
	private static final AssertionEvaluatorProfile JUDGE = new AssertionEvaluatorProfile(ROLE, "Judge the trial.",
		"The reply is brief.", "Pass only if every rubric item holds.", "{\"type\":\"object\"}", "Judge the replies.");
	private static final String SECTION = "Effects directory: <effects>\n\nNo tool calls\n";

	/**
	 * Creates the test.
	 */
	public JudgeVersionContentTest()
	{
	}

	/**
	 * Returns the judge and evidence section with one field changed, per row.
	 *
	 * @return the rows
	 */
	@DataProvider
	public static Object[][] changes()
	{
		return new Object[][]
			{
				{"prompt", new AssertionEvaluatorProfile(ROLE, "Judge the reply.", JUDGE.rubric(), JUDGE.decisionRule(),
					JUDGE.resultSchema(), JUDGE.responsePrompt()), SECTION},
				{"rubric", new AssertionEvaluatorProfile(ROLE, JUDGE.prompt(), "The reply is polite.", JUDGE.decisionRule(),
					JUDGE.resultSchema(), JUDGE.responsePrompt()), SECTION},
				{"decisionRule", new AssertionEvaluatorProfile(ROLE, JUDGE.prompt(), JUDGE.rubric(),
					"Pass if any rubric item holds.", JUDGE.resultSchema(), JUDGE.responsePrompt()), SECTION},
				{"resultSchema", new AssertionEvaluatorProfile(ROLE, JUDGE.prompt(), JUDGE.rubric(), JUDGE.decisionRule(),
					"{\"type\":\"array\"}", JUDGE.responsePrompt()), SECTION},
				{"responsePrompt", new AssertionEvaluatorProfile(ROLE, JUDGE.prompt(), JUDGE.rubric(), JUDGE.decisionRule(),
					JUDGE.resultSchema(), "Judge the answers."), SECTION},
				{"evidenceSection", JUDGE, SECTION + "File changes\n"}
			};
	}

	/**
	 * Verifies that a change to any text field of the judge profile, or to the rendered evidence section, changes the
	 * hash that a judge version registry records.
	 *
	 * @param field the changed field
	 * @param judge the judge profile
	 * @param section the evidence section
	 */
	@Test(dataProvider = "changes")
	public void changeAltersHash(String field, AssertionEvaluatorProfile judge, String section)
	{
		// Requirement: R-M1
		String original = VersionRegistry.hash(JudgeVersionContent.of(JUDGE, SECTION));
		requireThat(VersionRegistry.hash(JudgeVersionContent.of(judge, section)), field).isNotEqualTo(original);
	}

	/**
	 * Verifies that a change to the judge profile's model or effort leaves the hash unchanged, because each evaluator
	 * setting records them and a stale certification does not raise the evaluator version.
	 */
	@Test
	public void modelAndEffortLeaveTheHashUnchanged()
	{
		// Requirement: R-L32
		String original = VersionRegistry.hash(JudgeVersionContent.of(JUDGE, SECTION));
		AssertionEvaluatorProfile otherModel = JUDGE.withProfile(new TrialProfile("other-model", "high"));
		AssertionEvaluatorProfile otherEffort = JUDGE.withProfile(new TrialProfile("judge-model", "low"));

		requireThat(VersionRegistry.hash(JudgeVersionContent.of(otherModel, SECTION)), "otherModel").
			isEqualTo(original);
		requireThat(VersionRegistry.hash(JudgeVersionContent.of(otherEffort, SECTION)), "otherEffort").
			isEqualTo(original);
	}
}
