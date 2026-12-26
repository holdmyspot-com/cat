package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.HookRead;

import java.time.Duration;
import java.util.Optional;

import org.testng.annotations.Test;

/**
 * Tests which reads of a hook's output {@link HookRead} counts as slow.
 */
public final class HookReadTest
{
	/**
	 * Verifies that a read that ends exactly 1 second after the hook's exit is not slow, and that one that ends a
	 * nanosecond later is.
	 */
	@Test
	public void slowOnlyAfterOneSecondPastExit()
	{
		// Requirement: R-I254
		Duration exit = Duration.ofSeconds(5);

		HookRead atLimit = readFrom(exit, exit.plusSeconds(1));
		HookRead pastLimit = readFrom(exit, exit.plusSeconds(1).plusNanos(1));

		requireThat(atLimit.isSlow(), "atLimit.isSlow()").isFalse();
		requireThat(pastLimit.isSlow(), "pastLimit.isSlow()").isTrue();
	}

	/**
	 * Returns a read of a pipe that every process closed.
	 *
	 * @param exit when the hook ended
	 * @param end  when the read ended
	 * @return the read
	 */
	private static HookRead readFrom(Duration exit, Duration end)
	{
		return new HookRead(Optional.of(Duration.ZERO), exit, Optional.empty(), Optional.empty(), end,
			HookRead.EndedBy.CLOSED, Optional.empty(), Optional.empty());
	}
}
