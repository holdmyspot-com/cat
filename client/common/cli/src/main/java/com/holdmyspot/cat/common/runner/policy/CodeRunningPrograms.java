package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides whether a program runs code that its arguments, its input or its configuration give it: a shell, a wrapper
 * that starts another program, a command of a shell that runs other code, an interpreter, a package runner, or
 * {@code git}, {@code ssh} or {@code docker}. A check of the files that a command names says little about what such a
 * program runs.
 * <p>
 * The decision reads names alone, and this class knows only the names that it lists: {@link #includes} reads the name
 * that the caller gives. A program that runs other code under a name of its own, such as a copy or a hard link of an
 * interpreter, passes.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class CodeRunningPrograms
{
	/**
	 * The names, in lower case and without a Windows program's extension or a version number, of the shells, of the
	 * programs that start another program, of the commands of a shell that run other code, of the interpreters and of
	 * the programs that run the programs of packages. The words of such a program name the script or the program that it
	 * runs, so a shell command is read on past its name.
	 */
	private static final Set<String> SCRIPT_RUNNER_NAMES = Set.of(
		"sh", "bash", "dash", "zsh", "ksh", "mksh", "csh", "tcsh", "fish", "ash", "rbash", "busybox", "toybox", "cmd",
		"powershell", "pwsh",
		"env", "nohup", "timeout", "xargs", "nice", "setsid", "sudo", "doas", "su", "runuser", "stdbuf", "ionice", "chrt",
		"taskset", "flock", "unshare", "nsenter", "chroot", "strace", "ltrace", "find", "parallel", "watch", "script",
		"setarch", "prlimit", "systemd-run",
		"eval", "exec", "command", "builtin", ".", "source", "trap", "enable", "mapfile", "readarray", "compgen",
		"complete", "fc", "bind", "time",
		"python", "pythonw", "pypy", "node", "nodejs", "deno", "bun", "ruby", "jruby", "perl", "php", "lua", "luajit",
		"tclsh", "wish", "expect", "awk", "gawk", "mawk", "nawk", "sed", "make", "gmake", "osascript", "java", "jshell",
		"rscript", "julia", "groovy", "kotlin", "scala", "swift", "guile", "sbcl", "racket", "ghci", "runhaskell",
		"runghc", "irb", "go",
		"npx", "npm", "yarn", "pnpm", "uv", "uvx", "pipx", "poetry");
	/**
	 * The names, in the same form, of the tools that run commands that their arguments or their configuration give them,
	 * such as an alias of {@code git}, a {@code ProxyCommand} of {@code ssh} or the command of a container that
	 * {@code docker} starts. Their words name no script that they run.
	 */
	private static final Set<String> COMMAND_RUNNING_TOOL_NAMES = Set.of("git", "ssh", "docker");
	/**
	 * The extension with which Windows names a program or a batch file.
	 */
	private static final Pattern WINDOWS_EXTENSION = Pattern.compile("\\.(exe|cmd|bat)$");
	/**
	 * A version number at the end of a program's name, such as that of {@code python3.12}.
	 */
	private static final Pattern VERSION_SUFFIX = Pattern.compile("-?[0-9]+(\\.[0-9]+)*$");

	/**
	 * Prevents construction.
	 */
	private CodeRunningPrograms()
	{
	}

	/**
	 * Indicates whether a program runs code that its arguments, its input or its configuration give it.
	 *
	 * @param program the word that names the program: a bare name or a path, with {@code /} or {@code \} as its
	 *                separator
	 * @return {@code true} if the name of the program's file, compared without case, without a Windows program's
	 *   extension and with or without a version number at its end, is one of the names that this class lists
	 * @throws NullPointerException if {@code program} is null
	 */
	static boolean includes(String program)
	{
		requireThat(program, "program").isNotNull();
		return findScriptRunnerName(program).isPresent() ||
			findListedName(program, COMMAND_RUNNING_TOOL_NAMES).isPresent();
	}

	/**
	 * Finds the name under which this class lists a program that runs the script or the program that its words name: a
	 * shell, a wrapper, a command of a shell, an interpreter or a package runner.
	 *
	 * @param program the word that names the program: a bare name or a path, with {@code /} or {@code \} as its
	 *                separator
	 * @return the listed name that matches the program's file as {@link #includes} matches it, or empty if the program is
	 *   none of these
	 */
	static Optional<String> findScriptRunnerName(String program)
	{
		return findListedName(program, SCRIPT_RUNNER_NAMES);
	}

	/**
	 * Finds the name of a list that matches a program's file.
	 *
	 * @param program the word that names the program
	 * @param names   the listed names
	 * @return the matching name, or empty if the list holds none
	 */
	private static Optional<String> findListedName(String program, Set<String> names)
	{
		int start = Math.max(program.lastIndexOf('/'), program.lastIndexOf('\\')) + 1;
		String fileName = program.substring(start).toLowerCase(Locale.ROOT);
		String name = WINDOWS_EXTENSION.matcher(fileName).replaceFirst("");
		if (names.contains(name))
			return Optional.of(name);
		return Optional.of(VERSION_SUFFIX.matcher(name).replaceFirst("")).filter(names::contains);
	}
}
