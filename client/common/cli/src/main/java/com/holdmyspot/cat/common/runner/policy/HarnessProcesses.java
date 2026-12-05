package com.holdmyspot.cat.common.runner.policy;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Finds running harness processes.
 */
@FunctionalInterface
public interface HarnessProcesses
{
	/**
	 * Returns the processes that the operating system reports. On Linux, their arguments come from the process
	 * folder {@code /proc}, because {@link ProcessHandle} reports none for a command line longer than 4 KiB, and so
	 * do their {@link ProcessDescription#start() starts}, because {@link ProcessHandle} derives a start instant that
	 * can differ between the processes that read it.
	 *
	 * @return the processes
	 */
	static HarnessProcesses system()
	{
		return SystemProcesses.current();
	}

	/**
	 * Returns the processes that started a process, the nearest first, as {@link #system()} reports them.
	 *
	 * @param process the process
	 * @return the ancestors of {@code process}, starting with its parent
	 * @throws NullPointerException if {@code process} is null
	 */
	static List<ProcessDescription> ancestorsOf(ProcessHandle process)
	{
		requireThat(process, "process").isNotNull();
		return SystemProcesses.current().ancestryOf(process);
	}

	/**
	 * Returns a running process.
	 *
	 * @param processId the process ID
	 * @return the process, or empty if no process with that ID is running
	 */
	Optional<ProcessDescription> find(long processId);

	/**
	 * Returns some variables of the environment that a process started with. Only the named variables are read out of
	 * it; the others are neither kept nor reported.
	 *
	 * @param processId the process ID
	 * @param names     the names of the variables
	 * @return the value of each named variable that the environment sets, which leaves out a variable that the
	 * 	environment does not set, or empty if the operating system does not report the process's environment, so that
	 * 	whether it sets a named variable is unknown
	 * @throws NullPointerException if {@code names} is null
	 */
	default Optional<Map<String, String>> startingEnvironment(long processId, Set<String> names)
	{
		requireThat(names, "names").isNotNull();
		return Optional.empty();
	}
}
