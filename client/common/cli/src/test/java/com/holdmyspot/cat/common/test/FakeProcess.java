package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Supplies a process whose lifecycle is represented by its in-memory handle.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe, as the JDK's processes are.
 */
public final class FakeProcess extends Process
{
	private final FakeProcessHandle handle;
	/**
	 * Indicates whether the process keeps running although its handle reports its exit.
	 */
	private volatile boolean ending;

	/**
	 * Creates a process backed by the supplied handle.
	 *
	 * @param handle the process identity and lifecycle
	 * @throws NullPointerException if {@code handle} is null
	 */
	public FakeProcess(FakeProcessHandle handle)
	{
		requireThat(handle, "handle").isNotNull();
		this.handle = handle;
	}

	/**
	 * Makes this process publish its exit status, and complete its exit future, before it has ended, as a Windows
	 * process does that still has to close its files. It has ended once something waits for its end.
	 *
	 * @return this
	 */
	public FakeProcess endingAfterExitStatus()
	{
		ending = true;
		return this;
	}

	@Override
	public ProcessHandle toHandle()
	{
		return handle;
	}

	@Override
	public boolean isAlive()
	{
		return handle.isAlive() || ending;
	}

	@Override
	public void destroy()
	{
		handle.destroy();
	}

	@Override
	public Process destroyForcibly()
	{
		handle.destroyForcibly();
		return this;
	}

	@Override
	public int waitFor()
	{
		if (isAlive())
			throw new AssertionError("Waits without a time limit for a process that does not exit");
		return exitValue();
	}

	@Override
	public CompletableFuture<Process> onExit()
	{
		CompletableFuture<ProcessHandle> exit = handle.onExit();
		if (exit instanceof ExpiredExit)
			return new ExpiredExit<>();
		return exit.thenApply(_ -> this);
	}

	@Override
	public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException
	{
		if (Thread.interrupted())
			throw new InterruptedException();
		if (!handle.isAlive())
			ending = false;
		return !isAlive();
	}

	@Override
	public int exitValue()
	{
		if (handle.isAlive())
			throw new IllegalThreadStateException("Process is still running");
		return 0;
	}

	@Override
	public OutputStream getOutputStream()
	{
		throw new UnsupportedOperationException();
	}

	@Override
	public InputStream getInputStream()
	{
		throw new UnsupportedOperationException();
	}

	@Override
	public InputStream getErrorStream()
	{
		throw new UnsupportedOperationException();
	}
}
