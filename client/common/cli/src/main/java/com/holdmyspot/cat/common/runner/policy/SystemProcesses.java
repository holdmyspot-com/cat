package com.holdmyspot.cat.common.runner.policy;

import com.holdmyspot.cat.common.MacosProcessEnvironment;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.WindowsCommandLine;
import com.holdmyspot.cat.common.WindowsProcessCommandLine;
import com.holdmyspot.cat.common.secrets.HarnessProcessesSecrets;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The running processes that the operating system reports.
 * <p>
 * On Linux, {@link ProcessHandle.Info#arguments()} reports no arguments for a process whose command line exceeds one
 * memory page (4 KiB), such as a harness started with long inline settings. The arguments of a Linux process
 * therefore come from its {@code cmdline} file in the process folder; a process whose file cannot be read reports
 * none, and every reader that needs them refuses. macOS reports every argument through {@link ProcessHandle}.
 * Windows reports none through {@link ProcessHandle}, so the arguments of a Windows process come from the command
 * line that Windows holds for it, split as the program that started it reads it; a process whose command line
 * Windows does not let the caller read reports none, and every reader that needs them refuses.
 * <p>
 * The {@link ProcessDescription#start() start} of a Linux process comes from the process folder too: the boot's
 * identifier from {@code sys/kernel/random/boot_id}, and the clock ticks since the boot from field 22 of
 * {@code <pid>/stat}. A process whose files cannot be read reports no start. Elsewhere the start comes from
 * {@link ProcessHandle.Info#startInstant()}.
 */
final class SystemProcesses implements HarnessProcesses
{
	static
	{
		// Only Linux has a process folder
		HarnessProcessesSecrets.setHarnessProcessesAccess(processFolder -> new SystemProcesses(processFolder,
			Platform.LINUX_X64));
	}

	/**
	 * The field of {@code <pid>/stat} that holds the clock ticks between the boot and the process's start, counted
	 * from 1.
	 */
	private static final int START_TICKS_FIELD = 22;
	/**
	 * The field of {@code <pid>/stat} that follows the parenthesized program name, counted from 1.
	 */
	private static final int FIRST_FIELD_AFTER_NAME = 3;
	/**
	 * Linux's process folder, which holds the {@code <pid>/cmdline} and {@code <pid>/stat} files and the boot's
	 * identifier, or null to take the arguments and the start from {@link ProcessHandle}.
	 */
	private final Path processFolder;
	/**
	 * The operating system that reports the processes.
	 */
	private final Platform platform;

	/**
	 * Creates the processes of this computer's operating system.
	 *
	 * @return the processes
	 */
	static SystemProcesses current()
	{
		Path processFolder = null;
		if (Platform.current().isLinux())
			processFolder = Path.of("/proc");
		return new SystemProcesses(processFolder, Platform.current());
	}

	/**
	 * Creates processes.
	 *
	 * @param processFolder Linux's process folder, or null to take the arguments and the start of each process from
	 *                      {@link ProcessHandle}
	 * @param platform      the operating system that reports the processes
	 */
	private SystemProcesses(Path processFolder, Platform platform)
	{
		this.processFolder = processFolder;
		this.platform = platform;
	}

	@Override
	public Optional<ProcessDescription> find(long processId)
	{
		return ProcessHandle.of(processId).
			filter(ProcessHandle::isAlive).
			map(this::describe);
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Linux reports the environment in the file {@code environ} of the process folder, and macOS through
	 * {@link MacosProcessEnvironment}. Both hold the environment that the process started with, from which removing a
	 * variable inside the process does not remove it. Windows reports none: the environment that it holds for a
	 * process is the one that the process has now, which may no longer have a variable that the process started with
	 * and then removed.
	 */
	@Override
	public Optional<Map<String, String>> startingEnvironment(long processId, Set<String> names)
	{
		requireThat(names, "names").isNotNull();
		if (processFolder != null)
			return linuxStartingEnvironment(processId, names);
		if (platform.isMacos())
		{
			try
			{
				return MacosProcessEnvironment.read(processId, names);
			}
			catch (IOException _)
			{
				// The kernel cannot be asked, so the environment is unknown
				return Optional.empty();
			}
		}
		return Optional.empty();
	}

	/**
	 * Returns some variables of the environment that a Linux process started with, from the file {@code environ} of
	 * the process folder.
	 *
	 * @param processId the process ID
	 * @param names     the names of the variables
	 * @return the value of each named variable that the environment sets, or empty if the file cannot be read
	 */
	private Optional<Map<String, String>> linuxStartingEnvironment(long processId, Set<String> names)
	{
		byte[] environment;
		try
		{
			environment = Files.readAllBytes(processFolder.resolve(String.valueOf(processId)).resolve("environ"));
		}
		catch (IOException _)
		{
			// The process ended, or the system hides its environment
			return Optional.empty();
		}
		// A process that has ended but not been reaped yet has an empty environment
		if (environment.length == 0)
			return Optional.empty();
		Map<String, String> variables = new HashMap<>();
		// Each variable is its name, an equals sign and its value, and ends with a NUL
		for (String variable : new String(environment, StandardCharsets.UTF_8).split("\0"))
		{
			int equals = variable.indexOf('=');
			if (equals > 0 && names.contains(variable.substring(0, equals)))
				variables.putIfAbsent(variable.substring(0, equals), variable.substring(equals + 1));
		}
		return Optional.of(Map.copyOf(variables));
	}

	/**
	 * Returns the processes that started a process, the nearest first.
	 *
	 * @param process the process
	 * @return the ancestors of {@code process}, starting with its parent
	 */
	List<ProcessDescription> ancestryOf(ProcessHandle process)
	{
		List<ProcessDescription> ancestors = new ArrayList<>();
		Optional<ProcessHandle> parent = process.parent();
		while (parent.isPresent())
		{
			ProcessHandle handle = parent.get();
			ancestors.add(describe(handle));
			parent = handle.parent();
		}
		return ancestors;
	}

	/**
	 * Returns what the operating system reports about a process.
	 *
	 * @param handle the process
	 * @return the process's description
	 */
	private ProcessDescription describe(ProcessHandle handle)
	{
		ProcessHandle.Info info = handle.info();
		Optional<CommandLine> commandLine = commandLine(handle);
		Optional<String> argumentZero = commandLine.map(CommandLine::argumentZero);
		Optional<List<String>> arguments = commandLine.map(CommandLine::arguments);
		if (processFolder == null && !platform.isWindows())
			arguments = info.arguments().map(List::of);
		return new ProcessDescription(handle.pid(), start(handle, info), info.command(), argumentZero, arguments);
	}

	/**
	 * Returns the start of a process.
	 *
	 * @param handle the process
	 * @param info   what {@link ProcessHandle} reports about it
	 * @return the start, or empty if the system does not report it
	 */
	private Optional<String> start(ProcessHandle handle, ProcessHandle.Info info)
	{
		if (processFolder == null)
			return info.startInstant().map(instant -> String.valueOf(instant.toEpochMilli()));
		String boot;
		String status;
		try
		{
			boot = Files.readString(processFolder.resolve("sys/kernel/random/boot_id"), StandardCharsets.US_ASCII);
			status = Files.readString(processFolder.resolve(String.valueOf(handle.pid())).resolve("stat"),
				StandardCharsets.UTF_8);
		}
		catch (IOException _)
		{
			// The process ended, or the system hides its files
			return Optional.empty();
		}
		return linuxStart(boot, status);
	}

	/**
	 * Returns the start of a Linux process from what the kernel reports.
	 *
	 * @param boot   the content of {@code sys/kernel/random/boot_id}: the boot's identifier, a UUID
	 * @param status the content of the process's {@code stat} file
	 * @return the boot's identifier without hyphens, the letter {@code t}, and the clock ticks between the boot and
	 *   the process's start; or empty if either content has another form
	 */
	private static Optional<String> linuxStart(String boot, String status)
	{
		String bootId = boot.strip().replace("-", "");
		if (!bootId.matches("[0-9a-f]{32}"))
			return Optional.empty();
		// The program's name, in parentheses, may itself hold spaces and parentheses
		int nameEnd = status.lastIndexOf(')');
		if (nameEnd < 0)
			return Optional.empty();
		String[] fields = status.substring(nameEnd + 1).strip().split(" ");
		int index = START_TICKS_FIELD - FIRST_FIELD_AFTER_NAME;
		if (fields.length <= index || !fields[index].matches("[0-9]+"))
			return Optional.empty();
		return Optional.of(bootId + "t" + fields[index]);
	}

	/**
	 * Returns the first argument and the arguments after it from a process's command line, as Linux or Windows
	 * reports it.
	 *
	 * @param handle the process
	 * @return the command line, or empty if the system does not report it
	 */
	private Optional<CommandLine> commandLine(ProcessHandle handle)
	{
		if (platform.isWindows())
			return windowsCommandLine(handle);
		if (processFolder == null)
			return Optional.empty();
		byte[] commandLine;
		try
		{
			commandLine = Files.readAllBytes(processFolder.resolve(String.valueOf(handle.pid())).
				resolve("cmdline"));
		}
		catch (IOException _)
		{
			// The process ended, or the system hides its command line
			return Optional.empty();
		}
		// A process that has ended but not been reaped yet has an empty command line
		if (commandLine.length == 0)
			return Optional.empty();
		// Each argument, the program's included, ends with a NUL
		int end = commandLine.length;
		if (commandLine[end - 1] == 0)
			--end;
		String[] words = new String(commandLine, 0, end, StandardCharsets.UTF_8).split("\0", -1);
		return Optional.of(new CommandLine(words[0], List.of(words).subList(1, words.length)));
	}

	/**
	 * Returns the first argument and the arguments after it from the command line that Windows holds for a process.
	 *
	 * @param handle the process
	 * @return the command line, or empty if Windows does not let the caller read it
	 */
	private static Optional<CommandLine> windowsCommandLine(ProcessHandle handle)
	{
		Optional<String> line;
		try
		{
			line = WindowsProcessCommandLine.read(handle.pid());
		}
		catch (IOException _)
		{
			// Windows cannot be asked, so no reader can rely on the process's arguments
			return Optional.empty();
		}
		if (line.isEmpty())
			return Optional.empty();
		List<String> words = WindowsCommandLine.split(line.get());
		if (words.isEmpty())
			return Optional.empty();
		return Optional.of(new CommandLine(words.getFirst(), words.subList(1, words.size())));
	}

	private record CommandLine(String argumentZero, List<String> arguments)
	{
	}
}
