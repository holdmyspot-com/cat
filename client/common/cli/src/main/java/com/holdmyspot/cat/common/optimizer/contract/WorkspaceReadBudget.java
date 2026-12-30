package com.holdmyspot.cat.common.optimizer.contract;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The room that is left for the workspaces of prompt tests that one operation reads. The files, directories and links
 * that the reads reach and the content of their files share this room, so that a draft cannot multiply the memory and
 * time that it takes by declaring many tests. Once a limit is exceeded, every later read that needs more of that room
 * is refused too.
 */
public final class WorkspaceReadBudget
{
	/**
	 * The most entries that the reads sharing one budget expand: the files, directories and links that they reach,
	 * counted each time that they reach them; for each link also the names in its target and in the targets of the links
	 * that the target passes through; and the variables that each file's content names, once for each read. The limit
	 * bounds the number of entries that are held in memory and the work of following links, which a draft from an
	 * untrusted session can multiply: two links in each directory to the next double the entries at every level. It
	 * leaves a workspace room to link large directories.
	 */
	static final int MAXIMUM_ENTRIES = 100_000;
	/**
	 * The most bytes of files that the reads sharing one budget take, counted each time that they reach a file. The
	 * limit bounds the memory that file contents take, which links can otherwise multiply.
	 */
	static final int MAXIMUM_BYTES = 256 * 1024 * 1024;
	/**
	 * The entries expanded so far, which {@link #MAXIMUM_ENTRIES} limits.
	 */
	private int expandedEntries;
	/**
	 * The bytes of files read so far, which {@link #MAXIMUM_BYTES} limits.
	 */
	private int readBytes;

	/**
	 * Creates a budget with all of its room.
	 */
	public WorkspaceReadBudget()
	{
	}

	/**
	 * Returns how many more entries may be expanded.
	 *
	 * @return the number of entries, or 0 if the limit is reached
	 */
	int remainingEntries()
	{
		return Math.max(0, MAXIMUM_ENTRIES - expandedEntries);
	}

	/**
	 * Counts entries that a read expands.
	 *
	 * @param entries  the number of entries
	 * @param location the path that reaches them, as a problem names it
	 * @throws WorkspaceLimitException if more than {@value #MAXIMUM_ENTRIES} entries have been expanded with these
	 */
	void expandEntries(int entries, String location) throws WorkspaceLimitException
	{
		expandedEntries += entries;
		if (expandedEntries > MAXIMUM_ENTRIES)
		{
			throw new WorkspaceLimitException(location + ": reading " + PromptTestFiles.WORKSPACE + " expands more than " +
				MAXIMUM_ENTRIES + " entries, the limit, when it reaches this path. The limit covers all workspaces that are " +
				"read together. Every file, directory and link counts each time that it is reached, each link also counts " +
				"the names in its target and in the targets of the links that the target passes through, and each " +
				"variable that a file names counts once; link smaller directories, use shorter targets or remove links");
		}
	}

	/**
	 * Reads a file's content, following links, without holding more of it than the room that is left.
	 *
	 * @param file     the file
	 * @param location the path that reaches the file, as a problem names it
	 * @return the content
	 * @throws IOException             if the file cannot be read
	 * @throws WorkspaceLimitException if this file and those read before hold more than {@value #MAXIMUM_BYTES} bytes
	 */
	byte[] read(Path file, String location) throws IOException, WorkspaceLimitException
	{
		int remaining = MAXIMUM_BYTES - readBytes;
		byte[] content;
		try (InputStream stream = Files.newInputStream(file))
		{
			// One byte past the room that is left refuses the file without holding the rest of it
			content = stream.readNBytes(remaining + 1);
		}
		if (content.length > remaining)
		{
			// Later reads then stop after one byte instead of each reading all of the room that was left
			readBytes = MAXIMUM_BYTES;
			throw new WorkspaceLimitException(location + ": reading " + PromptTestFiles.WORKSPACE + " reads more than " +
				MAXIMUM_BYTES + " bytes, the limit, when it reaches this path. The limit covers all workspaces that are " +
				"read together, and a file counts each time that it is reached; use smaller files or fewer links to them");
		}
		readBytes += content.length;
		return content;
	}
}
