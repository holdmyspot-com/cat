package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.git.Git;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The copies that a nested session holds of the files that its project was made from, with the Git history of the
 * repositories in them.
 */
final class SessionCopies
{
	private final Path sessionFolder;
	private final List<Path> copies;
	private final Map<String, String> environment;
	private final ExecutableFiles executables;

	/**
	 * Creates the access to a nested session's copies.
	 *
	 * @param sessionFolder the nested session's folder
	 * @param copies        the folders of the session that hold a copy of its project, each with the layout of the
	 *                      folders that the project was made from
	 * @param environment   the runner's process environment, for Git
	 * @param executables   the runner's executable-file services, for Git
	 * @throws NullPointerException if any argument is null
	 */
	SessionCopies(Path sessionFolder, List<Path> copies, Map<String, String> environment, ExecutableFiles executables)
	{
		requireThat(sessionFolder, "sessionFolder").isNotNull();
		requireThat(copies, "copies").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(executables, "executables").isNotNull();
		this.sessionFolder = sessionFolder;
		this.copies = List.copyOf(copies);
		this.environment = Map.copyOf(environment);
		this.executables = executables;
	}

	/**
	 * Finds where the copies hold a path: as a file or folder at that place in a copy, or else in the history or the
	 * index of the Git repository of a copy or of a repository in a folder of a copy. No content at another path is
	 * found.
	 *
	 * @param relative       the path, relative to a copy
	 * @param leftOutByStart {@code true} if the session's start left the path out of its copies. A file or folder at
	 *                       that place in a copy, and what the copy's own repository records of it, are then the
	 *                       session's own, so only a repository in a folder of a copy can hold the path.
	 * @return a description of the first place found, or an empty {@code Optional} if the copies do not hold the path
	 * @throws NullPointerException if {@code relative} is null
	 * @throws IOException          if a repository cannot be read
	 */
	Optional<String> findHolder(Path relative, boolean leftOutByStart) throws IOException
	{
		requireThat(relative, "relative").isNotNull();
		int shallowestRepository = 0;
		if (leftOutByStart)
			shallowestRepository = 1;
		else
		{
			for (Path copy : copies)
			{
				Path entry = copy.resolve(relative);
				if (Files.exists(entry, NOFOLLOW_LINKS))
					return Optional.of(entry.toString());
			}
		}
		for (Path copy : copies)
		{
			for (int depth = shallowestRepository; depth < relative.getNameCount(); ++depth)
			{
				Path repository = copy;
				if (depth > 0)
					repository = copy.resolve(relative.subpath(0, depth));
				if (Files.exists(repository.resolve(".git"), NOFOLLOW_LINKS) &&
					isRecorded(git(repository), relative.subpath(depth, relative.getNameCount())))
				{
					return Optional.of("the Git history of " + repository);
				}
			}
		}
		return Optional.empty();
	}

	/**
	 * Finds what to remove from the copies so that no repository in a folder above a path, inside a copy, records it. A
	 * repository records the path if its history or index names it, and a repository that Git cannot read counts as
	 * one that does.
	 *
	 * @param relative the path, relative to a copy
	 * @return the {@code .git} entry of each such repository, and its Git folder where that lies elsewhere in the copy
	 *   and does not hold the repository's working folder
	 * @throws NullPointerException if {@code relative} is null
	 * @throws IOException          if a path cannot be resolved
	 */
	Set<Path> findRecordingRepositories(Path relative) throws IOException
	{
		requireThat(relative, "relative").isNotNull();
		Set<Path> found = new LinkedHashSet<>();
		for (Path copy : copies)
		{
			for (int depth = 1; depth < relative.getNameCount(); ++depth)
			{
				Path repository = copy.resolve(relative.subpath(0, depth));
				Path gitEntry = repository.resolve(".git");
				if (!Files.exists(gitEntry, NOFOLLOW_LINKS))
					continue;
				Path gitFolder;
				try
				{
					Git git = git(repository);
					if (!isRecorded(git, relative.subpath(depth, relative.getNameCount())))
						continue;
					gitFolder = repository.resolve(read(git, "rev-parse", "--git-common-dir").getFirst());
				}
				catch (IOException _)
				{
					// Git cannot tell what the repository holds. A .git file whose Git folder Git cannot read goes alone
					found.add(gitEntry);
					continue;
				}
				found.add(gitEntry);
				Path realGitFolder = gitFolder.toRealPath();
				boolean liesInCopy = realGitFolder.startsWith(copy.toRealPath());
				boolean holdsWorkingFolder = repository.toRealPath().startsWith(realGitFolder);
				if (liesInCopy && !holdsWorkingFolder)
					found.add(realGitFolder);
			}
		}
		return found;
	}

	/**
	 * Returns the access to a repository of a copy.
	 *
	 * @param repository the repository's working folder
	 * @return the access
	 * @throws IOException if Git's own folder cannot be created
	 */
	private Git git(Path repository) throws IOException
	{
		return HarnessProjectRepository.git(repository, sessionFolder, environment, executables);
	}

	/**
	 * Indicates whether a repository's history or index names a path.
	 *
	 * @param git  the access to the repository
	 * @param path the path, relative to the repository's working folder
	 * @return {@code true} if a commit that a reference or a reference log reaches changes the path or a file below it,
	 *   or the index holds one
	 * @throws IOException if Git cannot read the repository
	 */
	private static boolean isRecorded(Git git, Path path) throws IOException
	{
		String literalPath = ":(literal)" + PortablePaths.text(path);
		List<String> commits = read(git, "rev-list", "--all", "--reflog", "--full-history", "--max-count=1", "--",
			literalPath);
		return !commits.isEmpty() || !read(git, "ls-files", "--cached", "--", literalPath).isEmpty();
	}

	/**
	 * Runs a Git command on the repository of a working folder's own {@code .git} entry. Git would otherwise answer for
	 * a repository that holds the folder when it does not take the entry for a repository.
	 *
	 * @param git     the access to the working folder
	 * @param command the Git command and its arguments
	 * @return the lines that the command prints
	 * @throws IOException if the command fails
	 */
	private static List<String> read(Git git, String... command) throws IOException
	{
		List<String> arguments = new ArrayList<>(List.of("--git-dir=.git", "--work-tree=."));
		arguments.addAll(List.of(command));
		return git.lines(arguments.toArray(String[]::new));
	}
}
