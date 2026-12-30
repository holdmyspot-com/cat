package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.secrets.WorkspaceReadBudgetAccess;
import com.holdmyspot.cat.common.secrets.WorkspaceReadBudgetSecrets;

/**
 * The limits on what one operation reads of prompt tests. The workspaces that it reads share the room that is left:
 * the files, directories and links that the reads reach and the content of their files take it, so that a draft cannot
 * multiply the memory and time that it takes by declaring many tests. Once a limit is exceeded, every later read that
 * needs more of that room is refused too.
 * <p>
 * The same limits also apply to each other file and folder of a prompt test and to a draft directory, one at a time:
 * such a file or folder takes none of the shared room.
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
	 * The most entries that this budget accepts: {@link #MAXIMUM_ENTRIES}, or the lower limit that the caller gave.
	 */
	private final int maximumEntries;
	/**
	 * The most bytes of files that this budget accepts: {@link #MAXIMUM_BYTES}, or the lower limit that the caller
	 * gave.
	 */
	private final int maximumBytes;
	/**
	 * The entries expanded so far, which {@link #maximumEntries} limits.
	 */
	private int expandedEntries;
	/**
	 * The bytes of files read so far, which {@link #maximumBytes} limits.
	 */
	private int readBytes;

	static
	{
		WorkspaceReadBudgetSecrets.setWorkspaceReadBudgetAccess(new WorkspaceReadBudgetAccess()
		{
			@Override
			public WorkspaceReadBudget newBudget(int maximumEntries, int maximumBytes)
			{
				return new WorkspaceReadBudget(maximumEntries, maximumBytes);
			}

			@Override
			public byte[] readFileWithinLimit(WorkspaceReadBudget budget, Path file, String location)
				throws IOException, WorkspaceLimitException
			{
				return budget.readFileWithinLimit(file, location);
			}

			@Override
			public String readTextWithinLimit(WorkspaceReadBudget budget, Path file, String location)
				throws IOException, WorkspaceLimitException
			{
				return budget.readTextWithinLimit(file, location);
			}

			@Override
			public void requireFolderWithinLimits(WorkspaceReadBudget budget, Path folder, String location)
				throws IOException, WorkspaceLimitException
			{
				budget.requireFolderWithinLimits(folder, location);
			}

			@Override
			public Map<Path, byte[]> readFolderWithinLimits(WorkspaceReadBudget budget, Path folder, String location)
				throws IOException, WorkspaceLimitException
			{
				return budget.readFolderWithinLimits(folder, location);
			}
		});
	}

	/**
	 * Creates a budget with all of its room: 100,000 entries and 256 MiB of files.
	 */
	public WorkspaceReadBudget()
	{
		this(MAXIMUM_ENTRIES, MAXIMUM_BYTES);
	}

	/**
	 * Creates a budget with the given limits.
	 *
	 * @param maximumEntries the most entries, at most {@value #MAXIMUM_ENTRIES}
	 * @param maximumBytes   the most bytes of files, at most 256 MiB (268,435,456)
	 * @throws IllegalArgumentException if {@code maximumEntries} or {@code maximumBytes} are not positive or are greater
	 *                                  than the limits that {@link #WorkspaceReadBudget()} sets
	 */
	private WorkspaceReadBudget(int maximumEntries, int maximumBytes)
	{
		requireThat(maximumEntries, "maximumEntries").isBetween(1, true, MAXIMUM_ENTRIES, true);
		requireThat(maximumBytes, "maximumBytes").isBetween(1, true, MAXIMUM_BYTES, true);
		this.maximumEntries = maximumEntries;
		this.maximumBytes = maximumBytes;
	}

	/**
	 * Returns how many more entries may be expanded.
	 *
	 * @return the number of entries, or 0 if the limit is reached
	 */
	int remainingEntries()
	{
		return Math.max(0, maximumEntries - expandedEntries);
	}

	/**
	 * Counts entries that a read expands.
	 *
	 * @param entries  the number of entries
	 * @param location the path that reaches them, as a problem names it
	 * @throws WorkspaceLimitException if the entries expanded with these exceed the limit
	 */
	void expandEntries(int entries, String location) throws WorkspaceLimitException
	{
		expandedEntries += entries;
		if (expandedEntries > maximumEntries)
		{
			throw new WorkspaceLimitException(location + ": reading " + PromptTestFiles.WORKSPACE + " expands more than " +
				maximumEntries + " entries, the limit, when it reaches this path. The limit covers all workspaces that are " +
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
	 * @throws WorkspaceLimitException if this file and those read before exceed the limit on bytes
	 */
	byte[] read(Path file, String location) throws IOException, WorkspaceLimitException
	{
		int remaining = maximumBytes - readBytes;
		byte[] content;
		try (InputStream stream = Files.newInputStream(file))
		{
			// One byte past the room that is left refuses the file without holding the rest of it
			content = stream.readNBytes(remaining + 1);
		}
		if (content.length > remaining)
		{
			// Later reads then stop after one byte instead of each reading all of the room that was left
			readBytes = maximumBytes;
			throw new WorkspaceLimitException(location + ": reading " + PromptTestFiles.WORKSPACE + " reads more than " +
				maximumBytes + " bytes, the limit, when it reaches this path. The limit covers all workspaces that are " +
				"read together, and a file counts each time that it is reached; use smaller files or fewer links to them");
		}
		readBytes += content.length;
		return content;
	}

	/**
	 * Reads a file's content, following links, if it holds no more bytes than the limit. Unlike
	 * {@link #read(Path, String)}, this takes none of the shared room.
	 *
	 * @param file     the file
	 * @param location the file, as a problem names it
	 * @return the content
	 * @throws IOException             if the file cannot be read, or grows past the limit while it is read
	 * @throws WorkspaceLimitException if the file holds more bytes than the limit
	 */
	byte[] readFileWithinLimit(Path file, String location) throws IOException, WorkspaceLimitException
	{
		if (Files.size(file) > maximumBytes)
		{
			throw new WorkspaceLimitException(location + ": this file holds more than " + maximumBytes +
				" bytes, the limit. Make the file smaller");
		}
		return BoundedInput.readBytes(Files.newInputStream(file), location, maximumBytes, "the file");
	}

	/**
	 * Reads a UTF-8 file as {@link #readFileWithinLimit(Path, String)} does.
	 *
	 * @param file     the file
	 * @param location the file, as a problem names it
	 * @return the text
	 * @throws IOException             if the file cannot be read, is not UTF-8, or grows past the limit while it is
	 *                                 read
	 * @throws WorkspaceLimitException if the file holds more bytes than the limit
	 */
	String readTextWithinLimit(Path file, String location) throws IOException, WorkspaceLimitException
	{
		byte[] content = readFileWithinLimit(file, location);
		// Unlike a String constructor, a new decoder refuses bytes that are not UTF-8
		return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
	}

	/**
	 * Refuses a folder that holds more files, directories and links than the limit, or whose files hold more bytes in
	 * all than the limit. A link counts as one entry and is not followed. The check reads no file and takes none of the
	 * shared room.
	 *
	 * @param folder   the folder
	 * @param location the folder, as a problem names it
	 * @throws IOException             if the folder cannot be listed
	 * @throws WorkspaceLimitException if the folder exceeds a limit
	 */
	void requireFolderWithinLimits(Path folder, String location) throws IOException, WorkspaceLimitException
	{
		filesWithinLimits(folder, location, LinkOption.NOFOLLOW_LINKS);
	}

	/**
	 * Reads the regular files below a folder that is within this budget's limits, following the links to files and not
	 * the links to directories. Each link to a file counts at its target's size. The read takes none of the shared room.
	 *
	 * @param folder   the folder
	 * @param location the folder, as a problem names it
	 * @return each file's bytes, by its path relative to {@code folder}
	 * @throws IOException             if the folder cannot be listed, or a file cannot be read or grows past the byte
	 *                                 limit while it is read
	 * @throws WorkspaceLimitException if the folder exceeds a limit
	 */
	Map<Path, byte[]> readFolderWithinLimits(Path folder, String location)
		throws IOException, WorkspaceLimitException
	{
		Map<Path, byte[]> contents = new HashMap<>();
		// Every size is checked before the first read, so that a folder beyond a limit takes no memory for its files
		for (Path file : filesWithinLimits(folder, location))
			contents.put(folder.relativize(file), readFileWithinLimit(file, file.toString()));
		return contents;
	}

	/**
	 * Returns the regular files below a folder that is within this budget's limits. A link to a directory is not
	 * followed.
	 *
	 * @param folder      the folder
	 * @param location    the folder, as a problem names it
	 * @param linkOptions {@link LinkOption#NOFOLLOW_LINKS} to leave out each link, which then adds no bytes, or nothing
	 *                    to take a link to a file as a file of its target's size
	 * @return the files
	 * @throws IOException             if the folder cannot be listed
	 * @throws WorkspaceLimitException if the folder exceeds a limit
	 */
	private List<Path> filesWithinLimits(Path folder, String location, LinkOption... linkOptions)
		throws IOException, WorkspaceLimitException
	{
		List<Path> files = new ArrayList<>();
		int entries = 0;
		long bytes = 0;
		try (Stream<Path> walk = Files.walk(folder))
		{
			// The walk's first path is the folder itself
			Iterator<Path> paths = walk.skip(1).iterator();
			while (paths.hasNext())
			{
				Path path = paths.next();
				++entries;
				if (entries > maximumEntries)
				{
					throw new WorkspaceLimitException(location + ": this folder holds more than " + maximumEntries +
						" files, directories and symbolic links, the limit. Remove some of them");
				}
				if (Files.isRegularFile(path, linkOptions))
				{
					files.add(path);
					bytes += Files.size(path);
				}
				if (bytes > maximumBytes)
				{
					throw new WorkspaceLimitException(location + ": the files in this folder hold more than " +
						maximumBytes + " bytes, the limit. Remove files or make them smaller");
				}
			}
		}
		catch (UncheckedIOException e)
		{
			throw e.getCause();
		}
		return files;
	}
}
