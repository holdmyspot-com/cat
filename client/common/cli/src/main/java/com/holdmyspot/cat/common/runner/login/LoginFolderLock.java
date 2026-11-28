package com.holdmyspot.cat.common.runner.login;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.SecretFile;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The exclusive lock that a login service holds on a file in its folder for as long as it runs. The operating system
 * releases the lock when the process ends however it ends, so a lock that can be acquired shows that the service that
 * held it has ended.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class LoginFolderLock implements AutoCloseable
{
	/**
	 * The name of the lock file in the service's folder.
	 */
	static final String NAME = "lock";
	/**
	 * The real paths of the folders whose locks this process holds. A process that closes a file releases every lock
	 * that it holds on that file on some platforms, so the sweep must not open the lock file of a folder that this
	 * process holds.
	 */
	private static final Set<Path> HELD = ConcurrentHashMap.newKeySet();

	private final Path folder;
	private final FileChannel channel;
	private final FileLock lock;

	/**
	 * Creates a lock.
	 *
	 * @param folder  the real path of the folder that holds the lock file
	 * @param channel the channel of the lock file
	 * @param lock    the lock
	 */
	private LoginFolderLock(Path folder, FileChannel channel, FileLock lock)
	{
		this.folder = folder;
		this.channel = channel;
		this.lock = lock;
	}

	/**
	 * Creates the lock file in a folder, which is owner-only, and locks it.
	 *
	 * @param folder the service's new folder
	 * @return the lock, which the caller holds until it closes it
	 * @throws NullPointerException if {@code folder} is null
	 * @throws IOException          if the file cannot be created or locked
	 */
	static LoginFolderLock acquire(Path folder) throws IOException
	{
		requireThat(folder, "folder").isNotNull();
		Path file = folder.resolve(NAME);
		FileChannel channel = FileChannel.open(file, EnumSet.of(StandardOpenOption.CREATE_NEW,
			StandardOpenOption.WRITE), SecretFile.ownerOnlyFile(folder));
		try
		{
			FileLock lock = channel.tryLock();
			if (lock == null)
				throw new IOException("Another process holds the lock of " + file);
			Path real = folder.toRealPath();
			HELD.add(real);
			return new LoginFolderLock(real, channel, lock);
		}
		catch (IOException | RuntimeException e)
		{
			try
			{
				channel.close();
				Files.deleteIfExists(file);
			}
			catch (IOException suppressed)
			{
				e.addSuppressed(suppressed);
			}
			throw e;
		}
	}

	/**
	 * Indicates whether this process holds the lock of a service's folder.
	 *
	 * @param folder the real path of the folder
	 * @return {@code true} if this process holds it
	 * @throws NullPointerException if {@code folder} is null
	 */
	static boolean isHeldByThisProcess(Path folder)
	{
		requireThat(folder, "folder").isNotNull();
		return HELD.contains(folder);
	}

	@Override
	public void close() throws IOException
	{
		HELD.remove(folder);
		lock.release();
		channel.close();
	}

	@Override
	public String toString()
	{
		return "LoginFolderLock{folder=" + folder + "}";
	}
}
