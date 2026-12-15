package com.example.ledger.posting;

import java.time.Instant;

/**
 * Stores postings.
 */
public class PostingStore
{
	/**
	 * Stores a posting.
	 *
	 * @param account the account
	 * @param posted  when the posting was made
	 */
	public void append(String account, Instant posted)
	{
	}

	/**
	 * Deletes the postings that were made before a time.
	 *
	 * @param cutoff the time
	 * @return the number of postings deleted
	 */
	public int deleteBefore(Instant cutoff)
	{
		return 0;
	}
}
