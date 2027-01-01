package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.runner.SessionRepositorySearch;
import com.holdmyspot.cat.common.runner.SessionRepositorySearch.Findings;
import com.holdmyspot.cat.common.runner.SessionRepositorySearch.HeldEntry;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.function.Function;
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
				search.find(List.of("key"), List.of(), List.of()));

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
				search.find(List.of("key"), List.of(), List.of()));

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

			Findings findings = search.find(List.of("key"), List.of(), List.of());

			requireThat(findings.committed(), "committed").isEmpty();
			write(repository.resolve("worktrees/linked100/commondir"), "../..\n");
			commands.clear();
			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of("key"), List.of(), List.of()));
			requireThat(refusal.getMessage(), "message").contains("100");
			requireThat(commands, "commands").isEmpty();
		}
	}

	/**
	 * Verifies that a search that outlasts its time limit kills the running Git process and is refused. A scripted
	 * process that prints nothing and never exits stands for a Git that hangs.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(timeOut = 60_000)
	public void killsGitThatOutlastsLimit() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-deadline-"));
			Files.createDirectories(root.resolve("project/.git"));
			List<HangingGit> started = Collections.synchronizedList(new ArrayList<>());
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(Thread::yield,
				Clock.systemUTC(), _ ->
				{
					HangingGit process = new HangingGit();
					started.add(process);
					return process;
				});
			SessionRepositorySearch search = new SessionRepositorySearch(root.resolve("project"),
				root.resolve("session"), Map.of("PATH", System.getenv("PATH")), executables, Platform.current(),
				Duration.ofSeconds(1));

			IOException refusal = expectThrows(IOException.class, () ->
				search.find(List.of("key"), List.of(), List.of()));

			requireThat(refusal.getMessage(), "message").contains("longer than 1 second");
			requireThat(started.size(), "startedProcesses").isEqualTo(1);
			requireThat(started.getFirst().isAlive(), "alive").isFalse();
		}
	}

	/**
	 * Verifies that every command of a search names the repository that it reads, and that the history listing turns off
	 * the configuration that would have it read other files.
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
			// Git's batch check prints "<type> <id>" for each object. A configuration listing that matches nothing exits
			// with status 1.
			SessionRepositorySearch search = search(root, scripted(commands, command ->
			{
				if (command.contains("config"))
					return new ScriptedGit(1, "");
				if (command.contains("cat-file"))
					return new ScriptedGit(0, "commit " + "1".repeat(40) + "\n");
				return new ScriptedGit(0, "");
			}), Platform.current());

			search.find(List.of("key"), List.of(), List.of());

			for (List<String> command : commands)
				requireThat(command, "command").contains("--git-dir=.git");
			List<String> log = commands.stream().filter(command -> command.contains("log")).findFirst().orElseThrow();
			requireThat(log, "log").containsAll(List.of("--no-mailmap", "diff.orderFile=/dev/null",
				"core.commitGraph=false"));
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
				search.find(List.of("key"), List.of(), List.of()));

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
			Git git = new Git(project);
			write(project.resolve("keys/later.key"), SECRET);
			commit(git, "keys/later.key");
			git.run("reset", "--quiet", "--hard", "HEAD~1");
			git.run("reflog", "expire", "--expire=now", "--all");
			Files.delete(project.resolve(".git/ORIG_HEAD"));

			Findings findings = search(root, Yielding.executableFiles(), Platform.current()).
				find(List.of("keys/later.key"), List.of(), List.of());

			requireThat(findings.committed(), "committed").
				isEqualTo(Set.of(new HeldEntry("keys/later.key", "keys/later.key")));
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
			new Git(project).run("hash-object", "-w", "--", "notes.txt");

			Findings findings = search(root, Yielding.executableFiles(), Platform.current()).
				find(List.of("keys/later.key"), List.of(denied, other), List.of());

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
				search.find(List.of("keys/later.key"), List.of(denied), List.of()));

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
			Git git = new Git(project);
			write(project.resolve("keys/later.key"), SECRET);
			commit(git, "keys/later.key");
			git.run("config", "diff.orderFile", root.resolve("absent").toString());

			Findings findings = search(root, Yielding.executableFiles(), Platform.current()).
				find(List.of("keys/later.key"), List.of(), List.of());

			requireThat(findings.committed(), "committed").
				isEqualTo(Set.of(new HeldEntry("keys/later.key", "keys/later.key")));
		}
	}

	/**
	 * Lists how each platform compares the name of a denied place with the names that the repository holds.
	 *
	 * @return the platform and whether it ignores case
	 */
	@DataProvider(name = "caseComparisons")
	public Object[][] caseComparisons()
	{
		return new Object[][]
		{
			{Platform.LINUX_X64, false},
			{Platform.MACOS_X64, true},
			{Platform.WINDOWS_X64, true}
		};
	}

	/**
	 * Verifies that macOS and Windows find a committed and a staged file whose name differs from the denied place only
	 * in letter case, that Linux does not, and that every platform compares a withheld place exactly.
	 *
	 * @param platform    the platform whose comparison the search uses
	 * @param ignoresCase whether that platform's files ignore case
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "caseComparisons")
	public void comparesNamesAsPlatformDoes(Platform platform, boolean ignoresCase) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "search-case-"));
			Path project = repositoryWithCommit(root);
			Git git = new Git(project);
			write(project.resolve("Keys/Later.key"), SECRET);
			commit(git, "Keys/Later.key");
			Set<HeldEntry> expected = Set.of();
			if (ignoresCase)
				expected = Set.of(new HeldEntry("keys/later.key", "Keys/Later.key"));

			Findings findings = search(root, Yielding.executableFiles(), platform).
				find(List.of("keys/later.key"), List.of(), List.of());

			requireThat(findings.committed(), "committed").isEqualTo(expected);
			requireThat(findings.staged(), "staged").isEqualTo(expected);
		}
	}

	/**
	 * Creates a search of the project in a folder, with a short enough time limit for a test.
	 *
	 * @param root        the folder that holds the project and the session folder
	 * @param executables starts Git
	 * @param platform    the platform whose comparison of names the search uses
	 * @return the search
	 */
	private static SessionRepositorySearch search(Path root, ExecutableFiles executables, Platform platform)
	{
		return new SessionRepositorySearch(root.resolve("project"), root.resolve("session"),
			Map.of("PATH", System.getenv("PATH")), executables, platform, SessionRepositorySearch.TIME_LIMIT);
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
		commit(new Git(project), "base.txt");
		return project;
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

	/**
	 * A Git process that prints nothing and runs until it is killed.
	 */
	private static final class HangingGit extends Process
	{
		/**
		 * The status that a POSIX process reports after {@code SIGKILL} stopped it.
		 */
		private static final int KILLED = 137;
		private final CountDownLatch killed = new CountDownLatch(1);

		@Override
		public OutputStream getOutputStream()
		{
			return OutputStream.nullOutputStream();
		}

		@Override
		public InputStream getInputStream()
		{
			return new InputStream()
			{
				@Override
				public int read() throws IOException
				{
					try
					{
						killed.await();
						return -1;
					}
					catch (InterruptedException e)
					{
						Thread.currentThread().interrupt();
						throw new InterruptedIOException(e.getMessage());
					}
				}
			};
		}

		@Override
		public InputStream getErrorStream()
		{
			return InputStream.nullInputStream();
		}

		@Override
		public int waitFor() throws InterruptedException
		{
			killed.await();
			return KILLED;
		}

		@Override
		public int exitValue()
		{
			if (killed.getCount() != 0)
				throw new IllegalThreadStateException("The process has not exited");
			return KILLED;
		}

		@Override
		public void destroy()
		{
			killed.countDown();
		}
	}
}
