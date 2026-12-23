package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.secrets.WindowsProcessExitAccess;
import com.holdmyspot.cat.common.secrets.WindowsProcessExitSecrets;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout.PathElement;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Waits for a Windows process that already has an exit status to end.
 * <p>
 * Windows gives a process its exit status before it closes the process's files and working directory, and only
 * afterwards reports that the process has ended. {@link ProcessHandle#onExit()} completes, and
 * {@link ProcessHandle#isAlive()} returns {@code false}, as soon as there is an exit status, so a folder that the
 * process ran in may still refuse to be deleted then. {@link Process#waitFor()} and {@link Process#isAlive()} have no
 * such gap, but Java offers them only for a process that the caller started itself, not for that process's children.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class WindowsProcessExit
{
	/**
	 * The access right that lets a caller wait for a process to end.
	 */
	private static final int SYNCHRONIZE = 0x0010_0000;
	/**
	 * The access right that lets a caller read when a process was created.
	 */
	private static final int PROCESS_QUERY_LIMITED_INFORMATION = 0x1000;
	/**
	 * The error of opening a process when no process has the identifier.
	 */
	private static final int ERROR_INVALID_PARAMETER = 87;
	/**
	 * The error of opening a process that Windows does not let the caller use.
	 */
	private static final int ERROR_ACCESS_DENIED = 5;
	/**
	 * The result of a wait for a process that has ended.
	 */
	private static final int WAIT_OBJECT_0 = 0;
	/**
	 * The result of a wait whose time limit passed.
	 */
	private static final int WAIT_TIMEOUT = 258;
	/**
	 * The largest process identifier, which Windows holds in 32 bits without a sign.
	 */
	private static final long MAXIMUM_PROCESS_ID = 0xFFFF_FFFFL;
	/**
	 * The instant from which Windows counts the time at which it created a process.
	 */
	private static final Instant WINDOWS_EPOCH = Instant.parse("1601-01-01T00:00:00Z");
	/**
	 * The number of units of 100 nanoseconds, in which Windows counts that time, in a second.
	 */
	private static final long UNITS_PER_SECOND = 10_000_000;
	/**
	 * The name under which Java keeps the error code of a failed Windows call.
	 */
	private static final String WINDOWS_ERROR = "GetLastError";

	static
	{
		WindowsProcessExitSecrets.setWindowsProcessExitAccess(new WindowsProcessExitAccess()
		{
			@Override
			public boolean hasEnded(long processId, int error) throws IOException
			{
				return WindowsProcessExit.hasEnded(processId, error);
			}

			@Override
			public boolean isAnotherProcess(Instant start, long creationTime)
			{
				return WindowsProcessExit.isAnotherProcess(start, creationTime);
			}
		});
	}

	/**
	 * Prevents construction.
	 */
	private WindowsProcessExit()
	{
	}

	/**
	 * Waits until a process that already has an exit status has ended, and so has closed its files and its working
	 * directory. Interrupting the waiting thread does not end the wait.
	 * <p>
	 * The method returns {@code true} at once if the process has ended before: no process has its identifier any more, or
	 * the one that has it started at another time than {@code start} or does not let this user open it.
	 *
	 * @param processId the process's identifier
	 * @param start     the instant at which the process started, as {@link ProcessHandle.Info#startInstant()} reported it
	 *                  while the process ran, or {@code null} if it was not reported. Without it, the method waits for
	 *                  whichever process has the identifier.
	 * @param timeout   the longest time to wait
	 * @return {@code false} if the process had not ended when {@code timeout} passed
	 * @throws NullPointerException if {@code timeout} is null
	 * @throws IOException          if Windows does not tell whether the process has ended
	 */
	// Only native code waits for a process that the caller did not start to end
	@SuppressWarnings("restricted")
	public static boolean await(long processId, Instant start, Duration timeout) throws IOException
	{
		requireThat(timeout, "timeout").isNotNull();
		if (processId < 0 || processId > MAXIMUM_PROCESS_ID)
			return true;
		int timeoutMillis = Math.clamp(timeout.toMillis(), 0, Integer.MAX_VALUE);
		Linker linker = Linker.nativeLinker();
		try (Arena arena = Arena.ofConfined())
		{
			SymbolLookup kernel = SymbolLookup.libraryLookup("kernel32", arena);
			// Java's runtime can change the error code before a separate call reads it, so each call keeps its own
			Linker.Option keepError = Linker.Option.captureCallState(WINDOWS_ERROR);
			MethodHandle open = linker.downcallHandle(kernel.findOrThrow("OpenProcess"),
				FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
					ValueLayout.JAVA_INT), keepError);
			MethodHandle close = linker.downcallHandle(kernel.findOrThrow("CloseHandle"),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
			MethodHandle readTimes = linker.downcallHandle(kernel.findOrThrow("GetProcessTimes"),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
					ValueLayout.ADDRESS, ValueLayout.ADDRESS), keepError);
			MethodHandle wait = linker.downcallHandle(kernel.findOrThrow("WaitForSingleObject"),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT), keepError);
			MemorySegment error = arena.allocate(Linker.Option.captureStateLayout());
			MemorySegment process = (MemorySegment) open.invokeExact(error, SYNCHRONIZE | PROCESS_QUERY_LIMITED_INFORMATION,
				0, (int) processId);
			if (process.equals(MemorySegment.NULL))
				return hasEnded(processId, code(error));
			try
			{
				MemorySegment creationTime = arena.allocate(ValueLayout.JAVA_LONG);
				// Windows requires a place for the times of the exit and of the use of the processor too
				MemorySegment otherTimes = arena.allocate(ValueLayout.JAVA_LONG, 3);
				int read = (int) readTimes.invokeExact(error, process, creationTime, otherTimes,
					otherTimes.asSlice(ValueLayout.JAVA_LONG.byteSize()),
					otherTimes.asSlice(2 * ValueLayout.JAVA_LONG.byteSize()));
				if (read == 0)
				{
					throw new IOException("Windows does not report when process " + processId + " started: error " +
						code(error));
				}
				if (isAnotherProcess(start, creationTime.get(ValueLayout.JAVA_LONG, 0)))
					return true;
				int result = (int) wait.invokeExact(error, process, timeoutMillis);
				return switch (result)
				{
					case WAIT_OBJECT_0 -> true;
					case WAIT_TIMEOUT -> false;
					default -> throw new IOException("Windows cannot wait for process " + processId + " to end: error " +
						code(error));
				};
			}
			finally
			{
				int ignored = (int) close.invokeExact(process);
			}
		}
		catch (RuntimeException | LinkageError e)
		{
			throw new IOException("Cannot wait for process " + processId + " to end: " + e, e);
		}
		catch (IOException | Error e)
		{
			throw e;
		}
		catch (Throwable t)
		{
			throw new IOException("Cannot wait for process " + processId + " to end", t);
		}
	}

	/**
	 * Returns the error code of the last Windows call that failed.
	 *
	 * @param error the state that Java kept of that call
	 * @return the error code
	 */
	private static int code(MemorySegment error)
	{
		return error.get(ValueLayout.JAVA_INT,
			Linker.Option.captureStateLayout().byteOffset(PathElement.groupElement(WINDOWS_ERROR)));
	}

	/**
	 * Tells whether a process has ended, given why Windows did not open it.
	 *
	 * @param processId the process's identifier
	 * @param error     the Windows error code
	 * @return {@code true} if the process has ended
	 * @throws IOException if the error does not tell
	 */
	private static boolean hasEnded(long processId, int error) throws IOException
	{
		return switch (error)
		{
			case ERROR_INVALID_PARAMETER -> true;
			// Windows refuses a process that this user has no rights to, such as one of another user or of the system. The
			// caller could not have stopped such a process, so it was given the identifier after the stopped one ended.
			case ERROR_ACCESS_DENIED -> true;
			default -> throw new IOException("Windows does not tell whether process " + processId +
				" has ended: opening it failed with error " + error);
		};
	}

	/**
	 * Tells whether the process that has an identifier now is another one than the process that is waited for. The exit
	 * status does not tell: Windows reports 259 for a running process, and a process may also end with that status.
	 *
	 * @param start        the instant at which the process that is waited for started, or {@code null} if it was not
	 *                     reported
	 * @param creationTime the time at which Windows created the process that has the identifier now, in units of 100
	 *                     nanoseconds since {@link #WINDOWS_EPOCH}
	 * @return {@code true} if the two are known to be different processes
	 */
	private static boolean isAnotherProcess(Instant start, long creationTime)
	{
		if (start == null)
			return false;
		Instant created = WINDOWS_EPOCH.plusSeconds(creationTime / UNITS_PER_SECOND).
			plusNanos(creationTime % UNITS_PER_SECOND * 100);
		// Java reports a start in whole milliseconds
		return !created.truncatedTo(ChronoUnit.MILLIS).equals(start.truncatedTo(ChronoUnit.MILLIS));
	}
}
