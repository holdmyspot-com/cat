package com.holdmyspot.cat.common.optimizer.cli.test;

import static java.nio.charset.StandardCharsets.UTF_8;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import com.holdmyspot.cat.common.secrets.HookOutputPipesAccess;
import com.holdmyspot.cat.common.secrets.HookOutputPipesSecrets;
import com.holdmyspot.cat.common.secrets.HookPipeFactory;
import com.holdmyspot.cat.common.secrets.HookPipes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.testng.SkipException;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the pipes from which CAT reads a hook's standard output and standard error.
 */
public final class HookOutputPipesTest
{
	private static final HookOutputPipesAccess PIPES = HookOutputPipesSecrets.getHookOutputPipesAccess();

	/**
	 * Verifies that an output ends only once the last process that holds it has closed it: what a background process
	 * prints after its parent is part of the output.
	 *
	 * @throws IOException if the pipes or the processes fail
	 */
	@Test(timeOut = 10_000)
	public void endsOnlyWhenLastHolderCloses() throws IOException
	{
		requirePipes();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-pipes-"));
			ProcessBuilder builder = new ProcessBuilder("sh", "-c", "(sleep 0.1; echo background) & echo parent");
			try (HookPipes pipes = PIPES.open(builder, directory, PIPES.platformFactory());
				Process process = builder.start())
			{
				pipes.closeWritingEnds();

				String output = readToEnd(pipes.standardOutput(process));

				requireThat(output, "output").isEqualTo("parent\nbackground\n");
				requireThat(readToEnd(pipes.standardError(process)), "error").isEmpty();
			}
		}
	}

	/**
	 * Verifies that outputs that are larger than a pipe holds arrive whole.
	 *
	 * @throws IOException          if the pipes or the process fail
	 * @throws InterruptedException if the wait for the standard error is interrupted
	 * @throws ExecutionException   if the standard error cannot be read
	 */
	@Test(timeOut = 10_000)
	public void carriesMoreThanPipeHolds() throws IOException, InterruptedException, ExecutionException
	{
		requirePipes();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-pipes-"));
			ProcessBuilder builder = new ProcessBuilder("sh", "-c",
				"head -c 200000 /dev/zero; head -c 300000 /dev/zero >&2");
			try (HookPipes pipes = PIPES.open(builder, directory, PIPES.platformFactory());
				Process process = builder.start())
			{
				pipes.closeWritingEnds();
				FutureTask<String> error = new FutureTask<>(() -> readToEnd(pipes.standardError(process)));
				Thread.startVirtualThread(error);

				String output = readToEnd(pipes.standardOutput(process));

				requireThat(output.length(), "outputLength").isEqualTo(200_000);
				requireThat(error.get().length(), "errorLength").isEqualTo(300_000);
			}
		}
	}

	/**
	 * Verifies that a process that starts while CAT holds its writing ends does not hold the hook's output open.
	 *
	 * @throws IOException if the pipes or the processes fail
	 */
	@Test(timeOut = 10_000)
	public void otherChildDoesNotHoldPipe() throws IOException
	{
		requirePipes();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-pipes-"));
			ProcessBuilder builder = new ProcessBuilder("sh", "-c", "echo hook");
			try (HookPipes pipes = PIPES.open(builder, directory, PIPES.platformFactory());
				Process hook = builder.start();
				// Waits for input, so it is still running while the hook's output is read
				Process other = new ProcessBuilder("sh", "-c", "read -r line").start())
			{
				pipes.closeWritingEnds();

				requireThat(readToEnd(pipes.standardOutput(hook)), "output").isEqualTo("hook\n");
				requireThat(readToEnd(pipes.standardError(hook)), "error").isEmpty();
				requireThat(other.isAlive(), "otherIsRunning").isTrue();
				other.getOutputStream().close();
			}
		}
	}

	/**
	 * Verifies that what a hook writes to {@code /dev/stdout} and {@code /dev/stderr}, which opens its outputs again,
	 * arrives.
	 *
	 * @throws IOException if the pipes or the process fail
	 */
	@Test(timeOut = 10_000)
	public void hookCanReopenItsOutput() throws IOException
	{
		requirePipes();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-pipes-"));
			ProcessBuilder builder = new ProcessBuilder("sh", "-c",
				"echo output > /dev/stdout; echo error > /dev/stderr");
			try (HookPipes pipes = PIPES.open(builder, directory, PIPES.platformFactory());
				Process process = builder.start())
			{
				pipes.closeWritingEnds();

				requireThat(readToEnd(pipes.standardOutput(process)), "output").isEqualTo("output\n");
				requireThat(readToEnd(pipes.standardError(process)), "error").isEqualTo("error\n");
			}
		}
	}

	/**
	 * Verifies that the pipes outlast a start that fails because the program's file is busy and is retried.
	 *
	 * @throws IOException if the pipes or the process fail
	 */
	@Test(timeOut = 10_000)
	public void survivesRetriedStart() throws IOException
	{
		requirePipes();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-pipes-"));
			ProcessBuilder builder = new ProcessBuilder("sh", "-c", "echo output; echo error >&2");
			AtomicBoolean isBusy = new AtomicBoolean(true);
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() ->
			{
			}, Clock.systemUTC(), attempted ->
			{
				if (isBusy.getAndSet(false))
					throw new IOException("Cannot run program \"sh\": error=26, Text file busy");
				return attempted.start();
			});

			try (HookPipes pipes = PIPES.open(builder, directory, PIPES.platformFactory());
				Process process = executables.run(builder))
			{
				pipes.closeWritingEnds();

				requireThat(readToEnd(pipes.standardOutput(process)), "output").isEqualTo("output\n");
				requireThat(readToEnd(pipes.standardError(process)), "error").isEqualTo("error\n");
				requireThat(isBusy.get(), "isBusy").isFalse();
			}
		}
	}

	/**
	 * Verifies that nothing of the pipes remains after the program that was to write into them could not be started.
	 *
	 * @throws IOException if the pipes fail
	 */
	@Test(timeOut = 10_000)
	public void releasesPipesWhenStartFails() throws IOException
	{
		requirePipes();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-pipes-"));
			ProcessBuilder builder = new ProcessBuilder(directory.resolve("missing-program").toString());
			List<Path> pipeNames = new ArrayList<>();
			try (HookPipes _ = PIPES.open(builder, directory, PIPES.platformFactory()))
			{
				pipeNames.add(identify(builder.redirectOutput().file().toPath()));
				pipeNames.add(identify(builder.redirectError().file().toPath()));
				boolean isStarted;
				try (Process _ = builder.start())
				{
					isStarted = true;
				}
				catch (IOException _)
				{
					isStarted = false;
				}
				requireThat(isStarted, "isStarted").isFalse();
			}

			requireReleased(pipeNames);
		}
	}

	/**
	 * Returns each step of creating the pipes that can fail.
	 *
	 * @return the number of the pipe, whether opening its reader fails rather than creating it, and the start of the
	 *   expected message
	 */
	@DataProvider
	public Object[][] pipeFailures()
	{
		return new Object[][]
		{
			{1, false, "Cannot create the pipe for the hook's standard output: injected"},
			{2, false, "Cannot create the pipe for the hook's standard error: injected"},
			{1, true, "Cannot open the pipe of the hook's standard output for reading: "},
			{2, true, "Cannot open the pipe of the hook's standard error for reading: "}
		};
	}

	/**
	 * Verifies that a failure to create or open a pipe is reported with the operation and its cause, and that nothing of
	 * the pipes remains.
	 *
	 * @param failingPipe the number of the pipe whose step fails
	 * @param failsToOpen indicates whether opening the reader fails, rather than creating the pipe
	 * @param message     the start of the expected message
	 * @throws IOException if a fixture cannot be written
	 */
	@Test(dataProvider = "pipeFailures", timeOut = 10_000)
	public void failsWhenPipeCannotBeMade(int failingPipe, boolean failsToOpen, String message) throws IOException
	{
		requirePipes();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("cat-hook-pipes-"));
			HookPipeFactory real = PIPES.platformFactory();
			AtomicInteger created = new AtomicInteger();
			List<Path> pipeNames = new ArrayList<>();
			HookPipeFactory failing = folder ->
			{
				int number = created.incrementAndGet();
				if (number == failingPipe && !failsToOpen)
					throw new IOException("injected");
				HookPipeFactory.Pipe pipe = real.create(folder);
				pipeNames.add(identify(pipe.writePath()));
				if (number != failingPipe)
					return pipe;
				// Opening the reader of a file that does not exist fails
				return new HookPipeFactory.Pipe(folder.resolve("missing"), pipe.writePath(), pipe.writingEnd(),
					pipe.setup());
			};
			ProcessBuilder builder = new ProcessBuilder("sh", "-c", "exit 0");

			String thrown;
			try (HookPipes _ = PIPES.open(builder, directory, failing))
			{
				thrown = "nothing";
			}
			catch (IOException e)
			{
				thrown = e.getMessage();
			}

			requireThat(thrown, "thrown").startsWith(message);
			requireReleased(pipeNames);
		}
	}

	/**
	 * Skips the running test on a platform on which CAT creates no pipes.
	 *
	 * @throws SkipException on Windows
	 */
	private static void requirePipes()
	{
		if (Platform.current().isWindows())
			throw new SkipException("CAT reads the JDK's pipes on Windows");
	}

	/**
	 * Reads a stream until its end.
	 *
	 * @param stream the stream
	 * @return the text that it carried
	 * @throws IOException if the stream cannot be read
	 */
	private static String readToEnd(InputStream stream) throws IOException
	{
		// The stream's own methods that read everything ask for a position, which a pipe does not have
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		byte[] buffer = new byte[8192];
		for (int count = stream.read(buffer); count != -1; count = stream.read(buffer))
			bytes.write(buffer, 0, count);
		return bytes.toString(UTF_8);
	}

	/**
	 * Returns what tells a pipe apart from every other one: on Linux, where a pipe has no file name, what this process's
	 * descriptor for it points at, and elsewhere its path.
	 *
	 * @param writePath the path through which a process writes into the pipe
	 * @return the pipe's name
	 * @throws IOException if the descriptor cannot be read
	 */
	private static Path identify(Path writePath) throws IOException
	{
		if (Platform.current().isLinux())
			return Files.readSymbolicLink(writePath);
		return writePath;
	}

	/**
	 * Requires that this process holds no descriptor of a pipe on Linux, and that no pipe's name remains elsewhere.
	 *
	 * @param pipeNames what {@link #identify(Path)} returned for each pipe
	 * @throws IOException if this process's descriptors cannot be listed
	 */
	private static void requireReleased(List<Path> pipeNames) throws IOException
	{
		if (!Platform.current().isLinux())
		{
			for (Path name : pipeNames)
				requireThat(Files.exists(name), "nameRemains").isFalse();
			return;
		}
		List<Path> held = new ArrayList<>();
		try (DirectoryStream<Path> descriptors = Files.newDirectoryStream(Path.of("/proc/self/fd")))
		{
			for (Path descriptor : descriptors)
			{
				try
				{
					Path target = Files.readSymbolicLink(descriptor);
					if (pipeNames.contains(target))
						held.add(target);
				}
				catch (NoSuchFileException _)
				{
					// Another test closed the descriptor after it was listed
				}
			}
		}
		requireThat(held, "held").isEmpty();
	}
}
