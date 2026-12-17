package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

/**
 * Runs independent pieces of work side by side, at most {@link #size()} of them at once across every caller of the
 * window. A window of size one runs each piece of work on the thread that asks for it, one after another.
 * <p>
 * The pieces of work that one call to {@link #runAll(List)} receives start in the order of the list: the call prepares
 * each piece on its own thread, in that order, before the piece runs, so anything that the preparation decides, such as
 * the place of a session among the sessions of the same request, does not depend on how fast the pieces run. When a
 * piece of work fails, the call starts no further piece, waits for the pieces that run, and throws the failure of the
 * piece that comes first in the list, which is the failure that running the list one piece at a time would have thrown.
 * <p>
 * A window can be created with the failures that stop it. When a piece of work fails with such a failure, the window
 * starts no further piece of work for any caller: the pieces that run at that moment finish, and each later call to
 * {@link #run(Prepared)} or {@link #runAll(List)} that would start a piece throws a {@link WindowStoppedException}
 * whose cause is the first such failure.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class ParallelWindow
{
	private final int size;
	private final Semaphore permits;
	private final Predicate<? super IOException> halts;
	/**
	 * The first failure that stopped the window, or {@code null} while it runs work.
	 */
	private final AtomicReference<IOException> stoppedBy = new AtomicReference<>();

	/**
	 * The part of a piece of work that runs on its own thread.
	 *
	 * @param <T> the type of the result
	 */
	@FunctionalInterface
	public interface Prepared<T>
	{
		/**
		 * Runs the work.
		 *
		 * @return the result
		 * @throws IOException          if the work fails
		 * @throws InterruptedException if the operation is interrupted
		 */
		T run() throws IOException, InterruptedException;
	}

	/**
	 * A piece of work whose preparation runs on the thread that submits it.
	 *
	 * @param <T> the type of the result
	 */
	@FunctionalInterface
	public interface Work<T>
	{
		/**
		 * Prepares the work.
		 *
		 * @return the part of the work that runs on its own thread
		 * @throws IOException if the work cannot be prepared
		 */
		Prepared<T> prepare() throws IOException;
	}

	/**
	 * Creates a window.
	 *
	 * @param size the most pieces of work that run at once
	 * @throws IllegalArgumentException if {@code size} is not positive
	 */
	public ParallelWindow(int size)
	{
		this(size, _ -> false);
	}

	/**
	 * Creates a window that a failure can stop.
	 *
	 * @param size  the most pieces of work that run at once
	 * @param halts decides whether a failure of a piece of work stops the window
	 * @throws NullPointerException     if {@code halts} is null
	 * @throws IllegalArgumentException if {@code size} is not positive
	 */
	public ParallelWindow(int size, Predicate<? super IOException> halts)
	{
		requireThat(size, "size").isPositive();
		requireThat(halts, "halts").isNotNull();
		this.size = size;
		this.permits = new Semaphore(size, true);
		this.halts = halts;
	}

	/**
	 * Returns the window that runs one piece of work at a time.
	 *
	 * @return the window
	 */
	public static ParallelWindow serial()
	{
		return new ParallelWindow(1);
	}

	/**
	 * Returns the most pieces of work that run at once.
	 *
	 * @return the number
	 */
	public int size()
	{
		return size;
	}

	/**
	 * Runs one piece of work on the calling thread, once the window has room for it.
	 *
	 * @param <T>      the type of the result
	 * @param prepared the work
	 * @return the result
	 * @throws NullPointerException   if {@code prepared} is null
	 * @throws WindowStoppedException if the window stopped, in which case the work does not run
	 * @throws IOException            if the work fails
	 * @throws InterruptedException   if the operation is interrupted
	 */
	public <T> T run(Prepared<T> prepared) throws IOException, InterruptedException
	{
		requireThat(prepared, "prepared").isNotNull();
		if (size == 1)
		{
			requireRunning();
			return watched(prepared);
		}
		permits.acquire();
		try
		{
			requireRunning();
			return watched(prepared);
		}
		finally
		{
			permits.release();
		}
	}

	/**
	 * Requires the window to run work.
	 *
	 * @throws WindowStoppedException if the window stopped
	 */
	private void requireRunning() throws WindowStoppedException
	{
		IOException cause = stoppedBy.get();
		if (cause != null)
			throw new WindowStoppedException(cause);
	}

	/**
	 * Runs work, and stops the window if the work fails with a failure that stops it.
	 *
	 * @param <T>      the type of the result
	 * @param prepared the work
	 * @return the result
	 * @throws IOException          if the work fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	private <T> T watched(Prepared<T> prepared) throws IOException, InterruptedException
	{
		try
		{
			return prepared.run();
		}
		catch (IOException e)
		{
			if (halts.test(e))
				stoppedBy.compareAndSet(null, e);
			throw e;
		}
	}

	/**
	 * Runs pieces of work side by side and returns their results in the order of the work.
	 *
	 * @param <T>  the type of each result
	 * @param work the pieces of work
	 * @return the results, in the order of {@code work}
	 * @throws NullPointerException   if {@code work} is null
	 * @throws WindowStoppedException if the window stopped before every piece started and no piece that started failed
	 * @throws IOException            if a piece of work cannot be prepared or fails
	 * @throws InterruptedException   if the operation is interrupted. The pieces that run are interrupted too.
	 */
	public <T> List<T> runAll(List<Work<T>> work) throws IOException, InterruptedException
	{
		requireThat(work, "work").isNotNull();
		if (size == 1)
		{
			List<T> results = new ArrayList<>(work.size());
			for (Work<T> piece : work)
			{
				requireRunning();
				results.add(watched(piece.prepare()));
			}
			return results;
		}
		AtomicBoolean failed = new AtomicBoolean();
		List<Future<T>> started = new ArrayList<>(work.size());
		IOException notStarted = null;
		try (ExecutorService executor = Executors.newThreadPerTaskExecutor(Thread.ofPlatform().name(
			"selection-session-", 0).factory()))
		{
			try
			{
				for (Work<T> piece : work)
				{
					permits.acquire();
					if (failed.get())
					{
						permits.release();
						break;
					}
					IOException cause = stoppedBy.get();
					if (cause != null)
					{
						permits.release();
						notStarted = new WindowStoppedException(cause);
						break;
					}
					Prepared<T> prepared;
					try
					{
						prepared = piece.prepare();
					}
					catch (IOException e)
					{
						permits.release();
						notStarted = e;
						break;
					}
					catch (RuntimeException | Error e)
					{
						permits.release();
						throw e;
					}
					started.add(executor.submit(() -> runPrepared(prepared, failed)));
				}
				return results(started, notStarted);
			}
			catch (InterruptedException e)
			{
				executor.shutdownNow();
				throw e;
			}
		}
	}

	/**
	 * Runs a piece of work on a thread of its own, and frees its place in the window when it ends.
	 *
	 * @param <T>      the type of the result
	 * @param prepared the work
	 * @param failed   set when the work fails, so that the call that submitted it starts no further piece
	 * @return the result
	 * @throws IOException          if the work fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	private <T> T runPrepared(Prepared<T> prepared, AtomicBoolean failed) throws IOException, InterruptedException
	{
		try
		{
			return watched(prepared);
		}
		catch (IOException | InterruptedException | RuntimeException | Error e)
		{
			failed.set(true);
			throw e;
		}
		finally
		{
			permits.release();
		}
	}

	/**
	 * Waits for the pieces of work that started and returns their results, or throws the failure of the piece that
	 * comes first.
	 *
	 * @param <T>        the type of each result
	 * @param started    the pieces that started, in the order of the work
	 * @param notStarted why the piece that follows the started ones did not start: it could not be prepared or the
	 *                   window stopped; {@code null} if every piece started or a piece that started failed
	 * @return the results of the pieces that started, which are all the pieces when {@code notStarted} is null
	 * @throws IOException          if a piece failed, could not be prepared, or did not start because the window stopped
	 * @throws InterruptedException if the operation is interrupted
	 */
	private static <T> List<T> results(List<Future<T>> started, IOException notStarted)
		throws IOException, InterruptedException
	{
		List<T> results = new ArrayList<>(started.size());
		Throwable failure = null;
		for (Future<T> future : started)
		{
			try
			{
				T result = future.get();
				if (failure == null)
					results.add(result);
			}
			catch (ExecutionException e)
			{
				if (failure == null)
					failure = e.getCause();
			}
		}
		if (failure != null)
			throw rethrow(failure);
		if (notStarted != null)
			throw notStarted;
		return results;
	}

	/**
	 * Throws the failure of a piece of work as the exception that the piece threw.
	 *
	 * @param failure the failure
	 * @return never returns
	 * @throws IOException          if {@code failure} is an {@code IOException}
	 * @throws InterruptedException if {@code failure} is an {@code InterruptedException}
	 */
	private static RuntimeException rethrow(Throwable failure) throws IOException, InterruptedException
	{
		switch (failure)
		{
			case IOException e -> throw e;
			case InterruptedException e -> throw e;
			case RuntimeException e -> throw e;
			case Error e -> throw e;
			default -> throw new AssertionError(failure);
		}
	}
}
