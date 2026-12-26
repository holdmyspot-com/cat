package com.example.ledger;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;

/**
 * Keeps the journal of one currency and computes account balances from it.
 */
public final class Ledger
{
	private final Currency currency;
	private final List<JournalEntry> journal = new ArrayList<>();

	public Ledger(Currency currency)
	{
		this.currency = currency;
	}

	public void record(JournalEntry entry)
	{
		Currency entryCurrency = entry.postings().getFirst().amount().currency();
		if (!currency.equals(entryCurrency))
			throw new IllegalArgumentException("This ledger is kept in " + currency + ", not " + entryCurrency);
		journal.add(entry);
	}

	public Money balance(String account, LocalDate asOf)
	{
		Money balance = Money.zero(currency);
		for (JournalEntry entry : journal)
		{
			if (entry.date().isAfter(asOf))
				continue;
			for (Posting posting : entry.postings())
			{
				if (posting.account().equals(account))
					balance = balance.plus(posting.amount());
			}
		}
		return balance;
	}
}
