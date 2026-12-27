package com.holdmyspot.cat.common.facts;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The release of a harness at which a fact starts or stops applying, and how CAT knows that release.
 *
 * @param release   the release
 * @param precision how close the release is to the one that made the change
 */
public record VersionLimit(HarnessRelease release, Precision precision)
{
	/**
	 * How close a limit's release is to the release of the harness that made the change.
	 */
	public enum Precision
	{
		/**
		 * The release is the one that made the change, as its release notes or a comparison of the releases on either
		 * side of it show.
		 */
		EXACT,
		/**
		 * The release is only the oldest one that CAT scanned or observed that shows the change, which an older release
		 * may have made.
		 */
		OBSERVED
	}

	/**
	 * Creates a limit.
	 *
	 * @param release   the release
	 * @param precision how close the release is to the one that made the change
	 * @throws NullPointerException if any of the arguments are null
	 */
	public VersionLimit
	{
		requireThat(release, "release").isNotNull();
		requireThat(precision, "precision").isNotNull();
	}

	/**
	 * Returns the limit at the release that made a change.
	 *
	 * @param release the release number
	 * @return the limit
	 * @throws NullPointerException     if {@code release} is null
	 * @throws IllegalArgumentException if {@code release} is not a release number
	 */
	public static VersionLimit exact(String release)
	{
		return new VersionLimit(HarnessRelease.of(release), Precision.EXACT);
	}

	/**
	 * Returns the limit at the oldest release that CAT scanned or observed that shows a change.
	 *
	 * @param release the release number
	 * @return the limit
	 * @throws NullPointerException     if {@code release} is null
	 * @throws IllegalArgumentException if {@code release} is not a release number
	 */
	public static VersionLimit observed(String release)
	{
		return new VersionLimit(HarnessRelease.of(release), Precision.OBSERVED);
	}
}
