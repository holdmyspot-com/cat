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
import java.util.LinkedHashSet;
import java.util.List;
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
	 * The start of a path on a share or a device.
	 */
	private static final Pattern TWO_SEPARATORS = Pattern.compile("[\\\\/]{2}");

	/**
	 * Prevents instances.
	 */
	private WildcardNames()
	{
	}

	/**
	 * Refuses on Windows a pattern of file names that stands for files that CAT cannot check: one that starts with a
	 * drive or two separators, or as {@code /c/} does, whether or not it matches a file, and one that matches a file,
	 * read in each of {@code folders}, or below the home folder for a pattern that starts with {@code ~/}. A pattern
	 * that matches nothing otherwise, such as the filter {@code .items[0]} of a program, passes.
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

		for (String name : names)
		{
			if (!shellCodes.contains(name))
				findSearchedFolders(name, folders, findNamedFile, platform);
		}
	}

	/**
	 * Returns the folders in which a command looks up the names that a pattern matches: the folder ahead of the first
	 * part that is a pattern, whether or not it exists, and each folder that the parts from there on lead to. A file
	 * created in one of them may match the pattern.
	 *
	 * @param name          a word or a part of a word of a command
	 * @param folders       the folders in which the command reads a relative name
	 * @param findNamedFile returns the home folder for {@code ~/}
	 * @param platform      the platform that runs the command
	 * @return the folders, or none if the platform is not Windows or {@code name} is no pattern
	 * @throws SessionRefusedException if {@link #requireNoMatchingFile} refuses the pattern
	 * @throws IOException             if a folder cannot be listed
	 */
	static Set<Path> findSearchedFolders(String name, List<Path> folders,
		Function<String, Optional<Path>> findNamedFile, Platform platform) throws IOException
	{
		if (!platform.isWindows() || !isPattern(name))
			return Set.of();
		boolean startsWithDrive = CommandPaths.DRIVE_LETTER.matcher(name).lookingAt() ||
			CommandPaths.findDrivePath(name).isPresent();
		if (startsWithDrive || TWO_SEPARATORS.matcher(name).lookingAt())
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

		Set<Path> searched = new LinkedHashSet<>();
		for (Path start : starts)
		{
			Optional<Path> match = findMatch(start.toAbsolutePath().normalize(), parts, searched);
			if (match.isPresent())
			{
				throw new SessionRefusedException("CAT does not start the session: a credential command names " + name +
					", a pattern of file names that matches " + match.get() + ", and CAT cannot check every file that " +
					"such a pattern stands for. Name the file by its path, such as C:/Keys/key, then start the session " +
					"again. " + CommandPaths.TWO_WORDS_ADVICE);
			}
		}
		return searched;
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
	 * Returns a file that the parts of a path match below a folder.
	 *
	 * @param folder   the folder's absolute path
	 * @param parts    the parts of the path below the folder, at least one of which is a pattern
	 * @param searched receives the folders in which a name is looked up, from the first part that is a pattern on
	 * @return the first file found, or empty if the parts match none
	 * @throws IOException if a folder cannot be listed
	 */
	private static Optional<Path> findMatch(Path folder, List<String> parts, Set<Path> searched) throws IOException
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
			return search(start, parts.subList(first, parts.size()), searched);
		}
		catch (InvalidPathException _)
		{
			// No folder has a name that the platform reads as no path, such as one that ends in a blank
			return Optional.empty();
		}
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
	 * Searches a folder for a file that the parts of a path match.
	 *
	 * @param folder   the folder's absolute path
	 * @param parts    the parts of the path below the folder, at least one
	 * @param searched receives {@code folder} and each folder searched below it
	 * @return the first file found, or empty if the parts match none
	 * @throws IOException if a folder cannot be listed
	 */
	private static Optional<Path> search(Path folder, List<String> parts, Set<Path> searched) throws IOException
	{
		searched.add(folder);
		String part = parts.getFirst();
		List<String> rest = parts.subList(1, parts.size());
		if (!isWildcard(part))
			return findBelow(resolvePart(folder, part), rest, searched);
		if (!Files.isDirectory(folder))
			return Optional.empty();

		Pattern names = toRegex(part);
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder,
			entry -> names.matcher(entry.getFileName().toString()).matches()))
		{
			for (Path entry : entries)
			{
				Optional<Path> match = findBelow(entry, rest, searched);
				if (match.isPresent())
					return match;
			}
		}
		catch (AccessDeniedException _)
		{
			// The command runs as the same user, so it cannot list the folder either
			return Optional.empty();
		}
		catch (DirectoryIteratorException e)
		{
			throw e.getCause();
		}
		return Optional.empty();
	}

	/**
	 * Returns a file that a path, or the parts of a path below it, lead to.
	 *
	 * @param path     the path that the parts so far lead to
	 * @param rest     the parts of the path that remain
	 * @param searched receives each folder searched from {@code path} on
	 * @return {@code path} if no part remains and it is a file, or the first file that the remaining parts match, or
	 *   empty if there is none
	 * @throws IOException if a folder cannot be listed
	 */
	private static Optional<Path> findBelow(Path path, List<String> rest, Set<Path> searched) throws IOException
	{
		if (!rest.isEmpty())
			return search(path, rest, searched);
		if (Files.isRegularFile(path))
			return Optional.of(path);
		return Optional.empty();
	}

	/**
	 * Returns an expression that matches every file name that a part of a path matches in {@code cmd} or PowerShell, and
	 * may match more: a set of characters stands for any one character.
	 *
	 * @param part a part that is a pattern
	 * @return the expression, which takes no account of a letter's case
	 */
	private static Pattern toRegex(String part)
	{
		if (part.equals("*.*"))
			return Pattern.compile(".*");
		// cmd also matches a name without an extension against a pattern that ends in ".*"
		String body = part;
		String ending = "";
		if (part.length() > 2 && part.endsWith(".*"))
		{
			body = part.substring(0, part.length() - 2);
			ending = "(?:\\..*)?";
		}

		StringBuilder regex = new StringBuilder();
		Matcher set = CHARACTER_SET.matcher(body);
		int index = 0;
		while (index < body.length())
		{
			if (set.region(index, body.length()).lookingAt())
			{
				regex.append('.');
				index = set.end();
				continue;
			}
			char character = body.charAt(index);
			switch (character)
			{
				case '*' -> regex.append(".*");
				case '?' -> regex.append(".?");
				default -> regex.append(Pattern.quote(String.valueOf(character)));
			}
			++index;
		}
		return Pattern.compile(regex.append(ending).toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	}
}
