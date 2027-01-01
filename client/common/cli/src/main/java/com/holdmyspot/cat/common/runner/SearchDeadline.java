package com.holdmyspot.cat.common.runner;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * The time by which one search of a session's repository must end.
 */
final class SearchDeadline
{
	private final Clock clock;
	private final Duration limit;
	/**
	 * The time at which the search's time ends.
	 */
	private final Instant end;

	/**
	 * Starts the search's time.
	 *
	 * @param clock tells the time
	 * @param limit how long the search may take
	 */
	SearchDeadline(Clock clock, Duration limit)
	{
		this.clock = clock;
		this.limit = limit;
		this.end = clock.instant().plus(limit);
	}

	/**
	 * Returns the time that is left.
	 *
	 * @return the time, which is longer than zero
	 * @throws SearchRefusal if no time is left
	 */
	Duration remaining() throws SearchRefusal
	{
		Duration remaining = Duration.between(clock.instant(), end);
		if (!remaining.isPositive())
			throw exceeded();
		return remaining;
	}

	/**
	 * Describes a search whose time ended.
	 *
	 * @return the refusal
	 */
	SearchRefusal exceeded()
	{
		long seconds = limit.toSeconds();
		String unit = "seconds";
		if (seconds == 1)
			unit = "second";
		return new SearchRefusal("the search of the session's repository took longer than " + seconds + " " + unit);
	}
}
