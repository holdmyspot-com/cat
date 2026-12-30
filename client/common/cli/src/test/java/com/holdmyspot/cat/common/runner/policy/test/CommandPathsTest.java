package com.holdmyspot.cat.common.runner.policy.test;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.CommandPaths;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Tests how {@link CommandPaths} reads the paths that the words of a command name.
 */
public final class CommandPathsTest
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
			// The .. leads back to the drive's root and not above it
			{"/c/keys/../key", "C:/keys/../key"},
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
		requireThat(CommandPaths.findDrivePath(shellPath), "drivePath").isEqualTo(Optional.of(drivePath));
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
			{"ac/key"},
			// A .. that climbs above the drive's root leads out of the drive
			{"/c/../tmp/key"},
			{"/c/keys/../../tmp/key"},
			{"/c/./.."}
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
		requireThat(CommandPaths.findDrivePath(shellPath), "drivePath").isEqualTo(Optional.empty());
	}

	/**
	 * Returns words that name a path under the home folder, each with the platform and the path below that folder.
	 *
	 * @return each word, platform and path
	 */
	@DataProvider
	public static Object[][] wordsNamingHomeFolder()
	{
		return new Object[][]
		{
			{"~/keys/key", Platform.LINUX_X64, "keys/key"},
			{"~//key", Platform.LINUX_X64, "key"},
			{"~/keys/key", Platform.WINDOWS_X64, "keys/key"},
			{"~\\keys\\key", Platform.WINDOWS_X64, "keys\\key"},
			{"~\\\\key", Platform.WINDOWS_X64, "key"},
			{"~/\\key", Platform.WINDOWS_X64, "key"}
		};
	}

	/**
	 * Verifies that a path under the home folder is read as the path below that folder, with either separator after the
	 * {@code ~} on Windows.
	 *
	 * @param word     the word
	 * @param platform the platform that reads it
	 * @param below    the path below the home folder
	 */
	@Test(dataProvider = "wordsNamingHomeFolder")
	public void readsPathBelowHomeFolder(String word, Platform platform, String below)
	{
		requireThat(CommandPaths.findHomeRelative(word, platform), "below").isEqualTo(Optional.of(below));
	}

	/**
	 * Returns words that name no path under the home folder.
	 *
	 * @return each word and the platform
	 */
	@DataProvider
	public static Object[][] wordsNamingNoHomeFolder()
	{
		return new Object[][]
		{
			// A backslash is part of a file's name outside Windows
			{"~\\key", Platform.LINUX_X64},
			// Another user's home folder, or no ~ at the start
			{"~user/key", Platform.WINDOWS_X64},
			{"./~/key", Platform.WINDOWS_X64},
			{"~", Platform.WINDOWS_X64}
		};
	}

	/**
	 * Verifies that a word that names no path under the home folder has no path below it.
	 *
	 * @param word     the word
	 * @param platform the platform that reads it
	 */
	@Test(dataProvider = "wordsNamingNoHomeFolder")
	public void readsNoPathBelowHomeFolder(String word, Platform platform)
	{
		requireThat(CommandPaths.findHomeRelative(word, platform), "below").isEqualTo(Optional.empty());
	}

	/**
	 * Returns names that start with two separators and go on to name something on a share or a device.
	 *
	 * @return each name
	 */
	@DataProvider
	public static Object[][] uncPaths()
	{
		return new Object[][]
		{
			{"\\\\localhost\\C$\\keys\\key"},
			{"//localhost/C$/keys/key"},
			{"\\/server/share"},
			{"/\\server\\share\\key"},
			{"\\\\.\\C:\\keys\\key"},
			// A shell's quoted word, which still holds each backslash doubled
			{"\\\\\\\\server\\\\share"}
		};
	}

	/**
	 * Verifies that a name with two separators ahead of a host and more is read as a path on a share or a device.
	 *
	 * @param name the name
	 */
	@Test(dataProvider = "uncPaths")
	public void readsTwoSeparatorsAsUncPath(String name)
	{
		requireThat(CommandPaths.isUncPath(name), "isUncPath").isTrue();
	}

	/**
	 * Returns names that are no path on a share or a device.
	 *
	 * @return each name
	 */
	@DataProvider
	public static Object[][] otherPaths()
	{
		return new Object[][]
		{
			// Nothing follows a host, as in an escape of a program's pattern or the default operator of jq
			{"\\\\n"},
			{"\\\\"},
			{"//"},
			{"\\\\server"},
			{"\\\\server\\"},
			// One separator, or a drive
			{"\\keys\\key"},
			{"C:\\keys\\key"},
			{"keys//key"}
		};
	}

	/**
	 * Verifies that a name without two separators ahead of a host and more is read as no path on a share or a device.
	 *
	 * @param name the name
	 */
	@Test(dataProvider = "otherPaths")
	public void readsNoUncPathFromOtherNames(String name)
	{
		requireThat(CommandPaths.isUncPath(name), "isUncPath").isFalse();
	}

	/**
	 * Returns names by which CAT cannot tell which file Windows opens.
	 *
	 * @return each name
	 */
	@DataProvider
	public static Object[][] namesCatCannotCheck()
	{
		return new Object[][]
		{
			// A device path
			{"\\\\.\\C:\\keys\\key"},
			{"//?/C:/keys/key"},
			{"\\??\\C:\\keys\\key"},
			// The index through which a folder's files are read
			{"C:\\keys::$INDEX_ALLOCATION\\key"},
			{"keys::$INDEX_ALLOCATION\\key"},
			// A content stream of a file on a drive or a share that does not exist
			{"C:\\keys\\key::$DATA"},
			{"c:/keys/key::$data"},
			{"C:\\My Keys\\secret key::$DATA"},
			{"\\\\server\\share\\key::$DATA"},
			{"C:\\keys\\key:token"},
			{"C:\\keys\\key:token:$DATA"},
			{"/c/keys/key:token"},
			// Another stream type, on a path of any form
			{"keys\\key::$BITMAP"},
			{"~/keys/key::$BITMAP"},
			{"\\keys\\key::$BITMAP"},
			{"/c/keys/key::$BITMAP"},
			{"keys\\key::$BITMAP. ."}
		};
	}

	/**
	 * Verifies that on Windows, a name by which CAT cannot tell which file is opened is refused.
	 *
	 * @param name the name
	 */
	@Test(dataProvider = "namesCatCannotCheck")
	public void refusesNameThatCannotBeChecked(String name)
	{
		SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
			() -> CommandPaths.toOpenedName(name, Platform.WINDOWS_X64));

		requireThat(refusal.getMessage(), "refusal").contains(name).contains("C:/Keys/key");
	}

	/**
	 * Returns names by which Windows opens a file although Java reads them as no path, each with the file's name.
	 *
	 * @return each name and the name of the file that it opens
	 */
	@DataProvider
	public static Object[][] namesOpeningAnotherName()
	{
		return new Object[][]
		{
			// The content stream of a file
			{"keys\\key::$DATA", "keys\\key"},
			{"\\keys\\key::$DATA", "\\keys\\key"},
			{"~/keys/key::$DATA", "~/keys/key"},
			{"C:key::$DATA", "C:key"},
			// Windows drops the blanks at a name's end
			{"C:\\My Keys\\key ", "C:\\My Keys\\key"},
			{"keys/key ::$DATA", "keys/key"},
			// Windows drops periods together with blanks at a name's end
			{"keys\\key::$DATA.", "keys\\key"},
			{"keys\\key::$DATA. .", "keys\\key"},
			{"\\keys\\key::$DATA .", "\\keys\\key"},
			{"~/keys/key::$DATA.", "~/keys/key"},
			{"keys/key. . .", "keys/key"},
			{"keys/key.::$DATA", "keys/key"},
			// Another stream of a file
			{"keys\\key:token", "keys\\key"},
			{"keys/key:token:$DATA", "keys/key"},
			{"C:key:token", "C:key"},
			{"D:key:token", "D:key"}
		};
	}

	/**
	 * Verifies that on Windows, a name by which a file is opened although Java reads it as no path is read as the name of
	 * that file, so that the file is checked.
	 *
	 * @param name   the name
	 * @param opened the name of the file that it opens
	 * @throws IOException if the name is refused
	 */
	@Test(dataProvider = "namesOpeningAnotherName")
	public void readsNameOfOpenedFile(String name, String opened) throws IOException
	{
		requireThat(CommandPaths.toOpenedName(name, Platform.WINDOWS_X64), "opened").isEqualTo(opened);
	}

	/**
	 * Verifies that on Windows, another stream of an existing file that is named from a drive is read as that file.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void readsStreamOfExistingFileOnWindows() throws IOException
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows names a file from a drive and reads its streams");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-command-")).toRealPath();
			Path key = Files.writeString(root.resolve("key"), "key");

			requireThat(CommandPaths.toOpenedName(key + ":token", Platform.WINDOWS_X64), "opened").
				isEqualTo(key.toString());
		}
	}

	/**
	 * Returns names that Java reads as the path of the file that Windows opens, or by which Windows opens no file.
	 *
	 * @return each name
	 */
	@DataProvider
	public static Object[][] namesCheckedAsTheyStand()
	{
		return new Object[][]
		{
			// Ordinary paths
			{"C:\\keys\\key"},
			{"C:key"},
			{"D:"},
			// The folder itself and its parent
			{"."},
			{".."},
			{"keys\\."},
			{"keys/.."},
			{"C:.."},
			{"\\\\server\\share\\key"},
			{"https://example.com/token?scope=a"},
			// A pattern of an editing program, which holds more colons than a file's stream does
			{"s:a:b:"},
			{"s:.*::"},
			// Code of a shell, which no file's name holds
			{"C:/tools/print-key.exe | jq ."},
			{"C:/tools/print-key.exe \"a?\""},
			// Two separators with nothing that names a file
			{"//"},
			{"//0"},
			{"\\\\n"}
		};
	}

	/**
	 * Verifies that on Windows, a name that needs no other reading stays as it is.
	 *
	 * @param name the name
	 * @throws IOException if the name is refused
	 */
	@Test(dataProvider = "namesCheckedAsTheyStand")
	public void keepsNameCheckedAsItStands(String name) throws IOException
	{
		requireThat(CommandPaths.toOpenedName(name, Platform.WINDOWS_X64), "opened").isEqualTo(name);
	}

	/**
	 * Verifies that outside Windows, where each of its characters is part of a file's name, a name stays as it is.
	 *
	 * @param name the name
	 * @throws IOException if the name is refused
	 */
	@Test(dataProvider = "namesCatCannotCheck")
	public void keepsEveryNameOutsideWindows(String name) throws IOException
	{
		requireThat(CommandPaths.toOpenedName(name, Platform.LINUX_X64), "opened").isEqualTo(name);
		CommandPaths.requireSameDrive(name, Path.of("/work"), Platform.LINUX_X64);
	}

	/**
	 * Verifies that on Windows, the text that a shell receives as code stays as it is, while another name is read as the
	 * file that it opens.
	 *
	 * @throws IOException if a name is refused
	 */
	@Test
	public void keepsShellCodeAsItStands() throws IOException
	{
		String code = "C:/tools/print-key.exe --port host:443";

		requireThat(CommandPaths.toOpenedNames(List.of(code, "keys\\key:token"), Set.of(code), Platform.WINDOWS_X64),
			"opened").isEqualTo(List.of(code, "keys\\key"));
	}

	/**
	 * Returns drive-relative names, each with a command's folder on another drive or on a share.
	 *
	 * @return each name, the folder and the letter of the name's drive
	 */
	@DataProvider
	public static Object[][] namesOnOtherDrive()
	{
		return new Object[][]
		{
			{"D:key", "C:\\work", "D"},
			{"d:keys\\key", "C:\\work", "D"},
			{"D:key::$DATA", "C:\\work", "D"},
			{"c:key", "\\\\server\\share\\work", "C"}
		};
	}

	/**
	 * Verifies that on Windows, a drive-relative name of another drive than the command's folder is refused.
	 *
	 * @param name   the name
	 * @param folder the command's folder
	 * @param drive  the letter of the name's drive
	 */
	@Test(dataProvider = "namesOnOtherDrive")
	public void refusesNameOnOtherDrive(String name, String folder, String drive)
	{
		SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
			() -> CommandPaths.requireSameDrive(name, Path.of(folder), Platform.WINDOWS_X64));

		requireThat(refusal.getMessage(), "refusal").contains(name).contains(drive + ":/Keys/key");
	}

	/**
	 * Verifies that the refusal of a drive-relative name tells a user whose argument is a parameter and its value, such
	 * as {@code -Method:Get}, which CAT reads as {@code d:Get}, to write them as two words.
	 */
	@Test
	public void tellsHowToPassParameterAndValue()
	{
		SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
			() -> CommandPaths.requireSameDrive("d:Get", Path.of("C:\\work"), Platform.WINDOWS_X64));

		requireThat(refusal.getMessage(), "refusal").contains("-Method:Get").contains("-Method Get");
	}

	/**
	 * Returns names that the command's folder and the name alone decide, for a folder on drive {@code C:}.
	 *
	 * @return each name
	 */
	@DataProvider
	public static Object[][] namesReadFromKnownFolder()
	{
		return new Object[][]
		{
			// Drive-relative on the folder's drive
			{"C:key"},
			{"c:keys\\key"},
			// Not drive-relative: a relative path, a path from a drive's root or a drive alone
			{"keys/key"},
			{"D:\\key"},
			{"D:/key"},
			{"D:"},
			// A pattern of an editing program, which names no file
			{"s:a:b:"},
			// More than one letter ahead of the colon
			{"ab:key"}
		};
	}

	/**
	 * Verifies that on Windows, a name whose reading CAT knows for a command's folder is accepted.
	 *
	 * @param name the name
	 * @throws IOException if the name is refused
	 */
	@Test(dataProvider = "namesReadFromKnownFolder")
	public void acceptsNameReadFromKnownFolder(String name) throws IOException
	{
		CommandPaths.requireSameDrive(name, Path.of("C:\\work"), Platform.WINDOWS_X64);
	}

	/**
	 * Returns paths, each with whether a command reads it from its folder on drive {@code C:}.
	 *
	 * @return each path and whether it is read from that folder
	 */
	@DataProvider
	public static Object[][] windowsPaths()
	{
		return new Object[][]
		{
			{"keys\\key", true},
			{"\\keys\\key", true},
			{"/c/keys/key", true},
			{"C:keys\\key", true},
			{"c:key", true},
			{"D:key", false},
			{"C:\\keys\\key", false},
			{"\\\\server\\share\\key", false}
		};
	}

	/**
	 * Verifies that on Windows, a path without a root, one whose root names no drive and a drive-relative path of the
	 * folder's drive are read from a command's folder.
	 *
	 * @param path             the path
	 * @param isReadFromFolder indicates whether the command reads it from the folder
	 */
	@Test(dataProvider = "windowsPaths")
	public void readsPathFromFolderOfItsDrive(String path, boolean isReadFromFolder)
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows reads these paths as paths with drives");

		requireThat(CommandPaths.isReadFromFolder(Path.of(path), Path.of("C:\\work")), "isReadFromFolder").
			isEqualTo(isReadFromFolder);
	}
}
