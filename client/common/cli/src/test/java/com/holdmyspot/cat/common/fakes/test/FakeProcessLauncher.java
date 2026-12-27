package com.holdmyspot.cat.common.fakes.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.ExecutableFiles.ProcessLauncher;
import com.holdmyspot.cat.common.test.FakeProcessHandle;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Stands in for the operating system's process start: it records each configured process and returns, in place of the
 * started program, a process that runs until it is destroyed. No operating-system process starts.
 * <p>
 * The program reads and writes nothing, except for the standard error that the launcher was created with. As
 * {@link ProcessBuilder#redirectError(File)} documents, that text goes to the file to which the configuration
 * redirects standard error, or else to the returned process's {@link Process#getErrorStream()}.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class FakeProcessLauncher implements ProcessLauncher
{
	private static final String START = "1";
	private final byte[] stderr;
	private final List<ProcessBuilder> started = new ArrayList<>();

	/**
	 * Creates a launcher that has started nothing, and whose programs write nothing.
	 */
	public FakeProcessLauncher()
	{
		this("");
	}

	/**
	 * Creates a launcher that has started nothing.
	 *
	 * @param stderr the text that each started program writes to its standard error
	 * @throws NullPointerException if {@code stderr} is null
	 */
	public FakeProcessLauncher(String stderr)
	{
		requireThat(stderr, "stderr").isNotNull();
		this.stderr = stderr.getBytes(UTF_8);
	}

	@Override
	public Process start(ProcessBuilder builder) throws IOException
	{
		File redirect = builder.redirectError().file();
		byte[] piped = stderr;
		if (redirect != null && stderr.length > 0)
		{
			Files.write(redirect.toPath(), stderr);
			piped = new byte[0];
		}
		synchronized (this)
		{
			started.add(builder);
			return new RunningProcess(Long.MAX_VALUE - started.size(), piped);
		}
	}

	/**
	 * Returns the configured processes that were started.
	 *
	 * @return the configurations, in start order
	 */
	public List<ProcessBuilder> started()
	{
		synchronized (this)
		{
			return List.copyOf(started);
		}
	}

	/**
	 * A started program that runs until it is destroyed.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	private static final class RunningProcess extends Process
	{
		private final FakeProcessHandle handle;
		private final CountDownLatch ended = new CountDownLatch(1);
		private final InputStream errorStream;

		/**
		 * Creates a process.
		 *
		 * @param pid   the process identifier
		 * @param piped what the program writes to the pipe of its standard error
		 */
		RunningProcess(long pid, byte[] piped)
		{
			this.handle = new FakeProcessHandle(pid, START, ended);
			this.errorStream = new ByteArrayInputStream(piped);
		}

		@Override
		public OutputStream getOutputStream()
		{
			return OutputStream.nullOutputStream();
		}

		@Override
		public InputStream getInputStream()
		{
			return InputStream.nullInputStream();
		}

		@Override
		public InputStream getErrorStream()
		{
			return errorStream;
		}

		@Override
		public int waitFor() throws InterruptedException
		{
			ended.await();
			return exitValue();
		}

		@Override
		public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException
		{
			return ended.await(timeout, unit);
		}

		@Override
		public int exitValue()
		{
			if (ended.getCount() != 0)
				throw new IllegalThreadStateException("The process has not exited");
			return 143;
		}

		@Override
		public void destroy()
		{
			ended.countDown();
		}

		@Override
		public ProcessHandle toHandle()
		{
			return handle;
		}
	}
}
