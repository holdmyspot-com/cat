package com.holdmyspot.cat.common.fakes.test;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.APPEND;

import com.holdmyspot.cat.common.CodeLoadingVariables;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.git.Git;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Creates Git work trees for tests whose outcome depends on what Git ignores.
 * <p>
 * {@link #create(Path)} runs {@code git init}. {@link #ignoring(Path)} and {@link #notIgnoring(Path)} write the
 * files that {@code git init --quiet} writes and Git needs to recognize a work tree, which is much faster, so that a
 * test that starts Git in the work tree or answers for Git as {@link GitProjects} does does not run {@code git init}.
 * <p>
 * The configuration of each repository that this class creates or records files in turns off the maintenance and
 * garbage collection that Git starts on its own. A commit that this class makes, and a command that the Git which
 * {@link #inTestRepository(Path)} returns runs, start neither in any repository.
 */
public final class GitWorkTrees
{
	/**
	 * The sections that, in a repository's configuration file, turn off the maintenance and garbage collection that Git
	 * starts on its own, such as after a commit. Git can run them in the background, where they change the repository's
	 * files after the command that started them has returned, so that a test that then compares or deletes those files
	 * fails on some runs.
	 */
	public static final String MAINTENANCE_OFF_CONFIG = """
		[maintenance]
			auto = false
		[gc]
			auto = 0
		""";

	/**
	 * Where {@link GitWorkTrees#hold} leaves a file in a repository, each a place that the files of the current commit
	 * do not show.
	 */
	public enum Holding
	{
		/**
		 * Staged in the work tree's index.
		 */
		INDEX,
		/**
		 * In a commit before the current one.
		 */
		EARLIER_COMMIT,
		/**
		 * Staged in the index of a linked work tree beside the work tree.
		 */
		LINKED_INDEX,
		/**
		 * In a commit of such a linked work tree, which the repository no longer lists.
		 */
		UNLISTED_COMMIT
	}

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
		disableMaintenance(git);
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
		disableMaintenance(git);
		git.run("add", "--all");
		commit(project, "Recorded files");
		return project;
	}

	/**
	 * Turns off, in a repository's configuration, the maintenance and garbage collection that Git starts on its own. A
	 * repository that holds the settings already keeps one value of each.
	 *
	 * @param git the repository's Git
	 * @throws IOException if the configuration cannot be written
	 */
	private static void disableMaintenance(Git git) throws IOException
	{
		// Appending MAINTENANCE_OFF_CONFIG could give a setting a second value, and then CAT, which sets both settings in
		// a repository that it configures, would fail: git config refuses to replace a setting that has two values
		git.run("config", "maintenance.auto", "false");
		git.run("config", "gc.auto", "0");
	}

	/**
	 * Commits what a work tree's index holds, also when that is what its head holds already.
	 *
	 * @param workTree the work tree, which only a test has written
	 * @param message  the commit message
	 * @throws IOException if Git fails
	 */
	public static void commit(Path workTree, String message) throws IOException
	{
		inTestRepository(workTree).run("-c", "user.name=CAT Test", "-c", "user.email=cat-test@example.com", "-c",
			"commit.gpgsign=false", "commit", "--quiet", "--no-verify", "--allow-empty", "--message", message);
	}

	/**
	 * Returns a Git command without the settings that it passes with {@code -c}, so that a test double of Git can read
	 * the words that CAT asked for.
	 *
	 * @param command the Git program followed by its arguments
	 * @return the command without each {@code -c} and the setting after it
	 */
	public static List<String> withoutSettings(List<String> command)
	{
		List<String> kept = new ArrayList<>();
		Iterator<String> words = command.iterator();
		while (words.hasNext())
		{
			String word = words.next();
			if (word.equals("-c"))
				words.next();
			else
				kept.add(word);
		}
		return kept;
	}

	/**
	 * Stores in a repository a commit that carries a signature, without a program that signs. The commit's message is
	 * {@code signed}, its parent is the repository's head and its files are the head's. No reference points to it.
	 *
	 * @param project the repository's work tree
	 * @return the commit's hash
	 * @throws IOException if the commit cannot be stored
	 */
	public static String storeSignedCommit(Path project) throws IOException
	{
		Git git = inTestRepository(project);
		String tree = git.lines("rev-parse", "HEAD^{tree}").getFirst();
		String parent = git.lines("rev-parse", "HEAD").getFirst();
		Path commit = Files.writeString(project.resolve(".git/signed-commit"), """
			tree %s
			parent %s
			author Test <test@example.com> 1700000000 +0000
			committer Test <test@example.com> 1700000000 +0000
			gpgsig -----BEGIN PGP SIGNATURE-----
			\s
			 c2lnbmF0dXJl
			 -----END PGP SIGNATURE-----

			signed
			""".formatted(tree, parent), UTF_8);
		return git.lines("hash-object", "-t", "commit", "-w", commit.toString()).getFirst();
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
		return inTestRepository(workTree).lines("ls-tree", "-r", "--name-only", "HEAD");
	}

	/**
	 * Returns Git for a repository that only a test has written. It runs every subcommand, such as {@code cat-file},
	 * reads no system or user configuration, and starts no maintenance or garbage collection on its own, whatever the
	 * repository's configuration holds.
	 *
	 * @param workTree the repository's work tree
	 * @return Git for the repository
	 */
	public static Git inTestRepository(Path workTree)
	{
		// Git receives these variables and none of the test JVM's, so the variables by which the build turns maintenance
		// off in test JVMs do not reach it. Given here, both settings have the precedence of -c, above the repository's
		// configuration
		return Git.inCatRepository(workTree, Map.of("GIT_CONFIG_NOSYSTEM", "1", "GIT_CONFIG_COUNT", "2",
			"GIT_CONFIG_KEY_0", "maintenance.auto", "GIT_CONFIG_VALUE_0", "false",
			"GIT_CONFIG_KEY_1", "gc.auto", "GIT_CONFIG_VALUE_1", "0"), CodeLoadingVariables::start);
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
	 * <p>
	 * Git reads the system configuration, but no user configuration, while it checks out the files, so that they have the
	 * form that the code under test expects when it reads the new work tree with that configuration. For example, where
	 * the system configuration of Git for Windows turns {@code core.symlinks} on, a link checked out without it is a
	 * plain file, which the code under test reads as a change.
	 *
	 * @param workTree the work tree whose repository holds the commit
	 * @param linked   the new work tree's directory, which must not exist
	 * @return {@code linked}
	 * @throws IOException if Git fails
	 */
	public static Path addLinkedWorkTree(Path workTree, Path linked) throws IOException
	{
		Git git = Git.inCatRepository(workTree, Map.of(), CodeLoadingVariables::start);
		git.run("worktree", "add", "--quiet", "--detach", linked.toString());
		return linked;
	}

	/**
	 * Records a file of a work tree in the work tree's repository, also when Git ignores the file, as a command of a
	 * session can.
	 *
	 * @param workTree the work tree, which has at least one commit
	 * @param file     the file, relative to the work tree
	 * @param holding  where the repository then holds the file; {@link Holding#LINKED_INDEX} and
	 *                 {@link Holding#UNLISTED_COMMIT} add a linked work tree named {@code linked} beside the work tree
	 * @throws IOException if Git fails or the file cannot be copied
	 */
	public static void hold(Path workTree, String file, Holding holding) throws IOException
	{
		Git git = inTestRepository(workTree);
		switch (holding)
		{
			case INDEX -> git.run("add", "--force", "--", file);
			case EARLIER_COMMIT -> commitAndRemove(git, file);
			case LINKED_INDEX -> stageInLinkedWorkTree(workTree, file);
			case UNLISTED_COMMIT ->
			{
				commitAndRemove(stageInLinkedWorkTree(workTree, file), file);
				Files.delete(workTree.resolve(".git/worktrees/linked/gitdir"));
			}
		}
	}

	/**
	 * Commits a file and then commits its removal from the index.
	 *
	 * @param git  the work tree that holds the file
	 * @param file the file, relative to the work tree
	 * @throws IOException if Git fails
	 */
	private static void commitAndRemove(Git git, String file) throws IOException
	{
		git.run("add", "--force", "--", file);
		commit(git, "add");
		git.run("rm", "--quiet", "--cached", "--", file);
		commit(git, "remove");
	}

	/**
	 * Commits a work tree's staged changes with a fixed identity.
	 *
	 * @param git     the work tree
	 * @param message the commit's message
	 * @throws IOException if Git fails
	 */
	private static void commit(Git git, String message) throws IOException
	{
		git.run("-c", "user.name=CAT Test", "-c", "user.email=cat-test@example.com", "-c", "commit.gpgsign=false",
			"commit", "--quiet", "--no-verify", "--message", message);
	}

	/**
	 * Adds a linked work tree named {@code linked} beside a work tree and stages in it a copy of a file of that work
	 * tree.
	 *
	 * @param workTree the work tree
	 * @param file     the file, relative to the work tree
	 * @return the linked work tree
	 * @throws IOException if Git fails or the file cannot be copied
	 */
	private static Git stageInLinkedWorkTree(Path workTree, String file) throws IOException
	{
		Path linked = workTree.resolveSibling("linked");
		inTestRepository(workTree).run("worktree", "add", "--quiet", "--detach", "--no-checkout", linked.toString());
		Path copy = linked.resolve(file);
		Files.createDirectories(copy.getParent());
		Files.copy(workTree.resolve(file), copy);
		Git git = inTestRepository(linked);
		git.run("add", "--force", "--", file);
		return git;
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
		Files.writeString(git.resolve("config"), "[core]\n\texcludesFile = \"" + excludes + "\"\n", UTF_8, APPEND);
		return project;
	}

	/**
	 * Writes the files that make a directory a Git work tree with no commits, an empty exclude file and a configuration
	 * that holds {@link #MAINTENANCE_OFF_CONFIG}.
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
		Files.writeString(git.resolve("config"), MAINTENANCE_OFF_CONFIG, UTF_8);
		return git;
	}
}
