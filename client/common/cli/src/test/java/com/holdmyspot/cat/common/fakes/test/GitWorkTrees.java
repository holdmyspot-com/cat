package com.holdmyspot.cat.common.fakes.test;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.git.Git;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Creates Git work trees for tests whose outcome depends on what Git ignores.
 * <p>
 * {@link #create(Path)} runs {@code git init}. {@link #ignoring(Path)} and {@link #notIgnoring(Path)} write the
 * files that {@code git init --quiet} writes and Git needs to recognize a work tree, which is much faster, so that a
 * test that starts Git in the work tree or answers for Git as {@link GitProjects} does does not run {@code git init}.
 */
public final class GitWorkTrees
{
	/**
	 * Prevents instantiation.
	 */
	private GitWorkTrees()
	{
	}

	/**
	 * Creates a Git work tree that ignores nothing: it has no ignore file, and its user-wide exclude file is empty, so
	 * the user's own Git configuration does not change the outcome.
	 *
	 * @param project the work tree's directory, which is created if absent
	 * @return {@code project}
	 * @throws IOException if the repository cannot be created
	 */
	public static Path create(Path project) throws IOException
	{
		Files.createDirectories(project);
		Git git = new Git(project);
		git.run("init", "--quiet");
		Path noExcludes = Files.writeString(project.resolve(".git/no-excludes"), "", UTF_8);
		git.run("config", "core.excludesFile", noExcludes.toString());
		git.run("config", "user.name", "Test");
		git.run("config", "user.email", "test@example.com");
		git.run("config", "commit.gpgsign", "false");
		return project;
	}

	/**
	 * Makes a directory a Git repository that records its current files in a commit, so that a diff against the
	 * repository's head reports every later change. A directory that is already a repository gets a further commit.
	 *
	 * @param project the directory whose files the commit records
	 * @return {@code project}
	 * @throws IOException if Git fails
	 */
	public static Path recordFiles(Path project) throws IOException
	{
		Git git = new Git(project);
		git.run("init", "--quiet");
		git.run("add", "--all");
		git.run("-c", "user.name=CAT Test", "-c", "user.email=cat-test@example.com", "-c", "commit.gpgsign=false",
			"commit", "--quiet", "--no-verify", "--allow-empty", "--message", "Recorded files");
		return project;
	}

	/**
	 * Returns the path of every file that a work tree's {@code HEAD} commit holds.
	 *
	 * @param workTree the work tree
	 * @return the paths relative to the work tree, with {@code /} separators, in Git's order
	 * @throws IOException if Git fails
	 */
	public static List<String> committedFiles(Path workTree) throws IOException
	{
		return new Git(workTree).lines("ls-tree", "-r", "--name-only", "HEAD");
	}

	/**
	 * Returns what a work tree's {@code git status} lists, naming each untracked file.
	 *
	 * @param workTree the work tree
	 * @return the status lines in Git's porcelain format, empty if the work tree is clean
	 * @throws IOException if Git fails
	 */
	public static List<String> status(Path workTree) throws IOException
	{
		return new Git(workTree).lines("status", "--porcelain", "--untracked-files=all");
	}

	/**
	 * Adds a linked work tree at the commit that a work tree's {@code HEAD} names, as an agent does when it gives a
	 * child agent a worktree of its own.
	 *
	 * @param workTree the work tree whose repository holds the commit
	 * @param linked   the new work tree's directory, which must not exist
	 * @return {@code linked}
	 * @throws IOException if Git fails
	 */
	public static Path addLinkedWorkTree(Path workTree, Path linked) throws IOException
	{
		new Git(workTree).run("worktree", "add", "--quiet", "--detach", linked.toString());
		return linked;
	}

	/**
	 * Creates a Git work tree whose Git ignores the CAT session directories, through the work tree's own exclude file,
	 * so that the project's directory gains no {@code .gitignore}.
	 *
	 * @param project the work tree's directory, which is created if absent
	 * @return {@code project}
	 * @throws IOException if the work tree cannot be created
	 */
	public static Path ignoring(Path project) throws IOException
	{
		Path git = skeleton(project);
		Files.writeString(git.resolve("info/exclude"), SessionIgnore.ENTRY + "\n", UTF_8);
		return project;
	}

	/**
	 * Creates a Git work tree that ignores nothing, as {@link #create(Path)} does.
	 *
	 * @param project the work tree's directory, which is created if absent
	 * @return {@code project}
	 * @throws IOException if the work tree cannot be created
	 */
	public static Path notIgnoring(Path project) throws IOException
	{
		Path git = skeleton(project);
		Path noExcludes = Files.writeString(git.resolve("no-excludes"), "", UTF_8);
		// A quoted configuration value escapes each backslash and double quote, which a Windows path holds
		String excludes = noExcludes.toString().replace("\\", "\\\\").replace("\"", "\\\"");
		Files.writeString(git.resolve("config"), "[core]\n\texcludesFile = \"" + excludes + "\"\n", UTF_8);
		return project;
	}

	/**
	 * Writes the files that make a directory a Git work tree with no commits and an empty exclude file.
	 *
	 * @param project the work tree's directory, which is created if absent
	 * @return the work tree's {@code .git} directory
	 * @throws IOException if the files cannot be written
	 */
	private static Path skeleton(Path project) throws IOException
	{
		Path git = Files.createDirectories(project).resolve(".git");
		Files.createDirectories(git.resolve("objects"));
		Files.createDirectories(git.resolve("refs"));
		Files.createDirectories(git.resolve("info"));
		Files.writeString(git.resolve("HEAD"), "ref: refs/heads/main\n", UTF_8);
		return git;
	}
}
