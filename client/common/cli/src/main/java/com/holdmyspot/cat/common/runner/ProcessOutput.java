package com.holdmyspot.cat.common.runner;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;


/**
 * Reads a process's standard output or standard error without ever blocking in a read of its pipe.
 * <p>
 * A read of a pipe ends only when a byte arrives or every process that holds the pipe's other end has closed it, and
 * closing the stream does not end it. A process that left the process tree, such as a daemon that a command started,
 * can hold the pipe long after the tree was stopped. This stream therefore reads only what
 * {@link InputStream#available()} reports, and waits between those reads. It ends, and closes the pipe, once one of
 * these holds:
 * <ul>
 * <li>the process has exited and everything that was in the pipe at that time has been read;</li>
 * <li>{@link #endAfterAvailable()} was called and everything that was in the pipe at that time has been read;</li>
 * <li>{@link #close()} was called, which discards what was not read yet.</li>
 * </ul>
 * A process that closes its output and keeps running does not end the stream until it exits.
 * <p>
 * <b>Thread safety:</b> One thread at a time may read. Any thread may call {@link #close()} and
 * {@link #endAfterAvailable()} while another thread reads.
 */
public final class ProcessOutput extends InputStream
{
	/**
	 * The wait after a look that found nothing to read; each further such look doubles it.
	 */
	private static final Duration SHORTEST_PAUSE = Duration.ofMillis(1);
	/**
	 * The longest wait between two looks, which bounds how long arrived output goes unread.
	 */
	private static final Duration LONGEST_PAUSE = Duration.ofMillis(20);
	private final Process process;
	private final InputStream stream;
	private final CountDownLatch closed = new CountDownLatch(1);
	private volatile boolean ending;
	/**
	 * The number of bytes that may still be read once the end is known, or {@code -1} before. Only the reading thread
	 * uses it.
	 */
	private int remaining = -1;

	/**
	 * Creates a stream.
	 *
	 * @param process the process that writes the output
	 * @param stream  the process's output or standard error, which this stream closes
	 * @throws NullPointerException if any argument is null
	 */
	public ProcessOutput(Process process, InputStream stream)
	{
		requireThat(process, "process").isNotNull();
		requireThat(stream, "stream").isNotNull();
		this.process = process;
		this.stream = stream;
	}

	@Override
	public int read() throws IOException
	{
		byte[] single = new byte[1];
		if (read(single, 0, 1) == -1)
			return -1;
		return Byte.toUnsignedInt(single[0]);
	}

	@Override
	public int read(byte[] buffer, int offset, int length) throws IOException
	{
		Objects.checkFromIndexSize(offset, length, buffer.length);
		if (length == 0)
			return 0;
		Duration pause = SHORTEST_PAUSE;
		boolean interrupted = false;
		try
		{
			while (!isClosed())
			{
				// Whether the process has exited is tested before the pipe is examined, so that everything that it wrote
				// before it exited is counted
				if (remaining < 0 && (ending || !process.isAlive()))
					remaining = stream.available();
				int available = stream.available();
				if (remaining >= 0)
					available = Math.min(available, remaining);
				if (available > 0)
				{
					int count = stream.read(buffer, offset, Math.min(length, available));
					if (remaining > 0)
						remaining -= count;
					return count;
				}
				if (remaining >= 0)
				{
					close();
					break;
				}
				try
				{
					closed.await(pause.toNanos(), TimeUnit.NANOSECONDS);
				}
				catch (InterruptedException _)
				{
					// A read of a pipe does not end when its thread is interrupted, and neither does this one
					interrupted = true;
				}
				pause = pause.multipliedBy(2);
				if (pause.compareTo(LONGEST_PAUSE) > 0)
					pause = LONGEST_PAUSE;
			}
			return -1;
		}
		catch (IOException e)
		{
			// Another thread closed the stream while this one read it
			if (isClosed())
				return -1;
			throw e;
		}
		finally
		{
			if (interrupted)
				Thread.currentThread().interrupt();
		}
	}

	@Override
	public int available() throws IOException
	{
		if (isClosed())
			return 0;
		return stream.available();
	}

	/**
	 * Ends the stream once what the pipe holds now has been read, without waiting for the process to exit. A caller
	 * that could not stop the process uses this to take in what the process wrote.
	 */
	public void endAfterAvailable()
	{
		ending = true;
	}

	/**
	 * Ends the stream at once and closes the pipe, discarding what was not read yet.
	 *
	 * @throws IOException if the pipe cannot be closed
	 */
	@Override
	public void close() throws IOException
	{
		closed.countDown();
		stream.close();
	}

	/**
	 * Indicates whether the stream was closed.
	 *
	 * @return {@code true} once it was
	 */
	private boolean isClosed()
	{
		return closed.getCount() == 0;
	}
}
