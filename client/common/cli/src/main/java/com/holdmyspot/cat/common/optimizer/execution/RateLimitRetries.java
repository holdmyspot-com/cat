package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.random.RandomGenerator;

/**
 * Runs the sessions of evaluator selection and runs a session again when it ends rate limited.
 * <p>
 * A retry waits until the provider's hold ends and at least a backoff that doubles with each retry, up to
 * {@link #LONGEST_BACKOFF}, plus a random jitter of up to a quarter of that wait, so that sessions that were limited
 * together do not start again together. After {@link #MAX_RETRIES} retries the last rate-limited result is returned,
 * so that the caller reports it. The wait is made of short pauses, and the interruption is checked before each, so that
 * a request to stop does not wait for the hold to end.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if its collaborators are.
 */
public final class RateLimitRetries implements SelectionSessions
{
	/**
	 * The most times that a rate-limited session is run again.
	 */
	public static final int MAX_RETRIES = 4;
	/**
	 * The shortest wait before the first retry.
	 */
	public static final Duration FIRST_BACKOFF = Duration.ofSeconds(30);
	/**
	 * The longest backoff of a retry, which the doubling does not exceed.
	 */
	public static final Duration LONGEST_BACKOFF = Duration.ofMinutes(30);
	private static final int JITTER_DIVISOR = 4;
	private final SelectionSessions delegate;
	private final Clock clock;
	private final Pause poll;
	private final RandomGenerator random;
	private final Interruption interruption;

	/**
	 * Checks, while the retries wait, whether the caller was asked to stop.
	 */
	@FunctionalInterface
	public interface Interruption
	{
		/**
		 * Checks whether the caller was asked to stop.
		 *
		 * @throws IOException if the caller was asked to stop
		 */
		void check() throws IOException;
	}

	/**
	 * Creates the retries.
	 *
	 * @param delegate the sessions to run
	 * @param clock the clock that the provider's hold is measured on
	 * @param waiting the waiting that the retries pause with
	 * @param pollInterval how long each pause lasts, and so how often the interruption is checked
	 * @param random the source of jitter
	 * @param interruption the check that runs while the retries wait
	 * @throws NullPointerException if any argument is null
	 */
	public RateLimitRetries(SelectionSessions delegate, Clock clock, Waiting waiting, Duration pollInterval,
		RandomGenerator random, Interruption interruption)
	{
		requireThat(delegate, "delegate").isNotNull();
		requireThat(clock, "clock").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		requireThat(pollInterval, "pollInterval").isNotNull();
		requireThat(random, "random").isNotNull();
		requireThat(interruption, "interruption").isNotNull();
		this.delegate = delegate;
		this.clock = clock;
		poll = waiting.every(pollInterval);
		this.random = random;
		this.interruption = interruption;
	}

	@Override
	public SessionResult run(SessionRequest request) throws IOException, InterruptedException
	{
		SessionResult result = delegate.run(request);
		for (int retry = 1; retry <= MAX_RETRIES; ++retry)
		{
			if (!(result instanceof SessionResult.RateLimited limited))
				return result;
			waitFor(limited, retry);
			result = delegate.run(request);
		}
		return result;
	}

	/**
	 * Waits before a retry.
	 *
	 * @param limited the rate-limited result
	 * @param retry the number of the retry that follows, starting at 1
	 * @throws IOException if the interruption reports a request to stop, or the wait is cut short
	 */
	private void waitFor(SessionResult.RateLimited limited, int retry) throws IOException
	{
		Instant now = clock.instant();
		Duration backoff = FIRST_BACKOFF.multipliedBy(1L << (retry - 1));
		if (backoff.compareTo(LONGEST_BACKOFF) > 0)
			backoff = LONGEST_BACKOFF;
		Duration remaining = Duration.between(now, limited.hold().endsAt());
		Duration wait = backoff;
		if (remaining.compareTo(wait) > 0)
			wait = remaining;
		long jitterMillis = random.nextLong(wait.toMillis() / JITTER_DIVISOR + 1);
		Instant end = now.plus(wait).plusMillis(jitterMillis);
		while (clock.instant().isBefore(end))
		{
			interruption.check();
			poll.pause();
		}
	}
}
