package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * The contract author's settlement of the disagreements on an assertion's assertion tuning trials.
 *
 * @param assertionText        the rewritten text, or {@code null} when no settlement is a rewrite
 * @param measurableConditions the measurable conditions that the text puts in place of degree words
 * @param settlements          one settlement for each disagreement
 */
public record AssertionRewrite(String assertionText, List<MeasurableCondition> measurableConditions,
	List<Settlement> settlements)
{
	/**
	 * How the author settled one disagreement.
	 */
	public enum Kind
	{
		/**
		 * The expected verdict is right and the text is rewritten to say where passing ends.
		 */
		REWRITE,
		/**
		 * The author built the trial wrong, so the other verdict is the expected verdict.
		 */
		CHANGE_EXPECTED_VERDICT,
		/**
		 * The requirement does not decide the trial, so the trial is faulty and is dropped.
		 */
		FAULTY
	}

	/**
	 * A measurable condition that a rewritten text puts in place of a degree word.
	 *
	 * @param degreeWord the word that admits more or less of a property
	 * @param condition  the condition that says where passing ends
	 */
	public record MeasurableCondition(String degreeWord, String condition)
	{
		/**
		 * Creates a condition.
		 *
		 * @param degreeWord the word
		 * @param condition  the condition
		 * @throws NullPointerException     if an argument is null
		 * @throws IllegalArgumentException if an argument is blank
		 */
		public MeasurableCondition
		{
			requireThat(degreeWord, "degreeWord").isNotBlank();
			requireThat(condition, "condition").isNotBlank();
		}
	}

	/**
	 * The settlement of one disagreement.
	 *
	 * @param trialId    the disagreeing trial
	 * @param kind       how it was settled
	 * @param reason     why, citing the assertion's text or requirement and the part of the trial that decide it
	 */
	public record Settlement(String trialId, Kind kind, String reason)
	{
		/**
		 * Creates a settlement.
		 *
		 * @param trialId the disagreeing trial
		 * @param kind    how it was settled
		 * @param reason  why
		 * @throws NullPointerException     if an argument is null
		 * @throws IllegalArgumentException if a text is blank
		 */
		public Settlement
		{
			requireThat(trialId, "trialId").isNotBlank();
			requireThat(kind, "kind").isNotNull();
			requireThat(reason, "reason").isNotBlank();
		}
	}

	/**
	 * Creates a rewrite.
	 *
	 * @param assertionText        the rewritten text, or {@code null}
	 * @param measurableConditions the measurable conditions
	 * @param settlements          the settlements
	 * @throws NullPointerException     if {@code measurableConditions} or {@code settlements} are null
	 * @throws IllegalArgumentException if {@code assertionText} is blank, {@code settlements} is empty, or some
	 *                                  settlement is a rewrite exactly when {@code assertionText} is null
	 */
	public AssertionRewrite
	{
		if (assertionText != null)
			requireThat(assertionText, "assertionText").isNotBlank();
		requireThat(measurableConditions, "measurableConditions").isNotNull();
		requireThat(settlements, "settlements").isNotEmpty();
		measurableConditions = List.copyOf(measurableConditions);
		settlements = List.copyOf(settlements);
		boolean rewrites = settlements.stream().anyMatch(settlement -> settlement.kind() == Kind.REWRITE);
		if (rewrites == (assertionText == null))
		{
			throw new IllegalArgumentException("The text is given exactly when some settlement is a rewrite. " +
				"assertionText: " + assertionText + ", settlements: " + settlements);
		}
	}
}
