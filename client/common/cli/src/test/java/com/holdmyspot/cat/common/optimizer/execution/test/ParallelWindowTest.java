package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.execution.ParallelWindow;
import com.holdmyspot.cat.common.optimizer.execution.WindowStoppedException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Tests the window that runs the sessions of evaluator selection side by side.
 */
public final class ParallelWindowTest
{
	private static final int PATIENCE_MILLIS = 500;

	/**
	 * Creates the test.
	 */
	public ParallelWindowTest()
	{
	}

	/**
	 * Pieces of work run side by side, never more of them at once than the window's size, and their results come back in
	 * the order of the work.
	 *
	 * @throws IOException          if a piece of work fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void runsAtMostTheWindowAtOnce() throws IOException, InterruptedException
	{
		// Requirement: R-L40
		int size = 3;
		AtomicInteger running = new AtomicInteger();
		AtomicInteger highest = new AtomicInteger();
		// The first pieces wait until one more than the window has started: a window that holds its size lets none arrive
		CountDownLatch overflow = new CountDownLatch(size + 1);
		AtomicBoolean released = new AtomicBoolean();
		List<ParallelWindow.Work<Integer>> work = new ArrayList<>();
		for (int i = 0; i < 12; ++i)
		{
			int number = i;
			work.add(() -> () ->
			{
				highest.accumulateAndGet(running.incrementAndGet(), Math::max);
				try
				{
					if (!released.get())
					{
						overflow.countDown();
						if (!overflow.await(PATIENCE_MILLIS, TimeUnit.MILLISECONDS))
							released.set(true);
					}
					return number;
				}
				finally
				{
					running.decrementAndGet();
				}
			});
		}

		List<Integer> results = new ParallelWindow(size).runAll(work);

		requireThat(highest.get(), "highest").isEqualTo(size);
		List<Integer> expected = new ArrayList<>();
		for (int i = 0; i < work.size(); ++i)
			expected.add(i);
		requireThat(results, "results").isEqualTo(expected);
	}

	/**
	 * A window of size one runs each piece of work on the calling thread, one after another.
	 *
	 * @throws IOException          if a piece of work fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void sizeOneRunsOnTheCallingThread() throws IOException, InterruptedException
	{
		// Requirement: R-L40
		Thread caller = Thread.currentThread();
		List<Thread> threads = Collections.synchronizedList(new ArrayList<>());
		List<ParallelWindow.Work<Integer>> work = new ArrayList<>();
		for (int i = 0; i < 4; ++i)
		{
			int number = i;
			work.add(() -> () ->
			{
				threads.add(Thread.currentThread());
				return number;
			});
		}

		List<Integer> results = new ParallelWindow(1).runAll(work);

		requireThat(results, "results").isEqualTo(List.of(0, 1, 2, 3));
		requireThat(threads, "threads").isEqualTo(List.of(caller, caller, caller, caller));
	}

	/**
	 * Each piece of work is prepared on the calling thread, in the order of the work, before it runs, however fast the
	 * pieces run.
	 *
	 * @throws IOException          if a piece of work fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void preparesInOrderOnTheCallingThread() throws IOException, InterruptedException
	{
		// Requirement: R-L41
		Thread caller = Thread.currentThread();
		List<Integer> prepared = Collections.synchronizedList(new ArrayList<>());
		AtomicBoolean preparedElsewhere = new AtomicBoolean();
		List<ParallelWindow.Work<Integer>> work = new ArrayList<>();
		for (int i = 0; i < 20; ++i)
		{
			int number = i;
			work.add(() ->
			{
				if (Thread.currentThread() != caller)
					preparedElsewhere.set(true);
				prepared.add(number);
				return () -> number;
			});
		}

		new ParallelWindow(4).runAll(work);

		List<Integer> expected = new ArrayList<>();
		for (int i = 0; i < work.size(); ++i)
			expected.add(i);
		requireThat(prepared, "prepared").isEqualTo(expected);
		requireThat(preparedElsewhere.get(), "preparedElsewhere").isFalse();
	}

	/**
	 * When a piece of work fails, no further piece starts, the pieces that run finish, and the failure of the piece that
	 * comes first in the list is the one that is thrown, whichever piece failed first in time.
	 *
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void failureStopsTheBatchAndThrowsFirst() throws InterruptedException
	{
		// Requirement: R-L41
		List<Integer> started = Collections.synchronizedList(new ArrayList<>());
		CountDownLatch secondFailed = new CountDownLatch(1);
		List<ParallelWindow.Work<Integer>> work = new ArrayList<>();
		// The first piece ends only after the second piece failed, with a failure of its own that comes first in the list
		work.add(() -> () ->
		{
			started.add(0);
			if (!secondFailed.await(5, TimeUnit.SECONDS))
				throw new AssertionError("The second piece did not fail");
			throw new IOException("first");
		});
		work.add(() -> () ->
		{
			started.add(1);
			secondFailed.countDown();
			throw new IOException("second");
		});
		for (int i = 2; i < 10; ++i)
		{
			int number = i;
			work.add(() -> () ->
			{
				started.add(number);
				return number;
			});
		}

		try
		{
			new ParallelWindow(2).runAll(work);
			throw new AssertionError("A failure was not thrown");
		}
		catch (IOException e)
		{
			requireThat(e.getMessage(), "message").isEqualTo("first");
		}
		requireThat(started.stream().sorted().toList(), "started").isEqualTo(List.of(0, 1));
	}

	/**
	 * A piece of work that cannot be prepared ends the batch after the pieces that came before it, which finish.
	 *
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void preparationFailureEndsTheBatch() throws InterruptedException
	{
		// Requirement: R-L41
		AtomicInteger finished = new AtomicInteger();
		List<ParallelWindow.Work<Integer>> work = new ArrayList<>();
		for (int i = 0; i < 2; ++i)
		{
			work.add(() -> () ->
			{
				finished.incrementAndGet();
				return 0;
			});
		}
		work.add(() ->
		{
			throw new IOException("not prepared");
		});
		work.add(() -> () ->
		{
			throw new AssertionError("A piece after the failure ran");
		});

		try
		{
			new ParallelWindow(4).runAll(work);
			throw new AssertionError("A failure was not thrown");
		}
		catch (IOException e)
		{
			requireThat(e.getMessage(), "message").isEqualTo("not prepared");
		}
		requireThat(finished.get(), "finished").isEqualTo(2);
	}

	/**
	 * When the calling thread is interrupted, the pieces that run are interrupted, and the call ends with the
	 * interruption after they stopped.
	 *
	 * @throws IOException if a piece of work fails
	 */
	@Test
	public void interruptionInterruptsTheRunningPieces() throws IOException
	{
		// Requirement: R-L41
		Thread caller = Thread.currentThread();
		AtomicInteger interrupted = new AtomicInteger();
		CountDownLatch bothRunning = new CountDownLatch(2);
		List<ParallelWindow.Work<Integer>> work = new ArrayList<>();
		for (int i = 0; i < 3; ++i)
		{
			int number = i;
			work.add(() -> () ->
			{
				bothRunning.countDown();
				try
				{
					// The calling thread waits for room for the third piece, so the second piece interrupts it from here
					if (number == 1)
					{
						bothRunning.await();
						caller.interrupt();
					}
					new CountDownLatch(1).await();
				}
				catch (InterruptedException e)
				{
					interrupted.incrementAndGet();
					throw e;
				}
				return number;
			});
		}

		try
		{
			new ParallelWindow(2).runAll(work);
			throw new AssertionError("The interruption was not thrown");
		}
		catch (InterruptedException _)
		{
			// The call ended because its thread was interrupted, which cleared the interrupted status
		}
		requireThat(interrupted.get(), "interrupted").isEqualTo(2);
	}

	/**
	 * A failure that stops the window lets the work that runs at that moment finish, and starts no further piece of
	 * work for any caller: a caller whose piece ran while the failure happened gets that piece's result, and its next
	 * piece does not run.
	 *
	 * @throws IOException          if a piece of work fails
	 * @throws InterruptedException if the test is interrupted
	 * @throws ExecutionException   if the other caller fails
	 * @throws TimeoutException     if the other caller does not end
	 */
	@Test
	public void stoppingFailureLetsRunningWorkFinish()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-I206
		IOException refusal = new IOException("refused");
		ParallelWindow window = new ParallelWindow(2, refusal::equals);
		CountDownLatch running = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		AtomicBoolean laterRan = new AtomicBoolean();
		try (ExecutorService executor = Executors.newSingleThreadExecutor())
		{
			// Another caller runs one piece, which waits until the failure happened, and then asks for one more
			Future<List<String>> other = executor.submit(() ->
			{
				List<String> outcome = new ArrayList<>();
				outcome.add(window.run(() ->
				{
					running.countDown();
					if (!release.await(5, TimeUnit.SECONDS))
						throw new AssertionError("The running piece was not released");
					return "finished";
				}));
				try
				{
					window.run(() ->
					{
						laterRan.set(true);
						return "later";
					});
				}
				catch (WindowStoppedException e)
				{
					outcome.add("stopped after " + e.getCause().getMessage());
				}
				return outcome;
			});
			if (!running.await(5, TimeUnit.SECONDS))
				throw new AssertionError("The other caller's piece did not start");
			try
			{
				window.runAll(List.<ParallelWindow.Work<String>>of(() -> () ->
				{
					throw refusal;
				}));
				throw new AssertionError("The refusal was not thrown");
			}
			catch (IOException e)
			{
				requireThat(e, "failure").isEqualTo(refusal);
			}
			release.countDown();

			requireThat(other.get(5, TimeUnit.SECONDS), "outcome").isEqualTo(List.of("finished", "stopped after refused"));
			requireThat(laterRan.get(), "laterRan").isFalse();
		}
	}

	/**
	 * The sizes of window to test: one, whose work runs on the calling thread, and two.
	 *
	 * @return one row for each size
	 */
	@DataProvider
	public Object[][] sizes()
	{
		return new Object[][]
			{
				{1},
				{2}
			};
	}

	/**
	 * After a failure that stops the window, neither a single piece of work nor a list of pieces starts, and each call
	 * fails with the failure that stopped the window as its cause.
	 *
	 * @param size the window's size
	 * @throws IOException          if the window stopped, as expected
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "sizes", expectedExceptions = WindowStoppedException.class)
	public void stoppedWindowStartsNoWork(int size) throws IOException, InterruptedException
	{
		// Requirement: R-I206
		IOException refusal = new IOException("refused");
		ParallelWindow window = new ParallelWindow(size, refusal::equals);
		try
		{
			window.run(() ->
			{
				throw refusal;
			});
			throw new AssertionError("The refusal was not thrown");
		}
		catch (IOException e)
		{
			requireThat(e, "failure").isEqualTo(refusal);
		}
		try
		{
			window.run(() ->
			{
				throw new AssertionError("A piece ran after the window stopped");
			});
			throw new AssertionError("The stop was not thrown");
		}
		catch (WindowStoppedException e)
		{
			requireThat(e.getCause(), "cause").isEqualTo(refusal);
		}

		window.runAll(List.<ParallelWindow.Work<String>>of(() ->
		{
			throw new AssertionError("A piece was prepared after the window stopped");
		}));
	}

	/**
	 * A failure that does not stop the window ends only the call that ran it: the next piece of work runs.
	 *
	 * @throws IOException          if the next piece of work fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void otherFailureLeavesTheWindowOpen() throws IOException, InterruptedException
	{
		// Requirement: R-I206
		IOException refusal = new IOException("refused");
		ParallelWindow window = new ParallelWindow(2, refusal::equals);
		try
		{
			window.runAll(List.<ParallelWindow.Work<String>>of(() -> () ->
			{
				throw new IOException("own");
			}));
			throw new AssertionError("The failure was not thrown");
		}
		catch (IOException e)
		{
			requireThat(e.getMessage(), "message").isEqualTo("own");
		}

		requireThat(window.run(() -> "ran"), "result").isEqualTo("ran");
	}
}
