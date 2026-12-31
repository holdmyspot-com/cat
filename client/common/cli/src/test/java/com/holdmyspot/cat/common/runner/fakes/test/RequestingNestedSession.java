package com.holdmyspot.cat.common.runner.fakes.test;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.NestedSessionReceipt;
import com.holdmyspot.cat.common.runner.ResultsCopy;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestBroker;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.secrets.MainHarnessRunnerScopeSecrets;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * A nested session whose session requests sessions, served by the nested session's real {@link SessionRequestBroker},
 * which discovers requests on the production heartbeat ticker's thread. Each requested session is a {@link
 * FakeHarnessCli} that plays a harness runner's bridge: it reports its start, answers each turn with the reply {@code
 * reply <n>}, and completes with a retained-evidence receipt. A turn whose prompt is {@value #HOLD} gets no reply until
 * an {@code interrupt} record arrives, which the session answers with an {@code interrupted} record and the turn's
 * completion, as a Claude runner does. A turn whose prompt starts with {@value #WRITE_OUTPUT} writes {@value
 * #OUTPUT_FILE} to the session's project, and one whose prompt starts with {@value #WRITE_DRAFT} creates {@value
 * #DRAFT} there. A session that the broker asks for turn copies copies its project and initial project, as the bridge
 * does, including the link declarations of the directory that {@code --result-project-links} names, before it reports
 * a turn's completion. A copy that fails ends the turn with a {@code turn_failed} record, as the bridge does. Its
 * nested session holds {@code project/result.txt} and a login in its home.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class RequestingNestedSession implements AutoCloseable
{
	/**
	 * The identifier that the requested session's harness reports.
	 */
	public static final String SESSION_ID = "7c2e9a4b-1d3f-4a6e-8b5c-0f9d2e1a3b4c";
	/**
	 * The prompt of a turn that the requested session answers only once it is interrupted.
	 */
	public static final String HOLD = "hold";
	/**
	 * The start of the prompt of a turn in which the requested session writes {@value #OUTPUT_FILE} to its project
	 * before it replies. The runner may append to a first prompt the rules of the session's role.
	 */
	public static final String WRITE_OUTPUT = "write output";
	/**
	 * The file that the requested session writes in a turn whose prompt is {@value #WRITE_OUTPUT}.
	 */
	public static final String OUTPUT_FILE = "cat-output.json";
	/**
	 * The start of the prompt of a turn in which the requested session creates the directory {@value #DRAFT} in its
	 * project before it replies. A session with a role receives its role's rules after its prompt.
	 */
	public static final String WRITE_DRAFT = "write draft";
	/**
	 * The directory that the requested session creates in a turn whose prompt is {@value #WRITE_DRAFT}.
	 */
	public static final String DRAFT = "cat-draft";
	/**
	 * The option with which the broker asks a requested session to copy its project at the end of each turn.
	 */
	private static final String TURN_COPY_OPTION = "--turn-copy";
	/**
	 * The option with which the broker asks a requested session to return the link declarations of one project
	 * directory with each turn's copy.
	 */
	private static final String RESULT_PROJECT_LINKS_OPTION = "--result-project-links";
	/**
	 * How often the broker discovers requests.
	 */
	private static final Duration SCAN_PERIOD = Duration.ofMillis(5);
	private final JsonMapper json = JsonMapper.builder().build();
	private final FileLocks fileLocks;
	private final NestedSession nestedSession;
	private final SessionRequestBroker broker;
	private final List<List<String>> launches = new CopyOnWriteArrayList<>();
	private final List<String> received = new CopyOnWriteArrayList<>();
	private final CountDownLatch holding = new CountDownLatch(1);
	private final IntFunction<String> replyForTurn;

	/**
	 * Creates the nested session and starts its broker.
	 *
	 * @param root            the folder that holds the nested session and its artifact
	 * @param fileLocks       the file locks of the nested sessions
	 * @param sessionRequests how many sessions the nested session allows
	 * @throws IOException if the nested session cannot be created or its broker cannot start
	 */
	public RequestingNestedSession(Path root, FileLocks fileLocks, int sessionRequests) throws IOException
	{
		this(root, fileLocks, sessionRequests, turn -> "reply " + turn);
	}

	/**
	 * Creates the nested session and starts its broker, whose runner states that a sandbox confines its session's
	 * commands to the session's folder, as the runner of a sandboxed parent does, so that the session may request a
	 * prompt optimizer's trials.
	 *
	 * @param root            the folder that holds the nested session and its artifact
	 * @param fileLocks       the file locks of the nested sessions
	 * @param sessionRequests how many sessions the nested session allows
	 * @return the nested session
	 * @throws IOException if the nested session cannot be created or its broker cannot start
	 */
	public static RequestingNestedSession sandboxed(Path root, FileLocks fileLocks, int sessionRequests)
		throws IOException
	{
		return sandboxed(root, fileLocks, sessionRequests, List.of(), List.of());
	}

	/**
	 * Creates the nested session as {@link #sandboxed(Path, FileLocks, int)} does, with a sandbox that denies the
	 * nested session's commands reading some paths and a launch of the nested session that has further options.
	 *
	 * @param root            the folder that holds the nested session and its artifact
	 * @param fileLocks       the file locks of the nested sessions
	 * @param sessionRequests how many sessions the nested session allows
	 * @param readDenials     the paths that the sandbox denies the commands reading
	 * @param launchOptions   the further options of the nested session's own launch
	 * @return the nested session
	 * @throws IOException if the nested session cannot be created or its broker cannot start
	 */
	public static RequestingNestedSession sandboxed(Path root, FileLocks fileLocks, int sessionRequests,
		List<Path> readDenials, List<String> launchOptions) throws IOException
	{
		return sandboxed(root, fileLocks, sessionRequests, readDenials, launchOptions, List.of());
	}

	/**
	 * Creates the nested session as {@link #sandboxed(Path, FileLocks, int, List, List)} does, with a launch of the
	 * nested session whose login also denies it reading its files, as a runner's authentication adds them to the
	 * launch's options.
	 *
	 * @param root            the folder that holds the nested session and its artifact
	 * @param fileLocks       the file locks of the nested sessions
	 * @param sessionRequests how many sessions the nested session allows
	 * @param readDenials     the paths that the sandbox denies the commands reading
	 * @param launchOptions   the further options of the nested session's own launch
	 * @param loginFiles      the files of the nested session's own login
	 * @return the nested session
	 * @throws IOException if the nested session cannot be created or its broker cannot start
	 */
	public static RequestingNestedSession sandboxed(Path root, FileLocks fileLocks, int sessionRequests,
		List<Path> readDenials, List<String> launchOptions, List<Path> loginFiles) throws IOException
	{
		return new RequestingNestedSession(root, fileLocks, sessionRequests, turn -> "reply " + turn,
			new ParentPolicy(true, List.of(root.toAbsolutePath()), List.of(), readDenials, List.of(), HostAccess.NONE,
				false, List.of()), launchOptions, loginFiles);
	}

	/**
	 * Creates the nested session and starts its broker with caller-controlled normal-turn replies.
	 *
	 * @param root the folder that holds the nested session and its artifact
	 * @param fileLocks the file locks of the nested sessions
	 * @param sessionRequests how many sessions the nested session allows
	 * @param replyForTurn returns the reply for a one-based turn number; it must be immutable and thread-safe
	 * @throws IOException if the nested session cannot be created or its broker cannot start
	 */
	public RequestingNestedSession(Path root, FileLocks fileLocks, int sessionRequests, IntFunction<String> replyForTurn)
		throws IOException
	{
		this(root, fileLocks, sessionRequests, replyForTurn, null, List.of(), List.of());
	}

	/**
	 * Creates the nested session and starts its broker, whose runner states the policy that its session's sandbox
	 * applies.
	 *
	 * @param root            the folder that holds the nested session and its artifact
	 * @param fileLocks       the file locks of the nested sessions
	 * @param sessionRequests how many sessions the nested session allows
	 * @param ownerPolicy     the policy that the nested session's sandbox applies to its commands
	 * @throws NullPointerException if {@code ownerPolicy} is null
	 * @throws IOException          if the nested session cannot be created or its broker cannot start
	 */
	public RequestingNestedSession(Path root, FileLocks fileLocks, int sessionRequests, ParentPolicy ownerPolicy)
		throws IOException
	{
		this(root, fileLocks, sessionRequests, turn -> "reply " + turn, ownerPolicy, List.of(), List.of());
		requireThat(ownerPolicy, "ownerPolicy").isNotNull();
	}

	/**
	 * Creates the nested session and starts its broker.
	 *
	 * @param root            the folder that holds the nested session and its artifact
	 * @param fileLocks       the file locks of the nested sessions
	 * @param sessionRequests how many sessions the nested session allows
	 * @param replyForTurn    returns the reply for a one-based turn number; it must be immutable and thread-safe
	 * @param ownerPolicy     the policy that the nested session's sandbox applies to its commands, or {@code null} if
	 *                        the runner states none
	 * @param launchOptions   the further options of the nested session's own launch
	 * @param loginFiles      the files of the nested session's own login, which its launch also denies it reading
	 * @throws IOException if the nested session cannot be created or its broker cannot start
	 */
	private RequestingNestedSession(Path root, FileLocks fileLocks, int sessionRequests,
		IntFunction<String> replyForTurn, ParentPolicy ownerPolicy, List<String> launchOptions, List<Path> loginFiles)
		throws IOException
	{
		requireThat(replyForTurn, "replyForTurn").isNotNull();
		this.fileLocks = fileLocks;
		this.replyForTurn = replyForTurn;
		Files.createDirectories(root);
		Path results = root.resolve("requesting-results");
		NestedSessionManager manager = new NestedSessionManager(fileLocks, results, Clock.systemUTC(),
			Yielding.fileReplacer());
		this.nestedSession = manager.create("claude");
		SessionRequestAccess.allowing(nestedSession, root, sessionRequests, Platform.current(),
			SessionRequestAccess.Shell.POSIX);
		List<String> ownLaunch = new ArrayList<>(List.of("--artifact", root.toString(), "--project",
			nestedSession.directory().resolve("project").toString(), "--model", "model-a", "--effort", "effort-a",
			"--results", results.toString(), "--session-requests", String.valueOf(sessionRequests)));
		ownLaunch.addAll(launchOptions);
		HarnessRunnerOptions options = HarnessRunnerOptions.parse(ownLaunch.toArray(String[]::new), "harness",
			HarnessTemporaryRoot.of(root)).withDeniedReads(loginFiles);
		this.broker = new SessionRequestBroker(nestedSession, manager, options, plugin(), ownerPolicy,
			(harness, arguments, _) -> child(harness, arguments));
		broker.start(MainHarnessRunnerScopeSecrets.getMainHarnessRunnerScopeAccess().heartbeatEvery(SCAN_PERIOD));
	}

	/**
	 * Returns the nested session's requests directory, which a session's environment names.
	 *
	 * @return the directory
	 */
	public Path requests()
	{
		return SessionRequestAccess.requestsDirectory(nestedSession);
	}

	/**
	 * Returns the home directory of the nested session's harness session, where the nested session's runner installs the
	 * CAT plugin that the session's commands run from.
	 *
	 * @return the directory, which may not exist
	 */
	public Path home()
	{
		return nestedSession.directory().resolve("home");
	}

	/**
	 * Returns the directory, in the nested session's {@link #home() home}, of the CAT plugin that the nested session's
	 * harness session's commands run, which the nested session's broker lets the nested session's requested sessions
	 * read.
	 *
	 * @return the directory, which may not exist
	 */
	public Path plugin()
	{
		return home().resolve("plugins/cat");
	}

	/**
	 * Returns the nested session's responses directory.
	 *
	 * @return the directory
	 */
	public Path responses()
	{
		return SessionRequestAccess.responsesDirectory(nestedSession);
	}

	/**
	 * Returns the runner options of each requested session, in the order the broker started them.
	 *
	 * @return the options
	 */
	public List<List<String>> launches()
	{
		return List.copyOf(launches);
	}

	/**
	 * Returns the records that the requested sessions received, in order.
	 *
	 * @return the records
	 */
	public List<String> received()
	{
		return List.copyOf(received);
	}

	/**
	 * Waits until a requested session holds a turn that awaits an interrupt.
	 *
	 * @param timeout how long to wait
	 * @return {@code true} if a session holds such a turn
	 * @throws InterruptedException if the wait is interrupted
	 */
	public boolean awaitHeldTurn(Duration timeout) throws InterruptedException
	{
		return holding.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
	}

	/**
	 * Starts a requested session.
	 *
	 * @param harness   the requested harness
	 * @param arguments the requested runner's options
	 * @return the session
	 * @throws IOException if its nested session cannot be created
	 */
	private FakeHarnessCli child(String harness, List<String> arguments) throws IOException
	{
		launches.add(arguments);
		NestedSessionManager manager = new NestedSessionManager(fileLocks, Path.of(option(arguments, "--results")),
			Clock.systemUTC(), Yielding.fileReplacer()).withFixedSlotId(option(arguments, "--slot-id"));
		NestedSession child = manager.create(harness);
		manager.recordHarnessSession(child, SESSION_ID);
		Files.writeString(child.directory().resolve("project").resolve("result.txt"), "result");
		Files.writeString(Files.createDirectories(child.directory().resolve("home")).resolve("login.json"), "login");
		Path output = Path.of(option(arguments, "--output"));
		Files.writeString(output, "");
		append(output, json.createObjectNode().put("type", "started").toString());
		append(output, json.createObjectNode().put("type", "session_id").put("session_id", SESSION_ID).toString());
		AtomicInteger turns = new AtomicInteger();
		AtomicReference<FakeHarnessCli> process = new AtomicReference<>();
		process.set(new FakeHarnessCli(line ->
		{
			try
			{
				received.add(line);
				JsonNode record = json.readTree(line);
				switch (record.path("type").asString())
				{
					case "turn" ->
					{
						if (record.path("prompt").asString().equals(HOLD))
						{
							holding.countDown();
							return;
						}
						if (record.path("prompt").asString().startsWith(WRITE_OUTPUT))
							Files.writeString(child.directory().resolve("project").resolve(OUTPUT_FILE), "{\"written\":true}");
						if (record.path("prompt").asString().startsWith(WRITE_DRAFT))
							Files.createDirectories(child.directory().resolve("project").resolve(DRAFT));
						if (arguments.contains(TURN_COPY_OPTION))
						{
							// A copy that fails ends the turn as the runner's bridge reports it
							try
							{
								Path turnCopy = Path.of(option(arguments, TURN_COPY_OPTION));
								if (arguments.contains(RESULT_PROJECT_LINKS_OPTION))
								{
									ResultsCopy.copyTurn(child.directory(), turnCopy,
										Path.of(option(arguments, RESULT_PROJECT_LINKS_OPTION)));
								}
								else
									ResultsCopy.copyTurn(child.directory(), turnCopy);
							}
							catch (IOException e)
							{
								append(output, json.createObjectNode().put("type", "turn_failed").
									put("error", e.getMessage()).toString());
								return;
							}
						}
						String reply = replyForTurn.apply(turns.incrementAndGet());
						ObjectNode completed = json.createObjectNode().put("type", "turn_completed").
							put("exit_code", 0).put("error", "").put("assistant_response", reply);
						completed.putArray("assistant_messages").add(reply);
						append(output, completed.toString());
					}
					case "interrupt" ->
					{
						append(output, json.createObjectNode().put("type", "interrupted").toString());
						String reply = "[Request interrupted by user]";
						ObjectNode completed = json.createObjectNode().put("type", "turn_completed").
							put("exit_code", 0).put("error", "").put("assistant_response", reply);
						completed.putArray("assistant_messages").add(reply);
						append(output, completed.toString());
					}
					case "complete" ->
					{
						append(output, json.createObjectNode().put("type", "completed").toString());
						NestedSessionReceipt.write(json, Yielding.fileReplacer(), Path.of(option(arguments, "--receipt")),
							child, output, List.of());
						process.get().exit();
					}
					default -> throw new IOException("Unexpected record: " + line);
				}
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		}));
		return process.get();
	}

	/**
	 * Returns the value of an option.
	 *
	 * @param arguments the options
	 * @param name      the option's name
	 * @return its value
	 * @throws IllegalArgumentException if the options do not name it
	 */
	private static String option(List<String> arguments, String name)
	{
		int index = arguments.indexOf(name);
		if (index < 0 || index + 1 == arguments.size())
			throw new IllegalArgumentException("Missing " + name + " in " + arguments);
		return arguments.get(index + 1);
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

	@Override
	public void close() throws IOException
	{
		broker.close();
	}
}
