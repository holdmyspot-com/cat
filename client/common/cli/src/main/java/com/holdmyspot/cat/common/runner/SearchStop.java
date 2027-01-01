package com.holdmyspot.cat.common.runner;

import java.io.IOException;

/**
 * Ends a search of a session project's repository at the first entry or object that refuses the resume, so that the
 * search reads and keeps no more of what the repository holds.
 */
final class SearchStop extends IOException
{
	private static final long serialVersionUID = 1L;

	/**
	 * Creates the end of a search.
	 */
	SearchStop()
	{
		super("the search found what refuses the resume");
	}
}
