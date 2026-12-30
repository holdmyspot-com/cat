package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Checks one command that runs outside every sandbox for a session: the folders of the command's {@code PATH} and the
 * programs and files that the command names. The commands of a sandboxed session that the check covers, such as a
 * session that asks for the launched one, or the launched session itself, must not be able to change, replace or create
 * any of them. Every check but {@link #requireAbsoluteSearchPath()} passes when none of those sessions has a sandbox.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class UnsandboxedCommandCheck
{
	/**
	 * The name under which a program of Git for Windows, as a POSIX program does, opens the null device.
	 */
	private static final String NULL_DEVICE = "/dev/null";
	/**
	 * The environment of the command, whose {@code PATH} leads to the programs that it names without a folder.
	 */
	private final Map<String, String> environment;
	/**
	 * The policies of the covered sessions that have a sandbox.
	 */
	private final List<ParentPolicy> policies;
	/**
	 * The words with which a refusal names the command, such as the setting that holds it.
	 */
	private final String command;

	/**
	 * Creates the check of a command.
	 *
	 * @param environment the environment of the command
	 * @param readings    what the commands of each session that the check covers may write
	 * @param command     the words with which a refusal names the command, such as the setting that holds it
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code command} is blank
	 */
	public UnsandboxedCommandCheck(Map<String, String> environment, List<ParentPolicy> readings, String command)
	{
		requireThat(command, "command").isNotBlank();
		this.environment = Map.copyOf(environment);
		this.policies = readings.stream().filter(ParentPolicy::sandboxed).distinct().toList();
		this.command = command;
	}

	/**
	 * Checks the command's {@code PATH}: it names every folder by an absolute path, and the covered sessions' commands
	 * can neither write nor replace any of the folders.
	 *
	 * @throws PolicyRefusal if {@code PATH} names a folder by a relative path, an empty entry included, or a covered
	 *                       session's commands may write or replace one of its folders
	 * @throws IOException   if a symbolic link in a path cannot be read
	 */
	public void requireTrustedSearchPath() throws IOException, PolicyRefusal
	{
		if (policies.isEmpty())
			return;

		for (String entry : searchPath())
		{
			Path folder = folder(entry);
			requireInPlace(folder, "Remove from PATH the folder " + folder + ", or keep the session's sandbox from " +
				"letting its commands write it and the folders above it, then start a new session");
		}
	}

	/**
	 * Checks that the command's {@code PATH} names every folder by an absolute path, whether or not a session has a
	 * sandbox. A folder that a relative path names lies where the command runs, which may be a project whose commands put
	 * a program there.
	 *
	 * @throws PolicyRefusal if {@code PATH} names a folder by a relative path, an empty entry included
	 */
	public void requireAbsoluteSearchPath() throws PolicyRefusal
	{
		for (String entry : searchPath())
			folder(entry);
	}

	/**
	 * Checks a program that the command runs by the absolute path that {@code PATH} leads to from its name, as
	 * {@link #requireTrustedFile(Path)} checks a file.
	 *
	 * @param name the program's name
	 * @throws NullPointerException     if {@code name} is null
	 * @throws IllegalArgumentException if {@code name} is blank
	 * @throws PolicyRefusal            if {@code PATH} leads to no file of the name by an absolute path, or a
	 *                                  covered session's commands may change or replace that file
	 * @throws IOException              if the program cannot be resolved
	 */
	public void requireTrustedProgramOnPath(String name) throws IOException, PolicyRefusal
	{
		requireThat(name, "name").isNotBlank();
		if (policies.isEmpty())
			return;

		RequestedRunner.ProgramCheck.onSearchPath(name, environment).requireTrusted(policies);
		Path found = Path.of(Platform.current().findProgram(name, environment));
		requireInPlace(found, programFix(found));
	}

	/**
	 * Checks a name that a shell looks up in the command's {@code PATH} when the command runs. A name of which no folder
	 * holds a file, such as one of a command of the shell itself, passes unless a covered session's commands may create
	 * such a file.
	 *
	 * @param name a program's name, without a folder
	 * @throws NullPointerException     if {@code name} is null
	 * @throws IllegalArgumentException if {@code name} is blank
	 * @throws PolicyRefusal            if a covered session's commands may change or replace the file that the name
	 *                                  leads to, or create a file of the name in a folder that {@code PATH} names before
	 *                                  that file's folder; or if {@code PATH} names such a folder by a relative path
	 * @throws IOException              if the program cannot be resolved
	 */
	public void requireTrustedBareName(String name) throws IOException, PolicyRefusal
	{
		requireThat(name, "name").isNotBlank();
		if (policies.isEmpty())
			return;

		String found = Platform.current().findProgram(name, environment);
		for (String entry : searchPath())
		{
			Path candidate = folder(entry).resolve(name);
			if (candidate.toString().equals(found))
				break;
			// A file that the commands may create here would run in place of the one that a later folder holds
			requireInPlace(candidate, folderFix(candidate));
		}
		// A search that finds nothing returns the name itself
		if (!found.equals(name))
			requireTrustedProgramOnPath(name);
	}

	/**
	 * Checks a bare name of a file whose commands a shell reads, as {@code . name} does. The shell reads the first
	 * readable file of the name that a folder of the command's {@code PATH} holds, whether or not the file is
	 * executable. A name that no folder holds is refused, because a shell such as bash then reads the file of the name
	 * in the folder that the command runs in.
	 *
	 * @param name the file's name, without a folder
	 * @throws NullPointerException     if {@code name} is null
	 * @throws IllegalArgumentException if {@code name} is blank
	 * @throws PolicyRefusal            if no folder that {@code PATH} names holds a readable file of the name; if a
	 *                                  covered session's commands may change or replace that file, or create a file
	 *                                  of the name in a folder that {@code PATH} names before that file's folder; or if
	 *                                  {@code PATH} names such a folder by a relative path
	 * @throws IOException              if the file cannot be resolved
	 */
	public void requireTrustedSourcedName(String name) throws IOException, PolicyRefusal
	{
		requireThat(name, "name").isNotBlank();
		if (policies.isEmpty())
			return;

		for (String entry : searchPath())
		{
			Path candidate = folder(entry).resolve(name);
			if (Files.isRegularFile(candidate) && Files.isReadable(candidate))
			{
				requireTrustedFile(candidate);
				return;
			}
			// A file that the commands may create here would be read in place of the one that a later folder holds
			requireInPlace(candidate, folderFix(candidate));
		}
		throw new PolicyRefusal("CAT cannot tell which file " + name + " names, because no folder that PATH names by " +
			"an absolute path holds it", "Name the file by its absolute path, or put the folder that holds it on PATH " +
			"by its absolute path, then start a new session");
	}

	/**
	 * Checks a program that the command names by its path, whether or not the file exists: the covered sessions'
	 * commands must not be able to write it, or to move it or a folder that holds it and put another file in its place.
	 *
	 * @param program the program's absolute path
	 * @throws NullPointerException     if {@code program} is null
	 * @throws IllegalArgumentException if {@code program} is relative
	 * @throws PolicyRefusal            if a covered session's commands may change, replace or create the file
	 * @throws IOException              if the program cannot be resolved
	 */
	public void requireTrustedFile(Path program) throws IOException, PolicyRefusal
	{
		requireThat(program, "program").isAbsolute();
		if (policies.isEmpty())
			return;

		if (Files.exists(program))
			RequestedRunner.requireTrustedProgram(program, environment, policies);
		requireInPlace(program, programFix(program));
	}

	/**
	 * Checks a file that the command names, whether or not it is a program and whether or not it exists: the commands of
	 * the covered sessions must not be able to write it, or to move it or a folder that holds it and put another file in
	 * its place. Who may read the file does not count.
	 *
	 * @param file the file's absolute path
	 * @throws NullPointerException     if {@code file} is null
	 * @throws IllegalArgumentException if {@code file} is relative
	 * @throws PolicyRefusal            if a covered session's commands may change, replace or create the file
	 * @throws IOException              if a symbolic link in a path cannot be read
	 */
	public void requireUnchangeableFile(Path file) throws IOException, PolicyRefusal
	{
		requireThat(file, "file").isAbsolute();
		requireInPlace(file, "Keep the session's sandbox from letting its commands write or move " + file + ", or name " +
			"a copy that they cannot change, then start a new session");
	}

	/**
	 * Checks the files and folders that the command's arguments name: the covered sessions' commands can neither write
	 * nor replace any of them that exists. An argument may name one as a whole, after its first {@code =}, or attached to
	 * a short option, as in {@code -Ffile} and {@code -sFfile}. A name that {@code findNamedFile} does not resolve is a
	 * path relative to each folder in {@code folders}. A name of nothing passes, although the commands may create such a
	 * file later, because CAT cannot tell it from another word of the command. The exception is a name that starts with
	 * {@code ./~}, as {@link ShellCommand} spells a name that starts with a {@code ~} that the program gets as it stands,
	 * read in the current folder: the commands must not be able to create it either. A device and a pipe pass.
	 *
	 * @param arguments     the words of the command that may name files, without their quotes
	 * @param folders       the absolute paths of the folders in which the command reads its relative names, such as the
	 *                      one that it runs in; with none, a relative name is not checked
	 * @param findNamedFile returns the file that a name stands for when the command's platform reads it as more than a
	 *                      relative path, such as an absolute path or a path under {@code ~/}
	 * @param recovery      what the user does to fix a refusal, as one or more sentences without the last one's final
	 *                      period
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if a folder is relative or {@code recovery} is blank
	 * @throws PolicyRefusal            if a covered session's commands may change or replace a file or folder that an
	 *                                  argument names, or create the file of a name that starts with {@code ./~}
	 * @throws SessionRefusedException  if on Windows {@link CommandPaths#requireSameDrive} refuses a relative name
	 * @throws IOException              if a symbolic link in a path cannot be read
	 */
	public void requireUnchangeableArguments(List<String> arguments, List<Path> folders,
		Function<String, Optional<Path>> findNamedFile, String recovery) throws IOException, PolicyRefusal
	{
		requireThat(arguments, "arguments").isNotNull();
		for (Path folder : folders)
			requireThat(folder, "folder").isAbsolute();
		requireThat(findNamedFile, "findNamedFile").isNotNull();
		requireThat(recovery, "recovery").isNotBlank();
		if (policies.isEmpty())
			return;

		for (String argument : arguments)
		{
			for (String name : ShellCommand.namesIn(argument))
			{
				for (Path entry : findEntries(name, folders, findNamedFile))
					requireInPlace(entry, "The argument " + argument + " names " + entry + ". " + recovery);
			}
		}
	}

	/**
	 * Checks on Windows the folders in which the command looks up the names that a pattern of file names among its words
	 * matches, such as {@code conf} for {@code conf/*.none}: the covered sessions' commands can neither write nor
	 * replace any of them, because a file that they create in one may match the pattern when the command runs. Each
	 * folder is checked before its entries are read. Patterns that {@link WildcardNames#requireNoMatchingFile} refuses
	 * are refused too.
	 *
	 * @param names         the words and parts of words of the command that may name files
	 * @param shellCodes    the texts among them that shells receive as code, which are not read as one pattern
	 * @param folders       the absolute paths of the folders in which the command reads a relative name
	 * @param findNamedFile returns the file that a name stands for; of {@code ~/}, it returns the home folder
	 * @param platform      the platform that runs the command
	 * @param recovery      what the user does to fix a refusal, as one or more sentences without the last one's final
	 *                      period
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code recovery} is blank
	 * @throws PolicyRefusal            if a covered session's commands may change or replace such a folder
	 * @throws SessionRefusedException  if {@link WildcardNames#requireNoMatchingFile} refuses a pattern
	 * @throws IOException              if a folder cannot be listed or a symbolic link cannot be read
	 */
	public void requireUnchangeablePatterns(List<String> names, Set<String> shellCodes, List<Path> folders,
		Function<String, Optional<Path>> findNamedFile, Platform platform, String recovery)
		throws IOException, PolicyRefusal
	{
		requireThat(names, "names").isNotNull();
		requireThat(shellCodes, "shellCodes").isNotNull();
		requireThat(folders, "folders").isNotNull();
		requireThat(findNamedFile, "findNamedFile").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(recovery, "recovery").isNotBlank();
		if (policies.isEmpty())
			return;

		WildcardNames.requireNoMatchingFile(names, shellCodes, folders, findNamedFile, platform, (name, folder) ->
			requireInPlace(folder, "The argument " + name + " holds a pattern of file names that a file of " + folder +
				" may match. " + recovery));
	}

	/**
	 * Refuses on Windows a folder that the command reads names in, such as the one that it runs in, its home or one of
	 * its {@code PATH}, whose path starts with two separators, such as {@code \\localhost\C$\tools}: it leads to a share
	 * or a device, whose files the rules on the sessions' own paths do not cover. A folder of {@code folders} is also
	 * refused when a symbolic link leads it to such a path.
	 *
	 * @param folders  the folders, apart from those of {@code PATH}, in which the command reads names
	 * @param platform the platform that the command runs on
	 * @throws NullPointerException if any of the arguments are null
	 * @throws PolicyRefusal        if the platform is Windows, a covered session has a sandbox, and such a folder leads
	 *                              to a share or a device, or an entry of {@code PATH} starts with two separators
	 * @throws IOException          if a symbolic link in a folder's path cannot be read
	 */
	public void requireNoUncFolders(List<Path> folders, Platform platform) throws IOException, PolicyRefusal
	{
		requireThat(folders, "folders").isNotNull();
		requireThat(platform, "platform").isNotNull();
		if (policies.isEmpty() || !platform.isWindows())
			return;

		for (Path folder : folders)
			CommandPaths.requireNoShare(folder, "The command reads relative or ~ paths from the folder " + folder);
		for (String entry : searchPath())
			CommandPaths.requireNoTwoSeparators(entry, "PATH holds the folder " + entry);
	}

	/**
	 * Refuses on Windows an argument that names a path by a leading {@code /} without a drive, such as
	 * {@code /tmp/key}: a program of Git for Windows reads such a path from folders that only it knows, so the file
	 * cannot be checked. A path that names a drive, such as {@code /c/keys/key}, passes.
	 * <p>
	 * {@code /dev/null} passes too, as long as the covered sessions' commands can neither create nor write
	 * {@code \dev\null} on the drive of each of {@code folders}. A program of Git for Windows reads the null device under
	 * that name, but another program reads that file, and CAT cannot tell reliably which of the two a command starts.
	 * <p>
	 * An argument may hold such a path as {@link #requireUnchangeableArguments} reads names, so a short option with a
	 * drive path, such as {@code -FC:/keys/key}, is refused: what follows the drive's colon, {@code /keys/key}, names no
	 * drive. The refusal of a path that follows an option's colon says to write the option and its value as two words. An
	 * argument that {@link #requireNoUncPaths} refuses is refused too.
	 *
	 * @param arguments the words of the command that may name files, without their quotes
	 * @param folders   the absolute paths of the folders in which the command runs or reads its relative names
	 * @param platform  the platform that the command runs on
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if a folder is relative
	 * @throws PolicyRefusal            if the platform is Windows, a covered session has a sandbox, and an argument holds
	 *                                  a path other than {@code /dev/null} that starts with {@code /} and names no drive,
	 *                                  or one that starts with two separators, or holds {@code /dev/null} and a covered
	 *                                  session's commands may create or write {@code \dev\null} on a folder's drive
	 * @throws IOException              if a symbolic link in a path cannot be read
	 */
	public void requireNamedDrives(List<String> arguments, List<Path> folders, Platform platform)
		throws IOException, PolicyRefusal
	{
		requireThat(arguments, "arguments").isNotNull();
		for (Path folder : folders)
			requireThat(folder, "folder").isAbsolute();
		requireThat(platform, "platform").isNotNull();
		requireNoUncPaths(arguments, platform);
		if (policies.isEmpty() || !platform.isWindows())
			return;

		for (String argument : arguments)
		{
			for (String name : ShellCommand.namesIn(argument))
			{
				boolean namesNoDrive = name.startsWith("/") && CommandPaths.findDrivePath(name).isEmpty();
				if (name.equals(NULL_DEVICE))
					requireUnchangeableNullDevice(folders);
				else if (namesNoDrive)
				{
					String twoWordsAdvice = "";
					// Of -FC:/Keys/key, the path /Keys/key is what follows the drive's colon: the path already names its drive
					if (argument.startsWith("-") && argument.contains(":" + name))
					{
						twoWordsAdvice = ". If the argument is an option and its value, such as -FC:/Keys/key, write them as " +
							"two words (-F C:/Keys/key)";
					}
					throw new PolicyRefusal("The argument " + argument + " holds the path " + name + ", which names no " +
						"drive, so CAT cannot tell which file a program of Git for Windows reads from it",
						"Name the file by a path that starts with its drive, such as C:/Keys/key" + twoWordsAdvice +
						". Then start a new session");
				}
			}
		}
	}

	/**
	 * Refuses a command whose {@code /dev/null} a program that is not of Git for Windows could read as a file that the
	 * covered sessions' commands may create or write: {@code \dev\null} on the program's current drive.
	 *
	 * @param folders the absolute paths of the folders in which the command runs
	 * @throws PolicyRefusal if a covered session's commands may create or write that file on a folder's drive
	 * @throws IOException   if a symbolic link in a path cannot be read
	 */
	private void requireUnchangeableNullDevice(List<Path> folders) throws IOException, PolicyRefusal
	{
		for (Path folder : folders)
		{
			Path file = folder.getRoot().resolve("dev").resolve("null");
			requireInPlace(file, "Keep the session's sandbox from letting its commands create or write " + file +
				", which a program that is not of Git for Windows reads for " + NULL_DEVICE +
				", then start a new session");
		}
	}

	/**
	 * Checks on Windows the files that {@code cmd} or PowerShell may run for the names of their words: the commands of no
	 * covered session may change the file of a name's exact path, nor the {@code .exe} file of that path, nor the file
	 * that {@link Platform#findProgram} finds for it. Windows runs {@code print-key.exe} for {@code print-key} even when
	 * both exist.
	 *
	 * @param names         the names, as {@link ShellCommand#findWindowsShellNames(String)} returns them
	 * @param findNamedFile returns the file of a name that is an absolute path or a path under {@code ~/}
	 * @param platform      the platform that the command runs on
	 * @throws NullPointerException if any of the arguments are null
	 * @throws PolicyRefusal        if a covered session's commands may change, replace or create one of the files
	 * @throws IOException          if a path cannot be read
	 */
	public void requireUnchangeableWindowsShellPrograms(Set<String> names,
		Function<String, Optional<Path>> findNamedFile, Platform platform) throws IOException, PolicyRefusal
	{
		requireThat(names, "names").isNotNull();
		requireThat(findNamedFile, "findNamedFile").isNotNull();
		requireThat(platform, "platform").isNotNull();
		if (policies.isEmpty() || !platform.isWindows())
			return;

		for (String name : names)
		{
			Optional<Path> named = findNamedFile.apply(name);
			if (named.isEmpty())
				continue;
			Path file = named.get();
			boolean isDeviceOrPipe = Files.exists(file) && !Files.isRegularFile(file) && !Files.isDirectory(file);
			if (isDeviceOrPipe)
				continue;
			requireUnchangeableFile(file);
			Path found = Path.of(platform.findProgram(file.toString(), environment));
			for (Path program : List.of(Path.of(file + ".exe"), found))
			{
				if (!program.equals(file))
					requireTrustedFile(program);
			}
		}
	}

	/**
	 * Refuses on Windows a word of a command that names a file by a path that starts with two separators, such as
	 * {@code \\localhost\C$\keys\key}: it leads to a share or a device, through which the command reaches files that
	 * the rules on the sessions' own paths do not cover.
	 *
	 * @param words    the words of the command that may name files or programs, without their quotes
	 * @param platform the platform that the command runs on
	 * @throws NullPointerException if any of the arguments are null
	 * @throws PolicyRefusal        if the platform is Windows, a covered session has a sandbox, and a word holds such a
	 *                              path as {@link #requireUnchangeableArguments} reads names
	 */
	public void requireNoUncPaths(List<String> words, Platform platform) throws PolicyRefusal
	{
		requireThat(words, "words").isNotNull();
		requireThat(platform, "platform").isNotNull();
		if (policies.isEmpty() || !platform.isWindows())
			return;

		for (String word : words)
		{
			for (String name : ShellCommand.namesIn(word))
			{
				if (CommandPaths.isUncPath(name))
				{
					throw new PolicyRefusal("The word " + word + " holds the path " + name + ", which starts with two " +
						"separators, so it leads to a share or a device that the sessions' rules do not cover", "Name the " +
						"file by a path that starts with its drive, such as C:/Keys/key, then start a new session");
				}
			}
		}
	}

	/**
	 * Returns the files and folders that a name stands for and that commands must not change.
	 *
	 * @param name          the name
	 * @param folders       the folders in which the command reads a relative name
	 * @param findNamedFile returns the file that a name stands for when it is not a relative path
	 * @return the files and folders that exist, without devices and pipes, and, for a name that starts with {@code ./~},
	 *   also those that do not exist
	 * @throws IOException if a symbolic link in a folder's path cannot be read
	 */
	private static List<Path> findEntries(String name, List<Path> folders,
		Function<String, Optional<Path>> findNamedFile) throws IOException
	{
		List<Path> candidates = new ArrayList<>();
		Optional<Path> named = findNamedFile.apply(name);
		if (named.isPresent())
			candidates.add(named.get());
		else
		{
			for (Path folder : folders)
				findRelative(folder, name).ifPresent(candidates::add);
		}
		// Commands that can write the folder can create the file of a ~ name after this check, for the program to read
		boolean isLiteralTildeName = name.startsWith(ShellCommand.CURRENT_FOLDER_PREFIX + "~");
		return candidates.stream().
			filter(path -> Files.isRegularFile(path) || Files.isDirectory(path) ||
				(isLiteralTildeName && !Files.exists(path))).
			toList();
	}

	/**
	 * Returns the path that a relative name stands for in a folder.
	 *
	 * @param folder the folder's absolute path
	 * @param name   the name
	 * @return the path, which need not exist, or empty if the platform cannot read the name as a path
	 * @throws SessionRefusedException if {@link CommandPaths#requireSameDrive} refuses the name
	 * @throws IOException             if a symbolic link in the folder's path cannot be read
	 */
	private static Optional<Path> findRelative(Path folder, String name) throws IOException
	{
		// A name of another drive would otherwise pass as a path below this folder
		CommandPaths.requireSameDrive(name, folder, Platform.current());
		try
		{
			Path relative = Path.of(name);
			// A normalized name holds a .. only at its start, where it leads out of the folder rather than through it.
			// Removing it against the folder's real path keeps the check from refusing the file for a folder that the file
			// does not depend on. Another name stays as written, because the folder before a .. decides where it leads.
			if (relative.normalize().equals(relative))
				return Optional.of(RealPaths.resolve(folder).resolve(relative).normalize());
			return Optional.of(folder.resolve(relative));
		}
		catch (InvalidPathException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Returns the entries of the command's {@code PATH}.
	 *
	 * @return the entries, empty ones included, or an empty list without a {@code PATH}
	 */
	private List<String> searchPath()
	{
		String path = Platform.current().environment(environment).get("PATH");
		if (path == null)
			return List.of();
		return List.of(path.split(Pattern.quote(File.pathSeparator), -1));
	}

	/**
	 * Returns the folder that an entry of {@code PATH} names.
	 *
	 * @param entry the entry
	 * @return the folder's absolute path
	 * @throws PolicyRefusal if the entry is a relative path or empty
	 */
	private Path folder(String entry) throws PolicyRefusal
	{
		Path folder = Path.of(entry);
		if (folder.isAbsolute())
			return folder;

		String named = "PATH names " + entry + " by a relative path";
		if (entry.isEmpty())
			named = "PATH holds an empty entry, which names the folder that the command runs in";
		throw new PolicyRefusal("CAT cannot tell which files " + command + " runs, because " + named,
			"Remove from PATH each folder that it names by a relative path, or name it by its absolute path, then start " +
			"a new session");
	}

	/**
	 * Checks that no covered session's commands may change or replace a path.
	 *
	 * @param path the absolute path, which need not exist
	 * @param fix  what the user does to fix a refusal
	 * @throws IOException   if a symbolic link in a path cannot be read
	 * @throws PolicyRefusal if a covered session's commands may change or replace the path
	 */
	private void requireInPlace(Path path, String fix) throws IOException, PolicyRefusal
	{
		for (ParentPolicy policy : policies)
			policy.requireTrustedWithParents(path, fix);
	}

	/**
	 * Returns what the user does when the commands may create a file that would be found in a folder of {@code PATH}.
	 *
	 * @param candidate the path at which the commands may create the file
	 * @return the fix, without the final period
	 */
	private static String folderFix(Path candidate)
	{
		return "Keep the session's sandbox from letting its commands write " + candidate + ", or remove its folder from " +
			"PATH, then start a new session";
	}

	/**
	 * Returns what the user does when the commands may change or replace a program.
	 *
	 * @param program the program's path
	 * @return the fix, without the final period
	 */
	private static String programFix(Path program)
	{
		return "Use a copy of " + program.getFileName() + " that the session's sandbox does not let its commands write " +
			"or move, then start a new session";
	}
}
