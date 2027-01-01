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
import java.util.regex.Pattern;

import static java.nio.file.FileVisitResult.CONTINUE;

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
	 * session's own, so neither is hashed.
	 *
	 * @param git         runs Git on the session's project
	 * @param project     the session's project folder
	 * @param deniedFiles the files and folders that the resume denies the session reading
	 * @param withheld    places of the session's project that the start withheld
	 * @param deadline    the time by which the search must end
	 * @return the denied path of {@code deniedFiles} by the ID of each blob that it holds
	 * @throws SearchRefusal if a denied file cannot be read or hashed, or the search's time ends
	 * @throws IOException   if a folder cannot be listed
	 */
	static Map<String, Path> findIds(SearchGit git, Path project, Collection<Path> deniedFiles,
		Collection<String> withheld, SearchDeadline deadline) throws IOException
	{
		Path realProject = project.toRealPath();
		Map<String, Path> deniedById = new HashMap<>();
		for (Path denied : deniedFiles)
		{
			if (Files.notExists(denied))
				continue;
			if (!Files.exists(denied))
				throw new SearchRefusal("CAT cannot read " + denied);
			List<Path> files = new ArrayList<>(FILES_PER_COMMAND);
			Files.walkFileTree(denied.toRealPath(), new SimpleFileVisitor<>()
			{
				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
				{
					deadline.remaining();
					if (!isHashed(file, realProject, withheld))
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
					throw new SearchRefusal("CAT cannot read " + file, failure);
				}
			});
			if (!files.isEmpty())
				addIds(git, denied, files, deniedById);
		}
		return deniedById;
	}

	/**
	 * Indicates whether the content of an entry below a denied path is hashed.
	 *
	 * @param file        the entry
	 * @param realProject the real path of the session's project
	 * @param withheld    places of the session's project that the start withheld
	 * @return {@code true} if the entry is, or leads to, a file with content that is not the session's own
	 * @throws SearchRefusal if the entry cannot be read
	 * @throws IOException   if the file's size cannot be read
	 */
	private static boolean isHashed(Path file, Path realProject, Collection<String> withheld) throws IOException
	{
		// A link that leads nowhere
		if (Files.notExists(file))
			return false;
		if (!Files.exists(file) || !Files.isReadable(file))
			throw new SearchRefusal("CAT cannot read " + file);
		if (!Files.isRegularFile(file) || Files.size(file) == 0)
			return false;
		if (!file.startsWith(realProject))
			return true;
		String place = PortablePaths.text(realProject.relativize(file));
		return withheld.stream().noneMatch(start -> SessionRepositorySearch.isAtOrBelow(place, start));
	}

	/**
	 * Hashes files as Git stores their content, unchanged.
	 *
	 * @param git        runs Git on the session's project
	 * @param denied     the denied path that holds the files
	 * @param files      the files
	 * @param deniedById receives {@code denied} under the ID of each file's blob
	 * @throws SearchRefusal if Git cannot hash the files, or the search's time ends
	 * @throws IOException   if the session's Git home cannot be created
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
