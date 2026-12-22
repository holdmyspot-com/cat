package com.holdmyspot.cat.common.test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The exit of a process that no wait with a time limit sees: each such wait finds its limit passed at once, so that a
 * test observes what the code does when the limit passes without waiting in real time. A wait without a time limit,
 * which would never return, fails the test.
 *
 * @param <T> the type of the value that the exit would complete with
 */
public final class ExpiredExit<T> extends CompletableFuture<T>
{
	/**
	 * Creates an exit that does not happen.
	 */
	public ExpiredExit()
	{
	}

	@Override
	public T get(long timeout, TimeUnit unit) throws TimeoutException
	{
		throw new TimeoutException("The time limit passed before the process exited");
	}

	@Override
	public CompletableFuture<T> orTimeout(long timeout, TimeUnit unit)
	{
		completeExceptionally(new TimeoutException("The time limit passed before the process exited"));
		return this;
	}

	@Override
	public T get()
	{
		throw new AssertionError("Waits without a time limit for a process that does not exit");
	}

	@Override
	public T join()
	{
		if (!isDone())
			throw new AssertionError("Waits without a time limit for a process that does not exit");
		return super.join();
	}
}
