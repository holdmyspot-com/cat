package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.Purpose;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the stage that a trial's purpose belongs to.
 */
public final class OptimizationStageTest
{
	/**
	 * Creates the test.
	 */
	public OptimizationStageTest()
	{
	}

	/**
	 * Supplies each trial purpose with the stage whose token usage it counts toward.
	 *
	 * @return the purpose and its stage
	 */
	@DataProvider
	public Object[][] purposes()
	{
		return new Object[][]
			{
				{Purpose.DEVELOPMENT, OptimizationStage.DEVELOPMENT},
				{Purpose.RACE, OptimizationStage.DEVELOPMENT},
				{Purpose.DIAGNOSTIC, OptimizationStage.DEVELOPMENT},
				{Purpose.PROMOTION, OptimizationStage.DEVELOPMENT},
				{Purpose.REPRODUCTION, OptimizationStage.DEVELOPMENT},
				{Purpose.BASELINE, OptimizationStage.BASELINE},
				{Purpose.FORMAL, OptimizationStage.PROMPT_CERTIFICATION},
				{Purpose.CONTROL, OptimizationStage.PROMPT_CERTIFICATION},
				{Purpose.INCUMBENT, OptimizationStage.PROMPT_CERTIFICATION}
			};
	}

	/**
	 * Verifies that a trial belongs to the stage that was running when it started, with a prompt certification attempt's
	 * control and incumbent trials in the prompt certification stage.
	 *
	 * @param purpose why the trial runs
	 * @param expected the stage that the trial belongs to
	 */
	@Test(dataProvider = "purposes")
	public void trialStageFollowsPurpose(Purpose purpose, OptimizationStage expected)
	{
		// Requirement: R-E17
		requireThat(OptimizationStage.of(purpose), "stage").isEqualTo(expected);
	}

	/**
	 * Verifies that every purpose has a stage.
	 */
	@Test
	public void everyPurposeHasAStage()
	{
		// Requirement: R-E17
		for (Purpose purpose : Purpose.values())
			requireThat(OptimizationStage.of(purpose), "stage(" + purpose + ")").isNotNull();
	}
}
