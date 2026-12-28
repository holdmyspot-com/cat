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
 * starts does. It stays silent until {@link #foundPipeClosed(Path)} tells it to write, so that a test learns whether
 * its reader still held the pipe at that time, however long the reader took.
 * <p>
 * After that write it writes again every 10 milliseconds until a write fails or about 2 seconds have passed, so that
 * {@link #foundPipeClosedLater(Path)} tells a test whether a reader that closes the pipe only after the first write did
 * so.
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
	 * The file that the writer creates if one of its writes after the first one fails.
	 */
	private static final String CLOSED_LATER = "closed-later";
	/**
	 * The file that the writer creates once it has stopped writing.
	 */
	private static final String FINISHED = "finished";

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
			"printf x >&3 || : > " + CLOSED + "; : > " + ANSWERED + "; i=0; " +
			"while [ $i -lt 200 ]; do printf x >&3 || { : > " + CLOSED_LATER + "; break; }; sleep 0.01; i=$((i+1)); done; " +
			": > " + FINISHED + ") & )";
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
		try (WatchService watcher = watch(directory))
		{
			Files.createFile(directory.resolve(WRITE_NOW));
			await(watcher, directory, ANSWERED);
			return Files.exists(directory.resolve(CLOSED));
		}
	}

	/**
	 * Waits until the writer stops the writes that follow the one that {@link #foundPipeClosed(Path)} asked for.
	 *
	 * @param directory the directory that was given to {@link #start(int, Path)}, after
	 *                  {@link #foundPipeClosed(Path)} returned for it
	 * @return {@code true} if one of those writes found the pipe closed
	 * @throws IOException if the writer does not stop or the wait is interrupted
	 */
	public static boolean foundPipeClosedLater(Path directory) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		try (WatchService watcher = watch(directory))
		{
			await(watcher, directory, FINISHED);
			return Files.exists(directory.resolve(CLOSED_LATER));
		}
	}

	/**
	 * Starts watching for files that are created in a directory.
	 *
	 * @param directory the directory
	 * @return the watcher, which the caller closes
	 * @throws IOException if the directory cannot be watched
	 */
	private static WatchService watch(Path directory) throws IOException
	{
		WatchService watcher = FileSystems.getDefault().newWatchService();
		try
		{
			directory.register(watcher, StandardWatchEventKinds.ENTRY_CREATE);
			return watcher;
		}
		catch (IOException e)
		{
			watcher.close();
			throw e;
		}
	}

	/**
	 * Waits until the writer has created a file.
	 *
	 * @param watcher   the watcher of the directory
	 * @param directory the directory
	 * @param name      the file's name
	 * @throws IOException if the file is not created in time or the wait is interrupted
	 */
	private static void await(WatchService watcher, Path directory, String name) throws IOException
	{
		long end = System.nanoTime() + ANSWER_WAIT.toNanos();
		try
		{
			while (!Files.exists(directory.resolve(name)))
			{
				WatchKey key = watcher.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS);
				if (key == null)
					throw new IOException("The writer in " + directory + " did not answer");
				key.pollEvents();
				key.reset();
			}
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
