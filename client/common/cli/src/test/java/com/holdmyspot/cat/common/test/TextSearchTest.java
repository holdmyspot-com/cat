package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import org.testng.annotations.Test;

/**
 * Tests {@link TextSearch}.
 */
public final class TextSearchTest
{
	/**
	 * Creates the test.
	 */
	public TextSearchTest()
	{
	}

	/**
	 * Verifies that a word is found at the start, in the middle and at the end of a text, in any case.
	 */
	@Test
	public void findsTheWordInAnyCase()
	{
		requireThat(TextSearch.containsIgnoreCase("judge", "judg"), "atStart").isTrue();
		requireThat(TextSearch.containsIgnoreCase("a Prejudged b", "judg"), "inMiddle").isTrue();
		requireThat(TextSearch.containsIgnoreCase("the JUDG", "judg"), "atEnd").isTrue();
		requireThat(TextSearch.containsIgnoreCase("judg", "judg"), "whole").isTrue();
	}

	/**
	 * Verifies that a text without the word, or shorter than it, does not hold it.
	 */
	@Test
	public void rejectsATextWithoutTheWord()
	{
		requireThat(TextSearch.containsIgnoreCase("judg".substring(0, 3), "judg"), "shorter").isFalse();
		requireThat(TextSearch.containsIgnoreCase("", "judg"), "empty").isFalse();
		requireThat(TextSearch.containsIgnoreCase("ju dg", "judg"), "split").isFalse();
	}
}
