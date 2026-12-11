package com.holdmyspot.cat.common.optimizer.campaign;

/**
 * An answer that the user can give to a pending decision.
 */
public enum Choice
{
	/**
	 * The user restored a changed measurement condition; the affected trial runs again with the same test case.
	 */
	RESTORE,
	/**
	 * Start recording results under the changed measurement conditions, keeping earlier results historical.
	 */
	NEW_IDENTITY,
	/**
	 * Accept observed measurement changes as equivalent, retaining this identity and its accumulated evidence.
	 */
	KEEP_IDENTITY,
	/**
	 * Keep a changed loader configuration and close this campaign so that a new one can start.
	 */
	NEW_CAMPAIGN,
	/**
	 * Continue: resume a cancelled campaign, or continue after an unowned change was dealt with.
	 */
	RESUME,
	/**
	 * Retry the paused trial after an attempt ended without a pass or fail result, retry trial-cap calibration, or
	 * derive a contract revision again from the feedback that the campaign kept.
	 */
	RETRY,
	/**
	 * Cancel the campaign, keeping the pending decision for a later resume.
	 */
	STOP,
	/**
	 * Continue sampling a cell (prompt test and trial profile) until a newly chosen outcome count triggers another
	 * review.
	 */
	MORE_EVIDENCE,
	/**
	 * Start prompt author attempts to improve failing cells when the sampled-outcome count triggers a review.
	 */
	TARGETED_OPTIMIZATION,
	/**
	 * Continue development of the stalled tests for another {@value StallProgress#ROUNDS} rounds before asking
	 * again.
	 */
	CONTINUE_DEVELOPMENT,
	/**
	 * Deliver a qualifying attempt's candidate labelled {@code improved, prompt not certified} and end optimization.
	 */
	KEEP_IMPROVEMENT,
	/**
	 * Return to development after a qualifying attempt instead of keeping it.
	 */
	OPTIMIZE_FURTHER,
	/**
	 * Deliver a prompt certified candidate that is proven worse than the original prompt system in some cell.
	 */
	ACCEPT_TRADE_OFF,
	/**
	 * Keep the original prompt system instead of a prompt certified candidate that is proven worse in some cell.
	 */
	RETAIN_INCUMBENT,
	/**
	 * Deliver the working candidate labelled {@code prompt not certified}.
	 */
	ACCEPT_WITHOUT_PROMPT_CERTIFICATION,
	/**
	 * Continue development within the confirmed editable files, leaving the warned edit unmade.
	 */
	USE_EDITABLE_FILES,
	/**
	 * Select a numbered resolution of the first unanswered conflict and revise once every conflict has an answer.
	 */
	RESOLUTION,
	/**
	 * Revise the contract with the requirement change that a blocked test revision proposed.
	 */
	PROPOSED_CHANGE,
	/**
	 * Run more reproduction rounds for the failure groups that did not reproduce, each with new development values; or,
	 * when lint's repair rounds left a prompt test failing, run more repair rounds.
	 */
	MORE_ROUNDS,
	/**
	 * Leave the failure groups that did not reproduce, and start a new prompt certification attempt with the working
	 * candidate once it meets the commit gate.
	 */
	NEW_ATTEMPT
}
