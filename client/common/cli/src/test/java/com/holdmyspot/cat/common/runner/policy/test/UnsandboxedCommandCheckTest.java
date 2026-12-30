package com.holdmyspot.cat.common.runner.policy.test;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.UnsandboxedCommandCheck;
import com.holdmyspot.cat.common.test.WindowsShares;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Tests that {@link UnsandboxedCommandCheck} refuses the arguments of a command that name a file or folder that a
 * sandboxed session's commands may change, and on Windows those that hold a path which names no drive. A test of the
 * former runs the command in the folder {@code project} of a temporary directory, which the session's commands may
 * write; the folder {@code shared} beside it they may not.
 */
public final class UnsandboxedCommandCheckTest
{
	private static final String RECOVERY = "Name a file that the session cannot write";

	/**
	 * Creates the test.
	 */
	public UnsandboxedCommandCheckTest()
	{
	}

	/**
	 * Returns arguments that name a file or folder that the session's commands may change, each with the path of that
	 * file or folder relative to the project. {@code %s} stands for the project's absolute path.
	 *
	 * @return each argument and the path that the refusal names
	 */
	@DataProvider
	public Object[][] argumentsNamingWritableEntries()
	{
		return new Object[][]
			{
				{"key", "key"},
				{"conf", "conf"},
				{"--file=key", "key"},
				{"--dir=conf", "conf"},
				{"-Fkey", "key"},
				{"-Path:key", "key"},
				{"--path:conf", "conf"},
				{"-sFkey", "key"},
				{"-Fssh.cfg", "ssh.cfg"},
				{"-Cconf", "conf"},
				{"-K%s/key", "key"},
				{"-F~/key", "key"},
				// The folder before the .. decides what it leads to, and the session's commands may replace that folder
				{"conf/../../shared/key", "conf/../../shared/key"}
			};
	}

	/**
	 * Verifies that an argument that names a file or folder that the session's commands may change is refused, whether
	 * the argument names it as a whole, after {@code =} or attached to a short option.
	 *
	 * @param argument the argument
	 * @param named    the path that the refusal names, relative to the project
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "argumentsNamingWritableEntries")
	public void refusesArgumentNamingWritableEntry(String argument, String named) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = createFolders(cleanup);
			String word = argument.formatted(project);

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
				() -> check(project, List.of(project), word));

			requireThat(refusal.getMessage(), "message").
				contains("The argument " + word + " names " + project.resolve(named) + ". " + RECOVERY);
		}
	}

	/**
	 * Returns arguments that name nothing that the session's commands may change. {@code %s} stands for the project's
	 * absolute path.
	 *
	 * @return each argument
	 */
	@DataProvider
	public Object[][] argumentsNamingNothingWritable()
	{
		return new Object[][]
			{
				{""},
				{"--"},
				{"-v"},
				{"--file="},
				{"missing"},
				{"--file=missing"},
				{"-Fmissing"},
				{"-K%s/missing"},
				// Leads out of the project without passing through a folder of it
				{"../shared/key"}
			};
	}

	/**
	 * Verifies that an argument that names nothing that the session's commands may change passes.
	 *
	 * @param argument the argument
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the argument is refused
	 */
	@Test(dataProvider = "argumentsNamingNothingWritable")
	public void acceptsArgumentNamingNothingWritable(String argument) throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = createFolders(cleanup);

			check(project, List.of(project), argument.formatted(project));
		}
	}

	/**
	 * Verifies that a relative name is not checked for a command that runs in no folder that the caller knows.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the argument is refused
	 */
	@Test
	public void acceptsRelativeNameWithoutFolders() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = createFolders(cleanup);

			check(project, List.of(), "key");
		}
	}

	/**
	 * Returns arguments with the platform on which each names every path by its drive or needs none, so that the check of
	 * named drives passes it: a path under a drive, a relative path, the null device {@code /dev/null}, and on a platform
	 * other than Windows any path.
	 *
	 * @return each argument and the platform
	 */
	@DataProvider
	public Object[][] argumentsNamingNeededDrives()
	{
		return new Object[][]
			{
				{"/c/keys/key", Platform.WINDOWS_X64},
				{"-F/c/keys/key", Platform.WINDOWS_X64},
				{"C:/keys/key", Platform.WINDOWS_X64},
				{"keys/key", Platform.WINDOWS_X64},
				{"/dev/null", Platform.WINDOWS_X64},
				{"--config=/dev/null", Platform.WINDOWS_X64},
				{"/tmp/key", Platform.LINUX_X64}
			};
	}

	/**
	 * Verifies that the check of named drives accepts an argument whose paths the platform reads without folders that
	 * only one program knows.
	 *
	 * @param argument the argument
	 * @param platform the platform that the command runs on
	 * @throws PolicyRefusal if the argument is refused
	 */
	@Test(dataProvider = "argumentsNamingNeededDrives")
	public void acceptsPathWithNeededDrive(String argument, Platform platform) throws PolicyRefusal, IOException
	{
		drivesCheck(true).requireNamedDrives(List.of(argument), driveFolders(), platform);
	}

	/**
	 * Verifies that on Windows, an argument that holds a path that starts with {@code /} and names no drive is refused
	 * for a session with a sandbox and accepted for one without.
	 *
	 * @throws PolicyRefusal if the session without a sandbox is refused
	 */
	@Test
	public void refusesPathWithoutDrive() throws PolicyRefusal, IOException
	{
		drivesCheck(false).requireNamedDrives(List.of("--file=/tmp/key"), driveFolders(),
				Platform.WINDOWS_X64);

		PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
			() -> drivesCheck(true).requireNamedDrives(List.of("--file=/tmp/key"), driveFolders(),
				Platform.WINDOWS_X64));

		requireThat(refusal.reason(), "reason").contains("--file=/tmp/key holds the path /tmp/key, which names no drive");
		requireThat(refusal.getMessage(), "message").doesNotContain("two words");
	}

	/**
	 * Returns paths that name no drive and that resemble the null device's name.
	 *
	 * @return each path
	 */
	@DataProvider
	public Object[][] pathsResemblingNullDevice()
	{
		return new Object[][]{{"/dev/nul"}, {"/dev/null/key"}, {"/dev/NULL"}, {"/dev/zero"}, {"/null"}};
	}

	/**
	 * Verifies that on Windows, a path without a drive other than {@code /dev/null} is refused for a session with a
	 * sandbox, however much it resembles that name.
	 *
	 * @param path the path
	 */
	@Test(dataProvider = "pathsResemblingNullDevice")
	public void refusesPathResemblingNullDevice(String path) throws IOException
	{
		PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
			() -> drivesCheck(true).requireNamedDrives(List.of(path), driveFolders(),
				Platform.WINDOWS_X64));

		requireThat(refusal.reason(), "reason").contains("holds the path " + path + ", which names no drive");
	}

	/**
	 * Verifies that on Windows, an argument that names {@code /dev/null} is refused when a sandboxed session's commands
	 * may create or write {@code \\dev\\null} on the drive that the command runs on, which a program that is not of
	 * Git for Windows reads under that name, and accepted when they may not.
	 *
	 * @param argument the argument
	 * @throws PolicyRefusal if the argument is refused where it must pass
	 * @throws IOException   if a path cannot be read
	 */
	@Test(dataProvider = "argumentsNamingNullDevice")
	public void refusesCreatableNullDeviceFile(String argument) throws PolicyRefusal, IOException
	{
		Path folder = driveFolders().getFirst();
		Path devices = folder.getRoot().resolve("dev");
		ParentPolicy session = new ParentPolicy(true, List.of(devices), List.of(), List.of(), List.of(), HostAccess.NONE,
			false, List.of());
		UnsandboxedCommandCheck check = new UnsandboxedCommandCheck(Map.of(), List.of(session), "the command");

		drivesCheck(true).requireNamedDrives(List.of(argument), driveFolders(), Platform.WINDOWS_X64);
		check.requireNamedDrives(List.of(argument), driveFolders(), Platform.LINUX_X64);
		PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
			() -> check.requireNamedDrives(List.of(argument), driveFolders(), Platform.WINDOWS_X64));

		requireThat(refusal.getMessage(), "message").contains(devices.resolve("null").toString());
	}

	/**
	 * Returns arguments that name the null device.
	 *
	 * @return each argument
	 */
	@DataProvider
	public static Object[][] argumentsNamingNullDevice()
	{
		return new Object[][]{{"/dev/null"}, {"--config=/dev/null"}, {"-F/dev/null"}};
	}

	/**
	 * Returns the folders of a command for the checks of drives.
	 *
	 * @return the temporary folder
	 */
	private static List<Path> driveFolders()
	{
		return List.of(Path.of(System.getProperty("java.io.tmpdir")));
	}

	/**
	 * Returns words that hold a path that starts with two separators.
	 *
	 * @return each word
	 */
	@DataProvider
	public Object[][] wordsHoldingUncPath()
	{
		return new Object[][]
			{
				{"\\\\localhost\\C$\\tools\\print-key.exe"},
				{"//localhost/C$/tools/print-key"},
				{"--key=\\\\server\\share\\key"},
				{"-F\\/server\\share"}
			};
	}

	/**
	 * Verifies that on Windows, a word that holds a path that starts with two separators of either kind is refused for a
	 * session with a sandbox and accepted for one without.
	 *
	 * @param word the word
	 * @throws PolicyRefusal if the session without a sandbox or the other platform is refused
	 */
	@Test(dataProvider = "wordsHoldingUncPath")
	public void refusesUncPathUnderSandbox(String word) throws PolicyRefusal, IOException
	{
		drivesCheck(false).requireNoUncPaths(List.of(word), Platform.WINDOWS_X64);
		drivesCheck(true).requireNoUncPaths(List.of(word), Platform.LINUX_X64);
		drivesCheck(true).requireNoUncPaths(List.of("sh", "C:/tools/print-key.exe", "//"), Platform.WINDOWS_X64);

		PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
			() -> drivesCheck(true).requireNoUncPaths(List.of(word), Platform.WINDOWS_X64));
		PolicyRefusal argumentRefusal = expectThrows(PolicyRefusal.class,
			() -> drivesCheck(true).requireNamedDrives(List.of(word), driveFolders(),
				Platform.WINDOWS_X64));

		requireThat(refusal.reason(), "reason").contains(word).contains("starts with two separators");
		requireThat(argumentRefusal.reason(), "reason").contains(word).contains("starts with two separators");
	}

	/**
	 * Verifies that on Windows, the drive path of a short option is refused as a path that names no drive, because a
	 * program may read the text after the option's colon by itself, and that the refusal tells how to write the option
	 * and its path so that they pass.
	 */
	@Test
	public void refusesDrivePathOfShortOption() throws IOException
	{
		PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
			() -> drivesCheck(true).requireNamedDrives(List.of("-FC:/keys/key"), driveFolders(),
				Platform.WINDOWS_X64));

		requireThat(refusal.getMessage(), "message").contains("holds the path /keys/key").
			contains("write them as two words (-F C:/Keys/key)");
	}

	/**
	 * Returns patterns whose files the session's commands may create: the pattern's leading folder, or a folder that it
	 * matches, lies in the project.
	 *
	 * @return each pattern
	 */
	@DataProvider
	public static Object[][] patternsOfWritableFolders()
	{
		return new Object[][]{{"*.none"}, {".items[0]"}, {"conf/*.none"}, {"missing/*"}, {"../shared/../project/?x"},
			{"../*/none"}, {"~/conf/*"}};
	}

	/**
	 * Verifies that on Windows, a pattern that matches nothing is refused when the session's commands may create a file
	 * that it matches.
	 *
	 * @param pattern the pattern
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "patternsOfWritableFolders")
	public void refusesPatternOfWritableFolder(String pattern) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = createFolders(cleanup);

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
				() -> checkPattern(project, pattern, Set.of()));

			requireThat(refusal.getMessage(), "message").contains(pattern).contains(RECOVERY);
		}
	}

	/**
	 * Verifies that on Windows, a pattern that matches nothing passes when the session's commands may create no file that
	 * it matches, and that the text that a shell receives as code passes.
	 *
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if a word is refused
	 */
	@Test
	public void acceptsPatternOfProtectedFolder() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = createFolders(cleanup);

			checkPattern(project, "../shared/x*", Set.of());
			checkPattern(project, "cat keys *", Set.of("cat keys *"));
			// Any file of the folder may match a pattern that starts with a wildcard
			expectThrows(SessionRefusedException.class, () -> checkPattern(project, "../shared/*.none", Set.of()));
		}
	}

	/**
	 * Verifies that on Windows, a folder that the session's commands may write is refused before its entries are read,
	 * also when a file of it matches the pattern.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWritableFolderBeforeListingIt() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = createFolders(cleanup);

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class, () -> checkPattern(project, "k*", Set.of()));

			requireThat(refusal.getMessage(), "message").contains("k*").contains(project.toString()).contains(RECOVERY);
		}
	}

	/**
	 * Verifies that on Windows, an argument that names a path of another drive's current folder is refused with a reason
	 * instead of failing when the check reads it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesNameOfOtherDriveOnWindows() throws IOException
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows reads Q:key as a path of drive Q");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = createFolders(cleanup);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> check(project, List.of(project), "Q:key"));

			requireThat(refusal.getMessage(), "message").contains("Q:key").contains("Q:/Keys/key");
		}
	}

	/**
	 * Verifies that on Windows, a session with a sandbox is refused a folder that a symbolic link leads to a share, while
	 * a session without a sandbox is not.
	 *
	 * @throws IOException   if the fixture cannot be written
	 * @throws PolicyRefusal if the session without a sandbox is refused the folder
	 */
	@Test
	public void refusesFolderLinkedToShare() throws IOException, PolicyRefusal
	{
		// Requirement: R-I300
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-linked-folder-")).toRealPath();
			Path share = WindowsShares.adminShare(Files.createDirectory(root.resolve("folder")));
			Path link = Files.createSymbolicLink(root.resolve("link"), share);
			drivesCheck(false).requireNoUncFolders(List.of(link), Platform.current());

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
				() -> drivesCheck(true).requireNoUncFolders(List.of(link), Platform.current()));

			requireThat(refusal.reason(), "reason").contains(link.toString()).contains("starts with two separators");
		}
	}

	/**
	 * Returns a check of a command for one session.
	 *
	 * @param sandboxed indicates whether the session has a sandbox
	 * @return the check
	 */
	private static UnsandboxedCommandCheck drivesCheck(boolean sandboxed)
	{
		ParentPolicy session = ParentPolicy.UNSANDBOXED;
		if (sandboxed)
		{
			session = new ParentPolicy(true, List.of(), List.of(), List.of(), List.of(), HostAccess.NONE, false,
				List.of());
		}
		return new UnsandboxedCommandCheck(Map.of(), List.of(session), "the command");
	}

	/**
	 * Creates the project, which holds the files {@code key} and {@code ssh.cfg} and the folder {@code conf}, and the
	 * folder {@code shared} beside it, which holds the file {@code key}.
	 *
	 * @param cleanup removes the temporary directory
	 * @return the project's real path
	 * @throws IOException if a folder or a file cannot be created
	 */
	private static Path createFolders(TemporaryDirectories cleanup) throws IOException
	{
		Path root = cleanup.add(Files.createTempDirectory("cat-command-")).toRealPath();
		Path project = Files.createDirectory(root.resolve("project"));
		Files.writeString(project.resolve("key"), "key");
		Files.writeString(project.resolve("ssh.cfg"), "Host *");
		Files.createDirectory(project.resolve("conf"));
		Path shared = Files.createDirectory(root.resolve("shared"));
		Files.writeString(shared.resolve("key"), "key");
		return project;
	}

	/**
	 * Checks one argument of a command for a session whose commands may write the project. A {@code ~/} path stands for
	 * a file of the project.
	 *
	 * @param project  the project
	 * @param folders  the folders in which the command reads its relative names
	 * @param argument the argument
	 * @throws IOException   if a path cannot be resolved
	 * @throws PolicyRefusal if the argument is refused
	 */
	private static void check(Path project, List<Path> folders, String argument) throws IOException, PolicyRefusal
	{
		ParentPolicy session = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
			HostAccess.NONE, false, List.of());
		UnsandboxedCommandCheck check = new UnsandboxedCommandCheck(Map.of(), List.of(session), "the command");

		check.requireUnchangeableArguments(List.of(argument), folders, name -> findNamedFile(name, project), RECOVERY);
	}

	/**
	 * Checks the pattern of one word of a command that runs in the project on Windows, for a session whose commands may
	 * write the project.
	 *
	 * @param project    the project, which is also the home folder
	 * @param word       the word
	 * @param shellCodes the texts that shells of the command receive as code
	 * @throws IOException   if a path cannot be resolved
	 * @throws PolicyRefusal if the word is refused
	 */
	private static void checkPattern(Path project, String word, Set<String> shellCodes)
		throws IOException, PolicyRefusal
	{
		ParentPolicy session = new ParentPolicy(true, List.of(project), List.of(), List.of(), List.of(),
			HostAccess.NONE, false, List.of());
		UnsandboxedCommandCheck check = new UnsandboxedCommandCheck(Map.of(), List.of(session), "the command");

		check.requireUnchangeablePatterns(List.of(word), shellCodes, List.of(project),
			name -> findNamedFile(name, project), Platform.WINDOWS_X64, RECOVERY);
	}

	/**
	 * Returns the file that a name stands for when it is not a relative path, as a caller of the check decides it.
	 *
	 * @param name the name
	 * @param home the folder that a {@code ~/} path starts from
	 * @return the file, or empty for a relative path
	 */
	private static Optional<Path> findNamedFile(String name, Path home)
	{
		if (name.startsWith("~/"))
			return Optional.of(home.resolve(name.substring(2)));
		try
		{
			return Optional.of(Path.of(name)).filter(Path::isAbsolute);
		}
		catch (InvalidPathException _)
		{
			// Windows rejects some parts of an option as a path, such as one that starts with a colon
			return Optional.empty();
		}
	}
}
