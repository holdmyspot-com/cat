package com.holdmyspot.cat.common.runner;

import java.time.Duration;

/**
 * The time by which one search of a session's repository must end.
 */
final class SearchDeadline
{
	private final Duration limit;
	/**
	 * The value of {@link System#nanoTime()} at which the search's time ends.
	 */
	private final long end;

	/**
	 * Starts the search's time.
	 *
	 * @param limit how long the search may take
	 */
	SearchDeadline(Duration limit)
	{
		this.limit = limit;
		this.end = System.nanoTime() + limit.toNanos();
	}

	/**
	 * Returns the time that is left.
	 *
	 * @return the time, which is longer than zero
	 * @throws SearchRefusal if no time is left
	 */
	Duration remaining() throws SearchRefusal
	{
		long nanoseconds = end - System.nanoTime();
		if (nanoseconds <= 0)
		{
			long seconds = limit.toSeconds();
			String unit = "seconds";
			if (seconds == 1)
				unit = "second";
			throw new SearchRefusal("the search of the session's repository took longer than " + seconds + " " + unit);
		}
		return Duration.ofNanos(nanoseconds);
	}
}
