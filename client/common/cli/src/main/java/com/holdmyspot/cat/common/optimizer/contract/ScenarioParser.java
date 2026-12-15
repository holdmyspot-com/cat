package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Identifier;
import com.holdmyspot.cat.common.StubDirectory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses the content of a {@code scenario.md}.
 * <p>
 * Headings inside fenced code blocks belong to the text around them. Every problem names its line.
 */
public final class ScenarioParser
{
	private static final String VARIABLES = "Variables";
	private static final String SCENARIO = "Scenario";
	private static final String ENVIRONMENT = "Environment";
	private static final String STUB_DIRECTORY = "stub_directory";
	private static final String EXPECTED_BEHAVIOR = "Expected Behavior";
	private static final String ASSERTIONS = "Assertions";
	private static final String DESIGN_GOALS = "Design Goals";
	/**
	 * The level-2 sections that a scenario may have.
	 */
	private static final Set<String> SECTIONS = Set.of(DESIGN_GOALS, VARIABLES, SCENARIO, ENVIRONMENT,
		EXPECTED_BEHAVIOR, ASSERTIONS);
	private static final String KIND = "kind";
	private static final String TOOL = "tool";
	private static final String ON_TOOL_FAILURE = "on_tool_failure";
	private static final String DESCRIPTION = "description";
	private static final String EVALUATOR_REASON = "evaluator_reason";
	private static final String EARLIER_REASON = "judge_reason";
	private static final String EVIDENCE_SCOPE = "evidence_scope";
	private static final String TIME_LIMIT_SECONDS = "time_limit_seconds";
	/**
	 * Matches a positive whole number of seconds without leading zeros.
	 */
	private static final Pattern WHOLE_SECONDS = Pattern.compile("[1-9][0-9]{0,9}");
	/**
	 * Matches a key-value pair {@code - **key**: value}, capturing the key and the value's first line.
	 */
	private static final Pattern ITEM = Pattern.compile("- \\*\\*([^*]+)\\*\\*:(.*)");
	/**
	 * Matches the indentation of a line that continues a pair's value: a tab or two spaces.
	 */
	private static final Pattern INDENT = Pattern.compile("^(?:\t|  )");
	/**
	 * Matches the opening of a fenced code block, capturing its fence.
	 */
	private static final Pattern FENCE = Pattern.compile("(`{3,}|~{3,}).*");
	/**
	 * The text that starts each problem's message, such as the file's path and a colon, or an empty string.
	 */
	private final String location;
	private final List<String> lines;
	/**
	 * Indicates whether each line is part of a fenced code block, including its fences.
	 */
	private final boolean[] fenced;

	/**
	 * A level-2 section.
	 *
	 * @param heading the index of its heading line
	 * @param end     the index of the line after its last line
	 */
	private record Section(int heading, int end)
	{
	}

	/**
	 * A key-value pair.
	 *
	 * @param key   the key
	 * @param line  the index of the line that holds the key
	 * @param end   the index of the line after its value
	 * @param value the value, with the indentation of its continuation lines removed, stripped
	 */
	private record Pair(String key, int line, int end, String value)
	{
	}

	/**
	 * Creates a parser.
	 *
	 * @param location the text that starts each problem's message, such as the file's path and a colon, or an empty
	 *                 string
	 * @param content  the content of a {@code scenario.md}
	 */
	ScenarioParser(String location, String content)
	{
		this.location = location;
		List<String> split = new ArrayList<>();
		for (String line : content.split("\n", -1))
		{
			if (line.endsWith("\r"))
				line = line.substring(0, line.length() - 1);
			split.add(line);
		}
		this.lines = split;
		this.fenced = fenced(split);
	}

	/**
	 * Marks the lines of fenced code blocks.
	 *
	 * @param lines the lines
	 * @return whether each line is part of a fenced code block, including its fences
	 */
	private static boolean[] fenced(List<String> lines)
	{
		boolean[] fenced = new boolean[lines.size()];
		String fence = null;
		for (int i = 0; i < lines.size(); ++i)
		{
			String line = lines.get(i).strip();
			if (fence == null)
			{
				Matcher opening = FENCE.matcher(line);
				if (opening.matches())
				{
					fence = opening.group(1);
					fenced[i] = true;
				}
			}
			else
			{
				fenced[i] = true;
				char marker = fence.charAt(0);
				if (line.length() >= fence.length() && line.chars().allMatch(character -> character == marker))
					fence = null;
			}
		}
		return fenced;
	}

	/**
	 * Parses scenario text from a trusted stored contract, skipping the retired {@code ### expected_outcome}
	 * subsection. Authored scenarios use {@link Scenario#parse(String)}.
	 *
	 * @param location the prefix for diagnostics, or an empty string
	 * @param content the recorded scenario text
	 * @return the scenario with its declared assertions
	 * @throws NullPointerException if either argument is null
	 * @throws ScenarioFormatException if the remaining content does not follow the scenario format
	 */
	public static Scenario parseRecorded(String location, String content) throws ScenarioFormatException
	{
		requireThat(location, "location").isNotNull();
		requireThat(content, "content").isNotNull();
		return new ScenarioParser(location, content).parse(true);
	}

	/**
	 * Removes the retired assertion subsection from a saved scenario for delivery. Other text, including fenced
	 * examples, keeps its original formatting.
	 *
	 * @param content the saved scenario
	 * @return the scenario text that delivery writes
	 * @throws NullPointerException if {@code content} is null
	 * @throws IllegalArgumentException if the saved scenario contains the retired heading and has invalid sections
	 */
	public static String withoutRetiredAssertion(String content)
	{
		requireThat(content, "content").isNotNull();
		if (!content.contains(TestCase.EXPECTED_OUTCOME))
			return content;
		ScenarioParser parser = new ScenarioParser("", content);
		Section assertions;
		try
		{
			assertions = parser.sections().get(ASSERTIONS);
		}
		catch (ScenarioFormatException e)
		{
			throw new IllegalArgumentException("Invalid saved scenario", e);
		}
		if (assertions == null)
			return content;
		List<Integer> headings = parser.subsections(assertions);
		List<String> original = new ArrayList<>(List.of(content.split("\n", -1)));
		for (int k = headings.size() - 1; k >= 0; --k)
		{
			int heading = headings.get(k);
			if (!parser.assertionId(heading).equals(TestCase.EXPECTED_OUTCOME))
				continue;
			int end = end(headings, k, assertions);
			if (end == parser.lines.size() && parser.lines.getLast().isEmpty())
				--end;
			original.subList(heading, end).clear();
		}
		return String.join("\n", original);
	}

	/**
	 * Parses an authored scenario.
	 *
	 * @return the scenario
	 * @throws ScenarioFormatException if the content does not follow the scenario format
	 */
	Scenario parse() throws ScenarioFormatException
	{
		return parse(false);
	}

	/**
	 * Parses the scenario using the caller's choice for the retired subsection.
	 *
	 * @param recorded whether the scenario is from a trusted stored contract
	 * @return the scenario
	 * @throws ScenarioFormatException if the content does not follow the scenario format
	 */
	private Scenario parse(boolean recorded) throws ScenarioFormatException
	{
		Map<String, Section> sections = sections();
		for (String name : List.of(VARIABLES, SCENARIO, ASSERTIONS))
		{
			if (!sections.containsKey(name))
				throw new ScenarioFormatException(location + "The scenario has no ## " + name + " section");
		}
		List<VariableDeclaration> variables = variables(sections.get(VARIABLES));
		Set<String> names = new HashSet<>();
		for (VariableDeclaration variable : variables)
			names.add(variable.name());
		requireDeclared(sections.get(SCENARIO), names);
		Section expectedSection = sections.get(EXPECTED_BEHAVIOR);
		if (expectedSection != null)
			requireDeclared(expectedSection, names);
		List<String> turns = turns(sections.get(SCENARIO));
		Optional<ExpectedBehavior> expectedBehavior = Optional.empty();
		if (expectedSection != null)
			expectedBehavior = Optional.of(expectedBehavior(expectedSection));
		Optional<String> stubDirectory = Optional.empty();
		Section environmentSection = sections.get(ENVIRONMENT);
		if (environmentSection != null)
			stubDirectory = Optional.of(stubDirectory(environmentSection));
		List<Assertion> assertions = assertions(sections.get(ASSERTIONS), names, recorded);
		try
		{
			return new Scenario(variables, turns, expectedBehavior, assertions, stubDirectory);
		}
		catch (IllegalArgumentException e)
		{
			// Every rule of the constructor is checked above with its line
			throw new AssertionError("A checked scenario was refused", e);
		}
	}

	/**
	 * Returns the parts of the content that a scenario does not describe: the text before the first section, such as
	 * the title, and the {@code ## Design Goals} section. Each part ends with one blank line.
	 *
	 * @return the parts, in that order, or an empty string if the content has neither
	 * @throws ScenarioFormatException if a section is unknown or repeated, or a title follows a section
	 */
	String titleAndDesignGoals() throws ScenarioFormatException
	{
		Map<String, Section> sections = sections();
		int firstHeading = lines.size();
		if (!sections.isEmpty())
			firstHeading = sections.values().iterator().next().heading();
		StringBuilder kept = new StringBuilder(256);
		appendLines(kept, 0, firstHeading);
		Section designGoals = sections.get(DESIGN_GOALS);
		if (designGoals != null)
			appendLines(kept, designGoals.heading(), designGoals.end());
		return kept.toString();
	}

	/**
	 * Appends a range of lines without its trailing blank lines, followed by one blank line, unless the range holds only
	 * blank lines.
	 *
	 * @param out   the text to append to
	 * @param start the index of the first line
	 * @param end   the index of the line after the last line
	 */
	private void appendLines(StringBuilder out, int start, int end)
	{
		int last = end;
		while (last > start && lines.get(last - 1).isBlank())
			--last;
		if (last == start)
			return;
		for (int i = start; i < last; ++i)
			out.append(lines.get(i)).append('\n');
		out.append('\n');
	}

	/**
	 * Splits the content into its level-2 sections.
	 *
	 * @return the sections, by name
	 * @throws ScenarioFormatException if a section is unknown or repeated, or a title follows a section
	 */
	private Map<String, Section> sections() throws ScenarioFormatException
	{
		Map<String, Section> sections = new LinkedHashMap<>();
		String current = null;
		int heading = -1;
		for (int i = 0; i < lines.size(); ++i)
		{
			if (fenced[i])
				continue;
			String line = lines.get(i);
			if (line.startsWith("## "))
			{
				String name = line.substring("## ".length()).strip();
				if (!SECTIONS.contains(name))
				{
					throw error(i, "the section ## " + name + " is not part of the scenario format. Sections: ## Design " +
						"Goals, ## Variables, ## Scenario, ## Environment, ## Expected Behavior and ## Assertions");
				}
				if (sections.containsKey(name) || name.equals(current))
					throw error(i, "the section ## " + name + " appears twice");
				if (current != null)
					sections.put(current, new Section(heading, i));
				current = name;
				heading = i;
			}
			else if (line.startsWith("# ") && current != null)
				throw error(i, "the title must come before the first section");
		}
		if (current != null)
			sections.put(current, new Section(heading, lines.size()));
		return sections;
	}

	/**
	 * Parses the variables.
	 *
	 * @param section the {@code ## Variables} section
	 * @return the declared variables, in order
	 * @throws ScenarioFormatException if the section holds prose or declares no valid variable
	 */
	private List<VariableDeclaration> variables(Section section) throws ScenarioFormatException
	{
		List<Pair> pairs = pairs(section.heading() + 1, section.end(), "the ## Variables section holds only " +
			"key-value pairs, such as - **notes**: The release-notes file name");
		if (pairs.isEmpty())
		{
			throw error(section.heading(), "the ## Variables section declares no variable, so the prompt test has no " +
				"test cases to vary");
		}
		List<VariableDeclaration> variables = new ArrayList<>();
		for (Pair pair : pairs)
		{
			String name = pair.key();
			if (!Identifier.SNAKE_CASE.matcher(name).matches())
				throw error(pair.line(), "the variable name '" + name + "' must be lowercase words joined by underscores");
			if (name.equals(TestCase.EXPECTED_OUTCOME))
			{
				throw error(pair.line(), "the variable name " + TestCase.EXPECTED_OUTCOME + " is reserved for the test " +
					"case's expected outcome");
			}
			if (pair.value().isEmpty())
				throw error(pair.line(), "the variable " + name + " has no description");
			variables.add(new VariableDeclaration(name, pair.value()));
		}
		return variables;
	}

	/**
	 * Reads the key-value pairs of a range of lines. Each pair is an item {@code - **key**: value} whose value continues
	 * on the following blank lines and lines indented by a tab or two spaces.
	 *
	 * @param start the index of the first line
	 * @param end   the index of the line after the last
	 * @param prose the problem to report for a line that is neither a pair nor part of one's value
	 * @return the pairs, in order
	 * @throws ScenarioFormatException if a line is neither a pair nor part of one's value, or a key appears twice
	 */
	private List<Pair> pairs(int start, int end, String prose) throws ScenarioFormatException
	{
		List<Pair> pairs = new ArrayList<>();
		Set<String> keys = new HashSet<>();
		String key = null;
		int keyLine = -1;
		List<String> value = new ArrayList<>();
		for (int i = start; i < end; ++i)
		{
			String line = lines.get(i);
			Matcher item = ITEM.matcher(line);
			if (item.matches())
			{
				if (key != null)
					pairs.add(new Pair(key, keyLine, i, String.join("\n", value).strip()));
				key = item.group(1);
				if (!keys.add(key))
					throw error(i, "the key " + key + " appears twice");
				keyLine = i;
				value.clear();
				value.add(item.group(2));
			}
			else if (line.isBlank())
				value.add("");
			else
			{
				Matcher indent = INDENT.matcher(line);
				if (key == null || !indent.lookingAt())
					throw error(i, prose);
				value.add(line.substring(indent.end()));
			}
		}
		if (key != null)
			pairs.add(new Pair(key, keyLine, end, String.join("\n", value).strip()));
		return pairs;
	}

	/**
	 * Rejects a key that a block does not define.
	 *
	 * @param pairs   the block's pairs
	 * @param defined the keys that the block defines
	 * @param names   the defined keys, as the problem lists them
	 * @throws ScenarioFormatException if a pair's key is not defined
	 */
	private void requireKeys(List<Pair> pairs, Set<String> defined, String names) throws ScenarioFormatException
	{
		for (Pair pair : pairs)
		{
			if (!defined.contains(pair.key()))
				throw error(pair.line(), "the key " + pair.key() + " is not defined here. Keys: " + names);
		}
	}

	/**
	 * Finds a pair by its key.
	 *
	 * @param pairs the pairs
	 * @param key   the key
	 * @return the pair with that key, or {@code null} if no pair has it
	 */
	private static Pair find(List<Pair> pairs, String key)
	{
		for (Pair pair : pairs)
		{
			if (pair.key().equals(key))
				return pair;
		}
		return null;
	}

	/**
	 * Rejects a placeholder for an undeclared variable in a section.
	 *
	 * @param section the section
	 * @param names   the declared variable names
	 * @throws ScenarioFormatException if a line of the section has such a placeholder
	 */
	private void requireDeclared(Section section, Set<String> names) throws ScenarioFormatException
	{
		for (int i = section.heading() + 1; i < section.end(); ++i)
		{
			String undeclared = Scenario.undeclared(names, lines.get(i));
			if (undeclared != null)
			{
				throw error(i, "the placeholder {{" + undeclared + "}} names no declared variable. Declared " +
					"variables: " + names);
			}
		}
	}

	/**
	 * Parses the turns.
	 *
	 * @param section the {@code ## Scenario} section
	 * @return the turns, in order
	 * @throws ScenarioFormatException if the section has no turn, a turn is empty, or the turn subsections are not
	 *                                 numbered from 1 in order
	 */
	private List<String> turns(Section section) throws ScenarioFormatException
	{
		List<Integer> headings = subsections(section);
		if (headings.isEmpty())
		{
			String turn = turn(section.heading() + 1, section.end(), "the ## Scenario section");
			if (turn.isEmpty())
				throw error(section.heading(), "the ## Scenario section has no turn");
			return List.of(turn);
		}
		requireBlank(section.heading() + 1, headings.getFirst(), "text comes before the first turn; put it in a turn");
		List<String> turns = new ArrayList<>();
		for (int k = 0; k < headings.size(); ++k)
		{
			int heading = headings.get(k);
			String title = lines.get(heading).substring("### ".length()).strip();
			String expected = "Turn " + (k + 1);
			if (!title.equals(expected))
			{
				throw error(heading, "the subsection ### " + title + " must be ### " + expected + ": turns are " +
					"numbered from 1 in order");
			}
			String turn = turn(heading + 1, end(headings, k, section), "### " + expected);
			if (turn.isEmpty())
				throw error(heading, expected + " is empty");
			turns.add(turn);
		}
		return turns;
	}

	/**
	 * Parses one turn, written as prose or as a {@code description} pair.
	 *
	 * @param start the index of the first line
	 * @param end   the index of the line after the last
	 * @param block the section or subsection that holds the turn, as the problem names it
	 * @return the turn, or an empty string if every line is blank
	 * @throws ScenarioFormatException if the turn mixes prose with pairs, has a key other than {@code description}, or
	 *                                 its {@code description} has no value
	 */
	private String turn(int start, int end, String block) throws ScenarioFormatException
	{
		int first = start;
		while (first < end && lines.get(first).isBlank())
			++first;
		if (first == end)
			return "";
		String mixed = block + " mixes prose with key-value pairs; write the turn either as prose or as " +
			"- **description**: followed by the turn";
		if (fenced[first] || !ITEM.matcher(lines.get(first)).matches())
		{
			for (int i = first; i < end; ++i)
			{
				if (!fenced[i] && ITEM.matcher(lines.get(i)).matches())
					throw error(i, mixed);
			}
			return text(start, end);
		}
		List<Pair> pairs = pairs(start, end, mixed);
		requireKeys(pairs, Set.of(DESCRIPTION), DESCRIPTION);
		Pair description = pairs.getFirst();
		if (description.value().isEmpty())
			throw error(description.line(), "the key description has no value; write the turn after it");
		return description.value();
	}

	/**
	 * Parses the stub directory of the environment.
	 *
	 * @param section the {@code ## Environment} section
	 * @return the stub directory
	 * @throws ScenarioFormatException if the section holds prose or a key other than {@code stub_directory}, lacks
	 *                                 it, has an empty value, or has a value that is not a relative path of
	 *                                 directory names written with {@code /}
	 */
	private String stubDirectory(Section section) throws ScenarioFormatException
	{
		List<Pair> pairs = pairs(section.heading() + 1, section.end(), "the ## Environment section holds only " +
			"key-value pairs, such as - **stub_directory**: .stubs/bin");
		requireKeys(pairs, Set.of(STUB_DIRECTORY), STUB_DIRECTORY);

		Pair stubDirectory = find(pairs, STUB_DIRECTORY);
		if (stubDirectory == null)
		{
			throw error(section.heading(), "the ## Environment section has no stub_directory; add " +
				"- **stub_directory**: followed by a directory of the workspace that holds the stub programs");
		}
		if (stubDirectory.value().isEmpty())
			throw error(stubDirectory.line(), "the key stub_directory has no value");
		String problem = StubDirectory.problem(stubDirectory.value());
		if (problem != null)
		{
			throw error(stubDirectory.line(), "the key stub_directory " + stubDirectory.value() + " is invalid: " +
				problem);
		}
		return stubDirectory.value();
	}

	/**
	 * Parses the expected behavior.
	 *
	 * @param section the {@code ## Expected Behavior} section
	 * @return the expected behavior
	 * @throws ScenarioFormatException if the section holds prose or a key other than {@code description} and
	 *                                 {@code time_limit_seconds}, lacks {@code description}, has an empty
	 *                                 {@code description}, or has a time limit that is not a positive whole number of
	 *                                 seconds. A section without {@code time_limit_seconds} gets
	 *                                 {@link ExpectedBehavior#DEFAULT_TIME_LIMIT}.
	 */
	private ExpectedBehavior expectedBehavior(Section section) throws ScenarioFormatException
	{
		List<Pair> pairs = pairs(section.heading() + 1, section.end(), "the ## Expected Behavior section holds only " +
			"key-value pairs, such as - **description**: The agent answers with the release date");
		requireKeys(pairs, Set.of(DESCRIPTION, TIME_LIMIT_SECONDS), "description and time_limit_seconds");

		Pair description = find(pairs, DESCRIPTION);
		if (description == null)
		{
			throw error(section.heading(), "the ## Expected Behavior section has no description; add " +
				"- **description**: followed by what a compliant agent does");
		}
		if (description.value().isEmpty())
			throw error(description.line(), "the key description has no value");

		Pair timeLimit = find(pairs, TIME_LIMIT_SECONDS);
		if (timeLimit == null)
			return new ExpectedBehavior(description.value());
		if (!WHOLE_SECONDS.matcher(timeLimit.value()).matches())
		{
			long defaultSeconds = ExpectedBehavior.DEFAULT_TIME_LIMIT.toSeconds();
			throw error(timeLimit.line(), "the time_limit_seconds " + timeLimit.value() + " must be a positive whole " +
				"number of seconds, such as 120. Omit the key to use the default of " + defaultSeconds + " seconds");
		}
		return new ExpectedBehavior(description.value(), Duration.ofSeconds(Long.parseLong(timeLimit.value())));
	}

	/**
	 * Parses the declared assertions.
	 *
	 * @param section the {@code ## Assertions} section
	 * @param names the declared variable names
	 * @param recorded whether to skip a retired assertion from a trusted stored contract
	 * @return the declared assertions, in order
	 * @throws ScenarioFormatException if an assertion is malformed, an authored scenario uses the retired subsection,
	 *                                 or the section declares no assertion
	 */
	private List<Assertion> assertions(Section section, Set<String> names, boolean recorded)
		throws ScenarioFormatException
	{
		List<Integer> headings = subsections(section);
		int first;
		if (headings.isEmpty())
			first = section.end();
		else
			first = headings.getFirst();
		requireBlank(section.heading() + 1, first, "text comes before the first assertion; put it in an assertion " +
			"subsection, such as ### answer_given");
		List<Assertion> assertions = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (int k = 0; k < headings.size(); ++k)
		{
			int heading = headings.get(k);
			String id = assertionId(heading);
			if (id.equals(TestCase.EXPECTED_OUTCOME))
			{
				if (!recorded)
				{
					throw error(heading, "the assertion " + TestCase.EXPECTED_OUTCOME + " was removed. Give its " +
						"tool to an assertion of this test that names a requirement");
				}
				continue;
			}
			if (!Identifier.SNAKE_CASE.matcher(id).matches())
				throw error(heading, "the assertion id '" + id + "' must be lowercase words joined by underscores");
			if (!ids.add(id))
				throw error(heading, "the assertion " + id + " is declared twice");
			int end = end(headings, k, section);
			requireDeclared(new Section(heading, end), names);
			assertions.add(assertion(id, heading, end));
		}
		if (assertions.isEmpty())
			throw error(section.heading(), "the ## Assertions section has no assertion that checks a requirement");
		return assertions;
	}

	/**
	 * Parses one assertion's pairs.
	 *
	 * @param id      the assertion's identifier
	 * @param heading the index of its heading line
	 * @param end     the index of the line after its last line
	 * @return the assertion
	 * @throws ScenarioFormatException if the assertion holds prose or an undefined key, lacks its {@code kind} or
	 *                                 {@code description}, has an {@code on_tool_failure} without a {@code tool}, has
	 *                                 an {@code evidence_scope} that its tool decides or that is {@code response} for
	 *                                 a tool that examines more than the replies, or holds an invalid value
	 */
	private Assertion assertion(String id, int heading, int end) throws ScenarioFormatException
	{
		List<Pair> pairs = pairs(heading + 1, end, "the assertion " + id + " holds only key-value pairs, such as " +
			"- **kind**: effect");
		requireKeys(pairs, Set.of(KIND, TOOL, ON_TOOL_FAILURE, DESCRIPTION, EVALUATOR_REASON, EARLIER_REASON,
			EVIDENCE_SCOPE), "kind, tool, on_tool_failure, description, and evidence_scope and evaluator_reason when " +
			"the evaluator decides it");

		Pair kindPair = find(pairs, KIND);
		if (kindPair == null)
		{
			throw error(heading, "the assertion " + id + " has no kind; add - **kind**: effect or " +
				"- **kind**: guard");
		}
		AssertionKind kind = switch (kindPair.value())
		{
			case "effect" -> AssertionKind.EFFECT;
			case "guard" -> AssertionKind.GUARD;
			default -> throw error(kindPair.line(), "the kind " + kindPair.value() + " must be effect or guard");
		};

		String tool = null;
		Pair toolPair = find(pairs, TOOL);
		if (toolPair != null)
			tool = tool(toolPair);

		OnToolFailure onToolFailure = OnToolFailure.FAIL;
		Pair onToolFailurePair = find(pairs, ON_TOOL_FAILURE);
		if (onToolFailurePair != null)
		{
			if (toolPair == null)
			{
				throw error(onToolFailurePair.line(), "the key on_tool_failure needs a tool whose failure it handles; " +
					"add - **tool**: or remove it");
			}
			onToolFailure = onToolFailure(onToolFailurePair);
		}

		Pair description = find(pairs, DESCRIPTION);
		if (description == null)
			throw error(heading, "the assertion " + id + " has no description; add - **description**: followed by it");
		if (description.value().isEmpty())
			throw error(description.line(), "the key description has no value");
		Pair reason = reason(pairs);
		if (reason != null && reason.value().isBlank())
			throw error(reason.line(), "the key " + reason.key() + " has no value");
		if (tool != null && onToolFailure != OnToolFailure.EVALUATOR && reason != null)
		{
			throw error(reason.line(), reason.key() + " is only needed when the evaluator decides the assertion");
		}
		String evaluatorReason = null;
		if (reason != null)
			evaluatorReason = reason.value();
		EvidenceScope evidenceScope = evidenceScope(find(pairs, EVIDENCE_SCOPE), id, tool, onToolFailure);
		return new Assertion(id, kind, tool, onToolFailure, description.value(), evaluatorReason, evidenceScope);
	}

	/**
	 * Finds an assertion's reason, which an earlier version stored as {@code judge_reason}.
	 *
	 * @param pairs the assertion's pairs
	 * @return the pair that holds the reason, or {@code null} if the assertion has none
	 * @throws ScenarioFormatException if the assertion holds the reason under both names with different values
	 */
	private Pair reason(List<Pair> pairs) throws ScenarioFormatException
	{
		Pair current = find(pairs, EVALUATOR_REASON);
		Pair earlier = find(pairs, EARLIER_REASON);
		if (current == null)
			return earlier;
		if (earlier != null && !earlier.value().equals(current.value()))
		{
			throw error(earlier.line(), "the keys " + EARLIER_REASON + " and " + EVALUATOR_REASON +
				" hold different reasons; remove " + EARLIER_REASON);
		}
		return current;
	}

	/**
	 * Parses an assertion's {@code evidence_scope}.
	 *
	 * @param pair          the {@code evidence_scope} pair, or {@code null} if the assertion has none
	 * @param id            the assertion's identifier
	 * @param tool          the assertion's built-in tool, or {@code null} if the evaluator decides it
	 * @param onToolFailure what a failure of {@code tool} means
	 * @return the scope, or {@code null} if the assertion declares none
	 * @throws ScenarioFormatException if the assertion's tool decides it, the value is neither {@code response} nor
	 *                                 {@code actions}, or it is {@code response} for a tool that examines more than
	 *                                 the replies
	 */
	private EvidenceScope evidenceScope(Pair pair, String id, String tool, OnToolFailure onToolFailure)
		throws ScenarioFormatException
	{
		if (pair == null)
			return null;
		if (tool != null && onToolFailure != OnToolFailure.EVALUATOR)
		{
			throw error(pair.line(), "the assertion " + id + " is decided by its tool, so no evaluator reads evidence " +
				"for it and it has no evidence_scope; remove the key");
		}
		EvidenceScope scope = switch (pair.value())
		{
			case "response" -> EvidenceScope.RESPONSE;
			case "actions" -> EvidenceScope.ACTIONS;
			default -> throw error(pair.line(), "the evidence_scope " + pair.value() + " must be response or actions");
		};
		if (scope == EvidenceScope.RESPONSE && tool != null && !BuiltInTool.parse(tool).examinesOnlyReplies())
		{
			String name = tool.split(" ", 2)[0];
			throw error(pair.line(), "the evidence_scope response reads only the replies, but the tool " + name +
				" examines more than the replies; use actions");
		}
		return scope;
	}

	/**
	 * Parses an {@code on_tool_failure}.
	 *
	 * @param pair the {@code on_tool_failure} pair
	 * @return what a failure of the tool means
	 * @throws ScenarioFormatException if the value is neither {@code fail} nor {@code evaluator}, which an earlier
	 *                                 version stored as {@code judge}
	 */
	private OnToolFailure onToolFailure(Pair pair) throws ScenarioFormatException
	{
		return switch (pair.value())
		{
			case "fail" -> OnToolFailure.FAIL;
			case "evaluator", "judge" -> OnToolFailure.EVALUATOR;
			default -> throw error(pair.line(), "the on_tool_failure " + pair.value() +
				" must be fail or evaluator");
		};
	}

	/**
	 * Parses an assertion's {@code tool}, written as one code span.
	 *
	 * @param pair the {@code tool} pair
	 * @return the built-in tool and its arguments
	 * @throws ScenarioFormatException if the value is empty, is not one code span, or names no built-in tool or gives
	 *                                 it unsuitable arguments
	 */
	private String tool(Pair pair) throws ScenarioFormatException
	{
		if (pair.value().isEmpty())
			throw error(pair.line(), "the key tool names no built-in tool");
		String tool;
		try
		{
			tool = CodeSpan.parse(pair.value());
		}
		catch (IllegalArgumentException _)
		{
			throw error(pair.line(), "the tool must be one code span, such as `read-in-full docs/{{notes}}`");
		}
		try
		{
			BuiltInTool.parse(tool);
		}
		catch (IllegalArgumentException e)
		{
			throw error(pair.line(), "the tool " + e.getMessage());
		}
		return tool;
	}

	/**
	 * Reads an assertion id from its level-3 heading.
	 *
	 * @param heading the index of the heading
	 * @return the id without surrounding whitespace
	 */
	private String assertionId(int heading)
	{
		return lines.get(heading).substring("### ".length()).strip();
	}

	/**
	 * Returns the level-3 headings of a section.
	 *
	 * @param section the section
	 * @return the indexes of its {@code ###} heading lines, in order
	 */
	private List<Integer> subsections(Section section)
	{
		List<Integer> headings = new ArrayList<>();
		for (int i = section.heading() + 1; i < section.end(); ++i)
		{
			if (!fenced[i] && lines.get(i).startsWith("### "))
				headings.add(i);
		}
		return headings;
	}

	/**
	 * Returns the index of the line after a subsection.
	 *
	 * @param headings the indexes of the section's subsection headings
	 * @param position the subsection's position
	 * @param section  the section
	 * @return the next subsection's heading, or the section's end
	 */
	private static int end(List<Integer> headings, int position, Section section)
	{
		if (position + 1 < headings.size())
			return headings.get(position + 1);
		return section.end();
	}

	/**
	 * Rejects text in a range of lines.
	 *
	 * @param start   the index of the first line
	 * @param end     the index of the line after the last
	 * @param problem the problem to report
	 * @throws ScenarioFormatException if a line in the range is not blank
	 */
	private void requireBlank(int start, int end, String problem) throws ScenarioFormatException
	{
		for (int i = start; i < end; ++i)
		{
			if (!lines.get(i).isBlank())
				throw error(i, problem);
		}
	}

	/**
	 * Returns a range of lines without its leading and trailing blank lines.
	 *
	 * @param start the index of the first line
	 * @param end   the index of the line after the last
	 * @return the lines joined by {@code \n}, or an empty string if every line is blank
	 */
	private String text(int start, int end)
	{
		while (start < end && lines.get(start).isBlank())
			++start;
		while (end > start && lines.get(end - 1).isBlank())
			--end;
		return String.join("\n", lines.subList(start, end));
	}

	/**
	 * Returns a problem at a line.
	 *
	 * @param index   the line's index
	 * @param problem the problem
	 * @return the exception
	 */
	private ScenarioFormatException error(int index, String problem)
	{
		return new ScenarioFormatException(location + "Line " + (index + 1) + ": " + problem);
	}
}
