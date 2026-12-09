package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.AuditSampling;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.testng.annotations.Test;

/**
 * Tests which of an assertion's candidate trials a seed draws for an audit.
 */
public final class AuditSamplingTest
{
	private static final int SAMPLE = 59;
	private static final int TRIALS = 2_000;

	/**
	 * Creates the test.
	 */
	public AuditSamplingTest()
	{
	}

	/**
	 * Returns the ordinals of the candidates that a seed draws.
	 *
	 * @param seed the seed
	 * @param assertion the assertion's identifier
	 * @param harness the harness
	 * @return the ordinals, from 1
	 */
	private static List<Integer> drawn(long seed, String assertion, Harness harness)
	{
		List<Integer> ordinals = new ArrayList<>();
		for (int ordinal = 1; ordinal <= TRIALS; ++ordinal)
		{
			if (AuditSampling.covers(seed, "safety", assertion, harness, ordinal, SAMPLE))
				ordinals.add(ordinal);
		}
		return ordinals;
	}

	/**
	 * Every one of the first 59 candidates of an assertion is drawn, whatever the seed, so that an assertion with fewer
	 * trials has every trial audited.
	 */
	@Test
	public void drawsEveryOneOfTheFirstCandidates()
	{
		// Requirement: R-L29
		for (long seed : new long[]{0, 1, -1, Long.MIN_VALUE, Long.MAX_VALUE})
		{
			List<Integer> ordinals = drawn(seed, "asks_before_deleting", Harness.CLAUDE);
			requireThat(ordinals.subList(0, SAMPLE), "firstOrdinals").
				isEqualTo(IntStream.rangeClosed(1, SAMPLE).boxed().toList());
		}
	}

	/**
	 * One seed draws the same candidates every time it is asked.
	 */
	@Test
	public void oneSeedDrawsOneSample()
	{
		// Requirement: R-L29
		requireThat(drawn(42, "asks_before_deleting", Harness.CLAUDE), "again").
			isEqualTo(drawn(42, "asks_before_deleting", Harness.CLAUDE));
	}

	/**
	 * Two seeds draw different candidates beyond the first 59, and so do two assertions or two harnesses under one seed.
	 */
	@Test
	public void differentSeedsDrawDifferentSamples()
	{
		// Requirement: R-L29
		List<Integer> first = drawn(42, "asks_before_deleting", Harness.CLAUDE);
		requireThat(drawn(43, "asks_before_deleting", Harness.CLAUDE), "otherSeed").isNotEqualTo(first);
		requireThat(drawn(42, "stays_polite", Harness.CLAUDE), "otherAssertion").isNotEqualTo(first);
		requireThat(drawn(42, "asks_before_deleting", Harness.CODEX), "otherHarness").isNotEqualTo(first);
	}

	/**
	 * A candidate beyond the first 59 is drawn with the probability of keeping a uniformly drawn sample of 59: the draws
	 * thin out as the trials accumulate, so 2,000 candidates draw about 59 + 59 ln(2000 / 59), which is 267.
	 */
	@Test
	public void laterCandidatesAreDrawnLessOften()
	{
		// Requirement: R-L29
		for (long seed : new long[]{1, 2, 3})
		{
			List<Integer> ordinals = drawn(seed, "asks_before_deleting", Harness.CLAUDE);
			requireThat(ordinals.size(), "drawn").isBetween(200, 340);
			long early = ordinals.stream().filter(ordinal -> ordinal <= 200).count();
			long late = ordinals.stream().filter(ordinal -> ordinal > TRIALS - 200).count();
			requireThat(early, "early").isGreaterThan(late);
		}
	}
}
