package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import java.util.Map;

/**
 * What a campaign's trial records say about its trials, or why they could not be read.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param tasks      how far each trial that has a record got, which is empty if the records could not be read
 * @param unreadable why the trial records could not be read, or {@code null} if they could be
 */
public record TrialProgress(Map<TrialKey, TaskProgress> tasks, String unreadable)
{
	/**
	 * Creates the progress of a campaign's trials.
	 *
	 * @param tasks      how far each trial that has a record got
	 * @param unreadable why the trial records could not be read, or {@code null} if they could be
	 * @throws NullPointerException     if {@code tasks} is null or contains null
	 * @throws IllegalArgumentException if {@code unreadable} is blank, or is set while {@code tasks} is not empty
	 */
	public TrialProgress
	{
		requireThat(tasks, "tasks").isNotNull();
		if (unreadable != null)
		{
			requireThat(unreadable, "unreadable").isNotBlank();
			requireThat(tasks, "tasks").isEmpty();
		}
		tasks = Map.copyOf(tasks);
	}

	/**
	 * Returns the progress of a campaign whose trial records were read.
	 *
	 * @param tasks how far each trial that has a record got
	 * @return the progress
	 * @throws NullPointerException if {@code tasks} is null or contains null
	 */
	public static TrialProgress read(Map<TrialKey, TaskProgress> tasks)
	{
		return new TrialProgress(tasks, null);
	}

	/**
	 * Returns the progress of a campaign whose trial records could not be read, so that every task has an unknown
	 * outcome.
	 *
	 * @param reason why the records could not be read
	 * @return the progress
	 * @throws NullPointerException     if {@code reason} is null
	 * @throws IllegalArgumentException if {@code reason} is blank
	 */
	public static TrialProgress unreadable(String reason)
	{
		requireThat(reason, "reason").isNotBlank();
		return new TrialProgress(Map.of(), reason);
	}
}
