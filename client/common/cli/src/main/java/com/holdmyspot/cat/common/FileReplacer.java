package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Atomically replaces a file with another file in the same directory.
 * <p>
 * Windows refuses to replace a file while any process has it open, so a reader that polls the file, such as a session
 * that watches a run's manifest, can make a replacement fail. There, the replacer tries again until
 * {@link #RETRY_LIMIT} passes; a reader holds the file only while it reads it. Elsewhere, a refusal fails at once.
 * <p>
 * The replacer also forces the content that a caller writes around a replacement to the storage device, so that a crash
 * after the replacement keeps it. A replacer from {@link #withoutForcing} skips that, for a caller whose data need not
 * survive a crash, such as a test that writes to a temporary directory.
 * <p>
 * This class is thread-safe.
 */
public final class FileReplacer
{
	/**
	 * How long a replacement keeps trying while Windows refuses it.
	 */
	private static final Duration RETRY_LIMIT = Duration.ofSeconds(5);
	/**
	 * How long {@link #retrying(Waiting)}'s replacer waits between attempts.
	 */
	private static final Duration RETRY_INTERVAL = Duration.ofMillis(10);
	private final Platform platform;
	private final Pause pause;
	private final Clock clock;
	private final boolean forces;

	/**
	 * Returns a replacer for the current platform that waits 10 milliseconds between attempts and measures its limit
	 * with the system clock.
	 *
	 * @param waiting how the replacer waits between attempts
	 * @return the replacer
	 * @throws NullPointerException if {@code waiting} is null
	 */
	public static FileReplacer retrying(Waiting waiting)
	{
		requireThat(waiting, "waiting").isNotNull();
		return new FileReplacer(Platform.current(), waiting.every(RETRY_INTERVAL), Clock.systemUTC());
	}

	/**
	 * Returns a replacer whose {@link #force(FileChannel)} and {@link #forceDirectory(Path)} do nothing, so that a
	 * write completes without waiting for the storage device. Use it only where a crash cannot lose data that matters,
	 * such as a test's temporary directory.
	 *
	 * @param platform the platform whose file system the replacer writes; only Windows refuses a replacement that a
	 *                 later attempt can complete
	 * @param pause    waits between attempts
	 * @param clock    measures how long a replacement has been trying
	 * @return the replacer
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static FileReplacer withoutForcing(Platform platform, Pause pause, Clock clock)
	{
		return new FileReplacer(platform, pause, clock, false);
	}

	/**
	 * Creates a replacer.
	 *
	 * @param platform the platform whose file system the replacer writes; only Windows refuses a replacement that a
	 *                 later attempt can complete
	 * @param pause    waits between attempts
	 * @param clock    measures how long a replacement has been trying
	 * @throws NullPointerException if any of the arguments are null
	 */
	public FileReplacer(Platform platform, Pause pause, Clock clock)
	{
		this(platform, pause, clock, true);
	}

	/**
	 * Creates a replacer.
	 *
	 * @param platform the platform whose file system the replacer writes
	 * @param pause    waits between attempts
	 * @param clock    measures how long a replacement has been trying
	 * @param forces   {@code true} if {@link #force(FileChannel)} and {@link #forceDirectory(Path)} force to the
	 *                 storage device
	 * @throws NullPointerException if any of the arguments are null
	 */
	private FileReplacer(Platform platform, Pause pause, Clock clock, boolean forces)
	{
		requireThat(platform, "platform").isNotNull();
		requireThat(pause, "pause").isNotNull();
		requireThat(clock, "clock").isNotNull();
		this.platform = platform;
		this.pause = pause;
		this.clock = clock;
		this.forces = forces;
	}

	/**
	 * Forces a file's content and attributes to the storage device, so that a crash after this call keeps them. Does
	 * nothing for a replacer from {@link #withoutForcing}.
	 *
	 * @param channel the open file
	 * @throws NullPointerException if {@code channel} is null
	 * @throws IOException          if the file cannot be forced
	 */
	public void force(FileChannel channel) throws IOException
	{
		requireThat(channel, "channel").isNotNull();
		if (forces)
			channel.force(true);
	}

	/**
	 * Forces a directory's entries to the storage device, so that a crash after this call keeps a file that was
	 * created, renamed or removed in it (see {@link PortableFiles#forceDirectory(Path)}). Does nothing for a replacer
	 * from {@link #withoutForcing}.
	 *
	 * @param directory the directory
	 * @throws NullPointerException if {@code directory} is null
	 * @throws IOException          if the directory cannot be forced
	 */
	public void forceDirectory(Path directory) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		if (forces)
			PortableFiles.forceDirectory(directory);
	}

	/**
	 * Returns whether a replacement that the file system refused is tried again.
	 *
	 * @param platform the platform whose file system the replacer writes
	 * @param now      the time of the refusal
	 * @param deadline the time at which the replacer gives up, which is {@link #RETRY_LIMIT} after it started
	 * @return {@code true} on Windows, until the deadline; elsewhere a refusal is final
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static boolean retries(Platform platform, Instant now, Instant deadline)
	{
		requireThat(platform, "platform").isNotNull();
		requireThat(now, "now").isNotNull();
		requireThat(deadline, "deadline").isNotNull();
		return platform.isWindows() && now.isBefore(deadline);
	}

	/**
	 * Atomically replaces a file with another file in the same directory.
	 *
	 * @param source the file that takes the target's place
	 * @param target the file to replace
	 * @throws NullPointerException                          if any of the arguments are null
	 * @throws java.nio.file.AtomicMoveNotSupportedException if the file system cannot replace the file atomically
	 * @throws AccessDeniedException                         if the file system refuses the replacement, on Windows
	 *                                                       for longer than the retry limit
	 * @throws IOException                                   if the file cannot be replaced, or the pause between
	 *                                                       attempts fails
	 */
	public void replace(Path source, Path target) throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(target, "target").isNotNull();
		Instant deadline = clock.instant().plus(RETRY_LIMIT);
		while (true)
		{
			try
			{
				Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
				return;
			}
			catch (AccessDeniedException e)
			{
				if (!retries(platform, clock.instant(), deadline))
					throw e;
				try
				{
					pause.pause();
				}
				catch (IOException failure)
				{
					failure.addSuppressed(e);
					throw failure;
				}
			}
		}
	}
}
