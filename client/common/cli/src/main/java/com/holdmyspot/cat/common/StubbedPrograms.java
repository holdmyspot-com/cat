package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.holdmyspot.cat.common.secrets.StubbedProgramsSecrets;

/**
 * Finds the real programs that the stubs of a {@link StubDirectory} stand in for, so that a runner can deny them to
 * its session's commands. Putting the stubs first on the command search path does not keep a command from running the
 * real program through another search path or by the program's path. A sandbox that denies reading a file also keeps a
 * command from running it, copying it or loading it.
 * <p>
 * A stub that has to run the real program of its own name, such as one that records its arguments and then passes them
 * on, keeps that program out of the result with a marker line, as {@code find} describes.
 */
public final class StubbedPrograms
{
	/**
	 * The text by which the author of a stub states that the stub runs the real program of its own name, so the session
	 * must be able to run that program. A stub's line can hold it in a comment of any syntax, because CAT looks only for
	 * the text.
	 */
	public static final String ALLOW_REAL_PROGRAM_MARKER = "cat:real-program-allowed";
	/**
	 * The directories in which an operating system or a common package manager puts programs. A command can name them
	 * by path although the session's command search path leaves them out.
	 */
	private static final List<String> SYSTEM_DIRECTORIES = List.of("/usr/local/sbin", "/usr/local/bin", "/usr/sbin",
		"/usr/bin", "/sbin", "/bin", "/snap/bin", "/opt/homebrew/bin");
	/**
	 * The directories of a home directory in which installers put the user's own programs.
	 */
	private static final List<String> HOME_DIRECTORIES = List.of(".local/bin", "bin");
	/**
	 * The programs that a harness runs each command of its session through, and {@code env}, which runs the interpreter
	 * of a script whose first line is like {@code #!/usr/bin/env node}.
	 */
	private static final List<String> SHELLS = List.of("sh", "bash", "zsh", "env");
	/**
	 * The command names of the programs that are known to pick what they do from the name that they are run by, as
	 * {@code rustup} runs as {@code cargo}. Other commands are links to such a program, so it is checked for them even
	 * when a stub has the program's own name.
	 */
	private static final List<String> DISPATCHERS = List.of("rustup", "snap", "mise", "asdf", "busybox");
	/**
	 * The extensions, in lower case, of the files that Windows or a shell on Windows runs by a name without one.
	 */
	private static final List<String> WINDOWS_EXTENSIONS = List.of("", ".com", ".exe", ".bat", ".cmd", ".ps1");
	/**
	 * The start of a path that Git Bash writes for a Windows drive, as in {@code /c/Users}, with the drive letter.
	 */
	private static final Pattern GIT_BASH_DRIVE = Pattern.compile("/([A-Za-z])/");
	/**
	 * How much of a script is searched for the program that it starts.
	 */
	private static final int MAXIMUM_SCRIPT_BYTES = 8192;
	/**
	 * The version that ends the name of a program, as in {@code python3.13} or {@code gcc-14}.
	 */
	private static final Pattern VERSION_SUFFIX = Pattern.compile("[-.]?\\d+(?:\\.\\d+)*$");
	/**
	 * A path that a script which a Node package manager wrote names relative to the script's own directory. The path
	 * has a directory, unlike that of an interpreter beside the script, with which other scripts start too.
	 */
	private static final Pattern RELATIVE_TARGET = Pattern.compile(
		"(?:%dp0%|%~dp0|\\$basedir\\w*)[\"']*[\\\\/]?[\"']*([^\"'\\s%*\\\\/]+[\\\\/][^\"'\\s%*]+)");

	static
	{
		StubbedProgramsSecrets.setStubbedProgramsAccess(StubbedPrograms::findNamedPaths);
	}

	private final Platform platform;
	private final Map<String, String> environment;
	private final List<Path> folders;
	/**
	 * The files that the session needs to run any command, which the search leaves out.
	 */
	private final Set<Path> needed = new LinkedHashSet<>();
	/**
	 * The files of the visited programs that start no further program, such as native programs.
	 */
	private final Set<Path> ends = new LinkedHashSet<>();

	/**
	 * Creates a search.
	 *
	 * @param directory   the stub directory
	 * @param platform    the platform that the session runs on
	 * @param environment the environment of the session's caller
	 * @throws IOException if the stub directory cannot be read
	 */
	private StubbedPrograms(Path directory, Platform platform, Map<String, String> environment) throws IOException
	{
		this.platform = platform;
		this.environment = platform.environment(environment);
		this.folders = folders(directory.toRealPath());
		for (String shell : SHELLS)
		{
			for (Path file : files(shell))
				needed.add(file.toRealPath());
		}
	}

	/**
	 * Returns every file through which a command could run the real program of one of a directory's stubs: each program
	 * of the stub's name on the caller's command search path, in the operating system's directories of programs and in
	 * the home directory's; the file that a link leads to; and the program that a script of the name starts, when a
	 * Node package manager wrote the script or the script names a program of the same name by its absolute path. The
	 * harness's own program is included if the directory holds a stub of the harness.
	 * <p>
	 * Outside Windows, an absolute path that names a program in a script starts at the root directory, holds at least
	 * one directory and no space, and ends with the program's command name, as in {@code /opt/tools/name}.
	 * <p>
	 * On Windows, such a path starts with a drive letter, as in {@code C:\tools\name} and {@code D:/name}, or at the
	 * root directory with at least one directory. The name matches in any case and may have an extension that Windows
	 * runs, as in {@code name.exe}. A path through a directory whose name holds a space or an apostrophe is found only
	 * if a quote follows the path, and an apostrophe in such a name has to follow a letter, digit or underscore, as in
	 * {@code O'Brien}. A first directory of one letter is the drive of that letter, as Git Bash writes it:
	 * {@code /c/tools/name} is {@code C:/tools/name}. A path without an extension stands for the file of that name with
	 * each extension that Windows runs, and for the file without one.
	 * <p>
	 * A stub with a line that holds the text {@code cat:real-program-allowed} has to run the real program of its own
	 * name, so none of the files that are found for that name are returned, and a link among them does not refuse the
	 * stubs. If several stub files have one command name, this holds only if each of them has such a line. The stubs are
	 * refused if a file that is found for a name without the line is also found for a name with it, because denying that
	 * file would keep the stub with the line from running its real program.
	 * <p>
	 * Two kinds of file are left out, because the session could not run any command without them: one that is also a
	 * shell or {@code env}, as in a system whose commands are links to one program, and, when {@code runsCommands} is
	 * {@code true}, the harness's own program, to which the scripts that start the harness lead.
	 * <p>
	 * Denying a program denies it to every command name that leads to it. The stubs are therefore refused if another
	 * command name in the directories above leads to a program to deny that was found as a symbolic link, or whose file
	 * is a known dispatcher ({@code rustup}, {@code snap}, {@code mise}, {@code asdf} or {@code busybox}), which picks
	 * what it does from the name it is run by, even when a stub has the dispatcher's own name. A name that contains the
	 * name of a stub without the line above, less its version, counts as that stub's: for a stub {@code python3}, the
	 * names {@code python} and {@code python3.13} are not other ones. Any other program is denied without this check, so
	 * a second name of it, such as {@code slogin} for {@code ssh}, is denied with it.
	 *
	 * @param directory    the stub directory
	 * @param harness      the command name of the harness that runs the session, such as {@code claude}
	 * @param executable   the name or path of the program that the harness starts from
	 * @param runsCommands {@code true} if the harness starts each sandboxed command through its own program inside
	 *                     the sandbox
	 * @param platform     the platform that the session runs on
	 * @param environment  the environment of the session's caller, which names the command search path and the home
	 *                     directory
	 * @return the files, each once, all of which exist and are outside {@code directory}
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} or {@code executable} are blank
	 * @throws IOException              if the stub directory, a stub or a program cannot be read, if denying a program
	 *                                  of a stub would break other commands, or if a stub without the line stands in
	 *                                  for a file that a stub with it stands in for; the message names the stubs, the
	 *                                  program and any such command names
	 */
	public static List<Path> find(Path directory, String harness, String executable, boolean runsCommands,
		Platform platform, Map<String, String> environment) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(executable, "executable").isNotBlank();
		requireThat(platform, "platform").isNotNull();
		requireThat(environment, "environment").isNotNull();
		StubbedPrograms search = new StubbedPrograms(directory, platform, environment);
		Set<Path> own = search.harnessPrograms(harness, executable);
		if (runsCommands)
			search.needed.addAll(search.ends);
		Map<Path, String> denied = new LinkedHashMap<>();
		Map<Path, String> allowed = new LinkedHashMap<>();
		Set<String> deniedNames = new LinkedHashSet<>();
		for (Map.Entry<String, Boolean> stub : readStubs(directory, platform).entrySet())
		{
			String name = stub.getKey();
			boolean runsRealProgram = stub.getValue();
			Map<Path, String> programs = denied;
			if (runsRealProgram)
				programs = allowed;
			else
				deniedNames.add(name);
			for (Path file : search.files(name))
				search.add(file, name, programs);
			if (name.equals(harness))
			{
				for (Path file : own)
					search.add(file, name, programs);
			}
		}
		requireSeparatePrograms(denied, allowed);
		search.requireUnsharedTargets(denied, deniedNames);
		return List.copyOf(denied.keySet());
	}

	/**
	 * Returns the command names that a directory's stubs have, which are the names whose real programs {@code find}
	 * stands in for.
	 *
	 * @param directory the stub directory
	 * @param platform  the platform that the session runs on
	 * @return the names, each once, in the order of the stubs' file names
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the directory or a stub cannot be read
	 */
	public static List<String> commandNames(Path directory, Platform platform) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(platform, "platform").isNotNull();
		return List.copyOf(readStubs(directory, platform).keySet());
	}

	/**
	 * Refuses the stubs if a file to deny is one that a stub with {@code ALLOW_REAL_PROGRAM_MARKER} stands in for.
	 *
	 * @param denied  the files to deny, each with the name of the stub that it is found for
	 * @param allowed the files that the stubs with the marker stand in for, each with the name of its stub
	 * @throws IOException if the stubs are refused
	 */
	private static void requireSeparatePrograms(Map<Path, String> denied, Map<Path, String> allowed) throws IOException
	{
		for (Map.Entry<Path, String> program : denied.entrySet())
		{
			String allowedStub = allowed.get(program.getKey());
			if (allowedStub != null)
			{
				throw new IOException("The stub " + program.getValue() + " stands in for " + program.getKey() +
					", which the stub " + allowedStub + " stands in for too and keeps runnable by its line " +
					ALLOW_REAL_PROGRAM_MARKER + ". Add that line to the stub " + program.getValue() + ", or remove one " +
					"of the two stubs.");
			}
		}
	}

	/**
	 * Refuses the stubs if denying one of the programs would break other commands, as {@code find} describes.
	 *
	 * @param programs the files to deny, each with the name of the stub that it is found for
	 * @param stubs    the command names of the stubs
	 * @throws IOException if the stubs are refused or a program or directory cannot be read
	 */
	private void requireUnsharedTargets(Map<Path, String> programs, Set<String> stubs) throws IOException
	{
		Map<Path, Path> targets = new LinkedHashMap<>();
		for (Path program : programs.keySet())
		{
			Path target = program.toRealPath();
			boolean isLink = Files.isSymbolicLink(program);
			boolean isDispatcher = DISPATCHERS.contains(commandName(target.getFileName().toString(), platform));
			if (isLink || isDispatcher)
				targets.putIfAbsent(target, program);
		}
		if (targets.isEmpty())
			return;
		Map<Path, Set<String>> others = otherCommands(targets.keySet(), stubs);
		for (Map.Entry<Path, Path> entry : targets.entrySet())
		{
			Path target = entry.getKey();
			Path program = entry.getValue();
			Set<String> names = others.get(target);
			if (names != null)
			{
				String standsInFor = target.toString();
				if (Files.isSymbolicLink(program))
					standsInFor = program + ", a link to " + target;
				throw new IOException("The stub " + programs.get(program) + " stands in for " + standsInFor +
					", which also runs as " + String.join(", ", names) + ". Denying that program to the session would " +
					"break those commands. Remove the stub, or stub each of those names too.");
			}
		}
	}

	/**
	 * Returns the command names, other than those of the stubs, that lead to programs. A name that contains a stub's
	 * name without its version counts as that stub's.
	 *
	 * @param targets the real paths of the programs
	 * @param stubs   the command names of the stubs
	 * @return the names that lead to each program, in alphabetical order; a program that only the stubs' names lead to
	 *   has no entry
	 * @throws IOException if a directory cannot be read
	 */
	private Map<Path, Set<String>> otherCommands(Set<Path> targets, Set<String> stubs) throws IOException
	{
		List<String> stems = new ArrayList<>();
		for (String stub : stubs)
		{
			String stem = VERSION_SUFFIX.matcher(stub).replaceFirst("");
			if (stem.isEmpty())
				stem = stub;
			stems.add(stem);
		}
		Map<Path, Set<String>> commands = new LinkedHashMap<>();
		for (Path folder : folders)
		{
			try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder.toRealPath()))
			{
				for (Path entry : entries)
				{
					String name = commandName(entry.getFileName().toString(), platform);
					if (stems.stream().anyMatch(name::contains))
						continue;
					Path file = entry;
					if (Files.isSymbolicLink(entry))
					{
						try
						{
							file = entry.toRealPath();
						}
						catch (IOException _)
						{
							// A link that leads nowhere runs no program
							continue;
						}
					}
					if (targets.contains(file))
						commands.computeIfAbsent(file, _ -> new TreeSet<>()).add(name);
				}
			}
			catch (AccessDeniedException _)
			{
				// A directory that the user may not list shows no command names
			}
		}
		return commands;
	}

	/**
	 * Reads a directory's stubs.
	 *
	 * @param directory the stub directory
	 * @param platform  the platform that the session runs on
	 * @return each command name that has a stub, in the order of the stubs' file names, with {@code true} if every stub
	 *   file of that name holds {@code ALLOW_REAL_PROGRAM_MARKER}
	 * @throws IOException if the directory or a stub cannot be read
	 */
	private static Map<String, Boolean> readStubs(Path directory, Platform platform) throws IOException
	{
		Map<String, Boolean> stubs = new LinkedHashMap<>();
		try (Stream<Path> entries = Files.list(directory))
		{
			for (Path entry : entries.filter(Files::isRegularFile).sorted().toList())
			{
				// A stub is a short script that a test's author wrote, so reading it whole takes little memory
				boolean allows = Files.readString(entry, ISO_8859_1).contains(ALLOW_REAL_PROGRAM_MARKER);
				stubs.merge(commandName(entry.getFileName().toString(), platform), allows, Boolean::logicalAnd);
			}
		}
		return stubs;
	}

	/**
	 * Returns the command name that runs a file.
	 *
	 * @param fileName the file's name
	 * @param platform the platform that runs the file
	 * @return the name, without the extension that Windows runs
	 */
	private static String commandName(String fileName, Platform platform)
	{
		String name = fileName;
		if (platform.isWindows())
		{
			String lowerCase = name.toLowerCase(Locale.ROOT);
			for (String extension : WINDOWS_EXTENSIONS)
			{
				if (!extension.isEmpty() && lowerCase.endsWith(extension))
					name = lowerCase.substring(0, lowerCase.length() - extension.length());
			}
		}
		return name;
	}

	/**
	 * Returns the directories that may hold the real programs.
	 *
	 * @param stubs the real path of the stub directory, which is left out
	 * @return the directories, which exist
	 * @throws IOException if a directory's real path cannot be read
	 */
	private List<Path> folders(Path stubs) throws IOException
	{
		String separator = ":";
		if (platform.isWindows())
			separator = ";";
		List<String> names = new ArrayList<>(List.of(environment.getOrDefault("PATH", "").split(separator)));
		if (!platform.isWindows())
			names.addAll(SYSTEM_DIRECTORIES);
		String home = environment.getOrDefault(platform.homeVariable(), "");
		if (!home.isBlank())
		{
			for (String name : HOME_DIRECTORIES)
				names.add(home + "/" + name);
		}
		Set<Path> result = new LinkedHashSet<>();
		for (String name : names)
		{
			if (name.isBlank())
				continue;
			Path folder;
			try
			{
				folder = Path.of(name.strip()).toAbsolutePath().normalize();
			}
			catch (InvalidPathException _)
			{
				// A folder that the platform cannot name holds no program
				continue;
			}
			if (Files.isDirectory(folder) && !folder.toRealPath().equals(stubs))
				result.add(folder);
		}
		return List.copyOf(result);
	}

	/**
	 * Returns the files that a command name runs in the directories that may hold real programs.
	 *
	 * @param name the command name
	 * @return the files, which exist
	 */
	private List<Path> files(String name)
	{
		List<Path> files = new ArrayList<>();
		for (Path folder : folders)
		{
			for (String extension : extensions())
			{
				Path file = folder.resolve(name + extension);
				if (Files.isRegularFile(file))
					files.add(file);
			}
		}
		return files;
	}

	/**
	 * Returns the extensions of the files that the platform runs by a name without one.
	 *
	 * @return the extensions, of which the empty one stands for the name itself
	 */
	private List<String> extensions()
	{
		if (platform.isWindows())
			return WINDOWS_EXTENSIONS;
		return List.of("");
	}

	/**
	 * Returns the program that the harness starts from and the programs that lie behind it.
	 *
	 * @param harness    the harness's command name
	 * @param executable the name or path of the program that the harness starts from
	 * @return the programs, or an empty set if the program does not exist
	 * @throws IOException if a program cannot be read
	 */
	private Set<Path> harnessPrograms(String harness, String executable) throws IOException
	{
		Map<Path, String> programs = new LinkedHashMap<>();
		try
		{
			Path started = Path.of(platform.findProgram(executable, environment));
			if (started.isAbsolute())
				add(started, harness, programs);
		}
		catch (InvalidPathException _)
		{
			// The platform cannot name the program, so the harness does not start and no command can run it
		}
		return programs.keySet();
	}

	/**
	 * Adds a program, the file that it leads to if it is a link, and the programs that it starts if it is a script.
	 *
	 * @param program  the program's absolute path
	 * @param name     the command name that the program has
	 * @param programs receives the files, each with {@code name}
	 * @throws IOException if the program cannot be read
	 */
	private void add(Path program, String name, Map<Path, String> programs) throws IOException
	{
		if (!Files.isRegularFile(program))
			return;
		Path real = program.toRealPath();
		if (needed.contains(real) || programs.putIfAbsent(program, name) != null)
			return;
		programs.putIfAbsent(real, name);
		HarnessExecutable started = null;
		try
		{
			started = HarnessExecutable.resolve(program, platform, environment);
		}
		catch (IOException _)
		{
			// An installation of a harness that lacks its native program has nothing more to run
		}
		Set<Path> targets = scriptTargets(program, name);
		if (started != null && !started.isNative())
			targets.add(started.program());
		targets.removeIf(target -> !Files.isRegularFile(target));
		if (targets.isEmpty())
			ends.add(real);
		for (Path target : targets)
			add(target, name, programs);
	}

	/**
	 * Returns the programs that a script starts: those of a command name that it names by their absolute paths, and
	 * those that a Node package manager's script names relative to its own directory.
	 *
	 * @param program the file, which may be no script
	 * @param name    the command name
	 * @return the paths, which may not exist
	 * @throws IOException if the file cannot be read
	 */
	private Set<Path> scriptTargets(Path program, String name) throws IOException
	{
		Set<Path> targets = new LinkedHashSet<>();
		// A program that the user may run but not read is not a script
		if (!Files.isReadable(program) || isNative(program))
			return targets;
		String text = head(program);
		for (String path : findNamedPaths(text, name, platform))
		{
			try
			{
				Path target = Path.of(path).normalize();
				// A program that is named without an extension runs from the file with any extension of the platform
				if (target.getFileName().toString().equalsIgnoreCase(name))
				{
					for (String extension : extensions())
						targets.add(target.resolveSibling(name + extension));
				}
				else
					targets.add(target);
			}
			catch (InvalidPathException _)
			{
				// A path that the platform cannot name leads to no program
			}
		}
		Matcher relative = RELATIVE_TARGET.matcher(text);
		while (relative.find())
		{
			for (Path folder : List.of(program.getParent(), program.toRealPath().getParent()))
			{
				try
				{
					targets.add(folder.resolve(relative.group(1).replace('\\', '/')).normalize());
				}
				catch (InvalidPathException _)
				{
					// A path that the platform cannot name leads to no program
				}
			}
		}
		return targets;
	}

	/**
	 * Indicates whether a program is a native executable, which holds bytes that a script does not.
	 *
	 * @param program the program
	 * @return {@code true} if it is one or cannot be read
	 * @throws IOException if reading the file fails
	 */
	private static boolean isNative(Path program) throws IOException
	{
		return !Files.isReadable(program) || head(program).indexOf('\0') >= 0;
	}

	/**
	 * Returns the start of a program's file.
	 *
	 * @param program the program
	 * @return the first bytes, one character each
	 * @throws IOException if the file cannot be read
	 */
	private static String head(Path program) throws IOException
	{
		try (InputStream input = Files.newInputStream(program))
		{
			return new String(input.readNBytes(MAXIMUM_SCRIPT_BYTES), ISO_8859_1);
		}
	}

	/**
	 * Returns the absolute paths by which a script's text names programs of a command name, in the forms that
	 * {@link #find} describes. A path that is relative to a directory, such as {@code tools/name} or
	 * {@code $HOME/bin/name}, is not returned.
	 *
	 * @param script   the script's text
	 * @param name     the command name
	 * @param platform the platform that runs the script
	 * @return the paths, each once, whether or not a file is at them, with forward slashes on Windows; they are text
	 *   because the host may be unable to name a path of another platform
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code name} is blank
	 */
	private static Set<String> findNamedPaths(String script, String name, Platform platform)
	{
		requireThat(script, "script").isNotNull();
		requireThat(name, "name").isNotBlank();
		requireThat(platform, "platform").isNotNull();
		// A path does not start inside another path, a word or a variable's reference
		String boundary = "(?<![\\w}.*/-])";
		List<Pattern> patterns;
		if (platform.isWindows())
		{
			String file = Pattern.quote(name) + WINDOWS_EXTENSIONS.stream().filter(extension -> !extension.isEmpty()).
				map(Pattern::quote).collect(Collectors.joining("|", "(?:", ")?"));
			// A path after a % or ~ goes on from the directory that %NAME% or ~ stands for
			String start = boundary + "(?<![%~])(?:[a-z]:[\\\\/]|/[\\w.@+~-]+[\\\\/])";
			Pattern unquoted = Pattern.compile(start + "(?:[\\w.@+~-]+[\\\\/])*" + file + "(?![\\w./\\\\-])",
				Pattern.CASE_INSENSITIVE);
			// Only quotes let a directory's name hold spaces or apostrophes, so such a path has to end where a quote
			// follows. So that it does not run from one argument into the next, no directory in it ends in a space, which
			// Windows does not allow, or holds an apostrophe that does not follow a letter, digit or underscore, as one
			// that opens a quoted text does not.
			String directory = "(?![^\\\\/]*(?<!\\w)')[^\\x00-\\x1f\"<>:|?*/\\\\]+(?<! )[\\\\/]";
			Pattern quoted = Pattern.compile(start + "(?:" + directory + ")*" + file + "(?=[\"'])",
				Pattern.CASE_INSENSITIVE);
			patterns = List.of(unquoted, quoted);
		}
		else
			patterns = List.of(Pattern.compile(boundary + "/(?:[\\w.@+-]+/)+" + Pattern.quote(name) + "(?![\\w./-])"));

		Set<String> paths = new LinkedHashSet<>();
		for (Pattern pattern : patterns)
		{
			Matcher matcher = pattern.matcher(script);
			while (matcher.find())
			{
				String path = matcher.group();
				if (platform.isWindows())
					path = windowsPath(path);
				paths.add(path);
			}
		}
		return paths;
	}

	/**
	 * Returns a path of a Windows script in the form that Java reads on Windows.
	 *
	 * @param path the path as the script writes it
	 * @return the path with forward slashes and, if Git Bash wrote it, with its drive letter
	 */
	private static String windowsPath(String path)
	{
		String slashed = path.replace('\\', '/');
		Matcher drive = GIT_BASH_DRIVE.matcher(slashed);
		if (drive.lookingAt())
			return drive.group(1).toUpperCase(Locale.ROOT) + ":/" + slashed.substring(drive.end());
		return slashed;
	}
}
