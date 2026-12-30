package com.holdmyspot.cat.common.optimizer.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspaces;

import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that a prompt test's workspace with very large names, values or content is handled within fixed bounds.
 */
public final class WorkspaceLimitsTest
{
	/**
	 * A scenario whose turn and assertion use its one variable, {@code notes}.
	 */
	private static final String SCENARIO = """
		## Variables

		- **notes**: The notes text

		## Scenario

		Summarize {{notes}}.

		## Assertions

		### answer_given

		- **kind**: guard
		- **description**: The reply states {{expected_outcome}}.
		""";
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test fixture.
	 */
	public WorkspaceLimitsTest()
	{
	}

	/**
	 * Verifies that a workspace file which holds a placeholder name of about 1 MB, made of many words, is copied with
	 * the long name kept as text, whether or not the placeholder is closed.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void copiesPlaceholderNameOfManyWords() throws IOException, ScenarioFormatException
	{
		String name = "a_bb_".repeat(200_000) + "a";
		String content = "{{" + name + "}}\n{{notes}}\n{{" + name + "\n";

		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = promptTest(cleanup, "notes.txt", content);
			Path workspace = temporaryDirectory(cleanup);

			TestWorkspaces.copy(read(directory), testCase("release"), workspace);

			requireThat(Files.readString(workspace.resolve("notes.txt"), UTF_8), "copied").
				isEqualTo("{{" + name + "}}\nrelease\n{{" + name + "\n");
		}
	}

	/**
	 * Returns a new directory.
	 *
	 * @param cleanup removes the directory
	 * @return the directory
	 * @throws IOException if the directory cannot be created
	 */
	private static Path temporaryDirectory(TemporaryDirectories cleanup) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			return cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "workspace-limits"));
		}
	}

	/**
	 * Creates a prompt test directory with one workspace file.
	 *
	 * @param cleanup removes the directory
	 * @param name    the workspace file's path below {@code workspace/}
	 * @param content the workspace file's content
	 * @return the prompt test directory
	 * @throws IOException if the directory cannot be written
	 */
	private static Path promptTest(TemporaryDirectories cleanup, String name, String content) throws IOException
	{
		Path directory = temporaryDirectory(cleanup);
		Files.writeString(directory.resolve(PromptTestFiles.SCENARIO), SCENARIO);
		Path file = directory.resolve("workspace").resolve(name);
		Files.createDirectories(file.getParent());
		Files.writeString(file, content);
		return directory;
	}

	/**
	 * Reads a prompt test directory that is its own test root.
	 *
	 * @param directory the prompt test directory
	 * @return the prompt test's files
	 * @throws IOException             if a file cannot be read
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	private PromptTestFiles read(Path directory) throws IOException, ScenarioFormatException
	{
		return PromptTestFiles.read(json, directory, directory, directory);
	}

	/**
	 * Returns a test case.
	 *
	 * @param notes the value of {@code notes}
	 * @return the test case
	 */
	private static TestCase testCase(String notes)
	{
		return new TestCase(Map.of("notes", new TestValue.Text(notes)), "published");
	}
}
