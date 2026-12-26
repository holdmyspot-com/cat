package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.execution.CacheEntry;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheSink;
import com.holdmyspot.cat.common.optimizer.execution.TuningIdentity;
import com.holdmyspot.cat.common.optimizer.execution.WordingSensitivityCheckResult;
import com.holdmyspot.cat.common.optimizer.proposal.TuningStore;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * Tests {@link TuningStore}.
 */
public final class TuningStoreTest
{
	private static final String TEST_ID = "brief_answer";
	private static final String ASSERTION_ID = "short_answer";
	private static final TuningIdentity IDENTITY = new TuningIdentity("requirement", "requirement-digest", "response",
		List.of("short_input"), List.of("fixture-digest"), "assertion-digest");

	/**
	 * The store holds each content of the trials once. A trial of the store whose identifier a selection's trial has
	 * takes another one, which the store's entry names from then on.
	 *
	 * @throws IOException if a directory cannot be used
	 */
	@Test
	public void unionRenamesCollidingTrial() throws IOException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TuningStore store = store(cleanup);
			store.write(TEST_ID, update(List.of(trial("t1", "shared"), trial("t2", "first")),
				List.of(entry("low", List.of("t1", "t2"), 1)), Set.of(pair("low")), List.of()), false);

			store.write(TEST_ID, update(List.of(trial("t1", "shared"), trial("t2", "second")),
				List.of(entry("medium", List.of("t1", "t2"), 2)), Set.of(pair("medium")), List.of()), false);

			TunedAssertionCache held = store.read(TEST_ID, ASSERTION_ID).orElseThrow();
			requireThat(held.trials().stream().map(EvaluatorTrial::id).toList(), "ids").
				isEqualTo(List.of("t1", "t2", "t2-2"));
			requireThat(trialIds(held, "low"), "firstTrialIds").isEqualTo(List.of("t1", "t2-2"));
			requireThat(trialIds(held, "medium"), "secondTrialIds").isEqualTo(List.of("t1", "t2"));
		}
	}

	/**
	 * A trial that a selection removed does not stay in the store, and an entry whose pair the selection removed does not
	 * either.
	 *
	 * @throws IOException if a directory cannot be used
	 */
	@Test
	public void removedTrialAndEntryGo() throws IOException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TuningStore store = store(cleanup);
			store.write(TEST_ID, update(List.of(trial("t1", "kept"), trial("t2", "faulty")),
				List.of(entry("low", List.of("t1", "t2"), 1), entry("medium", List.of("t1", "t2"), 2)),
				Set.of(pair("low"), pair("medium")), List.of()), false);

			store.write(TEST_ID, update(List.of(trial("t1", "kept")), List.of(), Set.of(pair("low")),
				List.of(trial("t2", "faulty"))), true);

			TunedAssertionCache held = store.read(TEST_ID, ASSERTION_ID).orElseThrow();
			requireThat(held.trials(), "trials").isEqualTo(List.of(trial("t1", "kept")));
			requireThat(held.entries().stream().map(CacheEntry::model).toList(), "models").isEqualTo(List.of("medium"));
			requireThat(trialIds(held, "medium"), "trialIds").isEqualTo(List.of("t1"));
		}
	}

	/**
	 * Of more entries than a cache keeps, the least recently used one goes.
	 *
	 * @throws IOException if a directory cannot be used
	 */
	@Test
	public void leastRecentlyUsedEntryGoes() throws IOException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TuningStore store = store(cleanup);
			List<EvaluatorTrial> trials = List.of(trial("t1", "shared"));
			List<CacheEntry> full = IntStream.range(0, TunedAssertionCache.MAXIMUM_ENTRIES).
				mapToObj(number -> entry("model-" + number, List.of("t1"), number + 1)).toList();
			store.write(TEST_ID, update(trials, full, Set.of(), List.of()), false);

			store.write(TEST_ID, update(trials, List.of(entry("added", List.of("t1"), 100)), Set.of(pair("added")),
				List.of()), false);

			List<String> models = store.read(TEST_ID, ASSERTION_ID).orElseThrow().entries().stream().
				map(CacheEntry::model).sorted().toList();
			requireThat(models.size(), "entries").isEqualTo(TunedAssertionCache.MAXIMUM_ENTRIES);
			requireThat(models, "models").contains("added").doesNotContain("model-0");
		}
	}

	/**
	 * Returns whether a selection resumes a stopped one.
	 *
	 * @return both answers
	 */
	@DataProvider
	public Object[][] resumedOrNot()
	{
		return new Object[][]{{false}, {true}};
	}

	/**
	 * Of an entry that a selection did not write and the store's entry of the same pair, the store holds the one that was
	 * used later.
	 *
	 * @param resumed whether the selection resumes a stopped one
	 * @throws IOException if a directory cannot be used
	 */
	@Test(dataProvider = "resumedOrNot")
	public void unwrittenEntryUsedLaterWins(boolean resumed) throws IOException
	{
		// Requirement: R-I205
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			TuningStore store = store(cleanup);
			List<EvaluatorTrial> trials = List.of(trial("t1", "shared"));
			store.write(TEST_ID, update(trials, List.of(entry("low", List.of("t1"), 5), entry("medium", List.of("t1"), 5)),
				Set.of(pair("low"), pair("medium")), List.of()), false);

			store.write(TEST_ID, update(trials, List.of(entry("low", List.of("t1"), 9), entry("medium", List.of("t1"), 1)),
				Set.of(), List.of()), resumed);

			TunedAssertionCache held = store.read(TEST_ID, ASSERTION_ID).orElseThrow();
			requireThat(lastUse(held, "low"), "laterLastUse").isEqualTo(Instant.ofEpochSecond(9));
			requireThat(lastUse(held, "medium"), "earlierLastUse").isEqualTo(Instant.ofEpochSecond(5));
		}
	}

	/**
	 * Returns a store in a new directory.
	 *
	 * @param cleanup removes the directory
	 * @return the store
	 * @throws IOException if the directory cannot be created
	 */
	private static TuningStore store(TemporaryDirectories cleanup) throws IOException
	{
		Path root = cleanup.add(Files.createTempDirectory("tuning-store"));
		return new TuningStore(JsonMapper.builder().build(), Yielding.fileReplacer(), root);
	}

	/**
	 * Returns the update of a selection that prunes no entry.
	 *
	 * @param trials  the selection's trials
	 * @param entries the selection's entries
	 * @param changed the pairs that the selection wrote or removed
	 * @param removed the trials that the selection removed
	 * @return the update
	 */
	private static TunedAssertionCacheSink.Update update(List<EvaluatorTrial> trials, List<CacheEntry> entries,
		Set<CacheEntry.Pair> changed, List<EvaluatorTrial> removed)
	{
		return new TunedAssertionCacheSink.Update(new TunedAssertionCache(ASSERTION_ID, IDENTITY, trials, entries),
			changed, Set.of(), removed, _ -> false);
	}

	/**
	 * Returns a trial.
	 *
	 * @param id       the trial's identifier
	 * @param response the response that the trial's evaluator reads
	 * @return the trial
	 */
	private static EvaluatorTrial trial(String id, String response)
	{
		return new EvaluatorTrial(id, 1, "clear_pass", EvaluatorTrial.Kind.CLEAR_PASS, Verdict.PASS, "An intent.",
			List.of(List.of(response)), null, null);
	}

	/**
	 * Returns an entry of one model.
	 *
	 * @param model    the model
	 * @param trialIds the trials that the entry was tuned on
	 * @param lastUse  the second of the entry's last use
	 * @return the entry
	 */
	private static CacheEntry entry(String model, List<String> trialIds, int lastUse)
	{
		return new CacheEntry("claude", model, "high", "The answer is short.", List.of(),
			WordingSensitivityCheckResult.PASSED, 0, true, trialIds, Instant.ofEpochSecond(lastUse), 1, "fake-story-1");
	}

	/**
	 * Returns the pair of an entry of a model.
	 *
	 * @param model the model
	 * @return the pair
	 */
	private static CacheEntry.Pair pair(String model)
	{
		return new CacheEntry.Pair("claude", model, "high");
	}

	/**
	 * Returns when the entry of a model was last used.
	 *
	 * @param cache the cache that holds the entry
	 * @param model the model
	 * @return the time
	 */
	private static Instant lastUse(TunedAssertionCache cache, String model)
	{
		return cache.entries().stream().filter(entry -> entry.model().equals(model)).findFirst().orElseThrow().
			lastUse();
	}

	/**
	 * Returns the trials that the entry of a model names.
	 *
	 * @param cache the cache that holds the entry
	 * @param model the model
	 * @return the trials' identifiers
	 */
	private static List<String> trialIds(TunedAssertionCache cache, String model)
	{
		return cache.entries().stream().filter(entry -> entry.model().equals(model)).findFirst().orElseThrow().
			trialIds();
	}
}
