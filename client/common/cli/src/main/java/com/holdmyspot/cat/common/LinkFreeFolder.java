package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.that;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;
import static java.nio.file.attribute.PosixFilePermission.OWNER_READ;
import static java.nio.file.attribute.PosixFilePermission.OWNER_WRITE;

import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.secrets.LinkFreeFolderAccess;
import com.holdmyspot.cat.common.secrets.LinkFreeFolderSecrets;
import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Creates folders, writes files and deletes entries below a project folder without going through a link. A session that
 * runs in a sandbox can put a link anywhere below its project, and code outside the sandbox that followed it would
 * write or delete a file that the session may not change. It also reaches a folder outside a project, such as the
 * temporary folder, through no link that a process of this user could have planted.
 * <p>
 * The project folder may itself be reached through a link. Each part below it must be a real folder, and {@link
 * RealPaths#isPassedLink(Path)} decides what a link is. A link in place of {@code .cat} or {@code .cat/sessions} is
 * refused with {@link LinkedSessionFolderException}. A write removes any other link where a folder or a file belongs,
 * what it leads to stays unchanged, and {@link #removedLinks()} names it. It creates a new file and moves it over the
 * target, so a file that has the target's name keeps its content. An operation that finds that another process swapped
 * a link in after the check fails with {@link LinkRefusedException}.
 * <p>
 * A deletion refuses such a link above the entry that it is to delete with {@link LinkRefusedException}, because
 * removing the link would not delete the entry. It deletes a link that it finds at the entry, or inside a folder that
 * it deletes, without following it.
 * <p>
 * Where the file system can reach entries relative to an open folder, as on Linux, files are created, moved, named and
 * deleted relative to the folders that were checked, so a folder that another process swaps for a link after the check
 * receives nothing and loses nothing. A swap while a folder is being created can leave an empty folder where the link
 * leads.
 * <p>
 * Elsewhere, as on Windows, a file is created empty by its path, the path is checked, and only then is the content
 * written. Where {@link #createIfMissing(Path, byte[])} writes a file under another name first, it checks that path
 * again before the file gets its own name. A process that swaps a folder for a link and back more than once, at the
 * moments between those steps, can still receive content where the link leads, and a swap while a file is being created
 * can leave an empty file there. A deletion checks the path before it deletes an entry by it, so a process that swaps a
 * folder for a link between the check and the deletion can still delete an entry where the link leads.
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
	/**
	 * Indicates whether folders are held open where the file system can reach entries relative to an open folder, or
	 * whether every entry is reached by path.
	 */
	private final boolean holdsFolders;
	/**
	 * Indicates whether a folder that is reached by path may give a complete file its name with a hard link, which the
	 * system must then give to that file and not to one that a link in place of it leads to. The hard link of some
	 * systems, such as macOS, follows a link in its source, which would give a file outside the project a second name
	 * inside it; the one of Windows does not.
	 */
	private final boolean namesByHardLink;
	/**
	 * The project folder's path without links, resolved by the first operation, so that every operation reaches the same
	 * folder although a link that names the project is changed; {@code null} before it.
	 */
	private Path realRoot;
	private final List<Path> removedLinks = new ArrayList<>();

	static
	{
		LinkFreeFolderSecrets.setLinkFreeFolderAccess(new LinkFreeFolderAccess()
		{
			@Override
			public void createIfMissing(LinkFreeFolder folder, Path file, byte[] content, Consumer<Path> afterCreate,
				Consumer<Path> beforeNaming) throws IOException
			{
				folder.createIfMissing(file, content, afterCreate, beforeNaming);
			}

			@Override
			public void createEmptyIfMissing(LinkFreeFolder folder, Path file, Runnable afterCreate) throws IOException
			{
				folder.createEmptyIfMissing(file, afterCreate);
			}

			@Override
			public LinkFreeFolder newByPath(Path projectRoot, Waiting waiting)
			{
				return byPath(projectRoot, waiting);
			}

			@Override
			public LinkFreeFolder newByPathNamingByHardLink(Path projectRoot, Waiting waiting)
			{
				return byPathNamingByHardLink(projectRoot, waiting);
			}

			@Override
			public void createFolder(LinkFreeFolder folder, Path created, Consumer<Path> beforeOpen) throws IOException
			{
				folder.createFolder(created, beforeOpen);
			}

			@Override
			public void deleteRecursively(LinkFreeFolder folder, Path entry, Consumer<Path> beforeOpen) throws IOException
			{
				folder.deleteRecursively(entry, beforeOpen);
			}

			@Override
			public boolean rewrite(LinkFreeFolder folder, Path file, Function<byte[], Optional<byte[]>> change,
				Runnable afterCheck, Consumer<Path> afterCreate) throws IOException
			{
				return folder.rewrite(file, change::apply, afterCheck, afterCreate);
			}
		});
	}

	/**
	 * Creates the access to a project's files.
	 *
	 * @param projectRoot the project folder
	 * @param waiting     how a write waits between its attempts to replace a file that another process holds open
	 * @throws NullPointerException if any argument is null
	 */
	public LinkFreeFolder(Path projectRoot, Waiting waiting)
	{
		this(projectRoot, FileReplacer.retrying(waiting), true);
	}

	/**
	 * Creates the access to a project's files.
	 *
	 * @param projectRoot the project folder
	 * @param replacer    replaces a file, waiting between its attempts while another process holds that file open
	 * @throws NullPointerException if any argument is null
	 */
	public LinkFreeFolder(Path projectRoot, FileReplacer replacer)
	{
		this(projectRoot, replacer, true);
	}

	/**
	 * Creates the access to a project's files.
	 *
	 * @param projectRoot  the project folder
	 * @param replacer     replaces a file
	 * @param holdsFolders indicates whether folders are held open where the file system can reach entries relative to an
	 *                     open folder
	 * @throws NullPointerException if any argument is null
	 */
	private LinkFreeFolder(Path projectRoot, FileReplacer replacer, boolean holdsFolders)
	{
		this(projectRoot, replacer, holdsFolders, Platform.current().isWindows());
	}

	/**
	 * Creates the access to a project's files.
	 *
	 * @param projectRoot     the project folder
	 * @param replacer        replaces a file
	 * @param holdsFolders    indicates whether folders are held open where the file system can reach entries relative to
	 *                        an open folder
	 * @param namesByHardLink indicates whether a folder that is reached by path may give a complete file its name with a
	 *                        hard link
	 * @throws NullPointerException if any argument is null
	 */
	private LinkFreeFolder(Path projectRoot, FileReplacer replacer, boolean holdsFolders, boolean namesByHardLink)
	{
		requireThat(projectRoot, "projectRoot").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		this.projectRoot = projectRoot.toAbsolutePath().normalize();
		this.replacer = replacer;
		this.holdsFolders = holdsFolders;
		this.namesByHardLink = namesByHardLink;
	}

	/**
	 * Creates the access to a project's files that reaches every entry by path, as on a file system that cannot reach
	 * entries relative to an open folder.
	 *
	 * @param projectRoot the project folder
	 * @param waiting     how a write waits between its attempts to replace a file that another process holds open
	 * @return the access
	 * @throws NullPointerException if any argument is null
	 */
	static LinkFreeFolder byPath(Path projectRoot, Waiting waiting)
	{
		return new LinkFreeFolder(projectRoot, FileReplacer.retrying(waiting), false);
	}

	/**
	 * Creates the access to a project's files that reaches every entry by path and gives a complete file its name with a
	 * hard link, as on Windows.
	 *
	 * @param projectRoot the project folder
	 * @param waiting     how a write waits between its attempts to replace a file that another process holds open
	 * @return the access
	 * @throws NullPointerException if any argument is null
	 */
	static LinkFreeFolder byPathNamingByHardLink(Path projectRoot, Waiting waiting)
	{
		return new LinkFreeFolder(projectRoot, FileReplacer.retrying(waiting), false, true);
	}

	/**
	 * Reaches a folder outside a project, such as the temporary folder, through no link that a process of this user
	 * could have planted.
	 * <p>
	 * A link on the way to the folder is refused if this user can write the folder that holds the link, because a
	 * process of this user could have put it there or could change where it leads. A link in a folder that this user
	 * cannot write, such as {@code /tmp} of macOS, is passed.
	 *
	 * @param folder    an absolute folder, whose parts need not exist
	 * @param waiting   how a write waits between its attempts to replace a file that another process holds open
	 * @param operation what CAT is about to do below the folder, which completes "and CAT ... nothing through it" in the
	 *                  refusal's message, such as {@code writes}
	 * @return the access, whose project folder is the outermost folder on the way that this user can write, and the
	 *         folder with the links on the way to it resolved
	 * @throws NullPointerException if any argument is null
	 * @throws LinkRefusedException if a link on the way to the folder is refused
	 * @throws IOException          if the links on the way to the folder cannot be read
	 */
	static Reached reachOutsideProject(Path folder, Waiting waiting, String operation) throws IOException
	{
		requireThat(folder, "folder").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		requireThat(operation, "operation").isNotBlank();
		Path resolved = RealPaths.resolveChecked(folder, (holder, entry) ->
		{
			if (RealPaths.isPassedLink(entry) && Files.isWritable(holder))
			{
				throw new LinkRefusedException(entry + " is a link, and CAT " + operation + " nothing through it. Replace " +
					"the link with a folder, or name the folder that the link leads to.");
			}
		});
		return new Reached(new LinkFreeFolder(findOutermostWritable(resolved), waiting), resolved);
	}

	/**
	 * Returns the links that the writes of this instance removed.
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
		createFolder(folder, _ -> {});
	}

	/**
	 * Creates a folder as {@link #createFolder(Path)} does, running an action before each folder below the project is
	 * opened.
	 *
	 * @param folder     a folder below the project
	 * @param beforeOpen receives the path of each folder that is about to be opened
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if the folder cannot be created
	 */
	void createFolder(Path folder, Consumer<Path> beforeOpen) throws IOException
	{
		requireThat(folder, "folder").isNotNull();
		requireThat(beforeOpen, "beforeOpen").isNotNull();
		openCreating(folder, beforeOpen).close();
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
			replace(folder, name, content, _ -> afterCreate.run(), null);
		}
	}

	/**
	 * Writes a file unless one exists, which stays as it is, and creates the folders above it that are missing. A link
	 * at the file's path is removed and does not count as a file. Only its owner may read or write the new file, on a
	 * file system with POSIX permissions.
	 * <p>
	 * When several processes create the same file, one complete file remains. A file that exists is not replaced,
	 * except that processes that create it at the same moment may replace each other's file. Where entries are reached
	 * by path on a system other than Windows, a process that reads the file while it is written can see it empty or
	 * partly written, and a process that is killed while it writes the file leaves it that way.
	 *
	 * @param file    a file below the project
	 * @param content the file's content
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if the file cannot be written
	 */
	public void createIfMissing(Path file, byte[] content) throws IOException
	{
		createIfMissing(file, content, _ -> {}, _ -> {});
	}

	/**
	 * Writes a file as {@link #createIfMissing(Path, byte[])} does, running one action between the creation of the empty
	 * file and the check of it, and another between the writing of the complete file and the naming of it.
	 *
	 * @param file         a file below the project
	 * @param content      the file's content
	 * @param afterCreate  receives the path of the empty file that was created
	 * @param beforeNaming receives the path of the complete file that is about to get the name of {@code file}; not
	 *                     called where the file is created under that name
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if the file cannot be written
	 */
	void createIfMissing(Path file, byte[] content, Consumer<Path> afterCreate, Consumer<Path> beforeNaming)
		throws IOException
	{
		requireThat(file, "file").isNotNull();
		requireThat(content, "content").isNotNull();
		requireThat(afterCreate, "afterCreate").isNotNull();
		requireThat(beforeNaming, "beforeNaming").isNotNull();
		try (Folder folder = openCreating(file.getParent()))
		{
			Path name = file.getFileName();
			removeIfLink(folder, name, file);
			if (folder.attributes(name).isPresent())
				return;
			FileAttribute<?>[] ownerOnly = ownerOnly(folder);
			if (folder.namesWithoutFollowingLinks())
				createThenName(folder, name, content, ownerOnly, afterCreate, beforeNaming);
			else
				createUnderName(folder, name, content, ownerOnly, afterCreate);
		}
	}

	/**
	 * Creates an empty file unless a file exists, and creates the folders above it that are missing. A link at the
	 * file's path is removed and does not count as a file.
	 *
	 * @param file a file below the project
	 * @throws NullPointerException         if {@code file} is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if the file cannot be created
	 */
	void createEmptyIfMissing(Path file) throws IOException
	{
		createEmptyIfMissing(file, () -> {});
	}

	/**
	 * Creates an empty file as {@link #createEmptyIfMissing(Path)} does, running an action after the file is created.
	 *
	 * @param file        a file below the project
	 * @param afterCreate the action that runs after the file is created
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if the file cannot be created
	 */
	void createEmptyIfMissing(Path file, Runnable afterCreate) throws IOException
	{
		requireThat(file, "file").isNotNull();
		requireThat(afterCreate, "afterCreate").isNotNull();
		try (Folder folder = openCreating(file.getParent()))
		{
			Path name = file.getFileName();
			removeIfLink(folder, name, file);
			// An empty file is complete when it is created, so it needs no other name first
			createUnderName(folder, name, new byte[0], new FileAttribute<?>[0], _ -> afterCreate.run());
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
			if (!holds(folder, name, file, content))
				replace(folder, name, content, _ -> {}, null);
		}
	}

	/**
	 * Changes a file without writing into it: moves a new file with the changed content and the file's permissions, less
	 * those that the process's umask takes away, over it. A file that is missing is read as empty. A link, and any other
	 * entry that is not a regular file, stays as it is.
	 * <p>
	 * A change that another process makes to the file between its read and the move is lost.
	 *
	 * @param file   a file below the project, whose content fits in memory
	 * @param change receives the file's content after it was read
	 * @return {@code true} if the file was replaced
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if the entry is not a regular file, if {@code change} throws it, or if the
	 *                                      file cannot be read or replaced
	 */
	boolean rewrite(Path file, ContentChange change) throws IOException
	{
		return rewrite(file, change, () -> {}, _ -> {});
	}

	/**
	 * Changes a file as {@link #rewrite(Path, ContentChange)} does, running one action between the check of the entry
	 * and its read, and another between the creation of the new empty file and the check of it.
	 *
	 * @param file        a file below the project, whose content fits in memory
	 * @param change      receives the file's content after it was read
	 * @param afterCheck  the action that runs after the entry is checked
	 * @param afterCreate receives the path of the empty file that was created
	 * @return {@code true} if the file was replaced
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if the entry is not a regular file, if {@code change} throws it, or if the
	 *                                      file cannot be read or replaced
	 */
	boolean rewrite(Path file, ContentChange change, Runnable afterCheck, Consumer<Path> afterCreate) throws IOException
	{
		requireThat(file, "file").isNotNull();
		requireThat(change, "change").isNotNull();
		requireThat(afterCheck, "afterCheck").isNotNull();
		requireThat(afterCreate, "afterCreate").isNotNull();
		try (Folder folder = openCreating(file.getParent()))
		{
			Path name = file.getFileName();
			Optional<BasicFileAttributes> found = folder.attributes(name);
			byte[] content = new byte[0];
			Set<PosixFilePermission> permissions = null;
			if (found.isPresent())
			{
				// Checked before the read, because opening a named pipe blocks until another process opens it
				if (!found.get().isRegularFile())
					throw new IOException("the file is a link or not a regular file, and CAT does not replace it");
				Optional<PosixFileAttributeView> posix = folder.posix(name);
				if (posix.isPresent())
					permissions = posix.get().readAttributes().permissions();
				afterCheck.run();
				try (SeekableByteChannel channel = openToRead(folder, name, file))
				{
					content = Channels.newInputStream(channel).readAllBytes();
				}
			}
			Optional<byte[]> changed = change.apply(content);
			if (changed.isEmpty())
				return false;
			replace(folder, name, changed.get(), afterCreate, permissions);
			return true;
		}
	}

	/**
	 * Deletes a file, a link, or a folder with its contents. A link is deleted itself, wherever in the folder it is, and
	 * what it leads to stays unchanged. Read-only files and folders are deleted too. Does nothing if the entry does not
	 * exist. A failure can leave part of a folder's contents deleted.
	 *
	 * @param entry an entry below the project
	 * @throws NullPointerException         if {@code entry} is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} above the entry are links
	 * @throws LinkRefusedException         if another folder above the entry is a link, or another process swaps a link
	 *                                      in while a folder is being deleted
	 * @throws IOException                  if an entry cannot be deleted
	 */
	public void deleteRecursively(Path entry) throws IOException
	{
		deleteRecursively(entry, _ -> {});
	}

	/**
	 * Deletes as {@link #deleteRecursively(Path)} does, running an action before each folder below the project is
	 * opened.
	 *
	 * @param entry      an entry below the project
	 * @param beforeOpen receives the path of each folder that is about to be opened
	 * @throws NullPointerException         if any argument is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} above the entry are links
	 * @throws LinkRefusedException         if another folder above the entry is a link, or another process swaps a link
	 *                                      in while a folder is being deleted
	 * @throws IOException                  if an entry cannot be deleted
	 */
	void deleteRecursively(Path entry, Consumer<Path> beforeOpen) throws IOException
	{
		requireThat(entry, "entry").isNotNull();
		requireThat(beforeOpen, "beforeOpen").isNotNull();
		Path normalized = entry.toAbsolutePath().normalize();
		Optional<Folder> opened = openExisting(normalized.getParent(), beforeOpen);
		if (opened.isEmpty())
			return;
		try (Folder holder = opened.get())
		{
			deleteEntry(holder, normalized, beforeOpen);
		}
	}

	/**
	 * Deletes the contents of a folder and keeps the folder, as {@link #deleteRecursively(Path)} deletes each entry. A
	 * file or a link that stands where the folder is expected is deleted. Does nothing if nothing is there.
	 *
	 * @param folder a folder below the project
	 * @throws NullPointerException         if {@code folder} is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} above the folder are links
	 * @throws LinkRefusedException         if another folder above the folder is a link, or another process swaps a link
	 *                                      in while a folder is being deleted
	 * @throws IOException                  if an entry cannot be deleted
	 */
	public void deleteContents(Path folder) throws IOException
	{
		requireThat(folder, "folder").isNotNull();
		Path normalized = folder.toAbsolutePath().normalize();
		Optional<Folder> opened = openExisting(normalized.getParent(), _ -> {});
		if (opened.isEmpty())
			return;
		try (Folder holder = opened.get())
		{
			holder.rejectLinkedPath();
			Path name = normalized.getFileName();
			Optional<BasicFileAttributes> found = holder.attributes(name);
			if (found.isEmpty())
				return;
			// A junction is also a directory, so a link is tested first
			if (isLink(holder, name) || !found.get().isDirectory())
				holder.deleteIfExists(name);
			else
				emptyFolder(holder, normalized, _ -> {});
		}
	}

	/**
	 * Deletes a file, a link or an empty folder. A link is deleted itself, and what it leads to stays unchanged. Does
	 * nothing if the entry does not exist.
	 *
	 * @param entry an entry below the project
	 * @throws NullPointerException         if {@code entry} is null
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} above the entry are links
	 * @throws LinkRefusedException         if another folder above the entry is a link
	 * @throws DirectoryNotEmptyException   if the entry is a folder that is not empty
	 * @throws IOException                  if the entry cannot be deleted
	 */
	public void delete(Path entry) throws IOException
	{
		requireThat(entry, "entry").isNotNull();
		Path normalized = entry.toAbsolutePath().normalize();
		Optional<Folder> opened = openExisting(normalized.getParent(), _ -> {});
		if (opened.isEmpty())
			return;
		try (Folder holder = opened.get())
		{
			holder.rejectLinkedPath();
			Path name = normalized.getFileName();
			Optional<BasicFileAttributes> found = holder.attributes(name);
			if (found.isEmpty())
				return;
			// A junction is also a directory, and deleting it deletes only the junction
			if (found.get().isDirectory() && !isLink(holder, name))
				holder.deleteFolder(name);
			else
				holder.deleteIfExists(name);
		}
	}

	/**
	 * Returns the outermost folder on the way to a folder that this user can write. Neither it nor a folder above it can
	 * be replaced by a process of this user, because that takes write access to the folder above the replaced one. Every
	 * folder below it can be.
	 *
	 * @param folder an absolute folder, whose parts need not exist
	 * @return that folder, or {@code folder} if this user can write none on the way to it
	 */
	private static Path findOutermostWritable(Path folder)
	{
		Path reached = folder.getRoot();
		for (Path name : folder)
		{
			if (Files.isWritable(reached))
				return reached;
			reached = reached.resolve(name);
		}
		return reached;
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
		return openCreating(folder, _ -> {});
	}

	/**
	 * Opens a folder as {@link #openCreating(Path)} does, running an action before each folder below the project is
	 * opened.
	 *
	 * @param folder     the project folder or a folder below it
	 * @param beforeOpen receives the path of each folder that is about to be opened
	 * @return the open folder
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws IOException                  if a part is not a folder or cannot be created or opened
	 */
	private Folder openCreating(Path folder, Consumer<Path> beforeOpen) throws IOException
	{
		Path normalized = folder.toAbsolutePath().normalize();
		assert that(normalized.startsWith(projectRoot), "isInProject").isTrue().elseThrow();
		if (normalized.equals(projectRoot))
			return openProject();
		try (Folder parent = openCreating(normalized.getParent(), beforeOpen))
		{
			return openChild(parent, normalized, beforeOpen);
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
		if (realRoot == null)
			realRoot = projectRoot.toRealPath();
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
		if (holdsFolders && entries instanceof SecureDirectoryStream<Path> secure)
			return new OpenFolder(path, secure);
		entries.close();
		return new PathFolder(path, path, replacer, namesByHardLink);
	}

	/**
	 * Opens one part of a path, creating it if it is missing.
	 *
	 * @param parent     the folder that holds the part
	 * @param named      the part's path below the project folder as the constructor received it
	 * @param beforeOpen receives {@code named} before the folder is opened
	 * @return the open folder
	 * @throws LinkedSessionFolderException if a link stands at the part and the part is {@code .cat} or
	 *                                      {@code .cat/sessions}
	 * @throws LinkRefusedException         if a link is swapped in, or a folder that was just created is missing, when
	 *                                      the part is opened
	 * @throws IOException                  if the part is not a folder or cannot be created or opened
	 */
	private Folder openChild(Folder parent, Path named, Consumer<Path> beforeOpen) throws IOException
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
		beforeOpen.accept(named);
		try
		{
			return parent.open(name);
		}
		catch (NoSuchFileException e)
		{
			rejectSwappedLink(parent, name, named, e);
			if (found.isEmpty())
				throw new LinkRefusedException(named + " is missing after it was created, and CAT writes nothing into it", e);
			throw e;
		}
		catch (IOException e)
		{
			rejectSwappedLink(parent, name, named, e);
			throw e;
		}
	}

	/**
	 * Rejects a part that cannot be opened because another process replaced it with a link after it was checked or
	 * created.
	 *
	 * @param parent  the folder that holds the part
	 * @param name    the part's name
	 * @param named   the part's path below the project folder as the constructor received it
	 * @param failure the failure to open the part
	 * @throws LinkRefusedException if a link stands at the part
	 * @throws IOException          if the part cannot be read
	 */
	private static void rejectSwappedLink(Folder parent, Path name, Path named, IOException failure) throws IOException
	{
		if (isLink(parent, name))
			throw new LinkRefusedException(named + " is a link, and CAT writes nothing through it", failure);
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
	 * Opens a folder that exists, without creating or removing anything. Each part below the project folder is opened
	 * relative to the folder that holds it.
	 *
	 * @param folder     the project folder or a folder below it
	 * @param beforeOpen receives the path of each folder below the project that is about to be opened
	 * @return the open folder, or empty if no folder is at the path
	 * @throws LinkedSessionFolderException if {@code .cat} or {@code .cat/sessions} are links
	 * @throws LinkRefusedException         if another link stands at a part of the path
	 * @throws IOException                  if a part cannot be read or opened
	 */
	private Optional<Folder> openExisting(Path folder, Consumer<Path> beforeOpen) throws IOException
	{
		Path normalized = folder.toAbsolutePath().normalize();
		assert that(normalized.startsWith(projectRoot), "isInProject").isTrue().elseThrow();
		if (normalized.equals(projectRoot))
		{
			if (Files.notExists(projectRoot))
				return Optional.empty();
			return Optional.of(openProject());
		}
		Optional<Folder> opened = openExisting(normalized.getParent(), beforeOpen);
		if (opened.isEmpty())
			return opened;
		try (Folder parent = opened.get())
		{
			return openExistingChild(parent, normalized, beforeOpen);
		}
	}

	/**
	 * Opens one part of a path, unless no folder is there.
	 *
	 * @param parent     the folder that holds the part
	 * @param named      the part's path below the project folder as the constructor received it
	 * @param beforeOpen receives {@code named} before the folder is opened
	 * @return the open folder, or empty if no folder is there
	 * @throws LinkedSessionFolderException if a link stands at the part and the part is {@code .cat} or
	 *                                      {@code .cat/sessions}
	 * @throws LinkRefusedException         if another link stands at the part
	 * @throws IOException                  if the part cannot be read or opened
	 */
	private Optional<Folder> openExistingChild(Folder parent, Path named, Consumer<Path> beforeOpen) throws IOException
	{
		parent.rejectLinkedPath();
		Path name = named.getFileName();
		Optional<BasicFileAttributes> found = parent.attributes(name);
		if (found.isEmpty())
			return Optional.empty();
		if (isLink(parent, name))
		{
			if (SESSIONS_FOLDER.startsWith(projectRoot.relativize(named)))
				throw new LinkedSessionFolderException(named);
			throw deletionRefusal(named, null);
		}
		if (!found.get().isDirectory())
			return Optional.empty();
		beforeOpen.accept(named);
		return openFound(parent, named);
	}

	/**
	 * Opens a folder that was just found.
	 *
	 * @param parent the folder that holds it
	 * @param named  its path below the project folder as the constructor received it
	 * @return the open folder, or empty if it was removed after it was found
	 * @throws LinkRefusedException if a link was swapped in after the folder was found
	 * @throws IOException          if the folder cannot be opened
	 */
	private static Optional<Folder> openFound(Folder parent, Path named) throws IOException
	{
		Path name = named.getFileName();
		try
		{
			return Optional.of(parent.open(name));
		}
		catch (IOException e)
		{
			parent.rejectLinkedPath();
			if (isLink(parent, name))
				throw deletionRefusal(named, e);
			if (parent.attributes(name).isEmpty())
				return Optional.empty();
			throw e;
		}
	}

	/**
	 * Reports a link through which CAT would have had to delete.
	 *
	 * @param link  the link
	 * @param cause the failure that revealed the link, or {@code null} if a check found it
	 * @return the refusal
	 */
	private static LinkRefusedException deletionRefusal(Path link, Throwable cause)
	{
		return new LinkRefusedException(link + " is a link, and CAT deletes nothing through it. Replace the link with a " +
			"folder, or remove it.", cause);
	}

	/**
	 * Deletes an entry of a folder: a link itself, a file, or a folder with its contents. Does nothing if the entry does
	 * not exist.
	 *
	 * @param parent     the folder that holds the entry
	 * @param named      the entry's path below the project folder as the constructor received it
	 * @param beforeOpen receives the path of each folder that is about to be opened
	 * @throws LinkRefusedException if a link stands above the entry, or is swapped in while a folder is being deleted
	 * @throws IOException          if an entry cannot be deleted
	 */
	private static void deleteEntry(Folder parent, Path named, Consumer<Path> beforeOpen) throws IOException
	{
		parent.rejectLinkedPath();
		Path name = named.getFileName();
		Optional<BasicFileAttributes> found = parent.attributes(name);
		if (found.isEmpty())
			return;
		// A junction is also a directory, so a link is tested first
		if (isLink(parent, name) || !found.get().isDirectory())
		{
			parent.deleteIfExists(name);
			return;
		}
		emptyFolder(parent, named, beforeOpen);
		try
		{
			parent.deleteFolder(name);
		}
		catch (IOException e)
		{
			// Another process swapped a link in while the folder was being emptied
			if (isLink(parent, name))
				throw deletionRefusal(named, e);
			throw e;
		}
	}

	/**
	 * Deletes every entry of a folder that was just found.
	 *
	 * @param parent     the folder that holds the folder
	 * @param named      the folder's path below the project folder as the constructor received it
	 * @param beforeOpen receives the path of each folder that is about to be opened
	 * @throws LinkRefusedException if a link stands above an entry, or is swapped in while a folder is being deleted
	 * @throws IOException          if an entry cannot be deleted
	 */
	private static void emptyFolder(Folder parent, Path named, Consumer<Path> beforeOpen) throws IOException
	{
		beforeOpen.accept(named);
		Optional<Folder> opened = openFound(parent, named);
		if (opened.isEmpty())
			return;
		try (Folder folder = opened.get())
		{
			// Removing an entry needs the right to write its folder
			folder.makeWritable();
			for (Path name : folder.names())
				deleteEntry(folder, named.resolve(name), beforeOpen);
		}
	}

	/**
	 * Replaces an entry of a folder with a new file.
	 *
	 * @param folder      the folder
	 * @param name        the entry's name
	 * @param content     the file's content
	 * @param afterCreate receives the path of the empty file that was created
	 * @param permissions the new file's permissions, or {@code null} for the default ones
	 * @throws IOException if the file cannot be written
	 */
	private static void replace(Folder folder, Path name, byte[] content, Consumer<Path> afterCreate,
		Set<PosixFilePermission> permissions) throws IOException
	{
		// Given when the file is created, because setting them afterwards by name would change whatever another process
		// put under the name, which can be a second name of a file outside the project. The umask can only take bits away,
		// so the new file is never more open than the one that it replaces
		FileAttribute<?>[] attributes = new FileAttribute<?>[0];
		if (permissions != null)
			attributes = new FileAttribute<?>[]{PosixFilePermissions.asFileAttribute(permissions)};
		Path partial = partialName(folder);
		try
		{
			try (SeekableByteChannel channel = folder.create(partial, attributes))
			{
				afterCreate.accept(folder.path().resolve(partial));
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
	 * Returns the attributes with which a new file can be read and written by its owner only.
	 *
	 * @param folder the folder that is to hold the file
	 * @return the attributes, none on a file system without POSIX permissions
	 */
	private static FileAttribute<?>[] ownerOnly(Folder folder)
	{
		// A file system without these permissions, such as the one of Windows, refuses the attribute
		if (!folder.path().getFileSystem().supportedFileAttributeViews().contains("posix"))
			return new FileAttribute<?>[0];
		return new FileAttribute<?>[]{PosixFilePermissions.asFileAttribute(Set.of(OWNER_READ, OWNER_WRITE))};
	}

	/**
	 * Writes a complete file under another name, and then gives it its name unless a file has that name.
	 *
	 * @param folder       the folder
	 * @param name         the file's name
	 * @param content      the file's content
	 * @param attributes   the attributes of the new file
	 * @param afterCreate  receives the path of the empty file that was created
	 * @param beforeNaming receives the path of the complete file that is about to get the name
	 * @throws IOException if the file cannot be written
	 */
	private static void createThenName(Folder folder, Path name, byte[] content, FileAttribute<?>[] attributes,
		Consumer<Path> afterCreate, Consumer<Path> beforeNaming) throws IOException
	{
		Path partial = partialName(folder);
		try
		{
			try (SeekableByteChannel channel = folder.create(partial, attributes))
			{
				afterCreate.accept(folder.path().resolve(partial));
				// Checked while the empty file is open and before it holds anything
				folder.requireNoLink(partial);
				writeAll(channel, content);
			}
			beforeNaming.accept(folder.path().resolve(partial));
			folder.nameIfMissing(partial, name);
		}
		finally
		{
			folder.deleteIfExists(partial);
		}
	}

	/**
	 * Creates a file under its own name and writes it, unless a file has that name.
	 *
	 * @param folder      the folder
	 * @param name        the file's name
	 * @param content     the file's content
	 * @param attributes  the attributes of the new file
	 * @param afterCreate receives the path of the empty file that was created
	 * @throws IOException if the file cannot be written
	 */
	private static void createUnderName(Folder folder, Path name, byte[] content, FileAttribute<?>[] attributes,
		Consumer<Path> afterCreate) throws IOException
	{
		try (SeekableByteChannel channel = folder.create(name, attributes))
		{
			afterCreate.accept(folder.path().resolve(name));
			// A file that fails this check stays: its path leads elsewhere, so deleting by path could delete another file
			folder.requireNoLink(name);
			try
			{
				writeAll(channel, content);
			}
			catch (IOException e)
			{
				// A file that exists is not written again, so an incomplete one must not stay
				try
				{
					folder.deleteIfExists(name);
				}
				catch (IOException deletion)
				{
					e.addSuppressed(deletion);
				}
				throw e;
			}
		}
		catch (FileAlreadyExistsException _)
		{
			// Another process created the file first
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
	 * Indicates whether an entry is a regular file with a content.
	 *
	 * @param folder  the folder that holds the entry
	 * @param name    the entry's name
	 * @param named   the entry's path below the project folder as the constructor received it
	 * @param content the content
	 * @return {@code true} if the entry is a regular file that holds {@code content}
	 * @throws LinkRefusedException if the entry becomes a link before it is read
	 * @throws IOException          if the file cannot be read
	 */
	private static boolean holds(Folder folder, Path name, Path named, byte[] content) throws IOException
	{
		Optional<BasicFileAttributes> found = folder.attributes(name);
		// Only a regular file is read, because opening a named pipe blocks until another process opens it
		if (found.isEmpty() || !found.get().isRegularFile() || found.get().size() != content.length)
			return false;
		try (SeekableByteChannel channel = openToRead(folder, name, named))
		{
			return Arrays.equals(Channels.newInputStream(channel).readNBytes(content.length), content);
		}
	}

	/**
	 * Opens a file for reading, unless it is a link.
	 *
	 * @param folder the folder that holds the file
	 * @param name   the file's name
	 * @param named  the file's path below the project folder as the constructor received it
	 * @return the open file
	 * @throws LinkRefusedException if the file is a link
	 * @throws IOException          if the file cannot be opened
	 */
	private static SeekableByteChannel openToRead(Folder folder, Path name, Path named) throws IOException
	{
		try
		{
			return folder.read(name);
		}
		catch (IOException e)
		{
			if (isLink(folder, name))
				throw new LinkRefusedException(named + " is a link, and CAT writes nothing through it", e);
			throw e;
		}
	}

	/**
	 * A folder, reached through no link that a process of this user could have planted.
	 *
	 * @param files  the access to the folder's files
	 * @param folder the folder with the links on the way to it resolved, through which {@code files} reaches it
	 */
	record Reached(LinkFreeFolder files, Path folder)
	{
	}

	/**
	 * Decides the new content of a file from its current one.
	 */
	@FunctionalInterface
	interface ContentChange
	{
		/**
		 * Returns the new content of a file.
		 *
		 * @param content the current content
		 * @return the new content, or empty to leave the file as it is
		 * @throws IOException if the file must not be changed
		 */
		Optional<byte[]> apply(byte[] content) throws IOException;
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
		 * Returns access to the POSIX attributes of an entry, without following a link.
		 *
		 * @param name the entry's name
		 * @return the access, or empty on a file system without POSIX attributes
		 */
		Optional<PosixFileAttributeView> posix(Path name);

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
		 * @param name       the file's name
		 * @param attributes the attributes of the new file
		 * @return the open file
		 * @throws IOException if the file exists or cannot be created
		 */
		SeekableByteChannel create(Path name, FileAttribute<?>... attributes) throws IOException;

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
		 * @throws LinkRefusedException if the entry's path passes a link below the project, or no entry is at the path
		 * @throws IOException          if the path cannot be read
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
		 * Indicates whether {@link #nameIfMissing(Path, Path)} gives the name to the entry itself, and never to a file that
		 * a link leads to.
		 *
		 * @return {@code true} if a complete file may be named with it
		 */
		boolean namesWithoutFollowingLinks();

		/**
		 * Gives a file of this folder another name in it, unless a file has that name.
		 *
		 * @param source the file's name, which may stay
		 * @param target the name to give it
		 * @throws IOException if the file cannot be named
		 */
		void nameIfMissing(Path source, Path target) throws IOException;

		/**
		 * Deletes a file or a link of this folder, also a read-only one.
		 *
		 * @param name the entry's name, which may be missing
		 * @throws IOException if the entry cannot be deleted
		 */
		void deleteIfExists(Path name) throws IOException;

		/**
		 * Deletes an empty folder of this folder.
		 *
		 * @param name the folder's name, which may be missing
		 * @throws DirectoryNotEmptyException if the folder is not empty
		 * @throws IOException                if the folder cannot be deleted
		 */
		void deleteFolder(Path name) throws IOException;

		/**
		 * Returns the names of this folder's entries. May be called once.
		 *
		 * @return the names
		 * @throws IOException if the folder cannot be listed
		 */
		List<Path> names() throws IOException;

		/**
		 * Lets the owner remove entries of this folder if the folder is read-only.
		 *
		 * @throws IOException if the folder's permissions cannot be read or changed
		 */
		void makeWritable() throws IOException;

		/**
		 * Checks that the folder's path passes no link below the project, on a platform that reaches the folder's entries
		 * by path.
		 *
		 * @throws LinkRefusedException if the path passes a link
		 * @throws IOException          if the path cannot be read
		 */
		void rejectLinkedPath() throws IOException;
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
		public Optional<PosixFileAttributeView> posix(Path name)
		{
			return Optional.ofNullable(stream.getFileAttributeView(name, PosixFileAttributeView.class, NOFOLLOW_LINKS));
		}

		@Override
		public Folder open(Path name) throws IOException
		{
			return new OpenFolder(path.resolve(name), stream.newDirectoryStream(name, NOFOLLOW_LINKS));
		}

		@Override
		public SeekableByteChannel create(Path name, FileAttribute<?>... attributes) throws IOException
		{
			return stream.newByteChannel(name, Set.of(CREATE_NEW, WRITE), attributes);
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
		public boolean namesWithoutFollowingLinks()
		{
			return true;
		}

		@Override
		public void nameIfMissing(Path source, Path target) throws IOException
		{
			// A move relative to the folder replaces a file, so another process's file that appears after this check is
			// replaced
			if (attributes(target).isEmpty())
				move(source, target);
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
		public void deleteFolder(Path name) throws IOException
		{
			try
			{
				stream.deleteDirectory(name);
			}
			catch (NoSuchFileException _)
			{
				// It was moved or deleted
			}
			catch (DirectoryNotEmptyException e)
			{
				// The JDK gives this failure no message
				DirectoryNotEmptyException named = new DirectoryNotEmptyException(path.resolve(name).toString());
				named.initCause(e);
				throw named;
			}
		}

		@Override
		public List<Path> names() throws IOException
		{
			List<Path> names = new ArrayList<>();
			try
			{
				for (Path entry : stream)
					names.add(entry.getFileName());
			}
			catch (DirectoryIteratorException e)
			{
				throw e.getCause();
			}
			return names;
		}

		@Override
		public void makeWritable() throws IOException
		{
			PosixFileAttributeView view = stream.getFileAttributeView(PosixFileAttributeView.class);
			if (view == null)
				return;
			Set<PosixFilePermission> permissions = view.readAttributes().permissions();
			if (permissions.add(OWNER_WRITE))
				view.setPermissions(permissions);
		}

		@Override
		public void rejectLinkedPath()
		{
			// The entries are reached relative to the open folder, so no path is resolved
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
	 * @param projectRoot                the project folder
	 * @param path                       the folder's path, the project folder or a folder below it
	 * @param replacer                   replaces a file
	 * @param namesWithoutFollowingLinks indicates whether a hard link gives a complete file its name without giving one
	 *                                   to a file that a link in place of it leads to
	 */
	private record PathFolder(Path projectRoot, Path path, FileReplacer replacer, boolean namesWithoutFollowingLinks)
		implements Folder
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
		public Optional<PosixFileAttributeView> posix(Path name)
		{
			return Optional.ofNullable(Files.getFileAttributeView(path.resolve(name), PosixFileAttributeView.class,
				NOFOLLOW_LINKS));
		}

		@Override
		public Folder open(Path name) throws IOException
		{
			requireNoLink(name);
			return new PathFolder(projectRoot, path.resolve(name), replacer, namesWithoutFollowingLinks);
		}

		@Override
		public SeekableByteChannel create(Path name, FileAttribute<?>... attributes) throws IOException
		{
			return Files.newByteChannel(path.resolve(name), Set.of(CREATE_NEW, WRITE), attributes);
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
			Optional<Path> link = RealPaths.findPassedLinkBelow(projectRoot, entry);
			if (link.isPresent())
				throw new LinkRefusedException(link.get() + " is a link, and CAT writes nothing through it");
			// A folder that is swapped for a link while the entry is created, and swapped back before this check, passes
			// the test of the parts. The entry is then missing here, because it was created where the link led. A ZIP file
			// system is not tested: it holds no link, and it lists a new file only once the file is closed
			if (entry.getFileSystem().equals(FileSystems.getDefault()) && !Files.exists(entry, NOFOLLOW_LINKS))
				throw new LinkRefusedException(entry + " is missing after it was created, and CAT writes nothing into it");
		}

		@Override
		public void move(Path source, Path target) throws IOException
		{
			replacer.replace(path.resolve(source), path.resolve(target));
		}

		@Override
		public void nameIfMissing(Path source, Path target) throws IOException
		{
			// The file is closed, so even Windows now lets another process swap a folder of its path, or the file, for a
			// link, which would give the name to a file where the link leads, or to the link itself
			requireNoLink(source);
			try
			{
				try
				{
					// Unlike a move, a link fails when the file exists, so another process's file is never replaced
					Files.createLink(path.resolve(target), path.resolve(source));
				}
				catch (UnsupportedOperationException _)
				{
					Files.move(path.resolve(source), path.resolve(target));
				}
			}
			catch (FileAlreadyExistsException _)
			{
				// Another process created the file first
			}
		}

		@Override
		public void deleteIfExists(Path name) throws IOException
		{
			deleteByPath(path.resolve(name));
		}

		@Override
		public void deleteFolder(Path name) throws IOException
		{
			deleteByPath(path.resolve(name));
		}

		@Override
		public List<Path> names() throws IOException
		{
			try (DirectoryStream<Path> entries = Files.newDirectoryStream(path))
			{
				List<Path> names = new ArrayList<>();
				for (Path entry : entries)
					names.add(entry.getFileName());
				return names;
			}
			catch (DirectoryIteratorException e)
			{
				throw e.getCause();
			}
		}

		@Override
		public void makeWritable() throws IOException
		{
			if (PortableFiles.isReadOnly(path))
				PortableFiles.clearReadOnly(path);
		}

		@Override
		public void rejectLinkedPath() throws IOException
		{
			Optional<Path> link = RealPaths.findPassedLinkBelow(projectRoot, path);
			if (link.isPresent())
				throw deletionRefusal(link.get(), null);
		}

		/**
		 * Deletes a file, a link or an empty folder by its path.
		 *
		 * @param entry the path, at which nothing may be
		 * @throws IOException if the entry cannot be deleted
		 */
		private static void deleteByPath(Path entry) throws IOException
		{
			try
			{
				Files.deleteIfExists(entry);
			}
			catch (AccessDeniedException e)
			{
				// Windows refuses to delete a file whose read-only attribute is set
				if (Files.isSymbolicLink(entry) || !PortableFiles.clearReadOnly(entry))
					throw e;
				Files.deleteIfExists(entry);
			}
		}

		@Override
		public void close()
		{
			// Nothing is held open
		}
	}
}
