package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.HookRead;
import com.holdmyspot.cat.common.runner.ProcessOutput;
import com.holdmyspot.cat.common.runner.fakes.test.EscapedWriter;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.runner.fakes.test.FakeNanoTime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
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
		// Requirement: R-I254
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
				// Exits only once the read waits, so that the read is one that waits for output when the process exits
				requireThat(process.awaitPendingRead(READ_LIMIT), "readPending").isTrue();
				process.exit();

				requireThat(new String(first, UTF_8), "first").isEqualTo("written\n");
				requireThat(read.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS), "read").isEqualTo(-1);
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
				try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream(),
					new FakeNanoTime(Duration.ofMinutes(1))))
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
	 * Verifies that a stream that outlasts the exit delivers output that arrives after it was asked to end, until
	 * 30 seconds have passed since, and records that the pipe was closed.
	 *
	 * @throws IOException          if the stream cannot be read or closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the read does not end
	 */
	@Test(timeOut = 10_000)
	public void deliversOutputFinishedAfterEndAsked()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I254
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			process.holdPipesAfterExit();
			try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream(), time))
			{
				output.endAfterAvailable();
				process.exit();
				// The stream waits in a read for what the holder of the pipe still writes
				requireThat(process.awaitPendingRead(READ_LIMIT), "readPending").isTrue();
				time.advance(Duration.ofSeconds(30).minusNanos(1));
				process.emit("late");
				process.releasePipes();

				requireThat(readToEnd(output), "output").isEqualTo("late\n");
				requireThat(output.readTimes(0, 0).endedBy(), "endedBy").isEqualTo(HookRead.EndedBy.CLOSED);
			}
			finally
			{
				process.releasePipes();
			}
		}
	}

	/**
	 * Verifies that a stream that outlasts the exit keeps reading what a process writes until 30 seconds have passed
	 * since it was asked to end, and then ends although the process still writes.
	 *
	 * @throws IOException          if the stream cannot be read or closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the read does not end
	 */
	@Test(timeOut = 10_000)
	public void endsWritingProcessThirtySecondsAfterAsk()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I254
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			process.keepWritingAfterExit("escaped");
			process.exit();
			try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream(), time))
			{
				output.endAfterAvailable();
				time.advance(Duration.ofSeconds(30).minusNanos(1));
				byte[] written = output.readNBytes("escaped\n".length() * 3);
				requireThat(new String(written, UTF_8), "written").isEqualTo("escaped\nescaped\nescaped\n");

				time.advance(Duration.ofNanos(1));

				readToEnd(output);
				requireThat(output.readTimes(0, 0).endedBy(), "endedBy").isEqualTo(HookRead.EndedBy.DRAINED);
			}
		}
	}

	/**
	 * Verifies that a stream that first looks at its pipe more than 30 seconds after it was asked to end, after every
	 * process had closed the pipe, records that the pipe was closed rather than that the stream stopped reading it.
	 *
	 * @throws IOException          if the stream cannot be read or closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the read does not end
	 */
	@Test(timeOut = 10_000)
	public void seesClosedPipeWhenItLooksLate()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			process.emit("written");
			process.exit();
			try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream(), time))
			{
				output.endAfterAvailable();
				time.advance(Duration.ofSeconds(31));

				requireThat(readToEnd(output), "output").isEqualTo("written\n");
				requireThat(output.readTimes(0, 0).endedBy(), "endedBy").isEqualTo(HookRead.EndedBy.CLOSED);
			}
		}
	}

	/**
	 * Verifies that a stream that outlasts the exit still waits for a stuck read just before 30 seconds have passed
	 * since it was asked to end, and ends once they have.
	 *
	 * @throws IOException          if the stream cannot be closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the read does not end
	 */
	@Test(timeOut = 10_000)
	public void hookReadIsAbandonedThirtySecondsAfterAsk()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I254
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			process.holdPipesAfterExit();
			process.exit();
			try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream(), time))
			{
				// A reader that is not in its read yet finds the request first and reads what the pipe holds instead
				requireThat(process.awaitPendingRead(READ_LIMIT), "readPending").isTrue();
				output.endAfterAvailable();
				time.advance(Duration.ofSeconds(30).minusNanos(1));
				FutureTask<Integer> read = new FutureTask<>(output::read);
				Thread.ofVirtual().start(read);
				try
				{
					// The looks that the read takes before it may end last about half a second, so this leaves several
					// seconds for a loaded machine to take them
					read.get(3, TimeUnit.SECONDS);
				}
				catch (TimeoutException _)
				{
					// The read is still waiting, as it should
				}
				requireThat(read.isDone(), "readEndedBeforeLimit").isFalse();

				time.advance(Duration.ofNanos(1));

				requireThat(read.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS), "read").isEqualTo(-1);
			}
			finally
			{
				process.releasePipes();
			}
		}
	}

	/**
	 * Verifies that output that a reader delivers within a few looks is not lost when the 30 seconds pass at once, as
	 * in a pause of the whole JVM: the stream gives up on a thread only once it also found it in the same call at many
	 * looks in a row.
	 *
	 * @throws IOException          if the stream cannot be read or closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the read does not end
	 */
	@Test(timeOut = 10_000)
	public void waitsForLooksWhenThirtySecondsPass()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I254
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			process.stallReads();
			process.emit("late");
			try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream(), time))
			{
				output.endAfterAvailable();
				time.advance(Duration.ofSeconds(31));
				FutureTask<byte[]> read = new FutureTask<>(output::readAllBytes);
				Thread.ofVirtual().start(read);
				try
				{
					// Time for a few looks, far fewer than the stream takes before it gives up
					read.get(100, TimeUnit.MILLISECONDS);
				}
				catch (TimeoutException _)
				{
					// The read is still waiting, as it should
				}
				requireThat(read.isDone(), "readEndedBeforeOutput").isFalse();
				process.resumeReads();

				requireThat(new String(read.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS), UTF_8), "read").
					isEqualTo("late\n");
			}
			finally
			{
				process.resumeReads();
				process.releasePipes();
			}
		}
	}

	/**
	 * Verifies the times and the kind of end that a stream that outlasts the exit records: for a pipe that every
	 * process closed, for one that was read up to what it held when the end was asked for, and for a read that was
	 * given up, while it waited for output and while the JDK's drain held the pipe.
	 *
	 * @throws IOException          if a stream cannot be read or closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if a read fails
	 * @throws TimeoutException     if a read does not end
	 */
	@Test(timeOut = 10_000)
	public void recordsHowReadEnded()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I254
		requireThat(readOfClosedPipe(), "closed").isEqualTo(new HookRead(Optional.of(Duration.ZERO), Duration.ZERO,
			Optional.of(Duration.ofMillis(10)), Optional.empty(), Duration.ofMillis(20), HookRead.EndedBy.CLOSED,
			Optional.empty(), Optional.empty()));
		requireThat(readOfDrainedPipe(), "drained").isEqualTo(new HookRead(Optional.of(Duration.ZERO), Duration.ZERO,
			Optional.of(Duration.ofMillis(10)), Optional.of(Duration.ofMillis(20)), Duration.ofMillis(30_020),
			HookRead.EndedBy.DRAINED, Optional.empty(), Optional.empty()));
		requireAbandonedReads();
	}

	/**
	 * Reads the output of a process that writes a line and exits, which closes the pipe.
	 *
	 * @return the times of the read, on a clock that the fixture advances
	 * @throws IOException if the stream cannot be read or closed
	 */
	private static HookRead readOfClosedPipe() throws IOException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream(), time))
			{
				time.advance(Duration.ofMillis(10));
				process.emit("written");
				requireThat(output.readNBytes("written\n".length()).length, "firstLength").isEqualTo(8);
				time.advance(Duration.ofMillis(10));
				process.exit();
				requireThat(output.read(), "end").isEqualTo(-1);
				return output.readTimes(0, 0);
			}
		}
	}

	/**
	 * Reads the output of a running process that wrote a line, and asks for the end.
	 *
	 * @return the times of the read, on a clock that the fixture advances
	 * @throws IOException if the stream cannot be read or closed
	 */
	private static HookRead readOfDrainedPipe() throws IOException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream(), time))
			{
				time.advance(Duration.ofMillis(10));
				process.emit("written");
				requireThat(output.readNBytes("written\n".length()).length, "firstLength").isEqualTo(8);
				time.advance(Duration.ofMillis(10));
				output.endAfterAvailable();
				time.advance(Duration.ofSeconds(30));
				requireThat(output.read(), "end").isEqualTo(-1);
				return output.readTimes(0, 0);
			}
		}
	}

	/**
	 * Gives up a read that waits for output and a read behind the JDK's drain at the same time, and requires what each
	 * records.
	 *
	 * @throws IOException          if a stream cannot be closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if a read fails
	 * @throws TimeoutException     if a read does not end
	 */
	private static void requireAbandonedReads()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (FakeHarnessCli silent = new FakeHarnessCli(_ ->
		{
		});
			FakeHarnessCli draining = new FakeHarnessCli(_ ->
			{
			}))
		{
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			silent.holdPipesAfterExit();
			silent.exit();
			draining.holdPipesAfterExit();
			draining.drainForeverAfterExit();
			draining.exit();
			try (ProcessOutput waiting = ProcessOutput.outlastingExit(silent, silent.getInputStream(), time);
				ProcessOutput behindDrain = outlastingExitWithoutWaiting(draining, time))
			{
				requireThat(silent.awaitPendingRead(READ_LIMIT), "readPending").isTrue();
				time.advance(Duration.ofMillis(10));
				waiting.endAfterAvailable();
				behindDrain.endAfterAvailable();
				time.advance(Duration.ofSeconds(30));
				FutureTask<byte[]> waitingRead = new FutureTask<>(waiting::readAllBytes);
				FutureTask<byte[]> behindDrainRead = new FutureTask<>(behindDrain::readAllBytes);
				Thread.ofVirtual().start(waitingRead);
				Thread.ofVirtual().start(behindDrainRead);
				waitingRead.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS);
				behindDrainRead.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS);

				Optional<String> parked = Optional.empty();
				if (Platform.current().isLinux())
					parked = Optional.of("S");
				Duration asked = Duration.ofMillis(10);
				Duration ended = asked.plusSeconds(30);
				requireThat(waiting.readTimes(0, 0), "waiting").isEqualTo(new HookRead(Optional.of(Duration.ZERO),
					Duration.ZERO, Optional.empty(), Optional.of(asked), ended, HookRead.EndedBy.ABANDONED,
					Optional.of(HookRead.WaitingFor.OUTPUT), parked));
				requireThat(behindDrain.readTimes(0, 0), "behindDrain").isEqualTo(new HookRead(Optional.empty(),
					Duration.ZERO, Optional.empty(), Optional.of(asked), ended, HookRead.EndedBy.ABANDONED,
					Optional.of(HookRead.WaitingFor.PIPE), parked));
			}
			finally
			{
				silent.releasePipes();
				draining.releasePipes();
			}
		}
	}

	/**
	 * Verifies that a read that reached the end of the output stays recorded as it ended, and that the stream ends
	 * although closing the pipe stalls: when the pipe had ended before the caller asks for the end, and when the stream
	 * stopped reading the pipe 30 seconds after the caller asked.
	 *
	 * @throws IOException          if a stream cannot be read or closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if a read fails
	 * @throws TimeoutException     if a read does not end
	 */
	@Test(timeOut = 10_000)
	public void keepsEndOfReadWhoseCloseStalls()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I254
		requireThat(readWithStalledClose(false), "closed").isEqualTo(new HookRead(Optional.of(Duration.ZERO),
			Duration.ZERO, Optional.of(Duration.ofMillis(10)), Optional.empty(), Duration.ofMillis(20),
			HookRead.EndedBy.CLOSED, Optional.empty(), Optional.empty()));
		requireThat(readWithStalledClose(true), "drained").isEqualTo(new HookRead(Optional.of(Duration.ZERO),
			Duration.ZERO, Optional.of(Duration.ofMillis(10)), Optional.of(Duration.ofMillis(20)),
			Duration.ofMillis(30_020), HookRead.EndedBy.DRAINED, Optional.empty(), Optional.empty()));
	}

	/**
	 * Reads the output of a process that writes a line, on a pipe whose close stalls once the reader reached the end of
	 * the output.
	 *
	 * @param drained whether the reader reaches the end because the caller asked for it, while the process runs, rather
	 *                than because the process exited
	 * @return the times of the read, on a clock that the fixture advances
	 * @throws IOException          if the stream cannot be read or closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the read does not end
	 */
	private static HookRead readWithStalledClose(boolean drained)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		}))
		{
			process.stallOutputClose();
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream(), time))
			{
				time.advance(Duration.ofMillis(10));
				process.emit("written");
				requireThat(output.readNBytes("written\n".length()).length, "firstLength").isEqualTo(8);
				time.advance(Duration.ofMillis(10));
				if (drained)
				{
					output.endAfterAvailable();
					time.advance(Duration.ofSeconds(30));
				}
				else
					process.exit();
				requireThat(process.awaitStalledClose(READ_LIMIT), "closeStalled").isTrue();
				// A request that comes after the pipe ended is not part of the read
				output.endAfterAvailable();
				time.advance(Duration.ofSeconds(30));

				requireThat(readToEnd(output), "rest").isEmpty();
				return output.readTimes(0, 0);
			}
			finally
			{
				process.releasePipes();
			}
		}
	}

	/**
	 * Creates a stream that outlasts the exit without waiting for its thread to hold the pipe, which an interrupted
	 * caller does not do. This spares a test the wait for a thread that cannot get the pipe.
	 *
	 * @param process the process
	 * @param time    the clock
	 * @return the stream
	 */
	private static ProcessOutput outlastingExitWithoutWaiting(FakeHarnessCli process, FakeNanoTime time)
	{
		Thread.currentThread().interrupt();
		try
		{
			return ProcessOutput.outlastingExit(process, process.getInputStream(), time);
		}
		finally
		{
			Thread.interrupted();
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
					try (ProcessOutput output = ProcessOutput.outlastingExit(process, process.getInputStream(),
						new FakeNanoTime(Duration.ofMinutes(1))))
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
