package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An assertion tuning trial with the two verdicts that each requested harness's assertion evaluator tier gave it.
 *
 * @param trial    the trial, with its current expected verdict
 * @param verdicts the two verdicts of each harness, each from its own fresh session, by the harness's name and in the
 *                 order of the harnesses
 */
public record TuningRecord(EvaluatorTrial trial, Map<String, List<AssertionVerdict>> verdicts)
{
	/**
	 * Creates a record.
	 *
	 * @param trial    the trial
	 * @param verdicts the two verdicts of each harness
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code verdicts} is empty or gives a harness other than two verdicts
	 */
	public TuningRecord
	{
		requireThat(trial, "trial").isNotNull();
		requireThat(verdicts, "verdicts").isNotEmpty();
		Map<String, List<AssertionVerdict>> copy = new LinkedHashMap<>();
		for (Map.Entry<String, List<AssertionVerdict>> entry : verdicts.entrySet())
		{
			requireThat(entry.getValue(), "verdicts[" + entry.getKey() + "]").size().isEqualTo(2);
			copy.put(entry.getKey(), List.copyOf(entry.getValue()));
		}
		verdicts = Collections.unmodifiableMap(copy);
	}

	/**
	 * Indicates whether any verdict of any harness differs from the expected verdict.
	 *
	 * @return {@code true} if the trial is a disagreement
	 */
	public boolean disagrees()
	{
		return verdicts.values().stream().flatMap(List::stream).
			anyMatch(verdict -> verdict.verdict() != trial.expectedVerdict());
	}
}
