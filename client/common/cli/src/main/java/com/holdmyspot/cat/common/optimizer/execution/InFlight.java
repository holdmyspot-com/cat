package com.holdmyspot.cat.common.optimizer.execution;

import com.holdmyspot.cat.common.optimizer.campaign.Candidate;
import com.holdmyspot.cat.common.optimizer.campaign.EvaluatorVerdict;
import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.runner.RetainedTrialClaim;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A nested session that a {@link Driver} started and that has not ended yet.
 */
sealed interface InFlight
{
	/**
	 * Returns the session.
	 *
	 * @return the session's handle
	 */
	SessionHandle handle();

	/**
	 * A trial session.
	 *
	 * @param key the logical trial
	 * @param testCase the trial's test case
	 * @param startedAt when the session started
	 * @param concurrency the number of trial sessions running immediately after this one started
	 * @param handle the session
	 * @param claim the retained checkpoint this session continued, or null for a fresh launch
	 */
	record Trial(TrialKey key, DrawnTestCase testCase, Instant startedAt, int concurrency, SessionHandle handle,
		RetainedTrialClaim claim) implements InFlight
	{
	}

	/**
	 * An evaluator session.
	 *
	 * @param evaluating the completed trial whose evidence the evaluator evaluates
	 * @param handle the session
	 */
	record Evaluator(Evaluating evaluating, SessionHandle handle) implements InFlight
	{
	}

	/**
	 * An audit of one assertion's verdict on a trial that waits for, or is in, its xhigh-tier evaluator session.
	 *
	 * @param hold the evaluated unit whose verdict waits for the audit
	 * @param assertion the audited assertion
	 * @param certified the verdict that the assertion's certified evaluator gave
	 * @param attempt the audit attempt, from 1
	 */
	record Auditing(AuditHold hold, EvaluatedAssertion assertion, EvaluatorVerdict certified, int attempt)
	{
		/**
		 * Returns the next attempt of the audit.
		 *
		 * @return the attempt
		 */
		Auditing retry()
		{
			return new Auditing(hold, assertion, certified, attempt + 1);
		}
	}

	/**
	 * An audit session.
	 *
	 * @param auditing the audit
	 * @param handle the session
	 */
	record Auditor(Auditing auditing, SessionHandle handle) implements InFlight
	{
	}

	/**
	 * A classifier session.
	 *
	 * @param classifying the failed development trial whose trial failure class the classifier decides
	 * @param handle the session
	 */
	record Classifier(Classifying classifying, SessionHandle handle) implements InFlight
	{
	}

	/**
	 * A session ranking one cell's approaches before reservation.
	 *
	 * @param cell    the addressed cell
	 * @param request the unchanged request used by every retry
	 * @param attempt the ranking attempt, starting at one
	 * @param handle  the session
	 */
	record Ranking(String cell, SessionRequest request, int attempt,
		SessionHandle handle) implements InFlight
	{
	}

	/**
	 * A prompt author session.
	 *
	 * @param number the reserved launch-order attempt number
	 * @param lineage the number of the lineage whose contract the session received
	 * @param cell the identifier of the cell (one prompt test under one trial profile) that the attempt targets
	 * @param working the working candidate that the attempt edits
	 * @param overlay the working candidate's overlay
	 * @param copy the new project directory containing the working candidate, prepared for the prompt author session
	 * @param before the copy's inventory before the session
	 * @param brief the exact evidence supplied to this session
	 * @param handle the session
	 */
	record PromptAuthor(int number, int lineage, String cell, Candidate working, Overlay overlay, Path copy,
		FileInventory before, PromptAuthorBrief brief, SessionHandle handle) implements InFlight
	{
	}

	/**
	 * A session that writes the test cases of a formal failure group's reproduction round.
	 *
	 * @param attempt the index of the prompt certification attempt whose failure group the values address
	 * @param group the group's 1-based position in the attempt's groups
	 * @param handle the session
	 */
	record Values(int attempt, int group, SessionHandle handle) implements InFlight
	{
	}

	/**
	 * A completed trial whose assertions an evaluator decides, before its evaluator sessions are chosen.
	 *
	 * @param key the logical trial
	 * @param testCase the trial's test case
	 * @param evidence the trial session's result
	 * @param evidenceSection the rendered trial activity and file changes; empty when the frozen evaluator template does
	 *   not name it
	 * @param assertions the assertions of the trial's test that an evaluator decides
	 * @param results the results of the test's built-in tools
	 * @param concurrency the number of trial sessions running immediately after the trial's session started
	 */
	record Pending(TrialKey key, DrawnTestCase testCase, SessionResult.Completed evidence, String evidenceSection,
		List<EvaluatedAssertion> assertions, List<BuiltInToolResult> results, int concurrency)
	{
	}

	/**
	 * A completed trial session whose built-in tools passed and that waits for, or is in, its evaluator session.
	 *
	 * @param key the logical trial
	 * @param testCase the trial's test case
	 * @param evidence the trial session's result, which every evaluator attempt receives unchanged
	 * @param evidenceSection the rendered trial activity and file changes, unchanged across evaluator attempts; empty
	 *   when the frozen evaluator template does not name it
	 * @param assertions the assertions of the trial's test that the evaluator decides
	 * @param results the results of the test's built-in tools, which the evaluator receives as evidence
	 * @param attempt the evaluator attempt, from 1
	 * @param concurrency the number of trial sessions running immediately after the trial's session started
	 * @param evaluator the evaluator that decides the assertions
	 * @param recording the stored verdicts that the session's verdicts join, or {@code null} if the assertions are of
	 *   the {@code actions} scope, whose verdicts are never recorded
	 * @param trial the evaluating of every unit of the trial, which completes the trial
	 */
	record Evaluating(TrialKey key, DrawnTestCase testCase, SessionResult.Completed evidence,
		String evidenceSection, List<EvaluatedAssertion> assertions, List<BuiltInToolResult> results, int attempt,
		int concurrency, AssertionEvaluatorProfile evaluator, Recording recording, TrialEvaluations trial)
	{
		/**
		 * The stored verdicts of an evaluated trial's {@code response} assertions and the trials that wait for its
		 * evaluator session.
		 *
		 * @param evaluated every {@code response} assertion of the unit, in the order of its test
		 * @param keys the key of each assertion that the session decides, by assertion identifier
		 * @param stored the stored verdicts that the trial took for its other assertions, by assertion identifier
		 * @param waiters the trials whose replies have a key that the session decides, which wait for its verdicts;
		 *   every attempt of the session shares the list
		 */
		record Recording(List<EvaluatedAssertion> evaluated, Map<String, VerdictKey> keys,
			Map<String, VerdictRecord> stored, List<Waiter> waiters)
		{
		}

		/**
		 * A trial's {@code response} unit that waits for another trial's evaluator session to record its verdicts.
		 *
		 * @param trial the evaluating of the waiting trial
		 * @param unit the trial's {@code response} unit
		 */
		record Waiter(TrialEvaluations trial, TrialEvaluations.Unit unit)
		{
		}

		/**
		 * Returns the next evaluator attempt with the same evidence.
		 *
		 * @return the attempt
		 */
		Evaluating retry()
		{
			return new Evaluating(key, testCase, evidence, evidenceSection, assertions, results, attempt + 1,
				concurrency, evaluator, recording, trial);
		}
	}

	/**
	 * A failed development trial that waits for, or is in, its classifier session, which decides the failure's trial
	 * failure class before the outcome is recorded.
	 *
	 * @param key the logical trial
	 * @param testCase the trial's test case
	 * @param evidence the trial session's result, which every classifier attempt receives unchanged
	 * @param evidenceSection the rendered trial activity and file changes, unchanged across classifier attempts
	 * @param results the results of the test's built-in tools
	 * @param rationale the evaluator's rationale, preceded by the record of the failed tools when a built-in tool failed,
	 *   or that record alone when no evaluator ran
	 * @param failures the assertions that the trial failed, each with its behavior
	 * @param attempt the classifier attempt, from 1
	 * @param concurrency the number of trial sessions running immediately after the trial's session started
	 * @param evaluator the profile of the evaluator whose verdict failed the trial, or empty if a built-in tool did
	 */
	record Classifying(TrialKey key, DrawnTestCase testCase, SessionResult.Completed evidence, String evidenceSection,
		List<BuiltInToolResult> results, String rationale, List<FailedAssertion> failures, int attempt,
		int concurrency, Optional<TrialProfile> evaluator)
	{
		/**
		 * Returns the next classifier attempt with the same evidence.
		 *
		 * @return the attempt
		 */
		Classifying retry()
		{
			return new Classifying(key, testCase, evidence, evidenceSection, results, rationale, failures, attempt + 1,
				concurrency, evaluator);
		}
	}
}
