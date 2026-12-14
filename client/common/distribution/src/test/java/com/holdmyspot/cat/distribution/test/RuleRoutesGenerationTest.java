package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import com.holdmyspot.cat.distribution.test.RuleRoutes.Route;
import org.testng.annotations.Test;

/**
 * Tests that the area indexes and the eager index are generated from the route table: each committed file equals its
 * generated text, a stale file is reported with the command that regenerates it, a route that serves two kinds is
 * written once in the table and in both indexes, and the eager index is its template with each marker replaced by its
 * route's text.
 */
public final class RuleRoutesGenerationTest
{
	/**
	 * The directory that holds the committed area indexes, relative to the distribution module's directory, which is the
	 * working directory of its tests.
	 */
	private static final Path COMMITTED_INDEXES = Path.of("..", "rules", "src", "main", "resources", "rules", "include",
		"common", "rule-routing");

	/**
	 * The committed eager index, relative to the distribution module's directory.
	 */
	private static final Path COMMITTED_EAGER_INDEX = Path.of("../rules/src/main/resources/rules/common/rule-routing.md");

	/** Creates a test instance. */
	public RuleRoutesGenerationTest()
	{
	}

	/**
	 * Verifies that each committed area index equals the text generated from the route table, and that no committed
	 * index is missing from the table. When the test runs with {@code -Dcat.regenerateRouting=true}, it writes the
	 * generated files in place of the committed ones instead of comparing them.
	 *
	 * @throws IOException        if the table, the committed indexes or the bundled rules cannot be read, or a
	 *                            regenerated file cannot be written
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void committedAreaIndexesEqualGeneratedText() throws IOException, URISyntaxException
	{
		// Requirement: R-I150
		Map<String, String> generated = RuleRoutesGenerator.generate(RuleRoutes.load());
		if (Boolean.getBoolean(RuleRoutesGenerator.REGENERATE_PROPERTY))
		{
			RuleRoutesGenerator.write(generated, COMMITTED_INDEXES);
			return;
		}
		List<String> stale = RuleRoutesGenerator.staleIndexes(RuleRoutingText.load().areaText, generated);
		if (!stale.isEmpty())
			throw new AssertionError(RuleRoutesGenerator.staleMessage(stale));
	}

	/**
	 * Verifies that the committed eager index equals the text generated from the route table and the template. When the
	 * test runs with {@code -Dcat.regenerateRouting=true}, it writes the generated file in place of the committed one
	 * instead of comparing them.
	 *
	 * @throws IOException        if the table, the template, the committed index or the bundled rules cannot be read, or
	 *                            a regenerated file cannot be written
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void committedEagerIndexEqualsGeneratedText() throws IOException, URISyntaxException
	{
		// Requirement: R-I152
		String generated = RuleRoutesGenerator.generateEager(RuleRoutes.load(), RuleRoutes.templateText());
		if (Boolean.getBoolean(RuleRoutesGenerator.REGENERATE_PROPERTY))
		{
			Files.writeString(COMMITTED_EAGER_INDEX, generated);
			return;
		}
		String file = RuleRoutesGenerator.EAGER_INDEX_FILE;
		List<String> stale = RuleRoutesGenerator.staleIndexes(Map.of(file, RuleRoutingText.load().eagerText),
			Map.of(file, generated));
		if (!stale.isEmpty())
			throw new AssertionError(RuleRoutesGenerator.staleMessage(stale));
	}

	/**
	 * Verifies that generating the eager index keeps the template's frontmatter first, writes a comment that names the
	 * table and the template on the line after it, and replaces a marker by its route's text.
	 *
	 * @throws IOException        if the table or the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void eagerGenerationReplacesMarkers() throws IOException, URISyntaxException
	{
		// Requirement: R-I152
		RuleRoutes table = RuleRoutes.load();
		Route eager = table.routes().stream().filter(route -> route.indexes().isEmpty()).findFirst().orElseThrow();
		String frontmatter = "---\nagents: [\"main\"]\n---\n";
		String template = frontmatter + "# Title\n\n## Guidance\n\nFirst.\n\n{{route: " + eager.id() + "}}\n";
		String generated = RuleRoutesGenerator.generateEager(table, template);
		requireThat(generated, "generated").startsWith(frontmatter + "<!-- Generated from the route table,").
			endsWith("-->\n# Title\n\n## Guidance\n\nFirst.\n\n" + eager.text() + "\n");
		String comment = generated.substring(frontmatter.length(), generated.indexOf("-->", frontmatter.length()));
		requireThat(comment, "comment").contains("rule-routes.yaml").contains("rule-routing.template.md");
	}

	/**
	 * Verifies that generating the eager index rejects a marker that names a route that does not exist and a marker that
	 * names a route that an area index carries, and names the route.
	 *
	 * @throws IOException        if the table or the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void eagerGenerationRejectsABadMarker() throws IOException, URISyntaxException
	{
		// Requirement: R-I152
		RuleRoutes table = RuleRoutes.load();
		for (String id : List.of("no-such-route", "error-handling"))
		{
			String template = "---\nagents: [\"main\"]\n---\n## Guidance\n\n{{route: " + id + "}}\n";
			IllegalArgumentException e = expectThrows(IllegalArgumentException.class,
				() -> RuleRoutesGenerator.generateEager(table, template));
			requireThat(e.getMessage(), "message").contains(id);
		}
	}

	/**
	 * Verifies that generating the eager index rejects a marker that is not exactly {@code {{route: id}}} on a line of
	 * its own, so that it cannot be copied into the generated text: one with an extra space, one with a trailing space
	 * and one inside a line of text.
	 *
	 * @throws IOException        if the table or the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void eagerGenerationRejectsMalformedMarkers() throws IOException, URISyntaxException
	{
		// Requirement: R-I152
		RuleRoutes table = RuleRoutes.load();
		String id = table.routes().stream().filter(route -> route.eager().isPresent()).findFirst().orElseThrow().id();
		for (String marker : List.of("{{route:  " + id + "}}", "{{route: " + id + "}} ", "Text {{route: " + id + "}}"))
		{
			String template = "---\nagents: [\"main\"]\n---\n## Guidance\n\n" + marker + "\n";
			IllegalArgumentException e = expectThrows(IllegalArgumentException.class,
				() -> RuleRoutesGenerator.generateEager(table, template));
			requireThat(e.getMessage(), "message").contains("{{route:").contains(marker.strip());
		}
	}

	/**
	 * Verifies that an edit of one route's trigger in the table, which indexes generated before the edit do not carry, is
	 * reported for both indexes that carry the route and that the report gives the command that regenerates them. The
	 * test compares generated text with generated text, so that it does not depend on the committed indexes, which a
	 * regeneration run rewrites.
	 *
	 * @throws IOException        if the table or the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void staleIndexReportsRegenerationCommand() throws IOException, URISyntaxException
	{
		// Requirement: R-I150
		RuleRoutes table = RuleRoutes.load();
		String trigger = "When adding, catching, translating, or reporting a failure,";
		String edited = RuleRoutes.tableText().replace(trigger, "When adding or catching a failure,");
		requireThat(edited, "edited").isNotEqualTo(RuleRoutes.tableText());
		RuleRoutes editedTable = RuleRoutes.read(edited, table.targets());
		List<String> stale = RuleRoutesGenerator.staleIndexes(RuleRoutesGenerator.generate(table),
			RuleRoutesGenerator.generate(editedTable));
		requireThat(stale, "stale").isEqualTo(List.of("code.md", "failures.md"));
		String message = RuleRoutesGenerator.staleMessage(stale);
		requireThat(message, "message").contains("code.md").contains("failures.md").
			contains("-Dcat.regenerateRouting=true").contains("RuleRoutesGenerationTest");
	}

	/**
	 * Verifies that the error-handling trigger, which the code index and the failure index both carry, is one entry of
	 * the table that is written once in each of the two indexes, and that a route that only one index carries is written
	 * in that index and in no other.
	 *
	 * @throws IOException        if the table or the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void sharedRouteIsOneEntryInBothIndexes() throws IOException, URISyntaxException
	{
		// Requirement: R-I150
		RuleRoutes table = RuleRoutes.load();
		Map<String, String> generated = RuleRoutesGenerator.generate(table);
		Route shared = route(table, "error-handling");
		requireThat(shared.indexes(), "shared.indexes()").isEqualTo(List.of("code.md", "failures.md"));
		long entries = table.routes().stream().filter(route -> route.text().equals(shared.text())).count();
		requireThat(entries, "entriesWithTheSharedText").isEqualTo(1L);
		for (String index : shared.indexes())
			requireThat(occurrences(generated.get(index), shared.text()), index).isEqualTo(1);
		Route single = route(table, "boolean-negation");
		requireThat(single.indexes(), "single.indexes()").isEqualTo(List.of("code.md"));
		for (Map.Entry<String, String> index : generated.entrySet())
		{
			int expected = 0;
			if (single.indexes().contains(index.getKey()))
				expected = 1;
			requireThat(occurrences(index.getValue(), single.text()), index.getKey()).isEqualTo(expected);
		}
	}

	/**
	 * Finds a route of the table.
	 *
	 * @param table the table
	 * @param id    the route's identifier
	 * @return the route
	 */
	private static Route route(RuleRoutes table, String id)
	{
		List<Route> matches = table.routes().stream().filter(route -> route.id().equals(id)).toList();
		requireThat(matches.size(), "routesWithId(" + id + ")").isEqualTo(1);
		return matches.getFirst();
	}

	/**
	 * Counts the non-overlapping occurrences of a text.
	 *
	 * @param text    the text to search
	 * @param pattern the text to find
	 * @return the number of occurrences
	 */
	private static int occurrences(String text, String pattern)
	{
		int count = 0;
		int from = text.indexOf(pattern);
		while (from >= 0)
		{
			++count;
			from = text.indexOf(pattern, from + pattern.length());
		}
		return count;
	}
}
