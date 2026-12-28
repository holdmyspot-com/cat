package com.holdmyspot.cat.common.runner.login;

import java.io.IOException;
import java.io.Serial;

/**
 * Thrown when {@link CodexLoginService} has no folder for its socket that the commands of the session that runs the
 * server cannot change. The message names each folder that it tried and why it refused it, and says how to fix it.
 */
public final class LoginFolderRefusal extends IOException
{
	@Serial
	private static final long serialVersionUID = 0L;

	/**
	 * Creates a refusal.
	 *
	 * @param message the reason
	 */
	LoginFolderRefusal(String message)
	{
		super(message);
	}

	/**
	 * Creates a refusal.
	 *
	 * @param message the reason
	 * @param cause   the failure that keeps the service from telling whether a folder qualifies
	 */
	LoginFolderRefusal(String message, Throwable cause)
	{
		super(message, cause);
	}
}
