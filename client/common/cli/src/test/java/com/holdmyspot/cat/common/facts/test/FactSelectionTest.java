package com.holdmyspot.cat.common.facts.test;

import com.holdmyspot.cat.common.facts.FactSelection;
import com.holdmyspot.cat.common.facts.HarnessFact;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import com.holdmyspot.cat.common.facts.ScannedReleases;
import com.holdmyspot.cat.common.facts.VersionLimit;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests which facts a session of a harness whose releases 1.2.0 and 1.4.0 are scanned is read with.
 */
public final class FactSelectionTest
{
	/**
	 * The scanned releases.
	 */
	private static final ScannedReleases SCANNED = new ScannedReleases("Harness A",
		List.of(HarnessRelease.of("1.2.0"), HarnessRelease.of("1.4.0")));
	/**
	 * A fact of every release that CAT knows of.
	 */
	private static final HarnessFact<String> SHARED = HarnessFact.since("Harness A", "shared",
		VersionLimit.observed("1.2.0"));
	/**
	 * A fact that the newer scanned release shows and the older one does not.
	 */
	private static final HarnessFact<String> ADDED = HarnessFact.since("Harness A", "added",
		VersionLimit.observed("1.4.0"));
	/**
	 * A fact that only releases before the newer scanned one have.
	 */
	private static final HarnessFact<String> REMOVED = HarnessFact.between("Harness A", "removed",
		VersionLimit.observed("1.2.0"), VersionLimit.observed("1.4.0"));
	/**
	 * A fact recorded from a release note of a release that CAT never scanned.
	 */
	private static final HarnessFact<String> NOTED = HarnessFact.between("Harness A", "noted",
		VersionLimit.exact("1.5.0"), VersionLimit.exact("1.6.0"));
	/**
	 * Every fact.
	 */
	private static final List<HarnessFact<String>> FACTS = List.of(SHARED, ADDED, REMOVED, NOTED);

	/**
	 * A release older than every scanned one reads the oldest scanned release's facts.
	 */
	@Test
	public void olderReleaseReadsTheOldestScannedFacts()
	{
		FactSelection selection = selection("1.0.0");

		requireThat(selection.factsRelease(), "factsRelease").isEqualTo(HarnessRelease.of("1.2.0"));
		requireThat(selection.values(FACTS), "values").isEqualTo(List.of("shared", "removed"));
		requireThat(selection.keepsRefusals(), "keepsRefusals").isFalse();
	}

	/**
	 * Each scanned release reads its own facts and keeps its refusals.
	 */
	@Test
	public void scannedReleaseKeepsItsRefusals()
	{
		requireThat(selection("1.2.0").values(FACTS), "oldest").isEqualTo(List.of("shared", "removed"));
		requireThat(selection("1.4.0").values(FACTS), "newest").isEqualTo(List.of("shared", "added"));
		requireThat(selection("1.2.0").keepsRefusals(), "oldestRefusals").isTrue();
		requireThat(selection("1.4.0").keepsRefusals(), "newestRefusals").isTrue();
	}

	/**
	 * A release between two scanned ones reads the facts whose releases hold it, names the older one as the release
	 * whose facts it used, and is not refused for a difference.
	 */
	@Test
	public void releaseBetweenScannedOnesReadsHeldFacts()
	{
		FactSelection selection = selection("1.3.0");

		requireThat(selection.factsRelease(), "factsRelease").isEqualTo(HarnessRelease.of("1.2.0"));
		requireThat(selection.values(FACTS), "values").isEqualTo(List.of("shared", "removed"));
		requireThat(selection.keepsRefusals(), "keepsRefusals").isFalse();
	}

	/**
	 * A fact recorded without scanning a release applies from its first release and not from the release at which it
	 * stops.
	 */
	@Test
	public void recordedFactAppliesOnlyToItsReleases()
	{
		requireThat(selection("1.4.9").values(FACTS), "before").isEqualTo(List.of("shared", "added"));
		requireThat(selection("1.5.0").values(FACTS), "first").isEqualTo(List.of("shared", "added", "noted"));
		requireThat(selection("1.6.0").values(FACTS), "stop").isEqualTo(List.of("shared", "added"));
		requireThat(selection("1.6.0").factsRelease(), "factsRelease").isEqualTo(HarnessRelease.of("1.4.0"));
	}

	/**
	 * A session whose release is unknown reads the newest scanned release's facts and keeps its refusals.
	 */
	@Test
	public void unknownReleaseReadsTheNewestScannedFacts()
	{
		FactSelection selection = new FactSelection(SCANNED, Optional.empty());

		requireThat(selection.factsRelease(), "factsRelease").isEqualTo(HarnessRelease.of("1.4.0"));
		requireThat(selection.values(FACTS), "values").isEqualTo(List.of("shared", "added"));
		requireThat(selection.keepsRefusals(), "keepsRefusals").isTrue();
	}

	/**
	 * Returns the selection for a session of a release.
	 *
	 * @param running the release number
	 * @return the selection
	 */
	private static FactSelection selection(String running)
	{
		return new FactSelection(SCANNED, Optional.of(HarnessRelease.of(running)));
	}
}
