package com.holdmyspot.cat.common.optimizer.contract;

/**
 * A prompt test's workspace, another of its files or folders, or a draft directory exceeds a limit on its size or
 * shape. Unlike a workspace that is refused for what it holds, one that exceeds a limit was not read whole, so what its
 * links reach is unknown.
 */
public final class WorkspaceLimitException extends ScenarioFormatException
{
	private static final long serialVersionUID = 1L;

	/**
	 * Creates an exception.
	 *
	 * @param message the path that reaches the limit, the limit and how to stay within it
	 */
	WorkspaceLimitException(String message)
	{
		super(message);
	}
}
