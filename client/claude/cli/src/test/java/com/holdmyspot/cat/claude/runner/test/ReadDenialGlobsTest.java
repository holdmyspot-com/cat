package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.claude.runner.ReadDenialGlobs;
import java.nio.charset.Charset;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link ReadDenialGlobs}.
 */
public final class ReadDenialGlobsTest
{
	/**
	 * Returns the names of the paths that stay readable inside a denied folder, each case as the names of the paths on
	 * the way from the folder.
	 *
	 * @return the cases
	 */
	@DataProvider
	public static Object[][] readableNames()
	{
		return new Object[][]
		{
			{List.of("project")},
			{List.of("a")},
			{List.of("ab", "abc", "Abd")},
			{List.of(".cat")},
			{List.of("..cat")},
			{List.of("-x")},
			{List.of("_")},
			{List.of("[x]")},
			{List.of("a!b", "a^b", "a-b")},
			{List.of("x y", "\u00e9t\u00e9")},
			{List.of("claude", "codex", "claude-held_out")},
			{List.of("0123456789abcdef-0123456789abcdef-0123")},
			{List.of("a*b?", "c\\d", "e]f")},
			{List.of("\uffff", "\ud83d\ude00x")}
		};
	}

	/**
	 * Verifies that the patterns around some paths of a folder cover every name that a folder can hold, as an entry that
	 * is created after the patterns are written, except the names of those paths, and everything below the entries that
	 * they cover, and leave the paths and everything below them uncovered.
	 * Each case checks a range of characters at several positions to catch gaps in the pattern ranges, including when
	 * file names resemble an allowed name but differ at one position.
	 *
	 * @param names the names of the paths that stay readable, which lie directly inside the folder
	 */
	@Test(dataProvider = "readableNames")
	public void coversEveryOtherName(List<String> names)
	{
		// Requirement: R-I50
		Path folder = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize().resolve("denied");
		List<String> usable = new ArrayList<>();
		for (String name : names)
		{
			if (usable(name))
				usable.add(name);
		}
		List<Path> readable = new ArrayList<>();
		for (String name : usable)
			readable.add(folder.resolve(name));

		List<String> patterns = ReadDenialGlobs.around(folder, readable);

		// A platform whose file names cannot hold any of the names leaves no readable path, so nothing is denied
		if (usable.isEmpty())
		{
			requireThat(patterns, "patterns").isEmpty();
			return;
		}
		Set<String> candidates = new LinkedHashSet<>();
		for (char character = 1; character < 0x7f; ++character)
			candidates.add(String.valueOf(character));
		candidates.addAll(List.of("\u00e9", "\u00c9", "\u00df", "\uffff", "\ud83d\ude00", "later", ".hidden"));
		for (String name : usable)
		{
			candidates.add(name + "x");
			candidates.add("x" + name);
			candidates.add(name + name);
			candidates.add(name.substring(0, name.length() - 1));
			candidates.add(name.substring(1));
			candidates.add(name + "\uffff");
			for (char character = 1; character < 0x7f; ++character)
			{
				candidates.add(name + character);
				candidates.add(name.substring(0, name.length() - 1) + character);
			}
		}
		Predicate<Path> covered = ReadRules.coveredPaths(patterns);
		for (String candidate : candidates)
		{
			if (!usable(candidate) || candidate.isEmpty())
				continue;
			boolean readableName = false;
			for (String name : usable)
				readableName |= name.equalsIgnoreCase(candidate);
			// A backslash is denied by a range that also holds a bracket and a caret, which a readable name may need
			if (candidate.endsWith("\\") && usable.stream().anyMatch(name -> name.matches(".*[\\[\\]^].*")))
				continue;
			Path path = folder.resolve(candidate);
			boolean denied = covered.test(path);
			requireThat(denied, "denied").withContext(candidate, "path").isEqualTo(!readableName);
			Path below = path.resolve("child").resolve("file.txt");
			requireThat(covered.test(below), "denied").
				withContext(below, "path").isEqualTo(!readableName);
		}
	}

	/**
	 * Verifies that no pattern holds an escaped backslash, which Claude Code reads as a wildcard that matches every
	 * name that begins as the pattern does, so that it would deny a readable path below a name that holds a letter next
	 * to the backslash's neighbors in the alphabet, such as a {@code z}, and that a name that continues with a
	 * backslash, a bracket or a caret is still denied.
	 */
	@Test
	public void writesNoEscapedBackslash()
	{
		// Requirement: R-I50
		Path folder = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize().resolve("denied");
		Path readable = folder.resolve("mx224bfz-vapgg79vh/project");

		List<String> patterns = ReadDenialGlobs.around(folder, List.of(readable));

		Predicate<Path> covered = ReadRules.coveredPaths(patterns);
		for (String pattern : patterns)
			requireThat(pattern, "pattern").doesNotContain("\\\\");
		requireThat(covered.test(readable.resolve("ok.txt")), "denied").isFalse();
		requireThat(covered.test(folder.resolve("mx224bfz-vapgg79vh/later")), "denied").isTrue();
		for (String name : List.of("mx224bf\\x", "mx224bf[x", "mx224bf]x", "mx224bf^x", "mx224bfax", "mx224bf_x"))
		{
			Path path = folder.resolve(name);
			if (usable(name))
				requireThat(covered.test(path), "denied").withContext(path, "path").isTrue();
		}
	}

	/**
	 * Verifies that the patterns around paths that lie in folders of different names cover what appears beside each
	 * folder on the way, and what is beside the paths, but not the folders on the way or the paths.
	 */
	@Test
	public void coversEntriesBesideEachFolderOnTheWay()
	{
		// Requirement: R-I50
		Path folder = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize().resolve("denied");
		Path project = folder.resolve(".cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/project");
		Path evidence = folder.resolve(".cat/sessions/aaaa/artifacts");
		Path home = folder.resolve(".cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/home");

		List<String> patterns = ReadDenialGlobs.around(folder, List.of(project, evidence, home));

		Predicate<Path> covered = ReadRules.coveredPaths(patterns);
		for (Path readable : List.of(folder.resolve(".cat"), folder.resolve(".cat/sessions"),
			folder.resolve(".cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85"), project, project.resolve("src/A.java"),
			evidence, evidence.resolve("report.txt"), home, home.resolve(".claude/settings.json"),
			folder.resolve(".cat/sessions/aaaa")))
			requireThat(covered.test(readable), "denied").withContext(readable, "path").isFalse();
		for (Path denied : List.of(folder.resolve("docs"), folder.resolve(".cat2"), folder.resolve(".ca"),
			folder.resolve(".cat/session"), folder.resolve(".cat/sessions2"), folder.resolve(".cat/other/x"),
			folder.resolve(".cat/sessions/aaab"), folder.resolve(".cat/sessions/aaa"),
			folder.resolve(".cat/sessions/aaaa/control"), folder.resolve(".cat/sessions/aaaa/artifacts2"),
			folder.resolve(".cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec86"),
			folder.resolve(".cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/control"),
			folder.resolve(".cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/projects"),
			folder.resolve(".cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/hom"),
			folder.resolve(".cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/.lock")))
			requireThat(covered.test(denied), "denied").withContext(denied, "path").isTrue();
		requireThat(patterns.size(), "patterns.size()").isLessThan(500);
	}

	/**
	 * Indicates whether a name can name a file on this platform, in the encoding that the platform gives file names.
	 *
	 * @param name a name
	 * @return {@code true} if the name is not {@code .} or {@code ..}, which no entry is called and which a path
	 *   resolves away, holds no character that a name cannot hold here, and on Windows does not end with a space, which
	 *   a Windows path rejects
	 */
	private static boolean usable(String name)
	{
		if (name.equals(".") || name.equals(".."))
			return false;
		boolean windows = FileSystems.getDefault().getSeparator().equals("\\");
		String forbidden = "/";
		if (windows)
			forbidden = "/\\:*?\"<>|";
		if (windows && name.endsWith(" "))
			return false;
		for (char character : name.toCharArray())
		{
			if (forbidden.indexOf(character) >= 0 || windows && character < ' ')
				return false;
		}
		Charset encoding = Charset.forName(System.getProperty("sun.jnu.encoding", "UTF-8"));
		return !name.isEmpty() && encoding.newEncoder().canEncode(name);
	}
}
