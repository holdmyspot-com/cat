package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests that the text CAT ships uses the word "executor" only for CAT's implementer agents.
 */
public final class ExecutorTermTest
{
	/**
	 * A use of the word.
	 */
	private static final Pattern TERM = Pattern.compile("(?i)\\bexecutors?\\b");
	/**
	 * The lines that are titles naming the implementer agents.
	 */
	private static final List<String> TITLES = List.of("# Executor", "# Delegation: Executor Agents");

	/**
	 * Creates the test.
	 */
	public ExecutorTermTest()
	{
	}

	/**
	 * Supplies each class-path folder that holds shipped prompt text.
	 *
	 * @return the folder's name
	 */
	@DataProvider
	public Object[][] shippedFolders()
	{
		return new Object[][]{{"rules"}, {"skills"}, {"agents"}};
	}

	/**
	 * Verifies that every use of "executor" in a shipped rule, skill or agent definition is an {@code executor-<tier>}
	 * or {@code executor-*} agent name, a file name {@code executor.md} or {@code executor-agents.md}, "executor
	 * agent(s)", a title of the executor agents, or a capitalized {@code Executor} in a code span.
	 *
	 * @param folder the class-path folder whose files to read
	 * @throws IOException        if a file cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test(dataProvider = "shippedFolders")
	public void executorNamesOnlyImplementerAgents(String folder) throws IOException, URISyntaxException
	{
		// Requirement: R-I104
		List<String> offenders = new ArrayList<>();
		Enumeration<URL> roots = ExecutorTermTest.class.getClassLoader().getResources(folder);
		requireThat(roots.hasMoreElements(), "hasShippedFolder").isTrue();
		while (roots.hasMoreElements())
		{
			URI root = roots.nextElement().toURI();
			if (!root.getScheme().equals("jar"))
			{
				collectOffenders(Path.of(root), offenders);
				continue;
			}
			String location = root.getSchemeSpecificPart();
			Path jar = Path.of(new URI(location.substring(0, location.indexOf("!/"))));
			try (FileSystem contents = FileSystems.newFileSystem(jar))
			{
				collectOffenders(contents.getPath("/" + folder), offenders);
			}
		}
		requireThat(offenders, "offenders").isEmpty();
	}

	/**
	 * Adds each use of the word below a folder that is not allowed.
	 *
	 * @param folder    the folder to search
	 * @param offenders receives the file and line of each offending use
	 * @throws IOException if a file cannot be read
	 */
	private static void collectOffenders(Path folder, List<String> offenders) throws IOException
	{
		try (Stream<Path> files = Files.walk(folder))
		{
			for (Path file : files.filter(path -> path.toString().endsWith(".md") ||
				path.toString().endsWith(".toml")).toList())
			{
				List<String> lines = Files.readAllLines(file);
				for (int i = 0; i < lines.size(); ++i)
				{
					String line = lines.get(i);
					Matcher matcher = TERM.matcher(line);
					while (matcher.find())
					{
						if (!isAllowed(line, matcher.start(), matcher.end()))
							offenders.add(file.toUri() + ":" + (i + 1) + ": " + line.strip());
					}
				}
			}
		}
	}

	/**
	 * Returns {@code true} if a use of the word names CAT's implementer agents.
	 *
	 * @param line  the line that holds the use
	 * @param start the index of the word's first character
	 * @param end   the index after the word's last character
	 * @return {@code true} if the use is allowed
	 */
	private static boolean isAllowed(String line, int start, int end)
	{
		if (TITLES.contains(line.strip()))
			return true;
		String before = line.substring(0, start);
		if (before.endsWith("-") && !before.endsWith("cat-"))
			return false;
		String after = line.substring(end);
		if (after.startsWith("-") || after.startsWith(".md") || after.startsWith(" agent"))
			return true;
		if (!line.substring(start, end).startsWith("E"))
			return false;
		int opening = before.lastIndexOf('`');
		return opening >= 0 && before.chars().filter(c -> c == '`').count() % 2 == 1 &&
			line.indexOf('`', end) >= 0;
	}
}
