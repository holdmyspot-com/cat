package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs independent checks concurrently and bounds the sessions that they run at the same time. A check holds one of
 * the runner's permits only while it runs its sessions, so a check may start checks of its own without taking a
 * permit from them.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class ConcurrentChecks
{
	private final Semaphore sessions;

	/**
	 * Creates a runner.
	 *
	 * @param ceiling the most sessions that run at a time
	 * @throws IllegalArgumentException if {@code ceiling} is not positive
	 */
	public ConcurrentChecks(int ceiling)
	{
		requireThat(ceiling, "ceiling").isPositive();
		this.sessions = new Semaphore(ceiling, true);
	}

	/**
	 * Starts a scope for one operation. A failure in the scope stops the operation's other checks from starting
	 * sessions.
	 *
	 * @return the scope
	 */
	public Scope scope()
	{
		return new Scope();
	}

	/**
	 * One check, which may start sessions through {@link Scope#session(Check)}.
	 *
	 * @param <T> the type of the check's result
	 */
	@FunctionalInterface
	public interface Check<T>
	{
		/**
		 * Runs the check.
		 *
		 * @return the check's result
		 * @throws IOException if the check cannot read or write what it needs
		 * @throws InterruptedException if the check is interrupted
		 */
		T run() throws IOException, InterruptedException;
	}

	/**
	 * The checks of one operation.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	public final class Scope
	{
		private final AtomicReference<Throwable> failure = new AtomicReference<>();

		/**
		 * Creates a scope.
		 */
		private Scope()
		{
		}

		/**
		 * Ends a check that is about to start another session of its own because another check failed.
		 *
		 * @throws IllegalStateException if another check failed first, which the scope's {@code all} reports as that
		 *   check's failure
		 */
		public void checkpoint()
		{
			if (stopped())
				throw new Stopped();
		}

		/**
		 * Indicates whether a check failed, so that no check starts a session any more.
		 *
		 * @return {@code true} if a check failed
		 */
		public boolean stopped()
		{
			return failure.get() != null;
		}

		/**
		 * Runs the checks at the same time and returns their results in the order of the checks. When a check fails,
		 * checks that have not started a session never do, the checks that run finish, and the failure that came first
		 * reaches the caller.
		 *
		 * @param <T> the type of each result
		 * @param checks the independent checks
		 * @return the results
		 * @throws NullPointerException if {@code checks} is null
		 * @throws IOException if a check failed with it
		 * @throws InterruptedException if a check or the caller was interrupted
		 */
		public <T> List<T> all(List<Check<T>> checks) throws IOException, InterruptedException
		{
			requireThat(checks, "checks").isNotNull();
			if (checks.size() == 1)
				return List.of(guarded(checks.getFirst()));
			List<T> results = new ArrayList<>();
			try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor())
			{
				List<Future<T>> futures = new ArrayList<>();
				for (Check<T> check : checks)
					futures.add(executor.submit(() -> guarded(check)));
				try
				{
					for (Future<T> future : futures)
						results.add(await(future));
				}
				catch (InterruptedException e)
				{
					failed(e);
					executor.shutdownNow();
					throw e;
				}
			}
			Throwable first = failure.get();
			if (first != null)
				throw rethrow(first);
			return results;
		}

		/**
		 * Waits for a check that ran on another thread.
		 *
		 * @param <T> the type of the result
		 * @param future the check
		 * @return the check's result, or {@code null} if the check failed or never started a session
		 * @throws InterruptedException if the caller is interrupted
		 */
		private <T> T await(Future<T> future) throws InterruptedException
		{
			try
			{
				return future.get();
			}
			catch (ExecutionException _)
			{
				// The check recorded its failure before it ended, and the caller reports the first failure
				return null;
			}
		}

		/**
		 * Runs a check and records its failure, so that no other check starts a session.
		 *
		 * @param <T> the type of the result
		 * @param check the check
		 * @return the check's result
		 * @throws IOException if the check failed with it
		 * @throws InterruptedException if the check was interrupted
		 */
		private <T> T guarded(Check<T> check) throws IOException, InterruptedException
		{
			try
			{
				return check.run();
			}
			catch (Throwable e)
			{
				failed(e);
				throw e;
			}
		}

		/**
		 * Records a failure unless another check failed first. A check that did not start because of an earlier
		 * failure is not a failure of its own.
		 *
		 * @param problem the failure
		 */
		private void failed(Throwable problem)
		{
			if (!(problem instanceof Stopped))
				failure.compareAndSet(null, problem);
		}

		/**
		 * Throws a recorded failure as the type that it had when it occurred.
		 *
		 * @param problem the failure
		 * @return never returns
		 * @throws IOException if {@code problem} is one
		 * @throws InterruptedException if {@code problem} is one
		 */
		private static RuntimeException rethrow(Throwable problem) throws IOException, InterruptedException
		{
			switch (problem)
			{
				case IOException e -> throw e;
				case InterruptedException e -> throw e;
				case RuntimeException e -> throw e;
				case Error e -> throw e;
				default -> throw new IllegalStateException(problem);
			}
		}

		/**
		 * Runs the part of a check that starts its sessions, once one of the runner's permits is free. After a failure it
		 * starts nothing.
		 *
		 * @param <T> the type of the result
		 * @param work the part
		 * @return the part's result
		 * @throws NullPointerException if {@code work} is null
		 * @throws IOException if the part failed with it
		 * @throws InterruptedException if the part or the wait for a permit was interrupted
		 * @throws IllegalStateException if another check failed first, which the scope's {@code all} reports as that
		 *   check's failure
		 */
		public <T> T session(Check<T> work) throws IOException, InterruptedException
		{
			requireThat(work, "work").isNotNull();
			sessions.acquire();
			try
			{
				checkpoint();
				return work.run();
			}
			catch (Throwable e)
			{
				// Recorded before the permit is released, so that a check that waits for it sees the failure
				failed(e);
				throw e;
			}
			finally
			{
				sessions.release();
			}
		}
	}

	/**
	 * Ends a check that did not start its session because another check failed.
	 */
	private static final class Stopped extends IllegalStateException
	{
		private static final long serialVersionUID = 1L;

		/**
		 * Creates the signal.
		 */
		Stopped()
		{
			super("Another check failed first.");
		}
	}
}
