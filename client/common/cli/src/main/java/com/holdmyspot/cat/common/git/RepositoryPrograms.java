package com.holdmyspot.cat.common.git;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Changes a Git command so that it runs no program that its repository's configuration or hooks name, so that code
 * which can write the repository cannot have a program run wherever the command runs. Filter programs that the system's
 * configuration, the user's configuration or the command's own environment names still run.
 */
final class RepositoryPrograms
{
	/**
	 * The commands that read no object, index or file content and run no hook, which run as given.
	 */
	private static final Set<String> COMMANDS_THAT_START_NOTHING = Set.of("config", "version");
	/**
	 * The scopes, as {@code git config --show-scope} names them, of configuration that does not come from the repository.
	 */
	private static final Set<String> SCOPES_OUTSIDE_REPOSITORY = Set.of("system", "global", "command");
	/**
	 * The variable that has {@code git config} read the file that it names in place of the repository's configuration.
	 */
	private static final String CONFIG_FILE_VARIABLE = "GIT_CONFIG";
	/**
	 * The variables that an inspection of a submodule must not receive: the configuration file variable, and those that
	 * point Git at the repository that holds the submodule.
	 */
	private static final Set<String> SUBMODULE_REMOVED_VARIABLES = Set.of(CONFIG_FILE_VARIABLE, "GIT_DIR",
		"GIT_WORK_TREE", "GIT_COMMON_DIR", "GIT_INDEX_FILE", "GIT_OBJECT_DIRECTORY");
	/**
	 * How {@code git ls-files --stage} starts the entry of a submodule.
	 */
	private static final byte[] SUBMODULE_ENTRY_PREFIX = "160000 ".getBytes(UTF_8);
	/**
	 * The longest record of an inspection's output, which holds one path, one line of a path or one configuration entry.
	 */
	private static final int MAXIMUM_RECORD_BYTES = 64 * 1024;
	private static final int MAXIMUM_ERROR_BYTES = 8 * 1024;

	/**
	 * Changes a Git command so that it runs no program that the repository names. To find the repository's filters, this
	 * method runs Git in the repository and in each of its checked-out submodules.
	 *
	 * @param builder  the command, whose first word is the Git program and whose directory is the repository or a folder
	 *                 in it; this method changes its words and environment
	 * @param launcher starts each Git process that inspects the repository
	 * @throws IOException if the repository cannot be inspected, for example because it has no work tree, or it
	 *                     configures a filter that a command line cannot override
	 */
	static void block(ProcessBuilder builder, ExecutableFiles.ProcessLauncher launcher) throws IOException
	{
		List<String> command = builder.command();
		int subcommandIndex = findSubcommand(command);
		if (subcommandIndex == -1)
			return;
		String subcommand = command.get(subcommandIndex);
		if (COMMANDS_THAT_START_NOTHING.contains(subcommand))
			return;

		List<String> settings = new ArrayList<>(List.of(command.getFirst(),
			"-c", "core.fsmonitor=false",
			"-c", "core.hooksPath=" + emptyHooksFolder(),
			"-c", "maintenance.auto=false",
			"-c", "gc.auto=0",
			// Otherwise a diff shows a changed submodule by running a diff in it, which converts its files with the
			// programs that the submodule names
			"-c", "diff.submodule=short"));
		// "init" reads no object, index or file content, so it fetches nothing and runs no filter, but Git 2.46 and later
		// runs the "reference-transaction" hook during it when ".git" holds no "HEAD"
		if (subcommand.equals("init"))
		{
			settings.addAll(command.subList(1, command.size()));
			builder.command(settings);
			return;
		}

		// A partial clone lacks objects that Git fetches when a command needs them, from a remote whose configuration can
		// name the program that the fetch runs
		builder.environment().put("GIT_NO_LAZY_FETCH", "1");
		builder.environment().put("GIT_ALLOW_PROTOCOL", "");
		boolean readsNoIndex = subcommand.equals("rev-parse") ||
			(subcommand.equals("check-ignore") && command.contains("--no-index"));
		if (readsNoIndex)
			return;

		List<String> filterOverrides = List.of();
		// "ls-files", in the forms that CAT runs it, reads no file content, so it runs no filter
		if (!subcommand.equals("ls-files"))
			filterOverrides = findFilterOverrides(builder, settings, launcher);
		List<String> arguments = new ArrayList<>(command.subList(1, command.size()));
		// "arguments" lacks the program, so the word after the subcommand has the subcommand's index in "command"
		if (subcommand.equals("diff"))
			arguments.add(subcommandIndex, "--no-textconv");

		List<String> replacement = new ArrayList<>(settings);
		replacement.addAll(filterOverrides);
		replacement.addAll(arguments);
		builder.command(replacement);
	}

	/**
	 * Finds the subcommand of a Git command, such as {@code status}.
	 *
	 * @param command the Git program followed by its arguments
	 * @return the index of the first word after the program that is neither an option nor the value of {@code -c} or
	 *   {@code -C}, or -1 if there is none
	 */
	private static int findSubcommand(List<String> command)
	{
		int index = 1;
		while (index < command.size() && command.get(index).startsWith("-"))
		{
			if (command.get(index).equals("-c") || command.get(index).equals("-C"))
				index += 2;
			else
				++index;
		}
		if (index < command.size())
			return index;
		return -1;
	}

	/**
	 * Returns a hooks folder that can hold no hook on this platform.
	 *
	 * @return the value of {@code core.hooksPath}
	 */
	private static String emptyHooksFolder()
	{
		// On Windows, "/dev/null" names a folder on the current drive, which a process could create. No file name there
		// can hold "?".
		if (Platform.current().isWindows())
			return "?";
		return "/dev/null";
	}

	/**
	 * Finds the settings that replace each filter entry that the repository, or one of its checked-out submodules, sets
	 * by the value that the configuration outside the repository gives it, or by no value.
	 *
	 * @param command  the command that will run in the repository
	 * @param settings the Git program and the settings that each inspection runs with
	 * @param launcher starts each Git process
	 * @return the words that override the entries on a Git command line
	 * @throws IOException if a repository cannot be inspected, or it sets a filter that a command line cannot override
	 */
	private static List<String> findFilterOverrides(ProcessBuilder command, List<String> settings,
		ExecutableFiles.ProcessLauncher launcher) throws IOException
	{
		Map<String, String> overrides = new LinkedHashMap<>();
		Set<Path> inspected = new HashSet<>();
		Deque<Path> folders = new ArrayDeque<>();
		Path repository = command.directory().toPath();
		folders.add(repository);
		while (!folders.isEmpty())
		{
			Path folder = folders.remove();
			if (!inspected.add(folder.toRealPath()))
				continue;
			Set<String> removedVariables = SUBMODULE_REMOVED_VARIABLES;
			if (folder.equals(repository))
				removedVariables = Set.of(CONFIG_FILE_VARIABLE);
			addFilterOverrides(inspection(command, settings, folder, removedVariables,
				"config", "--null", "--show-scope", "--get-regexp", "^filter\\..*\\.(clean|smudge|process|required)$"),
				launcher, overrides);
			// The repository's "core.worktree" can move its work tree away from the folder, and Git looks for the
			// submodules in the work tree
			Path workTree = findWorkTree(inspection(command, settings, folder, removedVariables,
				"rev-parse", "--show-toplevel"), launcher);
			folders.addAll(findSubmodules(inspection(command, settings, folder, removedVariables,
				"ls-files", "--stage", "--full-name", "-z", "--", ":/"), workTree, launcher));
		}

		List<String> words = new ArrayList<>(overrides.size() * 2);
		overrides.forEach((key, value) ->
		{
			words.add("-c");
			words.add(key + "=" + value);
		});
		return words;
	}

	/**
	 * Creates a Git command that inspects a folder with the environment of the command that will run.
	 *
	 * @param command          the command that will run
	 * @param settings         the Git program and the settings of each inspection
	 * @param folder           the folder to inspect
	 * @param removedVariables the variables of the command's environment that the inspection does not receive
	 * @param arguments        the inspecting subcommand and its arguments
	 * @return the inspecting command
	 */
	private static ProcessBuilder inspection(ProcessBuilder command, List<String> settings, Path folder,
		Set<String> removedVariables, String... arguments)
	{
		List<String> words = new ArrayList<>(settings);
		words.addAll(List.of(arguments));
		ProcessBuilder builder = new ProcessBuilder(words).directory(folder.toFile());
		builder.environment().clear();
		builder.environment().putAll(command.environment());
		removedVariables.forEach(builder.environment()::remove);
		return builder;
	}

	/**
	 * Adds the overrides of the filter entries that one folder's repository sets.
	 *
	 * @param listing   the command that lists the folder's filter entries with their scopes
	 * @param launcher  starts the command
	 * @param overrides receives the value that replaces each entry, by the entry's name; a name that it already holds
	 *                  keeps its value
	 * @throws IOException if the entries cannot be listed, or a command line cannot override one
	 */
	private static void addFilterOverrides(ProcessBuilder listing, ExecutableFiles.ProcessLauncher launcher,
		Map<String, String> overrides) throws IOException
	{
		FilterEntries entries = new FilterEntries(listing.directory().toPath());
		// Git exits with status 1 when no entry matches
		readRecords(listing, launcher, Set.of(0, 1), (byte) 0, entries);
		for (String name : entries.repositoryNames)
		{
			// Git ends the name of an entry that it takes from the command line at the first "="
			if (name.indexOf('=') != -1)
			{
				throw new IOException("Refusing to run Git in " + listing.directory() + ": its configuration sets " +
					name + ", and a command line cannot override a filter whose name holds \"=\". Rename or remove that " +
					"filter in the repository's configuration.");
			}
			String absentValue = "";
			if (name.endsWith(".required"))
				absentValue = "false";
			overrides.putIfAbsent(name, entries.valuesOutsideRepository.getOrDefault(name, absentValue));
		}
	}

	/**
	 * Finds the work tree of a folder's repository.
	 *
	 * @param inspection the command that prints the work tree's path, followed by a line feed
	 * @param launcher   starts the command
	 * @return the work tree's top-level folder
	 * @throws IOException if Git cannot tell the work tree, for example because the repository has none
	 */
	private static Path findWorkTree(ProcessBuilder inspection, ExecutableFiles.ProcessLauncher launcher)
		throws IOException
	{
		Path folder = inspection.directory().toPath();
		// A path that holds line feeds arrives as several records
		StringJoiner path = new StringJoiner("\n");
		readRecords(inspection, launcher, Set.of(0), (byte) '\n', record -> path.add(decode(record, folder)));
		return Path.of(path.toString());
	}

	/**
	 * Finds the checked-out submodules that a folder's index records.
	 *
	 * @param listing  the command that lists the index entries with their paths relative to the work tree
	 * @param workTree the work tree of the folder's repository
	 * @param launcher starts the command
	 * @return the folder of each checked-out submodule
	 * @throws IOException if the index cannot be listed
	 */
	private static List<Path> findSubmodules(ProcessBuilder listing, Path workTree,
		ExecutableFiles.ProcessLauncher launcher) throws IOException
	{
		Path folder = listing.directory().toPath();
		List<Path> submodules = new ArrayList<>();
		// Each record is "<mode> <object> <stage>\t<path>"
		readRecords(listing, launcher, Set.of(0), (byte) 0, record ->
		{
			int length = SUBMODULE_ENTRY_PREFIX.length;
			if (record.length < length || !Arrays.equals(record, 0, length, SUBMODULE_ENTRY_PREFIX, 0, length))
				return;
			String entry = decode(record, folder);
			Path submodule = workTree.resolve(entry.substring(entry.indexOf('\t') + 1)).normalize();
			// A submodule that is not checked out holds no ".git", and Git starts nothing for it. Git enters a symbolic
			// link that replaces the submodule's folder.
			if (Files.isDirectory(submodule) && Files.exists(submodule.resolve(".git"), NOFOLLOW_LINKS))
				submodules.add(submodule);
		});
		return submodules;
	}

	/**
	 * Runs a Git command that inspects a folder, and gives each record that it prints to a consumer.
	 *
	 * @param inspection      the command
	 * @param launcher        starts the command
	 * @param successStatuses the exit statuses with which the command answers
	 * @param terminator      the byte that ends each record of the command's output
	 * @param consumer        receives each record without its terminator
	 * @throws IOException if the command cannot run or exits with another status, or a record is too long
	 */
	private static void readRecords(ProcessBuilder inspection, ExecutableFiles.ProcessLauncher launcher,
		Set<Integer> successStatuses, byte terminator, RecordConsumer consumer) throws IOException
	{
		try (ExecutorService errorReader = Executors.newVirtualThreadPerTaskExecutor();
			Process process = launcher.start(inspection))
		{
			Future<String> error = errorReader.submit(() -> readError(process.getErrorStream()));
			try (InputStream output = process.getInputStream())
			{
				splitRecords(output, terminator, consumer);
			}
			int status = process.waitFor();
			if (!successStatuses.contains(status))
			{
				throw new IOException("Unable to inspect " + inspection.directory() + " before running Git in it: git " +
					"exited with status " + status + ": " + error.get().strip());
			}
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
	 * Gives each terminated record of a stream to a consumer, holding one record at a time.
	 *
	 * @param input      the stream
	 * @param terminator the byte that ends each record
	 * @param consumer   receives each record without its terminator
	 * @throws IOException if the stream cannot be read, a record is too long, or the consumer fails
	 */
	private static void splitRecords(InputStream input, byte terminator, RecordConsumer consumer) throws IOException
	{
		ByteArrayOutputStream record = new ByteArrayOutputStream();
		byte[] buffer = new byte[8 * 1024];
		int count = input.read(buffer);
		while (count != -1)
		{
			int start = 0;
			for (int i = 0; i < count; ++i)
			{
				if (buffer[i] != terminator)
					continue;
				record.write(buffer, start, i - start);
				consumer.accept(record.toByteArray());
				record.reset();
				start = i + 1;
			}
			record.write(buffer, start, count - start);
			if (record.size() > MAXIMUM_RECORD_BYTES)
			{
				throw new IOException("Git printed a path or configuration entry longer than " + MAXIMUM_RECORD_BYTES +
					" bytes; shorten it in the repository");
			}
			count = input.read(buffer);
		}
	}

	/**
	 * Drains a process's error output, retaining its start for a diagnostic.
	 *
	 * @param input the error output
	 * @return the retained text
	 * @throws IOException if the output cannot be read
	 */
	private static String readError(InputStream input) throws IOException
	{
		try (input)
		{
			String start = new String(input.readNBytes(MAXIMUM_ERROR_BYTES), UTF_8);
			input.transferTo(OutputStream.nullOutputStream());
			return start;
		}
	}

	/**
	 * Decodes a record of an inspection's output.
	 *
	 * @param record the record
	 * @param folder the inspected folder
	 * @return the text
	 * @throws IOException if the record is not UTF-8
	 */
	private static String decode(byte[] record, Path folder) throws IOException
	{
		try
		{
			return UTF_8.newDecoder().decode(ByteBuffer.wrap(record)).toString();
		}
		catch (CharacterCodingException e)
		{
			throw new IOException("Refusing to run Git in " + folder + ": the path of its work tree, a submodule path or " +
				"a filter entry of its Git configuration is not UTF-8", e);
		}
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private RepositoryPrograms()
	{
	}

	/**
	 * Receives the records of an inspection's output.
	 */
	@FunctionalInterface
	private interface RecordConsumer
	{
		/**
		 * Receives one record.
		 *
		 * @param record the record, without its terminator
		 * @throws IOException if the record cannot be handled
		 */
		void accept(byte[] record) throws IOException;
	}

	/**
	 * Collects the filter entries of one folder's listing, which prints the scope of each entry, then the entry's name
	 * and value, joined by a line feed.
	 */
	private static final class FilterEntries implements RecordConsumer
	{
		private final Path folder;
		/**
		 * The names of the entries that the repository sets, in the order listed.
		 */
		private final Set<String> repositoryNames = new LinkedHashSet<>();
		/**
		 * The value of each entry that configuration outside the repository sets, by the entry's name; the last listed
		 * value wins, as it does for Git.
		 */
		private final Map<String, String> valuesOutsideRepository = new HashMap<>();
		/**
		 * The scope of the entry whose name and value come next, or null if a scope comes next.
		 */
		private String scope;

		/**
		 * Creates an empty collection.
		 *
		 * @param folder the listed folder
		 */
		private FilterEntries(Path folder)
		{
			this.folder = folder;
		}

		@Override
		public void accept(byte[] record) throws IOException
		{
			String text = decode(record, folder);
			if (scope == null)
			{
				scope = text;
				return;
			}
			int separator = text.indexOf('\n');
			// An entry without "=" in its file, which is listed without a line feed, is true
			String name = text;
			String value = "true";
			if (separator != -1)
			{
				name = text.substring(0, separator);
				value = text.substring(separator + 1);
			}
			if (SCOPES_OUTSIDE_REPOSITORY.contains(scope))
				valuesOutsideRepository.put(name, value);
			else
				repositoryNames.add(name);
			scope = null;
		}
	}
}
