package com.holdmyspot.cat.common.facts;

import java.util.List;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The releases of one harness whose facts CAT scanned as a whole, so that a difference that CAT detects in one of them
 * means that its facts are wrong.
 *
 * @param harness  the name of the harness, as its users know it
 * @param releases the scanned releases, oldest first
 */
public record ScannedReleases(String harness, List<HarnessRelease> releases)
{
	/**
	 * Creates the scanned releases of a harness.
	 *
	 * @param harness  the name of the harness, as its users know it
	 * @param releases the scanned releases, oldest first
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} is blank, or {@code releases} is empty or not oldest first
	 */
	public ScannedReleases
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(releases, "releases").isNotEmpty();
		releases = List.copyOf(releases);
		requireThat(releases, "releases").isEqualTo(releases.stream().distinct().sorted().toList(),
			"sortedReleases");
	}

	/**
	 * Returns the oldest scanned release.
	 *
	 * @return the release
	 */
	public HarnessRelease oldest()
	{
		return releases.getFirst();
	}

	/**
	 * Returns the newest scanned release.
	 *
	 * @return the release
	 */
	public HarnessRelease newest()
	{
		return releases.getLast();
	}
}
