package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.git.Git;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Verifies that {@link TestRepositories} turns off the maintenance that Git starts on its own in the background, such
 * as after a commit, which would otherwise change a repository's files while a test compares or deletes them.
 */
public final class TestRepositoriesTest
{
	/**
	 * Creates the test.
	 */
	public TestRepositoriesTest()
	{
	}

	/**
	 * Verifies that the configuration of a repository that {@link TestRepositories#initialize} makes turns maintenance
	 * off, so that no Git command in it starts maintenance.
	 *
	 * @throws IOException if the repository cannot be created or read
	 */
	@Test
	public void initializedRepositoryTurnsOffMaintenance() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-test-repository-"));
			Path project = Files.createDirectory(root.resolve("project"));

			Git git = TestRepositories.initialize(project, root.resolve("no-excludes"));

			List<String> settings = git.lines("config", "--local", "--list");
			requireThat(settings, "settings").contains("maintenance.auto=false").contains("gc.auto=0");
		}
	}
}
