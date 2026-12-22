package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.ProcessOutput;
import com.holdmyspot.cat.common.runner.fakes.test.EscapedWriter;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests when {@link ProcessOutput} ends. {@link FakeHarnessCli} stands in for a process whose pipe stays open after it
 * exits or while it runs; two tests start a real process, to check the same on a real pipe.
 */
public final class ProcessOutputTest
{
	private static final Duration READ_LIMIT = Duration.ofSeconds(5);

	/**
	 * Verifies that the stream delivers what the process wrote before it exited, and then ends although the pipe still
	 * has more to read, as it does while a process outside the process tree keeps writing to it.
	 *
	 * @throws IOException if the output cannot be read
	 */
	@Test(timeOut = 10_000)
	public void endsAtWhatWasWrittenBeforeExit() throws IOException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.keepWritingAfterExit("escaped");
			process.emit("written");
			process.exit();
			try (ProcessOutput output = new ProcessOutput(process, process.getInputStream()))
			{
				// The fake's pipe holds the written line and the first line of the process that keeps writing
				requireThat(new String(output.readAllBytes(), UTF_8), "output").isEqualTo("written\nescaped\n");
			}
		}
	}

	/**
	 * Verifies that {@link ProcessOutput#endAfterAvailable()} ends the stream of a process that keeps running, after
	 * what the pipe holds.
	 *
	 * @throws IOException if the output cannot be read
	 */
	@Test(timeOut = 10_000)
	public void endsAfterAvailableWhileProcessRuns() throws IOException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.emit("written");
			try (ProcessOutput output = new ProcessOutput(process, process.getInputStream()))
			{
				output.endAfterAvailable();

				requireThat(new String(output.readAllBytes(), UTF_8), "output").isEqualTo("written\n");
				requireThat(process.isAlive(), "process.isAlive()").isTrue();
			}
		}
	}

	/**
	 * Verifies that a stream that ends with its pipe ends when a running process closes its output.
	 *
	 * @throws IOException if the output cannot be read
	 */
	@Test(timeOut = 10_000)
	public void endsWhenRunningProcessClosesPipe()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.emit("written");
			process.closeOutput();
			try (ProcessOutput output = ProcessOutput.endingWithPipe(process, process.getInputStream()))
			{
				requireThat(readToEnd(output), "output").isEqualTo("written\n");
				requireThat(process.isAlive(), "process.isAlive()").isTrue();
			}
			finally
			{
				process.exit();
			}
		}
	}

	/**
	 * Verifies that a stream that was waiting in a read when the process exited ends although another process holds
	 * the pipe open and writes nothing, and that closing it does not wait either.
	 *
	 * @throws IOException          if the stream cannot be read or closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the read does not end
	 */
	@Test(timeOut = 10_000)
	public void endsAfterExitWhilePipeIsHeld()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.holdPipesAfterExit();
			process.emit("written");
			try (ProcessOutput output = ProcessOutput.endingWithPipe(process, process.getInputStream()))
			{
				byte[] first = output.readNBytes("written\n".length());
				FutureTask<Integer> read = new FutureTask<>(output::read);
				Thread.ofVirtual().start(read);
				// Exits only once the read waits, so that a late reading thread cannot count as one that left output
				requireThat(process.awaitPendingRead(READ_LIMIT), "readPending").isTrue();
				process.exit();

				requireThat(new String(first, UTF_8), "first").isEqualTo("written\n");
				requireThat(read.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS), "read").isEqualTo(-1);
				// The stream was waiting for output that had not arrived, so it left none behind
				requireThat(output.leftOutputUnread(), "leftOutputUnread").isFalse();
			}
			finally
			{
				process.releasePipes();
			}
		}
	}

	/**
	 * Verifies on a real pipe that a stream that ends with its pipe delivers the output of a process that closes it and
	 * keeps running.
	 *
	 * @throws IOException if the process cannot be started or read
	 */
	@Test(timeOut = 10_000)
	public void seesRealProcessCloseItsOutput()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Needs a POSIX shell");
		Process process = new ProcessBuilder("sh", "-c", "printf written; exec >&-; exec sleep 30").start();
		try (ProcessOutput output = ProcessOutput.endingWithPipe(process, process.getInputStream()))
		{
			requireThat(readToEnd(output), "output").isEqualTo("written");
			requireThat(process.isAlive(), "process.isAlive()").isTrue();
		}
		finally
		{
			process.destroyForcibly();
		}
	}

	/**
	 * Verifies on a real pipe that a stream that ends with its pipe ends, and closes without waiting, after its process
	 * exited while a process outside its process tree holds the pipe open.
	 *
	 * @throws IOException if a fixture cannot be written or the process cannot be started or read
	 */
	@Test(timeOut = 8_000)
	public void endsWhileRealEscapeeHoldsPipe() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path writer = cleanup.add(Files.createTempDirectory("cat-process-output-"));
			try (Process process = new ProcessBuilder("sh", "-c",
				EscapedWriter.start(1, writer) + "; sleep 0.1; printf written").start())
			{
				try (ProcessOutput output = ProcessOutput.endingWithPipe(process, process.getInputStream()))
				{
					requireThat(new String(output.readAllBytes(), UTF_8), "output").isEqualTo("written");
				}
				// Lets the writer end
				EscapedWriter.foundPipeClosed(writer);
			}
		}
	}

	/**
	 * Verifies on a real pipe that a stream that outlasts the exit, once asked to end, ends although a process outside
	 * its process tree holds the pipe open.
	 *
	 * @throws IOException if a fixture cannot be written or the process cannot be started or read
	 */
	@Test(timeOut = 8_000)
	public void endsOnRequestWhileRealEscapeeHoldsPipe()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path writer = cleanup.add(Files.createTempDirectory("cat-process-output-"));
			try (Process process = new ProcessBuilder("sh", "-c",
				EscapedWriter.start(1, writer) + "; sleep 0.1; printf written").start())
			{
				try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream()))
				{
					byte[] first = output.readNBytes("written".length());
					output.endAfterAvailable();

					requireThat(new String(first, UTF_8), "first").isEqualTo("written");
					requireThat(readToEnd(output), "rest").isEmpty();
				}
				// Lets the writer end
				EscapedWriter.foundPipeClosed(writer);
			}
		}
	}

	/**
	 * Verifies that closing the stream ends a read that waits for output.
	 *
	 * @throws IOException          if the stream cannot be closed
	 * @throws InterruptedException if the wait for the read is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the read does not end
	 */
	@Test(timeOut = 10_000)
	public void closeEndsWaitingRead() throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			try (ProcessOutput output = new ProcessOutput(process, process.getInputStream()))
			{
				FutureTask<Integer> read = new FutureTask<>(output::read);
				Thread reader = Thread.ofVirtual().start(read);
				// The read is waiting for output once its thread waits with a time limit
				while (reader.getState() != Thread.State.TIMED_WAITING && reader.isAlive())
					Thread.yield();
				requireThat(read.isDone(), "readDone").isFalse();

				closeWhileRead(output);

				requireThat(read.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS), "read").isEqualTo(-1);
				reader.join();
			}
		}
	}

	/**
	 * Verifies that a stream that ends without having got at the pipe, because the JDK's drain holds it, reports that
	 * it left output unread.
	 *
	 * @throws IOException          if the stream cannot be closed
	 * @throws InterruptedException if the wait for the read is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the read does not end
	 */
	@Test(timeOut = 10_000)
	public void reportsOutputLeftBehindDrain()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.drainForeverAfterExit();
			process.emit("written");
			process.exit();
			try
			{
				FutureTask<Boolean> read = new FutureTask<>(() ->
				{
					try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream()))
					{
						output.endAfterAvailable();
						output.readAllBytes();
						return output.leftOutputUnread();
					}
				});
				Thread.ofVirtual().start(read);

				requireThat(read.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS), "leftOutputUnread").isTrue();
			}
			finally
			{
				process.releasePipes();
			}
		}
	}

	/**
	 * Reads a stream to its end, failing instead of waiting if it does not end.
	 *
	 * @param output the stream
	 * @return what it delivered
	 * @throws InterruptedException if the wait for the read is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the stream does not end
	 */
	private static String readToEnd(ProcessOutput output)
		throws InterruptedException, ExecutionException, TimeoutException
	{
		FutureTask<byte[]> read = new FutureTask<>(output::readAllBytes);
		Thread.ofVirtual().start(read);
		return new String(read.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS), UTF_8);
	}

	/**
	 * Closes a stream while another thread reads it, as a caller that stops reading does.
	 *
	 * @param output the stream
	 * @throws IOException if the stream cannot be closed
	 */
	private static void closeWhileRead(ProcessOutput output) throws IOException
	{
		output.close();
	}

	/**
	 * Verifies that neither a read nor closing the stream waits for the JDK's drain of the pipe at process exit, which
	 * does not end while a process outside the process tree never stops writing.
	 *
	 * @throws IOException          if the stream cannot be closed
	 * @throws InterruptedException if the wait for the read is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the read or the close does not end
	 */
	@Test(timeOut = 10_000)
	public void endsWhileDrainHoldsStream()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.holdPipesAfterExit();
			process.drainForeverAfterExit();
			process.exit();
			try
			{
				FutureTask<Integer> read = new FutureTask<>(() ->
				{
					try (ProcessOutput output = new ProcessOutput(process, process.getInputStream()))
					{
						return output.read();
					}
				});
				Thread.ofVirtual().start(read);

				requireThat(read.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS), "read").isEqualTo(-1);
			}
			finally
			{
				process.releasePipes();
			}
		}
	}

	/**
	 * Verifies that a stream that outlasts the exit, whose thread has not taken hold of the pipe when the JDK starts
	 * draining it, can still be ended and closed without waiting for the drain.
	 *
	 * @throws IOException          if the stream cannot be closed
	 * @throws InterruptedException if the wait for the read is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the read or the close does not end
	 */
	@Test(timeOut = 10_000)
	public void endsWhileDrainHeldStreamFirst()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.holdPipesAfterExit();
			process.drainForeverAfterExit();
			process.exit();
			try
			{
				FutureTask<Integer> read = new FutureTask<>(() ->
				{
					try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream()))
					{
						output.endAfterAvailable();
						return output.read();
					}
				});
				Thread.ofVirtual().start(read);

				requireThat(read.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS), "read").isEqualTo(-1);
			}
			finally
			{
				process.releasePipes();
			}
		}
	}
}
