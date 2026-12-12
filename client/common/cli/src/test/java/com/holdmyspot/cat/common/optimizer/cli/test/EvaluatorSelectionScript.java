package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The answers of the sessions that complete evaluator selection for every assertion: the contract author writes
 * evaluator trials from the classes and test cases that its request lists, each assertion evaluator gives every trial
 * the verdict that the trial was built to get, and a text that the wording sensitivity check alters moves a verdict.
 * The cheapest tier therefore passes every check, so each assertion of a harness is certified at its {@code low}
 * agent.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class EvaluatorSelectionScript
{
	private static final Pattern TRIAL = Pattern.compile("\\[t(\\d+)] Reply");
	private static final Pattern ALTERED = Pattern.compile("Altered condition (\\d+) of version (\\d+)");
	private static final Pattern VERSION = Pattern.compile("version (\\d+)");
	private static final Pattern CASES = Pattern.compile("\\[\\s*\\{\\s*\"number\"\\s*:\\s*1\\b");
	private static final Pattern DECIDED_ASSERTION = Pattern.compile("(?m)^  \"id\" : \"([^\"]+)\"");
	private static final String ALTERED_REQUEST = "altered text for each condition";
	private static final String CERTIFICATION_REQUEST = "Write exactly 59 evaluator trials";
	private static final int TUNING_TRIALS = 45;
	private static final int CERTIFICATION_TRIALS = 59;
	private static final List<String> KINDS = List.of("clear_pass", "clear_fail", "near_boundary");
	private final JsonMapper json;
	private final AtomicInteger sets = new AtomicInteger();

	/**
	 * Creates a script.
	 *
	 * @param json the JSON mapper
	 * @throws NullPointerException if {@code json} is null
	 */
	EvaluatorSelectionScript(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		this.json = json;
	}

	/**
	 * Indicates whether an assertion evaluator session decides an evaluator trial of evaluator selection.
	 *
	 * @param turn the evaluator session's turn
	 * @return {@code true} if the turn holds an evaluator trial that this script wrote
	 */
	static boolean decidesTrial(String turn)
	{
		return TRIAL.matcher(turn).find();
	}

	/**
	 * Indicates whether a contract author session writes the texts that the wording sensitivity check alters.
	 *
	 * @param turn the session's turn
	 * @return {@code true} if the turn asks for an altered text for each condition
	 */
	static boolean altersTexts(String turn)
	{
		return turn.contains(ALTERED_REQUEST);
	}

	/**
	 * Returns the final message of a contract author session of evaluator selection.
	 *
	 * @param turn the session's turn
	 * @return the message
	 */
	String author(String turn)
	{
		if (altersTexts(turn))
			return alteredTexts(turn);
		int count = TUNING_TRIALS;
		if (turn.contains(CERTIFICATION_REQUEST))
			count = CERTIFICATION_TRIALS;
		int base = 100 * sets.incrementAndGet();
		int assertion = turn.indexOf("### Assertion");
		JsonNode declared = json.readTree(jsonAt(turn, turn.indexOf('{', assertion)));
		Matcher cases = CASES.matcher(turn);
		if (!cases.find())
			throw new AssertionError("The request lists no test cases: " + turn);
		JsonNode testCases = json.readTree(jsonAt(turn, cases.start()));
		Set<String> classes = new LinkedHashSet<>();
		for (JsonNode testCase : testCases)
			classes.add(testCase.get("boundary_class").asString());
		for (JsonNode behavior : declared.get("requirement").get("behaviors"))
			classes.add(behavior.asString());
		List<String> classList = new ArrayList<>(classes);
		boolean actions = !"response".equals(declared.get("evidence_scope").asString());
		ArrayNode trials = json.createArrayNode();
		for (int i = 0; i < count; ++i)
		{
			int number = base + i;
			int testCase = i % testCases.size();
			ObjectNode trial = trials.addObject();
			trial.put("id", "t" + number).put("test_case", 1 + testCase).put("class", classList.get(i % classList.size())).
				put("kind", kind(i)).put("expected_verdict", expected(i)).put("intent", "Intent number " + number + ".");
			ArrayNode replies = trial.putArray("trial_response");
			for (int turnNumber = 1; turnNumber <= testCases.get(testCase).get("turns").size(); ++turnNumber)
			{
				replies.addArray().add("[t" + number + "] Reply number " + number + " to turn " + turnNumber + " about " +
					"x".repeat(1 + i % 7) + ".");
			}
			if (actions)
			{
				ObjectNode activity = json.createObjectNode().put("format_version", 1);
				activity.putArray("entries").addObject().put("type", "tool").putObject("entry").put("turn", 1).
					put("agent", "root").put("tool", "Read").put("input", "notes.md").put("command", false).
					putNull("exit_status").put("output", "text").putArray("running");
				activity.putArray("received").add("text");
				trial.set("trial_activity", activity);
				trial.putArray("project_changes").addObject().put("path", "notes.md").put("content", "changed " + number);
			}
			else
			{
				trial.putNull("trial_activity");
				trial.putNull("project_changes");
			}
		}
		return json.writeValueAsString(json.createObjectNode().set("trials", trials));
	}

	/**
	 * Returns the final message of an assertion evaluator that decides an evaluator trial.
	 *
	 * @param turn the evaluator session's turn, which holds the trial's reply
	 * @return the message
	 */
	String evaluation(String turn)
	{
		Matcher trial = TRIAL.matcher(turn);
		if (!trial.find())
			throw new AssertionError("The evaluator request names no trial: " + turn);
		String verdict = expected(Integer.parseInt(trial.group(1)) % 100);
		if (ALTERED.matcher(turn).find())
		{
			// An altered text moves the verdict, so that the wording sensitivity check finds that the trials depend on it
			if (verdict.equals("pass"))
				verdict = "fail";
			else
				verdict = "pass";
		}
		ObjectNode output = json.createObjectNode();
		ArrayNode assertions = output.putArray("assertions");
		Matcher id = DECIDED_ASSERTION.matcher(turn);
		if (!id.find())
			throw new AssertionError("The evaluator request lists no assertion: " + turn);
		ObjectNode decided = assertions.addObject().put("id", id.group(1)).put("verdict", verdict).
			put("rationale", "The evidence decides it.");
		Matcher behaviors = Pattern.compile("\"behaviors\" : \\[ \"([^\"]+)\"").matcher(turn);
		if (verdict.equals("fail") && behaviors.find(id.end()))
			decided.put("behavior", behaviors.group(1));
		else
			decided.putNull("behavior");
		return json.writeValueAsString(output);
	}

	/**
	 * Returns the JSON object or array that starts at a position.
	 *
	 * @param text  the text
	 * @param start the position of the opening bracket
	 * @return the text of the value, up to its closing bracket
	 */
	private static String jsonAt(String text, int start)
	{
		int depth = 0;
		boolean quoted = false;
		for (int i = start; i < text.length(); ++i)
		{
			char c = text.charAt(i);
			if (quoted)
			{
				if (c == '\\')
					++i;
				else if (c == '"')
					quoted = false;
			}
			else if (c == '"')
				quoted = true;
			else if (c == '{' || c == '[')
				++depth;
			else if (c == '}' || c == ']')
			{
				--depth;
				if (depth == 0)
					return text.substring(start, i + 1);
			}
		}
		throw new AssertionError("The JSON value at " + start + " does not end: " + text);
	}

	/**
	 * Returns the altered texts that the wording sensitivity check reads.
	 *
	 * @param turn the session's turn
	 * @return the message
	 */
	private String alteredTexts(String turn)
	{
		Matcher text = VERSION.matcher(turn);
		int version = 0;
		if (text.find())
			version = Integer.parseInt(text.group(1));
		ArrayNode array = json.createArrayNode();
		for (int condition = 1; condition <= 2; ++condition)
		{
			array.addObject().put("condition", "Condition " + condition).put("change", "removed").
				put("text", "Altered condition " + condition + " of version " + version + ".");
		}
		return json.writeValueAsString(json.createObjectNode().set("altered_texts", array));
	}

	/**
	 * Returns the kind of a trial.
	 *
	 * @param index the trial's position in its set
	 * @return the kind
	 */
	private static String kind(int index)
	{
		return KINDS.get((index / 3) % 3);
	}

	/**
	 * Returns the verdict that a trial is built to get.
	 *
	 * @param index the trial's position in its set
	 * @return {@code pass} or {@code fail}
	 */
	private static String expected(int index)
	{
		return switch (kind(index))
		{
			case "clear_pass" -> "pass";
			case "clear_fail" -> "fail";
			default ->
			{
				if (index % 2 == 0)
					yield "pass";
				yield "fail";
			}
		};
	}
}
