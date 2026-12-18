package com.holdmyspot.cat.codex.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.secrets.CodexOptimizerCommandScopeSecrets;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.optimizer.cli.OptimizerCommandScope;
import com.holdmyspot.cat.common.optimizer.measurement.test.DriverHarness;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Codex, as the evaluator trials author drivers run it.
 */
final class CodexDriverHarness implements DriverHarness
{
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
		return "codex";
	}

	@Override
	public OptimizerCommandScope open(Map<String, String> environment, Path home, Path directory, Path artifact)
		throws IOException
	{
		return CodexOptimizerCommandScopeSecrets.getCodexOptimizerCommandScopeAccess().
			newCodexOptimizerCommandScope(environment, home, directory, artifact, waiting);
	}

	@Override
	public List<String> versionCommand()
	{
		return List.of("codex", "--version");
	}
}
