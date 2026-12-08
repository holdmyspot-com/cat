package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintRole;
import com.holdmyspot.cat.common.optimizer.lint.LintTrialOutcome;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A lint trial that ended: decided, with whether it passed each assertion, or failed. A trial keeps the record of its
 * session, so that a later lint of the same test decides the trial again without starting a session when nothing
 * that shapes the session changed.
 *
 * @param position               the trial's position among its test's lint trials
 * @param role                   what the trial ran on
 * @param testCase               the trial's test case
 * @param reuseKey               the digest of everything that shaped the trial's session
 * @param session                the record of the trial's session
 * @param assertions             whether the trial passed each assertion, by assertion identifier; empty for a failed
 *                               trial
 * @param verdicts               the evaluator's verdict of each evaluated assertion, by assertion identifier
 * @param evaluating                the digest of what decided each of {@code verdicts}, by assertion identifier
 * @param record                 the evaluator's rationale, the record of the built-in tools, or why the trial failed
 * @param failure                the failure that the trial ended with, or empty if it was decided
 * @param infrastructureAttempts why the trial's earlier attempts ended without an outcome
 */
public record LintTrial(int position, LintRole role, TestCase testCase, Sha256 reuseKey,
	SessionResult.Completed session, Map<String, Boolean> assertions, Map<String, VerdictRecord> verdicts,
	Map<String, Sha256> evaluating, String record, Optional<LintFinding> failure, List<String> infrastructureAttempts)
{
	/**
	 * Creates a trial.
	 *
	 * @param position               the trial's position among its test's lint trials
	 * @param role                   what the trial ran on
	 * @param testCase               the trial's test case
	 * @param reuseKey               the digest of everything that shaped the trial's session
	 * @param session                the record of the trial's session
	 * @param assertions             whether the trial passed each assertion, by assertion identifier
	 * @param verdicts               the evaluator's verdict of each evaluated assertion, by assertion identifier
	 * @param evaluating                the digest of what decided each of {@code verdicts}, by assertion identifier
	 * @param record                 the evaluator's rationale, the record of the built-in tools, or why the trial failed
	 * @param failure                the failure that the trial ended with, or empty if it was decided
	 * @param infrastructureAttempts why the trial's earlier attempts ended without an outcome
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code position} is negative, {@code failure} is a flag, a failed trial has
	 *                                  assertions, or {@code evaluating} and {@code verdicts} name other assertions
	 */
	public LintTrial
	{
		requireThat(position, "position").isNotNegative();
		requireThat(role, "role").isNotNull();
		requireThat(testCase, "testCase").isNotNull();
		requireThat(reuseKey, "reuseKey").isNotNull();
		requireThat(session, "session").isNotNull();
		requireThat(record, "record").isNotNull();
		requireThat(failure, "failure").isNotNull();
		if (failure.isPresent())
		{
			requireThat(failure.get().isFailure(), "failure.isFailure()").isTrue();
			requireThat(assertions, "assertions").isEmpty();
		}
		requireThat(evaluating.keySet(), "evaluating.keySet()").isEqualTo(verdicts.keySet(), "verdicts.keySet()");
		assertions = Collections.unmodifiableMap(new LinkedHashMap<>(assertions));
		verdicts = Collections.unmodifiableMap(new LinkedHashMap<>(verdicts));
		evaluating = Collections.unmodifiableMap(new LinkedHashMap<>(evaluating));
		infrastructureAttempts = List.copyOf(infrastructureAttempts);
	}

	/**
	 * Returns how the trial ended, without its record.
	 *
	 * @return the outcome
	 */
	public LintTrialOutcome outcome()
	{
		return new LintTrialOutcome(position, role, assertions, failure);
	}
}
