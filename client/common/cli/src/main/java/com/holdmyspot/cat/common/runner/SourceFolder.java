package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A folder that a session's copies are made from, with the paths that name it.
 *
 * @param real        the folder's real path
 * @param aliases     the absolute paths that name the folder or, for a copy that a requested session is made from, the
 *   folder that it is a copy of
 * @param neverCopied the files and folders below {@code real} that the copy of this folder never takes from it
 */
record SourceFolder(Path real, List<Path> aliases, Set<Path> neverCopied)
{
	/**
	 * Creates the folder.
	 *
	 * @param real        the folder's real path
	 * @param aliases     the absolute paths that name the folder or, for a copy that a requested session is made from,
	 *                    the folder that it is a copy of
	 * @param neverCopied the files and folders below {@code real} that the copy of this folder never takes from it
	 * @throws NullPointerException if any argument is null, or {@code aliases} or {@code neverCopied} contain null
	 */
	SourceFolder
	{
		requireThat(real, "real").isNotNull();
		requireThat(aliases, "aliases").isNotNull();
		requireThat(neverCopied, "neverCopied").isNotNull();
		aliases = List.copyOf(aliases);
		neverCopied = Set.copyOf(neverCopied);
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

	/**
	 * Indicates whether the copy of this folder never takes a path from it.
	 *
	 * @param path a path below the folder's real path
	 * @return {@code true} if the path is, or lies below, one of {@link #neverCopied()}
	 * @throws NullPointerException if {@code path} is null
	 */
	boolean isNeverCopied(Path path)
	{
		requireThat(path, "path").isNotNull();
		return neverCopied.stream().anyMatch(path::startsWith);
	}

	/**
	 * Indicates whether a denial of a path is ignored for the copy of this folder: the copy never takes the path, and the
	 * path does not lie in the folder's {@code .git}. A denial in {@code .git} counts although the copy never takes it,
	 * because a file or folder that the copy does take can hold the same Git data.
	 *
	 * @param path a path below the folder's real path
	 * @return {@code true} if it is ignored
	 * @throws NullPointerException if {@code path} is null
	 */
	boolean isDenialIgnored(Path path)
	{
		requireThat(path, "path").isNotNull();
		return isNeverCopied(path) && !path.startsWith(real.resolve(".git"));
	}
}
