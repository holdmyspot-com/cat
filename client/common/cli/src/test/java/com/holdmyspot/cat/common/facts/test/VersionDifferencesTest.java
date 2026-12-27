package com.holdmyspot.cat.common.facts.test;

import com.holdmyspot.cat.common.facts.FactSelection;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import com.holdmyspot.cat.common.facts.ScannedReleases;
import com.holdmyspot.cat.common.facts.VersionDifferences;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests what a difference between a session and the facts that CAT reads it with does, and what the notice says.
 */
public final class VersionDifferencesTest
{
	/**
	 * The scanned releases.
	 */
	private static final ScannedReleases SCANNED = new ScannedReleases("Harness A",
		List.of(HarnessRelease.of("1.2.0"), HarnessRelease.of("1.4.0")));

	/**
	 * A scanned release is refused for a difference and has no notice.
	 */
	@Test
	public void scannedReleaseIsRefused()
	{
		VersionDifferences differences = differences(Optional.of("1.4.0"));

		requireThat(refusal(differences), "refusal").isEqualTo("x differs. Fix it.");
		requireThat(differences.notice(), "notice").isEqualTo(Optional.empty());
	}

	/**
	 * An unscanned release is not refused for a difference, and its notice names the release, the scanned releases, the
	 * release whose facts were used and each difference once.
	 */
	@Test
	public void unscannedReleaseIsNotRefused() throws PolicyRefusal
	{
		VersionDifferences differences = differences(Optional.of("1.5.0"));

		differences.refuseOrNote("x differs", "Fix it");
		differences.refuseOrNote("y differs", "Fix it");
		differences.refuseOrNote("x differs", "Fix it");

		requireThat(differences.notice(), "notice").isEqualTo(Optional.of("CAT has not scanned Harness A 1.5.0, only " +
			"Harness A 1.2.0 to 1.4.0, so it read this session with the facts of 1.4.0, which may not all hold for " +
			"1.5.0. The sandbox that CAT reads can therefore be wider or narrower than the session's. Differences from " +
			"those facts that CAT detected and did not refuse: x differs; y differs."));
	}

	/**
	 * The notice of an unscanned release with no difference says that CAT detected none.
	 */
	@Test
	public void unscannedNoticeWithoutDifference()
	{
		requireThat(differences(Optional.of("1.3.0")).notice(), "notice").isEqualTo(Optional.of("CAT has not scanned " +
			"Harness A 1.3.0, only Harness A 1.2.0 to 1.4.0, so it read this session with the facts of 1.2.0, which " +
			"may not all hold for 1.3.0. The sandbox that CAT reads can therefore be wider or narrower than the " +
			"session's. CAT detected no difference from those facts."));
	}

	/**
	 * The notice of an unscanned release whose session CAT could not read whole says that there may be differences that
	 * CAT did not detect, and why, besides each difference that CAT detected before the reading failed.
	 */
	@Test
	public void unfinishedReadingSaysSo() throws PolicyRefusal
	{
		VersionDifferences without = differences(Optional.of("1.3.0"));
		VersionDifferences after = differences(Optional.of("1.3.0"));
		after.refuseOrNote("x differs", "Fix it");

		without.readingFailed("z cannot be read");
		after.readingFailed("z cannot be read");

		String start = "CAT has not scanned Harness A 1.3.0, only Harness A 1.2.0 to 1.4.0, so it read this session " +
			"with the facts of 1.2.0, which may not all hold for 1.3.0. The sandbox that CAT reads can therefore be " +
			"wider or narrower than the session's. ";
		String unfinished = "CAT could not read the whole session, so there may be differences that it did not detect: " +
			"z cannot be read";
		requireThat(without.notice(), "without").isEqualTo(Optional.of(start + unfinished));
		requireThat(after.notice(), "after").isEqualTo(Optional.of(start + "Differences from those facts that CAT " +
			"detected and did not refuse: x differs. " + unfinished));
	}

	/**
	 * A harness with one scanned release names only it.
	 */
	@Test
	public void noticeNamesTheOnlyScannedRelease()
	{
		ScannedReleases scanned = new ScannedReleases("Harness A", List.of(HarnessRelease.of("1.2.0")));
		VersionDifferences differences = new VersionDifferences(new FactSelection(scanned,
			Optional.of(HarnessRelease.of("1.3.0"))));

		requireThat(differences.notice(), "notice").isEqualTo(Optional.of("CAT has not scanned Harness A 1.3.0, only " +
			"Harness A 1.2.0, so it read this session with the facts of 1.2.0, which may not all hold for 1.3.0. The " +
			"sandbox that CAT reads can therefore be wider or narrower than the session's. CAT detected no difference " +
			"from those facts."));
	}

	/**
	 * A session whose release is unknown is refused for a difference, and both the refusal and the notice say that the
	 * release is unknown.
	 */
	@Test
	public void unknownReleaseIsRefusedAndSaysSo()
	{
		VersionDifferences differences = differences(Optional.empty());

		requireThat(refusal(differences), "refusal").isEqualTo("x differs (CAT cannot tell which version of Harness A " +
			"runs this session). Fix it.");
		requireThat(differences.notice(), "notice").isEqualTo(Optional.of("CAT cannot tell which version of Harness A " +
			"runs this session, so it read it with the facts of 1.4.0, the newest version that it scanned, and refuses " +
			"what those facts do not cover."));
	}

	/**
	 * Returns the message of the refusal of a difference.
	 *
	 * @param differences the differences of the reading
	 * @return the message
	 * @throws AssertionError if the difference is not refused
	 */
	private static String refusal(VersionDifferences differences)
	{
		try
		{
			differences.refuseOrNote("x differs", "Fix it");
			throw new AssertionError("The difference was not refused");
		}
		catch (PolicyRefusal refusal)
		{
			return refusal.getMessage();
		}
	}

	/**
	 * Returns the differences of a reading of a session.
	 *
	 * @param running the session's release number, or empty if it is unknown
	 * @return the differences
	 */
	private static VersionDifferences differences(Optional<String> running)
	{
		return new VersionDifferences(new FactSelection(SCANNED, running.map(HarnessRelease::of)));
	}
}
