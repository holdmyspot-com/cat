package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * What a session's copies leave out because of the paths that its launch denies reading, as
 * {@link NestedSessionManager#findCopyDenials} finds it once for a launch.
 */
public final class CopyDenials
{
	/**
	 * What the copies of a launch that denies nothing leave out.
	 */
	public static final CopyDenials NONE = new CopyDenials(Set.of(), Set.of());
	private final Set<Path> denied;
	private final Set<Path> gitData;

	/**
	 * Creates the exclusions of a launch.
	 *
	 * @param denied  the denied paths inside the folders that the session's copies are made from, as they lie below the
	 *                folders' real paths
	 * @param gitData the files and folders of Git data that the copies leave out
	 * @throws NullPointerException if any argument is null or contains null
	 */
	CopyDenials(Set<Path> denied, Set<Path> gitData)
	{
		requireThat(denied, "denied").isNotNull();
		requireThat(gitData, "gitData").isNotNull();
		this.denied = Set.copyOf(denied);
		this.gitData = Set.copyOf(gitData);
	}

	/**
	 * Returns the denied paths that lie inside a folder.
	 *
	 * @param realFolder the folder's real path
	 * @return the paths below {@code realFolder}, without the folder itself
	 */
	List<Path> findDeniedBelow(Path realFolder)
	{
		return denied.stream().filter(path -> path.startsWith(realFolder) && !path.equals(realFolder)).sorted().
			toList();
	}

	/**
	 * Returns the files and folders of Git data that the copies leave out.
	 *
	 * @return the paths
	 */
	Set<Path> gitData()
	{
		return gitData;
	}
}
