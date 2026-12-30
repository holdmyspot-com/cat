package com.holdmyspot.cat.common.test;

import com.holdmyspot.cat.common.Platform;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import org.testng.SkipException;

/**
 * Names folders of a test by paths that lead to a share. On Windows, such a path reaches a folder of a drive over the
 * drive's administrative share, such as {@code \\localhost\C$\Users} for {@code C:\Users}, so that a test can use a
 * share that exists.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class WindowsShares
{
	/**
	 * Prevents instantiation.
	 */
	private WindowsShares()
	{
	}

	/**
	 * Returns a path that starts with two separators, so that a test of a refusal of shares also runs where there is no
	 * share. On Windows, the path leads to a folder through the administrative share of its drive. Another platform has
	 * no path that names a share, so the path there is {@code /\server\share/} followed by the folder's name, and it
	 * names nothing: a Unix platform reads two slashes as one, while it keeps the backslash.
	 *
	 * @param folder an existing folder below the root of a drive or of the file system, named by its absolute path
	 * @return the path
	 * @throws NullPointerException if {@code folder} is null
	 * @throws SkipException        if the platform is Windows and the account may not open the drive's administrative
	 *                              share
	 * @throws IOException          if the folder cannot be read through the share for another reason
	 */
	public static Path pathOnShare(Path folder) throws IOException
	{
		if (Platform.current().isWindows())
			return adminShare(folder);
		return Path.of("/\\server\\share").resolve(folder.getFileName());
	}

	/**
	 * Returns the path of a folder through the administrative share of its drive.
	 *
	 * @param folder an existing folder on a drive, named by its absolute path
	 * @return the folder's path below {@code \\localhost\<drive>$}
	 * @throws NullPointerException if {@code folder} is null
	 * @throws SkipException        if the platform is not Windows, or the account may not open the drive's
	 *                              administrative share
	 * @throws IOException          if the folder cannot be read through the share for another reason
	 */
	public static Path adminShare(Path folder) throws IOException
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows names a share by a path");
		String drive = folder.getRoot().toString().substring(0, 1);
		Path share = Path.of("\\\\localhost\\" + drive + "$").resolve(folder.getRoot().relativize(folder));
		try
		{
			Files.readAttributes(share, BasicFileAttributes.class);
		}
		catch (AccessDeniedException _)
		{
			throw new SkipException("This account may not open the administrative share of drive " + drive);
		}
		return share;
	}
}
