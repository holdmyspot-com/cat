package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Deletes the files that {@link WriteProbeCommand} created and could not delete.
 * <p>
 * The code that starts the command, outside the sandbox, calls this with the results that the command printed. A
 * delete can fail for a moment, for example while another program holds the file open, so each failed delete is
 * retried.
 */
public final class WriteProbeCleanup
{
	/**
	 * How many times a delete is attempted.
	 */
	public static final int ATTEMPTS = 5;
	private static final Duration INTERVAL = Duration.ofMillis(100);
	private static final Pattern NAME = Pattern.compile(Pattern.quote(WriteProbeCommand.NAME_PREFIX) +
		"[0-9a-f]{32}");

	/**
	 * Deletes each file that a result reports as created and not deleted, retrying each delete that fails. Only a name
	 * of the form that the command creates is deleted, and only in the folder that its result names.
	 *
	 * @param results the results that the command printed
	 * @param waiting how to wait between attempts
	 * @return the files that remain after the last attempt, in the order of the results
	 * @throws NullPointerException if any argument is null
	 */
	public static List<Path> deleteLeftovers(List<WriteProbeResult> results, Waiting waiting)
	{
		requireThat(results, "results").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		Pause pause = waiting.every(INTERVAL);
		List<Path> remaining = new ArrayList<>();
		for (WriteProbeResult result : results)
		{
			if (!(result instanceof WriteProbeResult.Created created) || created.deleted() ||
				!NAME.matcher(created.name()).matches())
			{
				continue;
			}
			Path file = Path.of(created.folder()).resolve(created.name());
			if (!delete(file, pause))
				remaining.add(file);
		}
		return remaining;
	}

	/**
	 * Deletes a file, attempting it up to {@link #ATTEMPTS} times.
	 *
	 * @param file  the file
	 * @param pause waits between attempts
	 * @return {@code true} if the file is gone
	 */
	private static boolean delete(Path file, Pause pause)
	{
		for (int attempt = 1; attempt <= ATTEMPTS; ++attempt)
		{
			try
			{
				Files.deleteIfExists(file);
				return true;
			}
			catch (IOException _)
			{
				if (attempt == ATTEMPTS)
					return false;
			}
			try
			{
				pause.pause();
			}
			catch (IOException _)
			{
				return false;
			}
		}
		return false;
	}

	/**
	 * Prevents instantiation.
	 */
	private WriteProbeCleanup()
	{
	}
}
