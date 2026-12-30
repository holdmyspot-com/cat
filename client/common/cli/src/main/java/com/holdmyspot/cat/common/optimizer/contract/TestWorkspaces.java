package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortableFiles;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Matcher;

/**
 * Copies a prompt test's workspace files into a trial's workspace for one test case, creating each workspace link as a
 * link.
 */
public final class TestWorkspaces
{
	/**
	 * The most bytes that the workspace files of one test case hold together, with its values and generated content
	 * filled in. It is as many bytes as reading a prompt test takes of its files, which bounds the disk space and the
	 * time that a value or a generator call can otherwise multiply.
	 */
	public static final long MAXIMUM_FILLED_BYTES = WorkspaceReadBudget.MAXIMUM_BYTES;

	/**
	 * Prevents instantiation.
	 */
	private TestWorkspaces()
	{
	}

	/**
	 * Copies every workspace file to its path in a workspace, creating a workspace link as a link. Placeholders are
	 * replaced in file names, in link targets and in the content of files that are valid UTF-8; other files are copied
	 * unchanged. A copy of an executable file is executable. Nothing is written unless every workspace file can be.
	 *
	 * @param files     the prompt test's files
	 * @param testCase  a valid test case of the prompt test
	 * @param workspace the trial's workspace root, which already holds the staged source
	 * @throws NullPointerException          if any of the arguments are null
	 * @throws IllegalArgumentException      if the prompt test rejects the test case
	 * @throws WorkspaceCollisionException   if a workspace file's path already exists in the workspace, or one of its
	 *                                       parent directories exists as another kind of file
	 * @throws FilledWorkspaceLimitException if the filled workspace files hold more than
	 *                                       {@link #MAXIMUM_FILLED_BYTES}
	 * @throws IOException                   if a file cannot be read or written
	 */
	public static void copy(PromptTestFiles files, TestCase testCase, Path workspace) throws IOException
	{
		copy(files, testCase, workspace, MAXIMUM_FILLED_BYTES);
	}

	/**
	 * Copies every workspace file into a workspace as {@link #copy(PromptTestFiles, TestCase, Path)} does, with another
	 * limit on the bytes of the filled workspace files.
	 *
	 * @param files        the prompt test's files
	 * @param testCase     a valid test case of the prompt test
	 * @param workspace    the trial's workspace root, which already holds the staged source
	 * @param maximumBytes the most bytes that the filled workspace files may hold together
	 * @throws NullPointerException          if any of the arguments are null
	 * @throws IllegalArgumentException      if the prompt test rejects the test case, or {@code maximumBytes} is negative
	 * @throws WorkspaceCollisionException   if a workspace file's path already exists in the workspace, or one of its
	 *                                       parent directories exists as another kind of file
	 * @throws FilledWorkspaceLimitException if the filled workspace files hold more than {@code maximumBytes}
	 * @throws IOException                   if a file cannot be read or written
	 */
	public static void copy(PromptTestFiles files, TestCase testCase, Path workspace, long maximumBytes)
		throws IOException
	{
		requireThat(files, "files").isNotNull();
		requireThat(testCase, "testCase").isNotNull();
		requireThat(workspace, "workspace").isNotNull();
		requireThat(maximumBytes, "maximumBytes").isNotNegative();
		requireFree(files, testCase, workspace, _ -> false);
		Map<PromptTestFiles.WorkspaceEntry, String> targets = files.targets(testCase);
		FilledWorkspaceSize size = new FilledWorkspaceSize(maximumBytes);

		List<Path> created = new ArrayList<>();
		try
		{
			for (Map.Entry<PromptTestFiles.WorkspaceEntry, String> entry : targets.entrySet())
			{
				PromptTestFiles.WorkspaceEntry workspaceFile = entry.getKey();
				Path source = files.source(workspaceFile);
				Path target = workspace.resolve(entry.getValue());
				createParents(workspace, target.getParent(), created);
				if (workspaceFile.link().isPresent())
					writeLink(workspaceFile.link().get(), target, testCase.values(), testCase.expectedOutcome());
				else if (workspaceFile.text())
				{
					writeText(Files.readString(source), target, entry.getValue(), testCase.values(), testCase.expectedOutcome(),
						size);
					if (PortableFiles.isExecutable(source))
						PortableFiles.makeExecutable(target);
				}
				else
				{
					size.add(Files.size(source), entry.getValue());
					Files.copy(source, target);
				}
				created.add(target);
			}
		}
		catch (IOException | RuntimeException e)
		{
			for (Path path : created.reversed())
			{
				try
				{
					Files.deleteIfExists(path);
				}
				catch (IOException suppressed)
				{
					e.addSuppressed(suppressed);
				}
			}
			throw e;
		}
	}

	/**
	 * Verifies that no workspace file of a test case lands on a path that a workspace holds, or needs as a directory a
	 * path where the workspace holds a file, without writing anything.
	 *
	 * @param files     the prompt test's files
	 * @param testCase  a valid test case of the prompt test
	 * @param workspace a directory that holds the files that a trial's workspace holds before the workspace files
	 *                  arrive, such as the staged source or the project that it is staged from
	 * @param omitted   whether the workspace leaves out a path of {@code workspace}, as the staging that copies the
	 *                  project does for the paths that trials do not receive; an omitted path does not collide
	 * @throws NullPointerException        if any of the arguments are null
	 * @throws IllegalArgumentException    if the prompt test rejects the test case
	 * @throws WorkspaceCollisionException if a workspace file's path exists in the workspace, or one of its parent
	 *                                     directories exists as another kind of file
	 */
	public static void requireFree(PromptTestFiles files, TestCase testCase, Path workspace, Predicate<Path> omitted)
		throws WorkspaceCollisionException
	{
		requireThat(files, "files").isNotNull();
		requireThat(testCase, "testCase").isNotNull();
		requireThat(workspace, "workspace").isNotNull();
		requireThat(omitted, "omitted").isNotNull();
		requireFree(List.copyOf(files.targets(testCase).values()), workspace, omitted);
	}

	/**
	 * Verifies that no path lands on a path that a workspace holds, or needs as a directory a path where the workspace
	 * holds a file. Each directory that the paths need is looked up once.
	 *
	 * @param targets   where each workspace file lands, relative to the workspace root, with {@code /} separators
	 * @param workspace the directory that holds the files that are there before the workspace files arrive
	 * @param omitted   whether the workspace leaves out a path of {@code workspace}
	 * @throws WorkspaceCollisionException if a target exists in the workspace, or one of its parent directories exists as
	 *                                     another kind of file
	 */
	private static void requireFree(List<String> targets, Path workspace, Predicate<Path> omitted)
		throws WorkspaceCollisionException
	{
		Set<String> seenParents = new HashSet<>();
		for (String target : targets)
		{
			Path held = workspace.resolve(target);
			if (Files.exists(held, LinkOption.NOFOLLOW_LINKS) && !omitted.test(held))
				throw new WorkspaceCollisionException(target, "A workspace file lands at a path that the workspace holds");
			for (String parent : unseenParents(target, seenParents))
			{
				Path path = workspace.resolve(parent);
				if (Files.exists(path, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) &&
					!omitted.test(path))
				{
					throw new WorkspaceCollisionException(parent, "A workspace file needs this path as a directory, but " +
						"the workspace holds a file there");
				}
			}
		}
	}

	/**
	 * Returns the directories that a path needs and that no earlier path needed.
	 *
	 * @param path a relative path with {@code /} separators
	 * @param seen the directories that earlier paths needed, which receives the returned ones
	 * @return the directories, outermost first
	 */
	private static List<String> unseenParents(String path, Set<String> seen)
	{
		List<String> parents = new ArrayList<>();
		// Deepest first: every parent of a seen directory is seen too, so the walk ends at the first one
		for (int slash = path.lastIndexOf('/'); slash != -1; slash = path.lastIndexOf('/', slash - 1))
		{
			String parent = path.substring(0, slash);
			if (!seen.add(parent))
				break;
			parents.add(parent);
		}
		return parents.reversed();
	}

	/**
	 * Returns the collision that {@link #requireFree(PromptTestFiles, TestCase, Path, Predicate)} reports for each test
	 * case that has one. A test case that the prompt test rejects has none. Test cases whose workspace files land at the
	 * same paths, as all of them do when no path has a placeholder, share one look at the workspace.
	 *
	 * @param files     the prompt test's files
	 * @param testCases test cases of the prompt test
	 * @param workspace a directory that holds the files that a trial's workspace holds before the workspace files arrive
	 * @param omitted   whether the workspace leaves out a path of {@code workspace}; an omitted path does not collide
	 * @return each collision by the index of its test case in {@code testCases}, in index order
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static SortedMap<Integer, WorkspaceCollisionException> collisions(PromptTestFiles files,
		List<TestCase> testCases, Path workspace, Predicate<Path> omitted)
	{
		requireThat(files, "files").isNotNull();
		requireThat(testCases, "testCases").isNotNull();
		requireThat(workspace, "workspace").isNotNull();
		requireThat(omitted, "omitted").isNotNull();
		SortedMap<Integer, WorkspaceCollisionException> collisions = new TreeMap<>();
		Map<List<String>, Optional<WorkspaceCollisionException>> collisionByTargets = new HashMap<>();
		TargetConflicts conflicts = new TargetConflicts(files.workspaceFiles());
		for (int i = 0; i < testCases.size(); ++i)
		{
			List<String> targets;
			try
			{
				targets = List.copyOf(files.targets(conflicts, testCases.get(i)).values());
			}
			catch (IllegalArgumentException _)
			{
				// The mechanical checks of the test case report why the prompt test rejects it
				continue;
			}
			Optional<WorkspaceCollisionException> collision = collisionByTargets.computeIfAbsent(targets,
				paths -> collision(paths, workspace, omitted));
			if (collision.isPresent())
				collisions.put(i, collision.get());
		}
		return collisions;
	}

	/**
	 * Returns the collision of paths with the files that a workspace holds.
	 *
	 * @param targets   where each workspace file lands, relative to the workspace root, with {@code /} separators
	 * @param workspace the directory that holds the files that are there before the workspace files arrive
	 * @param omitted   whether the workspace leaves out a path of {@code workspace}
	 * @return the first collision, or empty if there is none
	 */
	private static Optional<WorkspaceCollisionException> collision(List<String> targets, Path workspace,
		Predicate<Path> omitted)
	{
		try
		{
			requireFree(targets, workspace, omitted);
			return Optional.empty();
		}
		catch (WorkspaceCollisionException e)
		{
			return Optional.of(e);
		}
	}

	/**
	 * Creates the missing directories of a path below the workspace, without following a link below the workspace root.
	 *
	 * @param workspace the workspace root
	 * @param directory the directory to create, which is the workspace root or lies below it
	 * @param created   receives each directory that this method creates, parents first
	 * @throws FileAlreadyExistsException if a link or a file exists where a directory is needed
	 * @throws IOException                if a directory cannot be created
	 */
	static void createParents(Path workspace, Path directory, List<Path> created) throws IOException
	{
		if (directory.equals(workspace))
			return;
		// NOFOLLOW_LINKS covers only a path's last name, so check every ancestor before this directory: an existing
		// directory below a link would otherwise pass, and the write would go where the link leads
		createParents(workspace, directory.getParent(), created);
		if (Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
			return;
		Files.createDirectory(directory);
		created.add(directory);
	}

	/**
	 * Creates a new symbolic link with the placeholders of its target replaced.
	 *
	 * @param link            the link's target relative to the link's directory, with {@code /} separators
	 * @param target          the path of the link, which must not exist
	 * @param values          the test case's value of each variable, by name
	 * @param expectedOutcome the test case's expected outcome
	 * @throws IOException if the link cannot be created
	 */
	static void writeLink(String link, Path target, Map<String, TestValue> values, String expectedOutcome)
		throws IOException
	{
		String filled = Placeholders.fillScenario(link, PromptTestFiles.textByName(values, expectedOutcome));
		Files.createSymbolicLink(target, target.getFileSystem().getPath(filled));
	}

	/**
	 * Writes a new text file with its placeholders replaced: each declared variable's {@code {{name}}} by its value,
	 * expanding a generated value, and {@code {{expected_outcome}}} by the expected outcome. Other text in double
	 * braces stays as it is.
	 *
	 * @param content         the workspace file's content
	 * @param target          the path to write, which must not exist
	 * @param file            {@code target} relative to the workspace
	 * @param values          the test case's value of each variable, by name
	 * @param expectedOutcome the test case's expected outcome
	 * @param size            counts the bytes of the workspace's files, this one included
	 * @throws FilledWorkspaceLimitException if the file's bytes pass the limit of {@code size}, in which case the file
	 *                                       is removed
	 * @throws IOException                   if the file cannot be written
	 */
	static void writeText(String content, Path target, String file, Map<String, TestValue> values,
		String expectedOutcome, FilledWorkspaceSize size) throws IOException
	{
		try (OutputStream fileContent = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW,
			StandardOpenOption.WRITE);
			Writer out = new BufferedWriter(new OutputStreamWriter(size.counted(fileContent, file),
				StandardCharsets.UTF_8.newEncoder())))
		{
			Matcher placeholder = Placeholders.SCENARIO_PLACEHOLDER.matcher(content);
			int end = 0;
			while (placeholder.find())
			{
				out.write(content, end, placeholder.start() - end);
				String name = placeholder.group(1);
				TestValue value = values.get(name);
				if (name.equals(TestCase.EXPECTED_OUTCOME))
					out.write(expectedOutcome);
				else if (value instanceof TestValue.Text text)
					out.write(text.text());
				else if (value instanceof TestValue.Generated generated)
					generated.write(out);
				else
					out.write(placeholder.group());
				end = placeholder.end();
			}
			out.write(content, end, content.length() - end);
		}
		catch (FilledWorkspaceLimitException e)
		{
			try
			{
				Files.delete(target);
			}
			catch (IOException suppressed)
			{
				e.addSuppressed(suppressed);
			}
			throw e;
		}
	}
}
