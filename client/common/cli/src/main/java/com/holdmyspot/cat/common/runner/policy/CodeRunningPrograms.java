package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides whether a program runs code that its arguments or its input give it: a shell, a wrapper that starts another
 * program, a command of a shell that runs other code, an interpreter or a package runner. A check of the files that a
 * command names says little about what such a program runs.
 * <p>
 * The decision reads the program's name alone: it follows no symbolic link and knows only the names that it lists, so a
 * program that runs other code under a name of its own passes.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class CodeRunningPrograms
{
	/**
	 * The names, in lower case and without a Windows program's extension or a version number, of the shells, of the
	 * programs that start another program, of the commands of a shell that run other code, of the interpreters and of
	 * the programs that run the programs of packages.
	 */
	private static final Set<String> NAMES = Set.of(
		"sh", "bash", "dash", "zsh", "ksh", "mksh", "csh", "tcsh", "fish", "ash", "rbash", "busybox", "toybox", "cmd",
		"powershell", "pwsh",
		"env", "nohup", "timeout", "xargs", "nice", "setsid", "sudo", "doas", "su", "runuser", "stdbuf", "ionice", "chrt",
		"taskset", "flock", "unshare", "nsenter", "chroot", "strace", "ltrace", "find", "parallel", "watch", "script",
		"eval", "exec", "command", "builtin", ".", "source", "trap", "enable", "mapfile", "readarray", "compgen",
		"complete", "fc", "bind", "time",
		"python", "pythonw", "pypy", "node", "nodejs", "deno", "bun", "ruby", "jruby", "perl", "php", "lua", "luajit",
		"tclsh", "wish", "expect", "awk", "gawk", "mawk", "nawk", "sed", "make", "gmake", "osascript", "java", "jshell",
		"rscript", "julia", "groovy", "kotlin", "scala", "swift", "guile", "sbcl", "racket", "ghci", "runhaskell",
		"runghc", "irb",
		"npx", "npm", "yarn", "pnpm", "uv", "uvx", "pipx", "poetry");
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
	 * Indicates whether a program runs code that its arguments or its input give it.
	 *
	 * @param program the word that names the program: a bare name or a path, with {@code /} or {@code \} as its
	 *                separator
	 * @return {@code true} if the name of the program's file, compared without case, without a Windows program's
	 *   extension and with or without a version number at its end, is one of the names that this class lists
	 * @throws NullPointerException if {@code program} is null
	 */
	public static boolean includes(String program)
	{
		requireThat(program, "program").isNotNull();
		int start = Math.max(program.lastIndexOf('/'), program.lastIndexOf('\\')) + 1;
		String fileName = program.substring(start).toLowerCase(Locale.ROOT);
		String name = WINDOWS_EXTENSION.matcher(fileName).replaceFirst("");
		return NAMES.contains(name) || NAMES.contains(VERSION_SUFFIX.matcher(name).replaceFirst(""));
	}
}
