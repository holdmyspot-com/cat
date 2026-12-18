package com.holdmyspot.cat.claude.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.secrets.ClaudeOptimizerCommandScopeSecrets;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.optimizer.cli.OptimizerCommandScope;
import com.holdmyspot.cat.common.optimizer.measurement.test.DriverHarness;
import com.holdmyspot.cat.common.optimizer.measurement.test.DriverOptions;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Claude Code, as the evaluator trials author drivers run it. The drivers run in a Claude Code session, whose request
 * server starts their sessions and which the scope finds itself.
 */
final class ClaudeDriverHarness implements DriverHarness
{
	private final Waiting waiting;

	/**
	 * Creates the harness.
	 *
	 * @param waiting how the process waits between the attempts of a retried operation, which only a {@code main}
	 *                method creates
	 * @throws NullPointerException if {@code waiting} is null
	 */
	ClaudeDriverHarness(Waiting waiting)
	{
		requireThat(waiting, "waiting").isNotNull();
		this.waiting = waiting;
	}

	@Override
	public String name()
	{
		return "claude";
	}

	@Override
	public OptimizerCommandScope open(Map<String, String> environment, Path home, Path directory, Path artifact)
	{
		return ClaudeOptimizerCommandScopeSecrets.getClaudeOptimizerCommandScopeAccess().
			newClaudeOptimizerCommandScope(environment, home, directory, artifact, waiting);
	}

	@Override
	public Optional<AuthenticationEvidence> login(OptimizerCommandScope scope, Map<String, String> environment)
		throws IOException
	{
		return scope.sessions().authentication();
	}

	@Override
	public SessionPort sessions(OptimizerCommandScope scope, Map<String, String> environment, DriverOptions options)
		throws IOException
	{
		if (options.requests().isPresent())
		{
			throw new IOException("The Claude Code arm starts its sessions through the request server of the Claude " +
				"Code session that runs it, which it finds itself; leave out --requests");
		}
		return scope.sessions();
	}

	@Override
	public List<String> versionCommand()
	{
		return List.of("claude", "--version");
	}
}
