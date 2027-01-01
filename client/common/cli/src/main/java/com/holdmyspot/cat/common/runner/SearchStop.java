package com.holdmyspot.cat.common.runner;

import java.io.IOException;

/**
 * Ends a search of a session project's repository at the first entry that refuses the resume, so that the search reads
 * and keeps no more of what the repository holds.
 */
final class SearchStop extends IOException
{
	private static final long serialVersionUID = 1L;

	/**
	 * Creates the end of a search.
	 */
	SearchStop()
	{
		super("the search found an entry that refuses the resume");
	}
}
