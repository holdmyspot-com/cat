package com.holdmyspot.cat.common.optimizer.execution.story;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Thrown when a harness cannot record a step of a trial story.
 */
public final class StoryRefusalException extends Exception
{
	private static final long serialVersionUID = 0L;
	private final int turn;
	private final int step;

	/**
	 * Creates the exception.
	 *
	 * @param turn   the one-based turn of the step
	 * @param step   the one-based position of the step in its turn
	 * @param reason why the harness cannot record the step
	 * @throws NullPointerException     if {@code reason} is null
	 * @throws IllegalArgumentException if {@code turn} or {@code step} are less than 1, or {@code reason} is blank
	 */
	public StoryRefusalException(int turn, int step, String reason)
	{
		super(reason);
		requireThat(turn, "turn").isGreaterThanOrEqualTo(1);
		requireThat(step, "step").isGreaterThanOrEqualTo(1);
		requireThat(reason, "reason").isNotBlank();
		this.turn = turn;
		this.step = step;
	}

	/**
	 * Returns the turn of the step.
	 *
	 * @return the one-based turn
	 */
	public int turn()
	{
		return turn;
	}

	/**
	 * Returns the position of the step.
	 *
	 * @return the one-based position in the turn
	 */
	public int step()
	{
		return step;
	}
}
