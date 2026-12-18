package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Compares the story format of evaluator trials with the activity format over paired author sessions: the ratio of the
 * medians, its one-sided bootstrap upper bound that resamples whole pairs, the Hodges-Lehmann ratio on the log scale,
 * and the increase in correction turns.
 * <p>
 * Medians are kept as twice their value and ratios as exact fractions, so that a decision at a threshold never depends
 * on rounding. Only the Hodges-Lehmann ratio, which decides nothing, is a floating-point number.
 */
public final class PairedBootstrap
{
	/**
	 * One pair of sessions: the value of a measure in the session of each format.
	 *
	 * @param number   the pair's number
	 * @param activity the value in the activity format's session, not negative
	 * @param story    the value in the story format's session, not negative
	 */
	public record Pair(int number, long activity, long story)
	{
		/**
		 * Creates a pair.
		 *
		 * @param number   the pair's number
		 * @param activity the value in the activity format's session
		 * @param story    the value in the story format's session
		 * @throws IllegalArgumentException if a value is negative
		 */
		public Pair
		{
			requireThat(activity, "activity").isNotNegative();
			requireThat(story, "story").isNotNegative();
		}
	}

	/**
	 * Whether each session of a pair needed a correction turn.
	 *
	 * @param number   the pair's number
	 * @param activity whether the activity format's session needed one
	 * @param story    whether the story format's session needed one
	 */
	public record Corrections(int number, boolean activity, boolean story)
	{
	}

	/**
	 * How a bootstrap resamples.
	 *
	 * @param resamples  the number of resamples, at least 1
	 * @param confidence the one-sided confidence, above 0 and below 1
	 * @param seed       the seed of the random generator, so that a report can be repeated
	 */
	public record Bootstrap(int resamples, BigDecimal confidence, long seed)
	{
		/**
		 * Creates a bootstrap.
		 *
		 * @param resamples  the number of resamples
		 * @param confidence the one-sided confidence
		 * @param seed       the seed of the random generator
		 * @throws NullPointerException     if {@code confidence} is null
		 * @throws IllegalArgumentException if {@code resamples} is below 1 or {@code confidence} is not between 0 and
		 *                                  1, exclusive
		 */
		public Bootstrap
		{
			requireThat(resamples, "resamples").isPositive();
			requireThat(confidence, "confidence").isGreaterThan(BigDecimal.ZERO).isLessThan(BigDecimal.ONE);
		}

		/**
		 * Returns the rank, counted from 1 in ascending order, of the resample that is the upper bound: the confidence
		 * times the resamples, rounded up.
		 *
		 * @return the rank
		 */
		public int rank()
		{
			return confidence.multiply(BigDecimal.valueOf(resamples)).setScale(0, RoundingMode.CEILING).intValueExact();
		}
	}

	/**
	 * Prevents instantiation.
	 */
	private PairedBootstrap()
	{
	}

	/**
	 * Returns the median of the story format's values divided by the median of the activity format's values.
	 *
	 * @param pairs the pairs
	 * @return the ratio
	 * @throws NullPointerException     if {@code pairs} is null
	 * @throws IllegalArgumentException if {@code pairs} is empty or the activity format's median is zero
	 */
	public static Fraction ratioOfMedians(List<Pair> pairs)
	{
		requireThat(pairs, "pairs").isNotEmpty();
		long[] activity = new long[pairs.size()];
		long[] story = new long[pairs.size()];
		for (int i = 0; i < pairs.size(); ++i)
		{
			activity[i] = pairs.get(i).activity();
			story[i] = pairs.get(i).story();
		}
		BigInteger twiceActivity = twiceMedian(activity);
		requireThat(twiceActivity, "activityMedian").isNotEqualTo(BigInteger.ZERO);
		return new Fraction(twiceMedian(story), twiceActivity);
	}

	/**
	 * Returns twice the median of some values, which is a whole number for any count.
	 *
	 * @param values the values, which this method sorts
	 * @return twice the median
	 */
	private static BigInteger twiceMedian(long[] values)
	{
		Arrays.sort(values);
		int middle = values.length / 2;
		if (values.length % 2 == 1)
			return BigInteger.valueOf(values[middle]).shiftLeft(1);
		return BigInteger.valueOf(values[middle - 1]).add(BigInteger.valueOf(values[middle]));
	}

	/**
	 * Returns the one-sided upper bound of the ratio of medians: the resample of the given rank among resamples that
	 * draw whole pairs with replacement.
	 *
	 * @param pairs     the pairs
	 * @param bootstrap how to resample
	 * @return the upper bound
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if {@code pairs} is empty or a value of the activity format is zero, which could
	 *                                  leave a resample without a ratio
	 */
	public static Fraction upperBound(List<Pair> pairs, Bootstrap bootstrap)
	{
		requireThat(pairs, "pairs").isNotEmpty();
		requireThat(bootstrap, "bootstrap").isNotNull();
		for (Pair pair : pairs)
			requireThat(pair.activity(), "activity").isPositive();
		SplittableRandom random = new SplittableRandom(bootstrap.seed());
		List<Fraction> ratios = new ArrayList<>(bootstrap.resamples());
		List<Pair> resample = new ArrayList<>(pairs.size());
		for (int i = 0; i < bootstrap.resamples(); ++i)
		{
			resample.clear();
			for (Pair _ : pairs)
				resample.add(pairs.get(random.nextInt(pairs.size())));
			ratios.add(ratioOfMedians(resample));
		}
		ratios.sort(null);
		return ratios.get(bootstrap.rank() - 1);
	}

	/**
	 * Returns the Hodges-Lehmann estimate of the ratio of the story format's value to the activity format's value: the
	 * exponential of the median of the Walsh averages of the pairs' log ratios. It is shown beside the ratio of medians
	 * and decides nothing.
	 *
	 * @param pairs the pairs
	 * @return the estimate
	 * @throws NullPointerException     if {@code pairs} is null
	 * @throws IllegalArgumentException if {@code pairs} is empty or a value is zero
	 */
	public static double hodgesLehmann(List<Pair> pairs)
	{
		requireThat(pairs, "pairs").isNotEmpty();
		double[] logs = new double[pairs.size()];
		for (int i = 0; i < pairs.size(); ++i)
		{
			Pair pair = pairs.get(i);
			requireThat(pair.activity(), "activity").isPositive();
			requireThat(pair.story(), "story").isPositive();
			logs[i] = Math.log((double) pair.story() / pair.activity());
		}
		int count = logs.length * (logs.length + 1) / 2;
		double[] averages = new double[count];
		int next = 0;
		for (int i = 0; i < logs.length; ++i)
		{
			for (int j = i; j < logs.length; ++j)
			{
				averages[next] = (logs[i] + logs[j]) / 2;
				++next;
			}
		}
		Arrays.sort(averages);
		double median;
		if (count % 2 == 1)
			median = averages[count / 2];
		else
			median = (averages[count / 2 - 1] + averages[count / 2]) / 2;
		return Math.exp(median);
	}

	/**
	 * Returns the increase in the rate of correction turns from the activity format to the story format: the
	 * difference of their counts over the number of pairs, negative for a decrease.
	 *
	 * @param pairs the pairs
	 * @return the increase
	 * @throws NullPointerException     if {@code pairs} is null
	 * @throws IllegalArgumentException if {@code pairs} is empty
	 */
	public static Fraction increase(List<Corrections> pairs)
	{
		requireThat(pairs, "pairs").isNotEmpty();
		long difference = 0;
		for (Corrections pair : pairs)
		{
			if (pair.story())
				++difference;
			if (pair.activity())
				--difference;
		}
		return Fraction.of(difference, pairs.size());
	}

	/**
	 * Returns the one-sided upper bound of the increase in the rate of correction turns, from resamples that draw whole
	 * pairs with replacement.
	 *
	 * @param pairs     the pairs
	 * @param bootstrap how to resample
	 * @return the upper bound
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if {@code pairs} is empty
	 */
	public static Fraction increaseUpperBound(List<Corrections> pairs, Bootstrap bootstrap)
	{
		requireThat(pairs, "pairs").isNotEmpty();
		requireThat(bootstrap, "bootstrap").isNotNull();
		SplittableRandom random = new SplittableRandom(bootstrap.seed());
		List<Fraction> increases = new ArrayList<>(bootstrap.resamples());
		List<Corrections> resample = new ArrayList<>(pairs.size());
		for (int i = 0; i < bootstrap.resamples(); ++i)
		{
			resample.clear();
			for (Corrections _ : pairs)
				resample.add(pairs.get(random.nextInt(pairs.size())));
			increases.add(increase(resample));
		}
		increases.sort(null);
		return increases.get(bootstrap.rank() - 1);
	}
}
