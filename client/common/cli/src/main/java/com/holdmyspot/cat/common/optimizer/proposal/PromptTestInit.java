package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestFiles;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Creates the layout of one new prompt test in the draft directory: the test's directory, its {@code workspace/} and
 * {@code examples/} directories and the symbolic links that the test's workspace holds. The layout is the part of a
 * prompt test that follows from the test's directory and the project's files alone, so the tool writes it and the
 * author writes only the content that needs judgment.
 * <p>
 * The tool never overwrites. It refuses a test directory that already exists in the draft directory, so it cannot
 * damage a recorded test or an earlier draft, and it creates nothing when it refuses. It writes no
 * {@code scenario.md}, {@code values.json} or example file, and it does not check that a link's target exists:
 * {@code contract check} reads the links.
 */
public final class PromptTestInit
{
	/**
	 * Prevents instantiation.
	 */
	private PromptTestInit()
	{
	}

	/**
	 * A workspace link to create.
	 *
	 * @param workspacePath the link's path below {@code workspace/}
	 * @param target        the link's target, a path relative to the project
	 */
	public record Link(Path workspacePath, Path target)
	{
		/**
		 * Creates a link.
		 *
		 * @param workspacePath the link's path below {@code workspace/}
		 * @param target        the link's target, a path relative to the project
		 * @throws NullPointerException if any of the arguments are null
		 */
		public Link
		{
			requireThat(workspacePath, "workspacePath").isNotNull();
			requireThat(target, "target").isNotNull();
		}
	}

	/**
	 * Creates a new prompt test's layout in the draft directory and prints what it created, or prints every problem
	 * and creates nothing.
	 *
	 * @param draft         the draft directory, which mirrors the project's paths
	 * @param draftName     the draft directory's name, which messages use
	 * @param testDirectory the new test's directory, relative to the project
	 * @param links         the symbolic links to create in the test's {@code workspace/} directory
	 * @param out           receives the report
	 * @return 0 if the layout was created, or 1 if a problem prevented it
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the layout cannot be created. The part of it that was created is deleted.
	 */
	public static int create(Path draft, String draftName, Path testDirectory, List<Link> links, PrintStream out)
		throws IOException
	{
		requireThat(draft, "draft").isNotNull();
		requireThat(draftName, "draftName").isNotNull();
		requireThat(testDirectory, "testDirectory").isNotNull();
		requireThat(links, "links").isNotNull();
		requireThat(out, "out").isNotNull();

		List<String> problems = problems(draft, draftName, testDirectory, links);
		if (!problems.isEmpty())
		{
			out.println("`contract init` created nothing:");
			for (String problem : problems)
				out.println("- " + problem);
			return 1;
		}

		Path test = draft.resolve(testDirectory);
		Path workspace = test.resolve(PromptTestFiles.WORKSPACE);
		Set<String> directories = new TreeSet<>();
		Set<String> linkLines = new TreeSet<>();
		String testText = PortablePaths.text(testDirectory);
		directories.add(testText + "/" + PromptTestFiles.EXAMPLES + "/");
		directories.add(testText + "/" + PromptTestFiles.WORKSPACE + "/");
		try
		{
			Files.createDirectories(test.resolve(PromptTestFiles.EXAMPLES));
			Files.createDirectories(workspace);
			for (Link link : links)
			{
				Path linkFile = workspace.resolve(link.workspacePath());
				Path parent = linkFile.getParent();
				Files.createDirectories(parent);
				Path directory = testDirectory.resolve(PromptTestFiles.WORKSPACE).resolve(link.workspacePath()).
					getParent();
				// The text is relative to the link's own directory, which is how the workspace reader resolves it
				Path text = directory.relativize(link.target());
				Files.createSymbolicLink(linkFile, text);
				for (Path ancestor = link.workspacePath().getParent(); ancestor != null; ancestor = ancestor.getParent())
				{
					directories.add(testText + "/" + PromptTestFiles.WORKSPACE + "/" + PortablePaths.text(ancestor) + "/");
				}
				linkLines.add("- `" + testText + "/" + PromptTestFiles.WORKSPACE + "/" +
					PortablePaths.text(link.workspacePath()) + "` -> `" + PortablePaths.text(text) + "`");
			}
		}
		catch (IOException e)
		{
			try
			{
				TemporaryDirectories.deleteRecursively(test);
			}
			catch (IOException suppressed)
			{
				e.addSuppressed(suppressed);
			}
			throw e;
		}

		String newline = System.lineSeparator();
		StringBuilder report = new StringBuilder(512);
		report.append("Created the prompt test `").append(testText).append("` in the draft directory `").
			append(draftName).append("`:").append(newline);
		for (String directory : directories)
			report.append("- `").append(directory).append('`').append(newline);
		for (String line : linkLines)
			report.append(line).append(newline);
		report.append(newline).
			append("Still to write: `scenario.md` and `values.json` in the test's directory, and each example below ").
			append("`examples/<assertion id>/<example id>/`. List the test in the `tests` of the proposal file, then ").
			append("run `contract check`.").append(newline);
		out.print(report);
		return 0;
	}

	/**
	 * Finds every reason that the layout cannot be created.
	 *
	 * @param draft         the draft directory
	 * @param draftName     the draft directory's name
	 * @param testDirectory the new test's directory
	 * @param links         the links to create
	 * @return the problems, which is empty if the layout can be created
	 */
	private static List<String> problems(Path draft, String draftName, Path testDirectory, List<Link> links)
	{
		List<String> problems = new ArrayList<>();
		String testText = PortablePaths.text(testDirectory);
		Optional<Path> root = Optional.empty();
		if (isNormalizedBelow(testDirectory))
			root = PromptTestLocations.rootOf(testDirectory);
		if (root.isEmpty() || testDirectory.equals(root.get()))
		{
			problems.add("`" + testText + "` is not the directory of a prompt test: it must be a normalized relative " +
				"path below `.cat/tests` or below a module's `src/test/resources`. Give the directory as the proposal " +
				"file names it.");
		}
		else if (Files.exists(draft.resolve(testDirectory), LinkOption.NOFOLLOW_LINKS))
		{
			problems.add("`" + testText + "` already exists in the draft directory `" + draftName + "`. `contract init` " +
				"creates only a new prompt test and never overwrites.");
		}

		Set<Path> valid = new HashSet<>();
		List<Path> ordered = new ArrayList<>();
		Set<Path> repeated = new HashSet<>();
		for (Link link : links)
		{
			String linkText = PortablePaths.text(link.workspacePath());
			boolean linkValid = isNormalizedBelow(link.workspacePath());
			if (!linkValid)
			{
				problems.add("the link's path `" + linkText + "` is not a normalized path below `workspace/`.");
			}
			if (!isNormalizedBelow(link.target()))
			{
				problems.add("the target `" + PortablePaths.text(link.target()) + "` of the link `" + linkText +
					"` is not a normalized path below the project.");
			}
			if (linkValid)
			{
				if (valid.add(link.workspacePath()))
					ordered.add(link.workspacePath());
				else if (repeated.add(link.workspacePath()))
					problems.add("the link `" + linkText + "` is given more than once.");
			}
		}
		for (Path path : ordered)
		{
			for (Path other : ordered)
			{
				if (!path.equals(other) && path.startsWith(other))
				{
					problems.add("the link `" + PortablePaths.text(path) + "` lies below the link `" +
						PortablePaths.text(other) + "`.");
				}
			}
		}
		return problems;
	}

	/**
	 * Indicates whether a path is relative, not empty, normalized and does not leave the directory that it is relative
	 * to.
	 *
	 * @param path a path
	 * @return {@code true} if the path is a normalized path below its directory
	 */
	private static boolean isNormalizedBelow(Path path)
	{
		if (PortablePaths.isRooted(path) || path.toString().isEmpty() || !path.normalize().equals(path))
			return false;
		return !path.getName(0).toString().equals("..");
	}
}
