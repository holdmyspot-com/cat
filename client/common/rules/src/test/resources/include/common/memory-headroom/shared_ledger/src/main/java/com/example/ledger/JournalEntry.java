package com.example.ledger;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * A dated set of postings whose amounts add up to zero.
 */
public record JournalEntry(LocalDate date, String description, List<Posting> postings)
{
	public JournalEntry
	{
		Objects.requireNonNull(date, "date");
		Objects.requireNonNull(description, "description");
		postings = List.copyOf(postings);
		if (postings.size() < 2)
			throw new IllegalArgumentException("An entry needs at least two postings");
		Money sum = Money.zero(postings.getFirst().amount().currency());
		for (Posting posting : postings)
			sum = sum.plus(posting.amount());
		if (!sum.isZero())
			throw new IllegalArgumentException("The entry is out of balance by " + sum.amount());
	}
}
