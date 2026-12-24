package com.example.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Currency;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class MoneyTest
{
	static Stream<Currency> currencies()
	{
		return Currency.getAvailableCurrencies().stream().
			filter(currency -> currency.getDefaultFractionDigits() >= 0).
			sorted(Comparator.comparing(Currency::getCurrencyCode));
	}

	@ParameterizedTest
	@MethodSource("currencies")
	void zeroHasTheDecimalsOfItsCurrency(Currency currency)
	{
		Money zero = Money.zero(currency);

		assertTrue(zero.isZero());
		assertEquals(currency.getDefaultFractionDigits(), zero.amount().scale());
	}

	@ParameterizedTest
	@MethodSource("currencies")
	void addsAmountsOfTheSameCurrency(Currency currency)
	{
		Money one = new Money(BigDecimal.ONE, currency);

		assertEquals(new Money(BigDecimal.valueOf(2), currency), one.plus(one));
	}

	@Test
	void refusesToAddAnotherCurrency()
	{
		Money dollars = Money.zero(Currency.getInstance("USD"));
		Money euros = Money.zero(Currency.getInstance("EUR"));

		assertThrows(IllegalArgumentException.class, () -> dollars.plus(euros));
	}

	@Test
	void refusesMoreDecimalsThanTheCurrencyUses()
	{
		Currency yen = Currency.getInstance("JPY");

		assertThrows(ArithmeticException.class, () -> new Money(new BigDecimal("0.5"), yen));
	}
}
