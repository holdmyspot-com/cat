package com.holdmyspot.cat.common.optimizer.port.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;
import com.holdmyspot.cat.common.optimizer.port.HookInvocation;
import com.holdmyspot.cat.common.optimizer.port.HookRegistration;
import com.holdmyspot.cat.common.optimizer.port.LoadedSources;
import com.holdmyspot.cat.common.optimizer.port.PluginBase;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.RequestUsage;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;

import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * A {@link SessionPort} whose sessions end only when the test ends them, in any order.
 * <p>
 * The answers that a real port gives without a session are checked by {@code SessionPortContract}, which runs against
 * this fake and the real adapters: the versions, results folders, empty answers about the host, evidence reading, the
 * exit-status answer and the windows of an interrupted session.
 * The configuration methods supply typed host responses, evidence, failures and session results directly to consumer
 * tests. They do not discover prompt files or installed plugins, parse harness events, or establish how a real harness
 * responds.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public class FakeSessionPort implements SessionPort
{
	/**
	 * The session environment version that every fake port reports.
	 */
	public static final int SESSION_ENVIRONMENT_VERSION = 7;
	/**
	 * The CAT release that every fake port reports as having introduced its session environment version.
	 */
	public static final String SESSION_ENVIRONMENT_RELEASE = "0.7";
	/**
	 * The evaluator version that every fake port reports.
	 */
	public static final int EVALUATOR_VERSION = 7;
	/**
	 * The directories that a port reports as holding its runs unless the test supplies its own: a results folder and a
	 * held-out results folder, as a real port has, which do not exist.
	 */
	private static final List<Path> DEFAULT_RESULTS_FOLDERS = List.of(
		FileSystems.getDefault().getRootDirectories().iterator().next().resolve("fake-results/development"),
		FileSystems.getDefault().getRootDirectories().iterator().next().resolve("fake-results/held-out"));
	/**
	 * The number of the last session ID that any fake port gave, so that no two fake sessions share an ID.
	 */
	private static final AtomicLong LAST_SESSION_NUMBER = new AtomicLong();
	private final List<FakeSession> sessions = new ArrayList<>();
	private final String heldOutExposure;
	private final List<Path> resultsFolders;
	private final Map<Path, SessionEvidence> evidence = new HashMap<>();
	/**
	 * The authentication that {@link #authentication()} reports, or {@code null} for none.
	 */
	private AuthenticationEvidence authentication;
	private final Set<Path> readTranscripts = new HashSet<>();
	/**
	 * The installed copies that {@link #installedPlugins(String)} reports for each plugin name, in installation order.
	 */
	private final Map<String, List<Path>> installed = new LinkedHashMap<>();
	/**
	 * Returns the files that load in a project with trial plugins, which {@link #loadedSources(Path, List)} reports.
	 */
	private volatile BiFunction<Path, List<PluginBase>, LoadedSources> loading = (_, _) -> new LoadedSources(List.of(),
		List.of(), List.of(), List.of(), List.of());
	/**
	 * The project settings files that {@link #unloadedSettingsFiles()} reports.
	 */
	private volatile List<Path> unloadedSettingsFiles = List.of();
	/**
	 * The entries that {@link #unloadedSettings(Path)} reports.
	 */
	private volatile List<String> unloadedSettings = List.of();
	/**
	 * The project settings files that {@link #loadedSources(Path, List)} and {@link #unloadedSettings(Path)} read from
	 * the project that they receive.
	 */
	private volatile List<Path> readSettingsFiles = List.of();
	/**
	 * The hooks that {@link #earlyHooks(Path, List, Optional, String)} reports.
	 */
	private volatile List<HookInvocation> earlyHooks = List.of();
	/**
	 * Returns the hooks of a plugin that the user has not approved, which {@link #unapprovedHooks(Path)} reports.
	 */
	private volatile Function<Path, List<String>> unapprovedHooks = _ -> List.of();
	/**
	 * The version that {@link #sessionEnvironmentVersion()} reports.
	 */
	private volatile int sessionEnvironmentVersion = SESSION_ENVIRONMENT_VERSION;
	/**
	 * The version that {@link #evaluatorVersion()} reports.
	 */
	private volatile int evaluatorVersion = EVALUATOR_VERSION;
	/**
	 * What the test does with each session as it starts.
	 */
	private volatile Consumer<FakeSession> onStart = _ ->
	{
	};
	/**
	 * Whether each session reports its own harness session ID, as every real harness does except a peer's.
	 */
	private volatile boolean reportsSessionIds = true;
	/**
	 * Selects the requests whose sessions cannot start, which {@link #start(SessionRequest)} refuses.
	 */
	private volatile Predicate<SessionRequest> unstartable = _ -> false;
	/**
	 * Whether {@link #reportsExitStatus()} answers {@code true}, which the harness that the test stands for decides.
	 */
	private volatile boolean reportsExitStatus = true;
	/**
	 * The locations that the launch of a development session denies reading, which {@link #deniedReads(Part)}
	 * reports; none unless the test says otherwise.
	 */
	private volatile List<Path> deniedReads = List.of();
	/**
	 * The directory that {@link #heldOutResultsFolder()} reports: the last of {@link #resultsFolders()} unless the
	 * test says otherwise.
	 */
	private volatile Path heldOutResultsFolder;

	/**
	 * Creates a port that has started no sessions.
	 */
	public FakeSessionPort()
	{
		this(null);
	}

	/**
	 * Creates a port that has started no sessions.
	 *
	 * @param heldOutExposure the value that {@link #findHeldOutExposure(Path)} reports, or null if it reports none
	 */
	public FakeSessionPort(String heldOutExposure)
	{
		this(heldOutExposure, DEFAULT_RESULTS_FOLDERS);
	}

	/**
	 * Creates a port that has started no sessions.
	 *
	 * @param heldOutExposure the value that {@link #findHeldOutExposure(Path)} reports, or null if it reports none
	 * @param resultsFolders the directories that {@link #resultsFolders()} reports, the last of which is the held-out
	 *   results folder unless the list is empty
	 * @throws NullPointerException if {@code resultsFolders} is null
	 */
	public FakeSessionPort(String heldOutExposure, List<Path> resultsFolders)
	{
		requireThat(resultsFolders, "resultsFolders").isNotNull();
		this.heldOutExposure = heldOutExposure;
		this.resultsFolders = List.copyOf(resultsFolders);
		if (resultsFolders.isEmpty())
			this.heldOutResultsFolder = DEFAULT_RESULTS_FOLDERS.getLast();
		else
			this.heldOutResultsFolder = resultsFolders.getLast();
	}

	@Override
	public int sessionEnvironmentVersion()
	{
		return sessionEnvironmentVersion;
	}

	/**
	 * Sets the session environment version, as a port of another CAT release reports it.
	 *
	 * @param version the version that {@link #sessionEnvironmentVersion()} reports; by default,
	 *   {@link #SESSION_ENVIRONMENT_VERSION}
	 * @throws IllegalArgumentException if {@code version} is not positive
	 */
	public void sessionEnvironmentVersion(int version)
	{
		requireThat(version, "version").isPositive();
		this.sessionEnvironmentVersion = version;
	}

	@Override
	public String sessionEnvironmentRelease()
	{
		return SESSION_ENVIRONMENT_RELEASE;
	}

	@Override
	public int evaluatorVersion()
	{
		return evaluatorVersion;
	}

	/**
	 * Sets the evaluator version, as a port of another CAT release reports it.
	 *
	 * @param version the version that {@link #evaluatorVersion()} reports; by default, {@link #EVALUATOR_VERSION}
	 * @throws IllegalArgumentException if {@code version} is not positive
	 */
	public void evaluatorVersion(int version)
	{
		requireThat(version, "version").isPositive();
		this.evaluatorVersion = version;
	}

	@Override
	public List<Path> resultsFolders()
	{
		return resultsFolders;
	}

	@Override
	public Path heldOutResultsFolder()
	{
		return heldOutResultsFolder;
	}

	/**
	 * Sets the directory that {@link #heldOutResultsFolder()} reports.
	 *
	 * @param folder the absolute directory
	 * @throws NullPointerException if {@code folder} is null
	 */
	public void heldOutResultsFolder(Path folder)
	{
		requireThat(folder, "folder").isNotNull();
		heldOutResultsFolder = folder;
	}

	@Override
	public LoadedSources loadedSources(Path project, List<PluginBase> plugins) throws IOException
	{
		presentSettingsFiles(project);
		return loading.apply(project, plugins);
	}

	/**
	 * Sets the files that load in a project.
	 *
	 * @param loading returns the files that load in the project and with the trial plugins that it receives; by
	 *   default, none load
	 * @throws NullPointerException if {@code loading} is null
	 */
	public void loading(BiFunction<Path, List<PluginBase>, LoadedSources> loading)
	{
		requireThat(loading, "loading").isNotNull();
		this.loading = loading;
	}

	@Override
	public List<HookRegistration> hookRegistrations(Path project, List<PluginBase> plugins)
	{
		return List.of();
	}

	@Override
	public List<Path> unloadedSettingsFiles()
	{
		return unloadedSettingsFiles;
	}

	@Override
	public List<String> unloadedSettings(Path project) throws IOException
	{
		List<String> settings = new ArrayList<>(unloadedSettings);
		for (Path file : presentSettingsFiles(project))
			settings.add("the settings of `" + PortablePaths.text(file) + "`");
		return List.copyOf(settings);
	}

	/**
	 * Sets the project settings that trials do not load, which {@link #unloadedSettingsFiles()} and
	 * {@link #unloadedSettings(Path)} report for every project.
	 *
	 * @param files    the settings files that trials do not load; by default, none
	 * @param settings what those files hold; by default, nothing
	 * @throws NullPointerException if any argument or list element is null
	 */
	public void leavingUnloaded(List<Path> files, List<String> settings)
	{
		this.unloadedSettingsFiles = List.copyOf(files);
		this.unloadedSettings = List.copyOf(settings);
		this.readSettingsFiles = List.of();
	}

	/**
	 * Leaves project settings files unloaded in trials, and reads them from the project that each call receives, as the
	 * real adapters read a project's configuration: through
	 * {@link RunnerSessions#readConfigurationFile(Path, ObjectMapper)}, which fails on a present file that does not
	 * hold one object. {@link #unloadedSettingsFiles()} reports {@code files}, {@link #unloadedSettings(Path)} reports
	 * one entry for each file that the project holds, and {@link #loadedSources(Path, List)} fails on the files on
	 * which {@code unloadedSettings} fails.
	 *
	 * @param files the settings files, relative to a project
	 * @throws NullPointerException if {@code files} or any of its elements is null
	 */
	public void leavingUnloadedFiles(List<Path> files)
	{
		this.unloadedSettingsFiles = List.copyOf(files);
		this.unloadedSettings = List.of();
		this.readSettingsFiles = List.copyOf(files);
	}

	/**
	 * Reads each of the project settings files that the fake reads.
	 *
	 * @param project the project that holds the files
	 * @return the files that the project holds, relative to it
	 * @throws IOException if a present file does not hold one configuration object
	 */
	private List<Path> presentSettingsFiles(Path project) throws IOException
	{
		ObjectMapper mapper = JsonMapper.builder().build();
		List<Path> present = new ArrayList<>();
		for (Path file : readSettingsFiles)
		{
			if (RunnerSessions.readConfigurationFile(project.resolve(file), mapper).isPresent())
				present.add(file);
		}
		return present;
	}

	@Override
	public List<HookInvocation> earlyHooks(Path project, List<PluginBase> plugins, Optional<Path> home, String prompt)
	{
		return earlyHooks;
	}

	/**
	 * Sets the hooks that run before a session's first prompt reaches the model.
	 *
	 * @param hooks the hooks that {@link #earlyHooks(Path, List, Optional, String)} reports; by default, none
	 * @throws NullPointerException if {@code hooks} is null
	 */
	public void earlyHooks(List<HookInvocation> hooks)
	{
		requireThat(hooks, "hooks").isNotNull();
		this.earlyHooks = List.copyOf(hooks);
	}

	@Override
	public List<Path> installedPlugins(String name)
	{
		synchronized (sessions)
		{
			return installed.getOrDefault(name, List.of());
		}
	}

	@Override
	public List<String> installedPluginNames()
	{
		synchronized (sessions)
		{
			return List.copyOf(installed.keySet());
		}
	}

	/**
	 * Sets the user's installed copies of a plugin.
	 *
	 * @param name   the plugin's name, {@code <plugin>@<marketplace>}
	 * @param copies the directories of the copies that {@link #installedPlugins(String)} reports
	 * @throws NullPointerException if any argument is null
	 */
	public void install(String name, List<Path> copies)
	{
		requireThat(name, "name").isNotNull();
		requireThat(copies, "copies").isNotNull();
		synchronized (sessions)
		{
			installed.put(name, List.copyOf(copies));
		}
	}

	@Override
	public Optional<AuthenticationEvidence> authentication()
	{
		synchronized (this)
		{
			return Optional.ofNullable(authentication);
		}
	}

	/**
	 * Sets the authentication that the port's sessions use from now on, as {@link #authentication()} reports it.
	 *
	 * @param evidence the authentication, or {@code null} for none
	 */
	public void supplyAuthentication(AuthenticationEvidence evidence)
	{
		synchronized (this)
		{
			authentication = evidence;
		}
	}

	@Override
	public List<String> unapprovedHooks(Path plugin)
	{
		requireThat(plugin, "plugin").isNotNull();
		return unapprovedHooks.apply(plugin);
	}

	/**
	 * Sets the hooks of each plugin that the user has not approved in the harness.
	 *
	 * @param unapprovedHooks returns the hooks of the plugin directory that it receives, each as its event and
	 *   command; by default, none
	 * @throws NullPointerException if {@code unapprovedHooks} is null
	 */
	public void unapprovedHooks(Function<Path, List<String>> unapprovedHooks)
	{
		requireThat(unapprovedHooks, "unapprovedHooks").isNotNull();
		this.unapprovedHooks = unapprovedHooks;
	}

	@Override
	public List<Path> deniedReads(Part part)
	{
		requireThat(part, "part").isNotNull();
		if (part == Part.DEVELOPMENT)
			return deniedReads;
		return List.of();
	}

	/**
	 * Sets the locations that the launch of every development session denies reading.
	 *
	 * @param locations the locations
	 * @throws NullPointerException if {@code locations} is null
	 */
	public void deniedReads(List<Path> locations)
	{
		requireThat(locations, "locations").isNotNull();
		deniedReads = List.copyOf(locations);
	}

	@Override
	public Optional<String> findHeldOutExposure(Path project)
	{
		requireThat(project, "project").isNotNull();
		return Optional.ofNullable(heldOutExposure);
	}

	@Override
	public SessionEvidence readEvidence(Path transcript)
	{
		requireThat(transcript, "transcript").isNotNull();
		synchronized (sessions)
		{
			readTranscripts.add(transcript);
			return evidence.getOrDefault(transcript, new SessionEvidence(List.of()));
		}
	}

	/**
	 * Expands every story into one read of {@code notes.md} by the main agent, whatever the story says. A test that
	 * checks what a harness makes of a story uses the harness's own expander.
	 *
	 * @param stories the stories
	 * @return the expansion, which refuses nothing
	 * @throws IOException never; a subclass can fail the expansion
	 */
	@Override
	public StoryExpansion expandStories(List<IdentifiedStory> stories) throws IOException
	{
		requireThat(stories, "stories").isNotNull();
		Map<String, SessionEvidence> activities = new LinkedHashMap<>();
		for (IdentifiedStory story : stories)
		{
			activities.put(story.trialId(), new SessionEvidence(List.of(
				new SessionEvidence.Tool(1, "root", "Read", "notes.md", false, null, "text")), List.of("text")));
		}
		return new StoryExpansion(storyForm(), activities, List.of());
	}

	@Override
	public String storyForm()
	{
		return "fake-story-1";
	}

	@Override
	public boolean reportsExitStatus()
	{
		return reportsExitStatus;
	}

	/**
	 * Sets whether the harness that the test stands for reports the exit status of the commands that a session runs.
	 * Claude Code does not and Codex does.
	 *
	 * @param reportsExitStatus the answer that {@link #reportsExitStatus()} gives; by default, {@code true}
	 */
	public void reportsExitStatus(boolean reportsExitStatus)
	{
		this.reportsExitStatus = reportsExitStatus;
	}

	/**
	 * Supplies the activity of a retained trial transcript.
	 *
	 * @param transcript the trial transcript
	 * @param activity the activity that {@link #readEvidence(Path)} returns for it
	 */
	public void supplyEvidence(Path transcript, SessionEvidence activity)
	{
		requireThat(transcript, "transcript").isNotNull();
		requireThat(activity, "activity").isNotNull();
		synchronized (sessions)
		{
			evidence.put(transcript, activity);
		}
	}

	/**
	 * Returns the transcripts whose activity was read.
	 *
	 * @return the transcripts
	 */
	public Set<Path> readTranscripts()
	{
		synchronized (sessions)
		{
			return Set.copyOf(readTranscripts);
		}
	}

	/**
	 * Sets the requests whose sessions cannot start. A real port reports such a session by throwing
	 * {@code IOException} from {@link SessionPort#start(SessionRequest)}, as its contract documents.
	 *
	 * @param unstartable selects each request whose session cannot start; by default, every session starts
	 * @throws NullPointerException if {@code unstartable} is null
	 */
	public void unstartable(Predicate<SessionRequest> unstartable)
	{
		requireThat(unstartable, "unstartable").isNotNull();
		this.unstartable = unstartable;
	}

	/**
	 * Sets whether the sessions that start from now on report a harness session ID. A session that reports none stands
	 * for a harness whose handle gives no ID of its own.
	 *
	 * @param reportsSessionIds {@code true} to give each session an ID, as a real harness does
	 */
	public void reportsSessionIds(boolean reportsSessionIds)
	{
		this.reportsSessionIds = reportsSessionIds;
	}

	@Override
	public SessionHandle start(SessionRequest request) throws IOException
	{
		requireThat(request, "request").isNotNull();
		if (unstartable.test(request))
			throw new IOException("The fake " + request.role() + " session cannot start");
		String sessionId = null;
		if (reportsSessionIds)
			sessionId = "fake-session-" + LAST_SESSION_NUMBER.incrementAndGet();
		FakeSession session = new FakeSession(request, sessionId);
		synchronized (sessions)
		{
			sessions.add(session);
		}
		onStart.accept(session);
		return session;
	}

	/**
	 * Sets what the test does with each session as it starts, such as ending it at once. The action runs after the
	 * session is added to {@link #sessions()} and before {@link #start(SessionRequest)} returns it.
	 *
	 * @param onStart the action; by default, the session runs until the test ends it
	 * @throws NullPointerException if {@code onStart} is null
	 */
	public void onStart(Consumer<FakeSession> onStart)
	{
		requireThat(onStart, "onStart").isNotNull();
		this.onStart = onStart;
	}

	/**
	 * Returns the sessions started so far.
	 *
	 * @return the sessions, in start order
	 */
	public List<FakeSession> sessions()
	{
		synchronized (sessions)
		{
			return List.copyOf(sessions);
		}
	}

	/**
	 * A session that the test ends.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	public static final class FakeSession implements SessionHandle
	{
		private final SessionRequest request;
		private final CompletableFuture<SessionResult> result = new CompletableFuture<>();
		private final AtomicBoolean interruptRequested = new AtomicBoolean();
		private final CompletableFuture<Optional<String>> sessionId = new CompletableFuture<>();
		private volatile List<RateLimitWindow> windows = List.of();
		private volatile TokenUsage usage;
		private volatile List<RequestUsage> requests = List.of();

		/**
		 * Creates a running session.
		 *
		 * @param request the request that started the session
		 * @param sessionId the harness session ID that the session reports as soon as it starts, or {@code null} if it
		 *   reports none
		 */
		private FakeSession(SessionRequest request, String sessionId)
		{
			this.request = request;
			this.sessionId.complete(Optional.ofNullable(sessionId));
		}

		/**
		 * Returns the request that started the session.
		 *
		 * @return the request
		 */
		public SessionRequest request()
		{
			return request;
		}

		@Override
		public CompletionStage<SessionResult> completion()
		{
			return result.minimalCompletionStage();
		}

		/**
		 * Ends the session with a result. Ending a session that has ended does nothing.
		 *
		 * @param sessionResult the result
		 * @throws NullPointerException if {@code sessionResult} is null
		 */
		public void end(SessionResult sessionResult)
		{
			requireThat(sessionResult, "sessionResult").isNotNull();
			result.complete(sessionResult);
		}

		/**
		 * Ends the session with the exception that the real session's completion carries when CAT cannot determine
		 * how the session ended. Ending a session that has ended does nothing.
		 *
		 * @param failure the exception
		 * @throws NullPointerException if {@code failure} is null
		 */
		public void fail(Throwable failure)
		{
			requireThat(failure, "failure").isNotNull();
			result.completeExceptionally(failure);
		}

		/**
		 * Indicates whether the session has ended.
		 *
		 * @return {@code true} if the session has a result
		 */
		public boolean hasEnded()
		{
			return result.isDone();
		}

		@Override
		public CompletionStage<Optional<String>> sessionId()
		{
			return sessionId.minimalCompletionStage();
		}

		@Override
		public Optional<TokenUsage> usage()
		{
			return Optional.ofNullable(usage);
		}

		/**
		 * Sets the cumulative token counts that the harness has reported so far, which an interrupted session has even
		 * though its result carries none.
		 *
		 * @param usage the counts
		 * @throws NullPointerException if {@code usage} is null
		 */
		public void reportUsage(TokenUsage usage)
		{
			requireThat(usage, "usage").isNotNull();
			this.usage = usage;
		}

		@Override
		public List<RequestUsage> requests()
		{
			return requests;
		}

		/**
		 * Returns the number of tool calls of a session without subagents, which the fake models: the calls of its
		 * completed result.
		 *
		 * @return the number, or empty if the session has not completed
		 */
		@Override
		public OptionalInt toolCallCount()
		{
			if (result.state() == Future.State.SUCCESS &&
				result.resultNow() instanceof SessionResult.Completed completed)
			{
				return OptionalInt.of(completed.toolCalls().size());
			}
			return OptionalInt.empty();
		}

		/**
		 * Sets the model requests whose token counts the harness has reported so far.
		 *
		 * @param requests the requests, each once
		 * @throws NullPointerException if {@code requests} is null or contains null
		 */
		public void reportRequests(List<RequestUsage> requests)
		{
			requireThat(requests, "requests").isNotNull();
			this.requests = List.copyOf(requests);
		}

		/**
		 * Sets the rate-limit windows that the harness has reported so far, which an interrupted session carries.
		 *
		 * @param windows the windows
		 * @throws NullPointerException if {@code windows} is null
		 */
		public void reportWindows(List<RateLimitWindow> windows)
		{
			requireThat(windows, "windows").isNotNull();
			this.windows = List.copyOf(windows);
		}

		/**
		 * Indicates whether CAT asked the session to stop.
		 *
		 * @return {@code true} if {@link #interrupt()} was called
		 */
		public boolean isInterruptRequested()
		{
			return interruptRequested.get();
		}

		@Override
		public void interrupt()
		{
			interruptRequested.set(true);
			result.complete(new SessionResult.Interrupted(windows));
		}
	}
}
