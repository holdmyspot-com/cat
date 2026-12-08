package com.holdmyspot.cat.common.optimizer.report.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.TrialState;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link EnumNames}.
 */
public final class EnumNamesTest
{
	/**
	 * Creates the test.
	 */
	public EnumNamesTest()
	{
	}

	/**
	 * Returns each constant that earlier versions spelled with the evaluator's name.
	 *
	 * @return the constant, its name today and its name in earlier versions
	 */
	@DataProvider
	public Object[][] renamed()
	{
		return new Object[][]
			{
				{OnToolFailure.EVALUATOR, "evaluator", "judge"},
				{TrialState.EVALUATED, "evaluated", "judged"},
				{SessionRole.EVALUATOR, "evaluator", "judge"},
				{OptimizationStage.EVALUATOR_SELECTION, "evaluator_selection", "judge_selection"},
				{LintCheck.EVALUATED_ASSERTIONS, "evaluated_assertions", "judged_assertions"},
				{MeasurementCondition.EVALUATOR, "evaluator", "judge"},
				{MeasurementCondition.EVALUATOR_HARNESS, "evaluator_harness", "judge_harness"}
			};
	}

	/**
	 * Verifies that a constant is written with the evaluator's name and read from either its name or the evaluator's name
	 * that earlier versions wrote.
	 *
	 * @param <E> the constant's type
	 * @param constant the constant
	 * @param current the name that CAT writes
	 * @param earlier the name that earlier versions wrote
	 */
	@Test(dataProvider = "renamed")
	@SuppressWarnings("unchecked")
	public <E extends Enum<E>> void writesEvaluatorNameAndReadsBoth(Enum<?> constant, String current,
		String earlier)
	{
		// Requirement: R-L33
		Class<E> type = (Class<E>) constant.getDeclaringClass();

		requireThat(EnumNames.lowerCase(constant), "written").isEqualTo(current);
		requireThat(EnumNames.parse(current, type), "parsedCurrent").isEqualTo(constant);
		requireThat(EnumNames.parse(earlier, type), "parsedEarlier").isEqualTo(constant);
	}

	/**
	 * Verifies that the token usage profile spells the role and the stage with the evaluator's name.
	 */
	@Test
	public void labelsNameTheEvaluator()
	{
		// Requirement: R-L33
		requireThat(SessionRole.EVALUATOR.label(), "role").isEqualTo("evaluator");
		requireThat(OptimizationStage.EVALUATOR_SELECTION.label(), "stage").isEqualTo("evaluator selection");
	}

	/**
	 * Verifies that a name that is no constant is still refused.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void refusesUnknownName()
	{
		EnumNames.parse("judges", TrialState.class);
	}
}
