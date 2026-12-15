package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Answers whether a text can hold a word, cheaply, so that a scan of a source tree applies its expensive pattern only
 * to the files that can hold a hit.
 */
public final class TextSearch
{
	/**
	 * Prevents instantiation.
	 */
	private TextSearch()
	{
	}

	/**
	 * Indicates whether a text holds a word, ignoring case. The answer is {@code true} whenever a case-insensitive
	 * pattern for the word matches, so a text for which it is {@code false} holds no hit of such a pattern.
	 *
	 * @param text the text
	 * @param word the word, which is not empty
	 * @return {@code true} if the text holds the word
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code word} is empty
	 */
	public static boolean containsIgnoreCase(String text, String word)
	{
		requireThat(text, "text").isNotNull();
		requireThat(word, "word").isNotEmpty();
		char lower = Character.toLowerCase(word.charAt(0));
		char upper = Character.toUpperCase(word.charAt(0));
		int last = text.length() - word.length();
		for (int i = 0; i <= last; ++i)
		{
			// The comparison of the first character is cheap, and the comparison of a whole word is not
			char c = text.charAt(i);
			if ((c == lower || c == upper) && text.regionMatches(true, i, word, 0, word.length()))
				return true;
		}
		return false;
	}
}
