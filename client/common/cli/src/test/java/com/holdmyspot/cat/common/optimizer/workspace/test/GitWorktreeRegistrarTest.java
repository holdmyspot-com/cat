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
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.testng.SkipException;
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
			GitWorkTrees.inTestRepository(project).run("worktree", "lock", worktree.toString());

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
	 * Verifies that removing a worktree that lost its {@code .git} file, while its registration is locked, is refused
	 * with the lock file to delete, and keeps the worktree's files and its registration.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void keepsLockedWorktreeWithoutGitFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = repository(realTemporaryFolder(cleanup));
			Path campaign = campaign(project);
			Path worktree = GitWorktreeRegistrar.worktreeOf(campaign);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Path document = document(worktree);
			GitWorkTrees.inTestRepository(project).run("worktree", "lock", worktree.toString());
			Files.delete(worktree.resolve(".git"));

			String refusal = removalRefusal(registrar, project, campaign);

			requireThat(refusal, "refusal").contains("Delete " + project.resolve(".git/worktrees/worktree/locked"));
			requireThat(document, "document").isRegularFile();
			requireThat(registeredWorktrees(project), "registeredWorktrees").isEqualTo(2L);
		}
	}

	/**
	 * Returns each entry of a repository that CAT reads to tell whether a locked registration names a worktree: the
	 * folder of the registrations, one registration's folder and that registration's {@code gitdir} file. Each comes
	 * with the path that the refusal names when the user may not read that entry.
	 *
	 * @return one case for each entry: the entry and the named path, both relative to the project
	 */
	@DataProvider
	public Object[][] registrationEntries()
	{
		return new Object[][]
		{
			{".git/worktrees", ".git/worktrees"},
			// The folder's own attributes can still be read, so the first failure is on the lock inside it
			{".git/worktrees/worktree", ".git/worktrees/worktree/locked"},
			{".git/worktrees/worktree/gitdir", ".git/worktrees/worktree/gitdir"}
		};
	}

	/**
	 * Verifies that removing a worktree that lost its {@code .git} file is refused, and names what cannot be read,
	 * when the user may not read an entry that tells whether a locked registration names the worktree.
	 *
	 * @param entry the entry, relative to the project
	 * @param named the path that the refusal names, relative to the project
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "registrationEntries")
	public void keepsWorktreeWhenRegistrationUnreadable(String entry, String named) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = repository(realTemporaryFolder(cleanup));
			if (!project.getFileSystem().supportedFileAttributeViews().contains("posix"))
				throw new SkipException("The test cannot make a file unreadable without POSIX permissions");
			Path campaign = campaign(project);
			Path worktree = GitWorktreeRegistrar.worktreeOf(campaign);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Path document = document(worktree);
			GitWorkTrees.inTestRepository(project).run("worktree", "lock", worktree.toString());
			Files.delete(worktree.resolve(".git"));
			Path unreadable = project.resolve(entry);
			Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(unreadable);

			Files.setPosixFilePermissions(unreadable, Set.of());
			try
			{
				requireThat(Files.getPosixFilePermissions(unreadable), "unreadablePermissions").isEmpty();
				if (Files.isReadable(unreadable))
					throw new SkipException("This user can read a file whose permissions grant no reading");

				String refusal = removalRefusal(registrar, project, campaign);

				requireThat(refusal, "refusal").contains("cannot read " + project.resolve(named) + ",");
				requireThat(document, "document").isRegularFile();
			}
			finally
			{
				Files.setPosixFilePermissions(unreadable, permissions);
			}
			requireThat(registeredWorktrees(project), "registeredWorktrees").isEqualTo(2L);
		}
	}

	/**
	 * What a test puts in place of a registration's {@code gitdir} file, which Git writes as a regular file.
	 */
	private enum IrregularBacklink
	{
		/**
		 * A symbolic link to the file that Git wrote, moved elsewhere.
		 */
		SYMBOLIC_LINK,
		/**
		 * An empty folder.
		 */
		FOLDER
	}

	/**
	 * Returns each replacement of a registration's {@code gitdir} file that is not a regular file.
	 *
	 * @return one case for each replacement
	 */
	@DataProvider
	public Object[][] irregularBacklinks()
	{
		return new Object[][]{{IrregularBacklink.SYMBOLIC_LINK}, {IrregularBacklink.FOLDER}};
	}

	/**
	 * Verifies that removing a worktree that lost its {@code .git} file is refused, naming the file, when a locked
	 * registration's {@code gitdir} is not a regular file, so that CAT cannot tell which worktree it names.
	 *
	 * @param replacement what stands in place of the {@code gitdir} file
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "irregularBacklinks")
	public void keepsWorktreeWhenBacklinkIsNotRegular(IrregularBacklink replacement) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = realTemporaryFolder(cleanup);
			Path project = repository(root);
			Path campaign = campaign(project);
			Path worktree = GitWorktreeRegistrar.worktreeOf(campaign);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Path document = document(worktree);
			GitWorkTrees.inTestRepository(project).run("worktree", "lock", worktree.toString());
			Files.delete(worktree.resolve(".git"));
			Path backlink = project.resolve(".git/worktrees/worktree/gitdir");
			switch (replacement)
			{
				case SYMBOLIC_LINK -> swapForLink(backlink, root.resolve("backlink"));
				case FOLDER ->
				{
					Files.delete(backlink);
					Files.createDirectory(backlink);
				}
			}

			String refusal = removalRefusal(registrar, project, campaign);

			requireThat(refusal, "refusal").contains(backlink + " is not a regular file");
			requireThat(document, "document").isRegularFile();
			requireThat(project.resolve(".git/worktrees/worktree/locked"), "lock").isRegularFile();
		}
	}

	/**
	 * Verifies that removing a worktree that lost its {@code .git} file deletes it when the only locked registration
	 * names another worktree, also with a stray file among the registrations, and keeps that registration.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void deletesWorktreeWhenOnlyAnotherIsLocked() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-registrar-"));
			Path project = repository(root);
			Path campaign = campaign(project);
			Path worktree = GitWorktreeRegistrar.worktreeOf(campaign);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Path other = root.resolve("other");
			Git git = GitWorkTrees.inTestRepository(project);
			git.run("worktree", "add", "--detach", other.toString(), "HEAD");
			git.run("worktree", "lock", other.toString());
			Files.delete(worktree.resolve(".git"));
			Files.writeString(project.resolve(".git/worktrees/stray"), "");

			registrar.remove(project, campaign);

			requireThat(Files.exists(worktree, LinkOption.NOFOLLOW_LINKS), "worktreeExists").isFalse();
			requireThat(project.resolve(".git/worktrees/other/locked"), "otherLock").isRegularFile();
			requireThat(registeredWorktrees(project), "registeredWorktrees").isEqualTo(2L);
		}
	}

	/**
	 * Verifies that removing a worktree that no longer exists succeeds, and keeps its locked registration.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void removalOfMissingWorktreeKeepsLock() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = repository(cleanup.add(Files.createTempDirectory("cat-registrar-")));
			Path campaign = campaign(project);
			Path worktree = GitWorktreeRegistrar.worktreeOf(campaign);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			GitWorkTrees.inTestRepository(project).run("worktree", "lock", worktree.toString());
			TemporaryDirectories.deleteRecursively(worktree);

			registrar.remove(project, campaign);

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
			// A Git system configuration, as on GitHub's Windows runners, can check files out with CRLF line endings
			GitWorkTrees.inTestRepository(project).run("config", "core.autocrlf", "false");
			Files.writeString(project.resolve("tracked.txt"), "committed\n", UTF_8);
			GitWorkTrees.recordFiles(project);
			Path campaign = campaign(project);
			Path victim = Files.createDirectory(root.resolve("victim"));
			Files.writeString(victim.resolve("tracked.txt"), "victim\n", UTF_8);
			// The main worktree's own configuration overrides the shared value, which Git applies to a linked worktree
			Git git = GitWorkTrees.inTestRepository(project);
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
	 * The changes that a registrar makes to a project's registrations.
	 */
	private enum Change
	{
		/**
		 * Adds the worktree of a second campaign.
		 */
		ADD,
		/**
		 * Removes the campaign's worktree, as a command and the removal of an old session do.
		 */
		REMOVE,
		/**
		 * Removes and adds the campaign's worktree.
		 */
		RECREATE,
		/**
		 * Repairs the links of the campaign's worktree.
		 */
		REPAIR
	}

	/**
	 * Returns each change that removes or adds a registration, with each kind of link to a folder.
	 *
	 * @return one case for each pair
	 */
	@DataProvider
	public Object[][] linkedRegistrationChanges()
	{
		return cases(EnumSet.complementOf(EnumSet.of(Change.REPAIR)));
	}

	/**
	 * Returns each change that removes or adds a registration.
	 *
	 * @return one case for each change
	 */
	@DataProvider
	public Object[][] registrationChanges()
	{
		return new Object[][]{{Change.ADD}, {Change.REMOVE}, {Change.RECREATE}};
	}

	/**
	 * Returns each change of a registrar, with each kind of link to a folder.
	 *
	 * @return one case for each pair
	 */
	@DataProvider
	public Object[][] allChanges()
	{
		return cases(EnumSet.allOf(Change.class));
	}

	/**
	 * Verifies that a change deletes nothing in a folder that a link among the repository's registrations leads to.
	 *
	 * @param change the change
	 * @param link   the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "linkedRegistrationChanges")
	public void registrationLinkTargetStays(Change change, FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-registrar-"));
			Path project = repository(root);
			Path campaign = campaign(project);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path document = document(outside);
			link.create(project.resolve(".git/worktrees/planted"), outside);

			apply(change, registrar, project, campaign);

			requireThat(document, "document").isRegularFile();
		}
	}

	/**
	 * Verifies that a change is refused, and changes nothing, when the folder of the repository's registrations is a
	 * link.
	 *
	 * @param change the change
	 * @param link   the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "allChanges")
	public void linkedRegistrationsRefused(Change change, FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = realTemporaryFolder(cleanup);
			Path project = repository(root);
			Path campaign = campaign(project);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Path registrations = project.resolve(".git/worktrees");
			Path outside = root.resolve("outside");
			Files.move(registrations, outside);
			Path document = document(outside);
			link.create(registrations, outside);

			String refusal = "";
			try
			{
				apply(change, registrar, project, campaign);
			}
			catch (WorktreeRefusedException e)
			{
				refusal = e.getMessage();
			}

			requireThat(refusal, "refusal").contains(registrations + " is a link");
			requireThat(document, "document").isRegularFile();
			try (Stream<Path> entries = Files.list(outside))
			{
				requireThat(entries.count(), "entries").isEqualTo(2L);
			}
			requireThat(GitWorktreeRegistrar.worktreeOf(campaign).resolve(".git"), "gitFile").isRegularFile();
		}
	}

	/**
	 * Verifies that a removal deletes a link among the registrations that names the campaign's worktree, and leaves
	 * what the link leads to.
	 *
	 * @param link the kind of link
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "folderLinks")
	public void removalDeletesRegistrationLinkOnly(FolderLink link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-registrar-"));
			Path project = repository(root);
			Path campaign = campaign(project);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path document = document(outside);
			Path dotGit = GitWorktreeRegistrar.worktreeOf(campaign).toRealPath().resolve(".git");
			Files.writeString(outside.resolve("gitdir"), gitText(dotGit) + "\n", UTF_8);
			Path planted = project.resolve(".git/worktrees/planted");
			link.create(planted, outside);

			registrar.remove(project, campaign);

			requireThat(Files.exists(planted, LinkOption.NOFOLLOW_LINKS), "linkExists").isFalse();
			requireThat(document, "document").isRegularFile();
			requireThat(outside.resolve("gitdir"), "backlink").isRegularFile();
		}
	}

	/**
	 * Verifies that a removal keeps the registration of another worktree, when the {@code .git} file of the
	 * campaign's worktree was swapped for a link to that worktree's {@code .git} file.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void gitFileLinkKeepsOtherRegistration() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-registrar-"));
			Path project = repository(root);
			Path campaign = campaign(project);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Path other = root.resolve("other");
			GitWorkTrees.inTestRepository(project).run("worktree", "add", "--detach", other.toString(), "HEAD");
			Path dotGit = GitWorktreeRegistrar.worktreeOf(campaign).resolve(".git");
			Files.delete(dotGit);
			Files.createSymbolicLink(dotGit, other.resolve(".git"));

			registrar.remove(project, campaign);

			requireThat(registeredWorktrees(project), "registeredWorktrees").isEqualTo(2L);
			requireThat(other.resolve(".git"), "otherGitFile").isRegularFile();
		}
	}

	/**
	 * Verifies that a change keeps the registration of a worktree of the user whose folder is missing, such as one on
	 * a drive that is not mounted.
	 *
	 * @param change the change
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test(dataProvider = "registrationChanges")
	public void missingWorktreeStaysRegistered(Change change) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-registrar-"));
			Path project = repository(root);
			Path campaign = campaign(project);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Path other = root.resolve("other");
			GitWorkTrees.inTestRepository(project).run("worktree", "add", "--detach", other.toString(), "HEAD");
			Files.move(other, root.resolve("unmounted"));

			apply(change, registrar, project, campaign);

			requireThat(project.resolve(".git/worktrees/other/gitdir"), "registration").isRegularFile();
		}
	}

	/**
	 * Verifies that a removal in a moved project removes the worktree's registration, which names the worktree at the
	 * project's former location.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void removalUnregistersMovedWorktree() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-registrar-"));
			Path project = repository(root);
			Path campaign = campaign(project);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			Path moved = root.resolve("moved");
			Files.move(project, moved);

			registrar.remove(moved, moved.resolve(project.relativize(campaign)));

			requireThat(registeredWorktrees(moved), "registeredWorktrees").isEqualTo(1L);
		}
	}

	/**
	 * Verifies that adding a worktree that was deleted without Git, as a session's commands can delete it, replaces
	 * its registration.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void addReplacesDeletedWorktree() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = repository(cleanup.add(Files.createTempDirectory("cat-registrar-")));
			Path campaign = campaign(project);
			Path worktree = GitWorktreeRegistrar.worktreeOf(campaign);
			GitWorktreeRegistrar registrar = new GitWorktreeRegistrar(Yielding.fileReplacer());
			registrar.add(project, campaign);
			TemporaryDirectories.deleteRecursively(worktree);

			registrar.add(project, campaign);

			requireThat(GitWorktreeRegistrar.isLinked(project, campaign), "isLinked").isTrue();
			requireThat(registeredWorktrees(project), "registeredWorktrees").isEqualTo(2L);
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
			Path root = realTemporaryFolder(cleanup);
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
			Path root = realTemporaryFolder(cleanup);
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
	 * Returns each of some changes, with each kind of link to a folder.
	 *
	 * @param changes the changes
	 * @return one case for each pair
	 */
	private Object[][] cases(Set<Change> changes)
	{
		List<Object[]> cases = new ArrayList<>();
		for (Change change : changes)
		{
			for (Object[] link : folderLinks())
				cases.add(new Object[]{change, link[0]});
		}
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Makes a change through a registrar. A second campaign is the one that {@link Change#ADD} adds.
	 *
	 * @param change    the change
	 * @param registrar the registrar
	 * @param project   the project
	 * @param campaign  the campaign whose worktree exists
	 * @throws IOException if the change fails
	 */
	private static void apply(Change change, GitWorktreeRegistrar registrar, Path project, Path campaign)
		throws IOException
	{
		switch (change)
		{
			case ADD -> registrar.add(project, Files.createDirectories(campaign.resolveSibling("c2")));
			case REMOVE -> registrar.remove(project, campaign);
			case RECREATE -> registrar.recreate(project, campaign);
			case REPAIR -> registrar.repair(project, campaign);
		}
	}

	/**
	 * Removes a campaign's worktree and returns why the registrar refused to.
	 *
	 * @param registrar the registrar
	 * @param project   the project
	 * @param campaign  the campaign directory
	 * @return the refusal's message, or an empty string if the removal succeeded
	 * @throws IOException if the removal fails without being refused
	 */
	private static String removalRefusal(GitWorktreeRegistrar registrar, Path project, Path campaign)
		throws IOException
	{
		try
		{
			registrar.remove(project, campaign);
			return "";
		}
		catch (WorktreeRefusedException e)
		{
			return e.getMessage();
		}
	}

	/**
	 * Creates a file in a folder of a folder, which no command asks CAT to delete.
	 *
	 * @param folder the outer folder
	 * @return the file
	 * @throws IOException if the file cannot be created
	 */
	private static Path document(Path folder) throws IOException
	{
		Path document = Files.createDirectory(folder.resolve("documents")).resolve("file");
		Files.writeString(document, "keep\n", UTF_8);
		return document;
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
	 * Creates a temporary folder for a test that builds the path that a refusal is expected to name. Windows can give the
	 * temporary directory a short 8.3 name, while a refusal can name the folder by its long name.
	 *
	 * @param cleanup the scope that deletes the folder
	 * @return the folder's real path
	 * @throws IOException if the folder cannot be created
	 */
	private static Path realTemporaryFolder(TemporaryDirectories cleanup) throws IOException
	{
		return cleanup.add(Files.createTempDirectory("cat-registrar-")).toRealPath();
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
		List<String> lines = GitWorkTrees.inTestRepository(project).lines("worktree", "list", "--porcelain");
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
