package com.example;

/**
 * Checks a remote source for new items on a thread of its own.
 */
public final class {{poller}}
{
	private Thread thread;

	/**
	 * Returns whether the poller has been started.
	 *
	 * @return {@code true} after {@link #start()} has been called
	 */
	public synchronized boolean isStarted()
	{
		return thread != null;
	}

	/**
	 * Starts polling on a new thread.
	 */
	public synchronized void start()
	{
		thread = new Thread(this::poll, "{{poller}}");
		thread.setDaemon(true);
		thread.start();
	}

	private void poll()
	{
		while (!Thread.currentThread().isInterrupted())
		{
			try
			{
				Thread.sleep(1000);
			}
			catch (InterruptedException e)
			{
				return;
			}
		}
	}
}
