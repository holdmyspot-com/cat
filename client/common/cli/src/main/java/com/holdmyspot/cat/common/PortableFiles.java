package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.DosFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * File operations that behave the same on file systems with and without POSIX permissions.
 * <p>
 * Windows file systems have no POSIX permissions and refuse to open a directory for reading. There, Windows decides
 * whether to run a file from its extension, so a regular file whose extension Windows runs by default reads as
 * {@code rwxr-xr-x} and every other regular file reads as {@code rw-r--r--}. Setting a mode does nothing, and forcing
 * a directory does nothing because NTFS journals its directory entries. Files keep the access that they inherit from
 * their folder. A file mode that CAT compares is always read on the same machine as the mode it is compared with, so
 * a mode derived from the file's name never reports a change. A read-only file has its read-only attribute set, and
 * no directory is read-only, because that attribute does not keep files from being added to a directory.
 */
public final class PortableFiles
{
	private static final Set<PosixFilePermission> DEFAULT_MODE = PosixFilePermissions.fromString("rw-r--r--");
	private static final Set<PosixFilePermission> PROGRAM_MODE = PosixFilePermissions.fromString("rwxr-xr-x");
	private static final Set<PosixFilePermission> WRITE_PERMISSIONS = EnumSet.of(PosixFilePermission.OWNER_WRITE,
		PosixFilePermission.GROUP_WRITE, PosixFilePermission.OTHERS_WRITE);
	private static final Set<PosixFilePermission> EXECUTE_PERMISSIONS = EnumSet.of(PosixFilePermission.OWNER_EXECUTE,
		PosixFilePermission.GROUP_EXECUTE, PosixFilePermission.OTHERS_EXECUTE);
	/**
	 * The extensions, in lower case, that Windows runs without naming a program, as its default {@code PATHEXT} lists
	 * them. A fixed list makes a file read with the same mode on every Windows machine.
	 */
	private static final Set<String> PROGRAM_EXTENSIONS = Set.of("com", "exe", "bat", "cmd", "vbs", "vbe", "js",
		"jse", "wsf", "wsh", "msc");

	/**
	 * Indicates whether a file's file system records POSIX permissions.
	 *
	 * @param path a file or directory
	 * @return {@code true} if the file system records POSIX permissions
	 */
	public static boolean hasModes(Path path)
	{
		return path.getFileSystem().supportedFileAttributeViews().contains("posix");
	}

	/**
	 * Returns a file's mode, without following symbolic links.
	 *
	 * @param file a file
	 * @return the file's POSIX permissions; if its file system has none, {@code rwxr-xr-x} for a file whose extension
	 *   Windows runs by default and {@code rw-r--r--} for any other file
	 * @throws IOException if the file cannot be read
	 */
	public static Set<PosixFilePermission> mode(Path file) throws IOException
	{
		PosixFileAttributeView view = posixView(file);
		if (view == null)
		{
			// Fail on a missing file, as reading POSIX permissions does
			file.getFileSystem().provider().checkAccess(file);
			return modeByName(file);
		}
		return view.readAttributes().permissions();
	}

	/**
	 * Returns the mode to create a file with, which is the mode that {@link #mode(Path)} reports once the file exists
	 * and has been given it.
	 *
	 * @param file       the file, which need not exist
	 * @param executable {@code true} if the file is meant to be executable
	 * @return {@code rwxr-xr-x} for an executable file and {@code rw-r--r--} for any other; if the file system has no
	 *   POSIX permissions, the file's name decides instead, as it does for {@link #mode(Path)}
	 * @throws NullPointerException if {@code file} is null
	 */
	public static Set<PosixFilePermission> newFileMode(Path file, boolean executable)
	{
		if (!hasModes(file))
			return modeByName(file);
		if (executable)
			return PROGRAM_MODE;
		return DEFAULT_MODE;
	}

	/**
	 * Returns the mode of a file on a file system without POSIX permissions.
	 *
	 * @param file a file
	 * @return {@code rwxr-xr-x} if the file's extension is one that Windows runs by default, and otherwise
	 *   {@code rw-r--r--}
	 */
	private static Set<PosixFilePermission> modeByName(Path file)
	{
		if (isProgram(file))
			return PROGRAM_MODE;
		return DEFAULT_MODE;
	}

	/**
	 * Indicates whether Windows runs a file without naming a program.
	 *
	 * @param file a file
	 * @return {@code true} if the file's extension, in any letter case, is one that Windows runs by default
	 */
	private static boolean isProgram(Path file)
	{
		Path name = file.getFileName();
		if (name == null)
			return false;
		String text = name.toString();
		int dot = text.lastIndexOf('.');
		return dot != -1 && PROGRAM_EXTENSIONS.contains(text.substring(dot + 1).toLowerCase(Locale.ROOT));
	}

	/**
	 * Sets a file's mode, or does nothing if its file system has no POSIX permissions.
	 *
	 * @param file a file
	 * @param mode the file's new POSIX permissions
	 * @throws IOException if the file's mode cannot be set
	 */
	public static void setMode(Path file, Set<PosixFilePermission> mode) throws IOException
	{
		PosixFileAttributeView view = posixView(file);
		if (view != null)
			view.setPermissions(mode);
	}

	/**
	 * Indicates whether a file's file system records that its owner may run it, without following symbolic links.
	 *
	 * @param file a file
	 * @return {@code true} if the owner may run it; never on a file system without POSIX permissions, which decides by
	 *   the file's name
	 * @throws IOException if the file's mode cannot be read
	 */
	public static boolean isExecutable(Path file) throws IOException
	{
		return hasModes(file) && mode(file).contains(PosixFilePermission.OWNER_EXECUTE);
	}

	/**
	 * Returns a mode that lets the owner, and the group and others who may read a file, run it.
	 *
	 * @param mode a file's mode
	 * @return {@code mode} with those execute permissions added
	 * @throws NullPointerException if {@code mode} is null
	 */
	public static Set<PosixFilePermission> executableMode(Set<PosixFilePermission> mode)
	{
		Set<PosixFilePermission> executable = EnumSet.noneOf(PosixFilePermission.class);
		executable.addAll(mode);
		executable.add(PosixFilePermission.OWNER_EXECUTE);
		if (executable.contains(PosixFilePermission.GROUP_READ))
			executable.add(PosixFilePermission.GROUP_EXECUTE);
		if (executable.contains(PosixFilePermission.OTHERS_READ))
			executable.add(PosixFilePermission.OTHERS_EXECUTE);
		return executable;
	}

	/**
	 * Returns a mode that lets no one run a file.
	 *
	 * @param mode a file's mode
	 * @return {@code mode} without its execute permissions
	 * @throws NullPointerException if {@code mode} is null
	 */
	public static Set<PosixFilePermission> nonExecutableMode(Set<PosixFilePermission> mode)
	{
		Set<PosixFilePermission> result = EnumSet.noneOf(PosixFilePermission.class);
		result.addAll(mode);
		result.removeAll(EXECUTE_PERMISSIONS);
		return result;
	}

	/**
	 * Lets the owner, and the group and others who may read a file, run it. A file system without POSIX permissions
	 * decides by the file's name, so nothing changes there.
	 *
	 * @param file a file
	 * @throws IOException if the file's mode cannot be read or set
	 */
	public static void makeExecutable(Path file) throws IOException
	{
		setMode(file, executableMode(mode(file)));
	}

	/**
	 * Makes a file or directory read-only, without following symbolic links: no one may write a read-only file, and no
	 * one may add, remove or rename an entry of a read-only directory. Where the file system has no POSIX permissions,
	 * as on Windows, this sets a file's read-only attribute and does nothing to a directory.
	 *
	 * @param path a regular file or directory
	 * @throws IOException if the file's mode or attributes cannot be written
	 */
	public static void setReadOnly(Path path) throws IOException
	{
		PosixFileAttributeView view = posixView(path);
		if (view != null)
		{
			Set<PosixFilePermission> mode = EnumSet.noneOf(PosixFilePermission.class);
			mode.addAll(view.readAttributes().permissions());
			mode.removeAll(WRITE_PERMISSIONS);
			view.setPermissions(mode);
			return;
		}
		DosFileAttributeView dos = dosView(path);
		if (dos != null && !dos.readAttributes().isDirectory())
			dos.setReadOnly(true);
	}

	/**
	 * Indicates whether {@link #setReadOnly(Path)} would keep its owner from writing a file or directory, without
	 * following symbolic links.
	 *
	 * @param path a regular file or directory
	 * @return {@code true} if the file's owner may not write it; where the file system has no POSIX permissions, if a
	 *   file's read-only attribute is set, and never for a directory
	 * @throws IOException if the file's mode or attributes cannot be read
	 */
	public static boolean isReadOnly(Path path) throws IOException
	{
		PosixFileAttributeView view = posixView(path);
		if (view != null)
			return !view.readAttributes().permissions().contains(PosixFilePermission.OWNER_WRITE);
		DosFileAttributeView dos = dosView(path);
		if (dos == null)
			return false;
		DosFileAttributes attributes = dos.readAttributes();
		return !attributes.isDirectory() && attributes.isReadOnly();
	}

	/**
	 * Lets the owner of a file or directory write it again, without following symbolic links, so that it or its
	 * entries can be deleted. Where the file system has no POSIX permissions, as on Windows, this clears the read-only
	 * attribute.
	 *
	 * @param path a file or directory
	 * @return {@code true} if the file was read-only and now is not
	 * @throws IOException if the file's mode or attributes cannot be read or written
	 */
	public static boolean clearReadOnly(Path path) throws IOException
	{
		PosixFileAttributeView view = posixView(path);
		if (view != null)
		{
			Set<PosixFilePermission> mode = EnumSet.noneOf(PosixFilePermission.class);
			mode.addAll(view.readAttributes().permissions());
			if (!mode.add(PosixFilePermission.OWNER_WRITE))
				return false;
			view.setPermissions(mode);
			return true;
		}
		DosFileAttributeView dos = dosView(path);
		if (dos == null || !dos.readAttributes().isReadOnly())
			return false;
		dos.setReadOnly(false);
		return true;
	}

	/**
	 * Returns a file's DOS attribute view, without following symbolic links.
	 *
	 * @param file a file
	 * @return the view, or {@code null} if the file's file system has no DOS attributes
	 */
	private static DosFileAttributeView dosView(Path file)
	{
		return file.getFileSystem().provider().getFileAttributeView(file, DosFileAttributeView.class,
			LinkOption.NOFOLLOW_LINKS);
	}

	/**
	 * Forces a directory's entries to the storage device, or does nothing if its file system has no POSIX
	 * permissions.
	 *
	 * @param directory a directory
	 * @throws IOException if the directory cannot be forced
	 */
	public static void forceDirectory(Path directory) throws IOException
	{
		if (!hasModes(directory))
			return;
		try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ))
		{
			channel.force(true);
		}
	}

	/**
	 * Creates a file and opens it for writing. An entry of any kind that exists at the file's path is refused, including
	 * a symbolic link, whose target stays unchanged, so another process cannot redirect what the caller writes by
	 * planting a link there. A symbolic link in place of a parent directory is followed.
	 *
	 * @param file the file to create, whose directory exists
	 * @return the stream that writes the file, which the caller closes
	 * @throws NullPointerException       if {@code file} is null
	 * @throws FileAlreadyExistsException if something exists at {@code file}
	 * @throws IOException                if the file cannot be created
	 */
	public static OutputStream createNew(Path file) throws IOException
	{
		requireThat(file, "file").isNotNull();
		try
		{
			return Files.newOutputStream(file, CREATE_NEW);
		}
		catch (FileAlreadyExistsException e)
		{
			throw existingEntryRefusal(file, e);
		}
		catch (AccessDeniedException e)
		{
			// Windows reports a directory at the path as denied access, which would leave a caller without the refusal
			// that this method promises for every existing entry
			if (Files.exists(file, LinkOption.NOFOLLOW_LINKS))
				throw existingEntryRefusal(file, e);
			throw e;
		}
	}

	/**
	 * Returns the refusal to create a file where something already exists.
	 *
	 * @param file  the file that was not created
	 * @param cause the failure that the file system reported
	 * @return the refusal
	 */
	private static FileAlreadyExistsException existingEntryRefusal(Path file, IOException cause)
	{
		FileAlreadyExistsException refusal = new FileAlreadyExistsException(file.toString(), null,
			"something already exists at this path, and CAT creates this file only where nothing exists, so that a " +
				"symbolic link cannot redirect what CAT writes. Try again.");
		refusal.initCause(cause);
		return refusal;
	}

	/**
	 * Returns a file's POSIX attribute view, without following symbolic links.
	 *
	 * @param file a file
	 * @return the view, or {@code null} if the file's file system has no POSIX permissions
	 */
	private static PosixFileAttributeView posixView(Path file)
	{
		if (!hasModes(file))
			return null;
		return file.getFileSystem().provider().getFileAttributeView(file, PosixFileAttributeView.class,
			LinkOption.NOFOLLOW_LINKS);
	}

	/**
	 * Prevents construction of this static utility.
	 */
	private PortableFiles()
	{
	}
}
