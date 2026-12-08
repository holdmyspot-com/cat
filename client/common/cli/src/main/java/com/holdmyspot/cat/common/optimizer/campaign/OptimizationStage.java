package com.holdmyspot.cat.common.optimizer.campaign;

import java.util.Locale;

/**
 * A stage of an optimization, which the token usage profile groups nested sessions by. A session belongs to the stage
 * that was running when it started.
 */
public enum OptimizationStage
{
	/**
	 * The contract author's writing of the contract.
	 */
	DERIVATION,
	/**
	 * Lint of the contract's prompt tests.
	 */
	LINT,
	/**
	 * Choosing the judge of each judged assertion. It runs inside lint and again after the guard pilot.
	 */
	JUDGE_SELECTION,
	/**
	 * The guard pilot.
	 */
	GUARD_PILOT,
	/**
	 * Development trials and the prompt author's rounds.
	 */
	DEVELOPMENT,
	/**
	 * The baseline trials of the incumbent.
	 */
	BASELINE,
	/**
	 * Certification attempts, with their control and incumbent trials.
	 */
	CERTIFICATION,
	/**
	 * The audit of a certified assertion.
	 */
	AUDIT,
	/**
	 * A contract or test revision.
	 */
	REVISION;

	/**
	 * Returns the stage's name as the profile and its stored records spell it.
	 *
	 * @return the lower-case name, with a space between words
	 */
	public String label()
	{
		return name().toLowerCase(Locale.ROOT).replace("judge", "evaluator").replace('_', ' ');
	}

	/**
	 * Returns the stage that a trial of a purpose belongs to.
	 *
	 * @param purpose why the trial runs
	 * @return the stage
	 */
	public static OptimizationStage of(Purpose purpose)
	{
		return switch (purpose)
		{
			case DEVELOPMENT, RACE, DIAGNOSTIC, PROMOTION, REPRODUCTION -> DEVELOPMENT;
			case BASELINE -> BASELINE;
			case FORMAL, CONTROL, INCUMBENT -> CERTIFICATION;
		};
	}
}
