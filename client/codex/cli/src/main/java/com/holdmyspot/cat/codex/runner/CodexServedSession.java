package com.holdmyspot.cat.codex.runner;

import com.holdmyspot.cat.claude.layout.ClaudeInstallation;
import com.holdmyspot.cat.codex.installer.CodexIntegration;
import com.holdmyspot.cat.codex.installer.CodexParentProcess;
import com.holdmyspot.cat.codex.installer.CodexReleaseFacts;
import com.holdmyspot.cat.codex.installer.DenialRepair;
import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.codex.policy.CodexCommandSession;
import com.holdmyspot.cat.codex.policy.CodexPolicyReader;
import com.holdmyspot.cat.codex.policy.CodexRollout;
import com.holdmyspot.cat.codex.policy.CodexSession;
import com.holdmyspot.cat.codex.policy.CodexSystemFiles;
import com.holdmyspot.cat.common.optimizer.cli.HarnessVersion;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ShellQuoting;
import com.holdmyspot.cat.common.facts.VersionDifferences;
import com.holdmyspot.cat.common.installer.engine.PluginInstall;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import com.holdmyspot.cat.common.runner.LauncherSpelling;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.launcher.ParentPolicySource;
import com.holdmyspot.cat.common.runner.launcher.ProcessIdentity;
import com.holdmyspot.cat.common.runner.policy.HarnessProcesses;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import com.holdmyspot.cat.common.runner.policy.RequiredWriteDenials;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Identifies the Codex session that runs the Codex plugin's request server, which Codex runs outside the session's
 * sandbox, and says why a request server that the session runs inside its sandbox is refused.
 * <p>
 * <b>Thread Safety:</b> This class is stateless and thread-safe.
 */
public final class CodexServedSession
{
	/**
	 * The name of the harness, as its users know it.
	 */
	private static final String HARNESS_NAME = "Codex";
	/**
	 * Writes the request server's path as the JSON string that Codex's rules hold.
	 */
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Prevents instantiation.
	 */
	private CodexServedSession()
	{
	}

	/**
	 * Returns the finder of the Codex session that runs this process.
	 *
	 * @param environment     the process's environment
	 * @param plugin          the absolute version folder of the process's CAT plugin, whose installer a refusal names
	 * @param versionLauncher runs {@code --version} of the session's Codex program
	 * @return the finder
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static RequestServer.SessionFinder sessions(Map<String, String> environment, Path plugin,
		HarnessVersion.Launcher versionLauncher)
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(plugin, "plugin").isNotNull();
		requireThat(versionLauncher, "versionLauncher").isNotNull();
		return () -> sessions(environment, plugin, accountHome(), HarnessProcesses.system(),
			HarnessProcesses.ancestorsOf(ProcessHandle.current()),
			new CodexPolicyReader(systemFiles(environment), versionLauncher)).find();
	}

	/**
	 * Returns the finder of the Codex session that runs a command, as {@link CodexCommandSession} finds it, whose
	 * policy a {@link CodexPolicyReader} reads.
	 *
	 * @param environment the command's environment
	 * @param plugin      the absolute version folder of the command's CAT plugin, whose installer a refusal names
	 * @param accountHome the user's home folder in the account database
	 * @param processes   tells, at each reading of the policy, whether the session's Codex process still runs
	 * @param ancestors   the processes that run the command, from its parent up
	 * @param reader      reads the session's policy
	 * @return the finder
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static RequestServer.SessionFinder sessions(Map<String, String> environment, Path plugin,
		Path accountHome, HarnessProcesses processes, List<ProcessDescription> ancestors, CodexPolicyReader reader)
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(plugin, "plugin").isNotNull();
		requireThat(accountHome, "accountHome").isNotNull();
		requireThat(processes, "processes").isNotNull();
		requireThat(ancestors, "ancestors").isNotNull();
		requireThat(reader, "reader").isNotNull();
		Map<String, String> copy = Map.copyOf(environment);
		List<ProcessDescription> chain = List.copyOf(ancestors);
		return () ->
		{
			CodexCommandSession found = CodexCommandSession.find(copy, accountHome, chain);
			Optional<ProcessDescription> codex = CodexParentProcess.nearest(chain);
			if (codex.isEmpty())
			{
				throw new PolicyRefusal("CAT cannot find the Codex process that runs this session among the " +
					"processes that run the request server", "Start the request server from a command of the Codex " +
					"session that it serves");
			}
			ProcessIdentity harness = RequestServer.harnessIdentity(codex.get().processId(), chain);
			Path codexHome = CodexInstallation.resolveHome(copy, accountHome, accountHome);
			return new RequestServer.Session(policySource(reader, processes, harness, found.session(), plugin,
				Platform.current()),
				found.rollout(), found.project(), found.askingThread(), harness, codexHome);
		};
	}

	/**
	 * Returns the sandbox policy source of a Codex session that runs a command. Each reading takes the command line
	 * of the session's Codex process, as {@link CodexPolicyReader#readForCommand(CodexSession, Optional)} reads it, so
	 * that a thread on Codex's shared background server has the latest turn policy that its rollout records, and is
	 * refused once that process has ended, even when another process has taken its identifier. A refusal of a path in
	 * Claude Code's CAT folders, which the session's sandbox must not let its commands write, says so, why, and how
	 * the user adds the denials. On Windows, a sandbox selection is checked against the read denials of every policy
	 * that the source has returned.
	 *
	 * @param reader    reads the session's policy
	 * @param processes tells whether the session's Codex process still runs
	 * @param codex     the session's Codex process
	 * @param session   the session
	 * @param plugin    the absolute version folder of the session's CAT plugin, whose installer a refusal names
	 * @param platform  the platform that the session runs on, which decides whether a sandbox selection is checked
	 *                  against the session's read denials
	 * @return the source
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static ParentPolicySource policySource(CodexPolicyReader reader, HarnessProcesses processes,
		ProcessIdentity codex, CodexSession session, Path plugin, Platform platform)
	{
		requireThat(reader, "reader").isNotNull();
		requireThat(processes, "processes").isNotNull();
		requireThat(codex, "codex").isNotNull();
		requireThat(session, "session").isNotNull();
		requireThat(plugin, "plugin").isNotNull();
		requireThat(platform, "platform").isNotNull();
		return new ParentPolicySource()
		{
			/**
			 * Each distinct policy that {@link #read} has returned. The snapshots of a
			 * {@code ChildBound} are among them, and they still bound a request after the session's policy has changed, so
			 * a sandbox selection is checked against all of them.
			 */
			private final Set<ParentPolicy> returnedPolicies = ConcurrentHashMap.newKeySet();

			@Override
			public String harnessName()
			{
				return HARNESS_NAME;
			}

			@Override
			public String permissionEntries(List<Path> writes, Set<String> hosts)
			{
				return CodexRequestServerCli.permissionEntries(writes, hosts);
			}

			@Override
			public ParentPolicy read(Optional<String> askingThread) throws IOException, PolicyRefusal
			{
				requireThat(askingThread, "askingThread").isNotNull();
				ParentPolicy policy = reader.readForCommand(running(), askingThread);
				returnedPolicies.add(policy);
				return policy;
			}

			@Override
			public Optional<String> versionNotice() throws PolicyRefusal
			{
				return reader.versionNotice(running(), Optional.empty());
			}

			@Override
			public List<String> laterVersionDifferences()
			{
				return reader.laterVersionDifferences();
			}

			@Override
			public Map<String, String> sandboxSelection(Optional<String> askingThread)
				throws IOException, PolicyRefusal
			{
				requireThat(askingThread, "askingThread").isNotNull();
				return reader.readSandboxSelection(running(), askingThread, platform, List.copyOf(returnedPolicies));
			}

			@Override
			public PolicyRefusal explain(PolicyRefusal refusal) throws IOException
			{
				requireThat(refusal, "refusal").isNotNull();
				Optional<RequiredWriteDenials> denials = claudeFolderDenials(reader, current(), plugin);
				if (denials.isEmpty())
					return refusal;
				return denials.get().explain(refusal);
			}

			/**
			 * Returns the session as its Codex process runs it now, or as it was found once that process has ended.
			 *
			 * @return the session
			 */
			private CodexSession current()
			{
				try
				{
					return running();
				}
				catch (PolicyRefusal _)
				{
					return session;
				}
			}

			@Override
			public String sandboxAbsence()
			{
				return "Prompt optimization needs a sandbox, and this Codex session runs its commands without one. " +
					"Trials run in the same type of sandbox as the session that starts them, so that a trial cannot " +
					"read the held-out test cases or change files outside its workspace. Start a new Codex session " +
					"with a sandbox mode other than danger-full-access, such as --sandbox workspace-write, or with a " +
					"permission profile, and without --dangerously-bypass-approvals-and-sandbox.";
			}

			/**
			 * Returns the session as its Codex process runs it now.
			 *
			 * @return the session
			 * @throws PolicyRefusal if the session's Codex process has ended
			 */
			private CodexSession running() throws PolicyRefusal
			{
				Optional<ProcessDescription> running = processes.find(codex.pid()).
					filter(process -> process.start().equals(Optional.of(codex.start())));
				if (running.isEmpty())
				{
					throw new PolicyRefusal("the Codex process " + codex.pid() + " that runs the session has ended",
						"Start a new Codex session");
				}
				return new CodexSession(List.of(running.get()), session.environment(), session.accountHome(),
					session.cwd(), session.transcript(), session.sessionId());
			}
		};
	}

	/**
	 * Returns the folders of Claude Code's CAT installation that a Codex session's sandbox must not let its commands
	 * write, with how the user adds the denials: install adds them as read entries to the permission profile that the
	 * user's {@code config.toml} selects, so where that file alone selects the session's sandbox the fix is an install
	 * on top of the installed version, from the agent or from a terminal, as {@link CodexIntegration#denialRepair} tells
	 * which applies. Anywhere else the fix is the profile change that adds the entries. The terminal command sets
	 * {@code CODEX_HOME} and {@code CLAUDE_CONFIG_DIR} when the session's environment sets them.
	 *
	 * @param reader  reads the session's configuration
	 * @param session the session
	 * @param plugin  the absolute version folder of the session's CAT plugin
	 * @return the folders and the fix, or empty when the session's environment names no usable home
	 */
	private static Optional<RequiredWriteDenials> claudeFolderDenials(CodexPolicyReader reader, CodexSession session,
		Path plugin)
	{
		Map<String, String> environment = session.environment();
		Platform platform = Platform.current();
		ClaudeInstallation claude;
		Path codexHome;
		try
		{
			claude = ClaudeInstallation.fromEnvironment(environment, platform.homeDirectory(environment));
			codexHome = CodexInstallation.resolveHome(environment, session.accountHome(), session.cwd());
		}
		catch (IOException | IllegalArgumentException _)
		{
			return Optional.empty();
		}
		List<Path> folders = List.of(claude.marketplaceRoot(), claude.versionFolders(), claude.dataDirectory());
		DenialRepair repair = DenialRepair.PROFILE_CHANGE;
		try
		{
			if (reader.userConfigurationSelectsSandbox(session))
				repair = CodexIntegration.denialRepair(codexHome, folders);
		}
		catch (IOException | PolicyRefusal | IllegalArgumentException _)
		{
			// Without a reading of the configuration, only the profile change is sure to add the denials
		}
		Path file = new CodexInstallation(codexHome).configuration();
		String command = installCommand(environment, codexHome, claude.home(), plugin, platform);
		String fix = "CAT requires this session's sandbox to deny writes to Claude Code's CAT folders: " +
			folders.get(0) + ", " + folders.get(1) + " and " + folders.get(2) + ". Otherwise a command that this " +
			"session runs, including one that the model writes, could change the CAT plugin or data that Claude Code " +
			"uses, and CAT trusts that plugin and runs it outside this sandbox when this session asks for a Claude " +
			"Code session. " + switch (repair)
		{
			case INSTALL -> "CAT's install adds these denials as read entries to the permission profile that " + file +
				" selects, and keeps the paths that you let the sandbox write. To add them back, install CAT on top " +
				"of the installed version: ask Codex to update CAT, which follows CAT's update rule, or run `" +
				command + "` in a terminal. Then start a new session";
			case INSTALL_WITH_PROFILE -> file + " selects a permission profile that is built into Codex, which CAT " +
				"cannot change. CAT's install adds these denials as read entries to a permission profile of CAT's that " +
				"extends it, once you allow install to create that profile, and keeps the paths that you let the " +
				"sandbox write. To add them, install CAT on top of the installed version: ask Codex to update CAT and " +
				"allow the change that it asks about, or run `" + command + "` in a terminal and answer yes when it " +
				"asks. Then start a new session";
			case TERMINAL_INSTALL_WITH_PROFILE -> file + " selects no permission profile, and the writable roots " +
				"that sandbox_mode uses cannot deny a path inside them. CAT's install adds these denials as read " +
				"entries to a permission profile of CAT's that it selects in place of sandbox_mode, once you allow " +
				"install to create that profile, and keeps the paths that you let the sandbox write. To add them, run `" +
				command + "` in a terminal and answer yes when it asks to create the profile. Then start a new session";
			case PROFILE_CHANGE -> "CAT's install does not add these denials to the sandbox settings that this " +
				"session uses. Add " + readEntry(folders.get(0)) + ", " + readEntry(folders.get(1)) + " and " +
				readEntry(folders.get(2)) + " to the filesystem table of the permission profile that this session " +
				"uses, selecting a permission profile with default_permissions if it uses none, or stop letting this " +
				"session's sandbox write those folders. Then start a new session";
		};
		return Optional.of(new RequiredWriteDenials(folders, fix));
	}

	/**
	 * Returns a permission profile's entry that lets sandboxed commands read a folder but not write it.
	 *
	 * @param folder the folder
	 * @return {@code `"<folder>" = "read"`}, in backquotes
	 */
	private static String readEntry(Path folder)
	{
		return "`\"" + TomlStrings.escape(folder.toString()) + "\" = \"read\"`";
	}

	/**
	 * Returns the terminal command that installs CAT for Codex on top of the installed version, with the installer of
	 * the session's plugin, in the form of the platform's shell.
	 *
	 * @param environment the session's environment
	 * @param codexHome   Codex's home
	 * @param claudeHome  Claude Code's home
	 * @param plugin      the absolute version folder of the session's CAT plugin
	 * @param platform    the platform
	 * @return the command
	 */
	private static String installCommand(Map<String, String> environment, Path codexHome, Path claudeHome,
		Path plugin, Platform platform)
	{
		Map<String, String> assignments = new LinkedHashMap<>();
		if (!environment.getOrDefault("CODEX_HOME", "").isEmpty())
			assignments.put("CODEX_HOME", codexHome.toString());
		if (!environment.getOrDefault("CLAUDE_CONFIG_DIR", "").isEmpty())
			assignments.put("CLAUDE_CONFIG_DIR", claudeHome.toString());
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
		words.add("install --harness codex");
		return String.join(" ", words);
	}

	/**
	 * Returns why a request server that this process's Codex session runs inside its sandbox is refused.
	 *
	 * @param server      the absolute path of the request server
	 * @param environment the process's environment
	 * @return the reason
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static String sandboxed(Path server, Map<String, String> environment)
	{
		return sandboxed(server, environment, accountHome(), systemFiles(environment).slashTmp());
	}

	/**
	 * Returns why a request server that a Codex session runs inside its sandbox is refused. When the session is a nested
	 * session, the reason says that Codex keeps a command that a rule allows inside its sandbox while the session's
	 * permissions deny a read, which a nested session's harness session always does, that no request server serves such a
	 * session, and that the session requests sessions through the launchers that its nested session's runner serves.
	 * Otherwise, when the latest turn of the thread that runs it denies any read, the reason says that Codex keeps a
	 * command that a rule allows inside its sandbox while the session's permissions deny a read, names the profile and
	 * each denied path and pattern, and says to remove them and start a new Codex session. Otherwise, it names each cause
	 * that it finds: no rule in Codex's rules folder names the server, or the thread's latest command that names the
	 * server's file name names it by another path. When it finds neither, it lists the causes that keep the server
	 * sandboxed. Each of these reasons names the path to run.
	 *
	 * @param server      the absolute path of the request server
	 * @param environment the command's environment
	 * @param accountHome the user's home folder in the account database
	 * @param slashTmp    the folder that Codex's {@code slash_tmp} special path names, or {@code null} if the machine
	 *                    has none
	 * @return the reason
	 * @throws NullPointerException if {@code server}, {@code environment} or {@code accountHome} are null
	 */
	public static String sandboxed(Path server, Map<String, String> environment, Path accountHome, Path slashTmp)
	{
		requireThat(server, "server").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(accountHome, "accountHome").isNotNull();
		// A nested session's harness session has no use for a request server, since it requests sessions from its own
		// runner
		if (HarnessEnvironment.NESTED_SESSION_VALUE.equals(environment.get(HarnessEnvironment.NESTED_SESSION_VARIABLE)))
			return inNestedSession();
		List<String> denied = List.of();
		Optional<String> profile = Optional.empty();
		Optional<String> command = Optional.empty();
		try
		{
			CodexCommandSession found = CodexCommandSession.find(environment, accountHome, List.of());
			command = CodexRollout.latestCommandContaining(found.rollout(), server.getFileName().toString());
			// The message only names what the session's permissions deny, so no release is needed to read them
			denied = CodexRollout.latestDeniedReads(found.rollout(), environment, slashTmp,
				new VersionDifferences(CodexReleaseFacts.select(null)));
			profile = CodexRollout.latestProfile(found.rollout());
		}
		catch (IOException | PolicyRefusal _)
		{
			// The thread's rollout cannot be read, so its permissions and commands name no cause
		}
		if (!denied.isEmpty())
		{
			String named = profile.map(name -> "the permissions profile " + name).
				orElse("the session's permissions profile");
			return "CAT cannot start the request server: Codex runs a command that a rule allows outside its sandbox " +
				"only when the session's filesystem permissions deny no reads (openai/codex#38318), so it ran the " +
				"request server inside this session's sandbox, because " + named + " denies reading " +
				denied.stream().map(path -> "\"" + path + "\"").collect(Collectors.joining(", ")) + ". Remove " +
				"those entries from the profile and start a new Codex session.";
		}
		String start = "CAT cannot start the request server: this Codex session runs it inside its sandbox, where " +
			"no session that a harness sandboxes can start. ";
		List<String> causes = new ArrayList<>();
		missingRule(server, environment, accountHome).ifPresent(causes::add);
		command.flatMap(text -> LauncherSpelling.otherSpelling(text, server)).ifPresent(word -> causes.add(
			"The command ran the request server as " + word + ", but the rule that CAT's install adds matches only " +
			"the command name " + server + ", spelled exactly so. Use that absolute path as the command name in a " +
			"standalone shell command, with any arguments the operation requires."));
		if (!causes.isEmpty())
			return start + String.join(" ", causes);
		return start + "Codex runs the request server outside its sandbox through the rule that CAT's install adds for " +
			server + ". Use that absolute path as the command name in a standalone shell command, with any arguments " +
			"the operation requires. A session that started before that install has no such rule. Start a new Codex " +
			"session if needed.";
	}

	/**
	 * Returns why a request server that a nested session runs inside its sandbox is refused.
	 *
	 * @return the reason
	 */
	private static String inNestedSession()
	{
		return "CAT cannot start the request server: this command runs in a nested session, and no request " +
			"server serves such a session. Codex runs a command that a rule allows outside its sandbox only when the " +
			"session's filesystem permissions deny no reads (openai/codex#38318), and a nested session always denies " +
			"reads, such as those of its own Codex session records, so it ran the request server inside the " +
			"session's sandbox. A nested session requests sessions by running a runner launcher or request-session, " +
			"which send the request to the nested session's own runner when the nested session's caller allows " +
			"requested sessions with --session-requests <count>.";
	}

	/**
	 * Returns the cause of a sandboxed request server when no rule in Codex's rules folder names it.
	 *
	 * @param server      the absolute path of the request server
	 * @param environment the command's environment
	 * @param accountHome the user's home folder in the account database
	 * @return the cause and its fix, or empty if a rule names the server or Codex's rules cannot be read
	 */
	private static Optional<String> missingRule(Path server, Map<String, String> environment, Path accountHome)
	{
		Path rules;
		String quoted;
		try
		{
			rules = CodexInstallation.resolveHome(environment, accountHome, Path.of("").toAbsolutePath()).
				resolve("rules");
			quoted = JSON.writeValueAsString(server.toString());
			if (Files.isDirectory(rules))
			{
				try (Stream<Path> files = Files.list(rules))
				{
					for (Path file : files.filter(file -> file.getFileName().toString().endsWith(".rules")).toList())
					{
						if (Files.readString(file).contains(quoted))
							return Optional.empty();
					}
				}
			}
		}
		catch (IOException | UncheckedIOException | JacksonException _)
		{
			return Optional.empty();
		}
		return Optional.of("No rule in " + rules + " names " + server + ", so Codex has no rule that runs it " +
			"outside its sandbox. Run CAT's install again, then start a new Codex session, which reads the new rule, " +
			"and run " + server + " there.");
	}

	/**
	 * Returns the user's home folder in the account database.
	 *
	 * @return the folder
	 */
	private static Path accountHome()
	{
		return Path.of(System.getProperty("user.home"));
	}

	/**
	 * Returns the machine-wide files that Codex reads on this machine.
	 *
	 * @param environment the environment of the process that reads the files
	 * @return the files
	 */
	private static CodexSystemFiles systemFiles(Map<String, String> environment)
	{
		return CodexSystemFiles.ofThisMachine(System.getProperty("user.name", ""), environment);
	}
}
