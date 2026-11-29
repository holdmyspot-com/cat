package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;

/**
 * Thrown when the harness's own record of a session does not give the session's project folder: the record is missing,
 * is held by more than one file, or names no usable folder. The message names the session and the store that was
 * checked.
 */
public final class SessionRecordException extends IOException
{
	@java.io.Serial
	private static final long serialVersionUID = 1L;

	/**
	 * Creates an exception.
	 *
	 * @param message what is wrong with the record, naming the session and the store that was checked
	 * @throws NullPointerException if {@code message} is null
	 */
	public SessionRecordException(String message)
	{
		super(message);
		requireThat(message, "message").isNotNull();
	}
}
