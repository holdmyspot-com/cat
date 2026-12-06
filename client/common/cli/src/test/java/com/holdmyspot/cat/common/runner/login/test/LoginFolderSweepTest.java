package com.holdmyspot.cat.common.runner.login.test;

import static com.holdmyspot.cat.common.runner.login.LoginFolderSweep.Outcome.LIVE;
import static com.holdmyspot.cat.common.runner.login.LoginFolderSweep.Outcome.NOT_A_FOLDER;
import static com.holdmyspot.cat.common.runner.login.LoginFolderSweep.Outcome.NOT_OURS;
import static com.holdmyspot.cat.common.runner.login.LoginFolderSweep.Outcome.REMOVED_ENDED;
import static com.holdmyspot.cat.common.runner.login.LoginFolderSweep.Outcome.REMOVED_UNMARKED;
import static com.holdmyspot.cat.common.runner.login.LoginFolderSweep.Outcome.TOO_NEW;
import static com.holdmyspot.cat.common.runner.login.LoginFolderSweep.Outcome.UNREADABLE;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.login.CodexLoginSource;
import com.holdmyspot.cat.common.runner.login.LoginFolderSweep;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests that a starting request server removes the login folders that servers that ended left behind, and only those:
 * it keeps the folder of a server that runs, tells that server from one that is starting, and never touches a link, a
 * folder of another user, or one that it cannot read.
 */
public final class LoginFolderSweepTest
{
	private static final Duration LONG_AGO = Duration.ofDays(2);
	private static final Duration MINUTES_AGO = Duration.ofMinutes(5);

	/**
	 * Creates the test.
	 */
	public LoginFolderSweepTest()
	{
	}

	/**
	 * Creates a folder as a server leaves it behind: a socket file and a lock file, with the lock file as old as given.
	 *
	 * @param parent the folder that holds it
	 * @param name   the folder's name
	 * @param age    the age of the lock file
	 * @return the folder
	 * @throws IOException if it cannot be created
	 */
	private static Path leftBehind(Path parent, String name, Duration age) throws IOException
	{
		Path folder = Files.createDirectory(parent.resolve(name));
		Files.writeString(folder.resolve("s"), "");
		Path lock = Files.writeString(folder.resolve("lock"), "");
		Files.setLastModifiedTime(lock, FileTime.from(Instant.now().minus(age)));
		return folder;
	}

	/**
	 * Returns the user that owns the files that the test creates.
	 *
	 * @param folder a folder of the test
	 * @return the user
	 * @throws IOException if the owner cannot be read
	 */
	private static UserPrincipal self(Path folder) throws IOException
	{
		return Files.getOwner(folder);
	}

	/**
	 * Returns the outcome of the one folder that a sweep of a folder found.
	 *
	 * @param parent the folder that holds the login folder
	 * @return the outcome
	 * @throws IOException if the fixture cannot be read
	 */
	private static LoginFolderSweep.Result sweepOne(Path parent) throws IOException
	{
		List<LoginFolderSweep.Result> results = LoginFolderSweep.sweep(List.of(parent), self(parent), Instant.now());
		requireThat(results.size(), "results").isEqualTo(1);
		return results.getFirst();
	}

	/**
	 * Verifies that a folder whose lock can be acquired and whose lock file is not new, which is how a server that
	 * ended leaves it, is removed with its socket and its lock file.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void removesFolderOfEndedServer() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			Path folder = leftBehind(parent, "login-11745206072389165831", MINUTES_AGO);

			LoginFolderSweep.Result result = sweepOne(parent);

			requireThat(result.outcome(), "outcome").isEqualTo(REMOVED_ENDED);
			requireThat(Files.exists(folder), "folderExists").isFalse();
		}
	}

	/**
	 * Verifies that the folder of a server that runs in another process is kept, however old its lock file is, because
	 * that process holds its lock.
	 *
	 * @throws IOException          if the fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 120_000)
	public void keepsFolderOfServerInAnotherProcess() throws IOException, InterruptedException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path server = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			try (Process process = UnclosedLoginServiceProcess.launch(server, "wait"))
			{
				Path folder = Path.of(new BufferedReader(new InputStreamReader(process.getInputStream(), UTF_8)).
					readLine());
				try
				{
					Files.setLastModifiedTime(folder.resolve("lock"), FileTime.from(Instant.now().minus(LONG_AGO)));

					LoginFolderSweep.Result result = sweepOne(server);

					requireThat(result.outcome(), "outcome").isEqualTo(LIVE);
					requireThat(folder.resolve("s"), "socket").exists();
				}
				finally
				{
					// The process waits to be stopped, and closing it waits for it to end
					process.destroy();
					process.waitFor();
				}
			}
		}
	}

	/**
	 * Verifies that the folder of a server that was killed outright is removed once its lock file is not new, because
	 * the operating system released the lock when the process died, with no hook to run.
	 *
	 * @throws IOException          if the fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test(timeOut = 120_000)
	public void removesFolderOfKilledServer() throws IOException, InterruptedException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path server = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			try (Process process = UnclosedLoginServiceProcess.launch(server, "wait"))
			{
				Path folder = Path.of(new BufferedReader(new InputStreamReader(process.getInputStream(), UTF_8)).
					readLine());
				process.destroyForcibly();
				process.waitFor();
				requireThat(folder, "folder").isDirectory();
				Files.setLastModifiedTime(folder.resolve("lock"), FileTime.from(Instant.now().minus(MINUTES_AGO)));

				LoginFolderSweep.Result result = sweepOne(server);

				requireThat(result.outcome(), "outcome").isEqualTo(REMOVED_ENDED);
				requireThat(Files.exists(folder), "folderExists").isFalse();
			}
		}
	}

	/**
	 * Verifies that a folder whose lock file is new is kept even when nothing holds the lock, because its server may be
	 * between creating the file and locking it, and that a folder that has no lock file yet is kept too.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keepsFolderOfServerThatIsStarting() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			Path unlocked = leftBehind(parent, "login-1", Duration.ZERO);
			Path withoutFile = Files.createDirectory(parent.resolve("login-2"));

			List<LoginFolderSweep.Result> results = LoginFolderSweep.sweep(List.of(parent), self(parent),
				Instant.now());

			requireThat(results.stream().map(LoginFolderSweep.Result::outcome).toList(), "outcomes").
				isEqualTo(List.of(TOO_NEW, TOO_NEW));
			requireThat(unlocked, "unlocked").isDirectory();
			requireThat(withoutFile, "withoutFile").isDirectory();
		}
	}

	/**
	 * Verifies that a folder without a lock file, as an earlier version's server leaves it, is removed only when it is
	 * older than a day and its socket does not exist or refuses connections, and that one whose socket accepts
	 * connections is kept.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void decidesFolderWithoutLockFileBySocket() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			Path absent = oldFolder(parent, "login-1");
			Path refusing = oldFolder(parent, "login-2");
			Path accepting = oldFolder(parent, "login-3");
			// A socket file stays behind when its server ends, and refuses connections. A socket that never listened
			// stands for it: a listener that this test closed could still accept connections, because a process that
			// another test of this JVM starts at the same moment inherits the listener and holds it until the new
			// process closes the descriptors that it inherited.
			try (SocketChannel neverListened = SocketChannel.open(StandardProtocolFamily.UNIX))
			{
				neverListened.bind(UnixDomainSocketAddress.of(refusing.resolve("s")));
			}
			try (ServerSocketChannel listening = ServerSocketChannel.open(StandardProtocolFamily.UNIX))
			{
				listening.bind(UnixDomainSocketAddress.of(accepting.resolve("s")));
				// The folders' times are set after the sockets are created, which changes the folders
				for (Path folder : List.of(absent, refusing, accepting))
					Files.setLastModifiedTime(folder, FileTime.from(Instant.now().minus(LONG_AGO)));

				List<LoginFolderSweep.Result> results = LoginFolderSweep.sweep(List.of(parent), self(parent),
					Instant.now());

				requireThat(outcome(results, absent), "absent").isEqualTo(REMOVED_UNMARKED);
				requireThat(outcome(results, refusing), "refusing").isEqualTo(REMOVED_UNMARKED);
				requireThat(outcome(results, accepting), "accepting").isEqualTo(LIVE);
				requireThat(Files.exists(absent), "absentExists").isFalse();
				requireThat(Files.exists(refusing), "refusingExists").isFalse();
				requireThat(accepting, "accepting").isDirectory();
			}
		}
	}

	/**
	 * Creates an empty folder.
	 *
	 * @param parent the folder that holds it
	 * @param name   its name
	 * @return the folder
	 * @throws IOException if it cannot be created
	 */
	private static Path oldFolder(Path parent, String name) throws IOException
	{
		return Files.createDirectory(parent.resolve(name));
	}

	/**
	 * Returns the outcome for a folder.
	 *
	 * @param results the sweep's results
	 * @param folder  the folder
	 * @return the outcome
	 */
	private static LoginFolderSweep.Outcome outcome(List<LoginFolderSweep.Result> results, Path folder)
	{
		return results.stream().filter(result -> result.folder().equals(folder)).findFirst().orElseThrow().outcome();
	}

	/**
	 * Verifies that a link or a file with a login folder's name is left alone and its target is not touched.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void leavesLinksAndFilesAlone() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			Path targetParent = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			Path target = leftBehind(targetParent, "login-9", MINUTES_AGO);
			Path link = Files.createSymbolicLink(parent.resolve("login-1"), target);
			Path file = Files.writeString(parent.resolve("login-2"), "not a folder");

			List<LoginFolderSweep.Result> results = LoginFolderSweep.sweep(List.of(parent), self(parent),
				Instant.now());

			requireThat(outcome(results, link), "link").isEqualTo(NOT_A_FOLDER);
			requireThat(outcome(results, file), "file").isEqualTo(NOT_A_FOLDER);
			requireThat(target.resolve("lock"), "targetLock").exists();
			requireThat(target.resolve("s"), "targetSocket").exists();
			requireThat(Files.isSymbolicLink(link), "linkExists").isTrue();
			requireThat(file, "file").exists();
		}
	}

	/**
	 * Verifies that a folder that another user owns is left alone, however old and unlocked it is.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void leavesFolderOfAnotherUserAlone() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			Path folder = leftBehind(parent, "login-1", LONG_AGO);
			UserPrincipal other;
			try
			{
				other = parent.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName("root");
			}
			catch (IOException | UnsupportedOperationException e)
			{
				throw new SkipException("The platform has no second user to name: " + e);
			}
			if (other.equals(self(parent)))
				throw new SkipException("The test runs as the only other user that it can name");

			List<LoginFolderSweep.Result> results = LoginFolderSweep.sweep(List.of(parent), other, Instant.now());

			requireThat(outcome(results, folder), "outcome").isEqualTo(NOT_OURS);
			requireThat(folder.resolve("lock"), "lock").exists();
		}
	}

	/**
	 * Verifies that a folder whose lock file cannot be opened, and one that holds an entry that no server creates, are
	 * kept whole and reported as unreadable rather than removed in part.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void keepsFolderItCannotReadOrFullyRemove() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			Path foreign = leftBehind(parent, "login-1", LONG_AGO);
			Files.writeString(foreign.resolve("notes"), "not CAT's");
			Path locked = leftBehind(parent, "login-2", LONG_AGO);
			Path lock = locked.resolve("lock");
			boolean posix = Files.getFileStore(lock).supportsFileAttributeView("posix");
			if (posix)
				Files.setPosixFilePermissions(lock, Set.<PosixFilePermission>of());

			List<LoginFolderSweep.Result> results = LoginFolderSweep.sweep(List.of(parent), self(parent),
				Instant.now());

			requireThat(outcome(results, foreign), "foreign").isEqualTo(UNREADABLE);
			requireThat(foreign.resolve("s"), "foreignSocket").exists();
			requireThat(foreign.resolve("lock"), "foreignLock").exists();
			if (posix && !Files.isWritable(lock))
			{
				requireThat(outcome(results, locked), "locked").isEqualTo(UNREADABLE);
				requireThat(locked.resolve("s"), "lockedSocket").exists();
			}
		}
	}

	/**
	 * Verifies that starting a service sweeps the folders that servers left in the server's folder and in the temporary
	 * folder, keeps the folder of a service that runs in the same process, and reports what it found.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startSweepsAndKeepsRunningServices() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path server = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			Path temporary = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			Path deadInServer = leftBehind(server, "login-1", MINUTES_AGO);
			Path deadInTemporary = leftBehind(temporary, "login-2", MINUTES_AGO);
			try (CodexLoginService first = start(server, temporary))
			{
				requireThat(Files.exists(deadInServer), "deadInServerExists").isFalse();
				requireThat(Files.exists(deadInTemporary), "deadInTemporaryExists").isFalse();
				requireThat(outcomes(first), "firstSwept").
					isEqualTo(List.of(REMOVED_ENDED, REMOVED_ENDED));
				try (CodexLoginService second = start(server, temporary))
				{
					requireThat(first.folder(), "firstFolder").isDirectory();
					requireThat(outcomes(second), "secondSwept").isEqualTo(List.of(LIVE));
					requireThat(first.folder().resolve("lock"), "lock").exists();
				}
				requireThat(first.folder(), "firstFolder").isDirectory();
			}
		}
	}

	/**
	 * Verifies that a service started with its own candidate folders leaves a login folder that an earlier server left
	 * in a folder that is not a candidate alone, such as the process's temporary folder, so that a test run does not
	 * delete the folders of the machine's user.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startKeepsFoldersOfOtherParents() throws IOException
	{
		// Requirement: R-I15
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path server = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			Path unrelated = Path.of(System.getProperty("java.io.tmpdir"));
			Path unrelatedFolder = leftBehind(unrelated, "login-" + System.nanoTime(), LONG_AGO);
			cleanup.add(unrelatedFolder);
			Path temporary = cleanup.add(LoginFixtures.shortFolder("login-sweep-"));
			try (CodexLoginService service = start(server, temporary))
			{
				requireThat(Files.exists(unrelatedFolder), "unrelatedFolderExists").isTrue();
				requireThat(service.swept(), "swept").isEmpty();
			}
		}
	}

	/**
	 * Returns the outcomes of what a service's start swept.
	 *
	 * @param service the service
	 * @return the outcomes, in the order that the sweep examined the folders
	 */
	private static List<LoginFolderSweep.Outcome> outcomes(CodexLoginService service)
	{
		return service.swept().stream().map(LoginFolderSweep.Result::outcome).toList();
	}

	/**
	 * Starts a service that sweeps the given folders and no others.
	 *
	 * @param server    the server's folder
	 * @param temporary the temporary folder
	 * @return the service
	 * @throws IOException if it cannot start
	 */
	private static CodexLoginService start(Path server, Path temporary) throws IOException
	{
		return CodexLoginService.start(List.of(server, temporary), () -> ParentPolicy.UNSANDBOXED,
			new CodexLoginSource(new LoginFixtures.Keyring(null)), Platform.current(), Map.of(), Instant::now);
	}
}
