package com.holdmyspot.cat.common.runner;

import java.io.Closeable;

/**
 * Runs an action at a steady pace, so the bridge can tell its caller that a quiet turn is still running, and so a
 * session's request broker can look for requests.
 * <p>
 * A {@link HarnessRunnerScope} supplies the bridge's tickers. {@link MainHarnessRunnerScope} supplies ones that run
 * each action once a period on a background thread; a test's scope supplies tickers whose actions the test runs
 * itself.
 */
@FunctionalInterface
public interface HeartbeatTicker
{
	/**
	 * Starts running an action at a steady pace, apart from any other action that the ticker runs.
	 *
	 * @param tick the action; it must not throw
	 * @return stops running the action when closed
	 */
	Closeable start(Runnable tick);
}
