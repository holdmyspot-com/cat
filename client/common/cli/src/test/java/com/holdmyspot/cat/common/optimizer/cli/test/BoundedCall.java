package com.holdmyspot.cat.common.optimizer.cli.test;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs a call that may never return on its own thread, so that a test fails instead of waiting for it.
 */
final class BoundedCall
{
	/**
	 * How long a call may take before it counts as stalled.
	 */
	static final Duration LIMIT = Duration.ofSeconds(5);

	/**
	 * Runs a call.
	 *
	 * @param <T>  the type of the call's result
	 * @param call the call
	 * @return the call's result
	 * @throws ExecutionException   if the call fails
	 * @throws InterruptedException if the wait for the call is interrupted
	 * @throws TimeoutException     if the call does not end within {@link #LIMIT}
	 */
	static <T> T run(Callable<T> call) throws ExecutionException, InterruptedException, TimeoutException
	{
		FutureTask<T> task = new FutureTask<>(call);
		Thread.ofVirtual().start(task);
		return task.get(LIMIT.toMillis(), TimeUnit.MILLISECONDS);
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private BoundedCall()
	{
	}
}
