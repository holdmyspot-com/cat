package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.math.BigDecimal;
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
	 * CAT's own defect stopped the pass before it checked any test, so no test was checked, no evaluator ran and no
	 * contract author is started. The user chooses to retry or to stop.
	 */
	sealed interface Paused extends LintOutcome
	{
		/**
		 * Returns what the user may choose.
		 *
		 * @return retry and stop
		 */
		default List<Choice> choices()
		{
			return List.of(Choice.RETRY, Choice.STOP);
		}

		/**
		 * Returns the notice that tells the user what CAT found.
		 *
		 * @return the notice
		 */
		String message();
	}

	/**
	 * A development session could read held-out content.
	 *
	 * @param breach the location that a development session could read
	 */
	record Exposed(SecrecyBreach breach) implements Paused
	{
		/**
		 * Creates an outcome.
		 *
		 * @param breach the location that a development session could read
		 * @throws NullPointerException if {@code breach} is null
		 */
		public Exposed
		{
			requireThat(breach, "breach").isNotNull();
		}

		@Override
		public String message()
		{
			return breach.message();
		}
	}

	/**
	 * The cap of the first prompt certification attempt does not calibrate at the contract's minimum pass rate.
	 * Validation keeps the minimum pass rate within the range in which the cap calibrates, so this is CAT's defect.
	 *
	 * @param minimumPassRate the contract's minimum pass rate
	 * @param reason          why the calibration failed
	 */
	record Uncalibrated(BigDecimal minimumPassRate, String reason) implements Paused
	{
		/**
		 * Creates an outcome.
		 *
		 * @param minimumPassRate the contract's minimum pass rate
		 * @param reason          why the calibration failed
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code reason} is blank
		 */
		public Uncalibrated
		{
			requireThat(minimumPassRate, "minimumPassRate").isNotNull();
			requireThat(reason, "reason").isNotBlank();
		}

		@Override
		public String message()
		{
			return "Lint paused: the trial cap of the first prompt certification attempt does not calibrate at p_min " +
				minimumPassRate.toPlainString() + ". " + reason + " This is a defect of CAT, not of a prompt test. " +
				"Choose `retry` to check again, or `stop`.";
		}
	}
}
