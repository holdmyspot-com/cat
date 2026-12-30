package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The denied reads of a launch that only CAT's own options name. They add to what the session may not read and are no
 * launch denials, so the session still reads what the launch gives it from inside them, such as its evidence.
 * <p>
 * Only {@code folders} also open what another denial covers, because a session request can name the other paths, and
 * nothing that a request names may loosen a denial.
 *
 * @param paths   the paths that {@code --cat-deny-read} or {@code --cat-folder-deny-read} names and that no
 *   {@code --deny-read} names
 * @param folders the entries of {@code paths} that {@code --cat-folder-deny-read} names
 */
public record CatDenials(List<Path> paths, List<Path> folders)
{
	/**
	 * The denials of a launch that names none of CAT's.
	 */
	public static final CatDenials NONE = new CatDenials(List.of(), List.of());

	/**
	 * Creates the denials.
	 *
	 * @param paths   the paths that {@code --cat-deny-read} or {@code --cat-folder-deny-read} names and that no
	 *   {@code --deny-read} names
	 * @param folders the entries of {@code paths} that {@code --cat-folder-deny-read} names
	 * @throws NullPointerException     if {@code paths} or {@code folders} are null or contain null
	 * @throws IllegalArgumentException if {@code folders} holds a path that {@code paths} does not
	 */
	public CatDenials
	{
		requireThat(paths, "paths").isNotNull();
		requireThat(folders, "folders").isNotNull();
		paths = List.copyOf(paths);
		folders = List.copyOf(folders);
		if (!paths.containsAll(folders))
		{
			throw new IllegalArgumentException("Each of CAT's folder denials must be one of its denials: " + folders +
				" is not all in " + paths);
		}
	}

	/**
	 * Returns these denials without the paths that the launch also denies on its caller's behalf.
	 *
	 * @param named the paths that the launch denies on its caller's behalf
	 * @return the denials without {@code named}
	 */
	CatDenials without(List<Path> named)
	{
		List<Path> remainingPaths = new ArrayList<>(paths);
		remainingPaths.removeAll(named);
		List<Path> remainingFolders = new ArrayList<>(folders);
		remainingFolders.removeAll(named);
		return new CatDenials(remainingPaths, remainingFolders);
	}
}
