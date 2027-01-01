package com.holdmyspot.cat.common.git;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.CodeLoadingVariables;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ProcessBuilder.Redirect;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Runs Git commands for one repository. Each command starts the {@code git} that the system finds on {@code PATH}, or
 * the program that {@link #useProgram(Path)} chose for the thread that runs the command.
 * <p>
 * A command runs no program that the repository names, so that code which can write the repository cannot have a
 * program run wherever this class runs Git. No hook runs, whether a hooks folder holds it or configuration defines it,
 * the system's and the user's included. The programs that the repository's configuration names to watch, filter, merge
 * or convert files or to maintain the repository do not run either; filters that the system's or the user's
 * configuration names still run. A command cannot reach a remote, so one that needs an object that the repository lacks
 * fails.
 * <p>
 * A command uses the repository of its folder: it does not inherit a variable with which Git takes a repository, a part
 * of one or a configuration file from elsewhere, such as {@code GIT_DIR}, {@code GIT_WORK_TREE},
 * {@code GIT_INDEX_FILE} or {@code GIT_CONFIG}. A caller names another index file with {@link #lines(Path, String...)}.
 * <p>
 * Only these subcommands run: {@code add}, {@code cat-file}, {@code check-ignore}, {@code checkout}, {@code clone},
 * {@code commit-tree}, {@code config}, {@code diff}, {@code hash-object}, {@code init}, {@code ls-files},
 * {@code ls-tree}, {@code read-tree}, {@code reset}, {@code rev-list}, {@code rev-parse}, {@code show}, {@code status},
 * {@code update-index}, {@code update-ref}, {@code worktree} and {@code write-tree}. Before the subcommand, only these
 * words are accepted: {@code --literal-pathspecs} and {@code -c index.threads=false} by {@code ls-files};
 * {@code -c core.commitGraph=false} by {@code rev-list} and {@code rev-parse}; {@code --git-dir=} by those three, and
 * {@code --git-dir=.git} by {@code cat-file}, {@code hash-object} and {@code ls-tree}; {@code --work-tree=.} by these
 * six; and {@code --no-replace-objects} by these six except {@code hash-object}. After the subcommand and before
 * {@code --}, each accepts only the options that CAT passes to it, each written in full; the failure for another option
 * names the accepted ones. A {@code config} names a variable, not a command such as {@code edit}. A {@code worktree}
 * command is {@code add} with {@code --no-checkout}, {@code list}, {@code prune} or {@code remove} with
 * {@code --force}. An {@code init} passes no folder and no existing separate Git folder. It is refused in a folder
 * whose {@code .git} exists without a {@code HEAD}, such as in a linked work tree, and with {@code --bare} in one that
 * holds {@code config} or {@code commondir} without a {@code HEAD}. Any other command fails before Git starts.
 * <p>
 * {@code commit} does not run, because Git runs further commands after it that the repository's state selects;
 * {@code write-tree}, {@code commit-tree} and {@code update-ref} record a commit. No command opens an editor or signs
 * a commit. A {@code show} prints a commit in Git's "medium" format, whatever format the configuration sets, and checks
 * no signature, and neither it nor a {@code diff} converts a file's content for display. A {@code clone} reads only a
 * repository in a local folder.
 * <p>
 * Before a command that can run a hook, Git lists the hooks that configuration defines, and before one that reads file
 * content, the filters of the repository. The command fails if configuration defines a hook whose name holds {@code =},
 * or the repository sets a filter whose name holds it. A hook or filter that another process configures after its
 * listing is not covered.
 * <p>
 * No command enters a submodule, so that no program that a submodule's configuration names runs. {@code status} and
 * {@code diff} report a changed submodule commit, but not the uncommitted changes inside a submodule, and {@code add}
 * leaves each submodule that the index records unchanged in the index.
 * <p>
 * As Git does, {@code status} and {@code diff} leave out the changed commit of an ignored submodule: one whose
 * {@code submodule.<name>.ignore} setting, in the configuration or else in {@code .gitmodules}, is {@code all}, or, if
 * neither sets it, any submodule when {@code diff.ignoreSubmodules} is {@code all}. A {@code diff} reports such a
 * commit all the same if it names a revision other than {@code HEAD}, or a path without {@code --} before it. A
 * {@code diff} also reports a staged removal of an ignored submodule.
 * <p>
 * Commands of an object that {@link #inCatRepository(Path, Map, ExecutableFiles.ProcessLauncher)} creates run as given.
 */
public final class Git
{
	private static final int MAXIMUM_RETAINED_OUTPUT_BYTES = 64 * 1024 * 1024;
	/**
	 * The environment variable through which {@link #passProgramTo(Map)} gives a CAT program that this process starts
	 * the absolute path of the chosen Git program, which {@link #usePassedProgram(Map)} reads. A process that holds no
	 * choice leaves it unset.
	 */
	private static final String PROGRAM_VARIABLE = "CAT_GIT_PROGRAM";
	/**
	 * The program that {@link #useProgram(Path)} chose for the current thread, which each {@code Git} object starts when
	 * that thread runs a command, or null to start the {@code git} that the system finds on {@code PATH}. A new thread
	 * holds the choice that its creating thread held when it created it.
	 */
	private static final InheritableThreadLocal<Path> PROGRAM = new InheritableThreadLocal<>();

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
		Path previous = PROGRAM.get();
		PROGRAM.set(program);
		return () -> PROGRAM.set(previous);
	}

	/**
	 * Returns the Git program that the calling thread starts.
	 *
	 * @return the absolute path that {@link #useProgram(Path)} chose, or {@code git}, which the system finds on
	 *   {@code PATH}, if the thread holds no choice
	 */
	public static String program()
	{
		return Objects.toString(PROGRAM.get(), "git");
	}

	/**
	 * Prepares the environment of a CAT program that this process starts, so that the program can start the calling
	 * thread's Git program by calling {@link #usePassedProgram(Map)}. If the thread holds no choice, a choice that the
	 * environment already passes is removed.
	 *
	 * @param environment the environment that the started program receives, which this method changes
	 * @throws NullPointerException if {@code environment} is null
	 */
	public static void passProgramTo(Map<String, String> environment)
	{
		requireThat(environment, "environment").isNotNull();
		Path chosen = PROGRAM.get();
		if (chosen == null)
			environment.remove(PROGRAM_VARIABLE);
		else
			environment.put(PROGRAM_VARIABLE, chosen.toString());
	}

	/**
	 * Chooses, as {@link #useProgram(Path)} does, the Git program that the process that started this one passed to it
	 * with {@link #passProgramTo(Map)}.
	 *
	 * @param environment this process's environment
	 * @return the choice, whose closing changes nothing if the environment passes no program
	 * @throws NullPointerException     if {@code environment} is null
	 * @throws IllegalArgumentException if the passed program is not an absolute path
	 */
	public static ProgramChoice usePassedProgram(Map<String, String> environment)
	{
		requireThat(environment, "environment").isNotNull();
		String program = environment.get(PROGRAM_VARIABLE);
		if (program == null)
		{
			return () ->
			{
			};
		}
		return useProgram(Path.of(program));
	}

	/**
	 * Creates a Git access object for a repository that CAT created and that only CAT has written. Its commands run as
	 * given, so they run the programs and hooks that the repository's configuration names.
	 *
	 * @param repository  the repository directory
	 * @param environment the complete environment for each Git process
	 * @param launcher    starts each Git process
	 * @return Git for the repository
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Git inCatRepository(Path repository, Map<String, String> environment,
		ExecutableFiles.ProcessLauncher launcher)
	{
		requireThat(repository, "repository").isNotNull();
		return new Git(repository, environment, true, false, launcher);
	}

	/**
	 * Creates a Git access object for a process that has a complete environment of its own. Its commands find Git on the
	 * {@code PATH} of that environment rather than of this process, and run no program that the repository names.
	 *
	 * @param repository  the repository directory
	 * @param environment the complete environment for each Git process
	 * @param launcher    starts each Git process
	 * @return Git for the repository
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Git onEnvironmentPath(Path repository, Map<String, String> environment,
		ExecutableFiles.ProcessLauncher launcher)
	{
		requireThat(repository, "repository").isNotNull();
		requireThat(launcher, "launcher").isNotNull();
		return new Git(repository, environment, builder ->
		{
			// ProcessBuilder would search this process's PATH for the program, not the PATH that Git runs with
			List<String> command = builder.command();
			command.set(0, Platform.current().findProgram(command.getFirst(), builder.environment()));
			return launcher.start(builder);
		});
	}

	private final Path repository;
	private final Map<String, String> environment;
	/**
	 * Indicates whether each command is kept from running a program that the repository names.
	 */
	private final boolean blocksRepositoryPrograms;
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
		this(repository, null, false, true, CodeLoadingVariables::start);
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
		this(repository, null, false, true, launcher);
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
		this(repository, environment, true, true, launcher);
	}

	/**
	 * Creates a Git access object.
	 *
	 * @param repository the repository directory
	 * @param environment the complete environment, or null to inherit
	 * @param isolateEnvironment whether to clear inherited values
	 * @param blocksRepositoryPrograms indicates whether to keep commands from running programs that the repository names
	 * @param launcher starts Git
	 */
	private Git(Path repository, Map<String, String> environment, boolean isolateEnvironment,
		boolean blocksRepositoryPrograms, ExecutableFiles.ProcessLauncher launcher)
	{
		requireThat(launcher, "launcher").isNotNull();
		this.repository = repository;
		if (isolateEnvironment)
			this.environment = Map.copyOf(environment);
		else
			this.environment = null;
		this.blocksRepositoryPrograms = blocksRepositoryPrograms;
		this.launcher = launcher;
	}

	/**
	 * Runs Git and returns its standard-output lines.
	 *
	 * @param arguments the Git subcommand and arguments
	 * @return Git's standard-output lines
	 * @throws UnsupportedOperationException if this object keeps the repository's programs from running and the command
	 *                                       is not one that this class runs then
	 * @throws IOException                   if Git cannot run or rejects the request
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
	 * @throws UnsupportedOperationException if this object keeps the repository's programs from running and the command
	 *                                       is not one that this class runs then
	 * @throws IOException                   if Git cannot run or rejects the request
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
	 * @throws UnsupportedOperationException if this object keeps the repository's programs from running and the command
	 *                                       is not one that this class runs then
	 * @throws IOException                   if Git cannot run or rejects the request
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
	 * @throws UnsupportedOperationException if this object keeps the repository's programs from running and the command
	 *                                       is not one that this class runs then
	 * @throws IOException                   if Git cannot run or rejects the request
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
		RawOutcome outcome = runApart(environment, arguments);
		if (outcome.status() != 0)
		{
			// Git explains some failures on stdout, such as a command with nothing to do
			throw new IOException("Git command failed: git " + String.join(" ", arguments) + ": " +
				new String(outcome.stdout(), UTF_8) + outcome.stderr());
		}
		return outcome.stdout();
	}

	/**
	 * Runs Git and reads its standard output and standard error apart, without treating a nonzero status as a failure.
	 *
	 * @param environment variable values that override this process's environment
	 * @param arguments   the Git subcommand and arguments
	 * @return Git's exit status, standard output and standard error, the latter cut at the maximum retained size
	 * @throws IOException if Git cannot run, its standard output exceeds the supported size, or the wait is interrupted
	 */
	private RawOutcome runApart(Map<String, String> environment, String... arguments) throws IOException
	{
		try (ExecutorService stderrReader = Executors.newVirtualThreadPerTaskExecutor();
			Process process = start(environment, false, arguments))
		{
			// Read the two pipes at once, so that Git cannot block on a full one. Stderr stays apart, so that a warning
			// there does not become part of the returned output.
			Future<ProcessOutput> stderr = stderrReader.submit(() -> readBoundedOutput(process.getErrorStream()));
			ProcessOutput output = readBoundedOutput(process.getInputStream());
			if (output.exceededLimit())
			{
				throw new IOException("Git command output exceeds the maximum supported size of " +
					MAXIMUM_RETAINED_OUTPUT_BYTES + " bytes; reduce the selected paths");
			}
			int status = waitFor(process);
			return new RawOutcome(status, output.bytes(), awaitText(stderr));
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
	 * @throws UnsupportedOperationException if this object keeps the repository's programs from running and the command
	 *                                       is not one that this class runs then
	 * @throws IOException                   if Git cannot start or the wait is interrupted
	 */
	public int status(String... arguments) throws IOException
	{
		try (Process process = start(Map.of(), true, arguments))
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
	 * @throws NullPointerException          if {@code arguments} is null
	 * @throws UnsupportedOperationException if this object keeps the repository's programs from running and the command
	 *                                       is not one that this class runs then
	 * @throws IOException                   if Git cannot start, its output exceeds the supported size, or the wait is
	 *                                       interrupted
	 */
	public Outcome outcome(String... arguments) throws IOException
	{
		requireThat(arguments, "arguments").isNotNull();
		try (Process process = start(Map.of("LC_ALL", "C"), true, arguments))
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
	 * Runs Git and gives each line of its standard output to a consumer as Git writes it, so that output of any size
	 * takes a bounded amount of memory. Git's standard error is discarded, and a nonzero status is not a failure.
	 *
	 * @param consumer  receives each line that a line feed ends, without the line feed, as UTF-8 text
	 * @param arguments the Git subcommand and arguments
	 * @return Git's exit status
	 * @throws NullPointerException          if any argument is null
	 * @throws UnsupportedOperationException if this object keeps the repository's programs from running and the command
	 *                                       is not one that this class runs then
	 * @throws IOException                   if Git cannot start, a line is longer than 64 KiB, the consumer fails, or the
	 *                                       wait is interrupted
	 */
	public int forEachLine(OutputConsumer consumer, String... arguments) throws IOException
	{
		return forEachRecord((byte) '\n', consumer, arguments);
	}

	/**
	 * Runs Git and gives each part of its standard output that a NUL byte ends to a consumer, as
	 * {@link #forEachLine(OutputConsumer, String...)} does for lines. Commands with a {@code -z} option write such
	 * output.
	 *
	 * @param consumer  receives each part without its NUL byte, as UTF-8 text
	 * @param arguments the Git subcommand and arguments
	 * @return Git's exit status
	 * @throws NullPointerException          if any argument is null
	 * @throws UnsupportedOperationException if this object keeps the repository's programs from running and the command
	 *                                       is not one that this class runs then
	 * @throws IOException                   if Git cannot start, a part is longer than 64 KiB, the consumer fails, or the
	 *                                       wait is interrupted
	 */
	public int forEachNulRecord(OutputConsumer consumer, String... arguments) throws IOException
	{
		return forEachRecord((byte) 0, consumer, arguments);
	}

	/**
	 * Runs Git and gives each record of its standard output to a consumer.
	 *
	 * @param terminator the byte that ends each record
	 * @param consumer   receives each record
	 * @param arguments  the Git subcommand and arguments
	 * @return Git's exit status
	 * @throws NullPointerException          if any argument is null
	 * @throws UnsupportedOperationException if this object keeps the repository's programs from running and the command
	 *                                       is not one that this class runs then
	 * @throws IOException                   if Git cannot start, a record is too long, the consumer fails, or the wait
	 *                                       is interrupted
	 */
	private int forEachRecord(byte terminator, OutputConsumer consumer, String... arguments) throws IOException
	{
		requireThat(consumer, "consumer").isNotNull();
		requireThat(arguments, "arguments").isNotNull();
		ProcessBuilder builder = prepare(Map.of(), false, arguments).redirectError(Redirect.DISCARD);
		try (Process process = launcher.start(builder))
		{
			try (InputStream output = process.getInputStream())
			{
				RepositoryPrograms.splitRecords(output, terminator, record -> consumer.accept(new String(record, UTF_8)));
			}
			return waitFor(process);
		}
	}

	/**
	 * Runs Git and returns its exit status, standard output and standard error, without treating a nonzero status as a
	 * failure.
	 * <p>
	 * Use this for a command whose nonzero status can be an answer, such as {@code git config --get}, where status 1
	 * with no message means that the entry is unset.
	 *
	 * @param arguments the Git subcommand and arguments
	 * @return Git's exit status and output, with standard error cut at the maximum retained size
	 * @throws NullPointerException          if {@code arguments} is null
	 * @throws UnsupportedOperationException if this object keeps the repository's programs from running and the command
	 *                                       is not one that this class runs then
	 * @throws IOException                   if Git cannot start, its standard output exceeds the supported size, or the
	 *                                       wait is interrupted
	 */
	public SplitOutcome splitOutcome(String... arguments) throws IOException
	{
		requireThat(arguments, "arguments").isNotNull();
		RawOutcome outcome = runApart(Map.of(), arguments);
		return new SplitOutcome(outcome.status(), new String(outcome.stdout(), UTF_8), outcome.stderr());
	}

	/**
	 * Runs Git with the supplied environment overrides.
	 *
	 * @param environment  variable values that override this process's environment
	 * @param mergesStderr {@code true} if the process delivers its stderr with its stdout, or {@code false} if it
	 *   delivers the two apart
	 * @param arguments    the Git subcommand and arguments
	 * @return the started process
	 * @throws UnsupportedOperationException if this object keeps the repository's programs from running and the command
	 *                                       is not one that this class runs then
	 * @throws IOException                   if Git cannot start
	 */
	private Process start(Map<String, String> environment, boolean mergesStderr, String... arguments) throws IOException
	{
		return launcher.start(prepare(environment, mergesStderr, arguments));
	}

	/**
	 * Configures a Git command.
	 *
	 * @param environment  variable values that override this process's environment
	 * @param mergesStderr {@code true} if the process delivers its stderr with its stdout, or {@code false} if it
	 *   delivers the two apart
	 * @param arguments    the Git subcommand and arguments
	 * @return the command
	 * @throws IOException if the repository cannot be inspected or configures a program that a command line cannot turn
	 *                     off
	 */
	private ProcessBuilder prepare(Map<String, String> environment, boolean mergesStderr, String... arguments)
		throws IOException
	{
		List<String> command = new ArrayList<>(arguments.length + 1);
		command.add(program());
		command.addAll(List.of(arguments));
		ProcessBuilder builder = new ProcessBuilder(command).directory(repository.toFile()).
			redirectErrorStream(mergesStderr);
		if (this.environment != null)
		{
			builder.environment().clear();
			builder.environment().putAll(this.environment);
		}
		// Before the command's own variables, so that a caller can still name an index file
		if (blocksRepositoryPrograms)
			RepositoryPrograms.removeRepositoryLocalVariables(builder.environment());
		if (this.environment == null)
			builder.environment().putAll(environment);

		if (blocksRepositoryPrograms)
			RepositoryPrograms.block(builder, launcher);
		return builder;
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
	 * Waits for the reading of a process output to end.
	 *
	 * @param reading the reading in progress
	 * @return the text that was read, cut at the maximum retained size
	 * @throws IOException if the output cannot be read or the wait is interrupted
	 */
	private String awaitText(Future<ProcessOutput> reading) throws IOException
	{
		try
		{
			return new String(reading.get().bytes(), UTF_8);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while running Git", e);
		}
		catch (ExecutionException e)
		{
			throw new IOException("Unable to read Git's error output", e.getCause());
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
	 * A thread's open choice of the Git program that {@link Git#useProgram(Path)} made.
	 */
	@FunctionalInterface
	public interface ProgramChoice extends AutoCloseable
	{
		/**
		 * Restores the closing thread's choice to what it was before {@link Git#useProgram(Path)} opened this one. Close
		 * choices on the thread that opened them, the last opened first. Threads that inherited this choice keep it.
		 */
		@Override
		void close();
	}

	/**
	 * Receives the records of a Git command's standard output.
	 */
	@FunctionalInterface
	public interface OutputConsumer
	{
		/**
		 * Receives one record.
		 *
		 * @param record the record, without the byte that ends it
		 * @throws IOException if the record cannot be handled
		 */
		void accept(String record) throws IOException;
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
	 * The result of a Git command that may fail, with its two output streams apart.
	 *
	 * @param status the exit status
	 * @param stdout the standard output
	 * @param stderr the standard error, cut at the maximum retained size
	 */
	public record SplitOutcome(int status, String stdout, String stderr)
	{
	}

	/**
	 * The result of one completed Git process, with its standard output as Git wrote it.
	 *
	 * @param status the exit status
	 * @param stdout the standard output
	 * @param stderr the standard error, cut at the maximum retained size
	 */
	private record RawOutcome(int status, byte[] stdout, String stderr)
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
