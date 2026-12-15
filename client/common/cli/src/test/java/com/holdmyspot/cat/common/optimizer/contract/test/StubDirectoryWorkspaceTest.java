package com.holdmyspot.cat.common.optimizer.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.RiskRank;
import com.holdmyspot.cat.common.optimizer.contract.Scenario;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests how a prompt test's stub directory reaches a trial's workspace: the prompt test refuses a stub directory
 * that its workspace files do not hold, a trial's workspace carries the name, and writing the workspace makes the
 * stub programs runnable.
 */
public final class StubDirectoryWorkspaceTest
{
	/**
	 * The test case of every prompt test of this class.
	 */
	private static final TestCase TEST_CASE = new TestCase(Map.of("kind", new TestValue.Text("colors")), "three");
	/**
	 * A stub program, named so that Windows runs it by its extension and every other platform runs it by its mode.
	 */
	private static final WorkspaceFile FIND = new WorkspaceFile("stubs/bin/find.cmd", "exit 0\n");
	/**
	 * A stub program in a directory below the stub directory.
	 */
	private static final WorkspaceFile NESTED = new WorkspaceFile("stubs/bin/more/grep.cmd", "exit 0\n");
	/**
	 * A fixture that is not a stub program.
	 */
	private static final WorkspaceFile NOTES = new WorkspaceFile("docs/notes.md", "Notes\n");

	/**
	 * Creates the test fixture.
	 */
	public StubDirectoryWorkspaceTest()
	{
	}

	/**
	 * Returns a prompt test.
	 *
	 * @param stubDirectory  the stub directory, or empty
	 * @param workspaceFiles the workspace files
	 * @return the prompt test
	 */
	private static PromptTest test(Optional<String> stubDirectory, List<WorkspaceFile> workspaceFiles)
	{
		return new PromptTest("list_colors", new RiskRank(1), List.of("r1"), List.of(), "The user asks for a list.",
			List.of("List three {{kind}}."), Duration.ofMinutes(2), "The answer is a three-item list.", List.of(),
			List.of(new VariableDeclaration("kind", "The kind of item.")), List.of(), List.of(TEST_CASE),
			List.of(ContractFixtures.evaluated("lists_three", AssertionKind.EFFECT, "The answer lists three items.",
				"r1")), List.of(), workspaceFiles, Optional.empty(), stubDirectory);
	}

	/**
	 * Verifies that a trial's workspace carries the stub directory of its prompt test, and that a prompt test
	 * without one gives its trials none.
	 */
	@Test
	public void trialWorkspaceCarriesStubDirectory()
	{
		// Requirement: R-I186
		PromptTest with = test(Optional.of("stubs/bin"), List.of(FIND, NOTES));
		requireThat(TestWorkspace.of(with, TEST_CASE).stubDirectory(), "withStubs").isEqualTo(Optional.of("stubs/bin"));
		requireThat(with.scenario().stubDirectory(), "scenario").isEqualTo(Optional.of("stubs/bin"));

		PromptTest without = test(Optional.empty(), List.of(NOTES));
		requireThat(TestWorkspace.of(without, TEST_CASE).stubDirectory(), "withoutStubs").isEqualTo(Optional.empty());
		requireThat(without.scenario().stubDirectory(), "scenario").isEqualTo(Optional.empty());
		requireThat(TestWorkspace.NONE.stubDirectory(), "none").isEqualTo(Optional.empty());
	}

	/**
	 * Verifies that a prompt test refuses a stub directory that none of its workspace files lies in, whether the
	 * directory is missing or is a file, and a stub directory that leaves the workspace.
	 */
	@Test
	public void refusesStubDirectoryWithoutFiles()
	{
		// Requirement: R-I186
		IllegalArgumentException missing = expectThrows(IllegalArgumentException.class,
			() -> test(Optional.of("stubs/other"), List.of(FIND, NOTES)));
		requireThat(missing.getMessage(), "missing").contains("stubs/other").contains("holds no file");
		IllegalArgumentException file = expectThrows(IllegalArgumentException.class,
			() -> test(Optional.of("docs/notes.md"), List.of(FIND, NOTES)));
		requireThat(file.getMessage(), "file").contains("docs/notes.md").contains("not a directory");
		IllegalArgumentException escaping = expectThrows(IllegalArgumentException.class,
			() -> test(Optional.of("../stubs/bin"), List.of(FIND, NOTES)));
		requireThat(escaping.getMessage(), "escaping").contains("'..'");
	}

	/**
	 * Verifies that writing the workspace makes the files of the stub directory runnable, including those in its
	 * subdirectories, and leaves the other files as they were. The mode is read the way the platform decides what it
	 * runs: its permissions where the file system has them, and the file's extension on Windows.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void writeMakesStubProgramsRunnable() throws IOException
	{
		// Requirement: R-I186
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path workspace = cleanup.add(Files.createTempDirectory("stub-workspace-"));
			TestWorkspace.of(test(Optional.of("stubs/bin"), List.of(FIND, NESTED, NOTES)), TEST_CASE).write(workspace);

			requireThat(PortableFiles.mode(workspace.resolve("stubs/bin/find.cmd")), "find").
				contains(PosixFilePermission.OWNER_EXECUTE);
			requireThat(PortableFiles.mode(workspace.resolve("stubs/bin/more/grep.cmd")), "nested").
				contains(PosixFilePermission.OWNER_EXECUTE);
			requireThat(PortableFiles.mode(workspace.resolve("docs/notes.md")), "notes").
				doesNotContain(PosixFilePermission.OWNER_EXECUTE);
		}
	}

	/**
	 * Verifies that a workspace without a stub directory is written without making any file runnable.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void writeKeepsFilesWithoutStubDirectory() throws IOException
	{
		// Requirement: R-I186
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path workspace = cleanup.add(Files.createTempDirectory("stub-workspace-"));
			TestWorkspace.of(test(Optional.empty(), List.of(NOTES)), TEST_CASE).write(workspace);

			requireThat(PortableFiles.mode(workspace.resolve("docs/notes.md")), "notes").
				doesNotContain(PosixFilePermission.OWNER_EXECUTE);
		}
	}

	/**
	 * Verifies that the scenario of a prompt test with a stub directory reads back as the same prompt test's
	 * scenario.
	 *
	 * @throws ScenarioFormatException if the rendered scenario is refused
	 */
	@Test
	public void scenarioRendersStubDirectory() throws ScenarioFormatException
	{
		// Requirement: R-I186
		Scenario scenario = test(Optional.of("stubs/bin"), List.of(FIND, NOTES)).scenario();
		requireThat(Scenario.parse(scenario.render()).stubDirectory(), "readBack").isEqualTo(Optional.of("stubs/bin"));
	}
}
