package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

/**
 * Checks that held-out content stays out of the reach of every session that shapes a candidate: every kind of
 * development session's launch denies reading every held-out directory, and every held-out file lies inside those
 * directories or is itself denied.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if its {@link LaunchDenials} is.
 */
public final class HeldOutSecrecy
{
	private final LaunchDenials launches;

	/**
	 * Creates the check.
	 *
	 * @param launches says what each kind of session's launch denies
	 * @throws NullPointerException if {@code launches} is null
	 */
	public HeldOutSecrecy(LaunchDenials launches)
	{
		requireThat(launches, "launches").isNotNull();
		this.launches = launches;
	}

	/**
	 * Finds the first held-out location that a development session could read.
	 *
	 * @param layout where the campaign keeps held-out content
	 * @return the first breach, in the order of the session kinds, the directories and then the files, or empty if the
	 *   content is out of reach
	 * @throws NullPointerException if {@code layout} is null
	 */
	public Optional<SecrecyBreach> check(HeldOutLayout layout)
	{
		requireThat(layout, "layout").isNotNull();
		for (DevelopmentSession kind : DevelopmentSession.values())
		{
			Set<Path> denied = launches.deniedReads(kind);
			for (Path directory : layout.directories().stream().sorted().toList())
			{
				if (!covered(denied, directory))
					return Optional.of(new SecrecyBreach(kind, directory));
			}
			for (Path file : layout.files().stream().sorted().toList())
			{
				if (!covered(denied, file) && !covered(layout.directories(), file))
					return Optional.of(new SecrecyBreach(kind, file));
			}
		}
		return Optional.empty();
	}

	/**
	 * Indicates whether a path is one of the locations or lies below one of them.
	 *
	 * @param locations the locations
	 * @param path      the path
	 * @return {@code true} if a location covers the path
	 */
	private static boolean covered(Set<Path> locations, Path path)
	{
		Path normalized = path.toAbsolutePath().normalize();
		for (Path location : locations)
		{
			if (normalized.startsWith(location.toAbsolutePath().normalize()))
				return true;
		}
		return false;
	}
}
