package com.holdmyspot.cat.claude.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.claude.runner.ClaudeRunner;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import com.holdmyspot.cat.common.runner.HarnessRunnerScope;
import com.holdmyspot.cat.common.runner.fakes.test.TestHarnessRunnerScope;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.testng.annotations.Test;

/**
 * Tests that a Claude session's process environment puts the stub directory of its scenario first on the command
 * search path.
 */
public final class ClaudeRunnerStubDirectoryTest
{
	/**
	 * Creates the test fixture.
	 */
	public ClaudeRunnerStubDirectoryTest()
	{
	}

	/**
	 * Returns the process environment of a session.
	 *
	 * @param scope         the runner's services
	 * @param home          the session's isolated home
	 * @param path          the caller's command search path
	 * @param stubDirectory the stub directory, or {@code null}
	 * @return the environment
	 * @throws IOException if the environment cannot be built
	 */
	private static Map<String, String> environment(HarnessRunnerScope scope, Path home, String path, Path stubDirectory)
		throws IOException
	{
		Path settings = Files.writeString(home.resolve("settings.json"), "{}\n");
		Map<String, String> environment = new HashMap<>();
		environment.put("PATH", path);
		return ClaudeRunner.processEnvironment(scope, environment, HarnessDependencyCaches.NONE, settings, home,
			home.resolve(".claude"), null, SourceHomes.keyHelper(home), stubDirectory);
	}

	/**
	 * Verifies that the stub directory comes before every directory of the caller's search path, that the entries that
	 * the caller's path lists and that exist stay in order after it, and that an entry that does not exist is still
	 * dropped.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void putsStubDirectoryFirst() throws IOException
	{
		// Requirement: R-I186
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-claude-stub-"));
			Path stubs = Files.createDirectories(home.resolve("project/stubs"));
			Path tools = Files.createDirectories(home.resolve("tools"));
			Path missing = home.resolve("missing");

			Map<String, String> result = environment(scope, home,
				tools + File.pathSeparator + missing, stubs);

			requireThat(result.get("PATH"), "path").isEqualTo(stubs + File.pathSeparator + tools);
		}
	}

	/**
	 * Verifies that the stub directory is the whole search path when the caller's path lists no directory that exists,
	 * so that the filter of unavailable entries does not drop it.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void keepsStubDirectoryWhenNoOtherEntryExists() throws IOException
	{
		// Requirement: R-I186
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-claude-stub-"));
			Path stubs = Files.createDirectories(home.resolve("project/stubs"));

			requireThat(environment(scope, home, "", stubs).get("PATH"), "emptyPath").isEqualTo(stubs.toString());
			requireThat(environment(scope, home, home.resolve("missing").toString(), stubs).get("PATH"), "missingPath").
				isEqualTo(stubs.toString());
		}
	}

	/**
	 * Verifies that a session without a stub directory has the search path that it had before the option existed.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void leavesPathAloneWithoutStubDirectory() throws IOException
	{
		// Requirement: R-I186
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-claude-stub-"));
			Path tools = Files.createDirectories(home.resolve("tools"));
			Path settings = Files.writeString(home.resolve("settings.json"), "{}\n");
			Map<String, String> environment = new HashMap<>();
			environment.put("PATH", tools + File.pathSeparator + home.resolve("missing"));

			Map<String, String> earlier = ClaudeRunner.processEnvironment(scope, environment,
				HarnessDependencyCaches.NONE, settings, home, null, SourceHomes.keyHelper(home));

			requireThat(environment(scope, home, environment.get("PATH"), null), "withNull").isEqualTo(earlier);
			requireThat(earlier.get("PATH"), "path").isEqualTo(tools.toString());
		}
	}

	/**
	 * Verifies that a stub directory that is not an absolute path is refused, because the session would find the
	 * programs through the working directory of whichever command ran.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesRelativeStubDirectory() throws IOException
	{
		// Requirement: R-I186
		try (HarnessRunnerScope scope = new TestHarnessRunnerScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-claude-stub-"));

			IllegalArgumentException refused = expectThrows(IllegalArgumentException.class,
				() -> environment(scope, home, "", Path.of("stubs")));
			requireThat(refused.getMessage(), "refused").contains("absolute");
		}
	}
}
