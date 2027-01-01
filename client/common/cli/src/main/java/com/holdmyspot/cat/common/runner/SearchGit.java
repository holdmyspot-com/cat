package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.git.Git;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs the Git commands of one search of a session project's repository. The search reads a limited number of entries
 * from all of them together, and a failure is reported without anything that Git printed, which the session's
 * repository decides.
 * <p>
 * When the search's time ends before a command does, CAT stops the command's Git process and that process's
 * descendants, and closes its output, so that a process that Git started cannot keep the search waiting by holding the
 * output open. On Linux and macOS, a process that Git started is no longer its descendant once Git has exited. CAT does
 * not stop such a process, and the search can wait until that process ends.
 */
final class SearchGit
{
	private final Path project;
	private final Path emptyHome;
	private final Map<String, String> environment;
	private final ExecutableFiles executables;
	private final SearchDeadline deadline;
	private final int maximumEntries;
	private int listedEntries;

	/**
	 * Creates the access.
	 *
	 * @param project        the session's project folder
	 * @param emptyHome      an empty folder outside every folder that a session can write, in which Git reads a
	 *                       configuration file without finding the repository that the file belongs to
	 * @param environment    the environment of each Git process, which keeps Git from reading any configuration other
	 *                       than that of the repository
	 * @param executables    starts Git
	 * @param deadline       the time by which the search must end
	 * @param maximumEntries the most entries that the search reads from what Git lists
	 */
	SearchGit(Path project, Path emptyHome, Map<String, String> environment, ExecutableFiles executables,
		SearchDeadline deadline, int maximumEntries)
	{
		this.project = project;
		this.emptyHome = emptyHome;
		this.environment = environment;
		this.executables = executables;
		this.deadline = deadline;
		this.maximumEntries = maximumEntries;
	}

	/**
	 * Runs a command on the project and gives each line of its standard output to a consumer.
	 *
	 * @param task      what the command does, which completes "CAT asked Git to "
	 * @param consumer  receives each line
	 * @param arguments the Git subcommand and arguments
	 * @throws SearchRefusal if Git does not succeed, the consumer refuses a line, or the search's time or entries end
	 * @throws IOException   if the consumer cannot search for another reason, or ends the search
	 */
	void forEachLine(String task, Git.OutputConsumer consumer, List<String> arguments) throws IOException
	{
		run(task, project, git -> git.forEachLine(limit(consumer), arguments.toArray(String[]::new)));
	}

	/**
	 * Runs a command on the project and gives each part of its standard output that a NUL byte ends to a consumer.
	 *
	 * @param task      what the command does, which completes "CAT asked Git to "
	 * @param consumer  receives each part
	 * @param arguments the Git subcommand and arguments
	 * @throws SearchRefusal if Git does not succeed, the consumer refuses a part, or the search's time or entries end
	 * @throws IOException   if the consumer cannot search for another reason, or ends the search
	 */
	void forEachNulRecord(String task, Git.OutputConsumer consumer, List<String> arguments) throws IOException
	{
		run(task, project, git -> git.forEachNulRecord(limit(consumer), arguments.toArray(String[]::new)));
	}

	/**
	 * Gives the name of each setting that a configuration file holds to a consumer. The files that the file includes are
	 * not read, and neither is the repository that the file belongs to.
	 *
	 * @param file     the absolute path of the configuration file
	 * @param consumer receives each name, with its section and variable in lower case
	 * @throws SearchRefusal if Git does not succeed, the consumer refuses a name, or the search's time or entries end
	 * @throws IOException   if the consumer cannot search for another reason
	 */
	void forEachSettingName(Path file, Git.OutputConsumer consumer) throws IOException
	{
		run("list the settings of " + file, emptyHome, git -> git.forEachNulRecord(limit(consumer), "config", "--file",
			file.toString(), "--no-includes", "--name-only", "--list", "-z"));
	}

	/**
	 * Counts the entries that a consumer receives.
	 *
	 * @param consumer receives each entry
	 * @return a consumer that refuses the search once it has read more entries than it may
	 */
	private Git.OutputConsumer limit(Git.OutputConsumer consumer)
	{
		return entry ->
		{
			++listedEntries;
			if (listedEntries > maximumEntries)
			{
				throw new SearchRefusal("the search of the session's repository listed more than " + maximumEntries +
					" entries");
			}
			consumer.accept(entry);
		};
	}

	/**
	 * Runs a command within the search's time.
	 *
	 * @param task      what the command does
	 * @param directory the folder that Git runs in
	 * @param command   runs Git and returns its exit status
	 * @throws SearchRefusal if Git does not succeed or the search's time ends
	 * @throws IOException   if the command's consumer cannot search for another reason, or ends the search
	 */
	private void run(String task, Path directory, Command command) throws IOException
	{
		// The last process that the command started: Git may first inspect the repository with processes of its own
		AtomicReference<Process> last = new AtomicReference<>();
		// Indicates whether the deadline stopped a process, which the clock alone may not yet show
		AtomicBoolean isStoppedByDeadline = new AtomicBoolean();
		AtomicReference<IOException> stopFailure = new AtomicReference<>();
		// Completes once the command ends. The search's time runs until then, not only until Git exits, because a process
		// that Git started can keep its output open
		CompletableFuture<Void> commandEnd = new CompletableFuture<>();
		// One for each process, which completes once the command has ended or the deadline has stopped the process
		List<CompletableFuture<Void>> watches = new ArrayList<>();
		Git git = HarnessProjectRepository.git(directory, environment, builder ->
		{
			Duration remaining = deadline.remaining();
			Process process = executables.run(builder);
			last.set(process);
			watches.add(commandEnd.copy().orTimeout(remaining.toNanos(), TimeUnit.NANOSECONDS).exceptionallyAsync(_ ->
			{
				isStoppedByDeadline.set(true);
				stop(process, stopFailure);
				return null;
			}));
			return process;
		});

		int status = 0;
		boolean failed = false;
		try
		{
			status = command.run(git);
		}
		catch (SearchRefusal | SearchStop e)
		{
			throw e;
		}
		catch (IOException _)
		{
			// The failure's message can hold what Git printed, so it is not kept
			failed = true;
		}
		finally
		{
			commandEnd.complete(null);
			// The search goes on only once the processes that the deadline stopped have ended
			watches.forEach(CompletableFuture::join);
		}
		// A process that the deadline stopped fails its reader, so the time is what to report
		if (isStoppedByDeadline.get())
			throw exceeded(stopFailure.get());
		deadline.remaining();
		if (failed)
			throw describeFailure(task, last.get());
		if (status != 0)
			throw describeStatus(task, status);
	}

	/**
	 * Stops a process and its descendants, and closes the process's output.
	 *
	 * @param process the process
	 * @param failure receives why a process could not be stopped
	 */
	private static void stop(Process process, AtomicReference<IOException> failure)
	{
		try (InputStream _ = process.getInputStream())
		{
			HarnessProcessTermination.terminateForcibly(process, "Git");
		}
		catch (IOException e)
		{
			failure.set(e);
		}
	}

	/**
	 * Describes a search that ran out of time while a command ran.
	 *
	 * @param stopFailure why a process of the command could not be stopped, or null if all of them were
	 * @return the refusal
	 */
	private SearchRefusal exceeded(IOException stopFailure)
	{
		SearchRefusal refusal = deadline.exceeded();
		if (stopFailure == null)
			return refusal;
		return new SearchRefusal(refusal.getMessage() + ", and " + stopFailure.getMessage(), stopFailure);
	}

	/**
	 * Describes a command that could not be run or read.
	 *
	 * @param task    what the command does
	 * @param process the last process that the command started, or null if it started none
	 * @return the refusal
	 */
	private static SearchRefusal describeFailure(String task, Process process)
	{
		if (process == null)
			return new SearchRefusal("CAT could not start Git to " + task);
		boolean exitedWithFailure = !process.isAlive() && process.exitValue() != 0;
		if (exitedWithFailure)
			return describeStatus(task, process.exitValue());
		return new SearchRefusal("CAT could not read Git's answer when it asked Git to " + task);
	}

	/**
	 * Describes a command that Git did not complete.
	 *
	 * @param task   what the command does
	 * @param status Git's exit status
	 * @return the refusal
	 */
	private static SearchRefusal describeStatus(String task, int status)
	{
		return new SearchRefusal("Git exited with status " + status + " when CAT asked it to " + task);
	}

	/**
	 * One Git command.
	 */
	@FunctionalInterface
	private interface Command
	{
		/**
		 * Runs the command.
		 *
		 * @param git runs Git
		 * @return Git's exit status
		 * @throws IOException if Git cannot be run or read
		 */
		int run(Git git) throws IOException;
	}
}
