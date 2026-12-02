package com.holdmyspot.cat.common.optimizer.lint;

/**
 * A kind of session whose output reaches development, so that its launch must deny reading the held-out directories.
 */
public enum DevelopmentSession
{
	/**
	 * A trial that a development test case runs.
	 */
	DEVELOPMENT_TRIAL("development trial"),
	/**
	 * A targeted trial, which reruns a test case or replays a promotion.
	 */
	TARGETED_TRIAL("targeted trial"),
	/**
	 * A guard pilot trial.
	 */
	PILOT_TRIAL("pilot trial"),
	/**
	 * A session that decides whether a failed development trial left the user without the turn's result.
	 */
	TRIAGE("triage"),
	/**
	 * A session that diagnoses failures and ranks editing approaches.
	 */
	DIAGNOSIS("diagnosis"),
	/**
	 * A session that edits the candidate prompt.
	 */
	PROMPT_AUTHOR("prompt author");

	private final String label;

	/**
	 * Creates a kind.
	 *
	 * @param label the name that a notice shows
	 */
	DevelopmentSession(String label)
	{
		this.label = label;
	}

	/**
	 * Returns the name that a notice shows.
	 *
	 * @return the name
	 */
	@Override
	public String toString()
	{
		return label;
	}
}
