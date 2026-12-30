package com.holdmyspot.cat.codex.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.SecretFile;
import com.holdmyspot.cat.common.runner.login.CodexLoginPlan;
import com.holdmyspot.cat.common.runner.policy.ApprovedKeyHelperPrograms;
import com.holdmyspot.cat.common.runner.policy.CommandPaths;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.ShellCommand;
import com.holdmyspot.cat.common.runner.policy.SubfolderFileCheck;
import com.holdmyspot.cat.common.runner.policy.UnsandboxedCommandCheck;
import com.holdmyspot.cat.common.runner.policy.WildcardNames;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import tools.jackson.databind.json.JsonMapper;

/**
 * The checks of a token command that runs outside every sandbox, which the login service runs for a source home and
 * the session's Codex for a harness home: it uses no relative
 * path, and neither its program nor a file that it names is one that the commands of some sessions may change. Codex
 * starts the command without a shell, so it is one program followed by its arguments as they stand. The program may
 * read an argument that starts with {@code ~} as a path under the home folder or under the folder that the command runs
 * in, so both are checked.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class SourceCommandCheck
{
	/**
	 * The words with which a refusal tells the user how to replace a command that CAT does not accept. They tell the user
	 * to name each file that holds a secret as an argument of the script, because CAT neither checks a file that only the
	 * script names nor keeps a sandboxed session from reading it.
	 */
	private static final String SCRIPT_RECOVERY = "Move the command's logic into one script file, name that file by " +
		"its absolute path, and pass it each file that holds a secret as an argument";
	/**
	 * The words with which a refusal names the command: its setting and the setting's file.
	 */
	private final String named;
	/**
	 * The command.
	 */
	private final CodexLoginPlan.Command command;
	/**
	 * The runner's environment, whose {@code PATH} leads to the programs that the command names without a folder.
	 */
	private final Map<String, String> environment;

	/**
	 * The platform that the runner runs on.
	 */
	private final Platform platform;
	/**
	 * The program that starts the command, outside every sandbox too, or {@code null} if the command starts by itself.
	 */
	private final Path launcher;

	/**
	 * Creates the check of a command that starts by itself.
	 *
	 * @param named       the words with which a refusal names the command: its setting and the setting's file
	 * @param command     the command
	 * @param environment the runner's environment
	 * @param platform    the platform that the runner runs on
	 */
	SourceCommandCheck(String named, CodexLoginPlan.Command command, Map<String, String> environment,
		Platform platform)
	{
		this.named = named;
		this.command = command;
		this.environment = Map.copyOf(environment);
		this.platform = platform;
		this.launcher = null;
	}

	/**
	 * Creates a copy of a check for a command that another program starts.
	 *
	 * @param check    the check
	 * @param launcher the program that starts the command
	 */
	private SourceCommandCheck(SourceCommandCheck check, Path launcher)
	{
		this.named = check.named;
		this.command = check.command;
		this.environment = check.environment;
		this.platform = check.platform;
		this.launcher = launcher;
	}

	/**
	 * Returns the check of this command when another program starts it, which the sessions' commands must be unable to
	 * change either.
	 *
	 * @param launcher the absolute path of the program that starts the command
	 * @return the check
	 * @throws NullPointerException if {@code launcher} is null
	 */
	SourceCommandCheck startedThrough(Path launcher)
	{
		requireThat(launcher, "launcher").isNotNull();
		return new SourceCommandCheck(this, launcher);
	}

	/**
	 * Returns the file that the runner's {@code PATH} leads to from a program's name.
	 *
	 * @param program the program's bare name or absolute path
	 * @return the file's absolute path
	 * @throws SessionRefusedException if {@code PATH} leads the name to no file
	 * @throws IOException             if the file cannot be looked up
	 */
	Path findExecutable(String program) throws IOException
	{
		Path found = Path.of(platform.findProgram(program, environment));
		if (!found.isAbsolute())
		{
			throw refusal("needs " + program + ", which PATH leads to no file",
				"Put the folder that holds " + program + " on PATH by its absolute path");
		}
		return found;
	}

	/**
	 * Refuses a command that names, by a relative path read against the folder that it runs in, a file in a subfolder of
	 * the project or workspace, as {@link SubfolderFileCheck} decides. A launch that a sandbox applies to calls it.
	 *
	 * @param projectFolders the absolute paths of the folders whose files the session's project holds, and of the folders
	 *                       that they are copies of
	 * @throws SessionRefusedException if the command names such a file
	 * @throws IOException             if a path cannot be read
	 */
	void requireNoSubfolderFile(List<Path> projectFolders) throws IOException
	{
		Set<String> programNames = findProgramNames(command);
		List<String> names = findArgumentFileNames(command, environment, platform).stream().
			filter(name -> !programNames.contains(name)).
			toList();
		SubfolderFileCheck.requireNoneNamed(named, names, List.of(command.directory().orElse(command.home())),
			projectFolders);
	}

	/**
	 * Returns the files that the command's credential can come from: each existing regular file that an argument names by
	 * an absolute path, a path under {@code ~/} or a relative path, as {@link ShellCommand#fileNameCandidates(List)}
	 * reads the arguments, apart from a program that the command runs and that other users may use. A relative path is
	 * read against the folder that the command runs in. A word that the command also uses to name a program or a script
	 * file is not read as a relative path.
	 * <p>
	 * On Windows, a path such as {@code /c/keys/key} names {@code C:/keys/key}, as {@link CommandPaths#findDrivePath}
	 * reads it. A native program opens a path whose root names no drive, such as {@code /c/keys/key} or
	 * {@code \keys\key}, on the drive of the folder that the command runs in, so the file there is returned too. A
	 * drive-relative path of that folder's drive, such as {@code C:keys\key}, is a relative path. Each part of an
	 * argument is read as {@link CommandPaths#toOpenedNames} reads it, so on Windows {@code keys\key::$DATA} names
	 * {@code keys\key}.
	 *
	 * @param command     the command, whose home folder {@code ~/} names and whose working folder, or else that home
	 *                    folder, a relative path starts at
	 * @param environment the runner's environment, whose {@code PATH} leads to a program that the command names without a
	 *                    folder
	 * @param platform    the platform that the runner runs on
	 * @return the files, each once
	 * @throws SessionRefusedException if on Windows {@link CommandPaths#toOpenedName} or
	 *                                 {@link WildcardNames#requireNoMatchingFile} refuses a part of the command, or
	 *                                 {@link CommandPaths#requireSameDrive} one that an argument names
	 * @throws IOException             if the metadata of a program cannot be read, or a symbolic link
	 */
	static List<Path> findCommandSources(CodexLoginPlan.Command command, Map<String, String> environment,
		Platform platform) throws IOException
	{
		Set<String> codes = ShellCommand.findShellCodes(line(command));
		List<String> names = CommandPaths.toOpenedNames(ShellCommand.fileNameCandidates(line(command)), codes, platform);
		WildcardNames.requireNoMatchingFile(names, codes, List.of(command.directory().orElse(command.home())),
			name -> findNamedFile(name, command.home(), platform), platform);
		Set<Path> publicPrograms = new HashSet<>();
		for (ShellCommand.ProgramWord word : programWords(command))
		{
			if (word.lookup() != ShellCommand.Lookup.PROGRAM || word.expands())
				continue;
			Optional<Path> program = findNamedFile(word.text(), command.home(), platform);
			if (program.isPresent() && SecretFile.isOpenToOthers(program.get()))
				publicPrograms.add(program.get().normalize());
		}
		Set<Path> files = new LinkedHashSet<>();
		for (Path file : namedFiles(command, platform))
		{
			if (Files.isRegularFile(file) && !publicPrograms.contains(file.normalize()))
				files.add(file.normalize());
		}
		files.addAll(findRelativeFiles(command, environment, platform));
		return List.copyOf(files);
	}

	/**
	 * Returns the key files that a command names by an absolute path or a path under {@code ~/} and by no path that it
	 * reads from its working folder: the files of {@link #findCommandSources} that the command neither runs nor names in
	 * that way, apart from a file that another user owns and every user may read. The command reads such a file where the
	 * path leads.
	 *
	 * @param command     the command, as {@link #findCommandSources} takes it
	 * @param environment the runner's environment
	 * @param platform    the platform that the runner runs on
	 * @return the files, each once
	 * @throws IOException as {@link #findCommandSources} throws it
	 */
	static List<Path> findAbsoluteKeys(CodexLoginPlan.Command command, Map<String, String> environment,
		Platform platform) throws IOException
	{
		Set<Path> runFiles = findRunFiles(command, platform);
		Set<Path> relativeFiles = new HashSet<>();
		for (Path file : findRelativeFiles(command, environment, platform))
			relativeFiles.add(file.toRealPath());
		List<Path> keys = new ArrayList<>();
		for (Path file : findCommandSources(command, environment, platform))
		{
			boolean isKey = !runFiles.contains(file) && !SecretFile.isPublicFileOfAnotherUser(file);
			if (isKey && !relativeFiles.contains(file.toRealPath()))
				keys.add(file);
		}
		return List.copyOf(keys);
	}

	/**
	 * Finds the existing files that the command's arguments name by paths that are read from the folder that the command
	 * runs in: relative paths and, on Windows, paths whose root names no drive, such as {@code \keys\key} or
	 * {@code /c/keys/key}, which a native program opens on that folder's drive. A name that is also one of the command's
	 * words for a program or a script file is left out. A part of an argument that starts with {@code ~} is not read as a
	 * relative path:
	 * {@link ShellCommand#fileNameCandidates(List)} returns a path under {@code ~/} as one under {@code ./~/} too.
	 *
	 * @param command     the command
	 * @param environment the runner's environment
	 * @param platform    the platform that the runner runs on
	 * @return the files, normalized, in the order of the arguments
	 * @throws SessionRefusedException if {@link CommandPaths#requireSameDrive} refuses a name
	 * @throws IOException             if the file of the command's program cannot be read
	 */
	private static List<Path> findRelativeFiles(CodexLoginPlan.Command command, Map<String, String> environment,
		Platform platform) throws IOException
	{
		Set<String> programNames = findProgramNames(command);
		Path folder = command.directory().orElse(command.home());
		List<Path> files = new ArrayList<>();
		for (String name : findArgumentFileNames(command, environment, platform))
		{
			CommandPaths.requireSameDrive(name, folder, platform);
			if (name.startsWith("~") || programNames.contains(name))
				continue;
			try
			{
				Path path = Path.of(name);
				if (!CommandPaths.isReadFromFolder(path, folder))
					continue;
				Path file = folder.resolve(path);
				if (Files.isRegularFile(file))
					files.add(file.normalize());
			}
			catch (InvalidPathException _)
			{
				// A part of a command that the platform cannot read as a path names no file
			}
		}
		return files;
	}

	/**
	 * Returns the command's words that name a program or a script file.
	 *
	 * @param command the command
	 * @return the words' texts
	 */
	private static Set<String> findProgramNames(CodexLoginPlan.Command command)
	{
		Set<String> programNames = new HashSet<>();
		for (ShellCommand.ProgramWord word : programWords(command))
			programNames.add(word.text());
		return programNames;
	}

	/**
	 * Returns the parts of a command that may name a file: the parts that
	 * {@link ShellCommand#fileNameCandidates(List)} reads, narrowed as {@link ApprovedKeyHelperPrograms#findFileNames}
	 * decides. Each part is read as {@link CommandPaths#toOpenedNames} reads it.
	 *
	 * @param command     the command
	 * @param environment the runner's environment
	 * @param platform    the platform that the runner runs on
	 * @return the parts
	 * @throws SessionRefusedException if {@link CommandPaths#toOpenedNames} refuses a part
	 * @throws IOException             if the file of the command's program cannot be read
	 */
	private static List<String> findArgumentFileNames(CodexLoginPlan.Command command, Map<String, String> environment,
		Platform platform) throws IOException
	{
		List<String> candidates = ShellCommand.fileNameCandidates(line(command));
		Set<String> parts = new LinkedHashSet<>();
		for (Optional<Path> programFile : findProgramFiles(command, environment, platform))
		{
			parts.addAll(ApprovedKeyHelperPrograms.findFileNames(platform, line(command), programFile.orElse(null),
				candidates));
		}
		return CommandPaths.toOpenedNames(List.copyOf(parts), ShellCommand.findShellCodes(line(command)), platform);
	}

	/**
	 * Finds the programs and script files that a command runs and names by an absolute path or by a path under
	 * {@code ~/}.
	 *
	 * @param command  the command, whose home folder {@code ~/} names
	 * @param platform the platform that the runner runs on; on Windows, a path such as {@code /c/tools} names
	 *                 {@code C:/tools}
	 * @return the files, normalized, which need not exist
	 */
	static Set<Path> findRunFiles(CodexLoginPlan.Command command, Platform platform)
	{
		Set<Path> files = new HashSet<>();
		for (ShellCommand.ProgramWord word : programWords(command))
		{
			if (word.expands())
				continue;
			findNamedFile(word.text(), command.home(), platform).ifPresent(file -> files.add(file.normalize()));
		}
		return files;
	}

	/**
	 * Refuses a command whose program is not approved for a key helper with the command's arguments, as
	 * {@link ApprovedKeyHelperPrograms} decides. Each file that may run for the program must pass, as
	 * {@link #findFilesRunFor} lists them.
	 *
	 * @param json     the parser of the file of added programs
	 * @param readings what the commands of each session above the launched one may write
	 * @throws SessionRefusedException if the platform cannot name the program, or the program is not approved
	 * @throws IOException             if the program's file, a symbolic link or the file of added programs cannot be read
	 */
	void requireApprovedProgram(JsonMapper json, List<ParentPolicy> readings)
		throws IOException, SessionRefusedException
	{
		parseProgram();
		ApprovedKeyHelperPrograms approved = new ApprovedKeyHelperPrograms(json, environment, platform);
		try
		{
			for (Optional<Path> programFile : findProgramFiles(command, environment, platform))
				approved.requireApproved(line(command), programFile.orElse(null), readings, SCRIPT_RECOVERY);
		}
		catch (PolicyRefusal e)
		{
			SessionRefusedException refusal = refusal(e.reason(), e.fix());
			refusal.initCause(e);
			throw refusal;
		}
	}

	/**
	 * Finds the files of the command's program: those that may run for a program that the command names by an absolute
	 * path or a path under {@code ~/}, as {@link #findFilesRunFor} lists them, or the one that {@code PATH} leads to from
	 * a name without a folder.
	 *
	 * @param command     the command
	 * @param environment the runner's environment
	 * @param platform    the platform that the runner runs on
	 * @return each existing file's absolute path; the named path if no such file exists; one empty value if the program
	 *   leads to no file in one of these ways
	 */
	private static List<Optional<Path>> findProgramFiles(CodexLoginPlan.Command command, Map<String, String> environment,
		Platform platform)
	{
		Optional<Path> named = findNamedFile(command.program(), command.home(), platform);
		if (named.isPresent())
		{
			List<Optional<Path>> existing = findFilesRunFor(named.get(), environment, platform).stream().
				filter(Files::isRegularFile).
				map(Optional::of).
				toList();
			if (existing.isEmpty())
				return List.of(named);
			return existing;
		}
		try
		{
			// A search that finds nothing returns the name itself
			Path found = Path.of(platform.findProgram(command.program(), environment));
			return List.of(Optional.of(found).filter(Path::isAbsolute));
		}
		catch (InvalidPathException _)
		{
			// A program that the platform cannot read as a path names no file
			return List.of(Optional.empty());
		}
	}

	/**
	 * Returns the files that may run for a program that a command names by its path. On Windows, the shell of Git for
	 * Windows runs the file under the exact path, or the {@code .exe} file of that path when no file has the exact one.
	 * Windows itself, and so {@code cmd.exe}, adds an extension to a path without one, as
	 * {@link Platform#findProgram} does, so it runs {@code print-key.exe} for {@code print-key} even when both exist.
	 *
	 * @param program     the program's absolute path, as the command names it
	 * @param environment the runner's environment
	 * @param platform    the platform that the runner runs on
	 * @return the files, which need not exist
	 */
	private static List<Path> findFilesRunFor(Path program, Map<String, String> environment, Platform platform)
	{
		if (!platform.isWindows())
			return List.of(program);
		return Stream.of(program, Path.of(program + ".exe"),
			Path.of(platform.findProgram(program.toString(), environment))).
			distinct().
			toList();
	}

	/**
	 * Checks that the command names no program or script file by a relative path, that {@code PATH} names no folder by
	 * one, and that the command uses nothing that the commands of some sessions may change. That covers what an argument
	 * names, as {@link UnsandboxedCommandCheck#requireUnchangeableArguments} reads it: every existing file or folder,
	 * and, for a path that starts with {@code ~}, also the file of that name that does not exist yet in the folder that
	 * the command runs in. A relative name of an argument is one in that folder. Under a session with a sandbox on
	 * Windows, no argument may hold a path that starts with {@code /} and names no drive, except {@code /dev/null} as
	 * {@link UnsandboxedCommandCheck#requireNamedDrives} allows it, and no word may hold a path that starts with two
	 * separators, as {@link UnsandboxedCommandCheck#requireNoUncPaths} reads it, and neither may the folder that the
	 * command runs in, its home or an entry of {@code PATH}, as {@link UnsandboxedCommandCheck#requireNoUncFolders} reads
	 * them.
	 * The folders in which the command looks up a pattern of file names must be unchangeable too, as
	 * {@link UnsandboxedCommandCheck#requireUnchangeablePatterns} decides.
	 *
	 * @param readings what the commands of each session that must not change what the command uses may write: the
	 *                 sessions above the launched one, or the launched session itself
	 * @return if a session has a sandbox, the file of the command's program: the one that {@code PATH} leads to from a
	 *   bare name; empty if no session has a sandbox
	 * @throws SessionRefusedException if the platform cannot name the program; if a word of the command that names a
	 *                                 program or script file, or an entry of {@code PATH}, is a relative path; if a
	 *                                 session's commands may change what the command uses; or if a session has a sandbox
	 *                                 and a word that names a program or script file holds an expansion, {@code PATH}
	 *                                 leads a bare name of the program to no file, or on Windows an argument holds a path
	 *                                 that starts with {@code /} and names no drive, other than a {@code /dev/null} that
	 *                                 {@link UnsandboxedCommandCheck#requireNamedDrives} allows, a word, the folder that
	 *                                 the command
	 *                                 runs in, its home or an entry of {@code PATH} starts with two separators,
	 *                                 {@link CommandPaths#requireSameDrive} refuses a relative name of an argument, or
	 *                                 {@link CommandPaths#toOpenedName} or
	 *                                 {@link WildcardNames#requireNoMatchingFile} a name of one
	 * @throws IOException             if a path cannot be read
	 */
	Optional<Path> requireUnchangeable(List<ParentPolicy> readings) throws IOException
	{
		String program = command.program();
		Path path = parseProgram();
		Path fileName = path.getFileName();
		boolean bareName = fileName != null && fileName.toString().equals(program);
		if (!(path.isAbsolute() || bareName))
			throw relativePathRefusal(program);
		List<ShellCommand.ProgramWord> words = programWords(command);
		// The refusal's first words name the setting and its file, so the check calls it "the command"
		UnsandboxedCommandCheck check = new UnsandboxedCommandCheck(environment, readings, "the command");
		try
		{
			// Ahead of the relative paths, so that a share's name is refused as one on every platform
			check.requireNoUncPaths(words.stream().map(ShellCommand.ProgramWord::text).toList(), platform);
			for (ShellCommand.ProgramWord word : words)
				requireNoRelativePath(word);
			// The command's ~ paths lead below the home, whichever folder it runs in
			check.requireNoUncFolders(List.of(command.directory().orElse(command.home()), command.home()), platform);
			check.requireAbsoluteSearchPath();
			if (readings.stream().noneMatch(ParentPolicy::sandboxed))
				return Optional.empty();

			// On Windows, the lookup adds the file extension that the login service would otherwise choose by its own rules
			Path found = Path.of(platform.findProgram(program, environment));
			if (bareName)
			{
				check.requireTrustedBareName(program);
				// Refuses a name that PATH leads to no file, which the check above passes
				check.requireTrustedProgramOnPath(program);
			}
			else
				check.requireTrustedFile(found);
			check.requireTrustedSearchPath();
			if (launcher != null)
				check.requireTrustedFile(launcher);
			for (ShellCommand.ProgramWord word : words)
				requireTrustedProgram(word, check);
			check.requireUnchangeableWindowsShellPrograms(ShellCommand.findWindowsShellNames(line(command)),
				name -> findNamedFile(name, command.home(), platform), platform);
			requireUnchangeableNamedFiles(check);
			requireUnchangeableArguments(check);
			return Optional.of(found).filter(Path::isAbsolute);
		}
		catch (PolicyRefusal e)
		{
			throw new SessionRefusedException("CAT does not start the session, because of " + named + ", which runs " +
				"outside every sandbox: " + e.getMessage(), e);
		}
	}

	/**
	 * Returns the command's program as a path.
	 *
	 * @return the path, which for a bare name holds only that name
	 * @throws SessionRefusedException if the platform cannot name the program
	 */
	private Path parseProgram() throws SessionRefusedException
	{
		String program = command.program();
		try
		{
			return Path.of(program);
		}
		catch (InvalidPathException e)
		{
			throw new SessionRefusedException("CAT does not start the session: " + named + " runs a program that this " +
				"platform cannot name: " + program + ". Correct the command in that file.", e);
		}
	}

	/**
	 * Returns the words of a command that name a program or a script file.
	 *
	 * @param command the command
	 * @return the words
	 */
	private static List<ShellCommand.ProgramWord> programWords(CodexLoginPlan.Command command)
	{
		return ShellCommand.programWords(line(command));
	}

	/**
	 * Returns a command's program followed by its arguments.
	 *
	 * @param command the command
	 * @return the words of the command, as the program receives them
	 */
	private static List<String> line(CodexLoginPlan.Command command)
	{
		List<String> line = new ArrayList<>();
		line.add(command.program());
		line.addAll(command.arguments());
		return line;
	}

	/**
	 * Returns the files that the command's arguments name by an absolute path or a path under {@code ~/}, in each part of
	 * an argument that may name a file.
	 *
	 * @param command  the command
	 * @param platform the platform that the runner runs on
	 * @return the files, which need not exist, in the order of the arguments, each once
	 * @throws SessionRefusedException if {@link CommandPaths#toOpenedNames} refuses a part
	 */
	private static Set<Path> namedFiles(CodexLoginPlan.Command command, Platform platform)
		throws SessionRefusedException
	{
		Set<Path> files = new LinkedHashSet<>();
		List<String> names = CommandPaths.toOpenedNames(ShellCommand.fileNameCandidates(line(command)),
			ShellCommand.findShellCodes(line(command)), platform);
		for (String name : names)
			findNamedFile(name, command.home(), platform).ifPresent(files::add);
		return files;
	}

	/**
	 * Returns the file that a part of a command names by an absolute path or by a path under {@code ~/}.
	 *
	 * @param word     the part of the command
	 * @param home     the folder that {@code ~/} names, or on Windows {@code ~\}, as
	 *                 {@link CommandPaths#findHomeRelative} reads it
	 * @param platform the platform that the runner runs on; on Windows, a path such as {@code /c/tools} is absolute too
	 *                 and names {@code C:/tools}, as the shell of Git for Windows reads it
	 * @return the file, which need not exist, or empty if the part names no file in one of these ways, which includes a
	 *   Windows path that starts with {@code /} and names no drive
	 */
	private static Optional<Path> findNamedFile(String word, Path home, Platform platform)
	{
		try
		{
			Optional<String> belowHome = CommandPaths.findHomeRelative(word, platform);
			if (belowHome.isPresent())
				return Optional.of(home.resolve(belowHome.get()));
			String path = word;
			if (platform.isWindows())
				path = CommandPaths.findDrivePath(word).orElse(word);
			return Optional.of(Path.of(path)).filter(Path::isAbsolute);
		}
		catch (InvalidPathException _)
		{
			// A part of a command that the platform cannot read as a path names no file
			return Optional.empty();
		}
	}

	/**
	 * Checks that a word of the command names no program or script file by a path relative to the command's working
	 * folder. A word of a shell's code that holds an expansion, or that names a home folder, passes.
	 *
	 * @param word the word that names the program or script file
	 * @throws SessionRefusedException if the word is a relative path, which is also what a bare name is when the file is
	 *                                 read from the current folder
	 */
	private void requireNoRelativePath(ShellCommand.ProgramWord word) throws SessionRefusedException
	{
		String text = word.text();
		// A shell knows what an expansion leads to only when it runs
		if (word.expands() || word.startsWithTilde() || text.isBlank() || isAbsolute(text))
			return;
		boolean isWindowsPath = platform.isWindows() && (text.contains("\\") || CommandPaths.isDriveRelative(text));
		boolean isPath = text.contains("/") || isWindowsPath;
		if (word.lookup() == ShellCommand.Lookup.CURRENT_FOLDER || isPath)
			throw relativePathRefusal(text);
	}

	/**
	 * Indicates whether a word of the command is an absolute path. A shell, such as that of Git for Windows, also reads a
	 * word that starts with {@code /} as one.
	 *
	 * @param word the word
	 * @return {@code true} for an absolute path
	 */
	private static boolean isAbsolute(String word)
	{
		if (word.startsWith("/"))
			return true;
		try
		{
			return Path.of(word).isAbsolute();
		}
		catch (InvalidPathException _)
		{
			return false;
		}
	}

	/**
	 * Checks a program or script file that the command runs under a session with a sandbox: one that it names itself, or
	 * one that the code of a shell runs. A word that holds an expansion, such as {@code $PWD/print-key} or
	 * {@code ~+/print-key}, is refused: CAT cannot tell which file it names. On Windows, a path such as
	 * {@code /c/print-key} is checked as {@code C:/print-key}, and a path that starts with {@code /} and names no drive,
	 * such as {@code /tmp/print-key}, passes unchecked, because only the shell knows where it leads. A script file that
	 * a program gets under a path such as {@code /c/print-key} is also checked where a native program opens it: on the
	 * drive of the folder that the command runs in. For a program that a word names by its path, every file that may run
	 * is checked, as {@link #findFilesRunFor} lists them.
	 *
	 * @param word  the word that names the program or script file, which is no relative path
	 * @param check the check of the command
	 * @throws PolicyRefusal if a session's commands may change the file that the word names, or if no folder of the
	 *                       {@code PATH} holds a bare name that {@code .} or {@code source} reads
	 * @throws IOException   if the file cannot be resolved
	 */
	private void requireTrustedProgram(ShellCommand.ProgramWord word, UnsandboxedCommandCheck check)
		throws IOException, PolicyRefusal
	{
		String text = word.text();
		// A shell reads every ~ prefix but ~/ as a folder that only it knows, such as ~+ for the current one
		boolean namesUnknownFolder = word.startsWithTilde() && !text.startsWith("~/");
		if (word.expands() || namesUnknownFolder)
			throw refusal("names a program or script through an expansion");
		if (text.isBlank())
			return;
		if (word.startsWithTilde() || isAbsolute(text))
		{
			Optional<Path> file = findNamedFile(text, command.home(), platform);
			if (file.isPresent())
			{
				List<Path> files = List.of(file.get());
				if (word.lookup() == ShellCommand.Lookup.PROGRAM)
					files = findFilesRunFor(file.get(), environment, platform);
				for (Path candidate : files)
					check.requireTrustedFile(candidate);
			}
			boolean isScriptAtShellPath = platform.isWindows() && word.lookup() == ShellCommand.Lookup.CURRENT_FOLDER &&
				CommandPaths.findDrivePath(text).isPresent();
			if (isScriptAtShellPath)
				check.requireTrustedFile(command.directory().orElse(command.home()).resolve(text));
		}
		else if (word.lookup() == ShellCommand.Lookup.SOURCED_FILE)
			check.requireTrustedSourcedName(text);
		else
			check.requireTrustedBareName(text);
	}

	/**
	 * Checks that the commands of no session that the check covers may change a file that the command's arguments name,
	 * whatever the command does with the file. A device or a pipe that the command names passes.
	 *
	 * @param check the check of the command
	 * @throws PolicyRefusal if a session's commands may change, replace or create one of the files
	 * @throws IOException   if a path cannot be read
	 */
	private void requireUnchangeableNamedFiles(UnsandboxedCommandCheck check) throws IOException, PolicyRefusal
	{
		for (Path file : namedFiles(command, platform))
		{
			boolean isDeviceOrPipe = Files.exists(file) && !Files.isRegularFile(file) && !Files.isDirectory(file);
			if (!isDeviceOrPipe)
				check.requireUnchangeableFile(file);
		}
	}

	/**
	 * Checks that the commands of no session that the check covers may change a file or folder that an argument names by
	 * a relative path or by a path that is attached to a short option, and that on Windows no argument names a path
	 * without its drive. On Windows, an existing file or folder that a native program opens for a path such as
	 * {@code /c/keys/key}, {@code \c\keys\key} on the drive of the folder that the command runs in, is checked too.
	 *
	 * @param check the check of the command
	 * @throws PolicyRefusal if a session's commands may change or replace one of them, or a folder in which a pattern of
	 *                       file names is looked up, create the file of a {@code ~} path in the folder that the command
	 *                       runs in, or {@link UnsandboxedCommandCheck#requireNamedDrives} refuses a path without a
	 *                       drive
	 * @throws IOException   if a path cannot be read
	 */
	private void requireUnchangeableArguments(UnsandboxedCommandCheck check) throws IOException, PolicyRefusal
	{
		List<String> candidates = findArgumentFileNames(command, environment, platform);
		Path folder = command.directory().orElse(command.home());
		check.requireNamedDrives(candidates, List.of(folder), platform);
		String recovery = SCRIPT_RECOVERY + ", then start a new session";
		Function<String, Optional<Path>> findNamed = name -> findNamedFile(name, command.home(), platform);
		check.requireUnchangeableArguments(candidates, List.of(folder), findNamed, recovery);
		check.requireUnchangeablePatterns(candidates, ShellCommand.findShellCodes(line(command)), List.of(folder),
			findNamed, platform, recovery);
		if (platform.isWindows())
		{
			// The check above reads /c/keys/key as the shell of Git for Windows does, as C:/keys/key. A native program opens
			// it as \c\keys\key on the drive of the folder that the command runs in, so read it there too
			List<String> drivePaths = candidates.stream().
				filter(name -> CommandPaths.findDrivePath(name).isPresent()).
				toList();
			check.requireUnchangeableArguments(drivePaths, List.of(folder), _ -> Optional.empty(), recovery);
		}
	}

	/**
	 * Returns the refusal of a command that names a program or script file by a relative path.
	 *
	 * @param path the relative path
	 * @return the refusal
	 */
	private SessionRefusedException relativePathRefusal(String path)
	{
		return refusal("runs " + path + ", a path relative to the command's working folder");
	}

	/**
	 * Returns the refusal of a command that CAT does not accept.
	 *
	 * @param problem what the command runs, as the predicate of a sentence whose subject is the command
	 * @return the refusal, which names the setting, its file and how to recover
	 */
	private SessionRefusedException refusal(String problem)
	{
		return refusal(problem, SCRIPT_RECOVERY);
	}

	/**
	 * Returns the refusal of a command that CAT does not accept.
	 *
	 * @param problem what the command runs, as the predicate of a sentence whose subject is the command
	 * @param fix     what the user does to recover, as one or more sentences without the last one's final period
	 * @return the refusal, which names the setting, its file and how to recover
	 */
	private SessionRefusedException refusal(String problem, String fix)
	{
		return new SessionRefusedException("CAT does not start the session: " + named + " " + problem + ". " + fix +
			", then start the session again.");
	}
}
