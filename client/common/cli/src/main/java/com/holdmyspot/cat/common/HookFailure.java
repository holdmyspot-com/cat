package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.FileSystemException;
import tools.jackson.core.JacksonException;

/**
 * Describes why a hook failed, for the notice that the user is shown and for the host's diagnostics.
 */
public final class HookFailure
{
	/**
	 * Prevents instantiation.
	 */
	private HookFailure()
	{
	}

	/**
	 * Returns the cause of a failure.
	 * <p>
	 * The cause is the failure's message when the message states it: the message of an {@link IOException} other than a
	 * {@link FileSystemException}, whose message can be a path alone, of an {@link IllegalArgumentException} or of a
	 * {@link JacksonException}. The cause of every other failure, and of a failure without a message, also names the
	 * failure's type, as {@link Throwable#toString()} does.
	 *
	 * @param failure the failure
	 * @return the cause
	 * @throws NullPointerException if {@code failure} is null
	 */
	public static String describe(Exception failure)
	{
		requireThat(failure, "failure").isNotNull();
		String message = failure.getMessage();
		boolean messageStatesCause = message != null &&
			(failure instanceof IOException && !(failure instanceof FileSystemException) ||
				failure instanceof IllegalArgumentException || failure instanceof JacksonException);
		if (messageStatesCause)
			return message;
		return failure.toString();
	}
}
