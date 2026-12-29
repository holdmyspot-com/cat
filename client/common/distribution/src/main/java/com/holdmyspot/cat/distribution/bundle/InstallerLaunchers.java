package com.holdmyspot.cat.distribution.bundle;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;
import java.util.Set;

/**
 * Writes the launchers in a plugin's {@code bin} folder that run the plugin's installer on the Java runtime in the
 * plugin's {@code bin/runtime} folder, with the plugin's modules and fixed JVM options. The launchers discard the JVM
 * options that the environment supplies, and exit with status 3, writing one line that names the missing file, when
 * the plugin's runtime has no {@code java}. The POSIX launcher of a plugin on a platform other than Windows passes
 * {@code TMPDIR} to Java as {@code -Djava.io.tmpdir} when it names a folder other than Java's default temporary
 * folder on that platform, on the conditions that {@link PluginLaunchers} states for a program's POSIX launcher. Java
 * on Windows follows {@code TEMP} and {@code TMP} and does not understand the {@code /c/Users/...} {@code TMPDIR} that
 * Git Bash gives the POSIX launcher, so a Windows plugin's launcher passes nothing. The installer receives the
 * caller's PATH and working directory, and every other variable of the caller's environment as the caller had it,
 * except the discarded JVM options and the locale variables with the {@code CAT_CALLER_} variables that hold the
 * caller's locale. The POSIX launcher keeps its working values in variables named {@code cat_launcher_*} and never
 * exports them, so a variable that the caller exported under any other name keeps its value; the prefix is reserved
 * for the launcher, which overwrites a caller's variable that starts with it. The PowerShell launcher's variables are
 * PowerShell variables, which are not environment variables.
 */
final class InstallerLaunchers
{
	/**
	 * The path from the plugin's {@code bin/} folder to its Java runtime, with {@code /} separators.
	 */
	private static final String RUNTIME_FROM_BIN = LauncherTemplates.value("RUNTIME");
	/**
	 * The path from the plugin's {@code bin/} folder to its modules, with {@code /} separators.
	 */
	private static final String MODULES_FROM_BIN = LauncherTemplates.value("MODULES");
	/**
	 * The resource that holds the lines of the POSIX launcher that pass {@code TMPDIR} to Java, in the launcher of a
	 * plugin on Linux.
	 */
	private static final String PASS_LINUX_TMPDIR = "installer-tmpdir-linux.sh.fragment";
	/**
	 * The resource that holds the lines of the POSIX launcher that pass {@code TMPDIR} to Java, in the launcher of a
	 * plugin on macOS.
	 */
	private static final String PASS_MACOS_TMPDIR = "installer-tmpdir-macos.sh.fragment";
	/**
	 * The line that stands in the POSIX launcher of a Windows plugin for the lines that pass {@code TMPDIR}.
	 */
	private static final String IGNORE_TMPDIR =
		"# Java on Windows follows TEMP and TMP, and does not read Git Bash's TMPDIR.";
	/**
	 * The resource that holds the POSIX launcher, in which {@code @RUNTIME@} and {@code @MODULES@} stand for the paths
	 * from {@code bin/} to the runtime and to the modules, and {@code @TMPDIR@} for the lines that pass {@code TMPDIR}
	 * to Java.
	 */
	private static final String POSIX_TEMPLATE = "installer.sh.template";
	/**
	 * The resource that holds the PowerShell launcher, in which {@code @RUNTIME@} and {@code @MODULES@} stand for the
	 * paths from {@code bin\} to the runtime and to the modules.
	 */
	private static final String POWERSHELL_TEMPLATE = "installer.ps1.template";
	/**
	 * Launchers are executable by their owner and by users allowed to read the plugin.
	 */
	private static final Set<PosixFilePermission> LAUNCHER_PERMISSIONS =
		Set.copyOf(PosixFilePermissions.fromString("rwxr-xr-x"));

	/**
	 * Writes the installer's launchers: {@code installer} when the plugin has POSIX launchers, and
	 * {@code installer.ps1} on Windows.
	 *
	 * @param bin      the folder that becomes the plugin's {@code bin} folder
	 * @param platform the platform that the plugin runs on
	 * @param posix    {@code true} to write the POSIX launcher; {@code false} only for a plugin on Windows whose harness
	 *                 runs commands in PowerShell, which would resolve the launcher's extensionless path to the POSIX
	 *                 launcher that it cannot run
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code posix} is {@code false} on a platform other than Windows
	 * @throws IOException              if a launcher cannot be written
	 */
	static void write(Path bin, Platform platform, boolean posix) throws IOException
	{
		requireThat(bin, "bin").isNotNull();
		requireThat(platform, "platform").isNotNull();
		if (!posix && !platform.isWindows())
			throw new IllegalArgumentException("A plugin on " + platform.id() + " needs its POSIX installer launcher");
		Path launcher = bin.resolve(PluginDirectory.BIN.relativize(PluginDirectory.INSTALLER));
		Files.createDirectories(bin);
		if (posix)
		{
			Files.writeString(launcher, fill(POSIX_TEMPLATE, '/', tmpdirLines(platform)), UTF_8);
			PosixFileAttributeView attributes = Files.getFileAttributeView(launcher, PosixFileAttributeView.class);
			if (attributes != null)
				attributes.setPermissions(LAUNCHER_PERMISSIONS);
		}
		if (platform.isWindows())
		{
			Path powerShell = launcher.resolveSibling(launcher.getFileName() + ".ps1");
			Files.writeString(powerShell, fill(POWERSHELL_TEMPLATE, '\\', ""), UTF_8);
		}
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
	 * Fills in a template's tokens.
	 *
	 * @param template    the template's resource name
	 * @param separator   the separator of the launcher's paths
	 * @param tmpdirLines the lines that stand for {@code @TMPDIR@}, which only the POSIX template holds
	 * @return the launcher
	 */
	private static String fill(String template, char separator, String tmpdirLines)
	{
		return LauncherTemplates.fill(template, Map.of("RUNTIME", RUNTIME_FROM_BIN.replace('/', separator),
			"MODULES", MODULES_FROM_BIN.replace('/', separator), "TMPDIR", tmpdirLines));
	}

	/**
	 * Prevents instantiation.
	 */
	private InstallerLaunchers()
	{
	}
}
