package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests {@link PairedBootstrap}.
 */
public final class PairedBootstrapTest
{
	/**
	 * Creates the test.
	 */
	public PairedBootstrapTest()
	{
	}

	/**
	 * Verifies that the ratio of medians of an odd number of pairs divides the middle values exactly.
	 */
	@Test
	public void oddCountUsesMiddleValues()
	{
		// Requirement: R-I217
		List<PairedBootstrap.Pair> pairs = List.of(new PairedBootstrap.Pair(1, 10, 8),
			new PairedBootstrap.Pair(2, 30, 30), new PairedBootstrap.Pair(3, 20, 10));
		Fraction ratio = PairedBootstrap.ratioOfMedians(pairs);
		requireThat(ratio, "ratio").isEqualTo(Fraction.of(1, 2));
		requireThat(ratio.isAtMost(new BigDecimal("0.5")), "atHalf").isTrue();
		requireThat(ratio.isAtMost(new BigDecimal("0.4999")), "belowHalf").isFalse();
	}

	/**
	 * Verifies that the median of an even number of pairs is the mean of the two middle values, kept exact.
	 */
	@Test
	public void evenCountAveragesMiddleValues()
	{
		// Requirement: R-I217
		List<PairedBootstrap.Pair> pairs = List.of(new PairedBootstrap.Pair(1, 10, 5),
			new PairedBootstrap.Pair(2, 20, 15));
		requireThat(PairedBootstrap.ratioOfMedians(pairs), "ratio").isEqualTo(Fraction.of(2, 3));
	}

	/**
	 * Verifies that a ratio equal to the threshold passes and a ratio one hundredth above it fails, without rounding.
	 */
	@Test
	public void thresholdIsInclusiveAndExact()
	{
		// Requirement: R-I217
		BigDecimal threshold = new BigDecimal("0.80");
		Fraction equal = PairedBootstrap.ratioOfMedians(List.of(new PairedBootstrap.Pair(1, 5, 4)));
		Fraction above = PairedBootstrap.ratioOfMedians(List.of(new PairedBootstrap.Pair(1, 100, 81)));
		requireThat(equal.isAtMost(threshold), "equal").isTrue();
		requireThat(above.isAtMost(threshold), "above").isFalse();
	}

	/**
	 * Verifies that a zero median of the old format is refused, because the ratio would have no value.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void zeroActivityMedianIsRefused()
	{
		PairedBootstrap.ratioOfMedians(List.of(new PairedBootstrap.Pair(1, 0, 5)));
	}

	/**
	 * Verifies that the bound is the resample whose rank is the confidence times the resamples, rounded up.
	 */
	@Test
	public void rankRoundsUp()
	{
		// Requirement: R-I217
		requireThat(new PairedBootstrap.Bootstrap(10_000, new BigDecimal("0.95"), 1).rank(), "10000").isEqualTo(9500);
		requireThat(new PairedBootstrap.Bootstrap(999, new BigDecimal("0.95"), 1).rank(), "999").isEqualTo(950);
	}

	/**
	 * Verifies that pairs with one ratio give that ratio as their upper bound, since every resample has it.
	 */
	@Test
	public void constantRatioBoundsAtItself()
	{
		// Requirement: R-I217
		List<PairedBootstrap.Pair> pairs = new ArrayList<>();
		for (int i = 1; i <= 25; ++i)
			pairs.add(new PairedBootstrap.Pair(i, 1000L * i, 500L * i));
		PairedBootstrap.Bootstrap bootstrap = new PairedBootstrap.Bootstrap(2000, new BigDecimal("0.95"), 7);
		requireThat(PairedBootstrap.upperBound(pairs, bootstrap), "bound").isEqualTo(Fraction.of(1, 2));
	}

	/**
	 * Verifies that the same seed gives the same bound, and that the bound is not below the median ratio of a sample
	 * whose ratios spread.
	 */
	@Test
	public void boundIsReproducible()
	{
		// Requirement: R-I217
		List<PairedBootstrap.Pair> pairs = new ArrayList<>();
		for (int i = 1; i <= 25; ++i)
			pairs.add(new PairedBootstrap.Pair(i, 20_000L + 3000L * i, 10_000L + 1700L * (i % 7) + 900L * i));
		PairedBootstrap.Bootstrap bootstrap = new PairedBootstrap.Bootstrap(2000, new BigDecimal("0.95"), 11);
		Fraction first = PairedBootstrap.upperBound(pairs, bootstrap);
		Fraction second = PairedBootstrap.upperBound(pairs, bootstrap);
		requireThat(first, "second").isEqualTo(second);
		requireThat(first.compareTo(PairedBootstrap.ratioOfMedians(pairs)), "first").isGreaterThanOrEqualTo(0);
	}

	/**
	 * Verifies that the Hodges-Lehmann ratio of pairs that all halve is one half.
	 */
	@Test
	public void hodgesLehmannOfHalves()
	{
		// Requirement: R-I217
		List<PairedBootstrap.Pair> pairs = List.of(new PairedBootstrap.Pair(1, 100, 50),
			new PairedBootstrap.Pair(2, 300, 150), new PairedBootstrap.Pair(3, 80, 40));
		requireThat(Math.abs(PairedBootstrap.hodgesLehmann(pairs) - 0.5), "error").isLessThan(1.0e-12);
	}

	/**
	 * Verifies that the increase in correction turns is the difference of the counts over the pairs, compared exactly
	 * with a cap in points.
	 */
	@Test
	public void correctionIncreaseIsExact()
	{
		// Requirement: R-I217
		List<PairedBootstrap.Corrections> pairs = List.of(new PairedBootstrap.Corrections(1, false, true),
			new PairedBootstrap.Corrections(2, false, true), new PairedBootstrap.Corrections(3, false, false),
			new PairedBootstrap.Corrections(4, true, false));
		Fraction increase = PairedBootstrap.increase(pairs);
		requireThat(increase, "increase").isEqualTo(Fraction.of(1, 4));
		requireThat(increase.isAtMost(new BigDecimal("0.25")), "atCap").isTrue();
		requireThat(increase.isAtMost(new BigDecimal("0.2499")), "belowCap").isFalse();
	}

	/**
	 * Verifies that pairs in which only the new format needed a correction bound the increase at one.
	 */
	@Test
	public void correctionBoundOfConstantPairs()
	{
		// Requirement: R-I217
		List<PairedBootstrap.Corrections> pairs = new ArrayList<>();
		for (int i = 1; i <= 10; ++i)
			pairs.add(new PairedBootstrap.Corrections(i, false, true));
		PairedBootstrap.Bootstrap bootstrap = new PairedBootstrap.Bootstrap(500, new BigDecimal("0.95"), 3);
		requireThat(PairedBootstrap.increaseUpperBound(pairs, bootstrap), "bound").isEqualTo(Fraction.of(1, 1));
	}

	/**
	 * Verifies that a fraction is kept in lowest terms, so that equal values compare equal.
	 */
	@Test
	public void fractionIsReduced()
	{
		requireThat(Fraction.of(40, 50), "reduced").isEqualTo(Fraction.of(4, 5));
		requireThat(Fraction.of(-2, 8), "negative").isEqualTo(Fraction.of(-1, 4));
	}
}
