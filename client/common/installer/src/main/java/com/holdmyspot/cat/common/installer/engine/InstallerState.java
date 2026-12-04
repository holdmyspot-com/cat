package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.installer.trust.HarnessIdentifier;
import java.nio.file.Path;

/**
 * Locates one harness's installer state. Constructing this value creates nothing; mutating operations create the
 * directory under the installer lock. The caller supplies the protected installer data directory explicitly.
 *
 * @param directory the absolute directory containing this harness's state
 */
public record InstallerState(Path directory)
{
	/**
	 * Locates state below an installer data directory.
	 *
	 * @param dataDirectory the protected installer data directory
	 * @param harness       a valid provider identifier
	 * @return the state location
	 * @throws NullPointerException if either argument is null
	 * @throws IllegalArgumentException if {@code harness} is not a valid identifier
	 */
	public static InstallerState of(Path dataDirectory, String harness)
	{
		requireThat(dataDirectory, "dataDirectory").isNotNull();
		requireThat(harness, "harness").isNotNull();
		if (!HarnessIdentifier.SYNTAX.matcher(harness).matches())
			throw new IllegalArgumentException("The harness identifier is not valid: " + harness);
		return new InstallerState(dataDirectory.toAbsolutePath().normalize().resolve("state").resolve(harness));
	}

	/**
	 * Creates a state location without filesystem writes.
	 *
	 * @param directory the absolute, normalized directory
	 * @throws NullPointerException if {@code directory} is null
	 * @throws IllegalArgumentException if {@code directory} is relative or not normalized
	 */
	public InstallerState
	{
		requireThat(directory, "directory").isAbsolute().isEqualTo(directory.normalize(), "directory.normalize()");
	}

	/**
	 * Returns the exclusive-operation lock file.
	 *
	 * @return the lock path
	 */
	public Path lock()
	{
		return directory.resolve("lock");
	}

	/**
	 * Returns the append-only operation log.
	 *
	 * @return the log path
	 */
	public Path log()
	{
		return directory.resolve("update.log");
	}

	/**
	 * Returns the file that records the permission entries that setup added to the harness's configuration.
	 *
	 * @return the file, beside the harness's state directory
	 */
	public Path permissions()
	{
		return directory.resolveSibling("permissions").resolve(directory.getFileName() + ".json");
	}

	/**
	 * Returns the file that records the environment that the harness home is installed for, beside the file that
	 * records the permission entries that depend on it.
	 *
	 * @return the file, beside the harness's state directory
	 */
	public Path environment()
	{
		return directory.resolveSibling("environments").resolve(directory.getFileName() + ".json");
	}

	/**
	 * Returns the record of prepared permission additions, created before preparation and removed only after final
	 * permission installation and retirement succeed. Its presence alone means completion is unverified; its entries
	 * preserve install notices across interrupted attempts.
	 *
	 * @return the marker path
	 */
	public Path pendingPermissions()
	{
		return directory.resolve("pending-permissions");
	}

	/**
	 * Returns the folder that holds the copies of the installer that run updates, one folder for each copy, outside
	 * every folder that a harness manages.
	 *
	 * @return the folder
	 */
	public Path installerCopies()
	{
		return directory.resolve("installers");
	}

	/**
	 * Returns the folder that holds, while an update runs, what the update saved to restore the earlier version if it
	 * fails. Like the installer copies, it lies outside every folder that a harness manages.
	 *
	 * @return the folder
	 */
	public Path rollback()
	{
		return directory.resolve("rollback");
	}

	/**
	 * Returns the scratch folder into which the installer downloads a release.
	 *
	 * @return the folder
	 */
	public Path download()
	{
		return directory.resolve("download");
	}

	/**
	 * Returns the scratch folder into which the installer extracts a downloaded release.
	 *
	 * @return the folder
	 */
	public Path extract()
	{
		return directory.resolve("extract");
	}

	/**
	 * Returns the scratch folder in which the installer trains a plugin version's startup cache.
	 *
	 * @return the folder
	 */
	public Path trainingScratch()
	{
		return directory.resolve("startup-cache");
	}

	/**
	 * Returns the marker that an installer of an earlier release leaves when it activated a version but could not train
	 * its startup cache, because the harness deleted the folder of the installer's runtime. Its presence alone asks the
	 * installer of the activated version to train the cache the next time it completes an install; that installer
	 * deletes the marker. No installer of this release leaves it, because the copy of the installer that runs an
	 * update keeps its runtime.
	 *
	 * @return the marker path
	 */
	public Path pendingTraining()
	{
		return directory.resolve("pending-training");
	}
}
