package com.holdmyspot.cat.common.optimizer.contract.test;

import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.PromptConfiguration;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations.Location;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.optimizer.inventory.Overlay;
import com.holdmyspot.cat.common.optimizer.workspace.ForkTree;
import com.holdmyspot.cat.common.optimizer.workspace.Workspace;
import com.holdmyspot.cat.common.optimizer.workspace.test.PlainWorktreeLinks;
import com.holdmyspot.cat.common.test.RootedPaths;

import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tests {@link PromptTestLocations}.
 */
public final class PromptTestLocationsTest
{
	/**
	 * The campaign target of the fixtures.
	 */
	private static final Path TARGET = Path.of(".cat/rules/main.md");

	/**
	 * Creates the test.
	 */
	public PromptTestLocationsTest()
	{
	}

	/**
	 * A target's test directory is the one in which the regression scenarios of the target are read: the project rules
	 * map into {@code .cat/tests}, guidance packaged as a module resource maps into the module's test resources
	 * without its top directory, and other guidance maps into {@code .cat/tests} by its project path.
	 */
	@Test
	public void testDirectoryFollowsScenarioLocations()
	{
		// Requirement: R-W11
		requireThat(PromptTestLocations.scenarioDirectory(Path.of(".cat/rules/java/style.md")), "rule").
			isEqualTo(Path.of(".cat/tests/java/style"));
		requireThat(PromptTestLocations.scenarioDirectory(
			Path.of("client/codex/cli/src/main/resources/rules/codex/read-file.md")), "moduleResource").
			isEqualTo(Path.of("client/codex/cli/src/test/resources/codex/read-file"));
		requireThat(PromptTestLocations.scenarioDirectory(Path.of("docs/AGENTS.md")), "otherGuidance").
			isEqualTo(Path.of(".cat/tests/docs/AGENTS"));
	}

	/**
	 * A prompt test that alone cites one scenario of the target's test directory is edited where it lies. A prompt test
	 * that cites nothing, a scenario of other guidance, a scenario that another prompt test also cites, or a scenario
	 * outside the project is created in the target's test directory under its identifier.
	 */
	@Test
	public void editedTestsStayAndOthersAreCreated()
	{
		// Requirement: R-W11
		Contract contract = ContractFixtures.citing(ContractFixtures.contract(), Map.of(
			"formatting", List.of(".cat/tests/main/tone_kept/scenario.md"),
			"plain_list", List.of(".cat/tests/other/list_given/scenario.md")));
		Map<String, Location> locations = PromptTestLocations.of(contract, TARGET);
		requireThat(locations, "locations").isEqualTo(Map.of(
			"formatting", new Location(Path.of(".cat/tests/main/tone_kept"), false),
			"plain_list", new Location(Path.of(".cat/tests/main/plain_list"), true),
			"safety", new Location(Path.of(".cat/tests/main/safety"), true)));

		Contract shared = ContractFixtures.citing(ContractFixtures.contract(), Map.of(
			"formatting", List.of(".cat/tests/main/tone_kept/scenario.md"),
			"plain_list", List.of(".cat/tests/main/tone_kept/scenario.md"),
			"safety", List.of(Path.of("/home/user/.cat/tests/main/asks_first/scenario.md").toAbsolutePath().toString())));
		requireThat(PromptTestLocations.of(shared, TARGET), "shared").isEqualTo(Map.of(
			"formatting", new Location(Path.of(".cat/tests/main/formatting"), true),
			"plain_list", new Location(Path.of(".cat/tests/main/plain_list"), true),
			"safety", new Location(Path.of(".cat/tests/main/safety"), true)));
	}

	/**
	 * The paths that staging excludes are every prompt test's directory and every scenario that a prompt test cites
	 * inside the project: the directory of a {@code scenario.md}, or the scenario file of an earlier format. The files
	 * and directories of a test root that the links of a cited test's {@code workspace/} reach are excluded too, but
	 * not a project file that a link reaches, and so are the target's prompt test configuration and prompt certification
	 * history.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void excludedPathsCoverEveryCitedScenario() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-W11, R-C21
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"project"));
				Path cited = Files.createDirectories(project.resolve(".cat/tests/main/tone_kept"));
				Files.writeString(cited.resolve("scenario.md"), "# Tone kept\n");
				Path workspace = Files.createDirectories(cited.resolve("workspace"));
				Files.createDirectories(project.resolve(".cat/tests/shared"));
				Files.writeString(project.resolve(".cat/tests/shared/a.md"), "Shared\n");
				Files.createDirectories(project.resolve(".cat/tests/main/common"));
				Files.createDirectories(project.resolve("src"));
				Files.writeString(project.resolve("src/x.md"), "Source\n");
				Files.createSymbolicLink(workspace.resolve("a.md"), Path.of("../../../shared/a.md"));
				Files.createSymbolicLink(workspace.resolve("common"), Path.of("../../common"));
				Files.createSymbolicLink(workspace.resolve("x.md"), Path.of("../../../../../src/x.md"));
				Contract contract = ContractFixtures.citing(ContractFixtures.contract(), Map.of(
					"formatting", List.of(".cat/tests/main/tone_kept/scenario.md"),
					"plain_list", List.of(".cat/tests/other/list_given/scenario.md", ".cat/tests/other/old_list.md"),
					"safety", List.of(Path.of("/home/user/.cat/tests/main/asks_first/scenario.md").toAbsolutePath().
						toString())));
				requireThat(PromptTestLocations.excluded(contract, TARGET, project), "excluded").isEqualTo(Set.of(
					Path.of(".cat/tests/main/tone_kept"), Path.of(".cat/tests/main/plain_list"),
					Path.of(".cat/tests/main/safety"), Path.of(".cat/tests/other/list_given"),
					Path.of(".cat/tests/other/old_list.md"), Path.of(".cat/tests/main/common"),
					Path.of(".cat/tests/shared/a.md"), PromptConfiguration.location(TARGET),
					PromptTestLocations.promptCertificationHistory(TARGET),
					PromptTestLocations.earlierPromptCertificationHistory(TARGET)));
			}
		}
	}

	/**
	 * Verifies that a staged trial receives ordinary project files and none of a prompt test's files.
	 *
	 * @throws IOException if the recorded fork or trial source cannot be written
	 */
	@Test
	public void excludesTestFilesFromTrialSource() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "test-files-"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path testDirectory = Path.of(".cat/tests/main/tone_kept");
			Path scenario = testDirectory.resolve("scenario.md");
			Path example = testDirectory.resolve("examples/tone/pass_unchanged/replies.json");
			for (Path file : List.of(TARGET, example))
			{
				Path resolved = project.resolve(file);
				Files.createDirectories(resolved.getParent());
				Files.writeString(resolved, "recorded file");
			}
			Files.writeString(project.resolve(scenario), "# Tone kept\n");
			Contract contract = ContractFixtures.citing(ContractFixtures.contract(),
				Map.of("formatting", List.of(".cat/tests/main/tone_kept/scenario.md")));
			Path storage = root.resolve("campaign");
			ForkTree fork = ForkTree.record(project, storage, Set.of(TARGET, scenario, example));
			Workspace workspace = new Workspace(fork, storage, root.resolve("worktree"), PlainWorktreeLinks.INSTANCE);
			Set<Path> excluded = PromptTestLocations.excluded(contract, TARGET, project);
			Path trial = workspace.stage(Overlay.of(fork.inventory()), excluded);

			requireThat(Files.isRegularFile(trial.resolve(TARGET)), "stagedTarget").isTrue();
			requireThat(Files.exists(trial.resolve(testDirectory)), "stagedPromptTest").isFalse();
		}
	}

	/**
	 * A prompt test that delivery creates holds its own workspace files, so staging excludes only its directory and the
	 * target's prompt test configuration and prompt certification history.
	 *
	 * @throws IOException if a file cannot be read
	 */
	@Test
	public void createdTestsExcludeOnlyTheirDirectories() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-W11, R-C21
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(),
					"project"));
				Contract contract = ContractFixtures.citing(ContractFixtures.contract(), Map.of(
					"formatting", List.of(), "plain_list", List.of(), "safety", List.of()));
				Path target = Path.of("client/codex/cli/src/main/resources/rules/codex/read-file.md");
				Path tests = Path.of("client/codex/cli/src/test/resources");
				requireThat(PromptTestLocations.excluded(contract, target, project), "excluded").isEqualTo(Set.of(
					tests.resolve("codex/read-file/formatting"), tests.resolve("codex/read-file/plain_list"),
					tests.resolve("codex/read-file/safety"), tests.resolve("codex/read-file/prompt.json"),
					tests.resolve("codex/read-file/prompt-certifications.json"),
					tests.resolve("codex/read-file/certifications.json")));
			}
		}
	}

	/**
	 * Verifies that staging fails, instead of leaving out fewer paths, when the {@code workspace/} of a cited prompt
	 * test expands more entries than the limit.
	 *
	 * @throws IOException as expected, because the cited prompt test exceeds the limit
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*reading workspace expands more than 100000 entries.*")
	public void refusesCitedTestOverLimit() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "project"));
			Path directory = Files.createDirectories(project.resolve(".cat/tests/main/tone_kept"));
			Files.writeString(directory.resolve("scenario.md"), "# Tone kept\n");
			writeLinkedWorkspace(project, directory, 101);
			Contract contract = ContractFixtures.citing(ContractFixtures.contract(),
				Map.of("formatting", List.of(".cat/tests/main/tone_kept/scenario.md")));

			PromptTestLocations.excluded(contract, TARGET, project);
		}
	}

	/**
	 * Verifies that several prompt tests that cite one regression scenario take the room for reading its workspace once.
	 *
	 * @throws IOException             if a file cannot be written or read
	 * @throws WorkspaceLimitException never, because the cited workspace is within the limits
	 */
	@Test
	public void readsCitedTestOnceForAllCiters() throws IOException, WorkspaceLimitException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "project"));
			Path directory = Files.createDirectories(project.resolve(".cat/tests/main/tone_kept"));
			Files.writeString(directory.resolve("scenario.md"), "# Tone kept\n");
			// Some 60,000 entries: within the limit once, past it twice
			writeLinkedWorkspace(project, directory, 60);
			List<String> citation = List.of(".cat/tests/main/tone_kept/scenario.md");
			Contract contract = ContractFixtures.citing(ContractFixtures.contract(),
				Map.of("formatting", citation, "plain_list", citation, "safety", citation));

			Set<Path> excluded = PromptTestLocations.excludedForTests(contract.tests(), TARGET, project,
				new WorkspaceReadBudget());

			requireThat(excluded, "excluded").contains(Path.of(".cat/tests/main/shared"));
		}
	}

	/**
	 * Adds to a prompt test a workspace of links to one directory of 1,000 directories, which is
	 * {@code .cat/tests/main/shared} of the project.
	 *
	 * @param project       the project
	 * @param testDirectory the prompt test's directory, in {@code .cat/tests/main}
	 * @param links         the number of links
	 * @throws IOException if the workspace cannot be written
	 */
	private static void writeLinkedWorkspace(Path project, Path testDirectory, int links) throws IOException
	{
		Path shared = project.resolve(".cat/tests/main/shared");
		for (int index = 0; index < 1000; ++index)
			Files.createDirectories(shared.resolve("d" + index));
		Path workspace = Files.createDirectory(testDirectory.resolve("workspace"));
		for (int index = 0; index < links; ++index)
			Files.createSymbolicLink(workspace.resolve("l" + index), Path.of("../../shared"));
	}

	/**
	 * Verifies that a location refuses a directory that starts at a root.
	 *
	 * @param text the directory's text
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedLocation(String text)
	{
		new Location(Path.of(text), true);
	}

	/**
	 * Verifies that a scenario directory is not derived for a target that starts at a root.
	 *
	 * @param text the target's text
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedScenarioTarget(String text)
	{
		PromptTestLocations.scenarioDirectory(Path.of(text));
	}

	/**
	 * Verifies that no test root is derived for a directory that starts at a root.
	 *
	 * @param text the directory's text
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedTestRootDirectory(String text)
	{
		PromptTestLocations.rootOf(Path.of(text));
	}
}
