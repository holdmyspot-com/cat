package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;

/**
 * Asks a role's session one problem type case and reads its answer.
 * <p>
 * <b>Thread Safety:</b> Implementations need not be thread-safe.
 */
public interface ProblemTypeProbe
{
	/**
	 * Builds the request that gives one problem type case to a fresh session of the role, as the role's own sessions are
	 * given the same material.
	 *
	 * @param profile  the model and effort that the session runs under
	 * @param problemTypeCase the problem type case
	 * @return the request
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a directory that the session needs cannot be created
	 */
	SessionRequest request(TrialProfile profile, ProblemTypeCase problemTypeCase) throws IOException;

	/**
	 * Reads the answer of a completed session.
	 *
	 * @param result the completed session
	 * @return the label of the problem type if the session found the problem type, the problem type's other answer if it
	 *         did not, or {@link com.holdmyspot.cat.common.optimizer.contract.ProblemTypeAnswer#INVALID} if the session's
	 *         output is not valid for the role's result schema
	 * @throws NullPointerException if {@code result} is null
	 */
	String answer(SessionResult.Completed result);
}
