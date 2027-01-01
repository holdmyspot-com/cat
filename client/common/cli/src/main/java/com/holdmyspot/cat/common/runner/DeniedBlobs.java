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
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;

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
	 * An object ID under either of Git's hash algorithms, SHA-1 or SHA-256.
	 */
	private static final Pattern OBJECT_ID = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");

	/**
	 * Computes the blob IDs of the denied files that exist. A denied folder stands for the regular files below it, and a
	 * link for the file that it leads to; a folder that a link below a denied folder leads to is not entered. An empty
	 * file has no content to find, and a file in the session's project at a place that the start withheld is the
	 * session's own, so neither is hashed. Nothing at or below a path that the search can leave out is read.
	 *
	 * @param git         runs Git on the session's project
	 * @param project     the session's project folder
	 * @param deniedFiles the files and folders that the resume denies the session reading
	 * @param withheld    places of the session's project that the start withheld
	 * @param isSettled   indicates whether the search can leave out a path, given the real path of the file or folder of
	 *                    {@code deniedFiles} and a real path that is it or lies below it
	 * @param deadline    the time by which the search must end
	 * @return the denied path of {@code deniedFiles} by the ID of each blob that it holds
	 * @throws SearchRefusal if a denied file cannot be read or hashed, or the search's time ends; its message names the
	 *                       path of {@code deniedFiles}, never an entry below it
	 * @throws IOException   if the session's project cannot be resolved
	 */
	static Map<String, Path> findIds(SearchGit git, Path project, Collection<Path> deniedFiles,
		Collection<String> withheld, BiPredicate<Path, Path> isSettled, SearchDeadline deadline) throws IOException
	{
		Path realProject = project.toRealPath();
		Map<String, Path> deniedById = new HashMap<>();
		for (Path denied : deniedFiles)
		{
			try
			{
				addDeniedIds(git, denied, realProject, withheld, isSettled, deadline, deniedById);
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
		return deniedById;
	}

	/**
	 * Computes the blob IDs of the files of one denied path.
	 *
	 * @param git         runs Git on the session's project
	 * @param denied      the denied file or folder
	 * @param realProject the real path of the session's project
	 * @param withheld    places of the session's project that the start withheld
	 * @param isSettled   indicates whether the search can leave out a path
	 * @param deadline    the time by which the search must end
	 * @param deniedById  receives {@code denied} under the ID of each file's blob
	 * @throws SearchRefusal if a file cannot be read or hashed, or the search's time ends
	 * @throws IOException   if a folder cannot be listed or a file cannot be examined
	 */
	private static void addDeniedIds(SearchGit git, Path denied, Path realProject, Collection<String> withheld,
		BiPredicate<Path, Path> isSettled, SearchDeadline deadline, Map<String, Path> deniedById) throws IOException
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
			public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes)
			{
				if (isSettled.test(target, folder))
					return SKIP_SUBTREE;
				return CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				deadline.remaining();
				if (isSettled.test(target, file) || !isHashed(file, denied, target, realProject, withheld, isSettled))
					return CONTINUE;
				files.add(file);
				if (files.size() == FILES_PER_COMMAND)
				{
					addIds(git, denied, files, deniedById);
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
			addIds(git, denied, files, deniedById);
	}

	/**
	 * Indicates whether the content of an entry below a denied path is hashed.
	 *
	 * @param file        the entry
	 * @param denied      the denied path that holds the entry, as the resume names it
	 * @param target      the real path of {@code denied}
	 * @param realProject the real path of the session's project
	 * @param withheld    places of the session's project that the start withheld
	 * @param isSettled   indicates whether the search can leave out a path
	 * @return {@code true} if the entry is, or leads to, a file with content that is not the session's own and that the
	 *         search cannot leave out
	 * @throws SearchRefusal if the entry cannot be read
	 * @throws IOException   if the entry's link cannot be followed or its size cannot be read
	 */
	private static boolean isHashed(Path file, Path denied, Path target, Path realProject, Collection<String> withheld,
		BiPredicate<Path, Path> isSettled) throws IOException
	{
		// A link that leads nowhere
		if (Files.notExists(file))
			return false;
		if (!Files.exists(file) || !Files.isReadable(file))
			throw refuseUnreadable(denied);
		if (!Files.isRegularFile(file) || Files.size(file) == 0)
			return false;
		if (Files.isSymbolicLink(file) && isSettled.test(target, file.toRealPath()))
			return false;
		if (!file.startsWith(realProject))
			return true;
		String place = PortablePaths.text(realProject.relativize(file));
		return withheld.stream().noneMatch(start -> SessionRepositorySearch.isAtOrBelow(place, start));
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
		boolean listedEach = ids.size() == files.size() && ids.stream().allMatch(id -> OBJECT_ID.matcher(id).matches());
		if (!listedEach)
			throw new SearchRefusal("Git did not list the content of each file of " + denied);
		for (String id : ids)
			deniedById.put(id, denied);
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private DeniedBlobs()
	{
	}
}
