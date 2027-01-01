package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.that;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

import com.holdmyspot.cat.common.runner.policy.RealPaths;
import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Creates folders and writes files below a project folder without writing through a link. A session that runs in a
 * sandbox can put a link anywhere below its project, and code outside the sandbox that followed it would write a file
 * that the session may not write.
 * <p>
 * The project folder may itself be reached through a link. Each part below it must be a real folder, and
 * {@link RealPaths#isPassedLink(Path)} decides what a link is. A link in place of {@code .cat} or
 * {@code .cat/sessions} is refused with {@link LinkedSessionFolderException}. Any other link where a folder or a
 * file belongs is removed, what it leads to stays unchanged, and {@link #removedLinks()} names it. A write creates a
 * new file and moves it over the target, so a target that is a second name of another file is replaced without being
 * written to, and a process that reads the target sees its previous or new content, never part of it.
 * <p>
 * On Linux and macOS, files are created and moved relative to the folders that were checked, so a folder that another
 * process swaps for a link after the check receives nothing. A swap while a folder is being created can leave an empty
 * folder where the link leads.
 * <p>
 * On Windows, a file is created empty by its path, the path is checked, and only then is the content written. A process
 * that swaps a folder for a link and back more than once, at the moments between those steps, can still receive content
 * where the link leads.
 */
public final class LinkFreeFolder
{
	/**
	 * The folder, relative to a project, that holds the directory of every session. A link in place of one of its parts
	 * is refused rather than removed, because removing it would change where other sessions keep their files.
	 */
	private static final Path SESSIONS_FOLDER = Path.of(SessionDirectory.ROOT);
	private final Path projectRoot;
	private final FileReplacer replacer;
	private final List<Path> removedLinks = new ArrayList<>();

	/**
	 * Creates the access to a project's files.
	 *
	 * @param projectRoot the project folder
	 * @param waiting     how a write waits between its attempts to replace a file that another process holds open
	 * @throws NullPointerException if any argument is null
	 */
	public LinkFreeFolder(Path projectRoot, Waiting waiting)
	{
		requireThat(projectRoot, "projectRoot").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		this.projectRoot = projectRoot.toAbsolutePath().normalize();
		this.replacer = FileReplacer.retrying(waiting);
	}

	/**
	 * Returns the links that the operations of this instance removed.
	 *
	 * @return the absolute paths at which a link was, below the project folder as the constructor received it
	 */
	public List<Path> removedLinks()
	{
		return List.copyOf(removedLinks);
	}

	/**
	 * Creates a folder and the folders above it that are missing.
	 *
	 * @param folder a folder below the project
	 * @throws NullPointerException         if {@code folder} is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if the folder cannot be created
	 */
	public void createFolder(Path folder) throws IOException
	{
		requireThat(folder, "folder").isNotNull();
		openCreating(folder).close();
	}

	/**
	 * Writes a file, replacing the file or the link at its path, and creates the folders above it that are missing.
	 *
	 * @param file    a file below the project
	 * @param content the file's content
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if the file cannot be written
	 */
	public void write(Path file, byte[] content) throws IOException
	{
		write(file, content, () -> {}, () -> {});
	}

	/**
	 * Writes a file as {@link #write(Path, byte[])} does, running one action between the check of the folders that hold
	 * it and the write, and another between the creation of the empty file and the check of it.
	 *
	 * @param file        a file below the project
	 * @param content     the file's content
	 * @param afterCheck  the action that runs after the folders are checked
	 * @param afterCreate the action that runs after the empty file is created
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if the file cannot be written
	 */
	void write(Path file, byte[] content, Runnable afterCheck, Runnable afterCreate) throws IOException
	{
		requireThat(file, "file").isNotNull();
		requireThat(content, "content").isNotNull();
		requireThat(afterCheck, "afterCheck").isNotNull();
		requireThat(afterCreate, "afterCreate").isNotNull();
		try (Folder folder = openCreating(file.getParent()))
		{
			Path name = file.getFileName();
			removeIfLink(folder, name, file);
			afterCheck.run();
			replace(folder, name, content, afterCreate);
		}
	}

	/**
	 * Writes a file unless one exists, which stays as it is, and creates the folders above it that are missing. A link
	 * at the file's path is removed and does not count as a file. Processes that create the same file at the same time
	 * leave one complete file.
	 *
	 * @param file    a file below the project
	 * @param content the file's content
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if the file cannot be written
	 */
	public void createIfMissing(Path file, byte[] content) throws IOException
	{
		requireThat(file, "file").isNotNull();
		requireThat(content, "content").isNotNull();
		try (Folder folder = openCreating(file.getParent()))
		{
			Path name = file.getFileName();
			removeIfLink(folder, name, file);
			if (folder.attributes(name).isPresent())
				return;
			Path partial = partialName(folder);
			try
			{
				try (SeekableByteChannel channel = folder.create(partial))
				{
					folder.requireNoLink(partial);
					writeAll(channel, content);
				}
				link(folder, partial, name);
			}
			finally
			{
				folder.deleteIfExists(partial);
			}
		}
	}

	/**
	 * Writes a file as {@link #write(Path, byte[])} does, unless it is a regular file that already has the content.
	 *
	 * @param file    a file below the project
	 * @param content the file's content
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if the file cannot be read or written
	 */
	void writeIfDifferent(Path file, byte[] content) throws IOException
	{
		requireThat(file, "file").isNotNull();
		requireThat(content, "content").isNotNull();
		try (Folder folder = openCreating(file.getParent()))
		{
			Path name = file.getFileName();
			removeIfLink(folder, name, file);
			if (!holds(folder, name, content))
				replace(folder, name, content, () -> {});
		}
	}

	/**
	 * Opens a folder, creating it and the folders above it that are missing. Each part below the project folder is
	 * opened relative to the folder that holds it.
	 *
	 * @param folder the project folder or a folder below it
	 * @return the open folder
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if a part is not a folder or cannot be created or opened
	 */
	private Folder openCreating(Path folder) throws IOException
	{
		Path normalized = folder.toAbsolutePath().normalize();
		assert that(normalized.startsWith(projectRoot), "isInProject").isTrue().elseThrow();
		if (normalized.equals(projectRoot))
			return openProject();
		try (Folder parent = openCreating(normalized.getParent()))
		{
			return openChild(parent, normalized);
		}
	}

	/**
	 * Opens the project folder, which may be reached through a link.
	 *
	 * @return the open folder
	 * @throws IOException if the folder cannot be opened
	 */
	private Folder openProject() throws IOException
	{
		Path realRoot = projectRoot.toRealPath();
		return hold(realRoot, Files.newDirectoryStream(realRoot));
	}

	/**
	 * Takes ownership of a folder's stream. The stream stays open in the returned folder if the folder's entries can be
	 * reached relative to it, and is closed otherwise.
	 *
	 * @param path    the folder's path, which passes no link
	 * @param entries the folder's stream
	 * @return the open folder
	 * @throws IOException if the stream cannot be closed
	 */
	private Folder hold(Path path, DirectoryStream<Path> entries) throws IOException
	{
		if (entries instanceof SecureDirectoryStream<Path> secure)
			return new OpenFolder(path, secure);
		entries.close();
		return new PathFolder(path, path, replacer);
	}

	/**
	 * Opens one part of a path, creating it if it is missing.
	 *
	 * @param parent the folder that holds the part
	 * @param named  the part's path below the project folder as the constructor received it
	 * @return the open folder
	 * @throws LinkedSessionFolderException if a link stands at the part and the part is {@code .cat} or
	 *                                      {@code .cat/sessions}
	 * @throws IOException                  if the part is not a folder or cannot be created or opened
	 */
	private Folder openChild(Folder parent, Path named) throws IOException
	{
		Path name = named.getFileName();
		if (SESSIONS_FOLDER.startsWith(projectRoot.relativize(named)) && isLink(parent, name))
			throw new LinkedSessionFolderException(named);
		removeIfLink(parent, name, named);
		Optional<BasicFileAttributes> found = parent.attributes(name);
		if (found.isEmpty())
		{
			try
			{
				Files.createDirectory(parent.path().resolve(name));
			}
			catch (FileAlreadyExistsException _)
			{
				// Another process created it, and opening it checks what it is
			}
		}
		// Checked before it is opened, because opening a named pipe blocks until another process opens it. The exception
		// is the one that Files.createDirectories throws when something else stands where a folder belongs
		else if (!found.get().isDirectory())
			throw new FileAlreadyExistsException(named.toString(), null, "is not a folder");
		return parent.open(name);
	}

	/**
	 * Indicates whether an entry is a link.
	 *
	 * @param folder the folder that holds the entry
	 * @param name   the entry's name
	 * @return {@code true} if the entry is a link; {@code false} if it is no link or does not exist
	 * @throws IOException if the entry cannot be read
	 */
	private static boolean isLink(Folder folder, Path name) throws IOException
	{
		Optional<BasicFileAttributes> found = folder.attributes(name);
		if (found.isEmpty())
			return false;
		BasicFileAttributes entry = found.get();
		// A named pipe and a folder of a cloud storage provider are also "other"; only one that leads elsewhere is a link
		return entry.isSymbolicLink() || (entry.isOther() && RealPaths.isPassedLink(folder.path().resolve(name)));
	}

	/**
	 * Removes an entry that is a link, leaving what it leads to unchanged.
	 *
	 * @param folder the folder that holds the entry
	 * @param name   the entry's name
	 * @param named  the entry's path below the project folder as the constructor received it
	 * @throws IOException if the entry cannot be read or removed
	 */
	private void removeIfLink(Folder folder, Path name, Path named) throws IOException
	{
		if (!isLink(folder, name))
			return;
		folder.deleteIfExists(name);
		removedLinks.add(named);
	}

	/**
	 * Replaces an entry of a folder with a new file.
	 *
	 * @param folder      the folder
	 * @param name        the entry's name
	 * @param content     the file's content
	 * @param afterCreate runs after the empty file is created
	 * @throws IOException if the file cannot be written
	 */
	private static void replace(Folder folder, Path name, byte[] content, Runnable afterCreate) throws IOException
	{
		Path partial = partialName(folder);
		try
		{
			try (SeekableByteChannel channel = folder.create(partial))
			{
				afterCreate.run();
				// Checked while the empty file is open and before it holds anything
				folder.requireNoLink(partial);
				writeAll(channel, content);
				folder.move(partial, name);
			}
		}
		finally
		{
			folder.deleteIfExists(partial);
		}
	}

	/**
	 * Returns a name for a file that is not complete yet.
	 *
	 * @param folder the folder that is to hold the file
	 * @return a name, of the folder's file system, that no other file has
	 */
	private static Path partialName(Folder folder)
	{
		// A project on another file system, such as a ZIP file, takes no name of the default one
		return folder.path().getFileSystem().getPath("cat-" + UUID.randomUUID() + ".tmp");
	}

	/**
	 * Writes all of a content to a channel.
	 *
	 * @param channel the channel
	 * @param content the content
	 * @throws IOException if the content cannot be written
	 */
	private static void writeAll(SeekableByteChannel channel, byte[] content) throws IOException
	{
		ByteBuffer buffer = ByteBuffer.wrap(content);
		while (buffer.hasRemaining())
			channel.write(buffer);
	}

	/**
	 * Gives a complete file its name unless a file has that name.
	 *
	 * @param folder  the folder that holds the file
	 * @param partial the file's current name
	 * @param name    the name to give the file
	 * @throws IOException if the file cannot be named
	 */
	private static void link(Folder folder, Path partial, Path name) throws IOException
	{
		Path source = folder.path().resolve(partial);
		Path target = folder.path().resolve(name);
		try
		{
			try
			{
				// Unlike a move, a link fails when the file exists, so another process's file is never replaced
				Files.createLink(target, source);
			}
			catch (UnsupportedOperationException _)
			{
				Files.move(source, target);
			}
		}
		catch (FileAlreadyExistsException _)
		{
			// Another process created the file first
		}
	}

	/**
	 * Indicates whether an entry is a regular file with a content.
	 *
	 * @param folder  the folder that holds the entry
	 * @param name    the entry's name
	 * @param content the content
	 * @return {@code true} if the entry is a regular file that holds {@code content}
	 * @throws IOException if the file cannot be read
	 */
	private static boolean holds(Folder folder, Path name, byte[] content) throws IOException
	{
		Optional<BasicFileAttributes> found = folder.attributes(name);
		// Only a regular file is read, because opening a named pipe blocks until another process opens it
		if (found.isEmpty() || !found.get().isRegularFile() || found.get().size() != content.length)
			return false;
		try (SeekableByteChannel channel = folder.read(name))
		{
			return Arrays.equals(Channels.newInputStream(channel).readNBytes(content.length), content);
		}
	}

	/**
	 * A folder that was checked to be reached through no link below the project.
	 */
	private sealed interface Folder extends Closeable
	{
		/**
		 * Returns the folder's path.
		 *
		 * @return the absolute path, which passes no link below the project when the folder is opened
		 */
		Path path();

		/**
		 * Returns the attributes of an entry, without following a link.
		 *
		 * @param name the entry's name
		 * @return the attributes, or empty if the entry does not exist
		 * @throws IOException if the attributes cannot be read
		 */
		Optional<BasicFileAttributes> attributes(Path name) throws IOException;

		/**
		 * Opens a folder of this folder, unless it is a link.
		 *
		 * @param name the folder's name
		 * @return the open folder
		 * @throws IOException if the entry is no folder or cannot be opened
		 */
		Folder open(Path name) throws IOException;

		/**
		 * Creates a file that does not exist and opens it for writing.
		 *
		 * @param name the file's name
		 * @return the open file
		 * @throws IOException if the file exists or cannot be created
		 */
		SeekableByteChannel create(Path name) throws IOException;

		/**
		 * Opens a file for reading, unless it is a link.
		 *
		 * @param name the file's name
		 * @return the open file
		 * @throws IOException if the file cannot be opened
		 */
		SeekableByteChannel read(Path name) throws IOException;

		/**
		 * Checks that an entry that was just created was not created through a link.
		 *
		 * @param name the entry's name
		 * @throws IOException if the entry's path passes a link below the project, or no entry is at the path
		 */
		void requireNoLink(Path name) throws IOException;

		/**
		 * Gives a file of this folder another name in it, atomically replacing the file that has the name.
		 *
		 * @param source the file's name
		 * @param target the name to give it
		 * @throws IOException if the file cannot be moved
		 */
		void move(Path source, Path target) throws IOException;

		/**
		 * Deletes a file or a link of this folder.
		 *
		 * @param name the entry's name, which may be missing
		 * @throws IOException if the entry cannot be deleted
		 */
		void deleteIfExists(Path name) throws IOException;
	}

	/**
	 * A folder held open, whose entries are reached relative to it, whatever its path leads to afterwards.
	 *
	 * @param path   the path at which the folder was opened
	 * @param stream the open folder
	 */
	private record OpenFolder(Path path, SecureDirectoryStream<Path> stream) implements Folder
	{
		@Override
		public Optional<BasicFileAttributes> attributes(Path name) throws IOException
		{
			try
			{
				return Optional.of(stream.getFileAttributeView(name, BasicFileAttributeView.class, NOFOLLOW_LINKS).
					readAttributes());
			}
			catch (NoSuchFileException _)
			{
				return Optional.empty();
			}
		}

		@Override
		public Folder open(Path name) throws IOException
		{
			return new OpenFolder(path.resolve(name), stream.newDirectoryStream(name, NOFOLLOW_LINKS));
		}

		@Override
		public SeekableByteChannel create(Path name) throws IOException
		{
			return stream.newByteChannel(name, Set.of(CREATE_NEW, WRITE));
		}

		@Override
		public SeekableByteChannel read(Path name) throws IOException
		{
			return stream.newByteChannel(name, Set.of(READ, NOFOLLOW_LINKS));
		}

		@Override
		public void requireNoLink(Path name)
		{
			// The file was created relative to the open folder, so no path was resolved
		}

		@Override
		public void move(Path source, Path target) throws IOException
		{
			stream.move(source, stream, target);
		}

		@Override
		public void deleteIfExists(Path name) throws IOException
		{
			try
			{
				stream.deleteFile(name);
			}
			catch (NoSuchFileException _)
			{
				// It was moved or deleted
			}
		}

		@Override
		public void close() throws IOException
		{
			stream.close();
		}
	}

	/**
	 * A folder whose entries are reached by path, on a platform that cannot reach them relative to an open folder.
	 *
	 * @param projectRoot the project folder
	 * @param path        the folder's path, the project folder or a folder below it
	 * @param replacer    replaces a file
	 */
	private record PathFolder(Path projectRoot, Path path, FileReplacer replacer) implements Folder
	{
		@Override
		public Optional<BasicFileAttributes> attributes(Path name) throws IOException
		{
			try
			{
				return Optional.of(Files.readAttributes(path.resolve(name), BasicFileAttributes.class, NOFOLLOW_LINKS));
			}
			catch (NoSuchFileException _)
			{
				return Optional.empty();
			}
		}

		@Override
		public Folder open(Path name) throws IOException
		{
			requireNoLink(name);
			return new PathFolder(projectRoot, path.resolve(name), replacer);
		}

		@Override
		public SeekableByteChannel create(Path name) throws IOException
		{
			return Files.newByteChannel(path.resolve(name), CREATE_NEW, WRITE);
		}

		@Override
		public SeekableByteChannel read(Path name) throws IOException
		{
			return Files.newByteChannel(path.resolve(name), READ, NOFOLLOW_LINKS);
		}

		@Override
		public void requireNoLink(Path name) throws IOException
		{
			Path entry = path.resolve(name);
			// Only the parts below the project are tested, because the project may be reached through a link
			Path part = projectRoot;
			for (Path step : projectRoot.relativize(entry))
			{
				part = part.resolve(step);
				if (RealPaths.isPassedLink(part))
					throw new IOException(part + " is a link, and CAT writes nothing through it");
			}
			// A folder that is swapped for a link while the entry is created, and swapped back before this check, passes
			// the test of the parts. The entry is then missing here, because it was created where the link led. A ZIP file
			// system is not tested: it holds no link, and it lists a new file only once the file is closed
			if (entry.getFileSystem().equals(FileSystems.getDefault()) && !Files.exists(entry, NOFOLLOW_LINKS))
				throw new IOException(entry + " is missing after it was created, and CAT writes nothing into it");
		}

		@Override
		public void move(Path source, Path target) throws IOException
		{
			replacer.replace(path.resolve(source), path.resolve(target));
		}

		@Override
		public void deleteIfExists(Path name) throws IOException
		{
			Files.deleteIfExists(path.resolve(name));
		}

		@Override
		public void close()
		{
			// Nothing is held open
		}
	}
}
