package com.holdmyspot.cat.common.optimizer.contract;

import java.nio.file.FileAlreadyExistsException;

/**
 * Thrown when a test case's workspace file cannot be placed because the workspace already holds a path that the file
 * needs. The prompt test's author can correct this, so a caller reports it to the author instead of treating it as a
 * failure to read or write files.
 */
public final class WorkspaceCollisionException extends FileAlreadyExistsException
{
	private static final long serialVersionUID = 1L;

	/**
	 * Creates an exception.
	 *
	 * @param path   the path, relative to the workspace, that the workspace holds
	 * @param reason why the workspace file cannot be placed
	 */
	public WorkspaceCollisionException(String path, String reason)
	{
		super(path, null, reason);
	}
}
