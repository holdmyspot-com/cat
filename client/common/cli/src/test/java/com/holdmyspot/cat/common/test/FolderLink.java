package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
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
}
