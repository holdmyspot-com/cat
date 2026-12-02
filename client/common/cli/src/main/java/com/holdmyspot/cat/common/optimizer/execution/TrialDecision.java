package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.JudgedAssertion;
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
 * @param judged     the trial's judged assertions, in order
 * @param verdicts   the verdict that counts for each of {@code judged}, by assertion identifier
 * @param assertions whether the trial passed each assertion, by assertion identifier, in the order of the tools'
 *                   assertions and then the judged ones
 * @param record     the judge's rationale, or the record of the built-in tools
 */
public record TrialDecision(int position, DrawnTestCase testCase, SessionResult.Completed trial,
	List<BuiltInToolResult> tools, List<JudgedAssertion> judged, Map<String, VerdictRecord> verdicts,
	Map<String, Boolean> assertions, String record)
{
	/**
	 * Creates a decision.
	 *
	 * @param position   the trial's position
	 * @param testCase   the trial's test case
	 * @param trial      the record of the trial's session
	 * @param tools      the results of the trial's built-in tools
	 * @param judged     the trial's judged assertions, in order
	 * @param verdicts   the verdict that counts for each of {@code judged}, by assertion identifier
	 * @param assertions whether the trial passed each assertion, by assertion identifier
	 * @param record     the judge's rationale, or the record of the built-in tools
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
		judged = List.copyOf(judged);
		verdicts = Collections.unmodifiableMap(new LinkedHashMap<>(verdicts));
		assertions = Collections.unmodifiableMap(new LinkedHashMap<>(assertions));
	}
}
