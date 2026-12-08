package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;

/**
 * Runs the sessions of a tier measurement: the kind case author's sessions and the sessions that answer kind cases.
 * Each request is one fresh session.
 */
@FunctionalInterface
public interface TierSessions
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
