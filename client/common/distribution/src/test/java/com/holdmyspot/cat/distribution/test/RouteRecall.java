package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.Scenario;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.distribution.test.RecallCases.Expectation;
import com.holdmyspot.cat.distribution.test.RecallCases.KnownGap;
import com.holdmyspot.cat.distribution.test.RecallCases.NegativeScenario;
import com.holdmyspot.cat.distribution.test.RecallCases.RecallCase;

/**
 * The route recall of recall cases: whether the rule routing reaches each rule that a case expects, from the eager
 * index by the kinds of next action that the case declares.
 * <p>
 * A case is reached when each expected rule is the target of a direct route, or of a route in an area index that one of
 * its kinds names. A rule is written as a scenario's assertion writes it, such as
 * {@code rules/include/common/ci-debugging.md}.
 *
 * @param reachedCount the number of cases whose every expected rule the routing reaches
 * @param failures     why the cases fail, one line each; empty if they pass
 * @param report       the recall, what it leaves out and what it does not measure
 */
record RouteRecall(int reachedCount, List<String> failures, String report)
{
	/**
	 * The prefix that a scenario's assertion puts before a rule's path in the bundled {@code rules} directory.
	 */
	private static final String RULE_PREFIX = "rules/";
	/**
	 * Matches a bundled rule's path in an assertion. A path under another directory, such as a project's
	 * {@code .cat/rules/}, does not match.
	 */
	private static final Pattern RULE_PATH = Pattern.compile("(?<![A-Za-z0-9_./-])rules/[A-Za-z0-9_./-]+\\.md");
	/**
	 * The limits of the measurement, which every report states.
	 */
	private static final String LIMITS = """
		This test does not measure whether an agent names its next action's kind, reads that kind's index or finds that \
		a route's condition holds.
		It does not score scenarios that assert a rule is not selected.
		It counts a rule that a route names only to say when not to load it as reached.
		Its labels come from a person who knows the layout.
		""";

	/**
	 * Creates a route recall.
	 *
	 * @param reachedCount the number of cases whose every expected rule the routing reaches
	 * @param failures     why the cases fail, one line each; empty if they pass
	 * @param report       the recall, what it leaves out and what it does not measure
	 * @throws NullPointerException     if any argument or element is null
	 * @throws IllegalArgumentException if {@code reachedCount} is negative or {@code report} is blank
	 */
	RouteRecall
	{
		requireThat(reachedCount, "reachedCount").isNotNegative();
		failures = List.copyOf(failures);
		requireThat(report, "report").isNotBlank();
	}

	/**
	 * Reads the text of the assertions of every scenario under a directory. A {@code scenario.md} inside another
	 * scenario's directory is that scenario's test data and is skipped.
	 *
	 * @param root the scenario root
	 * @return the statements, tools, reasons, rubrics and decision rules of each scenario's assertions, by the
	 *         scenario's directory relative to {@code root}
	 * @throws IOException             if a scenario cannot be read
	 * @throws ScenarioFormatException if a scenario does not follow the scenario format
	 * @throws NullPointerException    if {@code root} is null
	 */
	static Map<Path, String> readAssertions(Path root) throws IOException, ScenarioFormatException
	{
		requireThat(root, "root").isNotNull();
		Set<Path> directories;
		try (Stream<Path> stream = Files.walk(root))
		{
			directories = stream.filter(path -> path.endsWith("scenario.md")).map(Path::getParent).
				collect(Collectors.toCollection(TreeSet::new));
		}
		Map<Path, String> result = new TreeMap<>();
		for (Path directory : directories)
		{
			if (directories.stream().anyMatch(other -> !other.equals(directory) && directory.startsWith(other)))
				continue;
			Scenario scenario = Scenario.parse(Files.readString(directory.resolve("scenario.md")));
			String text = scenario.assertions().stream().flatMap(RouteRecall::texts).filter(Objects::nonNull).
				collect(Collectors.joining("\n"));
			result.put(root.relativize(directory), text);
		}
		return result;
	}

	/**
	 * Measures the route recall of recall cases.
	 * <p>
	 * A case fails if its scenario is not in {@code assertions}, its scenario's assertions do not name an expected rule,
	 * no route names an expected rule, or a kind of the case is not one that the eager index's class entries declare.
	 * Such a case is not reached. An unreached expectation fails unless it is a known gap, and a known gap that no case
	 * leaves unreached fails. A negative scenario fails if its scenario is not in {@code assertions} or its scenario's
	 * assertions do not name a listed rule; whether an assertion that names the rule asserts that it is not selected is
	 * not checked.
	 *
	 * @param routing    the routing text
	 * @param assertions the assertions' text of every scenario, by scenario
	 * @param cases      the case file
	 * @return the route recall
	 * @throws NullPointerException if any argument is null
	 */
	static RouteRecall measure(RuleRoutingText routing, Map<Path, String> assertions, RecallCases cases)
	{
		requireThat(routing, "routing").isNotNull();
		requireThat(assertions, "assertions").isNotNull();
		requireThat(cases, "cases").isNotNull();
		Map<String, Set<String>> kinds = routing.kinds();
		Set<String> routed = routedRules(routing.allRoutes().stream().flatMap(route -> route.targets().stream()));
		List<String> failures = new ArrayList<>();
		Set<Expectation> unreached = new LinkedHashSet<>();
		int reachedCount = 0;
		for (RecallCase recallCase : cases.cases())
		{
			List<String> problems = problems(recallCase, assertions, kinds.keySet(), routed);
			if (!problems.isEmpty())
			{
				failures.addAll(problems);
				continue;
			}
			Set<String> reachable = reachableRules(routing, kinds, recallCase.kinds());
			List<Expectation> missed = recallCase.rules().stream().filter(rule -> !reachable.contains(rule)).
				map(rule -> new Expectation(recallCase.scenario(), rule)).toList();
			if (missed.isEmpty())
				++reachedCount;
			unreached.addAll(missed);
		}
		failures.addAll(gapFailures(unreached, cases.knownGaps()));
		for (NegativeScenario entry : cases.negativeScenarios())
			failures.addAll(negativeProblems(entry, assertions));
		String report = report(reachedCount, routed, routing.ruleFiles, assertions, cases);
		return new RouteRecall(reachedCount, failures, report);
	}

	/**
	 * Returns the texts of an assertion.
	 *
	 * @param assertion the assertion
	 * @return the texts; a text that the assertion does not declare is {@code null}
	 */
	private static Stream<String> texts(Assertion assertion)
	{
		return Stream.of(assertion.statement(), assertion.tool(), assertion.evaluatorReason(), assertion.rubric(),
			assertion.decisionRule());
	}

	/**
	 * Returns the rules among route targets, without the routing indexes themselves.
	 *
	 * @param targets rule files, relative to the bundled {@code rules} directory
	 * @return the rules, as a scenario's assertion writes them, in sorted order
	 */
	private static Set<String> routedRules(Stream<String> targets)
	{
		return targets.filter(target -> !isRoutingIndex(target)).map(target -> RULE_PREFIX + target).
			collect(Collectors.toCollection(TreeSet::new));
	}

	/**
	 * Checks whether a rule file is a routing index.
	 *
	 * @param file the rule file, relative to the bundled {@code rules} directory
	 * @return {@code true} if the file is the eager index or an area index
	 */
	private static boolean isRoutingIndex(String file)
	{
		return file.equals(RuleRoutingText.EAGER_INDEX) || file.startsWith(RuleRoutingText.AREA_DIRECTORY + "/");
	}

	/**
	 * Returns why a case does not fit the scenarios and the routing.
	 *
	 * @param recallCase the case
	 * @param assertions the assertions' text of every scenario, by scenario
	 * @param kinds      the kinds that the class entries declare
	 * @param routed     the rules that a route names
	 * @return one line for each problem; empty if the case fits
	 */
	private static List<String> problems(RecallCase recallCase, Map<Path, String> assertions, Set<String> kinds,
		Set<String> routed)
	{
		Path scenario = recallCase.scenario();
		String text = assertions.get(scenario);
		if (text == null)
			return List.of(scenario + ": no scenario directory with a scenario.md under the scenario root");
		List<String> result = new ArrayList<>();
		Set<String> named = namedRules(text);
		for (String rule : recallCase.rules())
		{
			if (!named.contains(rule))
				result.add(new Expectation(scenario, rule) + ": no assertion of the scenario names the rule");
			else if (!routed.contains(rule))
				result.add(new Expectation(scenario, rule) + ": no route names the rule, so no case can expect it");
		}
		for (String kind : recallCase.kinds())
		{
			if (!kinds.contains(kind))
				result.add(scenario + ": no class entry declares the kind " + kind + "; the kinds are " + kinds);
		}
		return result;
	}

	/**
	 * Returns why a negative scenario does not fit the scenarios.
	 *
	 * @param entry      the negative scenario
	 * @param assertions the assertions' text of every scenario, by scenario
	 * @return one line for each problem; empty if the negative scenario fits
	 */
	private static List<String> negativeProblems(NegativeScenario entry, Map<Path, String> assertions)
	{
		Path scenario = entry.scenario();
		String text = assertions.get(scenario);
		if (text == null)
		{
			return List.of(scenario + ": listed under negative_scenarios, but no scenario directory with a scenario.md is " +
				"under the scenario root");
		}
		Set<String> named = namedRules(text);
		return entry.rules().stream().filter(rule -> !named.contains(rule)).
			map(rule -> new Expectation(scenario, rule) + ": listed under negative_scenarios, but no assertion of the " +
				"scenario names the rule").
			toList();
	}

	/**
	 * Returns the bundled rules that a text names.
	 *
	 * @param text the text
	 * @return the rules, in the order that the text first names them
	 */
	private static Set<String> namedRules(String text)
	{
		Set<String> result = new LinkedHashSet<>();
		Matcher matcher = RULE_PATH.matcher(text);
		while (matcher.find())
			result.add(matcher.group());
		return result;
	}

	/**
	 * Returns the rules that the routing reaches for a case's kinds.
	 *
	 * @param routing   the routing text
	 * @param kinds     the area indexes of each kind
	 * @param caseKinds the case's kinds
	 * @return the rules that a direct route or a route of an index of one of the case's kinds names
	 */
	private static Set<String> reachableRules(RuleRoutingText routing, Map<String, Set<String>> kinds,
		List<String> caseKinds)
	{
		Stream<String> indexTargets = caseKinds.stream().flatMap(kind -> kinds.get(kind).stream()).
			flatMap(index -> routing.areaRoutes.getOrDefault(index, List.of()).stream()).
			flatMap(route -> route.targets().stream());
		return routedRules(Stream.concat(routing.directTargets().stream(), indexTargets));
	}

	/**
	 * Returns why the known gaps do not match the unreached expectations.
	 *
	 * @param unreached the expectations that no route reaches
	 * @param knownGaps the known gaps
	 * @return one line for each unreached expectation that is not a known gap and each known gap that is not unreached
	 */
	private static List<String> gapFailures(Set<Expectation> unreached, List<KnownGap> knownGaps)
	{
		Set<Expectation> listed = knownGaps.stream().map(KnownGap::expectation).
			collect(Collectors.toCollection(LinkedHashSet::new));
		List<String> result = new ArrayList<>();
		for (Expectation expectation : unreached)
		{
			if (!listed.contains(expectation))
			{
				result.add(expectation + ": no direct route and no index of the case's kinds names the rule, and the case " +
					"file lists no known gap for it");
			}
		}
		for (Expectation expectation : listed)
		{
			if (!unreached.contains(expectation))
				result.add(expectation + ": listed as a known gap, but no case leaves it unreached; remove the gap");
		}
		return result;
	}

	/**
	 * Returns the report of a measurement.
	 *
	 * @param reachedCount the number of reached cases
	 * @param routed       the rules that a route names
	 * @param ruleFiles    every bundled Markdown file, relative to the bundled {@code rules} directory
	 * @param assertions   the assertions' text of every scenario, by scenario
	 * @param cases        the case file
	 * @return the report
	 */
	private static String report(int reachedCount, Set<String> routed, Set<String> ruleFiles,
		Map<Path, String> assertions, RecallCases cases)
	{
		Set<String> expectedRules = cases.cases().stream().flatMap(recallCase -> recallCase.rules().stream()).
			collect(Collectors.toSet());
		Set<Expectation> expected = cases.cases().stream().
			flatMap(recallCase -> recallCase.rules().stream().map(rule -> new Expectation(recallCase.scenario(), rule))).
			collect(Collectors.toSet());
		Set<Expectation> negative = cases.negativeScenarios().stream().
			flatMap(entry -> entry.rules().stream().map(rule -> new Expectation(entry.scenario(), rule))).
			collect(Collectors.toSet());
		Set<String> unroutedFiles = ruleFiles.stream().filter(file -> !isRoutingIndex(file)).
			map(file -> RULE_PREFIX + file).filter(rule -> !routed.contains(rule)).collect(Collectors.toSet());

		List<Expectation> uncovered = new ArrayList<>();
		int unroutedCount = 0;
		for (Map.Entry<Path, String> scenario : new TreeMap<>(assertions).entrySet())
		{
			for (String rule : namedRules(scenario.getValue()))
			{
				Expectation expectation = new Expectation(scenario.getKey(), rule);
				if (expected.contains(expectation) || negative.contains(expectation))
					continue;
				if (routed.contains(rule))
					uncovered.add(expectation);
				else if (unroutedFiles.contains(rule))
					++unroutedCount;
			}
		}
		Set<Path> withCase = cases.cases().stream().map(RecallCase::scenario).collect(Collectors.toSet());
		long withoutCase = assertions.keySet().stream().filter(scenario -> !withCase.contains(scenario)).count();

		StringBuilder result = new StringBuilder(String.format(Locale.ROOT, "Route recall: %d of %d cases reached (%.1f%%)",
			reachedCount, cases.cases().size(), 100.0 * reachedCount / cases.cases().size())).append('\n');
		appendSection(result, "Known gaps", cases.knownGaps().stream().
			map(gap -> gap.expectation() + ": " + gap.reason()).toList());
		appendSection(result, "Routed rules that no case expects",
			routed.stream().filter(rule -> !expectedRules.contains(rule)).toList());
		appendSection(result, "Scenarios that assert a rule is not selected, not scored",
			cases.negativeScenarios().stream().map(RouteRecall::describe).toList());
		appendSection(result, "Scenarios whose assertions name a routed rule that no case of theirs expects",
			uncovered.stream().map(Expectation::toString).toList());
		result.append("Scenarios without a case: ").append(withoutCase).append(" of ").append(assertions.size()).
			append("\nScenario and rule pairs left out because no index routes the rule: ").append(unroutedCount).
			append('\n').append(LIMITS);
		return result.toString();
	}

	/**
	 * Describes a negative scenario.
	 *
	 * @param entry the negative scenario
	 * @return the scenario and the rules that it asserts are not selected
	 */
	private static String describe(NegativeScenario entry)
	{
		return entry.scenario() + ": " + String.join(", ", entry.rules());
	}

	/**
	 * Appends a titled list with its size.
	 *
	 * @param report the report to append to
	 * @param title  the list's title
	 * @param lines  the list's entries, one line each
	 */
	private static void appendSection(StringBuilder report, String title, List<String> lines)
	{
		report.append(title).append(": ").append(lines.size()).append('\n');
		for (String line : lines)
			report.append('\t').append(line).append('\n');
	}
}
