package com.holdmyspot.cat.common.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Spells folders as relative {@code PATH} entries, for tests of how CAT treats such an entry.
 */
public final class RelativePathEntries
{
	/**
	 * The number of steps to the parent folder with which an entry begins, far more than the depth of any folder that
	 * tests run from.
	 */
	private static final int PARENT_STEPS = 64;

	/**
	 * Prevents instantiation.
	 */
	private RelativePathEntries()
	{
	}

	/**
	 * Returns a relative {@code PATH} entry that names a folder. It takes more steps to the parent than a working folder
	 * is deep, which stay at the root once there, and then names the folder from the root, so that a test gets a relative
	 * entry without depending on how deep the folder that it runs from is. Steps to the parent do not leave a Windows
	 * drive, and a test can run from another drive than the folder's, so the entry for a folder on a Windows drive
	 * begins with that drive, as in {@code C:../../Temp}. Such a drive-relative entry is relative too.
	 *
	 * @param folder an existing absolute folder of a POSIX file system or of a Windows drive
	 * @return the relative entry
	 * @throws NullPointerException     if {@code folder} is null
	 * @throws IOException              if the entry names no file
	 * @throws IllegalArgumentException if the entry names another file than {@code folder}
	 */
	public static String naming(Path folder) throws IOException
	{
		Path root = folder.getRoot();
		// A Windows root is a drive and a separator, and the separator would make the entry absolute. A POSIX root is only
		// the separator, which leaves no drive.
		String rootText = root.toString();
		String drive = rootText.substring(0, rootText.length() - 1);
		String entry = drive + "../".repeat(PARENT_STEPS) + root.relativize(folder);
		requireThat(Files.isSameFile(Path.of(entry), folder), "namesFolder").isTrue();
		return entry;
	}
}
