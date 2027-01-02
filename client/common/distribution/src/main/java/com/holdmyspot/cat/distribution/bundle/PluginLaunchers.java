package com.holdmyspot.cat.distribution.bundle;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.LauncherArgumentFile;
import com.holdmyspot.cat.common.runner.StartupCache;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Writes the launchers of a plugin's {@code bin} folder, which start the plugin's Java programs on the Java runtime in
 * the {@code runtime} folder of that same {@code bin} folder.
 * <p>
 * A launcher finds {@code bin/} from its own real folder and runs nothing when the runtime there has no executable
 * {@code bin/java}. It writes one line naming the runtime and exits with status {@link #UNUSABLE_RUNTIME_STATUS}.
 * Otherwise it runs {@code java} with fixed JVM options, the plugin's {@code bin/runtime/modules} as the module path,
 * {@code org.slf4j.nop} added so that logging never depends on incidental service binding, and the program's module
 * and main class, followed by the caller's arguments. It discards the JVM options that the environment can supply, and
 * the POSIX launcher also discards the variables by which the environment can load code into Java or the shells that
 * Java starts: {@code LD_PRELOAD}, {@code LD_LIBRARY_PATH}, {@code LD_AUDIT}, {@code BASH_ENV}, {@code ENV} and every
 * {@code DYLD_} variable.
 * <p>
 * When the plugin holds its installation-written {@link StartupCache startup cache}, a launcher passes it to Java with
 * {@code -XX:AOTCache}. Java skips a cache that it cannot use, such as one trained at another path or a truncated one,
 * and the launcher's logging options keep Java from reporting that, so a cache never changes what the program's caller
 * sees. The {@value #JAVA_WRAPPER} wrapper, which the startup cache training runs, turns that log on again right after
 * those options, so that the training's log holds what Java says about the cache.
 * <p>
 * An installation can write an {@link LauncherArgumentFile argument file} into {@code bin/}, which holds the options
 * that every program's launcher passes to Java, with absolute paths. When the file's first line names the launcher's
 * own {@code bin/} folder, a program's launcher passes Java {@code -Djava.io.tmpdir}, if it passes it at all, then
 * {@code @} followed by the file's path, then the program and the caller's arguments, so that a process listing shows
 * which program runs. It passes every option itself when the file is missing, names another folder, such as the folder
 * that the plugin was copied from, or cannot be read. The {@value #JAVA_WRAPPER} wrapper never reads the file. The
 * installation writes it from the template {@code bin/launcher.args.template}.
 * <p>
 * Java does not read {@code TMPDIR}. By default it keeps its temporary files in {@code /tmp} on Linux, and on macOS
 * in the per-user folder that {@code getconf DARWIN_USER_TEMP_DIR} prints. A sandboxed session can give its programs
 * another folder in {@code TMPDIR} and refuse them writes to the default. When {@code TMPDIR} names another folder
 * than the default, a POSIX launcher therefore passes it to Java as {@code -Djava.io.tmpdir}. It passes nothing when
 * {@code TMPDIR} is unset or empty, or names the default: {@code /tmp} or {@code /tmp/} on Linux, and the per-user
 * folder, with or without a trailing {@code /}, on macOS. A macOS launcher runs {@code /usr/bin/getconf}, only when
 * {@code TMPDIR} is not empty, and passes {@code TMPDIR} when {@code getconf} fails. On Windows, Java already follows
 * {@code TEMP} and {@code TMP}, and Git Bash gives the POSIX launcher a {@code TMPDIR} such as {@code /c/Users/...}
 * that Java does not understand, so no launcher of a Windows plugin passes it.
 * <p>
 * A POSIX launcher runs its own programs, such as {@code env} and {@code readlink}, with {@code PATH} set to
 * {@code /usr/bin:/bin}, because a sandboxed session that can write a folder of the caller's {@code PATH} could plant a
 * program of the same name there, which would then run outside the sandbox. Java receives the caller's {@code PATH} as
 * the caller had it, whether it was set, empty or unset.
 * <p>
 * Java names files and decodes its arguments in the character set of {@code LC_CTYPE}, which in the C locale cannot
 * name a file whose name is not ASCII. When the caller's {@code LC_CTYPE} is not UTF-8, a POSIX launcher therefore runs
 * Java in {@code LC_CTYPE=C.UTF-8}. It keeps the caller's {@code LC_ALL} and {@code LC_CTYPE} in
 * {@code CAT_CALLER_LC_ALL} and {@code CAT_CALLER_LC_CTYPE}, each {@code +} followed by the value or {@code -} when it
 * is unset, so that a program can run a command in the caller's locale. A caller whose locale is already UTF-8 keeps
 * it, so that the programs that Java starts inherit it unchanged. A launcher runs Java directly, sharing its caller's
 * file system, so it also runs inside a sandbox that cannot create another namespace.
 * <p>
 * On Windows, a batch launcher {@code <name>.cmd} accompanies each POSIX launcher: {@code cmd.exe} and PowerShell run
 * the batch launcher, and Git Bash, which Claude Code runs hooks in, runs the POSIX launcher. A batch launcher cannot
 * resolve symbolic links in its own path; it applies the other checks of the POSIX launcher.
 * <p>
 * The program receives every variable of the caller's environment as the caller had it, except the changes above: the
 * discarded variables, the locale variables, and the {@code CAT_CALLER_} variables that hold the caller's locale.
 * The POSIX launcher keeps its working values in variables named {@code cat_launcher_*} and never exports them, so a
 * variable that the caller exported under any other name keeps its value; the prefix is reserved for the launcher,
 * which overwrites a caller's variable that starts with it. The batch launcher works inside a {@code setlocal} scope
 * that ends on the line that starts the program, so its working values never reach the program and the caller's
 * variables of the same names are restored.
 */
public final class PluginLaunchers
{
	/**
	 * The exit status of a launcher whose runtime has no executable {@code java}.
	 */
	public static final int UNUSABLE_RUNTIME_STATUS = Integer.parseInt(LauncherTemplates.value("STATUS"));
	/**
	 * The name of the wrapper that runs the plugin's {@code java} with the plugin's module path.
	 */
	public static final String JAVA_WRAPPER = "java";
	/**
	 * The options of every launcher's JVM that choose what Java logs. The CLI's standard output carries structured
	 * responses, so JVM warnings go to standard error instead of corrupting that channel. Java reports a startup cache
	 * that it cannot use in its {@code aot} and {@code cds} logs; the options that turn those logs off follow the one
	 * that shows warnings and errors, because a later option overrides an earlier one for the same output. They are
	 * quoted, so that the POSIX shell never expands their {@code *} as a file name pattern.
	 */
	private static final String LOG_OPTIONS = LauncherTemplates.value("LOG_OPTIONS");
	/**
	 * The option with which the {@value #JAVA_WRAPPER} wrapper turns the startup cache's log on again. Java logs some
	 * messages while it reads an option, such as that the option keeps it from using part of the cache, so this one
	 * follows {@link #LOG_OPTIONS} and precedes {@link #VM_OPTIONS}. It is quoted for the reason given there.
	 */
	private static final String CACHE_LOG_OPTION = LauncherTemplates.value("CACHE_LOG_OPTION");
	/**
	 * The options of every launcher's JVM that follow those that choose what Java logs. HotSpot would otherwise write
	 * its performance counters to the memory-mapped file {@code /tmp/hsperfdata_<user>/<pid>}. Sandboxed sessions run
	 * in their own PID namespaces, so JVMs of different sessions can have the same PID and overwrite each other's file,
	 * and {@code /tmp} is read-only inside a sandbox; HotSpot always puts the file in {@code /tmp}, so {@code
	 * java.io.tmpdir} cannot move it. Only outside monitoring tools such as {@code jps} and {@code jstat} read the
	 * file, and no JVM reads another's, so CAT's JVMs lose nothing by keeping the counters in the process; their
	 * startup sharing comes from the startup cache. Java writes its standard streams in the console's or the system's
	 * character set, which on Windows is not UTF-8, while the harnesses read UTF-8. On Windows, the common module reads
	 * the program's arguments from the process's command line through native code, because the Java launcher loses the
	 * characters that the system's code page lacks. A host that reaches the network only through a proxy that asks for
	 * a Basic login names that login in its proxy URL, and the JDK refuses to send a Basic login when it opens an HTTPS
	 * tunnel through a proxy unless the property {@code jdk.http.auth.tunneling.disabledSchemes} is empty, so without
	 * it a release download from such a host fails. The empty value stays one word in both launchers, because neither
	 * quotes nor splits within an option.
	 */
	private static final String VM_OPTIONS = LauncherTemplates.value("VM_OPTIONS");
	/**
	 * The modules that every program's launcher adds to the module graph.
	 */
	private static final List<String> ADDED_MODULES = List.of("--add-modules", "org.slf4j.nop");
	/**
	 * The path from the plugin's {@code bin/} folder to the startup cache, with {@code /} separators.
	 */
	private static final String CACHE_FROM_BIN = LauncherTemplates.value("CACHE");
	/**
	 * The path from the plugin's {@code bin/} folder to the plugin's application modules, with {@code /} separators.
	 */
	private static final String MODULES_FROM_BIN = LauncherTemplates.value("MODULES");
	/**
	 * The path from the plugin's {@code bin/} folder to the plugin's Java runtime, with {@code /} separators.
	 */
	private static final String RUNTIME_FROM_BIN = LauncherTemplates.value("RUNTIME");
	/**
	 * The resource that holds the lines of the POSIX launcher that pass {@code TMPDIR} to Java, in the launcher of a
	 * plugin on Linux.
	 */
	private static final String PASS_LINUX_TMPDIR = "launcher-tmpdir-linux.sh.fragment";
	/**
	 * The resource that holds the lines of the POSIX launcher that pass {@code TMPDIR} to Java, in the launcher of a
	 * plugin on macOS.
	 */
	private static final String PASS_MACOS_TMPDIR = "launcher-tmpdir-macos.sh.fragment";
	/**
	 * The line that stands in the POSIX launcher of a Windows plugin for the lines that pass {@code TMPDIR}.
	 */
	private static final String IGNORE_TMPDIR =
		"# Java on Windows follows TEMP and TMP, and does not read Git Bash's TMPDIR.";
	/**
	 * The resource that holds the lines with which a program's POSIX launcher passes Java the argument file. Its tokens
	 * are {@code ARGUMENT_FILE}, the file's name, {@code ARGUMENT_FILE_HEADER}, the start of the file's first line,
	 * {@code JAVA_BIN}, the shell word that yields the {@code bin/} folder in the form that Java takes, and
	 * {@code MAIN_MODULE}, the option that names the program, followed by a space.
	 */
	private static final String POSIX_ARGUMENT_FILE_LINES = "launcher-argument-file.sh.fragment";
	/**
	 * The resource that holds the lines with which a program's batch launcher passes Java the argument file, with
	 * {@code \n} line endings, and the same tokens as the POSIX lines except {@code JAVA_BIN}.
	 */
	private static final String BATCH_ARGUMENT_FILE_LINES = "launcher-argument-file.cmd.fragment";
	/**
	 * The resource that holds the template of the argument file, from which an installation writes the file. Its tokens
	 * are {@code ARGUMENT_FILE_HEADER}, {@code BIN}, the placeholder for the plugin's {@code bin/} folder,
	 * {@code LOG_OPTIONS}, {@code VM_OPTIONS}, {@code MODULES}, the path from {@code bin/} to the modules, starting with
	 * a separator, and {@code ADDED_MODULES}, the options that add modules to the module graph.
	 */
	private static final String ARGUMENT_FILE_TEMPLATE = "launcher.args.template";
	/**
	 * The resource that holds the POSIX launcher. Its tokens are {@code PROGRAM}, the program that its comment names,
	 * {@code JAVA}, the name of the runtime's {@code java} program, {@code STATUS}, the exit status of an unusable
	 * runtime, {@code LOG_OPTIONS}, {@code CACHE_LOG}, the {@value #JAVA_WRAPPER} wrapper's option that turns the
	 * cache's log on, followed by a space, and empty in a program's launcher, {@code VM_OPTIONS}, {@code ARGUMENTS}, the
	 * arguments that precede the caller's, {@code CACHE}, {@code RUNTIME} and {@code MODULES}, the paths from
	 * {@code bin/} to the startup cache, to the runtime and to the modules, {@code TMPDIR}, the lines that pass
	 * {@code TMPDIR} to Java, and {@code ARGUMENT_FILE_START}, the lines that pass Java the argument file, which are
	 * empty in the {@value #JAVA_WRAPPER} wrapper.
	 */
	private static final String POSIX_TEMPLATE = "launcher.sh.template";
	/**
	 * The resource that holds the batch launcher, with {@code \n} line endings, and the same tokens as the POSIX
	 * launcher except {@code JAVA} and {@code TMPDIR}.
	 */
	private static final String BATCH_TEMPLATE = "launcher.cmd.template";
	/**
	 * Launchers are executable by their owner and by users allowed to read the plugin.
	 */
	private static final Set<PosixFilePermission> LAUNCHER_PERMISSIONS =
		Set.copyOf(PosixFilePermissions.fromString("rwxr-xr-x"));

	/**
	 * Prevents instantiation.
	 */
	private PluginLaunchers()
	{
	}

	/**
	 * Returns the arguments that a launcher passes to the {@value #JAVA_WRAPPER} wrapper's options to start its
	 * program, before the launcher's own arguments.
	 *
	 * @param launcher the launcher
	 * @return the arguments
	 * @throws NullPointerException if {@code launcher} is null
	 */
	public static List<String> programArguments(Launcher launcher)
	{
		requireThat(launcher, "launcher").isNotNull();
		List<String> arguments = new ArrayList<>(ADDED_MODULES);
		arguments.add("-m");
		arguments.add(launcher.module() + "/" + launcher.mainClass());
		return List.copyOf(arguments);
	}

	/**
	 * Writes the launchers of a plugin's {@code bin} folder, the template of their argument file, and the
	 * {@value #JAVA_WRAPPER} wrapper, which runs the plugin's {@code java} with the launchers' JVM options and the
	 * plugin's module path before its own arguments. On Windows, each launcher also has a batch form,
	 * {@code <name>.cmd}.
	 *
	 * @param launchers the programs' launchers
	 * @param platform  the platform that the plugin runs on
	 * @param posix     {@code true} to write the POSIX launchers; {@code false} only for a plugin on Windows whose
	 *                  harness runs commands in PowerShell, which would resolve a launcher's extensionless path to the
	 *                  POSIX launcher that it cannot run
	 * @param bin       the folder that receives the launchers, which becomes the plugin's {@code bin} folder
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code posix} is {@code false} on a platform other than Windows, or a launcher
	 *                                  is named {@value #JAVA_WRAPPER}
	 * @throws IOException              if a launcher cannot be written
	 */
	public static void write(List<Launcher> launchers, Platform platform, boolean posix, Path bin)
		throws IOException
	{
		requireThat(launchers, "launchers").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(bin, "bin").isNotNull();
		if (!posix && !platform.isWindows())
			throw new IllegalArgumentException("A plugin on " + platform.id() + " needs its POSIX launchers");
		for (Launcher launcher : launchers)
		{
			if (launcher.name().equals(JAVA_WRAPPER))
				throw new IllegalArgumentException("A launcher may not replace the java wrapper: " + launcher);
		}

		Files.createDirectories(bin);
		for (Launcher launcher : launchers)
		{
			String program = launcher.module() + "/" + launcher.mainClass();
			String arguments = String.join(" ", programArguments(launcher)) + " ";
			String mainModule = "-m " + program + " ";
			if (posix)
			{
				writePosix(bin.resolve(launcher.name()), program, platform, "", arguments,
					posixArgumentFileLines(platform, mainModule));
			}
			if (platform.isWindows())
				writeBatch(bin.resolve(launcher.name() + ".cmd"), program, "", arguments, batchArgumentFileLines(mainModule));
		}
		String wrapper = "java with the plugin's modules";
		if (posix)
			writePosix(bin.resolve(JAVA_WRAPPER), wrapper, platform, CACHE_LOG_OPTION + " ", "", "");
		if (platform.isWindows())
			writeBatch(bin.resolve(JAVA_WRAPPER + ".cmd"), wrapper, CACHE_LOG_OPTION + " ", "", "");
		writeArgumentFileTemplate(bin.resolve(LauncherArgumentFile.TEMPLATE.getFileName()), platform);
	}

	/**
	 * Returns the lines with which a program's POSIX launcher passes Java the argument file.
	 *
	 * @param platform   the platform that the plugin runs on
	 * @param mainModule the option that names the program, followed by a space
	 * @return the lines, without a trailing line ending
	 */
	private static String posixArgumentFileLines(Platform platform, String mainModule)
	{
		String javaBin = "$cat_launcher_bin";
		// Git Bash names a folder as /c/..., which the plugin's Java on Windows cannot read
		if (platform.isWindows())
			javaBin = "$(CDPATH= cd -- \"$cat_launcher_bin\" && pwd -W)";
		return LauncherTemplates.fill(POSIX_ARGUMENT_FILE_LINES, Map.of("ARGUMENT_FILE",
			LauncherTemplates.value("ARGUMENT_FILE"), "ARGUMENT_FILE_HEADER",
			LauncherTemplates.value("ARGUMENT_FILE_HEADER"), "JAVA_BIN", javaBin, "MAIN_MODULE", mainModule)).
			stripTrailing();
	}

	/**
	 * Returns the lines with which a program's batch launcher passes Java the argument file.
	 *
	 * @param mainModule the option that names the program, followed by a space
	 * @return the lines, without a trailing line ending
	 */
	private static String batchArgumentFileLines(String mainModule)
	{
		return LauncherTemplates.fill(BATCH_ARGUMENT_FILE_LINES, Map.of("ARGUMENT_FILE",
			LauncherTemplates.value("ARGUMENT_FILE"), "ARGUMENT_FILE_HEADER",
			LauncherTemplates.value("ARGUMENT_FILE_HEADER"), "MAIN_MODULE", mainModule)).stripTrailing();
	}

	/**
	 * Writes the template of the argument file.
	 *
	 * @param path     the template's path
	 * @param platform the platform that the plugin runs on
	 * @throws IOException if the template cannot be written
	 */
	private static void writeArgumentFileTemplate(Path path, Platform platform) throws IOException
	{
		String modules = "/" + MODULES_FROM_BIN;
		// The module path separates its names as the batch launcher does, and Java reads \\ in quotes as one \
		if (platform.isWindows())
			modules = modules.replace("/", "\\\\");
		Files.writeString(path, LauncherTemplates.fill(ARGUMENT_FILE_TEMPLATE, Map.of("ARGUMENT_FILE_HEADER",
			LauncherTemplates.value("ARGUMENT_FILE_HEADER"), "BIN", LauncherArgumentFile.BIN_PLACEHOLDER,
			"LOG_OPTIONS", LOG_OPTIONS, "VM_OPTIONS", VM_OPTIONS, "MODULES", modules,
			"ADDED_MODULES", String.join(" ", ADDED_MODULES))), UTF_8);
	}

	/**
	 * Writes one POSIX launcher.
	 *
	 * @param path              the launcher's path
	 * @param program           the program that the launcher's comment names
	 * @param platform          the platform that the plugin runs on
	 * @param cacheLog          the option that turns the startup cache's log on, followed by a space, or empty for none
	 * @param arguments         the arguments, each followed by a space, that precede the caller's
	 * @param argumentFileLines the lines that pass Java the argument file, or empty for none
	 * @throws IOException if the launcher cannot be written
	 */
	private static void writePosix(Path path, String program, Platform platform, String cacheLog, String arguments,
		String argumentFileLines) throws IOException
	{
		String javaName = "java";
		if (platform.isWindows())
			javaName = "java.exe";
		Files.writeString(path, LauncherTemplates.fill(POSIX_TEMPLATE, Map.ofEntries(Map.entry("PROGRAM", program),
			Map.entry("JAVA", javaName), Map.entry("STATUS", String.valueOf(UNUSABLE_RUNTIME_STATUS)),
			Map.entry("LOG_OPTIONS", LOG_OPTIONS), Map.entry("CACHE_LOG", cacheLog), Map.entry("VM_OPTIONS", VM_OPTIONS),
			Map.entry("ARGUMENTS", arguments), Map.entry("CACHE", CACHE_FROM_BIN.replace('\\', '/')),
			Map.entry("MODULES", MODULES_FROM_BIN.replace('\\', '/')), Map.entry("TMPDIR", tmpdirLines(platform)),
			Map.entry("RUNTIME", RUNTIME_FROM_BIN), Map.entry("ARGUMENT_FILE_START", argumentFileLines))), UTF_8);
		PosixFileAttributeView attributes = Files.getFileAttributeView(path, PosixFileAttributeView.class);
		if (attributes != null)
			attributes.setPermissions(LAUNCHER_PERMISSIONS);
	}

	/**
	 * Returns the lines that stand in a platform's POSIX launcher for its {@code TMPDIR} token.
	 *
	 * @param platform the platform that the plugin runs on
	 * @return the lines, without a trailing line ending
	 */
	private static String tmpdirLines(Platform platform)
	{
		if (platform.isWindows())
			return IGNORE_TMPDIR;
		String fragment = PASS_LINUX_TMPDIR;
		if (platform.isMacos())
			fragment = PASS_MACOS_TMPDIR;
		// The fragment is a text file, so it ends with the line ending that its token's line in the template has
		return LauncherTemplates.fill(fragment, Map.of()).stripTrailing();
	}

	/**
	 * Writes one batch launcher with the line endings that {@code cmd.exe} requires.
	 *
	 * @param path              the launcher's path
	 * @param program           the program that the launcher's comment names
	 * @param cacheLog          the option that turns the startup cache's log on, followed by a space, or empty for none
	 * @param arguments         the arguments, each followed by a space, that precede the caller's
	 * @param argumentFileLines the lines that pass Java the argument file, or empty for none
	 * @throws IOException if the launcher cannot be written
	 */
	private static void writeBatch(Path path, String program, String cacheLog, String arguments,
		String argumentFileLines) throws IOException
	{
		String content = LauncherTemplates.fill(BATCH_TEMPLATE, Map.of("PROGRAM", program, "LOG_OPTIONS", LOG_OPTIONS,
			"CACHE_LOG", cacheLog, "VM_OPTIONS", VM_OPTIONS, "ARGUMENTS", arguments,
			"STATUS", String.valueOf(UNUSABLE_RUNTIME_STATUS),
			"CACHE", CACHE_FROM_BIN.replace('/', '\\'), "MODULES", MODULES_FROM_BIN.replace('/', '\\'),
			"RUNTIME", RUNTIME_FROM_BIN.replace('/', '\\'), "ARGUMENT_FILE_START", argumentFileLines));
		Files.writeString(path, content.replace("\n", "\r\n"), UTF_8);
	}
}
