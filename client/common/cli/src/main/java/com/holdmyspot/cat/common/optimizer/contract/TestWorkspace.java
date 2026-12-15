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
import java.nio.file.attribute.PosixFilePermission;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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
	 * @throws IllegalArgumentException if {@code expectedOutcome} is blank while there are files, or
	 *                                  {@code stubDirectory} is not a relative path of directory names that holds a
	 *                                  file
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
	}

	/**
	 * Creates the test workspace of a trial that keeps the agent's command search path.
	 *
	 * @param files           each workspace file by its path relative to the workspace root, with {@code /} separators
	 *                        and the placeholders of the path replaced
	 * @param values          the test case's value of each variable, by name
	 * @param expectedOutcome the test case's expected outcome, or an empty string if there are no files
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code expectedOutcome} is blank while there are files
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

	@Override
	public void write(Path directory) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		for (Map.Entry<String, WorkspaceFile> entry : files.entrySet())
		{
			Path target = directory.resolve(entry.getKey());
			if (Files.exists(target, LinkOption.NOFOLLOW_LINKS))
				throw new FileAlreadyExistsException(target.toString());
			Files.createDirectories(target.getParent());
			WorkspaceFile file = entry.getValue();
			if (file.link())
				TestWorkspaces.writeLink(file.content(), target, values, expectedOutcome);
			else if (file.binary())
				Files.write(target, file.bytes(), StandardOpenOption.CREATE_NEW);
			else
				TestWorkspaces.writeText(file.content(), target, values, expectedOutcome);
			if (stubDirectory.isPresent() && !file.link() && entry.getKey().startsWith(stubDirectory.get() + "/"))
				makeRunnable(target);
		}
	}

	/**
	 * Lets the owner, group and others who may read a stub program run it. A file system without POSIX permissions
	 * decides by the file's name, so nothing changes there.
	 *
	 * @param program the stub program
	 * @throws IOException if the file's mode cannot be read or set
	 */
	private static void makeRunnable(Path program) throws IOException
	{
		Set<PosixFilePermission> mode = EnumSet.noneOf(PosixFilePermission.class);
		mode.addAll(PortableFiles.mode(program));
		mode.add(PosixFilePermission.OWNER_EXECUTE);
		if (mode.contains(PosixFilePermission.GROUP_READ))
			mode.add(PosixFilePermission.GROUP_EXECUTE);
		if (mode.contains(PosixFilePermission.OTHERS_READ))
			mode.add(PosixFilePermission.OTHERS_EXECUTE);
		PortableFiles.setMode(program, mode);
	}
}
