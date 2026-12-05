package com.holdmyspot.cat.common.test;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.stream.Stream;

import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Verifies that {@link TemporaryDirectories} deletes symbolic links rather than the files they point to, and deletes
 * read-only files.
 */
public final class TemporaryDirectoriesTest
{
	/**
	 * Creates the test fixture.
	 */
	public TemporaryDirectoriesTest()
	{
	}

	/**
	 * Verifies that a symbolic link whose target does not exist is deleted rather than skipped as missing.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void deletesDanglingLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("temporary-directories-"));
			Path link = Files.createSymbolicLink(root.resolve("link"), root.resolve("missing"));

			TemporaryDirectories.deleteRecursively(link);

			requireThat(Files.exists(link, LinkOption.NOFOLLOW_LINKS), "linkExists").isFalse();
		}
	}

	/**
	 * Verifies that deleting a directory that contains a symbolic link to another directory deletes the link and leaves
	 * the other directory's files in place.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void keepsLinkedDirectory() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("temporary-directories-"));
			Path outside = Files.createDirectories(root.resolve("outside"));
			Path kept = Files.writeString(outside.resolve("kept.txt"), "kept");
			Path deleted = Files.createDirectories(root.resolve("deleted"));
			Files.createSymbolicLink(deleted.resolve("link"), outside);

			TemporaryDirectories.deleteRecursively(deleted);

			requireThat(Files.exists(deleted, LinkOption.NOFOLLOW_LINKS), "deletedExists").isFalse();
			requireThat(Files.readString(kept), "kept").isEqualTo("kept");
		}
	}

	/**
	 * Verifies that emptying a directory deletes its files, subdirectories with their read-only files, and links without
	 * following them, keeps the directory itself and leaves a missing directory missing.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void emptiesDirectoryAndKeepsIt() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("temporary-directories-"));
			Path outside = Files.createDirectories(root.resolve("outside"));
			Path kept = Files.writeString(outside.resolve("kept.txt"), "kept");
			Path emptied = Files.createDirectories(root.resolve("emptied"));
			Files.writeString(emptied.resolve("file.txt"), "file");
			Path nested = Files.createDirectories(emptied.resolve("nested/deeper"));
			Path readOnly = Files.writeString(nested.resolve("object"), "object");
			PortableFiles.setReadOnly(readOnly);
			Files.createSymbolicLink(emptied.resolve("link"), outside);

			TemporaryDirectories.deleteContents(emptied);
			TemporaryDirectories.deleteContents(root.resolve("missing"));

			requireThat(emptied, "emptied").isDirectory();
			try (Stream<Path> entries = Files.list(emptied))
			{
				requireThat(entries.toList(), "entries").isEmpty();
			}
			requireThat(Files.readString(kept), "kept").isEqualTo("kept");
			requireThat(Files.exists(root.resolve("missing"), LinkOption.NOFOLLOW_LINKS), "missingExists").isFalse();
		}
	}

	/**
	 * Verifies that a read-only file, such as a Git object file, is deleted on every file system, including Windows,
	 * which refuses to delete a file whose read-only attribute is set.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void deletesReadOnlyFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("temporary-directories-"));
			Path deleted = Files.createDirectories(root.resolve("deleted"));
			Path file = Files.writeString(deleted.resolve("object"), "content");
			if (PortableFiles.hasModes(file))
				PortableFiles.setMode(file, PosixFilePermissions.fromString("r--r--r--"));
			else
				Files.setAttribute(file, "dos:readonly", true);

			TemporaryDirectories.deleteRecursively(deleted);

			requireThat(Files.exists(deleted, LinkOption.NOFOLLOW_LINKS), "deletedExists").isFalse();
		}
	}
}
