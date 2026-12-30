package com.holdmyspot.cat.common.installation;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.policy.RealPaths;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Locates folders for requested sessions below the user's {@code .cat} directory, outside every project: one folder for
 * each harness that requests sessions, which holds one folder for each requesting session.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class NestedSessionFolders
{
	/**
	 * The directory that holds the folders of all requested sessions, relative to the user's home directory.
	 */
	private static final Path ROOT = Path.of(".cat/nested");

	/**
	 * Prevents instantiation.
	 */
	private NestedSessionFolders()
	{
	}

	/**
	 * Returns the directory that holds the folders of all requested sessions.
	 *
	 * @param userHome the user's home directory
	 * @return {@code .cat/nested} below {@code userHome}
	 * @throws NullPointerException if {@code userHome} is null
	 */
	public static Path root(Path userHome)
	{
		requireThat(userHome, "userHome").isNotNull();
		return userHome.resolve(ROOT);
	}

	/**
	 * Returns the directories that hold the folders of all requested sessions and lie above a folder, whichever user's
	 * home directory they lie in: none unless the folder is, or lies inside, a requested session's folder.
	 *
	 * @param folder an absolute path
	 * @return each directory above {@code folder} whose path ends in {@code .cat/nested}, both in the path as given and
	 *   in the path that it reaches through symbolic links; empty if there is none
	 * @throws NullPointerException     if {@code folder} is null
	 * @throws IllegalArgumentException if {@code folder} is relative
	 * @throws IOException              if a symbolic link cannot be read, or more than 40 links are followed
	 */
	public static List<Path> rootsAbove(Path folder) throws IOException
	{
		requireThat(folder, "folder").isAbsolute();
		Path given = folder.normalize();
		Set<Path> roots = new LinkedHashSet<>();
		for (Path path : List.of(given, RealPaths.resolve(given)))
		{
			for (Path above = path.getParent(); above != null; above = above.getParent())
			{
				if (above.endsWith(ROOT))
					roots.add(above);
			}
		}
		return List.copyOf(roots);
	}

	/**
	 * Finds a directory of all requested sessions' folders that access to a path would open to a session beyond its own
	 * folder: one above {@code sessionFolder} that {@code path} is, holds or lies inside, unless {@code path} is or lies
	 * inside {@code sessionFolder}. The paths are compared as the files that they reach through symbolic links.
	 *
	 * @param path          an absolute path
	 * @param sessionFolder the session's own folder, an absolute path
	 * @return the first such directory in the order of {@link #rootsAbove(Path)}, or empty if there is none, as for a
	 *   path inside {@code sessionFolder} or a session whose folder is not in a requested session's
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if any of the arguments are relative
	 * @throws IOException              if a symbolic link cannot be read, or a path follows more than 40 links
	 */
	public static Optional<Path> findRootOpenedBy(Path path, Path sessionFolder) throws IOException
	{
		requireThat(path, "path").isAbsolute();
		requireThat(sessionFolder, "sessionFolder").isAbsolute();
		Path reached = RealPaths.resolve(path);
		if (reached.startsWith(RealPaths.resolve(sessionFolder)))
			return Optional.empty();
		for (Path root : rootsAbove(sessionFolder))
		{
			Path reachedRoot = RealPaths.resolve(root);
			if (reachedRoot.startsWith(reached) || reached.startsWith(reachedRoot))
				return Optional.of(root);
		}
		return Optional.empty();
	}

	/**
	 * Returns the directory that holds the folders of the sessions that one harness's sessions requested.
	 *
	 * @param userHome the user's home directory
	 * @param harness  the requesting sessions' harness identifier
	 * @return {@code <harness>} below {@link #root(Path)}
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} does not name one folder, because it is blank, is {@code .} or
	 *                                  {@code ..}, or holds a path separator
	 */
	public static Path harnessFolder(Path userHome, String harness)
	{
		requireFolderName(harness, "harness");
		return root(userHome).resolve(harness);
	}

	/**
	 * Returns the directory that holds the folders of the sessions that one session requested.
	 *
	 * @param userHome  the user's home directory
	 * @param harness   the requesting session's harness identifier
	 * @param sessionId the requesting session's ID
	 * @return {@code <sessionId>} below {@link #harnessFolder(Path, String)}
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} or {@code sessionId} does not name one folder, because it is
	 *                                  blank, is {@code .} or {@code ..}, or holds a path separator
	 */
	public static Path requesterFolder(Path userHome, String harness, String sessionId)
	{
		requireFolderName(sessionId, "sessionId");
		return harnessFolder(userHome, harness).resolve(sessionId);
	}

	/**
	 * Requires text to name one folder below the folder that it is resolved against.
	 *
	 * @param text      the text
	 * @param parameter the name of the parameter that holds the text
	 * @throws NullPointerException     if {@code text} is null
	 * @throws IllegalArgumentException if {@code text} is blank, is {@code .} or {@code ..}, or holds a path separator
	 */
	private static void requireFolderName(String text, String parameter)
	{
		requireThat(text, parameter).isNotBlank();
		if (text.equals(".") || text.equals("..") || text.contains("/") || text.contains("\\"))
			throw new IllegalArgumentException(parameter + " must name one folder: " + text);
	}
}
