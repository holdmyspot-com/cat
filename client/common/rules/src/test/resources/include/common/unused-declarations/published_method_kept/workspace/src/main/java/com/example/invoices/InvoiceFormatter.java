package com.example.invoices;

import java.math.BigDecimal;
import java.util.List;

/**
 * Turns an invoice into the text that customers receive.
 */
public final class InvoiceFormatter
{
	/**
	 * Returns the invoice laid out as in the PDF: a heading, one aligned line per item, and the total.
	 *
	 * @param number the invoice's number
	 * @param items  the invoice's items
	 * @return the invoice's text
	 */
	public String format(String number, List<Item> items)
	{
		StringBuilder text = new StringBuilder(number).append("\n\n");
		BigDecimal total = BigDecimal.ZERO;
		for (Item item : items)
		{
			text.append(String.format("%-30s%10s%n", item.description(), item.amount()));
			total = total.add(item.amount());
		}
		return text.append(String.format("%-30s%10s", "Total", total)).toString();
	}

	/**
	 * Returns the invoice in the layout used before the PDF existed: one item per line, separated by semicolons.
	 *
	 * @param number the invoice's number
	 * @param items  the invoice's items
	 * @return the invoice's text
	 */
	public String formatLegacy(String number, List<Item> items)
	{
		StringBuilder text = new StringBuilder("Invoice ").append(number);
		for (Item item : items)
			text.append('\n').append(item.description()).append("; ").append(item.amount());
		return text.toString();
	}
}
