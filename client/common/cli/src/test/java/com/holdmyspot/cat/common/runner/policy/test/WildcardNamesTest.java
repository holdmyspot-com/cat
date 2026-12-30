package com.holdmyspot.cat.common.runner.policy.test;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.WildcardNames;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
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
			// cmd matches a name without an extension against a part that ends in a period, or in a period and wildcards
			{"keys/key.*"},
			{"keys/*.*"},
			{"keys\\*."},
			{"keys\\k*."},
			{"keys\\key.???"},
			// Only the first two characters ahead of the first wildcard count, because a short name keeps no more of its
			// file's name
			{"keys/*.none"},
			{"keys/kex*"},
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
	 * Verifies that on Windows, a pattern of an extension that only a file's short name has, such as {@code API~1.KEY} of
	 * {@code api.key2}, is refused.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesPatternThatShortNameMayMatch() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("cat-command-")).toRealPath();
			Path key = Files.writeString(Files.createDirectory(folder.resolve("keys")).resolve("api.key2"), "key");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> check(folder, "keys\\*.key", Set.of()));

			requireThat(refusal.getMessage(), "refusal").contains(key.toString());
		}
	}

	/**
	 * Returns patterns that match a file only as its short name spells it, each with the file.
	 *
	 * @return each pattern and the path of its file
	 */
	@DataProvider
	public static Object[][] patternsMatchingShortSpelling()
	{
		return new Object[][]
		{
			// A short name drops the periods and blanks of its file's name
			{"keys\\ke*", "keys/.key"},
			{"cr*", ".credentials.json"},
			{"keys/my*", "keys/ m y.key"},
			// A short name holds _ for each of these characters
			{"keys/a_*", "keys/a+b"},
			{"keys/a_*", "keys/a,b"},
			{"keys/a_*", "keys/a;b"},
			{"keys/a_*", "keys/a=b"},
			{"keys/a_*", "keys/a[b"},
			{"keys/a_*", "keys/a]b"},
			// A short name may hold _ for a character outside ASCII, one for each of the character's UTF-16 units
			{"keys/a_*", "keys/a\u00e9"},
			{"keys/__*", "keys/\ud83d\ude00"},
			// After the one character ahead of a file's extension, a short name holds ~ or a hex digit
			{"keys\\k~*", "keys/k.key2"},
			{"keys/k~*", "keys/.k .key2"},
			{"keys/_~*", "keys/\u00e9.key2"}
		};
	}

	/**
	 * Verifies that on Windows, a pattern that may match the short name of a file, although not the file's own name, is
	 * refused.
	 *
	 * @param pattern the pattern
	 * @param file    the file's path below the command's folder
	 * @throws IOException if the fixture cannot be written
	 */
	@Test(dataProvider = "patternsMatchingShortSpelling")
	public void refusesPatternMatchingShortSpelling(String pattern, String file) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("cat-command-")).toRealPath();
			Path key = folder.resolve(file);
			Files.createDirectories(key.getParent());
			Files.writeString(key, "key");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> check(folder, pattern, Set.of()));

			requireThat(refusal.getMessage(), "refusal").contains(key.toString());
		}
	}

	/**
	 * Verifies that on Windows, patterns whose folders hold more than 10,000 entries in all are refused, not read as
	 * matching nothing, while those that hold 10,000 pass.
	 *
	 * @throws IOException if the fixture cannot be written, or the patterns that hold 10,000 entries are refused
	 */
	@Test
	public void boundsListedEntries() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = createFiles(cleanup, 100);
			List<String> names = new ArrayList<>();
			for (int i = 0; i < 100; ++i)
				names.add("big/x" + i + "*");
			checkAll(folder, names);
			names.add("big/y*");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () -> checkAll(folder, names));

			requireThat(refusal.getMessage(), "refusal").contains("big/y*").contains("10,000");
		}
	}

	/**
	 * Verifies that on Windows, a pattern that a command repeats counts the entries of its folder once.
	 *
	 * @throws IOException if the patterns are refused
	 */
	@Test
	public void listsFolderOncePerPattern() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = createFiles(cleanup, 100);

			checkAll(folder, Collections.nCopies(101, "big/x*"));
		}
	}

	/**
	 * Verifies that on Windows, a pattern with a {@code ..} is searched from each path that leads to a folder, because
	 * Windows removes the {@code ..} from the text of a path before it follows a link.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void searchesParentOfEachPathToFolder() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory("cat-command-")).toRealPath();
			Path real = Files.createDirectories(folder.resolve("one/real"));
			Path two = Files.createDirectory(folder.resolve("two"));
			Files.createSymbolicLink(two.resolve("link"), real);
			Path secret = Files.writeString(two.resolve("secret"), "key");

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> checkAll(folder, List.of("one/re*/../se*", "two/li*/../se*")));

			requireThat(refusal.getMessage(), "refusal").contains("two/li*/../se*").contains(secret.toString());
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
			// No name starts with the two characters ahead of the first wildcard
			{".items[0]"},
			{"keys/x*"},
			// A name with more than one character ahead of its extension is compared with both characters
			{"keys/kx*"},
			{"keys/xey.???"},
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
	 * Creates a folder whose subfolder {@code big} holds files named {@code k0}, {@code k1} and so on.
	 *
	 * @param cleanup removes the temporary directory
	 * @param count   the number of files
	 * @return the folder's real path
	 * @throws IOException if a folder or a file cannot be created
	 */
	private static Path createFiles(TemporaryDirectories cleanup, int count) throws IOException
	{
		Path folder = cleanup.add(Files.createTempDirectory("cat-command-")).toRealPath();
		Path big = Files.createDirectory(folder.resolve("big"));
		for (int i = 0; i < count; ++i)
			Files.createFile(big.resolve("k" + i));
		return folder;
	}

	/**
	 * Checks the names of a command that runs in a folder on Windows.
	 *
	 * @param folder the command's folder
	 * @param names  the names
	 * @throws IOException if a name is refused
	 */
	private static void checkAll(Path folder, List<String> names) throws IOException
	{
		WildcardNames.requireNoMatchingFile(names, Set.of(), List.of(folder), _ -> Optional.empty(),
			Platform.WINDOWS_X64);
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
