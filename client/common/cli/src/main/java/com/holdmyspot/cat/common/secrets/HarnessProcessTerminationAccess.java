package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.WindowsProcessExit;
import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

/**
 * Lets tests of {@link HarnessProcessTermination} choose the platform that a process tree is stopped on, and what a
 * descendant that has an exit status does until it has ended.
 */
public interface HarnessProcessTerminationAccess
{
	/**
	 * Waits for a descendant that has an exit status to end, as {@link WindowsProcessExit} does on Windows.
	 */
	@FunctionalInterface
	interface DescendantWait
	{
		/**
		 * Waits until a descendant that has an exit status has ended.
		 *
		 * @param processId the descendant's identifier
		 * @param start     the instant at which the descendant started, or {@code null} if it was not reported
		 * @param timeout   the longest time to wait
		 * @return {@code false} if the descendant had not ended when {@code timeout} passed
		 * @throws IOException if the wait fails
		 */
		boolean await(long processId, Instant start, Duration timeout) throws IOException;
	}

	/**
	 * Stops a process tree as {@link HarnessProcessTermination#terminateForcibly(Process, String)} does.
	 *
	 * @param process  the process whose tree is stopped
	 * @param name     what the process is, for diagnostics
	 * @param platform the platform that the processes run on
	 * @param wait     waits for a descendant to end, which only Windows needs
	 * @throws IOException if a process does not exit after it is stopped
	 */
	void terminateForcibly(Process process, String name, Platform platform, DescendantWait wait) throws IOException;

	/**
	 * Stops a runner as {@link HarnessProcessTermination#stopRunner(Process)} does.
	 *
	 * @param runner   the runner
	 * @param platform the platform that the processes run on
	 * @param wait     waits for a descendant to end, which only Windows needs
	 * @throws IOException if the thread is interrupted, or a process does not exit after it is stopped forcibly
	 */
	void stopRunner(Process runner, Platform platform, DescendantWait wait) throws IOException;
}
