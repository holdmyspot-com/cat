package com.holdmyspot.cat.common.runner;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/**
 * The file that a launch names with {@code --output}, which receives the session's transcript. A sandboxed session that
 * can write the file's folder can plant a link at the path, which would lead the process that writes the transcript to
 * overwrite or create another file. No operation of this class follows a link at the file's path or writes a file that
 * already lies there.
 */
final class OutputTranscript
{
	/**
	 * Prevents instantiation.
	 */
	private OutputTranscript()
	{
	}

	/**
	 * Removes the regular file that lies where a transcript goes, if any, so that a new transcript can take its place.
	 * Only that directory entry is removed: the file's content stays under the file's other names.
	 *
	 * @param path the transcript's path
	 * @throws IOException if a link, a folder or another entry that is no regular file lies at {@code path}, which stays
	 *                     as it is, or if the file cannot be removed
	 */
	static void removeEarlier(Path path) throws IOException
	{
		requireReplaceable(path);
		Files.deleteIfExists(path);
	}

	/**
	 * Requires that a transcript can take a path: nothing lies there, or a regular file does.
	 *
	 * @param path the transcript's path
	 * @throws IOException if a link, a folder or another entry that is no regular file lies at {@code path}, or the entry
	 *                     there cannot be read
	 */
	static void requireReplaceable(Path path) throws IOException
	{
		BasicFileAttributes attributes;
		try
		{
			attributes = Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS);
		}
		catch (NoSuchFileException _)
		{
			return;
		}
		if (attributes.isRegularFile())
			return;
		String found;
		if (attributes.isSymbolicLink())
			found = "a symbolic link";
		else if (attributes.isDirectory())
			found = "a folder";
		else
			found = "neither a regular file nor a folder";
		throw new IOException("A transcript replaces only a regular file, and " + path + " is " + found +
			". Remove it, or name another path.");
	}

	/**
	 * Creates the transcript where nothing lies.
	 *
	 * @param path the transcript's path, whose parent folder exists
	 * @return the stream of the new, empty transcript
	 * @throws IOException if something already lies at {@code path}, a link to nothing included, or the file cannot be
	 *                     created
	 */
	static OutputStream create(Path path) throws IOException
	{
		try
		{
			return Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
		}
		catch (FileAlreadyExistsException e)
		{
			throw new IOException("CAT creates the bridge transcript itself, and something already lies there: " + path, e);
		}
	}
}
