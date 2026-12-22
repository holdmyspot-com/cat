package com.holdmyspot.cat.common.optimizer.cli;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.ProcessOutput;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Resolves an assertion evaluator agent to the model and effort that its definition names, through a harness runner's
 * {@code --resolve-profile}. The runner is behind {@link Runner}, so that a test supplies a fake.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if its runner is.
 */
public final class AssertionEvaluatorTierResolver implements AssertionEvaluatorTiers
{
	private static final long TIMEOUT_SECONDS = 30;

	/**
	 * What a runner command printed and how it ended.
	 *
	 * @param status the exit status
	 * @param stdout the text that the command wrote to stdout
	 * @param stderr the text that the command wrote to stderr
	 */
	public record Output(int status, String stdout, String stderr)
	{
		/**
		 * Creates the output of a command.
		 *
		 * @param status the exit status
		 * @param stdout the text that the command wrote to stdout
		 * @param stderr the text that the command wrote to stderr
		 * @throws NullPointerException if {@code stdout} or {@code stderr} are null
		 */
		public Output
		{
			requireThat(stdout, "stdout").isNotNull();
			requireThat(stderr, "stderr").isNotNull();
		}
	}

	/**
	 * Runs a runner command.
	 */
	@FunctionalInterface
	public interface Runner
	{
		/**
		 * Runs a command.
		 *
		 * @param command the runner and its arguments
		 * @return what the command printed and its exit status
		 * @throws IOException if the process cannot start or fails to run
		 * @throws InterruptedException if the thread is interrupted while it waits
		 */
		Output run(List<String> command) throws IOException, InterruptedException;
	}

	/**
	 * The runner's launcher, such as {@code claude-runner}.
	 */
	private final String launcher;
	/**
	 * The harness artifact whose agent definitions the resolver reads.
	 */
	private final Path artifact;
	/**
	 * Runs the launcher.
	 */
	private final Runner runner;

	/**
	 * Creates a resolver.
	 *
	 * @param launcher the runner's launcher, such as {@code claude-runner}
	 * @param artifact the harness artifact whose agent definitions the resolver reads
	 * @param runner runs the launcher
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code launcher} is blank
	 */
	public AssertionEvaluatorTierResolver(String launcher, Path artifact, Runner runner)
	{
		requireThat(launcher, "launcher").isNotBlank();
		requireThat(artifact, "artifact").isNotNull();
		requireThat(runner, "runner").isNotNull();
		this.launcher = launcher;
		this.artifact = artifact;
		this.runner = runner;
	}

	/**
	 * Returns the resolver that starts a harness's runner launcher from its artifact.
	 *
	 * @param artifact the harness artifact, whose {@code bin} folder holds the launcher, such as
	 *   {@code claude-runner}, and whose agent definitions the launcher reads
	 * @param harness the harness that owns the artifact
	 * @param executables starts the launcher
	 * @return the resolver
	 * @throws NullPointerException if any argument is null
	 */
	public static AssertionEvaluatorTierResolver installed(Path artifact, Harness harness,
		ExecutableFiles executables)
	{
		requireThat(artifact, "artifact").isNotNull();
		requireThat(harness, "harness").isNotNull();
		requireThat(executables, "executables").isNotNull();
		String name = harness.commandName() + "-runner";
		if (Platform.current().isWindows())
			name += ".cmd";
		Path launcher = artifact.resolve(PluginDirectory.BIN).resolve(name);
		return new AssertionEvaluatorTierResolver(launcher.toString(), artifact, process(executables));
	}

	/**
	 * Returns the runner that starts a real process and waits 30 seconds for it to end. It reads stdout and stderr
	 * apart, so that a diagnostic never enters the text that the resolver parses from stdout.
	 *
	 * @param executables starts the process
	 * @return the runner
	 * @throws NullPointerException if {@code executables} is null
	 */
	private static Runner process(ExecutableFiles executables)
	{
		return command ->
		{
			Process process = executables.run(new ProcessBuilder(command));
			// Neither stream waits for a process that left the command's process tree and holds a pipe open
			ProcessOutput output = new ProcessOutput(process, process.getInputStream());
			ProcessOutput error = new ProcessOutput(process, process.getErrorStream());
			try (ExecutorService readers = Executors.newVirtualThreadPerTaskExecutor())
			{
				try
				{
					Future<String> stdout = readers.submit(() -> readAll(output));
					Future<String> stderr = readers.submit(() -> readAll(error));
					if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS))
					{
						throw new IOException("The command " + command + " did not end in " + TIMEOUT_SECONDS +
							" seconds.");
					}
					return new Output(process.exitValue(), stdout.get(), stderr.get());
				}
				finally
				{
					// Runs before the executor's close, which waits for both reads. A command that could not be stopped
					// never exits, so ending its streams is what ends them.
					if (process.isAlive())
						process.destroyForcibly();
					output.endAfterAvailable();
					error.endAfterAvailable();
				}
			}
			catch (ExecutionException e)
			{
				throw new IOException("The output of the command " + command + " could not be read.", e.getCause());
			}
		};
	}

	/**
	 * Reads a process stream to its end.
	 *
	 * @param stream the stream
	 * @return the stream's text
	 * @throws IOException if the stream cannot be read
	 */
	private static String readAll(InputStream stream) throws IOException
	{
		try (stream)
		{
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	/**
	 * Resolves an assertion evaluator agent.
	 *
	 * @param agent the agent's name, such as {@code assertion-evaluator-low}
	 * @return the agent's resolution, or empty if the artifact defines no such agent
	 * @throws NullPointerException if {@code agent} is null
	 * @throws IllegalArgumentException if {@code agent} is blank
	 * @throws IOException if the runner fails, or prints a profile that is not for the agent
	 * @throws InterruptedException if the thread is interrupted while it waits
	 */
	@Override
	public Optional<AssertionEvaluatorTierResolution> resolve(String agent) throws IOException, InterruptedException
	{
		requireThat(agent, "agent").isNotBlank();
		List<String> command = List.of(launcher, "--resolve-profile", "--artifact", artifact.toString(), "--agent",
			agent);
		Output output = runner.run(command);
		if (output.status() == HarnessRunnerOptions.ABSENT_AGENT_STATUS)
			return Optional.empty();
		if (output.status() != 0)
		{
			throw new IOException("The command " + command + " ended with status " + output.status() + ": " +
				output.stderr().strip());
		}
		return Optional.of(parse(command, agent, output.stdout()));
	}

	/**
	 * Reads the profile that a runner printed.
	 *
	 * @param command the command that printed it
	 * @param agent the agent that the command resolved
	 * @param stdout the command's output
	 * @return the agent's resolution
	 * @throws IOException if the output does not name the agent, a model and an effort
	 */
	private static AssertionEvaluatorTierResolution parse(List<String> command, String agent,
		String stdout) throws IOException
	{
		Map<String, String> values = new HashMap<>();
		for (String line : stdout.lines().toList())
		{
			int separator = line.indexOf('=');
			if (separator > 0)
				values.put(line.substring(0, separator), line.substring(separator + 1).strip());
		}
		String owner = values.get("owner");
		String model = values.get("model");
		String effort = values.get("effort");
		if (!("agent:" + agent).equals(owner) || model == null || model.isBlank() || effort == null ||
			effort.isBlank())
		{
			throw new IOException("The command " + command + " did not print the model and effort of " + agent +
				": " + stdout.strip());
		}
		return new AssertionEvaluatorTierResolution(agent, model, effort);
	}
}
