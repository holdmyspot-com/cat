package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Draws, from a seed, which of an assertion's trials the xhigh-tier evaluator audits.
 * <p>
 * The trials that an assertion's certified evaluator decides arrive one by one and their number is not known in
 * advance, so each trial is drawn or not when it arrives. The first {@code sample} trials are all drawn. The trial
 * with ordinal {@code k} after them is drawn with probability {@code sample / k}, which is the probability that it
 * belongs to a uniformly drawn sample of {@code sample} of the first {@code k} trials. The trials that a later trial
 * would displace from such a sample are audited too, so an assertion with {@code n} candidates has about
 * {@code sample + sample * ln(n / sample)} audits.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class AuditSampling
{
	private static final long GOLDEN_GAMMA = 0x9E3779B97F4A7C15L;
	private static final long FIRST_MULTIPLIER = 0xBF58476D1CE4E5B9L;
	private static final long SECOND_MULTIPLIER = 0x94D049BB133111EBL;
	private static final int FRACTION_BITS = 53;

	/**
	 * Prevents instantiation.
	 */
	private AuditSampling()
	{
	}

	/**
	 * Indicates whether the audits cover a candidate trial. The answer depends only on the arguments, so a campaign
	 * that records its seed reproduces its sample.
	 *
	 * @param seed the campaign's audit seed
	 * @param test the identifier of the assertion's prompt test
	 * @param assertion the identifier of the assertion
	 * @param harness the harness whose evaluators decided the trial
	 * @param ordinal the trial's position among the assertion's candidates in the harness, from 1
	 * @param sample the number of trials that the sample holds
	 * @return {@code true} if the trial is audited
	 * @throws NullPointerException if {@code test}, {@code assertion} or {@code harness} are null
	 * @throws IllegalArgumentException if {@code ordinal} or {@code sample} are not positive
	 */
	public static boolean covers(long seed, String test, String assertion, Harness harness, int ordinal, int sample)
	{
		requireThat(test, "test").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		requireThat(harness, "harness").isNotNull();
		requireThat(ordinal, "ordinal").isPositive();
		requireThat(sample, "sample").isPositive();
		if (ordinal <= sample)
			return true;
		// String.hashCode() is part of the Java specification, so the subject has one value on every JDK
		String subject = test + '\0' + assertion + '\0' + harness.commandName();
		long stream = mix(seed ^ subject.hashCode() * GOLDEN_GAMMA);
		double draw = (mix(stream + ordinal) >>> (Long.SIZE - FRACTION_BITS)) / (double) (1L << FRACTION_BITS);
		return draw * ordinal < sample;
	}

	/**
	 * Scrambles a value into one that has no visible relation to it (the SplitMix64 finalizer).
	 *
	 * @param value the value
	 * @return the scrambled value
	 */
	private static long mix(long value)
	{
		long mixed = value + GOLDEN_GAMMA;
		mixed = (mixed ^ (mixed >>> 30)) * FIRST_MULTIPLIER;
		mixed = (mixed ^ (mixed >>> 27)) * SECOND_MULTIPLIER;
		return mixed ^ (mixed >>> 31);
	}
}
