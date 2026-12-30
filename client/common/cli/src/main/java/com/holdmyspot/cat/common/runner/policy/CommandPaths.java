package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads the paths that the words of a command name, as its shell and its platform read them.
 */
public final class CommandPaths
{
	/**
	 * The advice that ends a refusal of a name that may be a parameter and its value in one word, as
	 * {@code -Method:Get} is, from which CAT takes names such as {@code d:Get}.
	 */
	static final String TWO_WORDS_ADVICE = "If the argument is a parameter and its value, such as -Method:Get, you can " +
		"write them as two words (-Method Get).";
	/**
	 * The drive letter and colon that start a name.
	 */
	static final Pattern DRIVE_LETTER = Pattern.compile("[A-Za-z]:");
	/**
	 * The characters that Windows allows in no file's name and that no pattern of file names holds.
	 */
	static final Pattern NEVER_IN_NAMES = Pattern.compile("[<>|\"\\p{Cntrl}]");
	/**
	 * The start of a path through a share or a device: two separators, a host and more.
	 */
	private static final Pattern UNC_PATH = Pattern.compile("[\\\\/]{2,}[^\\\\/]+[\\\\/]+[^\\\\/]");
	/**
	 * The start of a name from which Windows reads a file without a current folder: a drive letter, a colon and a
	 * separator, or two separators.
	 */
	private static final Pattern FULL_PATH_START = Pattern.compile("[A-Za-z]:[\\\\/]|[\\\\/]{2}");
	/**
	 * The start of a device path: two separators, {@code .} or {@code ?} and a separator, or {@code \??\}.
	 */
	private static final Pattern DEVICE_PATH =
		Pattern.compile("(?:[\\\\/]{2,}[.?]|[\\\\/]+\\?\\?)[\\\\/]+[^\\\\/]");
	/**
	 * The start of a path on a share or a device.
	 */
	private static final Pattern TWO_SEPARATORS = Pattern.compile("[\\\\/]{2}");
	/**
	 * The type of the stream that holds a file's content, at the end of a name: {@code key::$DATA} and {@code key} open
	 * the same content.
	 */
	private static final Pattern DATA_STREAM_TYPE = Pattern.compile("(?i):\\$DATA$");
	/**
	 * The blanks at the end of a name, which Windows leaves out of the file's name.
	 */
	private static final Pattern TRAILING_BLANKS = Pattern.compile(" +$");
	/**
	 * The periods and blanks at the end of a name, which Windows leaves out of the file's name.
	 */
	static final Pattern TRAILING_PERIODS_AND_BLANKS = Pattern.compile("[. ]+$");
	/**
	 * The separators between the parts of a path, of either kind.
	 */
	private static final Pattern SEPARATORS = Pattern.compile("[\\\\/]+");

	/**
	 * Prevents instances.
	 */
	private CommandPaths()
	{
	}

	/**
	 * Returns the Windows path that a path such as {@code /c/tools} names: its first folder is one letter, which is the
	 * drive's, and more follows it. The result is text, because only Windows reads it as a path with a drive.
	 *
	 * @param shellPath a path as a shell command writes it
	 * @return the path with its drive letter in upper case, such as {@code C:/tools}, or empty if {@code shellPath}
	 *   names no drive in this way, as {@code /tmp/key}, {@code /c}, {@code //server/share}, {@code C:/tools} and
	 *   {@code keys/key} do not, or if its {@code ..} parts lead above the drive, as those of {@code /c/../tmp/key} do
	 */
	public static Optional<String> findDrivePath(String shellPath)
	{
		boolean namesDrive = shellPath.length() > 2 && shellPath.startsWith("/") &&
			Character.isLetter(shellPath.charAt(1)) && shellPath.charAt(2) == '/';
		// Git for Windows reads /c/../tmp as its own /tmp, not as a folder of drive C
		if (!namesDrive || climbsAboveStart(shellPath.substring(2)))
			return Optional.empty();
		return Optional.of(Character.toUpperCase(shellPath.charAt(1)) + ":" + shellPath.substring(2));
	}

	/**
	 * Returns the path below the home folder that a word names: the word starts with {@code ~/}, or on Windows with
	 * {@code ~\}.
	 *
	 * @param word     a word of a command
	 * @param platform the platform that reads the word
	 * @return the path below the home folder, without the separators that start it, or empty if the word names no path
	 *   under the home folder, as {@code ~user/key}, {@code ./~/key} and, outside Windows, {@code ~\key} do not
	 */
	public static Optional<String> findHomeRelative(String word, Platform platform)
	{
		boolean namesHome = word.startsWith("~/") || (platform.isWindows() && word.startsWith("~\\"));
		if (!namesHome)
			return Optional.empty();
		String leadingSeparators = "^/+";
		if (platform.isWindows())
			leadingSeparators = "^[/\\\\]+";
		return Optional.of(word.substring(2).replaceFirst(leadingSeparators, ""));
	}

	/**
	 * Indicates whether a name starts with two separators, of either kind, ahead of a host and more, as
	 * {@code \\server\share}, {@code //localhost/C$} and the device path {@code \\.\C:\key} do. Windows opens such a
	 * name through the network or a device.
	 *
	 * @param name a word or a part of a word of a command
	 * @return {@code true} if it does; {@code //} and {@code \\n}, with nothing after a host, do not
	 */
	public static boolean isUncPath(String name)
	{
		return UNC_PATH.matcher(name).lookingAt();
	}

	/**
	 * Indicates whether a name is a drive and a path below the current folder of that drive, such as {@code C:key} or
	 * {@code C:keys\key}: one letter and a colon, followed by a path that starts with no separator and holds no further
	 * colon apart from the {@code ::$DATA} that names a file's content.
	 *
	 * @param name a word or a part of a word of a command
	 * @return {@code true} if it is; {@code D:}, {@code D:\key} and the pattern {@code s:a:b:} of an editing program are
	 *   not
	 */
	public static boolean isDriveRelative(String name)
	{
		if (!DRIVE_LETTER.matcher(name).lookingAt())
			return false;
		String path = name.substring(2).replaceFirst("(?i)::\\$DATA$", "");
		boolean startsWithSeparator = path.startsWith("/") || path.startsWith("\\");
		return !path.isEmpty() && !startsWithSeparator && !path.contains(":");
	}

	/**
	 * Indicates whether a command reads a path from its folder: the path has no root, or on Windows its root names no
	 * drive, as in {@code \keys\key}, or names the folder's drive with no separator after it, as in {@code C:keys\key}
	 * for a folder on drive {@code C:}.
	 *
	 * @param path   a path that a command names
	 * @param folder the folder that the command runs in
	 * @return {@code true} if the command reads {@code path} from {@code folder}
	 */
	public static boolean isReadFromFolder(Path path, Path folder)
	{
		Path root = path.getRoot();
		if (root == null)
			return true;
		if (path.isAbsolute())
			return false;

		// Only Windows gives a relative path a root: \ names no drive, and C: names a drive's current folder
		String drive = root.toString();
		boolean namesNoDrive = !drive.contains(":");
		return namesNoDrive || folder.toString().regionMatches(true, 0, drive, 0, drive.length());
	}

	/**
	 * Returns the name of the file whose content a name opens. Outside Windows, that is the name itself. So is a name
	 * that holds a character that no file's name does, such as {@code |}. On Windows, the trailing periods and blanks,
	 * apart from those of a last part {@code .} or {@code ..}, and a trailing {@code ::$DATA} are left out, and so is the
	 * alternate stream of a file, as in {@code keys\key:token}: the result names the file that holds the stream. A stream
	 * is named by the one colon that the name holds after its drive, in its last part.
	 *
	 * @param name     a word or a part of a word of a command
	 * @param platform the platform that reads the name
	 * @return the file's name, which need not name an existing file
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if on Windows the name is one that CAT cannot check: a device, such as
	 *                                 {@code \\.\C:\key} or {@code \??\C:\key}; a folder's index
	 *                                 ({@code ::$INDEX_ALLOCATION}); another {@code ::$} stream type; or a stream of a
	 *                                 path that starts with a drive and a separator, or with two separators, or as
	 *                                 {@code /c/} does, and whose file does not exist
	 */
	public static String toOpenedName(String name, Platform platform) throws SessionRefusedException
	{
		requireThat(name, "name").isNotNull();
		requireThat(platform, "platform").isNotNull();
		if (!platform.isWindows() || NEVER_IN_NAMES.matcher(name).find())
			return name;
		String trimmed = removeIgnoredEnd(name);
		if (trimmed.isEmpty())
			return name;

		boolean namesDevice = DEVICE_PATH.matcher(trimmed).lookingAt();
		boolean namesIndex = trimmed.toUpperCase(Locale.ROOT).contains(":$INDEX_ALLOCATION");
		if (namesDevice || namesIndex)
			throw refuseUncheckable(name);
		String file = DATA_STREAM_TYPE.matcher(trimmed).replaceFirst("");
		// Only the content's own type was removed, so what remains names another stream type
		if (file.contains("::$"))
			throw refuseUncheckable(name);

		int start = findPathStart(file);
		int lastPart = findLastPartStart(file);
		int colon = file.indexOf(':', start);
		// Two colons, as in the pattern s:a:b: of an editing program, or one in a folder's part name no stream
		boolean namesStream = colon > lastPart && colon == file.lastIndexOf(':');
		if (!namesStream)
			return file;
		String holder = removeIgnoredEnd(file.substring(0, colon));
		boolean isFullPath = FULL_PATH_START.matcher(holder).lookingAt() || findDrivePath(holder).isPresent();
		if (isFullPath && !isExistingFile(holder))
			throw refuseUncheckable(name);
		return holder;
	}

	/**
	 * Returns a name without the periods and blanks at its end, which Windows leaves out of a file's name. A last part
	 * {@code .} or {@code ..} keeps its periods, because it names a folder.
	 *
	 * @param name a name, as a command of Windows writes it
	 * @return the name without them
	 */
	private static String removeIgnoredEnd(String name)
	{
		String withoutBlanks = TRAILING_BLANKS.matcher(name).replaceFirst("");
		String lastPart = withoutBlanks.substring(findLastPartStart(withoutBlanks));
		if (lastPart.equals(".") || lastPart.equals(".."))
			return withoutBlanks;
		return TRAILING_PERIODS_AND_BLANKS.matcher(name).replaceFirst("");
	}

	/**
	 * Returns where the path of a name starts: after its drive, if it names one.
	 *
	 * @param name a name, as a command of Windows writes it
	 * @return the index
	 */
	private static int findPathStart(String name)
	{
		if (DRIVE_LETTER.matcher(name).lookingAt())
			return 2;
		return 0;
	}

	/**
	 * Returns where the last part of a name's path starts.
	 *
	 * @param name a name, as a command of Windows writes it
	 * @return the index
	 */
	private static int findLastPartStart(String name)
	{
		return Math.max(findPathStart(name), Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
	}

	/**
	 * Returns the names of the files whose content the names of a command open, as {@link #toOpenedName} reads each. A
	 * name that a shell of the command receives as code is not one name of a file, so it stays as it is.
	 *
	 * @param names      the words and parts of words of the command that may name files
	 * @param shellCodes the texts among them that shells receive as code, as {@link ShellCommand} finds them
	 * @param platform   the platform that reads the names
	 * @return the names, each once, in the order of {@code names}
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if {@link #toOpenedName} refuses a name
	 */
	public static List<String> toOpenedNames(List<String> names, Set<String> shellCodes, Platform platform)
		throws SessionRefusedException
	{
		requireThat(names, "names").isNotNull();
		requireThat(shellCodes, "shellCodes").isNotNull();
		Set<String> opened = new LinkedHashSet<>();
		for (String name : names)
		{
			if (shellCodes.contains(name))
				opened.add(name);
			else
				opened.add(toOpenedName(name, platform));
		}
		return List.copyOf(opened);
	}

	/**
	 * Refuses on Windows a drive-relative name, such as {@code D:key}, of another drive than the command's folder:
	 * Windows reads it from the current folder of that drive, which CAT cannot know. A folder on a share lies on no
	 * drive.
	 * <p>
	 * A parameter and its value, such as {@code -Method:Get}, gives such a name too: {@code d:Get}, as a value attached
	 * to a short option. The refusal says how to pass the two.
	 *
	 * @param name     a word or a part of a word of a command
	 * @param folder   the folder that the command runs in
	 * @param platform the platform that reads the name
	 * @throws SessionRefusedException if the name is a drive-relative path of another drive on Windows
	 */
	public static void requireSameDrive(String name, Path folder, Platform platform) throws SessionRefusedException
	{
		if (!platform.isWindows() || !isDriveRelative(name))
			return;
		if (folder.toString().regionMatches(true, 0, name, 0, 2))
			return;

		String drive = name.substring(0, 1).toUpperCase(Locale.ROOT);
		throw new SessionRefusedException("CAT does not start the session: a credential command names " + name +
			", which Windows reads from the current folder of drive " + drive + ":, and CAT cannot know that folder. " +
			"Name the file by a full path, such as " + drive + ":/Keys/key, then start the session again. " +
			TWO_WORDS_ADVICE);
	}

	/**
	 * Refuses a path that leads to a share or a device, whose files the rules on the sessions' own paths do not cover:
	 * one whose text starts with two separators, as {@code \\server\share\tools} does, and an absolute one that its
	 * symbolic links lead to such a path or through a folder with one. A relative path is checked by its text alone.
	 *
	 * @param path  the path
	 * @param named the words with which the refusal names the path, which begin it
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code named} is blank
	 * @throws IOException              if a symbolic link in the path cannot be read, or the path follows more than 40
	 *                                  links
	 * @throws PolicyRefusal            if the path leads to a share or a device
	 */
	public static void requireNoShare(Path path, String named) throws IOException, PolicyRefusal
	{
		requireThat(path, "path").isNotNull();
		requireThat(named, "named").isNotBlank();
		requireNoTwoSeparators(path.toString(), named);
		if (!path.isAbsolute())
			return;

		List<Path> reached = new ArrayList<>(RealPaths.findLinkFolders(path));
		reached.add(RealPaths.resolve(path));
		for (Path step : reached)
			requireNoTwoSeparators(step.toString(), named + ", which leads through " + step);
	}

	/**
	 * Indicates whether a path starts with two separators, of either kind, as {@code \\server\share\key} and
	 * {@code //localhost/C$} do: it leads to a share or a device, whose files the rules on the sessions' own paths do not
	 * cover.
	 *
	 * @param path the path, as text
	 * @return {@code true} if it does
	 */
	static boolean startsWithTwoSeparators(String path)
	{
		return TWO_SEPARATORS.matcher(path).lookingAt();
	}

	/**
	 * Refuses a path that starts with two separators, as {@link #startsWithTwoSeparators} decides.
	 *
	 * @param path  the path, as text
	 * @param named the words with which the refusal names the path, which begin it
	 * @throws PolicyRefusal if the path starts with two separators
	 */
	static void requireNoTwoSeparators(String path, String named) throws PolicyRefusal
	{
		if (startsWithTwoSeparators(path))
		{
			throw new PolicyRefusal(named + ", which starts with two separators, so it leads to a share or a device that " +
				"the sessions' rules do not cover", "Use a path on a drive instead, such as C:/Tools, then start a new " +
				"session");
		}
	}

	/**
	 * Indicates whether the {@code ..} parts of a path lead above the folder that the path starts in.
	 *
	 * @param path the path below that folder
	 * @return {@code true} if they do at any point of the path
	 */
	private static boolean climbsAboveStart(String path)
	{
		int depth = 0;
		for (String part : SEPARATORS.split(path))
		{
			switch (part)
			{
				case "", "." ->
				{
				}
				case ".." -> --depth;
				default -> ++depth;
			}
			if (depth < 0)
				return true;
		}
		return false;
	}

	/**
	 * Indicates whether a path that starts with a drive or two separators names an existing file.
	 *
	 * @param path the path, as a command of Windows writes it
	 * @return {@code true} if it does
	 */
	private static boolean isExistingFile(String path)
	{
		try
		{
			return Files.isRegularFile(Path.of(findDrivePath(path).orElse(path)));
		}
		catch (InvalidPathException _)
		{
			return false;
		}
	}

	/**
	 * Creates the refusal of a name whose file CAT cannot tell.
	 *
	 * @param name the name
	 * @return the refusal
	 */
	private static SessionRefusedException refuseUncheckable(String name)
	{
		return new SessionRefusedException("CAT does not start the session: a credential command names " + name +
			", which CAT cannot read as the path of one file, so it cannot check it. Name the file by a path such as " +
			"C:/Keys/key, then start the session again.");
	}
}
