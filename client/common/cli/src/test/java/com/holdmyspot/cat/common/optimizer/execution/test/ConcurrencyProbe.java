package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runs sessions through other sessions and measures how many of them run at once. The first sessions of one role wait
 * until a number of them have started, so that a run that can start that many at once does, and a run that starts
 * them one at a time waits only once, for the time that the probe is patient.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class ConcurrencyProbe implements SelectionSessions
{
	private final SelectionSessions delegate;
	private final SessionRole gated;
	private final CountDownLatch gate;
	private final Duration patience;
	private final AtomicBoolean released = new AtomicBoolean();
	private final AtomicInteger running = new AtomicInteger();
	private final AtomicInteger highest = new AtomicInteger();

	/**
	 * Creates a probe.
	 *
	 * @param delegate runs the sessions
	 * @param gated    the role whose first sessions wait for one another
	 * @param waiting  how many sessions of that role must have started before any of them runs
	 * @param patience how long the first of them waits for the others before it runs alone
	 */
	ConcurrencyProbe(SelectionSessions delegate, SessionRole gated, int waiting, Duration patience)
	{
		requireThat(delegate, "delegate").isNotNull();
		requireThat(gated, "gated").isNotNull();
		requireThat(waiting, "waiting").isPositive();
		requireThat(patience, "patience").isNotNull();
		this.delegate = delegate;
		this.gated = gated;
		this.gate = new CountDownLatch(waiting);
		this.patience = patience;
	}

	@Override
	public SessionResult run(SessionRequest request) throws IOException, InterruptedException
	{
		int now = running.incrementAndGet();
		highest.accumulateAndGet(now, Math::max);
		try
		{
			if (request.role() == gated && !released.get())
			{
				gate.countDown();
				if (!gate.await(patience.toMillis(), TimeUnit.MILLISECONDS))
					released.set(true);
			}
			return delegate.run(request);
		}
		finally
		{
			running.decrementAndGet();
		}
	}

	/**
	 * Returns the most sessions that ran at once.
	 *
	 * @return the number
	 */
	int highest()
	{
		return highest.get();
	}
}
