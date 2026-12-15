package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.time.Duration;

/**
 * A scenario's {@code ## Expected Behavior} section: what a compliant agent does across the turns, and how long it
 * needs. CAT stops a trial that runs past the time limit, together with every process that the trial started, and
 * records the trial as failed.
 *
 * @param description what a compliant agent does across the turns, or that an obligated action does not occur when
 *                    the prompt test leaves its trigger absent
 * @param timeLimit   how long a compliant agent needs for the scripted turns, with margin, in whole seconds
 */
public record ExpectedBehavior(String description, Duration timeLimit)
{
	/**
	 * The time limit of a scenario that states none: 5 minutes. All but one of the scenarios that state a limit declare
	 * at most 5 minutes, so the default fits a typical compliant trial, and it ends a runaway search within a few
	 * minutes. A scenario that needs longer states its own limit.
	 */
	public static final Duration DEFAULT_TIME_LIMIT = Duration.ofMinutes(5);

	/**
	 * Creates an expected behavior.
	 *
	 * @param description what a compliant agent does across the turns, or that an obligated action does not occur
	 *                    when the prompt test leaves its trigger absent
	 * @param timeLimit   how long a compliant agent needs for the scripted turns, with margin, in whole seconds
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code description} is blank, or {@code timeLimit} is not positive or
	 *                                  includes fractional seconds
	 */
	public ExpectedBehavior
	{
		requireThat(description, "description").isNotBlank();
		requireThat(timeLimit, "timeLimit").isGreaterThan(Duration.ZERO);
		requireThat(timeLimit.getNano(), "timeLimit.getNano()").isEqualTo(0);
	}

	/**
	 * Creates an expected behavior whose time limit is {@link #DEFAULT_TIME_LIMIT}, for a scenario that states none.
	 *
	 * @param description what a compliant agent does across the turns, or that an obligated action does not occur
	 *                    when the prompt test leaves its trigger absent
	 * @throws NullPointerException     if {@code description} is null
	 * @throws IllegalArgumentException if {@code description} is blank
	 */
	public ExpectedBehavior(String description)
	{
		this(description, DEFAULT_TIME_LIMIT);
	}
}
