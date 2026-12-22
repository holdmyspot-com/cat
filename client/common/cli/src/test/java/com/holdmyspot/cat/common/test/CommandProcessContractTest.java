package com.holdmyspot.cat.common.test;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.testng.annotations.Test;

/**
 * Tests the support code of {@link CommandProcessContract}, not production code: how the contract evaluates a process
 * whose exit future completes before the process reports that it is no longer alive.
 * <p>
 * The lagging process models what a CI probe observed on Windows with JDK 27 when four child JVMs were destroyed at
 * the same time: after {@code onExit()} completed, {@code isAlive()} stayed {@code true} for about 15 ms while
 * {@code exitValue()} already returned the status and {@code waitFor(timeout)} had not yet returned {@code true}.
 */
public final class CommandProcessContractTest
{
	/**
	 * How long the contract waits for a process, whose exit future completed, to stop being alive, in the tests that
	 * expect the wait to expire.
	 */
	private static final Duration SHORT_TERMINATION_WAIT = Duration.ofMillis(50);

	/**
	 * Creates a test instance.
	 */
	public CommandProcessContractTest()
	{
	}

	/**
	 * Verifies that a destroyed process whose exit future completed is accepted once it stops being alive.
	 *
	 * @throws IOException if a process stream cannot be closed
	 * @throws InterruptedException if a process wait is interrupted
	 */
	@Test
	public void destroyedProcessMayStayAliveBriefly() throws IOException, InterruptedException
	{
		new CommandProcessContract((status, stdout, stderr) -> new LaggingProcess(true, status, stdout, stderr)).
			terminationCompletesExitFuture();
	}

	/**
	 * Verifies that a completed process whose exit future completed is accepted once it stops being alive.
	 *
	 * @throws IOException if a process stream cannot be read or closed
	 * @throws InterruptedException if a process wait is interrupted
	 */
	@Test
	public void completedProcessMayStayAliveBriefly() throws IOException, InterruptedException
	{
		new CommandProcessContract((status, stdout, stderr) -> new LaggingProcess(true, status, stdout, stderr)).
			completionDeliversStatusAndOutput();
	}

	/**
	 * Verifies that a closed process whose exit future completed is accepted once it stops being alive.
	 *
	 * @throws IOException if a process stream cannot be read or closed
	 * @throws InterruptedException if a process wait is interrupted
	 */
	@Test
	public void closedProcessMayStayAliveBriefly() throws IOException, InterruptedException
	{
		new CommandProcessContract((status, stdout, stderr) -> new LaggingProcess(true, status, stdout, stderr)).
			closeReleasesOutputStream();
	}

	/**
	 * Verifies that a destroyed process that never stops being alive is rejected.
	 *
	 * @throws IOException if a process stream cannot be closed
	 * @throws InterruptedException if a process wait is interrupted
	 */
	@Test(expectedExceptions = IllegalArgumentException.class, expectedExceptionsMessageRegExp = "(?s).*terminated.*")
	public void destroyedProcessThatStaysAliveIsRejected() throws IOException, InterruptedException
	{
		new CommandProcessContract((status, stdout, stderr) -> new LaggingProcess(false, status, stdout, stderr),
			SHORT_TERMINATION_WAIT).terminationCompletesExitFuture();
	}

	/**
	 * Verifies that a completed process that never stops being alive is rejected.
	 *
	 * @throws IOException if a process stream cannot be read or closed
	 * @throws InterruptedException if a process wait is interrupted
	 */
	@Test(expectedExceptions = IllegalArgumentException.class, expectedExceptionsMessageRegExp = "(?s).*terminated.*")
	public void completedProcessThatStaysAliveIsRejected() throws IOException, InterruptedException
	{
		new CommandProcessContract((status, stdout, stderr) -> new LaggingProcess(false, status, stdout, stderr),
			SHORT_TERMINATION_WAIT).completionDeliversStatusAndOutput();
	}

	/**
	 * Verifies that a closed process that never stops being alive is rejected.
	 *
	 * @throws IOException if a process stream cannot be read or closed
	 * @throws InterruptedException if a process wait is interrupted
	 */
	@Test(expectedExceptions = IllegalArgumentException.class, expectedExceptionsMessageRegExp = "(?s).*terminated.*")
	public void closedProcessThatStaysAliveIsRejected() throws IOException, InterruptedException
	{
		new CommandProcessContract((status, stdout, stderr) -> new LaggingProcess(false, status, stdout, stderr),
			SHORT_TERMINATION_WAIT).closeReleasesOutputStream();
	}

	/**
	 * A process that publishes its exit status and completes its exit future when it exits, but that reports itself
	 * alive until a caller waits for it, as a Windows process whose object is not yet signalled does.
	 */
	private static final class LaggingProcess extends Process implements CommandProcessContract.Fixture
	{
		/**
		 * The status that a destroyed process publishes.
		 */
		private static final int DESTROYED_STATUS = 143;
		private final CompletableFuture<Process> exit = new CompletableFuture<>();
		/**
		 * {@code true} if waiting for the exited process ends its lagging, {@code false} if it reports itself alive
		 * forever.
		 */
		private final boolean eventuallyTerminates;
		private final int completionStatus;
		private final ClosableOutput output;
		private volatile int status;
		private volatile boolean terminated;

		/**
		 * Creates a live process.
		 *
		 * @param eventuallyTerminates {@code true} if the process stops reporting itself alive once it is waited for
		 * @param completionStatus     the status that completing the process publishes
		 * @param stdout               the standard-output payload
		 * @param stderr               the standard-error payload
		 */
		private LaggingProcess(boolean eventuallyTerminates, int completionStatus, String stdout, String stderr)
		{
			this.eventuallyTerminates = eventuallyTerminates;
			this.completionStatus = completionStatus;
			this.output = new ClosableOutput((stdout + stderr).getBytes(UTF_8));
		}

		@Override
		public OutputStream getOutputStream()
		{
			return OutputStream.nullOutputStream();
		}

		@Override
		public InputStream getInputStream()
		{
			return output;
		}

		@Override
		public InputStream getErrorStream()
		{
			return InputStream.nullInputStream();
		}

		@Override
		public int waitFor()
		{
			exit.join();
			terminated = eventuallyTerminates;
			return status;
		}

		@Override
		public boolean waitFor(long timeout, TimeUnit unit)
		{
			if (!exit.isDone())
				return false;
			terminated = eventuallyTerminates;
			return terminated;
		}

		@Override
		public int exitValue()
		{
			if (!exit.isDone())
				throw new IllegalThreadStateException("The process is running");
			return status;
		}

		@Override
		public boolean isAlive()
		{
			return !terminated;
		}

		@Override
		public CompletableFuture<Process> onExit()
		{
			return exit;
		}

		@Override
		public void destroy()
		{
			status = DESTROYED_STATUS;
			exit.complete(this);
		}

		@Override
		public Process process()
		{
			return this;
		}

		@Override
		public void complete()
		{
			status = completionStatus;
			exit.complete(this);
		}

		@Override
		public void close() throws IOException
		{
			output.close();
		}

		/**
		 * A process output whose reads fail once it is closed.
		 */
		private static final class ClosableOutput extends InputStream
		{
			private final ByteArrayInputStream bytes;
			private boolean closed;

			/**
			 * Creates the output.
			 *
			 * @param content the output's content
			 */
			private ClosableOutput(byte[] content)
			{
				this.bytes = new ByteArrayInputStream(content);
			}

			@Override
			public int available() throws IOException
			{
				if (closed)
					throw new IOException("Stream closed");
				return bytes.available();
			}

			@Override
			public int read() throws IOException
			{
				if (closed)
					throw new IOException("Stream closed");
				return bytes.read();
			}

			@Override
			public int read(byte[] buffer, int offset, int length) throws IOException
			{
				if (closed)
					throw new IOException("Stream closed");
				return bytes.read(buffer, offset, length);
			}

			@Override
			public void close()
			{
				closed = true;
			}
		}
	}
}
