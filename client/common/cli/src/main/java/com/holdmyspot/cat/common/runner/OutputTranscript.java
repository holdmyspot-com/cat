package com.holdmyspot.cat.common.runner;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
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
 * overwrite or create another file. No operation of this class follows a link at the file's path, or writes a file that
 * already lies there other than the null device, which discards what is written to it.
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
	 * Opens the stream that receives a launch's transcript. When {@code path} is {@code /dev/null} and that entry is a
	 * device rather than a link, the transcript is written to the device, which stays. Otherwise the regular file that
	 * lies at {@code path}, if any, is removed, and the transcript goes into a new file there. Only that directory entry
	 * is removed: the earlier file's content stays under the file's other names.
	 *
	 * @param path the transcript's path, whose parent folder exists
	 * @return the stream of the transcript
	 * @throws IOException if a link, a folder or another entry that is neither a regular file nor the null device lies at
	 *                     {@code path}, which stays as it is, or if the file there cannot be removed or the transcript
	 *                     cannot be opened
	 */
	static OutputStream open(Path path) throws IOException
	{
		// Removing the null device would break every program that opens it
		if (isNullDevice(path))
			return Files.newOutputStream(path, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
		requireUsable(path);
		Files.deleteIfExists(path);
		return create(path);
	}

	/**
	 * Requires that a launch's transcript can go to a path: nothing lies there, a regular file does, or the path is
	 * {@code /dev/null} and that entry is a device.
	 *
	 * @param path the transcript's path
	 * @throws IOException if a link, a folder or another entry that is neither a regular file nor the null device lies at
	 *                     {@code path}, or the entry there cannot be read
	 */
	static void requireUsable(Path path) throws IOException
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
		if (attributes.isRegularFile() || isNullDevice(path))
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
	 * Requires that the transcript of a launch that names a receipt is kept: the launch's receipt retains its transcript,
	 * which the null device would discard.
	 *
	 * @param path    the file that {@code --output} names, or null when the launch names none
	 * @param receipt the file that {@code --receipt} names, or null when the launch names none
	 * @throws InvalidArgumentsException if {@code receipt} is not null, and {@code path} is {@code /dev/null} and that
	 *                                   entry is a device
	 * @throws UncheckedIOException      if the entry at {@code path} cannot be read
	 */
	static void requireKeptForReceipt(Path path, Path receipt)
	{
		try
		{
			if (receipt != null && path != null && isNullDevice(path))
			{
				throw new InvalidArgumentsException("--receipt cannot be used with --output " + path + ", which " +
					"discards the transcript that a receipt retains. Name a file with --output, or leave out --receipt.");
			}
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Indicates whether a path is the null device.
	 *
	 * @param path the transcript's path
	 * @return {@code true} if {@code path} is {@code /dev/null} and that entry is a device, not a link
	 * @throws IOException if the entry cannot be read
	 */
	private static boolean isNullDevice(Path path) throws IOException
	{
		return path.equals(RequestArchive.NULL_DEVICE) && Files.exists(path, NOFOLLOW_LINKS) &&
			Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS).isOther();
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
