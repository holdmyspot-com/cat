package com.holdmyspot.cat.common.release;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

/**
 * Extracts a CAT release archive: a gzip-compressed POSIX tar archive whose entries all lie in one top-level
 * directory. Java has no tar reader, and the archive must be extracted on every release platform, Windows included,
 * without a {@code tar} program.
 * <p>
 * It reads the ustar entries that CAT's release packager writes: directories, regular files and symbolic links, with
 * a PAX extended header holding a name that the ustar header cannot. Because an archive can come from a release that
 * an attacker controls, it refuses an archive, with an {@link IOException} that names the entry, when an entry:
 * <ul>
 *   <li>has an absolute name, or a name that holds a {@code ..} segment, a backslash or a colon, or that lies outside
 *   the top-level directory;</li>
 *   <li>lies below a symbolic link that the archive created, which would let it write where the link points;</li>
 *   <li>names a file or symbolic link that an earlier entry already created;</li>
 *   <li>is a symbolic link whose target is absolute, or resolves outside the top-level directory once the archive is
 *   extracted, following every symbolic link that it passes through, or takes following more than
 *   {@value #MAXIMUM_LINKS} symbolic links in total to resolve, those that the targets of the followed links pass
 *   through included;</li>
 *   <li>is a hard link, which could share a file outside the target directory;</li>
 *   <li>is a symbolic link whose target cannot be checked for where it leads, such as one that looks up a name longer
 *   than the filesystem stores;</li>
 *   <li>has a name, or a symbolic link's target, of more than {@value #MAXIMUM_PATH_BYTES} bytes in UTF-8;</li>
 *   <li>is a character or block device, a FIFO, a contiguous file, a GNU long-name header or any other type than a
 *   directory, a regular file, a symbolic link or a PAX header;</li>
 *   <li>is a regular file or directory whose mode holds the setuid, setgid or sticky bit;</li>
 *   <li>declares a size that would take the total of the regular files' bytes past the byte limit, which it checks
 *   before writing the file's content;</li>
 *   <li>would take the count of entries and folders past the entry limit. Each entry counts once, and so does each
 *   folder that the extractor creates because the name of an entry lies in it. PAX headers do not count.</li>
 * </ul>
 * It also bounds the work of the archive as a whole, refusing it when:
 * <ul>
 *   <li>the headers, contents and padding of all it holds, PAX headers and skipped content included, would take more
 *   decompressed bytes than the byte limit plus 2,048 bytes for each entry of the entry limit, which it checks before
 *   reading or skipping any content;</li>
 *   <li>checking where all of its symbolic links lead would take more than {@value #MAXIMUM_LINKS} lookup steps for
 *   each entry of the entry limit. Each segment of a target that is followed takes one step for each folder level,
 *   below the target directory, at which it is looked up.</li>
 * </ul>
 * It also refuses an archive that is not gzip-compressed, has a damaged header or a malformed number or PAX header, or
 * ends early. Every refusal and every other failure, an {@link Error} such as an exhausted heap included, deletes
 * whatever the extraction wrote, so the target directory is empty again, and nothing is ever written outside the
 * top-level directory.
 * <p>
 * This class is not thread-safe with respect to its target directory: no other process or thread may change the
 * target directory while it is extracted into.
 */
public final class TarGzExtractor
{
	private static final int BLOCK = 512;
	/**
	 * The largest PAX extended header that an archive may hold.
	 */
	private static final int MAXIMUM_PAX_BYTES = 1_048_576;
	/**
	 * The default limit of the total bytes of an archive's regular files: 1 GiB, far above any CAT release.
	 */
	private static final long DEFAULT_MAXIMUM_BYTES = 1L << 30;
	/**
	 * The default limit of an archive's entries, far above any CAT release.
	 */
	private static final int DEFAULT_MAXIMUM_ENTRIES = 100_000;
	/**
	 * The most symbolic links that resolving one link's target follows in total, those that the targets of the followed
	 * links pass through included. It bounds a loop of links, and links that each pass through the next one twice, which
	 * would otherwise double the resolution's time with each link. The value is the number that Linux follows in one
	 * lookup of a path.
	 */
	private static final int MAXIMUM_LINKS = 40;
	/**
	 * The most bytes that an entry's name or a symbolic link's target may have in UTF-8: the longest path that Linux
	 * accepts, whose limit of 4,096 bytes counts the closing NUL byte.
	 */
	private static final int MAXIMUM_PATH_BYTES = 4095;
	/**
	 * The decompressed bytes that the limit of an archive allows each entry beyond the files' own bytes: a header, the
	 * padding of its content, and a PAX header with one block of records for a name that the header cannot hold.
	 */
	private static final long OVERHEAD_BYTES_PER_ENTRY = 4L * BLOCK;
	/**
	 * The setuid, setgid and sticky bits of a POSIX mode.
	 */
	private static final int SPECIAL_MODE_BITS = 07000;
	/**
	 * The permission of each POSIX mode bit, from the owner's read bit down to the others' execute bit.
	 */
	private static final PosixFilePermission[] PERMISSIONS =
	{
		PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE,
		PosixFilePermission.GROUP_READ, PosixFilePermission.GROUP_WRITE, PosixFilePermission.GROUP_EXECUTE,
		PosixFilePermission.OTHERS_READ, PosixFilePermission.OTHERS_WRITE, PosixFilePermission.OTHERS_EXECUTE
	};

	/**
	 * Prevents instantiation.
	 */
	private TarGzExtractor()
	{
	}

	/**
	 * Extracts an archive into an empty directory with a byte limit of 1 GiB and an entry limit of 100,000. The class
	 * description lists every refusal.
	 *
	 * @param archive  the compressed archive
	 * @param target   the empty directory that receives the top-level directory
	 * @param topLevel the name of the top-level directory that holds every entry
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code target} is not an empty directory, or {@code topLevel} is blank
	 * @throws IOException              if the archive is refused or malformed, or a file cannot be read or written;
	 *                                  {@code target} is then empty
	 */
	public static void extract(InputStream archive, Path target, String topLevel) throws IOException
	{
		extract(archive, target, topLevel, DEFAULT_MAXIMUM_BYTES, DEFAULT_MAXIMUM_ENTRIES);
	}

	/**
	 * Extracts an archive into an empty directory. The class description lists every refusal.
	 *
	 * @param archive        the compressed archive
	 * @param target         the empty directory that receives the top-level directory
	 * @param topLevel       the name of the top-level directory that holds every entry
	 * @param maximumBytes   the byte limit: the most bytes that the archive's regular files may hold in total, which
	 *                       also sets the limit of the decompressed bytes
	 * @param maximumEntries the entry limit: the most entries and implied folders that the archive may hold, not
	 *                       counting PAX headers, which also sets the limits of the decompressed bytes and of the
	 *                       lookup steps
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code target} is not an empty directory, {@code topLevel} is blank, or
	 *                                  {@code maximumBytes} or {@code maximumEntries} is not positive
	 * @throws IOException              if the archive is refused or malformed, or a file cannot be read or written;
	 *                                  {@code target} is then empty
	 */
	public static void extract(InputStream archive, Path target, String topLevel, long maximumBytes,
		int maximumEntries) throws IOException
	{
		requireThat(archive, "archive").isNotNull();
		requireThat(target, "target").isDirectory();
		requireThat(topLevel, "topLevel").isNotBlank();
		requireThat(maximumBytes, "maximumBytes").isPositive();
		requireThat(maximumEntries, "maximumEntries").isPositive();
		requireThat(children(target), "children(target)").isEmpty();

		Path root = target.toAbsolutePath().normalize();
		try (Rollback rollback = new Rollback(root))
		{
			extractEntries(new GZIPInputStream(archive), root, root.resolve(topLevel), maximumBytes, maximumEntries);
			rollback.keep();
		}
	}

	/**
	 * Returns the files and directories directly in a directory.
	 *
	 * @param directory the directory
	 * @return the paths
	 * @throws IOException if the directory cannot be listed
	 */
	private static List<Path> children(Path directory) throws IOException
	{
		try (Stream<Path> paths = Files.list(directory))
		{
			return paths.toList();
		}
	}

	/**
	 * Extracts an archive's entries, refusing each hostile entry before writing it.
	 *
	 * @param in             the uncompressed archive
	 * @param root           the extraction directory
	 * @param top            the top-level directory
	 * @param maximumBytes   the byte limit
	 * @param maximumEntries the entry limit
	 * @throws IOException if the archive is refused or malformed, or a file cannot be read or written
	 */
	private static void extractEntries(InputStream in, Path root, Path top, long maximumBytes, int maximumEntries)
		throws IOException
	{
		byte[] header = new byte[BLOCK];
		Map<String, String> extended = Map.of();
		Map<Path, String> links = new LinkedHashMap<>();
		Entries entries = new Entries(root, maximumEntries);
		long maximumDecompressedBytes = maximumDecompressedBytes(maximumBytes, maximumEntries);
		long remainingDecompressedBytes = maximumDecompressedBytes;
		long remainingBytes = maximumBytes;
		while (true)
		{
			readFully(in, header);
			if (isZero(header))
				break;
			verifyChecksum(header);
			char type = (char) header[156];
			long size = number(header, 124, 12);
			// Charged before the content is read or skipped, because skipping it decompresses it too
			remainingDecompressedBytes -= BLOCK + size + padding(size);
			if (remainingDecompressedBytes < 0)
			{
				throw new IOException("The archive holds more than " + maximumDecompressedBytes + " bytes once " +
					"decompressed, the limit, counting its headers, contents and padding, at the header of " +
					entryName(header));
			}
			if (type == 'x')
			{
				extended = paxRecords(in, size);
				continue;
			}
			if (type == 'g')
			{
				skip(in, size);
				continue;
			}
			String name = extended.getOrDefault("path", entryName(header));
			if (name.getBytes(UTF_8).length > MAXIMUM_PATH_BYTES)
			{
				throw new IOException("The archive entry's name has more than " + MAXIMUM_PATH_BYTES + " bytes in " +
					"UTF-8, the limit: " + name.substring(0, 100) + "...");
			}
			String link = extended.getOrDefault("linkpath", text(header, 157, 100));
			extended = Map.of();
			Path path = resolveEntry(root, top, name);
			entries.add(path, name);
			switch (type)
			{
				case '5' ->
				{
					requireOrdinaryMode(header, name);
					entries.createFolder(path, name);
					skip(in, size);
				}
				case '0', '\0' ->
				{
					requireOrdinaryMode(header, name);
					if (size > remainingBytes)
					{
						throw new IOException("The archive's regular files hold more than " + maximumBytes +
							" bytes, the limit: the entry " + name + " declares " + size + " bytes, and " +
							remainingBytes + " bytes remain");
					}
					remainingBytes -= size;
					try (OutputStream out = Files.newOutputStream(path))
					{
						copy(in, out, size);
					}
					skip(in, padding(size));
					PortableFiles.setMode(path, permissions((int) number(header, 100, 8)));
				}
				case '2' ->
				{
					createLink(top, path, name, link);
					links.put(path, name);
					skip(in, size);
				}
				case '1' -> throw new IOException("The archive holds a hard link, which is not supported: " + name);
				default -> throw new IOException("Unsupported archive entry type '" + type + "': " + name);
			}
		}
		requireLinksInside(root, top, links, MAXIMUM_LINKS * (long) maximumEntries);
	}

	/**
	 * Returns the most bytes that an archive may hold once decompressed, its headers, contents and padding included.
	 *
	 * @param maximumBytes   the byte limit
	 * @param maximumEntries the entry limit
	 * @return the limit, or {@link Long#MAX_VALUE} if it is larger than that
	 */
	private static long maximumDecompressedBytes(long maximumBytes, int maximumEntries)
	{
		long overhead = OVERHEAD_BYTES_PER_ENTRY * maximumEntries;
		if (maximumBytes > Long.MAX_VALUE - overhead)
			return Long.MAX_VALUE;
		return maximumBytes + overhead;
	}

	/**
	 * Creates an entry's symbolic link after checking that its target is not too long and does not point outside the
	 * archive as written.
	 *
	 * @param top    the top-level directory
	 * @param path   the link, in an existing folder
	 * @param name   the entry's name
	 * @param target the link's target
	 * @throws IOException if the target is refused or the link cannot be created
	 */
	private static void createLink(Path top, Path path, String name, String target) throws IOException
	{
		if (target.getBytes(UTF_8).length > MAXIMUM_PATH_BYTES)
		{
			throw new IOException("The symbolic link " + name + " has a target of more than " + MAXIMUM_PATH_BYTES +
				" bytes in UTF-8, the limit");
		}
		Path resolved = path.getParent().resolve(target).normalize();
		if (!resolved.startsWith(top) || Path.of(target).isAbsolute())
			throw new IOException("The symbolic link " + name + " points outside the archive: " + target);
		Files.createSymbolicLink(path, Path.of(target));
	}

	/**
	 * Refuses a link that leads outside the top-level directory. A link's target can pass through links that later
	 * entries create, so only the finished tree shows where it leads.
	 *
	 * @param root         the extraction directory
	 * @param top          the top-level directory
	 * @param links        each link's entry name by its path, in the order of the entries
	 * @param maximumSteps the most lookup steps that checking all of the links may take
	 * @throws IOException if a link is refused or cannot be checked
	 */
	private static void requireLinksInside(Path root, Path top, Map<Path, String> links, long maximumSteps)
		throws IOException
	{
		LookupSteps steps = new LookupSteps(root, maximumSteps);
		for (Map.Entry<Path, String> entry : links.entrySet())
		{
			Path linkPath = entry.getKey();
			follow(top, linkPath.getParent(), Files.readSymbolicLink(linkPath), entry.getValue(), new LinkCount(),
				steps);
		}
	}

	/**
	 * Refuses a regular file or directory whose mode holds the setuid, setgid or sticky bit.
	 *
	 * @param header the entry's header
	 * @param name   the entry's name
	 * @throws IOException if the mode holds one of those bits or is malformed
	 */
	private static void requireOrdinaryMode(byte[] header, String name) throws IOException
	{
		long mode = number(header, 100, 8);
		if ((mode & SPECIAL_MODE_BITS) != 0)
		{
			throw new IOException("The archive entry has the setuid, setgid or sticky bit in its mode " +
				Long.toOctalString(mode) + ": " + name);
		}
	}

	/**
	 * Returns where a symbolic link's target leads from a directory in the extracted tree, following every symbolic
	 * link that it passes through. A segment that names nothing is taken as it is written.
	 *
	 * @param top       the top-level directory
	 * @param directory the directory that the target is relative to, inside {@code top}
	 * @param target    the link's target
	 * @param name      the archive entry of the link being checked
	 * @param linkCount counts the links that the resolution follows, shared by every call that resolves the target of
	 *                  the link being checked
	 * @param steps     counts the lookup steps, shared by every link of the archive
	 * @return the path that the target leads to
	 * @throws IOException if the target leads outside {@code top}, the resolution follows more than
	 *                     {@value #MAXIMUM_LINKS} links in total or takes the archive past its lookup steps, or a name
	 *                     or link cannot be looked up
	 */
	private static Path follow(Path top, Path directory, Path target, String name, LinkCount linkCount,
		LookupSteps steps) throws IOException
	{
		Path current = directory;
		for (Path segment : target)
		{
			String text = segment.toString();
			steps.add(current, name);
			if (text.equals("."))
				continue;
			if (text.equals(".."))
				current = current.getParent();
			else
			{
				Path next = current.resolve(text);
				if (isLink(next, name))
				{
					linkCount.add(name);
					current = follow(top, current, Files.readSymbolicLink(next), name, linkCount, steps);
				}
				else
					current = next;
			}
			if (current == null || !current.startsWith(top))
				throw new IOException("The symbolic link " + name + " points outside the archive: " + target);
		}
		return current;
	}

	/**
	 * Indicates whether a path that a link's target passes through is a symbolic link. A check that fails does not show
	 * that it is none, so only a path that names nothing counts as no link.
	 *
	 * @param path the path
	 * @param name the archive entry of the link being checked
	 * @return {@code true} if the path is a symbolic link
	 * @throws IOException if the path cannot be checked
	 */
	private static boolean isLink(Path path, String name) throws IOException
	{
		try
		{
			return Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS).isSymbolicLink();
		}
		catch (NoSuchFileException _)
		{
			return false;
		}
		catch (IOException e)
		{
			throw new IOException("Cannot check where the symbolic link " + name + " leads", e);
		}
	}

	/**
	 * Returns an entry's local path after checking that its name lies in the top-level directory.
	 *
	 * @param root the extraction directory
	 * @param top  the top-level directory
	 * @param name the entry's name
	 * @return the path
	 * @throws IOException if the name is absolute or lies outside {@code top}
	 */
	private static Path resolveEntry(Path root, Path top, String name) throws IOException
	{
		String relative = name;
		while (relative.endsWith("/"))
			relative = relative.substring(0, relative.length() - 1);
		boolean traverses = false;
		for (String segment : relative.split("/"))
		{
			if (segment.equals(".."))
				traverses = true;
		}
		if (traverses || relative.startsWith("/") || relative.contains("\\") || relative.contains(":"))
			throw new IOException("The archive entry lies outside the archive's directory: " + name);
		Path path = root.resolve(relative).normalize();
		if (!path.startsWith(top))
			throw new IOException("The archive entry lies outside the archive's directory: " + name);
		return path;
	}

	/**
	 * Returns a ustar header's entry name, joining its prefix and name fields.
	 *
	 * @param header the header
	 * @return the name
	 */
	private static String entryName(byte[] header)
	{
		String name = text(header, 0, 100);
		String prefix = text(header, 345, 155);
		if (prefix.isEmpty())
			return name;
		return prefix + "/" + name;
	}

	/**
	 * Reads a PAX extended header's records.
	 *
	 * @param in   the uncompressed archive
	 * @param size the header's size in bytes
	 * @return each record's value by its keyword
	 * @throws IOException if the header is malformed or too large
	 */
	private static Map<String, String> paxRecords(InputStream in, long size) throws IOException
	{
		if (size > MAXIMUM_PAX_BYTES)
			throw new IOException("The archive's PAX extended header is too large: " + size + " bytes");
		byte[] content = new byte[(int) size];
		readFully(in, content);
		skip(in, padding(size));
		Map<String, String> records = new HashMap<>();
		int offset = 0;
		while (offset < content.length)
		{
			int space = offset;
			while (space < content.length && content[space] != ' ')
				++space;
			int length;
			try
			{
				length = Integer.parseInt(new String(content, offset, space - offset, UTF_8));
			}
			catch (NumberFormatException e)
			{
				throw new IOException("Malformed PAX extended header", e);
			}
			if (length <= space - offset || length > content.length - offset || content[offset + length - 1] != '\n')
				throw new IOException("Malformed PAX extended header");
			String record = new String(content, space + 1, offset + length - space - 2, UTF_8);
			int equals = record.indexOf('=');
			if (equals == -1)
				throw new IOException("Malformed PAX extended header record: " + record);
			records.put(record.substring(0, equals), record.substring(equals + 1));
			offset += length;
		}
		return records;
	}

	/**
	 * Verifies a header's checksum.
	 *
	 * @param header the header
	 * @throws IOException if the checksum does not match
	 */
	private static void verifyChecksum(byte[] header) throws IOException
	{
		long expected = number(header, 148, 8);
		long actual = 0;
		for (int i = 0; i < BLOCK; ++i)
		{
			if (i >= 148 && i < 156)
				actual += ' ';
			else
				actual += header[i] & 0xFF;
		}
		if (actual != expected)
			throw new IOException("The archive holds a damaged entry header");
	}

	/**
	 * Returns a NUL-terminated text field.
	 *
	 * @param header the header
	 * @param offset the field's offset
	 * @param length the field's length
	 * @return the text
	 */
	private static String text(byte[] header, int offset, int length)
	{
		int end = offset;
		while (end < offset + length && header[end] != 0)
			++end;
		return new String(header, offset, end - offset, UTF_8);
	}

	/**
	 * Returns an octal number field.
	 *
	 * @param header the header
	 * @param offset the field's offset
	 * @param length the field's length
	 * @return the number
	 * @throws IOException if the field is not an octal number
	 */
	private static long number(byte[] header, int offset, int length) throws IOException
	{
		String digits = text(header, offset, length).strip();
		if (digits.isEmpty())
			return 0;
		try
		{
			long value = Long.parseLong(digits, 8);
			if (value < 0)
				throw new IOException("The archive holds a negative number: " + digits);
			return value;
		}
		catch (NumberFormatException e)
		{
			throw new IOException("The archive holds a malformed number: " + digits, e);
		}
	}

	/**
	 * Returns the permissions of POSIX mode bits.
	 *
	 * @param mode the mode bits
	 * @return the permissions
	 */
	private static Set<PosixFilePermission> permissions(int mode)
	{
		Set<PosixFilePermission> permissions = EnumSet.noneOf(PosixFilePermission.class);
		for (int i = 0; i < PERMISSIONS.length; ++i)
		{
			if ((mode & (0400 >> i)) != 0)
				permissions.add(PERMISSIONS[i]);
		}
		return permissions;
	}

	/**
	 * Returns whether a block holds only zero bytes, which marks the archive's end.
	 *
	 * @param block the block
	 * @return {@code true} if every byte is zero
	 */
	private static boolean isZero(byte[] block)
	{
		for (byte value : block)
		{
			if (value != 0)
				return false;
		}
		return true;
	}

	/**
	 * Returns the number of padding bytes that follow an entry's content.
	 *
	 * @param size the content's size
	 * @return the bytes up to the next block boundary
	 */
	private static long padding(long size)
	{
		long remainder = size % BLOCK;
		if (remainder == 0)
			return 0;
		return BLOCK - remainder;
	}

	/**
	 * Fills a buffer from a stream.
	 *
	 * @param in     the stream
	 * @param buffer the buffer
	 * @throws IOException if the stream ends first
	 */
	private static void readFully(InputStream in, byte[] buffer) throws IOException
	{
		int read = in.readNBytes(buffer, 0, buffer.length);
		if (read != buffer.length)
			throw new EOFException("The archive ends part way through an entry");
	}

	/**
	 * Copies bytes from a stream.
	 *
	 * @param in    the stream
	 * @param out   the destination
	 * @param count the number of bytes
	 * @throws IOException if the stream ends first or the destination cannot be written
	 */
	private static void copy(InputStream in, OutputStream out, long count) throws IOException
	{
		byte[] buffer = new byte[64 * 1024];
		long remaining = count;
		while (remaining > 0)
		{
			int read = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
			if (read == -1)
				throw new EOFException("The archive ends part way through an entry");
			out.write(buffer, 0, read);
			remaining -= read;
		}
	}

	/**
	 * Skips bytes of a stream.
	 *
	 * @param in    the stream
	 * @param count the number of bytes
	 * @throws IOException if the stream ends first
	 */
	private static void skip(InputStream in, long count) throws IOException
	{
		in.skipNBytes(count);
	}

	/**
	 * Empties the extraction directory when it closes, unless the extraction was kept, so that no failure, an
	 * {@link Error} included, leaves an extracted file.
	 */
	private static final class Rollback implements AutoCloseable
	{
		private final Path root;
		private boolean kept;

		/**
		 * Creates a rollback of an extraction.
		 *
		 * @param root the extraction directory, empty before the extraction
		 */
		Rollback(Path root)
		{
			this.root = root;
		}

		/**
		 * Keeps what was extracted.
		 */
		void keep()
		{
			kept = true;
		}

		@Override
		public void close() throws IOException
		{
			if (!kept)
				TemporaryDirectories.deleteContents(root);
		}
	}

	/**
	 * The entries of an archive and the folders that their names imply, counted against the entry limit. It creates
	 * every folder of the extraction, so that no folder is created below a symbolic link.
	 */
	private static final class Entries
	{
		private final int maximum;
		/**
		 * The extraction directory and the folders in it that exist and are no symbolic links. It holds the parent of
		 * each of them but the extraction directory.
		 */
		private final Set<Path> folders = new HashSet<>();
		/**
		 * The entries and implied folders counted so far.
		 */
		private long count;

		/**
		 * Creates the count of one extraction.
		 *
		 * @param root    the extraction directory
		 * @param maximum the entry limit
		 */
		Entries(Path root, int maximum)
		{
			this.maximum = maximum;
			folders.add(root);
		}

		/**
		 * Counts an entry and the folders above it that do not exist, and creates those folders.
		 *
		 * @param path the entry's path, in the extraction directory
		 * @param name the entry's name
		 * @throws IOException if the count passes the entry limit, the entry lies below a symbolic link or names an
		 *                     existing file or link, or a folder cannot be created
		 */
		void add(Path path, String name) throws IOException
		{
			Deque<Path> missing = new ArrayDeque<>();
			for (Path folder = path.getParent(); !folders.contains(folder); folder = folder.getParent())
				missing.push(folder);
			count += 1 + missing.size();
			if (count > maximum)
			{
				throw new IOException("The archive holds more than " + maximum + " entries, the limit, counting the " +
					"folders that entry names imply, at the entry " + name);
			}
			while (!missing.isEmpty())
				createFolder(missing.pop(), name);
			if (Files.exists(path, NOFOLLOW_LINKS) && !Files.isDirectory(path, NOFOLLOW_LINKS))
				throw new IOException("The archive holds the entry twice: " + name);
		}

		/**
		 * Creates a folder whose parent this object holds, or accepts the directory that is already there, such as one
		 * whose name differs only in letter case on a filesystem that ignores case.
		 *
		 * @param folder the folder
		 * @param name   the name of the entry that needs the folder
		 * @throws IOException if a symbolic link or a file is there, or the folder cannot be created
		 */
		void createFolder(Path folder, String name) throws IOException
		{
			try
			{
				Files.createDirectory(folder);
			}
			catch (FileAlreadyExistsException e)
			{
				// Creating anything below a symbolic link would write where the link points
				if (Files.isSymbolicLink(folder))
					throw new IOException("The archive entry lies below a symbolic link: " + name, e);
				if (!Files.isDirectory(folder, NOFOLLOW_LINKS))
					throw e;
			}
			folders.add(folder);
		}
	}

	/**
	 * The lookup steps that checking the archive's symbolic links has taken, which may not pass their limit. A lookup
	 * costs the operating system time in proportion to the depth of the path, so each takes one step per folder level.
	 */
	private static final class LookupSteps
	{
		private final int rootNames;
		private final long maximum;
		/**
		 * The steps taken so far by every link.
		 */
		private long taken;

		/**
		 * Creates the count of one extraction.
		 *
		 * @param root    the extraction directory, below which folder levels count
		 * @param maximum the most steps that checking all of the links may take
		 */
		LookupSteps(Path root, long maximum)
		{
			this.rootNames = root.getNameCount();
			this.maximum = maximum;
		}

		/**
		 * Counts the lookup of one segment of a target.
		 *
		 * @param directory the directory that the segment is looked up in, below the extraction directory
		 * @param name      the archive entry of the link being checked
		 * @throws IOException if the steps would pass the limit
		 */
		void add(Path directory, String name) throws IOException
		{
			taken += directory.getNameCount() - rootNames + 1;
			if (taken > maximum)
			{
				throw new IOException("Checking where the archive's symbolic links lead takes more than " + maximum +
					" steps, the limit, at the link " + name);
			}
		}
	}

	/**
	 * The number of symbolic links that resolving one link's target has followed, which may not pass
	 * {@value #MAXIMUM_LINKS}.
	 */
	private static final class LinkCount
	{
		/**
		 * The links followed so far, in the target and in the targets of the followed links.
		 */
		private int followed;

		/**
		 * Counts one more link that the resolution follows.
		 *
		 * @param name the archive entry of the link being checked
		 * @throws IOException if the resolution has already followed {@value #MAXIMUM_LINKS} links
		 */
		void add(String name) throws IOException
		{
			if (followed == MAXIMUM_LINKS)
			{
				throw new IOException("The symbolic link " + name + " passes through more than " + MAXIMUM_LINKS +
					" symbolic links");
			}
			followed += 1;
		}
	}
}
