package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;

/**
 * The directory of stub programs that a scenario puts first on its agent's command search path.
 * <p>
 * A scenario names the directory as a path relative to its workspace, written with {@code /} on every platform. The
 * trial's workspace copy holds the directory, so the directory's place is known once the copy exists.
 */
public final class StubDirectory
{
	/**
	 * The characters that a file name cannot hold on at least one supported platform.
	 */
	private static final String RESERVED = ":*?\"<>|";

	/**
	 * Describes what is wrong with a path that names a stub directory, without looking at any file.
	 *
	 * @param value the path, relative to the workspace and written with {@code /}
	 * @return the problem, or {@code null} if the path is valid
	 * @throws NullPointerException if {@code value} is null
	 */
	public static String problem(String value)
	{
		requireThat(value, "value").isNotNull();
		if (value.isBlank())
			return "the path is empty";
		if (value.startsWith("/") || (value.length() >= 2 && value.charAt(1) == ':' &&
			Character.isLetter(value.charAt(0))))
		{
			return "the path must be relative to the workspace";
		}
		if (value.indexOf('\\') >= 0)
			return "the path must use '/' between names";
		if (value.contains("{{"))
			return "the path holds a placeholder, which a scenario's path cannot hold";
		for (String segment : value.split("/", -1))
		{
			if (segment.isEmpty())
				return "the path has an empty segment";
			if (segment.equals("."))
				return "the path must not hold '.'";
			if (segment.equals(".."))
				return "the path must not hold '..', which leaves the workspace";
			for (int i = 0; i < segment.length(); ++i)
			{
				char character = segment.charAt(i);
				if (Character.isISOControl(character))
					return "the path contains a control character, which is not allowed in a file name";
				if (RESERVED.indexOf(character) >= 0)
					return "the path contains '" + character + "', which is not allowed in a file name";
			}
		}
		return null;
	}

	/**
	 * Describes what is wrong with a path that names a stub directory of a workspace whose files are known.
	 *
	 * @param value          the path, relative to the workspace and written with {@code /}
	 * @param workspacePaths the paths of the workspace's files, relative to the workspace and written with {@code /}
	 * @return the problem, or {@code null} if the path names a directory that holds a file
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static String problem(String value, Collection<String> workspacePaths)
	{
		requireThat(workspacePaths, "workspacePaths").isNotNull();
		String problem = problem(value);
		if (problem != null)
			return problem;
		String prefix = value + "/";
		for (String path : workspacePaths)
		{
			if (path.startsWith(prefix))
				return null;
		}
		if (workspacePaths.contains(value))
			return "'" + value + "' is a file, not a directory";
		return "'" + value + "' holds no file in the workspace, so the workspace has no stub directory of that name";
	}

	/**
	 * Returns the stub directory of a workspace that exists on disk.
	 *
	 * @param root     the workspace's root
	 * @param relative the stub directory, relative to {@code root} and written with {@code /}
	 * @return the directory
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code relative} is not a valid path, names no directory, names a file, or
	 *                                  names a directory whose real path is outside {@code root}
	 * @throws IOException              if the directory cannot be read
	 */
	public static Path resolve(Path root, String relative) throws IOException
	{
		requireThat(root, "root").isNotNull();
		String problem = problem(relative);
		if (problem != null)
			throw new IllegalArgumentException("The stub directory \"" + relative + "\" is invalid: " + problem + ".");
		Path directory = root.resolve(relative);
		if (!Files.exists(directory))
		{
			throw new IllegalArgumentException("The stub directory \"" + relative + "\" is invalid: the workspace " +
				"holds no directory at " + directory + ".");
		}
		if (!Files.isDirectory(directory))
		{
			throw new IllegalArgumentException("The stub directory \"" + relative + "\" is invalid: " + directory +
				" is a file, not a directory.");
		}
		Path realDirectory = directory.toRealPath();
		if (!realDirectory.startsWith(root.toRealPath()))
		{
			throw new IllegalArgumentException("The stub directory \"" + relative + "\" is invalid: " + directory +
				" is a link to " + realDirectory + ", which is outside the workspace " + root + ".");
		}
		return directory;
	}

	/**
	 * Prevents construction of this static utility.
	 */
	private StubDirectory()
	{
	}
}
