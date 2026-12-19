package com.example.invoices.internal;

import com.example.invoices.InvoiceFormatter;
import com.example.invoices.Item;

import java.util.List;

/**
 * Builds the email that carries an invoice to a customer.
 */
public final class Mailer
{
	private final InvoiceFormatter formatter = new InvoiceFormatter();

	/**
	 * Returns the body of the email for an invoice.
	 *
	 * @param number the invoice's number
	 * @param items  the invoice's items
	 * @return the email's body
	 */
	public String body(String number, List<Item> items)
	{
		return formatter.formatLegacy(number, items);
	}
}
