package com.holdmyspot.cat.common.installer.secrets;

import com.holdmyspot.cat.common.installer.engine.StartupCacheTrainer;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.installer.engine.StartupCacheTrainer.TreeDeleter;
import com.holdmyspot.cat.common.installer.engine.StartupCacheWarnings;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.OptionalInt;
import java.util.function.BooleanSupplier;

/**
 * Gives the installer tests a {@link StartupCacheTrainer} whose cache and scratch tree removal can report controlled
 * failures, and its wait for a launch that the tests supply.
 */
public interface StartupCacheTrainerAccess
{
	/**
	 * Creates a trainer that uses the supplied tree-removal operation.
	 *
	 * @param scratch    the directory below which training creates its scratch folders
	 * @param timeout    the longest time allowed for each Java launch
	 * @param elevated   tells whether this process runs with administrative rights
	 * @param deleteTree removes a cache or scratch tree
	 * @param waiting    creates pauses between required final cleanup attempts
	 * @param warnings   keeps the warning of each training
	 * @return the trainer
	 */
	StartupCacheTrainer create(Path scratch, Duration timeout, BooleanSupplier elevated, TreeDeleter deleteTree,
		Waiting waiting, StartupCacheWarnings warnings);

	/**
	 * Ends a training using the supplied tree-removal operation.
	 *
	 * @param written        {@code true} if training wrote the cache
	 * @param cacheDirectory the cache folder, which may be absent
	 * @param work           the training scratch folder, or {@code null} if no folder was created
	 * @param deleteTree     removes a cache or scratch tree
	 * @param waiting        creates pauses between required cleanup attempts
	 * @throws IOException if a required folder cannot be removed or a cleanup pause fails
	 */
	void cleanUp(boolean written, Path cacheDirectory, Path work, TreeDeleter deleteTree, Waiting waiting)
		throws IOException;

	/**
	 * Waits for a launch to end, stopping it, with every process that it started, when it takes too long.
	 *
	 * @param process the launch's process
	 * @param timeout the longest time that the launch may take
	 * @return the status that the program ended with, or empty if it did not end within {@code timeout}
	 * @throws IOException          if a process does not exit after it is stopped
	 * @throws InterruptedException if the thread is interrupted while waiting
	 */
	OptionalInt awaitLaunch(Process process, Duration timeout) throws IOException, InterruptedException;
}
