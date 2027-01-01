package com.holdmyspot.cat.common.runner.test;

import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_A;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.test.SessionRecords;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.port.PluginRemovals;
import com.holdmyspot.cat.common.optimizer.port.WorkspacePort;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport.HookDifference;
import com.holdmyspot.cat.common.optimizer.workspace.ForkTree;
import com.holdmyspot.cat.common.optimizer.workspace.GitWorktreeRegistrar;
import com.holdmyspot.cat.common.optimizer.workspace.Workspace;
import com.holdmyspot.cat.common.optimizer.workspace.WorktreeRefusedException;
import com.holdmyspot.cat.common.optimizer.workspace.WorktreeRegistrar;
import com.holdmyspot.cat.common.optimizer.workspace.test.PlainWorktreeLinks;
import com.holdmyspot.cat.common.release.fakes.test.FakeRelease;
import com.holdmyspot.cat.common.runner.ArchiveLinkTarget;
import com.holdmyspot.cat.common.runner.CopyProgress;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HookComparisonRequest;
import com.holdmyspot.cat.common.runner.HookComparisonResult;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.NestedSessionReceipt;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.ResultsCopy;
import com.holdmyspot.cat.common.runner.RuntimeBinding;
import com.holdmyspot.cat.common.runner.SandboxCheckClient;
import com.holdmyspot.cat.common.runner.SandboxStatusCli;
import com.holdmyspot.cat.common.runner.SandboxStatusClient;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestCli;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.WorktreeRequest;
import com.holdmyspot.cat.common.runner.WorktreeRequestClient;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.runner.launcher.ProcessIdentity;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.launcher.test.FakeParentPolicySource;
import com.holdmyspot.cat.common.runner.launcher.test.FakeProcessTable;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.login.CodexLoginSource;
import com.holdmyspot.cat.common.runner.policy.CheckedProgramFile;
import com.holdmyspot.cat.common.runner.policy.ChildNeedsReport;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyBoundFile;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WithheldRequestsReasonFile;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import com.holdmyspot.cat.common.test.ExitedProcess;
import com.holdmyspot.cat.common.test.RelativePathEntries;
import com.sun.management.HotSpotDiagnosticMXBean;
import com.sun.management.HotSpotDiagnosticMXBean.ThreadDumpFormat;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.lang.management.ManagementFactory;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the request server that a harness session's agent starts outside the session's sandbox.
 */
public final class RequestServerTest
{
	private static final String SESSION_ID = "0f8fad5b-d9cb-469f-a165-70867728950e";
	private static final String MODEL_HOST = "model.example";
	private static final Duration WAIT = Duration.ofSeconds(20);

	/**
	 * Verifies that the server refuses any argument, because its sandbox exception matches only its bare path.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesArguments() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			StringWriter errors = new StringWriter();
			int status = RequestServer.serve(new String[]{"--project", "elsewhere"}, fixture.host(),
				new PrintWriter(errors, true));
			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains("takes no arguments").
				contains(RequestServer.program(fixture.plugin).toString());
		}
	}

	/**
	 * Verifies that the launcher of the request server is {@code bin/request-server.cmd} on Windows, which runs
	 * batch launchers only, and {@code bin/request-server} elsewhere.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void namesLauncherByPlatform() throws IOException
	{
		// Requirement: R-I36
		try (Fixture fixture = new Fixture())
		{
			requireThat(RequestServer.program(fixture.plugin, Platform.WINDOWS_X64), "windows").
				isEqualTo(fixture.plugin.resolve("bin").resolve("request-server.cmd"));
			requireThat(RequestServer.program(fixture.plugin, Platform.WINDOWS_ARM64), "windowsArm").
				isEqualTo(fixture.plugin.resolve("bin").resolve("request-server.cmd"));
			requireThat(RequestServer.program(fixture.plugin, Platform.LINUX_X64), "linux").
				isEqualTo(fixture.plugin.resolve("bin").resolve("request-server"));
			requireThat(RequestServer.program(fixture.plugin, Platform.MACOS_ARM64), "macos").
				isEqualTo(fixture.plugin.resolve("bin").resolve("request-server"));
		}
	}

	/**
	 * Verifies that the server's refusal of an argument names the launcher that its platform runs.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void argumentRefusalNamesLauncher() throws IOException
	{
		// Requirement: R-I36
		try (Fixture fixture = new Fixture())
		{
			fixture.platform = Platform.WINDOWS_X64;
			StringWriter errors = new StringWriter();

			int status = RequestServer.serve(new String[]{"--project", "elsewhere"}, fixture.host(),
				new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").
				contains(fixture.plugin.resolve("bin").resolve("request-server.cmd").toString());
		}
	}

	/**
	 * Verifies that the reason that a client gives when no request server serves its session, and the reason that a
	 * command of the optimization worktrees gives, name the launcher that their platform runs, whether the client is
	 * in the installed plugin or in another copy.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void missingServerReasonsNameLauncher() throws IOException
	{
		// Requirement: R-I36
		try (Fixture fixture = new Fixture())
		{
			Path other = Files.createDirectories(fixture.root.resolve("other-plugin"));
			String windows = fixture.plugin.resolve("bin").resolve("request-server.cmd").toString();
			String posix = fixture.plugin.resolve("bin").resolve("request-server").toString();

			for (Path client : List.of(fixture.plugin, other))
			{
				List<String> reasons = List.of(
					RequestServer.missingServer(client, fixture.installed, Platform.WINDOWS_X64),
					RequestServer.missingWorktreeServer(client, fixture.installed, Platform.WINDOWS_X64));
				for (String reason : reasons)
					requireThat(reason, "windowsReason").contains(windows);
				reasons = List.of(
					RequestServer.missingServer(client, fixture.installed, Platform.LINUX_X64),
					RequestServer.missingWorktreeServer(client, fixture.installed, Platform.LINUX_X64));
				for (String reason : reasons)
				{
					requireThat(reason, "posixReason").contains(posix + ". ").doesNotContain(".cmd");
				}
			}
		}
	}

	/**
	 * Verifies that the server refuses with the reason that its plugin's host gives, such as that its process belongs
	 * to a nested session's harness session.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWhenHostRefuses() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			String reason = "this command runs in a nested session, and no request server serves such a session";
			fixture.hostRefusal = Optional.of(reason);
			requireThat(fixture.refusal(), "refusal").isEqualTo(reason + "\n");
		}
	}

	/**
	 * Verifies that a server that the other harness's session runs names the plugin to use.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesOtherHarness() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.running = Set.of("codex");
			requireThat(fixture.refusal(), "refusal").contains("Run the request server of CAT's Codex plugin instead");
		}
	}

	/**
	 * Verifies that a server that no harness session runs is refused, because it has no session to serve.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWithoutHarness() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.running = Set.of();
			requireThat(fixture.refusal(), "refusal").contains("no harness session runs it");
		}
	}

	/**
	 * Verifies that a server that runs inside the session's sandbox, where it cannot write its plugin's folder,
	 * refuses with the cause that the plugin gives.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesInsideSandbox() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			TemporaryDirectories.deleteRecursively(fixture.plugin);
			requireThat(fixture.refusal(), "refusal").isEqualTo("the session runs the server inside its sandbox\n");
		}
	}

	/**
	 * Verifies that a server refuses a session that its sources do not identify.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesUnidentifiedSession() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.sessionRefusal = Optional.of(new PolicyRefusal("no transcript has the session's identifier",
				"Start a new session"));
			requireThat(fixture.refusal(), "refusal").contains("no transcript has the session's identifier");
		}
	}

	/**
	 * Verifies that a server refuses a session whose commands could write its transcript, from which the server
	 * takes the session's project folder.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWritableTranscript() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.policy.allow(fixture.policy(List.of(fixture.project, fixture.transcript.getParent())));
			requireThat(fixture.refusal(), "refusal").contains(fixture.transcript.toString());
		}
	}

	/**
	 * Verifies that a server refuses a session whose commands could write the plugin that holds it, from which the
	 * server's own code and the runners that it starts are read.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWritablePlugin() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.policy.allow(fixture.policy(List.of(fixture.project, fixture.plugin)));
			requireThat(fixture.refusal(), "refusal").contains(fixture.plugin.toString());
		}
	}

	/**
	 * Verifies that a server whose plugin folder is writable and is not the installed plugin's refuses with a reason
	 * that says to run the installed plugin's launcher, not to remove from the sandbox's writable paths a folder that
	 * may lie inside the project.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWritableCopyNotInstalled() throws IOException
	{
		// Requirement: R-I11
		try (Fixture fixture = new Fixture())
		{
			Path installed = fixture.root.resolve("installed");
			fixture.installed = List.of(installed);
			fixture.policy.allow(fixture.policy(List.of(fixture.project, fixture.plugin)));

			String refusal = fixture.refusal();

			requireThat(refusal, "refusal").contains("the session's sandbox lets its commands write " +
					fixture.plugin).contains("Run the launcher of the installed plugin, " + installed).
				doesNotContain("Remove " + fixture.plugin);
		}
	}

	/**
	 * Verifies that a server whose plugin folder is writable, when no plugin is installed, refuses with a reason that
	 * says to install CAT.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWritableCopyWithNoInstall() throws IOException
	{
		// Requirement: R-I11
		try (Fixture fixture = new Fixture())
		{
			fixture.installed = List.of();
			fixture.policy.allow(fixture.policy(List.of(fixture.project, fixture.plugin)));

			String refusal = fixture.refusal();

			requireThat(refusal, "refusal").contains("Install CAT").doesNotContain("Remove " + fixture.plugin);
		}
	}

	/**
	 * Verifies that a writable transcript, and a writable installed plugin, keep the reason that names the path to
	 * remove from the sandbox's writable paths, even when the server's own plugin is not the installed one.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keepsRemovalAdvice() throws IOException
	{
		// Requirement: R-I11
		try (Fixture fixture = new Fixture())
		{
			fixture.policy.allow(fixture.policy(List.of(fixture.project, fixture.transcript.getParent())));
			requireThat(fixture.refusal(), "transcriptRefusal").contains("Remove " + fixture.transcript +
				" from the paths that the session's sandbox lets its commands write");
		}
		try (Fixture fixture = new Fixture())
		{
			fixture.policy.allow(fixture.policy(List.of(fixture.project, fixture.plugin)));
			requireThat(fixture.refusal(), "installedRefusal").contains("Remove " + fixture.plugin +
				" from the paths that the session's sandbox lets its commands write");
		}
	}

	/**
	 * Verifies that a server refuses a session whose policy it cannot read.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesUnreadablePolicy() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.policy.failReading(new IOException("the settings are malformed"));
			requireThat(fixture.refusal(), "refusal").contains("sandbox policy").contains("the settings are malformed");
		}
	}

	/**
	 * Verifies that a second server for a session that a server already serves ends without serving it, and leaves the
	 * requests that the serving server took as they are: unanswered, with their archives in place.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesSecondServer() throws IOException
	{
		// Requirement: R-I255
		try (Fixture fixture = new Fixture())
		{
			Path directory = fixture.sessionDirectory();
			Path requests = Files.createDirectories(directory.resolve(RequestServer.REQUESTS));
			String taken = UUID.randomUUID().toString();
			Path response = Files.createDirectories(directory.resolve("responses").resolve(taken)).
				resolve("response.json");
			Path archive = Files.writeString(requests.resolve(taken + ".tar"), "archive bytes");
			try (FileChannel channel = FileChannel.open(directory.resolve(RequestServer.LOCK_FILE),
				StandardOpenOption.CREATE, StandardOpenOption.WRITE);
			     FileLock _ = channel.lock())
			{
				fixture.pause = () ->
				{
				};
				requireThat(fixture.refusal(), "refusal").contains("Another request server already serves");
				requireThat(Files.exists(response), "responseExists").isFalse();
				requireThat(Files.exists(archive), "archiveExists").isTrue();
			}
		}
	}

	/**
	 * Verifies that the server shows what its session's policy source tells about the harness's version before it says
	 * that it serves the session, so that a reader who waits for that line has the notice.
	 *
	 * @throws IOException          if the fixture cannot be created or the server cannot serve
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void printsVersionNotice() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.policy.noticeVersion("CAT has not scanned version 9.9 of the session's harness.");
			try (Fixture.Running server = fixture.start())
			{
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);

				String errors = server.errors().toString().replace(System.lineSeparator(), "\n");
				requireThat(errors, "errors").contains("""
					CAT has not scanned version 9.9 of the session's harness.
					The request server serves this""");
			}
		}
	}

	/**
	 * Verifies that the server prints once a difference that a reading of its session's policy detects after the
	 * server has said that it serves the session.
	 *
	 * @throws IOException          if the fixture cannot be created or the server cannot serve
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void printsLaterDifferenceOnce() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			String difference = "CAT detected another difference: the setting is new.";
			try (Fixture.Running server = fixture.start())
			{
				fixture.policy.detectDifference(difference);
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);

				List<String> lines = server.errors().toString().lines().toList();
				requireThat(Collections.frequency(lines, difference), "times").isEqualTo(1);
			}
		}
	}

	/**
	 * Verifies that the server serves its session when the harness's version cannot be checked, and says that it was
	 * not checked and why.
	 *
	 * @throws IOException          if the fixture cannot be created or the server cannot serve
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void servesWhenVersionCheckFails() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.policy.refuseVersionNotice(new PolicyRefusal("the session cannot be identified",
				"Start a new session"));
			try (Fixture.Running server = fixture.start())
			{
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);

				requireThat(server.errors().toString(), "errors").contains("CAT could not check the version").
					contains("the session cannot be identified").contains("The request server serves this");
			}
		}
	}

	/**
	 * Verifies that the server serves a launch that a client packs into the session's requests: the requested session
	 * starts in a nested session of its own, bounded by the intersection of the session's policy and what the new session
	 * needs, and the server removes that run once it has answered, leaving the client the response.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void servesWithinBound() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			AtomicReference<List<String>> started = new AtomicReference<>();
			AtomicReference<List<String>> copied = new AtomicReference<>();
			AtomicReference<ChildPolicy> bounds = new AtomicReference<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				started.set(arguments);
				bounds.set(bound(fixture, arguments));
				Path copy = Path.of(option(arguments, "--project"));
				try (Stream<Path> paths = Files.walk(copy))
				{
					copied.set(paths.map(path -> copy.relativize(path).toString().replace('\\', '/')).sorted().
						toList());
				}
				Files.writeString(Path.of(option(arguments, "--output")), "{\"type\":\"turn_completed\"}\n");
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
				child.set(process);
				return process;
			};
			try (Fixture.Running server = fixture.start())
			{
				ByteArrayOutputStream output = new ByteArrayOutputStream();
				StringWriter errors = new StringWriter();
				int status = SessionRequestForwarder.forward("claude", new String[]{"--project",
						fixture.project.toString(), "--model", "haiku", "--effort", "low"},
					new StringReader("{\"type\":\"turn\",\"prompt\":\"hello\"}\n{\"type\":\"complete\"}\n"),
					server.requests(), server.pause(), output, new PrintWriter(errors, true));
				requireThat(status, "status").withContext(errors, "errors").isEqualTo(0);

				List<String> arguments = started.get();
				Path resultsFolder = Path.of(option(arguments, "--results"));
				requireThat(resultsFolder.startsWith(fixture.sessionDirectory()), "inSessionDirectory").isTrue();
				ChildPolicy bound = bounds.get();
				requireThat(bound.writeRoots(), "writeRoots").isEqualTo(List.of(resultsFolder));
				requireThat(bound.hosts(), "hosts").isEqualTo(Set.of(MODEL_HOST));
				requireThat(awaitEmptied(resultsFolder), "resultsFolderHoldsFiles").isFalse();
				requireThat(Files.isDirectory(resultsFolder), "resultsFolderKept").isTrue();
				requireThat(copied.get(), "copied").contains("README.md").contains(".cat/sessions/" + SESSION_ID).
					doesNotContain(".cat/sessions/" + SESSION_ID + "/" + RequestServer.REQUESTS).
					doesNotContain(".cat/sessions/" + SESSION_ID + "/responses").
					doesNotContain(".cat/sessions/" + SESSION_ID + "/" + RequestServer.LOCK_FILE);
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the server starts one login service for its session, gives each runner that it starts the
	 * service's address and key and no request or response file holds them, gives the service the policy of the
	 * session's main thread even when a thread of the session runs the server, and closes the service when it ends.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	// The server closes the service that it started
	@SuppressWarnings("PMD.CloseResource")
	@Test(timeOut = 60_000)
	public void givesLoginServiceToRunners() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path threadFolder = Files.createDirectories(fixture.project.resolve("thread"));
			fixture.askingThread = Optional.of("thread-1");
			fixture.policy.allowThread("thread-1", fixture.policy(List.of(threadFolder)));
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
				child.set(process);
				return process;
			};
			CodexLoginService service;
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest());
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");

				requireThat(fixture.loginServices.size(), "loginServices").isEqualTo(1);
				service = fixture.loginServices.getFirst();
				requireThat(fixture.runnerVariables, "runnerVariables").isNotEmpty();
				for (Map<String, String> variables : fixture.runnerVariables)
					requireThat(variables, "variables").isEqualTo(service.runnerVariables(List.of(ParentPolicy.UNSANDBOXED)));
				requireThat(Files.exists(service.socket()), "socketExists").isTrue();
				requireThat(fixture.topLevels.getFirst().read().writeRoots(), "topLevelWriteRoots").
					isEqualTo(List.of(fixture.project));
				// A later reading that lets the session write less does not hide what an earlier one let it change
				fixture.policy.allow(fixture.policy(List.of(threadFolder)));
				requireThat(fixture.topLevels.getFirst().readings().stream().map(ParentPolicy::writeRoots).toList(),
					"readingWriteRoots").contains(List.of(fixture.project)).contains(List.of(threadFolder));
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
			// The server's files are read once it has ended: while it runs, it replaces some through temporary files
			// and locks others, which Windows then refuses to let another handle read
			List<String> secrets = List.copyOf(service.runnerVariables(List.of(ParentPolicy.UNSANDBOXED)).values());
			List<Path> files;
			try (Stream<Path> paths = Files.walk(fixture.sessionDirectory()))
			{
				files = paths.filter(Files::isRegularFile).toList();
			}
			for (Path file : files)
			{
				String content = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
				for (String secret : secrets)
					requireThat(content.contains(secret), "holdsServiceVariable").withContext(file, "file").isFalse();
			}
			requireThat(Files.exists(service.socket()), "socketRemains").isFalse();
		}
	}

	/**
	 * Verifies that the server gives its login service, as the first folder in which to create the service's folder,
	 * the harness's configuration folder, which no reading of the session's policy lets its commands write.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void keepsLoginServiceOutsideSessionWrites() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.launch(fixture.manifest());

			requireThat(fixture.loginParents.size(), "loginParents.size()").isEqualTo(1);
			Path parent = fixture.loginParents.getFirst();
			for (ParentPolicy reading : fixture.topLevels.getFirst().readings())
				requireThat(reading.mayWrite(parent), "mayWrite").withContext(parent, "parent").isFalse();
			requireThat(parent, "parent").isEqualTo(fixture.configuration);
		}
	}

	/**
	 * Verifies that a server whose session's commands may write every folder in which its login service could create
	 * its folder creates none, still serves a session that needs no login service, and gives each runner no address or
	 * key but the reason, which names each rejected folder.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesWhenSessionMayWriteEveryParent() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path configuration = fixture.shortFolder();
			Path fallback = fixture.shortFolder();
			fixture.configuration = configuration;
			fixture.loginFallback = fallback;
			fixture.policy.allow(fixture.policy(List.of(fixture.project, configuration, fallback)));

			fixture.launch(fixture.manifest());

			requireThat(fixture.runnerVariables, "runnerVariables").isNotEmpty();
			for (Map<String, String> variables : fixture.runnerVariables)
			{
				requireThat(variables.get(CodexLoginService.SOCKET_VARIABLE), "socket").isEmpty();
				requireThat(variables.get(CodexLoginService.KEY_VARIABLE), "key").isEmpty();
				requireThat(variables.get(CodexLoginService.UNAVAILABLE_VARIABLE), "reason").
					contains(configuration.toString()).contains(fallback.toString()).
					contains("the session's sandbox lets its commands write");
			}
			for (Path folder : List.of(configuration, fallback))
			{
				try (Stream<Path> entries = Files.list(folder))
				{
					requireThat(entries.map(entry -> entry.getFileName().toString()).
						filter(name -> name.startsWith("login-")).toList(), "loginFolders").withContext(folder, "folder").
						isEmpty();
				}
			}
		}
	}

	/**
	 * Verifies that once the session's settings let its commands write the folder that holds the login service's folder,
	 * the server gives the runners of later launches no address or key but the reason, which names that folder.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesLaunchOnceLoginParentIsWritable() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path configuration = fixture.shortFolder();
			fixture.configuration = configuration;
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
				child.set(process);
				return process;
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest());
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");
				requireThat(fixture.runnerVariables.getLast().get(CodexLoginService.SOCKET_VARIABLE), "socket").
					isNotEmpty();

				fixture.policy.allow(fixture.policy(List.of(fixture.project, configuration)));
				response = server.request("1b7c8f3e-1d2a-4c5b-9e6f-7a8b9c0d1e2f", fixture.manifest());
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");

				Map<String, String> variables = fixture.runnerVariables.getLast();
				requireThat(variables.get(CodexLoginService.SOCKET_VARIABLE), "socket").isEmpty();
				requireThat(variables.get(CodexLoginService.KEY_VARIABLE), "key").isEmpty();
				requireThat(variables.get(CodexLoginService.UNAVAILABLE_VARIABLE), "reason").
					contains(configuration.toString()).contains("the session's sandbox lets its commands write");
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that when the policy of the thread that asks for a launch lets its commands write the folder that holds
	 * the login service's folder, and the policy of the session's main thread does not, the server gives the launch's
	 * runner no address or key but the reason, which names that folder.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesLaunchWhenThreadMayWriteParent() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path configuration = fixture.shortFolder();
			fixture.configuration = configuration;
			fixture.askingThread = Optional.of("thread-1");
			fixture.policy.allowThread("thread-1", fixture.policy(List.of(fixture.project, configuration)));

			fixture.launch(fixture.manifest());

			requireThat(fixture.runnerVariables, "runnerVariables").isNotEmpty();
			for (Map<String, String> variables : fixture.runnerVariables)
			{
				requireThat(variables.get(CodexLoginService.SOCKET_VARIABLE), "socket").isEmpty();
				requireThat(variables.get(CodexLoginService.KEY_VARIABLE), "key").isEmpty();
				requireThat(variables.get(CodexLoginService.UNAVAILABLE_VARIABLE), "reason").
					contains(configuration.toString()).contains("the session's sandbox lets its commands write");
			}
		}
	}

	/**
	 * Verifies that the server passes the program that its check found to the runner that it starts, which then starts
	 * that file.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void givesRunnerCheckedProgram() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path program = fixture.root.resolve("program");
			fixture.programCheck = _ -> Optional.of(program);
			var started = new AtomicReference<Optional<Path>>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				started.set(CheckedProgramFile.read(arguments.toArray(String[]::new)));
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
				child.set(process);
				return process;
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest());
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");
				requireThat(started.get(), "started").isEqualTo(Optional.of(program));
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the server tells the runner that it starts the SHA-256 digest of the bytes of the child limits file
	 * and of the checked program file that it wrote for that runner.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void statesDigestsOfRunnerFiles() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.programCheck = _ -> Optional.of(fixture.root.resolve("program"));
			var started = new AtomicReference<List<String>>();
			var written = new CopyOnWriteArrayList<String>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				started.set(List.copyOf(arguments));
				for (String name : List.of(PolicyBoundFile.OPTION, CheckedProgramFile.OPTION))
					written.add(Sha256.of(Files.readAllBytes(Path.of(option(arguments, name)))).hex());
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
				child.set(process);
				return process;
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest());
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");
				requireThat(option(started.get(), PolicyBoundFile.OPTION + "-sha256"), "boundDigest").
					isEqualTo(written.get(0));
				requireThat(option(started.get(), CheckedProgramFile.OPTION + "-sha256"), "programDigest").
					isEqualTo(written.get(1));
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that a launch sent to a server that has ended fails within the test's time limit instead of waiting
	 * for an answer that never comes, so that a server that stops early fails its test rather than hanging the build.
	 *
	 * @throws IOException          if the fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void failsLaunchToEndedServer() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.child = _ ->
			{
				throw new AssertionError("The ended server started a session");
			};
			try (Fixture.Running server = fixture.start())
			{
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
				IOException failure = null;
				try
				{
					SessionRequestForwarder.forward("claude", new String[]{"--project", fixture.project.toString(),
							"--model", "haiku", "--effort", "low"},
						new StringReader("{\"type\":\"turn\",\"prompt\":\"hello\"}\n{\"type\":\"complete\"}\n"),
						server.requests(), server.pause(), OutputStream.nullOutputStream(),
						new PrintWriter(new StringWriter(), true));
				}
				catch (IOException e)
				{
					failure = e;
				}
				requireThat(failure, "failure").isNotNull();
				requireThat(failure.getMessage(), "message").contains("The server ended");
			}
		}
	}

	/**
	 * Verifies that a launch that resumes a harness session that another session of the project interrupted is refused
	 * with status 2 and a reason that names the session that can resume it.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesResumeOfAnotherSession() throws IOException, InterruptedException
	{
		// Requirement: R-I12
		try (Fixture fixture = new Fixture())
		{
			String other = "6a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d";
			String harnessSession = "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90";
			Path slot = fixture.project.resolve(".cat/sessions").resolve(other).resolve("slots").resolve("d1");
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(), slot, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			manager.recordHarnessSession(manager.create("claude"), harnessSession);
			fixture.child = _ ->
			{
				throw new AssertionError("The refused launch started a session");
			};
			try (Fixture.Running server = fixture.start())
			{
				StringWriter errors = new StringWriter();
				int status = SessionRequestForwarder.forward("claude", new String[]{RunnerArguments.RESUME_OPTION,
						harnessSession, "--model", "haiku", "--effort", "low"},
					new StringReader("{\"type\":\"turn\",\"prompt\":\"again\"}\n{\"type\":\"complete\"}\n"),
					server.requests(), server.pause(), OutputStream.nullOutputStream(), new PrintWriter(errors, true));
				requireThat(status, "status").withContext(errors, "errors").
					isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
				requireThat(errors.toString(), "errors").contains(other);
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the paths that a request's launch names with {@code --deny-read} reach the runner that the server
	 * starts as {@code --deny-read}, the paths that it names with {@code --cat-deny-read} reach it as
	 * {@code --cat-deny-read}, and the folders that the server chose, which hold the responses, as
	 * {@code --cat-folder-deny-read}.
	 *
	 * @throws IOException if the fixture cannot be created or the request cannot be served
	 */
	@Test(timeOut = 60_000)
	public void keepsRequestDenialKindsApart() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path heldOut = Files.createDirectories(fixture.root.resolve("held-out")).toRealPath();
			Path hostProject = Files.createDirectories(fixture.root.resolve("host-project")).toRealPath();
			Child child = slotChild(fixture, new CopyOnWriteArrayList<>());
			AtomicReference<List<String>> started = new AtomicReference<>();
			fixture.child = arguments ->
			{
				started.set(List.copyOf(arguments));
				return child.start(arguments);
			};
			Path resultsFolder = fixture.root.resolve("optimizer-nested-sessions");
			Path ownArtifact = Files.createDirectories(fixture.root.resolve("artifact"));
			try (Fixture.Running server = fixture.start())
			{
				SessionRequestForwarder.serve(SessionRequestForwarder.Route.SERVER, "The prompt optimizer", "claude",
					ownArtifact, List.of("--project", fixture.project.toString(), "--results", resultsFolder.toString(),
						"--model", "haiku", "--effort", "low", "--deny-read", heldOut.toString(),
						RunnerArguments.CAT_DENY_READ_OPTION, hostProject.toString()),
					new StringReader("{\"type\":\"complete\"}\n"), new StringWriter(), server.requests(),
					server.pause());
			}

			List<String> arguments = started.get();
			requireThat(values(arguments, "--deny-read"), "denied").withContext(arguments, "arguments").
				isEqualTo(List.of(heldOut));
			requireThat(values(arguments, RunnerArguments.CAT_DENY_READ_OPTION), "catDenied").
				withContext(arguments, "arguments").isEqualTo(List.of(hostProject));
			requireThat(covers(values(arguments, RunnerArguments.CAT_FOLDER_DENY_READ_OPTION),
				fixture.sessionDirectory().resolve("responses")), "deniesResponses").
				withContext(arguments, "arguments").isTrue();
		}
	}

	/**
	 * Verifies that the server of a session whose project it reaches through a link passes the runner the real paths of
	 * the folders that it chooses, as the runner refuses a folder that leads elsewhere than the path that names it.
	 *
	 * @throws IOException if the fixture cannot be created or the request cannot be served
	 */
	@Test(timeOut = 60_000)
	public void passesRealFoldersThroughLinkedProject() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path realProject = fixture.project;
			// The server reaches its session directory, in the project, through the link
			fixture.project = Files.createSymbolicLink(fixture.root.resolve("project-link"), realProject);
			fixture.policy = new FakeParentPolicySource("Claude Code", fixture.policy(List.of(fixture.project)));
			Child child = slotChild(fixture, new CopyOnWriteArrayList<>());
			List<Path> chosen = new CopyOnWriteArrayList<>();
			List<Path> real = new CopyOnWriteArrayList<>();
			fixture.child = arguments ->
			{
				chosen.addAll(values(arguments, "--results"));
				chosen.addAll(values(arguments, RunnerArguments.CAT_FOLDER_DENY_READ_OPTION));
				for (Path folder : chosen)
					real.add(folder.toRealPath());
				return child.start(arguments);
			};
			Path ownArtifact = Files.createDirectories(fixture.root.resolve("artifact"));
			try (Fixture.Running server = fixture.start())
			{
				SessionRequestForwarder.serve(SessionRequestForwarder.Route.SERVER, "The test", "claude", ownArtifact,
					List.of("--project", realProject.toString(), "--results",
						fixture.root.resolve("requester-results").toString(), "--model", "haiku", "--effort", "low"),
					new StringReader("{\"type\":\"complete\"}\n"), new StringWriter(), server.requests(),
					server.pause());
			}

			requireThat(chosen.size(), "chosenCount").isGreaterThanOrEqualTo(2);
			requireThat(chosen, "chosen").isEqualTo(real);
		}
	}

	/**
	 * Verifies that a requested session of a sandboxed session is denied the responses of every request, so it cannot
	 * read the copy of a file, such as a key file, that another request's inputs hold, and that resuming a session
	 * still completes and denies them too.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void deniesInputsOfOtherRequests() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.policy.allow(fixture.policy(List.of(fixture.project)));
			var started = new CopyOnWriteArrayList<List<String>>();
			AtomicReference<String> interrupted = new AtomicReference<>();
			AtomicReference<NestedSession> retained = new AtomicReference<>();
			fixture.child = arguments ->
			{
				started.add(List.copyOf(arguments));
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				if (started.size() == 1)
				{
					// The first session ends without completing its turns, so it can be resumed
					NestedSessionManager manager = new NestedSessionManager(new FileLocks(),
						Path.of(option(arguments, "--results")), Clock.systemUTC(), Yielding.fileReplacer()).
						withFixedSlotId(option(arguments, "--slot-id"));
					String sessionId = UUID.randomUUID().toString();
					NestedSession nestedSession = manager.create("claude");
					Files.createDirectories(nestedSession.directory().resolve("project"));
					manager.recordHarnessSession(nestedSession, sessionId);
					retained.set(nestedSession);
					interrupted.set(sessionId);
				}
				else if (started.size() == 3)
				{
					// The server reads the receipt of a resumed session, whose directory it hands on
					Path output = Files.writeString(Path.of(option(arguments, "--output")), "");
					NestedSessionReceipt.write(fixture.json, Yielding.fileReplacer(), Path.of(option(arguments, "--receipt")),
						retained.get(), output, List.of());
				}
				AtomicReference<FakeHarnessCli> process = new AtomicReference<>();
				process.set(new FakeHarnessCli(exitOnCompleteRecord(fixture.json, process)));
				return process.get();
			};
			try (Fixture.Running server = fixture.start())
			{
				String firstId = "1a7c8f3e-1d2a-4c5b-9e6f-7a8b9c0d1e2f";
				server.request(firstId, fixture.manifest());
				Path firstCopy = fixture.sessionDirectory().resolve("responses").resolve(firstId).
					resolve("inputs/project/marker");
				requireThat(firstCopy, "firstCopy").isRegularFile();

				JsonNode second = server.request("2a7c8f3e-1d2a-4c5b-9e6f-7a8b9c0d1e2f", fixture.manifest());
				requireThat(second.path("status").asString(), "secondStatus").withContext(second, "response").
					isEqualTo("completed");
				requireThat(covers(values(started.get(1), RunnerArguments.CAT_FOLDER_DENY_READ_OPTION), firstCopy),
					"secondDeniesFirstCopy").
					withContext(started.get(1), "arguments").isTrue();

				ObjectNode request = fixture.manifest().put("resume", interrupted.get());
				request.remove("project");
				JsonNode resumed = server.request("3a7c8f3e-1d2a-4c5b-9e6f-7a8b9c0d1e2f", request);
				requireThat(resumed.path("status").asString(), "resumedStatus").withContext(resumed, "response").
					isEqualTo("completed");
				requireThat(covers(values(started.get(2), RunnerArguments.CAT_FOLDER_DENY_READ_OPTION), firstCopy),
					"resumeDeniesFirstCopy").withContext(started.get(2), "arguments").isTrue();
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that a session's request server refuses a request that resumes a session and asks to leave out ignored
	 * files, because the session's start copied the project and fixed that choice.
	 *
	 * @throws IOException if the fixture cannot be created or a request cannot be served
	 */
	@Test(timeOut = 60_000)
	public void refusesSkipGitignoredOnResume() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.child = _ ->
			{
				throw new AssertionError("The refused request started a session");
			};
			try (Fixture.Running server = fixture.startForRequest())
			{
				ObjectNode request = fixture.manifest().put("resume", "5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90").
					put("skip_gitignored", true);
				request.remove("project");

				JsonNode response = server.request(request);

				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("may not choose skip_gitignored");
			}
		}
	}

	/**
	 * Verifies that a server that a thread of the session runs bounds each request by that thread's policy, not the
	 * session's: a thread that may not reach the model's host has its request refused, naming the entry to add.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void boundsByAskingThread() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.askingThread = Optional.of("thread-1");
			fixture.policy.allowThread("thread-1", new ParentPolicy(true, List.of(fixture.project), List.of(),
				List.of(), List.of(), HostAccess.listed(Set.of()), false, List.of()));
			fixture.child = _ ->
			{
				throw new AssertionError("The server started a session that the thread's policy refuses");
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest());
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains(MODEL_HOST);
			}
		}
	}

	/**
	 * Verifies that the server tells the runner of a session that a sandboxed session requests which folder is the
	 * requesting session's project, so that the runner can compare the project files of the two.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void namesSandboxedRequester() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			StartedRunner started = fixture.launch(fixture.manifest());

			requireThat(option(started.arguments(), RunnerArguments.SANDBOXED_REQUESTER_PROJECT_OPTION),
				"requesterProject").isEqualTo(fixture.project.toString());
		}
	}

	/**
	 * Verifies that the server names no requesting project to the runner of a session that a session without a command
	 * sandbox requests, so that the runner does not restrict that session's project files.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void namesNoUnsandboxedRequester() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.policy.allow(ParentPolicy.UNSANDBOXED);

			StartedRunner started = fixture.launch(fixture.manifest());

			requireThat(started.arguments(), "arguments").
				doesNotContain(RunnerArguments.SANDBOXED_REQUESTER_PROJECT_OPTION);
		}
	}

	/**
	 * Verifies that a session of the server's own harness that may request sessions receives the checked {@code codex}
	 * program, with which it can start a {@code codex} session, when the parent's commands can write neither that
	 * program nor the Codex runner.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void givesChildCheckedCodexProgram() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.installPeer();
			Path program = fixture.installCodexProgram(fixture.root.resolve("tools"));

			StartedRunner started = fixture.launch(fixture.manifest().put("session_requests", 3).put("request_depth", 2));

			requireThat(option(started.arguments(), "--session-requests"), "sessionRequests").isEqualTo("3");
			requireThat(option(started.arguments(), "--request-depth"), "requestDepth").isEqualTo("2");
			requireThat(started.program(), "program").isEqualTo(Optional.of(program.toRealPath()));
			requireThat(started.withheldReason(), "withheldReason").isEqualTo(Optional.empty());
		}
	}

	/**
	 * Returns where the {@code codex} program is, relative to the fixture's folder, and whether the parent's commands
	 * can write the Codex runner's runtime, for each way in which they can change what a {@code codex} session runs.
	 *
	 * @return the cases
	 */
	@DataProvider
	public Object[][] codexThatParentCanWrite()
	{
		return new Object[][]{{"project/tools", false}, {"tools", true}};
	}

	/**
	 * Verifies that a session of the server's own harness starts without the permission to request sessions when the
	 * parent's commands can write the {@code codex} program or the Codex runner, and that its runner is told why.
	 *
	 * @param programFolder  the folder of the {@code codex} program, relative to the fixture's folder
	 * @param writableRunner indicates whether the parent's commands can write the Codex runner's runtime
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000, dataProvider = "codexThatParentCanWrite")
	public void withholdsSessionRequestsForWritableCodex(String programFolder, boolean writableRunner)
		throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path runtime = fixture.installPeer();
			fixture.installCodexProgram(fixture.root.resolve(programFolder));
			if (writableRunner)
				fixture.policy.allow(fixture.policy(List.of(fixture.project, runtime.resolve("bin"))));

			StartedRunner started = fixture.launch(fixture.manifest().put("session_requests", 3).put("request_depth", 2));

			requireThat(started.arguments(), "arguments").doesNotContain("--session-requests").
				doesNotContain("--request-depth");
			requireThat(started.program(), "program").isEqualTo(Optional.empty());
			String reason = started.withheldReason().orElseThrow();
			requireThat(reason, "reason").contains("CAT withheld the session requests").
				contains("lets its commands write");
			requireThat(SessionRequestAccess.isNoRequestsReason(reason), "isNoRequestsReason").isTrue();
		}
	}

	/**
	 * Verifies that a session of the server's own harness keeps the permission to request sessions, without a
	 * {@code codex} program, when the Codex CAT plugin is not installed, so that no {@code codex} session can be
	 * checked.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void keepsSessionRequestsWithoutCodex() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.peerInstalled = false;

			StartedRunner started = fixture.launch(fixture.manifest().put("session_requests", 3));

			requireThat(option(started.arguments(), "--session-requests"), "sessionRequests").isEqualTo("3");
			requireThat(started.program(), "program").isEqualTo(Optional.empty());
			requireThat(started.withheldReason(), "withheldReason").isEqualTo(Optional.empty());
		}
	}

	/**
	 * Verifies that a request for a session of the server's own harness is refused, with no runner started, when the
	 * check of the harness program that the selected runner starts refuses.
	 *
	 * @throws IOException if the fixture cannot be created or a request cannot be served
	 */
	@Test(timeOut = 60_000)
	public void refusesOwnHarnessProgram() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.programCheck = _ ->
			{
				throw new PolicyRefusal("the harness program is writable", "Remove the grant");
			};
			fixture.child = _ -> new ExitedProcess(new ProcessBuilder(), 1, "", "");
			try (Fixture.Running server = fixture.startForRequest())
			{
				JsonNode response = server.request(fixture.manifest());
				requireThat(fixture.needsCalls.get(), "needsCalls").withContext(response, "response").isEqualTo(0);
				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("the harness program is writable");
			}
		}
	}

	/**
	 * Verifies that a writable directory in the installed peer prevents the broker from starting its runner.
	 *
	 * @throws IOException if the fixture cannot be created or a request cannot be served
	 */
	@Test(timeOut = 60_000)
	public void refusesWritablePeerBeforeProbe() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path peer = Files.createDirectory(fixture.root.resolve("peer"));
			Path writable = Files.createDirectories(peer.resolve("bin/runtime/modules"));
			fixture.peer = Optional.of(peer);
			fixture.policy.allow(fixture.policy(List.of(fixture.project, writable)));
			fixture.child = _ -> new ExitedProcess(new ProcessBuilder(), 1, "", "");
			try (Fixture.Running server = fixture.startForRequest())
			{
				JsonNode response = server.request(fixture.manifest().put("harness", "codex"));
				requireThat(fixture.needsCalls.get(), "needsCalls").withContext(response, "response").isEqualTo(0);
				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains(writable.toString());
			}
		}
	}


	/**
	 * Verifies that a grant in the startup policy prevents execution of a peer's bound runtime, even after the
	 * owner removes the grant from its current policy.
	 *
	 * @throws IOException if the fixture cannot be created or a request cannot be served
	 */
	@Test(timeOut = 60_000)
	public void refusesRuntimeWritableInOwnerSnapshot() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path runtime = fixture.installPeer();
			Path writable = runtime.resolve("bin");
			fixture.policy.allow(fixture.policy(List.of(fixture.project, writable)));
			fixture.child = _ -> new ExitedProcess(new ProcessBuilder(), 1, "", "");
			try (Fixture.Running server = fixture.startForRequest())
			{
				fixture.policy.allow(fixture.policy(List.of(fixture.project)));
				JsonNode response = server.request(fixture.manifest().put("harness", "codex"));
				requireThat(fixture.needsCalls.get(), "needsCalls").withContext(response, "response").isEqualTo(0);
				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains(writable.toString());
			}
		}
	}

	/**
	 * Verifies that the broker starts a trusted peer with one selection for the probe and the launch.
	 *
	 * @throws IOException if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted while the server ends
	 */
	@Test(timeOut = 60_000)
	public void reusesTrustedPeerForProbeAndLaunch() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.installPeer();
			AtomicInteger launches = new AtomicInteger();
			fixture.child = _ ->
			{
				launches.incrementAndGet();
				FakeHarnessCli process = new FakeHarnessCli(_ ->
				{
				}, 1);
				process.exit();
				return process;
			};
			try (Fixture.Running server = fixture.startForRequest())
			{
				JsonNode response = server.request(fixture.manifest().put("harness", "codex"));
				requireThat(fixture.needsCalls.get(), "needsCalls").withContext(response, "response").isEqualTo(1);
				requireThat(fixture.peerSelections.get(), "peerSelections").isEqualTo(1);
				requireThat(launches.get(), "launches").isEqualTo(1);
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that a launch with {@code --conversation} holds a conversation through the server: the client sends
	 * the asking session's turn once the server has started the session, writes the session's reply and the turn's
	 * end to the conversation, and ends the session when the asking session ends the conversation.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void conversesThroughServer() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				Path output = Path.of(option(arguments, "--output"));
				Path receipt = Path.of(option(arguments, "--receipt"));
				Files.writeString(output, "");
				FakeHarnessCli process = new FakeHarnessCli(line ->
				{
					try
					{
						String type = fixture.json.readTree(line).path("type").asString();
						if (type.equals("turn"))
						{
							Files.writeString(output, "{\"type\":\"turn_completed\",\"assistant_messages\":[\"reply\"]}\n",
								StandardOpenOption.APPEND);
						}
						else if (type.equals("complete"))
						{
							Files.writeString(output, "{\"type\":\"completed\"}\n", StandardOpenOption.APPEND);
							Files.writeString(receipt, "{}");
							child.get().exit();
						}
					}
					catch (IOException e)
					{
						throw new UncheckedIOException(e);
					}
				});
				child.set(process);
				return process;
			};
			Path folder = fixture.root.resolve("conversation");
			Path toChild = folder.resolve("to-child.jsonl");
			Path fromChild = folder.resolve("from-child.jsonl");
			AtomicInteger sent = new AtomicInteger();
			try (Fixture.Running server = fixture.start())
			{
				StringWriter errors = new StringWriter();
				Pause bounded = server.pause();
				int status = SessionRequestForwarder.forward(SessionRequestForwarder.Route.SERVER, "claude",
					new String[]{"--project", fixture.project.toString(), "--model", "haiku", "--effort", "low",
						"--conversation", folder.toString()}, new StringReader(""), server.requests(),
					fixture.root.resolve("results"), () ->
					{
						// The asking session sends its turn at once, and ends the conversation once the turn has ended
						if (sent.get() == 0)
						{
							Files.writeString(toChild, "{\"turn\": \"hello\"}\n", StandardOpenOption.CREATE,
								StandardOpenOption.APPEND);
							sent.incrementAndGet();
						}
						else if (sent.get() == 1 && Files.readString(fromChild).contains("\"turn_end\""))
						{
							Files.writeString(toChild, "{\"end\": true}\n", StandardOpenOption.APPEND);
							sent.incrementAndGet();
						}
						bounded.pause();
					}, OutputStream.nullOutputStream(), new PrintWriter(errors, true));

				requireThat(status, "status").withContext(errors, "errors").isEqualTo(0);
				List<String> lines = Files.readAllLines(fromChild);
				requireThat(lines, "fromChild").contains("{\"turn_end\":1,\"status\":\"completed\"}");
				requireThat(lines.getLast(), "lastLine").isEqualTo("{\"ended\":\"completed\"}");
				requireThat(child.get().requests(), "records").isEqualTo(List.of(
					"{\"type\":\"turn\",\"prompt\":\"hello\"}", "{\"type\":\"complete\"}"));
			}
		}
	}

	/**
	 * Verifies that a conversation of a launch that keeps its nested session ends only once the nested session is copied
	 * into the launch's results folder: the asking session that reads the {@code ended} line finds the results copy,
	 * including its last file, already in place.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 * @throws ExecutionException   if the watcher of the conversation fails
	 * @throws TimeoutException     if the conversation does not end
	 */
	@Test(timeOut = 60_000)
	public void conversationEndsAfterResultsAreCopied() throws IOException, InterruptedException,
		ExecutionException, TimeoutException
	{
		try (Fixture fixture = new Fixture())
		{
			List<ServedNestedSession> served = new CopyOnWriteArrayList<>();
			fixture.child = slotChild(fixture, served);
			Path folder = fixture.root.resolve("conversation");
			Path toChild = folder.resolve("to-child.jsonl");
			Path fromChild = folder.resolve("from-child.jsonl");
			Path results = fixture.root.resolve("results");
			String lastFile = "artifacts/many/file-399";
			AtomicBoolean endSent = new AtomicBoolean();
			try (Fixture.Running server = fixture.start())
			{
				// The asking session reads the results folder as soon as it reads the line that ends the conversation
				Future<Boolean> keptWhenEnded = fixture.executor.submit(() ->
				{
					while (!(Files.isRegularFile(fromChild) && Files.readString(fromChild).contains("\"ended\"")))
					{
						if (Thread.currentThread().isInterrupted())
							throw new InterruptedException("Observation of the conversation end was cancelled");
						Thread.yield();
					}
					Path claude = results.resolve("claude");
					if (!Files.isDirectory(claude))
						return false;
					try (Stream<Path> kept = Files.list(claude))
					{
						return kept.anyMatch(copy -> Files.isRegularFile(copy.resolve("control/session.json")) &&
							Files.isRegularFile(copy.resolve(lastFile)));
					}
				});
				try
				{
					StringWriter errors = new StringWriter();
					Pause bounded = server.pause();
					int status = SessionRequestForwarder.forward(SessionRequestForwarder.Route.SERVER, "claude",
						new String[]{"--project", fixture.project.toString(), "--results", results.toString(),
							"--model", "haiku", "--effort", "low", "--conversation", folder.toString()},
						new StringReader(""), server.requests(), results, () ->
						{
							// Once the session runs, its nested session holds many files, so that copying it takes a while
							if (!served.isEmpty() && !endSent.get())
							{
								Path many = Files.createDirectories(served.getFirst().nestedSession().directory().
									resolve("artifacts/many"));
								for (int i = 0; i < 400; ++i)
									Files.writeString(many.resolve("file-" + i), "content");
								Files.writeString(toChild, "{\"end\": true}\n", StandardOpenOption.CREATE,
									StandardOpenOption.APPEND);
								endSent.set(true);
							}
							bounded.pause();
						}, OutputStream.nullOutputStream(), new PrintWriter(errors, true));

					requireThat(status, "status").withContext(errors, "errors").isEqualTo(0);
					requireThat(keptWhenEnded.get(WAIT.toSeconds(), TimeUnit.SECONDS), "sessionKeptInPlaceWhenEnded").
						isTrue();
				}
				finally
				{
					keptWhenEnded.cancel(true);
				}
			}
		}
	}

	/**
	 * Verifies that when the launcher of a conversation cannot move its session's results, as between two file systems,
	 * and copies them for long enough to report the copy's progress, the conversation receives the progress records
	 * before its last line and the receipt states how long the copy took, so that an asking session that waits for the
	 * conversation's end sees why it waits.
	 *
	 * @throws IOException if the fixture cannot be created or the request cannot be served
	 */
	// Requirement: R-I121
	@Test(timeOut = 60_000)
	public void conversationReportsSlowCopyBeforeEnd() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			List<ServedNestedSession> served = new CopyOnWriteArrayList<>();
			fixture.child = slotChild(fixture, served);
			Path folder = fixture.root.resolve("conversation");
			Path toChild = folder.resolve("to-child.jsonl");
			Path fromChild = folder.resolve("from-child.jsonl");
			Path results = fixture.root.resolve("results");
			Path receipt = fixture.root.resolve("evidence/receipt.json");
			AtomicBoolean endSent = new AtomicBoolean();
			HandOnClock clock = new HandOnClock();
			try (Fixture.Running server = fixture.start())
			{
				StringWriter errors = new StringWriter();
				Pause bounded = server.pause();
				int status = SessionRequestForwarder.forward(SessionRequestForwarder.Route.SERVER, "claude",
					new String[]{"--project", fixture.project.toString(), "--results", results.toString(),
						"--model", "haiku", "--effort", "low", "--conversation", folder.toString(), "--receipt",
						receipt.toString()},
					new StringReader(""), server.requests(), results, clock,
					clock.watch(RequestServerTest::renameAcrossFileSystems),
					() ->
					{
						if (!served.isEmpty() && !endSent.get())
						{
							Path many = Files.createDirectories(served.getFirst().nestedSession().directory().
								resolve("artifacts/many"));
							for (int i = 0; i < 40; ++i)
								Files.writeString(many.resolve("file-" + i), "content");
							Files.writeString(toChild, "{\"end\": true}\n", StandardOpenOption.CREATE,
								StandardOpenOption.APPEND);
							endSent.set(true);
						}
						bounded.pause();
					}, OutputStream.nullOutputStream(), new PrintWriter(errors, true));

				requireThat(status, "status").withContext(errors, "errors").isEqualTo(0);
			}

			List<JsonNode> records = new ArrayList<>();
			for (String line : Files.readAllLines(fromChild))
				records.add(fixture.json.readTree(line));
			requireThat(records.getLast().path("ended").asString(), "ended").isEqualTo("completed");
			List<JsonNode> progress = new ArrayList<>();
			for (JsonNode record : records)
			{
				if (record.path("type").asString().equals(CopyProgress.RECORD_TYPE))
					progress.add(record);
			}
			requireThat(progress, "progress").withContext(records, "records").isNotEmpty();
			for (JsonNode record : progress)
				requireThat(record.path("copier").asString(), "copier").isEqualTo(CopyProgress.LAUNCHER);
			JsonNode last = progress.getLast();
			requireThat(last.path("done").asBoolean(false), "done").isTrue();
			JsonNode copies = fixture.json.readTree(receipt.toFile()).path(NestedSessionReceipt.RESULTS_COPIES);
			requireThat(copies.size(), "copies").isEqualTo(1);
			requireThat(CopyProgress.Summary.fromJson(copies.get(0)), "copy").isEqualTo(new CopyProgress.Summary(
				CopyProgress.LAUNCHER, last.path("files").asLong(), last.path("bytes").asLong(),
				last.path("seconds").asLong()));
		}
	}

	/**
	 * Verifies that the launcher of a conversation outside a nested session moves its session's results out of the
	 * response rather than copying them: the results reach the launch's results folder, the response is removed, and
	 * the conversation receives no copy's progress, while a copy as long as the move would report it.
	 *
	 * @throws IOException if the fixture cannot be created or the request cannot be served
	 */
	// Requirement: R-I121
	@Test(timeOut = 60_000)
	public void conversationMovesResultsOutOfTheResponse() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			List<ServedNestedSession> served = new CopyOnWriteArrayList<>();
			fixture.child = slotChild(fixture, served);
			Path folder = fixture.root.resolve("conversation");
			Path toChild = folder.resolve("to-child.jsonl");
			Path fromChild = folder.resolve("from-child.jsonl");
			Path results = fixture.root.resolve("results");
			Path receipt = fixture.root.resolve("evidence/receipt.json");
			AtomicBoolean endSent = new AtomicBoolean();
			HandOnClock clock = new HandOnClock();
			List<Path> renamed = new CopyOnWriteArrayList<>();
			ResultsCopy.Mover mover = clock.watch((source, target) ->
			{
				ResultsCopy.Mover.rename().move(source, target);
				renamed.add(source);
			});
			try (Fixture.Running server = fixture.start())
			{
				StringWriter errors = new StringWriter();
				Pause bounded = server.pause();
				int status = SessionRequestForwarder.forward(SessionRequestForwarder.Route.SERVER, "claude",
					new String[]{"--project", fixture.project.toString(), "--results", results.toString(),
						"--model", "haiku", "--effort", "low", "--conversation", folder.toString(), "--receipt",
						receipt.toString()},
					new StringReader(""), server.requests(), results, clock, mover, () ->
					{
						if (!served.isEmpty() && !endSent.get())
						{
							Path many = Files.createDirectories(served.getFirst().nestedSession().directory().
								resolve("artifacts/many"));
							for (int i = 0; i < 40; ++i)
								Files.writeString(many.resolve("file-" + i), "content " + i);
							Files.writeString(toChild, "{\"end\": true}\n", StandardOpenOption.CREATE,
								StandardOpenOption.APPEND);
							endSent.set(true);
						}
						bounded.pause();
					}, OutputStream.nullOutputStream(), new PrintWriter(errors, true));

				requireThat(status, "status").withContext(errors, "errors").isEqualTo(0);
				requireThat(errors.toString(), "errors").isEmpty();
			}

			List<JsonNode> records = new ArrayList<>();
			for (String line : Files.readAllLines(fromChild))
				records.add(fixture.json.readTree(line));
			requireThat(records.getLast().path("ended").asString(), "ended").isEqualTo("completed");
			for (JsonNode record : records)
			{
				requireThat(record.path("type").asString(), "type").withContext(records, "records").
					isNotEqualTo(CopyProgress.RECORD_TYPE);
			}
			requireThat(renamed, "renamed").isNotEmpty();
			String sessionId = records.stream().filter(record -> record.path("type").asString().equals("session_id")).
				findFirst().orElseThrow().path("session_id").asString();
			Path many = results.resolve("claude").resolve(sessionId).resolve("artifacts/many");
			for (int i = 0; i < 40; ++i)
				requireThat(Files.readString(many.resolve("file-" + i)), "movedFile").isEqualTo("content " + i);
			requireThat(fixture.json.readTree(receipt.toFile()).has(NestedSessionReceipt.RESULTS_COPIES), "copies").
				isFalse();
			try (Stream<Path> responses = Files.list(fixture.sessionDirectory().resolve("responses")))
			{
				requireThat(responses.toList(), "responses").isEmpty();
			}
		}
	}

	/**
	 * Verifies that a CAT command that starts sessions receives its session's records as the session wrote them, and
	 * that a move of the session's results out of the response writes no record of its own.
	 *
	 * @throws IOException if the fixture cannot be created or a request cannot be served
	 */
	// Requirement: R-I121
	@Test(timeOut = 60_000)
	public void servedCommandGetsNoLauncherRecords() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			List<ServedNestedSession> served = new CopyOnWriteArrayList<>();
			fixture.child = slotChild(fixture, served);
			Path resultsFolder = fixture.root.resolve("optimizer-nested-sessions");
			Path ownArtifact = Files.createDirectories(fixture.root.resolve("artifact"));
			StringWriter output = new StringWriter();
			try (Fixture.Running server = fixture.start())
			{
				SessionRequestForwarder.serve(SessionRequestForwarder.Route.SERVER, "The prompt optimizer", "claude",
					ownArtifact, List.of("--project", fixture.project.toString(), "--results", resultsFolder.toString(),
						"--model", "haiku", "--effort", "low"),
					new StringReader("{\"type\":\"turn\",\"prompt\":\"hello\"}\n{\"type\":\"complete\"}\n"),
					output, server.requests(), server.pause());
			}

			List<String> types = output.toString().lines().map(line -> fixture.json.readTree(line).path("type").
				asString()).toList();
			requireThat(types, "types").withContext(output, "output").
				isEqualTo(List.of("started", "session_id", "completed"));
		}
	}

	/**
	 * Verifies that when the launcher of a CAT command's session cannot move the session's results, as between two file
	 * systems, and copies them for long enough to report the copy's progress, the command's record stream receives the
	 * progress records after the session's own records, and the results arrive whole.
	 *
	 * @throws IOException if the fixture cannot be created or the request cannot be served
	 */
	// Requirement: R-I121
	@Test(timeOut = 60_000)
	public void servedCommandSeesSlowCopyProgress() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path resultsFolder = fixture.root.resolve("optimizer-nested-sessions");
			StringWriter output = new StringWriter();

			serveSlowCopy(fixture, resultsFolder, output);

			List<JsonNode> records = new ArrayList<>();
			for (String line : output.toString().lines().toList())
				records.add(fixture.json.readTree(line));
			List<JsonNode> progress = records.stream().
				filter(record -> record.path("type").asString().equals(CopyProgress.RECORD_TYPE)).toList();
			requireThat(progress, "progress").withContext(output, "output").isNotEmpty();
			for (JsonNode record : progress)
				requireThat(record.path("copier").asString(), "copier").isEqualTo(CopyProgress.LAUNCHER);
			requireThat(records.getLast(), "last").isEqualTo(progress.getLast());
			requireThat(progress.getLast().path("done").asBoolean(false), "done").isTrue();
			requireThat(records.getFirst().path("type").asString(), "first").isEqualTo("started");
			try (Stream<Path> copied = Files.walk(resultsFolder.resolve("claude")))
			{
				requireThat(copied.filter(path -> path.getFileName().toString().startsWith("file-")).count(),
					"copiedFiles").isEqualTo(40L);
			}
		}
	}

	/**
	 * Verifies that when the record stream of a CAT command's session cannot take the progress of a slow copy of the
	 * session's results, the copy still completes and the command's session reports why the progress stopped.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I121
	@Test(timeOut = 60_000)
	public void servedCommandReportsBrokenProgress() throws IOException
	{
		StringBuilder written = new StringBuilder();
		try (Fixture fixture = new Fixture();
			Writer output = new Writer()
			{
				@Override
				public void write(char[] characters, int offset, int length) throws IOException
				{
					written.append(characters, offset, length);
					if (written.indexOf(CopyProgress.RECORD_TYPE) >= 0)
						throw new IOException("The records stream is closed");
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
			Path resultsFolder = fixture.root.resolve("optimizer-nested-sessions");

			try
			{
				serveSlowCopy(fixture, resultsFolder, output);
				throw new AssertionError("The broken progress was not reported");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").
					isEqualTo("The progress of the results copy could not be written: The records stream is closed");
			}

			try (Stream<Path> copied = Files.walk(resultsFolder.resolve("claude")))
			{
				requireThat(copied.filter(path -> path.getFileName().toString().startsWith("file-")).count(),
					"copiedFiles").isEqualTo(40L);
			}
		}
	}

	/**
	 * Serves a CAT command's session whose results hold 40 files in {@code artifacts/many}, with a launcher that cannot
	 * rename the results out of the response and whose clock moves forward on every read once it hands the results
	 * on, so that the copy lasts long enough to report its progress.
	 *
	 * @param fixture       the server and its runner
	 * @param resultsFolder the command's results folder
	 * @param output        receives the session's records and the progress of the copy
	 * @throws IOException if the session cannot be served
	 */
	private static void serveSlowCopy(Fixture fixture, Path resultsFolder, Writer output) throws IOException
	{
		fixture.child = slotChild(fixture, new CopyOnWriteArrayList<>(), 40);
		Path ownArtifact = Files.createDirectories(fixture.root.resolve("artifact"));
		HandOnClock clock = new HandOnClock();
		try (Fixture.Running server = fixture.start())
		{
			SessionRequestForwarder.serve(SessionRequestForwarder.Route.SERVER, UUID.randomUUID(),
				"The prompt optimizer", "claude", ownArtifact,
				List.of("--project", fixture.project.toString(), "--results", resultsFolder.toString(),
					"--model", "haiku", "--effort", "low"),
				new StringReader("{\"type\":\"turn\",\"prompt\":\"hello\"}\n{\"type\":\"complete\"}\n"),
				output, server.requests(), server.pause(), clock, clock.watch(RequestServerTest::renameAcrossFileSystems));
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
	 * Verifies that a CAT command that starts sessions, such as the prompt optimizer, has its session served by the
	 * server outside a nested session: the command receives the session's records, finds the session's results copy in
	 * its own results folder, and removes the response once it has copied the nested session, while the server keeps
	 * neither the request nor a nested session of its own, so the request is served once.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void servesCommandSessionAndCopiesResults() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			List<ServedNestedSession> served = new CopyOnWriteArrayList<>();
			fixture.child = slotChild(fixture, served);
			Path resultsFolder = fixture.root.resolve("optimizer-nested-sessions");
			try (Fixture.Running server = fixture.start())
			{
				String slotId = serve(fixture, server, resultsFolder);
				Path kept = resultsFolder.resolve("claude").resolve(slotId);
				requireThat(Files.readString(kept.resolve("result.txt")), "result").isEqualTo("1");
				try (Stream<Path> responses = Files.list(fixture.sessionDirectory().resolve("responses")))
				{
					requireThat(responses.toList(), "responses").isEmpty();
				}
				try (Stream<Path> requests = Files.list(server.requests()))
				{
					requireThat(requests.filter(path -> path.toString().endsWith(".tar")).toList(),
						"requests").isEmpty();
				}
				Path servedFolder = served.getFirst().resultsFolder();
				requireThat(awaitEmptied(servedFolder), "servedResultsFolderHoldsFiles").isFalse();
				requireThat(Files.isDirectory(servedFolder), "servedResultsFolderKept").isTrue();
			}
		}
	}

	/**
	 * Verifies that sessions that reuse a server slot build their nested sessions at the same paths, so that the paths
	 * that the harness puts into its instructions repeat when that slot is reused.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void servedSessionsShareSessionPaths() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			List<ServedNestedSession> served = new CopyOnWriteArrayList<>();
			fixture.child = slotChild(fixture, served);
			Path resultsFolder = fixture.root.resolve("optimizer-nested-sessions");
			ServedNestedSession first;
			try (Fixture.Running server = fixture.start())
			{
				first = serveUntilSlotReuse(fixture, server, resultsFolder, served).earlier();
			}
			ServedNestedSession second = served.getLast();
			requireThat(second.resultsFolder(), "resultsFolder").isEqualTo(first.resultsFolder());
			requireThat(second.nestedSession().directory(), "directory").isEqualTo(first.nestedSession().directory());
			requireThat(second.nestedSession().directory().resolve("home"), "home").
				isEqualTo(first.nestedSession().directory().resolve("home"));
			requireThat(second.nestedSession().directory().resolve("project"), "project").
				isEqualTo(first.nestedSession().directory().resolve("project"));
			requireThat(first.resultsFolder().getParent(), "slots").
				isEqualTo(fixture.sessionDirectory().resolve("slots"));
		}
	}

	/**
	 * Verifies that a session that the server serves finds nothing of the previous session's files in its slot.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void servedSessionFindsNoPriorSlotFiles() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			List<ServedNestedSession> served = new CopyOnWriteArrayList<>();
			fixture.child = slotChild(fixture, served);
			Path resultsFolder = fixture.root.resolve("optimizer-nested-sessions");
			try (Fixture.Running server = fixture.start())
			{
				serveUntilSlotReuse(fixture, server, resultsFolder, served);
			}
			requireThat(served.getLast().entriesAtStart().stream().sorted().toList(), "entriesAtStart").
				isEqualTo(List.of("launch-request.json", "startup-permit.json"));
		}
	}

	/**
	 * Verifies that a request that names the held-out part runs in a slot of the held-out part, and one that does not
	 * runs in a slot of the development part.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void servedHeldOutSessionTakesHeldOutSlot() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			List<ServedNestedSession> served = new CopyOnWriteArrayList<>();
			fixture.child = slotChild(fixture, served);
			Path resultsFolder = fixture.root.resolve("optimizer-nested-sessions");
			try (Fixture.Running server = fixture.start())
			{
				serve(fixture, server, resultsFolder, "--held-out");
				serve(fixture, server, resultsFolder);
			}
			Path slots = fixture.sessionDirectory().resolve("slots");
			requireThat(served, "served").size().isEqualTo(2);
			requireThat(served.getFirst().resultsFolder(), "heldOut").isEqualTo(slots.resolve("h1"));
			requireThat(served.getLast().resultsFolder(), "development").isEqualTo(slots.resolve("d1"));
		}
	}

	/**
	 * Verifies that a served evaluator request extracts both evidence trees at the paths that its prompt and runner use.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void servedEvaluatorReceivesEvidenceTrees() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path probe = Files.createDirectories(fixture.project.resolve("evidence-probe"));
			Path evaluator = Files.createDirectory(probe.resolve("evaluator"));
			Path effects = Files.createDirectory(probe.resolve("effects"));
			Path artifacts = Files.createDirectory(probe.resolve("artifacts"));
			String shipping = "shipping-slip-3164\n";
			String transcript = "{\"type\":\"message\",\"text\":\"synthetic evidence\"}\n";
			Files.writeString(effects.resolve("shipping.txt"), shipping);
			Files.writeString(artifacts.resolve("transcript.jsonl"), transcript);
			Files.writeString(probe.resolve("unrelated-note.txt"), "private\n");
			Path ownArtifact = Files.createDirectory(fixture.root.resolve("artifact"));
			Child child = slotChild(fixture, new CopyOnWriteArrayList<>());
			UUID id = UUID.randomUUID();
			try (Fixture.Running server = fixture.start())
			{
				Path offeredEffects = SessionRequestForwarder.offeredEvidence(server.requests(), id, 0);
				Path offeredArtifacts = SessionRequestForwarder.offeredEvidence(server.requests(), id, 1);
				fixture.child = arguments ->
				{
					int first = arguments.indexOf("--read-only-evidence");
					int second = arguments.lastIndexOf("--read-only-evidence");
					requireThat(first, "firstEvidenceOption").isNotNegative();
					requireThat(second, "secondEvidenceOption").isGreaterThan(first);
					requireThat(Path.of(arguments.get(first + 1)), "runnerEffectsDirectory").isEqualTo(offeredEffects);
					requireThat(Path.of(arguments.get(second + 1)), "runnerArtifactsDirectory").isEqualTo(offeredArtifacts);
					requireThat(Files.readString(offeredEffects.resolve("shipping.txt")), "stagedEffect").isEqualTo(shipping);
					requireThat(Files.readString(offeredArtifacts.resolve("transcript.jsonl")), "stagedTranscript").
						isEqualTo(transcript);
					Path evidence = offeredEffects.getParent();
					try (Stream<Path> roots = Files.list(evidence))
					{
						requireThat(roots.sorted().toList(), "stagedEvidenceDirectories").
							isEqualTo(List.of(offeredEffects, offeredArtifacts));
					}
					return child.start(arguments);
				};
				List<String> arguments = List.of("--project", evaluator.toString(), "--results",
					fixture.root.resolve("optimizer-nested-sessions").toString(), "--model", "haiku", "--effort", "low",
					"--held-out", RunnerArguments.CAT_DENY_READ_OPTION, fixture.project.toString(), "--read-only-evidence",
					effects.toString(),
					"--read-only-evidence", artifacts.toString());
				String prompt = "Read " + offeredEffects.resolve("shipping.txt") + " and " +
					offeredArtifacts.resolve("transcript.jsonl");
				String turn = fixture.json.createObjectNode().put("type", "turn").put("prompt", prompt).toString();
				SessionRequestForwarder.serve(SessionRequestForwarder.Route.SERVER, id, "The prompt optimizer", "claude",
					ownArtifact, arguments, new StringReader(turn + "\n{\"type\":\"complete\"}\n"), new StringWriter(),
					server.requests(), server.pause());
			}
		}
	}

	/**
	 * Verifies that the server ends without a failure when its session ends after a command received its answer and
	 * removed the request's response folder, as the prompt optimizer's command does: a requester that has gone needs no
	 * answer.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void endsAfterRequesterRemovedResponse() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			List<ServedNestedSession> served = new CopyOnWriteArrayList<>();
			fixture.child = slotChild(fixture, served);
			try (Fixture.Running server = fixture.start())
			{
				serve(fixture, server, fixture.root.resolve("optimizer-nested-sessions"));
				try (Stream<Path> responses = Files.list(fixture.sessionDirectory().resolve("responses")))
				{
					requireThat(responses.toList(), "responses").isEmpty();
				}
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that a request whose slot the server refuses to empty fails with the reason, and that the server goes
	 * on serving: an earlier session's nested session, whose runner recorded that it was about to start a harness and
	 * recorded nothing more, holds the only development slot that the request can take, so the request is answered {@code
	 * failed}; once that run records that no harness started, the next request runs in the slot.
	 *
	 * @throws IOException if the fixture cannot be created or a request cannot be served
	 */
	@Test(timeOut = 60_000)
	public void servesAfterSlotCannotBeEmptied() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path slot = Files.createDirectories(fixture.sessionDirectory().resolve("slots/d1"));
			NestedSessionManager earlier = new NestedSessionManager(new FileLocks(), slot, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession leftover = earlier.create("claude");
			earlier.markHarnessStarting(leftover);
			List<ServedNestedSession> served = new CopyOnWriteArrayList<>();
			Path resultsFolder = fixture.root.resolve("optimizer-nested-sessions");
			try (Fixture.Running server = fixture.start())
			{
				JsonNode refused = server.request(fixture.manifest());
				requireThat(refused.path("status").asString(), "status").isEqualTo("failed");
				requireThat(refused.path("reason").asString(), "reason").contains("Harness launch state is unknown");

				earlier.recordNoHarnessProcess(leftover);
				fixture.child = slotChild(fixture, served);
				serve(fixture, server, resultsFolder);
				requireThat(served, "served").size().isEqualTo(1);
				requireThat(served.getFirst().resultsFolder(), "resultsFolder").isEqualTo(slot);
			}
		}
	}

	/**
	 * Verifies that the results copy that the command receives survives the next session's use of the slot: each
	 * session's results copy is in the command's results folder under an identifier of its own, with the files of its own
	 * session.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void servedResultsCopiesSurviveSlotReuse() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			List<ServedNestedSession> served = new CopyOnWriteArrayList<>();
			fixture.child = slotChild(fixture, served);
			Path resultsFolder = fixture.root.resolve("optimizer-nested-sessions");
			try (Fixture.Running server = fixture.start())
			{
				SlotReuse reuse = serveUntilSlotReuse(fixture, server, resultsFolder, served);
				ServedNestedSession first = reuse.earlier();
				String firstId = reuse.earlierId();
				String secondId = reuse.currentId();
				requireThat(secondId, "secondSessionId").isNotEqualTo(firstId);
				requireThat(Files.readString(resultsFolder.resolve("claude").resolve(firstId).resolve("result.txt")),
					"first").isEqualTo(String.valueOf(served.indexOf(first) + 1));
				requireThat(Files.readString(resultsFolder.resolve("claude").resolve(secondId).resolve("result.txt")),
					"second").isEqualTo(String.valueOf(served.size()));
				requireThat(Files.readString(resultsFolder.resolve("claude").resolve(firstId).resolve("control/session.json")),
					"manifest").contains("\"id\": \"" + firstId + "\"");
			}
		}
	}

	/**
	 * Serves sessions until one reuses an earlier session's slot and returns that earlier session.
	 *
	 * @param fixture       the session that runs the server
	 * @param server        the running server
	 * @param resultsFolder the command's results folder
	 * @param served        initially empty list that the child populates with the served sessions
	 * @return the earlier session and both retained slot IDs for the reused slot
	 * @throws IOException if a session does not complete
	 */
	private static SlotReuse serveUntilSlotReuse(Fixture fixture, Fixture.Running server, Path resultsFolder,
		List<ServedNestedSession> served) throws IOException
	{
		// A response can arrive before cleanup releases its slot. One more session than the fixed pool's size
		// must reuse a slot, without requiring the immediately preceding session's cleanup to have finished.
		List<String> retainedIds = new ArrayList<>();
		for (int request = 0; request <= HarnessCapacity.MAXIMUM_CONCURRENCY; ++request)
		{
			retainedIds.add(serve(fixture, server, resultsFolder));
			ServedNestedSession current = served.getLast();
			for (int previous = 0; previous < served.size() - 1; ++previous)
			{
				ServedNestedSession earlier = served.get(previous);
				if (earlier.resultsFolder().equals(current.resultsFolder()))
					return new SlotReuse(earlier, retainedIds.get(previous), retainedIds.getLast());
			}
		}
		throw new AssertionError("The fixed server slot pool did not reuse a slot");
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
	 * Serves one session of a command through the server, as the prompt optimizer does.
	 *
	 * @param fixture       the session that runs the server
	 * @param server        the running server
	 * @param resultsFolder the command's results folder
	 * @param extra         further options of the launch
	 * @return the identifier that the session's harness reported, as the command's records name it
	 * @throws IOException if the session does not complete
	 */
	private static String serve(Fixture fixture, Fixture.Running server, Path resultsFolder, String... extra)
		throws IOException
	{
		Path ownArtifact = Files.createDirectories(fixture.root.resolve("artifact"));
		StringWriter output = new StringWriter();
		List<String> arguments = new ArrayList<>(List.of("--project", fixture.project.toString(), "--results",
			resultsFolder.toString(), "--model", "haiku", "--effort", "low"));
		arguments.addAll(List.of(extra));
		SessionRequestForwarder.serve(SessionRequestForwarder.Route.SERVER, "The prompt optimizer", "claude",
			ownArtifact, arguments,
			new StringReader("{\"type\":\"turn\",\"prompt\":\"hello\"}\n{\"type\":\"complete\"}\n"), output,
			server.requests(), server.pause());
		return output.toString().lines().map(fixture.json::readTree).
			filter(record -> record.path("type").asString().equals("session_id")).findFirst().orElseThrow().
			path("session_id").asString();
	}

	/**
	 * Returns a double of a requested runner that builds its nested session in the results folder and under the slot ID
	 * that the server names, as the real runner does, and completes the session when its records end.
	 *
	 * @param fixture the session that runs the server
	 * @param served  receives what each session finds in its slot and builds there
	 * @return the double
	 */
	private static Child slotChild(Fixture fixture, List<ServedNestedSession> served)
	{
		return slotChild(fixture, served, 0);
	}

	/**
	 * Returns a double of a requested runner as {@link #slotChild(Fixture, List)} does, whose session also leaves files
	 * in its artifacts, each named {@code artifacts/many/file-<n>} and holding {@code content}.
	 *
	 * @param fixture       the session that runs the server
	 * @param served        receives what each session finds in its slot and builds there
	 * @param artifactFiles the number of files that each session leaves in its artifacts
	 * @return the double
	 */
	private static Child slotChild(Fixture fixture, List<ServedNestedSession> served, int artifactFiles)
	{
		FileLocks fileLocks = new FileLocks();
		return arguments ->
		{
			Path resultsFolder = Path.of(option(arguments, "--results"));
			List<String> entries;
			try (Stream<Path> paths = Files.list(resultsFolder))
			{
				// The server prepares the session's policy in the slot, in entries whose names start with a dot
				entries = paths.map(path -> path.getFileName().toString()).filter(name -> !name.startsWith(".")).
					toList();
			}
			NestedSessionManager manager = new NestedSessionManager(fileLocks, resultsFolder, Clock.systemUTC(),
				Yielding.fileReplacer()).withFixedSlotId(option(arguments, "--slot-id"));
			NestedSession nestedSession = manager.create("claude");
			String sessionId = UUID.randomUUID().toString();
			manager.recordHarnessSession(nestedSession, sessionId);
			served.add(new ServedNestedSession(resultsFolder, nestedSession, entries));
			Files.writeString(nestedSession.directory().resolve("result.txt"), String.valueOf(served.size()));
			Files.writeString(nestedSession.directory().resolve("left-behind"), "left behind");
			// The session's files exist before it can end, so the server hands all of them on with its results
			if (artifactFiles > 0)
			{
				Path many = Files.createDirectories(nestedSession.directory().resolve("artifacts/many"));
				for (int i = 0; i < artifactFiles; ++i)
					Files.writeString(many.resolve("file-" + i), "content");
			}
			Path output = Path.of(option(arguments, "--output"));
			Files.writeString(output, fixture.json.createObjectNode().put("type", "started") + "\n" +
				fixture.json.createObjectNode().put("type", "session_id").put("session_id", sessionId) + "\n");
			AtomicReference<FakeHarnessCli> process = new AtomicReference<>();
			process.set(new FakeHarnessCli(line ->
			{
				try
				{
					if (fixture.json.readTree(line).path("type").asString().equals("complete"))
					{
						Files.writeString(output, fixture.json.createObjectNode().put("type", "completed") + "\n",
							StandardOpenOption.APPEND);
						manager.markCompleted(nestedSession);
						NestedSessionReceipt.write(fixture.json, Yielding.fileReplacer(),
							Path.of(option(arguments, "--receipt")), nestedSession, output, List.of());
						process.get().exit();
					}
				}
				catch (IOException e)
				{
					throw new UncheckedIOException(e);
				}
			}));
			return process.get();
		};
	}

	/**
	 * What a served session finds in its slot, and the nested session that it builds there.
	 *
	 * @param resultsFolder  the results folder that the session received
	 * @param nestedSession  the nested session that it built
	 * @param entriesAtStart the names of the entries of the results folder when the session started
	 */
	private record ServedNestedSession(Path resultsFolder, NestedSession nestedSession, List<String> entriesAtStart)
	{
	}

	/**
	 * Identifies two kept sessions that used the same reusable slot.
	 *
	 * @param earlier   earlier session whose slot was reused
	 * @param earlierId identifier of its retained copy
	 * @param currentId identifier of the latest retained copy
	 */
	private record SlotReuse(ServedNestedSession earlier, String earlierId, String currentId)
	{
	}

	/**
	 * Verifies that the server applies a request's own session requests and depth to the session that it starts, so
	 * that the top-level session's requests have no caller limit.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void appliesRequestedSessionRequests() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.installPeer();
			AtomicReference<List<String>> started = new AtomicReference<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				started.set(arguments);
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
				child.set(process);
				return process;
			};
			try (Fixture.Running server = fixture.start())
			{
				ObjectNode manifest = fixture.manifest().put("session_requests", 3).put("request_depth", 2).
					put("max_concurrency", 4);
				JsonNode response = server.request(manifest);
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");
				requireThat(option(started.get(), "--session-requests"), "sessionRequests").isEqualTo("3");
				requireThat(option(started.get(), "--request-depth"), "requestDepth").isEqualTo("2");
				requireThat(option(started.get(), "--max-concurrency"), "maxConcurrency").isEqualTo("4");
			}
		}
	}

	/**
	 * Verifies that the server passes the source home of a launch's request to the runner
	 * that it asks for the child's needs and to the runner that starts the session, as the launch's own choice, which the
	 * runner checks against its bound.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void passesSourceHomeToRunner() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			// Requirement: R-I14
			Path source = Files.createDirectories(fixture.root.resolve("source-home"));
			AtomicReference<List<String>> started = new AtomicReference<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				started.set(arguments);
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
				child.set(process);
				return process;
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest().put("home", source.toString()));

				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");
				requireThat(option(started.get(), "--home"), "home").isEqualTo(source.toString());
				requireThat(started.get(), "arguments").doesNotContain("--inherited-source-home");
				List<String> needs = fixture.needsArguments.getLast();
				requireThat(option(needs, "--home"), "needsHome").isEqualTo(source.toString());
			}
		}
	}

	/**
	 * Verifies that the server refuses a launch whose runner reads a source file that the requesting session's sandbox
	 * denies it reading, before it starts the session, naming the file and the denial: a session may use only a
	 * credential that it may read.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesSourceFileThatRequesterMayNotRead() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			// Requirement: R-I14
			Path source = Files.createDirectories(fixture.root.resolve("source-home/.claude")).getParent();
			Path settings = Files.writeString(source.resolve(".claude/settings.json"), "{}");
			fixture.needsLogins = List.of(settings);
			fixture.policy = new FakeParentPolicySource("Claude Code", new ParentPolicy(true, List.of(fixture.project),
				List.of(), List.of(source), List.of(), HostAccess.listed(Set.of(MODEL_HOST)), false, List.of()));
			fixture.child = _ ->
			{
				throw new AssertionError("The server started a session for a refused request");
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest().put("home", source.toString()));

				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				String reason = response.path("reason").asString();
				requireThat(reason, "reason").contains(settings.toString());
				// The denied folder's path begins the file's, so the denial is named only if it remains without the file's
				requireThat(reason.replace(settings.toString(), ""), "denial").contains(source.toString());
			}
		}
	}

	/**
	 * Verifies that the server refuses a launch whose runner reads a file of the source home that the request names,
	 * which the requesting session's commands may create, before it starts the session, naming the file: the runner
	 * reads it outside every sandbox.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesHomeFileThatRequesterMayChange() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			// Requirement: R-I14
			Path source = Files.createDirectories(fixture.root.resolve("source-home"));
			Path login = source.resolve("login.json");
			fixture.needsSourceHomeFiles = List.of(login);
			fixture.policy = new FakeParentPolicySource("Claude Code",
				fixture.policy(List.of(fixture.project, source)));
			fixture.child = _ ->
			{
				throw new AssertionError("The server started a session for a refused request");
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest().put("home", source.toString()));

				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains(login.toString());
			}
		}
	}

	/**
	 * Verifies that the server passes the harness home of a launch's request to the runner that it asks for the child's
	 * needs and to the runner that starts the session, as the launch's own choice, when the requesting session's
	 * sandbox cannot write the folder, and that the folder is as it was afterwards.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I108
	@Test(timeOut = 60_000)
	public void passesHarnessHomeToRunner() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path harnessHome = Files.createDirectories(fixture.root.resolve("harness-home"));
			Path settings = Files.writeString(harnessHome.resolve("settings.json"), "{}");
			AtomicReference<List<String>> started = new AtomicReference<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				started.set(arguments);
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
				child.set(process);
				return process;
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest().put("harness_home", harnessHome.toString()));

				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");
				requireThat(option(started.get(), "--harness-home"), "harnessHome").isEqualTo(harnessHome.toString());
				requireThat(option(fixture.needsArguments.getLast(), "--harness-home"), "needsHarnessHome").
					isEqualTo(harnessHome.toString());
				requireThat(Files.readString(settings), "settings").isEqualTo("{}");
				try (Stream<Path> entries = Files.list(harnessHome))
				{
					requireThat(entries.toList(), "entries").isEqualTo(List.of(settings));
				}
			}
		}
	}

	/**
	 * Verifies that the server refuses a request for a session in a harness home when the requesting session's sandbox
	 * lets its commands write the folder, a folder that holds it, or a file or folder inside it, naming the first such
	 * path and saying to deny the session writes there, without starting a session or changing the folder.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I108
	@Test(timeOut = 60_000)
	public void refusesWritableHarnessHome() throws IOException, InterruptedException
	{
		// The folder itself, a folder that holds it and a folder inside it
		for (String writable : List.of("folder", "holder", "inside"))
		{
			try (Fixture fixture = new Fixture())
			{
				Path home = Files.createDirectories(fixture.root.resolve("harness-home"));
				Path settings = Files.writeString(home.resolve("settings.json"), "{}");
				Path plugins = Files.createDirectories(home.resolve("plugins"));
				if (writable.equals("holder"))
					home = Files.createDirectories(fixture.project.resolve("custom-home"));
				Path named = switch (writable)
				{
					case "folder" -> home;
					case "holder" -> fixture.project;
					default -> plugins;
				};
				List<Path> writeRoots = new ArrayList<>(List.of(fixture.project));
				if (!named.equals(fixture.project))
					writeRoots.add(named);
				fixture.policy = new FakeParentPolicySource("Claude Code", fixture.policy(writeRoots));
				fixture.child = _ ->
				{
					throw new AssertionError("The server started a session for a refused request");
				};
				try (Fixture.Running server = fixture.start())
				{
					JsonNode response = server.request(fixture.manifest().put("harness_home", home.toString()));

					requireThat(response.path("status").asString(), "status").withContext(writable, "writable").
						isEqualTo("refused");
					requireThat(response.path("reason").asString(), "reason").withContext(writable, "writable").
						contains(named.toString()).contains("Deny the session's commands writes to");
				}
				requireThat(Files.readString(settings), "settings").isEqualTo("{}");
				requireThat(Files.isDirectory(plugins), "plugins").isTrue();
				requireThat(fixture.needsArguments, "needsArguments").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the server refuses a request whose plugin's original folder, or a folder inside it, the requesting
	 * session's sandbox lets its commands write, naming the writable path and how to recover, without starting a
	 * session.
	 *
	 * @throws IOException          if the request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesWritableOriginal() throws IOException, InterruptedException
	{
		for (String writable : List.of("folder", "inside"))
		{
			try (Fixture fixture = new Fixture())
			{
				Path original = createPlugin(fixture.root.resolve("own-plugin"));
				Path named = original;
				if (writable.equals("inside"))
					named = original.resolve("hooks");
				fixture.policy = new FakeParentPolicySource("Claude Code",
					fixture.policy(List.of(fixture.project, named)));

				String reason = refusedPluginReason(fixture, original);

				requireThat(reason, "reason").withContext(writable, "writable").
					contains("CAT does not run the plugin " + original).contains(named.toString()).
					contains("keep them from changing");
			}
		}
	}

	/**
	 * Verifies that the server refuses a request whose plugin's original folder the requesting session's sandbox denies
	 * it to write but whose parent folder it lets it write, because its commands could put another folder in the
	 * plugin's place.
	 *
	 * @throws IOException          if the request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesPluginInWritableFolder() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path holder = Files.createDirectories(fixture.root.resolve("holder"));
			Path original = createPlugin(holder.resolve("plugin"));
			fixture.policy = new FakeParentPolicySource("Claude Code", new ParentPolicy(true,
				List.of(fixture.project, holder), List.of(original), List.of(), List.of(),
				HostAccess.listed(Set.of(MODEL_HOST)), false, List.of()));

			String reason = refusedPluginReason(fixture, original);

			requireThat(reason, "reason").contains("CAT does not run the plugin " + original).
				contains("move " + original).contains("keep them from changing " + holder);
		}
	}

	/**
	 * Verifies that the server refuses a request whose plugin's original folder is reached through a symbolic link that
	 * the requesting session's commands can change, or is a link to a folder that they can write.
	 *
	 * @throws IOException          if the request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesPluginThroughWritableLink() throws IOException, InterruptedException
	{
		// The link lies in a writable folder, and the link's target lies in a writable folder
		for (String writable : List.of("link", "target"))
		{
			try (Fixture fixture = new Fixture())
			{
				Path holder = fixture.root;
				Path target = fixture.project;
				if (writable.equals("link"))
				{
					holder = fixture.project;
					target = fixture.root;
				}
				Path folder = createPlugin(target.resolve("linked-plugin"));
				Path original = Files.createSymbolicLink(holder.resolve("plugin-link"), folder);
				// The path that the session can write: the folder that holds the link, or the folder that it leads to
				Path writablePath = folder.toRealPath();
				if (writable.equals("link"))
					writablePath = holder.toRealPath();

				String reason = refusedPluginReason(fixture, original);

				requireThat(reason, "reason").withContext(writable, "writable").
					contains("CAT does not run the plugin " + original).
					contains("keep them from changing " + writablePath + ", then");
			}
		}
	}

	/**
	 * Verifies that the server starts a session for a sandboxed session's request whose plugin's original folder its
	 * commands cannot change, and gives the runner that folder rather than the copy in the request, which they can
	 * change.
	 *
	 * @throws IOException          if the request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void runsPluginFromItsOriginalFolder() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path original = createPlugin(fixture.root.resolve("own-plugin"));

			StartedRunner runner = fixture.launch(withPlugin(fixture.manifest(), original));

			requireThat(option(runner.arguments(), "--plugin"), "plugin").isEqualTo(original.toString());
		}
	}

	/**
	 * Verifies that the server runs the request's copy of a plugin for a session without a sandbox, although its commands
	 * can write the original folder.
	 *
	 * @throws IOException          if the request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void runsPluginCopyWithoutSandbox() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path original = createPlugin(fixture.project.resolve("own-plugin"));
			fixture.policy = new FakeParentPolicySource("Claude Code", ParentPolicy.UNSANDBOXED);

			StartedRunner runner = fixture.launch(withPlugin(fixture.manifest(), original));

			Path plugin = Path.of(option(runner.arguments(), "--plugin"));
			requireThat(plugin.toString(), "plugin").endsWith(Path.of("inputs/plugins/0").toString());
		}
	}

	/**
	 * Verifies that the server refuses a sandboxed session's request whose copy of a plugin does not hold the same files
	 * as the original folder that it names, because the copy lies where the session's commands can write it.
	 *
	 * @throws IOException          if the request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesPluginCopyThatDiffers() throws IOException, InterruptedException
	{
		// A file with other content, a file that the copy lacks and a file that only the copy holds
		for (String difference : List.of("changed", "added", "removed"))
		{
			try (Fixture fixture = new Fixture())
			{
				Path original = createPlugin(fixture.root.resolve("own-plugin"));
				Path hooks = original.resolve("hooks/hooks.json");
				switch (difference)
				{
					case "changed" -> Files.writeString(hooks, "[]");
					case "added" -> Files.writeString(original.resolve("hooks/more.json"), "{}");
					default -> Files.delete(hooks);
				}

				String reason = refusedPluginReason(fixture, original);

				requireThat(reason, "reason").withContext(difference, "difference").
					contains(original.toString()).contains("differs").contains("request again");
			}
		}
	}

	/**
	 * Verifies that the server refuses a sandboxed session's request that names a plugin without the folder of its
	 * original files, naming how to recover.
	 *
	 * @throws IOException          if the request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesPluginWithoutOriginal() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.child = _ ->
			{
				throw new AssertionError("The server started a session for a refused request");
			};
			ObjectNode manifest = fixture.manifest();
			manifest.withArray("plugins").add("plugins/0");

			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(manifest);

				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("original files").
					contains("Update the CAT that sends the request");
			}
			requireThat(fixture.needsArguments, "needsArguments").isEmpty();
		}
	}

	/**
	 * Verifies that the server refuses a request whose plugin's original folder the requesting session's sandbox does not
	 * let it read, although its commands cannot change it.
	 *
	 * @throws IOException          if the request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesUnreadablePlugin() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path original = createPlugin(fixture.root.resolve("own-plugin"));
			fixture.policy = new FakeParentPolicySource("Claude Code", new ParentPolicy(true, List.of(fixture.project),
				List.of(), List.of(original), List.of(), HostAccess.listed(Set.of(MODEL_HOST)), false, List.of()));

			String reason = refusedPluginReason(fixture, original);

			requireThat(reason, "reason").contains("CAT does not run the plugin " + original).
				contains("may not read").contains("Request a plugin that the session may read");
		}
	}

	/**
	 * Verifies that the server refuses a sandboxed session's request for the copy that the trials of a plugin that the
	 * project builds load, which CAT builds where the session's commands can write it, naming the plugin and saying to
	 * run the optimization from a session without a sandbox.
	 *
	 * @throws IOException          if the fixture cannot be created or the request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesTrialCopyOfBuiltPlugin() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path campaign = Files.createDirectories(fixture.root.resolve("campaign"));
			Path copy = builtTrialCopy(fixture, campaign);
			fixture.policy = new FakeParentPolicySource("Claude Code",
				fixture.policy(List.of(fixture.project, campaign)));
			fixture.child = _ ->
			{
				throw new AssertionError("The server started a session for a refused request");
			};

			try (Fixture.Running server = fixture.start())
			{
				requireThat(launch(fixture, server, "--plugin", copy.toString()), "status").isNotEqualTo(0);
			}

			requireThat(fixture.launchErrors.toString(), "errors").
				contains("cannot run trials of a plugin that its project builds: cat.").
				contains("Run the optimization from a session without a sandbox");
			requireThat(fixture.needsArguments, "needsArguments").isEmpty();
		}
	}

	/**
	 * Verifies that the server starts a session without a sandbox's request for the copy that the trials of a plugin that
	 * the project builds load.
	 *
	 * @throws IOException          if the fixture cannot be created or the request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void runsTrialCopyWithoutSandbox() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path copy = builtTrialCopy(fixture, Files.createDirectories(fixture.root.resolve("campaign")));
			fixture.policy = new FakeParentPolicySource("Claude Code", ParentPolicy.UNSANDBOXED);
			fixture.completeSessions();

			try (Fixture.Running server = fixture.start())
			{
				requireThat(launch(fixture, server, "--plugin", copy.toString()), "status").
					withContext(fixture.launchErrors, "errors").isEqualTo(0);
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Builds, with the workspace of a campaign, the copy that the trials of the plugin {@code cat}, which the session's
	 * project builds, load.
	 *
	 * @param fixture  the session whose project builds the plugin
	 * @param campaign the folder of the campaign's storage
	 * @return the copy
	 * @throws IOException if the plugin cannot be copied
	 */
	private static Path builtTrialCopy(Fixture fixture, Path campaign) throws IOException
	{
		Path build = createPlugin(fixture.root.resolve("plugin-build"));
		ForkTree tree = ForkTree.record(fixture.project, campaign, Set.of(Path.of("README.md")));
		WorkspacePort port = new Workspace(tree, campaign, campaign.resolve("worktree"), PlainWorktreeLinks.INSTANCE);
		TrialPlugin plugin = new TrialPlugin("cat", port.copyPluginBase(build),
			new TrialPlugin.Build(List.of("build"), Path.of("out")), List.of(), null);
		return port.pluginCopy(plugin, port.stage(Overlay.of(tree.inventory()), Set.of()), PluginRemovals.NONE);
	}

	/**
	 * Creates the folder of a plugin's original files, which holds the one file that a request's copy of a plugin holds.
	 *
	 * @param folder the folder
	 * @return the folder
	 * @throws IOException if it cannot be created
	 */
	private static Path createPlugin(Path folder) throws IOException
	{
		Files.createDirectories(folder.resolve("hooks"));
		Files.writeString(folder.resolve("hooks/hooks.json"), "{}");
		return folder;
	}

	/**
	 * Makes a manifest name one plugin, which the request's archive copies, and the folder of its original files.
	 *
	 * @param manifest the manifest
	 * @param original the folder of the plugin's original files
	 * @return the manifest
	 */
	private static ObjectNode withPlugin(ObjectNode manifest, Path original)
	{
		manifest.withArray("plugins").add("plugins/0");
		manifest.putArray("plugin_originals").add(original.toString());
		return manifest;
	}

	/**
	 * Has the server answer a request that names a plugin, which it must refuse without starting a session.
	 *
	 * @param fixture  the session that runs the server
	 * @param original the folder of the plugin's original files
	 * @return the reason of the refusal
	 * @throws IOException          if the request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	private static String refusedPluginReason(Fixture fixture, Path original) throws IOException, InterruptedException
	{
		fixture.child = _ ->
		{
			throw new AssertionError("The server started a session for a refused request");
		};
		JsonNode response;
		try (Fixture.Running server = fixture.start())
		{
			response = server.request(withPlugin(fixture.manifest(), original));
		}
		requireThat(response.path("status").asString(), "status").withContext(response, "response").
			isEqualTo("refused");
		requireThat(fixture.needsArguments, "needsArguments").isEmpty();
		return response.path("reason").asString();
	}

	/**
	 * Verifies that the server refuses a request for a session in a harness home when the requesting session's sandbox
	 * lets its commands write a file that the harness reads from the folder, or the target of a symbolic link that is
	 * such a file or lies below a folder that it reads, naming the first writable path, without starting a session or
	 * changing the folder. The folder itself is not writable in any of these cases, so only the entries decide.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I108
	@Test(timeOut = 120_000)
	public void refusesWritableHarnessHomeEntries() throws IOException, InterruptedException
	{
		// The entry that is writable itself, a link to a file of the requester's project, a link below a folder that the
		// harness reads, a link to a folder, a link to a folder that holds a writable root, Claude Code's .claude.json
		// as a link, and a link below a folder that no list of entries names
		for (String entry : List.of("settings.json", "config.toml", "link-to-file", "nested-link", "link-to-folder",
			"link-to-holder", ".claude.json", "commands-link"))
		{
			try (Fixture fixture = new Fixture())
			{
				Path home = Files.createDirectories(fixture.root.resolve("harness-home"));
				Files.writeString(home.resolve("settings.json"), "{}");
				Files.writeString(home.resolve("config.toml"), "");
				Path shared = Files.createDirectories(fixture.root.resolve("shared"));
				List<Path> writeRoots = new ArrayList<>(List.of(fixture.project));
				Path named;
				switch (entry)
				{
					case "settings.json", "config.toml" ->
					{
						named = home.resolve(entry);
						writeRoots.add(named);
					}
					case "link-to-file" ->
					{
						named = Files.writeString(fixture.project.resolve("mine.json"), "{}");
						Files.delete(home.resolve("settings.json"));
						Files.createSymbolicLink(home.resolve("settings.json"), named);
					}
					case "nested-link" ->
					{
						named = Files.writeString(fixture.project.resolve("hook.sh"), "echo");
						Path plugins = Files.createDirectories(home.resolve("plugins/cache/cat"));
						Files.createSymbolicLink(plugins.resolve("hook.sh"), named);
					}
					case "link-to-folder" ->
					{
						named = Files.createDirectories(fixture.project.resolve("my-rules"));
						Files.createSymbolicLink(home.resolve("rules"), named);
					}
					case ".claude.json" ->
					{
						named = Files.writeString(fixture.project.resolve("servers.json"), "{}");
						Files.createSymbolicLink(home.resolve(".claude.json"), named);
					}
					case "commands-link" ->
					{
						named = Files.writeString(fixture.project.resolve("command.md"), "run");
						Path commands = Files.createDirectories(home.resolve("commands/team"));
						Files.createSymbolicLink(commands.resolve("command.md"), named);
					}
					default ->
					{
						named = Files.createDirectories(shared.resolve("agents/mine"));
						writeRoots.add(named);
						Files.createSymbolicLink(home.resolve("agents"), shared.resolve("agents"));
					}
				}
				fixture.policy = new FakeParentPolicySource("Claude Code", fixture.policy(writeRoots));
				fixture.child = _ ->
				{
					throw new AssertionError("The server started a session for a refused request");
				};
				try (Fixture.Running server = fixture.start())
				{
					JsonNode response = server.request(fixture.manifest().put("harness_home", home.toString()));

					requireThat(response.path("status").asString(), "status").withContext(entry, "entry").
						isEqualTo("refused");
					requireThat(response.path("reason").asString(), "reason").withContext(entry, "entry").
						contains(named.toString()).contains("Deny the session's commands writes to");
				}
				requireThat(fixture.needsArguments, "needsArguments").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the server refuses a request for a session in a harness home that is reached, or holds an entry
	 * that is reached, through a link in a folder that the requesting session's commands may write, although they may
	 * write neither the folder that the link leads to nor the file.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I108
	@Test(timeOut = 60_000)
	public void refusesHarnessHomeThroughWritableLink() throws IOException, InterruptedException
	{
		for (String linked : List.of("home", "entry"))
		{
			try (Fixture fixture = new Fixture())
			{
				Path home = Files.createDirectories(fixture.root.resolve("harness-home"));
				Path shared = Files.writeString(fixture.root.resolve("shared-settings.json"), "{}");
				Path named = home;
				if (linked.equals("home"))
					named = Files.createSymbolicLink(fixture.project.resolve("home-link"), home);
				else
				{
					Path second = Files.createSymbolicLink(fixture.project.resolve("settings-link"), shared);
					Files.createSymbolicLink(home.resolve("settings.json"), second);
				}
				fixture.policy = new FakeParentPolicySource("Claude Code", fixture.policy(List.of(fixture.project)));
				// A session that the server starts completes, so that the status tells a session from a refusal
				AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
				fixture.child = arguments ->
				{
					Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
					FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
					child.set(process);
					return process;
				};
				try (Fixture.Running server = fixture.start())
				{
					JsonNode response = server.request(fixture.manifest().put("harness_home", named.toString()));

					requireThat(response.path("status").asString(), "status").withContext(linked, "linked").
						isEqualTo("refused");
					requireThat(response.path("reason").asString(), "reason").withContext(linked, "linked").
						contains("symbolic link").contains("Deny the session's commands writes to " + fixture.project + ",");
				}
				requireThat(fixture.needsArguments, "needsArguments").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the server refuses a request for a session in a harness home that any one reading of the requesting
	 * session's policy lets its commands write, although another reading denies the write, and says to check the folder
	 * for changes, without starting a session.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesHarnessHomeWritableInOneReading() throws IOException, InterruptedException
	{
		// "at-start": the settings deny the write after the server has read a policy that allows it. "later": the
		// settings allow it after the server has started. "thread": the asking thread's policy denies what the
		// session's policy allows.
		for (String reading : List.of("at-start", "later", "thread"))
		{
			try (Fixture fixture = new Fixture())
			{
				Path home = Files.createDirectories(fixture.root.resolve("harness-home"));
				ParentPolicy writable = fixture.policy(List.of(fixture.project, home));
				ParentPolicy denied = fixture.policy(List.of(fixture.project));
				ParentPolicy atStart = writable;
				ParentPolicy afterStart = writable;
				switch (reading)
				{
					case "at-start" -> afterStart = denied;
					case "later" -> atStart = denied;
					default -> fixture.askingThread = Optional.of("thread-1");
				}
				fixture.policy = new FakeParentPolicySource("Claude Code", atStart);
				if (reading.equals("thread"))
					fixture.policy.allowThread("thread-1", denied);
				fixture.completeSessions();
				try (Fixture.Running server = fixture.start())
				{
					fixture.policy.allow(afterStart);
					JsonNode response = server.request(fixture.manifest().put("harness_home", home.toString()));

					requireThat(response.path("status").asString(), "status").withContext(reading, "reading").
						isEqualTo("refused");
					requireThat(response.path("reason").asString(), "reason").withContext(reading, "reading").
						contains("Deny the session's commands writes to " + home + ", then check that folder for changes, " +
							"start a new session and launch again.");
				}
				requireThat(fixture.needsArguments, "needsArguments").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the server refuses a request for a session in a harness home when the requesting session's commands
	 * may write a folder above the home, or above the folder that a link there leads to, although they may write neither
	 * the home nor that folder: they could move it away and put another one in its place. The refusal names the writable
	 * folder.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesHarnessHomeBelowWritableFolder() throws IOException, InterruptedException
	{
		// "denied": a write denial covers the home. "protected": the home is a protected source. "linked": the home lies
		// outside the write roots, and its agents link leads to a denied folder below a writable one.
		for (String below : List.of("denied", "protected", "linked"))
		{
			try (Fixture fixture = new Fixture())
			{
				Path holder = Files.createDirectories(fixture.project.resolve("holder"));
				Path home = holder.resolve("harness-home");
				List<Path> writeDenials = List.of();
				List<Path> protectedSources = List.of();
				switch (below)
				{
					case "denied" ->
					{
						Files.createDirectories(home);
						writeDenials = List.of(home);
					}
					case "protected" ->
					{
						Files.createDirectories(home);
						protectedSources = List.of(home);
					}
					default ->
					{
						home = Files.createDirectories(fixture.root.resolve("harness-home"));
						Path agents = Files.createDirectories(holder.resolve("agents"));
						Files.createSymbolicLink(home.resolve("agents"), agents);
						writeDenials = List.of(agents);
					}
				}
				Files.writeString(home.resolve("settings.json"), "{}");
				fixture.policy = new FakeParentPolicySource("Claude Code", new ParentPolicy(true, List.of(fixture.project),
					writeDenials, List.of(), List.of(), HostAccess.listed(Set.of(MODEL_HOST)), false, protectedSources));
				fixture.completeSessions();
				try (Fixture.Running server = fixture.start())
				{
					JsonNode response = server.request(fixture.manifest().put("harness_home", home.toString()));

					requireThat(response.path("status").asString(), "status").withContext(below, "below").
						isEqualTo("refused");
					requireThat(response.path("reason").asString(), "reason").withContext(below, "below").
						contains("Deny the session's commands writes to " + holder + ", or move the harness home, then " +
							"check that folder for changes, start a new session and launch again.");
				}
				requireThat(fixture.needsArguments, "needsArguments").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the server, when CAT cannot read all of what the requesting session's commands may write, refuses a
	 * request for a session in a harness home that no protected source holds, and serves one in a home that a protected
	 * source holds.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesHarnessHomeDespiteUnreadWrites() throws IOException, InterruptedException
	{
		for (boolean homeProtected : new boolean[]{false, true})
		{
			try (Fixture fixture = new Fixture())
			{
				// Outside the fixture's folder, which is protected, so that only the case decides whether the home is
				Path home = fixture.cleanup.add(Files.createTempDirectory("harness-home-")).toRealPath();
				List<Path> protectedSources = new ArrayList<>(List.of(fixture.root));
				if (homeProtected)
					protectedSources.add(home);
				fixture.policy = new FakeParentPolicySource("Claude Code", new ParentPolicy(true, List.of(fixture.project),
					List.of(), List.of(), List.of(), HostAccess.listed(Set.of(MODEL_HOST)), false, false, protectedSources,
					Set.of(WriteUncertainty.MAY_WRITE_MORE)));
				fixture.completeSessions();
				try (Fixture.Running server = fixture.start())
				{
					JsonNode response = server.request(fixture.manifest().put("harness_home", home.toString()));

					String expected = "refused";
					if (homeProtected)
						expected = "completed";
					requireThat(response.path("status").asString(), "status").withContext(response, "response").
						isEqualTo(expected);
					if (!homeProtected)
					{
						requireThat(response.path("reason").asString(), "reason").
							contains("CAT cannot read all of what the session's sandbox lets its commands write").
							contains(home.toString()).
							contains("Change the session's sandbox settings and options to ones that CAT knows, so that it can " +
								"read all that they let its commands write, then check that folder for changes, start a new " +
								"session and launch again.");
					}
				}
			}
		}
	}

	/**
	 * Verifies that the server serves a request for a session in a harness home whose entries are links that the
	 * requesting session's sandbox does not let its commands write, such as the folder's own link to a plugin store
	 * outside the requester's write roots.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I108
	@Test(timeOut = 60_000)
	public void servesHarnessHomeWithReadOnlyLinks() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path home = Files.createDirectories(fixture.root.resolve("harness-home"));
			Path store = Files.createDirectories(fixture.root.resolve("store/plugins"));
			Files.createSymbolicLink(home.resolve("plugins"), store);
			Files.writeString(Files.createDirectories(home.resolve("rules")).resolve("a.rules"), "");
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
				child.set(process);
				return process;
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest().put("harness_home", home.toString()));

				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");
			}
		}
	}

	/**
	 * Verifies that the server does not follow the links in the folders where the harness keeps its own history and
	 * logs, because the harness does not read configuration there.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	// Requirement: R-I108
	@Test(timeOut = 60_000)
	public void servesLinksInHistoryFolders() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path home = Files.createDirectories(fixture.root.resolve("harness-home"));
			Path transcript = Files.writeString(fixture.project.resolve("transcript.jsonl"), "{}");
			for (String folder : List.of("projects", "sessions"))
			{
				Path history = Files.createDirectories(home.resolve(folder).resolve("2026"));
				Files.createSymbolicLink(history.resolve("transcript.jsonl"), transcript);
			}
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
				child.set(process);
				return process;
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest().put("harness_home", home.toString()));

				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");
			}
		}
	}

	/**
	 * Verifies that the server refuses a request that carries a bound or another option that only CAT's own starters
	 * pass, without starting a session.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesBoundInRequest() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.child = _ ->
			{
				throw new AssertionError("The server started a session for a refused request");
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest().put("policy_bound", "bound.json"));
				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("policy_bound");
			}
		}
	}

	/**
	 * Verifies that the server refuses a request that names a process identifier, such as the harness process's, in
	 * a field of its own, and starts no session for it, because the server finds the harness process only among its
	 * own ancestors and no request supplies one.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesProcessIdentifierInRequest() throws IOException, InterruptedException
	{
		// Requirement: R-I35
		try (Fixture fixture = new Fixture())
		{
			fixture.child = _ ->
			{
				throw new AssertionError("The server started a session for a refused request");
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest().put("harness_pid", 4242));
				requireThat(response.path("status").asString(), "status").isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("harness_pid");
			}
		}
	}

	/**
	 * Verifies that the server takes the harness process only from the processes that run it: a process that is not
	 * among them is refused whatever identifier a caller gives, and an ancestor of which the operating system reports
	 * no start is refused as well, while an ancestor with a start gives the identity that pairs it.
	 *
	 * @throws PolicyRefusal if the identity of the ancestor cannot be found
	 */
	@Test
	public void findsHarnessProcessOnlyAmongAncestors() throws PolicyRefusal
	{
		// Requirement: R-I35
		List<ProcessDescription> ancestors = List.of(
			new ProcessDescription(4300, Optional.of("1731067201"), Optional.of("/bin/bash"), Optional.empty(),
				Optional.of(List.of())),
			new ProcessDescription(4210, Optional.empty(), Optional.of("/opt/harness/bin/harness"),
				Optional.empty(), Optional.of(List.of())),
			new ProcessDescription(4200, Optional.of("1731067200"), Optional.of("/opt/harness/bin/harness"),
				Optional.empty(), Optional.of(List.of())));

		requireThat(RequestServer.harnessIdentity(4200, ancestors), "identity").
			isEqualTo(new ProcessIdentity(4200, "1731067200"));
		for (long processId : new long[]{4999, 1})
		{
			try
			{
				RequestServer.harnessIdentity(processId, ancestors);
				throw new AssertionError("The identity of a process outside the ancestors was returned: " + processId);
			}
			catch (PolicyRefusal e)
			{
				requireThat(e.reason(), "reason").contains(Long.toString(processId));
			}
		}
		try
		{
			RequestServer.harnessIdentity(4210, ancestors);
			throw new AssertionError("The identity of an ancestor without a start was returned");
		}
		catch (PolicyRefusal e)
		{
			requireThat(e.reason(), "reason").contains("4210");
		}
	}

	/**
	 * Verifies that the server ends once the session's harness process ends, stops the session that it started with
	 * its process tree, and answers its request with the reason {@code ended}.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void endsWithSession() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = _ ->
			{
				FakeHarnessCli process = new FakeHarnessCli(_ ->
				{
				});
				child.set(process);
				fixture.processes.end(fixture.harness);
				return process;
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest());
				requireThat(response.path("status").asString(), "status").isEqualTo("failed");
				requireThat(response.path("reason").asString(), "reason").isEqualTo("ended");
				requireThat(server.end(), "exit").isEqualTo(0);
				requireThat(child.get().isAlive(), "childAlive").isFalse();
			}
		}
	}

	/**
	 * Verifies that a server answers as failed a request that an ended server of the session took and did not answer, so
	 * that a command that waits for it again ends, and removes the archives that the ended server left, which a later
	 * scan would take again. The answer names neither the results copy nor the session transcripts, which the ended
	 * server may have left half made, but names the response folder that keeps their files, so that the requester leaves
	 * it in place. It names the folder of a request with only a copy of a completed turn too. The answer for a request
	 * without any of them names no such folder. A response that the ended server published stays as it was.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void answersRequestsOfEndedServer() throws IOException, InterruptedException
	{
		// Requirement: R-I255
		try (Fixture fixture = new Fixture())
		{
			Path session = fixture.sessionDirectory();
			Path requests = Files.createDirectories(session.resolve(RequestServer.REQUESTS));
			Path responses = Files.createDirectories(session.resolve("responses"));
			String unanswered = UUID.randomUUID().toString();
			Path unansweredDirectory = Files.createDirectory(responses.resolve(unanswered));
			Path unansweredArchive = Files.writeString(requests.resolve(unanswered + ".tar"), "archive bytes");
			Path partialResults = Files.writeString(Files.createDirectory(unansweredDirectory.resolve("results-copy")).
				resolve("first-result.txt"), "half");
			Path partialTranscripts = Files.writeString(Files.createDirectory(
				unansweredDirectory.resolve("session-transcripts")).resolve("first.jsonl"), "half");
			String turnsOnly = UUID.randomUUID().toString();
			Path turnsOnlyDirectory = Files.createDirectory(responses.resolve(turnsOnly));
			Path turnEvidence = Files.writeString(Files.createDirectory(turnsOnlyDirectory.resolve("turn-copy")).
				resolve("marker"), "turn");
			String untouched = UUID.randomUUID().toString();
			Path untouchedDirectory = Files.createDirectory(responses.resolve(untouched));
			String answered = UUID.randomUUID().toString();
			Path published = Files.writeString(Files.createDirectory(responses.resolve(answered)).
				resolve("response.json"), "{\"status\":\"completed\"}");
			Path answeredArchive = Files.writeString(requests.resolve(answered + ".tar"), "archive bytes");
			try (Fixture.Running server = fixture.start())
			{
				server.awaitServing();
				ManualClock time = new ManualClock(Instant.EPOCH);

				int status = SessionRequestCli.executeServed(new String[]{"--await", unanswered}, fixture.plugin,
					() -> fixture.installed, fixture.scopes(), time, () -> time.advance(Duration.ofSeconds(300)),
					new PrintWriter(new StringWriter(), true), new PrintWriter(new StringWriter(), true));

				requireThat(status, "status").isEqualTo(1);
				JsonNode response = fixture.json.readTree(Files.readString(unansweredDirectory.resolve("response.json")));
				requireThat(response.path("status").asString(), "status").isEqualTo("failed");
				requireThat(response.path("reason").asString(), "reason").contains("The request server ended").
					contains("Launch again");
				requireThat(response.has("results_copy"), "namesResultsCopy").isFalse();
				requireThat(response.has("session_transcripts"), "namesSessionTranscripts").isFalse();
				requireThat(response.path("partial_results").asBoolean(false), "holdsPartialResults").isTrue();
				requireThat(response.path("reason").asString(), "reason").
					contains("Partial results remain in " + unansweredDirectory);
				JsonNode turns = fixture.json.readTree(Files.readString(turnsOnlyDirectory.resolve("response.json")));
				requireThat(turns.path("partial_results").asBoolean(false), "holdsTurnCopy").isTrue();
				requireThat(turns.path("reason").asString(), "turnsReason").
					contains("Partial results remain in " + turnsOnlyDirectory);
				requireThat(Files.readString(turnEvidence), "turnEvidence").isEqualTo("turn");
				JsonNode withoutResults = fixture.json.readTree(
					Files.readString(untouchedDirectory.resolve("response.json")));
				requireThat(withoutResults.has("partial_results"), "namesPartialResults").isFalse();
				requireThat(withoutResults.path("reason").asString(), "reasonWithoutResults").
					doesNotContain("Partial results");
				requireThat(Files.readString(partialResults), "partialResults").isEqualTo("half");
				requireThat(Files.readString(partialTranscripts), "partialTranscripts").isEqualTo("half");
				requireThat(Files.exists(unansweredArchive), "unansweredArchiveExists").isFalse();
				requireThat(Files.exists(answeredArchive), "answeredArchiveExists").isFalse();
				requireThat(Files.readString(published), "published").isEqualTo("{\"status\":\"completed\"}");
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the server tells a prompt optimizer whether its session has a sandbox in effect: no refusal for a
	 * sandboxed session, the harness's message for a session without one, and the harness's report for a session whose
	 * sandbox failed to start; it leaves nothing in the session's responses.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void answersSandboxCheck() throws IOException, InterruptedException
	{
		// Requirement: R-I46
		try (Fixture fixture = new Fixture())
		{
			try (Fixture.Running server = fixture.start())
			{
				SandboxCheckClient client = new SandboxCheckClient(
					() -> Optional.of(new ServerChannel(server.requests(), server.exit())), fixture.json, Thread::yield);

				requireThat(client.refusal(), "sandboxed").isEmpty();

				fixture.policy.failSandbox("Sandbox is required but failed to initialize: no socket.");
				requireThat(client.refusal().orElseThrow(), "failed").
					contains("Sandbox is required but failed to initialize: no socket.");

				fixture.policy.allow(ParentPolicy.UNSANDBOXED);
				requireThat(client.refusal(), "unsandboxed").isEqualTo(Optional.of(fixture.policy.sandboxAbsence()));
				try (Stream<Path> responses = Files.list(fixture.sessionDirectory().resolve("responses")))
				{
					requireThat(responses.toList(), "responses").isEmpty();
				}
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the server answers a sandbox status request with the report that its harness gives, which it reads
	 * outside the session's sandbox, and with the cause when the harness cannot give one.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void answersSandboxStatus() throws IOException, InterruptedException
	{
		// Requirement: R-I60
		try (Fixture fixture = new Fixture())
		{
			AtomicInteger reports = new AtomicInteger();
			fixture.sandboxStatus.set(_ ->
			{
				reports.incrementAndGet();
				return "CAT: the folders on PATH, and what the sandbox lets its commands do there:";
			});
			try (Fixture.Running server = fixture.start())
			{
				SandboxStatusClient client = new SandboxStatusClient(
					() -> Optional.of(new ServerChannel(server.requests(), server.exit())), fixture.json, Thread::yield);

				requireThat(client.report(), "report").isEqualTo(Optional.of(
					"CAT: the folders on PATH, and what the sandbox lets its commands do there:"));
				requireThat(reports.get(), "reports").isEqualTo(1);

				fixture.sandboxStatus.set(_ ->
				{
					throw new IOException("CAT could not find the session's Claude Code process");
				});
				try
				{
					client.report();
					throw new AssertionError("The failed report was not reported");
				}
				catch (IOException e)
				{
					requireThat(e.getMessage(), "failure").contains("CAT could not find the session's Claude Code process");
				}
				try (Stream<Path> responses = Files.list(fixture.sessionDirectory().resolve("responses")))
				{
					requireThat(responses.toList(), "responses").isEmpty();
				}
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the {@code sandbox-status} command prints the report that the session's request server gives, and
	 * relays the server's refusal with its reason.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void sandboxStatusCommandPrintsReport() throws IOException, InterruptedException
	{
		// Requirement: R-I60
		try (Fixture fixture = new Fixture())
		{
			fixture.sandboxStatus.set(_ -> "CAT: the folders on PATH, and what the sandbox lets its commands do there:");
			try (Fixture.Running server = fixture.start())
			{
				StringWriter output = new StringWriter();
				StringWriter errors = new StringWriter();

				int status = SandboxStatusCli.execute(fixture.plugin, () -> fixture.installed, fixture.scopes(),
					fixture.json, Thread::yield, Platform.current(), new PrintWriter(output, true),
					new PrintWriter(errors, true));

				requireThat(status, "status").isEqualTo(0);
				requireThat(output.toString(), "output").isEqualTo(
					"CAT: the folders on PATH, and what the sandbox lets its commands do there:" + System.lineSeparator());
				requireThat(errors.toString(), "errors").isEmpty();

				fixture.sandboxStatus.set(_ ->
				{
					throw new SessionRefusedException("The sandbox status is reported only for the session that the " +
						"user runs");
				});
				StringWriter refused = new StringWriter();
				status = SandboxStatusCli.execute(fixture.plugin, () -> fixture.installed, fixture.scopes(),
					fixture.json, Thread::yield, Platform.current(), new PrintWriter(new StringWriter(), true),
					new PrintWriter(refused, true));

				requireThat(status, "refusedStatus").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
				requireThat(refused.toString(), "refused").contains("reported only for the session that the user runs");
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the {@code sandbox-status} command that no request server serves prints no report, names the
	 * command that starts the server, and writes no request.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void sandboxStatusCommandNamesMissingServer() throws IOException
	{
		// Requirement: R-I60
		try (Fixture fixture = new Fixture())
		{
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();

			int status = SandboxStatusCli.execute(fixture.plugin, () -> fixture.installed, fixture.scopes(),
				fixture.json, () ->
				{
					throw new AssertionError("Nothing waits");
				}, Platform.LINUX_X64, new PrintWriter(output, true), new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(output.toString(), "output").isEmpty();
			requireThat(errors.toString(), "errors").contains("No request server serves this session").
				contains(fixture.plugin.resolve("bin/request-server").toString()).contains("run sandbox-status again");
			requireThat(Files.exists(fixture.sessionDirectory().resolve(RequestServer.REQUESTS)), "requestsExist").
				isFalse();
		}
	}

	/**
	 * Verifies that the server prints to its diagnostics the link that it removed from the session's directory.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void namesRemovedLinkInServerErrors() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path link = fixture.plantTemporaryFolderLink();
			// Another server holds the session, so this one ends once it has opened the session's directory
			try (FileChannel channel = FileChannel.open(fixture.sessionDirectory().resolve(RequestServer.LOCK_FILE),
				StandardOpenOption.CREATE, StandardOpenOption.WRITE);
			     FileLock _ = channel.lock())
			{
				requireThat(fixture.refusal(), "refusal").contains("CAT removed a link at " + link);
			}
		}
	}

	/**
	 * Verifies that a forwarded launch prints to its diagnostics, not to its records, the link that it removed from the
	 * session's directory.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void namesRemovedLinkInForwardErrors() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path link = fixture.plantTemporaryFolderLink();
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			StringWriter errors = new StringWriter();

			int status = RequestServer.forward("harness-a", new String[0], fixture.plugin, () -> fixture.installed,
				fixture.scopes(), new StringReader(""), () ->
				{
					throw new AssertionError("Nothing waits");
				}, output, new PrintWriter(errors, true));

			requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(output.size(), "outputSize").isEqualTo(0);
			requireThat(errors.toString(), "errors").contains("CAT removed a link at " + link);
		}
	}

	/**
	 * Verifies that the {@code sandbox-status} command prints to its diagnostics, not to its report, the link that it
	 * removed from the session's directory.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void namesRemovedLinkInStatusErrors() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Path link = fixture.plantTemporaryFolderLink();
			StringWriter output = new StringWriter();
			StringWriter errors = new StringWriter();

			SandboxStatusCli.execute(fixture.plugin, () -> fixture.installed, fixture.scopes(), fixture.json, () ->
				{
					throw new AssertionError("Nothing waits");
				}, Platform.LINUX_X64, new PrintWriter(output, true), new PrintWriter(errors, true));

			requireThat(output.toString(), "output").isEmpty();
			requireThat(errors.toString(), "errors").contains("CAT removed a link at " + link);
		}
	}

	/**
	 * Verifies that the {@code sandbox-status} command refuses in a nested session, whose sandbox its runner applies,
	 * without asking any server.
	 */
	@Test
	public void sandboxStatusCommandRefusesNestedSession()
	{
		// Requirement: R-I60
		StringWriter output = new StringWriter();
		StringWriter errors = new StringWriter();

		int status = SandboxStatusCli.run(new String[0], Map.of(SessionRequestAccess.REQUESTS_VARIABLE,
			"/nested/requests"), Path.of("/plugin"), Yielding.waiting(), new PrintWriter(output, true),
			new PrintWriter(errors, true));

		requireThat(status, "status").isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
		requireThat(output.toString(), "output").isEmpty();
		requireThat(errors.toString(), "errors").contains("nested session");
	}

	/**
	 * Verifies that the server refuses each launch that a prompt optimizer requests while its session has no sandbox,
	 * with the harness's message, and starts no session for it.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesOptimizerLaunchWithoutSandbox() throws IOException, InterruptedException
	{
		// Requirement: R-I46
		try (Fixture fixture = new Fixture())
		{
			fixture.policy.allow(ParentPolicy.UNSANDBOXED);
			try (Fixture.Running server = fixture.start())
			{
				ByteArrayOutputStream output = new ByteArrayOutputStream();
				StringWriter errors = new StringWriter();
				int status = SessionRequestForwarder.forward("claude", new String[]{"--project",
						fixture.project.toString(), "--model", "haiku", "--effort", "low",
						RunnerArguments.OPTIMIZER_SESSION_OPTION},
					new StringReader("{\"type\":\"turn\",\"prompt\":\"hello\"}\n{\"type\":\"complete\"}\n"),
					server.requests(), server.pause(), output, new PrintWriter(errors, true));

				requireThat(status, "status").isNotEqualTo(0);
				requireThat(errors.toString(), "errors").contains(fixture.policy.sandboxAbsence());
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies, through the server, that the child of a session without a sandbox starts without one even when it
	 * needs a write outside every folder of the session's policy, and that the child of a sandboxed session is bounded
	 * by the intersection of the session's policy and its needs.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void givesChildParentsSandboxType() throws IOException, InterruptedException
	{
		// Requirement: R-I42, R-I43
		try (Fixture fixture = new Fixture())
		{
			Path outside = Files.createDirectory(fixture.root.resolve("outside"));
			Path permissions = Files.writeString(fixture.root.resolve("permissions.json"),
				"{\"format_version\":1,\"writes\":[\"" + outside.toString().replace("\\", "\\\\") + "\"],\"hosts\":[]}");
			AtomicReference<ChildPolicy> bounds = new AtomicReference<>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				bounds.set(bound(fixture, arguments));
				Files.writeString(Path.of(option(arguments, "--output")), "{\"type\":\"turn_completed\"}\n");
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
				child.set(process);
				return process;
			};
			fixture.policy.allow(ParentPolicy.UNSANDBOXED);
			try (Fixture.Running server = fixture.start())
			{
				StringWriter errors = new StringWriter();
				int status = SessionRequestForwarder.forward("claude", new String[]{"--project",
						fixture.project.toString(), "--model", "haiku", "--effort", "low", "--extra-permissions",
						permissions.toString()},
					new StringReader("{\"type\":\"turn\",\"prompt\":\"hello\"}\n{\"type\":\"complete\"}\n"),
					server.requests(), server.pause(), new ByteArrayOutputStream(), new PrintWriter(errors, true));
				requireThat(status, "unsandboxedStatus").withContext(errors, "errors").isEqualTo(0);
				requireThat(bounds.get().sandboxed(), "unsandboxed").isFalse();

				fixture.policy.allow(fixture.policy(List.of(fixture.project)));
				errors = new StringWriter();
				status = SessionRequestForwarder.forward("claude", new String[]{"--project",
						fixture.project.toString(), "--model", "haiku", "--effort", "low"},
					new StringReader("{\"type\":\"turn\",\"prompt\":\"hello\"}\n{\"type\":\"complete\"}\n"),
					server.requests(), server.pause(), new ByteArrayOutputStream(), new PrintWriter(errors, true));
				requireThat(status, "sandboxedStatus").withContext(errors, "errors").isEqualTo(0);
				ChildPolicy bound = bounds.get();
				requireThat(bound.sandboxed(), "sandboxed").isTrue();
				requireThat(bound.hosts(), "hosts").isEqualTo(Set.of(MODEL_HOST));
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Returns a requested runner that records the bound that the server gives each child, by the child's model, and
	 * completes each child's session.
	 *
	 * @param fixture the session that runs the server
	 * @param bounds  receives each child's bound, by the model that its launch names
	 * @return the runner
	 */
	private static Child boundRecorder(Fixture fixture, Map<String, ChildPolicy> bounds)
	{
		return arguments ->
		{
			bounds.put(option(arguments, "--model"), bound(fixture, arguments));
			Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
			child.set(process);
			return process;
		};
	}

	/**
	 * Sends a launch of the session's project through the server, as the session's runner launchers do.
	 *
	 * @param fixture the session that runs the server
	 * @param server  the running server
	 * @param extra   further options of the launch
	 * @return the launch's exit status
	 * @throws IOException if the launch cannot be sent
	 */
	private static int launch(Fixture fixture, Fixture.Running server, String... extra) throws IOException
	{
		List<String> arguments = new ArrayList<>(List.of("--project", fixture.project.toString(), "--model", "haiku",
			"--effort", "low"));
		arguments.addAll(List.of(extra));
		StringWriter errors = new StringWriter();
		int status = SessionRequestForwarder.forward(SessionRequestForwarder.Route.SERVER, "claude",
			arguments.toArray(String[]::new),
			new StringReader("{\"type\":\"turn\",\"prompt\":\"hello\"}\n{\"type\":\"complete\"}\n"),
			server.requests(), Files.createDirectories(fixture.root.resolve("launch-results")), server.pause(),
			new ByteArrayOutputStream(), new PrintWriter(errors, true));
		fixture.launchErrors.append(errors);
		return status;
	}

	/**
	 * Lists the entries of a folder.
	 *
	 * @param folder the folder
	 * @return the entries' names
	 * @throws IOException if the folder cannot be listed
	 */
	private static List<String> entries(Path folder) throws IOException
	{
		try (Stream<Path> entries = Files.list(folder))
		{
			return entries.map(entry -> entry.getFileName().toString()).toList();
		}
	}

	/**
	 * Verifies that a launch whose command can create its probe file, in a folder that the session's sandbox denies,
	 * gets a child without a sandbox, because no sandbox confines that command, and that the server deletes the file.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void childOfUnconfinedCommandHasNoSandbox() throws IOException, InterruptedException
	{
		// Requirement: R-I114, R-I115
		try (Fixture fixture = new Fixture())
		{
			Map<String, ChildPolicy> bounds = new java.util.concurrent.ConcurrentHashMap<>();
			fixture.child = boundRecorder(fixture, bounds);
			fixture.configuration = fixture.commandConfiguration();
			try (Fixture.Running server = fixture.start())
			{
				requireThat(launch(fixture, server), "status").withContext(fixture.launchErrors, "errors").isEqualTo(0);
				requireThat(bounds.get("haiku").sandboxed(), "sandboxed").isFalse();
				requireThat(entries(fixture.probes()), "probes").isEmpty();
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that a launch whose probe file is missing, or holds another value than the request, gets the
	 * parent's sandbox, bounded by the policy that would confine the parent's commands even when the parent's settings
	 * turn the sandbox off, and that the server deletes a file that does not match.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void childOfConfinedCommandGetsSandbox() throws IOException, InterruptedException
	{
		// Requirement: R-I114, R-I115
		try (Fixture fixture = new Fixture())
		{
			Map<String, ChildPolicy> bounds = new java.util.concurrent.ConcurrentHashMap<>();
			fixture.child = boundRecorder(fixture, bounds);
			// The settings turn the sandbox off, but the sandbox that would confine the commands still applies
			fixture.policy.allow(ParentPolicy.UNSANDBOXED);
			fixture.policy.confine(fixture.policy(List.of(fixture.project)));
			try (Fixture.Running server = fixture.start())
			{
				requireThat(launch(fixture, server), "status").withContext(fixture.launchErrors, "errors").isEqualTo(0);
				ChildPolicy missing = bounds.get("haiku");
				requireThat(missing.sandboxed(), "missingSandboxed").isTrue();
				requireThat(missing.hosts(), "missingHosts").isEqualTo(Set.of(MODEL_HOST));

				String id = UUID.randomUUID().toString();
				Files.writeString(fixture.probes().resolve(id), "b".repeat(64));
				JsonNode response = server.request(id, fixture.manifest().put("model", "sonnet").
					put("sandbox_probe", "a".repeat(64)));
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");
				requireThat(bounds.get("sonnet").sandboxed(), "mismatchedSandboxed").isTrue();
				requireThat(entries(fixture.probes()), "probes").isEmpty();
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that concurrent launches each read their own probe file, so that one whose command created its file and
	 * one whose command could not are each served by their own outcome.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void concurrentLaunchesReadTheirOwnProbeFiles() throws IOException, InterruptedException
	{
		// Requirement: R-I114, R-I115
		try (Fixture fixture = new Fixture())
		{
			Map<String, ChildPolicy> bounds = new java.util.concurrent.ConcurrentHashMap<>();
			fixture.child = boundRecorder(fixture, bounds);
			try (Fixture.Running server = fixture.start())
			{
				String created = UUID.randomUUID().toString();
				String missing = UUID.randomUUID().toString();
				String value = "c".repeat(64);
				Files.writeString(fixture.probes().resolve(created), value);
				server.publish(created, fixture.manifest().put("model", "haiku").put("sandbox_probe", value));
				server.publish(missing, fixture.manifest().put("model", "sonnet").put("sandbox_probe", value));
				for (Map.Entry<String, String> launch : List.of(
					Map.entry(created, "the haiku launch, whose command created its probe file"),
					Map.entry(missing, "the sonnet launch, whose command could not create its probe file")))
				{
					JsonNode response = server.await(launch.getKey(), launch.getValue());
					requireThat(response.path("status").asString(), "status").withContext(response, "response").
						isEqualTo("completed");
				}
				requireThat(bounds.get("haiku").sandboxed(), "createdSandboxed").isFalse();
				requireThat(bounds.get("sonnet").sandboxed(), "missingSandboxed").isTrue();
				requireThat(entries(fixture.probes()), "probes").isEmpty();
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that a probe file proves nothing where the parent's policy lets its commands write the probe folder,
	 * so that the policy's own answer decides the child's sandbox.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void probeFolderGrantLeavesSandboxToPolicy() throws IOException, InterruptedException
	{
		// Requirement: R-I115
		try (Fixture fixture = new Fixture())
		{
			Map<String, ChildPolicy> bounds = new java.util.concurrent.ConcurrentHashMap<>();
			fixture.child = boundRecorder(fixture, bounds);
			fixture.configuration = fixture.commandConfiguration();
			fixture.policy.allow(fixture.policy(List.of(fixture.project, fixture.probes().getParent())));
			try (Fixture.Running server = fixture.start())
			{
				requireThat(launch(fixture, server), "status").withContext(fixture.launchErrors, "errors").isEqualTo(0);
				requireThat(bounds.get("haiku").sandboxed(), "sandboxed").isTrue();
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the server deletes what its session's probe folder holds when it starts, and creates the folder
	 * empty.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void serverRecreatesProbeFolder() throws IOException, InterruptedException
	{
		// Requirement: R-I114, R-I115
		try (Fixture fixture = new Fixture())
		{
			Files.createDirectories(fixture.probes().resolve("left"));
			Files.writeString(fixture.probes().resolve(UUID.randomUUID().toString()), "d".repeat(64));
			try (Fixture.Running server = fixture.start())
			{
				requireThat(Files.isDirectory(fixture.probes(), LinkOption.NOFOLLOW_LINKS), "folder").isTrue();
				requireThat(entries(fixture.probes()), "probes").isEmpty();
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the server treats a probe file that is a link, or a folder, as missing, and a probe value that is
	 * not one that a command creates as no value, which gives the child a sandbox, and never follows the link.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void probeFileMustBeRegularFile() throws IOException, InterruptedException
	{
		// Requirement: R-I114
		try (Fixture fixture = new Fixture())
		{
			Map<String, ChildPolicy> bounds = new java.util.concurrent.ConcurrentHashMap<>();
			fixture.child = boundRecorder(fixture, bounds);
			Path target = Files.writeString(fixture.root.resolve("target"), "e".repeat(64));
			try (Fixture.Running server = fixture.start())
			{
				String linked = UUID.randomUUID().toString();
				Path link = fixture.probes().resolve(linked);
				boolean links;
				try
				{
					Files.createSymbolicLink(link, target);
					links = true;
				}
				catch (UnsupportedOperationException | IOException _)
				{
					// Windows lets only some accounts create links
					links = false;
				}
				if (links)
				{
					JsonNode response = server.request(linked, fixture.manifest().put("sandbox_probe", "e".repeat(64)));
					requireThat(response.path("status").asString(), "linkStatus").withContext(response, "response").
						isEqualTo("completed");
					requireThat(bounds.get("haiku").sandboxed(), "linkSandboxed").isTrue();
					requireThat(Files.readString(target), "target").isEqualTo("e".repeat(64));
				}

				String folder = UUID.randomUUID().toString();
				Files.createDirectory(fixture.probes().resolve(folder));
				JsonNode response = server.request(folder, fixture.manifest().put("model", "sonnet").
					put("sandbox_probe", "e".repeat(64)));
				requireThat(response.path("status").asString(), "folderStatus").withContext(response, "response").
					isEqualTo("completed");
				requireThat(bounds.get("sonnet").sandboxed(), "folderSandboxed").isTrue();

				String malformed = UUID.randomUUID().toString();
				Files.writeString(fixture.probes().resolve(malformed), "../x");
				response = server.request(malformed, fixture.manifest().put("model", "opus").put("sandbox_probe", "../x"));
				requireThat(response.path("status").asString(), "malformedStatus").withContext(response, "response").
					isEqualTo("completed");
				requireThat(bounds.get("opus").sandboxed(), "malformedSandboxed").isTrue();
				requireThat(entries(fixture.probes()), "probes").isEmpty();
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that a request that carries no probe value, or one of the wrong type, counts as one whose command could
	 * not create its probe file, even when the parent's settings turn the sandbox off and a file in the probe folder
	 * holds a value: its child gets the sandbox that would confine the parent's commands, and where the parent's harness
	 * cannot give a child that sandbox, as on native Windows, the request is refused.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void requestWithoutProbeValueGetsSandbox() throws IOException, InterruptedException
	{
		// Requirement: R-I114
		try (Fixture fixture = new Fixture())
		{
			Map<String, ChildPolicy> bounds = new java.util.concurrent.ConcurrentHashMap<>();
			fixture.child = boundRecorder(fixture, bounds);
			fixture.configuration = fixture.commandConfiguration();
			fixture.policy.allow(ParentPolicy.UNSANDBOXED);
			fixture.policy.confine(fixture.policy(List.of(fixture.project)));
			try (Fixture.Running server = fixture.start())
			{
				String missing = UUID.randomUUID().toString();
				Files.writeString(fixture.probes().resolve(missing), "a".repeat(64));
				JsonNode response = server.request(missing, fixture.manifest());
				requireThat(response.path("status").asString(), "missingStatus").withContext(response, "response").
					isEqualTo("completed");
				requireThat(bounds.get("haiku").sandboxed(), "missingSandboxed").isTrue();

				String typed = UUID.randomUUID().toString();
				Files.writeString(fixture.probes().resolve(typed), "1");
				response = server.request(typed, fixture.manifest().put("model", "sonnet").put("sandbox_probe", 1));
				requireThat(response.path("status").asString(), "typedStatus").withContext(response, "response").
					isEqualTo("completed");
				requireThat(bounds.get("sonnet").sandboxed(), "typedSandboxed").isTrue();
				requireThat(entries(fixture.probes()), "probes").isEmpty();

				fixture.policy.refuseSelection(new PolicyRefusal("the harness's sandbox cannot be reproduced",
					"Run the command without a sandbox"));
				response = server.request(UUID.randomUUID().toString(), fixture.manifest().put("model", "opus"));
				requireThat(response.path("status").asString(), "refusedStatus").withContext(response, "response").
					isEqualTo("refused");
				requireThat(response.path("reason").asString(), "refusedReason").
					contains("the harness's sandbox cannot be reproduced");
				requireThat(bounds.containsKey("opus"), "refusedStarted").isFalse();
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the server checks the targets of a request's links against the reading that the request's probe
	 * selects, taken before the check: a request whose command could not create its probe file is refused a link to a
	 * file that the sandbox that would confine the parent's commands denies, even when the parent's settings turn the
	 * sandbox off.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void linkTargetsUseProbeReading() throws IOException, InterruptedException
	{
		// Requirement: R-I114
		try (Fixture fixture = new Fixture())
		{
			Path secret = Files.createDirectories(fixture.root.resolve("secret"));
			Path token = Files.writeString(secret.resolve("token"), "secret");
			fixture.policy.allow(ParentPolicy.UNSANDBOXED);
			fixture.policy.confine(new ParentPolicy(true, List.of(fixture.project), List.of(), List.of(secret),
				List.of(), HostAccess.listed(Set.of(MODEL_HOST)), false, List.of()));
			try (Fixture.Running server = fixture.start())
			{
				String id = UUID.randomUUID().toString();
				server.publish(id, fixture.manifest().put("sandbox_probe", "f".repeat(64)),
					Map.of("project/link", ArchiveLinkTarget.text(token)));
				JsonNode response = server.await(id);
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").
					contains("may not read because its sandbox denies " + secret);
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the server checks a worktree operation against the reading that the request's probe selects: a
	 * prompt optimizer whose command could not create its probe file is refused an operation where the sandbox that
	 * would confine the parent's commands lets them write the repository's configuration, even when the parent's
	 * settings turn the sandbox off.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void worktreeUsesProbeReading() throws IOException, InterruptedException
	{
		// Requirement: R-I114
		try (Fixture fixture = new Fixture())
		{
			Git git = fixture.repository();
			fixture.policy.allow(ParentPolicy.UNSANDBOXED);
			fixture.policy.confine(fixture.policy(List.of(fixture.project)));
			Path campaign = Files.createDirectories(fixture.sessionDirectory().resolve("optimizer/c1"));
			try (Fixture.Running server = fixture.start())
			{
				String message = refusal(() -> server.client().add(fixture.project, campaign));
				requireThat(message, "message").contains("lets its commands write " +
					fixture.project.resolve(".git/config"));
				requireThat(Files.exists(campaign.resolve("worktree"), LinkOption.NOFOLLOW_LINKS), "worktree").isFalse();
				requireThat(TestRepositories.worktreeCount(git), "count").isEqualTo(1L);
			}
		}
	}

	/**
	 * Verifies that the prompt optimizer of a session whose asking command runs without a sandbox fails fast: the server
	 * refuses its sandbox check and its trial launches when the command's probe file is present, and answers the check
	 * when the file is missing, even when the session's settings turn the sandbox off.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void optimizerOfUnconfinedCommandIsRefused() throws IOException, InterruptedException
	{
		// Requirement: R-I114
		try (Fixture fixture = new Fixture())
		{
			fixture.policy.allow(ParentPolicy.UNSANDBOXED);
			fixture.policy.confine(fixture.policy(List.of(fixture.project)));
			try (Fixture.Running server = fixture.start())
			{
				SandboxCheckClient client = new SandboxCheckClient(
					() -> Optional.of(new ServerChannel(server.requests(), server.exit())), fixture.json, Thread::yield);
				requireThat(client.refusal(), "confinedCheck").isEmpty();
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
		try (Fixture fixture = new Fixture())
		{
			fixture.configuration = fixture.commandConfiguration();
			try (Fixture.Running server = fixture.start())
			{
				SandboxCheckClient client = new SandboxCheckClient(
					() -> Optional.of(new ServerChannel(server.requests(), server.exit())), fixture.json, Thread::yield);
				requireThat(client.refusal(), "unconfinedCheck").isEqualTo(Optional.of(fixture.policy.sandboxAbsence()));

				int status = launch(fixture, server, RunnerArguments.OPTIMIZER_SESSION_OPTION);
				requireThat(status, "status").isNotEqualTo(0);
				requireThat(fixture.launchErrors.toString(), "errors").contains(fixture.policy.sandboxAbsence());
				requireThat(entries(fixture.probes()), "probes").isEmpty();
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the server gives the sandbox status report the outcome of the probe that the {@code sandbox-status}
	 * command ran: written when no sandbox confines the command, and denied otherwise.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void sandboxStatusGetsCommandProbe() throws IOException, InterruptedException
	{
		// Requirement: R-I114
		for (boolean unconfined : List.of(true, false))
		{
			try (Fixture fixture = new Fixture())
			{
				if (unconfined)
					fixture.configuration = fixture.commandConfiguration();
				fixture.sandboxStatus.set(probe -> "written: " + probe.written());
				try (Fixture.Running server = fixture.start())
				{
					SandboxStatusClient client = new SandboxStatusClient(
						() -> Optional.of(new ServerChannel(server.requests(), server.exit())), fixture.json,
						Thread::yield);
					requireThat(client.report(), "report").isEqualTo(Optional.of("written: " + unconfined));
					requireThat(entries(fixture.probes()), "probes").isEmpty();
					fixture.processes.end(fixture.harness);
					requireThat(server.end(), "exit").isEqualTo(0);
				}
			}
		}
	}

	/**
	 * Verifies that the server carries out each worktree operation of a campaign of its session in the session's
	 * project, outside the session's sandbox: add, recreate after sandboxed code deleted the worktree, repair after the
	 * registration came to name another location of the project, and remove of an existing and of a missing worktree.
	 * The client carries out none of them itself, sends no request for links that are intact, and removes each
	 * response that it read.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void servesWorktreeOperations() throws IOException, InterruptedException
	{
		// Requirement: R-W17
		try (Fixture fixture = new Fixture())
		{
			Git git = fixture.repository();
			fixture.policy.allow(fixture.protectingGit());
			Path campaign = Files.createDirectories(fixture.sessionDirectory().resolve("optimizer/c1"));
			Path worktree = campaign.resolve("worktree");
			try (Fixture.Running server = fixture.start())
			{
				WorktreeRegistrar client = server.client();

				client.add(fixture.project, campaign);
				requireThat(worktree.resolve("README.md"), "added").isRegularFile();
				requireThat(TestRepositories.worktreeCount(git), "addedCount").isEqualTo(2L);

				TemporaryDirectories.deleteRecursively(worktree);
				client.recreate(fixture.project, campaign);
				requireThat(worktree.resolve("README.md"), "recreated").isRegularFile();
				requireThat(TestRepositories.worktreeCount(git), "recreatedCount").isEqualTo(2L);

				requireThat(client.repair(fixture.project, campaign), "intact").isTrue();
				Path backlink = fixture.project.resolve(".git/worktrees/worktree/gitdir");
				Files.writeString(backlink, "/moved/project/.cat/sessions/" + SESSION_ID +
					"/optimizer/c1/worktree/.git\n", StandardCharsets.UTF_8);
				requireThat(GitWorktreeRegistrar.isLinked(fixture.project, campaign), "brokenLinked").isFalse();
				requireThat(client.repair(fixture.project, campaign), "repaired").isTrue();
				requireThat(GitWorktreeRegistrar.isLinked(fixture.project, campaign), "repairedLinked").isTrue();

				client.remove(fixture.project, campaign);
				requireThat(Files.exists(worktree, LinkOption.NOFOLLOW_LINKS), "removed").isFalse();
				requireThat(TestRepositories.worktreeCount(git), "removedCount").isEqualTo(1L);
				client.remove(fixture.project, campaign);
				requireThat(TestRepositories.worktreeCount(git), "missingCount").isEqualTo(1L);

				try (Stream<Path> responses = Files.list(fixture.sessionDirectory().resolve("responses")))
				{
					requireThat(responses.toList(), "responses").isEmpty();
				}
			}
		}
	}

	/**
	 * Verifies that the owner server dispatches archived inputs to its comparison service, returns its observations
	 * to the requester, and removes both copies after use.
	 *
	 * @throws IOException if the fixture cannot be prepared or the response cannot be read
	 * @throws InterruptedException if the server is interrupted
	 */
	@Test(timeOut = 60_000)
	public void servesHookComparison() throws IOException, InterruptedException
	{
		// Requirement: R-L7
		try (Fixture fixture = new Fixture())
		{
			HookComparisonRequest request = new HookComparisonRequest(fixture.project.resolve("comparison"), List.of());
			Files.writeString(Files.createDirectories(request.production()).resolve("guide"), "project guidance");
			Files.createDirectories(request.trial());
			HookComparisonResult expected = new HookComparisonResult(new HookReport(1,
				List.of(new HookDifference("startup hook", List.of("trial"), List.of("session")))), List.of(),
				List.of(), List.of("docs@market PostToolUse `./log`"));
			RequestServer.ComparisonHost comparison = (owner, _, _) -> (captured, _, scratch) ->
			{
				requireThat(owner.project(), "authenticatedOwner").isEqualTo(fixture.project);
				requireThat(captured.production().startsWith(scratch), "privateCopy").isTrue();
				requireThat(Files.readString(captured.production().resolve("guide")), "production").
					isEqualTo("project guidance");
				requireThat(Files.notExists(captured.trial().resolve("guide")), "trial").isTrue();
				return expected;
			};
			try (Fixture.Running server = fixture.start(Optional.of(comparison)))
			{
				requireThat(server.compare(request), "result").isEqualTo(expected);
				try (Stream<Path> responses = Files.list(fixture.sessionDirectory().resolve("responses")))
				{
					requireThat(responses.toList(), "responses").isEmpty();
				}
			}
		}
	}

	/**
	 * Supplies how a comparison whose response folder is replaced with a link ends.
	 *
	 * @return whether the comparison itself fails and the status of the response
	 */
	@DataProvider
	public Object[][] linkedComparisonEnds()
	{
		return new Object[][]{{false, "refused"}, {true, "failed"}};
	}

	/**
	 * Verifies that a comparison whose response folder is replaced with a link while it runs removes and writes nothing
	 * through the link, and is answered as a failure that names the link, with the comparison's own failure if it has
	 * one.
	 *
	 * @param comparisonFails indicates whether the comparison itself fails
	 * @param status          the status of the response
	 * @throws IOException          if the fixture cannot be prepared or the response cannot be read
	 * @throws InterruptedException if the server is interrupted
	 */
	@Test(dataProvider = "linkedComparisonEnds", timeOut = 60_000)
	public void answersComparisonThroughNoLink(boolean comparisonFails, String status)
		throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			HookComparisonRequest request = new HookComparisonRequest(fixture.project.resolve("comparison"), List.of());
			Files.createDirectories(request.production());
			Files.createDirectories(request.trial());
			Path other = fixture.project.resolve("other");
			Path kept = Files.writeString(Files.createDirectories(other.resolve("inputs")).resolve("kept"), "kept");
			HookComparisonResult expected = new HookComparisonResult(new HookReport(1, List.of()), List.of(), List.of(),
				List.of());
			AtomicReference<Path> link = new AtomicReference<>();
			RequestServer.ComparisonHost comparison = (_, _, _) -> (_, _, scratch) ->
			{
				Files.move(scratch, fixture.project.resolve("aside"));
				link.set(Files.createSymbolicLink(scratch, other));
				if (comparisonFails)
					throw new IOException("the comparison ended early");
				return expected;
			};
			try (Fixture.Running server = fixture.start(Optional.of(comparison)))
			{
				IOException failure = expectThrows(IOException.class, () -> server.compareKeepingResponse(request));

				requireThat(failure.getMessage(), "failure").contains("CAT follows no link").
					contains(link.get().toString());
				if (comparisonFails)
					requireThat(failure.getMessage(), "failure").contains("the comparison ended early");
				JsonNode response = fixture.json.readTree(Files.readString(link.get().resolve("response.json")));
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo(status);
			}

			requireThat(kept, "kept").isRegularFile();
			requireThat(Files.exists(other.resolve("response.json"), LinkOption.NOFOLLOW_LINKS), "writtenResponse").
				isFalse();
		}
	}

	/**
	 * Verifies that the server runs a hook comparison with the Git program that its check of the session's policy
	 * accepts for that comparison, and refuses a comparison, without running it, once the check refuses the Git program.
	 *
	 * @throws IOException if the fixture cannot be prepared or the response cannot be read
	 * @throws InterruptedException if the server is interrupted
	 */
	@Test(timeOut = 60_000)
	public void comparesHooksWithCheckedGit() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			HookComparisonRequest request = new HookComparisonRequest(fixture.project.resolve("comparison"), List.of());
			Files.createDirectories(request.production());
			Files.createDirectories(request.trial());
			Path checked = fixture.root.resolve("checked/git");
			var untrusted = new AtomicBoolean();
			fixture.gitCheck = _ ->
			{
				if (untrusted.get())
					throw new PolicyRefusal("the Git program is writable", "Remove the grant");
				return Optional.of(checked);
			};
			List<String> programs = Collections.synchronizedList(new ArrayList<>());
			RequestServer.ComparisonHost comparison = (_, _, _) -> (_, _, _) ->
			{
				programs.add(Git.program());
				return new HookComparisonResult(new HookReport(1, List.of()), List.of(), List.of(), List.of());
			};
			try (Fixture.Running server = fixture.start(Optional.of(comparison)))
			{
				server.compare(request);
				untrusted.set(true);
				IOException refusal = expectThrows(IOException.class, () -> server.compare(request));

				requireThat(refusal.getMessage(), "refusal").contains("the Git program is writable");
				requireThat(programs, "programs").isEqualTo(List.of(checked.toString()));
			}
		}
	}

	/**
	 * Verifies that the server refuses, with the reason and having changed nothing, a worktree request for a campaign
	 * that is not its session's, one whose campaign directory or worktree is a link, an add over an existing worktree,
	 * and any request of a session whose sandbox lets its commands write the repository's configuration.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesWorktreeRequests() throws IOException, InterruptedException
	{
		// Requirement: R-W17
		try (Fixture fixture = new Fixture())
		{
			Git git = fixture.repository();
			fixture.policy.allow(fixture.protectingGit());
			Path optimizer = Files.createDirectories(fixture.sessionDirectory().resolve("optimizer"));
			Path other = Files.createDirectories(fixture.project.resolve(".cat/sessions/" +
				"1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed/optimizer/c2"));
			Path target = Files.createDirectories(fixture.root.resolve("elsewhere"));
			Path linked = Files.createSymbolicLink(optimizer.resolve("c3"), target);
			Path campaign = Files.createDirectories(optimizer.resolve("c4"));
			Files.createSymbolicLink(Files.createDirectories(optimizer.resolve("c5")).resolve("worktree"), target);
			try (Fixture.Running server = fixture.start())
			{
				WorktreeRegistrar client = server.client();
				for (Path refused : List.of(optimizer.resolve("unknown"), other, linked, optimizer.resolve("c5")))
				{
					String message = refusal(() -> client.remove(fixture.project, refused));
					requireThat(message, "message").contains("is not this session's");
				}
				client.add(fixture.project, campaign);
				String existing = refusal(() -> client.add(fixture.project, campaign));
				requireThat(existing, "existing").contains("already exists");
				requireThat(TestRepositories.worktreeCount(git), "count").isEqualTo(2L);
				try (Stream<Path> entries = Files.list(target))
				{
					requireThat(entries.toList(), "target").isEmpty();
				}
			}
		}
		try (Fixture fixture = new Fixture())
		{
			Git git = fixture.repository();
			Path campaign = Files.createDirectories(fixture.sessionDirectory().resolve("optimizer/c1"));
			try (Fixture.Running server = fixture.start())
			{
				String message = refusal(() -> server.client().add(fixture.project, campaign));
				requireThat(message, "message").contains("lets its commands write " +
					fixture.project.resolve(".git/config"));
				requireThat(Files.exists(campaign.resolve("worktree"), LinkOption.NOFOLLOW_LINKS), "worktree").isFalse();
				requireThat(TestRepositories.worktreeCount(git), "count").isEqualTo(1L);
			}
		}
	}

	/**
	 * Verifies that the server refuses to remove a worktree whose registration is locked, with the reason, and leaves the
	 * worktree and its registration.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesLockedWorktreeRemoval() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Git git = fixture.repository();
			fixture.policy.allow(fixture.protectingGit());
			Path campaign = Files.createDirectories(fixture.sessionDirectory().resolve("optimizer/c1"));
			try (Fixture.Running server = fixture.start())
			{
				WorktreeRegistrar client = server.client();
				client.add(fixture.project, campaign);
				git.run("worktree", "lock", campaign.resolve("worktree").toString());

				String message = refusal(() -> client.remove(fixture.project, campaign));

				requireThat(message, "message").contains("is locked");
				requireThat(campaign.resolve("worktree/README.md"), "readme").isRegularFile();
				requireThat(TestRepositories.worktreeCount(git), "count").isEqualTo(2L);
			}
		}
	}

	/**
	 * Verifies that the server refuses every worktree operation, with the reason and having changed nothing, for a
	 * session whose sandbox protects the repository's configuration but lets its commands write the repository's
	 * hooks, which Git runs.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesWritableGitHooks() throws IOException, InterruptedException
	{
		// Requirement: R-W17
		try (Fixture fixture = new Fixture())
		{
			Git git = fixture.repository();
			Path campaign = Files.createDirectories(fixture.sessionDirectory().resolve("optimizer/c1"));
			fixture.policy.allow(fixture.protectingGitConfigurationOnly());
			try (Fixture.Running server = fixture.start())
			{
				String message = refusal(() -> server.client().add(fixture.project, campaign));

				requireThat(message, "message").contains("lets its commands write " +
					fixture.project.resolve(".git/hooks"));
				requireThat(Files.exists(campaign.resolve("worktree"), LinkOption.NOFOLLOW_LINKS), "worktree").isFalse();
				requireThat(TestRepositories.worktreeCount(git), "count").isEqualTo(1L);
			}
		}
		// The same refusal applies to an operation on a worktree that already exists
		try (Fixture fixture = new Fixture())
		{
			Git git = fixture.repository();
			Path campaign = Files.createDirectories(fixture.sessionDirectory().resolve("optimizer/c1"));
			Path worktree = campaign.resolve("worktree");
			new GitWorktreeRegistrar(Yielding.fileReplacer()).add(fixture.project, campaign);
			// A repair of a worktree that is still linked needs no request, so link it elsewhere
			Files.writeString(fixture.project.resolve(".git/worktrees/worktree/gitdir"),
				"/moved/project/.cat/sessions/" + SESSION_ID + "/optimizer/c1/worktree/.git\n", StandardCharsets.UTF_8);
			fixture.policy.allow(fixture.protectingGitConfigurationOnly());
			try (Fixture.Running server = fixture.start())
			{
				WorktreeRegistrar client = server.client();
				for (WorktreeOperation operation : List.<WorktreeOperation>of(
					() -> client.recreate(fixture.project, campaign),
					() -> client.repair(fixture.project, campaign),
					() -> client.remove(fixture.project, campaign)))
				{
					requireThat(refusal(operation), "reason").contains("lets its commands write " +
						fixture.project.resolve(".git/hooks"));
					requireThat(worktree.resolve("README.md"), "worktree").isRegularFile();
					requireThat(TestRepositories.worktreeCount(git), "count").isEqualTo(2L);
					requireThat(GitWorktreeRegistrar.isLinked(fixture.project, campaign), "linked").isFalse();
				}
			}
		}
	}

	/**
	 * Verifies that the server refuses a worktree operation, having changed nothing, for a session whose commands may
	 * write a folder that holds a link on the way to the repository's configuration or to one of its hooks, although
	 * they may write neither file.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesGitFilesThroughWritableLinks() throws IOException, InterruptedException
	{
		// Requirement: R-W17
		for (String linked : List.of("config", "hook"))
		{
			try (Fixture fixture = new Fixture())
			{
				Git git = fixture.repository();
				Path campaign = Files.createDirectories(fixture.sessionDirectory().resolve("optimizer/c1"));
				Path writable;
				if (linked.equals("config"))
				{
					// The repository's folder holds the link, and the session may write it
					Path config = fixture.project.resolve(".git/config");
					Path moved = Files.move(config, fixture.root.resolve("git-config"));
					Files.createSymbolicLink(config, moved);
					writable = fixture.project.resolve(".git");
				}
				else
				{
					Path hook = Files.writeString(fixture.root.resolve("pre-commit"), "");
					Path second = Files.createSymbolicLink(fixture.project.resolve("hook-link"), hook);
					Files.createSymbolicLink(Files.createDirectories(fixture.project.resolve(".git/hooks")).
						resolve("pre-commit"), second);
					writable = fixture.project;
				}
				fixture.policy.allow(fixture.protectingGit());
				try (Fixture.Running server = fixture.start())
				{
					String message = refusal(() -> server.client().add(fixture.project, campaign));

					requireThat(message, "message").withContext(linked, "linked").contains("symbolic link").
						contains("Deny the session's commands writes to " + writable + ",");
					requireThat(Files.exists(campaign.resolve("worktree"), LinkOption.NOFOLLOW_LINKS), "worktree").
						isFalse();
					requireThat(TestRepositories.worktreeCount(git), "count").isEqualTo(1L);
				}
			}
		}
	}

	/**
	 * Verifies that the server refuses a worktree request whose document holds another field, names another
	 * operation or an identifier that is not shaped like a campaign identifier, or whose archive holds another entry.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void refusesMalformedWorktreeRequests() throws IOException, InterruptedException
	{
		// Requirement: R-W17
		try (Fixture fixture = new Fixture())
		{
			fixture.repository();
			fixture.policy.allow(fixture.protectingGit());
			Files.createDirectories(fixture.sessionDirectory().resolve("optimizer/c1"));
			try (Fixture.Running server = fixture.start())
			{
				ObjectNode extra = fixture.json.createObjectNode().put("operation", "add").put("campaign", "c1").
					put("path", "/elsewhere");
				ObjectNode operation = fixture.json.createObjectNode().put("operation", "prune").put("campaign", "c1");
				ObjectNode identifier = fixture.json.createObjectNode().put("operation", "add").
					put("campaign", "../c1");
				List<String> reasons = new ArrayList<>();
				for (ObjectNode manifest : List.of(extra, operation, identifier))
				{
					JsonNode response = server.worktreeRequest(manifest, false);
					requireThat(response.path("status").asString(), "status").isEqualTo("refused");
					reasons.add(response.path("reason").asString());
				}
				JsonNode response = server.worktreeRequest(fixture.json.createObjectNode().put("operation", "add").
					put("campaign", "c1"), true);
				requireThat(response.path("status").asString(), "entryStatus").isEqualTo("refused");
				requireThat(reasons.get(0), "extra").contains("may not choose path");
				requireThat(reasons.get(1), "operation").contains("not prune");
				requireThat(reasons.get(2), "identifier").contains("campaign identifier");
				requireThat(response.path("reason").asString(), "entry").contains("holds only request.json");
				requireThat(Files.exists(fixture.sessionDirectory().resolve("optimizer/c1/worktree")), "worktree").
					isFalse();
			}
		}
	}

	/**
	 * Verifies that the server opens a new session directory with the Git program that its check of the session's policy
	 * accepts, and does not start the {@code git} that its {@code PATH} names.
	 *
	 * @throws IOException if the fixture cannot be created or the server does not serve
	 */
	@Test(timeOut = 60_000)
	public void startsCheckedGitForSessionDirectory() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.repository();
			Path ignore = fixture.project.resolve(".gitignore");
			Files.delete(ignore);
			fixture.serverGit = SessionIgnore.GIT_PROCESS;
			// The accepted program does not exist, so CAT cannot start Git and leaves the project as it is
			Path checked = fixture.root.resolve("checked/git");
			fixture.gitCheck = _ -> Optional.of(checked);
			try (Fixture.Running _ = fixture.start())
			{
				requireThat(Files.exists(ignore), "ignoreExists").isFalse();
			}
		}
	}

	/**
	 * Verifies that the server carries out a worktree operation with the Git program that its check of the session's
	 * policy accepts, and does not start the {@code git} that its {@code PATH} names.
	 *
	 * @throws IOException if the fixture cannot be created or a request cannot be served
	 */
	@Test(timeOut = 60_000)
	public void startsCheckedGitForWorktree() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.repository();
			fixture.policy.allow(fixture.protectingGit());
			Path campaign = Files.createDirectories(fixture.sessionDirectory().resolve("optimizer/c1"));
			Path checked = fixture.root.resolve("checked/git");
			fixture.gitCheck = _ -> Optional.of(checked);
			try (Fixture.Running server = fixture.start())
			{
				String message = failure(() -> server.client().add(fixture.project, campaign));

				requireThat(message, "message").contains(checked.toString());
			}
		}
	}

	/**
	 * Verifies that the server refuses a worktree operation, saying why, when its check of the session's policy, which
	 * accepted the Git program when the server started, refuses it for the operation, and creates no worktree.
	 *
	 * @throws IOException if the fixture cannot be created or a request cannot be served
	 */
	@Test(timeOut = 60_000)
	public void refusesWorktreeOnGitThatBecameUntrusted() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			Git git = fixture.repository();
			fixture.policy.allow(fixture.protectingGit());
			Path campaign = Files.createDirectories(fixture.sessionDirectory().resolve("optimizer/c1"));
			var untrusted = new AtomicBoolean();
			fixture.gitCheck = acceptsGitUntil(untrusted);
			try (Fixture.Running server = fixture.start())
			{
				untrusted.set(true);

				String message = failure(() -> server.client().add(fixture.project, campaign));

				requireThat(message, "message").contains("the Git program is writable");
				requireThat(Files.exists(campaign.resolve("worktree"), LinkOption.NOFOLLOW_LINKS), "worktreeExists").
					isFalse();
				requireThat(TestRepositories.worktreeCount(git), "worktreeCount").isEqualTo(1L);
			}
		}
	}

	/**
	 * Verifies that the server starts a requested session's runner with the Git program that its check of the session's
	 * policy accepts, so that the runner receives it.
	 *
	 * @throws IOException          if the fixture cannot be created or a request cannot be served
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 60_000)
	public void startsRunnerWithCheckedGit() throws IOException, InterruptedException
	{
		try (Fixture fixture = new Fixture())
		{
			Path checked = fixture.root.resolve("checked/git");
			fixture.gitCheck = _ -> Optional.of(checked);
			var program = new AtomicReference<String>();
			AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
			fixture.child = arguments ->
			{
				program.set(Git.program());
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				FakeHarnessCli process = new FakeHarnessCli(exitOnCompleteRecord(fixture.json, child));
				child.set(process);
				return process;
			};
			try (Fixture.Running server = fixture.start())
			{
				JsonNode response = server.request(fixture.manifest());
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");
				requireThat(program.get(), "program").isEqualTo(checked.toString());
				fixture.processes.end(fixture.harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
		}
	}

	/**
	 * Verifies that the server refuses a launch, with the reason and without starting a runner, once its check of the
	 * session's policy refuses the Git program that it accepted when it started, such as after a folder on {@code PATH}
	 * became writable by the session's commands.
	 *
	 * @throws IOException if the fixture cannot be created or a request cannot be served
	 */
	@Test(timeOut = 60_000)
	public void refusesLaunchOnGitThatBecameUntrusted() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			AtomicBoolean untrusted = new AtomicBoolean();
			fixture.gitCheck = acceptsGitUntil(untrusted);
			fixture.child = _ -> new ExitedProcess(new ProcessBuilder(), 1, "", "");
			try (Fixture.Running server = fixture.startForRequest())
			{
				untrusted.set(true);
				JsonNode response = server.request(fixture.manifest());
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("refused");
				requireThat(response.path("reason").asString(), "reason").contains("the Git program is writable");
			}
		}
	}

	/**
	 * Verifies that the server does not start when the session's commands may write the Git program that it would run: it
	 * names the file, says that the session requests no child sessions, and neither creates the session directory nor
	 * changes the project's {@code .gitignore}.
	 *
	 * @throws IOException if the fixture cannot be created or the server fails
	 */
	@Test(timeOut = 60_000)
	public void refusesGitThatSessionMayWrite() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.repository();
			fixture.policy.allow(fixture.protectingGit());
			Path tools = Files.createDirectory(fixture.project.resolve("tools"));
			Path writable = writeGit(tools);

			String errors = fixture.refusalOfGit(tools.toString());

			requireThat(errors, "errors").contains(writable.toString());
		}
	}

	/**
	 * Verifies that the server does not start when its {@code PATH} leads to Git through a folder that it names by a
	 * relative path, which the server would check in one working folder and could start from another, and that it names
	 * the file by that path.
	 *
	 * @throws IOException if the fixture cannot be created or the server fails
	 */
	@Test(timeOut = 60_000)
	public void refusesGitOnRelativePath() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.repository();
			fixture.policy.allow(fixture.protectingGit());
			Path checked = Files.createDirectory(fixture.root.resolve("checked"));
			Path git = writeGit(checked);
			String relative = RelativePathEntries.naming(checked);

			String errors = fixture.refusalOfGit(relative);

			requireThat(errors, "errors").contains(Path.of(relative).resolve(git.getFileName()).toString()).
				contains("relative path");
		}
	}

	/**
	 * Verifies that the server names the Git file on its {@code PATH} when that file is a link to a program that the
	 * session's commands may write.
	 *
	 * @throws IOException if the fixture cannot be created or the server fails
	 */
	@Test(timeOut = 60_000)
	public void namesLinkToWritableGit() throws IOException
	{
		try (Fixture fixture = new Fixture())
		{
			fixture.repository();
			fixture.policy.allow(fixture.protectingGit());
			Path target = writeGit(Files.createDirectory(fixture.project.resolve("tools")));
			Path bin = Files.createDirectory(fixture.root.resolve("bin"));
			Path link = Files.createSymbolicLink(bin.resolve(target.getFileName()), target);

			String errors = fixture.refusalOfGit(bin.toString());

			requireThat(errors, "errors").contains(link.toString());
		}
	}

	/**
	 * Returns a check of the server's Git program that accepts it until a test marks it untrusted, as when a folder on
	 * {@code PATH} becomes writable by the session's commands while the server runs.
	 *
	 * @param untrusted whether the check refuses the program
	 * @return the check, which names no program while it accepts
	 */
	private static RequestedRunner.ProgramCheck acceptsGitUntil(AtomicBoolean untrusted)
	{
		return _ ->
		{
			if (untrusted.get())
				throw new PolicyRefusal("the Git program is writable", "Remove the grant");
			return Optional.empty();
		};
	}

	/**
	 * Writes an executable file that a search for Git finds in its folder.
	 *
	 * @param folder the folder
	 * @return the file
	 * @throws IOException if the file cannot be written
	 */
	private static Path writeGit(Path folder) throws IOException
	{
		String name = "git";
		if (Platform.current().isWindows())
			name += ".exe";
		Path git = Files.writeString(folder.resolve(name), "");
		requireThat(git.toFile().setExecutable(true), "executable").isTrue();
		return git;
	}

	/**
	 * Runs a worktree operation that must fail.
	 *
	 * @param operation the operation
	 * @return the failure's message
	 */
	private static String failure(WorktreeOperation operation)
	{
		try
		{
			operation.run();
		}
		catch (IOException e)
		{
			return String.valueOf(e.getMessage());
		}
		throw new AssertionError("The worktree operation succeeded");
	}

	/**
	 * Runs a worktree operation that must be refused.
	 *
	 * @param operation the operation
	 * @return the refusal's message
	 * @throws IOException if the operation fails otherwise
	 */
	private static String refusal(WorktreeOperation operation) throws IOException
	{
		try
		{
			operation.run();
		}
		catch (WorktreeRefusedException e)
		{
			return e.getMessage();
		}
		throw new AssertionError("The worktree operation was not refused");
	}

	/**
	 * A worktree operation of a test.
	 */
	@FunctionalInterface
	private interface WorktreeOperation
	{
		/**
		 * Runs the operation.
		 *
		 * @throws IOException if the operation fails or is refused
		 */
		void run() throws IOException;
	}

	/**
	 * The channel of a client to a server that runs on a thread of the test.
	 *
	 * @param requests         the server's requests directory
	 * @param exit             the server's exit status
	 * @param removesResponses indicates whether the client removes a response directory once it has read the answer
	 */
	private record ServerChannel(Path requests, Future<Integer> exit, boolean removesResponses)
		implements WorktreeRequestClient.Channel
	{
		/**
		 * Creates a channel whose client removes a response directory once it has read the answer.
		 *
		 * @param requests the server's requests directory
		 * @param exit     the server's exit status
		 */
		private ServerChannel(Path requests, Future<Integer> exit)
		{
			this(requests, exit, true);
		}

		@Override
		public boolean isServed()
		{
			return !exit.isDone();
		}

		@Override
		public void close()
		{
		}
	}

	/**
	 * A launcher's clock that stands still until the launcher first hands a session's results on, and from then on
	 * moves forward by two seconds each time it is read. The copy of a few files then lasts long enough to report its
	 * progress, while the launcher's wait for a response that it cannot read yet sees no time pass.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	private static final class HandOnClock implements InstantSource
	{
		private final AtomicReference<Instant> now = new AtomicReference<>(Instant.EPOCH);
		private final AtomicBoolean handingOn = new AtomicBoolean();

		@Override
		public Instant instant()
		{
			if (!handingOn.get())
				return now.get();
			return now.getAndUpdate(time -> time.plusSeconds(2));
		}

		/**
		 * Returns a mover that starts this clock before it moves.
		 *
		 * @param mover the mover that moves the results
		 * @return the mover that starts this clock
		 */
		ResultsCopy.Mover watch(ResultsCopy.Mover mover)
		{
			return (source, target) ->
			{
				handingOn.set(true);
				mover.move(source, target);
			};
		}
	}

	/**
	 * The registrar that a client uses in place, which a client that sends requests never calls.
	 */
	private static final class NoInPlace implements WorktreeRegistrar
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
	 * Waits, for a bounded time, until the server empties a folder once it has answered the request that the folder
	 * belongs to. The server keeps the folder itself, at its path.
	 *
	 * @param folder the folder
	 * @return {@code true} if the folder still holds anything when the wait ends
	 */
	private static boolean awaitEmptied(Path folder)
	{
		long deadline = System.nanoTime() + WAIT.toNanos();
		while (holdsAnything(folder) && System.nanoTime() < deadline)
			Thread.yield();
		return holdsAnything(folder);
	}

	/**
	 * Indicates whether a folder holds anything.
	 *
	 * @param folder the folder
	 * @return {@code true} if the folder exists and holds an entry
	 */
	private static boolean holdsAnything(Path folder)
	{
		try (Stream<Path> entries = Files.list(folder))
		{
			return entries.findAny().isPresent();
		}
		catch (IOException _)
		{
			return false;
		}
	}

	/**
	 * Returns the value of an option.
	 *
	 * @param arguments the options
	 * @param name      the option's name
	 * @return its value
	 */
	private static String option(List<String> arguments, String name)
	{
		int index = arguments.indexOf(name);
		requireThat(index, "index").withContext(arguments, "arguments").isNotNegative();
		return arguments.get(index + 1);
	}

	/**
	 * Returns every value of a repeatable option.
	 *
	 * @param arguments the options
	 * @param name      the option's name
	 * @return its values, in order
	 */
	private static List<Path> values(List<String> arguments, String name)
	{
		List<Path> values = new ArrayList<>();
		for (int index = 0; index < arguments.size() - 1; ++index)
		{
			if (arguments.get(index).equals(name))
				values.add(Path.of(arguments.get(index + 1)));
		}
		return values;
	}

	/**
	 * Indicates whether a file is one of the paths or lies inside one.
	 *
	 * @param paths the files and folders
	 * @param file  the file
	 * @return {@code true} if one of the paths holds the file
	 */
	private static boolean covers(List<Path> paths, Path file)
	{
		return paths.stream().anyMatch(file::startsWith);
	}

	/**
	 * Reads the policy bound of a requested session as its runner does.
	 *
	 * @param fixture   the session that runs the server
	 * @param arguments the runner's options
	 * @return the policy
	 * @throws IOException if the bound cannot be read
	 */
	private static ChildPolicy bound(Fixture fixture, List<String> arguments) throws IOException
	{
		return PolicyBoundFile.read(fixture.json, Path.of(option(arguments, PolicyBoundFile.OPTION)),
			option(arguments, RunnerInputFile.digestOption(PolicyBoundFile.OPTION)));
	}

	/**
	 * Starts a requested session's runner in a test.
	 */
	@FunctionalInterface
	private interface Child
	{
		/**
		 * Starts the runner.
		 *
		 * @param arguments the runner's options
		 * @return the runner's process
		 * @throws IOException if the runner cannot start
		 */
		Process start(List<String> arguments) throws IOException;
	}

	/**
	 * What the server gave a runner that it started.
	 *
	 * @param arguments      the runner's options
	 * @param program        the harness program that the server passed to the runner, which it read while the file that
	 *                       names it existed, or empty if it passed none
	 * @param withheldReason why the server withheld the session requests that the runner's session was granted, which it
	 *                       read while the file that states it existed, or empty if the server stated no reason
	 */
	private record StartedRunner(List<String> arguments, Optional<Path> program, Optional<String> withheldReason)
	{
	}

	/**
	 * A session that runs a request server, with its project, transcript, plugin and harness process.
	 */
	private static final class Fixture implements AutoCloseable
	{
		private final TemporaryDirectories cleanup = new TemporaryDirectories();
		private final JsonMapper json = JsonMapper.builder().build();
		/**
		 * Runs the server and the output observer on platform threads so their polling leaves the broker's virtual
		 * thread scheduler available to handle requests.
		 */
		private final ExecutorService executor = Executors.newThreadPerTaskExecutor(Thread.ofPlatform().factory());
		private final Path root;
		private Path project;
		private final Path home;
		private final Path plugin;
		/**
		 * The folders of the plugin that the harness has installed.
		 */
		private List<Path> installed;
		private final Path transcript;
		private final FakeProcessTable processes = new FakeProcessTable();
		private final ProcessIdentity harness;
		private FakeParentPolicySource policy;
		private Optional<String> hostRefusal = Optional.empty();
		private Platform platform = Platform.current();
		private Set<String> running = Set.of("claude");
		private Optional<PolicyRefusal> sessionRefusal = Optional.empty();
		private Optional<String> askingThread = Optional.empty();
		private Pause pause = Thread::yield;
		private Optional<Path> peer = Optional.empty();
		/**
		 * Indicates whether the Codex CAT plugin is installed, so that its runner can be selected.
		 */
		private boolean peerInstalled = true;
		/**
		 * The check of the {@code codex} program that a selected Codex runner starts, or empty to use
		 * {@link #programCheck}.
		 */
		private Optional<RequestedRunner.ProgramCheck> codexCheck = Optional.empty();
		/**
		 * The check of the harness program that each selected runner starts.
		 */
		private RequestedRunner.ProgramCheck programCheck = RequestedRunner.ProgramCheck.UNCHECKED;
		/**
		 * The check of the Git program that the server starts.
		 */
		private RequestedRunner.ProgramCheck gitCheck = RequestedRunner.ProgramCheck.UNCHECKED;
		/**
		 * Answers what Git ignores in the project of the session directory that the server opens.
		 */
		private SessionIgnore.GitQueries serverGit = GitProjects.IGNORING;
		/**
		 * The configuration folder of the session's harness, whose plugin data folder holds the folder in which the server
		 * reads the files of its session's sandbox probes. By default the session's commands cannot create files there,
		 * as a sandbox that denies them the folder keeps them from doing.
		 */
		private Path configuration;
		/**
		 * The errors of the launches that the test sent.
		 */
		private final StringBuilder launchErrors = new StringBuilder();
		private final AtomicReference<RequestServer.SandboxStatus> sandboxStatus = new AtomicReference<>(_ ->
			"the sandbox status");
		private final AtomicInteger needsCalls = new AtomicInteger();
		/**
		 * The options of each runner that the server asks for a child's needs, in the order that it asks.
		 */
		private final List<List<String>> needsArguments = new CopyOnWriteArrayList<>();
		/**
		 * The files that the runner reports reading for the child's credential.
		 */
		private List<Path> needsLogins = List.of();
		/**
		 * The files of a named source home that the runner reports reading, which the requesting session's commands must
		 * not be able to change.
		 */
		private List<Path> needsSourceHomeFiles = List.of();
		private final AtomicInteger peerSelections = new AtomicInteger();
		/**
		 * The login services that the server started.
		 */
		private final List<CodexLoginService> loginServices = new CopyOnWriteArrayList<>();
		/**
		 * The first folder in which the server let each login service create its folder.
		 */
		private final List<Path> loginParents = new CopyOnWriteArrayList<>();
		/**
		 * The second folder in which the server lets each login service create its folder, or {@code null} for a new short
		 * folder.
		 */
		private Path loginFallback;
		/**
		 * The readers of the top-level session's policy that the server gave its login services.
		 */
		private final List<CodexLoginService.TopLevelPolicy> topLevels = new CopyOnWriteArrayList<>();
		/**
		 * The login-service variables of each runner that the server selected, in the order that it selected them.
		 */
		private final List<Map<String, String>> runnerVariables = new CopyOnWriteArrayList<>();
		private Child child = _ ->
		{
			throw new AssertionError("No session was expected");
		};

		/**
		 * Creates the session.
		 *
		 * @throws IOException if its files cannot be created
		 */
		private Fixture() throws IOException
		{
			root = cleanup.add(Files.createTempDirectory("request-server-")).toRealPath();
			project = Files.createDirectories(root.resolve("project/.cat")).getParent();
			Files.writeString(project.resolve("README.md"), "project\n");
			home = Files.createDirectories(root.resolve("home"));
			plugin = Files.createDirectories(root.resolve("plugin"));
			installed = List.of(plugin);
			transcript = Files.writeString(Files.createDirectories(root.resolve("transcripts")).
				resolve(SESSION_ID + ".jsonl"), "{}\n");
			harness = processes.start(4242);
			policy = new FakeParentPolicySource("Claude Code", policy(List.of(project)));
			configuration = root.resolve("denied-configuration");
		}

		/**
		 * Returns the configuration folder of the session's harness, in whose plugin data folder the session's commands
		 * create the files of their sandbox probes. A server whose {@link #configuration} is this folder finds the files
		 * that the commands of the test, which no sandbox confines, create there.
		 *
		 * @return the folder
		 */
		private Path commandConfiguration()
		{
			return home.resolve(".harness-a");
		}

		/**
		 * Returns the folder in which the server reads the files of its session's sandbox probes.
		 *
		 * @return the folder
		 */
		private Path probes()
		{
			return SessionDirectory.sandboxProbes(configuration, SESSION_ID);
		}

		/**
		 * Installs a peer with a separate bound runtime, both outside the owning session's write roots.
		 *
		 * @return the peer's runtime
		 * @throws IOException if the peer or runtime cannot be created
		 */
		private Path installPeer() throws IOException
		{
			Path artifact = root.resolve("peer");
			Path runtime = FakeRelease.runtime(root.resolve("peer-runtime"), Platform.current());
			RuntimeBinding.write(artifact, runtime);
			Files.createFile(artifact.resolve("bin/runner"));
			peer = Optional.of(artifact);
			return runtime;
		}

		/**
		 * Puts a {@code codex} program in a folder, which is the search path of the check that a selected Codex runner's
		 * program passes.
		 *
		 * @param folder the folder
		 * @return the program
		 * @throws IOException if the program cannot be created
		 */
		private Path installCodexProgram(Path folder) throws IOException
		{
			String name = "codex";
			if (Platform.current().isWindows())
				name += ".exe";
			// A file that holds a null byte is a native program, which runs from no other file
			Path program = Files.writeString(Files.createDirectories(folder).resolve(name), "native\0");
			requireThat(program.toFile().setExecutable(true), "executable").isTrue();
			codexCheck = Optional.of(RequestedRunner.ProgramCheck.onSearchPath("codex", Map.of("PATH",
				folder.toString())));
			return program;
		}

		/**
		 * Makes each session that the server starts write its receipt and complete, so that the status of a request's
		 * response tells a session from a refusal.
		 */
		private void completeSessions()
		{
			AtomicReference<FakeHarnessCli> process = new AtomicReference<>();
			child = arguments ->
			{
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				process.set(new FakeHarnessCli(exitOnCompleteRecord(json, process)));
				return process.get();
			};
		}

		/**
		 * Has the server start one session, which completes, and ends the server's session.
		 *
		 * @param manifest the request's manifest
		 * @return what the server gave the runner that it started
		 * @throws IOException          if the request cannot be served
		 * @throws InterruptedException if the test is interrupted
		 */
		private StartedRunner launch(ObjectNode manifest) throws IOException, InterruptedException
		{
			AtomicReference<StartedRunner> started = new AtomicReference<>();
			AtomicReference<FakeHarnessCli> process = new AtomicReference<>();
			child = arguments ->
			{
				String[] options = arguments.toArray(String[]::new);
				started.set(new StartedRunner(List.copyOf(arguments), CheckedProgramFile.read(options),
					WithheldRequestsReasonFile.read(options)));
				Files.writeString(Path.of(option(arguments, "--receipt")), "{}");
				process.set(new FakeHarnessCli(exitOnCompleteRecord(json, process)));
				return process.get();
			};
			try (Running server = start())
			{
				JsonNode response = server.request(manifest);
				requireThat(response.path("status").asString(), "status").withContext(response, "response").
					isEqualTo("completed");
				processes.end(harness);
				requireThat(server.end(), "exit").isEqualTo(0);
			}
			return started.get();
		}

		/**
		 * Returns a sandboxed policy that may reach the model's host.
		 *
		 * @param writeRoots the folders that the session may write
		 * @return the policy
		 */
		private ParentPolicy policy(List<Path> writeRoots)
		{
			return new ParentPolicy(true, writeRoots, List.of(), List.of(), List.of(),
				HostAccess.listed(Set.of(MODEL_HOST)), false, List.of());
		}

		/**
		 * Makes the session's project a repository with one commit.
		 *
		 * @return the repository's Git
		 * @throws IOException if Git fails
		 */
		private Git repository() throws IOException
		{
			return TestRepositories.initialize(project, root.resolve("no-excludes"));
		}

		/**
		 * Returns a sandboxed policy that lets the session write its project but not the repository's configuration
		 * or hooks, as a harness's sandbox protects them.
		 *
		 * @return the policy
		 */
		private ParentPolicy protectingGit()
		{
			return new ParentPolicy(true, List.of(project), List.of(project.resolve(".git/config"),
				project.resolve(".git/hooks")), List.of(), List.of(), HostAccess.listed(Set.of(MODEL_HOST)), false,
				List.of());
		}

		/**
		 * Returns a sandboxed policy that lets the session write its project and protects the repository's
		 * configuration but not its hooks.
		 *
		 * @return the policy
		 */
		private ParentPolicy protectingGitConfigurationOnly()
		{
			return new ParentPolicy(true, List.of(project), List.of(project.resolve(".git/config")), List.of(),
				List.of(), HostAccess.listed(Set.of(MODEL_HOST)), false, List.of());
		}

		/**
		 * Creates a folder whose path is short enough to hold a login service's socket, which the service falls back to
		 * when the session's directory is too deep, so that the server reads and sweeps no folder of the machine's user.
		 *
		 * @return the folder
		 * @throws IOException if it cannot be created
		 */
		private Path shortFolder() throws IOException
		{
			Path base = Path.of(System.getProperty("java.io.tmpdir"));
			if (!Platform.current().isWindows())
				base = Path.of("/tmp");
			Path folder = Files.createTempDirectory(base, "login-short-");
			// The server's thread starts the service, while the test's thread may add folders to the same scope
			synchronized (cleanup)
			{
				return cleanup.add(folder);
			}
		}

		/**
		 * Returns the session's CAT session directory.
		 *
		 * @return the directory
		 */
		private Path sessionDirectory()
		{
			return project.resolve(".cat/sessions").resolve(SESSION_ID);
		}

		/**
		 * Puts a link where the temporary folder of the session's directory belongs, as a session's commands may.
		 *
		 * @return the link
		 * @throws IOException if the link cannot be created
		 */
		private Path plantTemporaryFolderLink() throws IOException
		{
			Path outside = Files.createDirectories(root.resolve("outside"));
			Path directory = Files.createDirectories(sessionDirectory());
			return Files.createSymbolicLink(directory.resolve("temp"), outside);
		}

		/**
		 * Returns how a command of the session opens its tool scope.
		 *
		 * @return the scopes
		 */
		private RequestServer.SessionScope scopes()
		{
			Map<String, String> environment = Map.of(HARNESS_A.sessionVariable(), SESSION_ID, "HOME", home.toString(),
				"USERPROFILE", home.toString());
			return linkNotices ->
			{
				SessionRecords.write(HARNESS_A, home.resolve(".harness-a"), SESSION_ID, project);
				return ToolScope.forSession(environment, List.of(HARNESS_A), Yielding.waiting(), GitProjects.IGNORING,
					linkNotices);
			};
		}

		/**
		 * Returns what the plugin gives the server.
		 *
		 * @return the host
		 */
		private RequestServer.Host host()
		{
			Map<String, String> environment = Map.of(HARNESS_A.sessionVariable(), SESSION_ID, "HOME", home.toString(),
				"USERPROFILE", home.toString());
			try
			{
				SessionRecords.write(HARNESS_A, home.resolve(".harness-a"), SESSION_ID, project);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
			RequestedRunner.Start starter = (arguments, _) ->
			{
				if (arguments.getFirst().equals(ChildNeedsReport.OPTION))
				{
					needsCalls.incrementAndGet();
					needsArguments.add(List.copyOf(arguments));
					new ChildNeedsReport(List.of(), Set.of(MODEL_HOST), needsLogins, needsSourceHomeFiles).
						write(json,
						Path.of(arguments.get(1)));
					return new ExitedProcess(new ProcessBuilder(), 0, "", "");
				}
				return child.start(arguments);
			};
			return new RequestServer.Host("claude", running, hostRefusal, plugin, () -> installed,
				() -> "the session runs the server inside its sandbox", () ->
			{
				if (sessionRefusal.isPresent())
					throw sessionRefusal.get();
				return new RequestServer.Session(policy, transcript, project, askingThread, harness, configuration);
			},
				linkNotices -> ToolScope.forSession(environment, List.of(HARNESS_A), Yielding.waiting(), serverGit,
					linkNotices),
				(parent, topLevel) ->
			{
				loginParents.add(parent);
				topLevels.add(topLevel);
				Path fallback = loginFallback;
				if (fallback == null)
					fallback = shortFolder();
				CodexLoginService service = CodexLoginService.start(List.of(parent, fallback), topLevel,
					CodexLoginSource.system(Platform.current(), Map.of(), topLevel), Platform.current(), Map.of(),
					Clock.systemUTC());
				loginServices.add(service);
				return service;
			}, variables -> harness ->
				{
					runnerVariables.add(Map.copyOf(variables));
					Path artifact = plugin;
					RequestedRunner.ProgramCheck check = programCheck;
					if (harness.equals("codex"))
					{
						if (!peerInstalled)
							throw new IOException("The Codex CAT plugin is not installed");
						check = codexCheck.orElse(programCheck);
						if (peer.isPresent())
						{
							peerSelections.incrementAndGet();
							artifact = peer.get();
						}
					}
					return new RequestedRunner.Selection(artifact, artifact.resolve("bin/runner"), starter, check);
				}, processes, pause, platform, probe -> sandboxStatus.get().report(probe), gitCheck);
		}

		/**
		 * Runs the server, expecting it to refuse.
		 *
		 * @return what it wrote to its errors
		 * @throws IOException if the server fails
		 */
		private String refusal() throws IOException
		{
			StringWriter errors = new StringWriter();
			int status = RequestServer.serve(new String[0], host(), new PrintWriter(errors, true));
			requireThat(status, "status").withContext(errors, "errors").
				isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			return errors.toString().replace(System.lineSeparator(), "\n");
		}

		/**
		 * Runs a server that must refuse to start because of the Git program that its search path names, checking that it
		 * created no session directory and left the project without a {@code .gitignore}.
		 *
		 * @param searchPath the {@code PATH} on which the server finds Git
		 * @return what the server wrote to its errors
		 * @throws IOException if the server fails
		 */
		private String refusalOfGit(String searchPath) throws IOException
		{
			Path ignore = project.resolve(".gitignore");
			Files.delete(ignore);
			serverGit = SessionIgnore.GIT_PROCESS;
			gitCheck = RequestedRunner.ProgramCheck.onSearchPath("git", Map.of("PATH", searchPath, "PATHEXT", ".EXE"));
			// A server that served this session would end at once instead of waiting for it
			processes.end(harness);

			String errors = refusal();

			requireThat(errors, "errors").contains("requests no child sessions until PATH is fixed");
			requireThat(Files.exists(ignore), "ignoreExists").isFalse();
			requireThat(Files.exists(sessionDirectory()), "sessionDirectoryExists").isFalse();
			return errors;
		}

		/**
		 * Returns a valid request manifest, which names the entries that {@link Running#request(ObjectNode)} packs.
		 *
		 * @return the manifest
		 */
		private ObjectNode manifest()
		{
			ObjectNode request = json.createObjectNode().put("format_version", 3).put("harness", "claude").
				put("project", "project").put("model", "haiku").put("effort", "low");
			request.putArray("prompts").add("prompts/0");
			request.putArray("plugins");
			return request;
		}

		/**
		 * Starts the server on a thread of its own, once its session's directories exist.
		 *
		 * @return the running server
		 * @throws IOException if the server does not serve in time
		 */
		private Running start() throws IOException
		{
			return start(Optional.empty());
		}

		/**
		 * Starts a server whose next scan can wait for the fixture to publish a request.
		 *
		 * @return the running server
		 * @throws IOException if the server does not serve in time
		 */
		private Running startForRequest() throws IOException
		{
			Semaphore requestReady = new Semaphore(0);
			pause = Pause.interruptible(requestReady::acquire);
			return start(Optional.empty(), requestReady::release);
		}

		/**
		 * Starts the server with the selected native comparison service.
		 *
		 * @param comparison the comparison service, if the fixture serves one
		 * @return the running server
		 * @throws IOException if the server does not serve in time
		 */
		private Running start(Optional<RequestServer.ComparisonHost> comparison) throws IOException
		{
			return start(comparison, () ->
			{
			});
		}

		/**
		 * Starts the server with the selected comparison service and scan signal.
		 *
		 * @param comparison the comparison service, if the fixture serves one
		 * @param wake wakes the server after publication or when the owner ends
		 * @return the running server
		 * @throws IOException if the server does not serve in time
		 */
		private Running start(Optional<RequestServer.ComparisonHost> comparison, Runnable wake) throws IOException
		{
			StringWriter errors = new StringWriter();
			Future<Integer> exit = executor.submit(() -> RequestServer.serve(new String[0], host(),
				new PrintWriter(errors, true), comparison));
			Path requests = sessionDirectory().resolve(RequestServer.REQUESTS);
			long deadline = System.nanoTime() + WAIT.toNanos();
			while (!Files.isDirectory(sessionDirectory().resolve("responses")))
			{
				if (exit.isDone())
					throw new AssertionError("The server ended: " + result(exit));
				if (System.nanoTime() > deadline)
				{
					exit.cancel(true);
					throw new AssertionError("The server created no request directories. " + errors);
				}
				Thread.yield();
			}
			return new Running(exit, requests, wake, errors);
		}

		/**
		 * Returns a finished server's exit status.
		 *
		 * @param exit the server's result
		 * @return its exit status, or its failure
		 */
		private static String result(Future<Integer> exit)
		{
			try
			{
				return String.valueOf(exit.get());
			}
			catch (InterruptedException | ExecutionException e)
			{
				return e.toString();
			}
		}

		@Override
		public void close() throws IOException
		{
			processes.end(harness);
			executor.close();
			cleanup.close();
		}

		/**
		 * A server that runs on a thread of the fixture.
		 *
		 * @param exit     the server's exit status
		 * @param requests the directory into which the session's commands write their requests
		 * @param wake wakes the server if it waits for the test to publish a request
		 * @param errors the server's diagnostics
		 */
		private record Running(Future<Integer> exit, Path requests, Runnable wake, StringWriter errors)
			implements AutoCloseable
		{
			/**
			 * Writes a request archive that holds a manifest, a project and one prompt, and waits for its response.
			 *
			 * @param manifest the manifest
			 * @return the response
			 * @throws IOException if the request cannot be written or the response does not arrive in time
			 */
			private JsonNode request(ObjectNode manifest) throws IOException
			{
				return request("0b7c8f3e-1d2a-4c5b-9e6f-7a8b9c0d1e2f", manifest);
			}

			/**
			 * Writes a request archive under an identifier, as {@link #request(ObjectNode)} does, and waits for its
			 * response.
			 *
			 * @param id       the request's identifier
			 * @param manifest the manifest
			 * @return the response
			 * @throws IOException if the request cannot be written or the response does not arrive in time
			 */
			private JsonNode request(String id, ObjectNode manifest) throws IOException
			{
				publish(id, manifest);
				return await(id);
			}

			/**
			 * Writes a request archive that holds a manifest, a project, one prompt and the copy of each plugin that the
			 * manifest names, without waiting for its response. Each copy holds what {@link #createPlugin} writes.
			 *
			 * @param id       the request's identifier
			 * @param manifest the manifest
			 * @throws IOException if the request cannot be written
			 */
			private void publish(String id, ObjectNode manifest) throws IOException
			{
				publish(id, manifest, Map.of());
			}

			/**
			 * Writes a request archive, as {@link #publish(String, ObjectNode)} does, with symbolic links in the project,
			 * without waiting for its response.
			 *
			 * @param id       the request's identifier
			 * @param manifest the manifest
			 * @param links    the target of each link, by its entry name
			 * @throws IOException if the request cannot be written
			 */
			private void publish(String id, ObjectNode manifest, Map<String, String> links) throws IOException
			{
				JsonMapper json = JsonMapper.builder().build();
				Path staging = requests.resolveSibling(id + "-staging.tar");
				try (OutputStream bytes = Files.newOutputStream(staging);
				     TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes))
				{
					archive.setLongFileMode(TarArchiveOutputStream.LONGFILE_GNU);
					entry(archive, "request.json", json.writeValueAsBytes(manifest));
					for (Map.Entry<String, String> link : links.entrySet())
					{
						TarArchiveEntry entry = new TarArchiveEntry(link.getKey(), TarConstants.LF_SYMLINK, true);
						entry.setLinkName(link.getValue());
						archive.putArchiveEntry(entry);
						archive.closeArchiveEntry();
					}
					entry(archive, "project/", new byte[0]);
					entry(archive, "project/marker", "original".getBytes(StandardCharsets.UTF_8));
					entry(archive, "prompts/0", "hello".getBytes(StandardCharsets.UTF_8));
					for (JsonNode plugin : manifest.path("plugins"))
						entry(archive, plugin.asString() + "/hooks/hooks.json", "{}".getBytes(StandardCharsets.UTF_8));
				}
				Files.move(staging, requests.resolve(id + ".tar"));
				wake.run();
			}

			/**
			 * Waits for the response to a request that {@link #publish(String, ObjectNode)} wrote.
			 *
			 * @param id the request's identifier
			 * @return the response
			 * @throws IOException if the response or the thread dump of a missing response cannot be read
			 */
			private JsonNode await(String id) throws IOException
			{
				return await(id, "the launch");
			}

			/**
			 * Waits for the response to a request, as {@link #await(String)} does, naming the launch that sent it in the
			 * failure of a wait that ends without one.
			 *
			 * @param id     the request's identifier
			 * @param launch the words that tell the reader of a failure which launch sent the request
			 * @return the response
			 * @throws IOException if the response or the thread dump of a missing response cannot be read
			 */
			private JsonNode await(String id, String launch) throws IOException
			{
				JsonMapper json = JsonMapper.builder().build();
				Path published = requests.resolve(id + ".tar");
				Path response = requests.resolveSibling("responses").resolve(id).resolve("response.json");
				long deadline = System.nanoTime() + WAIT.toNanos();
				while (!Files.isRegularFile(response))
				{
					if (exit.isDone())
					{
						throw new AssertionError("The server ended before answering " + launch + " (request " + id + "): " +
							result(exit) + ". " + errors + threadDump(id));
					}
					if (System.nanoTime() > deadline)
					{
						throw new AssertionError("The server did not answer " + launch + " (request " + id + ") within " + WAIT +
							". Request still in inbox: " + Files.exists(published) + ". Response folder created: " +
							Files.isDirectory(response.getParent()) + ". " + errors + threadDump(id));
					}
					Thread.yield();
				}
				return json.readTree(Files.readString(response));
			}

			/**
			 * Returns the stack of every thread of the test JVM, which includes the virtual threads on which the server
			 * serves requests.
			 *
			 * @param id the identifier of the request that got no response, which names the file that receives the dump
			 * @return the dump, after a line that introduces it
			 * @throws IOException if the dump cannot be written or read
			 */
			private String threadDump(String id) throws IOException
			{
				// Thread.getAllStackTraces() and ThreadMXBean leave out virtual threads
				Path dump = requests.resolveSibling(id + "-threads.txt");
				ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class).dumpThreads(dump.toString(),
					ThreadDumpFormat.TEXT_PLAIN);
				return "\nThreads of the test JVM:\n" + Files.readString(dump);
			}

			/**
			 * Waits until the server says that it serves the session, which it says once it holds the server's lock.
			 *
			 * @throws AssertionError if the server ends or does not say so in time
			 */
			private void awaitServing()
			{
				long deadline = System.nanoTime() + WAIT.toNanos();
				while (!errors.toString().contains("until the session ends"))
				{
					if (exit.isDone())
						throw new AssertionError("The server ended: " + result(exit) + ". " + errors);
					if (System.nanoTime() > deadline)
						throw new AssertionError("The server did not serve within " + WAIT + ". " + errors);
					Thread.yield();
				}
			}

			/**
			 * Returns a pause for a command that waits for this server's answer. It fails the wait once the server has
			 * ended, which no answer follows, or once the answer has not arrived in time, so that a command whose server
			 * stopped fails its test instead of waiting for ever.
			 *
			 * @return the pause, whose time starts now
			 */
			private Pause pause()
			{
				long deadline = System.nanoTime() + WAIT.toNanos();
				return () ->
				{
					if (exit.isDone())
						throw new IOException("The server ended before answering: " + result(exit) + ". " + errors);
					if (System.nanoTime() > deadline)
						throw new IOException("The server did not answer within " + WAIT + ". " + errors);
					Thread.yield();
				};
			}

			/**
			 * Returns a client that sends its worktree requests to this server.
			 *
			 * @return the client
			 */
			private WorktreeRegistrar client()
			{
				return new WorktreeRequestClient(() -> Optional.of(new ServerChannel(requests, exit)), new NoInPlace(),
					JsonMapper.builder().build(), Thread::yield);
			}

			/**
			 * Sends a comparison through this fixture's owner channel.
			 *
			 * @param request the comparison to send
			 * @return the observed result
			 * @throws IOException if the broker does not return a result
			 */
			private HookComparisonResult compare(HookComparisonRequest request) throws IOException
			{
				try (ServerChannel channel = new ServerChannel(requests, exit))
				{
					return request.compare(JsonMapper.builder().build(), channel, Thread::yield);
				}
			}

			/**
			 * Sends a comparison through this fixture's owner channel and leaves its response directory in place.
			 *
			 * @param request the comparison to send
			 * @return the observed result
			 * @throws IOException if the broker does not return a result
			 */
			private HookComparisonResult compareKeepingResponse(HookComparisonRequest request) throws IOException
			{
				try (ServerChannel channel = new ServerChannel(requests, exit, false))
				{
					return request.compare(JsonMapper.builder().build(), channel, Thread::yield);
				}
			}

			/**
			 * Writes a worktree request archive that holds a document, and waits for its response.
			 *
			 * @param manifest the document
			 * @param extra    {@code true} to add an entry besides the document
			 * @return the response
			 * @throws IOException if the request cannot be written or the response does not arrive in time
			 */
			private JsonNode worktreeRequest(ObjectNode manifest, boolean extra) throws IOException
			{
				JsonMapper json = JsonMapper.builder().build();
				String id = WorktreeRequest.PREFIX + UUID.randomUUID();
				Path staging = requests.resolveSibling("staging.tar");
				try (OutputStream bytes = Files.newOutputStream(staging);
				     TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes))
				{
					entry(archive, "request.json", json.writeValueAsBytes(manifest));
					if (extra)
						entry(archive, "project/marker", "extra".getBytes(StandardCharsets.UTF_8));
				}
				Files.move(staging, requests.resolve(id + ".tar"));
				Path response = requests.resolveSibling("responses").resolve(id).resolve("response.json");
				long deadline = System.nanoTime() + WAIT.toNanos();
				while (!Files.isRegularFile(response))
				{
					if (System.nanoTime() > deadline)
						throw new AssertionError("The server did not answer " + id);
					Thread.onSpinWait();
				}
				return json.readTree(Files.readString(response));
			}

			/**
			 * Adds a file or empty directory to a test archive.
			 *
			 * @param archive the archive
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
			 * Waits for the server to end, after its session's harness process has ended.
			 *
			 * @return the server's exit status
			 * @throws InterruptedException if the test is interrupted
			 */
			private int end() throws InterruptedException
			{
				wake.run();
				try
				{
					return exit.get(WAIT.toSeconds(), TimeUnit.SECONDS);
				}
				catch (ExecutionException | TimeoutException e)
				{
					throw new AssertionError(e);
				}
			}

			@Override
			public void close()
			{
				exit.cancel(true);
			}
		}
	}
}
