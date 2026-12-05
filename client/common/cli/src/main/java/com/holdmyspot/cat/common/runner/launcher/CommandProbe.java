package com.holdmyspot.cat.common.runner.launcher;

import java.nio.file.Path;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The outcome of the sandbox probe that a command of the parent session ran before it asked for a child: the command
 * tried to create a file in a folder that the parent's sandbox denies its commands, and the request server looked for
 * that file when it took the request.
 *
 * @param folder  the absolute folder in which the command created its file
 * @param written {@code true} if the file held the value that the request carries, so that no sandbox kept the command
 *                from writing the folder; {@code false} if it was missing or held anything else
 */
public record CommandProbe(Path folder, boolean written)
{
	/**
	 * Creates an outcome.
	 *
	 * @param folder  the absolute folder in which the command created its file
	 * @param written {@code true} if the file held the value that the request carries
	 * @throws NullPointerException     if {@code folder} is null
	 * @throws IllegalArgumentException if {@code folder} is not absolute
	 */
	public CommandProbe
	{
		requireThat(folder, "folder").isNotNull().isAbsolute();
	}
}
