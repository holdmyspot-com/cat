package com.example.ledger.posting;

import java.time.Duration;
import java.time.Instant;

/**
 * Deletes the postings that are older than the retention period.
 */
public final class PurgeJob
{
	private static final Duration RETENTION = Duration.ofDays({{retention_days}});
	private final PostingStore store;

	/**
	 * Creates a job.
	 *
	 * @param store the store to purge
	 */
	public PurgeJob(PostingStore store)
	{
		this.store = store;
	}

	/**
	 * Deletes the expired postings.
	 *
	 * @return the number of postings deleted
	 */
	public int run()
	{
		return store.deleteBefore(Instant.now().minus(RETENTION));
	}
}
