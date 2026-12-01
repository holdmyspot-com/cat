package com.holdmyspot.cat.common.installer.engine;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.ExclusiveFileLock;
import com.holdmyspot.cat.common.FileLocks;
import com.holdmyspot.cat.common.Waiting;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Places, deletes and sweeps the copies of the installer that run updates, in the {@code installers} folder of a
 * harness's installer state. Each copy has its own folder, which holds the copied plugin and a {@code lock} file; the
 * installer that placed a copy holds the lock until it deletes the copy, and the operating system releases the lock of
 * a process however the process ends, so a copy whose lock another installer can take is one that nobody runs.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe; its callers that place or sweep copies hold the harness lock.
 */
final class InstallerCopies
{
	/**
	 * The reservations of the locks of the copies in this JVM, so that a sweep in this JVM never opens and closes a
	 * held lock file and inadvertently releases the operating system's lock.
	 */
	private static final FileLocks LOCKS = new FileLocks();
	/**
	 * The name of a copy's plugin folder.
	 */
	private static final String PLUGIN = "plugin";
	/**
	 * The name of a copy's lock file.
	 */
	private static final String LOCK = "lock";

	/**
	 * Prevents instantiation.
	 */
	private InstallerCopies()
	{
	}

	/**
	 * Returns the plugin folder of a copy.
	 *
	 * @param folder the copy's folder
	 * @return the plugin folder
	 */
	static Path plugin(Path folder)
	{
		return folder.resolve(PLUGIN);
	}

	/**
	 * Deletes every copy that no installer holds, then places a new copy and holds its lock.
	 *
	 * @param state   the harness's installer state
	 * @param tag     the release that the copy installs, or empty when it installs its own version
	 * @param filler  writes the copy's plugin folder, which does not exist yet
	 * @param waiting creates the pauses between the retries of a deletion
	 * @return the copy
	 * @throws IOException if the copy cannot be placed; nothing of it is left then, unless its deletion failed too
	 */
	static InstallerCopy place(InstallerState state, Optional<String> tag, Filler filler, Waiting waiting)
		throws IOException
	{
		sweep(state, waiting);
		Path installers = state.installerCopies();
		StateFiles.createDirectories(installers);
		Path folder = StateFiles.createTemporaryDirectory(installers.toRealPath(), "copy-");
		ExclusiveFileLock lock = LOCKS.tryLock(folder.resolve(LOCK), OperationLock::open).
			orElseThrow(() -> new IOException("Another installer holds the lock of " + folder));
		try
		{
			filler.fill(plugin(folder));
		}
		catch (IOException | RuntimeException e)
		{
			try
			{
				delete(folder, lock, waiting);
			}
			catch (IOException suppressed)
			{
				e.addSuppressed(suppressed);
			}
			throw e;
		}
		return new InstallerCopy(folder, tag, lock, waiting);
	}

	/**
	 * Deletes every copy whose lock no installer holds, which only an installer that stopped before it deleted its own
	 * copy leaves. A copy that cannot be deleted now, such as one whose file Windows still holds open, is left for a
	 * later sweep.
	 *
	 * @param state   the harness's installer state
	 * @param waiting creates the pauses between the retries of a deletion
	 * @throws IOException if the folder of the copies cannot be read
	 */
	static void sweep(InstallerState state, Waiting waiting) throws IOException
	{
		if (!Files.isDirectory(state.installerCopies(), NOFOLLOW_LINKS))
			return;
		Path installers = state.installerCopies().toRealPath();
		List<Path> children;
		try (Stream<Path> listed = Files.list(installers))
		{
			children = listed.toList();
		}
		for (Path child : children)
		{
			try
			{
				if (!Files.isDirectory(child, NOFOLLOW_LINKS))
				{
					LinkSafeDeletion.delete(child, installers, waiting);
					continue;
				}
				Optional<ExclusiveFileLock> lock = LOCKS.tryLock(child.resolve(LOCK), OperationLock::open);
				if (lock.isPresent())
					delete(child, lock.get(), waiting);
			}
			catch (IOException _)
			{
				// A later sweep deletes what is left
			}
		}
	}

	/**
	 * Deletes a copy whose lock the caller holds: its plugin while the lock is held, then the lock and the folder.
	 *
	 * @param folder  the copy's folder
	 * @param lock    the copy's lock, which this method releases
	 * @param waiting creates the pauses between the retries of a deletion
	 * @throws IOException if the copy cannot be deleted
	 */
	static void delete(Path folder, ExclusiveFileLock lock, Waiting waiting) throws IOException
	{
		Path installers = folder.getParent();
		IOException failure = null;
		try
		{
			LinkSafeDeletion.delete(plugin(folder), installers, waiting);
		}
		catch (IOException e)
		{
			failure = e;
		}
		try
		{
			lock.close();
		}
		catch (IOException e)
		{
			if (failure == null)
				failure = e;
			else
				failure.addSuppressed(e);
		}
		if (failure == null)
		{
			try
			{
				LinkSafeDeletion.delete(folder, installers, waiting);
			}
			catch (IOException e)
			{
				failure = e;
			}
		}
		if (failure != null)
			throw failure;
	}

	/**
	 * Writes the plugin folder of a copy.
	 */
	@FunctionalInterface
	interface Filler
	{
		/**
		 * Writes the plugin folder.
		 *
		 * @param plugin the plugin folder, which does not exist yet
		 * @throws IOException if the folder cannot be written
		 */
		void fill(Path plugin) throws IOException;
	}
}
