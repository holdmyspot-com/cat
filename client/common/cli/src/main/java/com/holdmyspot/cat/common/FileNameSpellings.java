package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The different spellings of a file name that some file system takes as the same name.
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
	 * Returns a form of a name that is the same for two names that some file system takes as one: names that differ
	 * only in letter case, in whether a letter is composed or decomposed, in trailing dots and spaces, which Windows
	 * drops, or in code points that HFS+ ignores. The result is only for comparing names, not for opening a file.
	 *
	 * @param name one name of a path, without separators
	 * @return the form to compare
	 * @throws NullPointerException if {@code name} is null
	 */
	public static String sharedSpelling(String name)
	{
		String compared = withoutHfsIgnored(name);
		int end = compared.length();
		while (end > 0 && (compared.charAt(end - 1) == '.' || compared.charAt(end - 1) == ' '))
			--end;
		String decomposed = Normalizer.normalize(compared.substring(0, end), Normalizer.Form.NFD);
		// Lower case first, so that the capital sharp s folds to "ss" as the small one does
		String folded = decomposed.toLowerCase(Locale.ROOT).toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT);
		return Normalizer.normalize(folded, Normalizer.Form.NFD);
	}

	/**
	 * Prevents instantiation.
	 */
	private FileNameSpellings()
	{
	}
}
