package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * A folder that a session's copies are made from, with the paths that name it.
 *
 * @param real    the folder's real path
 * @param aliases the absolute paths that name the folder or, for a copy that a requested session is made from, the
 *   folder that it is a copy of
 */
record SourceFolder(Path real, List<Path> aliases)
{
	/**
	 * Creates the folder.
	 *
	 * @throws NullPointerException if {@code real} or {@code aliases} are null, or {@code aliases} contains null
	 */
	SourceFolder
	{
		requireThat(real, "real").isNotNull();
		requireThat(aliases, "aliases").isNotNull();
		aliases = List.copyOf(aliases);
	}

	/**
	 * Returns where a path lies inside the folder.
	 *
	 * @param path an absolute, normalized path
	 * @return the path relative to the folder, or an empty {@code Optional} if the path does not lie inside it, the
	 *   folder itself included
	 * @throws NullPointerException if {@code path} is null
	 */
	Optional<Path> findRelative(Path path)
	{
		requireThat(path, "path").isNotNull();
		for (Path alias : aliases)
		{
			if (path.startsWith(alias) && !path.equals(alias))
				return Optional.of(alias.relativize(path));
		}
		return Optional.empty();
	}
}
