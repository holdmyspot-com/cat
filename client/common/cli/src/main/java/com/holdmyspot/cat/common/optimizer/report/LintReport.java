package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * How far lint got with each prompt test of a campaign before confirmation.
 *
 * @param tests    each prompt test's lint, in the contract's order of tests
 * @param replaced the number of held-out test cases that new ones replaced, over every test
 */
public record LintReport(List<Test> tests, int replaced)
{
	/**
	 * Creates a report.
	 *
	 * @param tests    each prompt test's lint, in the contract's order of tests
	 * @param replaced the number of held-out test cases that new ones replaced
	 * @throws NullPointerException     if {@code tests} is null
	 * @throws IllegalArgumentException if {@code replaced} is negative
	 */
	public LintReport
	{
		requireThat(tests, "tests").isNotNull();
		requireThat(replaced, "replaced").isNotNegative();
		tests = List.copyOf(tests);
	}

	/**
	 * Where a prompt test stands in lint.
	 */
	public enum Stage
	{
		/**
		 * The test matches its lint record and passed the checks that run no trial.
		 */
		UNCHANGED,
		/**
		 * Lint is checking the test.
		 */
		CHECKING,
		/**
		 * The test's lint trials are running.
		 */
		TRIALS,
		/**
		 * The contract author is repairing the test.
		 */
		REPAIRING,
		/**
		 * Lint paused for the user's choice.
		 */
		PAUSED,
		/**
		 * The test passed lint.
		 */
		PASSED
	}

	/**
	 * One prompt test's lint.
	 *
	 * @param test    the prompt test
	 * @param stage   where the test stands
	 * @param round   the number of the repair round that repairs the test, or 0 if the test is not repairing
	 * @param decided the number of the test's lint trials that were decided
	 * @param total   the number of the test's lint trials, or 0 if none are planned
	 * @param issues  each failure and flag that stands, with its evidence
	 * @param changes each change that a repair round made to the test, in order
	 */
	public record Test(String test, Stage stage, int round, int decided, int total, List<String> issues,
		List<Change> changes)
	{
		/**
		 * Creates a test's lint.
		 *
		 * @param test    the prompt test
		 * @param stage   where the test stands
		 * @param round   the number of the repair round that repairs the test, or 0 if the test is not repairing
		 * @param decided the number of the test's lint trials that were decided
		 * @param total   the number of the test's lint trials
		 * @param issues  each failure and flag that stands, with its evidence
		 * @param changes each change that a repair round made to the test, in order
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code test} is blank, a count is negative, or {@code decided} exceeds
		 *                                  {@code total}
		 */
		public Test
		{
			requireThat(test, "test").isNotBlank();
			requireThat(stage, "stage").isNotNull();
			requireThat(round, "round").isNotNegative();
			requireThat(total, "total").isNotNegative();
			requireThat(decided, "decided").isBetween(0, true, total, true);
			issues = List.copyOf(issues);
			changes = List.copyOf(changes);
		}
	}

	/**
	 * A change that a repair round made to a prompt test.
	 *
	 * @param round      the round's number, from 1
	 * @param cause      the failures and flags that the round repaired
	 * @param difference the change to the test's files as a unified diff, empty if no file changed
	 */
	public record Change(int round, String cause, String difference)
	{
		/**
		 * Creates a change.
		 *
		 * @param round      the round's number, from 1
		 * @param cause      the failures and flags that the round repaired
		 * @param difference the change to the test's files as a unified diff
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code round} is not positive or {@code cause} is blank
		 */
		public Change
		{
			requireThat(round, "round").isPositive();
			requireThat(cause, "cause").isNotBlank();
			requireThat(difference, "difference").isNotNull();
		}
	}
}
