package com.holdmyspot.cat.claude.runner;

import static com.holdmyspot.cat.claude.ClaudePluginInfo.HARNESS_ID;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.ClaudePathCheck;
import com.holdmyspot.cat.claude.layout.ClaudeInstallation;
import com.holdmyspot.cat.claude.policy.ClaudeCommandSession;
import com.holdmyspot.cat.claude.policy.ClaudePolicyReader;
import com.holdmyspot.cat.claude.policy.ClaudePolicyReading;
import com.holdmyspot.cat.claude.policy.ClaudeSession;
import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.common.JvmScope;
import com.holdmyspot.cat.common.MainJvmScope;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.SessionHarness;
import com.holdmyspot.cat.common.ShellQuoting;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.WritablePathEntries;
import com.holdmyspot.cat.common.WriteProbeCommand;
import com.holdmyspot.cat.common.installer.engine.PluginInstall;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.ProcessTreeStop;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.launcher.ParentPolicySource;
import com.holdmyspot.cat.common.runner.launcher.ProcessHandleTable;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.RequiredWriteDenials;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Claude plugin's {@code request-server} program, which a Claude Code session's agent starts in the background,
 * outside the session's sandbox, through the only sandbox exception that CAT's install adds. It serves the sessions
 * that the Claude Code session's commands request outside a nested session, within the sandbox policy that the
 * session's settings give, and starts each requested session through the runner that {@code claude-runner} or {@code
 * codex-runner} would start.
 */
public final class ClaudeRequestServerCli
{
	/**
	 * How often the server checks for requests and for the end of its session.
	 */
	private static final Duration POLL = Duration.ofMillis(100);
	/**
	 * The variable that names Claude Code's configuration folder.
	 */
	private static final String CLAUDE_HOME_VARIABLE = "CLAUDE_CONFIG_DIR";
	/**
	 * The variable that names Codex's home folder.
	 */
	private static final String CODEX_HOME_VARIABLE = "CODEX_HOME";

	/**
	 * Returns the Claude Code session that the server serves.
	 */
	@FunctionalInterface
	public interface SessionSource
	{
		/**
		 * Returns the session.
		 *
		 * @return the session
		 * @throws PolicyRefusal if the session cannot be identified
		 */
		ClaudeSession session() throws PolicyRefusal;
	}

	/**
	 * Prevents instantiation.
	 */
	private ClaudeRequestServerCli()
	{
	}

	/**
	 * Serves the Claude Code session whose command runs the program until that session's Claude Code process ends,
	 * as {@link RequestServer#serve(String[], RequestServer.Host, PrintWriter)} describes.
	 * <p>
	 * If the server cannot read or answer the session's requests, it prints why, without a stack trace, and exits with
	 * status {@value HarnessRunnerOptions#FAILED_LAUNCH_STATUS}.
	 *
	 * @param args the program's arguments, which must be none
	 */
	public static void main(String[] args)
	{
		Map<String, String> environment = Platform.current().environment(System.getenv());
		Path plugin = PluginDirectory.of(ClaudeRequestServerCli.class);
		ProcessTreeStop.onExit();
		int status;
		try (JvmScope scope = new MainJvmScope(environment, Pause::sleeping))
		{
			RequestServer.Host host = host(scope, environment, plugin, Pause.sleeping(POLL));
			Optional<RequestServer.ComparisonHost> comparison = comparisonHost(Platform.current(), environment);
			status = HarnessRunnerOptions.reportingFailures(() -> RequestServer.serve(args, host, errors(), comparison),
				errors());
		}
		System.exit(status);
	}

	/**
	 * Returns what the Claude Code plugin gives its request server.
	 *
	 * @param scope       the borrowed process scope, which starts each requested session's runner
	 * @param environment the server's environment
	 * @param plugin      the absolute folder of the plugin
	 * @param pause       the wait between two checks of the server for its session's requests
	 * @return what the plugin gives the server
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code plugin} is not absolute
	 */
	public static RequestServer.Host host(JvmScope scope, Map<String, String> environment, Path plugin, Pause pause)
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(plugin, "plugin").isNotNull();
		requireThat(pause, "pause").isNotNull();
		return new RequestServer.Host(HARNESS_ID, ClaudeRunnerCli.MARKERS.running(environment),
			refusal(Platform.current(), environment), plugin,
			ClaudeRunnerCli.installedCopies(environment),
			() -> ClaudeServedSession.sandboxed(RequestServer.program(plugin), environment),
			ClaudeServedSession.sessions(environment, plugin),
			linkNotices -> ToolScope.forSession(environment, SessionHarness.installed(), scope.waiting(), linkNotices),
			RequestServer.LoginServices.system(environment),
			variables -> starter(scope, plugin, environment, variables),
			new ProcessHandleTable(HarnessProcesses.system()),
			pause, Platform.current(), sandboxStatus(scope, plugin, environment),
			RequestedRunner.ProgramCheck.onSearchPath("git", environment));
	}

	/**
	 * Returns what serves a Claude Code optimizer's comparison of a Codex harness's startup hooks, which the server
	 * brokers to the Codex runner.
	 *
	 * @param platform    the platform that runs the server
	 * @param environment the server's environment, whose {@code PATH} names the native programs
	 * @return the comparison's host, or empty on native Windows, where the server offers no comparison
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Optional<RequestServer.ComparisonHost> comparisonHost(Platform platform,
		Map<String, String> environment)
	{
		requireThat(platform, "platform").isNotNull();
		requireThat(environment, "environment").isNotNull();
		// CAT cannot read yet what Claude Code's sandbox lets commands do on native Windows, so no optimizer of a Claude
		// Code session there runs trials or starts a comparison
		if (platform.isWindows())
			return Optional.empty();
		return Optional.of(ClaudeCodexComparison.host(environment, platform));
	}

	/**
	 * Returns what reports the sandbox of the Claude Code session that runs the server, for the {@code sandbox-status}
	 * command: for each request it finds the session as the server found it, takes from the probe of that command
	 * whether a sandbox confines the session's commands, reads its settings and command line, and settles each uncertain
	 * folder on the server's {@code PATH}, which is that of the session's commands, by running {@code claude -p} in the
	 * session's sandbox with the plugin's write-probe command. The test's {@code claude}
	 * gets the server's environment without the harness markers, so that it starts as a session of its own.
	 *
	 * @param scope       the borrowed process scope, which runs the program and paces the deletion of what it left
	 * @param plugin      this plugin's folder
	 * @param environment the server's environment
	 * @return the report's source
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static RequestServer.SandboxStatus sandboxStatus(JvmScope scope, Path plugin,
		Map<String, String> environment)
	{
		requireThat(scope, "scope").isNotNull();
		requireThat(plugin, "plugin").isNotNull();
		requireThat(environment, "environment").isNotNull();
		Map<String, String> copy = Map.copyOf(environment);
		Map<String, String> testEnvironment = Map.copyOf(ClaudeRunnerCli.MARKERS.without(copy));
		Platform platform = Platform.current();
		Path writeProbe = WriteProbeCommand.program(plugin, platform);
		String userName = System.getProperty("user.name", "");
		return probe ->
		{
			JsonMapper json = scope.json();
			ClaudeCommandSession found;
			try
			{
				found = ClaudeCommandSession.find(copy, platform.homeDirectory(copy), userName,
					HarnessProcesses.ancestorsOf(ProcessHandle.current()), json);
			}
			catch (PolicyRefusal e)
			{
				return WritablePathEntries.report(ClaudePolicyReader.HARNESS_NAME, List.of(),
					List.of("CAT could not find this session: " + e.messageFor(ClaudePolicyReader.HARNESS_NAME)));
			}
			return ClaudePathCheck.report(copy, found.session(), HarnessProcesses.system(), platform, probe,
				(claude, launch, projectDirectory) -> new ClaudeWriteProbe(claude, projectDirectory, testEnvironment,
					launch, writeProbe, json, scope.executableFiles(), scope.waiting(), ClaudeWriteProbe.DEFAULT_TIMEOUT));
		};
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
	 * Returns why the server must not run in a process: the process belongs to a nested session's harness session, which
	 * no request server serves. The server runs on every platform. On native Windows, the sessions that it starts run
	 * without a sandbox, as their parent's asking command does: CAT refuses a request whose asking command Claude Code's
	 * sandbox confines there, since it cannot reproduce that sandbox.
	 *
	 * @param platform    the platform that runs the server
	 * @param environment the server's environment
	 * @return the reason, or empty if the server may run
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Optional<String> refusal(Platform platform, Map<String, String> environment)
	{
		requireThat(platform, "platform").isNotNull();
		requireThat(environment, "environment").isNotNull();
		return HarnessEnvironment.requestServerRefusal(environment);
	}

	/**
	 * Returns the starter of the sessions that the server's harness session requests, which starts the runner of the
	 * requested harness: the {@code claude-runner} of this plugin, or the {@code codex-runner} of the Codex
	 * artifact that the {@code codex-artifact} launcher finds.
	 *
	 * @param scope          the borrowed process scope, which starts each runner
	 * @param artifact       this plugin's folder
	 * @param environment    the host environment, which each runner receives without the harness markers that
	 *                       {@link ClaudeRunnerCli#MARKERS} reads, so that it is not taken for a harness session's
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
		Map<String, String> runner = new HashMap<>(ClaudeRunnerCli.MARKERS.without(environment));
		runner.putAll(loginVariables);
		Map<String, String> copy = Map.copyOf(runner);
		return harness -> ClaudeRunnerCli.requestedRunner(scope, artifact, harness, copy).
			select(copy, programCheck(harness, copy));
	}

	/**
	 * Returns the check of the harness program that the runner of a requested harness starts: for Codex, the check of
	 * the {@code codex} on the runner's search path.
	 *
	 * @param harness     the requested harness
	 * @param environment the environment of the runner
	 * @return the check
	 */
	public static RequestedRunner.ProgramCheck programCheck(String harness, Map<String, String> environment)
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(environment, "environment").isNotNull();
		if (harness.equals(ClaudeRunnerCli.CODEX_ID))
			return RequestedRunner.ProgramCheck.onSearchPath("codex", environment);
		return RequestedRunner.ProgramCheck.UNCHECKED;
	}

	/**
	 * Returns the sandbox policy source of a Claude Code session. Its first reading is the session's snapshot; each
	 * later reading gives only what the snapshot also gives, and is refused once another process has taken the
	 * snapshot's Claude Code process identifier.
	 *
	 * @param reader     reads the session's settings
	 * @param sessions   returns the session
	 * @param transcript the session's transcript, in which Claude Code reports that its sandbox failed to start
	 * @param denials    the folders of Codex's CAT installation whose writes CAT's install denies in Claude Code's
	 *                   settings, and how the user adds the denials again, or empty when the session's environment
	 *                   names no usable Codex home
	 * @return the source
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static ParentPolicySource policySource(ClaudePolicyReader reader, SessionSource sessions,
		Path transcript, Optional<RequiredWriteDenials> denials)
	{
		requireThat(reader, "reader").isNotNull();
		requireThat(sessions, "sessions").isNotNull();
		requireThat(transcript, "transcript").isNotNull();
		requireThat(denials, "denials").isNotNull();
		return new SessionPolicy(reader, sessions, transcript, denials);
	}

	/**
	 * Returns the folders of Codex's CAT installation whose writes CAT's install denies in Claude Code's settings,
	 * and the fix that tells the user why CAT requires the denials and how to add them again: by installing CAT on
	 * top of the installed version, from the session through CAT's update rule or from a terminal with the
	 * installer of the session's plugin. The terminal command sets {@code CLAUDE_CONFIG_DIR} and {@code CODEX_HOME}
	 * when the session's environment sets them, so that it repairs the settings that the session reads and denies the
	 * folders that the session's Codex runners use. The command is written for the platform's shell: a POSIX shell, or
	 * PowerShell on Windows, where the plugin's installer is its {@code .ps1} launcher.
	 *
	 * @param environment the session's environment
	 * @param userHome    the user's absolute home folder
	 * @param plugin      the absolute version folder of the session's CAT plugin
	 * @param platform    the platform that runs the session
	 * @return the denials, or empty when {@code CODEX_HOME} or {@code CLAUDE_CONFIG_DIR} names no usable folder, so
	 * 	that the session can start no Codex session
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code userHome} or {@code plugin} are relative
	 */
	public static Optional<RequiredWriteDenials> codexFolderDenials(Map<String, String> environment, Path userHome,
		Path plugin, Platform platform)
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(userHome, "userHome").isAbsolute();
		requireThat(plugin, "plugin").isAbsolute();
		requireThat(platform, "platform").isNotNull();
		CodexInstallation codex;
		ClaudeInstallation claude;
		try
		{
			codex = CodexInstallation.fromEnvironment(environment, userHome);
			claude = ClaudeInstallation.fromEnvironment(environment, userHome);
		}
		catch (IllegalArgumentException _)
		{
			return Optional.empty();
		}
		Map<String, String> assignments = new LinkedHashMap<>();
		if (!environment.getOrDefault(CLAUDE_HOME_VARIABLE, "").isEmpty())
			assignments.put(CLAUDE_HOME_VARIABLE, claude.home().toString());
		if (!environment.getOrDefault(CODEX_HOME_VARIABLE, "").isEmpty())
			assignments.put(CODEX_HOME_VARIABLE, codex.home().toString());
		String command = installCommand(assignments, plugin, platform);
		List<Path> folders = List.of(codex.marketplaceRoot(), codex.versionFolders(), codex.dataDirectory());
		String fix = "CAT requires this session's sandbox to deny writes to Codex's CAT folders: " +
			folders.get(0) + ", " + folders.get(1) + " and " + folders.get(2) + ". Otherwise a command that this " +
			"session runs, including one that the model writes, could change the CAT plugin or data that Codex " +
			"uses, and CAT trusts that plugin and runs it outside this sandbox when this session asks for a Codex " +
			"session. CAT's install adds these denials to Claude Code's settings and keeps the paths that you let the " +
			"sandbox write. To add them back, install CAT on top of the installed version: ask Claude to " +
			"update CAT, which follows CAT's update rule, or run `" + command + "` in a terminal. " +
			"Then start a new session";
		return Optional.of(new RequiredWriteDenials(folders, fix));
	}

	/**
	 * Returns the terminal command that installs CAT for Claude Code on top of the installed version, with the
	 * installer of the session's plugin, written for the platform's shell.
	 *
	 * @param assignments the environment variables that the command sets, by name
	 * @param plugin      the absolute version folder of the session's CAT plugin
	 * @param platform    the platform that runs the session
	 * @return in PowerShell on Windows, {@code $env:NAME = 'value';} for each variable, then {@code &} and the
	 * 	quoted {@code .ps1} launcher; in a POSIX shell, {@code NAME=value} for each variable, then the quoted
	 * 	launcher; then {@code install --harness claude}
	 */
	private static String installCommand(Map<String, String> assignments, Path plugin, Platform platform)
	{
		boolean windows = platform.isWindows();
		Path installer = PluginInstall.installer(plugin, windows);
		List<String> words = new ArrayList<>();
		for (Map.Entry<String, String> assignment : assignments.entrySet())
		{
			if (windows)
			{
				words.add("$env:" + assignment.getKey() + " = " + ShellQuoting.powerShellString(assignment.getValue()) +
					";");
			}
			else
				words.add(assignment.getKey() + "=" + ShellQuoting.posix(assignment.getValue()));
		}
		if (windows)
			words.add("& " + ShellQuoting.powerShellString(installer.toString()));
		else
			words.add(ShellQuoting.posix(installer.toString()));
		words.add("install --harness claude");
		return String.join(" ", words);
	}

	/**
	 * The sandbox policy of a Claude Code session.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	private static final class SessionPolicy implements ParentPolicySource
	{
		private final ClaudePolicyReader reader;
		private final SessionSource sessions;
		private final Path transcript;
		private final Optional<RequiredWriteDenials> denials;
		/**
		 * The first successful reading, or {@code null} before it.
		 */
		private ClaudePolicyReading snapshot;

		/**
		 * Creates a source.
		 *
		 * @param reader     reads the session's settings
		 * @param sessions   returns the session
		 * @param transcript the session's transcript
		 * @param denials    the folders of Codex's CAT installation whose writes CAT's install denies, and how the
		 *                   user adds the denials again, or empty when the session's environment names no usable Codex
		 *                   home
		 */
		SessionPolicy(ClaudePolicyReader reader, SessionSource sessions, Path transcript,
			Optional<RequiredWriteDenials> denials)
		{
			this.reader = reader;
			this.sessions = sessions;
			this.transcript = transcript;
			this.denials = denials;
		}

		/**
		 * {@inheritDoc}
		 * <p>
		 * A refused path in Codex's CAT folders gets the fix that adds the denials that CAT's install wrote again.
		 */
		@Override
		public PolicyRefusal explain(PolicyRefusal refusal) throws IOException
		{
			requireThat(refusal, "refusal").isNotNull();
			if (denials.isEmpty())
				return refusal;
			return denials.get().explain(refusal);
		}

		@Override
		public String harnessName()
		{
			return ClaudePolicyReader.HARNESS_NAME;
		}

		@Override
		public Optional<String> versionNotice() throws PolicyRefusal
		{
			return reader.versionNotice(sessions.session());
		}

		@Override
		public List<String> laterVersionDifferences()
		{
			return reader.laterVersionDifferences();
		}

		@Override
		public String sandboxAbsence()
		{
			if (reader.platform().isWindows())
				return ClaudeSessionSandbox.trialRefusal();
			return "Prompt optimization needs a sandbox, and this Claude Code session runs its commands without one. " +
				"Trials run in the same type of sandbox as the session that starts them, so that a trial cannot read " +
				"the held-out test cases or change files outside its workspace. Set sandbox.enabled to true in your " +
				"Claude Code settings, then start a new session.";
		}

		/**
		 * {@inheritDoc}
		 * <p>
		 * Claude Code reports that its sandbox failed to start as the result of the session's first Bash call, and runs
		 * the rest of the session without it, so the server reads the report from the session's transcript.
		 */
		@Override
		public Optional<String> sandboxFailure() throws IOException
		{
			if (!Files.isRegularFile(transcript))
				return Optional.empty();
			SandboxStartReport report = new SandboxStartReport(JsonMapper.builder().build());
			try (BufferedReader lines = Files.newBufferedReader(transcript, StandardCharsets.UTF_8))
			{
				while (true)
				{
					String line = lines.readLine();
					if (line == null)
						return Optional.empty();
					Optional<String> found = report.accept(line);
					if (found.isPresent())
					{
						return Optional.of("Prompt optimization needs a sandbox, and Claude Code reported in this " +
							"session that its sandbox failed to start: \"" + found.get() + "\" Claude Code runs the rest " +
							"of that session's commands without a sandbox, so trials would run without one. Fix the cause " +
							"that the report names, then start a new session.");
					}
				}
			}
		}

		@Override
		public String permissionEntries(List<Path> writes, Set<String> hosts)
		{
			requireThat(writes, "writes").isNotNull();
			requireThat(hosts, "hosts").isNotNull();
			if (writes.isEmpty() && hosts.isEmpty())
				throw new IllegalArgumentException("writes and hosts may not both be empty");
			List<String> additions = new ArrayList<>();
			if (!writes.isEmpty())
			{
				List<String> quoted = new ArrayList<>();
				for (Path write : writes)
					quoted.add("\"" + write + "\"");
				additions.add(String.join(", ", quoted) + " to sandbox.filesystem.allowWrite");
			}
			if (!hosts.isEmpty())
			{
				List<String> quoted = new ArrayList<>();
				for (String host : new TreeSet<>(hosts))
					quoted.add("\"" + host + "\"");
				additions.add(String.join(", ", quoted) + " to sandbox.network.allowedDomains");
			}
			String entries = "add " + String.join(" and ", additions) + " in your Claude Code settings";
			List<String> limited = portLimitedEntries(hosts);
			if (limited.isEmpty())
				return entries;
			// Without this, the user sees the entry that they wrote and the host that it names listed as missing
			return entries + " (your " + String.join(", ", limited) + " does not allow it: it limits the host to " +
				"one port, and the requested session's commands reach a host on every port)";
		}

		/**
		 * Returns the allowed domains of the session's settings that limit a host to one port and name one of
		 * {@code hosts}.
		 *
		 * @param hosts the hosts that the session's sandbox lacks
		 * @return the entries as the settings spell them, each quoted, in alphabetical order; empty before the first
		 *   reading
		 */
		private List<String> portLimitedEntries(Set<String> hosts)
		{
			Set<String> domains = Set.of();
			synchronized (this)
			{
				if (snapshot != null)
					domains = snapshot.portLimitedDomains();
			}
			List<String> entries = new ArrayList<>();
			for (String entry : new TreeSet<>(domains))
			{
				HostAccess named = HostAccess.listed(Set.of(entry.substring(0, entry.lastIndexOf(':'))));
				for (String host : hosts)
				{
					if (named.allows(host))
					{
						entries.add("\"" + entry + "\"");
						break;
					}
				}
			}
			return entries;
		}

		/**
		 * {@inheritDoc}
		 * <p>
		 * Every thread of a Claude Code session runs its commands in the session's sandbox, so the policy is the
		 * session's whichever thread asks.
		 */
		@Override
		public ParentPolicy read(Optional<String> askingThread) throws IOException, PolicyRefusal
		{
			ParentPolicy bound = ParentPolicy.UNSANDBOXED;
			for (ParentPolicy policy : readings(askingThread))
				bound = bound.intersect(policy);
			return bound;
		}

		@Override
		public List<ParentPolicy> readings(Optional<String> askingThread) throws IOException, PolicyRefusal
		{
			requireThat(askingThread, "askingThread").isNotNull();
			synchronized (this)
			{
				ClaudeSession session = sessions.session();
				if (snapshot == null)
				{
					snapshot = reader.read(session);
					return List.of(snapshot.policy());
				}
				return List.of(snapshot.policy(), reader.currentPolicy(session, snapshot));
			}
		}

		/**
		 * {@inheritDoc}
		 * <p>
		 * The reading is the policy that the current settings give Claude Code's sandbox once it runs, whatever
		 * {@code sandbox.enabled} says, since a self-relaunch can hold the sandbox on while the settings turn it off.
		 */
		@Override
		public List<ParentPolicy> confinedReadings(Optional<String> askingThread) throws IOException, PolicyRefusal
		{
			requireThat(askingThread, "askingThread").isNotNull();
			synchronized (this)
			{
				ClaudeSession session = sessions.session();
				if (snapshot == null)
					snapshot = reader.read(session);
				return List.of(reader.confinedPolicy(session, snapshot));
			}
		}

		/**
		 * {@inheritDoc}
		 * <p>
		 * On native Windows Claude Code may run a sandbox of its own, which CAT cannot reproduce, so a session there
		 * whose commands that sandbox confines gets no child.
		 */
		@Override
		public Map<String, String> sandboxSelection(Optional<String> askingThread) throws PolicyRefusal
		{
			requireThat(askingThread, "askingThread").isNotNull();
			if (reader.platform().isWindows())
			{
				throw new PolicyRefusal("Claude Code's sandbox confines the command that asked for the session, and CAT " +
					"cannot reproduce Claude Code's native Windows sandbox", "Run Claude Code in WSL2, whose sandbox " +
					"CAT reproduces, or run the command that asks for the session without a sandbox");
			}
			return Map.of();
		}
	}
}
