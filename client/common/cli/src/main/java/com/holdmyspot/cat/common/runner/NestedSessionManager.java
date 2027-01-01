package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.FileVisitResult.SKIP_SUBTREE;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.COPY_ATTRIBUTES;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.TRUNCATE_EXISTING;
import static java.nio.file.StandardOpenOption.WRITE;
import static java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE;
import static java.nio.file.attribute.PosixFilePermission.OWNER_READ;
import static java.nio.file.attribute.PosixFilePermission.OWNER_WRITE;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.ExclusiveFileLock;
import com.holdmyspot.cat.common.PluginInfo;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installation.NestedSessionFolders;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.runner.policy.FileCopies;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.secrets.NestedSessionManagerAccess;
import com.holdmyspot.cat.common.secrets.NestedSessionManagerSecrets;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Creates, records, and deletes the isolated directories used by harness executions.
 */
public final class NestedSessionManager
{
	static
	{
		NestedSessionManagerSecrets.setNestedSessionManagerAccess(new NestedSessionManagerAccess()
		{
			@Override
			public int maximumManifestBytes()
			{
				return MAXIMUM_MANIFEST_BYTES;
			}

			@Override
			public NestedSessionManager newNestedSessionManager(FileLocks fileLocks, Path root, Clock clock,
				FileReplacer replacer, HarnessProcessLiveness processLiveness)
			{
				return new NestedSessionManager(fileLocks, root, clock, replacer, processLiveness);
			}
		});
	}

	/**
	 * Default retention period for terminal diagnostic nested sessions.
	 */
	public static final Duration DEFAULT_RETENTION = Duration.ofDays(7);
	static final int MAXIMUM_MANIFEST_BYTES = 1_048_576;
	static final String ARTIFACTS_DIRECTORY = "artifacts";
	/**
	 * The folder of a nested session that holds its project.
	 */
	private static final String PROJECT_DIRECTORY = "project";
	/**
	 * The folder of a nested session that holds the copy of its project that its file changes are compared with.
	 */
	private static final String INITIAL_PROJECT_DIRECTORY = "initial-project";
	/**
	 * The folder of a nested session that holds the files that its manager replaces while a harness runs. It exists
	 * before any file does, so that a sandbox that denies the entries beside the harness's own folders, which can name
	 * only the entries that exist when it starts, covers those files too.
	 */
	static final String CONTROL_DIRECTORY = "control";
	static final String MANIFEST_FILE = "session.json";
	static final String TURN_CHECKPOINT_FILE = "turn-checkpoint.json";
	/**
	 * The file in a nested session's control directory that records the folder that the session was created in, so that a
	 * launch that denies reading resumes the session nowhere else. It holds the folder's real path relative to the real
	 * path of the results folder, with {@code /} between its names, such as {@code claude/s-1}, so that moving the whole
	 * results folder keeps the record true. It holds the folder's real path only if that lies on another drive than the
	 * results folder.
	 */
	private static final String CREATED_FOLDER_FILE = "created-folder";
	/**
	 * The file of a nested session's control folder that names the files that {@link #recordHiddenFiles} received, as a
	 * JSON object with a {@code format_version} of {@code 1} and the array {@code paths}. Each path is relative to the
	 * nested session's folder, with {@code /} between names.
	 */
	private static final String HIDDEN_FILES_FILE = "hidden-files.json";
	/**
	 * The file of a nested session's control folder that names the files whose copies the session's start removed from
	 * its project, as {@link #recordRemovedAtStart} receives them, in the form of {@link #HIDDEN_FILES_FILE}, with each
	 * path relative to the session's project. A resume does not count what a commit or an index of the project's
	 * repository holds at such a place as a denied file.
	 */
	private static final String REMOVED_AT_START_FILE = "removed-at-start.json";
	/**
	 * The file of a nested session's control folder that records what every launch of the session so far denied it
	 * reading, as a {@link DeniedReadRecord} in JSON form. {@link #recordDeniedAtStart} creates it and
	 * {@link #narrowRecordedDenials} narrows it at each later launch. {@link #requireDeniedNotInRepository} searches a
	 * session project's repository only for what a resume denies beyond this record.
	 */
	private static final String DENIED_READS_FILE = "denied-reads.json";
	/**
	 * The file of a nested session's control folder that names the denied paths that the copy of its project left out,
	 * as a JSON object with a {@code format_version} of {@code 1} and the array {@code paths}. Each path is relative to
	 * the project's source folder, with {@code /} between names. A resume does not count what the session holds at such a
	 * place as a copy of the source.
	 */
	private static final String LEFT_OUT_PROJECT_FILE = "left-out-project-paths.json";
	/**
	 * The file that names the denied paths that the copy of the workspace left out, in the form of
	 * {@link #LEFT_OUT_PROJECT_FILE}, with each path relative to the workspace's source folder.
	 */
	private static final String LEFT_OUT_WORKSPACE_FILE = "left-out-workspace-paths.json";
	/**
	 * The empty file of a nested session's control folder that records that the copies of its project and workspace left
	 * out the Git data of their source folders, as {@link #copyProject(Path, NestedSession, CopyDenials)} describes. A
	 * resume of a session that has no such file, and that names a path as unreadable, is refused if the copies hold Git
	 * data.
	 */
	private static final String FILTERED_GIT_DATA_FILE = "filtered-git-data";
	static final String TURN_CHECKPOINT_READY = "ready";
	private static final String TURN_CHECKPOINT_IN_PROGRESS = "turn_in_progress";
	static final String TURN_REPLY_FILE_PREFIX = "turn-";
	static final String TURN_REPLY_FILE_SUFFIX = ".reply.json";
	/**
	 * The folders of a project, relative to its root, in which sessions keep their state. A copy of the project for a
	 * nested session leaves them out, and with each its whole content, so that the nested session does not receive the
	 * state of the sessions that run in its parent. Every other file of the harness folders, such as their
	 * configuration, is copied.
	 */
	private static final List<Path> SESSION_STATE_FOLDERS = List.of(Path.of(SessionDirectory.ROOT),
		Path.of(".claude", "sessions"), Path.of(".codex", "sessions"));
	/**
	 * The name of a session folder, which is a generated slot ID.
	 */
	private static final Pattern SLOT_ID = Pattern.compile("[a-z0-9]+-[a-z0-9]+");
	/**
	 * The syntax of the identifier that a harness gives a session: Claude Code's session ID and Codex's thread ID.
	 */
	public static final Pattern HARNESS_SESSION_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
	private static final Pattern MANIFEST = Pattern.compile("""
		\\A\\{
		  "schema_version": (?<schemaVersion>[3-6]),
		  "cat_version": "(?<catVersion>[^\"]+)",
		  "harness": "(?<harness>[a-z0-9]+)",
		  "id": "(?<id>[A-Za-z0-9][A-Za-z0-9._:-]{0,127})",
		  "state": "(?<state>running|completed|failed)",
		  "phase": "(?<phase>initializing|idle|working|completed|failed)",
		  "owner_pid": "?(?<ownerPid>[1-9][0-9]*)"?,
		  "owner_started_at": (?<ownerStart>null|"(?<ownerStartValue>[^\"]+)"),\
		(?:\\n  "harness_process_state": "(?<harnessProcessState>absent|starting|recorded)",)?
		  "harness_pid": (?<harnessPid>null|[1-9][0-9]*),
		  "harness_started_at": (?<harnessStart>null|"(?<harnessStartValue>[^\"]+)"),
		  "created_at": "(?<createdAt>[^\"]+)",\
		(?:\\n  "harness_session_id": (?<harnessSessionId>null|\
		"(?<harnessSessionIdValue>[A-Za-z0-9][A-Za-z0-9._:-]{0,127})"),)?\
		(?:\\n  "requests_used": (?<requestsUsed>0|[1-9][0-9]*),)?
		  "artifact_path": "(?<artifactPath>[^"\\\\]*+(?:\\\\.[^"\\\\]*+)*+)",
		  "project_path": "(?<projectPath>[^"\\\\]*+(?:\\\\.[^"\\\\]*+)*+)",
		  "transport": "(?<transport>[^"\\\\]*+(?:\\\\.[^"\\\\]*+)*+)",
		  "harness_command": "(?<harnessCommand>[^"\\\\]*+(?:\\\\.[^"\\\\]*+)*+)",
		  "started_at": (?<startedAt>null|"(?<startedAtValue>[^\"]+)"),
		  "turn_number": (?<turnNumber>[0-9]+),
		  "exit_code": (?<exitCode>null|-?[0-9]+),
		  "finished_at": (?<finishedAt>null|"(?<finishedAtValue>[^\"]+)"),
		  "diagnostic": "[^"\\\\]*+(?:\\\\.[^"\\\\]*+)*+"\
		(?:,\\n  "authentication": (?<authentication>\\{[^\\n]*\\}))?
		}\\n\\z""");

	/**
	 * Opens the results folder of a runner command that is starting. It first deletes the root's stale nested sessions,
	 * as {@link #deleteStaleSessions(Duration) deleteStaleSessions(DEFAULT_RETENTION)} does, so that a nested session
	 * whose owner ended without recording a terminal result is marked failed. A nested session whose owner is alive stays
	 * running.
	 *
	 * @param fileLocks the process-owned lock coordinator
	 * @param root      the absolute owned-results folder
	 * @param clock     the clock used for generated identifiers
	 * @param replacer  replaces the nested sessions' manifests and output files
	 * @return a manager of the nested sessions in {@code root}
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code root} is relative
	 * @throws IOException              if session folders cannot be inspected or deleted
	 */
	public static NestedSessionManager openResultsFolder(FileLocks fileLocks, Path root, Clock clock,
		FileReplacer replacer) throws IOException
	{
		NestedSessionManager manager = new NestedSessionManager(fileLocks, root, clock, replacer);
		manager.deleteStaleSessions(DEFAULT_RETENTION);
		return manager;
	}

	/**
	 * Opens a broker-managed slot after validating the broker's per-spawn permit. The broker manages stale slot
	 * contents and may have reserved a running manifest for recovery. The stable sibling lock stays held until
	 * {@link #create(String)} or {@link #reopen(String, String)} publishes this runner's process identity. The manager
	 * refuses a link in place of the slot's harness folder. In a results folder that is opened without a permit, it
	 * follows a symbolic link in that place.
	 *
	 * @param fileLocks the process-wide lock coordinator
	 * @param root the slot's absolute results folder
	 * @param clock the clock used for generated identifiers
	 * @param replacer atomically replaces manifests and output files
	 * @param slotId the fixed nested-session identifier for this slot
	 * @param startupPermit the per-spawn generation supplied by the broker
	 * @return the manager whose first managed start claims the permit
	 * @throws IOException if the permit is stale or the exact broker process is not alive
	 */
	public static NestedSessionManager openResultsFolder(FileLocks fileLocks, Path root, Clock clock,
		FileReplacer replacer, String slotId, String startupPermit) throws IOException
	{
		if (startupPermit == null)
			return openResultsFolder(fileLocks, root, clock, replacer);
		if (!isSlotId(slotId))
			throw new IOException("A runner startup permit requires a valid slot identifier");
		if (!SlotStartup.isGeneration(startupPermit))
			throw new IOException("The runner startup permit is malformed");
		NestedSessionManager manager = new NestedSessionManager(fileLocks, root, clock, replacer);
		manager.startupLease = new StartupLease(SlotStartup.acquire(fileLocks, root), startupPermit, slotId);
		manager.startedWithPermit = true;
		try
		{
			SlotStartup.validatePending(root, startupPermit, manager.processLiveness);
			return manager;
		}
		catch (IOException | RuntimeException e)
		{
			manager.closeStartupLease(e);
			throw e;
		}
	}

	private final FileLocks fileLocks;
	private final Path root;
	private final Clock clock;
	private final FileReplacer replacer;
	private final HarnessProcessLiveness processLiveness;
	/**
	 * The identifier of every nested session that {@link #create(String)} makes, or {@code null} to generate one for each
	 * nested session.
	 */
	private final String fixedSlotId;
	/**
	 * The launch options that each created nested session records as fixed at its start, or {@code null} if the nested
	 * sessions record none.
	 */
	private final List<String> launchArguments;
	/**
	 * The folder that each folder that a session's project is copied from is itself a copy of, by that folder.
	 */
	private Map<Path, Path> folderOrigins = Map.of();
	/**
	 * The startup lock shared by this manager's fixed-slot copies until one publishes its runner identity.
	 */
	private StartupLease startupLease;
	/**
	 * {@code true} if a server or a broker started the runner with a startup permit, which stays so after the runner has
	 * claimed the permit.
	 */
	private boolean startedWithPermit;
	private NestedSession claimedStartup;
	/**
	 * {@code true} if {@link #copyProject(Path, NestedSession, Path)} leaves out the files that the project's Git ignore
	 * rules ignore.
	 */
	private volatile boolean skipGitignored;

	/**
	 * Holds the stable slot lock from permit validation until the runner identity is durable.
	 */
	private static final class StartupLease
	{
		private final ExclusiveFileLock lock;
		private final String generation;
		private final String slotId;
		private boolean closed;

		/**
		 * Holds the startup lock for the selected slot and generation.
		 *
		 * @param lock the held lock
		 * @param generation the expected startup generation
		 * @param slotId the fixed slot identifier
		 */
		private StartupLease(ExclusiveFileLock lock, String generation, String slotId)
		{
			this.lock = lock;
			this.generation = generation;
			this.slotId = slotId;
		}

		/**
		 * Returns the generation the runner can claim.
		 *
		 * @return the expected startup generation
		 */
		private String generation()
		{
			return generation;
		}

		/**
		 * Returns the slot the runner can open.
		 *
		 * @return the fixed slot identifier
		 */
		private String slotId()
		{
			return slotId;
		}

		/**
		 * Releases this lease once, including when multiple manager copies share it.
		 *
		 * @throws IOException if releasing the lock fails
		 */
		private void close() throws IOException
		{
			synchronized (this)
			{
				if (closed)
					return;
				closed = true;
				lock.close();
			}
		}
	}

	/**
	 * Creates a manager rooted at an absolute directory.
	 *
	 * @param fileLocks the process-owned lock coordinator
	 * @param root the absolute owned-results folder
	 * @param clock the clock used for generated identifiers
	 * @param replacer replaces the nested sessions' manifests and output files
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code root} is relative
	 */
	public NestedSessionManager(FileLocks fileLocks, Path root, Clock clock, FileReplacer replacer)
	{
		this(fileLocks, root, clock, replacer, new ProcessHandleLiveness());
	}

	/**
	 * Creates a manager with process liveness support.
	 *
	 * @param fileLocks the process-owned lock coordinator
	 * @param root the absolute owned-results folder
	 * @param clock the clock used for generated identifiers
	 * @param replacer replaces the nested sessions' manifests and output files
	 * @param processLiveness the exact-process liveness service for the nested sessions' owner and harness processes
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if {@code root} is relative
	 */
	NestedSessionManager(FileLocks fileLocks, Path root, Clock clock, FileReplacer replacer,
		HarnessProcessLiveness processLiveness)
	{
		this(fileLocks, root, clock, replacer, processLiveness, null, null);
	}

	/**
	 * Creates a manager whose nested sessions may all have one identifier.
	 *
	 * @param fileLocks the process-owned lock coordinator
	 * @param root the absolute owned-results folder
	 * @param clock the clock used for generated identifiers
	 * @param replacer replaces the nested sessions' manifests and output files
	 * @param processLiveness the exact-process liveness service for the nested sessions' owner and harness processes
	 * @param fixedSlotId the identifier of every nested session that the manager creates, or {@code null} to generate one
	 *                    for each
	 * @param launchArguments the launch options that each created nested session records as fixed at its start, or {@code
	 *   null} if the nested sessions record none
	 * @throws NullPointerException if any of the arguments other than {@code fixedSlotId} and {@code launchArguments} are
	 *   null
	 * @throws IllegalArgumentException if {@code root} is relative, or {@code fixedSlotId} is not a slot ID
	 */
	private NestedSessionManager(FileLocks fileLocks, Path root, Clock clock, FileReplacer replacer,
		HarnessProcessLiveness processLiveness, String fixedSlotId, List<String> launchArguments)
	{
		requireThat(fileLocks, "fileLocks").isNotNull();
		requireThat(root, "root").isNotNull();
		requireThat(clock, "clock").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(processLiveness, "processLiveness").isNotNull();
		if (!root.isAbsolute())
			throw new IllegalArgumentException("root must be absolute");
		if (fixedSlotId != null && !SLOT_ID.matcher(fixedSlotId).matches())
			throw new IllegalArgumentException("fixedSlotId must be a slot ID: " + fixedSlotId);
		this.fileLocks = fileLocks;
		this.root = root.normalize();
		this.clock = clock;
		this.replacer = replacer;
		this.processLiveness = processLiveness;
		this.fixedSlotId = fixedSlotId;
		if (launchArguments == null)
			this.launchArguments = null;
		else
			this.launchArguments = List.copyOf(launchArguments);
	}

	/**
	 * Returns the directory that holds every nested session and the workspace files of every nested session. A harness
	 * folder in it can be a symbolic link to a directory elsewhere, as {@link #findSessionRoots(Path)} lists.
	 *
	 * @return the absolute, normalized results folder
	 */
	public Path root()
	{
		return root;
	}

	/**
	 * Returns the clock that the manager uses for generated identifiers.
	 *
	 * @return the clock
	 */
	Clock clock()
	{
		return clock;
	}

	/**
	 * Returns the process-wide file lock coordinator shared by slot users.
	 *
	 * @return the coordinator
	 */
	FileLocks fileLocks()
	{
		return fileLocks;
	}

	/**
	 * Returns what replaces the nested sessions' manifests and output files.
	 *
	 * @return the replacer
	 */
	FileReplacer replacer()
	{
		return replacer;
	}

	/**
	 * Returns a manager over the same root whose {@link #create(String) created} runs all have one identifier, so that
	 * each nested session lives at the same path as the one before it. The caller must empty the nested session's
	 * directory before every nested session, and must keep it from running two nested sessions at once.
	 *
	 * @param slotId the identifier of every nested session that the returned manager creates
	 * @return the manager
	 * @throws NullPointerException     if {@code slotId} is null
	 * @throws IllegalArgumentException if {@code slotId} is not a slot ID, which is two groups of lowercase
	 *                                  letters and digits joined by a hyphen
	 */
	public NestedSessionManager withFixedSlotId(String slotId)
	{
		requireThat(slotId, "slotId").isNotNull();
		if (startupLease != null && !startupLease.slotId().equals(slotId))
			throw new IllegalArgumentException("The startup permit belongs to another slot identifier");
		NestedSessionManager manager = new NestedSessionManager(fileLocks, root, clock, replacer, processLiveness, slotId,
			launchArguments);
		manager.startupLease = startupLease;
		manager.startedWithPermit = startedWithPermit;
		manager.skipGitignored = skipGitignored;
		manager.folderOrigins = folderOrigins;
		return manager;
	}

	/**
	 * Returns a manager over the same root whose {@link #create(String) created} runs each record, in
	 * {@value NestedSessionLaunch#FILE_NAME} beside their manifest, the launch options that their start fixed, so that a
	 * later runner can continue a nested session's harness session as the nested session started it.
	 *
	 * @param arguments the fixed options and their values, as {@link NestedSessionLaunch#fixedArguments(String[])}
	 *                  returns them
	 * @return the manager
	 * @throws NullPointerException if {@code arguments} is null
	 */
	public NestedSessionManager withLaunchArguments(List<String> arguments)
	{
		requireThat(arguments, "arguments").isNotNull();
		NestedSessionManager manager = new NestedSessionManager(fileLocks, root, clock, replacer, processLiveness,
			fixedSlotId, arguments);
		manager.startupLease = startupLease;
		manager.startedWithPermit = startedWithPermit;
		manager.skipGitignored = skipGitignored;
		manager.folderOrigins = folderOrigins;
		return manager;
	}

	/**
	 * Returns a manager over the same root that knows which folders the folders, from which its sessions' projects are
	 * copied, are themselves copies of, so that {@link #findProjectCopies(NestedSession, List, List)} finds a copy of a
	 * file that is named where it originally lies.
	 *
	 * @param origins the original folder of each copy, by the copy
	 * @return the manager
	 * @throws NullPointerException if {@code origins} is null or holds null
	 */
	public NestedSessionManager withFolderOrigins(Map<Path, Path> origins)
	{
		requireThat(origins, "origins").isNotNull();
		NestedSessionManager manager = new NestedSessionManager(fileLocks, root, clock, replacer, processLiveness,
			fixedSlotId, launchArguments);
		manager.startupLease = startupLease;
		manager.startedWithPermit = startedWithPermit;
		manager.skipGitignored = skipGitignored;
		manager.folderOrigins = Map.copyOf(origins);
		return manager;
	}

	/**
	 * Sets whether {@link #copyProject(Path, NestedSession, Path)} leaves out every file and folder that the Git ignore
	 * rules of the source project ignore. The default is {@code false}, which copies them, because a project's trial may
	 * need an ignored fixture. A source project without a {@code .git} entry at its root has no ignore rules that apply
	 * to it, so the copy leaves out nothing of it, whatever this is. Managers that this one returns, such as the one
	 * {@link #withFixedSlotId(String)} returns, keep the setting that this one has when it returns them.
	 *
	 * @param skipGitignored {@code true} to leave out the ignored files
	 */
	public void skipGitignored(boolean skipGitignored)
	{
		this.skipGitignored = skipGitignored;
	}

	/**
	 * Returns the launch options that a nested session's start fixed.
	 *
	 * @param nestedSession the nested session
	 * @return the fixed options and their values, in the order its launch named them
	 * @throws NullPointerException    if {@code nestedSession} is null
	 * @throws SessionRefusedException if the launch record is not a regular file, such as a symbolic link, or holds
	 *                                 anything but the options that a start fixes, each with its value
	 * @throws IOException             if the nested session records no launch, or its record is malformed
	 */
	public List<String> launchArguments(NestedSession nestedSession) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		return NestedSessionLaunch.read(JsonMapper.builder().build(), nestedSession.directory());
	}

	/**
	 * Indicates whether text is the identifier of a nested session, which is also the name of its directory.
	 *
	 * @param text the text
	 * @return {@code true} if the text is two groups of lowercase letters and digits joined by a hyphen
	 * @throws NullPointerException if {@code text} is null
	 */
	public static boolean isSlotId(String text)
	{
		requireThat(text, "text").isNotNull();
		return SLOT_ID.matcher(text).matches();
	}

	/**
	 * Writes the manifest of a nested session into the directory of its copy under the identifier by which the copy is
	 * kept, naming {@code project} as the nested session's project. The copy's manifest is replaced in one step, so a
	 * reader sees either no manifest, the manifest that was there, or the new one. A nested session that has no manifest
	 * leaves the copy without one.
	 *
	 * @param source    the directory of the nested session
	 * @param directory the directory of the copy, which exists
	 * @param id        the identifier under which the copy is kept, which the harness gave the nested session's harness
	 *                  session
	 * @param project   the project that the copy's manifest names
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code id} is not a harness session identifier
	 * @throws IOException              if the nested session's manifest is malformed or the copy's cannot be written
	 */
	public static void copyManifest(Path source, Path directory, String id, Path project) throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(directory, "directory").isNotNull();
		requireThat(id, "id").matches(HARNESS_SESSION_ID);
		requireThat(project, "project").isNotNull();
		String projectPath = escape(project.toAbsolutePath().normalize().toString());
		writeCopyManifest(source, directory, id, _ -> projectPath);
	}

	/**
	 * Writes the manifest of a nested session into the directory of its copy with another identifier and project.
	 *
	 * @param source    the directory of the nested session
	 * @param directory the directory of the copy, which exists
	 * @param id        the identifier under which the copy is kept
	 * @param project   returns the project path that the copy's manifest names, as JSON string content, from the one
	 *                  that the nested session's manifest names
	 * @throws IOException if the nested session's manifest is malformed or the copy's cannot be written
	 */
	private static void writeCopyManifest(Path source, Path directory, String id, UnaryOperator<String> project)
		throws IOException
	{
		Path manifest = manifestFile(source);
		if (!Files.isRegularFile(manifest, NOFOLLOW_LINKS))
			return;
		String content = Files.readString(manifest);
		Matcher matcher = MANIFEST.matcher(content);
		if (!matcher.matches())
			throw new IOException("Session manifest is malformed or unsupported: " + manifest);
		Path control = Files.createDirectories(directory.resolve(CONTROL_DIRECTORY));
		Path replacement = Files.createTempFile(control, "session-", ".json");
		Files.writeString(replacement, content.substring(0, matcher.start("id")) + id +
			content.substring(matcher.end("id"), matcher.start("projectPath")) +
			project.apply(matcher.group("projectPath")) + content.substring(matcher.end("projectPath")));
		Files.move(replacement, manifestFile(directory), REPLACE_EXISTING);
	}

	/**
	 * Deletes a nested session's directory, including its read-only files and directories, and deletes the nested
	 * session's manifest after everything else in it. A deletion that stops partway, such as one whose process is killed,
	 * then leaves the manifest, which names the nested session's processes for the cleanup that comes after it. Entries
	 * that a concurrent cleanup removes first are skipped.
	 *
	 * @param directory the nested session's directory
	 * @throws NullPointerException if {@code directory} is null
	 * @throws IOException          if the directory cannot be deleted
	 */
	public static void deleteSessionFolder(Path directory) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		Path control = directory.resolve(CONTROL_DIRECTORY);
		Path manifest = manifestFile(directory);
		List<Path> entries;
		try
		{
			// Removing an entry needs the right to write its directory
			if (PortableFiles.isReadOnly(directory))
				PortableFiles.clearReadOnly(directory);
			try (Stream<Path> listed = Files.list(directory))
			{
				entries = listed.filter(entry -> !entry.equals(control)).toList();
			}
		}
		catch (NoSuchFileException _)
		{
			// A concurrent cleanup already removed the nested session
			return;
		}
		for (Path entry : entries)
			delete(entry);
		List<Path> controlEntries = List.of();
		try
		{
			if (PortableFiles.isReadOnly(control))
				PortableFiles.clearReadOnly(control);
			try (Stream<Path> listed = Files.list(control))
			{
				controlEntries = listed.filter(entry -> !entry.equals(manifest)).toList();
			}
		}
		catch (NoSuchFileException _)
		{
			// A nested session that never recorded a manifest has no control folder, or a concurrent cleanup removed it
		}
		for (Path entry : controlEntries)
			delete(entry);
		delete(manifest);
		delete(control);
		delete(directory);
	}

	/**
	 * Returns the manifest of a nested session.
	 *
	 * @param directory the nested session's directory
	 * @return the path of the nested session's {@code session.json}, in its {@code control} folder
	 * @throws NullPointerException if {@code directory} is null
	 */
	public static Path manifestFile(Path directory)
	{
		requireThat(directory, "directory").isNotNull();
		return directory.resolve(CONTROL_DIRECTORY).resolve(MANIFEST_FILE);
	}

	/**
	 * Returns the folders that hold what a results folder holds, so that a session that is denied the results folder can
	 * be denied each of them: the results folder, and the real path of each directory outside it that a harness folder
	 * that is a symbolic link leads to. Only a link that is named after a harness, such as {@code codex}, is a harness
	 * folder.
	 *
	 * @param resultsFolder the results folder, which need not exist
	 * @return the results folder, made absolute and normalized, followed by the real path of each linked directory that
	 *   does not lie inside it, each once
	 * @throws NullPointerException if {@code resultsFolder} is null
	 * @throws IOException          if the results folder cannot be listed or a link cannot be resolved
	 */
	public static List<Path> findSessionRoots(Path resultsFolder) throws IOException
	{
		requireThat(resultsFolder, "resultsFolder").isNotNull();
		Path directory = resultsFolder.toAbsolutePath().normalize();
		Set<Path> roots = new LinkedHashSet<>();
		roots.add(directory);
		if (Files.isDirectory(directory))
		{
			Path realDirectory = directory.toRealPath();
			try (Stream<Path> entries = Files.list(directory))
			{
				for (Path entry : entries.sorted().toList())
				{
					if (isLinkedHarnessFolder(entry) && !entry.toRealPath().startsWith(realDirectory))
						roots.add(entry.toRealPath());
				}
			}
		}
		return List.copyOf(roots);
	}

	/**
	 * Returns the folders that hold the session folders of a results folder, reached as this class reaches them, so that
	 * another reader of the results folder finds the same nested sessions.
	 *
	 * @param resultsFolder the results folder, which need not exist and can be a symbolic link to a directory
	 * @return the real path of each directory directly in the results folder and of each directory that a link named
	 *   after a harness leads to, each once, in the order of the entries' names; empty if the results folder is not a
	 *   directory
	 * @throws NullPointerException if {@code resultsFolder} is null
	 * @throws IOException          if the results folder cannot be listed or a link cannot be resolved
	 */
	public static List<Path> findHarnessFolders(Path resultsFolder) throws IOException
	{
		requireThat(resultsFolder, "resultsFolder").isNotNull();
		if (!Files.isDirectory(resultsFolder))
			return List.of();
		Set<Path> folders = new LinkedHashSet<>();
		try (Stream<Path> entries = Files.list(resultsFolder.toRealPath()))
		{
			for (Path entry : entries.sorted().toList())
			{
				if (Files.isDirectory(entry, NOFOLLOW_LINKS))
					folders.add(entry);
				else if (isLinkedHarnessFolder(entry))
					folders.add(entry.toRealPath());
			}
		}
		return List.copyOf(folders);
	}

	/**
	 * Creates one owned session folder, named by the manager's fixed slot ID if it has one. The folder lies in {@code
	 * <results>/<harness>}, or, if that is a symbolic link to a directory and the results folder is its own real path, in
	 * the real path of that directory.
	 *
	 * @param harness the harness name
	 * @return the created nested session
	 * @throws SessionRefusedException if a startup permit's slot holds a link in place of that folder
	 * @throws IOException             if the directory cannot be created, or a nested session with the fixed identifier
	 *                                 exists already
	 */
	public NestedSession create(String harness) throws IOException
	{
		try
		{
			requireThat(harness, "harness").isNotBlank();
			String id = fixedSlotId;
			if (id == null)
				id = newSlotId(clock);
			if (startupLease != null && !startupLease.slotId().equals(id))
				throw new IOException("The startup permit belongs to another slot identifier");
			if (!root.resolve(harness).resolve(id).normalize().startsWith(root))
				throw new IOException("Session folder escapes the configured root");
			Path directory = harnessFolder(harness).resolve(id).normalize();
			if (fixedSlotId != null)
			{
				// A nested session that reuses a path must start from nothing, so that it sees no file of the nested session
				// before it
				Files.createDirectories(directory.getParent());
				try
				{
					Files.createDirectory(directory);
				}
				catch (FileAlreadyExistsException e)
				{
					throw new IOException("The session folder is not empty, so a nested session cannot reuse it: " +
							directory, e);
				}
			}
			else
				Files.createDirectories(directory);
			setOwnerOnlyDirectoryPermissions(directory);
			Path control = Files.createDirectories(directory.resolve(CONTROL_DIRECTORY));
			setOwnerOnlyDirectoryPermissions(control);
			Files.createDirectories(directory.resolve("project"));
			Files.createDirectories(directory.resolve("home"));
			Files.createDirectories(directory.resolve("artifacts"));
			Files.createFile(directory.resolve(".lock"));
			Files.writeString(control.resolve(CREATED_FOLDER_FILE), recordedFolderText(directory));
			NestedSession nestedSession = new NestedSession(harness, id, directory);
			ProcessHandle owner = ProcessHandle.current();
			String ownerStart = ownerStart(owner, directory);
			writeManifest(new Manifest(harness, id, "running", "initializing", HarnessProcessState.ABSENT,
				owner.pid(), ownerStart, null, null,
				clock.instant(), null, 0,
				"", "", "", "", null, 0, null, null, "", null), directory);
			if (launchArguments != null)
				NestedSessionLaunch.write(JsonMapper.builder().build(), directory, launchArguments, replacer);
			if (tracksTurnCheckpoints())
				writeTurnCheckpoint(nestedSession, 0, TURN_CHECKPOINT_READY);
			completeStartup(nestedSession, ownerStart);
			return nestedSession;
		}
		catch (IOException | RuntimeException e)
		{
			closeStartupLease(e);
			throw e;
		}
	}

	/**
	 * Returns the start of the process that owns a nested session.
	 *
	 * @param owner     the process
	 * @param directory the nested session's directory
	 * @return the process's {@link ProcessDescription#start() start}
	 * @throws IOException if the system reports no start for the process
	 */
	private static String ownerStart(ProcessHandle owner, Path directory) throws IOException
	{
		// An owner without a start cannot be told apart from a later process, so its nested session is never taken for
		// abandoned
		String ownerStart = HarnessProcesses.system().find(owner.pid()).flatMap(ProcessDescription::start).orElse(null);
		if (ownerStart == null || !ownerStart.matches(ProcessDescription.START_PATTERN))
			throw new IOException("Cannot record the owner process identity for session folder: " + directory);
		return ownerStart;
	}

	/**
	 * Publishes this runner's exact identity after its session manifest has been written, then releases the startup lock.
	 *
	 * @param nestedSession the nested session in the selected slot
	 * @param start this process's exact start identity
	 * @throws IOException if the permit cannot be claimed or its lock cannot be released
	 */
	private void completeStartup(NestedSession nestedSession, String start) throws IOException
	{
		StartupLease lease = startupLease;
		if (lease == null)
			return;
		try
		{
			if (!lease.slotId().equals(nestedSession.id()))
				throw new IOException("The startup permit belongs to another slot identifier");
			SlotStartup.claim(root, lease.generation(), processLiveness, ProcessHandle.current().pid(), start);
		}
		catch (IOException | RuntimeException e)
		{
			closeStartupLease(e);
			throw e;
		}
		closeStartupLease();
		claimedStartup = nestedSession;
	}

	/**
	 * Returns whether this manager published the runner identity for the session under a broker's startup permit.
	 *
	 * @param nestedSession the session whose startup to check
	 * @return whether the broker-managed startup completed
	 */
	boolean claimedStartup(NestedSession nestedSession)
	{
		return nestedSession.equals(claimedStartup);
	}

	/**
	 * Releases a startup lock when setup fails before a nested-session manifest records the runner.
	 *
	 * @throws IOException if closing the lock fails
	 */
	public void closeStartupLease() throws IOException
	{
		StartupLease lease = startupLease;
		startupLease = null;
		if (lease != null)
			lease.close();
	}

	/**
	 * Releases the startup lock after a failure, preserving the original diagnostic.
	 *
	 * @param failure the failure that interrupted startup
	 */
	private void closeStartupLease(Throwable failure)
	{
		try
		{
			closeStartupLease();
		}
		catch (IOException e)
		{
			failure.addSuppressed(e);
		}
	}

	/**
	 * Reopens a nested session whose runner ended before the nested session did, so that a new runner continues the
	 * nested session's harness session in the nested session's directory. The nested session must still be running, its
	 * harness must have reported its session, and neither its runner nor its harness process may live. The current
	 * process becomes the nested session's owner, and the nested session keeps its project, its home, its turns, its
	 * harness session and its count of accepted session requests. Reopening deletes no stale nested session, whatever the
	 * nested session's age.
	 *
	 * @param harness the nested session's harness
	 * @param slotId  the nested session's identifier
	 * @return the reopened nested session
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} is blank, or {@code slotId} is not a slot ID
	 * @throws SessionRefusedException  if a startup permit's slot holds a link in place of the harness folder
	 * @throws IOException              if the nested session is missing, another process holds its lock, it has ended,
	 *                                  its harness reported no session, its harness launch state is unknown, or its
	 *                                  runner or harness process is still alive
	 */
	public NestedSession reopen(String harness, String slotId) throws IOException
	{
		return reopen(harness, slotId, false, _ -> {});
	}

	/**
	 * Reopens a nested session, as {@link #reopen(String, String)} does, and optionally only where it was created.
	 *
	 * @param harness       the nested session's harness
	 * @param slotId        the nested session's identifier
	 * @param deniesReading whether the launch that reopens the session denies reading a path
	 * @param requirement   what the nested session must still meet, checked after every other check and before the
	 *                      nested session changes
	 * @return the reopened nested session
	 * @throws SessionRefusedException if {@code deniesReading} and the session's folder is not the one that it was
	 *                                 created in, or the session records none
	 * @throws IOException             as {@link #reopen(String, String)} describes, or if {@code requirement} throws it
	 */
	private NestedSession reopen(String harness, String slotId, boolean deniesReading, ResumeRequirement requirement)
		throws IOException
	{
		try
		{
			synchronized (this)
			{
				requireThat(harness, "harness").isNotBlank();
				requireThat(slotId, "slotId").matches(SLOT_ID);
				if (startupLease != null && !startupLease.slotId().equals(slotId))
					throw new IOException("The startup permit belongs to another slot identifier");
				Path directory = harnessFolder(harness).resolve(slotId).normalize();
				NestedSession nestedSession = new NestedSession(harness, slotId, directory);
				try (NestedSessionLock lock = acquireLock(nestedSession))
				{
					if (!lock.isHeld())
						throw new IOException("Another process holds the nested session: " + slotId);
					if (deniesReading)
						requireCreationFolder(directory);
					Manifest manifest = readManifest(nestedSession);
					if (!manifest.state().equals("running"))
						throw new IOException("The nested session has ended, so its harness session cannot continue: " + slotId);
					if (manifest.harnessSessionId() == null)
					{
						throw new IOException("The nested session's harness reported no session, so the nested session has none " +
							"to continue: " + slotId);
					}
					if (manifest.harnessProcessState() == HarnessProcessState.STARTING)
						throw new IOException("The nested session's harness launch state is unknown: " + slotId);
					if (isOwnerAlive(manifest))
						throw new IOException("The nested session is still owned by a live process: " + slotId);
					if (isHarnessProcessAlive(manifest))
						throw new IOException("The nested session's harness process is still alive: " + slotId);
					requirement.require(nestedSession);
					ProcessHandle owner = ProcessHandle.current();
					String ownerStart = ownerStart(owner, directory);
					writeManifest(new Manifest(manifest.harness(), manifest.id(), "running", "initializing",
						HarnessProcessState.ABSENT, owner.pid(), ownerStart, null, null, manifest.createdAt(),
						manifest.harnessSessionId(), manifest.requestsUsed(), manifest.artifactPath(), manifest.projectPath(),
						manifest.transport(), manifest.harnessCommand(), manifest.startedAt(), manifest.turnNumber(),
							null, null, "", manifest.authentication()),
						directory);
					completeStartup(nestedSession, ownerStart);
				}
				return nestedSession;
			}
		}
		catch (IOException | RuntimeException e)
		{
			closeStartupLease(e);
			throw e;
		}
	}

	/**
	 * Refuses a session folder that is not the one that its session was created in.
	 *
	 * @param directory the session folder that the session would be resumed in
	 * @throws SessionRefusedException if the folder records another folder of creation, or none
	 * @throws IOException             if the record or a symbolic link in the folder's path cannot be read
	 */
	private void requireCreationFolder(Path directory) throws IOException
	{
		Path record = directory.resolve(CONTROL_DIRECTORY).resolve(CREATED_FOLDER_FILE);
		if (!Files.isRegularFile(record, NOFOLLOW_LINKS))
		{
			throw new SessionRefusedException("The nested session in " + directory + " records no folder that it was " +
				"created in, so CAT cannot tell whether a symbolic link moved it. CAT does not resume it in a launch that " +
				"denies reading. Start a new session.");
		}
		String created = Files.readString(record);
		if (!recordedFolderText(directory).equals(created))
		{
			throw new SessionRefusedException("The nested session's folder " + RealPaths.resolve(directory) + " is not " +
				RealPaths.resolve(root).resolve(Path.of(created)).normalize() +
				", where the session was created, for example because a symbolic link moved it. CAT does not resume the " +
				"session, because the link could let it read what is denied. Move the folder back, remove the link and " +
				"resume the session again.");
		}
	}

	/**
	 * Returns a session folder as the record of its creation names it.
	 *
	 * @param directory the session folder
	 * @return the text that {@link #CREATED_FOLDER_FILE} holds for a session created in the folder
	 * @throws IOException if a symbolic link in the folder's or the results folder's path cannot be resolved
	 */
	private String recordedFolderText(Path directory) throws IOException
	{
		Path results = RealPaths.resolve(root);
		Path folder = RealPaths.resolve(directory);
		// On Windows, a link can lead to another drive, to which no relative path leads
		if (!folder.getRoot().equals(results.getRoot()))
			return PortablePaths.text(folder);
		return PortablePaths.text(results.relativize(folder));
	}

	/**
	 * Reopens the nested session of this manager's slot, as {@link #reopen(String, String)} does, so that a new runner
	 * continues the harness session that the nested session records.
	 * <p>
	 * A launch that denies reading a path reads its own session folder nonetheless. It therefore resumes the session only
	 * in the folder that the session was created in, so that a link that has since moved the folder decides nothing about
	 * what the session reads.
	 *
	 * @param harness          the nested session's harness
	 * @param harnessSessionId the harness session that the nested session must record
	 * @param deniesReading    whether the launch that resumes the session denies reading a path, as
	 *                         {@link LaunchDenials#deniesReading} decides
	 * @param requirement      what the nested session must still meet, such as
	 *                         {@link #requireDeniedNotCopied}; it is checked while no other runner can change the nested
	 *                         session, and a failure leaves the nested session unchanged
	 * @return the reopened nested session
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} is blank
	 * @throws IllegalStateException    if the manager has no fixed slot ID
	 * @throws SessionRefusedException  if {@code deniesReading} and the session's folder is not the one that it was
	 *                                  created in, or the session records none, or if a startup permit's slot holds a
	 *                                  link in place of the harness folder
	 * @throws IOException              if the nested session cannot be reopened, it records another harness session, or
	 *                                  {@code requirement} throws it
	 */
	public NestedSession resume(String harness, String harnessSessionId, boolean deniesReading,
		ResumeRequirement requirement) throws IOException
	{
		requireThat(harnessSessionId, "harnessSessionId").isNotNull();
		requireThat(requirement, "requirement").isNotNull();
		if (fixedSlotId == null)
			throw new IllegalStateException("Only the nested session of a slot can be resumed");
		NestedSession nestedSession = new NestedSession(harness, fixedSlotId,
			harnessFolder(harness).resolve(fixedSlotId).normalize());
		if (Files.isRegularFile(manifestFile(nestedSession.directory())))
		{
			String recorded = readManifest(nestedSession).harnessSessionId();
			if (!harnessSessionId.equals(recorded))
			{
				throw new IOException("The nested session " + fixedSlotId + " records the harness session " + recorded +
					", not " + harnessSessionId);
			}
		}
		return reopen(harness, fixedSlotId, deniesReading, requirement);
	}

	/**
	 * Refuses a launch that denies reading all of a folder that the session's project is copied from: its source, the
	 * source of its workspace, or the folder that one of them is a copy of, as {@link #withFolderOrigins(Map)} names it.
	 *
	 * @param project    the folder that the session's project is copied from
	 * @param workspace  the folder that its workspace is copied from, or null if it has none
	 * @param namedReads the files and folders that the launch's caller names as unreadable, which excludes the denials
	 *                   that CAT adds itself
	 * @throws NullPointerException    if any of the arguments other than {@code workspace} is null
	 * @throws SessionRefusedException if a path in {@code namedReads} is one of those folders or holds one
	 * @throws IOException             if a symbolic link in a path cannot be followed
	 */
	public void requireSourcesNotDenied(Path project, Path workspace, Collection<Path> namedReads) throws IOException
	{
		requireThat(project, "project").isNotNull();
		requireThat(namedReads, "namedReads").isNotNull();

		var aliasesPerSource = new ArrayList<>(List.of(findAliases(project)));
		if (workspace != null)
			aliasesPerSource.add(findAliases(workspace));
		for (Path denied : namedReads)
		{
			for (Path form : List.of(denied.toAbsolutePath().normalize(), RealPaths.resolve(denied)))
			{
				for (int i = 0; i < aliasesPerSource.size(); ++i)
				{
					for (Path alias : aliasesPerSource.get(i))
					{
						if (!alias.startsWith(form))
							continue;
						String copy = "project";
						if (i > 0)
							copy = "workspace";
						throw new SessionRefusedException("CAT does not start the session: --deny-read " + denied +
							" denies reading all of the folder " + alias + ", which the session's " + copy +
							" is copied from. Deny paths inside the folder instead.");
					}
				}
			}
		}
	}

	/**
	 * Finds what the denials of a launch change about its copies. The copies leave out the denied paths inside the
	 * folders that the project and the workspace are copied from. The launch also filters Git data if
	 * {@code namedReads} holds a path, inside a source folder or not, or if a path in {@code deniedReads} or
	 * {@code loginFiles} lies inside a source folder and is not ignored: the copies then leave out the Git data that
	 * {@link #copyProject(Path, NestedSession, CopyDenials)} describes, because it may hold the content of a denied
	 * path. A file in {@code loginFiles} decides only whether the launch filters Git data: the copies leave it out only
	 * if {@code deniedReads} holds it too. A launch that denies reading a path, inside a source folder or not, has its
	 * copies refused at a junction.
	 * <p>
	 * A denied path lies inside a source folder if it does so as it is written or by the real path that its links lead
	 * to, below the source folder or the folder that the source folder is a copy of. A denial that lies in a session
	 * state folder of the project's source, or in a results folder inside it, is ignored for that source folder, whose
	 * copy never takes them. A denial of a source folder's {@code .git}, or of a path inside it, is not ignored,
	 * although the copy of that folder never takes it, because Git data elsewhere in a source folder can hold the same
	 * content. The links are followed now, so a later change to a link does not change what the copies leave out.
	 *
	 * @param project       the folder that the session's project is copied from
	 * @param workspace     the folder that its workspace is copied from, or null if it has none
	 * @param deniedReads   the files and folders that the launch denies the session reading and its copies leave out
	 * @param namedReads    the files and folders that the launch's caller names as unreadable, which excludes the
	 *                      denials that CAT adds itself
	 * @param loginFiles    the login and key files that CAT denies the session reading and that the launch's caller
	 *                      does not name
	 * @param deniesReading indicates whether the launch denies reading a path, as {@link LaunchDenials#deniesReading}
	 *                      decides
	 * @return what the denials change about the copies
	 * @throws NullPointerException    if any of the arguments other than {@code workspace} is null
	 * @throws SessionRefusedException if the launch filters Git data, and a file that names Git folders or folders of
	 *                                 Git objects is larger than 1,048,576 bytes
	 * @throws IOException             if a symbolic link in a path cannot be followed, or a source folder cannot be
	 *                                 searched
	 */
	public CopyDenials findCopyDenials(Path project, Path workspace, Collection<Path> deniedReads,
		Collection<Path> namedReads, Collection<Path> loginFiles, boolean deniesReading) throws IOException
	{
		requireThat(project, "project").isNotNull();
		requireThat(deniedReads, "deniedReads").isNotNull();
		requireThat(namedReads, "namedReads").isNotNull();
		requireThat(loginFiles, "loginFiles").isNotNull();

		List<SourceFolder> folders = new ArrayList<>(List.of(findProjectSource(project)));
		if (workspace != null)
			folders.add(findWorkspaceSource(workspace));
		Set<Path> denied = new HashSet<>();
		Set<Path> deniedRelative = new HashSet<>();
		for (Path path : deniedReads)
		{
			for (SourceFolder folder : folders)
			{
				for (Path relative : findDeniedPlaces(path, folder))
				{
					denied.add(folder.real().resolve(relative));
					deniedRelative.add(relative);
				}
			}
		}
		boolean filtersGitData = !denied.isEmpty() || findGitFilteringDenial(namedReads, loginFiles, folders).isPresent();
		if (filtersGitData)
		{
			return new CopyDenials(denied, NestedGitData.find(folders, deniedRelative),
				ProjectTree.JunctionPolicy.REFUSE, true);
		}
		if (deniesReading)
			return new CopyDenials(Set.of(), Set.of(), ProjectTree.JunctionPolicy.REFUSE, false);
		return CopyDenials.NONE;
	}

	/**
	 * Returns where a denied path lies inside a source folder, as it is written or by its real path, without the places
	 * whose denial is ignored for that folder.
	 *
	 * @param denied the path
	 * @param source the source folder
	 * @return the places, relative to the source folder
	 * @throws IOException if a symbolic link in a path cannot be followed
	 */
	private static Set<Path> findDeniedPlaces(Path denied, SourceFolder source) throws IOException
	{
		Set<Path> places = new HashSet<>();
		for (Path form : List.of(denied.toAbsolutePath().normalize(), RealPaths.resolve(denied)))
		{
			Optional<Path> relative = source.findRelative(form);
			if (relative.isPresent() && !source.isDenialIgnored(source.real().resolve(relative.get())))
				places.add(relative.get());
		}
		return places;
	}

	/**
	 * Returns a denial that makes a launch filter Git data whether or not its copies leave anything out: the first path
	 * that its caller names, wherever it lies, because Git data can hold the content of a file wherever that file lies,
	 * or else the first login file that lies inside a source folder.
	 *
	 * @param namedReads the files and folders that the launch's caller names as unreadable
	 * @param loginFiles the denied login and key files that the caller does not name
	 * @param sources    the folders that the session's copies are made from
	 * @return the denial as the launch names it, or empty if there is none
	 * @throws IOException if a symbolic link in a path cannot be followed
	 */
	private static Optional<Path> findGitFilteringDenial(Collection<Path> namedReads, Collection<Path> loginFiles,
		List<SourceFolder> sources) throws IOException
	{
		if (!namedReads.isEmpty())
			return Optional.of(namedReads.iterator().next());
		for (Path file : loginFiles)
		{
			for (SourceFolder source : sources)
			{
				if (!findDeniedPlaces(file, source).isEmpty())
					return Optional.of(file);
			}
		}
		return Optional.empty();
	}

	/**
	 * Returns the folder that a session's project is copied from, with what its copy never takes from it.
	 *
	 * @param project the folder
	 * @return the folder
	 * @throws IOException if a symbolic link in a path cannot be followed, or the results folder cannot be searched
	 */
	private SourceFolder findProjectSource(Path project) throws IOException
	{
		Path real = RealPaths.resolve(project);
		Set<Path> neverCopied = listGitAndStateFolders(real);
		// A results folder that is the project, or holds it, leaves the project's files to be copied
		for (Path results : findSessionRoots(root.toRealPath()))
		{
			if (results.startsWith(real) && !results.equals(real))
				neverCopied.add(results);
		}
		return new SourceFolder(real, findAliases(project), neverCopied);
	}

	/**
	 * Returns the folder that a session's workspace is copied from, with what its copy never takes from it.
	 *
	 * @param workspace the folder
	 * @return the folder
	 * @throws IOException if a symbolic link in a path cannot be followed
	 */
	private SourceFolder findWorkspaceSource(Path workspace) throws IOException
	{
		Path real = RealPaths.resolve(workspace);
		// The workspace is copied whole, except that a workspace that holds a .git entry is refused
		return new SourceFolder(real, findAliases(workspace), Set.of(real.resolve(".git")));
	}

	/**
	 * Returns the absolute paths that name a folder that a session's copy is made from: the folder as written and its
	 * real path, and both forms of the folder that it is a copy of, as {@link #withFolderOrigins(Map)} names it.
	 *
	 * @param source the folder
	 * @return the paths
	 * @throws IOException if a symbolic link in a path cannot be followed
	 */
	private List<Path> findAliases(Path source) throws IOException
	{
		List<Path> aliases = new ArrayList<>(List.of(source.toAbsolutePath().normalize(), RealPaths.resolve(source)));
		Path original = folderOrigins.get(source);
		if (original != null)
		{
			aliases.add(original.toAbsolutePath().normalize());
			aliases.add(RealPaths.resolve(original));
		}
		return aliases;
	}

	/**
	 * Returns a project's Git folder and session state folders, which the copy of the project never takes from it.
	 *
	 * @param project the project's real path
	 * @return the folders, in a set that the caller may add to
	 */
	private static Set<Path> listGitAndStateFolders(Path project)
	{
		Set<Path> folders = new HashSet<>(Set.of(project.resolve(".git")));
		for (Path state : SESSION_STATE_FOLDERS)
			folders.add(project.resolve(state));
		return folders;
	}

	/**
	 * Refuses to resume a nested session whose copies hold, or may hold, what the resume denies reading. The copies are
	 * its project and the copy that its file changes are compared with. A denied path counts when it lies inside a
	 * source folder and is not ignored, as {@link #findCopyDenials} decides. The copies hold it if a file or folder is at
	 * its place in one of them, unless that place is in the {@code .git} folder at the top of the copy, which holds the
	 * repository that CAT created for the session, or if they hold Git data that may record it: Git data that
	 * {@link #copyProject(Path, NestedSession, CopyDenials)} leaves out of a launch that filters Git data, or a file or
	 * folder at a place that Git data in a source folder that still exists names as holding repository data. No Git runs
	 * on the copies.
	 * <p>
	 * Git data in the copies of a session whose start filtered no Git data may record a path in {@code namedReads},
	 * inside a source folder or not, or a file in {@code loginFiles} that lies inside a source folder and is not
	 * ignored, so a resume that denies reading such a path is refused if the copies of such a session hold any. A copy
	 * of a file in {@code loginFiles} itself does not refuse a resume.
	 * <p>
	 * A path that the session's start left out does not count, whatever the session has since made at its place. Content
	 * that the session holds at another path, such as a renamed copy, is not found. Neither is content that only the
	 * session's repository holds, in a commit or an index, which {@link #requireDeniedNotInRepository} searches. The
	 * denials of the sandbox of the session that asks for the resume are left to
	 * {@link #requireNewPolicyReadsNotCopied}.
	 *
	 * @param nestedSession the nested session, which no runner changes during this method
	 * @param project       the folder that the nested session's project was copied from
	 * @param workspace     the folder that its workspace was copied from, or null if it has none
	 * @param deniedReads   the files and folders that the resume denies the session reading
	 * @param namedReads    the files and folders that the resume's caller names as unreadable, which excludes the
	 *                      denials that CAT adds itself
	 * @param loginFiles    the login and key files that CAT denies the session reading and that the resume's caller
	 *                      does not name
	 * @throws NullPointerException    if any of the arguments other than {@code workspace} is null
	 * @throws SessionRefusedException if the copies hold a denied path or Git data that may record one, or cannot be
	 *                                 searched
	 * @throws IOException             if a path or the record of what the start left out cannot be read
	 */
	public void requireDeniedNotCopied(NestedSession nestedSession, Path project, Path workspace,
		Collection<Path> deniedReads, Collection<Path> namedReads, Collection<Path> loginFiles) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(deniedReads, "deniedReads").isNotNull();
		requireThat(namedReads, "namedReads").isNotNull();
		requireThat(loginFiles, "loginFiles").isNotNull();

		Path folder = nestedSession.directory();
		List<Path> copies = Stream.of(PROJECT_DIRECTORY, INITIAL_PROJECT_DIRECTORY).map(folder::resolve).
			filter(copy -> Files.isDirectory(copy, NOFOLLOW_LINKS)).toList();
		Map<Path, Path> newlyDenied = new LinkedHashMap<>();
		Path control = folder.resolve(CONTROL_DIRECTORY);
		List<SourceFolder> sources = new ArrayList<>(List.of(findProjectSource(project)));
		addNewlyDenied(newlyDenied, sources.getFirst(),
			readRecordedPaths(control.resolve(LEFT_OUT_PROJECT_FILE), "left-out paths"), deniedReads);
		if (workspace != null)
		{
			sources.add(findWorkspaceSource(workspace));
			addNewlyDenied(newlyDenied, sources.getLast(),
				readRecordedPaths(control.resolve(LEFT_OUT_WORKSPACE_FILE), "left-out paths"), deniedReads);
		}
		Optional<Path> filtering = findGitFilteringDenial(namedReads, loginFiles, sources);
		boolean mayHoldGitData = filtering.isPresent() &&
			!Files.exists(control.resolve(FILTERED_GIT_DATA_FILE), NOFOLLOW_LINKS);
		if (newlyDenied.isEmpty() && !mayHoldGitData)
			return;
		for (Entry<Path, Path> denied : newlyDenied.entrySet())
		{
			// The .git at the top of a copy holds the repository that CAT created for the session, not the source's
			if (denied.getKey().startsWith(".git"))
				continue;
			for (Path copy : copies)
			{
				if (Files.exists(copy.resolve(denied.getKey()), NOFOLLOW_LINKS))
					throw refuseHeld(denied.getValue(), "already holds it in " + copy.resolve(denied.getKey()));
			}
		}
		// The denial that a refusal names
		Path refused = newlyDenied.values().stream().findFirst().orElseGet(filtering::orElseThrow);
		requireNoGitData(copies, refused, newlyDenied.keySet());
		requireNoNamedData(sources, copies, refused, newlyDenied.keySet());
	}

	/**
	 * Refuses to resume a nested session whose copies hold what the sandbox of the session that asks for the resume
	 * newly denies reading. By the record that {@link #recordDeniedAtStart} wrote and {@link #narrowRecordedDenials}
	 * narrowed, a denial of that sandbox is new unless every launch so far denied the session reading it. A record of
	 * launches of which one enforced no read denial counts for nothing when the resume enforces them, and so does a
	 * record that is missing or cannot be read.
	 * <p>
	 * What the record says about a path below a folder that that sandbox denies, and that the resume does not let the
	 * session read, is not counted, so that the outcome does not show the asking session whether the folder holds a file
	 * under a name that it chose. Where the record says that a launch let the session read such a path, that launch
	 * counts as one that let the session read the folder.
	 * <p>
	 * A copy holds what is denied if it has a file or link at a place at which the folder that the copy was made from is
	 * newly denied, also below a denial that holds that whole folder. A place counts unless that sandbox allows it
	 * again, the session's start left it out, the copy of its folder never takes it, every launch so far denied it, or it
	 * lies in the {@code .git} folder at the top of the copy. Git data in the copies that may record a newly denied place
	 * inside a source folder refuses the resume too. No Git runs on the copies.
	 *
	 * @param nestedSession the nested session, which no runner changes during this method
	 * @param project       the folder that the nested session's project was copied from
	 * @param workspace     the folder that its workspace was copied from, or null if it has none
	 * @param launchDenials the resume's denials
	 * @param openedPaths   the files and folders that the resume lets the session read even below a folder that it
	 *                      denies, as {@link LaunchDenials#findOpened} returns them
	 * @param enforcesReads {@code true} if the resumed session's commands cannot read the denied files
	 * @throws NullPointerException    if any of the arguments other than {@code workspace} is null
	 * @throws SessionRefusedException if the copies hold such a file or Git data that may record one, or cannot be
	 *                                 searched
	 * @throws IOException             if a path or the record of what the start left out cannot be read
	 */
	public void requireNewPolicyReadsNotCopied(NestedSession nestedSession, Path project, Path workspace,
		LaunchDenials launchDenials, Collection<Path> openedPaths, boolean enforcesReads) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(launchDenials, "launchDenials").isNotNull();
		requireThat(openedPaths, "openedPaths").isNotNull();

		Path folder = nestedSession.directory();
		Path control = folder.resolve(CONTROL_DIRECTORY);
		List<Path> stillReadable = findStillReadable(openedPaths, launchDenials);
		DeniedReadRecord earlierLaunches = findEarlierLaunches(
			readDeniedReadsForResume(control, launchDenials, stillReadable), enforcesReads);
		List<Path> newlyDenied = launchDenials.findPolicyReads().stream().
			filter(denial -> !earlierLaunches.isSettled(denial, denial, stillReadable)).toList();
		if (newlyDenied.isEmpty())
			return;

		List<Path> copies = Stream.of(PROJECT_DIRECTORY, INITIAL_PROJECT_DIRECTORY).map(folder::resolve).
			filter(copy -> Files.isDirectory(copy, NOFOLLOW_LINKS)).toList();
		List<SourceFolder> sources = new ArrayList<>();
		List<List<Path>> leftOut = new ArrayList<>();
		sources.add(findProjectSource(project));
		leftOut.add(readRecordedPaths(control.resolve(LEFT_OUT_PROJECT_FILE), "left-out paths"));
		if (workspace != null)
		{
			sources.add(findWorkspaceSource(workspace));
			leftOut.add(readRecordedPaths(control.resolve(LEFT_OUT_WORKSPACE_FILE), "left-out paths"));
		}
		for (Path denial : newlyDenied)
		{
			Set<Path> deniedRelative = new HashSet<>();
			for (int i = 0; i < sources.size(); ++i)
			{
				SourceFolder source = sources.get(i);
				Optional<Path> inside = source.findRelative(denial);
				// A denial that is or holds the source folder denies all of its copy
				if (inside.isEmpty() && !source.real().startsWith(denial))
					continue;
				List<Path> withheld = leftOut.get(i);
				if (inside.isPresent())
				{
					Path relative = inside.get();
					if (source.isDenialIgnored(source.real().resolve(relative)) ||
						withheld.stream().anyMatch(relative::startsWith))
					{
						continue;
					}
					deniedRelative.add(relative);
				}
				for (Path copy : copies)
				{
					Path start = inside.map(copy::resolve).orElse(copy);
					Optional<Path> held = findHeld(copy, start, withheld, path ->
					{
						Path original = source.real().resolve(path);
						return !source.isDenialIgnored(original) && launchDenials.covers(original) &&
							!earlierLaunches.isSettled(denial, original, stillReadable);
					});
					if (held.isPresent())
						throw refuseHeld(denial, "already holds it in " + held.get());
				}
			}
			if (!deniedRelative.isEmpty())
			{
				requireNoGitData(copies, denial, deniedRelative);
				requireNoNamedData(sources, copies, denial, deniedRelative);
			}
		}
	}

	/**
	 * Finds a file or link of a copy that a denial covers, at a place or below it. The {@code .git} folder at the top of
	 * the copy holds the repository that CAT created for the session, so it is not searched.
	 *
	 * @param copy     the copy
	 * @param start    the place to search, which is the copy or lies in it
	 * @param withheld the places, relative to the copy, that the session's start left out
	 * @param test     indicates whether a path, relative to the copy, is newly denied
	 * @return the file or link, or empty if there is none
	 * @throws SessionRefusedException if the place cannot be searched
	 * @throws IOException             if the walk fails
	 */
	private static Optional<Path> findHeld(Path copy, Path start, List<Path> withheld, CopyPlaceTest test)
		throws IOException
	{
		if (!Files.exists(start, NOFOLLOW_LINKS))
			return Optional.empty();
		AtomicReference<Path> found = new AtomicReference<>();
		Files.walkFileTree(start, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
			{
				if (isPassedOver(copy.relativize(directory)))
					return SKIP_SUBTREE;
				return CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				Path relative = copy.relativize(file);
				if (isPassedOver(relative) || !test.isDenied(relative))
					return CONTINUE;
				found.set(file);
				return FileVisitResult.TERMINATE;
			}

			/**
			 * Indicates whether an entry of the copy holds nothing that counts.
			 *
			 * @param relative the entry's path, relative to the copy
			 * @return {@code true} if the entry is CAT's repository or the start left it out
			 */
			private boolean isPassedOver(Path relative)
			{
				return relative.startsWith(".git") || withheld.stream().anyMatch(relative::startsWith);
			}
		});
		return Optional.ofNullable(found.get());
	}

	/**
	 * Returns the record of what every launch so far denied, as far as it counts for a resume.
	 *
	 * @param recorded      the session's record, or empty if there is no readable one
	 * @param enforcesReads {@code true} if the resumed session's commands cannot read the denied files
	 * @return the record, or one that covers no path if there is none or if the resume enforces read denials that an
	 *   earlier launch did not
	 */
	private static DeniedReadRecord findEarlierLaunches(Optional<DeniedReadRecord> recorded, boolean enforcesReads)
	{
		return recorded.filter(record -> !enforcesReads || record.enforcesReads()).orElse(DeniedReadRecord.NOTHING);
	}

	/**
	 * Returns what a resume lets the session read even below a folder that it denies.
	 *
	 * @param openedPaths   what CAT opens for the session
	 * @param launchDenials the resume's denials
	 * @return the real paths of {@code openedPaths} and of what the asking session's sandbox allows again
	 * @throws IOException if a symbolic link in a path cannot be read
	 */
	private static List<Path> findStillReadable(Collection<Path> openedPaths, LaunchDenials launchDenials)
		throws IOException
	{
		List<Path> readable = new ArrayList<>();
		for (Path path : openedPaths)
			readable.add(RealPaths.resolve(path.toAbsolutePath()));
		readable.addAll(launchDenials.findReallowedReads());
		return readable;
	}

	/**
	 * Reads the record of what every launch of a session so far denied it reading, as a resume goes by it: without what
	 * the record says about paths below what the asking session's sandbox denies, as
	 * {@link DeniedReadRecord#ignoringEntriesBelow} describes.
	 *
	 * @param control       the nested session's control folder
	 * @param launchDenials the resume's denials
	 * @param stillReadable the real paths of the files and folders that the resume lets the session read
	 * @return the record, or empty if there is no readable one
	 * @throws IOException if the record cannot be read
	 */
	private Optional<DeniedReadRecord> readDeniedReadsForResume(Path control, LaunchDenials launchDenials,
		Collection<Path> stillReadable) throws IOException
	{
		return readDeniedReads(control).
			map(record -> record.ignoringEntriesBelow(launchDenials.findPolicyReads(), stillReadable));
	}

	/**
	 * Refuses a resume if the repository of the session's project holds a file that the resume newly denies the session
	 * reading, which the session could then show through Git. By the record that {@link #recordDeniedAtStart} wrote and
	 * {@link #narrowRecordedDenials} narrowed, a path is newly denied, wherever it lies, unless every launch so far
	 * denied the session reading it, or no file was at the path at a launch that did not deny it and none is there now.
	 * A launch did not deny the session reading a path that it let the session read below a folder that it denied, such
	 * as its evidence. A record of launches of which one enforced no read denial counts for nothing when the resume
	 * enforces them, and so does a record that is missing or cannot be read. A resume that newly denies nothing is not
	 * searched.
	 * <p>
	 * A denial of the sandbox of the session that asks for the resume is newly denied in the same way, except for what
	 * that sandbox allows again. So that the outcome does not show that session whether a folder that its sandbox denies
	 * holds a file under a name that it chose, what the record says about a path below such a folder is counted only as
	 * {@link #requireNewPolicyReadsNotCopied} describes, and a path of {@code catDenials} below such a folder is searched
	 * as part of that folder, not on its own. A refusal that comes from comparing file content names the folder, not a
	 * path below it.
	 * <p>
	 * CAT reads the content of no file that the asking session may not read itself, as its sandbox decides, because that
	 * session could otherwise learn from the refusal whether its guess of the content is in the repository. That
	 * sandbox opens the asking session's own folder and, to a session that it confines to its folder, no folder of
	 * another requested session. When a newly denied path, whether the resume's caller, {@code --cat-deny-read}, CAT's
	 * login files or that sandbox names it, holds such a file that the search cannot leave out, even an empty one, the
	 * resume is refused before the repository is searched, with the same message whatever the repository holds. Such a
	 * file that only a folder of {@link CatDenials#soleFolders()} holds is neither read nor looked for, and the resume
	 * is not refused for it, so CAT does not notice content of it that the repository already holds.
	 * <p>
	 * A path of {@code catDenials} is newly denied unless every launch so far kept the session from reading it, and only
	 * when the resume enforces read denials. The search looks only for the content of such a path's files, leaving out
	 * the session's folder, what any launch let the session read, the folders that the project and the workspace were
	 * copied from, and the resume request's inputs. Content that the session was given, in the copy of its project that
	 * its start made or in a file that a launch let it read outside its folder, does not count.
	 * <p>
	 * The search looks at every commit of the repository's object store, whether or not a ref or a reflog entry reaches
	 * it, and every index, including those of linked work trees, for the places of the newly denied paths that lie in the
	 * project, the workspace or the session's project, and ends at its first finding. A denied folder covers the files
	 * below it, a file need not exist, and on macOS and Windows a place covers names that differ only in letter case. It
	 * also refuses if the object store holds the content of a newly denied file that exists, under any name.
	 * <p>
	 * A file whose copy the session's start removed does not count, whatever the session has since committed or staged at
	 * its place, and neither does one that the copy of its folder never takes. In the session's project, a file at or
	 * below a path that the copy of the project or of the workspace left out counts only if the start put a file or
	 * folder at the file's own place. Content that no commit or index entry lists at a denied place, and whose file has
	 * since changed, is not found.
	 *
	 * @param nestedSession     the nested session, which no runner changes during this method
	 * @param project           the folder that the nested session's project was copied from
	 * @param workspace         the folder that its workspace was copied from, or null if it has none
	 * @param namedReads        the files and folders that the resume's caller names as unreadable
	 * @param loginFiles        the login and key files that CAT denies the session reading
	 * @param catDenials        what only CAT's own options deny the session reading, such as
	 *                          {@code --cat-folder-deny-read}, and where the resume's request keeps its inputs
	 * @param openedPaths       the files and folders that the resume lets the session read even below a folder that it
	 *                          denies, as {@link LaunchDenials#findOpened} returns them
	 * @param launchDenials     the resume's denials, whose denials of the asking session's sandbox are searched for
	 * @param enforcesReads     {@code true} if the resumed session's commands cannot read the denied files
	 * @param parentEnvironment the environment resolved by the production entry point
	 * @param executables       runs Git
	 * @throws NullPointerException    if any of the arguments other than {@code workspace} is null
	 * @throws SessionRefusedException if the repository holds such a file or such content, or CAT cannot tell whether it
	 *                                 does, such as when a newly denied file cannot be read or the search would not end
	 *                                 within {@link SessionRepositorySearch.Limits#DEFAULT}
	 * @throws IOException             if a path or a record of what the start withheld cannot be read
	 */
	public void requireDeniedNotInRepository(NestedSession nestedSession, Path project, Path workspace,
		Collection<Path> namedReads, Collection<Path> loginFiles, CatDenials catDenials,
		Collection<Path> openedPaths, LaunchDenials launchDenials, boolean enforcesReads,
		Map<String, String> parentEnvironment, ExecutableFiles executables) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(namedReads, "namedReads").isNotNull();
		requireThat(loginFiles, "loginFiles").isNotNull();
		requireThat(catDenials, "catDenials").isNotNull();
		requireThat(openedPaths, "openedPaths").isNotNull();
		requireThat(launchDenials, "launchDenials").isNotNull();
		requireThat(parentEnvironment, "parentEnvironment").isNotNull();
		requireThat(executables, "executables").isNotNull();

		Path folder = nestedSession.directory();
		Path control = folder.resolve(CONTROL_DIRECTORY);
		List<Path> opened = new ArrayList<>();
		for (Path path : openedPaths)
			opened.add(RealPaths.resolve(path.toAbsolutePath()));
		List<Path> stillReadable = findStillReadable(openedPaths, launchDenials);
		Optional<DeniedReadRecord> recorded = readDeniedReadsForResume(control, launchDenials, stillReadable);
		DeniedReadRecord earlierLaunches = findEarlierLaunches(recorded, enforcesReads);
		List<Path> denied = new ArrayList<>();
		for (Path named : Stream.concat(namedReads.stream(), loginFiles.stream()).toList())
		{
			Path real = RealPaths.resolve(named.toAbsolutePath());
			if (!earlierLaunches.isSettled(real, real, stillReadable))
				denied.add(named);
		}
		// What the asking session's sandbox denies is looked for by its content only, wherever it lies
		Set<Path> policyDenied = launchDenials.findPolicyReads().stream().
			filter(denial -> !earlierLaunches.isSettled(denial, denial, stillReadable)).
			collect(Collectors.toCollection(LinkedHashSet::new));
		// A resumed session that enforces no read denial reads what CAT's options name, whatever its repository holds.
		// What they name below a folder that the asking session's sandbox denies is searched as part of that folder: a
		// search of its own would show the asking session whether the file exists
		List<Path> catDenied = new ArrayList<>();
		if (enforcesReads)
		{
			for (Path named : catDenials.paths())
			{
				Path real = RealPaths.resolve(named.toAbsolutePath());
				boolean isPartOfPolicySearch = DeniedReadRecord.isBelowDenial(real, launchDenials.findPolicyReads(),
					stillReadable);
				if (!isPartOfPolicySearch && !earlierLaunches.isHidden(real, real, opened))
					catDenied.add(named);
			}
		}
		if (denied.isEmpty() && policyDenied.isEmpty() && catDenied.isEmpty())
			return;

		List<Path> removed = readRecordedPaths(control.resolve(REMOVED_AT_START_FILE), "files removed at start");
		List<Path> projectLeftOut = readRecordedPaths(control.resolve(LEFT_OUT_PROJECT_FILE), "left-out paths");
		List<Path> workspaceLeftOut = readRecordedPaths(control.resolve(LEFT_OUT_WORKSPACE_FILE), "left-out paths");

		// What any launch let the session read
		Set<Path> readable = new LinkedHashSet<>(opened);
		recorded.ifPresent(record -> readable.addAll(record.readable()));
		List<Path> given = new ArrayList<>(readable);
		SourceFolder projectSource = findProjectSource(project);
		given.add(projectSource.real());
		List<Path> projectWithheld = Stream.concat(removed.stream(), projectLeftOut.stream()).toList();
		List<SessionRepositorySearch.Place> places = new ArrayList<>(findRepositoryPlaces(projectSource, projectWithheld,
			isAtOrBelowAny(projectWithheld), denied));
		if (workspace != null)
		{
			SourceFolder workspaceSource = findWorkspaceSource(workspace);
			given.add(workspaceSource.real());
			List<Path> workspaceWithheld = Stream.concat(removed.stream(), workspaceLeftOut.stream()).toList();
			places.addAll(findRepositoryPlaces(workspaceSource, workspaceWithheld, isAtOrBelowAny(workspaceWithheld),
				denied));
		}
		// A file can also be named by its path in the session's project, such as a key that only the session holds
		Path sessionProject = folder.resolve(PROJECT_DIRECTORY);
		Path realProject = RealPaths.resolve(sessionProject);
		SourceFolder ownProject = new SourceFolder(realProject,
			List.of(sessionProject.toAbsolutePath().normalize(), realProject), Set.of());
		// A file at a path that one source left out is the session's own only when no source supplied that very file to
		// the start
		Path initialProject = folder.resolve(INITIAL_PROJECT_DIRECTORY);
		List<Path> leftOut = Stream.concat(projectLeftOut.stream(), workspaceLeftOut.stream()).toList();
		Predicate<String> isRemoved = isAtOrBelowAny(removed);
		Predicate<String> isLeftOut = isAtOrBelowAny(leftOut);
		Predicate<String> isOwn = file -> isRemoved.test(file) ||
			(isLeftOut.test(file) && isAbsent(initialProject, file));
		// A denial at or below a left-out path that holds nothing has no file that could count
		List<Path> ownWithheld = Stream.concat(removed.stream(),
			leftOut.stream().filter(path -> Files.notExists(initialProject.resolve(path), NOFOLLOW_LINKS))).toList();
		places.addAll(findRepositoryPlaces(ownProject, ownWithheld, isOwn, denied));

		// The requester chose and sent the files of this request's inputs, such as a plugin copied from the project, so a
		// file of the repository with the same content says nothing about what the session was denied
		if (catDenials.requestInputs().isPresent())
			given.add(RealPaths.resolve(catDenials.requestInputs().get().toAbsolutePath()));

		// The session may have written its folder, so nothing there counts as content that it was given
		Path realFolder = RealPaths.resolve(folder.toAbsolutePath());
		List<Path> supplied = new ArrayList<>(List.of(initialProject));
		readable.stream().filter(path -> !path.startsWith(realFolder) && !realFolder.startsWith(path)).
			forEach(supplied::add);

		Set<Path> catTargets = new LinkedHashSet<>();
		for (Path path : catDenied)
			catTargets.add(RealPaths.resolve(path.toAbsolutePath()));
		for (Path path : denied)
			catTargets.remove(RealPaths.resolve(path.toAbsolutePath()));
		catTargets.removeAll(policyDenied);
		// The asking session's denials come first, so that a refusal names the folder that its sandbox denies and not a
		// file inside it that the resume names, which would show the asking session that the file exists
		List<Path> deniedContent = new ArrayList<>(policyDenied);
		for (Path path : denied)
		{
			if (!policyDenied.contains(RealPaths.resolve(path.toAbsolutePath())))
				deniedContent.add(path);
		}
		Map<Boolean, List<Path>> catContent = catDenied.stream().
			collect(Collectors.partitioningBy(catDenials.soleFolders()::contains));
		SessionRepositorySearch search = new SessionRepositorySearch(sessionProject, parentEnvironment, executables,
			Platform.current(), clock, SessionRepositorySearch.Limits.DEFAULT, (target, path) ->
			{
				if (catTargets.contains(target))
					return RealPaths.isInsideAny(path, given) || earlierLaunches.isHidden(target, path, opened);
				return earlierLaunches.isSettled(target, path, stillReadable);
			}, launchDenials.findRequesterReadable());
		SessionRepositorySearch.Findings findings;
		try
		{
			findings = search.find(places, deniedContent, catContent.get(false), catContent.get(true), supplied, isOwn);
		}
		catch (IOException e)
		{
			Path first = Stream.concat(deniedContent.stream(), catDenied.stream()).findFirst().orElseThrow();
			throw new SessionRefusedException("Cannot tell whether the session already holds " + first +
				", which the resume denies it reading: " + e.getMessage() + ". The session can be resumed once that is " +
				"repaired, or start a new session instead.", e);
		}
		if (!findings.uncompared().isEmpty())
			throw refuseUncompared(findings.uncompared().iterator().next());
		requireNoneDenied(findings.committed(), "holds it in a commit of its project's repository");
		requireNoneDenied(findings.staged(), "holds it staged in its project's repository");
		if (!findings.stored().isEmpty())
			throw refuseHeld(findings.stored().iterator().next(), "holds its content in its project's repository");
	}

	/**
	 * Reads the record of what every launch of a session so far denied it reading.
	 *
	 * @param control the nested session's control folder
	 * @return the record, or empty if there is no readable record
	 */
	private static Optional<DeniedReadRecord> readDeniedReads(Path control)
	{
		try
		{
			return DeniedReadRecord.parse(Files.readString(control.resolve(DENIED_READS_FILE)));
		}
		catch (IOException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Returns the places of a session project's repository at which a file of one source folder is one that a resume
	 * denies.
	 *
	 * @param source     the source folder
	 * @param withheld   the paths, relative to the source folder, at or below which a denial has no place to search
	 * @param isWithheld indicates whether the start withheld the file at a path in the repository from the session
	 * @param denied     the files and folders that the resume denies the session reading
	 * @return the places
	 * @throws IOException if a path cannot be resolved
	 */
	private static List<SessionRepositorySearch.Place> findRepositoryPlaces(SourceFolder source, List<Path> withheld,
		Predicate<String> isWithheld, Collection<Path> denied) throws IOException
	{
		Map<Path, Path> newlyDenied = new LinkedHashMap<>();
		addNewlyDenied(newlyDenied, source, withheld, denied);
		return newlyDenied.entrySet().stream().map(entry ->
			new SessionRepositorySearch.Place(PortablePaths.text(entry.getKey()), entry.getValue(), isWithheld)).
			toList();
	}

	/**
	 * Returns the test of whether a path in a repository is one of some places or lies below one.
	 *
	 * @param places the places
	 * @return the test, of a path with {@code /} between names, compared with letter case
	 */
	private static Predicate<String> isAtOrBelowAny(List<Path> places)
	{
		List<String> texts = places.stream().map(PortablePaths::text).toList();
		return file -> texts.stream().anyMatch(place -> SessionRepositorySearch.isAtOrBelow(file, place));
	}

	/**
	 * Indicates whether the session's start put nothing at a file's place in the session's project.
	 *
	 * @param initialProject the folder that holds the project as the start made it
	 * @param file           the file's path in the repository of the session's project
	 * @return {@code true} if there is nothing at the file's place; {@code false} if there is, or CAT cannot tell
	 */
	private static boolean isAbsent(Path initialProject, String file)
	{
		try
		{
			return Files.notExists(initialProject.resolve(file), NOFOLLOW_LINKS);
		}
		catch (InvalidPathException _)
		{
			// The session may have put a path into its repository that the platform cannot name. Passing the exception on
			// would repeat that path in the refusal, and CAT cannot tell that the start did not supply it, so it counts.
			return false;
		}
	}

	/**
	 * Refuses a resume if the session project's repository holds a file at a denied place.
	 *
	 * @param entries the files that the repository holds at denied places
	 * @param holds   how the session holds such a file, which completes "but the session "
	 * @throws SessionRefusedException if there is such a file
	 */
	private static void requireNoneDenied(Set<SessionRepositorySearch.HeldEntry> entries, String holds)
		throws SessionRefusedException
	{
		if (!entries.isEmpty())
			throw refuseHeld(entries.iterator().next().denied(), holds);
	}

	/**
	 * Collects the denied paths that lie inside a source folder and that the session's start did not withhold.
	 *
	 * @param newlyDenied receives each path relative to the source folder, with the denial as the launch names it
	 * @param source      the source folder
	 * @param withheld    the paths, relative to the source folder, that the session's start withheld
	 * @param deniedReads the files and folders that the resume denies the session reading
	 * @throws IOException if a path cannot be resolved
	 */
	private static void addNewlyDenied(Map<Path, Path> newlyDenied, SourceFolder source, List<Path> withheld,
		Collection<Path> deniedReads) throws IOException
	{
		for (Path denied : deniedReads)
		{
			for (Path form : List.of(denied.toAbsolutePath().normalize(), RealPaths.resolve(denied)))
			{
				Optional<Path> relative = source.findRelative(form);
				if (relative.isEmpty())
					continue;
				boolean isIgnored = source.isDenialIgnored(source.real().resolve(relative.get()));
				boolean isWithheldByStart = withheld.stream().anyMatch(relative.get()::startsWith);
				if (!isIgnored && !isWithheldByStart)
					newlyDenied.putIfAbsent(relative.get(), denied);
			}
		}
	}

	/**
	 * Refuses a resume whose copies hold Git data that may record a denied path.
	 *
	 * @param copies         the session's copies
	 * @param denied         the denial that a refusal names, as the launch names it
	 * @param deniedRelative each newly denied path, relative to a copy
	 * @throws SessionRefusedException if the copies hold such data, or cannot be searched
	 * @throws IOException             if a copy's real path cannot be found
	 */
	private static void requireNoGitData(List<Path> copies, Path denied, Set<Path> deniedRelative) throws IOException
	{
		Set<Path> gitData;
		try
		{
			List<SourceFolder> folders = new ArrayList<>();
			for (Path copy : copies)
			{
				// The copy's own repository is the session's, which CAT created empty
				Path real = copy.toRealPath();
				folders.add(new SourceFolder(real, List.of(real), Set.of(real.resolve(".git"))));
			}
			gitData = NestedGitData.find(folders, deniedRelative);
		}
		catch (IOException e)
		{
			throw refuseUnsearched(denied, e);
		}
		if (!gitData.isEmpty())
			throw refuseHeld(denied, "holds Git data at " + new TreeSet<>(gitData).first() + ", which may record it");
	}

	/**
	 * Refuses a resume whose copies hold a file or folder at a place that Git data in a source folder names as holding
	 * repository data, which may record a denied path. A source folder that no longer exists is not searched.
	 *
	 * @param sources        the folders that the session's copies were made from
	 * @param copies         the session's copies
	 * @param denied         the denial that a refusal names, as the launch names it
	 * @param deniedRelative each newly denied path, relative to a copy
	 * @throws SessionRefusedException if the copies hold such a file or folder, or a source folder cannot be searched
	 */
	private static void requireNoNamedData(List<SourceFolder> sources, List<Path> copies, Path denied,
		Set<Path> deniedRelative) throws IOException
	{
		List<SourceFolder> existing = sources.stream().filter(source -> Files.isDirectory(source.real())).toList();
		Set<Path> named;
		try
		{
			named = NestedGitData.findNamed(existing, deniedRelative);
		}
		catch (IOException e)
		{
			throw refuseUnsearched(denied, e);
		}
		for (Path path : new TreeSet<>(named))
		{
			for (SourceFolder source : existing)
			{
				if (!path.startsWith(source.real()) || source.isNeverCopied(path))
					continue;
				Path relative = source.real().relativize(path);
				for (Path copy : copies)
				{
					Path held = copy.resolve(relative);
					if (Files.exists(held, NOFOLLOW_LINKS))
						throw refuseHeld(denied, "holds Git data at " + held + ", which may record it");
				}
			}
		}
	}

	/**
	 * Describes why a session cannot be resumed with a denial.
	 *
	 * @param denied the denied path as the resume names it
	 * @param holds  what the session holds of it
	 * @return the refusal
	 */
	private static SessionRefusedException refuseHeld(Path denied, String holds)
	{
		return new SessionRefusedException("The resume denies the session reading " + denied + ", but the session " +
			holds + ". Start a new session instead of resuming this one.");
	}

	/**
	 * Describes why a session cannot be resumed with a denial of a file that the session that asks for the resume may not
	 * read, whose content CAT therefore does not look for.
	 *
	 * @param denied the denied path as the resume names it
	 * @return the refusal
	 */
	private static SessionRefusedException refuseUncompared(Path denied)
	{
		return new SessionRefusedException("The resume denies the session reading " + denied + ", which is or holds a " +
			"file that the session that asks for the resume may not read. CAT does not read such a file, so it cannot tell " +
			"whether the session already holds its content. Start a new session instead of resuming this one.");
	}

	/**
	 * Describes why a session cannot be resumed with a denial when what it holds cannot be searched.
	 *
	 * @param denied the denied path as the resume names it
	 * @param cause  why the search failed
	 * @return the refusal
	 */
	private static SessionRefusedException refuseUnsearched(Path denied, IOException cause)
	{
		return new SessionRefusedException("Cannot tell whether the session already holds " + denied +
			", which the resume denies it reading. Start a new session instead of resuming this one.", cause);
	}

	/**
	 * Returns the number of the last turn of a nested session that ended.
	 *
	 * @param nestedSession the nested session
	 * @return the turn's number, or {@code 0} if no turn ended
	 * @throws NullPointerException if {@code nestedSession} is null
	 * @throws IOException          if the manifest cannot be read
	 */
	public int turnNumber(NestedSession nestedSession) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		return readManifest(nestedSession).turnNumber();
	}

	/**
	 * Records the identifier that the nested session's harness gives its session, once the harness reports it. A nested
	 * session records one identifier: a later report of the same identifier keeps it.
	 *
	 * @param nestedSession    the owned nested session
	 * @param harnessSessionId the harness's identifier of the nested session's harness session
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harnessSessionId} does not match {@link #HARNESS_SESSION_ID}
	 * @throws IOException              if the nested session has ended, it recorded another identifier, or the manifest
	 *                                  cannot be persisted
	 */
	public void recordHarnessSession(NestedSession nestedSession, String harnessSessionId) throws IOException
	{
		synchronized (this)
		{
			requireThat(nestedSession, "nestedSession").isNotNull();
			requireThat(harnessSessionId, "harnessSessionId").matches(HARNESS_SESSION_ID);
			Manifest previous = readManifest(nestedSession);
			if (!previous.state().equals("running"))
				throw new IOException("Cannot record the harness session of a terminal nested session");
			if (previous.harnessSessionId() != null)
			{
				if (previous.harnessSessionId().equals(harnessSessionId))
					return;
				throw new IOException("The harness reported session " + harnessSessionId +
					", but the nested session continues session " + previous.harnessSessionId());
			}
			writeManifest(new Manifest(previous.harness(), previous.id(), previous.state(), previous.phase(),
				previous.harnessProcessState(), previous.ownerPid(), previous.ownerStart(), previous.harnessPid(),
				previous.harnessStart(), previous.createdAt(), harnessSessionId, previous.requestsUsed(),
				previous.artifactPath(),
				previous.projectPath(), previous.transport(), previous.harnessCommand(), previous.startedAt(),
				previous.turnNumber(), previous.exitCode(), previous.finishedAt(), previous.diagnostic(),
				previous.authentication()),
				nestedSession.directory());
		}
	}

	/**
	 * Returns the identifier that the nested session's harness gave its session.
	 *
	 * @param nestedSession the owned nested session
	 * @return the identifier, or empty if the harness has not reported it
	 * @throws NullPointerException if {@code nestedSession} is null
	 * @throws IOException          if the manifest is malformed or does not identify the nested session
	 */
	public Optional<String> harnessSessionId(NestedSession nestedSession) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		return Optional.ofNullable(readManifest(nestedSession).harnessSessionId());
	}

	/**
	 * Returns the identifier that the harness gave the session of the nested session in a directory, such as a slot's
	 * nested session that its requester's runner reads once the nested session has ended.
	 *
	 * @param directory the nested session's directory
	 * @return the identifier, or empty if the nested session has no manifest or the harness has not reported it
	 * @throws NullPointerException if {@code directory} is null
	 * @throws IOException          if the manifest is malformed or cannot be read
	 */
	public static Optional<String> harnessSessionId(Path directory) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		Path manifest = manifestFile(directory);
		if (!Files.isRegularFile(manifest, NOFOLLOW_LINKS))
			return Optional.empty();
		return Optional.ofNullable(readManifest(manifest).harnessSessionId());
	}

	/**
	 * Records how many of its session's session requests a running nested session has accepted, over every runner that
	 * served the nested session, so that a runner that resumes the nested session continues the count. The call may
	 * overlap this manager's other calls that update the nested session's manifest, and keeps what they record.
	 *
	 * @param nestedSession the owned nested session
	 * @param requestsUsed  how many requests the nested session has accepted
	 * @throws NullPointerException     if {@code nestedSession} is null
	 * @throws IllegalArgumentException if {@code requestsUsed} is negative
	 * @throws IOException              if the nested session has ended, or the manifest cannot be read or persisted
	 */
	public void recordRequestsUsed(NestedSession nestedSession, int requestsUsed) throws IOException
	{
		synchronized (this)
		{
			requireThat(nestedSession, "nestedSession").isNotNull();
			requireThat(requestsUsed, "requestsUsed").isNotNegative();
			Manifest previous = readManifest(nestedSession);
			if (!previous.state().equals("running"))
				throw new IOException("Cannot record the session requests of a terminal nested session");
			writeManifest(new Manifest(previous.harness(), previous.id(), previous.state(), previous.phase(),
				previous.harnessProcessState(), previous.ownerPid(), previous.ownerStart(), previous.harnessPid(),
				previous.harnessStart(), previous.createdAt(), previous.harnessSessionId(), requestsUsed,
				previous.artifactPath(), previous.projectPath(), previous.transport(), previous.harnessCommand(),
				previous.startedAt(), previous.turnNumber(), previous.exitCode(), previous.finishedAt(),
				previous.diagnostic(), previous.authentication()), nestedSession.directory());
		}
	}

	/**
	 * Returns how many of its session's session requests a nested session has accepted, over every runner that served the
	 * nested session.
	 *
	 * @param nestedSession the owned nested session
	 * @return the number of accepted requests
	 * @throws NullPointerException if {@code nestedSession} is null
	 * @throws IOException          if the manifest is malformed or does not identify the nested session
	 */
	public int requestsUsed(NestedSession nestedSession) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		return readManifest(nestedSession).requestsUsed();
	}

	/**
	 * Generates the identifier of a new nested session, which is unique across nested sessions started at different
	 * times.
	 *
	 * @param clock the clock that gives the time
	 * @return the identifier
	 * @throws NullPointerException if {@code clock} is null
	 */
	public static String newSlotId(Clock clock)
	{
		requireThat(clock, "clock").isNotNull();
		return Long.toUnsignedString(clock.millis(), 36) + "-" + Long.toUnsignedString(System.nanoTime(), 36);
	}

	/**
	 * Records non-secret metadata required to investigate an owned harness process.
	 *
	 * @param nestedSession the owned nested session
	 * @param artifact the complete harness artifact
	 * @param project the source project
	 * @param transport the persistent harness transport identifier
	 * @param command the harness command with any secret values redacted
	 * @throws IOException if the manifest cannot be persisted
	 */
	public void initialize(NestedSession nestedSession, Path artifact, Path project, String transport,
		List<String> command) throws IOException
	{
		initialize(nestedSession, artifact, project, transport, command, null);
	}

	/**
	 * Records non-secret metadata required to investigate an owned harness process, with the authentication that the
	 * harness uses, which names the source home and the copied parts but no secret.
	 *
	 * @param nestedSession  the owned nested session
	 * @param artifact       the complete harness artifact
	 * @param project        the source project
	 * @param transport      the persistent harness transport identifier
	 * @param command        the harness command with any secret values redacted
	 * @param authentication the authentication that the harness uses, or null if the runner records none
	 * @throws IOException if the manifest cannot be persisted
	 */
	public void initialize(NestedSession nestedSession, Path artifact, Path project, String transport,
		List<String> command, AuthenticationEvidence authentication) throws IOException
	{
		synchronized (this)
		{
			requireThat(nestedSession, "nestedSession").isNotNull();
			requireThat(artifact, "artifact").isNotNull();
			requireThat(project, "project").isNotNull();
			requireThat(transport, "transport").isNotBlank();
			requireThat(command, "command").isNotEmpty();
			Manifest previous = readManifest(nestedSession);
			if (!previous.state().equals("running"))
				throw new IOException("Cannot initialize a terminal nested session");
			String recorded = previous.authentication();
			if (authentication != null)
			{
				JsonMapper json = JsonMapper.builder().build();
				recorded = json.writer().without(SerializationFeature.INDENT_OUTPUT).
					writeValueAsString(authentication.toJson(json));
			}
			writeManifest(new Manifest(previous.harness(), previous.id(), previous.state(), previous.phase(),
				previous.harnessProcessState(),
				previous.ownerPid(),
				previous.ownerStart(), previous.harnessPid(), previous.harnessStart(), previous.createdAt(),
				previous.harnessSessionId(), previous.requestsUsed(),
				artifact.toAbsolutePath().normalize().toString(), project.toAbsolutePath().normalize().toString(), transport,
				redact(command), clock.instant(), previous.turnNumber(), previous.exitCode(), previous.finishedAt(),
				previous.diagnostic(), recorded), nestedSession.directory());
		}
	}

	/**
	 * Replaces the output file with persisted content and marks the owned nested session completed, which keeps it.
	 *
	 * @param nestedSession the owned nested session
	 * @param output the durable output path
	 * @param content the output content
	 * @throws IOException if output cannot be persisted
	 */
	public void complete(NestedSession nestedSession, Path output, String content) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(content, "content").isNotNull();
		Path parent = output.toAbsolutePath().normalize().getParent();
		if (parent == null)
			throw new IOException("Output path cannot be the filesystem root: " + output);
		Files.createDirectories(parent);
		writeAtomically(output, content);
		markCompleted(nestedSession);
	}

	/**
	 * Records that a nested session completed successfully before cleanup begins.
	 *
	 * @param nestedSession the owned nested session
	 * @throws IOException if the manifest cannot be persisted, or this process is
	 *   {@link ProcessTreeStop#stopping() stopping}, which leaves a running nested session unended
	 */
	public void markCompleted(NestedSession nestedSession) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		writeManifest(nestedSession, "completed", "");
	}

	/**
	 * Records that a started harness is waiting for its next request.
	 *
	 * @param nestedSession the owned nested session
	 * @throws IOException if the manifest cannot be persisted
	 */
	public void markIdle(NestedSession nestedSession) throws IOException
	{
		setPhase(nestedSession, "idle");
	}

	/**
	 * Records that the harness is processing a submitted request.
	 *
	 * @param nestedSession the owned nested session
	 * @throws IOException if the manifest cannot be persisted
	 */
	public void markWorking(NestedSession nestedSession) throws IOException
	{
		setPhase(nestedSession, "working");
	}

	/**
	 * Records the identity of the harness process owned by a live nested session.
	 *
	 * @param nestedSession the owned nested session
	 * @param harnessPid the positive harness process identifier
	 * @param harnessStart the harness process's {@link ProcessDescription#start() start}
	 * @throws NullPointerException if {@code nestedSession} or {@code harnessStart} are null
	 * @throws IllegalArgumentException if {@code harnessPid} is not positive, or {@code harnessStart} does not match
	 *   {@link ProcessDescription#START_PATTERN}
	 * @throws IOException if the manifest cannot be persisted
	 */
	public void recordHarnessProcess(NestedSession nestedSession, long harnessPid, String harnessStart) throws IOException
	{
		synchronized (this)
		{
			requireThat(nestedSession, "nestedSession").isNotNull();
			requireThat(harnessStart, "harnessStart").matches(ProcessDescription.START_PATTERN);
			requireThat(harnessPid, "harnessPid").isPositive();
			Manifest previous = readManifest(nestedSession);
			if (!previous.state().equals("running"))
				throw new IOException("Cannot record a harness process for a terminal nested session");
			if (previous.harnessProcessState() != HarnessProcessState.STARTING)
				throw new IOException("Cannot record a harness process unless launch is marked starting");
			writeManifest(new Manifest(previous.harness(), previous.id(), previous.state(), previous.phase(),
				HarnessProcessState.RECORDED,
				previous.ownerPid(),
				previous.ownerStart(), harnessPid, harnessStart, previous.createdAt(), previous.harnessSessionId(),
				previous.requestsUsed(),
				previous.artifactPath(),
				previous.projectPath(), previous.transport(), previous.harnessCommand(), previous.startedAt(),
				previous.turnNumber(), previous.exitCode(), previous.finishedAt(), previous.diagnostic(),
				previous.authentication()),
				nestedSession.directory());
		}
	}

	/**
	 * Persists that a harness spawn is about to begin.
	 *
	 * @param nestedSession the owned nested session
	 * @throws IOException if the nested session is terminal, already started, or the marker cannot be persisted
	 */
	public void markHarnessStarting(NestedSession nestedSession) throws IOException
	{
		synchronized (this)
		{
			requireThat(nestedSession, "nestedSession").isNotNull();
			Manifest previous = readManifest(nestedSession);
			if (!previous.state().equals("running") || previous.harnessProcessState() != HarnessProcessState.ABSENT)
				throw new IOException("Cannot begin harness launch from the current nested-session state: " +
					nestedSession.directory());
			writeManifest(withHarnessProcess(previous, HarnessProcessState.STARTING, null, null), nestedSession.directory());
		}
	}

	/**
	 * Persists that no harness process remains after a launch attempt.
	 *
	 * @param nestedSession the owned nested session
	 * @throws IOException if the launch state is not starting or the marker cannot be persisted
	 */
	public void recordNoHarnessProcess(NestedSession nestedSession) throws IOException
	{
		synchronized (this)
		{
			requireThat(nestedSession, "nestedSession").isNotNull();
			Manifest previous = readManifest(nestedSession);
			if (!previous.state().equals("running") || previous.harnessProcessState() != HarnessProcessState.STARTING)
				throw new IOException("Cannot clear harness launch state from the current nested-session state: " +
					nestedSession.directory());
			writeManifest(withHarnessProcess(previous, HarnessProcessState.ABSENT, null, null), nestedSession.directory());
		}
	}

	/**
	 * Returns a manifest with updated harness ownership.
	 *
	 * @param previous the previous manifest
	 * @param processState the durable launch state
	 * @param pid the harness process identifier, if recorded
	 * @param start the harness process start, if recorded
	 * @return the updated manifest
	 */
	private static Manifest withHarnessProcess(Manifest previous, HarnessProcessState processState, Long pid,
		String start)
	{
		return new Manifest(previous.harness(), previous.id(), previous.state(), previous.phase(), processState,
			previous.ownerPid(), previous.ownerStart(), pid, start, previous.createdAt(), previous.harnessSessionId(),
			previous.requestsUsed(),
			previous.artifactPath(),
			previous.projectPath(), previous.transport(), previous.harnessCommand(), previous.startedAt(),
			previous.turnNumber(), previous.exitCode(), previous.finishedAt(), previous.diagnostic(),
			previous.authentication());
	}

	/**
	 * Replaces the captured standard streams of a harness command for failed-session investigation.
	 *
	 * @param nestedSession the owned nested session
	 * @param commandName the generated command name
	 * @param standardOutput the captured standard output
	 * @param standardError the captured standard error
	 * @throws IOException if the owned artifact files cannot be persisted
	 */
	public void writeCommandOutput(NestedSession nestedSession, String commandName, String standardOutput,
		String standardError) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(commandName, "commandName").isNotBlank();
		requireThat(standardOutput, "standardOutput").isNotNull();
		requireThat(standardError, "standardError").isNotNull();
		if (!commandName.matches("[a-z0-9]+(?:-[a-z0-9]+)*"))
			throw new IllegalArgumentException("commandName must be a generated artifact name");
		Path artifacts = nestedSession.directory().resolve("artifacts");
		if (Files.isSymbolicLink(artifacts) || !Files.isDirectory(artifacts, NOFOLLOW_LINKS))
			throw new IOException("Session artifacts directory is not owned by this manager");
		writeAtomically(artifacts.resolve(commandName + ".stdout"), standardOutput);
		writeAtomically(artifacts.resolve(commandName + ".stderr"), standardError);
	}

	/**
	 * Records one harness turn's raw events and error stream for later investigation.
	 *
	 * @param nestedSession the owned nested session
	 * @param turnNumber the positive one-based turn number
	 * @param result the captured harness turn result
	 * @throws IOException if the owned turn artifacts cannot be persisted
	 */
	public void writeTurnOutput(NestedSession nestedSession, int turnNumber,
		HarnessProcessResult result) throws IOException
	{
		synchronized (this)
		{
			requireThat(nestedSession, "nestedSession").isNotNull();
			requireThat(result, "result").isNotNull();
			requireThat(turnNumber, "turnNumber").isPositive();
			Path artifacts = nestedSession.directory().resolve(ARTIFACTS_DIRECTORY);
			if (Files.isSymbolicLink(artifacts) || !Files.isDirectory(artifacts, NOFOLLOW_LINKS))
				throw new IOException("Session artifacts directory is not owned by this manager");
			String prefix = "turn-" + turnNumber;
			writeAtomically(artifacts.resolve(prefix + ".events"), result.standardOutput());
			writeAtomically(artifacts.resolve(prefix + ".stderr"), result.standardError());
			Manifest previous = readManifest(nestedSession);
			writeManifest(new Manifest(previous.harness(), previous.id(), previous.state(), previous.phase(),
				previous.harnessProcessState(), previous.ownerPid(), previous.ownerStart(), previous.harnessPid(),
				previous.harnessStart(), previous.createdAt(), previous.harnessSessionId(), previous.requestsUsed(),
				previous.artifactPath(), previous.projectPath(), previous.transport(), previous.harnessCommand(),
				previous.startedAt(), previous.turnNumber(), result.exitCode(), previous.finishedAt(), previous.diagnostic(),
				previous.authentication()),
				nestedSession.directory());
		}
	}

	/**
	 * Records a terminal harness outcome as the last ended turn, preserving an unfinished recovery checkpoint.
	 *
	 * @param nestedSession the owned nested session
	 * @param turnNumber the positive one-based turn number
	 * @throws IOException if the manifest cannot be persisted
	 */
	public void recordTurnEnded(NestedSession nestedSession, int turnNumber) throws IOException
	{
		synchronized (this)
		{
			requireThat(nestedSession, "nestedSession").isNotNull();
			requireThat(turnNumber, "turnNumber").isPositive();
			Manifest previous = readManifest(nestedSession);
			if (turnNumber < previous.turnNumber())
				throw new IOException("Cannot move the last ended turn backwards");
			writeManifest(new Manifest(previous.harness(), previous.id(), previous.state(), previous.phase(),
				previous.harnessProcessState(), previous.ownerPid(), previous.ownerStart(), previous.harnessPid(),
				previous.harnessStart(), previous.createdAt(), previous.harnessSessionId(), previous.requestsUsed(),
				previous.artifactPath(), previous.projectPath(), previous.transport(), previous.harnessCommand(),
				previous.startedAt(), turnNumber, previous.exitCode(), previous.finishedAt(), previous.diagnostic(),
				previous.authentication()),
				nestedSession.directory());
		}
	}

	/**
	 * Indicates whether this manager owns a broker slot that can retain a turn checkpoint.
	 *
	 * @return whether the nested session has a fixed broker slot
	 */
	boolean tracksTurnCheckpoints()
	{
		return hasFixedSlot();
	}

	/**
	 * Indicates whether every nested session that this manager creates has one identifier, the identifier of a broker
	 * slot, so that the folders on the way to its working folder hold only what the runner and the broker of that slot
	 * write.
	 *
	 * @return whether the manager has a fixed slot
	 */
	public boolean hasFixedSlot()
	{
		return fixedSlotId != null;
	}

	/**
	 * Records that a harness turn has started.
	 *
	 * @param nestedSession the owned nested session
	 * @param turnNumber the positive one-based turn number
	 * @throws IOException if the checkpoint cannot be persisted
	 */
	void recordTurnInProgress(NestedSession nestedSession, int turnNumber) throws IOException
	{
		synchronized (this)
		{
			requireThat(nestedSession, "nestedSession").isNotNull();
			requireThat(turnNumber, "turnNumber").isPositive();
			writeTurnCheckpoint(nestedSession, turnNumber, TURN_CHECKPOINT_IN_PROGRESS);
		}
	}

	/**
	 * Records the exact completed-turn response and makes its checkpoint ready for a later turn.
	 *
	 * @param nestedSession the owned nested session
	 * @param turnNumber the positive one-based turn number
	 * @param replyJson the serialized client response
	 * @throws IOException if the response or checkpoint cannot be persisted
	 */
	void recordTurnCompleted(NestedSession nestedSession, int turnNumber, String replyJson) throws IOException
	{
		synchronized (this)
		{
			requireThat(nestedSession, "nestedSession").isNotNull();
			requireThat(turnNumber, "turnNumber").isPositive();
			requireThat(replyJson, "replyJson").isNotNull();
			Path artifacts = nestedSession.directory().resolve(ARTIFACTS_DIRECTORY);
			if (Files.isSymbolicLink(artifacts) || !Files.isDirectory(artifacts, NOFOLLOW_LINKS))
				throw new IOException("Session artifacts directory is not owned by this manager");
			String replyFileName = TURN_REPLY_FILE_PREFIX + turnNumber + TURN_REPLY_FILE_SUFFIX;
			writeAtomically(artifacts.resolve(replyFileName), replyJson);
			writeTurnCheckpoint(nestedSession, turnNumber, TURN_CHECKPOINT_READY);
		}
	}

	/**
	 * Atomically replaces the nested session's turn checkpoint.
	 *
	 * @param nestedSession the owned nested session
	 * @param turnNumber the non-negative turn number
	 * @param state the checkpoint state
	 * @throws IOException if the checkpoint cannot be persisted
	 */
	private void writeTurnCheckpoint(NestedSession nestedSession, int turnNumber, String state) throws IOException
	{
		assert nestedSession != null;
		assert turnNumber >= 0;
		assert state != null;
		String checkpoint = "{\"format_version\":1,\"turn_number\":" + turnNumber + ",\"state\":\"" + state +
			"\"}";
		writeAtomically(nestedSession.directory().resolve(CONTROL_DIRECTORY).resolve(TURN_CHECKPOINT_FILE), checkpoint);
	}

	/**
	 * Appends one harness event while its turn remains active, making current progress inspectable before terminal output
	 * is available.
	 *
	 * @param nestedSession the owned nested session
	 * @param turnNumber the positive one-based turn number
	 * @param event one non-blank harness event line
	 * @throws IOException if the event cannot be persisted
	 */
	public void appendTurnEvent(NestedSession nestedSession, int turnNumber, String event) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(turnNumber, "turnNumber").isPositive();
		requireThat(event, "event").isNotBlank();
		Path artifacts = nestedSession.directory().resolve("artifacts");
		if (Files.isSymbolicLink(artifacts) || !Files.isDirectory(artifacts, NOFOLLOW_LINKS))
			throw new IOException("Session artifacts directory is not owned by this manager");
		if (!readManifest(nestedSession).state().equals("running"))
			throw new IOException("Cannot append an event to a terminal nested session");
		Files.writeString(artifacts.resolve("turn-" + turnNumber + ".events"), event + "\n", CREATE, APPEND);
	}

	/**
	 * Copies project files into an owned nested session without source Git metadata, the folders in which sessions of
	 * the source keep their state ({@code .cat/sessions}, {@code .claude/sessions} and {@code .codex/sessions}) or the
	 * placeholders that the sandbox lays over files that the session may not read. A symbolic link whose target stays
	 * inside the project stays a link with the same target; any other link stays a link too, to the real file or
	 * directory that it leads to, so that the nested session reaches its target as its parent does. The target is not
	 * copied. The nested session may write the target as its parent may, unless the launch names the target read-only,
	 * as {@link #outsideLinkTargets(Path)} lists the targets for the harness.
	 * <p>
	 * If {@link #skipGitignored(boolean)} is {@code true}, the copy also leaves out each file and folder that the source
	 * project's Git ignore rules ignore.
	 *
	 * @param source the source project directory
	 * @param nestedSession the owned nested session
	 * @throws IOException if the source is not a real directory, a symbolic link in it leads to a missing, unreadable or
	 *                     hidden target, copying fails, or Git cannot list the ignored files that the copy leaves
	 *                     out
	 */
	public void copyProject(Path source, NestedSession nestedSession) throws IOException
	{
		copyProject(source, nestedSession, RequestArchive.NULL_DEVICE);
	}

	/**
	 * Copies project files into an owned nested session without source Git metadata, the folders in which sessions of
	 * the source keep their state ({@code .cat/sessions}, {@code .claude/sessions} and {@code .codex/sessions}) or the
	 * placeholders that the sandbox lays over files that the session may not read. A symbolic link whose target stays
	 * inside the project stays a link with the same target. Any other link stays a link too, with the absolute real path
	 * of the file or directory that it leads to as its target, except a link that leaves the project only to come back
	 * to a file of it, whose target is the same file of the copy. The nested session therefore reaches an outside
	 * target as its parent does, and may write it as its parent may, unless the launch names it read-only, as
	 * {@link #outsideLinkTargets(Path)} lists the targets for the harness.
	 * <p>
	 * If {@link #skipGitignored(boolean)} is {@code true}, the copy also leaves out each file and folder that the source
	 * project's Git ignore rules ignore. A source project without a {@code .git} entry at its root has no ignore rules,
	 * so the copy keeps everything of it.
	 *
	 * @param source        the source project directory
	 * @param nestedSession the owned nested session
	 * @param nullDevice   the null device, which a sandbox mounts over each file that the session may not read; the
	 *                      copy leaves out each project file that is that device. Where it does not exist, as on Windows,
	 *                      the copy leaves out no file.
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the source is not a real directory, a symbolic link in it leads to a missing,
	 *                              unreadable or hidden target, to a directory that holds the project or the results
	 *                              folder, or to neither a file nor a directory, copying fails, or the source has a
	 *                              {@code .git} entry but Git cannot list its ignored files while
	 *                              {@link #skipGitignored(boolean)} is {@code true}
	 */
	public void copyProject(Path source, NestedSession nestedSession, Path nullDevice) throws IOException
	{
		copyProject(source, nestedSession, nullDevice, CopyDenials.NONE);
	}

	/**
	 * Copies project files into an owned nested session as {@link #copyProject(Path, NestedSession)} does, but without
	 * the files and directories of the project that the session must not read. Each denied path of {@code denials} inside
	 * the project is left out of the copy, with everything below it.
	 * <p>
	 * A launch that filters Git data, as {@link #findCopyDenials} decides, also leaves out every {@code .git} entry
	 * below a source folder, and every bare repository, which is a folder that holds {@code HEAD}, {@code objects} and
	 * {@code refs}. So a repository in a folder of the project reaches the session as its files, without its history. So
	 * is each folder inside a source folder that holds data of one of those repositories, or of a source folder's own
	 * repository: a Git folder that a {@code .git} file or link or a {@code commondir} file names, and a folder of Git
	 * objects that an {@code objects/info/alternates} file or a link names, however many of those files lead to it.
	 * <p>
	 * A folder of Git objects inside a source folder is left out too for what it holds, whether or not any Git data
	 * names it: packs or pack indexes in its {@code pack} folder, or loose objects in folders named with two
	 * hexadecimal digits.
	 * <p>
	 * Outside those folders, single files and links inside a source folder are left out as well: each file whose first
	 * 8 bytes are the header of a pack of format version 2 or 3, whatever its name, and each link that leads to such a
	 * file; and each file or link whose name, compared ignoring case, ends in a hyphen, 40 or 64 hexadecimal digits and
	 * {@code .pack} or {@code .idx}, is {@code tmp_obj_} and 6 characters, or is 38 or 62 hexadecimal digits. What such a
	 * link leads to inside a source folder is left out with it.
	 * <p>
	 * A Windows junction counts as a link. A launch that denies reading a path, inside a source folder or not, is
	 * refused at a junction below a source folder that the copy does not leave out. A hard link to a denied file is
	 * copied, as nothing tells it apart from another file.
	 *
	 * @param source        the source project directory
	 * @param nestedSession the owned nested session
	 * @param denials       what {@link #findCopyDenials} found for the launch
	 * @throws NullPointerException    if any argument is null
	 * @throws SessionRefusedException if the launch is refused at a junction
	 * @throws IOException             as {@link #copyProject(Path, NestedSession)} does
	 */
	public void copyProject(Path source, NestedSession nestedSession, CopyDenials denials) throws IOException
	{
		copyProject(source, nestedSession, RequestArchive.NULL_DEVICE, denials);
	}

	/**
	 * Copies project files into an owned nested session without the files that the copy leaves out.
	 *
	 * @param source        the source project directory
	 * @param nestedSession the owned nested session
	 * @param nullDevice    the device used for sandbox placeholders
	 * @param denials       what the copy leaves out
	 * @throws IOException if the project cannot be copied
	 */
	private void copyProject(Path source, NestedSession nestedSession, Path nullDevice, CopyDenials denials)
		throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(nullDevice, "nullDevice").isNotNull();
		Path normalized = source.toAbsolutePath().normalize();
		if (Files.isSymbolicLink(normalized) || !Files.isDirectory(normalized, NOFOLLOW_LINKS))
			throw new IOException("Project source is not a real directory");
		Path destination = nestedSession.directory().resolve(PROJECT_DIRECTORY);
		Path realProject = normalized.toRealPath();
		List<Path> sessionRoots = findSessionRoots(root.toRealPath());
		Set<Path> leftOut = listGitAndStateFolders(realProject);
		leftOut.addAll(sessionRoots);
		List<Path> denied = denials.findDeniedBelow(realProject);
		leftOut.addAll(denied);
		leftOut.addAll(denials.gitData());
		recordLeftOut(nestedSession, LEFT_OUT_PROJECT_FILE, realProject, denied);
		if (denials.filtersGitData())
		{
			Path control = Files.createDirectories(nestedSession.directory().resolve(CONTROL_DIRECTORY));
			Files.write(control.resolve(FILTERED_GIT_DATA_FILE), new byte[0]);
		}
		if (skipGitignored)
			leftOut.addAll(IgnoredProjectFiles.list(realProject));
		Map<Path, Path> links = new LinkedHashMap<>();
		Map<Path, Path> outsideLinks = new LinkedHashMap<>();
		ProjectTree.copy(normalized, nullDevice,
			leftOut::contains, denials.junctionPolicy(),
			new ProjectTree.Writer()
			{
				@Override
				public void directory(Path relative, Path directory) throws IOException
				{
					Files.createDirectories(destination.resolve(relative));
				}

				@Override
				public void file(Path relative, Path file) throws IOException
				{
					FileCopies.copy(file, destination.resolve(relative));
				}

				@Override
				public void link(Path relative, Path target) throws IOException
				{
					if (!target.isAbsolute())
					{
						links.put(destination.resolve(relative), target);
						return;
					}
					boolean holdsResults = sessionRoots.stream().anyMatch(folder -> folder.startsWith(target));
					if (holdsResults)
					{
						throw new IOException("The project's symbolic link " + relative + " points to " + target +
							", which holds the results folder");
					}
					outsideLinks.put(destination.resolve(relative), target);
				}
			});
		ProjectTree.createLinks(destination, "project", links, false);
		// The targets exist, so that a link to a directory is created as one on Windows
		for (Entry<Path, Path> link : outsideLinks.entrySet())
			Files.createSymbolicLink(link.getKey(), link.getValue());
	}

	/**
	 * Returns the real files and directories that the links of a nested session's project lead to outside it, which the
	 * nested session reaches as its caller does, unless the launch makes its links read-only. A link that leads
	 * nowhere is left out. A target that holds the project lies outside it too, so it is returned.
	 *
	 * @param project the nested session's project directory
	 * @return the targets, each real and absolute and none below another, in a stable order
	 * @throws NullPointerException if {@code project} is null
	 * @throws IOException          if the project cannot be listed
	 */
	public static List<Path> outsideLinkTargets(Path project) throws IOException
	{
		requireThat(project, "project").isNotNull();
		return outermost(findOutsideTargets(project));
	}

	/**
	 * Returns the targets of a nested session project's links that the nested session may be given when its caller's
	 * commands have a sandbox: the targets that {@link #outsideLinkTargets(Path)} returns, except that a target that
	 * {@link NestedSessionFolders#findRootOpenedBy(Path, Path)} finds to open the folders of other requested sessions is
	 * left out. A target below such a target is kept when it does not open them, as one inside {@code sessionFolder}
	 * does not.
	 *
	 * @param project       the nested session's project directory
	 * @param sessionFolder the nested session's own folder
	 * @return the targets, each real and absolute and none below another, in a stable order
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the project cannot be listed, or a symbolic link cannot be read
	 */
	public static List<Path> grantableOutsideLinkTargets(Path project, Path sessionFolder) throws IOException
	{
		requireThat(project, "project").isNotNull();
		requireThat(sessionFolder, "sessionFolder").isNotNull();
		Path ownFolder = sessionFolder.toAbsolutePath();
		SortedSet<Path> grantable = new TreeSet<>();
		for (Path target : findOutsideTargets(project))
		{
			if (NestedSessionFolders.findRootOpenedBy(target, ownFolder).isEmpty())
				grantable.add(target);
		}
		return outermost(grantable);
	}

	/**
	 * Returns the targets of a nested session project's links that the nested session may be given: each one that lies
	 * inside no path that its launch hides from it, and that also lies in its own folder, lies in a re-allowance of
	 * {@code bound}, or lies inside no read denial of {@code bound}. A target that only holds a hidden or denied path is
	 * one of them, as the denial stays in force inside it.
	 *
	 * @param linkTargets       the absolute targets
	 * @param bound             the policy that bounds the nested session's
	 * @param sessionFolder     the nested session's own folder, which stays readable whatever {@code bound} denies around
	 *                          it
	 * @param launchDeniedReads the absolute paths that the launch itself hides from the nested session, which neither the
	 *                          session's folder nor a re-allowance of {@code bound} opens to a link
	 * @return the targets, in the order of {@code linkTargets}
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	public static List<Path> readableLinkTargets(List<Path> linkTargets, ParentPolicy bound, Path sessionFolder,
		List<Path> launchDeniedReads) throws IOException
	{
		requireThat(linkTargets, "linkTargets").isNotNull();
		requireThat(bound, "bound").isNotNull();
		requireThat(sessionFolder, "sessionFolder").isNotNull();
		requireThat(launchDeniedReads, "launchDeniedReads").isNotNull();
		List<Path> reopened = new ArrayList<>(bound.readReallowances());
		reopened.add(sessionFolder.toAbsolutePath().normalize());
		List<Path> readable = RealPaths.resolveAll(reopened);
		List<Path> denied = RealPaths.resolveAll(bound.readDenials());
		List<Path> hidden = RealPaths.resolveAll(launchDeniedReads);
		List<Path> targets = new ArrayList<>();
		for (Path linkTarget : linkTargets)
		{
			Path resolved = RealPaths.resolve(linkTarget);
			boolean isHidden = RealPaths.isInsideAny(resolved, hidden);
			boolean isAllowed = RealPaths.isInsideAny(resolved, readable) || !RealPaths.isInsideAny(resolved, denied);
			if (!isHidden && isAllowed)
				targets.add(linkTarget);
		}
		return targets;
	}

	/**
	 * Returns the real files and directories that the links of a project lead to outside it.
	 *
	 * @param project the project directory
	 * @return the targets, each real and absolute; empty if {@code project} is not a directory
	 * @throws IOException if the project cannot be listed
	 */
	private static SortedSet<Path> findOutsideTargets(Path project) throws IOException
	{
		SortedSet<Path> targets = new TreeSet<>();
		if (!Files.isDirectory(project, NOFOLLOW_LINKS))
			return targets;
		Path realProject = project.toRealPath();
		Files.walkFileTree(project, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				if (!attributes.isSymbolicLink())
					return CONTINUE;
				Path target;
				try
				{
					target = file.toRealPath();
				}
				catch (IOException _)
				{
					// A link that leads nowhere gives the session nothing to reach
					return CONTINUE;
				}
				if (!target.startsWith(realProject))
					targets.add(target);
				return CONTINUE;
			}
		});
		return targets;
	}

	/**
	 * Returns the paths that lie below no other one of them.
	 *
	 * @param paths real absolute paths, in their order
	 * @return those paths, in the same order
	 */
	private static List<Path> outermost(SortedSet<Path> paths)
	{
		List<Path> result = new ArrayList<>();
		for (Path path : paths)
		{
			if (result.isEmpty() || !path.startsWith(result.getLast()))
				result.add(path);
		}
		return result;
	}

	/**
	 * Copies workspace files into the project of an owned nested session, on top of the files that {@link
	 * #copyProject(Path, NestedSession)} copied. Existing project paths are preserved. An outside path cannot be
	 * written without the caller's policy. Workspace links keep their relative targets. Files that the sandbox has
	 * replaced with placeholders are left out.
	 *
	 * @param source the directory that holds the workspace files at their paths relative to the project root
	 * @param nestedSession the owned nested session
	 * @throws IOException if the source is not a real directory, holds an entry named {@code .git} at its top level in
	 *   any letter case, contains a symbolic-link directory, contains a link whose target is absolute or lies outside
	 *   the project, a workspace file's path exists in the project already, or copying fails
	 */
	public void copyWorkspace(Path source, NestedSession nestedSession) throws IOException
	{
		copyWorkspace(source, nestedSession, RequestArchive.NULL_DEVICE);
	}

	/**
	 * Copies workspace files into a nested session using the caller's policy for paths outside the project.
	 * A workspace file can replace the contents of a regular file reached through an outside link when the caller
	 * may write that file and the launch permits writes through outside links.
	 *
	 * @param source        the directory that holds the workspace files
	 * @param nestedSession the owned nested session
	 * @param caller        the caller's policy, or {@code null} if no policy authorizes outside writes
	 * @param readOnlyLinks whether outside link targets are read-only for this launch
	 * @throws IOException if the source holds an entry named {@code .git} at its top level in any letter case, or the
	 *   workspace cannot be copied
	 */
	public void copyWorkspace(Path source, NestedSession nestedSession, ParentPolicy caller, boolean readOnlyLinks)
		throws IOException
	{
		copyWorkspace(source, nestedSession, caller, readOnlyLinks, CopyDenials.NONE);
	}

	/**
	 * Copies workspace files into a nested session as {@link #copyWorkspace(Path, NestedSession, ParentPolicy, boolean)}
	 * does, but without the workspace files that the session must not read. Each denied path of {@code denials} inside
	 * the workspace is left out of the copy, a folder with everything below it, so that its content is written neither
	 * into the project nor through one of the project's links. The Git data that
	 * {@link #copyProject(Path, NestedSession, CopyDenials)} describes is left out too. A workspace link that leads to
	 * a left-out file is copied and leads nowhere. A launch that denies reading a path is refused at a junction below
	 * the workspace that the copy does not leave out.
	 *
	 * @param source        the directory that holds the workspace files
	 * @param nestedSession the owned nested session
	 * @param caller        the caller's policy, or {@code null} if no policy authorizes outside writes
	 * @param readOnlyLinks whether outside link targets are read-only for this launch
	 * @param denials       what {@link #findCopyDenials} found for the launch
	 * @throws NullPointerException    if {@code source}, {@code nestedSession} or {@code denials} are null
	 * @throws SessionRefusedException if the launch is refused at a junction
	 * @throws IOException             if the source holds an entry named {@code .git} at its top level in any letter
	 *                                 case, or the workspace cannot be copied
	 */
	public void copyWorkspace(Path source, NestedSession nestedSession, ParentPolicy caller, boolean readOnlyLinks,
		CopyDenials denials) throws IOException
	{
		copyWorkspace(source, nestedSession, RequestArchive.NULL_DEVICE, caller, readOnlyLinks, denials);
	}

	/**
	 * Copies workspace files into the project of an owned nested session, on top of the files that {@link
	 * #copyProject(Path, NestedSession, Path)} copied, as {@link #copyWorkspace(Path, NestedSession)} does.
	 *
	 * @param source        the directory that holds the workspace files at their paths relative to the project root
	 * @param nestedSession the owned nested session
	 * @param nullDevice    the null device, which a sandbox mounts over each file that the session may not read; the
	 *                      copy leaves out each workspace file that is that device. Where it does not exist, as on
	 *                      Windows, the copy leaves out no file.
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the source is not a real directory, holds an entry named {@code .git} at its top
	 *                              level in any letter case, contains a symbolic-link directory, contains a link whose
	 *                              target is absolute or lies outside the project, a workspace file's path exists in the
	 *                              project already, or copying fails
	 */
	public void copyWorkspace(Path source, NestedSession nestedSession, Path nullDevice) throws IOException
	{
		copyWorkspace(source, nestedSession, nullDevice, null, true, CopyDenials.NONE);
	}

	/**
	 * Plans the overlay before making changes. A denied entry must leave the outside files and directories as they
	 * were before the overlay. Mutations use the resolved paths checked against the caller's policy.
	 *
	 * @param source        the workspace to overlay
	 * @param nestedSession the owned nested session
	 * @param nullDevice    the device used for sandbox placeholders
	 * @param caller        the caller's policy, or {@code null} when unavailable
	 * @param readOnlyLinks whether the launch denies all outside link writes
	 * @param denials       what the overlay leaves out
	 * @throws IOException if the overlay cannot be applied
	 */
	private void copyWorkspace(Path source, NestedSession nestedSession, Path nullDevice, ParentPolicy caller,
		boolean readOnlyLinks, CopyDenials denials) throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(nullDevice, "nullDevice").isNotNull();
		Path normalized = source.toAbsolutePath().normalize();
		if (Files.isSymbolicLink(normalized) || !Files.isDirectory(normalized, NOFOLLOW_LINKS))
			throw new IOException("Workspace source is not a real directory");
		Optional<Path> gitEntry = HarnessProjectRepository.findGitEntry(normalized);
		if (gitEntry.isPresent())
		{
			throw new IOException("CAT creates the session project's Git repository itself, but the workspace holds " +
				gitEntry.get() + ". Remove or rename that entry, then launch again.");
		}
		Path destination = nestedSession.directory().resolve(PROJECT_DIRECTORY).toAbsolutePath().normalize();
		Path realDestination = destination.toRealPath();
		Path realWorkspace = normalized.toRealPath();
		List<Path> denied = denials.findDeniedBelow(realWorkspace);
		recordLeftOut(nestedSession, LEFT_OUT_WORKSPACE_FILE, realWorkspace, denied);
		Set<Path> leftOut = new HashSet<>(denied);
		leftOut.addAll(denials.gitData());
		List<WorkspaceMutation> mutations = new ArrayList<>();
		List<WorkspaceFileUpdate> updates = new ArrayList<>();
		Set<Path> missingDirectories = new HashSet<>();
		Files.walkFileTree(normalized, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
				throws IOException
			{
				if (Files.isSymbolicLink(directory))
					throw new IOException("Workspace files contain a symbolic-link directory");
				if (leftOut.contains(realWorkspace.resolve(normalized.relativize(directory))))
					return SKIP_SUBTREE;
				denials.junctionPolicy().requireAllowed(normalized, directory, attributes);
				Path target = destination.resolve(normalized.relativize(directory));
				Path resolved = RealPaths.resolve(target);
				if (Files.isSymbolicLink(target) &&
					(resolved.startsWith(realDestination) || !Files.isDirectory(resolved, NOFOLLOW_LINKS)))
				{
					throw new IOException("The project holds a symbolic link where a workspace directory goes: " + target);
				}
				if (Files.isDirectory(resolved, NOFOLLOW_LINKS) || !missingDirectories.add(resolved))
					return CONTINUE;
				requireUnoccupiedWorkspacePath(resolved);
				requireWorkspaceWrite(resolved, realDestination, caller, readOnlyLinks);
				requireWorkspaceWrite(resolved.getParent(), realDestination, caller, readOnlyLinks);
				mutations.add(() -> Files.createDirectory(resolved));
				return CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
				throws IOException
			{
				boolean isLeftOut = leftOut.contains(realWorkspace.resolve(normalized.relativize(file)));
				if (isLeftOut || SandboxPlaceholders.isAbsent(file, attributes, nullDevice))
					return CONTINUE;
				denials.junctionPolicy().requireAllowed(normalized, file, attributes);
				Path copy = destination.resolve(normalized.relativize(file));
				Path parent = RealPaths.resolve(copy.getParent());
				Path target = parent.resolve(copy.getFileName());
				if (attributes.isSymbolicLink())
				{
					Path link = Files.readSymbolicLink(file);
					if (link.isAbsolute() || !copy.getParent().resolve(link).normalize().startsWith(destination))
					{
						throw new IOException("The workspace file " + normalized.relativize(file) + " is a symbolic link " +
							"to " + link + ", which lies outside the project");
					}
					// The link's relative target is read where the link is, so below a link that leaves the project it
					// would lead somewhere else than the workspace's author meant
					if (!parent.startsWith(realDestination))
					{
						throw new IOException("The workspace file " + normalized.relativize(file) + " is a symbolic link " +
							"below a link to a directory outside the project");
					}
				}
				boolean targetIsLink = Files.isSymbolicLink(target);
				boolean regularOutsideTarget = !target.startsWith(realDestination) &&
					Files.isRegularFile(target, NOFOLLOW_LINKS);
				if (attributes.isRegularFile() && (targetIsLink || regularOutsideTarget))
				{
					Path resolved = target;
					if (targetIsLink)
						resolved = target.toRealPath();
					if (resolved.startsWith(realDestination) || !Files.isRegularFile(resolved, NOFOLLOW_LINKS))
						throw new FileAlreadyExistsException(target.toString());
					requireWorkspaceWrite(resolved, realDestination, caller, readOnlyLinks);
					if (!Files.isSameFile(file, resolved))
						updates.add(new WorkspaceFileUpdate(file, resolved));
					return CONTINUE;
				}
				requireUnoccupiedWorkspacePath(target);
				requireWorkspaceWrite(target, realDestination, caller, readOnlyLinks);
				requireWorkspaceWrite(parent, realDestination, caller, readOnlyLinks);
				mutations.add(() -> Files.copy(file, target, NOFOLLOW_LINKS));
				return CONTINUE;
			}
		});
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			List<WorkspaceFileUpdate> prepared = List.of();
			if (!updates.isEmpty())
			{
				Path payloads = cleanup.add(Files.createTempDirectory(
					nestedSession.directory().resolve(CONTROL_DIRECTORY), "workspace-payloads-"));
				prepared = captureWorkspacePayloads(payloads, updates);
			}
			for (WorkspaceMutation mutation : mutations)
				mutation.apply();
			for (WorkspaceFileUpdate update : prepared)
				overwriteWorkspaceTarget(update.source(), update.target());
		}
	}

	/**
	 * Records the denied paths that the copy of a source folder leaves out, so that a resume does not take what the
	 * session holds at those places for the source's files. Writes nothing if the copy leaves none out.
	 *
	 * @param nestedSession the nested session
	 * @param file          the name of the record in the session's control folder
	 * @param source        the real path of the source folder
	 * @param denied        the real paths, inside the source folder, that the copy leaves out
	 * @throws IOException if the record cannot be written
	 */
	private void recordLeftOut(NestedSession nestedSession, String file, Path source, List<Path> denied)
		throws IOException
	{
		if (denied.isEmpty())
			return;
		Path control = Files.createDirectories(nestedSession.directory().resolve(CONTROL_DIRECTORY));
		writePathRecord(control.resolve(file),
			denied.stream().map(path -> PortablePaths.text(source.relativize(path))).toList());
	}

	/**
	 * Checks that a workspace overlay may add a path without changing an existing entry.
	 *
	 * @param path the resolved path
	 * @throws IOException if the path exists or cannot be checked
	 */
	private static void requireUnoccupiedWorkspacePath(Path path) throws IOException
	{
		if (!Files.notExists(path, NOFOLLOW_LINKS))
			throw new FileAlreadyExistsException(path.toString());
	}

	/**
	 * Checks a path that the overlay would change. Creation checks the parent directory separately.
	 *
	 * @param path          the resolved path
	 * @param project       the resolved project directory
	 * @param caller        the caller's policy, or {@code null} when unavailable
	 * @param readOnlyLinks whether outside link targets are read-only
	 * @throws IOException if the caller cannot write the path
	 */
	private static void requireWorkspaceWrite(Path path, Path project, ParentPolicy caller, boolean readOnlyLinks)
		throws IOException
	{
		if (!path.startsWith(project) && (readOnlyLinks || caller == null || !caller.mayWrite(path)))
			throw new AccessDeniedException(path.toString(), null, "The workspace cannot write this outside link target");
	}

	/**
	 * Captures the supplied bytes before any target changes. A target can also be the input of another workspace
	 * update, and each update uses the input that the caller supplied at the start of the copy.
	 *
	 * @param directory the private scratch directory
	 * @param updates   the authorized in-place updates
	 * @return the same updates with captured inputs
	 * @throws IOException if an input cannot be captured
	 */
	private static List<WorkspaceFileUpdate> captureWorkspacePayloads(Path directory, List<WorkspaceFileUpdate> updates)
		throws IOException
	{
		List<WorkspaceFileUpdate> prepared = new ArrayList<>(updates.size());
		for (WorkspaceFileUpdate update : updates)
		{
			Path payload = directory.resolve(Integer.toString(prepared.size()));
			try (InputStream input = Files.newInputStream(update.source(), NOFOLLOW_LINKS))
			{
				Files.copy(input, payload);
			}
			prepared.add(new WorkspaceFileUpdate(payload, update.target()));
		}
		return prepared;
	}

	/**
	 * Updates a regular file reached through a project link. It retains the file and its directory entry because the
	 * caller may have a grant to the file alone.
	 *
	 * @param source the workspace file
	 * @param target the resolved target
	 * @throws IOException if the target cannot be updated
	 */
	private static void overwriteWorkspaceTarget(Path source, Path target) throws IOException
	{
		if (!Files.isRegularFile(target, NOFOLLOW_LINKS))
			throw new IOException("The outside workspace target is no longer a regular file: " + target);
		try (InputStream input = Files.newInputStream(source, NOFOLLOW_LINKS);
			OutputStream output = Files.newOutputStream(target, WRITE, TRUNCATE_EXISTING, NOFOLLOW_LINKS))
		{
			input.transferTo(output);
		}
	}

	/**
	 * What a nested session must meet before a runner takes it over to continue its harness session.
	 */
	@FunctionalInterface
	public interface ResumeRequirement
	{
		/**
		 * Refuses a nested session that does not meet the requirement.
		 *
		 * @param nestedSession the nested session, which no other runner can change during this method
		 * @throws IOException if the nested session does not meet the requirement, or cannot be checked
		 */
		void require(NestedSession nestedSession) throws IOException;
	}

	/**
	 * Decides whether a file or link of a session's copy is one that a resume newly denies.
	 */
	@FunctionalInterface
	private interface CopyPlaceTest
	{
		/**
		 * Indicates whether an entry of a copy is newly denied.
		 *
		 * @param relative the entry's path, relative to the copy
		 * @return {@code true} if it is newly denied
		 * @throws IOException if a symbolic link in a path cannot be read
		 */
		boolean isDenied(Path relative) throws IOException;
	}

	/**
	 * A workspace file and the existing outside file that it replaces in place.
	 *
	 * @param source the supplied or captured input
	 * @param target the resolved outside file
	 */
	private record WorkspaceFileUpdate(Path source, Path target)
	{
	}

	/**
	 * An overlay operation validated before any overlay entries are written.
	 */
	@FunctionalInterface
	private interface WorkspaceMutation
	{
		/**
		 * Applies the mutation.
		 *
		 * @throws IOException if the filesystem operation fails
		 */
		void apply() throws IOException;
	}

	/**
	 * Returns the existing files and directories under the results folder that a harness session must not read: all of
	 * them except the files and directories that the session uses, their contents, and the directories that contain
	 * them. The session therefore cannot read another nested session, the workspace files of any nested session, or the
	 * runner's records of its own nested session. A file or directory that is created after this method returns, such as
	 * the directory of a nested session that starts later, is not included.
	 *
	 * @param accessible the files and directories that the session reads or writes; those outside the results folder
	 *   are ignored
	 * @return the paths to deny, none of which contains another
	 * @throws NullPointerException if {@code accessible} is null
	 * @throws IOException if a directory cannot be listed
	 */
	public List<Path> deniedReads(List<Path> accessible) throws IOException
	{
		return deniedReads(root, accessible);
	}

	/**
	 * Returns the existing files and directories under a directory that a harness session must not read: all of them
	 * except the files and directories that the session uses, their contents, and the directories that contain them. A
	 * file or directory that is created after this method returns is not included.
	 *
	 * @param directory  an absolute, normalized directory
	 * @param accessible the files and directories that the session reads or writes; those outside {@code directory}
	 *   are ignored
	 * @return the paths to deny, none of which contains another, or an empty list if {@code directory} is not a
	 *   directory
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a directory cannot be listed
	 */
	public static List<Path> deniedReads(Path directory, List<Path> accessible) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(accessible, "accessible").isNotNull();
		List<Path> kept = new ArrayList<>();
		for (Path path : accessible)
		{
			Path normalized = path.toAbsolutePath().normalize();
			if (normalized.startsWith(directory))
				kept.add(normalized);
		}
		List<Path> denied = new ArrayList<>();
		if (Files.isDirectory(directory, NOFOLLOW_LINKS))
			addDeniedReads(directory, kept, denied);
		return denied;
	}

	/**
	 * Indicates whether a directory contains any of several paths.
	 *
	 * @param directory an absolute, normalized directory
	 * @param paths     the paths
	 * @return {@code true} if a path, once made absolute and normalized, lies at or under {@code directory}
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static boolean containsAny(Path directory, List<Path> paths)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(paths, "paths").isNotNull();
		for (Path path : paths)
		{
			if (path.toAbsolutePath().normalize().startsWith(directory))
				return true;
		}
		return false;
	}

	/**
	 * Adds the entries of a directory that a session must not read.
	 *
	 * @param directory a directory that contains an accessible path
	 * @param accessible the absolute, normalized paths that the session reads or writes
	 * @param denied the paths to deny, to which the entries are added
	 * @throws IOException if the directory cannot be listed
	 */
	private static void addDeniedReads(Path directory, List<Path> accessible, List<Path> denied) throws IOException
	{
		try (Stream<Path> entries = Files.list(directory))
		{
			for (Path entry : entries.sorted().toList())
			{
				if (accessible.contains(entry))
					continue;
				boolean containsAccessible = false;
				for (Path path : accessible)
				{
					if (path.startsWith(entry))
					{
						containsAccessible = true;
						break;
					}
				}
				if (containsAccessible && Files.isDirectory(entry, NOFOLLOW_LINKS))
					addDeniedReads(entry, accessible, denied);
				else
					denied.add(entry);
			}
		}
	}

	/**
	 * Copies the project of an owned nested session to its {@code initial-project} directory, so that the project's files
	 * can be compared with the files as they were before the harness changed them.
	 *
	 * @param nestedSession the owned nested session
	 * @throws IOException if copying fails
	 */
	public void snapshotProject(NestedSession nestedSession) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		Path source = nestedSession.directory().resolve(PROJECT_DIRECTORY);
		Path destination = nestedSession.directory().resolve(INITIAL_PROJECT_DIRECTORY);
		Files.walkFileTree(source, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
				throws IOException
			{
				Files.createDirectory(destination.resolve(source.relativize(directory)));
				return CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
				throws IOException
			{
				Files.copy(file, destination.resolve(source.relativize(file)), COPY_ATTRIBUTES, NOFOLLOW_LINKS);
				return CONTINUE;
			}
		});
	}

	/**
	 * Finds the copies that the project of an owned nested session holds of files of the folders that it was copied
	 * from. A file that lies in one of the folders, whatever path names it, has a copy if the session's project holds an
	 * entry at the same path relative to the project. A file that lies in the folder that one of them is itself a copy
	 * of, as {@link #withFolderOrigins(Map)} names it, has a copy there in the same way, and one in that folder too.
	 *
	 * @param nestedSession the owned nested session
	 * @param sourceFolders the folders that the session's project was copied from, such as its project and workspace; a
	 *                      folder that no longer exists, as a resumed session's may, has none
	 * @param files         the files and directories whose copies to find; a path that leads to nothing, and a whole
	 *                      source folder, have none
	 * @return the real paths of the copies, each once
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a folder, a file or a copy cannot be resolved
	 */
	public List<Path> findProjectCopies(NestedSession nestedSession, List<Path> sourceFolders, List<Path> files)
		throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(sourceFolders, "sourceFolders").isNotNull();
		requireThat(files, "files").isNotNull();
		Path project = nestedSession.directory().resolve(PROJECT_DIRECTORY);
		Set<Path> copies = new LinkedHashSet<>();
		for (Path file : files)
		{
			if (!Files.exists(file))
				continue;
			Path target = file.toRealPath();
			for (Path folder : sourceFolders)
			{
				if (Files.isDirectory(folder))
					addCopy(copies, folder.toRealPath(), target, project);
				Path original = folderOrigins.get(folder);
				if (original != null && Files.isDirectory(original))
				{
					Path root = original.toRealPath();
					addCopy(copies, root, target, project);
					addCopy(copies, root, target, folder);
				}
			}
		}
		return List.copyOf(copies);
	}

	/**
	 * Adds the copy that a folder holds of a file of another folder, if the file lies in the other folder and the folder
	 * holds an entry at the same relative path.
	 *
	 * @param copies the copies found so far
	 * @param root   the real path of the folder that the file may lie in
	 * @param target the file's real path
	 * @param copied the folder that was copied from {@code root}
	 * @throws IOException if the copy cannot be resolved
	 */
	private static void addCopy(Set<Path> copies, Path root, Path target, Path copied) throws IOException
	{
		boolean liesInFolder = target.startsWith(root) && !target.equals(root);
		if (!liesInFolder)
			return;
		Path copy = copied.resolve(root.relativize(target));
		if (Files.exists(copy))
			copies.add(copy.toRealPath());
	}

	/**
	 * Removes from an owned nested session its copies of files and folders that the session needs no copy of, such as its
	 * login's files, which it takes from the folder that holds them. A copy is an entry of the session's project, and of
	 * the copy that {@link #snapshotProject(NestedSession)} made of it, at the path that the file or folder has in one of
	 * the folders that the project was copied from. The copy of a folder includes everything that it holds, whether or
	 * not the folder that it was copied from still holds it. Those folders are {@code sourceFolders}, their origins as
	 * {@link #withFolderOrigins(Map)} names them, and the project that the nested session records from its latest launch,
	 * so that a resume that runs in another folder still finds the copies. A file need not exist any more.
	 * <p>
	 * Once the session's project has been snapshotted, only an entry that the snapshot holds is removed: a file that the
	 * session made at such a path stays, and so does each folder that holds it. Only entries inside the session's two
	 * copies are removed, so the files themselves and copies in other folders stay.
	 *
	 * @param nestedSession the owned nested session
	 * @param sourceFolders the folders that the session's project was copied from, such as its project and workspace; a
	 *                      folder that no longer exists, as a resumed session's may, names no copy
	 * @param files         the files and folders whose copies to remove; a whole source folder has none
	 * @param keptFiles     files whose copies stay, even where one is also a copy of one of {@code files}; a file in the
	 *                      session's project stays itself
	 * @return the regular files that this method removed from the session's project, each relative to it
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the manifest cannot be read, or a folder, a file or a copy cannot be resolved or
	 *                              removed
	 */
	public List<Path> removeProjectCopies(NestedSession nestedSession, List<Path> sourceFolders, List<Path> files,
		List<Path> keptFiles) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(sourceFolders, "sourceFolders").isNotNull();
		requireThat(files, "files").isNotNull();
		requireThat(keptFiles, "keptFiles").isNotNull();
		Path project = nestedSession.directory().resolve(PROJECT_DIRECTORY).toRealPath();
		List<Path> folders = new ArrayList<>(sourceFolders);
		String recordedProject = readManifest(nestedSession).projectPath();
		if (!recordedProject.isEmpty())
			folders.add(Path.of(recordedProject));

		Set<Path> keptNames = findCopyNames(folders, keptFiles);
		for (Path file : keptFiles)
		{
			if (Files.exists(file))
				addName(keptNames, project, file.toRealPath());
		}
		Set<Path> names = findCopyNames(folders, files);

		Path snapshot = nestedSession.directory().resolve(INITIAL_PROJECT_DIRECTORY);
		if (Files.isDirectory(snapshot))
		{
			Path snapshotRoot = snapshot.toRealPath();
			// The snapshot says which entries of a folder the session received
			Set<Path> received = addFolderContent(snapshotRoot, names);
			received.removeAll(keptNames);
			received.removeIf(name -> !Files.exists(snapshotRoot.resolve(name)));
			// The project first: the snapshot says which of its entries to remove, until both are gone
			List<Path> removed = removeEntries(project, received, keptNames);
			removeEntries(snapshotRoot, received, keptNames);
			return removed;
		}
		Set<Path> copied = addFolderContent(project, names);
		copied.removeAll(keptNames);
		return removeEntries(project, copied, keptNames);
	}

	/**
	 * Returns relative paths of entries together with the path of everything that a folder among those entries holds, the
	 * content of a folder before the folder, so that removing the entries in this order empties a folder before it
	 * removes it. A folder that its links lead out of the root adds nothing.
	 *
	 * @param root  the real path of the folder that holds the entries
	 * @param names the relative paths of the entries
	 * @return the relative paths, in a set that the caller may change
	 * @throws IOException if a folder cannot be resolved or listed
	 */
	private static Set<Path> addFolderContent(Path root, Set<Path> names) throws IOException
	{
		Set<Path> result = new LinkedHashSet<>();
		for (Path name : names)
		{
			Path entry = root.resolve(name);
			if (!Files.isDirectory(entry))
			{
				result.add(name);
				continue;
			}
			Path folder = entry.toRealPath();
			boolean liesInRoot = folder.startsWith(root) && !folder.equals(root);
			if (!liesInRoot)
				continue;
			try (Stream<Path> content = Files.walk(folder))
			{
				content.sorted(Comparator.reverseOrder()).forEach(path -> result.add(root.relativize(path)));
			}
		}
		return result;
	}

	/**
	 * Finds the paths, relative to a session's project, that its copies of files have: the path that each file has in a
	 * folder that the project was copied from, or in that folder's origin.
	 *
	 * @param sourceFolders the folders that the project was copied from
	 * @param files         the files
	 * @return the relative paths, in a set that the caller may change
	 * @throws IOException if a folder or a file cannot be resolved
	 */
	private Set<Path> findCopyNames(List<Path> sourceFolders, List<Path> files) throws IOException
	{
		Set<Path> names = new LinkedHashSet<>();
		for (Path file : files)
		{
			Path target = RealPaths.resolve(file.toAbsolutePath());
			for (Path folder : sourceFolders)
			{
				if (Files.isDirectory(folder))
					addName(names, folder.toRealPath(), target);
				Path original = folderOrigins.get(folder);
				if (original != null && Files.isDirectory(original))
					addName(names, original.toRealPath(), target);
			}
		}
		return names;
	}

	/**
	 * Adds the path that a file has in a folder, if the file lies in the folder.
	 *
	 * @param names  the relative paths found so far
	 * @param root   the real path of the folder
	 * @param target the file's resolved path
	 */
	private static void addName(Set<Path> names, Path root, Path target)
	{
		boolean liesInFolder = target.startsWith(root) && !target.equals(root);
		if (liesInFolder)
			names.add(root.relativize(target));
	}

	/**
	 * Removes a folder's entries at relative paths. An entry that its links lead out of the folder, or to a kept path,
	 * stays, as does a folder that still holds an entry when its turn comes.
	 *
	 * @param root      the real path of the folder
	 * @param names     the relative paths of the entries to remove
	 * @param keptNames the relative paths of the entries that stay
	 * @return the regular files that this method removed, each relative to {@code root}; a file that a link led to is
	 *         named by the link's path and by its own
	 * @throws IOException if an entry cannot be resolved or removed
	 */
	private static List<Path> removeEntries(Path root, Set<Path> names, Set<Path> keptNames) throws IOException
	{
		List<Path> removed = new ArrayList<>();
		for (Path name : names)
		{
			Path entry = root.resolve(name);
			if (!Files.exists(entry))
				continue;
			Path copy = entry.toRealPath();
			boolean isRemovable = copy.startsWith(root) && !keptNames.contains(root.relativize(copy));
			if (isRemovable)
			{
				boolean isFile = Files.isRegularFile(copy);
				// Windows refuses to delete a file whose read-only attribute the copy took over
				PortableFiles.clearReadOnly(copy);
				try
				{
					Files.delete(copy);
				}
				catch (DirectoryNotEmptyException _)
				{
					// The folder holds an entry that stays
				}
				if (isFile)
				{
					removed.add(name);
					Path target = root.relativize(copy);
					if (!target.equals(name))
						removed.add(target);
				}
			}
		}
		return removed;
	}

	/**
	 * Records the files whose copies the start of an owned nested session removed from its project, so that
	 * {@link #requireDeniedNotInRepository} does not take what the session has since committed or staged at such a place
	 * for a file that the session received. Call it when a session starts, and not when it resumes.
	 *
	 * @param nestedSession the owned nested session
	 * @param removedFiles  the files that {@link #removeProjectCopies} removed from the session's project, each relative
	 *                      to it
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the record cannot be written
	 */
	public void recordRemovedAtStart(NestedSession nestedSession, List<Path> removedFiles) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(removedFiles, "removedFiles").isNotNull();

		Path control = Files.createDirectories(nestedSession.directory().resolve(CONTROL_DIRECTORY));
		writePathRecord(control.resolve(REMOVED_AT_START_FILE),
			removedFiles.stream().map(PortablePaths::text).distinct().toList());
	}

	/**
	 * Records what the start of an owned nested session denies it reading, so that {@link #requireDeniedNotInRepository}
	 * searches only for what a resume denies beyond that. Call it when a session starts, before the session's harness
	 * reads anything. Each later launch calls {@link #narrowRecordedDenials} instead.
	 *
	 * @param nestedSession   the owned nested session
	 * @param denied          the files and folders that the start denies the session reading whether or not a file is
	 *                        there, apart from those that only CAT's options name
	 * @param deniedIfPresent the files and folders that the start denies the session reading only if a file or folder is
	 *                        there
	 * @param catDenied       the files and folders that only CAT's options name and that the start keeps the session from
	 *                        reading
	 * @param openedPaths     the files and folders that the start lets the session read even below a folder that it
	 *                        denies, such as its own folder and its evidence
	 * @param reallowed       the files and folders that the sandbox of the session which asks for the start allows below
	 *                        a folder that it denies
	 * @param enforcesReads   {@code true} if the session's commands cannot read what the start denies
	 * @throws NullPointerException if any argument is null or a collection contains null
	 * @throws IOException          if a path cannot be resolved or the record cannot be written
	 */
	public void recordDeniedAtStart(NestedSession nestedSession, Collection<Path> denied,
		Collection<Path> deniedIfPresent, Collection<Path> catDenied, Collection<Path> openedPaths,
		Collection<Path> reallowed, boolean enforcesReads) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(denied, "denied").isNotNull();
		requireThat(deniedIfPresent, "deniedIfPresent").isNotNull();
		requireThat(catDenied, "catDenied").isNotNull();
		requireThat(openedPaths, "openedPaths").isNotNull();
		requireThat(reallowed, "reallowed").isNotNull();

		writeDeniedReads(nestedSession,
			DeniedReadRecord.of(denied, deniedIfPresent, catDenied, openedPaths, reallowed, enforcesReads));
	}

	/**
	 * Narrows the record of what an owned nested session has been denied reading to what a launch that continues the
	 * session denies it too. Call it when a session resumes, after {@link #requireDeniedNotInRepository} accepts the
	 * resume and before the session's harness reads anything. A session without a readable record keeps none.
	 *
	 * @param nestedSession   the owned nested session
	 * @param denied          the files and folders that the launch denies the session reading whether or not a file is
	 *                        there, apart from those that only CAT's options name
	 * @param deniedIfPresent the files and folders that the launch denies the session reading only if a file or folder
	 *                        is there
	 * @param catDenied       the files and folders that only CAT's options name and that the launch keeps the session
	 *                        from reading
	 * @param openedPaths     the files and folders that the launch lets the session read even below a folder that it
	 *                        denies, such as its own folder and its evidence
	 * @param reallowed       the files and folders that the sandbox of the session which asks for the launch allows
	 *                        below a folder that it denies
	 * @param enforcesReads   {@code true} if the session's commands cannot read what the launch denies
	 * @throws NullPointerException if any argument is null or a collection contains null
	 * @throws IOException          if a path cannot be resolved or the record cannot be written
	 */
	public void narrowRecordedDenials(NestedSession nestedSession, Collection<Path> denied,
		Collection<Path> deniedIfPresent, Collection<Path> catDenied, Collection<Path> openedPaths,
		Collection<Path> reallowed, boolean enforcesReads) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(denied, "denied").isNotNull();
		requireThat(deniedIfPresent, "deniedIfPresent").isNotNull();
		requireThat(catDenied, "catDenied").isNotNull();
		requireThat(openedPaths, "openedPaths").isNotNull();
		requireThat(reallowed, "reallowed").isNotNull();

		Optional<DeniedReadRecord> recorded = readDeniedReads(nestedSession.directory().resolve(CONTROL_DIRECTORY));
		if (recorded.isEmpty())
			return;
		DeniedReadRecord launch = DeniedReadRecord.of(denied, deniedIfPresent, catDenied, openedPaths, reallowed,
			enforcesReads);
		writeDeniedReads(nestedSession, recorded.get().narrowedBy(launch));
	}

	/**
	 * Replaces a session's record of what it has been denied reading.
	 *
	 * @param nestedSession the owned nested session
	 * @param record        the record
	 * @throws IOException if the record cannot be written
	 */
	private void writeDeniedReads(NestedSession nestedSession, DeniedReadRecord record) throws IOException
	{
		Path control = Files.createDirectories(nestedSession.directory().resolve(CONTROL_DIRECTORY));
		writeAtomically(control.resolve(DENIED_READS_FILE), record.toJson());
	}

	/**
	 * Adds files that an owned nested session's commands must not read to the nested session's record of them, and
	 * returns every file that the record names and that exists. A runner calls this at every launch, so that a resumed
	 * session keeps the denial of a file that the resume itself does not find, such as a copy of a key that has since
	 * been removed.
	 *
	 * @param nestedSession the owned nested session
	 * @param files         the files that this launch found
	 * @return the real paths of the files that the record names and that exist, each once, in the order in which the
	 *         record first named them
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a file of {@code files} does not exist, or the record cannot be read or written or
	 *                              is not one that this method writes
	 */
	public List<Path> recordHiddenFiles(NestedSession nestedSession, List<Path> files) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(files, "files").isNotNull();
		Path folder = nestedSession.directory().toRealPath();
		Path record = folder.resolve(CONTROL_DIRECTORY).resolve(HIDDEN_FILES_FILE);
		Set<String> paths = readPathRecord(record, "hidden files");
		for (Path file : files)
			paths.add(PortablePaths.text(folder.relativize(file.toRealPath())));

		writePathRecord(record, paths);

		List<Path> hidden = new ArrayList<>();
		for (String path : paths)
		{
			Path file = folder.resolve(path).normalize();
			if (Files.exists(file))
				hidden.add(file);
		}
		return List.copyOf(hidden);
	}

	/**
	 * Records a failed nested session without deleting its diagnostics.
	 *
	 * @param nestedSession the owned nested session
	 * @param diagnostic the non-secret failure diagnostic
	 * @throws IOException if the manifest cannot be persisted, or this process is
	 *   {@link ProcessTreeStop#stopping() stopping}, which leaves a running nested session unended
	 */
	public void fail(NestedSession nestedSession, String diagnostic) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireThat(diagnostic, "diagnostic").isNotBlank();
		writeManifest(nestedSession, "failed", diagnostic);
	}

	/**
	 * Deletes an explicitly selected owned nested session.
	 *
	 * @param nestedSession the owned nested session
	 * @throws SessionRefusedException if a startup permit's slot holds a link in place of the harness folder
	 * @throws IOException             if the nested session is outside this manager's root or cannot be deleted
	 */
	public void deleteSession(NestedSession nestedSession) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		Path directory = nestedSession.directory().toAbsolutePath().normalize();
		if (!isSessionFolder(nestedSession.harness(), directory) ||
			!Files.isRegularFile(manifestFile(directory), NOFOLLOW_LINKS))
		{
			throw new IOException("Nested session is not owned by this manager");
		}
		readManifest(nestedSession);
		try (NestedSessionLock lock = acquireLock(nestedSession))
		{
			if (!lock.isHeld())
				throw new IOException("Unable to acquire nested-session lock");
			Manifest manifest = readManifest(nestedSession);
			if (manifest.state().equals("running") && isOwnerAlive(manifest))
				throw new IOException("Nested session is still owned by a live process: " + nestedSession.id());
			if (manifest.harnessProcessState() == HarnessProcessState.STARTING)
				throw new IOException("Cannot delete a nested session while its harness launch state is unknown: " +
					nestedSession.id());
			if (isHarnessProcessAlive(manifest))
			{
				terminateHarnessProcess(manifest);
				if (isHarnessProcessAlive(manifest))
					throw new IOException("Harness process remains alive; refusing to delete nested session: " +
						nestedSession.id());
			}
			deleteSessionFolder(directory);
		}
		// A link to the harness's folder, and the folder that it leads to, are the user's to remove
		Path harnessEntry = root.resolve(nestedSession.harness()).normalize();
		if (!Files.isSymbolicLink(harnessEntry))
			deleteIfEmpty(harnessEntry);
		deleteIfEmpty(root);
	}

	/**
	 * Removes disposable isolated runtime state after a receipt retained the project, harness events, and raw response.
	 *
	 * @param nestedSession the completed retained nested session
	 * @throws SessionRefusedException if a startup permit's slot holds a link in place of the harness folder
	 * @throws IOException             if the nested session is not terminal or its disposable state cannot be removed
	 */
	public void pruneRuntime(NestedSession nestedSession) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		requireNoPlantedLink(nestedSession.harness());
		Manifest manifest = readManifest(nestedSession);
		if (manifest.state().equals("running"))
			throw new IOException("Cannot prune a running nested session");
		if (manifest.harnessProcessState() == HarnessProcessState.STARTING || isHarnessProcessAlive(manifest))
			throw new IOException("Cannot prune runtime while the harness process may remain: " + nestedSession.id());
		for (String directory : List.of("home", "claude"))
		{
			Path candidate = nestedSession.directory().resolve(directory);
			if (Files.exists(candidate))
				delete(candidate);
		}
	}

	/**
	 * Removes disposable runtime state from every terminal nested session owned by one harness root. Entries whose names
	 * are neither slot IDs nor session identifiers are not nested sessions and stay as they are, such as the {@code
	 * .claude} directories that a harness sandbox creates in the directories above its working directory. A session
	 * folder that has no manifest stays as it is too: a requester's copy of a requested session's nested session has none
	 * until the session ends, or ever if the session was stopped, and a nested session that was being created or deleted
	 * at that moment has none either.
	 *
	 * @param harness the owning harness name
	 * @throws SessionRefusedException if a startup permit's slot holds a link in place of the harness folder
	 * @throws IOException             if a manifest is malformed or disposable state cannot be removed
	 */
	public void pruneTerminalRuntimes(String harness) throws IOException
	{
		requireThat(harness, "harness").isNotBlank();
		Path harnessRoot = harnessFolder(harness);
		if (Files.notExists(harnessRoot))
			return;
		if (Files.isSymbolicLink(harnessRoot) || !Files.isDirectory(harnessRoot, NOFOLLOW_LINKS))
			throw new IOException("Harness root is not an owned directory: " + harnessRoot);
		try (Stream<Path> entries = Files.list(harnessRoot))
		{
			for (Path entry : entries.toList())
			{
				if (!HARNESS_SESSION_ID.matcher(entry.getFileName().toString()).matches())
					continue;
				if (Files.isSymbolicLink(entry) || !Files.isDirectory(entry, NOFOLLOW_LINKS))
					throw new IOException("Nested session is not an owned directory: " + entry);
				NestedSession nestedSession = new NestedSession(harness, entry.getFileName().toString(), entry);
				try
				{
					if (!readManifest(nestedSession).state().equals("running"))
						pruneRuntime(nestedSession);
				}
				catch (NoSuchFileException _)
				{
					// The nested session has no manifest, or lost it while this loop ran: it belongs to no terminal nested
					// session to prune
				}
			}
		}
	}

	/**
	 * Acquires the exclusive lock for one validated owned nested session.
	 *
	 * @param nestedSession the owned nested session
	 * @return the acquired nested-session lock
	 * @throws SessionRefusedException if a startup permit's slot holds a link in place of the harness folder
	 * @throws IOException             if the nested session is outside this manager's root, unknown, or active
	 */
	public NestedSessionLock acquireLock(NestedSession nestedSession) throws IOException
	{
		requireThat(nestedSession, "nestedSession").isNotNull();
		Path directory = nestedSession.directory().toAbsolutePath().normalize();
		if (!isSessionFolder(nestedSession.harness(), directory))
			throw new IOException("Nested session is not owned by this manager");
		Path lock = directory.resolve(".lock");
		if (!Files.isRegularFile(lock, NOFOLLOW_LINKS))
			throw new IOException("Nested session is missing its lock file");
		return NestedSessionLock.acquire(fileLocks, lock);
	}

	/**
	 * Deletes stale CAT-owned nested sessions older than the retention period when no owner holds their lock.
	 *
	 * @param retention the positive retention period
	 * @throws IOException if session folders cannot be inspected or deleted
	 */
	public void deleteStaleSessions(Duration retention) throws IOException
	{
		requireThat(retention, "retention").isNotNull();
		requireThat(retention, "retention").isGreaterThan(Duration.ZERO);
		if (!Files.isDirectory(root, NOFOLLOW_LINKS))
			return;
		try (Stream<Path> harnesses = Files.list(root))
		{
			for (Path harness : harnesses.filter(Files::isDirectory).toList())
			{
				String harnessName = harness.getFileName().toString();
				Path harnessDirectory = harnessFolder(harnessName);
				// A link that harnessFolder() does not follow holds no session that this manager owns
				if (Files.isSymbolicLink(harnessDirectory))
					continue;
				try (Stream<Path> sessionFolders = Files.list(harnessDirectory))
				{
					for (Path sessionFolder : sessionFolders.filter(path -> Files.isDirectory(path, NOFOLLOW_LINKS)).toList())
					{
						Path manifest = manifestFile(sessionFolder);
						if (!Files.isRegularFile(manifest, NOFOLLOW_LINKS))
							continue;
						Manifest parsed = readManifest(manifest);
						if (!parsed.harness().equals(harnessName) || !parsed.id().equals(sessionFolder.getFileName().toString()))
							throw new IOException("Session manifest does not match its directory: " + manifest);
						NestedSession ownedSession = new NestedSession(harnessName, sessionFolder.getFileName().toString(),
							sessionFolder);
						if (parsed.state().equals("running"))
						{
							if (isOwnerAlive(parsed))
								continue;
							if (!markAbandonedSessionFailed(ownedSession))
								continue;
							// Retain the just-recorded diagnostic for the full terminal retention period.
							continue;
						}
						if (parsed.harnessProcessState() == HarnessProcessState.STARTING)
							throw new IOException("Cannot delete a terminal nested session with an uncertain harness " +
								"launch: " + manifest);
						if (isHarnessProcessAlive(parsed))
						{
							terminateHarnessProcess(parsed);
							if (isHarnessProcessAlive(parsed))
								continue;
						}
						Instant reference = parsed.finishedAt();
						if (reference.plus(retention).isAfter(clock.instant()))
							continue;
						try (NestedSessionLock lock = acquireLock(ownedSession))
						{
							if (lock.isHeld())
								deleteSessionFolder(sessionFolder);
						}
						catch (IOException e)
						{
							if (!isActiveSession(e))
								throw e;
						}
					}
				}
			}
		}
	}

	/**
	 * Marks an unlocked nested session failed when its owner ended without recording a terminal result.
	 *
	 * @param nestedSession the owned nested session whose recorded owner is no longer alive
	 * @return {@code true} if the nested session was made terminal, or {@code false} if it is still active or unavailable
	 * @throws IOException if the manifest cannot be read, the harness process cannot be stopped, or terminal state cannot
	 *     be persisted
	 */
	private boolean markAbandonedSessionFailed(NestedSession nestedSession) throws IOException
	{
		synchronized (this)
		{
			assert nestedSession != null;
			try (NestedSessionLock lock = acquireLock(nestedSession))
			{
				if (!lock.isHeld())
					return false;
				Manifest manifest = readManifest(nestedSession);
				if (!manifest.state().equals("running"))
					return true;
				if (isOwnerAlive(manifest))
					return false;
				if (isHarnessProcessAlive(manifest))
				{
					terminateHarnessProcess(manifest);
					if (isHarnessProcessAlive(manifest))
						return false;
				}
				if (manifest.harnessProcessState() == HarnessProcessState.STARTING)
					throw new IOException("Cannot abandon nested session while harness launch state is unknown: " +
					nestedSession.directory());
				writeManifest(new Manifest(manifest.harness(), manifest.id(), "failed", "failed",
					manifest.harnessProcessState(), manifest.ownerPid(),
					manifest.ownerStart(), manifest.harnessPid(), manifest.harnessStart(), manifest.createdAt(),
					manifest.harnessSessionId(), manifest.requestsUsed(),
					manifest.artifactPath(), manifest.projectPath(), manifest.transport(), manifest.harnessCommand(),
					manifest.startedAt(), manifest.turnNumber(), manifest.exitCode(), clock.instant(),
					"Runner process ended without recording a terminal result",
					manifest.authentication()), nestedSession.directory());
				return true;
			}
			catch (IOException e)
			{
				if (isActiveSession(e))
					return false;
				throw e;
			}
		}
	}

	/**
	 * Restricts a session folder to its owner on POSIX filesystems.
	 *
	 * @param directory the owned session folder
	 * @throws IOException if permissions cannot be set on a POSIX filesystem
	 */
	private static void setOwnerOnlyDirectoryPermissions(Path directory) throws IOException
	{
		assert directory != null;
		if (directory.getFileSystem().supportedFileAttributeViews().contains("posix"))
		{
			Files.setPosixFilePermissions(directory, Set.of(OWNER_READ, OWNER_WRITE, OWNER_EXECUTE));
		}
	}

	/**
	 * Replaces a non-secret session manifest.
	 *
	 * @param nestedSession the owned nested session
	 * @param state the terminal or active state
	 * @param diagnostic the optional non-secret diagnostic
	 * @throws IOException if the manifest cannot be persisted, or {@code state} ends a running nested session while this
	 *   process is {@link ProcessTreeStop#stopping() stopping}
	 */
	private void writeManifest(NestedSession nestedSession, String state, String diagnostic) throws IOException
	{
		synchronized (this)
		{
			assert nestedSession != null;
			assert state != null;
			assert diagnostic != null;
			Manifest previous = readManifest(nestedSession);
			Instant finishedAt = null;
			if (!state.equals("running"))
			{
				// A runner that is being stopped did not see its nested session end, so the nested session's harness session
				// can continue
				if (ProcessTreeStop.stopping() && previous.state().equals("running"))
					throw new IOException("The runner is stopping, so nested session " + nestedSession.id() + " records no end");
				finishedAt = clock.instant();
			}
			writeManifest(new Manifest(nestedSession.harness(), nestedSession.id(), state, state,
				previous.harnessProcessState(), previous.ownerPid(), previous.ownerStart(),
				previous.harnessPid(), previous.harnessStart(), previous.createdAt(), previous.harnessSessionId(),
				previous.requestsUsed(),
				previous.artifactPath(),
				previous.projectPath(), previous.transport(), previous.harnessCommand(), previous.startedAt(),
				previous.turnNumber(), previous.exitCode(), finishedAt, diagnostic,
				previous.authentication()), nestedSession.directory());
		}
	}

	/**
	 * Replaces the active phase of a non-terminal nested session.
	 *
	 * @param nestedSession the owned nested session
	 * @param phase the active phase
	 * @throws IOException if the manifest cannot be persisted
	 */
	private void setPhase(NestedSession nestedSession, String phase) throws IOException
	{
		synchronized (this)
		{
			assert nestedSession != null;
			assert phase != null;
			Manifest previous = readManifest(nestedSession);
			if (!previous.state().equals("running"))
				throw new IOException("Cannot update the phase of a terminal nested session");
			writeManifest(new Manifest(previous.harness(), previous.id(), previous.state(), phase,
				previous.harnessProcessState(), previous.ownerPid(),
				previous.ownerStart(), previous.harnessPid(), previous.harnessStart(), previous.createdAt(),
				previous.harnessSessionId(), previous.requestsUsed(),
				previous.artifactPath(), previous.projectPath(), previous.transport(), previous.harnessCommand(),
				previous.startedAt(), previous.turnNumber(), previous.exitCode(), previous.finishedAt(),
				previous.diagnostic(), previous.authentication()), nestedSession.directory());
		}
	}

	/**
	 * Replaces one structured non-secret manifest. A terminal manifest also removes the nested session's login copies: a
	 * nested session becomes terminal only after its harness has stopped, and a nested session kept after that holds no
	 * login.
	 *
	 * @param manifest the manifest to write
	 * @param directory the owned session folder
	 * @throws IOException if the manifest cannot be persisted or a login copy cannot be removed
	 */
	private void writeManifest(Manifest manifest, Path directory) throws IOException
	{
		assert manifest != null;
		assert directory != null;
		String content = "{\n  \"schema_version\": 6,\n  \"cat_version\": \"" + PluginInfo.CAT_VERSION +
			"\",\n  \"harness\": \"" + manifest.harness() + "\",\n  \"id\": \"" + manifest.id() +
			"\",\n  \"state\": \"" + manifest.state() + "\",\n  \"phase\": \"" + manifest.phase() +
			"\",\n  \"owner_pid\": " + manifest.ownerPid() +
			",\n  \"owner_started_at\": " + nullableString(manifest.ownerStart()) +
			",\n  \"harness_process_state\": \"" + manifest.harnessProcessState().serialized() +
			"\",\n  \"harness_pid\": " +
			nullableNumber(manifest.harnessPid()) + ",\n  \"harness_started_at\": " +
			nullableString(manifest.harnessStart()) + ",\n  \"created_at\": \"" + manifest.createdAt() +
			"\",\n  \"harness_session_id\": " + nullableString(manifest.harnessSessionId()) +
			",\n  \"requests_used\": " + manifest.requestsUsed() +
			",\n  \"artifact_path\": \"" + escape(manifest.artifactPath()) + "\",\n  \"project_path\": \"" +
			escape(manifest.projectPath()) + "\",\n  \"transport\": \"" + escape(manifest.transport()) +
			"\",\n  \"harness_command\": \"" + escape(manifest.harnessCommand()) + "\",\n  \"started_at\": " +
			nullableString(manifest.startedAt()) + ",\n  \"turn_number\": " + manifest.turnNumber() +
			",\n  \"exit_code\": " + nullableNumber(manifest.exitCode()) + ",\n  \"finished_at\": " +
			nullableString(manifest.finishedAt()) + ",\n  \"diagnostic\": \"" +
			escape(manifest.diagnostic()) + "\"" + authenticationField(manifest.authentication()) + "\n}\n";
		writeAtomically(manifestFile(directory), content);
		if (!manifest.state().equals("running"))
			HarnessCredentials.removeLoginCopies(directory);
	}

	/**
	 * Returns the manifest's field that records the authentication that a nested session's harness uses.
	 *
	 * @param authentication the compact JSON object of the authentication, or null if the runner records none
	 * @return the field, preceded by the comma that ends the field before it, or an empty string if
	 *   {@code authentication} is null
	 */
	private static String authenticationField(String authentication)
	{
		if (authentication == null)
			return "";
		return ",\n  \"" + AuthenticationEvidence.FIELD + "\": " + authentication;
	}

	/**
	 * Reads and validates one owned manifest.
	 *
	 * @param nestedSession the expected owned nested session
	 * @return the validated manifest
	 * @throws IOException if the manifest is malformed or does not identify the nested session
	 */
	private static Manifest readManifest(NestedSession nestedSession) throws IOException
	{
		assert nestedSession != null;
		Manifest manifest = readManifest(manifestFile(nestedSession.directory()));
		if (!manifest.harness().equals(nestedSession.harness()) || !manifest.id().equals(nestedSession.id()))
			throw new IOException("Session manifest does not identify the owned nested session");
		return manifest;
	}

	/**
	 * Reads a record of relative paths, as {@link #writePathRecord(Path, Collection)} writes it.
	 *
	 * @param record  the record's file
	 * @param subject what the record names, for a failure's message
	 * @return the paths, in the record's order, or an empty list if the file does not exist
	 * @throws IOException if the file cannot be read or is not such a record
	 */
	private static List<Path> readRecordedPaths(Path record, String subject) throws IOException
	{
		return readPathRecord(record, subject).stream().map(Path::of).toList();
	}

	/**
	 * Reads a record of paths, as {@link #writePathRecord(Path, Collection)} writes it.
	 *
	 * @param record  the record's file
	 * @param subject what the record names, for a failure's message
	 * @return the paths, in the record's order, or an empty set if the file does not exist
	 * @throws IOException if the file cannot be read or is not such a record
	 */
	private static Set<String> readPathRecord(Path record, String subject) throws IOException
	{
		Set<String> paths = new LinkedHashSet<>();
		if (Files.notExists(record))
			return paths;
		JsonNode content;
		try
		{
			content = JsonMapper.builder().build().readTree(Files.readString(record));
		}
		catch (JacksonException e)
		{
			throw new IOException("The record of " + subject + " is not JSON: " + record, e);
		}

		JsonNode version = content.path("format_version");
		boolean isRecord = content.size() == 2 && version.isInt() && version.intValue() == 1 &&
			content.path("paths").isArray();
		if (!isRecord)
			throw new IOException("The record of " + subject + " is malformed or unsupported: " + record);
		for (JsonNode path : content.path("paths"))
		{
			if (!path.isString())
				throw new IOException("The record of " + subject + " holds a path that is not a string: " + record);
			paths.add(path.stringValue());
		}
		return paths;
	}

	/**
	 * Writes a record of paths: a JSON object with a {@code format_version} of {@code 1} and the array {@code paths}.
	 *
	 * @param record the record's file
	 * @param paths  the paths, relative to the folder that the record's description names, with {@code /} between names
	 * @throws IOException if the file cannot be written
	 */
	private void writePathRecord(Path record, Collection<String> paths) throws IOException
	{
		JsonMapper json = JsonMapper.builder().build();
		ObjectNode content = json.createObjectNode().put("format_version", 1);
		ArrayNode recorded = content.putArray("paths");
		for (String path : paths)
			recorded.add(path);
		writeAtomically(record, json.writeValueAsString(content));
	}

	/**
	 * Reads and validates one manifest file without trusting its path-derived identity.
	 *
	 * @param file the manifest file
	 * @return the parsed manifest
	 * @throws IOException if the manifest is malformed or unsupported
	 */
	static Manifest readManifest(Path file) throws IOException
	{
		assert file != null;
		if (Files.size(file) > MAXIMUM_MANIFEST_BYTES)
		{
			throw new IOException("Session manifest exceeds the maximum supported size of " + MAXIMUM_MANIFEST_BYTES +
				" bytes: " + file);
		}
		String content = Files.readString(file);
		Matcher matcher = MANIFEST.matcher(content);
		if (!matcher.matches() || !matcher.group("catVersion").equals(PluginInfo.CAT_VERSION))
			throw new IOException("Session manifest is malformed or unsupported: " + file);
		try
		{
			int schemaVersion = Integer.parseInt(matcher.group("schemaVersion"));
			long ownerPid = Long.parseLong(matcher.group("ownerPid"));
			String ownerStart = null;
			if (!matcher.group("ownerStart").equals("null"))
				ownerStart = matcher.group("ownerStartValue");
			Long harnessPid = null;
			if (!matcher.group("harnessPid").equals("null"))
				harnessPid = Long.parseLong(matcher.group("harnessPid"));
			String harnessStart = null;
			if (!matcher.group("harnessStart").equals("null"))
				harnessStart = matcher.group("harnessStartValue");
			if ((harnessPid == null) != (harnessStart == null))
				throw new IOException("Session manifest has an incomplete harness process identity: " + file);
			if (ownerPid <= 0 || ownerStart == null || !ownerStart.matches(ProcessDescription.START_PATTERN))
				throw new IOException("Session manifest has an incomplete owner process identity: " + file);
			if (harnessStart != null && !harnessStart.matches(ProcessDescription.START_PATTERN))
				throw new IOException("Session manifest has an invalid harness process identity: " + file);
			HarnessProcessState processState;
			if (schemaVersion == 3)
			{
				if (harnessPid == null)
					processState = HarnessProcessState.STARTING;
				else
					processState = HarnessProcessState.RECORDED;
			}
			else
			{
				String state = matcher.group("harnessProcessState");
				if (state == null)
					throw new IOException("Schema " + schemaVersion + " manifest has no harness process state: " + file);
				processState = HarnessProcessState.from(state);
				if ((processState == HarnessProcessState.RECORDED) != (harnessPid != null))
					throw new IOException("Session manifest has inconsistent harness process state: " + file);
			}
			Instant createdAt = Instant.parse(matcher.group("createdAt"));
			// Manifests before schema 5 predate the harness session's identifier, so their harness reported none
			String harnessSessionId = null;
			String session = matcher.group("harnessSessionId");
			if (schemaVersion >= 5)
			{
				if (session == null)
					throw new IOException("Schema " + schemaVersion + " manifest has no harness session identifier: " +
						file);
				if (!session.equals("null"))
					harnessSessionId = matcher.group("harnessSessionIdValue");
			}
			else if (session != null)
				throw new IOException("Schema " + schemaVersion + " manifest records a harness session: " + file);
			// Manifests before schema 6 predate the count of the nested session's session requests, so their nested sessions
			// made none
			int requestsUsed = 0;
			String requests = matcher.group("requestsUsed");
			if (schemaVersion == 6)
			{
				if (requests == null)
					throw new IOException("Schema 6 manifest has no count of session requests: " + file);
				requestsUsed = Integer.parseInt(requests);
			}
			else if (requests != null)
				throw new IOException("Schema " + schemaVersion + " manifest counts session requests: " + file);
			Instant startedAt = null;
			if (!matcher.group("startedAt").equals("null"))
				startedAt = Instant.parse(matcher.group("startedAtValue"));
			Integer exitCode = null;
			if (!matcher.group("exitCode").equals("null"))
				exitCode = Integer.valueOf(matcher.group("exitCode"));
			Instant finishedAt = null;
			if (!matcher.group("finishedAt").equals("null"))
				finishedAt = Instant.parse(matcher.group("finishedAtValue"));
			if (matcher.group("state").equals("running") == (finishedAt != null))
				throw new IOException("Session manifest has an invalid terminal timestamp: " + file);
			String state = matcher.group("state");
			String phase = matcher.group("phase");
			if (state.equals("running") == (phase.equals("completed") || phase.equals("failed")))
				throw new IOException("Session manifest has an invalid lifecycle phase: " + file);
			if (!state.equals("running") && !phase.equals(state))
				throw new IOException("Session manifest has an invalid terminal phase: " + file);
			return new Manifest(matcher.group("harness"), matcher.group("id"), state, phase, processState, ownerPid,
				ownerStart, harnessPid, harnessStart, createdAt, harnessSessionId, requestsUsed,
				unescape(matcher.group("artifactPath")),
				unescape(matcher.group("projectPath")), unescape(matcher.group("transport")),
				unescape(matcher.group("harnessCommand")), startedAt, Integer.parseInt(matcher.group("turnNumber")),
				exitCode, finishedAt, "", matcher.group("authentication"));
		}
		catch (JacksonException e)
		{
			throw new IOException("Session manifest contains an invalid JSON string: " + file, e);
		}
		catch (DateTimeParseException e)
		{
			throw new IOException("Session manifest contains an invalid timestamp: " + file, e);
		}
		catch (IllegalArgumentException e)
		{
			throw new IOException("Session manifest contains an invalid value: " + file, e);
		}
	}

	/**
	 * Indicates whether the recorded owner process might still be alive.
	 *
	 * @param manifest the validated session manifest
	 * @return {@code true} if the original owner remains alive, or if the manifest records no
	 *   {@link ProcessDescription#start() start} for it, because the owner cannot then be told apart from a later
	 *   process
	 */
	private boolean isOwnerAlive(Manifest manifest) throws IOException
	{
		assert manifest != null;
		return processLiveness.isAlive(manifest.ownerPid(), manifest.ownerStart());
	}

	/**
	 * Indicates whether the recorded harness process remains alive.
	 *
	 * @param manifest the validated session manifest
	 * @return {@code true} if the harness process is recorded and remains alive
	 */
	private boolean isHarnessProcessAlive(Manifest manifest) throws IOException
	{
		assert manifest != null;
		if (manifest.harnessProcessState() == HarnessProcessState.STARTING)
			throw new IOException("Harness launch state is unknown for nested session " + manifest.id());
		return manifest.harnessProcessState() == HarnessProcessState.RECORDED &&
			processLiveness.isAlive(manifest.harnessPid(), manifest.harnessStart());
	}

	/**
	 * Requests termination of the recorded harness process.
	 *
	 * @param manifest the validated session manifest
	 */
	private void terminateHarnessProcess(Manifest manifest) throws IOException
	{
		assert manifest != null;
		assert manifest.harnessPid() != null;
		processLiveness.terminate(manifest.harnessPid(), manifest.harnessStart());
	}

	/**
	 * Formats an optional JSON number.
	 *
	 * @param value the optional number
	 * @return the JSON representation
	 */
	private static String nullableNumber(Number value)
	{
		if (value == null)
			return "null";
		return value.toString();
	}

	/**
	 * Formats an optional JSON string whose text needs no escaping.
	 *
	 * @param value the optional value, whose text is the string
	 * @return the JSON representation
	 */
	private static String nullableString(Object value)
	{
		if (value == null)
			return "null";
		return "\"" + value + "\"";
	}

	/**
	 * Non-secret structured state for an owned nested session.
	 *
	 * @param harness the harness identifier
	 * @param id the slot ID
	 * @param state the lifecycle state
	 * @param phase the current activity or terminal phase
	 * @param harnessProcessState the durable harness launch state
	 * @param ownerPid the orchestrator process identifier
	 * @param ownerStart the orchestrator process's {@link ProcessDescription#start() start} as the manifest records it,
	 *   or null if the system reported none
	 * @param harnessPid the harness process identifier, if started
	 * @param harnessStart the harness process's start as the manifest records it, if started
	 * @param createdAt the immutable creation timestamp
	 * @param harnessSessionId the harness's own identifier of the nested session's harness session, or null if the
	 *   harness has not reported it
	 * @param requestsUsed how many of the session requests of the nested session's harness session its runner has
	 *   accepted, over every runner that served the nested session
	 * @param artifactPath the complete artifact path
	 * @param projectPath the source project path
	 * @param transport the harness persistent transport
	 * @param harnessCommand the redacted harness command
	 * @param startedAt the nested-session start timestamp, if initialized
	 * @param turnNumber the latest completed turn number
	 * @param exitCode the latest observed harness-turn or externally reported runner exit status, if available
	 * @param finishedAt the terminal timestamp, if terminal
	 * @param diagnostic the optional diagnostic
	 * @param authentication the compact JSON object of the {@link AuthenticationEvidence} of the credential that the
	 *   harness uses, or null if the runner records none
	 */
	record Manifest(String harness, String id, String state, String phase,
		HarnessProcessState harnessProcessState, long ownerPid, String ownerStart,
		Long harnessPid, String harnessStart, Instant createdAt, String harnessSessionId, int requestsUsed,
		String artifactPath,
		String projectPath,
		String transport, String harnessCommand, Instant startedAt, int turnNumber, Integer exitCode, Instant finishedAt,
		String diagnostic, String authentication)
	{
	}

	/**
	 * Durable evidence about whether the harness launch produced an owned child.
	 */
	enum HarnessProcessState
	{
		ABSENT("absent"), STARTING("starting"), RECORDED("recorded");

		private final String serialized;

		/**
		 * Creates a durable process state.
		 *
		 * @param serialized the manifest spelling
		 */
		HarnessProcessState(String serialized)
		{
			this.serialized = serialized;
		}

		/**
		 * Returns the manifest value.
		 *
		 * @return the lowercase manifest value
		 */
		String serialized()
		{
			return serialized;
		}

		/**
		 * Reads a manifest value.
		 *
		 * @param value the manifest value
		 * @return the matching state
		 * @throws IllegalArgumentException if the value is unsupported
		 */
		static HarnessProcessState from(String value)
		{
			for (HarnessProcessState state : values())
			{
				if (state.serialized.equals(value))
					return state;
			}
			throw new IllegalArgumentException("Unsupported harness process state: " + value);
		}
	}

	/**
	 * Writes text by atomically replacing the target where the filesystem supports it.
	 *
	 * @param output the target file
	 * @param content the file content
	 * @throws IOException if the file cannot be written
	 */
	private void writeAtomically(Path output, String content) throws IOException
	{
		assert output != null;
		assert content != null;
		Path temporary = Files.createTempFile(output.getParent(), output.getFileName().toString(), ".tmp");
		try
		{
			Files.writeString(temporary, content);
			try
			{
				replacer.replace(temporary, output);
			}
			catch (AtomicMoveNotSupportedException _)
			{
				Files.move(temporary, output, REPLACE_EXISTING);
			}
		}
		finally
		{
			Files.deleteIfExists(temporary);
		}
	}

	/**
	 * Escapes a JSON string value.
	 *
	 * @param value a non-null value
	 * @return the escaped value
	 */
	private static String escape(String value)
	{
		assert value != null;
		String quoted = JsonMapper.builder().build().writeValueAsString(value);
		return quoted.substring(1, quoted.length() - 1);
	}

	/**
	 * Decodes the JSON string escapes emitted by {@link #escape(String)}.
	 *
	 * @param value the escaped value
	 * @return the decoded value
	 */
	private static String unescape(String value)
	{
		assert value != null;
		return JsonMapper.builder().build().readValue('"' + value + '"', String.class);
	}

	/**
	 * Redacts values following secret-bearing option names in a harness command.
	 *
	 * @param command the harness command
	 * @return the printable redacted command
	 */
	private static String redact(List<String> command)
	{
		assert command != null;
		StringBuilder result = new StringBuilder();
		boolean redactNext = false;
		for (String argument : command)
		{
			if (!result.isEmpty())
				result.append(' ');
			String normalized = argument.toLowerCase(Locale.ROOT);
			if (redactNext)
				result.append("<redacted>");
			else
				result.append(argument);
			redactNext = normalized.contains("key") || normalized.contains("token") || normalized.contains("secret") ||
				normalized.contains("password");
		}
		return result.toString();
	}

	/**
	 * Deletes a file, or a directory with everything in it, including its read-only files and directories. Entries
	 * that a concurrent cleanup removes first are skipped.
	 *
	 * @param directory the file or directory to delete
	 * @throws IOException if deletion fails
	 */
	private static void delete(Path directory) throws IOException
	{
		try
		{
			Files.walkFileTree(directory, new SimpleFileVisitor<>()
			{
				@Override
				public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
					throws IOException
				{
					// Removing an entry needs the right to write its directory
					try
					{
						if (PortableFiles.isReadOnly(directory))
							PortableFiles.clearReadOnly(directory);
					}
					catch (NoSuchFileException _)
					{
						// A concurrent terminal cleanup already removed this directory
					}
					return CONTINUE;
				}

				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
				{
					try
					{
						Files.deleteIfExists(file);
					}
					catch (AccessDeniedException e)
					{
						// Windows refuses to delete a file whose read-only attribute is set
						if (attributes.isSymbolicLink() || !PortableFiles.clearReadOnly(file))
							throw e;
						Files.deleteIfExists(file);
					}
					return CONTINUE;
				}

				@Override
				public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException
				{
					if (failure instanceof NoSuchFileException)
						return CONTINUE;
					throw failure;
				}

				@Override
				public FileVisitResult postVisitDirectory(Path directory, IOException failure) throws IOException
				{
					if (failure != null && !(failure instanceof NoSuchFileException))
						throw failure;
					Files.deleteIfExists(directory);
					return CONTINUE;
				}
			});
		}
		catch (NoSuchFileException _)
		{
			// A concurrent terminal cleanup already removed this owned disposable directory.
		}
	}

	/**
	 * Indicates whether a directory lies where this manager keeps one harness's session folders: directly in the
	 * harness's folder, with neither of the two a symbolic link.
	 *
	 * @param harness   the harness name
	 * @param directory an absolute, normalized directory
	 * @return {@code true} if the directory lies there
	 * @throws IOException if a symbolic link cannot be resolved
	 */
	private boolean isSessionFolder(String harness, Path directory) throws IOException
	{
		Path harnessDirectory = harnessFolder(harness);
		return root.resolve(harness).normalize().startsWith(root) && directory.getParent().equals(harnessDirectory) &&
			!Files.isSymbolicLink(harnessDirectory) && !Files.isSymbolicLink(directory);
	}

	/**
	 * Returns the directory that holds one harness's session folders. If {@code <results>/<harness>} is a symbolic link
	 * to a directory, {@code <harness>} names a harness and the results folder's path passes no link, as
	 * {@link RealPaths#resolveUnlessLinked(Path)} reports, that is the real path of the directory, so that a launch that
	 * denies reading does not take a link that was there before it for one that moved the session's folder. Otherwise it
	 * is {@code <results>/<harness>}, so that such a launch refuses a results folder that a link moved.
	 *
	 * @param harness the harness name
	 * @return the directory
	 * @throws SessionRefusedException as {@link #requireNoPlantedLink(String)} describes
	 * @throws IOException             if an entry cannot be read, or a symbolic link cannot be resolved
	 */
	private Path harnessFolder(String harness) throws IOException
	{
		requireNoPlantedLink(harness);
		Path folder = root.resolve(harness).normalize();
		if (isLinkedHarnessFolder(folder) && RealPaths.resolveUnlessLinked(root).isPresent())
			return folder.toRealPath();
		return folder;
	}

	/**
	 * Refuses a link in place of a harness folder of a runner that was started with a startup permit, whose results
	 * folder is a slot.
	 *
	 * @param harness the harness name
	 * @throws SessionRefusedException if the runner was started with a startup permit and {@code <results>/<harness>} is
	 *                                 a link, as {@link RealPaths#isLink(Path)} reports
	 * @throws IOException             if the attributes of {@code <results>/<harness>} cannot be read
	 */
	private void requireNoPlantedLink(String harness) throws IOException
	{
		Path folder = root.resolve(harness).normalize();
		// The session that requested this one can write a slot, so it can plant a link in an emptied slot and have the
		// requested session write outside what the requesting one may write
		if (startedWithPermit && RealPaths.isLink(folder))
		{
			throw new SessionRefusedException("CAT follows no link in place of a slot's harness folder, so remove this one " +
				"and request the session again: " + folder);
		}
	}

	/**
	 * Indicates whether an entry of a results folder is a harness folder that keeps its nested sessions elsewhere.
	 *
	 * @param entry the entry
	 * @return {@code true} if the entry is a symbolic link to a directory and is named after a harness
	 */
	private static boolean isLinkedHarnessFolder(Path entry)
	{
		return Files.isSymbolicLink(entry) && Files.isDirectory(entry) &&
			Harness.fromCommandName(entry.getFileName().toString()).isPresent();
	}

	/**
	 * Removes one empty runner grouping directory without disturbing another process that created a sibling nested
	 * session.
	 *
	 * @param directory the candidate empty directory
	 * @throws IOException if deletion fails for a reason other than a concurrent child creation
	 */
	private static void deleteIfEmpty(Path directory) throws IOException
	{
		try
		{
			Files.deleteIfExists(directory);
		}
		catch (DirectoryNotEmptyException _)
		{
			// Another nested session still owns a child directory.
		}
	}

	/**
	 * Indicates whether lock acquisition failed because the nested session remains active.
	 *
	 * @param failure the lock-acquisition failure
	 * @return true if the nested session remains active
	 */
	private static boolean isActiveSession(IOException failure)
	{
		assert failure != null;
		String message = failure.getMessage();
		return message != null && message.startsWith("Nested session is already active:");
	}
}
