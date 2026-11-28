package com.holdmyspot.cat.codex.optimizer;

import com.holdmyspot.cat.common.InstalledCopies;
import com.holdmyspot.cat.common.optimizer.cli.Command;
import com.holdmyspot.cat.codex.runner.CodexServedSession;
import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.common.JvmScope;

import static com.holdmyspot.cat.codex.CodexPluginInfo.HARNESS_ID;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.optimizer.cli.HarnessVersion;
import com.holdmyspot.cat.common.optimizer.adapter.DeferredInterruptSignal;
import com.holdmyspot.cat.common.optimizer.adapter.Bridge;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.cli.MainOptimizerCommandScope;
import com.holdmyspot.cat.common.optimizer.port.HostInterruptSignal;
import com.holdmyspot.cat.common.optimizer.port.ProfileInventory;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.MainHarnessRunnerScope;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.codex.secrets.CodexOptimizerCommandScopeAccess;
import com.holdmyspot.cat.codex.CodexSessionHarness;
import com.holdmyspot.cat.codex.runner.CodexConnectionConfiguration;
import com.holdmyspot.cat.codex.runner.CodexHookConfinement;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexRunnerCli;
import com.holdmyspot.cat.codex.runner.CodexStartupHookComparison;
import com.holdmyspot.cat.codex.secrets.CodexOptimizerCommandScopeSecrets;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.runner.PluginDirectory;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The production scope of one {@code prompt-optimizer} command in Codex. This class alone reads the process
 * environment and the home directory, and supplies the Codex sessions, the host interrupt signal and the Codex
 * profile inventory.
 */
public final class CodexOptimizerCommandScope extends MainOptimizerCommandScope
{
	static
	{
		CodexOptimizerCommandScopeSecrets.setCodexOptimizerCommandScopeAccess(new CodexOptimizerCommandScopeAccess()
		{
			@Override
			public CodexOptimizerCommandScope newCodexOptimizerCommandScope(Map<String, String> environment, Path home,
				Path directory, Path artifact, Waiting waiting) throws IOException
			{
				return new CodexOptimizerCommandScope(environment, home, directory, artifact, waiting,
					AuthenticationOptions.DEFAULT);
			}

			@Override
			public HostInterruptSignal interrupts(Map<String, String> environment, Path configurationDirectory, Clock clock)
			{
				return CodexOptimizerCommandScope.interrupts(environment, configurationDirectory, clock);
			}
		});
	}

	static final String HOME_VARIABLE = "HOME";
	private static final String EXECUTABLE = "codex";
	private static final String SESSION_ID = "CODEX_THREAD_ID";
	private static final List<Path> LOADER_CONFIGURATION = List.of(CodexInstallation.defaultConfiguration());
	private final Map<String, String> environment;
	private final Path artifact;
	private final Path configurationDirectory;
	private final HostInterruptSignal interrupts;
	private final ProfileInventory profiles;
	private final Path home;
	private SessionPort sessions;
	private final CodexOptimizerBoundary boundary;

	/**
	 * Creates the scope of the running process: its environment, its home directory, its working directory and the
	 * Codex artifact that holds its runtime.
	 *
	 * @param waiting how the process waits between the attempts of a retried operation; the launcher supplies
	 *   {@code Pause::sleeping}
	 * @param authentication the command's choice of the source home and gateway login class
	 * @throws IOException if the environment does not set the platform's home variable
	 */
	CodexOptimizerCommandScope(Waiting waiting, AuthenticationOptions authentication) throws IOException
	{
		this(Platform.current().environment(System.getenv()), home(Platform.current().environment(System.getenv())),
			Path.of("").toAbsolutePath(),
			PluginDirectory.of(CodexOptimizerCommandScope.class), waiting, authentication);
	}

	/**
	 * Creates a scope.
	 *
	 * @param environment the process environment
	 * @param home        the user's home directory
	 * @param directory   the working directory
	 * @param artifact    the complete Codex artifact that nested sessions install
	 * @param waiting     how the process waits between the attempts of a retried operation
	 * @param authentication the command's choice of the source home and gateway login class
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if Codex's home cannot be located as Codex locates it
	 */
	CodexOptimizerCommandScope(Map<String, String> environment, Path home, Path directory, Path artifact, Waiting waiting,
		AuthenticationOptions authentication) throws IOException
	{
		requireThat(environment, "environment").isNotNull();
		requireThat(home, "home").isNotNull();
		requireThat(artifact, "artifact").isNotNull();
		Path configurationDirectory = CodexInstallation.resolveHome(environment, home, directory.toAbsolutePath());
		super(Harness.CODEX, _ -> Optional.empty(), CodexSessionHarness.HARNESS, CodexRunnerCli.MARKERS,
			environment, configurationDirectory, directory, LOADER_CONFIGURATION, waiting, authentication);
		this.environment = Map.copyOf(environment);
		this.artifact = artifact;
		this.configurationDirectory = configurationDirectory;
		this.home = home;
		this.boundary = new CodexOptimizerBoundary(artifact, directory,
			CodexServedSession.sessions(environment),
			() -> CodexServedSession.sandboxed(
				artifact.resolve("bin/prompt-optimizer"), environment).replace("request server", "prompt optimizer"),
			environment);
		this.interrupts = interrupts(environment, configurationDirectory, clock());
		this.profiles = new CodexProfileInventory(artifact, EXECUTABLE, HarnessVersion.process(executableFiles()));
	}

	/**
	 * Returns the user's home directory from the process environment.
	 *
	 * @param environment the process environment
	 * @return the home directory
	 * @throws IOException if the environment does not set the platform's home variable
	 */
	private static Path home(Map<String, String> environment) throws IOException
	{
		return Platform.current().homeDirectory(environment);
	}

	@Override
	protected void validateLauncher(Command command) throws IOException
	{
		boundary.validate(command);
	}

	@Override
	protected Optional<String> backgroundRefusal()
	{
		return boundary.backgroundRefusal();
	}

	@Override
	protected Optional<HookPairResolver> nativeHookComparison(Harness evaluator, Path project, String prompt)
	{
		Platform platform = Platform.current();
		if (evaluator != Harness.CODEX || (platform.isLinux() && CodexRunner.bubblewrap(environment).isEmpty()))
			return Optional.empty();
		return Optional.of((production, trial, trialHome, inputs) ->
		{
			try (MainHarnessRunnerScope runner = new MainHarnessRunnerScope(environment, waiting()))
			{
				CodexOptimizerBoundary.HookOwner owner = boundary.hookOwner();
				// Linux keeps bubblewrap, which puts scratch copies over the files that Codex writes in the owner's
				// home; elsewhere the hooks' own Codex sandbox confines the check
				Optional<CodexHookConfinement> confinement = Optional.empty();
				if (!platform.isLinux())
				{
					confinement = Optional.of(new CodexHookConfinement.CodexSandbox(CodexHookProcess.ownerSandbox(
						platform, environment, owner.policy(), owner.sandboxSelection(), owner.harness())));
				}
				CodexStartupHookComparison.Context context = new CodexStartupHookComparison.Context(project,
					configurationDirectory, EXECUTABLE, environment, owner.policy(), runner, confinement);
				return CodexStartupHookComparison.resolve(context, inputs, production, trial, trialHome, prompt);
			}
			catch (PolicyRefusal e)
			{
				throw new IOException(e.messageFor("Codex"), e);
			}
		});
	}

	@Override
	public Optional<List<ParentPolicy>> unsandboxedCheckProgramPolicies() throws IOException, PolicyRefusal
	{
		if (boundary.hasValidatedSession())
			return Optional.of(boundary.checkProgramPolicies());
		// The command runs in the session's sandbox, where neither the Codex process that holds the policy nor the
		// network setup that a check program's sandbox needs is available
		return Optional.empty();
	}

	@Override
	protected Process startHookProcess(ProcessBuilder builder, Path scratch, Optional<Path> trialHome)
		throws IOException
	{
		try
		{
			CodexOptimizerBoundary.HookOwner owner = boundary.hookOwner();
			CodexHookProcess.Sandbox sandbox = CodexHookProcess.ownerSandbox(Platform.current(), environment,
				owner.policy(), owner.sandboxSelection(), owner.harness());
			CodexHookProcess.prepare(builder, scratch, trialHome, sandbox, owner.policy(), json());
			return executableFiles().run(builder);
		}
		catch (PolicyRefusal e)
		{
			throw new IOException(e.messageFor("Codex"), e);
		}
	}

	@Override
	protected void backgroundEnded(String campaign) throws IOException, InterruptedException
	{
		CodexExitNotice.send(boundary.session(), environment, campaign);
	}

	@Override
	public SessionPort sessions() throws IOException
	{
		ensureOpen();
		if (sessions == null)
		{
			sessions = sessions(this, environment, home, hostProject(), resultsFolder(), artifact, configurationDirectory,
				this::heldOutDirectories, clock(), fileReplacer());
		}
		return sessions;
	}

	@Override
	protected SessionPort evaluatorSessions(RunnerSessions.Settings settings, Bridge bridge)
	{
		return new CodexSessions(settings, bridge);
	}

	@Override
	protected Path peerEvaluatorArtifact(Harness evaluator) throws IOException
	{
		return CodexRunnerCli.requestedRunner(this, artifact, evaluator.commandName(), environment).artifact();
	}

	@Override
	public HostInterruptSignal interrupts()
	{
		ensureOpen();
		return interrupts;
	}

	@Override
	public ProfileInventory profiles()
	{
		ensureOpen();
		return profiles;
	}

	@Override
	public Path home()
	{
		ensureOpen();
		return home;
	}

	@Override
	protected Path dataDirectory()
	{
		ensureOpen();
		return new CodexInstallation(configurationDirectory.toAbsolutePath()).dataDirectory();
	}

	@Override
	protected Path plugin()
	{
		ensureOpen();
		return artifact;
	}

	@Override
	protected InstalledCopies installedCopies()
	{
		ensureOpen();
		return CodexInstalledCopies.in(configurationDirectory);
	}

	@Override
	protected Optional<String> userLoaderSettings() throws IOException
	{
		ensureOpen();
		return CodexConnectionConfiguration.instructionSettings(
			new CodexInstallation(configurationDirectory.toAbsolutePath()).configuration());
	}

	/**
	 * Creates the port that runs nested sessions through the Codex runner.
	 *
	 * @param jvm the borrowed process scope
	 * @param environment            the process environment
	 * @param home                   the user's home directory
	 * @param hostProject            the project of the host session, which holds the results folder
	 * @param resultsFolder                the directory that holds the nested sessions of the host session's campaigns
	 * @param artifact               the complete Codex artifact that nested sessions install
	 * @param configurationDirectory the host's Codex configuration directory
	 * @param heldOut                lists the campaigns' held-out directories
	 * @param clock                  the clock
	 * @param replacer               replaces the files of the sessions' folders
	 * @return the port
	 */
	private SessionPort sessions(JvmScope jvm, Map<String, String> environment, Path home, Path hostProject,
		Path resultsFolder,
		Path artifact, Path configurationDirectory, RunnerSessions.HeldOutPaths heldOut, Clock clock,
		FileReplacer replacer)
	{
		RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, artifact, resultsFolder, heldOut, true,
			environment, configurationDirectory, HarnessCapacity.forHome(jvm.fileLocks(), home, HARNESS_ID,
				HarnessCapacity.MAXIMUM_CONCURRENCY, jvm.waiting()), clock, replacer,
			Optional.of(ProjectRuleLoader.rulesDirectory(home)),
			hostProject, authentication());
		return new CodexSessions(settings, retainedTrials());
	}

	/**
	 * Returns the signal that reports the host user's interrupts. The host session's rollout is located when the
	 * signal is first polled, so commands that never poll it, such as {@code status}, do not need it.
	 *
	 * @param environment            the process environment
	 * @param configurationDirectory the host's Codex configuration directory
	 * @param clock                  the clock
	 * @return a signal that never reports an interrupt if the host session is not named in the environment. Otherwise
	 *   its first poll throws {@code IOException} if the session has no rollout.
	 */
	static HostInterruptSignal interrupts(Map<String, String> environment, Path configurationDirectory,
		Clock clock)
	{
		String sessionId = environment.get(SESSION_ID);
		if (sessionId == null || sessionId.isBlank())
			return _ -> false;
		return new DeferredInterruptSignal(() ->
		{
			Optional<Path> rollout = RolloutInterruptSignal.locate(configurationDirectory, sessionId);
			if (rollout.isEmpty())
			{
				throw new IOException("The rollout of host session " + sessionId + " is not below " +
					configurationDirectory + ", so a host interrupt cannot be detected.");
			}
			return new RolloutInterruptSignal(rollout.get(), clock);
		});
	}
}
