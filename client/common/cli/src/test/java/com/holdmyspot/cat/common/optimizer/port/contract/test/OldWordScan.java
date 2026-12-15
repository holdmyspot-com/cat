package com.holdmyspot.cat.common.optimizer.port.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.test.TextSearch;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds the identifiers and file names of a module that still hold the word that the assertion evaluator replaced.
 * <p>
 * Comments and the contents of string literals, character literals and text blocks are not identifiers, so the
 * names that readers still accept from files written by earlier versions do not count.
 */
public final class OldWordScan
{
	private static final String OLD_WORD = "judg";
	private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9_$]*" + OLD_WORD + "[A-Za-z0-9_$]*",
		Pattern.CASE_INSENSITIVE);

	/**
	 * Prevents instantiation.
	 */
	private OldWordScan()
	{
	}

	/**
	 * Lists every file name and Java identifier under the working directory's {@code src/main} and {@code src/test} that
	 * holds the old word.
	 *
	 * @return one entry for each finding, naming the file and the identifier or the file name; empty if there is none
	 * @throws UncheckedIOException if a file cannot be read
	 */
	public static List<String> findings()
	{
		return scan(List.of(Path.of("src/main"), Path.of("src/test")), null);
	}

	/**
	 * Lists every file name and Java identifier under a module's {@code src/main} and {@code src/test} that holds the
	 * old word.
	 *
	 * @param module the module directory
	 * @return one entry for each finding, naming the file and the identifier or the file name; empty if there is none
	 * @throws NullPointerException if {@code module} is null
	 * @throws UncheckedIOException if a file cannot be read
	 */
	public static List<String> findings(Path module)
	{
		requireThat(module, "module").isNotNull();
		return scan(List.of(module.resolve("src/main"), module.resolve("src/test")), module);
	}

	/**
	 * Scans source trees.
	 *
	 * @param roots the source trees
	 * @param module the directory that the findings name their files relative to, or {@code null} to name the files as
	 *               found
	 * @return one entry for each finding
	 * @throws UncheckedIOException if a file cannot be read
	 */
	private static List<String> scan(List<Path> roots, Path module)
	{
		List<String> findings = new ArrayList<>();
		for (Path root : roots)
		{
			if (!Files.isDirectory(root))
				continue;
			try (Stream<Path> files = Files.walk(root))
			{
				for (Path file : files.sorted().toList())
				{
					Path relative = file;
					if (module != null)
						relative = module.relativize(file);
					if (relative.getFileName().toString().toLowerCase(Locale.ROOT).contains(OLD_WORD))
						findings.add(relative.toString().replace('\\', '/') + ": file name");
					if (Files.isRegularFile(file) && file.toString().endsWith(".java"))
						addIdentifiers(relative, Files.readString(file, UTF_8), findings);
				}
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		}
		return findings;
	}

	/**
	 * Adds the identifiers of a Java file that hold the old word.
	 *
	 * @param file the file's path, for the findings
	 * @param source the file's content
	 * @param findings the list that receives the findings
	 */
	private static void addIdentifiers(Path file, String source, List<String> findings)
	{
		if (!TextSearch.containsIgnoreCase(source, OLD_WORD))
			return;
		Matcher matcher = IDENTIFIER.matcher(code(source));
		while (matcher.find())
			findings.add(file.toString().replace('\\', '/') + ": " + matcher.group());
	}

	/**
	 * Returns Java source with its comments and the contents of its literals blanked out.
	 *
	 * @param source the source
	 * @return the code, with each blanked character replaced by a space and each line break kept
	 */
	private static String code(String source)
	{
		StringBuilder code = new StringBuilder(source.length());
		int length = source.length();
		int i = 0;
		while (i < length)
		{
			char c = source.charAt(i);
			if (source.startsWith("//", i))
			{
				while (i < length && source.charAt(i) != '\n')
				{
					code.append(' ');
					++i;
				}
			}
			else if (source.startsWith("/*", i))
			{
				int end = source.indexOf("*/", i + 2);
				if (end == -1)
					end = length;
				else
					end += 2;
				i = blank(source, i, end, code);
			}
			else if (source.startsWith("\"\"\"", i))
			{
				int end = source.indexOf("\"\"\"", i + 3);
				while (end != -1 && source.charAt(end - 1) == '\\')
					end = source.indexOf("\"\"\"", end + 1);
				if (end == -1)
					end = length;
				else
					end += 3;
				i = blank(source, i, end, code);
			}
			else if (c == '"' || c == '\'')
			{
				code.append(' ');
				++i;
				while (i < length && source.charAt(i) != c)
				{
					if (source.charAt(i) == '\\')
					{
						code.append(' ');
						++i;
					}
					code.append(' ');
					++i;
				}
				code.append(' ');
				++i;
			}
			else
			{
				code.append(c);
				++i;
			}
		}
		return code.toString();
	}

	/**
	 * Appends a blank for each character of a range, keeping line breaks.
	 *
	 * @param source the source
	 * @param start the index of the first character of the range
	 * @param end the index after the last character of the range
	 * @param code the builder that receives the blanks
	 * @return {@code end}
	 */
	private static int blank(String source, int start, int end, StringBuilder code)
	{
		for (int i = start; i < end; ++i)
		{
			if (source.charAt(i) == '\n')
				code.append('\n');
			else
				code.append(' ');
		}
		return end;
	}
}
