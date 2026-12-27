package com.holdmyspot.cat.common.facts;

import java.util.List;
import java.util.Optional;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Selects the facts that CAT reads a session of a harness with, by the release of the harness that runs the session.
 * <p>
 * The session reads each fact whose releases hold its release. A release older than every scanned release also reads
 * the facts of the oldest scanned release. When the release is unknown, the session reads the facts of the newest
 * scanned release.
 *
 * @param scanned the harness's scanned releases
 * @param running the release of the harness that runs the session, or empty if CAT cannot tell it
 */
public record FactSelection(ScannedReleases scanned, Optional<HarnessRelease> running)
{
	/**
	 * Creates a selection.
	 *
	 * @param scanned the harness's scanned releases
	 * @param running the release of the harness that runs the session, or empty if CAT cannot tell it
	 * @throws NullPointerException if any of the arguments are null
	 */
	public FactSelection
	{
		requireThat(scanned, "scanned").isNotNull();
		requireThat(running, "running").isNotNull();
	}

	/**
	 * Returns the scanned release whose facts the session is read with: the newest one that is not newer than the
	 * session's release, the oldest one when the session's release is older than every scanned release, and the newest
	 * one when the session's release is unknown.
	 *
	 * @return the release
	 */
	public HarnessRelease factsRelease()
	{
		HarnessRelease release = running.orElse(scanned.newest());
		return scanned.releases().reversed().stream().filter(candidate -> candidate.compareTo(release) <= 0).
			findFirst().orElse(scanned.oldest());
	}

	/**
	 * Indicates whether a difference that CAT detects between the session and the facts that it reads is refused,
	 * because the session's release is scanned or unknown.
	 *
	 * @return {@code true} if it is refused
	 */
	public boolean keepsRefusals()
	{
		return running.isEmpty() || scanned.releases().contains(running.get());
	}

	/**
	 * Indicates whether the session is read with a fact.
	 *
	 * @param fact a fact of the harness whose releases are scanned
	 * @return {@code true} if the session is read with it
	 * @throws NullPointerException     if {@code fact} is null
	 * @throws IllegalArgumentException if {@code fact} is another harness's
	 */
	public boolean reads(HarnessFact<?> fact)
	{
		requireThat(fact, "fact").isNotNull();
		requireThat(fact.harness(), "fact.harness()").isEqualTo(scanned.harness(), "scanned.harness()");
		HarnessRelease release = running.orElse(scanned.newest());
		boolean isOlderThanScanned = release.compareTo(scanned.oldest()) < 0;
		return fact.holds(release) || (isOlderThanScanned && fact.holds(scanned.oldest()));
	}

	/**
	 * Returns what the facts that the session is read with state.
	 *
	 * @param <T>   the type of what the facts state
	 * @param facts facts of the harness whose releases are scanned
	 * @return what the facts that apply state, in the order of {@code facts}
	 * @throws NullPointerException     if {@code facts} is null
	 * @throws IllegalArgumentException if a fact is another harness's
	 */
	public <T> List<T> values(List<HarnessFact<T>> facts)
	{
		requireThat(facts, "facts").isNotNull();
		return facts.stream().filter(this::reads).map(HarnessFact::value).toList();
	}
}
