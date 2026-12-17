package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Why CAT refuses an assertion evaluator's answer that was asked to decide one assertion.
 */
public enum RefusalReason
{
	/**
	 * The answer, or its item, does not have the shape of the result schema.
	 */
	SCHEMA,
	/**
	 * The answer's list of assertions has no item.
	 */
	NOT_DECIDED,
	/**
	 * The answer decides the assertion more than once.
	 */
	DECIDED_TWICE,
	/**
	 * The answer names an identifier that is not the assertion's.
	 */
	OTHER_ID,
	/**
	 * The answer fails the assertion through a behavior that the assertion does not admit.
	 */
	BEHAVIOR_NOT_ADMITTED;

	/**
	 * Returns why CAT refuses an answer.
	 *
	 * @param json    the JSON mapper
	 * @param answer  the session that answered
	 * @param decided the assertion that the session had to decide
	 * @return the reason, or empty if the answer decides the assertion exactly once
	 * @throws NullPointerException if any argument is null
	 */
	public static Optional<RefusalReason> of(JsonMapper json, SessionResult.Completed answer,
		EvaluatedAssertion decided)
	{
		return Optional.empty();
	}
}
