package com.holdmyspot.cat.common.git;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Changes a Git command so that it runs no program that its repository's configuration or hooks name, so that code
 * which can write the repository cannot have a program run wherever the command runs. Only a command that
 * {@link AllowedSubcommand} accepts runs: one of its subcommands, with the words and options that it lists.
 * Hooks do not run, whether a hooks folder holds them or any configuration, the system's and the user's included,
 * defines them. Filter programs that the system's configuration, the user's configuration or the command's own
 * environment names still run. A hook or filter that another process configures after the command lists the configured
 * ones is not covered.
 * <p>
 * The programs that a submodule's configuration names do not run either, because no command enters a submodule.
 * {@code status} and {@code diff} report a changed submodule commit, but not the uncommitted changes inside a
 * submodule, and {@code add} leaves each submodule that the index records unchanged in the index.
 * <p>
 * As Git does, {@code status} and {@code diff} leave out the changed commit of an ignored submodule: one whose
 * {@code submodule.<name>.ignore} setting, in the configuration or else in {@code .gitmodules}, is {@code all}, or, if
 * neither sets it, any submodule when {@code diff.ignoreSubmodules} is {@code all}. A {@code diff} reports such a
 * commit all the same if it names a revision other than {@code HEAD}, or a path without {@code --} before it. A
 * {@code diff} also reports a staged removal of an ignored submodule.
 */
final class RepositoryPrograms
{
	/**
	 * The scopes, as {@code git config --show-scope} names them, of configuration that does not come from the repository.
	 */
	private static final Set<String> SCOPES_OUTSIDE_REPOSITORY = Set.of("system", "global", "command");
	/**
	 * The variables with which Git takes a repository, or a part of one such as its work tree, index, objects, history or
	 * configuration file, from somewhere other than the folder that it runs in. A command does not inherit them. They
	 * are the ones that {@code git rev-parse --local-env-vars} lists, except {@code GIT_CONFIG_COUNT} and
	 * {@code GIT_CONFIG_PARAMETERS}, which hold settings of the parent process, and {@code GIT_NO_REPLACE_OBJECTS}, which
	 * only has Git ignore the repository's replacement objects.
	 */
	private static final Set<String> REPOSITORY_LOCAL_VARIABLES = Set.of("GIT_ALTERNATE_OBJECT_DIRECTORIES",
		"GIT_COMMON_DIR", "GIT_CONFIG", "GIT_DIR", "GIT_GRAFT_FILE", "GIT_IMPLICIT_WORK_TREE", "GIT_INDEX_FILE",
		"GIT_OBJECT_DIRECTORY", "GIT_PREFIX", "GIT_REPLACE_REF_BASE", "GIT_SHALLOW_FILE", "GIT_WORK_TREE");
	/**
	 * How {@code git ls-files --stage} starts the entry of a submodule.
	 */
	private static final byte[] SUBMODULE_ENTRY_PREFIX = "160000 ".getBytes(UTF_8);
	/**
	 * The names of the empty tree under each of Git's hash algorithms, SHA-1 and SHA-256. Git knows the empty tree in
	 * every repository, whether or not the repository stores it.
	 */
	private static final String SHA1_EMPTY_TREE = "4b825dc642cb6eb9a060e54bf8d69288fbee4904";
	private static final String SHA256_EMPTY_TREE = "6ef19b41225c5369f1c104d45d8d85efa9b057b53b14b4b9b939dd74decc5321";
	/**
	 * The longest record of an inspection's output, which holds one path, one line of a path or one configuration entry.
	 */
	private static final int MAXIMUM_RECORD_BYTES = 64 * 1024;
	private static final int MAXIMUM_ERROR_BYTES = 8 * 1024;
	/**
	 * The most hooks that configuration may define, and the most filter entries that a repository may set, for a command
	 * to run in it: far more than a project uses, and few enough to hold and to turn off on a command line.
	 */
	private static final int MAXIMUM_CONFIGURED_NAMES = 1000;

	/**
	 * Removes the variables with which Git uses another repository than the one of the folder that it runs in, or a part
	 * of another one. The process that starts CAT can hold them, for example because Git exports them to the hooks that
	 * it runs.
	 *
	 * @param environment the environment that a command inherits, which this method changes
	 */
	static void removeRepositoryLocalVariables(Map<String, String> environment)
	{
		// Removing by name follows the map's rule for the case of a name, which Windows ignores in an environment
		REPOSITORY_LOCAL_VARIABLES.forEach(environment::remove);
	}

	/**
	 * Changes a Git command so that it runs no program that the repository names, and keeps it out of submodules. To
	 * find what to change, this method runs Git in the repository.
	 *
	 * @param builder  the command, whose first word is the Git program and whose directory is the repository or a folder
	 *                 in it; this method changes its words and environment
	 * @param launcher starts each Git process that inspects the repository
	 * @throws UnsupportedOperationException if {@link AllowedSubcommand} refuses the command, before any Git process
	 *                                       starts
	 * @throws IOException                   if the repository cannot be inspected, it configures a filter that a command
	 *                                       line cannot override, configuration defines a hook that a command line cannot
	 *                                       turn off, or an {@code init} would write a folder whose configuration cannot
	 *                                       be inspected
	 */
	static void block(ProcessBuilder builder, ExecutableFiles.ProcessLauncher launcher) throws IOException
	{
		List<String> command = builder.command();
		int subcommandIndex = findSubcommand(command);
		AllowedSubcommand subcommand = AllowedSubcommand.resolve(command, subcommandIndex);
		// "config" reads no object, index or file content and runs no hook
		if (subcommand == AllowedSubcommand.CONFIG)
			return;

		List<String> settings = new ArrayList<>(List.of(command.getFirst(),
			"-c", "core.fsmonitor=false",
			"-c", "core.hooksPath=" + emptyHooksFolder(),
			"-c", "maintenance.auto=false",
			"-c", "gc.auto=0",
			// Otherwise a diff shows a changed submodule by running a diff in it, which converts its files with the
			// programs that the submodule names
			"-c", "diff.submodule=short",
			// Otherwise the long form of status runs a log in each changed submodule
			"-c", "status.submoduleSummary=false",
			// Otherwise a reset or a checkout also replaces the files of submodules, with the filters that they name
			"-c", "submodule.recurse=false"));
		// "init" reads no object, index or file content, so it fetches nothing and runs no filter, but Git 2.46 and later
		// runs the "reference-transaction" hook during it when ".git" holds no "HEAD"
		if (subcommand == AllowedSubcommand.INIT)
		{
			requireInspectableTarget(builder);
			settings.addAll(findHookOverrides(builder, settings, launcher));
			settings.addAll(command.subList(1, command.size()));
			builder.command(settings);
			return;
		}

		// A partial clone lacks objects that Git fetches when a command needs them, from a remote whose configuration can
		// name the program that the fetch runs
		builder.environment().put("GIT_NO_LAZY_FETCH", "1");
		// Git reads the repository that it clones from a local folder over the "file" protocol
		String allowedProtocols = "";
		if (subcommand == AllowedSubcommand.CLONE)
			allowedProtocols = "file";
		builder.environment().put("GIT_ALLOW_PROTOCOL", allowedProtocols);
		// These read no file content and write nothing, so they run no filter and no hook. The settings still keep the
		// file system monitor off, which "rev-parse" starts when it reads the index for a name such as ":file". A search of
		// a session's repository runs "rev-parse" and "ls-tree" once for each of many trees.
		boolean runsNoHookOrFilter = subcommand == AllowedSubcommand.REV_PARSE ||
			subcommand == AllowedSubcommand.LS_TREE ||
			(subcommand == AllowedSubcommand.CHECK_IGNORE && command.contains("--no-index"));
		if (runsNoHookOrFilter)
		{
			settings.addAll(command.subList(1, command.size()));
			builder.command(settings);
			return;
		}

		// The later inspections run with these settings too, because "status" and "diff" can write the index, which runs a
		// hook
		settings.addAll(findHookOverrides(builder, settings, launcher));
		List<String> filterOverrides = List.of();
		// "ls-files", in the forms that CAT runs it, reads no file content, so it runs no filter
		if (subcommand != AllowedSubcommand.LS_FILES)
			filterOverrides = findFilterOverrides(builder, settings, launcher);
		List<String> arguments = new ArrayList<>(command.subList(1, command.size()));
		// "arguments" lacks the program, so the word after the subcommand has the subcommand's index in "command". A
		// command-line option overrides what ".gitmodules" and the configuration set for each submodule, also when another
		// process changes them after this method reads them.
		arguments.addAll(subcommandIndex, subcommand.switchOffOptions());
		List<String> words = arguments.subList(subcommandIndex, arguments.size());
		// "--ignore-submodules=dirty" also has Git report the commits that the project has it leave out, so exclude those
		// submodules' paths
		if (subcommand == AllowedSubcommand.STATUS ||
			(subcommand == AllowedSubcommand.DIFF && comparesOnlyWithHead(words)))
			appendPathspecs(arguments, findHiddenExclusions(builder, settings, launcher, subcommand));
		// "git add" runs "git status" in submodules too, and has no option against that
		else if (subcommand == AllowedSubcommand.ADD && namesFiles(words))
			appendPathspecs(arguments, toExclusions(findSubmodules(builder, settings, launcher).keySet()));

		List<String> replacement = new ArrayList<>(settings);
		replacement.addAll(filterOverrides);
		replacement.addAll(arguments);
		builder.command(replacement);
	}

	/**
	 * Refuses an {@code init} that would write a repository whose configuration Git might not read when it lists the
	 * configured hooks, so that a hook that it defines could run: one whose files exist without a {@code HEAD}, or a
	 * separate Git folder that exists. The files are {@code .git}, or with {@code --bare} the {@code config} and
	 * {@code commondir} of the folder that the command runs in.
	 *
	 * @param command the {@code init} command, whose directory is the folder that it runs in
	 * @throws IOException if the command would write such a repository
	 */
	private static void requireInspectableTarget(ProcessBuilder command) throws IOException
	{
		Path folder = command.directory().toPath();
		Path gitFolder;
		boolean holdsRepositoryFiles;
		if (command.command().contains("--bare"))
		{
			gitFolder = folder;
			holdsRepositoryFiles = Files.exists(folder.resolve("config")) || Files.exists(folder.resolve("commondir"));
		}
		else
		{
			gitFolder = folder.resolve(".git");
			holdsRepositoryFiles = Files.exists(gitFolder, LinkOption.NOFOLLOW_LINKS);
		}
		boolean lacksHead = holdsRepositoryFiles && !Files.exists(gitFolder.resolve("HEAD"));
		if (lacksHead)
		{
			throw new IOException("Refusing to run Git in " + folder + ": " + gitFolder + " has repository files but no " +
				"HEAD, so Git might not read its configuration before \"init\" and CAT cannot turn off the hooks that it " +
				"defines. Use an empty folder.");
		}
		for (String argument : command.command())
		{
			if (!argument.startsWith("--separate-git-dir="))
				continue;
			Path separate = folder.resolve(argument.substring(argument.indexOf('=') + 1));
			if (Files.exists(separate, LinkOption.NOFOLLOW_LINKS))
			{
				throw new IOException("Refusing to run Git in " + folder + ": " + separate + " exists, and CAT cannot turn " +
					"off the hooks that a configuration there defines. Name a folder that does not exist.");
			}
		}
	}

	/**
	 * Finds the subcommand of a Git command, such as {@code status}. Only the options {@code -c},
	 * {@code --literal-pathspecs}, {@code --git-dir=}, {@code --work-tree=.} and {@code --no-replace-objects} are skipped
	 * before it: another one could take the next word as its value, which would make that word look like the subcommand.
	 *
	 * @param command the Git program followed by its arguments
	 * @return the index of the first word after the program that is neither one of those options nor the value of
	 *   {@code -c}, or the size of {@code command} if there is none
	 */
	private static int findSubcommand(List<String> command)
	{
		int index = 1;
		while (index < command.size())
		{
			String word = command.get(index);
			boolean isOptionOfOneWord = word.equals("--literal-pathspecs") || word.startsWith("--git-dir=") ||
				word.equals("--work-tree=.") || word.equals("--no-replace-objects");
			if (word.equals("-c"))
				index += 2;
			else if (isOptionOfOneWord)
				++index;
			else
				return index;
		}
		return command.size();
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
	 * Finds the settings that turn off each hook that configuration defines, in any scope.
	 *
	 * @param command  the command that will run in the repository
	 * @param settings the Git program and the settings that the inspection runs with
	 * @param launcher starts the Git process
	 * @return the words that turn off the hooks on a Git command line
	 * @throws IOException if the repository cannot be inspected, or configuration defines a hook that a command line
	 *                     cannot turn off
	 */
	private static List<String> findHookOverrides(ProcessBuilder command, List<String> settings,
		ExecutableFiles.ProcessLauncher launcher) throws IOException
	{
		// Git 2.54 and later runs hooks that configuration defines, which "core.hooksPath" does not turn off. That setting
		// turns off the hooks folders of every scope, so turn off the defined hooks of every scope too.
		ProcessBuilder listing = inspection(command, settings,
			"config", "--null", "--name-only", "--get-regexp", "^hook\\..*\\.");
		Path folder = listing.directory().toPath();
		// Each record is "hook.<name>.<variable>", and one hook can have several
		Set<String> hooks = new LinkedHashSet<>();
		// Git exits with status 1 when no entry matches
		readRecords(listing, launcher, Set.of(0, 1), record ->
		{
			String entry = decode(record, folder);
			hooks.add(entry.substring(0, entry.lastIndexOf('.')));
			if (hooks.size() > MAXIMUM_CONFIGURED_NAMES)
			{
				throw new IOException("Refusing to run Git in " + folder + ": its Git configuration defines more than " +
					MAXIMUM_CONFIGURED_NAMES + " hooks");
			}
		});
		List<String> words = new ArrayList<>(hooks.size() * 2);
		for (String hook : hooks)
		{
			// Git ends the name of an entry that it takes from the command line at the first "="
			if (hook.indexOf('=') != -1)
			{
				throw new IOException("Refusing to run Git in " + folder + ": its Git configuration defines " + hook +
					", and a command line cannot turn off a hook whose name holds \"=\". Rename or remove that hook; " +
					"\"git config --show-origin --get-regexp ^hook\" in that folder names the file that sets it.");
			}
			words.add("-c");
			words.add(hook + ".enabled=false");
		}
		return words;
	}

	/**
	 * Finds the settings that replace each filter entry that the repository sets by the value that the configuration
	 * outside the repository gives it, or by no value.
	 *
	 * @param command  the command that will run in the repository
	 * @param settings the Git program and the settings that the inspection runs with
	 * @param launcher starts the Git process
	 * @return the words that override the entries on a Git command line
	 * @throws IOException if the repository cannot be inspected, or it sets a filter that a command line cannot override
	 */
	private static List<String> findFilterOverrides(ProcessBuilder command, List<String> settings,
		ExecutableFiles.ProcessLauncher launcher) throws IOException
	{
		ProcessBuilder listing = inspection(command, settings,
			"config", "--null", "--show-scope", "--get-regexp", "^filter\\..*\\.(clean|smudge|process|required)$");
		FilterEntries entries = new FilterEntries(listing.directory().toPath());
		// Git exits with status 1 when no entry matches
		readRecords(listing, launcher, Set.of(0, 1), entries);
		List<String> words = new ArrayList<>(entries.repositoryNames.size() * 2);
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
			words.add("-c");
			words.add(name + "=" + entries.valuesOutsideRepository.getOrDefault(name, absentValue));
		}
		return words;
	}

	/**
	 * Indicates whether an {@code add} command names files to add, by a path or by {@code --all}, which takes every
	 * changed file. A command that names none adds nothing, and it would add every file if it held only exclusions.
	 *
	 * @param words the words that follow the subcommand
	 * @return {@code true} if the command names files
	 */
	private static boolean namesFiles(List<String> words)
	{
		int separator = words.indexOf("--");
		boolean namesPathsAfterSeparator = separator != -1 && separator < words.size() - 1;
		return namesPathsAfterSeparator ||
			words.stream().anyMatch(word -> !word.startsWith("-") || word.equals("--all"));
	}

	/**
	 * Indicates whether the submodules to exclude from a {@code diff} can be decided from the index and {@code HEAD}, and
	 * excluded by pathspecs at its end: each word before {@code --} is an option or {@code HEAD}. Another commit can hold
	 * a folder of files where the index records a submodule, and Git reads a word before {@code --} as a revision, so
	 * {@code --} cannot follow a path that has none before it.
	 *
	 * @param words the words that follow the subcommand
	 * @return {@code true} if each word before {@code --} is an option or {@code HEAD}
	 */
	private static boolean comparesOnlyWithHead(List<String> words)
	{
		int end = words.indexOf("--");
		if (end == -1)
			end = words.size();
		return words.subList(0, end).stream().allMatch(word -> word.startsWith("-") || word.equals("HEAD"));
	}

	/**
	 * Adds pathspecs to the end of a command.
	 *
	 * @param arguments the command's words
	 * @param pathspecs the pathspecs, which may be none
	 */
	private static void appendPathspecs(List<String> arguments, List<String> pathspecs)
	{
		if (pathspecs.isEmpty())
			return;
		if (!arguments.contains("--"))
			arguments.add("--");
		arguments.addAll(pathspecs);
	}

	/**
	 * Finds the pathspecs that exclude, from a {@code status} or {@code diff}, each submodule that the index records and
	 * whose changes Git hides, unless excluding its path would also hide a change that Git reports.
	 *
	 * @param command    the command that will run in the repository
	 * @param settings   the Git program and the settings that the inspections run with
	 * @param launcher   starts each Git process
	 * @param subcommand {@code status} or {@code diff}
	 * @return one pathspec for each such submodule
	 * @throws IOException if the index cannot be listed or compared
	 */
	private static List<String> findHiddenExclusions(ProcessBuilder command, List<String> settings,
		ExecutableFiles.ProcessLauncher launcher, AllowedSubcommand subcommand) throws IOException
	{
		Map<String, String> submodules = findSubmodules(command, settings, launcher);
		if (submodules.isEmpty())
			return List.of();
		String emptyTree = SHA256_EMPTY_TREE;
		if (submodules.values().iterator().next().length() == SHA1_EMPTY_TREE.length())
			emptyTree = SHA1_EMPTY_TREE;
		// Git lists each submodule that the index records, except those that it hides
		Set<String> hidden = new LinkedHashSet<>(submodules.keySet());
		hidden.removeAll(listStagedPaths(command, settings, launcher, submodules.keySet(), emptyTree));
		if (hidden.isEmpty())
			return List.of();

		// "status" reports each staged change of a hidden submodule. A diff reports no staged commit of one, but excluding
		// its path would also hide the removal of the files that "HEAD" holds in a folder there, or the replacement of a
		// file there.
		List<String> options = new ArrayList<>(List.of("--ignore-submodules=none"));
		if (subcommand == AllowedSubcommand.DIFF)
			options.add("--diff-filter=DT");
		List<String> reported = listStagedPaths(command, settings, launcher, hidden, options.toArray(String[]::new));
		hidden.removeIf(path -> reported.stream().anyMatch(change ->
			change.equals(path) || change.startsWith(path + "/")));
		return toExclusions(hidden);
	}

	/**
	 * Compares the index, at and under some paths, with {@code HEAD} or with the tree that the options name, reading
	 * nothing of any submodule.
	 *
	 * @param command  the command that will run in the repository
	 * @param settings the Git program and the settings that the inspection runs with
	 * @param launcher starts the Git process
	 * @param paths    the paths relative to the top of the work tree
	 * @param options  what to compare the index with and how, as words of {@code git diff --cached}
	 * @return the paths that Git lists as differing, relative to the top of the work tree
	 * @throws IOException if the index cannot be compared
	 */
	private static List<String> listStagedPaths(ProcessBuilder command, List<String> settings,
		ExecutableFiles.ProcessLauncher launcher, Set<String> paths, String... options) throws IOException
	{
		List<String> words = new ArrayList<>(List.of("diff", "--cached", "--name-only", "-z", "--no-renames",
			"--no-relative"));
		words.addAll(List.of(options));
		words.add("--");
		for (String path : paths)
			words.add(":(top,literal)" + path);
		ProcessBuilder listing = inspection(command, settings, words.toArray(String[]::new));
		Path folder = listing.directory().toPath();
		List<String> staged = new ArrayList<>();
		readRecords(listing, launcher, Set.of(0), record -> staged.add(decode(record, folder)));
		return staged;
	}

	/**
	 * Finds each submodule that the command's index records.
	 *
	 * @param command  the command that will run in the repository
	 * @param settings the Git program and the settings that the inspection runs with
	 * @param launcher starts the Git process
	 * @return the name of the recorded commit by the submodule's path relative to the top of the work tree
	 * @throws IOException if the index cannot be listed
	 */
	private static Map<String, String> findSubmodules(ProcessBuilder command, List<String> settings,
		ExecutableFiles.ProcessLauncher launcher) throws IOException
	{
		ProcessBuilder listing = inspection(command, settings, "ls-files", "--stage", "--full-name", "-z", "--", ":/");
		Path folder = listing.directory().toPath();
		// A submodule in conflict has one entry for each stage
		Map<String, String> submodules = new LinkedHashMap<>();
		// Each record is "<mode> <object> <stage>\t<path>"
		readRecords(listing, launcher, Set.of(0), record ->
		{
			int length = SUBMODULE_ENTRY_PREFIX.length;
			if (record.length < length || !Arrays.equals(record, 0, length, SUBMODULE_ENTRY_PREFIX, 0, length))
				return;
			String entry = decode(record, folder);
			String object = entry.substring(length, entry.indexOf(' ', length));
			submodules.put(entry.substring(entry.indexOf('\t') + 1), object);
		});
		return submodules;
	}

	/**
	 * Creates the pathspecs that exclude paths.
	 *
	 * @param paths the paths relative to the top of the work tree
	 * @return one pathspec for each path
	 */
	private static List<String> toExclusions(Set<String> paths)
	{
		return paths.stream().map(path -> ":(top,exclude,literal)" + path).toList();
	}

	/**
	 * Creates a Git command that inspects the repository of a command, with that command's folder, environment and the
	 * repository and work tree that its {@code --git-dir=} and {@code --work-tree=} options name.
	 *
	 * @param command   the command that will run
	 * @param settings  the Git program and the settings of the inspection
	 * @param arguments the inspecting subcommand and its arguments
	 * @return the inspecting command
	 */
	private static ProcessBuilder inspection(ProcessBuilder command, List<String> settings, String... arguments)
	{
		List<String> words = new ArrayList<>(settings);
		List<String> original = command.command();
		// The options name the repository that the command reads, which its folder need not hold
		for (String option : original.subList(1, findSubcommand(original)))
		{
			if (option.startsWith("--git-dir=") || option.startsWith("--work-tree="))
				words.add(option);
		}
		words.addAll(List.of(arguments));
		ProcessBuilder builder = new ProcessBuilder(words).directory(command.directory());
		builder.environment().clear();
		builder.environment().putAll(command.environment());
		return builder;
	}

	/**
	 * Runs a Git command that inspects a folder, and gives each record that it prints to a consumer.
	 *
	 * @param inspection      the command
	 * @param launcher        starts the command
	 * @param successStatuses the exit statuses with which the command answers
	 * @param consumer        receives each record of the command's output without the NUL byte that ends it
	 * @throws IOException if the command cannot run or exits with another status, or a record is too long
	 */
	private static void readRecords(ProcessBuilder inspection, ExecutableFiles.ProcessLauncher launcher,
		Set<Integer> successStatuses, RecordConsumer consumer) throws IOException
	{
		try (ExecutorService errorReader = Executors.newVirtualThreadPerTaskExecutor();
			Process process = launcher.start(inspection))
		{
			Future<String> error = errorReader.submit(() -> readError(process.getErrorStream()));
			try (InputStream output = process.getInputStream())
			{
				splitRecords(output, (byte) 0, consumer);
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
	 * Gives each record of a stream that a terminating byte ends to a consumer, holding one record at a time. Bytes
	 * after the last terminating byte are not a record.
	 *
	 * @param input      the stream
	 * @param terminator the byte that ends each record
	 * @param consumer   receives each record without its terminating byte
	 * @throws IOException if the stream cannot be read, a record is longer than 64 KiB, or the consumer fails
	 */
	static void splitRecords(InputStream input, byte terminator, RecordConsumer consumer) throws IOException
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
			throw new IOException("Refusing to run Git in " + folder + ": a submodule path, or a filter or hook entry of " +
				"its Git configuration, is not UTF-8", e);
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
	interface RecordConsumer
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
			if (repositoryNames.size() > MAXIMUM_CONFIGURED_NAMES)
			{
				throw new IOException("Refusing to run Git in " + folder + ": its configuration sets more than " +
					MAXIMUM_CONFIGURED_NAMES + " filter entries");
			}
			scope = null;
		}
	}
}
