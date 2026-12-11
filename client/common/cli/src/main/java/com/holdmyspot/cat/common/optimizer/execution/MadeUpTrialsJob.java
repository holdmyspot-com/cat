package com.holdmyspot.cat.common.optimizer.execution;

/**
 * A job of the contract author that writes made-up trials for one evaluated assertion.
 */
public enum MadeUpTrialsJob
{
	/**
	 * Writes the assertion tuning trials, against which the assertion's text is rewritten.
	 */
	TUNING("Write at least 40 made-up trials.", 40, Integer.MAX_VALUE, true),
	/**
	 * Writes the trials of assertion certification from the assertion's final text.
	 */
	ASSERTION_CERTIFICATION("The assertion's text is final. Write exactly 59 made-up trials from it as it stands.", 59,
		59, true),
	/**
	 * Writes the one trial that takes the place of a voided or repeated trial of assertion certification, from the
	 * assertion's final text.
	 */
	REPLACEMENT("The assertion's text is final. Write exactly 1 made-up trial from it as it stands.", 1, 1, false);

	private final String countRule;
	private final int minimum;
	private final int maximum;
	private final boolean spread;

	/**
	 * Creates a job.
	 *
	 * @param countRule the sentence that tells the author how many made-up trials to write
	 * @param minimum   the fewest made-up trials that the job accepts
	 * @param maximum   the most made-up trials that the job accepts
	 * @param spread    {@code true} if the job needs at least 3 made-up trials of each class and of each kind
	 */
	MadeUpTrialsJob(String countRule, int minimum, int maximum, boolean spread)
	{
		this.countRule = countRule;
		this.minimum = minimum;
		this.maximum = maximum;
		this.spread = spread;
	}

	/**
	 * Returns the sentence that tells the author how many made-up trials to write.
	 *
	 * @return the sentence
	 */
	public String countRule()
	{
		return countRule;
	}

	/**
	 * Returns the fewest made-up trials that the job accepts.
	 *
	 * @return the count
	 */
	public int minimum()
	{
		return minimum;
	}

	/**
	 * Returns the most made-up trials that the job accepts.
	 *
	 * @return the count, or {@link Integer#MAX_VALUE} if the job has no limit
	 */
	public int maximum()
	{
		return maximum;
	}

	/**
	 * Indicates whether the job needs at least 3 made-up trials of each class and of each kind.
	 *
	 * @return {@code true} if it does
	 */
	public boolean spread()
	{
		return spread;
	}
}
