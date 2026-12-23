package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The contents of the recall case file, which {@link RouteRecall} measures.
 * <p>
 * A scenario is the directory of a prompt scenario of the rules module, relative to that module's scenario root. A
 * rule is the path of a bundled rule file as a scenario's assertion writes it, such as
 * {@code rules/include/common/ci-debugging.md}.
 *
 * @param cases             the recall cases
 * @param knownGaps         the expectations that no route reaches and that do not fail the test
 * @param negativeScenarios the scenarios that assert that a rule is not selected, which no case scores
 */
record RecallCases(List<RecallCase> cases, List<KnownGap> knownGaps, List<NegativeScenario> negativeScenarios)
{
	/**
	 * The case file's format version that {@link #parse(String)} reads.
	 */
	private static final int FORMAT_VERSION = 1;
	/**
	 * The mapper that reads a case file.
	 */
	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	/**
	 * Creates the contents of a case file.
	 *
	 * @param cases             the recall cases
	 * @param knownGaps         the expectations that no route reaches and that do not fail the test
	 * @param negativeScenarios the scenarios that assert that a rule is not selected, which no case scores
	 * @throws NullPointerException     if any argument or element is null
	 * @throws IllegalArgumentException if {@code cases} is empty, two cases name the same scenario, or two known gaps
	 *                                  name the same expectation
	 */
	RecallCases
	{
		cases = List.copyOf(cases);
		knownGaps = List.copyOf(knownGaps);
		negativeScenarios = List.copyOf(negativeScenarios);
		requireThat(cases, "cases").isNotEmpty();
		List<Path> scenarios = cases.stream().map(RecallCase::scenario).toList();
		requireThat(scenarios, "caseScenarios").doesNotContainDuplicates();
		List<Expectation> gaps = knownGaps.stream().map(KnownGap::expectation).toList();
		requireThat(gaps, "knownGaps").doesNotContainDuplicates();
	}

	/**
	 * Parses the contents of a case file.
	 *
	 * @param json the file's content: one object with the fields {@code format_version}, {@code cases},
	 *             {@code known_gaps} and {@code negative_scenarios}
	 * @return the contents
	 * @throws NullPointerException                if {@code json} is null
	 * @throws IllegalArgumentException            if an object has a missing or unknown field, a field has another type
	 *                                             than the format gives it, the version is not the one that this method
	 *                                             reads, or the values break a rule of this record or of its nested
	 *                                             records
	 * @throws tools.jackson.core.JacksonException if {@code json} is not one JSON value or an object repeats a field
	 */
	static RecallCases parse(String json)
	{
		requireThat(json, "json").isNotNull();
		JsonNode root = MAPPER.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
			DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readValue(json);
		requireFields(root, Set.of("format_version", "cases", "known_gaps", "negative_scenarios"));
		JsonNode version = root.get("format_version");
		if (!version.isInt() || version.intValue() != FORMAT_VERSION)
			throw new IllegalArgumentException("format_version must be " + FORMAT_VERSION + ", but it is " + version);

		List<RecallCase> cases = objects(root, "cases", Set.of("scenario", "rules", "kinds")).stream().
			map(node -> new RecallCase(Path.of(text(node, "scenario")), texts(node, "rules"), texts(node, "kinds"))).
			toList();
		List<KnownGap> knownGaps = objects(root, "known_gaps", Set.of("scenario", "rule", "reason")).stream().
			map(node -> new KnownGap(Path.of(text(node, "scenario")), text(node, "rule"), text(node, "reason"))).toList();
		List<NegativeScenario> negativeScenarios = objects(root, "negative_scenarios", Set.of("scenario", "rules")).
			stream().map(node -> new NegativeScenario(Path.of(text(node, "scenario")), texts(node, "rules"))).toList();
		return new RecallCases(cases, knownGaps, negativeScenarios);
	}

	/**
	 * Checks that a node is an object with exactly the given fields.
	 *
	 * @param node   the node, or {@code null} if the file holds no value
	 * @param fields the fields' names
	 * @throws IllegalArgumentException if {@code node} is not an object or its field names differ from {@code fields}
	 */
	private static void requireFields(JsonNode node, Set<String> fields)
	{
		if (node == null || !node.isObject() || !new HashSet<>(node.propertyNames()).equals(fields))
			throw new IllegalArgumentException("Expected an object with exactly the fields " + fields + ", but got " + node);
	}

	/**
	 * Returns the objects of an array field.
	 *
	 * @param parent the object that holds the array
	 * @param name   the array's field name
	 * @param fields the field names of each object
	 * @return the objects, in file order
	 * @throws IllegalArgumentException if the field is not an array of objects with exactly {@code fields}
	 */
	private static List<JsonNode> objects(JsonNode parent, String name, Set<String> fields)
	{
		List<JsonNode> result = elements(parent, name);
		for (JsonNode element : result)
			requireFields(element, fields);
		return result;
	}

	/**
	 * Returns the elements of an array field.
	 *
	 * @param parent the object that holds the array
	 * @param name   the array's field name
	 * @return the elements, in file order
	 * @throws IllegalArgumentException if the field is not an array
	 */
	private static List<JsonNode> elements(JsonNode parent, String name)
	{
		JsonNode array = parent.get(name);
		if (!array.isArray())
			throw new IllegalArgumentException(name + " must be an array, but it is " + array);
		List<JsonNode> result = new ArrayList<>();
		for (JsonNode element : array)
			result.add(element);
		return result;
	}

	/**
	 * Returns the strings of an array field.
	 *
	 * @param parent the object that holds the array
	 * @param name   the array's field name
	 * @return the strings, in file order
	 * @throws IllegalArgumentException if the field is not an array of strings
	 */
	private static List<String> texts(JsonNode parent, String name)
	{
		List<String> result = new ArrayList<>();
		for (JsonNode element : elements(parent, name))
		{
			if (!element.isString())
				throw new IllegalArgumentException(name + " must hold only strings, but it holds " + element);
			result.add(element.stringValue());
		}
		return result;
	}

	/**
	 * Returns a string field.
	 *
	 * @param parent the object that holds the field
	 * @param name   the field's name
	 * @return the string
	 * @throws IllegalArgumentException if the field is not a string
	 */
	private static String text(JsonNode parent, String name)
	{
		JsonNode value = parent.get(name);
		if (!value.isString())
			throw new IllegalArgumentException(name + " must be a string, but it is " + value);
		return value.stringValue();
	}

	/**
	 * A rule that a scenario names.
	 *
	 * @param scenario the scenario
	 * @param rule     the rule
	 */
	record Expectation(Path scenario, String rule)
	{
		/**
		 * Creates an expectation.
		 *
		 * @param scenario the scenario
		 * @param rule     the rule
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code rule} does not start with {@code rules/}
		 */
		Expectation
		{
			requireThat(scenario, "scenario").isNotNull();
			requireThat(rule, "rule").startsWith("rules/");
		}

		@Override
		public String toString()
		{
			return scenario + ": " + rule;
		}
	}

	/**
	 * A recall case: the rules that a scenario expects the agent to select, and the kinds of next action that the
	 * scenario's situation presents.
	 *
	 * @param scenario the scenario
	 * @param rules    the expected rules
	 * @param kinds    the kinds of next action, each a kind that {@link RuleRoutingText#kinds()} returns; empty if the
	 *                 scenario presents only a reply or a conversation state
	 */
	record RecallCase(Path scenario, List<String> rules, List<String> kinds)
	{
		/**
		 * Creates a recall case.
		 *
		 * @param scenario the scenario
		 * @param rules    the expected rules
		 * @param kinds    the kinds of next action; empty if the scenario presents only a reply or a conversation state
		 * @throws NullPointerException     if any argument or element is null
		 * @throws IllegalArgumentException if {@code rules} is empty or a rule does not start with {@code rules/}
		 */
		RecallCase
		{
			requireThat(scenario, "scenario").isNotNull();
			rules = List.copyOf(rules);
			kinds = List.copyOf(kinds);
			requireThat(rules, "rules").isNotEmpty();
			for (String rule : rules)
				requireThat(rule, "rule").startsWith("rules/");
		}
	}

	/**
	 * An expectation that no route reaches and that does not fail the test.
	 *
	 * @param scenario the scenario
	 * @param rule     the rule that the routing does not reach
	 * @param reason   why the routing does not reach it
	 */
	record KnownGap(Path scenario, String rule, String reason)
	{
		/**
		 * Creates a known gap.
		 *
		 * @param scenario the scenario
		 * @param rule     the rule that the routing does not reach
		 * @param reason   why the routing does not reach it
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code rule} does not start with {@code rules/} or {@code reason} is blank
		 */
		KnownGap
		{
			requireThat(scenario, "scenario").isNotNull();
			requireThat(rule, "rule").startsWith("rules/");
			requireThat(reason, "reason").isNotBlank();
		}

		/**
		 * Returns the expectation that the routing does not reach.
		 *
		 * @return the expectation
		 */
		Expectation expectation()
		{
			return new Expectation(scenario, rule);
		}
	}

	/**
	 * A scenario that asserts that a rule is not selected.
	 *
	 * @param scenario the scenario
	 * @param rules    the rules that the scenario asserts are not selected
	 */
	record NegativeScenario(Path scenario, List<String> rules)
	{
		/**
		 * Creates a negative scenario.
		 *
		 * @param scenario the scenario
		 * @param rules    the rules that the scenario asserts are not selected
		 * @throws NullPointerException     if any argument or element is null
		 * @throws IllegalArgumentException if {@code rules} is empty
		 */
		NegativeScenario
		{
			requireThat(scenario, "scenario").isNotNull();
			rules = List.copyOf(rules);
			requireThat(rules, "rules").isNotEmpty();
		}
	}
}
