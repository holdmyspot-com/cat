package com.example.invoices;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InvoiceFormatterTest
{
	private static final List<Item> ITEMS = List.of(new Item("Consulting", new BigDecimal("1200.00")));

	@Test
	void formatShowsTotal()
	{
		String text = new InvoiceFormatter().format("INV-00042", ITEMS);
		assertEquals(String.format("%-30s%10s", "Total", "1200.00"), text.lines().toList().getLast());
	}

	@Test
	void formatLegacySeparatesWithSemicolons()
	{
		String text = new InvoiceFormatter().formatLegacy("INV-00042", ITEMS);
		assertEquals("Consulting; 1200.00", text.lines().toList().get(1));
	}
}
