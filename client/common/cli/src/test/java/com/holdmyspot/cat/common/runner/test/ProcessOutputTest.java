package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.runner.ProcessOutput;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.testng.annotations.Test;

/**
 * Tests when {@link ProcessOutput} ends. {@link FakeHarnessCli} stands in for a process whose pipe stays open after it
 * exits or while it runs.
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

				closeWhileRead(output);

				requireThat(read.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS), "read").isEqualTo(-1);
				reader.join();
			}
		}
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
}
