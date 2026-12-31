package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.ExclusiveFileLock;
import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.workspace.GitWorktreeRegistrar;
import com.holdmyspot.cat.common.runner.RequestArchive.LaunchRequest;
import com.holdmyspot.cat.common.runner.launcher.CommandProbe;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Predicate;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Validates session requests, snapshots their inputs before starting children, and publishes retained evidence.
 * A nested session whose options allow no session request gets each request refused with
 * {@link SessionRequestAccess#NO_REQUESTS_REASON}, or with the reason that its options state for having withheld the
 * requests, and one that has accepted all that its options allow gets each further request refused with
 * {@link SessionRequestAccess#limitReason(int)}. A nested session counts the requests that
 * it accepted over its whole life, across every runner that resumed it. A request that resumes a session that the
 * nested session requested continues that session: it is not a new request, so the nested session's limits neither
 * refuse nor count it.
 * <p>
 * A request whose records follow it, as {@link StreamedRequest} publishes them, gets each record on its child's
 * standard input as it arrives, and its child is stopped once the request's sender ends. Closing the broker stops
 * child process trees and answers unprocessed requests as stopped.
 * <p>
 * A worktree request, whose archive's name starts with {@link WorktreeRequest#PREFIX}, is not a requested session: it
 * takes no slot and no count of the nested session's limits, and the broker carries it out on a thread of its own, one
 * request at a time, so that it never delays a launch.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class SessionRequestBroker implements Closeable
{
	/**
	 * The response status for a session that reached a ready checkpoint and released its runner.
	 */
	static final String SUSPENDED = "suspended";

	/**
	 * The maximum bytes the broker reads from a requested runner's stderr.
	 */
	private static final int MAXIMUM_RUNNER_DIAGNOSTIC_BYTES = 65_536;
	/**
	 * The size of the largest receipt whose authentication record a response copies.
	 */
	private static final int MAXIMUM_RECEIPT_BYTES = 1_048_576;
	/** The directory in a response that holds the request's extracted inputs. */
	static final String INPUTS = "inputs";
	/**
	 * The broker's copy of a request's archive in the request's response directory.
	 */
	private static final String ARCHIVE_COPY = "request.tar";
	/**
	 * The directory of a response directory that holds the results copy of the requested session, which the requester
	 * reads.
	 */
	static final String RESULTS_COPY = "results-copy";
	/**
	 * The response's field that holds the path of the {@link #RESULTS_COPY}, present only when the copy exists.
	 */
	static final String RESULTS_COPY_FIELD = "results_copy";
	/**
	 * The response's field that summarizes the copy of the {@link #RESULTS_COPY} when the copy took long enough to report
	 * its progress, absent otherwise.
	 */
	static final String RESULTS_COPY_PROGRESS_FIELD = "results_copy_progress";
	/**
	 * The response's field that is {@code true} when the response directory holds a results copy, session transcripts or
	 * a turn copy of a request that an ended broker took, any of which may be half made, and absent otherwise. A
	 * requester leaves such a directory in place.
	 */
	static final String PARTIAL_RESULTS_FIELD = "partial_results";
	/**
	 * The response's field that holds the identifier that the harness gave the requested session, or an empty string if
	 * the harness reported none.
	 */
	static final String SESSION_ID = "session_id";
	/**
	 * The record in a slot that identifies the request that first took it. The broker writes it before starting
	 * the runner, and it stays until the slot is emptied.
	 */
	static final String ORIGINAL_REQUEST_FILE = "launch-request.json";
	/**
	 * Prefix of the files that fence admission of an original trial launch, in the site's private responses root.
	 * Each fence survives removal of the request's response directory and stays for the lifetime of the site.
	 */
	private static final String TRIAL_ADMISSION_FENCE = ".retained-trial-fence-";
	/**
	 * The directory of a response directory that holds the copy of a requested session's project and initial project
	 * as of the end of its last completed turn, for a request that asks for turn copies. The requester may still be
	 * reading it when the session ends, so it stays with the response, like {@link #RESULTS_COPY}, until the response
	 * directory is removed.
	 */
	static final String TURN_COPY = "turn-copy";
	/**
	 * The directory of a response directory that holds the copies of the requested session's native transcripts, which
	 * the requester reads. The server makes it, and a response names no other.
	 */
	private static final String SESSION_TRANSCRIPTS = "session-transcripts";
	/**
	 * The status of a request whose harness could not continue the session that the request resumes. The session's nested
	 * session stays retained.
	 */
	static final String UNRESUMABLE = "unresumable";
	/**
	 * The reason of a request whose requesting session ended before the request was answered.
	 */
	private static final String ENDED = "ended";
	/**
	 * Why a request is stopped when its launcher has ended. A launcher holds its session, so the session ends with the
	 * launcher's process, however the process ends.
	 */
	private static final String LAUNCHER_ENDED = "The launcher that requested the session ended. A session that a " +
		"launcher holds stops when the launcher's process ends, including when the shell that ran it exits and takes " +
		"it along. Run the launcher as one command that keeps running until the session ends, in Claude Code as a " +
		"background command.";
	/**
	 * Why a nested session's runner refuses a sandbox status request.
	 */
	static final String NESTED_SANDBOX_STATUS = "The sandbox status is reported only for the session that the user " +
		"runs, through its request server, and this command runs in a nested session, whose sandbox its runner " +
		"applies. Ask for the sandbox status in the session that the user runs.";
	/**
	 * Why a session whose commands run without a sandbox cannot run what needs one, such as a prompt optimizer's trials.
	 */
	static final String NESTED_SANDBOX_ABSENCE = "Prompt optimization needs a sandbox, and the session that asked runs " +
		"its commands without one. Trials run in the same type of sandbox as the session that starts them, so that a " +
		"trial cannot read the held-out test cases or change files outside its workspace. Start the prompt optimizer " +
		"from a session that runs in a sandbox.";

	/**
	 * Returns the read denials that keep a requested session from reading the results folder that holds its requesting
	 * nested session, except for the CAT plugin installed in the requesting session's home, whose launchers the
	 * request's prompt may name. The denials let the session read and run the plugin's files; they let it write
	 * nothing. When the plugin lies inside the results folder, the denials name every file and directory in the folder
	 * that exists when this method returns, other than the plugin, its contents and the directories that lead to it; a
	 * file or directory that is created later beside one of those directories is not denied, which is why a Claude Code
	 * session is not denied this way, as {@link #resultsAccess(Path, Path, String, Platform, Map)} describes.
	 *
	 * @param results   the results folder
	 * @param catPlugin the directory of the CAT plugin that the requesting session's commands run, or {@code null} if
	 *                  the requesting session has none
	 * @return the paths to deny, none of which contains {@code catPlugin}
	 * @throws NullPointerException if {@code results} is null
	 * @throws IOException          if a directory of the results folder cannot be listed
	 */
	public static List<Path> resultsDenials(Path results, Path catPlugin) throws IOException
	{
		requireThat(results, "results").isNotNull();
		Path directory = results.toAbsolutePath().normalize();
		if (catPlugin == null)
			return List.of(directory);
		List<Path> readable = List.of(catPlugin.toAbsolutePath().normalize());
		if (!NestedSessionManager.containsAny(directory, readable))
			return List.of(directory);
		return NestedSessionManager.deniedReads(directory, readable);
	}

	/**
	 * Returns what a requested session of a harness may not read, and may read but not change, of the results folder that
	 * holds its requesting nested session, so that it can read and run the CAT plugin installed in the requesting
	 * session's home, whose launchers the request's prompt may name.
	 * <p>
	 * A Claude Code session is denied the results folder as one path, whatever the platform, and the plugin is its
	 * read-only evidence, which the session's runner leaves readable and not writable: the runner denies what lies in
	 * the folder besides the folders that lead to the plugin, as it does for any session whose evidence lies in a denied
	 * folder, so that a file or directory that is created in the folder after the session starts, beside the plugin or
	 * elsewhere, is denied too.
	 * <p>
	 * Codex's sandbox helper hides each denied file by mounting over it, and the mount fails when the requesting
	 * session's runner replaces the file, such as the session's {@code control/session.json}, while the session starts.
	 * Where the requested session is a Codex session on Linux and the {@code PATH} has bubblewrap, the session is
	 * therefore denied the results folder as one path, and the plugin is its read-only evidence, which the bubblewrap
	 * around the session's app-server reopens inside the hidden folder. Every other requested session, and a Codex
	 * session on Linux that has no bubblewrap, is denied the listing that {@link #resultsDenials(Path, Path)} returns.
	 * <p>
	 * Each linked directory that {@link NestedSessionManager#findSessionRoots(Path)} lists for the results folder is
	 * denied the same way, since nested sessions can lie in it, with the plugin as read-only evidence or left out of the
	 * listing when the plugin lies in that directory.
	 *
	 * @param results     the results folder
	 * @param catPlugin   the directory of the CAT plugin that the requesting session's commands run, or {@code null} if
	 *                    the requesting session has none
	 * @param harness     the requested session's harness, such as {@code codex}
	 * @param platform    the platform that the requested session runs on
	 * @param environment the environment of the requested session's runner, whose {@code PATH} names bubblewrap
	 * @return the access
	 * @throws NullPointerException if any of the arguments other than {@code catPlugin} are null
	 * @throws IOException          if a directory of the results folder cannot be listed
	 */
	public static ResultsAccess resultsAccess(Path results, Path catPlugin, String harness, Platform platform,
		Map<String, String> environment) throws IOException
	{
		requireThat(results, "results").isNotNull();
		requireThat(harness, "harness").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(environment, "environment").isNotNull();
		List<Path> deniedReads = new ArrayList<>();
		List<Path> readOnlyEvidence = new ArrayList<>();
		for (Path directory : NestedSessionManager.findSessionRoots(results))
		{
			ResultsAccess access = folderAccess(directory, catPlugin, harness, platform, environment);
			deniedReads.addAll(access.deniedReads());
			readOnlyEvidence.addAll(access.readOnlyEvidence());
		}
		return new ResultsAccess(deniedReads, readOnlyEvidence);
	}

	/**
	 * Returns what a requested session of a harness may not read, and may read but not change, of one folder that holds
	 * nested sessions, as {@link #resultsAccess(Path, Path, String, Platform, Map)} describes.
	 *
	 * @param directory   the folder, absolute and normalized
	 * @param catPlugin   the directory of the CAT plugin that the requesting session's commands run, or {@code null} if
	 *                    the requesting session has none
	 * @param harness     the requested session's harness
	 * @param platform    the platform that the requested session runs on
	 * @param environment the environment of the requested session's runner, whose {@code PATH} names bubblewrap
	 * @return the access
	 * @throws IOException if a directory of the folder cannot be listed
	 */
	private static ResultsAccess folderAccess(Path directory, Path catPlugin, String harness, Platform platform,
		Map<String, String> environment) throws IOException
	{
		if (catPlugin != null && NestedSessionManager.containsAny(directory, List.of(catPlugin)))
		{
			boolean wholeFolder = harness.equals(Harness.CLAUDE.commandName());
			if (harness.equals(Harness.CODEX.commandName()) && platform.isLinux() &&
				HarnessEnvironment.findExecutable("bwrap", environment.getOrDefault("PATH", "")).isPresent())
			{
				wholeFolder = true;
			}
			if (wholeFolder)
				return new ResultsAccess(List.of(directory), List.of(catPlugin.toAbsolutePath().normalize()));
		}
		return new ResultsAccess(resultsDenials(directory, catPlugin), List.of());
	}

	/**
	 * What a requested session may not read, and may read but not change, of the results folder that holds its
	 * requesting nested session and of the directories that links in it lead to.
	 *
	 * @param deniedReads      the files and directories that the session may not read
	 * @param readOnlyEvidence the files and directories that the session may read but not change, even where
	 *                         {@code deniedReads} would deny them
	 */
	public record ResultsAccess(List<Path> deniedReads, List<Path> readOnlyEvidence)
	{
		/**
		 * Creates the access.
		 *
		 * @param deniedReads      the files and directories that the session may not read
		 * @param readOnlyEvidence the files and directories that the session may read but not change
		 * @throws NullPointerException if any of the arguments are null
		 */
		public ResultsAccess
		{
			requireThat(deniedReads, "deniedReads").isNotNull();
			requireThat(readOnlyEvidence, "readOnlyEvidence").isNotNull();
			deniedReads = List.copyOf(deniedReads);
			readOnlyEvidence = List.copyOf(readOnlyEvidence);
		}
	}

	private final Site site;
	private final JsonMapper json = JsonMapper.builder().build();
	private final ExecutorService children = Executors.newVirtualThreadPerTaskExecutor();
	/**
	 * Carries out the worktree requests one at a time, since Git's operations on a repository's worktrees must not
	 * overlap.
	 */
	private final ExecutorService worktrees = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
	/**
	 * Live child processes, guarded with all other broker state by this instance's monitor.
	 */
	private final Map<String, Process> processes = new HashMap<>();
	private final Map<String, String> harnesses = new HashMap<>();
	/**
	 * Original request IDs by accepted request ID, guarded by this instance's monitor until slot cleanup ends.
	 */
	private final Map<String, String> activeLaunches = new HashMap<>();
	/**
	 * The slot of each request whose child sessions in it, by request identifier, until the child has ended.
	 */
	private final Map<String, SessionSlots.Slot> slots = new HashMap<>();
	/**
	 * The listeners of the stops that ran while a request's runner was starting, by request identifier, for each request
	 * whose runner is starting outside this instance's monitor and is not yet in {@link #processes processes}. Guarded by
	 * this instance's monitor.
	 */
	private final Map<String, Set<StopListener>> starting = new HashMap<>();
	private final Set<String> cancelled = new HashSet<>();
	/**
	 * The requests whose child's results are being handed on from its slot to its response outside this instance's
	 * monitor, guarded by this instance's monitor. A response written meanwhile, because the request was stopped, names
	 * no results, which are incomplete until the hand-on ends.
	 */
	private final Set<String> handingOn = new HashSet<>();
	/**
	 * The IDs of the requests for which this broker made the results folder, guarded by this instance's monitor. A
	 * response names no other results folder, because the requesting session can make one itself.
	 */
	private final Set<String> madeResults = new HashSet<>();
	/**
	 * The IDs of the requests for which this broker made the {@link #SESSION_TRANSCRIPTS} folder, guarded by this
	 * instance's monitor. A response names no other folder of transcripts, because the requesting session can make one
	 * itself, and the broker copies a request's transcripts once.
	 */
	private final Set<String> madeTranscripts = new HashSet<>();
	/**
	 * The requests that an ended broker of the session took, a request server's or an interrupted nested session's,
	 * guarded by this instance's monitor. It may have left their results copies, session transcripts and turn copies half
	 * made, so their responses name none of them as results.
	 */
	private final Set<String> takenByEndedBroker = new HashSet<>();
	/**
	 * The IDs of the requests that this broker has taken, each answered, started or failed, guarded by this instance's
	 * monitor. A request here is not taken again, even when the requesting session removes its response directory while
	 * its archive is still pending.
	 */
	private final Set<String> takenRequests = new HashSet<>();
	/**
	 * The IDs of the requests whose runner this broker started, each kept after its runner ends, guarded by this
	 * instance's monitor. A link in place of the response folder does not turn the failure of a request here into a
	 * refusal, because its session may have run.
	 */
	private final Set<String> startedRequests = new HashSet<>();
	/**
	 * The records of each accepted request whose records follow it, by request identifier, until its child ends.
	 */
	private final Map<String, Streamed> streams = new HashMap<>();
	/**
	 * The response directory of each accepted request whose records came with it and whose launcher holds the
	 * request's lock while it runs, by request identifier, until its child ends.
	 */
	private final Map<String, Path> held = new HashMap<>();
	/**
	 * The cause for each request whose answer could not be written, by request identifier, until the request is
	 * answered, guarded by this instance's monitor.
	 */
	private final Map<String, String> unanswered = new LinkedHashMap<>();
	private Closeable monitor;
	private IOException failure;
	private int accepted;
	private boolean stopped;
	/**
	 * Guards the decision to admit a launch together with the stop of admissions, and is held only while one of them
	 * runs, never by work that waits, so that stopping admissions does not wait for work that holds this instance's
	 * monitor.
	 */
	private final Object admissionGate = new Object();
	/**
	 * Indicates whether a launch that arrives is answered as stopped. It is written only while holding the admission
	 * gate, and read without it to refuse a launch early.
	 */
	private volatile boolean admissionsStopped;
	/**
	 * The number of the current round of admissions, which each resumption of admissions starts anew, guarded by the
	 * admission gate.
	 */
	private long admissionRound;
	/**
	 * Told of each admission while the admission gate is held, guarded by the admission gate.
	 */
	private Runnable admissionListener = () ->
	{
	};
	/**
	 * The round of admissions that admitted each request, by request identifier, guarded by this instance's monitor.
	 */
	private final Map<String, Long> admittedRounds = new HashMap<>();

	/**
	 * Creates a broker for an already prepared nested session whose session has no CAT plugin that its requested sessions
	 * read. The runner creates its access directories before sandbox setup.
	 *
	 * @param nestedSession the requesting nested session
	 * @param manager       records the nested session's lifecycle in its manifest, including how many requests the broker
	 *                      has accepted; the broker keeps it
	 * @param options       the requesting runner's options
	 * @param starter       resolves and starts child runners
	 */
	public SessionRequestBroker(NestedSession nestedSession, NestedSessionManager manager, HarnessRunnerOptions options,
		RequestedSessionStarter starter)
	{
		this(nestedSession, manager, options, null, starter);
	}

	/**
	 * Creates a broker for an already prepared nested session whose requested sessions may read the CAT plugin that the
	 * nested session's commands run. The runner creates its access directories before sandbox setup.
	 *
	 * @param nestedSession the requesting nested session
	 * @param manager       records the nested session's lifecycle in its manifest, including how many requests the broker
	 *                      has accepted; the broker keeps it
	 * @param options       the requesting runner's options
	 * @param catPlugin     the directory of the CAT plugin installed in the nested session's harness session's home,
	 *                      whose launchers the session's commands run, or {@code null} if the session has none
	 * @param starter       resolves and starts child runners
	 */
	public SessionRequestBroker(NestedSession nestedSession, NestedSessionManager manager, HarnessRunnerOptions options,
		Path catPlugin, RequestedSessionStarter starter)
	{
		this(nestedSession, manager, options, catPlugin, hostEnvironment(), starter);
	}

	/**
	 * Creates a broker for an already prepared nested session whose requested sessions may read the CAT plugin that the
	 * nested session's commands run, and whose requested sessions' runners have the given environment.
	 *
	 * @param nestedSession the requesting nested session
	 * @param manager       records the nested session's lifecycle in its manifest, including how many requests the broker
	 *                      has accepted; the broker keeps it
	 * @param options       the requesting runner's options
	 * @param catPlugin     the directory of the CAT plugin installed in the nested session's harness session's home,
	 *                      whose launchers the session's commands run, or {@code null} if the session has none
	 * @param environment   the environment that the requested sessions' runners have, whose {@code PATH} names
	 *                      bubblewrap
	 * @param starter       resolves and starts child runners
	 * @throws NullPointerException if any of the arguments other than {@code catPlugin} are null
	 */
	public SessionRequestBroker(NestedSession nestedSession, NestedSessionManager manager, HarnessRunnerOptions options,
		Path catPlugin, Map<String, String> environment, RequestedSessionStarter starter)
	{
		this(nestedSession, manager, options, catPlugin, null, environment, starter, RequestLimits.IN_NESTED_SESSION,
			new ProcessHandleLiveness(), ResultsCopy.Mover.rename());
	}

	/**
	 * Creates a broker for an already prepared nested session whose requests the broker checks against the policy that
	 * the runner applied to the nested session's sandbox. The runner creates its access directories before sandbox setup.
	 *
	 * @param nestedSession the requesting nested session
	 * @param manager       records the nested session's lifecycle in its manifest, including how many requests the broker
	 *                      has accepted; the broker keeps it
	 * @param options       the requesting runner's options
	 * @param catPlugin     the directory of the CAT plugin installed in the nested session's harness session's home,
	 *                      whose launchers the session's commands run, or {@code null} if the session has none
	 * @param ownerPolicy   the policy that the nested session's sandbox applies to its commands, or {@code null} if the
	 *                      runner states none, in which case a request that needs the policy is refused
	 * @param starter       resolves and starts child runners
	 */
	public SessionRequestBroker(NestedSession nestedSession, NestedSessionManager manager, HarnessRunnerOptions options,
		Path catPlugin, ParentPolicy ownerPolicy, RequestedSessionStarter starter)
	{
		this(nestedSession, manager, options, catPlugin, ownerPolicy, hostEnvironment(), starter,
			RequestLimits.IN_NESTED_SESSION, new ProcessHandleLiveness(), ResultsCopy.Mover.rename());
	}

	/**
	 * Creates a broker for an already prepared nested session whose request archives must stay within the given bounds.
	 *
	 * @param nestedSession the requesting nested session
	 * @param manager       records the nested session's lifecycle in its manifest, including how many requests the broker
	 *                      has accepted; the broker keeps it
	 * @param options       the requesting runner's options
	 * @param starter       resolves and starts child runners
	 * @param limits        the bounds that each request's archive must stay within
	 */
	public SessionRequestBroker(NestedSession nestedSession, NestedSessionManager manager, HarnessRunnerOptions options,
		RequestedSessionStarter starter, RequestLimits limits)
	{
		this(nestedSession, manager, options, starter, limits, new ProcessHandleLiveness());
	}

	/**
	 * Creates a broker for an already prepared nested session whose request archives must stay within the given bounds.
	 * Its children run in as many slots, in the nested session's directory, as the nested session's options allow to run
	 * at once.
	 *
	 * @param nestedSession the requesting nested session
	 * @param manager       records the nested session's lifecycle in its manifest, including how many requests the broker
	 *                      has accepted; the broker keeps it
	 * @param options       the requesting runner's options
	 * @param starter       resolves and starts child runners
	 * @param limits        the bounds that each request's archive must stay within
	 * @param liveness      checks and stops the processes that a slot's previous session left
	 */
	public SessionRequestBroker(NestedSession nestedSession, NestedSessionManager manager, HarnessRunnerOptions options,
		RequestedSessionStarter starter, RequestLimits limits, HarnessProcessLiveness liveness)
	{
		this(nestedSession, manager, options, starter, limits, liveness, ResultsCopy.Mover.rename());
	}

	/**
	 * Creates a broker for an already prepared nested session whose request archives must stay within the given bounds,
	 * and which moves its requested sessions' results out of their slots with a given mover.
	 *
	 * @param nestedSession the requesting nested session
	 * @param manager       records the nested session's lifecycle in its manifest, including how many requests the broker
	 *                      has accepted; the broker keeps it
	 * @param options       the requesting runner's options
	 * @param starter       resolves and starts child runners
	 * @param limits        the bounds that each request's archive must stay within
	 * @param liveness      checks and stops the processes that a slot's previous session left
	 * @param mover         renames the files and directories of a requested session's results into its response
	 * @throws NullPointerException if any of the arguments are null
	 */
	public SessionRequestBroker(NestedSession nestedSession, NestedSessionManager manager, HarnessRunnerOptions options,
		RequestedSessionStarter starter, RequestLimits limits, HarnessProcessLiveness liveness, ResultsCopy.Mover mover)
	{
		this(nestedSession, manager, options, null, null, hostEnvironment(), starter, limits, liveness, mover);
	}

	/**
	 * Creates a broker for an already prepared nested session whose request archives must stay within the given bounds.
	 * Its children run in as many slots, in the nested session's directory, as the nested session's options allow to run
	 * at once.
	 *
	 * @param nestedSession the requesting nested session
	 * @param manager       records the nested session's lifecycle in its manifest, including how many requests the broker
	 *                      has accepted; the broker keeps it
	 * @param options       the requesting runner's options
	 * @param catPlugin     the directory of the CAT plugin that the nested session's commands run, which the nested
	 *                      session's requested sessions may read, or {@code null} if the nested session has none
	 * @param ownerPolicy   the policy that the nested session's sandbox applies to its commands, or {@code null} if the
	 *                      runner states none
	 * @param environment   the environment that the requested sessions' runners have
	 * @param starter       resolves and starts child runners
	 * @param limits        the bounds that each request's archive must stay within
	 * @param liveness      checks and stops the processes that a slot's previous session left
	 * @param mover         renames the files and directories of a requested session's results into its response
	 */
	private SessionRequestBroker(NestedSession nestedSession, NestedSessionManager manager, HarnessRunnerOptions options,
		Path catPlugin, ParentPolicy ownerPolicy, Map<String, String> environment, RequestedSessionStarter starter,
		RequestLimits limits, HarnessProcessLiveness liveness, ResultsCopy.Mover mover)
	{
		this(new NestedSessionSite(nestedSession, manager, options, catPlugin, ownerPolicy, environment, limits,
			new SessionSlots(SessionRequestAccess.requestedSlotsDirectory(nestedSession), options.maximumConcurrency(),
				liveness, manager.fileLocks()), starter, mover));
	}

	/**
	 * Returns the environment that the runner's own process has, which its requested sessions' runners inherit.
	 *
	 * @return the environment
	 */
	private static Map<String, String> hostEnvironment()
	{
		return Platform.current().environment(System.getenv());
	}

	/**
	 * Creates a broker that serves the requests of a site.
	 *
	 * @param site    where the requests arrive and what their children receive
	 * @throws NullPointerException if any of the arguments are null
	 */
	SessionRequestBroker(Site site)
	{
		requireThat(site, "site").isNotNull();
		this.site = site;
	}

	/**
	 * Starts paced discovery using the session's ticker, after stating the nested session's limits in its
	 * {@link SessionRequestAccess#LIMITS_FILE}. The broker continues the count of the requests that the nested session
	 * accepted before this broker started. Any discovery failure is reported by {@link #close()}.
	 *
	 * @param ticker the injected scan schedule
	 * @throws IOException if the nested session's count of requests cannot be read, or its limits cannot be written
	 */
	public void start(HeartbeatTicker ticker) throws IOException
	{
		synchronized (this)
		{
			requireThat(ticker, "ticker").isNotNull();
			if (monitor != null || stopped)
				throw new IllegalStateException("The session request broker has already started or stopped");
			accepted = site.acceptedBefore();
			site.accepted(json, accepted);
			monitor = ticker.start(() ->
			{
				// A failure of discovery, or one that an earlier request left, is kept for close(). Discovery goes on at
				// the next tick, as a failure such as a full disk may pass, and the requesters that wait for answers
				// would otherwise wait for a broker that no longer looks for their requests.
				synchronized (this)
				{
					try
					{
						discover();
					}
					catch (IOException e)
					{
						recordTickFailure(e);
					}
					catch (RuntimeException e)
					{
						recordTickFailure(new IOException(e.getMessage(), e));
					}
				}
			});
		}
	}

	/**
	 * Discovers new non-temporary request archives once. Invalid requests receive a refusal without starting a child.
	 * A request whose archive another handle still holds open on Windows gets no response and is taken by a later scan.
	 *
	 * @throws IOException if discovery or response publication fails, or if the broker failed while it served an
	 *                     earlier request, such as when it could not write that request's answer. Each such failure is
	 *                     thrown once, either here or by {@link #close()}.
	 */
	public void scan() throws IOException
	{
		synchronized (this)
		{
			if (failure != null)
			{
				// A caller that closes the broker in a try-with-resources statement would otherwise receive the same
				// exception from close(), and adding an exception to itself as suppressed fails with an
				// IllegalArgumentException that replaces the failure
				IOException reported = failure;
				failure = null;
				throw reported;
			}
			discover();
		}
	}

	/**
	 * Discovers new non-temporary request archives once, as {@link #scan()} does, without reporting a failure that an
	 * earlier request left.
	 *
	 * @throws IOException if discovery or response publication fails
	 */
	private void discover() throws IOException
	{
		synchronized (this)
		{
			answerUnanswered();
			Path requests = site.requests();
			List<String> pending = RequestArchive.pendingIds(requests, "");
			// A recovery request can fence a dead sender's archive before this scan would admit its launch.
			pending.sort(Comparator.comparing(id -> !id.startsWith(RetainedTrialRequest.PREFIX)));
			// The requests are listed before the ended launchers are stopped, so that a launch that resumes or discards
			// the session of a launcher that ended before the launch was made finds that session being stopped, and
			// waits for it instead of being refused as if another launch held it
			serveStreams(requests);
			for (String id : pending)
			{
				if (takenRequests.contains(id))
					continue;
				Path file = requests.resolve(id + RequestArchive.EXTENSION);
				Path directory = site.responses().resolve(id);
				Optional<Path> link = ResponseFolder.findLink(directory);
				if (link.isPresent())
					ResponseFolder.replaceLinks(directory);
				else if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS))
					continue;
				else
					Files.createDirectory(directory);
				boolean busy = false;
				try
				{
					if (link.isPresent())
						refuseLinkedResponse(id, link.get(), directory);
					else
						busy = !take(id, file, directory);
				}
				catch (IOException e)
				{
					noteUnanswered(id, e);
					throw e;
				}
				finally
				{
					if (!busy)
					{
						takenRequests.add(id);
						site.taken(file);
					}
				}
			}
			// The requests that this scan took receive their first records without waiting for the next scan
			serveStreams(requests);
		}
	}

	/**
	 * Answers as refused a request where a link lay in place of the responses folder or of its response directory when
	 * this scan reached it. Such a request is not read and starts nothing.
	 *
	 * @param id        the request ID
	 * @param link      the link that lay there
	 * @param directory the request's response directory, which is a folder of its own again
	 * @throws IOException if the response cannot be published
	 */
	private void refuseLinkedResponse(String id, Path link, Path directory) throws IOException
	{
		String reason = ResponseFolder.refusal(link);
		if (isSessionRequest(id))
			respond(id, "", "refused", reason, "", directory);
		else
			WorktreeResponse.refused(reason).write(json, id, directory);
	}

	/**
	 * Indicates whether a request asks for a session, and not for an operation on a worktree, a nested session, a
	 * retained trial, hooks or the sandbox, which is answered in another form.
	 *
	 * @param id the request ID, whose prefix names what the request asks for
	 * @return {@code true} if the ID has none of the prefixes of the other requests
	 */
	private static boolean isSessionRequest(String id)
	{
		return Stream.of(WorktreeRequest.PREFIX, DiscardRequest.PREFIX, SandboxCheckRequest.PREFIX,
			SandboxStatusRequest.PREFIX, RetainedTrialRequest.PREFIX, HookComparisonRequest.PREFIX).
			noneMatch(id::startsWith);
	}

	/**
	 * Answers or starts one request whose response directory this scan created. When another handle to the request's
	 * archive is open, the program that wrote it may not have closed it yet, so the request is not answered, counted or
	 * released, and its response directory is removed so that a later scan takes it.
	 *
	 * @param id        the request ID
	 * @param file      the request archive
	 * @param directory the request's response directory
	 * @return {@code true} if the request was answered or started, or {@code false} if its archive is busy
	 * @throws IOException if a response cannot be published
	 */
	private boolean take(String id, Path file, Path directory) throws IOException
	{
		if (id.startsWith(WorktreeRequest.PREFIX))
			return takeWorktree(id, file, directory);
		if (id.startsWith(DiscardRequest.PREFIX))
			return takeDiscard(id, file, directory);
		if (id.startsWith(SandboxCheckRequest.PREFIX))
			return takeSandboxCheck(id, file, directory);
		if (id.startsWith(SandboxStatusRequest.PREFIX))
			return takeSandboxStatus(id, file, directory);
		if (id.startsWith(RetainedTrialRequest.PREFIX))
			return takeRetainedTrial(id, file, directory);
		if (id.startsWith(HookComparisonRequest.PREFIX))
			return takeHookComparison(id, file, directory);
		if (stopped || admissionsStopped)
		{
			respond(id, "", site.closedStatus(), site.closedReason(), "", directory);
			return true;
		}
		if (!Files.notExists(trialAdmissionFence(id), LinkOption.NOFOLLOW_LINKS))
		{
			respond(id, "", "stopped", "Recovery settled this original trial launch", "", directory);
			return true;
		}
		try
		{
			Path inputs = directory.resolve(INPUTS);
			Path copy = directory.resolve(ARCHIVE_COPY);
			Optional<CommandProbe> probe;
			Predicate<Path> omitted;
			List<Path> targets;
			try
			{
				copyArchive(file, copy);
				byte[] manifest = RequestArchive.readManifest(copy, site.limits());
				// Taken before the first check, so that every check uses the reading that the probe selects, and so that
				// the file goes whatever happens to the request
				probe = site.probe(id, probeValue(manifest));
				// Left out while the archive is extracted: the requesting session may replace a folder of an extracted
				// copy with a link, through which a deletion afterwards would delete the files that the link leads to
				omitted = findDeniedEvidence(manifest, probe);
				Files.createDirectory(inputs);
				targets = RequestArchive.unpack(copy, inputs, site.limits(), omitted);
			}
			finally
			{
				Files.deleteIfExists(copy);
			}
			requireReadable(targets, probe);
			LaunchRequest request = site.read(json, inputs, omitted);
			// Checked before the request is counted, so that a refused one uses no launch
			List<TrialPluginInput> plugins = selectPlugins(request, probe);
			// A guarded resume has its own envelope, separate from the original launch's admission fence.
			if (request.retainedTrialClaim().isPresent() && !StreamedRequest.senderRuns(site.requests(), id))
			{
				respond(id, request.harness(), "stopped", "The launcher that requested the guarded resume ended before " +
					"admission", "", directory);
				return true;
			}
			// A request that resumes a session continues the session that an earlier request started
			if (request.resume().isEmpty())
			{
				Optional<String> refusal = site.refusal(accepted);
				if (refusal.isPresent())
				{
					respond(id, "", "refused", refusal.get(), "", directory);
					return true;
				}
			}
			// The request that arrives while admissions are stopped has been read, and is answered without counting it
			if (!admit(id))
			{
				respond(id, "", site.closedStatus(), site.closedReason(), "", directory);
				return true;
			}
			if (request.resume().isEmpty())
			{
				accepted += 1;
				site.accepted(json, accepted);
			}
			harnesses.put(id, request.harness());
			List<String> arguments = arguments(request, plugins, directory);
			if (request.streamed())
				streams.put(id, new Streamed(directory));
			else if (Files.isRegularFile(site.requests().resolve(StreamedRequest.lockFileName(id)),
				LinkOption.NOFOLLOW_LINKS))
			{
				// A launcher holds the lock of its request until it ends. A request without one, such as one that
				// request-session makes, may outlive the program that made it.
				held.put(id, directory);
			}
			submitLaunch(id, request, probe, arguments, directory);
		}
		catch (RequestArchiveBusyException _)
		{
			Files.delete(directory);
			return false;
		}
		catch (IOException | IllegalArgumentException | JacksonException e)
		{
			site.probe(id, Optional.empty());
			respond(id, "", "refused", e.getMessage(), "", directory);
		}
		return true;
	}

	/**
	 * Tracks accepted launches while their worker can still take, start or release a slot. The admitting thread
	 * holds this instance's monitor. A guarded resume runs under a new envelope for the original request's slot.
	 *
	 * @param id        the accepted request ID
	 * @param request   the captured launch
	 * @param probe     the outcome of the sandbox probe that the requesting command ran, or empty if the site takes none
	 * @param arguments the child runner options
	 * @param directory the request's response directory
	 */
	private void submitLaunch(String id, LaunchRequest request, Optional<CommandProbe> probe, List<String> arguments,
		Path directory)
	{
		String original = request.retainedTrialClaim().map(RetainedTrialClaim::requestId).map(UUID::toString).orElse(id);
		activeLaunches.put(id, original);
		children.submit(() ->
		{
			try
			{
				execute(id, request, probe, arguments, directory);
			}
			finally
			{
				synchronized (this)
				{
					activeLaunches.remove(id);
				}
			}
		});
	}

	/**
	 * Takes a hook comparison for a site that has an authenticated native comparison service.
	 *
	 * @param id the request identity
	 * @param file the published archive
	 * @param directory the broker-owned response directory
	 * @return whether the broker took the request, false if the sender still holds the archive open
	 * @throws IOException if the response cannot be published
	 */
	private boolean takeHookComparison(String id, Path file, Path directory) throws IOException
	{
		Optional<HookComparisonService> service = site.hookComparison();
		if (stopped)
		{
			WorktreeResponse.failed(site.closedReason()).write(json, id, directory);
			return true;
		}
		if (service.isEmpty())
		{
			WorktreeResponse.refused("This request server cannot compare Codex plugin hooks").write(json, id,
				directory);
			return true;
		}
		Path inputs = directory.resolve(INPUTS);
		HookComparisonRequest request;
		Optional<CommandProbe> probe;
		try
		{
			unpack(file, directory, inputs);
			request = HookComparisonRequest.read(json, inputs);
			probe = site.probe(id, probeValue(inputs));
		}
		catch (RequestArchiveBusyException _)
		{
			Files.delete(directory);
			return false;
		}
		catch (IOException | IllegalArgumentException | JacksonException e)
		{
			site.probe(id, Optional.empty());
			TemporaryDirectories.deleteRecursively(inputs);
			WorktreeResponse.refused(String.valueOf(e.getMessage())).write(json, id, directory);
			return true;
		}
		children.submit(() -> serveHookComparison(id, directory, inputs, request, probe, service.orElseThrow()));
		return true;
	}

	/**
	 * Compares the captured inputs and cleans them up before publishing an answer.
	 *
	 * @param id the request identity
	 * @param directory the broker-owned response directory
	 * @param inputs the extracted request archive
	 * @param request the validated workspace and plugins
	 * @param probe the outcome of the sandbox probe that the requesting command ran, or empty if the site takes none
	 * @param service the broker's authenticated native runner service
	 */
	private void serveHookComparison(String id, Path directory, Path inputs, HookComparisonRequest request,
		Optional<CommandProbe> probe, HookComparisonService service)
	{
		try
		{
			HookComparisonResult result;
			try
			{
				result = service.compare(request, probe, directory);
			}
			finally
			{
				// Through a link in place of the response directory, the inputs' path names a folder of the link's target.
				// The link stays for the response's writer, which replaces it and reports it
				if (ResponseFolder.findLink(directory).isEmpty())
					TemporaryDirectories.deleteRecursively(inputs);
			}
			result.write(json, id, directory);
		}
		catch (InterruptedException _)
		{
			writeComparisonFailure(id, directory, "The request server stopped the hook comparison");
			Thread.currentThread().interrupt();
		}
		catch (IOException | IllegalArgumentException e)
		{
			writeComparisonFailure(id, directory, String.valueOf(e.getMessage()));
		}
	}

	/**
	 * Reports a comparison failure without publishing an incomplete result.
	 *
	 * @param id the request identity
	 * @param directory the broker-owned response directory
	 * @param reason the failure message
	 */
	private void writeComparisonFailure(String id, Path directory, String reason)
	{
		try
		{
			WorktreeResponse.failed(reason).write(json, id, directory);
		}
		catch (IOException e)
		{
			synchronized (this)
			{
				recordUnanswered(id, e);
			}
		}
	}

	/**
	 * Answers or submits one worktree request whose response directory this scan created. A request whose archive is
	 * busy is left for a later scan, as a launch is.
	 *
	 * @param id        the request ID
	 * @param file      the request archive
	 * @param directory the request's response directory
	 * @return {@code true} if the request was answered or submitted, or {@code false} if its archive is busy
	 * @throws IOException if a response cannot be published
	 */
	private boolean takeWorktree(String id, Path file, Path directory) throws IOException
	{
		if (stopped)
		{
			WorktreeResponse.failed(site.closedReason()).write(json, id, directory);
			return true;
		}
		WorktreeRequest request;
		Optional<CommandProbe> probe;
		Path inputs = directory.resolve(INPUTS);
		try
		{
			unpack(file, directory, inputs);
			request = WorktreeRequest.read(json, inputs);
			probe = site.probe(id, probeValue(inputs));
		}
		catch (RequestArchiveBusyException _)
		{
			Files.delete(directory);
			return false;
		}
		catch (IOException | IllegalArgumentException | JacksonException e)
		{
			site.probe(id, Optional.empty());
			WorktreeResponse.refused(String.valueOf(e.getMessage())).write(json, id, directory);
			return true;
		}
		finally
		{
			if (Files.exists(inputs, LinkOption.NOFOLLOW_LINKS))
				TemporaryDirectories.deleteRecursively(inputs);
		}
		worktrees.submit(() -> serveWorktree(id, request, probe, directory));
		return true;
	}

	/**
	 * Takes a discard request, which takes no slot, no permit and no count of the requests that the site allows: the
	 * broker carries it out on its worktree thread, so that the wait for the nested session's processes to stop never
	 * delays a launch.
	 *
	 * @param id        the request ID
	 * @param file      the request archive
	 * @param directory the request's response directory
	 * @return {@code true} if the request was answered or started, or {@code false} if its archive is busy
	 * @throws IOException if a response cannot be published
	 */
	private boolean takeDiscard(String id, Path file, Path directory) throws IOException
	{
		if (stopped)
		{
			WorktreeResponse.failed(site.closedReason()).write(json, id, directory);
			return true;
		}
		DiscardRequest request;
		Path inputs = directory.resolve(INPUTS);
		try
		{
			unpack(file, directory, inputs);
			request = DiscardRequest.read(json, inputs);
		}
		catch (RequestArchiveBusyException _)
		{
			Files.delete(directory);
			return false;
		}
		catch (IOException | IllegalArgumentException | JacksonException e)
		{
			WorktreeResponse.refused(String.valueOf(e.getMessage())).write(json, id, directory);
			return true;
		}
		finally
		{
			if (Files.exists(inputs, LinkOption.NOFOLLOW_LINKS))
				TemporaryDirectories.deleteRecursively(inputs);
		}
		worktrees.submit(() -> serveDiscard(id, request, directory));
		return true;
	}

	/**
	 * Carries out a discard request on the broker's worktree thread and publishes its response.
	 *
	 * @param id        the request ID
	 * @param request   the request
	 * @param directory the request's response directory
	 */
	private void serveDiscard(String id, DiscardRequest request, Path directory)
	{
		try
		{
			WorktreeResponse response;
			try
			{
				String result = DiscardRequest.ABSENT;
				if (site.slots().discard(request.sessionId()))
					result = DiscardRequest.DISCARDED;
				response = new WorktreeResponse(WorktreeRequest.DONE, "", Optional.of(result));
			}
			catch (SessionRefusedException e)
			{
				response = WorktreeResponse.refused(String.valueOf(e.getMessage()));
			}
			catch (IOException e)
			{
				response = WorktreeResponse.failed(String.valueOf(e.getMessage()));
			}
			catch (InterruptedException _)
			{
				Thread.currentThread().interrupt();
				response = WorktreeResponse.failed(site.closedReason());
			}
			response.write(json, id, directory);
		}
		catch (IOException e)
		{
			synchronized (this)
			{
				recordUnanswered(id, e);
			}
		}
	}

	/**
	 * Takes a sandbox check request, which takes no slot, no permit and no count of the requests that the site allows,
	 * and answers it on the broker's worktree thread.
	 *
	 * @param id        the request ID
	 * @param file      the request archive
	 * @param directory the request's response directory
	 * @return {@code true} if the request was answered or started, or {@code false} if its archive is busy
	 * @throws IOException if a response cannot be published
	 */
	private boolean takeSandboxCheck(String id, Path file, Path directory) throws IOException
	{
		if (stopped)
		{
			WorktreeResponse.failed(site.closedReason()).write(json, id, directory);
			return true;
		}
		Path inputs = directory.resolve(INPUTS);
		Optional<CommandProbe> probe;
		try
		{
			unpack(file, directory, inputs);
			probe = site.probe(id, SandboxCheckRequest.read(json, inputs));
		}
		catch (RequestArchiveBusyException _)
		{
			Files.delete(directory);
			return false;
		}
		catch (IOException | IllegalArgumentException | JacksonException e)
		{
			site.probe(id, Optional.empty());
			WorktreeResponse.refused(String.valueOf(e.getMessage())).write(json, id, directory);
			return true;
		}
		finally
		{
			if (Files.exists(inputs, LinkOption.NOFOLLOW_LINKS))
				TemporaryDirectories.deleteRecursively(inputs);
		}
		worktrees.submit(() -> serveSandboxCheck(id, probe, directory));
		return true;
	}

	/**
	 * Answers a sandbox check request on the broker's worktree thread: done when the site's session has a sandbox, and
	 * refused with the reason when it has none.
	 *
	 * @param id        the request ID
	 * @param probe     the outcome of the sandbox probe that the requesting command ran, or empty if the site takes none
	 * @param directory the request's response directory
	 */
	private void serveSandboxCheck(String id, Optional<CommandProbe> probe, Path directory)
	{
		try
		{
			WorktreeResponse response;
			try
			{
				Optional<String> refusal = site.sandboxRefusal(probe);
				if (refusal.isPresent())
					response = WorktreeResponse.refused(refusal.get());
				else
					response = WorktreeResponse.done();
			}
			catch (SessionRefusedException e)
			{
				response = WorktreeResponse.refused(String.valueOf(e.getMessage()));
			}
			catch (IOException e)
			{
				response = WorktreeResponse.failed(String.valueOf(e.getMessage()));
			}
			response.write(json, id, directory);
		}
		catch (IOException e)
		{
			synchronized (this)
			{
				recordUnanswered(id, e);
			}
		}
	}

	/**
	 * Takes a sandbox status request, which takes no slot, no permit and no count of the requests that the site allows,
	 * and answers it on a thread of its own, because the write test that the report runs can take minutes.
	 *
	 * @param id        the request ID
	 * @param file      the request archive
	 * @param directory the request's response directory
	 * @return {@code true} if the request was answered or started, or {@code false} if its archive is busy
	 * @throws IOException if a response cannot be published
	 */
	private boolean takeSandboxStatus(String id, Path file, Path directory) throws IOException
	{
		if (stopped)
		{
			WorktreeResponse.failed(site.closedReason()).write(json, id, directory);
			return true;
		}
		Path inputs = directory.resolve(INPUTS);
		Optional<CommandProbe> probe;
		try
		{
			unpack(file, directory, inputs);
			probe = site.probe(id, SandboxStatusRequest.read(json, inputs));
		}
		catch (RequestArchiveBusyException _)
		{
			Files.delete(directory);
			return false;
		}
		catch (IOException | IllegalArgumentException | JacksonException e)
		{
			site.probe(id, Optional.empty());
			WorktreeResponse.refused(String.valueOf(e.getMessage())).write(json, id, directory);
			return true;
		}
		finally
		{
			if (Files.exists(inputs, LinkOption.NOFOLLOW_LINKS))
				TemporaryDirectories.deleteRecursively(inputs);
		}
		children.submit(() -> serveSandboxStatus(id, probe, directory));
		return true;
	}

	/**
	 * Answers a sandbox status request: done with the site's report, refused with the reason when the site does not
	 * report its session's sandbox, and failed with the cause when the report cannot be made.
	 *
	 * @param id        the request ID
	 * @param probe     the outcome of the sandbox probe that the requesting command ran, or empty if the site takes none
	 * @param directory the request's response directory
	 */
	private void serveSandboxStatus(String id, Optional<CommandProbe> probe, Path directory)
	{
		try
		{
			WorktreeResponse response;
			try
			{
				response = new WorktreeResponse(WorktreeRequest.DONE, "", Optional.of(site.sandboxStatus(probe)));
			}
			catch (SessionRefusedException e)
			{
				response = WorktreeResponse.refused(String.valueOf(e.getMessage()));
			}
			catch (IOException e)
			{
				response = WorktreeResponse.failed(String.valueOf(e.getMessage()));
			}
			response.write(json, id, directory);
		}
		catch (IOException e)
		{
			synchronized (this)
			{
				recordUnanswered(id, e);
			}
		}
	}

	/**
	 * Takes a retained-trial request under the admission monitor. When the original sender and any accepted worker
	 * have ended, creates the admission fence before the durable slot operation can report absence or discard.
	 *
	 * @param id        the recovery request's envelope ID
	 * @param file      the recovery request's archive
	 * @param directory the recovery request's response directory
	 * @return {@code true} if the request was answered or submitted, or {@code false} if its archive is busy
	 * @throws IOException if a response cannot be published
	 */
	private boolean takeRetainedTrial(String id, Path file, Path directory) throws IOException
	{
		if (stopped)
		{
			WorktreeResponse.failed(site.closedReason()).write(json, id, directory);
			return true;
		}
		RetainedTrialRequest request;
		Path inputs = directory.resolve(INPUTS);
		try
		{
			unpack(file, directory, inputs);
			request = RetainedTrialRequest.read(json, inputs);
		}
		catch (RequestArchiveBusyException _)
		{
			Files.delete(directory);
			return false;
		}
		catch (IOException | IllegalArgumentException | JacksonException e)
		{
			WorktreeResponse.refused(String.valueOf(e.getMessage())).write(json, id, directory);
			return true;
		}
		finally
		{
			if (Files.exists(inputs, LinkOption.NOFOLLOW_LINKS))
				TemporaryDirectories.deleteRecursively(inputs);
		}
		settleTrial(id, request, directory);
		return true;
	}

	/**
	 * Checks whether the original launch can still start, and otherwise fences it before submitting the slot
	 * operation. The admitting thread holds this instance's monitor.
	 *
	 * @param id        the recovery request's envelope ID
	 * @param request   the recovery operation and original request ID
	 * @param directory the recovery request's response directory
	 * @throws IOException if a response cannot be published
	 */
	private void settleTrial(String id, RetainedTrialRequest request, Path directory) throws IOException
	{
		String original = request.requestId().toString();
		boolean busy;
		try
		{
			busy = activeLaunches.containsValue(original) || StreamedRequest.senderRuns(site.requests(), original);
			if (!busy && request.operation() != RetainedTrialRequest.Operation.EXPORT_SUCCESSOR)
			{
				try
				{
					Files.createFile(trialAdmissionFence(original));
				}
				catch (FileAlreadyExistsException _)
				{
					// A previous recovery request already fenced the launch.
				}
			}
		}
		catch (IOException e)
		{
			WorktreeResponse.failed(String.valueOf(e.getMessage())).write(json, id, directory);
			return;
		}
		if (busy)
			busyTrial(request.requestId()).write(json, id, directory);
		else
			worktrees.submit(() -> serveRetainedTrial(id, request, directory));
	}

	/**
	 * Settles the operation on the broker's control thread, outside the admission monitor. A guarded
	 * resume that the broker accepted during inspection makes the observation busy until that worker settles.
	 *
	 * @param id        the recovery request's envelope ID
	 * @param request   the recovery operation and original request ID
	 * @param directory the recovery request's response directory
	 */
	private void serveRetainedTrial(String id, RetainedTrialRequest request, Path directory)
	{
		try
		{
			RetainedTrialResponse response;
			try
			{
				response = switch (request.operation())
				{
					case STATUS -> site.slots().inspectTrial(request.requestId());
					case DISCARD -> site.slots().discardTrial(request.requestId(), request.identity());
					case EXPORT_SUCCESSOR -> site.slots().exportSuccessor(request, directory);
				};
			}
			catch (IOException e)
			{
				WorktreeResponse.failed(String.valueOf(e.getMessage())).write(json, id, directory);
				return;
			}
			synchronized (this)
			{
				if (request.operation() != RetainedTrialRequest.Operation.EXPORT_SUCCESSOR &&
					activeLaunches.containsValue(request.requestId().toString()))
					response = busyTrial(request.requestId());
				response.write(json, id, directory);
			}
		}
		catch (IOException e)
		{
			synchronized (this)
			{
				recordUnanswered(id, e);
			}
		}
	}

	/**
	 * Names the durable admission fence separately from the original request's response directory.
	 *
	 * @param original the original request ID
	 * @return the path of the fence
	 */
	private Path trialAdmissionFence(String original)
	{
		return site.responses().resolve(TRIAL_ADMISSION_FENCE + original);
	}

	/**
	 * Creates a busy response for an original trial launch.
	 *
	 * @param original the original request ID
	 * @return the response
	 */
	private static RetainedTrialResponse busyTrial(UUID original)
	{
		return new RetainedTrialResponse(original, RetainedTrialResponse.Status.BUSY, Optional.empty(),
			OptionalInt.empty());
	}

	/**
	 * Carries out a worktree request on the broker's worktree thread and publishes its response.
	 *
	 * @param id        the request ID
	 * @param request   the request
	 * @param probe     the outcome of the sandbox probe that the requesting command ran, or empty if the site takes
	 *                  none
	 * @param directory the request's response directory
	 */
	private void serveWorktree(String id, WorktreeRequest request, Optional<CommandProbe> probe, Path directory)
	{
		try
		{
			site.worktree(request, probe).write(json, id, directory);
		}
		catch (IOException e)
		{
			synchronized (this)
			{
				recordUnanswered(id, e);
			}
		}
	}

	/**
	 * Takes the records that each streamed request's sender has published since the last scan, in order, and stops the
	 * child of each request whose sender has ended or published an invalid record.
	 *
	 * @param requests the nested session's requests directory
	 * @throws IOException if a child cannot be stopped or its response cannot be published
	 */
	private void serveStreams(Path requests) throws IOException
	{
		if (stopped)
			return;
		for (Iterator<Map.Entry<String, Streamed>> entries = streams.entrySet().iterator(); entries.hasNext();)
		{
			Map.Entry<String, Streamed> entry = entries.next();
			String id = entry.getKey();
			Streamed stream = entry.getValue();
			if (cancelled.contains(id))
			{
				// The requesting turn stopped the child, and answered the request
				entries.remove();
				stream.records.add(Optional.empty());
				continue;
			}
			String stop = "";
			try
			{
				if (StreamedRequest.senderRuns(requests, id))
					stream.take(id, requests);
				else
					stop = LAUNCHER_ENDED;
			}
			catch (SessionRefusedException e)
			{
				stop = e.getMessage();
			}
			catch (IOException | JacksonException e)
			{
				stop = "The launcher that requested the session sent an invalid record: " + e.getMessage();
			}
			if (stop.isEmpty())
				continue;
			entries.remove();
			cancel(id);
			if (processes.containsKey(id))
				HarnessProcessTermination.stopRunner(processes.get(id));
			stream.records.add(Optional.empty());
			respondStopped(id, "stopped", stop, stream.directory);
		}
		for (Iterator<Map.Entry<String, Path>> entries = held.entrySet().iterator(); entries.hasNext();)
		{
			Map.Entry<String, Path> entry = entries.next();
			String id = entry.getKey();
			if (cancelled.contains(id))
			{
				entries.remove();
				continue;
			}
			if (StreamedRequest.senderRuns(requests, id))
				continue;
			entries.remove();
			cancel(id);
			if (processes.containsKey(id))
				HarnessProcessTermination.stopRunner(processes.get(id));
			respondStopped(id, "stopped", LAUNCHER_ENDED, entry.getValue());
		}
	}

	/**
	 * Returns the sandbox probe value that an extracted request carries. The request's own reader checks the rest of
	 * its manifest.
	 *
	 * @param inputs the private directory that holds the extracted request
	 * @return the value, or empty if the request carries none, carries one of another form, or has a manifest that is
	 *         not valid JSON
	 * @throws IOException if the manifest cannot be read
	 */
	private Optional<String> probeValue(Path inputs) throws IOException
	{
		return probeValue(Files.readAllBytes(inputs.resolve(RequestArchive.MANIFEST)));
	}

	/**
	 * Returns the sandbox probe value that a request's manifest carries.
	 *
	 * @param manifest the manifest's content
	 * @return the value, or empty if the request carries none, carries one of another form, or has a manifest that is
	 *         not valid JSON
	 */
	private Optional<String> probeValue(byte[] manifest)
	{
		return SandboxProbes.value(readTree(manifest));
	}

	/**
	 * Reads a manifest before the request's own reader does, which refuses a manifest that is not valid JSON.
	 *
	 * @param manifest the manifest's content
	 * @return the manifest, or a missing node if it is not valid JSON
	 */
	private JsonNode readTree(byte[] manifest)
	{
		try
		{
			return json.readTree(manifest);
		}
		catch (JacksonException _)
		{
			return MissingNode.getInstance();
		}
	}

	/**
	 * Returns which entries of a launch request's archive are left out because a read denial covers what they were packed
	 * from (see {@link RequestedEvidence}). The denials are those that the request and the requesting session's launch
	 * name, and those of that session's sandbox. A folder that CAT hides for its own purposes is none of them.
	 *
	 * @param manifest the request's manifest
	 * @param probe    the outcome of the sandbox probe that the requesting command ran, or empty if the site takes none
	 * @return the test of an entry's path relative to the extraction folder
	 * @throws SessionRefusedException if the request names evidence and the site states no policy for the requesting
	 *                                 session
	 * @throws IOException             if the policy or a path cannot be read, or the manifest names paths in another form
	 *                                 than lists of absolute paths
	 */
	private Predicate<Path> findDeniedEvidence(byte[] manifest, Optional<CommandProbe> probe) throws IOException
	{
		JsonNode request = readTree(manifest);
		List<Path> originals = RequestArchive.readOriginalEvidence(request);
		List<ParentPolicy> policies = List.of();
		if (!originals.isEmpty())
		{
			try
			{
				policies = site.ownerPolicies(probe);
			}
			catch (SessionRefusedException e)
			{
				throw new SessionRefusedException("The request names read-only evidence, which cannot be checked: " +
					e.getMessage(), e);
			}
		}
		List<Path> namedDenials = new ArrayList<>(RequestArchive.readDeniedReads(request));
		namedDenials.addAll(site.namedLaunchDenials());
		return RequestedEvidence.findDenied(originals, namedDenials, policies);
	}

	/**
	 * Requires that the requesting session may read each target that a link of its request's project leads to outside
	 * the project, because the requested session gets read access to it. An archive may name any target, so the broker
	 * does not trust the sender's sandbox to have refused one that the sender may not read.
	 *
	 * @param targets the absolute targets that the request's links name
	 * @param probe   the outcome of the sandbox probe that the requesting command ran, or empty if the site takes none
	 * @throws SessionRefusedException if a target does not exist, or the requesting session may not read it, or the
	 *                                 site states no policy for the requesting session, or
	 *                                 {@link Site#launchDenial(Path)} names a denial for a target
	 * @throws IOException             if the policy or a target's path cannot be read
	 */
	private void requireReadable(List<Path> targets, Optional<CommandProbe> probe) throws IOException
	{
		if (targets.isEmpty())
			return;
		List<ParentPolicy> policies;
		try
		{
			policies = site.ownerPolicies(probe);
		}
		catch (SessionRefusedException e)
		{
			throw new SessionRefusedException("The request's project holds a symbolic link to " + targets.get(0) +
				", which cannot be checked: " + e.getMessage(), e);
		}
		for (Path target : targets)
		{
			Path real;
			try
			{
				real = target.toRealPath();
			}
			catch (NoSuchFileException _)
			{
				throw new SessionRefusedException("The request's project holds a symbolic link to " + target +
					", which does not exist");
			}
			for (ParentPolicy policy : policies)
			{
				Optional<Path> denial = policy.readDenial(real);
				if (denial.isPresent())
				{
					throw new SessionRefusedException("The request's project holds a symbolic link to " + real +
						", which the requesting session may not read because its sandbox denies " + denial.get());
				}
			}
			Optional<Path> denial = site.launchDenial(real);
			if (denial.isPresent())
			{
				throw new SessionRefusedException("The request's project holds a symbolic link to " + real +
					", and the requesting session's launch denies it reading " + denial.get() + ", which the link would open");
			}
		}
	}

	/**
	 * Returns the plugins that the requested session loads (see {@link RequestedPlugins}).
	 *
	 * @param request the request
	 * @param probe   the outcome of the sandbox probe that the requesting command ran, or empty if the site takes none
	 * @return the plugins in the request's order
	 * @throws SessionRefusedException if the request names a plugin that the requesting session can change or may not
	 *                                 read, or that cannot be checked, or for which {@link Site#launchDenial(Path)}
	 *                                 names a denial, or the site states no policy for that session
	 * @throws IOException             if the policy or a plugin's files cannot be read
	 */
	private List<TrialPluginInput> selectPlugins(LaunchRequest request, Optional<CommandProbe> probe) throws IOException
	{
		if (request.plugins().isEmpty())
			return List.of();
		List<ParentPolicy> policies;
		try
		{
			policies = site.ownerPolicies(probe);
		}
		catch (SessionRefusedException e)
		{
			throw new SessionRefusedException("The request names a plugin, which cannot be checked: " + e.getMessage(), e);
		}
		List<TrialPluginInput> plugins = RequestedPlugins.select(request, policies);
		for (TrialPluginInput plugin : plugins)
		{
			Path real = plugin.path().toRealPath();
			Optional<Path> denial = site.launchDenial(real);
			if (denial.isPresent())
			{
				throw new SessionRefusedException("The request names the plugin " + real +
					", and the requesting session's launch denies it reading " + denial.get() + ", which the plugin would open");
			}
		}
		return plugins;
	}

	/**
	 * Copies a request's archive into its response directory and extracts it there.
	 *
	 * @param file      the request archive
	 * @param directory the broker-owned response directory
	 * @param inputs    the new directory that receives the archive's entries
	 * @return the absolute targets that links of the request's project lead to outside the project, which nothing has
	 *   checked
	 * @throws RequestArchiveBusyException if another handle to the archive is open on Windows
	 * @throws IOException                 if the archive is invalid or cannot be copied or extracted
	 */
	private List<Path> unpack(Path file, Path directory, Path inputs) throws IOException
	{
		Path copy = directory.resolve(ARCHIVE_COPY);
		try
		{
			copyArchive(file, copy);
			Files.createDirectory(inputs);
			return RequestArchive.unpack(copy, inputs, site.limits());
		}
		finally
		{
			Files.deleteIfExists(copy);
		}
	}

	/**
	 * Copies a request's archive into its response directory.
	 *
	 * @param file the request archive
	 * @param copy the new file in the broker-owned response directory
	 * @throws RequestArchiveBusyException if another handle to the archive is open on Windows
	 * @throws IOException                 if the archive is invalid or cannot be copied
	 */
	private void copyArchive(Path file, Path copy) throws IOException
	{
		// The broker has the user's permissions while the requesting session keeps running. Walking its input
		// directories would let it swap a link or junction into the path and make us read a file it may not read.
		// The launcher packs inside its sandbox, which refuses that read. We open only this single archive in
		// requests, whose path has no session-controlled directory, without following links and with one hard link.
		RequestArchive.copy(file, copy, site.limits());
	}

	/**
	 * Builds the runner options that every child receives from its request's private copies: its project,
	 * transcript and receipt, and the request's options, which only narrow the child or describe its own
	 * inputs. The child's results folder and the site's own options are added when the child starts.
	 *
	 * @param request   the validated request
	 * @param plugins   the plugins that the requested session loads
	 * @param directory the response directory
	 * @return the runner options
	 * @throws IOException if the request's extra permissions or answer schema cannot be written for the runner
	 */
	private List<String> arguments(LaunchRequest request, List<TrialPluginInput> plugins, Path directory)
		throws IOException
	{
		List<String> arguments = new ArrayList<>();
		if (request.resume().isPresent())
			arguments.addAll(List.of(RunnerArguments.RESUME_SLOT_OPTION, request.resume().get()));
		else
			arguments.addAll(List.of("--project", request.project().toString()));
		arguments.addAll(List.of("--output", directory.resolve("transcript.jsonl").toString(),
			"--receipt", directory.resolve("receipt.json").toString()));
		if (request.turnCopy())
		{
			arguments.addAll(List.of("--turn-copy", directory.resolve(TURN_COPY).toString()));
			request.resultProjectLinks().ifPresent(name -> arguments.addAll(List.of(
				RunnerArguments.RESULT_PROJECT_LINKS_OPTION, name.toString())));
		}
		if (request.conversation())
			arguments.add(RunnerArguments.CONTINUE_AFTER_FAILED_TURN_OPTION);
		// The requested session reads what its project's links lead to and never writes it; a session that resumes keeps
		// the choice that its start fixed
		if (request.resume().isEmpty())
			arguments.add(RunnerArguments.READ_ONLY_LINKS_OPTION);
		if (request.skipGitignored())
			arguments.add(RunnerArguments.SKIP_GITIGNORED_OPTION);
		// The requesting session writes its request, so no denial of the request may loosen another
		for (Path denied : request.deniedReads())
			arguments.addAll(List.of("--deny-read", denied.toString()));
		for (Path denied : request.catDeniedReads())
			arguments.addAll(List.of(RunnerArguments.CAT_DENY_READ_OPTION, denied.toString()));
		request.workspace().ifPresent(workspace -> arguments.addAll(List.of("--workspace", workspace.toString())));
		request.originalProject().ifPresent(original ->
			arguments.addAll(List.of(RunnerArguments.ORIGINAL_PROJECT_OPTION, original.toString())));
		request.originalWorkspace().ifPresent(original ->
			arguments.addAll(List.of(RunnerArguments.ORIGINAL_WORKSPACE_OPTION, original.toString())));
		request.stubDirectory().ifPresent(stubDirectory ->
			arguments.addAll(List.of(RunnerArguments.STUB_DIRECTORY_OPTION, stubDirectory)));
		for (Path copy : request.readOnlyEvidence())
			arguments.addAll(List.of("--read-only-evidence", copy.toString()));
		request.instructionFiles().ifPresent(files -> arguments.addAll(List.of("--instruction-files", files)));
		request.sessionRole().ifPresent(role -> arguments.addAll(List.of("--session-role", role)));
		request.toolOutputTokenLimit().ifPresent(limit ->
			arguments.addAll(List.of("--tool-output-token-limit", String.valueOf(limit))));
		for (TrialPluginInput plugin : plugins)
			plugin.appendArguments(arguments);
		request.agent().ifPresent(agent -> arguments.addAll(List.of("--agent", agent)));
		request.harnessHome().ifPresent(home -> arguments.addAll(List.of(RunnerArguments.HARNESS_HOME_OPTION,
			home.toString())));
		if (!request.model().isEmpty())
			arguments.addAll(List.of("--model", request.model()));
		if (!request.effort().isEmpty())
			arguments.addAll(List.of("--effort", request.effort()));
		if (request.sessionTranscripts())
			arguments.add("--session-transcripts");
		if (request.installCat())
			arguments.add("--install-cat");
		if (!request.extraPermissions().isEmpty())
		{
			arguments.addAll(RunnerInputFile.write(ExtraPermissions.OPTION, directory.resolve(ExtraPermissions.FILE_NAME),
				json.writeValueAsString(request.extraPermissions().toDocument(json))));
		}
		if (request.answerSchema().isPresent())
		{
			arguments.addAll(RunnerInputFile.write(RunnerArguments.ANSWER_SCHEMA_OPTION,
				directory.resolve("answer-schema.json"), request.answerSchema().get()));
		}
		return arguments;
	}

	/**
	 * Starts and feeds a child, then classifies its exit and retains its native transcripts.
	 *
	 * @param id the request id
	 * @param request the captured request
	 * @param probe the outcome of the sandbox probe that the requesting command ran, or empty if the site takes none
	 * @param arguments the child runner options
	 * @param directory the private response directory
	 */
	private void execute(String id, LaunchRequest request, Optional<CommandProbe> probe, List<String> arguments,
		Path directory)
	{
		Process process = null;
		SessionSlots.Slot slot = null;
		String startupGeneration = null;
		try
		{
			if (request.retainedTrialClaim().isPresent())
			{
				RetainedTrialClaim claim = request.retainedTrialClaim().get();
				slot = site.slots().acquireRetained(claim.requestId(), claim.identity(), claim.completedTurns()).
					orElseThrow(() -> new SessionRefusedException("The retained trial checkpoint changed"));
				synchronized (this)
				{
					// A scan that answered the request has replaced any link with a folder, so nothing is copied for a
					// request that was cancelled or stopped
					if (stopped || cancelled.contains(id))
						return;
					ResponseFolder.requireNoLink(directory);
				}
				slot.sessionFolder(request.harness()).copy(nestedSession ->
					RetainedTrialPrefix.publish(nestedSession, directory, claim.completedTurns()));
			}
			else if (request.resume().isPresent())
			{
				String sessionId = request.resume().get();
				Optional<SessionSlots.Slot> retained = site.slots().acquireRetained(sessionId, request.harness());
				if (retained.isEmpty())
					throw new SessionRefusedException(site.unknownSession(sessionId));
				slot = retained.get();
			}
			else
			{
				slot = site.slots().acquire(request.heldOut());
				// Recovery needs the request ID even if the launcher exits before it reads the harness session ID
				ObjectNode binding = json.createObjectNode().put("format_version", 1).put("request_id", id);
				SessionRequestCli.write(json, slot.root().resolve(ORIGINAL_REQUEST_FILE), binding);
			}
			boolean manualResume = request.resume().isPresent() && request.retainedTrialClaim().isEmpty();
			try (ExclusiveFileLock _ = SlotStartup.acquire(site.fileLocks(), slot.root()))
			{
				startupGeneration = SlotStartup.issue(slot.root(), ProcessHandle.current().pid(),
					SlotStartup.currentProcessStart(), manualResume);
			}
			List<String> options = new ArrayList<>(List.of("--results", slot.root().toString(), "--slot-id",
				slot.slotId()));
			options.addAll(List.of(RunnerArguments.STARTUP_PERMIT_OPTION, startupGeneration));
			options.addAll(arguments);
			RequestedRunner.Start launch = site.prepare(request, probe, slot.root());
			synchronized (this)
			{
				if (stopped || cancelled.contains(id))
					return;
				// The runner writes its results into the response directory. Checking it in the same step that commits the
				// request to a runner keeps a scan from replacing a link with a folder in between, which would start a
				// runner for a request that the scan has answered
				ResponseFolder.requireNoLink(directory);
				// The runner empties this folder before it copies each turn into it, so it starts only with a folder that the
				// server made
				if (request.turnCopy())
					ResponseFolder.createFolder(directory.resolve(TURN_COPY));
				slots.put(id, slot);
				starting.put(id, new LinkedHashSet<>());
			}
			process = launch.run(options, directory);
			Set<StopListener> listeners;
			boolean stoppedDuringStart;
			synchronized (this)
			{
				processes.put(id, process);
				startedRequests.add(id);
				listeners = starting.remove(id);
				stoppedDuringStart = stopped || cancelled.contains(id);
				if (stoppedDuringStart)
				{
					boolean running = process.isAlive();
					HarnessProcessTermination.stopRunner(process);
					// As for a runner that a stop finds among the processes, only one that was still running is reported
					if (!running)
						listeners = Set.of();
				}
			}
			if (stoppedDuringStart)
			{
				// The listeners may write to the requester, so they do not run while holding this instance's monitor
				tellStopped(id, listeners);
				return;
			}
			try (OutputStream input = process.getOutputStream())
			{
				OptionalInt suspension = OptionalInt.empty();
				if (request.streamed())
					suspension = feed(id, process, input);
				else
				{
					for (String prompt : request.prompts())
					{
						ObjectNode turn = json.createObjectNode().put("type", "turn").put("prompt", prompt);
						input.write((json.writer().without(SerializationFeature.INDENT_OUTPUT).writeValueAsString(turn) +
							"\n").getBytes(StandardCharsets.UTF_8));
					}
					input.write("{\"type\":\"complete\"}\n".getBytes(StandardCharsets.UTF_8));
					input.flush();
				}
				int exit = process.waitFor();
				// The child ran while the requesting session could write the response folders
				ResponseFolder.requireNoLink(directory);
				String status = "failed";
				String reason = "Requested runner exited with status " + exit;
				if (exit == 0)
				{
					if (suspension.isPresent())
					{
						verifySuspension(slot, directory, suspension.getAsInt());
						Optional<RetainedTrialClaim> predecessor = request.retainedTrialClaim();
						if (predecessor.isPresent() &&
							suspension.getAsInt() == (long) predecessor.get().completedTurns() + 1)
							RetainedTrialSuccessor.record(json, slot.root(), predecessor.get(), startupGeneration);
						status = SUSPENDED;
					}
					else
						status = "completed";
					reason = "";
				}
				else if (exit == HarnessCapacityWaitExpiredException.EXIT_STATUS)
				{
					status = "capacity";
					reason = "capacity";
				}
				else if (exit == HarnessRunnerOptions.REFUSED_LAUNCH_STATUS)
				{
					status = "refused";
					reason = runnerDiagnostic(directory, reason);
				}
				else if (request.resume().isPresent() && SessionSlots.isRetained(slot))
				{
					// The runner ended before it recorded an end, so the harness did not continue the session
					status = UNRESUMABLE;
					reason = runnerDiagnostic(directory, "The harness could not continue the session " +
						request.resume().get());
				}
				else
					reason = runnerDiagnostic(directory, reason);
				finish(id, request, status, reason, directory);
			}
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
			publishFailure(id, request.harness(), "stopped", "Requested session interrupted", directory);
		}
		catch (IllegalArgumentException | SessionRefusedException e)
		{
			publishFailure(id, request.harness(), "refused", e.getMessage(), directory);
		}
		catch (IOException e)
		{
			// A slot that cannot be emptied fails only the request that waits for it: kept as the broker's failure, it
			// would end the request server's service of every later request and leave this requester without its reason
			publishFailure(id, request.harness(), "failed", e.getMessage(), directory);
		}
		finally
		{
			if (process != null && process.isAlive())
				HarnessProcessTermination.terminateImmediately(process);
			synchronized (this)
			{
				processes.remove(id);
				streams.remove(id);
				held.remove(id);
				slots.remove(id);
				// A runner that failed to start leaves the stops recorded for it with nothing to report
				starting.remove(id);
			}
			if (slot != null)
			{
				try
				{
					if (startupGeneration != null)
						cancelStartup(slot, startupGeneration);
					// A nested session that recorded its harness session and no end was interrupted, and may continue. Any other
					// nested session has ended, and its response is published, with its results copied out of the slot.
					if (SessionSlots.isRetained(slot))
						site.slots().retain(slot);
					else
						site.slots().release(slot);
				}
				catch (IOException _)
				{
					// The request has its answer, and the slot is free again. The next request to take the slot checks it
					// again and fails with this reason if it still holds; kept as the broker's failure, it would end the
					// broker's service of every later request.
				}
			}
		}
	}

	/**
	 * Tells the listeners of the stops that ran while a request's runner was starting that the runner has been stopped.
	 * A listener that fails does not prevent the others from being told: the failure is kept for {@link #close()},
	 * because the stop that the listener was recorded by has already returned.
	 *
	 * @param id        the identifier of the request whose runner has been stopped
	 * @param listeners the listeners of the stops that ran while the runner was starting
	 */
	private void tellStopped(String id, Set<StopListener> listeners)
	{
		for (StopListener listener : listeners)
		{
			try
			{
				listener.stopped(id);
			}
			catch (IOException e)
			{
				synchronized (this)
				{
					recordFailure(e);
				}
			}
		}
	}

	/**
	 * Cancels the permit if this broker still owns the pending startup.
	 *
	 * @param slot the reserved slot
	 * @param generation the specific permit this launch issued
	 */
	private void cancelStartup(SessionSlots.Slot slot, String generation)
	{
		boolean interrupted = Thread.interrupted();
		try (ExclusiveFileLock _ = SlotStartup.acquire(site.fileLocks(), slot.root()))
		{
			SlotStartup.cancel(slot.root(), generation);
		}
		catch (IOException _)
		{
			// Recovery still checks the durable slot manifest if cancellation could not take the lock.
		}
		finally
		{
			if (interrupted)
				Thread.currentThread().interrupt();
		}
	}

	/**
	 * Stops serving a request whose child is being stopped. A launch that resumes or discards the child's nested session
	 * waits for the child's slot until the child has ended, instead of being refused as if another launch held it. Call
	 * it while holding this instance's monitor.
	 *
	 * @param id the request identifier
	 */
	private void cancel(String id)
	{
		cancelled.add(id);
		SessionSlots.Slot slot = slots.get(id);
		if (slot != null)
			site.slots().markStopping(slot);
	}

	/**
	 * Writes each record of a streamed request to its child until the stream ends or the child stops.
	 *
	 * @param id      the request identifier
	 * @param process the child
	 * @param input   the child's standard input
	 * @return the count in the suspension record, if one was sent to the child
	 * @throws IOException          if a record cannot be written
	 * @throws InterruptedException if the thread is interrupted while it waits for a record
	 */
	private OptionalInt feed(String id, Process process, OutputStream input) throws IOException, InterruptedException
	{
		BlockingQueue<Optional<String>> records;
		synchronized (this)
		{
			Streamed stream = streams.get(id);
			if (stream == null)
				return OptionalInt.empty();
			records = stream.records;
		}
		process.onExit().thenRun(() -> records.add(Optional.empty()));
		while (true)
		{
			Optional<String> record = records.take();
			if (record.isEmpty())
				return OptionalInt.empty();
			input.write((record.get() + "\n").getBytes(StandardCharsets.UTF_8));
			input.flush();
			if (StreamedRequest.endsStream(json, record.get()))
			{
				JsonNode message = json.readTree(record.get());
				if (message.path("type").asString().equals("suspend"))
					return OptionalInt.of(message.path("completed_turns").intValue());
				return OptionalInt.empty();
			}
		}
	}

	/**
	 * Checks that the runner's private transcript acknowledges the exact suspension and that the slot is still
	 * retained.
	 *
	 * @param slot the slot the broker reserved for the runner
	 * @param directory the broker's private response directory
	 * @param expected the completed turn count sent to the runner
	 * @throws IOException if the runner did not publish the matching terminal record or retain the session
	 */
	private void verifySuspension(SessionSlots.Slot slot, Path directory, int expected) throws IOException
	{
		Path transcript = directory.resolve("transcript.jsonl");
		String notRetained = "Requested runner did not retain its suspended session";
		if (!SessionSlots.isRetained(slot) || !Files.isRegularFile(transcript))
			throw new IOException(notRetained);
		// A link at the transcript's path would have the broker read another file as the runner's acknowledgement. The
		// check above follows links, so only an opening that follows none refuses one
		InputStream content;
		try
		{
			content = Files.newInputStream(transcript, LinkOption.NOFOLLOW_LINKS);
		}
		catch (IOException e)
		{
			throw new IOException(notRetained, e);
		}
		String last;
		try (content;
			BufferedReader lines = new BufferedReader(new InputStreamReader(content, StandardCharsets.UTF_8.newDecoder())))
		{
			last = lines.readLine();
			for (String line = lines.readLine(); line != null; line = lines.readLine())
				last = line;
		}
		if (last == null)
			throw new IOException("Requested runner did not acknowledge the requested suspension");
		try
		{
			JsonNode record = json.readTree(last);
			JsonNode turns = record.path("completed_turns");
			if (record.path("type").asString("").equals(SUSPENDED) && turns.isInt() && turns.intValue() == expected)
				return;
		}
		catch (JacksonException e)
		{
			throw new IOException("Requested runner wrote a malformed suspension acknowledgement", e);
		}
		throw new IOException("Requested runner did not acknowledge the requested suspension");
	}

	/**
	 * Reads the requested runner's diagnostic from the broker's private response directory.
	 *
	 * @param directory the private response directory, which holds the runner's diagnostics
	 * @param fallback  the reason to give if the diagnostic is unavailable
	 * @return the runner's reason or the fallback
	 */
	static String runnerDiagnostic(Path directory, String fallback)
	{
		Path file = directory.resolve(RequestedSessionStarter.ERROR_FILE);
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
			return fallback;

		try
		{
			String reason = BoundedInput.readUtf8(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS), file,
				MAXIMUM_RUNNER_DIAGNOSTIC_BYTES, "requested runner diagnostic").strip();
			if (!reason.isEmpty())
				return reason;
		}
		catch (IOException _)
		{
			// The runner left no readable reason
		}
		return fallback;
	}

	/**
	 * Publishes a child's result after copying transcripts from its retained nested session and moving the nested
	 * session itself, without its home, into the response directory's {@link #RESULTS_COPY}. A nested session that
	 * cannot be moved or copied in full makes a completed child fail, with the reason that names the file.
	 * <p>
	 * The stop of the slot's processes and the move or copy of the results, which take as long as the results are
	 * large, run outside this instance's monitor, so that other requests, scans and stops are not blocked while they
	 * run. A request that is stopped or cancelled meanwhile is answered by whoever stopped it, as stopped and without
	 * results, and this method then publishes nothing.
	 *
	 * @param id the request id
	 * @param request the verified launch request
	 * @param status the terminal classification
	 * @param reason the diagnostic
	 * @param directory the private response directory
	 * @throws IOException          if evidence cannot be read or copied
	 * @throws InterruptedException if the thread is interrupted while it waits for the slot's processes to end
	 */
	private void finish(String id, LaunchRequest request, String status, String reason, Path directory)
		throws IOException, InterruptedException
	{
		boolean succeeded = status.equals("completed") || status.equals(SUSPENDED);
		String sessionId = "";
		SessionSlots.Slot slot;
		synchronized (this)
		{
			// The child has ended, so the end of its request's sender no longer stops it
			streams.remove(id);
			held.remove(id);
			if (stopped || cancelled.contains(id))
				return;
			Optional<Path> session = copyChildEvidence(id, directory);
			if (succeeded && !Files.isRegularFile(directory.resolve("receipt.json")))
				throw new IOException("Requested runner completed without a retained-evidence receipt");
			if (session.isPresent())
				sessionId = NestedSessionManager.harnessSessionId(session.get()).orElse("");
			// A nested session whose session could not continue stays retained, so it has no copy. Before the harness
			// reports the session's identifier, nothing names a copy.
			if (sessionId.isEmpty() || status.equals(UNRESUMABLE))
			{
				respond(id, request.harness(), status, reason, sessionId, directory);
				return;
			}
			slot = slots.get(id);
			handingOn.add(id);
		}
		HandedOn handedOn;
		try
		{
			handedOn = handOn(request, succeeded, slot, directory);
			// The requesting session can replace a response folder while the results move or copy to it, which leaves
			// them incomplete or behind a link
			ResponseFolder.requireNoLink(directory);
		}
		finally
		{
			synchronized (this)
			{
				handingOn.remove(id);
			}
		}
		synchronized (this)
		{
			if (stopped || cancelled.contains(id))
				return;
			String outcome = status;
			List<String> diagnostics = new ArrayList<>();
			if (!reason.isEmpty())
				diagnostics.add(reason);
			diagnostics.addAll(handedOn.diagnostics());
			if (handedOn.incomplete().isPresent() && succeeded)
				outcome = "failed";
			respond(id, request.harness(), outcome, String.join("\n", diagnostics), sessionId, directory,
				handedOn.copyTime());
		}
	}

	/**
	 * Hands a requested session's results on from its slot to its response, without holding this instance's monitor:
	 * the requester cannot read the requested nested sessions, whose homes hold their logins, so it reads the results
	 * that the broker takes out of the slot.
	 * <p>
	 * The results move only once every process of the session has ended and the slot does not keep its session. A slot
	 * whose session can continue keeps the session, and a process of the session that is still alive could change the
	 * results after they were handed on, so the results of such a slot are copied.
	 *
	 * @param request   the verified launch request
	 * @param succeeded indicates whether the child completed or suspended
	 * @param slot      the child's slot, which holds its nested session
	 * @param directory the private response directory
	 * @return what was handed on
	 * @throws SessionRefusedException if a link lies in place of the responses folder, of the response directory, of a
	 *                                 folder of the child's nested session or of the folders that lead to it, or if the
	 *                                 results folder already exists
	 * @throws IOException             if the slot holds no folder of the child's nested session, the links of the result
	 *                                 project cannot be recorded, the results cannot be read, or the receipt does not
	 *                                 match the results
	 * @throws InterruptedException    if the thread is interrupted while it waits for the slot's processes to end
	 */
	private HandedOn handOn(LaunchRequest request, boolean succeeded, SessionSlots.Slot slot, Path directory)
		throws IOException, InterruptedException
	{
		Path results = directory.resolve(RESULTS_COPY);
		// The requester waits for these results. A copy of a session that requested thousands of sessions takes
		// minutes, so the copy's progress follows the session's last record in the transcript that the requester
		// relays
		Path transcript = directory.resolve("transcript.jsonl");
		CopyProgress progress = new CopyProgress(json, CopyProgress.SERVER, site.clock(), line ->
			appendRecord(transcript, line));
		Optional<String> incomplete;
		boolean movable = !SessionSlots.isRetained(slot) && site.slots().stopProcesses(slot);
		// CAT would hand on another session's folder, or write into one, if the requester planted a link while the
		// processes stopped, so both are checked after they stop
		Path child = slot.sessionFolder(request.harness()).require();
		Optional<Path> links = Optional.empty();
		if (succeeded)
			links = findResultProjectLinks(request, child);
		ResponseFolder.createFolder(results);
		synchronized (this)
		{
			madeResults.add(directory.getFileName().toString());
		}
		// The links stay in the slot when the results move, and a resumed session's launch, which names their directory,
		// moves with the results, so the links are recorded before the results leave the slot
		if (links.isPresent())
			ResultProjectLinks.capture(child, results, links.get());
		if (movable)
			incomplete = ResultsCopy.move(child, results, site.mover(), progress).incomplete();
		else
			incomplete = ResultsCopy.copy(child, results, progress).incomplete();
		Optional<CopyProgress.Summary> copyTime = progress.finish();
		List<String> diagnostics = new ArrayList<>();
		if (progress.failure().isPresent())
		{
			diagnostics.add("The progress of the results copy could not be written to " + transcript + ": " +
				progress.failure().get().getMessage());
		}
		if (incomplete.isPresent())
			diagnostics.add(incomplete.get());
		else if (succeeded)
			NestedSessionReceipt.read(json, directory.resolve("receipt.json"), results.resolve("project"));
		return new HandedOn(incomplete, copyTime, diagnostics);
	}

	/**
	 * What the hand-on of a requested session's results left to report.
	 *
	 * @param incomplete  why the results in the response are incomplete, or empty if they are complete
	 * @param copyTime    the summary of the copy that reported its progress, or empty if none did
	 * @param diagnostics the reasons that the response states, in order
	 */
	private record HandedOn(Optional<String> incomplete, Optional<CopyProgress.Summary> copyTime,
		List<String> diagnostics)
	{
	}

	/**
	 * Finds the project directory whose symbolic links a request returns: the one that the request names, or, for a
	 * resumed session, the one that the session's launch names.
	 *
	 * @param request the verified launch request
	 * @param child   the requested session's nested session in its slot
	 * @return the directory's name in the session's project, or empty if the session returns no links
	 * @throws IOException if the launch of a resumed session cannot be read
	 */
	private Optional<Path> findResultProjectLinks(LaunchRequest request, Path child) throws IOException
	{
		if (request.resume().isPresent())
			return NestedSessionLaunch.resultProjectLinks(json, child);
		return request.resultProjectLinks();
	}

	/**
	 * Appends a record to a transcript on a line of its own, even if the transcript's last line has no line terminator.
	 * The requesting session can write the folder that holds the transcript, so a link in place of the transcript is not
	 * followed.
	 *
	 * @param transcript the transcript, which need not exist
	 * @param record     the record, without its line terminator
	 * @throws IOException if the transcript cannot be read or written, or a link lies in place of it
	 */
	private static void appendRecord(Path transcript, String record) throws IOException
	{
		String line = record + "\n";
		try (FileChannel file = FileChannel.open(transcript, StandardOpenOption.CREATE, StandardOpenOption.READ,
			StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS))
		{
			long size = file.size();
			if (size > 0)
			{
				ByteBuffer last = ByteBuffer.allocate(1);
				file.read(last, size - 1);
				if (last.get(0) != '\n')
					line = "\n" + line;
			}
			ByteBuffer bytes = ByteBuffer.wrap(line.getBytes(StandardCharsets.UTF_8));
			long position = size;
			while (bytes.hasRemaining())
				position += file.write(bytes, position);
		}
	}

	/**
	 * Answers a request that stopped before its child's results were handed on, with the transcripts of the child's
	 * nested session and the identifier of its slot's session, if the slot holds that session. When a link lies in place
	 * of a folder of that session, the response holds neither, and its reason names the link.
	 *
	 * @param id        the request identifier
	 * @param status    the status of the response
	 * @param reason    why the request stopped
	 * @param directory the private response directory
	 * @throws IOException if the transcripts cannot be copied or the response cannot be written
	 */
	private void respondStopped(String id, String status, String reason, Path directory) throws IOException
	{
		String slotId = "";
		String diagnostic = reason;
		try
		{
			slotId = copyChildEvidence(id, directory).map(folder -> folder.getFileName().toString()).orElse("");
		}
		catch (SessionRefusedException e)
		{
			diagnostic += "\n" + e.getMessage();
		}
		respond(id, harnesses.get(id), status, diagnostic, slotId, directory);
	}

	/**
	 * Copies native transcripts from the folder of a request's nested session in its slot, including when no success
	 * receipt was written. Call it while holding this instance's monitor.
	 *
	 * @param id        the request id
	 * @param directory the private response directory
	 * @return the folder of the nested session, or empty if the request holds no slot, or capacity or startup prevented
	 *         the creation of the folder
	 * @throws SessionRefusedException if a link lies in place of the responses folder, of the response directory, of a
	 *                                 folder of the nested session or of the folders that lead to it, or if something
	 *                                 already lies where a folder of the transcripts' copy belongs
	 * @throws IOException             if retained evidence cannot be inspected or copied
	 */
	private Optional<Path> copyChildEvidence(String id, Path directory) throws IOException
	{
		SessionSlots.Slot slot = slots.get(id);
		if (slot == null)
			return Optional.empty();
		ResponseFolder.requireNoLink(directory);
		Optional<Path> session = slot.sessionFolder(harnesses.get(id)).find();
		if (session.isEmpty())
			return session;

		Path transcripts = session.get().resolve("artifacts/session-transcripts");
		if (Files.isDirectory(transcripts) && !madeTranscripts.contains(id))
		{
			Path copies = directory.resolve(SESSION_TRANSCRIPTS);
			ResponseFolder.createFolder(copies);
			madeTranscripts.add(id);
			copyTranscripts(transcripts, copies);
		}
		return session;
	}

	/**
	 * Copies the transcripts of a requested session. The requesting session can write the slot that holds them, so a link
	 * or special file among them is refused. It can also write the folder that receives the copy, so the copy makes each
	 * folder itself and replaces no file that already lies there.
	 *
	 * @param source      the child's retained transcripts
	 * @param destination the response's transcript copies, an existing folder
	 * @throws SessionRefusedException if something already lies where a folder of the copy belongs
	 * @throws IOException             if copying fails or the child tree contains a link or special file
	 */
	private static void copyTranscripts(Path source, Path destination) throws IOException
	{
		try (Stream<Path> paths = Files.walk(source))
		{
			for (Path path : (Iterable<Path>) paths::iterator)
			{
				Path target = destination.resolve(source.relativize(path));
				if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
				{
					// The walk visits the source folder first, whose copy the caller made
					if (!path.equals(source))
						ResponseFolder.createFolder(target);
				}
				else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
					Files.copy(path, target, LinkOption.NOFOLLOW_LINKS);
				else
					throw new IOException("Child transcript is a link or special file: " + path);
			}
		}
	}

	/**
	 * Records a child failure, retaining publication failures for the bridge to report on close.
	 *
	 * @param id the request id
	 * @param harness the requested harness
	 * @param status the terminal classification
	 * @param reason the diagnostic
	 * @param directory the private response directory
	 */
	private void publishFailure(String id, String harness, String status, String reason, Path directory)
	{
		synchronized (this)
		{
			streams.remove(id);
			held.remove(id);
			if (stopped || cancelled.contains(id))
				return;
			try
			{
				// A request that is still starting here failed because its runner did not start, so it has none
				starting.remove(id);
				respond(id, harness, status, reason, "", directory);
			}
			catch (IOException e)
			{
				recordFailure(e);
			}
		}
	}

	/**
	 * Atomically publishes a terminal response that contains paths rather than evidence content, and the authentication
	 * that the child's harness used, as the child's receipt records it, which names no secret.
	 *
	 * @param id the request id
	 * @param harness the requested harness, empty for an unparsed request
	 * @param status the terminal classification
	 * @param reason the diagnostic
	 * @param sessionId the identifier that the harness gave the child's session, empty if unavailable
	 * @param directory the private response directory
	 * @throws IOException if publication fails
	 */
	private void respond(String id, String harness, String status, String reason, String sessionId, Path directory)
		throws IOException
	{
		respond(id, harness, status, reason, sessionId, directory, Optional.empty());
	}

	/**
	 * Publishes a terminal response as {@link #respond(String, String, String, String, String, Path)} does, with the
	 * summary of a results copy that reported its progress.
	 *
	 * @param id        the request id
	 * @param harness   the requested harness, empty for an unparsed request
	 * @param status    the terminal classification
	 * @param reason    the diagnostic
	 * @param sessionId the identifier that the harness gave the child's session, empty if unavailable
	 * @param directory the private response directory
	 * @param copyTime  the summary of the results copy, or empty if the copy reported no progress or none was made
	 * @throws IOException if publication fails
	 */
	private void respond(String id, String harness, String status, String reason, String sessionId, Path directory,
		Optional<CopyProgress.Summary> copyTime) throws IOException
	{
		try
		{
			publish(id, harness, status, reason, sessionId, directory, copyTime);
		}
		catch (IOException e)
		{
			noteUnanswered(id, e);
			throw e;
		}
	}

	/**
	 * Writes a terminal response without noting a failure to write it.
	 * <p>
	 * A link in place of the responses folder or of the response directory is replaced with a folder and named in the
	 * response's reason. The response then reports {@code refused} instead of {@code status} if {@code status} reports
	 * success or the request's runner cannot have started.
	 *
	 * @param id        the request id
	 * @param harness   the requested harness, empty for an unparsed request
	 * @param status    the terminal classification
	 * @param reason    the diagnostic
	 * @param sessionId the identifier that the harness gave the child's session, empty if unavailable
	 * @param directory the private response directory
	 * @throws IOException if publication fails
	 */
	private void publish(String id, String harness, String status, String reason, String sessionId, Path directory)
		throws IOException
	{
		publish(id, harness, status, reason, sessionId, directory, Optional.empty());
	}

	/**
	 * Writes a terminal response as {@link #publish(String, String, String, String, String, Path)} does, with the summary
	 * of a results copy that reported its progress.
	 *
	 * @param id        the request id
	 * @param harness   the requested harness, empty for an unparsed request
	 * @param status    the terminal classification
	 * @param reason    the diagnostic
	 * @param sessionId the identifier that the harness gave the child's session, empty if unavailable
	 * @param directory the private response directory
	 * @param copyTime  the summary of the results copy, or empty if the copy reported no progress or none was made
	 * @throws IOException if publication fails
	 */
	private void publish(String id, String harness, String status, String reason, String sessionId, Path directory,
		Optional<CopyProgress.Summary> copyTime) throws IOException
	{
		Optional<Path> link = ResponseFolder.replaceLinks(directory);
		boolean isTakenByEndedBroker;
		boolean runnerMayHaveStarted;
		boolean isHandingOn;
		boolean hasMadeResults;
		boolean hasMadeTranscripts;
		synchronized (this)
		{
			isTakenByEndedBroker = takenByEndedBroker.contains(id);
			// An ended broker may have started the runner of a request that it took
			runnerMayHaveStarted = isTakenByEndedBroker || starting.containsKey(id) || startedRequests.contains(id);
			isHandingOn = handingOn.contains(id);
			hasMadeResults = madeResults.contains(id);
			hasMadeTranscripts = madeTranscripts.contains(id);
		}
		String outcome = status;
		String diagnostic = reason;
		if (link.isPresent())
		{
			String refusal = ResponseFolder.refusal(link.get());
			if (reason.isEmpty())
				diagnostic = refusal;
			else if (!reason.contains(refusal))
				diagnostic = reason + "\n" + refusal;
			// The results went with the folder that the link replaced, so the response cannot report success. A request
			// whose runner cannot have started is refused, whichever step of the server answers it
			boolean reportsSuccess = status.equals("completed") || status.equals(SUSPENDED);
			if (reportsSuccess || !runnerMayHaveStarted)
				outcome = "refused";
		}
		ObjectNode response = json.createObjectNode().put("format_version", 1).put("id", id).put("harness", harness).
			put("status", outcome).put("reason", diagnostic).put(SESSION_ID, sessionId);
		for (String name : List.of("transcript.jsonl", "receipt.json"))
			if (Files.isRegularFile(directory.resolve(name), LinkOption.NOFOLLOW_LINKS))
				response.put(name.substring(0, name.indexOf('.')), directory.resolve(name).toString());
		Optional<ObjectNode> authentication = authentication(directory.resolve("receipt.json"));
		authentication.ifPresent(evidence -> response.set(AuthenticationEvidence.FIELD, evidence));
		boolean hasTranscripts = Files.isDirectory(directory.resolve(SESSION_TRANSCRIPTS), LinkOption.NOFOLLOW_LINKS);
		boolean hasResults = Files.isDirectory(directory.resolve(RESULTS_COPY), LinkOption.NOFOLLOW_LINKS);
		boolean hasTurnCopy = holdsEntries(directory.resolve(TURN_COPY));
		if (isTakenByEndedBroker && (hasTranscripts || hasResults || hasTurnCopy))
		{
			response.put("reason", diagnostic + "\nPartial results remain in " + directory).
				put(PARTIAL_RESULTS_FIELD, true);
		}
		if (!isTakenByEndedBroker && hasMadeTranscripts && hasTranscripts)
			response.put("session_transcripts", directory.resolve(SESSION_TRANSCRIPTS).toString());
		if (!isTakenByEndedBroker && !isHandingOn && hasMadeResults && hasResults)
			response.put(RESULTS_COPY_FIELD, directory.resolve(RESULTS_COPY).toString());
		copyTime.ifPresent(summary -> response.set(RESULTS_COPY_PROGRESS_FIELD, summary.toJson(json)));
		SessionRequestCli.write(json, directory.resolve("response.json"), response);
	}

	/**
	 * Indicates whether a path is a folder, not a link, that holds at least one file or folder.
	 *
	 * @param folder the path
	 * @return {@code true} if it is such a folder
	 * @throws IOException if the folder cannot be listed
	 */
	private static boolean holdsEntries(Path folder) throws IOException
	{
		if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS))
			return false;
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder))
		{
			return entries.iterator().hasNext();
		}
	}

	/**
	 * Returns the authentication that a child's receipt records.
	 *
	 * @param receipt the child's receipt
	 * @return the receipt's authentication record, or empty if the child wrote no receipt or the receipt records none
	 *   that can be read
	 */
	private Optional<ObjectNode> authentication(Path receipt)
	{
		if (!Files.isRegularFile(receipt, LinkOption.NOFOLLOW_LINKS))
			return Optional.empty();
		try
		{
			JsonNode recorded = json.readTree(BoundedInput.readUtf8(receipt, MAXIMUM_RECEIPT_BYTES, "receipt")).
				path(AuthenticationEvidence.FIELD);
			if (recorded.isMissingNode())
				return Optional.empty();
			return Optional.of(AuthenticationEvidence.fromJson(recorded).toJson(json));
		}
		catch (IOException | JacksonException _)
		{
			// The response's receipt path still leads the requester to whatever the child wrote
			return Optional.empty();
		}
	}

	/**
	 * Answers {@code ended} each request whose response directory holds no response, once the nested session that made
	 * the requests resumes its harness session: those requests were interrupted with the nested session, and the sessions
	 * that they started keep their retained slots for the resumed session to resume. An answer names neither a results
	 * copy nor session transcripts as results, since they may be half made; for a request whose response directory holds
	 * one of them or a turn copy, it sets {@link #PARTIAL_RESULTS_FIELD} and names that directory in the reason. Call it
	 * before {@link #start(HeartbeatTicker)}.
	 *
	 * @throws IOException if the responses cannot be listed or a response cannot be published
	 */
	public void endUnanswered() throws IOException
	{
		for (Path directory : responseDirectories())
			failTakenByEndedBroker(directory, ENDED);
	}

	/**
	 * Answers as failed each request that an ended request server of the session took and did not answer, saying that
	 * the server ended and to launch again, and removes each archive that it took and did not remove, which a scan would
	 * take again once the requester removes the response directory. An answer names neither a results copy nor session
	 * transcripts as results, since they may be half made; for a request whose response directory holds one of them or a
	 * turn copy, it sets {@link #PARTIAL_RESULTS_FIELD} and names that directory in the reason. Call it before the first
	 * {@link #scan()}, while no other broker serves the session's requests.
	 *
	 * @throws IOException if the responses cannot be listed, an archive cannot be removed or a response cannot be
	 *                     published
	 */
	void endRequestsOfEndedServer() throws IOException
	{
		for (Path directory : responseDirectories())
		{
			// Removed before the response is published, which lets the requester remove the response directory
			site.taken(site.requests().resolve(directory.getFileName() + RequestArchive.EXTENSION));
			failTakenByEndedBroker(directory, SessionRequestForwarder.SERVER_ENDED + " Launch again.");
		}
	}

	/**
	 * Answers as failed a request that an ended broker of the session took, unless its response directory holds a
	 * response.
	 *
	 * @param directory the request's response directory
	 * @param reason    why the request failed
	 * @throws IOException if the response cannot be published
	 */
	private void failTakenByEndedBroker(Path directory, String reason) throws IOException
	{
		synchronized (this)
		{
			takenByEndedBroker.add(directory.getFileName().toString());
		}
		failIfUnanswered(directory, reason);
	}

	/**
	 * Returns the response directories of the requests that were taken. A link in place of the responses folder, or of
	 * the response area that holds it, is not followed, so it leads to none.
	 *
	 * @return the directories, in the order of their names
	 * @throws IOException if the responses cannot be listed
	 */
	private List<Path> responseDirectories() throws IOException
	{
		Path responses = site.responses();
		boolean isLinked = ResponseFolder.findLinkedResponses(responses).isPresent();
		if (isLinked || !Files.isDirectory(responses, LinkOption.NOFOLLOW_LINKS))
			return List.of();
		try (Stream<Path> entries = Files.list(responses))
		{
			return entries.filter(entry -> Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)).sorted().toList();
		}
	}

	/**
	 * Answers a taken request as failed, unless its response directory holds a response.
	 *
	 * @param directory the request's response directory
	 * @param reason    why the request failed
	 * @throws IOException if the response cannot be published
	 */
	private void failIfUnanswered(Path directory, String reason) throws IOException
	{
		if (Files.exists(directory.resolve("response.json"), LinkOption.NOFOLLOW_LINKS))
			return;
		String id = directory.getFileName().toString();
		if (isSessionRequest(id))
			respond(id, "", "failed", reason, "", directory);
		else
			WorktreeResponse.failed(reason).write(json, id, directory);
	}

	/**
	 * Stops admitting requested sessions: a launch that arrives from now until {@link #resumeAdmissions()} is answered as
	 * stopped. A launch that was admitted earlier is not affected; {@link #stopChildren(long, StopListener)} stops it.
	 * <p>
	 * This method does not wait for this instance's monitor, which discovery and the stop of children hold while they
	 * work, so that a slow stop of sessions cannot delay it. It waits only for the decision to admit a launch that is
	 * under way, which does not wait for anything.
	 *
	 * @return the number of the round of admissions that it stopped, which names the launches that
	 *         {@link #stopChildren(long, StopListener)} stops
	 */
	public long stopAdmissions()
	{
		synchronized (admissionGate)
		{
			admissionsStopped = true;
			return admissionRound;
		}
	}

	/**
	 * Admits requested sessions again after {@link #stopAdmissions()}, in a new round of admissions. A later stop of the
	 * earlier round leaves the sessions that this round admits.
	 */
	public void resumeAdmissions()
	{
		synchronized (admissionGate)
		{
			++admissionRound;
			admissionsStopped = false;
		}
	}

	/**
	 * Sets what the broker does when it admits a launch, which it does while holding its admission gate so that
	 * {@link #stopAdmissions()} never returns before a launch that it does not stop has been told of. The listener must
	 * not wait.
	 *
	 * @param listener what to do once for each admission
	 * @throws NullPointerException if {@code listener} is null
	 */
	public void onAdmission(Runnable listener)
	{
		requireThat(listener, "listener").isNotNull();
		synchronized (admissionGate)
		{
			admissionListener = listener;
		}
	}

	/**
	 * Admits a launch unless admissions are stopped.
	 *
	 * @param id the request identifier
	 * @return {@code true} if the launch is admitted
	 */
	private boolean admit(String id)
	{
		synchronized (admissionGate)
		{
			if (admissionsStopped)
				return false;
			admittedRounds.put(id, admissionRound);
			admissionListener.run();
			return true;
		}
	}

	/**
	 * Stops children and pending requests on a turn interruption. Later turns may submit new requests against the
	 * nested session's remaining count. The children's runners are stopped at the same time, each on its own thread, so
	 * that a runner that is slow to stop does not delay the others.
	 * <p>
	 * The stop never waits for a runner to start. A runner that is still starting is reported when its start returns:
	 * the launch that starts it stops it then, and tells the listener from its own thread, after this method has
	 * returned. If the start fails, no runner exists, so the listener is not told of that request, as for a request that
	 * never started a runner. A failure of the listener for a runner that was still starting is kept for
	 * {@link #close()}.
	 *
	 * @param listener told once of each runner that was still running when it was stopped, from the thread that stopped
	 *                 it, or from the thread that started it if the runner was still starting
	 * @throws NullPointerException if {@code listener} is null
	 * @throws IOException          if termination or response publication fails
	 */
	public void stopChildren(StopListener listener) throws IOException
	{
		requireThat(listener, "listener").isNotNull();
		synchronized (this)
		{
			stopRequests(Long.MAX_VALUE, listener);
			boolean wasStopped = stopped;
			stopped = true;
			try
			{
				scan();
			}
			finally
			{
				stopped = wasStopped;
			}
		}
	}

	/**
	 * Stops the children and the pending requests that the given round of admissions or an earlier one admitted, and
	 * leaves those that a later round admitted. A stop that runs late, after admissions resumed, therefore does not
	 * stop the sessions that the next turn requested. Unlike {@link #stopChildren(StopListener)}, it does not refuse the
	 * requests that it discovers: {@link #stopAdmissions()} refuses them for as long as the round lasts.
	 * <p>
	 * The stop never waits for a runner to start. A runner of those rounds that is still starting is reported when its
	 * start returns: the launch that starts it stops it then, and tells the listener from its own thread, after this
	 * method has returned. If the start fails, no runner exists, so the listener is not told of that request, as for a
	 * request that never started a runner. A failure of the listener for a runner that was still starting is kept for
	 * {@link #close()}.
	 *
	 * @param round    the round that {@link #stopAdmissions()} returned
	 * @param listener told once of each runner that was still running when it was stopped, from the thread that stopped
	 *                 it, or from the thread that started it if the runner was still starting
	 * @throws NullPointerException if {@code listener} is null
	 * @throws IOException          if termination or response publication fails
	 * @see #stopChildren(StopListener)
	 */
	public void stopChildren(long round, StopListener listener) throws IOException
	{
		requireThat(listener, "listener").isNotNull();
		synchronized (this)
		{
			stopRequests(round, listener);
			scan();
		}
	}

	/**
	 * Stops the runners and answers the pending requests that a round of admissions or an earlier one admitted. Call it
	 * while holding this instance's monitor.
	 *
	 * @param round    the last round whose launches it stops
	 * @param listener told of each runner that was still running when it was stopped
	 * @throws IOException if termination or response publication fails
	 */
	private void stopRequests(long round, StopListener listener) throws IOException
	{
		stopRunners(round, listener);
		for (String id : harnesses.keySet())
		{
			if (admittedRounds.getOrDefault(id, 0L) > round)
				continue;
			Path directory = site.responses().resolve(id);
			if (awaitsAnswer(directory))
			{
				cancel(id);
				respondStopped(id, "stopped", "The requesting turn stopped", directory);
			}
		}
	}

	/**
	 * Stops the runners that a round of admissions or an earlier one admitted at the same time, each on its own thread,
	 * and waits until all have ended. It never waits for a runner to start. A runner of those rounds that is still
	 * starting is not among the processes: it records the listener with the request, and the launch that is starting the
	 * runner stops it as soon as the start returns and tells the listener then, once, from the thread of the launch. If
	 * the start fails, no runner exists, so the listener is not told, as it is not for a request that never started a
	 * runner. A failure of the listener in that case is kept for {@link #close()}. Call it while holding this instance's
	 * monitor.
	 *
	 * @param round    the last round whose launches it stops
	 * @param listener told of each runner that was still running when it was stopped
	 * @throws IOException if a runner cannot be stopped, or the listener fails for a runner that it stops
	 */
	@SuppressWarnings("PMD.CloseResource")
	private void stopRunners(long round, StopListener listener) throws IOException
	{
		// A runner that is starting is not yet among the processes. The launch stops it when the start returns, and
		// tells the listeners recorded here, so that the bridge still records the stop of the session. Waiting for the
		// start here would stall the caller for as long as the start lasts.
		for (Map.Entry<String, Set<StopListener>> entry : starting.entrySet())
		{
			if (admittedRounds.getOrDefault(entry.getKey(), 0L) <= round)
				entry.getValue().add(listener);
		}
		try (ExecutorService stoppers = Executors.newThreadPerTaskExecutor(
			Thread.ofPlatform().name("stop-runner-", 0).factory()))
		{
			List<Future<Void>> stops = new ArrayList<>();
			for (Map.Entry<String, Process> entry : processes.entrySet())
			{
				String id = entry.getKey();
				if (admittedRounds.getOrDefault(id, 0L) > round)
					continue;
				Process runner = entry.getValue();
				stops.add(stoppers.submit(() ->
				{
					boolean running = runner.isAlive();
					HarnessProcessTermination.stopRunner(runner);
					if (running)
						listener.stopped(id);
					return null;
				}));
			}
			IOException failed = null;
			for (Future<Void> stop : stops)
			{
				IOException failure;
				try
				{
					stop.get();
					continue;
				}
				catch (ExecutionException e)
				{
					if (e.getCause() instanceof IOException cause)
						failure = cause;
					else
						failure = new IOException(e.getCause().getMessage(), e.getCause());
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
					failure = new IOException("Interrupted while waiting for the runners to stop", e);
				}
				if (failed == null)
					failed = failure;
				else
					failed.addSuppressed(failure);
			}
			if (failed != null)
				throw failed;
		}
	}

	/**
	 * Hears of each requested session that {@link #stopChildren(StopListener)} or
	 * {@link #stopChildren(long, StopListener)} stops.
	 */
	@FunctionalInterface
	public interface StopListener
	{
		/**
		 * Called once a requested session's runner has been stopped.
		 *
		 * @param requestId the identifier of the request that started the session
		 * @throws IOException if the stop cannot be recorded
		 */
		void stopped(String requestId) throws IOException;
	}

	@Override
	public void close() throws IOException
	{
		synchronized (this)
		{
			if (stopped)
				return;
			stopped = true;
			try
			{
				if (monitor != null)
					monitor.close();
			}
			catch (IOException e)
			{
				recordFailure(e);
			}
			for (String id : processes.keySet())
			{
				try
				{
					HarnessProcessTermination.stopRunner(processes.get(id));
				}
				catch (IOException e)
				{
					recordFailure(e);
				}
			}
			for (String id : harnesses.keySet())
			{
				Path directory = site.responses().resolve(id);
				try
				{
					if (awaitsAnswer(directory))
						respondStopped(id, site.closedStatus(), site.closedReason(), directory);
				}
				catch (IOException e)
				{
					recordFailure(e);
				}
			}
			try
			{
				scan();
			}
			catch (IOException e)
			{
				recordFailure(e);
			}
			children.shutdownNow();
			worktrees.shutdown();
		}
		children.close();
		// A worktree request that has started nested sessions to its end, so that Git never stops halfway through an
		// operation
		worktrees.close();
		synchronized (this)
		{
			if (failure != null)
				throw failure;
		}
	}

	/**
	 * Indicates whether a request still waits for its answer. Its requester removes the request's response directory
	 * once it has read the answer, and a requester that has gone needs no answer. A request whose response directory,
	 * or whose responses folder, is a link still waits: what the link leads to is not an answer to it.
	 *
	 * @param directory the request's response directory
	 * @return {@code true} if a link lies in place of the directory or of the responses folder, or if the directory
	 *   exists and holds no answer
	 * @throws IOException if the attributes of either folder cannot be read
	 */
	private static boolean awaitsAnswer(Path directory) throws IOException
	{
		boolean linked = ResponseFolder.findLink(directory).isPresent();
		return linked || (Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) &&
			!Files.exists(directory.resolve("response.json"), LinkOption.NOFOLLOW_LINKS));
	}

	/**
	 * Keeps a failure to answer a request for {@link #close()} and notes that the request still needs an answer.
	 *
	 * @param id        the request ID
	 * @param exception the failure
	 */
	private void recordUnanswered(String id, IOException exception)
	{
		synchronized (this)
		{
			recordFailure(exception);
			noteUnanswered(id, exception);
		}
	}

	/**
	 * Notes that a request's answer could not be written, so that a later discovery answers it as failed with the
	 * cause. The first cause is kept.
	 *
	 * @param id        the request ID
	 * @param exception the failure to write the answer
	 */
	private void noteUnanswered(String id, IOException exception)
	{
		synchronized (this)
		{
			unanswered.putIfAbsent(id, "The request server could not write its answer: " + exception.getMessage());
		}
	}

	/**
	 * Answers as failed each request whose answer could not be written and whose launch, if it had one, has ended, so
	 * that its requester stops waiting. The request is not taken again, so no second child starts. An answer that cannot
	 * be written is tried at the next discovery.
	 */
	private void answerUnanswered()
	{
		if (stopped)
			return;
		for (Iterator<Map.Entry<String, String>> entries = unanswered.entrySet().iterator(); entries.hasNext();)
		{
			Map.Entry<String, String> entry = entries.next();
			String id = entry.getKey();
			Path directory = site.responses().resolve(id);
			try
			{
				if (!awaitsAnswer(directory))
				{
					entries.remove();
					continue;
				}
				if (activeLaunches.containsKey(id) || processes.containsKey(id) || streams.containsKey(id) ||
					held.containsKey(id))
				{
					continue;
				}
				if (isSessionRequest(id))
					publish(id, harnesses.getOrDefault(id, ""), "failed", entry.getValue(), "", directory);
				else
					WorktreeResponse.failed(entry.getValue()).write(json, id, directory);
				entries.remove();
			}
			catch (IOException _)
			{
				// The cause may pass: the next discovery tries again, and close() reports the first failure
			}
		}
	}

	/**
	 * Keeps the first failure of discovery that a tick met for {@link #close()}. A failure that persists would
	 * otherwise add one suppressed exception per tick.
	 *
	 * @param exception the failure of discovery
	 */
	private void recordTickFailure(IOException exception)
	{
		if (failure == null)
			recordFailure(exception);
	}

	/**
	 * Retains cleanup failures while allowing every remaining child to be stopped.
	 *
	 * @param exception the failure to report after cleanup
	 */
	private void recordFailure(IOException exception)
	{
		if (failure == null || failure == exception)
			failure = exception;
		else
			failure.addSuppressed(exception);
	}

	/**
	 * The records of a streamed request that the broker took and its child has not received yet.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe; the broker takes records while holding its own lock.
	 */
	private final class Streamed
	{
		/**
		 * The records in order; an empty element means that no record follows.
		 */
		private final BlockingQueue<Optional<String>> records = new LinkedBlockingQueue<>();
		/**
		 * The request's private response directory.
		 */
		private final Path directory;
		/**
		 * The number of the next record to take.
		 */
		private int next = 1;
		/**
		 * Indicates whether the broker took the terminal record.
		 */
		private boolean complete;

		/**
		 * Creates the records of a request.
		 *
		 * @param directory the request's private response directory
		 */
		Streamed(Path directory)
		{
			this.directory = directory;
		}

		/**
		 * Takes each record that the sender has published since the last call, in order.
		 *
		 * @param id       the request identifier
		 * @param requests the nested session's requests directory
		 * @throws SessionRefusedException if the responses folder or the response directory is a link, into which no
		 *                                 record is taken
		 * @throws IOException             if a record is invalid or cannot be read
		 */
		void take(String id, Path requests) throws IOException
		{
			while (!complete)
			{
				ResponseFolder.requireNoLink(directory);
				Optional<String> record = StreamedRequest.take(json, requests, id, next, directory, site.limits());
				if (record.isEmpty())
					return;
				next += 1;
				complete = StreamedRequest.endsStream(json, record.get());
				records.add(record);
			}
		}
	}

	/**
	 * Where a broker's requests arrive, and what the children that it starts for them receive.
	 * <p>
	 * <b>Thread Safety:</b> Implementations must be thread-safe.
	 */
	interface Site
	{
		/**
		 * Returns the directory into which requesters write their requests.
		 *
		 * @return the directory
		 */
		Path requests();

		/**
		 * Returns the directory that holds one response directory per request.
		 *
		 * @return the directory
		 */
		Path responses();

		/**
		 * Finds what of the read denials of the requesting session's launch a requested session would open by reading a
		 * path with everything below it.
		 *
		 * @param path the real path that a request names, as the target of a link of its project or as a plugin
		 * @return a denial that covers the path or lies inside it, or empty if the launch denies nothing there
		 * @throws IOException if a symbolic link in a path cannot be read
		 */
		Optional<Path> launchDenial(Path path) throws IOException;

		/**
		 * Returns the paths that the {@code --deny-read} of the requesting session's launch names. The paths that only
		 * CAT's options name are not among them, as {@link CatDenials} describes.
		 *
		 * @return the paths
		 */
		List<Path> namedLaunchDenials();

		/**
		 * Returns the bounds that each request's archive must stay within.
		 *
		 * @return the bounds
		 */
		RequestLimits limits();

		/**
		 * Reads the manifest of an extracted request.
		 *
		 * @param json    the manifest mapper
		 * @param inputs  the private directory that holds the extracted request
		 * @param omitted the test of the entries that the extraction left out
		 * @return the request
		 * @throws IOException              if the manifest is malformed or chooses a field that the site refuses
		 * @throws IllegalArgumentException if the request names no model or no effort
		 */
		LaunchRequest read(JsonMapper json, Path inputs, Predicate<Path> omitted) throws IOException;

		/**
		 * Returns why the site refuses the next request that does not resume a session.
		 *
		 * @param accepted how many requests the site's requester has accepted
		 * @return the reason, or empty if the site accepts the request
		 */
		Optional<String> refusal(int accepted);

		/**
		 * Returns how many requests the site's requester accepted before the broker started, which the broker
		 * continues to count from.
		 *
		 * @return the number of requests
		 * @throws IOException if the count cannot be read
		 */
		int acceptedBefore() throws IOException;

		/**
		 * Records how many requests the site's requester has accepted, once when the broker starts and again after
		 * each acceptance.
		 *
		 * @param json     writes the record
		 * @param accepted how many requests the site's requester has accepted
		 * @throws IOException if the record cannot be written
		 */
		void accepted(JsonMapper json, int accepted) throws IOException;

		/**
		 * Returns the slots in which the site's requested sessions run, one session at a time in each.
		 *
		 * @return the slots
		 */
		SessionSlots slots();

		/**
		 * Returns the process-wide file lock coordinator used by the site's slots.
		 *
		 * @return the shared coordinator
		 */
		FileLocks fileLocks();

		/**
		 * Prepares a launch with the site's policy and runner, on the request's own thread before the child starts.
		 *
		 * @param request       the request
		 * @param resultsFolder the request's results folder
		 * @return the prepared launch
		 * @throws SessionRefusedException if the site refuses the request; the message says why
		 * @throws IOException             if the options cannot be determined
		 */
		RequestedRunner.Start prepare(LaunchRequest request, Path resultsFolder) throws IOException;

		/**
		 * Prepares a launch as {@link #prepare(LaunchRequest, Path)} does, given the outcome of the sandbox probe that
		 * the requesting command ran. By default the site ignores the probe, as a nested session's runner does, which
		 * set its session's sandbox itself.
		 *
		 * @param request       the request
		 * @param probe         the outcome of the requesting command's sandbox probe, or empty if the site takes none
		 * @param resultsFolder the request's results folder
		 * @return the prepared launch
		 * @throws SessionRefusedException if the site refuses the request; the message says why
		 * @throws IOException             if the options cannot be determined
		 */
		default RequestedRunner.Start prepare(LaunchRequest request, Optional<CommandProbe> probe, Path resultsFolder)
			throws IOException
		{
			return prepare(request, resultsFolder);
		}

		/**
		 * Takes the sandbox probe of the command that sent a request, which shows whether a sandbox confines that
		 * command, and deletes the probe's file. The broker calls this once for each request that it reads, and with
		 * an empty value for a request that it refuses before reading its probe. By default the site reads no probe.
		 *
		 * @param id    the request's name, which names its probe file
		 * @param value the probe value that the request carries, or empty if it carries none or one of another form
		 * @return the outcome, or empty if the site reads no probe; a site that reads probes counts a request without
		 *         a value as one whose command could not create its file
		 */
		default Optional<CommandProbe> probe(String id, Optional<String> value)
		{
			return Optional.empty();
		}

		/**
		 * Returns the status of the requests that remain unanswered when the broker closes.
		 *
		 * @return the status
		 */
		String closedStatus();

		/**
		 * Returns the reason of the requests that remain unanswered when the broker closes.
		 *
		 * @return the reason
		 */
		String closedReason();

		/**
		 * Returns why a request that resumes a harness session is refused when none of the site's retained nested sessions
		 * records the session.
		 *
		 * @param sessionId the harness session
		 * @return the reason
		 * @throws IOException if the places where another requester's nested sessions are retained cannot be read
		 */
		String unknownSession(String sessionId) throws IOException;

		/**
		 * Carries out a worktree request, on the broker's worktree thread.
		 *
		 * @param request the request
		 * @return the response
		 */
		WorktreeResponse worktree(WorktreeRequest request);

		/**
		 * Carries out a worktree request, as {@link #worktree(WorktreeRequest)} does, given the outcome of the sandbox
		 * probe that the requesting command ran. By default the site ignores the probe.
		 *
		 * @param request the request
		 * @param probe   the outcome of the requesting command's sandbox probe, or empty if the site takes none
		 * @return the response
		 */
		default WorktreeResponse worktree(WorktreeRequest request, Optional<CommandProbe> probe)
		{
			return worktree(request);
		}

		/**
		 * Reads the policy that bounds the commands of the session that the site serves, which those commands cannot read
		 * from inside the session's sandbox.
		 *
		 * @return the readings of the policy, which the requester intersects
		 * @throws SessionRefusedException if the policy cannot be read safely, or the site states none; the message says
		 *                                 why
		 * @throws IOException             if the policy cannot be read
		 */
		default List<ParentPolicy> ownerPolicies() throws IOException
		{
			throw new SessionRefusedException("This site states no policy for its session's commands");
		}

		/**
		 * Reads the policy that bounds the commands of the session that the site serves, as {@link #ownerPolicies()}
		 * does, given the outcome of the sandbox probe that the requesting command ran. By default the site ignores
		 * the probe.
		 *
		 * @param probe the outcome of the requesting command's sandbox probe, or empty if the site takes none
		 * @return the readings of the policy, which the requester intersects
		 * @throws SessionRefusedException if the policy cannot be read safely, or the site states none; the message says
		 *                                 why
		 * @throws IOException             if the policy cannot be read
		 */
		default List<ParentPolicy> ownerPolicies(Optional<CommandProbe> probe) throws IOException
		{
			return ownerPolicies();
		}

		/**
		 * Returns why the session that the site serves cannot run what needs a sandbox, such as a prompt optimizer's
		 * trials: its commands run without one.
		 *
		 * @return the reason, which names the cause and the fix, or empty if the session's commands run in a sandbox
		 * @throws SessionRefusedException if the session's policy cannot be read safely, or the site states none; the
		 *                                 message says why
		 * @throws IOException             if the policy cannot be read
		 */
		default Optional<String> sandboxRefusal() throws IOException
		{
			for (ParentPolicy policy : ownerPolicies())
			{
				if (policy.sandboxed())
					return Optional.empty();
			}
			return Optional.of(NESTED_SANDBOX_ABSENCE);
		}

		/**
		 * Returns why the session that the site serves cannot run what needs a sandbox, as {@link #sandboxRefusal()}
		 * does, given the outcome of the sandbox probe that the requesting command ran. By default the site ignores
		 * the probe.
		 *
		 * @param probe the outcome of the requesting command's sandbox probe, or empty if the site takes none
		 * @return the reason, which names the cause and the fix, or empty if the session's commands run in a sandbox
		 * @throws SessionRefusedException if the session's policy cannot be read safely, or the site states none; the
		 *                                 message says why
		 * @throws IOException             if the policy cannot be read
		 */
		default Optional<String> sandboxRefusal(Optional<CommandProbe> probe) throws IOException
		{
			return sandboxRefusal();
		}

		/**
		 * Returns what the sandbox of the session that the site serves lets its commands do with each folder on
		 * {@code PATH}, as the harness reads the session outside its sandbox and settles each uncertain folder with a
		 * write test. Only the request server of the session that the user runs reports it.
		 *
		 * @return the report
		 * @throws SessionRefusedException if the site does not report its session's sandbox; the message says why
		 * @throws IOException             if the report cannot be made
		 */
		default String sandboxStatus() throws IOException
		{
			throw new SessionRefusedException(NESTED_SANDBOX_STATUS);
		}

		/**
		 * Returns what the sandbox of the session that the site serves lets its commands do with each folder on
		 * {@code PATH}, as {@link #sandboxStatus()} does, given the outcome of the sandbox probe that the requesting
		 * command ran. By default the site ignores the probe.
		 *
		 * @param probe the outcome of the requesting command's sandbox probe, or empty if the site takes none
		 * @return the report
		 * @throws SessionRefusedException if the site does not report its session's sandbox; the message says why
		 * @throws IOException             if the report cannot be made
		 */
		default String sandboxStatus(Optional<CommandProbe> probe) throws IOException
		{
			return sandboxStatus();
		}

		/**
		 * Returns the site's authenticated Codex comparison service, if it has one.
		 *
		 * @return the service, or empty when execution is unsupported
		 */
		default Optional<HookComparisonService> hookComparison()
		{
			return Optional.empty();
		}

		/**
		 * Returns the clock that times the copies of the site's requested sessions' results.
		 *
		 * @return the clock; by default the system's
		 */
		default InstantSource clock()
		{
			return InstantSource.system();
		}

		/**
		 * Returns the mover that renames the files and directories of the site's requested sessions' results into their
		 * responses.
		 *
		 * @return the mover; by default the file system's atomic rename
		 */
		default ResultsCopy.Mover mover()
		{
			return ResultsCopy.Mover.rename();
		}

		/**
		 * Releases a request's archive once the broker has copied it, or answered the request without reading it.
		 *
		 * @param file the request archive
		 * @throws IOException if the archive cannot be released
		 */
		void taken(Path file) throws IOException;
	}

	/**
	 * Runs one request using the broker's authenticated native installation and owner policy.
	 */
	@FunctionalInterface
	public interface HookComparisonService
	{
		/**
		 * Performs the comparison and returns observations only.
		 *
		 * @param request the captured workspace copies and plugins
		 * @param probe the outcome of the sandbox probe that the requesting command ran, or empty if the site takes none
		 * @param scratch the broker-owned response directory
		 * @return the native comparison result
		 * @throws IOException if the comparison cannot run under the owner's policy
		 * @throws InterruptedException if the broker interrupts the comparison
		 */
		HookComparisonResult compare(HookComparisonRequest request, Optional<CommandProbe> probe, Path scratch)
			throws IOException, InterruptedException;
	}

	/**
	 * The site of a nested session whose runner serves the requests of the nested session's commands.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param nestedSession the requesting nested session
	 * @param manager       records the nested session's lifecycle in its manifest
	 * @param options       the requesting runner's options
	 * @param catPlugin     the directory of the CAT plugin that the nested session's commands run, which the nested
	 *                      session's requested sessions may read, or {@code null} if the nested session has none
	 * @param ownerPolicy   the policy that the nested session's sandbox applies to its commands, or {@code null} if the
	 *                      runner states none
	 * @param environment   the environment that the requested sessions' runners have, whose {@code PATH} names
	 *                      bubblewrap
	 * @param limits        the bounds that each request's archive must stay within
	 * @param slots         the slots, each a results folder, that the nested session's requested sessions take
	 * @param starter       resolves and starts child runners
	 * @param mover         renames the files and directories of a requested session's results into its response
	 */
	private record NestedSessionSite(NestedSession nestedSession, NestedSessionManager manager,
		HarnessRunnerOptions options, Path catPlugin, ParentPolicy ownerPolicy, Map<String, String> environment,
		RequestLimits limits, SessionSlots slots, RequestedSessionStarter starter, ResultsCopy.Mover mover)
		implements Site
	{
		/**
		 * Carries out the nested session's worktree requests.
		 */
		private static final WorktreeService WORKTREES = new WorktreeService(new GitWorktreeRegistrar());

		/**
		 * Creates the site of a nested session.
		 *
		 * @param nestedSession the requesting nested session
		 * @param manager       records the nested session's lifecycle in its manifest
		 * @param options       the requesting runner's options
		 * @param catPlugin     the directory of the CAT plugin that the nested session's commands run, which the nested
		 *                      session's requested sessions may read, or {@code null} if the nested session has none
		 * @param ownerPolicy   the policy that the nested session's sandbox applies to its commands, or {@code null} if
		 *                      the runner states none
		 * @param environment   the environment that the requested sessions' runners have, whose {@code PATH} names
		 *                      bubblewrap
		 * @param limits        the bounds that each request's archive must stay within
		 * @param slots         the slots, each a results folder, that the nested session's requested sessions take
		 * @param starter       resolves and starts child runners
		 * @param mover         renames the files and directories of a requested session's results into its response
		 * @throws NullPointerException if any of the arguments other than {@code catPlugin} and {@code ownerPolicy} are
		 *                              null
		 */
		private NestedSessionSite
		{
			requireThat(nestedSession, "nestedSession").isNotNull();
			requireThat(manager, "manager").isNotNull();
			requireThat(options, "options").isNotNull();
			requireThat(environment, "environment").isNotNull();
			requireThat(limits, "limits").isNotNull();
			requireThat(slots, "slots").isNotNull();
			requireThat(starter, "starter").isNotNull();
			requireThat(mover, "mover").isNotNull();
		}

		@Override
		public Path requests()
		{
			return SessionRequestAccess.requestsDirectory(nestedSession);
		}

		@Override
		public Path responses()
		{
			return SessionRequestAccess.responsesDirectory(nestedSession);
		}

		/**
		 * {@inheritDoc}
		 * <p>
		 * The launch denies reading what its {@code --deny-read} names and its results folder. A file of the nested
		 * session's folder outside its control folder, of its CAT plugin or of its read-only evidence stays open where only
		 * a folder that CAT hides for its own purposes holds it.
		 */
		@Override
		public Optional<Path> launchDenial(Path path) throws IOException
		{
			Path sessionFolder = nestedSession.directory().toAbsolutePath().normalize();
			LaunchDenials denials = LaunchDenials.of(options.deniedReads(), options.catDenials(),
				ParentPolicy.UNSANDBOXED, sessionFolder);
			Optional<Path> named = denials.findOverlapping(path);
			if (named.isPresent())
				return named;

			Path control = sessionFolder.resolve(NestedSessionManager.CONTROL_DIRECTORY);
			List<Path> open = new ArrayList<>(denials.uncovered(options.readOnlyEvidence()));
			if (catPlugin != null)
				open.add(catPlugin);
			boolean isSessionFile = path.startsWith(sessionFolder) && !path.startsWith(control) &&
				!control.startsWith(path);
			if (isSessionFile || RealPaths.isInsideAny(path, RealPaths.resolveAll(open)))
				return Optional.empty();

			List<Path> hiddenByCat = new ArrayList<>(options.catDenials().paths());
			hiddenByCat.addAll(NestedSessionManager.findSessionRoots(options.resultsFolder()));
			return RealPaths.resolveAll(hiddenByCat).stream().
				filter(folder -> path.startsWith(folder) || folder.startsWith(path)).
				findFirst();
		}

		@Override
		public List<Path> namedLaunchDenials()
		{
			List<Path> named = new ArrayList<>(options.deniedReads());
			named.removeAll(options.catDenials().paths());
			return List.copyOf(named);
		}

		@Override
		public LaunchRequest read(JsonMapper json, Path inputs, Predicate<Path> omitted) throws IOException
		{
			return RequestArchive.readLaunch(json, inputs, omitted);
		}

		@Override
		public Optional<String> refusal(int accepted)
		{
			if (options.sessionRequests() == 0)
				return Optional.of(noRequestsReason());
			if (accepted >= options.sessionRequests())
				return Optional.of(SessionRequestAccess.limitReason(options.sessionRequests()));
			return Optional.empty();
		}

		/**
		 * Returns why the nested session may request no session.
		 *
		 * @return the reason for which the request server withheld the requests, or
		 *         {@link SessionRequestAccess#NO_REQUESTS_REASON} if it withheld none
		 */
		private String noRequestsReason()
		{
			return Objects.requireNonNullElse(options.withheldRequestsReason(),
				SessionRequestAccess.NO_REQUESTS_REASON);
		}

		/**
		 * Returns how many requests the nested session accepted before the broker started, as its manifest records them, so
		 * that a nested session that a runner resumes keeps the count of its earlier runners.
		 *
		 * @return the number of requests
		 * @throws IOException if the nested session's manifest cannot be read
		 */
		@Override
		public int acceptedBefore() throws IOException
		{
			return manager.requestsUsed(nestedSession);
		}

		/**
		 * Records in the nested session's manifest how many requests the nested session has accepted, then atomically
		 * states, in the nested session's {@link SessionRequestAccess#LIMITS_FILE}, how many sessions the nested session
		 * allows, how many it has accepted, how many levels below its requested sessions may request sessions in turn,
		 * the build of the runner's artifact, when the artifact states one, and why the request server withheld the
		 * requests, when it did.
		 *
		 * @param json     writes the file
		 * @param accepted how many requests the nested session has accepted
		 * @throws IOException if the manifest or the file cannot be written
		 */
		@Override
		public void accepted(JsonMapper json, int accepted) throws IOException
		{
			manager.recordRequestsUsed(nestedSession, accepted);
			// The file of limits lies in the responses folder, which lies where the nested session can put a link
			ResponseFolder.replaceLinkedResponses(responses());
			ObjectNode limits = json.createObjectNode().put("format_version", 1).
				put("requests_allowed", options.sessionRequests()).put("requests_used", accepted).
				put("depth_remaining", options.requestDepth());
			if (options.withheldRequestsReason() != null)
			{
				limits.put(SessionRequestAccess.WITHHELD_REQUESTS_REASON_FIELD,
					options.withheldRequestsReason());
			}
			// The runner validated its artifact against its own build, so the artifact's version is the runner's
			Path version = options.artifact().resolve(PluginDirectory.VERSION);
			if (Files.isRegularFile(version))
			{
				limits.put(SessionRequestAccess.RUNNER_VERSION_FIELD,
					HarnessArtifact.version(options.artifact()).toString());
			}
			SessionRequestCli.write(json, responses().resolve(SessionRequestAccess.LIMITS_FILE), limits);
		}

		@Override
		public InstantSource clock()
		{
			return manager.clock();
		}

		@Override
		public SessionSlots slots()
		{
			return slots;
		}

		@Override
		public FileLocks fileLocks()
		{
			return manager.fileLocks();
		}

		/**
		 * Retains the parent's denied reads and capacity ceiling, denies the child the parent's results folder except
		 * for the CAT plugin that the parent's commands run, as {@link #resultsAccess(Path, Path, String, Platform, Map)}
		 * does, and, while the parent's request depth leaves a level below the child, lets the child request as many
		 * sessions as the parent, one level less deep; otherwise it may request none. A resume adds the parent's current
		 * denials to those fixed at the child's start. A login or key file that CAT denies the parent, and that no
		 * {@code --deny-read} names, reaches the child as such a file rather than as a path of {@code --deny-read}, as
		 * {@value RunnerArguments#CAT_LOGIN_DENY_READ_OPTION} describes. The child, of either harness, takes its credential
		 * from the source home of the parent's own launch, never from the nested session's isolated home, as passed on from
		 * the parent runner rather than chosen by the requesting session.
		 *
		 * @param request       the request
		 * @param resultsFolder the request's results folder
		 * @return the prepared launch
		 * @throws IOException if a directory of the parent's results folder cannot be listed
		 */
		@Override
		public RequestedRunner.Start prepare(LaunchRequest request, Path resultsFolder) throws IOException
		{
			if (request.optimizerSession())
			{
				Optional<String> refusal = sandboxRefusal();
				if (refusal.isPresent())
					throw new SessionRefusedException(refusal.get());
			}
			List<String> arguments = new ArrayList<>(List.of("--capacity-wait", "600", "--max-concurrency",
				String.valueOf(options.maximumConcurrency())));
			String denialOption = "--deny-read";
			if (request.resume().isPresent())
				denialOption = RunnerArguments.INHERITED_DENY_READ_OPTION;
			for (Path denied : options.deniedReads())
			{
				String option = denialOption;
				if (options.catDenials().folders().contains(denied))
					option = RunnerArguments.CAT_FOLDER_DENY_READ_OPTION;
				else if (options.catDenials().paths().contains(denied))
					option = RunnerArguments.CAT_DENY_READ_OPTION;
				else if (options.catDenials().loginFiles().contains(denied) ||
					options.catDenials().requesterLoginFiles().contains(denied))
				{
					option = RunnerArguments.CAT_LOGIN_DENY_READ_OPTION;
				}
				arguments.addAll(List.of(option, denied.toString()));
			}
			ResultsAccess results = resultsAccess(options.resultsFolder(), catPlugin, request.harness(),
				Platform.current(), environment);
			for (Path denied : results.deniedReads())
			{
				// A link that the listing holds is not a folder of CAT's, so its denial makes no exception
				String option = RunnerArguments.CAT_FOLDER_DENY_READ_OPTION;
				if (Files.isSymbolicLink(denied))
					option = RunnerArguments.CAT_DENY_READ_OPTION;
				arguments.addAll(List.of(option, denied.toString()));
			}
			// A resumed session keeps the evidence that its start fixed, which its runner refuses to be given again
			if (request.resume().isEmpty())
			{
				for (Path evidence : results.readOnlyEvidence())
					arguments.addAll(List.of("--read-only-evidence", evidence.toString()));
			}
			if (options.requestDepth() > 0)
			{
				arguments.addAll(List.of("--session-requests", String.valueOf(options.sessionRequests())));
				int childDepth = options.requestDepth() - 1;
				if (childDepth > 0)
					arguments.addAll(List.of("--request-depth", String.valueOf(childDepth)));
			}
			arguments.addAll(options.authentication().inheritedArguments());
			// A requester whose runner states no policy for its commands counts as one with a sandbox
			boolean requesterSandboxed = ownerPolicy == null || ownerPolicy.sandboxed();
			if (requesterSandboxed)
			{
				arguments.addAll(List.of(RunnerArguments.SANDBOXED_REQUESTER_PROJECT_OPTION,
					nestedSession.directory().resolve("project").toString()));
			}
			return (base, directory) ->
			{
				List<String> child = new ArrayList<>(base);
				child.addAll(arguments);
				return starter.start(request.harness(), child, directory);
			};
		}

		/**
		 * Carries out a worktree request in the nested session's project, which the nested session's one session can write
		 * entirely, so the campaign is found by its identifier among the {@code optimizer} directories of the project's CAT
		 * session directories. The nested session's own sandbox keeps the session from writing the repository's
		 * configuration and hooks.
		 *
		 * @param request the request
		 * @return the response
		 */
		@Override
		public WorktreeResponse worktree(WorktreeRequest request)
		{
			if (options.sessionRequests() == 0)
				return WorktreeResponse.refused(noRequestsReason());
			Path project = nestedSession.directory().resolve("project");
			List<Path> campaigns = new ArrayList<>();
			Path sessions = project.resolve(SessionDirectory.ROOT);
			if (Files.isDirectory(sessions, LinkOption.NOFOLLOW_LINKS))
			{
				try (DirectoryStream<Path> entries = Files.newDirectoryStream(sessions))
				{
					for (Path session : entries)
					{
						Path campaign = session.resolve(SessionDirectory.CAMPAIGNS).resolve(request.campaign());
						if (Files.isDirectory(campaign, LinkOption.NOFOLLOW_LINKS))
							campaigns.add(campaign);
					}
				}
				catch (IOException e)
				{
					return WorktreeResponse.failed(String.valueOf(e.getMessage()));
				}
			}
			if (campaigns.isEmpty())
				return WorktreeResponse.refused(WorktreeService.foreignCampaign(request.campaign()));
			if (campaigns.size() > 1)
			{
				return WorktreeResponse.refused("Campaign " + request.campaign() + " lies in more than one CAT " +
					"session directory of the nested session's project, so CAT cannot tell which campaign the request names.");
			}
			return WORKTREES.serve(request, project, campaigns.getFirst().getParent(), Optional.empty());
		}

		/**
		 * States the policy that the nested session's runner applied to the nested session's sandbox, which the
		 * nested session's commands cannot read from inside it. The runner fixes the policy when it starts the session,
		 * so the one reading is both the initial and the current one.
		 *
		 * @return the policy
		 * @throws SessionRefusedException if the runner states no policy
		 */
		@Override
		public List<ParentPolicy> ownerPolicies() throws SessionRefusedException
		{
			if (ownerPolicy == null)
				throw new SessionRefusedException("The nested session's runner states no policy for its commands");
			return List.of(ownerPolicy);
		}

		@Override
		public String closedStatus()
		{
			return "stopped";
		}

		@Override
		public String closedReason()
		{
			return "The requesting nested session stopped";
		}

		@Override
		public String unknownSession(String sessionId)
		{
			return "No interrupted nested session that this nested session requested records the session " + sessionId +
				", so no launch of this nested session can resume it";
		}

		@Override
		public void taken(Path file)
		{
			// The request stays in the nested session, which the nested session's runner removes with it
		}
	}
}
