package com.holdmyspot.cat.common.installation;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;

/**
 * Locates the lock files through which every CAT process of a user shares each harness's session capacity. They live
 * in the user's {@code .cat} directory, outside every harness installation, so that sessions started from either
 * harness's plugin count against the same limit.
 * <p>
 * The directory is the one place, outside the project, that the installers let every sandboxed command write in both
 * harnesses, because the sandbox of each keeps the harness's plugin folders read-only. The stored tier mapping, which
 * the commands write while they measure, therefore lives below it as well.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class CapacityLocks
{
	/**
	 * Prevents instantiation.
	 */
	private CapacityLocks()
	{
	}

	/**
	 * Returns the directory that holds every capacity lock. Sessions that start further sessions must be able to write
	 * it.
	 *
	 * @param userHome the user's home directory
	 * @return {@code .cat/locks} below {@code userHome}
	 * @throws NullPointerException if {@code userHome} is null
	 */
	public static Path root(Path userHome)
	{
		requireThat(userHome, "userHome").isNotNull();
		return userHome.resolve(".cat/locks");
	}

	/**
	 * Returns the directory that holds one harness's capacity slot files.
	 *
	 * @param userHome the user's home directory
	 * @param harness  the harness identifier
	 * @return {@code harness-capacity/<harness>} below {@link #root(Path)}
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} is blank
	 */
	public static Path harnessCapacity(Path userHome, String harness)
	{
		requireThat(harness, "harness").isNotBlank();
		return root(userHome).resolve("harness-capacity").resolve(harness);
	}

	/**
	 * Returns the directory that holds the stored tier mapping. It is below {@link #root(Path)} because the commands
	 * that measure a tier must write it, and the sandbox keeps the plugin data folder, where a harness keeps its other
	 * data, read-only for them.
	 *
	 * @param userHome the user's home directory
	 * @return {@code tier-mapping} below {@link #root(Path)}
	 * @throws NullPointerException if {@code userHome} is null
	 */
	public static Path tierMapping(Path userHome)
	{
		return root(userHome).resolve("tier-mapping");
	}
}
