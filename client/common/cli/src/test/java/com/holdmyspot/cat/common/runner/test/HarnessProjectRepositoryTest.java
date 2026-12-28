package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.MarkerPrograms;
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
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.secrets.HarnessProjectRepositoryAccess;
import com.holdmyspot.cat.common.secrets.HarnessProjectRepositorySecrets;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
					executables, null);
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
			null);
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
			Git git = new Git(root.resolve("first").resolve("project"));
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
	 * Verifies that initialization, which CAT runs outside the sandbox, commits a copy whose workspace brought its own
	 * Git metadata without running a program that the metadata's configuration names: not the monitor, a filter or a
	 * hook.
	 *
	 * @throws IOException if the fixture cannot be created or initialization fails
	 */
	@Test
	public void baselineRunsNoConfiguredProgram() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-marks-"));
			Path sourceProject = GitWorkTrees.notIgnoring(root.resolve("source"));
			Path sessionFolder = root.resolve("session");
			Path project = GitWorkTrees.create(sessionFolder.resolve("project"));
			Files.writeString(project.resolve("file.txt"), "content", UTF_8);
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			programs.nameAsMonitor(project);
			programs.nameAsFilter(project, "local", "*.txt");
			programs.installHook(project, "post-commit");
			programs.installHook(project, "post-index-change");
			programs.installHook(project, "prepare-commit-msg");
			programs.installHook(project, "reference-transaction");
			Path hostConfiguration = Files.writeString(root.resolve("host.gitconfig"), "", UTF_8);

			HarnessProjectRepository.initialize(sourceProject, project, sessionFolder,
				parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), null);

			requireThat(programs.ran(), "ran").isEmpty();
			requireThat(GitWorkTrees.committedFiles(project), "committedFiles").isEqualTo(List.of("file.txt"));
		}
	}

	/**
	 * Verifies that initialization runs no filter of a submodule that lies in the work tree to which the copy's
	 * {@code core.worktree} points, which is not the folder that holds {@code .git}.
	 *
	 * @throws IOException if the fixture cannot be created or initialization fails
	 */
	@Test
	public void baselineRunsNoFilterInMovedWorkTree() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "repository-moved-"));
			Path sourceProject = GitWorkTrees.notIgnoring(root.resolve("source"));
			Path sessionFolder = root.resolve("session");
			Path project = GitWorkTrees.create(sessionFolder.resolve("project"));
			Path submodule = GitWorkTrees.create(project.resolve("moved/submodule"));
			Files.writeString(submodule.resolve("part.md"), "part", UTF_8);
			GitWorkTrees.recordFiles(submodule);
			String commit = new Git(submodule).lines("rev-parse", "HEAD").getFirst();
			Git git = new Git(project);
			// The index records the path in the work tree, which the configuration names relative to ".git"
			git.run("update-index", "--add", "--cacheinfo", "160000," + commit + ",submodule");
			git.run("config", "core.worktree", "../moved");
			MarkerPrograms programs = new MarkerPrograms(root.resolve("ran"));
			programs.nameAsFilter(submodule, "nested", "*.md");
			// Git reads a file through its clean filter when the file's time differs from the recorded one
			Files.setLastModifiedTime(submodule.resolve("part.md"), FileTime.fromMillis(0));
			Path hostConfiguration = Files.writeString(root.resolve("host.gitconfig"), "", UTF_8);

			HarnessProjectRepository.initialize(sourceProject, project, sessionFolder,
				parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), null);

			requireThat(programs.ran(), "ran").isEmpty();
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
				parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), null);
			TrialRecord trial = RecordedTrial.of(List.of(), new SessionEvidence(List.of()), initial, project);

			requireThat(SessionIgnore.ensure(project), "notice").isEmpty();
			requireThat(trial.changedPaths(), "changedByCat").isEmpty();
			requireThat(GitWorkTrees.committedFiles(project), "committedFiles").isEqualTo(List.of(recorded));

			Files.writeString(project.resolve(SessionIgnore.FILE_NAME), SessionIgnore.BLOCK, UTF_8);
			requireThat(trial.changedPaths(), "changedByAgent").isEqualTo(List.of(SessionIgnore.FILE_NAME));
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
				parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), stubDirectory);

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
			parentEnvironment(root, hostConfiguration), Yielding.executableFiles(), stubDirectory);
		return project;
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
