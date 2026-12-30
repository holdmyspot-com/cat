package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the patterns of file names, such as {@code keys/*}, that the words of a command hold on Windows. There a
 * program, or a shell such as PowerShell, may expand such a word itself, so the command opens files that no word of it
 * names.
 * <p>
 * A part of a path is a pattern if it holds {@code *}, {@code ?} or a set of characters such as {@code [ab]}, apart
 * from those of a shell's expansions, such as {@code $?}. A word that holds a character that no file's name does, such
 * as {@code |}, or a colon after its drive, is no pattern.
 * <p>
 * Windows matches a pattern by rules of its own: it also matches the short name that it gives a file, such as
 * {@code API~1.KEY} of {@code api.key2}, and lets a period in a pattern match a name without one. This class therefore
 * counts more matches than Windows finds. A pattern matches every name that starts with the text ahead of its first
 * wildcard, without the periods and blanks at that text's end. A short name drops blanks and periods of a long name and
 * may hold {@code _} for each of {@code + , ; = [ ]} and for a character outside ASCII, so a name also matches if it
 * starts with that text once its blanks and periods are removed and each of those characters is replaced by {@code _},
 * one for each of the character's UTF-16 units: {@code ke*} matches {@code .key}. At most two characters of the text
 * are compared, because a short name may keep only the first two characters of a long name. Of a name with one
 * character ahead of its extension, only the first is compared with that spelling, because a short name holds {@code ~}
 * or a hex digit after that character: {@code k~*} matches {@code k.key2}, whose short name is such as
 * {@code K~1.KEY}. A pattern that starts with a wildcard matches every name.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class WildcardNames
{
	/**
	 * An expansion of a shell, whose {@code *}, {@code ?} and brackets are no pattern.
	 */
	private static final Pattern SHELL_EXPANSION = Pattern.compile("\\$[?*]|\\$\\{[^}]*\\}");
	/**
	 * A set of characters, any one of which a pattern matches.
	 */
	private static final Pattern CHARACTER_SET = Pattern.compile("\\[(?:\\[:\\w+:\\]|[^\\]])+\\]");
	/**
	 * What makes a part of a path a pattern.
	 */
	private static final Pattern WILDCARD = Pattern.compile("[*?]|" + CHARACTER_SET.pattern());
	/**
	 * The separators between the parts of a path, of either kind.
	 */
	private static final Pattern SEPARATORS = Pattern.compile("[\\\\/]+");
	/**
	 * How many characters at the start of a name are compared with a pattern. A short name, which a pattern also matches,
	 * may keep only this many characters of a long name.
	 */
	private static final int COMPARED_CHARACTERS = 2;
	/**
	 * The characters of a file's name that are removed to spell it as a short name does.
	 */
	private static final Pattern DROPPED_FROM_SHORT_NAMES = Pattern.compile("[. ]");
	/**
	 * The characters of a file's name in whose place its short name may hold {@code _}: {@code + , ; = [ ]} and each
	 * character outside ASCII.
	 */
	private static final Pattern UNDERSCORED_IN_SHORT_NAMES = Pattern.compile("[+,;=\\[\\]\\P{ASCII}]");
	/**
	 * The periods and blanks at the start of a file's name, which its short name leaves out, so that such a period starts
	 * no extension.
	 */
	private static final Pattern LEADING_PERIODS_AND_BLANKS = Pattern.compile("^[. ]+");
	/**
	 * The most entries of folders that the patterns of one command may make this class read. A folder can hold links that
	 * lead a pattern of several parts through more folders than can be read in the time that a launch takes.
	 */
	private static final int MAXIMUM_LISTED_ENTRIES = 10_000;

	/**
	 * Prevents instances.
	 */
	private WildcardNames()
	{
	}

	/**
	 * Refuses on Windows a pattern of file names that stands for files that CAT cannot check: one that starts with a
	 * drive or two separators, or as {@code /c/} does, whether or not it matches a file, and one that matches a file, as
	 * the class counts matches, read in each of {@code folders}, or below the home folder for a pattern that starts with
	 * {@code ~/}. A pattern that matches nothing otherwise, such as the filter {@code .items[0]} of a program in a folder
	 * without a name that starts with {@code .i}, passes. Patterns that make this method read more than 10,000 entries of
	 * folders in all are refused too.
	 *
	 * @param names         the words and parts of words of the command that may name files
	 * @param shellCodes    the texts among them that shells receive as code, which are not read as one pattern
	 * @param folders       the absolute paths of the folders in which the command reads a relative name; with none, a
	 *                      relative pattern matches nothing
	 * @param findNamedFile returns the file that a name stands for; of {@code ~/}, it returns the home folder
	 * @param platform      the platform that runs the command
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if a pattern is refused
	 * @throws IOException             if a folder cannot be listed
	 */
	public static void requireNoMatchingFile(List<String> names, Set<String> shellCodes, List<Path> folders,
		Function<String, Optional<Path>> findNamedFile, Platform platform) throws IOException
	{
		requireThat(names, "names").isNotNull();
		requireThat(shellCodes, "shellCodes").isNotNull();
		requireThat(folders, "folders").isNotNull();
		requireThat(findNamedFile, "findNamedFile").isNotNull();
		requireThat(platform, "platform").isNotNull();

		requireNoMatchingFile(names, shellCodes, folders, findNamedFile, platform, (_, _) ->
		{
		});
	}

	/**
	 * Does what {@link #requireNoMatchingFile(List, Set, List, Function, Platform)} does, and passes each folder in which
	 * the command looks up the names that a pattern matches to {@code folderCheck} before the folder's entries are read:
	 * the folder ahead of the first part that is a pattern, whether or not it exists, and each folder that the parts from
	 * there on lead to. A file created in one of them may match the pattern.
	 *
	 * @param <E>           the type of the refusal of a folder
	 * @param names         the words and parts of words of the command that may name files
	 * @param shellCodes    the texts among them that shells receive as code, which are not read as one pattern
	 * @param folders       the absolute paths of the folders in which the command reads a relative name
	 * @param findNamedFile returns the home folder for {@code ~/}
	 * @param platform      the platform that runs the command
	 * @param folderCheck   refuses a folder of a pattern
	 * @throws E                       if {@code folderCheck} refuses a folder
	 * @throws SessionRefusedException if a pattern is refused
	 * @throws IOException             if a folder cannot be listed
	 */
	static <E extends Exception> void requireNoMatchingFile(List<String> names, Set<String> shellCodes,
		List<Path> folders, Function<String, Optional<Path>> findNamedFile, Platform platform,
		FolderCheck<E> folderCheck) throws IOException, E
	{
		// One search for all the patterns, so that the limit holds for the command
		Search<E> search = new Search<>(folderCheck);
		for (String name : names)
		{
			if (!shellCodes.contains(name))
				requireNoMatch(name, folders, findNamedFile, platform, search);
		}
	}

	/**
	 * Refuses a word that is a pattern of file names, as {@link #requireNoMatchingFile} decides.
	 *
	 * @param <E>           the type of the refusal of a folder
	 * @param name          a word or a part of a word of a command
	 * @param folders       the folders in which the command reads a relative name
	 * @param findNamedFile returns the home folder for {@code ~/}
	 * @param platform      the platform that runs the command
	 * @param search        the search of the command's patterns
	 * @throws E                       if a folder is refused
	 * @throws SessionRefusedException if the pattern is refused
	 * @throws IOException             if a folder cannot be listed
	 */
	private static <E extends Exception> void requireNoMatch(String name, List<Path> folders,
		Function<String, Optional<Path>> findNamedFile, Platform platform, Search<E> search) throws IOException, E
	{
		if (!platform.isWindows() || !isPattern(name))
			return;
		boolean startsWithDrive = CommandPaths.DRIVE_LETTER.matcher(name).lookingAt() ||
			CommandPaths.findDrivePath(name).isPresent();
		if (startsWithDrive || CommandPaths.startsWithTwoSeparators(name))
		{
			throw new SessionRefusedException("CAT does not start the session: a credential command names " + name +
				", a pattern of file names on a drive or a share, so CAT cannot tell which files it stands for. Name " +
				"the file by a full path, such as C:/Keys/key, then start the session again. " +
				CommandPaths.TWO_WORDS_ADVICE);
		}

		List<Path> starts = folders;
		String below = name;
		Optional<String> belowHome = CommandPaths.findHomeRelative(name, platform);
		if (belowHome.isPresent())
		{
			starts = findNamedFile.apply("~/").stream().toList();
			below = belowHome.get();
		}
		else if (name.startsWith("/") || name.startsWith("\\"))
		{
			starts = folders.stream().
				map(Path::getRoot).
				toList();
		}
		List<String> parts = new ArrayList<>(List.of(SEPARATORS.split(below)));
		parts.removeIf(part -> part.isEmpty() || part.equals("."));

		for (Path start : starts)
		{
			Optional<Path> match = search.findMatch(name, start.toAbsolutePath().normalize(), parts);
			if (match.isPresent())
			{
				throw new SessionRefusedException("CAT does not start the session: a credential command names " + name +
					", a pattern of file names that may match " + match.get() + ", and CAT cannot check every file that " +
					"such a pattern stands for. Windows also matches the short name that it gives a file, so CAT counts " +
					"as a match each name that starts with the text ahead of the pattern's first wildcard, with or " +
					"without the name's blanks and periods, and compares at most two characters of that text. Name the " +
					"file by its path, such as C:/Keys/key, then start the session again. " +
					CommandPaths.TWO_WORDS_ADVICE);
			}
		}
	}

	/**
	 * Indicates whether a word is a pattern of file names.
	 *
	 * @param name the word
	 * @return {@code true} if it is
	 */
	private static boolean isPattern(String name)
	{
		int start = 0;
		if (CommandPaths.DRIVE_LETTER.matcher(name).lookingAt())
			start = 2;
		boolean namesNoFile = CommandPaths.NEVER_IN_NAMES.matcher(name).find() || name.indexOf(':', start) >= 0;
		return !namesNoFile && SEPARATORS.splitAsStream(name).anyMatch(WildcardNames::isWildcard);
	}

	/**
	 * Indicates whether a part of a path is a pattern.
	 *
	 * @param part the part
	 * @return {@code true} if it is
	 */
	private static boolean isWildcard(String part)
	{
		return WILDCARD.matcher(SHELL_EXPANSION.matcher(part).replaceAll("")).find();
	}

	/**
	 * Returns what a name starts with if a part of a path matches it, as the class counts matches.
	 *
	 * @param part a part that is a pattern
	 * @return the start of the names, empty for every name
	 */
	private static String findComparedStart(String part)
	{
		int end = part.length();
		Matcher wildcard = WILDCARD.matcher(part);
		if (wildcard.find())
			end = wildcard.start();
		String text = CommandPaths.TRAILING_PERIODS_AND_BLANKS.matcher(part.substring(0, end)).replaceFirst("");
		return text.substring(0, Math.min(text.length(), COMPARED_CHARACTERS));
	}

	/**
	 * Indicates whether a file's name counts as a match of the start that a pattern compares: the name, or the name
	 * spelled as a short name does, starts with it. Of a name with one character ahead of its extension, only the first
	 * character of the start is compared with that spelling.
	 *
	 * @param fileName the file's name
	 * @param start    what the pattern's matches start with, as {@link #findComparedStart} returns it
	 * @return {@code true} if it counts as a match, in any letter case
	 */
	private static boolean matchesStart(String fileName, String start)
	{
		if (fileName.regionMatches(true, 0, start, 0, start.length()))
			return true;

		String name = LEADING_PERIODS_AND_BLANKS.matcher(fileName).replaceFirst("");
		String base = name;
		int extension = name.lastIndexOf('.');
		if (extension >= 0)
			base = name.substring(0, extension);
		// A short name holds ~ or a hex digit after a base of one character, not the next character of the long name
		int comparedLength = start.length();
		if (spellAsShortName(base).length() == 1)
			comparedLength = Math.min(comparedLength, 1);
		return spellAsShortName(fileName).regionMatches(true, 0, start, 0, comparedLength);
	}

	/**
	 * Returns a name as its short name may spell it: without blanks and periods, and with {@code _} for each UTF-16 unit
	 * of a character in whose place a short name may hold {@code _}.
	 *
	 * @param name a file's name, or the part of it ahead of its extension
	 * @return the spelling, which keeps every other character in its letter case
	 */
	private static String spellAsShortName(String name)
	{
		String kept = DROPPED_FROM_SHORT_NAMES.matcher(name).replaceAll("");
		return UNDERSCORED_IN_SHORT_NAMES.matcher(kept).replaceAll(match -> "_".repeat(match.group().length()));
	}

	/**
	 * Returns the path that one part of a path leads to, as Windows reads it: it removes a {@code ..} from the text of a
	 * path before it follows any link.
	 *
	 * @param folder the folder's absolute path
	 * @param part   a part that is no pattern
	 * @return the path
	 */
	private static Path resolvePart(Path folder, String part)
	{
		if (!part.equals(".."))
			return folder.resolve(part);
		Path parent = folder.getParent();
		if (parent == null)
			return folder;
		return parent;
	}

	/**
	 * Refuses a folder in which a command looks up the names that a pattern matches.
	 *
	 * @param <E> the type of the refusal
	 */
	@FunctionalInterface
	interface FolderCheck<E extends Exception>
	{
		/**
		 * Refuses a folder.
		 *
		 * @param name   the pattern
		 * @param folder the folder's absolute path, which need not exist
		 * @throws E           if the folder is refused
		 * @throws IOException if a symbolic link in the path cannot be read
		 */
		void require(String name, Path folder) throws IOException, E;
	}

	/**
	 * A folder whose entries were read for the parts of a path.
	 *
	 * @param folder the folder's absolute path
	 * @param parts  the parts of the path below the folder, the first of which its entries were matched against
	 */
	private record Listing(Path folder, List<String> parts)
	{
	}

	/**
	 * The search of the folders that the patterns of one command name.
	 *
	 * @param <E> the type of the refusal of a folder
	 */
	private static final class Search<E extends Exception>
	{
		private final FolderCheck<E> folderCheck;
		/**
		 * The folders whose entries were read, so that none is read twice for the same parts.
		 */
		private final Set<Listing> listings = new HashSet<>();
		/**
		 * How many entries were read from all folders.
		 */
		private int listedEntries;

		/**
		 * Creates a search.
		 *
		 * @param folderCheck refuses a folder of a pattern
		 */
		Search(FolderCheck<E> folderCheck)
		{
			this.folderCheck = folderCheck;
		}

		/**
		 * Returns a file that the parts of a path match below a folder.
		 *
		 * @param name   the pattern that holds the parts
		 * @param folder the folder's absolute path
		 * @param parts  the parts of the path below the folder, at least one of which is a pattern
		 * @return the first file found, or empty if the parts match none
		 * @throws E                       if a folder is refused
		 * @throws SessionRefusedException if the command's patterns name too many entries
		 * @throws IOException             if a folder cannot be listed
		 */
		Optional<Path> findMatch(String name, Path folder, List<String> parts) throws IOException, E
		{
			try
			{
				Path start = folder;
				int first = 0;
				while (!isWildcard(parts.get(first)))
				{
					start = resolvePart(start, parts.get(first));
					++first;
				}
				return search(name, start, parts.subList(first, parts.size()));
			}
			catch (InvalidPathException _)
			{
				// No folder has a name that the platform reads as no path, such as one that ends in a blank
				return Optional.empty();
			}
		}

		/**
		 * Searches a folder for a file that the parts of a path match.
		 *
		 * @param name   the pattern that holds the parts
		 * @param folder the folder's absolute path
		 * @param parts  the parts of the path below the folder, at least one
		 * @return the first file found, or empty if the parts match none
		 * @throws E                       if a folder is refused
		 * @throws SessionRefusedException if the command's patterns name too many entries
		 * @throws IOException             if a folder cannot be listed
		 */
		private Optional<Path> search(String name, Path folder, List<String> parts) throws IOException, E
		{
			// Ahead of reading the entries: whoever may write the folder chooses how many it holds and where they lead
			folderCheck.require(name, folder);
			String part = parts.getFirst();
			List<String> rest = parts.subList(1, parts.size());
			if (!isWildcard(part))
				return findBelow(name, resolvePart(folder, part), rest);
			if (!Files.isDirectory(folder))
				return Optional.empty();

			for (Path entry : listMatching(name, folder, parts))
			{
				Optional<Path> match = findBelow(name, entry, rest);
				if (match.isPresent())
					return match;
			}
			return Optional.empty();
		}

		/**
		 * Returns the entries of a folder that the first of the parts of a path matches.
		 *
		 * @param name   the pattern that holds the parts
		 * @param folder the folder's absolute path
		 * @param parts  the parts of the path below the folder, the first of which is a pattern
		 * @return the entries, or an empty list if the folder was already read for these parts or cannot be listed
		 * @throws SessionRefusedException if the command's patterns name too many entries
		 * @throws IOException             if the folder cannot be read
		 */
		private List<Path> listMatching(String name, Path folder, List<String> parts) throws IOException
		{
			String start = findComparedStart(parts.getFirst());
			List<Path> matching = new ArrayList<>();
			try
			{
				// A .. is removed from the text of a path, so below one, two paths to a folder lead to different files
				Path listed = folder;
				if (!parts.contains(".."))
					listed = folder.toRealPath();
				if (!listings.add(new Listing(listed, parts)))
					return List.of();
				try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder))
				{
					for (Path entry : entries)
					{
						++listedEntries;
						// Refused rather than read as no match: an entry that is not read may be the file of a key
						if (listedEntries > MAXIMUM_LISTED_ENTRIES)
							throw refuseEntries(name);
						if (matchesStart(entry.getFileName().toString(), start))
							matching.add(entry);
					}
				}
				catch (DirectoryIteratorException e)
				{
					throw e.getCause();
				}
			}
			catch (AccessDeniedException _)
			{
				// The command runs as the same user, so it cannot list the folder either
				return List.of();
			}
			return matching;
		}

		/**
		 * Returns a file that a path, or the parts of a path below it, lead to.
		 *
		 * @param name the pattern that holds the parts
		 * @param path the path that the parts so far lead to
		 * @param rest the parts of the path that remain
		 * @return {@code path} if no part remains and it is a file, or the first file that the remaining parts match, or
		 *   empty if there is none
		 * @throws E           if a folder is refused
		 * @throws IOException if a folder cannot be listed
		 */
		private Optional<Path> findBelow(String name, Path path, List<String> rest) throws IOException, E
		{
			if (!rest.isEmpty())
				return search(name, path, rest);
			if (Files.isRegularFile(path))
				return Optional.of(path);
			return Optional.empty();
		}

		/**
		 * Creates the refusal of patterns whose folders hold too many entries.
		 *
		 * @param name the pattern that reached the limit
		 * @return the refusal
		 */
		private static SessionRefusedException refuseEntries(String name)
		{
			return new SessionRefusedException("CAT does not start the session: a credential command names " + name +
				", a pattern of file names, and the folders of the command's patterns hold more than " +
				String.format(Locale.ROOT, "%,d", MAXIMUM_LISTED_ENTRIES) + " entries, so CAT cannot check every file " +
				"that they stand for. Name the files by their paths, such as C:/Keys/key, then start the session again.");
		}
	}
}
