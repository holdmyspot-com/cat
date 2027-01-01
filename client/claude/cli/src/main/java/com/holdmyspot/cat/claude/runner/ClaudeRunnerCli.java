package com.holdmyspot.cat.claude.runner;

import static com.holdmyspot.cat.claude.ClaudePluginInfo.HARNESS_ID;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.ClaudeConfiguration;
import com.holdmyspot.cat.claude.optimizer.ClaudeInstalledCopies;
import com.holdmyspot.cat.common.CommandLineArguments;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.JvmScope;
import com.holdmyspot.cat.common.MainJvmScope;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionHarness;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessArtifact;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.HarnessCapacityWaitExpiredException;
import com.holdmyspot.cat.common.runner.HarnessMarkers;
import com.holdmyspot.cat.common.runner.HarnessRunnerBridge;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.InstalledCopies;
import com.holdmyspot.cat.common.runner.InvalidArgumentsException;
import com.holdmyspot.cat.common.runner.LaunchRoute;
import com.holdmyspot.cat.common.runner.MainHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.NestedSessionLaunch;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.NestedSessionStarter;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.ProcessTreeStop;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.RequestedSessionStarter;
import com.holdmyspot.cat.common.runner.RunnerRelay;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.policy.CheckedHarnessPrograms;
import com.holdmyspot.cat.common.runner.policy.CheckedProgramFile;
import com.holdmyspot.cat.common.runner.policy.ChildNeedsReport;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.HarnessHomeAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.PluginAccess;
import com.holdmyspot.cat.common.runner.policy.PolicyBoundFile;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.stream.Stream;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the Claude JSONL bridge.
 */
public final class ClaudeRunnerCli
{
	/**
	 * The identifier of the Codex harness.
	 */
	static final String CODEX_ID = "codex";
	/**
	 * The markers of the harnesses whose sessions run a command: Claude Code sets {@code CLAUDECODE} to {@code 1} in the
	 * environment of the commands that it runs, and Codex sets {@code CODEX_THREAD_ID} to the ID of the thread whose
	 * command it runs.
	 */
	public static final HarnessMarkers MARKERS = new HarnessMarkers(List.of(
		HarnessMarkers.Marker.equalTo(HARNESS_ID, "CLAUDECODE", "1"),
		HarnessMarkers.Marker.notBlank(CODEX_ID, "CODEX_THREAD_ID")));
	/**
	 * How often a launch inside a nested session checks the requested session's progress.
	 */
	private static final Duration REQUEST_POLL = Duration.ofMillis(100);

	/**
	 * Prints the usage, verifies an artifact, or serves JSONL turns through one persistent isolated Claude process, as
	 * the arguments select. The launcher always runs the artifact that holds it and the {@code claude} command that the
	 * {@code PATH} finds: before anything else, it refuses {@code --artifact} with exit status
	 * {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} unless it forwards the launch as a session request. It also
	 * refuses, with the same status, any launch that starts a session on a platform where Claude Code cannot sandbox
	 * the session, or whose project is the user's home folder or contains it.
	 * <p>
	 * With {@code --verify-artifact} and an artifact, it verifies the artifact and prints its folder.
	 * <p>
	 * With {@code --resolve-profile --artifact <path> --agent <name>}, it prints the model and effort that the CAT
	 * agent definition of that name in that artifact names, as {@link #resolveProfile} does, and starts nothing. The
	 * launch is not refused for its {@code --artifact}, which only chooses the definition to read. It exits with status
	 * {@value HarnessRunnerOptions#ABSENT_AGENT_STATUS} if the artifact defines no such agent.
	 * <p>
	 * Every other launch goes along its route, as {@link #launch(String[], Map, Waiting, Reader, OutputStream,
	 * PrintWriter)} describes, and the launcher exits with the launch's status. If the launch fails, for example
	 * because the harness refuses to start the session, the launcher prints why, without a stack trace, and exits with
	 * status {@value HarnessRunnerOptions#FAILED_LAUNCH_STATUS}.
	 * <p>
	 * With {@value ChildNeedsReport#OPTION} and a file, optionally followed by the launch's
	 * {@value AuthenticationOptions#HOME_OPTION}, it writes what a
	 * Claude child session with that source home needs to that file, as {@link #reportChildNeeds} reports it, for the
	 * request server that asks before it starts the child, and starts nothing. When it cannot determine them, it prints
	 * the reason and exits with status {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS}.
	 *
	 * @param args the command's options
	 * @throws IOException if runner startup, the harness, or bridge I/O fails
	 */
	public static void main(String[] args) throws IOException
	{
		args = CommandLineArguments.recover(args);
		Map<String, String> environment = Platform.current().environment(System.getenv());
		if (refusesLaunch(args, Path.of("").toAbsolutePath(), environment, Platform.current(),
			new PrintWriter(System.err, true, UTF_8)))
			System.exit(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
		if (args.length == 1 && args[0].equals("--help"))
		{
			System.out.println(HarnessRunnerOptions.usage("claude-runner"));
			return;
		}
		if (args.length == 2 && args[0].equals("--verify-artifact"))
		{
			System.out.println(HarnessArtifact.validate(Path.of(args[1]), Path.of(".claude-plugin/plugin.json")));
			return;
		}
		if (args.length > 0 && args[0].equals("--resolve-profile"))
		{
			int status = resolveProfile(args, new PrintWriter(System.out, true, UTF_8), errors());
			if (status != 0)
				System.exit(status);
			return;
		}
		if (args.length >= 2 && args[0].equals(ChildNeedsReport.OPTION))
		{
			if (!MARKERS.running(environment).isEmpty())
			{
				errors().println(LaunchRoute.internalOptionRefusal(args).orElseThrow());
				System.exit(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			}
			int status;
			String[] needsArgs = args;
			try (HarnessRunnerScope scope = new MainHarnessRunnerScope(environment, Pause::sleeping))
			{
				String[] needsOptions = Arrays.copyOfRange(needsArgs, 2, needsArgs.length);
				status = HarnessRunnerOptions.reportingFailures(() -> reportChildNeeds(scope, environment,
					Path.of(needsArgs[1]), AuthenticationOptions.parseAlone(HarnessRunnerOptions.withoutHarnessHome(
						needsOptions)), PluginDirectory.of(ClaudeRunnerCli.class), errors(),
					HarnessRunnerOptions.harnessHomeOption(needsOptions)), errors());
			}
			if (status != 0)
				System.exit(status);
			return;
		}
		String[] launch = args;
		ProcessTreeStop.onExit();
		System.exit(HarnessRunnerOptions.reportingFailures(() -> launch(launch, environment, Pause::sleeping,
			new InputStreamReader(System.in, UTF_8), System.out, errors()), errors()));
	}

	/**
	 * Writes what a Claude child session with a launch's source home needs to a file, as
	 * {@link ClaudeRunner#childNeeds(HarnessRunnerScope, Map, ClaudeAuthentication)} reports it, or refuses when it
	 * cannot be determined or the source home would refuse the launch, as {@link ClaudeAuthentication#read} decides.
	 *
	 * @param scope          the process scope
	 * @param environment    the caller's environment
	 * @param file           the file to write
	 * @param authentication the launch's choice of source home
	 * @param plugin         the folder of the Claude Code plugin that holds the runner
	 * @param errors         receives the reason, as one line, when the needs cannot be determined
	 * @return {@code 0} if the needs were written, or {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if they
	 *   cannot be determined or the source home refuses the launch, in which case no file is written
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the file cannot be written
	 */
	public static int reportChildNeeds(HarnessRunnerScope scope, Map<String, String> environment, Path file,
		AuthenticationOptions authentication, Path plugin, PrintWriter errors) throws IOException
	{
		return reportChildNeeds(scope, environment, file, authentication, plugin, errors, null);
	}

	/**
	 * Writes what a Claude child session needs to a file, as the overload without {@code harnessHome} does, for a child
	 * that runs in a harness home of the caller's choice when {@code harnessHome} is not null. Such a child takes its
	 * login from the folder, so the launch's source home is not read.
	 *
	 * @param scope          the process scope
	 * @param environment    the caller's environment
	 * @param file           the file to write
	 * @param authentication the launch's choice of source home
	 * @param plugin         the folder of the Claude Code plugin that holds the runner
	 * @param errors         receives the reason, as one line, when the needs cannot be determined
	 * @param harnessHome    the child's harness home, or {@code null}
	 * @return {@code 0} if the needs were written, or {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if they
	 *   cannot be determined, in which case no file is written
	 * @throws NullPointerException if any of the arguments other than {@code harnessHome} are null
	 * @throws IOException          if the file cannot be written
	 */
	public static int reportChildNeeds(HarnessRunnerScope scope, Map<String, String> environment, Path file,
		AuthenticationOptions authentication, Path plugin, PrintWriter errors, Path harnessHome) throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(scope, "scope").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(file, "file").isNotNull();
		requireThat(authentication, "authentication").isNotNull();
		requireThat(errors, "errors").isNotNull();
		ChildNeedsReport needs;
		try
		{
			ClaudeAuthentication childAuthentication;
			if (harnessHome != null)
				childAuthentication = ClaudeAuthentication.ofHarnessHome(scope.json(), harnessHome, environment,
						Platform.current());
			else
			{
				childAuthentication = ClaudeAuthentication.read(scope.json(), authentication, environment,
					Platform.current(), plugin);
			}
			needs = ClaudeRunner.childNeeds(scope, environment, childAuthentication);
		}
		catch (IOException e)
		{
			errors.println(e.getMessage());
			return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
		}
		needs.write(scope.json(), file);
		return 0;
	}

	/**
	 * Runs one launch along the route that {@link LaunchRoute#decide(String, String, Set, String[], Map)} gives it.
	 * The launcher refuses what it must before it calls this method. The routes are:
	 * <ul>
	 * <li>Inside a nested session whose runner lets its session request sessions, the launch becomes a session request:
	 * the
	 *   nested session's own runner starts the session outside the nested session's sandbox, and this command returns its
	 *   transcript and receipt.</li>
	 *   <li>Inside a nested session whose runner lets its session request none, the launch is refused.</li>
	 *   <li>When a harness runs the command, a launch that names an option that only CAT's own starters pass is
	 *   refused.</li>
	 *   <li>When Claude Code runs the command outside a nested session, the launch becomes a request to the session's
	 *   {@link RequestServer}, which starts the session outside the session's sandbox, and this command writes its
	 *   transcript, receipt and results copy. Without a request server that serves the session, the launch is refused.
	 *   </li>
	 *   <li>When only Codex runs the command, the launch is refused: this plugin's request server serves no Codex
	 *   session, and the message names the Codex plugin's runner instead.</li>
	 *   <li>A launch that names {@value PolicyBoundFile#OPTION}, as CAT's own starters, such as a nested session's
	 *   runner, name it, serves its session in this process within that bound.</li>
	 *   <li>Otherwise no harness session runs the command, as in a terminal or a script, and the launch is refused
	 *   with a message that says to run it from a Claude Code or Codex session.</li>
	 * </ul>
	 *
	 * @param args        the launch's options
	 * @param environment the launcher's environment
	 * @param waiting     the process's waiting
	 * @param input       the launch's records when it names no {@code --input}
	 * @param output      receives the session's records when the launch names no {@code --output}
	 * @param errors      receives why the launch was refused or did not complete
	 * @return the launch's exit status: {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if it is refused
	 * @throws NullPointerException      if any of the arguments are null
	 * @throws InvalidArgumentsException if the launch's options are invalid
	 * @throws IOException               if what the session needs cannot be determined, the launch cannot be
	 *                                   forwarded or bounded, or runner startup, the harness, or bridge I/O fails
	 */
	public static int launch(String[] args, Map<String, String> environment, Waiting waiting, Reader input,
		OutputStream output, PrintWriter errors) throws IOException
	{
		requireThat(environment, "environment").isNotNull();
		return launch(args, environment, waiting, input, output, errors,
			() -> PluginDirectory.of(ClaudeRunnerCli.class), installedCopies(environment),
			linkNotices -> ToolScope.forSession(environment, SessionHarness.installed(), waiting, linkNotices));
	}

	/**
	 * Runs one launch along the route that {@link LaunchRoute#decide(String, String, Set, String[], Map)} gives it,
	 * as {@link #launch(String[], Map, Waiting, Reader, OutputStream, PrintWriter)} runs it.
	 *
	 * @param args        the launch's options
	 * @param environment the launcher's environment
	 * @param waiting     the process's waiting
	 * @param input       the launch's records when it names no {@code --input}
	 * @param output      receives the session's records when the launch names no {@code --output}
	 * @param errors      receives why the launch was refused or did not complete
	 * @param plugin      returns the absolute folder of the plugin that holds the launcher
	 * @param installed   finds the folders of the installed Claude Code plugin
	 * @param scopes      opens the tool scope of the session that runs the command, which gives its CAT session
	 *                    directory
	 * @return the launch's exit status: {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if it is refused
	 * @throws NullPointerException      if any of the arguments are null
	 * @throws InvalidArgumentsException if the launch's options are invalid
	 * @throws IOException               if what the session needs cannot be determined, the launch cannot be
	 *                                   forwarded or bounded, or runner startup, the harness, or bridge I/O fails
	 */
	public static int launch(String[] args, Map<String, String> environment, Waiting waiting, Reader input,
		OutputStream output, PrintWriter errors, Supplier<Path> plugin, InstalledCopies installed,
		RequestServer.SessionScope scopes) throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(installed, "installed").isNotNull();
		requireThat(scopes, "scopes").isNotNull();
		requireThat(args, "args").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		requireThat(input, "input").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(errors, "errors").isNotNull();
		return switch (LaunchRoute.decide(HARNESS_ID, HARNESS_ID, MARKERS.running(environment), args, environment))
		{
			case LaunchRoute.Forward(Path requests) -> SessionRequestForwarder.forward(HARNESS_ID, args, input,
				requests, waiting.every(REQUEST_POLL), output, errors);
			case LaunchRoute.Refused(String reason) ->
			{
				errors.println(reason);
				yield HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
			}
			case LaunchRoute.Served _ -> RequestServer.forward(HARNESS_ID, args, plugin.get(), installed,
				scopes, input, waiting.every(REQUEST_POLL), output, errors);
			case LaunchRoute.Bounded _ -> serveInProcess(args, plugin.get(), environment, waiting, input, output,
				errors);
		};
	}

	/**
	 * Returns what finds the installed Claude Code plugin through Claude Code's install records, in the configuration
	 * directory that Claude Code uses for the environment.
	 *
	 * @param environment the launcher's environment
	 * @return what finds the installed copies
	 * @throws NullPointerException if {@code environment} is null
	 */
	public static InstalledCopies installedCopies(Map<String, String> environment)
	{
		requireThat(environment, "environment").isNotNull();
		return () -> ClaudeInstalledCopies.in(ClaudeConfiguration.resolveDirectory(
			Platform.current().homeDirectory(environment), environment.get("CLAUDE_CONFIG_DIR"))).find();
	}

	/**
	 * Returns a writer for the launcher's standard error that flushes each line.
	 *
	 * @return the writer
	 */
	private static PrintWriter errors()
	{
		return new PrintWriter(System.err, true, UTF_8);
	}

	/**
	 * Serves the launch in this process.
	 *
	 * @param args        the command's options
	 * @param plugin      the absolute folder of the plugin that holds the launcher, which the session installs as CAT
	 * @param environment the launcher's environment, which the launch keeps without the harness markers, so that
	 *                    neither the runner nor the new session takes itself for the session that ran the launcher
	 * @param waiting     the process's waiting
	 * @param input       the bridge input
	 * @param output      the bridge output
	 * @param errors      receives why the session was refused or found no capacity
	 * @return the exit status
	 * @throws IOException if runner startup, the harness, or bridge I/O fails
	 */
	private static int serveInProcess(String[] args, Path plugin, Map<String, String> environment, Waiting waiting,
		Reader input, OutputStream output, PrintWriter errors) throws IOException
	{
		args = HarnessRunnerOptions.withArtifact(args, plugin);
		environment = MARKERS.without(environment);
		Path home = Platform.current().homeDirectory(environment);
		try (JvmScope process = new MainJvmScope(environment, waiting))
		{
			serve(process, args, new BufferedReader(input), new OutputStreamWriter(output, UTF_8), errors,
				environment, maximum -> HarnessCapacity.forHome(process.fileLocks(), home, HARNESS_ID, maximum,
					process.waiting()));
			return 0;
		}
		catch (HarnessCapacityWaitExpiredException e)
		{
			errors.println(e.getMessage());
			return HarnessCapacityWaitExpiredException.EXIT_STATUS;
		}
		catch (SessionRefusedException e)
		{
			errors.println(e.getMessage());
			return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
		}
	}

	/**
	 * Refuses a launch that names {@code --artifact}, other than inside a nested session whose runner lets its session
	 * request sessions. There every launch becomes a session request, whose runner ignores the option.
	 *
	 * @param args        the launch's options
	 * @param environment the launcher's environment
	 * @param errors      receives the reason for a refusal
	 * @return {@code true} if the launch is refused
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static boolean refusesOverride(String[] args, Map<String, String> environment, PrintWriter errors)
	{
		requireThat(args, "args").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(errors, "errors").isNotNull();
		String requests = environment.get(SessionRequestAccess.REQUESTS_VARIABLE);
		if (requests != null && !requests.isBlank())
			return false;
		return HarnessRunnerOptions.refusesOverride(HARNESS_ID, args, errors);
	}

	/**
	 * Refuses a launch that would start a session, but must not. That is a launch that names {@code --artifact}, as
	 * {@link #refusesOverride} refuses it, and any launch whose project is the user's home folder or contains it, as
	 * {@link HarnessRunnerOptions#refusesHomeProject} decides. No launch is refused for its platform: the session takes
	 * its parent's type of sandbox, which is none on native Windows, where Claude Code may run a sandbox that CAT cannot
	 * reproduce and a request whose asking command that sandbox confines is refused. Printing the usage and verifying an
	 * artifact start no session, so they are never refused for the project.
	 *
	 * @param args             the launch's options
	 * @param workingDirectory the directory from which the launcher was started
	 * @param environment      the launcher's environment
	 * @param platform         the platform that the launcher runs on
	 * @param errors           receives the reason for a refusal
	 * @return {@code true} if the launch is refused
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static boolean refusesLaunch(String[] args, Path workingDirectory, Map<String, String> environment,
		Platform platform, PrintWriter errors)
	{
		requireThat(workingDirectory, "workingDirectory").isNotNull();
		requireThat(platform, "platform").isNotNull();
		if (refusesOverride(args, environment, errors))
			return true;
		boolean startsNothing = args.length == 1 && args[0].equals("--help") ||
			args.length == 2 && args[0].equals("--verify-artifact") ||
			HarnessRunnerOptions.profileRequest(args).isPresent();
		return !startsNothing &&
			HarnessRunnerOptions.refusesHomeProject(args, workingDirectory, environment, platform, errors);
	}

	/**
	 * Prints the model and effort of a CAT agent definition, as {@link HarnessRunnerOptions#resolveProfile} does for
	 * {@code --resolve-profile --artifact <path> --agent <name>}, without starting a harness.
	 *
	 * @param args   the launch's options
	 * @param output receives the profile
	 * @param errors receives the reason for a refusal or a failure
	 * @return the exit status, as {@link HarnessRunnerOptions#resolveProfile} defines it
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static int resolveProfile(String[] args, PrintWriter output, PrintWriter errors)
	{
		return HarnessRunnerOptions.resolveProfile(HARNESS_ID, ".md", args, (artifact, agent) ->
		{
			ClaudeAgentDefinition definition = ClaudeAgentDefinition.load(artifact, agent);
			return new HarnessRunnerOptions.AgentProfile(definition.model(), definition.effort());
		}, output, errors);
	}

	/**
	 * Serves one Claude bridge using caller-provided streams and environment.
	 * <p>
	 * {@code --policy-bound} names the file of the policy that bounds the session's sandbox policy, which CAT's own
	 * starter writes: a nested session's runner, a request server, or the launcher started outside every harness session.
	 * Every session starts through one of them, so a launch without it is refused before it takes a capacity slot or
	 * creates a nested session. A session that the bounded session requests is bounded in turn by the bounded session's
	 * policy.
	 * <p>
	 * The session takes its credential from the launch's source home, which the runner reads first, before it reads a
	 * resumed nested session, takes a capacity slot or creates a nested session. The source files that hold a secret join
	 * the launch's denied reads, so that neither the session nor any session that it requests may read them.
	 * <p>
	 * The runner starts the Git program that the process that started it passed with
	 * {@link Git#passProgramTo(Map)}, or the {@code git} that {@code PATH} names if it passed none.
	 * <p>
	 * The runner runs outside the sandbox of every session above the one that it starts. When such a sandbox exists, it
	 * starts the real file that the {@code claude} passed by the process that started it, as
	 * {@link CheckedHarnessPrograms#passTo(Map)} passes it, or else the {@code claude} on {@code PATH}, leads to. It
	 * refuses the launch, before it takes a capacity slot, if that session's commands may change the file or a symbolic
	 * link on the way to it, and passes the file to the CAT programs that it starts.
	 * <p>
	 * Claude Code runs the session's {@code apiKeyHelper} outside every sandbox. Before it takes a capacity slot, the
	 * runner refuses a helper that {@link ClaudeAuthentication#withTrustedHelper} refuses for the sessions above the one
	 * that it starts. It also refuses a helper that uses something that the started session's own commands may change,
	 * when that session has a sandbox.
	 *
	 * @param process            the process scope, whose lock coordinator and waiting the bridge uses
	 * @param args               bridge options
	 * @param input              the bridge input
	 * @param output             the bridge output
	 * @param errors             receives what the runner reports while it serves, and what opening the session
	 *                           directory says about the links that it removed there
	 * @param environment        the host environment
	 * @param capacityForMaximum creates the shared harness capacity for the {@code --max-concurrency} value that the
	 *                           command selected
	 * @throws NullPointerException    if any argument is null
	 * @throws SessionRefusedException if the launch's source home would refuse the launch, as
	 *                                 {@link ClaudeAuthentication#read} decides; if the launch names no
	 *                                 {@code --policy-bound}; if the launch chose its source home itself and its
	 *                                 requesting session's sandbox denies reading a source file, as
	 *                                 {@link ClaudeAuthentication#requireReadable}
	 *                                 decides; if a sandboxed session above this one may change the {@code claude}
	 *                                 program, or CAT cannot tell which file {@code PATH} names; if the launch resumes
	 *                                 a session whose harness home {@link HarnessHomeAccess#requireTrusted} refuses, or
	 *                                 one of whose plugins {@link PluginAccess#requireTrusted} refuses; if the session's
	 *                                 {@code apiKeyHelper} is refused, as {@link ClaudeAuthentication#withTrustedHelper}
	 *                                 decides or because the session's own commands may change what it uses; or if the
	 *                                 session's sandbox would not confine it as its policy requires
	 * @throws InvalidArgumentsException if the file of extra permissions that the launch names is missing or invalid
	 * @throws IllegalArgumentException  if the passed Git or {@code claude} program is not an absolute path
	 * @throws IOException             if the policy bound cannot be read, or runner startup, the harness, or bridge
	 *                                 I/O fails
	 */
	public static void serve(JvmScope process, String[] args, Reader input, Writer output, PrintWriter errors,
		Map<String, String> environment, IntFunction<HarnessCapacity> capacityForMaximum) throws IOException
	{
		requireThat(process, "process").isNotNull();
		serve(process, args, input, output, errors, environment, capacityForMaximum,
			new ClaudeRunner(process.waiting(), errors));
	}

	/**
	 * Serves one Claude bridge as
	 * {@link #serve(JvmScope, String[], Reader, Writer, PrintWriter, Map, IntFunction)} does, with a runner of the
	 * caller's, for a caller that has no installed CAT plugin for the runner to check, such as a test of the program
	 * that a launch starts.
	 *
	 * @param process            the process scope, whose lock coordinator and waiting the bridge uses
	 * @param args               bridge options
	 * @param input              the bridge input
	 * @param output             the bridge output
	 * @param errors             receives what opening the session directory says about the links that it removed there
	 * @param environment        the host environment
	 * @param capacityForMaximum creates the shared harness capacity for the {@code --max-concurrency} value that the
	 *                           command selected
	 * @param runner             starts the session of the launch
	 * @throws NullPointerException      if any argument is null
	 * @throws SessionRefusedException   if the launch is refused, as
	 *                                   {@link #serve(JvmScope, String[], Reader, Writer, PrintWriter, Map,
	 *                                   IntFunction)} decides
	 * @throws InvalidArgumentsException if an option of the launch is missing or invalid
	 * @throws IllegalArgumentException  if the passed Git or {@code claude} program is not an absolute path
	 * @throws IOException               if the policy bound cannot be read, or runner startup, the harness, or bridge
	 *                                   I/O fails
	 */
	public static void serve(JvmScope process, String[] args, Reader input, Writer output, PrintWriter errors,
		Map<String, String> environment, IntFunction<HarnessCapacity> capacityForMaximum, ClaudeRunner runner)
		throws IOException
	{
		requireThat(args, "args").isNotNull();
		requireThat(input, "input").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(errors, "errors").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(process, "process").isNotNull();
		requireThat(capacityForMaximum, "capacityForMaximum").isNotNull();
		requireThat(runner, "runner").isNotNull();
		try (Git.ProgramChoice _ = Git.usePassedProgram(environment);
		     ToolScope scope = ToolScope.forSession(environment, SessionHarness.installed(), process.waiting(),
			     errors::println))
		{
			// The source home decides before anything else, so that a refused launch reads no nested session
			Path plugin = HarnessRunnerOptions.artifactOption(args);
			if (plugin == null)
				throw new InvalidArgumentsException("Missing --artifact");
			plugin = plugin.toAbsolutePath();
			AuthenticationOptions authenticationOptions = AuthenticationOptions.parse(args);
			// A runner that continues a nested session's harness session takes the options that the nested session's start
			// fixed from the nested session
			// A harness home holds its own login, so a launch that names one, or that continues a session that has one,
			// does not need the source home's. A refusal of the source home therefore waits for the nested session's
			// record, and is the launch's refusal if the record names no harness home.
			ClaudeAuthentication authentication = null;
			SessionRefusedException sourceRefusal = null;
			if (HarnessRunnerOptions.harnessHomeOption(args) == null)
			{
				try
				{
					authentication = ClaudeAuthentication.read(scope.json(), authenticationOptions, environment,
						Platform.current(), plugin);
				}
				catch (SessionRefusedException e)
				{
					sourceRefusal = e;
				}
			}
			String[] resumedArguments;
			try
			{
				resumedArguments = NestedSessionLaunch.resumedArguments(scope.json(), HARNESS_ID, args);
			}
			catch (IOException | RuntimeException e)
			{
				if (sourceRefusal == null)
					throw e;
				sourceRefusal.addSuppressed(e);
				throw sourceRefusal;
			}
			Path harnessHome = HarnessRunnerOptions.harnessHomeOption(resumedArguments);
			if (harnessHome != null)
				authentication = ClaudeAuthentication.ofHarnessHome(scope.json(), harnessHome, environment,
						Platform.current());
			else if (sourceRefusal != null)
				throw sourceRefusal;
			args = resumedArguments;
			HarnessRunnerOptions options = authentication.withDeniedReads(options(args, HarnessTemporaryRoot.from(scope)));
			ClaudeAgentDefinition agent = loadAgent(options.catArtifact(ClaudeRunner.MANIFEST), agentName(args));
			List<Path> readOnlyEvidence = readOnlyEvidence(args);
			String instructionFilesMode = instructionFilesMode(args);
			Optional<ClaudeSessionRole> role = sessionRole(args);
			// A Codex session's runner, or a request server that lets this session request sessions, passes on the codex
			// program that a request server checked, which the runners of the sessions that this session requests start
			// instead of searching PATH
			Path checkedProgram = CheckedProgramFile.read(args).orElse(null);
			ChildPolicy bound = policyBound(scope.json(), options, args);
			// A session whose commands can write the harness home could choose the hooks and helper commands that the resumed
			// harness runs outside its sandbox. A resumed session takes the home from the nested session's record, which no
			// request server checked for this launch
			boolean restoresHarnessHome = options.resumeSlot() != null && options.harnessHome() != null;
			if (restoresHarnessHome)
			{
				// The share rule also covers the resumed session's own sandbox, besides the requesters' readings below
				HarnessHomeAccess.requireNoShare(options.harnessHome(), bound.sandboxed());
				HarnessHomeAccess.requireTrusted(options.harnessHome(),
					bound.parentWrites().stream().map(ParentWrites::asParentPolicy).toList());
			}
			// A resumed session loads the plugins that its start chose, which a sandboxed requester may be able to change
			// since then, and their hooks run outside its sandbox
			if (options.resumeSlot() != null)
			{
				for (Path resumedPlugin : options.plugins())
				{
					PluginAccess.requireTrusted(resumedPlugin.toAbsolutePath(),
						bound.parentWrites().stream().map(ParentWrites::asParentPolicy).toList());
				}
			}
			List<ParentPolicy> parentReadings = bound.parentWrites().stream().map(ParentWrites::asParentPolicy).toList();
			Optional<Path> checkedClaude = resolveClaude(parentReadings, environment);
			// The helper runs in the session's project, a copy of these folders, so its relative names are ones in them
			List<Path> projectFolders = Stream.of(options.project(), options.workspace()).
				filter(Objects::nonNull).
				map(Path::toAbsolutePath).
				toList();
			authentication = authentication.withTrustedHelper(scope.json(), parentReadings, projectFolders,
			options.resultsFolder().toAbsolutePath());
			// A nested session's runner passes on its own launch's source home, whose secret files the nested session's
			// policy, and so the bound, denies by design
			if (!authenticationOptions.inherited())
				authentication.requireReadable(bound);
			String claude = checkedClaude.map(Path::toString).orElse("claude");
			ExtraPermissions extraPermissions = HarnessRunnerOptions.readExtraPermissions(scope.json(),
				options.extraPermissions(), RunnerInputFile.digest(args, ExtraPermissions.OPTION).orElse(null));
			String answerSchema = HarnessRunnerOptions.readAnswerSchema(scope.json(), options.answerSchema(),
				RunnerInputFile.digest(args, RunnerArguments.ANSWER_SCHEMA_OPTION).orElse(null));
			FileReplacer replacer = FileReplacer.retrying(process.waiting());
			NestedSessionManager opened = NestedSessionManager.openResultsFolder(process.fileLocks(), options.resultsFolder(),
				Clock.systemUTC(), replacer, options.slotId(),
				HarnessRunnerOptions.startupPermit(args).orElse(null));
			// A nested session in a slot keeps the slot's identifier, so that its paths repeat from one session to the next
			NestedSessionManager manager = inSlot(opened, options.slotId(), args).
				withFolderOrigins(options.folderOrigins());
			// The runners of the sessions that this session requests start the checked claude
			try (CheckedHarnessPrograms.Choice _ = checkedClaude.map(path ->
				CheckedHarnessPrograms.use(HARNESS_ID, path)).orElse(null))
			{
				HarnessCapacity capacity = capacityForMaximum.apply(options.maximumConcurrency());
				serve(scope, options, agent, readOnlyEvidence, instructionFilesMode, role, bound, extraPermissions,
					answerSchema, manager, input, output, runner, claude, environment, replacer, capacity, authentication,
					checkedProgram);
			}
			finally
			{
				manager.closeStartupLease();
			}
		}
	}

	/**
	 * Resolves the {@code claude} program that a runner starts, which runs outside the sandbox of every session above the
	 * one that the runner starts. With such a sandbox, it is the real file that the {@code claude} passed to the runner
	 * leads to, as {@link CheckedHarnessPrograms#passTo(Map)} passes it, or else that the first {@code claude} on
	 * {@code PATH} leads to.
	 *
	 * @param readings    what the commands of the sandboxed sessions above it may write
	 * @param environment the host environment
	 * @return the absolute path of the program's file, or empty when there is no such sandbox, or the environment neither
	 *   passes a program nor sets {@code PATH}, in which case the runner starts the name {@code claude}, which the system
	 *   finds on {@code PATH}
	 * @throws SessionRefusedException  if such a session's commands may change the file or a symbolic link on the way to
	 *                                  it, or CAT cannot tell which file {@code PATH} names
	 * @throws IllegalArgumentException if the passed program is not an absolute path
	 * @throws IOException              if the program cannot be resolved
	 */
	private static Optional<Path> resolveClaude(List<ParentPolicy> readings, Map<String, String> environment)
		throws IOException
	{
		Optional<Path> passed = CheckedHarnessPrograms.passed(HARNESS_ID, environment);
		try
		{
			if (passed.isPresent() && readings.stream().anyMatch(ParentPolicy::sandboxed))
			{
				RequestedRunner.requireTrustedProgram(passed.get(), environment, readings);
				return Optional.of(passed.get().toRealPath());
			}
			return RequestedRunner.ProgramCheck.onSearchPath("claude", environment).requireTrusted(readings);
		}
		catch (PolicyRefusal e)
		{
			throw new SessionRefusedException(e.getMessage(), e);
		}
	}

	/**
	 * Gives a nested-session manager the identifier of the slot that the nested session is in, if it is in one, and has a
	 * nested session in a slot record the launch options that its start fixed, so that a later runner can continue its
	 * harness session.
	 *
	 * @param manager the manager of the results folder
	 * @param slotId  the slot's ID, or {@code null} if the nested session is not in a slot
	 * @param args    the launch's options
	 * @return a manager whose nested sessions all have the slot's identifier, or {@code manager} if the nested session is
	 *         not in a slot
	 */
	private static NestedSessionManager inSlot(NestedSessionManager manager, String slotId, String[] args)
	{
		if (slotId == null)
			return manager;
		return manager.withFixedSlotId(slotId).withLaunchArguments(NestedSessionLaunch.fixedArguments(args));
	}

	/**
	 * Runs one configured bridge and directs its JSONL transcript to the requested destination.
	 *
	 * @param scope the borrowed command scope
	 * @param options parsed shared bridge options
	 * @param agent optional direct CAT agent
	 * @param readOnlyEvidence the validated run's completed evidence, visible without write authority
	 * @param instructionFilesMode the choice of which instruction files load, or an empty string to keep the parent's
	 *   choice
	 * @param role the session's role, or empty for Claude Code's defaults
	 * @param bound the policy that bounds the session's sandbox policy, or {@code null} if nothing bounds it
	 * @param extraPermissions the writes and hosts that the session's commands need beyond what Claude Code needs
	 * @param answerSchema the JSON schema that Claude Code holds each final answer to, or {@code null} if the answers
	 *   follow no schema
	 * @param manager nested-session lifecycle manager
	 * @param input bridge input
	 * @param output bridge output when no durable destination was requested
	 * @param runner starts the session
	 * @param claude the {@code claude} program that the session runs
	 * @param environment host environment
	 * @param replacer replaces the receipt
	 * @param capacity the shared harness capacity
	 * @param authentication the credential that the session takes from the launch's source home
	 * @param checkedProgram the {@code codex} program that a request server checked, which the runners of the sessions
	 *   that the session requests start, or {@code null} if none was checked
	 * @throws IOException if bridge execution or retained-evidence writing fails
	 */
	private static void serve(ToolScope scope, HarnessRunnerOptions options, ClaudeAgentDefinition agent,
		List<Path> readOnlyEvidence,
		String instructionFilesMode, Optional<ClaudeSessionRole> role, ChildPolicy bound,
		ExtraPermissions extraPermissions, String answerSchema, NestedSessionManager manager,
		Reader input, Writer output,
		ClaudeRunner runner, String claude, Map<String, String> environment, FileReplacer replacer,
		HarnessCapacity capacity, ClaudeAuthentication authentication, Path checkedProgram) throws IOException
	{
		assert options != null;
		assert instructionFilesMode != null;
		assert manager != null;
		assert input != null;
		assert output != null;
		assert environment != null;
		assert scope != null;
		assert replacer != null;
		assert runner != null;
		try (HarnessCapacity.Permit _ = acquire(capacity, options))
		{
			AtomicReference<ChildPolicy> policy = new AtomicReference<>();
			Path cat = options.catArtifact(ClaudeRunner.MANIFEST);
			List<Path> trialPlugins = options.trialPlugins(ClaudeRunner.MANIFEST);
			ClaudeRunner launching = runner;
			if (options.sandboxedRequesterProject() != null)
			{
				Path userHome = Platform.current().homeDirectory(environment).toAbsolutePath();
				launching = runner.withRequesterProject(options.sandboxedRequesterProject(), Files.getOwner(userHome),
					userHome, Platform.current());
			}
			ClaudeRunner selected = launching;
			NestedSessionStarter starter = () -> selected.start(cat, options.project(),
				options.workspace(), trialPlugins, manager, claude, environment, options.model(), options.effort(),
				agent, options.installCat(), readOnlyEvidence, options.deniedReads(), instructionFilesMode,
				options.sessionTranscripts(), options.sessionRequests(), bound, policy::set,
				extraPermissions, role.orElse(null), options.resumeSlot(), authentication,
				options.readOnlyLinks(), options.harnessHome(), options.stubDirectory(), answerSchema,
				options.catDenials());
			HarnessRunnerBridge.serve(starter, manager, options, scope.json(), replacer, input, output,
				requestedStarter(scope, options.artifact(), environment, checkedProgram, policy::get));
		}
	}

	/**
	 * Returns how a Claude Code session starts the runner of a nested session that it requests: the runner that
	 * {@link #requestedRunner} returns, bounded by the requesting session's policy.
	 * <p>
	 * When that policy sandboxes the requesting session, the bound that the runner receives also records what the
	 * requesting session's commands may write, so that the requested session's launch trusts no program that they could
	 * have replaced.
	 * <p>
	 * Under a sandbox, the starter starts a Codex session only when a request server checked the {@code codex} program.
	 * A request server checks the Codex runner files along with that program, so without it the starter runs none of
	 * them.
	 *
	 * @param scope          the borrowed process scope
	 * @param artifact       this plugin's folder
	 * @param environment    the host environment, which the runner receives without the variables that mark a running
	 *                       harness
	 * @param checkedProgram the {@code codex} program that a request server checked, which the runner starts, or
	 *                       {@code null} if none was checked
	 * @param policy         supplies the requesting session's policy, each time the session requests a nested session
	 * @return the starter, which throws {@link SessionRefusedException} for a Codex session that a sandboxed session
	 *         requests while {@code checkedProgram} is {@code null}
	 * @throws NullPointerException if {@code scope}, {@code artifact}, {@code environment} or {@code policy} are
	 *                              null
	 */
	public static RequestedSessionStarter requestedStarter(JvmScope scope, Path artifact,
		Map<String, String> environment, Path checkedProgram, Supplier<ChildPolicy> policy)
	{
		requireThat(environment, "environment").isNotNull();
		return requestedStarter(scope, artifact, environment, checkedProgram, policy,
			() -> CodexArtifact.execute(environment));
	}

	/**
	 * Returns the starter that {@link #requestedStarter(JvmScope, Path, Map, Path, Supplier)} returns, except that the
	 * given selector names the Codex artifact whose runner starts a requested Codex session, for a caller that has no
	 * installed CAT plugin to find that artifact, such as a test of what the runner receives.
	 *
	 * @param scope          the borrowed process scope
	 * @param artifact       this plugin's folder
	 * @param environment    the host environment, which the runner receives without the variables that mark a running
	 *                       harness
	 * @param checkedProgram the {@code codex} program that a request server checked, which the runner starts, or
	 *                       {@code null} if none was checked
	 * @param policy         supplies the requesting session's policy, each time the session requests a nested session
	 * @param codexArtifact  selects the Codex artifact and its runner, each time the session requests a Codex session
	 * @return the starter, which throws {@link SessionRefusedException} for a Codex session that a sandboxed session
	 *         requests while {@code checkedProgram} is {@code null}
	 * @throws NullPointerException if {@code scope}, {@code artifact}, {@code environment}, {@code policy} or
	 *                              {@code codexArtifact} are null
	 */
	public static RequestedSessionStarter requestedStarter(JvmScope scope, Path artifact,
		Map<String, String> environment, Path checkedProgram, Supplier<ChildPolicy> policy,
		RunnerRelay.ArtifactSelector codexArtifact)
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(artifact, "artifact").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(policy, "policy").isNotNull();
		requireThat(codexArtifact, "codexArtifact").isNotNull();
		return (harness, arguments, directory) ->
		{
			ChildPolicy requester = policy.get();
			boolean uncheckedCodex = harness.equals(CODEX_ID) && checkedProgram == null;
			if (uncheckedCodex && requester != null && requester.sandboxed())
			{
				throw new SessionRefusedException("CAT starts a Codex session that a sandboxed session requests only with " +
					"a codex program that a request server checked, and this session has none. A request server checks codex " +
					"when it starts a session that may request sessions while the Codex CAT plugin is installed. Install " +
					"that plugin if it is missing, then start a new session and request this one from it");
			}
			return requestedRunner(scope, artifact, harness, codexArtifact).start(CheckedProgramFile.runnerArguments(
				PolicyBoundFile.requestedArguments(scope.json(), arguments, directory, requester), directory,
				checkedProgram), directory, MARKERS.without(environment));
		};
	}

	/**
	 * Returns the runner of a harness that a Claude Code session requests: the {@code claude-runner} of this plugin,
	 * or the {@code codex-runner} of the Codex artifact that the {@code codex-artifact} launcher finds.
	 *
	 * @param scope       the borrowed process scope
	 * @param artifact    this plugin's folder
	 * @param harness     the requested harness's identifier
	 * @param environment the host environment
	 * @return the runner
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if CAT has no runner for {@code harness}
	 * @throws IOException              if the Codex artifact cannot be found
	 */
	public static RequestedRunner requestedRunner(JvmScope scope, Path artifact, String harness,
		Map<String, String> environment) throws IOException
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(artifact, "artifact").isNotNull();
		requireThat(harness, "harness").isNotNull();
		requireThat(environment, "environment").isNotNull();
		return requestedRunner(scope, artifact, harness, () -> CodexArtifact.execute(environment));
	}

	/**
	 * Returns the runner of a requested harness: the {@code claude-runner} of this plugin, or the {@code codex-runner}
	 * of the Codex artifact that a selector names.
	 *
	 * @param scope         the borrowed process scope
	 * @param artifact      this plugin's folder
	 * @param harness       the requested harness's identifier
	 * @param codexArtifact selects the Codex artifact and its runner
	 * @return the runner
	 * @throws IllegalArgumentException if CAT has no runner for {@code harness}
	 * @throws IOException              if the Codex artifact cannot be selected
	 */
	private static RequestedRunner requestedRunner(JvmScope scope, Path artifact, String harness,
		RunnerRelay.ArtifactSelector codexArtifact) throws IOException
	{
		return switch (harness)
		{
			case HARNESS_ID -> new RequestedRunner(scope, artifact.toAbsolutePath(),
				artifact.toAbsolutePath().resolve("bin/claude-runner"), List.of());
			case CODEX_ID -> RequestedRunner.resolved(scope, codexArtifact.select(), List.of("serve"));
			default -> throw new IllegalArgumentException("Unsupported requested harness: " + harness);
		};
	}

	/**
	 * Takes a capacity permit, waiting no longer than the command's {@code --capacity-wait} if it named one.
	 *
	 * @param capacity the shared harness capacity
	 * @param options the parsed bridge options
	 * @return the permit
	 * @throws HarnessCapacityWaitExpiredException if the wait passed without a free permit
	 * @throws IOException if a slot cannot be locked or the wait fails
	 */
	private static HarnessCapacity.Permit acquire(HarnessCapacity capacity, HarnessRunnerOptions options)
		throws IOException
	{
		if (options.capacityWait() == null)
			return capacity.acquire();
		return capacity.acquire(options.capacityWait());
	}

	/**
	 * Prevents utility-class construction.
	 */
	private ClaudeRunnerCli()
	{
	}

	/**
	 * Parses the options of a bridge command, other than the Claude-only {@code --read-only-evidence} and
	 * {@code --instruction-files}. A command that selects a CAT agent definition with {@code --agent} runs under the
	 * model and effort that the definition names.
	 *
	 * @param args          the bridge command's options
	 * @param temporaryRoot where the nested sessions are kept when the command names no {@code --results}
	 * @return the parsed options
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if an option is unknown, has no value or has an invalid value, if the command
	 *                                  names {@code --agent} together with {@code --model} or {@code --effort}, or if
	 *                                  it names neither {@code --agent} nor both {@code --model} and {@code --effort}
	 * @throws IOException              if the selected agent definition is absent or does not name both a model and
	 *                                  an effort, or the file of the reason for withheld session requests that the
	 *                                  command names cannot be read or does not hold what CAT wrote
	 */
	public static HarnessRunnerOptions options(String[] args, HarnessTemporaryRoot temporaryRoot)
		throws IOException
	{
		requireThat(args, "args").isNotNull();
		requireThat(temporaryRoot, "temporaryRoot").isNotNull();
		String[] runnerArgs = withoutClaudeOptions(args);
		String agentName = agentName(args);
		// A runner that continues a nested session's harness session runs it under the model and effort of the launch that
		// resumes it
		if (!agentName.isBlank() && !List.of(args).contains(RunnerArguments.RESUME_SLOT_OPTION))
		{
			HarnessRunnerOptions.requireNoProfileBesideAgent(runnerArgs);
			Path artifact = HarnessRunnerOptions.catArtifact(runnerArgs, ClaudeRunner.MANIFEST);
			if (artifact != null)
			{
				ClaudeAgentDefinition agent = ClaudeAgentDefinition.load(artifact, agentName);
				runnerArgs = HarnessRunnerOptions.withAgentProfile(runnerArgs, agent.model(), agent.effort());
			}
		}
		return HarnessRunnerOptions.parse(runnerArgs, "claude", temporaryRoot).withWithheldRequestsReason(args);
	}

	/**
	 * Extracts the optional direct CAT agent name from one runner command.
	 *
	 * @param args the supplied command arguments
	 * @return the selected agent name, or an empty value
	 */
	private static String agentName(String[] args)
	{
		assert args != null;
		for (int index = 1; index < args.length; ++index)
		{
			if (!args[index].equals("--agent"))
				continue;
			if (index + 1 == args.length || args[index + 1].startsWith("--"))
				throw new InvalidArgumentsException("Missing value for --agent");
			return args[index + 1];
		}
		return "";
	}

	/**
	 * Loads the requested CAT agent when one was selected.
	 *
	 * @param artifact the complete Claude artifact
	 * @param agentName the optional agent name
	 * @return the agent definition, or {@code null} when no agent was selected
	 * @throws IOException if the selected agent cannot be loaded
	 */
	private static ClaudeAgentDefinition loadAgent(Path artifact, String agentName) throws IOException
	{
		assert artifact != null;
		assert agentName != null;
		if (agentName.isBlank())
			return null;
		return ClaudeAgentDefinition.load(artifact, agentName);
	}

	/**
	 * Resolves repeated immutable evidence options.
	 *
	 * @param args the command-line arguments
	 * @return canonical evidence paths
	 * @throws IOException if an evidence path cannot be resolved
	 */
	private static List<Path> readOnlyEvidence(String[] args) throws IOException
	{
		List<Path> result = new ArrayList<>();
		for (int index = 0; index < args.length; ++index)
			if (args[index].equals("--read-only-evidence"))
			{
				if (index + 1 == args.length || args[index + 1].startsWith("--"))
					throw new IOException("Missing path after --read-only-evidence");
				index += 1;
				result.add(Path.of(args[index]).toRealPath());
			}
		return result;
	}

	/**
	 * Extracts the optional choice of which instruction files Claude Code loads, such as {@code claude-md}.
	 *
	 * @param args the command-line arguments
	 * @return the choice, or an empty string to keep the parent's choice
	 * @throws IllegalArgumentException if {@code --instruction-files} has no value
	 */
	private static String instructionFilesMode(String[] args)
	{
		assert args != null;
		for (int index = 0; index < args.length; ++index)
		{
			if (!args[index].equals("--instruction-files"))
				continue;
			if (index + 1 == args.length || args[index + 1].startsWith("--"))
				throw new InvalidArgumentsException("Missing value for --instruction-files");
			return args[index + 1];
		}
		return "";
	}

	/**
	 * Extracts the optional role of the session.
	 *
	 * @param args the command-line arguments
	 * @return the role, or empty to keep Claude Code's defaults
	 * @throws InvalidArgumentsException if {@value ClaudeSessionRole#OPTION} has no value or an unknown one
	 */
	private static Optional<ClaudeSessionRole> sessionRole(String[] args)
	{
		assert args != null;
		for (int index = 0; index < args.length; ++index)
		{
			if (!args[index].equals(ClaudeSessionRole.OPTION))
				continue;
			if (index + 1 == args.length || args[index + 1].startsWith("--"))
				throw new InvalidArgumentsException("Missing value for " + ClaudeSessionRole.OPTION);
			return Optional.of(ClaudeSessionRole.parse(args[index + 1]));
		}
		return Optional.empty();
	}

	/**
	 * Removes Claude-specific options before shared option parsing.
	 *
	 * @param args the command-line arguments
	 * @return arguments accepted by the shared parser
	 */
	private static String[] withoutClaudeOptions(String[] args)
	{
		List<String> result = new ArrayList<>(args.length);
		for (int index = 0; index < args.length; ++index)
		{
			if (args[index].equals("--read-only-evidence") || args[index].equals("--agent") ||
				args[index].equals("--instruction-files") ||
				args[index].equals(ClaudeSessionRole.OPTION))
			{
				index += 1;
				continue;
			}
			result.add(args[index]);
		}
		return result.toArray(String[]::new);
	}

	/**
	 * Reads the policy that bounds the session's sandbox policy.
	 *
	 * @param json    the JSON mapper
	 * @param options the launch's options
	 * @param args    the arguments that {@code options} was parsed from, which give the digest of the bound's file
	 * @return the bound
	 * @throws SessionRefusedException if the launch names no bound, or the bound's file does not exist or does not have
	 *                                 the digest that {@code args} gives for it
	 * @throws IOException             if the bound's file cannot be read or is not a bound
	 */
	private static ChildPolicy policyBound(JsonMapper json, HarnessRunnerOptions options, String[] args)
		throws IOException
	{
		if (options.policyBound() == null)
		{
			throw new SessionRefusedException("claude-runner starts a session only " +
				"through CAT's own starters, which name the policy that bounds the session's sandbox with " +
				PolicyBoundFile.OPTION + ", and this launch names none, so CAT does not start the session. Start the " +
				"session from a Claude Code or Codex session in which CAT is installed");
		}
		return PolicyBoundFile.read(json, options.policyBound().toAbsolutePath(),
			RunnerInputFile.digest(args, PolicyBoundFile.OPTION).orElse(null));
	}
}
