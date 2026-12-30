package com.holdmyspot.cat.common.optimizer.contract.test;

import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.RiskRank;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tests the fixture files that a prompt test of a proposal writes into each trial's workspace.
 */
public final class TestWorkspaceTest
{
	/**
	 * The fixture that holds generated log lines and the expected outcome.
	 */
	private static final WorkspaceFile NOTES = new WorkspaceFile("docs/{{notes}}", """
		{{before}}
		Release 4.2 was published on {{expected_outcome}}.
		""");

	/**
	 * Creates the test.
	 */
	public TestWorkspaceTest()
	{
	}

	/**
	 * Returns a prompt test whose turn names {@code notes} and whose fixture holds {@code before}.
	 *
	 * @param turn           the test's only turn
	 * @param workspaceFiles the test's workspace files
	 * @return the prompt test, with one test case from {@link #testCase()}
	 */
	private static PromptTest test(String turn, List<WorkspaceFile> workspaceFiles)
	{
		return new PromptTest("release_date", new RiskRank(1), List.of("r1"), List.of(),
			"The user asks when a release was published.", List.of(turn), Duration.ofMinutes(2),
			"The reply states the publication date.", List.of(),
			List.of(new VariableDeclaration("notes", "The notes file name."),
				new VariableDeclaration("before", "Log lines before the release entry.")), List.of(),
			List.of(testCase()), List.of(ContractFixtures.evaluated("states_date", AssertionKind.EFFECT,
				"The reply states {{expected_outcome}}.", "r1")), List.of(), workspaceFiles);
	}

	/**
	 * Returns a test case whose {@code before} is 3 generated log lines.
	 *
	 * @return the test case
	 */
	private static TestCase testCase()
	{
		Map<String, TestValue> values = new LinkedHashMap<>();
		values.put("notes", new TestValue.Text("release-notes.md"));
		values.put("before", new TestValue.Generated("log_lines", 1, 11, Map.of("count", 3L)));
		return new TestCase(values, "2025-03-04");
	}

	/**
	 * Verifies that each fixture is written at its path with the test case's values, the generated value's output
	 * and the expected outcome in place of the placeholders.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void writesEachFixtureWithTheTestCaseValues() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C21
			PromptTest test = test("When was the release in `docs/{{notes}}` published?", List.of(NOTES));
			TestCase testCase = testCase();
			TestWorkspace testWorkspace = TestWorkspace.of(test, testCase);
			requireThat(List.copyOf(testWorkspace.files().keySet()), "paths").isEqualTo(List.of("docs/release-notes.md"));
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path workspace = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"workspace"));
				testWorkspace.write(workspace);

				StringWriter logs = new StringWriter();
				((TestValue.Generated) testCase.values().get("before")).write(logs);
				requireThat(Files.readString(workspace.resolve("docs/release-notes.md")), "notes").
					isEqualTo(logs + "\nRelease 4.2 was published on 2025-03-04.\n");
			}
		}
	}

	/**
	 * Verifies that a link fixture is written as a link whose target has the test case's values in place of its
	 * placeholders.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void writesLinkFixtureAsLink() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			WorkspaceFile latest = new WorkspaceFile("latest", "docs/{{notes}}", ".cat/tests/release_date/workspace/latest",
				true);
			PromptTest test = test("When was the release in `latest` published?", List.of(NOTES, latest));
			TestWorkspace testWorkspace = TestWorkspace.of(test, testCase());
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path workspace = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"workspace"));
				testWorkspace.write(workspace);

				requireThat(Files.readSymbolicLink(workspace.resolve("latest")), "latest").
					isEqualTo(Path.of("docs/release-notes.md"));
				requireThat(Files.readString(workspace.resolve("latest")), "throughLatest").
					endsWith("Release 4.2 was published on 2025-03-04.\n");
			}
		}
	}

	/**
	 * Verifies that a fixture that is not text is written byte for byte, with the test case's values in its path only,
	 * and that it stays a file that is not text when a peer harness's trial request carries it as JSON.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void writesBinaryFixtureUnchanged() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C21
			byte[] bytes = "{{notes}} \u0000".getBytes(StandardCharsets.UTF_8);
			byte[] logo = Arrays.copyOf(bytes, bytes.length + 2);
			logo[bytes.length] = (byte) 0xFF;
			logo[bytes.length + 1] = (byte) 0xFE;
			WorkspaceFile binary = WorkspaceFile.binary("images/{{notes}}.png", logo,
				".cat/tests/release_date/workspace/images/{{notes}}.png");
			PromptTest test = test("When was the release in `docs/{{notes}}` published?", List.of(NOTES, binary));
			TestWorkspace testWorkspace = TestWorkspace.of(test, testCase());
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path workspace = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "workspace"));
				testWorkspace.write(workspace);

				byte[] written = Files.readAllBytes(workspace.resolve("images/release-notes.md.png"));
				requireThat(Arrays.equals(written, logo), "unchanged").isTrue();
			}

			JsonMapper json = JsonMapper.builder().build();
			JsonNode encoded = json.valueToTree(binary);
			requireThat(encoded.get("binary").asBoolean(), "encodedBinary").isTrue();
			requireThat(json.treeToValue(encoded, WorkspaceFile.class), "decoded").isEqualTo(binary);
		}
	}

	/**
	 * Verifies that a link fixture's target must lie inside the workspace, below its root and outside its Git
	 * directory.
	 */
	@Test
	public void refusesLinkTargetOutsideWorkspace()
	{
		for (String target : List.of("../../notes.md", "../../../notes.md", "/notes.md", "..\\notes.md", "a//b.md",
			"./b.md", "..", "../.git/config"))
		{
			try
			{
				new WorkspaceFile("docs/link.md", target, "", true);
				throw new AssertionError("The link target " + target + " was accepted");
			}
			catch (IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains(target);
			}
		}
	}

	/**
	 * Verifies that a link fixture cannot be executable, because only the file that it leads to has a mode.
	 */
	@Test
	public void refusesExecutableLink()
	{
		IllegalArgumentException refused = expectThrows(IllegalArgumentException.class,
			() -> new WorkspaceFile("latest", "run.sh", "", true, false, true));
		requireThat(refused.getMessage(), "message").contains("latest").contains("executable");
	}

	/**
	 * Verifies that writing refuses a fixture whose path exists already, without replacing it.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesAnExistingPath() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C21
			PromptTest test = test("When was the release in `docs/{{notes}}` published?", List.of(NOTES));
			TestWorkspace testWorkspace = TestWorkspace.of(test, testCase());
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path workspace = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"workspace"));
				Files.createDirectories(workspace.resolve("docs"));
				Files.writeString(workspace.resolve("docs/release-notes.md"), "Project notes");
				try
				{
					testWorkspace.write(workspace);
					throw new AssertionError("A fixture replaced an existing file");
				}
				catch (FileAlreadyExistsException e)
				{
					requireThat(e.getMessage(), "message").contains("release-notes.md");
				}
				requireThat(Files.readString(workspace.resolve("docs/release-notes.md")), "notes").
					isEqualTo("Project notes");
			}
		}
	}

	/**
	 * Verifies that a test without workspace files gives a trial nothing to write.
	 */
	@Test
	public void withoutFixturesWritesNothing()
	{
		// Requirement: R-C21
		PromptTest test = new PromptTest("plain", new RiskRank(1), List.of("r1"), List.of(),
			"The user asks for a list.", List.of("List three {{kind}}."), Duration.ofMinutes(2),
			"The answer is a three-item list.", List.of(),
			List.of(new VariableDeclaration("kind", "The kind of item.")), List.of(),
			List.of(ContractFixtures.plainList("colors")), List.of(ContractFixtures.evaluated("lists_three",
				AssertionKind.EFFECT, "The answer lists three items.", "r1")), List.of(), List.of());
		requireThat(TestWorkspace.of(test, ContractFixtures.plainList("colors")).isEmpty(), "isEmpty").isTrue();
	}

	/**
	 * Verifies that a generated value is refused outside fixture contents, because a turn would carry the whole
	 * generated text.
	 */
	@Test
	public void refusesGeneratedValueInTurn()
	{
		// Requirement: R-C21
		try
		{
			test("Read `docs/{{notes}}`. The log starts with {{before}}.", List.of(NOTES));
			throw new AssertionError("A generated value in a turn was accepted");
		}
		catch (IllegalArgumentException e)
		{
			requireThat(e.getMessage(), "message").contains("before");
		}
	}

	/**
	 * Verifies that a fixture path must stay inside the workspace and outside its Git directory.
	 */
	@Test
	public void refusesPathOutsideWorkspace()
	{
		// Requirement: R-C21
		for (String path : List.of("../notes.md", "docs/../../notes.md", "/notes.md", "docs\\notes.md", "docs//a.md",
			".git/config", ".git"))
		{
			try
			{
				new WorkspaceFile(path, "content");
				throw new AssertionError("The fixture path " + path + " was accepted");
			}
			catch (IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains(path);
			}
		}
	}

	/**
	 * Verifies that a fixture path with a {@code .git} segment in any letter case is refused, at the workspace root and
	 * below a directory.
	 */
	@Test
	public void refusesPathWithGitSegmentInAnyLetterCase()
	{
		for (String path : List.of(".GIT/config", ".Git", "a/.git/x", "a/.Git/x", "a/b/.gIt"))
		{
			try
			{
				new WorkspaceFile(path, "content");
				throw new AssertionError("The fixture path " + path + " was accepted");
			}
			catch (IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains(path);
			}
		}
	}

	/**
	 * Verifies that a link fixture is refused when its target leads to an entry whose path has a {@code .git} segment
	 * in any letter case.
	 */
	@Test
	public void refusesLinkToGitSegmentInAnyLetterCase()
	{
		for (String target : List.of("../.GIT/config", "../.Git", ".git/x", "sub/.Git/x", "../a/.gIT"))
		{
			try
			{
				new WorkspaceFile("docs/link.md", target, "", true);
				throw new AssertionError("The link target " + target + " was accepted");
			}
			catch (IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains(target);
			}
		}
	}

	/**
	 * Verifies that the factory of a file that is not text refuses a path with a {@code .git} segment in another letter
	 * case.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class, expectedExceptionsMessageRegExp = ".*a/\\.Git/x.*")
	public void binaryRefusesGitSegmentInAnyLetterCase()
	{
		WorkspaceFile.binary("a/.Git/x", new byte[]{0}, "");
	}

	/**
	 * Verifies that the factory of a copied file refuses a path with a {@code .git} segment in another letter case.
	 *
	 * @throws IOException if the file to copy cannot be written or read
	 */
	@Test(expectedExceptions = IllegalArgumentException.class, expectedExceptionsMessageRegExp = ".*a/\\.Git/x.*")
	public void copiedRefusesGitSegmentInAnyLetterCase() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path file = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "recorded")).resolve("config");
			Files.writeString(file, "content");
			WorkspaceFile.copied("a/.Git/x", file, "");
		}
	}

	/**
	 * Verifies that names that only start or end with {@code .git} stay accepted, in a fixture path and in a link's
	 * target.
	 */
	@Test
	public void acceptsNamesThatOnlyContainGit()
	{
		for (String path : List.of(".github/workflows/build.yml", ".gitignore", "a/.gitignore", "a/.GitHub",
			"tool.git/config"))
		{
			requireThat(new WorkspaceFile(path, "content").path(), "path").isEqualTo(path);
			requireThat(new WorkspaceFile("latest", path, "", true).content(), "target").isEqualTo(path);
		}
	}

	/**
	 * Verifies that a fixture path is refused when a file system can read one of its names as {@code .git} although it
	 * is spelled another way.
	 */
	@Test
	public void refusesPathSpelledLikeGit()
	{
		for (String path : List.of("a/.git./config", "a/.git.", "a/.git ", "a/GIT~1/x", "a/.g\u200Cit/config"))
		{
			try
			{
				new WorkspaceFile(path, "content");
				throw new AssertionError("The fixture path " + path + " was accepted");
			}
			catch (IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains(path);
			}
		}
	}

	/**
	 * Verifies that a link fixture is refused when a file system can read a name of the entry that it leads to as
	 * {@code .git} although it is spelled another way.
	 */
	@Test
	public void refusesLinkSpelledLikeGit()
	{
		for (String target : List.of("GIT~1/config", "../.git./config", "sub/.g\u200Cit"))
		{
			try
			{
				new WorkspaceFile("docs/link.md", target, "", true);
				throw new AssertionError("The link target " + target + " was accepted");
			}
			catch (IllegalArgumentException e)
			{
				requireThat(e.getMessage(), "message").contains(target);
			}
		}
	}

	/**
	 * Returns fixtures that are accepted with their placeholders in place, each with the text that the test case puts in
	 * them and the path or link target that results, which names Git's directory.
	 *
	 * @return the fixture, the value of {@code part}, the expected outcome and the resulting path or link target
	 */
	@DataProvider
	public Object[][] substitutionsThatNameGit()
	{
		return new Object[][]
		{
			{new WorkspaceFile("a/{{part}}", "content"), ".git", "red", "a/.git"},
			{new WorkspaceFile("a/{{part}}/config", "content"), ".git", "red", "a/.git/config"},
			{new WorkspaceFile("a/.g{{part}}/config", "content"), "it", "red", "a/.git/config"},
			{new WorkspaceFile("a/{{expected_outcome}}/config", "content"), "red", ".git", "a/.git/config"},
			{new WorkspaceFile("docs/link.md", "{{part}}/config", "", true), ".git", "red", ".git/config"},
			{new WorkspaceFile("docs/link.md", "../.g{{part}}/config", "", true), "it", "red", "../.git/config"},
			{new WorkspaceFile("docs/link.md", "{{part}}~1/config", "", true), "git", "red", "git~1/config"},
			{new WorkspaceFile("docs/link.md", "{{expected_outcome}}", "", true), "red", ".git/config", ".git/config"}
		};
	}

	/**
	 * Verifies that a test case is refused when its texts make a fixture's path or a link's target name Git's
	 * directory.
	 *
	 * @param fixture         the fixture
	 * @param part            the value of {@code part}
	 * @param expectedOutcome the expected outcome
	 * @param substituted     the resulting path or link target
	 */
	@Test(dataProvider = "substitutionsThatNameGit")
	public void refusesValuesThatFormGitNames(WorkspaceFile fixture, String part, String expectedOutcome,
		String substituted)
	{
		IllegalArgumentException refused = expectThrows(IllegalArgumentException.class,
			() -> testWithPart(fixture, part, expectedOutcome));
		requireThat(refused.getMessage(), "message").contains("'" + substituted + "'");
	}

	/**
	 * Verifies that values whose resulting names only contain {@code .git} stay accepted, as does a value that is
	 * itself a short name of {@code .git} when the resulting name is longer.
	 */
	@Test
	public void acceptsValuesThatOnlyContainGit()
	{
		testWithPart(new WorkspaceFile("a/{{part}}/config", "content"), ".github", "red");
		testWithPart(new WorkspaceFile("a/{{part}}.md", "content"), "git~1", "red");
		testWithPart(new WorkspaceFile("docs/link.md", "../{{part}}", "", true), ".gitignore", "red");
	}

	/**
	 * Verifies that a test case is refused when its expected outcome, which unlike a variable's value need not be a
	 * file name, leads a link out of the workspace.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = ".*'\\.\\./\\.\\./outside'.*")
	public void refusesOutcomeThatLeavesWorkspace()
	{
		testWithPart(new WorkspaceFile("docs/link.md", "{{expected_outcome}}", "", true), "red", "../../outside");
	}

	/**
	 * Verifies that a trial's workspace, which a peer harness's trial request supplies as unfilled fixtures and values,
	 * refuses a link whose filled target names Git's directory.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = ".*'\\.git/config'.*")
	public void refusesFilledLinkToGit()
	{
		new TestWorkspace(Map.of("docs/link.md", new WorkspaceFile("docs/link.md", "{{dir}}/config", "", true)),
			Map.of("dir", new TestValue.Text(".git")), "red");
	}

	/**
	 * Returns a prompt test with one fixture and one test case, which gives the variable {@code part} a text.
	 *
	 * @param fixture         the fixture
	 * @param part            the value of {@code part}
	 * @param expectedOutcome the test case's expected outcome
	 * @return the prompt test
	 * @throws IllegalArgumentException if the test case does not fit the fixture
	 */
	private static PromptTest testWithPart(WorkspaceFile fixture, String part, String expectedOutcome)
	{
		return new PromptTest("substitution", new RiskRank(1), List.of("r1"), List.of(), "The user asks for a color.",
			List.of("Name a color."), Duration.ofMinutes(2), "The reply names a color.", List.of(),
			List.of(new VariableDeclaration("part", "Part of a name.")), List.of(),
			List.of(new TestCase(Map.of("part", new TestValue.Text(part)), expectedOutcome)),
			List.of(ContractFixtures.evaluated("names_color", AssertionKind.EFFECT, "The reply names a color.", "r1")),
			List.of(), List.of(fixture));
	}
}
