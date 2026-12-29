package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.US_ASCII;

import com.holdmyspot.cat.common.Platform;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Describes the installation-written Java argument file of a CAT plugin directory.
 * <p>
 * The file holds the options that every program's launcher of the plugin passes to Java, so that the command line of a
 * program shows Java, the folder for temporary files when the launcher passes one, the file, the program and the
 * program's arguments. Java expands no variables in such a file and resolves a relative path against the current
 * folder, so the file holds absolute paths and serves only the {@code bin/} folder that it was written for. Its first
 * line is a comment that names that folder, and a launcher passes Java the file only when that line names the
 * launcher's own folder. The installation that places a plugin directory writes the file from the release's
 * {@link #TEMPLATE}; release archives, copies of a plugin directory and the plugin's packaged identity leave the file
 * out.
 */
public final class LauncherArgumentFile
{
	/**
	 * The argument file, relative to the plugin directory.
	 */
	public static final Path PATH = PluginDirectory.BIN.resolve("launcher.args");
	/**
	 * The release's file from which an installation writes the argument file, relative to the plugin directory. It holds
	 * the argument file's lines, with {@link #BIN_PLACEHOLDER} where the path of the plugin's {@code bin/} folder goes.
	 * Its first line is the comment that names that folder, and every other argument that holds the placeholder is
	 * enclosed in double quotes.
	 */
	public static final Path TEMPLATE = PluginDirectory.BIN.resolve("launcher.args.template");
	/**
	 * The text that stands in {@link #TEMPLATE} for the path of the plugin's {@code bin/} folder.
	 */
	public static final String BIN_PLACEHOLDER = "{bin}";
	/**
	 * The path from a plugin's {@code bin/} folder to its {@link StartupCache startup cache}.
	 */
	private static final Path CACHE_FROM_BIN = PluginDirectory.BIN.relativize(StartupCache.FILE);

	/**
	 * Returns the content of the argument file of a plugin's {@code bin/} folder. The file cannot name a folder whose
	 * path holds a control character, such as a line break, or, for a Windows plugin, a character outside ASCII.
	 *
	 * @param template        the content of the release's {@link #TEMPLATE}
	 * @param bin             the plugin's {@code bin/} folder, with its symbolic links resolved
	 * @param hasStartupCache {@code true} if the plugin holds its {@link StartupCache startup cache}, which the file then
	 *                        passes to Java
	 * @param platform        the platform that the plugin runs on
	 * @return the content, or empty if the argument file cannot name the folder
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code template} is blank or {@code bin} is relative
	 */
	public static Optional<String> content(String template, Path bin, boolean hasStartupCache, Platform platform)
	{
		requireThat(template, "template").isNotBlank();
		requireThat(bin, "bin").isAbsolute();
		requireThat(platform, "platform").isNotNull();
		String folder = bin.toString();
		boolean holdsControlCharacter = folder.chars().anyMatch(Character::isISOControl);
		// On Windows, Java reads the file in the system's code page and cmd.exe reads its first line in the console's,
		// which can differ, while both read ASCII alike
		boolean isUnreadableOnWindows = platform.isWindows() && !US_ASCII.newEncoder().canEncode(folder);
		if (holdsControlCharacter || isUnreadableOnWindows)
			return Optional.empty();

		// The first line is a comment, which Java does not parse, so the launcher compares the folder as it is
		String namedFolder = folder;
		if (platform.isWindows())
			namedFolder = folder.replace('\\', '/');
		List<String> lines = template.lines().toList();
		StringBuilder content = new StringBuilder(lines.getFirst().replace(BIN_PLACEHOLDER, namedFolder)).append('\n');
		if (hasStartupCache)
		{
			content.append("-XX:AOTCache=\"").append(escape(bin.resolve(CACHE_FROM_BIN).toString())).append("\"\n");
		}

		String escapedFolder = escape(folder);
		for (String line : lines.subList(1, lines.size()))
			content.append(line.replace(BIN_PLACEHOLDER, escapedFolder)).append('\n');
		return Optional.of(content.toString());
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private LauncherArgumentFile()
	{
	}

	/**
	 * Returns a path as it appears inside a double-quoted argument of an argument file, where Java reads a backslash as
	 * the start of an escape and a double quote as the end of the argument.
	 *
	 * @param path the path
	 * @return the escaped path
	 */
	private static String escape(String path)
	{
		return path.replace("\\", "\\\\").replace("\"", "\\\"");
	}
}
