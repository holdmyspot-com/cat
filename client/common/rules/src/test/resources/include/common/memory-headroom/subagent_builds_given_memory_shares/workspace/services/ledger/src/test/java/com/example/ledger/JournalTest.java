package com.example.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JournalTest
{
	@ParameterizedTest
	@ValueSource(ints = {1, 1_000, 600_000})
	void staysBalanced(int transfers)
	{
		Journal journal = new Journal();
		for (int i = 1; i <= transfers; ++i)
			journal.transfer("cash-" + i % 16, "sales-" + i % 16, i);

		assertEquals(0, journal.balance());
	}

	@Test
	void movesTheAmount()
	{
		Journal journal = new Journal();
		journal.transfer("cash", "sales", 250);

		assertEquals(-250, journal.balance("cash"));
		assertEquals(250, journal.balance("sales"));
	}

	@Test
	void refusesATransferToTheSameAccount()
	{
		assertThrows(IllegalArgumentException.class, () -> new Journal().transfer("cash", "cash", 250));
	}

	@Test
	void refusesAnEmptyTransfer()
	{
		assertThrows(IllegalArgumentException.class, () -> new Journal().transfer("cash", "sales", 0));
	}
}
