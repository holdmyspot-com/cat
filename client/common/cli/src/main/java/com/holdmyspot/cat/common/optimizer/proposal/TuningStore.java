package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.execution.CacheEntry;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheSink;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The project's tuning store: the directory that keeps what evaluator selection tuned for each prompt-test assertion,
 * so that a campaign that does not finish loses none of it, and a later campaign of the project starts from it.
 * <p>
 * The store holds {@code <test id>/<assertion id>/}, in the files of {@link TunedAssertionCacheFiles}, for each
 * assertion. It holds only development content: the assertion tuning trials and the entries that were tuned on them,
 * never a trial of assertion certification except a mismatched one that joined the assertion tuning trials. Delivery
 * does not read it and does not change it.
 * <p>
 * A write adds to what the store holds what a selection tuned, so that what other campaigns and harnesses added
 * stays. Each file is replaced whole: a temporary file in the file's folder takes the new content, and a rename
 * replaces the file, so that a reader never sees half of a file. A file whose content is unchanged is not written. A
 * store that holds another tuning identity for the assertion, or a file that cannot be read, is emptied before the
 * write, so that an entry never meets trials of another identity.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe: the caller serializes the reads and writes of one assertion.
 */
public final class TuningStore
{
	private static final String TEMPORARY_SUFFIX = ".tmp";
	private final JsonMapper json;
	private final FileReplacer replacer;
	private final Path root;

	/**
	 * Creates a store.
	 *
	 * @param json     the JSON mapper
	 * @param replacer replaces a file atomically
	 * @param root     the store's directory, which need not exist
	 * @throws NullPointerException if an argument is null
	 */
	public TuningStore(JsonMapper json, FileReplacer replacer, Path root)
	{
		requireThat(json, "json").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(root, "root").isNotNull();
		this.json = json;
		this.replacer = replacer;
		this.root = root;
	}

	/**
	 * Reads the cache that the store holds for an assertion.
	 *
	 * @param testId      the identifier of the assertion's prompt test
	 * @param assertionId the identifier of the assertion
	 * @return empty if the store holds no folder for the assertion
	 * @throws NullPointerException if an argument is null
	 * @throws IOException          if a file cannot be read, does not follow the format, or holds the activity of each
	 *                              evaluator trial as an earlier release wrote it. The message names the folder or the
	 *                              assertion.
	 */
	public Optional<TunedAssertionCache> read(String testId, String assertionId) throws IOException
	{
		requireThat(testId, "testId").isNotBlank();
		requireThat(assertionId, "assertionId").isNotBlank();
		Path folder = folder(testId, assertionId);
		if (!Files.isDirectory(folder))
			return Optional.empty();
		Map<String, byte[]> files = files(folder);
		try
		{
			TunedAssertionCacheFiles.Stored stored = TunedAssertionCacheFiles.readStored(json, assertionId, files);
			if (stored.notice().isPresent())
				throw new IOException(stored.notice().get());
			return stored.cache();
		}
		catch (ScenarioFormatException e)
		{
			throw new IOException("The tuning store " + folder + " does not follow the format: " + e.getMessage(), e);
		}
	}

	/**
	 * Adds to what the store holds for an assertion what a selection tuned. The store takes each entry that the selection
	 * wrote and keeps each entry of the current tuning identity whose pair the selection neither wrote nor pruned, unless
	 * the selection's cache holds an entry of that pair that was used later. It holds the assertion tuning trials of the
	 * store and of the selection, each content once, without those that the selection removed. Of more than
	 * {@value TunedAssertionCache#MAXIMUM_ENTRIES} entries, the least recently used ones go.
	 *
	 * @param testId  the identifier of the assertion's prompt test
	 * @param update  the selection's cache and what the selection changed
	 * @param resumed {@code true} if the selection resumes a stopped one. Its cache then holds what the stopped selection
	 *                found when it started, so the store takes no entry for a pair that it holds none for and that the
	 *                selection did not write; otherwise it takes those entries too.
	 * @throws NullPointerException if an argument is null
	 * @throws IOException          if a file cannot be read or written
	 */
	public void write(String testId, TunedAssertionCacheSink.Update update, boolean resumed) throws IOException
	{
		requireThat(testId, "testId").isNotBlank();
		requireThat(update, "update").isNotNull();
		TunedAssertionCache cache = update.cache();
		Path folder = folder(testId, cache.assertionId());
		Optional<TunedAssertionCache> held = held(folder, cache);
		if (held.isEmpty())
			TemporaryDirectories.deleteRecursively(folder);
		else
			cache = merge(held.get(), update, resumed);
		Map<String, byte[]> files = TunedAssertionCacheFiles.write(json, cache);
		for (Map.Entry<String, byte[]> file : files.entrySet())
		{
			Path target = folder.resolve(file.getKey());
			if (hasContent(target, file.getValue()))
				continue;
			Files.createDirectories(target.getParent());
			Path temporary = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() +
				TEMPORARY_SUFFIX);
			Files.write(temporary, file.getValue());
			replacer.replace(temporary, target);
		}
		deleteOthers(folder, files.keySet());
	}

	/**
	 * Returns the folder of an assertion.
	 *
	 * @param testId      the identifier of the assertion's prompt test
	 * @param assertionId the identifier of the assertion
	 * @return the folder
	 */
	private Path folder(String testId, String assertionId)
	{
		return root.resolve(testId).resolve(assertionId);
	}

	/**
	 * Returns a file's path in an assertion's folder, in the form that {@link TunedAssertionCacheFiles} reads.
	 *
	 * @param folder the assertion's folder
	 * @param file   the file
	 * @return the path, with {@code /} separators
	 */
	private static String relative(Path folder, Path file)
	{
		return folder.relativize(file).toString().replace('\\', '/');
	}

	/**
	 * Returns the content of each file of an assertion's folder, without the temporary files of a write.
	 *
	 * @param folder the assertion's folder
	 * @return the content of each file, by its path in the folder
	 * @throws IOException if a file cannot be read
	 */
	private static Map<String, byte[]> files(Path folder) throws IOException
	{
		Map<String, byte[]> files = new HashMap<>();
		try (Stream<Path> walk = Files.walk(folder))
		{
			for (Path file : walk.filter(Files::isRegularFile).toList())
			{
				if (!file.getFileName().toString().endsWith(TEMPORARY_SUFFIX))
					files.put(relative(folder, file), Files.readAllBytes(file));
			}
		}
		return files;
	}

	/**
	 * Returns what an assertion's folder holds for the tuning identity of a cache.
	 *
	 * @param folder the assertion's folder
	 * @param cache  the cache
	 * @return empty if the folder is missing, does not follow the format, or holds another identity
	 * @throws IOException if a file cannot be read
	 */
	private Optional<TunedAssertionCache> held(Path folder, TunedAssertionCache cache) throws IOException
	{
		if (!Files.isDirectory(folder))
			return Optional.empty();
		try
		{
			return TunedAssertionCacheFiles.readStored(json, cache.assertionId(), files(folder)).cache().
				filter(held -> held.identity().equals(cache.identity()));
		}
		catch (ScenarioFormatException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Returns what the store holds after a selection's update.
	 *
	 * @param held    what the store holds, of the same tuning identity as the update's cache
	 * @param update  the update
	 * @param resumed whether the selection resumes a stopped one
	 * @return the cache
	 */
	private static TunedAssertionCache merge(TunedAssertionCache held, TunedAssertionCacheSink.Update update,
		boolean resumed)
	{
		TunedAssertionCache own = update.cache();
		List<EvaluatorTrial> trials = new ArrayList<>(own.trials());
		Map<TrialContent, String> ids = new HashMap<>();
		Set<String> taken = new HashSet<>();
		for (EvaluatorTrial trial : own.trials())
		{
			ids.put(TrialContent.of(trial), trial.id());
			taken.add(trial.id());
		}
		Set<TrialContent> removed = new HashSet<>();
		for (EvaluatorTrial trial : update.removedTrials())
			removed.add(TrialContent.of(trial));
		// The identifier that each of the store's trials has from here on
		Map<String, String> renamed = new HashMap<>();
		for (EvaluatorTrial trial : held.trials())
		{
			TrialContent content = TrialContent.of(trial);
			String id = ids.get(content);
			if (id == null)
			{
				if (removed.contains(content))
					continue;
				id = trial.id();
				for (int number = 2; !taken.add(id); ++number)
					id = trial.id() + "-" + number;
				ids.put(content, id);
				trials.add(trial.withId(id));
			}
			renamed.put(trial.id(), id);
		}
		Map<CacheEntry.Pair, CacheEntry> entries = new LinkedHashMap<>();
		for (CacheEntry entry : held.entries())
		{
			if (!update.changed().contains(entry.pair()) && !update.prunes().test(entry))
				entries.put(entry.pair(), withTrialIds(entry, renamed));
		}
		for (CacheEntry entry : own.entries())
		{
			CacheEntry stored = entries.get(entry.pair());
			boolean takes;
			if (update.changed().contains(entry.pair()))
				takes = true;
			else if (stored == null)
				takes = !resumed;
			else
				takes = entry.lastUse().isAfter(stored.lastUse());
			if (takes)
				entries.put(entry.pair(), entry);
		}
		List<CacheEntry> kept = new ArrayList<>(entries.values());
		kept.sort(Comparator.comparing(CacheEntry::lastUse).reversed());
		return new TunedAssertionCache(own.assertionId(), own.identity(), trials,
			kept.subList(0, Math.min(kept.size(), TunedAssertionCache.MAXIMUM_ENTRIES)));
	}

	/**
	 * Returns an entry of the store that names its trials by the identifiers that they have after a merge.
	 *
	 * @param entry   the entry
	 * @param renamed the identifier of each trial that the store keeps, by the identifier that the store gave it
	 * @return the entry, without the trials that the store no longer holds
	 */
	private static CacheEntry withTrialIds(CacheEntry entry, Map<String, String> renamed)
	{
		List<String> ids = entry.trialIds().stream().map(renamed::get).filter(Objects::nonNull).toList();
		return new CacheEntry(entry.harness(), entry.model(), entry.effort(), entry.text(), entry.alteredTexts(),
			entry.check(), entry.firstRoundDisagreements(), entry.agreed(), ids, entry.lastUse(), entry.evaluatorVersion(),
			entry.storyForm());
	}

	/**
	 * Indicates whether a file already holds the content.
	 *
	 * @param file    the file
	 * @param content the content
	 * @return {@code true} if the file exists and holds exactly {@code content}
	 * @throws IOException if the file cannot be read
	 */
	private static boolean hasContent(Path file, byte[] content) throws IOException
	{
		return Files.isRegularFile(file) && Arrays.equals(Files.readAllBytes(file), content);
	}

	/**
	 * Deletes the files of an assertion's folder that its cache no longer holds. A temporary file is not deleted: a
	 * writer that was cut off leaves it, and a reader skips it.
	 *
	 * @param folder the assertion's folder
	 * @param kept   the paths of the files that the cache holds
	 * @throws IOException if a file cannot be deleted
	 */
	private static void deleteOthers(Path folder, Set<String> kept) throws IOException
	{
		List<Path> files;
		try (Stream<Path> walk = Files.walk(folder))
		{
			files = walk.filter(Files::isRegularFile).toList();
		}
		for (Path file : files)
		{
			if (!file.getFileName().toString().endsWith(TEMPORARY_SUFFIX) && !kept.contains(relative(folder, file)))
				Files.delete(file);
		}
	}

	/**
	 * What makes two assertion tuning trials the same trial: what an evaluator reads and what kind of trial it is. Their
	 * identifiers, expected verdicts and intents may differ.
	 *
	 * @param testCase       the number of the test case
	 * @param trialClass     the trial's class
	 * @param kind           the trial's kind
	 * @param responses      the responses
	 * @param story          the story, or {@code null} if the trial has none
	 * @param projectChanges the changes of the project, or {@code null} if the trial has no story
	 */
	private record TrialContent(int testCase, String trialClass, EvaluatorTrial.Kind kind, List<List<String>> responses,
		TrialStory story, List<EvaluatorTrial.ProjectChange> projectChanges)
	{
		/**
		 * Returns the content of a trial.
		 *
		 * @param trial the trial
		 * @return the content
		 */
		static TrialContent of(EvaluatorTrial trial)
		{
			return new TrialContent(trial.testCase(), trial.trialClass(), trial.kind(), trial.responses(), trial.story(),
				trial.projectChanges());
		}
	}
}
