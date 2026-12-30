package com.holdmyspot.cat.common.optimizer.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.secrets.PromptTestFilesSecrets;
import com.holdmyspot.cat.common.secrets.WorkspaceReadBudgetSecrets;
import com.holdmyspot.cat.common.test.SparseFiles;

import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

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
	/**
	 * A values file with one test case of {@link #SCENARIO}.
	 */
	private static final String VALUES = """
		{"format_version": 2, "test_cases": [{"values": {"notes": "x"}, "expected_outcome": "y"}]}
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
	 * Verifies that an examples file of exactly the byte limit is read.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void acceptsExamplesFileAtByteLimit() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup, SCENARIO.length());
			Files.createDirectory(examples(project).resolve("empty"));
			writePadded(project.resolve("test").resolve("examples.json"), """
				{"format_version": 1, "empty_directories": ["empty"]}
				""", SMALL_BYTE_LIMIT);

			PromptTestFiles files = readWithValues(project, budget(DEFAULT_ENTRY_LIMIT, SMALL_BYTE_LIMIT));

			requireThat(files.exampleDirectories(), "exampleDirectories").containsExactly(List.of("empty"));
		}
	}

	/**
	 * Verifies that a values file of exactly the byte limit is read.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void acceptsValuesFileAtByteLimit() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup, SCENARIO.length());
			writePadded(project.resolve("test").resolve("values.json"), VALUES, SMALL_BYTE_LIMIT);

			PromptTestFiles files = readWithValues(project, budget(DEFAULT_ENTRY_LIMIT, SMALL_BYTE_LIMIT));

			requireThat(files.testCases(), "testCases").size().isEqualTo(1);
		}
	}

	/**
	 * Verifies that a values file of one byte more than the limit is refused with its path and the limit.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test(expectedExceptions = WorkspaceLimitException.class, expectedExceptionsMessageRegExp =
		"test/values\\.json: this file holds more than 1024 bytes, the limit\\..*")
	public void refusesValuesFileAboveByteLimit() throws IOException, ScenarioFormatException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(jvm, cleanup, SCENARIO.length());
			writePadded(project.resolve("test").resolve("values.json"), VALUES, SMALL_BYTE_LIMIT + 1);

			readWithValues(project, budget(DEFAULT_ENTRY_LIMIT, SMALL_BYTE_LIMIT));
		}
	}

	/**
	 * Verifies that reading a folder exactly at both limits returns its files, following a link to a file, whose target
	 * counts at its size, and not a link to a directory.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws WorkspaceLimitException if the folder is refused
	 */
	@Test
	public void readsFolderAtLimits() throws IOException, WorkspaceLimitException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "file-limits"));
			Path folder = Files.createDirectories(root.resolve("test/nested")).getParent();
			Path outside = Files.createDirectory(root.resolve("outside"));
			Files.writeString(outside.resolve("target"), "y".repeat(SMALL_BYTE_LIMIT / 2), UTF_8);
			Files.writeString(folder.resolve("first"), "x".repeat(SMALL_BYTE_LIMIT / 2), UTF_8);
			Files.createSymbolicLink(folder.resolve("nested/linked"), outside.resolve("target"));
			Files.createSymbolicLink(folder.resolve("directory"), outside);

			Map<Path, byte[]> contents = readFolder(folder, budget(4, SMALL_BYTE_LIMIT));

			requireThat(contents.keySet(), "files").
				containsExactly(List.of(Path.of("first"), Path.of("nested/linked")));
			requireThat(new String(contents.get(Path.of("nested/linked")), UTF_8), "linkedContent").
				isEqualTo("y".repeat(SMALL_BYTE_LIMIT / 2));
		}
	}

	/**
	 * Verifies that reading a folder whose files hold one byte more than the limit in all is refused with its path and
	 * the limit.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws WorkspaceLimitException if the folder is refused
	 */
	@Test(expectedExceptions = WorkspaceLimitException.class, expectedExceptionsMessageRegExp =
		"test: the files in this folder hold more than 1024 bytes, the limit\\..*")
	public void refusesFolderAboveByteLimit() throws IOException, WorkspaceLimitException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "file-limits"));
			Files.write(folder.resolve("first"), new byte[SMALL_BYTE_LIMIT / 2]);
			Files.write(folder.resolve("second"), new byte[SMALL_BYTE_LIMIT / 2 + 1]);

			readFolder(folder, budget(DEFAULT_ENTRY_LIMIT, SMALL_BYTE_LIMIT));
		}
	}

	/**
	 * Verifies that reading a folder is refused when only the target of a link to a file takes its files past the byte
	 * limit.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws WorkspaceLimitException if the folder is refused
	 */
	@Test(expectedExceptions = WorkspaceLimitException.class, expectedExceptionsMessageRegExp =
		"test: the files in this folder hold more than 1024 bytes, the limit\\..*")
	public void refusesLinkedFileAboveByteLimit() throws IOException, WorkspaceLimitException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "file-limits"));
			Path folder = Files.createDirectory(root.resolve("test"));
			Path target = Files.write(root.resolve("target"), new byte[SMALL_BYTE_LIMIT / 2 + 1]);
			Files.write(folder.resolve("first"), new byte[SMALL_BYTE_LIMIT / 2]);
			Files.createSymbolicLink(folder.resolve("linked"), target);

			readFolder(folder, budget(DEFAULT_ENTRY_LIMIT, SMALL_BYTE_LIMIT));
		}
	}

	/**
	 * Verifies that reading a folder of one entry more than the limit is refused with its path and the limit.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws WorkspaceLimitException if the folder is refused
	 */
	@Test(expectedExceptions = WorkspaceLimitException.class, expectedExceptionsMessageRegExp =
		"test: this folder holds more than 2 files, directories and symbolic links, the limit\\..*")
	public void refusesFolderAboveEntryLimit() throws IOException, WorkspaceLimitException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "file-limits"));
			Files.createDirectory(folder.resolve("nested"));
			Files.writeString(folder.resolve("first"), "first", UTF_8);
			Files.writeString(folder.resolve("nested/second"), "second", UTF_8);

			readFolder(folder, budget(2, SMALL_BYTE_LIMIT));
		}
	}

	/**
	 * Writes a JSON file of a size, filling it with line breaks after its content.
	 *
	 * @param file    the file
	 * @param content the file's JSON content, in ASCII
	 * @param size    the bytes of the file, at least the length of {@code content}
	 * @throws IOException if the file cannot be written
	 */
	private static void writePadded(Path file, String content, int size) throws IOException
	{
		Files.writeString(file, content + "\n".repeat(size - content.length()), UTF_8);
	}

	/**
	 * Reads the prompt test of a project with its test cases and examples file.
	 *
	 * @param project the project
	 * @param budget  the limits of the read
	 * @return the prompt test's files
	 * @throws IOException             if a file cannot be read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	private PromptTestFiles readWithValues(Path project, WorkspaceReadBudget budget)
		throws IOException, ScenarioFormatException
	{
		return PromptTestFilesSecrets.getPromptTestFilesAccess().read(json, project, project,
			project.resolve("test"), budget);
	}

	/**
	 * Reads the files of a folder, which problems name {@code test}.
	 *
	 * @param folder the folder
	 * @param budget the limits of the read
	 * @return each file's bytes, by its path relative to the folder
	 * @throws IOException             if a file cannot be read
	 * @throws WorkspaceLimitException if the folder exceeds a limit
	 */
	private static Map<Path, byte[]> readFolder(Path folder, WorkspaceReadBudget budget)
		throws IOException, WorkspaceLimitException
	{
		return WorkspaceReadBudgetSecrets.getWorkspaceReadBudgetAccess().readFolderWithinLimits(budget, folder, "test");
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
