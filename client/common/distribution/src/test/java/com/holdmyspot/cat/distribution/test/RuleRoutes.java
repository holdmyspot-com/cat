package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.stream.Stream;
import com.holdmyspot.cat.common.TemporaryDirectories;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * The route table: the one file that holds the title, the design goals and the routes of each area index of the rule
 * routing, from which {@link RuleRoutesGenerator} writes the area indexes.
 * <p>
 * The table is a YAML file of three fields. {@code format-version} is {@code 1}. {@code indexes} lists the area
 * indexes, each with its {@code file} name, its {@code title} and its {@code design-goals}, a list of texts that the
 * generated index writes as bullets. {@code routes} lists the routes, each with an {@code id}, the {@code indexes}
 * that carry it, and its {@code text}, which keeps its line breaks and names each rule file that it loads as the area
 * index writes it, such as {@code ../error-handling.md}. The table does not list a route's rule files: the reader
 * derives them from the text.
 *
 * @param indexes the area indexes, in table order
 * @param kinds   the kinds of next action, in table order
 * @param routes  the routes, in table order
 */
record RuleRoutes(List<Index> indexes, List<Kind> kinds, List<Route> routes)
{
	/**
	 * The reasons that admit a route to the eager index, which is delivered to every session.
	 */
	static final List<String> EAGER_REASONS = List.of("reply", "conversation-state", "literal-command",
		"backward-design");
	/**
	 * The location of the table on the test class path.
	 */
	private static final String TABLE_RESOURCE = "/routing/rule-routes.yaml";
	/**
	 * The location of the eager index's template on the test class path.
	 */
	private static final String TEMPLATE_RESOURCE = "/routing/rule-routing.template.md";
	/**
	 * The table's only supported value of {@code format-version}.
	 */
	private static final int FORMAT_VERSION = 1;
	/**
	 * The fields of the table's top level.
	 */
	private static final Set<String> TABLE_FIELDS = Set.of("format-version", "indexes", "routes");
	/**
	 * The fields of an entry of {@code indexes}.
	 */
	private static final Set<String> INDEX_FIELDS = Set.of("file", "title", "design-goals");
	/**
	 * The fields of an entry of {@code routes}.
	 */
	private static final Set<String> ROUTE_FIELDS = Set.of("id", "indexes", "text");
	/**
	 * Parses the table's YAML.
	 */
	private static final YAMLMapper MAPPER = YAMLMapper.builder().build();

	/**
	 * One area index.
	 *
	 * @param file        the index's file name in the area directory, such as {@code git.md}
	 * @param title       the index's title, without the heading marker
	 * @param designGoals the index's design goals, each written as a bullet, with the line breaks of its text
	 */
	record Index(String file, String title, List<String> designGoals)
	{
	}

	/**
	 * One kind of next action.
	 *
	 * @param name    the kind's name
	 * @param entry   the words that open the item of the eager index's class entries that names the kind
	 * @param indexes the file names of the area indexes that the item names for the kind
	 */
	record Kind(String name, String entry, List<String> indexes)
	{
	}

	/**
	 * One route.
	 *
	 * @param id      the route's identifier, unique in the table
	 * @param text    the route's text, with its line breaks and without leading or trailing whitespace
	 * @param indexes the file names of the area indexes that carry the route, in the order that the table lists them
	 * @param eager   the reason that the route is written in the eager index, or empty if the route is not eager
	 * @param targets the rule files that the route's text names, relative to the bundled {@code rules} directory
	 */
	record Route(String id, String text, List<String> indexes, Optional<String> eager, Set<String> targets)
	{
	}

	/**
	 * Reads a route table.
	 *
	 * @param yaml         the table's text
	 * @param bundledRules the rule files that the bundled rules hold, relative to the bundled {@code rules} directory
	 * @return the table
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code yaml} is not valid YAML, has a field that the format does not define,
	 *                                  lacks a required field or gives it a value of the wrong kind, has an unsupported
	 *                                  {@code format-version}, lists two indexes with one file name or two routes with
	 *                                  one identifier, has a route that no index carries or that an unlisted index
	 *                                  carries, or has a route whose text names no rule file or names one that
	 *                                  {@code bundledRules} does not hold
	 */
	static RuleRoutes read(String yaml, Set<String> bundledRules)
	{
		requireThat(yaml, "yaml").isNotNull();
		requireThat(bundledRules, "bundledRules").isNotNull();
		JsonNode root;
		try
		{
			root = MAPPER.readTree(yaml);
		}
		catch (JacksonException e)
		{
			throw new IllegalArgumentException("The route table is not valid YAML: " + e.getOriginalMessage(), e);
		}
		object(root, "the route table", TABLE_FIELDS);
		JsonNode version = field(root, "format-version", "the route table");
		if (!version.isInt() || version.intValue() != FORMAT_VERSION)
		{
			throw new IllegalArgumentException("The route table's format-version must be " + FORMAT_VERSION +
				", but was " + version);
		}
		List<Index> indexes = readIndexes(field(root, "indexes", "the route table"));
		Set<String> indexFiles = new LinkedHashSet<>();
		for (Index index : indexes)
			indexFiles.add(index.file());
		List<Route> routes = readRoutes(field(root, "routes", "the route table"), indexFiles, bundledRules);
		return new RuleRoutes(Collections.unmodifiableList(indexes), List.of(), Collections.unmodifiableList(routes));
	}

	/**
	 * Reads the {@code indexes} field.
	 *
	 * @param node the field's value
	 * @return the indexes
	 * @throws IllegalArgumentException if the value is not a non-empty list of well-formed indexes with distinct file
	 *                                  names
	 */
	private static List<Index> readIndexes(JsonNode node)
	{
		List<Index> result = new ArrayList<>();
		Set<String> files = new HashSet<>();
		for (JsonNode entry : list(node, "indexes"))
		{
			object(entry, "an index", INDEX_FIELDS);
			String file = string(field(entry, "file", "an index"), "the file of an index");
			String where = "index '" + file + "'";
			if (!files.add(file))
				throw new IllegalArgumentException("Two indexes have the file name '" + file + "'");
			String title = string(field(entry, "title", where), "the title of " + where);
			List<String> goals = new ArrayList<>();
			for (JsonNode goal : list(field(entry, "design-goals", where), "the design-goals of " + where))
				goals.add(string(goal, "a design goal of " + where));
			result.add(new Index(file, title, Collections.unmodifiableList(goals)));
		}
		return result;
	}

	/**
	 * Reads the {@code routes} field.
	 *
	 * @param node         the field's value
	 * @param indexFiles   the file names of the listed indexes
	 * @param bundledRules the rule files that the bundled rules hold, relative to the bundled {@code rules} directory
	 * @return the routes
	 * @throws IllegalArgumentException if the value is not a non-empty list of well-formed routes with distinct
	 *                                  identifiers, each carried by listed indexes and naming bundled rule files
	 */
	private static List<Route> readRoutes(JsonNode node, Set<String> indexFiles, Set<String> bundledRules)
	{
		List<Route> result = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (JsonNode entry : list(node, "routes"))
		{
			object(entry, "a route", ROUTE_FIELDS);
			String id = string(field(entry, "id", "a route"), "the id of a route");
			String where = "route '" + id + "'";
			if (!ids.add(id))
				throw new IllegalArgumentException("Two routes have the id '" + id + "'");
			String text = string(field(entry, "text", where), "the text of " + where).strip();
			List<String> indexes = new ArrayList<>();
			for (JsonNode index : list(field(entry, "indexes", where), "the indexes of " + where))
			{
				String file = string(index, "an index of " + where);
				if (!indexFiles.contains(file))
					throw new IllegalArgumentException(where + " is placed in '" + file + "', which the table does not list");
				if (indexes.contains(file))
					throw new IllegalArgumentException(where + " lists the index '" + file + "' twice");
				indexes.add(file);
			}
			result.add(new Route(id, text, Collections.unmodifiableList(indexes), Optional.empty(),
				targets(id, text, bundledRules)));
		}
		return result;
	}

	/**
	 * Derives the rule files that a route's text names.
	 *
	 * @param id           the route's identifier
	 * @param text         the route's text
	 * @param bundledRules the rule files that the bundled rules hold, relative to the bundled {@code rules} directory
	 * @return the rule files, relative to the bundled {@code rules} directory
	 * @throws IllegalArgumentException if the text names no rule file, or names one that {@code bundledRules} does not
	 *                                  hold
	 */
	private static Set<String> targets(String id, String text, Set<String> bundledRules)
	{
		Set<String> result = new LinkedHashSet<>();
		Matcher matcher = RuleRoutingText.TARGET.matcher(text);
		while (matcher.find())
		{
			String target = RuleRoutingText.resolve(RuleRoutingText.AREA_DIRECTORY, matcher.group(1));
			if (!bundledRules.contains(target))
			{
				throw new IllegalArgumentException("Route '" + id + "' names '" + matcher.group(1) + "', but no bundled " +
					"rules tree holds " + target);
			}
			result.add(target);
		}
		if (result.isEmpty())
			throw new IllegalArgumentException("Route '" + id + "' names no rule file");
		return Collections.unmodifiableSet(result);
	}

	/**
	 * Checks that a value is a mapping that has no field outside a set.
	 *
	 * @param node   the value
	 * @param where  what the value is, for the message
	 * @param fields the fields that the mapping may have
	 * @throws IllegalArgumentException if the value is not a mapping, or has a field that is not in {@code fields}
	 */
	private static void object(JsonNode node, String where, Set<String> fields)
	{
		if (!node.isObject())
			throw new IllegalArgumentException("Expected " + where + " to be a mapping, but was " + node);
		for (String name : node.propertyNames())
		{
			if (!fields.contains(name))
				throw new IllegalArgumentException("Unknown field '" + name + "' in " + where);
		}
	}

	/**
	 * Returns a required field of a mapping.
	 *
	 * @param object the mapping
	 * @param name   the field's name
	 * @param where  what the mapping is, for the message
	 * @return the field's value
	 * @throws IllegalArgumentException if the mapping has no such field
	 */
	private static JsonNode field(JsonNode object, String name, String where)
	{
		JsonNode result = object.get(name);
		if (result == null)
			throw new IllegalArgumentException("Missing field '" + name + "' in " + where);
		return result;
	}

	/**
	 * Checks that a value is a non-empty list.
	 *
	 * @param node  the value
	 * @param where what the value is, for the message
	 * @return the value
	 * @throws IllegalArgumentException if the value is not a list, or is an empty list
	 */
	private static JsonNode list(JsonNode node, String where)
	{
		if (!node.isArray())
			throw new IllegalArgumentException("Expected " + where + " to be a list, but was " + node);
		if (node.isEmpty())
			throw new IllegalArgumentException("Expected " + where + " to hold at least one entry, but it is empty");
		return node;
	}

	/**
	 * Returns the text of a non-blank string value.
	 *
	 * @param node  the value
	 * @param where what the value is, for the message
	 * @return the text
	 * @throws IllegalArgumentException if the value is not a string, or is blank
	 */
	private static String string(JsonNode node, String where)
	{
		if (!node.isString() || node.stringValue().isBlank())
			throw new IllegalArgumentException("Expected " + where + " to be a non-blank string, but was " + node);
		return node.stringValue();
	}

	/**
	 * Loads the route table from the test class path and checks its references against the bundled rules.
	 *
	 * @return the table
	 * @throws IOException              if the table or the bundled rules cannot be read
	 * @throws URISyntaxException       if the class path returns a malformed resource location
	 * @throws IllegalArgumentException if the table is malformed, as {@link #read(String, Set)} defines
	 */
	static RuleRoutes load() throws IOException, URISyntaxException
	{
		return read(tableText(), bundledRules());
	}

	/**
	 * Reads the text of the route table on the test class path.
	 *
	 * @return the table's text
	 * @throws IOException if the table is missing or cannot be read
	 */
	static String tableText() throws IOException
	{
		try (InputStream stream = RuleRoutes.class.getResourceAsStream(TABLE_RESOURCE))
		{
			if (stream == null)
				throw new IOException("The test class path holds no " + TABLE_RESOURCE);
			return new String(stream.readAllBytes(), UTF_8);
		}
	}

	/**
	 * Reads the text of the eager index's template on the test class path.
	 *
	 * @return the template's text
	 * @throws IOException if the template is missing or cannot be read
	 */
	static String templateText() throws IOException
	{
		try (InputStream stream = RuleRoutes.class.getResourceAsStream(TEMPLATE_RESOURCE))
		{
			if (stream == null)
				throw new IOException("The test class path holds no " + TEMPLATE_RESOURCE);
			return new String(stream.readAllBytes(), UTF_8);
		}
	}

	/**
	 * Lists the rule files that the bundled rules hold.
	 *
	 * @return the rule files, relative to the bundled {@code rules} directory
	 * @throws IOException        if the bundled rules cannot be copied or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	static Set<String> bundledRules() throws IOException, URISyntaxException
	{
		Set<String> result = new LinkedHashSet<>();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path rules = cleanup.add(Files.createTempDirectory("cat-route-table-")).resolve("rules");
			BundledRules.copy(rules);
			try (Stream<Path> files = Files.walk(rules))
			{
				for (Path file : files.filter(Files::isRegularFile).toList())
				{
					String relative = rules.relativize(file).toString().replace('\\', '/');
					if (relative.endsWith(".md"))
						result.add(relative);
				}
			}
		}
		return result;
	}

	/**
	 * Returns the rule files that the routes of the table name.
	 *
	 * @return the rule files, relative to the bundled {@code rules} directory
	 */
	Set<String> targets()
	{
		Set<String> result = new LinkedHashSet<>();
		for (Route route : routes)
			result.addAll(route.targets());
		return result;
	}
}
