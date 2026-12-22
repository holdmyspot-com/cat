package com.holdmyspot.cat.codex.runner;

import java.time.Duration;
import java.util.concurrent.BlockingQueue;

/**
 * Reads the time that passes during a {@link CodexProcess} hook inspection and waits for the next line of Codex's
 * output.
 * <p>
 * An inspection measures its deadline through its timer, so that the module's tests decide when the deadline expires
 * instead of waiting for it.
 */
public interface CodexProcessTimer
{
	/**
	 * Returns the current reading of a monotonic time source.
	 *
	 * @return the reading in nanoseconds, which is comparable only with other readings of the same timer
	 */
	long nanoTime();

	/**
	 * Waits until a queue has an element or a timeout passes.
	 *
	 * @param <E>     the type of the queue's elements
	 * @param queue   the queue
	 * @param timeout the longest time to wait
	 * @return the queue's head, which this method removes, or {@code null} if the timeout passed first
	 * @throws InterruptedException if the thread is interrupted while it waits
	 */
	<E> E poll(BlockingQueue<E> queue, Duration timeout) throws InterruptedException;
}
