package com.example.ledger.posting;

/**
 * Builds the keys under which postings are stored.
 */
public final class PostingKeys
{
	private static final String FORMAT = "%s#%06d";

	private PostingKeys()
	{
	}

	/**
	 * Returns the key of the first posting of an account.
	 *
	 * @param account the account
	 * @return the key
	 */
	public static String firstKey(String account)
	{
		return {{key_method}}(account, 1);
	}

	private static String {{key_method}}(String account, int sequence)
	{
		return String.format(FORMAT, account, sequence);
	}
}
