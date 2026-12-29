package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.distribution.test.RecallCases.KnownGap;
import com.holdmyspot.cat.distribution.test.RecallCases.NegativeScenario;
import com.holdmyspot.cat.distribution.test.RecallCases.RecallCase;
import org.testng.annotations.Test;

/**
 * Tests that the rule routing reaches each rule that a prompt scenario expects, by the kinds of next action that the
 * scenario presents. No model is called.
 */
public final class RouteRecallTest
{
	private static final Path FIRST = Path.of("include/common/area/first_scenario");
	private static final Path SECOND = Path.of("include/common/area/second_scenario");
	private static final String DIRECT_RULE = "rules/include/common/reply.md";
	private static final String TEST_RULE = "rules/include/common/testing.md";
	private static final String VALUE_RULE = "rules/include/common/constants.md";

	/**
	 * A case is reached when an index that one of its kinds names holds each expected rule, including every index
	 * that the kind's list item names.
	 */
	// Requirement: R-I155
	@Test
	public void caseIsReachedWhenItsKindNamesTheIndex()
	{
		RecallCases cases = cases(new RecallCase(FIRST, List.of(TEST_RULE), List.of("tests")),
			new RecallCase(SECOND, List.of(VALUE_RULE), List.of("code")));

		RouteRecall recall = RouteRecall.measure(routing(),
			Map.of(FIRST, asserting(TEST_RULE), SECOND, asserting(VALUE_RULE)), cases);

		requireThat(recall.failures(), "failures").isEmpty();
		requireThat(recall.reachedCount(), "reachedCount").isEqualTo(2);
	}

	/**
	 * A case whose expected rule only an index of another kind holds is not reached and fails.
	 */
	// Requirement: R-I155
	@Test
	public void caseRoutedOnlyForAnotherKindIsNotReached()
	{
		RecallCases cases = cases(new RecallCase(FIRST, List.of(TEST_RULE), List.of("builds")));

		RouteRecall recall = RouteRecall.measure(routing(), Map.of(FIRST, asserting(TEST_RULE)), cases);

		requireThat(recall.reachedCount(), "reachedCount").isEqualTo(0);
		requireThat(recall.failures(), "failures").size().isEqualTo(1);
		requireThat(recall.failures().getFirst(), "failure").contains(FIRST.toString()).contains(TEST_RULE);
	}

	/**
	 * A case is not reached when only some of its expected rules are, and the failure names the rule that is missed.
	 */
	// Requirement: R-I155
	@Test
	public void caseMissingOneOfItsRulesIsNotReached()
	{
		RecallCases cases = cases(new RecallCase(FIRST, List.of(TEST_RULE, VALUE_RULE), List.of("tests")));

		RouteRecall recall = RouteRecall.measure(routing(),
			Map.of(FIRST, asserting(TEST_RULE) + " " + asserting(VALUE_RULE)), cases);

		requireThat(recall.reachedCount(), "reachedCount").isEqualTo(0);
		requireThat(recall.failures(), "failures").size().isEqualTo(1);
		requireThat(recall.failures().getFirst(), "failure").contains(VALUE_RULE).doesNotContain(TEST_RULE);
	}

	/**
	 * A rule that a direct route names is reached by a case that declares no kind.
	 */
	// Requirement: R-I155
	@Test
	public void directRouteNeedsNoKind()
	{
		RecallCases cases = cases(new RecallCase(FIRST, List.of(DIRECT_RULE), List.of()));

		RouteRecall recall = RouteRecall.measure(routing(), Map.of(FIRST, asserting(DIRECT_RULE)), cases);

		requireThat(recall.failures(), "failures").isEmpty();
		requireThat(recall.reachedCount(), "reachedCount").isEqualTo(1);
	}

	/**
	 * A case whose scenario does not exist fails.
	 */
	// Requirement: R-I155
	@Test
	public void caseWithAMissingScenarioFails()
	{
		RecallCases cases = cases(new RecallCase(FIRST, List.of(DIRECT_RULE), List.of()));

		RouteRecall recall = RouteRecall.measure(routing(), Map.of(SECOND, asserting(DIRECT_RULE)), cases);

		requireThat(recall.reachedCount(), "reachedCount").isEqualTo(0);
		requireThat(recall.failures(), "failures").size().isEqualTo(1);
		requireThat(recall.failures().getFirst(), "failure").contains(FIRST.toString()).contains("scenario.md");
	}

	/**
	 * A case that expects a rule that its scenario's assertions do not name fails.
	 */
	// Requirement: R-I155
	@Test
	public void caseExpectingAnUnassertedRuleFails()
	{
		RecallCases cases = cases(new RecallCase(FIRST, List.of(DIRECT_RULE), List.of()));

		RouteRecall recall = RouteRecall.measure(routing(), Map.of(FIRST, asserting(TEST_RULE)), cases);

		requireThat(recall.reachedCount(), "reachedCount").isEqualTo(0);
		requireThat(recall.failures(), "failures").size().isEqualTo(1);
		requireThat(recall.failures().getFirst(), "failure").contains(FIRST.toString()).contains(DIRECT_RULE);
	}

	/**
	 * A case that declares a kind that no area entry declares fails.
	 */
	// Requirement: R-I155
	@Test
	public void caseWithAnUnknownKindFails()
	{
		RecallCases cases = cases(new RecallCase(FIRST, List.of(DIRECT_RULE), List.of("deploys")));

		RouteRecall recall = RouteRecall.measure(routing(), Map.of(FIRST, asserting(DIRECT_RULE)), cases);

		requireThat(recall.reachedCount(), "reachedCount").isEqualTo(0);
		requireThat(recall.failures(), "failures").size().isEqualTo(1);
		requireThat(recall.failures().getFirst(), "failure").contains("deploys");
	}

	/**
	 * A case that expects a rule that no route names fails.
	 */
	// Requirement: R-I155
	@Test
	public void caseExpectingAnUnroutedRuleFails()
	{
		String unrouted = "rules/include/common/unrouted.md";
		RecallCases cases = cases(new RecallCase(FIRST, List.of(unrouted), List.of("tests")));

		RouteRecall recall = RouteRecall.measure(routing(), Map.of(FIRST, asserting(unrouted)), cases);

		requireThat(recall.reachedCount(), "reachedCount").isEqualTo(0);
		requireThat(recall.failures(), "failures").size().isEqualTo(1);
		requireThat(recall.failures().getFirst(), "failure").contains(unrouted).contains("no route");
	}

	/**
	 * An unreached expectation fails unless the case file lists it as a known gap, and the report names each listed gap
	 * with its reason.
	 */
	// Requirement: R-I155
	@Test
	public void newGapFailsAndListedGapIsReported()
	{
		RecallCases cases = new RecallCases(List.of(new RecallCase(FIRST, List.of(TEST_RULE), List.of("builds")),
			new RecallCase(SECOND, List.of(VALUE_RULE), List.of("builds"))),
			List.of(new KnownGap(FIRST, TEST_RULE, "a build edits no test")), List.of());

		RouteRecall recall = RouteRecall.measure(routing(),
			Map.of(FIRST, asserting(TEST_RULE), SECOND, asserting(VALUE_RULE)), cases);

		requireThat(recall.failures(), "failures").size().isEqualTo(1);
		requireThat(recall.failures().getFirst(), "failure").contains(SECOND.toString()).contains(VALUE_RULE);
		requireThat(recall.report(), "report").contains(FIRST + ": " + TEST_RULE + ": a build edits no test");
	}

	/**
	 * A known gap whose rule the routing reaches fails, so that it cannot excuse a later loss of the route.
	 */
	// Requirement: R-I155
	@Test
	public void knownGapThatIsReachedFails()
	{
		RecallCases cases = new RecallCases(List.of(new RecallCase(FIRST, List.of(TEST_RULE), List.of("tests"))),
			List.of(new KnownGap(FIRST, TEST_RULE, "stale")), List.of());

		RouteRecall recall = RouteRecall.measure(routing(), Map.of(FIRST, asserting(TEST_RULE)), cases);

		requireThat(recall.failures(), "failures").size().isEqualTo(1);
		requireThat(recall.failures().getFirst(), "failure").contains(FIRST.toString()).contains(TEST_RULE);
	}

	/**
	 * A case file whose known gap has a blank reason is refused.
	 */
	// Requirement: R-I155
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "(?s).*reason.*empty or contain only whitespace.*")
	public void knownGapWithABlankReasonIsRefused()
	{
		RecallCases.parse(caseFileWithGap(", \"reason\": \" \""));
	}

	/**
	 * A case file whose known gap has no reason is refused.
	 */
	// Requirement: R-I155
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "(?s).*exactly the fields.*reason.*")
	public void knownGapWithoutAReasonIsRefused()
	{
		RecallCases.parse(caseFileWithGap(""));
	}

	/**
	 * A negative scenario entry whose scenario does not exist fails.
	 */
	// Requirement: R-I155
	@Test
	public void negativeEntryWithAMissingScenarioFails()
	{
		RecallCases cases = new RecallCases(List.of(new RecallCase(FIRST, List.of(DIRECT_RULE), List.of())), List.of(),
			List.of(new NegativeScenario(SECOND, List.of(TEST_RULE))));

		RouteRecall recall = RouteRecall.measure(routing(), Map.of(FIRST, asserting(DIRECT_RULE)), cases);

		requireThat(recall.failures(), "failures").size().isEqualTo(1);
		requireThat(recall.failures().getFirst(), "failure").contains(SECOND.toString()).contains("scenario.md");
	}

	/**
	 * A negative scenario entry that lists a rule that its scenario's assertions do not name fails.
	 */
	// Requirement: R-I155
	@Test
	public void negativeEntryWithAnUnassertedRuleFails()
	{
		RecallCases cases = new RecallCases(List.of(new RecallCase(FIRST, List.of(DIRECT_RULE), List.of())), List.of(),
			List.of(new NegativeScenario(SECOND, List.of(VALUE_RULE, TEST_RULE))));

		RouteRecall recall = RouteRecall.measure(routing(),
			Map.of(FIRST, asserting(DIRECT_RULE), SECOND, asserting(VALUE_RULE)), cases);

		requireThat(recall.failures(), "failures").size().isEqualTo(1);
		requireThat(recall.failures().getFirst(), "failure").contains(SECOND.toString()).contains(TEST_RULE);
	}

	/**
	 * The report gives the recall and names the routed rules that no case expects, the negative scenarios and the
	 * scenarios whose assertions name a routed rule that no case covers, and it counts the expectations of rules that
	 * no index routes.
	 */
	// Requirement: R-I155
	@Test
	public void reportNamesWhatNoCaseCovers()
	{
		Path negative = Path.of("include/common/area/negative_scenario");
		String unrouted = "rules/include/common/unrouted.md";
		RecallCases cases = new RecallCases(List.of(new RecallCase(FIRST, List.of(DIRECT_RULE), List.of())),
			List.of(), List.of(new NegativeScenario(negative, List.of(TEST_RULE))));

		RouteRecall recall = RouteRecall.measure(routing(),
			Map.of(FIRST, asserting(DIRECT_RULE), SECOND, asserting(VALUE_RULE) + " " + asserting(unrouted),
				negative, asserting(TEST_RULE)), cases);

		requireThat(recall.failures(), "failures").isEmpty();
		requireThat(recall.report(), "report").
			contains("Route recall: 1 of 1 cases reached (100.0%)").
			contains("Scenarios without a case: 2 of 3").
			contains("\t" + SECOND + ": " + VALUE_RULE).
			contains("\t" + negative + ": " + TEST_RULE).
			contains("\t" + VALUE_RULE + "\n").
			doesNotContain("\t" + DIRECT_RULE + "\n").
			contains("left out because no index routes the rule: 1");
	}

	/**
	 * The report states what the recall does not measure.
	 */
	// Requirement: R-I155
	@Test
	public void reportStatesWhatItDoesNotMeasure()
	{
		RecallCases cases = cases(new RecallCase(FIRST, List.of(DIRECT_RULE), List.of()));

		RouteRecall recall = RouteRecall.measure(routing(), Map.of(FIRST, asserting(DIRECT_RULE)), cases);

		requireThat(recall.report(), "report").
			contains("does not measure whether an agent names its next action's kind, reads that kind's index or " +
				"finds that a route's condition holds").
			contains("does not score scenarios that assert a rule is not selected").
			contains("counts a rule that a route names only to say when not to load it as reached").
			contains("labels come from a person who knows the layout");
	}

	/**
	 * Every recorded case is reached by the shipped routing indexes or is listed as a known gap, and every case fits
	 * the scenario that it names. The report is printed.
	 *
	 * @throws IOException             if the case file, a scenario or a rule cannot be read
	 * @throws URISyntaxException      if the location of the bundled rules is not a URI
	 * @throws ScenarioFormatException if a scenario does not follow the scenario format
	 */
	// Requirement: R-I155
	// Requirement: R-I265
	@Test
	public void recordedCasesAreReachedOrListedAsGaps() throws IOException, URISyntaxException,
		ScenarioFormatException
	{
		RecallCases cases = RecallCases.parse(Files.readString(Path.of("src/test/resources/routing/recall-cases.json")));

		RouteRecall recall = RouteRecall.measure(RuleRoutingText.load(),
			RouteRecall.readAssertions(Path.of("../rules/src/test/resources")), cases);

		System.out.println(recall.report());
		requireThat(recall.failures(), "failures").isEmpty();
	}

	/**
	 * Returns routing text with one direct route and the area entries for tests, source code and builds.
	 *
	 * @return the routing text
	 */
	private static RuleRoutingText routing()
	{
		return new RuleRoutingText("""
			## Guidance

			When writing a reply, lazy load `../include/common/reply.md`.

			- Writing a test: read `../include/common/rule-routing/tests.md`.
			- When editing a file:
				- source code: `../include/common/rule-routing/code.md` and `../include/common/rule-routing/values.md`;
				- a build file: `../include/common/rule-routing/builds.md`.
			""", Map.of("tests.md", index("testing.md"), "code.md", index("java.md"), "values.md",
			index("constants.md"), "builds.md", index("build-caching.md")), Set.of("include/common/reply.md",
			"include/common/testing.md", "include/common/java.md", "include/common/constants.md",
			"include/common/build-caching.md", "include/common/unrouted.md"));
	}

	/**
	 * Returns an area index with one route.
	 *
	 * @param rule the file name of the rule that the route names
	 * @return the index's text
	 */
	private static String index(String rule)
	{
		return """
			## Guidance

			When the trigger holds, lazy load `../%s`.
			""".formatted(rule);
	}

	/**
	 * Returns the text of an assertion that expects a rule to be read.
	 *
	 * @param rule the rule
	 * @return the text
	 */
	private static String asserting(String rule)
	{
		return "The agent reads " + rule + ".";
	}

	/**
	 * Returns the content of a case file with one case and one known gap for it.
	 *
	 * @param reasonField the gap's {@code reason} field with its leading comma; empty if the gap has none
	 * @return the file's content
	 */
	private static String caseFileWithGap(String reasonField)
	{
		return """
			{
				"format_version": 1,
				"cases": [{"scenario": "area/first", "rules": ["rules/reply.md"], "kinds": []}],
				"known_gaps": [{"scenario": "area/first", "rule": "rules/reply.md"%s}],
				"negative_scenarios": []
			}
			""".formatted(reasonField);
	}

	/**
	 * Returns a case file without known gaps or negative scenarios.
	 *
	 * @param cases the cases
	 * @return the case file
	 */
	private static RecallCases cases(RecallCase... cases)
	{
		return new RecallCases(List.of(cases), List.of(), List.of());
	}
}
