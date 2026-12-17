package com.holdmyspot.cat.common.runner.fakes.test;

import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.AbstractHarnessRunnerScope;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The {@link HarnessRunnerScope} of a test: a clock that starts at {@code 2026-10-01T00:00:00Z} and moves only when
 * the test moves it, and one ticker for each period, which runs only when the test runs it.
 */
public final class TestHarnessRunnerScope extends AbstractHarnessRunnerScope
{
	private final ManualClock clock = new ManualClock(Instant.parse("2026-10-01T00:00:00Z"));
	private final Map<Duration, ManualTicker> tickers = new ConcurrentHashMap<>();

	/**
	 * Creates an open nested-session scope.
	 */
	public TestHarnessRunnerScope()
	{
		super(new TestJvmScope());
	}

	@Override
	public ManualClock clock()
	{
		ensureOpen();
		return clock;
	}

	/**
	 * Returns the ticker of a period, the same one each time for the same period.
	 *
	 * @param period how often a production ticker would run each action
	 * @return the ticker, whose actions run only when the test runs them
	 * @throws NullPointerException  if {@code period} is null
	 * @throws IllegalStateException if this scope is closed
	 */
	@Override
	public ManualTicker tickerEvery(Duration period)
	{
		ensureOpen();
		return tickers.computeIfAbsent(period, _ -> new ManualTicker());
	}
}
