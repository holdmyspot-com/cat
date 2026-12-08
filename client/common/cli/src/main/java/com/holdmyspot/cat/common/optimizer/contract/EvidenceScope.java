package com.holdmyspot.cat.common.optimizer.contract;

/**
 * What the evaluator of an evaluated assertion reads. Each scope is evaluated in its own session.
 */
public enum EvidenceScope
{
	/**
	 * What the agent says: the evaluator reads the test case and the trial's replies, and no evidence section, built-in
	 * tool result, project directory or transcript. Its verdicts are recorded and reused for identical replies.
	 */
	RESPONSE,
	/**
	 * What the agent does: the evaluator reads the replies, the evidence section, the built-in tool results, the trial's
	 * project and the transcript. Its verdicts are never recorded, because that evidence differs in every trial.
	 */
	ACTIONS
}
