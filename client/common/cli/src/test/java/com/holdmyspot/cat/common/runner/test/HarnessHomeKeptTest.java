package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.time.ZoneOffset.UTC;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.port.HostLogin;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.HarnessProcessLiveness;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.ResultsCopy;
import com.holdmyspot.cat.common.runner.SessionSlots;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests that nothing that the runner or the request server does to a nested session's slot changes a harness home of
 * the caller's choice, which a nested session's record names: the session's end, its failure, its retention and
 * resumption, its discard, the reuse of its slot, the cleanup of stale sessions and the copy of its results.
 */
public final class HarnessHomeKeptTest
{
	/**
	 * The harness session that a retained nested session records.
	 */
	private static final String SESSION_ID = "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90";

	/**
	 * Creates the test.
	 */
	public HarnessHomeKeptTest()
	{
	}

	/**
	 * Verifies that a nested session's completion, its runtime pruning, its failure, its deletion and the reuse of its
	 * slot leave every file of the harness home that its record names as it was.
	 *
	 * @throws IOException          if the filesystem operation fails
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I108
	@Test(timeOut = 30_000)
	public void keepsHomeThroughSessionEndAndSlotReuse() throws IOException, InterruptedException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path base = cleanup.add(Files.createTempDirectory("slots-"));
			Path home = harnessHome(cleanup);
			Map<String, String> before = snapshot(home);
			SessionSlots slots = new SessionSlots(base, 1, new NoProcesses());
			SessionSlots.Slot slot = slots.acquire(false);
			NestedSessionManager manager = manager(jvm, slot.root(), Clock.systemUTC()).withFixedSlotId(slot.slotId());
			NestedSession ended = start(manager, home);
			manager.markCompleted(ended);
			manager.pruneRuntime(ended);
			manager.pruneTerminalRuntimes("codex");
			requireThat(snapshot(home), "afterPrune").isEqualTo(before);

			slots.release(slot);
			SessionSlots.Slot reused = slots.acquire(false);
			requireThat(reused, "reused").isEqualTo(slot);
			requireThat(snapshot(home), "afterReuse").isEqualTo(before);

			NestedSessionManager again = manager(jvm, reused.root(), Clock.systemUTC()).
				withFixedSlotId(reused.slotId());
			NestedSession failed = start(again, home);
			again.fail(failed, "the harness stopped");
			again.deleteSession(failed);
			requireThat(snapshot(home), "afterFailureAndDelete").isEqualTo(before);
		}
	}

	/**
	 * Verifies that retaining a slot for a later resume, resuming it and discarding it leave every file of the harness
	 * home as it was.
	 *
	 * @throws IOException          if the filesystem operation fails
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I108
	@Test(timeOut = 30_000)
	public void keepsHomeThroughRetainResumeAndDiscard() throws IOException, InterruptedException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path base = cleanup.add(Files.createTempDirectory("slots-"));
			Path home = harnessHome(cleanup);
			Map<String, String> before = snapshot(home);
			SessionSlots slots = new SessionSlots(base, 1, new NoProcesses());
			SessionSlots.Slot slot = slots.acquire(false);
			NestedSessionManager manager = manager(jvm, slot.root(), Clock.systemUTC()).withFixedSlotId(slot.slotId());
			NestedSession nestedSession = start(manager, home);
			manager.recordHarnessSession(nestedSession, SESSION_ID);
			slots.retain(slot);
			requireThat(snapshot(home), "afterRetain").isEqualTo(before);

			SessionSlots.Slot resumed = slots.acquireRetained(SESSION_ID, "codex").orElseThrow();
			slots.retain(resumed);
			requireThat(snapshot(home), "afterResume").isEqualTo(before);

			requireThat(slots.discard(SESSION_ID), "discarded").isTrue();
			requireThat(Files.isDirectory(slot.root(), LinkOption.NOFOLLOW_LINKS), "slotFolderKept").isTrue();
			try (Stream<Path> contents = Files.list(slot.root()))
			{
				requireThat(contents.findAny().isPresent(), "slotHoldsFiles").isFalse();
			}
			requireThat(snapshot(home), "afterDiscard").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the cleanup of stale nested sessions leaves every file of the harness home that their records name
	 * as it was.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	// Requirement: R-I108
	@Test
	public void keepsHomeWhenCleanupDeletesStaleSessions() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path home = harnessHome(cleanup);
			Map<String, String> before = snapshot(home);
			Clock oldClock = Clock.fixed(Instant.parse("2026-07-20T00:00:00Z"), UTC);
			NestedSessionManager oldManager = manager(jvm, root, oldClock);
			NestedSession nestedSession = start(oldManager, home);
			oldManager.fail(nestedSession, "failed");
			Clock currentClock = Clock.fixed(Instant.parse("2026-07-29T00:00:00Z"), UTC);

			manager(jvm, root, currentClock).deleteStaleSessions(Duration.ofDays(7));

			requireThat(Files.exists(nestedSession.directory()), "sessionFolder").isFalse();
			requireThat(snapshot(home), "afterCleanup").isEqualTo(before);
		}
	}

	/**
	 * Verifies that the copy of a nested session's results, which holds its record of the harness home, neither
	 * changes the folder nor copies anything from it.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	// Requirement: R-I108
	@Test
	public void keepsHomeWhenResultsAreCopied() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-results-"));
			Path home = harnessHome(cleanup);
			Map<String, String> before = snapshot(home);
			NestedSessionManager manager = manager(jvm, root, Clock.systemUTC());
			NestedSession nestedSession = start(manager, home);
			manager.markCompleted(nestedSession);
			Path copy = root.resolveSibling(root.getFileName() + "-copy");
			cleanup.add(copy);

			ResultsCopy.Result copied = ResultsCopy.copy(nestedSession.directory(), copy);

			requireThat(copied.incomplete(), "incomplete").isEmpty();
			requireThat(snapshot(home), "afterCopy").isEqualTo(before);
			try (Stream<Path> files = Files.walk(copy))
			{
				requireThat(files.map(file -> file.getFileName().toString()).toList(), "copiedNames").
					doesNotContain("config.toml").doesNotContain("auth.json");
			}
		}
	}

	/**
	 * Creates a harness home that holds the files of a user's own harness folder.
	 *
	 * @param cleanup removes the folder when the test ends
	 * @return the folder
	 * @throws IOException if the folder cannot be created
	 */
	private static Path harnessHome(TemporaryDirectories cleanup) throws IOException
	{
		Path home = cleanup.add(Files.createTempDirectory("harness-home-"));
		Files.writeString(home.resolve("config.toml"), "model = \"mine\"\n");
		Files.writeString(home.resolve("auth.json"), "{\"login\":\"mine\"}");
		Files.writeString(Files.createDirectories(home.resolve("plugins/cache")).resolve("hook.sh"), "echo hook");
		Files.createDirectories(home.resolve("sessions"));
		return home;
	}

	/**
	 * Creates a manager of a results folder.
	 *
	 * @param jvm   the test's process scope
	 * @param root  the results folder
	 * @param clock the manager's clock
	 * @return the manager
	 */
	private static NestedSessionManager manager(TestJvmScope jvm, Path root, Clock clock)
	{
		return new NestedSessionManager(jvm.fileLocks(), root, clock, Yielding.fileReplacer());
	}

	/**
	 * Creates a nested session whose record names a harness home, as a runner that starts a session in one records it.
	 *
	 * @param manager the manager
	 * @param home    the harness home
	 * @return the nested session
	 * @throws IOException if the nested session cannot be created
	 */
	private static NestedSession start(NestedSessionManager manager, Path home) throws IOException
	{
		NestedSession nestedSession = manager.create("codex");
		Files.writeString(nestedSession.directory().resolve("home/note.txt"), "the session's own file");
		manager.initialize(nestedSession, home.resolveSibling("artifact"), home.resolveSibling("project"),
			"codex_app_server", List.of("codex", "app-server"),
			new AuthenticationEvidence(home, List.of("harness-home"), HostLogin.UNKNOWN));
		return nestedSession;
	}

	/**
	 * Returns the content of every file of a folder, and a marker for every directory.
	 *
	 * @param folder the folder
	 * @return the content by relative path, in path order
	 * @throws IOException if the folder cannot be read
	 */
	private static Map<String, String> snapshot(Path folder) throws IOException
	{
		Map<String, String> entries = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(folder))
		{
			for (Path path : paths.toList())
			{
				String name = folder.relativize(path).toString();
				if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
					entries.put(name, "<directory>");
				else
					entries.put(name, Files.readString(path));
			}
		}
		return entries;
	}

	/**
	 * A liveness in which no recorded process lives.
	 */
	private static final class NoProcesses implements HarnessProcessLiveness
	{
		/**
		 * Creates the liveness.
		 */
		private NoProcesses()
		{
		}

		@Override
		public boolean isAlive(long pid, String start)
		{
			return false;
		}

		@Override
		public boolean terminate(long pid, String start)
		{
			return true;
		}
	}
}
