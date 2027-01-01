package com.holdmyspot.cat.common.optimizer.workspace.test;

import com.holdmyspot.cat.common.fakes.test.Yielding;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.EXECUTABLE;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.READ_WRITE;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.content;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.file;
import static com.holdmyspot.cat.common.optimizer.workspace.test.ProjectFixtures.writeFile;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.MarkerPrograms;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.SymbolicLink;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.workspace.Fork;
import com.holdmyspot.cat.common.optimizer.workspace.ForkTree;
import com.holdmyspot.cat.common.optimizer.workspace.ForkView;
import com.holdmyspot.cat.common.optimizer.workspace.Forks;
import com.holdmyspot.cat.common.optimizer.workspace.GitForks;
import com.holdmyspot.cat.common.optimizer.workspace.GitWorktreeRegistrar;
import com.holdmyspot.cat.common.optimizer.workspace.WorkspaceException;
import com.holdmyspot.cat.common.optimizer.workspace.WorktreeRegistrar;
import com.holdmyspot.cat.common.test.FileTrees;
import com.holdmyspot.cat.common.test.ProgramFixture;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Verifies the fork. Creating one runs against a real Git repository that each test owns: the clean-base refusal, the
 * {@code .gitignore} lines that ignore CAT's session directories, the recorded participants and the detached
 * optimization worktree at {@code HEAD}. The diff of the selected paths runs against such a repository too. Changing a
 * fork's participants reads and writes only campaign storage, so those tests store a fork without Git.
 * <p>
 * These are the end-to-end checks of how Git reports and does what a fork asks of it. What the fork decides from
 * Git's output, such as which status entries count as changes, and how the tracked files and links are read, is
 * checked on recorded output in {@link ForkGitTest}, so only the kinds of change that exercise a different Git
 * behavior run here.
 */
public final class ForkTest
{
	private static final String IGNORE_LINES = "# Per-session files of the CAT plugin for Claude Code and Codex " +
		"(https://github.com/holdmyspot-com/cat)\n/.cat/sessions/\n";
	/**
	 * The directory, relative to the repository, that holds the campaigns of one session.
	 */
	private static final String CAMPAIGNS = ".cat/sessions/2c4e6a8b-1d3f-4a5c-9e7b-0f2d4c6e8a1b/optimizer";
	/**
	 * Registers the optimization worktrees in place.
	 */
	private static final WorktreeRegistrar REGISTRAR = new GitWorktreeRegistrar(Yielding.fileReplacer());
	/**
	 * The permissions of a file that nobody may write.
	 */
	private static final Set<PosixFilePermission> READ_ONLY = Set.copyOf(PosixFilePermissions.fromString("r--r--r--"));
	/**
	 * The directory that holds the repository that each test copies, and the empty global exclude file that the
	 * repository's configuration names.
	 */
	private final Path template;

	/**
	 * Creates the test and the empty directory that will hold the repository that each test copies.
	 *
	 * @throws IOException if the directory cannot be created
	 */
	public ForkTest() throws IOException
	{
		template = Files.createTempDirectory("cat-fork-template-");
	}

	/**
	 * Creates the repository that each test copies. Copying it starts no Git process, and each Git process takes tens
	 * of milliseconds on Windows.
	 *
	 * @throws IOException if the repository cannot be created
	 */
	@BeforeClass
	public void createTemplate() throws IOException
	{
		Path base = Files.createDirectories(template.resolve("repository"));
		Path noExcludes = writeFile(template.resolve("no-excludes"), "", READ_WRITE);
		Git git = new Git(base);
		git.run("init", "--quiet");
		// The sample hooks are disabled, so leaving them out only saves copying them
		TemporaryDirectories.deleteRecursively(base.resolve(".git/hooks"));
		// A quoted configuration value escapes each backslash and double quote
		String excludes = noExcludes.toString().replace("\\", "\\\\").replace("\"", "\\\"");
		Files.writeString(base.resolve(".git/config"), """
			[user]
				name = Test
				email = test@example.com
			[commit]
				gpgsign = false
			[core]
				excludesFile = "%s"
				autocrlf = false
			""".formatted(excludes), UTF_8, StandardOpenOption.APPEND);
		writeFile(base.resolve(".gitignore"), "ignored.md\n", READ_WRITE);
		writeFile(base.resolve("prompt.md"), "prompt", READ_WRITE);
		// Windows records a file as executable only by its name, and Linux only by the mode set here
		writeFile(base.resolve(ProgramFixture.name("run")), ProgramFixture.TEXT, EXECUTABLE);
		Files.createSymbolicLink(base.resolve("alias.md"), Path.of("prompt.md"));
		git.run("add", "--all");
		git.run("commit", "--quiet", "--allow-empty", "-m", "initial");
		writeFile(base.resolve("ignored.md"), "ignored", READ_WRITE);
		List<String> status = git.lines("status", "--porcelain");
		requireThat(status, "status").isEmpty();
	}

	/**
	 * Deletes the repository that each test copies.
	 *
	 * @throws IOException if the repository cannot be deleted
	 */
	@AfterClass(alwaysRun = true)
	public void deleteTemplate() throws IOException
	{
		TemporaryDirectories.deleteRecursively(template);
	}

	/**
	 * Returns the kinds of change that make a base worktree dirty.
	 *
	 * @return the change kinds, one per invocation
	 */
	@DataProvider(name = "dirtyChanges")
	public Object[][] dirtyChanges()
	{
		return new Object[][]
			{
				{"staged new file"},
				{"unstaged modification"},
				{"untracked file"},
				{"empty untracked file"},
				{"ignore lines and another line"},
				{"staged ignore lines"}
			};
	}

	/**
	 * Verifies that a base worktree with a change of the given kind is refused before anything is created: no
	 * campaign storage, no worktree, no {@code .gitignore} change.
	 *
	 * @param change the kind of change to make
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "dirtyChanges")
	public void refusesDirtyBase(String change) throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Git git = new Git(base);
			Path campaign = root.resolve("campaign");
			switch (change)
			{
				case "staged new file" ->
				{
					writeFile(base.resolve("added.md"), "added", READ_WRITE);
					git.run("add", "added.md");
				}
				case "unstaged modification" -> writeFile(base.resolve("prompt.md"), "unstaged edit", READ_WRITE);
				case "untracked file" -> writeFile(base.resolve("untracked.md"), "untracked", READ_WRITE);
				// An empty regular file on the host is a change, unlike the device that a sandbox lays over a path
				case "empty untracked file" -> writeFile(base.resolve(".bashrc"), "", READ_WRITE);
				case "ignore lines and another line" ->
					writeFile(ignoreFile(base), "ignored.md\n" + IGNORE_LINES + "other.md\n", READ_WRITE);
				case "staged ignore lines" ->
				{
					writeFile(ignoreFile(base), "ignored.md\n" + IGNORE_LINES, READ_WRITE);
					git.run("add", ".gitignore");
				}
				default -> throw new AssertionError("Unknown change: " + change);
			}
			String ignoreBefore = Files.readString(ignoreFile(base), UTF_8);

			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, campaign).refusesDirtyBase();
			requireThat(Files.readString(ignoreFile(base), UTF_8), "gitignore").isEqualTo(ignoreBefore);
		}
	}

	/**
	 * Verifies that a base whose only untracked entries are character devices, as a sandboxed Claude Code session lays
	 * over the paths it protects, forks without them: neither the fork's files nor the optimization worktree hold them.
	 * An unprivileged test cannot create a device, so empty files stand in for the devices and a classifier names them
	 * as devices.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void forksBaseWhoseUntrackedEntriesAreDevices() throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Set<Path> devices = Set.of(base.resolve(".bashrc"), base.resolve(".vscode"));
			for (Path device : devices)
				writeFile(device, "", READ_WRITE);

			Fork fork = Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(), Yielding.fileReplacer(),
				(file, _) -> devices.contains(file), REGISTRAR);

			Path worktreeDirectory = base.resolve(CAMPAIGNS + "/c1/worktree");
			requireThat(fork.inventory().entries().keySet(), "forkFiles").
				doesNotContain(Path.of(".bashrc")).doesNotContain(Path.of(".vscode"));
			requireThat(Files.exists(worktreeDirectory.resolve(".bashrc"), NOFOLLOW_LINKS), "worktreeBashrc").isFalse();
			requireThat(Files.exists(worktreeDirectory.resolve(".vscode"), NOFOLLOW_LINKS), "worktreeVscode").isFalse();
		}
	}

	/**
	 * Verifies that a base whose only untracked entries are the empty files that nobody may write, which Claude Code's
	 * sandbox leaves at the paths it protects while a command runs, forks without them: neither the fork's files nor the
	 * optimization worktree hold them.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void forksBaseWithOnlyPlaceholderFiles() throws IOException
	{
		// Requirement: R-I123
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			if (!PortableFiles.hasModes(root))
				throw new SkipException("The file system has no POSIX modes, and no such sandbox runs on it");
			Path base = repository(root);
			List<Path> placeholders = List.of(Path.of(".bashrc"), Path.of(".claude/settings.json"));
			for (Path placeholder : placeholders)
				writeFile(base.resolve(placeholder), "", READ_ONLY);

			Fork fork = Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(), Yielding.fileReplacer(),
				REGISTRAR);

			Path worktreeDirectory = base.resolve(CAMPAIGNS + "/c1/worktree");
			for (Path placeholder : placeholders)
			{
				requireThat(fork.inventory().entries().keySet(), "forkFiles").doesNotContain(placeholder);
				requireThat(Files.exists(worktreeDirectory.resolve(placeholder), NOFOLLOW_LINKS), "inWorktree").
					isFalse();
			}
		}
	}

	/**
	 * Verifies that a base whose untracked file nobody may write is refused when the file holds text, since the sandbox
	 * leaves only empty files.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesUntrackedReadOnlyFileWithText() throws IOException
	{
		// Requirement: R-I123
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			if (!PortableFiles.hasModes(root))
				throw new SkipException("The file system has no POSIX modes, and no such sandbox runs on it");
			Path base = repository(root);
			writeFile(base.resolve(".bashrc"), "export EDITOR=vi\n", READ_ONLY);

			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, root.resolve("campaign")).
				refusesDirtyBase();
		}
	}

	/**
	 * Verifies that CAT's session directories do not make the base dirty, even when Git does not ignore them yet.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void sessionDirectoriesDoNotDirtyBase() throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			writeFile(base.resolve(".cat/sessions/temp/earlier.txt"), "earlier", READ_WRITE);

			Fork fork = Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(), Yielding.fileReplacer(), REGISTRAR);

			requireThat(fork.ignoreNotice().orElseThrow(), "ignoreNotice").
				contains("this change is theirs to commit; do not stage or commit it.");
		}
	}

	/**
	 * Verifies that the project's tuning store, which lies in CAT's session directory folder beside the session
	 * directories, does not make the base dirty, even when Git does not ignore it yet.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void tuningStoreDoesNotDirtyBase() throws IOException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			writeFile(base.resolve(".cat/sessions/calibration/brief_answer/short_answer/tuning.json"), "{}",
				READ_WRITE);

			Fork fork = Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(), Yielding.fileReplacer(), REGISTRAR);

			requireThat(fork.ignoreNotice().orElseThrow(), "ignoreNotice").
				contains("this change is theirs to commit; do not stage or commit it.");
		}
	}

	/**
	 * Verifies that removing the optimization worktree of a campaign in a session's CAT session directory deletes the
	 * worktree and leaves the repository no record of it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void removesSessionCampaignWorktree() throws IOException
	{
		// Requirement: R-W9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Path campaign = base.resolve(CAMPAIGNS + "/c1");
			Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR);
			Git git = new Git(base);
			requireThat(worktreeCount(git), "worktreesBefore").isEqualTo(2L);

			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, campaign).
				removesExistingWorktree();
			requireThat(worktreeCount(git), "worktreesAfter").isEqualTo(1L);
		}
	}

	/**
	 * Verifies that a removal that Git refuses is reported and leaves the optimization worktree in place. The base's
	 * {@code .git} is replaced with a file that is not a Git file, so that every Git command in the base fails.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void reportsAFailedRemoval() throws IOException
	{
		// Requirement: R-W9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Path campaign = base.resolve(CAMPAIGNS + "/c1");
			Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR);

			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, campaign).
				reportsAFailedRemoval(() ->
			{
				TemporaryDirectories.deleteRecursively(base.resolve(".git"));
				Files.writeString(base.resolve(".git"), "not a Git file\n");
			});
		}
	}

	/**
	 * Verifies that removing one campaign's optimization worktree keeps another campaign's worktree of the same base.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void removalKeepsAnotherCampaignsFork() throws IOException
	{
		// Requirement: R-W9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Path campaign = base.resolve(CAMPAIGNS + "/c1");
			Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR);

			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, campaign).
				removalKeepsAnotherCampaignsFork();
		}
	}

	/**
	 * Verifies that a missing optimization worktree is neither reported present nor opened, even when the recorded
	 * fork inventory remains. The stored fixture needs no Git repository.
	 *
	 * @throws IOException if the fixture or contract check fails
	 */
	@Test
	public void missingWorktreeIsNotAFork() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = project(root);
			Path campaign = root.resolve("campaign");
			storeFork(base, campaign);
			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, campaign).
				missingWorktreeIsNotAFork();
		}
	}

	/**
	 * Verifies that an optimization worktree that sandboxed code deleted, which leaves Git's registration of it stale,
	 * is recreated as the one worktree of the campaign that Git registers, with no stale registration left.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void deletedWorktreeIsRecreated() throws IOException
	{
		// Requirement: R-W17
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Path campaign = base.resolve(CAMPAIGNS + "/c1");
			Fork created = Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR);

			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, campaign).
				recreatesDeletedWorktree(created);

			requireThat(registeredWorktrees(new Git(base)), "worktrees").
				isEqualTo(List.of(base.toRealPath(), campaign.resolve("worktree").toRealPath()));
			requireThat(prunable(new Git(base)), "prunable").isEqualTo(0L);
		}
	}

	/**
	 * Verifies that a copy of a project whose campaign holds an optimization worktree reconnects that worktree to the
	 * copy's repository before the worktree is checked, leaves the original project's worktree linked to the original,
	 * and keeps the working candidate in the worktree, so the check finds no change that CAT did not make.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void copiedProjectReconnectsWorktree() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Path campaign = base.resolve(CAMPAIGNS + "/c1");
			Fork original = Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR);
			original.workspace().materialize(edited(original));
			Path copy = root.resolve("copy");
			FileTrees.copy(base, copy);
			Path copiedCampaign = copy.resolve(CAMPAIGNS + "/c1");
			Path copiedWorktree = copiedCampaign.resolve("worktree");
			requireThat(commonDirectory(copiedWorktree), "commonBefore").isEqualTo(base.resolve(".git").toRealPath());

			ForkView fork = new GitForks(Yielding.fileReplacer(), REGISTRAR).open(copy, copiedCampaign);
			Overlay working = edited(fork);
			fork.workspace().reconnectWorktree(working);

			requireThat(commonDirectory(copiedWorktree), "commonAfter").isEqualTo(copy.resolve(".git").toRealPath());
			requireThat(registeredWorktrees(new Git(copy)), "copiedWorktrees").
				isEqualTo(List.of(copy.toRealPath(), copiedWorktree.toRealPath()));
			requireThat(prunable(new Git(copy)), "copiedPrunable").isEqualTo(0L);
			requireThat(commonDirectory(campaign.resolve("worktree")), "originalCommon").
				isEqualTo(base.resolve(".git").toRealPath());
			requireThat(registeredWorktrees(new Git(base)), "originalWorktrees").
				isEqualTo(List.of(base.toRealPath(), campaign.resolve("worktree").toRealPath()));
			requireThat(fork.workspace().scanWorktree().entries(), "worktreeEntries").
				isEqualTo(working.snapshot().entries());
		}
	}

	/**
	 * Verifies that an optimization worktree whose registration the copied project lacks, so that its links cannot be
	 * repaired, is recreated as a worktree of the copy's repository that holds exactly the working candidate's files.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void unrepairableWorktreeIsRecreated() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(), Yielding.fileReplacer(), REGISTRAR);
			Path copy = root.resolve("copy");
			FileTrees.copy(base, copy);
			TemporaryDirectories.deleteRecursively(copy.resolve(".git/worktrees"));
			Path copiedCampaign = copy.resolve(CAMPAIGNS + "/c1");
			Path copiedWorktree = copiedCampaign.resolve("worktree");
			writeFile(copiedWorktree.resolve("leftover.md"), "leftover", READ_WRITE);

			ForkView fork = new GitForks(Yielding.fileReplacer(), REGISTRAR).open(copy, copiedCampaign);
			Overlay working = edited(fork);
			fork.workspace().reconnectWorktree(working);

			requireThat(commonDirectory(copiedWorktree), "common").isEqualTo(copy.resolve(".git").toRealPath());
			requireThat(registeredWorktrees(new Git(copy)), "worktrees").
				isEqualTo(List.of(copy.toRealPath(), copiedWorktree.toRealPath()));
			requireThat(fork.workspace().scanWorktree().entries(), "worktreeEntries").
				isEqualTo(working.snapshot().entries());
		}
	}

	/**
	 * Verifies that the links of a worktree whose registration belongs to another campaign are left alone: a campaign
	 * copied within the project, whose registration still names the original campaign's worktree, and a renamed
	 * campaign of a copied project, whose registration names the old campaign's worktree.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void leavesRegistrationOfAnotherCampaign() throws IOException
	{
		// Requirement: R-W17
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(), Yielding.fileReplacer(), REGISTRAR);
			Path copy = root.resolve("copy");
			FileTrees.copy(base, copy);
			Path sibling = base.resolve(CAMPAIGNS + "/c2");
			FileTrees.copy(base.resolve(CAMPAIGNS + "/c1"), sibling);
			Path renamed = Files.move(copy.resolve(CAMPAIGNS + "/c1"), copy.resolve(CAMPAIGNS + "/c3"));
			String siblingLink = Files.readString(sibling.resolve("worktree/.git"), UTF_8);
			String renamedLink = Files.readString(renamed.resolve("worktree/.git"), UTF_8);
			String copiedBacklink = Files.readString(copy.resolve(".git/worktrees/worktree/gitdir"), UTF_8);

			requireThat(REGISTRAR.repair(base, sibling), "sibling").isFalse();
			requireThat(REGISTRAR.repair(copy, renamed), "renamed").isFalse();

			requireThat(Files.readString(sibling.resolve("worktree/.git"), UTF_8), "siblingLink").
				isEqualTo(siblingLink);
			requireThat(Files.readString(renamed.resolve("worktree/.git"), UTF_8), "renamedLink").
				isEqualTo(renamedLink);
			requireThat(Files.readString(copy.resolve(".git/worktrees/worktree/gitdir"), UTF_8), "copiedBacklink").
				isEqualTo(copiedBacklink);
			requireThat(GitWorktreeRegistrar.isLinked(base, base.resolve(CAMPAIGNS + "/c1")), "originalLinked").
				isTrue();
		}
	}

	/**
	 * Verifies that removing the campaign of a moved project removes its optimization worktree and the record that
	 * the moved repository holds of it, although the worktree's links named the old location.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void removesMovedProjectsWorktree() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(), Yielding.fileReplacer(), REGISTRAR);
			Path moved = Files.move(base, root.resolve("moved"));
			Git git = new Git(moved);
			requireThat(prunable(git), "prunableBefore").isEqualTo(1L);
			Path campaign = moved.resolve(CAMPAIGNS + "/c1");

			new GitForks(Yielding.fileReplacer(), REGISTRAR).remove(moved, campaign);

			requireThat(Files.exists(campaign.resolve("worktree"), NOFOLLOW_LINKS), "worktreeExists").isFalse();
			requireThat(registeredWorktrees(git), "worktrees").isEqualTo(List.of(moved.toRealPath()));
		}
	}

	/**
	 * Returns a working candidate that differs from the fork's files, as one that a prompt author wrote.
	 *
	 * @param fork the fork
	 * @return the candidate
	 */
	private static Overlay edited(ForkView fork)
	{
		return Overlay.of(fork.inventory()).write(Path.of("prompt.md"), content("edited"), READ_WRITE);
	}

	/**
	 * Returns the common Git directory that a worktree's links lead Git to.
	 *
	 * @param worktree the worktree
	 * @return the directory's real path
	 * @throws IOException if Git fails
	 */
	private static Path commonDirectory(Path worktree) throws IOException
	{
		return Path.of(new Git(worktree).run("rev-parse", "--path-format=absolute", "--git-common-dir").strip()).
			toRealPath();
	}

	/**
	 * Returns the worktrees that a repository registers, its main worktree first.
	 *
	 * @param git the repository's Git
	 * @return the worktrees' real paths
	 * @throws IOException if Git fails or a worktree does not exist
	 */
	private static List<Path> registeredWorktrees(Git git) throws IOException
	{
		List<Path> worktrees = new ArrayList<>();
		for (String line : git.lines("worktree", "list", "--porcelain"))
		{
			if (line.startsWith("worktree "))
				worktrees.add(Path.of(line.substring("worktree ".length())).toRealPath());
		}
		return worktrees;
	}

	/**
	 * Returns how many worktrees of a repository Git reports as prunable, because their links name a location that
	 * does not exist.
	 *
	 * @param git the repository's Git
	 * @return the count
	 * @throws IOException if Git fails
	 */
	private static long prunable(Git git) throws IOException
	{
		return git.lines("worktree", "list", "--porcelain").stream().filter(line -> line.startsWith("prunable")).
			count();
	}

	/**
	 * Returns how many worktrees a repository records, its main worktree included.
	 *
	 * @param git the repository's Git
	 * @return the count
	 * @throws IOException if Git fails
	 */
	private static long worktreeCount(Git git) throws IOException
	{
		return git.lines("worktree", "list", "--porcelain").stream().filter(line -> line.startsWith("worktree ")).
			count();
	}

	/**
	 * A preparation checkout runs Git against the recorded source and leaves the base's ignore files unchanged.
	 *
	 * @throws IOException if the Git fixture cannot be used
	 */
	@Test
	public void preparesCheckoutWithoutEditingBase() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Path scratch = root.resolve("preparation");
			Git git = new Git(base);
			String head = git.lines("rev-parse", "HEAD").getFirst();
			String excludeBefore = Files.readString(excludeFile(base), UTF_8);
			String ignoreBefore = Files.readString(ignoreFile(base), UTF_8);
			Forks forks = new GitForks(Yielding.fileReplacer(), REGISTRAR);

			ForkView prepared = forks.prepare(base, scratch, Set.of(Path.of("ignored.md")));
			try
			{
				Path worktree = scratch.resolve("worktree");
				requireThat(new Git(worktree).lines("rev-parse", "HEAD"), "checkoutHead").isEqualTo(List.of(head));
				requireThat(Files.readString(worktree.resolve("ignored.md"), UTF_8), "participant").
					isEqualTo(Files.readString(base.resolve("ignored.md"), UTF_8));
				requireThat(prepared.ignoreNotice(), "ignoreNotice").isEmpty();
				requireThat(worktreeCount(git), "registeredWorktrees").isEqualTo(2L);
			}
			finally
			{
				forks.remove(base, scratch);
			}
			requireThat(worktreeCount(git), "remainingWorktrees").isEqualTo(1L);
			requireThat(Files.readString(ignoreFile(base), UTF_8), "gitignore").isEqualTo(ignoreBefore);
			requireThat(Files.readString(excludeFile(base), UTF_8), "exclude").isEqualTo(excludeBefore);
			requireThat(git.lines("status", "--porcelain", "--untracked-files=all"), "status").isEmpty();
		}
	}

	/**
	 * Verifies that creating a fork of a repository, diffing a file and removing the fork, all of which CAT does outside
	 * the sandbox, run no program that the repository's Git configuration names: not the monitor, a hook, a filter, a
	 * text converter, a filter that the configuration defines only inside linked worktrees, or the monitor or filter of
	 * a submodule.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void forkingRunsNoConfiguredProgram() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Git git = new Git(base);
			Path submodule = GitWorkTrees.create(base.resolve("submodule"));
			writeFile(submodule.resolve("part.md"), "part", READ_WRITE);
			GitWorkTrees.recordFiles(submodule);
			git.run("add", "submodule");
			git.run("commit", "--quiet", "--allow-empty", "-m", "add submodule");

			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			programs.nameAsMonitor(base);
			programs.nameAsFilter(base, "local", "prompt.md");
			MarkerPrograms.addAttributes(base, "prompt.md diff=converted");
			git.run("config", "diff.converted.textconv", programs.copyingCommand("textconv"));
			String conditional = root.resolve("conditional").toString();
			git.run("config", "--file", conditional, "filter.linked.clean", programs.copyingCommand("linked-clean"));
			git.run("config", "--file", conditional, "filter.linked.smudge", programs.copyingCommand("linked-smudge"));
			git.run("config", "includeIf.gitdir:**/worktrees/**.path", conditional);
			MarkerPrograms.addAttributes(base, ".gitignore filter=linked");
			programs.nameAsMonitor(submodule);
			programs.nameAsFilter(submodule, "nested", "*.md");
			// Git reads a file through its clean filter when the file's time differs from the recorded one
			Files.setLastModifiedTime(base.resolve("prompt.md"), FileTime.fromMillis(0));
			Files.setLastModifiedTime(submodule.resolve("part.md"), FileTime.fromMillis(0));
			programs.installHook(base, "post-checkout");
			programs.installHook(base, "post-index-change");
			programs.installHook(base, "reference-transaction");
			Path campaign = base.resolve(CAMPAIGNS + "/c1");

			Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR);
			Files.writeString(base.resolve("prompt.md"), "edited", UTF_8);
			String diff = Fork.diff(base, List.of(Path.of("prompt.md")));
			REGISTRAR.remove(base, campaign);

			requireThat(programs.ran(), "ran").isEmpty();
			requireThat(diff, "diff").contains("+edited");
		}
	}

	/**
	 * Verifies that uncommitted files inside a submodule leave the base clean, so that a fork is created, and that
	 * creating it runs no filter of the submodule.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void forksBaseWithUncommittedSubmoduleFiles() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Git git = new Git(base);
			Path submodule = GitWorkTrees.create(base.resolve("submodule"));
			writeFile(submodule.resolve("part.md"), "part", READ_WRITE);
			GitWorkTrees.recordFiles(submodule);
			git.run("add", "submodule");
			git.run("commit", "--quiet", "--allow-empty", "-m", "add submodule");
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			programs.nameAsFilter(submodule, "nested", "*.md");
			Files.writeString(submodule.resolve("part.md"), "edited", UTF_8);
			Files.writeString(submodule.resolve("untracked.md"), "untracked", UTF_8);
			Path campaign = base.resolve(CAMPAIGNS + "/c1");

			Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR);
			REGISTRAR.remove(base, campaign);

			requireThat(programs.ran(), "ran").isEmpty();
		}
	}

	/**
	 * Verifies that creating a fork runs no filter of a repository nested in a submodule's work tree, when the
	 * submodule's {@code core.worktree} points to a folder other than the submodule's own.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void forkingRunsNoFilterInMovedSubmoduleTree() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Git git = new Git(base);
			Path submodule = GitWorkTrees.create(base.resolve("submodule"));
			Path nested = GitWorkTrees.create(submodule.resolve("moved/nested"));
			writeFile(nested.resolve("part.md"), "part", READ_WRITE);
			GitWorkTrees.recordFiles(nested);
			String commit = new Git(nested).lines("rev-parse", "HEAD").getFirst();
			Git submoduleGit = new Git(submodule);
			// The index records the path in the work tree, which the configuration names relative to ".git"
			submoduleGit.run("update-index", "--add", "--cacheinfo", "160000," + commit + ",nested");
			submoduleGit.run("commit", "--quiet", "--allow-empty", "-m", "add nested");
			submoduleGit.run("config", "core.worktree", "../moved");
			git.run("add", "submodule");
			git.run("commit", "--quiet", "--allow-empty", "-m", "add submodule");
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			programs.nameAsFilter(nested, "nested", "*.md");
			// Git reads a file through its clean filter when the file's time differs from the recorded one
			Files.setLastModifiedTime(nested.resolve("part.md"), FileTime.fromMillis(0));
			Path campaign = base.resolve(CAMPAIGNS + "/c1");

			Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR);
			REGISTRAR.remove(base, campaign);

			requireThat(programs.ran(), "ran").isEmpty();
		}
	}

	/**
	 * Verifies that creating a fork prints no object with {@code git show} and starts no program that checks a signature
	 * when the base records {@code .gitignore} as a submodule that names a signed commit, and the configuration's default
	 * format prints the result of that check. The base is refused as changed, because a repository at another commit
	 * lies in the submodule's folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void forkingRunsNoCheckOfIgnoreFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Git unrestricted = GitWorkTrees.inTestRepository(base);
			String signed = GitWorkTrees.storeSignedCommit(base);
			unrestricted.run("rm", "--quiet", "--cached", ".gitignore");
			unrestricted.run("update-index", "--add", "--cacheinfo", "160000," + signed + ",.gitignore");
			new Git(base).run("commit", "--quiet", "--allow-empty", "-m", "record a submodule");
			Files.delete(ignoreFile(base));
			Files.delete(base.resolve("ignored.md"));
			GitWorkTrees.recordFiles(GitWorkTrees.create(ignoreFile(base)));
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			Git git = new Git(base);
			git.run("config", "gpg.program", programs.writeProgram(root.resolve("verifier"), "verifier").toString());
			git.run("config", "format.pretty", "format:%GG");
			Path campaign = base.resolve(CAMPAIGNS + "/c1");
			Path commands = root.resolve("commands");
			// Only a shell script passes every argument on unchanged. Windows would start a batch file, and cmd.exe reads
			// the "|" and "^" in the patterns that Git receives as its own operators.
			boolean recordsCommands = PortableFiles.hasModes(root);

			try (Git.ProgramChoice _ = recordingGit(root, commands, recordsCommands))
			{
				IOException refusal = expectThrows(IOException.class,
					() -> Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR));

				if (recordsCommands)
				{
					List<String> words = List.of(Files.readString(commands, UTF_8).split("\\s+"));
					// "status" shows that the commands of this fork are recorded
					requireThat(words, "words").contains("status").doesNotContain("show");
				}
				requireThat(refusal, "refusal").isInstanceOf(WorkspaceException.class);
				requireThat(refusal.getMessage(), "message").contains(".gitignore");
				requireThat(programs.ran(), "ran").isEmpty();
			}
		}
	}

	/**
	 * Verifies that no filter of a submodule runs when a symbolic link replaces the submodule's folder, and that creating
	 * a fork is refused with a message that names the submodule's path. Depending on its version, Git either enters the
	 * linked folder and reports the link as a changed type, or refuses to report the status at all.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void forkingRunsNoFilterInLinkedSubmodule() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Git git = new Git(base);
			Path submodule = GitWorkTrees.create(base.resolve("submodule"));
			writeFile(submodule.resolve("part.md"), "part", READ_WRITE);
			GitWorkTrees.recordFiles(submodule);
			git.run("add", "submodule");
			git.run("commit", "--quiet", "--allow-empty", "-m", "add submodule");
			Path target = Files.move(submodule, root.resolve("target"));
			Files.createSymbolicLink(submodule, target);
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			programs.nameAsFilter(target, "linked", "*.md");
			// Git reads a file through its clean filter when the file's time differs from the recorded one
			Files.setLastModifiedTime(target.resolve("part.md"), FileTime.fromMillis(0));
			Path campaign = base.resolve(CAMPAIGNS + "/c1");

			IOException refusal = expectThrows(IOException.class,
				() -> Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR));

			if (refusal instanceof WorkspaceException)
				requireThat(refusal.getMessage(), "message").contains("\n T submodule");
			else
			{
				requireThat(refusal.getMessage(), "message").
					contains("expected submodule path 'submodule' not to be a symbolic link");
			}
			requireThat(programs.ran(), "ran").isEmpty();
		}
	}

	/**
	 * Verifies that adding a worktree whose files cannot be checked out fails and leaves neither the worktree nor its
	 * registration.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void failedCheckoutLeavesNoWorktree() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Git git = new Git(base);
			String blob = git.lines("rev-parse", "HEAD:prompt.md").getFirst();
			Path object = base.resolve(".git/objects").resolve(blob.substring(0, 2)).resolve(blob.substring(2));
			// Windows refuses to delete a file that is read-only, as Git makes its objects
			requireThat(object.toFile().setWritable(true), "writable").isTrue();
			Files.delete(object);
			Path campaign = root.resolve("campaign");

			expectThrows(IOException.class, () -> REGISTRAR.add(base, campaign));

			requireThat(worktreeCount(git), "registeredWorktrees").isEqualTo(1L);
			requireThat(Files.exists(campaign.resolve("worktree"), NOFOLLOW_LINKS), "worktree").isFalse();
		}
	}

	/**
	 * Verifies that CAT's lines are appended to the base's {@code .gitignore}, unstaged and nowhere else, when Git does
	 * not ignore CAT's session directories, so campaign files never make the base dirty, and that the fork reports it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void addsIgnoreLinesWhenSessionsAreNotIgnored() throws IOException
	{
		// Requirement: R-W1
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			String excludeBefore = Files.readString(excludeFile(base), UTF_8);

			Fork fork = Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(), Yielding.fileReplacer(), REGISTRAR);

			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, base.resolve(CAMPAIGNS + "/c1")).
				reportsIgnoreNoticeOnlyAtCreation(fork, true);
			requireThat(Files.readString(ignoreFile(base), UTF_8), "gitignore").isEqualTo("ignored.md\n" + IGNORE_LINES);
			requireThat(Files.readString(excludeFile(base), UTF_8), "exclude").isEqualTo(excludeBefore);
			requireThat(Files.isDirectory(base.resolve(CAMPAIGNS + "/c1")), "campaignExists").isTrue();
			requireThat(new Git(base).lines("status", "--porcelain", "--untracked-files=all"), "status").
				isEqualTo(List.of(" M .gitignore"));
		}
	}

	/**
	 * Verifies that {@code .gitignore} is left alone when Git already ignores CAT's session directories through another
	 * ignore source, here the repository's local exclude.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void leavesGitignoreWhenAlreadyIgnored() throws IOException
	{
		// Requirement: R-W1
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Files.writeString(excludeFile(base), ".cat/sessions\n", UTF_8, StandardOpenOption.APPEND);
			String ignoreBefore = Files.readString(ignoreFile(base), UTF_8);

			Fork fork = Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(), Yielding.fileReplacer(), REGISTRAR);

			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, base.resolve(CAMPAIGNS + "/c1")).
				reportsIgnoreNoticeOnlyAtCreation(fork, false);
			requireThat(Files.readString(ignoreFile(base), UTF_8), "gitignore").isEqualTo(ignoreBefore);
		}
	}

	/**
	 * Verifies that a second campaign in the same repository accepts a base whose only change is the lines that the
	 * first campaign appended to {@code .gitignore}, and does not append them again.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void appendsIgnoreLinesOnlyOnce() throws IOException
	{
		// Requirement: R-W1
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);

			Fork first = Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(), Yielding.fileReplacer(), REGISTRAR);
			Fork second = Fork.create(base, base.resolve(CAMPAIGNS + "/c2"), Set.of(), Yielding.fileReplacer(), REGISTRAR);

			requireThat(first.ignoreNotice(), "firstNotice").isPresent();
			requireThat(second.ignoreNotice(), "secondNotice").isEmpty();
			requireThat(Files.readString(ignoreFile(base), UTF_8), "gitignore").isEqualTo("ignored.md\n" + IGNORE_LINES);
			requireThat(base.resolve(CAMPAIGNS + "/c2/worktree"), "secondWorktree").isDirectory();
		}
	}

	/**
	 * Verifies that a base without a committed {@code .gitignore} receives one that holds only CAT's lines, and that a
	 * later campaign accepts that untracked file as the base's only change.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void acceptsUntrackedGitignoreOfIgnoreLines() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Git git = new Git(base);
			GitWorkTrees.inTestRepository(base).run("rm", "--quiet", "--cached", ".gitignore");
			git.run("commit", "--quiet", "--allow-empty", "-m", "no ignore file");
			Files.delete(ignoreFile(base));
			Files.delete(base.resolve("ignored.md"));

			Fork first = Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(), Yielding.fileReplacer(), REGISTRAR);
			Fork second = Fork.create(base, base.resolve(CAMPAIGNS + "/c2"), Set.of(), Yielding.fileReplacer(), REGISTRAR);

			requireThat(first.ignoreNotice(), "firstNotice").isPresent();
			requireThat(second.ignoreNotice(), "secondNotice").isEmpty();
			requireThat(Files.readString(ignoreFile(base), UTF_8), "gitignore").isEqualTo(IGNORE_LINES);
			requireThat(git.lines("status", "--porcelain", "--untracked-files=all"), "status").
				isEqualTo(List.of("?? .gitignore"));
		}
	}

	/**
	 * Verifies that the optimization worktree is a detached checkout at the base's {@code HEAD}, and that it holds the
	 * recorded ignored and external participants as well as the tracked files.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void createsDetachedWorktreeAtHead() throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Git git = new Git(base);
			Path external = writeFile(root.resolve("external/shared.md"), "shared", READ_WRITE);

			Fork fork = Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(Path.of("ignored.md"), external),
				Yielding.fileReplacer(), REGISTRAR);

			Path worktreeDirectory = base.resolve(CAMPAIGNS + "/c1/worktree");
			// The base is listed first, with its commit on the line that starts with "HEAD "
			List<String> worktrees = git.lines("worktree", "list", "--porcelain");
			requireThat(worktrees.stream().filter(line -> line.startsWith("worktree ")).count(), "worktrees").
				isEqualTo(2L);
			String head = worktrees.stream().filter(line -> line.startsWith("HEAD ")).findFirst().orElseThrow().
				substring("HEAD ".length());
			// The branch header names the checked-out commit and the branch. The only change is the recorded base's
			// .gitignore, which holds the lines that CAT appended to the base
			List<String> worktreeStatus = new Git(worktreeDirectory).lines("status", "--porcelain=v2", "--branch");
			requireThat(worktreeStatus.subList(0, 2), "worktreeStatus").
				isEqualTo(List.of("# branch.oid " + head, "# branch.head (detached)"));
			requireThat(worktreeStatus.size(), "worktreeStatus.size").isEqualTo(3);
			requireThat(worktreeStatus.getLast(), "worktreeChange").startsWith("1 .M ").endsWith(" .gitignore");
			requireThat(Files.readString(worktreeDirectory.resolve(".gitignore"), UTF_8), "worktreeGitignore").
				isEqualTo("ignored.md\n" + IGNORE_LINES);
			requireThat(Files.readString(worktreeDirectory.resolve("prompt.md"), UTF_8), "trackedFile").
				isEqualTo("prompt");
			requireThat(Files.isSymbolicLink(worktreeDirectory.resolve("alias.md")), "trackedLink").isTrue();
			requireThat(Files.readString(worktreeDirectory.resolve("ignored.md"), UTF_8), "ignoredParticipant").
				isEqualTo("ignored");
			requireThat(fork.workspace().scanWorktree().entries(), "worktreeEntries").
				isEqualTo(fork.inventory().entries());
		}
	}

	/**
	 * Verifies that a participant that a later selection omits leaves the fork's files, the worktree and the reopened
	 * fork, that the files the fork was created with stay, and that selecting it again restores its recorded copy
	 * rather than the live file.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void leavesOutDeselectedParticipants() throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = project(root);
			Path campaign = root.resolve("campaign");
			storeFork(base, campaign);
			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, campaign).
				leavesOutDeselectedParticipants();
		}
	}

	/**
	 * Verifies that the targets outside the project that a participant's link reaches leave the fork's files with the
	 * participant, unless a participant that stays selected reaches them too, and that selecting the participant again
	 * restores their recorded copies rather than the live files.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void leavesOutTargetsOfDeselectedParticipants() throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = project(root);
			Path shared = writeFile(root.resolve("external/shared.md"), "shared", READ_WRITE);
			Path only = writeFile(root.resolve("external/only.md"), "only", READ_WRITE);
			Path alias = Files.createSymbolicLink(Files.createDirectories(root.resolve("elsewhere")).
				resolve("alias.md"), shared);
			Files.delete(base.resolve("ignored.md"));
			Files.createSymbolicLink(base.resolve("ignored.md"), only);
			Path campaign = root.resolve("campaign");
			storeFork(base, campaign);
			Forks forks = new GitForks(Yielding.fileReplacer(), REGISTRAR);
			ForkView fork = forks.open(base, campaign).selectParticipants(base, Set.of(Path.of("ignored.md"), alias));
			requireThat(fork.inventory().entries().keySet(), "selected").contains(only).contains(shared);

			ForkView narrowed = fork.selectParticipants(base, Set.of(alias));

			requireThat(narrowed.inventory().entries().keySet(), "narrowed").doesNotContain(only).contains(shared);
			requireThat(forks.open(base, campaign).inventory(), "reopened").isEqualTo(narrowed.inventory());

			writeFile(only, "changed", READ_WRITE);
			ForkView restored = narrowed.selectParticipants(base, Set.of(Path.of("ignored.md"), alias));
			requireThat(restored.inventory().entries().get(only), "restored").isEqualTo(file("only"));
		}
	}

	/**
	 * Verifies that extending a fork records a participant without changing the campaign's current fork or its
	 * worktree, that a reopened fork includes the recorded participant but not one that was never recorded, and that
	 * adopting the extension makes it current while the earlier fork stays available as a version.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void extensionBecomesCurrentWhenAdopted() throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = project(root);
			Path campaign = root.resolve("campaign");
			storeFork(base, campaign);
			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, campaign).
				extensionBecomesCurrentWhenAdopted();
		}
	}

	/**
	 * Verifies that participants added after creation are recorded and written into the worktree, that held paths
	 * are left alone, and that a missing path is refused by name.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void addsParticipantsAfterCreation() throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = project(root);
			Path campaign = root.resolve("campaign");
			storeFork(base, campaign);
			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, campaign).
				addsParticipantsAfterCreation();
		}
	}

	/**
	 * Verifies that the fork records the tracked files, modes and links, and copies the ignored and external
	 * participants into campaign storage.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void recordsTrackedAndParticipantFiles() throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Path external = writeFile(root.resolve("external/shared.md"), "shared", READ_WRITE);

			Fork fork = Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(Path.of("ignored.md"), external),
				Yielding.fileReplacer(), REGISTRAR);

			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, base.resolve(CAMPAIGNS + "/c1")).
				recordsTrackedAndParticipantFiles(fork, external);
			requireThat(fork.inventory().entries().get(Path.of("alias.md")), "link").
				isEqualTo(new SymbolicLink(Path.of("prompt.md")));
		}
	}

	/**
	 * Verifies that a participant that does not exist stops the fork before the worktree is added.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void missingParticipantCreatesNoWorktree() throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Path campaign = base.resolve(CAMPAIGNS + "/c1");

			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base, campaign).
				missingParticipantCreatesNoWorktree();
		}
	}

	/**
	 * Verifies that a failure while the first candidate is written into the new worktree removes the worktree
	 * registration, the worktree and the fork storage, keeps the {@code .gitignore} lines, and lets a retry succeed. The
	 * failure comes from a regular file where the mirror of external files must be a directory.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void undoesForkWhenMaterializeFails() throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Git git = new Git(base);
			Path external = writeFile(root.resolve("external/shared.md"), "shared", READ_WRITE);
			Path campaign = base.resolve(CAMPAIGNS + "/c1");
			Path blocker = writeFile(campaign.resolve("worktree-external"), "not a directory", READ_WRITE);

			try
			{
				Fork.create(base, campaign, Set.of(external), Yielding.fileReplacer(), REGISTRAR);
				throw new AssertionError("A failure while materializing must fail the fork");
			}
			catch (WorkspaceException e)
			{
				throw new AssertionError("The failure must come from the file system, not a refusal", e);
			}
			catch (IOException _)
			{
				// Expected
			}
			requireThat(git.lines("worktree", "list"), "worktrees").size().isEqualTo(1);
			requireThat(Files.exists(campaign.resolve("worktree")), "worktreeExists").isFalse();
			requireThat(Files.exists(campaign.resolve("fork")), "forkExists").isFalse();
			requireThat(Files.readString(ignoreFile(base), UTF_8), "gitignore").isEqualTo("ignored.md\n" + IGNORE_LINES);
			Files.delete(blocker);

			Fork.create(base, campaign, Set.of(external), Yielding.fileReplacer(), REGISTRAR);

			requireThat(campaign.resolve("worktree"), "worktree").isDirectory();
			requireThat(git.lines("worktree", "list"), "retryWorktrees").size().isEqualTo(2);
		}
	}

	/**
	 * Verifies that a failure to add the worktree removes the fork storage, leaves a directory that CAT did not create
	 * alone, and lets a retry succeed.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void undoesForkWhenWorktreeCannotBeAdded() throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Git git = new Git(base);
			Path campaign = base.resolve(CAMPAIGNS + "/c1");
			Path foreign = writeFile(campaign.resolve("worktree/foreign.txt"), "not CAT's", READ_WRITE);

			try
			{
				Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR);
				throw new AssertionError("A worktree directory that is not empty must fail the fork");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("worktree");
			}
			requireThat(git.lines("worktree", "list"), "worktrees").size().isEqualTo(1);
			requireThat(Files.exists(campaign.resolve("fork")), "forkExists").isFalse();
			requireThat(Files.readString(foreign, UTF_8), "foreign").isEqualTo("not CAT's");
			Files.delete(foreign);

			Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR);

			requireThat(campaign.resolve("worktree/prompt.md"), "prompt").isRegularFile();
		}
	}

	/**
	 * Verifies that a Git failure while checking whether CAT's session directories are ignored is not taken for "not
	 * ignored": nothing is appended, and the fork carries on with a notice that names the failure. Git cannot check a
	 * path beyond a symbolic link, so an ignored link at {@code .cat} makes the check fail with exit status 128.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void reportsGitFailureOfIgnoreCheck() throws IOException
	{
		// Requirement: R-W1
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Files.createSymbolicLink(base.resolve(".cat"), Path.of("elsewhere"));
			// Ignoring the link keeps the base clean, so the fork reaches the ignore check
			Files.writeString(excludeFile(base), "/.cat\n", UTF_8, StandardOpenOption.APPEND);
			String ignoreBefore = Files.readString(ignoreFile(base), UTF_8);
			Path campaign = root.resolve("campaign");

			Fork fork = Fork.create(base, campaign, Set.of(), Yielding.fileReplacer(), REGISTRAR);

			requireThat(fork.ignoreNotice().orElseThrow(), "notice").contains("CAT could not add /.cat/sessions/").
				contains("check-ignore").contains("status 128");
			requireThat(campaign.resolve("worktree"), "worktree").isDirectory();
			requireThat(Files.readString(ignoreFile(base), UTF_8), "gitignore").isEqualTo(ignoreBefore);
		}
	}

	/**
	 * Verifies that a fork of a linked worktree registers its worktree in the repository's common Git directory, where
	 * Git registers every linked worktree.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void registersLinkedBaseWorktreeInCommonDir() throws IOException
	{
		// Requirement: R-W2
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path main = repository(root);
			Path base = root.resolve("linked");
			new Git(main).run("worktree", "add", "--quiet", "--detach", base.toString(), "HEAD");
			writeFile(base.resolve("ignored.md"), "ignored", READ_WRITE);

			Fork.create(base, base.resolve(CAMPAIGNS + "/c1"), Set.of(), Yielding.fileReplacer(), REGISTRAR);

			requireThat(base.resolve(CAMPAIGNS + "/c1/worktree/prompt.md"), "prompt").isRegularFile();
			requireThat(main.resolve(".git/worktrees/worktree/HEAD"), "registration").isRegularFile();
		}
	}

	/**
	 * Verifies that the tracked files are the files that the Git index records, that the tracked links are those it
	 * records as symbolic links, without its regular or executable files, that unchanged files have no diff, and that a
	 * directory outside a Git work tree has no tracked links.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void listsTrackedLinks() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Path unmanaged = project(root);

			ForksContract repositoryForks = new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), base,
				base.resolve(CAMPAIGNS + "/c1"));
			repositoryForks.reportsTrackedFiles(Set.of(Path.of(".gitignore"), Path.of("prompt.md"),
				Path.of(ProgramFixture.name("run")), Path.of("alias.md")));
			repositoryForks.reportsTrackedLinks(Set.of(Path.of("alias.md")));
			repositoryForks.unchangedSelectionHasNoDiff(List.of(Path.of("prompt.md")));
			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), unmanaged, root.resolve("campaign")).
				hasNoTrackedLinksOutsideRepository();
		}
	}

	/**
	 * Verifies the empty-selection diff contract with an unmanaged project, without invoking Git in the check.
	 *
	 * @throws IOException if the fixture or contract check fails
	 */
	@Test
	public void emptySelectionHasNoDiff() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			new ForksContract(new GitForks(Yielding.fileReplacer(), REGISTRAR), project(root), root.resolve("campaign")).
				emptySelectionHasNoDiff();
		}
	}

	/**
	 * Verifies that the diff of the selected paths holds a patch for each selected path that differs from
	 * {@code HEAD}: an edited file, a file that {@code HEAD} lacks and a deleted file. A changed tracked file and an
	 * untracked file that the selection leaves out have no patch, and reporting the diff leaves the repository's
	 * index unchanged.
	 *
	 * @throws IOException if the fixture cannot be created or Git fails
	 */
	@Test
	public void diffHoldsOnlySelectedChanges() throws IOException
	{
		// Requirement: R-W8
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-fork-"));
			Path base = repository(root);
			Git git = new Git(base);
			String program = ProgramFixture.name("run");
			writeFile(base.resolve("prompt.md"), "edited prompt\n", READ_WRITE);
			writeFile(base.resolve("added.md"), "added rule\n", READ_WRITE);
			Files.delete(base.resolve(program));
			writeFile(base.resolve(".gitignore"), "ignored.md\nunselected edit\n", READ_WRITE);
			writeFile(base.resolve("other.md"), "unselected file\n", READ_WRITE);
			List<String> statusBefore = git.lines("status", "--porcelain", "--untracked-files=all");

			String diff = new GitForks(Yielding.fileReplacer(), REGISTRAR).diff(base,
				List.of(Path.of("prompt.md"), Path.of("added.md"), Path.of(program)));

			// Each file's patch starts with a "diff --git a/<path> b/<path>" header
			Set<String> patched = diff.lines().filter(line -> line.startsWith("diff --git ")).
				map(line -> line.substring(line.lastIndexOf(" b/") + " b/".length())).
				collect(Collectors.toSet());
			requireThat(patched, "patched").isEqualTo(Set.of("prompt.md", "added.md", program));
			requireThat(diff, "diff").contains("-prompt").contains("+edited prompt").
				contains("new file mode").contains("+added rule").contains("deleted file mode").
				doesNotContain("unselected");
			requireThat(git.lines("status", "--porcelain", "--untracked-files=all"), "status").
				isEqualTo(statusBefore);
		}
	}

	/**
	 * Creates a project directory that holds {@code prompt.md} and {@code ignored.md}, without Git.
	 *
	 * @param root the directory that owns the fixture
	 * @return the project directory
	 * @throws IOException if the project cannot be created
	 */
	private static Path project(Path root) throws IOException
	{
		Path base = Files.createDirectories(root.resolve("project"));
		writeFile(base.resolve("prompt.md"), "prompt", READ_WRITE);
		writeFile(base.resolve("ignored.md"), "ignored", READ_WRITE);
		return base;
	}

	/**
	 * Stores in campaign storage what creating a fork of a clean base leaves there: the recorded files, here only
	 * {@code prompt.md}, and the optimization worktree. Changing a fork's participants reads and writes only that
	 * storage, so the fork needs no Git repository.
	 *
	 * @param base the project directory
	 * @param campaign the campaign storage directory
	 * @throws IOException if the storage cannot be written
	 */
	private static void storeFork(Path base, Path campaign) throws IOException
	{
		ForkTree.record(base, campaign, Set.of(Path.of("prompt.md")));
		Files.createDirectories(campaign.resolve("worktree"));
	}

	/**
	 * Returns the {@code .gitignore} of the repository's top-level directory.
	 *
	 * @param base the base worktree
	 * @return the file
	 */
	private static Path ignoreFile(Path base)
	{
		return base.resolve(".gitignore");
	}

	/**
	 * Returns the repository's local exclude file.
	 *
	 * @param base the repository directory
	 * @return the exclude file
	 */
	private static Path excludeFile(Path base)
	{
		return base.resolve(".git/info/exclude");
	}

	/**
	 * Has the calling thread start, in place of Git, a shell script that records the arguments of each start and then
	 * runs the {@code git} on {@code PATH} with them.
	 *
	 * @param directory the directory that receives the script, outside every repository
	 * @param record    the file to which the script appends one line for each start, holding its arguments
	 * @param records   {@code false} to keep the calling thread's Git program, as on a system that cannot run the script
	 * @return the choice, whose closing restores the calling thread's Git program
	 * @throws IOException if the script cannot be written
	 */
	private static Git.ProgramChoice recordingGit(Path directory, Path record, boolean records) throws IOException
	{
		if (!records)
		{
			return () ->
			{
			};
		}
		Path script = directory.resolve("recording-git");
		Files.writeString(script, "#!/bin/sh\nprintf '%s\\n' \"$*\" >>'" + record + "'\nexec git \"$@\"\n", UTF_8);
		requireThat(script.toFile().setExecutable(true), "executable").isTrue();
		return Git.useProgram(script);
	}

	/**
	 * Copies the repository that {@link #createTemplate()} created: one commit that holds ordinary files, an
	 * executable and a link, and an ignored file. Its configuration owns every setting that a global configuration
	 * could change.
	 *
	 * @param root the directory that owns the fixture
	 * @return the repository directory
	 * @throws IOException if the repository cannot be copied
	 */
	private Path repository(Path root) throws IOException
	{
		Path base = root.resolve("repository");
		FileTrees.copy(template.resolve("repository"), base);
		return base;
	}
}
