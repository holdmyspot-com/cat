package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;

/**
 * Runs the sessions of a tier measurement: the problem type case author's sessions and the sessions that answer problem
 * type cases. Each request is one fresh session.
 */
@FunctionalInterface
public interface TierSessions
{
	/**
	 * Runs one session.
	 *
	 * @param request the session's request
	 * @param role the role whose tier the session measures or whose problem type cases it writes, which its usage record
	 *     names
	 * @param agent the agent that the session runs under, which its usage record names
	 * @return the session's result
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the session cannot run
	 * @throws InterruptedException if the operation is interrupted
	 */
	SessionResult run(SessionRequest request, RoleAgent role, String agent) throws IOException, InterruptedException;
}
