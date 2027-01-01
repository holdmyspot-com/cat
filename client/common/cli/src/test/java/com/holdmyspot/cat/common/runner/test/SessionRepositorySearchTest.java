package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees.Holding;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.runner.SessionRepositorySearch;
import com.holdmyspot.cat.common.runner.SessionRepositorySearch.Findings;
import com.holdmyspot.cat.common.runner.SessionRepositorySearch.HeldEntry;
import com.holdmyspot.cat.common.runner.SessionRepositorySearch.Limits;
import com.holdmyspot.cat.common.runner.SessionRepositorySearch.Place;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.test.WindowsJunctions;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.ProcessBuilder.Redirect;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Stream;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests what {@link SessionRepositorySearch} finds in a session project's repository and when it refuses to search one.
 * <p>
 * The refusals that precede Git and the handling of Git's results are tested with a scripted Git process. Real Git runs
 * in the checks of which content of a repository the search reaches.
 */
public final class SessionRepositorySearchTest
{
	/**
	 * The content of a denied file in these tests.
	 */
	private static final String SECRET = "the denied key\n";
	/**
	 * Text that a scripted Git process prints, which no message of a refusal may repeat.
	 */
	private static final String MARKER = "text-from-the-session-repository";

	/**
	 * Creates the test.
	 */
	public SessionRepositorySearchTest()
	{
	}

	/**
	 * Lists the entries under {@code .git} that make the search refuse a repository.
	 *
	 * @return the entry's path under {@code .git} and what creates it
	 */
	@DataProvider(name = "forbiddenEntries")
	public Object[][] forbiddenEntries()
	{
		return new Object[][]
		{
			{"objects-link", (EntryCreator) (repository, root) ->
				Files.createSymbolicLink(repository.resolve("objects-link"),
					Files.createDirectory(root.resolve("outside")))},
			{"logs/refs", (EntryCreator) (repository, root) ->
			{
				Files.createDirectories(repository.resolve("logs"));
				Files.createSymbolicLink(repository.resolve("logs/refs"), Files.createDirectory(root.resolve("outside")));
			}
			},
			{"pipe", (EntryCreator) (repository, _) -> createPipe(repository.resolve("pipe"))},
			{"junction", (EntryCreator) (repository, root) ->
				WindowsJunctions.create(repository.resolve("junction"), Files.createDirectory(root.resolve("outside")))},
			{"commondir", (EntryCreator) (repository, _) ->
				Files.writeString(repository.resolve("commondir"), "../other\n", UTF_8)},
			{"objects/info/alternates", (EntryCreator) (repository, root) ->
				write(repository.resolve("objects/info/alternates"), root + "\n")},
			{"shallow", (EntryCreator) (repository, _) -> write(repository.resolve("shallow"), "")},
			{"info/grafts", (EntryCreator) (repository, _) -> write(repository.resolve("info/grafts"), "")},
			{"modules", (EntryCreator) (repository, _) -> Files.createDirectory(repository.resolve("modules"))},
			{"worktrees/linked", (EntryCreator) (repository, root) ->
			{
				Files.createDirectory(root.resolve("other"));
				write(repository.resolve("worktrees/linked/commondir"), "../../../../other\n");
			}
			},
			{"worktrees/bare", (EntryCreator) (repository, _) ->
				Files.createDirectories(repository.resolve("worktrees/bare"))}
		};
	}

	/**
	 * Verifies that a link, a special file, and a file or folder that takes Git's reading outside {@code .git} or hides
	 * part of its history make the search refuse the repository, naming the entry, before it starts Git.
	 *
	 * @param entry   the entry's path under {@code .git}
	 * @param creator creates the entry
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "forbiddenEntries")
	public void refusesForbiddenEntryBeforeGit(String entry, EntryCreator creator) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-entry-"));
			Path repository = Files.createDirectories(root.resolve("project/.git"));
			creator.create(repository, root);
			List<List<String>> commands = new ArrayList<>();

			SessionRepositorySearch search = search(root, scripted(commands, _ -> new ScriptedGit(0, "")),
				Platform.current());
			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(place("key")), List.of(), List.of(), List.of(), List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains(Path.of(entry).toString());
			requireThat(commands, "commands").isEmpty();
		}
	}

	/**
	 * Verifies that an unreadable file under {@code .git} makes the search refuse the repository and name the file.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void namesUnreadableFile() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-unreadable-"));
			Path head = root.resolve("project/.git/logs/HEAD");
			write(head, "");
			if (!head.getFileSystem().supportedFileAttributeViews().contains("posix"))
				throw new SkipException("The file system holds no POSIX permissions");
			Files.setPosixFilePermissions(head, PosixFilePermissions.fromString("---------"));
			if (Files.isReadable(head))
			{
				requireThat(Files.getPosixFilePermissions(head), "permissions").isEmpty();
				throw new SkipException("The tests run with the privilege to read every file");
			}
			List<List<String>> commands = new ArrayList<>();

			SessionRepositorySearch search = search(root, scripted(commands, _ -> new ScriptedGit(0, "")),
				Platform.current());
			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(place("key")), List.of(), List.of(), List.of(), List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains(head.toString());
			requireThat(commands, "commands").isEmpty();
		}
	}

	/**
	 * Verifies that a repository with more than 100 linked worktree folders is refused before Git starts, and that one
	 * with 100 is searched.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void limitsWorktreeFolders() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-worktrees-"));
			Path repository = Files.createDirectories(root.resolve("project/.git"));
			for (int i = 0; i < 100; ++i)
				write(repository.resolve("worktrees/linked" + i + "/commondir"), "../..\n");
			List<List<String>> commands = new ArrayList<>();
			SessionRepositorySearch search = search(root, scripted(commands, _ -> new ScriptedGit(0, "")),
				Platform.current());

			Findings findings = search.find(List.of(place("key")), List.of(), List.of(), List.of(),
				List.of(), _ -> false);

			requireThat(findings.committed(), "committed").isEmpty();
			write(repository.resolve("worktrees/linked100/commondir"), "../..\n");
			commands.clear();
			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(place("key")), List.of(), List.of(), List.of(), List.of(), _ -> false));
			requireThat(refusal.getMessage(), "message").contains("100");
			requireThat(commands, "commands").isEmpty();
		}
	}

	/**
	 * Verifies that a search that outlasts its time limit is refused once the Git process and the process that it started
	 * are stopped, also while that process holds Git's standard output open. {@link HangingGitWithChild} stands for such
	 * a Git.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(timeOut = 60_000)
	public void killsGitChildThatHoldsOutput() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-deadline-"));
			Files.createDirectories(root.resolve("project/.git"));
			Path release = root.resolve("release");
			AtomicReference<Process> git = new AtomicReference<>();
			AtomicLong child = new AtomicLong();
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield,
				Clock.systemUTC(), builder ->
				{
					builder.command(HangingGitWithChild.command("parent", release)).redirectError(Redirect.PIPE);
					Process process = builder.start();
					git.set(process);
					// Returns once the child runs, so that the search's time cannot end before then
					child.set(Long.parseLong(process.errorReader(UTF_8).readLine()));
					return process;
				});
			SessionRepositorySearch search = search(root, executables, Platform.current(), Clock.systemUTC(),
				new Limits(Duration.ofSeconds(1), Limits.DEFAULT.entries()));

			// Closing the file releases the lock, which ends the child also when the search leaves it running
			try (ExecutorService runner = Executors.newVirtualThreadPerTaskExecutor();
				FileChannel channel = FileChannel.open(release, CREATE, WRITE);
				FileLock _ = channel.lock())
			{
				Future<Findings> findings = runner.submit(() ->
					search.find(List.of(place("key")), List.of(), List.of(), List.of(), List.of(), _ -> false));
				ExecutionException refusal = expectThrows(ExecutionException.class,
					() -> findings.get(30, TimeUnit.SECONDS));

				requireThat(refusal.getCause().getMessage(), "message").contains("longer than 1 second");
				requireThat(git.get().isAlive(), "gitAlive").isFalse();
				requireThat(ProcessHandle.of(child.get()).map(ProcessHandle::isAlive).orElse(false), "childAlive").
					isFalse();
			}
		}
	}

	/**
	 * Verifies that every command of a search names the repository that it reads, that no command follows the
	 * replacements that the repository records for its objects, and that no command trusts a file in which the
	 * repository records its history or index a second time.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void namesRepositoryInEveryCommand() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-commands-"));
			Files.createDirectories(root.resolve("project/.git"));
			List<List<String>> commands = new ArrayList<>();
			// Git's batch check prints "<type> <id>" for each object, and "rev-parse" prints the tree of each commit. A
			// configuration listing that matches nothing exits with status 1.
			SessionRepositorySearch search = search(root, scripted(commands, command ->
			{
				if (command.contains("config"))
					return new ScriptedGit(1, "");
				if (command.contains("cat-file"))
					return new ScriptedGit(0, "commit " + "1".repeat(40) + "\n");
				if (command.contains("rev-parse"))
					return new ScriptedGit(0, "2".repeat(40) + "\n");
				return new ScriptedGit(0, "");
			}), Platform.current());

			search.find(List.of(place("key")), List.of(), List.of(), List.of(), List.of(), _ -> false);

			for (List<String> command : commands)
				requireThat(command, "command").contains("--git-dir=.git");
			requireThat(commandOf(commands, "rev-parse"), "rev-parse").
				containsAll(List.of("--no-replace-objects", "core.commitGraph=false"));
			requireThat(commandOf(commands, "ls-tree"), "ls-tree").contains("--no-replace-objects");
			requireThat(commandOf(commands, "cat-file"), "cat-file").contains("--no-replace-objects");
			requireThat(commandOf(commands, "ls-files"), "ls-files").
				containsAll(List.of("--no-replace-objects", "index.threads=false"));
		}
	}

	/**
	 * Lists the results of Git that refuse a search.
	 *
	 * @return the description, the status, the output, and a part of the refusal's message
	 */
	@DataProvider(name = "gitFailures")
	public Object[][] gitFailures()
	{
		return new Object[][]
		{
			{"failure", 128, MARKER + "\n", "status 128"},
			{"unexpected_output", 0, MARKER + "\0", "did not list"}
		};
	}

	/**
	 * Verifies that a refusal names what failed and holds none of Git's output, which the session's repository decides.
	 *
	 * @param description the case
	 * @param status      the status with which the scripted Git exits
	 * @param output      what the scripted Git prints
	 * @param expected    a part of the refusal's message
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "gitFailures")
	public void refusalHoldsNoGitOutput(String description, int status, String output, String expected)
		throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-output-"));
			Files.createDirectories(root.resolve("project/.git"));
			List<List<String>> commands = new ArrayList<>();
			SessionRepositorySearch search = search(root, scripted(commands, command ->
			{
				if (status == 0 && command.contains("config"))
					return new ScriptedGit(1, "");
				return new ScriptedGit(status, output);
			}), Platform.current());

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(place("key")), List.of(), List.of(), List.of(), List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains(expected);
			for (Throwable link = refusal; link != null; link = link.getCause())
				requireThat(String.valueOf(link.getMessage()), description).doesNotContain(MARKER);
		}
	}

	/**
	 * Verifies that the search finds a file in a commit that no ref or reflog entry reaches.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void findsCommitThatNothingReaches() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-dangling-"));
			Path project = repositoryWithCommit(root);
			Git git = GitWorkTrees.inTestRepository(project);
			write(project.resolve("keys/later.key"), SECRET);
			commit(git, "keys/later.key");
			git.run("reset", "--quiet", "--hard", "HEAD~1");
			git.run("reflog", "expire", "--expire=now", "--all");
			Files.delete(project.resolve(".git/ORIG_HEAD"));

			Findings findings = search(root, Yielding.executableFiles(), Platform.current()).
				find(List.of(place("keys/later.key")), List.of(), List.of(), List.of(), List.of(), _ -> false);

			requireThat(findings.committed(), "committed").
				isEqualTo(Set.of(new HeldEntry(Path.of("keys/later.key"), "keys/later.key")));
		}
	}

	/**
	 * Verifies that the search finds the content of a denied file that the repository holds as an object that no commit
	 * or index entry lists at the file's path.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void findsContentOfDeniedFile() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-content-"));
			Path project = repositoryWithCommit(root);
			Path denied = Files.writeString(root.resolve("later.key"), SECRET, UTF_8);
			Path other = Files.writeString(root.resolve("other.key"), "content that no one stored\n", UTF_8);
			Files.writeString(project.resolve("notes.txt"), SECRET, UTF_8);
			GitWorkTrees.inTestRepository(project).run("hash-object", "-w", "--", "notes.txt");

			Findings findings = search(root, Yielding.executableFiles(), Platform.current()).
				find(List.of(place("keys/later.key")), List.of(denied, other), List.of(), List.of(), List.of(),
					_ -> false);

			requireThat(findings.stored(), "stored").isEqualTo(Set.of(denied));
		}
	}

	/**
	 * Lists the ways in which a denied path holds a file that the session that asked for the resume may not read: as the
	 * denied file itself, with content or empty, and as the file that a link in a denied folder leads to.
	 *
	 * @return the form of the denied path
	 */
	@DataProvider(name = "unreadableToRequester")
	public Object[][] unreadableToRequester()
	{
		return new Object[][]
		{
			{"file"},
			{"emptyFile"},
			{"link"}
		};
	}

	/**
	 * Verifies that the search compares no content when a denied path holds a file that the session that asked for the
	 * resume may not read, even though the repository holds that file's content.
	 *
	 * @param form how the denied path holds the file
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "unreadableToRequester")
	public void comparesNoUnreadableFile(String form) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-unreadable-"));
			Path project = repositoryWithCommit(root);
			write(project.resolve("notes.txt"), SECRET);
			GitWorkTrees.inTestRepository(project).run("hash-object", "-w", "--", "notes.txt");
			String content = SECRET;
			if (form.equals("emptyFile"))
				content = "";
			Path secret = Files.writeString(root.resolve("secret.key"), content, UTF_8);
			Path denied = secret;
			if (form.equals("link"))
			{
				denied = Files.createDirectory(root.resolve("denied"));
				Files.createSymbolicLink(denied.resolve("link.key"), secret);
			}
			Path unreadable = secret.toRealPath();
			String home = root.resolve("user-home").toString();
			SessionRepositorySearch search = new SessionRepositorySearch(project,
				Map.of("PATH", System.getenv("PATH"), "HOME", home, "USERPROFILE", home), Yielding.executableFiles(),
				Platform.current(), Clock.systemUTC(), Limits.DEFAULT, (_, _) -> false, path -> !path.equals(unreadable));

			Findings findings = search.find(List.of(), List.of(denied), List.of(), List.of(), List.of(), _ -> false);

			requireThat(findings.uncompared(), "uncompared").isEqualTo(Set.of(denied));
			requireThat(findings.stored(), "stored").isEmpty();
		}
	}

	/**
	 * Verifies that the search does not compare a file that the session was given and that the session that asked for the
	 * resume may not read, so a file that CAT's options deny with the same content still counts as held by the
	 * repository.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void comparesNoUnreadableSuppliedFile() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-supplied-"));
			Path project = repositoryWithCommit(root);
			write(project.resolve("notes.txt"), SECRET);
			GitWorkTrees.inTestRepository(project).run("hash-object", "-w", "--", "notes.txt");
			Path denied = Files.writeString(root.resolve("secret.key"), SECRET, UTF_8);
			Path supplied = Files.writeString(root.resolve("copy.key"), SECRET, UTF_8);
			Path unreadable = supplied.toRealPath();
			String home = root.resolve("user-home").toString();
			SessionRepositorySearch search = new SessionRepositorySearch(project,
				Map.of("PATH", System.getenv("PATH"), "HOME", home, "USERPROFILE", home), Yielding.executableFiles(),
				Platform.current(), Clock.systemUTC(), Limits.DEFAULT, (_, _) -> false, path -> !path.equals(unreadable));

			Findings findings = search.find(List.of(), List.of(), List.of(denied), List.of(), List.of(supplied),
				_ -> false);

			requireThat(findings.stored(), "stored").isEqualTo(Set.of(denied));
		}
	}

	/**
	 * Verifies that a denied file whose content cannot be read makes the search refuse, because it cannot tell whether
	 * the repository holds that content.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesUnreadableDeniedFile() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-loop-"));
			repositoryWithCommit(root);
			Path denied = root.resolve("loop.key");
			Files.createSymbolicLink(denied, denied);
			SessionRepositorySearch search = search(root, Yielding.executableFiles(), Platform.current());

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(place("keys/later.key")), List.of(denied), List.of(), List.of(),
					List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains("cannot read " + denied);
		}
	}

	/**
	 * Verifies that a diff order file that the repository's configuration names, which is absent here, does not stop
	 * the search.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void ignoresConfiguredOrderFile() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-order-"));
			Path project = repositoryWithCommit(root);
			Git git = GitWorkTrees.inTestRepository(project);
			write(project.resolve("keys/later.key"), SECRET);
			commit(git, "keys/later.key");
			git.run("config", "diff.orderFile", root.resolve("absent").toString());

			Findings findings = search(root, Yielding.executableFiles(), Platform.current()).
				find(List.of(place("keys/later.key")), List.of(), List.of(), List.of(), List.of(), _ -> false);

			requireThat(findings.committed(), "committed").
				isEqualTo(Set.of(new HeldEntry(Path.of("keys/later.key"), "keys/later.key")));
		}
	}

	/**
	 * Lists how each platform compares the name of a denied place with the names that the repository holds.
	 *
	 * @return the platform, whether it ignores case, and where the repository holds the file
	 */
	@DataProvider(name = "caseComparisons")
	public Object[][] caseComparisons()
	{
		return new Object[][]
		{
			{Platform.LINUX_X64, false, Holding.INDEX},
			{Platform.LINUX_X64, false, Holding.EARLIER_COMMIT},
			{Platform.MACOS_X64, true, Holding.INDEX},
			{Platform.MACOS_X64, true, Holding.EARLIER_COMMIT},
			{Platform.WINDOWS_X64, true, Holding.INDEX},
			{Platform.WINDOWS_X64, true, Holding.EARLIER_COMMIT}
		};
	}

	/**
	 * Verifies that macOS and Windows find a committed and a staged file whose name differs from the denied place only
	 * in letter case, and that Linux does not.
	 *
	 * @param platform    the platform whose comparison the search uses
	 * @param ignoresCase whether that platform's files ignore case
	 * @param holding     where the repository holds the file
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "caseComparisons")
	public void comparesNamesAsPlatformDoes(Platform platform, boolean ignoresCase, Holding holding) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-case-"));
			Path project = repositoryWithCommit(root);
			write(project.resolve("Keys/Later.key"), SECRET);
			GitWorkTrees.hold(project, "Keys/Later.key", holding);
			Set<HeldEntry> expected = Set.of();
			if (ignoresCase)
				expected = Set.of(new HeldEntry(Path.of("keys/later.key"), "Keys/Later.key"));

			Findings findings = search(root, Yielding.executableFiles(), platform).
				find(List.of(place("keys/later.key")), List.of(), List.of(), List.of(), List.of(), _ -> false);

			Set<HeldEntry> found = findings.committed();
			if (holding == Holding.INDEX)
				found = findings.staged();
			requireThat(found, "found").isEqualTo(expected);
		}
	}

	/**
	 * Verifies that macOS and Windows compare a withheld place with letter case: a committed file whose name differs
	 * from the withheld place only in case is not one that the start withheld, so it is found.
	 *
	 * @param platform the platform whose comparison the search uses
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "caseIgnoringPlatforms")
	public void findsCaseVariantOfWithheldPlace(Platform platform) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-withheld-case-"));
			Path project = repositoryWithCommit(root);
			write(project.resolve("notes/KEY"), SECRET);
			commit(GitWorkTrees.inTestRepository(project), "notes/KEY");

			Findings findings = search(root, Yielding.executableFiles(), platform).
				find(List.of(new Place("notes", Path.of("notes"), "notes/key"::equals)), List.of(),
					List.of(), List.of(), List.of(), _ -> false);

			requireThat(findings.committed(), "committed").
				isEqualTo(Set.of(new HeldEntry(Path.of("notes"), "notes/KEY")));
		}
	}

	/**
	 * Lists the platforms whose files ignore letter case.
	 *
	 * @return the platforms
	 */
	@DataProvider(name = "caseIgnoringPlatforms")
	public Object[][] caseIgnoringPlatforms()
	{
		return new Object[][]
		{
			{Platform.MACOS_X64},
			{Platform.WINDOWS_X64}
		};
	}

	/**
	 * Verifies that a search runs no trace that a Git configuration in the session's Git home asks for.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void ignoresSessionGitHome() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-home-"));
			repositoryWithCommit(root);
			Path trace = root.resolve("trace.log");
			write(root.resolve("session/git-home/.gitconfig"),
				"[trace2]\n\tnormalTarget = " + trace.toString().replace('\\', '/') + "\n");

			search(root, Yielding.executableFiles(), Platform.current()).
				find(List.of(place("keys/later.key")), List.of(), List.of(), List.of(), List.of(), _ -> false);

			requireThat(Files.exists(trace), "traceExists").isFalse();
		}
	}

	/**
	 * Verifies that each Git command of a search runs with an empty home outside the session, an empty global
	 * configuration file, tracing turned off and a limit on what Git allocates, and that the home is removed when the
	 * search ends.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void runsGitWithPrivateHome() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-environment-"));
			Files.createDirectories(root.resolve("project/.git"));
			List<GitStart> starts = new ArrayList<>();
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield,
				Clock.systemUTC(), builder ->
				{
					starts.add(GitStart.of(builder.environment()));
					return new ScriptedGit(0, "");
				});

			search(root, executables, Platform.current()).find(
				List.of(place("key")), List.of(), List.of(), List.of(), List.of(), _ -> false);

			requireThat(starts, "starts").isNotEmpty();
			for (GitStart start : starts)
			{
				Map<String, String> environment = start.environment();
				Path home = Path.of(environment.get("HOME"));
				requireThat(start.homeEntries(), "homeEntries").isEmpty();
				requireThat(home.startsWith(root.resolve("session")), "homeInSession").isFalse();
				requireThat(home.startsWith(root.resolve("project")), "homeInProject").isFalse();
				requireThat(start.globalConfigurationSize(), "globalConfigurationSize").isEqualTo(0L);
				requireThat(environment.get("GIT_TRACE2"), "trace").isEqualTo("0");
				requireThat(environment.get("GIT_TRACE2_EVENT"), "traceEvent").isEqualTo("0");
				requireThat(environment.get("GIT_TRACE2_PERF"), "tracePerformance").isEqualTo("0");
				requireThat(environment.get("GIT_ALLOC_LIMIT"), "allocationLimit").isNotNull();
				requireThat(Files.exists(home), "homeRemains").isFalse();
			}
		}
	}

	/**
	 * Lists Git configuration files that hold a setting with which Git reads another file or reads the repository
	 * another way.
	 *
	 * @return the file relative to {@code .git}, and its added content
	 */
	@DataProvider(name = "includingConfigurations")
	public Object[][] includingConfigurations()
	{
		return new Object[][]
		{
			{"config", "[include]\n\tpath = other\n"},
			{"config", "[includeIf \"gitdir:/elsewhere\"]\n\tpath = other\n"},
			{"config", "[extensions]\n\tworktreeConfig = true\n"},
			{"config.worktree", "[include]\n\tpath = other\n"},
			{"worktrees/linked/config.worktree", "[include]\n\tpath = other\n"}
		};
	}

	/**
	 * Verifies that a repository whose configuration includes another file or sets an extension is refused, naming the
	 * file, before Git reads the repository.
	 *
	 * @param file    the configuration file, relative to {@code .git}
	 * @param content what the file gains
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "includingConfigurations")
	public void refusesIncludingConfiguration(String file, String content) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-include-"));
			Path project = repositoryWithCommit(root);
			GitWorkTrees.addLinkedWorkTree(project, root.resolve("linked"));
			Path configuration = project.resolve(".git").resolve(file);
			Files.writeString(configuration, content, UTF_8, CREATE, APPEND);
			List<List<String>> commands = new ArrayList<>();
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield,
				Clock.systemUTC(), builder ->
				{
					commands.add(List.copyOf(builder.command()));
					return builder.start();
				});
			SessionRepositorySearch search = search(root, executables, Platform.current());

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(place("key")), List.of(), List.of(), List.of(), List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains(configuration.toString()).
				contains("include or extension");
			for (List<String> command : commands)
				requireThat(command, "command").contains("config");
		}
	}

	/**
	 * Verifies that the search stops at the first entry that refuses the resume, so that what Git lists after it is not
	 * read. The scripted listing holds the denied file and then output that no search can read.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void stopsAtFirstRefusingEntry() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-stop-"));
			Files.createDirectories(root.resolve("project/.git"));
			// "git ls-tree -r -z" writes the mode, type, ID and path of each file, each ending with a NUL byte
			String file = "100644 blob " + "3".repeat(40) + "\tkeys/later.key\0";
			SessionRepositorySearch search = search(root, scripted(new ArrayList<>(), command ->
			{
				if (command.contains("cat-file"))
					return new ScriptedGit(0, "commit " + "1".repeat(40) + "\n");
				if (command.contains("rev-parse"))
					return new ScriptedGit(0, "2".repeat(40) + "\n");
				if (command.contains("ls-tree"))
					return new ScriptedGit(0, file + "unreadable\0");
				return new ScriptedGit(0, "");
			}), Platform.current());

			Findings findings = search.find(List.of(place("keys/later.key")), List.of(), List.of(), List.of(),
				List.of(), _ -> false);

			requireThat(findings.committed(), "committed").
				isEqualTo(Set.of(new HeldEntry(Path.of("keys/later.key"), "keys/later.key")));
		}
	}

	/**
	 * Returns each listing of Git that can hold a path with a {@code ..} part, with a platform that reads the path as one
	 * that leaves its folder.
	 *
	 * @return the Git subcommand that lists the path, the platform and the path
	 */
	@DataProvider(name = "pathsWithParentPart")
	public static Object[][] pathsWithParentPart()
	{
		return new Object[][]
		{
			{"ls-tree", Platform.LINUX_X64, "keys/../../outside.key"},
			{"ls-files", Platform.LINUX_X64, "keys/../../outside.key"},
			// Windows also separates names with a backslash
			{"ls-tree", Platform.WINDOWS_X64, "keys/name\\..\\..\\..\\outside.key"}
		};
	}

	/**
	 * Verifies that a path that a commit or the index lists with a {@code ..} part refuses the search, so that CAT never
	 * resolves it to a file outside the folder that it names.
	 *
	 * @param listing  the Git subcommand that lists the path
	 * @param platform the platform of the search
	 * @param path     the listed path
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "pathsWithParentPart")
	public void refusesListedPathWithParentPart(String listing, Platform platform, String path) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-parent-"));
			Files.createDirectories(root.resolve("project/.git"));
			String id = "3".repeat(40);
			// "ls-tree -r -z" writes "<mode> <type> <id>\t<path>", and "ls-files --stage -z" "<mode> <id> <stage>\t<path>"
			Map<String, String> listed = Map.of("ls-tree", "100644 blob " + id + "\t" + path + "\0",
				"ls-files", "100644 " + id + " 0\t" + path + "\0");
			SessionRepositorySearch search = search(root, scripted(new ArrayList<>(), command ->
			{
				if (command.contains("cat-file"))
					return new ScriptedGit(0, "commit " + "1".repeat(40) + "\n");
				if (command.contains("rev-parse"))
					return new ScriptedGit(0, "2".repeat(40) + "\n");
				if (command.contains(listing))
					return new ScriptedGit(0, listed.get(listing));
				return new ScriptedGit(0, "");
			}), platform);

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(place("keys")), List.of(), List.of(), List.of(), List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains("\"..\" part").doesNotContain("outside");
		}
	}

	/**
	 * Verifies that the search stops at the first object that holds a denied file's content, so that what Git lists
	 * after it is not read. The scripted listing holds that object and then output that no search can read.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void stopsAtFirstDeniedContent() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-content-stop-"));
			Files.createDirectories(root.resolve("project/.git"));
			Path denied = Files.writeString(root.resolve("denied.key"), SECRET, UTF_8);
			String id = "3".repeat(40);
			SessionRepositorySearch search = search(root, scripted(new ArrayList<>(), command ->
			{
				if (command.contains("hash-object"))
					return new ScriptedGit(0, id + "\n");
				if (command.contains("cat-file"))
					return new ScriptedGit(0, "blob " + id + "\nunreadable\n");
				return new ScriptedGit(0, "");
			}), Platform.current());

			Findings findings = search.find(List.of(), List.of(denied), List.of(), List.of(), List.of(), _ -> false);

			requireThat(findings.stored(), "stored").isEqualTo(Set.of(denied));
		}
	}

	/**
	 * Verifies that a search is refused when Git lists more entries than the limit, also when each of them is withheld.
	 * A few trees that reuse each other make one commit list many more files than the repository holds objects.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void limitsListedEntries() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-entries-"));
			Path project = repositoryWithCommit(root);
			commitNestedTrees(project, root.resolve("tree"));
			SessionRepositorySearch search = search(root, Yielding.executableFiles(), Platform.current(),
				Clock.systemUTC(), new Limits(Duration.ofMinutes(5), 50));

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(
					List.of(new Place("notes", Path.of("notes"), _ -> true)), List.of(), List.of(), List.of(),
						List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains("more than 50 entries");
		}
	}

	/**
	 * Verifies that the entry limit applies while Git lists a commit's tree, before Git has read the whole of it. The
	 * last part of the tree is a tree that the repository lacks, which a listing that reads the whole tree before it
	 * prints anything fails on.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void limitsEntriesWhileTreeIsListed() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-stream-"));
			Path project = repositoryWithCommit(root);
			Git git = GitWorkTrees.inTestRepository(project);
			Path scratch = root.resolve("tree");
			ByteArrayOutputStream notes = new ByteArrayOutputStream();
			appendTreeEntry(notes, "40000", "counted", storeNestedTrees(git, scratch));
			appendTreeEntry(notes, "40000", "missing", "1".repeat(40));
			ByteArrayOutputStream rootTree = new ByteArrayOutputStream();
			appendTreeEntry(rootTree, "40000", "notes", storeTree(git, notes, scratch));
			git.run("commit-tree", "-m", "a tree that lacks a part", storeTree(git, rootTree, scratch));
			SessionRepositorySearch search = search(root, Yielding.executableFiles(), Platform.current(),
				Clock.systemUTC(), new Limits(Duration.ofMinutes(5), 50));

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(
					List.of(new Place("notes", Path.of("notes"), _ -> true)), List.of(), List.of(), List.of(),
						List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains("more than 50 entries");
		}
	}

	/**
	 * Verifies that a search refuses a repository whose index stands for the files of a folder by one entry, which Git
	 * expands into every file of the folder when it reads the index.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesSparseIndex() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-sparse-"));
			Path project = repositoryWithCommit(root);
			Git git = GitWorkTrees.inTestRepository(project);
			write(project.resolve("notes/note.txt"), "note\n");
			write(project.resolve("other/other.txt"), "other\n");
			commit(git, "notes/note.txt");
			commit(git, "other/other.txt");
			Path configuration = project.resolve(".git/config");
			byte[] before = Files.readAllBytes(configuration);
			git.run("sparse-checkout", "init", "--cone", "--sparse-index");
			git.run("sparse-checkout", "set", "other");
			requireThat(git.run("ls-files", "--sparse", "--stage"), "index").contains("040000 ");
			// The search refuses the extension settings that sparse-checkout writes, and Git expands the index without them
			Files.write(configuration, before);
			Files.delete(project.resolve(".git/config.worktree"));
			SessionRepositorySearch search = search(root, Yielding.executableFiles(), Platform.current());

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(place("absent.key")), List.of(), List.of(), List.of(), List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains("sparse");
		}
	}

	/**
	 * Lists the forms of an index that Git writes, each of which the search reads.
	 *
	 * @return the form and the version number that the index then holds
	 */
	@DataProvider(name = "indexFormats")
	public Object[][] indexFormats()
	{
		return new Object[][]
		{
			// What Git writes unless something asks for another form
			{"plain", 2},
			// An entry that a file is only meant to be added needs the flags that version 3 holds
			{"intent_to_add", 3},
			// Version 4 writes each name as a change to the name before it
			{"version_4", 4},
			// A split index keeps most entries in a second file
			{"split", 2}
		};
	}

	/**
	 * Verifies that a file that only the index holds is found in each form of an index, also after an entry whose path is
	 * longer than the length that an entry records.
	 *
	 * @param form    how the index is written
	 * @param version the version number that the index then holds
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "indexFormats")
	public void findsStagedFileInEachIndexFormat(String form, int version) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-format-"));
			Path project = repositoryWithCommit(root);
			Git git = GitWorkTrees.inTestRepository(project);
			String blob = git.run("hash-object", "-w", "--", "base.txt").strip();
			String longPath = ("a".repeat(200) + "/").repeat(25) + "entry";
			git.run("update-index", "--add", "--cacheinfo", "100644," + blob + "," + longPath);
			write(project.resolve("keys/hidden.key"), SECRET);
			git.run("add", "--force", "--", "keys/hidden.key");
			if (form.equals("intent_to_add"))
			{
				write(project.resolve("new.txt"), "new\n");
				git.run("add", "--intent-to-add", "--force", "--", "new.txt");
			}
			else if (form.equals("version_4"))
				git.run("update-index", "--index-version", "4");
			else if (form.equals("split"))
			{
				git.run("update-index", "--split-index");
				try (Stream<Path> entries = Files.list(project.resolve(".git")))
				{
					requireThat(entries.anyMatch(entry -> entry.getFileName().toString().startsWith("sharedindex.")),
						"hasSharedIndex").isTrue();
				}
			}
			byte[] header = Files.readAllBytes(project.resolve(".git/index"));
			requireThat(ByteBuffer.wrap(header).getInt(4), "version").isEqualTo(version);
			SessionRepositorySearch search = search(root, Yielding.executableFiles(), Platform.current());

			Findings findings = search.find(List.of(place("keys/hidden.key")), List.of(), List.of(), List.of(),
				List.of(), _ -> false);

			requireThat(findings.staged(), "staged").
				isEqualTo(Set.of(new HeldEntry(Path.of("keys/hidden.key"), "keys/hidden.key")));
		}
	}

	/**
	 * Verifies that a search is refused when an index holds more entries than the search may list, before Git reads the
	 * index, although Git would list none of them for the searched place.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void limitsIndexEntries() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-index-"));
			Path project = repositoryWithCommit(root);
			Git git = GitWorkTrees.inTestRepository(project);
			String blob = git.run("hash-object", "-w", "--", "base.txt").strip();
			List<String> arguments = new ArrayList<>(List.of("update-index", "--add"));
			for (int entry = 0; entry < 60; ++entry)
			{
				arguments.add("--cacheinfo");
				arguments.add("100644," + blob + ",entry" + entry);
			}
			git.run(arguments.toArray(String[]::new));
			SessionRepositorySearch search = search(root, Yielding.executableFiles(), Platform.current(),
				Clock.systemUTC(), new Limits(Duration.ofMinutes(5), 50));

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(place("absent.key")), List.of(), List.of(), List.of(), List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains("more than 50 entries");
		}
	}

	/**
	 * Verifies that a search refuses a small index whose names take far more memory than the file holds: each name of a
	 * version 4 index repeats the name before it and adds to it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void limitsExpandedIndexNames() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-names-"));
			Path project = repositoryWithCommit(root);
			writeGrowingIndex(project.resolve(".git/index"), 24_000);
			SessionRepositorySearch search = search(root, Yielding.executableFiles(), Platform.current());

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(place("absent.key")), List.of(), List.of(), List.of(), List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains("256 MiB");
		}
	}

	/**
	 * Lists the configuration files that Git reads in a {@code .git} folder.
	 *
	 * @return the file's name
	 */
	@DataProvider(name = "configurationFiles")
	public Object[][] configurationFiles()
	{
		return new Object[][]
		{
			{"config"},
			{"config.worktree"}
		};
	}

	/**
	 * Verifies that a search refuses a configuration file of more than 1 MiB before Git reads its settings.
	 *
	 * @param file the configuration file's name
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "configurationFiles")
	public void refusesOversizedConfiguration(String file) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-config-"));
			Path project = repositoryWithCommit(root);
			Path configuration = project.resolve(".git").resolve(file);
			Files.writeString(configuration, ("# " + "x".repeat(97) + "\n").repeat(11_000), UTF_8, CREATE, APPEND);
			SessionRepositorySearch search = search(root, Yielding.executableFiles(), Platform.current());

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(place("absent.key")), List.of(), List.of(), List.of(), List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains(configuration.toString()).contains("1 MiB");
		}
	}

	/**
	 * Verifies that the search's time also ends while it walks the folders of a denied folder that holds no file. The
	 * first folder that the search asks about advances its clock past the limit.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void limitsTimeOfFolderWalk() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-walk-"));
			Path project = repositoryWithCommit(root);
			Path denied = Files.createDirectories(root.resolve("denied/a/b/c")).getParent().getParent().getParent();
			ManualClock clock = new ManualClock(Instant.EPOCH);
			List<Path> visited = new ArrayList<>();
			String home = root.resolve("user-home").toString();
			SessionRepositorySearch search = new SessionRepositorySearch(project,
				Map.of("PATH", System.getenv("PATH"), "HOME", home, "USERPROFILE", home), Yielding.executableFiles(),
				Platform.current(), clock, new Limits(Duration.ofMinutes(1), Limits.DEFAULT.entries()), (_, path) ->
				{
					visited.add(path);
					clock.advance(Duration.ofMinutes(2));
					return false;
				}, _ -> true);

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(), List.of(denied), List.of(), List.of(), List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains("longer than");
			requireThat(visited, "visited").isEqualTo(List.of(denied.toRealPath()));
		}
	}

	/**
	 * Verifies that the time limit covers a whole search: commands that each end well within it but together exceed it
	 * make the search refuse. Each scripted command advances the search's clock.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void limitsTimeOfAllCommandsTogether() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-total-"));
			Files.createDirectories(root.resolve("project/.git"));
			ManualClock clock = new ManualClock(Instant.EPOCH);
			List<List<String>> commands = new ArrayList<>();
			SessionRepositorySearch search = search(root, scripted(commands, _ ->
			{
				clock.advance(Duration.ofMillis(400));
				return new ScriptedGit(0, "");
			}), Platform.current(), clock, new Limits(Duration.ofSeconds(1), Limits.DEFAULT.entries()));

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of(place("key")), List.of(), List.of(), List.of(), List.of(), _ -> false));

			requireThat(refusal.getMessage(), "message").contains("longer than 1 second");
			requireThat(commands, "commands").size().isEqualTo(3);
		}
	}

	/**
	 * Lists the kinds of entry that make a denied folder impossible to hash.
	 *
	 * @return the kind
	 */
	@DataProvider(name = "unreadableEntries")
	public Object[][] unreadableEntries()
	{
		return new Object[][]
		{
			{"file"},
			{"folder"}
		};
	}

	/**
	 * Verifies that the refusal for a denied folder that holds an unreadable entry names the denied folder and not the
	 * entry, whose name the resume's caller may not know.
	 *
	 * @param kind whether the unreadable entry is a file or a folder
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "unreadableEntries")
	public void namesOnlyDeniedFolder(String kind) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-name-"));
			repositoryWithCommit(root);
			Path denied = root.resolve("denied");
			Path entry = denied.resolve("entry-7f3a");
			if (kind.equals("file"))
				write(entry, SECRET);
			else
				write(entry.resolve("content"), SECRET);
			if (!entry.getFileSystem().supportedFileAttributeViews().contains("posix"))
				throw new SkipException("The file system holds no POSIX permissions");
			Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(entry);
			Files.setPosixFilePermissions(entry, PosixFilePermissions.fromString("---------"));
			try
			{
				if (Files.isReadable(entry))
				{
					requireThat(Files.getPosixFilePermissions(entry), "permissions").isEmpty();
					throw new SkipException("The tests run with the privilege to read every file");
				}
				SessionRepositorySearch search = search(root, Yielding.executableFiles(), Platform.current());

				IOException refusal = expectThrows(IOException.class, () ->
					search.find(List.of(place("keys/later.key")), List.of(denied), List.of(), List.of(),
						List.of(), _ -> false));

				requireThat(refusal.getMessage(), "message").contains("cannot read " + denied);
				for (Throwable link = refusal; link != null; link = link.getCause())
					requireThat(String.valueOf(link.getMessage()), "message").doesNotContain("entry-7f3a");
			}
			finally
			{
				Files.setPosixFilePermissions(entry, permissions);
			}
		}
	}

	/**
	 * Creates a search of the project in a folder, with the limits of a resume's search.
	 *
	 * @param root        the folder that holds the project and the session folder
	 * @param executables starts Git
	 * @param platform    the platform whose comparison of names the search uses
	 * @return the search
	 */
	private static SessionRepositorySearch search(Path root, ExecutableFiles executables, Platform platform)
	{
		return search(root, executables, platform, Clock.systemUTC(), Limits.DEFAULT);
	}

	/**
	 * Creates a search of the project in a folder, run by an account whose home directory is {@code user-home} in that
	 * folder.
	 *
	 * @param root        the folder that holds the project
	 * @param executables starts Git
	 * @param platform    the platform whose comparison of names the search uses
	 * @param clock       tells the time by which the search must end
	 * @param limits      how much the search may do
	 * @return the search
	 */
	private static SessionRepositorySearch search(Path root, ExecutableFiles executables, Platform platform,
		Clock clock, Limits limits)
	{
		String home = root.resolve("user-home").toString();
		return new SessionRepositorySearch(root.resolve("project"),
			Map.of("PATH", System.getenv("PATH"), "HOME", home, "USERPROFILE", home), executables, platform, clock,
			limits, (_, _) -> false, _ -> true);
	}

	/**
	 * Creates a place that stands for the denial of the same path and that the start withheld nothing at.
	 *
	 * @param path the path in the repository
	 * @return the place
	 */
	private static Place place(String path)
	{
		return new Place(path, Path.of(path), _ -> false);
	}

	/**
	 * Creates a way to start Git that records each command and answers it with a script.
	 *
	 * @param commands receives each command
	 * @param script   gives the process that answers a command
	 * @return the way to start Git
	 */
	private static ExecutableFiles scripted(List<List<String>> commands, Function<List<String>, Process> script)
	{
		return ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield, Clock.systemUTC(), builder ->
		{
			List<String> command = List.copyOf(builder.command());
			commands.add(command);
			return script.apply(command);
		});
	}

	/**
	 * Finds the first recorded command of a Git subcommand.
	 *
	 * @param commands   the recorded commands
	 * @param subcommand the subcommand
	 * @return the command
	 * @throws java.util.NoSuchElementException if no command runs the subcommand
	 */
	private static List<String> commandOf(List<List<String>> commands, String subcommand)
	{
		return commands.stream().filter(command -> command.contains(subcommand)).findFirst().orElseThrow();
	}

	/**
	 * Writes a version 4 index whose first name is {@code a} and whose every further name adds one {@code a} to the name
	 * before it.
	 *
	 * @param index   the index file
	 * @param entries the number of entries
	 * @throws IOException if the file cannot be written
	 */
	private static void writeGrowingIndex(Path index, int entries) throws IOException
	{
		ByteArrayOutputStream content = new ByteArrayOutputStream();
		DataOutputStream output = new DataOutputStream(content);
		output.writeBytes("DIRC");
		output.writeInt(4);
		output.writeInt(entries);
		for (int length = 1; length <= entries; ++length)
		{
			// The times, device and inode
			output.write(new byte[24]);
			output.writeInt(0100644);
			// The owner, group, size and object ID
			output.write(new byte[32]);
			// The flags record a name's length up to 4095
			output.writeShort(Math.min(length, 0xFFF));
			// Remove nothing from the name before, and add "a"
			output.writeByte(0);
			output.writeBytes("a\0");
		}
		try
		{
			content.writeBytes(MessageDigest.getInstance("SHA-1").digest(content.toByteArray()));
		}
		catch (NoSuchAlgorithmException e)
		{
			throw new AssertionError("Every Java platform provides SHA-1", e);
		}
		Files.write(index, content.toByteArray());
	}

	/**
	 * Creates the project's repository with one committed file.
	 *
	 * @param root the folder that holds the project
	 * @return the project
	 * @throws IOException if the repository cannot be created
	 */
	private static Path repositoryWithCommit(Path root) throws IOException
	{
		Path project = GitWorkTrees.create(root.resolve("project"));
		write(project.resolve("base.txt"), "base\n");
		commit(GitWorkTrees.inTestRepository(project), "base.txt");
		return project;
	}

	/**
	 * Creates a commit that holds 10,000 files below {@code notes}, which four trees store by each naming the tree below
	 * it ten times.
	 *
	 * @param project the repository, which holds {@code base.txt}
	 * @param scratch a file in which each tree is written before Git stores it
	 * @throws IOException if Git fails or {@code scratch} cannot be written
	 */
	private static void commitNestedTrees(Path project, Path scratch) throws IOException
	{
		Git git = GitWorkTrees.inTestRepository(project);
		ByteArrayOutputStream rootTree = new ByteArrayOutputStream();
		appendTreeEntry(rootTree, "40000", "notes", storeNestedTrees(git, scratch));
		git.run("commit-tree", "-m", "nested trees", storeTree(git, rootTree, scratch));
	}

	/**
	 * Stores a tree that holds 10,000 files, which four trees store by each naming the tree below it ten times.
	 *
	 * @param git     the repository, whose work tree holds {@code base.txt}
	 * @param scratch a file in which each tree is written before Git stores it
	 * @return the tree's ID
	 * @throws IOException if Git fails or {@code scratch} cannot be written
	 */
	private static String storeNestedTrees(Git git, Path scratch) throws IOException
	{
		String id = git.run("hash-object", "-w", "--", "base.txt").strip();
		String mode = "100644";
		for (int level = 0; level < 4; ++level)
		{
			ByteArrayOutputStream tree = new ByteArrayOutputStream();
			for (int entry = 0; entry < 10; ++entry)
				appendTreeEntry(tree, mode, "entry" + entry, id);
			id = storeTree(git, tree, scratch);
			mode = "40000";
		}
		return id;
	}

	/**
	 * Appends an entry to the content of a tree, in the form in which Git stores it.
	 *
	 * @param tree the content of the tree
	 * @param mode the entry's mode
	 * @param name the entry's name
	 * @param id   the ID of the object that the entry names
	 */
	private static void appendTreeEntry(ByteArrayOutputStream tree, String mode, String name, String id)
	{
		tree.writeBytes((mode + " " + name + "\0").getBytes(UTF_8));
		tree.writeBytes(HexFormat.of().parseHex(id));
	}

	/**
	 * Stores a tree in a repository.
	 *
	 * @param git     the repository
	 * @param tree    the content of the tree
	 * @param scratch a file in which the tree is written before Git stores it
	 * @return the tree's ID
	 * @throws IOException if Git fails or {@code scratch} cannot be written
	 */
	private static String storeTree(Git git, ByteArrayOutputStream tree, Path scratch) throws IOException
	{
		Files.write(scratch, tree.toByteArray());
		return git.run("hash-object", "-w", "-t", "tree", "--", scratch.toString()).strip();
	}

	/**
	 * Commits a file.
	 *
	 * @param git  the repository
	 * @param file the file, relative to the work tree
	 * @throws IOException if Git fails
	 */
	private static void commit(Git git, String file) throws IOException
	{
		git.run("add", "--force", "--", file);
		git.run("commit", "--quiet", "--no-verify", "--message", "add " + file);
	}

	/**
	 * Writes a file, creating the folders that lead to it.
	 *
	 * @param file    the file
	 * @param content the content
	 * @throws IOException if the file cannot be written
	 */
	private static void write(Path file, String content) throws IOException
	{
		Files.createDirectories(file.getParent());
		Files.writeString(file, content, UTF_8);
	}

	/**
	 * Creates a named pipe, which the Java platform cannot create.
	 *
	 * @param pipe the pipe
	 * @throws IOException if the pipe cannot be created
	 */
	private static void createPipe(Path pipe) throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows keeps no named pipes among its files");
		try (Process process = new ProcessBuilder("mkfifo", pipe.toString()).redirectErrorStream(true).start())
		{
			String messages = new String(process.getInputStream().readAllBytes(), UTF_8);
			requireThat(process.waitFor(), "mkfifoStatus").withContext(messages, "messages").isEqualTo(0);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while creating " + pipe, e);
		}
	}

	/**
	 * Creates an entry of a repository.
	 */
	@FunctionalInterface
	public interface EntryCreator
	{
		/**
		 * Creates the entry.
		 *
		 * @param repository the repository's {@code .git} folder
		 * @param root       the folder that holds the project
		 * @throws IOException if the entry cannot be created
		 */
		void create(Path repository, Path root) throws IOException;
	}

	/**
	 * What one Git process of a search started with.
	 *
	 * @param environment             the process's environment
	 * @param homeEntries             what the home directory held when the process started
	 * @param globalConfigurationSize the size of the global configuration file then, or -1 if no file was named
	 */
	private record GitStart(Map<String, String> environment, List<Path> homeEntries, long globalConfigurationSize)
	{
		/**
		 * Records what a Git process is about to start with.
		 *
		 * @param environment the process's environment
		 * @return what the process starts with
		 */
		private static GitStart of(Map<String, String> environment)
		{
			Map<String, String> copy = Map.copyOf(environment);
			try (Stream<Path> entries = Files.list(Path.of(copy.get("HOME"))))
			{
				long size = -1;
				String global = copy.get("GIT_CONFIG_GLOBAL");
				if (global != null)
					size = Files.size(Path.of(global));
				return new GitStart(copy, entries.toList(), size);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		}
	}

	/**
	 * A Git process that has exited, with its output already written.
	 */
	private static final class ScriptedGit extends Process
	{
		private final int status;
		private final byte[] output;
		private final InputStream standardOutput;

		/**
		 * Creates the process.
		 *
		 * @param status the exit status
		 * @param output what the process printed on its standard output, which it also prints on its standard error
		 */
		private ScriptedGit(int status, String output)
		{
			this.status = status;
			this.output = output.getBytes(UTF_8);
			this.standardOutput = new ByteArrayInputStream(this.output);
		}

		@Override
		public OutputStream getOutputStream()
		{
			return OutputStream.nullOutputStream();
		}

		@Override
		public InputStream getInputStream()
		{
			return standardOutput;
		}

		@Override
		public InputStream getErrorStream()
		{
			return new ByteArrayInputStream(output);
		}

		@Override
		public int waitFor()
		{
			return status;
		}

		@Override
		public int exitValue()
		{
			return status;
		}

		@Override
		public void destroy()
		{
		}
	}
}
