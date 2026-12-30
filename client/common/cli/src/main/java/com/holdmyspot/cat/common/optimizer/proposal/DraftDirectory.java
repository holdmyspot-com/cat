package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.ExamplesFile;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.ValuesFile;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintRecordFile;
import com.holdmyspot.cat.common.runner.ResultProjectLinks;
import com.holdmyspot.cat.common.secrets.DraftDirectorySecrets;
import com.holdmyspot.cat.common.secrets.WorkspaceReadBudgetSecrets;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Stream;

import tools.jackson.databind.json.JsonMapper;

/**
 * The directory in which a contract author writes the prompt tests of its proposal as files, each at its path relative
 * to the project: the prompt test's {@value PromptTestFiles#SCENARIO}, its {@value PromptTestFiles#WORKSPACE}
 * directory and its values file, and the files and directories of a test root that the symbolic links of its
 * {@value PromptTestFiles#WORKSPACE} directory reach.
 * <p>
 * Before a contract author session, CAT seeds a new draft directory with the recorded prompt tests of the target, or
 * copies the latest proposal's draft directory for a revision, or copies one prompt test for a test revision. When
 * the session ends with a valid proposal, CAT stores the draft directory in the campaign's held-out directory, because
 * its values files hold the expected outcomes of both parts.
 * <p>
 * Only directories, regular files and symbolic links are copied. A copied link keeps its target text and is never
 * followed, so that a copy never reads or writes outside the directory it copies.
 * <p>
 * {@link WorkspaceReadBudget} limits how many entries and bytes a directory that is copied, hashed or checked may hold.
 * The operations of this class that read a draft directory as a whole, or one prompt test's directory, refuse one that
 * exceeds a limit before they read its files.
 */
public final class DraftDirectory
{
	/**
	 * Restores the draft links which a nested session returned as declarations.
	 *
	 * @param project the returned project directory
	 * @param name the draft directory's name
	 * @throws InvalidProposalException if the returned declarations are invalid or cannot be restored
	 */
	static void restoreReturnedLinks(Path project, String name) throws InvalidProposalException
	{
		try
		{
			ResultProjectLinks.restore(project, name);
		}
		catch (IOException e)
		{
			InvalidProposalException invalid = new InvalidProposalException(List.of(e.toString()));
			invalid.initCause(e);
			throw invalid;
		}
	}

	/**
	 * The name of the draft directory when the session's project does not already hold a file by that name.
	 */
	public static final String NAME = "cat-draft";
	/**
	 * The start of the draft directory's name when the project already holds {@link #NAME}.
	 */
	private static final String STEM = "cat-draft-";
	/**
	 * The directory of the held-out directory that holds the stored draft directories.
	 */
	private static final String DRAFTS = "drafts";
	/**
	 * The file name suffix of a scenario in an earlier format.
	 */
	private static final String MARKDOWN = ".md";

	static
	{
		DraftDirectorySecrets.setDraftDirectoryAccess(DraftDirectory::copy);
	}

	/**
	 * Prevents construction.
	 */
	private DraftDirectory()
	{
	}

	/**
	 * Returns the name of a session's draft directory: {@link #NAME}, or the first of {@code cat-draft-2},
	 * {@code cat-draft-3} and so on that the project does not hold, so that the session never writes over a project
	 * file.
	 *
	 * @param project the session's project as it was before CAT added the session's files
	 * @return the directory name, relative to the project
	 * @throws NullPointerException if {@code project} is null
	 */
	public static String name(Path project)
	{
		requireThat(project, "project").isNotNull();
		String name = NAME;
		for (int suffix = 2; Files.exists(project.resolve(name), LinkOption.NOFOLLOW_LINKS); ++suffix)
			name = STEM + suffix;
		return name;
	}

	/**
	 * Returns the directory of each recorded prompt test of the target in a draft directory. A prompt test in its own
	 * directory keeps that directory. A scenario in an earlier format, a Markdown file directly in the target's test
	 * directory, becomes the {@value PromptTestFiles#SCENARIO} of a directory beside it named after the file in
	 * lowercase words joined by underscores, followed by {@code _2}, {@code _3} and so on if a recorded prompt test or
	 * another file of the project already has that name. A scenario outside the project, such as one of the user's
	 * rules, has no directory.
	 *
	 * @param scenarios the recorded scenarios of the target
	 * @return each test directory relative to the project, by the citation of its recorded scenario, in citation order
	 * @throws NullPointerException if {@code scenarios} is null
	 */
	public static Map<String, Path> testDirectories(RegressionScenarios scenarios)
	{
		requireThat(scenarios, "scenarios").isNotNull();
		Map<String, Path> directories = new LinkedHashMap<>();
		Set<Path> taken = new HashSet<>();
		for (RegressionScenarios.Scenario scenario : scenarios.scenarios())
		{
			Path citation = Path.of(scenario.citation());
			if (!PortablePaths.isRooted(citation) && isCaseScenario(citation))
			{
				directories.put(scenario.citation(), citation.getParent());
				taken.add(citation.getParent());
			}
		}
		Map<String, Path> ordered = new LinkedHashMap<>();
		for (RegressionScenarios.Scenario scenario : scenarios.scenarios())
		{
			Path citation = Path.of(scenario.citation());
			if (PortablePaths.isRooted(citation))
				continue;
			Path directory = directories.get(scenario.citation());
			if (directory == null)
			{
				directory = convertedDirectory(scenarios.project(), citation, taken);
				taken.add(directory);
			}
			ordered.put(scenario.citation(), directory);
		}
		return ordered;
	}

	/**
	 * Indicates whether a citation names the {@value PromptTestFiles#SCENARIO} of a prompt test directory.
	 *
	 * @param citation the citation, relative to the project
	 * @return {@code true} if the file is a {@value PromptTestFiles#SCENARIO} inside a directory
	 */
	private static boolean isCaseScenario(Path citation)
	{
		return citation.getFileName().toString().equals(PromptTestFiles.SCENARIO) && citation.getParent() != null;
	}

	/**
	 * Returns the directory into which a scenario in an earlier format is converted.
	 *
	 * @param project  the project
	 * @param citation the scenario's file, relative to the project
	 * @param taken    the directories that other prompt tests already have
	 * @return the directory, relative to the project
	 */
	private static Path convertedDirectory(Path project, Path citation, Set<Path> taken)
	{
		String file = citation.getFileName().toString();
		if (file.endsWith(MARKDOWN))
			file = file.substring(0, file.length() - MARKDOWN.length());
		String stem = snakeCase(file);
		Path parent = citation.getParent();
		Path directory = resolve(parent, stem);
		for (int suffix = 2; taken.contains(directory) ||
			Files.exists(project.resolve(directory), LinkOption.NOFOLLOW_LINKS); ++suffix)
		{
			directory = resolve(parent, stem + "_" + suffix);
		}
		return directory;
	}

	/**
	 * Returns a name in lowercase words joined by underscores, the form of a prompt test's identifier.
	 *
	 * @param name a file or directory name
	 * @return the name's runs of letters and digits in lowercase, joined by underscores, or {@code scenario} if it has
	 *   none
	 */
	static String snakeCase(String name)
	{
		String snake = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
		if (snake.isEmpty())
			return "scenario";
		return snake;
	}

	/**
	 * Resolves a name against a directory that may be absent.
	 *
	 * @param parent the directory, or {@code null} for the project root
	 * @param name   the name
	 * @return the path
	 */
	private static Path resolve(Path parent, String name)
	{
		if (parent == null)
			return Path.of(name);
		return parent.resolve(name);
	}

	/**
	 * Copies the recorded prompt tests of the target into a new draft directory, each at its directory as
	 * {@link #testDirectories(RegressionScenarios)} returns it, with the files and directories of a test root that its
	 * links reach. A checkout drops an empty directory, so seeding recreates each example directory that a prompt
	 * test's {@value ExamplesFile#NAME} lists and leaves the file out: in a draft, the empty directories are their own
	 * record. Seeding also leaves out each test's {@value LintRecordFile#NAME}, which only CAT writes.
	 *
	 * @param json      the JSON mapper that reads a prompt test's {@value ExamplesFile#NAME}
	 * @param scenarios the recorded scenarios of the target
	 * @param draft     the draft directory, which need not exist
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a file cannot be read or written, a prompt test's {@value ExamplesFile#NAME} is
	 *                              refused as reading the prompt test refuses it, or a prompt test's directory or
	 *                              workspace exceeds a limit
	 */
	public static void seed(JsonMapper json, RegressionScenarios scenarios, Path draft) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(draft, "draft").isNotNull();
		Map<String, Path> directories = testDirectories(scenarios);
		Files.createDirectories(draft);
		Path project = scenarios.project();
		for (RegressionScenarios.Scenario scenario : scenarios.scenarios())
		{
			Path directory = directories.get(scenario.citation());
			if (directory == null)
				continue;
			Path citation = Path.of(scenario.citation());
			if (isCaseScenario(citation))
				seedTest(json, project, directory, draft);
			else
			{
				Path converted = Files.createDirectories(draft.resolve(directory));
				Files.writeString(converted.resolve(PromptTestFiles.SCENARIO), scenario.content());
			}
		}
	}

	/**
	 * Copies one recorded prompt test into a draft directory, recreating the example directories that its
	 * {@value ExamplesFile#NAME} lists.
	 *
	 * @param json          the JSON mapper that reads the file
	 * @param project       the project
	 * @param testDirectory the prompt test's directory, relative to the project
	 * @param draft         the draft directory
	 * @throws IOException if a file cannot be read or written, the prompt test's {@value ExamplesFile#NAME} is refused,
	 *                     or its directory or workspace exceeds a limit
	 */
	private static void seedTest(JsonMapper json, Path project, Path testDirectory, Path draft) throws IOException
	{
		Set<String> listed;
		try
		{
			listed = PromptTestFiles.listedExampleDirectories(json, project, project.resolve(testDirectory));
		}
		catch (ScenarioFormatException e)
		{
			throw new IOException(e.getMessage(), e);
		}
		copyTest(project, testDirectory, draft);
		Path examples = draft.resolve(testDirectory).resolve(PromptTestFiles.EXAMPLES);
		for (String directory : listed)
			Files.createDirectories(examples.resolve(directory));
	}

	/**
	 * Copies a draft directory into a new one, for a revision of its proposal.
	 *
	 * @param source the draft directory to copy
	 * @param draft  the new draft directory, which need not exist
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a file cannot be read or written, or {@code source} exceeds a limit
	 */
	public static void copy(Path source, Path draft) throws IOException
	{
		copy(source, draft, new WorkspaceReadBudget());
	}

	/**
	 * Copies a draft directory into a new one, as {@link #copy(Path, Path)} does, within the limits of a budget.
	 *
	 * @param source the draft directory to copy
	 * @param draft  the new draft directory, which need not exist
	 * @param budget the budget that limits the entries and bytes of {@code source}
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a file cannot be read or written, or {@code source} exceeds a limit
	 */
	private static void copy(Path source, Path draft, WorkspaceReadBudget budget) throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(draft, "draft").isNotNull();
		requireThat(budget, "budget").isNotNull();
		requireWithinLimits(source, budget);
		copyTree(source, draft);
	}

	/**
	 * Copies one prompt test into a draft directory: its directory and the files and directories of a test root that the
	 * links of its {@value PromptTestFiles#WORKSPACE} directory reach. A link that is refused, or whose target
	 * {@code source} does not hold, adds nothing: checking the draft directory reports it. The copy leaves out the
	 * {@value ExamplesFile#NAME} and {@value LintRecordFile#NAME} that CAT owns.
	 *
	 * @param source        the directory that holds the prompt test at its path, such as the project or another
	 *                      draft directory
	 * @param testDirectory the prompt test's directory, relative to {@code source}
	 * @param draft         the draft directory, which need not exist
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code testDirectory} is absolute
	 * @throws IOException              if a file cannot be read or written, or the prompt test's directory or
	 *                                  workspace exceeds a limit
	 */
	public static void copyTest(Path source, Path testDirectory, Path draft) throws IOException
	{
		copyTest(source, testDirectory, draft, true);
	}

	/**
	 * Copies the files needed to revise a test. The earlier assertion examples stay in the stored draft.
	 *
	 * @param source        the stored draft directory
	 * @param testDirectory the prompt test's directory relative to the stored draft directory
	 * @param draft         the new revision draft directory
	 * @throws IOException if a file cannot be read or written, or the prompt test's directory or workspace exceeds a
	 *                     limit
	 */
	static void copyTestForRevision(Path source, Path testDirectory, Path draft) throws IOException
	{
		copyTest(source, testDirectory, draft, false);
	}

	/**
	 * Copies a prompt test and the files that its workspace links reach.
	 *
	 * @param source          the directory that holds the prompt test
	 * @param testDirectory   the prompt test's directory relative to the source
	 * @param draft           the new draft directory
	 * @param includeExamples whether to copy the prompt test's assertion examples
	 * @throws IOException if a file cannot be read or written, or the prompt test's directory or workspace exceeds a
	 *                     limit
	 */
	private static void copyTest(Path source, Path testDirectory, Path draft, boolean includeExamples)
		throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(PortablePaths.isRooted(testDirectory), "isRooted(testDirectory)").isFalse();
		requireThat(draft, "draft").isNotNull();
		Path test = source.resolve(testDirectory);
		requireWithinLimits(test);
		Path examples = test.resolve(PromptTestFiles.EXAMPLES);
		Path examplesFile = test.resolve(ExamplesFile.NAME);
		Path lintFile = test.resolve(LintRecordFile.NAME);
		copyTree(test, draft.resolve(testDirectory),
			path -> path.equals(examplesFile) || path.equals(lintFile) ||
				!includeExamples && path.startsWith(examples));
		for (Path shared : linkedTargets(source, testDirectory))
			copyEntry(source.resolve(shared), draft.resolve(shared));
	}

	/**
	 * Creates a draft directory beside a stored one that holds a test revision's result: a copy of the stored draft
	 * directory in which the revised prompt test's directory holds the files that the test revision left. The stored
	 * draft directory lies in the held-out directory, so the new one does too, and it stays unchanged.
	 *
	 * @param stored        the stored draft directory that holds the confirmed prompt tests
	 * @param testDirectory the revised prompt test's directory, relative to the draft directories
	 * @param revision      the test revision's draft directory
	 * @return the new draft directory
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code testDirectory} is absolute
	 * @throws IOException              if a file cannot be read or written, or {@code stored} or {@code revision}
	 *                                  exceeds a limit
	 */
	public static Path revise(Path stored, Path testDirectory, Path revision) throws IOException
	{
		requireThat(PortablePaths.isRooted(testDirectory), "isRooted(testDirectory)").isFalse();
		return revise(stored, List.of(testDirectory), revision);
	}

	/**
	 * Creates a draft directory beside a stored one that holds the result of a session that revised prompt tests: a
	 * copy of the stored draft directory in which each revised prompt test's directory holds the files that the
	 * session left. The stored draft directory lies in the held-out directory, so the new one does too, and it stays
	 * unchanged.
	 *
	 * @param stored          the stored draft directory that holds the confirmed prompt tests
	 * @param testDirectories the revised prompt tests' directories, relative to the draft directories
	 * @param revision        the session's draft directory
	 * @return the new draft directory
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if a directory of {@code testDirectories} is absolute
	 * @throws IOException              if a file cannot be read or written, or {@code stored} or {@code revision}
	 *                                  exceeds a limit
	 */
	public static Path revise(Path stored, Collection<Path> testDirectories, Path revision) throws IOException
	{
		return revise(stored, testDirectories, revision, List.of());
	}

	/**
	 * Creates a draft directory beside a stored one that holds the result of a lint repair round: a copy of the stored
	 * draft directory in which each revised prompt test's directory holds the files that the session left, with each
	 * disposable fixture that the round added to a test's workspace. The stored draft directory lies in the held-out
	 * directory, so the new one does too, and it stays unchanged.
	 *
	 * @param stored          the stored draft directory that holds the confirmed prompt tests
	 * @param testDirectories the revised prompt tests' directories, relative to the draft directories
	 * @param revision        the session's draft directory
	 * @param fixtures        the regular files that the session added, relative to the draft directories
	 * @return the new draft directory
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if a directory of {@code testDirectories} or a fixture is absolute
	 * @throws IOException              if a file cannot be read or written, or {@code stored} or {@code revision}
	 *                                  exceeds a limit
	 */
	public static Path revise(Path stored, Collection<Path> testDirectories, Path revision,
		Collection<Path> fixtures) throws IOException
	{
		requireThat(stored, "stored").isNotNull();
		requireThat(testDirectories, "testDirectories").isNotNull();
		for (Path testDirectory : testDirectories)
			requireThat(PortablePaths.isRooted(testDirectory), "isRooted(testDirectory)").isFalse();
		requireThat(revision, "revision").isNotNull();
		requireThat(fixtures, "fixtures").isNotNull();
		for (Path fixture : fixtures)
			requireThat(PortablePaths.isRooted(fixture), "isRooted(fixture)").isFalse();
		requireWithinLimits(stored);
		requireWithinLimits(revision);
		Path revised = unused(stored.getParent());
		List<Path> replaced = new ArrayList<>();
		for (Path testDirectory : testDirectories)
		{
			copyTree(revision.resolve(testDirectory), revised.resolve(testDirectory));
			replaced.add(stored.resolve(testDirectory));
		}
		copyTree(stored, revised, path -> replaced.stream().anyMatch(path::startsWith));
		for (Path fixture : fixtures)
			copyEntry(revision.resolve(fixture.toString()), revised.resolve(fixture.toString()));
		return revised;
	}

	/**
	 * Creates a draft directory beside a stored one that holds the result of a session that added test cases to
	 * prompt tests: a copy of the stored draft directory in which each prompt test's {@value ValuesFile#NAME} is the
	 * file that the session left. Every other file, such as the tests' assertion examples, is the stored one. The
	 * stored draft directory lies in the held-out directory, so the new one does too, and it stays unchanged.
	 *
	 * @param stored          the stored draft directory that holds the prompt tests
	 * @param testDirectories the directories of the prompt tests that received test cases, relative to the draft
	 *                        directories
	 * @param revision        the session's draft directory
	 * @return the new draft directory
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if a directory of {@code testDirectories} is absolute
	 * @throws IOException              if a file cannot be read or written, or {@code stored} or {@code revision}
	 *                                  exceeds a limit
	 */
	public static Path reviseValues(Path stored, Collection<Path> testDirectories, Path revision) throws IOException
	{
		requireThat(stored, "stored").isNotNull();
		requireThat(testDirectories, "testDirectories").isNotNull();
		for (Path testDirectory : testDirectories)
			requireThat(PortablePaths.isRooted(testDirectory), "isRooted(testDirectory)").isFalse();
		requireThat(revision, "revision").isNotNull();
		requireWithinLimits(stored);
		requireWithinLimits(revision);
		Path revised = unused(stored.getParent());
		copyTree(stored, revised);
		for (Path testDirectory : testDirectories)
		{
			Path values = testDirectory.resolve(ValuesFile.NAME);
			Files.copy(revision.resolve(values), revised.resolve(values), StandardCopyOption.REPLACE_EXISTING);
		}
		return revised;
	}

	/**
	 * Returns the files that copying prompt tests into a lint repair round's draft directory places there: the files
	 * of each test's directory that {@link #copyTestForRevision(Path, Path, Path)} copies, and the files of a test root
	 * that the links of its {@value PromptTestFiles#WORKSPACE} directory reach.
	 *
	 * @param stored          the stored draft directory that holds the prompt tests
	 * @param testDirectories the prompt tests' directories, relative to {@code stored}
	 * @return the hash of each file, by its path relative to {@code stored}
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if a directory of {@code testDirectories} is absolute
	 * @throws IOException              if a file cannot be read, or {@code stored} or a workspace exceeds a limit
	 */
	public static Map<Path, Sha256> receivedFiles(Path stored, Collection<Path> testDirectories) throws IOException
	{
		requireThat(stored, "stored").isNotNull();
		requireThat(testDirectories, "testDirectories").isNotNull();
		requireWithinLimits(stored);
		Map<Path, Sha256> files = new TreeMap<>();
		for (Path testDirectory : testDirectories)
		{
			requireThat(PortablePaths.isRooted(testDirectory), "isRooted(testDirectory)").isFalse();
			Path examples = testDirectory.resolve(PromptTestFiles.EXAMPLES);
			Path examplesFile = testDirectory.resolve(ExamplesFile.NAME);
			Path lintFile = testDirectory.resolve(LintRecordFile.NAME);
			for (Path file : regularFiles(stored.resolve(testDirectory)))
			{
				Path path = testDirectory.resolve(file.toString()).normalize();
				if (!path.startsWith(examples) && !path.equals(examplesFile) && !path.equals(lintFile))
					files.put(path, Sha256.of(Files.readAllBytes(stored.resolve(path))));
			}
			for (Path shared : linkedTargets(stored, testDirectory))
			{
				for (Path file : regularFiles(stored.resolve(shared)))
				{
					Path path = shared.resolve(file.toString()).normalize();
					files.put(path, Sha256.of(Files.readAllBytes(stored.resolve(path))));
				}
			}
		}
		return files;
	}

	/**
	 * Returns the files that copying a prompt test into a test revision's draft directory places outside the test's
	 * directory: the files of a test root that the links of its {@value PromptTestFiles#WORKSPACE} directory reach.
	 *
	 * @param stored        the stored draft directory that holds the prompt test
	 * @param testDirectory the prompt test's directory, relative to {@code stored}
	 * @return the hash of each file, by its path relative to {@code stored}
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code testDirectory} is absolute
	 * @throws IOException              if a file cannot be read, or {@code stored} or the workspace exceeds a limit
	 */
	public static Map<Path, Sha256> sharedFiles(Path stored, Path testDirectory) throws IOException
	{
		requireThat(stored, "stored").isNotNull();
		requireThat(PortablePaths.isRooted(testDirectory), "isRooted(testDirectory)").isFalse();
		requireWithinLimits(stored);
		Map<Path, Sha256> files = new TreeMap<>();
		for (Path shared : linkedTargets(stored, testDirectory))
		{
			for (Path file : regularFiles(stored.resolve(shared)))
			{
				Path path = shared.resolve(file.toString()).normalize();
				if (!path.startsWith(testDirectory))
					files.put(path, Sha256.of(Files.readAllBytes(stored.resolve(path))));
			}
		}
		return files;
	}

	/**
	 * Returns the files that a test revision changed outside the directory of the prompt test that it revises: each
	 * file of its draft directory there that it did not receive or holds with other content, and each file that it
	 * received there and removed.
	 *
	 * @param revision      the test revision's draft directory
	 * @param testDirectory the revised prompt test's directory, relative to the draft directory
	 * @param received      the files that the draft directory received outside the test's directory, as
	 *                      {@link #sharedFiles(Path, Path)} returns them
	 * @return the changed files, relative to the draft directory, sorted
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code testDirectory} is absolute
	 * @throws IOException              if a file cannot be read, or {@code revision} exceeds a limit
	 */
	public static List<Path> changedOutside(Path revision, Path testDirectory, Map<Path, Sha256> received)
		throws IOException
	{
		requireThat(PortablePaths.isRooted(testDirectory), "isRooted(testDirectory)").isFalse();
		return changedOutside(revision, List.of(testDirectory), received);
	}

	/**
	 * Returns the files that a session changed outside the directories of the prompt tests that it revised: each file
	 * of its draft directory there that it did not receive or holds with other content, and each file that it
	 * received there and removed.
	 *
	 * @param revision        the session's draft directory
	 * @param testDirectories the revised prompt tests' directories, relative to the draft directory
	 * @param received        the files that the draft directory received outside those directories, such as
	 *                        {@link #receivedFiles(Path, Collection)} returns them
	 * @return the changed files, relative to the draft directory, sorted
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if a directory of {@code testDirectories} is absolute
	 * @throws IOException              if a file cannot be read, or {@code revision} exceeds a limit
	 */
	public static List<Path> changedOutside(Path revision, Collection<Path> testDirectories,
		Map<Path, Sha256> received) throws IOException
	{
		requireThat(revision, "revision").isNotNull();
		requireThat(testDirectories, "testDirectories").isNotNull();
		for (Path testDirectory : testDirectories)
			requireThat(PortablePaths.isRooted(testDirectory), "isRooted(testDirectory)").isFalse();
		requireThat(received, "received").isNotNull();
		requireWithinLimits(revision);
		Set<Path> paths = new TreeSet<>(regularFiles(revision));
		paths.addAll(received.keySet());
		List<Path> changed = new ArrayList<>();
		for (Path path : paths)
		{
			if (testDirectories.stream().anyMatch(path::startsWith))
				continue;
			Sha256 expected = received.get(path);
			Path file = revision.resolve(path);
			if (expected == null || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) ||
				!expected.equals(Sha256.of(Files.readAllBytes(file))))
			{
				changed.add(path);
			}
		}
		return changed;
	}

	/**
	 * Returns the files and directories of a test root that the links of a prompt test reach in a tree.
	 *
	 * @param tree          the directory that holds the prompt test at its path relative to the project
	 * @param testDirectory the prompt test's directory, relative to {@code tree}
	 * @return the targets, relative to {@code tree}, or an empty set if a link is refused or its target is missing from
	 *   {@code tree}
	 * @throws IOException if a file cannot be read, or the workspace exceeds a limit on what reading it expands
	 */
	private static Set<Path> linkedTargets(Path tree, Path testDirectory) throws IOException
	{
		try
		{
			return PromptTestFiles.linkedTargets(tree, tree, testDirectory);
		}
		catch (WorkspaceLimitException e)
		{
			// An empty set would leave the shared files out of a copy or a set of hashes that the caller takes as whole
			throw new IOException(e.getMessage(), e);
		}
		catch (ScenarioFormatException _)
		{
			return Set.of();
		}
	}

	/**
	 * Returns the regular files at or below a path.
	 *
	 * @param directory the regular file or directory, which need not exist
	 * @return each file, relative to {@code directory}; an empty path names {@code directory} itself
	 * @throws IOException if the directory cannot be read
	 */
	private static List<Path> regularFiles(Path directory) throws IOException
	{
		if (Files.isRegularFile(directory, LinkOption.NOFOLLOW_LINKS))
			return List.of(Path.of(""));
		if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
			return List.of();
		try (Stream<Path> walk = Files.walk(directory))
		{
			return walk.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)).
				map(directory::relativize).toList();
		}
	}

	/**
	 * Requires a directory to be within the limits that {@link WorkspaceReadBudget} sets.
	 *
	 * @param directory the directory, which need not exist
	 * @throws IOException if the directory exceeds a limit, or cannot be read
	 */
	private static void requireWithinLimits(Path directory) throws IOException
	{
		requireWithinLimits(directory, new WorkspaceReadBudget());
	}

	/**
	 * Requires a directory to be within the limits of a budget.
	 *
	 * @param directory the directory, which need not exist
	 * @param budget    the budget that limits its entries and bytes
	 * @throws IOException if the directory exceeds a limit, or cannot be read
	 */
	private static void requireWithinLimits(Path directory, WorkspaceReadBudget budget) throws IOException
	{
		Optional<String> problem = sizeProblem(directory, budget);
		if (problem.isPresent())
			throw new IOException(problem.get());
	}

	/**
	 * Requires a session's draft directory to be within the limits that {@link WorkspaceReadBudget} sets, so that the
	 * session's result can be checked.
	 *
	 * @param draft the draft directory, which need not exist
	 * @throws InvalidProposalException if the directory exceeds a limit
	 * @throws UncheckedIOException     if the directory cannot be read
	 */
	static void requireCheckable(Path draft) throws InvalidProposalException
	{
		Optional<String> problem;
		try
		{
			problem = sizeProblem(draft, new WorkspaceReadBudget());
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		if (problem.isPresent())
			throw new InvalidProposalException(List.of(problem.get()));
	}

	/**
	 * Returns why a directory holds too much to be read, as a budget limits it.
	 *
	 * @param directory the directory, which need not exist
	 * @param budget    the budget that limits its entries and bytes
	 * @return the problem, which names the directory and the limit that it exceeds, or empty if the directory does not
	 *   exceed a limit or does not exist
	 * @throws IOException if the directory cannot be read
	 */
	private static Optional<String> sizeProblem(Path directory, WorkspaceReadBudget budget) throws IOException
	{
		if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
			return Optional.empty();
		try
		{
			WorkspaceReadBudgetSecrets.getWorkspaceReadBudgetAccess().requireFolderWithinLimits(budget, directory,
				directory.toString());
			return Optional.empty();
		}
		catch (WorkspaceLimitException e)
		{
			return Optional.of(e.getMessage());
		}
	}

	/**
	 * Copies a regular file, or the directories, regular files and links below a directory, keeping a file that the
	 * target already holds.
	 *
	 * @param source the regular file or directory to copy, which need not exist
	 * @param target the copy
	 * @throws IOException if a file cannot be read or written
	 */
	private static void copyEntry(Path source, Path target) throws IOException
	{
		if (Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS))
		{
			if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS))
			{
				Files.createDirectories(target.getParent());
				Files.copy(source, target);
			}
			return;
		}
		copyTree(source, target);
	}

	/**
	 * Copies the directories, regular files and links below a directory, keeping a file that the target already holds.
	 *
	 * @param source the directory to copy, which need not exist
	 * @param target the copy
	 * @throws IOException if a file cannot be read or written
	 */
	private static void copyTree(Path source, Path target) throws IOException
	{
		copyTree(source, target, _ -> false);
	}

	/**
	 * Copies the directories, regular files and links below a directory, keeping a file that the target already holds
	 * and leaving out the paths that a filter selects. A link is copied as a link with the same target text.
	 *
	 * @param source the directory to copy, which need not exist
	 * @param target the copy
	 * @param skip   selects the paths below {@code source} that are left out
	 * @throws IOException if a file cannot be read or written
	 */
	private static void copyTree(Path source, Path target, Predicate<Path> skip) throws IOException
	{
		if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS))
			return;
		List<Path> paths;
		try (Stream<Path> walk = Files.walk(source))
		{
			paths = walk.toList();
		}
		for (Path path : paths)
		{
			if (skip.test(path))
				continue;
			BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class,
				LinkOption.NOFOLLOW_LINKS);
			Path copy = target.resolve(source.relativize(path).toString());
			if (attributes.isDirectory())
				Files.createDirectories(copy);
			else if ((attributes.isRegularFile() || attributes.isSymbolicLink()) &&
				!Files.exists(copy, LinkOption.NOFOLLOW_LINKS))
			{
				Files.copy(path, copy, LinkOption.NOFOLLOW_LINKS);
			}
		}
	}

	/**
	 * Moves a draft directory into a held-out directory under a name that no stored draft directory has, so that a
	 * draft directory stored earlier stays whole until the proposal that names the new one replaces the stored
	 * proposal.
	 *
	 * @param draft   the draft directory
	 * @param heldOut the campaign's held-out directory
	 * @return the stored draft directory
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the directory cannot be moved
	 */
	public static Path store(Path draft, Path heldOut) throws IOException
	{
		requireThat(draft, "draft").isNotNull();
		requireThat(heldOut, "heldOut").isNotNull();
		Path stored = unused(heldOut.resolve(DRAFTS));
		try
		{
			Files.move(draft, stored);
		}
		catch (DirectoryNotEmptyException _)
		{
			// A directory moves to another file store only by copying its entries
			copyTree(draft, stored);
			TemporaryDirectories.deleteRecursively(draft);
		}
		return stored;
	}

	/**
	 * Returns a path for a new stored draft directory: the first of {@code 1}, {@code 2} and so on that a directory
	 * does not hold.
	 *
	 * @param drafts the directory that holds the stored draft directories, which this method creates if it does not
	 *               exist
	 * @return the path, which does not exist
	 * @throws IOException if {@code drafts} cannot be created
	 */
	private static Path unused(Path drafts) throws IOException
	{
		Files.createDirectories(drafts);
		Path stored = drafts.resolve("1");
		for (int number = 2; Files.exists(stored, LinkOption.NOFOLLOW_LINKS); ++number)
			stored = drafts.resolve(String.valueOf(number));
		return stored;
	}

	/**
	 * Removes every draft directory stored in a held-out directory except one.
	 *
	 * @param heldOut the campaign's held-out directory
	 * @param kept    the stored draft directory to keep
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if a directory cannot be removed
	 */
	public static void keepOnly(Path heldOut, Path kept) throws IOException
	{
		requireThat(heldOut, "heldOut").isNotNull();
		requireThat(kept, "kept").isNotNull();
		Path drafts = heldOut.resolve(DRAFTS);
		if (!Files.isDirectory(drafts))
			return;
		List<Path> stored;
		try (Stream<Path> children = Files.list(drafts))
		{
			stored = children.toList();
		}
		for (Path directory : stored)
		{
			if (!directory.equals(kept))
				TemporaryDirectories.deleteRecursively(directory);
		}
	}
}
