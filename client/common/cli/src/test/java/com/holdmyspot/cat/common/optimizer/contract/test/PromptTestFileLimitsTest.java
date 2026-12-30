package com.holdmyspot.cat.common.optimizer.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.secrets.WorkspaceReadBudgetSecrets;
import com.holdmyspot.cat.common.test.SparseFiles;

import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Tests the limits on the files that reading a prompt test's directory reads, besides its workspace.
 */
public final class PromptTestFileLimitsTest
{
	/**
	 * The most bytes that reading a prompt test accepts in one file, or in the files of one folder.
	 */
	private static final int DEFAULT_BYTE_LIMIT = 256 * 1024 * 1024;
	/**
	 * The most files, directories and links that reading a prompt test accepts in one folder.
	 */
	private static final int DEFAULT_ENTRY_LIMIT = 100_000;
	/**
	 * A byte limit that the tests reach with little data.
	 */
	private static final int SMALL_BYTE_LIMIT = 1024;
	/**
	 * A scenario whose turn uses its one variable, {@code notes}.
	 */
	private static final String SCENARIO = """
		## Variables

		- **notes**: The notes text

		## Scenario

		Summarize {{notes}}.

		## Assertions

		### answer_given

		- **kind**: guard
		- **description**: The reply summarizes the notes.
		""";
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test fixture.
	 */
	public PromptTestFileLimitsTest()
	{
	}

	/**
	 * Verifies that a scenario file of exactly the byte limit is read.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void acceptsScenarioFileAtByteLimit() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup, SMALL_BYTE_LIMIT);

			PromptTestFiles files = read(project, budget(DEFAULT_ENTRY_LIMIT, SMALL_BYTE_LIMIT));

			requireThat(files.scenario().assertions(), "assertions").size().isEqualTo(1);
		}
	}

	/**
	 * Verifies that a scenario file of one byte more than the limit is refused with its path and the limit.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test(expectedExceptions = WorkspaceLimitException.class, expectedExceptionsMessageRegExp =
		"test/scenario\\.md: this file holds more than 1024 bytes, the limit\\..*")
	public void refusesScenarioFileAboveByteLimit() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup, SMALL_BYTE_LIMIT + 1);

			read(project, budget(DEFAULT_ENTRY_LIMIT, SMALL_BYTE_LIMIT));
		}
	}

	/**
	 * Verifies that reading without a budget of the caller's refuses a scenario file above the workspace's byte limit.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test(expectedExceptions = WorkspaceLimitException.class, expectedExceptionsMessageRegExp =
		"test/scenario\\.md: this file holds more than 268435456 bytes, the limit\\..*")
	public void refusesScenarioFileAboveDefaultByteLimit() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "file-limits"));
			Path directory = Files.createDirectory(project.resolve("test"));
			SparseFiles.create(directory.resolve(PromptTestFiles.SCENARIO), DEFAULT_BYTE_LIMIT + 1L);

			PromptTestFiles.readScenario(project, project, directory);
		}
	}

	/**
	 * Verifies that an examples folder of exactly the entry limit, counting its directories, is read.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void acceptsExamplesFolderAtEntryLimit() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup, SCENARIO.length());
			Path examples = examples(project);
			Files.writeString(examples.resolve("first.md"), "first", UTF_8);
			Files.createDirectory(examples.resolve("more"));
			Files.writeString(examples.resolve("more/second.md"), "second", UTF_8);

			PromptTestFiles files = read(project, budget(3, SMALL_BYTE_LIMIT));

			requireThat(files.exampleSources().keySet(), "examples").
				containsExactly(List.of("first.md", "more/second.md"));
		}
	}

	/**
	 * Verifies that an examples folder of one entry more than the limit is refused with its path and the limit.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test(expectedExceptions = WorkspaceLimitException.class, expectedExceptionsMessageRegExp =
		"test/examples: this folder holds more than 3 files, directories and symbolic links, the limit\\..*")
	public void refusesExamplesFolderAboveEntryLimit() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup, SCENARIO.length());
			Path examples = examples(project);
			Files.writeString(examples.resolve("first.md"), "first", UTF_8);
			Files.createDirectory(examples.resolve("more"));
			Files.writeString(examples.resolve("more/second.md"), "second", UTF_8);
			Files.writeString(examples.resolve("third.md"), "third", UTF_8);

			read(project, budget(3, SMALL_BYTE_LIMIT));
		}
	}

	/**
	 * Verifies that an examples folder whose files hold exactly the byte limit in all is read.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void acceptsExamplesFolderAtByteLimit() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup, SCENARIO.length());
			Path examples = examples(project);
			Files.write(examples.resolve("first.md"), new byte[SMALL_BYTE_LIMIT / 2]);
			Files.write(examples.resolve("second.md"), new byte[SMALL_BYTE_LIMIT / 2]);

			PromptTestFiles files = read(project, budget(DEFAULT_ENTRY_LIMIT, SMALL_BYTE_LIMIT));

			requireThat(files.exampleSources().keySet(), "examples").
				containsExactly(List.of("first.md", "second.md"));
		}
	}

	/**
	 * Verifies that an examples folder whose files hold one byte more than the limit in all is refused with its path
	 * and the limit, although each file is below the limit.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test(expectedExceptions = WorkspaceLimitException.class, expectedExceptionsMessageRegExp =
		"test/examples: the files in this folder hold more than 1024 bytes, the limit\\..*")
	public void refusesExamplesFolderAboveByteLimit() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup, SCENARIO.length());
			Path examples = examples(project);
			Files.write(examples.resolve("first.md"), new byte[SMALL_BYTE_LIMIT / 2]);
			Files.write(examples.resolve("second.md"), new byte[SMALL_BYTE_LIMIT / 2 + 1]);

			read(project, budget(DEFAULT_ENTRY_LIMIT, SMALL_BYTE_LIMIT));
		}
	}

	/**
	 * Verifies that an examples file above the workspace's byte limit is refused with its path and the limit.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test(expectedExceptions = WorkspaceLimitException.class, expectedExceptionsMessageRegExp =
		"test/examples\\.json: this file holds more than 268435456 bytes, the limit\\..*")
	public void refusesExamplesFileAboveByteLimit() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup, SCENARIO.length());
			Path directory = project.resolve("test");
			SparseFiles.create(directory.resolve("examples.json"), DEFAULT_BYTE_LIMIT + 1L);

			PromptTestFiles.listedExampleDirectories(json, project, directory);
		}
	}

	/**
	 * Returns a project whose directory {@code test} holds a scenario of a size.
	 *
	 * @param jvm          supplies the temporary directory
	 * @param cleanup      removes the project
	 * @param scenarioSize the bytes of the scenario file, at least the length of {@link #SCENARIO}
	 * @return the project
	 * @throws IOException if a file cannot be written
	 */
	private static Path project(TestJvmScope jvm, TemporaryDirectories cleanup, int scenarioSize) throws IOException
	{
		Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "file-limits"));
		Path directory = Files.createDirectory(project.resolve("test"));
		Files.writeString(directory.resolve(PromptTestFiles.SCENARIO),
			SCENARIO + "\n".repeat(scenarioSize - SCENARIO.length()), UTF_8);
		return project;
	}

	/**
	 * Creates the examples folder of a project's prompt test.
	 *
	 * @param project the project
	 * @return the folder
	 * @throws IOException if the folder cannot be created
	 */
	private static Path examples(Path project) throws IOException
	{
		return Files.createDirectory(project.resolve("test").resolve(PromptTestFiles.EXAMPLES));
	}

	/**
	 * Returns a budget with limits below the usual ones.
	 *
	 * @param maximumEntries the entry limit
	 * @param maximumBytes   the byte limit
	 * @return the budget
	 */
	private static WorkspaceReadBudget budget(int maximumEntries, int maximumBytes)
	{
		return WorkspaceReadBudgetSecrets.getWorkspaceReadBudgetAccess().newBudget(maximumEntries, maximumBytes);
	}

	/**
	 * Reads the prompt test of a project.
	 *
	 * @param project the project
	 * @param budget  the limits of the read
	 * @return the prompt test's files
	 * @throws IOException             if a file cannot be read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	private static PromptTestFiles read(Path project, WorkspaceReadBudget budget)
		throws IOException, ScenarioFormatException
	{
		return PromptTestFiles.readScenario(project, project, project, project.resolve("test"), budget);
	}
}
