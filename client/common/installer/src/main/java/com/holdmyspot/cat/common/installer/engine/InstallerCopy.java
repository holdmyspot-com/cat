package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.ExclusiveFileLock;
import com.holdmyspot.cat.common.Waiting;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * A copy of the newer of two installers, with its Java runtime, in the installer state of a harness, which no harness
 * command deletes. The installer that placed it holds the lock of the copy's folder until it closes the copy, so that
 * no other installer deletes a copy that runs.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe.
 */
public final class InstallerCopy implements AutoCloseable
{
	private final Path folder;
	private final Optional<String> tag;
	private boolean closed;
	private final ExclusiveFileLock lock;
	private final Waiting waiting;

	/**
	 * Creates a copy.
	 *
	 * @param folder  the real path of the copy's folder, which holds the plugin and the lock
	 * @param tag     the release that the copy installs, or empty when it installs its own version
	 * @param lock    the lock of the folder
	 * @param waiting creates the pauses between the retries of a deletion
	 * @throws NullPointerException if any of the arguments are null
	 */
	InstallerCopy(Path folder, Optional<String> tag, ExclusiveFileLock lock, Waiting waiting)
	{
		requireThat(folder, "folder").isNotNull();
		requireThat(tag, "tag").isNotNull();
		requireThat(lock, "lock").isNotNull();
		requireThat(waiting, "waiting").isNotNull();
		this.folder = folder;
		this.tag = tag;
		this.lock = lock;
		this.waiting = waiting;
	}

	/**
	 * Returns the copy's plugin folder, whose {@code bin} holds the installer launcher.
	 *
	 * @return the folder
	 */
	public Path plugin()
	{
		return InstallerCopies.plugin(folder);
	}

	/**
	 * Returns the release that the copy installs.
	 *
	 * @return the release's tag, or empty when the copy installs its own version
	 */
	public Optional<String> tag()
	{
		return tag;
	}

	/**
	 * Deletes the copy, retrying while a process that just exited still holds one of its files, and releases its
	 * lock. A copy that cannot be deleted is left for the next update, which deletes it. Closing a closed copy has no
	 * effect.
	 *
	 * @throws IOException if the copy cannot be deleted
	 */
	@Override
	public void close() throws IOException
	{
		if (closed)
			return;
		closed = true;
		InstallerCopies.delete(folder, lock, waiting);
	}
}
