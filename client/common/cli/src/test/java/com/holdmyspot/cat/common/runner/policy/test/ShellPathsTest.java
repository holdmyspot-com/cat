package com.holdmyspot.cat.common.runner.policy.test;

import com.holdmyspot.cat.common.runner.policy.ShellPaths;
import java.util.Optional;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests how {@link ShellPaths} reads a path that the shell of Git for Windows writes with a drive letter.
 */
public final class ShellPathsTest
{
	/**
	 * Returns paths whose first folder is a drive's letter.
	 *
	 * @return each path as a shell writes it, and the Windows path that it names
	 */
	@DataProvider
	public static Object[][] pathsNamingDrive()
	{
		return new Object[][]
		{
			{"/c/keys/key", "C:/keys/key"},
			{"/D/keys/my key", "D:/keys/my key"},
			{"/c/", "C:/"}
		};
	}

	/**
	 * Verifies that a path whose first folder is a drive's letter is read as a path on that drive.
	 *
	 * @param shellPath the path as a shell writes it
	 * @param drivePath the Windows path that it names
	 */
	@Test(dataProvider = "pathsNamingDrive")
	public void readsFirstLetterAsDrive(String shellPath, String drivePath)
	{
		requireThat(ShellPaths.findDrivePath(shellPath), "drivePath").isEqualTo(Optional.of(drivePath));
	}

	/**
	 * Returns paths that name no drive in the way that the shell of Git for Windows writes one.
	 *
	 * @return each path
	 */
	@DataProvider
	public static Object[][] pathsNamingNoDrive()
	{
		return new Object[][]
		{
			// A first folder of more than one letter, or a network share, is no drive
			{"/tmp/key"},
			{"/cd/x"},
			{"//server/x"},
			// Nothing follows the letter
			{"/c"},
			// Not written as a path from the root
			{"C:/x"},
			{"keys/key"},
			{"ac/key"}
		};
	}

	/**
	 * Verifies that a path that names no drive has no Windows path.
	 *
	 * @param shellPath the path as a shell writes it
	 */
	@Test(dataProvider = "pathsNamingNoDrive")
	public void readsNoDriveFromOtherPaths(String shellPath)
	{
		requireThat(ShellPaths.findDrivePath(shellPath), "drivePath").isEqualTo(Optional.empty());
	}
}
