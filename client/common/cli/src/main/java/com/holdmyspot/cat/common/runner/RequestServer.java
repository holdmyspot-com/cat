package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ExclusiveFileLock;
import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.InstalledCopies;
import com.holdmyspot.cat.common.LockFileOpener;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.workspace.GitWorktreeRegistrar;
import com.holdmyspot.cat.common.runner.RequestArchive.LaunchRequest;
import com.holdmyspot.cat.common.runner.launcher.ChildBound;
import com.holdmyspot.cat.common.runner.launcher.CommandProbe;
import com.holdmyspot.cat.common.runner.launcher.ChildNeedsSource;
import com.holdmyspot.cat.common.runner.launcher.ParentPolicySource;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.launcher.ProcessIdentity;
import com.holdmyspot.cat.common.runner.launcher.ProcessTable;
import com.holdmyspot.cat.common.runner.launcher.RunnerChildNeeds;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.login.CodexLoginSource;
import com.holdmyspot.cat.common.runner.login.LoginFolderRefusal;
import com.holdmyspot.cat.common.runner.policy.CheckedProgramFile;
import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildNeedsReport;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.HarnessHomeAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyBoundFile;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WithheldRequestsReasonFile;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.Reader;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@code request-server} program of each plugin, which a harness session's agent starts in the background and which
 * runs outside the session's sandbox through the sandbox exception that CAT's install adds for it. It serves the
 * session requests that the session's commands write into {@value #REQUESTS} in the session's CAT session directory, as
 * the nested session's runner serves those of a nested session's commands, and starts each requested session inside its
 * harness's own sandbox, bounded by the intersection of the session's sandbox policy and what the new session needs. It
 * ends once the session's harness process ends, stopping every session that it started with its process tree.
 */
public final class RequestServer
{
	/**
	 * The program's file name in each plugin's {@code bin} folder.
	 */
	public static final String PROGRAM = "request-server";
	/**
	 * The directory, in the session's CAT session directory, into which the session's commands write their requests.
	 */
	public static final String REQUESTS = "requests";
	/**
	 * The file, in the session's CAT session directory, that the server holds locked while it serves the session.
	 */
	public static final String LOCK_FILE = "request-server.lock";
	/**
	 * The directory, in the session's CAT session directory, in which the server answers requests.
	 */
	static final String RESPONSES = "responses";
	/**
	 * The directory, in the session's CAT session directory, that holds the slots in which the sessions that the
	 * server starts run, each from its start until the server has answered its request. The name is short because
	 * the paths of a session's nested session, which every path of its home and project starts with, recur many times in
	 * what its harness sends the model.
	 */
	private static final String RUNS = "slots";
	/**
	 * How long the server tries to take its lock, which a client takes for a moment when it checks whether a server
	 * serves the session.
	 */
	private static final Duration LOCK_WAIT = Duration.ofSeconds(5);
	/**
	 * How often the server tries to take its lock while another process holds it.
	 */
	private static final Duration LOCK_RETRY = Duration.ofMillis(50);

	/**
	 * The harness session that runs the server, as sources that the session's commands cannot change identify it.
	 *
	 * @param policy        reads the session's sandbox policy
	 * @param transcript    the absolute path of the session's transcript, by which the session was found
	 * @param project       the session's absolute project folder, which the transcript names
	 * @param askingThread  the identifier that the session's harness gives the thread that runs the server, or empty
	 *                      for the session's main thread
	 * @param harness       the session's harness process, whose end ends the server
	 * @param configurationDirectory the absolute configuration folder of the session's harness, which holds the folder
	 *                               in which the session's commands create the files of their sandbox probes, and which
	 *                               the server prefers for the folder of its login service's socket
	 */
	public record Session(ParentPolicySource policy, Path transcript, Path project, Optional<String> askingThread,
		ProcessIdentity harness, Path configurationDirectory)
	{
		/**
		 * Creates a session.
		 *
		 * @param policy        reads the session's sandbox policy
		 * @param transcript    the absolute path of the session's transcript, by which the session was found
		 * @param project       the session's absolute project folder, which the transcript names
		 * @param askingThread  the identifier that the session's harness gives the thread that runs the server, or
		 *                      empty for the session's main thread
		 * @param harness       the session's harness process, whose end ends the server
		 * @param configurationDirectory the absolute configuration folder of the session's harness, which holds the
		 *                               folder in which the session's commands create the files of their sandbox
		 *                               probes, and which the server prefers for the folder of its login service's
		 *                               socket
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code transcript}, {@code project} or {@code configurationDirectory} are
		 *                                  not absolute
		 */
		public Session
		{
			requireThat(policy, "policy").isNotNull();
			requireThat(transcript, "transcript").isNotNull().isAbsolute();
			requireThat(project, "project").isNotNull().isAbsolute();
			requireThat(askingThread, "askingThread").isNotNull();
			requireThat(harness, "harness").isNotNull();
			requireThat(configurationDirectory, "configurationDirectory").isNotNull().isAbsolute();
		}
	}

	/**
	 * Identifies the harness session that runs the server.
	 */
	@FunctionalInterface
	public interface SessionFinder
	{
		/**
		 * Returns the session.
		 *
		 * @return the session
		 * @throws IOException   if a source that identifies the session cannot be read
		 * @throws PolicyRefusal if the sources do not identify exactly one session safely
		 */
		Session find() throws IOException, PolicyRefusal;
	}

	/**
	 * Opens the tool scope of a command that a harness session runs, which gives the session's CAT session directory.
	 */
	@FunctionalInterface
	public interface SessionScope
	{
		/**
		 * Opens the scope.
		 *
		 * @param linkNotices receives what opening the session directory says about the links that it removed there
		 * @return the scope, which the caller closes
		 * @throws NullPointerException if {@code linkNotices} is null
		 * @throws IOException          if the scope cannot be opened
		 */
		ToolScope open(Consumer<String> linkNotices) throws IOException;
	}

	/**
	 * Starts the login service through which the server serves the Codex logins of the launches that it starts, and of
	 * the launches that their sessions request in turn.
	 */
	@FunctionalInterface
	public interface LoginServices
	{
		/**
		 * Returns the login services of the server's own process: each reads the logins of the platform's keyring and
		 * of a source home's files, and runs a source provider's command with the server's environment.
		 *
		 * @param environment the server's environment
		 * @return the login services
		 * @throws NullPointerException if {@code environment} is null
		 */
		static LoginServices system(Map<String, String> environment)
		{
			requireThat(environment, "environment").isNotNull();
			Map<String, String> copy = Map.copyOf(environment);
			Platform platform = Platform.current();
			return (parent, topLevel) -> CodexLoginService.start(CodexLoginService.candidateFolders(parent, platform),
				topLevel, CodexLoginSource.system(platform, copy, topLevel), platform, copy, Clock.systemUTC());
		}

		/**
		 * Starts the service.
		 *
		 * @param parent   the folder that the service prefers to create its folder in
		 * @param topLevel reads the policy of the session that runs the server, for its main thread
		 * @return the service, which the caller closes
		 * @throws LoginFolderRefusal if the session's commands may change every folder that could hold the service's
		 *                            folder, which the server serves without a login service
		 * @throws IOException        if the service cannot start for another reason
		 */
		CodexLoginService start(Path parent, CodexLoginService.TopLevelPolicy topLevel) throws IOException;
	}

	/**
	 * Reports what the sandbox of the session that runs the server lets its commands do with each folder on
	 * {@code PATH}. It reads the session from sources that the session's commands cannot change, takes the folders from
	 * the server's own environment, and runs the write test that settles an uncertain folder outside the sandbox.
	 */
	@FunctionalInterface
	public interface SandboxStatus
	{
		/**
		 * Returns the report.
		 *
		 * @param probe the outcome of the sandbox probe that the {@code sandbox-status} command ran, which shows whether a
		 *              sandbox confines the session's commands
		 * @return the report, which names what CAT could not read
		 * @throws NullPointerException if {@code probe} is null
		 * @throws IOException          if the report cannot be made
		 */
		String report(CommandProbe probe) throws IOException;
	}

	/**
	 * What the plugin that holds the server gives it.
	 *
	 * @param harness           the identifier of the plugin's harness
	 * @param running           the identifiers of the harnesses whose markers the server's environment holds
	 * @param refusal           why this server must not run in its process, such as that the process belongs to a
	 *                          nested session's harness session, or empty if it can
	 * @param plugin            the absolute folder of the plugin, which the session's commands must not be able to
	 *                          write
	 * @param installed         finds the folders of the installed plugin of the server's harness
	 * @param sandboxed         returns why the server runs inside the session's sandbox, which a refusal states
	 * @param sessions          identifies the session that runs the server
	 * @param scopes            opens the tool scope of the session, which gives the session's CAT session directory
	 *                          in the project that the harness's record of the session names
	 * @param logins            starts the login service that serves the Codex logins of the session's launches
	 * @param starter           returns the starter of the runner of a requested session's harness, given the
	 *                          variables that the runner adds to its environment to reach the login service; the
	 *                          runner's environment holds no harness markers
	 * @param processes         tells whether the session's harness process still runs
	 * @param pause             paces the checks for requests and for the harness process's end
	 * @param platform          the platform that runs the server, whose launcher's name its messages give
	 * @param sandboxStatus     reports what the session's sandbox lets its commands do with each folder on
	 *                          {@code PATH}
	 * @param git               checks the Git program that the server starts against the policy of the thread of the
	 *                          session that asked for what Git does. Under a sandboxed policy the server starts the
	 *                          file that the check accepts. If the check refuses when the server starts, the server
	 *                          does not start, and if it refuses at a worktree request, the server refuses the request
	 */
	public record Host(String harness, Set<String> running, Optional<String> refusal, Path plugin,
		InstalledCopies installed, Supplier<String> sandboxed, SessionFinder sessions, SessionScope scopes,
		LoginServices logins, Function<Map<String, String>, RequestedRunner.Resolver> starter, ProcessTable processes,
		Pause pause, Platform platform, SandboxStatus sandboxStatus, RequestedRunner.ProgramCheck git)
	{
		/**
		 * Creates what a plugin gives its server.
		 *
		 * @param harness           the identifier of the plugin's harness
		 * @param running           the identifiers of the harnesses whose markers the server's environment holds
		 * @param refusal           why this server must not run in its process, or empty if it can
		 * @param plugin            the absolute folder of the plugin
		 * @param installed         finds the folders of the installed plugin of the server's harness
		 * @param sandboxed         returns why the server runs inside the session's sandbox
		 * @param sessions          identifies the session that runs the server
		 * @param scopes            opens the tool scope of the session
		 * @param logins            starts the login service that serves the Codex logins of the session's launches
		 * @param starter           returns the starter of the runner of a requested session's harness, given the
		 *                          variables that reach the login service
		 * @param processes         tells whether the session's harness process still runs
		 * @param pause             paces the checks for requests and for the harness process's end
		 * @param platform          the platform that runs the server
		 * @param sandboxStatus     reports what the session's sandbox lets its commands do with each folder on
		 *                          {@code PATH}
		 * @param git               checks the Git program that the server starts
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code harness} is blank or {@code plugin} is not absolute
		 */
		public Host
		{
			requireThat(harness, "harness").isNotBlank();
			running = Set.copyOf(running);
			requireThat(refusal, "refusal").isNotNull();
			requireThat(plugin, "plugin").isNotNull().isAbsolute();
			requireThat(installed, "installed").isNotNull();
			requireThat(sandboxed, "sandboxed").isNotNull();
			requireThat(sessions, "sessions").isNotNull();
			requireThat(scopes, "scopes").isNotNull();
			requireThat(logins, "logins").isNotNull();
			requireThat(starter, "starter").isNotNull();
			requireThat(processes, "processes").isNotNull();
			requireThat(pause, "pause").isNotNull();
			requireThat(platform, "platform").isNotNull();
			requireThat(sandboxStatus, "sandboxStatus").isNotNull();
			requireThat(git, "git").isNotNull();
		}
	}

	/**
	 * Prevents instantiation.
	 */
	private RequestServer()
	{
	}

	/**
	 * Returns the path of the request server of a plugin on the platform that runs this process.
	 *
	 * @param plugin the plugin's folder
	 * @return the path
	 * @throws NullPointerException if {@code plugin} is null
	 */
	public static Path program(Path plugin)
	{
		return program(plugin, Platform.current());
	}

	/**
	 * Returns the path of the request server of a plugin. On Windows the plugin holds only command launchers, so the
	 * path is that of the {@code .cmd} launcher.
	 *
	 * @param plugin   the plugin's folder
	 * @param platform the platform that runs the server
	 * @return the path
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Path program(Path plugin, Platform platform)
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(platform, "platform").isNotNull();
		String name = PROGRAM;
		if (platform.isWindows())
			name += ".cmd";
		return plugin.resolve(PluginDirectory.BIN).resolve(name);
	}

	/**
	 * Returns the directory into which a session's commands write their requests.
	 *
	 * @param session the session's CAT session directory
	 * @return the directory
	 * @throws NullPointerException if {@code session} is null
	 */
	public static Path requests(SessionDirectory session)
	{
		requireThat(session, "session").isNotNull();
		return session.directory().resolve(REQUESTS);
	}

	/**
	 * Returns what a requested session needs, as its harness's runner reports it when it runs with
	 * {@value ChildNeedsReport#OPTION} and the launch's choice of source home, which decide the
	 * files that hold the session's credential. The runner reports into a folder of its own inside the new session's
	 * session folder.
	 *
	 * @param starter        starts the runner of the new session's harness
	 * @param authentication the launch's choice of source home
	 * @param harnessHome    the launch's harness home, which holds its own login and so replaces the source home, or
	 *                       empty
	 * @param cleanup        receives the folder that the runner reports into
	 * @return the needs
	 * @throws NullPointerException if any of the arguments are null
	 */
	private static ChildNeedsSource runnerNeeds(RequestedRunner.Start starter, AuthenticationOptions authentication,
		Optional<Path> harnessHome, TemporaryDirectories cleanup)
	{
		requireThat(starter, "starter").isNotNull();
		requireThat(authentication, "authentication").isNotNull();
		requireThat(harnessHome, "harnessHome").isNotNull();
		requireThat(cleanup, "cleanup").isNotNull();
		RunnerChildNeeds runner = new RunnerChildNeeds((_, arguments, directory) ->
		{
			List<String> withAuthentication = new ArrayList<>(arguments);
			withAuthentication.addAll(authentication.arguments());
			harnessHome.ifPresent(home -> withAuthentication.addAll(List.of(RunnerArguments.HARNESS_HOME_OPTION,
				home.toString())));
			return starter.run(withAuthentication, directory);
		});
		return (harness, sessionFolder, deniedReads, bound, readings) ->
		{
			Path directory = cleanup.add(Files.createTempDirectory(Files.createDirectories(sessionFolder),
				".child-needs-"));
			ChildNeeds reported = runner.needs(harness, directory.resolve("session"), deniedReads, bound, readings);
			return new ChildNeeds(sessionFolder, reported.extraWrites(), reported.readDenials(), reported.hosts());
		};
	}

	/**
	 * Returns the identity of the harness process that runs a session, among the processes that run the server.
	 *
	 * @param processId the harness process's identifier
	 * @param ancestors the processes that run the server, from its parent up
	 * @return the identity
	 * @throws NullPointerException if {@code ancestors} is null
	 * @throws PolicyRefusal        if no ancestor has {@code processId}, or the operating system does not report when
	 *                              it started
	 */
	public static ProcessIdentity harnessIdentity(long processId, List<ProcessDescription> ancestors)
		throws PolicyRefusal
	{
		requireThat(ancestors, "ancestors").isNotNull();
		for (ProcessDescription ancestor : ancestors)
		{
			if (ancestor.processId() == processId && ancestor.start().isPresent())
				return new ProcessIdentity(processId, ancestor.start().get());
		}
		throw new PolicyRefusal("the operating system reports no start of the harness process " + processId +
			" among the processes that run the request server, so the server cannot tell when the session ends",
			"Start the request server from a command of the session that it serves");
	}

	/**
	 * Returns the name of a harness as its user knows it.
	 *
	 * @param harness the harness's identifier
	 * @return the product name, or {@code harness} if CAT knows no harness by that identifier
	 */
	static String productName(String harness)
	{
		return Harness.fromCommandName(harness).map(Harness::productName).orElse(harness);
	}

	/**
	 * Returns the request server's own entries in a CAT session directory, which a request leaves out of the trees
	 * that it carries: they change while the server serves the session, and a nested session among them holds a login.
	 *
	 * @param session the real path of the CAT session directory that holds the requests directory
	 * @return the entries' paths
	 * @throws NullPointerException if {@code session} is null
	 */
	public static Set<Path> ownEntries(Path session)
	{
		requireThat(session, "session").isNotNull();
		return Set.of(session.resolve(REQUESTS), session.resolve(RESPONSES),
			session.resolve(SessionRequestAccess.RESPONSE_AREA), session.resolve(LOCK_FILE), session.resolve(RUNS));
	}

	/**
	 * Indicates whether a request server serves a session. The check takes the server's lock for a moment when no
	 * server holds it, and creates no file.
	 *
	 * @param session the session's CAT session directory
	 * @param scope   the scope whose lock coordinator takes the lock
	 * @return {@code true} if a request server holds the session's lock
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the lock file cannot be opened
	 */
	public static boolean serves(SessionDirectory session, ToolScope scope) throws IOException
	{
		requireThat(session, "session").isNotNull();
		requireThat(scope, "scope").isNotNull();
		return serves(session.directory(), scope.fileLocks());
	}

	/**
	 * Indicates whether a request server serves a session, as {@link #serves(SessionDirectory, ToolScope)} does for the
	 * session's directory.
	 *
	 * @param session the path of the session's CAT session directory
	 * @param locks   the lock coordinator that takes the lock
	 * @return {@code true} if a request server holds the session's lock
	 * @throws IOException if the lock file cannot be opened
	 */
	static boolean serves(Path session, FileLocks locks) throws IOException
	{
		Path file = session.resolve(LOCK_FILE);
		Optional<ExclusiveFileLock> lock;
		try
		{
			lock = tryLock(file, locks, path -> FileChannel.open(path, StandardOpenOption.WRITE,
				LinkOption.NOFOLLOW_LINKS));
		}
		catch (NoSuchFileException _)
		{
			// Only a server creates the file
			return false;
		}
		if (lock.isEmpty())
			return true;
		lock.get().close();
		return false;
	}

	/**
	 * Returns the directory into which a command outside a nested session writes the requests of the session that runs
	 * it, once a request server serves that session.
	 *
	 * @param scope the command's tool scope, which gives the session's CAT session directory
	 * @return the directory, or empty if the scope names no session, or no request server serves the session
	 * @throws NullPointerException if {@code scope} is null
	 * @throws IOException          if the session's CAT session directory or its lock file cannot be opened
	 */
	public static Optional<Path> servedRequests(ToolScope scope) throws IOException
	{
		requireThat(scope, "scope").isNotNull();
		Optional<SessionDirectory> directory = scope.sessionDirectory();
		if (directory.isEmpty() || !serves(directory.get(), scope))
			return Optional.empty();
		return Optional.of(requests(directory.get()));
	}

	/**
	 * Returns why a client finds no request server, naming the command that starts one.
	 *
	 * @param plugin   the folder of the plugin that holds the client
	 * @param platform the platform that runs the client
	 * @return the reason
	 * @throws NullPointerException if any of the arguments are null
	 */
	private static String ownServer(Path plugin, Platform platform)
	{
		return "No request server serves this session, and outside a nested session every session starts through it. " +
			"Start it in the background once, as a command of its own: " + program(plugin, platform) +
			". Then launch again.";
	}

	/**
	 * Returns why a client finds no request server, as {@link #missingServer(Path, List)} does once it has found the
	 * installed copies. When the configuration that names the installed copies cannot be read, which happens when the
	 * client's sandbox does not let it read that file, the reason names the file and why it is not readable instead.
	 *
	 * @param plugin    the folder of the plugin that holds the client
	 * @param installed finds the folders of the installed plugin
	 * @return the reason
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a folder cannot be resolved
	 */
	static String missingServer(Path plugin, InstalledCopies installed) throws IOException
	{
		List<Path> copies;
		try
		{
			copies = installed.find();
		}
		catch (IOException e)
		{
			return "No request server serves this session, and the installed CAT plugin cannot be found because " +
				HarnessRunnerOptions.describe(e) + ". Make that file readable to this session, or start the " +
				"installed plugin's request server in the background once, as a command of its own, and launch " +
				"again with the installed plugin's launcher.";
		}
		return missingServer(plugin, copies);
	}

	/**
	 * Returns why a client finds no request server, naming the command that starts one. Only the installed plugin's
	 * request server has the sandbox exception that lets it run outside the session's sandbox, so a client in any other
	 * copy of CAT names the installed plugin's.
	 *
	 * @param plugin    the folder of the plugin that holds the client
	 * @param installed the folders of the installed plugin
	 * @return the reason
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a folder cannot be resolved
	 */
	public static String missingServer(Path plugin, List<Path> installed) throws IOException
	{
		return missingServer(plugin, installed, Platform.current());
	}

	/**
	 * Returns why a client finds no request server, naming the command that starts one. Only the installed plugin's
	 * request server has the sandbox exception that lets it run outside the session's sandbox, so a client in any other
	 * copy of CAT names the installed plugin's.
	 *
	 * @param plugin    the folder of the plugin that holds the client
	 * @param installed the folders of the installed plugin
	 * @param platform  the platform that runs the client, which decides the name of the server's launcher
	 * @return the reason
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a folder cannot be resolved
	 */
	public static String missingServer(Path plugin, List<Path> installed, Platform platform) throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(installed, "installed").isNotNull();
		requireThat(platform, "platform").isNotNull();
		if (isInstalled(plugin, installed))
			return ownServer(plugin, platform);
		String reason = "No request server serves this session, and outside a nested session every session starts " +
			"through it. Only the installed plugin's launchers start sessions, and ";
		if (installed.isEmpty())
		{
			return reason + "no CAT plugin is installed. Install CAT, then start its request server in the " +
				"background once, as a command of its own, and launch again with its launcher.";
		}
		return reason + "this copy of CAT, " + plugin + ", is not the installed plugin: its request server has no " +
			"sandbox exception, so it would run inside the session's sandbox. Start the installed plugin's request " +
			"server in the background once, as a command of its own: " + program(installed.getFirst(), platform) +
			". Then launch again with the installed plugin's launcher.";
	}

	/**
	 * Indicates whether a plugin folder is one of the installed plugin's folders.
	 *
	 * @param plugin    the folder of a plugin
	 * @param installed the folders of the installed plugin
	 * @return {@code true} if {@code plugin} is one of {@code installed}, once links are resolved
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	private static boolean isInstalled(Path plugin, List<Path> installed) throws IOException
	{
		Path real = RealPaths.resolve(plugin);
		for (Path copy : installed)
		{
			if (RealPaths.resolve(copy).equals(real))
				return true;
		}
		return false;
	}

	/**
	 * Returns what the user does when the session's commands may write the folder of the plugin that holds the server.
	 *
	 * @param plugin    the folder of the plugin that holds the server
	 * @param installed the folders of the installed plugin
	 * @return the fix, or empty if {@code plugin} is the installed plugin, whose folder the session's sandbox must not
	 *   let its commands write
	 * @throws IOException if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	private static Optional<String> writablePluginFix(Path plugin, List<Path> installed) throws IOException
	{
		if (isInstalled(plugin, installed))
			return Optional.empty();
		if (installed.isEmpty())
		{
			return Optional.of("Only the installed plugin's launchers start sessions. Install CAT, then run its " +
				"launcher instead of this copy's");
		}
		return Optional.of("Only the installed plugin's launchers start sessions. Run the launcher of the installed " +
			"plugin, " + installed.getFirst() + ", instead of this copy's");
	}

	/**
	 * Returns why a command that a harness session runs outside a nested session cannot have its optimization worktree's
	 * registration changed, because no request server serves the session, naming the command that starts one.
	 *
	 * @param plugin   the folder of the plugin that holds the command
	 * @param platform the platform that runs the command
	 * @return the reason
	 * @throws NullPointerException if any of the arguments are null
	 */
	private static String ownWorktreeServer(Path plugin, Platform platform)
	{
		return "No request server serves this session, and the prompt optimizer adds, repairs and removes its " +
			"optimization worktrees through it, outside the session's sandbox. Start it in the background once, as a " +
			"command of its own: " + program(plugin, platform) + ". Then run the command again.";
	}

	/**
	 * Returns why a command that a harness session runs outside a nested session cannot have its optimization worktree's
	 * registration changed, because no request server serves the session. Only the installed plugin's request server
	 * has the sandbox exception that lets it run outside the session's sandbox, so a command in any other copy of CAT
	 * names the installed plugin's.
	 *
	 * @param plugin    the folder of the plugin that holds the command
	 * @param installed the folders of the installed plugin
	 * @return the reason
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a folder cannot be resolved
	 */
	public static String missingWorktreeServer(Path plugin, List<Path> installed) throws IOException
	{
		return missingWorktreeServer(plugin, installed, Platform.current());
	}

	/**
	 * Returns why a command that a harness session runs outside a nested session cannot have its optimization worktree's
	 * registration changed, because no request server serves the session. Only the installed plugin's request server
	 * has the sandbox exception that lets it run outside the session's sandbox, so a command in any other copy of CAT
	 * names the installed plugin's.
	 *
	 * @param plugin    the folder of the plugin that holds the command
	 * @param installed the folders of the installed plugin
	 * @param platform  the platform that runs the command, which decides the name of the server's launcher
	 * @return the reason
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a folder cannot be resolved
	 */
	public static String missingWorktreeServer(Path plugin, List<Path> installed, Platform platform)
		throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(installed, "installed").isNotNull();
		requireThat(platform, "platform").isNotNull();
		if (isInstalled(plugin, installed))
			return ownWorktreeServer(plugin, platform);
		String reason = "No request server serves this session, and the prompt optimizer adds, repairs and removes its " +
			"optimization worktrees through it, outside the session's sandbox. Only the installed plugin's launchers " +
			"start sessions, and ";
		if (installed.isEmpty())
		{
			return reason + "no CAT plugin is installed. Install CAT, then start its request server in the " +
				"background once, as a command of its own, and run the command again from the installed plugin.";
		}
		return reason + "this copy of CAT, " + plugin + ", is not the installed plugin: its request server has no " +
			"sandbox exception, so it would run inside the session's sandbox. Start the installed plugin's request " +
			"server in the background once, as a command of its own: " + program(installed.getFirst(), platform) +
			". Then run the command again from the installed plugin.";
	}

	/**
	 * Returns why the {@code sandbox-status} command cannot report the sandbox of the session that runs it, because no
	 * request server serves the session, naming the command that starts one. The server reads the session's sandbox
	 * from outside it, and only the installed plugin's request server has the sandbox exception that lets it run
	 * there, so a command in any other copy of CAT names the installed plugin's.
	 *
	 * @param plugin    the folder of the plugin that holds the command
	 * @param installed the folders of the installed plugin
	 * @param platform  the platform that runs the command, which decides the name of the server's launcher
	 * @return the reason
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a folder cannot be resolved
	 */
	public static String missingStatusServer(Path plugin, List<Path> installed, Platform platform)
		throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(installed, "installed").isNotNull();
		requireThat(platform, "platform").isNotNull();
		String reason = "No request server serves this session, and CAT reads the session's sandbox through it, " +
			"outside the sandbox. ";
		if (isInstalled(plugin, installed))
		{
			return reason + "Start it in the background once, as a command of its own: " + program(plugin, platform) +
				". Then run sandbox-status again.";
		}
		if (installed.isEmpty())
		{
			return reason + "No CAT plugin is installed. Install CAT, then start its request server in the background " +
				"once, as a command of its own, and run the installed plugin's sandbox-status.";
		}
		return reason + "This copy of CAT, " + plugin + ", is not the installed plugin: its request server has no " +
			"sandbox exception, so it would run inside the session's sandbox. Start the installed plugin's request " +
			"server in the background once, as a command of its own: " + program(installed.getFirst(), platform) +
			". Then run the installed plugin's sandbox-status.";
	}

	/**
	 * Sends a launch that a harness session's command makes outside a nested session to the session's request server,
	 * and waits for the requested session to end, as {@link
	 * SessionRequestForwarder#forward(SessionRequestForwarder.Route, String, String[], Reader, Path, Path, Pause,
	 * OutputStream, PrintWriter)} does. A launch that no request server serves is refused before it changes anything,
	 * naming the command that starts the server.
	 *
	 * @param harness the harness of the requested session
	 * @param args    the launch's options
	 * @param plugin  the folder of the plugin that holds the command
	 * @param installed finds the folders of the installed plugin of the command's harness
	 * @param scopes  opens the command's tool scope
	 * @param input   the launch's records when neither {@code --input} nor {@code --conversation} is given
	 * @param pause   paces checks for the session's progress
	 * @param output  receives the session's transcript when {@code --output} is absent
	 * @param errors  receives the reason when the launch is refused or the session does not complete
	 * @return the exit status, as the forwarder returns it, or {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if
	 *   no request server serves the session
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the launch's options are invalid
	 * @throws IOException              if the session has no CAT session directory, or the launch cannot be
	 *                                  forwarded
	 */
	public static int forward(String harness, String[] args, Path plugin, InstalledCopies installed,
		SessionScope scopes, Reader input, Pause pause, OutputStream output, PrintWriter errors) throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(installed, "installed").isNotNull();
		requireThat(scopes, "scopes").isNotNull();
		requireThat(errors, "errors").isNotNull();
		try (ToolScope tools = scopes.open(errors::println))
		{
			Optional<Path> requests = servedRequests(tools);
			if (requests.isEmpty())
			{
				errors.println(missingServer(plugin, installed));
				return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
			}
			return SessionRequestForwarder.forward(SessionRequestForwarder.Route.SERVER, harness, args, input,
				requests.get(), HarnessTemporaryRoot.from(tools).defaultResultsFolder(), pause, output, errors);
		}
	}

	/**
	 * Serves the session that runs the server until the session's harness process ends. Before it serves a request, it
	 * answers as failed each request that an ended request server of the session took and did not answer.
	 * <p>
	 * Under a sandbox, the server does not start when {@link Host#git()} refuses the Git program that it would run. It
	 * then starts no Git program, leaves the project's files as they are, and says why, naming the program. A server that
	 * started runs {@link Host#git()} again for each launch, each worktree request and each hook comparison: it refuses
	 * the request, saying why, when the check refuses the program then, and otherwise starts the accepted program, or
	 * passes it to the runner of the launch or of the comparison.
	 *
	 * @param args   the program's arguments, of which it takes none
	 * @param host   what the plugin that holds the server gives it
	 * @param errors receives the reason for a refusal, and a line once the server serves the session
	 * @return {@code 0} once the session's harness process has ended, or
	 *   {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if a check fails before the server serves anything
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the session's directories cannot be created or a request cannot be answered
	 */
	public static int serve(String[] args, Host host, PrintWriter errors) throws IOException
	{
		return serve(args, host, errors, Optional.empty());
	}

	/**
	 * Serves the owner session and its native comparison requests when the plugin supports them.
	 *
	 * @param args the server's command arguments
	 * @param host the serving plugin's native services
	 * @param errors receives refusals and lifecycle messages
	 * @param comparison binds a native comparison to the authenticated owner and selected runner
	 * @return the server's exit status
	 * @throws IOException if the server cannot serve the session or finish a request
	 */
	public static int serve(String[] args, Host host, PrintWriter errors, Optional<ComparisonHost> comparison)
		throws IOException
	{
		requireThat(args, "args").isNotNull();
		requireThat(host, "host").isNotNull();
		requireThat(errors, "errors").isNotNull();
		requireThat(comparison, "comparison").isNotNull();
		Optional<String> refusal = refusal(args, host);
		if (refusal.isPresent())
		{
			errors.println(refusal.get());
			return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
		}
		String productName = productName(host.harness());
		try
		{
			requireOutsideSandbox(host.plugin(), host.sandboxed());
		}
		catch (SessionRefusedException e)
		{
			errors.println(e.getMessage());
			return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
		}
		Session session;
		try
		{
			session = host.sessions().find();
		}
		catch (PolicyRefusal e)
		{
			errors.println(e.messageFor(productName));
			return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
		}
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
		     ToolScope tools = host.scopes().open(errors::println))
		{
			ChildBound bound;
			try
			{
				ChildBound transcriptBound = new ChildBound(session.policy()).snapshot(session.transcript());
				Optional<String> fix = writablePluginFix(host.plugin(), host.installed().find());
				if (fix.isPresent())
					bound = transcriptBound.snapshot(host.plugin(), fix.get());
				else
					bound = transcriptBound.snapshot(host.plugin());
				bound.parentPolicy(session.askingThread());
			}
			catch (SessionRefusedException e)
			{
				errors.println(e.getMessage());
				return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
			}
			AtomicReference<Path> git = new AtomicReference<>();
			try
			{
				bound.parentPolicy(session.askingThread(),
					readings -> host.git().requireTrusted(readings).ifPresent(git::set));
			}
			catch (IOException e)
			{
				errors.println("The request server does not start, so this session requests no child sessions until " +
					"PATH is fixed. " + e.getMessage());
				return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
			}
			SessionDirectory directory;
			// Opening a new session directory asks Git what the project ignores
			try (Git.ProgramChoice _ = useGit(git.get()))
			{
				directory = tools.requireSessionDirectory();
			}
			Optional<ExclusiveFileLock> lock = lock(directory.directory().resolve(LOCK_FILE), tools, host.pause());
			if (lock.isEmpty())
			{
				errors.println("Another request server already serves this " + productName + " session, so " +
					"this one ends. The session's launches go to that server.");
				return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
			}
			try (ExclusiveFileLock _ = lock.get())
			{
				// Only one server serves the session, so no other server reads the files that this one deletes
				Path probes = SandboxProbes.folder(directory, session.configurationDirectory(), tools.json());
				SandboxProbes.recreate(probes);
				WorktreeService worktrees = new WorktreeService(
					new GitWorktreeRegistrar(FileReplacer.retrying(tools.waiting())));
				serve(session, directory, probes, bound, host, errors, tools.fileLocks(), worktrees, cleanup,
					comparison);
			}
		}
		return 0;
	}

	/**
	 * Chooses the Git program that a check accepted.
	 *
	 * @param checked the file that the check accepted, or null if it checked nothing
	 * @return the choice, which changes nothing if nothing was checked
	 */
	private static Git.ProgramChoice useGit(Path checked)
	{
		if (checked == null)
			return () ->
			{
			};
		return Git.useProgram(checked);
	}

	/**
	 * Supplies the authenticated owner and selected-runner boundary to the harness's comparison service.
	 */
	@FunctionalInterface
	public interface ComparisonHost
	{
		/**
		 * Binds one server instance's authenticated owner session.
		 *
		 * @param session the owner found by the serving harness
		 * @param bound the owner policy reader retaining its earlier readings
		 * @param runners selects the installed native runner
		 * @return the service handling the owner's comparison requests
		 */
		SessionRequestBroker.HookComparisonService open(Session session, ChildBound bound,
			RequestedRunner.Resolver runners);
	}

	/**
	 * Returns why the server refuses to start before it checks the session.
	 *
	 * @param args the program's arguments
	 * @param host what the plugin gives the server
	 * @return the reason, or empty if the server checks the session
	 */
	private static Optional<String> refusal(String[] args, Host host)
	{
		if (args.length > 0)
		{
			return Optional.of("The request server takes no arguments, but it was given " + String.join(" ", args) +
				". Run " + program(host.plugin(), host.platform()) + " as a command of its own.");
		}
		if (host.refusal().isPresent())
			return host.refusal();
		String productName = productName(host.harness());
		if (host.running().contains(host.harness()))
			return Optional.empty();
		Optional<String> other = host.running().stream().findFirst().map(RequestServer::productName);
		if (other.isPresent())
		{
			return Optional.of("This request server belongs to CAT's " + productName + " plugin, but a " +
				other.get() + " session runs it. Run the request server of CAT's " + other.get() + " plugin instead.");
		}
		return Optional.of("The request server serves the " + productName + " session whose agent starts it, " +
			"but no harness session runs it. Start it from that session.");
	}

	/**
	 * Takes the server's lock, retrying while a client holds it for a moment.
	 *
	 * @param file  the lock file
	 * @param tools the scope whose lock coordinator takes the lock
	 * @param pause paces the attempts
	 * @return the lock, or empty if another process still holds it after {@link #LOCK_WAIT}
	 * @throws IOException if the lock file cannot be opened or the wait is cut short
	 */
	private static Optional<ExclusiveFileLock> lock(Path file, ToolScope tools, Pause pause) throws IOException
	{
		long attempts = LOCK_WAIT.toMillis() / LOCK_RETRY.toMillis();
		for (long attempt = 0; attempt < attempts; ++attempt)
		{
			Optional<ExclusiveFileLock> lock = tryLock(file, tools.fileLocks(), RequestServer::openLock);
			if (lock.isPresent())
				return lock;
			pause.pause();
		}
		return Optional.empty();
	}

	/**
	 * Tries once to take the server's lock.
	 *
	 * @param file   the lock file
	 * @param locks  the lock coordinator that takes the lock
	 * @param opener opens the lock file
	 * @return the lock, or empty if a process, this one included, holds it
	 * @throws IOException if the lock file cannot be opened
	 */
	private static Optional<ExclusiveFileLock> tryLock(Path file, FileLocks locks, LockFileOpener opener)
		throws IOException
	{
		try
		{
			return locks.tryLock(file, opener);
		}
		catch (OverlappingFileLockException _)
		{
			// Another channel of this process holds the lock
			return Optional.empty();
		}
	}

	/**
	 * Opens the lock file without following a link in its place.
	 *
	 * @param file the lock file
	 * @return the channel
	 * @throws IOException if the file cannot be opened
	 */
	private static FileChannel openLock(Path file) throws IOException
	{
		return FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
	}

	/**
	 * Serves the session's requests until its harness process ends, then stops every session that the server started
	 * and answers each request that remains with the reason {@code ended}. A login service whose socket the session's
	 * commands cannot replace serves the Codex logins of the sessions that the server starts, and of the sessions that
	 * they request, until the server ends. Without such a folder for the socket, the server has no login service, and
	 * each session that needs one is refused.
	 *
	 * @param session   the session
	 * @param directory the session's CAT session directory
	 * @param probes    the folder in which the session's commands create the files of their sandbox probes
	 * @param bound     bounds each requested session by the session's policy
	 * @param host      what the plugin gives the server
	 * @param errors    receives a line once the server serves the session
	 * @param fileLocks coordinates startup and cleanup locks
	 * @param worktrees carries out the session's worktree requests
	 * @param cleanup removes temporary policy probe directories
	 * @param comparison binds a native hook comparison if the serving plugin supports it
	 * @throws IOException if the request directories cannot be created, the login service cannot start or a request
	 *                     cannot be answered
	 */
	private static void serve(Session session, SessionDirectory directory, Path probes, ChildBound bound, Host host,
		PrintWriter errors, FileLocks fileLocks, WorktreeService worktrees, TemporaryDirectories cleanup,
		Optional<ComparisonHost> comparison) throws IOException
	{
		// The server chooses the folders of the session's requests here, and passes their real paths to the runners that
		// it starts, so that a runner refuses a folder that a link has moved since
		Path sessionFolder = directory.directory().toRealPath();
		Path requests = directory(sessionFolder.resolve(REQUESTS));
		Path responses = directory(sessionFolder.resolve(RESPONSES));
		SessionSlots slots = new SessionSlots(sessionFolder.resolve(RUNS), HarnessCapacity.MAXIMUM_CONCURRENCY,
			new ProcessHandleLiveness(), fileLocks);
		// The service's address and key reach each runner through its environment alone, so no request or response holds
		// them
		try (LoginRunners runners = LoginRunners.start(session, bound, host))
		{
			ServerSite site = new ServerSite(requests, responses, slots, fileLocks, bound, session.askingThread(),
				directory, worktrees, host.harness(), runners, cleanup,
				comparison.map(service -> withCheckedGit(service.open(session, bound,
					harness -> runners.forLaunch(null).select(harness)), bound, session.askingThread(), host.git())),
				host.sandboxStatus(), probes, host.git());
			serve(session, site, host, errors);
		}
	}

	/**
	 * Has each hook comparison start the Git program that the check accepts when the comparison is requested.
	 *
	 * @param comparisons  performs the comparisons
	 * @param bound        bounds each comparison by the session's policy
	 * @param askingThread the thread of the session that asks, or empty if the session names none
	 * @param git          checks the Git program that the comparison would run
	 * @return a service that refuses a comparison, saying why, when the check refuses the program, and otherwise
	 *   performs it with the accepted program
	 */
	private static SessionRequestBroker.HookComparisonService withCheckedGit(
		SessionRequestBroker.HookComparisonService comparisons, ChildBound bound, Optional<String> askingThread,
		RequestedRunner.ProgramCheck git)
	{
		return (request, probe, scratch) ->
		{
			AtomicReference<Path> checked = new AtomicReference<>();
			bound.parentPolicy(askingThread, probe, readings -> git.requireTrusted(readings).ifPresent(checked::set));
			try (Git.ProgramChoice _ = useGit(checked.get()))
			{
				return comparisons.compare(request, probe, scratch);
			}
		};
	}

	/**
	 * Serves the session's requests through a site until its harness process ends.
	 *
	 * @param session the session
	 * @param site    the site that the broker serves
	 * @param host    what the plugin gives the server
	 * @param errors  receives the notice about the harness's version, if there is one, then a line once the server
	 *                serves the session, and each difference from the facts about that version that a later reading of
	 *                the session's policy detects
	 * @throws IOException if a request cannot be answered
	 */
	private static void serve(Session session, ServerSite site, Host host, PrintWriter errors) throws IOException
	{
		try (SessionRequestBroker broker = new SessionRequestBroker(site))
		{
			// This server holds the session's lock, so the server that took an unanswered request has ended
			broker.endRequestsOfEndedServer();
			printVersionNotice(session.policy(), productName(host.harness()), errors);
			errors.println("The request server serves this " + productName(host.harness()) +
				" session's launches until the session ends.");
			while (host.processes().isAlive(session.harness()))
			{
				broker.scan();
				printLaterDifferences(session.policy(), errors);
				host.pause().pause();
			}
		}
		finally
		{
			// Requests that were still being answered when the broker closed have read the policy by now
			printLaterDifferences(session.policy(), errors);
		}
	}

	/**
	 * Prints each difference between the session and the facts about its harness's version that readings of the policy
	 * have detected since the version notice and that has not been printed.
	 *
	 * @param policy the session's policy source
	 * @param errors receives the differences, one on each line
	 */
	private static void printLaterDifferences(ParentPolicySource policy, PrintWriter errors)
	{
		policy.laterVersionDifferences().forEach(errors::println);
	}

	/**
	 * Prints what a session's policy source tells about the version of its harness. A check that fails is reported as
	 * not made, with its cause, and does not stop the server, because the notice changes nothing that the server does.
	 *
	 * @param policy      the session's policy source
	 * @param productName the name of the session's harness as its user knows it
	 * @param errors      receives the notice, or why the version could not be checked
	 */
	private static void printVersionNotice(ParentPolicySource policy, String productName, PrintWriter errors)
	{
		try
		{
			policy.versionNotice().ifPresent(errors::println);
		}
		catch (PolicyRefusal e)
		{
			errors.println("CAT could not check the version of " + productName + ". " + e.messageFor(productName));
		}
		catch (IOException e)
		{
			errors.println("CAT could not check the version of " + productName + ": " + e);
		}
	}

	/**
	 * Creates a directory, or confirms that one, not a link, already holds its place.
	 *
	 * @param directory the directory
	 * @return {@code directory}
	 * @throws IOException if the directory cannot be created, or something other than a directory holds its place
	 */
	private static Path directory(Path directory) throws IOException
	{
		if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
			Files.createDirectory(directory);
		return directory;
	}

	/**
	 * Confirms that the server runs outside the session's sandbox by creating and deleting a file in its plugin's
	 * folder. The folder belongs to the user, and the policy check that follows refuses a session whose sandbox lets
	 * its commands write it, so a file that can be created there shows that no sandbox confines the server.
	 *
	 * @param plugin    the folder of the plugin that holds the server
	 * @param sandboxed returns why the server runs inside the session's sandbox
	 * @throws SessionRefusedException if the file cannot be created or deleted
	 */
	private static void requireOutsideSandbox(Path plugin, Supplier<String> sandboxed) throws SessionRefusedException
	{
		try
		{
			Path probe = Files.createTempFile(plugin, ".sandbox-probe-", "");
			Files.delete(probe);
		}
		catch (IOException e)
		{
			throw new SessionRefusedException(sandboxed.get(), e);
		}
	}

	/**
	 * The site of a session whose request server serves its commands' requests.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param requests     the directory into which the session's commands write their requests
	 * @param responses    the directory that holds one response directory per request
	 * @param slots        the slots, each a results folder, that the requested sessions take, which the server empties
	 *                     for each session
	 * @param fileLocks    coordinates access to slot startup records
	 * @param bound        bounds each requested session by the session's policy
	 * @param askingThread the thread of the session that runs the server, or empty for its main thread
	 * @param session      the CAT session directory of the session that runs the server, in the project that the
	 *                     session's transcript names
	 * @param worktrees    carries out the session's worktree requests
	 * @param ownerHarness the harness of the session this server serves
	 * @param runners      selects the installed runner for each requested harness of each launch
	 * @param cleanup      removes temporary policy probe directories
	 * @param hookComparison the authenticated hook comparison service, when available
	 * @param status       reports what the session's sandbox lets its commands do with each folder on {@code PATH}
	 * @param probes       the folder in which the session's commands create the files of their sandbox probes
	 * @param git          checks the Git program that carries out each worktree request
	 */
	private record ServerSite(Path requests, Path responses, SessionSlots slots, FileLocks fileLocks, ChildBound bound,
		Optional<String> askingThread, SessionDirectory session, WorktreeService worktrees,
		String ownerHarness, LoginRunners runners, TemporaryDirectories cleanup,
		Optional<SessionRequestBroker.HookComparisonService> hookComparison, SandboxStatus status, Path probes,
		RequestedRunner.ProgramCheck git)
		implements SessionRequestBroker.Site
	{
		/**
		 * Finds no denial of a launch: the session whose requests this server serves was not started by a request, and
		 * what its own policy denies it reading is part of the bound of the sessions that it requests.
		 *
		 * @param path the real path
		 * @return empty
		 */
		@Override
		public Optional<Path> launchDenial(Path path)
		{
			return Optional.empty();
		}

		/**
		 * Names no path: no request's {@code --deny-read} started the session whose requests this server serves.
		 *
		 * @return an empty list
		 */
		@Override
		public List<Path> namedLaunchDenials()
		{
			return List.of();
		}

		/**
		 * Takes the sandbox probe of the command that sent a request from the session's probe folder.
		 *
		 * @param id    the request's name
		 * @param value the probe value that the request carries, or empty if it carries none or carries one of another
		 *              form
		 * @return the outcome; a request without a value counts as one whose command could not create its file
		 */
		@Override
		public Optional<CommandProbe> probe(String id, Optional<String> value)
		{
			return Optional.of(SandboxProbes.take(probes, id, value));
		}

		/**
		 * Carries out a worktree request as {@link #worktree(WorktreeRequest, Optional)} does, for a requesting command
		 * that could not create its probe file.
		 *
		 * @param request the request
		 * @return the response
		 */
		@Override
		public WorktreeResponse worktree(WorktreeRequest request)
		{
			return worktree(request, Optional.of(new CommandProbe(probes, false)));
		}

		/**
		 * Carries out a worktree request on a campaign of the session's own {@code optimizer} directory, once the
		 * policy that the requesting command's probe selects shows that the session's commands cannot write the
		 * repository's configuration or hooks, with the Git program that the check accepts under that policy.
		 *
		 * @param request the request
		 * @param probe   the outcome of the requesting command's sandbox probe
		 * @return the response
		 */
		@Override
		public WorktreeResponse worktree(WorktreeRequest request, Optional<CommandProbe> probe)
		{
			AtomicReference<Path> checked = new AtomicReference<>();
			ParentPolicy policy;
			try
			{
				policy = bound.parentPolicy(askingThread, probe,
					readings -> git.requireTrusted(readings).ifPresent(checked::set));
			}
			catch (IOException e)
			{
				return WorktreeResponse.refused(String.valueOf(e.getMessage()));
			}
			try (Git.ProgramChoice _ = useGit(checked.get()))
			{
				return worktrees.serve(request, session.projectRoot(), session.campaigns(), Optional.of(policy));
			}
		}

		/**
		 * Reads the policy of the session that runs the server, which the session's commands cannot read from inside
		 * the session's sandbox, as the server reads it for a launch.
		 *
		 * @return the snapshots and the current reading
		 * @throws SessionRefusedException if the policy cannot be read safely
		 */
		@Override
		public List<ParentPolicy> ownerPolicies() throws SessionRefusedException
		{
			return bound.readings(askingThread);
		}

		/**
		 * Reads the policy of the session that runs the server, as {@link #ownerPolicies()} does, with the requesting
		 * command's probe deciding whether a sandbox confines the session's commands.
		 *
		 * @param probe the outcome of the requesting command's sandbox probe
		 * @return the readings that the probe selects
		 * @throws SessionRefusedException if the policy cannot be read safely
		 */
		@Override
		public List<ParentPolicy> ownerPolicies(Optional<CommandProbe> probe) throws SessionRefusedException
		{
			return bound.readings(askingThread, probe);
		}

		@Override
		public RequestLimits limits()
		{
			// The session packs each request inside its own sandbox, from files that it may read
			return RequestLimits.UNBOUNDED;
		}

		@Override
		public LaunchRequest read(JsonMapper json, Path inputs, Predicate<Path> omitted) throws IOException
		{
			return RequestArchive.readServed(json, inputs, omitted);
		}

		@Override
		public Optional<String> refusal(int accepted)
		{
			// The session's own requests have no caller that limits them
			return Optional.empty();
		}

		@Override
		public int acceptedBefore()
		{
			// The session's own requests have no caller that limits them, so nothing counts them
			return 0;
		}

		@Override
		public void accepted(JsonMapper json, int accepted)
		{
			// No caller limits the session's requests, so there is nothing to state
		}

		@Override
		public SessionSlots slots()
		{
			return slots;
		}

		/**
		 * Applies the request's own choices of the session's requests, capacity wait, concurrency and source home, and
		 * bounds the session by the intersection of the session's policy and what the new session needs,
		 * which refuses a session whose credential is in a file that the session's policy denies reading.
		 *
		 * @param request       the request
		 * @param resultsFolder the request's results folder
		 * @return the prepared launch
		 * @throws SessionRefusedException if the session's policy cannot be read safely or does not allow what the new
		 *                                 session needs
		 * @throws IOException             if what the new session needs cannot be determined, or the bound cannot be
		 *                                 written
		 */
		@Override
		public RequestedRunner.Start prepare(LaunchRequest request, Path resultsFolder) throws IOException
		{
			return prepare(request, Optional.empty(), resultsFolder);
		}

		/**
		 * Prepares a launch as {@link #prepare(LaunchRequest, Path)} does, with the sandbox probe of the command that
		 * asks for the session deciding whether a sandbox confines the session that runs the server where the probe
		 * counts. The runner that the prepared launch starts receives the Git program that the server's check of the
		 * session's policy accepts.
		 * <p>
		 * A requested session of a harness other than Codex may request further sessions, including Codex ones, only if
		 * the check of the Codex runner files and of the {@code codex} program accepts both under the session's policy.
		 * Its runner then receives that program. Otherwise it is started without the permission to request sessions, and
		 * its runner receives the reason, with which it refuses each request that the session makes.
		 * A Codex session's server checks no Codex runner files of its own, as for a Codex session that it requests
		 * directly. When no Codex installation is found, the requested session may request sessions and its runner
		 * receives no {@code codex} program.
		 * <p>
		 * A requested session that has a sandbox may not read the directory of the requests' responses, whose copies of
		 * the requesting session's files can include key files of another request. The evidence that its own request
		 * names stays readable.
		 *
		 * @param request       the request
		 * @param probe         the outcome of the asking command's sandbox probe, or empty if the site takes none
		 * @param resultsFolder the request's results folder
		 * @return the prepared launch
		 * @throws SessionRefusedException if the session's policy cannot be read safely or does not allow what the new
		 *                                 session needs
		 * @throws IOException             if what the new session needs cannot be determined, or the bound cannot be
		 *                                 written
		 */
		@Override
		public RequestedRunner.Start prepare(LaunchRequest request, Optional<CommandProbe> probe, Path resultsFolder)
			throws IOException
		{
			if (request.optimizerSession())
			{
				Optional<String> refusal = sandboxRefusal(probe);
				if (refusal.isPresent())
					throw new SessionRefusedException(refusal.get());
			}
			// Before anything is prepared, so that a refused request changes nothing
			if (request.harnessHome().isPresent())
				HarnessHomeAccess.requireTrusted(request.harnessHome().get(), bound.readings(askingThread, probe));
			RequestedRunner.Resolver launchRunners = runners.forLaunch(probe.orElse(null));
			RequestedRunner.Selection selected = launchRunners.select(request.harness());
			List<String> options = new ArrayList<>();
			request.capacityWait().ifPresent(seconds ->
				options.addAll(List.of("--capacity-wait", String.valueOf(seconds))));
			request.maximumConcurrency().ifPresent(maximum ->
				options.addAll(List.of("--max-concurrency", String.valueOf(maximum))));
			options.addAll(request.authentication().arguments());
			boolean codexCheckNeeded = request.sessionRequests() > 0 &&
				!request.harness().equals(Harness.CODEX.commandName());
			AtomicReference<String> codexRefusal = new AtomicReference<>();
			AtomicReference<Path> checkedProgram = new AtomicReference<>();
			AtomicReference<Path> checkedGit = new AtomicReference<>();
			ChildPolicy child = bound.bound(request.harness(), resultsFolder, request.deniedReads(),
				request.extraPermissions(), askingThread, probe,
				runnerNeeds(selected.start(), request.authentication(), request.harnessHome(), cleanup),
				policies ->
				{
					if (!ownerHarness.equals(request.harness()))
						selected.requireTrusted(policies);
					selected.programCheck().requireTrusted(policies).ifPresent(checkedProgram::set);
					git.requireTrusted(policies).ifPresent(checkedGit::set);
					if (codexCheckNeeded)
						codexRequestsRefusal(launchRunners, policies, checkedProgram).ifPresent(codexRefusal::set);
				});
			// The bound reads the session's policy again, so the new session can have a sandbox that the check above did not
			// see
			if (request.harnessHome().isPresent())
				HarnessHomeAccess.requireNoShare(request.harnessHome().get(), child.sandboxed());
			// The request chooses the new session's project folder, so a requester with a sandbox restricts its files
			if (child.sandboxed())
			{
				options.addAll(List.of(RunnerArguments.SANDBOXED_REQUESTER_PROJECT_OPTION,
					session.projectRoot().toString()));
				// Each response directory holds its request's copies of the requester's files, key files among them, which
				// no other requested session may read
				options.addAll(List.of(RunnerArguments.CAT_FOLDER_DENY_READ_OPTION, responses.toString()));
			}
			String withheldReason = null;
			if (codexRefusal.get() == null)
			{
				if (request.sessionRequests() > 0)
					options.addAll(List.of("--session-requests", String.valueOf(request.sessionRequests())));
				if (request.requestDepth() > 0)
					options.addAll(List.of("--request-depth", String.valueOf(request.requestDepth())));
			}
			else
				withheldReason = SessionRequestAccess.withheldRequestsReason(codexRefusal.get());
			Path folder = Files.createTempDirectory(Files.createDirectories(resultsFolder), ".policy-bound-");
			List<String> added = WithheldRequestsReasonFile.runnerArguments(CheckedProgramFile.runnerArguments(
				PolicyBoundFile.boundArguments(JsonMapper.builder().build(), options, folder, child), folder,
				checkedProgram.get()), folder, withheldReason);
			return (base, directory) ->
			{
				List<String> arguments = new ArrayList<>(base);
				arguments.addAll(added);
				try (Git.ProgramChoice _ = useGit(checkedGit.get()))
				{
					return selected.start().run(arguments, directory);
				}
			};
		}

		/**
		 * Returns why a requested session of a harness other than Codex may request no session, since its requests may be
		 * for Codex sessions, which its runner starts outside any sandbox. It may request sessions when the session's
		 * policy has no sandbox, when no Codex installation is found, or when the check accepts the Codex runner files and
		 * the {@code codex} program.
		 *
		 * @param launchRunners selects the runners of the launch
		 * @param policies      the individual policies of the session that runs the server
		 * @param program       receives the {@code codex} program that the check accepts, if it checks one
		 * @return what the check found, without a final period, or empty if the requested session may request sessions
		 */
		private Optional<String> codexRequestsRefusal(RequestedRunner.Resolver launchRunners, List<ParentPolicy> policies,
			AtomicReference<Path> program)
		{
			if (policies.stream().noneMatch(ParentPolicy::sandboxed))
				return Optional.empty();

			String codexHarness = Harness.CODEX.commandName();
			RequestedRunner.Selection codex;
			try
			{
				codex = launchRunners.select(codexHarness);
			}
			catch (IOException _)
			{
				// Nothing to check. The requested session's runner receives no program, without which it starts no Codex
				// session under a sandbox.
				return Optional.empty();
			}
			try
			{
				if (!ownerHarness.equals(codexHarness))
					codex.requireTrusted(policies);
				codex.programCheck().requireTrusted(policies).ifPresent(program::set);
				return Optional.empty();
			}
			catch (PolicyRefusal e)
			{
				return Optional.of(e.reason() + ". " + e.fix());
			}
			catch (IOException e)
			{
				return Optional.of("CAT could not check them: " + e);
			}
		}

		/**
		 * Returns why the session cannot run what needs a sandbox, from the session's own policy.
		 *
		 * @return the reason, or empty if the session's commands run in a sandbox
		 * @throws SessionRefusedException if the session's policy cannot be read safely
		 */
		@Override
		public Optional<String> sandboxRefusal() throws SessionRefusedException
		{
			return sandboxRefusal(Optional.empty());
		}

		/**
		 * Returns why the session cannot run what needs a sandbox, with the sandbox probe of the asking command deciding
		 * whether a sandbox confines the session where the probe counts.
		 *
		 * @param probe the outcome of the asking command's sandbox probe, or empty if the site takes none
		 * @return the reason, or empty if the session's commands run in a sandbox
		 * @throws SessionRefusedException if the session's policy cannot be read safely
		 */
		@Override
		public Optional<String> sandboxRefusal(Optional<CommandProbe> probe) throws SessionRefusedException
		{
			return bound.sandboxRefusal(askingThread, probe);
		}

		@Override
		public String sandboxStatus() throws IOException
		{
			return sandboxStatus(Optional.empty());
		}

		/**
		 * Reports what the session's sandbox lets its commands do with each folder on {@code PATH}, as the server's
		 * harness reads the session outside its sandbox. A request whose command ran no probe counts as one whose
		 * write was denied.
		 *
		 * @param probe the outcome of the {@code sandbox-status} command's sandbox probe, or empty if the site takes none
		 * @return the report
		 * @throws IOException if the report cannot be made
		 */
		@Override
		public String sandboxStatus(Optional<CommandProbe> probe) throws IOException
		{
			return status.report(probe.orElseGet(() -> new CommandProbe(probes, false)));
		}

		@Override
		public String closedStatus()
		{
			return "failed";
		}

		@Override
		public String closedReason()
		{
			return "ended";
		}

		@Override
		public String unknownSession(String sessionId) throws IOException
		{
			// Only the session that started a nested session can resume it, so name the session whose server retains it
			Path own = session.directory();
			Path sessions = own.getParent();
			if (sessions != null && Files.isDirectory(sessions, LinkOption.NOFOLLOW_LINKS))
			{
				List<Path> siblings;
				try (Stream<Path> entries = Files.list(sessions))
				{
					siblings = entries.sorted().toList();
				}
				for (Path sibling : siblings)
				{
					if (sibling.equals(own) || !Files.isDirectory(sibling.resolve(RUNS), LinkOption.NOFOLLOW_LINKS))
						continue;
					SessionSlots other = new SessionSlots(sibling.resolve(RUNS), HarnessCapacity.MAXIMUM_CONCURRENCY,
						new ProcessHandleLiveness());
					if (other.retains(sessionId))
					{
						return "The session " + sessionId + " was interrupted in a nested session that the session " +
							sibling.getFileName() + " started, and only that session can resume it";
					}
				}
			}
			return "No interrupted nested session that this session started records the session " + sessionId + ", so it " +
				"cannot be resumed";
		}

		@Override
		public void taken(Path file) throws IOException
		{
			// The response directory marks the request as taken until the requester removes it with its results, so a
			// request that stayed would be taken again once its response is gone
			Files.deleteIfExists(file);
		}
	}
}
