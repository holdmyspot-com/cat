package com.example.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;

class LedgerTest
{
	private static final Currency EURO = Currency.getInstance("EUR");
	private static final LocalDate MARCH = LocalDate.of(2025, 3, 1);
	private static final LocalDate APRIL = LocalDate.of(2025, 4, 1);

	@Test
	void addsThePostingsToAnAccount()
	{
		Ledger ledger = new Ledger(EURO);
		ledger.record(sale(MARCH, "120.00", EURO));
		ledger.record(sale(APRIL, "30.00", EURO));

		assertEquals(new Money(new BigDecimal("150.00"), EURO), ledger.balance("cash", APRIL));
	}

	@Test
	void leavesLaterEntriesOutOfABalance()
	{
		Ledger ledger = new Ledger(EURO);
		ledger.record(sale(MARCH, "120.00", EURO));
		ledger.record(sale(APRIL, "30.00", EURO));

		assertEquals(new Money(new BigDecimal("120.00"), EURO), ledger.balance("cash", MARCH));
	}

	@Test
	void refusesAnEntryInAnotherCurrency()
	{
		Ledger ledger = new Ledger(EURO);
		JournalEntry entry = sale(MARCH, "10.00", Currency.getInstance("USD"));

		assertThrows(IllegalArgumentException.class, () -> ledger.record(entry));
	}

	private static JournalEntry sale(LocalDate date, String amount, Currency currency)
	{
		Money paid = new Money(new BigDecimal(amount), currency);
		Money earned = new Money(new BigDecimal(amount).negate(), currency);
		return new JournalEntry(date, "Sale", List.of(new Posting("cash", paid), new Posting("sales", earned)));
	}
}
