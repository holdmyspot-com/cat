package com.holdmyspot.cat.common.runner;

import java.io.IOException;

/**
 * Why a search of a session's repository cannot tell what the repository holds, in words that CAT chose. The message
 * holds nothing that a program printed after reading the repository.
 */
final class SearchRefusal extends IOException
{
	private static final long serialVersionUID = 1L;

	/**
	 * Creates the refusal.
	 *
	 * @param reason what failed, as a phrase without a period
	 */
	SearchRefusal(String reason)
	{
		super(reason);
	}

	/**
	 * Creates the refusal that a failed file operation caused.
	 *
	 * @param reason what failed, as a phrase without a period
	 * @param cause  the failed file operation
	 */
	SearchRefusal(String reason, IOException cause)
	{
		super(reason, cause);
	}
}
