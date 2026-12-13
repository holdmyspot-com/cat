package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import com.holdmyspot.cat.common.SourceOnlyContent;
import com.holdmyspot.cat.common.TemporaryDirectories;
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
	 * The head of an in-memory table that lists two area indexes, {@code code.md} and {@code tests.md}.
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
		routes:
		""";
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
	 * Verifies that every rule file that the structure test lists as routed, and that no direct route of the eager
	 * index names, is the target of a route in the table. The table holds the routes of the area indexes; the direct
	 * routes of the eager index are not in it.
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
	 * Verifies that assembly removes the comment that names the table from each area index, so that the bundled text
	 * does not mention the table's source location.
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
	}
}
