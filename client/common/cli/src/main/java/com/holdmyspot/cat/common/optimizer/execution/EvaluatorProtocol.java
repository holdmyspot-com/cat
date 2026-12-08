package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;

import java.util.List;
import java.util.Optional;

/**
 * Creates an evaluator session request from a trial's evidence and parses its verdict, rationale and failure behaviors,
 * for the {@link Driver}.
 * <p>
 * The driver supplies the contract's frozen evaluator profile; the protocol writes the prompt. The driver requests a
 * evaluator only after every built-in tool of the trial passed. The evaluator decides each assertion without a {@code
 * tool}, and always the assertion that the reply's result matches the test case's expected outcome.
 */
public interface EvaluatorProtocol
{
	/**
	 * Creates the evaluator session request for one trial. The driver sends the same request again when it reruns the
	 * evaluator after an invalid result.
	 *
	 * @param profile the contract's frozen evaluator profile
	 * @param testCase the trial's test case
	 * @param evidence the trial session's result, which the evaluator reads without changing it
	 * @param assertions the assertions of the trial's test that the evaluator decides
	 * @param results the results of the test's built-in tools, which the evaluator receives as evidence but cannot
	 *   override
	 * @param evidenceSection the rendered trial activity and file changes; empty when the frozen template does not
	 *   name it
	 * @return a request whose role is {@link SessionRole#EVALUATOR}
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code assertions} is empty
	 */
	SessionRequest request(AssertionEvaluatorProfile profile, DrawnTestCase testCase, SessionResult.Completed evidence,
		List<EvaluatedAssertion> assertions, List<BuiltInToolResult> results, String evidenceSection);

	/**
	 * Extracts the verdict, rationale and behavior of each assertion from an evaluator session, and derives the trial's
	 * verdict: it fails when the evaluator failed any assertion.
	 *
	 * @param result the evaluator session's result
	 * @param decided the assertions that the evaluator decided
	 * @return the evaluation, or empty if the output does not match the evaluator's result schema, does not decide each
	 *   assertion of {@code decided} exactly once, decides another assertion, or names a behavior that its assertion
	 *   does not admit
	 * @throws NullPointerException if any of the arguments are null
	 */
	default Optional<Evaluation> evaluation(SessionResult.Completed result, List<EvaluatedAssertion> decided)
	{
		return verdicts(result, decided).map(AssertionVerdict::evaluation);
	}

	/**
	 * Extracts the verdict, rationale and behavior of each assertion from an evaluator session.
	 *
	 * @param result the evaluator session's result
	 * @param decided the assertions that the evaluator decided
	 * @return the decision of each assertion, in the order that the evaluator listed them, or empty if the output does
	 *   not match the evaluator's result schema, does not decide each assertion of {@code decided} exactly once, decides
	 *   another assertion, or names a behavior that its assertion does not admit
	 * @throws NullPointerException if any of the arguments are null
	 */
	Optional<List<AssertionVerdict>> verdicts(SessionResult.Completed result, List<EvaluatedAssertion> decided);
}
