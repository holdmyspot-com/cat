package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Receives an assertion's cache each time evaluator selection has changed what the cache holds, so that what the
 * selection tuned survives a selection that does not finish.
 * <p>
 * Each update holds the whole cache of the selection and says what the selection itself changed, so that a sink that
 * other campaigns also write can keep what they added.
 */
@FunctionalInterface
public interface TunedAssertionCacheSink
{
	/**
	 * Returns a sink that keeps nothing.
	 *
	 * @return the sink
	 */
	static TunedAssertionCacheSink discarding()
	{
		return _ ->
		{
		};
	}

	/**
	 * Keeps what the selection tuned for the assertion.
	 *
	 * @param update the assertion's cache as the selection has it now, and what the selection changed
	 * @throws NullPointerException if {@code update} is null
	 * @throws IOException          if the cache cannot be kept
	 */
	void write(Update update) throws IOException;

	/**
	 * The cache of a selection and what the selection has done to it since it started.
	 *
	 * @param cache         the assertion's cache as the selection has it now
	 * @param changed       the pairs whose entry the selection wrote or removed
	 * @param tried         the pairs whose entry the selection looked up to try their tier
	 * @param removedTrials the assertion tuning trials that the selection removed: faulty ones and replaced sets
	 * @param prunes        tells an entry that no tier of its requested harness resolves to, which the cache drops
	 */
	record Update(TunedAssertionCache cache, Set<CacheEntry.Pair> changed, Set<CacheEntry.Pair> tried,
		List<EvaluatorTrial> removedTrials, Predicate<CacheEntry> prunes)
	{
		/**
		 * Creates an update.
		 *
		 * @param cache         the assertion's cache
		 * @param changed       the pairs whose entry the selection wrote or removed
		 * @param tried         the pairs whose entry the selection looked up
		 * @param removedTrials the assertion tuning trials that the selection removed
		 * @param prunes        tells an entry that the cache drops
		 * @throws NullPointerException if an argument is null
		 */
		public Update
		{
			requireThat(cache, "cache").isNotNull();
			requireThat(changed, "changed").isNotNull();
			requireThat(tried, "tried").isNotNull();
			requireThat(removedTrials, "removedTrials").isNotNull();
			requireThat(prunes, "prunes").isNotNull();
			changed = Set.copyOf(changed);
			tried = Set.copyOf(tried);
			removedTrials = List.copyOf(removedTrials);
		}
	}
}
