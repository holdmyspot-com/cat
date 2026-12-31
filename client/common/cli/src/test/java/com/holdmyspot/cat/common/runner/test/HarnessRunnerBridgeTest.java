package com.holdmyspot.cat.common.runner.test;


import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Stream;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitWorkTrees;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.CatDenials;
import com.holdmyspot.cat.common.runner.Conversation;
import com.holdmyspot.cat.common.runner.HarnessProcess;
import com.holdmyspot.cat.common.runner.HarnessProcessResult;
import com.holdmyspot.cat.common.runner.HarnessRunnerBridge;
import com.holdmyspot.cat.common.runner.AbstractHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessSessionTranscripts;
import com.holdmyspot.cat.common.runner.HeartbeatTicker;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.LiveNestedSession;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionLock;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.NestedSessionReceipt;
import com.holdmyspot.cat.common.runner.RequestedSessionStarter;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.TurnMode;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.runner.fakes.test.ManualTicker;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness.Turn;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedProcess;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedProcess.InterruptedTurn;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.testng.Assert.expectThrows;

/**
 * Tests {@link HarnessRunnerBridge}.
 */
public final class HarnessRunnerBridgeTest
{
	/**
	 * The harness session that an interrupted nested session records.
	 */
	private static final String RESUMED_SESSION = "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90";
	/**
	 * The record that starts a turn.
	 */
	private static final String TURN = "{\"type\":\"turn\",\"prompt\":\"first\"}\n";
	/**
	 * The record that interrupts the turn in progress.
	 */
	private static final String INTERRUPT = "{\"type\":\"interrupt\"}\n";
	/**
	 * The record that completes the session.
	 */
	private static final String COMPLETE = "{\"type\":\"complete\"}\n";
	/**
	 * Creates the test fixture.
	 */
	public HarnessRunnerBridgeTest()
	{
	}

	/**
	 * How a bridge receives a launch's turns.
	 */
	public enum LaunchForm
	{
		/**
		 * The turns arrive on the runner's input.
		 */
		ONE_SHOT,
		/**
		 * The turns arrive in a conversation folder.
		 */
		CONVERSATION
	}

	/**
	 * Verifies two turns share one live harness process until explicit completion.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void keepsOneHarnessProcessForMultipleTurns() throws IOException
	{
		List<String> received = new CopyOnWriteArrayList<>();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("one", "harness event"),
				Turn.replies("two", "harness event")), received);
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
				"{\"type\":\"turn\",\"prompt\":\"second\"}\n{\"type\":\"complete\"}\n"))
		{
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));
			StringWriter output = new StringWriter();

			NestedSession result = HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process,
				new TestHarnessRunnerScope()), input, output);

			requireThat(received, "received").isEqualTo(List.of("first", "second"));
			requireThat(process.isAlive(), "alive").isFalse();
			requireThat(result, "result").isEqualTo(nestedSession);
			requireThat(output.toString(), "output").contains("\"type\":\"started\"").
				contains("\"type\":\"harness_event\"").contains("\"type\":\"turn_completed\"").
				contains("\"type\":\"session_id\"").contains("\"type\":\"completed\"");
			requireThat(output.toString().lines().count(), "lineCount").isEqualTo(7L);
			requireThat(output.toString(), "output").doesNotContain("\"events\":");
		}
	}

	/**
	 * Verifies the managed runner records turn progress before the harness starts and publishes the exact completed
	 * response with a ready checkpoint before the client receives it.
	 *
	 * @throws IOException if the bridge or checkpoint persistence fails
	 */
	// Requirement: R-C12
	@Test
	public void checkpointPrecedesTurnReply() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		JsonMapper json = JsonMapper.builder().build();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"task\"}\n" +
				"{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession nestedSession = manager.create("harness");
			Path checkpoint = nestedSession.directory().resolve("control/turn-checkpoint.json");
			Path reply = nestedSession.directory().resolve("artifacts/turn-1.reply.json");
			Turn turn = Turn.replies(List.of("interim", "final")).withCheckpoint(_ ->
			{
				JsonNode progress = json.readTree(Files.readString(checkpoint));
				requireThat(progress.path("format_version").asInt(), "formatVersion").isEqualTo(1);
				requireThat(progress.path("turn_number").asInt(), "turnNumber").isEqualTo(1);
				requireThat(progress.path("state").asString(), "state").isEqualTo("turn_in_progress");
			});
		try (ScriptedProcess process = new ScriptedProcess(List.of(turn), new ArrayList<>());
			Writer output = new CheckpointWriter(json, checkpoint, reply))
			{
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process,
					new TestHarnessRunnerScope()), manager, input, output);
			}
		}
	}

	/**
	 * Verifies that selecting a fixed slot without a broker startup permit cannot suspend it.
	 *
	 * @throws IOException if the fixture fails
	 */
	@Test
	public void refusesSuspensionWithoutBrokerStartup() throws IOException
	{
		// Requirement: R-L16
		JsonMapper json = JsonMapper.builder().build();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("proposed", "proposal event")),
				new ArrayList<>());
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"derive\"}\n" +
				"{\"type\":\"suspend\",\"completed_turns\":1}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession nested = manager.create("harness");
			Files.createDirectories(nested.directory().resolve("project"));
			Files.createDirectories(nested.directory().resolve("initial-project"));
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", null, null, true, false, 1, List.of(), List.of(), null, List.of(), 0,
				null, 0, null, null, null, null, root.resolve("turn-copy"), false, "s-1", null);
			StringWriter output = new StringWriter();

			IOException failure = expectThrows(IOException.class, () -> HarnessRunnerBridge.serve(
				() -> new LiveNestedSession(nested, process, new TestHarnessRunnerScope()), manager, options, json,
				Yielding.fileReplacer(), input, output));

			requireThat(process.isAlive(), "alive").isFalse();
			requireThat(failure.getMessage(), "message").contains("requires a managed slot");
			requireThat(output.toString(), "output").doesNotContain("\"type\":\"suspended\"");
		}
	}

	/**
	 * Verifies a provider failure before turn output is written leaves the managed checkpoint in progress.
	 *
	 * @throws IOException if the bridge or checkpoint read fails
	 */
	// Requirement: R-C12
	@Test
	public void providerFailureCheckpoint() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.rejected()), new ArrayList<>());
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"task\"}\n" +
				"{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession nestedSession = manager.create("harness");
			Path checkpoint = nestedSession.directory().resolve("control/turn-checkpoint.json");
			try
			{
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process,
					new TestHarnessRunnerScope()), manager, input, new StringWriter());
				throw new AssertionError("Expected the harness to reject the turn");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("rejected the turn");
			}

			JsonNode saved = JsonMapper.builder().build().readTree(Files.readString(checkpoint));
			requireThat(saved.path("turn_number").asInt(), "turnNumber").isEqualTo(1);
			requireThat(saved.path("state").asString(), "state").isEqualTo("turn_in_progress");
		}
	}

	/**
	 * Verifies an interrupted turn that fails in the provider leaves its managed checkpoint in progress.
	 *
	 * @throws IOException if the bridge or checkpoint read fails
	 */
	// Requirement: R-C12
	@Test(timeOut = 10_000)
	public void interruptedTurnCheckpoint() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.blocksUntilInterrupted()), new ArrayList<>(),
				InterruptedTurn.FAILS);
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"task\"}\n" +
				"{\"type\":\"interrupt\"}\n{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession nestedSession = manager.create("harness");
			Path checkpoint = nestedSession.directory().resolve("control/turn-checkpoint.json");

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process,
				new TestHarnessRunnerScope()), manager, input, new StringWriter());

			JsonNode saved = JsonMapper.builder().build().readTree(Files.readString(checkpoint));
			requireThat(saved.path("turn_number").asInt(), "turnNumber").isEqualTo(1);
			requireThat(saved.path("state").asString(), "state").isEqualTo("turn_in_progress");
			JsonNode manifest = JsonMapper.builder().build().readTree(Files.readString(
				nestedSession.directory().resolve("control/session.json")));
			requireThat(manifest.path("turn_number").asInt(), "lastEndedTurn").isEqualTo(1);
		}
	}

	/**
	 * Verifies a native terminal result for an interrupted turn keeps the managed checkpoint in progress while preserving
	 * the bridge's completed-response event.
	 *
	 * @throws IOException if the bridge or checkpoint read fails
	 */
	// Requirement: R-C12
	@Test(timeOut = 10_000)
	public void interruptedResultKeepsCheckpointOpen() throws IOException
	{
		CountDownLatch printed = new CountDownLatch(1);
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.blocksUntilInterrupted("partial").
				announcing(printed)), new ArrayList<>());
			Reader input = new GatedReader("{\"type\":\"turn\",\"prompt\":\"task\"}\n", printed,
				"{\"type\":\"interrupt\"}\n", new CountDownLatch(1), "{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession nestedSession = manager.create("harness");
			Path checkpoint = nestedSession.directory().resolve("control/turn-checkpoint.json");
			Path reply = nestedSession.directory().resolve("artifacts/turn-1.reply.json");
			StringWriter output = new StringWriter();

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process,
				new TestHarnessRunnerScope()), manager, input, output);

			JsonNode saved = JsonMapper.builder().build().readTree(Files.readString(checkpoint));
			requireThat(saved.path("turn_number").asInt(), "turnNumber").isEqualTo(1);
			requireThat(saved.path("state").asString(), "state").isEqualTo("turn_in_progress");
			requireThat(Files.exists(reply), "reply").isFalse();
			JsonNode manifest = JsonMapper.builder().build().readTree(Files.readString(
				nestedSession.directory().resolve("control/session.json")));
			requireThat(manifest.path("turn_number").asInt(), "lastEndedTurn").isEqualTo(1);
			requireThat(output.toString(), "output").contains("\"type\":\"interrupted\"").
				contains("\"type\":\"turn_completed\"").doesNotContain("\"type\":\"turn_failed\"");
		}
	}

	/**
	 * Verifies the harness-neutral transcript retains the exact final assistant response for evaluator consumption.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void recordsFinalAssistantResponse() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("result with an injected \"quote\"")),
				new ArrayList<>());
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"task\"}\n" +
				"{\"type\":\"complete\"}\n"))
		{
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));
			StringWriter output = new StringWriter();

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				input, output);

			requireThat(output.toString(), "output").contains(
				"\"assistant_response\":\"result with an injected \\\"quote\\\"\"");
		}
	}

	/**
	 * Verifies the bridge retains every assistant message in order and keeps the final response distinct.
	 * The supplied list models the text-event order recorded in each harness's assistant-message fixtures.
	 *
	 * @throws IOException if the bridge fails
	 */
	// Requirement: R-C12
	@Test
	public void recordsEveryAssistantMessage() throws IOException
	{
		try (TestHarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies(List.of("interim with a \"quote\"",
				"done"))), new ArrayList<>());
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"task\"}\n" +
				"{\"type\":\"complete\"}\n"))
		{
			Path directory = cleanup.add(Files.createTempDirectory(
				scope.temporaryDirectory(), "cat-session-"));
			NestedSession nestedSession = new NestedSession("harness", "session-1", directory);
			StringWriter output = new StringWriter();

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, scope), input,
				output);

			JsonMapper json = JsonMapper.builder().build();
			JsonNode completed = output.toString().lines().map(json::readTree).
				filter(event -> event.path("type").asString().equals("turn_completed")).findFirst().orElseThrow();
			requireThat(completed.path("assistant_messages").size(), "messageCount").isEqualTo(2);
			requireThat(completed.path("assistant_messages").get(0).asString(), "interim").
				isEqualTo("interim with a \"quote\"");
			requireThat(completed.path("assistant_messages").get(1).asString(), "final").isEqualTo("done");
			requireThat(completed.path("assistant_response").asString(), "assistantResponse").isEqualTo("done");
		}
	}

	/**
	 * Verifies that a completed bridge run is kept, completed, for its results to be copied to the results folder.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void keepsCompletedManagedSession() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(), new ArrayList<>());
			StringReader input = new StringReader("{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				manager, input, new StringWriter());

			requireThat(Files.exists(nestedSession.directory()), "sessionFolder").isTrue();
			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "manifest").
				contains("\"state\": \"completed\"");
		}
	}

	/**
	 * Verifies a bridge can retain its JSONL transcript without a harness-specific output path.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void writesRetainedTranscript() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("done")), new ArrayList<>());
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
				"{\"type\":\"complete\"}\n"))
		{
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));
			Path transcript = cleanup.add(Files.createTempDirectory("cat-bridge-")).resolve("bridge.jsonl");

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				input, transcript);

			requireThat(Files.readString(transcript), "transcript").contains("\"type\":\"started\"").
				contains("\"type\":\"completed\"");
		}
	}

	/**
	 * Supplies each way a bridge receives a launch's turns.
	 *
	 * @return each launch form
	 */
	@DataProvider(name = "launchForms")
	public Object[][] launchForms()
	{
		return new Object[][]
		{
			{LaunchForm.ONE_SHOT},
			{LaunchForm.CONVERSATION}
		};
	}

	/**
	 * Verifies that a launch whose transcript path holds a file replaces that file with its transcript, and writes
	 * nothing into the file itself, which keeps its content under its other name.
	 *
	 * @param form how the bridge receives the launch's turns
	 * @throws IOException if the bridge or fixture I/O fails
	 */
	@Test(dataProvider = "launchForms", timeOut = 10_000)
	public void replacesFileAtTranscriptPath(LaunchForm form) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			Path other = Files.writeString(root.resolve("other.txt"), "kept");
			Path transcript = Files.createLink(root.resolve("transcript.jsonl"), other);

			launchOneTurn(form, root, transcript);

			requireThat(Files.readString(transcript), "transcript").contains("\"type\":\"completed\"");
			requireThat(Files.readString(other), "other").isEqualTo("kept");
		}
	}

	/**
	 * Verifies that a launch whose transcript path is the null device runs its turn and leaves that device in place.
	 *
	 * @param form how the bridge receives the launch's turns
	 * @throws IOException if the bridge or fixture I/O fails
	 */
	@Test(dataProvider = "launchForms", timeOut = 10_000)
	public void discardsTranscriptInNullDevice(LaunchForm form) throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows has no /dev/null");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path nullDevice = Path.of("/dev/null");

			List<String> received = launchOneTurn(form, cleanup.add(Files.createTempDirectory("cat-results-")),
				nullDevice);

			requireThat(received, "received").isEqualTo(List.of("first"));
			requireThat(Files.readAttributes(nullDevice, BasicFileAttributes.class, NOFOLLOW_LINKS).isOther(),
				"isDevice").isTrue();
		}
	}

	/**
	 * Supplies each entry, other than a file, a folder, a link or the null device, that a launch can name.
	 *
	 * @return each kind of entry
	 */
	@DataProvider(name = "specialFiles")
	public Object[][] specialFiles()
	{
		return new Object[][]
		{
			{SpecialFile.OTHER_DEVICE},
			{SpecialFile.PIPE}
		};
	}

	/**
	 * Verifies that a launch writes its transcript to no pipe and to no device other than the null device: it fails
	 * with the refusal of that entry, which stays.
	 *
	 * @param kind what lies at the transcript's path
	 * @throws IOException          if fixture files cannot be created or read
	 * @throws InterruptedException if the thread is interrupted while the fixture is created
	 */
	@Test(dataProvider = "specialFiles", timeOut = 10_000)
	public void writesNoTranscriptToSpecialFile(SpecialFile kind) throws IOException, InterruptedException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows has no device files or named pipes in folders");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			try (SpecialFile.Placed entry = kind.place(root))
			{
				IOException failure = expectThrows(IOException.class,
					() -> launchOneTurn(LaunchForm.ONE_SHOT, root, entry.path()));

				requireThat(failure.getMessage(), "message").isEqualTo("A transcript replaces only a regular file, and " +
					entry.path() + " is neither a regular file nor a folder. Remove it, or name another path.");
				requireThat(Files.readAttributes(entry.path(), BasicFileAttributes.class, NOFOLLOW_LINKS).isOther(),
					"isSpecialFile").isTrue();
			}
		}
	}

	/**
	 * Runs a launch of one turn that names a transcript.
	 *
	 * @param form       how the bridge receives the launch's turns
	 * @param root       the launch's results folder
	 * @param transcript the path that the launch names with {@code --output}
	 * @return each prompt that the harness received
	 * @throws IOException if the bridge or fixture I/O fails
	 */
	private static List<String> launchOneTurn(LaunchForm form, Path root, Path transcript) throws IOException
	{
		List<String> received = new CopyOnWriteArrayList<>();
		try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("done")), received))
		{
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Files.createDirectories(nestedSession.directory().resolve("project"));
			List<String> args = new ArrayList<>(List.of("--artifact", root.resolve("artifact").toString(), "--results",
				root.toString(), "--model", "model-a", "--effort", "effort-a", "--output", transcript.toString()));
			String records = TURN + COMPLETE;
			if (form == LaunchForm.CONVERSATION)
			{
				Path folder = Files.createDirectory(root.resolve("conversation"));
				Files.writeString(folder.resolve("to-child.jsonl"), "{\"turn\": \"first\"}\n{\"end\": true}\n");
				args.addAll(List.of("--conversation", folder.toString()));
				records = "";
			}
			HarnessRunnerOptions options = HarnessRunnerOptions.parse(args.toArray(String[]::new), "harness",
				HarnessTemporaryRoot.of(root));

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				manager, options, JsonMapper.builder().build(), Yielding.fileReplacer(), new StringReader(records),
				new StringWriter());
		}
		return received;
	}

	/**
	 * Supplies whether the first of two launches that name one transcript starts its session.
	 *
	 * @return each outcome of the first launch
	 */
	@DataProvider(name = "firstLaunchStarts")
	public Object[][] firstLaunchStarts()
	{
		return new Object[][]
		{
			{true},
			{false}
		};
	}

	/**
	 * Verifies that a launch can name the transcript that an earlier launch left, whether that launch completed or
	 * ended without a session.
	 *
	 * @param firstStarts {@code true} if the first launch starts its session
	 * @throws IOException if the second launch or fixture I/O fails
	 */
	@Test(dataProvider = "firstLaunchStarts")
	public void rerunsLaunchOverItsTranscript(boolean firstStarts) throws IOException
	{
		JsonMapper json = JsonMapper.builder().build();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess first = new ScriptedProcess(List.of(Turn.replies("one")), new ArrayList<>());
			ScriptedProcess second = new ScriptedProcess(List.of(Turn.replies("two")), new ArrayList<>()))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			Path transcript = root.resolve("transcript.jsonl");
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			HarnessRunnerOptions options = HarnessRunnerOptions.parse(new String[]{"--artifact",
				root.resolve("artifact").toString(), "--results", root.toString(), "--model", "model-a",
				"--effort", "effort-a", "--output", transcript.toString()}, "harness", HarnessTemporaryRoot.of(root));
			if (firstStarts)
			{
				NestedSession nestedSession = manager.create("harness");
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, first, new TestHarnessRunnerScope()),
					manager, options, json, Yielding.fileReplacer(), new StringReader(TURN + COMPLETE), new StringWriter());
			}
			else
			{
				expectThrows(IOException.class, () -> HarnessRunnerBridge.serve(() ->
				{
					throw new IOException("The harness did not start");
				}, manager, options, json, Yielding.fileReplacer(), new StringReader(TURN + COMPLETE),
					new StringWriter()));
			}
			NestedSession nestedSession = manager.create("harness");

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, second, new TestHarnessRunnerScope()),
				manager, options, json, Yielding.fileReplacer(), new StringReader(TURN + COMPLETE), new StringWriter());

			requireThat(Files.readString(transcript), "transcript").contains("\"assistant_response\":\"two\"").
				doesNotContain("\"assistant_response\":\"one\"");
		}
	}

	/**
	 * Supplies what lies where a bridge must create no transcript.
	 *
	 * @return each obstruction
	 */
	@DataProvider(name = "transcriptObstructions")
	public Object[][] transcriptObstructions()
	{
		return Arrays.stream(Obstruction.values()).map(obstruction -> new Object[]{obstruction}).
			toArray(Object[][]::new);
	}

	/**
	 * Verifies that a bridge writes no transcript through a link or in place of a folder, and fails naming that place,
	 * so that what lies there, and what a link leads to, stay as they are.
	 *
	 * @param obstruction what lies where the runner's options put the transcript
	 * @throws IOException if fixture files cannot be created or read
	 */
	@Test(dataProvider = "transcriptObstructions")
	public void writesNoTranscriptThroughLink(Obstruction obstruction) throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("done")), new ArrayList<>());
			StringReader input = new StringReader(TURN + COMPLETE))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			Path other = cleanup.add(Files.createTempDirectory("cat-other-")).resolve("other");
			Path transcript = root.resolve("transcript.jsonl");
			obstruction.place(transcript, other);
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", transcript, null, false, false, 1, List.of(), List.of(), null, List.of(), 0, null, 0, null,
				null, null, null, null, false, null, null);

			IOException failure = expectThrows(IOException.class, () -> HarnessRunnerBridge.serve(
				() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()), manager, options,
				JsonMapper.builder().build(), Yielding.fileReplacer(), input, new StringWriter()));

			requireThat(failure.getMessage(), "message").contains(transcript.toString());
			obstruction.requireUntouched(transcript, other);
		}
	}

	/**
	 * Verifies that a runner that a request server started writes no transcript where a file already lies, and fails
	 * naming that place: the server gave it a response folder that held none, so something else put the file there.
	 *
	 * @throws IOException if fixture files cannot be created or read
	 */
	@Test
	public void keepsFileThatRequestedRunnerFinds() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("done")), new ArrayList<>());
			StringReader input = new StringReader(TURN + COMPLETE))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			Path transcript = Files.writeString(root.resolve("transcript.jsonl"), "kept");
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession nestedSession = manager.create("harness");
			HarnessRunnerOptions options = HarnessRunnerOptions.parse(new String[]{"--artifact",
				root.resolve("artifact").toString(), "--results", root.toString(), "--model", "model-a",
				"--effort", "effort-a", "--output", transcript.toString(), "--slot-id", "s-1"}, "harness",
				HarnessTemporaryRoot.of(root));

			IOException failure = expectThrows(IOException.class, () -> HarnessRunnerBridge.serve(
				() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()), manager, options,
				JsonMapper.builder().build(), Yielding.fileReplacer(), input, new StringWriter()));

			requireThat(failure.getMessage(), "message").contains(transcript.toString());
			requireThat(Files.readString(transcript), "transcript").isEqualTo("kept");
		}
	}

	/**
	 * Verifies that a runner that a request server started writes no transcript to the null device, which no server
	 * names.
	 *
	 * @throws IOException if fixture files cannot be created
	 */
	@Test
	public void refusesNullDeviceToRequestedRunner() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("Windows has no /dev/null");
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("done")), new ArrayList<>());
			StringReader input = new StringReader(TURN + COMPLETE))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession nestedSession = manager.create("harness");
			HarnessRunnerOptions options = HarnessRunnerOptions.parse(new String[]{"--artifact",
				root.resolve("artifact").toString(), "--results", root.toString(), "--model", "model-a",
				"--effort", "effort-a", "--output", "/dev/null", "--slot-id", "s-1"}, "harness",
				HarnessTemporaryRoot.of(root));

			IOException failure = expectThrows(IOException.class, () -> HarnessRunnerBridge.serve(
				() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()), manager, options,
				JsonMapper.builder().build(), Yielding.fileReplacer(), input, new StringWriter()));

			requireThat(failure.getMessage(), "message").isEqualTo("CAT creates the bridge transcript itself, and " +
				"something already lies there: /dev/null");
			requireThat(Files.readAttributes(Path.of("/dev/null"), BasicFileAttributes.class, NOFOLLOW_LINKS).isOther(),
				"isDevice").isTrue();
		}
	}

	/**
	 * Supplies the folders of a turn copy that a link can take the place of.
	 *
	 * @return each folder relative to the turn copy, empty for the turn copy itself
	 */
	@DataProvider(name = "linkedTurnCopyFolders")
	public Object[][] linkedTurnCopyFolders()
	{
		return new Object[][]
		{
			{""},
			{"project"},
			{"artifacts"}
		};
	}

	/**
	 * Verifies that a bridge neither removes nor writes anything through a link in place of its turn copy or of a
	 * folder of it, and fails naming the link.
	 *
	 * @param linked the replaced folder, relative to the turn copy
	 * @throws IOException if fixture files cannot be created or read
	 */
	@Test(dataProvider = "linkedTurnCopyFolders")
	public void copiesNoTurnThroughLink(String linked) throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("done")), new ArrayList<>());
			StringReader input = new StringReader(TURN + COMPLETE))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			Path other = cleanup.add(Files.createTempDirectory("cat-other-"));
			Files.writeString(Files.createDirectory(other.resolve("project")).resolve("keep.txt"), "kept");
			Files.writeString(Files.createDirectory(other.resolve("session-transcripts")).resolve("keep.txt"), "kept");
			Path turnCopy = root.resolve("turn-copy");
			Path link = turnCopy.resolve(linked);
			Files.createDirectories(link.getParent());
			Files.createSymbolicLink(link, other);
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Path project = Files.createDirectories(nestedSession.directory().resolve("project"));
			Files.writeString(project.resolve("first.txt"), "first");
			manager.snapshotProject(nestedSession);
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", null, null, false, false, 1, List.of(), List.of(), null, List.of(), 0, null, 0, null,
				null, null, null, turnCopy, false, null, null);

			IOException failure = expectThrows(IOException.class, () -> HarnessRunnerBridge.serve(
				() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()), manager, options,
				JsonMapper.builder().build(), Yielding.fileReplacer(), input, new StringWriter()));

			requireThat(failure.getMessage(), "message").contains(link.toString());
			try (Stream<Path> paths = Files.walk(other))
			{
				List<String> files = paths.filter(Files::isRegularFile).
					map(path -> other.relativize(path).toString().replace('\\', '/')).sorted().toList();
				requireThat(files, "files").isEqualTo(List.of("project/keep.txt", "session-transcripts/keep.txt"));
			}
		}
	}

	/**
	 * Verifies that a bridge writes its transcript to the output file that the runner's options name, rather than to
	 * the caller's stream, and a receipt that names the retained project and that transcript.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void writesRequestedTranscriptAndReceipt() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("done")), new ArrayList<>());
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
				"{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Path project = Files.createDirectories(nestedSession.directory().resolve("project"));
			Path evidence = cleanup.add(Files.createTempDirectory("cat-evidence-"));
			Path transcript = evidence.resolve("transcript.jsonl");
			Path receipt = evidence.resolve("receipt.json");
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", transcript, receipt, false, false, 1,
				List.of(), List.of(), null, List.of(), 0, null, 0, null, null, null, null, null, false, null, null);
			StringWriter output = new StringWriter();
			JsonMapper json = JsonMapper.builder().build();

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				manager, options, json, Yielding.fileReplacer(), input, output);

			requireThat(output.toString(), "output").isEmpty();
			requireThat(Files.readString(transcript), "transcript").contains("\"type\":\"started\"").
				contains("\"type\":\"completed\"");
			requireThat(NestedSessionReceipt.read(json, receipt, project).retainedProject(), "retainedProject").
				isEqualTo(project);
			requireThat(NestedSessionReceipt.read(json, receipt, project).rawResult(), "rawResult").
				isEqualTo(nestedSession.directory().resolve("artifacts/bridge-transcript.jsonl"));
			requireThat(Files.readString(nestedSession.directory().resolve("artifacts/bridge-transcript.jsonl")),
				"retainedOutput").isEqualTo(Files.readString(transcript));
			Files.delete(transcript);
			requireThat(NestedSessionReceipt.read(json, receipt, project).rawResult(), "relocatedRawResult").
				isEqualTo(nestedSession.directory().resolve("artifacts/bridge-transcript.jsonl"));
		}
	}

	/**
	 * Verifies that a bridge whose options ask to skip ignored files makes the manager's project copy leave them out,
	 * and that a bridge whose options do not ask keeps them.
	 *
	 * @param skip whether the options ask to skip the ignored files
	 * @throws IOException if the bridge or the fixture fails
	 */
	@Test(dataProvider = "skipGitignoredChoices")
	public void optionsChooseIgnoredFileCopy(boolean skip) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("done")), new ArrayList<>());
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
				"{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			Path source = GitWorkTrees.create(cleanup.add(Files.createTempDirectory("cat-source-")));
			Files.writeString(source.resolve(".gitignore"), "build/\n");
			Files.createDirectories(source.resolve("build"));
			Files.writeString(source.resolve("build/out.txt"), "output");
			Files.writeString(source.resolve("Main.java"), "class Main {}");
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), source, root, "model-a",
				"effort-a", null, null, false, false, 1, List.of(), List.of(), null, 0, null, 0, null, null, null,
				null, null, false, null, null, List.of(), null, AuthenticationOptions.DEFAULT, false, null, null, null,
				skip, null, null, Map.of(), CatDenials.NONE);

			HarnessRunnerBridge.serve(() ->
			{
				manager.copyProject(source, nestedSession);
				return new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope());
			}, manager, options, JsonMapper.builder().build(), Yielding.fileReplacer(), input, new StringWriter());

			Path copy = nestedSession.directory().resolve("project");
			requireThat(Files.exists(copy.resolve("build/out.txt")), "ignoredFileCopied").isEqualTo(!skip);
			requireThat(Files.isRegularFile(copy.resolve("Main.java")), "sourceCopied").isTrue();
		}
	}

	/**
	 * Returns whether the options ask to skip the ignored files.
	 *
	 * @return the choices
	 */
	@DataProvider(name = "skipGitignoredChoices")
	public Object[][] skipGitignoredChoices()
	{
		return new Object[][]
			{
				{false},
				{true}
			};
	}

	/**
	 * Verifies that a bridge whose options name a turn copy replaces the copy of the nested session's project and initial
	 * project at the end of each completed turn, before it writes the turn's {@code turn_completed} response.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void copiesProjectAtEndOfEachCompletedTurn() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("one", "harness event"),
				Turn.replies("two", "harness event")), new ArrayList<>());
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
				"{\"type\":\"turn\",\"prompt\":\"second\"}\n{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Path project = Files.createDirectories(nestedSession.directory().resolve("project"));
			Files.writeString(project.resolve("first.txt"), "first");
			manager.snapshotProject(nestedSession);
			Path turnCopy = root.resolve("turn-copy");
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", null, null, false, false, 1, List.of(), List.of(), null, List.of(), 0, null, 0, null,
				null, null, null, turnCopy, false, null, null);
			List<String> copied = new ArrayList<>();
			try (Writer output = new Writer()
			{
				private final StringBuilder line = new StringBuilder();

				@Override
				public void write(char[] characters, int offset, int length) throws IOException
				{
					for (int index = offset; index < offset + length; ++index)
					{
						if (characters[index] != '\n')
						{
							line.append(characters[index]);
							continue;
						}
						if (line.indexOf("\"turn_completed\"") >= 0)
							turnEnded();
						line.setLength(0);
					}
				}

				/**
				 * Records what the copy holds when a turn's completion is written, and then changes the nested session's
				 * project as its next turn would.
				 *
				 * @throws IOException if the copy cannot be read or the project cannot be changed
				 */
				private void turnEnded() throws IOException
				{
					copied.add(Files.exists(turnCopy.resolve("project/first.txt")) + " " +
						Files.exists(turnCopy.resolve("project/second.txt")) + " " +
						Files.exists(turnCopy.resolve("initial-project/first.txt")) + " " +
						Files.exists(turnCopy.resolve("initial-project/second.txt")));
					Files.deleteIfExists(project.resolve("first.txt"));
					Files.writeString(project.resolve("second.txt"), "second");
				}

				@Override
				public void flush()
				{
				}

				@Override
				public void close()
				{
				}
			})
			{
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
					manager, options, JsonMapper.builder().build(), Yielding.fileReplacer(), input, output);
			}

			requireThat(copied, "copied").isEqualTo(List.of("true false true false", "false true true false"));
		}
	}

	/**
	 * Verifies that completed-turn responses follow copies of root and child native transcripts.
	 *
	 * @throws IOException if the bridge or transcript copy fails
	 */
	@Test
	public void copiesTranscriptsBeforeTurnCompletion() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
				"{\"type\":\"turn\",\"prompt\":\"second\"}\n{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Files.createDirectories(nestedSession.directory().resolve("project"));
			manager.snapshotProject(nestedSession);
			Path turnCopy = root.resolve("turn-copy");
			Path rootTranscript = nestedSession.sessionTranscripts().resolve("rollout-root.jsonl");
			Path childTranscript = nestedSession.sessionTranscripts().resolve("rollout-child.jsonl");
			List<String> copies = new ArrayList<>();
			try (ScriptedProcess process = new ScriptedProcess(List.of(
				Turn.replies("reply-1").withCheckpoint(printed ->
				{
					if (printed == 0)
						writeTranscriptSnapshot(rootTranscript, childTranscript, 1);
				}),
				Turn.replies("reply-2").withCheckpoint(printed ->
				{
					if (printed == 0)
						writeTranscriptSnapshot(rootTranscript, childTranscript, 2);
				})), new ArrayList<>()); Writer output = new Writer()
			{
				private final StringBuilder line = new StringBuilder();

				@Override
				public void write(char[] characters, int offset, int length) throws IOException
				{
					for (int index = offset; index < offset + length; index += 1)
					{
						if (characters[index] != '\n')
						{
							line.append(characters[index]);
							continue;
						}
						if (line.indexOf("\"turn_completed\"") >= 0)
						{
							Path copiedRoot = turnCopy.resolve("artifacts/session-transcripts/rollout-root.jsonl");
							Path copiedChild = turnCopy.resolve("artifacts/session-transcripts/rollout-child.jsonl");
							copies.add(readCopyOrMissing(copiedRoot, "missing-root") +
								readCopyOrMissing(copiedChild, "missing-child"));
						}
						line.setLength(0);
					}
				}

				@Override
				public void flush()
				{
				}

				@Override
				public void close()
				{
				}
			})
			{
				HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
					"effort-a", null, null, false, false, 1, List.of(), List.of(), null, List.of(), 0, null, 0,
					null, null, null, null, turnCopy, false, null, null);
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
					manager, options, JsonMapper.builder().build(), Yielding.fileReplacer(), input, output);
			}

				requireThat(copies, "copies").isEqualTo(List.of("root-1\nchild-1\n", "root-2\nchild-2\n"));
			}
		}

	/**
	 * Writes the root and child transcript files for one turn's snapshot.
	 *
	 * @param rootTranscript  the root transcript file
	 * @param childTranscript the child transcript file
	 * @param snapshot        the snapshot number written to both files
	 * @throws IOException if either transcript file cannot be written
	 */
	private static void writeTranscriptSnapshot(Path rootTranscript, Path childTranscript, int snapshot)
		throws IOException
	{
		Files.createDirectories(rootTranscript.getParent());
		Files.createDirectories(childTranscript.getParent());
		Files.writeString(rootTranscript, "root-" + snapshot + "\n");
		Files.writeString(childTranscript, "child-" + snapshot + "\n");
	}

	/**
	 * Verifies that a nested session whose project holds links to targets outside it completes and writes its receipt,
	 * although the session changed a file of the project that a link to a target inside the project leads to, and a
	 * file of the project's own.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void completesSessionWithOutsideLinks() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			LinkedNestedSession fixture = new LinkedNestedSession(cleanup);
			Turn turn = Turn.replies("done").withCheckpoint(printed ->
			{
				if (printed == 0)
				{
					Files.writeString(fixture.project().resolve("docs/guide.md"), "edited through the link");
					Files.writeString(fixture.project().resolve("own.md"), "edited");
				}
			});
			try (ScriptedProcess process = new ScriptedProcess(List.of(turn), new ArrayList<>());
				StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
					"{\"type\":\"complete\"}\n"))
			{
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(fixture.nestedSession(), process,
					new TestHarnessRunnerScope()), fixture.manager(), fixture.options(), JsonMapper.builder().build(),
					Yielding.fileReplacer(), input, new StringWriter());
			}
			requireThat(Files.readString(fixture.project().resolve("shared/guide.md")), "guide").
				isEqualTo("edited through the link");
			requireThat(Files.readString(fixture.nestedSession().directory().resolve("control/session.json")), "manifest").
				contains("\"completed\"");
			requireThat(Files.exists(fixture.receipt()), "receipt").isTrue();
		}
	}

	/**
	 * A managed nested session whose project the runner copied from a project with symbolic links: {@code notes.md} and
	 * {@code tree} lead to a file and a directory outside the project, which the project's links reach as they are,
	 * and {@code docs/guide.md} leads to {@code shared/guide.md} inside it. Its options name a transcript and a
	 * receipt.
	 *
	 * @param manager       the nested session's manager
	 * @param nestedSession the nested session
	 * @param project       the nested session's project
	 * @param options       the runner options
	 * @param receipt       the receipt that the options name
	 */
	private record LinkedNestedSession(NestedSessionManager manager, NestedSession nestedSession, Path project,
		HarnessRunnerOptions options, Path receipt)
	{
		/**
		 * Creates the nested session.
		 *
		 * @param cleanup deletes the nested session's files
		 * @throws IOException if fixture I/O fails
		 */
		LinkedNestedSession(TemporaryDirectories cleanup) throws IOException
		{
			this(cleanup.add(Files.createTempDirectory("cat-linked-session-")));
		}

		/**
		 * Creates the nested session in a directory.
		 *
		 * @param root the directory
		 * @throws IOException if fixture I/O fails
		 */
		private LinkedNestedSession(Path root) throws IOException
		{
			this(new NestedSessionManager(new FileLocks(), root.resolve("results"), Clock.systemUTC(),
				Yielding.fileReplacer()), root);
		}

		/**
		 * Creates the nested session with a manager.
		 *
		 * @param manager the nested session's manager
		 * @param root    the directory
		 * @throws IOException if fixture I/O fails
		 */
		private LinkedNestedSession(NestedSessionManager manager, Path root) throws IOException
		{
			this(manager, root, manager.create("harness"));
		}

		/**
		 * Creates the nested session's project.
		 *
		 * @param manager       the nested session's manager
		 * @param root          the directory
		 * @param nestedSession the nested session
		 * @throws IOException if fixture I/O fails
		 */
		private LinkedNestedSession(NestedSessionManager manager, Path root, NestedSession nestedSession) throws IOException
		{
			this(manager, nestedSession, copy(manager, root, nestedSession),
				new HarnessRunnerOptions(root.resolve("artifact"),
				root.resolve("results"), root, "model-a", "effort-a", root.resolve("evidence/transcript.jsonl"),
				root.resolve("evidence/receipt.json"), false, false, 1, List.of(), List.of(), null, List.of(), 0, null,
				0, null, null, null, null, null, false, null, null), root.resolve("evidence/receipt.json"));
		}

		/**
		 * Copies the source project into the nested session.
		 *
		 * @param manager       the nested session's manager
		 * @param root          the directory
		 * @param nestedSession the nested session
		 * @return the nested session's project
		 * @throws IOException if fixture I/O fails
		 */
		private static Path copy(NestedSessionManager manager, Path root, NestedSession nestedSession) throws IOException
		{
			Path outside = Files.createDirectories(root.resolve("outside/tree"));
			Files.writeString(root.resolve("outside/notes.md"), "notes");
			Files.writeString(outside.resolve("a.md"), "a");
			Path source = Files.createDirectories(root.resolve("source"));
			Files.writeString(Files.createDirectory(source.resolve("shared")).resolve("guide.md"), "guide");
			Files.createSymbolicLink(Files.createDirectory(source.resolve("docs")).resolve("guide.md"),
				Path.of("../shared/guide.md"));
			Files.writeString(source.resolve("own.md"), "own");
			Files.createSymbolicLink(source.resolve("notes.md"), Path.of("../outside/notes.md"));
			Files.createSymbolicLink(source.resolve("tree"), Path.of("../outside/tree"));
			manager.copyProject(source, nestedSession);
			return nestedSession.directory().resolve("project");
		}
	}

	/**
	 * Verifies that a bridge given an input file serves the turns that the file holds, so that a caller that cannot
	 * pipe records to the runner's standard input can name them instead.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void servesTurnsFromInputFile() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		List<String> received = new CopyOnWriteArrayList<>();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("one"), Turn.replies("two")), received);
			StringReader standardInput = new StringReader(""))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Files.createDirectories(nestedSession.directory().resolve("project"));
			Path evidence = cleanup.add(Files.createTempDirectory("cat-evidence-"));
			Path input = Files.writeString(evidence.resolve("turns.jsonl"), "{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
				"{\"type\":\"turn\",\"prompt\":\"second\"}\n{\"type\":\"complete\"}\n");
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", null, null, false, false, 1,
				List.of(), List.of(), null, List.of(), 0, null, 0, input, null, null, null, null, false, null, null);
			StringWriter output = new StringWriter();

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				manager, options, JsonMapper.builder().build(), Yielding.fileReplacer(), standardInput, output);

			requireThat(received, "received").isEqualTo(List.of("first", "second"));
			requireThat(output.toString(), "output").contains("\"type\":\"completed\"");
		}
	}

	/**
	 * Verifies that a runner that serves its session in its own process holds a conversation: the bridge serves the
	 * messages that the asking session appended to {@code to-child.jsonl} as its records, an interrupt ends only the
	 * turn in progress although the harness fails that turn, as Claude Code does, and {@code from-child.jsonl}
	 * receives the bridge's records, a {@code turn_end} line after each turn and an {@code ended} line last.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test(timeOut = 10_000)
	public void holdsConversationInOwnProcess() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		List<String> received = new CopyOnWriteArrayList<>();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.blocksUntilInterrupted(), Turn.replies("two")),
				received, InterruptedTurn.FAILS);
			StringReader standardInput = new StringReader(""))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Files.createDirectories(nestedSession.directory().resolve("project"));
			Path folder = Files.createDirectory(cleanup.add(Files.createTempDirectory("cat-asking-")).
				resolve("conversation"));
			// The asking session may write its messages before it starts the runner
			Files.writeString(folder.resolve("to-child.jsonl"), "{\"turn\": \"first\"}\n{\"interrupt\": true}\n" +
				"{\"turn\": \"second\"}\n{\"end\": true}\n");
			HarnessRunnerOptions options = HarnessRunnerOptions.parse(new String[]{"--artifact",
				root.resolve("artifact").toString(), "--results", root.toString(), "--model", "model-a",
				"--effort", "effort-a", "--conversation", folder.toString()}, "harness",
				HarnessTemporaryRoot.of(root));
			StringWriter output = new StringWriter();

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				manager, options, JsonMapper.builder().build(), Yielding.fileReplacer(), standardInput, output);

			requireThat(received, "received").isEqualTo(List.of("first", "second"));
			JsonMapper json = JsonMapper.builder().build();
			List<String> fromChild = new ArrayList<>();
			for (String line : Files.readAllLines(folder.resolve("from-child.jsonl")))
			{
				String type = json.readTree(line).path("type").asString("");
				if (type.isEmpty())
					fromChild.add(line);
				else if (List.of("interrupted", "turn_failed", "turn_completed", "completed").contains(type))
					fromChild.add(type);
			}
			requireThat(fromChild, "fromChild").isEqualTo(List.of("interrupted", "turn_failed",
				"{\"turn_end\":1,\"status\":\"interrupted\"}", "turn_completed",
				"{\"turn_end\":2,\"status\":\"completed\"}", "completed", "{\"ended\":\"completed\"}"));
			requireThat(output.toString(), "output").contains("\"assistant_response\":\"two\"");
		}
	}

	/**
	 * Verifies that a conversation's folder receives the harness's events in {@code events.jsonl}, whole and in order,
	 * and that {@code from-child.jsonl} holds none of them, only the records that a driving session needs, with each
	 * turn's {@code turn_end} line after the turn's events and its {@code turn_completed} record.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test(timeOut = 10_000)
	public void splitsHarnessEventsIntoOwnFile() throws IOException
	{
		List<String> received = new CopyOnWriteArrayList<>();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("one", "event a", "event b"),
				Turn.replies("two", "event c")), received);
			StringReader standardInput = new StringReader(""))
		{
			Path folder = askingFolder(cleanup,
				"{\"turn\": \"first\"}\n{\"turn\": \"second\"}\n{\"end\": true}\n");

			serveConversation(cleanup, folder, process, standardInput);

			JsonMapper json = JsonMapper.builder().build();
			List<String> events = new ArrayList<>();
			for (String line : Files.readAllLines(folder.resolve(Conversation.EVENTS_FILE)))
			{
				JsonNode record = json.readTree(line);
				requireThat(record.path("type").asString(), "type").isEqualTo("harness_event");
				events.add(record.path("event").asString());
			}
			requireThat(events, "events").isEqualTo(List.of("event a", "event b", "event c"));
			List<String> fromChild = new ArrayList<>();
			for (String line : Files.readAllLines(folder.resolve(Conversation.FROM_CHILD_FILE)))
			{
				String type = json.readTree(line).path("type").asString("");
				requireThat(type, "type").isNotEqualTo("harness_event");
				if (type.equals("turn_completed"))
					fromChild.add(type);
				else if (type.isEmpty())
					fromChild.add(line);
			}
			requireThat(fromChild, "fromChild").isEqualTo(List.of("turn_completed",
				"{\"turn_end\":1,\"status\":\"completed\"}", "turn_completed",
				"{\"turn_end\":2,\"status\":\"completed\"}", "{\"ended\":\"completed\"}"));
		}
	}

	/**
	 * Returns the turns that a harness fails while it keeps running, and the cause that each reports.
	 *
	 * @return pairs of a failing turn and the cause that the turn's failure names
	 */
	@DataProvider(name = "failedTurns")
	public Object[][] failedTurns()
	{
		return new Object[][]
			{
				// Codex reports the failed turn in a result that did not complete, and Claude Code throws
				{Turn.failsAndRuns("You've hit your weekly limit"), "You've hit your weekly limit"},
				{Turn.rejected(), "The harness rejected the turn"}
			};
	}

	/**
	 * Verifies that a conversation stays open after a turn fails while the harness keeps running, as when a usage limit
	 * rejects the turn: the turn ends with the status {@code failed} after a record that names the cause, the next turn
	 * that the asking session sends reaches the same harness session, and the conversation then ends as completed.
	 *
	 * @param failing the turn that the harness fails
	 * @param cause   the cause that the failure names
	 * @throws IOException if the bridge fails
	 */
	@Test(dataProvider = "failedTurns", timeOut = 10_000)
	public void continuesConversationAfterFailedTurn(Turn failing, String cause) throws IOException
	{
		List<String> received = new CopyOnWriteArrayList<>();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(failing, Turn.replies("two")), received);
			StringReader standardInput = new StringReader(""))
		{
			Path folder = askingFolder(cleanup,
				"{\"turn\": \"first\"}\n{\"turn\": \"second\"}\n{\"end\": true}\n");

			serveConversation(cleanup, folder, process, standardInput);

			requireThat(received, "received").isEqualTo(List.of("first", "second"));
			JsonMapper json = JsonMapper.builder().build();
			List<String> fromChild = new ArrayList<>();
			for (String line : Files.readAllLines(folder.resolve("from-child.jsonl")))
			{
				JsonNode record = json.readTree(line);
				String type = record.path("type").asString("");
				if (type.isEmpty())
					fromChild.add(line);
				else if (type.equals("turn_failed"))
				{
					requireThat(record.path("error").asString(), "error").contains(cause);
					fromChild.add(type);
				}
				else if (List.of("turn_completed", "completed").contains(type))
					fromChild.add(type);
			}
			requireThat(fromChild, "fromChild").isEqualTo(List.of("turn_failed",
				"{\"turn_end\":1,\"status\":\"failed\"}", "turn_completed", "{\"turn_end\":2,\"status\":\"completed\"}",
				"completed", "{\"ended\":\"completed\"}"));
		}
	}

	/**
	 * Verifies that ending a conversation whose last turn failed ends it as failed, with the failure of that turn, as
	 * it did before a conversation could continue after a failed turn.
	 *
	 * @throws IOException if the conversation's files cannot be read
	 */
	@Test(timeOut = 10_000)
	public void endsConversationWhoseLastTurnFailed() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.failsAndRuns("usage limit")),
				new CopyOnWriteArrayList<>());
			StringReader standardInput = new StringReader(""))
		{
			Path folder = askingFolder(cleanup, "{\"turn\": \"first\"}\n{\"end\": true}\n");
			try
			{
				serveConversation(cleanup, folder, process, standardInput);
				throw new AssertionError("The conversation ended as completed");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("usage limit");
			}

			List<String> lines = Files.readAllLines(folder.resolve("from-child.jsonl"));
			requireThat(lines.get(lines.size() - 2), "turnEnd").isEqualTo("{\"turn_end\":1,\"status\":\"failed\"}");
			requireThat(lines.getLast(), "last").isEqualTo("{\"ended\":\"failed\"}");
		}
	}

	/**
	 * Verifies that a conversation ends when the harness itself ends during a failed turn, so that no later turn
	 * reaches a harness that is gone.
	 *
	 * @throws IOException if the conversation's files cannot be read
	 */
	@Test(timeOut = 10_000)
	public void endsWhenHarnessEndsInFailedTurn() throws IOException
	{
		List<String> received = new CopyOnWriteArrayList<>();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.exits(143), Turn.replies("two")), received);
			StringReader standardInput = new StringReader(""))
		{
			Path folder = askingFolder(cleanup,
				"{\"turn\": \"first\"}\n{\"turn\": \"second\"}\n{\"end\": true}\n");
			try
			{
				serveConversation(cleanup, folder, process, standardInput);
				throw new AssertionError("The conversation ended as completed");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("exit status 143");
			}

			requireThat(received, "received").isEqualTo(List.of("first"));
			List<String> lines = Files.readAllLines(folder.resolve("from-child.jsonl"));
			requireThat(lines.getLast(), "last").isEqualTo("{\"ended\":\"failed\"}");
		}
	}

	/**
	 * Verifies that a bridge that serves the records of a requested conversation, which its runner marks with
	 * {@code --continue-after-failed-turn}, keeps serving after a turn fails while the harness keeps running, and that
	 * a bridge without the option still fails at the request that follows the failed turn.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test(timeOut = 10_000)
	public void continuesRequestedConversation() throws IOException
	{
		String records = "{\"type\":\"turn\",\"prompt\":\"first\"}\n{\"type\":\"turn\",\"prompt\":\"second\"}\n" +
			"{\"type\":\"complete\"}\n";
		for (boolean continues : List.of(true, false))
		{
			List<String> received = new CopyOnWriteArrayList<>();
			try (TemporaryDirectories cleanup = new TemporaryDirectories();
				ScriptedProcess process = new ScriptedProcess(List.of(Turn.failsAndRuns("usage limit"),
					Turn.replies("two")), received);
				StringReader input = new StringReader(records))
			{
				Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
				NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
					Yielding.fileReplacer());
				NestedSession nestedSession = manager.create("harness");
				Files.createDirectories(nestedSession.directory().resolve("project"));
				List<String> arguments = new ArrayList<>(List.of("--artifact", root.resolve("artifact").toString(),
					"--results", root.toString(), "--model", "model-a", "--effort", "effort-a"));
				if (continues)
					arguments.add("--continue-after-failed-turn");
				HarnessRunnerOptions options = HarnessRunnerOptions.parse(arguments.toArray(String[]::new), "harness",
					HarnessTemporaryRoot.of(root));
				StringWriter output = new StringWriter();

				if (continues)
				{
					HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
						manager, options, JsonMapper.builder().build(), Yielding.fileReplacer(), input, output);

					requireThat(received, "received").isEqualTo(List.of("first", "second"));
					requireThat(output.toString(), "output").contains("\"type\":\"turn_failed\"").
						contains("\"assistant_response\":\"two\"").contains("\"type\":\"completed\"");
				}
				else
				{
					try
					{
						HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
							manager, options, JsonMapper.builder().build(), Yielding.fileReplacer(), input, output);
						throw new AssertionError("The bridge served the turn after the failed turn");
					}
					catch (IOException e)
					{
						requireThat(e.getMessage(), "message").contains("usage limit");
					}
					requireThat(received, "received").isEqualTo(List.of("first"));
				}
			}
		}
	}

	/**
	 * Returns the ways a bridge gets its records, with the purpose of the turns that it sends.
	 *
	 * @return the way, and the purpose
	 */
	@DataProvider
	public static Object[][] turnModes()
	{
		return new Object[][]{{BridgeRecords.CONVERSATION_FOLDER, TurnMode.CONVERSATION},
			{BridgeRecords.REQUESTED_CONVERSATION, TurnMode.CONVERSATION}, {BridgeRecords.INPUT, TurnMode.STANDARD}};
	}

	/**
	 * Where a bridge reads its records.
	 */
	private enum BridgeRecords
	{
		/**
		 * The messages that an asking session appended to a conversation's folder.
		 */
		CONVERSATION_FOLDER,
		/**
		 * The records that a request server writes for a requested conversation, whose runner got
		 * {@code --continue-after-failed-turn}.
		 */
		REQUESTED_CONVERSATION,
		/**
		 * Records of any other bridge, as a trial's.
		 */
		INPUT
	}

	/**
	 * Verifies that the turns of a conversation are sent to the harness as conversation turns, whether the asking
	 * session's messages come from a conversation's folder or from a requested conversation's runner, and that the
	 * turns of any other bridge are standard turns, whose replies a caller evaluators.
	 *
	 * @param records the way the bridge gets its records
	 * @param expected the purpose of the turns that the bridge sends
	 * @throws IOException if the bridge fails
	 */
	@Test(timeOut = 10_000, dataProvider = "turnModes")
	public void sendsTurnsForTheirPurpose(BridgeRecords records, TurnMode expected) throws IOException
	{
		String input = "";
		if (records != BridgeRecords.CONVERSATION_FOLDER)
		{
			input = "{\"type\":\"turn\",\"prompt\":\"first\"}\n{\"type\":\"turn\",\"prompt\":\"second\"}\n" +
				"{\"type\":\"complete\"}\n";
		}
		List<String> received = new CopyOnWriteArrayList<>();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("one"), Turn.replies("two")), received);
			StringReader standardInput = new StringReader(input))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Files.createDirectories(nestedSession.directory().resolve("project"));
			List<String> arguments = new ArrayList<>(List.of("--artifact", root.resolve("artifact").toString(),
				"--results", root.toString(), "--model", "model-a", "--effort", "effort-a"));
			switch (records)
			{
				case CONVERSATION_FOLDER ->
				{
					Path folder = Files.createDirectory(cleanup.add(Files.createTempDirectory("cat-asking-")).
						resolve("conversation"));
					Files.writeString(folder.resolve("to-child.jsonl"),
						"{\"turn\": \"first\"}\n{\"turn\": \"second\"}\n{\"end\": true}\n");
					arguments.addAll(List.of("--conversation", folder.toString()));
				}
				case REQUESTED_CONVERSATION -> arguments.add("--continue-after-failed-turn");
				case INPUT ->
				{
				}
			}
			HarnessRunnerOptions options = HarnessRunnerOptions.parse(arguments.toArray(String[]::new), "harness",
				HarnessTemporaryRoot.of(root));

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				manager, options, JsonMapper.builder().build(), Yielding.fileReplacer(), standardInput, new StringWriter());

			requireThat(received, "received").isEqualTo(List.of("first", "second"));
			requireThat(process.turnModes(), "turnModes").isEqualTo(List.of(expected, expected));
		}
	}

	/**
	 * Verifies that an asking session that ends a conversation while a turn is in progress can still stop the turn:
	 * the {@code interrupt} that follows {@code end} ends the turn, and the conversation then ends. Otherwise a turn
	 * that never finishes keeps the launcher running, and nothing that the asking session appends can stop it.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test(timeOut = 10_000)
	public void interruptsTurnThatEndWaitsFor() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		List<String> received = new CopyOnWriteArrayList<>();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.blocksUntilInterrupted()), received,
				InterruptedTurn.FAILS);
			StringReader standardInput = new StringReader(""))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Files.createDirectories(nestedSession.directory().resolve("project"));
			Path folder = Files.createDirectory(cleanup.add(Files.createTempDirectory("cat-asking-")).
				resolve("conversation"));
			Files.writeString(folder.resolve("to-child.jsonl"), "{\"turn\": \"first\"}\n{\"end\": true}\n" +
				"{\"interrupt\": true}\n");
			HarnessRunnerOptions options = HarnessRunnerOptions.parse(new String[]{"--artifact",
				root.resolve("artifact").toString(), "--results", root.toString(), "--model", "model-a",
				"--effort", "effort-a", "--conversation", folder.toString()}, "harness",
				HarnessTemporaryRoot.of(root));

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				manager, options, JsonMapper.builder().build(), Yielding.fileReplacer(), standardInput, new StringWriter());

			requireThat(received, "received").isEqualTo(List.of("first"));
			JsonMapper json = JsonMapper.builder().build();
			List<String> fromChild = new ArrayList<>();
			for (String line : Files.readAllLines(folder.resolve("from-child.jsonl")))
			{
				String type = json.readTree(line).path("type").asString("");
				if (type.isEmpty())
					fromChild.add(line);
				else if (List.of("interrupted", "turn_failed", "completed").contains(type))
					fromChild.add(type);
			}
			requireThat(fromChild, "fromChild").isEqualTo(List.of("interrupted", "turn_failed",
				"{\"turn_end\":1,\"status\":\"interrupted\"}", "completed", "{\"ended\":\"completed\"}"));
		}
	}

	/**
	 * Verifies that a bridge writes one {@code session_transcript} record with the native transcript's path once the
	 * process names the session's transcript, not once per turn, and that the receipt lists the transcript copies that
	 * the session left in the nested session before the nested session's runtime files were pruned.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void recordsSessionTranscriptOnce() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		// Requirement: R-I7
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
				"{\"type\":\"turn\",\"prompt\":\"second\"}\n{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Files.createDirectories(nestedSession.directory().resolve("project"));
			Path nativeFile = nestedSession.directory().resolve("home/session-7.jsonl");
			Path evidence = cleanup.add(Files.createTempDirectory("cat-evidence-"));
			Path transcript = evidence.resolve("transcript.jsonl");
			Path receipt = evidence.resolve("receipt.json");
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", transcript, receipt, true, false, 1,
				List.of(), List.of(), null, List.of(), 0, null, 0, null, null, null, null, null, false, null, null);
			JsonMapper json = JsonMapper.builder().build();
			// The harness writes the session's transcript in its home as it works on the session
			Files.createDirectories(nativeFile.getParent());
			Files.writeString(nativeFile, "{}\n");

			try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("one"), Turn.replies("two")),
				new ArrayList<>(), nativeFile, new HarnessSessionTranscripts(nestedSession.directory().resolve("home"),
				nestedSession.sessionTranscripts(), name -> name.endsWith(".jsonl"))))
			{
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
					manager, options, json, Yielding.fileReplacer(), input, new StringWriter());
			}

			List<String> records = Files.readAllLines(transcript).stream().
				filter(line -> line.contains("\"type\":\"session_transcript\"")).toList();
			requireThat(records, "records").size().isEqualTo(1);
			requireThat(records.getFirst(), "record").contains(nativeFile.toString().replace("\\", "\\\\"));
			requireThat(Files.exists(nestedSession.directory().resolve("home")), "homeExists").isFalse();
			requireThat(NestedSessionReceipt.read(json, receipt, nestedSession.directory().resolve("project")).
				sessionTranscripts(), "sessionTranscripts").
				isEqualTo(List.of(nestedSession.sessionTranscripts().resolve("session-7.jsonl")));
		}
	}

	/**
	 * Verifies that the bridge records the identifier that the harness gave its session in the nested session's manifest
	 * as soon as the harness reports it, and tells its client the identifier in one record.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void recordsHarnessSessionWhenReported() throws IOException
	{
		// Requirement: R-I13
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
				"{\"type\":\"turn\",\"prompt\":\"second\"}\n{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root, Clock.systemUTC(),
				Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Path evidence = cleanup.add(Files.createTempDirectory("cat-evidence-"));
			Path transcript = evidence.resolve("transcript.jsonl");
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", transcript, null, false, false, 1,
				List.of(), List.of(), null, List.of(), 0, null, 0, null, null, null, null, null, false, null, null);
			JsonMapper json = JsonMapper.builder().build();
			AtomicReference<ScriptedProcess> harness = new AtomicReference<>();
			// The harness reports its session while it works on the first turn, as Claude Code does
			try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("one").withCheckpoint(
				_ -> harness.get().reportHarnessSession("5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90")),
				Turn.replies("two")), new ArrayList<>()))
			{
				harness.set(process);
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
					manager, options, json, Yielding.fileReplacer(), input, new StringWriter());
			}

			List<JsonNode> records = Files.readAllLines(transcript).stream().map(json::readTree).toList();
			List<String> types = records.stream().map(record -> record.path("type").asString()).
				filter(type -> !type.equals("harness_event")).toList();
			requireThat(types, "types").isEqualTo(List.of("started", "session_id", "turn_completed", "turn_completed",
				"completed"));
			JsonNode reported = records.stream().filter(record -> record.path("type").asString().equals("session_id")).
				findFirst().orElseThrow();
			requireThat(reported.path("session_id").asString(), "sessionId").
				isEqualTo("5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
			requireThat(manager.harnessSessionId(nestedSession), "recorded").
				isEqualTo(Optional.of("5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90"));
		}
	}

	/**
	 * Verifies that a nested session in a slot whose input ends before its {@code complete} record, because the server
	 * that feeds it ended, records no end and keeps its home, so that its harness session can continue.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void sessionInSlotOutlivesItsServer() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession nestedSession = manager.create("harness");
			Path evidence = cleanup.add(Files.createTempDirectory("cat-evidence-"));
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", evidence.resolve("transcript.jsonl"), evidence.resolve("receipt.json"), false, false, 1,
				List.of(), List.of(), null, List.of(), 0, null, 0, null, null, null, null, null, false, "s-1", null);
			JsonMapper json = JsonMapper.builder().build();
			try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("one")), new ArrayList<>()))
			{
				manager.recordHarnessSession(nestedSession, "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
				IOException failure = expectThrows(IOException.class, () -> HarnessRunnerBridge.serve(
					() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()), manager, options, json,
					Yielding.fileReplacer(), input, new StringWriter()));
				requireThat(failure.getMessage(), "failure").contains("without a complete message");
			}

			String manifest = Files.readString(nestedSession.directory().resolve("control/session.json"));
			requireThat(manifest, "manifest").contains("\"state\": \"running\"").
				contains("\"harness_session_id\": \"5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90\"");
			requireThat(nestedSession.directory().resolve("home"), "home").isDirectory();
		}
	}

	/**
	 * Verifies that a bridge whose input ends while its turn runs returns only after the turn has stopped writing the
	 * nested session, so that the caller can remove the nested session once the bridge has returned. The turn's first
	 * write to the nested session is held until the bridge has stopped the turn and then either waits or has returned.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test(timeOut = 30_000)
	public void bridgeReturnsAfterItsTurnStopsWriting() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			TurnWriteGate gate = new TurnWriteGate(Thread.currentThread());
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root, Clock.systemUTC(),
				new FileReplacer(Platform.current(), Thread::yield, gate)).withFixedSlotId("s-1");
			NestedSession nestedSession = manager.create("harness");
			Path evidence = cleanup.add(Files.createTempDirectory("cat-evidence-"));
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", evidence.resolve("transcript.jsonl"), evidence.resolve("receipt.json"), false, false, 1,
				List.of(), List.of(), null, List.of(), 0, null, 0, null, null, null, null, null, false, "s-1", null);
			JsonMapper json = JsonMapper.builder().build();
			try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("one")), new ArrayList<>());
				FailingReader input = FailingReader.ending("{\"type\":\"turn\",\"prompt\":\"first\"}\n",
					gate.held()))
			{
				manager.recordHarnessSession(nestedSession, "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
				gate.arm();
				expectThrows(IOException.class, () -> HarnessRunnerBridge.serve(
					() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()), manager, options, json,
					Yielding.fileReplacer(), input, new StringWriter()));
				requireThat(gate.returned(), "heldAfterReturn").isFalse();
			}
		}
	}

	/**
	 * Verifies that a bridge whose input ends without {@code complete} keeps the session's lock and services until the
	 * running turn has stopped writing the nested session. The turn's first write after the harness's reply is held
	 * until the bridge has stopped the turn and then waits.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test(timeOut = 30_000)
	public void inputEndKeepsLockUntilTurnStopsWriting() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			TurnWriteGate gate = new TurnWriteGate(Thread.currentThread());
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root, Clock.systemUTC(),
				new FileReplacer(Platform.current(), Thread::yield, gate)).withFixedSlotId("s-1");
			NestedSession nestedSession = manager.create("harness");
			Path evidence = cleanup.add(Files.createTempDirectory("cat-evidence-"));
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", evidence.resolve("transcript.jsonl"), evidence.resolve("receipt.json"), false, false, 1,
				List.of(), List.of(), null, List.of(), 0, null, 0, null, null, null, null, null, false, "s-1", null);
			JsonMapper json = JsonMapper.builder().build();
			AtomicBoolean lockHeld = new AtomicBoolean();
			AtomicBoolean scopeClosed = new AtomicBoolean();
			try (TestHarnessRunnerScope scope = new TestHarnessRunnerScope();
				NestedSessionLock lock = NestedSessionLock.acquire(fileLocks,
				Files.createFile(evidence.resolve(".lock")));
				ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("one").
					withCheckpoint(_ -> gate.arm())), new ArrayList<>());
				FailingReader input = FailingReader.ending("{\"type\":\"turn\",\"prompt\":\"first\"}\n",
					gate.held()))
			{
				gate.beforeResuming(() ->
				{
					lockHeld.set(lock.isHeld());
					scopeClosed.set(scope.isClosed());
				});
				expectThrows(IOException.class, () -> HarnessRunnerBridge.serve(
					() -> new LiveNestedSession(nestedSession, process, scope, lock), manager, options, json,
					Yielding.fileReplacer(), input, new StringWriter()));

				requireThat(lockHeld.get(), "lockHeldWhileTurnWrites").isTrue();
				requireThat(scopeClosed.get(), "scopeClosedWhileTurnWrites").isFalse();
				requireThat(scope.isClosed(), "scopeClosedAfterReturn").isTrue();
			}
		}
	}

	/** Verifies an input disconnect during turn three retains turn two as the last ended checkpoint. */
	@Test(timeOut = 10_000)
	public void lostTurnKeepsPreviousEndedTurn() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		CountDownLatch printed = new CountDownLatch(1);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession nestedSession = manager.create("harness");
			manager.recordHarnessSession(nestedSession, RESUMED_SESSION);
			manager.recordTurnEnded(nestedSession, 1);
			manager.recordTurnEnded(nestedSession, 2);
			Path evidence = cleanup.add(Files.createTempDirectory("cat-evidence-"));
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", evidence.resolve("transcript.jsonl"), null, false, false, 1,
				List.of(), List.of(), null, List.of(), 0, null, 0, null, null, null, null, null, false, "s-1", RESUMED_SESSION);
			try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.exits(143, "partial harness event").
				withCheckpoint(_ -> printed.countDown())), new ArrayList<>());
				FailingReader input = FailingReader.ending("{\"type\":\"turn\",\"prompt\":\"third\"}\n", printed))
			{
				expectThrows(IOException.class, () -> HarnessRunnerBridge.serve(
					() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()), manager, options,
					JsonMapper.builder().build(), Yielding.fileReplacer(), input, new StringWriter()));
			}
			JsonMapper json = JsonMapper.builder().build();
			JsonNode manifest = json.readTree(Files.readString(nestedSession.directory().resolve("control/session.json")));
			JsonNode checkpoint = json.readTree(Files.readString(
				nestedSession.directory().resolve("control/turn-checkpoint.json")));
			requireThat(manifest.path("phase").asString(), "phase").isEqualTo("working");
			requireThat(manifest.path("turn_number").asInt(), "lastEndedTurn").isEqualTo(2);
			requireThat(checkpoint.path("turn_number").asInt(), "activeTurn").isEqualTo(3);
			requireThat(checkpoint.path("state").asString(), "checkpoint").isEqualTo("turn_in_progress");
			requireThat(Files.readString(nestedSession.directory().resolve("artifacts/turn-3.events")), "events").
				contains("partial harness event");
			requireThat(Files.exists(nestedSession.directory().resolve("artifacts/turn-3.reply.json")), "reply").
				isFalse();
		}
	}

	/**
	 * Verifies that a runner that resumes a nested session says so in its {@code started} record, numbers its turns after
	 * the last turn that ended, and ends the nested session normally once its harness has reported the nested session's
	 * harness session.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void resumedSessionContinuesItsTurns() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"again\"}\n" +
				"{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession nestedSession = manager.create("harness");
			manager.recordHarnessSession(nestedSession, RESUMED_SESSION);
			manager.writeTurnOutput(nestedSession, 1, new HarnessProcessResult(0, "first", ""));
			manager.recordTurnEnded(nestedSession, 1);
			Path evidence = cleanup.add(Files.createTempDirectory("cat-evidence-"));
			Path transcript = evidence.resolve("transcript.jsonl");
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", transcript, null, false, false, 1,
				List.of(), List.of(), null, List.of(), 0, null, 0, null, null, null, null, null, false, "s-1", RESUMED_SESSION);
			JsonMapper json = JsonMapper.builder().build();
			AtomicReference<ScriptedProcess> harness = new AtomicReference<>();
			try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("two").withCheckpoint(
				_ -> harness.get().reportHarnessSession(RESUMED_SESSION))), new ArrayList<>()))
			{
				harness.set(process);
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
					manager, options, json, Yielding.fileReplacer(), input, new StringWriter());
			}

			JsonNode started = json.readTree(Files.readAllLines(transcript).getFirst());
			requireThat(started.path("type").asString(), "type").isEqualTo("started");
			requireThat(started.path("resumed").asBoolean(), "resumed").isTrue();
			requireThat(manager.turnNumber(nestedSession), "turnNumber").isEqualTo(2);
			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "manifest").
				contains("\"state\": \"completed\"");
		}
	}

	/**
	 * Verifies that a runner whose harness continues another session than the nested session that it resumes records, or
	 * none, fails without ending the nested session, so that the nested session stays retained for a later launch.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void resumeOfAnotherSessionKeepsSlot() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"again\"}\n" +
				"{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession nestedSession = manager.create("harness");
			manager.recordHarnessSession(nestedSession, RESUMED_SESSION);
			Path evidence = cleanup.add(Files.createTempDirectory("cat-evidence-"));
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", evidence.resolve("transcript.jsonl"), null, false, false, 1,
				List.of(), List.of(), null, List.of(), 0, null, 0, null, null, null, null, null, false, "s-1", RESUMED_SESSION);
			JsonMapper json = JsonMapper.builder().build();
			AtomicReference<ScriptedProcess> harness = new AtomicReference<>();
			try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("two").withCheckpoint(
				_ -> harness.get().reportHarnessSession("0b9e8d7c-6a5f-4e3d-8c2b-1a0f9e8d7c6b"))), new ArrayList<>()))
			{
				harness.set(process);
				expectThrows(IOException.class, () -> HarnessRunnerBridge.serve(
					() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()), manager, options, json,
					Yielding.fileReplacer(), input, new StringWriter()));
			}

			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "manifest").
				contains("\"state\": \"running\"").contains(RESUMED_SESSION);
		}
	}

	/**
	 * Verifies that a bridge whose options did not ask for session transcripts, and whose process therefore keeps none,
	 * writes no record for them and lists none in the receipt.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test
	public void leavesSessionTranscriptsOutUnlessAsked() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		// Requirement: R-I7
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("done")), new ArrayList<>());
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
				"{\"type\":\"complete\"}\n"))
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			Files.createDirectories(nestedSession.directory().resolve("project"));
			Path evidence = cleanup.add(Files.createTempDirectory("cat-evidence-"));
			Path transcript = evidence.resolve("transcript.jsonl");
			Path receipt = evidence.resolve("receipt.json");
			HarnessRunnerOptions options = new HarnessRunnerOptions(root.resolve("artifact"), root, root, "model-a",
				"effort-a", transcript, receipt, false, false, 1,
				List.of(), List.of(), null, List.of(), 0, null, 0, null, null, null, null, null, false, null, null);
			JsonMapper json = JsonMapper.builder().build();

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				manager, options, json, Yielding.fileReplacer(), input, new StringWriter());

			requireThat(Files.readString(transcript), "transcript").doesNotContain("session_transcript");
			requireThat(NestedSessionReceipt.read(json, receipt, nestedSession.directory().resolve("project")).
				sessionTranscripts(), "sessionTranscripts").isEmpty();
			requireThat(Files.exists(nestedSession.sessionTranscripts()), "directoryExists").isFalse();
		}
	}

	/**
	 * Verifies a bridge protocol failure retains an owned nested session with its failed state.
	 *
	 * @throws IOException if the bridge fails unexpectedly
	 */
	@Test
	public void retainsFailedManagedSession() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			try (ScriptedProcess process = new ScriptedProcess(List.of(), new ArrayList<>());
				StringReader input = new StringReader("{\"type\":\"unknown\"}\n"))
			{
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
					manager, input, new StringWriter());
				throw new AssertionError("Expected the bridge protocol failure");
			}
			catch (IOException e)
			{
				requireThat(e, "failure").isNotNull();
			}

			requireThat(Files.exists(nestedSession.directory()), "sessionFolder").isTrue();
			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")),
				"manifest").contains("\"failed\"");
		}
	}

	/**
	 * Verifies a harness process that exits before completing a turn records its exit status and leaves the owned nested
	 * session failed rather than allowing the bridge to complete it.
	 *
	 * @throws IOException if filesystem setup fails
	 */
	@Test
	public void recordsFailedHarnessTurn() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.exits(143, "partial harness event")),
				new ArrayList<>());
				StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
					"{\"type\":\"complete\"}\n"))
			{
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
					manager, input, new StringWriter());
				throw new AssertionError("Expected the harness process failure");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("exit status 143");
			}

			String manifest = Files.readString(nestedSession.directory().resolve("control/session.json"));
			requireThat(manifest, "manifest").contains("\"state\": \"failed\"").
				contains("\"exit_code\": 143").contains("exit status 143");
		}
	}

	/**
	 * Verifies that the bridge reports a turn that fails, whether the harness ends before completing it or rejects it,
	 * as soon as the turn ends, without waiting for the client's next request. The client sends its next request only
	 * after the bridge has reported the failure, so a bridge that waits for that request fails the test's time limit.
	 *
	 * @throws IOException if filesystem setup fails
	 */
	@Test(timeOut = 10_000)
	public void reportsFailedTurnWhenItEnds() throws IOException
	{
		try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.exits(143, "partial harness event")),
			new ArrayList<>()))
		{
			requireTurnFailureReported(process, "exit status 143");
		}
		try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.rejected()), new ArrayList<>()))
		{
			requireTurnFailureReported(process, "The harness rejected the turn");
		}
	}

	/**
	 * Runs one turn that fails and verifies that the bridge reports the failure before the client's next request.
	 *
	 * @param process  the harness process, whose turn fails
	 * @param expected text that the failure's description contains
	 * @throws IOException if filesystem setup fails
	 */
	private static void requireTurnFailureReported(HarnessProcess process, String expected) throws IOException
	{
		CountDownLatch turnFailed = new CountDownLatch(1);
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			Reader input = new GatedReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n", turnFailed,
				"{\"type\":\"complete\"}\n", new CountDownLatch(1), "");
			Writer output = new SignalingWriter("\"type\":\"turn_failed\"", turnFailed, new CountDownLatch(0)))
		{
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));
			try
			{
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
					input, output);
				throw new AssertionError("Expected the turn's failure");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains(expected);
			}
			JsonNode failure = null;
			JsonMapper json = JsonMapper.builder().build();
			for (String line : output.toString().lines().toList())
			{
				JsonNode record = json.readTree(line);
				if (record.path("type").asString().equals("turn_failed"))
					failure = record;
			}
			requireThat(failure, "failure").withContext(output, "output").isNotNull();
			requireThat(failure.path("error").asString(), "error").contains(expected);
		}
	}

	/**
	 * Verifies a clean harness exit without a terminal turn event is still recorded as a failed bridge turn.
	 *
	 * @throws IOException if filesystem setup fails
	 */
	@Test
	public void rejectsCleanExitBeforeTurnCompletion() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
			NestedSessionManager manager = new NestedSessionManager(fileLocks, root,
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession nestedSession = manager.create("harness");
			try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.exits(0, "partial harness event")),
				new ArrayList<>());
				StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n" +
					"{\"type\":\"complete\"}\n"))
			{
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
					manager, input, new StringWriter());
				throw new AssertionError("Expected the incomplete harness turn to fail");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("before completing the requested turn");
			}

			requireThat(Files.readString(nestedSession.directory().resolve("control/session.json")), "manifest").
				contains("\"state\": \"failed\"");
		}
	}

	/**
	 * Verifies that a failure of the bridge's input while a turn is still running stops that turn and closes the
	 * session, instead of waiting for a turn that may never end. The bridge runs on its own thread so that a bridge
	 * that waits forever fails the test instead of hanging it.
	 *
	 * @throws IOException if filesystem setup fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void stopsRunningTurnWhenInputFails() throws IOException, InterruptedException
	{
		CountDownLatch started = new CountDownLatch(1);
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.blocksUntilInterrupted().announcing(started)),
				new ArrayList<>());
			FailingReader input = new FailingReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n", started))
		{
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));
			CompletableFuture<NestedSession> serving = new CompletableFuture<>();
			Thread.ofPlatform().daemon().name("bridge-under-test").start(() ->
			{
				try
				{
					serving.complete(HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process,
						new TestHarnessRunnerScope()), input, new StringWriter()));
				}
				catch (IOException | RuntimeException e)
				{
					serving.completeExceptionally(e);
				}
			});
			try
			{
				serving.get(5, TimeUnit.SECONDS);
				throw new AssertionError("Expected the input failure");
			}
			catch (ExecutionException e)
			{
				requireThat(e.getCause(), "cause").isInstanceOf(IOException.class);
				requireThat(e.getCause().getMessage(), "message").contains("input failed");
			}
			catch (TimeoutException e)
			{
				throw new AssertionError("The bridge did not stop the running turn after its input failed", e);
			}
			finally
			{
				// Ends the turn, so that a test that failed does not leave a thread waiting
				process.interrupt();
			}

			requireThat(process.isAlive(), "alive").isFalse();
		}
	}

	/**
	 * Verifies that a bridge whose input ends without {@code complete} while a turn is still running stops that turn
	 * and closes the session, so that a runner whose requester has gone away stops instead of serving a turn that no
	 * one reads. The bridge runs on its own thread so that a bridge that waits forever fails the test instead of
	 * hanging it.
	 *
	 * @throws IOException if filesystem setup fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void stopsRunningTurnWhenInputEnds() throws IOException, InterruptedException
	{
		CountDownLatch started = new CountDownLatch(1);
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.blocksUntilInterrupted().announcing(started)),
				new ArrayList<>());
			FailingReader input = FailingReader.ending("{\"type\":\"turn\",\"prompt\":\"first\"}\n",
				started))
		{
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));
			CompletableFuture<NestedSession> serving = new CompletableFuture<>();
			Thread.ofPlatform().daemon().name("bridge-under-test").start(() ->
			{
				try
				{
					serving.complete(HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process,
						new TestHarnessRunnerScope()), input, new StringWriter()));
				}
				catch (IOException | RuntimeException e)
				{
					serving.completeExceptionally(e);
				}
			});
			try
			{
				serving.get(5, TimeUnit.SECONDS);
				throw new AssertionError("Expected the bridge to fail for its unfinished input");
			}
			catch (ExecutionException e)
			{
				requireThat(e.getCause(), "cause").isInstanceOf(IOException.class);
				requireThat(e.getCause().getMessage(), "message").contains("without a complete message");
			}
			catch (TimeoutException e)
			{
				throw new AssertionError("The bridge did not stop the running turn after its input ended", e);
			}
			finally
			{
				// Ends the turn, so that a test that failed does not leave a thread waiting
				process.interrupt();
			}

			requireThat(process.isAlive(), "alive").isFalse();
		}
	}

	/**
	 * Verifies a client can steer and interrupt an active turn before asking the bridge to complete the session. The
	 * client sends its controls once the harness has printed the turn's first line.
	 *
	 * @throws IOException if the bridge protocol fails
	 */
	@Test(timeOut = 10_000)
	public void acceptsActiveTurnControls() throws IOException
	{
		List<String> received = new CopyOnWriteArrayList<>();
		CountDownLatch printed = new CountDownLatch(1);
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.blocksUntilInterrupted("harness line").
				announcing(printed)), received);
			Reader input = new GatedReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n", printed,
				"{\"type\":\"steer\",\"prompt\":\"change course\"}\n{\"type\":\"interrupt\"}\n",
				new CountDownLatch(1), "{\"type\":\"complete\"}\n"))
		{
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));
			StringWriter output = new StringWriter();

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				input, output);

			requireThat(received, "received").isEqualTo(List.of("first", "change course"));
			requireThat(output.toString(), "output").contains("\"type\":\"steered\"").
				contains("\"type\":\"interrupted\"").contains("\"type\":\"turn_completed\"");
		}
	}

	/**
	 * Verifies that an interrupt ends only the turn in progress when the harness fails the interrupted turn, as Claude
	 * Code does: the bridge reports the turn's end, keeps the harness and serves the client's next turn.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test(timeOut = 10_000)
	public void servesTurnAfterInterruptedTurnFails() throws IOException
	{
		List<String> received = new CopyOnWriteArrayList<>();
		CountDownLatch printed = new CountDownLatch(1);
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.blocksUntilInterrupted("harness line").
				announcing(printed), Turn.replies("two")), received, InterruptedTurn.FAILS);
			Reader input = new GatedReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n", printed,
				"{\"type\":\"interrupt\"}\n", new CountDownLatch(1),
				"{\"type\":\"turn\",\"prompt\":\"second\"}\n{\"type\":\"complete\"}\n"))
		{
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));
			StringWriter output = new StringWriter();

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				input, output);

			requireThat(received, "received").isEqualTo(List.of("first", "second"));
			requireThat(output.toString(), "output").contains("\"type\":\"interrupted\"").
				contains("\"type\":\"turn_failed\"").contains("\"assistant_response\":\"two\"").
				contains("\"type\":\"completed\"");
		}
	}

	/**
	 * Verifies that an interrupt that the bridge handles after it started a turn but before the turn's thread sent the
	 * turn to the harness stops that turn once the harness receives it. A session sends a turn while it holds the
	 * process's monitor, so the test holds that monitor until the bridge has handled the interrupt, which keeps the
	 * turn's thread from sending the turn until then. The bridge runs on its own thread so that a bridge that waits for
	 * a turn that was never stopped fails the test instead of hanging it.
	 *
	 * @throws IOException          if filesystem setup fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void stopsTurnInterruptedBeforeSending() throws IOException, InterruptedException
	{
		CountDownLatch interruptHandled = new CountDownLatch(1);
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.blocksUntilInterrupted()), new ArrayList<>());
			Reader input = new GatedReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n", new CountDownLatch(0),
				"{\"type\":\"interrupt\"}\n", interruptHandled, "{\"type\":\"complete\"}\n"))
		{
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));
			StringWriter output = new StringWriter();
			CompletableFuture<NestedSession> serving = new CompletableFuture<>();
			synchronized (process)
			{
				Thread.ofPlatform().daemon().name("bridge-under-test").start(() ->
				{
					try
					{
						serving.complete(HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process,
							new TestHarnessRunnerScope()), input, output));
					}
					catch (IOException | RuntimeException e)
					{
						serving.completeExceptionally(e);
					}
				});
				requireThat(interruptHandled.await(5, TimeUnit.SECONDS), "interruptHandled").isTrue();
			}
			try
			{
				serving.get(5, TimeUnit.SECONDS);
			}
			catch (ExecutionException e)
			{
				throw new AssertionError(e.getCause());
			}
			catch (TimeoutException e)
			{
				throw new AssertionError("The interrupt did not stop the turn that had not yet reached the harness", e);
			}
			finally
			{
				// Ends the turn, so that a test that failed does not leave a thread waiting
				process.interrupt();
			}

			requireThat(output.toString(), "output").contains("\"type\":\"interrupted\"").
				contains("\"type\":\"turn_completed\"").contains("\"type\":\"completed\"");
		}
	}

	/**
	 * Verifies that the time that a requested session needs to stop does not delay the interrupt of the session's own
	 * turn. The session's stop takes six seconds, as the session's clock measures them, and is held until the turn has
	 * ended: the turn ends within a second of the interrupt's receipt and at least five seconds before the stop ends,
	 * and the requested session is stopped.
	 *
	 * @throws IOException          if the bridge fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void slowStopDoesNotDelayInterrupt() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		CountDownLatch turnEnded = new CountDownLatch(1);
		CountDownLatch stopMayFinish = new CountDownLatch(1);
		try (RequestingParent parent = new RequestingParent(1);
			FakeHarnessCli child = new FakeHarnessCli(_ ->
			{
			});
			LiveInput input = new LiveInput();
			SignalingWriter output = new SignalingWriter("\"type\":\"turn_completed\"", turnEnded,
				new CountDownLatch(0)))
		{
			// The stop does not end, and the clock does not move, until the test lets it
			child.whenExited(() ->
			{
				awaitUninterruptibly(stopMayFinish);
				parent.scope.clock().advance(Duration.ofSeconds(6));
			});
			CompletableFuture<NestedSession> serving = parent.serve(parent.starter(new ConcurrentLinkedQueue<>(
				List.of(child))), input, output);
			input.send(TURN);
			requireThat(parent.started.await(10, TimeUnit.SECONDS), "started").isTrue();
			input.send(INTERRUPT);
			boolean endedWhileStopBlocked = turnEnded.await(10, TimeUnit.SECONDS);
			Instant endedAt = parent.scope.clock().instant();
			stopMayFinish.countDown();
			input.send(COMPLETE);
			input.end();
			awaitServed(serving);

			requireThat(endedWhileStopBlocked, "endedWhileStopBlocked").isTrue();
			requireThat(child.isAlive(), "childAlive").isFalse();
			JsonMapper json = JsonMapper.builder().build();
			List<JsonNode> records = output.toString().lines().map(json::readTree).toList();
			Instant receivedAt = Instant.parse(recordsOfType(records, "interrupted").getFirst().
				path("received_at").asString(""));
			Instant stoppedAt = Instant.parse(recordsOfType(records, "session_stopped").getFirst().
				path("stopped_at").asString(""));
			requireThat(Duration.between(receivedAt, endedAt), "turnEndedAfterReceipt").isLessThan(Duration.ofSeconds(1));
			requireThat(Duration.between(endedAt, stoppedAt), "stopEndedAfterTurn").
				isGreaterThanOrEqualTo(Duration.ofSeconds(5));
		}
	}

	/**
	 * Verifies that no requested session is admitted once the bridge has received an interrupt: a session that the
	 * interrupted session's commands request after the turn has ended is answered as stopped and never started.
	 *
	 * @throws IOException          if the bridge fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void admitsNoSessionAfterInterrupt() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		CountDownLatch turnEnded = new CountDownLatch(1);
		try (RequestingParent parent = new RequestingParent(2);
			FakeHarnessCli child = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli late = new FakeHarnessCli(_ ->
			{
			});
			LiveInput input = new LiveInput();
			Writer output = new SignalingWriter("\"type\":\"turn_completed\"", turnEnded, new CountDownLatch(0)))
		{
			CompletableFuture<NestedSession> serving = parent.serve(parent.starter(new ConcurrentLinkedQueue<>(
				List.of(child, late))), input, output);
			input.send(TURN);
			requireThat(parent.started.await(10, TimeUnit.SECONDS), "started").isTrue();
			input.send(INTERRUPT);
			requireThat(turnEnded.await(20, TimeUnit.SECONDS), "turnEnded").isTrue();
			boolean answered = true;
			try
			{
				parent.launch(Duration.ofSeconds(3));
			}
			catch (IOException _)
			{
				// The request was not answered, which the assertion below reports with its cause
				answered = false;
			}
			input.send(COMPLETE);
			input.end();
			awaitServed(serving);

			requireThat(parent.starts.get(), "starts").isEqualTo(1);
			requireThat(answered, "answered").isTrue();
		}
	}

	/**
	 * Verifies that no launch is admitted while the bridge writes the {@code interrupted} record, which can take as long
	 * as the client needs to read it: a launch that arrives then is answered as stopped and never started.
	 *
	 * @throws IOException          if the bridge fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void refusesLaunchWhileInterruptedIsWritten() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		CountDownLatch interruptedWritten = new CountDownLatch(1);
		CountDownLatch writeMayEnd = new CountDownLatch(1);
		try (RequestingParent parent = new RequestingParent(2);
			FakeHarnessCli child = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli late = new FakeHarnessCli(_ ->
			{
			});
			LiveInput input = new LiveInput();
			Writer output = new SignalingWriter("\"type\":\"interrupted\"", interruptedWritten, writeMayEnd))
		{
			CompletableFuture<NestedSession> serving = parent.serve(parent.starter(new ConcurrentLinkedQueue<>(
				List.of(child, late))), input, output);
			input.send(TURN);
			requireThat(parent.started.await(10, TimeUnit.SECONDS), "started").isTrue();
			input.send(INTERRUPT);
			requireThat(interruptedWritten.await(10, TimeUnit.SECONDS), "interruptedWritten").isTrue();
			boolean answered = true;
			try
			{
				parent.launch(Duration.ofSeconds(3));
			}
			catch (IOException _)
			{
				// The request was not answered, which the assertion below reports with its cause
				answered = false;
			}
			writeMayEnd.countDown();
			input.send(COMPLETE);
			input.end();
			awaitServed(serving);

			requireThat(answered, "answered").isTrue();
			requireThat(parent.starts.get(), "starts").isEqualTo(1);
		}
	}

	/**
	 * Verifies that an interrupt that reaches the bridge after the turn ended is ignored and the session keeps serving:
	 * a launch that arrives afterwards is admitted and started, and the interrupt writes no record of a stop.
	 *
	 * @throws IOException          if the bridge fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void admitsLaunchAfterIgnoredInterrupt() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		CountDownLatch endingTurnCompleted = new CountDownLatch(2);
		try (RequestingParent parent = new RequestingParent(2, 1, 1);
			FakeHarnessCli child = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli late = new FakeHarnessCli(_ ->
			{
			});
			LiveInput input = new LiveInput();
			CountingWriter output = new CountingWriter("\"type\":\"turn_completed\"", endingTurnCompleted))
		{
			CompletableFuture<NestedSession> serving = parent.serve(parent.starter(new ConcurrentLinkedQueue<>(
				List.of(child, late))), input, output);
			input.send(TURN);
			requireThat(parent.started.await(10, TimeUnit.SECONDS), "started").isTrue();
			input.send(INTERRUPT);
			// The next turn ends by itself, and the interrupt after it has no turn to stop
			input.send(TURN);
			requireThat(endingTurnCompleted.await(10, TimeUnit.SECONDS), "endingTurnCompleted").isTrue();
			input.send(INTERRUPT);
			input.awaitHandled();
			parent.launchApart("late-launch");
			boolean secondStarted = parent.secondStarted.await(10, TimeUnit.SECONDS);
			input.send(COMPLETE);
			input.end();
			awaitServed(serving);

			requireThat(secondStarted, "secondStarted").isTrue();
			requireThat(parent.starts.get(), "starts").isEqualTo(2);
			String records = output.toString();
			requireThat(records.split("\"type\":\"interrupted\"", -1).length - 1, "interruptedRecords").isEqualTo(1);
			requireThat(records.split("\"type\":\"admissions_stopped\"", -1).length - 1, "admissionsStoppedRecords").
				isEqualTo(1);
		}
	}

	/**
	 * Verifies that an interrupt that finds no turn refuses no launch, not even one that the broker discovers while the
	 * bridge handles the interrupt. The bridge is held while it handles the interrupt, at its second read of the clock,
	 * where a bridge that stopped admissions first would be refusing launches.
	 *
	 * @throws IOException          if the bridge fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void ignoredInterruptRefusesNoLaunch() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		CountDownLatch endingTurnCompleted = new CountDownLatch(2);
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch blocked = new CountDownLatch(1);
		CountDownLatch settled = new CountDownLatch(1);
		try (RequestingParent parent = new RequestingParent(2, 1, 1);
			FakeHarnessCli child = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli late = new FakeHarnessCli(_ ->
			{
			});
			LiveInput input = new LiveInput();
			CountingWriter output = new CountingWriter("\"type\":\"turn_completed\"", endingTurnCompleted))
		{
			CompletableFuture<NestedSession> serving = parent.serve(parent.starter(new ConcurrentLinkedQueue<>(
				List.of(child, late))), input, output);
			input.send(TURN);
			requireThat(parent.started.await(10, TimeUnit.SECONDS), "started").isTrue();
			input.send(INTERRUPT);
			input.send(TURN);
			requireThat(endingTurnCompleted.await(10, TimeUnit.SECONDS), "endingTurnCompleted").isTrue();
			input.awaitHandled();

			// The launch has written its request but is not discovered until the interrupt is being handled. The
			// interrupt reads the clock once to time its receipt, and a second read is held. A bridge that handles the
			// ignored interrupt without that read asks for the next record, which opens settled. One that reads the
			// clock again is held, never asks, and fails the wait for settled
			parent.scanMayRun = new CountDownLatch(1);
			parent.holding.holdClock(1, release, blocked);
			input.whenHandled(settled);
			parent.launchApart("late-launch");
			parent.awaitRequested(2);
			input.send(INTERRUPT);
			requireThat(settled.await(10, TimeUnit.SECONDS), "settled").isTrue();
			// The hold is where a bridge that stopped admissions would refuse the launch, so settled must have been
			// opened by the bridge's request for the next record and not by a bridge that was held there
			requireThat(blocked.getCount(), "blockedCount").isEqualTo(1L);
			parent.scanMayRun.countDown();
			boolean secondStarted = parent.secondStarted.await(10, TimeUnit.SECONDS);
			release.countDown();
			input.send(COMPLETE);
			input.end();
			awaitServed(serving);

			requireThat(secondStarted, "secondStarted").isTrue();
			requireThat(parent.starts.get(), "starts").isEqualTo(2);
		}
		finally
		{
			// A failed assertion must not leave the bridge held
			release.countDown();
		}
	}

	/**
	 * Verifies that the bridge admits requested sessions again when the turn that an interrupt meant to stop ended
	 * before the bridge could record the interrupt. The bridge is held after it found the turn active and before it
	 * writes the {@code interrupted} record, and the turn ends meanwhile.
	 *
	 * @throws IOException          if the bridge fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void turnEndedBeforeRecordResumesAdmissions() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		CountDownLatch turnMayEnd = new CountDownLatch(1);
		CountDownLatch turnCompleted = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch blocked = new CountDownLatch(1);
		try (RequestingParent parent = new RequestingParent(1, 0, 1, turnMayEnd);
			FakeHarnessCli late = new FakeHarnessCli(_ ->
			{
			});
			LiveInput input = new LiveInput();
			CountingWriter output = new CountingWriter("\"type\":\"turn_completed\"", turnCompleted))
		{
			CompletableFuture<NestedSession> serving = parent.serve(parent.starter(new ConcurrentLinkedQueue<>(
				List.of(late))), input, output);
			input.send(TURN);
			requireThat(parent.endingRunning.await(10, TimeUnit.SECONDS), "endingRunning").isTrue();
			input.awaitHandled();

			// The bridge reads the JSON mapper once to parse the interrupt, and its second read builds the interrupted
			// record, which comes after the bridge found the turn active
			parent.holding.holdJson(1, release, blocked);
			input.send(INTERRUPT);
			requireThat(blocked.await(10, TimeUnit.SECONDS), "blocked").isTrue();
			turnMayEnd.countDown();
			requireThat(turnCompleted.await(10, TimeUnit.SECONDS), "turnCompleted").isTrue();
			release.countDown();
			input.awaitHandled();
			parent.launchApart("late-launch");
			boolean started = parent.started.await(10, TimeUnit.SECONDS);
			input.send(COMPLETE);
			input.end();
			awaitServed(serving);

			requireThat(started, "started").isTrue();
			requireThat(parent.starts.get(), "starts").isEqualTo(1);
			String records = output.toString();
			requireThat(records.contains("\"type\":\"interrupted\""), "interrupted").isFalse();
			requireThat(records.contains("\"type\":\"admissions_stopped\""), "admissionsStopped").isFalse();
		}
		finally
		{
			// A failed assertion must not leave the bridge held
			release.countDown();
			turnMayEnd.countDown();
		}
	}

	/**
	 * Verifies that the stop of an earlier interrupt does not stop a session that the next turn requested. The earlier
	 * interrupt's stop is held until the next turn has begun and has requested its session, and ends after it.
	 *
	 * @throws IOException          if the bridge fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void interruptStopSparesNextTurnsSession() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		CountDownLatch firstTurnEnded = new CountDownLatch(1);
		CountDownLatch stopMayFinish = new CountDownLatch(1);
		try (RequestingParent parent = new RequestingParent(2, 2, 0);
			FakeHarnessCli first = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli second = new FakeHarnessCli(_ ->
			{
			});
			LiveInput input = new LiveInput();
			Writer output = new SignalingWriter("\"type\":\"turn_completed\"", firstTurnEnded,
				new CountDownLatch(0)))
		{
			first.whenExited(() -> awaitUninterruptibly(stopMayFinish));
			CompletableFuture<NestedSession> serving = parent.serve(parent.starter(new ConcurrentLinkedQueue<>(
				List.of(first, second))), input, output);
			input.send(TURN);
			requireThat(parent.started.await(10, TimeUnit.SECONDS), "started").isTrue();
			input.send(INTERRUPT);
			requireThat(firstTurnEnded.await(10, TimeUnit.SECONDS), "firstTurnEnded").isTrue();
			input.send(TURN);
			parent.awaitRequested(2);
			stopMayFinish.countDown();
			requireThat(parent.secondStarted.await(10, TimeUnit.SECONDS), "secondStarted").isTrue();
			boolean secondSurvived = second.isAlive();
			input.send(INTERRUPT);
			input.send(COMPLETE);
			input.end();
			awaitServed(serving);

			requireThat(secondSurvived, "secondSurvived").isTrue();
			requireThat(first.isAlive(), "firstAlive").isFalse();
			requireThat(second.isAlive(), "secondAlive").isFalse();
		}
	}

	/**
	 * Verifies that an interrupt that stops requested sessions leaves a record of the time that the bridge received it,
	 * a record of the time that it stopped admitting sessions and of the time of the last admission, and one record of
	 * the time that it stopped each session, all read from the session's clock.
	 *
	 * @throws IOException          if the bridge fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void recordsTimesOfInterruptAndStops() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		try (RequestingParent parent = new RequestingParent(1);
			FakeHarnessCli child = new FakeHarnessCli(_ ->
			{
			});
			LiveInput input = new LiveInput();
			StringWriter output = new StringWriter())
		{
			// The session needs two seconds to stop, as the session's clock measures them
			child.whenExited(() -> parent.scope.clock().advance(Duration.ofSeconds(2)));
			CompletableFuture<NestedSession> serving = parent.serve(parent.starter(new ConcurrentLinkedQueue<>(
				List.of(child))), input, output);
			input.send(TURN);
			requireThat(parent.started.await(10, TimeUnit.SECONDS), "started").isTrue();
			// The interrupt arrives one second after the session was admitted
			parent.scope.clock().advance(Duration.ofSeconds(1));
			input.send(INTERRUPT);
			input.send(COMPLETE);
			input.end();
			awaitServed(serving);

			JsonMapper json = JsonMapper.builder().build();
			List<JsonNode> records = output.toString().lines().map(json::readTree).toList();
			List<String> types = records.stream().map(record -> record.path("type").asString("")).toList();
			List<JsonNode> interrupted = recordsOfType(records, "interrupted");
			List<JsonNode> admissions = recordsOfType(records, "admissions_stopped");
			List<JsonNode> stops = recordsOfType(records, "session_stopped");
			requireThat(interrupted, "interrupted").size().isEqualTo(1);
			requireThat(interrupted.getFirst().path("received_at").asString(""), "receivedAt").
				isEqualTo("2026-10-01T00:00:01Z");
			requireThat(admissions, "admissions").size().isEqualTo(1);
			requireThat(admissions.getFirst().path("stopped_at").asString(""), "admissionsStoppedAt").
				isEqualTo("2026-10-01T00:00:01Z");
			requireThat(admissions.getFirst().path("last_admitted_at").asString(""), "lastAdmittedAt").
				isEqualTo("2026-10-01T00:00:00Z");
			requireThat(stops, "stops").size().isEqualTo(1);
			requireThat(stops.getFirst().path("request_id").asString(""), "requestId").isNotBlank();
			requireThat(stops.getFirst().path("stopped_at").asString(""), "sessionStoppedAt").
				isEqualTo("2026-10-01T00:00:03Z");
			requireThat(types.indexOf("interrupted"), "interruptedIndex").
				isLessThan(types.indexOf("admissions_stopped"));
		}
	}

	/**
	 * Verifies an interrupt that reaches the bridge after its turn ended is ignored and the bridge keeps serving later
	 * requests. The bridge's turn thread is held right after it writes {@code turn_completed}
	 * until the bridge has handled the interrupt, so the interrupt reaches the bridge while the thread that ran the
	 * turn has not yet returned.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test(timeOut = 10_000)
	public void ignoresInterruptAfterTurnEnded() throws IOException
	{
		// Requirement: R-E10, R-E15
		CountDownLatch firstTurnCompleted = new CountDownLatch(1);
		CountDownLatch interruptHandled = new CountDownLatch(1);
		List<String> received = new CopyOnWriteArrayList<>();
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("one"), Turn.replies("two")), received);
			Reader input = new GatedReader("{\"type\":\"turn\",\"prompt\":\"first\"}\n", firstTurnCompleted,
				"{\"type\":\"interrupt\"}\n", interruptHandled,
				"{\"type\":\"turn\",\"prompt\":\"second\"}\n{\"type\":\"complete\"}\n");
			Writer output = new SignalingWriter("\"type\":\"turn_completed\"", firstTurnCompleted, interruptHandled))
		{
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				input, output);

			requireThat(received, "received").isEqualTo(List.of("first", "second"));
			requireThat(output.toString(), "output").doesNotContain("\"type\":\"interrupted\"").
				contains("\"type\":\"completed\"");
		}
	}

	/**
	 * Verifies that while a turn writes no record for 30 seconds, the bridge writes a {@code waiting} record and
	 * repeats it every 30 seconds; that any other record of the turn restarts that count; and that no {@code waiting}
	 * record is written before a turn, after {@code turn_completed}, or between turns. The test moves the clock and runs
	 * the heartbeat itself, which the bridge asks its scope to run once a second.
	 *
	 * @throws IOException if the bridge fails
	 */
	@Test(timeOut = 10_000)
	public void reportsQuietTurnEveryThirtySeconds() throws IOException
	{
		// Requirement: R-E14, R-I207
		try (TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			verifyQuietTurnReports(scope);
		}
	}

	/**
	 * Runs a quiet turn whose clock and heartbeat the scope supplies, and verifies the bridge's records.
	 *
	 * @param scope the scope of the nested session's process, whose clock and heartbeat the test moves
	 * @throws IOException if the bridge fails
	 */
	private static void verifyQuietTurnReports(TestHarnessRunnerScope scope) throws IOException
	{
		ManualClock clock = scope.clock();
		ManualTicker ticker = scope.tickerEvery(Duration.ofSeconds(1));
		CountDownLatch turnCompleted = new CountDownLatch(1);
		Runnable quietBetweenTurns = () ->
		{
			clock.advance(Duration.ofSeconds(90));
			ticker.tick();
			ticker.tick();
		};
		// The turn stays quiet while the test moves the clock and runs the heartbeat, prints one harness event, stays
		// quiet again and then completes
		Turn.Checkpoint quietTurn = printed ->
		{
			if (printed == 0)
			{
				quiet(clock, ticker, 29);
				quiet(clock, ticker, 1);
			}
			quiet(clock, ticker, 29);
			quiet(clock, ticker, 1);
		};
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("done", "harness line").
				withCheckpoint(quietTurn)), new ArrayList<>());
			Reader input = new QuietReader(quietBetweenTurns, "{\"type\":\"turn\",\"prompt\":\"first\"}\n",
				turnCompleted, "{\"type\":\"complete\"}\n");
			Writer output = new SignalingWriter("\"type\":\"turn_completed\"", turnCompleted, new CountDownLatch(0)))
		{
			NestedSession nestedSession = new NestedSession("harness", "session-1",
				cleanup.add(Files.createTempDirectory("cat-session-")));

			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, scope), null, input, output);

			JsonMapper json = JsonMapper.builder().build();
			List<String> records = new ArrayList<>();
			for (String line : output.toString().lines().toList())
			{
				JsonNode record = json.readTree(line);
				String type = record.path("type").asString();
				if (type.equals("waiting"))
					records.add(type + " " + record.path("quiet_seconds").asLong());
				else
					records.add(type);
			}
			requireThat(records, "records").isEqualTo(List.of("started", "waiting 30", "waiting 60", "harness_event",
				"session_id", "waiting 30", "turn_completed", "completed"));
		}
	}

	/**
	 * Moves the clock forward and runs the heartbeat.
	 *
	 * @param clock   the bridge's clock
	 * @param ticker  the bridge's heartbeat
	 * @param seconds how far to move the clock
	 */
	private static void quiet(ManualClock clock, ManualTicker ticker, int seconds)
	{
		clock.advance(Duration.ofSeconds(seconds));
		ticker.tick();
	}

	/**
	 * Creates the folder of a conversation, whose messages the asking session wrote before the bridge starts.
	 *
	 * @param cleanup  removes the folder
	 * @param messages the lines that the asking session appended to {@code to-child.jsonl}
	 * @return the conversation's folder
	 * @throws IOException if the folder cannot be created
	 */
	private static Path askingFolder(TemporaryDirectories cleanup, String messages) throws IOException
	{
		Path folder = Files.createDirectory(cleanup.add(Files.createTempDirectory("cat-asking-")).
			resolve("conversation"));
		Files.writeString(folder.resolve("to-child.jsonl"), messages);
		return folder;
	}

	/**
	 * Serves a conversation in this process, as a runner that a request server or a nested session's runner starts does.
	 *
	 * @param cleanup       removes the nested session that the bridge creates
	 * @param folder        the conversation's folder
	 * @param process       the harness
	 * @param standardInput the bridge's standard input, which a conversation does not read
	 * @throws IOException if the bridge fails
	 */
	private static void serveConversation(TemporaryDirectories cleanup, Path folder, ScriptedProcess process,
		StringReader standardInput) throws IOException
	{
		Path root = cleanup.add(Files.createTempDirectory("cat-results-"));
		NestedSessionManager manager = new NestedSessionManager(new FileLocks(), root, Clock.systemUTC(),
			Yielding.fileReplacer());
		NestedSession nestedSession = manager.create("harness");
		Files.createDirectories(nestedSession.directory().resolve("project"));
		HarnessRunnerOptions options = HarnessRunnerOptions.parse(new String[]{"--artifact",
			root.resolve("artifact").toString(), "--results", root.toString(), "--model", "model-a",
			"--effort", "effort-a", "--conversation", folder.toString()}, "harness", HarnessTemporaryRoot.of(root));
		HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
			manager, options, JsonMapper.builder().build(), Yielding.fileReplacer(), standardInput, new StringWriter());
	}

	/**
	 * Reads a copied transcript, or returns the supplied marker when the copy is absent.
	 *
	 * @param path the copied transcript
	 * @param missingValue the marker to return if it is absent
	 * @return the copied text or marker
	 * @throws IOException if the transcript cannot be read
	 */
	private static String readCopyOrMissing(Path path, String missingValue) throws IOException
	{
		if (!Files.exists(path))
			return missingValue;
		return Files.readString(path);
	}

	/**
	 * Waits for the bridge that a test started to return.
	 *
	 * @param serving the bridge's result
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	private static void awaitServed(CompletableFuture<NestedSession> serving) throws InterruptedException
	{
		try
		{
			serving.get(20, TimeUnit.SECONDS);
		}
		catch (ExecutionException | TimeoutException e)
		{
			throw new AssertionError("The bridge did not complete", e);
		}
	}

	/**
	 * Returns the records of one type.
	 *
	 * @param records the records
	 * @param type    the type
	 * @return the records whose {@code type} is {@code type}, in order
	 */
	private static List<JsonNode> recordsOfType(List<JsonNode> records, String type)
	{
		return records.stream().filter(record -> record.path("type").asString("").equals(type)).toList();
	}

	/**
	 * Waits for a latch to open for at most 20 seconds, so that a held thread never hangs a test, and keeps the
	 * thread's interrupt status if the wait is interrupted.
	 *
	 * @param latch the latch
	 */
	private static void awaitBounded(CountDownLatch latch)
	{
		try
		{
			latch.await(20, TimeUnit.SECONDS);
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Waits for a latch to open, and keeps the thread's interrupt status if the wait is interrupted.
	 *
	 * @param latch the latch
	 */
	private static void awaitUninterruptibly(CountDownLatch latch)
	{
		try
		{
			latch.await();
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * A scope that holds the thread of the bridge under test where the test says: at its next read of the clock after
	 * the first ones, or at its next read of the JSON mapper. Every other thread, and every read while nothing is held,
	 * passes through.
	 */
	private static final class HoldingScope extends AbstractHarnessRunnerScope
	{
		private static final String BRIDGE_THREAD = "bridge-under-test";
		private final TestHarnessRunnerScope inner;
		private final Clock clock;
		private final AtomicInteger clockReads = new AtomicInteger();
		private final AtomicInteger jsonReads = new AtomicInteger();
		private volatile Hold clockHold;
		private volatile Hold jsonHold;

		/**
		 * Describes where a thread is held and what ends the hold.
		 *
		 * @param allowed how many reads pass before the next one is held
		 * @param release the latch that releases the held thread
		 * @param blocked opens when a thread is held
		 */
		private record Hold(int allowed, CountDownLatch release, CountDownLatch blocked)
		{
		}

		/**
		 * Creates a scope around another one.
		 *
		 * @param inner the scope that supplies the clock, the ticker and everything else
		 */
		private HoldingScope(TestHarnessRunnerScope inner)
		{
			super(inner);
			this.inner = inner;
			Clock delegate = inner.clock();
			clock = new Clock()
			{
				@Override
				public ZoneId getZone()
				{
					return delegate.getZone();
				}

				@Override
				public Clock withZone(ZoneId zone)
				{
					return delegate.withZone(zone);
				}

				@Override
				public Instant instant()
				{
					Instant now = delegate.instant();
					holdIfBridge(clockHold, clockReads);
					return now;
				}
			};
		}

		/**
		 * Holds the bridge's thread at its first read of the clock after {@code allowed} reads.
		 *
		 * @param allowed how many reads pass first
		 * @param release the latch that releases the thread
		 * @param blocked opens when the thread is held
		 */
		private void holdClock(int allowed, CountDownLatch release, CountDownLatch blocked)
		{
			clockReads.set(0);
			clockHold = new Hold(allowed, release, blocked);
		}

		/**
		 * Holds the bridge's thread at its first read of the JSON mapper after {@code allowed} reads.
		 *
		 * @param allowed how many reads pass first
		 * @param release the latch that releases the thread
		 * @param blocked opens when the thread is held
		 */
		private void holdJson(int allowed, CountDownLatch release, CountDownLatch blocked)
		{
			jsonReads.set(0);
			jsonHold = new Hold(allowed, release, blocked);
		}

		/**
		 * Holds the calling thread if it is the bridge's and the hold applies to this read.
		 *
		 * @param hold  the hold, or {@code null} for none
		 * @param reads counts the bridge's reads since the hold was set
		 */
		private static void holdIfBridge(Hold hold, AtomicInteger reads)
		{
			if (hold == null || !Thread.currentThread().getName().equals(BRIDGE_THREAD))
				return;
			if (reads.incrementAndGet() <= hold.allowed())
				return;
			hold.blocked().countDown();
			awaitBounded(hold.release());
		}

		@Override
		public Clock clock()
		{
			ensureOpen();
			return clock;
		}

		@Override
		public JsonMapper json()
		{
			JsonMapper mapper = super.json();
			holdIfBridge(jsonHold, jsonReads);
			return mapper;
		}

		@Override
		protected HeartbeatTicker tickerEvery(Duration period)
		{
			ensureOpen();
			return inner.tickerEvery(period);
		}
	}

	/**
	 * A bridge input whose records the test sends one at a time, so that the bridge reads each when the test chooses.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe, except that one thread reads it.
	 */
	private static final class LiveInput extends Reader
	{
		private static final String END = "end";
		private final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
		private StringReader current = new StringReader("");
		/**
		 * How many records the test has sent, and how many times the bridge has asked for a record, guarded by
		 * {@code counts}, not by this instance's monitor, which the bridge's reader holds while it waits for a record. The
		 * bridge asks for the record that follows a record only after it has handled it.
		 */
		private final Object counts = new Object();
		private int sent;
		private int asked;
		private CountDownLatch handled;

		/**
		 * Makes a record available to the bridge.
		 *
		 * @param line the record, with its line terminator
		 */
		private void send(String line)
		{
			synchronized (counts)
			{
				++sent;
			}
			lines.add(line);
		}

		/**
		 * Opens a latch when the bridge next asks for a record after the test sent one, which shows that it handled every
		 * record sent until then.
		 *
		 * @param latch the latch to open
		 */
		private void whenHandled(CountDownLatch latch)
		{
			synchronized (counts)
			{
				handled = latch;
			}
		}

		/**
		 * Waits until the bridge has handled every record that the test sent, which it shows by asking for the next one.
		 *
		 * @throws InterruptedException if the test is interrupted while it waits
		 * @throws IOException          if the bridge does not ask in time
		 */
		private void awaitHandled() throws InterruptedException, IOException
		{
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
			synchronized (counts)
			{
				while (asked <= sent)
				{
					long remaining = deadline - System.nanoTime();
					if (remaining <= 0)
						throw new IOException("The bridge did not handle the records that were sent");
					TimeUnit.NANOSECONDS.timedWait(counts, remaining);
				}
			}
		}

		/**
		 * Ends the input once the bridge has read every record sent before.
		 */
		private void end()
		{
			lines.add(END);
		}

		@Override
		public int read(char[] buffer, int offset, int length) throws IOException
		{
			while (true)
			{
				int count = current.read(buffer, offset, length);
				if (count != -1)
					return count;
				try
				{
					synchronized (counts)
					{
						++asked;
						if (handled != null && asked > sent)
							handled.countDown();
						counts.notifyAll();
					}
					String next = lines.take();
					if (next.equals(END))
						return -1;
					current = new StringReader(next);
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
					throw new IOException("Interrupted while waiting for the next bridge input", e);
				}
			}
		}

		@Override
		public void close()
		{
		}
	}

	/**
	 * A parent session whose runner serves session requests, and that has launched one requested session when its turn
	 * starts. Its turn ends only when the bridge interrupts it.
	 * <p>
	 * <b>Thread Safety:</b> The test thread uses this class; the bridge that {@link #serve serve} starts uses its
	 * session on its own thread. {@link #launchApart launchApart} and {@link #close()} may run on different threads:
	 * {@code close()} joins every launch thread that {@code launchApart} recorded before {@code close()} began, each
	 * for at most 30 seconds, and {@code launchApart} throws an {@link IllegalStateException} once {@code close()} has
	 * begun, so no launch thread starts that {@code close()} does not wait for.
	 */
	private static final class RequestingParent implements AutoCloseable
	{
		private final TemporaryDirectories cleanup = new TemporaryDirectories();
		private final TestHarnessRunnerScope scope = new TestHarnessRunnerScope();
		/**
		 * The scope that the bridge runs in, which can hold the bridge's thread where it reads the clock or the JSON
		 * mapper.
		 */
		private final HoldingScope holding = new HoldingScope(scope);
		private final JsonMapper json = JsonMapper.builder().build();
		/**
		 * Opens when a turn that ends by itself has begun.
		 */
		private final CountDownLatch endingRunning = new CountDownLatch(1);
		/**
		 * Holds each launch's heartbeat until it opens, so that the broker does not discover the launch until then.
		 */
		private volatile CountDownLatch scanMayRun;
		/**
		 * Opens when the broker has started a requested session.
		 */
		private final CountDownLatch started = new CountDownLatch(1);
		/**
		 * Opens when the broker has started a second requested session.
		 */
		private final CountDownLatch secondStarted = new CountDownLatch(1);
		/**
		 * How many requested sessions the broker has started.
		 */
		private final AtomicInteger starts = new AtomicInteger();
		/**
		 * How many launches have been made, and the latch of each, which opens once the launch has written its request.
		 */
		private final AtomicInteger launches = new AtomicInteger();
		private final Map<Integer, CountDownLatch> requestWritten = new ConcurrentHashMap<>();
		/**
		 * The threads that {@link #launchApart launchApart} started.
		 */
		private final List<Thread> launchThreads = new ArrayList<>();
		/**
		 * Guards {@link #launchThreads launchThreads} and makes the check of {@link #closing closing} in
		 * {@code launchApart} atomic with {@code close()}'s setting of it and copying of the list.
		 */
		private final Object launchLock = new Object();
		/**
		 * Set once the parent session is closing, which ends the launches that still wait for an answer.
		 */
		private volatile boolean closing;
		private final NestedSessionManager manager;
		private final NestedSession nestedSession;
		private final Path project;
		private final Path requests;
		private final HarnessRunnerOptions options;
		private final ScriptedProcess process;

		/**
		 * Creates the parent session, whose only turn ends when the bridge interrupts it.
		 *
		 * @param sessionRequests how many sessions the parent session may request
		 * @throws IOException if the session's folders cannot be created
		 */
		private RequestingParent(int sessionRequests) throws IOException
		{
			this(sessionRequests, 1, 0);
		}

		/**
		 * Creates the parent session. Each turn that ends when the bridge interrupts it launches a requested session
		 * first, and the turns that end by themselves follow them.
		 *
		 * @param sessionRequests how many sessions the parent session may request
		 * @param interruptible   how many turns end when the bridge interrupts them
		 * @param ending          how many turns that end by themselves follow them
		 * @throws IOException if the session's folders cannot be created
		 */
		private RequestingParent(int sessionRequests, int interruptible, int ending) throws IOException
		{
			this(sessionRequests, interruptible, ending, null);
		}

		/**
		 * Creates the parent session, as {@link #RequestingParent(int, int, int)} does, except that each turn that ends
		 * by itself stays active until a latch opens.
		 *
		 * @param sessionRequests how many sessions the parent session may request
		 * @param interruptible   how many turns end when the bridge interrupts them
		 * @param ending          how many turns that end by themselves follow them
		 * @param endingMayEnd    the latch that holds each turn that ends by itself, or {@code null} to hold none
		 * @throws IOException if the session's folders cannot be created
		 */
		private RequestingParent(int sessionRequests, int interruptible, int ending, CountDownLatch endingMayEnd)
			throws IOException
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-requesting-"));
			manager = new NestedSessionManager(new FileLocks(), root.resolve("results"), Clock.systemUTC(),
				Yielding.fileReplacer());
			nestedSession = manager.create("claude");
			project = Files.createDirectories(nestedSession.directory().resolve("project"));
			Files.writeString(project.resolve("marker"), "original");
			requests = Files.createDirectory(SessionRequestAccess.requestsDirectory(nestedSession));
			Files.createDirectories(SessionRequestAccess.responsesDirectory(nestedSession));
			options = HarnessRunnerOptions.parse(new String[]{"--artifact", root.toString(), "--project",
				project.toString(), "--model", "model-a", "--effort", "effort-a", "--session-requests",
				String.valueOf(sessionRequests)}, "harness", HarnessTemporaryRoot.of(root));
			// The session's command launches a requested session and waits for it to end, which only its stop does
			List<Turn> turns = new ArrayList<>();
			for (int i = 0; i < interruptible; ++i)
			{
				turns.add(Turn.blocksUntilInterrupted().withCheckpoint(_ -> launchApart("requesting-command")));
			}
			for (int i = 0; i < ending; ++i)
			{
				Turn turn = Turn.replies("done");
				if (endingMayEnd != null)
				{
					turn = turn.withCheckpoint(_ ->
					{
						endingRunning.countDown();
						awaitBounded(endingMayEnd);
					});
				}
				turns.add(turn);
			}
			process = new ScriptedProcess(turns, new ArrayList<>());
		}

		/**
		 * Waits until the launch with the given number has written its request, counting from one.
		 *
		 * @param number the launch's number
		 * @throws InterruptedException if the test is interrupted while it waits
		 */
		private void awaitRequested(int number) throws InterruptedException
		{
			requireThat(requested(number).await(10, TimeUnit.SECONDS), "requested" + number).isTrue();
		}

		/**
		 * Returns the latch of a launch.
		 *
		 * @param number the launch's number, counting from one
		 * @return the latch, which opens once the launch has written its request
		 */
		private CountDownLatch requested(int number)
		{
			return requestWritten.computeIfAbsent(number, _ -> new CountDownLatch(1));
		}

		/**
		 * Returns a starter that counts the sessions that it starts.
		 *
		 * @param children the processes that it returns, one for each session
		 * @return the starter
		 */
		private RequestedSessionStarter starter(Queue<FakeHarnessCli> children)
		{
			return (_, _, _) ->
			{
				if (starts.incrementAndGet() == 2)
					secondStarted.countDown();
				started.countDown();
				return children.remove();
			};
		}

		/**
		 * Starts a bridge for the parent session on its own thread.
		 *
		 * @param starter starts the requested sessions
		 * @param input   the bridge's input
		 * @param output  the bridge's output
		 * @return the bridge's result
		 */
		private CompletableFuture<NestedSession> serve(RequestedSessionStarter starter, Reader input, Writer output)
		{
			CompletableFuture<NestedSession> serving = new CompletableFuture<>();
			Thread.ofPlatform().daemon().name("bridge-under-test").start(() ->
			{
				try
				{
					serving.complete(HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, holding),
						manager, options, json, Yielding.fileReplacer(), input, output, starter));
				}
				catch (IOException | RuntimeException e)
				{
					serving.completeExceptionally(e);
				}
			});
			return serving;
		}

		/**
		 * Launches a requested session, as the parent session's command does, and waits for the answer.
		 *
		 * @param patience how long to wait for the answer
		 * @return the launch's exit status
		 * @throws IOException if the launch is not answered in time or fails
		 */
		private int launch(Duration patience) throws IOException
		{
			long deadline = System.nanoTime() + patience.toNanos();
			CountDownLatch written = requested(launches.incrementAndGet());
			return SessionRequestForwarder.forward("claude", new String[]{"--project", project.toString(), "--model",
				"haiku", "--effort", "low"}, new StringReader("{\"type\":\"turn\",\"prompt\":\"nested\"}\n" +
				"{\"type\":\"complete\"}\n"), requests, () ->
				{
					// The launch pauses only after it has written its request
					written.countDown();
					CountDownLatch gate = scanMayRun;
					if (gate != null)
						awaitBounded(gate);
					if (closing)
						throw new IOException("The parent session closed before the runner answered the launch");
					if (System.nanoTime() - deadline > 0)
						throw new IOException("The runner did not answer the launch");
					// The ticker's actions run apart, so that one that waits for the bridge's output does not stop the
					// broker from discovering the launch
					scope.tickerEvery(Duration.ofMillis(100)).tickApart();
					LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(5));
				}, OutputStream.nullOutputStream(), new PrintWriter(new StringWriter(), true));
		}

		/**
		 * Launches a requested session on its own thread, as the parent session's command does, without waiting for the
		 * answer. {@link #close()} waits for the launch to end, because a launch that ends removes its request's lock
		 * and records from the nested session's requests directory, which {@code close()} deletes.
		 *
		 * @param name the thread's name
		 * @throws IllegalStateException if {@link #close()} has begun
		 */
		private void launchApart(String name)
		{
			Thread launchThread = Thread.ofPlatform().daemon().name(name).unstarted(() ->
			{
				try
				{
					launch(Duration.ofSeconds(60));
				}
				catch (IOException | RuntimeException _)
				{
					// The test that needs the launch's outcome launches for itself and reports it
				}
			});
			synchronized (launchLock)
			{
				if (closing)
					throw new IllegalStateException("launchApart called after close began");
				launchThreads.add(launchThread);
			}
			launchThread.start();
		}

		/**
		 * Ends the launches that {@link #launchApart launchApart} started and waits until each has ended, then closes
		 * the parent session. The session is closed even if a launch does not end.
		 *
		 * @throws IOException if a launch does not end within 30 seconds, the wait is interrupted, or the session cannot
		 *                     be closed
		 */
		@Override
		public void close() throws IOException
		{
			List<Thread> snapshot;
			synchronized (launchLock)
			{
				closing = true;
				snapshot = new ArrayList<>(launchThreads);
			}
			CountDownLatch gate = scanMayRun;
			if (gate != null)
				gate.countDown();
			// Closes the process, then the scope, then the temporary folders, whether or not every launch ended
			try (cleanup; scope; process)
			{
				for (Thread launchThread : snapshot)
				{
					try
					{
						launchThread.join(Duration.ofSeconds(30));
					}
					catch (InterruptedException e)
					{
						Thread.currentThread().interrupt();
						throw new IOException("Interrupted while waiting for the launches to end", e);
					}
					if (launchThread.isAlive())
					{
						throw new IOException("Launch thread " + launchThread.getName() +
							" did not end within 30 seconds after closing began");
					}
				}
			}
		}
	}

	/**
	 * Client input that runs an action before its first request and again once the turn has completed, before it sends
	 * its last request.
	 */
	private static final class QuietReader extends Reader
	{
		private final Runnable quiet;
		private final StringReader turn;
		private final CountDownLatch turnCompleted;
		private final StringReader rest;
		private boolean started;
		private boolean turnExhausted;

		/**
		 * Creates the input.
		 *
		 * @param quiet         runs before the first request and once {@code turnCompleted} opens
		 * @param turn          the turn request
		 * @param turnCompleted opens once the bridge has written {@code turn_completed}
		 * @param rest          the requests sent after the turn completed
		 */
		private QuietReader(Runnable quiet, String turn, CountDownLatch turnCompleted, String rest)
		{
			this.quiet = quiet;
			this.turn = new StringReader(turn);
			this.turnCompleted = turnCompleted;
			this.rest = new StringReader(rest);
		}

		@Override
		public int read(char[] buffer, int offset, int length) throws IOException
		{
			if (!started)
			{
				started = true;
				quiet.run();
			}
			if (!turnExhausted)
			{
				int count = turn.read(buffer, offset, length);
				if (count != -1)
					return count;
				turnExhausted = true;
				try
				{
					turnCompleted.await();
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
					throw new IOException("Interrupted while waiting for the turn to complete", e);
				}
				quiet.run();
			}
			return rest.read(buffer, offset, length);
		}

		@Override
		public void close()
		{
			turn.close();
			rest.close();
		}
	}

	/**
	 * Client input that sends a request only after an earlier bridge response has been written, and reports when the
	 * bridge has handled that request.
	 */
	private static final class GatedReader extends Reader
	{
		private final StringReader first;
		private final CountDownLatch gate;
		private final StringReader gated;
		private final CountDownLatch gatedHandled;
		private final StringReader rest;
		private boolean firstExhausted;
		private boolean gatedExhausted;

		/**
		 * Creates input that serves {@code first}, waits for {@code gate}, serves {@code gated}, then opens
		 * {@code gatedHandled} and serves {@code rest}.
		 *
		 * @param first the requests available immediately
		 * @param gate opens once the bridge has written the response that {@code gated} must follow
		 * @param gated one request line sent after {@code gate} opens
		 * @param gatedHandled opened when the bridge asks for input after {@code gated}, which it does only once it
		 *   has handled that request
		 * @param rest the requests after {@code gated}
		 */
		private GatedReader(String first, CountDownLatch gate, String gated, CountDownLatch gatedHandled, String rest)
		{
			this.first = new StringReader(first);
			this.gate = gate;
			this.gated = new StringReader(gated);
			this.gatedHandled = gatedHandled;
			this.rest = new StringReader(rest);
		}

		@Override
		public int read(char[] buffer, int offset, int length) throws IOException
		{
			if (!firstExhausted)
			{
				int count = first.read(buffer, offset, length);
				if (count != -1)
					return count;
				firstExhausted = true;
			}
			if (!gatedExhausted)
			{
				try
				{
					gate.await();
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
					throw new IOException("Interrupted while waiting for the gated bridge input", e);
				}
				int count = gated.read(buffer, offset, length);
				if (count != -1)
					return count;
				gatedExhausted = true;
			}
			gatedHandled.countDown();
			return rest.read(buffer, offset, length);
		}

		@Override
		public void close()
		{
			first.close();
			gated.close();
			rest.close();
		}
	}

	/**
	 * Bridge output that opens a latch once a response containing a marker has been written, then holds the writing
	 * thread until another latch opens.
	 */
	private static final class SignalingWriter extends StringWriter
	{
		private final String marker;
		private final CountDownLatch written;
		private final CountDownLatch release;

		/**
		 * Creates output that signals {@code written} after the first response containing {@code marker}, and holds
		 * the thread that wrote it until {@code release} opens.
		 *
		 * @param marker the text that identifies the awaited response
		 * @param written opened when that response is flushed
		 * @param release opens when the thread that wrote the response may continue
		 */
		private SignalingWriter(String marker, CountDownLatch written, CountDownLatch release)
		{
			this.marker = marker;
			this.written = written;
			this.release = release;
		}

		@Override
		public void flush()
		{
			super.flush();
			if (written.getCount() == 0 || !toString().contains(marker))
				return;
			written.countDown();
			try
			{
				release.await();
			}
			catch (InterruptedException _)
			{
				Thread.currentThread().interrupt();
			}
		}
	}

	/**
	 * Output that opens a latch once for each record that contains a marker.
	 */
	private static final class CountingWriter extends StringWriter
	{
		private final String marker;
		private final CountDownLatch seen;
		private int counted;

		/**
		 * Creates output that counts down {@code seen} for each occurrence of {@code marker} that it is given.
		 *
		 * @param marker the text that identifies the awaited records
		 * @param seen   counts down once for each of them
		 */
		private CountingWriter(String marker, CountDownLatch seen)
		{
			this.marker = marker;
			this.seen = seen;
		}

		@Override
		public void flush()
		{
			super.flush();
			String text = toString();
			int occurrences = 0;
			for (int index = text.indexOf(marker); index != -1; index = text.indexOf(marker, index + marker.length()))
				++occurrences;
			while (counted < occurrences)
			{
				++counted;
				seen.countDown();
			}
		}
	}

	/**
	 * Client output that checks the managed checkpoint when its started and completed responses are delivered.
	 */
	private static final class CheckpointWriter extends Writer
	{
		private final JsonMapper json;
		private final Path checkpoint;
		private final Path reply;
		private final StringBuilder output = new StringBuilder();
		private int observedLines;

		/**
		 * Creates the observing output.
		 *
		 * @param json       parses client responses
		 * @param checkpoint the nested session checkpoint
		 * @param reply      the durable completed-turn response
		 */
		private CheckpointWriter(JsonMapper json, Path checkpoint, Path reply)
		{
			this.json = json;
			this.checkpoint = checkpoint;
			this.reply = reply;
		}

		@Override
		public void write(char[] characters, int offset, int length)
		{
			output.append(characters, offset, length);
		}

		@Override
		public void flush() throws IOException
		{
			List<String> lines = output.toString().lines().toList();
			while (observedLines < lines.size())
			{
				JsonNode event = json.readTree(lines.get(observedLines));
				observedLines += 1;
				String type = event.path("type").asString();
				if (type.equals("started"))
				{
					JsonNode currentCheckpoint = json.readTree(Files.readString(checkpoint));
					requireThat(currentCheckpoint.path("format_version").asInt(), "formatVersion").isEqualTo(1);
					requireThat(currentCheckpoint.path("turn_number").asInt(), "turnNumber").isEqualTo(0);
					requireThat(currentCheckpoint.path("state").asString(), "state").isEqualTo("ready");
				}
				else if (type.equals("turn_completed"))
				{
					JsonNode currentCheckpoint = json.readTree(Files.readString(checkpoint));
					requireThat(currentCheckpoint.path("turn_number").asInt(), "turnNumber").isEqualTo(1);
					requireThat(currentCheckpoint.path("state").asString(), "state").isEqualTo("ready");
					requireThat(json.readTree(Files.readString(reply)), "reply").isEqualTo(event);
				}
			}
		}

		@Override
		public void close()
		{
		}
	}

	/**
	 * Input that supplies one request and then fails, or ends, once a turn has started.
	 */
	private static final class FailingReader extends Reader
	{
		private final StringReader request;
		private final CountDownLatch turnStarted;
		private final boolean fails;

		/**
		 * Creates the input.
		 *
		 * @param request the request text to supply first
		 * @param turnStarted opened when the turn that the request starts is running
		 */
		private FailingReader(String request, CountDownLatch turnStarted)
		{
			this(request, turnStarted, true);
		}

		/**
		 * Creates the input.
		 *
		 * @param request     the request text to supply first
		 * @param turnStarted opened when the turn that the request starts is running
		 * @param fails       {@code true} to fail once the turn runs, {@code false} to end
		 */
		private FailingReader(String request, CountDownLatch turnStarted, boolean fails)
		{
			this.request = new StringReader(request);
			this.turnStarted = turnStarted;
			this.fails = fails;
		}

		/**
		 * Returns input that ends, instead of failing, once the turn that its request starts is running.
		 *
		 * @param request     the request text to supply first
		 * @param turnStarted opened when the turn that the request starts is running
		 * @return the input
		 */
		private static FailingReader ending(String request, CountDownLatch turnStarted)
		{
			return new FailingReader(request, turnStarted, false);
		}

		@Override
		public int read(char[] buffer, int offset, int length) throws IOException
		{
			int count = request.read(buffer, offset, length);
			if (count >= 0)
				return count;
			try
			{
				turnStarted.await();
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				throw new IOException("Interrupted while waiting for the turn to start", e);
			}
			if (!fails)
				return -1;
			throw new IOException("input failed");
		}

		@Override
		public void close()
		{
			request.close();
		}
	}

	/**
	 * The clock of a file replacer, which holds the first replacement that a thread other than the bridge's makes once
	 * it is armed. The bridge's turn makes that replacement once it has started. The replacement waits until the bridge
	 * has interrupted the turn and the bridge's thread then waits, or until the bridge has returned.
	 */
	private static final class TurnWriteGate extends Clock
	{
		private final Thread bridge;
		private final CountDownLatch held = new CountDownLatch(1);
		private final AtomicReference<Hold> hold = new AtomicReference<>(Hold.UNARMED);
		/**
		 * Runs on the held thread while the bridge waits, before the thread goes ahead.
		 */
		private volatile Runnable beforeResuming = () ->
		{
		};

		/**
		 * Creates the clock.
		 *
		 * @param bridge the thread that runs the bridge
		 */
		private TurnWriteGate(Thread bridge)
		{
			this.bridge = bridge;
		}

		/**
		 * Makes the next replacement by another thread wait.
		 */
		private void arm()
		{
			hold.set(Hold.ARMED);
		}

		/**
		 * Sets what the held thread does once the bridge waits, before the thread goes ahead.
		 *
		 * @param action the action
		 */
		private void beforeResuming(Runnable action)
		{
			beforeResuming = action;
		}

		/**
		 * Returns the latch that opens once a replacement waits.
		 *
		 * @return the latch
		 */
		private CountDownLatch held()
		{
			return held;
		}

		/**
		 * Records that the bridge has returned, and lets the held replacement go ahead.
		 *
		 * @return {@code true} if the replacement was still held when the bridge returned
		 */
		private boolean returned()
		{
			return hold.compareAndSet(Hold.HELD, Hold.AFTER_RETURN);
		}

		@Override
		public ZoneId getZone()
		{
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone)
		{
			throw new UnsupportedOperationException();
		}

		@Override
		public Instant instant()
		{
			if (Thread.currentThread() != bridge && hold.compareAndSet(Hold.ARMED, Hold.HELD))
				hold();
			return Instant.now();
		}

		/**
		 * Holds the calling thread until the bridge has interrupted it and then waits, or the bridge has returned.
		 */
		private void hold()
		{
			held.countDown();
			boolean interrupted = false;
			while (hold.get() == Hold.HELD)
			{
				if (Thread.interrupted())
					interrupted = true;
				Thread.State state = bridge.getState();
				if (interrupted && (state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING))
					hold.compareAndSet(Hold.HELD, Hold.BEFORE_RETURN);
				Thread.onSpinWait();
			}
			if (hold.get() == Hold.BEFORE_RETURN)
				beforeResuming.run();
			if (interrupted)
				Thread.currentThread().interrupt();
		}

		/**
		 * The progress of the held replacement.
		 */
		private enum Hold
		{
			/**
			 * No replacement is held.
			 */
			UNARMED,
			/**
			 * The next replacement by another thread is held.
			 */
			ARMED,
			/**
			 * A replacement is held.
			 */
			HELD,
			/**
			 * The replacement went ahead while the bridge waited, before it returned.
			 */
			BEFORE_RETURN,
			/**
			 * The replacement went ahead only once the bridge had returned.
			 */
			AFTER_RETURN
		}
	}
}
