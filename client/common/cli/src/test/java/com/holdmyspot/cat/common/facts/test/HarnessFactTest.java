package com.holdmyspot.cat.common.facts.test;

import com.holdmyspot.cat.common.facts.HarnessFact;
import com.holdmyspot.cat.common.facts.HarnessRelease;
import com.holdmyspot.cat.common.facts.VersionLimit;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Tests the releases that one fact about a harness applies to.
 */
public final class HarnessFactTest
{
	/**
	 * A release number reads with its build metadata left out, orders by its numbers, and a pre-release is older than
	 * its release.
	 */
	@Test
	public void releaseNumberOrdersByItsParts()
	{
		requireThat(HarnessRelease.parse("1.2.3+45"), "build").isEqualTo(Optional.of(HarnessRelease.of("1.2.3")));
		requireThat(HarnessRelease.of("1.2.99").compareTo(HarnessRelease.of("1.2.100")), "patch").isNegative();
		requireThat(HarnessRelease.of("1.3.0-alpha.1").compareTo(HarnessRelease.of("1.3.0")), "preRelease").
			isNegative();
	}

	/**
	 * A text that is not three numbers with an optional pre-release and build suffix names no release.
	 */
	@Test
	public void otherTextNamesNoRelease()
	{
		for (String text : List.of("", "1.2", "1.2.x", "unknown", "v1.2.3", "1.2.3 (Harness A)"))
			requireThat(HarnessRelease.parse(text), "release").withContext(text, "text").isEqualTo(Optional.empty());
	}

	/**
	 * A fact applies from its first release on, and not from the release at which it stops.
	 */
	@Test
	public void factAppliesFromItsFirstReleaseToItsStop()
	{
		HarnessFact<String> fact = HarnessFact.between("Harness A", "--x", VersionLimit.exact("1.2.0"),
			VersionLimit.observed("1.4.0"));

		requireThat(fact.holds(HarnessRelease.of("1.1.9")), "before").isFalse();
		requireThat(fact.holds(HarnessRelease.of("1.2.0")), "first").isTrue();
		requireThat(fact.holds(HarnessRelease.of("1.3.9")), "inside").isTrue();
		requireThat(fact.holds(HarnessRelease.of("1.4.0")), "stop").isFalse();
		requireThat(HarnessFact.since("Harness A", "--x", VersionLimit.exact("1.2.0")).holds(HarnessRelease.of("9.0.0")),
			"unbounded").isTrue();
	}

	/**
	 * Each limit of a fact records whether its release is exact or only the oldest one observed.
	 */
	@Test
	public void limitsRecordTheirPrecision()
	{
		HarnessFact<String> fact = HarnessFact.between("Harness A", "--x", VersionLimit.exact("1.2.0"),
			VersionLimit.observed("1.4.0"));

		requireThat(fact.from().precision(), "from").isEqualTo(VersionLimit.Precision.EXACT);
		requireThat(fact.until().map(VersionLimit::precision), "until").
			isEqualTo(Optional.of(VersionLimit.Precision.OBSERVED));
	}

	/**
	 * A fact that would stop at or before its first release is rejected.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = ".*newer release than the 1\\.2\\.0.*")
	public void stopAtTheFirstReleaseIsRejected()
	{
		HarnessFact.between("Harness A", "--x", VersionLimit.exact("1.2.0"), VersionLimit.exact("1.2.0"));
	}
}
