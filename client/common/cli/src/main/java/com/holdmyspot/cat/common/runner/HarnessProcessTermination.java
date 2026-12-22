package com.holdmyspot.cat.common.runner;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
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
		List<ProcessHandle> descendants = process.toHandle().descendants().toList();
		descendants.forEach(ProcessHandle::destroy);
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
		private final List<ProcessHandle> descendants;
		private final Streams streams;

		/**
		 * Creates a request.
		 *
		 * @param process     the process whose tree was asked to stop
		 * @param descendants the descendants that were listed then
		 * @param streams     what stopping does to the process's streams
		 */
		private RequestedStop(Process process, List<ProcessHandle> descendants, Streams streams)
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
			awaitStop(process, new ArrayList<>(descendants), streams, name);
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
	private static void awaitStop(Process process, List<ProcessHandle> descendants, Streams streams, String name)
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
	private static void stopOutlasting(Process process, List<ProcessHandle> descendants, Streams streams, String name)
		throws IOException
	{
		// Listed while the process runs, because Linux and macOS give its children another parent once it exits
		List<ProcessHandle> remaining = process.toHandle().descendants().toList();
		remaining.forEach(ProcessHandle::destroyForcibly);
		descendants.addAll(remaining);
		streams.stopForcibly(process);
		awaitForcedExit(process.onExit(), name);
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
		requireThat(runner, "runner").isNotNull();
		List<ProcessHandle> descendants = runner.toHandle().descendants().toList();
		try
		{
			if (runner.isAlive())
			{
				runner.destroy();
				if (!runner.waitFor(GRACEFUL_TERMINATION_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS))
				{
					runner.destroyForcibly();
					awaitForcedExit(runner.onExit(), "The runner");
				}
			}
			List<ProcessHandle> remaining = descendants.stream().filter(ProcessHandle::isAlive).toList();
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
			stopDescendants(runner, remaining, "The runner");
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			terminateForcibly(runner, "The runner");
			// Those listed above that the runner's exit gave another parent
			stopDescendants(runner, descendants, "The runner");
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
		terminateForcibly(process, Streams.CLOSE, name);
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
		terminateForcibly(process, Streams.KEEP_OPEN, name);
	}

	/**
	 * Stops a process tree at once.
	 *
	 * @param process the process whose tree is stopped
	 * @param streams what stopping does to the process's streams
	 * @param name    what the process is, for diagnostics
	 * @throws IOException if a process does not exit after it is stopped
	 */
	private static void terminateForcibly(Process process, Streams streams, String name) throws IOException
	{
		requireThat(process, "process").isNotNull();
		requireThat(name, "name").isNotNull();
		// Listed while the process runs, because Linux and macOS give its children another parent once it exits
		List<ProcessHandle> descendants = process.toHandle().descendants().toList();
		// The process first, so that it cannot react to the end of a child by starting another
		streams.stopForcibly(process);
		descendants.forEach(ProcessHandle::destroyForcibly);
		awaitForcedExit(process.onExit(), name);
		stopDescendants(process, descendants, name);
	}

	/**
	 * Stops forcibly what remains of the tree of a process that has exited, and returns once each of those processes has
	 * exited.
	 *
	 * @param process the process that has exited
	 * @param listed  the descendants that were listed while the process ran
	 * @param name    what the process is, for diagnostics
	 * @throws IOException if a process does not exit
	 */
	private static void stopDescendants(Process process, List<ProcessHandle> listed, String name) throws IOException
	{
		Set<ProcessHandle> remaining = new LinkedHashSet<>(listed);
		// Windows keeps an exited process's ID as the parent ID of its children, so this also finds a child that the
		// process started after its descendants were listed
		process.toHandle().descendants().forEach(remaining::add);
		for (ProcessHandle descendant : List.copyOf(remaining))
		{
			// The ID of a process that has exited may belong to another one, whose children are not part of this tree
			if (descendant.isAlive())
				descendant.descendants().forEach(remaining::add);
		}
		remaining.forEach(ProcessHandle::destroyForcibly);
		// A process exits some time after it is stopped, and until then it holds its working directory and files open
		awaitForcedExit(CompletableFuture.allOf(remaining.stream().map(ProcessHandle::onExit).
			toArray(CompletableFuture<?>[]::new)), name);
	}

	/**
	 * Waits for processes that were stopped forcibly to exit, however the waiting thread is interrupted.
	 *
	 * @param exit completes once the processes have exited
	 * @param name what the process whose tree is stopped is, for diagnostics
	 * @throws IOException if they do not exit within {@link #FORCED_EXIT_TIMEOUT}
	 */
	private static void awaitForcedExit(CompletableFuture<?> exit, String name) throws IOException
	{
		try
		{
			exit.orTimeout(FORCED_EXIT_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS).join();
		}
		catch (CompletionException e)
		{
			throw new IOException(name + ", or a process that it started, did not exit within " +
				FORCED_EXIT_TIMEOUT.toSeconds() + " seconds of being stopped", e);
		}
	}

	/**
	 * Prevents construction of utility class instances.
	 */
	private HarnessProcessTermination()
	{
	}
}
