package com.holdmyspot.cat.common.fakes.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.git.Git;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Verifies that {@link GitWorkTrees} turns off the maintenance that Git starts on its own in the background, such as
 * after a commit, which would otherwise change a repository's files while a test compares or deletes them.
 */
public final class GitWorkTreesTest
{
	/**
	 * Creates the test.
	 */
	public GitWorkTreesTest()
	{
	}

	/**
	 * Verifies that the configuration of a repository that {@link GitWorkTrees#create} makes turns maintenance off.
	 *
	 * @throws IOException if the repository cannot be created or read
	 */
	@Test
	public void createdRepositoryTurnsOffMaintenance() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-work-trees-"));

			GitWorkTrees.create(project);

			requireMaintenanceOff(project);
		}
	}

	/**
	 * Verifies that the configuration of a repository that {@link GitWorkTrees#recordFiles} makes turns maintenance
	 * off.
	 *
	 * @throws IOException if the repository cannot be created or read
	 */
	@Test
	public void recordingRepositoryTurnsOffMaintenance() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-work-trees-"));
			Files.writeString(project.resolve("file.txt"), "content\n", UTF_8);

			GitWorkTrees.recordFiles(project);

			requireMaintenanceOff(project);
		}
	}

	/**
	 * Verifies that the configuration of a work tree that {@link GitWorkTrees#ignoring} makes turns maintenance off.
	 *
	 * @throws IOException if the work tree cannot be created or read
	 */
	@Test
	public void ignoringWorkTreeTurnsOffMaintenance() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-work-trees-"));

			GitWorkTrees.ignoring(project);

			requireMaintenanceOff(project);
		}
	}

	/**
	 * Verifies that the configuration of a work tree that {@link GitWorkTrees#notIgnoring} makes turns maintenance
	 * off.
	 *
	 * @throws IOException if the work tree cannot be created or read
	 */
	@Test
	public void notIgnoringWorkTreeTurnsOffMaintenance() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-work-trees-"));

			GitWorkTrees.notIgnoring(project);

			requireMaintenanceOff(project);
		}
	}

	/**
	 * Verifies that the commands of {@link GitWorkTrees#inTestRepository} run with maintenance turned off, also in a
	 * repository whose configuration leaves it on.
	 *
	 * @throws IOException if the repository cannot be created or read
	 */
	@Test
	public void testRepositoryGitTurnsOffMaintenance() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory("cat-work-trees-"));
			new Git(project).run("init", "--quiet");

			List<String> settings = GitWorkTrees.inTestRepository(project).lines("config", "--list");

			requireThat(settings, "settings").contains("maintenance.auto=false").contains("gc.auto=0");
		}
	}

	/**
	 * Requires that a repository's own configuration turns maintenance off, so that no Git command in it starts
	 * maintenance.
	 *
	 * @param project the repository's work tree
	 * @throws IOException if the configuration cannot be read
	 */
	private static void requireMaintenanceOff(Path project) throws IOException
	{
		List<String> settings = GitWorkTrees.inTestRepository(project).lines("config", "--local", "--list");

		requireThat(settings, "settings").contains("maintenance.auto=false").contains("gc.auto=0");
	}
}
