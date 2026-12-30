package com.holdmyspot.cat.common.optimizer.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionKind;
import com.holdmyspot.cat.common.optimizer.contract.FilledWorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.RiskRank;
import com.holdmyspot.cat.common.optimizer.contract.Scenario;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspaces;
import com.holdmyspot.cat.common.optimizer.contract.ValuesFile;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceCollisionException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;

import com.sun.management.ThreadMXBean;
import org.testng.annotations.Test;

import java.io.IOException;
import java.io.StringWriter;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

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
	/**
	 * A scenario whose one variable, {@code log}, only workspace file contents may use, so that its value may be
	 * generated.
	 */
	private static final String LOG_SCENARIO = """
		## Variables

		- **log**: The log lines

		## Scenario

		Summarize the log.

		## Assertions

		### answer_given

		- **kind**: guard
		- **description**: The reply states {{expected_outcome}}.
		""";
	/**
	 * The number of test cases after the first that a test of shared path searches checks.
	 */
	private static final int FURTHER_CASES = 10;
	/**
	 * The number of {@link #pathsBelow(int) paths} that a test of shared path searches places.
	 */
	private static final int SEARCHED_PATHS = 100;
	/**
	 * The characters of a long directory name: close to the 4096 that a path may have, so that copies of a path take
	 * much of the memory of a test case's check.
	 */
	private static final int LONG_NAME_LENGTH = 4000;
	/**
	 * The characters of each of the three nested directory names that a written prompt test's long paths pass through,
	 * below the 255 that common file systems accept in one name.
	 */
	private static final int LONG_NESTED_NAME_LENGTH = 200;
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
			Path directory = writePromptTest(cleanup, SCENARIO, Map.of("notes.txt", content));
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
	 * Verifies that copying a test case's workspace files writes them when together they hold exactly as many bytes as
	 * the limit, counting UTF-8 bytes and the bytes of binary files, and refuses them and leaves nothing behind when
	 * they hold one byte more.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void limitsBytesOfCopiedWorkspace() throws IOException, ScenarioFormatException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = writePromptTest(cleanup, SCENARIO, Map.of("first.txt", "{{notes}}", "second.txt",
				"{{notes}}"));
			// Not UTF-8, so the file is copied unchanged
			Files.write(directory.resolve("workspace/data.bin"), new byte[]{-1, -2, -3, -4, -5, -6, -7, -8, -9, -10});
			PromptTestFiles files = read(directory);
			// 50 characters of 2 bytes each, so the two text files and the binary file hold 210 bytes
			TestCase testCase = testCase("\u00e9".repeat(50));
			Path accepted = temporaryDirectory(cleanup);
			Path refused = temporaryDirectory(cleanup);

			TestWorkspaces.copy(files, testCase, accepted, 210);

			requireThat(totalBytes(accepted), "acceptedBytes").isEqualTo(210L);
			try
			{
				TestWorkspaces.copy(files, testCase, refused, 209);
				throw new AssertionError("A workspace over the limit was written");
			}
			catch (FilledWorkspaceLimitException e)
			{
				requireThat(e.getReason(), "reason").startsWith(tooLarge(209));
			}
			try (Stream<Path> left = Files.list(refused))
			{
				requireThat(left.toList(), "left").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the bytes that a generator call adds to a file count toward the limit.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the prompt test is refused
	 */
	@Test
	public void countsGeneratedContent() throws IOException, ScenarioFormatException
	{
		TestValue.Generated log = new TestValue.Generated("log_lines", 1, 11, Map.of("count", 3L));
		StringWriter generated = new StringWriter();
		log.write(generated);
		long size = generated.toString().getBytes(UTF_8).length;

		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			PromptTestFiles files = read(writePromptTest(cleanup, LOG_SCENARIO, Map.of("app.log", "{{log}}")));
			TestCase testCase = new TestCase(Map.of("log", log), "published");
			Path accepted = temporaryDirectory(cleanup);
			Path refused = temporaryDirectory(cleanup);

			TestWorkspaces.copy(files, testCase, accepted, size);

			requireThat(totalBytes(accepted), "acceptedBytes").isEqualTo(size);
			try
			{
				TestWorkspaces.copy(files, testCase, refused, size - 1);
				throw new AssertionError("A generated file over the limit was written");
			}
			catch (FilledWorkspaceLimitException e)
			{
				requireThat(e.getReason(), "reason").isEqualTo(tooLarge(size - 1) + "`app.log`; use shorter values, " +
					"smaller generator counts or smaller files");
			}
		}
	}

	/**
	 * Verifies that writing a trial's workspace counts the bytes of its text and binary files together, and does not
	 * leave the file that passes the limit.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void limitsBytesOfTrialWorkspace() throws IOException
	{
		TestWorkspace workspace = new TestWorkspace(Map.of("notes.txt", new WorkspaceFile("notes.txt", "{{notes}}"),
			"data.bin", WorkspaceFile.binary("data.bin", new byte[10], "")),
			Map.of("notes", new TestValue.Text("x".repeat(100))), "published");

		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path accepted = temporaryDirectory(cleanup);
			Path refused = temporaryDirectory(cleanup);

			workspace.write(accepted, 110);

			requireThat(totalBytes(accepted), "acceptedBytes").isEqualTo(110L);
			try
			{
				workspace.write(refused, 109);
				throw new AssertionError("A workspace over the limit was written");
			}
			catch (FilledWorkspaceLimitException e)
			{
				requireThat(e.getReason(), "reason").startsWith(tooLarge(109));
			}
			try (Stream<Path> left = Files.list(refused))
			{
				requireThat(left.toList(), "left").size().isEqualTo(1);
			}
		}
	}

	/**
	 * Verifies that checking where a test case's workspace files land looks up a directory that several of them need only
	 * once.
	 *
	 * @throws IOException if the workspace cannot be written
	 */
	@Test
	public void looksUpSharedParentOnce() throws IOException
	{
		PromptTestFiles files = promptTest(file("docs/a.md"), file("docs/b.md"), file("docs/sub/c.md"));

		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path workspace = temporaryDirectory(cleanup);
			Path held = workspace.resolve("docs");
			Files.writeString(held, "A file that trials do not receive");
			// The check asks whether a path is omitted each time that it finds the file there
			List<Path> found = new ArrayList<>();

			TestWorkspaces.requireFree(files, testCase("x"), workspace, found::add);

			requireThat(found, "found").isEqualTo(List.of(held));
		}
	}

	/**
	 * Verifies that test cases whose workspace files land at the same paths share the lookups, and that each of them
	 * still has its collision.
	 *
	 * @throws IOException if the workspace cannot be written
	 */
	@Test
	public void sharesLookupsBetweenTestCases() throws IOException
	{
		PromptTestFiles files = promptTest(file("docs/a.md"), file("docs/b.md"));
		List<TestCase> testCases = List.of(testCase("x"), testCase("y"), testCase("z"));

		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path workspace = temporaryDirectory(cleanup);
			Path held = workspace.resolve("docs");
			Files.writeString(held, "A file that trials do not receive");
			List<Path> found = new ArrayList<>();

			SortedMap<Integer, WorkspaceCollisionException> omitted = TestWorkspaces.collisions(files, testCases,
				workspace, found::add);
			SortedMap<Integer, WorkspaceCollisionException> kept = TestWorkspaces.collisions(files, testCases, workspace,
				_ -> false);

			requireThat(found, "found").isEqualTo(List.of(held));
			requireThat(omitted.keySet(), "omittedCollisions").isEmpty();
			requireThat(kept.keySet(), "keptCollisions").isEqualTo(Set.of(0, 1, 2));
		}
	}

	/**
	 * Verifies that each test case's own paths are looked up when the values change where the files land, and that a
	 * test case that the prompt test rejects has no collision.
	 *
	 * @throws IOException if the workspace cannot be written
	 */
	@Test
	public void checksEachTestCasesOwnPaths() throws IOException
	{
		PromptTestFiles files = promptTest(file("{{notes}}/a.md"));
		List<TestCase> testCases = List.of(testCase("free"), testCase("held"), testCase("x".repeat(256)));

		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path workspace = temporaryDirectory(cleanup);
			Files.writeString(workspace.resolve("held"), "A file where one test case needs a directory");

			SortedMap<Integer, WorkspaceCollisionException> collisions = TestWorkspaces.collisions(files, testCases,
				workspace, _ -> false);

			requireThat(collisions.keySet(), "collisions").isEqualTo(Set.of(1));
		}
	}

	/**
	 * Verifies that each workspace file that another workspace file needs as a directory is reported, and that names
	 * which only start like it are not taken for files below it.
	 */
	@Test
	public void reportsEveryFileNeededAsDirectory()
	{
		PromptTestFiles files = promptTest(file("docs"), file("docs-old"), file("docs0"), file("docs/a.md"),
			file("docs/sub/b.md"));

		String report = "the workspace file docs lands at docs, which the workspace file ";
		requireThat(files.problems(testCase("x")), "problems").containsExactly(List.of(
			report + "docs/a.md needs as a directory", report + "docs/sub/b.md needs as a directory"));
	}

	/**
	 * Verifies that checking test cases against a workspace does not repeat, for each of them, the search for a file
	 * that lands where another file lands or needs a directory, when no workspace path has a placeholder.
	 *
	 * @throws Exception if the test cases cannot be checked
	 */
	@Test
	public void searchesSharedPathsOnce() throws Exception
	{
		PromptTestFiles shortNames = promptTest(pathsBelow(1).stream().map(WorkspaceLimitsTest::file).
			toArray(PromptTestFiles.WorkspaceEntry[]::new));
		PromptTestFiles longNames = promptTest(pathsBelow(LONG_NAME_LENGTH).stream().map(WorkspaceLimitsTest::file).
			toArray(PromptTestFiles.WorkspaceEntry[]::new));

		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path workspace = temporaryDirectory(cleanup);

			long bytesForLongNames =
				bytesForFurtherCases(testCases -> TestWorkspaces.collisions(longNames, testCases, workspace, _ -> false)) -
				bytesForFurtherCases(testCases -> TestWorkspaces.collisions(shortNames, testCases, workspace, _ -> false));

			requireThat(bytesForLongNames, "bytesForLongNames").isLessThan(maximumBytesForLongNames(LONG_NAME_LENGTH));
		}
	}

	/**
	 * Verifies that building a prompt test does not repeat, for each test case, the search for a file that lands where
	 * another file lands or needs a directory, when no workspace path has a placeholder.
	 *
	 * @throws Exception if the prompt test cannot be built
	 */
	@Test
	public void searchesSharedPathsOnceForPromptTest() throws Exception
	{
		List<WorkspaceFile> shortNames = pathsBelow(1).stream().map(path -> new WorkspaceFile(path, "{{notes}}", "")).
			toList();
		List<WorkspaceFile> longNames = pathsBelow(LONG_NAME_LENGTH).stream().
			map(path -> new WorkspaceFile(path, "{{notes}}", "")).toList();

		long bytesForLongNames =
			bytesForFurtherCases(testCases -> contractTest(List.of("notes"), testCases, longNames)) -
			bytesForFurtherCases(testCases -> contractTest(List.of("notes"), testCases, shortNames));

		requireThat(bytesForLongNames, "bytesForLongNames").isLessThan(maximumBytesForLongNames(LONG_NAME_LENGTH));
	}

	/**
	 * Verifies that reading a prompt test does not repeat, for each committed test case, the search for a file that
	 * lands where another file lands or needs a directory, when no workspace path has a placeholder.
	 *
	 * @throws Exception if a prompt test cannot be written or read
	 */
	@Test
	public void searchesSharedPathsOnceWhenReading() throws Exception
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path shortNamesOneCase = writeNestedPromptTest(cleanup, 1, 1);
			Path shortNames = writeNestedPromptTest(cleanup, 1, FURTHER_CASES + 1);
			Path longNamesOneCase = writeNestedPromptTest(cleanup, LONG_NESTED_NAME_LENGTH, 1);
			Path longNames = writeNestedPromptTest(cleanup, LONG_NESTED_NAME_LENGTH, FURTHER_CASES + 1);

			long bytesForLongNames =
				allocatedBytes(() -> read(longNames)) - allocatedBytes(() -> read(longNamesOneCase)) -
				(allocatedBytes(() -> read(shortNames)) - allocatedBytes(() -> read(shortNamesOneCase)));

			requireThat(bytesForLongNames, "bytesForLongNames").
				isLessThan(maximumBytesForLongNames(3 * LONG_NESTED_NAME_LENGTH));
		}
	}

	/**
	 * Verifies that looking up where the workspace files land does not repeat, for each test case of a prompt test, the
	 * search for a file that lands where another file lands or needs a directory, when no workspace path has a
	 * placeholder.
	 *
	 * @throws Exception if a lookup fails
	 */
	@Test
	public void searchesSharedPathsOnceForLookups() throws Exception
	{
		PromptTest shortNames = contractTest(List.of("notes"), testCases(FURTHER_CASES + 1),
			pathsBelow(1).stream().map(path -> new WorkspaceFile(path, "{{notes}}", "")).toList());
		PromptTest longNames = contractTest(List.of("notes"), testCases(FURTHER_CASES + 1),
			pathsBelow(LONG_NAME_LENGTH).stream().map(path -> new WorkspaceFile(path, "{{notes}}", "")).toList());

		long bytesForLongNames =
			bytesForFurtherCases(testCases -> testCases.forEach(longNames::workspaceTargets)) -
			bytesForFurtherCases(testCases -> testCases.forEach(shortNames::workspaceTargets));

		requireThat(bytesForLongNames, "bytesForLongNames").isLessThan(maximumBytesForLongNames(LONG_NAME_LENGTH));
	}

	/**
	 * Verifies that looking up where the workspace files land searches them when the prompt test has no test case of its
	 * own, so that no earlier search vouches for them.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = ".*the workspace file docs lands at docs, which the workspace file docs/a\\.md " +
			"needs as a directory")
	public void searchesPathsOfPromptTestWithoutCases()
	{
		PromptTest test = contractTest(List.of("notes"), List.of(),
			List.of(new WorkspaceFile("docs", "", ""), new WorkspaceFile("docs/a.md", "", "")));

		test.workspaceTargets(testCase("x"));
	}

	/**
	 * Verifies that each test case is rejected when a workspace file needs another's path as a directory and no
	 * workspace path has a placeholder, so that none of them reports a collision with the workspace.
	 *
	 * @throws IOException if the workspace cannot be written
	 */
	@Test
	public void rejectsEveryTestCaseOfConflictingPaths() throws IOException
	{
		PromptTestFiles files = promptTest(file("docs"), file("docs/a.md"));

		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path workspace = temporaryDirectory(cleanup);
			Files.writeString(workspace.resolve("docs"), "A file that an accepted test case would collide with");

			SortedMap<Integer, WorkspaceCollisionException> collisions = TestWorkspaces.collisions(files, testCases(3),
				workspace, _ -> false);

			requireThat(collisions.keySet(), "collisions").isEmpty();
		}
	}

	/**
	 * Verifies that a test case whose value puts two workspace files at one path is rejected although an earlier test
	 * case keeps them apart.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = ".*the workspace files \\{\\{notes}} and b both land at b")
	public void searchesPathsOfEachTestCase()
	{
		contractTest(List.of("notes"), List.of(testCase("a"), testCase("b")),
			List.of(new WorkspaceFile("{{notes}}", "", ""), new WorkspaceFile("b", "", "")));
	}

	/**
	 * Verifies that reading a workspace for where its links lead, which declares no variable, allocates no memory for
	 * the names of the placeholders that its files hold.
	 *
	 * @throws Exception if a file cannot be written or read
	 */
	@Test
	public void scansNoNamesWithoutVariables() throws Exception
	{
		String content = distinctPlaceholders(100_000);
		Path directory = Path.of(".cat", "tests", "summarize");

		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plain = temporaryDirectory(cleanup);
			Path named = temporaryDirectory(cleanup);
			Path plainWorkspace = Files.createDirectories(plain.resolve(directory).resolve("workspace"));
			Path namedWorkspace = Files.createDirectories(named.resolve(directory).resolve("workspace"));
			Files.writeString(plainWorkspace.resolve("data.txt"), "x".repeat(content.length()));
			Files.writeString(namedWorkspace.resolve("data.txt"), content);

			long bytesForNames = allocatedBytes(() -> PromptTestFiles.linkedTargets(named, named, directory)) -
				allocatedBytes(() -> PromptTestFiles.linkedTargets(plain, plain, directory));

			requireThat(bytesForNames, "bytesForNames").isLessThan(1_000_000L);
		}
	}

	/**
	 * Verifies that reading a workspace file which holds many distinct placeholder names keeps none that the scenario
	 * does not declare.
	 *
	 * @throws Exception if a file cannot be written or read
	 */
	@Test
	public void keepsNoUndeclaredNames() throws Exception
	{
		int names = 100_000;
		String content = distinctPlaceholders(names);

		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path plain = writePromptTest(cleanup, SCENARIO, Map.of("data.txt", "x".repeat(content.length())));
			Path named = writePromptTest(cleanup, SCENARIO, Map.of("data.txt", content));

			long bytesForNames = allocatedBytes(() -> read(named)) - allocatedBytes(() -> read(plain));

			// Reading each name costs about 50 bytes that are released at once, and keeping it costs about 60 more
			requireThat(bytesForNames, "bytesForNames").isLessThan(75L * names);
		}
	}

	/**
	 * Verifies that placing workspace files of equal content allocates the names that their content holds once, not once
	 * for each file.
	 *
	 * @throws Exception if the workspace files cannot be placed
	 */
	@Test
	public void sharesNamesBetweenFilesOfEqualContent() throws Exception
	{
		List<String> variables = IntStream.range(0, 100).mapToObj(i -> "v" + i).toList();
		TestCase testCase = new TestCase(variables.stream().collect(Collectors.toMap(name -> name,
			_ -> new TestValue.Text("x"))), "published");
		String named = variables.stream().map(name -> "{{" + name + "}}").collect(Collectors.joining());
		List<TestCase> testCases = List.of(testCase);
		PromptTest withoutNames = contractTest(variables, testCases, workspaceFiles(1000, "x".repeat(named.length())));
		PromptTest withNames = contractTest(variables, testCases, workspaceFiles(1000, named));

		long bytesForNames = allocatedBytes(() -> withNames.workspaceTargets(testCase)) -
			allocatedBytes(() -> withoutNames.workspaceTargets(testCase));

		// The names of one content take about 10 KB, so one set for each file would take about 10 MB
		requireThat(bytesForNames, "bytesForNames").isLessThan(1_000_000L);
	}

	/**
	 * Returns paths that each need one directory, without placeholders.
	 *
	 * @param nameLength the characters of the directory's name
	 * @return {@value #SEARCHED_PATHS} paths
	 */
	private static List<String> pathsBelow(int nameLength)
	{
		return IntStream.range(0, SEARCHED_PATHS).mapToObj(i -> "d".repeat(nameLength) + "/f" + i).toList();
	}

	/**
	 * Returns how much more memory a check takes for {@value #FURTHER_CASES} test cases after the first than for the
	 * first alone.
	 *
	 * @param check checks test cases
	 * @return the number of bytes
	 * @throws Exception if the check fails
	 */
	private static long bytesForFurtherCases(Consumer<List<TestCase>> check) throws Exception
	{
		List<TestCase> first = testCases(1);
		List<TestCase> all = testCases(FURTHER_CASES + 1);
		long bytesForAll = allocatedBytes(() ->
		{
			check.accept(all);
			return null;
		});
		long bytesForFirst = allocatedBytes(() ->
		{
			check.accept(first);
			return null;
		});
		return bytesForAll - bytesForFirst;
	}

	/**
	 * Returns how much more memory the further test cases may take for long directory names than for short ones: two
	 * copies of each path for each of them. Each test case's check of the path's segments copies a path once, and
	 * searching where the files land builds two more strings of each parent's length.
	 *
	 * @param nameLength the characters of the long directory names in one path
	 * @return the number of bytes
	 */
	private static long maximumBytesForLongNames(int nameLength)
	{
		return 2L * FURTHER_CASES * SEARCHED_PATHS * nameLength;
	}

	/**
	 * Returns test cases that differ in the value of {@code notes}.
	 *
	 * @param count the number of test cases
	 * @return the test cases
	 */
	private static List<TestCase> testCases(int count)
	{
		return IntStream.range(0, count).mapToObj(i -> testCase("notes" + i)).toList();
	}

	/**
	 * Returns text files of equal content, each with its own string of it.
	 *
	 * @param count   the number of files
	 * @param content the content
	 * @return the files
	 */
	private static List<WorkspaceFile> workspaceFiles(int count, String content)
	{
		return IntStream.range(0, count).mapToObj(i -> new WorkspaceFile("f" + i + ".txt",
			new String(content.toCharArray()), "")).toList();
	}

	/**
	 * Returns a prompt test that is valid apart from the values under test.
	 *
	 * @param variables      the names of its variables
	 * @param testCases      its test cases
	 * @param workspaceFiles its workspace files
	 * @return the prompt test
	 */
	private static PromptTest contractTest(List<String> variables, List<TestCase> testCases,
		List<WorkspaceFile> workspaceFiles)
	{
		return new PromptTest("summarize", new RiskRank(1), List.of("r1"), List.of(), "The user asks for a summary.",
			List.of("Summarize the data."), Duration.ofMinutes(2), "The reply summarizes the data.", List.of(),
			variables.stream().map(name -> new VariableDeclaration(name, "A value.")).toList(), List.of(),
			testCases, List.of(ContractFixtures.evaluated("summarizes", AssertionKind.EFFECT,
				"The reply summarizes the data.", "r1")), List.of(), workspaceFiles, Optional.empty(), Optional.empty());
	}

	/**
	 * Returns text that holds one placeholder for each of a number of distinct names.
	 *
	 * @param count the number of names
	 * @return the text
	 */
	private static String distinctPlaceholders(int count)
	{
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < count; ++i)
			text.append("{{n").append(i).append("}}");
		return text.toString();
	}

	/**
	 * Returns the number of bytes that this thread allocates while it runs an action, after it ran it once so that
	 * loading classes is not counted.
	 *
	 * @param action the action
	 * @return the number of bytes
	 * @throws Exception if the action fails
	 */
	private static long allocatedBytes(Callable<?> action) throws Exception
	{
		ThreadMXBean threads = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
		action.call();
		long before = threads.getCurrentThreadAllocatedBytes();
		action.call();
		return threads.getCurrentThreadAllocatedBytes() - before;
	}

	/**
	 * Returns the start of why workspace files that are too large are not written, up to the name of the file whose
	 * writing passes the limit.
	 *
	 * @param maximumBytes the limit
	 * @return the start of the reason
	 */
	private static String tooLarge(long maximumBytes)
	{
		return "the filled workspace files hold more than " + maximumBytes + " bytes, the limit, when writing reaches ";
	}

	/**
	 * Returns the bytes of the files in a directory.
	 *
	 * @param directory a directory that holds only files
	 * @return the sum of the files' sizes
	 * @throws IOException if the directory cannot be read
	 */
	private static long totalBytes(Path directory) throws IOException
	{
		long bytes = 0;
		try (Stream<Path> files = Files.list(directory))
		{
			for (Path file : files.toList())
				bytes += Files.size(file);
		}
		return bytes;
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
	 * Writes a prompt test directory.
	 *
	 * @param cleanup  removes the directory
	 * @param scenario the content of its scenario file
	 * @param contents the content of each workspace file, by its name in {@code workspace/}
	 * @return the prompt test directory
	 * @throws IOException if the directory cannot be written
	 */
	private static Path writePromptTest(TemporaryDirectories cleanup, String scenario, Map<String, String> contents)
		throws IOException
	{
		Path directory = temporaryDirectory(cleanup);
		Files.writeString(directory.resolve(PromptTestFiles.SCENARIO), scenario);
		Path workspace = Files.createDirectory(directory.resolve("workspace"));
		for (Map.Entry<String, String> file : contents.entrySet())
			Files.writeString(workspace.resolve(file.getKey()), file.getValue());
		return directory;
	}

	/**
	 * Writes a prompt test whose {@value #SEARCHED_PATHS} workspace files lie in one directory three levels deep, with
	 * committed test cases.
	 *
	 * @param cleanup    removes the directory
	 * @param nameLength the characters of each directory's name
	 * @param testCases  the number of committed test cases
	 * @return the prompt test directory
	 * @throws IOException if the directory cannot be written
	 */
	private static Path writeNestedPromptTest(TemporaryDirectories cleanup, int nameLength, int testCases)
		throws IOException
	{
		Path directory = writePromptTest(cleanup, SCENARIO, Map.of());
		String name = "d".repeat(nameLength);
		Path parent = Files.createDirectories(directory.resolve("workspace").resolve(name).resolve(name).resolve(name));
		for (int i = 0; i < SEARCHED_PATHS; ++i)
			Files.writeString(parent.resolve("f" + i), "{{notes}}");

		String cases = IntStream.range(0, testCases).
			mapToObj(i -> "{\"values\": {\"notes\": \"notes" + i + "\"}, \"expected_outcome\": \"published\"}").
			collect(Collectors.joining(", "));
		Files.writeString(directory.resolve(ValuesFile.NAME),
			"{\"format_version\": 1, \"test_cases\": [" + cases + "]}");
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
