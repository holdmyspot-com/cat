package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
 * A write replaces the files of one assertion with the files of its cache. Each file is replaced whole: a temporary
 * file in the file's folder takes the new content, and a rename replaces the file, so that a reader never sees half of
 * a file. A file whose content is unchanged is not written. A store that holds another tuning identity for the
 * assertion, or a file that cannot be read, is emptied before the write, so that an entry never meets trials of
 * another identity.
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
		Map<String, byte[]> files = new HashMap<>();
		try (Stream<Path> walk = Files.walk(folder))
		{
			for (Path file : walk.filter(Files::isRegularFile).toList())
			{
				if (!file.getFileName().toString().endsWith(TEMPORARY_SUFFIX))
					files.put(relative(folder, file), Files.readAllBytes(file));
			}
		}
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
	 * Replaces what the store holds for an assertion with a cache.
	 *
	 * @param testId the identifier of the assertion's prompt test
	 * @param cache  the assertion's cache
	 * @throws NullPointerException if an argument is null
	 * @throws IOException          if a file cannot be written
	 */
	public void write(String testId, TunedAssertionCache cache) throws IOException
	{
		requireThat(testId, "testId").isNotBlank();
		requireThat(cache, "cache").isNotNull();
		Path folder = folder(testId, cache.assertionId());
		Map<String, byte[]> files = TunedAssertionCacheFiles.write(json, cache);
		if (Files.exists(folder) && !holdsIdentityOf(folder, cache))
			TemporaryDirectories.deleteRecursively(folder);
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
	 * Indicates whether the folder's tuning file holds the tuning identity of a cache.
	 *
	 * @param folder the assertion's folder
	 * @param cache  the cache
	 * @return {@code false} if the file is missing, does not follow the format, or holds another identity
	 * @throws IOException if the file cannot be read for another reason
	 */
	private boolean holdsIdentityOf(Path folder, TunedAssertionCache cache) throws IOException
	{
		byte[] tuning;
		try
		{
			tuning = Files.readAllBytes(folder.resolve(TunedAssertionCacheFiles.TUNING));
		}
		catch (NoSuchFileException _)
		{
			return false;
		}
		try
		{
			return TunedAssertionCacheFiles.read(json, cache.assertionId(),
				Map.of(TunedAssertionCacheFiles.TUNING, tuning)).identity().equals(cache.identity());
		}
		catch (ScenarioFormatException _)
		{
			return false;
		}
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
}
