package com.holdmyspot.cat.common.git;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.regex.Pattern;

/**
 * The names that a file system can open as {@code .git}, the name that Git reserves for its own directory.
 */
public final class GitDirectoryName
{
	/**
	 * The code points that HFS+ leaves out when it compares two names, so that a name holding them opens the same entry
	 * as the name without them: U+200C to U+200F, U+202A to U+202E, U+206A to U+206F and U+FEFF. These are the code
	 * points that Git's {@code core.protectHFS} setting ignores.
	 */
	private static final Pattern IGNORED_BY_HFS =
		Pattern.compile("[\\u200C-\\u200F\\u202A-\\u202E\\u206A-\\u206F\\uFEFF]");
	/**
	 * A name that opens Git's directory once HFS+'s ignored code points are removed: {@code .git}, or {@code git~1},
	 * the short name that NTFS gives {@code .git}, in any letter case, followed by any number of the dots and spaces that
	 * Windows drops from the end of a name.
	 */
	private static final Pattern GIT_DIRECTORY = Pattern.compile("(?:\\.git|git~1)[. ]*",
		Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

	/**
	 * Indicates whether a file system can open Git's directory by a name: whether the name is {@code .git} or
	 * {@code git~1} in any letter case, also with trailing dots or spaces, or with characters that HFS+ ignores
	 * (U+200C to U+200F, U+202A to U+202E, U+206A to U+206F and U+FEFF).
	 *
	 * @param name one name of a path, without separators
	 * @return {@code true} if the name is one of those spellings
	 * @throws NullPointerException if {@code name} is null
	 */
	public static boolean matches(String name)
	{
		requireThat(name, "name").isNotNull();
		String compared = IGNORED_BY_HFS.matcher(name).replaceAll("");
		return GIT_DIRECTORY.matcher(compared).matches();
	}

	/**
	 * Prevents instantiation.
	 */
	private GitDirectoryName()
	{
	}
}
