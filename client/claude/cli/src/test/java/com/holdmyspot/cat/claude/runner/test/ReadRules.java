package com.holdmyspot.cat.claude.runner.test;

import com.holdmyspot.cat.claude.runner.ClaudeConnectionSettings;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Decides which paths a session's {@code Read} deny rules cover, as Claude Code does for the rules that CAT writes: a
 * rule that starts with {@code //} names an absolute path, each name of which is a case-insensitive pattern, and a rule
 * that names a folder or a file covers everything below it. The patterns that CAT writes use only a backslash before a
 * character that has a meaning in a pattern, {@code ?} for one character, {@code *} for any number of characters, and
 * {@code [} and {@code ]} around a list of characters and ranges.
 * <p>
 * Claude Code also denies a sandboxed command the place that each rule's path names, and a name {@code .} or {@code ..}
 * in that path names the folder before it or that folder's parent, as it does in any path.
 */
final class ReadRules
{
	/**
	 * Indicates whether any of the rules denies reading a path.
	 *
	 * @param rules the permission rules of a session's settings
	 * @param path  an absolute path
	 * @return {@code true} if a {@code Read} rule covers {@code path}
	 */
	static boolean denies(List<String> rules, Path path)
	{
		return deniedPaths(rules).test(path);
	}

	/**
	 * Builds a matcher for the paths denied by any {@code Read} rule in the settings.
	 *
	 * @param rules the permission rules of a session's settings
	 * @return a predicate that answers whether a {@code Read} rule covers an absolute path
	 */
	static Predicate<Path> deniedPaths(List<String> rules)
	{
		List<String> patterns = new ArrayList<>();
		for (String rule : rules)
		{
			if (rule.startsWith("Read(") && rule.endsWith(")"))
				patterns.add(rule.substring("Read(".length(), rule.length() - 1));
		}
		return coveredPaths(patterns);
	}

	/**
	 * Builds a matcher for a list of absolute path patterns that start with {@code //}.
	 *
	 * @param patterns the patterns that can cover a path
	 * @return a predicate that answers whether an absolute path or one of its ancestors matches a pattern
	 */
	static Predicate<Path> coveredPaths(List<String> patterns)
	{
		Map<String, Pattern> segments = new HashMap<>();
		List<List<Pattern>> compiledPatterns = new ArrayList<>(patterns.size());
		for (String pattern : patterns)
		{
			String names = pattern.substring(1);
			if (names.endsWith("/**"))
				names = names.substring(0, names.length() - "/**".length());
			compiledPatterns.add(resolveDots(split(names)).stream().
				map(segment -> segments.computeIfAbsent(segment, ReadRules::compile)).toList());
		}

		return path -> covers(compiledPatterns, path);
	}

	/**
	 * Indicates whether a compiled path pattern covers a path.
	 *
	 * @param compiledPatterns the patterns, each in path order
	 * @param path             an absolute path
	 * @return {@code true} if the path or one of its ancestors matches a pattern
	 */
	private static boolean covers(List<List<Pattern>> compiledPatterns, Path path)
	{
		List<String> pathNames = new ArrayList<>();
		for (String name : ClaudeConnectionSettings.rulePath(path).split("/"))
		{
			if (!name.isEmpty())
				pathNames.add(canonical(name));
		}
		for (List<Pattern> patterns : compiledPatterns)
		{
			if (matches(patterns, pathNames))
				return true;
		}
		return false;
	}

	/**
	 * Indicates whether the names of a path start with the compiled pattern's segment matches.
	 *
	 * @param patterns  the pattern for each name in the rule
	 * @param pathNames the path names in their comparison form
	 * @return {@code true} if the corresponding names satisfy every segment pattern
	 */
	private static boolean matches(List<Pattern> patterns, List<String> pathNames)
	{
		if (pathNames.size() < patterns.size())
			return false;
		for (int index = 0; index < patterns.size(); ++index)
		{
			if (!patterns.get(index).matcher(pathNames.get(index)).matches())
				return false;
		}
		return true;
	}

	/**
	 * Splits a pattern at each {@code /} that is not escaped.
	 *
	 * @param pattern the pattern
	 * @return the pattern of each name
	 */
	private static List<String> split(String pattern)
	{
		List<String> names = new ArrayList<>();
		StringBuilder name = new StringBuilder();
		for (int index = 0; index < pattern.length(); ++index)
		{
			char character = pattern.charAt(index);
			if (character == '\\' && index + 1 < pattern.length())
			{
				++index;
				name.append(character).append(pattern.charAt(index));
				continue;
			}
			if (character == '/')
			{
				if (!name.isEmpty())
					names.add(name.toString());
				name.setLength(0);
				continue;
			}
			name.append(character);
		}
		if (!name.isEmpty())
			names.add(name.toString());
		return names;
	}

	/**
	 * Returns the names of a path with each {@code .} left out and each {@code ..} taking the name before it away.
	 *
	 * @param names the names of a path, in order
	 * @return the names of the place that the path names
	 */
	private static List<String> resolveDots(List<String> names)
	{
		List<String> resolved = new ArrayList<>();
		for (String name : names)
		{
			if (name.equals("."))
				continue;
			if (name.equals(".."))
			{
				if (!resolved.isEmpty())
					resolved.removeLast();
				continue;
			}
			resolved.add(name);
		}
		return resolved;
	}

	/**
	 * Returns the expression that matches the names that a pattern for one name matches.
	 *
	 * @param pattern the pattern
	 * @return the expression
	 */
	private static Pattern compile(String pattern)
	{
		StringBuilder expression = new StringBuilder();
		for (int index = 0; index < pattern.length(); ++index)
		{
			char character = pattern.charAt(index);
			switch (character)
			{
				case '\\' ->
				{
					++index;
					expression.append(Pattern.quote(canonical(String.valueOf(pattern.charAt(index)))));
				}
				case '*' -> expression.append("[^/]*");
				case '?' -> expression.append("[^/]");
				case '[' ->
				{
					int end = pattern.indexOf(']', index);
					expression.append('[').append(units(pattern.substring(index + 1, end)).replace("[", "\\[")).append(']');
					index = end;
				}
				default -> expression.append(Pattern.quote(canonical(String.valueOf(character))));
			}
		}
		// Claude Code folds the case of a letter without Unicode's folding, under which U+017F is an "s"
		return Pattern.compile(expression.toString(), Pattern.CASE_INSENSITIVE);
	}

	/**
	 * Returns text as Claude Code compares it: by the 16-bit units of its characters, which a regular expression cannot
	 * split, so that each half of a pair of surrogates is mapped to a character that is not a surrogate, and in upper
	 * case for the letters that are not ASCII, as the case-insensitive comparison does.
	 *
	 * @param text the text of a name or the literal part of a pattern
	 * @return the text that is compared
	 */
	private static String canonical(String text)
	{
		StringBuilder result = new StringBuilder(text.length());
		for (char character : text.toCharArray())
		{
			if (character > 0x7f && !Character.isSurrogate(character))
				result.append(Character.toUpperCase(character));
			else
				result.append(unit(character));
		}
		return result.toString();
	}

	/**
	 * Returns text with each half of a pair of surrogates mapped to a character that is not a surrogate.
	 *
	 * @param text a character class's characters and ranges
	 * @return the text
	 */
	private static String units(String text)
	{
		StringBuilder result = new StringBuilder(text.length());
		for (char character : text.toCharArray())
			result.append(unit(character));
		return result.toString();
	}

	/**
	 * Maps a surrogate to a character in the private use area, and leaves other characters as they are.
	 *
	 * @param character a character
	 * @return the character
	 */
	private static char unit(char character)
	{
		if (Character.isSurrogate(character))
			return (char) (character + 0x800);
		return character;
	}

	/**
	 * Prevents construction.
	 */
	private ReadRules()
	{
	}
}
