package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import com.holdmyspot.cat.common.SourceOnlyContent;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.distribution.test.RuleRoutes.Kind;
import com.holdmyspot.cat.distribution.test.RuleRoutes.Route;
import org.testng.annotations.Test;

/**
 * Tests the reader of the route table: the shape that it accepts, what it rejects, and the rule files that the table
 * routes to.
 */
public final class RuleRoutesTest
{
	/**
	 * The rule files, relative to the bundled {@code rules} directory, that the in-memory tables of these tests may
	 * name. The area indexes' references start from {@code include/common/rule-routing}, so {@code ../tdd.md} is
	 * {@code include/common/tdd.md}.
	 */
	private static final Set<String> RULES = Set.of("include/common/error-handling.md", "include/common/tdd.md");
	/**
	 * The kinds of next action of the in-memory tables, which name the two indexes of {@link #HEAD}. The entry for source
	 * code may also name the test index. A table lists the kinds between its indexes and its routes.
	 */
	private static final String KINDS = """
		kinds:
		  - name: source code
		    entry: source code
		    indexes:
		      - code.md
		    also:
		      - tests.md
		  - name: test
		    entry: a test
		    indexes:
		      - tests.md
		""";
	/**
	 * The head of an in-memory table that lists two area indexes, {@code code.md} and {@code tests.md}, and the kinds of
	 * {@link #KINDS}.
	 */
	private static final String HEAD = """
		format-version: 1
		indexes:
		  - file: code.md
		    title: Code Rule Routing
		    design-goals:
		      - Route each decision about code to its focused rule.
		  - file: tests.md
		    title: Test Rule Routing
		    design-goals:
		      - Route each decision about a test to its focused rule.
		""" + KINDS + "routes:\n";
	/**
	 * Matches the line of a route in the committed table text that gives its eager reason, and captures the reason.
	 */
	private static final Pattern EAGER_LINE = Pattern.compile("^    eager: (\\S+)$", Pattern.MULTILINE);
	/**
	 * A route of the in-memory tables that is placed in the {@code code.md} index and names {@code error-handling.md}.
	 */
	private static final String ERROR_HANDLING_ROUTE = """
		  - id: error-handling
		    indexes:
		      - code.md
		    text: |-
		      When catching a failure, lazy load `../error-handling.md`.
		""";

	/**
	 * A route of the in-memory tables that no index carries, so that the eager index writes it, and names
	 * {@code tdd.md}.
	 */
	private static final String EAGER_ROUTE = """
		  - id: eager-tdd
		    eager: reply
		    text: |-
		      When writing a reply, lazy load `../include/common/tdd.md`.
		""";

	/** Creates a test instance. */
	public RuleRoutesTest()
	{
	}

	/**
	 * Verifies that the reader accepts the in-memory table, so that the rejections below are caused by the one defect
	 * that each adds.
	 */
	@Test
	public void readerAcceptsAWellFormedTable()
	{
		// Requirement: R-I151
		RuleRoutes routes = RuleRoutes.read(HEAD + ERROR_HANDLING_ROUTE, RULES);
		requireThat(routes.indexes().size(), "indexes.size()").isEqualTo(2);
		requireThat(routes.routes().size(), "routes.size()").isEqualTo(1);
		Route route = routes.routes().getFirst();
		requireThat(route.text(), "text").isEqualTo("When catching a failure, lazy load `../error-handling.md`.");
		requireThat(route.indexes(), "indexes").isEqualTo(List.of("code.md"));
		requireThat(route.targets(), "targets").isEqualTo(Set.of("include/common/error-handling.md"));
	}

	/**
	 * Verifies that the reader rejects a field that the format does not define, at the top of the table, in an index
	 * and in a route, and names the field.
	 */
	@Test
	public void readerRejectsAnUnknownField()
	{
		// Requirement: R-I151
		List<String> tables = List.of(
			"rank: 1\n" + HEAD + ERROR_HANDLING_ROUTE,
			HEAD.replace("    title: Code Rule Routing\n", "    title: Code Rule Routing\n    rank: 1\n") +
				ERROR_HANDLING_ROUTE,
			HEAD + ERROR_HANDLING_ROUTE + "    rank: 1\n");
		for (String table : tables)
		{
			IllegalArgumentException e = expectThrows(IllegalArgumentException.class,
				() -> RuleRoutes.read(table, RULES));
			requireThat(e.getMessage(), "message").contains("rank");
		}
	}

	/**
	 * Verifies that the reader rejects two routes with one identifier and names the identifier.
	 */
	@Test
	public void readerRejectsADuplicateRouteIdentifier()
	{
		// Requirement: R-I151
		String table = HEAD + ERROR_HANDLING_ROUTE + ERROR_HANDLING_ROUTE.replace("code.md", "tests.md");
		IllegalArgumentException e = expectThrows(IllegalArgumentException.class, () -> RuleRoutes.read(table, RULES));
		requireThat(e.getMessage(), "message").contains("error-handling");
	}

	/**
	 * Verifies that the reader rejects a route that no index carries, whether its list of indexes is empty or absent,
	 * and names the route.
	 */
	@Test
	public void readerRejectsARouteWithNoPlacement()
	{
		// Requirement: R-I151
		List<String> tables = List.of(
			HEAD + ERROR_HANDLING_ROUTE.replace("    indexes:\n      - code.md\n", "    indexes: []\n"),
			HEAD + ERROR_HANDLING_ROUTE.replace("    indexes:\n      - code.md\n", ""));
		for (String table : tables)
		{
			IllegalArgumentException e = expectThrows(IllegalArgumentException.class,
				() -> RuleRoutes.read(table, RULES));
			requireThat(e.getMessage(), "message").contains("error-handling").contains("indexes");
		}
	}

	/**
	 * Verifies that the reader rejects a route that is placed in an index that the table does not list, and names the
	 * index.
	 */
	@Test
	public void readerRejectsARouteInAnUnlistedIndex()
	{
		// Requirement: R-I151
		String table = HEAD + ERROR_HANDLING_ROUTE.replace("code.md", "workflows.md");
		IllegalArgumentException e = expectThrows(IllegalArgumentException.class, () -> RuleRoutes.read(table, RULES));
		requireThat(e.getMessage(), "message").contains("workflows.md");
	}

	/**
	 * Verifies that the reader rejects a route whose text names a rule file that no bundled rules tree holds, and names
	 * the file.
	 */
	@Test
	public void readerRejectsAReferenceToAMissingRule()
	{
		// Requirement: R-I151
		String table = HEAD + ERROR_HANDLING_ROUTE.replace("error-handling.md", "error-handlng.md");
		IllegalArgumentException e = expectThrows(IllegalArgumentException.class, () -> RuleRoutes.read(table, RULES));
		requireThat(e.getMessage(), "message").contains("include/common/error-handlng.md");
	}

	/**
	 * Verifies that the reader rejects a route whose text names no rule file, because the route would load nothing, and
	 * names the route.
	 */
	@Test
	public void readerRejectsARouteThatNamesNoRule()
	{
		// Requirement: R-I151
		String table = HEAD + ERROR_HANDLING_ROUTE.replace("lazy load `../error-handling.md`", "lazy load nothing");
		IllegalArgumentException e = expectThrows(IllegalArgumentException.class, () -> RuleRoutes.read(table, RULES));
		requireThat(e.getMessage(), "message").contains("error-handling").contains("no rule file");
	}

	/**
	 * Verifies that the reader accepts a route that carries an eager reason instead of indexes, derives its rule files
	 * from the eager index's directory, and reads the kinds that the table lists.
	 */
	@Test
	public void readerAcceptsAnEagerRouteAndKinds()
	{
		// Requirement: R-I152
		RuleRoutes routes = RuleRoutes.read(HEAD + ERROR_HANDLING_ROUTE + EAGER_ROUTE, RULES);
		requireThat(routes.kinds(), "kinds").isEqualTo(List.of(
			new Kind("source code", "source code", List.of("code.md"), List.of("tests.md")),
			new Kind("test", "a test", List.of("tests.md"), List.of())));
		Route eager = routes.routes().get(1);
		requireThat(eager.eager(), "eager").isEqualTo(Optional.of("reply"));
		requireThat(eager.indexes(), "indexes").isEmpty();
		requireThat(eager.targets(), "targets").isEqualTo(Set.of("include/common/tdd.md"));
		requireThat(routes.routes().getFirst().eager(), "areaRouteEager").isEqualTo(Optional.empty());
	}

	/**
	 * Verifies that the reader rejects an eager route whose reason is not one of the listed reasons, and a route that has
	 * both an eager reason and indexes, and names the route and the reason.
	 */
	@Test
	public void readerRejectsABadEagerReason()
	{
		// Requirement: R-I152
		String unlisted = HEAD + EAGER_ROUTE.replace("reply", "convenience");
		IllegalArgumentException e = expectThrows(IllegalArgumentException.class, () -> RuleRoutes.read(unlisted, RULES));
		requireThat(e.getMessage(), "message").contains("eager-tdd").contains("convenience");
		String both = HEAD +
			EAGER_ROUTE.replace("    eager: reply\n", "    eager: reply\n    indexes:\n      - code.md\n");
		e = expectThrows(IllegalArgumentException.class, () -> RuleRoutes.read(both, RULES));
		requireThat(e.getMessage(), "message").contains("eager-tdd").contains("eager");
	}

	/**
	 * Verifies that the reader rejects a table with no kinds, a kind that names an index that the table does not list,
	 * a kind whose {@code also} list names such an index, and two kinds with one name, and names the problem.
	 */
	@Test
	public void readerRejectsABadKind()
	{
		// Requirement: R-I153
		IllegalArgumentException e = expectThrows(IllegalArgumentException.class,
			() -> RuleRoutes.read(HEAD.replace(KINDS, "") + ERROR_HANDLING_ROUTE, RULES));
		requireThat(e.getMessage(), "message").contains("kinds");
		String unlisted = HEAD.replace("    indexes:\n      - tests.md\n", "    indexes:\n      - workflows.md\n") +
			ERROR_HANDLING_ROUTE;
		e = expectThrows(IllegalArgumentException.class, () -> RuleRoutes.read(unlisted, RULES));
		requireThat(e.getMessage(), "message").contains("test").contains("workflows.md");
		String duplicate = HEAD.replace("name: test", "name: source code") + ERROR_HANDLING_ROUTE;
		e = expectThrows(IllegalArgumentException.class, () -> RuleRoutes.read(duplicate, RULES));
		requireThat(e.getMessage(), "message").contains("source code");
		String strayAlso = HEAD.replace("    also:\n      - tests.md\n", "    also:\n      - workflows.md\n") +
			ERROR_HANDLING_ROUTE;
		e = expectThrows(IllegalArgumentException.class, () -> RuleRoutes.read(strayAlso, RULES));
		requireThat(e.getMessage(), "message").contains("source code").contains("workflows.md");
	}

	/**
	 * Verifies that the eager routes of the table are exactly the routes that the template marks, in the template's
	 * order, that each has one of the listed reasons, and that the number of routes of each reason equals the number that
	 * the committed table text gives. The expected identifiers and counts come from a line-by-line reading of the table
	 * text, not from the reader.
	 *
	 * @throws IOException        if the table or the template cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void everyEagerRouteHasAReason() throws IOException, URISyntaxException
	{
		// Requirement: R-I152
		List<String> expectedIds = new ArrayList<>();
		Map<String, Integer> expectedCounts = new TreeMap<>();
		for (String segment : RuleRoutes.tableText().split("\n  - id: "))
		{
			Matcher reason = EAGER_LINE.matcher(segment);
			if (reason.find())
			{
				expectedIds.add(segment.substring(0, segment.indexOf('\n')));
				expectedCounts.merge(reason.group(1), 1, Integer::sum);
			}
		}
		List<String> ids = new ArrayList<>();
		Map<String, Integer> counts = new TreeMap<>();
		for (Route route : RuleRoutes.load().routes())
		{
			if (route.eager().isPresent())
			{
				ids.add(route.id());
				counts.merge(route.eager().get(), 1, Integer::sum);
			}
		}
		requireThat(ids, "eagerIds").isEqualTo(expectedIds);
		requireThat(ids, "eagerIds").isEqualTo(RuleRoutesGenerator.markers(RuleRoutes.templateText()));
		requireThat(ids.size(), "eagerIds.size()").isEqualTo(RuleRoutingText.load().eagerRoutes.size());
		requireThat(RuleRoutes.EAGER_REASONS.containsAll(counts.keySet()), "reasonsAreListed").isTrue();
		requireThat(counts, "countOfEachReason").isEqualTo(expectedCounts);
	}

	/**
	 * Verifies that the performance, constructor parameter and diagnostic suppression rules are loaded by area routes of
	 * the indexes where an edit that the rule governs starts, and by no eager route.
	 *
	 * @throws IOException        if the table or the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void ruledRulesAreRoutedByAreaIndexes() throws IOException, URISyntaxException
	{
		// Requirement: R-I152
		Map<String, Set<String>> expected = Map.of(
			"include/common/performance-changes.md", Set.of("code.md", "builds.md", "tests.md"),
			"include/class-design/constructor-parameters.md", Set.of("interfaces.md"),
			"include/common/diagnostic-suppression.md", Set.of("code.md", "builds.md", "tests.md", "failures.md"));
		RuleRoutes table = RuleRoutes.load();
		for (Map.Entry<String, Set<String>> rule : expected.entrySet())
		{
			Set<String> indexes = new LinkedHashSet<>();
			List<String> eager = new ArrayList<>();
			for (Route route : table.routes())
			{
				if (!route.targets().contains(rule.getKey()))
					continue;
				indexes.addAll(route.indexes());
				if (route.eager().isPresent())
					eager.add(route.id());
			}
			requireThat(eager, "eagerRoutesNamingTheRule").isEmpty();
			requireThat(indexes, "indexesRoutingTheRule").isEqualTo(rule.getValue());
		}
	}

	/**
	 * Verifies that the eager index's template marks each eager route of the table once, and marks no route that is not
	 * eager.
	 *
	 * @throws IOException        if the table, the template or the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void templateMarksEveryEagerRouteOnce() throws IOException, URISyntaxException
	{
		// Requirement: R-I152
		List<String> marked = RuleRoutesGenerator.markers(RuleRoutes.templateText());
		List<String> eagerRoutes = new ArrayList<>();
		for (Route route : RuleRoutes.load().routes())
		{
			if (route.indexes().isEmpty())
				eagerRoutes.add(route.id());
		}
		List<String> problems = new ArrayList<>();
		for (String id : eagerRoutes)
		{
			int markers = marked.stream().filter(id::equals).toList().size();
			if (markers != 1)
				problems.add("eager route '" + id + "' is marked " + markers + " times");
		}
		for (String id : marked)
		{
			if (!eagerRoutes.contains(id))
				problems.add("the template marks '" + id + "', which is not an eager route of the table");
		}
		requireThat(eagerRoutes, "eagerRoutes").isNotEmpty();
		requireThat(problems, "markerProblems").isEmpty();
	}

	/**
	 * Verifies that the table lists each kind of next action with the area indexes that its class entry names, that
	 * every area index belongs to a kind, and that each class entry of the eager index names exactly the indexes of its
	 * kind and the indexes that the kind lists as also allowed, such as the build index in the failure entry.
	 *
	 * @throws IOException        if the table or the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void classEntriesNameTheIndexesOfTheirKinds() throws IOException, URISyntaxException
	{
		// Requirement: R-I153
		RuleRoutes table = RuleRoutes.load();
		RuleRoutingText text = RuleRoutingText.load();
		requireThat(table.kinds(), "kinds").isNotEmpty();
		Set<String> kindIndexes = new LinkedHashSet<>();
		for (Kind kind : table.kinds())
			kindIndexes.addAll(kind.indexes());
		Set<String> tableIndexes = new LinkedHashSet<>();
		for (RuleRoutes.Index index : table.indexes())
			tableIndexes.add(index.file());
		requireThat(classEntryProblems(table, text.eagerText), "kindProblems").isEmpty();
		requireThat(kindIndexes, "indexesOfTheKinds").isEqualTo(tableIndexes);
		requireThat(text.entryIndexes(), "indexesNamedByTheClassEntries").isEqualTo(kindIndexes);
	}

	/**
	 * Verifies that a class entry that names an index beyond those of its kind and its also-allowed list is reported,
	 * and that the report names the kind and the index.
	 *
	 * @throws IOException        if the table or the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void strayClassEntryIndexIsReported() throws IOException, URISyntaxException
	{
		// Requirement: R-I153
		RuleRoutes table = RuleRoutes.load();
		String test = "`../include/common/rule-routing/tests.md`";
		String eagerText = RuleRoutingText.load().eagerText;
		requireThat(eagerText, "eagerText").contains(test);
		String stray = eagerText.replace(test, test + " and `../include/common/rule-routing/git.md`");
		List<String> problems = classEntryProblems(table, stray);
		requireThat(problems.size(), "problems.size()").isEqualTo(1);
		requireThat(problems.getFirst(), "problem").contains("'test'").contains("git.md");
	}

	/**
	 * Lists the class entries of the eager index that do not name exactly the indexes of their kind and the indexes that
	 * the kind lists as also allowed.
	 *
	 * @param table     the route table
	 * @param eagerText the eager index's text
	 * @return a message for each kind whose entry is missing, repeated, or names other indexes
	 */
	private static List<String> classEntryProblems(RuleRoutes table, String eagerText)
	{
		List<String> items = classEntryItems(eagerText);
		List<String> problems = new ArrayList<>();
		for (Kind kind : table.kinds())
		{
			List<String> opened = items.stream().filter(item -> item.startsWith(kind.entry())).toList();
			if (opened.size() != 1)
			{
				problems.add("kind '" + kind.name() + "' is opened by " + opened.size() + " class entry items, not one");
				continue;
			}
			Set<String> expected = new LinkedHashSet<>(kind.indexes());
			expected.addAll(kind.also());
			Set<String> named = indexesNamedBy(opened.getFirst());
			if (!named.equals(expected))
				problems.add("the class entry of kind '" + kind.name() + "' names " + named + ", but must name " + expected);
		}
		return problems;
	}

	/**
	 * Splits the class entries of the eager index into items, each a bullet with its continuation lines and without its
	 * bullet marker, whitespace collapsed.
	 *
	 * @param eagerText the eager index's text
	 * @return the items, in the order of the index
	 */
	private static List<String> classEntryItems(String eagerText)
	{
		List<String> result = new ArrayList<>();
		StringBuilder item = new StringBuilder();
		for (String line : eagerText.substring(eagerText.indexOf("## Guidance")).split("\n"))
		{
			String stripped = line.strip();
			if (stripped.startsWith("- "))
			{
				if (!item.isEmpty())
					result.add(RuleRoutingText.collapse(item.toString()));
				item.setLength(0);
				item.append(stripped.substring(2));
			}
			else if (stripped.isEmpty())
			{
				if (!item.isEmpty())
					result.add(RuleRoutingText.collapse(item.toString()));
				item.setLength(0);
			}
			else if (!item.isEmpty())
				item.append(' ').append(stripped);
		}
		if (!item.isEmpty())
			result.add(RuleRoutingText.collapse(item.toString()));
		return result;
	}

	/**
	 * Returns the area indexes that a class entry item names.
	 *
	 * @param item the item's text
	 * @return the indexes' file names
	 */
	private static Set<String> indexesNamedBy(String item)
	{
		Set<String> result = new LinkedHashSet<>();
		Matcher matcher = RuleRoutingText.TARGET.matcher(item);
		while (matcher.find())
		{
			String target = RuleRoutingText.resolve("common", matcher.group(1));
			if (target.startsWith(RuleRoutingText.AREA_DIRECTORY + "/"))
				result.add(target.substring(RuleRoutingText.AREA_DIRECTORY.length() + 1));
		}
		return result;
	}

	/**
	 * Verifies that every rule file that the structure test lists as routed is the target of a route in the table or is
	 * named by a direct route of the eager index. The table holds the routes of the area indexes and the direct routes
	 * of the eager index.
	 *
	 * @throws IOException        if the table or the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void everyRoutedRuleIsATableTarget() throws IOException, URISyntaxException
	{
		// Requirement: R-I151
		Set<String> targets = RuleRoutes.load().targets();
		Set<String> direct = RuleRoutingText.load().directTargets();
		List<String> missing = new ArrayList<>();
		for (String rule : RuleRoutingStructureTest.ROUTED_RULES)
		{
			if (!direct.contains(rule) && !targets.contains(rule))
				missing.add(rule);
		}
		requireThat(missing, "routedRulesThatNoTableRouteNames").isEmpty();
	}

	/**
	 * Verifies that the bundled rules, which every plugin bundle extracts, hold neither the route table nor the recall
	 * case file.
	 *
	 * @throws IOException        if the bundled rules cannot be copied or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void noBundledRulesTreeHoldsRoutingSource() throws IOException, URISyntaxException
	{
		// Requirement: R-I154
		String table = RuleRoutes.tableText();
		List<String> holders = new ArrayList<>();
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path rules = cleanup.add(Files.createTempDirectory("cat-bundled-rules-")).resolve("rules");
			BundledRules.copy(rules);
			try (Stream<Path> files = Files.walk(rules))
			{
				for (Path file : files.filter(Files::isRegularFile).toList())
				{
					String name = file.getFileName().toString();
					if (name.equals("rule-routes.yaml") || name.equals("recall-cases.yaml") ||
						Files.readString(file).equals(table))
					{
						holders.add(rules.relativize(file).toString());
					}
				}
			}
		}
		requireThat(holders, "bundledFilesThatHoldRoutingSource").isEmpty();
	}

	/**
	 * Verifies that assembly removes the comment that names the table from each area index and from the eager index, so
	 * that the bundled text does not mention the table's or the template's source location.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void assemblyRemovesTheTableComment() throws IOException, URISyntaxException
	{
		// Requirement: R-I154
		List<String> mentions = new ArrayList<>();
		for (Map.Entry<String, String> index : RuleRoutingText.load().areaText.entrySet())
		{
			requireThat(index.getValue(), index.getKey()).contains("rule-routes.yaml");
			String bundled = SourceOnlyContent.remove(index.getValue(), index.getKey());
			if (bundled.contains("rule-routes.yaml") || bundled.contains("<!--"))
				mentions.add(index.getKey());
		}
		requireThat(mentions, "bundledIndexesThatMentionTheTable").isEmpty();
		String eager = RuleRoutingText.load().eagerText;
		requireThat(eager, "eager").contains("rule-routing.template.md");
		String bundledEager = SourceOnlyContent.remove(eager, "rule-routing.md");
		requireThat(bundledEager, "bundledEager").doesNotContain("rule-routes.yaml").
			doesNotContain("rule-routing.template.md").doesNotContain("<!--");
	}
}
