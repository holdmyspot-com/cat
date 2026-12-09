package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The record of one guard pilot trial: a control trial of a development test case, decided by the proposed built-in
 * tools and evaluator.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param position the trial's position in the draw of its prompt test's development test cases, which a resumed
 *   pilot uses to tell the trials it already decided from the ones left to run
 * @param values the value of each variable of the test case, by variable name, in declaration order: the text of a
 *   text value, and the call of a generated value
 * @param expectedOutcome the result that a compliant reply gives
 * @param boundaryClass the boundary class of the test case, or an empty string if the test case is untagged
 * @param assertions indicates whether the trial passed each assertion that it decided, by assertion identifier. A
 *   failed built-in tool ends the trial without an evaluator, so the assertions that the evaluator decides are absent.
 * @param record the evaluator's rationale, or the record of the failed built-in tools
 * @param infrastructureAttempts why each earlier attempt of this trial ended without an outcome, in the order the
 *   attempts ended. The trial used the same test case on every retry.
 * @param consistency the two verdicts that the assertion's certified evaluator gave in the consistency check, by
 *   assertion identifier. An assertion that no tier below the xhigh tier decides, that a built-in tool decided, whose
 *   verdict a stored record gave, or whose check could not finish, is absent. The verdicts decide no rate.
 */
public record PilotTrial(int position, Map<String, String> values, String expectedOutcome, String boundaryClass,
	Map<String, Boolean> assertions, String record, List<String> infrastructureAttempts,
	Map<String, PilotConsistency> consistency)
{
	/**
	 * Creates a trial record.
	 *
	 * @param position the trial's position in the draw of its prompt test's development test cases
	 * @param values the value of each variable of the test case, by variable name, in declaration order: the text of
	 *   a text value, and the call of a generated value
	 * @param expectedOutcome the result that a compliant reply gives
	 * @param boundaryClass the boundary class of the test case, or an empty string if the test case is untagged
	 * @param assertions whether the trial passed each assertion that it decided, by assertion identifier
	 * @param record the evaluator's rationale, or the record of the failed built-in tools
	 * @param infrastructureAttempts why each earlier attempt of this trial ended without an outcome
	 * @param consistency the two verdicts of the consistency check, by assertion identifier
	 * @throws NullPointerException if any of the arguments are null, or a map or list holds null
	 * @throws IllegalArgumentException if {@code position} is negative, {@code expectedOutcome}, {@code record} or a
	 *   reason in {@code infrastructureAttempts} are blank, {@code assertions} is empty, or {@code consistency} names
	 *   an assertion that {@code assertions} does not
	 */
	public PilotTrial
	{
		requireThat(position, "position").isNotNegative();
		requireThat(values, "values").isNotNull();
		requireThat(expectedOutcome, "expectedOutcome").isNotBlank();
		requireThat(boundaryClass, "boundaryClass").isNotNull();
		requireThat(assertions, "assertions").isNotEmpty();
		requireThat(record, "record").isNotBlank();
		infrastructureAttempts = List.copyOf(infrastructureAttempts);
		for (String reason : infrastructureAttempts)
			requireThat(reason, "reason").isNotBlank();
		values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
		assertions = Collections.unmodifiableMap(new LinkedHashMap<>(assertions));
		consistency = Collections.unmodifiableMap(new LinkedHashMap<>(consistency));
		for (Map.Entry<String, String> value : values.entrySet())
		{
			requireThat(value.getKey(), "values.key").isNotNull();
			requireThat(value.getValue(), "values.get(name)").withContext(value.getKey(), "name").isNotNull();
		}
		for (Map.Entry<String, PilotConsistency> check : consistency.entrySet())
		{
			requireThat(check.getValue(), "consistency.get(name)").withContext(check.getKey(), "name").isNotNull();
			if (!assertions.containsKey(check.getKey()))
			{
				throw new IllegalArgumentException("The consistency check names the assertion '" + check.getKey() +
					"', which the trial did not decide");
			}
		}
		for (Map.Entry<String, Boolean> assertion : assertions.entrySet())
		{
			requireThat(assertion.getKey(), "assertions.key").isNotNull();
			requireThat(assertion.getValue(), "assertions.get(name)").withContext(assertion.getKey(), "name").isNotNull();
		}
	}

	/**
	 * Creates the record of a trial that has no consistency check.
	 *
	 * @param position the trial's position in the draw of its prompt test's development test cases
	 * @param values the value of each variable of the test case, by variable name, in declaration order: the text of
	 *   a text value, and the call of a generated value
	 * @param expectedOutcome the result that a compliant reply gives
	 * @param boundaryClass the boundary class of the test case, or an empty string if the test case is untagged
	 * @param assertions whether the trial passed each assertion that it decided, by assertion identifier
	 * @param record the evaluator's rationale, or the record of the failed built-in tools
	 * @param infrastructureAttempts why each earlier attempt of this trial ended without an outcome
	 * @throws NullPointerException if any of the arguments are null, or a map or list holds null
	 * @throws IllegalArgumentException if {@code position} is negative, {@code expectedOutcome}, {@code record} or a
	 *   reason in {@code infrastructureAttempts} are blank, or {@code assertions} is empty
	 */
	public PilotTrial(int position, Map<String, String> values, String expectedOutcome, String boundaryClass,
		Map<String, Boolean> assertions, String record, List<String> infrastructureAttempts)
	{
		this(position, values, expectedOutcome, boundaryClass, assertions, record, infrastructureAttempts, Map.of());
	}

	/**
	 * Creates the record of a trial whose test case has no boundary class.
	 *
	 * @param position the trial's position in the draw of its prompt test's development test cases
	 * @param values the value of each variable of the test case, by variable name, in declaration order: the text of
	 *   a text value, and the call of a generated value
	 * @param expectedOutcome the result that a compliant reply gives
	 * @param assertions whether the trial passed each assertion that it decided, by assertion identifier
	 * @param record the evaluator's rationale, or the record of the failed built-in tools
	 * @param infrastructureAttempts why each earlier attempt of this trial ended without an outcome
	 * @throws NullPointerException if any of the arguments are null, or a map or list holds null
	 * @throws IllegalArgumentException if {@code position} is negative, {@code expectedOutcome}, {@code record} or a
	 *   reason in {@code infrastructureAttempts} are blank, or {@code assertions} is empty
	 */
	public PilotTrial(int position, Map<String, String> values, String expectedOutcome, Map<String, Boolean> assertions,
		String record, List<String> infrastructureAttempts)
	{
		this(position, values, expectedOutcome, "", assertions, record, infrastructureAttempts);
	}
}
