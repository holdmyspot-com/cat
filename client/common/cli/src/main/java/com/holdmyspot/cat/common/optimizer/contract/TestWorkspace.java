package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.StubDirectory;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The test workspace of one trial: the files that the trial's workspace receives on top of its staged source, each
 * workspace file or link of the trial's prompt test with the test case's values in its path, content and link target.
 *
 * @param files           each workspace file by its path relative to the workspace root, with {@code /} separators and
 *                        the placeholders of the path replaced
 * @param values          the test case's value of each variable, by name, which replace the placeholders of the
 *                        contents and link targets
 * @param expectedOutcome the test case's expected outcome, or an empty string if there are no files
 * @param stubDirectory   the directory of {@code files}, relative to the workspace root and written with {@code /},
 *                        whose files are stub programs that the trial puts first on its agent's command search path,
 *                        or empty if the trial keeps the agent's command search path
 */
public record TestWorkspace(Map<String, WorkspaceFile> files, Map<String, TestValue> values,
	String expectedOutcome, Optional<String> stubDirectory) implements WorkspaceFiles
{
	/**
	 * No files.
	 */
	public static final TestWorkspace NONE = new TestWorkspace(Map.of(), Map.of(), "");

	/**
	 * Creates the test workspace of a trial.
	 *
	 * @param files           each workspace file by its path relative to the workspace root, with {@code /} separators
	 *                        and the placeholders of the path replaced
	 * @param values          the test case's value of each variable, by name
	 * @param expectedOutcome the test case's expected outcome, or an empty string if there are no files
	 * @param stubDirectory   the stub directory, or empty if the trial keeps the agent's command search path
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code expectedOutcome} is blank while there are files,
	 *                                  {@code stubDirectory} is not a relative path of directory names that holds a
	 *                                  file, or a link's target with its placeholders replaced is one that a link
	 *                                  {@link WorkspaceFile} rejects
	 */
	public TestWorkspace
	{
		requireThat(files, "files").isNotNull();
		requireThat(values, "values").isNotNull();
		requireThat(expectedOutcome, "expectedOutcome").isNotNull();
		requireThat(stubDirectory, "stubDirectory").isNotNull();
		if (stubDirectory.isPresent())
		{
			String problem = StubDirectory.problem(stubDirectory.get(), files.keySet());
			if (problem != null)
			{
				throw new IllegalArgumentException("The stub directory \"" + stubDirectory.get() + "\" is invalid: " +
					problem);
			}
		}
		if (!files.isEmpty())
			requireThat(expectedOutcome, "expectedOutcome").isNotBlank();
		files = Collections.unmodifiableMap(new LinkedHashMap<>(files));
		values = Collections.unmodifiableMap(new LinkedHashMap<>(values));

		// A link's WorkspaceFile checked its target with the placeholders in place, so check the text that a trial writes
		Map<String, String> textByName = PromptTestFiles.textByName(values, expectedOutcome);
		for (Map.Entry<String, WorkspaceFile> entry : files.entrySet())
		{
			WorkspaceFile file = entry.getValue();
			if (file.link())
				WorkspaceFile.requireLinkTarget(entry.getKey(), Placeholders.fillScenario(file.content(), textByName));
		}
	}

	/**
	 * Creates the test workspace of a trial that keeps the agent's command search path.
	 *
	 * @param files           each workspace file by its path relative to the workspace root, with {@code /} separators
	 *                        and the placeholders of the path replaced
	 * @param values          the test case's value of each variable, by name
	 * @param expectedOutcome the test case's expected outcome, or an empty string if there are no files
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code expectedOutcome} is blank while there are files, or a link's target
	 *                                  with its placeholders replaced is one that a link {@link WorkspaceFile} rejects
	 */
	public TestWorkspace(Map<String, WorkspaceFile> files, Map<String, TestValue> values, String expectedOutcome)
	{
		this(files, values, expectedOutcome, Optional.empty());
	}

	/**
	 * Returns the test workspace of a trial of a test case.
	 *
	 * @param test     the prompt test
	 * @param testCase a test case of {@code test}
	 * @return the trial's test workspace
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the test case does not fit the test's workspace files
	 */
	public static TestWorkspace of(PromptTest test, TestCase testCase)
	{
		requireThat(test, "test").isNotNull();
		Map<String, WorkspaceFile> targets = test.workspaceTargets(testCase);
		if (targets.isEmpty())
			return NONE;
		return new TestWorkspace(targets, testCase.values(), testCase.expectedOutcome(), test.stubDirectory());
	}

	@Override
	public Optional<String> stubDirectory()
	{
		return stubDirectory;
	}

	@Override
	public boolean isEmpty()
	{
		return files.isEmpty();
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The method follows no link below {@code directory}, so it refuses a file whose path leads through a workspace
	 * link, including a path that a case-insensitive file system resolves through one.
	 *
	 * @throws FileAlreadyExistsException    if a file's path exists already, or a link or a file exists below
	 *                                       {@code directory} where a file's path needs a directory
	 * @throws FilledWorkspaceLimitException if the filled files hold more than
	 *                                       {@link TestWorkspaces#MAXIMUM_FILLED_BYTES}
	 */
	@Override
	public void write(Path directory) throws IOException
	{
		write(directory, TestWorkspaces.MAXIMUM_FILLED_BYTES);
	}

	/**
	 * Writes the files as {@link #write(Path)} does, with another limit on the bytes of the filled files.
	 *
	 * @param directory    the workspace root
	 * @param maximumBytes the most bytes that the filled files may hold together
	 * @throws NullPointerException          if {@code directory} is null
	 * @throws IllegalArgumentException      if {@code maximumBytes} is negative
	 * @throws FileAlreadyExistsException    if a file's path exists already, or a link or a file exists below
	 *                                       {@code directory} where a file's path needs a directory
	 * @throws FilledWorkspaceLimitException if the filled files hold more than {@code maximumBytes}
	 * @throws IOException                   if a file cannot be written
	 */
	public void write(Path directory, long maximumBytes) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(maximumBytes, "maximumBytes").isNotNegative();
		FilledWorkspaceSize size = new FilledWorkspaceSize(maximumBytes);
		// createParents creates only directories below the root
		if (!files.isEmpty())
			Files.createDirectories(directory);
		for (Map.Entry<String, WorkspaceFile> entry : files.entrySet())
		{
			Path target = directory.resolve(entry.getKey());
			if (Files.exists(target, LinkOption.NOFOLLOW_LINKS))
				throw new FileAlreadyExistsException(target.toString());
			TestWorkspaces.createParents(directory, target.getParent(), new ArrayList<>());
			WorkspaceFile file = entry.getValue();
			if (file.link())
				TestWorkspaces.writeLink(file.content(), target, values, expectedOutcome);
			else if (file.binary())
			{
				byte[] bytes = file.bytes();
				size.add(bytes.length, entry.getKey());
				Files.write(target, bytes, StandardOpenOption.CREATE_NEW);
			}
			else
				TestWorkspaces.writeText(file.content(), target, entry.getKey(), values, expectedOutcome, size);
			if (runsExecutable(entry.getKey(), file, stubDirectory))
				PortableFiles.makeExecutable(target);
		}
	}

	/**
	 * Indicates whether the trial of any test case runs a workspace file executable.
	 *
	 * @param file          the workspace file, whose path may contain {@code {{name}}} placeholders
	 * @param stubDirectory the prompt test's stub directory, or empty if it has none
	 * @param testCases     test cases of the prompt test
	 * @return {@code true} if the file is executable, or is a stub program in the workspace of one of the test cases
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static boolean runsExecutable(WorkspaceFile file, Optional<String> stubDirectory, List<TestCase> testCases)
	{
		requireThat(file, "file").isNotNull();
		requireThat(stubDirectory, "stubDirectory").isNotNull();
		requireThat(testCases, "testCases").isNotNull();
		return testCases.stream().anyMatch(testCase ->
		{
			String target = Placeholders.fillScenario(file.path(),
				PromptTestFiles.textByName(testCase.values(), testCase.expectedOutcome()));
			return runsExecutable(target, file, stubDirectory);
		});
	}

	/**
	 * Indicates whether a trial runs a workspace file executable: an executable file, and every file of the stub
	 * directory that is not a link.
	 *
	 * @param target        the file's path in the trial's workspace, with {@code /} separators
	 * @param file          the workspace file
	 * @param stubDirectory the stub directory, or empty if there is none
	 * @return {@code true} if the trial runs the file executable
	 */
	private static boolean runsExecutable(String target, WorkspaceFile file, Optional<String> stubDirectory)
	{
		boolean stub = stubDirectory.isPresent() && !file.link() && target.startsWith(stubDirectory.get() + "/");
		return stub || file.executable();
	}
}
