package com.holdmyspot.cat.common.optimizer.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.Scenario;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspaces;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;

import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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
			Path directory = writePromptTest(cleanup, "notes.txt", content);
			Path workspace = temporaryDirectory(cleanup);

			TestWorkspaces.copy(read(directory), testCase("release"), workspace);

			requireThat(Files.readString(workspace.resolve("notes.txt"), UTF_8), "copied").
				isEqualTo("{{" + name + "}}\nrelease\n{{" + name + "\n");
		}
	}

	/**
	 * Verifies that a value of 255 characters in a file name is accepted, and a value of 256 characters is reported.
	 */
	@Test
	public void limitsValueUsedInFileName()
	{
		PromptTestFiles files = promptTest(file("{{notes}}"));

		requireThat(files.problems(testCase("x".repeat(255))), "problems").isEmpty();
		requireThat(files.problems(testCase("x".repeat(256))), "problems").
			isEqualTo(List.of(longValue("notes", 256)));
	}

	/**
	 * Verifies that a value of 255 characters in a link target is accepted, and a value of 256 characters is reported.
	 */
	@Test
	public void limitsValueUsedInLinkTarget()
	{
		PromptTestFiles files = promptTest(link("latest", "{{notes}}"));

		requireThat(files.problems(testCase("x".repeat(255))), "problems").isEmpty();
		requireThat(files.problems(testCase("x".repeat(256))), "problems").
			isEqualTo(List.of(longValue("notes", 256)));
	}

	/**
	 * Verifies that an expected outcome of 256 characters that a file name uses is reported.
	 */
	@Test
	public void limitsExpectedOutcomeUsedInFileName()
	{
		PromptTestFiles files = promptTest(file("{{expected_outcome}}"), file("{{notes}}.txt"));
		TestCase testCase = new TestCase(Map.of("notes", new TestValue.Text("release")), "x".repeat(256));

		requireThat(files.problems(testCase), "problems").isEqualTo(List.of(longValue("expected_outcome", 256)));
	}

	/**
	 * Verifies that a value of a million characters is reported without building the paths that would hold it, which
	 * would not fit in one string.
	 */
	@Test
	public void reportsHugeValueWithoutFillingIt()
	{
		String path = "{{notes}}/".repeat(400) + "notes.txt";
		PromptTestFiles files = promptTest(file(path));

		requireThat(files.problems(testCase("x".repeat(6_000_000))), "problems").
			isEqualTo(List.of(longValue("notes", 6_000_000), longPath(path, 2_400_000_409L)));
	}

	/**
	 * Verifies that a file path of 4096 characters after the values are filled in is accepted, and one of 4097 characters
	 * is reported.
	 */
	@Test
	public void limitsFilledFilePath()
	{
		TestCase testCase = testCase("x".repeat(255));
		// 15 values of 255 characters, each followed by '/', then 127 characters, '/' and 128 characters
		String atLimit = "{{notes}}/".repeat(15) + "y".repeat(127) + "/" + "y".repeat(128);
		String aboveLimit = atLimit + "y";

		requireThat(promptTest(file(atLimit)).problems(testCase), "problems").isEmpty();
		requireThat(promptTest(file(aboveLimit)).problems(testCase), "problems").
			isEqualTo(List.of(longPath(aboveLimit, 4097)));
	}

	/**
	 * Verifies that a link target of 4096 characters after the values are filled in is accepted, and one of 4097
	 * characters is reported.
	 */
	@Test
	public void limitsFilledLinkTarget()
	{
		TestCase testCase = testCase("x".repeat(255));
		// "../", then 15 values of 255 characters, each followed by '/', then 127 characters, '/' and 125 characters
		String atLimit = "../" + "{{notes}}/".repeat(15) + "y".repeat(127) + "/" + "y".repeat(125);

		requireThat(promptTest(link("docs/latest", atLimit)).problems(testCase), "problems").isEmpty();
		requireThat(promptTest(link("docs/latest", atLimit + "y")).problems(testCase), "problems").
			isEqualTo(List.of("the target of the link docs/latest has 4097 characters with the test case's values " +
				"filled in, and the limit is 4096; use shorter values"));
	}

	/**
	 * Returns the problem of a value that is too long for a file name or a link target.
	 *
	 * @param name       the value's variable
	 * @param characters the value's length
	 * @return the problem
	 */
	private static String longValue(String name, int characters)
	{
		return "the value of " + name + " appears in a workspace file's name or link target, but it has " + characters +
			" characters, and the limit is 255; use a shorter value";
	}

	/**
	 * Returns the problem of a workspace file whose filled path is too long.
	 *
	 * @param path       the workspace file's path, with its placeholders
	 * @param characters the filled path's length
	 * @return the problem
	 */
	private static String longPath(String path, long characters)
	{
		return "the path of the workspace file " + path + " has " + characters + " characters with the test case's " +
			"values filled in, and the limit is 4096; use shorter values";
	}

	/**
	 * Returns a text workspace file whose content names no variable.
	 *
	 * @param path the workspace file's path
	 * @return the workspace file
	 */
	private static PromptTestFiles.WorkspaceEntry file(String path)
	{
		return new PromptTestFiles.WorkspaceEntry(path, true, Set.of());
	}

	/**
	 * Returns a workspace link.
	 *
	 * @param path   the link's path
	 * @param target the link's target
	 * @return the workspace link
	 */
	private static PromptTestFiles.WorkspaceEntry link(String path, String target)
	{
		return new PromptTestFiles.WorkspaceEntry(path, false, Set.of(), Optional.of(target));
	}

	/**
	 * Returns a prompt test that declares {@code notes}, without reading or writing any file.
	 *
	 * @param entries the workspace files
	 * @return the prompt test's files
	 */
	private static PromptTestFiles promptTest(PromptTestFiles.WorkspaceEntry... entries)
	{
		Scenario scenario = new Scenario(List.of(new VariableDeclaration("notes", "The notes text")),
			List.of("Summarize {{notes}}."),
			List.of(new Assertion("answer_given", AssertionKind.GUARD, null, "The reply states {{expected_outcome}}.")));
		Path directory = Path.of("/project/tests/case").toAbsolutePath();
		Map<String, Path> sources = new HashMap<>();
		for (PromptTestFiles.WorkspaceEntry entry : entries)
			sources.put(entry.path(), directory.resolve("workspace").resolve(entry.path()));
		return new PromptTestFiles(directory.getParent(), directory, scenario, List.of(entries), sources, Map.of(),
			List.of());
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
	 * Writes a prompt test directory with one workspace file.
	 *
	 * @param cleanup removes the directory
	 * @param name    the workspace file's path below {@code workspace/}
	 * @param content the workspace file's content
	 * @return the prompt test directory
	 * @throws IOException if the directory cannot be written
	 */
	private static Path writePromptTest(TemporaryDirectories cleanup, String name, String content) throws IOException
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
