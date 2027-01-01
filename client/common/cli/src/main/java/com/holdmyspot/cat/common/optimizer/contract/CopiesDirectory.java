package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;

/**
 * Locates the directory beside a copy of a project that holds the files that the copy's symbolic links lead to outside
 * the copy.
 */
public final class CopiesDirectory
{
	/**
	 * Returns the directory that holds the files that a copy's symbolic links lead to outside the copy.
	 *
	 * @param copy the directory that holds a copy of a project
	 * @return the directory beside the copy, whose name begins with the copy's name; it need not exist
	 * @throws NullPointerException if {@code copy} is null
	 */
	public static Path beside(Path copy)
	{
		requireThat(copy, "copy").isNotNull();
		return copy.resolveSibling(copy.getFileName() + "-copies");
	}

	/**
	 * Prevents instantiation.
	 */
	private CopiesDirectory()
	{
	}
}
