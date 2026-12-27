package com.holdmyspot.cat.common.facts;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Keeps the differences that the readings of one session detect between the session and the facts that CAT reads it
 * by, so that each one is told to the user once.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class DetectedDifferences
{
	/**
	 * The differences that a reading has detected.
	 */
	private final Set<String> detected = new HashSet<>();
	/**
	 * The message about each difference that the user has not been told, by the difference, in the order that the
	 * readings first detected them.
	 */
	private final Map<String, String> untold = new LinkedHashMap<>();

	/**
	 * Returns the differences of a reading whose own caller does not tell them, so that {@link #takeUntold()} returns
	 * each one that was not detected before.
	 *
	 * @param selection selects the facts that the reading uses
	 * @return the differences of the reading, which has detected none
	 * @throws NullPointerException if {@code selection} is null
	 */
	public VersionDifferences reading(FactSelection selection)
	{
		requireThat(selection, "selection").isNotNull();
		return new VersionDifferences(selection, difference -> keep(selection, difference));
	}

	/**
	 * Returns the differences of a reading whose {@linkplain VersionDifferences#notice() notice} tells the user, so that
	 * {@link #takeUntold()} returns none of them.
	 *
	 * @param selection selects the facts that the reading uses
	 * @return the differences of the reading, which has detected none
	 * @throws NullPointerException if {@code selection} is null
	 */
	public VersionDifferences noticeReading(FactSelection selection)
	{
		requireThat(selection, "selection").isNotNull();
		return new VersionDifferences(selection, this::told);
	}

	/**
	 * Returns a message about each difference that the user has not been told, and counts the user as told.
	 *
	 * @return the messages, in the order that the readings first detected the differences
	 */
	public List<String> takeUntold()
	{
		synchronized (detected)
		{
			List<String> messages = List.copyOf(untold.values());
			untold.clear();
			return messages;
		}
	}

	/**
	 * Keeps a difference for the user to be told, unless a reading detected it before.
	 *
	 * @param selection  selects the facts of the reading that detected the difference
	 * @param difference the difference
	 */
	private void keep(FactSelection selection, String difference)
	{
		// A reading records a difference only for an unscanned release, whether or not CAT learned which it is
		String harness = selection.scanned().harness();
		String running = selection.running().map(release -> harness + " " + release).
			orElse("the unscanned version of " + harness);
		String message = "CAT detected another difference between " + running +
			", which runs this session, and the facts of " + selection.factsRelease() + ", by which CAT reads it: " +
			difference + ". CAT did not refuse it, so the sandbox that CAT reads can be wider or narrower than the " +
			"session's.";
		synchronized (detected)
		{
			if (detected.add(difference))
				untold.put(difference, message);
		}
	}

	/**
	 * Records that the user is told a difference.
	 *
	 * @param difference the difference
	 */
	private void told(String difference)
	{
		synchronized (detected)
		{
			detected.add(difference);
			untold.remove(difference);
		}
	}
}
