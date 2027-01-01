package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.CommandLineArguments;
import com.holdmyspot.cat.common.InstalledCopies;
import com.holdmyspot.cat.common.JvmScope;
import com.holdmyspot.cat.common.MainJvmScope;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.SessionHarness;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Submits a file-based session request and waits for its response, or resumes waiting for an earlier request.
 * <p>
 * With {@code --conversation <folder>}, the request carries no prompts: each message that the requesting session
 * appends to the folder's {@value Conversation#TO_CHILD_FILE} goes to the requested session while it runs, the
 * requested session's records go to {@value Conversation#FROM_CHILD_FILE}, except the harness's events, which go to
 * {@value Conversation#EVENTS_FILE}, and the command waits until the session ends, without a bound, because ending
 * the command stops the session.
 * <p>
 * With {@code --reply <folder> --turn <n> [--status-only]}, the command submits nothing: it prints the reply of
 * turn {@code n} of the conversation in {@code <folder>}, as {@link ConversationReply#print} describes, and exits
 * with that method's status, so that it also serves as the check of a wait for the turn to end.
 * <p>
 * With {@code --session-id <folder-or-transcript>}, the command submits nothing either: it prints the identifier that
 * the harness gave the session that the conversation's folder, or the transcript of a launch without a conversation,
 * belongs to, as {@link SessionIdLookup#print} describes, whichever harness runs the session.
 * <p>
 * Inside a nested session, the command writes its requests for the nested session's runner, which chooses the source
 * home of the requested session, so a request that names {@code --home} is refused with status 2 before it is written.
 * Outside a nested session, a harness session's command writes them for the session's {@link RequestServer}, and a new
 * request is refused when no request server serves the session. Waiting again for a request with {@code --await} needs
 * no server for a response that one published before it ended.
 */
public final class SessionRequestCli
{
	/**
	 * The option that asks for the identifier that the harness gave a launched session.
	 */
	private static final String SESSION_ID_OPTION = "--session-id";
	private static final String REQUEST_ID_PATTERN = "[a-zA-Z0-9][a-zA-Z0-9_-]{0,79}";
	/**
	 * The option of a runner launcher that lets the session it starts request sessions of its own.
	 */
	private static final String SESSION_REQUESTS_OPTION = "--session-requests";
	/**
	 * The option of a runner launcher that lets the sessions that the started session requests request sessions in turn.
	 */
	private static final String REQUEST_DEPTH_OPTION = "--request-depth";
	/**
	 * The option that waits again for an existing request.
	 */
	private static final String AWAIT_OPTION = "--await";
	/**
	 * The options that take no value.
	 */
	private static final Set<String> FLAG_OPTIONS = Set.of("--session-transcripts", "--install-cat");

	/**
	 * Runs the request launcher using the directories supplied by the owning runner, or outside a nested session, those
	 * of the harness session's request server, and ends the process with the status that {@link #run} returns.
	 *
	 * @param args submission options or {@code --await <id>}, with optional {@code --wait <seconds>}
	 */
	public static void main(String[] args)
	{
		int status = run(CommandLineArguments.recover(args), System.getenv(),
			PluginDirectory.of(SessionRequestCli.class), Pause::sleeping,
			new PrintWriter(System.out, true, StandardCharsets.UTF_8),
			new PrintWriter(System.err, true, StandardCharsets.UTF_8));
		System.exit(status);
	}

	/**
	 * Runs the request launcher. An error that the user causes, such as options that are wrong or a session that cannot
	 * take requests, prints one line without a stack trace and ends with the status that every refusal or failure of a
	 * launcher has. An internal error propagates.
	 *
	 * @param args        submission options or {@code --await <id>}, with optional {@code --wait <seconds>}
	 * @param environment the process's environment
	 * @param plugin      the folder of the plugin that holds the command
	 * @param waiting     how the command waits for a response and between the attempts of a retried operation
	 * @param output      receives the command's output
	 * @param errors      receives the reason for a refusal or a failure
	 * @return {@code 0} if the command completes, {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if its options
	 *         are invalid or it is refused, {@value HarnessRunnerOptions#FAILED_LAUNCH_STATUS} if a file or the session
	 *         cannot be used, or the status that {@link #execute} returns
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static int run(String[] args, Map<String, String> environment, Path plugin, Waiting waiting,
		PrintWriter output, PrintWriter errors)
	{
		requireThat(args, "args").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(plugin, "plugin").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(errors, "errors").isNotNull();
		return HarnessRunnerOptions.reportingFailures(() -> dispatch(args, environment, plugin, waiting, output, errors),
			errors);
	}

	/**
	 * Runs the request launcher's command that the options and the environment select.
	 *
	 * @param args        the command's options
	 * @param environment the process's environment
	 * @param plugin      the folder of the plugin that holds the command
	 * @param waiting     how the command waits
	 * @param output      receives the command's output
	 * @param errors      receives the reason for a refusal
	 * @return the command's exit status
	 * @throws InvalidArgumentsException if the options are invalid
	 * @throws IOException               if the request or response cannot be read or written
	 */
	private static int dispatch(String[] args, Map<String, String> environment, Path plugin, Waiting waiting,
		PrintWriter output, PrintWriter errors) throws IOException
	{
		if (Arrays.equals(args, new String[]{"--help"}))
		{
			output.println("Usage: request-session --harness <name> --project <dir> " +
				"(--prompt <file> [--prompt <file>]... [--wait <seconds>] | --conversation <folder>) " +
				"[--plugin <dir>]... --model <name> --effort <level> " +
				"[--install-cat] [--session-transcripts] [--extra-permissions <file>] " +
				"[--home <dir>] | " +
				"--await <id> [--wait <seconds>] | --reply <folder> --turn <n> [--status-only] | " +
				"--session-id <folder-or-transcript>");
			return 0;
		}
		if (args.length > 0 && args[0].equals("--reply"))
		{
			try
			{
				return HarnessRunnerOptions.refusingInvalidArguments(() -> reply(args, output), errors);
			}
			catch (IOException e)
			{
				// A conversation that cannot be read is not a turn that failed, so a wait on it must not end as failed
				errors.println("Cannot read the conversation: " + e);
				return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
			}
		}
		if (args.length > 0 && args[0].equals(SESSION_ID_OPTION))
		{
			try
			{
				return HarnessRunnerOptions.refusingInvalidArguments(() -> sessionId(args, output), errors);
			}
			catch (IOException e)
			{
				// A record that cannot be read is not an ID that the harness failed to report
				errors.println("Cannot read the session record: " + e);
				return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
			}
		}
		String directory = environment.get(SessionRequestAccess.REQUESTS_VARIABLE);
		if (directory == null || directory.isBlank())
		{
			Map<String, String> platformEnvironment = Platform.current().environment(environment);
			try (JvmScope scope = new MainJvmScope(platformEnvironment, waiting))
			{
				return executeServed(args, plugin,
					SessionHarness.installedCopies(platformEnvironment),
					linkNotices -> ToolScope.forSession(platformEnvironment, SessionHarness.installed(),
						scope.waiting(), linkNotices),
					Clock.systemUTC(), waiting.every(Duration.ofMillis(100)), output, errors);
			}
		}
		SessionRequestAccess.Shell shell = SessionRequestAccess.Shell.valueOf(
			environment.get(SessionRequestAccess.SHELL_VARIABLE));
		return HarnessRunnerOptions.refusingInvalidArguments(() -> execute(args, Path.of(directory), shell,
			Clock.systemUTC(), waiting.every(Duration.ofMillis(100)), output), errors);
	}

	/**
	 * Prints the reply of a turn of a conversation, as {@link ConversationReply#print} does.
	 *
	 * @param args   {@code --reply <folder> --turn <n>}, with {@code --status-only} to print nothing
	 * @param output receives the reply
	 * @return the status that {@link ConversationReply#print} returns
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if options are incomplete, unknown, repeated, or invalid
	 * @throws IOException              if the conversation's file cannot be read
	 */
	public static int reply(String[] args, PrintWriter output) throws IOException
	{
		requireThat(args, "args").isNotNull();
		requireThat(output, "output").isNotNull();
		Path folder = null;
		Integer turn = null;
		boolean statusOnly = false;
		for (int index = 0; index < args.length; ++index)
		{
			String option = args[index];
			if (option.equals("--status-only"))
			{
				statusOnly = true;
				continue;
			}
			if (index + 1 == args.length)
				throw new InvalidArgumentsException("Missing value for " + option);
			String value = args[index + 1];
			index += 1;
			switch (option)
			{
				case "--reply" ->
				{
					if (folder != null)
						throw new InvalidArgumentsException("Repeated option: " + option);
					folder = Path.of(value);
				}
				case "--turn" ->
				{
					if (turn != null)
						throw new InvalidArgumentsException("Repeated option: " + option);
					try
					{
						turn = Integer.parseInt(value);
					}
					catch (NumberFormatException _)
					{
						throw new InvalidArgumentsException("--turn needs a turn number, not " + value);
					}
				}
				default -> throw new InvalidArgumentsException("Unsupported option: " + option);
			}
		}
		if (folder == null || turn == null)
			throw new InvalidArgumentsException("--reply requires a folder and --turn");
		return ConversationReply.print(folder, turn, statusOnly, output);
	}

	/**
	 * Prints the identifier that the harness gave a launched session, as {@link SessionIdLookup#print} does.
	 *
	 * @param args   {@code --session-id <folder-or-transcript>}
	 * @param output receives the identifier or the reason that there is none
	 * @return the status that {@link SessionIdLookup#print} returns
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the options are incomplete, unknown, repeated, or invalid
	 * @throws IOException              if the record cannot be read
	 */
	public static int sessionId(String[] args, PrintWriter output) throws IOException
	{
		requireThat(args, "args").isNotNull();
		requireThat(output, "output").isNotNull();
		if (args.length != 2 || !args[0].equals(SESSION_ID_OPTION))
		{
			throw new InvalidArgumentsException(SESSION_ID_OPTION + " takes one conversation folder or transcript and " +
				"no other option or argument");
		}
		return SessionIdLookup.print(Path.of(args[1]), output);
	}

	/**
	 * Writes a request of a harness session's command outside a nested session for the session's request server, as
	 * {@link #execute(String[], Path, Path, RequestLimits, SessionRequestAccess.Shell, Clock, Pause, PrintWriter)}
	 * does for a nested session's runner. A new request that no request server serves is refused before it changes
	 * anything, naming the command that starts the server. {@code --await} needs no request server for a response that
	 * one published before it ended, and fails when there is none.
	 *
	 * @param args   submission options or await options
	 * @param plugin the folder of the plugin that holds the command
	 * @param installed finds the installed copies of CAT, which name the request server that a copy of CAT points to
	 * @param scopes opens the command's tool scope, which gives the session's CAT session directory
	 * @param clock  measures the wait bound
	 * @param pause  paces response checks
	 * @param output receives response paths or timeout instructions
	 * @param errors receives the reason when no request server serves the session
	 * @return the status that {@code execute} returns, or {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if no
	 *   request server serves the session of a new request
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if options are incomplete, unknown, repeated, or invalid
	 * @throws IOException              if no harness session runs the command, request I/O fails, or the request server
	 *                                  ends before it publishes the response that the command waits for
	 */
	public static int executeServed(String[] args, Path plugin, InstalledCopies installed,
		RequestServer.SessionScope scopes, Clock clock, Pause pause, PrintWriter output, PrintWriter errors)
		throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(installed, "installed").isNotNull();
		requireThat(scopes, "scopes").isNotNull();
		requireThat(errors, "errors").isNotNull();
		try (ToolScope tools = scopes.open(errors::println))
		{
			if (tools.sessionDirectory().isEmpty())
			{
				throw new IOException("Session requests are unavailable; start the runner with --session-requests " +
					"<count>, or run this command in a harness session");
			}
			SessionDirectory session = tools.sessionDirectory().get();
			// The response that --await names may be published already, by a request server that has ended since
			if (!awaits(args) && !RequestServer.serves(session, tools))
			{
				errors.println(RequestServer.missingServer(plugin, installed));
				return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
			}
			return execute(args, RequestServer.requests(session), RequestArchive.NULL_DEVICE, RequestLimits.UNBOUNDED,
				() -> RequestServer.serves(session, tools), clock, pause, output,
				"\"" + plugin.resolve(PluginDirectory.BIN).resolve("request-session") + "\"");
		}
	}

	/**
	 * Indicates whether a command waits again for an existing request.
	 *
	 * @param args the command's options
	 * @return {@code true} if {@code --await} is one of the options, rather than the value of one
	 */
	private static boolean awaits(String[] args)
	{
		for (int index = 0; index < args.length; ++index)
		{
			if (args[index].equals(AWAIT_OPTION))
				return true;
			if (!FLAG_OPTIONS.contains(args[index]))
				index += 1;
		}
		return false;
	}

	/**
	 * Runs the sandbox probe of a request that a harness session's command sends to the session's request server.
	 * A request inside a nested session goes to the nested session's runner, which set the session's sandbox itself,
	 * and runs none.
	 *
	 * @param request  the request's manifest
	 * @param requests the directory into which the request is published
	 * @param id       the request's name
	 * @param limits   the bounds of the request's archive, which tell a request to a request server from one inside a
	 *                 nested session
	 * @param json     reads the session directory's marker
	 */
	private static void stampProbe(ObjectNode request, Path requests, String id, RequestLimits limits,
		JsonMapper json)
	{
		if (!limits.equals(RequestLimits.IN_NESTED_SESSION))
		{
			SandboxProbes.stamp(request, requests, id, request.path(RequestArchive.OPTIMIZER_SESSION).asBoolean(false),
				json);
		}
	}

	/**
	 * Writes a request atomically and waits, or waits again for an existing request. A response that exists but cannot
	 * be read or parsed yet is checked again until the wait bound. On timeout prints the id and the exact follow-up
	 * command, followed by the response path and the failure if the last check could not read it. Response paths are
	 * printed even for unsuccessful requested sessions.
	 *
	 * @param args     submission options or await options
	 * @param requests the owning nested session's requests directory
	 * @param clock    measures the wait bound
	 * @param pause    paces response checks
	 * @param output   receives response paths or timeout instructions
	 * @return 0 for completed, 2 for refused, 1 for another response status, or 3 after the wait bound (default 300
	 *         seconds)
	 * @throws IllegalArgumentException if options are incomplete, unknown, repeated, or invalid
	 * @throws IOException              if request I/O fails or a pause is cut short
	 */
	public static int execute(String[] args, Path requests, Clock clock, Pause pause, PrintWriter output)
		throws IOException
	{
		return execute(args, requests, RequestArchive.NULL_DEVICE, RequestLimits.IN_NESTED_SESSION, clock, pause, output);
	}

	/**
	 * Writes a request atomically and waits, or waits again for an existing request. A response that exists but cannot
	 * be read or parsed yet is checked again until the wait bound. On timeout prints the id and the exact follow-up
	 * command in the session's shell, followed by the response path and the failure if the last check could not read it.
	 * Response paths are printed even for unsuccessful requested sessions.
	 *
	 * @param args       submission options or await options
	 * @param requests   the owning nested session's requests directory
	 * @param shell      the shell that runs the request launcher
	 * @param clock      measures the wait bound
	 * @param pause      paces response checks
	 * @param output     receives response paths or timeout instructions
	 * @return 0 for completed, 2 for refused, 1 for another response status, or 3 after the wait bound (default 300
	 *         seconds)
	 * @throws IllegalArgumentException if options are incomplete, unknown, repeated, or invalid
	 * @throws IOException              if request I/O fails or a pause is cut short
	 */
	public static int execute(String[] args, Path requests, SessionRequestAccess.Shell shell, Clock clock, Pause pause,
		PrintWriter output) throws IOException
	{
		return execute(args, requests, RequestArchive.NULL_DEVICE, RequestLimits.IN_NESTED_SESSION, shell, clock, pause,
			output);
	}

	/**
	 * Writes a request atomically and waits, or waits again for an existing request. A response that exists but cannot
	 * be read or parsed yet is checked again until the wait bound. On timeout prints the id and the exact follow-up
	 * command, followed by the response path and the failure if the last check could not read it. Response paths are
	 * printed even for unsuccessful requested sessions.
	 *
	 * @param args       submission options or await options
	 * @param requests   the owning nested session's requests directory
	 * @param nullDevice the null device, which a sandbox mounts over each file that the session may not read; the
	 *                   request leaves those files out of the trees that it carries
	 * @param limits     the bounds that the request's archive must stay within
	 * @param clock      measures the wait bound
	 * @param pause      paces response checks
	 * @param output     receives response paths or timeout instructions
	 * @return 0 for completed, 2 for refused, 1 for another response status, or 3 after the wait bound (default 300
	 *         seconds)
	 * @throws IllegalArgumentException if options are incomplete, unknown, repeated, or invalid
	 * @throws IOException              if request I/O fails, a pause is cut short, or the request exceeds
	 *                                  {@code limits}
	 */
	public static int execute(String[] args, Path requests, Path nullDevice, RequestLimits limits, Clock clock,
		Pause pause, PrintWriter output) throws IOException
	{
		return execute(args, requests, nullDevice, limits, SessionRequestAccess.Shell.POSIX, clock, pause, output);
	}

	/**
	 * Writes a request atomically and waits, or waits again for an existing request. A response that exists but cannot
	 * be read or parsed yet is checked again until the wait bound. On timeout prints the id and the exact follow-up
	 * command in the session's shell, followed by the response path and the failure if the last check could not read it.
	 * Response paths are printed even for unsuccessful requested sessions.
	 *
	 * @param args       submission options or await options
	 * @param requests   the owning nested session's requests directory
	 * @param nullDevice the null device, which a sandbox mounts over each file that the session may not read; the
	 *                   request leaves those files out of the trees that it carries
	 * @param limits     the bounds that the request's archive must stay within
	 * @param shell      the shell that runs the request launcher
	 * @param clock      measures the wait bound
	 * @param pause      paces response checks
	 * @param output     receives response paths or timeout instructions
	 * @return 0 for completed, 2 for refused, 1 for another response status, or 3 after the wait bound (default 300
	 *         seconds)
	 * @throws IllegalArgumentException if options are incomplete, unknown, repeated, or invalid
	 * @throws IOException              if request I/O fails or a pause is cut short or the request exceeds
	 *                                  {@code limits}
	 */
	public static int execute(String[] args, Path requests, Path nullDevice, RequestLimits limits,
		SessionRequestAccess.Shell shell,
		Clock clock, Pause pause, PrintWriter output) throws IOException
	{
		requireThat(shell, "shell").isNotNull();
		String launcher;
		if (shell == SessionRequestAccess.Shell.POWERSHELL)
			launcher = "& $env:" + SessionRequestAccess.LAUNCHER_VARIABLE;
		else
			launcher = "\"$" + SessionRequestAccess.LAUNCHER_VARIABLE + "\"";
		// The nested session's runner lives as long as the nested session whose command waits
		return execute(args, requests, nullDevice, limits, () -> true, clock, pause, output, launcher);
	}

	/**
	 * Writes a request atomically and waits, or waits again for an existing request.
	 *
	 * @param args       submission options or await options
	 * @param requests   the directory into which the request is written
	 * @param nullDevice the null device, which a sandbox mounts over each file that the session may not read
	 * @param limits     the bounds that the request's archive must stay within
	 * @param server     tells whether the runner that serves the request can still answer it
	 * @param clock      measures the wait bound
	 * @param pause      paces response checks
	 * @param output     receives response paths or timeout instructions
	 * @param launcher   the command, in the session's shell, that runs the request launcher again
	 * @return 0 for completed, 2 for refused, 1 for another response status, or 3 after the wait bound
	 * @throws IllegalArgumentException if options are incomplete, unknown, repeated, or invalid
	 * @throws IOException              if request I/O fails, a pause is cut short, the request exceeds
	 *                                  {@code limits}, or the runner ends before it publishes the response
	 */
	private static int execute(String[] args, Path requests, Path nullDevice, RequestLimits limits,
		SessionRequestForwarder.ServerCheck server, Clock clock, Pause pause, PrintWriter output, String launcher)
		throws IOException
	{
		requireThat(args, "args").isNotNull();
		requireThat(requests, "requests").isNotNull();
		requireThat(nullDevice, "nullDevice").isNotNull();
		requireThat(limits, "limits").isNotNull();
		requireThat(clock, "clock").isNotNull();
		requireThat(pause, "pause").isNotNull();
		requireThat(output, "output").isNotNull();
		JsonMapper json = JsonMapper.builder().build();
		ObjectNode request = json.createObjectNode().put("format_version", RequestArchive.VERSION);
		request.putArray("prompts");
		request.putArray("plugins");
		String id = "";
		Path conversation = null;
		Duration wait = Duration.ofSeconds(300);
		Set<String> scalars = new HashSet<>();
		for (int index = 0; index < args.length; ++index)
		{
			String option = args[index];
			if (FLAG_OPTIONS.contains(option))
			{
				request.put(option.substring(2).replace('-', '_'), true);
				continue;
			}
			if (index + 1 == args.length)
				throw new InvalidArgumentsException("Missing value for " + option);
			String value = args[index + 1];
			index += 1;
			if (option.equals("--prompt") || option.equals("--plugin"))
			{
				String field = "prompts";
				if (option.equals("--plugin"))
					field = "plugins";
				request.withArray(field).add(Path.of(value).toAbsolutePath().toString());
				continue;
			}
			if (!scalars.add(option))
				throw new InvalidArgumentsException("Repeated option: " + option);
			switch (option)
			{
				case AWAIT_OPTION -> id = value;
				case "--wait" ->
				{
					long seconds = HarnessRunnerOptions.parseLong(option, value);
					if (seconds <= 0)
						throw new InvalidArgumentsException(option + " requires a positive number of seconds: " + value);
					wait = Duration.ofSeconds(seconds);
				}
				case "--project" -> request.put("project", Path.of(value).toAbsolutePath().toString());
				case "--harness", "--model", "--effort" -> request.put(option.substring(2), value);
				case RunnerArguments.HARNESS_HOME_OPTION ->
				{
					// Inside a nested session, the nested session's runner, which runs with the user's permissions, would
					// otherwise start a session in a folder that the session chose
					if (limits.equals(RequestLimits.IN_NESTED_SESSION))
					{
						throw new InvalidArgumentsException("Inside a nested session, the parent runner chooses the " +
							"harness home of the sessions it starts. Run the request again without " + option + ".");
					}
					if (!Path.of(value).isAbsolute())
					{
						throw new InvalidArgumentsException(option + " must name an absolute folder, but it names " + value +
							". Name the harness home by its absolute path.");
					}
					request.put(RequestArchive.HARNESS_HOME, value);
				}
				case AuthenticationOptions.HOME_OPTION ->
				{
					// Inside a nested session, the nested session's runner, which runs with the user's permissions, would
					// otherwise read files that the session chose
					if (limits.equals(RequestLimits.IN_NESTED_SESSION))
					{
						throw new InvalidArgumentsException("Inside a nested session, the parent runner chooses " + option +
							" for the sessions it starts. Run the request again without " + option + ".");
					}
					request.put("home", AuthenticationOptions.parseHome(value).toString());
				}
				case SESSION_REQUESTS_OPTION, REQUEST_DEPTH_OPTION -> throw sessionRequestOptionRefusal(option, limits);
				case Conversation.OPTION -> conversation = Path.of(value).toAbsolutePath();
				case ExtraPermissions.OPTION ->
				{
					ExtraPermissions extra = HarnessRunnerOptions.readExtraPermissions(json, Path.of(value));
					if (!extra.isEmpty())
						request.set(RequestArchive.EXTRA_PERMISSIONS, extra.toDocument(json));
				}
				default -> throw new InvalidArgumentsException("Unsupported option: " + option);
			}
		}
		// Only a wait for an existing request may find that no request server ever created the directory
		if (id.isEmpty())
			requireThat(requests, "requests").isDirectory();
		if (conversation != null)
		{
			if (!id.isEmpty() || scalars.contains("--wait") || !request.path("prompts").isEmpty())
			{
				throw new InvalidArgumentsException(Conversation.OPTION + " cannot be used with --prompt, --wait or " +
					"--await");
			}
			if (!request.hasNonNull("project") || !request.hasNonNull("harness"))
				throw new InvalidArgumentsException("A request requires --harness and --project");
			HarnessRunnerOptions.requireProfile(request.path("harness").asString(), request.path("model").asString(""),
				request.path("effort").asString(""));
			id = UUID.randomUUID().toString();
			stampProbe(request, requests, id, limits, json);
			JsonNode result = SessionRequestForwarder.converse(json, request, requests, id, server, conversation,
				nullDevice, limits, clock, pause, OutputStream.nullOutputStream(), null, (_, _) ->
				{
				});
			output.println(responseFile(requests, id));
			return exitStatus(result);
		}
		if (id.isEmpty())
		{
			if (!request.hasNonNull("project") || !request.hasNonNull("harness") || request.path("prompts").isEmpty())
				throw new InvalidArgumentsException("A request requires --harness, --project and at least one --prompt");
			HarnessRunnerOptions.requireProfile(request.path("harness").asString(), request.path("model").asString(""),
				request.path("effort").asString(""));
			id = UUID.randomUUID().toString();
			stampProbe(request, requests, id, limits, json);
			// The broker has the user's permissions while this sandboxed session keeps running. If it walked our
			// directories, we could swap a link or junction into its path and make it read a file we may not read.
			// Packing here makes the sandbox refuse that read; the broker opens only one file in requests, with no
			// session-controlled directory along its path.
			RequestArchive.pack(json, requests.toAbsolutePath().resolve(id + RequestArchive.EXTENSION), request,
				List.of(), nullDevice, limits);
		}
		else
		{
			if (!Set.of(AWAIT_OPTION, "--wait").containsAll(scalars) || !request.path("prompts").isEmpty() ||
				!request.path("plugins").isEmpty() || request.has("session_transcripts") || request.has("install_cat") ||
				request.has(RequestArchive.EXTRA_PERMISSIONS))
				throw new InvalidArgumentsException("--await accepts only --wait");
			if (!id.matches(REQUEST_ID_PATTERN))
			{
				throw new InvalidArgumentsException("--await requires the identifier that a request printed, made of " +
					"letters, digits, '_' and '-': " + id);
			}
			validateId(id);
		}
		Path response = responseFile(requests, id);
		Instant deadline = clock.instant().plus(wait);
		while (true)
		{
			// Asked before the response is looked for, so that a response that the runner published before it ended is
			// found
			boolean served = server.isServed();
			String readFailure = "";
			if (Files.exists(response))
			{
				try
				{
					JsonNode result = json.readTree(response.toFile());
					output.println(response);
					return exitStatus(result);
				}
				catch (JacksonException e)
				{
					// Right after the broker moves the response into place, Windows can refuse to open it while another
					// process, such as an indexer or antivirus, still holds it, and some file systems can briefly show an
					// incomplete document. Failing here would end the wait that the session asked for, so both kinds of
					// failure are retried; one that lasts until the deadline is reported with the timeout.
					readFailure = e.getMessage().replaceAll("\\s*\\R\\s*", " ");
				}
			}
			else if (!served)
				throw SessionRequestForwarder.serverEnded(requests, id);
			if (!clock.instant().isBefore(deadline))
			{
				output.println("id=" + id);
				output.println(launcher + " " + AWAIT_OPTION + " " + id);
				if (!readFailure.isEmpty())
					output.println("unreadable=" + response + ": " + readFailure);
				return 3;
			}
			pause.pause();
		}
	}

	/**
	 * Explains why the launcher refuses an option that lets the requested session request sessions.
	 *
	 * @param option the option
	 * @param limits the bounds that tell a request inside a nested session from one outside it
	 * @return the exception that refuses the option
	 */
	private static InvalidArgumentsException sessionRequestOptionRefusal(String option, RequestLimits limits)
	{
		if (limits.equals(RequestLimits.IN_NESTED_SESSION))
		{
			return new InvalidArgumentsException("Inside a nested session, the parent runner chooses how many " +
				"sessions a requested session may request. Run the request again without " + option + ".");
		}
		return new InvalidArgumentsException("Unsupported option: " + option + ". request-session starts a session " +
			"that requests no sessions of its own. To start a session that may request sessions, run claude-runner " +
			"or codex-runner, whichever runs the session's harness, with " + SESSION_REQUESTS_OPTION + " <count>.");
	}

	/**
	 * Returns the exit status of a request that its response ended.
	 *
	 * @param response the request's response
	 * @return 0 if the requested session completed, {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if the nested
	 *   session's runner refused the request, or 1 otherwise
	 */
	private static int exitStatus(JsonNode response)
	{
		return switch (response.path("status").asString(""))
		{
			case "completed" -> 0;
			case "refused" -> HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
			default -> 1;
		};
	}

	/**
	 * Returns the file in which the nested session's runner answers a request.
	 *
	 * @param requests the nested session's requests directory
	 * @param id       the request identifier
	 * @return the file
	 */
	private static Path responseFile(Path requests, String id)
	{
		return SessionRequestAccess.responsesDirectory(requests).resolve(id).resolve("response.json");
	}

	/**
	 * Rejects identifiers that could escape a response directory.
	 *
	 * @param id the generated request identifier
	 * @throws IllegalArgumentException if the id is not a safe filename component
	 */
	static void validateId(String id)
	{
		requireThat(id, "id").matches(REQUEST_ID_PATTERN);
	}

	/**
	 * Publishes one document with an atomic same-directory move. Removes an unpublished temporary file on failure.
	 *
	 * @param json        the document mapper
	 * @param destination the final path
	 * @param value       the document
	 * @throws IOException if serialization or the atomic move fails
	 */
	static void write(JsonMapper json, Path destination, ObjectNode value) throws IOException
	{
		Path temporary = Files.createTempFile(destination.getParent(), ".request-", ".json");
		try
		{
			json.writeValue(temporary.toFile(), value);
			Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
		}
		finally
		{
			Files.deleteIfExists(temporary);
		}
	}

	/**
	 * Prevents construction.
	 */
	private SessionRequestCli()
	{
	}
}
