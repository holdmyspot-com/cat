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
 * Tests that no shipped rule, agent definition or hook names one of CAT's former skills as a command or as a path in
 * a skill folder, because no plugin offers those skills any more.
 */
public final class FormerSkillNamesTest
{
	/**
	 * The names of the former skills.
	 */
	private static final String NAMES = "(?:code-flow-review|get-history|git-amend|git-commit|git-merge-linear|" +
		"git-rebase|git-rewrite-history|git-squash|help|prompt-optimizer|question-plan|remote-runner-session|" +
		"sandbox-status|uninstall|update)";
	/**
	 * A former skill named as a command, such as {@code /cat:update} or {@code cat:update}, or as a path in a skill
	 * folder, such as {@code skills/update}.
	 */
	private static final Pattern FORMER = Pattern.compile("(?<![\\w-])(?:/?cat:|skills/)" + NAMES + "(?![\\w-])");

	/**
	 * Creates the test.
	 */
	public FormerSkillNamesTest()
	{
	}

	/**
	 * Supplies each class-path folder that holds shipped prompt text or hook commands.
	 *
	 * @return the folder's name
	 */
	@DataProvider
	public Object[][] shippedFolders()
	{
		return new Object[][]{{"rules"}, {"agents"}, {"hooks"}};
	}

	/**
	 * Verifies that no shipped file, and no shipped file name, names a former skill.
	 *
	 * @param folder the class-path folder whose files to read
	 * @throws IOException        if a file cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test(dataProvider = "shippedFolders")
	public void shippedFilesNameNoFormerSkill(String folder) throws IOException, URISyntaxException
	{
		// Requirement: R-I215
		List<String> offenders = new ArrayList<>();
		Enumeration<URL> roots = FormerSkillNamesTest.class.getClassLoader().getResources(folder);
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
	 * Adds each file below a folder whose path or text names a former skill.
	 *
	 * @param folder    the folder to search
	 * @param offenders receives the file, and the line when the text names the skill
	 * @throws IOException if a file cannot be read
	 */
	private static void collectOffenders(Path folder, List<String> offenders) throws IOException
	{
		try (Stream<Path> files = Files.walk(folder))
		{
			for (Path file : files.filter(Files::isRegularFile).toList())
			{
				if (FORMER.matcher(file.toString()).find())
					offenders.add(file.toUri().toString());
				List<String> lines = Files.readAllLines(file);
				for (int i = 0; i < lines.size(); ++i)
				{
					Matcher matcher = FORMER.matcher(lines.get(i));
					if (matcher.find())
						offenders.add(file.toUri() + ":" + (i + 1) + ": " + matcher.group());
				}
			}
		}
	}
}
