package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.regex.Pattern;

/**
 * The spellings of a file name that HFS+ takes as the same name, because it leaves some code points out when it
 * compares names.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class FileNameSpellings
{
	/**
	 * The code points that HFS+ leaves out when it compares two names, so that a name holding them opens the same entry
	 * as the name without them: U+200C to U+200F, U+202A to U+202E, U+206A to U+206F and U+FEFF. These are the code
	 * points that Git's {@code core.protectHFS} setting ignores.
	 */
	private static final Pattern IGNORED_BY_HFS =
		Pattern.compile("[\\u200C-\\u200F\\u202A-\\u202E\\u206A-\\u206F\\uFEFF]");

	/**
	 * Returns a name without the code points that HFS+ ignores (U+200C to U+200F, U+202A to U+202E, U+206A to U+206F
	 * and U+FEFF).
	 *
	 * @param name one name of a path, without separators
	 * @return the name without those code points
	 * @throws NullPointerException if {@code name} is null
	 */
	public static String withoutHfsIgnored(String name)
	{
		requireThat(name, "name").isNotNull();
		return IGNORED_BY_HFS.matcher(name).replaceAll("");
	}

	/**
	 * Prevents instantiation.
	 */
	private FileNameSpellings()
	{
	}
}
