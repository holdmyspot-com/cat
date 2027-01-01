package com.holdmyspot.cat.common;

import java.io.IOException;
import java.io.Serial;

/**
 * Reports that a link stands, or has stood, where CAT was about to write or delete, and that CAT neither writes through
 * it, deletes through it nor removes it. The message names the link, or the entry that a link took CAT's write away
 * from, and is meant for the user.
 */
public class LinkRefusedException extends IOException
{
	@Serial
	private static final long serialVersionUID = 1L;

	/**
	 * Creates the exception.
	 *
	 * @param message what stands where, for the user
	 */
	LinkRefusedException(String message)
	{
		super(message);
	}

	/**
	 * Creates the exception for a link that a failed operation revealed.
	 *
	 * @param message what stands where, for the user
	 * @param cause   the failure of the operation
	 */
	LinkRefusedException(String message, Throwable cause)
	{
		super(message, cause);
	}
}
