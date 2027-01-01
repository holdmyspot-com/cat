package com.holdmyspot.cat.common.runner.fakes.test;

import static com.holdmyspot.cat.common.test.SessionHarnesses.HARNESS_A;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.fakes.test.GitProjects;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.NestedSessionReceipt;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.launcher.ProcessIdentity;
import com.holdmyspot.cat.common.runner.launcher.test.FakeProcessTable;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.login.CodexLoginSource;
import com.holdmyspot.cat.common.runner.policy.ChildNeedsReport;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.launcher.test.FakeParentPolicySource;
import com.holdmyspot.cat.common.test.ExitedProcess;
import com.holdmyspot.cat.common.test.SessionRecords;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * A sandboxed session that requests another session from a request server, for the tests of what a runner does with the
 * arguments that the server gives it. The requested session stays open until this session is closed, so the server
 * keeps the files that those arguments name.
 */
public final class RequestingServedSession implements AutoCloseable
{
	private static final String SESSION_ID = "0f8fad5b-d9cb-469f-a165-70867728950e";
	private static final String MODEL_HOST = "model.example";
	private static final Duration WAIT = Duration.ofSeconds(30);
	private final JsonMapper json = JsonMapper.builder().build();
	private final TemporaryDirectories cleanup = new TemporaryDirectories();
	private final ExecutorService executor = Executors.newThreadPerTaskExecutor(Thread.ofPlatform().factory());
	private final FakeProcessTable processes = new FakeProcessTable();
	private final StringWriter errors = new StringWriter();
	private final AtomicReference<List<String>> arguments = new AtomicReference<>();
	private final AtomicReference<FakeHarnessCli> child = new AtomicReference<>();
	private final String harness;
	private final Path root;
	private final Path project;
	private final long deadline = System.nanoTime() + WAIT.toNanos();
	private ProcessIdentity owner;
	private Future<Integer> server;
	private Future<Void> request;

	/**
	 * Creates the requesting session's folder and project.
	 *
	 * @param harness the identifier of its harness
	 * @param folder  the folder that holds its files
	 * @throws IOException if the folders cannot be created
	 */
	private RequestingServedSession(String harness, Path folder) throws IOException
	{
		this.harness = harness;
		this.root = Files.createDirectories(folder).toRealPath();
		this.project = Files.createDirectories(root.resolve("session-project/.cat")).getParent();
	}

	/**
	 * Requests one session of the requesting session's own harness, and waits until the server starts its runner.
	 *
	 * @param harness  the identifier of that harness, such as {@code codex}
	 * @param folder   the folder that holds the requesting session's files, of which its sandbox lets it write only its
	 *                 project
	 * @param writable the folders outside {@code folder}'s project that its sandbox also lets it write
	 * @param launch   the options of the requested launch
	 * @return the requesting session, which the caller closes
	 * @throws IOException if a fixture cannot be created, or the request fails
	 */
	public static RequestingServedSession request(String harness, Path folder, List<Path> writable, List<String> launch)
		throws IOException
	{
		return request(harness, folder, writable, List.of(), launch);
	}

	/**
	 * Requests one session as {@link #request(String, Path, List, List)} does, of a requesting session whose sandbox
	 * denies its commands reading some paths.
	 *
	 * @param harness     the identifier of the requesting session's harness, such as {@code codex}
	 * @param folder      the folder that holds the requesting session's files, of which its sandbox lets it write only
	 *                    its project
	 * @param writable    the folders outside {@code folder}'s project that its sandbox also lets it write
	 * @param readDenials the paths that its sandbox denies its commands reading
	 * @param launch      the options of the requested launch
	 * @return the requesting session, which the caller closes
	 * @throws IOException if a fixture cannot be created, or the request fails
	 */
	public static RequestingServedSession request(String harness, Path folder, List<Path> writable,
		List<Path> readDenials, List<String> launch) throws IOException
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(folder, "folder").isNotNull();
		requireThat(writable, "writable").isNotNull();
		requireThat(readDenials, "readDenials").isNotNull();
		requireThat(launch, "launch").isNotNull();
		RequestingServedSession session = new RequestingServedSession(harness, folder);
		try
		{
			session.start(writable, readDenials, launch);
		}
		catch (IOException | RuntimeException e)
		{
			try
			{
				session.close();
			}
			catch (IOException suppressed)
			{
				e.addSuppressed(suppressed);
			}
			throw e;
		}
		return session;
	}

	/**
	 * Returns the arguments that the server gave the runner of the requested session.
	 *
	 * @return the arguments
	 */
	public List<String> arguments()
	{
		return arguments.get();
	}

	@Override
	public void close() throws IOException
	{
		try (cleanup; executor)
		{
			boolean started = child.get() != null;
			if (started)
				child.get().exit();
			try
			{
				if (request != null && started)
					await(request, "The request");
			}
			finally
			{
				if (owner != null)
					processes.end(owner);
				if (server != null)
					await(server, "The server");
			}
		}
	}

	/**
	 * Starts the server, sends it the request and waits until it starts the requested session's runner.
	 *
	 * @param writable    the folders outside the session's project that its sandbox also lets it write
	 * @param readDenials the paths that its sandbox denies its commands reading
	 * @param launch      the options of the requested launch
	 * @throws IOException if a fixture cannot be created, or the request fails
	 */
	private void start(List<Path> writable, List<Path> readDenials, List<String> launch) throws IOException
	{
		Path home = Files.createDirectories(root.resolve("home"));
		Path plugin = Files.createDirectories(root.resolve("plugin"));
		Path transcript = Files.writeString(root.resolve(SESSION_ID + ".jsonl"), "{}\n");
		SessionRecords.write(HARNESS_A, home.resolve(".harness-a"), SESSION_ID, project);
		owner = processes.start(4242);
		List<Path> writeRoots = new ArrayList<>(writable);
		writeRoots.add(project);
		FakeParentPolicySource policy = new FakeParentPolicySource(harness, new ParentPolicy(true, writeRoots,
			List.of(), readDenials, List.of(), HostAccess.listed(Set.of(MODEL_HOST)), false, List.of()));
		RequestServer.Host host = host(home, plugin, new RequestServer.Session(policy, transcript, project,
			Optional.empty(), owner, root.resolve("denied-configuration")), shortFolder());

		server = executor.submit(() -> RequestServer.serve(new String[0], host, new PrintWriter(errors, true)));
		Path sessionDirectory = project.resolve(".cat/sessions").resolve(SESSION_ID);
		while (!Files.isDirectory(sessionDirectory.resolve("responses")))
			waitForServer();
		Path own = Files.createDirectories(root.resolve("own"));
		request = executor.submit(() ->
		{
			SessionRequestForwarder.serve(SessionRequestForwarder.Route.SERVER, "The test", harness, own, launch,
				new StringReader("{\"type\":\"complete\"}\n"), new StringWriter(),
				sessionDirectory.resolve(RequestServer.REQUESTS), this::waitForServer);
			return null;
		});
		while (child.get() == null)
		{
			if (request.isDone())
			{
				await(request, "The request");
				throw new IOException("The request ended without starting a session. " + errors);
			}
			waitForServer();
		}
	}

	/**
	 * Returns what the plugin gives the server of the requesting session.
	 *
	 * @param home        the user's home folder
	 * @param plugin      the folder of the plugin
	 * @param session     the requesting session
	 * @param shortFolder a folder whose path is short enough to hold a login service's socket
	 * @return what the plugin gives
	 */
	private RequestServer.Host host(Path home, Path plugin, RequestServer.Session session, Path shortFolder)
	{
		Map<String, String> environment = Map.of(HARNESS_A.sessionVariable(), SESSION_ID, "HOME", home.toString(),
			"USERPROFILE", home.toString());
		RequestedRunner.Start starter = (options, _) ->
		{
			if (options.getFirst().equals(ChildNeedsReport.OPTION))
			{
				new ChildNeedsReport(List.of(), Set.of(MODEL_HOST), List.of(), List.of()).write(json,
					Path.of(options.get(1)));
				return new ExitedProcess(new ProcessBuilder(), 0, "", "");
			}
			arguments.set(List.copyOf(options));
			// The server hands on the results and the receipt of the session that the runner creates in the slot
			NestedSessionManager manager = new NestedSessionManager(new FileLocks(),
				Path.of(option(options, "--results")), Clock.systemUTC(), Yielding.fileReplacer()).
				withFixedSlotId(option(options, "--slot-id"));
			NestedSession nestedSession = manager.create(harness);
			manager.recordHarnessSession(nestedSession, UUID.randomUUID().toString());
			NestedSessionReceipt.write(json, Yielding.fileReplacer(), Path.of(option(options, "--receipt")),
				nestedSession, Files.writeString(nestedSession.directory().resolve("result.txt"), "result"), List.of());
			// The session runs until this requesting session is closed
			FakeHarnessCli process = new FakeHarnessCli(_ ->
			{
			});
			child.set(process);
			return process;
		};
		return new RequestServer.Host(harness, Set.of(harness), Optional.empty(), plugin, () -> List.of(plugin),
			() -> "the session runs the server inside its sandbox", () -> session,
			linkNotices -> ToolScope.forSession(environment, List.of(HARNESS_A), Yielding.waiting(), GitProjects.IGNORING,
				linkNotices),
			(parent, topLevel) -> CodexLoginService.start(List.of(parent, shortFolder), topLevel,
				CodexLoginSource.system(Platform.current(), Map.of(), topLevel), Platform.current(), Map.of(),
				Clock.systemUTC()),
			_ -> _ -> new RequestedRunner.Selection(plugin, plugin.resolve("bin/runner"), starter,
				RequestedRunner.ProgramCheck.UNCHECKED),
			processes, Thread::yield, Platform.current(), _ -> "status", RequestedRunner.ProgramCheck.UNCHECKED);
	}

	/**
	 * Creates a folder whose path is short enough to hold the socket of a login service.
	 *
	 * @return the folder
	 * @throws IOException if the folder cannot be created
	 */
	private Path shortFolder() throws IOException
	{
		Path base = Path.of(System.getProperty("java.io.tmpdir"));
		if (!Platform.current().isWindows())
			base = Path.of("/tmp");
		return cleanup.add(Files.createTempDirectory(base, "login-short-"));
	}

	/**
	 * Returns the value of an option.
	 *
	 * @param options the options and their values
	 * @param option  the option
	 * @return the value that follows the option
	 */
	private static String option(List<String> options, String option)
	{
		return options.get(options.indexOf(option) + 1);
	}

	/**
	 * Lets the server's thread run once, while the server still serves and has time left to answer.
	 *
	 * @throws IOException if the server ended or the time is up
	 */
	private void waitForServer() throws IOException
	{
		if (server.isDone())
			throw new IOException("The server ended before answering. " + errors);
		if (System.nanoTime() - deadline > 0)
			throw new IOException("The server did not answer within " + WAIT + ". " + errors);
		Thread.yield();
	}

	/**
	 * Waits for a task of this session to end.
	 *
	 * @param task the task
	 * @param name what the task is, for a failure's message
	 * @throws IOException if the task fails or does not end in time
	 */
	private void await(Future<?> task, String name) throws IOException
	{
		try
		{
			task.get(WAIT.toSeconds(), TimeUnit.SECONDS);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while " + name + " ran", e);
		}
		catch (ExecutionException | TimeoutException e)
		{
			task.cancel(true);
			throw new IOException(name + " failed. " + errors, e);
		}
	}
}
