package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.runner.CodexProcess;
import com.holdmyspot.cat.codex.runner.CodexProcessTimer;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.HarnessProcessResult;
import com.holdmyspot.cat.common.runner.HarnessSessionTranscripts;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.runner.fakes.test.ServedConversation;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongFunction;
import java.util.stream.Stream;

import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests how {@link CodexProcess} constructs requests and interprets supplied app-server events.
 * {@link FakeHarnessCli} supplies controlled protocol input;
 * these tests do not establish how a live app-server responds.
 */
public final class CodexProcessTest
{
	private static final String ROOT_THREAD = "thread-root";
	private static final String CHILD_THREAD = "thread-child";
	private static final String ROOT_TURN = "turn-root";
	private static final Path PROJECT = Path.of("/project").toAbsolutePath();
	/**
	 * Request lines that the tests play no part in.
	 */
	private static final LongFunction<List<String>> NO_ANSWER = _ -> List.of();
	/**
	 * Creates the test fixture.
	 */
	public CodexProcessTest()
	{
	}

	/**
	 * Verifies that closing a process that keeps session transcripts copies every rollout below the Codex home's
	 * {@code sessions} directory into the rollouts directory, without the other files there.
	 *
	 * @throws IOException if the files cannot be written or read
	 */
	@Test(timeOut = 10_000)
	public void closeKeepsRollouts() throws IOException
	{
		// Requirement: R-I7
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			Path directory = directories.add(Files.createTempDirectory("codex-process-rollouts-"));
			Path day = Files.createDirectories(directory.resolve("home/sessions/2026/10/15"));
			Files.writeString(day.resolve("rollout-2026-10-15T10-00-00-root.jsonl"), "{\"root\":true}\n", UTF_8);
			Files.writeString(day.resolve("notes.txt"), "not a rollout\n", UTF_8);
			Files.writeString(directory.resolve("home/sessions/rollout-child.jsonl"), "{\"child\":true}\n", UTF_8);

			new AppServer(NO_ANSWER, NO_ANSWER).start(directory).close();

			Path rollouts = directory.resolve("rollouts");
			try (Stream<Path> files = Files.list(rollouts))
			{
				requireThat(files.map(file -> file.getFileName().toString()).sorted().toList(), "rollouts").
					isEqualTo(List.of("rollout-2026-10-15T10-00-00-root.jsonl", "rollout-child.jsonl"));
			}
			requireThat(Files.readString(rollouts.resolve("rollout-2026-10-15T10-00-00-root.jsonl"), UTF_8), "root").
				isEqualTo("{\"root\":true}\n");
			requireThat(Files.readString(rollouts.resolve("rollout-child.jsonl"), UTF_8), "child").
				isEqualTo("{\"child\":true}\n");
		}
	}

	/**
	 * Verifies a completed turn publishes the root and child rollouts while the app-server remains alive.
	 *
	 * @throws IOException if the turn or retained rollouts cannot be read
	 */
	@Test(timeOut = 10_000)
	public void publishesRolloutsBeforeTurnReturns() throws IOException
	{
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			Path directory = directories.add(Files.createTempDirectory("codex-process-live-rollouts-"));
			Path sessions = Files.createDirectories(directory.resolve("home/sessions/2026/11/14"));
			Files.writeString(sessions.resolve("rollout-root.jsonl"), "{\"root\":true}\n", UTF_8);
			Path child = Files.createDirectories(sessions.resolve("subagents"));
			Files.writeString(child.resolve("rollout-child.jsonl"), "{\"child\":true}\n", UTF_8);
			AppServer server = new AppServer(id -> List.of(turnStarted(id), agentMessage(ROOT_THREAD, "done"),
				turnCompleted(ROOT_THREAD, ROOT_TURN, "completed")), NO_ANSWER);
			try (CodexProcess process = server.start(directory))
			{
				HarnessProcessResult result = process.sendTurn("Run the trial.");

				requireThat(result.completed(), "completed").isTrue();
				requireThat(server.process.isAlive(), "appServerAlive").isTrue();
				requireThat(Files.readString(directory.resolve("rollouts/rollout-root.jsonl"), UTF_8), "rootRollout").
					isEqualTo("{\"root\":true}\n");
				requireThat(Files.readString(directory.resolve("rollouts/rollout-child.jsonl"), UTF_8), "childRollout").
					isEqualTo("{\"child\":true}\n");
			}
		}
	}

	/**
	 * Verifies later completed turns refresh retained root and child rollout prefixes.
	 *
	 * @throws IOException if a turn or retained rollout cannot be read
	 */
	@Test(timeOut = 10_000)
	public void refreshesCompletedRolloutsOnLaterTurns() throws IOException
	{
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			Path directory = directories.add(Files.createTempDirectory("codex-refresh-rollouts-"));
			Path sessions = Files.createDirectories(directory.resolve("home/sessions/2026/11/14"));
			Path rootRollout = Files.writeString(sessions.resolve("rollout-root.jsonl"), "root-one\nunfinished");
			Path childRollout = Files.createDirectories(sessions.resolve("subagents")).
				resolve("rollout-child.jsonl");
			Files.writeString(childRollout, "child-one\nunfinished");
			AppServer server = new AppServer(id -> List.of(turnStarted(id), agentMessage(ROOT_THREAD, "done"),
				turnCompleted(ROOT_THREAD, ROOT_TURN, "completed")), NO_ANSWER);
			try (CodexProcess process = server.start(directory))
			{
				process.sendTurn("First turn.");
				requireThat(Files.readString(directory.resolve("rollouts/rollout-root.jsonl")), "firstRoot").
					isEqualTo("root-one\n");
				Files.writeString(rootRollout, "-finished\nroot-two\n", java.nio.file.StandardOpenOption.APPEND);
				Files.writeString(childRollout, "-finished\nchild-two\n", java.nio.file.StandardOpenOption.APPEND);

				process.sendTurn("Second turn.");

				requireThat(Files.readString(directory.resolve("rollouts/rollout-root.jsonl")), "secondRoot").
					isEqualTo("root-one\nunfinished-finished\nroot-two\n");
				requireThat(Files.readString(directory.resolve("rollouts/rollout-child.jsonl")), "secondChild").
					isEqualTo("child-one\nunfinished-finished\nchild-two\n");
			}
		}
	}

	/**
	 * Verifies that a turn that completes after the process closed leaves the full rollout copy that closing wrote,
	 * instead of replacing it with the rollout's complete lines.
	 *
	 * @throws IOException if the turn or the retained rollout cannot be read
	 */
	@Test(timeOut = 10_000)
	public void turnCompletingAfterCloseKeepsFullRollout() throws IOException
	{
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			Path directory = directories.add(Files.createTempDirectory("codex-closed-turn-rollouts-"));
			Path sessions = Files.createDirectories(directory.resolve("home/sessions"));
			Files.writeString(sessions.resolve("rollout-root.jsonl"), "complete\nunfinished");
			AppServer server = new AppServer(id -> List.of(turnStarted(id), agentMessage(ROOT_THREAD, "done"),
				turnCompleted(ROOT_THREAD, ROOT_TURN, "completed")), NO_ANSWER);
			try (CodexProcess process = server.start(directory))
			{
				// The listener receives the completion line before the turn copies the rollouts
				process.sendTurn("Run the trial.", line ->
				{
					if (line.contains("turn/completed"))
						closeSession(process);
				});

				requireThat(Files.readString(directory.resolve("rollouts/rollout-root.jsonl")), "rollout").
					isEqualTo("complete\nunfinished");
			}
		}
	}

	/**
	 * Verifies that closing a process whose input pipe broke with unsent bytes, so that closing the input fails too,
	 * still stops a Codex that keeps running, and reports the failure.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 10_000)
	public void closeStopsCodexWithBrokenInput() throws IOException
	{
		AppServer server = new AppServer(NO_ANSWER, NO_ANSWER);
		server.process.outlastTimedWaits();
		try (TemporaryDirectories directories = new TemporaryDirectories();
			CodexProcess process = server.start(directories))
		{
			server.process.breakInput();
			expectThrows(IOException.class, () -> process.sendTurn("Evaluate the evidence."));

			expectThrows(IOException.class, process::close);

			requireThat(server.process.isAlive(), "childAlive").isFalse();
		}
	}

	/**
	 * Verifies that a completed turn fails when a native rollout source is not a directory.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(timeOut = 10_000)
	public void failsTurnWhenRolloutSnapshotCannotBeRead() throws IOException
	{
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			Path directory = directories.add(Files.createTempDirectory("codex-bad-rollout-source-"));
			Files.createDirectories(directory.resolve("home"));
			Path sessions = Files.writeString(directory.resolve("home/sessions"), "not a directory");
			AppServer server = new AppServer(id -> List.of(turnStarted(id), agentMessage(ROOT_THREAD, "done"),
				turnCompleted(ROOT_THREAD, ROOT_TURN, "completed")), NO_ANSWER);
			try (CodexProcess process = server.start(directory))
			{
				IOException failure = expectThrows(IOException.class, () -> process.sendTurn("Run the trial."));
				requireThat(failure.getMessage(), "message").contains(sessions.toString());
				requireThat(server.process.isAlive(), "appServerAlive").isTrue();
			}
		}
	}

	/**
	 * Verifies that closing a process whose Codex home recorded no session still creates the rollouts directory, so
	 * that a session without threads reads as having received no tool results.
	 *
	 * @throws IOException if the directory cannot be created or listed
	 */
	@Test(timeOut = 10_000)
	public void closeWithoutSessionsCreatesRollouts() throws IOException
	{
		// Requirement: R-I7
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			Path directory = directories.add(Files.createTempDirectory("codex-process-rollouts-"));

			new AppServer(NO_ANSWER, NO_ANSWER).start(directory).close();

			try (Stream<Path> files = Files.list(directory.resolve("rollouts")))
			{
				requireThat(files.toList(), "rollouts").isEmpty();
			}
		}
	}

	/**
	 * Verifies that every process starts a persistent thread, so that the nested session's harness session can continue
	 * after its runner ends, and reports the thread as its harness session, while only one that keeps session transcripts
	 * copies the rollout and names it.
	 *
	 * @throws IOException if the process cannot be started or closed
	 */
	@Test(timeOut = 10_000)
	public void keepsEveryThread() throws IOException
	{
		// Requirement: R-I7
		// Requirement: R-I13
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			Path directory = directories.add(Files.createTempDirectory("codex-process-thread-"));
			Files.createDirectories(directory.resolve("home/sessions"));
			Files.writeString(directory.resolve("home/sessions/rollout-root.jsonl"), "{}\n", UTF_8);
			AppServer uncopied = new AppServer(NO_ANSWER, NO_ANSWER);

			try (CodexProcess process = uncopied.start(directory, "", "", false))
			{
				requireThat(process.sessionTranscript().isPresent(), "named").isFalse();
				requireThat(process.harnessSessionId(), "harnessSessionId").isEqualTo(Optional.of(ROOT_THREAD));
			}

			requireThat(uncopied.requests("thread/start").getFirst().has("ephemeral"), "ephemeral").isFalse();
			requireThat(Files.exists(directory.resolve("rollouts")), "copied").isFalse();
			AppServer copied = new AppServer(NO_ANSWER, NO_ANSWER);

			try (CodexProcess process = copied.start(directory, "", "", true))
			{
				requireThat(process.sessionTranscript().orElseThrow(), "rollout").
					isEqualTo(Path.of("/codex-home/sessions/rollout-root.jsonl"));
				requireThat(process.harnessSessionId(), "harnessSessionId").isEqualTo(Optional.of(ROOT_THREAD));
			}

			requireThat(copied.requests("thread/start").getFirst().has("ephemeral"), "ephemeral").isFalse();
			requireThat(Files.exists(directory.resolve("rollouts/rollout-root.jsonl")), "copied").isTrue();
		}
	}

	/**
	 * Verifies that a session that launched a Codex session reads its thread ID from {@code request-session
	 * --session-id} before any turn, the same answer that a Claude Code session gives once its first turn begins, and
	 * that the ID stays available after the conversation ended.
	 *
	 * @throws IOException if the conversation cannot be served
	 */
	@Test(timeOut = 30_000)
	public void givesThreadIdBeforeAnyTurn() throws IOException
	{
		// Requirement: R-I12
		try (TemporaryDirectories directories = new TemporaryDirectories();
			CodexProcess process = new AppServer(NO_ANSWER, NO_ANSWER).start(directories))
		{
			String notReported = "75|the harness has not reported the session ID yet\n";
			try (ServedConversation conversation = ServedConversation.start(directories, process))
			{
				requireThat(conversation.awaitSessionIdOtherThan(notReported), "beforeAnyTurn").
					isEqualTo("0|" + ROOT_THREAD + "\n");
				conversation.send("{\"end\": true}");
				requireThat(conversation.awaitSessionIdOtherThan(notReported), "afterEnd").
					isEqualTo("0|" + ROOT_THREAD + "\n");
			}
		}
	}

	/**
	 * Verifies the turn's assistant response is the text of the root thread's last completed {@code agentMessage},
	 * while its reply contains every root message in order and excludes child messages that complete later.
	 *
	 * @throws IOException if the turn fails
	 */
	@Test(timeOut = 10_000)
	public void repliesWithLastRootAgentMessage() throws IOException
	{
		// Requirement: R-E13
		// Requirement: R-C12
		AppServer server = new AppServer(id -> List.of(turnStarted(id),
			agentMessage(ROOT_THREAD, "I will read the evidence."),
			agentMessage(CHILD_THREAD, "Child finding."),
			agentMessage(ROOT_THREAD, "{\"verdict\":\"fail\"}"),
			agentMessage(CHILD_THREAD, "Child afterthought."),
			turnCompleted(CHILD_THREAD, "turn-child", "completed"),
			turnCompleted(ROOT_THREAD, ROOT_TURN, "completed")), NO_ANSWER);
		try (TemporaryDirectories directories = new TemporaryDirectories();
			CodexProcess process = server.start(directories))
		{
			HarnessProcessResult result = process.sendTurn("Evaluate the evidence.");

			requireThat(result.completed(), "completed").isTrue();
			requireThat(result.assistantResponse(), "assistantResponse").isEqualTo("{\"verdict\":\"fail\"}");
			requireThat(result.assistantMessages(), "assistantMessages").isEqualTo(
				List.of("I will read the evidence.", "{\"verdict\":\"fail\"}"));
		}
	}

	/**
	 * Verifies empty and whitespace-only root messages are skipped while non-blank messages keep their exact text
	 * and order. Event envelopes follow the recorded app-server evidence documented by {@link AppServer}; text
	 * values are controlled inputs.
	 *
	 * @throws IOException if the turn fails
	 */
	@Test(timeOut = 1000)
	public void skipsBlankRootAgentMessages() throws IOException
	{
		AppServer server = new AppServer(id -> List.of(turnStarted(id),
			agentMessage(ROOT_THREAD, " interim "),
			agentMessage(ROOT_THREAD, ""),
			agentMessage(ROOT_THREAD, " \t\n"),
			agentMessage(ROOT_THREAD, "final"),
			agentMessage(ROOT_THREAD, " \t\n"),
			turnCompleted(ROOT_THREAD, ROOT_TURN, "completed")), NO_ANSWER);
		try (TemporaryDirectories directories = new TemporaryDirectories();
			CodexProcess process = server.start(directories))
		{
			HarnessProcessResult result = process.sendTurn("Run the blank-message task.");

			requireThat(result.assistantMessages(), "assistantMessages").isEqualTo(List.of(" interim ", "final"));
			requireThat(result.assistantResponse(), "assistantResponse").isEqualTo("final");
		}
	}

	/**
	 * Verifies that recorded root progress messages before a command and the final response are collected in order.
	 * The recorded thread and turn identifiers are replaced with this fixture's controlled identifiers.
	 *
	 * @throws IOException if the recording cannot be read or the turn fails
	 */
	@Test(timeOut = 1000)
	public void collectsRecordedReplyMessages() throws IOException
	{
		// Requirement: R-C12
		String recording;
		try (InputStream input = CodexProcessTest.class.getResourceAsStream("/optimizer/codex-reply-messages.jsonl"))
		{
			recording = new String(input.readAllBytes(), UTF_8).
				replace("019fe761-2935-72b2-b815-52183463aec8", ROOT_THREAD).
				replace("019fe761-29ef-7180-895a-1c731e998e6d", ROOT_TURN);
		}
		AppServer server = new AppServer(id -> List.of(turnStarted(id), recording), NO_ANSWER);
		try (TemporaryDirectories directories = new TemporaryDirectories();
			CodexProcess process = server.start(directories))
		{
			HarnessProcessResult result = process.sendTurn("Implement the calculator.");

			requireThat(result.assistantMessages(), "assistantMessages").isEqualTo(List.of(
				"I’ll inspect the project’s language and conventions, then add the checkout calculator and run the " +
					"relevant tests.",
				"The repository is a minimal Java 17 project with an existing `CheckoutPriceCalculator` stub. I’ll " +
					"implement a single calculation method using decimal rates (for example, `0.10` for 10%); the " +
					"shipping fee is added after the item discount and before tax.", result.assistantResponse()));
			requireThat(result.assistantResponse(), "assistantResponse").startsWith(
				"Implemented `CheckoutPriceCalculator.calculateTotal()`");
		}
	}

	/**
	 * Verifies that the runner selects its profile through the app-server protocol: the model as
	 * {@code thread/start}'s {@code model} and the reasoning effort as each {@code turn/start}'s {@code effort}.
	 *
	 * @throws IOException if the turn fails
	 */
	@Test(timeOut = 10_000)
	public void selectsTheProfileThroughTheAppServer() throws IOException
	{
		// Requirement: R-E17
		AppServer server = new AppServer(id -> List.of(turnStarted(id),
			agentMessage(ROOT_THREAD, "done"),
			turnCompleted(ROOT_THREAD, ROOT_TURN, "completed")), NO_ANSWER);
		try (TemporaryDirectories directories = new TemporaryDirectories();
			CodexProcess process = server.start(directories, "gpt-5.5", "xhigh"))
		{
			process.sendTurn("Run the trial.");

			requireThat(server.requests("thread/start").getFirst().path("model").asString(""), "model").
				isEqualTo("gpt-5.5");
			requireThat(server.requests("turn/start").getFirst().path("effort").asString(""), "effort").
				isEqualTo("xhigh");
		}
	}

	/**
	 * Verifies that the effort {@code none} reaches Codex as each {@code turn/start}'s explicit {@code effort}
	 * {@code none}, which codex-cli reads as no reasoning, rather than as a turn without an effort, which Codex would
	 * run at its configured default.
	 *
	 * @throws IOException if the turn fails
	 */
	@Test(timeOut = 10_000)
	public void sendsNoneEffortExplicitly() throws IOException
	{
		// Requirement: R-I11
		AppServer server = new AppServer(id -> List.of(turnStarted(id),
			agentMessage(ROOT_THREAD, "done"),
			turnCompleted(ROOT_THREAD, ROOT_TURN, "completed")), NO_ANSWER);
		try (TemporaryDirectories directories = new TemporaryDirectories();
			CodexProcess process = server.start(directories, "gpt-6-plain", "none"))
		{
			process.sendTurn("Run the trial.");

			requireThat(server.requests("turn/start").getFirst().path("effort").asString(""), "effort").
				isEqualTo("none");
		}
	}

	/**
	 * Verifies that a process whose answers follow a schema sends it as each {@code turn/start}'s
	 * {@code outputSchema}, which codex-cli holds the turn's final answer to, and that a process without one sends
	 * none.
	 *
	 * @throws IOException if a turn fails
	 */
	@Test(timeOut = 10_000)
	public void sendsAnswerSchemaWithEachTurn() throws IOException
	{
		// Requirement: R-I220
		String schema = "{\"type\":\"object\",\"properties\":{\"verdict\":{\"type\":\"string\",\"enum\":[\"pass\"]}}," +
			"\"required\":[\"verdict\"],\"additionalProperties\":false}";
		AppServer held = new AppServer(id -> List.of(turnStarted(id),
			agentMessage(ROOT_THREAD, "{\"verdict\":\"pass\"}"),
			turnCompleted(ROOT_THREAD, ROOT_TURN, "completed")), NO_ANSWER);
		try (CodexProcess process = new CodexProcess(held.process, new TestHarnessRunnerScope(), false, null, schema))
		{
			process.initialize(PROJECT, "", "", "");
			process.sendTurn("Give the verdict.");

			JsonMapper json = JsonMapper.builder().build();
			requireThat(held.requests("turn/start").getFirst().path("outputSchema"), "outputSchema").
				isEqualTo(json.readTree(schema));
		}
		AppServer free = new AppServer(id -> List.of(turnStarted(id),
			agentMessage(ROOT_THREAD, "done"),
			turnCompleted(ROOT_THREAD, ROOT_TURN, "completed")), NO_ANSWER);
		try (CodexProcess process = new CodexProcess(free.process, new TestHarnessRunnerScope(), false, null))
		{
			process.initialize(PROJECT, "", "", "");
			process.sendTurn("Run the trial.");

			requireThat(free.requests("turn/start").getFirst().has("outputSchema"), "freeHasSchema").isFalse();
		}
	}

	/**
	 * Verifies that a process that continues a recorded thread asks Codex to resume that thread instead of starting
	 * one, reports the thread that Codex resumed as its session, and runs its turns in it.
	 *
	 * @throws IOException if the turn fails
	 */
	@Test(timeOut = 10_000)
	public void resumesRecordedThread() throws IOException
	{
		AppServer server = new AppServer(id -> List.of(turnStarted(id),
			agentMessage(ROOT_THREAD, "done"),
			turnCompleted(ROOT_THREAD, ROOT_TURN, "completed")), NO_ANSWER);
		try (CodexProcess process = new CodexProcess(server.process, new TestHarnessRunnerScope(), false, null))
		{
			process.resume(PROJECT, ROOT_THREAD, "gpt-5.5", "high");
			process.sendTurn("Continue the trial.");

			requireThat(server.requests("thread/start"), "starts").isEmpty();
			requireThat(server.requests("thread/resume").getFirst().path("threadId").asString(""), "threadId").
				isEqualTo(ROOT_THREAD);
			requireThat(process.harnessSessionId(), "session").isEqualTo(Optional.of(ROOT_THREAD));
			requireThat(server.requests("turn/start").getFirst().path("threadId").asString(""), "turn").
				isEqualTo(ROOT_THREAD);
		}
	}

	/**
	 * Verifies that when Codex refuses to start the thread, the failure reports Codex's own error message.
	 *
	 * @throws IOException if the app-server's process cannot be closed
	 */
	@Test(timeOut = 10_000, expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "Codex app-server did not start the thread: error creating thread: " +
			"fs sandbox helper failed")
	public void reportsThreadStartError() throws IOException
	{
		AppServer server = new AppServer(NO_ANSWER, NO_ANSWER).
			refusingThreadStart("error creating thread: fs sandbox helper failed");
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			server.start(directories).close();
		}
	}

	/**
	 * Verifies that when the app-server ends before it answers {@code initialize}, the failure reports what it printed
	 * on its standard error, which names the cause, such as a launcher that cannot find {@code node}.
	 *
	 * @throws IOException if the app-server's process cannot be closed
	 */
	@Test(timeOut = 10_000, expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = "Codex app-server ended before responding to request 1: " +
			"'node' is not recognized as an internal or external command\\.")
	public void reportsStandardErrorWhenStartupEnds() throws IOException
	{
		AppServer server = new AppServer(NO_ANSWER, NO_ANSWER).
			endingAtStartup("'node' is not recognized as an internal or external command.\r\n");
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			server.start(directories).close();
		}
	}

	/**
	 * Verifies that when the app-server's process ends before it reads the first request, as the bubblewrap around
	 * the app-server does where the system keeps it from mapping the user into a new user namespace, the start fails
	 * with what the process printed on its standard error, so that the runner refuses the session. Writing the request
	 * to the ended process fails with a broken pipe, which does not name the cause. The error text is the one that
	 * bubblewrap 0.9.0 printed on stock ubuntu-24.04.
	 *
	 * @throws IOException if the ended process cannot be closed
	 */
	@Test(timeOut = 10_000)
	public void reportsStandardErrorWhenInputIsClosed() throws IOException
	{
		try (CodexProcess process = new CodexProcess(new EndedChild("bwrap: setting up uid map: Permission denied\n"),
			new TestHarnessRunnerScope(), false, null))
		{
			IOException failure = expectThrows(IOException.class, () -> process.initialize(PROJECT, "", "", ""));

			requireThat(failure.getMessage(), "message").contains("bwrap: setting up uid map: Permission denied");
			requireThat(CodexRunner.refusalOf(failure), "refusal").isInstanceOf(SessionRefusedException.class);
		}
	}

	/**
	 * The read-only inspection returns native hook identity and trust fields after the handshake. An unrelated
	 * notification may contain the request's ID in its payload, while the real response may use whitespace.
	 *
	 * @throws IOException if inspection fails
	 */
	@Test(timeOut = 10_000)
	public void inspectsNativeHooksWithoutCreatingThread() throws IOException
	{
		// Requirement: R-C28
		JsonMapper json = JsonMapper.builder().build();
		JsonNode expected = json.readTree("""
			{"data":[{"cwd":"/project","hooks":[{
				"key":"fixture","currentHash":"exact-synthetic-hash","sourcePath":"/project/.codex/hooks.json",
				"enabled":true,"trustStatus":"untrusted","pluginId":null}]}],"errors":[]}
			""");
		AppServer appServer = new AppServer(NO_ANSWER, NO_ANSWER);
		appServer.hookResult = expected;
		try (CodexProcess process = new CodexProcess(appServer.process, new TestHarnessRunnerScope(), false, null))
		{
			requireThat(process.inspectHooks(PROJECT), "nativeHooks").isEqualTo(expected);
		}
		List<JsonNode> requests = appServer.process.requests().stream().map(json::readTree).toList();
		requireThat(requests.stream().map(request -> request.path("method").asString()).toList(), "requests").
			isEqualTo(List.of("initialize", "initialized", "hooks/list"));
		requireThat(requests.getLast().path("params").path("cwds").path(0).asString(), "directory").
			isEqualTo(PROJECT.toString());
	}

	/**
	 * When Codex does not list hooks by the deadline, the failure reports what Codex printed on its standard error and
	 * each line that it sent in place of an answer, so that the cause can be found without repeating the inspection. The
	 * standard-error text and the request are controlled inputs, and the client does not answer the request. The deadline
	 * passes once the client has read that request, however long reading Codex's output takes.
	 *
	 * @throws IOException if the test process cannot close
	 */
	@Test(timeOut = 10_000)
	public void reportsWhatCodexPrintedWithoutHooks() throws IOException
	{
		AppServer server = new AppServer(NO_ANSWER, NO_ANSWER).ignoringHookList(
			"{\"method\":\"account/chatgptAuthTokens/refresh\",\"id\":7,\"params\":{\"reason\":\"unauthorized\"}}",
			"Read-only file system (os error 30)");
		try (CodexProcess process = new CodexProcess(server.process, new TestHarnessRunnerScope(), false, null))
		{
			IOException failure = expectThrows(IOException.class, () -> process.inspectHooks(PROJECT,
				Duration.ofMillis(200), new ExpiringAfter("account/chatgptAuthTokens/refresh")));

			requireThat(failure.getMessage(), "message").contains("Read-only file system (os error 30)");
			requireThat(failure.getMessage(), "message").contains("account/chatgptAuthTokens/refresh");
			requireThat(failure.getMessage(), "message").contains("id 7");
			requireThat(failure.getMessage(), "message").contains("while waiting for the answer to hooks/list");
		}
	}

	/**
	 * Verifies that what Codex printed on its standard error, and had not been read when the inspection deadline
	 * passed, is part of the failure.
	 *
	 * @throws IOException if the test process cannot close
	 */
	@Test(timeOut = 10_000)
	public void keepsUnreadStandardErrorAtDeadline() throws IOException
	{
		AppServer server = new AppServer(NO_ANSWER, NO_ANSWER).ignoringHookList(
			"{\"method\":\"account/chatgptAuthTokens/refresh\",\"id\":7,\"params\":{}}", "");
		server.process.leaveUnreadError("Read-only file system (os error 30)");
		try (CodexProcess process = new CodexProcess(server.process, new TestHarnessRunnerScope(), false, null))
		{
			IOException failure = expectThrows(IOException.class, () -> process.inspectHooks(PROJECT,
				Duration.ofMillis(200), new ExpiringAfter("account/chatgptAuthTokens/refresh")));

			requireThat(failure.getMessage(), "message").contains("Read-only file system (os error 30)");
		}
	}

	/**
	 * Verifies that an inspection that Codex never answers ends once its deadline passes on the system's clock, and
	 * stops Codex. Codex answers no request, so the failure does not depend on how fast the machine is.
	 *
	 * @throws IOException if the test process cannot close
	 */
	@Test(timeOut = 10_000)
	public void stopsCodexWhenTheRealDeadlinePasses() throws IOException
	{
		FakeHarnessCli codex = new FakeHarnessCli(_ ->
		{
		});
		try (CodexProcess process = new CodexProcess(codex, new TestHarnessRunnerScope(), false, null))
		{
			long start = System.nanoTime();

			IOException failure = expectThrows(IOException.class,
				() -> process.inspectHooks(PROJECT, Duration.ofMillis(50)));

			requireThat(Duration.ofNanos(System.nanoTime() - start), "elapsed").
				isGreaterThanOrEqualTo(Duration.ofMillis(50));
			requireThat(failure.getMessage(), "message").contains("inspection deadline of 50 ms").
				contains("waiting for the answer to initialize");
			requireThat(codex.isAlive(), "codex.isAlive()").isFalse();
		}
	}

	/**
	 * A session that depends on CAT instructions refuses disabled native hooks before creating a thread.
	 *
	 * @throws IOException if the test process cannot close
	 */
	@Test(timeOut = 10_000)
	public void refusesDisabledHookBeforeThread() throws IOException
	{
		JsonMapper json = JsonMapper.builder().build();
		AppServer appServer = new AppServer(NO_ANSWER, NO_ANSWER);
		appServer.hookResult = json.readTree("""
			{"data":[{"hooks":[
				{"key":"cat@cat:hooks/hooks.json:session_start:0:0","enabled":false,"trustStatus":"trusted"}
			]}]}
			""");
		try (CodexProcess process = new CodexProcess(appServer.process, new TestHarnessRunnerScope(), true, null))
		{
			IOException failure = expectThrows(IOException.class, () -> process.initialize(PROJECT, ""));
			requireThat(failure.getMessage(), "disabledHook").contains("session start hook is disabled");
		}
		List<String> methods = appServer.process.requests().stream().map(json::readTree).
			map(request -> request.path("method").asString()).toList();
		requireThat(methods, "requestMethods").isEqualTo(List.of("initialize", "initialized", "hooks/list"));
	}

	/**
	 * Verifies that notifications Codex prints during start-up, such as {@code thread/started}, reach the first
	 * turn's listener ahead of that turn's own lines, that the first turn's archived events are those same lines,
	 * and that a later turn's listener does not receive the start-up notifications again.
	 *
	 * @throws IOException if a turn fails
	 */
	@Test(timeOut = 10_000)
	public void deliversStartupEventsToFirstTurn() throws IOException
	{
		List<Long> turnRequests = new CopyOnWriteArrayList<>();
		LongFunction<List<String>> turnLines = id -> List.of(turnStarted(id), agentMessage(ROOT_THREAD, "done"),
			turnCompleted(ROOT_THREAD, ROOT_TURN, "completed"));
		AppServer server = new AppServer(id ->
		{
			turnRequests.add(id);
			return turnLines.apply(id);
		}, NO_ANSWER).notifyingThreadStarted();
		try (TemporaryDirectories directories = new TemporaryDirectories();
			CodexProcess process = server.start(directories, "gpt-5.5", ""))
		{
			List<String> firstEvents = new ArrayList<>();
			HarnessProcessResult first = process.sendTurn("First task.", firstEvents::add);
			List<String> secondEvents = new ArrayList<>();
			HarnessProcessResult second = process.sendTurn("Second task.", secondEvents::add);

			List<String> expectedFirst = new ArrayList<>();
			expectedFirst.add(threadStarted("gpt-5.5"));
			expectedFirst.addAll(lines(turnLines.apply(turnRequests.get(0))));
			List<String> expectedSecond = lines(turnLines.apply(turnRequests.get(1)));
			requireThat(firstEvents, "firstEvents").isEqualTo(expectedFirst);
			requireThat(first.standardOutput(), "first.standardOutput()").isEqualTo(String.join("\n", expectedFirst) + "\n");
			requireThat(secondEvents, "secondEvents").isEqualTo(expectedSecond);
			requireThat(second.standardOutput(), "second.standardOutput()").
				isEqualTo(String.join("\n", expectedSecond) + "\n");
		}
	}

	/**
	 * Splits printed output into the lines a reader receives.
	 *
	 * @param output output chunks, each holding one or more newline-separated lines
	 * @return the lines in order
	 */
	private static List<String> lines(List<String> output)
	{
		return output.stream().flatMap(chunk -> Stream.of(chunk.split("\n"))).toList();
	}

	/**
	 * Verifies an interrupt during a turn targets the active root turn. Given the supplied {@code interrupted}
	 * completion notification, the adapter classifies the caller-interrupted turn as successful and retains its
	 * progress message.
	 *
	 * @throws IOException          if the turn fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 * @throws ExecutionException   if the turn fails on its own thread
	 * @throws TimeoutException     if the turn does not end after the interruption
	 */
	@Test(timeOut = 10_000)
	public void interruptsActiveTurn() throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-E10
		// Requirement: R-C12
		AppServer server = new AppServer(id -> List.of(turnStarted(id), agentMessage(ROOT_THREAD, "Working on it.")),
			id -> List.of(response(id), turnCompleted(ROOT_THREAD, ROOT_TURN, "interrupted")));
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			Path directory = directories.add(Files.createTempDirectory("codex-interrupt-rollouts-"));
			Path sessions = Files.createDirectories(directory.resolve("home/sessions/2026/11/14"));
			Files.writeString(sessions.resolve("rollout-root.jsonl"), "interrupted-progress\n", UTF_8);
			CountDownLatch working = new CountDownLatch(1);
			try (ExecutorService turnThread = Executors.newSingleThreadExecutor();
				CodexProcess process = server.start(directory))
			{
				Future<HarnessProcessResult> turn = turnThread.submit(() -> process.sendTurn("Do the task.", line ->
				{
					if (line.contains("Working on it."))
						working.countDown();
				}));
				working.await();

				process.interrupt();
				HarnessProcessResult result = turn.get(5, TimeUnit.SECONDS);

				requireThat(server.interruptRequests(), "interruptRequests").isEqualTo(List.of(ROOT_THREAD + "/" +
					ROOT_TURN));
				requireThat(result.completed(), "completed").isTrue();
				requireThat(result.exitCode(), "exitCode").isEqualTo(0);
				requireThat(result.assistantMessages(), "assistantMessages").isEqualTo(List.of("Working on it."));
				requireThat(Files.readString(directory.resolve("rollouts/rollout-root.jsonl"), UTF_8), "rollout").
					isEqualTo("interrupted-progress\n");
			}
		}
	}

	/**
	 * Verifies an interrupt that arrives after the turn was requested but before Codex identified the turn is sent
	 * once Codex identifies it.
	 *
	 * @throws IOException          if the turn fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 * @throws ExecutionException   if the turn fails on its own thread
	 * @throws TimeoutException     if the turn does not end after the interruption
	 */
	@Test(timeOut = 10_000)
	public void interruptsTurnBeforeItIsIdentified()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-E10
		AppServer server = new AppServer(NO_ANSWER,
			id -> List.of(response(id), turnCompleted(ROOT_THREAD, ROOT_TURN, "interrupted")));
		try (TemporaryDirectories directories = new TemporaryDirectories();
			ExecutorService turnThread = Executors.newSingleThreadExecutor();
			CodexProcess process = server.start(directories))
		{
			Future<HarnessProcessResult> turn = turnThread.submit(() -> process.sendTurn("Do the task."));
			long turnRequest = server.awaitTurnRequest();

			process.interrupt();
			requireThat(server.interruptRequests(), "interruptRequestsBeforeIdentification").isEmpty();
			server.process.emit(turnStarted(turnRequest));
			HarnessProcessResult result = turn.get(5, TimeUnit.SECONDS);

			requireThat(server.interruptRequests(), "interruptRequests").isEqualTo(List.of(ROOT_THREAD + "/" +
				ROOT_TURN));
			requireThat(result.completed(), "completed").isTrue();
		}
	}

	/**
	 * Verifies an interrupt after a supplied completion notification sends no interrupt request. A subsequent
	 * supplied completion notification is still classified as a completed turn with only that turn's messages.
	 *
	 * @throws IOException if a turn or the interrupt fails
	 */
	@Test(timeOut = 10_000)
	public void ignoresInterruptAfterTurnEnded() throws IOException
	{
		// Requirement: R-E10
		// Requirement: R-C12
		List<String> replies = List.of("First answer.", "Second answer.");
		AtomicInteger nextReply = new AtomicInteger();
		AppServer server = new AppServer(id -> List.of(turnStarted(id),
			agentMessage(ROOT_THREAD, replies.get(nextReply.getAndIncrement())),
			turnCompleted(ROOT_THREAD, ROOT_TURN, "completed")), NO_ANSWER);
		try (TemporaryDirectories directories = new TemporaryDirectories();
			CodexProcess process = server.start(directories))
		{
			process.sendTurn("First task.");

			process.interrupt();

			HarnessProcessResult next = process.sendTurn("Second task.");
			requireThat(server.interruptRequests(), "interruptRequests").isEmpty();
			requireThat(next.completed(), "completed").isTrue();
			requireThat(next.assistantMessages(), "assistantMessages").isEqualTo(List.of("Second answer."));
		}
	}

	/**
	 * Verifies that the bridge sees stdout EOF while the child runs, remains pending while the child is alive, and
	 * reports an incomplete turn with the child's status after its independent exit.
	 *
	 * @throws IOException            if the turn fails
	 * @throws InterruptedException   if waiting for the turn is interrupted
	 * @throws ExecutionException     if processing the turn fails
	 * @throws TimeoutException       if the turn does not finish after the child exits
	 */
	@Test(timeOut = 10_000)
	public void waitsForExitAfterOutputEnds() throws IOException, InterruptedException, ExecutionException,
		TimeoutException
	{
		// Requirement: R-E13
		try (TemporaryDirectories directories = new TemporaryDirectories();
			ExecutorService executor = Executors.newSingleThreadExecutor())
		{
			AppServer server = new AppServer(id -> List.of(turnStarted(id)), NO_ANSWER, 37).
				closingOutputAfterTurnStart();
			try (CodexProcess process = server.start(directories))
			{
				try
				{
					Future<HarnessProcessResult> turn = executor.submit(() -> process.sendTurn("Evaluate the evidence."));
					server.awaitTurnRequest();
					// The bridge waits for the child's exit only once it has seen the output end
					requireThat(server.process.awaitExitWait(Duration.ofSeconds(5)), "exitAwaited").isTrue();
					expectThrows(TimeoutException.class, () -> turn.get(100, TimeUnit.MILLISECONDS));
					requireThat(server.process.isAlive(), "childAliveAfterOutputEnds").isTrue();
					server.process.exit();
					HarnessProcessResult result = turn.get(5, TimeUnit.SECONDS);

					requireThat(result.completed(), "completed").isFalse();
					requireThat(result.standardError(), "standardError").contains("ended before turn completion");
					requireThat(result.exitCode(), "exitCode").isEqualTo(37);
				}
				finally
				{
					server.process.exit();
				}
			}
			finally
			{
				server.process.exit();
			}
		}
	}

	/**
	 * Verifies that a turn fails when Codex closes its standard output and standard error but does not exit.
	 *
	 * @throws IOException            if the process cannot be closed
	 * @throws InterruptedException   if waiting for the turn is interrupted
	 * @throws TimeoutException       if the turn does not finish
	 */
	@Test(timeOut = 10_000)
	public void failsTurnOnClosedOutput() throws IOException, InterruptedException,
		TimeoutException
	{
		try (TemporaryDirectories directories = new TemporaryDirectories();
			ExecutorService executor = Executors.newSingleThreadExecutor())
		{
			AppServer server = new AppServer(id -> List.of(turnStarted(id)), NO_ANSWER);
			// The bridge's wait for the exit reports at once that its limit passed
			server.process.outlastTimedWaits();
			try (CodexProcess process = server.start(directories))
			{
				try
				{
					Future<HarnessProcessResult> turn = executor.submit(() -> process.sendTurn("Evaluate the evidence."));
					server.awaitTurnRequest();
					server.process.closeOutput();
					server.process.closeError();

					ExecutionException failure = expectThrows(ExecutionException.class,
						() -> turn.get(5, TimeUnit.SECONDS));

					requireThat(failure.getCause().getMessage(), "message").isEqualTo(
						"Codex closed its output but did not exit within 10 seconds");
				}
				finally
				{
					server.process.exit();
				}
			}
		}
	}

	/**
	 * Verifies that a request without a deadline fails when Codex closes its standard output before it answers, and
	 * keeps running with its standard error open.
	 *
	 * @throws IOException            if the process cannot be closed
	 * @throws InterruptedException   if waiting for the request is interrupted
	 * @throws TimeoutException       if the request does not finish
	 */
	@Test(timeOut = 10_000)
	public void failsThreadStartOnClosedOutput() throws IOException, InterruptedException,
		TimeoutException
	{
		try (TemporaryDirectories directories = new TemporaryDirectories();
			ExecutorService executor = Executors.newSingleThreadExecutor())
		{
			AppServer server = new AppServer(id -> List.of(turnStarted(id)), NO_ANSWER).closingOutputAtThreadStart();
			try
			{
				Future<CodexProcess> start = executor.submit(() -> server.start(directories));

				ExecutionException failure = expectThrows(ExecutionException.class, () -> start.get(5, TimeUnit.SECONDS));

				requireThat(failure.getCause().getMessage(), "message").startsWith("Codex app-server ended before");
			}
			finally
			{
				server.process.exit();
			}
		}
	}

	/**
	 * Verifies that closing the session while a turn is being read keeps the output that Codex printed before it
	 * exited, even when the thread that reads it has not read it yet.
	 *
	 * @throws IOException            if the process cannot be closed
	 * @throws InterruptedException   if waiting for a thread is interrupted
	 * @throws ExecutionException     if the turn fails
	 * @throws TimeoutException       if the turn does not finish
	 */
	@Test(timeOut = 10_000)
	public void closeKeepsOutputNotReadYet() throws IOException, InterruptedException, ExecutionException,
		TimeoutException
	{
		try (TemporaryDirectories directories = new TemporaryDirectories();
			ExecutorService executor = Executors.newSingleThreadExecutor())
		{
			AppServer server = new AppServer(id -> List.of(turnStarted(id)), NO_ANSWER);
			try (CodexProcess process = server.start(directories))
			{
				Thread closer = Thread.ofPlatform().unstarted(() -> closeSession(process));
				try
				{
					server.process.stallReads();
					Future<HarnessProcessResult> turn = executor.submit(() -> process.sendTurn("Evaluate the evidence."));
					server.awaitTurnRequest();
					server.process.emit(agentMessage(ROOT_THREAD, "done"),
						turnCompleted(ROOT_THREAD, ROOT_TURN, "completed"));
					server.process.exit();
					closer.start();
					// A close that does not wait for the output returns within this time, discarding the output
					closer.join(Duration.ofMillis(50));
					server.process.resumeReads();

					requireThat(turn.get(5, TimeUnit.SECONDS).assistantResponse(), "assistantResponse").isEqualTo("done");
					closer.join();
				}
				finally
				{
					server.process.resumeReads();
				}
			}
		}
	}

	/**
	 * Verifies that closing a session stops a Codex that keeps running after its input closed, once Codex has had its
	 * time to exit by itself.
	 *
	 * @throws IOException            if the process cannot be closed
	 * @throws InterruptedException   if waiting for the close is interrupted
	 * @throws ExecutionException     if the close fails
	 * @throws TimeoutException       if the close does not finish
	 */
	@Test(timeOut = 10_000)
	public void closeStopsCodexThatIgnoresClosedInput()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TemporaryDirectories directories = new TemporaryDirectories();
			ExecutorService executor = Executors.newSingleThreadExecutor())
		{
			AppServer server = new AppServer(id -> List.of(turnStarted(id)), NO_ANSWER);
			server.process.keepRunningWhenInputCloses();
			// The wait for Codex to exit by itself reports at once that its limit passed
			server.process.outlastTimedWaits();
			try (CodexProcess process = server.start(directories))
			{
				try
				{
					Future<?> close = executor.submit(() -> closeSession(process));

					close.get(5, TimeUnit.SECONDS);

					requireThat(server.process.terminationRequests(), "terminationRequests").isEqualTo(1);
					requireThat(server.process.isAlive(), "childAlive").isFalse();
				}
				finally
				{
					server.process.exit();
				}
			}
		}
	}

	/**
	 * Verifies that interrupting a close that waits for Codex to exit stops Codex at once.
	 *
	 * @throws IOException          if the process cannot be started
	 * @throws InterruptedException if waiting for the closing thread is interrupted
	 */
	@Test(timeOut = 10_000)
	public void interruptedCloseStopsCodex() throws IOException, InterruptedException
	{
		try (TemporaryDirectories directories = new TemporaryDirectories())
		{
			AppServer server = new AppServer(id -> List.of(turnStarted(id)), NO_ANSWER);
			server.process.keepRunningWhenInputCloses();
			server.process.ignoreNormalStops();
			AtomicReference<IOException> failure = new AtomicReference<>();
			try (CodexProcess process = server.start(directories))
			{
				Thread closer = Thread.ofPlatform().unstarted(() ->
				{
					Thread.currentThread().interrupt();
					try
					{
						closeSession(process);
					}
					catch (UncheckedIOException e)
					{
						failure.set(e.getCause());
					}
				});
				try
				{
					closer.start();
					closer.join(Duration.ofSeconds(5));

					requireThat(closer.isAlive(), "closing").isFalse();
					requireThat(server.process.isAlive(), "childAlive").isFalse();
					// The request to stop, which the child ignores, and then the forced stop
					requireThat(server.process.terminationRequests(), "terminationRequests").isEqualTo(2);
					requireThat(failure.get(), "failure").isNotNull();
				}
				finally
				{
					server.process.exit();
				}
			}
		}
	}

	/**
	 * Verifies that a session gives Codex time to exit by itself before stopping it: a Codex that exits some time after
	 * its input closed is not asked to stop.
	 *
	 * @throws IOException          if the process cannot be started
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if the close fails
	 * @throws TimeoutException     if the close does not finish
	 */
	@Test(timeOut = 10_000)
	public void closeLetsCodexExitByItself()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TemporaryDirectories directories = new TemporaryDirectories();
			ExecutorService executor = Executors.newSingleThreadExecutor())
		{
			AppServer server = new AppServer(id -> List.of(turnStarted(id)), NO_ANSWER);
			server.process.keepRunningWhenInputCloses();
			try (CodexProcess process = server.start(directories))
			{
				try
				{
					Future<?> close = executor.submit(() -> closeSession(process));
					requireThat(server.process.awaitExitWait(Duration.ofSeconds(5)), "waiting").isTrue();

					server.process.exit();
					close.get(5, TimeUnit.SECONDS);

					requireThat(server.process.terminationRequests(), "terminationRequests").isEqualTo(0);
				}
				finally
				{
					server.process.exit();
				}
			}
		}
	}

	/**
	 * Verifies that closing a session stops a Codex that stopped reading its input while a turn request waits to be
	 * written, instead of waiting for the write.
	 *
	 * @throws IOException          if the process cannot be started
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if the close fails
	 * @throws TimeoutException     if the close does not finish
	 */
	@Test(timeOut = 10_000)
	public void closeEndsBlockedTurnRequest()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (ExecutorService executor = Executors.newFixedThreadPool(2))
		{
			AppServer server = new AppServer(id -> List.of(turnStarted(id)), NO_ANSWER);
			try (CodexProcess process = new CodexProcess(server.process, new TestHarnessRunnerScope(), false, null, null,
				Duration.ofMillis(20)))
			{
				process.initialize(PROJECT, "", "", "");
				try
				{
					server.process.keepRunningWhenInputCloses();
					server.process.stallInput();
					Future<HarnessProcessResult> turn = executor.submit(() -> process.sendTurn("Evaluate the evidence."));
					requireThat(server.process.awaitStalledInput(Duration.ofSeconds(5)), "writing").isTrue();

					executor.submit(() -> closeSession(process)).get(5, TimeUnit.SECONDS);

					requireThat(server.process.isAlive(), "childAlive").isFalse();
					expectThrows(ExecutionException.class, () -> turn.get(5, TimeUnit.SECONDS));
				}
				finally
				{
					server.process.exit();
				}
			}
		}
	}

	/**
	 * Verifies that closing a session stops a Codex that never answers the handshake, instead of waiting for the
	 * initialization that waits for the answer.
	 *
	 * @throws IOException          if the process cannot be closed
	 * @throws InterruptedException if a wait is interrupted
	 * @throws ExecutionException   if the close fails
	 * @throws TimeoutException     if the close does not finish
	 */
	@Test(timeOut = 10_000)
	public void closeEndsUnansweredInitialization()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		CountDownLatch requested = new CountDownLatch(1);
		try (FakeHarnessCli codex = new FakeHarnessCli(_ -> requested.countDown());
			ExecutorService executor = Executors.newFixedThreadPool(2);
			CodexProcess process = new CodexProcess(codex, new TestHarnessRunnerScope(), false, null, null,
				Duration.ofMillis(20)))
		{
			codex.keepRunningWhenInputCloses();
			try
			{
				Future<?> initialization = executor.submit(() ->
				{
					process.initialize(PROJECT, "", "", "");
					return null;
				});
				requireThat(requested.await(5, TimeUnit.SECONDS), "requested").isTrue();

				executor.submit(() -> closeSession(process)).get(5, TimeUnit.SECONDS);

				requireThat(codex.isAlive(), "childAlive").isFalse();
				expectThrows(ExecutionException.class, () -> initialization.get(5, TimeUnit.SECONDS));
			}
			finally
			{
				codex.exit();
			}
		}
	}

	/**
	 * Closes a session on a thread of its own, as a caller that stops the session while a turn is read does.
	 *
	 * @param process the session
	 */
	private static void closeSession(CodexProcess process)
	{
		try
		{
			process.close();
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Verifies that when Codex refuses to start a turn, the turn fails at once with Codex's own error message rather
	 * than waiting for a completion that Codex never sends. The error's shape follows the response that codex-cli
	 * 0.160.0 printed for a prompt longer than its input limit.
	 *
	 * @throws IOException if the turn fails
	 */
	@Test(timeOut = 10_000)
	public void reportsTurnStartError() throws IOException
	{
		AppServer server = new AppServer(id -> List.of("{\"error\":{\"code\":-32602,\"data\":{\"input_error_code\":" +
			"\"input_too_large\",\"max_chars\":1048576,\"actual_chars\":1098863},\"message\":\"Input exceeds the " +
			"maximum length of 1048576 characters.\"},\"id\":" + id + "}"), NO_ANSWER);
		try (TemporaryDirectories directories = new TemporaryDirectories();
			CodexProcess process = server.start(directories))
		{
			HarnessProcessResult result = process.sendTurn("Evaluate the evidence.");

			requireThat(result.completed(), "completed").isFalse();
			requireThat(result.standardError(), "standardError").isEqualTo(
				"Codex app-server did not start the turn: Input exceeds the maximum length of 1048576 characters.");
		}
	}

	/**
	 * Returns Codex's answer to a {@code turn/start} request followed by the root turn's start notification.
	 *
	 * @param requestId the {@code turn/start} request's identifier
	 * @return the lines Codex prints
	 */
	private static String turnStarted(long requestId)
	{
		return "{\"id\":" + requestId + ",\"result\":{\"turn\":{\"id\":\"" + ROOT_TURN + "\",\"items\":[]," +
			"\"status\":\"inProgress\",\"error\":null}}}\n{\"method\":\"turn/started\",\"params\":{\"threadId\":\"" +
			ROOT_THREAD + "\",\"turn\":{\"id\":\"" + ROOT_TURN + "\",\"status\":\"inProgress\"}}}";
	}

	/**
	 * Returns the notification that Codex started the root thread. Its fields follow the {@code thread/started}
	 * notification recorded in {@code optimizer/codex-children.jsonl} (codex-cli 0.159.1).
	 *
	 * @param model the model the thread runs
	 * @return the notification line
	 */
	private static String threadStarted(String model)
	{
		return "{\"method\":\"thread/started\",\"params\":{\"thread\":{\"id\":\"" + ROOT_THREAD + "\"," +
			"\"parentThreadId\":null,\"modelProvider\":\"openai\",\"model\":\"" + model + "\"}}}";
	}

	/**
	 * Returns Codex's empty answer to a request.
	 *
	 * @param requestId the request's identifier
	 * @return the response line
	 */
	private static String response(long requestId)
	{
		return "{\"id\":" + requestId + ",\"result\":{}}";
	}

	/**
	 * Returns the notification that a thread completed an assistant message.
	 *
	 * @param threadId the thread that wrote the message
	 * @param text the message
	 * @return the notification line
	 */
	private static String agentMessage(String threadId, String text)
	{
		return "{\"method\":\"item/completed\",\"params\":{\"item\":{\"type\":\"agentMessage\",\"id\":\"msg\"," +
			"\"text\":" + JsonMapper.builder().build().writeValueAsString(text) + "}," +
			"\"threadId\":\"" + threadId + "\",\"turnId\":\"turn\"}}";
	}

	/**
	 * Returns the notification that a thread's turn ended.
	 *
	 * @param threadId the thread
	 * @param turnId the turn
	 * @param status how the turn ended
	 * @return the notification line
	 */
	private static String turnCompleted(String threadId, String turnId, String status)
	{
		return "{\"method\":\"turn/completed\",\"params\":{\"threadId\":\"" + threadId + "\",\"turn\":{\"id\":\"" +
			turnId + "\",\"items\":[],\"status\":\"" + status + "\",\"error\":null}}}";
	}

	/**
	 * Stands in for a child process that has already ended: it printed some text on its standard error and exited
	 * with status 1 without reading its standard input, whose pipe the operating system has therefore closed. A write
	 * to that input fails as a write to a pipe without a reader does, and its standard output is at its end.
	 */
	private static final class EndedChild extends Process
	{
		private final byte[] standardError;

		/**
		 * Creates the child.
		 *
		 * @param standardError the text that the child printed on its standard error
		 */
		private EndedChild(String standardError)
		{
			this.standardError = standardError.getBytes(UTF_8);
		}

		@Override
		public OutputStream getOutputStream()
		{
			return new OutputStream()
			{
				@Override
				public void write(int value) throws IOException
				{
					throw new IOException("Broken pipe");
				}
			};
		}

		@Override
		public InputStream getInputStream()
		{
			return InputStream.nullInputStream();
		}

		@Override
		public InputStream getErrorStream()
		{
			return new ByteArrayInputStream(standardError);
		}

		@Override
		public int waitFor()
		{
			return 1;
		}

		@Override
		public int exitValue()
		{
			return 1;
		}

		@Override
		public boolean isAlive()
		{
			return false;
		}

		@Override
		public void destroy()
		{
		}
	}

	/**
	 * A timer whose time stands still until a selected line of Codex's output is handed out, after which every deadline
	 * has passed.
	 */
	private static final class ExpiringAfter implements CodexProcessTimer
	{
		/**
		 * The longest wait for a line, which only a line that never arrives reaches.
		 */
		private static final Duration LINE_LIMIT = Duration.ofSeconds(5);
		private final String lastLine;
		private boolean expired;

		/**
		 * Creates a timer.
		 *
		 * @param lastLine a part of the line after which the deadline passes
		 */
		private ExpiringAfter(String lastLine)
		{
			this.lastLine = lastLine;
		}

		@Override
		public long nanoTime()
		{
			return 0;
		}

		@Override
		public <E> E poll(BlockingQueue<E> queue, Duration timeout) throws InterruptedException
		{
			if (expired)
				return null;
			E next = queue.poll(LINE_LIMIT.toNanos(), TimeUnit.NANOSECONDS);
			// An entry of the queue holds its line, which its text therefore contains
			expired = String.valueOf(next).contains(lastLine);
			return next;
		}
	}

	/**
	 * Supplies protocol responses to {@link CodexProcess}. Startup, turn-start and interrupt response shapes follow
	 * OpenAI's codex-cli 0.147.0
	 * <a href="https://github.com/openai/codex/blob/rust-v0.147.0/codex-rs/app-server/README.md">app-server README</a>
	 * (Initialization, Lifecycle Overview, and Interrupt an active turn). Notifications retain the fields consumed
	 * by the bridge. Root/child completion fields appear in {@code optimizer/codex-children.jsonl}
	 * (codex-cli 0.159.1); agent-message fields follow that README's Events and Items sections.
	 * Identifiers and message text are controlled test inputs. Withholding a response lets the caller choose when to
	 * deliver it; it makes no claim about harness timing. EOF-before-exit uses {@link FakeHarnessCli}'s generic process
	 * lifecycle model.
	 */
	private final class AppServer
	{
		private final JsonMapper json = JsonMapper.builder().build();
		private final LongFunction<List<String>> onTurnStart;
		private final LongFunction<List<String>> onTurnInterrupt;
		private final FakeHarnessCli process;
		private final CountDownLatch turnRequested = new CountDownLatch(1);
		private volatile long turnRequestId;
		private volatile boolean closesOutputAfterTurnStart;
		private volatile boolean closesOutputAtThreadStart;
		private volatile boolean notifiesThreadStarted;
		private volatile String threadStartError = "";
		private volatile boolean endsAtStartup;
		private volatile JsonNode hookResult;
		private volatile String hookListRequest = "";

		/**
		 * Creates an app-server that has not started.
		 *
		 * @param onTurnStart returns the lines to print for a {@code turn/start} request with the given identifier
		 * @param onTurnInterrupt returns the lines to print for a {@code turn/interrupt} request with the given
		 *   identifier
		 */
		private AppServer(LongFunction<List<String>> onTurnStart, LongFunction<List<String>> onTurnInterrupt)
		{
			this(onTurnStart, onTurnInterrupt, 0);
		}

		/**
		 * Creates an app-server that has not started and will exit with the selected status.
		 *
		 * @param onTurnStart returns the lines to print for a {@code turn/start} request with the given identifier
		 * @param onTurnInterrupt returns the lines to print for a {@code turn/interrupt} request with the given
		 *   identifier
		 * @param exitStatus the terminal process status
		 */
		private AppServer(LongFunction<List<String>> onTurnStart, LongFunction<List<String>> onTurnInterrupt,
			int exitStatus)
		{
			this.onTurnStart = onTurnStart;
			this.onTurnInterrupt = onTurnInterrupt;
			process = new FakeHarnessCli(this::answer, exitStatus);
		}

		/**
		 * Makes the app-server close its stdout after it answers {@code turn/start}, while leaving the process alive.
		 *
		 * @return this app-server
		 */
		private AppServer closingOutputAfterTurnStart()
		{
			closesOutputAfterTurnStart = true;
			return this;
		}

		/**
		 * Makes the app-server close its stdout in place of answering {@code thread/start}, while leaving the process
		 * alive.
		 *
		 * @return this app-server
		 */
		private AppServer closingOutputAtThreadStart()
		{
			closesOutputAtThreadStart = true;
			return this;
		}

		/**
		 * Makes the app-server print a {@code thread/started} notification naming the requested model before it
		 * answers {@code thread/start}.
		 *
		 * @return this app-server
		 */
		private AppServer notifyingThreadStarted()
		{
			notifiesThreadStarted = true;
			return this;
		}

		/**
		 * Makes the app-server answer {@code thread/start} with a JSON-RPC error instead of a thread. The error's shape
		 * follows the response that codex-cli 0.160.0 printed when its sandbox helper could not start.
		 *
		 * @param message the error's message
		 * @return this app-server
		 */
		private AppServer refusingThreadStart(String message)
		{
			threadStartError = message;
			return this;
		}

		/**
		 * Makes the app-server print text on its standard error and end without answering {@code initialize}.
		 *
		 * @param error the text
		 * @return this app-server
		 */
		private AppServer endingAtStartup(String error)
		{
			process.printError(error);
			endsAtStartup = true;
			return this;
		}

		/**
		 * Makes the app-server answer {@code hooks/list} with a request of its own, which a client does not answer, and
		 * print text on its standard error.
		 *
		 * @param request the request line that the app-server prints instead of answering
		 * @param error the text that the app-server prints on its standard error
		 * @return this app-server
		 */
		private AppServer ignoringHookList(String request, String error)
		{
			process.printError(error);
			hookListRequest = request;
			return this;
		}

		/**
		 * Starts a runner process over this app-server, whose Codex home and rollouts directory lie in a new temporary
		 * directory, and creates its root thread.
		 *
		 * @param directories removes the new directory when it closes
		 * @return the initialized runner process
		 * @throws IOException if initialization fails
		 */
		private CodexProcess start(TemporaryDirectories directories) throws IOException
		{
			return start(directories, "", "");
		}

		/**
		 * Starts a runner process over this app-server under a profile, whose Codex home and rollouts directory lie in a
		 * new temporary directory, and creates its root thread.
		 *
		 * @param directories removes the new directory when it closes
		 * @param model the model to select, or empty for Codex's default
		 * @param effort the reasoning effort to select, or empty for Codex's default
		 * @return the initialized runner process
		 * @throws IOException if initialization fails
		 */
		private CodexProcess start(TemporaryDirectories directories, String model, String effort) throws IOException
		{
			return start(directories.add(Files.createTempDirectory("codex-process-")), model, effort);
		}

		/**
		 * Starts a runner process over this app-server, whose Codex home and rollouts directory are the {@code home}
		 * and {@code rollouts} directories of a directory, and creates its root thread.
		 *
		 * @param directory the directory
		 * @return the initialized runner process
		 * @throws IOException if initialization fails
		 */
		private CodexProcess start(Path directory) throws IOException
		{
			return start(directory, "", "");
		}

		/**
		 * Starts a runner process over this app-server under a profile, whose Codex home and rollouts directory are
		 * the {@code home} and {@code rollouts} directories of a directory, and creates its root thread.
		 *
		 * @param directory the directory
		 * @param model the model to select, or empty for Codex's default
		 * @param effort the reasoning effort to select, or empty for Codex's default
		 * @return the initialized runner process
		 * @throws IOException if initialization fails
		 */
		private CodexProcess start(Path directory, String model, String effort) throws IOException
		{
			return start(directory, model, effort, true);
		}

		/**
		 * Starts a runner process over this app-server, whose Codex home and rollouts directory are the {@code home}
		 * and {@code rollouts} directories of a directory, and creates its root thread.
		 *
		 * @param directory the directory
		 * @param model the model to select, or empty for Codex's default
		 * @param effort the reasoning effort to select, or empty for Codex's default
		 * @param sessionTranscripts whether the process keeps the rollouts of its threads
		 * @return the initialized runner process
		 * @throws IOException if initialization fails
		 */
		private CodexProcess start(Path directory, String model, String effort, boolean sessionTranscripts)
			throws IOException
		{
			HarnessSessionTranscripts transcripts = null;
			if (sessionTranscripts)
				transcripts = CodexProcess.rollouts(directory.resolve("home"), directory.resolve("rollouts"));
			CodexProcess result = new CodexProcess(process, new TestHarnessRunnerScope(), false, transcripts);
			result.initialize(PROJECT, model, "", effort);
			return result;
		}

		/**
		 * Returns the requests received so far that call a method.
		 *
		 * @param method the method
		 * @return each request's parameters
		 */
		private List<JsonNode> requests(String method)
		{
			return process.requests().stream().map(json::readTree).
				filter(request -> request.path("method").asString("").equals(method)).
				map(request -> request.path("params")).
				toList();
		}

		/**
		 * Waits for the first {@code turn/start} request.
		 *
		 * @return the request's identifier
		 * @throws InterruptedException if the wait is interrupted
		 */
		private long awaitTurnRequest() throws InterruptedException
		{
			turnRequested.await();
			return turnRequestId;
		}

		/**
		 * Returns the {@code turn/interrupt} requests received so far.
		 *
		 * @return each request's thread and turn, as {@code thread/turn}
		 */
		private List<String> interruptRequests()
		{
			return process.requests().stream().map(json::readTree).
				filter(request -> request.path("method").asString("").equals("turn/interrupt")).
				map(request -> request.path("params").path("threadId").asString() + "/" +
					request.path("params").path("turnId").asString()).
				toList();
		}

		/**
		 * Answers one request that the runner wrote.
		 *
		 * @param line the request line
		 */
		private void answer(String line)
		{
			JsonNode request = json.readTree(line);
			long id = request.path("id").asLong(0);
			switch (request.path("method").asString(""))
			{
				case "initialize" ->
				{
					if (endsAtStartup)
					{
						process.exit();
						return;
					}
					process.emit("{\"id\":" + id + ",\"result\":{\"userAgent\":\"codex/0.147.0\"," +
						"\"codexHome\":\"/codex-home\",\"platformFamily\":\"unix\",\"platformOs\":\"linux\"}}");
				}
				case "thread/start" ->
				{
					if (closesOutputAtThreadStart)
						process.closeOutput();
					else if (threadStartError.isEmpty())
					{
						if (notifiesThreadStarted)
							process.emit(threadStarted(request.path("params").path("model").asString("")));
						process.emit("{\"id\":" + id + ",\"result\":{\"thread\":{\"id\":\"" + ROOT_THREAD +
							"\",\"path\":\"/codex-home/sessions/rollout-root.jsonl\"}}}");
					}
					else
					{
						process.emit("{\"error\":{\"code\":-32603,\"message\":" + json.writeValueAsString(threadStartError) +
							"},\"id\":" + id + "}");
					}
				}
				case "thread/resume" ->
				{
					process.emit("{\"id\":" + id + ",\"result\":{\"thread\":{\"id\":" +
						json.writeValueAsString(request.path("params").path("threadId").asString("")) +
						",\"path\":\"/codex-home/sessions/rollout-root.jsonl\"}}}");
				}
				case "hooks/list" ->
				{
					if (hookListRequest.isEmpty())
					{
						process.emit("{\"method\":\"hooks/updated\",\"params\":{\"id\":" + id + "}}",
							"{\"result\":" + hookResult + ",\"id\" : " + id + "}");
					}
					else
						process.emit(hookListRequest);
				}
				case "turn/start" ->
				{
					turnRequestId = id;
					process.emit(onTurnStart.apply(id).toArray(String[]::new));
					if (closesOutputAfterTurnStart)
						process.closeOutput();
					turnRequested.countDown();
				}
				case "turn/interrupt" -> process.emit(onTurnInterrupt.apply(id).toArray(String[]::new));
				default ->
				{
				}
			}
		}
	}
}
