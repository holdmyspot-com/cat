package com.holdmyspot.cat.claude.installer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A linked work tree of git: a folder whose {@code .git} is a file that names the work tree's own git folder, read as
 * git reads it. Git runs the hooks and reads the configuration of a linked work tree from its shared git folder, which
 * the {@code commondir} file of the work tree's own git folder names, or which is the work tree's own git folder when
 * it has no such file.
 *
 * @param root            the work tree's folder, which holds the {@code .git} file
 * @param gitDirectory    the work tree's own git folder, or empty if the {@code .git} file does not name one in a form
 *                        that git reads, so that git refuses the work tree
 * @param commonDirectory the shared git folder, or empty if git refuses the work tree because the {@code .git} file or
 *                        the {@code commondir} file is not in a form that it reads
 */
public record LinkedWorkTree(Path root, Optional<Path> gitDirectory, Optional<Path> commonDirectory)
{
	/**
	 * The name of the file or folder that makes a folder a git work tree.
	 */
	private static final String GIT = ".git";
	/**
	 * The start of the text of a {@code .git} file, before the git folder's path.
	 */
	private static final String GIT_DIRECTORY_PREFIX = "gitdir: ";
	/**
	 * The file of a work tree's own git folder that names the shared git folder.
	 */
	private static final String COMMON_DIRECTORY_FILE = "commondir";

	/**
	 * Creates a linked work tree.
	 *
	 * @param root            the work tree's absolute folder, which holds the {@code .git} file
	 * @param gitDirectory    the work tree's own absolute git folder, or empty if git refuses the work tree
	 * @param commonDirectory the absolute shared git folder, or empty if git refuses the work tree
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if a folder is not absolute, or {@code commonDirectory} is present while
	 *                                  {@code gitDirectory} is empty
	 */
	public LinkedWorkTree
	{
		requireThat(root, "root").isAbsolute();
		requireThat(gitDirectory, "gitDirectory").isNotNull();
		requireThat(commonDirectory, "commonDirectory").isNotNull();
		gitDirectory.ifPresent(path -> requireThat(path, "gitDirectory").isAbsolute());
		commonDirectory.ifPresent(path -> requireThat(path, "commonDirectory").isAbsolute());
		if (commonDirectory.isPresent())
			requireThat(gitDirectory, "gitDirectory").withContext(commonDirectory, "commonDirectory").isPresent();
	}

	/**
	 * Returns the linked work tree that holds a folder: git looks for {@code .git} in the folder and then in each of
	 * its ancestors, and stops at the first {@code .git} that is a folder or a file.
	 *
	 * @param folder an absolute folder
	 * @return the work tree, or empty if the first {@code .git} is a folder or no {@code .git} is found
	 * @throws NullPointerException     if {@code folder} is null
	 * @throws IllegalArgumentException if {@code folder} is not absolute
	 * @throws IOException              if a {@code .git} file or a {@code commondir} file exists but cannot be read
	 */
	public static Optional<LinkedWorkTree> enclosing(Path folder) throws IOException
	{
		requireThat(folder, "folder").isAbsolute();
		for (Path candidate = folder; candidate != null; candidate = candidate.getParent())
		{
			Path link = candidate.resolve(GIT);
			if (Files.isDirectory(link))
				return Optional.empty();
			if (Files.isRegularFile(link))
				return Optional.of(read(candidate, link));
		}
		return Optional.empty();
	}

	/**
	 * Reads a linked work tree.
	 *
	 * @param root the work tree's folder
	 * @param link the work tree's {@code .git} file
	 * @return the work tree
	 * @throws IOException if the {@code .git} file or the {@code commondir} file cannot be read
	 */
	private static LinkedWorkTree read(Path root, Path link) throws IOException
	{
		String text = withoutLineEnds(Files.readString(link, StandardCharsets.UTF_8));
		// Git refuses a work tree whose .git file names no git folder after the prefix
		if (!text.startsWith(GIT_DIRECTORY_PREFIX) || text.length() == GIT_DIRECTORY_PREFIX.length())
			return new LinkedWorkTree(root, Optional.empty(), Optional.empty());
		Optional<Path> gitDirectory = path(root, text.substring(GIT_DIRECTORY_PREFIX.length()));
		if (gitDirectory.isEmpty())
			return new LinkedWorkTree(root, Optional.empty(), Optional.empty());
		Path commonFile = gitDirectory.get().resolve(COMMON_DIRECTORY_FILE);
		if (!Files.exists(commonFile))
			return new LinkedWorkTree(root, gitDirectory, gitDirectory);
		String common = Files.readString(commonFile, StandardCharsets.UTF_8);
		// Git refuses a work tree whose commondir file is empty, and reads one that holds only line ends as its own git
		// folder
		if (common.isEmpty())
			return new LinkedWorkTree(root, gitDirectory, Optional.empty());
		return new LinkedWorkTree(root, gitDirectory, path(gitDirectory.get(), withoutLineEnds(common)));
	}

	/**
	 * Returns text without the line ends at its end.
	 *
	 * @param text the text
	 * @return the text without its trailing {@code \n} and {@code \r} characters
	 */
	private static String withoutLineEnds(String text)
	{
		int end = text.length();
		while (end > 0 && (text.charAt(end - 1) == '\n' || text.charAt(end - 1) == '\r'))
			--end;
		return text.substring(0, end);
	}

	/**
	 * Returns the absolute path that a git file names, as git resolves it: relative to a folder unless it is absolute,
	 * and with its links followed as far as the path exists.
	 *
	 * @param base the folder that a relative path is relative to
	 * @param name the path as the file spells it
	 * @return the path, or empty if {@code name} is not a path on this file system
	 * @throws IOException if the path exists but its links cannot be followed
	 */
	private static Optional<Path> path(Path base, String name) throws IOException
	{
		Path path;
		try
		{
			path = base.resolve(name);
		}
		catch (InvalidPathException _)
		{
			return Optional.empty();
		}
		if (Files.exists(path))
			return Optional.of(path.toRealPath());
		return Optional.of(path.normalize());
	}

	/**
	 * Returns the paths that keep commands from changing which hooks git runs and which configuration it reads in the
	 * work tree: its {@code .git} file, the {@code commondir} file of its own git folder, and the {@code hooks} folder
	 * and the {@code config} file of its shared git folder, of those that git reads.
	 *
	 * @return the paths
	 */
	public List<Path> protectedPaths()
	{
		List<Path> paths = new ArrayList<>();
		paths.add(root.resolve(GIT));
		gitDirectory.ifPresent(directory -> paths.add(directory.resolve(COMMON_DIRECTORY_FILE)));
		commonDirectory.ifPresent(directory ->
		{
			paths.add(directory.resolve("hooks"));
			paths.add(directory.resolve("config"));
		});
		return paths;
	}

	/**
	 * Indicates whether Claude Code 2.1.337 recognizes the work tree as a linked work tree of its shared git folder,
	 * and so keeps its commands from writing the shared folder's hooks and configuration: the work tree's own git
	 * folder lies in the {@code worktrees} folder of the shared folder, whose name ends with {@code .git}, and its
	 * {@code gitdir} file leads back to the work tree's {@code .git} file.
	 *
	 * @return {@code true} if Claude Code recognizes the work tree
	 * @throws IOException if the {@code gitdir} file exists but cannot be read
	 */
	public boolean claudeCodeRecognizes() throws IOException
	{
		if (gitDirectory.isEmpty() || commonDirectory.isEmpty())
			return false;
		Path worktrees = gitDirectory.get().getParent();
		if (worktrees == null || worktrees.getFileName() == null ||
			!worktrees.getFileName().toString().equals("worktrees"))
		{
			return false;
		}
		Path common = commonDirectory.get();
		if (!common.equals(worktrees.getParent()) || common.getFileName() == null ||
			!common.getFileName().toString().endsWith(GIT))
		{
			return false;
		}
		Path backLink = gitDirectory.get().resolve("gitdir");
		if (!Files.isRegularFile(backLink, LinkOption.NOFOLLOW_LINKS))
			return false;
		Optional<Path> linked = path(gitDirectory.get(), Files.readString(backLink, StandardCharsets.UTF_8).strip());
		return linked.isPresent() && linked.get().equals(root.resolve(GIT).toRealPath());
	}
}
