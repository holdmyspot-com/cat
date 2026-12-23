package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.WindowsProcessExit;
import com.holdmyspot.cat.common.secrets.HarnessProcessTerminationAccess;
import com.holdmyspot.cat.common.secrets.HarnessProcessTerminationSecrets;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.Lock;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;


/**
 * Terminates a process, such as a harness, and every descendant that remains visible to its process handle.
 */
public final class HarnessProcessTermination
{
	private static final Duration GRACEFUL_TERMINATION_TIMEOUT = Duration.ofSeconds(5);
	/**
	 * The longest wait for a process that was stopped forcibly to exit.
	 */
	private static final Duration FORCED_EXIT_TIMEOUT = Duration.ofSeconds(30);

	static
	{
		HarnessProcessTerminationSecrets.setHarnessProcessTerminationAccess(new HarnessProcessTerminationAccess()
		{
			@Override
			public void terminateForcibly(Process process, String name, Platform platform, DescendantWait wait)
				throws IOException
			{
				HarnessProcessTermination.terminateForcibly(process, new Descendants(platform, wait), Streams.CLOSE, name);
			}

			@Override
			public void stopRunner(Process runner, Platform platform, DescendantWait wait) throws IOException
			{
				HarnessProcessTermination.stopRunner(runner, new Descendants(platform, wait));
			}
		});
	}

	/**
	 * What stopping a process does to the streams that connect the caller to it.
	 */
	private enum Streams
	{
		/**
		 * The process is stopped through {@link Process}, which on Linux closes its streams and discards the output that
		 * was not read yet.
		 */
		CLOSE,
		/**
		 * The process is stopped through its {@link ProcessHandle}, which leaves its streams open.
		 */
		KEEP_OPEN;

		/**
		 * Asks a process to stop.
		 *
		 * @param process the process
		 */
		private void stop(Process process)
		{
			switch (this)
			{
				case CLOSE -> process.destroy();
				case KEEP_OPEN -> process.toHandle().destroy();
			}
		}

		/**
		 * Stops a process forcibly.
		 *
		 * @param process the process
		 */
		private void stopForcibly(Process process)
		{
			switch (this)
			{
				case CLOSE -> process.destroyForcibly();
				case KEEP_OPEN -> process.toHandle().destroyForcibly();
			}
		}
	}

	/**
	 * Stops a process tree, such as a harness's before its runner publishes a terminal result. The processes are asked
	 * to stop, those that remain are stopped forcibly, and the method returns once each of them has exited, so that none
	 * of them still holds its working directory or a file open. An interrupted thread does not wait for the processes to
	 * stop by themselves: they are stopped forcibly, and the method fails once each of them has exited. Output of the
	 * process that was not read yet may be lost; a caller that reads it afterwards uses
	 * {@link #terminateKeepingOutput(Process, String)}.
	 *
	 * @param process the process whose tree is stopped
	 * @param name    what the process is, for diagnostics
	 * @throws IOException if the thread is interrupted, or a process does not exit after it is stopped forcibly
	 */
	public static void terminate(Process process, String name) throws IOException
	{
		requestStop(process, Streams.CLOSE).await(name);
	}

	/**
	 * Stops a process tree as {@link #terminate(Process, String)} does, but leaves the process's streams open, so that
	 * the caller can still read the output that the process wrote before it stopped. The caller closes the streams.
	 *
	 * @param process the process whose tree is stopped
	 * @param name    what the process is, for diagnostics
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the thread is interrupted, or a process does not exit after it is stopped forcibly
	 */
	public static void terminateKeepingOutput(Process process, String name) throws IOException
	{
		requestStopKeepingOutput(process).await(name);
	}

	/**
	 * Asks a process tree to stop, without waiting for any of its processes to exit. A caller that stops several trees
	 * uses this to ask every one of them before it waits for any. The process's streams stay open, also when
	 * {@link RequestedStop#await(String)} stops it forcibly, so that the caller can still read its output. The caller
	 * closes the streams.
	 *
	 * @param process the process whose tree is asked to stop
	 * @return the request, whose {@link RequestedStop#await(String)} finishes stopping the tree
	 * @throws NullPointerException if {@code process} is null
	 */
	public static RequestedStop requestStopKeepingOutput(Process process)
	{
		return requestStop(process, Streams.KEEP_OPEN);
	}

	/**
	 * Asks a process tree to stop.
	 *
	 * @param process the process whose tree is asked to stop
	 * @param streams what stopping does to the process's streams
	 * @return the request
	 */
	private static RequestedStop requestStop(Process process, Streams streams)
	{
		requireThat(process, "process").isNotNull();
		// Listed before any process is asked to stop, because a child of an exited process gets another parent
		Descendants descendants = new Descendants();
		descendants.addDescendantsOf(process.toHandle());
		descendants.handles().forEach(ProcessHandle::destroy);
		if (process.isAlive())
			streams.stop(process);
		return new RequestedStop(process, descendants, streams);
	}

	/**
	 * A process tree that was asked to stop.
	 */
	public static final class RequestedStop
	{
		private final Process process;
		/**
		 * The descendants that were listed when the tree was asked to stop.
		 */
		private final Descendants descendants;
		private final Streams streams;

		/**
		 * Creates a request.
		 *
		 * @param process     the process whose tree was asked to stop
		 * @param descendants the descendants that were listed then
		 * @param streams     what stopping does to the process's streams
		 */
		private RequestedStop(Process process, Descendants descendants, Streams streams)
		{
			this.process = process;
			this.descendants = descendants;
			this.streams = streams;
		}

		/**
		 * Stops forcibly the processes that outlast the wait for them to stop, and returns once each process of the tree
		 * has exited. An interrupt ends that wait: the processes are stopped forcibly at once, and the method fails once
		 * each of them has exited.
		 *
		 * @param name what the process is, for diagnostics
		 * @throws NullPointerException if {@code name} is null
		 * @throws IOException          if the thread is interrupted, or a process does not exit after it is stopped
		 *                              forcibly
		 */
		public void await(String name) throws IOException
		{
			requireThat(name, "name").isNotNull();
			awaitStop(process, descendants, streams, name);
		}
	}

	/**
	 * Finishes stopping a process tree that was asked to stop.
	 *
	 * @param process     the process whose tree was asked to stop
	 * @param descendants the descendants that were listed then, to which this method adds those that it finds later
	 * @param streams     what stopping does to the process's streams
	 * @param name        what the process is, for diagnostics
	 * @throws IOException if the thread is interrupted, or a process does not exit after it is stopped forcibly
	 */
	private static void awaitStop(Process process, Descendants descendants, Streams streams, String name)
		throws IOException
	{
		try
		{
			if (!process.waitFor(GRACEFUL_TERMINATION_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS))
				stopOutlasting(process, descendants, streams, name);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			// The caller has no time to give the processes, but none of them may keep running
			if (process.isAlive())
				stopOutlasting(process, descendants, streams, name);
			stopDescendants(process, descendants, name);
			throw new IOException("Interrupted while waiting for " + name + " and its descendants to exit, so they " +
				"were stopped forcibly", e);
		}
		stopDescendants(process, descendants, name);
	}

	/**
	 * Stops forcibly a process that did not stop when asked, and its descendants, and waits for the process to exit.
	 *
	 * @param process     the process
	 * @param descendants the descendants that were listed, to which this method adds those that it finds now
	 * @param streams     what stopping does to the process's streams
	 * @param name        what the process is, for diagnostics
	 * @throws IOException if the process does not exit
	 */
	private static void stopOutlasting(Process process, Descendants descendants, Streams streams, String name)
		throws IOException
	{
		// Listed while the process runs, because Linux and macOS give its children another parent once it exits
		descendants.addDescendantsOf(process.toHandle());
		descendants.handles().forEach(ProcessHandle::destroyForcibly);
		streams.stopForcibly(process);
		awaitForcedExit(process, name);
	}

	/**
	 * Stops a runner and every process that it started. The runner is asked to stop before its descendants, so that it
	 * sees its own stop before its harness ends and records no end for its nested session: a nested session whose runner
	 * its server stopped stays unended, so that its harness session can continue. The descendants that remain once the
	 * runner has ended are stopped too, forcibly if they outlast {@link #GRACEFUL_TERMINATION_TIMEOUT}. The method
	 * returns once the runner and each of those descendants has exited. An interrupted thread does not wait for them to
	 * stop by themselves: they are stopped forcibly, and the method fails once each of them has exited.
	 *
	 * @param runner the runner
	 * @throws NullPointerException if {@code runner} is null
	 * @throws IOException          if the thread is interrupted, or a process does not exit after it is stopped forcibly
	 */
	public static void stopRunner(Process runner) throws IOException
	{
		stopRunner(runner, new Descendants());
	}

	/**
	 * Stops a runner and every process that it started, as {@link #stopRunner(Process)} describes.
	 *
	 * @param runner      the runner
	 * @param descendants receives the runner's descendants
	 * @throws IOException if the thread is interrupted, or a process does not exit after it is stopped forcibly
	 */
	private static void stopRunner(Process runner, Descendants descendants) throws IOException
	{
		requireThat(runner, "runner").isNotNull();
		descendants.addDescendantsOf(runner.toHandle());
		try
		{
			if (runner.isAlive())
			{
				runner.destroy();
				if (!runner.waitFor(GRACEFUL_TERMINATION_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS))
				{
					runner.destroyForcibly();
					awaitForcedExit(runner, "The runner");
				}
			}
			List<ProcessHandle> remaining = descendants.handles().stream().filter(ProcessHandle::isAlive).toList();
			remaining.forEach(ProcessHandle::destroy);
			for (ProcessHandle descendant : remaining)
			{
				try
				{
					descendant.onExit().get(GRACEFUL_TERMINATION_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
				}
				catch (ExecutionException | TimeoutException _)
				{
					// Stopped forcibly below, with a wait for its exit
				}
			}
			// Also those that already have an exit status, because on Windows they may still hold their files open
			stopDescendants(runner, descendants, "The runner");
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			// Also those listed above that the runner's exit gave another parent
			terminateForcibly(runner, descendants, Streams.CLOSE, "The runner");
			throw new IOException("Interrupted while waiting for the runner and its descendants to exit, so they were " +
				"stopped forcibly", e);
		}
	}

	/**
	 * Immediately stops a process tree during JVM shutdown without waiting for each process to report its exit.
	 *
	 * @param process the process whose inherited children must not outlive the owning JVM
	 */
	public static void terminateImmediately(Process process)
	{
		process.toHandle().descendants().forEach(ProcessHandle::destroyForcibly);
		if (process.isAlive())
			process.destroyForcibly();
	}

	/**
	 * Takes a lock that guards writes to a process's input. A write to a process that stopped reading lasts until the
	 * process ends, and a wait for its answer can last as long, so a lock that stays taken for longer than the given time
	 * is freed by stopping the process tree forcibly, keeping its output readable. An interrupted thread does not wait:
	 * it stops the process tree at once, and stays interrupted.
	 *
	 * @param lock    the lock, which the calling thread does not hold; it holds the lock once this method returns
	 * @param process the process whose tree is stopped if the lock stays taken
	 * @param wait    how long to wait for the lock before stopping the process
	 * @param name    what the process is, for diagnostics
	 * @return whether the process tree was stopped
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a process does not exit after it is stopped, in which case the lock is not taken
	 */
	public static boolean lockStoppingHolder(Lock lock, Process process, Duration wait, String name) throws IOException
	{
		requireThat(lock, "lock").isNotNull();
		requireThat(wait, "wait").isNotNull();
		if (lock.tryLock())
			return false;
		try
		{
			if (lock.tryLock(wait.toNanos(), TimeUnit.NANOSECONDS))
				return false;
		}
		catch (InterruptedException _)
		{
			Thread.currentThread().interrupt();
		}
		terminateForciblyKeepingOutput(process, name);
		lock.lock();
		return true;
	}

	/**
	 * Stops a process tree at once, without asking its processes to stop first, and returns once each of its processes
	 * has exited. An interrupted thread waits for the exits too, and stays interrupted. Output of the process that was
	 * not read yet may be lost; a caller that reads it afterwards uses
	 * {@link #terminateForciblyKeepingOutput(Process, String)}.
	 *
	 * @param process the process whose tree is stopped
	 * @param name    what the process is, for diagnostics
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a process does not exit after it is stopped
	 */
	public static void terminateForcibly(Process process, String name) throws IOException
	{
		terminateForcibly(process, new Descendants(), Streams.CLOSE, name);
	}

	/**
	 * Stops a process tree as {@link #terminateForcibly(Process, String)} does, but leaves the process's streams open,
	 * so that the caller can still read the output that the process wrote before it stopped. The caller closes the
	 * streams.
	 *
	 * @param process the process whose tree is stopped
	 * @param name    what the process is, for diagnostics
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a process does not exit after it is stopped
	 */
	public static void terminateForciblyKeepingOutput(Process process, String name) throws IOException
	{
		terminateForcibly(process, new Descendants(), Streams.KEEP_OPEN, name);
	}

	/**
	 * Stops a process tree at once.
	 *
	 * @param process     the process whose tree is stopped
	 * @param descendants descendants of the process that were listed before, to which this method adds those that it
	 *                    finds
	 * @param streams     what stopping does to the process's streams
	 * @param name        what the process is, for diagnostics
	 * @throws IOException if a process does not exit after it is stopped
	 */
	private static void terminateForcibly(Process process, Descendants descendants, Streams streams, String name)
		throws IOException
	{
		requireThat(process, "process").isNotNull();
		requireThat(name, "name").isNotNull();
		// Listed while the process runs, because Linux and macOS give its children another parent once it exits
		descendants.addDescendantsOf(process.toHandle());
		// The process first, so that it cannot react to the end of a child by starting another
		streams.stopForcibly(process);
		descendants.handles().forEach(ProcessHandle::destroyForcibly);
		awaitForcedExit(process, name);
		stopDescendants(process, descendants, name);
	}

	/**
	 * Stops forcibly what remains of the tree of a process that has exited, and returns once each of those processes has
	 * exited.
	 *
	 * @param process     the process that has exited
	 * @param descendants the descendants that were listed while the process ran, to which this method adds those that it
	 *                    finds now
	 * @param name        what the process is, for diagnostics
	 * @throws IOException if a process does not exit
	 */
	private static void stopDescendants(Process process, Descendants descendants, String name) throws IOException
	{
		// Windows keeps an exited process's ID as the parent ID of its children, so this also finds a child that the
		// process started after its descendants were listed
		descendants.addDescendantsOf(process.toHandle());
		for (ProcessHandle descendant : descendants.handles())
		{
			// The ID of a process that has exited may belong to another one, whose children are not part of this tree
			if (descendant.isAlive())
				descendants.addDescendantsOf(descendant);
		}
		descendants.handles().forEach(ProcessHandle::destroyForcibly);
		// A process exits some time after it is stopped, and until then it holds its working directory and files open
		descendants.awaitForcedExit(name);
	}

	/**
	 * Waits for a process that was stopped forcibly to end, however the waiting thread is interrupted.
	 *
	 * @param process the process
	 * @param name    what the process is, for diagnostics
	 * @throws IOException if it does not end within {@link #FORCED_EXIT_TIMEOUT}
	 */
	private static void awaitForcedExit(Process process, String name) throws IOException
	{
		long deadline = System.nanoTime() + FORCED_EXIT_TIMEOUT.toNanos();
		awaitExitStatus(process.onExit(), deadline, name);

		// Windows completes onExit() once the process has an exit status, before it closes the process's working directory
		// and files. isAlive() and waitFor() tell when it has.
		boolean interrupted = false;
		try
		{
			while (process.isAlive())
			{
				try
				{
					if (!process.waitFor(deadline - System.nanoTime(), TimeUnit.NANOSECONDS))
						throw new IOException(outlastedStop(name));
				}
				catch (InterruptedException _)
				{
					interrupted = true;
				}
			}
		}
		finally
		{
			if (interrupted)
				Thread.currentThread().interrupt();
		}
	}

	/**
	 * The descendants of a process whose tree is stopped.
	 */
	private static final class Descendants
	{
		private final Platform platform;
		private final HarnessProcessTerminationAccess.DescendantWait wait;
		/**
		 * The descendants in the order in which they were found, each with the instant at which it started, or
		 * {@code null} if that instant was not reported or the platform does not need it.
		 */
		private final Map<ProcessHandle, Instant> starts = new LinkedHashMap<>();

		/**
		 * Creates an empty set of descendants that run on the current platform.
		 */
		private Descendants()
		{
			this(Platform.current(), WindowsProcessExit::await);
		}

		/**
		 * Creates an empty set of descendants.
		 *
		 * @param platform the platform that the processes run on
		 * @param wait     waits for a descendant to end on Windows
		 */
		private Descendants(Platform platform, HarnessProcessTerminationAccess.DescendantWait wait)
		{
			this.platform = platform;
			this.wait = wait;
		}

		/**
		 * Adds the descendants that a process has now.
		 *
		 * @param process the process whose tree is stopped, or one of its descendants
		 */
		private void addDescendantsOf(ProcessHandle process)
		{
			for (ProcessHandle descendant : process.descendants().toList())
			{
				Instant start = null;
				// Read now, because a process that has exited reports no start, and only the start tells it from a later
				// process that Windows gave its identifier
				if (platform.isWindows())
					start = descendant.info().startInstant().orElse(null);
				starts.putIfAbsent(descendant, start);
			}
		}

		/**
		 * Returns the descendants that were added until now.
		 *
		 * @return a list that later additions do not change
		 */
		private List<ProcessHandle> handles()
		{
			return List.copyOf(starts.keySet());
		}

		/**
		 * Waits for the descendants, which were stopped forcibly, to end, however the waiting thread is interrupted.
		 *
		 * @param name what the process whose tree is stopped is, for diagnostics
		 * @throws IOException if they do not end within {@link #FORCED_EXIT_TIMEOUT}
		 */
		private void awaitForcedExit(String name) throws IOException
		{
			long deadline = System.nanoTime() + FORCED_EXIT_TIMEOUT.toNanos();
			for (ProcessHandle descendant : starts.keySet())
			{
				// The ID of a process that is not alive may belong to another one, which onExit() would wait for
				if (descendant.isAlive())
					awaitExitStatus(descendant.onExit(), deadline, name);
			}
			if (!platform.isWindows())
				return;

			// A process handle on Windows reports the exit status, which the process has before Windows closes its working
			// directory and files
			for (Map.Entry<ProcessHandle, Instant> descendant : starts.entrySet())
			{
				boolean ended = wait.await(descendant.getKey().pid(), descendant.getValue(),
					Duration.ofNanos(deadline - System.nanoTime()));
				if (!ended)
					throw new IOException(outlastedStop(name));
			}
		}
	}

	/**
	 * Waits for a process that was stopped forcibly to have an exit status, however the waiting thread is interrupted.
	 *
	 * @param exit     completes once the process has an exit status
	 * @param deadline the {@link System#nanoTime()} at which the wait fails
	 * @param name     what the process whose tree is stopped is, for diagnostics
	 * @throws IOException if it has none when {@code deadline} passes
	 */
	private static void awaitExitStatus(CompletableFuture<?> exit, long deadline, String name) throws IOException
	{
		try
		{
			exit.orTimeout(deadline - System.nanoTime(), TimeUnit.NANOSECONDS).join();
		}
		catch (CompletionException e)
		{
			throw new IOException(outlastedStop(name), e);
		}
	}

	/**
	 * Describes the failure of a process, or of one that it started, to end in time after it was stopped forcibly.
	 *
	 * @param name what the process whose tree is stopped is
	 * @return the message
	 */
	private static String outlastedStop(String name)
	{
		return name + ", or a process that it started, did not exit within " + FORCED_EXIT_TIMEOUT.toSeconds() +
			" seconds of being stopped";
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private HarnessProcessTermination()
	{
	}
}
