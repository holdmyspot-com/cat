package com.holdmyspot.cat.common.optimizer.inventory;

import com.holdmyspot.cat.common.PortablePaths;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

/**
 * The regression scenario files and links that a delivery writes beside the candidate, planned against the fork
 * baseline like the candidate's own files.
 *
 * @param files              the content of each file, keyed by its path relative to the base worktree
 * @param links              the target of each symbolic link, relative to the link's directory, keyed by the link's
 *                           path relative to the base worktree
 * @param createdDirectories the directories, relative to the base worktree, that the delivery creates; each must not
 *                           exist yet
 * @param expandedLinks      the symbolic links, relative to the base worktree, that the delivery replaces with a
 *                           directory that holds the files below them
 * @param deletedFiles       the paths relative to the base worktree of forked regular example files to delete
 * @param trialExecutable    for each file among {@code files} that trials receive in their workspace, whether they
 *                           run it executable, which it then is or is not once delivered; a file that it omits keeps
 *                           the execute bits that the fork records
 */
public record TestFiles(Map<Path, FileContent> files, Map<Path, Path> links, Set<Path> createdDirectories,
	Set<Path> expandedLinks, Set<Path> deletedFiles, Map<Path, Boolean> trialExecutable)
{
	/**
	 * No test files.
	 */
	public static final TestFiles NONE = new TestFiles(Map.of(), Set.of());

	/**
	 * Creates test files.
	 *
	 * @param files              the content of each file, keyed by its path relative to the base worktree
	 * @param links              the target of each symbolic link, relative to the link's directory, keyed by the
	 *                           link's path relative to the base worktree
	 * @param createdDirectories the directories, relative to the base worktree, that the delivery creates; each must
	 *                           not exist yet
	 * @param expandedLinks      the symbolic links, relative to the base worktree, that the delivery replaces with a
	 *                           directory that holds the files below them
	 * @param deletedFiles       the paths relative to the base worktree of forked regular example files to delete
	 * @param trialExecutable    for each file among {@code files} that trials receive in their workspace, whether they
	 *                           run it executable
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if a path or link target is absolute, a link lies at the path of a file, a
	 *                                  created directory holds none of the files and links, or an expanded link lies
	 *                                  at the path of a file or link or holds none of the files, or a deletion path
	 *                                  is empty, unnormalized or outside the worktree, or a file that trials receive is
	 *                                  not one of the files
	 */
	public TestFiles
	{
		files = Map.copyOf(files);
		links = Map.copyOf(links);
		createdDirectories = Set.copyOf(createdDirectories);
		expandedLinks = Set.copyOf(expandedLinks);
		deletedFiles = Set.copyOf(deletedFiles);
		trialExecutable = Map.copyOf(trialExecutable);
		for (Path path : trialExecutable.keySet())
			requireThat(files.containsKey(path), "files.containsKey(path)").withContext(path, "path").isTrue();
		for (Path path : deletedFiles)
		{
			FileInventory.requireInventoryPath(path, "deletedFiles");
			requireThat(PortablePaths.isRooted(path), "deletedFiles.isRooted(path)").withContext(path, "path").isFalse();
		}
		for (Path path : files.keySet())
			requireThat(PortablePaths.isRooted(path), "files.isRooted(path)").withContext(path, "path").isFalse();
		for (Map.Entry<Path, Path> link : links.entrySet())
		{
			Path path = link.getKey();
			requireThat(PortablePaths.isRooted(path), "links.isRooted(path)").withContext(path, "path").isFalse();
			requireThat(PortablePaths.isRooted(link.getValue()), "links.isRooted(target)").withContext(path, "path").
				isFalse();
			requireThat(files.containsKey(path), "files.containsKey(path)").withContext(path, "path").isFalse();
		}
		for (Path directory : createdDirectories)
		{
			requireThat(PortablePaths.isRooted(directory), "createdDirectories.isRooted(directory)").
				withContext(directory, "directory").isFalse();
			if (files.keySet().stream().noneMatch(path -> path.startsWith(directory)) &&
				links.keySet().stream().noneMatch(path -> path.startsWith(directory)))
			{
				throw new IllegalArgumentException("The created directory " + directory + " holds none of the files " +
					"and links: " + files.keySet() + ", " + links.keySet());
			}
		}
		for (Path link : expandedLinks)
		{
			requireThat(PortablePaths.isRooted(link), "expandedLinks.isRooted(link)").withContext(link, "link").isFalse();
			requireThat(files.containsKey(link), "files.containsKey(link)").withContext(link, "link").isFalse();
			requireThat(links.containsKey(link), "links.containsKey(link)").withContext(link, "link").isFalse();
			if (files.keySet().stream().noneMatch(path -> path.startsWith(link)))
			{
				throw new IllegalArgumentException("The expanded link " + link + " holds none of the files: " +
					files.keySet());
			}
		}
	}

	/**
	 * Creates test files that delete no files.
	 *
	 * @param files              the content of each file by its path relative to the base worktree
	 * @param links              each symbolic link target by the link's path relative to the base worktree
	 * @param createdDirectories the directories the delivery creates
	 * @param expandedLinks      the symbolic links the delivery replaces with directories
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the canonical constructor rejects the arguments
	 */
	public TestFiles(Map<Path, FileContent> files, Map<Path, Path> links, Set<Path> createdDirectories,
		Set<Path> expandedLinks)
	{
		this(files, links, createdDirectories, expandedLinks, Set.of(), Map.of());
	}

	/**
	 * Creates test files that expand no links.
	 *
	 * @param files              the content of each file, keyed by its path relative to the base worktree
	 * @param links              the target of each symbolic link, relative to the link's directory, keyed by the
	 *                           link's path relative to the base worktree
	 * @param createdDirectories the directories, relative to the base worktree, that the delivery creates; each must
	 *                           not exist yet
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if a path or link target is absolute, a link lies at the path of a file, or a
	 *                                  created directory holds none of the files and links
	 */
	public TestFiles(Map<Path, FileContent> files, Map<Path, Path> links, Set<Path> createdDirectories)
	{
		this(files, links, createdDirectories, Set.of());
	}

	/**
	 * Creates test files without links.
	 *
	 * @param files              the content of each file, keyed by its path relative to the base worktree
	 * @param createdDirectories the directories, relative to the base worktree, that the delivery creates; each must
	 *                           not exist yet
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if a path is absolute, or a created directory holds none of the files
	 */
	public TestFiles(Map<Path, FileContent> files, Set<Path> createdDirectories)
	{
		this(files, Map.of(), createdDirectories, Set.of());
	}
}
