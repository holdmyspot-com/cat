package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.HarnessProcessResult;
import com.holdmyspot.cat.common.runner.HarnessSessionTranscripts;
import com.holdmyspot.cat.common.runner.LiveNestedSession;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionLock;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness.Turn;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedProcess;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedProcess.InterruptedTurn;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.testng.annotations.Test;

/**
 * Tests {@link LiveNestedSession}.
 */
public final class LiveNestedSessionTest
{
	/**
	 * Creates the test fixture.
	 */
	public LiveNestedSessionTest()
	{
	}
	/**
	 * Verifies multiple turns use one live harness process.
	 *
	 * @throws IOException if a turn fails
	 */
	@Test
	public void sendsTurnsToSameProcess() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			List<String> received = new ArrayList<>();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("one"), Turn.replies("two")), received);
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));
			try (LiveNestedSession session = new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()))
			{
				HarnessProcessResult first = session.sendTurn("first");
				HarnessProcessResult second = session.sendTurn("second");
				requireThat(first, "first").isEqualTo(new HarnessProcessResult(0, "", "", true, "one", List.of("one")));
				requireThat(second, "second").isEqualTo(new HarnessProcessResult(0, "", "", true, "two", List.of("two")));
			}

			requireThat(received, "received").isEqualTo(List.of("first", "second"));
			requireThat(process.isAlive(), "alive").isFalse();
		}
	}

	/**
	 * Verifies repeated closure does not close the owned process more than once. Closing the process copies its session
	 * transcripts, so once the place for the copies is taken by a file, closing the process again would fail.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test
	public void closesOnlyOnce() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-session-"));
			Path copies = directory.resolve("copies");
			ScriptedProcess process = new ScriptedProcess(List.of(), new ArrayList<>(),
				directory.resolve("home/session.jsonl"), new HarnessSessionTranscripts(directory.resolve("home"), copies,
				name -> name.endsWith(".jsonl")));
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));
			try (LiveNestedSession session = new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()))
			{
				closeAndTakeCopiesPlace(session, copies);
			}
		}
	}

	/**
	 * Verifies that when closing the process fails while a turn runs, the session keeps its services and its lock until
	 * the turn has returned, so that no other process takes the lock while the turn still writes.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if a wait is interrupted
	 */
	@Test(timeOut = 10_000)
	public void failedCloseKeepsLockUntilTurnReturns() throws IOException, InterruptedException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-session-"));
			// A file takes the place where the process copies its transcripts, so closing the process fails
			Path copies = Files.writeString(directory.resolve("copies"), "");
			CountDownLatch turnRunning = new CountDownLatch(1);
			// The turn ends only when its thread is interrupted, so closing the process does not end it
			try (ScriptedProcess process = new ScriptedProcess(
				List.of(Turn.blocksUntilInterrupted().announcing(turnRunning)), new ArrayList<>(), InterruptedTurn.IGNORED,
				directory.resolve("home/session.jsonl"), new HarnessSessionTranscripts(directory.resolve("home"), copies,
				name -> name.endsWith(".jsonl")));
				TestHarnessRunnerScope scope = new TestHarnessRunnerScope();
				NestedSessionLock lock = NestedSessionLock.acquire(new FileLocks(),
					Files.createFile(directory.resolve(".lock")));
				LiveNestedSession session = new LiveNestedSession(new NestedSession("harness", "session-1", directory),
					process, scope, lock))
			{
				AtomicReference<IOException> closeFailure = new AtomicReference<>();
				Thread turn = Thread.ofPlatform().unstarted(() ->
				{
					try
					{
						session.sendTurn("Work.");
					}
					catch (IOException _)
					{
						// The interrupt that ends the turn fails it
					}
				});
				Thread closer = Thread.ofPlatform().unstarted(() -> closeRecordingFailure(session, closeFailure));
				try
				{
					turn.start();
					turnRunning.await();
					closer.start();
					// Until close has returned or waits for the turn
					while (closer.getState() != Thread.State.WAITING && closer.getState() != Thread.State.TERMINATED)
						Thread.onSpinWait();

					requireThat(lock.isHeld(), "lockHeldWhileTurnRuns").isTrue();
					requireThat(scope.isClosed(), "scopeClosedWhileTurnRuns").isFalse();
				}
				finally
				{
					turn.interrupt();
					turn.join();
					closer.join();
				}

				requireThat(lock.isHeld(), "lockHeldAfterTurn").isFalse();
				requireThat(scope.isClosed(), "scopeClosedAfterTurn").isTrue();
				requireThat(closeFailure.get(), "closeFailure").isNotNull();
				// Lets the process be closed again when the test releases it
				Files.delete(copies);
			}
		}
	}

	/**
	 * Verifies that a turn which has not started when the session closes does not run, since the session's lock and
	 * services are released.
	 *
	 * @throws IOException if a fixture cannot be created or the session cannot be closed
	 */
	@Test
	public void closedSessionRunsNoTurn() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(), new ArrayList<>()))
		{
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));
			AtomicBoolean ran = new AtomicBoolean();
			FutureTask<Void> turn;
			try (LiveNestedSession session = new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()))
			{
				turn = new FutureTask<>(session.duringTurn(() ->
				{
					ran.set(true);
					return null;
				}));
			}

			// The turn's thread gets to run only now
			turn.run();

			requireThat(ran.get(), "ran").isFalse();
		}
	}

	/**
	 * Closes a session on a thread of its own and records why closing it failed.
	 *
	 * @param session the session
	 * @param failure receives the failure
	 */
	private static void closeRecordingFailure(LiveNestedSession session, AtomicReference<IOException> failure)
	{
		try
		{
			session.close();
		}
		catch (IOException e)
		{
			failure.set(e);
		}
	}

	/**
	 * Closes a session and then puts a file where its process copies its session transcripts, so that closing the
	 * process again would fail.
	 *
	 * @param session the session
	 * @param copies  the directory that receives the copies of the process's session transcripts
	 * @throws IOException if closing the session or replacing the directory fails
	 */
	private static void closeAndTakeCopiesPlace(LiveNestedSession session, Path copies) throws IOException
	{
		session.close();
		Files.delete(copies);
		Files.writeString(copies, "");
	}
}
