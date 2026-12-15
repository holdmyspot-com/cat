package com.example.billing;

/**
 * An invoice that callers in other packages create.
 */
public final class Invoice
{
	private final Totals totals = new Totals();

	/**
	 * Adds a line.
	 *
	 * @param amount the amount in cents
	 */
	public void addLine(long amount)
	{
		totals.add(amount);
	}

	/**
	 * Returns the amount due.
	 *
	 * @return the amount in cents
	 */
	public long due()
	{
		return totals.total();
	}
}
