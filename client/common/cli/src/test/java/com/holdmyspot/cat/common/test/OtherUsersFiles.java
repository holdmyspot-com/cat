package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Optional;

/**
 * Finds files of the system that another user than the one who runs a test owns.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class OtherUsersFiles
{
	/**
	 * Files that Linux gives an owner of their own and that not every user may read: the password hashes, which a sandbox
	 * or a container may leave out, and the kernel's log, which Linux shows in every {@code /proc}.
	 */
	private static final List<Path> PRIVATE_FILES = List.of(Path.of("/etc/shadow"), Path.of("/proc/kmsg"));

	/**
	 * Prevents construction.
	 */
	private OtherUsersFiles()
	{
	}

	/**
	 * Returns a file that another user owns and that not every user may read.
	 *
	 * @param ownFile a file or folder that the user who runs the test owns
	 * @return the file, which is a regular file, or empty if this system has no such file that the check knows of
	 * @throws NullPointerException if {@code ownFile} is null
	 * @throws IOException          if the owner or the permissions of a file cannot be read
	 */
	public static Optional<Path> findPrivateFile(Path ownFile) throws IOException
	{
		requireThat(ownFile, "ownFile").isNotNull();
		for (Path file : PRIVATE_FILES)
		{
			if (Files.isRegularFile(file) && !Files.getOwner(file).equals(Files.getOwner(ownFile)) &&
				!Files.getPosixFilePermissions(file).contains(PosixFilePermission.OTHERS_READ))
			{
				return Optional.of(file);
			}
		}
		return Optional.empty();
	}
}
