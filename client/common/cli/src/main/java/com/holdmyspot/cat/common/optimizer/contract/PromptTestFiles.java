package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.StubDirectory;
import com.holdmyspot.cat.common.git.GitDirectoryName;
import com.holdmyspot.cat.common.secrets.PromptTestFilesSecrets;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;

import tools.jackson.databind.json.JsonMapper;

/**
 * Holds a prompt test's scenario, workspace files, assertion examples and test cases.
 *
 * @param root               the test root, which holds the prompt test directory or is that directory
 * @param directory          the prompt test directory
 * @param scenario           the parsed scenario
 * @param workspaceFiles     the workspace files, sorted by path
 * @param sources            the file that each workspace file is copied from, by the workspace file's path
 * @param copiedLinks        the target of each link of {@value #WORKSPACE} whose target lies outside it, so that trials
 *                           receive a copy of the target, by the link's path relative to {@value #WORKSPACE}. Each
 *                           target is relative to the link's directory. Paths and targets have {@code /} separators.
 * @param testCases          the test cases of the values file, or an empty list if the directory has none
 * @param exampleSources     each example source file, keyed by its path below {@value #EXAMPLES} with {@code /}
 *                           separators, sorted by path
 * @param exampleDirectories the paths of all directories below {@value #EXAMPLES}, including empty ones and those
 *                           that {@value ExamplesFile#NAME} lists, with {@code /} separators, sorted by path
 */
public record PromptTestFiles(Path root, Path directory, Scenario scenario,
	List<PromptTestFiles.WorkspaceEntry> workspaceFiles, Map<String, Path> sources, Map<String, String> copiedLinks,
	List<TestCase> testCases, Map<String, Path> exampleSources, Set<String> exampleDirectories)
{
	/**
	 * The scenario's file name.
	 */
	public static final String SCENARIO = "scenario.md";
	/**
	 * The name of the directory whose contents each trial's workspace root receives.
	 */
	public static final String WORKSPACE = "workspace";
	/**
	 * The name of the directory that holds the prompt test's assertion examples.
	 */
	public static final String EXAMPLES = "examples";
	/**
	 * The characters that a file name segment may not contain on some operating system.
	 */
	private static final String RESERVED_CHARACTERS = "/\\:*?\"<>|";
	/**
	 * The most characters of a test case's value that a workspace file's name or link target uses. Such a value is one
	 * name or part of one, and common file systems hold no more in a name.
	 */
	private static final int MAXIMUM_NAME_VALUE_LENGTH = 255;

	static
	{
		PromptTestFilesSecrets.setPromptTestFilesAccess((json, project, root, directory, budget) ->
			read(json, project, root, directory, false, budget));
	}

	/**
	 * One entry that each trial's workspace receives: a file of {@value #WORKSPACE}, a project file that a link there
	 * reaches, or a link of {@value #WORKSPACE} whose target lies inside {@value #WORKSPACE}.
	 *
	 * @param path         the path relative to {@value #WORKSPACE}, with {@code /} separators, which may contain
	 *                     placeholders
	 * @param text         {@code true} if the content is valid UTF-8, so that its placeholders are replaced;
	 *                     {@code false} if it is copied unchanged or the entry is a link
	 * @param contentNames the declared variables that the content names; empty if {@code text} is {@code false}
	 * @param link         the link's target relative to the link's directory, with {@code /} separators, which may
	 *                     contain placeholders; empty if the entry is a file
	 */
	public record WorkspaceEntry(String path, boolean text, Set<String> contentNames, Optional<String> link)
	{
		/**
		 * Creates a workspace file.
		 *
		 * @param path         the path relative to {@value #WORKSPACE}, with {@code /} separators
		 * @param text         {@code true} if the content is valid UTF-8
		 * @param contentNames the declared variables that the content names
		 * @param link         the link's target relative to the link's directory, or empty if the entry is a file
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code path} is blank, {@code contentNames} is not empty when
		 *                                  {@code text} is {@code false}, {@code text} is {@code true} for a link, or
		 *                                  {@code link} is blank
		 */
		public WorkspaceEntry
		{
			requireThat(path, "path").isNotBlank();
			requireThat(contentNames, "contentNames").isNotNull();
			requireThat(link, "link").isNotNull();
			if (!text)
				requireThat(contentNames, "contentNames").isEmpty();
			if (link.isPresent())
			{
				requireThat(text, "text").isFalse();
				requireThat(link.get(), "link").isNotBlank();
			}
			contentNames = Set.copyOf(contentNames);
		}

		/**
		 * Creates a workspace file for a file.
		 *
		 * @param path         the path relative to {@value #WORKSPACE}, with {@code /} separators
		 * @param text         {@code true} if the content is valid UTF-8
		 * @param contentNames the declared variables that the content names
		 * @throws NullPointerException     if {@code path} or {@code contentNames} are null
		 * @throws IllegalArgumentException if {@code path} is blank, or {@code contentNames} is not empty when
		 *                                  {@code text} is {@code false}
		 */
		public WorkspaceEntry(String path, boolean text, Set<String> contentNames)
		{
			this(path, text, contentNames, Optional.empty());
		}
	}

	/**
	 * Creates the files of a prompt test.
	 *
	 * @param root               the test root, which holds the prompt test directory or is that directory
	 * @param directory          the prompt test directory
	 * @param scenario           the parsed scenario
	 * @param workspaceFiles     the workspace files, sorted by path
	 * @param sources            the file that each workspace file is copied from, by the workspace file's path
	 * @param copiedLinks        each link's target when it lies outside {@value #WORKSPACE}, by the link's path
	 *                           relative to {@value #WORKSPACE}
	 * @param testCases          the test cases of the values file, or an empty list if the directory has none
	 * @param exampleSources     each example source file, keyed by its path below {@value #EXAMPLES} with {@code /}
	 *                           separators
	 * @param exampleDirectories the paths of all directories below {@value #EXAMPLES}, including empty ones, with
	 *                           {@code /} separators
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code sources}
	 *                                  does not name exactly the workspace files' paths
	 */
	public PromptTestFiles
	{
		requireThat(root, "root").isNotNull();
		requireThat(directory, "directory").isNotNull();
		if (!directory.startsWith(root))
			throw new IllegalArgumentException("directory must lie at or below root.\nroot: " + root +
				"\ndirectory: " + directory);
		requireThat(scenario, "scenario").isNotNull();
		workspaceFiles = List.copyOf(workspaceFiles);
		sources = Map.copyOf(sources);
		Set<String> paths = new HashSet<>();
		for (WorkspaceEntry workspaceFile : workspaceFiles)
			paths.add(workspaceFile.path());
		requireThat(sources.keySet(), "sources.keySet()").isEqualTo(paths, "paths");
		copiedLinks = Collections.unmodifiableMap(new TreeMap<>(copiedLinks));
		testCases = List.copyOf(testCases);
		exampleSources = Collections.unmodifiableMap(new TreeMap<>(Map.copyOf(exampleSources)));
		exampleDirectories = Collections.unmodifiableSet(new TreeSet<>(exampleDirectories));
	}

	/**
	 * Creates the files of a prompt test that has no assertion examples.
	 *
	 * @param root           the test root, which holds the prompt test directory or is that directory
	 * @param directory      the prompt test directory
	 * @param scenario       the parsed scenario
	 * @param workspaceFiles the workspace files, sorted by path
	 * @param sources        the file that each workspace file is copied from, by the workspace file's path
	 * @param copiedLinks    the target of each link of {@value #WORKSPACE} whose target lies outside it, by the link's
	 *                       path relative to {@value #WORKSPACE}
	 * @param testCases      the test cases of the values file, or an empty list if the directory has none
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code sources}
	 *                                  does not name exactly the workspace files' paths
	 */
	public PromptTestFiles(Path root, Path directory, Scenario scenario, List<WorkspaceEntry> workspaceFiles,
		Map<String, Path> sources, Map<String, String> copiedLinks, List<TestCase> testCases)
	{
		this(root, directory, scenario, workspaceFiles, sources, copiedLinks, testCases, Map.of(), Set.of());
	}

	/**
	 * Reads a prompt test directory of the project.
	 * <p>
	 * The prompt test's workspace files are the files of its {@value #WORKSPACE} directory and the project files that its
	 * symbolic links reach, each at its path below {@value #WORKSPACE}. Its example directories also hold each
	 * directory that its {@value ExamplesFile#NAME} lists, with the directory's parents, because a checkout drops an
	 * empty directory.
	 *
	 * @param json      the JSON mapper that reads the values file
	 * @param project   the directory that problems name files relative to, with {@code /} between names
	 * @param root      the test root, which holds the prompt test directory or is that directory
	 * @param directory the prompt test directory
	 * @return the prompt test's files
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if the scenario or the values file does not follow the format,
	 *                                  {@value #WORKSPACE} holds a special file or a link that is absolute, whose
	 *                                  target is missing or lies outside the project, whose target directory holds
	 *                                  the link, that forms a cycle or that reaches a prompt test directory,
	 *                                  {@value #EXAMPLES} is a link or a non-directory entry, it holds a link or a
	 *                                  special file, {@value ExamplesFile#NAME} is not a regular file that follows its
	 *                                  format or lists a path that leaves {@value #EXAMPLES}, names a file or names a
	 *                                  directory that holds an entry, or a committed test case is not valid for the
	 *                                  prompt test
	 * @throws WorkspaceLimitException  if {@value #SCENARIO}, {@value #EXAMPLES} or {@value ExamplesFile#NAME}
	 *                                  exceeds a limit, or {@value #WORKSPACE} has too many entries or bytes, a path
	 *                                  that is too long, directories that nest too deeply, or a link that takes too
	 *                                  many links to resolve or whose target has too many names
	 */
	public static PromptTestFiles read(JsonMapper json, Path project, Path root, Path directory)
		throws IOException, ScenarioFormatException
	{
		return read(json, project, root, directory, false, new WorkspaceReadBudget());
	}

	/**
	 * Reads a trusted recorded prompt test directory with its committed cases, ignoring the retired
	 * {@code expected_outcome} assertion subsection.
	 *
	 * @param json      the JSON mapper that reads the values file
	 * @param project   the project, which problems name files relative to, with {@code /} between names
	 * @param root      the test root, which holds the prompt test directory or is that directory
	 * @param directory the prompt test directory
	 * @return the recorded prompt test's files
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code root}
	 *                                  does not lie at or below {@code project}
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if the remaining scenario, workspace, examples or committed values are invalid
	 * @throws WorkspaceLimitException  if {@value #SCENARIO}, {@value #EXAMPLES} or {@value ExamplesFile#NAME}
	 *                                  exceeds a limit, or {@value #WORKSPACE} has too many entries or bytes, a path
	 *                                  that is too long, directories that nest too deeply, or a link that takes too
	 *                                  many links to resolve or whose target has too many names
	 * @see #read(JsonMapper, Path, Path, Path)
	 */
	public static PromptTestFiles readRecorded(JsonMapper json, Path project, Path root, Path directory)
		throws IOException, ScenarioFormatException
	{
		return read(json, project, root, directory, true, new WorkspaceReadBudget());
	}

	/**
	 * Reads a prompt test and its committed values, validating each case against the scenario and workspace.
	 *
	 * @param json      the JSON mapper that reads the values file
	 * @param project   the project
	 * @param root      the test root
	 * @param directory the prompt test directory
	 * @param recorded  whether the prompt test is trusted recorded input
	 * @param budget    the budget that limits each file and folder that the read holds, and the workspace
	 * @return the prompt test's files and committed cases
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code root}
	 *                                  does not lie at or below {@code project}
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if the scenario, workspace, examples or committed values are invalid
	 */
	private static PromptTestFiles read(JsonMapper json, Path project, Path root, Path directory, boolean recorded,
		WorkspaceReadBudget budget) throws IOException, ScenarioFormatException
	{
		requireThat(json, "json").isNotNull();
		requireThat(budget, "budget").isNotNull();
		PromptTestFiles files = readScenario(project, project, project, root, directory, recorded, budget);
		Set<String> exampleDirectories = new HashSet<>(files.exampleDirectories());
		for (String path : readExamplesFile(json, project, directory, files.exampleSources(), exampleDirectories, budget))
		{
			exampleDirectories.add(path);
			for (int slash = path.indexOf('/'); slash != -1; slash = path.indexOf('/', slash + 1))
				exampleDirectories.add(path.substring(0, slash));
		}
		Path valuesFile = directory.resolve(ValuesFile.NAME);
		List<TestCase> testCases = List.of();
		if (Files.exists(valuesFile, LinkOption.NOFOLLOW_LINKS))
		{
			String location = display(project, valuesFile);
			String content = budget.readTextWithinLimit(valuesFile, location);
			testCases = ValuesFile.read(json, new StringReader(content), location);
		}
		TargetConflicts conflicts = new TargetConflicts(files.workspaceFiles());
		for (int i = 0; i < testCases.size(); ++i)
		{
			List<String> problems = files.problems(conflicts, testCases.get(i));
			if (!problems.isEmpty())
			{
				throw new ScenarioFormatException(display(project, valuesFile) + ": test case " + (i + 1) +
					" is not valid for the prompt test: " + String.join("; ", problems));
			}
		}
		return new PromptTestFiles(root, directory, files.scenario(), files.workspaceFiles(), files.sources(),
			files.copiedLinks(), testCases, files.exampleSources(), exampleDirectories);
	}

	/**
	 * Returns the directories that a prompt test's {@value ExamplesFile#NAME} lists, checked against its
	 * {@value #EXAMPLES} directory as {@link #read(JsonMapper, Path, Path, Path)} checks them, so that a copy of the
	 * prompt test can recreate the empty directories that a checkout dropped.
	 *
	 * @param json      the JSON mapper that reads the file
	 * @param project   the directory that problems name files relative to
	 * @param directory the prompt test directory
	 * @return the listed directories, relative to {@value #EXAMPLES} with {@code /} separators, sorted by path, or an
	 *   empty set if the prompt test has no {@value ExamplesFile#NAME}
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws IOException             if a file cannot be read
	 * @throws ScenarioFormatException if {@value #EXAMPLES} is a link or a non-directory entry or holds a link or a
	 *                                 special file, or {@value ExamplesFile#NAME} is not a regular file that follows
	 *                                 its format or lists a path that leaves {@value #EXAMPLES}, names a file or names
	 *                                 a directory that holds an entry
	 * @throws WorkspaceLimitException if {@value #EXAMPLES} or {@value ExamplesFile#NAME} exceeds a limit
	 */
	public static SortedSet<String> listedExampleDirectories(JsonMapper json, Path project, Path directory)
		throws IOException, ScenarioFormatException
	{
		requireThat(json, "json").isNotNull();
		requireThat(project, "project").isNotNull();
		requireThat(directory, "directory").isNotNull();
		Map<String, Path> exampleSources = new HashMap<>();
		Set<String> exampleDirectories = new HashSet<>();
		WorkspaceReadBudget budget = new WorkspaceReadBudget();
		readExamples(project, directory.resolve(EXAMPLES), exampleSources, exampleDirectories, budget);
		return Collections.unmodifiableSortedSet(new TreeSet<>(readExamplesFile(json, project, directory,
			exampleSources, exampleDirectories, budget)));
	}

	/**
	 * Reads the directories that a prompt test's {@value ExamplesFile#NAME} lists, if the file exists.
	 *
	 * @param json               the JSON mapper that reads the file
	 * @param project            the directory that problems name files relative to
	 * @param directory          the prompt test directory
	 * @param exampleSources     the example files that the prompt test directory holds, by their path below
	 *                           {@value #EXAMPLES}
	 * @param exampleDirectories the directories that the prompt test directory holds below {@value #EXAMPLES}
	 * @param budget             the limit on the file's size
	 * @return the listed directories in file order, or an empty list if the file does not exist
	 * @throws IOException             if the file cannot be read
	 * @throws ScenarioFormatException if the file is not a regular file that follows its format, or it lists a path
	 *                                 that leaves {@value #EXAMPLES}, names a file or names a directory that holds an
	 *                                 entry
	 * @throws WorkspaceLimitException if the file exceeds a limit
	 */
	private static List<String> readExamplesFile(JsonMapper json, Path project, Path directory,
		Map<String, Path> exampleSources, Set<String> exampleDirectories, WorkspaceReadBudget budget)
		throws IOException, ScenarioFormatException
	{
		Path file = directory.resolve(ExamplesFile.NAME);
		BasicFileAttributes attributes;
		try
		{
			attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		}
		catch (NoSuchFileException _)
		{
			return List.of();
		}
		String location = display(project, file);
		if (!attributes.isRegularFile())
		{
			throw new ScenarioFormatException(location + ": the entry must be a regular file. " +
				ExamplesFile.CORRECTION);
		}
		List<String> listed = ExamplesFile.read(json, budget.readFileWithinLimit(file, location), location);
		NavigableSet<String> entries = new TreeSet<>(exampleDirectories);
		entries.addAll(exampleSources.keySet());
		entries.addAll(listed);
		for (String path : listed)
		{
			String problem = listedProblem(path, exampleSources, entries, project);
			if (problem != null)
			{
				throw new ScenarioFormatException(location + ": the empty directory '" + path + "' " + problem + ". " +
					ExamplesFile.CORRECTION);
			}
		}
		return listed;
	}

	/**
	 * Returns why a directory that {@value ExamplesFile#NAME} lists cannot be an empty example directory.
	 *
	 * @param path           the listed directory
	 * @param exampleSources the example files that the prompt test directory holds, by their path below
	 *                       {@value #EXAMPLES}
	 * @param entries        the paths below {@value #EXAMPLES} of every example file, every directory that the prompt
	 *                       test directory holds and every listed directory
	 * @param project        the directory that problems name files relative to
	 * @return the problem, phrased to follow the directory, or {@code null} if the directory can be empty
	 */
	private static String listedProblem(String path, Map<String, Path> exampleSources, NavigableSet<String> entries,
		Path project)
	{
		if (path.isEmpty())
			return "is not a path inside " + EXAMPLES + "/, because it is empty";
		for (String segment : path.split("/", -1))
		{
			String segmentProblem = segmentProblem(segment);
			if (segmentProblem != null)
			{
				return "is not a path inside " + EXAMPLES + "/, because its name '" + segment + "' " +
					segmentProblem;
			}
		}
		for (int slash = path.indexOf('/'); slash != -1; slash = path.indexOf('/', slash + 1))
		{
			Path parent = exampleSources.get(path.substring(0, slash));
			if (parent != null)
				return "names the file " + display(project, parent);
		}
		Path source = exampleSources.get(path);
		if (source != null)
			return "names the file " + display(project, source);
		String below = entries.ceiling(path + "/");
		if (below != null && below.startsWith(path + "/"))
			return "holds " + EXAMPLES + "/" + below;
		return null;
	}

	/**
	 * Reads the scenario, {@value #WORKSPACE} directory and {@value #EXAMPLES} directory of a prompt test directory
	 * of the project, leaving out its values file, whose test cases the caller reads.
	 *
	 * @param project   the project, which problems name files relative to, with {@code /} between names
	 * @param root      the test root, which holds the prompt test directory or is that directory
	 * @param directory the prompt test directory
	 * @return the prompt test's files, without test cases
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code root}
	 *                                  does not lie at or below {@code project}
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if the scenario does not follow the format, or {@value #WORKSPACE} holds a
	 *                                  special file or a link that is refused, or {@value #EXAMPLES} has an invalid
	 *                                  file or directory
	 * @throws WorkspaceLimitException  if {@value #SCENARIO} or {@value #EXAMPLES} exceeds a limit, or
	 *                                  {@value #WORKSPACE} has too many entries or bytes, a path that is too
	 *                                  long, directories that nest too deeply, or a link that takes too many
	 *                                  links to resolve or whose target has too many names
	 * @see #read(JsonMapper, Path, Path, Path)
	 */
	public static PromptTestFiles readScenario(Path project, Path root, Path directory)
		throws IOException, ScenarioFormatException
	{
		return readScenario(project, project, root, directory);
	}

	/**
	 * Reads the scenario, {@value #WORKSPACE} directory and {@value #EXAMPLES} directory of a prompt test directory,
	 * leaving out its values file, whose test cases the caller reads. The prompt test lies in a tree that holds files
	 * at their paths relative to the project, such as a draft directory. A workspace link resolves at the path where
	 * it lies relative to the tree. The reader gets a target that the tree holds from that tree and any other target
	 * from the project.
	 *
	 * @param project   the project, which problems name files relative to, with {@code /} between names
	 * @param tree      the directory that holds the prompt test at its path relative to the project: the project or a
	 *                  draft directory
	 * @param root      the test root, which holds the prompt test directory or is that directory
	 * @param directory the prompt test directory
	 * @return the prompt test's files, without test cases
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code root}
	 *                                  does not lie at or below {@code tree}
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if the scenario does not follow the format, or {@value #WORKSPACE} holds a
	 *                                  special file or a link that is refused, or {@value #EXAMPLES} has an invalid
	 *                                  file or directory
	 * @throws WorkspaceLimitException  if {@value #SCENARIO} or {@value #EXAMPLES} exceeds a limit, or
	 *                                  {@value #WORKSPACE} has too many entries or bytes, a path that is too
	 *                                  long, directories that nest too deeply, or a link that takes too many
	 *                                  links to resolve or whose target has too many names
	 * @see #read(JsonMapper, Path, Path, Path)
	 */
	public static PromptTestFiles readScenario(Path project, Path tree, Path root, Path directory)
		throws IOException, ScenarioFormatException
	{
		return readScenario(project, tree, root, directory, new WorkspaceReadBudget());
	}

	/**
	 * Reads a prompt test as {@link #readScenario(Path, Path, Path, Path)} does, within the room that is left for
	 * reading workspaces, which the reads of other prompt tests may share.
	 *
	 * @param project   the project
	 * @param tree      the project or draft directory that holds the prompt test
	 * @param root      the test root, which holds the prompt test directory or is that directory
	 * @param directory the prompt test directory
	 * @param budget    the room that is left, which this read reduces
	 * @return the prompt test's files, without test cases
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code root}
	 *                                  does not lie at or below {@code tree}
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if the scenario, workspace or examples are invalid
	 * @throws WorkspaceLimitException  if {@value #SCENARIO} or {@value #EXAMPLES} exceeds a limit, or
	 *                                  {@value #WORKSPACE} exceeds the budget, or has a path that is too
	 *                                  long, directories that nest too deeply, or a link that takes too many
	 *                                  links to resolve or whose target has too many names
	 */
	public static PromptTestFiles readScenario(Path project, Path tree, Path root, Path directory,
		WorkspaceReadBudget budget) throws IOException, ScenarioFormatException
	{
		return readScenario(project, project, tree, root, directory, false, budget);
	}

	/**
	 * Reads a prompt test as {@link #readScenario(Path, Path, Path, Path, WorkspaceReadBudget)} does, when the directory
	 * that problems name files relative to lacks symbolic links of the project, such as the copy of the project that a
	 * finished session returns.
	 *
	 * @param project          the directory that problems name the files of {@code tree} relative to
	 * @param projectWithLinks the project with its symbolic links, from which every workspace link target that
	 *                         {@code tree} does not hold is read, and which problems name those files relative to
	 * @param tree             the project or draft directory that holds the prompt test
	 * @param root             the test root, which holds the prompt test directory or is that directory
	 * @param directory        the prompt test directory
	 * @param budget           the room that is left, which this read reduces
	 * @return the prompt test's files, without test cases
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code root}
	 *                                  does not lie at or below {@code tree}
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if the scenario, workspace or examples are invalid
	 * @throws WorkspaceLimitException  if {@value #SCENARIO} or {@value #EXAMPLES} exceeds a limit, or
	 *                                  {@value #WORKSPACE} exceeds the budget, or has a path that is too
	 *                                  long, directories that nest too deeply, or a link that takes too many
	 *                                  links to resolve or whose target has too many names
	 */
	public static PromptTestFiles readScenario(Path project, Path projectWithLinks, Path tree, Path root,
		Path directory, WorkspaceReadBudget budget) throws IOException, ScenarioFormatException
	{
		return readScenario(project, projectWithLinks, tree, root, directory, false, budget);
	}

	/**
	 * Reads the scenario, workspace and examples of a trusted recorded prompt test in a project or saved draft.
	 * The retired {@code expected_outcome} assertion subsection is ignored, and the caller reads the values file.
	 *
	 * @param project   the project, used for paths in diagnostics and workspace link targets outside {@code tree}
	 * @param tree      the project or saved draft that holds the prompt test
	 * @param root      the test root, which holds the prompt test directory or is that directory
	 * @param directory the prompt test directory
	 * @return the recorded prompt test's files, without test cases
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code root}
	 *                                  does not lie at or below {@code tree}
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if the remaining scenario, workspace or examples are invalid
	 * @throws WorkspaceLimitException  if {@value #SCENARIO} or {@value #EXAMPLES} exceeds a limit, or
	 *                                  {@value #WORKSPACE} has too many entries or bytes, a path that is too
	 *                                  long, directories that nest too deeply, or a link that takes too many
	 *                                  links to resolve or whose target has too many names
	 * @see #readScenario(Path, Path, Path, Path)
	 */
	public static PromptTestFiles readRecordedScenario(Path project, Path tree, Path root, Path directory)
		throws IOException, ScenarioFormatException
	{
		return readRecordedScenario(project, tree, root, directory, new WorkspaceReadBudget());
	}

	/**
	 * Reads a recorded prompt test as {@link #readRecordedScenario(Path, Path, Path, Path)} does, within the room that
	 * is left for reading workspaces, which the reads of other prompt tests may share.
	 *
	 * @param project   the project
	 * @param tree      the project or saved draft that holds the prompt test
	 * @param root      the test root, which holds the prompt test directory or is that directory
	 * @param directory the prompt test directory
	 * @param budget    the room that is left, which this read reduces
	 * @return the recorded prompt test's files, without test cases
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code root}
	 *                                  does not lie at or below {@code tree}
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if the remaining scenario, workspace or examples are invalid
	 * @throws WorkspaceLimitException  if {@value #SCENARIO} or {@value #EXAMPLES} exceeds a limit, or
	 *                                  {@value #WORKSPACE} exceeds the budget, or has a path that is too
	 *                                  long, directories that nest too deeply, or a link that takes too many
	 *                                  links to resolve or whose target has too many names
	 */
	public static PromptTestFiles readRecordedScenario(Path project, Path tree, Path root, Path directory,
		WorkspaceReadBudget budget) throws IOException, ScenarioFormatException
	{
		return readScenario(project, project, tree, root, directory, true, budget);
	}

	/**
	 * Reads a recorded prompt test as
	 * {@link #readRecordedScenario(Path, Path, Path, Path, WorkspaceReadBudget)} does, when the directory that problems
	 * name files relative to lacks symbolic links of the project, such as the copy of the project that a finished
	 * session returns.
	 *
	 * @param project          the directory that problems name the files of {@code tree} relative to
	 * @param projectWithLinks the project with its symbolic links, from which every workspace link target that
	 *                         {@code tree} does not hold is read, and which problems name those files relative to
	 * @param tree             the project or saved draft that holds the prompt test
	 * @param root             the test root, which holds the prompt test directory or is that directory
	 * @param directory        the prompt test directory
	 * @param budget           the room that is left, which this read reduces
	 * @return the recorded prompt test's files, without test cases
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code root}
	 *                                  does not lie at or below {@code tree}
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if the remaining scenario, workspace or examples are invalid
	 * @throws WorkspaceLimitException  if {@value #SCENARIO} or {@value #EXAMPLES} exceeds a limit, or
	 *                                  {@value #WORKSPACE} exceeds the budget, or has a path that is too
	 *                                  long, directories that nest too deeply, or a link that takes too many
	 *                                  links to resolve or whose target has too many names
	 */
	public static PromptTestFiles readRecordedScenario(Path project, Path projectWithLinks, Path tree, Path root,
		Path directory, WorkspaceReadBudget budget) throws IOException, ScenarioFormatException
	{
		return readScenario(project, projectWithLinks, tree, root, directory, true, budget);
	}

	/**
	 * Reads a prompt test's scenario, workspace and examples using the caller's choice for the retired subsection.
	 *
	 * @param project          the directory that problems name the files of {@code tree} relative to
	 * @param projectWithLinks the project with its symbolic links, which holds every workspace link target that
	 *                         {@code tree} does not
	 * @param tree             the project or draft that holds the prompt test
	 * @param root             the test root
	 * @param directory        the prompt test directory
	 * @param recorded         whether the prompt test is trusted recorded input
	 * @param budget           the room that is left for reading workspaces
	 * @return the prompt test's files, without test cases
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} does not lie at or below {@code root}, or {@code root}
	 *                                  does not lie at or below {@code tree}
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if the scenario, workspace or examples are invalid, or the scenario's stub
	 *                                  directory is not a directory that holds a workspace file
	 * @throws WorkspaceLimitException  if {@value #SCENARIO} or {@value #EXAMPLES} exceeds a limit, or
	 *                                  {@value #WORKSPACE} exceeds the budget, or has a path that is too long,
	 *                                  directories that nest too deeply, or a link that takes too many links to
	 *                                  resolve or whose target has too many names
	 */
	private static PromptTestFiles readScenario(Path project, Path projectWithLinks, Path tree, Path root,
		Path directory, boolean recorded, WorkspaceReadBudget budget) throws IOException, ScenarioFormatException
	{
		requireThat(project, "project").isNotNull();
		requireThat(projectWithLinks, "projectWithLinks").isNotNull();
		requireThat(tree, "tree").isNotNull();
		requireThat(root, "root").isNotNull();
		requireThat(directory, "directory").isNotNull();
		requireThat(budget, "budget").isNotNull();
		if (!directory.startsWith(root))
			throw new IllegalArgumentException("directory must lie at or below root.\nroot: " + root +
				"\ndirectory: " + directory);
		if (!root.startsWith(tree))
			throw new IllegalArgumentException("root must lie at or below tree.\ntree: " + tree + "\nroot: " + root);
		Path scenarioFile = directory.resolve(SCENARIO);
		String content = budget.readTextWithinLimit(scenarioFile, display(project, scenarioFile));
		String location = display(project, scenarioFile) + ": ";
		Scenario scenario;
		if (recorded)
			scenario = ScenarioParser.parseRecorded(location, content);
		else
			scenario = new ScenarioParser(location, content).parse();
		Set<String> declared = new HashSet<>();
		for (VariableDeclaration variable : scenario.variables())
			declared.add(variable.name());

		WorkspaceReader reader = new WorkspaceReader(project, projectWithLinks, tree, root, declared, budget);
		reader.read(directory);
		if (scenario.stubDirectory().isPresent())
		{
			List<String> workspacePaths = reader.workspaceFiles().stream().map(WorkspaceEntry::path).toList();
			String problem = StubDirectory.problem(scenario.stubDirectory().get(), workspacePaths);
			if (problem != null)
			{
				throw new ScenarioFormatException(location + "The stub_directory " + scenario.stubDirectory().get() +
					" is invalid: " + problem + ". Put the stub programs in a directory of " + WORKSPACE);
			}
		}
		Map<String, Path> exampleSources = new HashMap<>();
		Set<String> exampleDirectories = new HashSet<>();
		readExamples(project, directory.resolve(EXAMPLES), exampleSources, exampleDirectories, budget);
		return new PromptTestFiles(root, directory, scenario, reader.workspaceFiles(), reader.sources(),
			reader.copiedLinks(), List.of(), exampleSources, exampleDirectories);
	}

	/**
	 * Returns the files and directories inside a test root that the symbolic links of a prompt test's
	 * {@value #WORKSPACE} directory reach, which staging leaves out of every trial so that only the prompt test's
	 * trials receive them.
	 *
	 * @param project   the project
	 * @param tree      the directory that holds the prompt test at its path relative to the project: the project or a
	 *                  draft directory
	 * @param directory the prompt test directory, relative to the project
	 * @return the targets, relative to the project, or an empty set if the directory lies in no test root or has no
	 *   {@value #WORKSPACE} directory
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} is absolute
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if {@value #WORKSPACE} holds a special file or a link that is refused
	 * @throws WorkspaceLimitException  if {@value #WORKSPACE} has more than 100,000 entries or 256 MiB of files,
	 *                                  counted each time that a link leads to them, a path of more than 4,096
	 *                                  characters, more than 100 nested directories, a link that takes more than 40
	 *                                  links to resolve or a link whose target has more than 256 names, so that not all
	 *                                  of the targets are known
	 */
	public static Set<Path> linkedTargets(Path project, Path tree, Path directory)
		throws IOException, ScenarioFormatException
	{
		return linkedTargets(project, tree, directory, new WorkspaceReadBudget());
	}

	/**
	 * Returns what {@link #linkedTargets(Path, Path, Path)} returns, reading within the room that is left for reading
	 * workspaces, which the reads of other prompt tests may share.
	 *
	 * @param project   the project
	 * @param tree      the project or draft directory that holds the prompt test
	 * @param directory the prompt test directory, relative to the project
	 * @param budget    the room that is left, which this read reduces
	 * @return the targets, relative to the project, or an empty set if the directory lies in no test root or has no
	 *   {@value #WORKSPACE} directory
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code directory} is absolute
	 * @throws IOException              if a file cannot be read
	 * @throws ScenarioFormatException  if {@value #WORKSPACE} holds a special file or a link that is refused
	 * @throws WorkspaceLimitException  if {@value #WORKSPACE} exceeds the budget, or has a path that is too
	 *                                  long, directories that nest too deeply, or a link that takes too many
	 *                                  links to resolve or whose target has too many names
	 */
	public static Set<Path> linkedTargets(Path project, Path tree, Path directory, WorkspaceReadBudget budget)
		throws IOException, ScenarioFormatException
	{
		requireThat(project, "project").isNotNull();
		requireThat(tree, "tree").isNotNull();
		requireThat(PortablePaths.isRooted(directory), "isRooted(directory)").isFalse();
		requireThat(budget, "budget").isNotNull();
		Path normalized = directory.normalize();
		Optional<Path> root = PromptTestLocations.rootOf(normalized);
		if (root.isEmpty())
			return Set.of();
		WorkspaceReader reader = new WorkspaceReader(project, project, tree, tree.resolve(root.get()), Set.of(), budget);
		reader.read(tree.resolve(normalized));
		return reader.linkedTargets();
	}

	/**
	 * Returns the name of a file in a problem.
	 *
	 * @param project the directory that problems name files relative to
	 * @param file    the file
	 * @return {@code file} relative to {@code project} with {@code /} between names if it lies below the project,
	 *   otherwise {@code file} as the platform writes it
	 */
	static String display(Path project, Path file)
	{
		if (file.startsWith(project))
			return PortablePaths.text(project.relativize(file));
		return file.toString();
	}

	/**
	 * Returns the file that a workspace file is copied from.
	 *
	 * @param workspaceFile one of this prompt test's workspace files
	 * @return the file
	 * @throws NullPointerException     if {@code workspaceFile} is null
	 * @throws IllegalArgumentException if {@code workspaceFile} is not one of this prompt test's workspace files
	 */
	public Path source(WorkspaceEntry workspaceFile)
	{
		requireThat(workspaceFile, "workspaceFile").isNotNull();
		if (!workspaceFiles.contains(workspaceFile))
		{
			throw new IllegalArgumentException("The workspace file is not one of this prompt test's: " +
				workspaceFile.path());
		}
		return sources.get(workspaceFile.path());
	}

	/**
	 * Returns one of this prompt test's workspace files as a contract holds it: a link with its target, a text file
	 * with its content, or a file that is not text with its bytes, each file with whether it is executable.
	 *
	 * @param workspaceFile one of this prompt test's workspace files
	 * @param source        the file that the workspace file is copied from, as the contract names it
	 * @return the workspace file
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code workspaceFile} is not one of this prompt test's workspace files, or
	 *                                  the contract cannot hold its path or link target
	 * @throws IOException              if the file that it is copied from cannot be read
	 * @throws WorkspaceLimitException  if the file that it is copied from has grown past 256 MiB
	 */
	public WorkspaceFile contractFile(WorkspaceEntry workspaceFile, String source)
		throws IOException, ScenarioFormatException
	{
		return contractFile(workspaceFile, source, new WorkspaceReadBudget());
	}

	/**
	 * Returns what {@link #contractFile(WorkspaceEntry, String)} returns, reading the file within the room that is left
	 * for reading workspaces, which the copies of other workspace files may share.
	 *
	 * @param workspaceFile one of this prompt test's workspace files
	 * @param source        the file that the workspace file is copied from, as the contract names it
	 * @param budget        the room that is left, which a file's size reduces
	 * @return the workspace file
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code workspaceFile} is not one of this prompt test's workspace files, or
	 *                                  the contract cannot hold its path or link target
	 * @throws IOException              if the file that it is copied from cannot be read
	 * @throws WorkspaceLimitException  if the file holds more bytes than the budget has left
	 */
	public WorkspaceFile contractFile(WorkspaceEntry workspaceFile, String source, WorkspaceReadBudget budget)
		throws IOException, ScenarioFormatException
	{
		requireThat(source, "source").isNotNull();
		requireThat(budget, "budget").isNotNull();
		Path file = source(workspaceFile);
		if (workspaceFile.link().isPresent())
			return new WorkspaceFile(workspaceFile.path(), workspaceFile.link().get(), source, true);
		return WorkspaceFile.copied(workspaceFile.path(), file, source, budget);
	}

	/**
	 * Decodes bytes that are valid UTF-8.
	 *
	 * @param bytes the bytes
	 * @return the text, or {@code null} if the bytes are not valid UTF-8
	 */
	static String utf8(byte[] bytes)
	{
		try
		{
			return StandardCharsets.UTF_8.newDecoder().
				onMalformedInput(CodingErrorAction.REPORT).
				onUnmappableCharacter(CodingErrorAction.REPORT).
				decode(ByteBuffer.wrap(bytes)).toString();
		}
		catch (CharacterCodingException _)
		{
			return null;
		}
	}

	/**
	 * Returns why a test case is not valid for this prompt test. A value of more than 255 characters that a workspace
	 * file's name or link target uses is a problem, as is a path or link target of more than 4096 characters with the
	 * values filled in.
	 *
	 * @param testCase the test case
	 * @return the problems, or an empty list if the test case is valid
	 * @throws NullPointerException if {@code testCase} is null
	 */
	public List<String> problems(TestCase testCase)
	{
		requireThat(testCase, "testCase").isNotNull();
		return problems(new TargetConflicts(workspaceFiles), testCase);
	}

	/**
	 * Returns why a test case is not valid for this prompt test, as {@link #problems(TestCase)} does, for a caller that
	 * checks several test cases.
	 *
	 * @param conflicts the search of this prompt test's workspace files, which the caller keeps for its test cases
	 * @param testCase  the test case
	 * @return the problems, or an empty list if the test case is valid
	 */
	private List<String> problems(TargetConflicts conflicts, TestCase testCase)
	{
		Set<String> declared = new LinkedHashSet<>();
		for (VariableDeclaration variable : scenario.variables())
			declared.add(variable.name());
		return problems(declared, scenario.namedInText(), workspaceFiles, conflicts, testCase);
	}

	/**
	 * Returns why a test case is not valid for a prompt test.
	 *
	 * @param declared       the names of the prompt test's variables
	 * @param inText         the variables that its turns, assertion statements and assertions' {@code tool} values name
	 * @param workspaceFiles its workspace files
	 * @param conflicts      the search of {@code workspaceFiles}, which the caller keeps for the prompt test's test cases
	 * @param testCase       the test case
	 * @return the problems, or an empty list if the test case is valid
	 */
	static List<String> problems(Set<String> declared, Set<String> inText, List<WorkspaceEntry> workspaceFiles,
		TargetConflicts conflicts, TestCase testCase)
	{
		List<String> problems = new ArrayList<>();
		for (String name : declared)
		{
			if (!testCase.values().containsKey(name))
				problems.add("the test case gives no value for the variable " + name);
		}
		for (String name : testCase.values().keySet())
		{
			if (!declared.contains(name))
				problems.add("the test case gives a value for " + name + ", which the scenario does not declare");
		}

		Set<String> inNames = new HashSet<>();
		Set<String> inContents = new HashSet<>();
		for (WorkspaceEntry workspaceFile : workspaceFiles)
		{
			inNames.addAll(Placeholders.scenarioNames(workspaceFile.path()));
			workspaceFile.link().ifPresent(link -> inNames.addAll(Placeholders.scenarioNames(link)));
			inContents.addAll(workspaceFile.contentNames());
		}
		for (Map.Entry<String, TestValue> entry : testCase.values().entrySet())
		{
			String name = entry.getKey();
			if (!(entry.getValue() instanceof TestValue.Generated) || !declared.contains(name))
				continue;
			if (inText.contains(name))
			{
				problems.add("the generated value of " + name + " appears in the scenario's text, but a generated " +
					"value may appear only in workspace file contents");
			}
			if (inNames.contains(name))
			{
				problems.add("the generated value of " + name + " appears in a workspace file's name, but a generated value " +
					"may appear only in workspace file contents");
			}
			if (!inContents.contains(name))
				problems.add("the generated value of " + name + " appears in no workspace file's content");
		}
		Map<String, String> textByName = textByName(testCase.values(), testCase.expectedOutcome());
		for (String name : inNames)
		{
			String text = textByName.get(name);
			if (text == null)
				continue;
			if (text.length() > MAXIMUM_NAME_VALUE_LENGTH)
			{
				problems.add("the value of " + name + " appears in a workspace file's name or link target, but it has " +
					text.length() + " characters, and the limit is " + MAXIMUM_NAME_VALUE_LENGTH + "; use a shorter value");
			}
			// The characters of the expected outcome are checked in the filled paths and link targets below
			else if (!name.equals(TestCase.EXPECTED_OUTCOME))
			{
				String segmentProblem = segmentProblem(text);
				if (segmentProblem != null)
				{
					problems.add("the value '" + text + "' of " + name + " appears in a workspace file's name, but it " +
						segmentProblem);
				}
			}
		}
		// Measured before anything is filled in, so that a filled path or link target too long to hold is never built
		for (WorkspaceEntry workspaceFile : workspaceFiles)
		{
			requireShortFill(problems, () -> "the path of the workspace file " + workspaceFile.path(),
				workspaceFile.path(), textByName);
			if (workspaceFile.link().isPresent())
			{
				requireShortFill(problems, () -> "the target of the link " + workspaceFile.path(),
					workspaceFile.link().get(), textByName);
			}
		}
		if (!problems.isEmpty())
			return problems;

		Map<WorkspaceEntry, String> targets = substitute(workspaceFiles, testCase);
		for (String target : targets.values())
		{
			for (String segment : target.split("/", -1))
			{
				String segmentProblem = segmentProblem(segment);
				if (segmentProblem == null && GitDirectoryName.matches(segment))
					segmentProblem = "a file system can open as '.git', the directory that Git reserves";
				if (segmentProblem != null)
				{
					problems.add("the workspace file path '" + target + "' has the segment '" + segment + "', which " +
						segmentProblem);
				}
			}
		}
		for (WorkspaceEntry workspaceFile : workspaceFiles)
		{
			if (workspaceFile.link().isEmpty())
				continue;
			String link = Placeholders.fillScenario(workspaceFile.link().get(), textByName);
			int earlierProblems = problems.size();
			for (String segment : link.split("/", -1))
			{
				if (segment.equals(".."))
					continue;
				String segmentProblem = segmentProblem(segment);
				if (segmentProblem != null)
				{
					problems.add("the target '" + link + "' of the link " + workspaceFile.path() + " has the segment '" +
						segment + "', which " + segmentProblem);
				}
			}
			// The segments are valid file names, so check where the filled target leads
			if (problems.size() == earlierProblems)
			{
				try
				{
					WorkspaceFile.requireLinkTarget(targets.get(workspaceFile), link);
				}
				catch (IllegalArgumentException e)
				{
					problems.add(e.getMessage());
				}
			}
		}
		problems.addAll(conflicts.problems(targets));
		return problems;
	}

	/**
	 * Reports a path or link target that is too long once a test case's values are filled in.
	 *
	 * @param problems   receives the problem
	 * @param subject    supplies what {@code text} is, to start the problem with; called only when the text is too
	 *                   long, so that no copy of a long path is made for a test case that accepts it
	 * @param text       the path or link target, with its placeholders
	 * @param textByName the replacement text of each name
	 */
	private static void requireShortFill(List<String> problems, Supplier<String> subject, String text,
		Map<String, String> textByName)
	{
		long length = Placeholders.filledLength(text, textByName);
		if (length > WorkspaceReader.MAXIMUM_PATH_LENGTH)
		{
			problems.add(subject.get() + " has " + length + " characters with the test case's values filled in, and the " +
				"limit is " + WorkspaceReader.MAXIMUM_PATH_LENGTH + "; use shorter values");
		}
	}

	/**
	 * Returns why a text is not one valid file name segment on every operating system.
	 *
	 * @param segment the text
	 * @return the problem, phrased to follow "it", or {@code null} if the text is a valid segment
	 */
	private static String segmentProblem(String segment)
	{
		if (segment.isEmpty())
			return "is empty";
		if (segment.equals(".") || segment.equals(".."))
			return "is not a file name";
		for (int i = 0; i < segment.length(); ++i)
		{
			char character = segment.charAt(i);
			if (character < 0x20 || character == 0x7F)
				return "contains a control character";
			if (RESERVED_CHARACTERS.indexOf(character) != -1)
				return "contains '" + character + "', which is not allowed in a file name";
		}
		return null;
	}

	/**
	 * Replaces the placeholders of every workspace file's path.
	 *
	 * @param workspaceFiles the workspace files
	 * @param testCase       the test case
	 * @return each workspace file's path relative to the workspace root, in workspace file order
	 */
	static Map<WorkspaceEntry, String> substitute(List<WorkspaceEntry> workspaceFiles, TestCase testCase)
	{
		Map<String, String> textByName = textByName(testCase.values(), testCase.expectedOutcome());
		Map<WorkspaceEntry, String> targets = new LinkedHashMap<>();
		for (WorkspaceEntry workspaceFile : workspaceFiles)
			targets.put(workspaceFile, Placeholders.fillScenario(workspaceFile.path(), textByName));
		return targets;
	}

	/**
	 * Returns the text that replaces each placeholder of a workspace file's path or link target.
	 *
	 * @param values          a test case's value of each variable, by name
	 * @param expectedOutcome the test case's expected outcome
	 * @return the value of each variable whose value is text, and the expected outcome, by placeholder name
	 */
	static Map<String, String> textByName(Map<String, TestValue> values, String expectedOutcome)
	{
		Map<String, String> textByName = new HashMap<>();
		for (Map.Entry<String, TestValue> entry : values.entrySet())
		{
			if (entry.getValue() instanceof TestValue.Text text)
				textByName.put(entry.getKey(), text.text());
		}
		textByName.put(TestCase.EXPECTED_OUTCOME, expectedOutcome);
		return textByName;
	}

	/**
	 * Returns where each workspace file lands in a trial's workspace for a test case.
	 *
	 * @param testCase a valid test case
	 * @return each workspace file's path relative to the workspace root, with {@code /} separators, in the order of the
	 *   workspace files
	 * @throws NullPointerException     if {@code testCase} is null
	 * @throws IllegalArgumentException if {@link #problems(TestCase)} rejects the test case
	 */
	public Map<WorkspaceEntry, String> targets(TestCase testCase)
	{
		requireThat(testCase, "testCase").isNotNull();
		return targets(new TargetConflicts(workspaceFiles), testCase);
	}

	/**
	 * Returns where each workspace file lands for a test case, as {@link #targets(TestCase)} does, for a caller that
	 * places several test cases.
	 *
	 * @param conflicts the search of this prompt test's workspace files, which the caller keeps for its test cases
	 * @param testCase  a valid test case
	 * @return each workspace file's path relative to the workspace root
	 * @throws IllegalArgumentException if {@link #problems(TestCase)} rejects the test case
	 */
	Map<WorkspaceEntry, String> targets(TargetConflicts conflicts, TestCase testCase)
	{
		List<String> problems = problems(conflicts, testCase);
		if (!problems.isEmpty())
		{
			throw new IllegalArgumentException("The test case is not valid for the prompt test: " +
				String.join("; ", problems));
		}
		return Collections.unmodifiableMap(substitute(workspaceFiles, testCase));
	}

	/**
	 * Collects example files and directories if the examples directory exists.
	 *
	 * @param project            the directory that problems name paths relative to
	 * @param examples           where the prompt test's examples directory belongs
	 * @param exampleSources     receives each example file by its path relative to {@code examples}
	 * @param exampleDirectories receives the paths of directories below {@code examples}
	 * @param budget             the limits on the directory's entries and bytes
	 * @throws IOException             if an entry cannot be read
	 * @throws ScenarioFormatException if the root or an entry inside it is a link or of the wrong kind
	 * @throws WorkspaceLimitException if the directory exceeds a limit
	 */
	private static void readExamples(Path project, Path examples, Map<String, Path> exampleSources,
		Set<String> exampleDirectories, WorkspaceReadBudget budget) throws IOException, ScenarioFormatException
	{
		BasicFileAttributes attributes;
		try
		{
			attributes = Files.readAttributes(examples, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		}
		catch (NoSuchFileException _)
		{
			return;
		}
		if (!attributes.isDirectory())
		{
			throw new ScenarioFormatException(display(project, examples) +
				": Replace this entry with a directory for the assertion examples.");
		}

		budget.requireFolderWithinLimits(examples, display(project, examples));
		readExampleEntries(project, examples, examples, exampleSources, exampleDirectories);
	}

	/**
	 * Collects the entries of one directory under the examples root, including empty directories.
	 *
	 * @param project            the directory that problems name paths relative to
	 * @param examples           the prompt test's examples directory
	 * @param directory          the directory to read at or below {@code examples}
	 * @param exampleSources     receives each example file by its path relative to {@code examples}
	 * @param exampleDirectories receives the paths of directories below {@code examples}
	 * @throws IOException             if an entry cannot be read
	 * @throws ScenarioFormatException if an entry is a link or a special file
	 */
	private static void readExampleEntries(Path project, Path examples, Path directory, Map<String, Path> exampleSources,
		Set<String> exampleDirectories) throws IOException, ScenarioFormatException
	{
		List<Path> ordered;
		try (Stream<Path> entries = Files.list(directory))
		{
			ordered = entries.sorted().toList();
		}
		catch (UncheckedIOException e)
		{
			throw e.getCause();
		}
		for (Path entry : ordered)
		{
			String path = PortablePaths.text(examples.relativize(entry));
			BasicFileAttributes attributes = Files.readAttributes(entry, BasicFileAttributes.class,
				LinkOption.NOFOLLOW_LINKS);
			if (attributes.isDirectory())
			{
				exampleDirectories.add(path);
				readExampleEntries(project, examples, entry, exampleSources, exampleDirectories);
			}
			else if (attributes.isRegularFile())
				exampleSources.put(path, entry);
			else
			{
				throw new ScenarioFormatException(display(project, entry) +
					": Assertion examples may contain only directories and regular files. Replace or remove this entry.");
			}
		}
	}
}
