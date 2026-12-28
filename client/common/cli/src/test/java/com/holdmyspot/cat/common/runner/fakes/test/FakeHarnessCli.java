package com.holdmyspot.cat.common.runner.fakes.test;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Stands in for a harness child process in memory. The test plays the child: it writes the lines the child
 * prints on standard output with {@link #emit(String...)} and ends the child with {@link #exit()}. Each line the
 * runner writes to the child's standard input is recorded and passed to a test-supplied handler, and closing that
 * input ends the child. The child has no operating-system process, so {@link #pid()} fails, which makes any attempt
 * to signal it fail the test.
 * <p>
 * The child obeys every request to stop unless {@link #ignoreNormalStops()} was called.
 * <p>
 * Standard output and standard error behave as the pipe streams of a JDK {@link Process} do on Linux. A stream ends
 * only when the child closes it or exits, never because the child is silent. {@code read} and {@code available} share
 * one lock, so {@code available} does not return while another thread waits in {@code read}. Closing a stream does not
 * end a read that is waiting, and reading a closed stream fails.
 * <p>
 * Protocol lines come from caller-owned recordings: Claude Code 2.1.286 timelines under
 * {@code client/claude/cli/src/test/resources/runner/turn-boundary} and
 * {@code client/claude/cli/src/test/resources/optimizer/claude-single-turn.jsonl}, Claude Code 2.1.287 recordings
 * described in {@code client/claude/cli/src/test/resources/optimizer/tool-calls.md}, codex-cli 0.159.1's
 * {@code client/codex/cli/src/test/resources/optimizer/codex-children.jsonl}, and codex-cli 0.147.0/0.159.1+23
 * recordings described in {@code client/codex/cli/src/test/resources/optimizer/codex-tool-calls.md}, and the
 * codex-cli 0.172.0 {@code initialize} and {@code hooks/list} exchange that the Codex installer's
 * {@code AppServerProgram} describes. This class invents no protocol events
 * or interrupt responses; its handler records requests or supplies the documented responses named by its caller.
 * <p>
 * Closing input models codex-cli 0.147.0's stdio EOF shutdown: OpenAI's
 * <a href="https://github.com/openai/codex/blob/rust-v0.147.0/codex-rs/app-server-transport/src/transport/stdio.rs">
 * stdio transport</a> reports a closed connection on EOF, and
 * <a href="https://github.com/openai/codex/blob/rust-v0.147.0/codex-rs/app-server/src/lib.rs">app-server</a>
 * ends its single-client event loop. A Claude session exits on stdin EOF too, after saving its record; a test of a
 * child that does not exit on EOF uses {@link #keepRunningWhenInputCloses()}.
 * Explicit exit, output EOF, waiting, and termination model the generic JDK
 * <a href="https://docs.oracle.com/en/java/javase/27/docs/api/java.base/java/lang/Process.html">Process contract</a>:
 * output EOF and process termination are separate observations, and exit status is unavailable while alive.
 * {@link #failOutput(String)} models the I/O error that the JDK's {@code InputStream.read} reports.
 * The delayed-exit option makes waiting observable without asserting a harness-specific delay. Successful exit status
 * 0 also appears in {@code docs/changelog/1.0/captures/base-codex-live/session.json} (codex-cli 0.147.0) and
 * {@code base-claude-live/session.json} (Claude Code 2.1.220), with versions named in the captures' README.
 */
public final class FakeHarnessCli extends Process
{
	/**
	 * Chunks of the child's standard output; an empty chunk marks the end of the stream.
	 */
	private final BlockingQueue<byte[]> standardOutput = new LinkedBlockingQueue<>();
	/**
	 * The chunk that marks where reading the child's standard output fails; compared by identity.
	 */
	private final byte[] readFailure = new byte[1];
	private volatile String readFailureMessage = "";
	private final List<String> requests = new ArrayList<>();
	private final Consumer<String> requestHandler;
	private final int exitStatus;
	private final CountDownLatch exited = new CountDownLatch(1);
	/**
	 * The actions to run when the child exits, guarded by this list's monitor, which also guards the exit.
	 */
	private final List<Runnable> exitActions = new ArrayList<>();
	/**
	 * Runs in each call that reads the child's exit status.
	 */
	private volatile Runnable exitStatusAction = () ->
	{
	};
	private volatile boolean keepsRunningWhenInputCloses;
	private volatile boolean ignoresNormalStops;
	private volatile boolean stallsInput;
	private volatile boolean breaksInput;
	private volatile boolean leavesInputUnsent;
	/**
	 * Released when the first close of a standard input that holds unsent bytes fails.
	 */
	private final CountDownLatch inputCloseFailed = new CountDownLatch(1);
	/**
	 * Released when a flush of the child's standard input first waits for the child.
	 */
	private final CountDownLatch inputStalled = new CountDownLatch(1);
	private final AtomicInteger terminationRequests = new AtomicInteger();
	/**
	 * The lines that the child wrote and that can be read only once it is stopped, guarded by this list's monitor.
	 */
	private final List<String> unread = new ArrayList<>();
	/**
	 * Chunks of the child's standard error; an empty chunk marks the end of the stream.
	 */
	private final BlockingQueue<byte[]> standardError = new LinkedBlockingQueue<>();
	/**
	 * The standard error that can be read only once the child is stopped, or {@code null}, guarded by {@link #unread}.
	 */
	private byte[] unreadError;
	private volatile boolean survivesStops;
	/**
	 * The line that a process outside the child's process tree keeps writing to the child's standard output once the
	 * child has exited, or {@code null} without such a process.
	 */
	private volatile byte[] escapedLine;
	/**
	 * Fails once a child that survives stops is asked to stop, so that a wait for its exit ends without a time limit
	 * passing.
	 */
	private final CompletableFuture<Process> refusedExit = new CompletableFuture<>();
	private final OutputStream standardInput = new ChildInput();
	private volatile boolean holdsPipes;
	private volatile boolean outlastsTimedWaits;
	private volatile boolean ignoresWaitLimits;
	private volatile boolean exitsWhenAwaited;
	/**
	 * Released when a read of the child's standard output first waits for the child to write.
	 */
	private final CountDownLatch readPending = new CountDownLatch(1);
	/**
	 * Released when a read of the child's standard error first waits for the child to write.
	 */
	private final CountDownLatch errorReadPending = new CountDownLatch(1);
	private final CountDownLatch outputClosed = new CountDownLatch(1);
	private final CountDownLatch errorClosed = new CountDownLatch(1);
	private volatile boolean stallsOutputClose;
	/**
	 * Released when a close of the child's standard output first stalls.
	 */
	private final CountDownLatch closeStalled = new CountDownLatch(1);
	/**
	 * Runs once, in the next call that returns the child's standard output.
	 */
	private final AtomicReference<Runnable> outputOpenedAction = new AtomicReference<>();
	/**
	 * Runs once, in the next call that returns the child's standard error.
	 */
	private final AtomicReference<Runnable> errorOpenedAction = new AtomicReference<>();
	/**
	 * Runs once, in the next wait with a time limit, before it waits.
	 */
	private final AtomicReference<Runnable> exitAwaitedAction = new AtomicReference<>();
	private final ChildOutput outputStream = new ChildOutput(standardOutput, outputClosed);
	private final ChildOutput errorStream = new ChildOutput(standardError, errorClosed);
	/**
	 * Released when a thread that reads the child's standard output may copy what has arrived.
	 */
	private volatile CountDownLatch outputReadable = new CountDownLatch(0);
	private volatile boolean drainsForever;
	private final CountDownLatch drainStarted = new CountDownLatch(1);
	private final CountDownLatch pipesReleased = new CountDownLatch(1);
	/**
	 * Released when a caller first waits for the child's exit with a time limit.
	 */
	private final CountDownLatch exitAwaited = new CountDownLatch(1);

	/**
	 * Creates a running child.
	 *
	 * @param requestHandler receives each line, without its line terminator, that the runner writes to the child's
	 *   standard input; it may call {@link #emit(String...)} to answer
	 */
	public FakeHarnessCli(Consumer<String> requestHandler)
	{
		this(requestHandler, 0);
	}

	/**
	 * Creates a child with a caller-selected exit status, modeling the JDK process exit contract.
	 *
	 * @param requestHandler receives each input line
	 * @param exitStatus the terminal process status
	 */
	public FakeHarnessCli(Consumer<String> requestHandler, int exitStatus)
	{
		this.requestHandler = requestHandler;
		this.exitStatus = exitStatus;
	}

	/**
	 * Prints lines on the child's standard output.
	 *
	 * @param lines the lines, without line terminators
	 */
	public void emit(String... lines)
	{
		for (String line : lines)
			standardOutput.add((line + "\n").getBytes(UTF_8));
	}

	/**
	 * Models lines that the child wrote to its pipe and that the caller has not read yet: they can be read once the
	 * child is stopped through its process handle, and are lost when it is stopped through {@link #destroy()}, which
	 * closes the streams on Linux.
	 *
	 * @param lines the lines, without line terminators
	 */
	public void leaveUnread(String... lines)
	{
		synchronized (unread)
		{
			unread.addAll(List.of(lines));
		}
	}

	/**
	 * Prints text on the child's standard error.
	 *
	 * @param text the text
	 */
	public void printError(String text)
	{
		if (!text.isEmpty())
			standardError.add(text.getBytes(UTF_8));
	}

	/**
	 * Models text that the child wrote to its standard error pipe and that the caller has not read yet: the stream that
	 * {@link #getErrorStream()} returns delivers it once the child is stopped through its process handle, and loses it
	 * when the child is stopped through {@link #destroy()}.
	 *
	 * @param text the text
	 */
	public void leaveUnreadError(String text)
	{
		synchronized (unread)
		{
			unreadError = text.getBytes(UTF_8);
		}
	}

	/**
	 * Makes the child keep running however it is stopped, as a child that the operating system cannot end does. A stop
	 * through its process handle still delivers the unread lines, and a wait for its exit that uses
	 * {@link #onExit()} then fails at once.
	 */
	public void surviveStops()
	{
		survivesStops = true;
	}

	/**
	 * Models a process that left the child's process tree and keeps writing a line to the child's standard output once
	 * the child has exited, on a platform that leaves the pipe open: the output never ends, and always has more to
	 * read.
	 *
	 * @param line the line, without its line terminator
	 */
	public void keepWritingAfterExit(String line)
	{
		escapedLine = (line + "\n").getBytes(UTF_8);
	}

	/**
	 * Models a process that left the child's process tree and holds the child's standard output and standard error
	 * open without writing to them: neither ends when the child exits, and a read of either one waits until
	 * {@link #releasePipes()}. Call it before the child exits.
	 */
	public void holdPipesAfterExit()
	{
		holdsPipes = true;
	}

	/**
	 * Ends the streams that {@link #holdPipesAfterExit()} holds open, as the exit of the process that holds them does,
	 * so that no read is left waiting once a test ends.
	 */
	public void releasePipes()
	{
		standardOutput.add(new byte[0]);
		standardError.add(new byte[0]);
		pipesReleased.countDown();
	}

	/**
	 * Makes each wait with a time limit report at once that the running child has not exited, so that a test reaches a
	 * caller's time limit without letting it pass.
	 */
	public void outlastTimedWaits()
	{
		outlastsTimedWaits = true;
	}

	/**
	 * Makes each wait with a time limit last until the child exits or the waiting thread is interrupted, so that a test
	 * that stops a caller in such a wait does not depend on how soon it does so.
	 */
	public void ignoreWaitLimits()
	{
		ignoresWaitLimits = true;
	}

	/**
	 * Makes a wait with a time limit end the child and return only once a read of its standard output waits for the
	 * child to write, so that a test reaches a caller's time limit with its reader already waiting.
	 */
	public void exitWhenAwaited()
	{
		exitsWhenAwaited = true;
	}

	/**
	 * Waits until a read of the child's standard output waits for the child to write.
	 *
	 * @param limit how long to wait
	 * @return {@code true} once one does, or {@code false} if the limit passed first
	 * @throws InterruptedException if the wait is interrupted
	 */
	public boolean awaitPendingRead(Duration limit) throws InterruptedException
	{
		return readPending.await(limit.toNanos(), TimeUnit.NANOSECONDS);
	}

	/**
	 * Waits until a read of the child's standard error waits for the child to write.
	 *
	 * @param limit how long to wait
	 * @return {@code true} once one does, or {@code false} if the limit passed first
	 * @throws InterruptedException if the wait is interrupted
	 */
	public boolean awaitPendingErrorRead(Duration limit) throws InterruptedException
	{
		return errorReadPending.await(limit.toNanos(), TimeUnit.NANOSECONDS);
	}

	/**
	 * Makes a close of the child's standard output wait until {@link #releasePipes()}, as a close of a pipe does while
	 * something else holds the stream's locks.
	 */
	public void stallOutputClose()
	{
		stallsOutputClose = true;
	}

	/**
	 * Waits until a close of the child's standard output stalls.
	 *
	 * @param limit how long to wait
	 * @return {@code true} once one does, or {@code false} if the limit passed first
	 * @throws InterruptedException if the wait is interrupted
	 */
	public boolean awaitStalledClose(Duration limit) throws InterruptedException
	{
		return closeStalled.await(limit.toNanos(), TimeUnit.NANOSECONDS);
	}

	/**
	 * Waits for the caller to close the child's standard output.
	 *
	 * @param limit how long to wait
	 * @return {@code true} once it was closed, or {@code false} if the limit passed first
	 * @throws InterruptedException if the wait is interrupted
	 */
	public boolean awaitOutputClosed(Duration limit) throws InterruptedException
	{
		return outputClosed.await(limit.toNanos(), TimeUnit.NANOSECONDS);
	}

	/**
	 * Waits for the caller to close the child's standard error.
	 *
	 * @param limit how long to wait
	 * @return {@code true} once it was closed, or {@code false} if the limit passed first
	 * @throws InterruptedException if the wait is interrupted
	 */
	public boolean awaitErrorClosed(Duration limit) throws InterruptedException
	{
		return errorClosed.await(limit.toNanos(), TimeUnit.NANOSECONDS);
	}

	/**
	 * Delays every thread that reads the child's standard output before it copies what has arrived, as a thread that
	 * the operating system has not scheduled yet is delayed, until {@link #resumeReads()}. A read that is still delayed
	 * when the stream is closed fails.
	 */
	public void stallReads()
	{
		outputReadable = new CountDownLatch(1);
	}

	/**
	 * Lets the reads that {@link #stallReads()} delays go on.
	 */
	public void resumeReads()
	{
		outputReadable.countDown();
	}

	/**
	 * Models the JDK's drain of a pipe when its process exits while a process outside the process tree never stops
	 * writing to it: from the exit until {@link #releasePipes()}, {@code read}, {@code available} and {@code close} of
	 * the child's standard output do not return. The drain holds the locks that those methods take, as
	 * {@code java.lang.ProcessImpl.ProcessPipeInputStream.processExited} does in OpenJDK 27.
	 */
	public void drainForeverAfterExit()
	{
		drainsForever = true;
	}

	/**
	 * Waits until a caller waits for the child's exit with a time limit.
	 *
	 * @param limit how long to wait
	 * @return {@code true} once a caller did, or {@code false} if the limit passed first
	 * @throws InterruptedException if the wait is interrupted
	 */
	public boolean awaitExitWait(Duration limit) throws InterruptedException
	{
		return exitAwaited.await(limit.toNanos(), TimeUnit.NANOSECONDS);
	}

	/**
	 * Makes reading the child's standard output fail with an {@link IOException} that carries a message, once the
	 * caller has read the lines emitted before this call. Reads after that failure report the end of the stream. The
	 * child stays alive.
	 *
	 * @param message the failure's message
	 */
	public void failOutput(String message)
	{
		readFailureMessage = message;
		standardOutput.add(readFailure);
	}

	/**
	 * Ends the child: closes its standard output and marks it as exited with the status selected by the constructor.
	 */
	public void exit()
	{
		if (!holdsPipes)
		{
			if (escapedLine == null)
				standardOutput.add(new byte[0]);
			else
				standardOutput.add(escapedLine);
			standardError.add(new byte[0]);
		}
		if (drainsForever)
			startDrain();
		markExited();
	}

	/**
	 * Starts the drain that {@link #drainForeverAfterExit()} describes and waits until it holds the locks.
	 */
	private void startDrain()
	{
		Thread.ofVirtual().start(() -> outputStream.holdLocksUntil(drainStarted, pipesReleased));
		awaitUninterruptibly(drainStarted);
	}

	/**
	 * Waits for a latch, ignoring interrupts, whose status stays set.
	 *
	 * @param latch the latch
	 */
	private static void awaitUninterruptibly(CountDownLatch latch)
	{
		boolean interrupted = false;
		while (true)
		{
			try
			{
				latch.await();
				break;
			}
			catch (InterruptedException _)
			{
				interrupted = true;
			}
		}
		if (interrupted)
			Thread.currentThread().interrupt();
	}

	/**
	 * Runs an action when the child exits, or at once if it has. The action runs in the thread that marks the child as
	 * exited, before any call that waits for the exit returns, so it is complete when a caller that waited for the exit
	 * goes on. {@link Process#onExit()} cannot give that order, because it completes in another thread.
	 *
	 * @param action the action
	 */
	public void whenExited(Runnable action)
	{
		synchronized (exitActions)
		{
			if (exited.getCount() == 0)
				action.run();
			else
				exitActions.add(action);
		}
	}

	/**
	 * Runs an action in the thread that reads the child's exit status, before the status is returned, so that a test
	 * acts on the child once its caller has seen it exit.
	 *
	 * @param action the action
	 */
	public void whenExitStatusRead(Runnable action)
	{
		exitStatusAction = action;
	}

	/**
	 * Runs an action once in the thread that next asks for the child's standard output, before the stream is returned.
	 *
	 * @param action the action
	 */
	public void whenOutputOpened(Runnable action)
	{
		outputOpenedAction.set(action);
	}

	/**
	 * Runs an action once in the thread that next asks for the child's standard error, before the stream is returned.
	 *
	 * @param action the action
	 */
	public void whenErrorOpened(Runnable action)
	{
		errorOpenedAction.set(action);
	}

	/**
	 * Runs an action once in the thread that next waits for the child's exit with a time limit, before it waits.
	 *
	 * @param action the action
	 */
	public void whenExitAwaited(Runnable action)
	{
		exitAwaitedAction.set(action);
	}

	/**
	 * Marks the child as exited, which runs the actions that {@link #whenExited(Runnable)} registered and then
	 * releases the callers that wait for the exit. Does nothing if the child has exited.
	 */
	private void markExited()
	{
		synchronized (exitActions)
		{
			if (exited.getCount() == 0)
				return;
			for (Runnable action : exitActions)
				action.run();
			exitActions.clear();
			exited.countDown();
		}
	}

	/**
	 * Makes the child keep running when its standard input closes, as a child that has not finished its cleanup does.
	 * The child then ends only through {@link #exit()} or termination.
	 */
	public void keepRunningWhenInputCloses()
	{
		keepsRunningWhenInputCloses = true;
	}

	/**
	 * Makes the child keep running when it is asked to stop through {@link #destroy()} or its process handle's
	 * {@code destroy()}, as a child that ignores {@code SIGTERM} does. A forced stop still ends it.
	 */
	public void ignoreNormalStops()
	{
		ignoresNormalStops = true;
	}

	/**
	 * Makes the child stop reading its standard input: from now on, a flush of it waits until the child ends and then
	 * fails, as a write to a full pipe does.
	 */
	public void stallInput()
	{
		stallsInput = true;
	}

	/**
	 * Breaks the child's standard input while the child keeps running, as a child that closes its end of the pipe does:
	 * from now on, a flush of it fails, so bytes written to it stay unsent, and closing it does not end the child.
	 */
	public void breakInput()
	{
		breaksInput = true;
	}

	/**
	 * Makes the standard input of a child that exited without reading it hold unsent bytes: the first close of it fails,
	 * as the close that flushes those bytes does, and later closes do nothing. The JDK replaces the pipe of an exited
	 * child with a stream whose writes fail with {@code Stream closed}, and {@code FilterOutputStream} flushes only on
	 * its first close. A write to the input waits for that first close, so that the thread that writes cannot close the
	 * stream before the code under test does.
	 */
	public void leaveInputUnsent()
	{
		leavesInputUnsent = true;
	}

	/**
	 * Waits until a flush of the child's standard input waits for the child.
	 *
	 * @param limit how long to wait
	 * @return {@code true} once one does, or {@code false} if the limit passed first
	 * @throws InterruptedException if the wait is interrupted
	 */
	public boolean awaitStalledInput(Duration limit) throws InterruptedException
	{
		return inputStalled.await(limit.toNanos(), TimeUnit.NANOSECONDS);
	}

	/**
	 * Returns how many times the runner asked the child to terminate, through {@link #destroy()} or its process handle.
	 * Closing the child's standard input is not a termination request.
	 *
	 * @return the number of termination requests
	 */
	public int terminationRequests()
	{
		return terminationRequests.get();
	}

	/**
	 * Closes the child's stdout without ending the child. The caller must use {@link #exit()} or termination to end it.
	 */
	public void closeOutput()
	{
		standardOutput.add(new byte[0]);
	}

	/**
	 * Closes the child's stderr without ending the child. The caller must use {@link #exit()} or termination to end it.
	 */
	public void closeError()
	{
		standardError.add(new byte[0]);
	}

	/**
	 * Returns the lines the runner has written to the child's standard input.
	 *
	 * @return a snapshot of the request lines in write order
	 */
	public List<String> requests()
	{
		synchronized (requests)
		{
			return List.copyOf(requests);
		}
	}

	@Override
	public OutputStream getOutputStream()
	{
		return standardInput;
	}

	@Override
	public InputStream getInputStream()
	{
		runOnce(outputOpenedAction);
		return outputStream;
	}

	@Override
	public InputStream getErrorStream()
	{
		runOnce(errorOpenedAction);
		return errorStream;
	}

	@Override
	public int waitFor() throws InterruptedException
	{
		exited.await();
		return exitStatus;
	}

	@Override
	public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException
	{
		exitAwaited.countDown();
		runOnce(exitAwaitedAction);
		if (exitsWhenAwaited)
		{
			exit();
			readPending.await();
			return true;
		}
		if (ignoresWaitLimits)
		{
			exited.await();
			return true;
		}
		if (outlastsTimedWaits)
			return exited.getCount() == 0;
		return exited.await(timeout, unit);
	}

	@Override
	public int exitValue()
	{
		if (exited.getCount() != 0)
			throw new IllegalThreadStateException("The child has not exited");
		exitStatusAction.run();
		return exitStatus;
	}

	@Override
	public boolean isAlive()
	{
		return exited.getCount() != 0;
	}

	@Override
	public CompletableFuture<Process> onExit()
	{
		if (survivesStops)
			return refusedExit.copy();
		return super.onExit();
	}

	@Override
	public void destroy()
	{
		discardUnread();
		stop(false);
	}

	@Override
	public Process destroyForcibly()
	{
		discardUnread();
		stop(true);
		return this;
	}

	/**
	 * Runs an action that waits to be run once.
	 *
	 * @param action holds the action, or {@code null} without one
	 */
	private static void runOnce(AtomicReference<Runnable> action)
	{
		Runnable waiting = action.getAndSet(null);
		if (waiting != null)
			waiting.run();
	}

	/**
	 * Loses the lines that the child wrote and the runner has not read, as closing the streams does.
	 */
	private void discardUnread()
	{
		synchronized (unread)
		{
			unread.clear();
			unreadError = null;
		}
	}

	/**
	 * Ends the child on a request to terminate, delivering the lines that {@link #leaveUnread(String...)} holds.
	 *
	 * @param forced whether the stop is forced, which a child cannot ignore
	 */
	private void stop(boolean forced)
	{
		synchronized (unread)
		{
			emit(unread.toArray(String[]::new));
			unread.clear();
			if (unreadError != null)
				standardError.add(unreadError);
			unreadError = null;
		}
		terminationRequests.incrementAndGet();
		if (survivesStops)
			refusedExit.completeExceptionally(new IllegalStateException("The child survives its stop"));
		else if (isAlive() && (forced || !ignoresNormalStops))
			exit();
	}

	@Override
	public ProcessHandle toHandle()
	{
		return new Handle();
	}

	/**
	 * The child's standard input as the runner sees it: each complete line is recorded and passed to the handler.
	 * Closing it models the documented Codex stdio EOF shutdown described on this class.
	 */
	private final class ChildInput extends OutputStream
	{
		private final ByteArrayOutputStream pending = new ByteArrayOutputStream();

		@Override
		public void close() throws IOException
		{
			if (leavesInputUnsent && inputCloseFailed.getCount() > 0)
			{
				inputCloseFailed.countDown();
				throw new IOException("Stream closed");
			}
			if (!keepsRunningWhenInputCloses && !breaksInput && isAlive())
				exit();
		}

		@Override
		public void flush() throws IOException
		{
			if (breaksInput)
				throw new IOException("Broken pipe");
			if (!stallsInput)
				return;
			inputStalled.countDown();
			awaitUninterruptibly(exited);
			throw new IOException("Broken pipe");
		}

		@Override
		public void write(int value)
		{
			if (leavesInputUnsent)
			{
				awaitUninterruptibly(inputCloseFailed);
				return;
			}
			if (value != '\n')
			{
				pending.write(value);
				return;
			}
			String line = pending.toString(UTF_8);
			pending.reset();
			synchronized (requests)
			{
				requests.add(line);
			}
			requestHandler.accept(line);
		}
	}

	/**
	 * The child's standard output or standard error as the runner reads it: blocks until the child writes, closes the
	 * stream or exits.
	 * <p>
	 * Interrupting the reading thread does not end the wait, just as {@code Thread.interrupt} does not unblock a read
	 * of a real child's pipe; the thread's interrupt status stays set.
	 */
	private final class ChildOutput extends InputStream
	{
		private final BlockingQueue<byte[]> chunks;
		private final CountDownLatch closed;
		/**
		 * Held while the stream is closed, and by a drain.
		 */
		private final Object closeLock = new Object();
		private byte[] current = new byte[0];
		private int position;
		private boolean ended;

		/**
		 * Creates a stream.
		 *
		 * @param chunks the chunks that the stream delivers
		 * @param closed released when the caller closes the stream
		 */
		private ChildOutput(BlockingQueue<byte[]> chunks, CountDownLatch closed)
		{
			this.chunks = chunks;
			this.closed = closed;
		}

		@Override
		public void close()
		{
			if (stallsOutputClose && chunks == standardOutput)
			{
				closeStalled.countDown();
				awaitUninterruptibly(pipesReleased);
			}
			synchronized (closeLock)
			{
				closed.countDown();
			}
		}

		/**
		 * Holds the stream's locks, as the JDK's drain at process exit does.
		 *
		 * @param started released once the locks are held
		 * @param release ends the drain
		 */
		private void holdLocksUntil(CountDownLatch started, CountDownLatch release)
		{
			synchronized (this)
			{
				synchronized (closeLock)
				{
					started.countDown();
					awaitUninterruptibly(release);
				}
			}
		}

		/**
		 * Fails if the stream was closed.
		 *
		 * @throws IOException if it was
		 */
		private void requireOpen() throws IOException
		{
			if (closed.getCount() == 0)
				throw new IOException("Stream closed");
		}

		/**
		 * Returns how many bytes can be read without blocking, as a pipe reports them. A pending read failure counts as
		 * one byte, so that a caller reads it.
		 */
		@Override
		public int available() throws IOException
		{
			synchronized (this)
			{
				requireOpen();
				if (ended)
					return 0;
				int count = current.length - position;
				for (byte[] chunk : chunks)
					count += chunk.length;
				if (count == 0 && chunks == standardOutput && escapedLine != null && !isAlive())
					return escapedLine.length;
				return count;
			}
		}

		@Override
		public int read() throws IOException
		{
			byte[] single = new byte[1];
			if (read(single, 0, 1) == -1)
				return -1;
			return single[0] & 0xFF;
		}

		@Override
		public int read(byte[] buffer, int offset, int length) throws IOException
		{
			synchronized (this)
			{
				requireOpen();
				if (length == 0)
					return 0;
				while (!ended && position == current.length)
				{
					if (chunks == standardOutput && escapedLine != null && !isAlive() && chunks.isEmpty())
						current = escapedLine;
					else
						current = takeChunk();
					position = 0;
					if (current == readFailure)
					{
						current = new byte[0];
						ended = true;
						throw new IOException(readFailureMessage);
					}
					if (current.length == 0)
						ended = true;
				}
				if (chunks == standardOutput)
					awaitUninterruptibly(outputReadable);
				requireOpen();
				if (ended)
					return -1;
				int count = Math.min(length, current.length - position);
				System.arraycopy(current, position, buffer, offset, count);
				position += count;
				return count;
			}
		}

		/**
		 * Waits for the next chunk of the child's standard output, ignoring interrupts of the reading thread until the
		 * chunk arrives.
		 *
		 * @return the chunk
		 */
		private byte[] takeChunk()
		{
			boolean interrupted = false;
			try
			{
				if (chunks == standardOutput && chunks.isEmpty())
					readPending.countDown();
				if (chunks == standardError && chunks.isEmpty())
					errorReadPending.countDown();
				while (true)
				{
					try
					{
						return chunks.take();
					}
					catch (InterruptedException _)
					{
						interrupted = true;
					}
				}
			}
			finally
			{
				if (interrupted)
					Thread.currentThread().interrupt();
			}
		}
	}

	/**
	 * The child's process handle. The child has no descendants and no operating-system identity.
	 */
	private final class Handle implements ProcessHandle
	{
		@Override
		public long pid()
		{
			throw new UnsupportedOperationException("The in-memory child has no operating-system process");
		}

		@Override
		public Optional<ProcessHandle> parent()
		{
			return Optional.empty();
		}

		@Override
		public Stream<ProcessHandle> children()
		{
			return Stream.empty();
		}

		@Override
		public Stream<ProcessHandle> descendants()
		{
			return Stream.empty();
		}

		@Override
		public Info info()
		{
			throw new UnsupportedOperationException("The in-memory child has no operating-system process");
		}

		@Override
		public CompletableFuture<ProcessHandle> onExit()
		{
			throw new UnsupportedOperationException("The in-memory child has no operating-system process");
		}

		@Override
		public boolean supportsNormalTermination()
		{
			return true;
		}

		@Override
		public boolean destroy()
		{
			stop(false);
			return true;
		}

		@Override
		public boolean destroyForcibly()
		{
			stop(true);
			return true;
		}

		@Override
		public boolean isAlive()
		{
			return FakeHarnessCli.this.isAlive();
		}

		@Override
		public int compareTo(ProcessHandle other)
		{
			return Integer.compare(hashCode(), other.hashCode());
		}

		@Override
		public boolean equals(Object other)
		{
			return this == other;
		}

		@Override
		public int hashCode()
		{
			return System.identityHashCode(this);
		}
	}
}
