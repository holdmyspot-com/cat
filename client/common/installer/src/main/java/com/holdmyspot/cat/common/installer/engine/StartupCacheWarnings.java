package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Keeps the warning of each startup cache training of one installer operation, so that the operation can list it when a
 * later step fails.
 * <p>
 * A warning names its training's log only while the file that the training wrote is still there. A rollback or a
 * cleanup that runs after the training can remove that file, or put the log of an earlier training in its place.
 */
public final class StartupCacheWarnings
{
	/**
	 * The warning of each training that had something to warn about, in the order in which the trainings ran.
	 */
	private final List<TrainingWarning> trainingWarnings = new ArrayList<>();

	/**
	 * Creates the warnings of an operation that has trained nothing.
	 */
	public StartupCacheWarnings()
	{
	}

	/**
	 * Returns a failed operation's warnings with the warning of each training in them exactly once, naming the
	 * training's log only if the log that the training wrote still exists when this method runs.
	 *
	 * @param warnings the warnings that the failure lists, which may already hold a training's warning
	 * @return the warnings; a list equal to {@code warnings} when no training had anything to warn about
	 * @throws NullPointerException if {@code warnings} or any of its elements are null
	 */
	public List<String> addedTo(List<String> warnings)
	{
		requireThat(warnings, "warnings").isNotNull();
		List<String> all = new ArrayList<>(warnings);
		for (TrainingWarning training : trainingWarnings)
		{
			all.removeIf(warning -> warning.equals(training.namingLog()) || warning.equals(training.withoutLog()));
			all.add(training.text());
		}
		return List.copyOf(all);
	}

	/**
	 * Keeps the warning of one training, if it has one.
	 *
	 * @param report what the training found
	 * @param log    the training's log, which may be absent
	 */
	void add(StartupCacheReport report, Path log)
	{
		Optional<String> namingLog = report.warning(log);
		if (namingLog.isEmpty())
			return;
		trainingWarnings.add(new TrainingWarning(log, LogState.of(log), namingLog.get(),
			report.warningWithoutLog().orElseThrow()));
	}

	/**
	 * What identifies the content of a log file without reading it.
	 *
	 * @param size     the file's size in bytes
	 * @param modified when the file was last written
	 */
	private record LogState(long size, FileTime modified)
	{
		/**
		 * Returns the state of a log.
		 *
		 * @param log the log
		 * @return the state, or empty when the log's attributes cannot be read, such as when it does not exist
		 */
		private static Optional<LogState> of(Path log)
		{
			try
			{
				BasicFileAttributes attributes = Files.readAttributes(log, BasicFileAttributes.class, NOFOLLOW_LINKS);
				return Optional.of(new LogState(attributes.size(), attributes.lastModifiedTime()));
			}
			catch (IOException _)
			{
				// A log that cannot be confirmed to be there is not named
				return Optional.empty();
			}
		}
	}

	/**
	 * The warning of one training.
	 *
	 * @param log        the training's log
	 * @param written    the log as the training left it, or empty when the training left none
	 * @param namingLog  the warning that names the log
	 * @param withoutLog the warning that names no log
	 */
	private record TrainingWarning(Path log, Optional<LogState> written, String namingLog, String withoutLog)
	{
		/**
		 * Returns the warning to list now.
		 *
		 * @return the warning that names the log if the log is still as the training left it, otherwise the warning
		 *         that names no log
		 */
		private String text()
		{
			boolean logKept = written.isPresent() && written.equals(LogState.of(log));
			if (logKept)
				return namingLog;
			return withoutLog;
		}
	}
}
