package com.holdmyspot.cat.common.git.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.git.GitDirectoryName;

import org.testng.annotations.Test;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Tests which file names a file system can read as {@code .git}.
 */
public final class GitDirectoryNameTest
{
	/**
	 * The code points that HFS+ leaves out when it compares names.
	 */
	private static final String IGNORED_BY_HFS = "\u200C\u200D\u200E\u200F\u202A\u202B\u202C\u202D\u202E\u206A\u206B" +
		"\u206C\u206D\u206E\u206F\uFEFF";

	/**
	 * Creates the test.
	 */
	public GitDirectoryNameTest()
	{
	}

	/**
	 * Verifies that a name matches when it holds any code point that HFS+ leaves out, before, inside or after
	 * {@code .git}.
	 */
	@Test
	public void matchesNamesWithCodePointsThatHfsIgnores()
	{
		List<String> names = IGNORED_BY_HFS.chars().mapToObj(Character::toString).
			flatMap(ignored -> Stream.of(ignored + ".git", ".g" + ignored + "it", ".GIT" + ignored)).
			toList();
		requireThat(names.stream().filter(name -> !GitDirectoryName.matches(name)).map(GitDirectoryNameTest::escape).
			toList(), "unmatched").isEmpty();
	}

	/**
	 * Verifies that {@code .git} and its short name match in any letter case, also with the trailing dots and spaces
	 * that Windows drops.
	 */
	@Test
	public void matchesNamesThatWindowsOpensAsGit()
	{
		// Windows ignores letter case
		List<String> otherCase = List.of(".git", ".GIT", ".gIt");
		// Windows drops trailing dots and spaces from a name
		List<String> trailing = List.of(".git.", ".git ", ".git . .", ".GIT..");
		// NTFS gives ".git" the short name "git~1"
		List<String> shortName = List.of("git~1", "GIT~1", "Git~1.", "git~1 ");

		requireThat(Stream.of(otherCase, trailing, shortName).flatMap(List::stream).
			filter(name -> !GitDirectoryName.matches(name)).toList(), "unmatched").isEmpty();
	}

	/**
	 * Verifies that other names do not match.
	 */
	@Test
	public void rejectsOtherNames()
	{
		// Names that contain ".git" or its short name, but are longer
		List<String> longer = List.of(".github", ".gitignore", ".git.bak", "tool.git", "agit~1", "git~10", ".git~1");
		// Names that are not the reserved name or its short name
		List<String> different = List.of("git", ".gi", "git~2", " .git", ".g it", "", ".", "..");
		// The code points next to the ranges that HFS+ leaves out
		List<String> keptByHfs = List.of(".g\u200Bit", ".g\u2010it", ".g\u2029it", ".g\u202Fit", ".g\u2069it",
			".g\u2070it");

		requireThat(Stream.of(longer, different, keptByHfs).flatMap(List::stream).filter(GitDirectoryName::matches).
			map(GitDirectoryNameTest::escape).toList(), "matched").isEmpty();
	}

	/**
	 * Returns a name with each character outside printable ASCII written as its code, so that a failure shows it.
	 *
	 * @param name the name
	 * @return the readable name
	 */
	private static String escape(String name)
	{
		StringBuilder readable = new StringBuilder(name.length());
		for (char character : name.toCharArray())
		{
			boolean isPrintableAscii = character >= ' ' && character <= '~';
			if (isPrintableAscii)
				readable.append(character);
			else
				readable.append(String.format(Locale.ROOT, "U+%04X", (int) character));
		}
		return readable.toString();
	}
}
