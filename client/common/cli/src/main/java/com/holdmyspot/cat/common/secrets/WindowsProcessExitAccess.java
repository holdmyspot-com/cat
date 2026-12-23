package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.WindowsProcessExit;
import java.io.IOException;
import java.time.Instant;

/**
 * Exposes to tests what {@link WindowsProcessExit} concludes from the answers of Windows, so that the tests run on
 * every platform.
 */
public interface WindowsProcessExitAccess
{
	/**
	 * Tells whether a process has ended, given why Windows did not open it.
	 *
	 * @param processId the process's identifier
	 * @param error     the Windows error code
	 * @return {@code true} if the process has ended
	 * @throws IOException if the error does not tell
	 */
	boolean hasEnded(long processId, int error) throws IOException;

	/**
	 * Tells whether the process that has an identifier now is another one than the process that is waited for.
	 *
	 * @param start        the instant at which the process that is waited for started, or {@code null} if it was not
	 *                     reported
	 * @param creationTime the time at which Windows created the process that has the identifier now, in units of 100
	 *                     nanoseconds since the start of the year 1601 in UTC
	 * @return {@code true} if the two are known to be different processes
	 */
	boolean isAnotherProcess(Instant start, long creationTime);
}
