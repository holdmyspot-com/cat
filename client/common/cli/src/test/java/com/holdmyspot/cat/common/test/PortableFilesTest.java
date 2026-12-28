package com.holdmyspot.cat.common.test;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Verifies that {@link PortableFiles} creates new files, reads and sets file modes and forces directories, on file
 * systems with and without POSIX permissions.
 */
public final class PortableFilesTest
{
	private static final Set<PosixFilePermission> WRITABLE = Set.copyOf(PosixFilePermissions.fromString("rw-r--r--"));
	private static final Set<PosixFilePermission> READ_ONLY = Set.copyOf(PosixFilePermissions.fromString("r--r--r--"));
	private static final Set<PosixFilePermission> EXECUTABLE = Set.copyOf(PosixFilePermissions.fromString("rwxr-xr-x"));

	/**
	 * Creates the test fixture.
	 */
	public PortableFilesTest()
	{
	}

	/**
	 * Verifies that a file given the mode {@code rw-r--r--} reads back with that mode on every file system.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsWritableMode() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("portable-files-"));
			Path file = Files.writeString(directory.resolve("file.txt"), "content");

			PortableFiles.setMode(file, WRITABLE);

			requireThat(PortableFiles.mode(file), "mode").isEqualTo(WRITABLE);
		}
	}

	/**
	 * Verifies that a file whose name ends with an extension that Windows runs, in any letter case, reads back as
	 * executable on every file system.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsExecutableModeOfWindowsProgram() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("portable-files-"));
			Path file = Files.writeString(directory.resolve("tool.Cmd"), "@echo off");

			PortableFiles.setMode(file, EXECUTABLE);

			requireThat(PortableFiles.mode(file), "mode").isEqualTo(EXECUTABLE);
		}
	}

	/**
	 * Verifies that a mode that removes write access applies only where the file system has POSIX permissions, and
	 * that the file can be deleted either way.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void setsModeOnlyWhereSupported() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("portable-files-"));
			Path file = Files.writeString(directory.resolve("file.txt"), "content");
			Set<PosixFilePermission> expected = WRITABLE;
			if (PortableFiles.hasModes(file))
				expected = READ_ONLY;

			PortableFiles.setMode(file, READ_ONLY);

			requireThat(PortableFiles.mode(file), "mode").isEqualTo(expected);
			Files.delete(file);
		}
	}

	/**
	 * Verifies that forcing a directory to the storage device succeeds on every file system.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void forcesDirectory() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("portable-files-"));

			PortableFiles.forceDirectory(directory);
		}
	}

	/**
	 * Verifies that creating a file in a directory that denies the current user new files reports the denied access, not
	 * an existing entry, when nothing exists at the file's path.
	 *
	 * @throws IOException if the file cannot be created, as expected
	 */
	@Test(expectedExceptions = AccessDeniedException.class)
	public void createNewReportsDeniedAccess() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("portable-files-"));
			denyNewFiles(directory);

			PortableFiles.createNew(directory.resolve("file.txt")).close();
		}
	}

	/**
	 * Takes away the permission to create files in a directory. A file system without POSIX permissions gets an
	 * access-control entry that denies the current user that permission instead.
	 *
	 * @param directory a directory that the current user created
	 * @throws IOException if the directory's permissions cannot be changed
	 */
	private static void denyNewFiles(Path directory) throws IOException
	{
		if (PortableFiles.hasModes(directory))
		{
			Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("r-xr-xr-x"));
			return;
		}
		AclFileAttributeView view = Files.getFileAttributeView(directory, AclFileAttributeView.class);
		List<AclEntry> entries = new ArrayList<>(view.getAcl());
		// The current user created the directory, so its owner is that user or a group of that user
		entries.addFirst(AclEntry.newBuilder().
			setType(AclEntryType.DENY).
			setPrincipal(Files.getOwner(directory)).
			setPermissions(AclEntryPermission.ADD_FILE).
			build());
		view.setAcl(entries);
	}
}
