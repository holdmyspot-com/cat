package com.holdmyspot.cat.common.runner.policy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Refuses a command that names, by a relative path, a file in a subfolder of a session's project or workspace. It
 * serves a launch that a sandbox applies to: the sandbox hides a file by its path, which renaming a folder above the
 * file changes.
 */
public final class SubfolderFileCheck
{
	/**
	 * Prevents instantiation.
	 */
	private SubfolderFileCheck()
	{
	}

	/**
	 * Refuses a command when one of its names, read as a relative path against one of the folders that the command reads
	 * from, is an existing file in a subfolder. That is a file whose path as written, or as its symbolic links resolve,
	 * lies in the project or workspace but not directly in one of them, and also a file that the path reaches through a
	 * subfolder of the project or workspace that leads out of them. A part that starts with {@code ~}, names a path that
	 * a command does not read from its folder, as {@link CommandPaths#isReadFromFolder} decides, or names no file
	 * passes.
	 *
	 * @param commandDescription the command whose names these are, for the refusal's message
	 * @param names              the parts of the command that may name a file
	 * @param readFolders        the absolute paths of the folders against which the command's relative paths are read
	 * @param projectFolders     the absolute paths of the session's project and workspace
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code commandDescription} is blank
	 * @throws SessionRefusedException  if a name leads to such a file
	 * @throws IOException              if a path cannot be read
	 */
	public static void requireNoneNamed(String commandDescription, List<String> names, List<Path> readFolders,
		List<Path> projectFolders) throws IOException
	{
		requireThat(commandDescription, "commandDescription").isNotBlank();
		requireThat(names, "names").isNotNull();
		requireThat(readFolders, "readFolders").isNotNull();
		requireThat(projectFolders, "projectFolders").isNotNull();

		List<Path> topFolders = projectFolders.stream().map(Path::normalize).toList();
		List<Path> realTopFolders = new ArrayList<>();
		for (Path folder : projectFolders)
			realTopFolders.add(RealPaths.resolve(folder));
		for (String name : names)
		{
			for (Path folder : readFolders)
			{
				if (namesSubfolderFile(name, folder, topFolders, realTopFolders))
				{
					throw new SessionRefusedException("CAT does not start the session: " + commandDescription + " names " +
						name + ", a file in a subfolder of the project or workspace, which CAT does not allow when a sandbox " +
						"applies to the session or to the session that requests it. Move the key outside the project and name it " +
						"by its full path.");
				}
			}
		}
	}

	/**
	 * Indicates whether a part of a command, read as a relative path against a folder, is an existing file in a
	 * subfolder.
	 *
	 * @param name           the part of the command
	 * @param folder         the absolute folder
	 * @param topFolders     the normalized paths of the project and workspace
	 * @param realTopFolders the real paths of the project and workspace
	 * @return {@code true} if it is such a file
	 * @throws IOException if the file cannot be resolved
	 */
	private static boolean namesSubfolderFile(String name, Path folder, List<Path> topFolders,
		List<Path> realTopFolders) throws IOException
	{
		if (name.startsWith("~"))
			return false;
		Path path;
		try
		{
			path = Path.of(name);
		}
		catch (InvalidPathException _)
		{
			// A part of a command that the platform cannot read as a path names no file
			return false;
		}
		Path file = folder.resolve(path);
		if (!CommandPaths.isReadFromFolder(path, folder) || !Files.isRegularFile(file))
			return false;

		Path readFolder = folder.normalize();
		Path written = file.normalize();
		// A workspace can lie in the project, so a path read in the project can end directly in the workspace
		boolean namedBelowTopFolder = topFolders.contains(readFolder) && written.startsWith(readFolder) &&
			!readFolder.equals(written.getParent());
		return namedBelowTopFolder || liesInSubfolder(written, topFolders) ||
			liesInSubfolder(file.toRealPath(), realTopFolders);
	}

	/**
	 * Indicates whether a file lies in one of the folders but directly in none of them.
	 *
	 * @param file    the file's path
	 * @param folders the folders' paths, in the same form as the file's
	 * @return {@code true} if it lies in a subfolder
	 */
	private static boolean liesInSubfolder(Path file, List<Path> folders)
	{
		return folders.stream().anyMatch(file::startsWith) && !folders.contains(file.getParent());
	}
}
