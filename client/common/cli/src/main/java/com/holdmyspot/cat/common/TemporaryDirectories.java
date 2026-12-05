package com.holdmyspot.cat.common;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Owns temporary directories created during one operation and recursively deletes them when closed.
 * <p>
 * Use this class in a try-with-resources block, adding each directory with {@link #add(Path)}.
 */
public final class TemporaryDirectories implements AutoCloseable
{
	private final List<Path> directories = new ArrayList<>();

	/**
	 * Creates an empty temporary-directory cleanup scope.
	 */
	public TemporaryDirectories()
	{
	}

	/**
	 * Adds a directly created temporary directory for removal when this scope closes.
	 *
	 * @param directory the directly created directory
	 * @return {@code directory}
	 */
	public Path add(Path directory)
	{
		assert directory != null;
		directories.add(directory);
		return directory;
	}

	/**
	 * Removes registered directories in reverse registration order.
	 *
	 * @throws IOException if a directory cannot be removed
	 */
	@Override
	public void close() throws IOException
	{
		for (int index = directories.size() - 1; index >= 0; --index)
			deleteRecursively(directories.get(index));
	}

	/**
	 * Deletes every file and directory below a directory and keeps the directory itself, at the same path. A directory
	 * that does not exist stays absent. Symbolic links are deleted, not followed, and read-only files and directories are
	 * deleted as {@link #deleteRecursively(Path)} deletes them. A path that is not a directory, such as a symbolic link
	 * to one, is deleted as {@link #deleteRecursively(Path)} deletes it.
	 *
	 * @param directory the directory to empty
	 * @throws IOException if an entry cannot be deleted; the entries that were deleted stay deleted
	 */
	public static void deleteContents(Path directory) throws IOException
	{
		assert directory != null;
		if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
		{
			deleteRecursively(directory);
			return;
		}
		// Removing an entry needs the right to write its directory
		if (PortableFiles.isReadOnly(directory))
			PortableFiles.clearReadOnly(directory);
		List<Path> entries;
		try (Stream<Path> listed = Files.list(directory))
		{
			entries = listed.toList();
		}
		for (Path entry : entries)
			deleteRecursively(entry);
	}

	/**
	 * Deletes a directory and every file and directory below it. Symbolic links are deleted, not followed, so files
	 * outside the directory are never deleted. Read-only files, such as Git's object files, and read-only directories
	 * are deleted too.
	 *
	 * @param directory the directory to delete
	 * @throws IOException if the directory cannot be deleted
	 */
	public static void deleteRecursively(Path directory) throws IOException
	{
		assert directory != null;
		if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS))
			return;
		Files.walkFileTree(directory, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path visitedDirectory, BasicFileAttributes attributes)
				throws IOException
			{
				// Removing an entry needs the right to write its directory
				if (PortableFiles.isReadOnly(visitedDirectory))
					PortableFiles.clearReadOnly(visitedDirectory);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				try
				{
					Files.delete(file);
				}
				catch (AccessDeniedException e)
				{
					// Windows refuses to delete a file whose read-only attribute is set
					if (attributes.isSymbolicLink() || !PortableFiles.clearReadOnly(file))
						throw e;
					Files.delete(file);
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path visitedDirectory, IOException failure) throws IOException
			{
				if (failure != null)
					throw failure;
				Files.delete(visitedDirectory);
				return FileVisitResult.CONTINUE;
			}
		});
	}
}
