package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * A change that a lint repair round made to one prompt test, as the proposal shows it.
 *
 * @param round      the round's number among the loop's rounds, from 1
 * @param test       the prompt test
 * @param cause      the failures and flags that the round repaired, with their evidence
 * @param difference the change to the test's files as a unified diff, empty if no file changed
 */
public record LintRevision(int round, String test, String cause, String difference)
{
	/**
	 * Creates a change.
	 *
	 * @param round      the round's number among the loop's rounds, from 1
	 * @param test       the prompt test
	 * @param cause      the failures and flags that the round repaired
	 * @param difference the change to the test's files as a unified diff
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code round} is not positive, or {@code test} or {@code cause} are blank
	 */
	public LintRevision
	{
		requireThat(round, "round").isPositive();
		requireThat(test, "test").isNotBlank();
		requireThat(cause, "cause").isNotBlank();
		requireThat(difference, "difference").isNotNull();
	}
}
