package com.holdmyspot.cat.common.runner.fakes.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.testng.SkipException;

/**
 * A process that leaves its parent's process tree and keeps one of its parent's pipes open, as a daemon that a command
 * starts does. It stays silent until {@link #foundPipeClosed(Path)} tells it to write once, so that a test learns
 * whether its reader still held the pipe at that time, however long the reader took.
 * <p>
 * It gives up after about 10 seconds, so that a test that never tells it to write leaves no process behind for long.
 */
public final class EscapedWriter
{
	private static final Duration ANSWER_WAIT = Duration.ofSeconds(5);
	/**
	 * The file that tells the writer to write.
	 */
	private static final String WRITE_NOW = "write-now";
	/**
	 * The file that the writer creates if its write fails.
	 */
	private static final String CLOSED = "closed";
	/**
	 * The file that the writer creates once it has written, whether or not the write failed.
	 */
	private static final String ANSWERED = "answered";

	/**
	 * Returns a POSIX shell fragment that starts a writer. The fragment returns once the writer has left the shell's
	 * process tree.
	 *
	 * @param descriptor the descriptor of the shell that the writer holds: {@code 1} for standard output, {@code 2} for
	 *                   standard error
	 * @param directory  an empty directory through which the test and the writer talk
	 * @return the fragment
	 * @throws SkipException on Windows, which has no POSIX shell
	 */
	public static String start(int descriptor, Path directory)
	{
		requireThat(directory, "directory").isNotNull();
		if (Platform.current().isWindows())
			throw new SkipException("Needs a POSIX shell");
		// The writer's pipe is its descriptor 3, so that its own messages do not reach the pipe
		return "( (trap '' PIPE; exec 3>&" + descriptor + " >/dev/null 2>&1; cd '" + directory + "' || exit; i=0; " +
			"while [ ! -e " + WRITE_NOW + " ] && [ $i -lt 1000 ]; do sleep 0.01; i=$((i+1)); done; " +
			"printf x >&3 || : > " + CLOSED + "; : > " + ANSWERED + ") & )";
	}

	/**
	 * Tells the writer to write and waits for its answer.
	 *
	 * @param directory the directory that was given to {@link #start(int, Path)}
	 * @return {@code true} if the writer found the pipe closed
	 * @throws IOException if the writer does not answer or the wait is interrupted
	 */
	public static boolean foundPipeClosed(Path directory) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		try (WatchService watcher = FileSystems.getDefault().newWatchService())
		{
			directory.register(watcher, StandardWatchEventKinds.ENTRY_CREATE);
			Files.createFile(directory.resolve(WRITE_NOW));
			long end = System.nanoTime() + ANSWER_WAIT.toNanos();
			while (!Files.exists(directory.resolve(ANSWERED)))
			{
				WatchKey key = watcher.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS);
				if (key == null)
					throw new IOException("The writer in " + directory + " did not answer");
				key.pollEvents();
				key.reset();
			}
			return Files.exists(directory.resolve(CLOSED));
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while waiting for the writer in " + directory, e);
		}
	}

	/**
	 * Prevents instantiation.
	 */
	private EscapedWriter()
	{
	}
}
