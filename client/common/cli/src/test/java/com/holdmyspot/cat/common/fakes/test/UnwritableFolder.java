package com.holdmyspot.cat.common.fakes.test;

import com.holdmyspot.cat.common.PortableFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Makes a folder a place where nothing can be created, as a read-only mount is to the commands of a sandboxed session.
 * <p>
 * <b>Thread Safety:</b> This class is stateless.
 */
public final class UnwritableFolder
{
	/**
	 * Prevents instantiation.
	 */
	private UnwritableFolder()
	{
	}

	/**
	 * Makes a folder a place where nothing can be created. On a file system with POSIX permissions the folder is
	 * read-only. On Windows, where a directory's read-only attribute keeps nothing out, a file takes the folder's place,
	 * so that nothing can be created below it either. A cleanup that clears read-only attributes can still delete it.
	 *
	 * @param folder the folder, which is created if it does not exist
	 * @throws IOException if the folder cannot be made unwritable
	 */
	public static void create(Path folder) throws IOException
	{
		Files.createDirectories(folder);
		if (PortableFiles.hasModes(folder))
		{
			PortableFiles.setReadOnly(folder);
			return;
		}
		Files.delete(folder);
		Files.writeString(folder, "A file where the folder was");
	}
}
