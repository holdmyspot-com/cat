package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.HarnessProcessTermination;
import com.holdmyspot.cat.common.test.FakeProcessHandle;
import org.testng.annotations.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.TimeUnit;

/**
 * Tests that a terminated nested session's process tree stops without starting processes.
 */
public final class HarnessProcessTerminationTest
{
	/**
	 * Creates the test fixture.
	 */
	public HarnessProcessTerminationTest()
	{
	}

	/**
	 * Verifies that ending a nested session stops its process, children and grandchildren.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	public void terminatesVisibleChildren() throws IOException
	{
		FakeProcessHandle grandchild = new FakeProcessHandle(3, "1", true);
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true, grandchild);
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true, child);

		HarnessProcessTermination.terminate(new FakeProcess(parent), "harness");

		requireThat(parent.isAlive(), "parent.alive").isFalse();
		requireThat(child.isAlive(), "child.alive").isFalse();
		requireThat(grandchild.isAlive(), "grandchild.alive").isFalse();
	}

	/**
	 * Verifies that ending a nested session returns only once its children and grandchildren have exited, not merely
	 * once they were asked to stop: until then, a child keeps its working directory open, which on Windows cannot be
	 * deleted.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	public void terminateWaitsForDescendants() throws IOException
	{
		FakeProcessHandle grandchild = new FakeProcessHandle(3, "1", true).exitingWhenAwaited();
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true, grandchild).exitingWhenAwaited();
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true, child);

		HarnessProcessTermination.terminate(new FakeProcess(parent), "harness");

		requireThat(child.isAlive(), "child.alive").isFalse();
		requireThat(grandchild.isAlive(), "grandchild.alive").isFalse();
	}

	/**
	 * Verifies that a forced stop returns only once the process's children have exited, including one that the process
	 * started after its children were first listed.
	 *
	 * @throws IOException if termination fails
	 */
	@Test
	public void forcedStopWaitsForDescendants() throws IOException
	{
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true).exitingWhenAwaited();
		FakeProcessHandle late = new FakeProcessHandle(3, "1", true).exitingWhenAwaited();
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true, child).startingWhenStopped(late);

		HarnessProcessTermination.terminateForcibly(new FakeProcess(parent), "harness");

		requireThat(parent.isAlive(), "parent.alive").isFalse();
		requireThat(child.isAlive(), "child.alive").isFalse();
		requireThat(late.isAlive(), "late.alive").isFalse();
	}

	/**
	 * Verifies that shutdown stops the nested session's process, children and grandchildren.
	 */
	@Test
	public void immediatelyTerminatesVisibleChildren()
	{
		FakeProcessHandle grandchild = new FakeProcessHandle(3, "1", true);
		FakeProcessHandle child = new FakeProcessHandle(2, "1", true, grandchild);
		FakeProcessHandle parent = new FakeProcessHandle(1, "1", true, child);

		HarnessProcessTermination.terminateImmediately(new FakeProcess(parent));

		requireThat(parent.isAlive(), "parent.alive").isFalse();
		requireThat(child.isAlive(), "child.alive").isFalse();
		requireThat(grandchild.isAlive(), "grandchild.alive").isFalse();
	}

	/**
	 * Supplies a process whose lifecycle is represented by its in-memory handle.
	 */
	private static final class FakeProcess extends Process
	{
		private final FakeProcessHandle handle;

		/**
		 * Creates a process backed by the supplied handle.
		 *
		 * @param handle the process identity and lifecycle
		 */
		private FakeProcess(FakeProcessHandle handle)
		{
			this.handle = handle;
		}

		@Override
		public ProcessHandle toHandle()
		{
			return handle;
		}

		@Override
		public boolean isAlive()
		{
			return handle.isAlive();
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
			return exitValue();
		}

		@Override
		public boolean waitFor(long timeout, TimeUnit unit)
		{
			return !isAlive();
		}

		@Override
		public int exitValue()
		{
			if (isAlive())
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
}
