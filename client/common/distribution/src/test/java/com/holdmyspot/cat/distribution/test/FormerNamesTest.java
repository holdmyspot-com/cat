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
 * Tests that no shipped rule, skill or agent definition names a former agent, body, rule or skill.
 */
public final class FormerNamesTest
{
	/**
	 * The former names, built in parts so that this file does not name them.
	 */
	private static final Pattern FORMER = Pattern.compile("plan-(?:builder|executor|review)|review-" + "plan");

	/**
	 * Creates the test.
	 */
	public FormerNamesTest()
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
	 * Verifies that no shipped file, and no shipped file name, holds a former name.
	 *
	 * @param folder the class-path folder whose files to read
	 * @throws IOException        if a file cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test(dataProvider = "shippedFolders")
	public void shippedFilesNameNoFormerName(String folder) throws IOException, URISyntaxException
	{
		// Requirement: R-I102
		// Requirement: R-I103
		List<String> offenders = new ArrayList<>();
		Enumeration<URL> roots = FormerNamesTest.class.getClassLoader().getResources(folder);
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
	 * Adds each file below a folder whose path or text holds a former name.
	 *
	 * @param folder    the folder to search
	 * @param offenders receives the file, and the line when the text holds the name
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
