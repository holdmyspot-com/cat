package com.holdmyspot.cat.codex.runner;

import static com.holdmyspot.cat.codex.CodexPluginInfo.HARNESS_ID;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.JvmScope;
import com.holdmyspot.cat.common.MainJvmScope;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.ProcessTreeStop;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.launcher.ProcessHandleTable;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * The Codex plugin's {@code request-server} program, which a Codex session's agent starts as a command that keeps
 * running, outside the session's sandbox, through the only rule that CAT's install adds. It serves the sessions that
 * the Codex session's commands request outside a nested session, within the sandbox policy that the session's settings
 * and its thread's latest turn give, and starts each requested session through the runner that {@code codex-runner} or
 * {@code claude-runner} would start.
 */
public final class CodexRequestServerCli
{
	/**
	 * How often the server checks for requests and for the end of its session.
	 */
	private static final Duration POLL = Duration.ofMillis(100);

	/**
	 * Prevents instantiation.
	 */
	private CodexRequestServerCli()
	{
	}

	/**
	 * Serves the Codex session whose command runs the program until that session's Codex process ends, as
	 * {@link RequestServer#serve(String[], RequestServer.Host, PrintWriter)} describes.
	 * <p>
	 * If the server cannot read or answer the session's requests, it prints why, without a stack trace, and exits with
	 * status {@value HarnessRunnerOptions#FAILED_LAUNCH_STATUS}.
	 *
	 * @param args the program's arguments, which must be none
	 */
	public static void main(String[] args)
	{
		Map<String, String> environment = Platform.current().environment(System.getenv());
		Path plugin = PluginDirectory.of(CodexRequestServerCli.class);
		ProcessTreeStop.onExit();
		int status;
		try (JvmScope scope = new MainJvmScope(environment, Pause::sleeping))
		{
			RequestServer.Host host = host(scope, environment, plugin, Platform.current(), Pause.sleeping(POLL));
			status = HarnessRunnerOptions.reportingFailures(() -> RequestServer.serve(args, host, errors()), errors());
		}
		System.exit(status);
	}

	/**
	 * Returns what the Codex plugin gives its request server.
	 *
	 * @param scope       the borrowed process scope, which starts each requested session's runner
	 * @param environment the server's environment
	 * @param plugin      the absolute folder of the plugin
	 * @param platform    the platform that runs the server, which decides whether the server refuses to run
	 * @param pause       the wait between two checks of the server for its session's requests
	 * @return what the plugin gives the server
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code plugin} is not absolute
	 */
	public static RequestServer.Host host(JvmScope scope, Map<String, String> environment, Path plugin,
		Platform platform, Pause pause)
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(plugin, "plugin").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(pause, "pause").isNotNull();
		return new RequestServer.Host(HARNESS_ID, CodexRunnerCli.MARKERS.running(environment),
			Optional.empty(), plugin,
			CodexRunnerCli.installedCopies(environment),
			() -> CodexServedSession.sandboxed(RequestServer.program(plugin, platform), environment),
			CodexServedSession.sessions(environment),
			() -> CodexRunnerCli.toolScope(environment, scope.waiting()),
			RequestServer.LoginServices.system(environment),
			variables -> starter(scope, plugin, environment, variables),
			new ProcessHandleTable(HarnessProcesses.system()),
			pause, platform,
			() ->
			{
				throw new SessionRefusedException("This request server does not report the sandbox status");
			});
	}

	/**
	 * Returns a writer for the server's standard error that flushes each line.
	 *
	 * @return the writer
	 */
	private static PrintWriter errors()
	{
		return new PrintWriter(System.err, true, StandardCharsets.UTF_8);
	}

	/**
	 * Returns the starter of the sessions that the server's harness session requests, which starts the runner of the
	 * requested harness: the {@code codex-runner} of this plugin, or the {@code claude-runner} of the Claude
	 * artifact that the {@code claude-artifact} launcher finds.
	 *
	 * @param scope          the borrowed process scope, which starts each runner
	 * @param artifact       this plugin's folder
	 * @param environment    the host environment, which each runner receives without the harness markers that
	 *                       {@link CodexRunnerCli#MARKERS} reads, so that it is not taken for a harness session's
	 *                       launch
	 * @param loginVariables the variables through which each runner, and each runner that it starts, reaches the
	 *                       server's login service
	 * @return the starter
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static RequestedRunner.Resolver starter(JvmScope scope, Path artifact, Map<String, String> environment,
		Map<String, String> loginVariables)
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(artifact, "artifact").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(loginVariables, "loginVariables").isNotNull();
		Map<String, String> runner = new HashMap<>(CodexRunnerCli.MARKERS.without(environment));
		runner.putAll(loginVariables);
		Map<String, String> copy = Map.copyOf(runner);
		return harness -> CodexRunnerCli.requestedRunner(scope, artifact, harness, copy).select(copy);
	}

	/**
	 * Returns the Codex settings entries that let a session's commands write paths and reach hosts, as a
	 * {@link ParentPolicySource#permissionEntries(List, Set)} names them.
	 *
	 * @param writes the paths
	 * @param hosts  the hosts
	 * @return the instruction that names the entries
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if both are empty
	 */
	public static String permissionEntries(List<Path> writes, Set<String> hosts)
	{
		requireThat(writes, "writes").isNotNull();
		requireThat(hosts, "hosts").isNotNull();
		if (writes.isEmpty() && hosts.isEmpty())
			throw new IllegalArgumentException("writes and hosts may not both be empty");
		List<String> additions = new ArrayList<>();
		if (!writes.isEmpty())
		{
			List<String> entries = new ArrayList<>();
			for (Path write : writes)
				entries.add("\"" + TomlStrings.escape(write.toString()) + "\" = \"write\"");
			additions.add(String.join(" and ", entries) + " under [permissions.<profile>.filesystem]");
		}
		if (!hosts.isEmpty())
		{
			List<String> entries = new ArrayList<>();
			for (String host : new TreeSet<>(hosts))
				entries.add("\"" + TomlStrings.escape(host) + "\" = \"allow\"");
			additions.add(String.join(" and ", entries) + " under [permissions.<profile>.network.domains]");
			// Codex's managed network proxy blocks these hosts unless the profile also lets commands bind local
			// addresses, even when its domains allow them
			if (hosts.stream().anyMatch(ChildPolicy::needsLocalBinding))
				additions.add("allow_local_binding = true under [permissions.<profile>.network]");
		}
		String instruction = "add " + String.join(" and ", additions) + " in Codex's config.toml, where " +
			"<profile> is the permissions profile that default_permissions names";
		if (!writes.isEmpty())
		{
			instruction += "; a session that sets sandbox_mode instead lists the paths in " +
				"sandbox_workspace_write.writable_roots";
		}
		return instruction;
	}
}
