package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import com.holdmyspot.cat.common.TemporaryDirectories;

/**
 * The bundled eager rule-routing index and the area indexes behind it, split into class entries and routes.
 * <p>
 * A route is a paragraph of the Guidance section that names a rule file in backticks. A class entry is a bullet at
 * the start of a line of the eager index. Every other paragraph of the eager index that names a rule file is a direct
 * route.
 */
final class RuleRoutingText
{
	/**
	 * The directory of the area indexes, relative to the bundled {@code rules} directory.
	 */
	static final String AREA_DIRECTORY = "include/common/rule-routing";
	/**
	 * The eager index, relative to the bundled {@code rules} directory.
	 */
	static final String EAGER_INDEX = "common/rule-routing.md";
	/**
	 * Matches a rule file that a route names, relative to the file that holds the route.
	 */
	static final Pattern TARGET = Pattern.compile("`(\\.\\./[^`\\s]+\\.md)`");
	/**
	 * Matches an HTML comment.
	 */
	private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
	/**
	 * The number of consecutive words that two routes share when one repeats a trigger of the other.
	 */
	private static final int SHINGLE_WORDS = 12;

	/**
	 * The eager index's class entries, with their whitespace collapsed.
	 */
	final List<String> entries = new ArrayList<>();
	/**
	 * The eager index's direct routes.
	 */
	final List<Route> eagerRoutes = new ArrayList<>();
	/**
	 * The raw text of the eager index.
	 */
	final String eagerText;
	/**
	 * The raw text of each area index, by file name without the directory.
	 */
	final Map<String, String> areaText = new LinkedHashMap<>();
	/**
	 * The routes of each area index, by file name without the directory.
	 */
	final Map<String, List<Route>> areaRoutes = new LinkedHashMap<>();
	/**
	 * Every bundled Markdown file that a route can name, relative to the bundled {@code rules} directory.
	 */
	final Set<String> ruleFiles;

	/**
	 * One route.
	 *
	 * @param file    the route's file, relative to the bundled {@code rules} directory
	 * @param text    the route's text with its whitespace collapsed
	 * @param targets the rule files that the route names, relative to the bundled {@code rules} directory
	 */
	record Route(String file, String text, Set<String> targets)
	{
	}

	/**
	 * Parses the routing text.
	 *
	 * @param eagerText  the raw text of the eager index
	 * @param indexTexts the raw text of each area index, by file name without the directory
	 * @param ruleFiles  every bundled Markdown file, relative to the bundled {@code rules} directory
	 * @throws NullPointerException if any argument is null
	 */
	RuleRoutingText(String eagerText, Map<String, String> indexTexts, Set<String> ruleFiles)
	{
		requireThat(eagerText, "eagerText").isNotNull();
		requireThat(indexTexts, "indexTexts").isNotNull();
		requireThat(ruleFiles, "ruleFiles").isNotNull();
		this.eagerText = eagerText;
		this.ruleFiles = Set.copyOf(ruleFiles);
		for (String paragraph : paragraphs(eagerText))
		{
			if (paragraph.startsWith("- "))
			{
				entries.addAll(bullets(paragraph));
				continue;
			}
			Route route = route(EAGER_INDEX, "common", paragraph);
			if (route != null)
				eagerRoutes.add(route);
		}
		for (Map.Entry<String, String> index : indexTexts.entrySet())
		{
			String name = index.getKey();
			areaText.put(name, index.getValue());
			List<Route> routes = new ArrayList<>();
			for (String paragraph : paragraphs(index.getValue()))
			{
				Route route = route(AREA_DIRECTORY + "/" + name, AREA_DIRECTORY, paragraph);
				if (route != null)
					routes.add(route);
			}
			areaRoutes.put(name, routes);
		}
	}

	/**
	 * Loads the bundled routing text.
	 *
	 * @return the routing text
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	static RuleRoutingText load() throws IOException, URISyntaxException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path rules = cleanup.add(Files.createTempDirectory("cat-routing-text-")).resolve("rules");
			BundledRules.copy(rules);
			return read(rules);
		}
	}

	/**
	 * Reads the eager index, every area index and the names of the bundled Markdown files.
	 *
	 * @param rules the bundled {@code rules} directory
	 * @return the routing text
	 * @throws IOException if a file cannot be read
	 */
	private static RuleRoutingText read(Path rules) throws IOException
	{
		String eagerText = Files.readString(rules.resolve(EAGER_INDEX));
		List<Path> indexes;
		try (Stream<Path> stream = Files.list(rules.resolve(AREA_DIRECTORY)))
		{
			indexes = stream.filter(p -> p.getFileName().toString().endsWith(".md")).sorted().toList();
		}
		Map<String, String> areaText = new LinkedHashMap<>();
		for (Path index : indexes)
			areaText.put(index.getFileName().toString(), Files.readString(index));
		Set<String> ruleFiles = new LinkedHashSet<>();
		try (Stream<Path> stream = Files.walk(rules))
		{
			for (Path file : stream.filter(p -> p.getFileName().toString().endsWith(".md")).toList())
				ruleFiles.add(rules.relativize(file).toString().replace('\\', '/'));
		}
		return new RuleRoutingText(eagerText, areaText, ruleFiles);
	}

	/**
	 * Splits the Guidance section of an index into paragraphs, without comments.
	 *
	 * @param text the index's text
	 * @return the paragraphs, each with its line breaks kept
	 */
	private static List<String> paragraphs(String text)
	{
		String withoutComments = COMMENT.matcher(text).replaceAll("");
		int guidance = withoutComments.indexOf("## Guidance");
		String section = withoutComments;
		if (guidance >= 0)
			section = withoutComments.substring(guidance + "## Guidance".length());
		List<String> result = new ArrayList<>();
		for (String paragraph : section.split("\\n\\s*\\n"))
		{
			String trimmed = paragraph.strip();
			if (!trimmed.isEmpty() && !trimmed.startsWith("#"))
				result.add(trimmed);
		}
		return result;
	}

	/**
	 * Splits a paragraph that starts with a bullet into its top-level bullets.
	 *
	 * @param paragraph the paragraph
	 * @return the bullets, each with its whitespace collapsed
	 */
	private static List<String> bullets(String paragraph)
	{
		List<String> result = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		for (String line : paragraph.split("\\n"))
		{
			if (line.startsWith("- ") && !current.isEmpty())
			{
				result.add(collapse(current.toString()));
				current.setLength(0);
			}
			current.append(line).append('\n');
		}
		if (!current.isEmpty())
			result.add(collapse(current.toString()));
		return result;
	}

	/**
	 * Parses a paragraph as a route.
	 *
	 * @param file      the paragraph's file, relative to the bundled {@code rules} directory
	 * @param directory the directory that the file's relative references start from
	 * @param paragraph the paragraph
	 * @return {@code null} if the paragraph names no rule file
	 */
	private static Route route(String file, String directory, String paragraph)
	{
		Set<String> targets = new LinkedHashSet<>();
		Matcher matcher = TARGET.matcher(paragraph);
		while (matcher.find())
			targets.add(resolve(directory, matcher.group(1)));
		if (targets.isEmpty())
			return null;
		return new Route(file, collapse(paragraph), Collections.unmodifiableSet(targets));
	}

	/**
	 * Resolves a relative reference.
	 *
	 * @param directory the directory that the reference starts from, relative to the bundled {@code rules} directory
	 * @param reference the reference
	 * @return the referenced file, relative to the bundled {@code rules} directory
	 */
	static String resolve(String directory, String reference)
	{
		return Path.of(directory).resolve(reference).normalize().toString().replace('\\', '/');
	}

	/**
	 * Collapses the whitespace of a text.
	 *
	 * @param text the text
	 * @return the text on one line
	 */
	static String collapse(String text)
	{
		return text.replaceAll("\\s+", " ").strip();
	}

	/**
	 * Returns the path of an area index.
	 *
	 * @param name the index's file name
	 * @return the index's path, relative to the bundled {@code rules} directory
	 */
	static String area(String name)
	{
		return AREA_DIRECTORY + "/" + name;
	}

	/**
	 * Returns the rule files that the direct routes of the eager index name.
	 *
	 * @return the rule files, relative to the bundled {@code rules} directory
	 */
	Set<String> directTargets()
	{
		Set<String> result = new LinkedHashSet<>();
		for (Route route : eagerRoutes)
			result.addAll(route.targets());
		return result;
	}

	/**
	 * Returns the area indexes that the class entries name.
	 *
	 * @return the indexes' file names
	 */
	Set<String> entryIndexes()
	{
		Set<String> result = new LinkedHashSet<>();
		for (String entry : entries)
			result.addAll(areaIndexesNamedBy(entry));
		return result;
	}

	/**
	 * Returns the kinds of next action that the class entries of the eager index declare, with the area indexes of
	 * each. A list item at any depth that names an area index declares a kind, which is named after the first index
	 * that the item names, such as {@code cat_procedures} for {@code cat-procedures.md}. Items that name the same first
	 * index declare one kind, whose indexes are all those that these items name. The indexes of a nested item are its
	 * own, not its parent's.
	 *
	 * @return the indexes' file names, by kind
	 */
	Map<String, Set<String>> kinds()
	{
		Map<String, Set<String>> result = new LinkedHashMap<>();
		for (String paragraph : paragraphs(eagerText))
		{
			if (!paragraph.startsWith("- "))
				continue;
			for (String item : paragraph.split("\\n(?=\\t*- )"))
			{
				Set<String> indexes = areaIndexesNamedBy(item);
				if (indexes.isEmpty())
					continue;
				String first = indexes.iterator().next();
				String kind = first.substring(0, first.length() - ".md".length()).replace('-', '_');
				result.computeIfAbsent(kind, _ -> new LinkedHashSet<>()).addAll(indexes);
			}
		}
		return result;
	}

	/**
	 * Returns the area indexes that a text of the eager index names.
	 *
	 * @param text the text
	 * @return the indexes' file names, in the order that the text first names them
	 */
	private static Set<String> areaIndexesNamedBy(String text)
	{
		Set<String> result = new LinkedHashSet<>();
		Matcher matcher = TARGET.matcher(text);
		while (matcher.find())
		{
			String target = resolve("common", matcher.group(1));
			if (target.startsWith(AREA_DIRECTORY + "/"))
				result.add(target.substring(AREA_DIRECTORY.length() + 1));
		}
		return result;
	}

	/**
	 * Returns every route of the eager index and the area indexes.
	 *
	 * @return the routes
	 */
	List<Route> allRoutes()
	{
		List<Route> result = new ArrayList<>(eagerRoutes);
		for (List<Route> routes : areaRoutes.values())
			result.addAll(routes);
		return result;
	}

	/**
	 * Returns the rule files that the area indexes name.
	 *
	 * @return the rule files, relative to the bundled {@code rules} directory
	 */
	Set<String> areaTargets()
	{
		Set<String> result = new LinkedHashSet<>();
		for (List<Route> routes : areaRoutes.values())
			for (Route route : routes)
				result.addAll(route.targets());
		return result;
	}

	/**
	 * Returns the words of a route with each backticked reference replaced by one placeholder, so that two routes that
	 * name different files can still be compared by the prose around them.
	 *
	 * @param route the route
	 * @return the words
	 */
	private static List<String> words(Route route)
	{
		return List.of(route.text().replaceAll("`[^`]*`", "X").split(" "));
	}

	/**
	 * Checks whether two routes share a run of consecutive words.
	 *
	 * @param first  the first route
	 * @param second the second route
	 * @return {@code true} if the routes share a run of {@value #SHINGLE_WORDS} words
	 */
	static boolean shareProse(Route first, Route second)
	{
		List<String> firstWords = words(first);
		List<String> secondWords = words(second);
		Set<String> shingles = new LinkedHashSet<>();
		for (int i = 0; i + SHINGLE_WORDS <= firstWords.size(); ++i)
			shingles.add(String.join(" ", firstWords.subList(i, i + SHINGLE_WORDS)));
		for (int i = 0; i + SHINGLE_WORDS <= secondWords.size(); ++i)
		{
			if (shingles.contains(String.join(" ", secondWords.subList(i, i + SHINGLE_WORDS))))
				return true;
		}
		return false;
	}

	/**
	 * Finds the direct routes of the eager index that name a rule file.
	 *
	 * @param target the rule file, relative to the bundled {@code rules} directory
	 * @return the routes
	 */
	List<Route> directRoutesTo(String target)
	{
		List<Route> result = new ArrayList<>();
		for (Route route : eagerRoutes)
		{
			if (route.targets().contains(target))
				result.add(route);
		}
		return result;
	}

	/**
	 * Finds the routes of an area index that name a rule file.
	 *
	 * @param index  the index's file name
	 * @param target the rule file, relative to the bundled {@code rules} directory
	 * @return the routes
	 */
	List<Route> areaRoutesTo(String index, String target)
	{
		requireThat(areaRoutes.containsKey(index), "areaRoutes.containsKey(" + index + ")").isTrue();
		List<Route> result = new ArrayList<>();
		for (Route route : areaRoutes.get(index))
		{
			if (route.targets().contains(target))
				result.add(route);
		}
		return result;
	}
}
