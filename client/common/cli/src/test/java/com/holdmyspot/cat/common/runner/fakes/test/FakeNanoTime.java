package com.holdmyspot.cat.common.runner.fakes.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Stands in for {@link System#nanoTime()}. The time moves only when the test advances it, and by a fixed step at each
 * reading.
 * <p>
 * A step of {@link Duration#ZERO} leaves the time to the test. A long step, such as one minute, makes every time limit
 * that is measured with this clock pass between two readings, so that a test reaches such a limit without waiting.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class FakeNanoTime implements LongSupplier
{
	private final long step;
	private final AtomicLong now = new AtomicLong();

	/**
	 * Creates a clock that starts at zero.
	 *
	 * @param step how far each reading moves the time on
	 * @throws NullPointerException     if {@code step} is null
	 * @throws IllegalArgumentException if {@code step} is negative
	 */
	public FakeNanoTime(Duration step)
	{
		requireThat(step, "step").isNotNull();
		if (step.isNegative())
			throw new IllegalArgumentException("step is negative: " + step);
		this.step = step.toNanos();
	}

	/**
	 * Moves the time on.
	 *
	 * @param duration how far
	 */
	public void advance(Duration duration)
	{
		now.addAndGet(duration.toNanos());
	}

	@Override
	public long getAsLong()
	{
		return now.addAndGet(step);
	}
}
