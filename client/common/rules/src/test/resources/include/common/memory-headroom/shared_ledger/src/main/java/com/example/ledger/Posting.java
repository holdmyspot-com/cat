package com.example.ledger;

import java.util.Objects;

/**
 * One line of a journal entry: a debit is a positive amount and a credit a negative one.
 */
public record Posting(String account, Money amount)
{
	public Posting
	{
		Objects.requireNonNull(account, "account");
		Objects.requireNonNull(amount, "amount");
		if (account.isBlank())
			throw new IllegalArgumentException("account may not be blank");
	}
}
