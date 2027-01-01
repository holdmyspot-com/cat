package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.git.Git;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs the Git commands of one search of a session project's repository. Each Git process is killed when the search's
 * time ends, and a failure is reported without anything that Git printed, which the session's repository decides.
 */
final class SearchGit
{
	private final Path project;
	private final Path sessionFolder;
	private final Map<String, String> parentEnvironment;
	private final ExecutableFiles executables;
	private final SearchDeadline deadline;

	/**
	 * Creates the access.
	 *
	 * @param project           the session's project folder
	 * @param sessionFolder     the session's folder
	 * @param parentEnvironment the environment of the process that resumes the session
	 * @param executables       starts Git
	 * @param deadline          the time by which the search must end
	 */
	SearchGit(Path project, Path sessionFolder, Map<String, String> parentEnvironment, ExecutableFiles executables,
		SearchDeadline deadline)
	{
		this.project = project;
		this.sessionFolder = sessionFolder;
		this.parentEnvironment = parentEnvironment;
		this.executables = executables;
		this.deadline = deadline;
	}

	/**
	 * Runs a command and gives each line of its standard output to a consumer.
	 *
	 * @param task      what the command does, which completes "CAT asked Git to "
	 * @param consumer  receives each line
	 * @param arguments the Git subcommand and arguments
	 * @throws SearchRefusal if Git does not succeed, the consumer refuses a line, or the search's time ends
	 * @throws IOException   if the consumer cannot search for another reason
	 */
	void forEachLine(String task, Git.OutputConsumer consumer, List<String> arguments) throws IOException
	{
		run(task, git -> git.forEachLine(consumer, arguments.toArray(String[]::new)));
	}

	/**
	 * Runs a command and gives each part of its standard output that a NUL byte ends to a consumer.
	 *
	 * @param task      what the command does, which completes "CAT asked Git to "
	 * @param consumer  receives each part
	 * @param arguments the Git subcommand and arguments
	 * @throws SearchRefusal if Git does not succeed, the consumer refuses a part, or the search's time ends
	 * @throws IOException   if the consumer cannot search for another reason
	 */
	void forEachNulRecord(String task, Git.OutputConsumer consumer, List<String> arguments) throws IOException
	{
		run(task, git -> git.forEachNulRecord(consumer, arguments.toArray(String[]::new)));
	}

	/**
	 * Runs a command within the search's time.
	 *
	 * @param task    what the command does
	 * @param command runs Git and returns its exit status
	 * @throws SearchRefusal if Git does not succeed or the search's time ends
	 * @throws IOException   if the session's Git home cannot be created
	 */
	private void run(String task, Command command) throws IOException
	{
		// The last process that the command started: Git may first inspect the repository with processes of its own
		AtomicReference<Process> last = new AtomicReference<>();
		Git git = HarnessProjectRepository.git(project, sessionFolder, parentEnvironment, builder ->
		{
			Duration remaining = deadline.remaining();
			Process process = executables.run(builder);
			last.set(process);
			process.onExit().orTimeout(remaining.toNanos(), TimeUnit.NANOSECONDS).whenComplete((_, failure) ->
			{
				if (failure != null)
					process.destroyForcibly();
			});
			return process;
		});

		int status;
		try
		{
			status = command.run(git);
		}
		catch (SearchRefusal e)
		{
			throw e;
		}
		catch (IOException _)
		{
			// A process that the deadline killed fails its reader, so the time is what to report. The failure's message
			// can hold what Git printed, so it is not kept
			deadline.remaining();
			throw describeFailure(task, last.get());
		}
		deadline.remaining();
		if (status != 0)
			throw describeStatus(task, status);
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
		 * @param git runs Git on the session's project
		 * @return Git's exit status
		 * @throws IOException if Git cannot be run or read
		 */
		int run(Git git) throws IOException;
	}
}
