package com.holdmyspot.cat.common.optimizer.workspace.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.workspace.GitWorktreeRegistrar;
import com.holdmyspot.cat.common.optimizer.workspace.WorktreeRefusedException;
import com.holdmyspot.cat.common.secrets.GitWorktreeRegistrarAccess;
import com.holdmyspot.cat.common.secrets.GitWorktreeRegistrarSecrets;
import com.holdmyspot.cat.common.test.FolderLink;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests what {@link GitWorktreeRegistrar} removes and repairs, including when a link stands on the way to a
 * campaign's worktree.
 */
public final class GitWorktreeRegistrarTest
{
	/**
	 * Creates a test instance.
	 */
	public GitWorktreeRegistrarTest()
	{
	}

	/**
	 * Returns the kinds of link to a folder.
	 *
	 * @return one case for each kind
	 */
	@DataProvider
	public Object[][] folderLinks()
	{
		return new Object[][]{{FolderLink.SYMBOLIC_LINK}, {FolderLink.JUNCTION}};
	}

	/**
	 * Verifies that removing a worktree that lost its {@code .git} file, as an interrupted removal can leave it,
	 * deletes its files and its registration.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void removalDropsRegistration() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = repository(cleanup.add(Files.createTempDirectory("cat-registrar-")));
			Path campaign = campaign(project);
			Path worktree = GitWorktreeRegistrar.worktreeOf(campaign);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Files.delete(worktree.resolve(".git"));

			registrar.remove(project, campaign);

			requireThat(Files.exists(worktree, LinkOption.NOFOLLOW_LINKS), "worktreeExists").isFalse();
			requireThat(registeredWorktrees(project), "registeredWorktrees").isEqualTo(1L);
		}
	}

	/**
	 * Verifies that removing a locked worktree fails and keeps its files and its registration.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void lockedWorktreeStays() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = repository(cleanup.add(Files.createTempDirectory("cat-registrar-")));
			Path campaign = campaign(project);
			Path worktree = GitWorktreeRegistrar.worktreeOf(campaign);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			new Git(project).run("worktree", "lock", worktree.toString());

			boolean failed = false;
			try
			{
				registrar.remove(project, campaign);
			}
			catch (IOException _)
			{
				failed = true;
			}

			requireThat(failed, "failed").isTrue();
			requireThat(worktree.resolve(".git"), "gitFile").isRegularFile();
			requireThat(registeredWorktrees(project), "registeredWorktrees").isEqualTo(2L);
		}
	}

	/**
	 * Verifies that adding a worktree checks its files out into that worktree, and changes nothing in the folder that
	 * the repository's configuration names as the work tree of its linked worktrees.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void checkoutIgnoresConfiguredWorkTree() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-registrar-"));
			Path project = GitWorkTrees.create(root.resolve("project"));
			Files.writeString(project.resolve("tracked.txt"), "committed\n", UTF_8);
			GitWorkTrees.recordFiles(project);
			Path campaign = campaign(project);
			Path victim = Files.createDirectory(root.resolve("victim"));
			Files.writeString(victim.resolve("tracked.txt"), "victim\n", UTF_8);
			// The main worktree's own configuration overrides the shared value, which Git applies to a linked worktree
			Git git = new Git(project);
			git.run("config", "extensions.worktreeConfig", "true");
			git.run("config", "--worktree", "core.worktree", project.toString());
			git.run("config", "core.worktree", victim.toString());

			new GitWorktreeRegistrar(Yielding.fileReplacer()).add(project, campaign);

			requireThat(Files.readString(victim.resolve("tracked.txt"), UTF_8), "victimFile").isEqualTo("victim\n");
			Path checkedOut = GitWorktreeRegistrar.worktreeOf(campaign).resolve("tracked.txt");
			requireThat(checkedOut, "checkedOut").isRegularFile();
			requireThat(Files.readString(checkedOut, UTF_8), "checkedOutText").isEqualTo("committed\n");
		}
	}

	/**
	 * Verifies that a repair is refused, and writes nothing, when the optimization worktree is a link to a folder
	 * whose {@code .git} file a registration invites a repair of.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void repairRefusesLinkedWorktree(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-registrar-"));
			Path project = repository(root);
			Path campaign = campaign(project);
			Path worktree = GitWorktreeRegistrar.worktreeOf(campaign);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Path outside = root.resolve("outside");
			Files.move(worktree, outside);
			link.create(worktree, outside);
			// The registration names another location of the project, which a repair takes over
			Path registration = project.resolve(".git/worktrees/worktree");
			String recorded = "/moved/project/" + gitText(project.relativize(worktree.resolve(".git")));
			Files.writeString(registration.resolve("gitdir"), recorded + "\n", UTF_8);
			String gitFile = "gitdir: /moved/project/.git/worktrees/worktree\n";
			Files.writeString(outside.resolve(".git"), gitFile, UTF_8);

			String refusal = "";
			try
			{
				registrar.repair(project, campaign);
			}
			catch (WorktreeRefusedException e)
			{
				refusal = e.getMessage();
			}

			requireThat(refusal, "refusal").contains(worktree + " is a link");
			requireThat(Files.readString(outside.resolve(".git"), UTF_8), "gitFile").isEqualTo(gitFile);
			requireThat(Files.readString(registration.resolve("gitdir"), UTF_8), "backlink").isEqualTo(recorded + "\n");
		}
	}

	/**
	 * Verifies that a repair is refused, and writes nothing to the file that a link leads to, when {@code .git} is
	 * swapped for that link after the repair has read it.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void repairRefusesSwappedGitFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-registrar-"));
			Path project = repository(root);
			Path campaign = campaign(project);
			Path dotGit = GitWorktreeRegistrar.worktreeOf(campaign).resolve(".git");
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Path registration = project.resolve(".git/worktrees/worktree");
			String recorded = "/moved/project/" + gitText(project.relativize(dotGit));
			Files.writeString(registration.resolve("gitdir"), recorded + "\n", UTF_8);
			String gitFile = "gitdir: /moved/project/.git/worktrees/worktree\n";
			Files.writeString(dotGit, gitFile, UTF_8);
			Path outside = root.resolve("outside-git");
			GitWorktreeRegistrarAccess access = GitWorktreeRegistrarSecrets.getGitWorktreeRegistrarAccess();

			String refusal = "";
			try
			{
				access.repair(registrar, project, campaign, () -> swapForLink(dotGit, outside));
			}
			catch (WorktreeRefusedException e)
			{
				refusal = e.getMessage();
			}

			requireThat(Files.readString(outside, UTF_8), "outsideFile").isEqualTo(gitFile);
			requireThat(refusal, "refusal").contains(dotGit + " is a link");
			requireThat(Files.readString(registration.resolve("gitdir"), UTF_8), "backlink").isEqualTo(recorded + "\n");
		}
	}

	/**
	 * Moves a file and puts a symbolic link to it in its place.
	 *
	 * @param file   the file
	 * @param target where the file moves to
	 * @throws UncheckedIOException if the file cannot be moved or linked
	 */
	private static void swapForLink(Path file, Path target)
	{
		try
		{
			Files.move(file, target);
			Files.createSymbolicLink(file, target);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Creates a Git repository with one commit.
	 *
	 * @param root the directory that holds the repository
	 * @return the repository's top-level directory
	 * @throws IOException if the repository cannot be created
	 */
	private static Path repository(Path root) throws IOException
	{
		return GitWorkTrees.recordFiles(GitWorkTrees.create(root.resolve("project")));
	}

	/**
	 * Creates a campaign directory of a session in a project.
	 *
	 * @param project the project
	 * @return the campaign directory
	 * @throws IOException if the directory cannot be created
	 */
	private static Path campaign(Path project) throws IOException
	{
		return Files.createDirectories(project.resolve(".cat/sessions/6b1f7c1e-5d0a-4c55-9a8e-2f6c0f1d2e3a/" +
			"optimizer/c1"));
	}

	/**
	 * Returns how many worktrees a repository records, its main worktree included.
	 *
	 * @param project the repository's top-level directory
	 * @return the count
	 * @throws IOException if Git fails
	 */
	private static long registeredWorktrees(Path project) throws IOException
	{
		List<String> lines = new Git(project).lines("worktree", "list", "--porcelain");
		return lines.stream().filter(line -> line.startsWith("worktree ")).count();
	}

	/**
	 * Returns a path with {@code /} between names, as Git writes it.
	 *
	 * @param path a path
	 * @return the text
	 */
	private static String gitText(Path path)
	{
		return path.toString().replace('\\', '/');
	}
}
