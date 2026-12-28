package com.holdmyspot.cat.common.runner;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;


/**
 * Reads a process's standard output or standard error without making its caller wait in a read of the pipe.
 * <p>
 * A read of a pipe ends only when a byte arrives or every process that holds the pipe's other end has closed it, and
 * closing the stream does not end it. A process that left the process tree, such as a daemon that a command started,
 * can hold the pipe long after the tree was stopped. When the process exits, the JDK also drains the pipe while it
 * holds the stream's locks, which does not end while such a process keeps writing. This stream therefore gives the pipe
 * to a thread of its own, and a caller waits for that thread, never for the pipe.
 * <p>
 * The stream ends, and closes the pipe, once one of these holds:
 * <ul>
 * <li>the process has exited and everything that was in the pipe at that time has been read, unless the stream was
 * created by {@link #outlastingExit(Process, InputStream, LongSupplier)};</li>
 * <li>the pipe has ended, if the stream was created by {@link #endingWithPipe(Process, InputStream)} or
 * {@link #outlastingExit(Process, InputStream, LongSupplier)};</li>
 * <li>{@link #endAfterAvailable()} was called and everything that was in the pipe at that time has been read. A stream
 * that {@link #outlastingExit(Process, InputStream, LongSupplier)} created keeps reading until 30 seconds have passed
 * since the first call of that method or of {@link #endAtExit()}, then reads what the pipe holds, and, if the process
 * has exited, reads once more to find out whether every process closed the pipe;</li>
 * <li>{@link #close()} was called, which discards what was not read yet.</li>
 * </ul>
 * A stream that was created by the constructor does not see that a running process closed its output: it ends only once
 * the process exits.
 * <p>
 * If the stream has to end because of an exit or {@link #endAfterAvailable()}, but its thread is still waiting for the
 * pipe or in a call on it after about half a second, the stream ends without that thread. A stream that
 * {@link #outlastingExit(Process, InputStream, LongSupplier)} created ends that way only once 30 seconds have also
 * passed since {@link #endAfterAvailable()} or {@link #endAtExit()} was first called, unless the thread has read to the
 * end of the output and is held up only while closing the pipe. The thread then stays until the wait or the call
 * returns, and a process that holds the pipe can write to it until then.
 * <p>
 * The stream also notes when each step of its read happened, which {@link #readTimes(long, long)} returns.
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
	/**
	 * The number of consecutive looks, {@link #LONGEST_PAUSE} apart, at which a caller has to find the pipe's thread in
	 * the same call before it ends the stream without that thread. A thread whose read has bytes to take needs to run
	 * only once in that time. Looks are counted instead of time, so that a pause of the whole JVM counts once.
	 */
	private static final int LOOKS_BEFORE_GIVING_UP = 25;
	/**
	 * The longest that {@link #close()} waits for the pipe to close, and that
	 * {@link #outlastingExit(Process, InputStream, LongSupplier)} waits to hold it, both of which wait for the JDK's
	 * drain.
	 */
	private static final Duration PIPE_LOCK_WAIT = Duration.ofSeconds(1);
	/**
	 * How long after it was first asked to end a stream that outlasts the exit keeps reading its pipe and waiting for its
	 * thread, so that a process that is about to close the pipe can still do so.
	 */
	private static final Duration WAIT_AFTER_END_ASKED = Duration.ofSeconds(30);
	private static final int BUFFER_BYTES = 8192;

	private final Process process;
	private final InputStream pipe;
	private final End end;
	/**
	 * The monotonic clock, in nanoseconds.
	 */
	private final LongSupplier nanoTime;
	private final Lock lock = new ReentrantLock();
	/**
	 * Signalled when bytes arrive or are taken, and when the stream is asked to end.
	 */
	private final Condition changed = lock.newCondition();
	/**
	 * The bytes that the pipe's thread read last. The thread writes them only while the caller has taken all earlier
	 * ones.
	 */
	private final byte[] buffer = new byte[BUFFER_BYTES];
	/**
	 * Released once the thread of a stream that outlasts the exit holds the pipe.
	 */
	private final CountDownLatch holdsPipe = new CountDownLatch(1);
	// The fields below are guarded by "lock"
	private int position;
	private int limit;
	private boolean started;
	private boolean closed;
	private boolean ended;
	/**
	 * Whether the stream ended without its thread, which was still in a call on the pipe.
	 */
	private boolean gaveUp;
	private boolean ending;
	private boolean endsAtExit;
	/**
	 * Whether the pipe's thread is waiting for the pipe or in a call on it.
	 */
	private boolean usingPipe;
	private long pipeCalls;
	/**
	 * Whether the pipe's thread is in a read of a pipe that had nothing to read.
	 */
	private boolean awaitingOutput;
	private IOException failure;
	// When the steps of the read happened, as "nanoTime" counts it
	private OptionalLong heldAt = OptionalLong.empty();
	private OptionalLong lastOutputAt = OptionalLong.empty();
	private OptionalLong endAskedAt = OptionalLong.empty();
	private Optional<ReadEnd> readEnd = Optional.empty();
	/**
	 * The file in which the kernel states the state of the pipe's thread, if the system has one.
	 */
	private Optional<Path> readerStatus = Optional.empty();

	/**
	 * Creates a stream that ends once the process has exited.
	 *
	 * @param process the process that writes the output
	 * @param stream  the process's output or standard error, which this stream closes
	 * @throws NullPointerException if any argument is null
	 */
	public ProcessOutput(Process process, InputStream stream)
	{
		this(process, stream, End.AT_EXIT, System::nanoTime);
	}

	/**
	 * Creates a stream.
	 *
	 * @param process  the process that writes the output
	 * @param stream   the process's output or standard error
	 * @param end      when the stream ends by itself
	 * @param nanoTime the monotonic clock, in nanoseconds
	 * @throws NullPointerException if any argument is null
	 */
	private ProcessOutput(Process process, InputStream stream, End end, LongSupplier nanoTime)
	{
		requireThat(process, "process").isNotNull();
		requireThat(stream, "stream").isNotNull();
		requireThat(nanoTime, "nanoTime").isNotNull();
		this.process = process;
		this.pipe = stream;
		this.end = end;
		this.nanoTime = nanoTime;
		this.endsAtExit = end != End.WITH_PIPE_AFTER_EXIT;
	}

	/**
	 * Creates a stream that ends once the process has exited, or once the pipe ends while the process runs, as it does
	 * when the process closes its output.
	 * <p>
	 * Unlike the stream that the constructor creates, this one reads the pipe while it is empty. A process that left the
	 * process tree and holds the pipe can therefore still write to it once after the stream has ended.
	 *
	 * @param process the process that writes the output
	 * @param stream  the process's output or standard error, which this stream closes
	 * @return the stream
	 * @throws NullPointerException if any argument is null
	 */
	public static ProcessOutput endingWithPipe(Process process, InputStream stream)
	{
		return new ProcessOutput(process, stream, End.AT_EXIT_OR_WITH_PIPE, System::nanoTime);
	}

	/**
	 * Creates a stream that does not end when the process exits, so that it delivers what a process that the process
	 * started writes afterwards. It ends once every process has closed the pipe. A caller bounds the wait for that with
	 * {@link #endAfterAvailable()}, after which the stream reads for at most 30 more seconds.
	 * <p>
	 * Call this right after starting the process. The stream holds the pipe once this returns, and what is written after
	 * the exit of a process that exited before that is lost.
	 *
	 * @param process  the process that writes the output
	 * @param stream   the process's output or standard error, which this stream closes
	 * @param nanoTime the monotonic clock, in nanoseconds, that times the read and its end
	 * @return the stream
	 * @throws NullPointerException if any argument is null
	 */
	public static ProcessOutput outlastingExit(Process process, InputStream stream, LongSupplier nanoTime)
	{
		ProcessOutput output = new ProcessOutput(process, stream, End.WITH_PIPE_AFTER_EXIT, nanoTime);
		output.holdPipe();
		return output;
	}

	/**
	 * Starts the pipe's thread and waits until it holds the pipe.
	 */
	private void holdPipe()
	{
		lock.lock();
		try
		{
			start();
		}
		finally
		{
			lock.unlock();
		}
		try
		{
			holdsPipe.await(PIPE_LOCK_WAIT.toNanos(), TimeUnit.NANOSECONDS);
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Reads one byte. Only one thread at a time may read.
	 *
	 * @return the byte, or {@code -1} if the stream has ended
	 * @throws IOException if reading the pipe failed
	 */
	@Override
	public int read() throws IOException
	{
		byte[] single = new byte[1];
		if (read(single, 0, 1) == -1)
			return -1;
		return Byte.toUnsignedInt(single[0]);
	}

	/**
	 * Reads bytes, waiting until at least one arrived or the stream has ended. Interrupting the thread does not end the
	 * wait, just as it does not end a read of a pipe. Only one thread at a time may read.
	 */
	@Override
	public int read(byte[] target, int offset, int length) throws IOException
	{
		Objects.checkFromIndexSize(offset, length, target.length);
		if (length == 0)
			return 0;
		boolean interrupted = false;
		long seenCalls = -1;
		int stuckLooks = 0;
		lock.lock();
		try
		{
			start();
			while (!closed)
			{
				if (position < limit)
					return take(target, offset, length);
				if (ended)
				{
					IOException thrown = failure;
					failure = null;
					if (thrown != null)
						throw thrown;
					return -1;
				}
				if (usingPipe && pipeCalls == seenCalls && mustEnd())
					++stuckLooks;
				else
					stuckLooks = 0;
				if (stuckLooks >= LOOKS_BEFORE_GIVING_UP && isEndDue())
				{
					ended = true;
					gaveUp = true;
					// A thread that noted how its read ended has nothing left to deliver and closes the pipe itself
					if (readEnd.isEmpty())
					{
						recordAbandonment();
						// Closing the pipe does not end the call, but keeps the JDK from draining the pipe once it
						// returns
						closePipe(new AtomicReference<>());
					}
					return -1;
				}
				seenCalls = pipeCalls;
				try
				{
					changed.await(LONGEST_PAUSE.toNanos(), TimeUnit.NANOSECONDS);
				}
				catch (InterruptedException _)
				{
					interrupted = true;
				}
			}
			return -1;
		}
		finally
		{
			lock.unlock();
			if (interrupted)
				Thread.currentThread().interrupt();
		}
	}

	/**
	 * Returns how many bytes can be read without waiting. Any thread may call this.
	 *
	 * @return the number of bytes
	 */
	@Override
	public int available()
	{
		lock.lock();
		try
		{
			if (closed)
				return 0;
			return limit - position;
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Returns the times of the read of a stream that {@link #outlastingExit(Process, InputStream, LongSupplier)}
	 * created and that has ended.
	 *
	 * @param startedAt when the process started, as the stream's time source counts it
	 * @param exitedAt  when the caller saw the process end, as the stream's time source counts it
	 * @return the times, each counted from {@code startedAt}
	 * @throws IllegalStateException    if the stream has not ended, or ended because it was closed or could not be read
	 * @throws IllegalArgumentException if a step of the read or the process's end lies before {@code startedAt}
	 */
	public HookRead readTimes(long startedAt, long exitedAt)
	{
		lock.lock();
		try
		{
			ReadEnd last = readEnd.orElseThrow(() -> new IllegalStateException("The read has not ended"));
			return new HookRead(since(startedAt, heldAt), Duration.ofNanos(exitedAt - startedAt),
				since(startedAt, lastOutputAt), since(startedAt, endAskedAt), Duration.ofNanos(last.at() - startedAt),
				last.endedBy(), last.waitingFor(), last.readerState());
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Asks the stream to end without waiting for the process to exit or for the pipe to end. A stream ends once what the
	 * pipe holds now has been read, except one that {@link #outlastingExit(Process, InputStream, LongSupplier)}
	 * created: it keeps reading until the pipe ends or 30 seconds have passed since it was first asked to end, and then
	 * ends once what the pipe holds at that time has been read. A caller that could not stop the process, or that waited
	 * long enough, uses this to take in what was written. Any thread may call this while another reads.
	 */
	public void endAfterAvailable()
	{
		lock.lock();
		try
		{
			ending = true;
			recordEndRequest();
			changed.signalAll();
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Asks a stream that {@link #outlastingExit(Process, InputStream, LongSupplier)} created to end once the process has
	 * exited. It keeps reading until the pipe ends or 30 seconds have passed since it was first asked to end, and then
	 * ends once what the pipe holds at that time has been read. A caller that is about to stop the process uses this. Any
	 * thread may call this while another reads.
	 */
	public void endAtExit()
	{
		lock.lock();
		try
		{
			endsAtExit = true;
			recordEndRequest();
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Ends the stream at once and closes the pipe, discarding what was not read yet. Any thread may call this while
	 * another reads. It returns without closing the pipe if the pipe does not close within a second, which happens while
	 * the JDK drains it.
	 *
	 * @throws IOException if the pipe cannot be closed
	 */
	@Override
	public void close() throws IOException
	{
		lock.lock();
		try
		{
			if (closed)
				return;
			closed = true;
			changed.signalAll();
			// The pipe was asked to close by the time the stream gave up, and the call that it gave up on may hold
			// that up
			if (gaveUp)
				return;
		}
		finally
		{
			lock.unlock();
		}
		AtomicReference<IOException> closeFailure = new AtomicReference<>();
		try
		{
			closePipe(closeFailure).join(PIPE_LOCK_WAIT);
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
		}
		IOException thrown = closeFailure.get();
		if (thrown != null)
			throw thrown;
	}

	/**
	 * Returns how long after a process's start a step happened.
	 *
	 * @param startedAt when the process started
	 * @param at        when the step happened, or empty if it did not
	 * @return the time since the start, or empty if the step did not happen
	 */
	private static Optional<Duration> since(long startedAt, OptionalLong at)
	{
		if (at.isEmpty())
			return Optional.empty();
		return Optional.of(Duration.ofNanos(at.getAsLong() - startedAt));
	}

	/**
	 * Closes the pipe on a thread of its own, because the close waits for the JDK's drain of the pipe.
	 *
	 * @param closeFailure receives the failure to close the pipe
	 * @return the thread
	 */
	private Thread closePipe(AtomicReference<IOException> closeFailure)
	{
		return Thread.ofVirtual().start(() ->
		{
			try
			{
				pipe.close();
			}
			catch (IOException e)
			{
				closeFailure.set(e);
			}
		});
	}

	/**
	 * Takes bytes that the pipe's thread read. The caller holds {@link #lock}.
	 *
	 * @param target receives the bytes
	 * @param offset where in {@code target} they go
	 * @param length the most bytes to take
	 * @return the number of bytes taken
	 */
	private int take(byte[] target, int offset, int length)
	{
		int count = Math.min(length, limit - position);
		System.arraycopy(buffer, position, target, offset, count);
		position += count;
		if (position == limit)
			changed.signalAll();
		return count;
	}

	/**
	 * Indicates whether the stream has to end without the pipe ending. The caller holds {@link #lock}.
	 *
	 * @return {@code true} if it does
	 */
	private boolean mustEnd()
	{
		return ending || endsAtExit && !process.isAlive();
	}

	/**
	 * Indicates whether a stream that has to end may stop waiting for its pipe. The stream has to end, and the caller
	 * holds {@link #lock}.
	 *
	 * @return {@code true} unless the stream outlasts the exit, its read has not ended and less than 30 seconds have
	 *   passed since it was first asked to end
	 */
	private boolean isEndDue()
	{
		// A stream that outlasts the exit has to end only once it was asked to, or once its read ended, after which no
		// request is noted
		return end != End.WITH_PIPE_AFTER_EXIT || readEnd.isPresent() ||
			nanoTime.getAsLong() - endAskedAt.orElseThrow() >= WAIT_AFTER_END_ASKED.toNanos();
	}

	/**
	 * Notes when the stream was first asked to end, unless its read ended before. The caller holds {@link #lock}.
	 */
	private void recordEndRequest()
	{
		if (readEnd.isEmpty() && endAskedAt.isEmpty())
			endAskedAt = OptionalLong.of(nanoTime.getAsLong());
	}

	/**
	 * Notes that the stream ends without its thread, and what the thread was waiting for. The caller holds
	 * {@link #lock}.
	 */
	private void recordAbandonment()
	{
		HookRead.WaitingFor waitingFor;
		if (end == End.WITH_PIPE_AFTER_EXIT && heldAt.isEmpty())
			waitingFor = HookRead.WaitingFor.PIPE;
		else if (awaitingOutput)
			waitingFor = HookRead.WaitingFor.OUTPUT;
		else
			waitingFor = HookRead.WaitingFor.CALL;
		readEnd = Optional.of(new ReadEnd(nanoTime.getAsLong(), HookRead.EndedBy.ABANDONED, Optional.of(waitingFor),
			readerStatus.flatMap(ProcessOutput::stateIn)));
	}

	/**
	 * Returns the letter that the kernel gives for the state of a thread.
	 *
	 * @param status the file that states it
	 * @return the letter, or empty if it cannot be read, as after the thread ended
	 */
	private static Optional<String> stateIn(Path status)
	{
		try
		{
			// The line is "<id> (<name>) <state> ...", and the name may hold parentheses
			String line = Files.readString(status, StandardCharsets.ISO_8859_1);
			int state = line.lastIndexOf(')') + 2;
			if (state < 2 || state >= line.length())
				return Optional.empty();
			return Optional.of(line.substring(state, state + 1));
		}
		catch (IOException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Starts the pipe's thread if the stream has none. The caller holds {@link #lock}.
	 */
	private void start()
	{
		if (started || closed)
			return;
		started = true;
		// A read of an empty pipe can last as long as another process holds the pipe, which would keep one of the few
		// threads that run virtual threads
		Thread.Builder builder;
		if (end == End.AT_EXIT)
			builder = Thread.ofVirtual();
		else
			builder = Thread.ofPlatform().daemon();
		builder.name("process-output").start(this::readPipe);
	}

	/**
	 * Runs the pipe's thread.
	 */
	private void readPipe()
	{
		IOException thrown = new IOException("The read of the process's output stopped unexpectedly");
		try
		{
			if (end == End.WITH_PIPE_AFTER_EXIT)
			{
				// The JDK drains and closes the pipe at the process's exit once it gets the stream's monitor. Holding the
				// monitor keeps the pipe open for what is written after the exit. A drain that already started holds the
				// monitor, so the wait for it counts as a use of the pipe, which lets a caller give up on this thread.
				identifyReader();
				startUsingPipe();
				synchronized (pipe)
				{
					recordHold();
					holdsPipe.countDown();
					transfer();
				}
			}
			else
				transfer();
			thrown = null;
		}
		catch (IOException e)
		{
			thrown = e;
		}
		finally
		{
			publishEnd(thrown);
		}
	}

	/**
	 * Notes where the kernel states the state of the calling thread, which is the pipe's thread.
	 */
	private void identifyReader()
	{
		Optional<Path> status;
		try
		{
			// Linux links this name to the calling thread's folder; other systems have no such link
			Path thread = Files.readSymbolicLink(Path.of("/proc/thread-self"));
			status = Optional.of(Path.of("/proc").resolve(thread).resolve("stat"));
		}
		catch (IOException _)
		{
			status = Optional.empty();
		}
		lock.lock();
		try
		{
			readerStatus = status;
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Notes when the pipe's thread took hold of the pipe.
	 */
	private void recordHold()
	{
		lock.lock();
		try
		{
			heldAt = OptionalLong.of(nanoTime.getAsLong());
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Notes that the pipe's thread read the last of the output, unless the stream ended or was closed before.
	 *
	 * @param endedBy how the read ended
	 */
	private void recordEnd(HookRead.EndedBy endedBy)
	{
		lock.lock();
		try
		{
			if (!closed && !ended)
				readEnd = Optional.of(new ReadEnd(nanoTime.getAsLong(), endedBy, Optional.empty(), Optional.empty()));
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Records that the pipe's thread is about to wait for the pipe.
	 */
	private void startUsingPipe()
	{
		lock.lock();
		try
		{
			usingPipe = true;
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Records that the pipe's thread is about to read a pipe that has nothing to read.
	 */
	private void startAwaitingOutput()
	{
		lock.lock();
		try
		{
			awaitingOutput = true;
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Hands the pipe's bytes to the caller until the stream ends.
	 *
	 * @throws IOException if the pipe cannot be read or closed
	 */
	private void transfer() throws IOException
	{
		// The number of bytes that may still be read once the stream has to end, or -1 before
		int remaining = -1;
		// Only a read tells whether every process closed the pipe, so a stream that outlasts the exit reads once more
		// after those bytes
		boolean lastReadTaken = false;
		Duration pause = SHORTEST_PAUSE;
		while (awaitDemand())
		{
			// Whether the process has exited is tested before the pipe is examined, so that everything that it wrote
			// before it exited is counted
			boolean exited = !process.isAlive();
			if (remaining < 0 && isEndRequested(exited))
				remaining = pipe.available();
			int available = pipe.available();
			if (remaining >= 0)
				available = Math.min(available, remaining);

			boolean outlastedExit = end == End.WITH_PIPE_AFTER_EXIT && exited;
			boolean isLastRead = remaining == 0 && outlastedExit && !lastReadTaken;
			boolean waitsForPipe = isLastRead ||
				(remaining < 0 && (end == End.AT_EXIT_OR_WITH_PIPE || outlastedExit));

			int count = 0;
			if (available > 0)
				count = pipe.read(buffer, 0, Math.min(buffer.length, available));
			else if (waitsForPipe)
			{
				lastReadTaken = isLastRead;
				startAwaitingOutput();
				count = pipe.read(buffer, 0, buffer.length);
			}
			else if (remaining >= 0)
				count = -1;
			if (count == -1)
			{
				if (remaining < 0 || isLastRead)
					recordEnd(HookRead.EndedBy.CLOSED);
				else
					recordEnd(HookRead.EndedBy.DRAINED);
				// Closed before the caller learns of the end, so that the pipe is closed by then
				pipe.close();
				return;
			}
			if (remaining > 0)
				remaining -= count;

			handOver(count);
			if (count > 0)
				pause = SHORTEST_PAUSE;
			else
			{
				pause(pause);
				pause = pause.multipliedBy(2);
				if (pause.compareTo(LONGEST_PAUSE) > 0)
					pause = LONGEST_PAUSE;
			}
		}
	}

	/**
	 * Waits until the caller has taken the bytes that were read last.
	 *
	 * @return {@code false} if the stream ended or was closed, so that the pipe is not to be read again
	 */
	private boolean awaitDemand()
	{
		lock.lock();
		try
		{
			while (position < limit && !closed && !ended)
				changed.awaitUninterruptibly();
			usingPipe = !closed && !ended;
			return usingPipe;
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Indicates whether what the pipe holds now is all that is left to read.
	 *
	 * @param exited whether the process has exited
	 * @return {@code true} if it is
	 */
	private boolean isEndRequested(boolean exited)
	{
		lock.lock();
		try
		{
			boolean askedToEnd = ending || (endsAtExit && exited);
			return askedToEnd && isEndDue();
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Gives the caller the bytes that one look at the pipe read.
	 *
	 * @param count the number of bytes, which may be zero
	 */
	private void handOver(int count)
	{
		lock.lock();
		try
		{
			usingPipe = false;
			awaitingOutput = false;
			++pipeCalls;
			// A caller that was told that the stream ended is given nothing that arrives afterwards
			if (ended)
				return;
			position = 0;
			limit = count;
			if (count > 0)
			{
				lastOutputAt = OptionalLong.of(nanoTime.getAsLong());
				changed.signalAll();
			}
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Waits before the next look at an empty pipe, or until the stream is asked to end.
	 *
	 * @param duration the longest wait
	 */
	private void pause(Duration duration)
	{
		lock.lock();
		try
		{
			if (!closed)
				changed.await(duration.toNanos(), TimeUnit.NANOSECONDS);
		}
		catch (InterruptedException _)
		{
			// Nothing interrupts this thread; the next look follows at once
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * Tells the caller that the pipe's thread is done.
	 *
	 * @param thrown why the pipe could not be read, or {@code null} if the stream ended as it should
	 */
	private void publishEnd(IOException thrown)
	{
		lock.lock();
		try
		{
			usingPipe = false;
			// A read that fails because the stream was closed or had ended is not a failure of the stream
			if (!closed && !ended)
			{
				failure = thrown;
				ended = true;
			}
			changed.signalAll();
		}
		finally
		{
			lock.unlock();
		}
	}

	/**
	 * How and when a read ended.
	 *
	 * @param at          when, as the stream's time source counts it
	 * @param endedBy     how the read ended
	 * @param waitingFor  what the pipe's thread was waiting for, only for a read that was given up
	 * @param readerState the state of the pipe's thread, only for a read that was given up
	 */
	private record ReadEnd(long at, HookRead.EndedBy endedBy, Optional<HookRead.WaitingFor> waitingFor,
		Optional<String> readerState)
	{
	}

	/**
	 * When a stream ends by itself.
	 */
	private enum End
	{
		AT_EXIT,
		AT_EXIT_OR_WITH_PIPE,
		WITH_PIPE_AFTER_EXIT
	}
}
