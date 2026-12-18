package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * An exact rational number in lowest terms, so that a measurement is compared with its threshold without rounding.
 * <p>
 * <b>Thread Safety:</b> This class is immutable.
 *
 * @param numerator   the numerator, which carries the sign
 * @param denominator the denominator, positive
 */
public record Fraction(BigInteger numerator, BigInteger denominator) implements Comparable<Fraction>
{
	/**
	 * Creates a fraction in lowest terms.
	 *
	 * @param numerator   the numerator
	 * @param denominator the denominator
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if {@code denominator} is zero
	 */
	public Fraction
	{
		requireThat(numerator, "numerator").isNotNull();
		requireThat(denominator, "denominator").isNotEqualTo(BigInteger.ZERO);
		if (denominator.signum() < 0)
		{
			numerator = numerator.negate();
			denominator = denominator.negate();
		}
		BigInteger divisor = numerator.gcd(denominator);
		if (divisor.signum() > 0)
		{
			numerator = numerator.divide(divisor);
			denominator = denominator.divide(divisor);
		}
	}

	/**
	 * Returns a fraction of two whole numbers.
	 *
	 * @param numerator   the numerator
	 * @param denominator the denominator
	 * @return the fraction
	 * @throws IllegalArgumentException if {@code denominator} is zero
	 */
	public static Fraction of(long numerator, long denominator)
	{
		return new Fraction(BigInteger.valueOf(numerator), BigInteger.valueOf(denominator));
	}

	/**
	 * Indicates whether this fraction is at most a decimal limit, compared exactly.
	 *
	 * @param limit the limit
	 * @return {@code true} if this fraction is less than or equal to {@code limit}
	 * @throws NullPointerException if {@code limit} is null
	 */
	public boolean isAtMost(BigDecimal limit)
	{
		requireThat(limit, "limit").isNotNull();
		BigInteger scaledLimit = limit.unscaledValue();
		BigInteger scale = BigInteger.ONE;
		if (limit.scale() > 0)
			scale = BigInteger.TEN.pow(limit.scale());
		else
			scaledLimit = scaledLimit.multiply(BigInteger.TEN.pow(-limit.scale()));
		return numerator.multiply(scale).compareTo(scaledLimit.multiply(denominator)) <= 0;
	}

	/**
	 * Returns this fraction as a decimal with 4 digits after the point, for display only.
	 *
	 * @return the decimal
	 */
	public BigDecimal toDecimal()
	{
		return new BigDecimal(numerator).divide(new BigDecimal(denominator), MathContext.DECIMAL64).
			setScale(4, RoundingMode.HALF_EVEN);
	}

	@Override
	public int compareTo(Fraction other)
	{
		return numerator.multiply(other.denominator).compareTo(other.numerator.multiply(denominator));
	}

	@Override
	public String toString()
	{
		return numerator + "/" + denominator + " (" + toDecimal().toPlainString() + ")";
	}
}
