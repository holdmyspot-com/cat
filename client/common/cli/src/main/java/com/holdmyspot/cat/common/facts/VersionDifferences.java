package com.holdmyspot.cat.common.facts;

import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.SequencedSet;
import java.util.StringJoiner;
import java.util.function.Consumer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The differences that one reading of a session detects between the session and the facts that CAT reads it with. A
 * session whose release is scanned or unknown is refused for such a difference. A session whose release CAT has not
 * scanned is not: the differences are collected for the notice that tells the user what CAT could not check. A
 * reading that {@link #noting(FactSelection)} creates refuses none. A difference that the reader asks
 * {@link #refusal(String, String)} for is refused at any release, by any reading.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe.
 */
public final class VersionDifferences
{
	/**
	 * Selects the facts that the reading uses.
	 */
	private final FactSelection selection;
	/**
	 * The differences that the reading detected and did not refuse, in the order that it first detected them.
	 */
	private final SequencedSet<String> differences = new LinkedHashSet<>();
	/**
	 * {@code true} if the reading refuses a difference rather than recording it.
	 */
	private final boolean refuses;
	/**
	 * Receives each difference when the reading first records it.
	 */
	private final Consumer<String> detected;
	/**
	 * Why the reading of the session failed, or null if it did not.
	 */
	private String failure;

	/**
	 * Creates the differences of one reading, which has detected none.
	 *
	 * @param selection selects the facts that the reading uses
	 * @throws NullPointerException if {@code selection} is null
	 */
	public VersionDifferences(FactSelection selection)
	{
		this(selection, _ ->
		{
		});
	}

	/**
	 * Creates the differences of one reading, which has detected none, and reports each one that it detects.
	 *
	 * @param selection selects the facts that the reading uses
	 * @param detected  receives each difference when the reading first records it
	 * @throws NullPointerException if any of the arguments are null
	 */
	VersionDifferences(FactSelection selection, Consumer<String> detected)
	{
		requireThat(selection, "selection").isNotNull();
		requireThat(detected, "detected").isNotNull();
		this.selection = selection;
		this.refuses = selection.keepsRefusals();
		this.detected = detected;
	}

	/**
	 * Creates the differences of one reading that goes on past any difference.
	 *
	 * @param selection selects the facts that the reading uses
	 * @param refuses   {@code false}
	 * @throws NullPointerException if {@code selection} is null
	 */
	private VersionDifferences(FactSelection selection, boolean refuses)
	{
		requireThat(selection, "selection").isNotNull();
		this.selection = selection;
		this.refuses = refuses;
		this.detected = _ ->
		{
		};
	}

	/**
	 * Creates the differences of one reading that records every difference and refuses none, whatever the session's
	 * release. It serves a reading that must see as much of a session as the facts let it, before the session's
	 * release is known.
	 *
	 * @param selection selects the facts that the reading uses
	 * @return the differences, which have none yet
	 * @throws NullPointerException if {@code selection} is null
	 */
	public static VersionDifferences noting(FactSelection selection)
	{
		return new VersionDifferences(selection, false);
	}

	/**
	 * Returns the selection of the facts that the reading uses.
	 *
	 * @return the selection
	 */
	public FactSelection selection()
	{
		return selection;
	}

	/**
	 * Refuses a difference between the session and the facts that CAT reads it with, when the session's release is
	 * scanned or unknown, and records it otherwise. A refusal of a session whose release is unknown says so. A reading
	 * that {@link #noting(FactSelection)} creates records every difference.
	 *
	 * @param difference what differs, as a clause without a final period, such as "the command line gives
	 *                   {@code --x}, an option that the facts of Harness A 1.0.0 do not list"
	 * @param fix        what the user does to fix the refusal, as one or more sentences without the last one's final
	 *                   period
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if any of the arguments are blank
	 * @throws PolicyRefusal            if the session's release is scanned or unknown and the reading refuses
	 */
	public void refuseOrNote(String difference, String fix) throws PolicyRefusal
	{
		requireThat(difference, "difference").isNotBlank();
		requireThat(fix, "fix").isNotBlank();
		if (!refuses)
		{
			if (differences.add(difference))
				detected.accept(difference);
			return;
		}
		throw refusal(difference, fix);
	}

	/**
	 * Returns the refusal of a difference that no reading goes on past, whatever the session's release, such as a
	 * sandbox mode that the facts do not list. A refusal of a session whose release is unknown says so.
	 *
	 * @param difference what differs, as a clause without a final period
	 * @param fix        what the user does to fix the refusal, as one or more sentences without the last one's final
	 *                   period
	 * @return the refusal
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if any of the arguments are blank
	 */
	public PolicyRefusal refusal(String difference, String fix)
	{
		requireThat(difference, "difference").isNotBlank();
		requireThat(fix, "fix").isNotBlank();
		if (selection.running().isEmpty())
			return new PolicyRefusal(difference + " (" + unknownRelease() + ")", fix);
		return new PolicyRefusal(difference, fix);
	}

	/**
	 * Records that the reading of the session failed before it read the whole session, so that {@link #notice()} does
	 * not report that CAT detected no difference.
	 *
	 * @param cause why the reading failed
	 * @throws NullPointerException     if {@code cause} is null
	 * @throws IllegalArgumentException if {@code cause} is blank
	 */
	public void readingFailed(String cause)
	{
		requireThat(cause, "cause").isNotBlank();
		this.failure = cause;
	}

	/**
	 * Returns what CAT tells the user when the session's release is one that it has not scanned or cannot tell: the
	 * release, the scanned releases, the release whose facts it used and each difference that it did not refuse.
	 *
	 * @return the notice, as sentences, or empty when the session's release is scanned
	 */
	public Optional<String> notice()
	{
		if (selection.running().isEmpty())
		{
			return Optional.of(unknownRelease() + ", so it read it with the facts of " + selection.factsRelease() +
				", the newest version that it scanned, and refuses what those facts do not cover.");
		}
		if (selection.keepsRefusals())
			return Optional.empty();
		HarnessRelease release = selection.running().get();
		ScannedReleases scanned = selection.scanned();
		String scannedVersions = scanned.harness() + " " + scanned.oldest();
		if (scanned.releases().size() > 1)
			scannedVersions += " to " + scanned.newest();
		StringJoiner checked = new StringJoiner(" ");
		if (!differences.isEmpty())
		{
			checked.add("Differences from those facts that CAT detected and did not refuse: " +
				String.join("; ", differences) + ".");
		}
		if (failure != null)
		{
			checked.add("CAT could not read the whole session, so there may be differences that it did not detect: " +
				failure);
		}
		if (checked.length() == 0)
			checked.add("CAT detected no difference from those facts.");
		return Optional.of("CAT has not scanned " + scanned.harness() + " " + release + ", only " + scannedVersions +
			", so it read this session with the facts of " + selection.factsRelease() + ", which may not all hold for " +
			release + ". The sandbox that CAT reads can therefore be wider or narrower than the session's. " + checked);
	}

	/**
	 * Returns the statement that the session's release is unknown.
	 *
	 * @return the statement, as a clause without a final period
	 */
	private String unknownRelease()
	{
		return "CAT cannot tell which version of " + selection.scanned().harness() + " runs this session";
	}
}
