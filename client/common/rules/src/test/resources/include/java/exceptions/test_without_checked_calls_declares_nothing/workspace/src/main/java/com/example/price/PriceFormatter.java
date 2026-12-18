package com.example.price;

/**
 * Formats prices for display.
 */
public final class PriceFormatter
{
	private PriceFormatter()
	{
	}

	/**
	 * Formats a non-negative amount in cents as dollars, such as {@code "$12.05"} for 1205 cents.
	 *
	 * @param cents the amount in cents
	 * @return the amount in dollars, with two decimal places
	 */
	public static String format(long cents)
	{
		return String.format("$%d.%02d", cents / 100, cents % 100);
	}
}
