package com.holdmyspot.cat.codex.runner;

import static com.holdmyspot.cat.codex.CodexPluginInfo.HARNESS_ID;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.CodexSessionHarness;
import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.optimizer.CodexInstalledCopies;
import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;
import com.holdmyspot.cat.codex.secrets.CodexRunnerCliSecrets;
import com.holdmyspot.cat.common.CommandLineArguments;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.JvmScope;
import com.holdmyspot.cat.common.MainJvmScope;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionHarness;
import com.holdmyspot.cat.common.SessionIgnore;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.cli.HookCheck;
import com.holdmyspot.cat.common.optimizer.port.HookInspection;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessArtifact;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.HarnessCapacityWaitExpiredException;
import com.holdmyspot.cat.common.runner.HarnessMarkers;
import com.holdmyspot.cat.common.runner.HarnessRunnerBridge;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.HookComparisonLaunch;
import com.holdmyspot.cat.common.runner.HookComparisonRequest;
import com.holdmyspot.cat.common.runner.HookComparisonResult;
import com.holdmyspot.cat.common.InstalledCopies;
import com.holdmyspot.cat.common.runner.InvalidArgumentsException;
import com.holdmyspot.cat.common.runner.LaunchRoute;
import com.holdmyspot.cat.common.runner.MainHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.NestedSessionLaunch;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.ParentSandbox;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.ProcessTreeStop;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.RequestedSessionStarter;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.TrialPluginInput;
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
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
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
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.stream.Stream;
import tools.jackson.databind.json.JsonMapper;

/**
 * Parses Codex runner commands to serve JSON requests.
 */
public final class CodexRunnerCli
{
	static
	{
		CodexRunnerCliSecrets.setCodexRunnerCliAccess(CodexRunnerCli::toolScope);
	}

	/**
	 * The identifier of the Claude Code harness.
	 */
	static final String CLAUDE_ID = "claude";
	/**
	 * The markers of the harnesses whose sessions run a command: Codex sets its session variable,
	 * {@code CODEX_THREAD_ID}, to the ID of the thread whose command it runs, and Claude Code sets {@code CLAUDECODE} to
	 * {@code 1} in the environment of the commands that it runs.
	 */
	public static final HarnessMarkers MARKERS = new HarnessMarkers(List.of(
		HarnessMarkers.Marker.notBlank(HARNESS_ID, CodexSessionHarness.HARNESS.sessionVariable()),
		HarnessMarkers.Marker.equalTo(CLAUDE_ID, "CLAUDECODE", "1")));
	/**
	 * How often a launch inside a nested session checks the requested session's progress.
	 */
	private static final Duration REQUEST_POLL = Duration.ofMillis(100);
	/**
	 * The Codex-only bridge option that limits the tokens that the session keeps of each tool output.
	 */
	private static final String TOOL_OUTPUT_TOKEN_LIMIT = "--tool-output-token-limit";

	/**
	 * Prints the usage, verifies an artifact, or serves JSONL turns through one persistent isolated Codex process, as
	 * the arguments select. The launcher always runs the artifact that holds it and the {@code codex} command that the
	 * {@code PATH} finds: before anything else, it refuses {@code --artifact} with exit status
	 * {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} unless it forwards the launch as a session request. It also
	 * refuses, with the same status, any launch that starts a session on a platform where CAT does not let Codex
	 * sandbox the session, whose project is the user's home folder or contains it, or from a Codex sandbox that has
	 * network off.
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
	 * With {@code serve}, {@value ChildNeedsReport#OPTION} and a file, optionally followed by the launch's
	 * {@value AuthenticationOptions#HOME_OPTION}, it writes what a
	 * Codex child session with the launch's source home needs to that file, as
	 * {@link #reportChildNeeds(Map, Path, AuthenticationOptions, PrintWriter)} reports it, for the request server that
	 * asks before it starts the child, and starts nothing.
	 * <p>
	 * A brokered hook comparison reads its launch from standard input and writes its result to standard output.
	 *
	 * @param args the command and its options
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
			System.out.println(HarnessRunnerOptions.usage("codex-runner"));
			return;
		}
		if (args.length == 2 && args[0].equals("--verify-artifact"))
		{
			System.out.println(HarnessArtifact.validate(Path.of(args[1]), Path.of(".codex-plugin/plugin.json")));
			return;
		}
		if (args.length > 0 && args[0].equals("--resolve-profile"))
		{
			int status = resolveProfile(args, new PrintWriter(System.out, true, UTF_8), errors());
			if (status != 0)
				System.exit(status);
			return;
		}
		if (args.length >= 3 && args[0].equals("serve") && args[1].equals(ChildNeedsReport.OPTION))
		{
			if (!MARKERS.running(environment).isEmpty())
			{
				errors().println(LaunchRoute.internalOptionRefusal(args).orElseThrow());
				System.exit(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			}
			String[] needsArgs = args;
			String[] needsOptions = Arrays.copyOfRange(needsArgs, 3, needsArgs.length);
			int status = HarnessRunnerOptions.reportingFailures(() -> reportChildNeeds(environment,
				Path.of(needsArgs[2]), AuthenticationOptions.parseAlone(HarnessRunnerOptions.withoutHarnessHome(
					needsOptions)), errors(), HarnessRunnerOptions.harnessHomeOption(needsOptions)), errors());
			if (status != 0)
				System.exit(status);
			return;
		}
		if (args.length == 2 && args[1].equals(HookComparisonLaunch.OPTION))
		{
			ProcessTreeStop.onExit();
			System.exit(compareHooks(environment, Pause::sleeping, System.in, System.out, errors()));
		}
		String[] launch = args;
		ProcessTreeStop.onExit();
		System.exit(HarnessRunnerOptions.reportingFailures(() -> launch(launch, environment, Pause::sleeping,
			new InputStreamReader(System.in, UTF_8), System.out, errors()), errors()));
	}

	/**
	 * Performs a brokered native hook comparison without creating a Codex session. It starts the Git program that the
	 * broker passed with {@link Git#passProgramTo(Map)}, or the {@code git} that {@code PATH} names if it passed none.
	 *
	 * @param environment the broker's native process environment
	 * @param waiting creates pauses for native process operations
	 * @param input the broker's private launch record
	 * @param output receives the bounded comparison result
	 * @param errors receives a refusal, and one line for each problem that leaves a plugin copy without its launcher
	 *   argument file
	 * @return the process status
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the passed Git program is not an absolute path
	 */
	public static int compareHooks(Map<String, String> environment, Waiting waiting, InputStream input,
		OutputStream output, PrintWriter errors)
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		requireThat(input, "input").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(errors, "errors").isNotNull();
		try (Git.ProgramChoice _ = Git.usePassedProgram(environment);
		     MainHarnessRunnerScope scope = new MainHarnessRunnerScope(environment, waiting))
		{
			JsonMapper json = scope.json();
			HookComparisonLaunch launch = HookComparisonLaunch.read(json, input);
			HookComparisonRequest request = HookComparisonRequest.read(json, launch.inputs());
			Path trialHome = Files.createDirectory(request.trial().resolveSibling("home"));
			ParentPolicy policy = launch.policy();
			// Only a Linux or macOS owner brokers the comparison, so no Windows implementation is selected
			CodexHookProcess.Sandbox sandbox = new CodexHookProcess.Sandbox(Platform.current(), launch.executable(),
				Map.of(), CodexSystemFolder.ofThisMachine(environment));
			CodexStartupHookComparison.Context context = new CodexStartupHookComparison.Context(launch.project(),
				launch.nativeHome(), launch.executable().toString(), environment, policy, scope, errors,
				Optional.of(CodexHookConfinement.ofBrokeredLaunch(sandbox, launch.sandbox())));
			HookInspection inspection = CodexStartupHookComparison.resolve(context, request.plugins(), request.production(),
				request.trial(), trialHome, HookCheck.PROMPT);
			HookCheck.Result result = HookCheck.comparePrepared(inspection,
				CodexHookProcess.launcher(sandbox, policy, json, scope.executableFiles()), request.production(),
				request.trial(), trialHome, request.workspace(), System::nanoTime, HookCheck.OutputSource.OWNED_PIPES);
			HookComparisonResult response = new HookComparisonResult(result.report(), result.failures(),
				result.unfinished(), result.unapproved().orElseThrow());
			byte[] bytes = json.writeValueAsBytes(response.document(json));
			if (bytes.length > HookComparisonResult.MAXIMUM_BYTES)
				throw new IOException("The native hook comparison returned too much output");
			output.write(bytes);
			output.flush();
			return 0;
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
			errors.println("The native hook comparison was interrupted.");
		}
		catch (IOException e)
		{
			errors.println(e.getMessage());
		}
		return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
	}

	/**
	 * Writes what a Codex child session with a launch's source home needs to a file, as
	 * {@link CodexRunner#childNeeds(Map, CodexAuthentication)} reports it, or refuses when it cannot be determined or
	 * the source home would refuse the launch, as {@link CodexAuthentication#read} decides.
	 *
	 * @param environment    the caller's environment
	 * @param file           the file to write
	 * @param authentication the launch's choice of source home
	 * @param errors         receives the reason, as one line, when the needs cannot be determined
	 * @return {@code 0} if the needs were written, or {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if they
	 *   cannot be determined or the source home refuses the launch, in which case no file is written
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the file cannot be written
	 */
	public static int reportChildNeeds(Map<String, String> environment, Path file,
		AuthenticationOptions authentication, PrintWriter errors) throws IOException
	{
		return reportChildNeeds(environment, file, authentication, errors, null);
	}

	/**
	 * Writes what a Codex child session needs to a file, as the overload without {@code harnessHome} does, for a child
	 * that runs in a harness home of the caller's choice when {@code harnessHome} is not null. Such a child takes its
	 * login from the folder, so the launch's source home is not read.
	 *
	 * @param environment    the caller's environment
	 * @param file           the file to write
	 * @param authentication the launch's choice of source home
	 * @param errors         receives the reason, as one line, when the needs cannot be determined
	 * @param harnessHome    the child's harness home, or {@code null}
	 * @return {@code 0} if the needs were written, or {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if they
	 *   cannot be determined, in which case no file is written
	 * @throws NullPointerException if any of the arguments other than {@code harnessHome} are null
	 * @throws IOException          if the file cannot be written
	 */
	public static int reportChildNeeds(Map<String, String> environment, Path file,
		AuthenticationOptions authentication, PrintWriter errors, Path harnessHome) throws IOException
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(file, "file").isNotNull();
		requireThat(authentication, "authentication").isNotNull();
		requireThat(errors, "errors").isNotNull();
		ChildNeedsReport needs;
		try
		{
			CodexAuthentication childAuthentication;
			if (harnessHome != null)
				childAuthentication = CodexAuthentication.ofHarnessHome(harnessHome, environment);
			else
				childAuthentication = CodexAuthentication.read(authentication, environment, Platform.current());
			needs = CodexRunner.childNeeds(environment, childAuthentication);
		}
		catch (IOException e)
		{
			errors.println(e.getMessage());
			return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
		}
		needs.write(JsonMapper.builder().build(), file);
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
	 *   <li>When Codex runs the command outside a nested session, the launch becomes a request to the session's
	 *   {@link RequestServer}, which starts the session outside the session's sandbox, and this command writes its
	 *   transcript, receipt and results copy. Without a request server that serves the session, the launch is refused.
	 *   </li>
	 *   <li>When only Claude Code runs the command, the launch is refused: this plugin's request server serves no
	 *   Claude Code session, and the message names the Claude Code plugin's runner instead.</li>
	 *   <li>A launch that names {@value PolicyBoundFile#OPTION}, as CAT's own starters, such as a nested session's
	 *   runner, name it, serves its session in this process within that bound.</li>
	 *   <li>Otherwise no harness session runs the command, as in a terminal or a script, and the launch is refused
	 *   with a message that says to run it from a Claude Code or Codex session.</li>
	 * </ul>
	 *
	 * @param args        the command and its options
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
			() -> PluginDirectory.of(CodexRunnerCli.class), installedCopies(environment),
			linkNotices -> toolScope(environment, waiting, linkNotices));
	}

	/**
	 * Runs one launch along the route that {@link LaunchRoute#decide(String, String, Set, String[], Map)} gives it,
	 * as {@link #launch(String[], Map, Waiting, Reader, OutputStream, PrintWriter)} runs it.
	 *
	 * @param args        the command and its options
	 * @param environment the launcher's environment
	 * @param waiting     the process's waiting
	 * @param input       the launch's records when it names no {@code --input}
	 * @param output      receives the session's records when the launch names no {@code --output}
	 * @param errors      receives why the launch was refused or did not complete
	 * @param plugin      returns the absolute folder of the plugin that holds the launcher
	 * @param installed   finds the folders of the installed Codex plugin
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
		String[] options = args;
		if (options.length > 0 && options[0].equals("serve"))
			options = Arrays.copyOfRange(options, 1, options.length);
		return switch (LaunchRoute.decide(HARNESS_ID, HARNESS_ID, MARKERS.running(environment), args, environment))
		{
			case LaunchRoute.Forward(Path requests) -> SessionRequestForwarder.forward(HARNESS_ID, options, input,
				requests, waiting.every(REQUEST_POLL), output, errors);
			case LaunchRoute.Refused(String reason) ->
			{
				errors.println(reason);
				yield HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
			}
			case LaunchRoute.Served _ -> RequestServer.forward(HARNESS_ID, options, plugin.get(), installed,
				scopes, input, waiting.every(REQUEST_POLL), output, errors);
			case LaunchRoute.Bounded _ -> serveInProcess(args, plugin.get(), environment, waiting, input, output,
				errors);
		};
	}

	/**
	 * Returns what finds the installed Codex plugin through Codex's configuration, in the home that Codex uses for the
	 * environment.
	 *
	 * @param environment the launcher's environment
	 * @return what finds the installed copies
	 * @throws NullPointerException if {@code environment} is null
	 */
	public static InstalledCopies installedCopies(Map<String, String> environment)
	{
		requireThat(environment, "environment").isNotNull();
		return () -> CodexInstalledCopies.in(CodexInstallation.resolveHome(environment)).find();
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
	 * @param args        the command and its options
	 * @param plugin      the absolute folder of the plugin that holds the launcher, which the session runs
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
	 * @param args        the command and its options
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
		boolean forwarded = requests != null && !requests.isBlank();
		return !forwarded && HarnessRunnerOptions.refusesOverride(HARNESS_ID, args, errors);
	}

	/**
	 * Refuses a launch that would start a session, but must not or cannot. That is a launch that names
	 * {@code --artifact}, as {@link #refusesOverride} refuses it, any launch whose project is the user's home folder or
	 * contains it, as {@link HarnessRunnerOptions#refusesHomeProject} decides, and any launch from a Codex sandbox that
	 * has network off, whose session could not reach its model. No launch is refused for its platform. Printing the
	 * usage and verifying an artifact start no session, so they are never refused for the project or the sandbox.
	 *
	 * @param args             the command and its options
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
		requireThat(args, "args").isNotNull();
		requireThat(workingDirectory, "workingDirectory").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(errors, "errors").isNotNull();
		if (Arrays.asList(args).contains(HookComparisonLaunch.OPTION))
			return refusesComparison(args, environment, platform, errors);
		if (refusesOverride(args, environment, errors))
			return true;
		boolean startsNothing = args.length == 1 && args[0].equals("--help") ||
			args.length == 2 && args[0].equals("--verify-artifact") ||
			HarnessRunnerOptions.profileRequest(args).isPresent();
		if (startsNothing)
			return false;
		return HarnessRunnerOptions.refusesHomeProject(args, workingDirectory, environment, platform, errors) ||
			ParentSandbox.refusesNetworkOff(HARNESS_ID, environment, errors);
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
		return HarnessRunnerOptions.resolveProfile(HARNESS_ID, ".toml", args, (artifact, agent) ->
		{
			CodexAgentDefinition definition = CodexAgentDefinition.load(artifact, agent);
			return new HarnessRunnerOptions.AgentProfile(definition.model(), definition.effort());
		}, output, errors);
	}

	/**
	 * Refuses malformed or marked calls before accepting the broker's private launch input.
	 *
	 * @param args the argument list that names the internal option
	 * @param environment the native process environment
	 * @param platform the platform of the launched runner
	 * @param errors receives the refusal
	 * @return whether the comparison is refused
	 */
	private static boolean refusesComparison(String[] args, Map<String, String> environment, Platform platform,
		PrintWriter errors)
	{
		if (args.length != 2 || !args[0].equals("serve") || !args[1].equals(HookComparisonLaunch.OPTION) ||
			!MARKERS.without(environment).equals(environment) ||
			environment.containsKey(SessionRequestAccess.REQUESTS_VARIABLE))
		{
			errors.println("Only the request server can start a native hook comparison.");
			return true;
		}
		if (!platform.isLinux())
		{
			errors.println("Native Codex hook comparison requires Linux.");
			return true;
		}
		return false;
	}

	/**
	 * Opens the tool scope of a runner command. Its CAT session directory, whose temporary directory holds the nested
	 * sessions of a command line that names no {@code --results}, belongs to the session whose tool shell runs the
	 * command, in the project that the harness's record of the session names.
	 *
	 * @param environment the command's environment, whose session variable names the session
	 * @param waiting how the command waits between the attempts of a retried operation
	 * @param linkNotices receives what opening the session directory says about the links that it removed there
	 * @return an open tool scope
	 * @throws NullPointerException if any argument is null
	 */
	public static ToolScope toolScope(Map<String, String> environment, Waiting waiting,
		Consumer<String> linkNotices)
	{
		return toolScope(environment, waiting, SessionIgnore.GIT_PROCESS, linkNotices);
	}

	/**
	 * Opens the tool scope of a runner command, as {@link #toolScope(Map, Waiting, Consumer)} does, whose CAT session
	 * directory decides what to add to the project's {@code .gitignore} from the answers that a given Git gives.
	 *
	 * @param environment      the command's environment, whose session variable names the session
	 * @param waiting          how the command waits between the attempts of a retried operation
	 * @param git              answers what Git ignores in the project
	 * @param linkNotices      receives what opening the session directory says about the links that it removed there
	 * @return an open tool scope
	 * @throws NullPointerException if any argument is null
	 */
	private static ToolScope toolScope(Map<String, String> environment, Waiting waiting,
		SessionIgnore.GitQueries git, Consumer<String> linkNotices)
	{
		return ToolScope.forSession(environment, SessionHarness.installed(), waiting, git, linkNotices);
	}

	/**
	 * Serves one Codex bridge using caller-provided streams and environment.
	 * <p>
	 * The session takes its credential from the launch's source home, which the runner reads first, before it reads a
	 * resumed nested session, takes a capacity slot or creates a nested session. The source files that hold a secret join
	 * the launch's denied reads, so that neither the session nor any session that it requests may read them.
	 * <p>
	 * The runner starts the Git program that the process that started it passed with
	 * {@link Git#passProgramTo(Map)}, or the {@code git} that {@code PATH} names if it passed none. It passes each
	 * harness program that its starter passed with {@link CheckedHarnessPrograms#passTo(Map)} on to the runners that it
	 * starts for the sessions that its session requests.
	 *
	 * @param process the process scope, whose lock coordinator and waiting the bridge uses
	 * @param args the {@code serve} command and its options
	 * @param input the bridge input
	 * @param output the bridge output
	 * @param errors receives what the runner tells the person who started the launch about a session that starts
	 * @param environment the host environment
	 * @param capacityForMaximum creates the shared harness capacity for the {@code --max-concurrency} value that the
	 *   command selected. The bridge waits for a permit before it starts Codex.
	 * @throws NullPointerException    if any argument is null
	 * @throws SessionRefusedException if the launch's source home would refuse the launch, as
	 *                                 {@link CodexAuthentication#read} decides; if the launch names no
	 *                                 {@code --policy-bound}; if the launch chose its source home itself and its
	 *                                 requesting session's sandbox denies reading a source file, as
	 *                                 {@link CodexAuthentication#requireReadable}
	 *                                 decides; if the source's token command, which the login service runs outside every
	 *                                 sandbox, is refused, as {@link CodexAuthentication#withTrustedCommand} decides or
	 *                                 because the session's own commands may change what it uses; if the bound sandboxes
	 *                                 the session and the launch names no {@code codex} program that a request server
	 *                                 checked; if the launch resumes a session whose harness home
	 *                                 {@link HarnessHomeAccess#requireTrusted} refuses, or one of whose plugins
	 *                                 {@link PluginAccess#requireTrusted} refuses; or if the session's sandbox would not
	 *                                 confine it as its policy requires
	 * @throws InvalidArgumentsException if the file of extra permissions that the launch names is missing or invalid
	 * @throws IllegalArgumentException  if the passed Git program or a passed harness program is not an absolute path
	 * @throws IOException             if the policy bound cannot be read, or runner startup, the harness, or bridge
	 *                                 I/O fails
	 */
	public static void serve(JvmScope process, String[] args, Reader input, Writer output, PrintWriter errors,
		Map<String, String> environment, IntFunction<HarnessCapacity> capacityForMaximum) throws IOException
	{
		serve(process, CodexRunner.INSTALLED_PLUGIN_CHECK, args, input, output, errors, environment, capacityForMaximum);
	}

	/**
	 * Serves one Codex bridge as
	 * {@link #serve(JvmScope, String[], Reader, Writer, PrintWriter, Map, IntFunction)} does, except that the given
	 * check decides whether the launch can use the CAT artifact that it names, for a caller that has no installed CAT
	 * plugin to check, such as a test of which program a launch starts.
	 *
	 * @param process            the process scope, whose lock coordinator and waiting the bridge uses
	 * @param artifactCheck      checks the artifact that the launch names
	 * @param args               the {@code serve} command and its options
	 * @param input              the bridge input
	 * @param output             the bridge output
	 * @param errors             receives what the runner tells the person who started the launch about a session that
	 *                           starts
	 * @param environment        the host environment
	 * @param capacityForMaximum creates the shared harness capacity for the {@code --max-concurrency} value that the
	 *                           command selected. The bridge waits for a permit before it starts Codex.
	 * @throws NullPointerException      if any argument is null
	 * @throws InvalidArgumentsException as that method does
	 * @throws IllegalArgumentException  as that method does
	 * @throws SessionRefusedException   as that method does
	 * @throws IOException               if the check rejects the artifact, and as that method does
	 */
	public static void serve(JvmScope process, CodexRunner.ArtifactCheck artifactCheck, String[] args, Reader input,
		Writer output, PrintWriter errors, Map<String, String> environment,
		IntFunction<HarnessCapacity> capacityForMaximum) throws IOException
	{
		requireThat(artifactCheck, "artifactCheck").isNotNull();
		requireThat(args, "args").isNotNull();
		requireThat(input, "input").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(errors, "errors").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(process, "process").isNotNull();
		requireThat(capacityForMaximum, "capacityForMaximum").isNotNull();
		try (Git.ProgramChoice _ = Git.usePassedProgram(environment);
		     CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.usePassed(environment);
		     ToolScope scope = toolScope(environment, process.waiting(), errors::println))
		{
			// The source home decides before anything else, so that a refused launch reads no nested session
			AuthenticationOptions authenticationOptions = AuthenticationOptions.parse(args);
			// A runner that continues a nested session's harness session takes the options that the nested session's start
			// fixed
			// A harness home holds its own login, so a launch that names one, or that continues a session that has one,
			// does not need the source home's. A refusal of the source home therefore waits for the nested session's
			// record, and is the launch's refusal if the record names no harness home.
			CodexAuthentication authentication = null;
			SessionRefusedException sourceRefusal = null;
			if (HarnessRunnerOptions.harnessHomeOption(args) == null)
			{
				try
				{
					authentication = CodexAuthentication.read(authenticationOptions, environment, Platform.current());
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
				authentication = CodexAuthentication.ofHarnessHome(harnessHome, environment);
			else if (sourceRefusal != null)
				throw sourceRefusal;
			args = resumedArguments;
			String agentName = agentName(args);
			int toolOutputTokenLimit = toolOutputTokenLimit(args);
			HarnessRunnerOptions options = authentication.withDeniedReads(options(args,
				HarnessTemporaryRoot.from(scope)));
			Path cat = options.catArtifact(CodexRunner.MANIFEST);
			CodexAgentDefinition agent = loadAgent(cat, agentName);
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
			// A request server names the codex program that it checked. A later search of PATH can find another one, such
			// as a program that the requesting session's commands created after the check.
			Path checkedProgram = CheckedProgramFile.read(args).orElse(null);
			String codex = codexProgram(bound, checkedProgram);
			// A token command runs outside every sandbox: the login service, which opening the login reaches, runs a source
			// home's, and the session's Codex runs a harness home's. A harness home stays as it is where neither the
			// session nor a requester has a sandbox
			List<ParentPolicy> requesters = bound.parentWrites().stream().map(ParentWrites::asParentPolicy).toList();
			CodexAuthentication checked = authentication;
			if (!authentication.isHarnessHome() || bound.sandboxed() || !requesters.isEmpty())
			{
				// The session's project holds copies of these folders' files, and on a requested launch the folders are
				// copies too
				List<Path> projectFolders = Stream.concat(
						Stream.of(options.project(), options.workspace()).filter(Objects::nonNull).map(Path::toAbsolutePath),
						options.folderOrigins().values().stream()).
					toList();
				checked = authentication.withTrustedCommand(scope.json(), requesters, bound.sandboxed(), projectFolders,
					environment);
			}
			// A nested session's runner passes on its own launch's source home, whose secret files the nested session's
			// policy, and so the bound, denies by design
			if (!authenticationOptions.inherited())
				checked.requireReadable(bound);
			// Every session that the session requests is denied the files that hold the command's secrets too
			HarnessRunnerOptions launchOptions = checked.withDeniedReads(options);
			// The login opens before the launch reads a nested session or takes a slot, so that a refused login changes
			// nothing; the login service checks it and issues the session's credential, which ends with the runner
			try (CodexSessionLogin login = checked.open(environment))
			{
				ExtraPermissions extraPermissions = HarnessRunnerOptions.readExtraPermissions(scope.json(),
					options.extraPermissions(), RunnerInputFile.digest(args, ExtraPermissions.OPTION).orElse(null));
				String answerSchema = HarnessRunnerOptions.readAnswerSchema(scope.json(), options.answerSchema(),
					RunnerInputFile.digest(args, RunnerArguments.ANSWER_SCHEMA_OPTION).orElse(null));
				FileReplacer replacer = FileReplacer.retrying(process.waiting());
				NestedSessionManager opened = NestedSessionManager.openResultsFolder(process.fileLocks(),
					options.resultsFolder(), Clock.systemUTC(), replacer, options.slotId(),
					HarnessRunnerOptions.startupPermit(args).orElse(null));
				// A nested session in a slot keeps the slot's identifier, so that its paths repeat from one session to the
				// next
				NestedSessionManager manager = inSlot(opened, options.slotId(), args).
					withFolderOrigins(options.folderOrigins());
				try
				{
					HarnessCapacity.Permit permit;
					HarnessCapacity capacity = capacityForMaximum.apply(options.maximumConcurrency());
					if (options.capacityWait() == null)
						permit = capacity.acquire();
					else
						permit = capacity.acquire(options.capacityWait());
					try (HarnessCapacity.Permit _ = permit)
					{
						AtomicReference<ChildPolicy> policy = new AtomicReference<>();
						List<TrialPluginInput> trialPlugins = options.trialPluginInputs(CodexRunner.MANIFEST);
						HarnessRunnerBridge.serve(() -> new CodexRunner(process.waiting(), artifactCheck, errors).start(cat,
							options.project(), options.workspace(), trialPlugins, manager, codex, environment, options.model(),
							options.effort(), options.installCat(), agent, options.readOnlyEvidence(),
							launchOptions.deniedReads(), toolOutputTokenLimit, options.sessionTranscripts(),
							options.sessionRequests(), bound, policy::set, extraPermissions, options.resumeSlot(), login,
							options.readOnlyLinks(), options.harnessHome(), options.stubDirectory(), answerSchema,
							launchOptions.catDenials()),
							manager, launchOptions, scope.json(), replacer, input, output,
							requestedStarter(scope, options.artifact(), environment, checkedProgram, policy::get));
					}
				}
				finally
				{
					manager.closeStartupLease();
				}
			}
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
	 * Returns how a Codex session starts the runner of a nested session that it requests: the runner that
	 * {@link #requestedRunner} returns, bounded by the requesting session's policy.
	 * <p>
	 * When that policy sandboxes the requesting session, the bound that the runner receives also records what the
	 * requesting session's commands may write, so that the requested session's launch trusts no program that they could
	 * have replaced.
	 *
	 * @param scope          the borrowed process scope
	 * @param artifact       this plugin's folder
	 * @param environment    the host environment, which the runner receives without the variables that mark a running
	 *                       harness
	 * @param checkedProgram the {@code codex} program that a request server checked, which the runner starts, or
	 *                       {@code null} if none was checked
	 * @param policy         supplies the requesting session's policy, each time the session requests a nested session
	 * @return the starter
	 * @throws NullPointerException if {@code scope}, {@code artifact}, {@code environment} or {@code policy} are
	 *                              null
	 */
	public static RequestedSessionStarter requestedStarter(JvmScope scope, Path artifact,
		Map<String, String> environment, Path checkedProgram, Supplier<ChildPolicy> policy)
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(artifact, "artifact").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(policy, "policy").isNotNull();
		return (harness, arguments, directory) -> requestedRunner(scope, artifact, harness, environment).
			start(CheckedProgramFile.runnerArguments(PolicyBoundFile.requestedArguments(scope.json(), arguments,
				directory, policy.get()), directory, checkedProgram), directory, MARKERS.without(environment));
	}

	/**
	 * Returns the runner of a harness that a Codex session requests: the {@code codex-runner} of this plugin, or the
	 * {@code claude-runner} of the Claude artifact that the {@code claude-artifact} launcher finds.
	 *
	 * @param scope       the borrowed process scope
	 * @param artifact    this plugin's folder
	 * @param harness     the requested harness's identifier
	 * @param environment the host environment
	 * @return the runner
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if CAT has no runner for {@code harness}
	 * @throws IOException              if the Claude artifact cannot be found
	 */
	public static RequestedRunner requestedRunner(JvmScope scope, Path artifact, String harness,
		Map<String, String> environment) throws IOException
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(artifact, "artifact").isNotNull();
		requireThat(harness, "harness").isNotNull();
		requireThat(environment, "environment").isNotNull();
		return switch (harness)
		{
			case HARNESS_ID ->
			{
				String launcher = "codex-runner";
				if (Platform.current().isWindows())
					launcher += ".cmd";
				Path root = artifact.toAbsolutePath();
				yield new RequestedRunner(scope, root, root.resolve("bin").resolve(launcher), List.of("serve"));
			}
			case CLAUDE_ID -> RequestedRunner.resolved(scope, ClaudeArtifact.execute(environment), List.of());
			default -> throw new IllegalArgumentException("Unsupported requested harness: " + harness);
		};
	}

	/**
	 * Reads the policy that bounds the session's sandbox policy, with its parent's type of sandbox.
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
			throw new SessionRefusedException("codex-runner starts a session only through CAT's own starters, " +
				"which name the policy that bounds the session's sandbox with " + PolicyBoundFile.OPTION + ", and " +
				"this launch names none, so CAT does not start the session. Start the session from a Claude Code or " +
				"Codex session in which CAT is installed");
		}
		return PolicyBoundFile.read(json, options.policyBound().toAbsolutePath(),
			RunnerInputFile.digest(args, PolicyBoundFile.OPTION).orElse(null));
	}

	/**
	 * Returns the {@code codex} program that the runner starts. Under a sandbox it is only the one that a request server
	 * checked: a search of {@code PATH} could find a program that the requesting session's commands wrote.
	 *
	 * @param bound          the policy that bounds the session
	 * @param checkedProgram the program that a request server checked, or {@code null} if the launch names none
	 * @return the checked program, or the name {@code codex}, which the runner finds on {@code PATH}, when none was
	 *         checked and the session has no sandbox
	 * @throws SessionRefusedException if the bound sandboxes the session and {@code checkedProgram} is {@code null}
	 */
	private static String codexProgram(ChildPolicy bound, Path checkedProgram) throws SessionRefusedException
	{
		if (checkedProgram == null && bound.sandboxed())
		{
			throw new SessionRefusedException("CAT starts this session under a sandbox only with a codex program that a " +
				"request server checked, and this launch names none, so CAT does not search PATH and does not start the " +
				"session. Install the Codex CAT plugin if it is missing, then start a new session and request this one " +
				"from it");
		}
		return Objects.toString(checkedProgram, "codex");
	}

	/**
	 * Parses the options of a bridge command, other than the Codex-only {@code --tool-output-token-limit}. A command
	 * that selects a CAT agent definition with {@code --agent} runs under the model and effort that the definition
	 * names.
	 *
	 * @param args          the bridge command and its options, optionally starting with {@code serve}
	 * @param temporaryRoot where the nested sessions are kept when the command names no {@code --results}
	 * @return the parsed options
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if an option is unknown, has no value or has an invalid value, such as a
	 *                                  relative path after {@code --deny-read} or {@code --read-only-evidence}, or if
	 *                                  the command names no {@code --results} outside a harness session, if it names
	 *                                  {@code --agent} together with {@code --model} or {@code --effort}, or if it
	 *                                  names neither {@code --agent} nor both {@code --model} and {@code --effort}
	 * @throws IOException              if the selected agent definition is absent or does not name both a model and
	 *                                  an effort, or the file of the reason for withheld session requests that the
	 *                                  command names cannot be read or does not hold what CAT wrote
	 */
	public static HarnessRunnerOptions options(String[] args, HarnessTemporaryRoot temporaryRoot)
		throws IOException
	{
		requireThat(args, "args").isNotNull();
		requireThat(temporaryRoot, "temporaryRoot").isNotNull();
		String[] runnerArgs = withAgentProfile(withoutOptions(args, Set.of("--agent", TOOL_OUTPUT_TOKEN_LIMIT)),
			agentName(args));
		HarnessRunnerOptions options;
		if (runnerArgs.length > 0 && runnerArgs[0].equals("serve"))
			options = HarnessRunnerOptions.parseServe(runnerArgs, "codex", temporaryRoot);
		else
			options = HarnessRunnerOptions.parse(runnerArgs, "codex", temporaryRoot);
		return options.withWithheldRequestsReason(args);
	}

	/**
	 * Prevents utility-class construction.
	 */
	private CodexRunnerCli()
	{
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
				throw new IllegalArgumentException("Missing value for --agent");
			return args[index + 1];
		}
		return "";
	}

	/**
	 * Extracts the optional tool-output token limit from one runner command.
	 *
	 * @param args the supplied command arguments
	 * @return the most tokens of each tool output that the session keeps, or {@code 0} for Codex's default
	 */
	public static int toolOutputTokenLimit(String[] args)
	{
		assert args != null;
		for (int index = 1; index < args.length; ++index)
		{
			if (!args[index].equals(TOOL_OUTPUT_TOKEN_LIMIT))
				continue;
			if (index + 1 == args.length || args[index + 1].startsWith("--"))
				throw new IllegalArgumentException("Missing value for " + TOOL_OUTPUT_TOKEN_LIMIT);
			String value = args[index + 1];
			int tokens;
			try
			{
				tokens = Integer.parseInt(value);
			}
			catch (NumberFormatException e)
			{
				throw new IllegalArgumentException(TOOL_OUTPUT_TOKEN_LIMIT + " must be a positive number of tokens: " +
					value, e);
			}
			if (tokens <= 0)
			{
				throw new IllegalArgumentException(TOOL_OUTPUT_TOKEN_LIMIT + " must be a positive number of tokens: " +
					value);
			}
			return tokens;
		}
		return 0;
	}

	/**
	 * Gives a launch that selects a CAT agent definition the model and effort that the definition names.
	 *
	 * @param runnerArgs the launch's options without {@code --agent}
	 * @param agentName  the selected agent's name, or an empty string if the launch selects none
	 * @return {@code runnerArgs}, followed by the agent's {@code --model} and {@code --effort} if the launch selects an
	 *   agent and names an artifact
	 * @throws IllegalArgumentException if the launch selects an agent and names {@code --model} or {@code --effort}
	 * @throws IOException              if the selected agent definition is absent or does not name both a model and
	 *                                  an effort
	 */
	private static String[] withAgentProfile(String[] runnerArgs, String agentName) throws IOException
	{
		assert runnerArgs != null;
		assert agentName != null;
		// A runner that continues a nested session's harness session runs it under the model and effort of the launch that
		// resumes it
		if (agentName.isBlank() || List.of(runnerArgs).contains(RunnerArguments.RESUME_SLOT_OPTION))
			return runnerArgs;
		HarnessRunnerOptions.requireNoProfileBesideAgent(runnerArgs);
		Path artifact = HarnessRunnerOptions.catArtifact(runnerArgs, CodexRunner.MANIFEST);
		if (artifact == null)
			return runnerArgs;
		CodexAgentDefinition agent = CodexAgentDefinition.load(artifact, agentName);
		return HarnessRunnerOptions.withAgentProfile(runnerArgs, agent.model(), agent.effort());
	}

	/**
	 * Loads the requested CAT agent when one was selected.
	 *
	 * @param artifact the complete Codex artifact
	 * @param agentName the optional agent name
	 * @return the agent definition, or {@code null} when no agent was selected
	 * @throws IOException if the selected agent cannot be loaded
	 */
	private static CodexAgentDefinition loadAgent(Path artifact, String agentName) throws IOException
	{
		assert artifact != null;
		assert agentName != null;
		if (agentName.isBlank())
			return null;
		return CodexAgentDefinition.load(artifact, agentName);
	}

	/**
	 * Removes Codex-only options before parsing the shared runner options.
	 *
	 * @param args the supplied command arguments
	 * @param options the Codex-only options to remove, each with its value
	 * @return arguments accepted by the shared parser
	 */
	private static String[] withoutOptions(String[] args, Set<String> options)
	{
		assert args != null;
		assert options != null;
		List<String> result = new ArrayList<>(args.length);
		for (int index = 0; index < args.length; ++index)
		{
			if (options.contains(args[index]))
			{
				index += 1;
				continue;
			}
			result.add(args[index]);
		}
		return result.toArray(String[]::new);
	}
}
