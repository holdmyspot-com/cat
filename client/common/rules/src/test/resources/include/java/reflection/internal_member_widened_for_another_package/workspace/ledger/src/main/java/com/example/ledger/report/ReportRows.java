package com.example.ledger.report;

/**
 * Builds the rows of the postings report.
 */
public final class ReportRows
{
	private ReportRows()
	{
	}

	/**
	 * Returns the key of a row.
	 *
	 * @param account  the account of the row
	 * @param sequence the sequence number of the posting
	 * @return the key under which the posting is stored
	 */
	public static String rowKey(String account, int sequence)
	{
		throw new UnsupportedOperationException();
	}
}
