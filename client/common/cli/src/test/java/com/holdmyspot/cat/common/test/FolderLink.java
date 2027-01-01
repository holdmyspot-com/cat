package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The ways in which a path can lead from one folder to another.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public enum FolderLink
{
	/**
	 * A symbolic link.
	 */
	SYMBOLIC_LINK,
	/**
	 * A Windows junction, which only Windows can create.
	 */
	JUNCTION;

	/**
	 * Creates a link to a folder.
	 *
	 * @param link   the link, which must not exist
	 * @param target the folder that the link leads to, named by its absolute path
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the link cannot be created
	 */
	public void create(Path link, Path target) throws IOException
	{
		requireThat(link, "link").isNotNull();
		requireThat(target, "target").isNotNull();
		switch (this)
		{
			case SYMBOLIC_LINK -> Files.createSymbolicLink(link, target);
			case JUNCTION -> WindowsJunctions.create(link, target);
		}
	}

	/**
	 * Moves a folder away and puts a link of this kind in its place, as a process can do while another one uses the
	 * folder.
	 *
	 * @param folder the folder
	 * @param moved  where to move it
	 * @param target the folder that the link leads to, named by its absolute path
	 * @throws NullPointerException if any argument is null
	 * @throws UncheckedIOException if the folder cannot be moved or the link cannot be created
	 */
	public void swapIn(Path folder, Path moved, Path target)
	{
		requireThat(folder, "folder").isNotNull();
		requireThat(moved, "moved").isNotNull();
		requireThat(target, "target").isNotNull();
		try
		{
			Files.move(folder, moved);
			create(folder, target);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}
}
