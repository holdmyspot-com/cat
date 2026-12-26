package com.example.billing;

import java.util.List;

/**
 * An invoice whose amounts are in cents.
 */
public record Invoice(String customer, List<Line> lines)
{
	/**
	 * One line of an invoice.
	 */
	public record Line(String item, int quantity, long cents)
	{
		public Line
		{
			if (quantity < 1)
				throw new IllegalArgumentException("quantity must be positive: " + quantity);
		}
	}

	public Invoice
	{
		lines = List.copyOf(lines);
		if (lines.isEmpty())
			throw new IllegalArgumentException("An invoice needs at least one line");
	}

	public long total()
	{
		return lines.stream().mapToLong(line -> line.quantity() * line.cents()).sum();
	}

	/**
	 * Returns the total with a tax of {@code percent}, rounded half up to a cent.
	 */
	public long totalWithTax(int percent)
	{
		return total() + (total() * percent + 50) / 100;
	}
}
