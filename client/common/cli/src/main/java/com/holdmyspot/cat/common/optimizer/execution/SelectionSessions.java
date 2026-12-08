package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;

/**
 * Runs the sessions of evaluator selection: the contract author's two jobs and the assertion evaluator's verdicts.
 * Each request is one fresh session.
 */
@FunctionalInterface
public interface SelectionSessions
{
	/**
	 * Runs one session.
	 *
	 * @param request the session's request
	 * @return the session's result
	 * @throws NullPointerException if {@code request} is null
	 * @throws IOException          if the session cannot run
	 * @throws InterruptedException if the operation is interrupted
	 */
	SessionResult run(SessionRequest request) throws IOException, InterruptedException;
}
