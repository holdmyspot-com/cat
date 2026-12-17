package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.AbstractJvmScope;
import com.holdmyspot.cat.common.JvmScope;

import java.time.Duration;

/**
 * Owns the mapper and services shared while one runner process serves requests for a harness execution.
 * <p>
 * {@link MainHarnessRunnerScope} supplies the production clock and tickers; tests supply their own scope.
 */
public abstract class AbstractHarnessRunnerScope extends AbstractJvmScope implements HarnessRunnerScope
{
	/**
	 * Creates an open nested-session scope.
	 *
	 * @param parent the owned process scope
	 * @throws NullPointerException if {@code parent} is null
	 */
	protected AbstractHarnessRunnerScope(JvmScope parent)
	{
		super(parent, true);
	}

	/**
	 * Returns a ticker that runs each action once a period, such as the heartbeat that runs the bridge's check for a
	 * quiet turn.
	 *
	 * @param period how often the ticker runs each action
	 * @return the ticker
	 * @throws NullPointerException     if {@code period} is null
	 * @throws IllegalArgumentException if {@code period} is not positive
	 * @throws IllegalStateException    if this scope is closed
	 */
	protected abstract HeartbeatTicker tickerEvery(Duration period);
}
