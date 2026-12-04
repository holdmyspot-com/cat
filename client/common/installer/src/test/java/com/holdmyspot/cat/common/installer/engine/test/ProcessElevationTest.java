package com.holdmyspot.cat.common.installer.engine.test;

import static com.holdmyspot.cat.common.installer.trust.test.ReleaseFixtures.testDirectory;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installer.engine.ProcessElevation;
import com.holdmyspot.cat.common.installer.secrets.ProcessElevationSecrets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests telling whether this process runs with administrative rights.
 */
public final class ProcessElevationTest
{
	/**
	 * Creates the test.
	 */
	public ProcessElevationTest()
	{
	}

	/**
	 * The check agrees with an independent one: on Windows, whether {@code net session}, which only an elevated
	 * process may run, succeeds; elsewhere, whether the process's user is {@code root}.
	 *
	 * @throws IOException          if the independent check cannot run
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void agreesWithIndependentCheck() throws IOException, InterruptedException
	{
		boolean elevated = ProcessElevation.isElevated();

		requireThat(elevated, "elevated").isEqualTo(independentlyElevated());
	}

	/**
	 * Returns how fake {@code id} programs behave and whether the POSIX check reports administrative rights for each.
	 * Each fake fails unless its single argument is {@code -u}, as the real program prints the effective user ID
	 * only for that argument. A program that ends is given the installer's own 10 seconds, because a Windows
	 * runner can take longer than a second to start a batch file; only the program that does not end in time is
	 * given a shorter limit.
	 *
	 * @return the POSIX script body, the Windows script body, the time limit, and the expected result
	 */
	@DataProvider
	public static Object[][] idPrograms()
	{
		Duration ends = Duration.ofSeconds(10);
		return new Object[][]
		{
			{"echo 0", "@echo 0", ends, true},
			{"echo 1000", "@echo 1000", ends, false},
			{"echo 0; exit 1", "@echo 0\r\n@exit /b 1", ends, true},
			{"echo root", "@echo root", ends, true},
			{"exec sleep 60", ":wait\r\n@goto wait", Duration.ofMillis(500), true}
		};
	}

	/**
	 * The POSIX check reports administrative rights when the {@code id} program prints the user ID 0, and also when
	 * it fails, prints something else or does not end in time, so that a failed check never counts as unprivileged.
	 *
	 * @param posix    the fake program's body on POSIX systems
	 * @param windows  the fake program's body on Windows
	 * @param limit    how long the check waits for the program
	 * @param expected whether the check reports administrative rights
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "idPrograms")
	public void readsEffectiveUserId(String posix, String windows, Duration limit, boolean expected)
		throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(testDirectory("process-elevation-id-"));
			Path id = fakeId(directory, posix, windows);

			boolean elevated = ProcessElevationSecrets.getProcessElevationAccess().runsAsRoot(id, limit);

			requireThat(elevated, "elevated").isEqualTo(expected);
		}
	}

	/**
	 * The check stops a program that does not end within its limit, and still reports administrative rights, because
	 * a program that does not end in time never counts as unprivileged. The fake {@code id} program publishes its own
	 * process ID and then becomes a {@code sleep}, so the process that the check must stop is the program itself. The
	 * program's ID is published within milliseconds on a POSIX system, so the check runs with a short limit first and
	 * with longer limits only when the program had not published it by the previous one, which keeps a slow start
	 * from failing the test. Windows runs no such program, because a batch file's process ID is not published.
	 *
	 * @throws IOException   if the fixture cannot be created or read
	 * @throws SkipException if the platform is Windows
	 */
	@Test
	public void stopsProgramThatOutlastsLimit() throws IOException
	{
		if (Platform.current().isWindows())
			throw new SkipException("A batch file cannot publish the process ID that this test reads");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(testDirectory("process-elevation-late-"));
			Path programIdFile = directory.resolve("program-id.txt");
			Path id = fakeIdThatOutlastsLimit(directory, programIdFile);

			for (Duration limit : List.of(Duration.ofMillis(300), Duration.ofSeconds(5), Duration.ofSeconds(30)))
			{
				boolean elevated = ProcessElevationSecrets.getProcessElevationAccess().runsAsRoot(id, limit);

				requireThat(elevated, "elevated").isTrue();
				if (programIdPublished(programIdFile))
					break;
			}
			requireThat(programIdPublished(programIdFile), "programIdPublished").isTrue();
			long programId = Long.parseLong(Files.readString(programIdFile).strip());
			requireThat(ProcessHandle.of(programId).filter(ProcessHandle::isAlive).isPresent(),
				"programRunsAfterStop").isFalse();
		}
	}

	/**
	 * The check stops a program that does not end and reports administrative rights when the thread that runs it is
	 * interrupted, and leaves the thread's interrupt status set. The thread is interrupted once the fake {@code id}
	 * program has published its process ID.
	 *
	 * @throws IOException          if the fixture cannot be created or read
	 * @throws InterruptedException if the test is interrupted
	 * @throws ExecutionException   if the check fails
	 * @throws TimeoutException     if the program does not publish its process ID, or the check does not end after it
	 *                              is interrupted, within a minute
	 * @throws SkipException        if the platform is Windows
	 */
	@Test
	public void stopsProgramWhenInterrupted() throws IOException, InterruptedException, ExecutionException,
		TimeoutException
	{
		if (Platform.current().isWindows())
			throw new SkipException("A batch file cannot publish the process ID that this test reads");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(testDirectory("process-elevation-interrupt-"));
			Path programIdFile = directory.resolve("program-id.txt");
			Path id = fakeIdThatOutlastsLimit(directory, programIdFile);
			CompletableFuture<Boolean> elevated = new CompletableFuture<>();
			CompletableFuture<Boolean> interruptStatus = new CompletableFuture<>();
			// The limit is longer than the test waits, so that only the interrupt ends the check
			Thread check = Thread.ofPlatform().name("interrupted-check").start(() ->
			{
				try
				{
					elevated.complete(ProcessElevationSecrets.getProcessElevationAccess().runsAsRoot(id,
						Duration.ofMinutes(5)));
					interruptStatus.complete(Thread.currentThread().isInterrupted());
				}
				catch (RuntimeException e)
				{
					elevated.completeExceptionally(e);
				}
			});
			try
			{
				long deadline = System.nanoTime() + Duration.ofMinutes(1).toNanos();
				while (!programIdPublished(programIdFile))
				{
					if (elevated.isDone() || System.nanoTime() - deadline >= 0)
						throw new TimeoutException("The program did not publish its process ID in " + programIdFile);
					Thread.yield();
				}
				check.interrupt();

				requireThat(elevated.get(1, TimeUnit.MINUTES), "elevated").isTrue();
				requireThat(interruptStatus.get(1, TimeUnit.MINUTES), "interruptStatusSet").isTrue();
			}
			finally
			{
				check.interrupt();
				check.join(Duration.ofMinutes(1));
			}
			long programId = Long.parseLong(Files.readString(programIdFile).strip());
			requireThat(ProcessHandle.of(programId).filter(ProcessHandle::isAlive).isPresent(),
				"programRunsAfterStop").isFalse();
		}
	}

	/**
	 * Writes a fake {@code id} program for POSIX systems that publishes its own process ID in a file and then becomes
	 * a {@code sleep} that outlasts any limit. The program uses only shell built-ins before it becomes the
	 * {@code sleep}, so it starts no other process.
	 *
	 * @param directory     the directory that receives the program
	 * @param programIdFile the file that receives the program's process ID as a line
	 * @return the program
	 * @throws IOException if the program cannot be written
	 */
	private static Path fakeIdThatOutlastsLimit(Path directory, Path programIdFile) throws IOException
	{
		return fakeId(directory, "echo $$ > '" + programIdFile + "'\nexec sleep 60", "@exit /b 0");
	}

	/**
	 * Returns whether a program has published its process ID. The program writes the file in place, so the ID counts
	 * as published only once the file holds a complete line, which ends in a line feed.
	 *
	 * @param programIdFile the file that receives the program's process ID
	 * @return {@code true} if the file holds a complete line
	 * @throws IOException if the file cannot be read
	 */
	private static boolean programIdPublished(Path programIdFile) throws IOException
	{
		return Files.exists(programIdFile) && Files.readString(programIdFile).endsWith("\n");
	}

	/**
	 * The check reports the unprivileged user ID that each completed fake {@code id} program prints while other
	 * threads create programs and start checks. Four writers each write a new program and check it; four starters
	 * repeatedly check an already completed program until every writer has finished. A process that a starter starts
	 * while a writer writes its program inherits the open file, so the writers' programs are the ones that Linux may
	 * briefly refuse to run.
	 * <p>
	 * Each writer writes and checks a fixed number of programs, so the work does not depend on the speed of the
	 * machine. Real writers and elevation checks preserve the concurrent process boundary and its
	 * zero-incorrect-results assertion.
	 *
	 * @throws IOException          if a fixture cannot be created
	 * @throws InterruptedException if the test is interrupted
	 * @throws ExecutionException   if a thread fails
	 */
	@Test
	public void reportsIdWhileProcessesStart() throws IOException, InterruptedException,
		ExecutionException
	{
		int writers = 4;
		int starters = 4;
		int programsPerWriter = 25;
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(testDirectory("process-elevation-busy-"));
			Path stable = fakeId(Files.createDirectories(directory.resolve("stable")), "echo 1000",
				"@echo 1000");
			AtomicBoolean stop = new AtomicBoolean();
			AtomicInteger wrong = new AtomicInteger();
			AtomicInteger checks = new AtomicInteger();
			try (ExecutorService threads = Executors.newFixedThreadPool(writers + starters))
			{
				try
				{
					List<Future<?>> done = new ArrayList<>();
					for (int i = 0; i < starters; ++i)
					{
						done.add(threads.submit(() ->
						{
							while (!stop.get())
								countWrong(stable, wrong, checks);
							return null;
						}));
					}
					for (int i = 0; i < writers; ++i)
					{
						Path own = directory.resolve("writer" + i);
						done.add(threads.submit(() ->
						{
							for (int count = 1; count <= programsPerWriter; ++count)
							{
								Path id = fakeId(Files.createDirectories(own.resolve(Integer.toString(count))),
									"echo 1000", "@echo 1000");
								countWrong(id, wrong, checks);
							}
							return null;
						}));
					}
					for (Future<?> writer : done.subList(starters, done.size()))
						writer.get(1, TimeUnit.MINUTES);
					stop.set(true);
					for (Future<?> starter : done.subList(0, starters))
						starter.get(1, TimeUnit.MINUTES);
				}
				catch (TimeoutException e)
				{
					throw new AssertionError("A thread did not end", e);
				}
				finally
				{
					stop.set(true);
				}
			}

			requireThat(checks.get(), "checks").isGreaterThan(0);
			requireThat(wrong.get(), "wrong").isEqualTo(0);
		}
	}

	/**
	 * Runs the check on a fake {@code id} program that prints an unprivileged user ID, and counts the result.
	 *
	 * @param id     the program
	 * @param wrong  counts the checks that reported administrative rights
	 * @param checks counts the checks
	 */
	private static void countWrong(Path id, AtomicInteger wrong, AtomicInteger checks)
	{
		boolean elevated = ProcessElevationSecrets.getProcessElevationAccess().runsAsRoot(id, Duration.ofSeconds(10));
		checks.incrementAndGet();
		if (elevated)
			wrong.incrementAndGet();
	}

	/**
	 * The check counts a program that prints more than it accepts as one that failed, so that output which hides the
	 * user ID after a long stretch of blanks never counts as unprivileged. The fake {@code id} program prints
	 * {@code 1000} after more blanks than the check accepts, which a check that read all of it would report as an
	 * unprivileged user ID.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void reportsTooLongOutput() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(testDirectory("process-elevation-long-"));
			Path printed = Files.writeString(directory.resolve("printed.txt"), " ".repeat(100_000) + "1000\n",
				ISO_8859_1);
			Path id = fakeId(directory, "exec cat '" + printed + "'", "@type \"" + printed + "\"");

			boolean elevated = ProcessElevationSecrets.getProcessElevationAccess().runsAsRoot(id,
				Duration.ofSeconds(10));

			requireThat(elevated, "elevated").isTrue();
		}
	}

	/**
	 * Writes a fake {@code id} program that fails unless its single argument is {@code -u}, as the real program
	 * prints the effective user ID only for that argument, and otherwise runs a body.
	 *
	 * @param directory the directory that receives the program
	 * @param posix     the program's body on POSIX systems
	 * @param windows   the program's body on Windows
	 * @return the program
	 * @throws IOException if the program cannot be written
	 */
	private static Path fakeId(Path directory, String posix, String windows) throws IOException
	{
		if (Platform.current().isWindows())
		{
			return Files.writeString(directory.resolve("id.cmd"), "@if not \"%~1\"==\"-u\" exit /b 2\r\n" +
				"@if not \"%~2\"==\"\" exit /b 2\r\n" + windows + "\r\n");
		}
		Path id = Files.writeString(directory.resolve("id"), "#!/bin/sh\n[ $# = 1 ] && [ \"$1\" = -u ] || exit 2\n" +
			posix + "\n");
		requireThat(id.toFile().setExecutable(true), "executable").isTrue();
		awaitRunnable(id);
		return id;
	}

	/**
	 * Waits until the operating system runs a program that a test has just written. A process that another thread
	 * starts while this thread writes the program inherits the open file until it closes its inherited descriptors,
	 * and Linux refuses to run the program until then. The check reports administrative rights for a program that
	 * cannot be run, so a program that was handed over too early would make the check report a result that the
	 * program's output does not justify. The program is run once without arguments, which the fake programs reject
	 * at once. Once that run starts, no process holds the file open for writing, because none can inherit a
	 * descriptor that this thread has closed.
	 *
	 * @param program the program that the test has written
	 * @throws IOException if the program cannot be started, or does not end
	 */
	private static void awaitRunnable(Path program) throws IOException
	{
		ProcessBuilder builder = new ProcessBuilder(program.toString()).
			redirectOutput(ProcessBuilder.Redirect.DISCARD).
			redirectError(ProcessBuilder.Redirect.DISCARD);
		// Yields between attempts instead of sleeping, and retries a refusal until the process that holds the file ends
		try (Process process = new ExecutableFiles(Thread::yield, Clock.systemUTC()).run(builder))
		{
			process.getOutputStream().close();
			if (!process.waitFor(1, TimeUnit.MINUTES))
			{
				process.destroyForcibly();
				throw new IOException(program + " did not end");
			}
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while waiting for " + program, e);
		}
	}

	/**
	 * Returns lists of an access token's groups, as {@code whoami /groups /fo csv /nh} prints them, and whether the
	 * Windows check reports administrative rights for each. Each line names a group, its type, its SID and its
	 * attributes; the token's integrity level is the group of type Label whose SID is a mandatory label. The program's
	 * options and output formats are documented at
	 * <a href="https://learn.microsoft.com/windows-server/administration/windows-commands/whoami">whoami</a>, and the
	 * mandatory label SIDs, {@code S-1-16-} followed by the integrity level's relative ID, at
	 * <a href="https://learn.microsoft.com/windows/win32/secauthz/well-known-sids">Well-known SIDs</a>: medium
	 * integrity is 0x2000 ({@code S-1-16-8192}), high 0x3000 ({@code S-1-16-12288}), system 0x4000
	 * ({@code S-1-16-16384}) and protected process 0x5000 ({@code S-1-16-20480}). The group names are localized, so
	 * only the SIDs identify the levels.
	 *
	 * @return the groups, and whether the check reports administrative rights
	 */
	@DataProvider
	public static Object[][] tokenGroups()
	{
		String everyone = "\"Everyone\",\"Well-known group\",\"S-1-1-0\"," +
			"\"Mandatory group, Enabled by default, Enabled group\"\r\n";
		String users = "\"BUILTIN\\Users\",\"Alias\",\"S-1-5-32-545\"," +
			"\"Mandatory group, Enabled by default, Enabled group\"\r\n";
		// An administrator's token without elevation holds the Administrators group for deny only
		String filteredAdministrators = "\"BUILTIN\\Administrators\",\"Alias\",\"S-1-5-32-544\"," +
			"\"Group used for deny only\"\r\n";
		String administrators = "\"BUILTIN\\Administrators\",\"Alias\",\"S-1-5-32-544\"," +
			"\"Mandatory group, Enabled by default, Enabled group, Group owner\"\r\n";
		return new Object[][]
		{
			{"standard user", everyone + users +
				"\"Mandatory Label\\Medium Mandatory Level\",\"Label\",\"S-1-16-8192\",\"\"\r\n", false},
			{"administrator without elevation", everyone + filteredAdministrators + users +
				"\"Mandatory Label\\Medium Mandatory Level\",\"Label\",\"S-1-16-8192\",\"\"\r\n", false},
			{"elevated administrator", everyone + administrators + users +
				"\"Mandatory Label\\High Mandatory Level\",\"Label\",\"S-1-16-12288\",\"\"\r\n", true},
			{"elevated administrator on a German system", everyone + administrators + users +
				"\"Verbindliche Bezeichnung\\Hohe Verbindlichkeitsstufe\",\"Bezeichnung\",\"S-1-16-12288\",\"\"\r\n",
				true},
			{"local system", everyone + administrators +
				"\"Mandatory Label\\System Mandatory Level\",\"Label\",\"S-1-16-16384\",\"\"\r\n", true},
			{"protected process", everyone + administrators +
				"\"Mandatory Label\\Protected Process Mandatory Level\",\"Label\",\"S-1-16-20480\",\"\"\r\n", true},
			// A list without an integrity level is not an answer, and a failed check counts as administrative rights
			{"list without an integrity level", everyone + administrators + users, true},
			{"empty list", "", true}
		};
	}

	/**
	 * The Windows check reports administrative rights when the token's groups name an integrity level of high or
	 * above, whatever language names the groups and whether or not the token holds the Administrators group, and
	 * also when they name no integrity level, so that a failed check never counts as unprivileged.
	 *
	 * @param token    what the token stands for
	 * @param groups   the token's groups, as {@code whoami /groups /fo csv /nh} prints them
	 * @param expected whether the check reports administrative rights
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "tokenGroups")
	public void readsTokenIntegrityLevel(String token, String groups, boolean expected) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(testDirectory("process-elevation-groups-"));
			Path whoami = fakeWhoami(directory, groups);

			boolean elevated = ProcessElevationSecrets.getProcessElevationAccess().holdsElevatedToken(whoami,
				Duration.ofSeconds(30));

			requireThat(elevated, "elevated").withContext(token, "token").isEqualTo(expected);
		}
	}

	/**
	 * Writes a fake {@code whoami} program that prints a token's groups when it receives the arguments
	 * {@code /groups /fo csv /nh}, and fails otherwise.
	 *
	 * @param directory the directory that receives the program
	 * @param groups    what the program prints
	 * @return the program
	 * @throws IOException if the program cannot be written
	 */
	private static Path fakeWhoami(Path directory, String groups) throws IOException
	{
		Path printed = Files.writeString(directory.resolve("groups.csv"), groups, ISO_8859_1);
		if (Platform.current().isWindows())
		{
			return Files.writeString(directory.resolve("whoami.cmd"), "@if not \"%*\"==\"/groups /fo csv /nh\" " +
				"exit /b 2\r\n@type \"" + printed + "\"\r\n");
		}
		Path whoami = Files.writeString(directory.resolve("whoami"), "#!/bin/sh\n" +
			"[ \"$*\" = '/groups /fo csv /nh' ] || exit 2\nexec cat '" + printed + "'\n");
		requireThat(whoami.toFile().setExecutable(true), "executable").isTrue();
		awaitRunnable(whoami);
		return whoami;
	}

	/**
	 * Returns whether this process runs with administrative rights, by a check that does not share the production
	 * check's mechanism.
	 *
	 * @return {@code true} if the process runs with administrative rights
	 * @throws IOException          if the check cannot run
	 * @throws InterruptedException if the test is interrupted
	 */
	private static boolean independentlyElevated() throws IOException, InterruptedException
	{
		if (!Platform.current().isWindows())
			return ProcessHandle.current().info().user().orElseThrow().equals("root");
		ProcessBuilder builder = new ProcessBuilder("net", "session").
			redirectOutput(ProcessBuilder.Redirect.DISCARD).
			redirectError(ProcessBuilder.Redirect.DISCARD);
		try (Process process = builder.start())
		{
			process.getOutputStream().close();
			if (!process.waitFor(1, TimeUnit.MINUTES))
			{
				process.destroyForcibly();
				throw new IOException("net session did not end");
			}
			return process.exitValue() == 0;
		}
	}
}
