package com.holdmyspot.cat.common.runner.test;

import com.holdmyspot.cat.common.fakes.test.RetiredNames;
import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.workspace.GitWorktreeRegistrar;
import com.holdmyspot.cat.common.optimizer.workspace.WorktreeRefusedException;
import com.holdmyspot.cat.common.optimizer.workspace.WorktreeRegistrar;
import com.holdmyspot.cat.common.runner.ArchiveLinkTarget;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.CopyProgress;
import com.holdmyspot.cat.common.runner.HarnessEvaluationResult;
import com.holdmyspot.cat.common.runner.HarnessProcessLiveness;
import com.holdmyspot.cat.common.runner.HarnessProcessResult;
import com.holdmyspot.cat.common.runner.HarnessRunnerBridge;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.InvalidArgumentsException;
import com.holdmyspot.cat.common.runner.LaunchRefusedException;
import com.holdmyspot.cat.common.runner.LiveNestedSession;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionLaunch;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.NestedSessionReceipt;
import com.holdmyspot.cat.common.runner.ProcessHandleLiveness;
import com.holdmyspot.cat.common.runner.RequestLimits;
import com.holdmyspot.cat.common.runner.RequestedSessionStarter;
import com.holdmyspot.cat.common.runner.ResultsCopy;
import com.holdmyspot.cat.common.runner.RetainedNestedSessionClient;
import com.holdmyspot.cat.common.runner.RetainedTrialClaim;
import com.holdmyspot.cat.common.runner.RetainedTrialPrefix;
import com.holdmyspot.cat.common.runner.RetainedTrialRequest;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import com.holdmyspot.cat.common.runner.SandboxStatusRequest;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestBroker;
import com.holdmyspot.cat.common.runner.SessionRequestCli;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.SessionSlots;
import com.holdmyspot.cat.common.runner.WorktreeRequest;
import com.holdmyspot.cat.common.runner.WorktreeRequestClient;
import com.holdmyspot.cat.common.runner.WorktreeResponse;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.runner.fakes.test.RequestingNestedSession;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedHarness.Turn;
import com.holdmyspot.cat.common.runner.fakes.test.ScriptedProcess;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.WithheldRequestsReasonFile;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedReader;
import java.io.PipedWriter;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.compress.archivers.tar.TarUtils;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Tests request validation, child runner options, retained responses, and broker lifecycle with in-process children.
 */
public final class SessionRequestBrokerTest
{
	/**
	 * The files that every launch of a session records again, relative to the session folder.
	 */
	private static final List<String> RUNNER_FILES = List.of(".claude/launch.json",
		"response-area/responses/limits.json", "artifacts/codex-features-list-disable-plugins.stdout");
	/**
	 * The harness session that an interrupted requested nested session records.
	 */
	private static final String RESUMED_SESSION = "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90";
	/**
	 * The harness session that a requested nested session records.
	 */
	private static final String CHILD_SESSION = "0a4e7c3b-9d2f-4b1a-8e6c-5f3d2a1b0c9e";
	/**
	 * The file that binds a slot to the archive that first took it.
	 */
	private static final String ORIGINAL_REQUEST_FILE = "launch-request.json";
	/**
	 * The harness session that another session, whose folder a requested session links to, records.
	 */
	private static final String OTHER_SESSION = "7d2f9b14-6c3e-4a58-b1d9-4e8a0c5f3b62";
	/**
	 * The name and the contents of the files of that other session.
	 */
	private static final String OTHER_CONTENT = "other-session-content";
	/**
	 * Creates the test.
	 */
	public SessionRequestBrokerTest()
	{
	}

	/**
	 * Supplies runner exits, their available diagnostics, and the broker responses.
	 *
	 * @return runner exit and stderr, followed by the expected response status and reason
	 */
	@DataProvider
	public Object[][] outcomes()
	{
		String startupFailure = "The requested session could not create its working directory";
		// An ordinary failure preserves an available diagnostic and otherwise reports the exit.
		Object[][] failures = {
			{1, startupFailure, "failed", startupFailure},
			{1, "", "failed", "Requested runner exited with status 1"}
		};
		// Successful and capacity outcomes use their existing classifications and reasons.
		Object[][] otherOutcomes = {{0, "", "completed", ""}, {75, "", "capacity", "capacity"}};
		return Stream.concat(Arrays.stream(failures), Arrays.stream(otherOutcomes)).toArray(Object[][]::new);
	}

	/**
	 * Verifies input snapshots, prompt ordering, capacity bounds, transcript copies, and exit reports.
	 *
	 * @param exit           the modeled runner exit status
	 * @param stderr         the runner's diagnostic, or empty if it wrote none
	 * @param expected       the required response classification
	 * @param expectedReason the expected reason available to the requester
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "outcomes", timeOut = 30_000)
	public void retainsChildEvidence(int exit, String stderr, String expected, String expectedReason) throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		// Requirement: R-I9
		try (Fixture fixture = new Fixture())
		{
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			AtomicReference<List<String>> arguments = new AtomicReference<>();
			// Without a sandbox, the requested session loads the request's own copy of the plugin
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, null, ParentPolicy.UNSANDBOXED, (harness, options, directory) ->
				{
					arguments.set(options);
					requireThat(harness, "harness").isEqualTo("claude");
					Path project = Path.of(option(options, "--project"));
					requireThat(Files.readString(project.resolve("marker")), "snapshot").isEqualTo("original");
					Path plugin = Path.of(option(options, "--plugin"));
					requireThat(Files.readString(plugin.resolve("plugin.txt")), "plugin").isEqualTo("plugin bytes");
					Files.writeString(fixture.project.resolve("marker"), "changed");
					requireThat(Files.readString(project.resolve("marker")), "snapshot").isEqualTo("original");
					if (!stderr.isEmpty())
					{
						Files.writeString(directory.resolve(RequestedSessionStarter.ERROR_FILE),
							stderr + System.lineSeparator());
					}
					if (exit != 75)
					{
						NestedSessionManager manager = new NestedSessionManager(fileLocks, Path.of(option(options, "--results")),
							Clock.systemUTC(), Yielding.fileReplacer()).withFixedSlotId(option(options, "--slot-id"));
						NestedSession nestedSession = manager.create("claude");
						manager.recordHarnessSession(nestedSession, CHILD_SESSION);
						Files.writeString(Files.createDirectories(nestedSession.sessionTranscripts()).resolve("native.jsonl"),
							"native");
						Path transcript = Files.writeString(Path.of(option(options, "--output")), "bridge");
						if (exit == 0)
							NestedSessionReceipt.write(fixture.json, Yielding.fileReplacer(), Path.of(option(options, "--receipt")),
							nestedSession, transcript, List.of());
					}
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), exit);
					child.set(process);
					return process;
				}))
			{
				ObjectNode request = fixture.document();
				request.putArray("plugins").add("plugins/0");
				fixture.writeRequest("first", request);
				broker.scan();
				JsonNode response = fixture.await("first");
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo(expected);
				requireThat(response.path("reason").asString(), "reason").isEqualTo(expectedReason);
				requireThat(option(arguments.get(), "--capacity-wait"), "capacityWait").isEqualTo("600");
				requireThat(option(arguments.get(), "--model"), "model").isEqualTo("haiku");
				requireThat(option(arguments.get(), "--effort"), "effort").isEqualTo("low");
				requireThat(arguments.get(), "arguments").doesNotContain("--session-requests").
					contains(fixture.options.resultsFolder().toString());
				requireThat(option(arguments.get(), "--deny-read"), "deniedRead").isEqualTo(fixture.denied.toString());
				requireThat(child.get().requests().size(), "records").isEqualTo(3);
				requireThat(fixture.json.readTree(child.get().requests().getFirst()).path("prompt").asString(), "prompt").
					isEqualTo("test the plugin");
				requireThat(fixture.json.readTree(child.get().requests().get(1)).path("prompt").asString(), "secondPrompt").
					isEqualTo("then verify");
				if (exit != 75)
				{
					requireThat(Files.readString(fixture.responses.resolve("first/session-transcripts/native.jsonl")), "native").
						isEqualTo("native");
					requireThat(response.path("session_id").asString(), "sessionId").isEqualTo(CHILD_SESSION);
				}
				fixture.request("second");
				broker.scan();
				requireThat(fixture.await("second").path("reason").asString(), "limit").
					isEqualTo(SessionRequestAccess.limitReason(1));
			}
		}
	}

	/**
	 * Supplies each folder that a requested session can replace with a link, and when it does.
	 *
	 * @return the replaced folder relative to the folder of the slots, empty for that folder itself, the moment of the
	 *   replacement, and whether the link leads to nothing
	 */
	@DataProvider
	public Object[][] plantedLinks()
	{
		// The folders on the way to the requested session's folder
		List<String> towardsSession = List.of("", "d1", "d1/claude", "d1/claude/s-1");
		// The folders of the session that the server reads through
		List<String> insideSession = List.of("d1/claude/s-1/control", "d1/claude/s-1/artifacts",
			"d1/claude/s-1/artifacts/session-transcripts", "d1/claude/s-1/retained-turn");
		List<Object[]> cases = new ArrayList<>();
		for (LinkedAt moment : LinkedAt.values())
		{
			for (String folder : towardsSession)
				cases.add(new Object[]{folder, moment, false});
			for (String folder : insideSession)
				cases.add(new Object[]{folder, moment, false});
		}
		for (String folder : towardsSession)
			cases.add(new Object[]{folder, LinkedAt.CHILD_RUNS, true});
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Verifies that a request whose session replaces a folder of its slot with a link is answered with the reason, that
	 * the response holds nothing of the folder that the link leads to, and that the folder stays as it was.
	 *
	 * @param replaced the replaced folder, relative to the folder of the slots, or empty for that folder itself
	 * @param moment   when the folder is replaced
	 * @param dangling indicates whether the link leads to nothing
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted while it waits for the requested session to start
	 */
	@Test(dataProvider = "plantedLinks", timeOut = 30_000)
	public void refusesPlantedSessionLink(String replaced, LinkedAt moment, boolean dangling)
		throws IOException, InterruptedException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "1"))
		{
			Path otherSlots = fixture.root.resolve("other-slots");
			writeNestedSession(fileLocks, otherSlots.resolve("d1"), "s-1", OTHER_SESSION, OTHER_CONTENT);
			Map<String, String> otherContents = treeContents(otherSlots);
			Path otherFolder = otherSlots.resolve(replaced);
			if (dangling)
				otherFolder = fixture.root.resolve("absent");
			Path target = otherFolder;
			AtomicReference<Path> link = new AtomicReference<>();
			AtomicBoolean launched = new AtomicBoolean();
			CountDownLatch started = new CountDownLatch(1);
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
					Consumer<String> whileRunning = exitOnCompleteRecord(fixture.json, child);
					int exit = HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
					// The second request only shows that the first one gave its slot back
					if (launched.compareAndSet(false, true))
					{
						Path slot = Path.of(option(options, "--results"));
						link.set(slot.getParent().resolve(replaced));
						Path aside = fixture.root.resolve("aside");
						if (moment == LinkedAt.CHILD_RUNS)
						{
							writeCompletedSession(fixture, fileLocks, options);
							Consumer<String> replaceAtEnd = line ->
							{
								if (fixture.json.readTree(line).path("type").asString().equals("complete"))
									replaceWithLink(link.get(), target, aside);
							};
							whileRunning = replaceAtEnd.andThen(whileRunning);
							exit = 0;
						}
						else
							replaceWithLink(link.get(), target, aside);
						if (moment == LinkedAt.BROKER_STOPS)
						{
							whileRunning = _ ->
							{
							};
							started.countDown();
						}
					}
					FakeHarnessCli process = new FakeHarnessCli(whileRunning, exit);
					child.set(process);
					return process;
				}))
			{
				fixture.request("first");
				broker.scan();
				if (moment == LinkedAt.BROKER_STOPS)
					requireThat(started.await(10, TimeUnit.SECONDS), "started").isTrue();
				else
				{
					fixture.await("first");
					fixture.request("second");
					broker.scan();
					fixture.await("second");
				}
			}

			requireThat(treeContents(otherSlots), "otherSlots").isEqualTo(otherContents);
			requireNothingOfOtherSession(fixture.responses.resolve("first"));
			JsonNode response = fixture.await("first");
			String status = "refused";
			if (moment == LinkedAt.BROKER_STOPS)
				status = "stopped";
			requireThat(response.path("status").asString(), "status").withContext(response, "response").isEqualTo(status);
			requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
				contains(link.get().toString());
			requireThat(response.path("session_id").asString(), "sessionId").isEmpty();
		}
	}

	/**
	 * Supplies whether the requested session made its own nested session.
	 *
	 * @return whether the slot holds the slot's own session beside the others
	 */
	@DataProvider
	public Object[][] ownSessions()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that the server takes a requested session's results only from the folder that bears the slot's session
	 * ID, never from another folder beside it.
	 *
	 * @param hasOwnSession indicates whether the requested session made the slot's own session
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "ownSessions", timeOut = 30_000)
	public void takesOnlyTheSlotsSessionFolder(boolean hasOwnSession) throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture())
		{
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					Path slot = Path.of(option(options, "--results"));
					// Several other folders, since the order in which a filesystem lists them varies
					for (String other : List.of("s-0", "s-2", "s-3", "s-4", "s-5", "s-6", "s-7", "s-8"))
						writeNestedSession(fileLocks, slot, other, OTHER_SESSION, OTHER_CONTENT);
					int exit = HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
					if (hasOwnSession)
					{
						writeCompletedSession(fixture, fileLocks, options);
						exit = 0;
					}
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), exit);
					child.set(process);
					return process;
				}))
			{
				fixture.request("first");
				broker.scan();
				JsonNode response = fixture.await("first");

				String sessionId = "";
				if (hasOwnSession)
					sessionId = CHILD_SESSION;
				requireThat(response.path("session_id").asString(), "sessionId").withContext(response, "response").
					isEqualTo(sessionId);
				requireNothingOfOtherSession(fixture.responses.resolve("first"));
			}
		}
	}

	/**
	 * Supplies each place in its responses where a requested session can plant a link while it runs.
	 *
	 * @return the replaced folder and the folder that the reason names, both relative to the responses folder and empty
	 *   for that folder itself, the moment of the replacement, and whether the link leads to nothing
	 */
	@DataProvider
	public Object[][] linkedResponseFolders()
	{
		List<Object[]> cases = new ArrayList<>();
		for (boolean dangling : List.of(false, true))
		{
			for (String folder : List.of("", "first"))
			{
				cases.add(new Object[]{folder, folder, LinkedAt.CHILD_RUNS, dangling});
				cases.add(new Object[]{folder, folder, LinkedAt.BROKER_STOPS, dangling});
			}
			// The folder that holds the responses folder, which the requesting session can write
			cases.add(new Object[]{"..", "..", LinkedAt.CHILD_RUNS, dangling});
			cases.add(new Object[]{"..", "..", LinkedAt.BROKER_STOPS, dangling});
			cases.add(new Object[]{"first/results-copy", "first/results-copy", LinkedAt.CHILD_RUNS, dangling});
		}
		// A results folder that the requesting session made, which holds a link that the copy would write through
		cases.add(new Object[]{"first/results-copy/project", "first/results-copy", LinkedAt.CHILD_RUNS, false});
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Verifies that a request whose session plants a link in its response while it runs is answered with the reason, and
	 * that the server writes nothing through the link.
	 *
	 * @param replaced the replaced folder, relative to the responses folder, or empty for that folder itself
	 * @param named    the folder that the reason names, relative to the responses folder
	 * @param moment   when the server reaches the link
	 * @param dangling indicates whether the link leads to nothing
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted while it waits for the requested session to start
	 */
	@Test(dataProvider = "linkedResponseFolders", timeOut = 30_000)
	public void refusesLinkInResponse(String replaced, String named, LinkedAt moment, boolean dangling)
		throws IOException, InterruptedException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture())
		{
			Path elsewhere = writeOtherFolder(fixture);
			Map<String, String> otherContents = treeContents(elsewhere);
			Path absent = fixture.root.resolve("absent");
			Path target;
			if (dangling)
				target = absent;
			else
				target = elsewhere;
			CountDownLatch started = new CountDownLatch(1);
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					Runnable plant = () -> replaceWithLink(fixture.responses.resolve(replaced).normalize(), target,
						fixture.root.resolve("aside"));
					if (moment == LinkedAt.CHILD_RUNS)
						return completingRunner(fixture, fileLocks, options, plant);
					plant.run();
					started.countDown();
					return new FakeHarnessCli(_ ->
					{
					});
				}))
			{
				fixture.request("first");
				broker.scan();
				if (moment == LinkedAt.CHILD_RUNS)
					fixture.await("first");
				else
					requireThat(started.await(10, TimeUnit.SECONDS), "started").isTrue();
			}

			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
			requireThat(Files.exists(absent, LinkOption.NOFOLLOW_LINKS), "absentCreated").isFalse();
			JsonNode response = fixture.await("first");
			String status = "refused";
			if (moment == LinkedAt.BROKER_STOPS)
				status = "stopped";
			requireThat(response.path("status").asString(), "status").withContext(response, "response").isEqualTo(status);
			requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
				contains(fixture.responses.resolve(named).normalize().toString());
			requireThat(response.path("session_id").asString(), "sessionId").isEmpty();
			requireThat(response.has("results_copy"), "namesResultsCopy").isFalse();
		}
	}

	/**
	 * Verifies that a queued request whose response folder is replaced with a link before its runner starts is refused
	 * without starting the runner.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted while it waits for the first session to start
	 */
	@Test(timeOut = 30_000)
	public void refusesLinkPlantedWhileQueued() throws IOException, InterruptedException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "1"))
		{
			Path elsewhere = writeOtherFolder(fixture);
			Map<String, String> otherContents = treeContents(elsewhere);
			AtomicInteger launches = new AtomicInteger();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			CountDownLatch started = new CountDownLatch(1);
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					launches.incrementAndGet();
					writeCompletedSession(fixture, fileLocks, options);
					FakeHarnessCli process = new FakeHarnessCli(_ ->
					{
					});
					child.set(process);
					started.countDown();
					return process;
				}))
			{
				fixture.request("first");
				broker.scan();
				requireThat(started.await(10, TimeUnit.SECONDS), "started").isTrue();
				fixture.request("second");
				broker.scan();
				Path link = fixture.responses.resolve("second");
				replaceWithLink(link, elsewhere, fixture.root.resolve("aside"));
				child.get().exit();
				fixture.await("first");

				JsonNode response = fixture.await("second");
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
					contains(link.toString());
			}

			requireThat(launches.get(), "launches").isEqualTo(1);
			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
		}
	}

	/**
	 * Supplies the links that a requesting session can plant before the server takes its request.
	 *
	 * @return whether the request is a sandbox status request instead of a session request, the folder that the link
	 *   replaces, relative to the request's response folder, and whether it leads to nothing
	 */
	@DataProvider
	public Object[][] linksBeforeScan()
	{
		return new Object[][]
		{
			{false, ".", false},
			{false, ".", true},
			{false, "..", false},
			{false, "..", true},
			{false, "../..", false},
			{false, "../..", true},
			{true, ".", false},
			{true, "..", false},
			{true, "../..", false}
		};
	}

	/**
	 * Verifies that a request whose response folder is a link when the server takes it is refused, and that the server
	 * writes nothing through the link.
	 *
	 * @param sandboxStatus indicates whether the request is a sandbox status request
	 * @param replaced      the folder that the link replaces, relative to the request's response folder
	 * @param dangling      indicates whether the link leads to nothing
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "linksBeforeScan", timeOut = 30_000)
	public void refusesLinkPlantedBeforeScan(boolean sandboxStatus, String replaced, boolean dangling)
		throws IOException
	{
		try (Fixture fixture = new Fixture();
		     SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
			     fixture.options, (_, _, _) ->
			     {
				     throw new AssertionError("A refused request started a runner");
			     }))
		{
			Path elsewhere = writeOtherFolder(fixture);
			Map<String, String> otherContents = treeContents(elsewhere);
			Path absent = fixture.root.resolve("absent");
			Path target = elsewhere;
			if (dangling)
				target = absent;
			String id = "first";
			if (sandboxStatus)
				id = SandboxStatusRequest.publish(fixture.json, fixture.requests);
			else
				fixture.request(id);
			Path link = fixture.responses.resolve(id).resolve(replaced).normalize();
			replaceWithLink(link, target, fixture.root.resolve("aside"));

			broker.scan();

			JsonNode response = fixture.await(id);
			requireThat(response.path("status").asString(), "status").withContext(response, "response").
				isEqualTo("refused");
			requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
				contains(link.toString());
			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
			requireThat(Files.exists(absent, LinkOption.NOFOLLOW_LINKS), "absentCreated").isFalse();
		}
	}

	/**
	 * Verifies that a response folder replaced with a link while the server moves the session's results to it gets no
	 * response through the link, and that the request is answered as refused.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void refusesLinkPlantedWhileResultsMove() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture())
		{
			Path elsewhere = Files.createDirectory(fixture.root.resolve("elsewhere"));
			Path link = fixture.responses.resolve("first");
			AtomicBoolean planted = new AtomicBoolean();
			ResultsCopy.Mover mover = (_, _) ->
			{
				if (planted.compareAndSet(false, true))
				{
					// The session's receipt, so that the server finds nothing else wrong with the results
					Files.copy(link.resolve("receipt.json"), elsewhere.resolve("receipt.json"));
					replaceWithLink(link, elsewhere, fixture.root.resolve("aside"));
				}
			};
			ScriptedLiveness liveness = new ScriptedLiveness();
			liveness.end();
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) -> inSlotWithReceipt(fixture, fileLocks, options, nestedSessions,
					"first"), RequestLimits.IN_NESTED_SESSION, liveness, mover))
			{
				fixture.writeRequest("first", fixture.document());
				broker.scan();

				JsonNode response = fixture.await("first");
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
					contains(link.toString());
			}

			requireThat(planted.get(), "planted").isTrue();
			requireThat(Files.exists(elsewhere.resolve("response.json"), LinkOption.NOFOLLOW_LINKS), "writtenResponse").
				isFalse();
		}
	}

	/**
	 * Supplies whether the file that a link in place of a transcript leads to is absent.
	 *
	 * @return whether the link leads to nothing
	 */
	@DataProvider
	public Object[][] transcriptLinkTargets()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that the server, which appends the progress of a results copy to the response's transcript, appends
	 * nothing through a link that the requesting session put in place of that transcript, and names no such transcript in
	 * the response.
	 *
	 * @param isDangling indicates whether the link leads to nothing
	 * @throws IOException if fixture, broker or retained evidence I/O fails
	 */
	@Test(dataProvider = "transcriptLinkTargets", timeOut = 30_000)
	public void appendsNothingThroughTranscriptLink(boolean isDangling) throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture(new TickingClock(Duration.ofSeconds(10)), "--session-requests", "1"))
		{
			Path outside = fixture.root.resolve("outside");
			if (!isDangling)
				Files.writeString(outside, OTHER_CONTENT);
			AtomicReference<Path> transcript = new AtomicReference<>();
			AtomicBoolean planted = new AtomicBoolean();
			ResultsCopy.Mover mover = (source, target) ->
			{
				if (planted.compareAndSet(false, true))
				{
					Files.delete(transcript.get());
					Files.createSymbolicLink(transcript.get(), outside);
				}
				renameAcrossFileSystems(source, target);
			};
			ScriptedLiveness liveness = new ScriptedLiveness();
			liveness.end();
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			JsonNode response;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					transcript.set(Path.of(option(options, "--output")));
					return inSlotWithReceipt(fixture, fileLocks, options, nestedSessions, "first");
				}, RequestLimits.IN_NESTED_SESSION, liveness, mover))
			{
				fixture.writeRequest("first", fixture.document());
				broker.scan();
				response = fixture.await("first");
			}

			requireThat(response.path("reason").asString(), "reason").withContext(response, "response").
				contains("The progress of the results copy could not be written to " + transcript.get());
			requireThat(response.has("transcript"), "namesTranscript").isFalse();
			if (isDangling)
				requireThat(Files.exists(outside, LinkOption.NOFOLLOW_LINKS), "created").isFalse();
			else
				requireThat(Files.readString(outside), "outside").isEqualTo(OTHER_CONTENT);
		}
	}

	/**
	 * Supplies what the requesting session can put in place of a receipt that the server has yet to read.
	 *
	 * @return whether it is a link to a file, rather than a file of its own that is not JSON
	 */
	@DataProvider
	public Object[][] unreadableReceipts()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that the server, which checks a successful session's receipt after it copies the session's results,
	 * answers as failed, naming the receipt, a request whose receipt the requesting session replaced during the copy with
	 * a link or with text that is not JSON, and repeats none of that text in the reason.
	 *
	 * @param isLink indicates whether the receipt is replaced with a link to the text, rather than with the text
	 * @throws IOException if fixture, broker or retained evidence I/O fails
	 */
	@Test(dataProvider = "unreadableReceipts", timeOut = 30_000)
	public void failsUnreadableReceipt(boolean isLink) throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture(new TickingClock(Duration.ofSeconds(10)), "--session-requests", "1"))
		{
			// Unquoted text, which a JSON parser repeats in the error that reports it
			String content = "UNREADABLECONTENT";
			Path outside = Files.writeString(fixture.root.resolve("outside"), content);
			AtomicReference<Path> receipt = new AtomicReference<>();
			AtomicBoolean planted = new AtomicBoolean();
			ResultsCopy.Mover mover = (source, target) ->
			{
				if (planted.compareAndSet(false, true))
				{
					Files.delete(receipt.get());
					if (isLink)
						Files.createSymbolicLink(receipt.get(), outside);
					else
						Files.writeString(receipt.get(), content);
				}
				renameAcrossFileSystems(source, target);
			};
			ScriptedLiveness liveness = new ScriptedLiveness();
			liveness.end();
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			JsonNode response;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					receipt.set(Path.of(option(options, "--receipt")));
					return inSlotWithReceipt(fixture, fileLocks, options, nestedSessions, "first");
				}, RequestLimits.IN_NESTED_SESSION, liveness, mover))
			{
				fixture.writeRequest("first", fixture.document());
				broker.scan();
				response = fixture.await("first");
			}

			requireThat(response.path("reason").asString(), "reason").withContext(response, "response").
				contains(receipt.get().toString()).doesNotContain(content);
			requireThat(response.path("status").asString(), "status").withContext(response, "response").
				isEqualTo("failed");
			// A response names a receipt that is a file, so that the requester can read what it holds
			if (isLink)
				requireThat(response.has("receipt"), "namesReceipt").isFalse();
		}
	}

	/**
	 * Verifies that the server makes the folder that receives a session's turns itself, before it starts the runner, and
	 * refuses, without starting the runner, a request whose folder for those turns the requesting session made a link
	 * while the request was queued.
	 *
	 * @param isDangling indicates whether the link leads to nothing
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted while it waits for the first session to start
	 */
	@Test(dataProvider = "transcriptLinkTargets", timeOut = 30_000)
	public void startsNoRunnerWithLinkedTurnCopy(boolean isDangling) throws IOException, InterruptedException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "1"))
		{
			Path elsewhere = writeOtherFolder(fixture);
			Map<String, String> otherContents = treeContents(elsewhere);
			Path target = elsewhere;
			if (isDangling)
				target = fixture.root.resolve("absent");
			AtomicInteger launches = new AtomicInteger();
			AtomicBoolean madeBeforeStart = new AtomicBoolean();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			CountDownLatch started = new CountDownLatch(1);
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					launches.incrementAndGet();
					madeBeforeStart.set(Files.isDirectory(Path.of(option(options, "--turn-copy")), LinkOption.NOFOLLOW_LINKS));
					writeCompletedSession(fixture, fileLocks, options);
					FakeHarnessCli process = new FakeHarnessCli(_ ->
					{
					});
					child.set(process);
					started.countDown();
					return process;
				}))
			{
				fixture.writeRequest("first", fixture.document().put("turn_copy", true));
				broker.scan();
				requireThat(started.await(10, TimeUnit.SECONDS), "started").isTrue();
				fixture.writeRequest("second", fixture.document().put("turn_copy", true));
				broker.scan();
				Path link = fixture.responses.resolve("second/turn-copy");
				replaceWithLink(link, target, fixture.root.resolve("aside"));
				child.get().exit();
				fixture.await("first");

				JsonNode response = fixture.await("second");
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
					contains(link.toString());
			}

			requireThat(madeBeforeStart.get(), "madeBeforeStart").isTrue();
			requireThat(launches.get(), "launches").isEqualTo(1);
			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
			requireThat(Files.exists(fixture.root.resolve("absent"), LinkOption.NOFOLLOW_LINKS), "created").isFalse();
		}
	}

	/**
	 * Supplies what can lie in place of the folder of a response's session transcripts before the server makes it.
	 *
	 * @return whether it is a link to another folder rather than a folder
	 */
	@DataProvider
	public Object[][] plantedTranscriptFolders()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that a request whose folder for session transcripts exists before the server makes it is refused, that
	 * nothing is copied into that folder, and that the response names no transcripts.
	 *
	 * @param isLink indicates whether the planted folder is a link to another folder
	 * @throws IOException if fixture, broker or retained evidence I/O fails
	 */
	@Test(dataProvider = "plantedTranscriptFolders", timeOut = 30_000)
	public void copiesNoTranscriptsIntoPlantedFolder(boolean isLink) throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture())
		{
			Path elsewhere = Files.createDirectory(fixture.root.resolve("elsewhere"));
			Path planted = fixture.responses.resolve("first/session-transcripts");
			ScriptedLiveness liveness = new ScriptedLiveness();
			liveness.end();
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			JsonNode response;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					FakeHarnessCli process = inSlotWithReceipt(fixture, fileLocks, options, nestedSessions, "first");
					if (isLink)
						Files.createSymbolicLink(planted, elsewhere);
					else
						Files.createDirectory(planted);
					return process;
				}, RequestLimits.IN_NESTED_SESSION, liveness))
			{
				fixture.writeRequest("first", fixture.document());
				broker.scan();
				response = fixture.await("first");
			}

			requireThat(response.path("status").asString(), "status").withContext(response, "response").
				isEqualTo("refused");
			requireThat(response.path("reason").asString(), "reason").contains(planted.toString());
			requireThat(response.has("session_transcripts"), "namesTranscripts").isFalse();
			// The real path of a link is the folder that it leads to, which the copy would fill
			requireThat(treeContents(planted.toRealPath()), "planted").isEqualTo(Map.of("/", ""));
		}
	}

	/**
	 * Verifies that the answer to a successor export whose response folder the requesting session replaced with a link
	 * after the server copied the turns into it reports the export refused and names the link.
	 *
	 * @throws IOException          if the fixture, the request or its response cannot be read or written
	 * @throws InterruptedException if the retained slot cannot be reserved
	 */
	@Test(timeOut = 30_000)
	public void refusesExportWhoseResponseWasLinked() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			UUID original = UUID.randomUUID();
			retainedTrialWithPrefix(fixture, original);
			Path elsewhere = Files.createDirectory(fixture.root.resolve("elsewhere"));
			List<String> prompts = new CopyOnWriteArrayList<>();
			AtomicReference<Exception> runnerFailure = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (harness, options, _) ->
					startGuardedBridge(fixture, harness, options, prompts, runnerFailure, "correction reply"),
				RequestLimits.IN_NESTED_SESSION, endedProcesses(new AtomicReference<>())))
			{
				RetainedTrialClaim predecessor = retainedClaim(fixture, broker, original);
				suspendAuthorCorrection(fixture, broker, runnerFailure, predecessor);
				retainedClaim(fixture, broker, predecessor.requestId());
				String id;
				Path link;
				// The server writes this answer while it holds its monitor, so this thread holds the monitor until the
				// export has copied the turns, and then replaces the response folder before the answer is written
				synchronized (broker)
				{
					id = requestSuccessorExport(fixture, broker, predecessor);
					link = fixture.responses.resolve(id);
					long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
					while (!Files.isDirectory(link.resolve("retained-prefix")))
					{
						requireThat(System.nanoTime(), "waited").isLessThan(deadline);
						Thread.onSpinWait();
					}
					replaceWithLink(link, elsewhere, fixture.root.resolve("aside"));
				}

				JsonNode response = fixture.await(id);
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
					contains(link.toString());
			}

			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(Map.of("/", ""));
		}
	}

	/**
	 * Verifies that a request whose response folder the requesting session removes after the answer is not run again.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void runsNoAnsweredRequestAgain() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture();
		     SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
			     fixture.options, (_, options, _) -> completingRunner(fixture, fileLocks, options, () ->
			     {
			     })))
		{
			fixture.request("first");
			broker.scan();
			fixture.await("first");
			Path directory = fixture.responses.resolve("first");
			TemporaryDirectories.deleteRecursively(directory);

			broker.scan();

			requireThat(Files.exists(directory, LinkOption.NOFOLLOW_LINKS), "takenAgain").isFalse();
		}
	}

	/**
	 * Verifies that stopping the requested sessions leaves an answered request alone when the requesting session has
	 * removed its response folder.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void stopsNoAnsweredRequest() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture();
		     SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
			     fixture.options, (_, options, _) -> completingRunner(fixture, fileLocks, options, () ->
			     {
			     })))
		{
			fixture.request("first");
			broker.scan();
			fixture.await("first");
			Path directory = fixture.responses.resolve("first");
			TemporaryDirectories.deleteRecursively(directory);

			broker.stopChildren(_ ->
			{
			});

			requireThat(Files.exists(directory, LinkOption.NOFOLLOW_LINKS), "answeredAgain").isFalse();
		}
	}

	/**
	 * Verifies that a request whose response folder is a link when its session is stopped is answered in a folder of its
	 * own, and that the server writes nothing through the link.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted while it waits for the requested session to start
	 */
	@Test(timeOut = 30_000)
	public void refusesLinkPlantedBeforeStop() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path elsewhere = writeOtherFolder(fixture);
			Map<String, String> otherContents = treeContents(elsewhere);
			CountDownLatch started = new CountDownLatch(1);
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					started.countDown();
					return new FakeHarnessCli(_ ->
					{
					});
				}))
			{
				fixture.request("first");
				broker.scan();
				requireThat(started.await(10, TimeUnit.SECONDS), "started").isTrue();
				Path link = fixture.responses.resolve("first");
				replaceWithLink(link, elsewhere, fixture.root.resolve("aside"));

				broker.stopChildren(_ ->
				{
				});

				requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
				JsonNode response = fixture.await("first");
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("stopped");
				requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
					contains(link.toString());
			}
		}
	}

	/**
	 * Supplies which step of the server finds a link in place of the response folder of a request whose runner has not
	 * started.
	 *
	 * @return whether a stop of the requesting turn finds the link, instead of the thread that launches the request
	 */
	@DataProvider
	public Object[][] findersBeforeRunnerStart()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a request whose runner has not started is refused, without a runner, when a link lies in place of its
	 * response folder.
	 *
	 * @param turnStops indicates whether a stop of the requesting turn finds the link, instead of the thread that
	 *                  launches the request
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "findersBeforeRunnerStart", timeOut = 30_000)
	public void refusesLinkBeforeRunnerStart(boolean turnStops) throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path elsewhere = writeOtherFolder(fixture);
			Map<String, String> otherContents = treeContents(elsewhere);
			AtomicInteger launches = new AtomicInteger();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					launches.incrementAndGet();
					return endedRunner();
				}))
			{
				Path link = fixture.responses.resolve("first");
				// The thread that launches the request cannot commit it to a runner while this thread holds the monitor
				synchronized (broker)
				{
					fixture.request("first");
					broker.scan();
					replaceWithLink(link, elsewhere, fixture.root.resolve("aside"));
					if (turnStops)
					{
						broker.stopChildren(_ ->
						{
						});
					}
				}

				JsonNode response = fixture.await("first");
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
					contains(link.toString());
			}

			requireThat(launches.get(), "launches").isEqualTo(0);
			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
		}
	}

	/**
	 * Verifies that a request whose runner has not started when the server closes is refused, not stopped, when a link
	 * lies in place of its response folder.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted while it waits for the launch to be held
	 */
	@Test(timeOut = 30_000)
	public void refusesLinkPlantedBeforeClose() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path elsewhere = writeOtherFolder(fixture);
			Map<String, String> otherContents = treeContents(elsewhere);
			// An earlier session left a record of a process in the first slot, so the thread that launches the request
			// asks whether that process lives before it commits the request to a runner
			Path slot = SessionRequestAccess.requestedSlotsDirectory(fixture.nestedSession).resolve("d1");
			NestedSessionManager earlier = new NestedSessionManager(fixture.fileLocks, slot, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession earlierSession = earlier.create("claude");
			earlier.markHarnessStarting(earlierSession);
			earlier.recordHarnessProcess(earlierSession, 4242, "0f1e2d3c4b5a69788796a5b4c3d2e1f0t5125");
			CountDownLatch held = new CountDownLatch(1);
			AtomicReference<BooleanSupplier> holdLaunch = new AtomicReference<>(() ->
			{
				held.countDown();
				try
				{
					// Only the close of the server ends this wait, by interrupting the thread
					new CountDownLatch(1).await();
				}
				catch (InterruptedException _)
				{
					Thread.currentThread().interrupt();
				}
				return true;
			});
			AtomicInteger launches = new AtomicInteger();
			Path link = fixture.responses.resolve("first");
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					launches.incrementAndGet();
					return endedRunner();
				}, RequestLimits.IN_NESTED_SESSION, endedProcesses(holdLaunch)))
			{
				fixture.request("first");
				broker.scan();
				requireThat(held.await(10, TimeUnit.SECONDS), "held").isTrue();
				replaceWithLink(link, elsewhere, fixture.root.resolve("aside"));
			}

			JsonNode response = fixture.await("first");
			requireThat(response.path("status").asString(), "status").withContext(response, "response").
				isEqualTo("refused");
			requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
				contains(link.toString());
			requireThat(launches.get(), "launches").isEqualTo(0);
			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
		}
	}

	/**
	 * Verifies that a request is reported as stopped, not refused, when a scan finds a link in place of its response
	 * folder while its runner is starting.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void stopsLinkedRequestWhoseRunnerStarts() throws IOException
	{
		AtomicReference<SessionRequestBroker> serving = new AtomicReference<>();
		try (Fixture fixture = new Fixture();
		     FileChannel channel = FileChannel.open(fixture.requests.resolve("first.lock"), StandardOpenOption.CREATE_NEW,
			     StandardOpenOption.WRITE);
		     FileLock _ = channel.lock())
		{
			Path elsewhere = writeOtherFolder(fixture);
			Map<String, String> otherContents = treeContents(elsewhere);
			Path link = fixture.responses.resolve("first");
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					replaceWithLink(link, elsewhere, fixture.root.resolve("aside"));
					Files.writeString(fixture.requests.resolve("first.turn-1.json"),
						"{\"type\":\"turn\",\"prompt\":\"p\"}\n");
					serving.get().scan();
					return endedRunner();
				}))
			{
				serving.set(broker);
				ObjectNode launch = fixture.document().put("input", "stream");
				launch.remove("prompts");
				fixture.writeRequest("first", launch);

				broker.scan();

				JsonNode response = fixture.await("first");
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("stopped");
				requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
					contains(link.toString());
			}

			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
		}
	}

	/**
	 * Verifies that a stop of the requesting turn reports a request whose runner has run as stopped, not refused, when
	 * the requesting session has removed the answered response folder and put a link in its place.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void stopsLinkedRequestWhoseRunnerEnded() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "1"))
		{
			Path elsewhere = writeOtherFolder(fixture);
			Map<String, String> otherContents = treeContents(elsewhere);
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) -> completingRunner(fixture, fileLocks, options, () ->
				{
				})))
			{
				fixture.request("first");
				broker.scan();
				fixture.await("first");
				// The second request waits for the only slot, which the server releases after it forgets the first runner
				fixture.request("second");
				broker.scan();
				fixture.await("second");
				Path link = fixture.responses.resolve("first");
				replaceWithLink(link, elsewhere, fixture.root.resolve("aside"));

				broker.stopChildren(_ ->
				{
				});

				JsonNode response = fixture.await("first");
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("stopped");
				requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
					contains(link.toString());
			}

			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
		}
	}

	/**
	 * Supplies the links that can lie in place of the folders of a result that the server writes.
	 *
	 * @return the replaced folder, relative to the responses folder, or empty for that folder itself, and whether the
	 *   link leads to nothing
	 */
	@DataProvider
	public Object[][] linkedResultFolders()
	{
		return new Object[][]{{"first", false}, {"first", true}, {"", false}, {"", true}};
	}

	/**
	 * Verifies that writing a result into a response folder that is a link writes nothing through it, and puts the result
	 * in a folder of its own.
	 *
	 * @param replaced the replaced folder, relative to the responses folder, or empty for that folder itself
	 * @param dangling indicates whether the link leads to nothing
	 * @throws IOException if fixture I/O fails
	 */
	@Test(dataProvider = "linkedResultFolders")
	public void writesNoResultThroughLink(String replaced, boolean dangling) throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path elsewhere = writeOtherFolder(fixture);
			Map<String, String> otherContents = treeContents(elsewhere);
			Path absent = fixture.root.resolve("absent");
			Path target = elsewhere;
			if (dangling)
				target = absent;
			Path link = fixture.responses.resolve(replaced);
			replaceWithLink(link, target, fixture.root.resolve("aside"));
			Path response = fixture.responses.resolve("first");

			new RetainedTrialResponse(UUID.randomUUID(), RetainedTrialResponse.Status.BUSY, Optional.empty(),
				OptionalInt.empty()).write(fixture.json, "first", response);

			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
			requireThat(Files.exists(absent, LinkOption.NOFOLLOW_LINKS), "absentCreated").isFalse();
			requireThat(Files.isSymbolicLink(link), "linked").isFalse();
			requireThat(response.resolve("response.json"), "response").isRegularFile();
		}
	}

	/**
	 * Verifies that the server takes no streamed record into a response folder that is a link, and stops the request.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted while it waits for the requested session to start
	 */
	@Test(timeOut = 30_000)
	public void refusesLinkPlantedBeforeRecord() throws IOException, InterruptedException
	{
		CountDownLatch started = new CountDownLatch(1);
		try (Fixture fixture = new Fixture();
		     SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
			     fixture.options, (_, _, _) ->
			     {
				     started.countDown();
				     return new FakeHarnessCli(_ ->
				     {
				     });
			     });
		     FileChannel channel = FileChannel.open(fixture.requests.resolve("first.lock"), StandardOpenOption.CREATE_NEW,
			     StandardOpenOption.WRITE);
		     FileLock _ = channel.lock())
		{
			Path elsewhere = writeOtherFolder(fixture);
			Map<String, String> otherContents = treeContents(elsewhere);
			ObjectNode launch = fixture.document().put("input", "stream");
			launch.remove("prompts");
			fixture.writeRequest("first", launch);
			broker.scan();
			requireThat(started.await(10, TimeUnit.SECONDS), "started").isTrue();
			Path link = fixture.responses.resolve("first");
			replaceWithLink(link, elsewhere, fixture.root.resolve("aside"));
			Files.writeString(fixture.requests.resolve("first.turn-1.json"), "{\"type\":\"turn\",\"prompt\":\"p\"}\n");

			broker.scan();

			JsonNode response = fixture.await("first");
			requireThat(response.path("status").asString(), "status").withContext(response, "response").
				isEqualTo("stopped");
			requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
				contains(link.toString());
			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
		}
	}

	/**
	 * Verifies that a server that ends writes nothing through a link that lies in place of the folder that holds the
	 * responses folder.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	// Requirement: R-I323
	@Test(timeOut = 30_000)
	public void endingWritesThroughNoLinkedArea() throws IOException
	{
		try (Fixture fixture = new Fixture();
		     SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
			     fixture.options, (_, _, _) ->
			     {
				     throw new AssertionError("No session was requested");
			     }))
		{
			Path elsewhere = writeOtherFolder(fixture);
			Files.createDirectories(elsewhere.resolve("responses/first"));
			Map<String, String> otherContents = treeContents(elsewhere);
			replaceWithLink(fixture.responses.getParent(), elsewhere, fixture.root.resolve("aside"));

			broker.endUnanswered();

			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
		}
	}

	/**
	 * Supplies where a link lies when the server states a nested session's limits.
	 *
	 * @return the folder that the link replaces, relative to the responses folder, and whether the link leads to nothing
	 */
	@DataProvider
	public Object[][] linksBeforeLimits()
	{
		return new Object[][]{{".", false}, {".", true}, {"..", false}, {"..", true}};
	}

	/**
	 * Verifies that the server states a nested session's limits in a responses folder of its own when a link lies in
	 * place of that folder or of the folder that holds it, as a session that resumes can have left one.
	 *
	 * @param replaced the folder that the link replaces, relative to the responses folder
	 * @param dangling indicates whether the link leads to nothing
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "linksBeforeLimits", timeOut = 30_000)
	public void statesLimitsThroughNoLink(String replaced, boolean dangling) throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path elsewhere = writeOtherFolder(fixture);
			Map<String, String> otherContents = treeContents(elsewhere);
			Path absent = fixture.root.resolve("absent");
			Path target = elsewhere;
			if (dangling)
				target = absent;
			Path link = fixture.responses.resolve(replaced).normalize();
			replaceWithLink(link, target, fixture.root.resolve("aside"));
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new AssertionError("No session was requested");
				}))
			{
				broker.start(_ -> () ->
				{
				});
			}

			requireThat(treeContents(elsewhere), "elsewhere").isEqualTo(otherContents);
			requireThat(Files.exists(absent, LinkOption.NOFOLLOW_LINKS), "absentCreated").isFalse();
			requireThat(Files.isSymbolicLink(link), "linked").isFalse();
			requireThat(fixture.responses.resolve(SessionRequestAccess.LIMITS_FILE), "limits").isRegularFile();
		}
	}

	/**
	 * Supplies where a link lies when the server is about to copy a retained session's turns into a response.
	 *
	 * @return whether the link replaces the request's response folder instead of the retained session's transcripts
	 */
	@DataProvider
	public Object[][] linksBeforeTurnCopy()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Supplies the links that can lie in place of a folder when a retained trial resumes, each with the server step that
	 * reaches it.
	 *
	 * @return where the link lies and what finds it
	 */
	@DataProvider
	public Object[][] resumeLinks()
	{
		return new Object[][]
		{
			{ResumeLink.IN_RETAINED_SESSION},
			{ResumeLink.FOUND_BY_LAUNCH},
			{ResumeLink.FOUND_BY_SCAN},
			{ResumeLink.BEFORE_FAILED_STEP},
			{ResumeLink.BEFORE_FAILED_LAUNCH}
		};
	}

	/**
	 * Verifies that a resume of a retained trial is refused, without a copy of the session's turns and without a runner,
	 * when a link lies in place of a folder of the retained session or of the response folder, whichever step of the
	 * server reaches the link.
	 *
	 * @param link where the link lies and what finds it
	 * @throws IOException          if the fixture, the request or its response cannot be read or written
	 * @throws InterruptedException if the retained slot cannot be reserved
	 */
	@Test(dataProvider = "resumeLinks", timeOut = 30_000)
	public void refusesLinkBeforeResumedCopy(ResumeLink link) throws IOException, InterruptedException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture())
		{
			UUID original = UUID.randomUUID();
			SessionSlots.Slot slot = retainedTrialWithPrefix(fixture, original);
			Path otherSlots = fixture.root.resolve("other-slots");
			NestedSession otherSession = writeNestedSession(fileLocks, otherSlots.resolve("d1"), "s-1", OTHER_SESSION,
				OTHER_CONTENT);
			Map<String, String> otherContents = treeContents(otherSlots);
			Path elsewhere = Files.createDirectory(fixture.root.resolve("elsewhere"));
			AtomicReference<BooleanSupplier> plant = new AtomicReference<>();
			AtomicBoolean plantedResponseLink = new AtomicBoolean();
			AtomicInteger launches = new AtomicInteger();
			HarnessProcessLiveness liveness = endedProcesses(plant);
			if (link == ResumeLink.BEFORE_FAILED_STEP)
				liveness = unreadableProcesses(plant);
			// The launch that fails plants the link itself, so no step before it does
			if (link == ResumeLink.BEFORE_FAILED_LAUNCH)
				liveness = endedProcesses(new AtomicReference<>());
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					if (link == ResumeLink.BEFORE_FAILED_LAUNCH)
					{
						requireThat(plant.getAndSet(null).getAsBoolean(), "linked").isTrue();
						throw new IOException("The runner cannot start");
					}
					launches.incrementAndGet();
					return endedRunner();
				}, RequestLimits.IN_NESTED_SESSION, liveness))
			{
				RetainedTrialClaim claim = retainedClaim(fixture, broker, original);
				Path named = null;
				if (link == ResumeLink.IN_RETAINED_SESSION)
				{
					named = slot.root().resolve("claude").resolve(slot.slotId()).resolve("artifacts/session-transcripts");
					replaceWithLink(named, otherSession.sessionTranscripts(), fixture.root.resolve("aside"));
				}
				else
				{
					BooleanSupplier linkResponse = linkNewResponse(fixture, elsewhere,
						name -> !name.startsWith(RetainedTrialRequest.PREFIX));
					plant.set(() ->
					{
						// The launch's thread plants the link here. Holding the monitor keeps every other thread's scan out until
						// the link is planted and, where a scan is to find it, found
						synchronized (broker)
						{
							if (!linkResponse.getAsBoolean())
								return false;
							plantedResponseLink.set(true);
							if (link == ResumeLink.FOUND_BY_SCAN)
								scanUnchecked(broker);
							return true;
						}
					});
				}
				Pause pause = () ->
				{
					synchronized (broker)
					{
						// No later scan reaches a planted link, so the other cases leave it to the launch's thread
						if (!plantedResponseLink.get())
							broker.scan();
					}
					Thread.yield();
				};

				LaunchRefusedException refusal = expectThrows(LaunchRefusedException.class,
					() -> resumeRetainedTrial(fixture, claim, pause));
				// The action that planted a link in place of the response folder made its target under the folder's name
				if (named == null)
					named = fixture.responses.resolve(String.join(",", entryNames(elsewhere)));
				requireThat(refusal.getMessage(), "refusal").contains("CAT follows no link").contains(named.toString());
			}

			requireThat(launches.get(), "launches").isEqualTo(0);
			requireThat(plant.get(), "pendingLink").isNull();
			requireThat(treeContents(otherSlots), "otherSlots").isEqualTo(otherContents);
			requireThat(String.join("\n", treeContents(elsewhere).keySet()), "elsewhere").
				doesNotContain("retained-prefix");
			requireThat(String.join("\n", treeContents(fixture.responses).keySet()), "responses").
				doesNotContain("retained-prefix");
			requireNothingOfOtherSession(fixture.responses);
		}
	}

	/**
	 * Verifies that an export of a retained trial's successor fails, without a copy of the session's turns, when a link
	 * lies in place of a folder of the retained session or of the response folder.
	 *
	 * @param inResponse indicates whether the link replaces the request's response folder
	 * @throws IOException          if the fixture, the request or its response cannot be read or written
	 * @throws InterruptedException if the retained slot cannot be reserved
	 */
	@Test(dataProvider = "linksBeforeTurnCopy", timeOut = 30_000)
	public void refusesLinkBeforeSuccessorCopy(boolean inResponse) throws IOException, InterruptedException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture())
		{
			UUID original = UUID.randomUUID();
			SessionSlots.Slot slot = retainedTrialWithPrefix(fixture, original);
			Path otherSlots = fixture.root.resolve("other-slots");
			NestedSession otherSession = writeNestedSession(fileLocks, otherSlots.resolve("d1"), "s-1", OTHER_SESSION,
				OTHER_CONTENT);
			Map<String, String> otherContents = treeContents(otherSlots);
			Path elsewhere = Files.createDirectory(fixture.root.resolve("elsewhere"));
			AtomicReference<BooleanSupplier> plant = new AtomicReference<>();
			List<String> prompts = new CopyOnWriteArrayList<>();
			AtomicReference<Exception> runnerFailure = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (harness, options, _) ->
					startGuardedBridge(fixture, harness, options, prompts, runnerFailure, "correction reply"),
				RequestLimits.IN_NESTED_SESSION, endedProcesses(plant)))
			{
				RetainedTrialClaim predecessor = retainedClaim(fixture, broker, original);
				suspendAuthorCorrection(fixture, broker, runnerFailure, predecessor);
				retainedClaim(fixture, broker, predecessor.requestId());
				if (inResponse)
					plant.set(linkNewResponse(fixture, elsewhere, name -> name.startsWith(RetainedTrialRequest.PREFIX)));
				else
				{
					replaceWithLink(slot.root().resolve("claude").resolve(slot.slotId()).
						resolve("artifacts/session-transcripts"), otherSession.sessionTranscripts(),
						fixture.root.resolve("aside"));
				}

				String id = requestSuccessorExport(fixture, broker, predecessor);

				JsonNode response = fixture.await(id);
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("failed");
				requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link");
				requireThat(String.join("\n", treeContents(fixture.responses.resolve(id)).keySet()), "response").
					doesNotContain("retained-prefix");
				requireNothingOfOtherSession(fixture.responses.resolve(id));
			}

			requireThat(plant.get(), "pendingLink").isNull();
			requireThat(treeContents(otherSlots), "otherSlots").isEqualTo(otherContents);
			requireThat(String.join("\n", treeContents(elsewhere).keySet()), "elsewhere").
				doesNotContain("retained-prefix");
		}
	}

	/**
	 * Supplies the folders on the way to a requested session's results that can be replaced with a link.
	 *
	 * @return the replaced folder, relative to the slot's folder
	 */
	@DataProvider
	public Object[][] foldersAboveResults()
	{
		return new Object[][]{{"claude"}, {"claude/s-1"}, {"claude/s-1/artifacts"}};
	}

	/**
	 * Verifies that a link planted after the server copied a session's transcripts, while it ends the session's
	 * processes, is refused before the server hands the results on.
	 *
	 * @param replaced the replaced folder, relative to the slot's folder
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "foldersAboveResults", timeOut = 30_000)
	public void refusesLinkPlantedBeforeHandOn(String replaced) throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture())
		{
			Path otherSlots = fixture.root.resolve("other-slots");
			writeNestedSession(fileLocks, otherSlots.resolve("d1"), "s-1", OTHER_SESSION, OTHER_CONTENT);
			Map<String, String> otherContents = treeContents(otherSlots);
			AtomicReference<BooleanSupplier> plant = new AtomicReference<>();
			AtomicReference<Path> link = new AtomicReference<>();
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					FakeHarnessCli process = inSlotWithReceipt(fixture, fileLocks, options, nestedSessions, "first");
					link.set(Path.of(option(options, "--results")).resolve(replaced));
					plant.set(() ->
					{
						replaceWithLink(link.get(), otherSlots.resolve("d1").resolve(replaced),
							fixture.root.resolve("aside"));
						return true;
					});
					return process;
				}, RequestLimits.IN_NESTED_SESSION, endedProcesses(plant)))
			{
				fixture.writeRequest("first", fixture.document());
				broker.scan();

				JsonNode response = fixture.await("first");
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("CAT follows no link").
					contains(link.get().toString());
				// The server had copied the transcripts when the link was planted
				requireThat(fixture.responses.resolve("first/session-transcripts"), "transcripts").isDirectory();
			}

			requireThat(treeContents(otherSlots), "otherSlots").isEqualTo(otherContents);
			requireNothingOfOtherSession(fixture.responses.resolve("first"));
		}
	}

	/**
	 * Creates a nested session in a slot's folder, as the runner of a requested session does, holding a transcript and a
	 * project file.
	 *
	 * @param fileLocks the locks of the session's manager
	 * @param slot      the slot's folder
	 * @param slotId    the identifier of the nested session
	 * @param sessionId the harness session that the nested session records
	 * @param content   the name and the contents of the transcript and of the project file
	 * @return the nested session
	 * @throws IOException if the nested session cannot be written
	 */
	private static NestedSession writeNestedSession(FileLocks fileLocks, Path slot, String slotId, String sessionId,
		String content) throws IOException
	{
		NestedSessionManager manager = new NestedSessionManager(fileLocks, slot, Clock.systemUTC(),
			Yielding.fileReplacer()).withFixedSlotId(slotId);
		NestedSession session = manager.create("claude");
		manager.recordHarnessSession(session, sessionId);
		Files.writeString(Files.createDirectories(session.sessionTranscripts()).resolve(content + ".jsonl"), content);
		Files.writeString(Files.createDirectories(session.directory().resolve("project")).resolve(content), content);
		return session;
	}

	/**
	 * Does in its slot what the runner of a requested session that completes does.
	 *
	 * @param fixture   the requesting nested session
	 * @param fileLocks the locks of the session's manager
	 * @param options   the runner's options
	 * @throws IOException if the nested session or its receipt cannot be written
	 */
	private static void writeCompletedSession(Fixture fixture, FileLocks fileLocks, List<String> options)
		throws IOException
	{
		NestedSession session = writeNestedSession(fileLocks, Path.of(option(options, "--results")),
			option(options, "--slot-id"), CHILD_SESSION, "native");
		Path transcript = Files.writeString(Path.of(option(options, "--output")), "bridge");
		NestedSessionReceipt.write(fixture.json, Yielding.fileReplacer(), Path.of(option(options, "--receipt")), session,
			transcript, List.of());
	}

	/**
	 * Puts a symbolic link in place of a folder, as a session that can write the folder's parent does.
	 *
	 * @param folder the folder, which need not exist
	 * @param target what the link leads to
	 * @param aside  where an existing folder is moved
	 * @throws UncheckedIOException if the folder cannot be replaced
	 */
	private static void replaceWithLink(Path folder, Path target, Path aside)
	{
		try
		{
			if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS))
				Files.move(folder, aside);
			else
				Files.createDirectories(folder.getParent());
			Files.createSymbolicLink(folder, target);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Requires that no file of a response holds anything of the other session.
	 *
	 * @param response the response's folder
	 * @throws IOException if the response cannot be read
	 */
	private static void requireNothingOfOtherSession(Path response) throws IOException
	{
		Map<String, String> contents = treeContents(response);
		requireThat(String.join("\n", contents.keySet()), "names").doesNotContain(OTHER_CONTENT);
		requireThat(String.join("\n", contents.values()), "contents").doesNotContain(OTHER_CONTENT).
			doesNotContain(OTHER_SESSION);
	}

	/**
	 * Creates a folder outside the responses that holds files of its own, one of them in a folder named as a response
	 * folder.
	 *
	 * @param fixture the requesting nested session
	 * @return the folder
	 * @throws IOException if the folder cannot be written
	 */
	private static Path writeOtherFolder(Fixture fixture) throws IOException
	{
		Path folder = fixture.root.resolve("elsewhere");
		Files.writeString(Files.createDirectories(folder.resolve("first")).resolve("kept"), OTHER_CONTENT);
		Files.writeString(folder.resolve("kept"), OTHER_CONTENT);
		return folder;
	}

	/**
	 * Creates a double of a requested runner that has already ended, so that a server that starts it still answers and
	 * the test ends.
	 *
	 * @return the runner
	 */
	private static FakeHarnessCli endedRunner()
	{
		FakeHarnessCli process = new FakeHarnessCli(_ ->
		{
		});
		process.exit();
		return process;
	}

	/**
	 * Starts a double of a requested runner that completes and, standing in for its session, runs an action when it
	 * receives the record that ends the session.
	 *
	 * @param fixture   the requesting nested session
	 * @param fileLocks the locks of the session's manager
	 * @param options   the runner's options
	 * @param atEnd     what the session does before it ends
	 * @return the runner
	 * @throws IOException if the nested session or its receipt cannot be written
	 */
	private static FakeHarnessCli completingRunner(Fixture fixture, FileLocks fileLocks, List<String> options,
		Runnable atEnd) throws IOException
	{
		writeCompletedSession(fixture, fileLocks, options);
		AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
		Consumer<String> actAtEnd = line ->
		{
			if (fixture.json.readTree(line).path("type").asString().equals("complete"))
				atEnd.run();
		};
		FakeHarnessCli process = new FakeHarnessCli(actAtEnd.andThen(exitOnCompleteRecord(fixture.json, child)));
		child.set(process);
		return process;
	}

	/**
	 * Creates a liveness in which no recorded process lives, and which runs an action when the server asks about one, as
	 * a requesting session that acts between two steps of the server does.
	 *
	 * @param action the action to run, which returns {@code true} once it has acted and is not run again; {@code null}
	 *               for none
	 * @return the liveness
	 */
	private static HarnessProcessLiveness endedProcesses(AtomicReference<BooleanSupplier> action)
	{
		return new HarnessProcessLiveness()
		{
			@Override
			public boolean isAlive(long pid, String start)
			{
				// Taken while it runs, so that the server's threads run it once
				BooleanSupplier pending = action.getAndSet(null);
				if (pending != null && !pending.getAsBoolean())
					action.set(pending);
				return false;
			}

			@Override
			public boolean terminate(long pid, String start)
			{
				return false;
			}
		};
	}

	/**
	 * Creates a liveness that runs an action as {@link #endedProcesses(AtomicReference)} does, except that the call in
	 * which the action acts fails, as one does that cannot establish when a recorded process started.
	 *
	 * @param action the action to run, which returns {@code true} once it has acted and is not run again
	 * @return the liveness
	 */
	private static HarnessProcessLiveness unreadableProcesses(AtomicReference<BooleanSupplier> action)
	{
		return new HarnessProcessLiveness()
		{
			@Override
			public boolean isAlive(long pid, String start) throws IOException
			{
				BooleanSupplier pending = action.getAndSet(null);
				if (pending == null)
					return false;
				if (pending.getAsBoolean())
					throw new IOException("The process cannot be read");
				action.set(pending);
				return false;
			}

			@Override
			public boolean terminate(long pid, String start)
			{
				return false;
			}
		};
	}

	/**
	 * Scans for requests where no checked exception can be thrown.
	 *
	 * @param broker the broker
	 * @throws UncheckedIOException if the scan fails
	 */
	private static void scanUnchecked(SessionRequestBroker broker)
	{
		try
		{
			broker.scan();
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Creates an action that replaces the response folder of the next matching request with a link.
	 *
	 * @param fixture   the requesting nested session
	 * @param elsewhere receives the folder that the link leads to, under the name of the response folder
	 * @param matches   indicates whether a response folder's name is that of the awaited request
	 * @return the action, which returns {@code true} once it has planted the link
	 * @throws IOException if the responses cannot be listed
	 */
	private static BooleanSupplier linkNewResponse(Fixture fixture, Path elsewhere, Predicate<String> matches)
		throws IOException
	{
		Set<String> earlier = entryNames(fixture.responses);
		return () ->
		{
			try
			{
				for (String name : entryNames(fixture.responses))
				{
					Path response = fixture.responses.resolve(name);
					boolean isAwaited = !earlier.contains(name) && matches.test(name) && Files.isDirectory(response);
					if (!isAwaited)
						continue;
					Path target = Files.createDirectory(elsewhere.resolve(name));
					replaceWithLink(response, target, fixture.root.resolve("aside"));
					return true;
				}
				return false;
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		};
	}

	/**
	 * Lists the names of a folder's entries.
	 *
	 * @param folder the folder
	 * @return the names
	 * @throws IOException if the folder cannot be listed
	 */
	private static Set<String> entryNames(Path folder) throws IOException
	{
		try (Stream<Path> entries = Files.list(folder))
		{
			return entries.map(entry -> entry.getFileName().toString()).collect(Collectors.toSet());
		}
	}

	/**
	 * Resumes a retained trial with one turn, as the launcher of its requesting session does. The launcher never says
	 * that no turn follows, so each scan that serves the request looks for another turn.
	 *
	 * @param fixture the requesting session
	 * @param claim   the claim of the retained checkpoint
	 * @param pause   waits for the server between two looks for the response
	 * @throws IOException if the resume cannot be forwarded or is refused
	 */
	private static void resumeRetainedTrial(Fixture fixture, RetainedTrialClaim claim, Pause pause) throws IOException
	{
		SessionRequestForwarder.serveRetainedTrial(SessionRequestForwarder.Route.RUN, claim, "test command", "claude",
			fixture.root, fixture.project,
			List.of("--resume", RESUMED_SESSION, "--results", fixture.root.resolve("resumed-results").toString(),
				"--model", "haiku", "--effort", "low", "--session-transcripts"),
			new StringReader("{\"type\":\"turn\",\"prompt\":\"correct\"}\n"), new StringWriter(), fixture.requests,
			pause);
	}

	/**
	 * Verifies that a nested session's runner starts the session that its session requests, of either harness, with the
	 * source home of its own launch, marked as passed on so that the child does not check
	 * them against the nested session's policy, and never with the nested session's isolated home; that a child that
	 * refuses a source home lacking its harness's authentication answers the request with the refusal and the reason
	 * that names the files it read; and that a completed child's response records the authentication that its harness
	 * used, naming no secret.
	 *
	 * @throws IOException if the fixture cannot be created or a request cannot be served
	 */
	@Test
	public void passesSourceHomeToEveryChild() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		// Requirement: R-I14
		Path sourceHome = Path.of("/source/home").toAbsolutePath();
		Path codexAuthentication = sourceHome.resolve(".codex").resolve("auth.json");
		try (Fixture fixture = new Fixture("--session-requests", "3", "--home", sourceHome.toString()))
		{
			Map<String, List<String>> started = new ConcurrentHashMap<>();
			AuthenticationEvidence evidence = new AuthenticationEvidence(sourceHome,
				List.of("apiKeyHelper"));
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (harness, options, directory) ->
				{
					AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
					started.put(harness, options);
					if (harness.equals("codex"))
					{
						Files.writeString(directory.resolve(RequestedSessionStarter.ERROR_FILE), "The source home " +
							sourceHome + " holds no codex authentication: the runner read " + codexAuthentication +
							System.lineSeparator());
						FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child),
							HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
						child.set(process);
						return process;
					}
					NestedSessionManager manager = new NestedSessionManager(fileLocks, Path.of(option(options, "--results")),
						Clock.systemUTC(), Yielding.fileReplacer()).withFixedSlotId(option(options, "--slot-id"));
					NestedSession nestedSession = manager.create("claude");
					manager.initialize(nestedSession, fixture.root, fixture.project, "transport", List.of("claude"),
						evidence);
					manager.recordHarnessSession(nestedSession, CHILD_SESSION);
					Path transcript = Files.writeString(Path.of(option(options, "--output")), "bridge");
					NestedSessionReceipt.write(fixture.json, Yielding.fileReplacer(), Path.of(option(options, "--receipt")),
						nestedSession, transcript, List.of());
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 0);
					child.set(process);
					return process;
				}))
			{
				fixture.request("claude-request");
				fixture.writeRequest("codex-request", fixture.document().put("harness", "codex"));
				broker.scan();
				JsonNode claude = fixture.await("claude-request");
				JsonNode codex = fixture.await("codex-request");

				requireThat(claude.path("status").asString(), "claudeStatus").withContext(claude, "response").
					isEqualTo("completed");
				requireThat(AuthenticationEvidence.fromJson(claude.path(AuthenticationEvidence.FIELD)), "evidence").
					isEqualTo(evidence);
				requireThat(codex.path("status").asString(), "codexStatus").isEqualTo("refused");
				requireThat(codex.path("reason").asString(), "codexReason").contains(codexAuthentication.toString());
				Path nestedHome = fixture.nestedSession.directory().resolve("home");
				for (String harness : List.of("claude", "codex"))
				{
					List<String> arguments = started.get(harness);
					requireThat(arguments, harness).isNotNull();
					requireThat(option(arguments, "--home"), harness + ".home").isEqualTo(sourceHome.toString());
					requireThat(arguments, harness).doesNotContain(RetiredNames.OPTION);
					requireThat(arguments, harness).contains("--inherited-source-home");
					for (String argument : arguments)
						requireThat(argument, harness + ".argument").doesNotContain(nestedHome.toString());
				}
			}
		}
	}

	/**
	 * Supplies the request depths of a requesting nested session and the depth that each requested session must receive,
	 * or {@code -1} when the requested session must not request sessions.
	 *
	 * @return the nested session's depth and the requested session's depth
	 */
	@DataProvider
	public Object[][] requestDepths()
	{
		return new Object[][]{{0, -1}, {1, 0}, {3, 2}};
	}

	/**
	 * Verifies that a requested session may request sessions in turn, as many as the requesting nested session, only
	 * while the nested session's request depth leaves a level below it, and that each level lowers the depth by one.
	 *
	 * @param depth    the requesting nested session's request depth
	 * @param expected the requested session's request depth, or {@code -1} if it must request none
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "requestDepths", timeOut = 30_000)
	public void passesRequestDepthDown(int depth, int expected) throws IOException
	{
		// Requirement: R-I11
		try (Fixture fixture = new Fixture("--session-requests", "1", "--request-depth", String.valueOf(depth)))
		{
			AtomicReference<List<String>> arguments = new AtomicReference<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					arguments.set(options);
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 1);
					child.set(process);
					return process;
				}))
			{
				fixture.request("first");
				broker.scan();
				fixture.await("first");
			}
			if (expected < 0)
				requireThat(arguments.get(), "arguments").doesNotContain("--session-requests");
			else
				requireThat(option(arguments.get(), "--session-requests"), "sessionRequests").isEqualTo("1");
			if (expected <= 0)
				requireThat(arguments.get(), "arguments").doesNotContain("--request-depth");
			else
				requireThat(option(arguments.get(), "--request-depth"), "requestDepth").
					isEqualTo(String.valueOf(expected));
		}
	}

	/**
	 * Verifies that the broker tells the runner of a session that a nested session requests which folder is the nested
	 * session's project, so that the runner can compare the project files of the two, when the nested session's commands
	 * run in a sandbox or when its runner states no policy that shows they do not.
	 *
	 * @param statesPolicy {@code true} if the nested session's runner states a sandbox policy, {@code false} if it
	 *                     states none
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "statedOrUnstatedSandbox", timeOut = 30_000)
	public void namesSandboxedRequester(boolean statesPolicy) throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			ParentPolicy owner = null;
			if (statesPolicy)
			{
				owner = new ChildPolicy(List.of(fixture.root), List.of(), List.of(), List.of(), Set.of(), false).
					asParentPolicy();
			}

			List<String> arguments = runnerArguments(fixture, owner);

			requireThat(option(arguments, RunnerArguments.SANDBOXED_REQUESTER_PROJECT_OPTION), "requesterProject").
				isEqualTo(fixture.nestedSession.directory().resolve("project").toString());
		}
	}

	/**
	 * Returns the owner policies under which a nested session's commands count as sandboxed.
	 *
	 * @return for each case, whether the nested session's runner states a sandbox policy
	 */
	@DataProvider
	public Object[][] statedOrUnstatedSandbox()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Verifies that the broker names no requesting project to the runner of a session that a nested session without a
	 * command sandbox requests, so that the runner does not restrict that session's project files.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void namesNoUnsandboxedRequester() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			List<String> arguments = runnerArguments(fixture, ParentPolicy.UNSANDBOXED);

			requireThat(arguments, "arguments").doesNotContain(RunnerArguments.SANDBOXED_REQUESTER_PROJECT_OPTION);
		}
	}

	/**
	 * Has a broker start one requested session, which completes.
	 *
	 * @param fixture     the requesting nested session
	 * @param ownerPolicy the policy that the nested session's sandbox applies to its commands, or {@code null} if its
	 *                    runner states none
	 * @return the options that the broker gave the requested session's runner
	 * @throws IOException if fixture or broker I/O fails
	 */
	private static List<String> runnerArguments(Fixture fixture, ParentPolicy ownerPolicy) throws IOException
	{
		AtomicReference<List<String>> arguments = new AtomicReference<>();
		AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
		try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
			fixture.options, null, ownerPolicy, (_, options, _) ->
			{
				arguments.set(options);
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 1);
				child.set(process);
				return process;
			}))
		{
			fixture.request("first");
			broker.scan();
			fixture.await("first");
		}
		return arguments.get();
	}

	/**
	 * Verifies that the runner states the nested session's limits in the responses directory when its broker starts and
	 * again whenever it accepts a request, so that a command can tell before it changes anything whether the nested
	 * session allows a further session, and that a reader of the file gets the reason with which the runner would refuse
	 * one.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void statesLimits() throws IOException
	{
		try (Fixture fixture = new Fixture("--session-requests", "1", "--request-depth", "2"))
		{
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			Path file = fixture.responses.resolve(SessionRequestAccess.LIMITS_FILE);
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 1);
					child.set(process);
					return process;
				}))
			{
				broker.start(_ -> () ->
				{
				});
				requireThat(fixture.json.readTree(file.toFile()), "started").isEqualTo(fixture.json.readTree(
					"{\"format_version\":1,\"requests_allowed\":1,\"requests_used\":0,\"depth_remaining\":2}"));
				requireThat(SessionRequestAccess.furtherRequestRefusal(fixture.requests), "before").isEmpty();

				fixture.request("first");
				broker.scan();
				fixture.await("first");
				requireThat(fixture.json.readTree(file.toFile()), "accepted").isEqualTo(fixture.json.readTree(
					"{\"format_version\":1,\"requests_allowed\":1,\"requests_used\":1,\"depth_remaining\":2}"));
				requireThat(SessionRequestAccess.furtherRequestRefusal(fixture.requests), "spent").
					isEqualTo(Optional.of(SessionRequestAccess.limitReason(1)));
			}
		}
	}

	/**
	 * Verifies that a nested session whose options allow no session request states so in its limits, and that a reader of
	 * the file gets the reason that names the caller's options that would allow the sessions.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void statesNoRequests() throws IOException
	{
		try (Fixture fixture = new Fixture("--session-requests", "0");
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
				(_, _, _) ->
			{
				throw new AssertionError("A nested session that allows no request starts no session");
			}))
		{
			broker.start(_ -> () ->
			{
			});
			requireThat(SessionRequestAccess.furtherRequestRefusal(fixture.requests), "refusal").
				isEqualTo(Optional.of(SessionRequestAccess.NO_REQUESTS_REASON));
		}
	}

	/**
	 * Verifies that a nested session whose request server withheld the session requests that its caller allows gives the
	 * server's reason in its limits, in its answer to a session request and in its answer to a worktree request.
	 *
	 * @throws IOException if fixture, broker or request I/O fails
	 */
	@Test(timeOut = 30_000)
	public void statesWithheldRequestsReason() throws IOException
	{
		// Requirement: R-I9, R-I11
		try (Fixture fixture = new Fixture("--session-requests", "0"))
		{
			String reason = "this nested session allows no further sessions: the codex program is writable";
			List<String> arguments = WithheldRequestsReasonFile.runnerArguments(List.of(),
				fixture.root.resolve("runner-input"), reason);
			HarnessRunnerOptions options = fixture.options.withWithheldRequestsReason(arguments.toArray(String[]::new));
			Path campaign = Files.createDirectories(fixture.project.resolve(".cat/sessions/s1/optimizer/c1"));
			AtomicInteger checks = new AtomicInteger();
			StringWriter printed = new StringWriter();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, options,
				(_, _, _) ->
				{
					throw new AssertionError("A nested session that allows no request starts no session");
				}))
			{
				broker.start(_ -> () ->
				{
				});
				requireThat(SessionRequestAccess.furtherRequestRefusal(fixture.requests), "limitsRefusal").
					isEqualTo(Optional.of(reason));

				SessionRequestCli.execute(new String[]{"--harness", "claude", "--project", fixture.project.toString(),
					"--prompt", fixture.project.resolve("prompt").toString(), "--model", "haiku", "--effort", "low"},
					fixture.requests, Clock.systemUTC(), () ->
				{
					if (checks.incrementAndGet() > 1_000_000)
						throw new IOException("The request was not answered");
					broker.scan();
					Thread.yield();
				}, new PrintWriter(printed, true));

				WorktreeRefusedException refusal = expectThrows(WorktreeRefusedException.class,
					() -> fixture.worktreeClient(broker).add(fixture.project, campaign));
				requireThat(refusal.getMessage(), "worktreeRefusal").contains(reason);
			}
			JsonNode response = fixture.json.readTree(Path.of(printed.toString().strip()).toFile());
			requireThat(response.path("status").asString(), "responseStatus").isEqualTo("refused");
			requireThat(response.path("reason").asString(), "responseReason").isEqualTo(reason);
		}
	}

	/**
	 * Verifies that the runner states its own build in the limits when its broker starts, so that a command that runs
	 * from another copy of CAT can tell that it is not the build that serves it, and that a reader reads that build.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void statesRunnerVersion() throws IOException
	{
		// Requirement: R-I125
		try (Fixture fixture = new Fixture("--session-requests", "1");
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
				(_, _, _) ->
			{
				throw new AssertionError("The nested session requests no session");
			}))
		{
			Path file = fixture.responses.resolve(SessionRequestAccess.LIMITS_FILE);
			Files.createDirectories(fixture.root.resolve("bin"));
			Files.writeString(fixture.root.resolve("bin/VERSION"), "1.0+b0123456789ab\n");
			broker.start(_ -> () ->
			{
			});
			requireThat(fixture.json.readTree(file.toFile()), "started").isEqualTo(fixture.json.readTree(
				"{\"format_version\":1,\"requests_allowed\":1,\"requests_used\":0,\"depth_remaining\":0," +
					"\"runner_version\":\"1.0+b0123456789ab\"}"));
			requireThat(SessionRequestAccess.runnerVersion(fixture.requests), "runnerVersion").
				isEqualTo(Optional.of("1.0+b0123456789ab"));
		}
	}

	/**
	 * Verifies that a runner that resumes a nested session states its own build when its broker starts, over a limits
	 * file that an earlier runner of another build left, before the session runs a command and without any request.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void resumedRunnerReplacesEarlierBuild() throws IOException
	{
		// Requirement: R-I125
		try (Fixture fixture = new Fixture("--session-requests", "1", "--slot-id", "s-1", "--resume-slot",
			"5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90");
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
				(_, _, _) ->
			{
				throw new AssertionError("The nested session requests no session");
			}))
		{
			requireThat(fixture.options.resumeSlot(), "resumeSlot").isNotNull();
			Files.writeString(fixture.responses.resolve(SessionRequestAccess.LIMITS_FILE),
				"{\"format_version\":1,\"requests_allowed\":1,\"requests_used\":0,\"depth_remaining\":0," +
					"\"runner_version\":\"1.0+b2280209e2eb1\"}");
			requireThat(SessionRequestAccess.runnerVersion(fixture.requests), "earlierVersion").
				isEqualTo(Optional.of("1.0+b2280209e2eb1"));
			Files.createDirectories(fixture.root.resolve("bin"));
			Files.writeString(fixture.root.resolve("bin/VERSION"), "1.0+bbe2ab904e23e\n");
			broker.endUnanswered();
			broker.start(_ -> () ->
			{
			});
			requireThat(SessionRequestAccess.runnerVersion(fixture.requests), "resumedVersion").
				isEqualTo(Optional.of("1.0+bbe2ab904e23e"));
		}
	}

	/**
	 * Verifies that the limits state no runner build when the runner's artifact states no version, and that a reader
	 * then learns no build.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void statesNoRunnerVersionWithoutOne() throws IOException
	{
		// Requirement: R-I125
		try (Fixture fixture = new Fixture("--session-requests", "1");
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
				(_, _, _) ->
			{
				throw new AssertionError("The nested session requests no session");
			}))
		{
			broker.start(_ -> () ->
			{
			});
			requireThat(fixture.json.readTree(fixture.responses.resolve(SessionRequestAccess.LIMITS_FILE).toFile()),
				"limits").isEqualTo(fixture.json.readTree(
				"{\"format_version\":1,\"requests_allowed\":1,\"requests_used\":0,\"depth_remaining\":0}"));
			requireThat(SessionRequestAccess.runnerVersion(fixture.requests), "runnerVersion").isEmpty();
		}
	}

	/**
	 * Verifies that a request installs CAT in the requested session's home only when it asks for it, so that the
	 * requested session has CAT's rules and launchers, such as the runner launchers through which it requests sessions in
	 * turn.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void installsCatWhenRequested() throws IOException
	{
		try (Fixture fixture = new Fixture("--session-requests", "2"))
		{
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					arguments.add(options);
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 1);
					child.set(process);
					return process;
				}))
			{
				fixture.request("plain");
				broker.scan();
				fixture.await("plain");
				fixture.writeRequest("installed", fixture.document().put("install_cat", true));
				broker.scan();
				fixture.await("installed");
			}
			requireThat(arguments.get(0), "plain").doesNotContain("--install-cat");
			requireThat(arguments.get(1), "installed").contains("--install-cat");
		}
	}

	/**
	 * Verifies that a request's extra permissions reach the requested session's runner as a file of the same
	 * permissions, and that a request without them gives the runner no such option.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void givesChildTheRequestedExtraPermissions() throws IOException
	{
		try (Fixture fixture = new Fixture("--session-requests", "2"))
		{
			ExtraPermissions extra = new ExtraPermissions(List.of(fixture.root.resolve("registry cache")),
				Set.of("registry.example"));
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			List<ExtraPermissions> given = new CopyOnWriteArrayList<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					arguments.add(options);
					if (options.contains(ExtraPermissions.OPTION))
						given.add(ExtraPermissions.read(fixture.json, Path.of(option(options, ExtraPermissions.OPTION))));
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 1);
					child.set(process);
					return process;
				}))
			{
				fixture.request("plain");
				broker.scan();
				fixture.await("plain");
				fixture.writeRequest("extra", fixture.document().set("extra_permissions", extra.toDocument(fixture.json)));
				broker.scan();
				fixture.await("extra");
			}
			requireThat(arguments.get(0), "plain").doesNotContain(ExtraPermissions.OPTION);
			requireThat(given, "given").isEqualTo(List.of(extra));
		}
	}

	/**
	 * Verifies that the broker tells the runner that it starts the SHA-256 digest of the bytes of the extra permissions
	 * file and of the answer schema file that it wrote for that runner.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void statesDigestsOfRequestFiles() throws IOException
	{
		try (Fixture fixture = new Fixture("--session-requests", "2"))
		{
			ExtraPermissions extra = new ExtraPermissions(List.of(), Set.of("registry.example"));
			var started = new AtomicReference<List<String>>();
			var written = new CopyOnWriteArrayList<String>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					started.set(List.copyOf(options));
					for (String name : List.of(ExtraPermissions.OPTION, RunnerArguments.ANSWER_SCHEMA_OPTION))
						written.add(Sha256.of(Files.readAllBytes(Path.of(option(options, name)))).hex());
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 1);
					child.set(process);
					return process;
				}))
			{
				ObjectNode document = fixture.document();
				document.set("extra_permissions", extra.toDocument(fixture.json));
				document.putObject("answer_schema").put("type", "object");
				fixture.writeRequest("digests", document);
				broker.scan();
				fixture.await("digests");
			}
			requireThat(option(started.get(), ExtraPermissions.OPTION + "-sha256"), "extraDigest").
				isEqualTo(written.get(0));
			requireThat(option(started.get(), RunnerArguments.ANSWER_SCHEMA_OPTION + "-sha256"), "schemaDigest").
				isEqualTo(written.get(1));
		}
	}

	/**
	 * Verifies that a request whose extra permissions are not valid is refused and starts no session.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void refusesInvalidExtraPermissions() throws IOException
	{
		try (Fixture fixture = new Fixture();
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
				(_, _, _) ->
			{
				throw new AssertionError("Invalid extra permissions cannot start a child");
			}))
		{
			ObjectNode extra = fixture.json.createObjectNode().put("format_version", 1);
			extra.putArray("writes").add("relative/cache");
			fixture.writeRequest("bad", fixture.document().set("extra_permissions", extra));
			broker.scan();
			JsonNode response = fixture.await("bad");
			requireThat(response.path("status").asString(), "status").isEqualTo("refused");
			requireThat(response.path("reason").asString(), "reason").contains(Path.of("relative/cache").toString());
		}
	}

	/**
	 * Verifies that a requested session that its runner refuses to launch, because the requesting session's sandbox
	 * lacks permissions that the session needs, is answered as refused with the runner's reason, which names them.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void answersRefusedWhenRunnerRefusesLaunch() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			String reason = "The session needs host registry.example, which the parent's sandbox does not allow";
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, directory) ->
				{
					Files.writeString(directory.resolve("runner.stderr"), reason + System.lineSeparator());
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child),
						HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
					child.set(process);
					return process;
				}))
			{
				fixture.request("refused");
				broker.scan();
				JsonNode response = fixture.await("refused");
				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").isEqualTo(reason);
			}
		}
	}

	/**
	 * Verifies that, on Windows, where a request archive is opened exclusively so that no writer can change it while
	 * it is read, a request whose archive another handle still holds open, as a program that scans a file that was just
	 * written does, gets no response and no response directory on that scan, does not use up the nested session's
	 * allowance of sessions, and is served by a scan after the handle is closed. On other platforms an open handle does
	 * not prevent the copy, so the request is served by the first scan.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void servesRequestWhoseArchiveWasBusy() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			AtomicInteger started = new AtomicInteger();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					started.incrementAndGet();
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 75);
					child.set(process);
					return process;
				}))
			{
				fixture.request("busy");
				Path archive = fixture.requests.resolve("busy.tar");
				try (FileChannel _ = FileChannel.open(archive, StandardOpenOption.READ, StandardOpenOption.WRITE))
				{
					broker.scan();
					if (Platform.current().isWindows())
					{
						requireThat(Files.exists(fixture.responses.resolve("busy")), "responseDirectoryExists").isFalse();
						requireThat(started.get(), "startedWhileBusy").isEqualTo(0);
					}
				}
				broker.scan();
				requireThat(fixture.await("busy").path("status").asString(), "status").isEqualTo("capacity");
				requireThat(started.get(), "started").isEqualTo(1);
			}
		}
	}

	/**
	 * Supplies invalid request mutations, including unsafe archives and invalid manifest fields.
	 *
	 * @return invalid input categories
	 */
	@DataProvider
	public Object[][] invalidRequests()
	{
		return new Object[][]{{"outside"}, {"absolute"}, {"parent"}, {"drive"}, {"backslash"},
			{"link_escape"}, {"link_absolute"}, {"link_beyond_project"}, {"link_back_out"}, {"link_broken"},
			{"link_through"}, {"link_in_plugin"}, {"link_workspace_escape"}, {"link_workspace_escape_after_missing_name"},
			{"link_workspace_through"}, {"link_workspace_cycle"}, {"hardlink_entry"}, {"special"}, {"duplicate"},
			{"directory_duplicate"},
			{"too_many"}, {"large_entry"}, {"pax_chain"}, {"pax_size"}, {"long_chain"}, {"long_size"},
			{"manifest_size"}, {"prompt_size"}, {"total_size"}, {"checksum"}, {"sparse"},
			{"request_link"}, {"request_hardlink"}, {"oversized"},
			{"unknown_field"}, {"wrong_type"}, {"bad_version"}, {"unsupported_harness"}, {"malformed"},
			{"empty"}, {"trailing"}, {"harness_path"}, {"prompt_outside"}, {"plugin_outside"}};
	}

	/**
	 * Verifies that hostile inputs produce refusals and never reach the child starter. Among them are symbolic links
	 * that the extracted project cannot hold: one whose target leaves the project, by its text or through another link,
	 * or does not exist, one that an entry's path passes through, and one outside the project. The workspace
	 * holds links under similar limits: its links may not lead out of it, as text or past a name that does not
	 * exist, or form a cycle, or be passed through.
	 * <p>
	 * The entry-count, cumulative-size and whole-archive-size cases cross the bounds that {@link #limits(String)}
	 * gives the broker, which are small enough for a few small entries to cross; the other cases use the bounds of
	 * every request.
	 *
	 * @param kind the invalid input category
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "invalidRequests")
	public void refusesHostileInputs(String kind) throws IOException
	{
		// Requirement: R-I9
		try (Fixture fixture = new Fixture();
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
				(_, _, _) ->
			{
				throw new AssertionError("Invalid inputs cannot start a child");
			}, limits(kind)))
		{
			ObjectNode request = fixture.request("bad");
			switch (kind)
			{
				case "outside" -> request.put("project", fixture.root.toString());
				case "unsupported_harness" -> request.put("harness", "unknown");
				case "harness_path" -> request.put("harness", "../../outside");
				case "prompt_outside" -> request.withArray("prompts").removeAll().add("../outside");
				case "plugin_outside" -> request.withArray("plugins").add("../outside");
				case "unknown_field" -> request.put("unexpected", true);
				case "wrong_type" -> request.put("session_transcripts", "true");
				case "bad_version" -> request.put("format_version", 1);
				default ->
				{
				}
			}
			fixture.writeHostile(request, kind);
			Files.writeString(fixture.requests.resolve(".temporary.tar"), "broken");
			broker.scan();
			JsonNode response = fixture.await("bad");
			requireThat(response.path("status").asString(), "status").isEqualTo("refused");
			if (List.of("too_many", "large_entry", "long_size", "manifest_size", "prompt_size", "total_size").
				contains(kind))
				requireThat(response.path("reason").asString(), "sizeRefusal").contains("bounds");
			if (kind.startsWith("link_"))
				requireThat(response.path("reason").asString(), "linkRefusal").contains("symbolic link");
			requireThat(Files.exists(fixture.responses.resolve(".temporary")), "temporaryResponse").isFalse();
		}
	}

	/**
	 * Verifies that the requested session's project holds each symbolic link that the request's project carries, with
	 * the same target, written before the file that it leads to.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void servesProjectLinks() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			List<Path> targets = new CopyOnWriteArrayList<>();
			List<String> contents = new CopyOnWriteArrayList<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					Path link = Path.of(options.get(options.indexOf("--project") + 1)).resolve("docs/marker");
					targets.add(Files.readSymbolicLink(link));
					contents.add(Files.readString(link));
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 0);
					child.set(process);
					return process;
				}))
			{
				fixture.writeRequest("linked", fixture.document(), Map.of("project/docs/marker", "../marker"));
				broker.scan();
				fixture.await("linked");
			}
			requireThat(targets, "targets").isEqualTo(List.of(Path.of("../marker")));
			requireThat(contents, "contents").isEqualTo(List.of("original"));
		}
	}

	/**
	 * Verifies that the requested session's project holds a link to a target outside the request's project as a link to
	 * the real target rather than to a copy, that its runner is asked to give the target read-only, and that the request
	 * carries nothing for the target.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void servesOutsideLinksAsReadOnlyLinks() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path target = Files.writeString(Files.createDirectory(fixture.root.resolve("shared")).resolve("notes.md"),
				"notes").toRealPath();
			ParentPolicy owner = new ChildPolicy(List.of(fixture.root), List.of(), List.of(), List.of(), Set.of(),
				false).asParentPolicy();
			List<Path> targets = new CopyOnWriteArrayList<>();
			List<String> contents = new CopyOnWriteArrayList<>();
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			JsonNode response;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, null, owner, (_, options, _) ->
				{
					Path link = Path.of(options.get(options.indexOf("--project") + 1)).resolve("docs/notes");
					targets.add(Files.readSymbolicLink(link));
					contents.add(Files.readString(link));
					arguments.add(List.copyOf(options));
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 0);
					child.set(process);
					return process;
				}))
			{
				fixture.writeRequest("outside", fixture.document(),
					Map.of("project/docs/notes", ArchiveLinkTarget.text(target)));
				broker.scan();
				response = fixture.await("outside");
			}
			// A refused request starts no session, so only the response says why no link was read
			requireThat(targets, "targets").withContext(response, "response").isEqualTo(List.of(target));
			requireThat(contents, "contents").isEqualTo(List.of("notes"));
			requireThat(arguments, "arguments").size().isEqualTo(1);
			requireThat(arguments.get(0), "options").contains("--read-only-links");
		}
	}

	/**
	 * Verifies that the broker asks the runner of a requested session to leave out the files that its project's Git
	 * ignore rules ignore only when the request asks for it.
	 *
	 * @param skip whether the request asks to leave out the ignored files
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000, dataProvider = "skipGitignoredChoices")
	public void passesSkipGitignoredToRunner(boolean skip) throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			List<List<String>> arguments = new CopyOnWriteArrayList<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					arguments.add(List.copyOf(options));
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 0);
					child.set(process);
					return process;
				}))
			{
				ObjectNode request = fixture.document();
				if (skip)
					request.put("skip_gitignored", true);
				fixture.writeRequest("skip", request);
				broker.scan();
				fixture.await("skip");
			}
			requireThat(arguments, "arguments").size().isEqualTo(1);
			requireThat(arguments.get(0).contains("--skip-gitignored"), "skipping").isEqualTo(skip);
		}
	}

	/**
	 * Supplies whether a request asks to leave out the ignored files.
	 *
	 * @return the choices
	 */
	@DataProvider(name = "skipGitignoredChoices")
	public Object[][] skipGitignoredChoices()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Supplies the reasons a request's link to a target outside its project is refused.
	 *
	 * @return the kind of refusal
	 */
	@DataProvider
	public Object[][] refusedOutsideLinks()
	{
		return new Object[][]{{"missing"}, {"denied"}, {"inside_denied"}, {"no_policy"}};
	}

	/**
	 * Verifies that the broker refuses, and starts no session for, a request whose project links to a target outside
	 * it that does not exist, that the requesting session's sandbox does not let it read, or that holds such a path, and
	 * a request that a runner with no stated policy serves, because an archive may name any target.
	 *
	 * @param kind the kind of refusal
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "refusedOutsideLinks", timeOut = 30_000)
	public void refusesUnreadableOutsideLinks(String kind) throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path secret = Files.createDirectories(fixture.root.resolve("secret")).toRealPath();
			Files.writeString(secret.resolve("token"), "secret");
			Path target = switch (kind)
			{
				case "missing" -> fixture.root.resolve("absent").toAbsolutePath();
				case "inside_denied" -> secret.getParent();
				default -> secret.resolve("token");
			};
			ParentPolicy owner = null;
			if (!kind.equals("no_policy"))
			{
				owner = new ChildPolicy(List.of(fixture.root), List.of(), List.of(secret), List.of(), Set.of(), false).
					asParentPolicy();
			}
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, null, owner, (_, _, _) ->
				{
					throw new AssertionError("A link to an unreadable target cannot start a session");
				}))
			{
				fixture.writeRequest("outside", fixture.document(),
					Map.of("project/docs/link", ArchiveLinkTarget.text(target)));
				broker.scan();
				JsonNode response = fixture.await("outside");
				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				String reason = response.path("reason").asString();
				String prefix = "The request's project holds a symbolic link to ";
				switch (kind)
				{
					case "missing" -> requireThat(reason, "reason").
						isEqualTo(prefix + target + ", which does not exist");
					case "denied", "inside_denied" ->
					{
						Path real = target.toRealPath();
						requireThat(reason, "reason").isEqualTo(prefix + real + ", which the requesting session may " +
							"not read because its sandbox denies " + secret);
					}
					default -> requireThat(reason, "reason").startsWith(prefix + target + ", which cannot be " +
						"checked: ").contains("states no policy");
				}
			}
		}
	}

	/**
	 * Supplies the ways in which a link of a request's project can reach what the requesting session's launch denies it
	 * reading.
	 *
	 * @return the kind of target
	 */
	@DataProvider
	public Object[][] launchDeniedLinks()
	{
		return new Object[][]{{"inside"}, {"equals"}, {"holds"}, {"unsandboxed"}, {"results_folder"}};
	}

	/**
	 * Verifies that the broker refuses, and starts no session for, a request whose project links to a target that lies
	 * inside, equals or holds a folder that the requesting session's launch denies it reading, or that lies in its
	 * results folder, although the policy that the runner states for the session's commands denies the target nothing.
	 *
	 * @param kind the kind of target
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "launchDeniedLinks", timeOut = 30_000)
	public void refusesLinksIntoLaunchDenials(String kind) throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path file = Files.writeString(fixture.denied.resolve("token"), "secret");
			Path target = switch (kind)
			{
				case "equals" -> fixture.denied;
				case "holds" -> fixture.denied.getParent();
				case "results_folder" -> Files.writeString(Files.createDirectories(
					fixture.options.resultsFolder().resolve("other-session")).resolve("notes.md"), "notes");
				default -> file;
			};
			Path denial = fixture.denied;
			if (kind.equals("results_folder"))
				denial = fixture.options.resultsFolder();
			ParentPolicy owner = new ChildPolicy(List.of(fixture.root.resolve("work")), List.of(), List.of(), List.of(),
				Set.of(), false).asParentPolicy();
			if (kind.equals("unsandboxed"))
				owner = ParentPolicy.UNSANDBOXED;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, null, owner, (_, _, _) ->
				{
					throw new AssertionError("A link to a target that the launch denies cannot start a session");
				}))
			{
				fixture.writeRequest("outside", fixture.document(),
					Map.of("project/docs/link", ArchiveLinkTarget.text(target.toRealPath())));
				broker.scan();
				JsonNode response = fixture.await("outside");
				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").
					startsWith("The request's project holds a symbolic link to " + target.toRealPath()).
					contains("denies it reading " + denial.toRealPath());
			}
		}
	}

	/**
	 * Verifies that when a sandboxed session requests a prompt optimizer's session, the paths that its launch names with
	 * {@code --deny-read}, such as held-out folders, reach the runner that the broker starts as {@code --deny-read}, the
	 * paths that it names with {@code --cat-deny-read} reach it as {@code --cat-deny-read}, and the folders that the
	 * broker chose, in the requesting session's results folder, as {@code --cat-folder-deny-read}.
	 *
	 * @throws IOException if fixture or request I/O fails
	 */
	@Test(timeOut = 60_000)
	public void keepsRequestDenialKindsApart() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path heldOut = Files.createDirectories(fixture.root.resolve("held-out")).toRealPath();
			Path hostProject = Files.createDirectories(fixture.root.resolve("host-project")).toRealPath();
			Path folder = fixture.root.toRealPath().resolve("requester");
			List<String> arguments;
			try (RequestingNestedSession requester = RequestingNestedSession.sandboxed(folder, new FileLocks(), 1))
			{
				Files.createDirectories(requester.plugin());
				SessionRequestForwarder.serve("The test", "claude", Files.createDirectories(fixture.root.resolve("own")),
					List.of("--project", fixture.project.toString(), "--results",
						fixture.root.resolve("requester-results").toString(), "--model", "haiku", "--effort", "low",
						"--deny-read", heldOut.toString(), RunnerArguments.CAT_DENY_READ_OPTION, hostProject.toString(),
						RunnerArguments.OPTIMIZER_SESSION_OPTION),
					new StringReader("{\"type\":\"complete\"}\n"), new StringWriter(), requester.requests(),
					Thread::yield);
				arguments = requester.launches().getFirst();
			}

			requireThat(optionValues(arguments, "--deny-read"), "denied").withContext(arguments, "arguments").
				isEqualTo(List.of(heldOut));
			requireThat(optionValues(arguments, RunnerArguments.CAT_DENY_READ_OPTION), "catDenied").
				withContext(arguments, "arguments").isEqualTo(List.of(hostProject));
			List<Path> brokerFolders = optionValues(arguments, RunnerArguments.CAT_FOLDER_DENY_READ_OPTION);
			requireThat(brokerFolders, "brokerFolders").withContext(arguments, "arguments").isNotEmpty();
			Path requesterResults = folder.resolve("requesting-results");
			requireThat(brokerFolders.stream().allMatch(path -> path.startsWith(requesterResults)),
				"brokerFoldersInResults").withContext(brokerFolders, "brokerFolders").isTrue();
		}
	}

	/**
	 * Verifies that a login file that only CAT denies the requesting session reaches the runner that the broker starts
	 * as CAT's own login denial, so that the requested session does not count it as one that its caller names, whereas a
	 * path that the requesting session's {@code --deny-read} names, a login file included, reaches it as
	 * {@code --deny-read}.
	 *
	 * @throws IOException if fixture or request I/O fails
	 */
	@Test(timeOut = 60_000)
	public void keepsLoginDenialsCats() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path named = Files.writeString(fixture.root.resolve("named.txt"), "named").toRealPath();
			Path login = Files.writeString(fixture.root.resolve("login.key"), "key").toRealPath();
			Path namedLogin = Files.writeString(fixture.root.resolve("named-login.key"), "key").toRealPath();
			List<String> arguments;
			try (RequestingNestedSession requester = RequestingNestedSession.sandboxed(
				fixture.root.toRealPath().resolve("requester"), new FileLocks(), 1, List.of(),
				List.of("--deny-read", named.toString(), "--deny-read", namedLogin.toString()),
				List.of(login, namedLogin)))
			{
				Files.createDirectories(requester.plugin());
				SessionRequestForwarder.serve("The test", "claude", Files.createDirectories(fixture.root.resolve("own")),
					List.of("--project", fixture.project.toString(), "--results",
						fixture.root.resolve("requester-results").toString(), "--model", "haiku", "--effort", "low"),
					new StringReader("{\"type\":\"complete\"}\n"), new StringWriter(), requester.requests(),
					Thread::yield);
				arguments = requester.launches().getFirst();
			}

			requireThat(optionValues(arguments, "--deny-read"), "denied").withContext(arguments, "arguments").
				isEqualTo(List.of(named, namedLogin));
			requireThat(optionValues(arguments, RunnerArguments.CAT_LOGIN_DENY_READ_OPTION), "loginDenied").
				withContext(arguments, "arguments").isEqualTo(List.of(login));
		}
	}

	/**
	 * Returns the path of an extracted request that a requesting session may swap for a link, and the denied file below
	 * the folder that the link leads to.
	 *
	 * @return for each case, the swapped path relative to the request's extracted inputs, and the denied file relative
	 *   to the folder that the link leads to
	 */
	@DataProvider
	public static Object[][] swappedEvidencePaths()
	{
		return new Object[][]
		{
			{"read_only_evidence/0", "held/secret.txt"},
			{"read_only_evidence", "0/held/secret.txt"}
		};
	}

	/**
	 * Verifies that a requesting session that swaps the copy of its evidence, or the folder above it, for a link after
	 * the broker extracted it cannot make the broker delete anything: a file at the denied path below the folder that the
	 * link leads to stays.
	 *
	 * @param swapped    the path that the link replaces, relative to the request's extracted inputs
	 * @param deniedFile the denied file, relative to the folder that the link leads to
	 * @throws IOException if fixture or request I/O fails
	 */
	@Test(dataProvider = "swappedEvidencePaths", timeOut = 30_000)
	public void deletesNothingThroughSwappedCopy(String swapped, String deniedFile) throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path original = fixture.root.toRealPath().resolve("evidence");
			Path outside = fixture.root.resolve("outside");
			Path kept = outside.resolve(deniedFile);
			Files.createDirectories(kept.getParent());
			Files.writeString(kept, "kept");
			fixture.writeEvidenceRequest("first", original, List.of("shown.txt", "held/secret.txt"),
				List.of(original.resolve("held")));
			Path replaced = fixture.responses.resolve("first/inputs").resolve(swapped);
			AtomicBoolean linked = new AtomicBoolean();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, null, ParentPolicy.UNSANDBOXED, (_, _, _) ->
				{
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 0);
					child.set(process);
					return process;
				}))
			{
				broker.onAdmission(() ->
				{
					try
					{
						Files.move(replaced, fixture.root.resolve("moved"));
						Files.createSymbolicLink(replaced, outside);
					}
					catch (IOException e)
					{
						throw new UncheckedIOException(e);
					}
					linked.set(true);
				});
				broker.scan();
				fixture.await("first");
			}

			requireThat(linked.get(), "linked").isTrue();
			requireThat(kept, "kept").isRegularFile();
		}
	}

	/**
	 * Returns the evidence that a request names relative to a folder that holds a denied folder.
	 *
	 * @return for each case, the evidence relative to that folder, the path from the evidence to the denied folder, and
	 *   whether the request's {@code --deny-read} names its file through {@code ..} after a symbolic link
	 */
	@DataProvider
	public static Object[][] reallowedEvidence()
	{
		return new Object[][]
		{
			{"", "held/", false},
			{"held", "", false},
			{"", "held/", true}
		};
	}

	/**
	 * Verifies that a requested session's copy of its evidence keeps a file that the requesting session's sandbox
	 * re-allows reading inside a folder that it denies, and lacks the denied file beside it and the re-allowed file that
	 * the request's {@code --deny-read} names.
	 *
	 * @param given       the evidence, relative to the folder that holds the denied folder
	 * @param toDenied    the path from the evidence to the denied folder
	 * @param throughLink whether {@code --deny-read} names the file through {@code ..} after a symbolic link
	 * @throws IOException if fixture or request I/O fails
	 */
	@Test(dataProvider = "reallowedEvidence", timeOut = 30_000)
	public void keepsReallowedEvidence(String given, String toDenied, boolean throughLink) throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path source = fixture.root.toRealPath().resolve("evidence");
			Path held = source.resolve("held");
			ParentPolicy policy = new ParentPolicy(true, List.of(fixture.root.toRealPath()), List.of(), List.of(held),
				List.of(held.resolve("shown.txt"), held.resolve("named.txt")), HostAccess.ALL, false, List.of());
			Path named = held.resolve("named.txt");
			List<String> expected = new ArrayList<>(List.of(toDenied + "shown.txt"));
			if (throughLink)
			{
				Path elsewhere = Files.createDirectory(fixture.root.toRealPath().resolve("elsewhere"));
				Path link = Files.createSymbolicLink(elsewhere.resolve("link"), Files.createDirectories(held));
				named = link.resolve("../held/named.txt");
				// Windows removes ".." before it follows the link, so there the request names the file beside the link and
				// keeps the one in the evidence
				Files.writeString(Files.createDirectory(elsewhere.resolve("held")).resolve("named.txt"), "beside");
				if (!Files.isSameFile(link.resolve(".."), source))
					expected.addFirst(toDenied + "named.txt");
			}
			fixture.writeEvidenceRequest("first", source.resolve(given),
				List.of(toDenied + "shown.txt", toDenied + "secret.txt", toDenied + "named.txt"), List.of(named));
			AtomicReference<List<String>> copied = new AtomicReference<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, null, policy, (_, options, _) ->
				{
					Path copy = Path.of(option(options, "--read-only-evidence"));
					try (Stream<Path> files = Files.walk(copy))
					{
						copied.set(files.filter(Files::isRegularFile).
							map(file -> copy.relativize(file).toString().replace('\\', '/')).
							sorted().
							toList());
					}
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 0);
					child.set(process);
					return process;
				}))
			{
				broker.scan();
				JsonNode response = fixture.await("first");
				requireThat(copied.get(), "copied").withContext(response, "response").isEqualTo(expected);
			}
		}
	}

	/**
	 * Verifies that a link beside the CAT plugin in the results folder, which the requesting session's commands write,
	 * reaches the runner of a requested session only as a denial: passed as a folder that the broker chose, it would
	 * lead the runner to open what it leads to, or to refuse the launch. The broker denies the entries beside the plugin
	 * one by one for a Codex session whose environment has no bubblewrap.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void passesLinkBesidePluginAsDenial() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path plugin = Files.createDirectories(fixture.options.resultsFolder().resolve("cat-plugin")).toRealPath();
			Path elsewhere = Files.createDirectories(fixture.root.resolve("elsewhere")).toRealPath();
			Path link = Files.createSymbolicLink(plugin.resolveSibling("link"), elsewhere);
			Path programs = Files.createDirectories(fixture.root.resolve("programs"));
			List<String> arguments = new CopyOnWriteArrayList<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, plugin, Map.of("PATH", programs.toString()), (_, options, _) ->
				{
					arguments.addAll(options);
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 0);
					child.set(process);
					return process;
				}))
			{
				fixture.writeRequest("codex-request", fixture.document().put("harness", "codex"));
				broker.scan();
				fixture.await("codex-request");
			}

			requireThat(optionValues(arguments, RunnerArguments.CAT_DENY_READ_OPTION), "catDenied").
				withContext(arguments, "arguments").contains(link);
			requireThat(optionValues(arguments, RunnerArguments.CAT_FOLDER_DENY_READ_OPTION), "brokerFolders").
				withContext(arguments, "arguments").doesNotContain(link);
		}
	}

	/**
	 * Verifies that the broker serves a link to a file of the CAT plugin that the requesting session's commands run,
	 * although the plugin lies in the results folder, which the requested session is otherwise denied.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void servesLinksIntoCatPlugin() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path plugin = Files.createDirectories(fixture.options.resultsFolder().resolve("cat-plugin")).toRealPath();
			Path target = Files.writeString(plugin.resolve("notes.md"), "notes");
			ParentPolicy owner = new ChildPolicy(List.of(fixture.root.resolve("work")), List.of(), List.of(), List.of(),
				Set.of(), false).asParentPolicy();
			List<Path> targets = new CopyOnWriteArrayList<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			JsonNode response;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, plugin, owner, (_, options, _) ->
				{
					Path link = Path.of(options.get(options.indexOf("--project") + 1)).resolve("docs/notes");
					targets.add(Files.readSymbolicLink(link));
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 0);
					child.set(process);
					return process;
				}))
			{
				fixture.writeRequest("outside", fixture.document(),
					Map.of("project/docs/notes", ArchiveLinkTarget.text(target)));
				broker.scan();
				response = fixture.await("outside");
			}
			// A refused request starts no session, so only the response says why no link was read
			requireThat(targets, "targets").withContext(response, "response").isEqualTo(List.of(target));
		}
	}

	/**
	 * Verifies that the broker refuses, and starts no session for, a request that names a plugin whose original files
	 * lie in a folder that the requesting session's launch denies it reading.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void refusesPluginInDeniedFolder() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path plugin = Files.createDirectories(fixture.denied.resolve("plugin")).toRealPath();
			Files.writeString(plugin.resolve("plugin.txt"), "plugin bytes");
			ParentPolicy owner = new ChildPolicy(List.of(fixture.root.resolve("work")), List.of(), List.of(), List.of(),
				Set.of(), false).asParentPolicy();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, null, owner, (_, _, _) ->
				{
					throw new AssertionError("A plugin that the launch denies cannot start a session");
				}))
			{
				ObjectNode request = fixture.document();
				request.putArray("plugins").add("plugins/0");
				request.putArray("plugin_originals").add(plugin.toString());
				fixture.writeRequest("own", request);
				broker.scan();
				JsonNode response = fixture.await("own");
				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").
					contains("denies it reading " + fixture.denied.toRealPath());
			}
		}
	}

	/**
	 * Supplies whether the runner that serves a nested session's requests states the policy of its commands.
	 *
	 * @return whether the policy is stated
	 */
	@DataProvider
	public Object[][] statedPolicyChoices()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that the broker refuses, and starts no session for, a nested session's request that names a trial plugin
	 * whose original files the requesting session's sandbox lets its commands write, and one that a runner with no
	 * stated policy serves, because nothing shows that the session's commands cannot change the plugin's hooks.
	 *
	 * @param statesPolicy {@code true} if the runner states the policy of its commands
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "statedPolicyChoices", timeOut = 30_000)
	public void refusesPluginOfNestedSession(boolean statesPolicy) throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path plugin = Files.createDirectories(fixture.root.resolve("own-plugin")).toRealPath();
			Files.writeString(plugin.resolve("plugin.txt"), "plugin bytes");
			ParentPolicy owner = null;
			if (statesPolicy)
				owner = new ChildPolicy(List.of(plugin), List.of(), List.of(), List.of(), Set.of(), false).asParentPolicy();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, null, owner, (_, _, _) ->
				{
					throw new AssertionError("A plugin that the session may change cannot start a session");
				}))
			{
				ObjectNode request = fixture.document();
				request.putArray("plugins").add("plugins/0");
				request.putArray("plugin_originals").add(plugin.toString());
				fixture.writeRequest("own", request);
				broker.scan();
				JsonNode response = fixture.await("own");
				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				String reason = response.path("reason").asString();
				if (statesPolicy)
					requireThat(reason, "reason").contains("CAT does not run the plugin " + plugin);
				else
					requireThat(reason, "reason").contains("cannot be checked").contains("states no policy");
			}
		}
	}

	/**
	 * Supplies fields that only a session-level request may set, each with a value of the type that it takes there.
	 *
	 * @return the field name and its JSON value
	 */
	@DataProvider
	public Object[][] sessionOnlyFields()
	{
		return new Object[][]{{"agent", "\"agent-a\""}, {"turns", "\"turns\""}, {"capacity", "\"held\""}};
	}

	/**
	 * Verifies that the runner refuses a request made inside its nested session that sets a field that only a
	 * session-level request may set, naming the field, and starts no session for it.
	 *
	 * @param field the session-only field
	 * @param value its JSON value
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "sessionOnlyFields")
	public void refusesSessionOnlyField(String field, String value) throws IOException
	{
		try (Fixture fixture = new Fixture();
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
				(_, _, _) ->
			{
				throw new AssertionError("A request with a session-only field cannot start a session");
			}))
		{
			ObjectNode request = fixture.document();
			request.set(field, fixture.json.readTree(value));
			fixture.writeRequest("session-only", request);
			broker.scan();
			JsonNode response = fixture.await("session-only");
			requireThat(response.path("status").asString(), "status").isEqualTo("refused");
			requireThat(response.path("reason").asString(), "reason").contains(field);
		}
	}

	/**
	 * Returns request manifests that lack a model, an effort or both, each with the start of the refusal.
	 *
	 * @return the fields to remove and the refusal's expected start
	 */
	@DataProvider
	public Object[][] incompleteProfiles()
	{
		return new Object[][]{{List.of("model"), "Missing --model."}, {List.of("effort"), "Missing --effort."},
			{List.of("model", "effort"), "Missing --model and --effort."}};
	}

	/**
	 * Verifies that the runner refuses a session request without a model or an effort, with a reason that names the
	 * missing option and where to list the supported values, and starts no session for it.
	 *
	 * @param missing  the manifest fields to remove
	 * @param expected the start of the refusal's reason
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(dataProvider = "incompleteProfiles")
	public void refusesRequestWithoutProfile(List<String> missing, String expected) throws IOException
	{
		// Requirement: R-I9
		try (Fixture fixture = new Fixture();
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
				(_, _, _) ->
			{
				throw new AssertionError("A request without a profile cannot start a session");
			}))
		{
			ObjectNode request = fixture.document();
			request.remove(missing);
			fixture.writeRequest("unprofiled", request);
			broker.scan();
			JsonNode response = fixture.await("unprofiled");
			requireThat(response.path("status").asString(), "status").isEqualTo("refused");
			requireThat(response.path("reason").asString(), "reason").startsWith(expected).
				contains("`claude --help`");
		}
	}

	/**
	 * Returns the bounds that a broker applies to a hostile input.
	 *
	 * @param kind the invalid input category
	 * @return 10 entries for {@code too_many}, 1,000 content bytes for {@code total_size}, 100,000 archive bytes for
	 *   {@code oversized}, and the bounds of every request otherwise
	 */
	private static RequestLimits limits(String kind)
	{
		RequestLimits limits = RequestLimits.IN_NESTED_SESSION;
		return switch (kind)
		{
			case "too_many" -> new RequestLimits(10, limits.entryBytes(), limits.totalBytes(), limits.archiveBytes());
			case "total_size" -> new RequestLimits(limits.entries(), limits.entryBytes(), 1000, limits.archiveBytes());
			case "oversized" -> new RequestLimits(limits.entries(), limits.entryBytes(), limits.totalBytes(), 100_000);
			default -> limits;
		};
	}

	/**
	 * Verifies closing a broker terminates its child and answers undiscovered requests as stopped.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 * @throws InterruptedException if the child-start observation is interrupted
	 */
	@Test(timeOut = 30_000)
	public void stopsChildrenAndPending() throws IOException, InterruptedException
	{
		// Requirement: R-I9
		try (Fixture fixture = new Fixture())
		{
			CountDownLatch started = new CountDownLatch(1);
			FakeHarnessCli process = new FakeHarnessCli(_ ->
					{
					});
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					started.countDown();
					return process;
				}))
			{
				fixture.request("running");
				broker.scan();
				requireThat(started.await(10, TimeUnit.SECONDS), "started").isTrue();
				fixture.request("pending");
			}
			requireThat(process.isAlive(), "childAlive").isFalse();
			requireThat(fixture.await("running").path("status").asString(), "running").isEqualTo("stopped");
			requireThat(fixture.await("pending").path("status").asString(), "pending").isEqualTo("stopped");
		}
	}

	/**
	 * Verifies discovery shutdown failures still terminate children.
	 *
	 * @throws IOException if fixture I/O fails
	 * @throws InterruptedException if child observation is interrupted
	 */
	@Test(timeOut = 30_000)
	public void stopsDespiteMonitorFailure() throws IOException, InterruptedException
	{
		// Requirement: R-I9
		try (Fixture fixture = new Fixture(); FakeHarnessCli child = new FakeHarnessCli(_ ->
		{
		}))
		{
			CountDownLatch started = new CountDownLatch(1);
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					started.countDown();
					return child;
				}))
			{
				broker.start(_ -> () ->
				{
					throw new IOException("Monitor failed");
				});
				fixture.request("running");
				broker.scan();
				requireThat(started.await(10, TimeUnit.SECONDS), "started").isTrue();
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").isEqualTo("Monitor failed");
			}
			requireThat(child.isAlive(), "childAlive").isFalse();
			requireThat(fixture.await("running").path("status").asString(), "status").isEqualTo("stopped");
		}
	}

	/**
	 * Verifies a request that arrives after the broker stopped admitting sessions is answered as stopped, without
	 * starting a session, and that a request that arrives after admissions resume is served.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the child-start observation is interrupted
	 */
	@Test(timeOut = 30_000)
	public void answersRequestAfterAdmissionsStop() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		try (Fixture fixture = new Fixture("--session-requests", "2");
			FakeHarnessCli child = new FakeHarnessCli(_ ->
			{
			}))
		{
			CountDownLatch started = new CountDownLatch(1);
			AtomicInteger starts = new AtomicInteger();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					starts.incrementAndGet();
					started.countDown();
					return child;
				}))
			{
				broker.stopAdmissions();
				fixture.request("late");
				broker.scan();
				requireThat(fixture.await("late").path("status").asString(), "lateStatus").isEqualTo("stopped");
				requireThat(starts.get(), "startsWhileStopped").isEqualTo(0);

				broker.resumeAdmissions();
				fixture.request("next");
				broker.scan();
				requireThat(started.await(10, TimeUnit.SECONDS), "started").isTrue();
				requireThat(starts.get(), "startsAfterResume").isEqualTo(1);
			}
		}
	}

	/**
	 * Verifies that the stop of the sessions that were admitted before an earlier stop of admissions, which runs after
	 * admissions resumed, leaves a session that was admitted after they resumed, and that the broker tells its
	 * listener of each admission.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void staleStopSparesLaterAdmission() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		try (Fixture fixture = new Fixture("--session-requests", "2");
			FakeHarnessCli earlier = new FakeHarnessCli(_ ->
			{
			});
			FakeHarnessCli later = new FakeHarnessCli(_ ->
			{
			}))
		{
			Semaphore started = new Semaphore(0);
			AtomicInteger admissions = new AtomicInteger();
			Iterator<FakeHarnessCli> children = List.of(earlier, later).iterator();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					started.release();
					return children.next();
				}))
			{
				broker.onAdmission(admissions::incrementAndGet);
				fixture.request("first");
				broker.scan();
				requireThat(started.tryAcquire(10, TimeUnit.SECONDS), "firstStarted").isTrue();
				long round = broker.stopAdmissions();
				broker.resumeAdmissions();
				fixture.request("second");
				broker.scan();
				requireThat(started.tryAcquire(10, TimeUnit.SECONDS), "secondStarted").isTrue();

				List<String> stopped = new CopyOnWriteArrayList<>();
				broker.stopChildren(round, stopped::add);

				requireThat(earlier.isAlive(), "earlierAlive").isFalse();
				requireThat(later.isAlive(), "laterAlive").isTrue();
				requireThat(stopped, "stopped").size().isEqualTo(1);
				requireThat(admissions.get(), "admissions").isEqualTo(2);
			}
		}
	}

	/**
	 * Verifies that a stop of a round of admissions that ends while the runner of a session that the round admitted is
	 * starting stops that runner once it has started and tells the stop's listener of it once, as for a runner that had
	 * already started.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void reportsStopDuringRunnerStart() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		try (Fixture fixture = new Fixture();
			FakeHarnessCli child = new FakeHarnessCli(_ ->
			{
			}))
		{
			AtomicReference<SessionRequestBroker> owner = new AtomicReference<>();
			AtomicReference<IOException> stopFailure = new AtomicReference<>();
			AtomicBoolean stopEndedBeforeStartEnded = new AtomicBoolean();
			CountDownLatch told = new CountDownLatch(1);
			List<String> stopped = new CopyOnWriteArrayList<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					// The requesting turn is interrupted while the runner starts. The start ends only once the stop has
					// ended, which shows that the stop does not wait for the start.
					long round = owner.get().stopAdmissions();
					Thread stop = Thread.ofPlatform().daemon().start(() ->
					{
						try
						{
							owner.get().stopChildren(round, requestId ->
							{
								stopped.add(requestId);
								told.countDown();
							});
						}
						catch (IOException e)
						{
							stopFailure.set(e);
						}
					});
					try
					{
						stop.join(Duration.ofSeconds(10));
					}
					catch (InterruptedException e)
					{
						Thread.currentThread().interrupt();
						throw new IOException("Interrupted while the stop ran", e);
					}
					stopEndedBeforeStartEnded.set(!stop.isAlive());
					return child;
				}))
			{
				owner.set(broker);
				fixture.request("running");
				broker.scan();
				requireThat(told.await(20, TimeUnit.SECONDS), "told").isTrue();
			}
			requireThat(stopEndedBeforeStartEnded.get(), "stopEndedBeforeStartEnded").isTrue();
			requireThat(stopFailure.get(), "stopFailure").isNull();
			requireThat(stopped, "stopped").isEqualTo(List.of("running"));
			requireThat(child.isAlive(), "childAlive").isFalse();
		}
	}

	/**
	 * Verifies that a stop of all requested sessions returns while the runner of a session is still starting, and that
	 * the stop's listener is told of the session once the start returns.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void stopDoesNotWaitForRunnerToStart() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		try (Fixture fixture = new Fixture();
			FakeHarnessCli child = new FakeHarnessCli(_ ->
			{
			}))
		{
			CountDownLatch starting = new CountDownLatch(1);
			CountDownLatch release = new CountDownLatch(1);
			CountDownLatch told = new CountDownLatch(1);
			AtomicReference<IOException> stopFailure = new AtomicReference<>();
			List<String> stopped = new CopyOnWriteArrayList<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					starting.countDown();
					try
					{
						if (!release.await(20, TimeUnit.SECONDS))
							throw new IOException("The test did not release the launch");
					}
					catch (InterruptedException e)
					{
						Thread.currentThread().interrupt();
						throw new IOException("Interrupted while the start was blocked", e);
					}
					return child;
				}))
			{
				try
				{
					fixture.request("running");
					broker.scan();
					requireThat(starting.await(10, TimeUnit.SECONDS), "starting").isTrue();

					Thread stop = Thread.ofPlatform().daemon().start(() ->
					{
						try
						{
							broker.stopChildren(requestId ->
							{
								stopped.add(requestId);
								told.countDown();
							});
						}
						catch (IOException e)
						{
							stopFailure.set(e);
						}
					});
					stop.join(Duration.ofSeconds(10));

					requireThat(stop.isAlive(), "stopRunning").isFalse();
					requireThat(stopFailure.get(), "stopFailure").isNull();
					requireThat(stopped, "stoppedBeforeStartReturned").isEmpty();
				}
				finally
				{
					release.countDown();
				}
				requireThat(told.await(20, TimeUnit.SECONDS), "told").isTrue();
			}
			requireThat(stopped, "stopped").isEqualTo(List.of("running"));
			requireThat(child.isAlive(), "childAlive").isFalse();
		}
	}

	/**
	 * Verifies that a start that fails after a stop was recorded for it tells the stop's listener of nothing, because
	 * no runner exists to stop, and that a later stop finds nothing of that request to wait for or report.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void failedStartIsNotReportedAsStopped() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		try (Fixture fixture = new Fixture())
		{
			CountDownLatch starting = new CountDownLatch(1);
			CountDownLatch release = new CountDownLatch(1);
			CountDownLatch failed = new CountDownLatch(1);
			AtomicReference<IOException> stopFailure = new AtomicReference<>();
			List<String> stopped = new CopyOnWriteArrayList<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					starting.countDown();
					try
					{
						if (!release.await(20, TimeUnit.SECONDS))
							throw new IOException("The test did not release the launch");
					}
					catch (InterruptedException e)
					{
						Thread.currentThread().interrupt();
						throw new IOException("Interrupted while the start was blocked", e);
					}
					failed.countDown();
					throw new IOException("The runner cannot start");
				}))
			{
				try
				{
					fixture.request("running");
					broker.scan();
					requireThat(starting.await(10, TimeUnit.SECONDS), "starting").isTrue();
					stopRequested(broker, stopped, stopFailure);
					requireThat(stopped, "stoppedBeforeStartFailed").isEmpty();
				}
				finally
				{
					release.countDown();
				}
				requireThat(failed.await(10, TimeUnit.SECONDS), "failed").isTrue();
				stopRequested(broker, stopped, stopFailure);
			}
			requireThat(stopFailure.get(), "stopFailure").isNull();
			requireThat(stopped, "stopped").isEmpty();
			requireThat(fixture.await("running").path("status").asString(), "status").isEqualTo("stopped");
		}
	}

	/**
	 * Stops all requested sessions of a broker on another thread, and requires that the stop ends.
	 *
	 * @param broker      the broker whose requested sessions to stop
	 * @param stopped     collects the identifier of each request that the stop reports
	 * @param stopFailure receives the failure of the stop, if any
	 * @throws InterruptedException if the test is interrupted while it waits for the stop
	 */
	private static void stopRequested(SessionRequestBroker broker, List<String> stopped,
		AtomicReference<IOException> stopFailure) throws InterruptedException
	{
		Thread stop = Thread.ofPlatform().daemon().start(() ->
		{
			try
			{
				broker.stopChildren(stopped::add);
			}
			catch (IOException e)
			{
				stopFailure.set(e);
			}
		});
		stop.join(Duration.ofSeconds(10));
		requireThat(stop.isAlive(), "stopRunning").isFalse();
	}

	/**
	 * Verifies that stopping admissions does not wait for the broker's monitor, which discovery and the stop of children
	 * hold while they work, so that a slow stop of sessions cannot delay it.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted while it waits
	 */
	@Test(timeOut = 30_000)
	public void stopsAdmissionsWhileMonitorIsHeld() throws IOException, InterruptedException
	{
		// Requirement: R-E26
		try (Fixture fixture = new Fixture();
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new IOException("No requested session may start");
				}))
		{
			CountDownLatch stopped = new CountDownLatch(1);
			synchronized (broker)
			{
				Thread.ofPlatform().daemon().start(() ->
				{
					broker.stopAdmissions();
					stopped.countDown();
				});
				requireThat(stopped.await(5, TimeUnit.SECONDS), "stoppedWhileMonitorHeld").isTrue();
			}
		}
	}

	/**
	 * Supplies the parent bridge's terminal and interruption paths.
	 *
	 * @return the bridge lifecycle paths
	 */
	@DataProvider
	public Object[][] lifecycles()
	{
		return new Object[][]{{"complete"}, {"failure"}, {"interrupt"}};
	}

	/**
	 * Verifies the bridge owns request discovery and stops children on completion, failure, and turn interruption.
	 *
	 * @param mode the parent bridge lifecycle
	 * @throws IOException if fixture or bridge I/O fails
	 */
	@Test(dataProvider = "lifecycles", timeOut = 30_000)
	public void bridgeStopsRequestedSessions(String mode) throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		// Requirement: R-I9
		try (Fixture fixture = new Fixture();
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope();
			FakeHarnessCli child = new FakeHarnessCli(_ ->
			{
			}))
		{
			CountDownLatch started = new CountDownLatch(1);
			// The parent's session requests a child and waits until the broker starts it, then ends its turn the way
			// the mode says
			Turn parentTurn = switch (mode)
			{
				case "interrupt" -> Turn.blocksUntilInterrupted();
				case "failure" -> Turn.rejected();
				default -> Turn.replies("done");
			};
			ScriptedProcess parent = new ScriptedProcess(List.of(parentTurn.withCheckpoint(_ ->
			{
				fixture.request("child");
				scope.tickerEvery(Duration.ofMillis(100)).tick();
				awaitStarted(started);
			})), new ArrayList<>());
			String turn = "{\"type\":\"turn\",\"prompt\":\"test\"}\n";
			String rest = "{\"type\":\"complete\"}\n";
			if (mode.equals("interrupt"))
				rest = "{\"type\":\"interrupt\"}\n" + rest;
			try (parent; Reader input = new StringReader(turn + rest)
			{
	private boolean submitted;

				@Override
				public int read(char[] target, int offset, int length) throws IOException
				{
					if (submitted)
					{
						awaitStarted(started);
						return super.read(target, offset, length);
					}
					submitted = true;
					return super.read(target, offset, Math.min(length, turn.length()));
				}
			})
			{
				boolean failed = false;
				try
				{
					HarnessRunnerBridge.serve(() -> new LiveNestedSession(fixture.nestedSession, parent, scope),
						new NestedSessionManager(fileLocks, fixture.root.resolve("results"),
							Clock.systemUTC(), Yielding.fileReplacer()),
						fixture.options, fixture.json, Yielding.fileReplacer(), input, new StringWriter(), (_, _, _) ->
						{
							started.countDown();
							return child;
						});
				}
				catch (IOException failure)
				{
					requireThat(failure.getMessage(), "failure").isEqualTo("The harness rejected the turn");
					failed = true;
				}
				requireThat(failed, "failed").isEqualTo(mode.equals("failure"));
			}
			requireThat(child.isAlive(), "childAlive").isFalse();
			requireThat(fixture.await("child").path("status").asString(), "status").isEqualTo("stopped");
		}
	}

	/**
	 * Verifies that a runner launch made inside a session whose nested session may request no session reaches the
	 * session's runner, which refuses it without starting a requested session, so that the launch exits with status 2 and
	 * a reason that names the caller's options that would allow the session, instead of starting a harness inside the
	 * session.
	 *
	 * @throws IOException if fixture or bridge I/O fails
	 */
	@Test(timeOut = 30_000)
	public void refusesLaunchWithoutRequests() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		// Requirement: R-I9, R-I11
		try (Fixture fixture = new Fixture(new String[0]);
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			SessionRequestAccess.allowing(fixture.nestedSession, fixture.root, 0, Platform.current(),
				SessionRequestAccess.Shell.POSIX);
			List<String> started = new CopyOnWriteArrayList<>();
			AtomicReference<Integer> status = new AtomicReference<>();
			StringWriter errors = new StringWriter();
			AtomicInteger checks = new AtomicInteger();
			// The session's command runs the claude-runner launcher, which forwards its launch while the session's
			// runner checks for requests on each heartbeat
			ScriptedProcess parent = new ScriptedProcess(List.of(Turn.replies("done").withCheckpoint(_ ->
			{
				status.set(SessionRequestForwarder.forward("claude", new String[]{"--project",
					fixture.project.toString(), "--model", "haiku", "--effort", "low"},
					new StringReader("{\"type\":\"turn\",\"prompt\":\"nested\"}\n{\"type\":\"complete\"}\n"),
					fixture.requests, () ->
					{
						if (checks.incrementAndGet() > 100)
							throw new IOException("The runner did not answer the forwarded launch");
						scope.tickerEvery(Duration.ofMillis(100)).tick();
					}, OutputStream.nullOutputStream(), new PrintWriter(errors, true)));
			})), new ArrayList<>());
			try (parent; Reader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"test\"}\n" +
				"{\"type\":\"complete\"}\n"))
			{
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(fixture.nestedSession, parent, scope),
					new NestedSessionManager(fileLocks, fixture.root.resolve("results"), Clock.systemUTC(),
						Yielding.fileReplacer()),
					fixture.options, fixture.json, Yielding.fileReplacer(), input, new StringWriter(),
					(harness, _, _) ->
					{
						started.add(harness);
						throw new IOException("No requested session may start");
					});
			}
			requireThat(status.get(), "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("refused: this nested session allows no further sessions").
				contains("--session-requests").contains("--request-depth").doesNotContain("--no-daemon");
			requireThat(started, "started").isEmpty();
		}
	}

	/**
	 * Verifies that the runner of a session looks for the session's launches ten times a second instead of once a
	 * second with the bridge's heartbeat, so that a launch made inside the session is answered within two of those
	 * looks.
	 *
	 * @throws IOException if fixture or bridge I/O fails
	 */
	@Test(timeOut = 30_000)
	public void answersLaunchWithinTwoScans() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		// Requirement: R-I207
		try (Fixture fixture = new Fixture(new String[0]);
			TestHarnessRunnerScope scope = new TestHarnessRunnerScope())
		{
			SessionRequestAccess.allowing(fixture.nestedSession, fixture.root, 0, Platform.current(),
				SessionRequestAccess.Shell.POSIX);
			AtomicReference<Integer> status = new AtomicReference<>();
			AtomicInteger scans = new AtomicInteger();
			// The session's command forwards its launch, and each time it waits for the answer, the runner's
			// tenth-of-a-second ticker runs once
			ScriptedProcess parent = new ScriptedProcess(List.of(Turn.replies("done").withCheckpoint(_ ->
			{
				status.set(SessionRequestForwarder.forward("claude", new String[]{"--project",
					fixture.project.toString(), "--model", "haiku", "--effort", "low"},
					new StringReader("{\"type\":\"turn\",\"prompt\":\"nested\"}\n{\"type\":\"complete\"}\n"),
					fixture.requests, () ->
					{
						if (scans.incrementAndGet() > 2)
							throw new IOException("The runner did not answer the forwarded launch within two scans");
						scope.tickerEvery(Duration.ofMillis(100)).tick();
					}, OutputStream.nullOutputStream(), new PrintWriter(new StringWriter(), true)));
			})), new ArrayList<>());
			try (parent; Reader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"test\"}\n" +
				"{\"type\":\"complete\"}\n"))
			{
				HarnessRunnerBridge.serve(() -> new LiveNestedSession(fixture.nestedSession, parent, scope),
					new NestedSessionManager(fileLocks, fixture.root.resolve("results"), Clock.systemUTC(),
						Yielding.fileReplacer()),
					fixture.options, fixture.json, Yielding.fileReplacer(), input, new StringWriter(),
					(_, _, _) ->
					{
						throw new IOException("No requested session may start");
					});
			}
			requireThat(status.get(), "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
		}
	}

	/**
	 * Verifies that a session inside a nested session holds a conversation with the session that it requests through
	 * the nested session's runner: each turn is sent once the previous turn has ended, an interrupt stops the turn in
	 * progress, a line that is no message is refused without reaching the requested session, and {@code end} completes
	 * the session.
	 *
	 * @throws IOException if fixture, broker or launch I/O fails
	 */
	@Test(timeOut = 30_000)
	public void conversationThroughBroker() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture())
		{
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			AtomicReference<List<String>> runnerOptions = new AtomicReference<>();
			Path folder = fixture.root.resolve("conversation");
			// The asking session sends a malformed line with its first turn, its second turn and an interrupt once
			// the first turn has ended, its third turn once the second has ended, and ends the conversation after
			// the third
			List<Message> messages = List.of(new Message(0, "{\"turn\": \"first\"}"), new Message(0, "oops"),
				new Message(1, "{\"turn\": \"second\"}"), new Message(1, "{\"interrupt\": true}"),
				new Message(2, "{\"turn\": \"third\"}"), new Message(3, "{\"end\": true}"));
			AtomicInteger sent = new AtomicInteger();
			AtomicInteger checks = new AtomicInteger();
			int status;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					runnerOptions.set(options);
					FakeHarnessCli process = conversingRunner(fixture, fileLocks, options, child);
					child.set(process);
					return process;
				}))
			{
				status = SessionRequestForwarder.forward("claude", new String[]{"--project", fixture.project.toString(),
						"--model", "haiku", "--effort", "low", "--conversation", folder.toString()}, new StringReader(""),
					fixture.requests, () ->
					{
						if (checks.incrementAndGet() > 1_000_000)
							throw new IOException("The conversation did not end");
						ask(folder, messages, sent);
						broker.scan();
						Thread.yield();
					}, OutputStream.nullOutputStream(), new PrintWriter(new StringWriter(), true));
			}
			requireThat(status, "status").isEqualTo(0);
			// The requested session's runner keeps the conversation open after a turn fails
			requireThat(runnerOptions.get(), "runnerOptions").contains("--continue-after-failed-turn");
			requireThat(fromChild(fixture.json, folder), "fromChild").isEqualTo(List.of("refused oops",
				"turn_completed reply 1", "{\"turn_end\":1,\"status\":\"completed\"}", "interrupted",
				"turn_completed reply 2", "{\"turn_end\":2,\"status\":\"interrupted\"}", "turn_completed reply 3",
				"{\"turn_end\":3,\"status\":\"completed\"}", "completed", "{\"ended\":\"completed\"}"));
			requireThat(child.get().requests(), "records").isEqualTo(List.of("{\"type\":\"turn\",\"prompt\":\"first\"}",
				"{\"type\":\"turn\",\"prompt\":\"second\"}", "{\"type\":\"interrupt\"}",
				"{\"type\":\"turn\",\"prompt\":\"third\"}", "{\"type\":\"complete\"}"));
			try (Stream<Path> left = Files.list(fixture.requests))
			{
				requireThat(left.map(file -> file.getFileName().toString()).filter(name -> !name.endsWith(".tar")).
					toList(), "leftInRequests").isEmpty();
			}
		}
	}

	/**
	 * Verifies that {@code request-session --conversation} holds a conversation with the session that it requests and
	 * prints the response's path once the conversation ends.
	 *
	 * @throws IOException if fixture, broker or request I/O fails
	 */
	@Test(timeOut = 30_000)
	public void requestSessionConverses() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture())
		{
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			Path folder = fixture.root.resolve("conversation");
			List<Message> messages = List.of(new Message(0, "{\"turn\": \"first\"}"),
				new Message(1, "{\"turn\": \"third\"}"), new Message(2, "{\"end\": true}"));
			AtomicInteger sent = new AtomicInteger();
			AtomicInteger checks = new AtomicInteger();
			StringWriter printed = new StringWriter();
			int status;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					FakeHarnessCli process = conversingRunner(fixture, fileLocks, options, child);
					child.set(process);
					return process;
				}))
			{
				status = SessionRequestCli.execute(new String[]{"--harness", "claude", "--project",
					fixture.project.toString(), "--model", "haiku", "--effort", "low", "--conversation",
					folder.toString()}, fixture.requests, Clock.systemUTC(), () ->
				{
					if (checks.incrementAndGet() > 1_000_000)
						throw new IOException("The conversation did not end");
					ask(folder, messages, sent);
					broker.scan();
					Thread.yield();
				}, new PrintWriter(printed, true));
			}
			requireThat(status, "status").isEqualTo(0);
			requireThat(fromChild(fixture.json, folder), "fromChild").isEqualTo(List.of("turn_completed reply 1",
				"{\"turn_end\":1,\"status\":\"completed\"}", "turn_completed reply 2",
				"{\"turn_end\":2,\"status\":\"completed\"}", "completed", "{\"ended\":\"completed\"}"));
			Path response = Path.of(printed.toString().strip());
			requireThat(fixture.json.readTree(response.toFile()).path("status").asString(), "response").
				isEqualTo("completed");
		}
	}

	/**
	 * Verifies that the nested session's runner stops a requested session that converses with a launcher once the
	 * launcher ends, however it ends, and answers the request as stopped, and that the launcher's last line in the
	 * conversation says that the request failed for it.
	 *
	 * @throws IOException if fixture, broker or launch I/O fails
	 */
	@Test(timeOut = 30_000)
	public void conversationStopsWithLauncher() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture())
		{
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			Path folder = Files.createDirectory(fixture.root.resolve("conversation"));
			Files.writeString(folder.resolve("to-child.jsonl"), "{\"turn\": \"hold\"}\n");
			AtomicInteger checks = new AtomicInteger();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					FakeHarnessCli process = conversingRunner(fixture, fileLocks, options, child);
					child.set(process);
					return process;
				}))
			{
				String[] launch = {"--project", fixture.project.toString(), "--model", "haiku", "--effort", "low",
					"--conversation", folder.toString()};
				// The launcher's own session stops it while the requested session's turn runs
				IOException stopped = expectThrows(IOException.class, () -> SessionRequestForwarder.forward("claude",
					launch, new StringReader(""), fixture.requests, () ->
					{
						if (checks.incrementAndGet() > 1_000_000)
							throw new IOException("The requested session never received its turn");
						broker.scan();
						FakeHarnessCli process = child.get();
						if (process != null && !process.requests().isEmpty())
							throw new IOException("The launcher was stopped");
						Thread.yield();
					}, OutputStream.nullOutputStream(), new PrintWriter(new StringWriter(), true)));
				requireThat(stopped.getMessage(), "stopped").isEqualTo("The launcher was stopped");
				broker.scan();
				requireThat(child.get().isAlive(), "childAlive").isFalse();
				String id;
				try (Stream<Path> answered = Files.list(fixture.responses))
				{
					id = answered.filter(Files::isDirectory).map(file -> file.getFileName().toString()).findFirst().
						orElseThrow();
				}
				JsonNode response = fixture.await(id);
				requireThat(response.path("status").asString(), "status").isEqualTo("stopped");
				requireThat(response.path("reason").asString(), "reason").
					contains("The launcher that requested the session ended.").
					contains("stops when the launcher's process ends").
					contains("keeps running until the session ends").contains("background command");
				requireThat(child.get().requests(), "records").
					isEqualTo(List.of("{\"type\":\"turn\",\"prompt\":\"hold\"}"));
				// The launcher could not follow the request to its response
				requireThat(fromChild(fixture.json, folder), "fromChild").
					isEqualTo(List.of("{\"ended\":\"failed\"}"));
			}
		}
	}

	/**
	 * Verifies that the nested session's runner stops a requested session whose records a launcher sent all at once with
	 * {@code --input} once the launcher ends before the session does, and answers the request as stopped.
	 *
	 * @throws IOException if fixture, broker or launch I/O fails
	 */
	@Test(timeOut = 30_000)
	public void packedLaunchStopsWithLauncher() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			Path records = Files.writeString(fixture.root.resolve("records.jsonl"),
				"{\"type\":\"turn\",\"prompt\":\"hold\"}\n{\"type\":\"complete\"}\n");
			AtomicInteger checks = new AtomicInteger();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					// The requested session works on its turn until it is stopped
					FakeHarnessCli process = new FakeHarnessCli(_ ->
					{
					});
					child.set(process);
					return process;
				}))
			{
				String[] launch = {"--project", fixture.project.toString(), "--model", "haiku", "--effort", "low",
					"--input", records.toString()};
				// The launcher's own session stops it while the requested session's turn runs
				IOException stopped = expectThrows(IOException.class, () -> SessionRequestForwarder.forward("claude",
					launch, new StringReader(""), fixture.requests, () ->
					{
						if (checks.incrementAndGet() > 1_000_000)
							throw new IOException("The requested session never received its records");
						broker.scan();
						FakeHarnessCli process = child.get();
						if (process != null && process.requests().size() == 2)
							throw new IOException("The launcher was stopped");
						Thread.yield();
					}, OutputStream.nullOutputStream(), new PrintWriter(new StringWriter(), true)));
				requireThat(stopped.getMessage(), "stopped").isEqualTo("The launcher was stopped");
				broker.scan();
				requireThat(child.get().isAlive(), "childAlive").isFalse();
				String id;
				try (Stream<Path> answered = Files.list(fixture.responses))
				{
					id = answered.filter(Files::isDirectory).map(file -> file.getFileName().toString()).findFirst().
						orElseThrow();
				}
				JsonNode response = fixture.await(id);
				requireThat(response.path("status").asString(), "status").isEqualTo("stopped");
				requireThat(response.path("reason").asString(), "reason").
					contains("The launcher that requested the session ended.").
					contains("stops when the launcher's process ends").
					contains("keeps running until the session ends").contains("background command");
			}
		}
	}

	/**
	 * Verifies that a requested session whose launcher ended after its harness reported its session keeps its slot,
	 * which no other session takes, and that a launch that resumes the harness session continues it in that slot,
	 * without a project of its own and without using any of the requesting nested session's allowance. The slot
	 * records the original request before starting either runner and is emptied once the resumed session ends. The
	 * resumed runner passes down the read restrictions fixed at launch and the current restrictions from its parent.
	 *
	 * @throws IOException if fixture, broker or launch I/O fails
	 */
	@Test(timeOut = 30_000)
	public void interruptedLaunchResumesInItsSlot() throws IOException
	{
		// Requirement: R-I12
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "1", "--request-depth", "1"))
		{
			Path originalDenial = Files.createDirectory(fixture.project.resolve("private-at-start"));
			Path catPlugin = Files.createDirectories(fixture.options.resultsFolder().resolve("cat-plugin"));
			Path held = Files.writeString(fixture.root.resolve("held.jsonl"),
				"{\"type\":\"turn\",\"prompt\":\"hold\"}\n{\"type\":\"complete\"}\n");
			Path again = Files.writeString(fixture.root.resolve("again.jsonl"),
				"{\"type\":\"turn\",\"prompt\":\"again\"}\n{\"type\":\"complete\"}\n");
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			AtomicReference<HarnessRunnerOptions> resumedOptions = new AtomicReference<>();
			AtomicReference<List<Path>> grandchildDenials = new AtomicReference<>();
			List<List<String>> starts = new CopyOnWriteArrayList<>();
			List<String> requestIds = new CopyOnWriteArrayList<>();
			List<JsonNode> bindingsAtStart = new CopyOnWriteArrayList<>();
			AtomicInteger checks = new AtomicInteger();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, catPlugin, (harness, options, response) ->
				{
					starts.add(List.copyOf(options));
					requestIds.add(response.getFileName().toString());
					Path binding = Path.of(option(options, "--results")).resolve(ORIGINAL_REQUEST_FILE);
					if (Files.exists(binding))
						bindingsAtStart.add(fixture.json.readTree(binding.toFile()));
					else
						bindingsAtStart.add(fixture.json.createObjectNode());
					if (options.contains(RunnerArguments.RESUME_SLOT_OPTION))
					{
						List<String> arguments = new ArrayList<>(List.of("--artifact", fixture.root.toString()));
						arguments.addAll(options);
						String[] effective = NestedSessionLaunch.resumedArguments(fixture.json, harness,
							arguments.toArray(String[]::new));
						HarnessRunnerOptions parsed = HarnessRunnerOptions.parse(effective, harness,
							HarnessTemporaryRoot.of(fixture.root));
						resumedOptions.set(parsed);
						grandchildDenials.set(grandchildDenials(fixture, fileLocks, harness, parsed, again));
					}
					FakeHarnessCli process = resumableRunner(fixture, fileLocks, options, child);
					child.set(process);
					return process;
				}))
			{
				String[] first = {"--project", fixture.project.toString(), "--model", "haiku", "--effort", "low",
					"--deny-read", originalDenial.toString(), "--input", held.toString()};
				expectThrows(IOException.class, () -> SessionRequestForwarder.forward("claude", first,
					new StringReader(""), fixture.requests, () ->
					{
						if (checks.incrementAndGet() > 1_000_000)
							throw new IOException("The requested session never received its records");
						broker.scan();
						FakeHarnessCli process = child.get();
						if (process != null && process.requests().size() == 2)
							throw new IOException("The launcher was stopped");
						Thread.yield();
					}, OutputStream.nullOutputStream(), new PrintWriter(new StringWriter(), true)));
				broker.scan();
				Path slot = Path.of(option(starts.getFirst(), "--results"));
				Path manifest = slot.resolve("claude").resolve(option(starts.getFirst(), "--slot-id")).
					resolve("control/session.json");
				// The slot's nested session is removed only after the stopped runner has ended
				for (int check = 0; check < 1_000_000 && child.get().isAlive(); ++check)
					Thread.yield();
				requireThat(Files.readString(manifest), "retained").contains("\"state\": \"running\"").
					contains(RESUMED_SESSION);
				String originalRequest = requestIds.getFirst();
				requireOriginalRequest(bindingsAtStart.getFirst(), originalRequest);
				Path binding = slot.resolve(ORIGINAL_REQUEST_FILE);
				requireOriginalRequest(fixture.json.readTree(binding.toFile()), originalRequest);

				Path currentDenial = Files.createDirectory(fixture.options.resultsFolder().resolve("private-added-later"));
				String[] resume = {RunnerArguments.RESUME_OPTION, RESUMED_SESSION, "--model", "haiku", "--effort",
					"low", "--input", again.toString()};
				StringWriter errors = new StringWriter();
				int status = SessionRequestForwarder.forward("claude", resume, new StringReader(""), fixture.requests,
					() ->
					{
						if (checks.incrementAndGet() > 2_000_000)
							throw new IOException("The resumed session never ended");
						broker.scan();
						Thread.yield();
					}, OutputStream.nullOutputStream(), new PrintWriter(errors, true));

				requireThat(status, "status").withContext(errors, "errors").isEqualTo(0);
				// The results folder is denied whole, with the plugin as read-only evidence, so a file that appears in it
				// later, such as the one added above, is denied too
				Path results = fixture.options.resultsFolder();
				requireThat(resumedOptions.get().deniedReads(), "effectiveDeniedReads").contains(originalDenial).
					contains(fixture.denied).contains(results).doesNotContain(catPlugin);
				requireThat(resumedOptions.get().readOnlyEvidence(), "effectiveEvidence").isEqualTo(List.of(catPlugin));
				requireThat(resumedOptions.get().deniedReads().stream().anyMatch(currentDenial::startsWith),
					"currentDenialCovered").isTrue();
				requireThat(grandchildDenials.get(), "grandchildDeniedReads").contains(originalDenial).
					contains(fixture.denied).contains(results).contains(slot);
				requireThat(grandchildDenials.get().stream().anyMatch(currentDenial::startsWith),
					"currentDenialCoveredForGrandchild").isTrue();
				requireThat(fixture.json.readTree(fixture.responses.resolve(SessionRequestAccess.LIMITS_FILE).toFile()).
					path("requests_used").intValue(), "requestsUsed").isEqualTo(1);
				List<String> resumed = starts.get(1);
				requireThat(option(resumed, "--results"), "resultsFolder").isEqualTo(slot.toString());
				requireThat(option(resumed, RunnerArguments.RESUME_SLOT_OPTION), "resumeSlot").isEqualTo(RESUMED_SESSION);
				requireThat(resumed, "resumed").doesNotContain("--project");
				requireThat(requestIds.get(1), "resumeRequestId").isNotEqualTo(originalRequest);
				requireOriginalRequest(bindingsAtStart.get(1), originalRequest);
				// The slot is emptied once the resumed session's response is published, and keeps its folder
				for (int check = 0; check < 1_000_000 && holdsAnything(slot); ++check)
					Thread.yield();
				requireThat(holdsAnything(slot), "slotRetained").isFalse();
				requireThat(Files.isDirectory(slot), "slotFolderKept").isTrue();
			}
		}
	}

	/**
	 * Forwards a launch from a resumed requested session and returns the read restrictions received by its child.
	 *
	 * @param fixture   the original requesting session
	 * @param fileLocks the file locks of the resumed session
	 * @param harness   the resumed session's harness
	 * @param resumed   the options of the resumed session
	 * @param input     the bridge records to send to the grandchild
	 * @return the grandchild's read restrictions
	 * @throws IOException if fixture, broker or launch I/O fails
	 */
	private static List<Path> grandchildDenials(Fixture fixture, FileLocks fileLocks, String harness,
		HarnessRunnerOptions resumed, Path input) throws IOException
	{
		Path results = resumed.resultsFolder();
		NestedSession session = new NestedSession(harness, resumed.slotId(),
			results.resolve(harness).resolve(resumed.slotId()));
		NestedSessionManager manager = new NestedSessionManager(fileLocks, results, Clock.systemUTC(),
			Yielding.fileReplacer());
		SessionRequestAccess.allowing(session, fixture.root, resumed.sessionRequests(), Platform.current(),
			SessionRequestAccess.Shell.POSIX);
		AtomicReference<List<Path>> deniedReads = new AtomicReference<>();
		try (SessionRequestBroker broker = new SessionRequestBroker(session, manager, resumed,
			(childHarness, options, _) ->
			{
				List<String> arguments = new ArrayList<>(List.of("--artifact", fixture.root.toString()));
				arguments.addAll(options);
				HarnessRunnerOptions parsed = HarnessRunnerOptions.parse(arguments.toArray(String[]::new), childHarness,
					HarnessTemporaryRoot.of(fixture.root));
				deniedReads.set(parsed.deniedReads());
				return inSlot(fixture, fileLocks, options, new ArrayList<>(), 0);
			}))
		{
			String[] launch = {"--project", session.directory().resolve("project").toString(), "--model", "haiku",
				"--effort", "low", "--input", input.toString()};
			StringWriter errors = new StringWriter();
			int status = SessionRequestForwarder.forward(harness, launch, new StringReader(""),
				SessionRequestAccess.requestsDirectory(session), () ->
				{
					broker.scan();
					Thread.yield();
				}, OutputStream.nullOutputStream(), new PrintWriter(errors, true));
			requireThat(status, "grandchildStatus").withContext(errors, "errors").isEqualTo(0);
			return deniedReads.get();
		}
	}

	/**
	 * Verifies that a launch that resumes an interrupted session continues it when the scan that takes the resume is
	 * also the first to see that the interrupted launch's launcher ended. The broker stops the interrupted launch before
	 * it starts the resume, so the resume waits for the slot instead of being refused as if another launch held it.
	 *
	 * @throws IOException if fixture, broker or launch I/O fails
	 */
	@Test(timeOut = 30_000)
	public void resumeTakenWithItsLauncherEndContinues() throws IOException
	{
		// Requirement: R-I12
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "1"))
		{
			Path held = Files.writeString(fixture.root.resolve("held.jsonl"),
				"{\"type\":\"turn\",\"prompt\":\"hold\"}\n{\"type\":\"complete\"}\n");
			Path again = Files.writeString(fixture.root.resolve("again.jsonl"),
				"{\"type\":\"turn\",\"prompt\":\"again\"}\n{\"type\":\"complete\"}\n");
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			AtomicInteger checks = new AtomicInteger();
			// The requests that the broker had taken when it stopped the interrupted launch's session
			List<String> takenBeforeStop = new CopyOnWriteArrayList<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, directory) ->
				{
					FakeHarnessCli process = resumableRunner(fixture, fileLocks, options, child);
					if (!options.contains(RunnerArguments.RESUME_SLOT_OPTION))
						process.whenExited(() -> takenBeforeStop.addAll(otherRequests(fixture, directory)));
					child.set(process);
					return process;
				}))
			{
				String[] first = {"--project", fixture.project.toString(), "--model", "haiku", "--effort", "low",
					"--input", held.toString()};
				expectThrows(IOException.class, () -> SessionRequestForwarder.forward("claude", first,
					new StringReader(""), fixture.requests, () ->
					{
						if (checks.incrementAndGet() > 1_000_000)
							throw new IOException("The requested session never received its records");
						broker.scan();
						FakeHarnessCli process = child.get();
						if (process != null && process.requests().size() == 2)
							throw new IOException("The launcher was stopped");
						Thread.yield();
					}, OutputStream.nullOutputStream(), new PrintWriter(new StringWriter(), true)));

				// No scan runs between the launcher's end and the resume's request, so one scan sees both
				String[] resume = {RunnerArguments.RESUME_OPTION, RESUMED_SESSION, "--model", "haiku", "--effort",
					"low", "--input", again.toString()};
				StringWriter errors = new StringWriter();
				int status = SessionRequestForwarder.forward("claude", resume, new StringReader(""), fixture.requests,
					() ->
					{
						if (checks.incrementAndGet() > 2_000_000)
							throw new IOException("The resumed session never ended");
						broker.scan();
						Thread.yield();
					}, OutputStream.nullOutputStream(), new PrintWriter(errors, true));

				requireThat(takenBeforeStop, "takenBeforeStop").isEmpty();
				requireThat(status, "status").withContext(errors, "errors").isEqualTo(0);
			}
		}
	}

	/**
	 * Returns the requests that a broker has taken, other than one.
	 *
	 * @param fixture   the requesting nested session
	 * @param directory the response directory of the request to leave out
	 * @return the names of the response directories of the other requests
	 * @throws UncheckedIOException if the responses cannot be listed
	 */
	private static List<String> otherRequests(Fixture fixture, Path directory)
	{
		try (Stream<Path> answered = Files.list(fixture.responses))
		{
			return answered.filter(entry -> Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)).
				filter(entry -> !entry.getFileName().toString().startsWith(".")).
				filter(entry -> !entry.equals(directory)).
				map(entry -> entry.getFileName().toString()).toList();
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Verifies that a launch whose harness cannot continue the session that it resumes fails with status 1 and the
	 * status {@code unresumable}, and that the session's slot stays retained for a later launch.
	 *
	 * @throws IOException if fixture, broker or launch I/O fails
	 */
	@Test(timeOut = 30_000)
	public void unresumableSessionStaysRetained() throws IOException
	{
		// Requirement: R-I12
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "1"))
		{
			Path held = Files.writeString(fixture.root.resolve("held.jsonl"),
				"{\"type\":\"turn\",\"prompt\":\"hold\"}\n{\"type\":\"complete\"}\n");
			Path again = Files.writeString(fixture.root.resolve("again.jsonl"),
				"{\"type\":\"turn\",\"prompt\":\"again\"}\n{\"type\":\"complete\"}\n");
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			List<List<String>> starts = new CopyOnWriteArrayList<>();
			AtomicInteger checks = new AtomicInteger();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					starts.add(List.copyOf(options));
					FakeHarnessCli process = resumableRunner(fixture, fileLocks, options, child, false);
					child.set(process);
					return process;
				}))
			{
				String[] first = {"--project", fixture.project.toString(), "--model", "haiku", "--effort", "low",
					"--input", held.toString()};
				expectThrows(IOException.class, () -> SessionRequestForwarder.forward("claude", first,
					new StringReader(""), fixture.requests, () ->
					{
						if (checks.incrementAndGet() > 1_000_000)
							throw new IOException("The requested session never received its records");
						broker.scan();
						FakeHarnessCli process = child.get();
						if (process != null && process.requests().size() == 2)
							throw new IOException("The launcher was stopped");
						Thread.yield();
					}, OutputStream.nullOutputStream(), new PrintWriter(new StringWriter(), true)));
				broker.scan();
				for (int check = 0; check < 1_000_000 && child.get().isAlive(); ++check)
					Thread.yield();

				StringWriter errors = new StringWriter();
				int status = SessionRequestForwarder.forward("claude", new String[]{RunnerArguments.RESUME_OPTION,
					RESUMED_SESSION, "--model", "haiku", "--effort", "low", "--input", again.toString()},
					new StringReader(""), fixture.requests, () ->
					{
						if (checks.incrementAndGet() > 2_000_000)
							throw new IOException("The resumed session never ended");
						broker.scan();
						Thread.yield();
					}, OutputStream.nullOutputStream(), new PrintWriter(errors, true));

				requireThat(status, "status").withContext(errors, "errors").isEqualTo(1);
				requireThat(errors.toString(), "errors").contains("unresumable");
				Path manifest = Path.of(option(starts.getFirst(), "--results")).resolve("claude").
					resolve(option(starts.getFirst(), "--slot-id")).resolve("control/session.json");
				// The slot is given back once the resumed session's response is published
				for (int check = 0; check < 1_000_000 && child.get().isAlive(); ++check)
					Thread.yield();
				requireThat(Files.readString(manifest), "retained").contains("\"state\": \"running\"").
					contains(RESUMED_SESSION);
			}
		}
	}

	/**
	 * Verifies that a discard request empties the retained slot whose nested session records the named harness session,
	 * without a slot or permit of its own, and that a discard request that names a session that no retained nested
	 * session records changes nothing.
	 *
	 * @throws IOException if fixture, broker or request I/O fails
	 */
	@Test(timeOut = 30_000)
	public void discardsRetainedSession() throws IOException
	{
		// Requirement: R-I12
		try (Fixture fixture = new Fixture("--session-requests", "0"))
		{
			Path slot = SessionRequestAccess.requestedSlotsDirectory(fixture.nestedSession).resolve("d1");
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), slot, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession retained = manager.create("claude");
			manager.recordHarnessSession(retained, RESUMED_SESSION);
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new AssertionError("A discard request started a session");
				}))
			{
				RetainedNestedSessionClient client = new RetainedNestedSessionClient(
					() -> Optional.of(new NestedSessionChannel(fixture.requests)), fixture.json, broker::scan);

				requireThat(client.discard(RESUMED_SESSION), "discarded").isTrue();
				requireThat(Files.exists(retained.directory()), "sessionRetained").isFalse();
				requireThat(client.discard(RESUMED_SESSION), "discardedAgain").isFalse();
			}
		}
	}

	/**
	 * Verifies that recovery settles an original queued launch whose sender ended, without admitting it or spending
	 * the sole available session request. A later scan still cannot start the original.
	 *
	 * @throws IOException if the broker or fixture cannot read or write a request
	 */
	@Test(timeOut = 30_000)
	public void retainedTrialFencesDeadQueuedLaunch() throws IOException
	{
		try (Fixture fixture = new Fixture();
		     SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
			     (_, _, _) ->
			     {
				     throw new AssertionError("Recovery admitted a launch whose sender had ended");
			     }))
		{
			UUID original = UUID.randomUUID();
			ObjectNode launch = fixture.document().put("input", "stream");
			launch.remove("prompts");
			fixture.writeRequest(original.toString(), launch);
			RetainedTrialRequest recovery = RetainedTrialRequest.status(original);
			String id = recovery.publish(fixture.json, fixture.requests);

			broker.scan();
			requireThat(fixture.manager.requestsUsed(fixture.nestedSession), "requestsUsed").isEqualTo(0);
			requireThat(retainedTrialStatus(fixture, id, recovery), "recovery").
				isEqualTo(RetainedTrialResponse.Status.ABSENT);

			broker.scan();
			requireThat(fixture.manager.requestsUsed(fixture.nestedSession), "requestsUsedAfterAnotherScan").isEqualTo(0);
		}
	}

	/**
	 * Verifies that a nested session's runner refuses a sandbox status request, because only the request server of the
	 * session that the user runs reports its sandbox, and takes no count of the requests that the nested session may
	 * make.
	 *
	 * @throws IOException if the broker or fixture cannot read or write a request
	 */
	@Test(timeOut = 30_000)
	public void nestedSessionRefusesSandboxStatus() throws IOException
	{
		// Requirement: R-I60
		try (Fixture fixture = new Fixture();
		     SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
			     (_, _, _) ->
			     {
				     throw new AssertionError("No session was requested");
			     }))
		{
			String id = SandboxStatusRequest.publish(fixture.json, fixture.requests);

			broker.scan();
			JsonNode response = fixture.await(id);
			requireThat(response.path("status").asString(), "status").isEqualTo(WorktreeRequest.REFUSED);
			requireThat(response.path("reason").asString(), "reason").contains("nested session");
			requireThat(fixture.manager.requestsUsed(fixture.nestedSession), "requestsUsed").isEqualTo(0);
		}
	}

	/**
	 * Verifies that an original launch published after its absence was confirmed stays fenced across broker restart.
	 *
	 * @throws IOException if the broker or fixture cannot read or write a request
	 */
	@Test(timeOut = 30_000)
	public void retainedTrialFenceSurvivesRestart() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			UUID original = UUID.randomUUID();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new AssertionError("Recovery started a session");
				}))
			{
				RetainedTrialRequest recovery = RetainedTrialRequest.status(original);
				String id = recovery.publish(fixture.json, fixture.requests);
				broker.scan();
				requireThat(retainedTrialStatus(fixture, id, recovery), "recovery").
					isEqualTo(RetainedTrialResponse.Status.ABSENT);
				TemporaryDirectories.deleteRecursively(fixture.responses.resolve(id));
				Files.deleteIfExists(fixture.requests.resolve(id + ".tar"));
			}

			Path lock = fixture.requests.resolve(original + ".lock");
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new AssertionError("The restarted broker admitted a fenced launch");
				});
			     FileChannel channel = FileChannel.open(lock, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			     FileLock _ = channel.lock())
			{
				ObjectNode launch = fixture.document().put("input", "stream");
				launch.remove("prompts");
				fixture.writeRequest(original.toString(), launch);
				broker.scan();
				requireThat(fixture.await(original.toString()).path("status").asString(), "launchState").
					isEqualTo("stopped");
				requireThat(fixture.manager.requestsUsed(fixture.nestedSession), "requestsUsed").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that recovery reports a live sender as busy while its original launch can still publish an archive.
	 *
	 * @throws IOException if the broker or fixture cannot read or write a request
	 */
	@Test(timeOut = 30_000)
	public void retainedTrialWaitsForLiveSender() throws IOException
	{
		try (Fixture fixture = new Fixture();
		     SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
			     (_, _, _) ->
			     {
				     throw new AssertionError("A retained trial status request started a session");
			     }))
		{
			UUID original = UUID.randomUUID();
			RetainedTrialRequest recovery = RetainedTrialRequest.status(original);
			Path lock = fixture.requests.resolve(original + ".lock");
			try (FileChannel channel = FileChannel.open(lock, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			     FileLock _ = channel.lock())
			{
				String id = recovery.publish(fixture.json, fixture.requests);
				broker.scan();
				requireThat(retainedTrialStatus(fixture, id, recovery), "liveSender").
					isEqualTo(RetainedTrialResponse.Status.BUSY);
			}
			String id = recovery.publish(fixture.json, fixture.requests);
			broker.scan();
			requireThat(retainedTrialStatus(fixture, id, recovery), "endedSender").
				isEqualTo(RetainedTrialResponse.Status.ABSENT);
		}
	}

	/**
	 * Covers a fresh requester results directory and the directory that already holds the suspended phase.
	 *
	 * @return whether the continuation reuses the suspended phase's requester results directory
	 */
	@DataProvider
	public Object[][] resumedResultsDirectories()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Verifies that a guarded resume replays the retained turn and continues the original harness session with only
	 * the remaining prompt. A shared results directory keeps the earlier replies and receives the latest metadata.
	 *
	 * @param sharedResults whether the original phase has already been copied into the requester's results
	 * @throws IOException if the fixture or guarded launch fails
	 * @throws InterruptedException if the fixture cannot reserve its retained slot
	 */
	@Test(dataProvider = "resumedResultsDirectories", timeOut = 30_000)
	public void guardedResumeReplaysAndContinues(boolean sharedResults) throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			UUID original = UUID.randomUUID();
			SessionSlots.Slot slot = retainedTrialWithPrefix(fixture, original);
			List<String> prompts = new CopyOnWriteArrayList<>();
			AtomicReference<Exception> runnerFailure = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (harness, options, _) ->
				{
					Path resultsFolder = Path.of(option(options, "--results"));
					requireThat(resultsFolder, "resumedSlot").isEqualTo(slot.root());
					requireOriginalRequest(fixture.json.readTree(resultsFolder.resolve(ORIGINAL_REQUEST_FILE).toFile()),
						original.toString());
					return startGuardedBridge(fixture, harness, options, prompts, runnerFailure, "resumed reply");
				}))
			{
				RetainedNestedSessionClient retained = new RetainedNestedSessionClient(
					() -> Optional.of(new NestedSessionChannel(fixture.requests)), fixture.json, broker::scan);
				RetainedTrialResponse status = retained.request(RetainedTrialRequest.status(original));
				requireThat(status.status(), "status").isEqualTo(RetainedTrialResponse.Status.READY);
				RetainedTrialClaim claim = new RetainedTrialClaim(original, status.identity().orElseThrow(),
					status.completedTurns().orElseThrow());
				requireThat(claim.completedTurns(), "completedTurns").isEqualTo(1);

				Path results = fixture.root.resolve("resumed-results");
				Path session = results.resolve("claude").resolve(RESUMED_SESSION);
				Path firstReply = session.resolve("artifacts/turn-1.reply.json");
				String originalReply = "";
				if (sharedResults)
				{
					Path retainedSession = slot.root().resolve("claude").resolve(slot.slotId());
					Files.writeString(retainedSession.resolve("artifacts/bridge-transcript.jsonl"),
						"{\"type\":\"suspended\",\"completed_turns\":1}\n");
					for (String runnerFile : RUNNER_FILES)
					{
						Path file = retainedSession.resolve(runnerFile);
						Files.createDirectories(file.getParent());
						Files.writeString(file, "first " + runnerFile);
					}
					ResultsCopy.Result copied = ResultsCopy.copy(retainedSession, session, RESUMED_SESSION, fixture.project);
					requireThat(copied.incomplete().isEmpty(), "firstCopy").isTrue();
					// The resumed session rewrites the files that each launch of a session records
					for (String runnerFile : RUNNER_FILES)
						Files.writeString(retainedSession.resolve(runnerFile), "resumed " + runnerFile);
					originalReply = Files.readString(firstReply);
					Files.writeString(session.resolve("artifacts/requester-observation"), "requester-owned evidence");
				}
				StringWriter output = new StringWriter();
				SessionRequestForwarder.serveRetainedTrial(SessionRequestForwarder.Route.RUN, claim, "test command",
					"claude", fixture.root, fixture.project,
					List.of("--resume", RESUMED_SESSION, "--results", results.toString(), "--model", "haiku",
						"--effort", "low", "--session-transcripts"),
					new StringReader("{\"type\":\"turn\",\"prompt\":\"remaining\"}\n{\"type\":\"complete\"}\n"),
					output, fixture.requests, () ->
					{
						if (runnerFailure.get() != null)
							throw new IOException("The resumed bridge failed", runnerFailure.get());
						broker.scan();
						Thread.yield();
					});
				requireThat(prompts, "harnessPrompts").isEqualTo(List.of("remaining"));
				List<JsonNode> records = output.toString().lines().map(fixture.json::readTree).toList();
				requireThat(records.getFirst().path("session_id").asString(), "resumedSession").isEqualTo(RESUMED_SESSION);
				List<String> replies = records.stream().filter(record -> record.path("type").asString().
					equals("turn_completed")).map(record -> record.path("assistant_response").asString()).toList();
				requireThat(replies, "turnReplies").isEqualTo(List.of("retained reply", "resumed reply"));
				requireThat(Files.readString(session.resolve("project/marker")), "resumedProject").
					isEqualTo("retained project");
				requireThat(Files.readString(session.resolve("project-link-declarations/draft/kept")), "resumedLink").
					isEqualTo(Path.of("../marker").toString());
				if (sharedResults)
				{
					requireThat(Files.readString(firstReply), "firstReply").isEqualTo(originalReply);
					requireThat(RetainedTrialPrefix.readReadyTurns(session).orElseThrow(), "checkpointTurns").isEqualTo(2);
					List<String> terminal = Files.readAllLines(session.resolve("artifacts/bridge-transcript.jsonl"));
					requireThat(fixture.json.readTree(terminal.getLast()).path("type").asString(), "terminal").
						isEqualTo("completed");
					requireThat(Files.readString(session.resolve("artifacts/requester-observation")), "observation").
						isEqualTo("requester-owned evidence");
					for (String runnerFile : RUNNER_FILES)
					{
						requireThat(Files.readString(session.resolve(runnerFile)), runnerFile).
							isEqualTo("resumed " + runnerFile);
					}
				}
			}
		}
	}

	/**
	 * Recovers both turns after a guarded correction suspends in the original harness session.
	 *
	 * @throws IOException if the broker request or retained evidence cannot be read or written
	 * @throws InterruptedException if the retained slot cannot be reserved
	 */
	@Test(timeOut = 30_000)
	public void exportsGuardedSuspensionSuccessor() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			UUID original = UUID.randomUUID();
			retainedTrialWithPrefix(fixture, original);
			// The correction transport exits in this JVM, so the broker's process probe treats its runner as ended.
			ScriptedLiveness liveness = new ScriptedLiveness();
			liveness.end();
			AtomicInteger launches = new AtomicInteger();
			List<String> prompts = new CopyOnWriteArrayList<>();
			AtomicReference<Exception> runnerFailure = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (harness, options, _) ->
				{
					if (launches.incrementAndGet() != 1)
						throw new AssertionError("Exporting retained evidence started a runner");
					return startGuardedBridge(fixture, harness, options, prompts, runnerFailure, "correction reply");
				}, RequestLimits.IN_NESTED_SESSION, liveness))
			{
				RetainedTrialClaim predecessor = retainedClaim(fixture, broker, original);
				requireThat(predecessor.completedTurns(), "predecessorTurns").isEqualTo(1);
				suspendAuthorCorrection(fixture, broker, runnerFailure, predecessor);
				RetainedTrialClaim settled = retainedClaim(fixture, broker, predecessor.requestId());
				requireThat(settled.completedTurns(), "settledTurns").isEqualTo(2);
				String id = requestSuccessorExport(fixture, broker, predecessor);
				JsonNode response = fixture.await(id);
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("ready");
				requireThat(response.path("request_id").asString(), "originalRequest").
					isEqualTo(predecessor.requestId().toString());
				requireThat(response.path("completed_turns").asInt(), "successorTurns").isEqualTo(2);
				JsonNode identity = response.path("identity");
				UUID generation = UUID.fromString(identity.path("slot_generation").asString());
				requireThat(generation, "successorGeneration").isEqualTo(settled.identity().slotGeneration()).
					isNotEqualTo(predecessor.identity().slotGeneration());
				requireThat(identity.path("harness").asString(), "harness").isEqualTo("claude");
				requireThat(identity.path("session_id").asString(), "nativeSession").isEqualTo(RESUMED_SESSION);

				RetainedTrialPrefix prefix = RetainedTrialPrefix.open(fixture.responses.resolve(id), 2);
				requireExportedTurn(fixture.json, prefix, 1, "retained reply", "retained event");
				requireExportedTurn(fixture.json, prefix, 2, "correction reply", "event for correction reply");

				RetainedNestedSessionClient client = new RetainedNestedSessionClient(
					() -> Optional.of(new NestedSessionChannel(fixture.requests)), fixture.json, broker::scan);
				Path recovered = fixture.root.resolve("recovered-results");
				StringWriter records = new StringWriter();
				client.exportSuccessor(predecessor, settled, recovered, records);
				List<String> replay = records.toString().lines().toList();
				requireThat(replay.size(), "replayedRecords").isEqualTo(7);
				requireThat(replay.getFirst(), "replayedIdentity").contains(RESUMED_SESSION);
				requireThat(replay.get(3), "replayedFirstTurn").contains("retained reply");
				requireThat(replay.getLast(), "replayedCorrection").contains("correction reply");
				Path recoveredProject = recovered.resolve(RESUMED_SESSION).resolve("project");
				requireThat(Files.isDirectory(recoveredProject), "recoveredProject").isTrue();


				RetainedTrialResponse.Identity stale = new RetainedTrialResponse.Identity(UUID.randomUUID(),
					predecessor.identity().session());
				requireUnavailableSuccessor(fixture, broker,
					new RetainedTrialClaim(predecessor.requestId(), stale, predecessor.completedTurns()), "unsafe");
				requireUnavailableSuccessor(fixture, broker,
					new RetainedTrialClaim(predecessor.requestId(), predecessor.identity(), 0), "unsafe");
				requireUnavailableSuccessor(fixture, broker,
					new RetainedTrialClaim(UUID.randomUUID(), predecessor.identity(), predecessor.completedTurns()), "absent");
				requireThat(retainedClaim(fixture, broker, original), "unchangedSuccessor").isEqualTo(settled);
				requireThat(prompts, "harnessPrompts").isEqualTo(List.of("correct"));
				requireThat(launches.get(), "runnerLaunches").isEqualTo(1);
			}
		}
	}

	/**
	 * Does not export an unchanged retained checkpoint when the broker has acknowledged no matching successor.
	 *
	 * @throws IOException if the broker request or retained evidence cannot be read or written
	 * @throws InterruptedException if the retained slot cannot be reserved
	 */
	@Test(timeOut = 30_000)
	public void refusesExportWithoutSuccessor() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			UUID original = UUID.randomUUID();
			retainedTrialWithPrefix(fixture, original);
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new AssertionError("Exporting retained evidence started a runner");
				}))
			{
				RetainedTrialClaim predecessor = retainedClaim(fixture, broker, original);
				requireUnavailableSuccessor(fixture, broker, predecessor, "unsafe");
			}
		}
	}

	/**
	 * Runs the author correction in the original slot and waits for the broker's suspension acknowledgement.
	 *
	 * @param fixture the requesting session
	 * @param broker the broker that verifies the suspension
	 * @param runnerFailure receives any exception on the bridge's thread
	 * @param predecessor the observed claim for the original author turn
	 * @throws IOException if the correction cannot be forwarded
	 */
	private static void suspendAuthorCorrection(Fixture fixture, SessionRequestBroker broker,
		AtomicReference<Exception> runnerFailure, RetainedTrialClaim predecessor) throws IOException
	{
		Path results = fixture.root.resolve("correction-results");
		StringWriter output = new StringWriter();
		SessionRequestForwarder.serveRetainedTrial(SessionRequestForwarder.Route.RUN, predecessor, "test command",
			"claude", fixture.root, fixture.project,
			List.of("--resume", RESUMED_SESSION, "--results", results.toString(), "--model", "haiku", "--effort",
				"low", "--session-transcripts"),
			new StringReader("{\"type\":\"turn\",\"prompt\":\"correct\"}\n" +
			"{\"type\":\"suspend\",\"completed_turns\":2}\n"), output, fixture.requests, () ->
			{
				if (runnerFailure.get() != null)
					throw new IOException("The scripted author bridge failed", runnerFailure.get());
				broker.scan();
				Thread.yield();
			});
		requireThat(output.toString(), "correctionSuspension").contains("\"type\":\"suspended\",\"completed_turns\":2");
	}

	/**
	 * Reads the broker-observed claim for a settled checkpoint.
	 *
	 * @param fixture the requesting session
	 * @param broker the broker that reports the retained slot
	 * @param original the original launch identifier
	 * @return its current retained checkpoint claim
	 * @throws IOException if the broker response cannot be read
	 */
	private static RetainedTrialClaim retainedClaim(Fixture fixture, SessionRequestBroker broker, UUID original)
		throws IOException
	{
		RetainedNestedSessionClient retained = new RetainedNestedSessionClient(
			() -> Optional.of(new NestedSessionChannel(fixture.requests)), fixture.json, broker::scan);
		RetainedTrialResponse status;
		do
		{
			status = retained.request(RetainedTrialRequest.status(original));
		}
		while (status.status() == RetainedTrialResponse.Status.BUSY);
		requireThat(status.status(), "checkpointStatus").isEqualTo(RetainedTrialResponse.Status.READY);
		return new RetainedTrialClaim(original, status.identity().orElseThrow(), status.completedTurns().orElseThrow());
	}

	/**
	 * Publishes an export-only request on the fixture's authenticated route using the wire format under test.
	 *
	 * @param fixture the requesting session
	 * @param broker the broker that receives the request
	 * @param predecessor the guarded correction's original claim
	 * @return the export request's envelope identifier
	 * @throws IOException if the request cannot be written or taken
	 */
	private static String requestSuccessorExport(Fixture fixture, SessionRequestBroker broker,
		RetainedTrialClaim predecessor) throws IOException
	{
		RetainedTrialResponse.HarnessSession session = predecessor.identity().session().orElseThrow();
		ObjectNode manifest = fixture.json.createObjectNode().put("format_version", 1).
			put("operation", "export_successor").put("request_id", predecessor.requestId().toString()).
			put("completed_turns", predecessor.completedTurns());
		manifest.putObject("identity").put("slot_generation", predecessor.identity().slotGeneration().toString()).
			put("harness", session.harness()).put("session_id", session.sessionId());
		String id = RetainedTrialRequest.PREFIX + UUID.randomUUID();
		try (OutputStream bytes = Files.newOutputStream(fixture.requests.resolve(id + ".tar"));
			TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes))
		{
			Fixture.entry(archive, "request.json", fixture.json.writeValueAsBytes(manifest));
		}
		broker.scan();
		return id;
	}

	/**
	 * Requires both the original reply and harness events of one exported turn.
	 *
	 * @param json the reply mapper
	 * @param prefix the published successor evidence
	 * @param turn the one-based turn
	 * @param reply the reply sent by the scripted process
	 * @param event the corresponding harness event
	 * @throws IOException if the broker did not publish the turn evidence
	 */
	private static void requireExportedTurn(JsonMapper json, RetainedTrialPrefix prefix, int turn, String reply,
		String event) throws IOException
	{
		try (InputStream input = prefix.openReply(turn); BufferedReader events = prefix.openEvents(turn))
		{
			requireThat(json.readTree(input).path("assistant_response").asString(), "reply").isEqualTo(reply);
			requireThat(events.readLine(), "event").isEqualTo(event);
		}
	}

	/**
	 * Requires a declined recovery response without published evidence.
	 *
	 * @param fixture the requesting session
	 * @param broker the broker that receives the request
	 * @param claim the predecessor for which no matching verified successor can be exported
	 * @param expectedStatus the response status
	 * @throws IOException if the request or response cannot be read or written
	 */
	private static void requireUnavailableSuccessor(Fixture fixture, SessionRequestBroker broker,
		RetainedTrialClaim claim, String expectedStatus) throws IOException
	{
		String id = requestSuccessorExport(fixture, broker, claim);
		JsonNode response = fixture.await(id);
		requireThat(response.path("status").asString(), "status").withContext(response, "response").
			isEqualTo(expectedStatus);
		requireThat(Files.exists(fixture.responses.resolve(id).resolve("retained-prefix")), "exportedPrefix").isFalse();
	}

	/**
	 * Verifies that a bridge started with a broker permit settles its completed-turn checkpoint and closes the native
	 * process when asked to suspend.
	 *
	 * @throws IOException if the broker or bridge fixture fails
	 */
	@Test(timeOut = 30_000)
	public void suspendsAtCompletedCheckpoint() throws IOException
	{
		// Requirement: R-L16
		try (Fixture fixture = new Fixture();
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (harness, options, _) -> suspendBridge(fixture, harness, options)))
		{
			fixture.request("suspend");
			broker.scan();
			JsonNode response = fixture.await("suspend");
			requireThat(response.path("status").asString(), "status").withContext(response, "response").
				isEqualTo("completed");
		}
	}

	/**
	 * Uses the broker's real startup permit to exercise suspension with a scripted native process.
	 *
	 * @param fixture the requesting session
	 * @param harness the selected harness
	 * @param options the broker's child options
	 * @return the fixture transport after the bridge has settled the checkpoint
	 * @throws IOException if the bridge or checkpoint fails
	 */
	private static FakeHarnessCli suspendBridge(Fixture fixture, String harness, List<String> options)
		throws IOException
	{
		List<String> arguments = new ArrayList<>(List.of("--artifact", fixture.root.toString(), "--turn-copy",
			fixture.root.resolve("turn-copy").toString(), RunnerArguments.RESULT_PROJECT_LINKS_OPTION, "draft"));
		arguments.addAll(options);
		String[] args = arguments.toArray(String[]::new);
		HarnessRunnerOptions parsed = HarnessRunnerOptions.parse(args, harness, HarnessTemporaryRoot.of(fixture.root));
		NestedSessionManager manager = NestedSessionManager.openResultsFolder(fixture.fileLocks,
			parsed.resultsFolder(), Clock.systemUTC(), Yielding.fileReplacer(), parsed.slotId(),
			HarnessRunnerOptions.startupPermit(args).orElseThrow()).withFixedSlotId(parsed.slotId());
		try (ScriptedProcess process = new ScriptedProcess(List.of(Turn.replies("proposed", "proposal event")),
			new ArrayList<>());
			StringReader input = new StringReader("{\"type\":\"turn\",\"prompt\":\"derive\"}\n" +
				"{\"type\":\"suspend\",\"completed_turns\":1}\n"))
		{
			process.reportHarnessSession(RESUMED_SESSION);
			NestedSession nested = manager.create(harness);
			Files.createDirectories(nested.directory().resolve("initial-project"));
			writeDraftLink(nested.directory());
			StringWriter output = new StringWriter();
			HarnessRunnerBridge.serve(() -> new LiveNestedSession(nested, process, new TestHarnessRunnerScope()),
				manager, parsed, fixture.json, Yielding.fileReplacer(), input, output);

			requireThat(process.isAlive(), "alive").isFalse();
			String transcript = Files.readString(parsed.output());
			requireThat(transcript, "transcript").contains("\"type\":\"turn_completed\"").
				contains("\"type\":\"suspended\",\"completed_turns\":1").doesNotContain("\"type\":\"completed\"");
			JsonNode manifest = fixture.json.readTree(Files.readString(nested.directory().resolve("control/session.json")));
			requireThat(manifest.path("phase").asString(), "phase").isEqualTo("idle");
			JsonNode checkpoint = fixture.json.readTree(
				Files.readString(nested.directory().resolve("control/turn-checkpoint.json")));
			requireThat(checkpoint.path("turn_number").asInt(), "turnNumber").isEqualTo(1);
			requireThat(checkpoint.path("state").asString(), "state").isEqualTo("ready");
			Path declaration = parsed.turnCopy().resolve("project-link-declarations/draft/kept");
			requireThat(Files.readString(declaration), "keptLink").isEqualTo(Path.of("../marker").toString());
			// The bridge used its scripted input. The fixture transport acknowledges the broker's ordinary end.
			AtomicReference<FakeHarnessCli> transport = new AtomicReference<>();
			FakeHarnessCli child = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, transport));
			transport.set(child);
			return child;
		}
		finally
		{
			manager.closeStartupLease();
		}
	}

	/**
	 * Adds a draft workspace link whose literal target must survive a results copy.
	 *
	 * @param directory the session directory
	 * @throws IOException if the fixture cannot create the link
	 */
	private static void writeDraftLink(Path directory) throws IOException
	{
		Path draft = Files.createDirectory(directory.resolve("project/draft"));
		Files.createSymbolicLink(draft.resolve("kept"), Path.of("../marker"));
	}

	/**
	 * Verifies that the streamed broker delivers an explicit suspension to the runner and relays its acknowledgement.
	 *
	 * @throws IOException if a streamed runner cannot be started or its results cannot be read
	 */
	@Test(timeOut = 30_000)
	public void forwardsStreamedSuspension() throws IOException
	{
		// Requirement: R-L16
		try (Fixture fixture = new Fixture())
		{
			List<String> prompts = new CopyOnWriteArrayList<>();
			AtomicReference<Exception> runnerFailure = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (harness, options, _) ->
					startGuardedBridge(fixture, harness, options, prompts, runnerFailure, "resumed reply")))
			{
				Path results = fixture.root.resolve("suspended-results");
				StringWriter output = new StringWriter();

				SessionRequestForwarder.serve(SessionRequestForwarder.Route.RUN, UUID.randomUUID(), "test command",
					"claude", fixture.root, List.of("--project", fixture.project.toString(), "--results",
						results.toString(), "--model", "haiku", "--effort", "low", "--session-transcripts"),
					new StringReader("{\"type\":\"turn\",\"prompt\":\"derive\"}\n" +
						"{\"type\":\"suspend\",\"completed_turns\":1}\n"), output, fixture.requests, () ->
					{
						if (runnerFailure.get() != null)
							throw new IOException("The suspended bridge failed", runnerFailure.get());
						broker.scan();
						Thread.yield();
					});

				requireThat(prompts, "harnessPrompts").isEqualTo(List.of("derive"));
				requireThat(output.toString(), "output").contains("\"type\":\"suspended\",\"completed_turns\":1").
					doesNotContain("\"type\":\"completed\"");
			}
		}
	}

	/**
	 * Verifies that the broker accepts no suspension whose acknowledgement lies behind a link in place of the runner's
	 * transcript. The fixture replaces the transcript after the bridge wrote it, when the scripted runner exits.
	 *
	 * @throws IOException if a streamed runner cannot be started or its results cannot be read
	 */
	@Test(timeOut = 30_000)
	public void refusesSuspensionThroughLinkedTranscript() throws IOException
	{
		// Requirement: R-L16
		try (Fixture fixture = new Fixture())
		{
			AtomicReference<Exception> runnerFailure = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (harness, options, _) ->
				{
					FakeHarnessCli child = startGuardedBridge(fixture, harness, options, new CopyOnWriteArrayList<>(),
						runnerFailure, "resumed reply");
					Path transcript = Path.of(options.get(options.indexOf("--output") + 1));
					child.whenExited(() -> replaceWithLink(transcript));
					return child;
				}))
			{
				IOException failure = expectThrows(IOException.class, () -> SessionRequestForwarder.serve(
					SessionRequestForwarder.Route.RUN, UUID.randomUUID(), "test command", "claude", fixture.root,
					List.of("--project", fixture.project.toString(), "--results",
						fixture.root.resolve("linked-results").toString(), "--model", "haiku", "--effort", "low",
						"--session-transcripts"),
					new StringReader("{\"type\":\"turn\",\"prompt\":\"derive\"}\n" +
						"{\"type\":\"suspend\",\"completed_turns\":1}\n"), new StringWriter(), fixture.requests, () ->
					{
						broker.scan();
						Thread.yield();
					}));

				requireThat(failure.getMessage(), "failure").contains("did not retain its suspended session");
			}
		}
	}

	/**
	 * Replaces a file with a link to a copy of it. The path holds a readable file at every moment, so a reader that
	 * polls the file, such as the forwarder that follows a transcript, never finds the path empty.
	 *
	 * @param file the file
	 * @throws UncheckedIOException if the file cannot be copied or linked
	 */
	private static void replaceWithLink(Path file)
	{
		try
		{
			Path copy = Files.copy(file, file.resolveSibling("copy-" + file.getFileName()));
			Path link = Files.createSymbolicLink(file.resolveSibling("link-" + file.getFileName()), copy);
			FileReplacer.withoutForcing(Platform.current(), Thread::yield, Clock.systemUTC()).replace(link, file);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Writes the one-turn evidence left by an ended runner, then gives up the slot.
	 *
	 * @param fixture the requesting session that owns the slots
	 * @param original the request that originally took this slot
	 * @return the retained slot
	 * @throws IOException if the retained evidence cannot be written
	 * @throws InterruptedException if the fixture cannot reserve its slot
	 */
	private static SessionSlots.Slot retainedTrialWithPrefix(Fixture fixture, UUID original)
		throws IOException, InterruptedException
	{
		Path base = SessionRequestAccess.requestedSlotsDirectory(fixture.nestedSession);
		SessionSlots slots = new SessionSlots(base, 1, new ProcessHandleLiveness(), fixture.fileLocks);
		SessionSlots.Slot slot = slots.acquire(false);
		NestedSessionManager manager = new NestedSessionManager(fixture.fileLocks, slot.root(), Clock.systemUTC(),
			Yielding.fileReplacer()).withFixedSlotId(slot.slotId()).
			withLaunchArguments(List.of(RunnerArguments.RESULT_PROJECT_LINKS_OPTION, "draft"));
		NestedSession session = manager.create("claude");
		manager.recordHarnessSession(session, RESUMED_SESSION);
		manager.writeTurnOutput(session, 1, new HarnessProcessResult(0, "retained event\n", ""));
		manager.recordTurnEnded(session, 1);
		Path directory = session.directory();
		Files.writeString(directory.resolve("project/marker"), "retained project");
		writeDraftLink(directory);
		Files.createDirectory(directory.resolve("initial-project"));
		Files.writeString(directory.resolve("artifacts/turn-1.reply.json"), """
			{"type":"turn_completed","exit_code":0,"error":"","assistant_response":"retained reply",
			 "assistant_messages":["retained reply"]}
			""");
		RetainedTrialPrefix.capture(directory, 1, Optional.empty());
		Files.writeString(directory.resolve("control/turn-checkpoint.json"),
			"{\"format_version\":1,\"turn_number\":1,\"state\":\"ready\"}");

		// Keep the PID but give the old runner a different start identity to represent an ended process.
		Path manifestFile = directory.resolve("control/session.json");
		String rawManifest = Files.readString(manifestFile);
		JsonNode manifest = fixture.json.readTree(rawManifest);
		String currentStart = manifest.path("owner_started_at").asString();
		String oldStart = currentStart + "0";
		Files.writeString(manifestFile, rawManifest.replace("\"owner_started_at\": \"" + currentStart + "\"",
			"\"owner_started_at\": \"" + oldStart + "\""));
		long pid = manifest.path("owner_pid").asLong();
		Files.writeString(slot.root().resolve("startup-permit.json"), fixture.json.createObjectNode().
			put("format_version", 1).put("generation", UUID.randomUUID().toString()).put("state", "claimed").
			put("manual_resume", false).put("broker_pid", pid).put("broker_started_at", oldStart).
			put("runner_pid", pid).put("runner_started_at", oldStart).toString());
		Files.writeString(slot.root().resolve(ORIGINAL_REQUEST_FILE), fixture.json.createObjectNode().
			put("format_version", 1).put("request_id", original.toString()).toString());
		slots.retain(slot);
		return slot;
	}

	/**
	 * Connects the broker's child process boundary to a production bridge with a scripted native harness.
	 *
	 * @param fixture the requesting session
	 * @param harness the name selected by the broker
	 * @param options the broker's child options
	 * @param prompts receives the native harness's prompts
	 * @param failure receives any exception on the bridge's thread
	 * @param reply the scripted turn's final reply
	 * @return the transport for the bridge's standard input and exit
	 * @throws IOException if the child transport cannot be opened
	 */
	private static FakeHarnessCli startGuardedBridge(Fixture fixture, String harness, List<String> options,
		List<String> prompts, AtomicReference<Exception> failure, String reply) throws IOException
	{
		List<String> arguments = new ArrayList<>(List.of("--artifact", fixture.root.toString()));
		arguments.addAll(options);
		String[] args = arguments.toArray(String[]::new);
		HarnessRunnerOptions parsed = HarnessRunnerOptions.parse(args, harness, HarnessTemporaryRoot.of(fixture.root));
		PipedReader input = new PipedReader();
		PipedWriter messages = new PipedWriter(input);
		FakeHarnessCli transport = new FakeHarnessCli(line ->
		{
			try
			{
				messages.write(line + "\n");
				messages.flush();
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		});
		transport.whenExited(() ->
		{
			try
			{
				messages.close();
			}
			catch (IOException e)
			{
				failure.compareAndSet(null, e);
			}
		});
		Thread.startVirtualThread(() ->
		{
			AtomicReference<ScriptedProcess> script = new AtomicReference<>();
			Turn turn = Turn.replies(reply, "event for " + reply).
				withCheckpoint(_ -> script.get().reportHarnessSession(RESUMED_SESSION));
			try (input; messages; ScriptedProcess nativeHarness = new ScriptedProcess(List.of(turn), prompts))
			{
				script.set(nativeHarness);
				NestedSessionManager manager = NestedSessionManager.openResultsFolder(fixture.fileLocks,
					parsed.resultsFolder(), Clock.systemUTC(), Yielding.fileReplacer(), parsed.slotId(),
					HarnessRunnerOptions.startupPermit(args).orElseThrow()).withFixedSlotId(parsed.slotId());
				HarnessRunnerBridge.serve(() ->
				{
					NestedSession nested;
					if (parsed.resumeSlot() == null)
					{
						nested = manager.create(harness);
						Files.createDirectories(nested.directory().resolve("initial-project"));
					}
					else
						nested = manager.resume(harness, parsed.resumeSlot(), false, _ -> {});
					return new LiveNestedSession(nested, nativeHarness, new TestHarnessRunnerScope());
				}, manager, parsed, fixture.json, Yielding.fileReplacer(),
					input, new StringWriter());
			}
			catch (IOException | RuntimeException e)
			{
				failure.set(e);
			}
			finally
			{
				transport.exit();
			}
		});
		return transport;
	}

	/**
	 * Verifies that the original launch remains busy after cancellation while its accepted starter can still return a
	 * process and needs to finish releasing the slot.
	 *
	 * @throws IOException if the broker or fixture cannot read or write a request
	 */
	@Test(timeOut = 30_000)
	public void retainedTrialWaitsForDelayedStarter() throws IOException
	{
		CountDownLatch entered = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		try (Fixture fixture = new Fixture();
		     SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
			     (_, _, _) ->
			     {
				     entered.countDown();
				     awaitStarted(release);
				     return new FakeHarnessCli(_ -> {});
			     }))
		{
			try
			{
				UUID original = UUID.randomUUID();
				Path lock = fixture.requests.resolve(original + ".lock");
				try (FileChannel channel = FileChannel.open(lock, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
				     FileLock _ = channel.lock())
				{
					ObjectNode launch = fixture.document().put("input", "stream");
					launch.remove("prompts");
					fixture.writeRequest(original.toString(), launch);
					broker.scan();
					awaitStarted(entered);
				}
				RetainedTrialRequest recovery = RetainedTrialRequest.discard(original, Optional.empty());
				String id = recovery.publish(fixture.json, fixture.requests);
				broker.scan();
				requireThat(fixture.await(original.toString()).path("status").asString(), "launchState").
					isEqualTo("stopped");
				requireThat(retainedTrialStatus(fixture, id, recovery), "delayedStarter").
					isEqualTo(RetainedTrialResponse.Status.BUSY);
			}
			finally
			{
				release.countDown();
			}
		}
	}

	/**
	 * Reads the recovery status written by the broker for the request envelope.
	 *
	 * @param fixture the requesting nested session
	 * @param id       the envelope identifier
	 * @param request  the request that the answer must identify
	 * @return the answer's classified status
	 * @throws IOException if the answer cannot be read or does not identify the request
	 */
	private static RetainedTrialResponse.Status retainedTrialStatus(Fixture fixture, String id,
		RetainedTrialRequest request) throws IOException
	{
		fixture.await(id);
		return RetainedTrialResponse.read(fixture.json, fixture.responses.resolve(id), request).orElseThrow().status();
	}

	/**
	 * Verifies that a broker of a nested session that resumes its harness session answers {@code ended} each request that
	 * the nested session made before its interruption and that has no response, and leaves each answered request as it
	 * was. The answer for a request whose results copy or session transcripts may be half made names neither, but names
	 * the response folder that keeps their files, as does the answer for a request with a copy of a completed turn.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void resumedSessionEndsUnansweredRequests() throws IOException
	{
		// Requirement: R-I255
		try (Fixture fixture = new Fixture())
		{
			Path unanswered = Files.createDirectories(fixture.responses.resolve("a1"));
			// The server makes this folder before a session starts, so an empty one holds no partial results
			Files.createDirectory(unanswered.resolve("turn-copy"));
			Path worktree = Files.createDirectories(fixture.responses.resolve(WorktreeRequest.PREFIX + "b2"));
			Path answered = Files.createDirectories(fixture.responses.resolve("c3"));
			Files.writeString(answered.resolve("response.json"), "{\"status\":\"completed\"}");
			Path interrupted = Files.createDirectories(fixture.responses.resolve("d4"));
			Path partialResults = Files.writeString(Files.createDirectory(interrupted.resolve("results-copy")).
				resolve("first-result.txt"), "half");
			Path partialTranscripts = Files.writeString(Files.createDirectory(
				interrupted.resolve("session-transcripts")).resolve("first.jsonl"), "half");
			Path served = Files.createDirectories(fixture.responses.resolve("e5"));
			Path turnEvidence = Files.writeString(Files.createDirectory(served.resolve("turn-copy")).resolve("marker"),
				"turn");
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new AssertionError("No session was requested");
				}))
			{
				broker.endUnanswered();
			}
			JsonNode turns = fixture.json.readTree(Files.readString(served.resolve("response.json")));
			requireThat(turns.path("partial_results").asBoolean(false), "holdsTurnCopy").isTrue();
			requireThat(turns.path("reason").asString(), "turnsReason").
				isEqualTo("ended\nPartial results remain in " + served);
			requireThat(Files.readString(turnEvidence), "turnEvidence").isEqualTo("turn");
			JsonNode launch = fixture.json.readTree(Files.readString(unanswered.resolve("response.json")));
			requireThat(launch.path("status").asString(), "status").isEqualTo("failed");
			requireThat(launch.path("reason").asString(), "reason").isEqualTo("ended");
			JsonNode half = fixture.json.readTree(Files.readString(interrupted.resolve("response.json")));
			requireThat(half.has("results_copy"), "namesResultsCopy").isFalse();
			requireThat(half.has("session_transcripts"), "namesSessionTranscripts").isFalse();
			requireThat(half.path("partial_results").asBoolean(false), "holdsPartialResults").isTrue();
			requireThat(half.path("reason").asString(), "halfReason").
				isEqualTo("ended\nPartial results remain in " + interrupted);
			requireThat(Files.readString(partialResults), "partialResults").isEqualTo("half");
			requireThat(Files.readString(partialTranscripts), "partialTranscripts").isEqualTo("half");
			requireThat(WorktreeResponse.read(fixture.json, worktree).orElseThrow().reason(), "worktreeReason").
				isEqualTo("ended");
			requireThat(Files.readString(answered.resolve("response.json")), "answered").
				isEqualTo("{\"status\":\"completed\"}");
		}
	}

	/**
	 * Verifies that a nested session that resumes its harness session continues the count of the requests that the nested
	 * session accepted before its interruption, so that a resumed nested session that has already made all the requests
	 * that its options allow is refused the next one.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void resumedSessionKeepsItsSpentAllowance() throws IOException
	{
		try (Fixture fixture = new Fixture("--session-requests", "1"))
		{
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child), 1);
					child.set(process);
					return process;
				}))
			{
				broker.start(_ -> () ->
				{
				});
				fixture.request("first");
				broker.scan();
				fixture.await("first");
			}
			// The runner that resumes the nested session is a process of its own, with a manager of its own
			NestedSessionManager resuming = new NestedSessionManager(new FileLocks(), fixture.manager.root(),
				Clock.systemUTC(), Yielding.fileReplacer());
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, resuming, fixture.options,
				(_, _, _) ->
				{
					throw new AssertionError("A resumed nested session that spent its allowance started a session");
				}))
			{
				broker.endUnanswered();
				broker.start(_ -> () ->
				{
				});
				requireThat(SessionRequestAccess.furtherRequestRefusal(fixture.requests), "stated").
					isEqualTo(Optional.of(SessionRequestAccess.limitReason(1)));

				fixture.request("second");
				broker.scan();

				requireThat(fixture.await("second").path("reason").asString(), "reason").
					isEqualTo(SessionRequestAccess.limitReason(1));
			}
		}
	}

	/**
	 * Verifies that a launch that resumes a harness session that no retained nested session records is refused with
	 * status 2 and a reason that names the session, and that one that names an option that the nested session fixed at
	 * its start is refused before it makes a request.
	 *
	 * @throws IOException if fixture, broker or launch I/O fails
	 */
	@Test(timeOut = 30_000)
	public void refusesResumeThatCannotContinue() throws IOException
	{
		// Requirement: R-I12
		try (Fixture fixture = new Fixture())
		{
			Path again = Files.writeString(fixture.root.resolve("again.jsonl"),
				"{\"type\":\"turn\",\"prompt\":\"again\"}\n{\"type\":\"complete\"}\n");
			AtomicInteger checks = new AtomicInteger();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new AssertionError("The refused request started a session");
				}))
			{
				StringWriter errors = new StringWriter();
				int status = SessionRequestForwarder.forward("claude", new String[]{RunnerArguments.RESUME_OPTION,
					RESUMED_SESSION, "--model", "haiku", "--effort", "low", "--input", again.toString()},
					new StringReader(""), fixture.requests, () ->
					{
						if (checks.incrementAndGet() > 1_000_000)
							throw new IOException("The request was not answered");
						broker.scan();
						Thread.yield();
					}, OutputStream.nullOutputStream(), new PrintWriter(errors, true));
				requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
				requireThat(errors.toString(), "errors").contains(RESUMED_SESSION);

				InvalidArgumentsException fixed = expectThrows(InvalidArgumentsException.class,
					() -> SessionRequestForwarder.forward("claude", new String[]{RunnerArguments.RESUME_OPTION,
						RESUMED_SESSION, "--model", "haiku", "--effort", "low", "--deny-read", "/secret", "--input",
						again.toString()}, new StringReader(""), fixture.requests, () ->
					{
						throw new IOException("The refused launch made a request");
					}, OutputStream.nullOutputStream(), new PrintWriter(new StringWriter(), true)));
				requireThat(fixed.getMessage(), "fixed").contains("--deny-read");

				InvalidArgumentsException internal = expectThrows(InvalidArgumentsException.class,
					() -> SessionRequestForwarder.forward("claude", new String[]{RunnerArguments.RESUME_OPTION,
						RESUMED_SESSION, "--model", "haiku", "--effort", "low",
						RunnerArguments.INHERITED_DENY_READ_OPTION, "/secret", "--input", again.toString()},
						new StringReader(""), fixture.requests, () ->
						{
							throw new IOException("The refused launch made a request");
						}, OutputStream.nullOutputStream(), new PrintWriter(new StringWriter(), true)));
				requireThat(internal.getMessage(), "internal").contains("Unsupported option").
					contains(RunnerArguments.INHERITED_DENY_READ_OPTION);
			}
		}
	}

	/**
	 * Verifies that a launch that resumes a harness session under another harness than the one that its retained
	 * nested session ran is refused with status 2 and a reason that names the harness that can resume it, starts no
	 * session, and changes nothing: the retained nested session's files stay as they were, and its slot stays retained
	 * and free for the harness that started it.
	 *
	 * @throws IOException if fixture, broker or launch I/O fails
	 */
	@Test(timeOut = 30_000)
	public void refusesResumeUnderAnotherHarness() throws IOException
	{
		// Requirement: R-I12
		try (Fixture fixture = new Fixture("--session-requests", "0"))
		{
			Path again = Files.writeString(fixture.root.resolve("again.jsonl"),
				"{\"type\":\"turn\",\"prompt\":\"again\"}\n{\"type\":\"complete\"}\n");
			Path slot = SessionRequestAccess.requestedSlotsDirectory(fixture.nestedSession).resolve("d1");
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), slot, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession retained = manager.create("claude");
			manager.recordHarnessSession(retained, RESUMED_SESSION);
			Files.writeString(retained.directory().resolve("home/conversation.jsonl"), "kept");
			Map<String, String> before = treeContents(slot);
			AtomicInteger checks = new AtomicInteger();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new AssertionError("The refused request started a session");
				}))
			{
				StringWriter errors = new StringWriter();
				int status = SessionRequestForwarder.forward("codex", new String[]{RunnerArguments.RESUME_OPTION,
					RESUMED_SESSION, "--model", "gpt-5.5", "--effort", "low", "--input", again.toString()},
					new StringReader(""), fixture.requests, () ->
					{
						if (checks.incrementAndGet() > 1_000_000)
							throw new IOException("The request was not answered");
						broker.scan();
						Thread.yield();
					}, OutputStream.nullOutputStream(), new PrintWriter(errors, true));

				requireThat(status, "status").withContext(errors, "errors").
					isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
				requireThat(errors.toString(), "errors").contains("claude");
				requireThat(treeContents(slot), "slotAfterRefusal").isEqualTo(before);
				RetainedNestedSessionClient client = new RetainedNestedSessionClient(
					() -> Optional.of(new NestedSessionChannel(fixture.requests)), fixture.json, broker::scan);
				requireThat(client.discard(RESUMED_SESSION), "stillRetainedAndFree").isTrue();
			}
		}
	}

	/**
	 * Returns the contents of every file below a folder and the paths of its folders.
	 *
	 * @param folder the folder
	 * @return each path below the folder, relative to it with {@code /} separators, mapped to the file's contents or,
	 *   for a folder, to an empty string
	 * @throws IOException if the folder cannot be read
	 */
	private static Map<String, String> treeContents(Path folder) throws IOException
	{
		Map<String, String> contents = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(folder))
		{
			for (Path path : (Iterable<Path>) paths::iterator)
			{
				String name = folder.relativize(path).toString().replace('\\', '/');
				if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
					contents.put(name + "/", "");
				else
					contents.put(name, Files.readString(path));
			}
		}
		return contents;
	}

	/**
	 * Refuses a guarded resume if it does not identify a current retained trial checkpoint. In particular, the
	 * broker may never fall back to a public resume based only on the harness session ID.
	 *
	 * @throws IOException if the fixture, broker or launch I/O fails
	 */
	@Test
	public void refusesMissingGuardedTrialCheckpoint() throws IOException
	{
		try (Fixture fixture = new Fixture();
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new AssertionError("A missing guarded checkpoint cannot start a session");
				}))
		{
			String id = UUID.randomUUID().toString();
			Path lock = fixture.requests.resolve(id + ".lock");
			try (FileChannel channel = FileChannel.open(lock, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
			     FileLock _ = channel.lock())
			{
				fixture.writeRequest(id, guardedResume(fixture, UUID.randomUUID()));
				broker.scan();
				JsonNode response = fixture.await(id);
				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("retained trial checkpoint");
			}
		}
	}

	/**
	 * Verifies that a guarded resume with its own envelope cannot enter admission after its sender ended and
	 * recovery settled the original launch.
	 *
	 * @throws IOException if the fixture or broker cannot read or write a request
	 */
	@Test(timeOut = 30_000)
	public void stopsDeadGuardedResumeBeforeAdmission() throws IOException
	{
		try (Fixture fixture = new Fixture();
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new AssertionError("A guarded resume with a dead sender cannot start a session");
				}))
		{
			UUID original = UUID.randomUUID();
			RetainedTrialRequest recovery = RetainedTrialRequest.status(original);
			String recoveryId = recovery.publish(fixture.json, fixture.requests);
			broker.scan();
			requireThat(retainedTrialStatus(fixture, recoveryId, recovery), "recovery").
				isEqualTo(RetainedTrialResponse.Status.ABSENT);

			String id = UUID.randomUUID().toString();
			Files.createFile(fixture.requests.resolve(id + ".lock"));
			fixture.writeRequest(id, guardedResume(fixture, original));
			broker.scan();
			JsonNode response = fixture.await(id);
			requireThat(response.path("status").asString(), "status").isEqualTo("stopped");
			requireThat(response.path("reason").asString(), "reason").contains("ended before admission");
		}
	}

	/**
	 * Builds a guarded resume archive manifest for a trial checkpoint.
	 *
	 * @param fixture the requesting session
	 * @param original the original launch's request ID
	 * @return the guarded resume manifest
	 */
	private static ObjectNode guardedResume(Fixture fixture, UUID original)
	{
		ObjectNode request = fixture.json.createObjectNode().put("format_version", 3).put("harness", "claude").
			put("resume", RESUMED_SESSION).put("model", "haiku").put("effort", "low").put("input", "stream").
			put("turn_copy", true);
		request.putObject("retained_trial_claim").put("request_id", original.toString()).
			put("slot_generation", UUID.randomUUID().toString()).put("completed_turns", 1);
		return request;
	}

	/**
	 * Verifies that {@code request-session --conversation} exits with status 2 when the nested session allows no
	 * requested session, and that the conversation's last line says that the request was refused.
	 *
	 * @throws IOException if fixture, broker or request I/O fails
	 */
	@Test(timeOut = 30_000)
	public void refusedConversationEnds() throws IOException
	{
		try (Fixture fixture = new Fixture("--session-requests", "0"))
		{
			Path folder = fixture.root.resolve("conversation");
			AtomicInteger checks = new AtomicInteger();
			StringWriter printed = new StringWriter();
			int status;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new AssertionError("The refused request started a session");
				}))
			{
				status = SessionRequestCli.execute(new String[]{"--harness", "claude", "--project",
					fixture.project.toString(), "--model", "haiku", "--effort", "low", "--conversation",
					folder.toString()}, fixture.requests, Clock.systemUTC(), () ->
				{
					if (checks.incrementAndGet() > 1_000_000)
						throw new IOException("The request was not answered");
					broker.scan();
					Thread.yield();
				}, new PrintWriter(printed, true));
			}
			requireThat(status, "status").isEqualTo(2);
			requireThat(fromChild(fixture.json, folder), "fromChild").isEqualTo(List.of("{\"ended\":\"refused\"}"));
		}
	}

	/**
	 * Verifies that a session whose nested session's caller granted no session requests, which finds how to request one
	 * in CAT's rules, sees in its nested session's limits that the nested session allows none, and that a request that it
	 * makes with {@code request-session} anyway exits with status 2, starts no session, and is answered with a reason
	 * that names the options with which the nested session's caller allows sessions.
	 *
	 * @throws IOException if fixture, broker or request I/O fails
	 */
	@Test(timeOut = 30_000)
	public void requestSessionRefusedWithoutGrant() throws IOException
	{
		// Requirement: R-I9, R-I11
		try (Fixture fixture = new Fixture(new String[0]))
		{
			AtomicInteger checks = new AtomicInteger();
			StringWriter printed = new StringWriter();
			int status;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					throw new AssertionError("The refused request started a session");
				}))
			{
				broker.start(_ -> () ->
				{
				});
				requireThat(fixture.json.readTree(fixture.responses.resolve(SessionRequestAccess.LIMITS_FILE).toFile()).
					path("requests_allowed").asInt(-1), "requestsAllowed").isEqualTo(0);

				status = SessionRequestCli.execute(new String[]{"--harness", "claude", "--project",
					fixture.project.toString(), "--prompt", fixture.project.resolve("prompt").toString(), "--model",
					"haiku", "--effort", "low"}, fixture.requests, Clock.systemUTC(), () ->
				{
					if (checks.incrementAndGet() > 1_000_000)
						throw new IOException("The request was not answered");
					broker.scan();
					Thread.yield();
				}, new PrintWriter(printed, true));
			}
			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			JsonNode response = fixture.json.readTree(Path.of(printed.toString().strip()).toFile());
			requireThat(response.path("status").asString(), "responseStatus").isEqualTo("refused");
			requireThat(response.path("reason").asString(), "reason").
				isEqualTo(SessionRequestAccess.NO_REQUESTS_REASON).contains("--session-requests").
				contains("--request-depth");
		}
	}

	/**
	 * Verifies that two sessions that run one after the other in the one slot of a nested session build their nested
	 * session at the same paths, which are in the slot of the requesting nested session's directory, so that the paths
	 * that the harness puts into its instructions repeat from one session to the next.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void sessionsOfOneSlotShareSessionPaths() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) -> inSlot(fixture, fileLocks, options, nestedSessions, 0)))
			{
				fixture.request("first");
				broker.scan();
				fixture.await("first");
				fixture.request("second");
				broker.scan();
				fixture.await("second");
			}
			requireThat(nestedSessions, "nestedSessions").size().isEqualTo(2);
			SlotNestedSession first = nestedSessions.getFirst();
			SlotNestedSession second = nestedSessions.getLast();
			requireThat(second.resultsFolder(), "resultsFolder").isEqualTo(first.resultsFolder());
			requireThat(second.nestedSession().id(), "slotId").isEqualTo(first.nestedSession().id());
			requireThat(second.nestedSession().directory(), "directory").isEqualTo(first.nestedSession().directory());
			requireThat(second.nestedSession().directory().resolve("home"), "home").
				isEqualTo(first.nestedSession().directory().resolve("home"));
			requireThat(second.nestedSession().directory().resolve("project"), "project").
				isEqualTo(first.nestedSession().directory().resolve("project"));
			requireThat(first.resultsFolder(),
				"resultsFolder").isEqualTo(SessionRequestAccess.requestedSlotsDirectory(fixture.nestedSession).resolve("d1"));
		}
	}

	/**
	 * Verifies recovery that wins the slot after a broker starts a child prevents that delayed child from creating a
	 * nested session in the recovered slot.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 * @throws InterruptedException if observing the child is interrupted
	 */
	@Test(timeOut = 30_000)
	public void recoveredSlotRefusesDelayedRunner() throws IOException, InterruptedException
	{
		// Requirement: R-I9
		try (Fixture fixture = new Fixture())
		{
			CountDownLatch childStarting = new CountDownLatch(1);
			CountDownLatch allowChild = new CountDownLatch(1);
			CountDownLatch childPrepared = new CountDownLatch(1);
			CountDownLatch allowReturn = new CountDownLatch(1);
			AtomicReference<Path> resultsFolder = new AtomicReference<>();
			AtomicReference<IOException> startupFailure = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					resultsFolder.set(Path.of(option(options, "--results")));
					childStarting.countDown();
					try
					{
						allowChild.await();
					}
					catch (InterruptedException e)
					{
						Thread.currentThread().interrupt();
						throw new IOException("Child start was interrupted", e);
					}
					FakeHarnessCli child;
					try
					{
						String slotId = option(options, "--slot-id");
						NestedSessionManager manager = NestedSessionManager.openResultsFolder(fixture.fileLocks,
							resultsFolder.get(), Clock.systemUTC(), Yielding.fileReplacer(), slotId,
							option(options, RunnerArguments.STARTUP_PERMIT_OPTION)).withFixedSlotId(slotId);
						try
						{
							manager.create("claude");
						}
						finally
						{
							manager.closeStartupLease();
						}
						child = new FakeHarnessCli(_ ->
						{
						});
					}
					catch (IOException e)
					{
						startupFailure.set(e);
						AtomicReference<FakeHarnessCli> refusedChild = new AtomicReference<>();
						child = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, refusedChild),
							HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
						refusedChild.set(child);
					}
					childPrepared.countDown();
					try
					{
						allowReturn.await();
					}
					catch (InterruptedException e)
					{
						Thread.currentThread().interrupt();
						throw new IOException("Child return was interrupted", e);
					}
					return child;
				}))
			{
				fixture.request("delayed");
				broker.scan();
				requireThat(childStarting.await(10, TimeUnit.SECONDS), "childStarting").isTrue();
				Path slotBase = SessionRequestAccess.requestedSlotsDirectory(fixture.nestedSession);
				SessionSlots recovery = new SessionSlots(slotBase, 1, new HarnessProcessLiveness()
				{
					@Override
					public boolean isAlive(long pid, String start)
					{
						return false;
					}

					@Override
					public boolean terminate(long pid, String start)
					{
						return false;
					}
				});
				SessionSlots.Slot recovered = recovery.acquire(false);
				recovery.release(recovered);
				Path replacementRoot = slotBase.resolve("d1");
				Files.createDirectories(replacementRoot);
				ObjectNode replacementBinding = fixture.json.createObjectNode().put("format_version", 1).
					put("request_id", "replacement");
				Files.writeString(replacementRoot.resolve(ORIGINAL_REQUEST_FILE),
					fixture.json.writeValueAsString(replacementBinding));
				allowChild.countDown();
				requireThat(childPrepared.await(10, TimeUnit.SECONDS), "childPrepared").isTrue();
				Path manifest = resultsFolder.get().resolve("claude").resolve("s-1").resolve("control/session.json");
				try
				{
					requireThat(Files.exists(manifest), "delayedChildManifest").isFalse();
						requireThat(startupFailure.get(), "startupFailure").isNotNull();
				}
				finally
				{
					allowReturn.countDown();
				}
				fixture.await("delayed");
			}
		}
	}

	/**
	 * Verifies that a session that takes a slot finds nothing of the previous session's files, neither in its nested
	 * session's home and project nor beside them.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void sessionFindsNothingOfPreviousSession() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) -> inSlot(fixture, fileLocks, options, nestedSessions, 0)))
			{
				fixture.request("first");
				broker.scan();
				fixture.await("first");
				fixture.request("second");
				broker.scan();
				fixture.await("second");
			}
			requireThat(nestedSessions, "nestedSessions").size().isEqualTo(2);
			SlotNestedSession second = nestedSessions.getLast();
			requireThat(second.entriesAtStart().stream().sorted().toList(), "entriesAtStart").
				isEqualTo(List.of(ORIGINAL_REQUEST_FILE, "startup-permit.json"));
			requireThat(second.originalRequestId(), "originalRequestId").isEqualTo("second");
		}
	}

	/**
	 * Verifies that once every process of a requested session has ended, the broker moves the session's results out of
	 * its slot on one file system rather than copying them: the response's results hold the slot's own files, and the
	 * response reports no copy's progress, while a copy as long as the move would report it.
	 *
	 * @throws IOException if fixture, broker or retained evidence I/O fails
	 */
	// Requirement: R-I121
	@Test(timeOut = 30_000)
	public void endedSessionResultsMoveOutOfTheSlot() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture(new TickingClock(Duration.ofSeconds(10)), "--session-requests", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			ScriptedLiveness liveness = new ScriptedLiveness();
			// The requested runner ends before the broker hands on its results, and it recorded no other process
			liveness.end();
			List<Path> renamed = new CopyOnWriteArrayList<>();
			ResultsCopy.Mover mover = (source, target) ->
			{
				ResultsCopy.Mover.rename().move(source, target);
				renamed.add(source);
			};
			AtomicReference<Object> slotFileKey = new AtomicReference<>();
			JsonNode response;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					FakeHarnessCli process = inSlotWithReceipt(fixture, fileLocks, options, nestedSessions, "moved");
					Path marker = nestedSessions.getLast().nestedSession().directory().resolve("project/session.txt");
					slotFileKey.set(Files.readAttributes(marker, BasicFileAttributes.class).fileKey());
					return process;
				}, RequestLimits.IN_NESTED_SESSION, liveness, mover))
			{
				fixture.writeRequest("moved", fixture.document());
				broker.scan();
				response = fixture.await("moved");
			}

			requireThat(response.path("status").asString(), "status").withContext(response, "response").
				isEqualTo("completed");
			requireThat(renamed, "renamed").isNotEmpty();
			requireThat(Files.readAllLines(Path.of(response.path("transcript").asString())), "transcript").
				isEqualTo(List.of("moved response bytes"));
			requireThat(response.has("results_copy_progress"), "progressSummary").isFalse();
			Path marker = Path.of(response.path("results_copy").asString()).resolve("project/session.txt");
			requireThat(Files.readString(marker), "marker").isEqualTo("moved");
			if (slotFileKey.get() != null)
			{
				requireThat(Files.readAttributes(marker, BasicFileAttributes.class).fileKey(), "movedFileKey").
					isEqualTo(slotFileKey.get());
			}
		}
	}

	/**
	 * Verifies that results that cannot be moved out of their slot, such as results on another file system, are copied
	 * instead, and that a copy that lasts long enough reports its progress in the response's transcript, after the
	 * session's records, and states in the response how long it took, so that a requester that waits for the copy sees
	 * why the session's end waits.
	 *
	 * @throws IOException if fixture, broker or retained evidence I/O fails
	 */
	// Requirement: R-I121
	@Test(timeOut = 30_000)
	public void slowResultsCopyReportsProgress() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture(new TickingClock(Duration.ofSeconds(10)), "--session-requests", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			ScriptedLiveness liveness = new ScriptedLiveness();
			liveness.end();
			JsonNode response;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) -> inSlotWithReceipt(fixture, fileLocks, options, nestedSessions,
					"slow"), RequestLimits.IN_NESTED_SESSION, liveness, SessionRequestBrokerTest::renameAcrossFileSystems))
			{
				fixture.writeRequest("slow", fixture.document());
				broker.scan();
				response = fixture.await("slow");
			}

			requireThat(response.path("status").asString(), "status").isEqualTo("completed");
			List<String> lines = Files.readAllLines(Path.of(response.path("transcript").asString()));
			requireThat(lines.getFirst(), "sessionRecords").isEqualTo("slow response bytes");
			List<JsonNode> progress = new ArrayList<>();
			for (String line : lines.subList(1, lines.size()))
				progress.add(fixture.json.readTree(line));
			requireThat(progress, "progress").isNotEmpty();
			for (JsonNode record : progress)
			{
				requireThat(record.path("type").asString(), "type").isEqualTo(CopyProgress.RECORD_TYPE);
				requireThat(record.path("copier").asString(), "copier").isEqualTo(CopyProgress.SERVER);
			}
			JsonNode last = progress.getLast();
			requireThat(last.path("done").asBoolean(false), "done").isTrue();
			CopyProgress.Summary summary = CopyProgress.Summary.fromJson(response.path("results_copy_progress"));
			requireThat(summary, "summary").isEqualTo(new CopyProgress.Summary(CopyProgress.SERVER,
				last.path("files").asLong(), last.path("bytes").asLong(), last.path("seconds").asLong()));
			requireThat(summary.files(), "files").isPositive();
		}
	}

	/**
	 * Verifies that a copy of a requested session's results whose progress cannot be written to the response's
	 * transcript still completes, and that the response's reason states why the progress records stopped.
	 *
	 * @throws IOException if fixture, broker or retained evidence I/O fails
	 */
	// Requirement: R-I121
	@Test(timeOut = 30_000)
	public void unwritableProgressLeavesTheCopyComplete() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture(new TickingClock(Duration.ofSeconds(10)), "--session-requests", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			ScriptedLiveness liveness = new ScriptedLiveness();
			liveness.end();
			JsonNode response;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					FakeHarnessCli process = inSlotWithReceipt(fixture, fileLocks, options, nestedSessions, "unwritable");
					denyWriting(Path.of(option(options, "--output")));
					return process;
				}, RequestLimits.IN_NESTED_SESSION, liveness, SessionRequestBrokerTest::renameAcrossFileSystems))
			{
				fixture.writeRequest("unwritable", fixture.document());
				broker.scan();
				response = fixture.await("unwritable");
			}

			requireThat(response.path("status").asString(), "status").withContext(response, "response").
				isEqualTo("completed");
			requireThat(response.path("reason").asString(), "reason").
				contains("The progress of the results copy could not be written to " +
					response.path("transcript").asString());
			Path marker = Path.of(response.path("results_copy").asString()).resolve("project/session.txt");
			requireThat(Files.readString(marker), "marker").isEqualTo("unwritable");
			requireThat(Files.readAllLines(Path.of(response.path("transcript").asString())), "transcript").
				isEqualTo(List.of("unwritable response bytes"));
		}
	}

	/**
	 * Verifies that other operations of the broker complete while a request's results move out of its slot: a scan
	 * that runs while the move waits is not blocked behind it.
	 *
	 * @throws IOException          if fixture, broker or retained evidence I/O fails
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I121
	@Test(timeOut = 30_000)
	public void scanCompletesWhileResultsMove() throws IOException, InterruptedException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			ScriptedLiveness liveness = new ScriptedLiveness();
			liveness.end();
			CountDownLatch moving = new CountDownLatch(1);
			CountDownLatch release = new CountDownLatch(1);
			ResultsCopy.Mover mover = (source, target) ->
			{
				moving.countDown();
				awaitStarted(release);
				ResultsCopy.Mover.rename().move(source, target);
			};
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) -> inSlotWithReceipt(fixture, fileLocks, options, nestedSessions,
					"gated"), RequestLimits.IN_NESTED_SESSION, liveness, mover))
			{
				fixture.writeRequest("gated", fixture.document());
				broker.scan();
				awaitStarted(moving);
				CountDownLatch scanned = new CountDownLatch(1);
				AtomicReference<IOException> scanFailure = new AtomicReference<>();
				Thread.ofVirtual().start(() ->
				{
					try
					{
						broker.scan();
					}
					catch (IOException e)
					{
						scanFailure.set(e);
					}
					finally
					{
						scanned.countDown();
					}
				});
				boolean scanCompleted = scanned.await(5, TimeUnit.SECONDS);
				release.countDown();

				requireThat(scanCompleted, "scanCompletedWhileMoving").isTrue();
				requireThat(scanFailure.get(), "scanFailure").isNull();
				JsonNode response = fixture.await("gated");
				requireThat(response.path("status").asString(), "status").isEqualTo("completed");
				Path marker = Path.of(response.path("results_copy").asString()).resolve("project/session.txt");
				requireThat(Files.readString(marker), "marker").isEqualTo("gated");
			}
		}
	}

	/**
	 * Verifies that a stop that arrives while a request's results move out of its slot is not blocked behind the move,
	 * answers the request as stopped without naming the results that are incomplete, and that the request's own
	 * completion afterwards neither replaces that answer nor fails the broker.
	 *
	 * @throws IOException          if fixture, broker or retained evidence I/O fails
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I121
	@Test(timeOut = 30_000)
	public void stopWhileResultsMoveAnswersStopped() throws IOException, InterruptedException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			ScriptedLiveness liveness = new ScriptedLiveness();
			liveness.end();
			CountDownLatch moving = new CountDownLatch(1);
			CountDownLatch release = new CountDownLatch(1);
			ResultsCopy.Mover mover = (source, target) ->
			{
				moving.countDown();
				awaitStarted(release);
				ResultsCopy.Mover.rename().move(source, target);
			};
			JsonNode answered;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) -> inSlotWithReceipt(fixture, fileLocks, options, nestedSessions,
					"stopped"), RequestLimits.IN_NESTED_SESSION, liveness, mover))
			{
				fixture.writeRequest("stopped", fixture.document());
				broker.scan();
				awaitStarted(moving);
				CountDownLatch stoppedChildren = new CountDownLatch(1);
				AtomicReference<IOException> stopFailure = new AtomicReference<>();
				Thread.ofVirtual().start(() ->
				{
					try
					{
						broker.stopChildren(_ ->
						{
						});
					}
					catch (IOException e)
					{
						stopFailure.set(e);
					}
					finally
					{
						stoppedChildren.countDown();
					}
				});
				boolean stopCompleted = stoppedChildren.await(5, TimeUnit.SECONDS);
				release.countDown();
				requireThat(stopCompleted, "stopCompletedWhileMoving").isTrue();
				requireThat(stopFailure.get(), "stopFailure").isNull();
				answered = fixture.await("stopped");
				requireThat(answered.path("status").asString(), "status").isEqualTo("stopped");
				requireThat(answered.has("results_copy"), "namesResults").isFalse();
			}

			// The request's completion found the stop and published nothing more, and closing the broker found no failure
			JsonNode last = fixture.json.readTree(fixture.responses.resolve("stopped/response.json").toFile());
			requireThat(last, "response").isEqualTo(answered);
		}
	}

	/**
	 * Verifies that results are copied and not moved while a process that the session recorded is still alive, which
	 * could still change them: the response's results are whole and the slot keeps its files.
	 *
	 * @throws IOException if fixture, broker or retained evidence I/O fails
	 */
	// Requirement: R-I121
	@Test(timeOut = 30_000)
	public void copiesWhileARecordedProcessLives() throws IOException
	{
		copiesWithoutMoving("alive", (manager, nestedSession) ->
		{
			manager.markHarnessStarting(nestedSession);
			manager.recordHarnessProcess(nestedSession, 4242, "0f1e2d3c4b5a69788796a5b4c3d2e1f0t5125");
			manager.recordHarnessSession(nestedSession, UUID.randomUUID().toString());
			manager.markCompleted(nestedSession);
		}, pid -> pid == 4242, true);
	}

	/**
	 * Verifies that results are copied and not moved while the slot keeps its session, which can continue: the
	 * response's results are whole and the slot keeps its files.
	 *
	 * @throws IOException if fixture, broker or retained evidence I/O fails
	 */
	// Requirement: R-I121
	@Test(timeOut = 30_000)
	public void copiesWhileTheSlotKeepsItsSession() throws IOException
	{
		copiesWithoutMoving("retained", (manager, nestedSession) ->
			manager.recordHarnessSession(nestedSession, UUID.randomUUID().toString()), _ -> false, true);
	}

	/**
	 * Verifies that results are copied and not moved while the slot's startup has not settled, so that the processes
	 * of the slot cannot be asked to stop: the response's results are whole.
	 *
	 * @throws IOException if fixture, broker or retained evidence I/O fails
	 */
	// Requirement: R-I121
	@Test(timeOut = 30_000)
	public void copiesWhileStartupIsUnsettled() throws IOException
	{
		long brokerPid = ProcessHandle.current().pid();
		copiesWithoutMoving("unsettled", (manager, nestedSession) ->
		{
			manager.recordHarnessSession(nestedSession, UUID.randomUUID().toString());
			manager.markCompleted(nestedSession);
		}, pid -> pid == brokerPid, false);
	}

	/**
	 * Runs a request whose results must not be moved out of its slot, and checks that the mover is never called and
	 * that the response's results hold what the session left.
	 *
	 * @param marker         the content that the session leaves in its project
	 * @param state          records the state of the session's nested session
	 * @param alive          tells which process identifiers live
	 * @param slotKeepsFiles {@code true} if the slot keeps what the session left, once the broker has closed; a slot
	 *                       whose startup the broker cancels is emptied when the broker releases it
	 * @throws IOException if fixture, broker or retained evidence I/O fails
	 */
	private static void copiesWithoutMoving(String marker, NestedSessionState state, LongPredicate alive,
		boolean slotKeepsFiles) throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			HarnessProcessLiveness liveness = new HarnessProcessLiveness()
			{
				@Override
				public boolean isAlive(long pid, String start)
				{
					return alive.test(pid);
				}

				@Override
				public boolean terminate(long pid, String start)
				{
					return false;
				}
			};
			List<Path> moved = new CopyOnWriteArrayList<>();
			ResultsCopy.Mover mover = (source, _) -> moved.add(source);
			JsonNode response;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) -> inSlotWithReceipt(fixture, fileLocks, options, nestedSessions, marker,
					state), RequestLimits.IN_NESTED_SESSION, liveness, mover))
			{
				fixture.writeRequest(marker, fixture.document());
				broker.scan();
				response = fixture.await(marker);
			}

			requireThat(response.path("status").asString(), "status").withContext(response, "response").
				isEqualTo("completed");
			requireThat(moved, "moved").isEmpty();
			Path results = Path.of(response.path("results_copy").asString());
			requireThat(Files.readString(results.resolve("project/session.txt")), "resultsMarker").isEqualTo(marker);
			requireThat(Files.readString(results.resolve("result.txt")), "resultsResult").isEqualTo("1");
			Path slotSession = nestedSessions.getLast().nestedSession().directory();
			if (slotKeepsFiles)
			{
				requireThat(Files.readString(slotSession.resolve("project/session.txt")), "slotMarker").
					isEqualTo(marker);
				requireThat(Files.readString(slotSession.resolve("result.txt")), "slotResult").isEqualTo("1");
			}
		}
	}

	/**
	 * Fails to rename as a rename between two file systems does, so that the results are copied instead.
	 *
	 * @param source the file or directory
	 * @param target its new path
	 * @throws AtomicMoveNotSupportedException always
	 */
	private static void renameAcrossFileSystems(Path source, Path target) throws AtomicMoveNotSupportedException
	{
		throw new AtomicMoveNotSupportedException(source.toString(), target.toString(), "Invalid cross-device link");
	}

	/**
	 * Takes away the permission to write a file. A file system without POSIX permissions gets an access-control entry
	 * that denies the current user the writing instead.
	 *
	 * @param file a file
	 * @throws IOException if the file's permissions cannot be changed
	 */
	private static void denyWriting(Path file) throws IOException
	{
		if (PortableFiles.hasModes(file))
		{
			Files.setPosixFilePermissions(file, Set.of(PosixFilePermission.OWNER_READ));
			return;
		}
		// The test created the file, so its owner is the user that runs the test
		UserPrincipal user = Files.getOwner(file);
		AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
		List<AclEntry> entries = new ArrayList<>(view.getAcl());
		entries.addFirst(AclEntry.newBuilder().
			setType(AclEntryType.DENY).
			setPrincipal(user).
			setPermissions(AclEntryPermission.WRITE_DATA, AclEntryPermission.APPEND_DATA).
			build());
		view.setAcl(entries);
	}

	/**
	 * Verifies kept receipts remain readable after a second request reuses their slot and the broker closes.
	 *
	 * @throws IOException if fixture, broker or retained evidence I/O fails
	 */
	@Test(timeOut = 30_000)
	public void keptReceiptSurvivesSlotReuse() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			Iterator<String> markers = List.of("first", "second").iterator();
			JsonNode firstResponse;
			JsonNode secondResponse;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) -> inSlotWithReceipt(fixture, fileLocks, options, nestedSessions,
					markers.next())))
			{
				fixture.writeRequest("first", fixture.document());
				broker.scan();
				firstResponse = fixture.await("first");
				fixture.writeRequest("second", fixture.document());
				broker.scan();
				secondResponse = fixture.await("second");
			}

			Path firstReceiptPath = Path.of(firstResponse.path("receipt").asString());
			Path secondReceiptPath = Path.of(secondResponse.path("receipt").asString());
			Path firstSession = Path.of(firstResponse.path("results_copy").asString());
			Path secondSession = Path.of(secondResponse.path("results_copy").asString());
			requireThat(Files.isDirectory(firstSession.resolve("project")), "firstCopiedProject").isTrue();
			requireThat(Files.isRegularFile(firstSession.resolve("artifacts/bridge-transcript.jsonl")),
				"firstCopiedRawResult").isTrue();
			requireThat(Files.isDirectory(secondSession.resolve("project")), "secondCopiedProject").isTrue();
			requireThat(Files.isRegularFile(secondSession.resolve("artifacts/bridge-transcript.jsonl")),
				"secondCopiedRawResult").isTrue();
			HarnessEvaluationResult firstReceipt = NestedSessionReceipt.read(fixture.json, firstReceiptPath,
				firstSession.resolve("project"));
			HarnessEvaluationResult secondReceipt = NestedSessionReceipt.read(fixture.json, secondReceiptPath,
				secondSession.resolve("project"));
			requireThat(firstReceipt.retainedProject(), "firstRetainedProject").isEqualTo(firstSession.resolve("project"));
			requireThat(secondReceipt.retainedProject(), "secondRetainedProject").isEqualTo(secondSession.resolve("project"));
			requireThat(Files.readString(firstReceipt.retainedProject().resolve("session.txt")), "firstProjectMarker").
				isEqualTo("first");
			requireThat(Files.readString(secondReceipt.retainedProject().resolve("session.txt")), "secondProjectMarker").
				isEqualTo("second");
			requireThat(firstReceipt.sessionTranscripts(), "firstNativeTranscripts").size().isEqualTo(1);
			requireThat(secondReceipt.sessionTranscripts(), "secondNativeTranscripts").size().isEqualTo(1);
			requireThat(Files.readString(firstReceipt.sessionTranscripts().getFirst()), "firstNativeTranscript").
				isEqualTo("first native bytes");
			requireThat(Files.readString(secondReceipt.sessionTranscripts().getFirst()), "secondNativeTranscript").
				isEqualTo("second native bytes");
			requireThat(Files.readString(firstReceipt.rawResult()), "firstRawResult").isEqualTo("first response bytes");
			requireThat(Files.readString(secondReceipt.rawResult()), "secondRawResult").isEqualTo("second response bytes");
			requireThat(Files.readString(Path.of(firstResponse.path("transcript").asString())), "firstPublishedTranscript").
				isEqualTo(Files.readString(firstReceipt.rawResult()));
			requireThat(Files.readString(Path.of(secondResponse.path("transcript").asString())), "secondPublishedTranscript").
				isEqualTo(Files.readString(secondReceipt.rawResult()));
			requireThat(Files.exists(firstSession.resolve("home")), "firstHome").isFalse();
			requireThat(Files.exists(secondSession.resolve("home")), "secondHome").isFalse();
			ObjectNode firstReceiptDocument = (ObjectNode) fixture.json.readTree(firstReceiptPath.toFile());
			ObjectNode secondReceiptDocument = (ObjectNode) fixture.json.readTree(secondReceiptPath.toFile());
			requireThat(firstReceiptDocument.path("requested_sessions").get(0).path("response").asString(),
				"firstRequestedResponse").isEqualTo("response-area/responses/nested/response.json");
			requireThat(secondReceiptDocument.path("requested_sessions").get(0).path("response").asString(),
				"secondRequestedResponse").isEqualTo("response-area/responses/nested/response.json");
			requireThat(fixture.json.readTree(firstSession.resolve("response-area/responses/nested/response.json").toFile()).
				path("id").asString(), "firstRequestedResponseId").isEqualTo("first");
			requireThat(fixture.json.readTree(secondSession.resolve("response-area/responses/nested/response.json").toFile()).
				path("id").asString(), "secondRequestedResponseId").isEqualTo("second");
		}
	}

	/**
	 * Verifies that a slot is not reused while a process that its previous session's nested session recorded remains
	 * alive: the nested session's runner asks the process to end, waits while it lives, and starts the next session once
	 * it has ended, in a slot that holds nothing of the previous session.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 30_000)
	public void slotWaitsForPreviousSessionsProcesses() throws IOException, InterruptedException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			ScriptedLiveness liveness = new ScriptedLiveness();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options,
				(_, options, _) -> inSlot(fixture, fileLocks, options, nestedSessions, 4242), RequestLimits.IN_NESTED_SESSION,
				liveness))
			{
				fixture.request("first");
				broker.scan();
				fixture.await("first");
				fixture.request("second");
				broker.scan();
				requireThat(liveness.awaitPolls(4), "polled").isTrue();
				requireThat(nestedSessions, "nestedSessionsWhileAlive").size().isEqualTo(1);
				requireThat(liveness.terminations(), "terminations").isGreaterThan(0);
				liveness.end();
				fixture.await("second");
			}
			requireThat(nestedSessions, "nestedSessions").size().isEqualTo(2);
			SlotNestedSession second = nestedSessions.getLast();
			requireThat(second.entriesAtStart().stream().sorted().toList(), "entriesAtStart").
				isEqualTo(List.of(ORIGINAL_REQUEST_FILE, "startup-permit.json"));
			requireThat(second.originalRequestId(), "originalRequestId").isEqualTo("second");
		}
	}

	/**
	 * Verifies that a development session and a held-out session take slots of their own: the held-out session runs
	 * in the held-out part while the development session holds the only development slot.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 30_000)
	public void heldOutSessionTakesHeldOutSlot() throws IOException, InterruptedException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			CountDownLatch developmentStarted = new CountDownLatch(1);
			CountDownLatch release = new CountDownLatch(1);
			AtomicInteger calls = new AtomicInteger();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					FakeHarnessCli process = inSlot(fixture, fileLocks, options, nestedSessions, 0);
					if (calls.getAndIncrement() == 0)
					{
						developmentStarted.countDown();
						awaitStarted(release);
					}
					return process;
				}))
			{
				fixture.request("development");
				broker.scan();
				awaitStarted(developmentStarted);
				ObjectNode heldOut = fixture.document().put("held_out", true);
				fixture.writeRequest("held-out", heldOut);
				broker.scan();
				requireThat(fixture.await("held-out").path("status").asString(), "heldOutStatus").
					isEqualTo("completed");
				release.countDown();
				requireThat(fixture.await("development").path("status").asString(), "developmentStatus").
					isEqualTo("completed");
			}
			Path slots = SessionRequestAccess.requestedSlotsDirectory(fixture.nestedSession);
			requireThat(nestedSessions, "nestedSessions").size().isEqualTo(2);
			requireThat(nestedSessions.getFirst().resultsFolder(), "development").isEqualTo(slots.resolve("d1"));
			requireThat(nestedSessions.getLast().resultsFolder(), "heldOut").isEqualTo(slots.resolve("h1"));
		}
	}

	/**
	 * Verifies that the copy of a session's results copy, which the requester reads, survives the next session's use of
	 * the slot: each response keeps the files of its own session.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void resultsCopySurvivesSlotReuse() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) -> inSlot(fixture, fileLocks, options, nestedSessions, 0)))
			{
				for (String id : List.of("first", "second"))
				{
					fixture.writeRequest(id, fixture.document());
					broker.scan();
					fixture.await(id);
				}
				requireThat(nestedSessions, "nestedSessions").size().isEqualTo(2);
				// The second session has taken the slot that the first one left, and the first one's copy remains
				requireThat(Files.readString(fixture.responses.resolve("first/results-copy/result.txt")), "first").
					isEqualTo("1");
				requireThat(Files.readString(fixture.responses.resolve("second/results-copy/result.txt")), "second").
					isEqualTo("2");
			}
		}
	}

	/**
	 * Verifies that a nested session never has more sessions of one part running at once than its concurrency limit, and
	 * that it does run as many as the limit when requests wait.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 30_000)
	public void runsNoMoreSessionsThanSlots() throws IOException, InterruptedException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "4", "--max-concurrency", "2"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			Set<Path> active = ConcurrentHashMap.newKeySet();
			AtomicInteger running = new AtomicInteger();
			AtomicInteger peak = new AtomicInteger();
			CountDownLatch full = new CountDownLatch(2);
			Semaphore gate = new Semaphore(0);
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					Path resultsFolder = Path.of(option(options, "--results"));
					requireThat(active.add(resultsFolder), "slotFree").isTrue();
					peak.accumulateAndGet(running.incrementAndGet(), Math::max);
					full.countDown();
					try
					{
						if (!gate.tryAcquire(10, TimeUnit.SECONDS))
							throw new IOException("The test did not release the session");
					}
					catch (InterruptedException e)
					{
						Thread.currentThread().interrupt();
						throw new IOException("Interrupted while the session held its slot", e);
					}
					FakeHarnessCli process = inSlot(fixture, fileLocks, options, nestedSessions, 0);
					// The broker releases the slot after the session's exit, so the session must stop counting as
					// running before that exit is observed
					process.whenExited(() ->
					{
						running.decrementAndGet();
						active.remove(resultsFolder);
					});
					return process;
				}))
			{
				List<String> ids = List.of("a", "b", "c", "d");
				for (String id : ids)
					fixture.request(id);
				broker.scan();
				awaitStarted(full);
				gate.release(4);
				for (String id : ids)
					requireThat(fixture.await(id).path("status").asString(), id).isEqualTo("completed");
			}
			requireThat(peak.get(), "peak").isEqualTo(2);
			requireThat(nestedSessions, "nestedSessions").size().isEqualTo(4);
		}
	}

	/**
	 * Verifies that a request that waits for a free slot is answered when the broker closes, and that closing does
	 * not wait for a slot to be released.
	 *
	 * @throws IOException          if fixture or broker I/O fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 30_000)
	public void closeAnswersRequestWaitingForSlot() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "1"))
		{
			CountDownLatch started = new CountDownLatch(1);
			AtomicInteger calls = new AtomicInteger();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, _) ->
				{
					calls.incrementAndGet();
					started.countDown();
					return new FakeHarnessCli(_ ->
					{
					});
				}))
			{
				fixture.request("running");
				broker.scan();
				awaitStarted(started);
				fixture.request("waiting");
				broker.scan();
			}
			requireThat(fixture.await("waiting").path("status").asString(), "waiting").isEqualTo("stopped");
			requireThat(calls.get(), "sessionsStarted").isEqualTo(1);
		}
	}

	/**
	 * Verifies that a failure that the broker reports to the caller of {@code scan()} is not thrown again when the
	 * caller's try-with-resources statement closes the broker, as the request server's statement does, so that the
	 * caller receives that failure. The failure is the broker's failure to answer a request whose runner did not start:
	 * a directory in the place of the request's response file stands for whatever keeps the broker from writing it.
	 *
	 * @throws IOException if the broker reports the failed answer, as expected
	 */
	@Test(timeOut = 30_000, expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*response\\.json.*")
	public void closeDoesNotRepeatScanFailure() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, directory) ->
				{
					Files.createDirectory(directory.resolve("response.json"));
					throw new IOException("The runner did not start");
				}))
			{
				fixture.request("first");
				// The broker answers the request on a thread of its own, so a later scan reports the failed answer
				long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
				while (System.nanoTime() < deadline)
				{
					broker.scan();
					Thread.yield();
				}
				throw new AssertionError("The broker did not report that it could not answer the request");
			}
		}
	}

	/**
	 * Verifies that the broker goes on serving after it cannot empty a slot that a session gives back: the first
	 * session's runner recorded that it was about to start a harness and recorded nothing more, so the slot cannot be
	 * emptied once that session ends. The next request, which waits for that slot, fails with the reason, the scans that
	 * follow report no failure, and once the nested session records that no harness started, a third request runs in the
	 * slot.
	 *
	 * @throws IOException if the fixture cannot be created or a request cannot be served
	 */
	@Test(timeOut = 30_000)
	public void servesAfterSlotCannotBeReleased() throws IOException
	{
		FileLocks fileLocks = new FileLocks();
		try (Fixture fixture = new Fixture("--session-requests", "3", "--max-concurrency", "1"))
		{
			List<SlotNestedSession> nestedSessions = new CopyOnWriteArrayList<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, options, _) ->
				{
					if (nestedSessions.isEmpty())
						return inSlotWithUnknownLaunch(fixture, fileLocks, options, nestedSessions);
					return inSlot(fixture, fileLocks, options, nestedSessions, 0);
				}))
			{
				fixture.request("first");
				broker.scan();
				requireThat(fixture.await("first").path("status").asString(), "first").isEqualTo("completed");
				fixture.request("second");
				broker.scan();
				JsonNode refused = fixture.await("second");
				requireThat(refused.path("status").asString(), "second").isEqualTo("failed");
				requireThat(refused.path("reason").asString(), "reason").contains("Harness launch state is unknown");

				SlotNestedSession leftover = nestedSessions.getFirst();
				new NestedSessionManager(fileLocks, leftover.resultsFolder(), Clock.systemUTC(), Yielding.fileReplacer()).
					recordNoHarnessProcess(leftover.nestedSession());
				fixture.request("third");
				broker.scan();
				requireThat(fixture.await("third").path("status").asString(), "third").isEqualTo("completed");
			}
			requireThat(nestedSessions, "nestedSessions").size().isEqualTo(2);
		}
	}

	/**
	 * Verifies that the broker keeps every failure to answer a request, not only the last one: two requests whose
	 * runners cannot start each fail to receive their answer, and the next scan reports both failures. A directory in
	 * the place of each request's response file stands for whatever keeps the broker from writing the answer.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(timeOut = 30_000)
	public void keepsEveryFailedAnswer() throws IOException
	{
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "2"))
		{
			AtomicInteger started = new AtomicInteger();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, directory) ->
				{
					Files.createDirectory(directory.resolve("response.json"));
					started.incrementAndGet();
					throw new IOException("The runner did not start");
				}))
			{
				fixture.request("first");
				fixture.request("second");
				broker.scan();
				// Each request gives its slot back after the broker tried to answer it
				Path slots = SessionRequestAccess.requestedSlotsDirectory(fixture.nestedSession);
				long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
				while (started.get() < 2 || holdsSlotContents(slots))
				{
					if (System.nanoTime() > deadline)
						throw new AssertionError("The broker did not try to answer both requests");
					Thread.yield();
				}
				List<String> failures = new ArrayList<>();
				try
				{
					broker.scan();
				}
				catch (IOException e)
				{
					failures.add(e.getMessage());
					for (Throwable suppressed : e.getSuppressed())
						failures.add(suppressed.getMessage());
				}
				requireThat(failures, "failures").size().isEqualTo(2);
				requireThat(String.join("\n", failures), "failures").
					contains(fixture.responses.resolve("first").toString()).
					contains(fixture.responses.resolve("second").toString());
			}
		}
	}

	/**
	 * Verifies that a broker whose discovery the session's heartbeat drives goes on discovering requests after it failed
	 * to answer one, so that a requester that waits for its answer is not left waiting for a broker that went silent,
	 * and that closing the broker still reports the failure once. A directory in the place of the first request's
	 * response file stands for whatever keeps the broker from writing the answer, such as a full disk.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(timeOut = 30_000)
	public void discoversRequestsAfterHeartbeatFailure() throws IOException
	{
		try (Fixture fixture = new Fixture("--session-requests", "2", "--max-concurrency", "2"))
		{
			AtomicInteger started = new AtomicInteger();
			AtomicReference<Runnable> heartbeat = new AtomicReference<>();
			IOException closeFailure = null;
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, directory) ->
				{
					if (started.incrementAndGet() == 1)
						Files.createDirectory(directory.resolve("response.json"));
					throw new IOException("The runner did not start");
				}))
			{
				broker.start(tick ->
				{
					heartbeat.set(tick);
					return () ->
					{
					};
				});
				fixture.request("first");
				heartbeat.get().run();
				// The broker answers the request on a thread of its own and gives the slot back afterwards
				Path slots = SessionRequestAccess.requestedSlotsDirectory(fixture.nestedSession);
				long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
				while (started.get() < 1 || holdsSlotContents(slots))
				{
					if (System.nanoTime() > deadline)
						throw new AssertionError("The broker did not try to answer the first request");
					Thread.yield();
				}
				// The heartbeat that follows the failure
				heartbeat.get().run();
				fixture.request("second");
				heartbeat.get().run();
				requireThat(fixture.await("second").path("status").asString(), "status").isEqualTo("failed");
			}
			catch (IOException e)
			{
				closeFailure = e;
			}
			requireThat(closeFailure, "closeFailure").isNotNull();
			requireThat(closeFailure.getMessage(), "message").contains(fixture.responses.resolve("first").toString());
		}
	}

	/**
	 * Verifies that a request whose answer the broker could not write is answered as failed, with the cause, by a later
	 * heartbeat, so that its requester fails instead of waiting for an answer that never comes, and that the broker
	 * starts no second session for it. A directory in the place of the response file stands for whatever keeps the
	 * broker from writing the answer, such as a full disk, and is removed when that passes.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(timeOut = 30_000)
	public void answersFailedWhenAnswerCouldNotBeWritten() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			AtomicInteger started = new AtomicInteger();
			AtomicReference<Runnable> heartbeat = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, (_, _, directory) ->
				{
					started.incrementAndGet();
					Files.createDirectory(directory.resolve("response.json"));
					throw new IOException("The runner did not start");
				}))
			{
				broker.start(tick ->
				{
					heartbeat.set(tick);
					return () ->
					{
					};
				});
				fixture.request("first");
				heartbeat.get().run();
				Path slots = SessionRequestAccess.requestedSlotsDirectory(fixture.nestedSession);
				long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
				while (started.get() < 1 || holdsSlotContents(slots))
				{
					if (System.nanoTime() > deadline)
						throw new AssertionError("The broker did not try to answer the request");
					Thread.yield();
				}
				Path answer = fixture.responses.resolve("first").resolve("response.json");
				Files.delete(answer);
				deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
				while (!Files.isRegularFile(answer))
				{
					if (System.nanoTime() > deadline)
						throw new AssertionError("The broker did not answer the request whose answer it could not write");
					heartbeat.get().run();
					Thread.yield();
				}
				JsonNode response = fixture.await("first");
				requireThat(response.path("status").asString(), "status").isEqualTo("failed");
				requireThat(response.path("reason").asString(), "reason").
					contains("could not write its answer").contains("response.json");
				requireThat(started.get(), "started").isEqualTo(1);
			}
			catch (IOException _)
			{
				// close() reports the failed answer
			}
		}
	}

	/**
	 * Indicates whether a slot under the slots directory still holds anything. An emptied slot keeps its folder, and
	 * startup lock files stay beside the slots.
	 *
	 * @param slots the slots directory
	 * @return {@code true} if a slot directory holds an entry
	 * @throws IOException if the directory cannot be listed
	 */
	private static boolean holdsSlotContents(Path slots) throws IOException
	{
		if (!Files.isDirectory(slots, LinkOption.NOFOLLOW_LINKS))
			return false;
		try (Stream<Path> entries = Files.list(slots))
		{
			return entries.filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)).
				anyMatch(SessionRequestBrokerTest::holdsAnything);
		}
	}

	/**
	 * Indicates whether a folder holds anything.
	 *
	 * @param folder the folder
	 * @return {@code true} if the folder exists and holds an entry
	 */
	private static boolean holdsAnything(Path folder)
	{
		try (Stream<Path> contents = Files.list(folder))
		{
			return contents.findAny().isPresent();
		}
		catch (IOException _)
		{
			return false;
		}
	}

	/**
	 * Starts a double of a requested runner that builds its nested session in its slot and completes, as {@code inSlot}
	 * does, and leaves the nested session recording that the runner was about to start a harness, as a runner killed at
	 * that moment leaves it.
	 *
	 * @param fixture        the requesting nested session
	 * @param fileLocks      the file locks of the requested nested session
	 * @param options        the requested runner's options
	 * @param nestedSessions receives what the runner finds in its slot and builds there
	 * @return the runner
	 * @throws IOException if the nested session cannot be created or its launch state cannot be recorded
	 */
	private static FakeHarnessCli inSlotWithUnknownLaunch(Fixture fixture, FileLocks fileLocks, List<String> options,
		List<SlotNestedSession> nestedSessions) throws IOException
	{
		return inSlot(fixture, fileLocks, options, nestedSessions, NestedSessionManager::markHarnessStarting);
	}

	/**
	 * Starts a double of a requested runner that builds its nested session in the results folder and under the slot ID
	 * that the broker names, as the real runner does, and completes.
	 *
	 * @param fixture        the requesting nested session
	 * @param fileLocks      the file locks of the requested nested session
	 * @param options        the requested runner's options
	 * @param nestedSessions receives what the runner finds in its slot and builds there
	 * @param harnessPid     the identifier of the harness process that the nested session records, or {@code 0} to record
	 *                       none
	 * @return the runner
	 * @throws IOException if the nested session cannot be created or the runner refuses to reuse the slot
	 */
	private static FakeHarnessCli inSlot(Fixture fixture, FileLocks fileLocks, List<String> options,
		List<SlotNestedSession> nestedSessions, long harnessPid) throws IOException
	{
		return inSlot(fixture, fileLocks, options, nestedSessions, (manager, nestedSession) ->
		{
			if (harnessPid != 0)
			{
				manager.markHarnessStarting(nestedSession);
				manager.recordHarnessProcess(nestedSession, harnessPid, "0f1e2d3c4b5a69788796a5b4c3d2e1f0t5125");
			}
			else
			{
				// The session ends normally, so its harness reported its identifier and its nested session is complete
				manager.recordHarnessSession(nestedSession, UUID.randomUUID().toString());
				manager.markCompleted(nestedSession);
			}
		});
	}

	/**
	 * Starts a double of a requested runner that builds its nested session in the results folder and under the slot ID
	 * that the broker names, records what {@code state} records in the nested session, and completes.
	 *
	 * @param fixture        the requesting nested session
	 * @param fileLocks      the file locks of the requested nested session
	 * @param options        the requested runner's options
	 * @param nestedSessions receives what the runner finds in its slot and builds there
	 * @param state          records the nested session's state
	 * @return the runner
	 * @throws IOException if the nested session cannot be created or the runner refuses to reuse the slot
	 */
	private static FakeHarnessCli inSlot(Fixture fixture, FileLocks fileLocks, List<String> options,
		List<SlotNestedSession> nestedSessions, NestedSessionState state) throws IOException
	{
		Path resultsFolder = Path.of(option(options, "--results"));
		List<String> entries;
		try (Stream<Path> paths = Files.list(resultsFolder))
		{
			entries = paths.map(path -> path.getFileName().toString()).filter(name -> !name.startsWith(".")).toList();
		}
		String originalRequestId = fixture.json.readTree(resultsFolder.resolve(ORIGINAL_REQUEST_FILE).toFile()).
			path("request_id").stringValue("");
		NestedSessionManager manager = new NestedSessionManager(fileLocks, resultsFolder, Clock.systemUTC(),
			Yielding.fileReplacer()).withFixedSlotId(option(options, "--slot-id"));
		NestedSession nestedSession = manager.create("claude");
		state.record(manager, nestedSession);
		nestedSessions.add(new SlotNestedSession(resultsFolder, nestedSession, entries, originalRequestId));
		Files.writeString(nestedSession.directory().resolve("left-behind"), "left behind");
		Files.writeString(nestedSession.directory().resolve("result.txt"), String.valueOf(nestedSessions.size()));
		Path transcript = Files.writeString(Path.of(option(options, "--output")), "bridge");
		NestedSessionReceipt.write(fixture.json, Yielding.fileReplacer(), Path.of(option(options, "--receipt")),
			nestedSession, transcript, List.of());
		AtomicReference<FakeHarnessCli> processReference = new AtomicReference<>();
		FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, processReference));
		processReference.set(process);
		return process;
	}

	/**
	 * Records the state of a requested runner's nested session.
	 */
	@FunctionalInterface
	private interface NestedSessionState
	{
	/**
		 * Records the nested session's state.
		 *
		 * @param manager       the nested session's manager
		 * @param nestedSession the nested session
		 * @throws IOException if the state cannot be recorded
		 */
		void record(NestedSessionManager manager, NestedSession nestedSession) throws IOException;
	}

	/**
	 * Adds distinct requested-session evidence to the current slot and writes its receipt for the slot-reuse test.
	 *
	 * @param fixture the requesting nested session
	 * @param fileLocks the requesting nested session's file locks
	 * @param options the requested runner's options
	 * @param nestedSessions receives the nested session built in its slot
	 * @param marker the request identity and retained project content
	 * @return the fake runner
	 * @throws IOException if the nested session's evidence cannot be written
	 */
	private static FakeHarnessCli inSlotWithReceipt(Fixture fixture, FileLocks fileLocks, List<String> options,
		List<SlotNestedSession> nestedSessions, String marker) throws IOException
	{
		return inSlotWithReceipt(fixture, fileLocks, options, nestedSessions, marker, (manager, nestedSession) ->
		{
			// The session ends normally, so its harness reported its identifier and its nested session is complete
			manager.recordHarnessSession(nestedSession, UUID.randomUUID().toString());
			manager.markCompleted(nestedSession);
		});
	}

	/**
	 * Adds distinct requested-session evidence to the current slot, as
	 * {@link #inSlotWithReceipt(Fixture, FileLocks, List, List, String)} does, in a nested session whose state the
	 * caller records.
	 *
	 * @param fixture        the requesting nested session
	 * @param fileLocks      the requesting nested session's file locks
	 * @param options        the requested runner's options
	 * @param nestedSessions receives the nested session built in its slot
	 * @param marker         the request identity and retained project content
	 * @param state          records the nested session's state
	 * @return the fake runner
	 * @throws IOException if the nested session's evidence cannot be written
	 */
	private static FakeHarnessCli inSlotWithReceipt(Fixture fixture, FileLocks fileLocks, List<String> options,
		List<SlotNestedSession> nestedSessions, String marker, NestedSessionState state) throws IOException
	{
		FakeHarnessCli process = inSlot(fixture, fileLocks, options, nestedSessions, state);
		NestedSession nestedSession = nestedSessions.getLast().nestedSession();
		Files.writeString(nestedSession.directory().resolve("project/session.txt"), marker);
		Path nativeTranscript = Files.writeString(Files.createDirectories(
			nestedSession.sessionTranscripts().resolve("subagents")).resolve("native.jsonl"), marker + " native bytes");
		Path nestedResponse = Files.createDirectories(SessionRequestAccess.responsesDirectory(nestedSession).
			resolve("nested")).resolve("response.json");
		ObjectNode nestedResponseDocument = fixture.json.createObjectNode().put("id", marker).
			put("harness", "harness").put("status", "completed").put("session_id", "child-" + marker);
		fixture.json.writeValue(nestedResponse.toFile(), nestedResponseDocument);
		Path rawResult = Path.of(option(options, "--output"));
		Files.writeString(rawResult, marker + " response bytes");
		NestedSessionReceipt.write(fixture.json, Yielding.fileReplacer(), Path.of(option(options, "--receipt")),
			nestedSession, rawResult, List.of(nativeTranscript));
		return process;
	}

	/**
	 * Returns a request handler that ends the captured runner when it receives a complete record.
	 *
	 * @param json reads the runner's input record
	 * @param process receives the fake runner before the handler is called
	 * @return the request handler
	 */
	private static Consumer<String> exitOnCompleteRecord(JsonMapper json, AtomicReference<FakeHarnessCli> process)
	{
		return line ->
		{
			if (json.readTree(line).path("type").asString().equals("complete"))
				process.get().exit();
		};
	}

	/**
	 * What a session finds in its slot, and the nested session that it builds there.
	 *
	 * @param resultsFolder     the results folder that the session received
	 * @param nestedSession     the nested session that it built
	 * @param entriesAtStart    the names of the entries of the results folder when the session started
	 * @param originalRequestId the request that the slot's record names at startup
	 */
	private record SlotNestedSession(Path resultsFolder, NestedSession nestedSession, List<String> entriesAtStart,
		String originalRequestId)
	{
	}

	/**
	 * Tells which processes live, as the requesting nested session's runner would see them.
	 */
	private static final class ScriptedLiveness implements HarnessProcessLiveness
	{
	private final Semaphore polls = new Semaphore(0);
	private final AtomicInteger terminations = new AtomicInteger();
	private volatile boolean alive = true;

	/**
		 * Creates a liveness in which every recorded process lives.
		 */
	private ScriptedLiveness()
		{
		}

	/**
		 * Makes every recorded process end.
		 */
	private void end()
		{
			alive = false;
		}

	/**
		 * Waits until the runner has checked for a process the given number of times.
		 *
		 * @param count the number of checks
		 * @return {@code true} if the runner has checked that often
		 * @throws InterruptedException if the test is interrupted
		 */
	private boolean awaitPolls(int count) throws InterruptedException
		{
			return polls.tryAcquire(count, 10, TimeUnit.SECONDS);
		}

	/**
		 * Returns how many times the runner asked a process to end.
		 *
		 * @return the number of requests
		 */
	private int terminations()
		{
			return terminations.get();
		}

		@Override
		public boolean isAlive(long pid, String start)
		{
			polls.release();
			return alive;
		}

		@Override
		public boolean terminate(long pid, String start)
		{
			terminations.incrementAndGet();
			return false;
		}
	}

	/**
	 * Verifies that a slot binds to the original launch's archive.
	 *
	 * @param binding   the observed slot record
	 * @param requestId the original launch's request ID
	 */
	private static void requireOriginalRequest(JsonNode binding, String requestId)
	{
		requireThat(binding.path("format_version").asInt(-1), "bindingFormat").isEqualTo(1);
		requireThat(binding.path("request_id").stringValue(""), "boundRequest").isEqualTo(requestId);
		requireThat(binding.size(), "bindingFields").isEqualTo(2);
	}

	/**
	 * Returns a requested runner whose harness reports its session as soon as the nested session starts. A runner that
	 * starts a nested session works on its turns until it is stopped, and records no end. A runner that resumes the
	 * nested session continues it in its slot, and on {@code complete} records the nested session's end, writes its
	 * receipt and exits.
	 *
	 * @param fixture   the requesting nested session
	 * @param fileLocks the file locks of the requested nested session
	 * @param options   the requested runner's options
	 * @param child     receives the runner, so that it can exit
	 * @return the runner
	 * @throws IOException if the requested nested session cannot be created
	 */
	private static FakeHarnessCli resumableRunner(Fixture fixture, FileLocks fileLocks, List<String> options,
		AtomicReference<FakeHarnessCli> child) throws IOException
	{
		return resumableRunner(fixture, fileLocks, options, child, true);
	}

	/**
	 * Returns a requested runner whose harness reports its session as soon as the nested session starts. A runner that
	 * starts a nested session works on its turns until it is stopped, and records no end. A runner that resumes the
	 * nested session either continues it, and on {@code complete} records the nested session's end, writes its receipt
	 * and exits, or, when the harness cannot continue the session, exits with status 1 and leaves the nested session as
	 * it was.
	 *
	 * @param fixture   the requesting nested session
	 * @param fileLocks the file locks of the requested nested session
	 * @param options   the requested runner's options
	 * @param child     receives the runner, so that it can exit
	 * @param continues indicates whether the harness continues the session that a resumed nested session records
	 * @return the runner
	 * @throws IOException if the requested nested session cannot be created
	 */
	private static FakeHarnessCli resumableRunner(Fixture fixture, FileLocks fileLocks, List<String> options,
		AtomicReference<FakeHarnessCli> child, boolean continues) throws IOException
	{
		Path resultsFolder = Path.of(option(options, "--results"));
		String slotId = option(options, "--slot-id");
		NestedSessionManager manager = new NestedSessionManager(fileLocks, resultsFolder, Clock.systemUTC(),
			Yielding.fileReplacer()).withFixedSlotId(slotId);
		if (!options.contains(RunnerArguments.RESUME_SLOT_OPTION))
		{
			NestedSession nestedSession = manager.
				withLaunchArguments(NestedSessionLaunch.fixedArguments(options.toArray(String[]::new))).create("claude");
			manager.recordHarnessSession(nestedSession, RESUMED_SESSION);
			return new FakeHarnessCli(_ ->
			{
			});
		}
		if (!continues)
		{
			return new FakeHarnessCli(line ->
			{
				if (line.contains("\"complete\""))
					child.get().exit();
			}, 1);
		}
		NestedSession nestedSession = new NestedSession("claude", slotId, resultsFolder.resolve("claude").resolve(slotId));
		Path output = Path.of(option(options, "--output"));
		Files.writeString(output, "");
		return new FakeHarnessCli(line ->
		{
			try
			{
				if (fixture.json.readTree(line).path("type").asString().equals("complete"))
				{
					append(output, "{\"type\":\"completed\"}");
					manager.markCompleted(nestedSession);
					NestedSessionReceipt.write(fixture.json, Yielding.fileReplacer(), Path.of(option(options, "--receipt")),
						nestedSession, output, List.of());
					child.get().exit();
				}
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		});
	}

	/**
	 * Returns a requested runner that answers its turns with the runner's records: it replies to each turn except
	 * {@code hold} and {@code second}, which run until they are interrupted, reports an interrupt and then the
	 * interrupted turn's completion, and on {@code complete} writes its receipt and exits.
	 *
	 * @param fixture   the requesting nested session
	 * @param fileLocks the file locks of the requested nested session
	 * @param options   the requested runner's options
	 * @param child     receives the runner, so that it can exit
	 * @return the runner
	 * @throws IOException if the requested nested session cannot be created
	 */
	private static FakeHarnessCli conversingRunner(Fixture fixture, FileLocks fileLocks, List<String> options,
		AtomicReference<FakeHarnessCli> child) throws IOException
	{
		NestedSession nestedSession = new NestedSessionManager(fileLocks, Path.of(option(options, "--results")),
			Clock.systemUTC(), Yielding.fileReplacer()).withFixedSlotId(option(options, "--slot-id")).create("claude");
		Path output = Path.of(option(options, "--output"));
		Files.writeString(output, "");
		AtomicInteger turns = new AtomicInteger();
		return new FakeHarnessCli(line ->
		{
			try
			{
				JsonNode record = fixture.json.readTree(line);
				switch (record.path("type").asString())
				{
					case "turn" ->
					{
						int turn = turns.incrementAndGet();
						String prompt = record.path("prompt").asString();
						if (!prompt.equals("hold") && !prompt.equals("second"))
							append(output, turnCompleted(fixture, turn));
					}
					case "interrupt" ->
					{
						append(output, "{\"type\":\"interrupted\"}");
						append(output, turnCompleted(fixture, turns.get()));
					}
					case "complete" ->
					{
						append(output, "{\"type\":\"completed\"}");
						NestedSessionReceipt.write(fixture.json, Yielding.fileReplacer(), Path.of(option(options, "--receipt")),
							nestedSession, output, List.of());
						child.get().exit();
					}
					default -> throw new IOException("Unexpected record: " + line);
				}
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		});
	}

	/**
	 * Returns the record with which a requested runner ends a turn.
	 *
	 * @param fixture the requesting nested session
	 * @param turn    the turn's number
	 * @return the record
	 */
	private static String turnCompleted(Fixture fixture, int turn)
	{
		ObjectNode record = fixture.json.createObjectNode().put("type", "turn_completed").
			put("exit_code", 0).put("error", "").put("assistant_response", "reply " + turn);
		record.putArray("assistant_messages").add("reply " + turn);
		return record.toString();
	}

	/**
	 * Appends a line to a file.
	 *
	 * @param file the file
	 * @param line the line, without its terminator
	 * @throws IOException if the file cannot be written
	 */
	private static void append(Path file, String line) throws IOException
	{
		Files.writeString(file, line + "\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
	}

	/**
	 * Plays the asking session: appends each message whose turn has come to the conversation, once.
	 *
	 * @param folder   the conversation's folder
	 * @param messages the messages in order
	 * @param sent     how many messages were appended
	 * @throws IOException if the conversation cannot be read or written
	 */
	private static void ask(Path folder, List<Message> messages, AtomicInteger sent) throws IOException
	{
		Path fromChild = folder.resolve("from-child.jsonl");
		long turnEnds = 0;
		if (Files.exists(fromChild))
		{
			turnEnds = Files.readAllLines(fromChild).stream().filter(line -> line.startsWith("{\"turn_end\"")).
				count();
		}
		while (sent.get() < messages.size() && messages.get(sent.get()).afterTurnEnds() <= turnEnds)
		{
			Files.createDirectories(folder);
			Files.writeString(folder.resolve("to-child.jsonl"), messages.get(sent.get()).line() + "\n",
				StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			sent.incrementAndGet();
		}
	}

	/**
	 * Summarizes the lines of a conversation's {@code from-child.jsonl}: a record's type, followed by the reply for a
	 * {@code turn_completed} record and the refused line for a refusal, or the line itself otherwise.
	 *
	 * @param json   the line mapper
	 * @param folder the conversation's folder
	 * @return the summaries in order
	 * @throws IOException if the file cannot be read
	 */
	private static List<String> fromChild(JsonMapper json, Path folder) throws IOException
	{
		List<String> summaries = new ArrayList<>();
		for (String line : Files.readAllLines(folder.resolve("from-child.jsonl")))
		{
			JsonNode record = json.readTree(line);
			String type = record.path("type").asString("");
			if (record.has("refused"))
				summaries.add("refused " + record.path("refused").asString());
			else if (type.equals("turn_completed"))
				summaries.add(type + " " + record.path("assistant_messages").path(0).asString());
			else if (!type.isEmpty())
				summaries.add(type);
			else
				summaries.add(line);
		}
		return summaries;
	}

	/**
	 * One message of an asking session.
	 *
	 * @param afterTurnEnds how many of the requested session's turns must have ended before it is sent
	 * @param line          the line
	 */
	private record Message(int afterTurnEnds, String line)
	{
	}

	/**
	 * Waits for a test-controlled lifecycle boundary.
	 *
	 * @param signal the boundary's signal
	 * @throws IOException if the boundary is not reached or waiting is interrupted
	 */
	private static void awaitStarted(CountDownLatch signal) throws IOException
	{
		try
		{
			if (!signal.await(10, TimeUnit.SECONDS))
				throw new IOException("Test lifecycle boundary was not reached");
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted awaiting test lifecycle boundary", e);
		}
	}

	/**
	 * Verifies that a nested session's runner carries out each worktree operation that a session inside the nested
	 * session requests for a campaign of the nested session's project, outside the session's sandbox: add, recreate,
	 * repair after the registration came to name another location of the project, and remove. The requests do not count
	 * against the nested session's allowance of sessions.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void servesWorktreeOperations() throws IOException
	{
		// Requirement: R-W17
		try (Fixture fixture = new Fixture();
			SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
				(_, _, _) ->
			{
				throw new AssertionError("A worktree request starts no session");
			}))
		{
			broker.start(_ -> () ->
			{
			});
			Git git = TestRepositories.initialize(fixture.project, fixture.root.resolve("no-excludes"));
			Path campaign = Files.createDirectories(fixture.project.resolve(".cat/sessions/s1/optimizer/c1"));
			Path worktree = campaign.resolve("worktree");
			WorktreeRegistrar client = fixture.worktreeClient(broker);

			client.add(fixture.project, campaign);
			requireThat(worktree.resolve("marker"), "added").isRegularFile();
			TemporaryDirectories.deleteRecursively(worktree);
			client.recreate(fixture.project, campaign);
			requireThat(worktree.resolve("marker"), "recreated").isRegularFile();
			requireThat(TestRepositories.worktreeCount(git), "count").isEqualTo(2L);

			Files.writeString(fixture.project.resolve(".git/worktrees/worktree/gitdir"),
				"/moved/project/.cat/sessions/s1/optimizer/c1/worktree/.git\n", StandardCharsets.UTF_8);
			requireThat(client.repair(fixture.project, campaign), "repaired").isTrue();
			requireThat(GitWorktreeRegistrar.isLinked(fixture.project, campaign), "linked").isTrue();

			client.remove(fixture.project, campaign);
			requireThat(Files.exists(worktree), "removed").isFalse();
			requireThat(TestRepositories.worktreeCount(git), "removedCount").isEqualTo(1L);
			requireThat(SessionRequestAccess.furtherRequestRefusal(fixture.requests), "refusal").isEmpty();
		}
	}

	/**
	 * Verifies that the threads that serve a nested session's requests start the Git program that the thread that runs
	 * the nested session's runner chose: the thread that carries out a worktree request, and the thread that runs a
	 * requested session, which is the thread that copies the session's project and initializes its repository.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void requestThreadsStartChosenGit() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			TestRepositories.initialize(fixture.project, fixture.root.resolve("no-excludes"));
			Path campaign = Files.createDirectories(fixture.project.resolve(".cat/sessions/s1/optimizer/c1"));
			Path checked = fixture.root.resolve("checked").resolve("git");
			AtomicReference<String> sessionProgram = new AtomicReference<>();
			try (Git.ProgramChoice _ = Git.useProgram(checked);
				SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
					fixture.options, (_, _, _) ->
				{
					sessionProgram.set(Git.program());
					throw new IOException("The test starts no session");
				}))
			{
				broker.start(_ -> () ->
				{
				});
				WorktreeRegistrar client = fixture.worktreeClient(broker);

				IOException refused = expectThrows(IOException.class, () -> client.add(fixture.project, campaign));
				requireThat(refused.getMessage(), "message").contains(checked.toString());

				fixture.request("first");
				broker.scan();
				fixture.await("first");
				requireThat(sessionProgram.get(), "sessionProgram").isEqualTo(checked.toString());
			}
		}
	}

	/**
	 * Verifies that a nested session's runner refuses, having changed nothing, a worktree request whose campaign lies in
	 * more than one CAT session directory of the nested session's project, and any worktree request of a nested session
	 * that allows no session request.
	 *
	 * @throws IOException if fixture or broker I/O fails
	 */
	@Test(timeOut = 30_000)
	public void refusesWorktreeRequests() throws IOException
	{
		// Requirement: R-W17
		for (String allowed : List.of("1", "0"))
		{
			try (Fixture fixture = new Fixture("--session-requests", allowed);
				SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager, fixture.options,
					(_, _, _) ->
					{
						throw new AssertionError("A worktree request starts no session");
					}))
			{
				Git git = TestRepositories.initialize(fixture.project, fixture.root.resolve("no-excludes"));
				Path campaign = Files.createDirectories(fixture.project.resolve(".cat/sessions/s1/optimizer/c1"));
				if (allowed.equals("1"))
					Files.createDirectories(fixture.project.resolve(".cat/sessions/s2/optimizer/c1"));
				WorktreeRegistrar client = fixture.worktreeClient(broker);
				WorktreeRefusedException refusal = expectThrows(WorktreeRefusedException.class,
					() -> client.add(fixture.project, campaign));
				String expected = SessionRequestAccess.NO_REQUESTS_REASON;
				if (allowed.equals("1"))
					expected = "lies in more than one CAT session directory";
				requireThat(refusal.getMessage(), "message").contains(expected);
				requireThat(Files.exists(campaign.resolve("worktree")), "worktree").isFalse();
				requireThat(TestRepositories.worktreeCount(git), "count").isEqualTo(1L);
			}
		}
	}

	/**
	 * Verifies that a Codex session that a nested session requests is denied the requesting session's results folder as
	 * one path where Linux has bubblewrap, and is given the requesting session's CAT plugin as read-only evidence, so
	 * that the folder's files, which the requester's runner replaces while the session starts, are not each hidden by
	 * Codex's helper; and that where the runner has no bubblewrap, or the platform is not Linux, the session is denied
	 * each file and directory of the folder except the plugin and the directories that lead to it.
	 *
	 * @param bwrap whether the runner's {@code PATH} has bubblewrap
	 * @throws IOException if fixture, broker or launch I/O fails
	 */
	@Test(dataProvider = "bubblewrapOnPath", timeOut = 30_000)
	public void deniesCodexSessionResultsFolderAsOnePath(boolean bwrap) throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path bin = Files.createDirectories(fixture.root.resolve("bin"));
			if (bwrap)
			{
				Path program = Files.writeString(bin.resolve("bwrap"), "");
				requireThat(program.toFile().setExecutable(true), "setExecutable").isTrue();
			}
			Map<String, String> environment = Map.of("PATH", bin.toString());
			boolean onePath = bwrap && Platform.current().isLinux();
			Path results = fixture.options.resultsFolder();
			Path catPlugin = Files.createDirectories(results.resolve("plugins/cat-plugin"));
			Files.writeString(results.resolve("session.json"), "{}");
			AtomicReference<List<String>> arguments = new AtomicReference<>();
			try (SessionRequestBroker broker = new SessionRequestBroker(fixture.nestedSession, fixture.manager,
				fixture.options, catPlugin, environment, (harness, options, directory) ->
				{
					arguments.set(options);
					throw new IOException("The requested session does not start in this test");
				}))
			{
				ObjectNode request = fixture.document();
				request.put("harness", "codex");
				fixture.writeRequest("first", request);
				broker.scan();
				fixture.await("first");
			}
			List<Path> denied = new ArrayList<>(optionValues(arguments.get(), "--deny-read"));
			denied.addAll(optionValues(arguments.get(), RunnerArguments.CAT_DENY_READ_OPTION));
			denied.addAll(optionValues(arguments.get(), RunnerArguments.CAT_FOLDER_DENY_READ_OPTION));
			List<Path> evidence = optionValues(arguments.get(), "--read-only-evidence");
			if (onePath)
			{
				requireThat(denied, "denied").contains(results).contains(fixture.denied);
				requireThat(denied.stream().filter(path -> !path.equals(results) && path.startsWith(results)).toList(),
					"deniedInsideResults").isEmpty();
				requireThat(evidence, "evidence").isEqualTo(List.of(catPlugin));
			}
			else
			{
				requireThat(denied, "denied").doesNotContain(results).contains(fixture.denied).
					contains(results.resolve("session.json"));
				requireThat(denied.stream().anyMatch(catPlugin::startsWith), "pluginDenied").isFalse();
				requireThat(evidence, "evidence").isEmpty();
			}
		}
	}

	/**
	 * Returns whether the runner's {@code PATH} has bubblewrap.
	 *
	 * @return the values
	 */
	@DataProvider
	public static Object[][] bubblewrapOnPath()
	{
		return new Object[][]{{true}, {false}};
	}

	/**
	 * Returns the combinations of a requested session's harness and platform, and whether the runner's {@code PATH} has
	 * bubblewrap, that decide how the requested session is denied the requesting session's results folder.
	 *
	 * @return the harness, platform, whether {@code PATH} has bubblewrap, and whether the requested session is denied
	 *   the folder as one path
	 */
	@DataProvider
	public static Object[][] resultsAccessCases()
	{
		return new Object[][]
		{
			{"codex", Platform.LINUX_X64, true, true},
			{"codex", Platform.LINUX_ARM64, true, true},
			{"codex", Platform.LINUX_X64, false, false},
			{"claude", Platform.LINUX_X64, true, true},
			{"claude", Platform.LINUX_X64, false, true},
			{"claude", Platform.MACOS_ARM64, true, true},
			{"claude", Platform.WINDOWS_X64, false, true},
			{"codex", Platform.MACOS_ARM64, true, false},
			{"codex", Platform.WINDOWS_X64, true, false}
		};
	}

	/**
	 * Verifies that a requested session is denied the requesting session's results folder as one path, with the CAT
	 * plugin as read-only evidence, if it is a Claude Code session or a Codex session on Linux whose runner has
	 * bubblewrap on its {@code PATH}, and is otherwise denied each file and directory of the folder except the plugin
	 * and the directories that lead to it.
	 *
	 * @param harness  the requested session's harness
	 * @param platform the platform that the requested session runs on
	 * @param bwrap    whether the runner's {@code PATH} has bubblewrap
	 * @param onePath  whether the requested session is denied the folder as one path
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "resultsAccessCases")
	public void resultsAccessByHarnessAndPlatform(String harness, Platform platform, boolean bwrap, boolean onePath)
		throws IOException
	{
		// Requirement: R-I50
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "results-access-")).toRealPath();
			Path results = Files.createDirectories(root.resolve("results"));
			Path plugin = Files.createDirectories(results.resolve("codex/session-1/home/plugin"));
			Path sibling = Files.createDirectories(results.resolve("codex/session-2"));
			Path control = Files.createDirectories(results.resolve("codex/session-1/control"));
			Files.writeString(control.resolve("session.json"), "{}");
			Path bin = Files.createDirectories(root.resolve("bin"));
			if (bwrap)
			{
				Path program = Files.writeString(bin.resolve("bwrap"), "");
				requireThat(program.toFile().setExecutable(true), "setExecutable").isTrue();
			}
			Map<String, String> environment = Map.of("PATH", bin.toString());

			SessionRequestBroker.ResultsAccess access = SessionRequestBroker.resultsAccess(results, plugin, harness,
				platform, environment);

			if (onePath)
			{
				requireThat(access.deniedReads(), "deniedReads").isEqualTo(List.of(results));
				requireThat(access.readOnlyEvidence(), "readOnlyEvidence").isEqualTo(List.of(plugin));
			}
			else
			{
				requireThat(access.deniedReads(), "deniedReads").contains(sibling).contains(control).
					doesNotContain(results);
				requireThat(access.deniedReads().stream().anyMatch(plugin::startsWith), "pluginDenied").isFalse();
				requireThat(access.readOnlyEvidence(), "readOnlyEvidence").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a requested session is denied the folder that a harness folder's link leads to, outside the results
	 * folder, the way it is denied the results folder, keeping the CAT plugin that lies in that folder readable.
	 *
	 * @param harness  the requested session's harness
	 * @param platform the platform that the requested session runs on
	 * @param bwrap    whether the runner's {@code PATH} has bubblewrap
	 * @param onePath  whether the requested session is denied such a folder as one path
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "resultsAccessCases")
	public void resultsAccessBelowLink(String harness, Platform platform, boolean bwrap, boolean onePath)
		throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "results-access-")).toRealPath();
			Path results = Files.createDirectories(root.resolve("results"));
			Path stored = Files.createDirectories(root.resolve("stored"));
			Path plugin = Files.createDirectories(stored.resolve("session-1/home/plugin"));
			Path sibling = Files.createDirectories(stored.resolve("session-2"));
			Files.createSymbolicLink(results.resolve("claude"), stored);
			Path bin = Files.createDirectories(root.resolve("bin"));
			if (bwrap)
			{
				Path program = Files.writeString(bin.resolve("bwrap"), "");
				requireThat(program.toFile().setExecutable(true), "setExecutable").isTrue();
			}
			Map<String, String> environment = Map.of("PATH", bin.toString());

			SessionRequestBroker.ResultsAccess access = SessionRequestBroker.resultsAccess(results, plugin, harness,
				platform, environment);

			if (onePath)
			{
				requireThat(access.deniedReads(), "deniedReads").isEqualTo(List.of(results, stored));
				requireThat(access.readOnlyEvidence(), "readOnlyEvidence").isEqualTo(List.of(plugin));
			}
			else
			{
				requireThat(access.deniedReads(), "deniedReads").contains(results).contains(sibling).doesNotContain(stored);
				requireThat(access.deniedReads().stream().anyMatch(plugin::startsWith), "pluginDenied").isFalse();
				requireThat(access.readOnlyEvidence(), "readOnlyEvidence").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a requested Codex session on Linux is denied the results folder as one path, with no evidence, when
	 * the requesting session has no CAT plugin inside the folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void resultsAccessWithoutPluginInFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "results-access-")).toRealPath();
			Path results = Files.createDirectories(root.resolve("results"));
			Path outside = Files.createDirectories(root.resolve("plugin"));
			Path bin = Files.createDirectories(root.resolve("bin"));
			Path program = Files.writeString(bin.resolve("bwrap"), "");
			requireThat(program.toFile().setExecutable(true), "setExecutable").isTrue();
			Map<String, String> environment = Map.of("PATH", bin.toString());

			for (Path plugin : Arrays.asList(null, outside))
			{
				SessionRequestBroker.ResultsAccess access = SessionRequestBroker.resultsAccess(results, plugin, "codex",
					Platform.LINUX_X64, environment);

				requireThat(access.deniedReads(), "deniedReads").isEqualTo(List.of(results));
				requireThat(access.readOnlyEvidence(), "readOnlyEvidence").isEmpty();
			}
		}
	}

	/**
	 * Returns every value of an option in the child runner command.
	 *
	 * @param arguments the runner options
	 * @param name      the option name
	 * @return the values, in order
	 */
	private static List<Path> optionValues(List<String> arguments, String name)
	{
		List<Path> values = new ArrayList<>();
		for (int index = 0; index + 1 < arguments.size(); ++index)
		{
			if (arguments.get(index).equals(name))
				values.add(Path.of(arguments.get(index + 1)));
		}
		return values;
	}

	/**
	 * Finds one option in the child runner command.
	 *
	 * @param arguments the runner options
	 * @param name the option name
	 * @return the option value
	 */
	private static String option(List<String> arguments, String name)
	{
		return arguments.get(arguments.indexOf(name) + 1);
	}

	/**
	 * When a requested session replaces a folder of its slot with a link.
	 */
	private enum LinkedAt
	{
		/**
		 * As the runner starts, which then refuses to run the session.
		 */
		RUNNER_REFUSES,
		/**
		 * While the session runs, which then completes.
		 */
		CHILD_RUNS,
		/**
		 * As the runner starts, which runs until the server stops it.
		 */
		BROKER_STOPS
	}

	/**
	 * Where a link lies when a retained trial resumes, and which step of the server reaches it.
	 */
	private enum ResumeLink
	{
		/**
		 * In place of a folder of the retained session, before the resume is requested.
		 */
		IN_RETAINED_SESSION,
		/**
		 * In place of the response folder, found by the thread that launches the resume.
		 */
		FOUND_BY_LAUNCH,
		/**
		 * In place of the response folder, found by a scan for requests before the launching thread reaches it.
		 */
		FOUND_BY_SCAN,
		/**
		 * In place of the response folder when a step before the runner's start fails for another reason.
		 */
		BEFORE_FAILED_STEP,
		/**
		 * In place of the response folder when the runner fails to start.
		 */
		BEFORE_FAILED_LAUNCH
	}

	/**
	 * The channel of a session inside a nested session to the nested session's runner.
	 *
	 * @param requests the nested session's requests directory
	 */
	private record NestedSessionChannel(Path requests) implements WorktreeRequestClient.Channel
	{
		@Override
		public boolean isServed()
		{
			return true;
		}

		@Override
		public boolean removesResponses()
		{
			return false;
		}

		@Override
		public void close()
		{
		}
	}

	/**
	 * The registrar that a client uses in place, which a client that sends requests never calls.
	 */
	private static final class InPlaceRefused implements WorktreeRegistrar
	{
		@Override
		public void add(Path project, Path campaign)
		{
			throw new AssertionError("The client ran add itself");
		}

		@Override
		public void recreate(Path project, Path campaign)
		{
			throw new AssertionError("The client ran recreate itself");
		}

		@Override
		public void remove(Path project, Path campaign)
		{
			throw new AssertionError("The client ran remove itself");
		}

		@Override
		public boolean repair(Path project, Path campaign)
		{
			throw new AssertionError("The client ran repair itself");
		}
	}

	/**
	 * A clock that moves forward by a fixed step each time it is read, so that work that reads it a few times appears to
	 * last long.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	private static final class TickingClock extends Clock
	{
		private final Duration step;
		private final AtomicReference<Instant> now = new AtomicReference<>(Instant.EPOCH);

		/**
		 * Creates a clock that starts at the epoch.
		 *
		 * @param step how far the clock moves each time it is read
		 */
		private TickingClock(Duration step)
		{
			this.step = step;
		}

		@Override
		public ZoneId getZone()
		{
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone)
		{
			throw new UnsupportedOperationException("A ticking clock has no other zone");
		}

		@Override
		public Instant instant()
		{
			return now.getAndUpdate(time -> time.plus(step));
		}
	}

	/**
	 * Owns one isolated requesting nested session and removes it after its broker and assertions finish.
	 */
	private static final class Fixture implements AutoCloseable
	{
	private final TemporaryDirectories cleanup = new TemporaryDirectories();
	private final JsonMapper json = JsonMapper.builder().build();
	private final Path root;
	private final FileLocks fileLocks;
	private final NestedSessionManager manager;
	private final NestedSession nestedSession;
	private final Path project;
	private final Path denied;
	private final Path requests;
	private final Path responses;
	private final HarnessRunnerOptions options;

	/**
		 * Creates a requesting nested session with capacity for one requested session.
		 *
		 * @throws IOException if setup fails
		 */
	private Fixture() throws IOException
		{
			this("--session-requests", "1");
		}

	/**
		 * Creates a requesting nested session whose runner options include the given options that govern session requests.
		 *
		 * @param requestOptions the runner's options that govern session requests, such as
		 *                       {@code --session-requests}
		 * @throws IOException if setup fails
		 */
	private Fixture(String... requestOptions) throws IOException
		{
			this(Clock.systemUTC(), requestOptions);
		}

		/**
		 * Creates a requesting nested session whose runtime reads the time from a clock.
		 *
		 * @param clock          the clock of the requesting nested session's runtime
		 * @param requestOptions the runner's options that govern session requests, such as
		 *                       {@code --session-requests}
		 * @throws IOException if setup fails
		 */
		private Fixture(Clock clock, String... requestOptions) throws IOException
		{
			try (TestJvmScope jvm = new TestJvmScope())
			{
				// The broker takes a chosen folder whose real path differs from the path that names it to have been moved by a
				// link, and a temporary directory can have another real path, such as under the short name that Windows gives a
				// long user name. The runner names its results folder by its real path, so the fixture does too
				root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "broker-")).toRealPath();
				fileLocks = jvm.fileLocks();
				manager = new NestedSessionManager(fileLocks, root.resolve("results"), clock, Yielding.fileReplacer());
				nestedSession = manager.create("claude");
				project = nestedSession.directory().resolve("project");
				denied = Files.createDirectory(Files.createDirectory(root.resolve("held")).resolve("denied"));
				Files.writeString(project.resolve("marker"), "original");
				Files.writeString(project.resolve("prompt"), "test the plugin");
				requests = Files.createDirectory(SessionRequestAccess.requestsDirectory(nestedSession));
				responses = Files.createDirectories(SessionRequestAccess.responsesDirectory(nestedSession));
				List<String> arguments = new ArrayList<>(List.of("--artifact", root.toString(), "--project",
					project.toString(), "--model", "model-a", "--effort", "effort-a", "--deny-read",
					denied.toString()));
				arguments.addAll(List.of(requestOptions));
				options = HarnessRunnerOptions.parse(arguments.toArray(String[]::new), "harness",
					HarnessTemporaryRoot.of(root));
			}
		}

	/**
		 * Writes a valid request.
		 *
		 * @param id the request id
		 * @return its mutable document for invalid-input tests
		 * @throws IOException if writing fails
		 */
	private ObjectNode request(String id) throws IOException
		{
			ObjectNode request = document();
			writeRequest(id, request);
			return request;
		}

	/**
		 * Returns a valid request manifest without writing it.
		 *
		 * @return the manifest, which names the entries that {@link #writeRequest(String, ObjectNode)} packs
		 */
	private ObjectNode document()
		{
			ObjectNode request = json.createObjectNode().put("format_version", 3).put("harness", "claude").
				put("project", "project").put("model", "haiku").put("effort", "low").put("session_transcripts", true);
			request.putArray("prompts").add("prompts/0").add("prompts/1");
			request.putArray("plugins");
			return request;
		}

	/**
		 * Writes a hostile archive or manifest for the broker's rejection boundary.
		 *
		 * @param request the manifest
		 * @param kind    the hostile variation
		 * @throws IOException if fixture writing fails
		 */
	private void writeHostile(ObjectNode request, String kind) throws IOException
		{
			Path file = requests.resolve("bad.tar");
			byte[] manifest = json.writeValueAsBytes(request);
			if (kind.equals("malformed"))
				manifest = "{".getBytes(StandardCharsets.UTF_8);
			if (kind.equals("empty"))
				manifest = new byte[0];
			if (kind.equals("trailing"))
				manifest = (json.writeValueAsString(request) + " {}").getBytes(StandardCharsets.UTF_8);
			try (OutputStream bytes = Files.newOutputStream(file);
				TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes))
			{
				entry(archive, "request.json", manifest);
				if (kind.equals("pax_chain") || kind.equals("long_chain"))
				{
					for (int index = 0; index < 2; ++index)
					{
						byte type = 'x';
						if (kind.equals("long_chain"))
							type = 'L';
						archive.putArchiveEntry(new TarArchiveEntry("metadata" + index, type));
						archive.closeArchiveEntry();
					}
				}
				if (kind.equals("pax_size"))
				{
					TarArchiveEntry metadata = new TarArchiveEntry("project/metadata");
					metadata.addPaxHeader("comment", "x".repeat(65_537));
					archive.putArchiveEntry(metadata);
					archive.closeArchiveEntry();
				}
				entry(archive, "project/", new byte[0]);
				entry(archive, "project/marker", "original".getBytes(StandardCharsets.UTF_8));
				entry(archive, "prompts/0", "test".getBytes(StandardCharsets.UTF_8));
				entry(archive, "prompts/1", "next".getBytes(StandardCharsets.UTF_8));
				entry(archive, "plugins/0/", new byte[0]);
				switch (kind)
				{
					case "absolute" -> entry(archive, "/outside", new byte[0]);
					case "parent" -> entry(archive, "project/../outside", new byte[0]);
					case "drive" -> entry(archive, "C:/outside", new byte[0]);
					case "backslash" -> entry(archive, "project/outside", new byte[0]);
					case "duplicate" -> entry(archive, "project/marker", new byte[0]);
					case "directory_duplicate" -> entry(archive, "project/", new byte[0]);
					case "link_escape" -> link(archive, "project/link", "../../outside");
					case "link_absolute" -> link(archive, "project/link", "/outside");
					case "link_beyond_project" -> link(archive, "project/link", "../prompts/0");
					case "link_back_out" ->
					{
						// Read as text, the target stays inside the project, but the link that it passes through leads to
						// the project itself, so its parent is the directory that holds the project
						link(archive, "project/self", ".");
						link(archive, "project/link", "self/../prompts/0");
					}
					case "link_broken" -> link(archive, "project/link", "absent");
					case "link_through" ->
					{
						link(archive, "project/link", ".");
						entry(archive, "project/link/written", new byte[0]);
					}
					case "link_in_plugin" -> link(archive, "plugins/0/link", "../../project/marker");
					case "link_workspace_escape" ->
					{
						entry(archive, "workspace/", new byte[0]);
						link(archive, "workspace/link", "../project/marker");
					}
					case "link_workspace_escape_after_missing_name" ->
					{
						entry(archive, "workspace/", new byte[0]);
						link(archive, "workspace/link", "absent/../../project/marker");
					}
					case "link_workspace_through" ->
					{
						entry(archive, "workspace/", new byte[0]);
						link(archive, "workspace/link", ".");
						entry(archive, "workspace/link/written", new byte[0]);
					}
					case "link_workspace_cycle" ->
					{
						entry(archive, "workspace/", new byte[0]);
						link(archive, "workspace/first", "second");
						link(archive, "workspace/second", "first");
					}
					case "hardlink_entry", "special", "sparse" ->
					{
						byte type = '1';
						if (kind.equals("special"))
							type = '6';
						if (kind.equals("sparse"))
							type = 'S';
						TarArchiveEntry link = new TarArchiveEntry("project/link", type, true);
						link.setLinkName("marker");
						archive.putArchiveEntry(link);
						archive.closeArchiveEntry();
					}
					case "too_many" ->
					{
						for (int index = 0; index < limits(kind).entries(); ++index)
							entry(archive, "project/file" + index, new byte[0]);
					}
					default ->
					{
					}
				}
			}
			if (kind.equals("large_entry") || kind.equals("manifest_size") || kind.equals("prompt_size") ||
				kind.equals("long_size"))
			{
				TarArchiveEntry entry = new TarArchiveEntry("project/large");
				entry.setSize(67_108_865);
				if (kind.equals("manifest_size"))
				{
					entry.setName("request.json");
					entry.setSize(65_537);
				}
				if (kind.equals("prompt_size"))
				{
					entry.setName("prompts/0");
					entry.setSize(1_048_577);
				}
				if (kind.equals("long_size"))
				{
					entry = new TarArchiveEntry("long", (byte) 'L');
					entry.setSize(65_537);
				}
				byte[] header = new byte[512];
				entry.writeEntryHeader(header);
				Files.write(file, header);
			}
			if (kind.equals("backslash"))
				Files.write(file, withBackslash(Files.readAllBytes(file), "project/outside"));
			if (kind.equals("checksum"))
			{
				byte[] content = Files.readAllBytes(file);
				content[0] ^= 1;
				Files.write(file, content);
			}
			if (kind.equals("total_size"))
			{
				// Each entry is within the per-entry bound, but together they exceed the total
				try (OutputStream bytes = Files.newOutputStream(file);
					TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes))
				{
					for (int index = 0; index < 2; ++index)
						entry(archive, "project/large" + index, new byte[600]);
				}
			}

			if (kind.equals("request_link") || kind.equals("request_hardlink"))
			{
				Path original = Files.move(file, root.resolve("original.tar"));
				if (kind.equals("request_link"))
					Files.createSymbolicLink(file, original);
				else
					Files.createLink(file, original);
			}
			if (kind.equals("oversized"))
			{
				try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE))
				{
					channel.position(limits(kind).archiveBytes());
					channel.write(ByteBuffer.wrap(new byte[]{0}));
				}
			}
		}

	/**
		 * Writes a plain archive with a supplied manifest and captured inputs.
		 *
		 * @param id      the request identifier
		 * @param request the manifest
		 * @throws IOException if the fixture cannot be written
		 */
	private void writeRequest(String id, ObjectNode request) throws IOException
		{
			writeRequest(id, request, Map.of());
		}

	/**
		 * Writes a plain archive with a supplied manifest, captured inputs and symbolic links in the project.
		 *
		 * @param id      the request identifier
		 * @param request the manifest
		 * @param links   the target of each link, by its entry name
		 * @throws IOException if the fixture cannot be written
		 */
	private void writeRequest(String id, ObjectNode request, Map<String, String> links) throws IOException
		{
			writeRequest(id, request, links, List.of());
		}

	/**
		 * Writes a request whose read-only evidence is one folder, as its sender packs it.
		 *
		 * @param id       the request identifier
		 * @param original the real path that the sender packed the evidence from
		 * @param files    the files of the evidence, relative to it
		 * @param denied   the paths that the request's {@code --deny-read} names
		 * @throws IOException if the fixture cannot be written
		 */
	private void writeEvidenceRequest(String id, Path original, List<String> files, List<Path> denied)
		throws IOException
		{
			ObjectNode request = document();
			request.putArray("read_only_evidence").add("read_only_evidence/0");
			request.putArray("original_read_only_evidence").add(original.toString());
			ArrayNode deniedReads = request.putArray("deny_read");
			for (Path path : denied)
				deniedReads.add(path.toString());
			writeRequest(id, request, Map.of(), files);
		}

	/**
		 * Writes a plain archive with a supplied manifest, captured inputs, symbolic links in the project and the files of
		 * one folder of read-only evidence.
		 *
		 * @param id       the request identifier
		 * @param request  the manifest
		 * @param links    the target of each link, by its entry name
		 * @param evidence the files of the evidence folder, relative to it; empty to pack no evidence
		 * @throws IOException if the fixture cannot be written
		 */
	private void writeRequest(String id, ObjectNode request, Map<String, String> links, List<String> evidence)
		throws IOException
		{
			try (OutputStream bytes = Files.newOutputStream(requests.resolve(id + ".tar"));
				TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes))
			{
				archive.setLongFileMode(TarArchiveOutputStream.LONGFILE_GNU);
				entry(archive, "request.json", json.writeValueAsBytes(request));
				for (Map.Entry<String, String> link : links.entrySet())
					link(archive, link.getKey(), link.getValue());
				entry(archive, "project/", new byte[0]);
				entry(archive, "project/marker", "original".getBytes(StandardCharsets.UTF_8));
				entry(archive, "prompts/0", "test the plugin".getBytes(StandardCharsets.UTF_8));
				entry(archive, "prompts/1", "then verify".getBytes(StandardCharsets.UTF_8));
				entry(archive, "plugins/0/", new byte[0]);
				entry(archive, "plugins/0/plugin.txt", "plugin bytes".getBytes(StandardCharsets.UTF_8));
				if (!evidence.isEmpty())
					entry(archive, "read_only_evidence/0/", new byte[0]);
				for (String file : evidence)
					entry(archive, "read_only_evidence/0/" + file, file.getBytes(StandardCharsets.UTF_8));
			}
		}

	/**
		 * Adds a file or empty directory to a test archive.
		 *
		 * @param archive the fixture archive
		 * @param name    the entry name
		 * @param content its bytes
		 * @throws IOException if writing fails
		 */
	private static void entry(TarArchiveOutputStream archive, String name, byte[] content) throws IOException
		{
			TarArchiveEntry entry = new TarArchiveEntry(name, true);
			entry.setSize(content.length);
			archive.putArchiveEntry(entry);
			archive.write(content);
			archive.closeArchiveEntry();
		}

	/**
		 * Adds a symbolic link to a test archive.
		 *
		 * @param archive the fixture archive
		 * @param name    the entry name
		 * @param target  the link's target
		 * @throws IOException if writing fails
		 */
	private static void link(TarArchiveOutputStream archive, String name, String target) throws IOException
		{
			TarArchiveEntry link = new TarArchiveEntry(name, TarConstants.LF_SYMLINK, true);
			link.setLinkName(target);
			archive.putArchiveEntry(link);
			archive.closeArchiveEntry();
		}

	/**
		 * Replaces the first slash in one entry's name with a backslash. Commons Compress replaces the platform
		 * separator in a name that it is given, so on Windows only the written header bytes can hold a backslash.
		 *
		 * @param archive the archive bytes
		 * @param name    the entry name, which must occupy a header's name field
		 * @return the archive bytes, with that header's checksum recomputed
		 */
	private static byte[] withBackslash(byte[] archive, String name)
		{
			byte[] expected = name.getBytes(StandardCharsets.US_ASCII);
			for (int offset = 0; offset < archive.length; offset += 512)
			{
				if (!Arrays.equals(archive, offset, offset + expected.length, expected, 0, expected.length) ||
					archive[offset + expected.length] != 0)
					continue;
				byte[] header = Arrays.copyOfRange(archive, offset, offset + 512);
				header[name.indexOf('/')] = '\\';
				Arrays.fill(header, TarConstants.CHKSUM_OFFSET, TarConstants.CHKSUM_OFFSET + TarConstants.CHKSUMLEN,
					(byte) ' ');
				TarUtils.formatCheckSumOctalBytes(TarUtils.computeCheckSum(header), header, TarConstants.CHKSUM_OFFSET,
					TarConstants.CHKSUMLEN);
				System.arraycopy(header, 0, archive, offset, 512);
				return archive;
			}
			throw new AssertionError("No header names " + name);
		}

	/**
		 * Returns a client that sends its worktree requests to the nested session's runner, scanning the nested session's
		 * requests while it waits for each answer.
		 *
		 * @param broker the nested session's broker
		 * @return the client
		 */
	private WorktreeRegistrar worktreeClient(SessionRequestBroker broker)
		{
			return new WorktreeRequestClient(() -> Optional.of(new NestedSessionChannel(requests)), new InPlaceRefused(),
				json, broker::scan);
		}

	/**
		 * Reads the response through the launcher's bounded wait operation.
		 *
		 * @param id the request id
		 * @return the response
		 * @throws IOException if waiting or reading fails
		 */
	private JsonNode await(String id) throws IOException
		{
			int status = SessionRequestCli.execute(new String[]{"--await", id, "--wait", "10"}, requests,
				Clock.systemUTC(), Thread::yield, new PrintWriter(new StringWriter()));
			requireThat(status, "waitStatus").isNotEqualTo(3);
			return json.readTree(responses.resolve(id + "/response.json").toFile());
		}

		@Override
		public void close() throws IOException
		{
			cleanup.close();
		}
	}
}
