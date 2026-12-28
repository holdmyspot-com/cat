package com.holdmyspot.cat.common.optimizer.cli;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.secrets.HookPipeFactory;
import com.holdmyspot.cat.common.secrets.HookPipes;

import java.io.Closeable;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The pipes from which CAT reads one hook's standard output and standard error.
 * <p>
 * On Linux and macOS CAT creates the pipes and opens them for reading before the hook starts, so that a hook that exits
 * at once loses no output and cannot hide a process that still holds it. A pipe ends only once every process that holds
 * a writing end of it has closed it, so CAT closes its own writing ends once the hook has started. Otherwise CAT reads
 * the process's own streams.
 */
final class HookOutputPipes implements HookPipes
{
	/**
	 * CAT's writing ends that are still open.
	 */
	private final List<Closeable> writingEnds;
	/**
	 * The reader of the standard output's pipe, or null to read the process's own stream.
	 */
	private final InputStream standardOutput;
	/**
	 * The reader of the standard error's pipe, or null to read the process's own stream.
	 */
	private final InputStream standardError;

	/**
	 * Creates the source of one hook's output.
	 *
	 * @param writingEnds    CAT's writing ends of the pipes
	 * @param standardOutput the reader of the standard output's pipe, or null to read the process's own stream
	 * @param standardError  the reader of the standard error's pipe, or null to read the process's own stream
	 */
	private HookOutputPipes(List<Closeable> writingEnds, InputStream standardOutput, InputStream standardError)
	{
		this.writingEnds = new ArrayList<>(writingEnds);
		this.standardOutput = standardOutput;
		this.standardError = standardError;
	}

	/**
	 * Prepares the reading of a hook's output, before the hook starts.
	 *
	 * @param builder   the builder that starts the hook, whose standard output and standard error are redirected into
	 *                  CAT's pipes if CAT creates them
	 * @param directory the comparison's folder
	 * @param source    where CAT reads the hook's output from
	 * @return the source of the hook's two streams, which the caller closes
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a pipe cannot be created or opened
	 */
	static HookPipes open(ProcessBuilder builder, Path directory, HookCheck.OutputSource source) throws IOException
	{
		requireThat(builder, "builder").isNotNull();
		requireThat(directory, "directory").isNotNull();
		requireThat(source, "source").isNotNull();
		if (source == HookCheck.OutputSource.OWNED_PIPES && !Platform.current().isWindows())
			return open(builder, directory, platformFactory());
		return new HookOutputPipes(List.of(), null, null);
	}

	/**
	 * Creates the pipes for one hook, opens them for reading and redirects the builder's standard output and standard
	 * error into them.
	 *
	 * @param builder   the builder that starts the hook
	 * @param directory the folder for pipes that have a file name
	 * @param factory   the operating system's operation that creates a pipe
	 * @return the pipes, which the caller closes
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a pipe cannot be created or opened, in which case nothing is held open
	 */
	static HookPipes open(ProcessBuilder builder, Path directory, HookPipeFactory factory) throws IOException
	{
		requireThat(builder, "builder").isNotNull();
		requireThat(directory, "directory").isNotNull();
		requireThat(factory, "factory").isNotNull();
		OpenedPipe output = openPipe(factory, directory, "standard output");
		OpenedPipe error;
		try
		{
			error = openPipe(factory, directory, "standard error");
		}
		catch (IOException | RuntimeException e)
		{
			closeSuppressed(e, output.writingEnd(), output.reader());
			throw e;
		}
		builder.redirectOutput(output.writePath().toFile()).redirectError(error.writePath().toFile());
		return new HookOutputPipes(List.of(output.writingEnd(), error.writingEnd()), output.reader(), error.reader());
	}

	/**
	 * Returns this platform's operation that creates a pipe.
	 *
	 * @return the operation
	 * @throws UnsupportedOperationException if the platform is neither Linux nor macOS
	 */
	static HookPipeFactory platformFactory()
	{
		Platform platform = Platform.current();
		if (platform.isLinux())
			return CLibraryPipes::createAnonymous;
		if (platform.isMacos())
			return CLibraryPipes::createNamed;
		throw new UnsupportedOperationException("CAT creates pipes for hooks only on Linux and macOS, not on " +
			platform);
	}

	/**
	 * Creates one pipe and opens it for reading.
	 *
	 * @param factory   the operating system's operation that creates a pipe
	 * @param directory the folder for a pipe that has a file name
	 * @param output    the hook's output that the pipe carries, as a failure names it
	 * @return the opened pipe
	 * @throws IOException if the pipe cannot be created or opened, in which case nothing is held open
	 */
	// Only FileInputStream tells how much a pipe holds: the available() of the stream that Files.newInputStream returns
	// relies on a file's size and position, which a pipe does not have
	@SuppressWarnings("PMD.AvoidFileStream")
	private static OpenedPipe openPipe(HookPipeFactory factory, Path directory, String output) throws IOException
	{
		HookPipeFactory.Pipe pipe;
		try
		{
			pipe = factory.create(directory);
		}
		catch (IOException e)
		{
			throw new IOException("Cannot create the pipe for the hook's " + output + ": " + e.getMessage(), e);
		}
		InputStream reader = null;
		try (Closeable _ = pipe.setup())
		{
			reader = new FileInputStream(pipe.readPath().toFile());
		}
		catch (IOException e)
		{
			IOException failure = new IOException("Cannot open the pipe of the hook's " + output + " for reading: " +
				e.getMessage(), e);
			closeSuppressed(failure, pipe.writingEnd(), reader);
			throw failure;
		}
		return new OpenedPipe(pipe.writePath(), pipe.writingEnd(), reader);
	}

	/**
	 * Releases what was opened before a failure.
	 *
	 * @param failure the failure, which keeps each failure to release as a suppressed one
	 * @param opened  what to close; a null element is skipped
	 */
	private static void closeSuppressed(Exception failure, Closeable... opened)
	{
		for (Closeable resource : opened)
		{
			try (resource)
			{
				// Closing the resource is all there is to do
			}
			catch (IOException e)
			{
				failure.addSuppressed(e);
			}
		}
	}

	@Override
	public InputStream standardOutput(Process process)
	{
		requireThat(process, "process").isNotNull();
		if (standardOutput == null)
			return process.getInputStream();
		return standardOutput;
	}

	@Override
	public InputStream standardError(Process process)
	{
		requireThat(process, "process").isNotNull();
		if (standardError == null)
			return process.getErrorStream();
		return standardError;
	}

	@Override
	public void closeWritingEnds() throws IOException
	{
		IOException failure = new IOException("Cannot close CAT's writing end of the pipe of a hook's output");
		closeSuppressed(failure, writingEnds.toArray(Closeable[]::new));
		writingEnds.clear();
		if (failure.getSuppressed().length > 0)
			throw failure;
	}

	@Override
	public void close() throws IOException
	{
		try (Closeable _ = standardOutput;
			Closeable _ = standardError)
		{
			closeWritingEnds();
		}
	}

	/**
	 * A pipe that is open for reading.
	 *
	 * @param writePath  the path through which the hook's output is redirected into the pipe
	 * @param writingEnd CAT's writing end
	 * @param reader     the stream that reads the pipe
	 */
	private record OpenedPipe(Path writePath, Closeable writingEnd, InputStream reader)
	{
	}
}
