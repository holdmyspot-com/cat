package com.holdmyspot.cat.common.runner;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * The checks that the indexes of a session project's repository pass before Git reads them. Git holds every entry of an
 * index before it lists the first one, and the session can write an index that makes Git hold far more than the file
 * does, so a search refuses such an index.
 */
final class SearchableIndex
{
	/**
	 * How the name of each shared part of a split index starts.
	 */
	private static final String SHARED_INDEX_PREFIX = "sharedindex.";
	/**
	 * The first four bytes of an index, which spell {@code DIRC}.
	 */
	private static final int SIGNATURE = 0x44495243;
	/**
	 * The format version from which an entry can hold a second group of flags.
	 */
	private static final int EXTENDED_FLAGS_VERSION = 3;
	/**
	 * The format version that writes each name as a change to the name of the entry before it.
	 */
	private static final int COMPRESSED_NAMES_VERSION = 4;
	/**
	 * The bytes of an entry ahead of its mode: the times of the file, its device and its inode.
	 */
	private static final int BYTES_BEFORE_MODE = 24;
	/**
	 * The bytes of an entry between its mode and its flags: the owner, the group, the size and the SHA-1 object ID. CAT
	 * refuses a repository with an extension setting, which every other object format needs.
	 */
	private static final int BYTES_BEFORE_FLAGS = 32;
	/**
	 * The bytes of an entry ahead of its name, without the second group of flags.
	 */
	private static final int HEADER_BYTES = 62;
	/**
	 * The bytes of the second group of flags.
	 */
	private static final int EXTENDED_FLAGS_BYTES = 2;
	/**
	 * The flag that says that an entry holds a second group of flags.
	 */
	private static final int EXTENDED_FLAG = 0x4000;
	/**
	 * The bits of the flags that hold the length of the entry's name. All of them set stand for a name at least that
	 * long, which ends at its first NUL byte.
	 */
	private static final int NAME_LENGTH_MASK = 0xFFF;
	/**
	 * The bits of a mode that give the type of what the entry stands for.
	 */
	private static final int TYPE_MASK = 0170000;
	/**
	 * The type of an entry of a sparse index that stands for every file of a folder.
	 */
	private static final int FOLDER_TYPE = 040000;
	/**
	 * The multiple of bytes that an entry of a version 2 or 3 index fills, with at least one NUL byte after its name.
	 */
	private static final int ENTRY_ALIGNMENT = 8;
	/**
	 * The most bytes that the names of one index may take together: far more than the names of a large repository, and
	 * little enough for Git to hold.
	 */
	private static final long MAXIMUM_NAME_BYTES = 256L * 1024 * 1024;

	/**
	 * Requires that no index of the repository stands for a folder's files by one entry, holds more entries than the
	 * search may list, or holds names of more than 256 MiB together.
	 *
	 * @param project        the session's project folder
	 * @param gitFolders     the Git folders that {@link SearchableRepository#findGitFolders} found in the project
	 * @param maximumEntries the most entries that an index may hold
	 * @param deadline       the time by which the search must end
	 * @throws SearchRefusal if an index fails a check or is not an index that CAT can read, or the time ends
	 * @throws IOException   if an index cannot be read
	 */
	static void requirePlainIndexes(Path project, List<String> gitFolders, int maximumEntries, SearchDeadline deadline)
		throws IOException
	{
		for (String gitFolder : gitFolders)
		{
			List<Path> indexes;
			try (Stream<Path> entries = Files.list(project.resolve(gitFolder)))
			{
				indexes = entries.filter(SearchableIndex::isIndex).sorted().toList();
			}
			for (Path index : indexes)
				requirePlainIndex(index, maximumEntries, deadline);
		}
	}

	/**
	 * Indicates whether a file of a Git folder is an index or a shared part of one.
	 *
	 * @param file the file
	 * @return {@code true} if its name is that of an index
	 */
	private static boolean isIndex(Path file)
	{
		String name = file.getFileName().toString();
		return name.equals("index") || name.startsWith(SHARED_INDEX_PREFIX);
	}

	/**
	 * Requires that one index passes the checks, reading it one entry at a time.
	 *
	 * @param index          the index
	 * @param maximumEntries the most entries that it may hold
	 * @param deadline       the time by which the search must end
	 * @throws SearchRefusal if the index fails a check or is not an index that CAT can read, or the time ends
	 * @throws IOException   if the index cannot be read
	 */
	private static void requirePlainIndex(Path index, int maximumEntries, SearchDeadline deadline) throws IOException
	{
		try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(index))))
		{
			int signature = input.readInt();
			int version = input.readInt();
			boolean isReadable = signature == SIGNATURE && version >= 2 && version <= COMPRESSED_NAMES_VERSION;
			if (!isReadable)
				throw refuseMalformed(index);
			long count = Integer.toUnsignedLong(input.readInt());
			if (count > maximumEntries)
			{
				throw new SearchRefusal(index + " holds more than " + maximumEntries +
					" entries, which is the most that CAT searches");
			}

			long nameLength = 0;
			long nameBytes = 0;
			for (long entry = 0; entry < count; ++entry)
			{
				deadline.remaining();
				nameLength = readEntry(input, index, version, nameLength);
				nameBytes += nameLength;
				if (nameBytes > MAXIMUM_NAME_BYTES)
					throw new SearchRefusal(index + " holds names of more than 256 MiB together");
			}
		}
		catch (EOFException _)
		{
			throw refuseMalformed(index);
		}
	}

	/**
	 * Reads past one entry, as Git reads it.
	 *
	 * @param input          the index, at the start of the entry
	 * @param index          the index file
	 * @param version        the index's format version
	 * @param previousLength the length of the name of the entry before this one, or 0 for the first entry
	 * @return the length of the entry's name
	 * @throws SearchRefusal if the entry stands for a folder or is not one that CAT can read
	 * @throws IOException   if the index cannot be read or ends within the entry
	 */
	private static long readEntry(DataInputStream input, Path index, int version, long previousLength)
		throws IOException
	{
		input.skipNBytes(BYTES_BEFORE_MODE);
		int mode = input.readInt();
		input.skipNBytes(BYTES_BEFORE_FLAGS);
		int flags = input.readUnsignedShort();
		int headerBytes = HEADER_BYTES;
		if (version >= EXTENDED_FLAGS_VERSION && (flags & EXTENDED_FLAG) != 0)
		{
			input.skipNBytes(EXTENDED_FLAGS_BYTES);
			headerBytes += EXTENDED_FLAGS_BYTES;
		}
		if ((mode & TYPE_MASK) == FOLDER_TYPE)
		{
			throw new SearchRefusal(index + " is a sparse index: one entry of it stands for all the files of a folder, " +
				"which Git expands when it reads the index");
		}

		int recordedLength = flags & NAME_LENGTH_MASK;
		long keptLength = 0;
		if (version == COMPRESSED_NAMES_VERSION)
		{
			keptLength = previousLength - readRemovedLength(input, index);
			if (keptLength < 0)
				throw refuseMalformed(index);
		}
		long length;
		if (recordedLength == NAME_LENGTH_MASK)
			length = keptLength + skipThroughNul(input);
		else
		{
			length = recordedLength;
			if (length < keptLength)
				throw refuseMalformed(index);
			input.skipNBytes(length - keptLength);
			if (input.readByte() != 0)
				throw refuseMalformed(index);
		}

		if (version < COMPRESSED_NAMES_VERSION)
		{
			long entryBytes = (headerBytes + length + ENTRY_ALIGNMENT) / ENTRY_ALIGNMENT * ENTRY_ALIGNMENT;
			// One NUL byte after the name has been read
			input.skipNBytes(entryBytes - headerBytes - length - 1);
		}
		return length;
	}

	/**
	 * Reads how many bytes of the name before an entry the entry's name does not keep, in Git's variable-width form.
	 *
	 * @param input the index, at the number
	 * @param index the index file
	 * @return the number
	 * @throws SearchRefusal if the number is larger than any name may be
	 * @throws IOException   if the index cannot be read or ends within the number
	 */
	private static long readRemovedLength(DataInputStream input, Path index) throws IOException
	{
		int next = input.readUnsignedByte();
		long value = next & 0x7F;
		while ((next & 0x80) != 0)
		{
			next = input.readUnsignedByte();
			value = ((value + 1) << 7) + (next & 0x7F);
			if (value > MAXIMUM_NAME_BYTES)
				throw refuseMalformed(index);
		}
		return value;
	}

	/**
	 * Reads past a name that ends at its first NUL byte.
	 *
	 * @param input the index, at the name
	 * @return the number of bytes ahead of the NUL byte
	 * @throws IOException if the index cannot be read or ends before a NUL byte
	 */
	private static long skipThroughNul(DataInputStream input) throws IOException
	{
		long length = 0;
		while (input.readByte() != 0)
			++length;
		return length;
	}

	/**
	 * Refuses a file that is not an index as Git writes one.
	 *
	 * @param index the file
	 * @return the refusal
	 */
	private static SearchRefusal refuseMalformed(Path index)
	{
		return new SearchRefusal("CAT cannot read " + index + " as a Git index");
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private SearchableIndex()
	{
	}
}
