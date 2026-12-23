package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.WindowsProcessExit;
import com.holdmyspot.cat.common.secrets.WindowsProcessExitSecrets;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests {@link WindowsProcessExit}. The tests of what it concludes from an answer of Windows run on every platform;
 * those that ask Windows run only there.
 */
public final class WindowsProcessExitTest
{
	/**
	 * Longer than a stopped process takes to end.
	 */
	private static final Duration LIMIT = Duration.ofSeconds(30);
	/**
	 * The start of 1970 in UTC, as Windows writes a time: in units of 100 nanoseconds since the start of 1601 in UTC.
	 */
	private static final long YEAR_1970 = 116_444_736_000_000_000L;

	/**
	 * Creates a test instance.
	 */
	public WindowsProcessExitTest()
	{
	}

	/**
	 * Verifies that a process has ended when Windows finds no process with its identifier (error 87), or refuses this
	 * user the process that has the identifier (error 5).
	 *
	 * @throws IOException if an error does not tell that the process has ended
	 */
	@Test
	public void processThatCannotBeFoundHasEnded() throws IOException
	{
		for (int error : new int[]{87, 5})
		{
			requireThat(WindowsProcessExitSecrets.getWindowsProcessExitAccess().hasEnded(42, error), "ended").
				withContext(error, "error").isTrue();
		}
	}

	/**
	 * Verifies that a failure to open a process that does not tell whether the process has ended, here a lack of memory
	 * (error 8), is reported with its code instead of being taken for the end of the process.
	 *
	 * @throws IOException for the failure, as the test expects
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*process 42.*error 8\\b.*")
	public void otherOpenFailureIsReported() throws IOException
	{
		WindowsProcessExitSecrets.getWindowsProcessExitAccess().hasEnded(42, 8);
	}

	/**
	 * Verifies that a process that started when the stopped one did is that process and so is waited for. Java reports a
	 * start in whole milliseconds, while Windows keeps units of 100 nanoseconds.
	 */
	@Test
	public void processWithSameStartIsWaitedFor()
	{
		Instant start = Instant.ofEpochMilli(1_796_120_130_123L);
		long creationTime = YEAR_1970 + 1_796_120_130_123L * 10_000 + 4567;

		requireThat(WindowsProcessExitSecrets.getWindowsProcessExitAccess().isAnotherProcess(start, creationTime),
			"another").isFalse();
	}

	/**
	 * Verifies that a process that started a millisecond later is another one, which is not waited for.
	 */
	@Test
	public void processWithOtherStartIsAnother()
	{
		Instant start = Instant.ofEpochMilli(1_796_120_130_123L);
		long creationTime = YEAR_1970 + 1_796_120_130_124L * 10_000;

		requireThat(WindowsProcessExitSecrets.getWindowsProcessExitAccess().isAnotherProcess(start, creationTime),
			"another").isTrue();
	}

	/**
	 * Verifies that the process that has the identifier is waited for when the start of the one that was stopped was not
	 * reported, because it may be the same process.
	 */
	@Test
	public void processWithUnknownStartIsWaitedFor()
	{
		requireThat(WindowsProcessExitSecrets.getWindowsProcessExitAccess().isAnotherProcess(null, YEAR_1970),
			"another").isFalse();
	}

	/**
	 * Verifies that a stopped process whose exit was reported has ended once the wait for it returns.
	 *
	 * @throws IOException   if the child cannot be started or Windows cannot be asked
	 * @throws SkipException if the platform is not Windows
	 */
	@Test(timeOut = 60_000)
	// destroyForcibly ends the child, whose streams the test never opens
	@SuppressWarnings("PMD.CloseResource")
	public void waitsForStoppedProcessToEnd() throws IOException
	{
		requireWindows();
		// The program reads its input, which never ends, until it is stopped
		Process child = new ProcessBuilder("findstr.exe", "text").start();
		try
		{
			Instant start = child.info().startInstant().orElseThrow();
			child.toHandle().destroyForcibly();
			child.toHandle().onExit().orTimeout(LIMIT.toMillis(), TimeUnit.MILLISECONDS).join();

			requireThat(WindowsProcessExit.await(child.pid(), start, LIMIT), "ended").isTrue();

			requireThat(child.isAlive(), "child.isAlive()").isFalse();
		}
		finally
		{
			child.destroyForcibly();
		}
	}

	/**
	 * Verifies that the wait finds a running process by its start, and reports that it did not end within the time limit
	 * although Windows gives it the exit status 259 meanwhile.
	 *
	 * @throws IOException   if Windows cannot be asked
	 * @throws SkipException if the platform is not Windows
	 */
	@Test(timeOut = 20_000)
	public void reportsProcessThatDoesNotEnd() throws IOException
	{
		requireWindows();
		ProcessHandle running = ProcessHandle.current();
		Instant start = running.info().startInstant().orElseThrow();

		requireThat(WindowsProcessExit.await(running.pid(), start, Duration.ofMillis(1)), "ended").isFalse();
	}

	/**
	 * Verifies that a running process that started at another time than the process that was stopped, whose identifier it
	 * was given, is not waited for.
	 *
	 * @throws IOException   if Windows cannot be asked
	 * @throws SkipException if the platform is not Windows
	 */
	@Test(timeOut = 20_000)
	public void doesNotWaitForLaterProcess() throws IOException
	{
		requireWindows();

		ProcessHandle running = ProcessHandle.current();
		Instant start = running.info().startInstant().orElseThrow().minusSeconds(1);

		requireThat(WindowsProcessExit.await(running.pid(), start, LIMIT), "ended").isTrue();
	}

	/**
	 * Verifies that an identifier that no process can have is not waited for.
	 *
	 * @throws IOException   if Windows cannot be asked
	 * @throws SkipException if the platform is not Windows
	 */
	@Test(timeOut = 20_000)
	public void doesNotWaitForMissingProcess() throws IOException
	{
		requireWindows();

		requireThat(WindowsProcessExit.await(Long.MAX_VALUE, null, LIMIT), "ended").isTrue();
		requireThat(WindowsProcessExit.await(0xFFFF_FFFCL, null, LIMIT), "ended").isTrue();
	}

	/**
	 * Skips the test unless the platform is Windows.
	 *
	 * @throws SkipException if the platform is not Windows
	 */
	private static void requireWindows()
	{
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows gives a process an exit status before the process has ended");
	}
}
