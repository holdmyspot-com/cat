package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.WRITE;

import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Describes and writes the Java argument file of a CAT plugin directory.
 * <p>
 * The file holds the options that every program's launcher of the plugin passes to Java, so that the command line of a
 * program shows Java, the folder for temporary files when the launcher passes one, the file, the program and the
 * program's arguments. Java expands no variables in such a file and resolves a relative path against the current
 * folder, so the file holds absolute paths and serves only the {@code bin/} folder that it was written for. Its first
 * line is a comment that names that folder, and a launcher passes Java the file only when that line names the
 * launcher's own folder. Whoever places a plugin directory, such as an installer, writes the file with {@link #write}
 * from the release's {@link #TEMPLATE}; release archives, copies of a plugin directory and the plugin's packaged
 * identity leave the file out. Verification of a plugin directory rejects a file that a launcher of the plugin could
 * pass to Java, unless it is the one that {@link #write} writes for that folder.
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
	 * The start of the argument file's first line, which the folder that the file was written for completes. The
	 * release's {@link #TEMPLATE} and both forms of launcher hold the same text.
	 */
	private static final String HEADER = "# CAT launcher options for ";
	/**
	 * The size in bytes of the largest argument file or {@link #TEMPLATE} that is read. An argument file that
	 * {@link #write} writes is a few lines, each of which names the folder at most once, and so is far smaller even for
	 * the longest path that an operating system accepts.
	 */
	private static final int MAXIMUM_SIZE = 1 << 20;
	/**
	 * A character that ends a line for at least one reader of the argument file: a line feed, a carriage return, a NUL,
	 * or the Ctrl-Z that Windows programs read as the end of a file.
	 */
	private static final Pattern LINE_END = Pattern.compile("[\\r\\n\\x00\\x1A]");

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
	 * Writes the argument file of a plugin directory from the directory's {@link #TEMPLATE}, naming the real location of
	 * its {@code bin/} folder. The file passes Java the {@link StartupCache startup cache} when the directory holds one.
	 * A file or symbolic link already at {@link #PATH} is replaced, and a link's target stays unchanged. A process that
	 * reads the file sees its previous or complete new content, never part of it.
	 *
	 * @param plugin   the plugin directory
	 * @param replacer puts the new file in place
	 * @return {@code true} if the directory now holds the argument file, or holds no template and so takes no file;
	 *         {@code false} if the file cannot name the folder, as {@link #content} describes, in which case nothing is
	 *         written
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if {@code bin/} or the template is a symbolic link or of another wrong kind, the
	 *                              template's first line is not the one that names the folder, or the files cannot be
	 *                              read or written
	 */
	public static boolean write(Path plugin, FileReplacer replacer) throws IOException
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		Path directory = plugin.toRealPath();
		Path template = directory.resolve(TEMPLATE);
		if (Files.notExists(template, NOFOLLOW_LINKS))
			return true;
		// A link at bin/ would put the file outside the plugin directory
		Path bin = directory.resolve(PluginDirectory.BIN);
		if (!Files.isDirectory(bin, NOFOLLOW_LINKS))
			throw new IOException("Not a folder: " + bin);
		if (!Files.isRegularFile(template, NOFOLLOW_LINKS))
			throw new IOException("Not a regular file: " + template);
		String packaged = BoundedInput.readUtf8(template, MAXIMUM_SIZE, "launcher argument file template");
		// A launcher passes Java the file only when its first line names the launcher's folder
		String firstLine = HEADER + BIN_PLACEHOLDER;
		if (!packaged.lines().findFirst().equals(Optional.of(firstLine)))
			throw new IOException("The first line of " + template + " is not \"" + firstLine + "\"");

		boolean hasStartupCache = Files.isRegularFile(directory.resolve(StartupCache.FILE), NOFOLLOW_LINKS);
		Optional<String> content = content(packaged, bin, hasStartupCache, Platform.current());
		if (content.isEmpty())
			return false;
		replace(directory.resolve(PATH), content.get().getBytes(UTF_8), replacer);
		return true;
	}

	/**
	 * Writes the argument file as {@link #write} does, for a plugin directory that is used whether or not it holds the
	 * file: without it, each launcher passes Java the options on its command line. A failure to write is reported and
	 * not thrown.
	 *
	 * @param plugin   the plugin directory
	 * @param replacer puts the new file in place
	 * @param notices  receives one line that names the file and the reason when the file is not written
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static void writeOrReport(Path plugin, FileReplacer replacer, PrintWriter notices)
	{
		requireThat(plugin, "plugin").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(notices, "notices").isNotNull();
		try
		{
			if (!write(plugin, replacer))
			{
				report(plugin, "the file cannot name a folder whose path holds a control character or, on Windows, a " +
					"character outside ASCII", notices);
			}
		}
		catch (IOException e)
		{
			report(plugin, e.toString(), notices);
		}
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private LauncherArgumentFile()
	{
	}

	/**
	 * Puts a new file in place of an argument file, so that a process that reads the argument file sees its previous or
	 * complete new content.
	 *
	 * @param file     the argument file, whose folder is a folder and not a link
	 * @param content  the new content
	 * @param replacer renames the new file over the argument file
	 * @throws IOException if the new file cannot be written or put in place
	 */
	private static void replace(Path file, byte[] content, FileReplacer replacer) throws IOException
	{
		Path folder = file.getParent();
		Path pending = createPending(folder);
		try
		{
			try (FileChannel channel = FileChannel.open(pending, WRITE))
			{
				ByteBuffer buffer = ByteBuffer.wrap(content);
				while (buffer.hasRemaining())
					channel.write(buffer);
				replacer.force(channel);
			}
			replacer.replace(pending, file);
			replacer.forceDirectory(folder);
		}
		finally
		{
			Files.deleteIfExists(pending);
		}
	}

	/**
	 * Creates the empty file that becomes an argument file, which every user who can run a launcher may read.
	 *
	 * @param folder the argument file's folder
	 * @return the new file
	 * @throws IOException if the file cannot be created
	 */
	private static Path createPending(Path folder) throws IOException
	{
		String prefix = ".launcher.args-";
		String suffix = ".new";
		if (!PortableFiles.hasModes(folder))
			return Files.createTempFile(folder, prefix, suffix);
		return Files.createTempFile(folder, prefix, suffix,
			PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-r--r--")));
	}

	/**
	 * Reports that a plugin directory's argument file was not written.
	 *
	 * @param plugin  the plugin directory
	 * @param reason  why the file was not written
	 * @param notices receives the report as one line
	 */
	private static void report(Path plugin, String reason, PrintWriter notices)
	{
		notices.println("CAT could not write " + plugin.resolve(PATH) + ", so each launcher of this plugin copy passes " +
			"Java its options on the command line: " + reason);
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

	/**
	 * Checks that a plugin directory holds no argument file that a launcher of the plugin could pass to Java, other than
	 * the one that an installation writes for the plugin's folder.
	 * <p>
	 * A launcher passes Java the file when the file's first line names the launcher's folder, and the two forms of
	 * launcher do not read the same text as that line. The file therefore counts as one that a launcher could pass when
	 * any of its lines holds the first line's text followed by a path to the plugin's {@code bin/} folder. Such a file
	 * must equal the content that an installation writes from the plugin's {@link #TEMPLATE}, with or without the
	 * startup cache. Any other regular file passes, because the launchers ignore it.
	 *
	 * @param plugin the plugin directory, whose packaged files, the template among them, are already verified
	 * @throws IOException if the argument file is not a regular file, such as a symbolic link, is larger than
	 *                     {@value #MAXIMUM_SIZE} bytes, names the plugin's {@code bin/} folder but differs from the
	 *                     content that an installation writes, or cannot be read
	 */
	static void requireGenuine(Path plugin) throws IOException
	{
		Path file = plugin.resolve(PATH);
		if (Files.notExists(file, NOFOLLOW_LINKS))
			return;
		if (!Files.isRegularFile(file, NOFOLLOW_LINKS))
			throw new IOException("Plugin argument file is not a regular file; delete it: " + file);
		if (Files.size(file) > MAXIMUM_SIZE)
		{
			throw new IOException("Plugin argument file is larger than " + MAXIMUM_SIZE + " bytes, unlike any that an " +
				"installation writes; delete it: " + file);
		}

		byte[] content = Files.readAllBytes(file);
		Path bin = plugin.resolve(PluginDirectory.BIN).toRealPath();
		if (mayName(new String(content, UTF_8), bin) && !isWritten(plugin, bin, content))
		{
			throw new IOException("Plugin argument file names this plugin's folder but differs from the one that an " +
				"installation writes; delete it, after which each launcher passes Java its own options: " + file);
		}
	}

	/**
	 * Indicates whether a launcher could read a folder as the one that an argument file's content names.
	 *
	 * @param content the file's content
	 * @param folder  the folder, with its symbolic links resolved
	 * @return {@code true} if any line holds the first line's text followed by a path to the folder
	 * @throws IOException if a named folder cannot be compared with {@code folder}
	 */
	private static boolean mayName(String content, Path folder) throws IOException
	{
		// A POSIX shell drops the NUL bytes of the line that it reads, while another reader may end the line at one
		for (String text : List.of(content, content.replace("\0", "")))
		{
			for (String line : LINE_END.split(text))
			{
				for (int start = line.indexOf(HEADER); start >= 0; start = line.indexOf(HEADER, start + 1))
				{
					if (isPathTo(line.substring(start + HEADER.length()), folder))
						return true;
				}
			}
		}
		return false;
	}

	/**
	 * Indicates whether a launcher could be started from a folder under a name.
	 *
	 * @param name   the name that the argument file holds
	 * @param folder the folder, with its symbolic links resolved
	 * @return {@code true} if the name is an absolute path to the folder, such as one through a symbolic link, or, on
	 *         Windows, a name whose reading by {@code cmd.exe} Java cannot tell
	 * @throws IOException if the named folder cannot be compared with {@code folder}
	 */
	private static boolean isPathTo(String name, Path folder) throws IOException
	{
		boolean isWindows = Platform.current().isWindows();
		// cmd.exe reads the file in the console's code page, in which other bytes can spell the folder's name
		if (isWindows && !US_ASCII.newEncoder().canEncode(name))
			return true;
		Path named;
		try
		{
			named = Path.of(name);
		}
		catch (InvalidPathException _)
		{
			// Java rejects some forms of a folder that cmd.exe accepts, such as //?/C:/folder
			return isWindows;
		}
		return named.isAbsolute() && Files.isDirectory(named) && Files.isSameFile(named, folder);
	}

	/**
	 * Indicates whether an argument file's content is what an installation writes for a plugin.
	 *
	 * @param plugin  the plugin directory
	 * @param bin     the plugin's {@code bin/} folder, with its symbolic links resolved
	 * @param content the argument file's content
	 * @return {@code true} if the plugin holds its {@link #TEMPLATE} and the content is what the template yields for the
	 *         folder, with or without the startup cache
	 * @throws IOException if the template cannot be read
	 */
	private static boolean isWritten(Path plugin, Path bin, byte[] content) throws IOException
	{
		Path template = plugin.resolve(TEMPLATE);
		if (!Files.isRegularFile(template, NOFOLLOW_LINKS))
			return false;
		String packaged = Files.readString(template);
		return Stream.of(false, true).
			flatMap(hasStartupCache -> content(packaged, bin, hasStartupCache, Platform.current()).stream()).
			anyMatch(written -> Arrays.equals(written.getBytes(UTF_8), content));
	}
}
