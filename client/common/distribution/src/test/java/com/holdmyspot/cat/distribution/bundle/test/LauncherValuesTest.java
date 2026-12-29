package com.holdmyspot.cat.distribution.bundle.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.LauncherArgumentFile;
import com.holdmyspot.cat.common.runner.PluginDirectory;
import com.holdmyspot.cat.common.runner.StartupCache;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.testng.annotations.Test;

/**
 * Tests the values that the launcher templates share, which the Bats tests read from the same file.
 */
public final class LauncherValuesTest
{
	/**
	 * The file that holds the shared values.
	 */
	private static final Path VALUES = Path.of(
		"src/main/resources/com/holdmyspot/cat/distribution/bundle/launcher-values.txt");

	/** Creates a test instance. */
	public LauncherValuesTest()
	{
	}

	/**
	 * Verifies that the paths in the shared values are the ones that the plugin's runtime uses to find its startup
	 * cache, Java runtime, modules and argument file.
	 */
	@Test
	public void pathsMatchThePluginLayout() throws IOException
	{
		Map<String, String> values = read();
		requireThat(values.get("CACHE"), "cache").isEqualTo(fromBin(StartupCache.FILE));
		requireThat(values.get("RUNTIME"), "runtime").isEqualTo(fromBin(PluginDirectory.RUNTIME));
		requireThat(values.get("MODULES"), "modules").isEqualTo(fromBin(PluginDirectory.MODULES));
		requireThat(values.get("ARGUMENT_FILE"), "argumentFile").isEqualTo(fromBin(LauncherArgumentFile.PATH));
	}

	/**
	 * Verifies that the option with which the {@code java} wrapper turns the startup cache's log on is the one that the
	 * installer's training passes, quoted for the shells.
	 *
	 * @throws IOException if the values cannot be read
	 */
	@Test
	public void cacheLogOptionMatchesTheTraining() throws IOException
	{
		requireThat(read().get("CACHE_LOG_OPTION"), "cacheLogOption").
			isEqualTo("\"" + StartupCache.LOGGING_OPTION + "\"");
	}

	/**
	 * Returns a path of a plugin relative to the plugin's {@code bin} folder.
	 *
	 * @param path a path of a plugin
	 * @return its path from the plugin's {@code bin} folder, with {@code /} separators
	 */
	private static String fromBin(Path path)
	{
		return PluginDirectory.BIN.relativize(path).toString().replace('\\', '/');
	}

	/**
	 * Reads the file of shared values.
	 *
	 * @return the values, keyed by name
	 * @throws IOException if the file cannot be read
	 */
	private static Map<String, String> read() throws IOException
	{
		Map<String, String> values = new HashMap<>();
		for (String line : Files.readAllLines(VALUES))
		{
			if (line.isBlank() || line.startsWith("#"))
				continue;
			int separator = line.indexOf('=');
			values.put(line.substring(0, separator), line.substring(separator + 1));
		}
		return values;
	}
}
