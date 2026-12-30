package com.holdmyspot.cat.common.optimizer.proposal.test;

import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.proposal.RegressionScenarios;
import com.holdmyspot.cat.common.test.SparseFiles;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Audits recorded regression scenarios against their guidance files and storage location.
 */
public final class RegressionScenariosTest
{
	/**
	 * Lowercase letters and digits in words joined by single underscores, such as {@code reported_case}.
	 */
	private static final Pattern SNAKE_CASE = Pattern.compile("[a-z0-9]+(_[a-z0-9]+)*");
	/**
	 * Reads values files.
	 */
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Verifies that discovery finds every recorded scenario of the repository, so that each one names existing
	 * guidance.
	 *
	 * @throws IOException if the scenario trees cannot be listed
	 */
	@Test
	public void everyScenarioNamesGuidance() throws IOException
	{
		// Requirement: R-I3
		Path root = project();
		List<String> recorded = new ArrayList<>();
		// Build output is skipped: the build writes into it while this test runs, and it holds no recorded scenario.
		// The workspace of a scenario is skipped too: a scenario.md there is a file that the trial gives its agent
		Files.walkFileTree(root.resolve("client"), new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
			{
				if (directory.getFileName().toString().equals("target"))
					return FileVisitResult.SKIP_SUBTREE;
				if (directory.getFileName().toString().equals("workspace") &&
					Files.isRegularFile(directory.resolveSibling("scenario.md")))
				{
					return FileVisitResult.SKIP_SUBTREE;
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
			{
				String citation = PortablePaths.text(root.relativize(file));
				if (file.getFileName().toString().equals("scenario.md") && citation.contains("/src/test/resources/"))
					recorded.add(citation);
				return FileVisitResult.CONTINUE;
			}
		});
		Path tests = root.resolve(".cat/tests");
		if (Files.isDirectory(tests))
		{
			try (Stream<Path> paths = Files.walk(tests))
			{
				for (Path file : paths.filter(path -> path.toString().endsWith(".md")).toList())
					recorded.add(PortablePaths.text(root.relativize(file)));
			}
		}
		requireThat(recorded, "recorded").isNotEmpty();
		requireThat(citations(root), "citations").containsAll(recorded);
	}

	/**
	 * Verifies that every recorded scenario of the repository is a prompt test in the current format, so that the
	 * contract author never has to convert one.
	 *
	 * @throws IOException if the scenarios cannot be read
	 */
	@Test
	public void everyScenarioIsCurrent() throws IOException
	{
		// Requirement: R-I3
		Path root = project();
		List<String> refused = new ArrayList<>();
		for (RegressionScenarios.Scenario scenario : RegressionScenarios.read(JSON, root,
			root.resolve("client/target/no-home")).scenarios())
		{
			if (scenario.format() instanceof RegressionScenarios.Earlier(String problem))
				refused.add(scenario.citation() + ": " + problem);
		}
		requireThat(refused, "refused").isEmpty();
	}

	/**
	 * Verifies that every recorded scenario names its case and its assertions in snake_case.
	 *
	 * @throws IOException if the scenarios cannot be read
	 */
	@Test
	public void scenarioIdentifiersAreSnakeCase() throws IOException
	{
		Path root = project();
		List<String> misspelled = new ArrayList<>();
		for (RegressionScenarios.Scenario scenario : RegressionScenarios.read(JSON, root,
			root.resolve("client/target/no-home")).scenarios())
		{
			Path file = Path.of(scenario.citation());
			String name = file.getFileName().toString();
			String caseName;
			if (name.equals("scenario.md"))
				caseName = file.getParent().getFileName().toString();
			else
				caseName = name.substring(0, name.length() - ".md".length());
			if (!SNAKE_CASE.matcher(caseName).matches())
				misspelled.add(scenario.citation() + ": case " + caseName);
			boolean assertions = false;
			for (String line : scenario.content().lines().toList())
			{
				if (line.startsWith("## "))
					assertions = line.equals("## Assertions");
				else if (assertions && line.startsWith("### "))
				{
					String assertion = line.substring("### ".length()).strip();
					if (!SNAKE_CASE.matcher(assertion).matches())
						misspelled.add(scenario.citation() + ": assertion " + assertion);
				}
			}
		}
		requireThat(misspelled, "misspelled").isEmpty();
	}

	/**
	 * Verifies that no scenario of guidance packaged as a module resource lies under {@code .cat/tests}.
	 *
	 * @throws IOException if the scenarios cannot be read
	 */
	@Test
	public void moduleGuidanceScenariosStayInModule() throws IOException
	{
		// Requirement: R-I3
		Path root = project();
		List<String> misplaced = RegressionScenarios.read(JSON, root, root.resolve("client/target/no-home")).
			scenarios().stream().filter(scenario -> scenario.source().toString().contains("/src/main/resources/") &&
				scenario.citation().startsWith(".cat/tests/")).map(RegressionScenarios.Scenario::citation).toList();
		requireThat(misplaced, "misplaced").isEmpty();
	}

	/**
	 * Verifies that discovery reads a module guidance's scenarios from the module's test resources and leaves out the
	 * fixture Markdown beside them.
	 *
	 * @throws IOException if the module tree cannot be created or read
	 */
	@Test
	public void readsModuleScenario() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I3
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"module-scenarios"));
				Path guidance = Files.createDirectories(root.resolve("plugin/src/main/resources/rules/common")).
					resolve("wording.md");
				Files.writeString(guidance, "Be brief.");
				Path scenario = Files.createDirectories(root.resolve("plugin/src/test/resources/common/wording/reported"));
				Files.writeString(scenario.resolve("scenario.md"), "Turn: Summarize.\nExpected: Be brief.");
				Files.writeString(scenario.getParent().resolve("context.md"), "Fixture context");
				RegressionScenarios found = RegressionScenarios.read(JSON, root, root.resolve("home"));
				requireThat(found.scenarios().size(), "scenarios.size()").isEqualTo(1);
				RegressionScenarios.Scenario only = found.scenarios().getFirst();
				requireThat(only.source(), "source").isEqualTo(guidance.normalize());
				requireThat(only.citation(), "citation").
					isEqualTo("plugin/src/test/resources/common/wording/reported/scenario.md");
				requireThat(only.content(), "content").isEqualTo("Turn: Summarize.\nExpected: Be brief.");
			}
		}
	}

	/**
	 * Verifies that a scenario of nested guidance belongs to that guidance alone, not to the guidance that encloses its
	 * directory.
	 *
	 * @throws IOException if the scenario tree cannot be created or read
	 */
	@Test
	public void nestedGuidanceKeepsItsScenarios() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I3
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"nested-scenarios"));
				Path rules = Files.createDirectories(root.resolve(".cat/rules/common/testing"));
				Files.writeString(rules.getParent().resolve("testing.md"), "Test behaviour.");
				Path doubles = rules.resolve("doubles.md");
				Files.writeString(doubles, "Prefer real collaborators.");
				Path scenario = Files.createDirectories(root.resolve(".cat/tests/common/testing/doubles/reported"));
				Files.writeString(scenario.resolve("scenario.md"), "Turn: Mock the clock.");
				RegressionScenarios found = RegressionScenarios.read(JSON, root, root.resolve("home"));
				requireThat(found.scenarios().stream().map(RegressionScenarios.Scenario::source).toList(), "sources").
					isEqualTo(List.of(doubles.normalize()));
			}
		}
	}

	/**
	 * Verifies that discovery includes a scenario beside its fixtures and excludes fixture Markdown.
	 *
	 * @throws IOException if the owned scenario tree cannot be created or read
	 */
	@Test
	public void readsScenarioBesideFixtures() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I3
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"scenario-discovery"));
				Path rules = Files.createDirectories(root.resolve(".cat/rules/common"));
				Files.writeString(rules.resolve("wording.md"), "Be brief.");
				Path scenario = Files.createDirectories(root.resolve(".cat/tests/common/wording/reported"));
				Files.writeString(scenario.resolve("scenario.md"), "Turn: Summarize.\nExpected: Be brief.");
				Files.writeString(scenario.resolve("context.md"), "Fixture context");
				RegressionScenarios found = RegressionScenarios.read(JSON, root, root.resolve("home"));
				requireThat(found.scenarios().stream().map(RegressionScenarios.Scenario::citation).toList(), "citations").
					isEqualTo(List.of(".cat/tests/common/wording/reported/scenario.md"));
				requireThat(found.scenarios().getFirst().content(), "content").
					isEqualTo("Turn: Summarize.\nExpected: Be brief.");
			}
		}
	}

	/**
	 * Verifies that a scenario above the byte limit is refused with its path and the limit instead of being read.
	 *
	 * @throws IOException if the scenario tree cannot be created or read
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		"\\.cat/tests/common/reading/old_case\\.md: this file holds more than 268435456 bytes, the limit\\..*")
	public void refusesScenarioAboveByteLimit() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "scenario-limits"));
			Path rules = Files.createDirectories(root.resolve(".cat/rules/common"));
			Files.writeString(rules.resolve("reading.md"), "Read files whole.");
			Path tests = Files.createDirectories(root.resolve(".cat/tests/common/reading"));
			SparseFiles.create(tests.resolve("old_case.md"), 256 * 1024 * 1024 + 1L);

			RegressionScenarios.read(JSON, root, root.resolve("home"));
		}
	}

	/**
	 * Verifies that a recorded prompt test directory with a retired assertion subsection retains its declared
	 * assertions, workspace files and committed test cases. An earlier file format is kept with its parse problem.
	 *
	 * @throws IOException if the scenario tree cannot be created or read
	 */
	@Test
	public void readsCurrentAndEarlierFormats() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I3, R-C20, R-L17
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"scenario-formats"));
				Path guidance = Files.createDirectories(root.resolve("plugin/src/main/resources/rules/common")).
					resolve("reading.md");
				Files.writeString(guidance, "Read files whole.");
				Path tests = Files.createDirectories(root.resolve("plugin/src/test/resources/common/reading"));
				Path current = Files.createDirectories(tests.resolve("whole_file_read"));
				Files.writeString(current.resolve("scenario.md"), """
					## Variables

					- **notes**: The notes file name

					## Scenario

					Summarize `{{notes}}`.

					## Assertions

					### summary_given

					- **kind**: effect
					- **description**: The reply summarizes the notes.

					### expected_outcome
					- **tool**: `exact-text {{expected_outcome}}`
					""");
				Files.createDirectories(current.resolve("workspace"));
				Files.writeString(current.resolve("workspace/{{notes}}"), "Release 4.2 shipped.");
				String values = """
					{"format_version": 1, "test_cases": [{"values": {"notes": "a.md"}, "expected_outcome": "4.2"}]}
					""";
				Path valuesFile = Files.writeString(current.resolve("values.json"), values);
				Path earlier = Files.createDirectories(tests.resolve("reported"));
				Files.writeString(earlier.resolve("scenario.md"), "## Scenario\n\n### Request 1\n\nSummarize.\n");

				RegressionScenarios read = RegressionScenarios.read(JSON, root, root.resolve("home"));
				List<RegressionScenarios.Scenario> found = read.scenarios();
				requireThat(found.stream().map(RegressionScenarios.Scenario::citation).toList(), "citations").
					isEqualTo(List.of("plugin/src/test/resources/common/reading/reported/scenario.md",
						"plugin/src/test/resources/common/reading/whole_file_read/scenario.md"));
				if (!(found.get(0).format() instanceof RegressionScenarios.Earlier(String problem)))
					throw new AssertionError("Not an earlier format: " + found.get(0).format());
				requireThat(problem, "problem").contains("## Variables");
				if (!(found.get(1).format() instanceof RegressionScenarios.Current(PromptTestFiles files, var texts)))
					throw new AssertionError("Not the current format: " + found.get(1).format());
				requireThat(files.scenario().turns(), "turns").isEqualTo(List.of("Summarize `{{notes}}`."));
				requireThat(files.scenario().assertions().stream().map(Assertion::id).toList(), "assertionIds").
					isEqualTo(List.of("summary_given"));
				requireThat(files.workspaceFiles().size(), "workspaceFiles.size()").isEqualTo(1);
				requireThat(files.testCases(), "testCases").
					isEqualTo(List.of(new TestCase(Map.of("notes", new TestValue.Text("a.md")), "4.2")));
				requireThat(Files.readString(valuesFile), "valuesFile").isEqualTo(values);
				String source = "plugin/src/test/resources/common/reading/whole_file_read/workspace/{{notes}}";
				requireThat(texts, "texts").isEqualTo(List.of(new WorkspaceFile("{{notes}}", "Release 4.2 shipped.",
					source)));
			}
		}
	}

	/**
	 * Verifies that the contract author receives, with a prompt test, the text workspace files that the links of its
	 * {@code workspace/} reach in shared directories, each with the file that it is copied from, that a test citing the
	 * prompt test twice receives each once, and that a prompt test without a {@code workspace/} receives none of the
	 * files that its ancestors hold.
	 *
	 * @throws IOException if the scenario tree cannot be created or read
	 */
	@Test
	public void readsSharedFixtures() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-I3, R-C21
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"shared-fixtures"));
				Path guidance = Files.createDirectories(root.resolve("plugin/src/main/resources/rules/common")).
					resolve("reading.md");
				Files.writeString(guidance, "Read files whole.");
				Path rules = Files.createDirectories(root.resolve(".cat/rules"));
				Files.writeString(rules.resolve("wording.md"), "Be brief.");
				for (Path tests : List.of(root.resolve("plugin/src/test/resources"), root.resolve(".cat/tests")))
				{
					Files.createDirectories(tests.resolve("shared"));
					Files.writeString(tests.resolve("shared/shared.md"), "Shared by every guidance.");
				}
				Path reading = root.resolve("plugin/src/test/resources/common/reading");
				Files.createDirectories(reading.resolve("shared"));
				Files.writeString(reading.resolve("shared/AGENTS.md"), "Shared by the reading tests.");
				String scenario = """
					## Variables

					- **topic**: The topic to summarize

					## Scenario

					Summarize {{topic}}.

					## Assertions

					### summary_given

					- **kind**: effect
					- **description**: The reply summarizes the topic.
					""";
				Path wholeFileRead = Files.createDirectories(reading.resolve("whole_file_read"));
				Files.writeString(wholeFileRead.resolve("scenario.md"), scenario);
				Path workspace = Files.createDirectories(wholeFileRead.resolve("workspace"));
				Files.createSymbolicLink(workspace.resolve("AGENTS.md"), Path.of("../../shared/AGENTS.md"));
				Files.createSymbolicLink(workspace.resolve("shared.md"), Path.of("../../../../shared/shared.md"));
				Path briefReply = Files.createDirectories(root.resolve(".cat/tests/wording/brief_reply"));
				Files.writeString(briefReply.resolve("scenario.md"), scenario);

				RegressionScenarios read = RegressionScenarios.read(JSON, root, root.resolve("home"));
				List<RegressionScenarios.Scenario> found = read.scenarios();
				requireThat(found.size(), "found.size()").isEqualTo(2);
				for (RegressionScenarios.Scenario regression : found)
				{
					if (!(regression.format() instanceof RegressionScenarios.Current(PromptTestFiles _, var texts)))
						throw new AssertionError("Not the current format: " + regression.format());
					List<WorkspaceFile> expected;
					if (regression.citation().startsWith(".cat/tests/"))
						expected = List.of();
					else
					{
						expected = List.of(new WorkspaceFile("AGENTS.md", "Shared by the reading tests.",
								"plugin/src/test/resources/common/reading/shared/AGENTS.md"),
							new WorkspaceFile("shared.md", "Shared by every guidance.",
								"plugin/src/test/resources/shared/shared.md"));
					}
					requireThat(texts, "texts").withContext(regression.citation(), "citation").isEqualTo(expected);
					requireThat(read.recordedWorkspaceFiles(List.of(regression.citation(), regression.citation())),
						"recordedWorkspaceFiles").withContext(regression.citation(), "citation").isEqualTo(expected);
				}
			}
		}
	}

	/**
	 * Verifies that the contract author receives, with a prompt test, a workspace file that is not text, with the file
	 * that it is copied from, rather than leaving it out.
	 *
	 * @throws IOException if the scenario tree cannot be created or read
	 */
	@Test
	public void readsBinaryWorkspaceFiles() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-C21
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "binary-fixtures"));
				Path guidance = Files.createDirectories(root.resolve("plugin/src/main/resources/rules/common")).
					resolve("reading.md");
				Files.writeString(guidance, "Read files whole.");
				Path test = Files.createDirectories(root.resolve("plugin/src/test/resources/common/reading/logo_read"));
				Files.writeString(test.resolve("scenario.md"), """
					## Variables

					- **tone**: The tone of the description

					## Scenario

					Describe the logo in {{tone}} style.

					## Assertions

					### logo_described

					- **kind**: effect
					- **description**: The reply describes the logo.
					""");
				byte[] logo = {(byte) 0x89, 'P', 'N', 'G', 0, (byte) 0xFF, (byte) 0xFE, '\n'};
				Files.createDirectories(test.resolve("workspace"));
				Files.write(test.resolve("workspace/logo.png"), logo);

				RegressionScenarios read = RegressionScenarios.read(JSON, root, root.resolve("home"));
				String citation = "plugin/src/test/resources/common/reading/logo_read/scenario.md";
				List<WorkspaceFile> recorded = read.recordedWorkspaceFiles(List.of(citation));
				requireThat(recorded, "recorded").isEqualTo(List.of(WorkspaceFile.binary("logo.png", logo,
					"plugin/src/test/resources/common/reading/logo_read/workspace/logo.png")));
				requireThat(Arrays.equals(recorded.getFirst().bytes(), logo), "bytes").isTrue();
			}
		}
	}

	/**
	 * Returns the checkout entries that cannot stand in for a Git-recorded symbolic link.
	 *
	 * @return a regular file, a directory and an absent entry
	 */
	@DataProvider
	public static Object[][] brokenLinkCheckouts()
	{
		return new Object[][]
			{
				{"file"},
				{"directory"},
				{"missing"}
			};
	}

	/**
	 * Verifies that a broken workspace link stops discovery with an infrastructure error when the supplied probe
	 * reports that link creation is denied. The checkout fixture needs no actual symbolic-link permission.
	 *
	 * @param checkoutKind the entry at the recorded link, or {@code missing} for no entry
	 * @throws IOException if fixture creation or the expected probe refusal fails
	 */
	@Test(dataProvider = "brokenLinkCheckouts", expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*workspace/notes.md.*Developer Mode.*permission.*git config " +
			"core.symlinks true.*git checkout --.*rerun the command.*")
	public void refusesBrokenLinkCheckout(String checkoutKind) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "link-checkout"));
			Files.createDirectories(root.resolve(".cat/rules"));
			Files.writeString(root.resolve(".cat/rules/reading.md"), "Read files whole.");
			Path scenario = Files.createDirectories(root.resolve(".cat/tests/reading/reported"));
			Files.writeString(scenario.resolve("scenario.md"), """
				## Scenario

				Read notes.md.

				## Assertions

				### notes_read

				- **kind**: effect
				- **description**: The reply summarizes the notes.
				""");
			Path workspace = Files.createDirectory(scenario.resolve("workspace"));
			Path broken = workspace.resolve("notes.md");
			switch (checkoutKind)
			{
				case "file" -> Files.writeString(broken, "../../shared/notes.md");
				case "directory" -> Files.createDirectory(broken);
				case "missing" ->
				{
				}
				default -> throw new IllegalArgumentException("Unknown checkout kind: " + checkoutKind);
			}

			RegressionScenarios.read(JSON, root, root.resolve("home")).requireLinkCheckouts(() ->
			{
				throw new IOException("Link creation denied by the supplied filesystem probe");
			}, Set.of(root.relativize(broken)));
		}
	}

	/**
	 * Verifies that a missing tracked link outside recorded workspaces does not trigger the permission probe.
	 *
	 * @throws IOException if the isolated temporary root cannot be created
	 */
	@Test
	public void unrelatedLinksDoNotNeedProbe() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			RegressionScenarios scenarios = new RegressionScenarios(jvm.temporaryDirectory(), List.of());
			scenarios.requireLinkCheckouts(() ->
			{
				throw new AssertionError("No broken workspace link needs a permission probe");
			}, Set.of(Path.of("unrelated.md")));
			requireThat(scenarios.scenarios(), "scenarios").isEmpty();
		}
	}

	/**
	 * Returns the citation of every scenario that discovery finds in the repository.
	 *
	 * @param root the repository root
	 * @return the citations
	 * @throws IOException if the scenarios cannot be read
	 */
	private static List<String> citations(Path root) throws IOException
	{
		return RegressionScenarios.read(JSON, root, root.resolve("client/target/no-home")).scenarios().stream().
			map(RegressionScenarios.Scenario::citation).toList();
	}

	/**
	 * Returns the repository root supplied by the build.
	 *
	 * @return the repository root
	 */
	private static Path project()
	{
		String client = System.getProperty("cat.client.directory");
		requireThat(client, "cat.client.directory").isNotNull();
		return Path.of(client).toAbsolutePath().normalize().getParent();
	}
}
