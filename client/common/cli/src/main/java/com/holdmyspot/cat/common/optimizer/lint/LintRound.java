package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * One lint repair round of a prompt test, as the test's later rounds receive it.
 *
 * @param number  the round's number among the test's rounds, from 1
 * @param outcome how the round ended
 * @param detail  the contract author's reasons for a revised or sound test, or the problems of a refused round, or why
 *                the round's session failed
 */
public record LintRound(int number, Outcome outcome, String detail)
{
	/**
	 * Creates a round.
	 *
	 * @param number  the round's number among the test's rounds, from 1
	 * @param outcome how the round ended
	 * @param detail  the reasons, the problems or why the session failed
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code number} is not positive or {@code detail} is blank
	 */
	public LintRound
	{
		requireThat(number, "number").isPositive();
		requireThat(outcome, "outcome").isNotNull();
		requireThat(detail, "detail").isNotBlank();
	}

	/**
	 * How a lint repair round ended.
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
