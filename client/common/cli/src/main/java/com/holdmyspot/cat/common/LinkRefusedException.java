package com.holdmyspot.cat.common;

import java.io.IOException;
import java.io.Serial;

/**
 * Reports that a link stands where CAT was about to write, and that CAT neither writes through it nor removes it. The
 * message names the link and is meant for the user.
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
}
