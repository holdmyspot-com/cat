package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AssertionExamples;
import com.holdmyspot.cat.common.optimizer.contract.ExamplesFile;
import com.holdmyspot.cat.common.optimizer.lint.LintRecordFile;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.RecordedTrial;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.proposal.DraftDirectory;
import com.holdmyspot.cat.common.optimizer.proposal.RegressionScenarios;
import com.holdmyspot.cat.common.test.RootedPaths;

import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Tests {@link DraftDirectory}.
 */
public final class DraftDirectoryTest
{
	/**
	 * Reads values files.
	 */
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/**
	 * The recorded prompt test of the fixture project that lies in its own directory.
	 */
	private static final Path LONG_DOCUMENT = Path.of(".cat/tests/notes/long_document");
	/**
	 * The scenario of {@link #LONG_DOCUMENT}.
	 */
	private static final String SCENARIO = """
		# Long Document

		## Variables

		- **topic**: The topic that the reply summarizes

		## Scenario

		Summarize {{topic}} from `doc.md`.

		## Assertions

		### summary_given

		- **kind**: guard
		- **description**: The reply summarizes {{topic}}.
		""";
	/**
	 * The values file of {@link #LONG_DOCUMENT}.
	 */
	private static final String VALUES = """
		{"format_version": 1, "test_cases": [{"values": {"topic": "tides"}, "expected_outcome": "A summary"}]}
		""";
	/**
	 * A recorded scenario in an earlier format, a file directly in the target's test directory.
	 */
	private static final String LOOSE = """
		# Old Case

		Ask for a summary of the tides and check that the reply gives one.
		""";

	/**
	 * Creates the test.
	 */
	public DraftDirectoryTest()
	{
	}

	/**
	 * Verifies that seeding copies each recorded prompt test of the target into the draft directory at its test path:
	 * its scenario, values file and {@code workspace/} directory with its links, and the shared files that the links
	 * reach, while a scenario in an earlier format becomes the {@code scenario.md} of a directory named after it, and
	 * a recorded test without an examples directory still seeds successfully.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void seedsRecordedTestsAtTheirPaths() throws IOException
	{
		// Requirement: R-L15
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = project(scope);
			Path draft = scope.add(Files.createTempDirectory("draft-"));
			RegressionScenarios scenarios = scenarios(project);

			DraftDirectory.seed(JSON, scenarios, draft);

			requireThat(DraftDirectory.testDirectories(scenarios), "testDirectories").isEqualTo(Map.of(
				".cat/tests/notes/long_document/scenario.md", LONG_DOCUMENT,
				".cat/tests/notes/Old Case.md", Path.of(".cat/tests/notes/old_case")));
			requireThat(files(draft), "files").isEqualTo(List.of(
				".cat/tests/notes/long_document/scenario.md",
				".cat/tests/notes/long_document/values.json",
				".cat/tests/notes/long_document/workspace/doc.md",
				".cat/tests/notes/long_document/workspace/shared.md -> ../../shared/shared.md",
				".cat/tests/notes/old_case/scenario.md",
				".cat/tests/notes/shared/shared.md"));
			requireThat(Files.readString(draft.resolve(LONG_DOCUMENT).resolve("scenario.md")), "scenario").
				isEqualTo(SCENARIO);
			requireThat(Files.readString(draft.resolve(LONG_DOCUMENT).resolve("values.json")), "values").
				isEqualTo(VALUES);
			requireThat(Files.readString(draft.resolve(".cat/tests/notes/old_case/scenario.md")), "loose").
				isEqualTo(LOOSE);
		}
	}

	/**
	 * Verifies that a seeded draft keeps a recorded workspace file executable, so that the draft states the recorded
	 * mode until the contract author changes it.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void seedingKeepsRecordedExecutableFiles() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = project(scope);
			Path recorded = LONG_DOCUMENT.resolve("workspace/doc.md");
			PortableFiles.makeExecutable(project.resolve(recorded));
			Path draft = scope.add(Files.createTempDirectory("draft-"));

			DraftDirectory.seed(JSON, scenarios(project), draft);

			requireThat(PortableFiles.isExecutable(draft.resolve(recorded)), "executable").
				isEqualTo(PortableFiles.hasModes(draft));
		}
	}

	/**
	 * Verifies that seeding a draft from a delivered prompt test whose checkout dropped its empty example directories
	 * recreates each directory that its {@value ExamplesFile#NAME} lists and leaves the file out, so that delivering the
	 * draft unchanged lists the same directories and its examples keep their explicitly empty snapshots.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws ScenarioFormatException if the seeded draft cannot be read
	 */
	@Test
	public void seedingRecreatesListedEmptyDirectories() throws IOException, ScenarioFormatException
	{
		// Requirement: R-L14
		// Requirement: R-L15
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = project(scope);
			Path recorded = project.resolve(LONG_DOCUMENT);
			write(recorded.resolve("examples/summary_given/pass_tides/replies.json"),
				"[[\"The tides of {{topic}} rise twice a day.\"]]\n");
			SortedSet<String> listed = new TreeSet<>(Set.of("summary_given/fail_no_summary/project",
				"summary_given/pass_brief", "summary_given/pass_tides/initial"));
			String listing = listing(listed);
			write(recorded.resolve(ExamplesFile.NAME), listing);
			Path draft = scope.add(Files.createTempDirectory("draft-"));

			DraftDirectory.seed(JSON, scenarios(project), draft);

			Path seeded = draft.resolve(LONG_DOCUMENT);
			requireThat(Files.notExists(seeded.resolve(ExamplesFile.NAME), LinkOption.NOFOLLOW_LINKS),
				"seededExamplesFile").isTrue();
			for (String directory : listed)
				requireEmptyDirectory(seeded.resolve(PromptTestFiles.EXAMPLES).resolve(directory), directory);
			PromptTestFiles files = PromptTestFiles.readScenario(project, draft,
				draft.resolve(PromptTestLocations.rootOf(LONG_DOCUMENT).orElseThrow()), seeded);
			SortedSet<String> delivered = ExamplesFile.emptyDirectories(files.exampleSources().keySet(),
				files.exampleDirectories());
			requireThat(delivered, "delivered").isEqualTo(listed);
			requireThat(listing(delivered), "deliveredListing").isEqualTo(listing);

			Path staged = scope.add(Files.createTempDirectory("staged-"));
			Files.writeString(staged.resolve("doc.md"), "The tides rise twice a day.\n", UTF_8);
			RecordedTrial tides = render(files, "summary_given/pass_tides", staged, scope);
			requireThat(tides.replies(), "tides.replies()").isEqualTo(List.of(List.of(
				"The tides of tides rise twice a day.")));
			requireEmptyDirectory(tides.initialProject(), "tides.initialProject()");
			requireThat(tides.effects(), "tides.effects()").isEqualTo(tides.initialProject());
			RecordedTrial noSummary = render(files, "summary_given/fail_no_summary", staged, scope);
			requireThat(noSummary.initialProject(), "noSummary.initialProject()").isEqualTo(staged);
			requireEmptyDirectory(noSummary.effects(), "noSummary.effects()");
		}
	}

	/**
	 * Verifies that seeding a draft from a delivered prompt test leaves out its {@value LintRecordFile#NAME}, which only
	 * CAT writes, and copies the rest of the prompt test unchanged.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void seedingLeavesOutTheLintRecord() throws IOException
	{
		// Requirement: R-I95
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = project(scope);
			write(project.resolve(LONG_DOCUMENT).resolve(LintRecordFile.NAME), "{}");
			Path draft = scope.add(Files.createTempDirectory("draft-"));

			DraftDirectory.seed(JSON, scenarios(project), draft);

			requireThat(files(draft), "files").isEqualTo(List.of(
				".cat/tests/notes/long_document/scenario.md",
				".cat/tests/notes/long_document/values.json",
				".cat/tests/notes/long_document/workspace/doc.md",
				".cat/tests/notes/long_document/workspace/shared.md -> ../../shared/shared.md",
				".cat/tests/notes/old_case/scenario.md",
				".cat/tests/notes/shared/shared.md"));
		}
	}

	/**
	 * Verifies that seeding refuses a recorded {@value ExamplesFile#NAME} as reading the prompt test does, naming the
	 * file, instead of seeding a draft that loses the directories it lists.
	 *
	 * @throws IOException if the file is refused
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp =
		".*long_document/examples[.]json: the empty directory 'summary_given/pass_tides' holds .*")
	public void seedingRefusesInvalidExamplesFile() throws IOException
	{
		// Requirement: R-L15
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = project(scope);
			Path recorded = project.resolve(LONG_DOCUMENT);
			write(recorded.resolve("examples/summary_given/pass_tides/replies.json"), "[[\"The tides rise.\"]]\n");
			write(recorded.resolve(ExamplesFile.NAME), listing(Set.of("summary_given/pass_tides")));
			Path draft = scope.add(Files.createTempDirectory("draft-"));

			DraftDirectory.seed(JSON, scenarios(project), draft);
		}
	}

	/**
	 * Returns the content that delivery writes to an {@value ExamplesFile#NAME}.
	 *
	 * @param directories the empty example directories
	 * @return the file's content
	 * @throws IOException if the content cannot be written
	 */
	private static String listing(Set<String> directories) throws IOException
	{
		StringWriter out = new StringWriter();
		ExamplesFile.write(JSON, directories, out);
		return out.toString();
	}

	/**
	 * Renders one example of a draft prompt test as its checks do.
	 *
	 * @param files   the draft prompt test's files
	 * @param example the example's directory relative to {@value PromptTestFiles#EXAMPLES}
	 * @param staged  the default initial project
	 * @param scope   removes the scratch directory
	 * @return the rendered example
	 * @throws IOException if the example cannot be rendered
	 */
	private static RecordedTrial render(PromptTestFiles files, String example, Path staged, TemporaryDirectories scope)
		throws IOException
	{
		String prefix = example + "/";
		Map<String, Path> sources = new HashMap<>();
		for (Map.Entry<String, Path> source : files.exampleSources().entrySet())
		{
			if (source.getKey().startsWith(prefix))
				sources.put(source.getKey().substring(prefix.length()), source.getValue());
		}
		Set<String> directories = new HashSet<>();
		for (String directory : files.exampleDirectories())
		{
			if (directory.startsWith(prefix))
				directories.add(directory.substring(prefix.length()));
		}
		Path scratch = scope.add(Files.createTempDirectory("example-"));
		return AssertionExamples.render(JSON, files.scenario().turns().size(),
			ContractFixtures.testCase("A summary", Map.of("topic", "tides")), sources, directories, staged, scratch);
	}

	/**
	 * Requires a directory that exists and holds no entry.
	 *
	 * @param directory the directory
	 * @param name      the name of the value in a failure
	 * @throws IOException if the directory cannot be listed
	 */
	private static void requireEmptyDirectory(Path directory, String name) throws IOException
	{
		requireThat(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS), name + ".isDirectory").isTrue();
		try (Stream<Path> entries = Files.list(directory))
		{
			requireThat(entries.toList(), name).isEmpty();
		}
	}

	/**
	 * Verifies that the directory name of a scenario in an earlier format avoids a recorded prompt test directory and
	 * any other existing directory of the project.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void convertedScenarioAvoidsTakenNames() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = project(scope);
			Files.writeString(project.resolve(".cat/tests/notes/Long Document.md"), LOOSE);
			Files.writeString(project.resolve(".cat/tests/notes/shared.md"), LOOSE);

			Map<String, Path> directories = DraftDirectory.testDirectories(scenarios(project));

			requireThat(directories.get(".cat/tests/notes/Long Document.md"), "longDocument").
				isEqualTo(Path.of(".cat/tests/notes/long_document_2"));
			requireThat(directories.get(".cat/tests/notes/shared.md"), "shared").
				isEqualTo(Path.of(".cat/tests/notes/shared_2"));
		}
	}

	/**
	 * Verifies that a revision's draft directory starts as a copy of the latest proposal's draft directory.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void revisionCopiesTheLatestDraft() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = project(scope);
			Path latest = scope.add(Files.createTempDirectory("latest-"));
			DraftDirectory.seed(JSON, scenarios(project), latest);
			Path created = latest.resolve(".cat/tests/notes/new_case/scenario.md");
			Files.createDirectories(created.getParent());
			Files.writeString(created, SCENARIO);
			Path revision = scope.add(Files.createTempDirectory("revision-"));

			DraftDirectory.copy(latest, revision);

			requireThat(files(revision), "files").isEqualTo(files(latest));
			requireThat(Files.readString(revision.resolve(".cat/tests/notes/new_case/scenario.md")), "created").
				isEqualTo(SCENARIO);
		}
	}

	/**
	 * Verifies that a test revision's draft directory holds a copy of the prompt test that it revises, with the shared
	 * files that its links reach, and no other prompt test.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void testRevisionCopiesOneTest() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = project(scope);
			Path latest = scope.add(Files.createTempDirectory("latest-"));
			DraftDirectory.seed(JSON, scenarios(project), latest);
			Path revision = scope.add(Files.createTempDirectory("revision-"));

			DraftDirectory.copyTest(latest, LONG_DOCUMENT, revision);

			requireThat(files(revision), "files").isEqualTo(List.of(
				".cat/tests/notes/long_document/scenario.md",
				".cat/tests/notes/long_document/values.json",
				".cat/tests/notes/long_document/workspace/doc.md",
				".cat/tests/notes/long_document/workspace/shared.md -> ../../shared/shared.md",
				".cat/tests/notes/shared/shared.md"));
		}
	}

	/**
	 * Verifies that a test revision's result becomes a new draft directory beside the stored one: a copy of it in which
	 * the revised prompt test's directory holds exactly the files that the test revision left, while the stored draft
	 * directory stays unchanged.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void testRevisionReplacesOneTest() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = project(scope);
			Path heldOut = scope.add(Files.createTempDirectory("held_out-"));
			Path seeded = scope.add(Files.createTempDirectory("seeded-"));
			DraftDirectory.seed(JSON, scenarios(project), seeded);
			List<String> confirmedFiles = files(seeded);
			Path stored = DraftDirectory.store(seeded, heldOut);
			Path revision = scope.add(Files.createTempDirectory("revision-"));
			DraftDirectory.copyTest(stored, LONG_DOCUMENT, revision);
			Files.delete(revision.resolve(LONG_DOCUMENT).resolve("workspace/doc.md"));
			write(revision.resolve(LONG_DOCUMENT).resolve("workspace/other.md"), "Other notes.\n");

			Path revised = DraftDirectory.revise(stored, LONG_DOCUMENT, revision);

			requireThat(revised.getParent(), "parent").isEqualTo(stored.getParent());
			requireThat(revised, "revised").isNotEqualTo(stored);
			requireThat(files(revised), "files").isEqualTo(List.of(
				".cat/tests/notes/long_document/scenario.md",
				".cat/tests/notes/long_document/values.json",
				".cat/tests/notes/long_document/workspace/other.md",
				".cat/tests/notes/long_document/workspace/shared.md -> ../../shared/shared.md",
				".cat/tests/notes/old_case/scenario.md",
				".cat/tests/notes/shared/shared.md"));
			requireThat(files(stored), "stored").isEqualTo(confirmedFiles);
		}
	}

	/**
	 * Verifies that a test revision's draft directory receives the shared files that the test's links reach, and
	 * that the files that the test revision changed there are listed: a changed or removed shared file and a new
	 * file, but not a change inside the test's directory.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void listsChangesOutsideTheTest() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = project(scope);
			Path confirmed = scope.add(Files.createTempDirectory("confirmed-"));
			DraftDirectory.seed(JSON, scenarios(project), confirmed);
			Path revision = scope.add(Files.createTempDirectory("revision-"));
			DraftDirectory.copyTest(confirmed, LONG_DOCUMENT, revision);
			Map<Path, Sha256> received = DraftDirectory.sharedFiles(confirmed, LONG_DOCUMENT);
			requireThat(received.keySet(), "received").
				isEqualTo(Set.of(Path.of(".cat/tests/notes/shared/shared.md")));
			requireThat(DraftDirectory.changedOutside(revision, LONG_DOCUMENT, received), "unchanged").isEmpty();

			write(revision.resolve(LONG_DOCUMENT).resolve("workspace/doc.md"), "Changed.\n");
			write(revision.resolve(".cat/tests/notes/shared/shared.md"), "Changed.\n");
			write(revision.resolve(".cat/tests/notes/extra.md"), "New.\n");

			requireThat(DraftDirectory.changedOutside(revision, LONG_DOCUMENT, received), "changed").isEqualTo(List.of(
				Path.of(".cat/tests/notes/extra.md"), Path.of(".cat/tests/notes/shared/shared.md")));

			Files.delete(revision.resolve(".cat/tests/notes/shared/shared.md"));

			requireThat(DraftDirectory.changedOutside(revision, LONG_DOCUMENT, received), "removed").isEqualTo(List.of(
				Path.of(".cat/tests/notes/extra.md"), Path.of(".cat/tests/notes/shared/shared.md")));
		}
	}

	/**
	 * Verifies that storing a draft directory moves it into the held-out directory under a new name, so that a draft
	 * stored earlier stays whole until the caller removes it, and that removing the others keeps only the named one.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void storeMovesDraftIntoHeldOut() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = project(scope);
			Path heldOut = scope.add(Files.createTempDirectory("held_out-"));
			Path first = scope.add(Files.createTempDirectory("first-"));
			DraftDirectory.seed(JSON, scenarios(project), first);
			List<String> seeded = files(first);
			Path second = scope.add(Files.createTempDirectory("second-"));
			DraftDirectory.copy(first, second);

			Path firstStored = DraftDirectory.store(first, heldOut);
			Path secondStored = DraftDirectory.store(second, heldOut);

			requireThat(Files.exists(first), "firstExists").isFalse();
			requireThat(Files.exists(second), "secondExists").isFalse();
			requireThat(firstStored.startsWith(heldOut), "firstInHeldOut").isTrue();
			requireThat(secondStored, "secondStored").isNotEqualTo(firstStored);
			requireThat(files(firstStored), "firstStoredFiles").isEqualTo(seeded);
			requireThat(files(secondStored), "secondStoredFiles").isEqualTo(seeded);

			DraftDirectory.keepOnly(heldOut, secondStored);

			requireThat(Files.exists(firstStored), "firstStoredExists").isFalse();
			requireThat(files(secondStored), "kept").isEqualTo(seeded);
		}
	}

	/**
	 * Verifies that a draft directory stays where the session left it until CAT stores it, so that a session that
	 * reaches its time limit leaves its files for diagnosis.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void unstoredDraftKeepsItsFiles() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = project(scope);
			Path sessionFolder = scope.add(Files.createTempDirectory("session-"));
			Path draft = sessionFolder.resolve(DraftDirectory.name(sessionFolder));
			DraftDirectory.seed(JSON, scenarios(project), draft);
			Path written = draft.resolve(".cat/tests/notes/new_case/scenario.md");
			Files.createDirectories(written.getParent());
			Files.writeString(written, SCENARIO);
			Path heldOut = scope.add(Files.createTempDirectory("held_out-"));

			DraftDirectory.keepOnly(heldOut, heldOut.resolve("drafts/1"));

			requireThat(Files.readString(written), "written").isEqualTo(SCENARIO);
			requireThat(files(draft).size(), "files").isEqualTo(7);
		}
	}

	/**
	 * Verifies that a draft directory's name avoids the files of the session's project.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void nameAvoidsProjectFiles() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = scope.add(Files.createTempDirectory("project-"));
			requireThat(DraftDirectory.name(project), "free").isEqualTo("cat-draft");

			Files.writeString(project.resolve("cat-draft"), "a project file");

			requireThat(DraftDirectory.name(project), "taken").isEqualTo("cat-draft-2");
		}
	}

	/**
	 * Verifies that seeding a draft fails with the limit's message when a workspace exceeds a limit, instead of leaving
	 * out the files that the workspace's links reach.
	 *
	 * @throws IOException if the workspace exceeds a limit, as this test expects
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*workspace nests more than 100 directories.*")
	public void seedRefusesWorkspaceOverLimit() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = overLimitProject(scope);
			Path draft = scope.add(Files.createTempDirectory("draft-"));

			DraftDirectory.seed(JSON, scenarios(project), draft);
		}
	}

	/**
	 * Verifies that copying a prompt test fails with the limit's message when a workspace exceeds a limit, instead of
	 * leaving out the files that the workspace's links reach.
	 *
	 * @throws IOException if the workspace exceeds a limit, as this test expects
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*workspace nests more than 100 directories.*")
	public void copyTestRefusesWorkspaceOverLimit() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = overLimitProject(scope);
			Path draft = scope.add(Files.createTempDirectory("draft-"));

			DraftDirectory.copyTest(project, LONG_DOCUMENT, draft);
		}
	}

	/**
	 * Verifies that hashing the files that drafts receive fails with the limit's message when a workspace exceeds a
	 * limit, instead of leaving out the files that the workspace's links reach.
	 *
	 * @throws IOException if the workspace exceeds a limit, as this test expects
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*workspace nests more than 100 directories.*")
	public void receivedFilesRefusesWorkspaceOverLimit() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = overLimitProject(scope);

			DraftDirectory.receivedFiles(project, List.of(LONG_DOCUMENT));
		}
	}

	/**
	 * Verifies that hashing the files that a prompt test shares fails with the limit's message when a workspace exceeds
	 * a limit, instead of leaving out the files that the workspace's links reach.
	 *
	 * @throws IOException if the workspace exceeds a limit, as this test expects
	 */
	@Test(expectedExceptions = IOException.class,
		expectedExceptionsMessageRegExp = ".*workspace nests more than 100 directories.*")
	public void sharedFilesRefusesWorkspaceOverLimit() throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories())
		{
			Path project = overLimitProject(scope);

			DraftDirectory.sharedFiles(project, LONG_DOCUMENT);
		}
	}

	/**
	 * Creates the fixture project of {@link #project(TemporaryDirectories)} with a workspace that nests one directory
	 * more than the limit.
	 *
	 * @param scope the owner of the project
	 * @return the project
	 * @throws IOException if the project cannot be created
	 */
	private static Path overLimitProject(TemporaryDirectories scope) throws IOException
	{
		Path project = project(scope);
		Files.createDirectories(project.resolve(LONG_DOCUMENT).resolve("workspace/" + "n/".repeat(101)));
		return project;
	}

	/**
	 * Creates the fixture project: a rule with a recorded prompt test in its own directory whose {@code workspace/}
	 * links to a shared file, and a scenario in an earlier format.
	 *
	 * @param scope the temporary directories of the test
	 * @return the project directory
	 * @throws IOException if a file cannot be written
	 */
	private static Path project(TemporaryDirectories scope) throws IOException
	{
		Path project = scope.add(Files.createTempDirectory("project-")).toRealPath();
		write(project.resolve(".cat/rules/notes.md"), "Summarize documents whole.\n");
		write(project.resolve(LONG_DOCUMENT).resolve("scenario.md"), SCENARIO);
		write(project.resolve(LONG_DOCUMENT).resolve("values.json"), VALUES);
		write(project.resolve(LONG_DOCUMENT).resolve("workspace/doc.md"), "The tides rise twice a day.\n");
		write(project.resolve(".cat/tests/notes/shared/shared.md"), "Shared notes.\n");
		Files.createSymbolicLink(project.resolve(LONG_DOCUMENT).resolve("workspace/shared.md"),
			Path.of("../../shared/shared.md"));
		write(project.resolve(".cat/tests/notes/Old Case.md"), LOOSE);
		return project;
	}

	/**
	 * Writes a file, creating its directory.
	 *
	 * @param file    the file
	 * @param content its content
	 * @throws IOException if the file cannot be written
	 */
	private static void write(Path file, String content) throws IOException
	{
		Files.createDirectories(file.getParent());
		Files.writeString(file, content, UTF_8);
	}

	/**
	 * Reads the recorded scenarios of the fixture project's rule.
	 *
	 * @param project the fixture project
	 * @return the scenarios
	 * @throws IOException if a scenario cannot be read
	 */
	private static RegressionScenarios scenarios(Path project) throws IOException
	{
		return RegressionScenarios.read(JSON, project, project).of(project.resolve(".cat/rules/notes.md"));
	}

	/**
	 * Lists the regular files and symbolic links below a directory.
	 *
	 * @param directory the directory
	 * @return each file relative to {@code directory}, with {@code /} separators, followed by {@code  -> } and its
	 *   target for a link, sorted
	 * @throws IOException if the directory cannot be listed
	 */
	private static List<String> files(Path directory) throws IOException
	{
		List<String> files = new ArrayList<>();
		try (Stream<Path> paths = Files.walk(directory))
		{
			for (Path path : paths.toList())
			{
				String relative = directory.relativize(path).toString().replace('\\', '/');
				if (Files.isSymbolicLink(path))
					files.add(relative + " -> " + Files.readSymbolicLink(path).toString().replace('\\', '/'));
				else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
					files.add(relative);
			}
		}
		files.sort(null);
		return files;
	}

	/**
	 * Verifies that copying a prompt test refuses a directory that starts at a root.
	 *
	 * @param text the directory's text
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedDirectoryToCopy(String text) throws IOException
	{
		DraftDirectory.copyTest(Path.of("source"), Path.of(text), Path.of("draft"));
	}

	/**
	 * Verifies that revising a prompt test refuses a directory that starts at a root.
	 *
	 * @param text the directory's text
	 * @throws IOException if a file cannot be read or written
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedDirectoryToRevise(String text) throws IOException
	{
		DraftDirectory.revise(Path.of("stored"), Path.of(text), Path.of("revision"));
	}

	/**
	 * Verifies that listing the shared files of a prompt test refuses a directory that starts at a root.
	 *
	 * @param text the directory's text
	 * @throws IOException if a file cannot be read
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedDirectoryForSharedFiles(String text) throws IOException
	{
		DraftDirectory.sharedFiles(Path.of("stored"), Path.of(text));
	}

	/**
	 * Verifies that listing the changes outside a prompt test refuses a directory that starts at a root.
	 *
	 * @param text the directory's text
	 * @throws IOException if a file cannot be read
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedDirectoryForChangesOutside(String text) throws IOException
	{
		DraftDirectory.changedOutside(Path.of("revision"), Path.of(text), Map.of());
	}
}
