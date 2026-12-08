package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClass;
import com.holdmyspot.cat.common.optimizer.campaign.TrialFailureClassification;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;

import java.util.List;
import java.util.Optional;

/**
 * Creates a classifier session request from a failed development trial's evidence and parses the failure's
 * {@link TrialFailureClass trial failure class}, for the {@link Driver}.
 * <p>
 * The driver requests a classifier after the trial's built-in tools or its evaluator failed it, and records the trial's
 * outcome once the classifier decides the trial failure class.
 */
public interface TrialFailureClassifierProtocol
{
	/**
	 * Creates the classifier session request for one failed trial. The driver sends the same request again when it
	 * reruns the classifier after an invalid result.
	 *
	 * @param profile the harness's role profile, under which the session runs
	 * @param testCase the trial's test case
	 * @param evidence the trial session's result, which the classifier reads without changing it
	 * @param results the results of the test's built-in tools; empty if the test has none or a tool could not
	 *   run before the failure
	 * @param evidenceSection the rendered trial activity and file changes
	 * @param failure the evaluator's rationale for the failure, preceded by the record of each failed built-in tool, if
	 *   any
	 * @return a request whose role is {@link SessionRole#TRIAL_FAILURE_CLASSIFIER}
	 * @throws NullPointerException if any of the arguments are null
	 */
	SessionRequest request(TrialProfile profile, DrawnTestCase testCase, SessionResult.Completed evidence,
		List<BuiltInToolResult> results, String evidenceSection, String failure);

	/**
	 * Extracts the trial failure class and its rationale from a classifier session.
	 *
	 * @param result the classifier session's result
	 * @return the trial failure class, or empty if the output does not match the classifier's result schema
	 * @throws NullPointerException if {@code result} is null
	 */
	Optional<TrialFailureClassification> classification(SessionResult.Completed result);
}
