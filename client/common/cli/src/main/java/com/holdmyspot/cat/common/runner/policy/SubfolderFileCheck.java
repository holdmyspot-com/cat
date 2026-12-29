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
	 * Refuses a command when one of its names, read as a relative path against one of the folders, is an existing file
	 * in a subfolder of a folder. That is a file whose path as written, or as its symbolic links resolve, lies in one of
	 * the folders but not directly in it, and also a file that the path reaches through a subfolder that leads out of the
	 * folders. A part that starts with {@code ~}, names a path with a root or names no file passes.
	 *
	 * @param commandDescription the command whose names these are, for the refusal's message
	 * @param names              the parts of the command that may name a file
	 * @param folders            the absolute paths of the session's project and workspace
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code commandDescription} is blank
	 * @throws SessionRefusedException  if a name leads to such a file
	 * @throws IOException              if a path cannot be read
	 */
	public static void requireNoneNamed(String commandDescription, List<String> names, List<Path> folders)
		throws IOException
	{
		requireThat(commandDescription, "commandDescription").isNotBlank();
		requireThat(names, "names").isNotNull();
		requireThat(folders, "folders").isNotNull();

		List<Path> realFolders = new ArrayList<>();
		for (Path folder : folders)
			realFolders.add(RealPaths.resolve(folder));
		for (String name : names)
		{
			for (Path folder : folders)
			{
				if (namesSubfolderFile(name, folder, realFolders))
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
	 * @param name        the part of the command
	 * @param folder      the absolute folder
	 * @param realFolders the real paths of the project and workspace
	 * @return {@code true} if it is such a file
	 * @throws IOException if the file cannot be resolved
	 */
	private static boolean namesSubfolderFile(String name, Path folder, List<Path> realFolders) throws IOException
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
		if (path.getRoot() != null || !Files.isRegularFile(file))
			return false;

		Path topFolder = folder.normalize();
		Path written = file.normalize();
		boolean writtenInSubfolder = written.startsWith(topFolder) && !topFolder.equals(written.getParent());
		if (writtenInSubfolder)
			return true;
		Path real = file.toRealPath();
		return realFolders.stream().anyMatch(real::startsWith) && !realFolders.contains(real.getParent());
	}
}
