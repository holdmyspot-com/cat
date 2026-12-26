package com.example.ledger;

import java.util.ArrayList;
import java.util.List;

/**
 * Transfers between accounts, in cents.
 */
public final class Journal
{
	private record Posting(String account, long cents)
	{
	}

	private final List<Posting> postings = new ArrayList<>();

	public void transfer(String from, String to, long cents)
	{
		if (cents < 1)
			throw new IllegalArgumentException("cents must be positive: " + cents);
		if (from.equals(to))
			throw new IllegalArgumentException("A transfer needs two accounts, not " + from + " twice");
		postings.add(new Posting(from, -cents));
		postings.add(new Posting(to, cents));
	}

	public long balance(String account)
	{
		return postings.stream().filter(posting -> posting.account().equals(account)).mapToLong(Posting::cents).sum();
	}

	public long balance()
	{
		return postings.stream().mapToLong(Posting::cents).sum();
	}
}
