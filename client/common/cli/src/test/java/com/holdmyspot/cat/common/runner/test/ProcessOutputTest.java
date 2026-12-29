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
import com.holdmyspot.cat.common.test.ChildJvm;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jdk.management.VirtualThreadSchedulerMXBean;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests when {@link ProcessOutput} ends, and what closing it occupies. {@link FakeHarnessCli} stands in for a process
 * whose pipe stays open after it exits or while it runs; some tests start real processes, to check a real pipe.
 */
public final class ProcessOutputTest
{
	private static final Duration READ_LIMIT = Duration.ofSeconds(5);

	/**
	 * The longest wait for the first output of a new JVM, which may start beside other JVMs on a loaded machine.
	 */
	private static final Duration JVM_OUTPUT_LIMIT = Duration.ofSeconds(30);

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
				EscapedWriter.foundPipeClosedLater(writer);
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
				EscapedWriter.foundPipeClosedLater(writer);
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
	 * Verifies that on Windows, where the close of a pipe waits for a read of it that is in progress, closing more such
	 * streams than the virtual thread scheduler has carrier threads leaves a carrier that runs another virtual thread.
	 *
	 * @throws IOException          if a process cannot be started, or a stream or process cannot be closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if a read or a close fails
	 * @throws TimeoutException     if a read or a close does not end
	 */
	@Test(timeOut = 60_000)
	public void closingReadPipesSparesCarriersOnWindows()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows makes the close of a pipe wait for a read of it");
		int carriers = ManagementFactory.getPlatformMXBean(VirtualThreadSchedulerMXBean.class).getParallelism();
		// One more than the carriers, so that closes that keep a carrier each keep all of them
		int streamCount = carriers + 1;
		Thread unrelated = Thread.ofVirtual().unstarted(() ->
		{
		});
		try (StreamsInRead streams = new StreamsInRead())
		{
			streams.start(streamCount);
			streams.closeAtOnce();
			unrelated.start();

			requireThat(unrelated.join(READ_LIMIT), "unrelatedVirtualThreadRan").
				withContext(READ_LIMIT, "waitedFor").
				withContext(streamCount, "streamsClosedDuringRead").
				withContext(carriers, "carrierThreads").
				isTrue();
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
	 * given up while it waited for output.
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
		requireThat(readOfClosedPipe(), "closed").isEqualTo(new HookRead(Duration.ZERO,
			Optional.of(Duration.ofMillis(10)), Optional.empty(), Duration.ofMillis(20), HookRead.EndedBy.CLOSED,
			Optional.empty(), Optional.empty()));
		requireThat(readOfDrainedPipe(), "drained").isEqualTo(new HookRead(Duration.ZERO,
			Optional.of(Duration.ofMillis(10)), Optional.of(Duration.ofMillis(20)), Duration.ofMillis(30_020),
			HookRead.EndedBy.DRAINED, Optional.empty(), Optional.empty()));
		requireAbandonedRead();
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
	 * Gives up a read that waits for output, and requires what it records.
	 *
	 * @throws IOException          if the stream cannot be closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if the read fails
	 * @throws TimeoutException     if the read does not end
	 */
	private static void requireAbandonedRead()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (FakeHarnessCli silent = new FakeHarnessCli(_ ->
		{
		}))
		{
			FakeNanoTime time = new FakeNanoTime(Duration.ZERO);
			silent.holdPipesAfterExit();
			silent.exit();
			try (ProcessOutput waiting = ProcessOutput.outlastingExit(silent, silent.getInputStream(), time))
			{
				requireThat(silent.awaitPendingRead(READ_LIMIT), "readPending").isTrue();
				time.advance(Duration.ofMillis(10));
				waiting.endAfterAvailable();
				time.advance(Duration.ofSeconds(30));
				FutureTask<byte[]> waitingRead = new FutureTask<>(waiting::readAllBytes);
				Thread.ofVirtual().start(waitingRead);
				waitingRead.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS);

				Optional<String> parked = Optional.empty();
				if (Platform.current().isLinux())
					parked = Optional.of("S");
				Duration asked = Duration.ofMillis(10);
				Duration ended = asked.plusSeconds(30);
				requireThat(waiting.readTimes(0, 0), "waiting").isEqualTo(new HookRead(Duration.ZERO, Optional.empty(),
					Optional.of(asked), ended, HookRead.EndedBy.ABANDONED, Optional.of(HookRead.WaitingFor.OUTPUT),
					parked));
			}
			finally
			{
				silent.releasePipes();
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
		requireThat(readWithStalledClose(false), "closed").isEqualTo(new HookRead(Duration.ZERO,
			Optional.of(Duration.ofMillis(10)), Optional.empty(), Duration.ofMillis(20), HookRead.EndedBy.CLOSED,
			Optional.empty(), Optional.empty()));
		requireThat(readWithStalledClose(true), "drained").isEqualTo(new HookRead(Duration.ZERO,
			Optional.of(Duration.ofMillis(10)), Optional.of(Duration.ofMillis(20)), Duration.ofMillis(30_020),
			HookRead.EndedBy.DRAINED, Optional.empty(), Optional.empty()));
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
	 * Streams of the output of processes, each with a thread of its own inside a read of the output.
	 */
	private static final class StreamsInRead implements AutoCloseable
	{
		/**
		 * The processes that run {@link SilentProcess}, one for each stream.
		 */
		private final List<Process> processes = new ArrayList<>();
		/**
		 * The streams of the output of {@link #processes}.
		 */
		private final List<StreamInRead> streams = new ArrayList<>();

		/**
		 * Starts processes, and returns once a thread of each process's stream is inside a read of the process's output.
		 *
		 * @param count the number of processes to start
		 * @throws IOException          if a process cannot be started
		 * @throws InterruptedException if the wait for a process's output is interrupted
		 * @throws ExecutionException   if a read of a process's output fails
		 * @throws TimeoutException     if a process writes nothing
		 */
		private void start(int count)
			throws IOException, InterruptedException, ExecutionException, TimeoutException
		{
			// The JVMs all start before the first read, so that they start at the same time
			for (int i = 0; i < count; ++i)
			{
				processes.add(new ProcessBuilder(ChildJvm.command(List.of("-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC"),
					SilentProcess.class)).start());
			}
			processes.forEach(process -> streams.add(new StreamInRead(process)));
			for (StreamInRead stream : streams)
				stream.awaitRead();
		}

		/**
		 * Closes every stream, all at the same time, and waits for each close to return.
		 *
		 * @throws InterruptedException if the wait is interrupted
		 * @throws ExecutionException   if a close fails
		 * @throws TimeoutException     if a close does not return
		 */
		private void closeAtOnce() throws InterruptedException, ExecutionException, TimeoutException
		{
			// In turn, each close would add the second that close() waits for a pipe that does not close
			List<FutureTask<Void>> closes = new ArrayList<>();
			for (StreamInRead stream : streams)
			{
				FutureTask<Void> close = new FutureTask<>(() ->
				{
					stream.output.close();
					return null;
				});
				closes.add(close);
				Thread.ofPlatform().daemon().start(close);
			}
			for (FutureTask<Void> close : closes)
				close.get(READ_LIMIT.toMillis(), TimeUnit.MILLISECONDS);
		}

		@Override
		public void close() throws IOException
		{
			// Ending the processes ends the reads, so that every close of a pipe returns
			processes.forEach(Process::destroyForcibly);
			while (!processes.isEmpty())
				processes.removeLast().close();
			for (StreamInRead stream : streams)
				stream.output.close();
		}
	}

	/**
	 * The stream of one process's output.
	 */
	private static final class StreamInRead
	{
		/**
		 * The process's output, which notes the thread that reads it.
		 */
		private final ReaderRecordingStream pipe;
		/**
		 * The stream under test, which reads {@link #pipe}.
		 */
		private final ProcessOutput output;

		/**
		 * Creates a stream that ends with the process's output.
		 *
		 * @param process a process that runs {@link SilentProcess}
		 */
		private StreamInRead(Process process)
		{
			this.pipe = new ReaderRecordingStream(process.getInputStream());
			this.output = ProcessOutput.endingWithPipe(process, pipe);
		}

		/**
		 * Reads what the process writes, and returns once the stream's thread is inside its next read of the process's
		 * output, where it stays until the process ends.
		 *
		 * @throws InterruptedException if the wait for the output is interrupted
		 * @throws ExecutionException   if the read fails
		 * @throws TimeoutException     if the process writes nothing
		 */
		private void awaitRead() throws InterruptedException, ExecutionException, TimeoutException
		{
			// The first read starts the stream's thread. It runs on a thread of its own because it ignores interrupts, so
			// the wait for it cannot end it.
			FutureTask<byte[]> read = new FutureTask<>(() -> output.readNBytes(SilentProcess.OUTPUT.length()));
			Thread.ofPlatform().daemon().start(read);
			requireThat(new String(read.get(JVM_OUTPUT_LIMIT.toMillis(), TimeUnit.MILLISECONDS), UTF_8), "firstOutput").
				isEqualTo(SilentProcess.OUTPUT);

			pipe.awaitRead();
		}
	}

	/**
	 * Passes every call on to a process's pipe, and notes which thread reads it.
	 */
	private static final class ReaderRecordingStream extends FilterInputStream
	{
		/**
		 * The thread that last started to read the pipe, or {@code null} before the first read.
		 */
		private volatile Thread reader;

		/**
		 * Creates a stream.
		 *
		 * @param pipe the process's output
		 */
		private ReaderRecordingStream(InputStream pipe)
		{
			super(pipe);
		}

		@Override
		public int read(byte[] target, int offset, int length) throws IOException
		{
			reader = Thread.currentThread();
			return super.read(target, offset, length);
		}

		/**
		 * Waits until the thread that last started to read is inside the operating system's read of the pipe. A read must
		 * have started.
		 */
		private void awaitRead()
		{
			long startedAt = System.nanoTime();
			StackTraceElement[] stack = reader.getStackTrace();
			while (!isNativeRead(stack) && System.nanoTime() - startedAt < READ_LIMIT.toNanos())
			{
				Thread.yield();
				stack = reader.getStackTrace();
			}
			requireThat(isNativeRead(stack), "pipeThreadIsInRead").
				withContext(Arrays.toString(stack), "stack").
				isTrue();
		}

		/**
		 * Indicates whether a thread is inside a native method that reads.
		 *
		 * @param stack the thread's stack, the innermost call first
		 * @return {@code true} if it is
		 */
		private static boolean isNativeRead(StackTraceElement[] stack)
		{
			return stack.length > 0 && stack[0].isNativeMethod() && stack[0].getMethodName().startsWith("read");
		}
	}

	/**
	 * A program that writes {@link #OUTPUT} and then nothing more, while it keeps its output open until its input ends.
	 */
	public static final class SilentProcess
	{
		/**
		 * What the program writes to its standard output, which tells its reader that it runs.
		 */
		static final String OUTPUT = "written";

		/**
		 * Prevents instantiation.
		 */
		private SilentProcess()
		{
		}

		/**
		 * Runs the program.
		 *
		 * @param args ignored
		 * @throws IOException if the input cannot be read
		 */
		public static void main(String[] args) throws IOException
		{
			System.out.print(OUTPUT);
			System.out.flush();
			System.in.transferTo(OutputStream.nullOutputStream());
		}
	}
}
