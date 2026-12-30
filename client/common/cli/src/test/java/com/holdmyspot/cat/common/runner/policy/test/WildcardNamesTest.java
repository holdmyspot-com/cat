package com.holdmyspot.cat.common.runner.policy.test;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WildcardNames;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Tests that {@link WildcardNames} refuses a pattern of file names whose files CAT cannot check. A test runs the
 * command in a folder that holds the file {@code keys/key}, which is also the home folder that {@code ~/} names.
 */
public final class WildcardNamesTest
{
	/**
	 * Creates the test.
	 */
	public WildcardNamesTest()
	{
	}

	/**
	 * Returns patterns that match the file {@code keys/key}.
	 *
	 * @return each pattern
	 */
	@DataProvider
	public static Object[][] patternsMatchingFile()
	{
		return new Object[][]
		{
			{"keys\\*"},
			{"keys/ke?"},
			{"keys/[k]ey"},
			{"k*/key"},
			// Windows takes no account of a letter's case
			{"keys/K*"},
			// As cmd does, the .* at the end of a part also matches a name without an extension
			{"keys/key.*"},
			{"keys/*.*"},
			{"~/keys/*"}
		};
	}

	/**
	 * Verifies that on Windows, a pattern that matches a file is refused.
	 *
	 * @param pattern the pattern
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "patternsMatchingFile")
	public void refusesPatternMatchingFile(String pattern) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = createKey(cleanup);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> check(folder, pattern, Set.of()));

			requireThat(refusal.getMessage(), "refusal").contains(pattern).contains(folder.resolve("keys/key").toString()).
				contains("C:/Keys/key");
		}
	}

	/**
	 * Returns patterns that start with a drive or with two separators, which match no file of the test.
	 *
	 * @return each pattern
	 */
	@DataProvider
	public static Object[][] patternsOnDrive()
	{
		return new Object[][]
		{
			{"C:/keys/*"},
			{"C:\\keys\\ke?"},
			{"C:\\My Keys\\*.key"},
			{"C:/My Keys/[ab].key"},
			{"C:/keys/*/key"},
			{"C:*.key"},
			{"/c/keys/*"},
			{"\\\\server\\share\\*"},
			// A whole argument of a program that is not a shell, although it holds a blank
			{"C:/tools/print-key.exe -v *"}
		};
	}

	/**
	 * Verifies that on Windows, a pattern that starts with a drive or two separators is refused even while it matches no
	 * file.
	 *
	 * @param pattern the pattern
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "patternsOnDrive")
	public void refusesPatternOnDrive(String pattern) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = createKey(cleanup);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> check(folder, pattern, Set.of()));

			requireThat(refusal.getMessage(), "refusal").contains(pattern).contains("C:/Keys/key");
		}
	}

	/**
	 * Verifies that the refusal of a pattern tells a user whose argument is a parameter and its value, such as
	 * {@code -Filter:*.txt}, which CAT reads as {@code r:*.txt}, to write them as two words.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void tellsHowToPassParameterAndValue() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = createKey(cleanup);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> check(folder, "r:*.txt", Set.of()));

			requireThat(refusal.getMessage(), "refusal").contains("you can write them as two words");
		}
	}

	/**
	 * Returns words that match no file of the test and start with no drive.
	 *
	 * @return each word
	 */
	@DataProvider
	public static Object[][] wordsMatchingNoFile()
	{
		return new Object[][]
		{
			{".items[0]"},
			{"keys/*.none"},
			{"missing/*"},
			// A bracket that nothing closes, and expansions of a shell, are no pattern
			{"["},
			{"$?"},
			{"${keys[0]}"},
			// No file's name holds the colon that these hold, so they match none
			{"s:.*::"},
			{"https://example.com/token?scope=a"},
			// Code of a shell, which holds characters that no file's name does
			{"a* | b"}
		};
	}

	/**
	 * Verifies that on Windows, a word that matches no file and starts with no drive is accepted.
	 *
	 * @param word the word
	 * @throws IOException if the word is refused
	 */
	@Test(dataProvider = "wordsMatchingNoFile")
	public void acceptsWordMatchingNoFile(String word) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = createKey(cleanup);

			check(folder, word, Set.of());
		}
	}

	/**
	 * Verifies that on Windows, the text that a shell receives as code is not read as one pattern.
	 *
	 * @throws IOException if the text is refused
	 */
	@Test
	public void acceptsCodeOfShell() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = createKey(cleanup);
			String code = "C:/tools/print-key.exe -v *";

			check(folder, code, Set.of(code));
		}
	}

	/**
	 * Verifies that outside Windows, where the check does not apply, a pattern that matches a file passes.
	 *
	 * @throws IOException if the pattern is refused
	 */
	@Test
	public void acceptsPatternsOutsideWindows() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = createKey(cleanup);

			WildcardNames.requireNoMatchingFile(List.of("keys/*", "C:/keys/*"), Set.of(), List.of(folder),
				_ -> Optional.empty(), Platform.LINUX_X64);
		}
	}

	/**
	 * Creates a folder that holds the file {@code keys/key}.
	 *
	 * @param cleanup removes the temporary directory
	 * @return the folder's real path
	 * @throws IOException if the folder or the file cannot be created
	 */
	private static Path createKey(TemporaryDirectories cleanup) throws IOException
	{
		Path folder = cleanup.add(Files.createTempDirectory("cat-command-")).toRealPath();
		Path keys = Files.createDirectory(folder.resolve("keys"));
		Files.writeString(keys.resolve("key"), "key");
		return folder;
	}

	/**
	 * Checks one name of a command that runs in a folder on Windows.
	 *
	 * @param folder     the command's folder, which is also the home folder
	 * @param name       the name
	 * @param shellCodes the texts that shells of the command receive as code
	 * @throws IOException if the name is refused
	 */
	private static void check(Path folder, String name, Set<String> shellCodes) throws IOException
	{
		WildcardNames.requireNoMatchingFile(List.of(name), shellCodes, List.of(folder), word ->
		{
			if (word.startsWith("~/"))
				return Optional.of(folder.resolve(word.substring(2)));
			return Optional.empty();
		}, Platform.WINDOWS_X64);
	}
}
