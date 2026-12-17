package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;

/**
 * Signals that a {@link ParallelWindow} started no further piece of work because a piece of work failed in a way that
 * stops the whole window. The failure that stopped the window is the cause.
 */
public final class WindowStoppedException extends IOException
{
	private static final long serialVersionUID = 1L;

	/**
	 * Creates the exception.
	 *
	 * @param cause the failure that stopped the window
	 * @throws NullPointerException if {@code cause} is null
	 */
	public WindowStoppedException(IOException cause)
	{
		super("No further work started after this failure: " +
			requireThat(cause, "cause").isNotNull().getValue().getMessage(), cause);
	}
}
