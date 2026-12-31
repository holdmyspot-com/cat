package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * What the paths that a launch denies reading change about the copies of its session: what the copies leave out, and
 * whether they may walk into a junction. {@link NestedSessionManager#findCopyDenials} finds this once for a launch.
 */
public final class CopyDenials
{
	/**
	 * The copies of a launch that denies nothing: they leave nothing out for a denial and walk into junctions.
	 */
	public static final CopyDenials NONE = new CopyDenials(Set.of(), Set.of(), ProjectTree.JunctionPolicy.FOLLOW,
		false);
	private final Set<Path> denied;
	private final Set<Path> gitData;
	private final ProjectTree.JunctionPolicy junctionPolicy;
	private final boolean filtersGitData;

	/**
	 * Creates the exclusions of a launch.
	 *
	 * @param denied         the denied paths inside the folders that the session's copies are made from, as they lie
	 *                       below the folders' real paths
	 * @param gitData        the files and folders of Git data that the copies leave out
	 * @param junctionPolicy what the copies do at a junction
	 * @param filtersGitData indicates whether the folders that the copies are made from were searched for Git data to
	 *                       leave out
	 * @throws NullPointerException if any argument is null or contains null
	 */
	CopyDenials(Set<Path> denied, Set<Path> gitData, ProjectTree.JunctionPolicy junctionPolicy, boolean filtersGitData)
	{
		requireThat(denied, "denied").isNotNull();
		requireThat(gitData, "gitData").isNotNull();
		requireThat(junctionPolicy, "junctionPolicy").isNotNull();
		this.denied = Set.copyOf(denied);
		this.gitData = Set.copyOf(gitData);
		this.junctionPolicy = junctionPolicy;
		this.filtersGitData = filtersGitData;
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

	/**
	 * Returns what the copies do at a junction.
	 *
	 * @return the policy
	 */
	ProjectTree.JunctionPolicy junctionPolicy()
	{
		return junctionPolicy;
	}

	/**
	 * Indicates whether the folders that the copies are made from were searched for Git data to leave out.
	 *
	 * @return {@code true} if they were, so that the copies hold none of the Git data that {@link #gitData()} lists
	 */
	boolean filtersGitData()
	{
		return filtersGitData;
	}
}
