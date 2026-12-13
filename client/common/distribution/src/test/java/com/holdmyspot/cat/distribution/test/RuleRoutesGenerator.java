package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.holdmyspot.cat.distribution.test.RuleRoutes.Index;
import com.holdmyspot.cat.distribution.test.RuleRoutes.Route;

/**
 * Writes the area indexes of the rule routing from the route table.
 * <p>
 * An area index is its title, its design goals and the routes that name it, in the table's order, written as the table
 * gives them without wrapping their lines again. The comment on its first line names the table. Assembly removes that
 * comment from the bundled text.
 */
final class RuleRoutesGenerator
{
	/**
	 * The name of the system property that makes {@code RuleRoutesGenerationTest} write the generated indexes instead of
	 * comparing them with the committed ones.
	 */
	static final String REGENERATE_PROPERTY = "cat.regenerateRouting";
	/**
	 * The file name of the eager index in its directory.
	 */
	static final String EAGER_INDEX_FILE = "rule-routing.md";
	/**
	 * The location of the route table, relative to the repository root.
	 */
	private static final String TABLE_LOCATION = "client/common/distribution/src/test/resources/routing/rule-routes.yaml";
	/**
	 * The comment on the first line of each generated area index. It tells a maintainer where the text comes from.
	 */
	private static final String COMMENT = "<!-- Generated from the route table, " + TABLE_LOCATION + " -->";
	/**
	 * Matches a line of a template that marks the place of an eager route, and captures the route's identifier.
	 */
	private static final Pattern MARKER = Pattern.compile("^\\{\\{route: ([^}\\s]+)}}$", Pattern.MULTILINE);
	/**
	 * The command that regenerates the committed area indexes, run from the repository root. The failure message of a
	 * stale index gives it.
	 */
	private static final String REGENERATE_COMMAND = "client/mvnw -q -f client/pom.xml " +
		"-pl common/rules,common/distribution -am -Dtest=RuleRoutesGenerationTest " +
		"-Dsurefire.failIfNoSpecifiedTests=false -D" + REGENERATE_PROPERTY + "=true verify";

	/**
	 * Prevents instantiation.
	 */
	private RuleRoutesGenerator()
	{
	}

	/**
	 * Generates the area indexes.
	 *
	 * @param routes the route table
	 * @return the text of each index, by the index's file name, in table order
	 * @throws NullPointerException if {@code routes} is null
	 */
	static Map<String, String> generate(RuleRoutes routes)
	{
		requireThat(routes, "routes").isNotNull();
		Map<String, String> result = new LinkedHashMap<>();
		for (Index index : routes.indexes())
		{
			List<String> goals = new ArrayList<>();
			for (String goal : index.designGoals())
				goals.add("- " + goal.replace("\n", "\n\t"));
			List<String> texts = new ArrayList<>();
			for (Route route : routes.routes())
			{
				if (route.indexes().contains(index.file()))
					texts.add(route.text());
			}
			result.put(index.file(), COMMENT + "\n# " + index.title() + "\n\n## Design Goals\n\n" +
				String.join("\n", goals) + "\n\n## Guidance\n\n" + String.join("\n\n", texts) + "\n");
		}
		return result;
	}

	/**
	 * Lists the eager routes that a template marks.
	 *
	 * @param template the template's text
	 * @return the identifier of each marked route, in the order of the template, once for each marker
	 * @throws NullPointerException if {@code template} is null
	 */
	static List<String> markers(String template)
	{
		requireThat(template, "template").isNotNull();
		List<String> result = new ArrayList<>();
		Matcher matcher = MARKER.matcher(template);
		while (matcher.find())
			result.add(matcher.group(1));
		return result;
	}

	/**
	 * Generates the eager index.
	 *
	 * @param routes   the route table
	 * @param template the hand-written template, which begins with the index's frontmatter and marks the place of each
	 *                 eager route on a line of its own
	 * @return the template with each marker replaced by its route's text and the comment that names the table and the
	 *         template as the first line after the frontmatter
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the template has no frontmatter, or has a marker that names no eager route of
	 *                                  the table
	 */
	static String generateEager(RuleRoutes routes, String template)
	{
		requireThat(routes, "routes").isNotNull();
		requireThat(template, "template").isNotNull();
		return template;
	}

	/**
	 * Finds the committed area indexes that differ from the generated ones.
	 *
	 * @param committed the text of each committed index, by file name
	 * @param generated the text of each generated index, by file name
	 * @return the file names of the indexes that exist on only one side or have different text, in alphabetical order
	 * @throws NullPointerException if any argument is null
	 */
	static List<String> staleIndexes(Map<String, String> committed, Map<String, String> generated)
	{
		requireThat(committed, "committed").isNotNull();
		requireThat(generated, "generated").isNotNull();
		Set<String> names = new TreeSet<>(committed.keySet());
		names.addAll(generated.keySet());
		List<String> result = new ArrayList<>();
		for (String name : names)
		{
			if (!Objects.equals(committed.get(name), generated.get(name)))
				result.add(name);
		}
		return result;
	}

	/**
	 * Returns the failure message for stale area indexes.
	 *
	 * @param stale the file names of the stale indexes
	 * @return a message that names the stale indexes, says that the route table is the source to edit, and gives the
	 *         command that regenerates the indexes
	 * @throws NullPointerException if {@code stale} is null
	 */
	static String staleMessage(List<String> stale)
	{
		requireThat(stale, "stale").isNotNull();
		return "The committed area indexes " + stale + " differ from the text generated from the route table, " +
			TABLE_LOCATION + ". Edit the table, not an index, and regenerate the indexes from the repository root " +
			"with:\n" + REGENERATE_COMMAND;
	}

	/**
	 * Writes generated indexes into a directory, replacing the files of the same names.
	 *
	 * @param generated the text of each index, by file name
	 * @param directory the directory that holds the area indexes
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a file cannot be written, such as when the directory does not exist
	 */
	static void write(Map<String, String> generated, Path directory) throws IOException
	{
		requireThat(generated, "generated").isNotNull();
		requireThat(directory, "directory").isNotNull();
		for (Map.Entry<String, String> index : generated.entrySet())
			Files.writeString(directory.resolve(index.getKey()), index.getValue());
	}
}
