package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * What the folder {@code calibration/<assertion id>/} holds for one evaluated assertion: the assertion tuning trials of
 * one tuning identity, stored once, and the cache entries that were tuned on them.
 *
 * @param assertionId the assertion's identifier within its prompt test
 * @param identity    the tuning identity that the trials and every entry belong to
 * @param trials      the assertion tuning trials, each with its final expected verdict
 * @param entries     the cache entries, at most one for each pair of each harness, in the order that they were first
 *                    written
 */
public record TunedAssertionCache(String assertionId, TuningIdentity identity, List<EvaluatorTrial> trials,
	List<CacheEntry> entries)
{
	/**
	 * The most entries that one assertion keeps.
	 */
	public static final int MAXIMUM_ENTRIES = 8;

	/**
	 * Creates a cache.
	 *
	 * @param assertionId the assertion's identifier
	 * @param identity    the tuning identity
	 * @param trials      the assertion tuning trials
	 * @param entries     the cache entries
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if {@code assertionId} is blank, or two entries are for the same pair of the same
	 *                                  harness
	 */
	public TunedAssertionCache
	{
		requireThat(assertionId, "assertionId").isNotBlank();
		requireThat(identity, "identity").isNotNull();
		requireThat(trials, "trials").isNotNull();
		requireThat(entries, "entries").isNotNull();
		trials = List.copyOf(trials);
		entries = List.copyOf(entries);
		for (int i = 0; i < entries.size(); ++i)
		{
			for (int j = i + 1; j < entries.size(); ++j)
			{
				CacheEntry first = entries.get(i);
				CacheEntry second = entries.get(j);
				if (first.harness().equals(second.harness()) && first.model().equals(second.model()) &&
					first.effort().equals(second.effort()))
				{
					throw new IllegalArgumentException("The assertion '" + assertionId + "' has two entries for the pair " +
						first.model() + " at " + first.effort() + " of the harness '" + first.harness() + "'");
				}
			}
		}
	}
}
