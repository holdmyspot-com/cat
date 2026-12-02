package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * The result of one pass of the checks that run no trial.
 */
public sealed interface LintOutcome
{
	/**
	 * A choice that the user has when CAT pauses.
	 */
	enum Choice
	{
		/**
		 * Run the pass again, after the defect is fixed.
		 */
		RETRY,
		/**
		 * Stop the campaign.
		 */
		STOP
	}

	/**
	 * Every test was checked.
	 *
	 * @param report the failures of the tests
	 */
	record Checked(LintReport report) implements LintOutcome
	{
		/**
		 * Creates an outcome.
		 *
		 * @param report the failures of the tests
		 * @throws NullPointerException if {@code report} is null
		 */
		public Checked
		{
			requireThat(report, "report").isNotNull();
		}
	}

	/**
	 * CAT's own defect keeps held-out content from being safe, so no test was checked, no judge ran and no contract
	 * author is started. The user chooses to retry or to stop.
	 *
	 * @param breach the location that a development session could read
	 */
	record Paused(SecrecyBreach breach) implements LintOutcome
	{
		/**
		 * Creates an outcome.
		 *
		 * @param breach the location that a development session could read
		 * @throws NullPointerException if {@code breach} is null
		 */
		public Paused
		{
			requireThat(breach, "breach").isNotNull();
		}

		/**
		 * Returns what the user may choose.
		 *
		 * @return retry and stop
		 */
		public List<Choice> choices()
		{
			return List.of(Choice.RETRY, Choice.STOP);
		}
	}
}
