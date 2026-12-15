package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.time.Duration;

/**
 * Describes a trial that CAT stopped at its time limit.
 */
final class TrialLimits
{
	/**
	 * Prevents instantiation.
	 */
	private TrialLimits()
	{
	}

	/**
	 * Returns the record of a trial that CAT stopped at its time limit, which a campaign stores as the failed trial's
	 * rationale and a prompt author or classifier reads as its evidence.
	 *
	 * @param timeLimit the time limit that stopped the trial
	 * @param trial     the trial session's result, whose last turn the time limit ended
	 * @return the record
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code trial} did not reach its time limit
	 */
	static String timeLimitRecord(Duration timeLimit, SessionResult.Completed trial)
	{
		requireThat(timeLimit, "timeLimit").isNotNull();
		requireThat(trial, "trial").isNotNull();
		requireThat(trial.timedOut(), "trial.timedOut()").isTrue();
		return "Time limit: the trial reached its " + timeLimit.toSeconds() + "-second time limit during turn " +
			(trial.responses().size() + 1) + " of " + trial.requestedTurns() + ", so CAT stopped it and every process " +
			"that it started. The trial is recorded as failed and is not rerun; no assertion was evaluated on its " +
			"partial evidence.";
	}
}
