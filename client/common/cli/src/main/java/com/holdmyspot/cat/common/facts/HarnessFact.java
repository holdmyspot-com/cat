package com.holdmyspot.cat.common.facts;

import java.util.Optional;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * One fact that CAT holds about a harness, such as a command-line option that it accepts, with the releases of the
 * harness that the fact applies to.
 *
 * @param <T>     the type of what the fact states
 * @param harness the name of the harness, as its users know it
 * @param value   what the fact states
 * @param from    the first release that the fact is known to apply to
 * @param until   the first release that the fact is known not to apply to, or empty if CAT knows of none
 */
public record HarnessFact<T>(String harness, T value, VersionLimit from, Optional<VersionLimit> until)
{
	/**
	 * Creates a fact.
	 *
	 * @param harness the name of the harness, as its users know it
	 * @param value   what the fact states
	 * @param from    the first release that the fact is known to apply to
	 * @param until   the first release that the fact is known not to apply to, or empty if CAT knows of none
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} is blank, or {@code until} is not newer than {@code from}
	 */
	public HarnessFact
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(value, "value").isNotNull();
		requireThat(from, "from").isNotNull();
		requireThat(until, "until").isNotNull();
		if (until.isPresent() && until.get().release().compareTo(from.release()) <= 0)
		{
			throw new IllegalArgumentException("A fact stops applying at a newer release than the " + from.release() +
				" at which it starts, but until is " + until.get().release());
		}
	}

	/**
	 * Returns a fact that CAT knows no release to have stopped.
	 *
	 * @param <T>     the type of what the fact states
	 * @param harness the name of the harness, as its users know it
	 * @param value   what the fact states
	 * @param from    the first release that the fact is known to apply to
	 * @return the fact
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} is blank
	 */
	public static <T> HarnessFact<T> since(String harness, T value, VersionLimit from)
	{
		return new HarnessFact<>(harness, value, from, Optional.empty());
	}

	/**
	 * Returns a fact that stops applying at a release.
	 *
	 * @param <T>     the type of what the fact states
	 * @param harness the name of the harness, as its users know it
	 * @param value   what the fact states
	 * @param from    the first release that the fact is known to apply to
	 * @param until   the first release that the fact is known not to apply to
	 * @return the fact
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} is blank, or {@code until} is not newer than {@code from}
	 */
	public static <T> HarnessFact<T> between(String harness, T value, VersionLimit from, VersionLimit until)
	{
		return new HarnessFact<>(harness, value, from, Optional.of(until));
	}

	/**
	 * Indicates whether the fact applies to a release: {@code release} is {@code from} or newer, and older than
	 * {@code until} if the fact has one.
	 *
	 * @param release the release
	 * @return {@code true} if the fact applies to the release
	 * @throws NullPointerException if {@code release} is null
	 */
	public boolean holds(HarnessRelease release)
	{
		requireThat(release, "release").isNotNull();
		boolean isStopped = until.isPresent() && release.compareTo(until.get().release()) >= 0;
		return release.compareTo(from.release()) >= 0 && !isStopped;
	}
}
