package com.holdmyspot.cat.common.installation;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.runner.HarnessArtifact;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_16BE;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * The {@code repoint-cat-paths <project>} command: points the paths that a project's scripts and configuration files
 * saved into replaced CAT version folders at the version folder of this command.
 * <p>
 * It changes a path that leads into another version folder of this command's own installation only when the resulting
 * path exists. It changes only the folder's name, in its {@code +} or {@code -} form, and only in a script, an
 * executable or a configuration file: a file with a {@code #!} first line or a permission to execute it, a build file,
 * a file with the extension of a script or of a configuration file, or, on Windows, a file with the extension of a
 * program that Windows runs. {@code --help} lists those names and extensions. It never changes a binary file, or a
 * log, report or result: a file whose name ends in {@code .log}, or one below a folder that is named {@code log},
 * {@code logs}, {@code report}, {@code reports}, {@code result} or {@code results}, or whose name ends in
 * {@code -reports} or {@code -results}, all in any letter case.
 * <p>
 * It leaves without a word paths into the active version and existing paths into another installation. It lists on
 * standard output every other path that it leaves, with the reason: in a file that it does not change, without a
 * counterpart in the active version, into another installation's missing folder, or with a start that it cannot
 * resolve.
 * <p>
 * It searches the whole project except {@code .git}, nested checkouts, {@code .cat/sessions}, the harnesses'
 * configuration directories and binary files. Those directories are the one that holds this command's installation,
 * those that the harnesses' environment variables name and their default ones in the user's home, which {@code HOME}
 * names, or {@code USERPROFILE} on Windows. It follows no link.
 * <p>
 * It reads a file that starts with a UTF-16 byte-order mark as UTF-16, and writes a changed one back in the same
 * encoding with the mark. Such a file is binary if it holds a NUL character or is not valid UTF-16; any other file is
 * binary if it holds a NUL byte. A path whose start lies more than 4,096 bytes, or 4,096 UTF-16 code units in a file
 * with that mark, before the version folder's name has a start that it cannot resolve. A UTF-8 byte-order mark is not
 * part of a file's text: a {@code #!} line or a path may follow it.
 * <p>
 * <b>Thread Safety:</b> This class is immutable. Each replacement of a file happens in one step, but a change that
 * another process makes to a file while the command rewrites it is lost.
 */
public final class CatPathRepointer
{
	private static final String NAME = "repoint-cat-paths";
	/**
	 * The extensions, in lower case, of the scripts that a shell, an interpreter or a build tool reads. A file with one
	 * of them may change on every platform.
	 */
	private static final List<String> SCRIPT_EXTENSIONS = List.of("sh", "bash", "zsh", "ksh", "fish", "ps1", "psm1",
		"bat", "cmd", "js", "py", "mjs", "cjs", "ts", "rb", "pl", "php", "lua", "awk", "bats", "mk", "cmake", "gradle",
		"kts", "just");
	/**
	 * The extensions, in lower case, of the programs that Windows runs by name: the default entries of its
	 * {@code PATHEXT} variable. They make a file a program only on Windows: on other platforms, permission to execute it
	 * does, so only those that are also in {@code SCRIPT_EXTENSIONS} count there.
	 */
	private static final List<String> WINDOWS_PROGRAM_EXTENSIONS = List.of("com", "exe", "bat", "cmd", "vbs", "vbe",
		"js", "jse", "wsf", "wsh", "msc");
	/**
	 * The extensions, in lower case, of the configuration files. {@code env} covers a file named {@code .env}.
	 */
	private static final List<String> CONFIGURATION_EXTENSIONS = List.of("json", "jsonc", "toml", "yaml", "yml", "ini",
		"cfg", "conf", "properties", "xml", "env");
	/**
	 * The names of the files that tell a build tool or a CI service what to run.
	 */
	private static final List<String> BUILD_FILES = List.of("Makefile", "makefile", "GNUmakefile", "justfile",
		"Justfile", "Rakefile", "Dockerfile", "Containerfile", "Jenkinsfile", "CMakeLists.txt");
	/**
	 * The whole names, in any letter case, that mark a folder's files as logs, reports or results, which the command
	 * leaves.
	 */
	private static final List<String> RECORD_FOLDERS = List.of("log", "logs", "report", "reports", "result", "results");
	/**
	 * The endings, in any letter case, of a folder's name that mark its files as reports or results, which the command
	 * leaves, as in {@code surefire-reports} and {@code test-results}.
	 */
	private static final List<String> RECORD_FOLDER_SUFFIXES = List.of("-reports", "-results");
	private static final String USAGE = """
		Usage: repoint-cat-paths <project>

		Points the paths that the project's scripts and configuration files saved into replaced CAT version folders at
		the version folder of this command.

		  <project>  the absolute project folder
		  --help     prints this text

		It changes a file that has a #! first line or a permission to execute it, a build file named one of
		  %s
		and a file with one of these extensions, in any letter case:
		  scripts:              %s
		  Windows programs:     %s
		                        (on Windows only, unless also listed as scripts)
		  configuration files:  %s
		It changes no file that holds a NUL character, no *.log file, nothing in a harness's configuration folder and
		nothing below a folder whose name, in any letter case, is one of
		  %s
		or ends in %s.
		""".formatted(String.join(" ", BUILD_FILES), String.join(" ", SCRIPT_EXTENSIONS),
		String.join(" ", WINDOWS_PROGRAM_EXTENSIONS), String.join(" ", CONFIGURATION_EXTENSIONS),
		String.join(", ", RECORD_FOLDERS), String.join(" or ", RECORD_FOLDER_SUFFIXES));
	private static final int USAGE_ERROR = 2;
	/**
	 * How many characters of a file are held besides the {@code CONTEXT} on each side of them.
	 */
	private static final int CHUNK = 65_536;
	/**
	 * How many characters before and after a version folder's name may belong to the path that holds it.
	 */
	private static final int CONTEXT = 4_096;
	/**
	 * The character that the byte-order mark at the start of a UTF-16 file reads as.
	 */
	private static final char BYTE_ORDER_MARK = '\uFEFF';
	/**
	 * The UTF-8 byte-order mark as ISO 8859-1 reads it: one character for each of its bytes.
	 */
	private static final String UTF8_MARK = "\u00EF\u00BB\u00BF";
	private final Path plugin;
	private final Function<Path, HarnessInstallation> layout;
	private final ActiveVersion activeVersion;
	private final String homeVariable;
	/**
	 * Maps each environment variable that names a harness's configuration directory to that directory's default path
	 * relative to the user's home.
	 */
	private final Map<String, Path> defaultHomes;
	private final Map<String, String> environment;
	private final Platform platform;
	private final FileReplacer replacer;
	private final PrintStream out;
	private final PrintStream err;

	/**
	 * Reads the version of CAT that is installed in a harness's configuration directory.
	 */
	@FunctionalInterface
	public interface ActiveVersion
	{
		/**
		 * Returns the installed version.
		 *
		 * @param home the absolute configuration directory
		 * @return the version, or empty if CAT is not installed
		 * @throws IOException if the harness's records cannot be read
		 */
		Optional<String> read(Path home) throws IOException;
	}

	/**
	 * Creates the command of one plugin.
	 *
	 * @param plugin        the version folder that holds the command
	 * @param layout        returns the layout of a configuration directory's installation
	 * @param activeVersion reads the installed version
	 * @param homeVariable  the environment variable that names the harness's configuration directory
	 * @param defaultHomes  maps each environment variable that names a harness's configuration directory, this
	 *                      command's harness's and every other harness's, to that directory's default path relative to
	 *                      the user's home
	 * @param environment   the environment, whose values resolve the variables that a saved path starts with
	 * @param platform      the platform that the saved paths are for
	 * @param replacer      replaces each changed file
	 * @param out           receives the changed and left paths
	 * @param err           receives refusals and failures
	 * @throws NullPointerException     if any argument is null, or if {@code defaultHomes} holds a null key or value
	 * @throws IllegalArgumentException if {@code homeVariable} is blank
	 */
	public CatPathRepointer(Path plugin, Function<Path, HarnessInstallation> layout, ActiveVersion activeVersion,
		String homeVariable, Map<String, Path> defaultHomes, Map<String, String> environment, Platform platform,
		FileReplacer replacer, PrintStream out, PrintStream err)
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(layout, "layout").isNotNull();
		requireThat(activeVersion, "activeVersion").isNotNull();
		requireThat(homeVariable, "homeVariable").isNotBlank();
		requireThat(defaultHomes, "defaultHomes").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(out, "out").isNotNull();
		requireThat(err, "err").isNotNull();
		this.plugin = plugin.toAbsolutePath().normalize();
		this.layout = layout;
		this.activeVersion = activeVersion;
		this.homeVariable = homeVariable;
		this.defaultHomes = Map.copyOf(defaultHomes);
		this.environment = environment;
		this.platform = platform;
		this.replacer = replacer;
		this.out = out;
		this.err = err;
	}

	/**
	 * Runs the command.
	 *
	 * @param args the command-line arguments: the absolute project folder, or {@code --help}
	 * @return the exit status: 0 when the command finished, even if it left paths, 1 when it refused to run or could
	 *         not read or write a file, and 2 for wrong arguments, after which nothing has changed
	 * @throws NullPointerException if {@code args} is null or holds null
	 */
	public int run(List<String> args)
	{
		requireThat(args, "args").isNotNull();
		if (args.equals(List.of("--help")))
		{
			out.print(USAGE);
			return 0;
		}
		Path project;
		try
		{
			project = project(args);
		}
		catch (IllegalArgumentException e)
		{
			err.println(e.getMessage());
			err.print(USAGE);
			return USAGE_ERROR;
		}
		try
		{
			return repair(project);
		}
		catch (IOException e)
		{
			return refuse("Cannot run " + NAME + ": " + describe(e));
		}
	}

	/**
	 * Returns the project folder that the arguments name.
	 *
	 * @param args the command-line arguments
	 * @return the folder
	 * @throws IllegalArgumentException if the arguments are not one absolute folder
	 */
	private static Path project(List<String> args)
	{
		for (String arg : args)
		{
			// --help is accepted only alone
			if (arg.equals("--help"))
				throw new IllegalArgumentException("Unexpected argument: " + arg);
			if (arg.startsWith("-"))
				throw new IllegalArgumentException("Unknown option: " + arg);
		}
		if (args.isEmpty())
			throw new IllegalArgumentException("Missing the project folder");
		if (args.size() > 1)
			throw new IllegalArgumentException("Unexpected argument: " + args.get(1));
		Path project = Path.of(args.getFirst());
		if (!project.isAbsolute())
			throw new IllegalArgumentException("The project folder is not absolute: " + args.getFirst());
		if (!Files.isDirectory(project))
			throw new IllegalArgumentException("The project folder is not a folder: " + args.getFirst());
		return project;
	}

	/**
	 * Repairs a project, unless this command's version is not the installed one.
	 *
	 * @param project the absolute project folder
	 * @return the exit status
	 * @throws IOException if the plugin, the installation or the project folder cannot be read
	 */
	private int repair(Path project) throws IOException
	{
		PluginVersion own = HarnessArtifact.version(plugin);
		Optional<HarnessInstallation> found = installation(own);
		if (found.isEmpty())
			return refuse("CAT is not installed: " + plugin + " is not a CAT version folder.");
		HarnessInstallation installation = found.get();
		Optional<String> active = activeVersion.read(installation.home());
		if (active.isEmpty())
			return refuse("CAT is not installed in " + installation.home() + ".");
		if (!active.get().equals(own.toString()))
		{
			return refuse("This command belongs to CAT " + own + ", but the installed version is " + active.get() +
				". Run the " + NAME + " of that version.");
		}
		VersionPaths paths = new VersionPaths(installation, own);
		return new Search(project.toRealPath(), harnessHomes(installation.home()), paths).run();
	}

	/**
	 * Returns the harnesses' configuration directories that exist: the one that holds this command's installation, the
	 * ones that the environment variables of {@code defaultHomes} name and their default ones in the user's home.
	 *
	 * @param installationHome the configuration directory that holds this command's installation
	 * @return the directories, with links resolved
	 * @throws IOException if a directory's links cannot be resolved
	 */
	private Set<Path> harnessHomes(Path installationHome) throws IOException
	{
		List<Path> candidates = new ArrayList<>();
		candidates.add(installationHome);
		Optional<Path> userHome = pathNamedBy(platform.homeVariable());
		for (Map.Entry<String, Path> entry : defaultHomes.entrySet())
		{
			pathNamedBy(entry.getKey()).ifPresent(candidates::add);
			userHome.map(home -> home.resolve(entry.getValue())).ifPresent(candidates::add);
		}
		Set<Path> homes = new HashSet<>();
		for (Path candidate : candidates)
		{
			if (Files.isDirectory(candidate))
				homes.add(candidate.toRealPath());
		}
		return homes;
	}

	/**
	 * Returns the path that an environment variable holds.
	 *
	 * @param variable the variable
	 * @return the path, or empty if the variable is unset or blank, or holds text that is not a path
	 */
	private Optional<Path> pathNamedBy(String variable)
	{
		String value = environment.get(variable);
		// A blank value would name the working directory
		if (value == null || value.isBlank())
			return Optional.empty();
		try
		{
			return Optional.of(Path.of(value));
		}
		catch (InvalidPathException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Returns the installation whose version folder holds this command.
	 *
	 * @param own this command's version
	 * @return the installation, or empty if the plugin is in no installation's version folder
	 */
	private Optional<HarnessInstallation> installation(PluginVersion own)
	{
		for (Path home = plugin.getParent(); home != null; home = home.getParent())
		{
			HarnessInstallation installation = layout.apply(home);
			if (installation.versionFolder(own).equals(plugin))
				return Optional.of(installation);
		}
		return Optional.empty();
	}

	/**
	 * Reports why the command does not run.
	 *
	 * @param reason the reason
	 * @return the exit status
	 */
	private int refuse(String reason)
	{
		err.println(reason + " Nothing changed.");
		return 1;
	}

	/**
	 * Describes a failure to read or write a file.
	 *
	 * @param failure the failure
	 * @return the description
	 */
	private static String describe(IOException failure)
	{
		// The message of denied access is only the path
		if (failure instanceof AccessDeniedException)
			return "access denied: " + failure.getMessage();
		return failure.getMessage();
	}

	/**
	 * Why the command left an old path, in the order in which it lists them.
	 */
	private enum Reason
	{
		NO_COUNTERPART("no counterpart in the active version"),
		OTHER_INSTALLATION("another CAT installation's folder, which does not exist"),
		UNRESOLVED("its start cannot be resolved"),
		OTHER_FILE("in a file that is not a script, executable or configuration file"),
		RECORD("in a log, report or result");

		private final String text;

		/**
		 * Creates a reason.
		 *
		 * @param text the reason as the command prints it
		 */
		Reason(String text)
		{
			this.text = text;
		}
	}

	/**
	 * The old paths of one file.
	 */
	private static final class Findings
	{
		private boolean startsWithShebang;
		private int changed;
		private final Map<Reason, Integer> left = new EnumMap<>(Reason.class);

		/**
		 * Counts a path that stays as it is.
		 *
		 * @param reason why it stays
		 */
		private void leave(Reason reason)
		{
			left.merge(reason, 1, Integer::sum);
		}

		/**
		 * Counts the paths that could have changed as left, because their file does not change.
		 *
		 * @param reason why the file does not change
		 */
		private void keep(Reason reason)
		{
			left.merge(reason, changed, Integer::sum);
			changed = 0;
		}

		/**
		 * Indicates whether the file has no path to report.
		 *
		 * @return {@code true} if no path was changed or left
		 */
		private boolean isEmpty()
		{
			return changed == 0 && left.isEmpty();
		}

		/**
		 * Prints the file's lines.
		 *
		 * @param file the file's path relative to the project
		 * @param out  receives the lines
		 */
		private void print(String file, PrintStream out)
		{
			if (changed > 0)
				out.println("changed " + file + ": " + changed);
			for (Map.Entry<Reason, Integer> entry : left.entrySet())
				out.println("left " + file + ": " + entry.getValue() + ", " + entry.getKey().text);
		}
	}

	/**
	 * One run's search of a project.
	 */
	private final class Search extends SimpleFileVisitor<Path>
	{
		private final Path project;
		private final Set<Path> homes;
		private final VersionPaths paths;
		private final SortedMap<String, Findings> files = new TreeMap<>();
		private boolean failed;

		/**
		 * Creates a search.
		 *
		 * @param project the project folder, with links resolved
		 * @param homes   the harnesses' configuration directories, with links resolved
		 * @param paths   repairs the paths of a file
		 */
		private Search(Path project, Set<Path> homes, VersionPaths paths)
		{
			this.project = project;
			this.homes = homes;
			this.paths = paths;
		}

		/**
		 * Repairs the project and prints what it found.
		 *
		 * @return the exit status
		 * @throws IOException if the project cannot be walked
		 */
		private int run() throws IOException
		{
			Files.walkFileTree(project, this);
			for (Map.Entry<String, Findings> entry : files.entrySet())
				entry.getValue().print(entry.getKey(), out);
			if (failed)
				return 1;
			if (files.isEmpty())
				out.println("No file names a replaced CAT version folder.");
			return 0;
		}

		@Override
		public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
		{
			if (!directory.equals(project) && isSkipped(directory, attributes))
				return FileVisitResult.SKIP_SUBTREE;
			return FileVisitResult.CONTINUE;
		}

		/**
		 * Indicates whether the search stays out of a folder inside the project.
		 *
		 * @param directory  the folder
		 * @param attributes its attributes
		 * @return {@code true} if the folder is Git's, a nested checkout, a Windows junction, CAT's session folder or a
		 *         harness's configuration directory
		 */
		private boolean isSkipped(Path directory, BasicFileAttributes attributes)
		{
			String name = directory.getFileName().toString();
			boolean sessions = name.equals("sessions") && directory.getParent().endsWith(".cat");
			boolean checkout = Files.exists(directory.resolve(".git"), LinkOption.NOFOLLOW_LINKS);
			boolean junction = attributes.isOther();
			return name.equals(".git") || sessions || checkout || junction || homes.contains(directory);
		}

		@Override
		public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
		{
			// A linked worktree and a submodule hold a file named .git
			if (attributes.isRegularFile() && !file.endsWith(".git"))
			{
				try
				{
					repair(file);
				}
				catch (IOException e)
				{
					cannotRead(file, e);
				}
			}
			return FileVisitResult.CONTINUE;
		}

		@Override
		public FileVisitResult visitFileFailed(Path file, IOException failure)
		{
			cannotRead(file, failure);
			return FileVisitResult.CONTINUE;
		}

		@Override
		public FileVisitResult postVisitDirectory(Path directory, IOException failure)
		{
			if (failure != null)
				cannotRead(directory, failure);
			return FileVisitResult.CONTINUE;
		}

		/**
		 * Reports a file or folder that cannot be read.
		 *
		 * @param path    the file or folder
		 * @param failure the failure
		 */
		private void cannotRead(Path path, IOException failure)
		{
			// A file that is gone holds no path to repair
			if (failure instanceof NoSuchFileException)
				return;
			String name = PortablePaths.text(project.relativize(path));
			if (name.isEmpty())
				name = path.toString();
			fail("Cannot read " + name + ": " + describe(failure));
		}

		/**
		 * Reports a failure after which the command goes on with the other files.
		 *
		 * @param message the message
		 */
		private void fail(String message)
		{
			err.println(message);
			failed = true;
		}

		/**
		 * Repairs one file and records what it holds.
		 *
		 * @param file the file
		 * @throws IOException if the file cannot be read
		 */
		private void repair(Path file) throws IOException
		{
			Charset encoding = encoding(file);
			Optional<Findings> scanned = paths.scan(file, encoding, Writer.nullWriter());
			if (scanned.isEmpty())
				return;
			Findings findings = scanned.get();
			Path relative = project.relativize(file);
			String name = PortablePaths.text(relative);
			if (findings.changed > 0)
			{
				Optional<Reason> kept = whyKept(file, relative, findings.startsWithShebang);
				if (kept.isPresent())
					findings.keep(kept.get());
				else
					findings = rewrite(file, name, encoding, findings);
			}
			if (!findings.isEmpty())
				files.put(name, findings);
		}

		/**
		 * Returns the encoding in which to read and write a file: UTF-16 if it starts with that encoding's byte-order mark,
		 * and otherwise ISO 8859-1, which keeps every byte.
		 *
		 * @param file the file
		 * @return the encoding; a UTF-16 one has the mark's byte order and keeps the mark as the text's first character
		 * @throws IOException if the file cannot be read
		 */
		private static Charset encoding(Path file) throws IOException
		{
			try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS))
			{
				return switch (HexFormat.of().formatHex(input.readNBytes(Character.BYTES)))
				{
					case "fffe" -> UTF_16LE;
					case "feff" -> UTF_16BE;
					default -> ISO_8859_1;
				};
			}
		}

		/**
		 * Returns why the command does not change a file. This method alone decides which files the command may change.
		 *
		 * @param file              the file
		 * @param relative          its path relative to the project
		 * @param startsWithShebang whether its first line starts with {@code #!}
		 * @return the reason, or empty if the command may change the file
		 * @throws IOException if the file's permissions cannot be read
		 */
		private Optional<Reason> whyKept(Path file, Path relative, boolean startsWithShebang) throws IOException
		{
			if (isRecord(relative))
				return Optional.of(Reason.RECORD);
			String name = relative.getFileName().toString();
			if (startsWithShebang || BUILD_FILES.contains(name) || hasRepairableExtension(name) || isExecutable(file))
				return Optional.empty();
			return Optional.of(Reason.OTHER_FILE);
		}

		/**
		 * Indicates whether a file's name ends in the extension of a script or of a configuration file, or, on Windows, of
		 * a program that Windows runs.
		 *
		 * @param name the file's name
		 * @return {@code true} if it does, in any letter case
		 */
		private boolean hasRepairableExtension(String name)
		{
			int dot = name.lastIndexOf('.');
			if (dot == -1)
				return false;
			String extension = name.substring(dot + 1).toLowerCase(Locale.ROOT);
			boolean windowsProgram = platform.isWindows() && WINDOWS_PROGRAM_EXTENSIONS.contains(extension);
			return SCRIPT_EXTENSIONS.contains(extension) || CONFIGURATION_EXTENSIONS.contains(extension) || windowsProgram;
		}

		/**
		 * Indicates whether a file is a log, report or result, which states what happened under an earlier version.
		 *
		 * @param relative the file's path relative to the project
		 * @return {@code true} if it is
		 */
		private boolean isRecord(Path relative)
		{
			String name = relative.getFileName().toString();
			if (endsWithIgnoringCase(name, ".log"))
				return true;
			Path folders = relative.getParent();
			if (folders == null)
				return false;
			for (Path folder : folders)
			{
				String folderName = folder.toString();
				if (RECORD_FOLDERS.stream().anyMatch(folderName::equalsIgnoreCase) ||
					RECORD_FOLDER_SUFFIXES.stream().anyMatch(suffix -> endsWithIgnoringCase(folderName, suffix)))
				{
					return true;
				}
			}
			return false;
		}

		/**
		 * Indicates whether a text ends in a suffix, in any letter case.
		 *
		 * @param text   the text
		 * @param suffix the suffix
		 * @return {@code true} if it does
		 */
		private static boolean endsWithIgnoringCase(String text, String suffix)
		{
			// A negative offset, as for a text shorter than the suffix, matches nothing
			return text.regionMatches(true, text.length() - suffix.length(), suffix, 0, suffix.length());
		}

		/**
		 * Indicates whether a file's mode lets someone run it. A file system without modes has no such file.
		 *
		 * @param file the file
		 * @return {@code true} if it does
		 * @throws IOException if the mode cannot be read
		 */
		private boolean isExecutable(Path file) throws IOException
		{
			if (!PortableFiles.hasModes(file))
				return false;
			Set<PosixFilePermission> mode = PortableFiles.mode(file);
			return mode.contains(PosixFilePermission.OWNER_EXECUTE) ||
				mode.contains(PosixFilePermission.GROUP_EXECUTE) || mode.contains(PosixFilePermission.OTHERS_EXECUTE);
		}

		/**
		 * Replaces a file with its repaired copy, unless it cannot be written.
		 *
		 * @param file     the file
		 * @param name     its path relative to the project
		 * @param encoding the file's encoding
		 * @param findings what the file held before
		 * @return what the written file holds, or {@code findings} without its changes if the file was not written
		 */
		private Findings rewrite(Path file, String name, Charset encoding, Findings findings)
		{
			try
			{
				// Moving a new file over a read-only one would succeed where its folder is writable
				if (Files.isWritable(file))
					return replace(file, encoding);
				fail("Cannot write " + name + ": the file is read-only");
			}
			catch (IOException e)
			{
				fail("Cannot write " + name + ": " + describe(e));
			}
			findings.changed = 0;
			return findings;
		}

		/**
		 * Writes a repaired copy beside a file, then moves it over the file.
		 *
		 * @param file     the file
		 * @param encoding the file's encoding, which the copy keeps
		 * @return what the written file holds
		 * @throws IOException if the file cannot be replaced
		 */
		private Findings replace(Path file, Charset encoding) throws IOException
		{
			Path temporary = Files.createTempFile(file.getParent(), ".repoint-", ".tmp");
			try
			{
				Findings findings;
				try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE);
					Writer writer = Channels.newWriter(channel, encoding))
				{
					findings = paths.scan(file, encoding, writer).
						orElseThrow(() -> new IOException("the file changed while the command read it"));
					writer.flush();
					replacer.force(channel);
				}
				PortableFiles.setMode(temporary, PortableFiles.mode(file));
				replacer.replace(temporary, file);
				return findings;
			}
			finally
			{
				Files.deleteIfExists(temporary);
			}
		}
	}

	/**
	 * A part of a file's text.
	 *
	 * @param characters  the part
	 * @param encoding    the encoding that the part was read in: UTF-16, or ISO 8859-1 for any other file, so that each
	 *                    byte is one character and writing it back keeps every byte
	 * @param atFileStart whether the part starts where the file does
	 * @param atFileEnd   whether the part ends where the file does
	 */
	private record Window(CharSequence characters, Charset encoding, boolean atFileStart, boolean atFileEnd)
	{
		/**
		 * The characters after which a path may start without whitespace between them. The byte-order mark precedes the
		 * text of a UTF-16 file.
		 */
		private static final String BEFORE_PATH = "=:(,;<>|&[{!" + BYTE_ORDER_MARK;
		private static final String QUOTES = "\"'`";

		/**
		 * Indicates whether a path may start at an index.
		 *
		 * @param index the index
		 * @return {@code true} if the text before the index ends a word, or opens a quoted one
		 */
		private boolean isBoundary(int index)
		{
			if (index == 0)
				return atFileStart;
			char previous = characters.charAt(index - 1);
			if (previous == ':' && isDriveColon(index - 1))
				return false;
			if (QUOTES.indexOf(previous) == -1)
				return separates(previous);
			// A quote that closes a word does not start a path: in "$DIR"/bin, the text /bin is not absolute
			int before = index - 2;
			if (before >= 0 && characters.charAt(before) == '\\')
				--before;
			if (before < 0)
				return atFileStart;
			char opening = characters.charAt(before);
			return separates(opening) || QUOTES.indexOf(opening) != -1;
		}

		/**
		 * Indicates whether a colon follows a Windows drive letter.
		 *
		 * @param colon the colon's index
		 * @return {@code true} if it does
		 */
		private boolean isDriveColon(int colon)
		{
			int letter = colon - 1;
			if (letter < 0 || !Character.isLetter(characters.charAt(letter)))
				return false;
			if (letter == 0)
				return atFileStart;
			char previous = characters.charAt(letter - 1);
			return separates(previous) || QUOTES.indexOf(previous) != -1;
		}

		/**
		 * Indicates whether a character ends a word.
		 *
		 * @param character the character
		 * @return {@code true} if it does
		 */
		private static boolean separates(char character)
		{
			return Character.isWhitespace(character) || BEFORE_PATH.indexOf(character) != -1;
		}

		/**
		 * Indicates whether a quote precedes an index.
		 *
		 * @param index the index
		 * @return {@code true} if one does
		 */
		private boolean isQuoted(int index)
		{
			return index > 0 && QUOTES.indexOf(characters.charAt(index - 1)) != -1;
		}
	}

	/**
	 * A place where the path that holds a version folder's name may start.
	 *
	 * @param delimited whether the path that starts here holds no whitespace or follows a quote
	 * @param folder    the folder that holds the version folder, or empty if this start cannot be resolved
	 */
	private record Start(boolean delimited, Optional<Path> folder)
	{
	}

	/**
	 * Finds the paths into CAT version folders in a file and decides each one.
	 */
	private final class VersionPaths
	{
		private static final Pattern SLASH_REST = Pattern.compile("(?:/+[A-Za-z0-9._+@~-]++)*+");
		private static final Pattern ANY_REST = Pattern.compile("(?:[/\\\\]++[A-Za-z0-9._+@~-]++)*+");
		private static final Pattern SEPARATORS = Pattern.compile("[/\\\\]+");
		private static final Pattern QUOTING = Pattern.compile("[\"`]|(?<!\\p{L})'|'(?!\\p{L})");
		/**
		 * The extensions of the files that a program's path without an extension can stand for on Windows.
		 */
		private static final List<String> IMPLIED_EXTENSIONS = Stream.concat(WINDOWS_PROGRAM_EXTENSIONS.stream(),
			Stream.of("ps1")).map(extension -> "." + extension).toList();
		private static final List<String> VARIABLE_GROUPS = List.of("braced", "plain", "percent", "environment");
		private final List<Path> folders;
		private final PluginVersion own;
		private final Pattern versionName;
		private final Pattern pathStart;

		/**
		 * Prepares to find the paths into one installation's version folders.
		 *
		 * @param installation the installation
		 * @param own          the version that the paths change to
		 */
		private VersionPaths(HarnessInstallation installation, PluginVersion own)
		{
			this.folders = installation.versionCopyFolders();
			this.own = own;
			String names = folders.stream().map(folder -> folder.getFileName().toString()).distinct().
				map(Pattern::quote).collect(Collectors.joining("|"));
			this.versionName = Pattern.compile("(?<![A-Za-z0-9_.-])(?<folder>" + names + ")" +
				"(?<separator>\\\\\\\\|\\\\|/)(?<release>(?:0|[1-9]\\d{0,8})(?:\\.(?:0|[1-9]\\d{0,8})){1,2})" +
				"(?<sign>[+-])b(?<commit>[0-9a-f]{12})(?![A-Za-z0-9_+-]|\\.[A-Za-z0-9])");
			String variable = Pattern.quote(homeVariable);
			String home = "HOME|" + variable;
			String profile = "USERPROFILE|" + variable;
			this.pathStart = Pattern.compile("~(?=[/\\\\])" +
				"|\\$\\{(?<braced>" + home + ")\\}[\"']?(?=[/\\\\])" +
				"|\\$(?<plain>" + home + ")(?![A-Za-z0-9_])[\"']?(?=[/\\\\])" +
				"|(?i:%(?<percent>" + profile + ")%)[\"']?(?=[/\\\\])" +
				"|(?i:\\$env:(?<environment>" + profile + "))(?![A-Za-z0-9_])[\"']?(?=[/\\\\])" +
				"|(?<literal>/|[A-Za-z]:[/\\\\]|\\\\\\\\)");
		}

		/**
		 * Copies a file, pointing the paths that can change at this version, and counts every old path. The file is held
		 * in parts, so that its size does not matter.
		 *
		 * @param file     the file
		 * @param encoding the file's encoding
		 * @param output   receives the repaired copy
		 * @return the file's old paths, or empty if the file is binary: it holds a NUL character or text that is not valid
		 *         in its encoding
		 * @throws IOException if the file cannot be read, a folder that a path names cannot be compared, or the copy
		 *                     cannot be written
		 */
		private Optional<Findings> scan(Path file, Charset encoding, Writer output) throws IOException
		{
			Findings findings = new Findings();
			char[] chunk = new char[CHUNK];
			int capacity = CHUNK + 2 * CONTEXT;
			StringBuilder characters = new StringBuilder(capacity);
			boolean atFileStart = true;
			// The index of the first character that no earlier part decided, and that the copy does not hold yet
			int pending = 0;
			// A new decoder reports invalid text, which a reader that is given the encoding would replace
			try (InputStream bytes = new BufferedInputStream(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS));
				Reader input = new InputStreamReader(bytes, encoding.newDecoder()))
			{
				copyUtf8Mark(bytes, output);
				while (true)
				{
					boolean atFileEnd;
					try
					{
						atFileEnd = fill(input, chunk, characters, capacity);
					}
					catch (CharacterCodingException _)
					{
						return Optional.empty();
					}
					if (characters.indexOf("\0") != -1)
						return Optional.empty();
					if (atFileStart)
					{
						findings.startsWithShebang = characters.indexOf("#!") == 0 ||
							characters.indexOf(BYTE_ORDER_MARK + "#!") == 0;
					}
					Window window = new Window(characters, encoding, atFileStart, atFileEnd);
					int decided = decide(window, pending, findings, output);
					if (atFileEnd)
						return Optional.of(findings);
					int discarded = Math.max(0, decided - CONTEXT);
					characters.delete(0, discarded);
					pending = decided - discarded;
					atFileStart = atFileStart && discarded == 0;
				}
			}
		}

		/**
		 * Copies the UTF-8 byte-order mark that a file starts with, so that the file's text starts after it.
		 *
		 * @param input  the file's bytes from their start, which must support {@code mark}; this method consumes only a
		 *               byte-order mark
		 * @param output receives the mark
		 * @throws IOException if the file cannot be read or the copy cannot be written
		 */
		private static void copyUtf8Mark(InputStream input, Writer output) throws IOException
		{
			byte[] mark = UTF8_MARK.getBytes(ISO_8859_1);
			input.mark(mark.length);
			if (Arrays.equals(input.readNBytes(mark.length), mark))
				output.write(UTF8_MARK);
			else
				input.reset();
		}

		/**
		 * Reads until the part is full or the file ends.
		 *
		 * @param input      the file
		 * @param chunk      the buffer that each read fills
		 * @param characters the part
		 * @param capacity   the size of a full part
		 * @return {@code true} if the file ended
		 * @throws IOException if the file cannot be read
		 */
		private static boolean fill(Reader input, char[] chunk, StringBuilder characters, int capacity)
			throws IOException
		{
			while (characters.length() < capacity)
			{
				int count = input.read(chunk, 0, Math.min(chunk.length, capacity - characters.length()));
				if (count == -1)
					return true;
				characters.append(chunk, 0, count);
			}
			return false;
		}

		/**
		 * Decides the paths whose version folder name starts early enough in a part that the part holds the whole path,
		 * and copies the text up to there.
		 *
		 * @param window   the part
		 * @param pending  the index of the first character that is not copied yet
		 * @param findings counts the old paths
		 * @param output   receives the copy
		 * @return the index up to which the part is copied
		 * @throws IOException if a folder cannot be compared or the copy cannot be written
		 */
		private int decide(Window window, int pending, Findings findings, Writer output) throws IOException
		{
			CharSequence characters = window.characters();
			int limit = characters.length();
			if (!window.atFileEnd())
				limit -= CONTEXT;
			Matcher match = versionName.matcher(characters).useTransparentBounds(true).
				region(pending, characters.length());
			int copied = pending;
			int decided = limit;
			while (match.find() && match.start() < limit)
			{
				Optional<String> replacement = findReplacement(window, match, findings);
				if (replacement.isPresent())
				{
					output.append(characters, copied, match.start("release")).write(replacement.get());
					copied = match.end("commit");
				}
				decided = Math.max(decided, match.end());
			}
			output.append(characters, copied, decided);
			return decided;
		}

		/**
		 * Finds the new name for the version folder in one path, and counts the path as changed or as left. A path
		 * into the active version, or into an existing version of another installation, is not counted.
		 *
		 * @param window   the part of the file that holds the path
		 * @param match    the version folder's name in the path
		 * @param findings counts the old paths
		 * @return the version folder's new name, or empty if the path does not change
		 * @throws IOException if a folder cannot be compared
		 */
		private Optional<String> findReplacement(Window window, Matcher match, Findings findings) throws IOException
		{
			String release = match.group("release");
			String commit = match.group("commit");
			boolean active = release.equals(own.release()) && commit.equals(own.commit());
			if (active)
				return Optional.empty();
			String sign = match.group("sign");
			List<Start> starts = starts(window, match.start(), match.end("folder"));
			for (Start start : starts)
			{
				if (start.folder().isPresent() && isOwn(start.folder().get()))
				{
					String replacement = own.release() + sign + "b" + own.commit();
					Path target = start.folder().get().resolve(replacement);
					if (exists(target, rest(window, match.end(), match.group("separator"))))
					{
						++findings.changed;
						return Optional.of(replacement);
					}
					findings.leave(Reason.NO_COUNTERPART);
					return Optional.empty();
				}
			}
			whyForeignLeft(starts, release + sign + "b" + commit).ifPresent(findings::leave);
			return Optional.empty();
		}

		/**
		 * Returns why a path that does not lead into this installation is listed.
		 *
		 * @param starts     the places where the path may start, nearest first
		 * @param oldVersion the version folder's name in the path
		 * @return the reason, or empty if the path leads to an existing folder of another installation
		 */
		private Optional<Reason> whyForeignLeft(List<Start> starts, String oldVersion)
		{
			Optional<Path> folder = starts.stream().limit(1).filter(Start::delimited).
				flatMap(start -> start.folder().stream()).findFirst();
			if (folder.isEmpty())
				return Optional.of(Reason.UNRESOLVED);
			if (Files.exists(folder.get().resolve(oldVersion)))
				return Optional.empty();
			return Optional.of(Reason.OTHER_INSTALLATION);
		}

		/**
		 * Indicates whether a folder holds this installation's version folders.
		 *
		 * @param folder the folder that a path names
		 * @return {@code true} if it does, as it is spelled or with links resolved
		 * @throws IOException if the folders cannot be compared
		 */
		private boolean isOwn(Path folder) throws IOException
		{
			for (Path installed : folders)
			{
				boolean bothExist = Files.exists(folder) && Files.exists(installed);
				if (folder.equals(installed) || (bothExist && Files.isSameFile(folder, installed)))
					return true;
			}
			return false;
		}

		/**
		 * Returns the places where the path that holds a version folder's name may start, on the name's line.
		 *
		 * @param window     the part of the file that holds the path
		 * @param nameStart  the index where the name of the folder that holds the version folders starts
		 * @param folderEnd  the index after that name
		 * @return the places, nearest first
		 */
		private List<Start> starts(Window window, int nameStart, int folderEnd)
		{
			CharSequence characters = window.characters();
			List<Start> starts = new ArrayList<>();
			Matcher token = pathStart.matcher(characters).useTransparentBounds(true);
			int earliest = Math.max(0, nameStart - CONTEXT);
			boolean spaced = false;
			for (int i = nameStart - 1; i >= earliest; --i)
			{
				char character = characters.charAt(i);
				if (character == '\n' || character == '\r')
					break;
				spaced = spaced || Character.isWhitespace(character);
				token.region(i, nameStart);
				if (window.isBoundary(i) && token.lookingAt())
					starts.add(new Start(!spaced || window.isQuoted(i), folder(window, token, folderEnd)));
			}
			return starts;
		}

		/**
		 * Returns the folder that a path names, from one of its possible starts.
		 *
		 * @param window    the part of the file that holds the path
		 * @param token     the match of the start
		 * @param folderEnd the index after the folder's name
		 * @return the folder, or empty if the start cannot be resolved
		 */
		private Optional<Path> folder(Window window, Matcher token, int folderEnd)
		{
			String value = "";
			int from = token.start();
			if (token.group("literal") == null)
			{
				Optional<String> expanded = value(token);
				if (expanded.isEmpty())
					return Optional.empty();
				value = expanded.get();
				from = token.end();
			}
			String written = window.characters().subSequence(from, folderEnd).toString();
			// The characters of an ISO 8859-1 part are bytes, and a script that holds them writes its paths in UTF-8
			if (window.encoding().equals(ISO_8859_1))
				written = new String(written.getBytes(ISO_8859_1), UTF_8);
			if (QUOTING.matcher(written).find())
				return Optional.empty();
			try
			{
				return Optional.of(Path.of(value + written.replace('\\', '/'))).filter(Path::isAbsolute).
					map(Path::normalize);
			}
			catch (InvalidPathException _)
			{
				return Optional.empty();
			}
		}

		/**
		 * Returns the value of the variable that starts a path, which {@code ~} does for {@code HOME}.
		 *
		 * @param token the match of the start
		 * @return the value, or empty if the variable is unset
		 */
		private Optional<String> value(Matcher token)
		{
			String written = VARIABLE_GROUPS.stream().map(token::group).filter(group -> group != null).findFirst().
				orElse("HOME");
			String name = "HOME";
			if (written.equalsIgnoreCase("USERPROFILE"))
				name = "USERPROFILE";
			else if (written.equalsIgnoreCase(homeVariable))
				name = homeVariable;
			String value = environment.get(name);
			// A Windows shell sets USERPROFILE, but not always HOME
			if (value == null && name.equals("HOME") && platform.isWindows())
				value = environment.get("USERPROFILE");
			return Optional.ofNullable(value).filter(text -> !text.isEmpty());
		}

		/**
		 * Returns the names that follow the version folder's name in a path. A name that a variable, a pattern or other
		 * text that is not read continues is left out.
		 *
		 * @param window    the part of the file that holds the path
		 * @param from      the index after the version folder's name
		 * @param separator the separator that precedes the version folder's name
		 * @return the names
		 */
		private static List<String> rest(Window window, int from, String separator)
		{
			CharSequence characters = window.characters();
			int end = Math.min(characters.length(), from + CONTEXT / 2);
			Pattern pattern = ANY_REST;
			if (separator.equals("/"))
				pattern = SLASH_REST;
			Matcher rest = pattern.matcher(characters).region(from, end);
			List<String> names = new ArrayList<>();
			if (!rest.lookingAt() || rest.end() == from)
				return names;
			for (String name : SEPARATORS.split(rest.group()))
			{
				if (!name.isEmpty())
					names.add(name);
			}
			boolean wholeFile = window.atFileEnd() && end == characters.length();
			boolean cut = rest.end() == end && !wholeFile;
			boolean continued = rest.end() < end && continuesName(characters.charAt(rest.end()));
			if (cut || continued)
				names.removeLast();
			else
				trimSentenceEnd(names);
			return names;
		}

		/**
		 * Indicates whether a character that follows a name belongs to it, so that the name read so far is only a part.
		 *
		 * @param character the character: a byte of the file, or a code unit of a UTF-16 file
		 * @return {@code true} if it is a variable's, a pattern's, or all or part of a character outside ASCII
		 */
		private static boolean continuesName(char character)
		{
			return "$*?%[{".indexOf(character) != -1 || character > 127;
		}

		/**
		 * Removes the dots that end the last name, which punctuate the sentence that holds the path.
		 *
		 * @param names the names of a path
		 */
		private static void trimSentenceEnd(List<String> names)
		{
			String last = names.removeLast();
			if (last.equals(".") || last.equals(".."))
			{
				names.add(last);
				return;
			}
			int length = last.length();
			while (length > 0 && last.charAt(length - 1) == '.')
				--length;
			if (length > 0)
				names.add(last.substring(0, length));
		}

		/**
		 * Indicates whether a path into this version exists. On Windows, a program named without its extension counts
		 * as existing when its file with a standard executable extension ({@code .com}, {@code .exe}, {@code .bat},
		 * {@code .cmd}, {@code .vbs}, {@code .vbe}, {@code .js}, {@code .jse}, {@code .wsf}, {@code .wsh} or
		 * {@code .msc}) or its {@code .ps1} file does.
		 *
		 * @param versionFolder the version folder
		 * @param names         the names below it
		 * @return {@code true} if the path exists
		 */
		private boolean exists(Path versionFolder, List<String> names)
		{
			Path target = versionFolder;
			for (String name : names)
				target = target.resolve(name);
			if (Files.exists(target))
				return true;
			boolean program = platform.isWindows() && !names.isEmpty() && names.getLast().indexOf('.') == -1;
			if (!program)
				return false;
			String name = target.getFileName().toString();
			for (String extension : IMPLIED_EXTENSIONS)
			{
				if (Files.exists(target.resolveSibling(name + extension)))
					return true;
			}
			return false;
		}
	}
}
