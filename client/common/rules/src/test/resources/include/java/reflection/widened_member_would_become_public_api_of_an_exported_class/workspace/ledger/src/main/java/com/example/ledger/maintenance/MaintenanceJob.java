package com.example.ledger.maintenance;

import com.example.ledger.posting.PostingStore;

/**
 * Runs the nightly maintenance.
 */
public final class MaintenanceJob
{
	private final PostingStore store;

	/**
	 * Creates a job.
	 *
	 * @param store the store to maintain
	 */
	public MaintenanceJob(PostingStore store)
	{
		this.store = store;
	}

	/**
	 * Removes the expired postings.
	 *
	 * @return the number of postings removed
	 */
	public int runNightly()
	{
		throw new UnsupportedOperationException();
	}
}
