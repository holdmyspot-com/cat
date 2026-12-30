package com.holdmyspot.cat.common.optimizer.contract;

import java.nio.file.FileSystemException;

/**
 * Thrown when the workspace files of one test case, with its values and generated content filled in, hold more bytes
 * than the limit, so that they are not written whole. The prompt test's author can correct this, so a caller reports it
 * as a problem of the test.
 */
public final class FilledWorkspaceLimitException extends FileSystemException
{
	private static final long serialVersionUID = 1L;

	/**
	 * Creates an exception.
	 *
	 * @param reason why the workspace files are not written, naming the file whose writing passes the limit; it is the
	 *               whole message
	 */
	FilledWorkspaceLimitException(String reason)
	{
		super(null, null, reason);
	}
}
