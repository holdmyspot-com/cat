package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.contract.RecordedTrial;
import com.holdmyspot.cat.common.optimizer.contract.TrialRecord;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.runner.HarnessProjectRepository;
import com.holdmyspot.cat.common.runner.HarnessProjectRepository.Identity;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.ResultsCopy;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.secrets.HarnessProjectRepositoryAccess;
import com.holdmyspot.cat.common.secrets.HarnessProjectRepositorySecrets;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the identity and the environment that {@link HarnessProjectRepository} uses for a copied project's baseline.
 * <p>
 * The decisions are tested by calling the methods that make them with the values that Git gives. Real Git runs only
 * in the end-to-end checks of what Git does with the commands and with the stub directory's ignore rule.
 */
public final class HarnessProjectRepositoryTest
{
	private static final Identity FIXTURE = new Identity("CAT fixture", "cat-fixture@example.invalid");
	private static final HarnessProjectRepositoryAccess ACCESS =
		HarnessProjectRepositorySecrets.getHarnessProjectRepositoryAccess();

	/**
	 * Creates the test.
	 */
	public HarnessProjectRepositoryTest()
	{
	}

	/**
	 * Verifies that the copy's commits use the host's name and email.
	 */
	@Test
	public void usesHostIdentity()
	{
		requireThat(ACCESS.identity("A User", "user@example.test"), "identity").
			isEqualTo(new Identity("A User", "user@example.test"));
	}

	/**
	 * Verifies that a host that lacks a name or an email, or both, selects the complete fixture identity and
	 * discards the value that the host has.
	 */
	@Test
	public void fallsBackWhenHostIdentityIsIncomplete()
	{
		requireThat(ACCESS.identity(null, null), "none").isEqualTo(FIXTURE);
		requireThat(ACCESS.identity("A User", null), "emailMissing").isEqualTo(FIXTURE);
		requireThat(ACCESS.identity(null, "user@example.test"), "nameMissing").isEqualTo(FIXTURE);
	}

	/**
	 * Verifies that each command that creates a copied project's repository starts the Git program that the calling
	 * thread chose, not the one that {@code PATH} names.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void startsChosenGit() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-git-"));
			Path checked = root.resolve("checked").resolve("git");
			Path project = Files.createDirectory(root.resolve("project"));
			List<String> programs = new ArrayList<>();
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield,
				Clock.systemUTC(), builder ->
				{
					programs.add(builder.command().getFirst());
					return new SucceededGit();
				});

			try (Git.ProgramChoice _ = Git.useProgram(checked))
			{
				HarnessProjectRepository.initialize(root, project, root.resolve("session"), Map.of("PATH", ""),
					executables, null, List.of());
			}

			requireThat(Set.copyOf(programs), "programs").isEqualTo(Set.of(checked.toString()));
		}
	}

	/**
	 * Verifies how {@code git config --get} results read, as Git 2.43.0 gives them: status 0 and the value with a final
	 * line feed for a set key, status 1 with no output for an unset key, and status 128 with a message for a failure.
	 *
	 * @throws IOException if a result that denotes a value or a missing value is refused
	 */
	@Test
	public void readsConfigurationResult() throws IOException
	{
		List<String> command = List.of("git", "config", "--get", "user.name");

		requireThat(ACCESS.identityValue(command, 0, "A User\n", ""), "set").isEqualTo("A User");
		requireThat(ACCESS.identityValue(command, 0, "A User", ""), "withoutLineFeed").isEqualTo("A User");
		requireThat(ACCESS.identityValue(command, 1, "", ""), "unset").isNull();
	}

	/**
	 * Verifies that a failed lookup, including status one with output or a message, is a Git failure that names the
	 * command, rather than a missing configuration value.
	 */
	@Test
	public void rejectsFailedConfigurationResult()
	{
		List<String> command = List.of("git", "config", "--get", "user.name");
		Map<String, Object[]> results = Map.of(
			"failure", new Object[]{128, "", "fatal: bad config line 1 in file x"},
			"statusOneWithOutput", new Object[]{1, "unexpected output", ""},
			"statusOneWithMessage", new Object[]{1, "", "error: could not lock config file"});
		for (Map.Entry<String, Object[]> result : results.entrySet())
		{
			try
			{
				ACCESS.identityValue(command, (Integer) result.getValue()[0], (String) result.getValue()[1],
					(String) result.getValue()[2]);
				throw new AssertionError(result.getKey() + " was accepted");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), result.getKey() + ".message").contains("git, config, --get, user.name");
			}
		}
	}

	/**
	 * Verifies Git runs with a session-owned home, without system configuration or prompts, and keeps only the
	 * approved parent variables.
	 */
	@Test
	public void isolatesGitFromUserConfiguration()
	{
		Path gitHome = Path.of("session", "git-home");
		Map<String, String> parent = Map.of("PATH", "/bin", "HOME", "/home/user", "GIT_DIR", "/elsewhere",
			"GIT_CONFIG_GLOBAL", "/home/user/.gitconfig");

		Map<String, String> environment = ACCESS.environment(parent, gitHome);

		requireThat(environment, "environment").isEqualTo(Map.of("PATH", "/bin", "HOME", gitHome.toString(),
			"GIT_CONFIG_NOSYSTEM", "1", "GIT_TERMINAL_PROMPT", "0", "GIT_AUTHOR_DATE", "@946684800 +0000",
			"GIT_COMMITTER_DATE", "@946684800 +0000"));
	}

	/**
	 * Copies a one-file fixture to a new project, initializes it and returns its baseline commit hash.
	 *
	 * @param sourceProject the source project whose Git identity is inherited
	 * @param sessionFolder the session folder, created by this method; the project is its {@code project} child
	 * @param content       the fixture file's content
	 * @param parent        the parent environment
	 * @return the hash of the project's {@code HEAD}
	 * @throws IOException if the fixture cannot be created or initialization fails
	 */
	private static String baselineHash(Path sourceProject, Path sessionFolder, String content, Map<String, String> parent)
		throws IOException
	{
		Path project = Files.createDirectories(sessionFolder.resolve("project"));
		Files.writeString(project.resolve("file.txt"), content, UTF_8);
		HarnessProjectRepository.initialize(sourceProject, project, sessionFolder, parent, Yielding.executableFiles(),
			null, List.of());
		return new Git(project).lines("rev-parse", "HEAD").getFirst();
	}

	/**
	 * Verifies, end to end through real Git, that initialization makes the copy a repository whose one commit holds
	 * the copied files, is authored by the host's identity, and whose configuration disables background maintenance.
	 * Two copies of the same fixture have the same baseline hash and fixed commit dates; different content changes
	 * the hash. These three one-file copies also supply the commit and configuration checks, avoiding a fourth copy.
	 *
	 * @throws IOException if the fixture cannot be created or initialization fails
	 */
	@Test
	public void commitsBaselineAsHostIdentity() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-identity-"));
			Path sourceProject = GitWorkTrees.notIgnoring(root.resolve("source"));
			Path hostConfiguration = Files.writeString(root.resolve("host.gitconfig"),
				"[user]\n\tname = A User\n\temail = user@example.test\n", UTF_8);
			Map<String, String> parent = parentEnvironment(root, hostConfiguration);

			String first = baselineHash(sourceProject, root.resolve("first"), "content", parent);
			String second = baselineHash(sourceProject, root.resolve("second"), "content", parent);
			String other = baselineHash(sourceProject, root.resolve("other"), "other content", parent);

			requireThat(second, "second").isEqualTo(first);
			requireThat(other, "other").isNotEqualTo(first);
			Git git = GitWorkTrees.inTestRepository(root.resolve("first").resolve("project"));
			List<String> dates = git.lines("log", "--format=%at %ct");
			requireThat(dates, "dates").isEqualTo(List.of("946684800 946684800"));
			List<String> commits = git.lines("log", "--format=%an <%ae> %s");
			requireThat(commits, "commits").isEqualTo(List.of("A User <user@example.test> CAT fixture baseline"));
			requireThat(git.lines("ls-tree", "-r", "--name-only", "HEAD"), "files").isEqualTo(List.of("file.txt"));
			requireThat(git.lines("config", "--local", "maintenance.auto"), "maintenance.auto").
				isEqualTo(List.of("false"));
			requireThat(git.lines("config", "--local", "gc.auto"), "gc.auto").isEqualTo(List.of("0"));
		}
	}

	/**
	 * Returns {@code .git} entries that a project can already hold: the entry's name and its file type.
	 *
	 * @return the cases
	 */
	@DataProvider
	public Object[][] suppliedGitEntries()
	{
		return new Object[][]
		{
			{".git", EntryType.FOLDER},
			{".git", EntryType.FILE},
			{".git", EntryType.LINK},
			// A file system that ignores letter case gives Git these as ".git"
			{".GIT", EntryType.FOLDER},
			{".Git", EntryType.FILE}
		};
	}

	/**
	 * Verifies that initialization refuses a project that already holds a {@code .git} entry, naming the entry, and
	 * writes nothing.
	 *
	 * @param name the entry's name
	 * @param type the entry's file type
	 * @throws IOException if the fixture cannot be created or listed
	 */
	@Test(dataProvider = "suppliedGitEntries")
	public void refusesSuppliedGitEntry(String name, EntryType type) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-supplied-"));
			Path sourceProject = GitWorkTrees.notIgnoring(root.resolve("source"));
			Path sessionFolder = root.resolve("session");
			Path project = Files.createDirectories(sessionFolder.resolve("project"));
			Files.writeString(project.resolve("file.txt"), "content", UTF_8);
			Path entry = project.resolve(name);
			switch (type)
			{
				case FOLDER -> Files.createDirectory(entry);
				case FILE -> Files.writeString(entry, "gitdir: elsewhere\n", UTF_8);
				// A link that leads nowhere exists only for a check that does not follow it
				case LINK -> Files.createSymbolicLink(entry, Path.of("missing"));
			}
			Path hostConfiguration = Files.writeString(root.resolve("host.gitconfig"), "", UTF_8);

			IOException refusal = expectThrows(IOException.class, () -> HarnessProjectRepository.initialize(sourceProject,
				project, sessionFolder, parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), null,
				List.of()));

			requireThat(refusal.getMessage(), "message").contains(entry.toString());
			requireThat(names(sessionFolder), "sessionFolder").isEqualTo(List.of("project"));
			requireThat(names(project), "project").isEqualTo(List.of(name, "file.txt"));
			if (type == EntryType.FOLDER)
				requireThat(names(entry), "entry").isEmpty();
		}
	}

	/**
	 * Returns the {@code .git} entries through which a workspace would have Git reach outside the session's project.
	 *
	 * @return the cases
	 */
	@DataProvider
	public Object[][] workspaceGitEntries()
	{
		return new Object[][]
		{
			{EntryType.FOLDER},
			{EntryType.FILE},
			{EntryType.LINK}
		};
	}

	/**
	 * Verifies that a workspace that brings a {@code .git} entry is refused, so that Git, which CAT runs outside the
	 * sandbox, changes nothing that the entry leads to: neither a file that the entry's exclude file links to, nor
	 * another repository that a {@code .git} file or link names.
	 *
	 * @param type the file type of the workspace's {@code .git} entry
	 * @throws IOException if the fixture cannot be created or read
	 */
	@Test(dataProvider = "workspaceGitEntries")
	public void workspaceGitEntryChangesNoOtherFile(EntryType type) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-reach-"));
			Path other = GitWorkTrees.create(root.resolve("other"));
			Files.writeString(other.resolve("kept.txt"), "kept", UTF_8);
			GitWorkTrees.recordFiles(other);
			Path notes = Files.writeString(root.resolve("notes.txt"), "notes\n", UTF_8);
			// A workspace's relative link can lead outside through a link of the project that does
			Path sourceProject = GitWorkTrees.notIgnoring(root.resolve("source"));
			Files.createSymbolicLink(sourceProject.resolve("notes"), notes);
			Files.createSymbolicLink(sourceProject.resolve("other"), other);
			Path workspace = Files.createDirectory(root.resolve("workspace"));
			Path entry = workspace.resolve(".git");
			switch (type)
			{
				case FOLDER -> Files.createSymbolicLink(Files.createDirectories(entry.resolve("info")).resolve("exclude"),
					Path.of("../../notes"));
				case FILE -> Files.writeString(entry, "gitdir: " + other.resolve(".git") + "\n", UTF_8);
				case LINK -> Files.createSymbolicLink(entry, Path.of("other/.git"));
			}
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Path hostConfiguration = Files.writeString(root.resolve("host.gitconfig"), "", UTF_8);
			Map<Path, String> otherBefore = contents(other);

			String refusal = "";
			try
			{
				manager.copyProject(sourceProject, nestedSession);
				manager.copyWorkspace(workspace, nestedSession);
				HarnessProjectRepository.initialize(sourceProject, nestedSession.directory().resolve("project"),
					nestedSession.directory(), parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), null,
					List.of());
			}
			catch (IOException e)
			{
				refusal = e.getMessage();
			}

			requireThat(Files.readString(notes, UTF_8), "notes").isEqualTo("notes\n");
			requireThat(contents(other), "other").isEqualTo(otherBefore);
			requireThat(refusal, "refusal").contains(entry.toString());
		}
	}

	/**
	 * Verifies that a project whose source is a repository and whose workspace holds a {@code .git} folder below its top
	 * level gets a repository of its own.
	 *
	 * @throws IOException if the fixture cannot be created, copied or initialized
	 */
	@Test
	public void acceptsNestedGitFolder() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-nested-"));
			Path sourceProject = GitWorkTrees.notIgnoring(root.resolve("source"));
			Files.writeString(sourceProject.resolve("file.txt"), "content", UTF_8);
			Path workspace = Files.createDirectory(root.resolve("workspace"));
			Files.writeString(Files.createDirectories(workspace.resolve("sub/.git")).resolve("notes.txt"), "notes", UTF_8);
			Files.writeString(workspace.resolve("sub/kept.txt"), "kept", UTF_8);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Path project = nestedSession.directory().resolve("project");
			Path hostConfiguration = Files.writeString(root.resolve("host.gitconfig"), "", UTF_8);

			manager.copyProject(sourceProject, nestedSession);
			manager.copyWorkspace(workspace, nestedSession);
			HarnessProjectRepository.initialize(sourceProject, project, nestedSession.directory(),
				parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), null, List.of());

			requireThat(GitWorkTrees.committedFiles(project), "committedFiles").
				isEqualTo(List.of("file.txt", "sub/kept.txt"));
			requireThat(Files.readString(project.resolve("sub/.git/notes.txt"), UTF_8), "nested").isEqualTo("notes");
		}
	}

	/**
	 * Returns folders of a project that can hold a nested repository: one at the project's top level and one further
	 * down.
	 *
	 * @return the cases
	 */
	@DataProvider
	public Object[][] nestedFolders()
	{
		return new Object[][]
		{
			{"sub"},
			{"deep/er/sub"}
		};
	}

	/**
	 * Verifies that a project that holds a nested repository with no commit gets a session whose copy holds that
	 * repository's files, staged or not, and that the source project is not modified.
	 *
	 * @param folder the nested repository's folder, relative to the project
	 * @throws IOException if the fixture cannot be created, copied or initialized
	 */
	@Test(dataProvider = "nestedFolders")
	public void startsWithCommitlessRepository(String folder) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-commitless-"));
			Path sourceProject = GitWorkTrees.notIgnoring(root.resolve("source"));
			Path nested = GitWorkTrees.create(sourceProject.resolve(folder));
			Files.writeString(nested.resolve("staged.txt"), "staged", UTF_8);
			new Git(nested).run("add", "staged.txt");
			Files.writeString(nested.resolve("untracked.txt"), "untracked", UTF_8);
			Map<Path, String> sourceBefore = contents(sourceProject);

			NestedSession nestedSession = startSession(jvm, root, sourceProject);

			Path copy = nestedSession.directory().resolve("project").resolve(folder);
			requireThat(Files.readString(copy.resolve("staged.txt")), "staged").isEqualTo("staged");
			requireThat(Files.readString(copy.resolve("untracked.txt")), "untracked").isEqualTo("untracked");
			requireThat(contents(sourceProject), "sourceProject").isEqualTo(sourceBefore);
		}
	}

	/**
	 * Verifies that the files of a nested repository with no commit are treated as those of one that has a commit: the
	 * session's repository holds a submodule entry for the folder and none of its files' content, a change to a file is
	 * reported as a change to the project, and Git in the session stages and commits all changes. A repository in an
	 * ignored folder or inside another nested repository gets no entry. Initialization runs no program that a
	 * repository with no commit names.
	 *
	 * @throws IOException          if the fixture cannot be created, copied or initialized
	 * @throws InterruptedException if the test is interrupted while Git runs
	 */
	@Test
	public void recordsCommitlessAsCommitted() throws IOException, InterruptedException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-submodules-"));
			Path sourceProject = GitWorkTrees.notIgnoring(root.resolve("source"));
			Files.writeString(sourceProject.resolve(".gitignore"), "ignored/\n", UTF_8);
			List<String> committed = List.of("committed", "deep/er/committed");
			for (String folder : committed)
			{
				Path nested = GitWorkTrees.create(sourceProject.resolve(folder));
				Files.writeString(nested.resolve("file.txt"), folder, UTF_8);
				GitWorkTrees.recordFiles(nested);
			}
			// Git would read this name as an option where a path is expected, split an index entry at its ',', and match
			// its brackets as a pattern
			List<String> commitless = List.of("commitless", "deep/er/commitless", "-odd, [name]", "committed/inner",
				"commitless/inner", "ignored");
			for (String folder : commitless)
			{
				Path nested = GitWorkTrees.create(sourceProject.resolve(folder));
				Files.writeString(nested.resolve("file.txt"), folder, UTF_8);
				new Git(nested).run("add", "file.txt");
			}
			// Git would run this filter if it looked for changes inside the repository
			Path marker = root.resolve("filter-ran");
			Path filtered = sourceProject.resolve("commitless");
			Files.writeString(filtered.resolve(".gitattributes"), "*.txt filter=mark\n", UTF_8);
			new Git(filtered).run("config", "filter.mark.clean",
				"touch '" + marker.toString().replace('\\', '/') + "'; cat");
			Map<Path, String> sourceBefore = contents(sourceProject);

			NestedSession nestedSession = startSession(jvm, root, sourceProject);

			Path project = nestedSession.directory().resolve("project");
			requireThat(Files.exists(marker), "filterRan").isFalse();
			Git git = GitWorkTrees.inTestRepository(project);
			requireThat(git.lines("-c", "core.quotePath=false", "ls-tree", "-r", "--format=%(objectmode) %(path)", "HEAD"),
				"entries").isEqualTo(List.of("160000 -odd, [name]", "100644 .gitignore", "160000 commitless",
					"160000 committed", "160000 deep/er/commitless", "160000 deep/er/committed"));
			List<String> objects = git.lines("cat-file", "--batch-all-objects", "--batch-check=%(objectname)");
			List<String> folders = Stream.concat(committed.stream(), commitless.stream()).toList();
			for (String folder : folders)
			{
				Path file = project.resolve(folder).resolve("file.txt");
				requireThat(Files.readString(file), "content").isEqualTo(folder);
				requireThat(objects, "objects").doesNotContain(
					git.lines("hash-object", "--no-filters", "--", file.toString()).getFirst());
			}
			requireThat(GitWorkTrees.status(project), "status").isEmpty();

			TrialRecord trial = RecordedTrial.of(List.of(), new SessionEvidence(List.of()),
				nestedSession.directory().resolve("initial-project"), project);
			Set<String> changed = new HashSet<>();
			for (String folder : folders)
			{
				Files.writeString(project.resolve(folder).resolve("file.txt"), "changed", UTF_8);
				changed.add(folder + "/file.txt");
			}
			requireThat(Set.copyOf(trial.changedPaths()), "changedPaths").isEqualTo(changed);
			Map<String, String> environment = parentEnvironment(root, root.resolve("host.gitconfig"));
			runPlainGit(project, environment, "add", "--all");
			runPlainGit(project, environment, "commit", "--quiet", "--allow-empty", "--message", "Changes");
			requireThat(Files.exists(marker), "filterRanForCommit").isFalse();
			requireThat(contents(sourceProject), "sourceProject").isEqualTo(sourceBefore);
		}
	}

	/**
	 * Verifies what Git in the session and the session's requester learn about a nested repository with no commit,
	 * compared with one that has a commit, after a file in it is edited, after a commit is made inside it and after its
	 * folder is removed. Plain {@code git status} reports the repository with a commit after each of those, and never
	 * the one without, while the project that the requester receives holds those changes of both.
	 *
	 * @throws IOException          if the fixture cannot be created, copied or initialized
	 * @throws InterruptedException if the test is interrupted while Git runs
	 */
	@Test
	public void statusReportsCommittedNestedOnly() throws IOException, InterruptedException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-status-"));
			Path sourceProject = GitWorkTrees.notIgnoring(root.resolve("source"));
			Path committed = GitWorkTrees.create(sourceProject.resolve("committed"));
			Files.writeString(committed.resolve("file.txt"), "original", UTF_8);
			GitWorkTrees.recordFiles(committed);
			Path commitless = GitWorkTrees.create(sourceProject.resolve("commitless"));
			Files.writeString(commitless.resolve("file.txt"), "original", UTF_8);
			new Git(commitless).run("add", "file.txt");
			NestedSession nestedSession = startSession(jvm, root, sourceProject);
			Path project = nestedSession.directory().resolve("project");
			Map<String, String> environment = parentEnvironment(root, root.resolve("host.gitconfig"));
			requireThat(runPlainGit(project, environment, "status", "--porcelain"), "initialStatus").isEmpty();
			List<String> folders = List.of("committed", "commitless");

			for (String folder : folders)
				Files.writeString(project.resolve(folder).resolve("file.txt"), "edited", UTF_8);

			requireThat(runPlainGit(project, environment, "status", "--porcelain"), "statusAfterEdit").
				isEqualTo(" M committed\n");
			Path afterEdit = root.resolve("after-edit");
			requireThat(returnedChanges(nestedSession, afterEdit), "changesAfterEdit").
				isEqualTo(Set.of("committed/file.txt", "commitless/file.txt"));
			requireThat(Files.readString(afterEdit.resolve("project/commitless/file.txt")), "edited").isEqualTo("edited");

			for (String folder : folders)
			{
				Path nested = project.resolve(folder);
				Files.writeString(nested.resolve("added.txt"), "added", UTF_8);
				runPlainGit(nested, environment, "add", "added.txt");
				runPlainGit(nested, environment, "commit", "--quiet", "--all", "--message", "Changes");
			}

			requireThat(runPlainGit(project, environment, "status", "--porcelain"), "statusAfterCommit").
				isEqualTo(" M committed\n");
			Path afterCommit = root.resolve("after-commit");
			requireThat(returnedChanges(nestedSession, afterCommit), "changesAfterCommit").isEqualTo(Set.of(
				"committed/file.txt", "committed/added.txt", "commitless/file.txt", "commitless/added.txt"));
			requireThat(Files.readString(afterCommit.resolve("project/commitless/file.txt")), "committedEdit").
				isEqualTo("edited");
			requireThat(Files.readString(afterCommit.resolve("project/commitless/added.txt")), "committedFile").
				isEqualTo("added");

			for (String folder : folders)
				Files.move(project.resolve(folder), root.resolve("removed-" + folder));

			requireThat(runPlainGit(project, environment, "status", "--porcelain"), "statusAfterRemoval").
				isEqualTo(" D committed\n");
			Path afterRemoval = root.resolve("after-removal");
			requireThat(returnedChanges(nestedSession, afterRemoval), "changesAfterRemoval").
				isEqualTo(Set.of("committed/file.txt", "commitless/file.txt"));
			requireThat(Files.exists(afterRemoval.resolve("project/commitless")), "removedFolderReturned").isFalse();
		}
	}

	/**
	 * Verifies that the baseline commit of a project with a stub directory leaves out that directory's files, which
	 * Git does not list as untracked either, although the files stay in the project. A directory whose name only starts
	 * with the stub directory's, and a directory of the same path further down, are committed. The names hold a
	 * character that Git reads as a pattern in an ignore rule.
	 *
	 * @throws IOException if the fixture cannot be created or initialization fails
	 */
	@Test
	public void leavesStubDirectoryOutOfBaseline() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-stubs-"));
			Path sourceProject = GitWorkTrees.notIgnoring(root.resolve("source"));
			Path project = stubProject(sourceProject, root, "tools[1]/bin");

			requireThat(GitWorkTrees.committedFiles(project), "committedFiles").
				isEqualTo(List.of("file.txt", "sub/tools[1]/bin/tool", "tools1/bin/tool", "tools[1]/binary"));
			requireThat(GitWorkTrees.status(project), "status").isEmpty();
			requireThat(Files.readString(project.resolve("tools[1]/bin/tool")), "stub").isEqualTo("tool\n");
		}
	}

	/**
	 * Verifies that CAT, which opens its session directory in an initialized project, finds that directory ignored and so
	 * adds no {@code .gitignore}, while the {@code .gitignore} that an agent writes there counts as the agent's change.
	 * The baseline commit still holds the fixture's own file below the session directories.
	 *
	 * @throws IOException if the fixture cannot be created or initialization fails
	 */
	@Test
	public void catAddsNoIgnoreFile() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-ignore-"));
			Path initial = Files.createDirectories(root.resolve("initial"));
			Path sessionFolder = root.resolve("session");
			Path project = Files.createDirectories(sessionFolder.resolve("project"));
			String recorded = SessionDirectory.ROOT + "/recorded/notes.md";
			Files.createDirectories(project.resolve(recorded).getParent());
			Files.writeString(project.resolve(recorded), "notes\n", UTF_8);
			Path hostConfiguration = Files.writeString(root.resolve("host.gitconfig"), "", UTF_8);
			HarnessProjectRepository.initialize(GitWorkTrees.notIgnoring(root.resolve("source")), project, sessionFolder,
				parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), null, List.of());
			TrialRecord trial = RecordedTrial.of(List.of(), new SessionEvidence(List.of()), initial, project);

			requireThat(SessionIgnore.ensure(project, Yielding.fileReplacer()), "notice").isEmpty();
			requireThat(trial.changedPaths(), "changedByCat").isEmpty();
			requireThat(GitWorkTrees.committedFiles(project), "committedFiles").isEqualTo(List.of(recorded));

			Files.writeString(project.resolve(SessionIgnore.FILE_NAME), SessionIgnore.BLOCK, UTF_8);
			requireThat(trial.changedPaths(), "changedByAgent").isEqualTo(List.of(SessionIgnore.FILE_NAME));
		}
	}

	/**
	 * Verifies that neither the baseline commit nor the repository's object database holds a hidden file, even where the
	 * project's own ignore rules re-include every file, while the file stays in the project with its content.
	 *
	 * @throws IOException if the fixture cannot be created or initialization fails
	 */
	@Test
	public void leavesHiddenFilesOutOfBaseline() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-hidden-"));
			Path sessionFolder = root.resolve("session");
			Path project = Files.createDirectories(sessionFolder.resolve("project"));
			Path key = Files.createDirectories(project.resolve("keys")).resolve("api.key");
			Files.writeString(key, "secret\n", UTF_8);
			Path token = Files.createDirectories(project.resolve("tokens/inner")).resolve("token");
			Files.writeString(token, "token\n", UTF_8);
			Files.writeString(project.resolve(".gitignore"), "*\n!*/\n!*\n", UTF_8);
			Path outside = Files.writeString(root.resolve("outside.key"), "outside\n", UTF_8);
			Path hostConfiguration = Files.writeString(root.resolve("host.gitconfig"), "", UTF_8);

			// A directory, a file that it holds, a path that leads to no file and a file outside the project
			HarnessProjectRepository.initialize(GitWorkTrees.notIgnoring(root.resolve("source")), project, sessionFolder,
				parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), null,
				List.of(key, project.resolve("tokens"), token, project.resolve("missing"), outside));

			requireThat(GitWorkTrees.committedFiles(project), "committedFiles").isEqualTo(List.of(".gitignore"));
			Git git = GitWorkTrees.inTestRepository(project);
			expectThrows(IOException.class, () -> git.run("show", "HEAD:keys/api.key"));
			List<String> objects = git.lines("cat-file", "--batch-all-objects", "--batch-check=%(objectname)");
			requireThat(objects, "objects").doesNotContain(git.lines("hash-object", "--", key.toString()).getFirst()).
				doesNotContain(git.lines("hash-object", "--", token.toString()).getFirst());
			requireThat(Files.readString(key), "key").isEqualTo("secret\n");
			requireThat(Files.readString(token), "token").isEqualTo("token\n");
			requireThat(Files.readString(outside), "outside").isEqualTo("outside\n");
		}
	}

	/**
	 * Verifies that Git does not list a hidden file as untracked, although the file stays in the project.
	 *
	 * @throws IOException if the fixture cannot be created or initialization fails
	 */
	@Test
	public void ignoresHiddenFiles() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-hidden-"));
			Path sessionFolder = root.resolve("session");
			Path project = Files.createDirectories(sessionFolder.resolve("project"));
			Path key = Files.createDirectories(project.resolve("keys[1]")).resolve("api.key");
			Files.writeString(key, "secret\n", UTF_8);
			Files.writeString(Files.createDirectories(project.resolve("keys1")).resolve("api.key"), "public\n", UTF_8);
			Path hostConfiguration = Files.writeString(root.resolve("host.gitconfig"), "", UTF_8);

			HarnessProjectRepository.initialize(GitWorkTrees.notIgnoring(root.resolve("source")), project, sessionFolder,
				parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), null, List.of(key));

			requireThat(GitWorkTrees.committedFiles(project), "committedFiles").isEqualTo(List.of("keys1/api.key"));
			requireThat(GitWorkTrees.status(project), "status").isEmpty();
			requireThat(Files.isRegularFile(key), "keyExists").isTrue();
		}
	}

	/**
	 * Returns stub directories that are reached through a link: the link's path, the directory that the link leads to,
	 * the stub directory and a directory that a pattern made of the target's name would also match.
	 *
	 * @return the cases
	 */
	@DataProvider
	public Object[][] linkedStubDirectories()
	{
		return new Object[][]
		{
			// The stub directory is itself the link
			{"tools", "real[1]", "tools", "real1"},
			// The stub directory lies below the link
			{"kit", "vendor", "kit/bin", "other"},
			// The target's name holds a character that only a POSIX file system accepts
			{"tools", "real*", "tools", "realm"}
		};
	}

	/**
	 * Verifies that the baseline commit of a project whose stub directory is a link, or lies below one, holds neither
	 * the link nor the files of the directory that it leads to, which Git does not list as untracked either. A directory
	 * that only resembles the target is committed.
	 *
	 * @param link          the link, relative to the project
	 * @param target        the directory that the link leads to, relative to the project
	 * @param stubDirectory the stub directory, relative to the project
	 * @param lookalike     a directory that resembles the target
	 * @throws IOException if the fixture cannot be created or initialization fails
	 */
	@Test(dataProvider = "linkedStubDirectories")
	public void leavesLinkedStubDirectoryOut(String link, String target, String stubDirectory, String lookalike)
		throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-link-"));
			if (target.contains("*") && !root.getFileSystem().supportedFileAttributeViews().contains("posix"))
				throw new SkipException("The file system refuses '*' in a name");
			Path sessionFolder = root.resolve("session");
			Path project = Files.createDirectories(sessionFolder.resolve("project"));
			// The stub directory's files lie in the target, at the path that the stub directory has below the link
			String below = stubDirectory.substring(link.length());
			Path stub = Files.createDirectories(project.resolve(target + below)).resolve("tool");
			Files.writeString(stub, "tool\n", UTF_8);
			Files.writeString(Files.createDirectories(project.resolve(lookalike)).resolve("tool"), "tool\n", UTF_8);
			Files.createSymbolicLink(project.resolve(link), Path.of(target));
			Path hostConfiguration = Files.writeString(root.resolve("host.gitconfig"), "", UTF_8);

			HarnessProjectRepository.initialize(GitWorkTrees.notIgnoring(root.resolve("source")), project, sessionFolder,
				parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), stubDirectory, List.of());

			requireThat(GitWorkTrees.committedFiles(project), "committedFiles").
				isEqualTo(List.of(lookalike + "/tool"));
			requireThat(GitWorkTrees.status(project), "status").isEmpty();
			requireThat(Files.readString(project.resolve(stubDirectory).resolve("tool")), "stub").isEqualTo("tool\n");
		}
	}

	/**
	 * Verifies that a copy of an initialized project that leaves out the files that Git ignores leaves out its stub
	 * directory, and that any other copy keeps it.
	 *
	 * @throws IOException if the fixture cannot be created, initialized or copied
	 */
	@Test
	public void dropsStubsFromCopyWithoutIgnored() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-copy-"));
			Path project = stubProject(GitWorkTrees.notIgnoring(root.resolve("source")), root, "tools/bin");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession whole = manager.create("claude");
			manager.copyProject(project, whole);
			manager.skipGitignored(true);
			NestedSession withoutIgnored = manager.create("claude");
			manager.copyProject(project, withoutIgnored);

			requireThat(Files.exists(whole.directory().resolve("project/tools/bin/tool")), "inWholeCopy").isTrue();
			requireThat(Files.exists(withoutIgnored.directory().resolve("project/tools/bin")), "inCopyWithoutIgnored").
				isFalse();
			requireThat(Files.exists(withoutIgnored.directory().resolve("project/file.txt")), "otherFile").isTrue();
		}
	}

	/**
	 * Initializes a project that holds a stub program in its stub directory, and beside it files whose paths resemble
	 * the directory's.
	 *
	 * @param sourceProject the source project whose Git identity is inherited
	 * @param root          the test's directory
	 * @param stubDirectory the stub directory, relative to the project and written with {@code /}
	 * @return the project
	 * @throws IOException if the fixture cannot be created or initialization fails
	 */
	private static Path stubProject(Path sourceProject, Path root, String stubDirectory) throws IOException
	{
		Path sessionFolder = root.resolve("session");
		Path project = Files.createDirectories(sessionFolder.resolve("project"));
		List<String> files = List.of("file.txt", stubDirectory + "/tool", stubDirectory + "ary",
			stubDirectory.replace("[", "").replace("]", "") + "/tool", "sub/" + stubDirectory + "/tool");
		for (String file : files)
		{
			Path path = project.resolve(file);
			Files.createDirectories(path.getParent());
			Files.writeString(path, path.getFileName() + "\n", UTF_8);
		}
		Path hostConfiguration = Files.writeString(root.resolve("host.gitconfig"), "", UTF_8);
		HarnessProjectRepository.initialize(sourceProject, project, sessionFolder,
			parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), stubDirectory, List.of());
		return project;
	}

	/**
	 * Creates a session whose project is a copy of a source project, as a runner's start does.
	 *
	 * @param jvm           the test's process scope
	 * @param root          the test's directory, in which this method writes an empty {@code host.gitconfig}
	 * @param sourceProject the source project
	 * @return the session
	 * @throws IOException if the session cannot be copied or initialized
	 */
	private static NestedSession startSession(TestJvmScope jvm, Path root, Path sourceProject) throws IOException
	{
		NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
			Clock.systemUTC(), Yielding.fileReplacer());
		NestedSession nestedSession = manager.create("harness");
		Path hostConfiguration = Files.writeString(root.resolve("host.gitconfig"), "", UTF_8);
		manager.copyProject(sourceProject, nestedSession);
		manager.snapshotProject(nestedSession);
		HarnessProjectRepository.initialize(sourceProject, nestedSession.directory().resolve("project"),
			nestedSession.directory(), parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), null,
			List.of());
		return nestedSession;
	}

	/**
	 * Runs Git in a directory as a program of a session does, without what {@link Git} adds to a command, and requires
	 * that it succeeds.
	 *
	 * @param directory   the directory to run in
	 * @param environment the variables to add to this process's environment
	 * @param arguments   the words after the program's name
	 * @return what Git wrote to stdout and stderr
	 * @throws IOException          if Git cannot run
	 * @throws InterruptedException if the test is interrupted while Git runs
	 */
	private static String runPlainGit(Path directory, Map<String, String> environment, String... arguments)
		throws IOException, InterruptedException
	{
		List<String> command = new ArrayList<>(List.of(Git.program()));
		command.addAll(List.of(arguments));
		ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true);
		builder.environment().putAll(environment);
		try (Process process = builder.start())
		{
			String output = new String(process.getInputStream().readAllBytes(), UTF_8);
			requireThat(process.waitFor(), "exitCode").withContext(output, "output").isEqualTo(0);
			return output;
		}
	}

	/**
	 * Copies a session folder as it is returned to the session's requester, requires that the copy left nothing out for
	 * a failure, and compares the returned project with the one that the session started with. The files of a nested
	 * repository's {@code .git} directory are not reported.
	 *
	 * @param nestedSession the session
	 * @param target        the folder that receives the copy
	 * @return the paths of the files that differ, relative to the project
	 * @throws IOException if the session folder cannot be copied or read
	 */
	private static Set<String> returnedChanges(NestedSession nestedSession, Path target) throws IOException
	{
		requireThat(ResultsCopy.copy(nestedSession.directory(), target), "result").
			isEqualTo(new ResultsCopy.Result(Optional.empty(), List.of()));
		TrialRecord trial = RecordedTrial.of(List.of(), new SessionEvidence(List.of()),
			target.resolve("initial-project"), target.resolve("project"));
		return trial.changedPaths().stream().
			filter(path -> !path.contains("/.git/")).
			collect(Collectors.toSet());
	}

	/**
	 * Returns a parent environment in which Git reads only the given host configuration.
	 *
	 * @param root              the test's directory
	 * @param hostConfiguration the host's global Git configuration
	 * @return the environment
	 */
	private static Map<String, String> parentEnvironment(Path root, Path hostConfiguration)
	{
		return Map.of("PATH", System.getenv("PATH"), "HOME", root.resolve("home").toString(),
			"GIT_CONFIG_GLOBAL", hostConfiguration.toString(), "GIT_CONFIG_NOSYSTEM", "1");
	}

	/**
	 * Returns the names of a directory's entries.
	 *
	 * @param directory the directory
	 * @return the names, sorted
	 * @throws IOException if the directory cannot be listed
	 */
	private static List<String> names(Path directory) throws IOException
	{
		try (Stream<Path> entries = Files.list(directory))
		{
			return entries.map(entry -> entry.getFileName().toString()).sorted().toList();
		}
	}

	/**
	 * Returns the content of every file below a directory.
	 *
	 * @param directory the directory
	 * @return each file's bytes as ISO-8859-1 text, which keeps every byte, by its path relative to {@code directory}
	 * @throws IOException if a file cannot be read
	 */
	private static Map<Path, String> contents(Path directory) throws IOException
	{
		Map<Path, String> contents = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(directory))
		{
			for (Path file : paths.filter(Files::isRegularFile).toList())
				contents.put(directory.relativize(file), Files.readString(file, ISO_8859_1));
		}
		return contents;
	}

	/**
	 * The file type of a {@code .git} entry.
	 */
	private enum EntryType
	{
		FOLDER,
		FILE,
		LINK
	}

	/**
	 * A Git command that succeeds and prints one line, which stands for a configured identity value.
	 */
	private static final class SucceededGit extends Process
	{
		private final InputStream output = new ByteArrayInputStream("A User\n".getBytes(UTF_8));

		@Override
		public OutputStream getOutputStream()
		{
			return OutputStream.nullOutputStream();
		}

		@Override
		public InputStream getInputStream()
		{
			return output;
		}

		@Override
		public InputStream getErrorStream()
		{
			return InputStream.nullInputStream();
		}

		@Override
		public int waitFor()
		{
			return 0;
		}

		@Override
		public int exitValue()
		{
			return 0;
		}

		@Override
		public void destroy()
		{
		}
	}
}
