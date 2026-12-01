package com.holdmyspot.cat.claude.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Writes the patterns of {@code Read} deny rules that deny every file and folder of a folder except some paths, and the
 * folders that lead to them, whatever the entries of the folder are when a session reads them.
 * <p>
 * A {@code Read} rule's pattern has no negation: Claude Code ignores a {@code !} in an absolute pattern, and its
 * character classes take {@code ^} and {@code !} as characters of the class. A rule cannot say "everything but these
 * names", and a denial of the folder would deny the paths inside it that the session uses, so the patterns say it by
 * the names themselves. For each folder that leads to a path, they deny each name that is not the name of an entry that
 * leads on or is a path: a name that holds a character other than the next character of a readable name, as a class
 * of every other character, a name that stops before the readable name ends, and a name that continues past the
 * readable name. A pattern that names a folder also denies what is inside it. Claude Code matches names
 * case-insensitively, so a name is denied unless it differs from a readable name only by case.
 * <p>
 * The names {@code .} and {@code ..} are left out of the names that stop before a readable name ends, such as
 * {@code .} before {@code .cat}: no entry has either name, and Claude Code denies a sandboxed command the place that a
 * rule's path names, which for them is the folder itself or its parent, so that the command could read none of the
 * paths.
 * <p>
 * Claude Code reads an escaped backslash in a pattern as a wildcard that matches every name that begins as the pattern
 * does, which would deny the readable paths, so no pattern holds one. A name whose character after a readable name's
 * stem is a backslash is denied by a range of the backslash and its three neighbors in the alphabet, and is left
 * uncovered only when one of those neighbors is the next character of a readable name.
 */
public final class ReadDenialGlobs
{
	/**
	 * The characters that a character class's range does not start or end with. A pattern gives each of them by itself,
	 * escaped where Claude Code reads it as syntax.
	 */
	private static final String RANGE_LIMITS = "\\[]*?!^-";
	/**
	 * The largest character that a class names.
	 */
	private static final int LAST_CHARACTER = 0xffff;

	/**
	 * Returns the patterns of the rules that deny every file and folder of a folder except the paths that lead to some
	 * readable paths, those paths, and what is inside them. The patterns deny each name that the folder, and each
	 * folder on the way to a readable path, may hold when a session reads it, including an entry that is created after
	 * this method returns, and read no folder.
	 *
	 * @param denied   the absolute folder
	 * @param readable the paths that stay readable; those that are not inside {@code denied}, or are {@code denied},
	 *                 are ignored, as is a path inside another
	 * @return the patterns, each starting with {@code //} and escaped as a rule's path is, or an empty list if no
	 *   readable path lies inside {@code denied}
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code denied} is relative
	 */
	public static List<String> around(Path denied, List<Path> readable)
	{
		requireThat(denied, "denied").isAbsolute();
		requireThat(readable, "readable").isNotNull();
		Path folder = denied.normalize();
		Names root = new Names("");
		for (Path path : readable)
		{
			Path normalized = path.toAbsolutePath().normalize();
			if (!normalized.startsWith(folder) || normalized.equals(folder))
				continue;
			root.add(folder.relativize(normalized));
		}
		List<String> patterns = new ArrayList<>();
		if (!root.entries.isEmpty())
			root.deny(ClaudeConnectionSettings.rulePattern(folder), patterns);
		return patterns;
	}

	/**
	 * Returns the patterns that deny every name that is not one of some names, and the names that begin like them.
	 *
	 * @param folder   the pattern of the folder that holds the names
	 * @param prefix   the characters that the names begin with, in lower case
	 * @param names    the lower-case names that begin with {@code prefix}, as readable names
	 * @param patterns the list to add the patterns to
	 */
	private static void denyOthers(String folder, String prefix, Collection<String> names, List<String> patterns)
	{
		boolean readableName = false;
		SortedSet<Character> next = new TreeSet<>();
		for (String name : names)
		{
			if (name.length() == prefix.length())
				readableName = true;
			else
				next.add(name.charAt(prefix.length()));
		}
		String stem = folder + "/" + ClaudeConnectionSettings.escapeRuleSyntax(prefix);
		// A name that stops before a readable name ends, which no pattern for a longer name matches; "." and ".." name
		// no entry, and a path resolves them to the folder and its parent
		if (!prefix.isEmpty() && !readableName && !prefix.equals(".") && !prefix.equals(".."))
			patterns.add(stem);
		addOtherCharacters(stem, next, patterns);
		for (char character : next)
		{
			String child = prefix + character;
			List<String> continuing = new ArrayList<>();
			boolean longer = false;
			for (String name : names)
			{
				if (name.startsWith(child))
				{
					continuing.add(name);
					longer |= name.length() > child.length();
				}
			}
			if (longer)
				denyOthers(folder, child, continuing, patterns);
			else
				patterns.add(folder + "/" + ClaudeConnectionSettings.escapeRuleSyntax(child) + "?*");
		}
	}

	/**
	 * Adds the patterns that deny a name that begins with a stem and continues with a character that is none of some
	 * characters, whatever case they are in, and goes on in any way.
	 *
	 * @param stem     the pattern of the start of the name
	 * @param excluded the lower-case characters that the patterns leave out
	 * @param patterns the list to add the patterns to
	 */
	private static void addOtherCharacters(String stem, SortedSet<Character> excluded, List<String> patterns)
	{
		SortedSet<Integer> left = new TreeSet<>();
		// Names never hold a slash, and a range may not name it
		left.add((int) '/');
		for (char character : excluded)
		{
			left.add((int) character);
			left.add((int) Character.toUpperCase(character));
			left.add((int) Character.toLowerCase(character));
		}
		StringBuilder ranges = new StringBuilder();
		List<Integer> single = new ArrayList<>();
		int start = 1;
		List<Integer> limits = new ArrayList<>(left);
		limits.add(LAST_CHARACTER + 1);
		for (int limit : limits)
		{
			int first = start;
			int last = limit - 1;
			start = limit + 1;
			while (first <= last && RANGE_LIMITS.indexOf(first) >= 0)
			{
				single.add(first);
				++first;
			}
			while (last >= first && RANGE_LIMITS.indexOf(last) >= 0)
			{
				single.add(last);
				--last;
			}
			if (first > last)
				continue;
			ranges.append((char) first);
			if (last > first)
				ranges.append('-').append((char) last);
		}
		// Claude Code reads an escaped backslash as a wildcard for every name that begins as the pattern does, so a
		// backslash is named only by the range that holds it and the three characters that are its neighbors
		if (single.contains((int) '\\'))
		{
			single.remove(Integer.valueOf('\\'));
			if (single.containsAll(List.of((int) '[', (int) ']', (int) '^')))
			{
				single.removeAll(List.of((int) '[', (int) ']', (int) '^'));
				patterns.add(stem + "[[-^]*");
			}
		}
		for (int character : single)
		{
			patterns.add(stem + ClaudeConnectionSettings.escapeRuleSyntax(String.valueOf((char) character)) + "*");
		}
		if (!ranges.isEmpty())
			patterns.add(stem + "[" + ranges + "]*");
	}

	/**
	 * Returns a name in the form that a case-insensitive comparison gives it.
	 *
	 * @param name a name
	 * @return the name in lower case
	 */
	private static String fold(String name)
	{
		StringBuilder folded = new StringBuilder(name.length());
		for (char character : name.toCharArray())
			folded.append(Character.toLowerCase(Character.toUpperCase(character)));
		return folded.toString();
	}

	/**
	 * The names of the entries of a folder that lead to readable paths, or are them.
	 */
	private static final class Names
	{
		/**
		 * The name that the folder is written with in a pattern.
		 */
		private final String name;
		/**
		 * The entries of the folder, by their names in lower case. An entry that is a readable path has no entries.
		 */
		private final Map<String, Names> entries = new LinkedHashMap<>();
		/**
		 * {@code true} if the folder is a readable path.
		 */
		private boolean readable;

		/**
		 * Creates a folder.
		 *
		 * @param name the name that the folder is written with in a pattern
		 */
		private Names(String name)
		{
			this.name = name;
		}

		/**
		 * Adds the path of an entry, below this folder.
		 *
		 * @param relative the names of the folders on the way to the entry, then its name
		 */
		private void add(Path relative)
		{
			Names folder = this;
			for (Path part : relative)
			{
				if (folder.readable)
					return;
				folder = folder.entries.computeIfAbsent(fold(part.toString()), key -> new Names(part.toString()));
			}
			folder.readable = true;
			folder.entries.clear();
		}

		/**
		 * Adds the patterns that deny the entries of this folder that are not readable paths or lead to them, and
		 * those of each folder on the way.
		 *
		 * @param pattern  the pattern of this folder
		 * @param patterns the list to add the patterns to
		 */
		private void deny(String pattern, List<String> patterns)
		{
			denyOthers(pattern, "", entries.keySet(), patterns);
			for (Names entry : entries.values())
			{
				if (!entry.entries.isEmpty())
					entry.deny(pattern + "/" + ClaudeConnectionSettings.escapeRuleSyntax(entry.name), patterns);
			}
		}
	}

	/**
	 * Prevents construction.
	 */
	private ReadDenialGlobs()
	{
	}
}
