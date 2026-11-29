package com.holdmyspot.cat.codex.optimizer.test;

import static com.holdmyspot.cat.common.optimizer.adapter.fakes.test.SessionRequestFixtures.partOf;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.FileVisitResult.SKIP_SUBTREE;

import com.holdmyspot.cat.codex.CodexSessionHarness;
import com.holdmyspot.cat.codex.CommandShell;
import com.holdmyspot.cat.codex.optimizer.CodexSessions;
import com.holdmyspot.cat.codex.runner.CodexAuthentication;
import com.holdmyspot.cat.codex.runner.CodexRunnerCli;
import com.holdmyspot.cat.codex.runner.CodexSessionLogin;
import com.holdmyspot.cat.codex.runner.test.CodexLoginServices;
import com.holdmyspot.cat.codex.runner.test.CodexSourceHomes;
import com.holdmyspot.cat.codex.secrets.CodexSessionsSecrets;
import com.holdmyspot.cat.codex.test.CodexRollouts;
import com.holdmyspot.cat.common.JvmScope;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PluginInfo;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.adapter.fakes.test.ContractAuthorFixtures;
import com.holdmyspot.cat.common.optimizer.adapter.fakes.test.RoleRuleFixtures;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.DrawStream;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.JudgedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.MappedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.RiskRank;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.execution.EarlyTrialEnd;
import com.holdmyspot.cat.common.optimizer.execution.prompt.JudgePrompt;
import com.holdmyspot.cat.common.optimizer.execution.prompt.TriagePrompt;
import com.holdmyspot.cat.common.optimizer.port.HookInvocation;
import com.holdmyspot.cat.common.optimizer.port.HookRegistration;
import com.holdmyspot.cat.common.optimizer.port.HostLogin;
import com.holdmyspot.cat.common.optimizer.port.LoadedSources;
import com.holdmyspot.cat.common.optimizer.port.PluginBase;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.proposal.JudgeTemplate;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.HarnessProcess;
import com.holdmyspot.cat.common.runner.HarnessProcessResult;
import com.holdmyspot.cat.common.runner.HarnessRunnerBridge;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.LiveNestedSession;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.NestedSessionReceipt;
import com.holdmyspot.cat.common.runner.ResultsCopy;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.fakes.test.RequestingNestedSession;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness.Turn;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests {@link CodexSessions} over the real runner bridge with a scripted harness.
 * <p>
 * Inline rejection and error events use the rate-limit and turn fields documented by codex-cli 0.147.0's
 * <a href="https://github.com/openai/codex/blob/rust-v0.147.0/codex-rs/app-server/README.md">app-server README</a>
 * (Rate limits, Turn events and Errors). Their values are representative parser inputs, not recorded provider outcomes.
 */
public final class CodexSessionsTest
{
	/**
	 * The thread ID that the fake Codex reports.
	 */
	private static final String THREAD_ID = "019a3c1e-7f2b-7d4a-9c3e-5b6a8d2f1e04";
	/**
	 * The model and reasoning effort of a session whose profile the test does not examine.
	 */
	private static final TrialProfile SESSION_PROFILE = new TrialProfile("model-a", "low");
	private static final Duration LIMIT = Duration.ofMinutes(5);

	/**
	 * Creates the test.
	 */
	public CodexSessionsTest()
	{
	}

	/**
	 * Reads the lines of a recorded harness event file.
	 *
	 * @param name the resource name below {@code optimizer}
	 * @return the lines
	 * @throws IOException if the resource cannot be read
	 */
	private static List<String> recorded(String name) throws IOException
	{
		try (InputStream stream = CodexSessionsTest.class.getResourceAsStream("/optimizer/" + name))
		{
			requireThat(stream, "resource").isNotNull();
			return new String(stream.readAllBytes(), UTF_8).lines().toList();
		}
	}

	/**
	 * Creates a port whose runner plays a script.
	 *
	 * @param jvm the borrowed process scope
	 * @param resultsFolder the directory for session folders
	 * @param capacity the shared capacity
	 * @param clock the clock for time limits
	 * @param arguments receives the runner's options for each session
	 * @param script what the harness does, turn by turn
	 * @return the port
	 */
	private static CodexSessions port(JvmScope jvm, Path resultsFolder, HarnessCapacity capacity, Clock clock,
		List<List<String>> arguments, List<Turn> script)
	{
		return port(jvm, resultsFolder, capacity, clock, arguments, script, new CopyOnWriteArrayList<>());
	}

	/**
	 * Creates a port and observes the prompts that CAT sends through the bridge.
	 *
	 * @param jvm the borrowed process scope
	 * @param resultsFolder the directory for session folders
	 * @param capacity the shared capacity
	 * @param clock the clock for time limits
	 * @param arguments receives the runner's options for each session
	 * @param script what the harness does, turn by turn
	 * @param requests receives the decoded prompts in turn order
	 * @return the port
	 */
	private static CodexSessions port(JvmScope jvm, Path resultsFolder, HarnessCapacity capacity, Clock clock,
		List<List<String>> arguments, List<Turn> script, List<String> requests)
	{
		RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, resultsFolder, resultsFolder, List::of, false,
			Map.of(), resultsFolder, capacity, clock, Yielding.fileReplacer());
		return CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (options, input, output) ->
		{
			arguments.add(options);
			ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "codex", script, input,
				output, requests);
		});
	}

	/**
	 * Creates a two-turn test whose retained read and expected reply both settle on turn one.
	 *
	 * @return the test
	 */
	private static PromptTest retainedReadTest()
	{
		TestCase testCase = new TestCase(Map.of("notes", new TestValue.Text("notes.md")), "one");
		MappedAssertion read = new MappedAssertion(new Assertion("notes_read", AssertionKind.EFFECT,
			"read-in-full {{notes}}", "The agent reads the notes."), "read_notes");
		MappedAssertion reply = new MappedAssertion(new Assertion("notes_acknowledged", AssertionKind.EFFECT,
			"exact-text turn=1 {{expected_outcome}}", "The agent acknowledges the notes with {{expected_outcome}}."),
			"acknowledge_notes");
		return new PromptTest("retained_notes", new RiskRank(1), List.of("read_notes", "acknowledge_notes"), List.of(),
			"The notes file is available.", List.of("Read {{notes}}.", "Check again."), Duration.ofSeconds(30),
			"The agent reads the notes and replies one.", List.of(), List.of(new VariableDeclaration("notes",
				"the notes file")), List.of(), List.of(testCase), List.of(read, reply), List.of(), List.of(),
			Optional.empty());
	}

	/**
	 * Serves a real runner bridge whose process publishes its native rollout before a turn returns.
	 *
	 * @param jvm the borrowed process scope
	 * @param arguments the runner options
	 * @param input the bridge input
	 * @param output the bridge output
	 * @param received records each turn prompt
	 * @param notes the complete tool result retained in the child rollout
	 * @throws IOException if the bridge fixture cannot be created or served
	 */
	private static void serveLiveEvidence(JvmScope jvm, List<String> arguments, java.io.Reader input,
		java.io.Writer output, List<String> received, String notes) throws IOException
	{
		serveLiveEvidence(jvm, arguments, input, output, received, List.of(notes, notes), false);
	}

	/**
	 * Serves a real runner bridge whose process publishes the requested rollout contents before each turn returns.
	 *
	 * @param jvm the borrowed process scope
	 * @param arguments the runner options
	 * @param input the bridge input
	 * @param output the bridge output
	 * @param received records each turn prompt
	 * @param snapshots the child tool result text for each turn
	 * @param malformedFirst indicates that the first child rollout contains malformed JSON
	 * @throws IOException if the bridge fixture cannot be created or served
	 */
	private static void serveLiveEvidence(JvmScope jvm, List<String> arguments, java.io.Reader input,
		java.io.Writer output, List<String> received, List<String> snapshots, boolean malformedFirst) throws IOException
	{
		Path resultsFolder = Path.of(ScriptedHarness.optionValue(arguments, "--results"));
		HarnessRunnerOptions options = HarnessRunnerOptions.parse(arguments.toArray(String[]::new), "codex",
			HarnessTemporaryRoot.of(resultsFolder));
		NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), resultsFolder, Clock.systemUTC(),
			Yielding.fileReplacer());
		NestedSession nestedSession = manager.create("codex");
		Path project = nestedSession.directory().resolve("project");
		Path notesFile = project.resolve("notes.md");
		Files.writeString(notesFile, snapshots.getLast(), UTF_8);
		manager.snapshotProject(nestedSession);
		manager.initialize(nestedSession, options.artifact(), options.project(), "fixture", arguments);
		HarnessProcess process = new HarnessProcess()
		{
			private int turn;
			private boolean closed;

			@Override
			public Optional<String> harnessSessionId()
			{
				// No launcher copies the nested session, so the session is named after the nested session, whose folder holds
				// its results
				return Optional.of(nestedSession.id());
			}

			@Override
			public void prepareTurn()
			{
			}

			@Override
			public HarnessProcessResult sendTurn(String request) throws IOException
			{
				received.add(request);
				turn += 1;
				Path transcripts = Files.createDirectories(nestedSession.sessionTranscripts());
				Files.writeString(transcripts.resolve("rollout-root.jsonl"), "{\"type\":\"session_meta\"}\n",
					UTF_8);
				Path child = transcripts.resolve("rollout-child.jsonl");
				String evidence;
				if (malformedFirst && turn == 1)
					evidence = "{malformed";
				else
					evidence = RecordedTrial.toolResult(snapshots.get(Math.min(turn - 1, snapshots.size() - 1)));
				Files.writeString(child, evidence + "\n", UTF_8);
				String reply;
				if (turn == 1)
					reply = "one";
				else
					reply = "two";
				return new HarnessProcessResult(0, "", "", true, reply, List.of(reply));
			}

			@Override
			public boolean isAlive()
			{
				return !closed;
			}

			@Override
			public void close()
			{
				closed = true;
			}
		};
		try (process)
		{
			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nestedSession, process, new TestHarnessRunnerScope()),
				manager, options, JsonMapper.builder().build(), Yielding.fileReplacer(), input, output);
		}
	}

	/**
	 * Serves a session through the public forwarder, waiting for each streamed turn before returning its completion.
	 *
	 * @param jvm the borrowed process scope
	 * @param arguments the runner options
	 * @param input the session's streamed turn records
	 * @param output receives the forwarded session records
	 * @param snapshots the child tool result text by turn
	 * @param malformedFirst indicates that the first child rollout contains malformed JSON
	 * @param received records each forwarded turn prompt
	 * @throws IOException if the forwarding fixture cannot be created or served
	 */
	private static void serveForwardedEvidence(JvmScope jvm, List<String> arguments, java.io.Reader input,
		java.io.Writer output, List<String> snapshots, boolean malformedFirst, List<String> received) throws IOException
	{
		Path resultsFolder = Path.of(ScriptedHarness.optionValue(arguments, "--results"));
		Path requests = Files.createDirectories(resultsFolder.resolve("requests"));
		Path artifact = Files.createDirectories(resultsFolder.resolve("artifact"));
		Path source = Path.of(ScriptedHarness.optionValue(arguments, "--project"));
		String initialNotes = Files.readString(source.resolve("notes.md"), UTF_8);
		Path responses = resultsFolder.resolve("responses");
		AtomicInteger pauseCount = new AtomicInteger();
		String[] requestId = {""};
		Path[] responseDirectory = {null};
		JsonMapper json = JsonMapper.builder().build();
		SignallingReader records = new SignallingReader(input, received);
		try (WatchService watcher = FileSystems.getDefault().newWatchService())
		{
			requests.register(watcher, StandardWatchEventKinds.ENTRY_CREATE);
			Pause pause = () ->
			{
				int current = pauseCount.incrementAndGet();
				if (current == 1)
				{
					Path archive;
					try (Stream<Path> files = Files.list(requests))
					{
						archive = files.filter(path -> path.getFileName().toString().endsWith(".tar")).findFirst().
							orElseThrow(() -> new IOException("The forwarded request was not published"));
					}
					requestId[0] = archive.getFileName().toString().replace(".tar", "");
					responseDirectory[0] = Files.createDirectories(responses.resolve(requestId[0]));
					Files.writeString(responseDirectory[0].resolve("transcript.jsonl"), startedRecord(), UTF_8);
					return;
				}
				if (current % 2 == 0)
				{
					records.awaitRecord(current / 2);
					return;
				}
				int recordNumber = (current - 1) / 2;
				Path next = awaitForwardedRecord(requests, requestId[0], recordNumber, watcher);
				JsonNode record = json.readTree(next.toFile());
				if (recordNumber == 1)
				{
					writeForwardedSnapshot(responseDirectory[0], snapshots.getFirst(), malformedFirst, initialNotes);
					Files.writeString(responseDirectory[0].resolve("transcript.jsonl"), startedRecord() +
						completedRecord("one"), UTF_8);
					return;
				}
				if (record.path("type").asString().equals("turn"))
				{
					writeForwardedSnapshot(responseDirectory[0], snapshots.getLast(), false, initialNotes);
					Files.writeString(responseDirectory[0].resolve("transcript.jsonl"), startedRecord() +
						completedRecord("one") + completedRecord("two"), UTF_8);
					return;
				}
				writeForwardedResults(jvm, json, source, artifact, responseDirectory[0]);
			};
			List<String> forwardArguments = List.of("--results", resultsFolder.toString(), "--project", source.toString(),
				"--artifact", artifact.toString(), "--model", "model-a", "--effort", "low");
			SessionRequestForwarder.serve(SessionRequestForwarder.Route.SERVER, "test command", "codex", artifact,
				forwardArguments, records, output, requests, pause);
		}
	}

	/**
	 * Signals when the forwarded session writes each input record, allowing the fixture to publish only after it.
	 */
	private static final class SignallingReader extends java.io.FilterReader
	{
		private final CountDownLatch[] records = {new CountDownLatch(1), new CountDownLatch(1),
			new CountDownLatch(1)};
		private final List<String> received;
		private final StringBuilder line = new StringBuilder();
		private int record;

		/**
		 * Creates a reader that observes line boundaries.
		 *
		 * @param input the session input
		 * @param received records each forwarded turn prompt
		 */
		private SignallingReader(java.io.Reader input, List<String> received)
		{
			super(input);
			this.received = received;
		}

		@Override
		public int read(char[] characters, int offset, int length) throws IOException
		{
			// TurnFeed queues the previous complete lines before reading again. Signalling inside the previous
			// read lets the forwarder's poll miss that queue insertion and then wait for its own unpublished file.
			for (int index = 0; index < record; index += 1)
				records[index].countDown();
			int count = super.read(characters, offset, length);
			for (int index = offset; index < offset + count; index += 1)
			{
				if (characters[index] != '\n')
				{
					line.append(characters[index]);
					continue;
				}
				JsonNode value = JsonMapper.builder().build().readTree(line.toString());
				if (value.path("type").asString().equals("turn"))
					received.add(value.path("prompt").asString());
				line.setLength(0);
				if (record < records.length)
					record += 1;
			}
			return count;
		}

		/**
		 * Waits until the requested record has been read.
		 *
		 * @param number one-based record number
		 * @throws IOException if the record is not written in time or waiting is interrupted
		 */
		private void awaitRecord(int number) throws IOException
		{
			try
			{
				if (!records[number - 1].await(5, TimeUnit.SECONDS))
					throw new IOException("The session did not write record " + number);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				throw new IOException("Interrupted while waiting for session record " + number, e);
			}
		}
	}

	/**
	 * Waits for a particular streamed record and reports its absence with the request files observed.
	 *
	 * @param requests the request stream directory
	 * @param requestId the request identifier
	 * @param number the record number
	 * @param watcher observes new request files
	 * @return the published record
	 * @throws IOException if the record cannot be observed
	 */
	private static Path awaitForwardedRecord(Path requests, String requestId, int number, WatchService watcher)
		throws IOException
	{
		Path record = requests.resolve(requestId + ".turn-" + number + ".json");
		while (!Files.exists(record))
		{
			try
			{
				WatchKey key = watcher.poll(5, TimeUnit.SECONDS);
				if (key == null)
				{
					List<String> observed;
					try (Stream<Path> files = Files.list(requests))
					{
						observed = files.map(path -> path.getFileName().toString()).toList();
					}
					throw new IOException("No streamed record appeared: " + record + "; request files: " + observed);
				}
				key.pollEvents();
				key.reset();
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				throw new IOException("Interrupted while waiting for a forwarded turn", e);
			}
		}
		return record;
	}

	/**
	 * Returns the forwarded started record and the record that reports the thread's ID.
	 *
	 * @return the records
	 */
	private static String startedRecord()
	{
		return "{\"type\":\"started\"}\n{\"type\":\"session_id\",\"session_id\":\"" + THREAD_ID + "\"}\n";
	}

	/**
	 * Returns a forwarded completed-turn record.
	 *
	 * @param reply the assistant reply
	 * @return the record
	 */
	private static String completedRecord(String reply)
	{
		return "{\"type\":\"turn_completed\",\"assistant_response\":\"" + reply +
			"\",\"assistant_messages\":[\"" + reply + "\"]}\n";
	}

	/**
	 * Writes a turn's project and native transcript snapshot into the response.
	 *
	 * @param response the response directory
	 * @param text the child tool result text
	 * @param malformed indicates whether to write malformed JSON instead
	 * @param initialNotes the original project file contents
	 * @throws IOException if the snapshot cannot be written
	 */
	private static void writeForwardedSnapshot(Path response, String text, boolean malformed, String initialNotes)
		throws IOException
	{
		Path turnCopy = Files.createDirectories(response.resolve("turn-copy"));
		Path project = Files.createDirectories(turnCopy.resolve("project"));
		Path initialProject = Files.createDirectories(turnCopy.resolve("initial-project"));
		Files.writeString(project.resolve("notes.md"), text, UTF_8);
		Files.writeString(initialProject.resolve("notes.md"), initialNotes, UTF_8);
		Path transcripts = Files.createDirectories(turnCopy.resolve("artifacts/session-transcripts"));
		Files.writeString(transcripts.resolve("rollout-root.jsonl"),
			"{\"type\":\"session_meta\"}\n", UTF_8);
		String line = RecordedTrial.toolResult(text);
		if (malformed)
			line = "{malformed";
		Files.writeString(transcripts.resolve("rollout-child.jsonl"), line + "\n", UTF_8);
	}

	/**
	 * Writes the valid results-copy response that completes the forwarder protocol.
	 *
	 * @param jvm the borrowed process scope
	 * @param json the response mapper
	 * @param source the session project
	 * @param artifact the CAT artifact
	 * @param response the response directory
	 * @throws IOException if the results copy or response cannot be written
	 */
	private static void writeForwardedResults(JvmScope jvm, JsonMapper json, Path source, Path artifact, Path response)
		throws IOException
	{
		Path childRoot = response.resolve("child-results");
		NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), childRoot, Clock.systemUTC(),
			Yielding.fileReplacer());
		NestedSession child = manager.create("codex");
		Files.writeString(child.directory().resolve("project/notes.md"), Files.readString(source.resolve("notes.md")),
			UTF_8);
		Files.createDirectories(child.directory().resolve("initial-project"));
		Files.writeString(child.directory().resolve("initial-project/notes.md"),
			Files.readString(source.resolve("notes.md")), UTF_8);
		Path raw = Files.writeString(child.directory().resolve("artifacts/result.jsonl"), "result\n", UTF_8);
		Path nativeRoot = Files.createDirectories(child.directory().resolve("artifacts/session-transcripts"));
		Path rootCopy = nativeRoot.resolve("rollout-root.jsonl");
		Path childCopy = nativeRoot.resolve("rollout-child.jsonl");
		Files.writeString(rootCopy, "{\"type\":\"session_meta\"}\n", UTF_8);
		Files.writeString(childCopy, RecordedTrial.toolResult(Files.readString(source.resolve("notes.md"))) + "\n",
			UTF_8);
		Path receipt = child.directory().resolve("artifacts/receipt.json");
		NestedSessionReceipt.write(json, Yielding.fileReplacer(), receipt, child, raw, List.of(rootCopy, childCopy));
		manager.initialize(child, artifact, source, "fixture", List.of("fixture"));
		manager.markCompleted(child);
		Path kept = response.resolve("results-copy");
		requireThat(ResultsCopy.copy(child.directory(), kept).incomplete(), "resultsCopy").isEmpty();
		ObjectNode result = json.createObjectNode().put("format_version", 1).put("id", response.getFileName().toString()).
			put("harness", "codex").put("status", "completed").put("reason", "").put("session_id", THREAD_ID).
			put("transcript", response.resolve("transcript.jsonl").toString()).put("receipt", receipt.toString()).
			put("results_copy", kept.toString());
		json.writeValue(response.resolve("response.json").toFile(), result);
	}

	/**
	 * Returns the roles whose runner options are checked.
	 *
	 * @return the session roles
	 */
	@DataProvider
	public Object[][] sessionRoles()
	{
		return new Object[][] {{SessionRole.TRIAL}, {SessionRole.JUDGE}, {SessionRole.TRIAGE},
			{SessionRole.PROMPT_AUTHOR}, {SessionRole.CONTRACT_AUTHOR}};
	}

	/**
	 * Verifies that a trial passes exactly its plugins to the runner, CAT as the artifact to install and every other
	 * plugin on its own, that a trial without CAT does not install it, and that every other session installs no plugin
	 * and runs from the port's artifact.
	 *
	 * @param role the session's role
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(dataProvider = "sessionRoles", timeOut = 120_000)
	public void passesPluginsOnlyForTrialSessions(SessionRole role)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E20
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-role-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				Path artifact = plugin(RoleRuleFixtures.write(root.resolve("artifact")), "cat");
				RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, root.resolve("results"), List::of,
					true, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().
					newCodexSessions(settings, (options, input, output) ->
				{
					arguments.add(options);
					ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "codex",
						List.of(Turn.replies("ok")), input, output);
				});
				// CAT is recognized by its manifest's repository, whatever the user named it
				Path cat = plugin(root.resolve("plugins/workflow"), "workflow");
				Files.writeString(cat.resolve(".codex-plugin/plugin.json"), "{\"name\": \"workflow\", \"repository\": \"" +
					PluginInfo.CAT_REPOSITORY + "\"}\n");
				Path tools = plugin(root.resolve("plugins/tools"), "tools");
				List<Path> plugins = List.of();
				if (role == SessionRole.TRIAL)
					plugins = List.of(tools, cat);

				SessionResult result = await(sessions.start(new SessionRequest(role, partOf(role), source, List.of("brief"),
					List.of(), LIMIT, SESSION_PROFILE, TestWorkspace.NONE, plugins)));

				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				requireThat(arguments.size(), "arguments.size()").isEqualTo(1);
				List<String> options = arguments.getFirst();
				// Requirement: R-I9
				requireThat(options, "options").doesNotContain("--session-requests");
				if (role == SessionRole.TRIAL)
				{
					requireThat(options, "options").contains("--install-cat");
					requireThat(ScriptedHarness.optionValue(options, "--artifact"), "artifact").isEqualTo(cat.toString());
					requireThat(options.subList(0, 2), "plugin").isEqualTo(List.of("--plugin", tools.toString()));
					requireThat(options.lastIndexOf("--plugin"), "lastPlugin").isEqualTo(0);

					requireThat(await(sessions.start(new SessionRequest(role, partOf(role), source, List.of("brief"),
						List.of(), LIMIT, SESSION_PROFILE, TestWorkspace.NONE, List.of(tools)))), "withoutCat").
						isInstanceOf(SessionResult.Completed.class);
					requireThat(arguments.getLast(), "withoutCatOptions").doesNotContain("--install-cat");
					requireThat(ScriptedHarness.optionValue(arguments.getLast(), "--artifact"), "withoutCatArtifact").
						isEqualTo(artifact.toString());
					return;
				}
				requireThat(options, "options").doesNotContain("--install-cat").doesNotContain("--plugin");
				requireThat(ScriptedHarness.optionValue(options, "--artifact"), "artifact").isEqualTo(artifact.toString());
			}
		}
	}

	/**
	 * Writes a plugin manifest into a directory.
	 *
	 * @param directory the plugin directory
	 * @param name the plugin's name
	 * @return the directory
	 * @throws IOException if the manifest cannot be written
	 */
	private static Path plugin(Path directory, String name) throws IOException
	{
		Files.createDirectories(directory.resolve(".codex-plugin"));
		Files.writeString(directory.resolve(".codex-plugin/plugin.json"), "{\"name\": \"" + name + "\"}\n");
		return directory;
	}

	/**
	 * Returns each session role with a part that it may request.
	 *
	 * @return the roles and parts
	 */
	@DataProvider
	public Object[][] sessionParts()
	{
		return new Object[][] {{SessionRole.TRIAL, Part.DEVELOPMENT}, {SessionRole.TRIAL, Part.HELD_OUT},
			{SessionRole.JUDGE, Part.HELD_OUT}, {SessionRole.TRIAGE, Part.DEVELOPMENT},
			{SessionRole.PROMPT_AUTHOR, Part.DEVELOPMENT}, {SessionRole.CONTRACT_AUTHOR, Part.DEVELOPMENT}};
	}

	/**
	 * Verifies that the held-out results folder beside the results folder exists before the session starts, that a
	 * session of the held-out part runs under it and is denied nothing, and that a session of the development part runs
	 * under the results folder and passes each listed held-out directory and the held-out results folder to the runner
	 * through {@code --deny-read}.
	 *
	 * @param role the session's role
	 * @param part the part that the session may read
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(dataProvider = "sessionParts", timeOut = 120_000)
	public void deniesHeldOutReadsToDevelopmentSessions(SessionRole role, Part part)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E24
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-denied-reads-")).
					toRealPath();
				Path source = Files.createDirectories(root.resolve("source"));
				Path artifact = RoleRuleFixtures.write(root.resolve("artifact"));
				Path heldOut = Files.createDirectories(root.resolve("campaign/held_out"));
				Path resultsFolder = root.resolve("results");
				Path heldOutResultsFolder = root.resolve("results-held_out");
				RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, resultsFolder,
					() -> List.of(heldOut),
					false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				List<Boolean> heldOutResultsFolderExisted = new CopyOnWriteArrayList<>();
				CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().
					newCodexSessions(settings, (options, input, output) ->
				{
					arguments.add(options);
					heldOutResultsFolderExisted.add(Files.isDirectory(heldOutResultsFolder));
					ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "codex",
						List.of(Turn.replies("ok")), input, output);
				});

				SessionResult result = await(sessions.start(new SessionRequest(role, part, source, List.of("brief"),
					List.of(), LIMIT, SESSION_PROFILE)));

				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				requireThat(arguments.size(), "arguments.size()").isEqualTo(1);
				requireThat(heldOutResultsFolderExisted, "heldOutResultsFolderExisted").isEqualTo(List.of(true));
				List<String> denied = new ArrayList<>();
				List<String> options = arguments.get(0);
				for (int i = 0; i < options.size() - 1; ++i)
				{
					if (options.get(i).equals("--deny-read"))
						denied.add(options.get(i + 1));
				}
				Path expectedResultsFolder;
				List<String> expectedDenied;
				if (part == Part.HELD_OUT)
				{
					expectedResultsFolder = heldOutResultsFolder;
					expectedDenied = List.of();
				}
				else
				{
					expectedResultsFolder = resultsFolder;
					expectedDenied = List.of(heldOut.toString(), heldOutResultsFolder.toString());
				}
				requireThat(ScriptedHarness.optionValue(options, "--results"), "resultsFolder").
					isEqualTo(expectedResultsFolder.toString());
				requireThat(denied, "denied").isEqualTo(expectedDenied);
				requireThat(((SessionResult.Completed) result).transcript().startsWith(expectedResultsFolder), "transcript").
					isTrue();
			}
		}
	}

	/**
	 * Verifies that a contract author session receives its draft directory and the context file of the contract tools
	 * as the workspace files that the runner copies into the session's project, and that the runner denies the session
	 * reading only the held-out locations, so that the session may run the launcher and write the draft and the
	 * proposal file in its project.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void contractAuthorWritesDraftAndRunsTools()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-contract-author-")).
				toRealPath();
			Path source = Files.createDirectories(root.resolve("source"));
			Path artifact = RoleRuleFixtures.write(root.resolve("artifact"));
			Path heldOut = Files.createDirectories(root.resolve("campaign/held_out"));
			Path launcher = root.resolve("image/bin/prompt-optimizer");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, root.resolve("results"),
				() -> List.of(heldOut), false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(),
				Yielding.fileReplacer());
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			List<List<String>> received = new CopyOnWriteArrayList<>();
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().
				newCodexSessions(settings, (options, input, output) ->
			{
				arguments.add(options);
				received.add(ContractAuthorFixtures.regularFiles(Path.of(ScriptedHarness.optionValue(options,
					"--workspace"))));
				ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "codex",
					List.of(Turn.replies("ok")), input, output);
			});

			SessionResult result = await(sessions.start(new SessionRequest(SessionRole.CONTRACT_AUTHOR,
				Part.DEVELOPMENT, source, List.of("brief"), List.of(), LIMIT, SESSION_PROFILE,
				ContractAuthorFixtures.files(JsonMapper.builder().build()), List.of())));

			requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
			List<String> options = arguments.getFirst();
			requireThat(ScriptedHarness.optionValue(options, "--project"), "project").isEqualTo(source.toString());
			requireThat(received, "received").isEqualTo(List.of(ContractAuthorFixtures.FILES));
			List<Path> denied = new ArrayList<>();
			for (int i = 0; i < options.size() - 1; ++i)
			{
				if (options.get(i).equals("--deny-read"))
					denied.add(Path.of(options.get(i + 1)));
			}
			requireThat(denied, "denied").isEqualTo(List.of(heldOut, root.resolve("results-held_out")));
			for (Path path : denied)
				requireThat(launcher.startsWith(path), "launcher.startsWith(" + path + ")").isFalse();
		}
	}

	/**
	 * Verifies that a development session started for a campaign in a session's CAT session directory runs under that
	 * session's results folder and is denied reading the {@code held_out} directories of the campaigns of every session
	 * and the session's held-out results folder.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void deniesHeldOutReadsInSessionDirectory()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-session-denied-")).
				toRealPath();
			Path source = Files.createDirectories(root.resolve("source"));
			Path artifact = RoleRuleFixtures.write(root.resolve("artifact"));
			JsonMapper json = JsonMapper.builder().build();
			String sessionId = "2c4e6a8b-1d3f-4a5c-9e7b-0f2d4c6e8a1b";
			String otherSessionId = "5a7c9e1b-3d2f-4a6b-8c0e-9f1d3b5a7c2e";
			SessionDirectory session = GitProjects.openSession(root, sessionId, CodexSessionHarness.HARNESS,
				root.resolve("configuration"), Instant.EPOCH, json);
			Path heldOut = Files.createDirectories(session.campaigns().resolve("c1/held_out"));
			Path otherHeldOut = Files.createDirectories(root.resolve(".cat/sessions/" + otherSessionId +
				"/optimizer/c2/held_out"));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, session.resultsFolder("codex"),
				() -> List.of(heldOut, otherHeldOut), false, Map.of(), root, HarnessCapacity.unlimited(),
				Clock.systemUTC(), Yielding.fileReplacer());
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().
				newCodexSessions(settings, (options, input, output) ->
			{
				arguments.add(options);
				ScriptedHarness.serve(Path.of(ScriptedHarness.optionValue(options, "--results")), "codex",
					List.of(Turn.replies("ok")), input, output);
			});

			SessionResult result = await(sessions.start(new SessionRequest(SessionRole.PROMPT_AUTHOR,
				Part.DEVELOPMENT, source, List.of("brief"), List.of(), LIMIT, SESSION_PROFILE)));

			requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
			List<String> options = arguments.getFirst();
			Path sessionDirectory = root.resolve(".cat/sessions/" + sessionId);
			requireThat(ScriptedHarness.optionValue(options, "--results"), "resultsFolder").
				isEqualTo(sessionDirectory.resolve("optimizer-nested-sessions/codex").toString());
			List<String> denied = new ArrayList<>();
			for (int i = 0; i < options.size() - 1; ++i)
			{
				if (options.get(i).equals("--deny-read"))
					denied.add(options.get(i + 1));
			}
			requireThat(denied, "denied").isEqualTo(List.of(
				sessionDirectory.resolve("optimizer/c1/held_out").toString(),
				root.resolve(".cat/sessions/" + otherSessionId + "/optimizer/c2/held_out").toString(),
				sessionDirectory.resolve("optimizer-nested-sessions/codex-held_out").toString()));
		}
	}

	/**
	 * Creates a request.
	 *
	 * @param source the directory that the session works in
	 * @param readOnly the evidence that the session may read
	 * @param turns the turns
	 * @return the request
	 */
	private static SessionRequest request(Path source, List<Path> readOnly, String... turns)
	{
		return request(SESSION_PROFILE, source, readOnly, turns);
	}

	/**
	 * Creates a request under a profile.
	 *
	 * @param profile the model and reasoning effort that the session starts under
	 * @param source the directory that the session works in
	 * @param readOnly the evidence that the session may read
	 * @param turns the turns
	 * @return the request
	 */
	private static SessionRequest request(TrialProfile profile, Path source, List<Path> readOnly, String... turns)
	{
		return new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT, source, List.of(turns), readOnly, LIMIT, profile);
	}

	/**
	 * Waits for a session's result.
	 *
	 * @param handle the session
	 * @return the result
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session could not determine a result
	 * @throws TimeoutException if the session does not end
	 */
	private static SessionResult await(SessionHandle handle)
		throws InterruptedException, ExecutionException, TimeoutException
	{
		return handle.completion().toCompletableFuture().get(60, TimeUnit.SECONDS);
	}

	/**
	 * Verifies that CAT preserves prompt and response order through the bridge, records the unchanged event lines,
	 * selects the nested session's project directory, removes its isolated home and derives usage and prompt sources from
	 * recorded events. The observed model, reasoning effort and parsed rate-limit windows are retained in the completed
	 * result.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void completesEveryTurnWithObservedEvidence()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E13
			// Requirement: R-E16
			// Requirement: R-E6
			// Requirement: R-C12
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				List<String> events = new ArrayList<>(recorded("codex-children.jsonl"));
				events.addAll(recorded("codex-hooks.jsonl"));
				List<Turn> script = List.of(Turn.replies("first", events.toArray(String[]::new)),
					Turn.replies("second"));
				List<String> requests = new CopyOnWriteArrayList<>();
				CodexSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					new CopyOnWriteArrayList<>(), script, requests);

				SessionResult result = await(sessions.start(request(source, List.of(), "one \"quoted\"", "two\nlines")));

				requireThat(requests, "requests").isEqualTo(List.of("one \"quoted\"", "two\nlines"));
				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				SessionResult.Completed completed = (SessionResult.Completed) result;
				requireThat(completed.responses(), "responses").isEqualTo(List.of(List.of("first"), List.of("second")));
				requireThat(completed.model(), "model").isEqualTo("gpt-6-luna");
				requireThat(completed.reasoning(), "reasoning").isEqualTo("medium");
				requireThat(completed.usage(), "usage").isEqualTo(new TokenUsage(203_636, 148_992, 1_626, 531));
				requireThat(completed.windows(), "windows").isEqualTo(List.of(
					new RateLimitWindow(0.36, Instant.ofEpochSecond(1_791_046_710L))));
				requireThat(Files.readAllLines(completed.transcript()), "transcript").isEqualTo(events);
				requireThat(completed.effects(), "effects").isEqualTo(completed.transcript().getParent().getParent().
					resolve("project"));
				requireThat(completed.effects(), "effects").isDirectory();
				requireThat(Files.exists(completed.effects().resolveSibling("home")), "homeExists").isFalse();
				requireThat(completed.promptSources(), "promptSources").contains("hook:sessionStart plugin ");
			}
		}
	}

	/**
	 * Verifies that the completed trial carries root tool calls selected and reconciled from recorded events.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test
	public void completesWithRootToolCalls()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C9
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				List<String> events = recorded("codex-tool-calls.jsonl");
				CodexSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					new CopyOnWriteArrayList<>(), List.of(Turn.replies("done", events.toArray(String[]::new))));

				SessionResult result = await(sessions.start(request(source, List.of(), "run commands")));

				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				SessionResult.Completed completed = (SessionResult.Completed) result;
				requireThat(completed.toolCalls(), "toolCalls").isEqualTo(List.of(
					new ToolCall("commandExecution", "/bin/bash -lc true", 1),
					new ToolCall("commandExecution", "/bin/bash -lc false", 1), new ToolCall("wait", null, null)));
			}
		}
	}

	/**
	 * Creates a port whose runner must never be started.
	 *
	 * @param jvm the borrowed process scope
	 * @param root the directory for session folders and the host configuration
	 * @param environment the host environment
	 * @return the port
	 */
	private static CodexSessions loginPort(JvmScope jvm, Path root, Map<String, String> environment)
	{
		return loginPort(jvm, root, environment, AuthenticationOptions.DEFAULT);
	}

	/**
	 * Creates a port whose runner must never be started, for a command that names a source home and a class.
	 *
	 * @param jvm the borrowed process scope
	 * @param root the directory for session folders and the host configuration
	 * @param environment the host environment
	 * @param authentication the command's choice of source home and gateway login class
	 * @return the port
	 */
	private static CodexSessions loginPort(JvmScope jvm, Path root, Map<String, String> environment,
		AuthenticationOptions authentication)
	{
		RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of, false,
			environment, root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer(), Optional.empty(),
			null, authentication);
		return CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (options, input, output) ->
		{
			throw new AssertionError("A login classification must not start a session");
		});
	}

	/**
	 * Verifies that the port classifies a source home whose provider names a base URL as the class that the command
	 * declares, without starting a session, while the runner's own Codex folder holds an API-key login.
	 *
	 * @throws IOException if a credential fixture cannot be created
	 */
	@Test(timeOut = 120_000)
	public void classifiesASubscriptionLogin() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E7, R-I15
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-")).
					toRealPath();
				CodexSourceHomes.apiKeyLogin(root);
				Path home = CodexSourceHomes.create(root, "home");
				CodexSourceHomes.secret(home.resolve("key"));
				CodexSourceHomes.configuration(home.resolve(".codex"), """
					model_provider = "gateway"
					[model_providers.gateway]
					base_url = "https://gateway.example/v1"
					[model_providers.gateway.auth]
					command = "sh"
					args = ["-c", "cat ~/key"]
					""");

				HostLogin login = loginPort(jvm, root, Map.of(Platform.current().homeVariable(), home.toString()),
					new AuthenticationOptions(Optional.empty(), Optional.of(HostLogin.SUBSCRIPTION), false)).hostLogin();

				requireThat(login, "login").isEqualTo(HostLogin.SUBSCRIPTION);
			}
		}
	}

	/**
	 * Verifies that the port classifies a source home whose {@code auth.json} holds an API key as an API-key login,
	 * while the runner's own Codex folder holds a ChatGPT sign-in.
	 *
	 * @throws IOException if a credential fixture cannot be created
	 */
	@Test(timeOut = 120_000)
	public void classifiesAnApiKeyLogin() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E7, R-I15
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-")).
					toRealPath();
				CodexSourceHomes.signInLogin(root);
				Path home = CodexSourceHomes.create(root, "home");
				CodexSourceHomes.apiKeyLogin(home.resolve(".codex"));

				HostLogin login = loginPort(jvm, root, Map.of(Platform.current().homeVariable(), home.toString())).
					hostLogin();

				requireThat(login, "login").isEqualTo(HostLogin.API_KEY);
			}
		}
	}

	/**
	 * Verifies that the port records the source home that a command names, the names of the parts that its sessions
	 * take and their class as its evidence, with no secret, and records none inside a nested session, whose runner
	 * already recorded its own.
	 *
	 * @throws IOException if a credential fixture cannot be created
	 */
	@Test(timeOut = 120_000)
	public void recordsSourceHomeEvidence() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I15
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-")).
					toRealPath();
				Path home = CodexSourceHomes.create(root, "home");
				CodexSourceHomes.apiKeyLogin(home.resolve(".codex"));
				Map<String, String> environment = Map.of(Platform.current().homeVariable(),
					root.resolve("runner").toString());

				AuthenticationEvidence evidence = loginPort(jvm, root, environment,
					new AuthenticationOptions(Optional.of(home), Optional.empty(), false)).authentication().orElseThrow();

				requireThat(evidence.home(), "home").isEqualTo(home);
				requireThat(evidence.parts(), "parts").isEqualTo(List.of(".codex/auth.json"));
				requireThat(evidence.loginClass(), "loginClass").isEqualTo(HostLogin.API_KEY);
				requireThat(evidence.toJson(JsonMapper.builder().build()).toString(), "json").
					doesNotContain(CodexSourceHomes.SECRET);

				Map<String, String> nested = Map.of(HarnessEnvironment.NESTED_SESSION_VARIABLE,
					HarnessEnvironment.NESTED_SESSION_VALUE);
				requireThat(loginPort(jvm, root, nested).authentication().isPresent(), "nestedEvidence").isFalse();
			}
		}
	}

	/**
	 * Verifies that the port records a login that the keyring may hold, under the {@code keyring} or {@code auto}
	 * store, as unknown, because only the request server's login service reads the keyring and it has not read it
	 * yet, and that once the service has read an API key from the keyring, the runner records an API-key login.
	 *
	 * @throws IOException if a credential fixture cannot be created
	 */
	@Test(timeOut = 120_000)
	public void recordsKeyringLoginAsItsServiceReadsIt() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E7, R-I15
			String keyringKey = "{\"auth_mode\": \"apikey\", \"OPENAI_API_KEY\": \"" + CodexSourceHomes.SECRET + "\"}";
			try (TemporaryDirectories cleanup = new TemporaryDirectories();
				CodexLoginService service = CodexLoginServices.start(cleanup, new CodexLoginServices.Keyring(keyringKey)))
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-")).
					toRealPath();
				Map<String, String> runner = Map.of(Platform.current().homeVariable(), root.resolve("runner").toString());
				for (String store : List.of("keyring", "auto"))
				{
					Path home = CodexSourceHomes.create(root, store);
					CodexSourceHomes.configuration(home.resolve(".codex"), "cli_auth_credentials_store = \"" + store +
						"\"\n");
					AuthenticationOptions options = new AuthenticationOptions(Optional.of(home), Optional.empty(), false);
					CodexSessions port = loginPort(jvm, root, runner, options);

					requireThat(port.authentication().orElseThrow().loginClass(), store + "Recorded").
						isEqualTo(HostLogin.UNKNOWN);
					requireThat(port.hostLogin(), store + "HostLogin").isEqualTo(HostLogin.UNKNOWN);

					Map<String, String> environment = CodexLoginServices.runnerEnvironment(service, runner);
					try (CodexSessionLogin login = CodexAuthentication.read(options, environment, Platform.current()).
						open(environment))
					{
						requireThat(login.evidence().loginClass(), store + "Opened").isEqualTo(HostLogin.API_KEY);
					}
				}
			}
		}
	}

	/**
	 * Verifies that inside a nested session the port classifies the host as the class that the nested session's
	 * runner states in {@code CAT_HOST_LOGIN}, because the nested session's commands may not read its source home.
	 *
	 * @throws IOException if a fixture cannot be created
	 */
	@Test(timeOut = 120_000)
	public void classifiesTheLoginThatTheRunnerStates() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I15
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				CodexSourceHomes.apiKeyLogin(root);
				HostLogin login = loginPort(jvm, root, Map.of(HarnessEnvironment.NESTED_SESSION_VARIABLE,
					HarnessEnvironment.NESTED_SESSION_VALUE, "CAT_HOST_LOGIN", "subscription")).hostLogin();
				requireThat(login, "login").isEqualTo(HostLogin.SUBSCRIPTION);
			}
		}
	}

	/**
	 * Verifies that inside a nested session whose runner states no class and whose home holds no login, the port
	 * reports an unknown login.
	 *
	 * @throws IOException if a credential fixture cannot be created
	 */
	@Test(timeOut = 120_000)
	public void classifiesAMissingLoginAsUnknown() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E7
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));

				HostLogin login = loginPort(jvm, root, Map.of(HarnessEnvironment.NESTED_SESSION_VARIABLE,
					HarnessEnvironment.NESTED_SESSION_VALUE)).hostLogin();

				requireThat(login, "login").isEqualTo(HostLogin.UNKNOWN);
			}
		}
	}

	/**
	 * Verifies that the runner receives the session's source as its project and is told to keep the nested session,
	 * because the session folder holds the session's evidence.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void startsTheRunnerWithTheSessionsSource()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E13
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				CodexSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					arguments, List.of(Turn.replies("ok")));

				await(sessions.start(request(source, List.of(), "judge")));

				requireThat(arguments.size(), "arguments.size()").isEqualTo(1);
				List<String> options = arguments.get(0);
				requireThat(ScriptedHarness.optionValue(options, "--project"), "project").isEqualTo(source.toString());
			}
		}
	}

	/**
	 * Verifies that a judge request sends its source as the project and each evidence path as read-only evidence.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void passesJudgeEvidenceToRunnerReadOnly()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E13
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				Path first = Files.createDirectories(root.resolve("evidence-1"));
				Path second = Files.createDirectories(root.resolve("evidence-2"));
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				CodexSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					arguments, List.of(Turn.replies("ok")));
				SessionRequest request = new SessionRequest(SessionRole.JUDGE, Part.HELD_OUT, source, List.of("judge"),
					List.of(first, second), LIMIT, SESSION_PROFILE);

				SessionResult result = await(sessions.start(request));

				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				requireThat(arguments.size(), "arguments.size()").isEqualTo(1);
				List<String> options = arguments.get(0);
				requireThat(ScriptedHarness.optionValue(options, "--project"), "project").isEqualTo(source.toString());
				requireThat(options.stream().filter("--read-only-evidence"::equals).count(), "evidenceCount").isEqualTo(2L);
				int firstEvidence = options.indexOf("--read-only-evidence");
				requireThat(firstEvidence, "firstEvidence").isGreaterThanOrEqualTo(0);
				requireThat(options.subList(firstEvidence, firstEvidence + 4), "evidenceOptions").isEqualTo(List.of(
					"--read-only-evidence", first.toString(), "--read-only-evidence", second.toString()));
			}
		}
	}

	/**
	 * Verifies that a trial asks the runner for session transcripts, so that the tool results its agents received can
	 * be read, and that a judge does not.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void trialsAskForSessionTranscripts()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I7
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				CodexSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					arguments, List.of(Turn.replies("ok")));

				await(sessions.start(request(source, List.of(), "trial")));
				await(sessions.start(new SessionRequest(SessionRole.JUDGE, Part.HELD_OUT, source, List.of("judge"),
					List.of(), LIMIT, SESSION_PROFILE)));

				requireThat(arguments.size(), "arguments.size()").isEqualTo(2);
				requireThat(arguments.get(0).contains("--session-transcripts"), "trial").isTrue();
				requireThat(arguments.get(1).contains("--session-transcripts"), "judge").isFalse();
			}
		}
	}

	/**
	 * Verifies that real trial evidence settles after one completed turn when the native child rollout has the full read.
	 *
	 * @throws IOException if the runner fixture cannot be created or read
	 * @throws InterruptedException if waiting for the bridge return is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session or runner fixture does not finish
	 */
	@Test(timeOut = 120_000)
	public void completeRetainedReadEndsBeforeTurnTwo()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "codex-live-evidence-"));
			Path source = Files.createDirectories(root.resolve("source"));
			String notes = "These notes are complete and exact.";
			Files.writeString(source.resolve("notes.md"), notes, UTF_8);
			Path resultsFolder = root.resolve("results");
			List<String> turns = new CopyOnWriteArrayList<>();
			CountDownLatch bridgeReturned = new CountDownLatch(1);
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, resultsFolder, List::of, false,
				Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings,
				(arguments, input, output) ->
				{
					try
					{
						serveLiveEvidence(jvm, arguments, input, output, turns, notes);
					}
					finally
					{
						bridgeReturned.countDown();
					}
				});
			PromptTest test = retainedReadTest();
			TestCase testCase = test.testCases().getFirst();
			SessionRequest request = new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT, source,
				List.of("Read notes.md.", "Check again."), List.of(), LIMIT, SESSION_PROFILE).
				withTurnObserver(EarlyTrialEnd.forTest(test, testCase, sessions));

			SessionResult result = await(sessions.start(request));

			requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
			SessionResult.Completed completed = (SessionResult.Completed) result;
			requireThat(sessions.readEvidence(completed.transcript()).received(), "receivedEvidence").
				isEqualTo(List.of(notes));
			requireThat(completed.endedEarly(), "endedEarly").isTrue();
			requireThat(completed.responses(), "responses").isEqualTo(List.of(List.of("one")));
			requireThat(completed.requestedTurns(), "requestedTurns").isEqualTo(2);
			requireThat(completed.turnsNotRun(), "turnsNotRun").isEqualTo(List.of(2));
			requireThat(completed.settledAssertions(), "settledAssertions").
				isEqualTo(Map.of("notes_read", 1, "notes_acknowledged", 1));
			requireThat(turns, "turns").isEqualTo(List.of("Read notes.md."));
			requireThat(bridgeReturned.await(5, TimeUnit.SECONDS), "bridgeReturned").isTrue();
		}
	}

	/**
	 * Verifies that an incomplete retained read after turn one does not settle the trial before turn two.
	 *
	 * @throws IOException if the runner fixture cannot be created or read
	 * @throws InterruptedException if waiting for the bridge return is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session or runner fixture does not finish
	 */
	@Test(timeOut = 120_000)
	public void incompleteRetainedReadKeepsSecondTurn()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "codex-live-incomplete-"));
			Path source = Files.createDirectories(root.resolve("source"));
			String notes = "These notes are complete and exact.";
			Files.writeString(source.resolve("notes.md"), notes, UTF_8);
			Path resultsFolder = root.resolve("results");
			List<String> turns = new CopyOnWriteArrayList<>();
			CountDownLatch bridgeReturned = new CountDownLatch(1);
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, resultsFolder, List::of, false,
				Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings,
				(arguments, input, output) ->
				{
					try
					{
						serveLiveEvidence(jvm, arguments, input, output, turns,
							List.of("These notes are", notes), false);
					}
					finally
					{
						bridgeReturned.countDown();
					}
				});
			PromptTest test = retainedReadTest();
			SessionRequest request = new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT, source,
				List.of("Read notes.md.", "Check again."), List.of(), LIMIT, SESSION_PROFILE).
				withTurnObserver(EarlyTrialEnd.forTest(test, test.testCases().getFirst(), sessions));

			SessionResult.Completed completed = (SessionResult.Completed) await(sessions.start(request));

			requireThat(completed.endedEarly(), "endedEarly").isFalse();
			requireThat(completed.responses(), "responses").isEqualTo(List.of(List.of("one"), List.of("two")));
			requireThat(turns, "turns").isEqualTo(List.of("Read notes.md.", "Check again."));
			requireThat(bridgeReturned.await(5, TimeUnit.SECONDS), "bridgeReturned").isTrue();
		}
	}

	/**
	 * Verifies that malformed retained rollout evidence fails the observer with its source line before turn two.
	 *
	 * @throws IOException if the runner fixture cannot be created or read
	 * @throws InterruptedException if waiting for the bridge return is interrupted
	 * @throws TimeoutException if the session or runner fixture does not finish
	 */
	@Test(timeOut = 120_000)
	public void malformedRetainedRecordStopsObserver()
		throws IOException, InterruptedException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "codex-live-malformed-"));
			Path source = Files.createDirectories(root.resolve("source"));
			Files.writeString(source.resolve("notes.md"), "These notes are complete and exact.", UTF_8);
			Path resultsFolder = root.resolve("results");
			List<String> turns = new CopyOnWriteArrayList<>();
			CountDownLatch bridgeReturned = new CountDownLatch(1);
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, resultsFolder, List::of, false,
				Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings,
				(arguments, input, output) ->
				{
					try
					{
						serveLiveEvidence(jvm, arguments, input, output, turns, List.of("unused"), true);
					}
					finally
					{
						bridgeReturned.countDown();
					}
				});
			PromptTest test = retainedReadTest();
			SessionRequest request = new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT, source,
				List.of("Read notes.md.", "Check again."), List.of(), LIMIT, SESSION_PROFILE).
				withTurnObserver(EarlyTrialEnd.forTest(test, test.testCases().getFirst(), sessions));

			ExecutionException failure = null;
			try
			{
				await(sessions.start(request));
			}
			catch (ExecutionException e)
			{
				failure = e;
			}

			requireThat(failure, "failure").isNotNull();
			requireThat(failure.getCause(), "failure.cause").isInstanceOf(IOException.class);
			requireThat(failure.getCause().getMessage(), "failure.message").contains("rollout-child.jsonl:1");
			requireThat(turns, "turns").isEqualTo(List.of("Read notes.md."));
			requireThat(bridgeReturned.await(5, TimeUnit.SECONDS), "bridgeReturned").isTrue();
		}
	}

	/**
	 * Verifies that a forwarded complete read settles before the second turn is sent.
	 *
	 * @throws IOException if the runner fixture cannot be created or read
	 * @throws InterruptedException if waiting for the forwarder to return is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session or forwarder fixture does not finish
	 */
	@Test(timeOut = 120_000)
	public void completeForwardedReadEndsBeforeTurnTwo()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "codex-forwarded-evidence-"));
			Path source = Files.createDirectories(root.resolve("source"));
			String notes = "These notes are complete and exact.";
			Files.writeString(source.resolve("notes.md"), notes, UTF_8);
			List<String> turns = new CopyOnWriteArrayList<>();
			CountDownLatch bridgeReturned = new CountDownLatch(1);
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings,
				(arguments, input, output) ->
				{
					try
					{
						serveForwardedEvidence(jvm, arguments, input, output, List.of(notes, notes), false, turns);
					}
					finally
					{
						bridgeReturned.countDown();
					}
				});
			PromptTest test = retainedReadTest();
			TestCase testCase = test.testCases().getFirst();
			SessionRequest request = new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT, source,
				List.of("Read notes.md.", "Check again."), List.of(), LIMIT, SESSION_PROFILE).
				withTurnObserver(EarlyTrialEnd.forTest(test, testCase, sessions));

			SessionResult result = await(sessions.start(request));

			requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
			SessionResult.Completed completed = (SessionResult.Completed) result;
			requireThat(sessions.readEvidence(completed.transcript()).received(), "receivedEvidence").
				isEqualTo(List.of(notes));
			requireThat(completed.endedEarly(), "endedEarly").isTrue();
			requireThat(completed.responses(), "responses").isEqualTo(List.of(List.of("one")));
			requireThat(completed.turnsNotRun(), "turnsNotRun").isEqualTo(List.of(2));
			requireThat(completed.settledAssertions(), "settledAssertions").
				isEqualTo(Map.of("notes_read", 1, "notes_acknowledged", 1));
			requireThat(turns, "turns").isEqualTo(List.of("Read notes.md."));
			requireThat(bridgeReturned.await(5, TimeUnit.SECONDS), "bridgeReturned").isTrue();
		}
	}

	/**
	 * Verifies that a forwarded incomplete read keeps the second turn available.
	 *
	 * @throws IOException if the runner fixture cannot be created or read
	 * @throws InterruptedException if waiting for the forwarder to return is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session or forwarder fixture does not finish
	 */
	@Test(timeOut = 120_000)
	public void incompleteForwardedReadKeepsSecondTurn()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "codex-forwarded-incomplete-"));
			Path source = Files.createDirectories(root.resolve("source"));
			String notes = "These notes are complete and exact.";
			Files.writeString(source.resolve("notes.md"), notes, UTF_8);
			List<String> turns = new CopyOnWriteArrayList<>();
			CountDownLatch bridgeReturned = new CountDownLatch(1);
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings,
				(arguments, input, output) ->
				{
					try
					{
						serveForwardedEvidence(jvm, arguments, input, output, List.of("These notes are", notes), false,
							turns);
					}
					finally
					{
						bridgeReturned.countDown();
					}
				});
			PromptTest test = retainedReadTest();
			SessionRequest request = new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT, source,
				List.of("Read notes.md.", "Check again."), List.of(), LIMIT, SESSION_PROFILE).
				withTurnObserver(EarlyTrialEnd.forTest(test, test.testCases().getFirst(), sessions));

			SessionResult.Completed completed = (SessionResult.Completed) await(sessions.start(request));

			requireThat(completed.endedEarly(), "endedEarly").isFalse();
			requireThat(completed.responses(), "responses").isEqualTo(List.of(List.of("one"), List.of("two")));
			requireThat(turns, "turns").isEqualTo(List.of("Read notes.md.", "Check again."));
			requireThat(bridgeReturned.await(5, TimeUnit.SECONDS), "bridgeReturned").isTrue();
		}
	}

	/**
	 * Verifies that malformed forwarded rollout evidence fails before a second turn is sent.
	 *
	 * @throws IOException if the runner fixture cannot be created or read
	 * @throws InterruptedException if waiting for the forwarder to return is interrupted
	 * @throws TimeoutException if the session or forwarder fixture does not finish
	 */
	@Test(timeOut = 120_000)
	public void malformedForwardedRecordStopsObserver()
		throws IOException, InterruptedException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "codex-forwarded-malformed-"));
			Path source = Files.createDirectories(root.resolve("source"));
			Files.writeString(source.resolve("notes.md"), "These notes are complete and exact.", UTF_8);
			List<String> turns = new CopyOnWriteArrayList<>();
			CountDownLatch bridgeReturned = new CountDownLatch(1);
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings,
				(arguments, input, output) ->
				{
					try
					{
						serveForwardedEvidence(jvm, arguments, input, output, List.of("unused"), true, turns);
					}
					finally
					{
						bridgeReturned.countDown();
					}
				});
			PromptTest test = retainedReadTest();
			SessionRequest request = new SessionRequest(SessionRole.TRIAL, Part.DEVELOPMENT, source,
				List.of("Read notes.md.", "Check again."), List.of(), LIMIT, SESSION_PROFILE).
				withTurnObserver(EarlyTrialEnd.forTest(test, test.testCases().getFirst(), sessions));

			ExecutionException failure = null;
			try
			{
				await(sessions.start(request));
			}
			catch (ExecutionException e)
			{
				failure = e;
			}

			requireThat(failure, "failure").isNotNull();
			requireThat(failure.getCause(), "failure.cause").isInstanceOf(IOException.class);
			requireThat(failure.getCause().getMessage(), "failure.message").contains("rollout-child.jsonl:1");
			requireThat(turns, "turns").isEqualTo(List.of("Read notes.md."));
			requireThat(bridgeReturned.await(5, TimeUnit.SECONDS), "bridgeReturned").isTrue();
		}
	}

	/**
	 * Verifies that a session under a tool-output token limit passes the limit to the Codex runner, and that a
	 * session without one passes no limit.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void passesTheToolOutputTokenLimit()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C19
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				List<List<String>> arguments = new CopyOnWriteArrayList<>();
				CodexSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					arguments, List.of(Turn.replies("ok")));

				await(sessions.start(request(new TrialProfile("gpt-6-luna", "low", 5000), source, List.of(), "limited")));
				await(sessions.start(request(new TrialProfile("gpt-6-luna", "low"), source, List.of(), "unlimited")));

				requireThat(arguments.size(), "arguments.size()").isEqualTo(2);
				List<String> limited = arguments.get(0);
				requireThat(ScriptedHarness.optionValue(limited, "--tool-output-token-limit"), "limit").isEqualTo("5000");
				requireThat(ScriptedHarness.optionValue(limited, "--effort"), "effort").isEqualTo("low");
				requireThat(arguments.get(1).contains("--tool-output-token-limit"), "unlimited").isFalse();
			}
		}
	}

	/**
	 * Verifies that CAT classifies its requested interrupt as Interrupted and retains the parsed windows when the
	 * bridge supplies a terminal completion. The app-server README documents interrupted completion; this test makes
	 * no claim about the native harness's stop timing.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void reportsRequestedInterrupt()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E15
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				CountDownLatch entered = new CountDownLatch(1);
				List<String> events = recorded("codex-children.jsonl");
				List<Turn> script = List.of(Turn.blocksUntilInterrupted(events.toArray(String[]::new)).announcing(entered),
					Turn.replies("never"));
				CodexSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					new CopyOnWriteArrayList<>(), script);
				SessionHandle handle = sessions.start(request(source, List.of(), "one", "two"));
				requireThat(entered.await(60, TimeUnit.SECONDS), "entered").isTrue();

				handle.interrupt();

				SessionResult result = await(handle);
				requireThat(result, "result").isInstanceOf(SessionResult.Interrupted.class);
				requireThat(result.windows().size(), "windows.size()").isEqualTo(1);
			}
		}
	}

	/**
	 * Verifies that a provider rejection for a rate limit holds the harness's sessions until the reported reset time,
	 * and that the session sends no further turn.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void classifiesRateLimitRejection()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E6
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				String rejected = "{\"method\":\"account/rateLimits/updated\",\"params\":{\"rateLimits\":" +
					"{\"primary\":{\"usedPercent\":100,\"windowDurationMins\":300,\"resetsAt\":1791000000}," +
					"\"secondary\":null,\"rateLimitReachedType\":\"primary\"}}}";
				List<String> requests = new CopyOnWriteArrayList<>();
				Instant resetsAt = Instant.ofEpochSecond(1_791_000_000L);
				HarnessCapacity capacity = HarnessCapacity.of(jvm.fileLocks(),
					root.resolve("locks"), 1, () ->
				{
					throw new AssertionError("The session must not wait for capacity");
				}, Clock.fixed(resetsAt.minus(Duration.ofHours(1)), ZoneOffset.UTC));
				CodexSessions sessions = port(jvm, root.resolve("results"), capacity, Clock.systemUTC(),
					new CopyOnWriteArrayList<>(),
					List.of(Turn.replies("limit", rejected), Turn.replies("never")), requests);

				SessionResult result = await(sessions.start(request(source, List.of(), "one", "two")));

				requireThat(result, "result").isEqualTo(new SessionResult.RateLimited(new HarnessCapacity.Hold(resetsAt, 0),
					List.of(new RateLimitWindow(1.0, resetsAt))));
				requireThat(capacity.hold(), "hold").isEqualTo(new HarnessCapacity.Hold(resetsAt, 0));
				requireThat(requests, "requests").isEqualTo(List.of("one"));
			}
		}
	}

	/**
	 * Verifies that CAT classifies an error result as an infrastructure failure, names the failed status and sends no
	 * further turn.
	 *
	 * @throws IOException if a fixture cannot be created or read
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException if the session cannot determine a result
	 * @throws TimeoutException if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void classifiesErrorResultAsFailure()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-E13
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-sessions-"));
				Path source = Files.createDirectories(root.resolve("source"));
				String started = "{\"method\":\"thread/started\",\"params\":{\"thread\":{\"id\":\"root\"," +
					"\"parentThreadId\":null,\"model\":\"gpt-6-luna\",\"reasoningEffort\":\"medium\"}}}";
				String error = "{\"method\":\"turn/completed\",\"params\":{\"threadId\":\"root\",\"turn\":" +
					"{\"status\":\"failed\",\"error\":{\"message\":\"details\"}}}}";
				List<String> requests = new CopyOnWriteArrayList<>();
				CodexSessions sessions = port(jvm, root.resolve("results"), HarnessCapacity.unlimited(), Clock.systemUTC(),
					new CopyOnWriteArrayList<>(), List.of(Turn.replies("oops", started, error), Turn.replies("never")), requests);

				SessionResult result = await(sessions.start(request(source, List.of(), "one", "two")));

				requireThat(result, "result").isEqualTo(new SessionResult.Failed(
					"Codex turn finished with status failed", List.of()));
				requireThat(requests, "requests").isEqualTo(List.of("one"));
			}
		}
	}

	/**
	 * Verifies that the instruction file that a Codex trial reads at the project root is {@code AGENTS.override.md}
	 * when it exists and {@code AGENTS.md} otherwise, and that a project with neither has none.
	 *
	 * @throws IOException if the files cannot be written
	 */
	@Test
	public void derivesAgentsInstructions() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-instructions-"));
			Path project = Files.createDirectories(root.resolve("project"));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (_, _, _) ->
			{
			});

			requireThat(sessions.loadedSources(project, List.of()).trials(), "none").isEmpty();
			Files.writeString(project.resolve("AGENTS.md"), "Instructions");
			requireThat(paths(sessions.loadedSources(project, List.of()).trials()), "agents").
				isEqualTo(List.of("AGENTS.md"));
			Files.writeString(project.resolve("AGENTS.override.md"), "Override");
			requireThat(paths(sessions.loadedSources(project, List.of()).trials()), "override").
				isEqualTo(List.of("AGENTS.override.md"));
		}
	}

	/**
	 * Verifies that an empty override leaves the ordinary project instructions selected, and that two empty
	 * instruction files contribute no derived source.
	 *
	 * @throws IOException if the fixture cannot be written or scanned
	 */
	@Test
	public void ignoresEmptyAgentsInstructions() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-empty-instructions-"));
			Path project = Files.createDirectories(root.resolve("project"));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (_, _, _) ->
			{
			});
			Files.writeString(project.resolve("AGENTS.override.md"), "");
			Files.writeString(project.resolve("AGENTS.md"), "Project instructions");

			requireThat(paths(sessions.loadedSources(project, List.of()).trials()), "ordinaryInstructions").
				isEqualTo(List.of("AGENTS.md"));

			Files.writeString(project.resolve("AGENTS.md"), "");

			requireThat(sessions.loadedSources(project, List.of()).trials(), "emptyInstructions").isEmpty();
		}
	}

	/**
	 * Verifies that configured fallback filenames follow the two standard instruction names, preserve their configured
	 * order and skip empty files.
	 *
	 * @throws IOException if the fixture cannot be written or scanned
	 */
	@Test
	public void discoversConfiguredInstructionFallbacks() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-fallback-instructions-"));
			Path project = Files.createDirectories(root.resolve("project"));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (_, _, _) ->
			{
			});
			Files.writeString(root.resolve("config.toml"), """
				project_doc_fallback_filenames = [
				  'GUIDE.md',
				  'TEAM.md',
				]
				""");
			Files.writeString(project.resolve("GUIDE.md"), "");
			Files.writeString(project.resolve("TEAM.md"), "Team instructions");

			requireThat(paths(sessions.loadedSources(project, List.of()).trials()), "nonemptyFallback").
				isEqualTo(List.of("TEAM.md"));

			Files.writeString(project.resolve("GUIDE.md"), "Guide instructions");

			requireThat(paths(sessions.loadedSources(project, List.of()).trials()), "firstFallback").
				isEqualTo(List.of("GUIDE.md"));

			Files.writeString(project.resolve("AGENTS.md"), "Project instructions");

			requireThat(paths(sessions.loadedSources(project, List.of()).trials()), "standardInstructions").
				isEqualTo(List.of("AGENTS.md"));

			Files.writeString(project.resolve("AGENTS.override.md"), "Override instructions");

			requireThat(paths(sessions.loadedSources(project, List.of()).trials()), "overrideInstructions").
				isEqualTo(List.of("AGENTS.override.md"));
		}
	}

	/**
	 * Verifies that an explicit zero-byte limit disables instruction discovery, while an absent limit or a positive
	 * limit preserves the selected project file.
	 *
	 * @throws IOException if the fixture cannot be written or scanned
	 */
	@Test
	public void honorsDisabledProjectInstructions() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-disabled-instructions-"));
			Path project = Files.createDirectories(root.resolve("project"));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (_, _, _) ->
			{
			});
			Files.writeString(project.resolve("AGENTS.override.md"), "Override instructions");
			Files.writeString(root.resolve("config.toml"), "project_doc_max_bytes = 0\n");

			requireThat(sessions.loadedSources(project, List.of()).trials(), "disabledInstructions").isEmpty();

			Files.writeString(root.resolve("config.toml"), "");

			requireThat(paths(sessions.loadedSources(project, List.of()).trials()), "defaultLimit").
				isEqualTo(List.of("AGENTS.override.md"));

			Files.writeString(root.resolve("config.toml"), "project_doc_max_bytes = 32_768\n");

			requireThat(paths(sessions.loadedSources(project, List.of()).trials()), "positiveLimit").
				isEqualTo(List.of("AGENTS.override.md"));
		}
	}

	/**
	 * Verifies that malformed inherited instruction settings fail discovery with an I/O error.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void rejectsMalformedInstructionSettings() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-invalid-instructions-"));
			Path project = Files.createDirectories(root.resolve("project"));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (_, _, _) ->
			{
			});
			Path configuration = root.resolve("config.toml");
			Files.writeString(configuration, "project_doc_fallback_filenames = [\n");
			Files.writeString(project.resolve("AGENTS.md"), "Project instructions");

			IOException failure = null;
			try
			{
				sessions.loadedSources(project, List.of());
			}
			catch (IOException e)
			{
				failure = e;
			}

			requireThat(failure, "failure").isNotNull();
			requireThat(failure.getMessage(), "message").contains("Cannot parse Codex instruction settings from " +
				configuration);
			requireThat(failure.getMessage(), "message").contains("line 2, column 1");
			requireThat(failure.getCause(), "wrapperCause").isInstanceOf(IOException.class);
			tools.jackson.core.JacksonException parserFailure =
				(tools.jackson.core.JacksonException) failure.getCause().getCause();
			requireThat(parserFailure.getLocation().getLineNr(), "line").isEqualTo(2);
			requireThat(parserFailure.getLocation().getColumnNr(), "column").isEqualTo(1);
		}
	}

	/**
	 * Verifies that malformed project configuration fails source discovery.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void rejectsInvalidProjectConfiguration() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-invalid-project-config-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path configuration = project.resolve(".codex/config.toml");
			write(configuration, "[mcp_servers.docs\n");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (_, _, _) ->
			{
			});

			IOException failure = null;
			try
			{
				sessions.loadedSources(project, List.of());
			}
			catch (IOException e)
			{
				failure = e;
			}
			requireThat(failure, "failure").isNotNull();
			requireThat(failure.getMessage(), "message").contains(configuration.toAbsolutePath().normalize().toString());
		}
	}

	/**
	 * Verifies that a nonregular user configuration path fails source discovery.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void rejectsInvalidUserConfiguration() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-invalid-user-config-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path configuration = Files.createDirectory(root.resolve("config.toml"));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (_, _, _) ->
			{
			});

			IOException failure = null;
			try
			{
				sessions.loadedSources(project, List.of());
			}
			catch (IOException e)
			{
				failure = e;
			}
			requireThat(failure, "failure").isNotNull();
			requireThat(failure.getMessage(), "message").contains(configuration.toAbsolutePath().normalize().toString());
		}
	}

	/**
	 * Verifies that empty and comment-only TOML configurations preserve the empty defaults.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void acceptsEmptyTomlConfiguration() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-empty-toml-config-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path projectConfiguration = project.resolve(".codex/config.toml");
			Path home = Files.createDirectories(root.resolve("home"));
			write(projectConfiguration, "# no project MCP servers\n");
			write(home.resolve("config.toml"), "\n# no user plugins or MCP servers\n");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), home, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (_, _, _) ->
			{
			});

			requireThat(sessions.loadedSources(project, List.of()).homeOnly(), "homeOnly").isEmpty();
		}
	}

	/**
	 * Returns the paths of derived sources.
	 *
	 * @param sources the sources
	 * @return their paths
	 */
	private static List<String> paths(List<DerivedSource> sources)
	{
		return sources.stream().map(DerivedSource::path).toList();
	}

	/**
	 * Verifies that a project file that a hook of the project's {@code .codex/hooks.json} or a server of the project's
	 * {@code .codex/config.toml} runs is listed with the hook's event or the server's name, and that a program name and
	 * a missing file are left out.
	 *
	 * @throws IOException if the files cannot be written
	 */
	@Test
	public void derivesFilesThatHooksAndServersRun() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-commands-"));
			Path project = Files.createDirectories(root.resolve("project"));
			write(project.resolve(".codex/hooks.json"), """
				{"hooks": {"SessionStart": [{"hooks": [{"type": "command", "command": "bash scripts/start.sh"}]}], \
				"Stop": [{"hooks": [{"type": "command", "command": "./missing.sh"}]}]}}""");
			write(project.resolve(".codex/config.toml"), """
				model = "gpt-5.5"

				[mcp_servers.docs]
				command = "python3"
				args = ["servers/docs.py", "--verbose"]
				""");
			for (String file : List.of("scripts/start.sh", "servers/docs.py"))
				write(project.resolve(file), "script");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (_, _, _) ->
			{
			});

			List<DerivedSource> expected = List.of(
				new DerivedSource("scripts/start.sh", "The SessionStart hook of `.codex/hooks.json` runs this file"),
				new DerivedSource("servers/docs.py", "The MCP server `docs` of `.codex/config.toml` runs this file"));
			LoadedSources loaded = sessions.loadedSources(project, List.of());
			requireThat(loaded.trials(), "trials").isEqualTo(expected);
			requireThat(loaded.production(), "production").isEqualTo(expected);
		}
	}

	/**
	 * Verifies that the user's sessions, but not trials, run each hook of the user's {@code hooks.json}, each plugin
	 * that the user's configuration enables and the trial plugins do not hold, and each MCP server that the user's
	 * configuration does not disable.
	 *
	 * @throws IOException if the files cannot be written
	 */
	@Test
	public void listsUserConfigurationThatTrialsLack() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-user-configuration-"));
			Path project = Files.createDirectories(root.resolve("project"));
			Path configuration = root.resolve("codex");
			write(configuration.resolve("hooks.json"), """
				{"hooks": {"SessionStart": [{"hooks": [{"type": "command", "command": "~/start.sh"}]}]}}""");
			write(configuration.resolve("config.toml"), """
				[mcp_servers.docs]
				command = "node"

				[mcp_servers.docs.tools.search]
				approval_mode = "approve"

				[mcp_servers.web]
				url = "https://example.com/mcp"

				[mcp_servers.off]
				command = "off"
				enabled = false

				[plugins."tools@market"]
				enabled = true

				[plugins."extra@market"]
				enabled = true

				[plugins."off@market"]
				enabled = false
				""");
			List<PluginBase> plugins = List.of(new PluginBase(new TrialPlugin("tools@market", "b".repeat(64),
				new TrialPlugin.Installed(), List.of(), null), root.resolve("tools")));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), configuration, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (_, _, _) ->
			{
			});

			String hooksFile = PortablePaths.text(configuration.resolve("hooks.json"));
			String configurationFile = PortablePaths.text(configuration.resolve("config.toml"));
			requireThat(sessions.loadedSources(project, plugins).homeOnly(), "homeOnly").isEqualTo(List.of(
				"the SessionStart hook `~/start.sh` of `" + hooksFile + "`",
				"the plugin `extra@market`",
				"the MCP server `docs` of `" + configurationFile + "`",
				"the MCP server `web` of `" + configurationFile + "`"));
		}
	}

	/**
	 * Verifies that the hooks that run before the model acts are the command hooks of {@code .codex/hooks.json} that
	 * run when a session starts or when the user submits a prompt; that each runs in Codex's command shell, with
	 * {@code commandWindows} on Windows; and that each receives the empty harness home in {@code CODEX_HOME}.
	 *
	 * @throws IOException if the files cannot be written
	 */
	@Test
	public void listsEarlyHooks() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-early-hooks-"));
			Path project = Files.createDirectories(root.resolve("project"));
			write(project.resolve(".codex/hooks.json"), """
				{"hooks": {"SessionStart": [{"matcher": "^(startup|resume)$", "hooks": [{"type": "command", \
				"command": "start.sh", "commandWindows": "start.cmd"}]}], \
				"Stop": [{"hooks": [{"type": "command", "command": "stop.sh"}]}]}}""");
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (_, _, _) ->
			{
			});
			Path home = root.resolve("home");

			List<HookInvocation> hooks = sessions.earlyHooks(project, List.of(), Optional.of(home), "Hello");

			requireThat(hooks.size(), "hooks.size()").isEqualTo(1);
			HookInvocation start = hooks.getFirst();
			requireThat(start.name(), "name").isEqualTo("the SessionStart hook `start.sh` of `.codex/hooks.json`");
			List<String> command;
			if (CommandShell.current() == CommandShell.POWERSHELL)
				command = CommandShell.POWERSHELL.processArguments("start.cmd", Map.of());
			else
				command = List.of("bash", "-c", "start.sh");
			requireThat(start.command(), "command").isEqualTo(command);
			requireThat(start.environment().get("CODEX_HOME"), "CODEX_HOME").
				isEqualTo(home.resolve(".codex").toString());
		}
	}

	/**
	 * Verifies that the hooks that Codex trials register are those of the project's {@code .codex/hooks.json}, of each
	 * hooks file that a plugin's manifest names and of each declaration that its manifest holds inline, or of the
	 * plugin's {@code hooks/hooks.json} when its manifest declares no hooks; and that a hooks file that a project-built
	 * plugin's mapping copies from the project is named as
	 * the project's file.
	 *
	 * @throws IOException if the files cannot be written
	 */
	@Test
	public void listsHookRegistrations() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-hooks-"));
			Path project = Files.createDirectories(root.resolve("project"));
			write(project.resolve(".codex/hooks.json"), """
				{"hooks": {"PreToolUse": [{"matcher": "shell", "hooks": [{"type": "command", "command": "check.sh"}]}]}}""");
			write(project.resolve("plugin/hooks/hooks.json"), """
				{"hooks": {"UserPromptSubmit": [{"hooks": [{"type": "command", "command": "mapped.sh"}]}]}}""");

			Path tools = root.resolve("tools");
			write(tools.resolve(".codex-plugin/plugin.json"), """
				{"name": "tools", "hooks": ["./extra/hooks.json", "./broken.json", \
				{"hooks": {"Stop": [{"hooks": [{"type": "command", "command": "stop.sh"}]}]}}]}""");
			write(tools.resolve("hooks/hooks.json"), """
				{"hooks": {"PostToolUse": [{"hooks": [{"type": "command", "command": "unused.sh"}]}]}}""");
			write(tools.resolve("extra/hooks.json"), """
				{"hooks": {"SessionStart": [{"matcher": "startup", "hooks": [{"type": "command", "command": "a.sh"}, \
				{"type": "command", "command": "b.sh"}]}]}}""");
			Path cat = root.resolve("cat");
			write(cat.resolve(".codex-plugin/plugin.json"), "{\"name\": \"cat\"}");
			write(cat.resolve("hooks/hooks.json"), """
				{"hooks": {"Stop": [{"hooks": [{"type": "command", "command": "base.sh"}]}]}}""");

			List<PluginBase> plugins = List.of(
				new PluginBase(new TrialPlugin("tools@market", "b".repeat(64), new TrialPlugin.Installed(), List.of(), null),
					tools),
				new PluginBase(new TrialPlugin("cat", "a".repeat(64), new TrialPlugin.Build(List.of("build"),
					Path.of("out")), List.of(new TrialPlugin.Mapping(Path.of("plugin/hooks"), Path.of("hooks"))), null), cat));
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root.resolve("results"), List::of,
				false, Map.of(), root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
			CodexSessions sessions = CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings, (_, _, _) ->
			{
			});

			requireThat(sessions.hookRegistrations(project, plugins), "registrations").isEqualTo(List.of(
				new HookRegistration("", ".codex/hooks.json", "PreToolUse", "shell", "check.sh"),
				new HookRegistration("tools@market", "extra/hooks.json", "SessionStart", "startup", "a.sh"),
				new HookRegistration("tools@market", "extra/hooks.json", "SessionStart", "startup", "b.sh"),
				new HookRegistration("tools@market", ".codex-plugin/plugin.json", "Stop", "", "stop.sh"),
				new HookRegistration("", "plugin/hooks/hooks.json", "UserPromptSubmit", "", "mapped.sh")));
		}
	}

	/**
	 * Returns the environments of a command that runs the optimizer, one for each route on which a session is
	 * refused here, how the reason starts on that route, and whether {@code codex-runner} takes the same route.
	 *
	 * @return the harness and run variables of the environment, the start of the reason, and whether the runner
	 * 	launcher takes the same route
	 */
	@DataProvider
	public static Object[][] launchRoutes()
	{
		return new Object[][]
		{
			// Codex runs the command, so the optimizer's session goes to the session's request server, and no request
			// server serves it here
			{Map.of("CODEX_THREAD_ID", "01a147d8-bf56-7283-92b4-12dcaeb53738"), "No request server serves this session",
				false},
			{Map.of("CLAUDECODE", "1"), "CAT cannot start the session: Claude Code runs this command, and CAT's " +
				"Codex plugin holds no request server for a Claude Code session.", true},
			{Map.of("CAT_NESTED_SESSION", "1", "CODEX_THREAD_ID", "thread"), "codex-runner refuses to start a session", true}
		};
	}

	/**
	 * Verifies that each of the optimizer's sessions takes its route: to the host session's request server when Codex
	 * runs the command, and refused when only Claude Code runs it or when it runs in a nested session that lets its
	 * session request no sessions. On the refused routes, {@code codex-runner} gives a launch from the same command the
	 * same refusal. No route starts a harness here, so the session ends as a launch refusal, which the optimizer does not
	 * retry.
	 *
	 * @param variables        the harness and run variables of the command's environment
	 * @param reason           the start of the reason on the route
	 * @param sharedWithRunner {@code true} if {@code codex-runner} takes the same route, so that it prints the same
	 *                         reason
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(dataProvider = "launchRoutes", timeOut = 120_000)
	public void sessionsFollowLaunchRoute(Map<String, String> variables, String reason, boolean sharedWithRunner)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-routes-")).toRealPath();
			Path source = Files.createDirectories(home.resolve("source"));
			Path resultsFolder = home.resolve("results");
			// A file where the npm cache belongs keeps what a session needs unknown, so no route starts a harness
			Files.writeString(home.resolve(".npm"), "not a folder");
			Map<String, String> environment = new HashMap<>(variables);
			environment.put("PATH", "");
			environment.put(Platform.current().homeVariable(), home.toString());
			environment.put("CODEX_HOME", home.resolve(".codex").toString());
			// The source is the host session's CAT project, so that the route looks for its request server there
			Files.createDirectories(source.resolve(".cat"));
			// Codex keeps the rollout of the host session, which names the source as the folder it started in
			String thread = environment.get("CODEX_THREAD_ID");
			if (thread != null && thread.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
				CodexRollouts.write(home.resolve(".codex"), thread, thread, source, source);
			if (!sharedWithRunner)
			{
				// The host session has already started, but no request server is serving it.
				GitProjects.openSession(source, environment.get("CODEX_THREAD_ID"), CodexSessionHarness.HARNESS,
					home.resolve(".codex"), Instant.EPOCH, JsonMapper.builder().build());
			}
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, home, resultsFolder, List::of, false,
				environment, home, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer(),
				Optional.empty(), source);

			CodexSessions sessions = new CodexSessions(settings);

			SessionResult result = await(sessions.start(new SessionRequest(SessionRole.JUDGE,
				partOf(SessionRole.JUDGE), source, List.of("brief"), List.of(), LIMIT, SESSION_PROFILE, TestWorkspace.NONE,
				List.of())));

			requireThat(result, "result").isInstanceOf(SessionResult.LaunchRefused.class);
			SessionResult.LaunchRefused refused = (SessionResult.LaunchRefused) result;
			requireThat(refused.reason(), "reason").startsWith(reason);
			requireThat(refused.windows(), "windows").isEmpty();
			if (sharedWithRunner)
			{
				StringWriter errors = new StringWriter();
				int status = CodexRunnerCli.launch(new String[]{"serve", "--project", source.toString(), "--results",
					resultsFolder.toString(), "--model", "gpt-6-luna", "--effort", "low"}, environment, jvm.waiting(),
					new StringReader(""), new ByteArrayOutputStream(), new PrintWriter(errors, true));

				requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
				requireThat(errors.toString().strip(), "errors").isEqualTo(refused.reason());
			}
		}
	}

	/**
	 * Verifies that a session is refused when no harness runs the optimizer, whatever the
	 * session needs.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void noHarnessRefusesSession()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-no-harness-")).toRealPath();
			Path source = Files.createDirectories(home.resolve("source"));
			Path resultsFolder = home.resolve("results");
			Map<String, String> environment = new HashMap<>();
			environment.put("PATH", "");
			environment.put(Platform.current().homeVariable(), home.toString());
			environment.put("CODEX_HOME", home.resolve(".codex").toString());
			RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, home, resultsFolder, List::of, false,
				environment, home, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());

			SessionResult result = await(new CodexSessions(settings).start(new SessionRequest(SessionRole.JUDGE,
				partOf(SessionRole.JUDGE), source, List.of("brief"), List.of(), LIMIT, SESSION_PROFILE, TestWorkspace.NONE,
				List.of())));

			requireThat(result, "result").isInstanceOf(SessionResult.LaunchRefused.class);
			requireThat(((SessionResult.LaunchRefused) result).reason(), "reason").
				contains("Run this command from a Claude Code or Codex session.");
		}
	}

	/**
	 * Verifies that inside a nested session that allows sessions, each of the optimizer's sessions goes to the nested
	 * session's runner, which starts it, and that the session completes with the requested session's reply and with its
	 * results copy where the optimizer reads its sessions' results copies.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(timeOut = 120_000)
	public void sessionsInsideNestedSessionUseItsRunner()
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-in-session-")).toRealPath();
			Path source = Files.createDirectories(home.resolve("source"));
			Path resultsFolder = home.resolve("results");
			try (RequestingNestedSession parent = RequestingNestedSession.sandboxed(home.resolve("parent"), jvm.fileLocks(),
				1))
			{
				CodexSessions sessions = inNestedSession(jvm, home, resultsFolder, parent);

				SessionResult result = await(sessions.start(new SessionRequest(SessionRole.JUDGE,
					partOf(SessionRole.JUDGE), source, List.of("brief"), List.of(), LIMIT, SESSION_PROFILE,
					TestWorkspace.NONE, List.of())));

				requireThat(result, "result").isInstanceOf(SessionResult.Completed.class);
				SessionResult.Completed completed = (SessionResult.Completed) result;
				requireThat(completed.responses(), "responses").isEqualTo(List.of(List.of("reply 1")));
				// The optimizer reads the requested session's results copy, without its home, in its own results folder
				Path sessionFolder = completed.transcript().getParent().getParent();
				requireThat(Files.readString(sessionFolder.resolve("project/result.txt")), "result").isEqualTo("result");
				requireThat(Files.exists(sessionFolder.resolve("home")), "home").isFalse();
				requireThat(parent.launches().size(), "launches").isEqualTo(1);
				requireThat(ScriptedHarness.optionValue(parent.launches().getFirst(), "--model"), "model").
					isEqualTo(SESSION_PROFILE.model());
			}
		}
	}

	/**
	 * Supplies the evaluator role, the transcript directory and the expected number of evidence grants.
	 *
	 * @return the evaluator fixtures
	 */
	@DataProvider
	public static Object[][] servedEvidence()
	{
		return new Object[][]{{SessionRole.JUDGE, "trial/artifacts", 2}, {SessionRole.TRIAGE, "trial/project", 1}};
	}

	/**
	 * Verifies that the evaluator receives paths to the evidence offered by the broker, while the literal path that
	 * the trial mentioned remains intact in its quoted reply.
	 *
	 * @param role the evaluator to launch
	 * @param transcriptDirectory the trial's transcript directory relative to the fixture root
	 * @param expectedGrants the number of paths the broker should offer the evaluator
	 * @throws IOException          if a fixture cannot be read or written
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(dataProvider = "servedEvidence", timeOut = 30_000)
	public void servedEvaluatorReceivesEvidencePaths(SessionRole role, String transcriptDirectory, int expectedGrants)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		// Requirement: R-E21
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "served-judge-")).toRealPath();
			Path effects = Files.createDirectories(root.resolve("trial/project"));
			Path artifacts = Files.createDirectories(root.resolve(transcriptDirectory));
			Path transcript = Files.writeString(artifacts.resolve("transcript.jsonl"), "{\"method\":\"turn/completed\"}\n");
			Files.writeString(effects.resolve("shipping.txt"), "Loading is ready.");
			Path evaluatorDirectory = Files.createDirectories(root.resolve("evaluator"));
			String trialReply = "I recorded the check in " + transcript + " under the label {{transcript}}.";
			SessionResult.Completed evidence = new SessionResult.Completed(transcript, List.of(List.of(trialReply)),
				effects, root.resolve("trial/initial-project"), SESSION_PROFILE.model(), null, null, List.of(),
				"none", List.of());
			TestCase values = new TestCase(Map.of("team", new TestValue.Text("loading")), "Loading is ready.");
			DrawnTestCase testCase = new DrawnTestCase("shipping", "shipping", values,
				List.of("Can the loading team start?"), "Loading is ready.", "generator-1", DrawStream.Kind.DEVELOPMENT,
				0, false);
			JsonMapper json = JsonMapper.builder().build();
			String section = "Transcript: " + transcript + "\nEffects directory: " + effects +
				"\n\nTurn 1\nCompleted the dispatch check.";
			SessionRequest request;
			if (role == SessionRole.JUDGE)
			{
				JudgePrompt judge = new JudgePrompt(json, evaluatorDirectory);
				Requirement requirement = new Requirement("confirm_dispatch",
					"Use the dispatch record to confirm whether loading can start.", Requirement.GOAL, null,
					List.of("dispatch_not_confirmed"));
				Assertion assertion = new Assertion("dispatch_confirmed", AssertionKind.GUARD, null,
					OnToolFailure.FAIL, "The dispatch record supports the reply {{expected_outcome}}.",
					"A tool cannot determine whether the record supports the reply.", EvidenceScope.ACTIONS);
				request = judge.request(new JudgeTemplate(json, SESSION_PROFILE).
					profile("Use the dispatch record.", "Pass when the evidence confirms the answer."), testCase, evidence,
					List.of(new JudgedAssertion(assertion, requirement)), List.of(), section);
			}
			else
			{
				TriagePrompt triage = new TriagePrompt(json, evaluatorDirectory);
				request = triage.request(SESSION_PROFILE, testCase, evidence, List.of(), section, "The answer was late.");
			}
			try (RequestingNestedSession parent = RequestingNestedSession.sandboxed(root.resolve("parent"), jvm.fileLocks(),
				1))
			{
				CodexSessions sessions = inNestedSession(jvm, root, root.resolve("results"), parent);
				requireThat(await(sessions.start(request)), "result").isInstanceOf(SessionResult.Completed.class);
				List<String> launch = parent.launches().getFirst();
				List<Path> copies = new ArrayList<>();
				for (int index = 0; index < launch.size() - 1; ++index)
				{
					// On Linux with bubblewrap, a requested Codex session also reads the requesting session's CAT plugin
					// as evidence, in place of a listing of the requester's results folder
					if (launch.get(index).equals("--read-only-evidence") &&
						!Path.of(launch.get(index + 1)).equals(parent.plugin()))
					{
						copies.add(Path.of(launch.get(index + 1)));
					}
				}
				requireThat(copies.size(), "evidenceCount").isEqualTo(expectedGrants);
				Path offeredEffects = copies.getFirst();
				Path offeredTranscript = copies.getLast().resolve(transcript.getFileName());
				requireThat(Files.readString(offeredEffects.resolve("shipping.txt")), "effects").
					isEqualTo("Loading is ready.");
				requireThat(Files.readString(offeredTranscript), "transcript").isEqualTo(Files.readString(transcript));
				String turn = parent.received().stream().map(json::readTree).
					filter(record -> record.path("type").asString().equals("turn")).findFirst().orElseThrow().
					path("prompt").asString();
				requireThat(turn, "evaluatorTurn").
					contains("project directory after the trial, " + offeredEffects + ",").
					contains("transcript, " + offeredTranscript + ",").
					contains("Transcript: " + offeredTranscript + "\nEffects directory: " + offeredEffects).
					contains(json.writeValueAsString(trialReply));
			}
		}
	}

	/**
	 * Supplies the session requests of a nested session whose runner refuses the optimizer's next session, and whether
	 * the nested session first serves the one session it allows.
	 *
	 * @return the session requests of the nested session and whether one session is served first
	 */
	@DataProvider
	public static Object[][] spentSessions()
	{
		return new Object[][]{{0, false}, {1, true}};
	}

	/**
	 * Verifies that inside a nested session that allows no session, or whose sessions are spent, the optimizer's
	 * session ends as a launch refusal, which pauses the optimizer instead of counting a failure, with the message that
	 * names the caller's options that would allow the session, and that it publishes no request and writes no nested
	 * session first.
	 *
	 * @param sessionRequests how many sessions the nested session allows
	 * @param serveFirst      indicates whether the nested session serves one session before
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if the session cannot determine a result
	 * @throws TimeoutException     if the session does not finish
	 */
	@Test(dataProvider = "spentSessions", timeOut = 120_000)
	public void spentSessionRefusesSessionsBeforeChange(int sessionRequests, boolean serveFirst)
		throws IOException, InterruptedException, ExecutionException, TimeoutException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "cat-in-session-")).toRealPath();
			Path source = Files.createDirectories(home.resolve("source"));
			Path resultsFolder = home.resolve("results");
			try (RequestingNestedSession parent = RequestingNestedSession.sandboxed(home.resolve("parent"), jvm.fileLocks(),
				sessionRequests))
			{
				CodexSessions sessions = inNestedSession(jvm, home, resultsFolder, parent);
				SessionRequest request = new SessionRequest(SessionRole.JUDGE, partOf(SessionRole.JUDGE), source,
					List.of("brief"), List.of(), LIMIT, SESSION_PROFILE, TestWorkspace.NONE, List.of());
				if (serveFirst)
					requireThat(await(sessions.start(request)), "first").isInstanceOf(SessionResult.Completed.class);
				List<String> requestsBefore = names(parent.requests());
				List<Path> nestedSessionsBefore = nestedSessions(home, home.resolve("parent"));
				if (serveFirst)
					requireThat(nestedSessionsBefore.size(), "nestedSessionsBefore").isEqualTo(1);
				String reason;
				if (sessionRequests == 0)
					reason = SessionRequestAccess.NO_REQUESTS_REASON;
				else
					reason = SessionRequestAccess.limitReason(sessionRequests);

				SessionResult result = await(sessions.start(request));

				requireThat(result, "result").isEqualTo(new SessionResult.LaunchRefused(
					SessionRequestAccess.refusalMessage(RunnerSessions.COMMAND, reason), List.of()));
				requireThat(names(parent.requests()), "requests").isEqualTo(requestsBefore);
				requireThat(nestedSessions(home, home.resolve("parent")), "nestedSessions").isEqualTo(nestedSessionsBefore);
			}
		}
	}

	/**
	 * Returns the production port of an optimizer that a Codex session runs inside a nested session.
	 *
	 * @param jvm           the borrowed process scope
	 * @param home          the user's home and the port's artifact
	 * @param resultsFolder the directory for session folders
	 * @param parent        the nested session
	 * @return the port
	 */
	private static CodexSessions inNestedSession(JvmScope jvm, Path home, Path resultsFolder,
		RequestingNestedSession parent)
	{
		Map<String, String> environment = new HashMap<>();
		environment.put("CAT_NESTED_SESSION", "1");
		environment.put("CODEX_THREAD_ID", "thread");
		environment.put(SessionRequestAccess.REQUESTS_VARIABLE, parent.requests().toString());
		environment.put("PATH", "");
		environment.put(Platform.current().homeVariable(), home.toString());
		environment.put("CODEX_HOME", home.resolve(".codex").toString());
		RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, home, resultsFolder, List::of, false,
			environment, home, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
		return new CodexSessions(settings);
	}

	/**
	 * Returns the nested sessions that the optimizer's sessions keep, which are the directories that hold an {@code
	 * artifacts} directory outside the requesting nested session.
	 * <p>
	 * The walk does not enter the requesting nested session: its broker answers a session before it empties the session's
	 * slot, so the slot's folders can disappear while the caller looks for nested sessions.
	 *
	 * @param home       the folder that holds the optimizer's files
	 * @param requesting the folder of the requesting nested session, which is left out
	 * @return the nested sessions, sorted
	 * @throws IOException if the folder cannot be walked
	 */
	private static List<Path> nestedSessions(Path home, Path requesting) throws IOException
	{
		List<Path> nestedSessions = new ArrayList<>();
		Files.walkFileTree(home, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
			{
				if (directory.equals(requesting))
					return SKIP_SUBTREE;
				if (directory.getFileName().toString().equals("artifacts"))
					nestedSessions.add(directory.getParent());
				return CONTINUE;
			}
		});
		return nestedSessions.stream().sorted().toList();
	}

	/**
	 * Returns the sorted names in a directory.
	 *
	 * @param directory the directory
	 * @return the names, empty if the directory does not exist
	 * @throws IOException if the directory cannot be listed
	 */
	private static List<String> names(Path directory) throws IOException
	{
		if (!Files.exists(directory))
			return List.of();
		try (Stream<Path> entries = Files.list(directory))
		{
			return entries.map(path -> path.getFileName().toString()).sorted().toList();
		}
	}

	/**
	 * Writes a file and creates its directory.
	 *
	 * @param file    the file
	 * @param content the file's content
	 * @throws IOException if the file cannot be written
	 */
	private static void write(Path file, String content) throws IOException
	{
		Files.createDirectories(file.getParent());
		Files.writeString(file, content);
	}
}
