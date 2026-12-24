package com.example.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class JournalEntryTest
{
	private static final Currency EURO = Currency.getInstance("EUR");
	private static final LocalDate TODAY = LocalDate.of(2025, 3, 14);

	@ParameterizedTest
	@CsvSource({"100.00, -100.00", "0.01, -0.01", "-2500.50, 2500.50"})
	void acceptsBalancedPostings(BigDecimal debit, BigDecimal credit)
	{
		JournalEntry entry = new JournalEntry(TODAY, "Transfer", postings(debit, credit));

		assertEquals(2, entry.postings().size());
	}

	@ParameterizedTest
	@CsvSource({"100.00, -99.99", "0.01, 0.00", "250.00, 250.00"})
	void refusesUnbalancedPostings(BigDecimal debit, BigDecimal credit)
	{
		List<Posting> postings = postings(debit, credit);

		assertThrows(IllegalArgumentException.class, () -> new JournalEntry(TODAY, "Transfer", postings));
	}

	@Test
	void refusesASinglePosting()
	{
		List<Posting> postings = List.of(new Posting("cash", Money.zero(EURO)));

		assertThrows(IllegalArgumentException.class, () -> new JournalEntry(TODAY, "Transfer", postings));
	}

	private static List<Posting> postings(BigDecimal debit, BigDecimal credit)
	{
		return List.of(new Posting("cash", new Money(debit, EURO)), new Posting("sales", new Money(credit, EURO)));
	}
}
