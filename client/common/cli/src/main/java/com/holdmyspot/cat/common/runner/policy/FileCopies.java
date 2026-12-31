package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.COPY_ATTRIBUTES;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * Copies files that a sandboxed session may change while CAT copies them.
 */
public final class FileCopies
{
	/**
	 * Prevents instantiation.
	 */
	private FileCopies()
	{
	}

	/**
	 * Copies a regular file with its attributes. It follows no link: a caller lists a folder before it copies each
	 * file, and an entry that has become a link to another file since then is refused rather than read.
	 *
	 * @param file   the file
	 * @param target the copy, which does not exist
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if {@code file} is not a regular file, or cannot be copied
	 */
	public static void copy(Path file, Path target) throws IOException
	{
		requireThat(file, "file").isNotNull();
		requireThat(target, "target").isNotNull();
		if (!Files.readAttributes(file, BasicFileAttributes.class, NOFOLLOW_LINKS).isRegularFile())
		{
			throw new IOException(file + " is not a regular file: it is a symbolic link or a special file, so CAT does not " +
				"copy it");
		}
		// A file that becomes a link after the check is copied as a link, whose target is not read
		Files.copy(file, target, COPY_ATTRIBUTES, NOFOLLOW_LINKS);
	}
}
