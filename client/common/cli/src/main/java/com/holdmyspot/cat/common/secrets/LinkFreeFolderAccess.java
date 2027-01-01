package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.LinkFreeFolder;
import com.holdmyspot.cat.common.Waiting;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Exposes how {@link LinkFreeFolder} creates folders, writes files and deletes entries step by step, and how it reaches
 * entries by path, to the tests of CAT's modules.
 */
public interface LinkFreeFolderAccess
{
	/**
	 * Writes a file as {@link LinkFreeFolder#createIfMissing(Path, byte[])} does, running one action between the creation
	 * of the empty file and the check of it, and another between the writing of the complete file and the naming of it.
	 *
	 * @param folder       the access to the project's files
	 * @param file         a file below the project
	 * @param content      the file's content
	 * @param afterCreate  receives the path of the empty file that was created
	 * @param beforeNaming receives the path of the complete file that is about to get the name of {@code file}; not
	 *                     called where the file is created under that name
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be written
	 */
	void createIfMissing(LinkFreeFolder folder, Path file, byte[] content, Consumer<Path> afterCreate,
		Consumer<Path> beforeNaming) throws IOException;

	/**
	 * Creates an empty file unless a file exists, running an action after the file is created.
	 *
	 * @param folder      the access to the project's files
	 * @param file        a file below the project
	 * @param afterCreate the action that runs after the file is created
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be created
	 */
	void createEmptyIfMissing(LinkFreeFolder folder, Path file, Runnable afterCreate) throws IOException;

	/**
	 * Creates the access to a project's files that reaches every entry by path, as on a file system that cannot reach
	 * entries relative to an open folder.
	 *
	 * @param projectRoot the project folder
	 * @param waiting     how a write waits between its attempts to replace a file that another process holds open
	 * @return the access
	 * @throws NullPointerException if any argument is null
	 */
	LinkFreeFolder newByPath(Path projectRoot, Waiting waiting);

	/**
	 * Creates the access to a project's files that reaches every entry by path and gives a complete file its name with a
	 * hard link, as on Windows.
	 *
	 * @param projectRoot the project folder
	 * @param waiting     how a write waits between its attempts to replace a file that another process holds open
	 * @return the access
	 * @throws NullPointerException if any argument is null
	 */
	LinkFreeFolder newByPathNamingByHardLink(Path projectRoot, Waiting waiting);

	/**
	 * Creates a folder as {@link LinkFreeFolder#createFolder(Path)} does, running an action before each folder below the
	 * project is opened.
	 *
	 * @param folder     the access to the project's files
	 * @param created    a folder below the project
	 * @param beforeOpen receives the path of each folder that is about to be opened
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the folder cannot be created
	 */
	void createFolder(LinkFreeFolder folder, Path created, Consumer<Path> beforeOpen) throws IOException;

	/**
	 * Deletes an entry as {@link LinkFreeFolder#deleteRecursively(Path)} does, running an action before each folder below
	 * the project is opened.
	 *
	 * @param folder     the access to the project's files
	 * @param entry      an entry below the project
	 * @param beforeOpen receives the path of each folder that is about to be opened
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the entry cannot be deleted
	 */
	void deleteRecursively(LinkFreeFolder folder, Path entry, Consumer<Path> beforeOpen) throws IOException;

	/**
	 * Changes a file without writing into it, as CAT changes a project's {@code .gitignore}, running one action between
	 * the check of the file and its read, and another between the creation of the new empty file and the check of it. A
	 * file that is missing is read as empty.
	 *
	 * @param folder      the access to the project's files
	 * @param file        a file below the project
	 * @param change      returns the new content for the current one, or empty to leave the file as it is
	 * @param afterCheck  the action that runs after the file is checked
	 * @param afterCreate receives the path of the empty file that was created
	 * @return {@code true} if the file was replaced
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the entry is not a regular file, or if the file cannot be read or replaced
	 */
	boolean rewrite(LinkFreeFolder folder, Path file, Function<byte[], Optional<byte[]>> change, Runnable afterCheck,
		Consumer<Path> afterCreate) throws IOException;
}
