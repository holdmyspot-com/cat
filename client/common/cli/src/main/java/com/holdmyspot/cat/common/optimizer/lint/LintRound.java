package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * How one lint repair round ended for one prompt test that it repaired, as the test's later rounds receive it.
 *
 * @param number  the round's number among the loop's rounds, from 1
 * @param test    the prompt test
 * @param outcome how the round ended for the test
 * @param detail  the contract author's reasons for a revised or sound test or for a requirement change, or the
 *                problems of a refused round
 */
public record LintRound(int number, String test, Outcome outcome, String detail)
{
	/**
	 * Creates a round's ending for a test.
	 *
	 * @param number  the round's number among the loop's rounds, from 1
	 * @param test    the prompt test
	 * @param outcome how the round ended for the test
	 * @param detail  the reasons or the problems
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code number} is not positive, or {@code test} or {@code detail} are blank
	 */
	public LintRound
	{
		requireThat(number, "number").isPositive();
		requireThat(test, "test").isNotBlank();
		requireThat(outcome, "outcome").isNotNull();
		requireThat(detail, "detail").isNotBlank();
	}

	/**
	 * How a lint repair round ended for a test.
	 */
	public enum Outcome
	{
		/**
		 * The contract author revised the test, and CAT accepted the revision.
		 */
		REVISED,
		/**
		 * The contract author reported the flagged test sound, and CAT accepted the report.
		 */
		SOUND,
		/**
		 * CAT refused the round's result after its correction turn, which leaves the test failing.
		 */
		REFUSED,
		/**
		 * The contract author reported that a requirement must change.
		 */
		REQUIREMENT_CHANGE
	}
}
