package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * What a driver run fixes for each of its sessions.
 *
 * @param harness        the harness that runs the session, such as {@code claude}
 * @param arm            the format that the session's code asks for
 * @param pair           the number of the pair that the session belongs to
 * @param catCommit      the commit of CAT whose code built the session's request
 * @param harnessVersion the harness's version as its command reports it, or {@code replay} for a dry run
 * @param concurrency    the most sessions that the run starts at once
 * @param paid           {@code true} if the session runs on a real harness, {@code false} if it replays a record
 */
public record RunContext(String harness, TrialFormat arm, int pair, String catCommit, String harnessVersion,
	int concurrency, boolean paid)
{
	/**
	 * Creates a context.
	 *
	 * @param harness        the harness that runs the session
	 * @param arm            the format that the session's code asks for
	 * @param pair           the number of the pair that the session belongs to
	 * @param catCommit      the commit of CAT whose code built the session's request
	 * @param harnessVersion the harness's version
	 * @param concurrency    the most sessions that the run starts at once
	 * @param paid           {@code true} if the session runs on a real harness
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if {@code pair} or {@code concurrency} are below 1
	 */
	public RunContext
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(arm, "arm").isNotNull();
		requireThat(pair, "pair").isPositive();
		requireThat(catCommit, "catCommit").isNotNull();
		requireThat(harnessVersion, "harnessVersion").isNotNull();
		requireThat(concurrency, "concurrency").isPositive();
	}

	/**
	 * Returns this context for another pair.
	 *
	 * @param number the pair's number
	 * @return the context
	 * @throws IllegalArgumentException if {@code number} is below 1
	 */
	public RunContext withPair(int number)
	{
		return new RunContext(harness, arm, number, catCommit, harnessVersion, concurrency, paid);
	}
}
