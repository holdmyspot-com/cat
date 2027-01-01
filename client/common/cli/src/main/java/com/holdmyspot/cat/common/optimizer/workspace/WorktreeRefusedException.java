package com.holdmyspot.cat.common.optimizer.workspace;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;

/**
 * Thrown when an operation on the registration of a campaign's optimization worktree is refused before it changes
 * anything, such as when no request server serves the session that would have to carry it out. The message says why
 * and what the user can do.
 */
public final class WorktreeRefusedException extends IOException
{
	private static final long serialVersionUID = 1L;

	/**
	 * Creates an exception.
	 *
	 * @param message why the operation is refused and what the user can do
	 */
	public WorktreeRefusedException(String message)
	{
		super(message);
	}

	/**
	 * Creates an exception for a refusal that a failure led to.
	 *
	 * @param message why the operation is refused and what the user can do
	 * @param cause   the failure that led to the refusal
	 * @throws NullPointerException if any of the arguments are null
	 */
	public WorktreeRefusedException(String message, Throwable cause)
	{
		super(message, cause);
		requireThat(message, "message").isNotNull();
		requireThat(cause, "cause").isNotNull();
	}
}
