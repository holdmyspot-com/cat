package com.holdmyspot.cat.common.delegation;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Finds the file store of a directory once per process. Looking up a file store reads the kernel's mount table, which
 * takes milliseconds on a host with many mounts, and delegation asks for the store of every entry that it inventories.
 * A store's attribute views stay the same while the process runs, so the answer for a directory is reused.
 */
final class DirectoryStores
{
	/**
	 * The most directories whose store is remembered; the memory is dropped when a process inventories more.
	 */
	private static final int MAXIMUM_DIRECTORIES = 4096;
	/**
	 * The store of each directory that has been asked for.
	 */
	private static final Map<Path, FileStore> STORES = new ConcurrentHashMap<>();

	/**
	 * Prevents construction.
	 */
	private DirectoryStores()
	{
	}

	/**
	 * Returns the file store that holds a directory.
	 *
	 * @param directory the directory
	 * @return the store
	 * @throws NullPointerException if {@code directory} is null
	 * @throws IOException          if the store cannot be determined
	 */
	static FileStore of(Path directory) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		FileStore known = STORES.get(directory);
		if (known != null)
			return known;
		FileStore store = Files.getFileStore(directory);
		if (STORES.size() >= MAXIMUM_DIRECTORIES)
			STORES.clear();
		STORES.put(directory, store);
		return store;
	}
}
