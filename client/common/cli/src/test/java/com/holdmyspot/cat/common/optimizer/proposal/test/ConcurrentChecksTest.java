package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.proposal.ConcurrentChecks;
import com.holdmyspot.cat.common.optimizer.proposal.ConcurrentChecks.Check;
import com.holdmyspot.cat.common.optimizer.proposal.ConcurrentChecks.Scope;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import org.testng.annotations.Test;

/**
 * Tests the concurrent run of independent checks with sessions that a fake records.
 */
public final class ConcurrentChecksTest
{
	private static final int CEILING = 3;

	/**
	 * Creates the test.
	 */
	public ConcurrentChecksTest()
	{
	}

	/**
	 * Records how many sessions run at the same time.
	 */
	private static final class Sessions
	{
		private final AtomicInteger running = new AtomicInteger();
		private final AtomicInteger peak = new AtomicInteger();
		private final AtomicInteger started = new AtomicInteger();

		/**
		 * Runs a fake session that overlaps with the others.
		 *
		 * @param result what the session returns
		 * @return {@code result}
		 * @throws InterruptedException if the session is interrupted
		 */
		int run(int result) throws InterruptedException
		{
			started.incrementAndGet();
			int now = running.incrementAndGet();
			peak.accumulateAndGet(now, Math::max);
			try
			{
				LockSupport.parkNanos(15_000_000L);
			}
			finally
			{
				running.decrementAndGet();
			}
			return result;
		}
	}

	/**
	 * Runs independent checks up to the ceiling at a time, and returns the results that a serial run returns, in the
	 * same order.
	 *
	 * @throws IOException if a check fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void runsSessionsConcurrentlyUpToTheCeiling() throws IOException, InterruptedException
	{
		// Requirement: R-L39
		Sessions concurrent = new Sessions();
		Sessions serial = new Sessions();

		List<Integer> results = checks(new ConcurrentChecks(CEILING).scope(), concurrent, 10);
		List<Integer> expected = checks(new ConcurrentChecks(1).scope(), serial, 10);

		requireThat(results, "results").isEqualTo(expected).isEqualTo(List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9));
		requireThat(concurrent.peak.get(), "peak").isGreaterThan(1).isLessThanOrEqualTo(CEILING);
		requireThat(serial.peak.get(), "serialPeak").isEqualTo(1);
		requireThat(concurrent.started.get(), "started").isEqualTo(10);
	}

	/**
	 * Shares the ceiling between checks that start checks of their own.
	 *
	 * @throws IOException if a check fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void sharesTheCeilingAcrossNestedChecks() throws IOException, InterruptedException
	{
		// Requirement: R-L39
		Sessions sessions = new Sessions();
		Scope scope = new ConcurrentChecks(CEILING).scope();
		List<Check<List<Integer>>> outer = new ArrayList<>();
		for (int test = 0; test < 4; ++test)
		{
			int first = test * 10;
			outer.add(() -> checks(scope, sessions, 5).stream().map(i -> first + i).toList());
		}

		List<List<Integer>> results = scope.all(outer);

		for (int test = 0; test < 4; ++test)
		{
			int first = test * 10;
			requireThat(results.get(test), "results[" + test + "]").
				isEqualTo(List.of(first, first + 1, first + 2, first + 3, first + 4));
		}
		requireThat(sessions.peak.get(), "peak").isGreaterThan(1).isLessThanOrEqualTo(CEILING);
		requireThat(sessions.started.get(), "started").isEqualTo(20);
	}

	/**
	 * Starts no session after a check fails, and reports the failure.
	 *
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void startsNoSessionAfterAFailure() throws InterruptedException
	{
		// Requirement: R-L39
		Sessions sessions = new Sessions();
		Scope scope = new ConcurrentChecks(CEILING).scope();
		IOException failure = new IOException("The first check failed.");
		List<Check<Integer>> checks = new ArrayList<>();
		checks.add(() -> scope.session(() ->
		{
			sessions.started.incrementAndGet();
			throw failure;
		}));
		for (int i = 1; i < 6; ++i)
		{
			int result = i;
			checks.add(() ->
			{
				// Reaches its session only after the failure
				while (!scope.stopped())
					Thread.yield();
				return scope.session(() -> sessions.run(result));
			});
		}

		try
		{
			scope.all(checks);
			throw new AssertionError("A failure must reach the caller");
		}
		catch (IOException e)
		{
			requireThat(e, "thrown").isReferenceEqualTo(failure, "failure");
		}
		requireThat(sessions.started.get(), "started").isEqualTo(1);
	}

	/**
	 * Starts no session of a check that was waiting for the one permit when the check that held it failed. The failure
	 * is recorded before the permit is released, so the waiting check never sees a permit with no failure.
	 *
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void startsNoWaitingSessionAfterAFailure() throws InterruptedException
	{
		// Requirement: R-L39
		for (int round = 0; round < 300; ++round)
		{
			AtomicInteger started = new AtomicInteger();
			Scope scope = new ConcurrentChecks(1).scope();
			List<Check<Integer>> checks = new ArrayList<>();
			for (int i = 0; i < 4; ++i)
			{
				checks.add(() -> scope.session(() ->
				{
					started.incrementAndGet();
					throw new IOException("A check failed.");
				}));
			}
			try
			{
				scope.all(checks);
				throw new AssertionError("A failure must reach the caller");
			}
			catch (IOException _)
			{
				// Expected
			}
			requireThat(started.get(), "started").isEqualTo(1);
		}
	}

	/**
	 * Ends a check that asks to continue after another check failed.
	 *
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void endsAContinuingCheckAfterAFailure() throws InterruptedException
	{
		// Requirement: R-L39
		Scope scope = new ConcurrentChecks(CEILING).scope();
		IOException failure = new IOException("The first check failed.");
		List<Check<Integer>> checks = List.of(() ->
		{
			throw failure;
		}, () ->
		{
			while (!scope.stopped())
				Thread.yield();
			scope.checkpoint();
			return 1;
		});

		try
		{
			scope.all(checks);
			throw new AssertionError("A failure must reach the caller");
		}
		catch (IOException e)
		{
			requireThat(e, "thrown").isReferenceEqualTo(failure, "failure");
		}
	}

	/**
	 * Runs one session for each of the given indexes.
	 *
	 * @param scope the scope that bounds the sessions
	 * @param sessions the fake sessions
	 * @param count the number of checks
	 * @return the checks' results
	 * @throws IOException if a check fails
	 * @throws InterruptedException if the test is interrupted
	 */
	private static List<Integer> checks(Scope scope, Sessions sessions, int count)
		throws IOException, InterruptedException
	{
		List<Check<Integer>> checks = new ArrayList<>();
		for (int i = 0; i < count; ++i)
		{
			int result = i;
			checks.add(() -> scope.session(() -> sessions.run(result)));
		}
		return scope.all(checks);
	}
}
