package com.holdmyspot.cat.common.optimizer.lint;

import com.holdmyspot.cat.common.optimizer.port.SessionRole;

/**
 * A kind of session whose output reaches development, so that its launch must deny reading the held-out directories.
 */
public enum DevelopmentSession
{
	/**
	 * A trial that a development test case runs.
	 */
	DEVELOPMENT_TRIAL("development trial", SessionRole.TRIAL),
	/**
	 * A targeted trial, which reruns a test case or replays a promotion.
	 */
	TARGETED_TRIAL("targeted trial", SessionRole.TRIAL),
	/**
	 * A guard pilot trial.
	 */
	PILOT_TRIAL("pilot trial", SessionRole.TRIAL),
	/**
	 * A session that decides whether a failed development trial left the user without the turn's result.
	 */
	TRIAL_FAILURE_CLASSIFIER("trial failure classifier", SessionRole.TRIAL_FAILURE_CLASSIFIER),
	/**
	 * A session that diagnoses failures and ranks editing approaches.
	 */
	DIAGNOSIS("diagnosis", SessionRole.PROMPT_APPROACH_RANKER),
	/**
	 * A session that edits the candidate prompt.
	 */
	PROMPT_AUTHOR("prompt author", SessionRole.PROMPT_AUTHOR),
	/**
	 * A session that derives or revises the contract and its prompt tests.
	 */
	CONTRACT_AUTHOR("contract author", SessionRole.CONTRACT_AUTHOR),
	/**
	 * A session that writes evaluator trials for an evaluated assertion.
	 */
	EVALUATOR_TRIALS_AUTHOR("evaluator trials author", SessionRole.EVALUATOR_TRIALS_AUTHOR),
	/**
	 * A session that settles the disagreements on an assertion's assertion tuning trials.
	 */
	ASSERTION_REWRITER("assertion rewriter", SessionRole.ASSERTION_REWRITER),
	/**
	 * A session that writes altered texts for a tuned assertion text.
	 */
	ALTERED_TEXT_AUTHOR("altered text author", SessionRole.ALTERED_TEXT_AUTHOR),
	/**
	 * A session that finds where the cause of assertion evaluators' refused answers lies.
	 */
	EVALUATOR_REFUSAL_ANALYST("evaluator refusal analyst", SessionRole.EVALUATOR_REFUSAL_ANALYST);

	private final String label;
	private final SessionRole role;

	/**
	 * Creates a kind.
	 *
	 * @param label the name that a notice shows
	 * @param role  the role of the session's request, whose launch runs it
	 */
	DevelopmentSession(String label, SessionRole role)
	{
		this.label = label;
		this.role = role;
	}

	/**
	 * Returns the role of the session's request. The request's part is the development part.
	 *
	 * @return the role
	 */
	public SessionRole role()
	{
		return role;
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
