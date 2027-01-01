package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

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
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@code sandbox-status} command, which CAT's {@code sandbox-status} rule runs: it asks the request server of the
 * session that runs it what the session's sandbox lets its commands do with each folder on {@code PATH}, and prints the
 * server's report. The server reads the session from outside its sandbox, and runs the write test of each folder that
 * the session's settings leave uncertain there.
 */
public final class SandboxStatusCli
{
	/**
	 * How often the command checks for the server's answer.
	 */
	private static final Duration POLL = Duration.ofMillis(100);

	/**
	 * Prevents instantiation.
	 */
	private SandboxStatusCli()
	{
	}

	/**
	 * Runs the command and ends the process with the status that {@link #run} returns.
	 *
	 * @param args no arguments, or {@code --help}
	 */
	public static void main(String[] args)
	{
		int status = run(CommandLineArguments.recover(args), System.getenv(),
			PluginDirectory.of(SandboxStatusCli.class), Pause::sleeping,
			new PrintWriter(System.out, true, StandardCharsets.UTF_8),
			new PrintWriter(System.err, true, StandardCharsets.UTF_8));
		System.exit(status);
	}

	/**
	 * Runs the command. A refusal prints its reason and ends with status
	 * {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS}; a failure prints what failed and ends with status
	 * {@value HarnessRunnerOptions#FAILED_LAUNCH_STATUS}.
	 *
	 * @param args        no arguments, or {@code --help}
	 * @param environment the process's environment
	 * @param plugin      the folder of the plugin that holds the command
	 * @param waiting     how the command waits for the server's answer
	 * @param output      receives the report
	 * @param errors      receives the reason for a refusal or a failure
	 * @return {@code 0} if the command printed the report, {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if its
	 *   arguments are invalid, it runs in a nested session, no request server serves the session, or the server
	 *   refuses, or {@value HarnessRunnerOptions#FAILED_LAUNCH_STATUS} if the request or the report fails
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
		if (Arrays.equals(args, new String[]{"--help"}))
		{
			output.println("Usage: sandbox-status");
			return 0;
		}
		if (args.length != 0)
		{
			errors.println("sandbox-status takes no arguments. Usage: sandbox-status");
			return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
		}
		String nested = environment.get(SessionRequestAccess.REQUESTS_VARIABLE);
		if (nested != null && !nested.isBlank())
		{
			errors.println(SessionRequestBroker.NESTED_SANDBOX_STATUS);
			return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
		}
		Map<String, String> platformEnvironment = Platform.current().environment(environment);
		return HarnessRunnerOptions.reportingFailures(() ->
		{
			try (JvmScope scope = new MainJvmScope(platformEnvironment, waiting))
			{
				return execute(plugin, SessionHarness.installedCopies(platformEnvironment),
					linkNotices -> ToolScope.forSession(platformEnvironment, SessionHarness.installed(),
						scope.waiting(), linkNotices),
					scope.json(), waiting.every(POLL), Platform.current(), output, errors);
			}
		}, errors);
	}

	/**
	 * Asks the request server of the session that runs the command for the report of the session's sandbox, and prints
	 * it.
	 *
	 * @param plugin    the folder of the plugin that holds the command
	 * @param installed finds the installed copies of CAT, which name the request server that a copy of CAT points to
	 * @param scopes    opens the command's tool scope, which gives the session's CAT session directory
	 * @param json      the document mapper
	 * @param pause     paces the checks for the server's answer
	 * @param platform  the platform that runs the command, which decides the name of the server's launcher
	 * @param output    receives the report
	 * @param errors    receives the reason for a refusal
	 * @return {@code 0} if the command printed the report, or {@value HarnessRunnerOptions#REFUSED_LAUNCH_STATUS} if
	 *   no request server serves the session or the server refuses
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if no harness session runs the command, the request cannot be sent, or the server
	 *                              fails or ends before it answers
	 */
	public static int execute(Path plugin, InstalledCopies installed, RequestServer.SessionScope scopes,
		JsonMapper json, Pause pause, Platform platform, PrintWriter output, PrintWriter errors) throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(installed, "installed").isNotNull();
		requireThat(scopes, "scopes").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(pause, "pause").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(output, "output").isNotNull();
		requireThat(errors, "errors").isNotNull();
		WorktreeRequestClient.Router router = () ->
		{
			try (ToolScope tools = scopes.open(errors::println))
			{
				if (tools.sessionDirectory().isEmpty())
				{
					throw new IOException("No harness session runs this command, so it has no sandbox to report. Ask " +
						"a Claude Code or Codex session for the sandbox status of that session.");
				}
				Optional<Path> requests = RequestServer.servedRequests(tools);
				return requests.map(path -> new ServerChannel(path, scopes, errors::println));
			}
		};
		Optional<String> report;
		try
		{
			report = new SandboxStatusClient(router, json, pause).report();
		}
		catch (SessionRefusedException e)
		{
			errors.println(e.getMessage());
			return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
		}
		if (report.isEmpty())
		{
			errors.println(RequestServer.missingStatusServer(plugin, installed.find(), platform));
			return HarnessRunnerOptions.REFUSED_LAUNCH_STATUS;
		}
		output.print(report.get());
		if (!report.get().endsWith("\n"))
			output.println();
		output.flush();
		return 0;
	}

	/**
	 * The channel to the request server of the session, which keeps each response until its requester removes it.
	 *
	 * @param requests the server's requests directory
	 * @param scopes   opens the command's tool scope, which tells whether the server still serves the session
	 * @param linkNotices receives what opening the session directory says about the links that it removed there
	 */
	private record ServerChannel(Path requests, RequestServer.SessionScope scopes, Consumer<String> linkNotices)
		implements WorktreeRequestClient.Channel
	{
		@Override
		public boolean isServed() throws IOException
		{
			try (ToolScope tools = scopes.open(linkNotices))
			{
				Optional<SessionDirectory> session = tools.sessionDirectory();
				return session.isPresent() && RequestServer.serves(session.get(), tools);
			}
		}

		@Override
		public boolean removesResponses()
		{
			return true;
		}

		@Override
		public void close()
		{
		}
	}
}
