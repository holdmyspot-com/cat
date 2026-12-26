package com.example.ledger;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PostingTest
{
	private static final Money NOTHING = Money.zero(Currency.getInstance("EUR"));

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "\t"})
	void refusesABlankAccount(String account)
	{
		assertThrows(IllegalArgumentException.class, () -> new Posting(account, NOTHING));
	}

	@Test
	void refusesAMissingAmount()
	{
		assertThrows(NullPointerException.class, () -> new Posting("cash", null));
	}
}
