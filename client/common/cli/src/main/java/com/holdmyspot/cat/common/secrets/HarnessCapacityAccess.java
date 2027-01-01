package com.holdmyspot.cat.common.secrets;

import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.LockFileOpener;
import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.runner.HarnessCapacity;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Creates {@link HarnessCapacity} pools for the module's tests, which control how such a pool opens its lock files,
 * what its temporary hold files are called, or what replaces its hold file.
 */
public interface HarnessCapacityAccess
{
	/**
	 * Creates a capacity pool whose slots are files in a directory, opening its lock files through a given
	 * opener.
	 *
	 * @param fileLocks the process-owned lock coordinator
	 * @param lockDirectory the directory that holds the slot files. It is created on first use.
	 * @param maximum the number of permits that may be held at once, from 1 to
	 *   {@link HarnessCapacity#MAXIMUM_CONCURRENCY}
	 * @param pause the wait that {@link HarnessCapacity#acquire()} performs between attempts
	 * @param clock the clock that decides whether a hold lasts
	 * @param opener opens the slot and hold lock files, creating them if needed
	 * @return the pool
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code maximum} is out of range
	 */
	HarnessCapacity of(FileLocks fileLocks, Path lockDirectory, int maximum, Pause pause, Clock clock,
		LockFileOpener opener);

	/**
	 * Creates a capacity pool whose slots are files in a directory, naming and replacing its hold files as given.
	 * <p>
	 * The pool writes each new hold to a file that it creates in {@code lockDirectory}, named
	 * {@code hold-<uuid>.tmp} with the UUID that {@code holdNames} supplies, and passes that file and
	 * {@code hold.json} to {@code holdReplacement}. If an entry already has that name, the write fails with an
	 * {@code IOException}, and nothing is written through the entry.
	 *
	 * @param fileLocks       the process-owned lock coordinator
	 * @param lockDirectory   the directory that holds the slot files. It is created on first use.
	 * @param maximum         the number of permits that may be held at once, from 1 to
	 *   {@link HarnessCapacity#MAXIMUM_CONCURRENCY}
	 * @param pause           the wait that {@link HarnessCapacity#acquire()} performs between attempts
	 * @param clock           the clock that decides whether a hold lasts
	 * @param holdNames       supplies the UUID in the name of each temporary hold file
	 * @param holdReplacement moves each temporary hold file over the hold file
	 * @return the pool
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code maximum} is out of range
	 */
	HarnessCapacity of(FileLocks fileLocks, Path lockDirectory, int maximum, Pause pause, Clock clock,
		Supplier<UUID> holdNames, HoldReplacement holdReplacement);

	/**
	 * Creates a capacity pool whose slots are files in a directory, replacing its hold file as given.
	 * <p>
	 * The pool names its temporary hold files as a pool that production code creates does. It writes each new hold to
	 * such a file in {@code lockDirectory}, and passes that file and {@code hold.json} to {@code holdReplacement}.
	 *
	 * @param fileLocks       the process-owned lock coordinator
	 * @param lockDirectory   the directory that holds the slot files. It is created on first use.
	 * @param maximum         the number of permits that may be held at once, from 1 to
	 *   {@link HarnessCapacity#MAXIMUM_CONCURRENCY}
	 * @param pause           the wait that {@link HarnessCapacity#acquire()} performs between attempts
	 * @param clock           the clock that decides whether a hold lasts
	 * @param holdReplacement moves each temporary hold file over the hold file
	 * @return the pool
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code maximum} is out of range
	 */
	HarnessCapacity of(FileLocks fileLocks, Path lockDirectory, int maximum, Pause pause, Clock clock,
		HoldReplacement holdReplacement);

	/**
	 * Moves a temporary hold file over the hold file.
	 */
	@FunctionalInterface
	interface HoldReplacement
	{
		/**
		 * Replaces the hold file with a temporary file that holds the new hold.
		 *
		 * @param temporary the written file, which takes the hold file's place
		 * @param target    the hold file
		 * @throws NullPointerException if any argument is null
		 * @throws IOException          if the hold file cannot be replaced
		 */
		void replace(Path temporary, Path target) throws IOException;
	}
}
