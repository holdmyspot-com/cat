package com.holdmyspot.cat.common;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Finds the files of a harness's transcripts from the glob patterns of {@link SessionHarness#transcripts()}.
 */
final class TranscriptFiles
{
	private static final Pattern GLOB = Pattern.compile("[*?\\[{]");

	/**
	 * Finds the regular files that match a transcript pattern.
	 *
	 * @param configurationDirectory the harness's configuration directory, which the pattern is relative to
	 * @param pattern                the pattern, whose segments are separated by {@code /}; a {@code **} segment matches
	 *                               any number of directories
	 * @return the matching files, in path order
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a directory cannot be listed
	 */
	static SortedSet<Path> matching(Path configurationDirectory, String pattern) throws IOException
	{
		SortedSet<Path> found = new TreeSet<>();
		collect(configurationDirectory, List.of(pattern.split("/")), 0, found);
		return found;
	}

	/**
	 * Adds the files that match the remaining segments of a transcript pattern.
	 *
	 * @param base     the directory that the remaining segments are relative to
	 * @param segments the pattern's segments
	 * @param index    the index of the first remaining segment
	 * @param found    receives the matching regular files
	 * @throws IOException if a directory cannot be listed
	 */
	private static void collect(Path base, List<String> segments, int index, SortedSet<Path> found) throws IOException
	{
		if (index == segments.size())
		{
			if (Files.isRegularFile(base))
				found.add(base.toAbsolutePath().normalize());
			return;
		}
		// A configuration directory, or a directory in it, may be a link to the directory that holds the transcripts
		if (!Files.isDirectory(base))
			return;
		String segment = segments.get(index);
		if (segment.equals("**"))
		{
			collect(base, segments, index + 1, found);
			// A link that "**" followed could lead back to a parent directory
			for (Path child : children(base))
				if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS))
					collect(child, segments, index, found);
			return;
		}
		if (!GLOB.matcher(segment).find())
		{
			collect(base.resolve(segment), segments, index + 1, found);
			return;
		}
		PathMatcher matcher = base.getFileSystem().getPathMatcher("glob:" + segment);
		for (Path child : children(base))
			if (matcher.matches(child.getFileName()))
				collect(child, segments, index + 1, found);
	}

	/**
	 * Returns the entries of a directory.
	 *
	 * @param directory the directory
	 * @return its entries, or none when it vanished
	 * @throws IOException if the directory cannot be listed
	 */
	static List<Path> children(Path directory) throws IOException
	{
		List<Path> children = new ArrayList<>();
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory))
		{
			for (Path entry : entries)
				children.add(entry);
		}
		catch (NoSuchFileException | NotDirectoryException _)
		{
			return List.of();
		}
		return children;
	}

	/**
	 * Prevents instantiation.
	 */
	private TranscriptFiles()
	{
	}
}
