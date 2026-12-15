package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.RateLimitRetries;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.runner.HarnessCapacity.Hold;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.random.RandomGenerator;

/**
 * Tests that a session of evaluator selection that ends rate limited is retried after a bounded, jittered backoff.
 */
public final class RateLimitRetriesTest
{
	private static final Instant START = Instant.parse("2026-12-15T02:00:00Z");
	private static final Duration POLL = Duration.ofSeconds(1);
	private static final TrialProfile PROFILE = new TrialProfile("author-model", "high");

	/**
	 * A session that ends rate limited runs again once the provider's hold has ended, and the waiting moves the
	 * clock without blocking the thread.
	 */
	@Test
	public void retriesAfterTheHoldEnds() throws IOException, InterruptedException
	{
		// Requirement: R-I191
		Rig rig = new Rig(new Random(7), () ->
		{
		});
		Instant holdEnds = START.plus(Duration.ofMinutes(2));
		rig.script(limited(holdEnds), completed());
		SessionResult result = rig.retries().run(request());
		requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
		requireThat(rig.attempts.size(), "attempts").isEqualTo(2);
		requireThat(rig.attempts.getLast().isBefore(holdEnds), "retriedBeforeHoldEnded").isFalse();
		// The waiting stays within the hold plus the longest jitter
		requireThat(Duration.between(START, rig.attempts.getLast()), "waited").
			isLessThanOrEqualTo(Duration.ofMinutes(2).plus(Duration.ofSeconds(30)).plus(POLL));
	}

	/**
	 * A hold that has already ended still waits for a backoff, so that a provider that keeps refusing is not
	 * asked again at once.
	 */
	@Test
	public void waitsAtLeastTheBackoff() throws IOException, InterruptedException
	{
		// Requirement: R-I191
		Rig rig = new Rig(new Random(7), () ->
		{
		});
		rig.script(limited(START.minusSeconds(5)), completed());
		rig.retries().run(request());
		requireThat(Duration.between(START, rig.attempts.getLast()), "waited").
			isGreaterThanOrEqualTo(RateLimitRetries.FIRST_BACKOFF);
	}

	/**
	 * The waiting between attempts differs from one session to the next, so that sessions that were limited together
	 * do not all start again at the same moment.
	 */
	@Test
	public void jitterSpreadsTheRetries() throws IOException, InterruptedException
	{
		// Requirement: R-I191
		List<Duration> waits = new ArrayList<>();
		for (long seed = 1; seed <= 5; ++seed)
		{
			Rig rig = new Rig(new Random(seed), () ->
			{
			});
			rig.script(limited(START.minusSeconds(5)), completed());
			rig.retries().run(request());
			Duration waited = Duration.between(START, rig.attempts.getLast());
			requireThat(waited, "waited").isLessThanOrEqualTo(
				RateLimitRetries.FIRST_BACKOFF.plus(RateLimitRetries.FIRST_BACKOFF.dividedBy(4)).plus(POLL));
			waits.add(waited);
		}
		requireThat(waits.stream().distinct().count() > 1, "waitsDiffer").isTrue();
	}

	/**
	 * A session that stays rate limited is retried a bounded number of times, and then its last result is returned so
	 * that the caller reports it, with a backoff that doubles up to a limit.
	 */
	@Test
	public void givesUpAfterTheRetries() throws IOException, InterruptedException
	{
		// Requirement: R-I191
		Rig rig = new Rig(new Random(7), () ->
		{
		});
		SessionResult limited = limited(START);
		rig.script(limited);
		SessionResult result = rig.retries().run(request());
		requireThat(result, "result").isInstanceOf(SessionResult.RateLimited.class);
		requireThat(rig.attempts.size(), "attempts").isEqualTo(RateLimitRetries.MAX_RETRIES + 1);
		for (int i = 2; i < rig.attempts.size(); ++i)
		{
			Duration earlier = Duration.between(rig.attempts.get(i - 2), rig.attempts.get(i - 1));
			Duration later = Duration.between(rig.attempts.get(i - 1), rig.attempts.get(i));
			requireThat(later, "later").isGreaterThan(earlier);
		}
	}

	/**
	 * A result that is not rate limited is returned at once, and the waiting is never used.
	 */
	@Test
	public void otherResultsPassThrough() throws IOException, InterruptedException
	{
		// Requirement: R-I191
		Rig rig = new Rig(new Random(7), () ->
		{
		});
		SessionResult failed = new SessionResult.Failed("it broke", List.of());
		rig.script(failed);
		SessionResult result = rig.retries().run(request());
		requireThat(result == failed, "returnedUnchanged").isTrue();
		requireThat(rig.attempts.size(), "attempts").isEqualTo(1);
		requireThat(rig.pauses, "pauses").isEqualTo(0);
	}

	/**
	 * A request to stop that arrives while the retry waits ends the wait, instead of holding the thread until the
	 * provider's hold ends.
	 */
	@Test
	public void stopRequestEndsTheWait()
	{
		// Requirement: R-I191
		Rig[] holder = new Rig[1];
		Rig rig = new Rig(new Random(7), () ->
		{
			if (holder[0].pauses >= 3)
				throw new IOException("The background driver was asked to stop.");
		});
		holder[0] = rig;
		rig.script(limited(START.plus(Duration.ofMinutes(20))), completed());
		IOException e = expectThrows(IOException.class, () -> rig.retries().run(request()));
		requireThat(e.getMessage(), "message").contains("asked to stop");
		requireThat(rig.attempts.size(), "attempts").isEqualTo(1);
		requireThat(rig.pauses, "pauses").isEqualTo(3);
	}

	/**
	 * Returns a request of the contract author.
	 *
	 * @return the request
	 */
	private static SessionRequest request()
	{
		return new SessionRequest(SessionRole.EVALUATOR_TRIALS_AUTHOR, Part.DEVELOPMENT, Path.of("author"),
			List.of("Write the trials."), List.of(), Duration.ofMinutes(5), PROFILE);
	}

	/**
	 * Returns a rate-limited result.
	 *
	 * @param holdEnds when the provider's hold ends
	 * @return the result
	 */
	private static SessionResult limited(Instant holdEnds)
	{
		return new SessionResult.RateLimited(new Hold(holdEnds, 0), List.of());
	}

	/**
	 * Returns a completed session.
	 *
	 * @return the result
	 */
	private static SessionResult completed()
	{
		Path none = Path.of("none");
		return new SessionResult.Completed(none, List.of(List.of("done")), none, none, "model", null, null, List.of(),
			"none", List.of());
	}

	/**
	 * A scripted session runner, a clock that only the waiting moves, and the retries under test.
	 */
	private static final class Rig
	{
		private final ManualClock clock = new ManualClock(START);
		private final List<Instant> attempts = new ArrayList<>();
		private final List<SessionResult> script = new ArrayList<>();
		private final RandomGenerator random;
		private final RateLimitRetries.Interruption interruption;
		private int pauses;

		/**
		 * Creates a rig.
		 *
		 * @param random the source of jitter
		 * @param interruption the check that runs while the retries wait
		 */
		private Rig(RandomGenerator random, RateLimitRetries.Interruption interruption)
		{
			this.random = random;
			this.interruption = interruption;
		}

		/**
		 * Sets the results that the sessions return in order; the last result repeats.
		 *
		 * @param results the results
		 */
		private void script(SessionResult... results)
		{
			script.clear();
			script.addAll(List.of(results));
		}

		/**
		 * Returns the retries under test.
		 *
		 * @return the retries
		 */
		private RateLimitRetries retries()
		{
			SelectionSessions delegate = _ ->
			{
				attempts.add(clock.instant());
				int index = Math.min(attempts.size(), script.size()) - 1;
				return script.get(index);
			};
			Waiting waiting = interval ->
			{
				requireThat(interval, "interval").isEqualTo(POLL);
				return () ->
				{
					++pauses;
					clock.advance(interval);
				};
			};
			return new RateLimitRetries(delegate, clock, waiting, POLL, random, interruption);
		}
	}
}
