package com.holdmyspot.cat.common.runner.test;

import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.MarkerPrograms;
import com.holdmyspot.cat.common.fakes.test.ProcessFolder;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.UndeletableDirectory;

import com.holdmyspot.cat.common.fakes.test.Yielding;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE;
import static java.nio.file.attribute.PosixFilePermission.OWNER_READ;
import static java.nio.file.attribute.PosixFilePermission.OWNER_WRITE;
import static java.time.ZoneOffset.UTC;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.CopyDenials;
import com.holdmyspot.cat.common.runner.HarnessProjectRepository;
import com.holdmyspot.cat.common.runner.HarnessProcessResult;
import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import com.holdmyspot.cat.common.runner.InvalidArgumentsException;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionLaunch;
import com.holdmyspot.cat.common.runner.NestedSessionLock;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.NestedSessionReceipt;
import com.holdmyspot.cat.common.runner.ProcessHandleLiveness;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.secrets.HarnessProcessesSecrets;
import com.holdmyspot.cat.common.secrets.NestedSessionManagerSecrets;
import com.holdmyspot.cat.common.secrets.ProcessHandleLivenessSecrets;
import com.holdmyspot.cat.common.test.ChildJvm;
import com.holdmyspot.cat.common.test.FakeProcessHandle;
import com.holdmyspot.cat.common.test.WindowsJunctions;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongFunction;
import java.util.stream.Stream;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipException;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link NestedSessionManager}.
 * <p>
 * Tests that depend on whether a nested session's owner process is alive run the real {@link ProcessHandleLiveness}
 * over a table of {@link FakeProcessHandle}s in place of the operating system's process table; only {@link
 * #readsOwnerLivenessFromProcessTable()} reads the real table, and the tests of a wall clock that was set read real
 * processes whose starts come from a process folder in place of {@code /proc}.
 */
public final class NestedSessionManagerTest
{
	/**
	 * The identifier of the recorded owner process that a test's process table may report alive.
	 */
	private static final long OWNER_PID = 4001;
	/**
	 * The start of the recorded owner process that a test's process table may report alive.
	 */
	private static final String OWNER_START = "0f1e2d3c4b5a69788796a5b4c3d2e1f0t5000";
	/**
	 * The boot time, in seconds since the epoch, that a process folder shows until a test sets the wall clock.
	 */
	private static final long BOOT_TIME = 1_794_069_622;
	/**
	 * The content of a denied file that no file of a session may hold.
	 */
	private static final String WITHHELD_CONTENT = "withheld-content";

	/**
	 * Creates the test fixture.
	 */
	public NestedSessionManagerTest()
	{
	}
	/**
	 * Verifies that a link target is left out if it lies inside a path that the launch hides, even in the session's own
	 * folder or a re-allowance, or inside a read denial of the caller, also one that names the denied folder through a
	 * symbolic link, and that every other target is kept.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void readableLinkTargetsOmitHiddenAndDenied() throws IOException
	{
		// Requirement: R-I261
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-link-targets-")).toRealPath();
			Path sessionFolder = Files.createDirectories(root.resolve("results/session"));
			Path shared = Files.createDirectories(root.resolve("shared"));
			Path reallowed = Files.createDirectories(root.resolve("private/open"));
			Path holdsHidden = Files.createDirectories(root.resolve("holder"));
			Path ownFile = Files.createDirectories(sessionFolder.resolve("home"));
			Path login = Files.createDirectories(holdsHidden.resolve("login"));
			Path notes = Files.createDirectories(root.resolve("private/notes"));
			Path aliased = Files.createDirectories(root.resolve("aliased/notes"));
			Path alias = Files.createSymbolicLink(root.resolve("alias"), aliased.getParent());
			Path hiddenInReallowance = Files.createDirectories(reallowed.resolve("key"));
			Path records = Files.createDirectories(sessionFolder.resolve("control"));
			// Targets that neither the launch nor the caller keeps from the session, among them one that only holds a
			// hidden folder
			List<Path> kept = List.of(shared, reallowed, holdsHidden, ownFile);
			// Targets inside a hidden path or a denied folder
			List<Path> omitted = List.of(login, notes, aliased, hiddenInReallowance, records);
			ParentPolicy bound = new ParentPolicy(true, List.of(root), List.of(),
				List.of(root.resolve("private"), alias, root.resolve("results")), List.of(reallowed), HostAccess.ALL,
				false, List.of());
			List<Path> linkTargets = new ArrayList<>(kept);
			linkTargets.addAll(omitted);

			List<Path> readable = NestedSessionManager.readableLinkTargets(linkTargets, bound, sessionFolder,
				List.of(login, hiddenInReallowance, records));

			requireThat(readable, "readable").isEqualTo(kept);
		}
	}

	/**
	 * Verifies that a successful nested session is kept once its output is persisted, since every nested session's
	 * results are copied to its results folder.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void keepsSuccessfulSessionAfterOutput() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			Path output = root.resolve("result.json");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.complete(nestedSession, output, "{\"text\":\"done\"}");

			requireThat(Files.readString(output), "output").isEqualTo("{\"text\":\"done\"}");
			requireThat(Files.exists(nestedSession.directory()), "sessionFolder").isTrue();
		}
	}

	/**
	 * Verifies owned session folders do not inherit permissive process-umask permissions.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void createsOwnerOnlySessionFolder() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSession nestedSession = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer()).create("harness");
			if (nestedSession.directory().getFileSystem().supportedFileAttributeViews().contains("posix"))
			{
				requireThat(Files.getPosixFilePermissions(nestedSession.directory()), "permissions").isEqualTo(
					Set.of(OWNER_READ, OWNER_WRITE, OWNER_EXECUTE));
			}
		}
	}

	/**
	 * Verifies that a nested session's folder holds the files that its manager replaces while a harness runs, its
	 * manifest and its turn checkpoint, in a {@code control} folder that exists with the folders that the harness uses,
	 * so that a sandbox which denies the folders beside the harness's own covers them, and that no regular file but the
	 * lock lies beside them.
	 *
	 * @param fixedSlot {@code true} if the manager has a fixed slot, whose nested session records turn checkpoints
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "fixedSlotOrNot")
	public void keepsReplacedFilesInControlFolder(boolean fixedSlot) throws IOException
	{
		// Requirement: R-I50
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			if (fixedSlot)
				manager = manager.withFixedSlotId("slot-1");
			NestedSession nestedSession = manager.create("harness");
			manager.markHarnessStarting(nestedSession);
			manager.recordHarnessSession(nestedSession, "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
			manager.recordTurnEnded(nestedSession, 1);

			Path directory = nestedSession.directory();
			requireThat(directory.resolve("control"), "control").isDirectory();
			requireThat(directory.resolve("control/session.json"), "manifest").isRegularFile();
			if (fixedSlot)
				requireThat(directory.resolve("control/turn-checkpoint.json"), "checkpoint").isRegularFile();
			List<String> files = new ArrayList<>();
			List<String> folders = new ArrayList<>();
			try (Stream<Path> entries = Files.list(directory))
			{
				for (Path entry : entries.toList())
				{
					if (Files.isDirectory(entry))
						folders.add(entry.getFileName().toString());
					else
						files.add(entry.getFileName().toString());
				}
			}
			requireThat(files.stream().sorted().toList(), "files").isEqualTo(List.of(".lock"));
			requireThat(folders.stream().sorted().toList(), "folders").
				isEqualTo(List.of("artifacts", "control", "home", "project"));
			if (directory.getFileSystem().supportedFileAttributeViews().contains("posix"))
			{
				requireThat(Files.getPosixFilePermissions(directory.resolve("control")), "permissions").isEqualTo(
					Set.of(OWNER_READ, OWNER_WRITE, OWNER_EXECUTE));
			}
		}
	}

	/**
	 * Returns whether the manager that a test uses has a fixed slot.
	 *
	 * @return the cases
	 */
	@DataProvider(name = "fixedSlotOrNot")
	public Object[][] fixedSlotOrNot()
	{
		return new Object[][]
			{
				{true},
				{false}
			};
	}

	/**
	 * Verifies that a nested session whose folder has the earlier shape, with its manifest beside the project instead of
	 * in {@code control}, is not a session that a manager can reopen.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void doesNotReopenSessionOfEarlierShape() throws IOException
	{
		// Requirement: R-I50
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Path directory = nestedSession.directory();
			Files.move(directory.resolve("control/session.json"), directory.resolve("session.json"));
			Files.delete(directory.resolve("control/created-folder"));
			Files.delete(directory.resolve("control"));

			expectThrows(IOException.class, () -> manager.reopen("harness", nestedSession.id()));
		}
	}

	/**
	 * Verifies that a nested session of either harness has, as soon as it is created, the folders {@code project},
	 * {@code home}, {@code artifacts} and {@code control}, each made before the first file that its harness or its
	 * manager writes, with its manifest in {@code control} and the lock the only file beside the folders.
	 *
	 * @param harness the harness of the nested session
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "harnessIds")
	public void createsFoldersBeforeAnyFile(String harness) throws IOException
	{
		// Requirement: R-I50
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());

			Path directory = manager.create(harness).directory();

			List<String> folders = new ArrayList<>();
			List<String> files = new ArrayList<>();
			try (Stream<Path> entries = Files.list(directory))
			{
				for (Path entry : entries.toList())
				{
					if (Files.isDirectory(entry))
						folders.add(entry.getFileName().toString());
					else
						files.add(entry.getFileName().toString());
				}
			}
			requireThat(folders.stream().sorted().toList(), "folders").withContext(harness, "harness").
				isEqualTo(List.of("artifacts", "control", "home", "project"));
			requireThat(files, "files").withContext(harness, "harness").isEqualTo(List.of(".lock"));
			requireThat(directory.resolve("control/session.json"), "manifest").withContext(harness, "harness").
				isRegularFile();
		}
	}

	/**
	 * Returns the identifiers of the harnesses that run nested sessions.
	 *
	 * @return the cases
	 */
	@DataProvider(name = "harnessIds")
	public Object[][] harnessIds()
	{
		return new Object[][]
			{
				{"claude"},
				{"codex"}
			};
	}

	/**
	 * Verifies that a manager with a fixed slot ID creates each nested session at the same path, once the directory of
	 * the nested session before it is gone, so that the paths of the nested session's home and project repeat.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void fixedSlotIdRepeatsSessionPaths() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("slot-1");
			NestedSession first = manager.create("harness");
			TemporaryDirectories.deleteRecursively(first.directory());
			NestedSession second = manager.create("harness");
			requireThat(second.id(), "id").isEqualTo("slot-1");
			requireThat(second.directory(), "directory").isEqualTo(first.directory()).
				isEqualTo(root.resolve("harness").resolve("slot-1"));
			requireThat(Files.isDirectory(second.directory().resolve("home")), "home").isTrue();
			requireThat(Files.isDirectory(second.directory().resolve("project")), "project").isTrue();
		}
	}

	/**
	 * Verifies that a manager with a fixed slot ID refuses to create a nested session where a nested session's files
	 * remain, so that no nested session sees the files of the one before it.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void fixedSlotIdRefusesDirectoryThatRemains() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("slot-1");
			NestedSession first = manager.create("harness");
			Files.writeString(first.directory().resolve("home/login"), "left behind");
			expectThrows(IOException.class, () -> manager.create("harness"));
			requireThat(Files.readString(first.directory().resolve("home/login")), "login").isEqualTo("left behind");
		}
	}

	/**
	 * Verifies that the copy of a nested session that ran in a slot, under the slot's identifier, is kept under the
	 * identifier that the harness gave its session, and that its manifest identifies the directory that holds it.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void namesCopyBySessionId() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.withFixedSlotId("slot-1").create("harness");
			String sessionId = "5d1c0f3e-2a4b-4c6d-8e9f-0a1b2c3d4e5f";
			Path kept = Files.createDirectories(root.resolve("kept").resolve(sessionId));

			NestedSessionManager.copyManifest(nestedSession.directory(), kept, sessionId, root.resolve("project"));

			manager.markCompleted(new NestedSession("harness", sessionId, kept));
			requireThat(Files.readString(kept.resolve("control/session.json")), "manifest").
				contains("\"id\": \"" + sessionId + "\"");
		}
	}

	/**
	 * Verifies that a nested session's record of hidden files returns, besides the files of a call, the earlier files
	 * that still exist, and names each by a path relative to the nested session's folder with {@code /} between names, so
	 * that the record finds the files also after the folder that holds the nested sessions has moved.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void keepsRecordOfHiddenFiles() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path root = Files.createDirectory(parent.resolve("first"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("slot-1");
			NestedSession nestedSession = manager.create("harness");
			Path keys = Files.createDirectories(nestedSession.directory().resolve("project/keys"));
			Path inside = Files.writeString(keys.resolve("inside.key"), "secret");
			Path inputs = Files.createDirectory(root.resolve("inputs"));
			Path outside = Files.writeString(inputs.resolve("outside.key"), "secret");

			requireThat(manager.recordHiddenFiles(nestedSession, List.of(inside, outside)), "hidden").
				isEqualTo(List.of(inside, outside));

			JsonNode record = JsonMapper.builder().build().
				readTree(Files.readString(nestedSession.directory().resolve("control/hidden-files.json")));
			requireThat(record.path("paths").toString(), "paths").
				isEqualTo("[\"project/keys/inside.key\",\"../../inputs/outside.key\"]");

			// Windows refuses to move a folder that holds an open lock file
			manager.closeStartupLease();
			Path moved = Files.move(root, parent.resolve("second"));
			NestedSessionManager movedManager = new NestedSessionManager(jvm.fileLocks(), moved, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession movedSession = new NestedSession("harness", "slot-1", moved.resolve("harness/slot-1"));
			Files.delete(moved.resolve("inputs/outside.key"));
			requireThat(movedManager.recordHiddenFiles(movedSession, List.of()), "kept").
				isEqualTo(List.of(movedSession.directory().resolve("project/keys/inside.key")));
		}
	}

	/**
	 * Verifies that a launch fails when a nested session's record of hidden files is not one that CAT writes, so that no
	 * session starts without the record's denials.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesUnknownHiddenFilesRecord() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Files.writeString(nestedSession.directory().resolve("control/hidden-files.json"),
				"{\"format_version\":2,\"paths\":[]}");

			expectThrows(IOException.class, () -> manager.recordHiddenFiles(nestedSession, List.of()));
		}
	}

	/**
	 * Verifies receipt-retained evidence keeps the project and event artifacts while pruning disposable isolated runtime
	 * state.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void prunesOnlyDisposableRuntimeState() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Files.writeString(nestedSession.directory().resolve("project/source.txt"), "source");
			Files.writeString(nestedSession.directory().resolve("artifacts/turn-1.events"), "events");
			Files.writeString(nestedSession.directory().resolve("home/cache.txt"), "cache");
			Files.createDirectories(nestedSession.directory().resolve("claude"));
			Files.writeString(nestedSession.directory().resolve("claude/settings.json"), "settings");
			manager.markCompleted(nestedSession);

			manager.pruneRuntime(nestedSession);

			requireThat(Files.exists(nestedSession.directory().resolve("project/source.txt")), "project").isTrue();
			requireThat(Files.exists(nestedSession.directory().resolve("artifacts/turn-1.events")), "artifacts").isTrue();
			requireThat(Files.notExists(nestedSession.directory().resolve("home")), "home").isTrue();
			requireThat(Files.notExists(nestedSession.directory().resolve("claude")), "claude").isTrue();
		}
	}

	/**
	 * Verifies bulk pruning preserves running recovery state while removing only terminal nested sessions' disposable
	 * runtime.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void prunesOnlyTerminalRuntimes() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession terminal = manager.create("harness");
			Files.writeString(terminal.directory().resolve("home/cache.txt"), "cache");
			Files.writeString(terminal.directory().resolve("project/source.txt"), "source");
			manager.markCompleted(terminal);
			NestedSession running = manager.create("harness");
			Files.writeString(running.directory().resolve("home/cache.txt"), "cache");

			manager.pruneTerminalRuntimes("harness");

			requireThat(Files.notExists(terminal.directory().resolve("home")), "terminalHome").isTrue();
			requireThat(Files.exists(terminal.directory().resolve("project/source.txt")), "terminalProject").isTrue();
			requireThat(Files.exists(running.directory().resolve("home/cache.txt")), "runningHome").isTrue();
		}
	}

	/**
	 * Verifies bulk pruning leaves alone the entries of a harness root that are not runs, such as the empty
	 * {@code .claude} directories that a harness sandbox creates in the directories above its working directory.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void pruneSkipsEntriesThatAreNotSessions() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession terminal = manager.create("harness");
			Files.writeString(terminal.directory().resolve("home/cache.txt"), "cache");
			manager.markCompleted(terminal);
			Path directory = Files.createDirectory(root.resolve("harness/.claude"));
			Path file = Files.writeString(root.resolve("harness/.mcp.json"), "{}");

			manager.pruneTerminalRuntimes("harness");

			requireThat(Files.notExists(terminal.directory().resolve("home")), "terminalHome").isTrue();
			requireThat(Files.isDirectory(directory), "directory").isTrue();
			requireThat(Files.isRegularFile(file), "file").isTrue();
		}
	}

	/**
	 * Verifies bulk pruning skips a session folder that has no manifest yet, as a requester's copy of a requested
	 * session's nested session does until the session ends, or never has if the session was stopped, and still prunes the
	 * terminal nested sessions beside it. The requester's own session ends and prunes while another requested session is
	 * still running.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void pruneSkipsSessionFolderWithoutManifest() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession terminal = manager.create("harness");
			Files.writeString(terminal.directory().resolve("home/cache.txt"), "cache");
			manager.markCompleted(terminal);
			Path requested = Files.createDirectories(root.resolve("harness/mw9qj3hn-1x2ce9sid1/artifacts"));
			Files.writeString(requested.resolve("transcript.jsonl"), "{}");

			manager.pruneTerminalRuntimes("harness");

			requireThat(Files.notExists(terminal.directory().resolve("home")), "terminalHome").isTrue();
			requireThat(Files.isRegularFile(requested.resolve("transcript.jsonl")), "requestedTranscript").isTrue();
		}
	}

	/**
	 * Verifies failed nested sessions retain non-secret diagnostics for later investigation.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void retainsFailedSessionDiagnostics() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.fail(nestedSession, "harness failed");

			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "manifest").
				contains("failed").contains("harness failed");
		}
	}

	/**
	 * Verifies that a failed nested session, which stays for investigation, holds no copy of either harness's login.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void failedSessionKeepsNoLogin() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Path codexLogin = Files.writeString(nestedSession.directory().resolve("home/auth.json"), "login");
			Path claudeLogin = Files.writeString(Files.createDirectories(nestedSession.directory().resolve("home/.claude")).
				resolve(".credentials.json"), "login");

			manager.fail(nestedSession, "harness did not start");

			requireThat(Files.exists(codexLogin), "codexLogin").isFalse();
			requireThat(Files.exists(claudeLogin), "claudeLogin").isFalse();
			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "manifest").
				contains("harness did not start");
		}
	}

	/**
	 * Verifies that a completed nested session kept for investigation holds no login but keeps its other evidence.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void resultsCopyKeepsNoLogin() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Path login = Files.writeString(nestedSession.directory().resolve("home/auth.json"), "login");
			Path configuration = Files.writeString(nestedSession.directory().resolve("home/config.toml"), "model = \"m\"");
			Path output = root.resolve("output.txt");

			manager.complete(nestedSession, output, "answer");

			requireThat(Files.exists(login), "login").isFalse();
			requireThat(Files.readString(configuration), "configuration").isEqualTo("model = \"m\"");
			requireThat(Files.readString(output), "output").isEqualTo("answer");
		}
	}

	/**
	 * Verifies that removing a nested session's logins does not follow a link that the harness left in the nested
	 * session, so that a file outside the nested session survives.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void loginRemovalDoesNotFollowLinks() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path outside = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-outside-"));
			Path hostLogin = Files.writeString(outside.resolve(".credentials.json"), "host login");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Files.createSymbolicLink(nestedSession.directory().resolve("home/.claude"), outside);

			manager.fail(nestedSession, "harness failed");

			requireThat(Files.readString(hostLogin), "hostLogin").isEqualTo("host login");
			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")),
				"manifest").contains("harness failed");
		}
	}

	/**
	 * Verifies that a nested session's {@code session.json} and its receipt record the authentication that its harness
	 * uses, the source home, the names of the copied parts and the class of login, and that the record stays through the
	 * nested session's later lifecycle records.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void recordsAuthentication() throws IOException
	{
		// Requirement: R-I14
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			AuthenticationEvidence evidence = new AuthenticationEvidence(root.resolve("source-home"),
				List.of("ANTHROPIC_BASE_URL", "ANTHROPIC_AUTH_TOKEN"));
			JsonMapper json = JsonMapper.builder().build();

			manager.initialize(nestedSession, root.resolve("artifact"), root.resolve("project"), "transport",
				List.of("harness", "--model", "model-a"), evidence);
			manager.recordHarnessSession(nestedSession, "session-a");
			Path transcript = Files.writeString(Files.createDirectories(nestedSession.directory().resolve("artifacts")).
				resolve("bridge.jsonl"), "bridge");
			Path receipt = root.resolve("receipt.json");
			NestedSessionReceipt.write(json, Yielding.fileReplacer(), receipt, nestedSession, transcript, List.of());

			JsonNode manifest = json.readTree(Files.readString(nestedSession.directory().resolve("control/session.json")));
			requireThat(AuthenticationEvidence.fromJson(manifest.path(AuthenticationEvidence.FIELD)), "manifest").
				isEqualTo(evidence);
			JsonNode receiptDocument = json.readTree(Files.readString(receipt));
			requireThat(AuthenticationEvidence.fromJson(receiptDocument.path(AuthenticationEvidence.FIELD)), "receipt").
				isEqualTo(evidence);
		}
	}

	/**
	 * Verifies explicit cleanup removes only an owned nested session.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void deletesExplicitOwnedSession() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.fail(nestedSession, "test cleanup");

			manager.deleteSession(nestedSession);

			requireThat(Files.exists(nestedSession.directory()), "sessionFolder").isFalse();
		}
	}

	/**
	 * Verifies that deleting a nested session removes its manifest after everything else in it: a deletion that stops
	 * partway, at an entry of the nested session that cannot be removed, leaves the nested session's manifest, which
	 * names the processes that a later cleanup must check.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void deleteKeepsManifestUntilFolderIsEmpty() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.fail(nestedSession, "test cleanup");
			Path manifest = nestedSession.directory().resolve("control/session.json");
			IOException failure = null;
			try (UndeletableDirectory _ = UndeletableDirectory.after(nestedSession.directory(), "control"))
			{
				manager.deleteSession(nestedSession);
			}
			catch (IOException e)
			{
				failure = e;
			}

			requireThat(failure, "failure").isNotNull();
			requireThat(manifest, "manifest").isRegularFile();
		}
	}

	/**
	 * Verifies explicit cleanup rejects a malformed session manifest even beneath the configured root.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(expectedExceptions = IOException.class)
	public void refusesMalformedSessionManifest() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Files.writeString(nestedSession.directory().resolve("control/session.json"), "{}");

			manager.deleteSession(nestedSession);
		}
	}

	/**
	 * Verifies cleanup rejects a manifest before retaining more than the supported document size.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "Session manifest exceeds the maximum supported size of .* bytes: .*")
	public void refusesOversizedSessionManifest() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			int maximumManifestBytes = NestedSessionManagerSecrets.getNestedSessionManagerAccess().maximumManifestBytes();
			int tooLarge = maximumManifestBytes + 1;
			Path manifest = Files.write(nestedSession.directory().resolve("control/session.json"), new byte[tooLarge]);

			try
			{
				manager.deleteSession(nestedSession);
			}
			catch (IOException failure)
			{
				requireThat(failure.getMessage(), "failureMessage").isEqualTo(
					"Session manifest exceeds the maximum supported size of " + maximumManifestBytes + " bytes: " + manifest);
				requireThat(manifest, "manifest").isRegularFile();
				requireThat(Files.size(manifest), "manifestSize").isEqualTo(tooLarge);
				throw failure;
			}
		}
	}

	/**
	 * Verifies an active nested session cannot be deleted while its owner holds the exclusive lock, even when the process
	 * table no longer reports the recorded owner alive.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "Nested session is already active: .*")
	public void refusesToDeleteLockedSession() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = manager(jvm, root, Clock.systemUTC());
			NestedSession nestedSession = manager.create("harness");
			try (NestedSessionLock lock = manager.acquireLock(nestedSession))
			{
				requireThat(lock.isHeld(), "lockHeld").isTrue();
				manager.deleteSession(nestedSession);
			}
		}
	}

	/**
	 * Verifies, against the operating system's real process table, that a manager created for production finds the
	 * owner of a nested session it just created, the test's own process, alive and refuses to delete the nested session.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "Nested session is still owned by a live process: .*")
	public void readsOwnerLivenessFromProcessTable() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.deleteSession(nestedSession);
		}
	}

	/**
	 * Verifies explicit cleanup refuses an unlocked nested session whose recorded owner is still alive.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "Nested session is still owned by a live process: .*")
	public void refusesDeletionOfSessionWithLiveOwner() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = manager(jvm, root, Clock.systemUTC(),
				new FakeProcessHandle(OWNER_PID, OWNER_START, true));
			NestedSession nestedSession = manager.create("harness");
			recordOwner(nestedSession, OWNER_PID, OWNER_START);

			manager.deleteSession(nestedSession);
		}
	}

	/**
	 * Verifies a successful nested session is marked completed before cleanup starts.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void recordsCompletedStateBeforeCleanup() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.markCompleted(nestedSession);

			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")),
				"manifest").contains("completed");
		}
	}

	/**
	 * Verifies a live nested session records the harness process identity used by stale-session safety checks.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void recordsHarnessProcessIdentity() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.markHarnessStarting(nestedSession);
			manager.recordHarnessProcess(nestedSession, 12_345, "0f1e2d3c4b5a69788796a5b4c3d2e1f0t9000");

			String manifest = Files.readString(nestedSession.directory().resolve("control/session.json"));
			requireThat(manifest, "manifest").contains("\"harness_pid\": 12345").
				contains("\"harness_started_at\": \"0f1e2d3c4b5a69788796a5b4c3d2e1f0t9000\"");
		}
	}

	/**
	 * Verifies retained manifests record reproducible harness-process metadata without command secrets.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void recordsRedactedHarnessProcessMetadata() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			Path artifact = Files.createDirectories(cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-artifact-")).resolve("nested\\new"));
			Path project = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-project-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			String credential = "credential-sentinel-7c41e9d2";
			manager.initialize(nestedSession, artifact, project, "structured_protocol",
				List.of("harness", "--label", "line\r\nbreak", "--api-key", credential));
			manager.markCompleted(nestedSession);

			String manifest = Files.readString(nestedSession.directory().resolve("control/session.json"));
			JsonNode fields = JsonMapper.builder().build().readTree(manifest);
			requireThat(fields.get("artifact_path").asString(), "artifactPath").isEqualTo(artifact.toString());
			requireThat(fields.get("project_path").asString(), "projectPath").isEqualTo(project.toString());
			requireThat(fields.get("transport").asString(), "transport").isEqualTo("structured_protocol");
			requireThat(fields.get("harness_command").asString(), "harnessCommand").
				isEqualTo("harness --label line\r\nbreak --api-key <redacted>");
			requireThat(manifest, "manifest").doesNotContain(credential);
		}
	}

	/**
	 * Verifies harness command streams are retained in the owned diagnostics directory.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void retainsHarnessCommandStreams() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.writeCommandOutput(nestedSession, "marketplace-add", "setup output", "setup error");

			Path artifacts = nestedSession.directory().resolve("artifacts");
			requireThat(Files.readString(artifacts.resolve("marketplace-add.stdout")), "standardOutput").
				isEqualTo("setup output");
			requireThat(Files.readString(artifacts.resolve("marketplace-add.stderr")), "standardError").
				isEqualTo("setup error");
		}
	}

	/**
	 * Verifies harness turn streams are retained in the owned diagnostics directory.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void retainsHarnessTurnStreams() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.writeTurnOutput(nestedSession, 1, new HarnessProcessResult(0, "harness events", "harness error"));

			Path artifacts = nestedSession.directory().resolve("artifacts");
			requireThat(Files.readString(artifacts.resolve("turn-1.events")), "events").isEqualTo("harness events");
			requireThat(Files.readString(artifacts.resolve("turn-1.stderr")), "standardError").isEqualTo("harness error");
		}
	}

	/**
	 * Verifies a retained nested session records whether its harness is starting, waiting, or processing a turn.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void recordsCurrentHarnessPhase() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			String initialManifest = Files.readString(nestedSession.directory().resolve("control/session.json"));
			requireThat(initialManifest, "initialManifest").contains("\"schema_version\": 6");
			requireThat(initialManifest, "initialManifest").contains("\"harness_process_state\": \"absent\"");
			requireThat(initialManifest, "initialManifest").
				contains("\"phase\": \"initializing\"");
			manager.markIdle(nestedSession);
			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "idleManifest").
				contains("\"phase\": \"idle\"");
			manager.markWorking(nestedSession);
			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "workingManifest").
				contains("\"phase\": \"working\"");
		}
	}

	/**
	 * Verifies a harness process cannot be recorded until the manager has persisted the prelaunch state.
	 *
	 * @throws IOException if the session manifest cannot be created
	 */
	@Test(expectedExceptions = IOException.class)
	public void refusesHarnessRecordBeforeStarting() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.recordHarnessProcess(nestedSession, 12_345, OWNER_START);
		}
	}

	/**
	 * Verifies harness events remain inspectable while a turn is still active.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void appendsLiveHarnessTurnEvents() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.appendTurnEvent(nestedSession, 1, "{\"type\":\"progress\"}");

			requireThat(Files.readString(nestedSession.directory().resolve("artifacts/turn-1.events")), "events").
				isEqualTo("{\"type\":\"progress\"}\n");
		}
	}

	/**
	 * Verifies copying excludes source Git metadata and retains uncommitted project files.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void excludesSourceGitMetadata() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Files.writeString(project.resolve("README.md"), "project");
			Files.createDirectories(project.resolve(".git"));
			Files.writeString(project.resolve(".git/config"), "source-only metadata");
			Files.writeString(project.resolve("unrelated.md"), "uncommitted change");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(),
				root.resolve("results"), Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession);

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.readString(copy.resolve("README.md")), "project").isEqualTo("project");
			requireThat(Files.readString(copy.resolve("unrelated.md")), "uncommittedFile").
				isEqualTo("uncommitted change");
			requireThat(Files.exists(copy.resolve(".git")), "sourceGitMetadata").isFalse();
		}
	}

	/**
	 * Verifies that a project copy leaves out the results folder and also a folder of the project that a link below the
	 * results folder leads to, which holds nested sessions.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void copyLeavesOutLinkedSessions() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Files.writeString(project.resolve("README.md"), "project");
			Path results = Files.createDirectories(project.resolve("results"));
			Path stored = Files.createDirectories(project.resolve("stored"));
			Files.createSymbolicLink(results.resolve("claude"), stored);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), results, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("claude");

			manager.copyProject(project, nestedSession);

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.readString(copy.resolve("README.md")), "project").isEqualTo("project");
			requireThat(Files.exists(copy.resolve("stored")), "sessionsCopied").isFalse();
			requireThat(Files.exists(copy.resolve("results")), "resultsCopied").isFalse();
		}
	}

	/**
	 * Verifies that fixture files are copied into the project beside its files, and that a fixture whose path the
	 * project holds already is refused without replacing the project's file.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void workspaceKeepsProjectFiles() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C21
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(
					jvm.temporaryDirectory(),
					"cat-results-"));
				Path project = Files.createDirectories(root.resolve("project/docs"));
				Files.writeString(project.resolve("guide.md"), "project guide");
				Path workspaces = Files.createDirectories(root.resolve("workspaces/docs"));
				Files.writeString(workspaces.resolve("notes.md"), "fixture notes");
				NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(),
					root.resolve("results"), Clock.systemUTC(),
					Yielding.fileReplacer());
				NestedSession nestedSession = manager.create("harness");
				manager.copyProject(root.resolve("project"), nestedSession);

				manager.copyWorkspace(root.resolve("workspaces"), nestedSession);

				Path copy = nestedSession.directory().resolve("project");
				requireThat(Files.readString(copy.resolve("docs/notes.md")), "fixture").isEqualTo("fixture notes");
				requireThat(Files.readString(copy.resolve("docs/guide.md")), "projectFile").isEqualTo("project guide");

				Files.writeString(workspaces.resolve("guide.md"), "fixture guide");
				Files.delete(workspaces.resolve("notes.md"));
				try
				{
					manager.copyWorkspace(root.resolve("workspaces"), nestedSession);
					throw new AssertionError("A fixture replaced a project file");
				}
				catch (IOException e)
				{
					requireThat(e.getMessage(), "message").contains("guide.md");
				}
				requireThat(Files.readString(copy.resolve("docs/guide.md")), "kept").isEqualTo("project guide");
			}
		}
	}

	/**
	 * Verifies that the copies that a session's project holds of files of the project and the workspace are found, also
	 * of a file that is named through a link, and that a file of neither folder, one that the project does not hold and
	 * a whole source folder have none.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void findsCopiesInSessionProject() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = Files.writeString(Files.createDirectories(project.resolve("keys")).resolve("api.key"), "secret");
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Path token = Files.writeString(Files.createDirectories(workspace.resolve("tokens")).resolve("token"), "secret");
			Path outside = Files.writeString(root.resolve("outside.key"), "secret");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);
			manager.copyWorkspace(workspace, nestedSession);
			Path later = Files.writeString(project.resolve("later.key"), "secret");
			Path link = Files.createSymbolicLink(root.resolve("link"), key);

			List<Path> copies = manager.findProjectCopies(nestedSession, List.of(project, workspace, root.resolve("gone")),
				List.of(link, key, token, outside, later, project.resolve("missing"), project));

			Path copy = nestedSession.directory().resolve("project");
			requireThat(copies, "copies").isEqualTo(List.of(copy.resolve("keys/api.key"), copy.resolve("tokens/token")));
		}
	}

	/**
	 * Verifies that removing copies deletes them from the session's project and from the copy that the session's
	 * changes are compared with, also when the copied file no longer exists, as a resumed session's may, while a kept
	 * file stays in both and the files themselves stay.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void removesCopiesFromBothProjects() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path keys = Files.createDirectories(project.resolve("keys"));
			Path login = Files.writeString(keys.resolve("login.json"), "secret");
			Path removed = Files.writeString(keys.resolve("removed.json"), "secret");
			Path kept = Files.writeString(keys.resolve("kept.key"), "secret");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);
			manager.snapshotProject(nestedSession);
			Files.delete(removed);

			manager.removeProjectCopies(nestedSession, List.of(project), List.of(login, removed, kept), List.of(kept));

			for (String folder : List.of("project", "initial-project"))
			{
				Path copy = nestedSession.directory().resolve(folder).resolve("keys");
				requireThat(Files.exists(copy.resolve("login.json")), folder + "Login").isFalse();
				requireThat(Files.exists(copy.resolve("removed.json")), folder + "Removed").isFalse();
				requireThat(copy.resolve("kept.key"), folder + "Kept").isRegularFile();
			}
			requireThat(login, "login").isRegularFile();
		}
	}

	/**
	 * Verifies that removing the copies of a folder, such as one that holds earlier versions of a login file, deletes
	 * every file below it from both copies of the project, also a file that the folder itself no longer holds, as a
	 * resumed session's may not, and deletes each folder that this empties, while a file that the session made in the
	 * folder stays.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void removesCopiesOfFolder() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path backups = Files.createDirectories(project.resolve("backups"));
			Files.writeString(backups.resolve("current.json"), "secret");
			Path older = Files.createDirectories(backups.resolve("older"));
			Path rotated = Files.writeString(older.resolve("rotated.json"), "secret");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);
			manager.snapshotProject(nestedSession);
			Files.delete(rotated);
			Files.delete(older);
			Path made = Files.writeString(nestedSession.directory().resolve("project/backups/made.json"), "made");

			manager.removeProjectCopies(nestedSession, List.of(project), List.of(backups), List.of());

			Path copy = nestedSession.directory().resolve("project/backups");
			requireThat(Files.exists(copy.resolve("current.json")), "currentRemains").isFalse();
			requireThat(Files.exists(copy.resolve("older")), "emptiedFolderRemains").isFalse();
			requireThat(Files.readString(made), "made").isEqualTo("made");
			requireThat(Files.exists(nestedSession.directory().resolve("initial-project/backups")),
				"snapshotFolderRemains").isFalse();
		}
	}

	/**
	 * Verifies that removing copies from a session that has run, as a resume does, keeps a file that the session made
	 * where the removed copy lay.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void keepsFileSessionMade() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path login = Files.writeString(project.resolve("login.json"), "secret");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);
			manager.removeProjectCopies(nestedSession, List.of(project), List.of(login), List.of());
			manager.snapshotProject(nestedSession);
			Path made = Files.writeString(nestedSession.directory().resolve("project/login.json"), "made");

			manager.removeProjectCopies(nestedSession, List.of(project), List.of(login), List.of());

			requireThat(Files.readString(made), "made").isEqualTo("made");
		}
	}

	/**
	 * Verifies that removing copies finds them by the project that the nested session records from its launch, so that a
	 * resume that runs in another folder, as a requested session's does, still removes them.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void removesCopiesOfRecordedProject() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path login = Files.writeString(project.resolve("login.json"), "secret");
			Path elsewhere = Files.createDirectories(root.resolve("elsewhere"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);
			manager.snapshotProject(nestedSession);
			manager.initialize(nestedSession, root.resolve("artifact"), project, "transport", List.of("harness"));

			manager.removeProjectCopies(nestedSession, List.of(elsewhere), List.of(login), List.of());

			requireThat(Files.exists(nestedSession.directory().resolve("project/login.json")), "copyRemains").isFalse();
		}
	}

	/**
	 * Verifies that removing copies follows no link that leads out of the session's project, so a session that replaced a
	 * folder of its project with a link to the user's folder does not get the user's file deleted.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void keepsFileBehindSessionsLink() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path keys = Files.createDirectories(project.resolve("keys"));
			Path login = Files.writeString(keys.resolve("login.json"), "secret");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);
			Path copies = nestedSession.directory().resolve("project/keys");
			Files.delete(copies.resolve("login.json"));
			Files.delete(copies);
			Files.createSymbolicLink(copies, keys);

			manager.removeProjectCopies(nestedSession, List.of(project), List.of(login), List.of());

			requireThat(login, "login").isRegularFile();
		}
	}

	/**
	 * Verifies that a symbolic link among the workspace files is copied as a link with the same target, so that a
	 * draft's link reaches the project file it names, and that a link whose target lies outside the project is refused.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void workspaceKeepsLinksInsideProject() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C21
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(
					jvm.temporaryDirectory(),
					"cat-results-"));
				Path project = Files.createDirectories(root.resolve("project/docs"));
				Files.writeString(project.resolve("handbook.md"), "Ship small, ship often.\n");
				Path linkDirectory = Files.createDirectories(root.resolve("workspaces/draft/workspace/docs"));
				Path target = Path.of("../../../docs/handbook.md");
				Files.createSymbolicLink(linkDirectory.resolve("handbook.md"), target);
				NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(),
					root.resolve("results"), Clock.systemUTC(),
					Yielding.fileReplacer());
				NestedSession nestedSession = manager.create("harness");
				manager.copyProject(root.resolve("project"), nestedSession);

				manager.copyWorkspace(root.resolve("workspaces"), nestedSession);

				Path link = nestedSession.directory().resolve("project/draft/workspace/docs/handbook.md");
				requireThat(Files.isSymbolicLink(link), "isLink").isTrue();
				requireThat(Files.readSymbolicLink(link), "target").isEqualTo(target);
				requireThat(Files.readString(link), "content").isEqualTo("Ship small, ship often.\n");

				Path escaping = Files.createDirectories(root.resolve("escaping/docs"));
				Files.createSymbolicLink(escaping.resolve("secret.md"), Path.of("../../../outside.md"));
				NestedSession other = manager.create("harness");
				manager.copyProject(root.resolve("project"), other);
				try
				{
					manager.copyWorkspace(root.resolve("escaping"), other);
					throw new AssertionError("A link that leaves the project was copied");
				}
				catch (IOException e)
				{
					requireThat(e.getMessage(), "message").contains("secret.md");
				}
			}
		}
	}

	/**
	 * Verifies that the snapshot of a nested session's project holds the copied files and workspace files, and keeps them
	 * as they were when the project changes afterward.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void snapshotKeepsInitialProject() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			Path project = Files.createDirectories(root.resolve("project/docs"));
			Files.writeString(project.resolve("guide.md"), "project guide");
			Path workspaces = Files.createDirectories(root.resolve("workspaces/docs"));
			Files.writeString(workspaces.resolve("notes.md"), "fixture notes");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(),
				root.resolve("results"), Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(root.resolve("project"), nestedSession);
			manager.copyWorkspace(root.resolve("workspaces"), nestedSession);

			manager.snapshotProject(nestedSession);

			Path copy = nestedSession.directory().resolve("project");
			Files.writeString(copy.resolve("docs/guide.md"), "edited guide");
			Files.delete(copy.resolve("docs/notes.md"));
			Path snapshot = nestedSession.directory().resolve("initial-project");
			requireThat(Files.readString(snapshot.resolve("docs/guide.md")), "projectFile").isEqualTo("project guide");
			requireThat(Files.readString(snapshot.resolve("docs/notes.md")), "fixture").isEqualTo("fixture notes");
		}
	}

	/**
	 * Verifies copied project files retain their executable permission on POSIX filesystems.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void retainsExecutableProjectFiles() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			if (!root.getFileSystem().supportedFileAttributeViews().contains("posix"))
				return;
			Path project = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-project-"));
			Path script = project.resolve("build.sh");
			Files.writeString(script, "#!/bin/sh\n");
			Files.setPosixFilePermissions(script, Set.of(OWNER_READ, OWNER_WRITE, OWNER_EXECUTE));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession);

			requireThat(Files.isExecutable(nestedSession.directory().resolve("project/build.sh")), "copiedScript").isTrue();
		}
	}

	/**
	 * Verifies a runner root nested in the source project is excluded from the copied project tree.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void excludesNestedRunnerRootFromProjectCopy() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-project-"));
			Files.writeString(project.resolve("README.md"), "project");
			Path root = project.resolve(".cat/sessions/1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed/temp/nested-sessions");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession);

			Path copiedProject = nestedSession.directory().resolve("project");
			requireThat(Files.readString(copiedProject.resolve("README.md")), "projectContents").isEqualTo("project");
			requireThat(Files.exists(copiedProject.resolve(project.relativize(root))), "nestedRunnerRoot").isFalse();
		}
	}

	/**
	 * Verifies that the project copy leaves out the folders where sessions of the parent keep their state, which are
	 * CAT's session folders and the session folders of Claude Code and Codex, and keeps every other file of the
	 * harnesses' project folders, such as their settings.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void copyProjectSkipsSessionState() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-project-"));
			writeSessionState(project);
			Files.writeString(project.resolve(".claude/settings.json"), "{}");
			Files.writeString(project.resolve(".codex/config.toml"), "model = \"m\"");
			Files.createDirectories(project.resolve("src"));
			Files.writeString(project.resolve("src/Main.java"), "class Main {}");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession);

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.isRegularFile(copy.resolve(".claude/settings.json")), "claudeSettings").isTrue();
			requireThat(Files.isRegularFile(copy.resolve(".codex/config.toml")), "codexConfiguration").isTrue();
			requireThat(Files.isRegularFile(copy.resolve("src/Main.java")), "source").isTrue();
			requireNoSessionState(copy);
		}
	}

	/**
	 * Verifies that the copy of a project that is a subfolder of a Git work tree leaves out the folders where sessions
	 * of the parent keep their state, and by default keeps the files that the Git ignore rules ignore.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void copyNestedProjectKeepsIgnoredFiles() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = nestedProject(cleanup, jvm);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession);

			Path copy = nestedSession.directory().resolve("project");
			requireNoSessionState(copy);
			requireThat(Files.isRegularFile(copy.resolve("build/out.txt")), "ignoredFolderFile").isTrue();
			requireThat(Files.isRegularFile(copy.resolve("debug.log")), "ignoredFile").isTrue();
			requireThat(Files.isRegularFile(copy.resolve("src/Main.java")), "source").isTrue();
		}
	}

	/**
	 * Verifies that a project that is a subfolder of a Git work tree, which has no {@code .git} entry at its root, has
	 * no ignore rules that apply to it, so the copy keeps the files that the work tree would ignore even when the manager
	 * is told to leave out ignored files. It still leaves out the folders where sessions keep their state.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void copyNestedProjectOptionHasNoEffect() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = nestedProject(cleanup, jvm);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			manager.skipGitignored(true);
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession);

			Path copy = nestedSession.directory().resolve("project");
			requireNoSessionState(copy);
			requireThat(Files.isRegularFile(copy.resolve("build/out.txt")), "ignoredFolderFile").isTrue();
			requireThat(Files.isRegularFile(copy.resolve("debug.log")), "ignoredFile").isTrue();
			requireThat(Files.isRegularFile(copy.resolve("src/Main.java")), "source").isTrue();
		}
	}

	/**
	 * Verifies that a project copy keeps the files that the project's Git ignore rules ignore unless the manager is
	 * told to leave them out, because a project's trial may need an ignored fixture.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void copyProjectKeepsIgnoredFilesByDefault() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = ignoringProject(cleanup, jvm);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession);

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.isRegularFile(copy.resolve("build/out.txt")), "ignoredFolderFile").isTrue();
			requireThat(Files.isRegularFile(copy.resolve("debug.log")), "ignoredFile").isTrue();
			requireThat(Files.isRegularFile(copy.resolve(".gitignore")), "gitignore").isTrue();
			requireThat(Files.isRegularFile(copy.resolve("src/Main.java")), "source").isTrue();
		}
	}

	/**
	 * Verifies that a project copy leaves out every file and folder that the project's Git ignore rules ignore when the
	 * manager is told to, and keeps the ignore file itself and the files that are not ignored.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void copyProjectSkipsIgnoredFilesWhenAsked() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = ignoringProject(cleanup, jvm);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			manager.skipGitignored(true);
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession);

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.exists(copy.resolve("build")), "ignoredFolder").isFalse();
			requireThat(Files.exists(copy.resolve("debug.log")), "ignoredFile").isFalse();
			requireThat(Files.isRegularFile(copy.resolve(".gitignore")), "gitignore").isTrue();
			requireThat(Files.isRegularFile(copy.resolve("src/Main.java")), "source").isTrue();
		}
	}

	/**
	 * Verifies that finding a project's ignored files, which the manager does outside the sandbox, runs no program that
	 * the project's Git configuration names, and still leaves the ignored files out of the copy.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void listingIgnoredFilesRunsNoProgram() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path marks = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-marks-"));
			Path project = ignoringProject(cleanup, jvm);
			MarkerPrograms programs = new MarkerPrograms(marks.resolve("ran"));
			programs.nameAsMonitor(project);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			manager.skipGitignored(true);
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession);

			requireThat(programs.ran(), "ran").isEmpty();
			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.exists(copy.resolve("build")), "ignoredFolder").isFalse();
			requireThat(Files.isRegularFile(copy.resolve("src/Main.java")), "source").isTrue();
		}
	}

	/**
	 * Verifies that a manager that is told to leave out ignored files still does so after it returns a copy of itself
	 * for a fixed slot.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void slotManagerKeepsSkippingIgnoredFiles() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = ignoringProject(cleanup, jvm);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			manager.skipGitignored(true);
			NestedSessionManager inSlot = manager.withFixedSlotId("aaaa-bbbb").
				withLaunchArguments(List.of("--read-only-links"));
			NestedSession nestedSession = inSlot.create("harness");

			inSlot.copyProject(project, nestedSession);

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.exists(copy.resolve("build")), "ignoredFolder").isFalse();
			requireThat(Files.isRegularFile(copy.resolve("src/Main.java")), "source").isTrue();
		}
	}

	/**
	 * Verifies that a project without Git metadata at its root has no ignore rules that apply to it, so the copy keeps
	 * everything even when the manager is told to leave out ignored files.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void copyProjectOptionIgnoredOutsideGit() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-project-"));
			writeIgnoringFiles(project);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			manager.skipGitignored(true);
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession);

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.isRegularFile(copy.resolve("build/out.txt")), "ignoredFolderFile").isTrue();
			requireThat(Files.isRegularFile(copy.resolve("debug.log")), "ignoredFile").isTrue();
			requireThat(Files.isRegularFile(copy.resolve(".gitignore")), "gitignore").isTrue();
			requireThat(Files.isRegularFile(copy.resolve("src/Main.java")), "source").isTrue();
		}
	}

	/**
	 * Creates a repository that has a commit with a file and a later commit without it.
	 *
	 * @param repository the empty folder of the repository
	 * @param file       the file's name
	 * @throws IOException if the repository cannot be written
	 */
	private static void writeRemovedFile(Path repository, String file) throws IOException
	{
		new Git(repository).run("init", "--quiet");
		Files.writeString(repository.resolve(file), "removed");
		commit(repository, "add");
		Files.delete(repository.resolve(file));
		commit(repository, "remove");
	}

	/**
	 * Creates a repository in a folder of a project whose {@code .git} file names, by a relative path, a Git folder
	 * elsewhere in the project, and that has a commit with a file and a later commit without it.
	 *
	 * @param project the project
	 * @param name    the folder's name
	 * @param file    the file's name
	 * @throws IOException if the repository cannot be written
	 */
	private static void writeSeparateRepository(Path project, String name, String file) throws IOException
	{
		Path repository = Files.createDirectories(project.resolve(name));
		Path store = Files.createDirectories(project.resolve("stores")).resolve(name);
		new Git(repository).run("init", "--quiet", "--separate-git-dir=" + store);
		Files.writeString(repository.resolve(".git"), "gitdir: ../stores/" + name + "\n");
		Files.writeString(repository.resolve(file), "removed");
		commit(repository, "add");
		Files.delete(repository.resolve(file));
		commit(repository, "remove");
	}

	/**
	 * Commits every file of a repository's working tree.
	 *
	 * @param repository the repository's folder
	 * @param message    the commit message
	 * @throws IOException if the commit fails
	 */
	private static void commit(Path repository, String message) throws IOException
	{
		Git git = new Git(repository);
		git.run("add", "--all", "--force");
		git.run("-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgSign=false", "commit",
			"--quiet", "--allow-empty", "--message", message);
	}

	/**
	 * Creates a session whose copies hold a project, as a runner's start does when its caller names every path that it
	 * denies.
	 *
	 * @param manager     the manager
	 * @param root        the folder of the test's files
	 * @param project     the project
	 * @param workspace   the workspace, or null if the session has none
	 * @param deniedReads the paths that the start denies reading
	 * @return the nested session
	 * @throws IOException if the session cannot be created
	 */
	private static NestedSession copySession(NestedSessionManager manager, Path root, Path project, Path workspace,
		List<Path> deniedReads) throws IOException
	{
		return copySession(manager, root, project, workspace, deniedReads, deniedReads);
	}

	/**
	 * Creates a session whose copies hold a project, as a runner's start does.
	 *
	 * @param manager     the manager
	 * @param root        the folder of the test's files
	 * @param project     the project
	 * @param workspace   the workspace, or null if the session has none
	 * @param deniedReads the paths that the start denies reading
	 * @param namedReads  the paths of {@code deniedReads} that the start's caller names, which excludes those that CAT
	 *                    denies itself
	 * @return the nested session
	 * @throws IOException if the session cannot be created
	 */
	private static NestedSession copySession(NestedSessionManager manager, Path root, Path project, Path workspace,
		List<Path> deniedReads, List<Path> namedReads) throws IOException
	{
		NestedSession nestedSession = manager.create("harness");
		Path copy = nestedSession.directory().resolve("project");
		CopyDenials denials = manager.findCopyDenials(project, workspace, deniedReads, namedReads,
			List.of(), !deniedReads.isEmpty());
		manager.copyProject(project, nestedSession, denials);
		if (workspace != null)
			manager.copyWorkspace(workspace, nestedSession, null, false, denials);
		manager.snapshotProject(nestedSession);
		HarnessProjectRepository.initialize(project, copy, nestedSession.directory(), gitEnvironment(root),
			Yielding.executableFiles(), null, List.of());
		return nestedSession;
	}

	/**
	 * Requires, as a runner's resume does, that the copies of a session do not hold a path that the resume's caller
	 * names as unreadable.
	 *
	 * @param manager       the manager
	 * @param nestedSession the nested session
	 * @param project       the folder that the session's project was copied from
	 * @param denied        the path that the resume denies reading
	 * @throws IOException if the copies hold the path or cannot be read
	 */
	private static void requireNotCopied(NestedSessionManager manager, NestedSession nestedSession, Path project,
		Path denied) throws IOException
	{
		manager.requireDeniedNotCopied(nestedSession, project, null, List.of(denied), List.of(denied), List.of());
	}

	/**
	 * Returns the environment that Git runs with for a session, which names no configuration of the machine.
	 *
	 * @param root the folder of the test's files
	 * @return the environment
	 */
	private static Map<String, String> gitEnvironment(Path root)
	{
		return Map.of("PATH", System.getenv("PATH"), "HOME", root.resolve("home").toString(),
			"GIT_CONFIG_GLOBAL", root.resolve("host.gitconfig").toString(), "GIT_CONFIG_NOSYSTEM", "1");
	}

	/**
	 * Creates a Git work tree whose ignore file ignores a folder and a file that exist beside a source file.
	 *
	 * @param cleanup the cleanup that removes the work tree
	 * @param jvm     the test's JVM scope
	 * @return the work tree
	 * @throws IOException if the work tree cannot be created
	 */
	private static Path ignoringProject(TemporaryDirectories cleanup, TestJvmScope jvm) throws IOException
	{
		Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-project-"));
		GitWorkTrees.create(project);
		writeIgnoringFiles(project);
		return project;
	}

	/**
	 * Creates a Git work tree with a subfolder that holds a project, which has no Git metadata of its own. The project
	 * holds an ignore file, the files that it ignores, a source file and a state file in each folder where sessions keep
	 * their state.
	 *
	 * @param cleanup the cleanup that removes the work tree
	 * @param jvm     the test's JVM scope
	 * @return the project's directory
	 * @throws IOException if the work tree cannot be created
	 */
	private static Path nestedProject(TemporaryDirectories cleanup, TestJvmScope jvm) throws IOException
	{
		Path workTree = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-work-tree-"));
		GitWorkTrees.create(workTree);
		Path project = Files.createDirectory(workTree.resolve("project"));
		writeIgnoringFiles(project);
		writeSessionState(project);
		return project;
	}

	/**
	 * Writes a state file into each folder of a project where sessions keep their state.
	 *
	 * @param project the project directory
	 * @throws IOException if a file cannot be written
	 */
	private static void writeSessionState(Path project) throws IOException
	{
		for (String state : List.of(".cat/sessions/x/file", ".claude/sessions/x/file", ".codex/sessions/x/file"))
		{
			Files.createDirectories(project.resolve(state).getParent());
			Files.writeString(project.resolve(state), "parent session state");
		}
	}

	/**
	 * Requires a project copy to hold none of the folders where sessions keep their state.
	 *
	 * @param copy the project copy
	 */
	private static void requireNoSessionState(Path copy)
	{
		requireThat(Files.exists(copy.resolve(".cat/sessions")), "catSessions").isFalse();
		requireThat(Files.exists(copy.resolve(".claude/sessions")), "claudeSessions").isFalse();
		requireThat(Files.exists(copy.resolve(".codex/sessions")), "codexSessions").isFalse();
	}

	/**
	 * Writes an ignore file that ignores {@code build/} and {@code *.log}, the files they ignore and a source file.
	 *
	 * @param project the project directory
	 * @throws IOException if a file cannot be written
	 */
	private static void writeIgnoringFiles(Path project) throws IOException
	{
		Files.writeString(project.resolve(".gitignore"), "build/\n*.log\n");
		Files.createDirectories(project.resolve("build"));
		Files.writeString(project.resolve("build/out.txt"), "output");
		Files.writeString(project.resolve("debug.log"), "log");
		Files.createDirectories(project.resolve("src"));
		Files.writeString(project.resolve("src/Main.java"), "class Main {}");
	}

	/**
	 * Verifies that a project file that the sandbox has replaced with the null device, and an empty file that nobody may
	 * write, which the sandbox leaves at an absent protected path while a command runs, are left out of the copy, and the
	 * copy still succeeds with the other files, including an empty file that someone may write.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void projectCopySkipsPlaceholders() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = root.resolve("project");
			Files.createDirectories(project.resolve("nested"));
			Files.writeString(project.resolve("README.md"), "project");
			// A sandbox mounts the null device itself over each protected file; a second name of one file stands in for
			// it, since creating a device requires administrator rights.
			Path nullDevice = Files.writeString(root.resolve("null-device"), "");
			Files.createLink(project.resolve(".credentials.json"), nullDevice);
			Files.createLink(project.resolve("nested/token"), nullDevice);
			// Requirement: R-I123
			// Outside the sandbox, the sandbox leaves an empty file that nobody may write at an absent protected path
			Files.writeString(project.resolve("empty.md"), "");
			PortableFiles.setReadOnly(Files.writeString(project.resolve("nested/.mcp.json"), ""));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession, nullDevice);

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.readString(copy.resolve("README.md")), "readme").isEqualTo("project");
			requireThat(Files.exists(copy.resolve(".credentials.json")), "credentials").isFalse();
			requireThat(Files.exists(copy.resolve("nested/token")), "token").isFalse();
			requireThat(Files.isDirectory(copy.resolve("nested")), "nestedDirectory").isTrue();
			requireThat(Files.exists(copy.resolve("empty.md")), "empty").isTrue();
			if (PortableFiles.hasModes(project))
				requireThat(Files.exists(copy.resolve("nested/.mcp.json")), "mcp").isFalse();
		}
	}

	/**
	 * Verifies that a symbolic link to the null device is still refused, not skipped as a placeholder.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void projectCopyRefusesNullDeviceLink() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path nullDevice = Files.writeString(root.resolve("null-device"), "");
			Files.createSymbolicLink(project.resolve("link"), nullDevice);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			try
			{
				manager.copyProject(project, nestedSession, nullDevice);
				throw new AssertionError("The symbolic link was copied");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("symbolic link link").
					contains(nullDevice.toRealPath().toString());
			}
		}
	}

	/**
	 * Verifies that a symbolic link whose target resolves inside the project, through a chain of links too, is copied
	 * as a link with the same relative target that resolves inside the copy, and that a link whose target leaves the
	 * project before it comes back is a link to the same file of the copy, not to the source project's file.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void projectCopyKeepsLinksInsideProject() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Files.writeString(Files.createDirectories(project.resolve("shared")).resolve("guide.md"), "guide");
			Files.createSymbolicLink(Files.createDirectories(project.resolve("docs")).resolve("guide.md"),
				Path.of("../shared/guide.md"));
			Files.createSymbolicLink(project.resolve("alias"), Path.of("shared"));
			Files.createSymbolicLink(project.resolve("chain"), Path.of("alias/guide.md"));
			Files.createSymbolicLink(project.resolve("back"), Path.of("../project/shared/guide.md"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession);

			Path copy = nestedSession.directory().resolve("project").toRealPath();
			for (String name : List.of("docs/guide.md", "alias", "chain"))
			{
				Path link = copy.resolve(name);
				requireThat(Files.readSymbolicLink(link), name).
					isEqualTo(Files.readSymbolicLink(project.resolve(name)));
				requireThat(link.toRealPath().startsWith(copy), name + "ResolvesInsideCopy").isTrue();
			}
			requireThat(Files.readString(copy.resolve("chain")), "chain").isEqualTo("guide");
			requireThat(Files.isSymbolicLink(copy.resolve("back")), "backIsLink").isTrue();
			requireThat(copy.resolve("back").toRealPath(), "backTarget").isEqualTo(copy.resolve("shared/guide.md"));
			requireThat(Files.readString(copy.resolve("back")), "back").isEqualTo("guide");
			requireThat(NestedSessionManager.outsideLinkTargets(copy), "outsideTargets").isEmpty();
		}
	}

	/**
	 * Verifies that a symbolic link whose target lies outside the project stays a link in the project copy, to the real
	 * file or directory that it leads to, and that nothing is copied: the nested session has no record of copies, the
	 * real targets stay unchanged, the links' targets are listed for the harness's sandbox, and the nested session
	 * still deletes.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void projectCopyKeepsOutsideLinks() throws IOException
	{
		// Requirement: R-I63
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path outside = Files.createDirectories(root.resolve("outside/tree"));
			Path notes = Files.writeString(root.resolve("outside/notes.md"), "notes");
			Files.writeString(outside.resolve("a.md"), "a");
			Files.createSymbolicLink(outside.resolve("inner.md"), Path.of("../notes.md"));
			Path project = Files.createDirectories(root.resolve("project"));
			Files.createSymbolicLink(project.resolve("notes.md"), Path.of("../outside/notes.md"));
			Files.createSymbolicLink(Files.createDirectories(project.resolve("docs")).resolve("tree"),
				outside.toAbsolutePath());
			Files.createSymbolicLink(project.resolve("again.md"), Path.of("notes.md"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession);

			Path copy = nestedSession.directory().resolve("project");
			Path notesLink = copy.resolve("notes.md");
			Path treeLink = copy.resolve("docs/tree");
			requireThat(Files.isSymbolicLink(notesLink), "notesIsLink").isTrue();
			requireThat(Files.isSymbolicLink(treeLink), "treeIsLink").isTrue();
			requireThat(Files.readSymbolicLink(notesLink), "notesTarget").isEqualTo(notes.toRealPath());
			requireThat(Files.readSymbolicLink(treeLink), "treeTarget").isEqualTo(outside.toRealPath());
			requireThat(Files.readString(notesLink), "notes").isEqualTo("notes");
			requireThat(Files.readString(treeLink.resolve("a.md")), "a").isEqualTo("a");
			requireThat(Files.readString(treeLink.resolve("inner.md")), "inner").isEqualTo("notes");
			// A link through an outside link reaches the same real file, which the sandbox lists once
			requireThat(copy.resolve("again.md").toRealPath(), "again").isEqualTo(notes.toRealPath());
			requireThat(Files.exists(nestedSession.directory().resolve("link-copies.jsonl")), "record").isFalse();
			requireThat(NestedSessionManager.outsideLinkTargets(copy), "sandboxTargets").
				isEqualTo(List.of(notes.toRealPath(), outside.toRealPath()));

			manager.fail(nestedSession, "test cleanup");
			manager.deleteSession(nestedSession);
			requireThat(Files.exists(nestedSession.directory()), "sessionFolder").isFalse();
			requireThat(Files.readString(notes), "targetAfterDelete").isEqualTo("notes");
			requireThat(Files.readString(outside.resolve("a.md")), "treeAfterDelete").isEqualTo("a");
		}
	}

	/**
	 * Verifies that a link to a directory that holds the results folder is refused, since the nested session would
	 * reach the other nested sessions through it.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void projectCopyRefusesLinkToResults() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Files.createSymbolicLink(project.resolve("everything"), root.toAbsolutePath());
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			try
			{
				manager.copyProject(project, nestedSession);
				throw new AssertionError("The link was copied");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("symbolic link everything ");
			}
		}
	}

	/**
	 * Verifies that a workspace file whose path lies below a link to a directory outside the project is written through
	 * the link to the real directory, as the runner's caller may write it, and that the project keeps the link.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void writesWorkspaceFileBelowOutsideLink() throws IOException
	{
		// Requirement: R-I64
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path outside = Files.createDirectories(root.resolve("outside/tree"));
			Files.writeString(outside.resolve("a.md"), "a");
			Path project = Files.createDirectories(root.resolve("project"));
			Files.createSymbolicLink(project.resolve("tree"), Path.of("../outside/tree"));
			Files.writeString(Files.createDirectories(root.resolve("workspace/tree/deeper")).resolve("added.md"),
				"added");
			Files.writeString(root.resolve("workspace/tree/also.md"), "also");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);
			ParentPolicy caller = new ParentPolicy(true, List.of(outside.toRealPath()), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			manager.copyWorkspace(root.resolve("workspace"), nestedSession, caller, false);

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.isSymbolicLink(copy.resolve("tree")), "treeIsLink").isTrue();
			requireThat(Files.readString(outside.resolve("deeper/added.md")), "added").isEqualTo("added");
			requireThat(Files.readString(outside.resolve("also.md")), "also").isEqualTo("also");
			requireThat(Files.readString(outside.resolve("a.md")), "existing").isEqualTo("a");
			requireThat(Files.readString(copy.resolve("tree/deeper/added.md")), "throughLink").isEqualTo("added");
		}
	}

	/**
	 * Verifies that a caller with a grant to one existing file can update it through an outside directory link.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void updatesFileBelowOutsideLink() throws IOException
	{
		// Requirement: R-I64
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path outside = Files.createDirectories(root.resolve("outside/tree"));
			Path notes = Files.writeString(outside.resolve("notes.md"), "notes");
			Path sibling = Files.writeString(outside.resolve("sibling.md"), "sibling");
			Path project = Files.createDirectories(root.resolve("project"));
			Files.createSymbolicLink(project.resolve("tree"), Path.of("../outside/tree"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Files.writeString(Files.createDirectory(workspace.resolve("tree")).resolve("notes.md"), "updated");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);
			Path copiedLink = nestedSession.directory().resolve("project/tree");
			Path copiedTarget = Files.readSymbolicLink(copiedLink);
			ParentPolicy caller = new ParentPolicy(true, List.of(notes.toRealPath()), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			manager.copyWorkspace(workspace, nestedSession, caller, false);

			requireThat(Files.readSymbolicLink(copiedLink), "copiedLinkTarget").isEqualTo(copiedTarget);
			requireThat(Files.readString(notes), "notes").isEqualTo("updated");
			requireThat(Files.readString(sibling), "sibling").isEqualTo("sibling");
		}
	}

	/**
	 * Verifies that the copies leave out what a denied path inside their source leads to, with the links of the project
	 * that lead to it, that a denied workspace file is not written through a link of the project, and that a denial of a
	 * source folder or of a folder that holds it leaves out nothing.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutDeniedPathsInsideSources() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path outside = Files.createDirectories(root.resolve("outside/tree"));
			Path notes = Files.writeString(outside.resolve("notes.md"), "notes");
			Path project = Files.createDirectories(root.resolve("project"));
			Files.writeString(project.resolve("kept.txt"), "kept");
			Path secret = Files.createDirectory(project.resolve("secret"));
			Files.writeString(secret.resolve("inner.txt"), "secret");
			Files.createSymbolicLink(project.resolve("shortcut"), Path.of("secret/inner.txt"));
			Files.createSymbolicLink(project.resolve("tree"), Path.of("../outside/tree"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Files.writeString(workspace.resolve("added.txt"), "added");
			Path drafts = Files.createDirectory(workspace.resolve("drafts"));
			Files.writeString(drafts.resolve("draft.md"), "draft");
			Path overlaid = Files.writeString(Files.createDirectory(workspace.resolve("tree")).resolve("notes.md"),
				"updated");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			ParentPolicy caller = new ParentPolicy(true, List.of(notes.toRealPath()), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());
			List<Path> deniedReads = List.of(root, project, workspace, secret, drafts, overlaid);

			CopyDenials denials = manager.findCopyDenials(project, workspace, deniedReads, deniedReads, List.of(),
				true);
			manager.copyProject(project, nestedSession, denials);
			manager.copyWorkspace(workspace, nestedSession, caller, false, denials);

			Path copy = nestedSession.directory().resolve("project");
			try (Stream<Path> entries = Files.list(copy))
			{
				requireThat(entries.map(entry -> entry.getFileName().toString()).sorted().toList(), "copiedEntries").
					isEqualTo(List.of("added.txt", "kept.txt", "tree"));
			}
			requireThat(Files.readString(notes), "notes").isEqualTo("notes");
		}
	}

	/**
	 * Verifies that a resume is refused that denies reading a path that the session's copies hold: in the session
	 * project, only in its first copy, or in a repository that the project holds in a folder and whose Git data may
	 * record the path. A resume of a session whose copies hold no Git data is not refused for a path that no copy holds,
	 * for the whole project, for a path outside it, or for the Git folder and the session state that no copy takes from
	 * the project.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesDeniedPathsThatCopiesHold() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			for (String name : List.of("held.txt", "first-copy.txt"))
				Files.writeString(project.resolve(name), name);
			writeRemovedFile(Files.createDirectories(project.resolve("nested")), "removed.txt");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = copySession(manager, root, project, null, List.of());
			Path copy = nestedSession.directory().resolve("project");
			Path firstCopy = nestedSession.directory().resolve("initial-project");
			Files.delete(copy.resolve("first-copy.txt"));
			Path plain = Files.createDirectories(root.resolve("plain"));
			Files.writeString(plain.resolve("held.txt"), "held");
			NestedSession plainSession = copySession(manager, root, plain, null, List.of());
			Path plainState = Files.createDirectories(plainSession.directory().resolve("project/.cat/sessions"));
			Files.writeString(plainState.resolve("own.txt"), "own");

			Map<Path, String> holders = Map.of(project.resolve("held.txt"), copy.resolve("held.txt").toString(),
				project.resolve("first-copy.txt"), firstCopy.resolve("first-copy.txt").toString(),
				project.resolve("nested/removed.txt"), "Git data at " + firstCopy.resolve("nested/.git"));
			for (Map.Entry<Path, String> entry : holders.entrySet())
			{
				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> requireNotCopied(manager, nestedSession, project, entry.getKey()));
				requireThat(refusal.getMessage(), "message").contains(entry.getKey().toString()).
					contains(entry.getValue()).contains("Start a new session");
			}
			for (String uncopied : List.of("plain/missing.txt", "plain", "outside.txt", "plain/.git",
				"plain/.cat/sessions"))
				requireNotCopied(manager, plainSession, plain, root.resolve(uncopied));
		}
	}

	/**
	 * Verifies that a resume is not refused for a path that the session's start left out, also when the session has
	 * since made and committed a file of its own there and the project has moved, and that it is refused for a path that
	 * the start did not leave out.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void acceptsDenialsThatTheStartApplied() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Files.writeString(Files.createDirectories(project.resolve("keys")).resolve("secret.txt"), "secret");
			Files.writeString(project.resolve("kept.txt"), "kept");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = copySession(manager, root, project, null,
				List.of(project.resolve("keys/secret.txt")));
			Path copy = nestedSession.directory().resolve("project");
			Files.writeString(Files.createDirectories(copy.resolve("keys")).resolve("secret.txt"), "the session's own");
			commit(copy, "own");
			requireThat(Files.readString(nestedSession.directory().resolve("control/left-out-project-paths.json")),
				"record").isEqualTo("{\"format_version\":1,\"paths\":[\"keys/secret.txt\"]}");
			Path moved = Files.move(project, root.resolve("moved"));

			requireNotCopied(manager, nestedSession, moved, moved.resolve("keys/secret.txt"));
			expectThrows(SessionRefusedException.class,
				() -> requireNotCopied(manager, nestedSession, moved, moved.resolve("kept.txt")));
		}
	}

	/**
	 * Verifies that a resume of a requested session is refused when a denial names, in the folder that its project is a
	 * copy of, a path that the session's copies hold.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesDenialNamingOriginalFolder() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path original = Files.createDirectories(root.resolve("original"));
			Path project = Files.createDirectories(root.resolve("request-copy"));
			Files.writeString(original.resolve("held.txt"), "held");
			Files.writeString(project.resolve("held.txt"), "held");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer()).withFolderOrigins(Map.of(project, original));
			NestedSession nestedSession = copySession(manager, root, project, null, List.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> requireNotCopied(manager, nestedSession, project, original.resolve("held.txt")));

			requireThat(refusal.getMessage(), "message").contains(original.resolve("held.txt").toString());
		}
	}

	/**
	 * Verifies that a start that denies paths in the project and in the workspace leaves out the Git data of every
	 * repository in a folder of them, also of one whose folder holds no denied path, keeps that folder's files, and that
	 * a resume with the same denials is accepted.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutNestedHistoriesOfDenials() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			writeRemovedFile(Files.createDirectories(project.resolve("lib")), "key.txt");
			Path staged = Files.createDirectories(project.resolve("staged"));
			writeRemovedFile(staged, "other.txt");
			Path stagedKey = Files.writeString(staged.resolve("key.txt"), "staged");
			new Git(staged).run("add", "key.txt");
			Files.delete(stagedKey);
			writeRemovedFile(Files.createDirectories(project.resolve("other")), "key.txt");
			Path clean = Files.createDirectories(project.resolve("clean"));
			writeRemovedFile(clean, "key.txt");
			Files.writeString(clean.resolve("visible.txt"), "visible");
			writeRemovedFile(Files.createDirectories(workspace.resolve("tools")), "key.txt");
			List<Path> denied = List.of(project.resolve("lib/key.txt"), staged.resolve("key.txt"),
				project.resolve("other/absent.txt"), workspace.resolve("tools/key.txt"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, workspace, denied);

			for (String folder : List.of("project", "initial-project"))
			{
				Path copy = nestedSession.directory().resolve(folder);
				for (String removed : List.of("lib/.git", "staged/.git", "other/.git", "clean/.git", "tools/.git"))
					requireThat(Files.exists(copy.resolve(removed)), "exists(" + removed + ")").isFalse();
				requireThat(Files.readString(copy.resolve("clean/visible.txt")), "visible").isEqualTo("visible");
			}
			manager.requireDeniedNotCopied(nestedSession, project, workspace, denied, denied, List.of());
		}
	}

	/**
	 * Verifies that a start that denies a path in the project leaves out every {@code .git} folder, file and link of a
	 * repository in a folder of the project, with the Git folder that it names, also for a repository that holds no
	 * denied path.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutNestedGitEntriesOfDenials() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Files.createDirectories(project.resolve("broken/.git"));
			writeSeparateRepository(project, "linked", "key.txt");
			writeSeparateRepository(project, "unrelated", "key.txt");
			Path aliased = Files.createDirectories(project.resolve("aliased"));
			writeRemovedFile(aliased, "key.txt");
			Path aliasedStore = Files.move(aliased.resolve(".git"), project.resolve("stores/aliased"));
			Files.createSymbolicLink(aliased.resolve(".git"), aliasedStore);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null,
				List.of(project.resolve("broken/key.txt"), project.resolve("linked/key.txt")));

			Path copy = nestedSession.directory().resolve("project");
			for (String removed : List.of("broken/.git", "linked/.git", "stores/linked", "unrelated/.git",
				"stores/unrelated", "aliased/.git", "stores/aliased"))
				requireThat(Files.exists(copy.resolve(removed), NOFOLLOW_LINKS), "exists(" + removed + ")").isFalse();
		}
	}

	/**
	 * Verifies that a start that denies reading a file of a nested repository with no commit leaves out the Git data of
	 * that repository and of one that holds no denied path, which holds the staged files, so that the session's
	 * repository holds those folders' other files one by one and no content of the denied file. The source project is
	 * not modified.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutCommitlessGitDataOfDenials() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			for (String folder : List.of("lib", "safe"))
			{
				Path repository = Files.createDirectories(project.resolve(folder));
				Git git = new Git(repository);
				git.run("init", "--quiet");
				Files.writeString(repository.resolve("key.txt"), "withheld " + folder);
				Files.writeString(repository.resolve("other.txt"), "other " + folder);
				git.run("add", "key.txt");
			}
			Map<Path, String> projectBefore = readTree(project);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null,
				List.of(project.resolve("lib/key.txt")));

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.exists(copy.resolve("lib/.git")), "gitExists").isFalse();
			requireThat(Files.exists(copy.resolve("lib/key.txt")), "keyExists").isFalse();
			Git session = GitWorkTrees.inTestRepository(copy);
			requireThat(session.lines("ls-tree", "-r", "--format=%(objectmode) %(path)", "HEAD"), "entries").
				isEqualTo(List.of("100644 lib/other.txt", "100644 safe/key.txt", "100644 safe/other.txt"));
			requireThat(session.lines("cat-file", "--batch-all-objects", "--batch-check=%(objectname)"), "objects").
				doesNotContain(session.lines("hash-object", "--", project.resolve("lib/key.txt").toString()).getFirst());
			requireThat(readTree(project), "project").isEqualTo(projectBefore);
		}
	}

	/**
	 * Verifies that a start of a requested session leaves out the Git history of a repository in a folder of the project
	 * that holds a path that a denial names in the folder that the project is a copy of.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutNestedHistoryOfOriginalPath() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path original = Files.createDirectories(root.resolve("original"));
			Path project = Files.createDirectories(root.resolve("request-copy"));
			writeRemovedFile(Files.createDirectories(project.resolve("lib")), "key.txt");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer()).withFolderOrigins(Map.of(project, original));

			NestedSession nestedSession = copySession(manager, root, project, null,
				List.of(original.resolve("lib/key.txt")));

			requireThat(Files.exists(nestedSession.directory().resolve("project/lib/.git")), "gitExists").isFalse();
		}
	}

	/**
	 * Returns the places where Git objects hold the content of a file while the only path that a launch denies reading
	 * lies outside the project.
	 *
	 * @return the names of the places
	 */
	@DataProvider
	public Object[][] outsideDenials()
	{
		return new Object[][]{{"history of a nested repository"}, {"linked worktree"}, {"project's .git link"},
			{"submodule's .git file"}, {"submodule's .git link"}};
	}

	/**
	 * Verifies that no file of a session holds the content that Git objects hold, when the only path that the start
	 * denies reading lies outside the project: in the history of a repository in a folder of the project, or in a folder
	 * of the project that holds the objects of an outside Git folder that a {@code .git} file or link names.
	 *
	 * @param way where the objects are
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "outsideDenials")
	public void leavesOutGitDataOfOutsideDenials(String way) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path denied = writeOutsideDenial(root, project, way);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(denied));

			requireNoContent(nestedSession.directory(), WITHHELD_CONTENT);
			manager.requireDeniedNotCopied(nestedSession, project, null, List.of(denied), List.of(denied),
				List.of());
		}
	}

	/**
	 * Creates the Git objects that hold {@link #WITHHELD_CONTENT} and the path outside the project that a launch
	 * denies.
	 *
	 * @param root    the folder of the test's files
	 * @param project the project, which is empty
	 * @param way     where the objects are, one of {@link #outsideDenials}
	 * @return the denied path
	 * @throws IOException if the files cannot be written
	 */
	private static Path writeOutsideDenial(Path root, Path project, String way) throws IOException
	{
		Path store = project.resolve("store");
		switch (way)
		{
			case "history of a nested repository" ->
			{
				Path library = project.resolve("lib");
				writeRepository(library);
				writeWithheldHistory(library);
				return Files.writeString(root.resolve("outside.txt"), WITHHELD_CONTENT);
			}
			case "linked worktree" ->
			{
				Path main = root.resolve("main");
				Path gitFolder = writeRepository(main);
				writeWithheldHistory(main);
				new Git(main).run("worktree", "add", "--quiet", "--detach", project.toString());
				moveObjects(gitFolder, store);
				return gitFolder;
			}
			case "project's .git link", "submodule's .git file", "submodule's .git link" ->
			{
				Path repository = project;
				if (way.startsWith("submodule"))
					repository = Files.createDirectory(project.resolve("sub"));
				Path gitFolder = root.resolve("outside-git");
				new Git(repository).run("init", "--quiet", "--separate-git-dir=" + gitFolder);
				writeWithheldHistory(repository);
				if (way.endsWith("link"))
				{
					Files.delete(repository.resolve(".git"));
					Files.createSymbolicLink(repository.resolve(".git"), gitFolder);
				}
				moveObjects(gitFolder, store);
				return gitFolder;
			}
			default -> throw new AssertionError(way);
		}
	}

	/**
	 * Commits a file that holds {@link #WITHHELD_CONTENT} in a repository and then its removal, so that only the
	 * repository's objects hold the content.
	 *
	 * @param repository the repository's folder
	 * @throws IOException if the repository cannot be written
	 */
	private static void writeWithheldHistory(Path repository) throws IOException
	{
		Path key = Files.writeString(repository.resolve("key.txt"), WITHHELD_CONTENT);
		commit(repository, "add");
		Files.delete(key);
		commit(repository, "remove");
	}

	/**
	 * Moves the objects of a Git folder elsewhere and leaves a link to them in their place.
	 *
	 * @param gitFolder the Git folder
	 * @param store     the folder that receives the objects, which must not exist
	 * @throws IOException if the objects cannot be moved
	 */
	private static void moveObjects(Path gitFolder, Path store) throws IOException
	{
		Path objects = gitFolder.resolve("objects");
		Files.move(objects, store);
		Files.createSymbolicLink(objects, store);
	}

	/**
	 * Verifies that a resume is refused that newly denies a path outside the project when the copies, whose start denied
	 * nothing, hold the history of a repository in a folder, and that a resume of a session whose start denied that path
	 * is accepted, also after the session made a repository of its own.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesOutsideDenialOfCopiesWithHistory() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			writeRemovedFile(Files.createDirectories(project.resolve("lib")), "key.txt");
			Path outside = Files.writeString(root.resolve("outside.txt"), "outside");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession unfiltered = copySession(manager, root, project, null, List.of());
			NestedSession filtered = copySession(manager, root, project, null, List.of(outside));
			writeRemovedFile(Files.createDirectories(filtered.directory().resolve("project/own")), "file.txt");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> requireNotCopied(manager, unfiltered, project, outside));

			requireThat(refusal.getMessage(), "message").contains(outside.toString()).contains("holds Git data at ").
				contains("lib");
			requireNotCopied(manager, filtered, project, outside);
		}
	}

	/**
	 * Verifies that a resume is refused that denies reading a path that the Git data of a repository with a {@code .git}
	 * file may record, or a path in a folder whose {@code .git} folder is empty.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesDenialInUnusualNestedRepository() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Files.createDirectories(project.resolve("broken/.git"));
			writeSeparateRepository(project, "linked", "key.txt");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = copySession(manager, root, project, null, List.of());

			for (String denied : List.of("linked/key.txt", "broken/key.txt"))
			{
				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> requireNotCopied(manager, nestedSession, project, project.resolve(denied)));
				requireThat(refusal.getMessage(), "message").contains("holds Git data at ");
			}
		}
	}

	/**
	 * Verifies that copying a project that denies a path reached through a link to an outside repository leaves that
	 * repository unchanged.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void keepsLinkedOutsideRepository() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path outside = Files.createDirectories(root.resolve("outside"));
			writeRemovedFile(outside, "secret.txt");
			Path project = Files.createDirectories(root.resolve("project"));
			Files.createSymbolicLink(project.resolve("linked"), outside);
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Path secret = Files.writeString(Files.createDirectories(workspace.resolve("linked")).resolve("secret.txt"),
				"workspace");
			Map<Path, String> before = readTree(outside);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			copySession(manager, root, project, workspace, List.of(secret));

			requireThat(readTree(outside), "outside").isEqualTo(before);
		}
	}

	/**
	 * Verifies that no file of a session holds the content of a denied file that was staged and then unstaged in a
	 * repository in a folder of the project.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutUnreachableObjects() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path repository = Files.createDirectories(project.resolve("sub"));
			new Git(repository).run("init", "--quiet");
			Path key = writeUnstagedFile(repository);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(key));

			requireNoContent(nestedSession.directory(), WITHHELD_CONTENT);
		}
	}

	/**
	 * Verifies that the copies hold no Git folder that a {@code .git} file in a folder of the project names, by an
	 * absolute path or by a relative one, when the launch denies a path inside the project.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutGitFoldersThatGitFilesName() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path stores = Files.createDirectories(project.resolve("stores"));
			Path absolute = writeSeparateUnstagedRepository(project.resolve("absolute"), stores.resolve("absolute"),
				stores.resolve("absolute").toString());
			Path relative = writeSeparateUnstagedRepository(project.resolve("relative"), stores.resolve("relative"),
				"../stores/relative");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(absolute, relative));

			Path copy = nestedSession.directory().resolve("project");
			for (String removed : List.of("absolute/.git", "relative/.git", "stores/absolute", "stores/relative"))
				requireThat(Files.exists(copy.resolve(removed)), "exists(" + removed + ")").isFalse();
			requireNoContent(nestedSession.directory(), WITHHELD_CONTENT);
		}
	}

	/**
	 * Verifies that the copies hold no Git folder of a denied folder that is a repository whose Git folder is stored
	 * elsewhere in the project.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutGitFolderOfDeniedRepository() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path denied = Files.createDirectories(project.resolve("private"));
			Path store = Files.createDirectories(project.resolve("stores")).resolve("private");
			new Git(denied).run("init", "--quiet", "--separate-git-dir=" + store);
			Files.writeString(denied.resolve("key.txt"), WITHHELD_CONTENT);
			commit(denied, "add");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(denied));

			requireThat(Files.exists(nestedSession.directory().resolve("project/stores/private")), "storeExists").
				isFalse();
			requireNoContent(nestedSession.directory(), WITHHELD_CONTENT);
		}
	}

	/**
	 * Verifies that the copies hold no bare repository of the project when the launch denies a path inside the project.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutBareRepositories() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path origin = Files.createDirectories(root.resolve("origin"));
			Path project = Files.createDirectories(root.resolve("project"));
			// A Git folder apart from its working tree is a bare repository's folder
			new Git(origin).run("init", "--quiet", "--separate-git-dir=" + project.resolve("mirror.git"));
			Files.writeString(origin.resolve("key.txt"), WITHHELD_CONTENT);
			commit(origin, "add");
			Path notes = Files.writeString(project.resolve("notes.txt"), "notes");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(notes));

			requireThat(Files.exists(nestedSession.directory().resolve("project/mirror.git")), "mirrorExists").isFalse();
			requireNoContent(nestedSession.directory(), WITHHELD_CONTENT);
		}
	}

	/**
	 * Verifies that a denied path that is a link leaves out of the copies both the link and, inside the project, its
	 * target, and that a resume is refused that denies reading a link that the copies hold.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutDeniedLinks() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Files.writeString(project.resolve("real-key"), "inside");
			Path insideLink = Files.createSymbolicLink(project.resolve("key-link"), Path.of("real-key"));
			Path outside = Files.writeString(root.resolve("outside-key"), "outside");
			Path outsideLink = Files.createSymbolicLink(project.resolve("outside-link"), outside);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(insideLink, outsideLink));
			NestedSession holding = copySession(manager, root, project, null, List.of());

			for (String folder : List.of("project", "initial-project"))
			{
				for (String removed : List.of("real-key", "key-link", "outside-link"))
				{
					requireThat(Files.exists(nestedSession.directory().resolve(folder).resolve(removed), NOFOLLOW_LINKS),
						"exists(" + folder + "/" + removed + ")").isFalse();
				}
			}
			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> requireNotCopied(manager, holding, project, outsideLink));
			requireThat(refusal.getMessage(), "message").contains(outsideLink.toString());
		}
	}

	/**
	 * Verifies that a denied file that is replaced by a link after the launch resolved its denials is not copied.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutPathThatBecomesALink() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = Files.writeString(project.resolve("key.txt"), "key");
			Path outside = Files.writeString(root.resolve("outside.txt"), "outside");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			CopyDenials denials = manager.findCopyDenials(project, null, List.of(key), List.of(key), List.of(), true);
			Files.delete(key);
			Files.createSymbolicLink(key, outside);

			manager.copyProject(project, nestedSession, denials);

			requireThat(Files.exists(nestedSession.directory().resolve("project/key.txt"), NOFOLLOW_LINKS),
				"copied").isFalse();
		}
	}

	/**
	 * Verifies that a denial that CAT adds itself and that names only a session state folder of the project, which no
	 * copy takes, leaves the project's Git data as it is.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void keepsGitDataWhenOnlyStateIsDenied() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			writeSeparateRepository(project, "linked", "key.txt");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null,
				List.of(project.resolve(".cat/sessions/old.txt")), List.of());

			requireThat(GitWorkTrees.inTestRepository(nestedSession.directory().resolve("project/linked")).
				lines("log", "--format=%s"),
				"history").isEqualTo(List.of("remove", "add"));
		}
	}

	/**
	 * Verifies that a denial that CAT adds itself and that names only a path in a results folder inside the project,
	 * which no copy takes, leaves the project's Git data as it is.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void keepsGitDataWhenOnlyResultsAreDenied() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			writeSeparateRepository(project, "linked", "key.txt");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), project.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null,
				List.of(project.resolve("results/old.txt")), List.of());

			requireThat(GitWorkTrees.inTestRepository(nestedSession.directory().resolve("project/linked")).
				lines("log", "--format=%s"),
				"history").isEqualTo(List.of("remove", "add"));
		}
	}

	/**
	 * Returns the paths of a project's Git folder that a launch can deny, relative to the project.
	 *
	 * @return the folder, and a path inside it
	 */
	@DataProvider
	public Object[][] gitFolderPaths()
	{
		return new Object[][]{{".git"}, {".git/objects"}};
	}

	/**
	 * Verifies that the copies of a launch that denies nothing but the project's Git folder, or a path inside it, hold
	 * neither a pack of that repository that the project keeps in another folder nor a folder that the repository names
	 * as holding Git objects, and that a resume with the same denial is accepted.
	 *
	 * @param denied the denied path, relative to the project
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "gitFolderPaths")
	public void leavesOutGitDataWhenOnlyGitIsDenied(String denied) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			String pack = "backup/pack-" + writePackedHistory(project, project.resolve("backup"));
			writeFiles(project.resolve("store"), List.of("object.bin"), WITHHELD_CONTENT);
			writeAlternates(project.resolve(".git"), "../../store");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(project.resolve(denied)));

			for (String folder : List.of("project", "initial-project"))
			{
				Path copy = nestedSession.directory().resolve(folder);
				for (String removed : List.of(pack + ".pack", pack + ".idx", "store"))
					requireThat(Files.exists(copy.resolve(removed)), "exists(" + removed + ")").isFalse();
			}
			requireNotCopied(manager, nestedSession, project, project.resolve(denied));
		}
	}

	/**
	 * Verifies that the copies of a launch that denies nothing but the workspace's Git folder hold neither a pack that
	 * the workspace keeps nor a folder that a repository of the workspace names as holding Git objects, and that a resume
	 * with the same denial is accepted.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutGitDataOfDeniedWorkspaceGit() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			String pack = "backup/pack-" + writePackedHistory(root.resolve("donor"), workspace.resolve("backup"));
			writeFiles(workspace.resolve("store"), List.of("object.bin"), WITHHELD_CONTENT);
			writeAlternates(writeRepository(workspace.resolve("lib")), "../../../store");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			List<Path> denied = List.of(workspace.resolve(".git"));

			NestedSession nestedSession = copySession(manager, root, project, workspace, denied);

			for (String folder : List.of("project", "initial-project"))
			{
				Path copy = nestedSession.directory().resolve(folder);
				for (String removed : List.of(pack + ".pack", pack + ".idx", "store"))
					requireThat(Files.exists(copy.resolve(removed)), "exists(" + removed + ")").isFalse();
			}
			manager.requireDeniedNotCopied(nestedSession, project, workspace, denied, denied, List.of());
		}
	}

	/**
	 * Returns login files that a source folder holds as they are written or by their real path, each as the path of the
	 * file and the path that the launch denies, both relative to the folder of the test's files. Where the two differ,
	 * the denied path is a link to the file.
	 *
	 * @return the paths
	 */
	@DataProvider(name = "loginFilesInSources")
	public Object[][] loginFilesInSources()
	{
		return new Object[][]
		{
			{"workspace/keys/login.json", "workspace/keys/login.json"},
			{"outside/login.json", "project/login.json"},
			{"project/keys/login.json", "outside/login.json"}
		};
	}

	/**
	 * Verifies that a start leaves out Git data when CAT alone denies a login file that lies in the workspace, that the
	 * project names by a link, or that a link elsewhere names in the project.
	 *
	 * @param file  the login file, relative to the folder of the test's files
	 * @param named the path that the launch denies, relative to that folder
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "loginFilesInSources")
	public void leavesOutGitDataForLoginInSources(String file, String named) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Files.writeString(project.resolve("kept.txt"), "kept");
			writeRemovedFile(Files.createDirectories(project.resolve("lib")), "removed.txt");
			Path login = writeLogin(root, file, named);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			CopyDenials denials = manager.findCopyDenials(project, workspace, List.of(), List.of(), List.of(login), true);
			manager.copyProject(project, nestedSession, denials);

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.readString(copy.resolve("kept.txt")), "kept").isEqualTo("kept");
			requireThat(Files.exists(copy.resolve("lib/.git")), "gitExists").isFalse();
		}
	}

	/**
	 * Verifies that a resume in which CAT alone denies a login file that lies in the workspace, that the project names by
	 * a link, or that a link elsewhere names in the project, is refused when the session's copies hold Git data.
	 *
	 * @param file  the login file, relative to the folder of the test's files
	 * @param named the path that the resume denies, relative to that folder
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "loginFilesInSources")
	public void refusesGitDataForLoginInSources(String file, String named) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			writeRemovedFile(Files.createDirectories(project.resolve("lib")), "removed.txt");
			Path login = writeLogin(root, file, named);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = copySession(manager, root, project, workspace, List.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> manager.requireDeniedNotCopied(nestedSession, project, workspace, List.of(), List.of(),
					List.of(login)));

			requireThat(refusal.getMessage(), "message").contains(login.toString()).contains("Git data at");
		}
	}

	/**
	 * Writes a login file and, when the launch names it by another path, a link to it at that path.
	 *
	 * @param root  the folder of the test's files
	 * @param file  the login file, relative to {@code root}
	 * @param named the path that the launch denies, relative to {@code root}
	 * @return the path that the launch denies
	 * @throws IOException if the file or link cannot be written
	 */
	private static Path writeLogin(Path root, String file, String named) throws IOException
	{
		Path login = root.resolve(file);
		Files.createDirectories(login.getParent());
		Files.writeString(login, "login");
		Path link = root.resolve(named);
		if (!link.equals(login))
		{
			Files.createDirectories(link.getParent());
			Files.createSymbolicLink(link, login);
		}
		return link;
	}

	/**
	 * Verifies that a resume is refused that newly denies the Git folder of the project or of the workspace, or a path
	 * inside it, when the session's copies hold a pack.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesGitDenialWhenCopiesHoldGitData() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			String pack = "backup/pack-" + writePackedHistory(project, project.resolve("backup"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = copySession(manager, root, project, workspace, List.of());
			Path firstCopy = nestedSession.directory().resolve("initial-project");

			for (Path denied : List.of(project.resolve(".git"), project.resolve(".git/objects"),
				workspace.resolve(".git")))
			{
				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> manager.requireDeniedNotCopied(nestedSession, project, workspace, List.of(denied),
						List.of(denied), List.of()));

				requireThat(refusal.getMessage(), "message").contains(denied.toString()).
					contains("Git data at " + firstCopy.resolve(pack + ".idx"));
			}
		}
	}

	/**
	 * Verifies that a start is refused that denies reading all of the project, of the workspace, of the folder that
	 * either is a copy of, or of a folder that holds them, and not for a path inside them.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesDeniedSourceAndOriginals() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("request/project"));
			Path workspace = Files.createDirectories(root.resolve("request/workspace"));
			Path originalProject = Files.createDirectories(root.resolve("original/project"));
			Path originalWorkspace = Files.createDirectories(root.resolve("original/workspace"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer()).
				withFolderOrigins(Map.of(project, originalProject, workspace, originalWorkspace));

			for (Path folder : List.of(project, workspace, originalProject, originalWorkspace, root.resolve("request"),
				root.resolve("original")))
			{
				SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
					() -> manager.requireSourcesNotDenied(project, workspace, List.of(folder)));
				requireThat(refusal.getMessage(), "message").contains(folder.toString()).contains("all of the folder");
			}
			manager.requireSourcesNotDenied(project, workspace,
				List.of(project.resolve("key.txt"), originalWorkspace.resolve("key.txt"), root.resolve("elsewhere")));
		}
	}

	/**
	 * Verifies that a start whose project lies inside the results folder leaves out what it denies.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutDenialsOfProjectInResults() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("results/outer/project"));
			Path key = Files.writeString(project.resolve("key.txt"), "key");
			Files.writeString(project.resolve("kept.txt"), "kept");
			writeRemovedFile(Files.createDirectories(project.resolve("lib")), "key.txt");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null,
				List.of(key, project.resolve("lib/key.txt")));

			for (String folder : List.of("project", "initial-project"))
			{
				Path copy = nestedSession.directory().resolve(folder);
				requireThat(Files.exists(copy.resolve("key.txt")), "keyExists").isFalse();
				requireThat(Files.exists(copy.resolve("lib/.git")), "gitExists").isFalse();
				requireThat(Files.readString(copy.resolve("kept.txt")), "kept").isEqualTo("kept");
			}
		}
	}

	/**
	 * Verifies that a resume whose project lies inside the results folder is refused that denies reading a path that the
	 * session's copies hold.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesDenialOfProjectInResults() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("results/outer/project"));
			Path key = Files.writeString(project.resolve("key.txt"), "key");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = copySession(manager, root, project, null, List.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> requireNotCopied(manager, nestedSession, project, key));

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("already holds it");
		}
	}

	/**
	 * Verifies that a start leaves out what it denies in a session state folder of the workspace, which the copies take
	 * from the workspace.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutDeniedWorkspaceState() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Path state = Files.createDirectories(workspace.resolve(".cat/sessions/x"));
			Path key = Files.writeString(state.resolve("key.txt"), "key");
			Files.writeString(state.resolve("kept.txt"), "kept");
			writeRemovedFile(Files.createDirectories(workspace.resolve(".cat/sessions/lib")), "key.txt");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, workspace,
				List.of(key, workspace.resolve(".cat/sessions/lib/key.txt")));

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.exists(copy.resolve(".cat/sessions/x/key.txt")), "keyExists").isFalse();
			requireThat(Files.exists(copy.resolve(".cat/sessions/lib/.git")), "gitExists").isFalse();
			requireThat(Files.readString(copy.resolve(".cat/sessions/x/kept.txt")), "kept").isEqualTo("kept");
		}
	}

	/**
	 * Verifies that a resume is refused that denies reading a path that the session's copies hold in a session state
	 * folder that they took from the workspace.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesDeniedWorkspaceState() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Path key = Files.writeString(Files.createDirectories(workspace.resolve(".cat/sessions/x")).resolve("key.txt"),
				"key");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = copySession(manager, root, project, workspace, List.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> manager.requireDeniedNotCopied(nestedSession, project, workspace, List.of(key), List.of(key),
					List.of()));

			requireThat(refusal.getMessage(), "message").contains(key.toString()).contains("already holds it");
		}
	}

	/**
	 * Verifies that a start whose workspace lies inside its project leaves out of the copy of the project what it denies
	 * in a session state folder of the workspace.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutStateOfWorkspaceInProject() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(project.resolve("ws"));
			Path key = Files.writeString(Files.createDirectories(workspace.resolve(".cat/sessions/x")).resolve("key.txt"),
				"key");
			writeRemovedFile(Files.createDirectories(workspace.resolve(".cat/sessions/lib")), "key.txt");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, workspace,
				List.of(key, workspace.resolve(".cat/sessions/lib/key.txt")));

			Path copy = nestedSession.directory().resolve("project");
			for (String removed : List.of("ws/.cat/sessions/x/key.txt", "ws/.cat/sessions/lib/.git",
				".cat/sessions/x/key.txt", ".cat/sessions/lib/.git"))
				requireThat(Files.exists(copy.resolve(removed)), "exists(" + removed + ")").isFalse();
		}
	}

	/**
	 * Returns the ways in which Git data names an object store that the project holds apart from its repository.
	 *
	 * @return the names of the ways
	 */
	@DataProvider
	public Object[][] objectStoreNames()
	{
		return new Object[][]{{"bare repository"}, {".git file"}, {"two alternates"}, {"project's own .git"},
			{"commondir"}, {"quoted alternates line"}, {"linked objects folder"}, {"commondir ending in a space"}};
	}

	/**
	 * Verifies that the copies of a launch that denies a path inside the project hold no folder of Git objects that Git
	 * data names.
	 *
	 * @param way how the store is named
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "objectStoreNames")
	public void leavesOutNamedObjectStores(String way) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = Files.writeString(project.resolve("key.txt"), WITHHELD_CONTENT);
			Path donor = project.resolve("donor");
			Path store = writeRepository(donor).resolve("objects");
			Path donorKey = Files.writeString(donor.resolve("key.txt"), WITHHELD_CONTENT);
			commit(donor, "add");
			Files.delete(donorKey);
			switch (way)
			{
				case "bare repository" ->
				{
					Path mirror = Files.createDirectories(project.resolve("mirror.git"));
					new Git(mirror).run("init", "--bare", "--quiet");
					writeAlternates(mirror, "../../donor/.git/objects");
				}
				case ".git file" ->
				{
					Path repository = Files.createDirectories(project.resolve("linked"));
					// Outside the project, so that only the .git file leads to it
					Path gitFolder = root.resolve("external");
					new Git(repository).run("init", "--quiet", "--separate-git-dir=" + gitFolder);
					Files.writeString(repository.resolve(".git"), "gitdir: " + gitFolder + "\n");
					writeAlternates(gitFolder, store.toString());
				}
				case "two alternates" ->
				{
					writeAlternates(writeRepository(project.resolve("lib")), "../../../middle");
					Files.createDirectories(project.resolve("middle/info"));
					Files.writeString(project.resolve("middle/info/alternates"), "../donor/.git/objects\n");
				}
				case "project's own .git" -> writeAlternates(writeRepository(project), "../../donor/.git/objects");
				case "commondir" ->
				{
					Files.writeString(writeRepository(project.resolve("lib")).resolve("commondir"), "../../common\n");
					Files.createDirectories(project.resolve("common/objects/info"));
					writeAlternates(project.resolve("common"), "../../donor/.git/objects");
				}
				// Git unquotes a line that starts with a quote; \157 is the letter o
				case "quoted alternates line" ->
					writeAlternates(writeRepository(project.resolve("lib")), "\"../../../d\\157nor/.git/objects\"");
				case "linked objects folder" ->
				{
					Path gitFolder = writeRepository(project.resolve("lib"));
					Files.move(gitFolder.resolve("objects"), root.resolve("unused-objects"));
					Files.createSymbolicLink(gitFolder.resolve("objects"), Path.of("../../donor/.git/objects"));
				}
				case "commondir ending in a space" ->
				{
					Path gitFolder = writeRepository(project.resolve("lib"));
					Path common;
					try
					{
						common = project.resolve("common ");
					}
					catch (InvalidPathException e)
					{
						throw new SkipException("This file system allows no name that ends in a space", e);
					}
					Files.writeString(gitFolder.resolve("commondir"), "../../common \n");
					Files.createDirectories(common.resolve("objects/info"));
					writeAlternates(common, "../../donor/.git/objects");
				}
				default -> throw new AssertionError(way);
			}
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(key));

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.exists(copy.resolve(project.relativize(store))), "storeExists").isFalse();
			requireNoContent(nestedSession.directory(), WITHHELD_CONTENT);
		}
	}

	/**
	 * Verifies that a start that denies a path inside the project is refused when a list of object stores is too large
	 * to read.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesOversizedAlternates() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = Files.writeString(project.resolve("key.txt"), "key");
			Path gitFolder = writeRepository(project.resolve("lib"));
			writeAlternates(gitFolder, "#".repeat(1_048_576));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> copySession(manager, root, project, null, List.of(key)));

			requireThat(refusal.getMessage(), "message").
				contains(gitFolder.resolve("objects").resolve("info").resolve("alternates").toString());
		}
	}

	/**
	 * Verifies that a resume is refused that denies reading a path when the session's copies hold an object store that
	 * the project's own Git data names.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesDenialThatAStoreMayHold() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path store = writeObjectStore(root.resolve("donor"), project.resolve("store"), List.of());
			writeAlternates(writeRepository(project), "../../store");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = copySession(manager, root, project, null, List.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> requireNotCopied(manager, nestedSession, project, project.resolve("key.txt")));

			requireThat(refusal.getMessage(), "message").contains(project.resolve("key.txt").toString()).
				contains(project.relativize(store).toString());
		}
	}

	/**
	 * Returns the folders of Git objects of a project that no Git data which CAT reads names.
	 *
	 * @return the names of the cases
	 */
	@DataProvider
	public Object[][] unnamedObjectStores()
	{
		return new Object[][]{{"nothing names it"}, {"alternates of a project's submodule"}, {"enclosing repository"},
			{"never-copied repository"}, {"linked pack folder"}};
	}

	/**
	 * Verifies that the copies of a launch that denies a path inside the project hold no folder of Git objects, also
	 * when no Git data that CAT reads names it.
	 *
	 * @param way what names the folder
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "unnamedObjectStores")
	public void leavesOutUnnamedObjectStores(String way) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path outer = Files.createDirectories(root.resolve("outer"));
			Path project = Files.createDirectories(outer.resolve("project"));
			Path key = Files.writeString(project.resolve("key.txt"), WITHHELD_CONTENT);
			Path store = writeObjectStore(root.resolve("donor"), project.resolve("store"), List.of());
			switch (way)
			{
				case "nothing names it" ->
				{
					// The store is all that the case needs
				}
				case "alternates of a project's submodule" ->
				{
					Path gitFolder = writeRepository(project).resolve("modules/sub");
					Files.createDirectories(gitFolder.resolve("objects/info"));
					writeAlternates(gitFolder, store.toString());
				}
				case "enclosing repository" -> writeAlternates(writeRepository(outer), store.toString());
				case "never-copied repository" ->
					writeAlternates(writeRepository(project.resolve(".cat/sessions/earlier")), store.toString());
				case "linked pack folder" ->
				{
					Path packed = writeObjectStore(root.resolve("packed-donor"), project.resolve("linked-store"),
						List.of("repack", "-a", "-d", "--quiet"));
					Files.move(packed.resolve("pack"), project.resolve("packs"));
					Files.createSymbolicLink(packed.resolve("pack"), Path.of("../packs"));
				}
				default -> throw new AssertionError(way);
			}
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(key));

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.exists(copy.resolve("store/pack")), "storeObjectsExist").isFalse();
			requireThat(Files.exists(copy.resolve("packs")), "linkedPacksExist").isFalse();
			requireNoContent(nestedSession.directory(), WITHHELD_CONTENT);
		}
	}

	/**
	 * Returns the Git commands that pack the objects of a repository.
	 *
	 * @return the commands, each as the arguments of the runs of Git
	 */
	@DataProvider
	public Object[][] packingCommands()
	{
		List<String> maintenance = List.of("maintenance", "run", "--task=loose-objects");
		return new Object[][]{
			{List.of(List.of("repack", "-a", "-d", "--quiet"))},
			// The first run packs the loose objects, and the second removes them
			{List.of(maintenance, maintenance)}};
	}

	/**
	 * Verifies that the copies of a launch that denies a path inside the project hold no folder whose Git objects are
	 * all packed, whether Git's repacking or its maintenance packed them.
	 *
	 * @param commands the Git commands that pack the objects
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "packingCommands")
	public void leavesOutPackedObjectStores(List<List<String>> commands) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = Files.writeString(project.resolve("key.txt"), WITHHELD_CONTENT);
			Path donor = root.resolve("donor");
			Path gitFolder = writeRepository(donor);
			Files.writeString(donor.resolve("key.txt"), WITHHELD_CONTENT);
			commit(donor, "add");
			for (List<String> command : commands)
				GitWorkTrees.inTestRepository(donor).run(command.toArray(String[]::new));
			Path store = Files.move(gitFolder.resolve("objects"), project.resolve("store"));
			requireThat(readTree(store).keySet().stream().filter(path -> path.toString().endsWith(".pack")).count(),
				"packs").isEqualTo(1L);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(key));

			requireThat(Files.exists(nestedSession.directory().resolve("project/store")), "storeExists").isFalse();
		}
	}

	/**
	 * Verifies that the copies of a launch that denies a path inside the project hold no file whose name is that of a
	 * file of Git objects, in a folder of the project or of the workspace that does not show by its own name that it
	 * holds objects, and that they keep a file whose name differs from such a name.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutPackFilesInOtherFolders() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Path key = Files.writeString(project.resolve("key.txt"), "key");
			String sha1 = "0123456789abcdef0123456789abcdef01234567";
			String sha256 = "0123456789abcdef".repeat(4);
			// Names that end as Git ends the names of a pack and its index, after any start: in a pack's SHA-1 or SHA-256
			// ID and the extension, which a file system that ignores case matches in either case
			List<String> packNames = List.of("pack-" + sha1 + ".pack", "pack-" + sha1 + ".idx", "pack-" + sha256 + ".pack",
				"pack-" + sha256 + ".idx", "loose-" + sha1 + ".pack", "loose-" + sha1 + ".idx", "loose-" + sha256 + ".pack",
				"loose-" + sha256 + ".idx", "PACK-ABCDEF0123456789ABCDEF0123456789ABCDEF01.PACK", "old-pack-" + sha1 + ".pack",
				"snapshot-" + sha256 + ".idx");
			// Git's names for a temporary loose object, and for a loose object inside the folder that its ID's first two
			// digits name
			List<String> looseNames = List.of("tmp_obj_Ab12Cd", "TMP_OBJ_Ef34Gh", sha1.substring(2),
				sha256.substring(2).toUpperCase(Locale.ROOT));
			// Each differs from such a name in the number of its digits or characters, a character that is no digit, or
			// its end
			List<String> otherNames = List.of("pack-" + sha1.substring(1) + ".pack", "pack-" + sha1 + "0.pack",
				"pack-" + sha256.substring(1) + ".idx", "pack-g" + sha1.substring(1) + ".pack", "pack-" + sha1 + ".rev",
				"pack-" + sha1 + ".pack.txt", "loose-" + sha1.substring(1) + ".pack", sha1, sha1.substring(1),
				sha1.substring(3), sha256.substring(1), sha256.substring(3), "g" + sha1.substring(3),
				sha1.substring(2) + ".txt", "tmp_obj_Ab12C", "tmp_obj_Ab12Cde");
			List<String> leftOutNames = Stream.concat(packNames.stream(), looseNames.stream()).toList();
			writeFiles(project.resolve("backup"), leftOutNames, WITHHELD_CONTENT);
			writeFiles(workspace.resolve("archive"), leftOutNames, WITHHELD_CONTENT);
			writeFiles(project.resolve("backup"), otherNames, "kept");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, workspace, List.of(key));

			for (String folder : List.of("project", "initial-project"))
			{
				Path copy = nestedSession.directory().resolve(folder);
				for (String name : leftOutNames)
				{
					for (String held : List.of("backup/" + name, "archive/" + name))
						requireThat(Files.exists(copy.resolve(held)), "exists(" + folder + "/" + held + ")").isFalse();
				}
				for (String name : otherNames)
				{
					requireThat(Files.readString(copy.resolve("backup").resolve(name)), "content(" + name + ")").
						isEqualTo("kept");
				}
			}
			requireNoContent(nestedSession.directory(), WITHHELD_CONTENT);
		}
	}

	/**
	 * Verifies that the copies of a launch that denies a path inside the project hold no pack that
	 * {@code git pack-objects} wrote under a start of its name of the user's choice, neither under that name, nor
	 * renamed, nor through a link to it.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutRenamedPacksOfDenials() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Path key = Files.writeString(project.resolve("key.txt"), WITHHELD_CONTENT);
			Path donor = root.resolve("donor");
			writeRepository(donor);
			Files.writeString(donor.resolve("key.txt"), WITHHELD_CONTENT);
			commit(donor, "add");
			Path backup = Files.createDirectories(project.resolve("backup"));
			String id = packObjects(donor, backup.resolve("snapshot"));
			Path pack = backup.resolve("snapshot-" + id + ".pack");
			Path data = Files.createDirectories(project.resolve("data"));
			Files.copy(pack, data.resolve("archive.bin"));
			Files.copy(pack, workspace.resolve("upload"));
			Files.createSymbolicLink(data.resolve("latest.bin"), Files.copy(pack, root.resolve("outside.bin")));
			List<String> leftOut = List.of("backup/snapshot-" + id + ".pack", "backup/snapshot-" + id + ".idx",
				"data/archive.bin", "data/latest.bin", "upload");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, workspace, List.of(key));

			for (String folder : List.of("project", "initial-project"))
			{
				for (String held : leftOut)
				{
					requireThat(Files.exists(nestedSession.directory().resolve(folder).resolve(held), NOFOLLOW_LINKS),
						"exists(" + folder + "/" + held + ")").isFalse();
				}
			}
		}
	}

	/**
	 * Verifies that the copies of a launch that denies a path inside the project hold no file that starts with the header
	 * of a Git pack of version 2 or 3, whatever its name, and that they keep a file that starts otherwise.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutFilesWithAPackHeader() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = Files.writeString(project.resolve("key.txt"), "key");
			// The signature "PACK" and a version that Git reads, as a 4-byte big-endian number
			List<String> packHeaders = List.of("PACK\0\0\0\2", "PACK\0\0\0\3");
			// Each differs from a pack's header in its version, the version's byte order, the case of its signature or
			// its length
			List<String> otherStarts = List.of("PACK\0\0\0\1", "PACK\0\0\0\4", "PACK\2\0\0\0", "pack\0\0\0\2",
				"PACK\0\0\0", "PACK");
			Path data = Files.createDirectories(project.resolve("data"));
			for (int i = 0; i < packHeaders.size(); ++i)
				Files.writeString(data.resolve("withheld-" + i), packHeaders.get(i) + WITHHELD_CONTENT);
			for (int i = 0; i < otherStarts.size(); ++i)
				Files.writeString(data.resolve("kept-" + i), otherStarts.get(i));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(key));

			for (String folder : List.of("project", "initial-project"))
			{
				Path copy = nestedSession.directory().resolve(folder).resolve("data");
				for (int i = 0; i < packHeaders.size(); ++i)
				{
					requireThat(Files.exists(copy.resolve("withheld-" + i)), "exists(" + folder + "/withheld-" + i + ")").
						isFalse();
				}
				for (int i = 0; i < otherStarts.size(); ++i)
				{
					requireThat(Files.readString(copy.resolve("kept-" + i)), "content(kept-" + i + ")").
						isEqualTo(otherStarts.get(i));
				}
			}
			requireNoContent(nestedSession.directory(), WITHHELD_CONTENT);
		}
	}

	/**
	 * Verifies that a start that denies a path inside the project succeeds though CAT cannot read the denied file or the
	 * file that a link leads to, and copies that link and not the denied file.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void startsDespiteUnreadableFiles() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			if (!root.getFileSystem().supportedFileAttributeViews().contains("posix"))
				throw new SkipException("This file system cannot withdraw the permission to read a file");
			Path target = Files.writeString(root.resolve("unreadable"), "unreadable");
			Files.setPosixFilePermissions(target, Set.of());
			requireThat(Files.getPosixFilePermissions(target), "permissions").isEmpty();
			if (Files.isReadable(target))
				throw new SkipException("This process reads a file that grants no permission, as root does");
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = Files.writeString(project.resolve("key.txt"), "key");
			Files.createSymbolicLink(project.resolve("link"), target);
			Files.setPosixFilePermissions(key, Set.of());
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(key));

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.isSymbolicLink(copy.resolve("link")), "isLink").isTrue();
			requireThat(Files.exists(copy.resolve("key.txt")), "exists(key.txt)").isFalse();
		}
	}

	/**
	 * Verifies that the copies of a launch that denies no read keep the files that are named, or start, as Git's files of
	 * objects do.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void keepsPackFilesWithoutDenial() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			List<String> names = List.of("pack-" + "a".repeat(40) + ".pack", "pack-" + "a".repeat(64) + ".idx",
				"old-pack-" + "a".repeat(40) + ".pack", "tmp_obj_Ab12Cd", "a".repeat(38), "a".repeat(62), "renamed.bin");
			// Every file starts with the header of a pack of version 2
			String content = "PACK\0\0\0\2packed";
			writeFiles(project.resolve("backup"), names, content);
			writeFiles(project.resolve("versions"), List.of("version-3"), "PACK\0\0\0\3packed");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of());

			for (String folder : List.of("project", "initial-project"))
			{
				for (String name : names)
				{
					Path held = nestedSession.directory().resolve(folder).resolve("backup").resolve(name);
					requireThat(Files.readString(held), "content(" + held + ")").isEqualTo(content);
				}
				Path held = nestedSession.directory().resolve(folder).resolve("versions/version-3");
				requireThat(Files.readString(held), "content(" + held + ")").isEqualTo("PACK\0\0\0\3packed");
			}
		}
	}

	/**
	 * Verifies that the copies of a launch that denies a path inside the project hold neither a link that is named as Git
	 * names the files of a pack nor the file that it leads to.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutTargetOfPackFileLink() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = Files.writeString(project.resolve("key.txt"), "key");
			Files.writeString(project.resolve("data.bin"), WITHHELD_CONTENT);
			String link = "backup/pack-" + "a".repeat(40) + ".pack";
			Files.createDirectories(project.resolve("backup"));
			Files.createSymbolicLink(project.resolve(link), Path.of("../data.bin"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(key));

			for (String folder : List.of("project", "initial-project"))
			{
				Path copy = nestedSession.directory().resolve(folder);
				requireThat(Files.exists(copy.resolve(link), NOFOLLOW_LINKS), "linkExists(" + folder + ")").isFalse();
				requireThat(Files.exists(copy.resolve("data.bin")), "targetExists(" + folder + ")").isFalse();
			}
			requireNoContent(nestedSession.directory(), WITHHELD_CONTENT);
		}
	}

	/**
	 * Verifies that a resume is refused that denies reading a path when the session's copies hold a file that is named as
	 * Git names the files of a pack, in a folder that is not named {@code pack}.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesDenialThatAPackFileMayHold() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			String name = "pack-" + "a".repeat(40) + ".pack";
			writeFiles(project.resolve("backup"), List.of(name), "packed");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = copySession(manager, root, project, null, List.of());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> requireNotCopied(manager, nestedSession, project, project.resolve("key.txt")));

			requireThat(refusal.getMessage(), "message").contains(project.resolve("key.txt").toString()).
				contains("holds Git data at ").contains(name);
		}
	}

	/**
	 * Writes files of the same content in a folder.
	 *
	 * @param folder  the folder, which is created if it is missing
	 * @param names   the names of the files
	 * @param content the content of each file
	 * @throws IOException if the files cannot be written
	 */
	private static void writeFiles(Path folder, List<String> names, String content) throws IOException
	{
		Files.createDirectories(folder);
		for (String name : names)
			Files.writeString(folder.resolve(name), content);
	}

	/**
	 * Verifies that the copies of a launch that denies a path inside the project hold no Git object of a workspace that
	 * is a folder of Git objects itself.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutObjectsOfWorkspaceThatIsAStore() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = Files.writeString(project.resolve("key.txt"), WITHHELD_CONTENT);
			Path workspace = writeObjectStore(root.resolve("donor"), root.resolve("workspace"), List.of());
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, workspace, List.of(key));

			requireNoContent(nestedSession.directory(), WITHHELD_CONTENT);
		}
	}

	/**
	 * Verifies that the copies of a launch that denies a path inside the project hold no folder of Git objects of a
	 * nested repository to which a junction leads another repository.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void leavesOutObjectStoreThatAJunctionNames() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path key = Files.writeString(project.resolve("key.txt"), WITHHELD_CONTENT);
			Path donor = project.resolve("donor");
			Path store = writeRepository(donor).resolve("objects");
			Path donorKey = Files.writeString(donor.resolve("key.txt"), WITHHELD_CONTENT);
			commit(donor, "add");
			Files.delete(donorKey);
			Path objects = writeRepository(project.resolve("lib")).resolve("objects");
			TemporaryDirectories.deleteRecursively(objects);
			WindowsJunctions.create(objects, store);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			NestedSession nestedSession = copySession(manager, root, project, null, List.of(key));

			requireThat(Files.exists(nestedSession.directory().resolve("project/donor/.git/objects")), "storeExists").
				isFalse();
			requireNoContent(nestedSession.directory(), WITHHELD_CONTENT);
		}
	}

	/**
	 * Returns the folders that are copied and the places of a denied path relative to them.
	 *
	 * @return each folder's name with each place
	 */
	@DataProvider
	public Object[][] junctionPlaces()
	{
		return new Object[][]{{"project", "inside the project"}, {"project", "outside the sources"},
			{"workspace", "inside the project"}, {"workspace", "outside the sources"}};
	}

	/**
	 * Verifies that a start that denies reading a path is refused when a folder that it copies holds a junction.
	 *
	 * @param folder the copied folder that holds the junction
	 * @param place  where the denied path lies
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "junctionPlaces")
	public void refusesJunctionWhileReadingIsDenied(String folder, String place) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Path outside = Files.createDirectories(root.resolve("outside"));
			Path outsideKey = Files.writeString(outside.resolve("key.txt"), WITHHELD_CONTENT);
			Path junction = root.resolve(folder).resolve("linked");
			WindowsJunctions.create(junction, outside);
			Path denied = switch (place)
			{
				case "inside the project" -> Files.writeString(project.resolve("key.txt"), "key");
				case "outside the sources" -> outsideKey;
				default -> throw new AssertionError(place);
			};
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> copySession(manager, root, project, workspace, List.of(denied)));

			requireThat(refusal.getMessage(), "message").contains(junction.toString());
		}
	}

	/**
	 * Returns the folders that a session copies.
	 *
	 * @return each folder's name
	 */
	@DataProvider
	public Object[][] copiedFolders()
	{
		return new Object[][]{{"project"}, {"workspace"}};
	}

	/**
	 * Verifies that a start that denies reading a path is refused when a folder that it copies holds a junction whose
	 * target is missing.
	 *
	 * @param folder the copied folder that holds the junction
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "copiedFolders")
	public void refusesBrokenJunctionWhileReadingDenied(String folder) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Path denied = Files.writeString(project.resolve("key.txt"), "key");
			Path target = Files.createDirectories(root.resolve("target"));
			Path junction = root.resolve(folder).resolve("linked");
			WindowsJunctions.create(junction, target);
			Files.delete(target);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> copySession(manager, root, project, workspace, List.of(denied)));

			requireThat(refusal.getMessage(), "message").contains(junction.toString()).contains("it is a junction");
		}
	}

	/**
	 * Verifies that a resume is refused that denies reading a path when the session's copies hold a folder of Git objects
	 * whose source folder no longer exists.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesResumeWhenSourceOfStoreIsGone() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path project = Files.createDirectories(root.resolve("project"));
			writeObjectStore(root.resolve("donor"), project.resolve("store"), List.of());
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = copySession(manager, root, project, null, List.of());
			TemporaryDirectories.deleteRecursively(project);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> requireNotCopied(manager, nestedSession, project, project.resolve("key.txt")));

			requireThat(refusal.getMessage(), "message").contains(project.resolve("key.txt").toString()).
				contains("holds Git data at ").contains("store");
		}
	}

	/**
	 * Creates a folder of Git objects that is no repository and holds a file of the withheld content.
	 *
	 * @param donor   the folder of a repository that is created to write the objects
	 * @param store   the folder of objects, which must not exist
	 * @param packing the arguments of a Git command that packs the objects, or none to keep them loose
	 * @return {@code store}
	 * @throws IOException if the objects cannot be written
	 */
	private static Path writeObjectStore(Path donor, Path store, List<String> packing) throws IOException
	{
		Path gitFolder = writeRepository(donor);
		Files.writeString(donor.resolve("key.txt"), WITHHELD_CONTENT);
		commit(donor, "add");
		if (!packing.isEmpty())
			GitWorkTrees.inTestRepository(donor).run(packing.toArray(String[]::new));
		return Files.move(gitFolder.resolve("objects"), store);
	}

	/**
	 * Creates a repository.
	 *
	 * @param repository the repository's folder, which is created if it is missing
	 * @return the repository's {@code .git} folder
	 * @throws IOException if the repository cannot be written
	 */
	private static Path writeRepository(Path repository) throws IOException
	{
		Files.createDirectories(repository);
		new Git(repository).run("init", "--quiet");
		return repository.resolve(".git");
	}

	/**
	 * Writes a pack of every object that a repository's references reach, and its index, with
	 * {@code git pack-objects}.
	 *
	 * @param repository the repository's folder
	 * @param prefix     the path that the names of the pack and its index start with, before a hyphen and the pack's ID
	 * @return the pack's ID
	 * @throws IOException if Git fails
	 */
	private static String packObjects(Path repository, Path prefix) throws IOException
	{
		Git git = Git.inCatRepository(repository, Map.of("GIT_CONFIG_NOSYSTEM", "1"), builder ->
		{
			Process process = builder.start();
			// pack-objects reads revisions from its standard input until that input ends
			process.getOutputStream().close();
			return process;
		});
		return git.lines("pack-objects", "--quiet", "--all", prefix.toString()).getFirst();
	}

	/**
	 * Commits a file that holds {@link #WITHHELD_CONTENT} in a repository, deletes the file, and writes a pack of the
	 * repository's history and its index into a folder.
	 *
	 * @param repository the repository's folder, in which a repository is created if it holds none
	 * @param folder     the folder that receives the pack
	 * @return the pack's ID
	 * @throws IOException if the repository or the pack cannot be written
	 */
	private static String writePackedHistory(Path repository, Path folder) throws IOException
	{
		writeRepository(repository);
		Path key = Files.writeString(repository.resolve("key.txt"), WITHHELD_CONTENT);
		commit(repository, "add");
		Files.delete(key);
		Files.createDirectories(folder);
		return packObjects(repository, folder.resolve("pack"));
	}

	/**
	 * Writes the list of object stores that a Git folder reads besides its own.
	 *
	 * @param gitFolder the Git folder
	 * @param line      the line that names a store
	 * @throws IOException if the list cannot be written
	 */
	private static void writeAlternates(Path gitFolder, String line) throws IOException
	{
		Files.writeString(gitFolder.resolve("objects/info/alternates"), line + "\n");
	}

	/**
	 * Commits a file in a repository, then stages and unstages a second file, whose object no commit and no index names.
	 *
	 * @param repository the repository's folder
	 * @return the second file
	 * @throws IOException if the repository cannot be written
	 */
	private static Path writeUnstagedFile(Path repository) throws IOException
	{
		Files.writeString(repository.resolve("kept.txt"), "kept");
		commit(repository, "add");
		Path file = Files.writeString(repository.resolve("key.txt"), WITHHELD_CONTENT);
		new Git(repository).run("add", "key.txt");
		new Git(repository).run("reset", "--quiet", "--", "key.txt");
		return file;
	}

	/**
	 * Creates a repository whose {@code .git} file names a Git folder elsewhere and that holds a file that was staged
	 * and unstaged.
	 *
	 * @param repository the repository's folder, which is created
	 * @param store      the Git folder
	 * @param pointer    the path by which the {@code .git} file names the Git folder
	 * @return the staged and unstaged file
	 * @throws IOException if the repository cannot be written
	 */
	private static Path writeSeparateUnstagedRepository(Path repository, Path store, String pointer) throws IOException
	{
		Files.createDirectories(repository);
		new Git(repository).run("init", "--quiet", "--separate-git-dir=" + store);
		Files.writeString(repository.resolve(".git"), "gitdir: " + pointer + "\n");
		return writeUnstagedFile(repository);
	}

	/**
	 * Reads the entries below a folder.
	 *
	 * @param folder the folder
	 * @return the content of each file, and an empty text for each other entry, by its path relative to the folder
	 * @throws IOException if the folder cannot be read
	 */
	private static Map<Path, String> readTree(Path folder) throws IOException
	{
		Map<Path, String> entries = new HashMap<>();
		try (Stream<Path> walked = Files.walk(folder))
		{
			for (Path entry : walked.toList())
			{
				String content = "";
				if (Files.isRegularFile(entry, NOFOLLOW_LINKS))
					content = new String(Files.readAllBytes(entry), ISO_8859_1);
				entries.put(folder.relativize(entry), content);
			}
		}
		return entries;
	}

	/**
	 * Requires that no file below a folder holds a text, as it is or compressed as Git stores an object.
	 *
	 * @param folder the folder
	 * @param text   the text
	 * @throws IOException if a file cannot be read
	 */
	private static void requireNoContent(Path folder, String text) throws IOException
	{
		for (Map.Entry<Path, String> entry : readTree(folder).entrySet())
		{
			requireThat(entry.getValue(), "content").withContext(entry.getKey(), "file").doesNotContain(text);
			byte[] bytes = entry.getValue().getBytes(ISO_8859_1);
			try (InputStream inflated = new InflaterInputStream(new ByteArrayInputStream(bytes)))
			{
				requireThat(new String(inflated.readAllBytes(), ISO_8859_1), "inflated").
					withContext(entry.getKey(), "file").doesNotContain(text);
			}
			catch (EOFException | ZipException _)
			{
				// The file is not compressed
			}
		}
	}

	/**
	 * Verifies that a workspace file copied through a link to an outside file updates the authorized target and
	 * preserves the project link.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void writesWorkspaceFileAtOutsideLink() throws IOException
	{
		// Requirement: R-I64
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path notes = Files.writeString(Files.createDirectories(root.resolve("outside")).resolve("notes.md"), "notes");
			Path project = Files.createDirectories(root.resolve("project"));
			Files.createSymbolicLink(project.resolve("notes.md"), Path.of("../outside/notes.md"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Files.writeString(workspace.resolve("notes.md"), "updated");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);
			Path copiedLink = nestedSession.directory().resolve("project/notes.md");
			Path copiedTarget = Files.readSymbolicLink(copiedLink);
			ParentPolicy caller = new ParentPolicy(true, List.of(notes.toRealPath()), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			manager.copyWorkspace(workspace, nestedSession, caller, false);

			requireThat(Files.readSymbolicLink(copiedLink), "copiedLinkTarget").isEqualTo(copiedTarget);
			requireThat(Files.readString(notes), "notes").isEqualTo("updated");
		}
	}

	/**
	 * Verifies that an overlay preserves a file that names itself and uses original input bytes when two targets
	 * also supply each other's inputs.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void preservesInputWhenItIsAlsoTarget() throws IOException
	{
		// Requirement: R-I64
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Path notes = Files.writeString(workspace.resolve("notes.md"), "workspace notes");
			Path first = Files.writeString(workspace.resolve("first.md"), "first");
			Path second = Files.writeString(workspace.resolve("second.md"), "second");
			Files.createSymbolicLink(project.resolve("notes.md"), Path.of("../workspace/notes.md"));
			Files.createSymbolicLink(project.resolve("first.md"), Path.of("../workspace/second.md"));
			Files.createSymbolicLink(project.resolve("second.md"), Path.of("../workspace/first.md"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);
			ParentPolicy caller = new ParentPolicy(true, List.of(notes, first, second), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			manager.copyWorkspace(workspace, nestedSession, caller, false);

			Path copiedLink = nestedSession.directory().resolve("project/notes.md");
			requireThat(Files.isSameFile(copiedLink, notes), "copiedLinkNamesWorkspaceFile").isTrue();
			requireThat(Files.isSymbolicLink(copiedLink), "copiedPathIsLink").isTrue();
			requireThat(Files.readString(notes), "workspaceBytes").isEqualTo("workspace notes");
			requireThat(Files.readString(first), "first").isEqualTo("second");
			requireThat(Files.readString(second), "second").isEqualTo("first");
		}
	}

	/**
	 * Verifies that a denied file update prevents all outside changes before the overlay starts.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void deniesExactLinkBeforeApplyingOverlay() throws IOException
	{
		// Requirement: R-I64
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path outside = Files.createDirectories(root.resolve("outside"));
			Path allowed = Files.writeString(outside.resolve("allowed.md"), "original allowed");
			Path denied = Files.writeString(outside.resolve("denied.md"), "original denied");
			Path project = Files.createDirectories(root.resolve("project"));
			Files.createSymbolicLink(project.resolve("allowed.md"), Path.of("../outside/allowed.md"));
			Files.createSymbolicLink(project.resolve("denied.md"), Path.of("../outside/denied.md"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Files.writeString(workspace.resolve("allowed.md"), "updated allowed");
			Files.writeString(workspace.resolve("denied.md"), "updated denied");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);
			ParentPolicy caller = new ParentPolicy(true, List.of(outside), List.of(denied), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			AccessDeniedException refusal = expectThrows(AccessDeniedException.class,
				() -> manager.copyWorkspace(workspace, nestedSession, caller, false));

			requireThat(refusal.getFile(), "refusedTarget").isEqualTo(denied.toRealPath().toString());
			requireThat(Files.readString(allowed), "allowedBytes").isEqualTo("original allowed");
			requireThat(Files.readString(denied), "deniedBytes").isEqualTo("original denied");
		}
	}

	/**
	 * Supplies policies that deny workspace writes through symbolic links.
	 *
	 * @return whether the caller grants writes and whether links are read-only
	 */
	@DataProvider
	public Object[][] deniedOutsideWorkspaceWrites()
	{
		return new Object[][]{{false, false}, {true, true}};
	}

	/**
	 * Verifies that refusing a workspace write below an outside directory link preserves the target's files and
	 * creates no directory.
	 *
	 * @param callerGrantsWrite whether the caller grants writes
	 * @param readOnlyLinks     whether links are read-only
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "deniedOutsideWorkspaceWrites")
	public void deniesWorkspaceFileBelowOutsideLink(boolean callerGrantsWrite, boolean readOnlyLinks)
		throws IOException
	{
		// Requirement: R-I64
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path outside = Files.createDirectories(root.resolve("outside/tree"));
			Path notes = Files.writeString(outside.resolve("notes.md"), "notes");
			Path project = Files.createDirectories(root.resolve("project"));
			Files.createSymbolicLink(project.resolve("tree"), Path.of("../outside/tree"));
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Path newFolder = Files.createDirectories(workspace.resolve("tree/deeper"));
			Files.writeString(newFolder.resolve("added.md"), "added");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);
			Path copiedLink = nestedSession.directory().resolve("project/tree");
			Path copiedTarget = Files.readSymbolicLink(copiedLink);
			List<Path> writeRoots = List.of();
			if (callerGrantsWrite)
				writeRoots = List.of(outside.toRealPath());
			ParentPolicy caller = new ParentPolicy(true, writeRoots, List.of(), List.of(), List.of(), HostAccess.NONE,
				false, List.of());

			expectThrows(AccessDeniedException.class,
				() -> manager.copyWorkspace(workspace, nestedSession, caller, readOnlyLinks));

			requireThat(Files.readSymbolicLink(copiedLink), "copiedLinkTarget").isEqualTo(copiedTarget);
			requireThat(Files.readString(notes), "notes").isEqualTo("notes");
			requireThat(Files.exists(outside.resolve("deeper")), "outsideDirectoryCreated").isFalse();
		}
	}

	/**
	 * Supplies symbolic links that a project copy refuses.
	 *
	 * @return the name of the link and its target
	 */
	@DataProvider
	public Object[][] refusedProjectLinks()
	{
		return new Object[][]{{"missing", "absent.md"}, {"cycle", "cycle"}, {"up", ".."}};
	}

	/**
	 * Verifies that a project copy refuses, naming the link, a symbolic link whose target does not exist or leads back
	 * to itself, and a link to a directory that holds the project, whose copy would hold the project again.
	 *
	 * @param name   the name of the link
	 * @param target the link's target
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "refusedProjectLinks")
	public void projectCopyRefusesUnusableLink(String name, String target) throws IOException
	{
		// Requirement: R-I63
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Files.createSymbolicLink(project.resolve(name), Path.of(target));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			try
			{
				manager.copyProject(project, nestedSession);
				throw new AssertionError("The symbolic link was copied");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("symbolic link " + name + " ");
			}
		}
	}

	/**
	 * Verifies that where the null device does not exist, as on Windows, the copy leaves out no file, including an
	 * empty one.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void projectCopyKeepsAllWithoutDevice() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Files.writeString(project.resolve("README.md"), "project");
			Files.writeString(project.resolve("empty"), "");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");

			manager.copyProject(project, nestedSession, root.resolve("absent-null-device"));

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.readString(copy.resolve("README.md")), "readme").isEqualTo("project");
			requireThat(Files.exists(copy.resolve("empty")), "empty").isTrue();
		}
	}

	/**
	 * Verifies that a workspace file that the sandbox has replaced with the null device, and an empty file that nobody
	 * may write, which the sandbox leaves at an absent protected path while a command runs, are left out of the copy.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void workspaceCopySkipsPlaceholders() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Files.writeString(project.resolve("README.md"), "project");
			Path workspace = Files.createDirectories(root.resolve("workspaces"));
			Files.writeString(workspace.resolve("fixture.md"), "fixture");
			Path nullDevice = Files.writeString(root.resolve("null-device"), "");
			Files.createLink(workspace.resolve(".credentials.json"), nullDevice);
			// Requirement: R-I123
			PortableFiles.setReadOnly(Files.writeString(workspace.resolve(".bashrc"), ""));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession, nullDevice);

			manager.copyWorkspace(workspace, nestedSession, nullDevice);

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.readString(copy.resolve("fixture.md")), "fixture").isEqualTo("fixture");
			requireThat(Files.exists(copy.resolve(".credentials.json")), "credentials").isFalse();
			if (PortableFiles.hasModes(workspace))
				requireThat(Files.exists(copy.resolve(".bashrc")), "bashrc").isFalse();
		}
	}

	/**
	 * Returns names that a workspace's top-level {@code .git} folder can have.
	 *
	 * @return the cases
	 */
	@DataProvider
	public Object[][] gitFolderNames()
	{
		return new Object[][]
		{
			{".git"},
			// A file system that ignores letter case gives Git this as ".git"
			{".GIT"}
		};
	}

	/**
	 * Verifies that a workspace whose top level holds a {@code .git} entry is refused, naming the entry, before any of
	 * its files reaches the project.
	 *
	 * @param name the entry's name
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "gitFolderNames")
	public void refusesWorkspaceWithGitEntry(String name) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Files.writeString(project.resolve("README.md"), "project");
			Path workspace = Files.createDirectories(root.resolve("workspaces"));
			Files.writeString(workspace.resolve("fixture.md"), "fixture");
			Path entry = Files.createDirectory(workspace.resolve(name));
			Files.writeString(entry.resolve("config"), "[core]\n");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.copyProject(project, nestedSession);

			IOException refusal = expectThrows(IOException.class,
				() -> manager.copyWorkspace(workspace, nestedSession));

			requireThat(refusal.getMessage(), "message").contains(entry.toString());
			try (Stream<Path> copied = Files.list(nestedSession.directory().resolve("project")))
			{
				requireThat(copied.map(path -> path.getFileName().toString()).toList(), "copied").
					isEqualTo(List.of("README.md"));
			}
		}
	}

	/**
	 * Verifies that a session is denied reading every other entry under the results folder, including other nested
	 * sessions, workspaces and the records of its own nested session, but not the paths that it uses, the paths inside
	 * them, or the directories that contain them.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void deniesReadingAllButAccessiblePaths() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			NestedSession other = manager.create("harness");
			NestedSession evidence = manager.create("harness");
			Path project = Files.createDirectories(nestedSession.directory().resolve("project/src"));
			Path artifacts = Files.createDirectories(nestedSession.directory().resolve("artifacts"));
			Path evidenceArtifacts = Files.createDirectories(evidence.directory().resolve("artifacts"));
			Path evidenceProject = Files.createDirectories(evidence.directory().resolve("project"));
			Path workspaces = Files.createDirectories(root.resolve("workspaces"));
			Path otherHarness = Files.createDirectories(root.resolve("other-harness"));
			Path outside = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(), "cat-outside-"));

			Path home = nestedSession.directory().resolve("home");

			List<Path> deniedReads = manager.deniedReads(List.of(project.getParent(), home, evidenceArtifacts, outside));

			// Creating a nested session writes its home directory, its manifest and its lock
			requireThat(Set.copyOf(deniedReads), "deniedReads").isEqualTo(Set.of(artifacts,
				nestedSession.directory().resolve("control"), nestedSession.directory().resolve(".lock"),
				other.directory(), evidenceProject,
				evidence.directory().resolve("home"), evidence.directory().resolve("control"),
				evidence.directory().resolve(".lock"),
				otherHarness, workspaces));
		}
	}

	/**
	 * Verifies stale terminal nested sessions are reclaimed after the retention period.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void deletesStaleFailedSessions() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			Clock oldClock = Clock.fixed(Instant.parse("2026-07-20T00:00:00Z"), UTC);
			NestedSessionManager oldManager = new NestedSessionManager(jvm.fileLocks(),
				root, oldClock, Yielding.fileReplacer());
			NestedSession nestedSession = oldManager.create("harness");
			oldManager.fail(nestedSession, "failed");
			Clock currentClock = Clock.fixed(Instant.parse("2026-07-29T00:00:00Z"), UTC);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(),
				root, currentClock, Yielding.fileReplacer());

			manager.deleteStaleSessions(Duration.ofDays(7));

			requireThat(Files.exists(nestedSession.directory()), "sessionFolder").isFalse();
		}
	}

	/**
	 * Verifies that a results folder whose harness folder is a link that existed before holds its sessions below the
	 * folder that the link leads to, where the manager locks, prunes and deletes them as it does others, keeping the
	 * link and the folder that it leads to.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void keepsSessionsBelowLinkedHarnessFolder() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path results = Files.createDirectories(root.resolve("results"));
			Path stored = Files.createDirectories(root.resolve("stored"));
			Path link = Files.createSymbolicLink(results.resolve("claude"), stored);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), results, Clock.systemUTC(),
				Yielding.fileReplacer());

			NestedSession nestedSession = manager.create("claude");
			requireThat(nestedSession.directory().getParent(), "sessionParent").isEqualTo(stored);
			try (NestedSessionLock lock = manager.acquireLock(nestedSession))
			{
				requireThat(lock.isHeld(), "lockHeld").isTrue();
			}
			Files.writeString(nestedSession.directory().resolve("home/cache.txt"), "cache");
			manager.markCompleted(nestedSession);
			manager.pruneTerminalRuntimes("claude");
			requireThat(Files.notExists(nestedSession.directory().resolve("home")), "homeRemoved").isTrue();

			manager.deleteSession(nestedSession);

			requireThat(Files.exists(nestedSession.directory()), "sessionFolder").isFalse();
			requireThat(Files.isSymbolicLink(link), "linkKept").isTrue();
			requireThat(stored, "stored").isDirectory();
		}
	}

	/**
	 * Verifies that a results folder named by its Windows short name holds the sessions of a linked harness folder below
	 * the folder that the link leads to.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void followsHarnessLinkByShortName() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path results = Files.createDirectories(root.resolve("longresultsname"));
			// The short name that Windows gives the first such name in a directory, on a volume that makes short names
			Path shortName = root.resolve("LONGRE~1");
			if (!Files.isDirectory(shortName))
				throw new SkipException("The file system gives " + results + " no short name");
			Path stored = Files.createDirectories(root.resolve("stored"));
			Files.createSymbolicLink(results.resolve("claude"), stored);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), shortName, Clock.systemUTC(),
				Yielding.fileReplacer());

			NestedSession nestedSession = manager.create("claude");

			requireThat(nestedSession.directory().getParent(), "sessionParent").isEqualTo(stored);
		}
	}

	/**
	 * Verifies that a results folder's link counts as a harness folder only if it is named after a harness, so that a
	 * launch that denies the results folder does not deny what another link leads to.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void findsOnlyHarnessNamedLinks() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path results = Files.createDirectories(root.resolve("results"));
			Path stored = Files.createDirectories(root.resolve("stored"));
			Files.createSymbolicLink(results.resolve("codex"), stored);
			Files.createSymbolicLink(results.resolve("latest"), Files.createDirectories(root.resolve("unrelated")));

			requireThat(NestedSessionManager.findSessionRoots(results), "roots").isEqualTo(List.of(results, stored));
		}
	}

	/**
	 * Verifies that stale cleanup neither fails on a second link to a harness folder nor deletes through a link that is
	 * not named after a harness.
	 *
	 * @param link   the link's name
	 * @param target the folder that the link leads to, relative to the folder that holds the results folder
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(dataProvider = "unrelatedLinks")
	public void followsNoUnrelatedLinkOnStaleCleanup(String link, String target) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path results = Files.createDirectories(root.resolve("results"));
			Clock oldClock = Clock.fixed(Instant.parse("2026-07-20T00:00:00Z"), UTC);
			NestedSessionManager oldManager = new NestedSessionManager(jvm.fileLocks(), results, oldClock,
				Yielding.fileReplacer());
			NestedSession owned = oldManager.create("claude");
			oldManager.fail(owned, "failed");
			// Stays, so that the folder of "claude" holds a session in whatever order the cleanup lists the results folder
			NestedSession running = oldManager.create("claude");
			// Another results folder's session, in a folder whose name is the link's, so that its manifest matches
			NestedSessionManager other = new NestedSessionManager(jvm.fileLocks(), root.resolve("other"), oldClock,
				Yielding.fileReplacer());
			NestedSession elsewhere = other.create("other");
			other.fail(elsewhere, "failed");
			Files.createSymbolicLink(results.resolve(link), root.resolve(target));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), results,
				Clock.fixed(Instant.parse("2026-07-29T00:00:00Z"), UTC), Yielding.fileReplacer());

			manager.deleteStaleSessions(Duration.ofDays(7));

			requireThat(Files.exists(owned.directory()), "ownedSession").isFalse();
			requireThat(running.directory(), "runningSession").isDirectory();
			requireThat(elsewhere.directory(), "elsewhereSession").isDirectory();
		}
	}

	/**
	 * Returns links in a results folder that are not named after a harness.
	 *
	 * @return for each case, the link's name and the folder that it leads to
	 */
	@DataProvider
	public Object[][] unrelatedLinks()
	{
		return new Object[][]{{"latest", "results/claude"}, {"other", "other/other"}};
	}

	/**
	 * Verifies that stale sessions below a harness folder that is a link are reclaimed after the retention period.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void deletesStaleSessionsBelowLink() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path results = Files.createDirectories(root.resolve("results"));
			Path stored = Files.createDirectories(root.resolve("stored"));
			Path link = Files.createSymbolicLink(results.resolve("claude"), stored);
			NestedSessionManager oldManager = new NestedSessionManager(jvm.fileLocks(), results,
				Clock.fixed(Instant.parse("2026-07-20T00:00:00Z"), UTC), Yielding.fileReplacer());
			NestedSession nestedSession = oldManager.create("claude");
			oldManager.fail(nestedSession, "failed");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), results,
				Clock.fixed(Instant.parse("2026-07-29T00:00:00Z"), UTC), Yielding.fileReplacer());

			manager.deleteStaleSessions(Duration.ofDays(7));

			requireThat(Files.exists(nestedSession.directory()), "sessionFolder").isFalse();
			requireThat(Files.isSymbolicLink(link), "linkKept").isTrue();
		}
	}

	/**
	 * Verifies that deleting a stale nested session removes its manifest after everything else in it: a deletion that
	 * stops partway, at an entry of the nested session that cannot be removed, leaves the nested session's manifest,
	 * which names the processes that a later cleanup must check.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void staleSessionKeepsManifestUntilEmpty() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Clock oldClock = Clock.fixed(Instant.parse("2026-07-20T00:00:00Z"), UTC);
			NestedSessionManager oldManager = new NestedSessionManager(jvm.fileLocks(), root, oldClock,
				Yielding.fileReplacer());
			NestedSession nestedSession = oldManager.create("harness");
			oldManager.fail(nestedSession, "failed");
			Clock currentClock = Clock.fixed(Instant.parse("2026-07-29T00:00:00Z"), UTC);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, currentClock,
				Yielding.fileReplacer());
			Path manifest = nestedSession.directory().resolve("control/session.json");
			IOException failure = null;
			try (UndeletableDirectory _ = UndeletableDirectory.after(nestedSession.directory(), "control"))
			{
				manager.deleteStaleSessions(Duration.ofDays(7));
			}
			catch (IOException e)
			{
				failure = e;
			}

			requireThat(failure, "failure").isNotNull();
			requireThat(manifest, "manifest").isRegularFile();
		}
	}

	/**
	 * Verifies stale cleanup uses a terminal manifest timestamp instead of mutable directory metadata.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void keepsRecentSessionDespiteOldMtime() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			Clock clock = Clock.fixed(Instant.parse("2026-07-29T00:00:00Z"), UTC);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(),
				root, clock, Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			manager.fail(nestedSession, "failed");
			Files.setLastModifiedTime(nestedSession.directory(), FileTime.from(
				Instant.parse("2026-07-20T00:00:00Z")));

			manager.deleteStaleSessions(Duration.ofDays(7));

			requireThat(Files.exists(nestedSession.directory()), "sessionFolder").isTrue();
		}
	}

	/**
	 * Verifies an unlocked active nested session left by a terminated orchestrator becomes a retained terminal failure
	 * immediately.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void recordsAbandonedSessionBeforeRetention() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			// No process is alive, so the orchestrator that owns the nested session has ended
			Clock oldClock = Clock.fixed(Instant.parse("2026-07-20T00:00:00Z"), UTC);
			NestedSession nestedSession = manager(jvm, root, oldClock).create("harness");
			Path manifest = nestedSession.directory().resolve("control/session.json");
			Clock currentClock = Clock.fixed(Instant.parse("2026-07-20T00:00:01Z"), UTC);
			NestedSessionManager manager = manager(jvm, root, currentClock);

			manager.deleteStaleSessions(Duration.ofDays(7));

			String recovered = Files.readString(manifest);
			requireThat(recovered, "manifest").contains("\"state\": \"failed\"").
				contains("Runner process ended without recording a terminal result");
		}
	}

	/**
	 * Verifies that recovering a nested session whose runner ended without recording a result, such as after a hard
	 * crash, removes the copy of the Codex login that the runner left in the session's Codex folder.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void abandonedSessionKeepsNoCodexLogin() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			// Requirement: R-I15
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			// No process is alive, so the runner that owns the nested session has ended
			Clock oldClock = Clock.fixed(Instant.parse("2026-07-20T00:00:00Z"), UTC);
			NestedSession nestedSession = manager(jvm, root, oldClock).create("codex");
			Path login = Files.writeString(Files.createDirectories(nestedSession.directory().resolve("home/.codex")).
				resolve("auth.json"), "login");
			Clock currentClock = Clock.fixed(Instant.parse("2026-07-20T00:00:01Z"), UTC);

			manager(jvm, root, currentClock).deleteStaleSessions(Duration.ofDays(7));

			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "manifest").
				contains("\"state\": \"failed\"");
			requireThat(Files.exists(login), "login").isFalse();
		}
	}

	/**
	 * Verifies abandoned-session recovery terminates a recorded harness child before retaining its failed diagnostic.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void recordsAbandonedSessionFailure() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			Clock oldClock = Clock.fixed(Instant.parse("2026-07-20T00:00:00Z"), UTC);
			String harnessStart = "0f1e2d3c4b5a69788796a5b4c3d2e1f0t5125";
			// Only the harness process is alive: the orchestrator that owns the nested session has ended
			FakeProcessHandle harness = new FakeProcessHandle(12_345, harnessStart, true);
			NestedSessionManager oldManager = manager(jvm, root, oldClock, harness);
			NestedSession nestedSession = oldManager.create("harness");
			oldManager.markHarnessStarting(nestedSession);
			oldManager.recordHarnessProcess(nestedSession, 12_345, harnessStart);
			Clock currentClock = Clock.fixed(Instant.parse("2026-07-29T00:00:00Z"), UTC);
			NestedSessionManager manager = manager(jvm, root, currentClock, harness);

			manager.deleteStaleSessions(Duration.ofDays(7));

			requireThat(harness.stopRequested(), "terminationRequested").isTrue();
			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "manifest").contains(
				"\"state\": \"failed\"");
		}
	}

	/**
	 * Verifies stale cleanup retains an unlocked running nested session whose recorded owner remains alive, and leaves it
	 * running.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void retainsStaleSessionWithLiveOwner() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			FakeProcessHandle owner = new FakeProcessHandle(OWNER_PID, OWNER_START, true);
			Clock oldClock = Clock.fixed(Instant.parse("2026-07-20T00:00:00Z"), UTC);
			NestedSession nestedSession = manager(jvm, root, oldClock, owner).create("harness");
			recordOwner(nestedSession, OWNER_PID, OWNER_START);
			Clock currentClock = Clock.fixed(Instant.parse("2026-07-29T00:00:00Z"), UTC);
			NestedSessionManager manager = manager(jvm, root, currentClock, owner);

			manager.deleteStaleSessions(Duration.ofDays(7));

			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "manifest").
				contains("\"state\": \"running\"");
			requireThat(owner.stopRequested(), "ownerStopRequested").isFalse();
		}
	}

	/**
	 * Verifies stale cleanup leaves running the nested session of a live owner after the wall clock was set, which moves
	 * the boot time that Linux derives from it, between the owner's start and the cleanup. The test's own process stands
	 * for the owner.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void retainsSessionOfLiveOwnerAfterClockSet() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			ProcessFolder folder = new ProcessFolder(cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
				"proc-")), BOOT_TIME);
			long owner = ProcessHandle.current().pid();
			folder.start(owner, "java", 5000);
			HarnessProcesses processes = HarnessProcessesSecrets.getHarnessProcessesAccess().system(folder.path());
			NestedSessionManager manager = manager(jvm, root, Clock.systemUTC(), processes, ProcessHandle::of);
			NestedSession nestedSession = manager.create("harness");
			recordOwner(nestedSession, owner, processes.find(owner).flatMap(ProcessDescription::start).orElseThrow());
			// The wall clock is set an hour back
			folder.setBootTime(BOOT_TIME - 3600);

			manager.deleteStaleSessions(Duration.ofDays(7));

			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "manifest").
				contains("\"state\": \"running\"");
		}
	}

	/**
	 * Verifies stale cleanup stops the recorded harness process of an abandoned nested session after the wall clock was
	 * set, which moves the boot time that Linux derives from it, between the recording of the harness process and the
	 * cleanup. The start of the test's parent process, which stands for the harness process, comes from a process folder,
	 * and a fake process with the parent's identifier records the request to stop, so that no real process stops.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void stopsAbandonedHarnessAfterClockIsSet() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			ProcessFolder folder = new ProcessFolder(cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
				"proc-")), BOOT_TIME);
			long harnessPid = ProcessHandle.current().parent().orElseThrow().pid();
			folder.start(harnessPid, "claude", 6000);
			HarnessProcesses processes = HarnessProcessesSecrets.getHarnessProcessesAccess().system(folder.path());
			FakeProcessHandle harness = new FakeProcessHandle(harnessPid, "1", true);
			NestedSessionManager manager = manager(jvm, root, Clock.systemUTC(), processes,
				FakeProcessHandle.table(harness));
			NestedSession nestedSession = manager.create("harness");
			// The owner has ended, and the test's own process is a later one with its identifier
			long owner = ProcessHandle.current().pid();
			folder.start(owner, "java", 7000);
			recordOwner(nestedSession, owner, OWNER_START);
			manager.markHarnessStarting(nestedSession);
			manager.recordHarnessProcess(nestedSession, harnessPid,
				processes.find(harnessPid).flatMap(ProcessDescription::start).orElseThrow());
			// The wall clock is set an hour back
			folder.setBootTime(BOOT_TIME - 3600);

			manager.deleteStaleSessions(Duration.ofDays(7));

			requireThat(harness.stopRequested(), "terminationRequested").isTrue();
			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "manifest").
				contains("\"state\": \"failed\"");
		}
	}

	/**
	 * Verifies that stale cleanup refuses to delete a nested session whose process identities are malformed.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesSessionWhoseStartsAreInstants() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			// No owner process is alive
			FakeProcessHandle harness = new FakeProcessHandle(12_345, "0f1e2d3c4b5a69788796a5b4c3d2e1f0t5125", true);
			NestedSessionManager manager = manager(jvm, root, Clock.systemUTC(), harness);
			NestedSession nestedSession = manager.create("harness");
			Path manifest = nestedSession.directory().resolve("control/session.json");
			Files.writeString(manifest, Files.readString(manifest).
				replaceFirst("\"owner_started_at\": (null|\"[^\"]+\")",
					"\"owner_started_at\": \"2026-07-20T00:00:00Z\"").
				replaceFirst("\"harness_pid\": null", "\"harness_pid\": 12345").
				replaceFirst("\"harness_started_at\": null", "\"harness_started_at\": \"2026-07-20T00:00:01Z\""));

			IOException failure = null;
			try
			{
				manager.deleteStaleSessions(Duration.ofDays(7));
			}
			catch (IOException e)
			{
				failure = e;
			}

			requireThat(failure, "failure").isNotNull();
			requireThat(Files.readString(manifest), "manifest").contains("\"state\": \"running\"");
			requireThat(harness.stopRequested(), "terminationRequested").isFalse();
		}
	}

	/**
	 * Verifies the stale collector skips a terminal nested session while its owner lock remains held.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void retainsLockedStaleSession() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(
				jvm.temporaryDirectory(),
				"cat-results-"));
			Clock oldClock = Clock.fixed(Instant.parse("2026-07-20T00:00:00Z"), UTC);
			NestedSessionManager oldManager = new NestedSessionManager(jvm.fileLocks(),
				root, oldClock, Yielding.fileReplacer());
			NestedSession nestedSession = oldManager.create("harness");
			oldManager.fail(nestedSession, "failed");
			Clock currentClock = Clock.fixed(Instant.parse("2026-07-29T00:00:00Z"), UTC);
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(),
				root, currentClock, Yielding.fileReplacer());

			try (NestedSessionLock lock = manager.acquireLock(nestedSession))
			{
				requireThat(lock.isHeld(), "lockHeld").isTrue();
				manager.deleteStaleSessions(Duration.ofDays(7));
			}

			requireThat(Files.exists(nestedSession.directory()), "sessionFolder").isTrue();
		}
	}

	/**
	 * Verifies that a nested session records the harness's own identifier of its session once, that a later report of the
	 * same identifier keeps it, and that a report of another identifier is refused.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void recordsHarnessSessionOnce() throws IOException
	{
		// Requirement: R-I12
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			requireThat(manager.harnessSessionId(nestedSession), "before").isEmpty();
			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "unreported").
				contains("\"harness_session_id\": null");

			manager.recordHarnessSession(nestedSession, "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
			manager.recordHarnessSession(nestedSession, "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
			manager.markIdle(nestedSession);

			requireThat(manager.harnessSessionId(nestedSession), "recorded").
				isEqualTo(Optional.of("5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90"));
			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "manifest").
				contains("\"harness_session_id\": \"5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90\"");
			IOException other = expectThrows(IOException.class, () -> manager.recordHarnessSession(nestedSession,
				"019a7c3e-8d21-7f40-b6a2-5c9e1d3f8a07"));
			requireThat(other.getMessage(), "other").contains("019a7c3e-8d21-7f40-b6a2-5c9e1d3f8a07");
			requireThat(manager.harnessSessionId(nestedSession), "kept").
				isEqualTo(Optional.of("5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90"));
		}
	}

	/**
	 * Verifies that the manifest of a nested session written before nested sessions recorded their harness session and
	 * their session requests reads as a nested session whose harness reported no session and that accepted no session
	 * request.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void earlierManifestHasNoHarnessSession() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Path manifest = nestedSession.directory().resolve("control/session.json");
			Files.writeString(manifest, Files.readString(manifest).
				replace("\"schema_version\": 6", "\"schema_version\": 4").
				replace("\n  \"harness_session_id\": null,", "").
				replace("\n  \"requests_used\": 0,", ""));

			requireThat(manager.harnessSessionId(nestedSession), "harnessSessionId").isEmpty();
			requireThat(manager.requestsUsed(nestedSession), "requestsUsed").isEqualTo(0);
			manager.markIdle(nestedSession);
			requireThat(Files.readString(manifest), "rewritten").contains("\"schema_version\": 6").
				contains("\"harness_session_id\": null").contains("\"requests_used\": 0");
		}
	}

	/**
	 * Verifies that a runner that resumes a nested session takes the options that the nested session's start fixed,
	 * followed by its own. The launch record fixes the relative result project directory and the read-only links
	 * option. A resume rejects attempts to supply either again, and takes a further path that its starter hides for CAT.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void resumedRunnerTakesLaunchFixedAtStart() throws IOException
	{
		// Requirement: R-I12
		// Requirement: R-I64
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			List<String> fixed = List.of("--project", "/source", "--deny-read", "/secret",
				RunnerArguments.CAT_FOLDER_DENY_READ_OPTION, "/results", RunnerArguments.CAT_LOGIN_DENY_READ_OPTION, "/login",
				RunnerArguments.RESULT_PROJECT_LINKS_OPTION, "test_revision_draft", RunnerArguments.READ_ONLY_LINKS_OPTION);
			List<String> start = new ArrayList<>(fixed);
			start.addAll(List.of("--model", "model-a"));
			String harness = "codex";
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1").
				withLaunchArguments(NestedSessionLaunch.fixedArguments(start.toArray(String[]::new)));
			NestedSession nestedSession = manager.create(harness);
			requireThat(manager.launchArguments(nestedSession), "recordedArguments").isEqualTo(fixed);
			JsonMapper json = JsonMapper.builder().build();
			List<String> own = List.of("--results", root.toString(), "--slot-id", "s-1", "--resume-slot",
				"5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90", "--model", "model-a", "--effort", "high");

			String[] resumed = NestedSessionLaunch.resumedArguments(json, harness, own.toArray(String[]::new));

			List<String> expected = new ArrayList<>(fixed);
			expected.addAll(own);
			requireThat(List.of(resumed), "resumed").isEqualTo(expected);

			List<String> served = new ArrayList<>(own);
			served.addFirst("serve");
			List<String> servedExpected = new ArrayList<>(expected);
			servedExpected.addFirst("serve");
			requireThat(List.of(NestedSessionLaunch.resumedArguments(json, harness, served.toArray(String[]::new))),
				"served").isEqualTo(servedExpected);

			List<String> refixed = new ArrayList<>(own);
			refixed.addAll(List.of("--deny-read", "/other"));
			InvalidArgumentsException refused = expectThrows(InvalidArgumentsException.class,
				() -> NestedSessionLaunch.resumedArguments(json, harness, refixed.toArray(String[]::new)));
			requireThat(refused.getMessage(), "refused").contains("--deny-read");

			List<String> draftOverride = new ArrayList<>(own);
			draftOverride.addAll(List.of(RunnerArguments.RESULT_PROJECT_LINKS_OPTION, "other_draft"));
			InvalidArgumentsException refusedDraft = expectThrows(InvalidArgumentsException.class,
				() -> NestedSessionLaunch.resumedArguments(json, harness, draftOverride.toArray(String[]::new)));
			requireThat(refusedDraft.getMessage(), "refusedDraft").contains(RunnerArguments.RESULT_PROJECT_LINKS_OPTION);

			List<String> readOnlyLinksOverride = new ArrayList<>(own);
			readOnlyLinksOverride.add(RunnerArguments.READ_ONLY_LINKS_OPTION);
			InvalidArgumentsException refusedReadOnlyLinks = expectThrows(InvalidArgumentsException.class,
				() -> NestedSessionLaunch.resumedArguments(json, harness, readOnlyLinksOverride.toArray(String[]::new)));
			requireThat(refusedReadOnlyLinks.getMessage(), "refusedReadOnlyLinks").
				contains(RunnerArguments.READ_ONLY_LINKS_OPTION);

			String[] started = {"--project", "/source", "--model", "model-a"};
			requireThat(List.of(NestedSessionLaunch.resumedArguments(json, harness, started)), "started").
				isEqualTo(List.of(started));

			List<String> hidden = new ArrayList<>(own);
			hidden.addAll(List.of(RunnerArguments.CAT_DENY_READ_OPTION, "/responses",
				RunnerArguments.CAT_FOLDER_DENY_READ_OPTION, "/results", RunnerArguments.CAT_LOGIN_DENY_READ_OPTION,
				"/login"));
			List<String> hiddenExpected = new ArrayList<>(fixed);
			hiddenExpected.addAll(hidden);
			requireThat(List.of(NestedSessionLaunch.resumedArguments(json, harness, hidden.toArray(String[]::new))),
				"hiddenForCat").isEqualTo(hiddenExpected);
		}
	}

	/**
	 * Verifies that a nested session records {@code --skip-gitignored} among the options that its start fixed, and that
	 * a runner that continues the nested session cannot name it, because the project is not copied again.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void resumedRunnerCannotNameSkipGitignored() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			List<String> fixed = List.of("--project", "/source", RunnerArguments.SKIP_GITIGNORED_OPTION);
			List<String> start = new ArrayList<>(fixed);
			start.addAll(List.of("--model", "model-a"));
			String harness = "codex";
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1").
				withLaunchArguments(NestedSessionLaunch.fixedArguments(start.toArray(String[]::new)));
			NestedSession nestedSession = manager.create(harness);
			requireThat(manager.launchArguments(nestedSession), "recordedArguments").isEqualTo(fixed);
			JsonMapper json = JsonMapper.builder().build();
			List<String> own = List.of("--results", root.toString(), "--slot-id", "s-1", "--resume-slot",
				"5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90", "--model", "model-a", "--effort", "high");

			List<String> skipping = new ArrayList<>(own);
			skipping.add(RunnerArguments.SKIP_GITIGNORED_OPTION);
			InvalidArgumentsException refused = expectThrows(InvalidArgumentsException.class,
				() -> NestedSessionLaunch.resumedArguments(json, harness, skipping.toArray(String[]::new)));

			requireThat(refused.getMessage(), "refused").contains(RunnerArguments.SKIP_GITIGNORED_OPTION);
		}
	}

	/**
	 * Verifies that the harness home that a nested session's start named is one of the options that the start fixed, so
	 * that a runner that resumes the session uses the same folder, and that a resume which names another folder is
	 * refused.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	// Requirement: R-I108
	@Test
	public void resumeKeepsHarnessHome() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			List<String> fixed = List.of("--project", "/source", RunnerArguments.HARNESS_HOME_OPTION, "/home-folder");
			List<String> start = new ArrayList<>(fixed);
			start.addAll(List.of("--model", "model-a"));
			String harness = "codex";
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1").
				withLaunchArguments(NestedSessionLaunch.fixedArguments(start.toArray(String[]::new)));
			NestedSession nestedSession = manager.create(harness);
			requireThat(manager.launchArguments(nestedSession), "recordedArguments").isEqualTo(fixed);
			JsonMapper json = JsonMapper.builder().build();
			List<String> own = List.of("--results", root.toString(), "--slot-id", "s-1", "--resume-slot",
				"5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90", "--model", "model-a", "--effort", "high");

			String[] resumed = NestedSessionLaunch.resumedArguments(json, harness, own.toArray(String[]::new));

			List<String> expected = new ArrayList<>(fixed);
			expected.addAll(own);
			requireThat(List.of(resumed), "resumed").isEqualTo(expected);

			List<String> another = new ArrayList<>(own);
			another.addAll(List.of(RunnerArguments.HARNESS_HOME_OPTION, "/another-folder"));
			InvalidArgumentsException refused = expectThrows(InvalidArgumentsException.class,
				() -> NestedSessionLaunch.resumedArguments(json, harness, another.toArray(String[]::new)));
			requireThat(refused.getMessage(), "refused").contains(RunnerArguments.HARNESS_HOME_OPTION);
		}
	}

	/**
	 * Verifies that a nested session in a slot records, at its creation, the launch options that its start fixed, so that
	 * a later runner can continue its session as it started, and that a nested session that names none records none.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void recordsLaunchFixedAtStart() throws IOException
	{
		// Requirement: R-I12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			List<String> fixed = NestedSessionLaunch.fixedArguments(new String[]{"--project", "/source", "--model", "haiku",
				"--deny-read", "/secret", "--install-cat", "--output", "/out.jsonl", "--session-role", "validator",
				"--agent", "cat:reviewer", "--effort", "low"});
			requireThat(fixed, "fixed").isEqualTo(List.of("--project", "/source", "--deny-read", "/secret",
				"--install-cat", "--session-role", "validator", "--agent", "cat:reviewer"));
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1").withLaunchArguments(fixed);
			NestedSession nestedSession = manager.create("claude");

			requireThat(manager.launchArguments(nestedSession), "launchArguments").isEqualTo(fixed);
			JsonNode launch = JsonMapper.builder().build().readTree(nestedSession.directory().resolve(
				"launch.json").toFile());
			requireThat(launch.path("schema_version").asInt(), "schemaVersion").isEqualTo(1);

			NestedSessionManager unrecorded = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession other = unrecorded.create("claude");
			requireThat(Files.exists(other.directory().resolve("launch.json")), "recorded").isFalse();
			IOException missing = expectThrows(IOException.class, () -> unrecorded.launchArguments(other));
			requireThat(missing.getMessage(), "missing").contains("records no launch");
		}
	}

	/**
	 * Verifies that a launch record with a field that it does not define, or of another schema, is refused rather
	 * than read in part.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesMalformedLaunchRecord() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withLaunchArguments(List.of("--install-cat"));
			NestedSession nestedSession = manager.create("claude");
			Path launch = nestedSession.directory().resolve("launch.json");
			for (String text : List.of("{\"schema_version\":1,\"arguments\":[\"--install-cat\"],\"extra\":1}",
				"{\"schema_version\":2,\"arguments\":[]}", "{\"schema_version\":1,\"arguments\":[1]}",
				"{\"schema_version\":1}", "[]"))
			{
				Files.writeString(launch, text, UTF_8);
				IOException failure = expectThrows(IOException.class, () -> manager.launchArguments(nestedSession));
				requireThat(failure.getMessage(), "failure").contains("launch.json");
			}
		}
	}

	/**
	 * Verifies that a nested session whose runner ended after its harness reported its session reopens for a new runner
	 * whatever its age, which records the new runner as its owner and keeps its turns, its session and its count of
	 * accepted session requests.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void reopensInterruptedSessionOfAnyAge() throws IOException
	{
		// Requirement: R-I12
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			// No process is alive, so the runner that owned the nested session has ended, along with its harness
			NestedSessionManager first = manager(jvm, root, Clock.fixed(Instant.parse("2026-07-01T00:00:00Z"), UTC));
			NestedSession nestedSession = first.create("harness");
			Path checkpoint = nestedSession.directory().resolve("control/turn-checkpoint.json");
			String priorCheckpoint = "{\"format_version\":1,\"turn_number\":4,\"state\":\"turn_in_progress\"}";
			Files.writeString(checkpoint, priorCheckpoint);
			first.markHarnessStarting(nestedSession);
			first.recordHarnessProcess(nestedSession, 4321, "0f1e2d3c4b5a69788796a5b4c3d2e1f0t5125");
			first.recordHarnessSession(nestedSession, "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
			first.recordRequestsUsed(nestedSession, 2);
			first.writeTurnOutput(nestedSession, 1, new HarnessProcessResult(0, "first", ""));
			first.recordTurnEnded(nestedSession, 1);
			Files.writeString(nestedSession.directory().resolve("home/session.jsonl"), "kept");
			NestedSessionManager later = manager(jvm, root, Clock.fixed(Instant.parse("2026-09-01T00:00:00Z"), UTC));

			NestedSession reopened = later.reopen("harness", nestedSession.id());

			requireThat(reopened.directory(), "directory").isEqualTo(nestedSession.directory());
			String manifest = Files.readString(nestedSession.directory().resolve("control/session.json"));
			requireThat(manifest, "manifest").contains("\"state\": \"running\"").
				contains("\"owner_pid\": " + ProcessHandle.current().pid() + ",").
				contains("\"harness_process_state\": \"absent\"").
				contains("\"harness_pid\": null").
				contains("\"turn_number\": 1").
				contains("\"harness_session_id\": \"5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90\"");
			requireThat(later.requestsUsed(reopened), "requestsUsed").isEqualTo(2);
			requireThat(nestedSession.directory().resolve("home/session.jsonl"), "home").isRegularFile();
			requireThat(Files.readString(checkpoint), "checkpoint").isEqualTo(priorCheckpoint);
		}
	}

	/**
	 * Verifies that a manager of a slot resumes the slot's nested session only for the harness session that the nested
	 * session records, and that the resumed nested session's turns continue after the last turn that ended.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void resumesSlotOfItsSession() throws IOException
	{
		// Requirement: R-I12
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager first = manager(jvm, root, Clock.systemUTC()).withFixedSlotId("s-1");
			NestedSession nestedSession = first.create("harness");
			first.recordHarnessSession(nestedSession, "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
			first.writeTurnOutput(nestedSession, 2, new HarnessProcessResult(0, "second", ""));
			first.recordTurnEnded(nestedSession, 2);
			NestedSessionManager later = manager(jvm, root, Clock.systemUTC()).withFixedSlotId("s-1");

			IOException other = expectThrows(IOException.class,
				() -> later.resume("harness", "0b9e8d7c-6a5f-4e3d-8c2b-1a0f9e8d7c6b", false, _ -> {}));
			NestedSession resumed = later.resume("harness", "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90", true, _ -> {});

			requireThat(other.getMessage(), "other").contains("0b9e8d7c-6a5f-4e3d-8c2b-1a0f9e8d7c6b");
			requireThat(resumed.directory(), "directory").isEqualTo(nestedSession.directory());
			requireThat(later.turnNumber(resumed), "turnNumber").isEqualTo(2);
		}
	}

	/**
	 * Verifies that a launch that denies reading does not resume a nested session whose harness folder was moved and
	 * replaced with a link since the session was created, and leaves the session as it was, and that a launch that denies
	 * nothing resumes it where the link leads.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void resumesMovedSessionOnlyWithoutDenials() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path results = Files.createDirectories(root.resolve("results"));
			NestedSessionManager first = manager(jvm, results, Clock.systemUTC()).withFixedSlotId("s-1");
			NestedSession nestedSession = first.create("claude");
			first.recordHarnessSession(nestedSession, "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
			Path stored = Files.move(results.resolve("claude"), root.resolve("stored"));
			Files.createSymbolicLink(results.resolve("claude"), stored);
			Path manifest = NestedSessionManager.manifestFile(stored.resolve("s-1"));
			String before = Files.readString(manifest);
			NestedSessionManager later = manager(jvm, results, Clock.systemUTC()).withFixedSlotId("s-1");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> later.resume("claude", "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90", true, _ -> {}));

			requireThat(refusal.getMessage(), "message").contains(nestedSession.directory().toString()).
				contains(stored.resolve("s-1").toString());
			requireThat(Files.readString(manifest), "manifest").isEqualTo(before);

			NestedSession resumed = later.resume("claude", "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90", false, _ -> {});

			requireThat(resumed.directory(), "directory").isEqualTo(stored.resolve("s-1"));
		}
	}

	/**
	 * Verifies that a launch that denies reading does not resume a nested session that records no folder of its creation,
	 * since nothing shows that no link moved it.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesResumeWithoutRecordedFolder() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			NestedSessionManager first = manager(jvm, root, Clock.systemUTC()).withFixedSlotId("s-1");
			NestedSession nestedSession = first.create("claude");
			first.recordHarnessSession(nestedSession, "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
			Files.deleteIfExists(nestedSession.directory().resolve("control/created-folder"));
			NestedSessionManager later = manager(jvm, root, Clock.systemUTC()).withFixedSlotId("s-1");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> later.resume("claude", "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90", true, _ -> {}));

			requireThat(refusal.getMessage(), "message").contains(nestedSession.directory().toString());
		}
	}

	/**
	 * Verifies that a nested session records the folder that it was created in relative to the results folder, with
	 * {@code /} between its names.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void recordsCreationFolderBelowResults() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			NestedSessionManager manager = manager(jvm, root, Clock.systemUTC()).withFixedSlotId("s-1");

			NestedSession nestedSession = manager.create("claude");

			requireThat(Files.readString(nestedSession.directory().resolve("control/created-folder")), "record").
				isEqualTo("claude/s-1");
		}
	}

	/**
	 * Verifies that a launch that denies reading resumes a nested session after its whole results folder was moved.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void resumesSessionAfterResultsMoved() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path results = Files.createDirectories(root.resolve("results"));
			NestedSessionManager first = manager(jvm, results, Clock.systemUTC()).withFixedSlotId("s-1");
			NestedSession nestedSession = first.create("claude");
			first.recordHarnessSession(nestedSession, "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
			Path moved = Files.move(results, root.resolve("moved"));
			NestedSessionManager later = manager(jvm, moved, Clock.systemUTC()).withFixedSlotId("s-1");

			NestedSession resumed = later.resume("claude", "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90", true, _ -> {});

			requireThat(resumed.directory(), "directory").isEqualTo(moved.resolve("claude/s-1"));
		}
	}

	/**
	 * Verifies that a runner that was started with a startup permit creates no session through a link that lies in place
	 * of its slot's harness folder.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesPlantedHarnessLinkOnPermitCreate() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path slot = Files.createDirectories(root.resolve("slots/d1"));
			Path outside = Files.createDirectories(root.resolve("outside"));
			Path link = Files.createSymbolicLink(slot.resolve("claude"), outside);
			NestedSessionManager manager = openPermitted(jvm, slot, "s-1");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> manager.create("claude"));

			requireThat(refusal.getMessage(), "message").contains(link.toString());
			try (Stream<Path> written = Files.list(outside))
			{
				requireThat(written.toList(), "written").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a runner that was started with a startup permit creates no session through a Windows junction that
	 * lies in place of its emptied slot's harness folder.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesHarnessJunctionOnPermitCreate() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path slot = Files.createDirectories(root.resolve("slots/d1"));
			Path outside = Files.createDirectories(root.resolve("outside"));
			Path junction = slot.resolve("claude");
			WindowsJunctions.create(junction, outside);
			NestedSessionManager manager = openPermitted(jvm, slot, "s-1");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> manager.create("claude"));

			requireThat(refusal.getMessage(), "message").contains(junction.toString());
			try (Stream<Path> written = Files.list(outside))
			{
				requireThat(written.toList(), "written").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a runner that was started with a startup permit resumes no session through a link that lies in place
	 * of its slot's harness folder.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesPlantedHarnessLinkOnPermitResume() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path slot = Files.createDirectories(root.resolve("slots/d1"));
			Path other = Files.createDirectories(root.resolve("slots/d2"));
			NestedSessionManager first = manager(jvm, other, Clock.systemUTC()).withFixedSlotId("s-1");
			NestedSession interrupted = first.create("claude");
			first.recordHarnessSession(interrupted, "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
			// The interrupted runner has ended, so no process has its identifier
			recordOwner(interrupted, Long.MAX_VALUE, "0f1e2d3c4b5a69788796a5b4c3d2e1f0t5125");
			Path link = Files.createSymbolicLink(slot.resolve("claude"), other.resolve("claude"));
			Path manifest = NestedSessionManager.manifestFile(interrupted.directory());
			String before = Files.readString(manifest);
			NestedSessionManager manager = openPermitted(jvm, slot, "s-1");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> manager.resume("claude", "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90", false, _ -> {}));

			requireThat(refusal.getMessage(), "message").contains(link.toString());
			requireThat(Files.readString(manifest), "manifest").isEqualTo(before);
			manager.closeStartupLease();
		}
	}

	/**
	 * Verifies that a runner that was started with a startup permit neither locks, prunes nor deletes a session through
	 * a link that replaced its slot's harness folder after it created the session.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesPlantedHarnessLinkOnPermitCleanup() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-")).toRealPath();
			Path slot = Files.createDirectories(root.resolve("slots/d1"));
			NestedSessionManager manager = openPermitted(jvm, slot, "s-1");
			NestedSession nestedSession = manager.create("claude");
			manager.fail(nestedSession, "failed");
			Path outside = Files.move(slot.resolve("claude"), root.resolve("outside"));
			Files.createSymbolicLink(slot.resolve("claude"), outside);

			expectThrows(SessionRefusedException.class, () -> manager.pruneTerminalRuntimes("claude"));
			expectThrows(SessionRefusedException.class, () -> manager.pruneRuntime(nestedSession));
			expectThrows(SessionRefusedException.class, () -> manager.acquireLock(nestedSession));
			expectThrows(SessionRefusedException.class, () -> manager.deleteSession(nestedSession));

			requireThat(outside.resolve("s-1/home"), "home").isDirectory();
		}
	}

	/**
	 * Verifies that a nested session does not reopen while its runner lives, while its harness launch state is unknown,
	 * before its harness reported its session, or once it has ended.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void refusesToReopenUnresumableSession() throws IOException
	{
		// Requirement: R-I12
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Clock clock = Clock.fixed(Instant.parse("2026-07-01T00:00:00Z"), UTC);
			NestedSessionManager live = new NestedSessionManager(jvm.fileLocks(), root, clock, Yielding.fileReplacer());
			NestedSession owned = live.create("harness");
			live.recordHarnessSession(owned, "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
			IOException ownerAlive = expectThrows(IOException.class, () -> live.reopen("harness", owned.id()));
			requireThat(ownerAlive.getMessage(), "ownerAlive").contains("live");

			NestedSessionManager ended = manager(jvm, root, clock);
			NestedSession starting = ended.create("harness");
			ended.recordHarnessSession(starting, "019a7c3e-8d21-7f40-b6a2-5c9e1d3f8a07");
			ended.markHarnessStarting(starting);
			IOException launchUnknown = expectThrows(IOException.class, () -> ended.reopen("harness", starting.id()));
			requireThat(launchUnknown.getMessage(), "launchUnknown").contains("launch");

			NestedSession unreported = ended.create("harness");
			IOException noSession = expectThrows(IOException.class, () -> ended.reopen("harness", unreported.id()));
			requireThat(noSession.getMessage(), "noSession").contains("session");

			NestedSession completed = ended.create("harness");
			ended.recordHarnessSession(completed, "7d3e9b21-4c5a-4f8e-a1b6-0e2c7f9d5a13");
			ended.markCompleted(completed);
			IOException finished = expectThrows(IOException.class, () -> ended.reopen("harness", completed.id()));
			requireThat(finished.getMessage(), "finished").contains("ended");
			requireThat(Files.readString(completed.directory().resolve("control/session.json")), "completedManifest").
				contains("\"state\": \"completed\"");
		}
	}

	/**
	 * Returns the ways in which a runner is stopped: by its server, and by a signal to its process alone, after which
	 * the processes that it started are stopped, as the stop of its server's process tree stops them.
	 *
	 * @return the ways
	 */
	@DataProvider
	public Object[][] runnerStops()
	{
		return new Object[][]{{"server"}, {"signal"}};
	}

	/**
	 * Verifies that a runner that is stopped while its nested session runs stops its harness, but records no end for the
	 * nested session and keeps its home, so that the nested session's harness session can continue.
	 * <p>
	 * Each case starts a fixture JVM and waits for it to publish its child's process ID. Both processes are needed to
	 * check termination alongside the session files that survive it.
	 *
	 * @param stop how the runner is stopped
	 * @throws IOException          if the filesystem operation fails or the runner cannot start
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(dataProvider = "runnerStops", timeOut = 120_000)
	public void stoppedRunnerRecordsNoEnd(String stop) throws IOException, InterruptedException
	{
		// Requirement: R-I12
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			try (Process runner = new ProcessBuilder(ChildJvm.command(List.of("-Djava.io.tmpdir=" + root),
				InterruptedRunnerProcess.class, "runner", root.toString())).
				redirectError(ProcessBuilder.Redirect.INHERIT).start())
			{
				String[] ready = new BufferedReader(new InputStreamReader(runner.getInputStream(), UTF_8)).readLine().
					split(" ");
				Path sessionFolder = Path.of(ready[0]);
				long harnessPid = Long.parseLong(ready[1]);
				if (stop.equals("server"))
					HarnessProcessTermination.stopRunner(runner);
				else
				{
					List<ProcessHandle> tree = runner.descendants().toList();
					runner.destroy();
					runner.waitFor();
					tree.forEach(ProcessHandle::destroy);
				}
				Optional<ProcessHandle> harness = ProcessHandle.of(harnessPid);
				if (harness.isPresent())
					harness.get().onExit().join();

				requireThat(Files.readString(sessionFolder.resolve("control/session.json")), "manifest").
					contains("\"state\": \"running\"").
					contains("\"harness_session_id\": \"" + InterruptedRunnerProcess.HARNESS_SESSION_ID + "\"");
				requireThat(sessionFolder.resolve("home"), "home").isDirectory();
			}
		}
	}

	/**
	 * Creates a manager whose real process checker reads a table of fake processes in place of the operating system's
	 * process table.
	 *
	 * @param jvm       the test's JVM scope, which supplies the lock coordinator
	 * @param root      the absolute owned-results folder
	 * @param clock     the clock used for generated identifiers
	 * @param processes the processes of the table; every other process identifier names no process
	 * @return the manager
	 */
	private static NestedSessionManager manager(TestJvmScope jvm, Path root, Clock clock, FakeProcessHandle... processes)
	{
		return manager(jvm, root, clock, FakeProcessHandle.processes(processes), FakeProcessHandle.table(processes));
	}

	/**
	 * Creates a manager whose real process checker reads the supplied processes in place of the operating system's.
	 *
	 * @param jvm       the test's JVM scope, which supplies the lock coordinator
	 * @param root      the absolute owned-results folder
	 * @param clock     the clock used for generated identifiers
	 * @param processes reports the starts of running processes
	 * @param handles   finds the process with an identifier
	 * @return the manager
	 */
	private static NestedSessionManager manager(TestJvmScope jvm, Path root, Clock clock, HarnessProcesses processes,
		LongFunction<Optional<ProcessHandle>> handles)
	{
		ProcessHandleLiveness liveness = ProcessHandleLivenessSecrets.getProcessHandleLivenessAccess().create(processes,
			handles);
		return NestedSessionManagerSecrets.getNestedSessionManagerAccess().newNestedSessionManager(jvm.fileLocks(), root,
			clock, Yielding.fileReplacer(), liveness);
	}

	/**
	 * Opens a slot as a request server's runner does, with a startup permit that names this test's process as the server.
	 *
	 * @param jvm    the test's JVM scope, which supplies the lock coordinator
	 * @param slot   the slot's results folder
	 * @param slotId the identifier of the slot's nested session
	 * @return the manager of the slot's nested session
	 * @throws IOException if the permit cannot be written or claimed
	 */
	private static NestedSessionManager openPermitted(TestJvmScope jvm, Path slot, String slotId) throws IOException
	{
		long server = ProcessHandle.current().pid();
		String start = HarnessProcesses.system().find(server).flatMap(ProcessDescription::start).orElseThrow();
		String generation = UUID.randomUUID().toString();
		Files.writeString(slot.resolve("startup-permit.json"), jvm.json().createObjectNode().
			put("format_version", 1).put("generation", generation).put("state", "pending").put("manual_resume", false).
			put("broker_pid", server).put("broker_started_at", start).put("runner_pid", 0).
			putNull("runner_started_at").toString());
		return NestedSessionManager.openResultsFolder(jvm.fileLocks(), slot, Clock.systemUTC(), Yielding.fileReplacer(),
			slotId, generation).withFixedSlotId(slotId);
	}

	/**
	 * Replaces the owner process that a nested session's manifest records, standing in for a nested session that another
	 * orchestrator process created.
	 *
	 * @param nestedSession       the nested session
	 * @param pid   the owner's process identifier
	 * @param start the owner's start
	 * @throws IOException if the manifest cannot be read or written
	 */
	private static void recordOwner(NestedSession nestedSession, long pid, String start) throws IOException
	{
		Path manifest = nestedSession.directory().resolve("control/session.json");
		Files.writeString(manifest, Files.readString(manifest).
			replaceFirst("\"owner_pid\": [0-9]+", "\"owner_pid\": " + pid).
			replaceFirst("\"owner_started_at\": (null|\"[^\"]+\")", "\"owner_started_at\": \"" + start + "\""));
	}
}
