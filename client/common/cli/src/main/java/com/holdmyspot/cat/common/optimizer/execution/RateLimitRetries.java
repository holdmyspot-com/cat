package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.random.RandomGenerator;

/**
 * Runs the sessions of evaluator selection and does not retry a session that ends rate limited.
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
	private final SelectionSessions delegate;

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
	}

	@Override
	public SessionResult run(SessionRequest request) throws IOException, InterruptedException
	{
		return delegate.run(request);
	}
}
