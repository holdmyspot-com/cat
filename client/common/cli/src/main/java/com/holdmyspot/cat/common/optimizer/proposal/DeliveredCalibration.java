package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/**
 * The tuned-assertion caches that an earlier campaign delivered in the project, in the {@value
 * TunedAssertionCacheFiles#FOLDER} folder beside each scenario.
 * <p>
 * A campaign that has no cache of its own for an assertion starts from the delivered one, so that it does not tune the
 * assertion again.
 */
@FunctionalInterface
public interface DeliveredCalibration
{
	/**
	 * Returns the calibration of a project that delivered none.
	 *
	 * @return a source that never holds a cache
	 */
	static DeliveredCalibration none()
	{
		return (_, _) -> Optional.empty();
	}

	/**
	 * Returns the calibration that the project's working tree holds now.
	 *
	 * @param json           the JSON mapper
	 * @param root           the project's root
	 * @param testDirectories the directory of each prompt test's scenario, relative to {@code root}, by test identifier
	 * @return the source
	 * @throws NullPointerException if an argument is null
	 */
	static DeliveredCalibration ofProject(JsonMapper json, Path root, Map<String, Path> testDirectories)
	{
		requireThat(json, "json").isNotNull();
		requireThat(root, "root").isNotNull();
		requireThat(testDirectories, "testDirectories").isNotNull();
		Map<String, Path> directories = Map.copyOf(testDirectories);
		return (testId, assertionId) ->
		{
			Path directory = directories.get(testId);
			if (directory == null)
				return Optional.empty();
			Path folder = root.resolve(directory.toString()).resolve(TunedAssertionCacheFiles.FOLDER).
				resolve(assertionId);
			if (!Files.isDirectory(folder))
				return Optional.empty();
			return TunedAssertionCacheFiles.readStoredFolder(json, assertionId, folder).cache();
		};
	}

	/**
	 * Returns the cache that the project delivered for an assertion.
	 *
	 * @param testId      the identifier of the assertion's test
	 * @param assertionId the identifier of the assertion
	 * @return empty if the project holds no cache for the assertion
	 * @throws NullPointerException if an argument is null
	 * @throws IOException          if the assertion's folder cannot be read or does not follow the format
	 */
	Optional<TunedAssertionCache> read(String testId, String assertionId) throws IOException;
}
