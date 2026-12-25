package com.holdmyspot.cat.common.optimizer.execution;

/**
 * A job of the contract author that writes evaluator trials for one evaluated assertion.
 */
public enum EvaluatorTrialsJob
{
	/**
	 * Writes the assertion tuning trials, against which the assertion's text is rewritten.
	 */
	TUNING("Write at least 40 evaluator trials.", 40, Integer.MAX_VALUE, true),
	/**
	 * Writes the trials of assertion certification from the assertion's final text.
	 */
	ASSERTION_CERTIFICATION("The assertion's text is final. Write exactly 59 evaluator trials from it as it stands.", 59,
		59, true),
	/**
	 * Writes the one trial that takes the place of a faulty or repeated trial of assertion certification, from the
	 * assertion's final text.
	 */
	REPLACEMENT("The assertion's text is final. Write exactly 1 evaluator trial from it as it stands.", 1, 1, false);

	private final String countRule;
	private final int minimum;
	private final int maximum;
	private final boolean spread;

	/**
	 * Creates a job.
	 *
	 * @param countRule the sentence that tells the author how many evaluator trials to write
	 * @param minimum   the fewest evaluator trials that the job accepts
	 * @param maximum   the most evaluator trials that the job accepts
	 * @param spread    {@code true} if the job needs at least 3 evaluator trials of each class and of each kind, and in
	 *                  each class at least one of each expected verdict
	 */
	EvaluatorTrialsJob(String countRule, int minimum, int maximum, boolean spread)
	{
		this.countRule = countRule;
		this.minimum = minimum;
		this.maximum = maximum;
		this.spread = spread;
	}

	/**
	 * Returns the sentence that tells the author how many evaluator trials to write.
	 *
	 * @return the sentence
	 */
	public String countRule()
	{
		return countRule;
	}

	/**
	 * Returns the fewest evaluator trials that the job accepts.
	 *
	 * @return the count
	 */
	public int minimum()
	{
		return minimum;
	}

	/**
	 * Returns the most evaluator trials that the job accepts.
	 *
	 * @return the count, or {@link Integer#MAX_VALUE} if the job has no limit
	 */
	public int maximum()
	{
		return maximum;
	}

	/**
	 * Indicates whether the job needs at least 3 evaluator trials of each class and of each kind, and in each class at
	 * least one of each expected verdict.
	 *
	 * @return {@code true} if it does
	 */
	public boolean spread()
	{
		return spread;
	}
}
