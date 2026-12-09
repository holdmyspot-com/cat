package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The decision of a {@link TrialBatch}'s trial.
 *
 * @param position   the trial's position
 * @param testCase   the trial's test case
 * @param trial      the record of the trial's session
 * @param tools      the results of the trial's built-in tools
 * @param evaluated     the trial's evaluated assertions, in order
 * @param verdicts   the verdict that counts for each of {@code evaluated}, by assertion identifier
 * @param assertions whether the trial passed each assertion, by assertion identifier, in the order of the tools'
 *                   assertions and then the evaluated ones
 * @param record     the evaluator's rationale, or the record of the built-in tools
 * @param consistency the two verdicts of each assertion that the consistency check evaluated, by assertion identifier
 */
public record TrialDecision(int position, DrawnTestCase testCase, SessionResult.Completed trial,
	List<BuiltInToolResult> tools, List<EvaluatedAssertion> evaluated, Map<String, VerdictRecord> verdicts,
	Map<String, Boolean> assertions, String record, Map<String, PilotConsistency> consistency)
{
	/**
	 * Creates a decision.
	 *
	 * @param position   the trial's position
	 * @param testCase   the trial's test case
	 * @param trial      the record of the trial's session
	 * @param tools      the results of the trial's built-in tools
	 * @param evaluated     the trial's evaluated assertions, in order
	 * @param verdicts   the verdict that counts for each of {@code evaluated}, by assertion identifier
	 * @param assertions whether the trial passed each assertion, by assertion identifier
	 * @param record     the evaluator's rationale, or the record of the built-in tools
	 * @param consistency the two verdicts of each assertion that the consistency check evaluated, by assertion identifier
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code position} is negative
	 */
	public TrialDecision
	{
		requireThat(position, "position").isNotNegative();
		requireThat(testCase, "testCase").isNotNull();
		requireThat(trial, "trial").isNotNull();
		requireThat(record, "record").isNotNull();
		tools = List.copyOf(tools);
		evaluated = List.copyOf(evaluated);
		verdicts = Collections.unmodifiableMap(new LinkedHashMap<>(verdicts));
		assertions = Collections.unmodifiableMap(new LinkedHashMap<>(assertions));
		consistency = Collections.unmodifiableMap(new LinkedHashMap<>(consistency));
	}

	/**
	 * Creates the decision of a trial that has no consistency check.
	 *
	 * @param position   the trial's position
	 * @param testCase   the trial's test case
	 * @param trial      the record of the trial's session
	 * @param tools      the results of the trial's built-in tools
	 * @param evaluated  the trial's evaluated assertions, in order
	 * @param verdicts   the verdict that counts for each of {@code evaluated}, by assertion identifier
	 * @param assertions whether the trial passed each assertion, by assertion identifier
	 * @param record     the evaluator's rationale, or the record of the built-in tools
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code position} is negative
	 */
	public TrialDecision(int position, DrawnTestCase testCase, SessionResult.Completed trial,
		List<BuiltInToolResult> tools, List<EvaluatedAssertion> evaluated, Map<String, VerdictRecord> verdicts,
		Map<String, Boolean> assertions, String record)
	{
		this(position, testCase, trial, tools, evaluated, verdicts, assertions, record, Map.of());
	}

	/**
	 * Returns this decision with the verdicts of a consistency check.
	 *
	 * @param consistency the two verdicts of each assertion that the check evaluated, by assertion identifier
	 * @return the decision
	 * @throws NullPointerException if {@code consistency} is null
	 */
	public TrialDecision withConsistency(Map<String, PilotConsistency> consistency)
	{
		return new TrialDecision(position, testCase, trial, tools, evaluated, verdicts, assertions, record,
			consistency);
	}
}
