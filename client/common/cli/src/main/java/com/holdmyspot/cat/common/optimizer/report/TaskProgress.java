package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Verdict;

/**
 * What a campaign's trial record says about one task.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param outcome       how the trial ended, which is never {@link TaskOutcome#UNKNOWN}
 * @param endedSessions the number of trial sessions that the trial's record says ended
 */
public record TaskProgress(TaskOutcome outcome, int endedSessions)
{
	/**
	 * Creates the progress of a task.
	 *
	 * @param outcome       how the trial ended
	 * @param endedSessions the number of trial sessions that the trial's record says ended
	 * @throws NullPointerException     if {@code outcome} is null
	 * @throws IllegalArgumentException if {@code outcome} is {@link TaskOutcome#UNKNOWN} or {@code endedSessions} is
	 *                                  negative
	 */
	public TaskProgress
	{
		requireThat(outcome, "outcome").isNotNull().isNotEqualTo(TaskOutcome.UNKNOWN);
		requireThat(endedSessions, "endedSessions").isNotNegative();
	}

	/**
	 * Returns the progress of a trial.
	 *
	 * @param verdict       the trial's verdict, or {@code null} if the trial has no outcome
	 * @param endedSessions the number of trial sessions that the trial's record says ended
	 * @return the progress, whose outcome is {@link TaskOutcome#INCOMPLETE} for a trial without a verdict
	 * @throws IllegalArgumentException if {@code endedSessions} is negative
	 */
	public static TaskProgress of(Verdict verdict, int endedSessions)
	{
		if (verdict == null)
			return new TaskProgress(TaskOutcome.INCOMPLETE, endedSessions);
		return switch (verdict)
		{
			case PASS -> new TaskProgress(TaskOutcome.COMPLETED_CORRECTLY, endedSessions);
			case FAIL -> new TaskProgress(TaskOutcome.FAILED, endedSessions);
		};
	}
}
