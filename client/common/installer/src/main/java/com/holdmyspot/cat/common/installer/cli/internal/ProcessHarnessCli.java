package com.holdmyspot.cat.common.installer.cli.internal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.installer.activation.CommandResult;
import com.holdmyspot.cat.common.installer.activation.HarnessCli;
import com.holdmyspot.cat.common.installer.activation.HarnessCommand;
import com.holdmyspot.cat.common.installer.engine.internal.FailureText;
import com.holdmyspot.cat.common.installer.secrets.ProcessHarnessCliSecrets;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs the recorded harness program directly, without a shell, with exactly its recorded environment and the harness
 * home as its working directory. A harness that npm installed runs as its native program, with the variables that npm's
 * launcher sets.
 */
public final class ProcessHarnessCli implements HarnessCli
{
	static
	{
		ProcessHarnessCliSecrets.setProcessHarnessCliAccess(ProcessHarnessCli::new);
	}

	/**
	 * The longest that one harness command may run.
	 */
	private static final Duration TIME_LIMIT = Duration.ofMinutes(5);
	/**
	 * The most output that is kept; further output is read and discarded so that the program never blocks.
	 */
	private static final int MAXIMUM_OUTPUT_BYTES = 1024 * 1024;
	private final HarnessCommand command;
	private final Path home;
	/**
	 * Starts the program that a process builder describes.
	 */
	private final Starter starter;

	/**
	 * Creates the runner.
	 *
	 * @param command the recorded harness program and its environment
	 * @param home    the harness home
	 * @throws NullPointerException if any of the arguments are null
	 */
	public ProcessHarnessCli(HarnessCommand command, Path home)
	{
		this(command, home, ProcessBuilder::start);
	}

	/**
	 * Creates a runner that starts the program through the supplied starter instead of the operating system.
	 *
	 * @param command the recorded harness program and its environment
	 * @param home    the harness home
	 * @param starter starts the program that a process builder describes
	 * @throws NullPointerException if any of the arguments are null
	 */
	private ProcessHarnessCli(HarnessCommand command, Path home, Starter starter)
	{
		requireThat(command, "command").isNotNull();
		requireThat(home, "home").isNotNull();
		requireThat(starter, "starter").isNotNull();
		this.command = command;
		this.home = home;
		this.starter = starter;
	}

	/**
	 * Runs the recorded command followed by {@code arguments}, with exactly the recorded environment and the harness
	 * home as working directory, without a shell and with standard input closed, and waits for it to exit.
	 *
	 * @param arguments the arguments after the recorded command prefix
	 * @return the exit status and output
	 * @throws NullPointerException  if {@code arguments} is null
	 * @throws ProgramStartException if the process cannot be launched, or the harness is npm's launcher and its native
	 *                               program is missing; the message is the failure's
	 * @throws IOException           if the program does not finish in time or its output cannot be read
	 */
	@Override
	public CommandResult run(List<String> arguments) throws IOException
	{
		requireThat(arguments, "arguments").isNotNull();
		List<String> line;
		Process started;
		try
		{
			ProcessBuilder builder = builder(arguments).redirectErrorStream(true);
			line = builder.command();
			started = starter.start(builder);
		}
		catch (IOException e)
		{
			throw new ProgramStartException(FailureText.describe(e), e);
		}
		try (Process process = started)
		{
			process.getOutputStream().close();
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			List<IOException> failures = new ArrayList<>(1);
			Thread reader = Thread.ofPlatform().daemon().start(() -> read(process.getInputStream(), output, failures));
			try
			{
				if (!process.waitFor(TIME_LIMIT.toMillis(), TimeUnit.MILLISECONDS))
				{
					process.destroyForcibly();
					throw new IOException(line.getFirst() + " did not finish within " + TIME_LIMIT.toMinutes() +
						" minutes");
				}
				reader.join();
			}
			catch (InterruptedException _)
			{
				process.destroyForcibly();
				Thread.currentThread().interrupt();
				throw new InterruptedIOException("Interrupted while " + line.getFirst() + " was running");
			}
			String text;
			synchronized (output)
			{
				if (!failures.isEmpty())
					throw new IOException("The output of " + line.getFirst() + " could not be read", failures.getFirst());
				text = output.toString(UTF_8);
			}
			return new CommandResult(process.exitValue(), text);
		}
	}

	/**
	 * Starts the recorded command followed by {@code arguments}, with exactly the recorded environment and the harness
	 * home as working directory, without a shell, for a conversation through its standard input and output. Its
	 * diagnostic output is discarded. The caller owns the process: it closes the process's input when the conversation
	 * ends and destroys the process if it does not exit.
	 *
	 * @param arguments the arguments after the recorded command prefix
	 * @return the running process
	 * @throws NullPointerException  if {@code arguments} is null
	 * @throws ProgramStartException if the process cannot be launched, or the harness is npm's launcher and its native
	 *                               program is missing; the message is the failure's
	 */
	@Override
	public Process start(List<String> arguments) throws ProgramStartException
	{
		requireThat(arguments, "arguments").isNotNull();
		try
		{
			return starter.start(builder(arguments).redirectError(ProcessBuilder.Redirect.DISCARD));
		}
		catch (IOException e)
		{
			throw new ProgramStartException(FailureText.describe(e), e);
		}
	}

	/**
	 * Returns the process request for the recorded command followed by arguments, with exactly the recorded environment
	 * and the harness home as working directory. A recorded harness that npm installed starts as its native program,
	 * without the prefix that runs npm's batch file on Windows, with the variables that npm's launcher sets, as
	 * {@link HarnessExecutable} resolves it.
	 *
	 * @param arguments the arguments after the recorded command prefix
	 * @return the process request
	 * @throws IOException if the recorded harness is npm's launcher and its native program is missing, or cannot be
	 *                     read
	 */
	private ProcessBuilder builder(List<String> arguments) throws IOException
	{
		HarnessExecutable program = HarnessExecutable.resolve(Path.of(command.command().getLast()), Platform.current(),
			command.environment());
		List<String> line = new ArrayList<>();
		if (program.isNative())
			line.addAll(command.command());
		else
			line.add(program.program().toString());
		line.addAll(arguments);
		ProcessBuilder builder = new ProcessBuilder(line).directory(home.toFile());
		builder.environment().clear();
		builder.environment().putAll(command.environment());
		program.applyTo(builder.environment());
		return builder;
	}

	/**
	 * Reads the program's output until it closes, keeping the first part of it.
	 *
	 * @param input    the program's combined output
	 * @param output   receives the kept part
	 * @param failures receives the failure if the output cannot be read
	 */
	private static void read(InputStream input, ByteArrayOutputStream output, List<IOException> failures)
	{
		byte[] buffer = new byte[8192];
		try (input)
		{
			for (int count = input.read(buffer); count >= 0; count = input.read(buffer))
			{
				synchronized (output)
				{
					int kept = Math.min(count, MAXIMUM_OUTPUT_BYTES - output.size());
					if (kept > 0)
						output.write(buffer, 0, kept);
				}
			}
		}
		catch (IOException e)
		{
			synchronized (output)
			{
				failures.add(e);
			}
		}
	}

	/**
	 * Starts the program that a process builder describes.
	 */
	@FunctionalInterface
	public interface Starter
	{
		/**
		 * Starts the program.
		 *
		 * @param builder the program's command line, working directory, environment and output redirection
		 * @return the started process
		 * @throws IOException if the program cannot be started
		 */
		Process start(ProcessBuilder builder) throws IOException;
	}
}
