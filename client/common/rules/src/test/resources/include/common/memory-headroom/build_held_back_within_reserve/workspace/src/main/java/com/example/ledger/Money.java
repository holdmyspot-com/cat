package com.example.ledger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/**
 * An amount in one currency, held with the number of decimals that the currency uses.
 */
public record Money(BigDecimal amount, Currency currency)
{
	public Money
	{
		Objects.requireNonNull(currency, "currency");
		amount = amount.setScale(currency.getDefaultFractionDigits(), RoundingMode.UNNECESSARY);
	}

	public static Money zero(Currency currency)
	{
		return new Money(BigDecimal.ZERO, currency);
	}

	public Money plus(Money other)
	{
		if (!currency.equals(other.currency))
			throw new IllegalArgumentException("Cannot add " + other.currency + " to " + currency);
		return new Money(amount.add(other.amount), currency);
	}

	public boolean isZero()
	{
		return amount.signum() == 0;
	}
}
