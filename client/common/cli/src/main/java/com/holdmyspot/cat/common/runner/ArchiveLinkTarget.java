package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import java.nio.file.Path;

/**
 * The text of a symbolic link's target in a request archive.
 * <p>
 * The archive spells every separator as a slash, on every platform, and the sender and the receiver of an archive run
 * on the same host. A link's target is therefore one of two things on that host: a relative path, which stays inside
 * the project or the workspace, or the host's own absolute path to the real target, which is a path that begins with
 * {@code /} on a POSIX host and one that begins with a drive letter, a colon and a slash, or with two slashes and a
 * server name, on Windows. A text that is absolute or has a drive on another platform, or that holds a backslash,
 * is not a target that the sender wrote.
 * <p>
 * <b>Thread Safety:</b> This class is stateless and thread-safe.
 */
public final class ArchiveLinkTarget
{
	/**
	 * What a host reads a target's text as.
	 */
	public enum Kind
	{
		/**
		 * A relative path.
		 */
		RELATIVE,
		/**
		 * The host's absolute path.
		 */
		ABSOLUTE,
		/**
		 * Text that the sender does not write: it is empty, holds a backslash, or names a drive, a root or a server that
		 * the host does not have.
		 */
		REFUSED
	}

	/**
	 * Returns the text that an archive holds for a link's target.
	 *
	 * @param target the target, which is relative or absolute on this host
	 * @return the target with a slash for every separator
	 * @throws NullPointerException if {@code target} is null
	 */
	public static String text(Path target)
	{
		requireThat(target, "target").isNotNull();
		return target.toString().replace(target.getFileSystem().getSeparator(), "/");
	}

	/**
	 * Decides what a host reads the text of a link's target as.
	 *
	 * @param text the text that the archive holds
	 * @param host the platform that reads the archive
	 * @return the kind of target that {@code text} names on {@code host}
	 * @throws NullPointerException if any argument is null
	 */
	public static Kind classify(String text, Platform host)
	{
		requireThat(text, "text").isNotNull();
		requireThat(host, "host").isNotNull();
		if (text.isBlank() || text.indexOf('\\') != -1)
			return Kind.REFUSED;
		if (host.isWindows())
		{
			if (isDriveRoot(text) || isUncRoot(text))
				return Kind.ABSOLUTE;
			// A root without a drive, such as "/home", or a drive without a root, such as "C:notes", names a place that
			// depends on the process's current drive or directory
			if (text.startsWith("/") || text.indexOf(':') != -1)
				return Kind.REFUSED;
			return Kind.RELATIVE;
		}
		if (text.startsWith("/"))
			return Kind.ABSOLUTE;
		// A drive letter, whose target would be relative to the project here
		if (text.indexOf(':') != -1)
			return Kind.REFUSED;
		return Kind.RELATIVE;
	}

	/**
	 * Indicates whether a text begins with a drive letter, a colon and a slash.
	 *
	 * @param text the text
	 * @return {@code true} if it does
	 */
	private static boolean isDriveRoot(String text)
	{
		if (text.length() < 3)
			return false;
		char drive = text.charAt(0);
		boolean letter = drive >= 'A' && drive <= 'Z' || drive >= 'a' && drive <= 'z';
		return letter && text.charAt(1) == ':' && text.charAt(2) == '/';
	}

	/**
	 * Indicates whether a text begins with two slashes and a server name.
	 *
	 * @param text the text
	 * @return {@code true} if it does
	 */
	private static boolean isUncRoot(String text)
	{
		return text.length() > 2 && text.startsWith("//") && text.charAt(2) != '/';
	}

	/**
	 * Prevents instantiation.
	 */
	private ArchiveLinkTarget()
	{
	}
}
