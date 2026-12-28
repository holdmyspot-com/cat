package com.holdmyspot.cat.codex.optimizer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.installer.CodexParentProcess;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.cli.Command;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.launcher.ProcessIdentity;
import com.holdmyspot.cat.common.runner.policy.CheckedHarnessPrograms;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.ProcessDescription;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import com.holdmyspot.cat.common.Platform;
import java.util.function.Supplier;

/**
 * Checks the optimizer's sandbox exception before it trusts a session's environment or paths. The same session
 * finder and policy reader that protect the request server validate the thread, configuration and parent process.
 */
public final class CodexOptimizerBoundary implements AutoCloseable
{
	/**
	 * The name of Codex's program, which the optimizer looks up on {@code PATH}.
	 */
	private static final String CODEX = "codex";
	/**
	 * The name of Claude Code's program, which the optimizer looks up on {@code PATH} for a Claude peer.
	 */
	private static final String CLAUDE = Harness.CLAUDE.commandName();
	private final Path plugin;
	private final Path directory;
	private final RequestServer.SessionFinder sessions;
	private final Supplier<String> sandboxReason;
	private RequestServer.Session session;
	private ParentPolicy validatedPolicy;
	/**
	 * The real path of the {@code codex} that the last validation found on {@code PATH} and checked, or null when no
	 * validation checked one.
	 */
	private Path checkedCodex;
	/**
	 * The validating thread's choice of the {@code git} that the last validation checked for a sandboxed session, which
	 * the optimizer's later Git commands start, or null when no validation checked one for such a session.
	 */
	private Git.ProgramChoice gitChoice;
	/**
	 * The validating thread's choice of the {@code claude} that the last validation checked for a sandboxed session,
	 * which the processes that the thread then starts receive, or null when no validation checked one for such a session.
	 */
	private CheckedHarnessPrograms.Choice claudeChoice;
	/**
	 * Why the last validation refused {@code claude}, which {@link #requireTrustedClaude()} reports to a command that
	 * starts a Claude peer, or null when it refused none.
	 */
	private IOException claudeRefusal;
	private final Map<String, String> environment;

	/**
	 * Creates the boundary.
	 *
	 * @param plugin the installed plugin, read-only to sessions
	 * @param directory the command's working directory
	 * @param sessions identifies the caller from protected host records
	 * @param sandboxReason explains why the host kept the launcher sandboxed
	 */
	public CodexOptimizerBoundary(Path plugin, Path directory, RequestServer.SessionFinder sessions,
		Supplier<String> sandboxReason)
	{
		this(plugin, directory, sessions, sandboxReason, Map.of());
	}

	/**
	 * Creates a boundary with the command's untrusted environment.
	 *
	 * @param plugin the installed plugin
	 * @param directory the command's working directory
	 * @param sessions identifies the caller from protected host records
	 * @param sandboxReason explains a sandbox refusal
	 * @param environment the inherited environment
	 */
	public CodexOptimizerBoundary(Path plugin, Path directory, RequestServer.SessionFinder sessions,
		Supplier<String> sandboxReason, Map<String, String> environment)
	{
		this.plugin = plugin;
		this.directory = directory;
		this.sessions = sessions;
		this.sandboxReason = sandboxReason;
		this.environment = Map.copyOf(environment);
	}

	/**
	 * Probes the protected installation, as the request server does.
	 *
	 * @param plugin the installed plugin
	 * @return whether the launcher can write outside the session sandbox
	 */
	public static boolean outside(Path plugin)
	{
		try
		{
			Path probe = Files.createTempFile(plugin, ".sandbox-probe-", "");
			Files.delete(probe);
			return true;
		}
		catch (IOException _)
		{
			return false;
		}
	}

	/**
	 * Refuses background execution when the host kept the launcher sandboxed.
	 *
	 * @return the reason, or empty when the exception applies
	 */
	public Optional<String> backgroundRefusal()
	{
		if (outside(plugin))
			return Optional.empty();
		return Optional.of("--background is unavailable: " + sandboxReason.get() + " Use foreground slices.");
	}

	/**
	 * Returns the program by which the optimizer starts {@code codex}.
	 *
	 * @return the real path of the {@code codex} that the last {@link #validate(Command)} found on {@code PATH} and
	 *   checked, or the name {@code codex}, which the system looks up on {@code PATH}, when it checked none, as inside
	 *   the sandbox
	 */
	public String codexProgram()
	{
		return Objects.toString(checkedCodex, CODEX);
	}

	/**
	 * Checks all externally supplied paths and establishes the session before any unsandboxed campaign work.
	 * Foreground commands inside the sandbox retain the host's enforcement.
	 * <p>
	 * When the session is sandboxed and the environment sets {@code PATH}, the {@link Git} commands of the calling
	 * thread, and of the threads that it then creates, start the {@code git} that this validation checked, and the
	 * processes that those threads start receive the {@code claude} that it checked, until the next validation by this
	 * boundary or {@link #close()}. A refusal of {@code claude} does not fail the validation:
	 * {@link #requireTrustedClaude()} reports it.
	 *
	 * @param command the parsed command
	 * @throws IOException if validation fails
	 */
	public void validate(Command command) throws IOException
	{
		clearValidation();
		if (!outside(plugin))
			return;
		try
		{
			RequestServer.Session owner = sessions.find();
			ParentPolicy policy = owner.policy().read(owner.askingThread());
			Optional<CheckedPrograms> programs = validateEnvironment(environment, policy);
			Path project = validateOwner(owner, policy);
			if (command instanceof Command.Background background)
				command = background.command();
			if (command instanceof Command.Start start)
			{
				Path target = directory.resolve(start.target()).toRealPath();
				if (!target.startsWith(project) || !policy.mayRead(target))
					throw new IOException("The prompt target is outside the session's readable project: " + target);
				if (start.extraPermissions() != null &&
					!policy.mayRead(directory.resolve(start.extraPermissions()).toRealPath()))
					throw new IOException("The session cannot read the extra permissions file.");
			}
			session = owner;
			validatedPolicy = policy;
			if (policy.sandboxed())
				programs.ifPresent(checked -> useCheckedPrograms(checked, policy));
			else
				checkedCodex = programs.map(CheckedPrograms::codex).orElse(null);
		}
		catch (PolicyRefusal e)
		{
			throw new IOException(e.messageFor("Codex"), e);
		}
	}

	/**
	 * Checks the {@code git} and {@code codex} that a command which takes no parsed {@link Command} starts, when the
	 * launcher runs outside the sandbox of a Codex session, and then has the command start the checked files, as
	 * {@link #validate(Command)} does, {@code claude} included. It checks nothing when the launcher runs inside a
	 * sandbox, when no Codex process is among its ancestors, as when another harness started it, or when the Codex
	 * session is not sandboxed.
	 *
	 * @param ancestors the launcher's ancestor processes, nearest first
	 * @throws IOException if the session cannot be identified or its policy cannot be read, the environment is unsafe, or
	 *                     the session's commands may write {@code git} or {@code codex}
	 */
	public void validatePrograms(List<ProcessDescription> ancestors) throws IOException
	{
		clearValidation();
		if (!outside(plugin) || CodexParentProcess.nearest(ancestors).isEmpty())
			return;
		try
		{
			RequestServer.Session owner = sessions.find();
			ParentPolicy policy = owner.policy().read(owner.askingThread());
			if (!policy.sandboxed())
				return;
			validateEnvironment(environment, policy).ifPresent(checked -> useCheckedPrograms(checked, policy));
		}
		catch (PolicyRefusal e)
		{
			throw new IOException(e.messageFor("Codex"), e);
		}
	}

	/**
	 * Refuses to start a Claude peer when the last validation, for a sandboxed session, found that the session's
	 * commands may write the {@code claude} on {@code PATH}, or found no {@code claude} there.
	 *
	 * @throws IOException if the last validation refused {@code claude}
	 */
	public void requireTrustedClaude() throws IOException
	{
		if (claudeRefusal != null)
			throw new IOException(claudeRefusal.getMessage(), claudeRefusal);
	}

	/**
	 * Drops what the last {@link #validate(Command)} established, including its choices of the {@code git} that the
	 * calling thread starts and of the {@code claude} that it passes on. Call it on the thread that validated.
	 */
	@Override
	public void close()
	{
		clearValidation();
	}

	/**
	 * Has the optimizer start the programs that were checked for a sandboxed session.
	 *
	 * @param programs the checked programs
	 * @param policy   the sandboxed session's command policy
	 */
	private void useCheckedPrograms(CheckedPrograms programs, ParentPolicy policy)
	{
		checkedCodex = programs.codex();
		gitChoice = Git.useProgram(programs.git());

		// Only a command that starts a Claude peer needs claude, so a refusal waits for requireTrustedClaude()
		try
		{
			claudeChoice = CheckedHarnessPrograms.use(CLAUDE, requireTrustedOnPath(CLAUDE, environment, policy).
				toRealPath());
		}
		catch (IOException e)
		{
			claudeRefusal = e;
		}
		catch (PolicyRefusal e)
		{
			claudeRefusal = new IOException(e.messageFor("Codex"), e);
		}
	}

	/**
	 * Clears any authority from an earlier command before validating a new one.
	 */
	private void clearValidation()
	{
		session = null;
		validatedPolicy = null;
		checkedCodex = null;
		if (gitChoice != null)
		{
			gitChoice.close();
			gitChoice = null;
		}
		claudeRefusal = null;
		if (claudeChoice != null)
		{
			claudeChoice.close();
			claudeChoice = null;
		}
	}

	/**
	 * Verifies the plugin's trust and the optimizer's working directory against the authenticated owner.
	 *
	 * @param owner the authenticated native session
	 * @param policy the owner's command policy
	 * @return the real project directory
	 * @throws IOException if the working directory cannot be validated
	 * @throws PolicyRefusal if the plugin could be changed by the session
	 */
	private Path validateOwner(RequestServer.Session owner, ParentPolicy policy) throws IOException, PolicyRefusal
	{
		policy.requireTrustedDespiteUnreadWrites(plugin);
		Path project = owner.project().toRealPath();
		if (!directory.toRealPath().startsWith(project))
			throw new IOException("The optimizer's working directory is outside its host session's project.");
		return project;
	}

	/**
	 * Validates the environment inputs that can redirect the optimizer's files or executable programs. Other values
	 * are data forwarded through the request server, whose policy enforces their session permissions.
	 * The only accepted Git override is {@code GIT_PAGER=cat}, which disables Git's pager.
	 *
	 * @param environment the inherited environment
	 * @param policy the host policy read from protected records
	 * @return the {@code git} and {@code codex} on {@code PATH} that were checked, or empty when the environment sets no
	 *   {@code PATH}
	 * @throws IOException if an input is unsafe, or {@code codex} is npm's launcher and its native program is missing
	 * @throws PolicyRefusal if the session's commands may write {@code git}, {@code codex} or the package that holds
	 *                       the native program of npm's Codex
	 */
	public static Optional<CheckedPrograms> validateEnvironment(Map<String, String> environment, ParentPolicy policy)
		throws IOException, PolicyRefusal
	{
		for (String name : environment.keySet())
		{
			// Codex sets this value in tool shells, and Git recognizes it without starting a pager process.
			boolean disablesGitPager = name.equals("GIT_PAGER") && Objects.equals(environment.get(name), "cat");
			if (name.startsWith("GIT_") && !disablesGitPager)
				throw new IOException("The optimizer refuses inherited Git override " + name + ".");
		}
		for (String name : List.of(CodexOptimizerCommandScope.HOME_VARIABLE, "CODEX_HOME", "TMPDIR", "TMP",
			"TEMP"))
		{
			String value = environment.get(name);
			if (value == null || value.isEmpty())
				continue;
			try
			{
				if (!Path.of(value).isAbsolute() || value.contains("\n") || value.contains("\r"))
					throw new IOException("The optimizer requires an absolute directory in " + name + ".");
			}
			catch (java.nio.file.InvalidPathException e)
			{
				throw new IOException("The optimizer received an invalid directory in " + name + ".", e);
			}
		}
		if (!environment.containsKey("PATH"))
			return Optional.empty();

		Path git = requireTrustedOnPath("git", environment, policy);
		Path codex = requireTrustedOnPath(CODEX, environment, policy).toRealPath();
		return Optional.of(new CheckedPrograms(git, codex));
	}

	/**
	 * Finds a program on {@code PATH} and checks that the session's commands cannot change it.
	 *
	 * @param program     the program's name
	 * @param environment the environment that holds {@code PATH}
	 * @param policy      the host policy read from protected records
	 * @return the absolute path of the file that was found
	 * @throws IOException   if no folder that {@code PATH} names by an absolute path holds the program, or it is npm's
	 *                       launcher and its native program is missing
	 * @throws PolicyRefusal if the session's commands may write the program or the package that holds the native
	 *                       program of npm's Codex
	 */
	private static Path requireTrustedOnPath(String program, Map<String, String> environment, ParentPolicy policy)
		throws IOException, PolicyRefusal
	{
		Path executable = Path.of(Platform.current().findProgram(program, environment));
		if (!executable.isAbsolute())
			throw new IOException("The optimizer requires an absolute " + program + " executable from PATH.");
		// A Codex that npm installed starts as the native program of its package, which is checked too
		RequestedRunner.requireTrustedProgram(executable, environment, List.of(policy));
		return executable;
	}

	/**
	 * Returns the validated host session for queuing the exit notice.
	 *
	 * @return the session
	 * @throws IOException if no command established a trusted host
	 */
	public RequestServer.Session session() throws IOException
	{
		if (session == null)
			throw new IOException("The optimizer has no validated host session for its exit notice.");
		return session;
	}

	/**
	 * Reads the authenticated session's current protected policy before starting a hook.
	 * The installation probe alone cannot establish command confinement.
	 *
	 * @return the owning session's command policy
	 * @throws IOException if the owner or its policy cannot be read or validated
	 * @throws PolicyRefusal if the current thread's policy inputs are not trusted
	 */
	ParentPolicy hookPolicy() throws IOException, PolicyRefusal
	{
		return hookOwner().policy();
	}

	/**
	 * Reads the authenticated session's current protected policy, the settings that select its Windows sandbox
	 * implementation and its harness process before starting a hook.
	 *
	 * @return the owning session's hook settings
	 * @throws IOException if the owner or its policy cannot be read or validated
	 * @throws PolicyRefusal if the current thread's policy inputs are not trusted
	 */
	HookOwner hookOwner() throws IOException, PolicyRefusal
	{
		RequestServer.Session owner = session;
		if (owner == null)
			owner = sessions.find();
		ParentPolicy result = owner.policy().read(owner.askingThread());
		if (validatedPolicy != null)
			result = validatedPolicy.intersect(result);
		validateEnvironment(environment, result);
		validateOwner(owner, result);
		return new HookOwner(result, owner.policy().sandboxSelection(owner.askingThread()), owner.harness());
	}

	/**
	 * The programs that {@link CodexOptimizerBoundary#validateEnvironment(Map, ParentPolicy)} found on {@code PATH} and
	 * checked.
	 *
	 * @param git   the absolute path by which {@code git} was found
	 * @param codex the real path of {@code codex}
	 */
	public record CheckedPrograms(Path git, Path codex)
	{
		/**
		 * Creates the checked programs.
		 *
		 * @param git   the absolute path by which {@code git} was found
		 * @param codex the real path of {@code codex}
		 * @throws NullPointerException if any argument is null
		 */
		public CheckedPrograms
		{
			requireThat(git, "git").isNotNull();
			requireThat(codex, "codex").isNotNull();
		}
	}

	/**
	 * The owning session's settings for a hook's sandbox.
	 *
	 * @param policy           the owner's command policy
	 * @param sandboxSelection the owner's settings that select its Windows sandbox implementation, by dotted setting
	 *                         name
	 * @param harness          the owner's harness process
	 */
	record HookOwner(ParentPolicy policy, Map<String, String> sandboxSelection, ProcessIdentity harness)
	{
	}
}
