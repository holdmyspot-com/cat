package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.PortableFiles;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * A running program whose stdout and stderr the process that started it writes to two log files that it creates. Both
 * files are created before the program runs, only where nothing exists at their paths. Another process that replaces a
 * log's path, such as by planting a symbolic link there, cannot redirect what is written.
 * <p>
 * The program's stdout and stderr are read from the logs, not from this object's streams, which are empty.
 * {@link #waitFor()} and {@link #waitFor(long, TimeUnit)} return once the program has exited and its output up to then
 * is in the logs. Output that a process that the program started writes after the program exited is not logged. The
 * logs stop growing if the process that started the program ends. If a log cannot be written, the thread that writes it
 * reports the failure as an uncaught exception, and the program can no longer write the output that the log receives.
 * <p>
 * Stopping this process leaves its streams open, so output that the program wrote before it stopped is logged.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class LoggedProcess extends Process
{
	private final Process process;
	private final List<Thread> copies;

	/**
	 * Creates a running program whose outputs are being logged.
	 *
	 * @param process the program
	 * @param copies  the threads that write the program's outputs to the logs
	 */
	private LoggedProcess(Process process, List<Thread> copies)
	{
		this.process = process;
		this.copies = copies;
	}

	@Override
	public OutputStream getOutputStream()
	{
		return process.getOutputStream();
	}

	@Override
	public InputStream getInputStream()
	{
		return InputStream.nullInputStream();
	}

	@Override
	public InputStream getErrorStream()
	{
		return InputStream.nullInputStream();
	}

	@Override
	public int waitFor() throws InterruptedException
	{
		int status = process.waitFor();
		for (Thread copy : copies)
			copy.join();
		return status;
	}

	@Override
	public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException
	{
		requireThat(unit, "unit").isNotNull();
		long deadline = System.nanoTime() + unit.toNanos(timeout);
		if (!process.waitFor(timeout, unit))
			return false;
		for (Thread copy : copies)
		{
			if (!copy.join(Duration.ofNanos(deadline - System.nanoTime())))
				return false;
		}
		return true;
	}

	@Override
	public int exitValue()
	{
		return process.exitValue();
	}

	@Override
	public boolean isAlive()
	{
		return process.isAlive();
	}

	@Override
	public boolean supportsNormalTermination()
	{
		return process.supportsNormalTermination();
	}

	@Override
	public ProcessHandle toHandle()
	{
		return process.toHandle();
	}

	@Override
	public void destroy()
	{
		// Process.destroy() closes the streams on Linux and discards the output that was not read yet
		process.toHandle().destroy();
	}

	@Override
	public Process destroyForcibly()
	{
		process.toHandle().destroyForcibly();
		return this;
	}

	/**
	 * Starts a program whose stdout and stderr are written to new log files.
	 *
	 * @param executables runs the program
	 * @param builder     the program to run, whose stdout and stderr are piped, as a new builder's are
	 * @param outputLog   the file that receives the stdout
	 * @param errorLog    the file that receives the stderr
	 * @return the running program
	 * @throws NullPointerException       if any argument is null
	 * @throws FileAlreadyExistsException if something exists at {@code outputLog} or {@code errorLog}, in which case the
	 *                                    program does not run
	 * @throws IOException                if a log cannot be created or the program cannot start
	 */
	static Process start(ExecutableFiles executables, ProcessBuilder builder, Path outputLog, Path errorLog)
		throws IOException
	{
		requireThat(executables, "executables").isNotNull();
		requireThat(builder, "builder").isNotNull();
		requireThat(outputLog, "outputLog").isNotNull();
		requireThat(errorLog, "errorLog").isNotNull();

		OutputStream output = PortableFiles.createNew(outputLog);
		OutputStream error = null;
		Process process;
		try
		{
			error = PortableFiles.createNew(errorLog);
			process = executables.run(builder);
		}
		catch (IOException | RuntimeException e)
		{
			closeAfter(e, output);
			if (error != null)
				closeAfter(e, error);
			throw e;
		}
		return new LoggedProcess(process, List.of(
			copy(process, process.getInputStream(), output, outputLog),
			copy(process, process.getErrorStream(), error, errorLog)));
	}

	/**
	 * Closes a log after a failure to start, without replacing that failure.
	 *
	 * @param failure the failure to start
	 * @param log     the log
	 */
	private static void closeAfter(Exception failure, OutputStream log)
	{
		try
		{
			log.close();
		}
		catch (IOException e)
		{
			failure.addSuppressed(e);
		}
	}

	/**
	 * Starts a thread that writes one of a program's outputs to its log until the program has exited and the output up
	 * to then is written.
	 *
	 * @param process the program
	 * @param stream  the program's stdout or stderr, which the thread closes
	 * @param log     the open log, which the thread closes
	 * @param file    the log's path, for diagnostics
	 * @return the thread
	 */
	private static Thread copy(Process process, InputStream stream, OutputStream log, Path file)
	{
		return Thread.ofVirtual().name("log-writer").start(() ->
		{
			try (InputStream source = new ProcessOutput(process, stream);
				OutputStream destination = log)
			{
				source.transferTo(destination);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException("Cannot write the log " + file, e);
			}
		});
	}
}
