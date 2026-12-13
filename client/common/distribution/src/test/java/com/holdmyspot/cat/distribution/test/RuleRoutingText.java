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
	private static final Pattern TARGET = Pattern.compile("`(\\.\\./[^`\\s]+\\.md)`");
	/**
	 * Matches an HTML comment.
	 */
	private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
	/**
	 * The number of consecutive words that two routes share when one repeats a trigger of the other.
	 */
	private static final int SHINGLE_WORDS = 12;
	/**
	 * Guards {@link #loaded}.
	 */
	private static final Object LOCK = new Object();
	/**
	 * The loaded text.
	 */
	private static RuleRoutingText loaded;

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
	String eagerText;
	/**
	 * The raw text of each area index, by file name without the directory.
	 */
	final Map<String, String> areaText = new LinkedHashMap<>();
	/**
	 * The routes of each area index, by file name without the directory.
	 */
	final Map<String, List<Route>> areaRoutes = new LinkedHashMap<>();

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
	 * Loads the bundled routing text once.
	 *
	 * @return the routing text
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	static RuleRoutingText load() throws IOException, URISyntaxException
	{
		synchronized (LOCK)
		{
			if (loaded == null)
			{
				RuleRoutingText result = new RuleRoutingText();
				try (TemporaryDirectories cleanup = new TemporaryDirectories())
				{
					Path rules = cleanup.add(Files.createTempDirectory("cat-routing-text-")).resolve("rules");
					BundledRules.copy(rules);
					result.read(rules);
				}
				loaded = result;
			}
			return loaded;
		}
	}

	/**
	 * Reads the eager index and every area index.
	 *
	 * @param rules the bundled {@code rules} directory
	 * @throws IOException if a file cannot be read
	 */
	private void read(Path rules) throws IOException
	{
		eagerText = Files.readString(rules.resolve(EAGER_INDEX));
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
		Path areas = rules.resolve(AREA_DIRECTORY);
		List<Path> files;
		try (Stream<Path> stream = Files.list(areas))
		{
			files = stream.filter(p -> p.getFileName().toString().endsWith(".md")).sorted().toList();
		}
		for (Path file : files)
		{
			String name = file.getFileName().toString();
			String text = Files.readString(file);
			areaText.put(name, text);
			List<Route> routes = new ArrayList<>();
			for (String paragraph : paragraphs(text))
			{
				Route route = route(AREA_DIRECTORY + "/" + name, AREA_DIRECTORY, paragraph);
				if (route != null)
					routes.add(route);
			}
			areaRoutes.put(name, routes);
		}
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
		{
			Matcher matcher = TARGET.matcher(entry);
			while (matcher.find())
			{
				String target = resolve("common", matcher.group(1));
				if (target.startsWith(AREA_DIRECTORY + "/"))
					result.add(target.substring(AREA_DIRECTORY.length() + 1));
			}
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
