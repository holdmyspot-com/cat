package com.holdmyspot.cat.common.git;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.CodeLoadingVariables;
import com.holdmyspot.cat.common.ExecutableFiles;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Runs Git commands for one repository. Each command starts the {@code git} that the system finds on {@code PATH},
 * unless the thread that runs the command holds a choice: the program that {@link #useProgram(Path)} chose, or none,
 * after {@link #refuseProgram(String)}.
 */
public final class Git
{
	private static final int MAXIMUM_RETAINED_OUTPUT_BYTES = 64 * 1024 * 1024;
	/**
	 * What {@link #useProgram(Path)} or {@link #refuseProgram(String)} chose for the current thread, which each
	 * {@code Git} object asks for its program when that thread runs a command, or null to start the {@code git} that the
	 * system finds on {@code PATH}. A new thread holds the choice that its creating thread held when it created it.
	 */
	private static final InheritableThreadLocal<ProgramSource> PROGRAM = new InheritableThreadLocal<>();

	/**
	 * Chooses the program that {@code Git} objects start on the calling thread, until the returned choice is closed. The
	 * choice also covers each thread that the calling thread, or a thread that inherited the choice from it, creates
	 * while the choice is open, for that thread's whole life. Other threads, including those created before this call,
	 * keep their own choice, or start the {@code git} that the system finds on {@code PATH} when they hold none.
	 *
	 * @param program the absolute path of the Git program to start
	 * @return the choice, which the calling thread closes to go back to what it started before this call
	 * @throws NullPointerException     if {@code program} is null
	 * @throws IllegalArgumentException if {@code program} is not an absolute path
	 */
	public static ProgramChoice useProgram(Path program)
	{
		requireThat(program, "program").isAbsolute();
		String command = program.toString();
		return choose(() -> command);
	}

	/**
	 * Keeps {@code Git} objects from starting any program on the calling thread, until the returned choice is closed, so
	 * that each of their commands fails as when Git cannot start. The choice covers the same threads as the one that
	 * {@link #useProgram(Path)} returns.
	 *
	 * @param reason the message of each failure
	 * @return the choice, which the calling thread closes to go back to what it started before this call
	 * @throws NullPointerException     if {@code reason} is null
	 * @throws IllegalArgumentException if {@code reason} is blank
	 */
	public static ProgramChoice refuseProgram(String reason)
	{
		requireThat(reason, "reason").isNotBlank();
		return choose(() ->
		{
			throw new IOException(reason);
		});
	}

	/**
	 * Opens a choice of the calling thread.
	 *
	 * @param source gives the program of each command
	 * @return the choice
	 */
	private static ProgramChoice choose(ProgramSource source)
	{
		ProgramSource previous = PROGRAM.get();
		PROGRAM.set(source);
		return () -> PROGRAM.set(previous);
	}

	private final Path repository;
	private final Map<String, String> environment;
	/**
	 * Starts each Git process.
	 */
	private final ExecutableFiles.ProcessLauncher launcher;

	/**
	 * Creates a Git access object.
	 *
	 * @param repository the repository directory
	 */
	public Git(Path repository)
	{
		this(repository, null, false, CodeLoadingVariables::start);
	}

	/**
	 * Creates a Git access object that starts each Git process through a launcher.
	 *
	 * @param repository the repository directory
	 * @param launcher   starts the configured Git process
	 * @throws NullPointerException if {@code launcher} is null
	 */
	public Git(Path repository, ExecutableFiles.ProcessLauncher launcher)
	{
		this(repository, null, false, launcher);
	}

	/**
	 * Creates a Git access object with a complete, isolated process environment.
	 *
	 * @param repository the repository directory
	 * @param environment the complete environment for each Git process
	 * @param launcher starts the configured Git process
	 * @throws NullPointerException if any of the parameters is null
	 */
	public Git(Path repository, Map<String, String> environment, ExecutableFiles.ProcessLauncher launcher)
	{
		this(repository, environment, true, launcher);
	}

	/**
	 * Creates a Git access object.
	 *
	 * @param repository the repository directory
	 * @param environment the complete environment, or null to inherit
	 * @param isolateEnvironment whether to clear inherited values
	 * @param launcher starts Git
	 */
	private Git(Path repository, Map<String, String> environment, boolean isolateEnvironment,
		ExecutableFiles.ProcessLauncher launcher)
	{
		requireThat(launcher, "launcher").isNotNull();
		this.repository = repository;
		if (isolateEnvironment)
			this.environment = Map.copyOf(environment);
		else
			this.environment = null;
		this.launcher = launcher;
	}

	/**
	 * Runs Git and returns its standard-output lines.
	 *
	 * @param arguments the Git subcommand and arguments
	 * @return Git's standard-output lines
	 * @throws IOException if Git cannot run or rejects the request
	 */
	public List<String> lines(String... arguments) throws IOException
	{
		return lines(Map.of(), arguments);
	}

	/**
	 * Runs Git and returns its standard output as text.
	 *
	 * @param arguments the Git subcommand and arguments
	 * @return Git's standard output
	 * @throws IOException if Git cannot run or rejects the request
	 */
	public String run(String... arguments) throws IOException
	{
		return new String(bytes(arguments), UTF_8);
	}

	/**
	 * Runs Git with environment overrides and returns its standard-output lines.
	 *
	 * @param environment variable values that override this process's environment
	 * @param arguments the Git subcommand and arguments
	 * @return Git's standard-output lines
	 * @throws IOException if Git cannot run or rejects the request
	 */
	private List<String> lines(Map<String, String> environment, String... arguments) throws IOException
	{
		return new String(bytes(environment, arguments), UTF_8).lines().toList();
	}

	/**
	 * Runs Git with an isolated index and returns its standard-output lines.
	 *
	 * @param indexFile the temporary index file
	 * @param arguments the Git subcommand and arguments
	 * @return Git's standard-output lines
	 * @throws IOException if Git cannot run or rejects the request
	 */
	public List<String> lines(Path indexFile, String... arguments) throws IOException
	{
		return lines(Map.of("GIT_INDEX_FILE", indexFile.toAbsolutePath().normalize().toString()), arguments);
	}

	/**
	 * Runs Git and returns its unmodified standard output.
	 *
	 * @param arguments the Git subcommand and arguments
	 * @return Git's standard output bytes
	 * @throws IOException if Git cannot run or rejects the request
	 */
	public byte[] bytes(String... arguments) throws IOException
	{
		return bytes(Map.of(), arguments);
	}

	/**
	 * Runs Git with environment overrides and returns its unmodified standard output.
	 *
	 * @param environment variable values that override this process's environment
	 * @param arguments the Git subcommand and arguments
	 * @return Git's standard output bytes
	 * @throws IOException if Git cannot run or rejects the request
	 */
	private byte[] bytes(Map<String, String> environment, String... arguments) throws IOException
	{
		try (Process process = start(environment, arguments))
		{
			ProcessOutput output = readBoundedOutput(process.getInputStream());
			if (output.exceededLimit())
			{
				throw new IOException("Git command output exceeds the maximum supported size of " +
					MAXIMUM_RETAINED_OUTPUT_BYTES + " bytes; reduce the selected paths");
			}
			waitForSuccess(process, arguments, new String(output.bytes(), UTF_8));
			return output.bytes();
		}
	}

	/**
	 * Runs Git and returns its exit status, without treating a nonzero status as a failure.
	 * <p>
	 * Use this for a command whose nonzero status is an answer, such as {@code git check-ignore}, where status 1 means
	 * "not ignored" and 128 means a real failure. Git's output is discarded. On Unix, a process that a signal killed
	 * reports status 128 plus the signal number, so callers must accept only the statuses they expect.
	 *
	 * @param arguments the Git subcommand and arguments
	 * @return Git's exit status
	 * @throws IOException if Git cannot start or the wait is interrupted
	 */
	public int status(String... arguments) throws IOException
	{
		try (Process process = start(Map.of(), arguments))
		{
			// Drain the output so that Git cannot block on a full pipe
			readBoundedOutput(process.getInputStream());
			return waitFor(process);
		}
	}

	/**
	 * Runs Git and returns its exit status and its messages, without treating a nonzero status as a failure.
	 * <p>
	 * Use this for a command whose failure messages tell apart failures that share an exit status, such as status 128
	 * for both "not a git repository" and a corrupt index. Git runs with {@code LC_ALL=C}, so that its messages are in
	 * English, unless this object holds a complete environment, which Git then receives unchanged.
	 *
	 * @param arguments the Git subcommand and arguments
	 * @return Git's exit status and its output, standard output and standard error together
	 * @throws NullPointerException if {@code arguments} is null
	 * @throws IOException          if Git cannot start, its output exceeds the supported size, or the wait is
	 *                              interrupted
	 */
	public Outcome outcome(String... arguments) throws IOException
	{
		requireThat(arguments, "arguments").isNotNull();
		try (Process process = start(Map.of("LC_ALL", "C"), arguments))
		{
			ProcessOutput output = readBoundedOutput(process.getInputStream());
			if (output.exceededLimit())
			{
				throw new IOException("Git command output exceeds the maximum supported size of " +
					MAXIMUM_RETAINED_OUTPUT_BYTES + " bytes; reduce the selected paths");
			}
			return new Outcome(waitFor(process), new String(output.bytes(), UTF_8));
		}
	}

	/**
	 * Runs Git with the supplied environment overrides.
	 *
	 * @param environment variable values that override this process's environment
	 * @param arguments the Git subcommand and arguments
	 * @return the started process
	 * @throws IOException if Git cannot start
	 */
	private Process start(Map<String, String> environment, String... arguments) throws IOException
	{
		List<String> command = new ArrayList<>(arguments.length + 1);
		ProgramSource source = PROGRAM.get();
		String program = "git";
		if (source != null)
			program = source.command();
		command.add(program);
		command.addAll(List.of(arguments));
		ProcessBuilder builder = new ProcessBuilder(command).directory(repository.toFile()).redirectErrorStream(true);
		if (this.environment == null)
			builder.environment().putAll(environment);
		else
		{
			builder.environment().clear();
			builder.environment().putAll(this.environment);
		}
		return launcher.start(builder);
	}

	/**
	 * Waits for Git to complete successfully.
	 *
	 * @param process the started Git process
	 * @param arguments the Git subcommand and arguments
	 * @param output the retained process output for an error message
	 * @throws IOException if Git fails or the wait is interrupted
	 */
	private void waitForSuccess(Process process, String[] arguments, String output) throws IOException
	{
		if (waitFor(process) != 0)
			throw new IOException("Git command failed: git " + String.join(" ", arguments) + ": " + output);
	}

	/**
	 * Waits for Git to exit.
	 *
	 * @param process the started Git process
	 * @return Git's exit status
	 * @throws IOException if the wait is interrupted
	 */
	private int waitFor(Process process) throws IOException
	{
		try
		{
			return process.waitFor();
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while running Git", e);
		}
	}

	/**
	 * Drains process output while retaining only the amount a caller needs in memory.
	 *
	 * @param input the process output stream
	 * @return the retained bytes and whether the process produced more
	 * @throws IOException if the process output cannot be read
	 */
	private ProcessOutput readBoundedOutput(InputStream input) throws IOException
	{
		try (input)
		{
			ByteArrayOutputStream retained = new ByteArrayOutputStream();
			byte[] buffer = new byte[8 * 1024];
			boolean exceededLimit = false;
			while (true)
			{
				int count = input.read(buffer);
				if (count == -1)
					break;
				int remaining = MAXIMUM_RETAINED_OUTPUT_BYTES - retained.size();
				int retainedCount = Math.min(count, Math.max(remaining, 0));
				retained.write(buffer, 0, retainedCount);
				exceededLimit |= retainedCount != count;
			}
			return new ProcessOutput(retained.toByteArray(), exceededLimit);
		}
	}

	/**
	 * Gives the program that a command of a thread with an open choice starts.
	 */
	@FunctionalInterface
	private interface ProgramSource
	{
		/**
		 * Returns the program.
		 *
		 * @return the program's path
		 * @throws IOException if the thread may start no Git program
		 */
		String command() throws IOException;
	}

	/**
	 * A thread's open choice of the Git program that {@link Git#useProgram(Path)} or
	 * {@link Git#refuseProgram(String)} made.
	 */
	@FunctionalInterface
	public interface ProgramChoice extends AutoCloseable
	{
		/**
		 * Restores the closing thread's choice to what it was before this one was opened. Close choices on the thread
		 * that opened them, the last opened first. Threads that inherited this choice keep it.
		 */
		@Override
		void close();
	}

	/**
	 * The result of a Git command that may fail.
	 *
	 * @param status the exit status
	 * @param output the standard output and standard error, together
	 */
	public record Outcome(int status, String output)
	{
	}

	/**
	 * Holds the bounded in-memory portion of one completed process output stream.
	 *
	 * @param bytes the retained leading bytes
	 * @param exceededLimit indicates whether additional output was discarded
	 */
	private record ProcessOutput(byte[] bytes, boolean exceededLimit)
	{
	}
}
