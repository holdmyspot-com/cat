package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.PortablePaths;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.FileVisitResult.SKIP_SUBTREE;

/**
 * The Git blobs that hold the content of the files that a resume denies a session reading, so that a search can find
 * that content in the session's repository under any name.
 */
final class DeniedBlobs
{
	/**
	 * The most files that one Git command hashes, which keeps its command line within what every platform accepts.
	 */
	private static final int FILES_PER_COMMAND = 50;

	/**
	 * Computes the blob IDs of the denied files that exist and that the session that asked for the resume may read. A
	 * denied folder stands for the regular files below it, and a link for the file that it leads to; a folder that a
	 * link below a denied folder leads to is not entered. An empty file has no content to find, and a file in the
	 * session's project where the start withheld one is the session's own, so neither is hashed. Nothing at or below a
	 * path that the search can leave out is read, and neither is a file that the session that asked for the resume may
	 * not read, whether that is the entry or the file that the entry leads to.
	 *
	 * @param git         runs Git on the session's project
	 * @param project     the session's project folder
	 * @param deniedFiles the files and folders that the resume denies the session reading
	 * @param isWithheld  indicates whether the start withheld the session's project's file at a path, with {@code /}
	 *                    between names
	 * @param isSettled   indicates whether the search can leave out a path, given the real path of the file or folder of
	 *                    {@code deniedFiles} and a real path that is it or lies below it
	 * @param mayRead     indicates whether the session that asked for the resume may read the file at a real path
	 * @param deadline    the time by which the search must end
	 * @return the denied path of {@code deniedFiles} by the ID of each blob that it holds
	 * @throws SearchRefusal if a denied file cannot be read or hashed, or the search's time ends; its message names the
	 *                       path of {@code deniedFiles}, never an entry below it
	 * @throws IOException   if the session's project cannot be resolved
	 */
	static Map<String, Path> findIds(SearchGit git, Path project, Collection<Path> deniedFiles,
		Predicate<String> isWithheld, BiPredicate<Path, Path> isSettled, Predicate<Path> mayRead, SearchDeadline deadline)
		throws IOException
	{
		Path realProject = project.toRealPath();
		Map<String, Path> deniedById = new HashMap<>();
		for (Path denied : deniedFiles)
		{
			forEachBatch(denied, realProject, isWithheld, isSettled, deadline, files ->
			{
				List<Path> readable = new ArrayList<>(files.size());
				for (Path file : files)
				{
					// Git hashes the file that was checked, even if a link takes the entry's place meanwhile
					Path real = file.toRealPath();
					if (isReadableByRequester(file, real, mayRead) && Files.size(real) > 0)
						readable.add(real);
				}
				if (!readable.isEmpty())
					addIds(git, denied, readable, deniedById);
			});
		}
		return deniedById;
	}

	/**
	 * Finds the denied paths that hold a file that the search cannot leave out and that the session that asked for the
	 * resume may not read, whether or not the file is empty. No content is read.
	 *
	 * @param project     the session's project folder
	 * @param deniedFiles the files and folders that the resume denies the session reading
	 * @param isWithheld  indicates whether the start withheld the session's project's file at a path
	 * @param isSettled   indicates whether the search can leave out a path
	 * @param mayRead     indicates whether the session that asked for the resume may read the file at a real path
	 * @param deadline    the time by which the search must end
	 * @return the paths of {@code deniedFiles} that hold such a file, in their order
	 * @throws SearchRefusal if a denied file cannot be examined, or the search's time ends
	 * @throws IOException   if the session's project cannot be resolved
	 */
	static Set<Path> findUncomparable(Path project, Collection<Path> deniedFiles, Predicate<String> isWithheld,
		BiPredicate<Path, Path> isSettled, Predicate<Path> mayRead, SearchDeadline deadline) throws IOException
	{
		Path realProject = project.toRealPath();
		Set<Path> uncomparable = new LinkedHashSet<>();
		for (Path denied : deniedFiles)
		{
			forEachBatch(denied, realProject, isWithheld, isSettled, deadline, files ->
			{
				for (Path file : files)
				{
					if (!isReadableByRequester(file, file.toRealPath(), mayRead))
						uncomparable.add(denied);
				}
			});
		}
		return uncomparable;
	}

	/**
	 * Passes the files of one denied path that a search has to consider to an action, at most
	 * {@link #FILES_PER_COMMAND} at a time.
	 *
	 * @param denied      the denied file or folder
	 * @param realProject the real path of the session's project
	 * @param isWithheld  indicates whether the start withheld the session's project's file at a path
	 * @param isSettled   indicates whether the search can leave out a path
	 * @param deadline    the time by which the search must end
	 * @param action      receives the files
	 * @throws SearchRefusal if a file cannot be examined, {@code action} fails, or the search's time ends
	 */
	private static void forEachBatch(Path denied, Path realProject, Predicate<String> isWithheld,
		BiPredicate<Path, Path> isSettled, SearchDeadline deadline, BatchAction action) throws SearchRefusal
	{
		try
		{
			if (Files.notExists(denied))
				return;
			if (!Files.exists(denied))
				throw refuseUnreadable(denied);
			List<Path> files = new ArrayList<>(FILES_PER_COMMAND);
			Path target = denied.toRealPath();
			Files.walkFileTree(target, new SimpleFileVisitor<>()
			{
				@Override
				public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes) throws IOException
				{
					deadline.remaining();
					if (isSettled.test(target, folder))
						return SKIP_SUBTREE;
					return CONTINUE;
				}

				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
				{
					deadline.remaining();
					if (isSettled.test(target, file) || !isSearched(file, denied, target, realProject, isWithheld, isSettled))
						return CONTINUE;
					files.add(file);
					if (files.size() == FILES_PER_COMMAND)
					{
						action.accept(files);
						files.clear();
					}
					return CONTINUE;
				}

				@Override
				public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException
				{
					if (isSettled.test(target, file))
						return CONTINUE;
					throw refuseUnreadable(denied);
				}
			});
			if (!files.isEmpty())
				action.accept(files);
		}
		catch (SearchRefusal e)
		{
			throw e;
		}
		catch (IOException _)
		{
			// The failure's message can name an entry below the denied folder, which the resume's caller need not know
			throw refuseUnreadable(denied);
		}
	}

	/**
	 * Indicates whether the session that asked for the resume may read an entry's content: it may read both the entry
	 * and the file that the entry leads to.
	 *
	 * @param file    the entry, whose folder's path is real
	 * @param real    the real path of the file that the entry is or leads to
	 * @param mayRead indicates whether that session may read the file at a real path
	 * @return {@code true} if it may
	 */
	private static boolean isReadableByRequester(Path file, Path real, Predicate<Path> mayRead)
	{
		return mayRead.test(file) && mayRead.test(real);
	}

	/**
	 * Indicates whether a search has to consider an entry below a denied path.
	 *
	 * @param file        the entry
	 * @param denied      the denied path that holds the entry, as the resume names it
	 * @param target      the real path of {@code denied}
	 * @param realProject the real path of the session's project
	 * @param isWithheld  indicates whether the start withheld the session's project's file at a path
	 * @param isSettled   indicates whether the search can leave out a path
	 * @return {@code true} if the entry is, or leads to, a regular file that is not the session's own and that the
	 *         search cannot leave out
	 * @throws SearchRefusal if the entry cannot be read
	 * @throws IOException   if the entry's link cannot be followed
	 */
	private static boolean isSearched(Path file, Path denied, Path target, Path realProject, Predicate<String> isWithheld,
		BiPredicate<Path, Path> isSettled) throws IOException
	{
		// A link that leads nowhere
		if (Files.notExists(file))
			return false;
		if (!Files.exists(file) || !Files.isReadable(file))
			throw refuseUnreadable(denied);
		if (!Files.isRegularFile(file))
			return false;
		if (Files.isSymbolicLink(file) && isSettled.test(target, file.toRealPath()))
			return false;
		return !file.startsWith(realProject) || !isWithheld.test(PortablePaths.text(realProject.relativize(file)));
	}

	/**
	 * Refuses a denied path whose files cannot all be read.
	 *
	 * @param denied the denied path
	 * @return the refusal
	 */
	private static SearchRefusal refuseUnreadable(Path denied)
	{
		return new SearchRefusal("CAT cannot read " + denied);
	}

	/**
	 * Hashes files as Git stores their content, unchanged.
	 *
	 * @param git        runs Git on the session's project
	 * @param denied     the denied path that holds the files
	 * @param files      the files
	 * @param deniedById receives {@code denied} under the ID of each file's blob
	 * @throws SearchRefusal if Git cannot hash the files, or the search's time or entries end
	 * @throws IOException   if the command cannot be run for another reason
	 */
	private static void addIds(SearchGit git, Path denied, List<Path> files, Map<String, Path> deniedById)
		throws IOException
	{
		List<String> arguments = new ArrayList<>(List.of("--git-dir=.git", "--work-tree=.", "hash-object", "--no-filters",
			"--"));
		for (Path file : files)
			arguments.add(file.toString());
		List<String> ids = new ArrayList<>(files.size());
		git.forEachLine("hash the files of " + denied, ids::add, arguments);
		boolean listedEach = ids.size() == files.size() &&
			ids.stream().allMatch(id -> SessionRepositorySearch.OBJECT_ID.matcher(id).matches());
		if (!listedEach)
			throw new SearchRefusal("Git did not list the content of each file of " + denied);
		for (String id : ids)
			deniedById.put(id, denied);
	}

	/**
	 * What a search does with the files of a denied path.
	 */
	@FunctionalInterface
	private interface BatchAction
	{
		/**
		 * Handles files of the denied path.
		 *
		 * @param files the files, at least one, in a list that changes after this method returns
		 * @throws IOException if the files cannot be handled
		 */
		void accept(List<Path> files) throws IOException;
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private DeniedBlobs()
	{
	}
}
