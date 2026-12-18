package com.holdmyspot.cat.codex.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.layout.CodexInstallation;
import com.holdmyspot.cat.codex.runner.CodexAuthentication;
import com.holdmyspot.cat.codex.secrets.CodexOptimizerCommandScopeSecrets;
import com.holdmyspot.cat.codex.secrets.CodexSessionsSecrets;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.cli.OptimizerCommandScope;
import com.holdmyspot.cat.common.optimizer.measurement.test.DriverHarness;
import com.holdmyspot.cat.common.optimizer.measurement.test.DriverOptions;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessCapacity;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Codex, as the evaluator trials author drivers run it.
 * <p>
 * The drivers run in a session of any harness, which names no Codex thread when it is not a Codex session, and start
 * each Codex session as a new one. Only the request server of the session that runs a driver can start a session
 * outside the driver's sandbox, so a run names that server's request directory with {@code --requests}, as a peer
 * harness's trials receive their owner's, and keeps its sessions' folders in its work folder.
 */
final class CodexDriverHarness implements DriverHarness
{
	private static final String NAME = "codex";
	private final Waiting waiting;

	/**
	 * Creates the harness.
	 *
	 * @param waiting how the process waits between the attempts of a retried operation, which only a {@code main}
	 *                method creates
	 * @throws NullPointerException if {@code waiting} is null
	 */
	CodexDriverHarness(Waiting waiting)
	{
		requireThat(waiting, "waiting").isNotNull();
		this.waiting = waiting;
	}

	@Override
	public String name()
	{
		return NAME;
	}

	@Override
	public OptimizerCommandScope open(Map<String, String> environment, Path home, Path directory, Path artifact)
		throws IOException
	{
		return CodexOptimizerCommandScopeSecrets.getCodexOptimizerCommandScopeAccess().
			newCodexOptimizerCommandScope(environment, home, directory, artifact, waiting);
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The login is the one that the runner reads from the source home, which needs no Codex session.
	 */
	@Override
	public Optional<AuthenticationEvidence> login(OptimizerCommandScope scope, Map<String, String> environment)
		throws IOException
	{
		return Optional.of(CodexAuthentication.read(AuthenticationOptions.DEFAULT, environment, Platform.current()).
			evidence());
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The port sends each session to the request server whose directory {@code --requests} names, and keeps the
	 * sessions' folders in the work folder. It denies the sessions reads of the project, and of no campaign's held-out
	 * folders, since the driver runs no campaign.
	 *
	 * @throws IOException if the options name no request directory, or Codex's home cannot be located
	 */
	@Override
	public SessionPort sessions(OptimizerCommandScope scope, Map<String, String> environment, DriverOptions options)
		throws IOException
	{
		Optional<Path> requests = options.requests();
		if (requests.isEmpty())
		{
			throw new IOException("A Codex session starts through the request server of the session that runs the " +
				"driver; name that session's request directory with --requests");
		}
		Path home = options.path("--home");
		Path project = options.path("--project");
		RunnerSessions.Settings settings = new RunnerSessions.Settings(scope, options.path("--artifact"),
			options.path("--work").resolve("nested-sessions"), List::of, true, environment,
			CodexInstallation.resolveHome(environment, home, project), HarnessCapacity.forHome(scope.fileLocks(), home,
			NAME, HarnessCapacity.MAXIMUM_CONCURRENCY, scope.waiting()), scope.clock(), scope.fileReplacer(),
			Optional.of(ProjectRuleLoader.rulesDirectory(home)), project, AuthenticationOptions.DEFAULT);
		return CodexSessionsSecrets.getCodexSessionsAccess().newCodexSessions(settings,
			RunnerSessions.harnessBridge(settings, NAME, SessionRequestForwarder.Route.SERVER, requests.get()));
	}

	@Override
	public List<String> versionCommand()
	{
		return List.of("codex", "--version");
	}
}
