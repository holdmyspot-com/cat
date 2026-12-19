package com.holdmyspot.cat.common.runner;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;

import io.github.cowwoc.pouch10.core.WrappedCheckedException;
import com.holdmyspot.cat.common.secrets.HarnessStandardErrorAccess;
import com.holdmyspot.cat.common.secrets.HarnessStandardErrorSecrets;

import static java.nio.charset.StandardCharsets.UTF_8;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;


/**
 * Drains a harness process's standard-error stream without blocking its protocol stream.
 */
public final class HarnessStandardError
{
	static
	{
		HarnessStandardErrorSecrets.setHarnessStandardErrorAccess(new HarnessStandardErrorAccess()
		{
			@Override
			public int maximumDiagnosticBytes()
			{
				return MAXIMUM_DIAGNOSTIC_BYTES;
			}
		});
	}

	static final int MAXIMUM_DIAGNOSTIC_BYTES = 1_048_576;

	private final InputStream input;
	private final ByteArrayOutputStream content = new ByteArrayOutputStream();
	private volatile Throwable failure;
	private volatile boolean truncated;
	private volatile boolean closed;
	private final Thread reader;

	/**
	 * Begins draining a standard-error stream.
	 *
	 * @param input the process standard-error stream
	 */
	public HarnessStandardError(InputStream input)
	{
		requireThat(input, "input").isNotNull();
		this.input = input;
		reader = Thread.ofVirtual().uncaughtExceptionHandler((_, exception) -> failure = exception).start(
			WrappedCheckedException.wrap(() -> read(input)));
	}

	/**
	 * Closes the diagnostic pipe when the owning runner has terminated the harness process and its descendants.
	 *
	 * @throws IOException if the pipe cannot be closed
	 */
	public void close() throws IOException
	{
		closed = true;
		input.close();
	}

	/**
	 * Waits for the stream to close and returns the retained diagnostic text.
	 *
	 * @return the captured standard-error text
	 *
	 * @throws IOException if reading the stream fails or this thread is interrupted
	 */
	public String await() throws IOException
	{
		try
		{
			reader.join();
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while reading harness standard error", e);
		}
		return text();
	}

	/**
	 * Waits for the stream to close, but no longer than a limit, and returns the retained diagnostic text. A harness
	 * process that keeps its standard error open, such as a child of it that outlives it, makes a caller that waits for
	 * the end of the stream wait as long as that child runs.
	 *
	 * @param limit the longest wait for the stream to close
	 * @return the captured standard-error text, which is only what the harness has written so far if the stream is
	 *   still open when the limit passes
	 * @throws NullPointerException if {@code limit} is null
	 * @throws IOException          if reading the stream fails or this thread is interrupted
	 */
	public String await(Duration limit) throws IOException
	{
		requireThat(limit, "limit").isNotNull();
		try
		{
			reader.join(limit);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while reading harness standard error", e);
		}
		return text();
	}

	/**
	 * Returns the diagnostic text retained so far.
	 *
	 * @return the captured standard-error text
	 * @throws IOException if reading the stream failed
	 */
	private String text() throws IOException
	{
		Throwable exception = failure;
		if (exception != null)
		{
			Throwable cause = exception.getCause();
			if (cause instanceof IOException ioException)
				throw new IOException("Unable to read harness standard error", ioException);
			throw new IOException("Unable to read harness standard error", exception);
		}
		String result = content.toString(UTF_8);
		if (truncated)
			return result + "\n[standard error truncated after " + MAXIMUM_DIAGNOSTIC_BYTES + " bytes]";
		return result;
	}

	/**
	 * Drains the stream until its process closes it.
	 *
	 * @param input the standard-error stream
	 */
	private void read(InputStream input) throws IOException
	{
		try (input)
		{
			byte[] buffer = new byte[8192];
			int read = input.read(buffer);
			while (read != -1)
			{
				int retained = Math.min(read, MAXIMUM_DIAGNOSTIC_BYTES - content.size());
				content.write(buffer, 0, retained);
				if (retained < read)
					truncated = true;
				read = input.read(buffer);
			}
		}
		catch (IOException e)
		{
			if (!closed)
				throw e;
		}
	}
}
