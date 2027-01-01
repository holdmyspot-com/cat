package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.LinkFreeFolder;
import com.holdmyspot.cat.common.Waiting;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Exposes how {@link LinkFreeFolder} creates a file step by step, and how it reaches entries by path, to the tests of
 * CAT's modules.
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
}
