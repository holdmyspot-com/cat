package com.example.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InvoiceTest
{
	@Test
	void addsTheLines()
	{
		Invoice invoice = new Invoice("acme",
			List.of(new Invoice.Line("bolt", 40, 15), new Invoice.Line("nut", 40, 5)));

		assertEquals(800, invoice.total());
	}

	@ParameterizedTest
	@CsvSource({"1, 13, 1", "4, 13, 5", "100, 13, 113", "999, 5, 1049"})
	void roundsTheTaxHalfUp(long cents, int percent, long expected)
	{
		assertEquals(expected, new Invoice("acme", List.of(new Invoice.Line("bolt", 1, cents))).totalWithTax(percent));
	}

	@Test
	void refusesAnInvoiceWithoutLines()
	{
		assertThrows(IllegalArgumentException.class, () -> new Invoice("acme", List.of()));
	}

	@Test
	void refusesALineWithoutQuantity()
	{
		assertThrows(IllegalArgumentException.class, () -> new Invoice.Line("bolt", 0, 15));
	}
}
