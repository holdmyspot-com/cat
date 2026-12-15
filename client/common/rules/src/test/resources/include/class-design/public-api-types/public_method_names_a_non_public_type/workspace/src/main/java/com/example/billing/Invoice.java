package com.example.billing;

import java.util.ArrayList;
import java.util.List;

/**
 * An invoice that callers in other packages use.
 */
public final class Invoice
{
	private final List<Posting> postings = new ArrayList<>();

	/**
	 * Restores a posting that was stored earlier.
	 *
	 * @param posting the posting
	 */
	public void restore(Posting posting)
	{
		postings.add(posting);
	}
}
