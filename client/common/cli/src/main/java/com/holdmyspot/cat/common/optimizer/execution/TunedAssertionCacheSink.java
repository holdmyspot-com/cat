package com.holdmyspot.cat.common.optimizer.execution;

import java.io.IOException;

/**
 * Receives an assertion's cache each time evaluator selection has changed what the cache holds, so that what the
 * selection tuned survives a selection that does not finish.
 * <p>
 * Each cache that the selection hands over is complete: it replaces whatever the sink holds for the assertion.
 */
@FunctionalInterface
public interface TunedAssertionCacheSink
{
	/**
	 * Returns a sink that keeps nothing.
	 *
	 * @return the sink
	 */
	static TunedAssertionCacheSink discarding()
	{
		return _ ->
		{
		};
	}

	/**
	 * Keeps the cache in place of the one that the sink held for the assertion.
	 *
	 * @param cache the assertion's cache as the selection has it now
	 * @throws NullPointerException if {@code cache} is null
	 * @throws IOException          if the cache cannot be kept
	 */
	void write(TunedAssertionCache cache) throws IOException;
}
