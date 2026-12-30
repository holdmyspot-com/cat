package com.holdmyspot.cat.common.runner.policy;

import java.util.Optional;

/**
 * Reads a path as the POSIX shell of Git for Windows writes it, such as {@code /c/tools}.
 */
public final class ShellPaths
{
	/**
	 * Prevents instances.
	 */
	private ShellPaths()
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
}
