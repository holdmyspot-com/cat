package com.holdmyspot.cat.common.runner.policy;

import com.holdmyspot.cat.common.Platform;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the paths that the words of a command name, as its shell and its platform read them.
 */
public final class CommandPaths
{
	private static final Pattern UNC_PATH = Pattern.compile("[\\\\/]{2,}[^\\\\/]+[\\\\/]+[^\\\\/]");
	private static final Pattern DRIVE_LETTER = Pattern.compile("[A-Za-z]:");
	private static final Pattern DRIVE_OR_SEPARATORS = Pattern.compile("[A-Za-z]:|[\\\\/]{2}");
	private static final Pattern DEVICE_PATH = Pattern.compile("[\\\\/]{2,}[.?][\\\\/]+[^\\\\/]");
	/**
	 * The characters that Windows allows in no file's name and that no pattern of file names holds.
	 */
	private static final Pattern NEVER_IN_NAMES = Pattern.compile("[<>|\"\\p{Cntrl}]");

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
	 *   {@code keys/key} do not
	 */
	public static Optional<String> findDrivePath(String shellPath)
	{
		boolean namesDrive = shellPath.length() > 2 && shellPath.startsWith("/") &&
			Character.isLetter(shellPath.charAt(1)) && shellPath.charAt(2) == '/';
		if (!namesDrive)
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
	 * Refuses on Windows a name by which Windows may open a file while Java reads it as no path. Such a name starts with
	 * a drive letter and a colon, or with two separators, and names one of these:
	 * <ul>
	 * <li>a device, as {@code \\.\C:\keys\key} does</li>
	 * <li>a file's content stream or a folder's index, as {@code C:\keys\key::$DATA} does</li>
	 * <li>a pattern of file names, as {@code C:/keys/*} does: its last part holds {@code *} or {@code ?} and no blank,
	 * and it holds no colon after the drive's. Code of a shell, such as {@code C:/x.exe -v *}, is not such a name.</li>
	 * </ul>
	 *
	 * @param name     a word or a part of a word of a command
	 * @param platform the platform that reads the name
	 * @throws SessionRefusedException if the name is one of these on Windows
	 */
	public static void requireOpenableName(String name, Platform platform) throws SessionRefusedException
	{
		if (!platform.isWindows())
			return;
		Matcher start = DRIVE_OR_SEPARATORS.matcher(name);
		if (!start.lookingAt() || NEVER_IN_NAMES.matcher(name).find())
			return;

		boolean namesDevice = DEVICE_PATH.matcher(name).lookingAt();
		boolean namesStream = name.contains("::$") || name.toUpperCase(Locale.ROOT).contains(":$INDEX_ALLOCATION");
		String path = name.substring(start.end());
		String lastPart = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
		boolean holdsWildcard = lastPart.contains("*") || lastPart.contains("?");
		// A blank or a colon marks the code of a shell or the pattern of an editing program
		boolean namesPattern = holdsWildcard && !lastPart.contains(" ") && !path.contains(":");
		if (namesDevice || namesStream || namesPattern)
		{
			throw new SessionRefusedException("CAT does not start the session: a credential command names " + name +
				", which CAT cannot read as the path of one file, so it cannot check it. Name the file by a path such as " +
				"C:/Keys/key, then start the session again.");
		}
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
			"Name the file by a full path, such as " + drive + ":/Keys/key, then start the session again. If the argument " +
			"is a parameter and its value, such as -Method:Get, you can write them as two words (-Method Get).");
	}
}
