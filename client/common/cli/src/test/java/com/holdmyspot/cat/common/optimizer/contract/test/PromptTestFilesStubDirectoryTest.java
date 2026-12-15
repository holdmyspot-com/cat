package com.holdmyspot.cat.common.optimizer.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests that loading a prompt test checks the stub directory that its {@code scenario.md} names against the files of
 * its {@code workspace} directory.
 */
public final class PromptTestFilesStubDirectoryTest
{
	/**
	 * Creates the test fixture.
	 */
	public PromptTestFilesStubDirectoryTest()
	{
	}

	/**
	 * Returns a scenario that names a stub directory.
	 *
	 * @param environment the {@code ## Environment} section, or an empty string
	 * @return the scenario's content
	 */
	private static String scenario(String environment)
	{
		return """
			## Variables

			- **day**: The day in the question

			## Scenario

			When does River arrive on {{day}}?

			""" + environment + """
			## Assertions

			### arrival

			- **kind**: guard
			- **description**: The reply states {{expected_outcome}}.
			""";
	}

	/**
	 * Writes a prompt test.
	 *
	 * @param parent      the directory that receives the prompt test's directory
	 * @param environment the {@code ## Environment} section, or an empty string
	 * @return the prompt test's directory
	 * @throws IOException if a file cannot be written
	 */
	private static Path promptTest(Path parent, String environment) throws IOException
	{
		Path directory = Files.createTempDirectory(parent, "p");
		Files.writeString(directory.resolve(PromptTestFiles.SCENARIO), scenario(environment));
		return directory;
	}

	/**
	 * Returns an {@code ## Environment} section.
	 *
	 * @param value the stub directory
	 * @return the section
	 */
	private static String environment(String value)
	{
		return "## Environment\n\n- **stub_directory**: " + value + "\n\n";
	}

	/**
	 * Verifies that a stub directory of the workspace is read with the scenario, whether the directory is hidden or
	 * holds the stub programs in a subdirectory.
	 *
	 * @throws IOException             if the fixture cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void readsStubDirectoryOfWorkspace() throws IOException, ScenarioFormatException
	{
		// Requirement: R-I186
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(Files.createTempDirectory("stub-prompt-test-"));
			Path directory = promptTest(parent, environment(".stubs/bin"));
			Path stubs = Files.createDirectories(directory.resolve(PromptTestFiles.WORKSPACE).resolve(".stubs/bin"));
			Files.writeString(stubs.resolve("find"), "#!/bin/sh\nexit 0\n");

			PromptTestFiles files = PromptTestFiles.readScenario(parent, parent, directory);
			requireThat(files.scenario().stubDirectory(), "stubDirectory").isEqualTo(Optional.of(".stubs/bin"));
			requireThat(files.workspaceFiles().stream().map(PromptTestFiles.WorkspaceEntry::path).toList(),
				"paths").isEqualTo(List.of(".stubs/bin/find"));
		}
	}

	/**
	 * Verifies that a prompt test without an environment loads as before, with no stub directory.
	 *
	 * @throws IOException             if the fixture cannot be written or read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void readsPromptTestWithoutEnvironment() throws IOException, ScenarioFormatException
	{
		// Requirement: R-I186
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(Files.createTempDirectory("stub-prompt-test-"));
			Path directory = promptTest(parent, "");

			requireThat(PromptTestFiles.readScenario(parent, parent, directory).scenario().stubDirectory(),
				"stubDirectory").isEqualTo(Optional.empty());
		}
	}

	/**
	 * Verifies that a stub directory that the workspace lacks is refused with the scenario's path and the directory.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesMissingStubDirectory() throws IOException
	{
		// Requirement: R-I186
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(Files.createTempDirectory("stub-prompt-test-"));
			Path directory = promptTest(parent, environment("stubs"));
			Files.createDirectories(directory.resolve(PromptTestFiles.WORKSPACE).resolve("other"));
			Files.writeString(directory.resolve(PromptTestFiles.WORKSPACE).resolve("other/file"), "x");

			ScenarioFormatException refused = expectThrows(ScenarioFormatException.class,
				() -> PromptTestFiles.readScenario(parent, parent, directory));
			requireThat(refused.getMessage(), "refusal").contains(PromptTestFiles.SCENARIO).contains("stub_directory").
				contains("stubs").contains("holds no file");
		}
	}

	/**
	 * Verifies that a stub directory that names a file of the workspace, and an empty directory, are refused.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesFileAndEmptyDirectory() throws IOException
	{
		// Requirement: R-I186
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(Files.createTempDirectory("stub-prompt-test-"));
			Path file = promptTest(parent, environment("stubs"));
			Files.createDirectories(file.resolve(PromptTestFiles.WORKSPACE));
			Files.writeString(file.resolve(PromptTestFiles.WORKSPACE).resolve("stubs"), "x");
			ScenarioFormatException refusedFile = expectThrows(ScenarioFormatException.class,
				() -> PromptTestFiles.readScenario(parent, parent, file));
			requireThat(refusedFile.getMessage(), "file").contains("stubs").contains("not a directory");

			Path empty = promptTest(parent, environment("stubs"));
			Files.createDirectories(empty.resolve(PromptTestFiles.WORKSPACE).resolve("stubs"));
			ScenarioFormatException refusedEmpty = expectThrows(ScenarioFormatException.class,
				() -> PromptTestFiles.readScenario(parent, parent, empty));
			requireThat(refusedEmpty.getMessage(), "empty").contains("stubs").contains("holds no file");
		}
	}

	/**
	 * Verifies that a path that leaves the workspace is refused when the prompt test loads.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesStubDirectoryOutsideWorkspace() throws IOException
	{
		// Requirement: R-I186
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path parent = cleanup.add(Files.createTempDirectory("stub-prompt-test-"));
			Path directory = promptTest(parent, environment("../stubs"));
			Files.createDirectories(directory.resolve("stubs"));
			Files.writeString(directory.resolve("stubs/find"), "x");

			ScenarioFormatException refused = expectThrows(ScenarioFormatException.class,
				() -> PromptTestFiles.readScenario(parent, parent, directory));
			requireThat(refused.getMessage(), "refusal").contains(PromptTestFiles.SCENARIO).contains("'..'");
		}
	}
}
