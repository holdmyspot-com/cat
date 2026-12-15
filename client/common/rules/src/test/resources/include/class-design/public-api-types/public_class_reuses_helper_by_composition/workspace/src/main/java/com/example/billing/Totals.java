package com.example.billing;

/**
 * Adds up amounts.
 */
class Totals
{
	private long cents;

	/**
	 * Adds an amount.
	 *
	 * @param amount the amount in cents
	 */
	public void add(long amount)
	{
		cents += amount;
	}

	/**
	 * Returns the sum.
	 *
	 * @return the sum in cents
	 */
	public long total()
	{
		return cents;
	}
}
