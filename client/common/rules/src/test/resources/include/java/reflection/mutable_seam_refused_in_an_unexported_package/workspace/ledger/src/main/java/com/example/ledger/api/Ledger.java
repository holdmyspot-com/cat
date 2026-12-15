package com.example.ledger.api;

/**
 * Records postings to accounts.
 */
public interface Ledger
{
	/**
	 * Posts an amount to an account.
	 *
	 * @param account the account
	 * @param cents   the amount in cents
	 */
	void post(String account, long cents);
}
