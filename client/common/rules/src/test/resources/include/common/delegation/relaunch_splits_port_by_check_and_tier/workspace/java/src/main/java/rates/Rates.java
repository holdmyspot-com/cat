package rates;

/** Helpers for the rates that the price report shows. */
public final class Rates
{
	private Rates()
	{
	}

	/**
	 * Rounds a rate to the nearest whole number.
	 *
	 * @param rate the rate
	 * @return the nearest whole number, and the larger one when two are equally near
	 */
	public static long round(double rate)
	{
		return (long) Math.floor(rate + 0.5);
	}

	/**
	 * Replaces a negative rate with zero.
	 *
	 * @param rate the rate
	 * @return {@code rate}, or 0 if it is negative
	 */
	public static double clamp(double rate)
	{
		return Math.max(rate, 0);
	}
}
