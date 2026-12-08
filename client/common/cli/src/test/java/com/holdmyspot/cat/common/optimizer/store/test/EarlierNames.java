package com.holdmyspot.cat.common.optimizer.store.test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Converts stored documents between the evaluator names that CAT writes and the evaluator names that earlier versions
 * wrote, so that a test can build the document that an earlier version stored, and check that a document holds none
 * of the earlier names.
 */
public final class EarlierNames
{
	/**
	 * The property names that earlier versions stored and that {@code evaluator} names replace, by earlier name.
	 */
	private static final Map<String, String> RENAMED_KEYS = Map.of(
		"evaluator_reason", "judge_reason",
		"evaluator_harness", "judge_harness",
		"evaluator_version", "judge_version",
		"evaluated_assertion_reports", "judged_assertion_reports",
		"evaluating", "judging");
	/**
	 * The properties that earlier versions held, which no document that CAT writes holds.
	 */
	private static final Set<String> EARLIER_KEYS = Set.of("judge", "judge_reason", "judge_harness",
		"judge_version", "judged_assertion_reports", "expected_outcome_judge_reason", "judging");
	/**
	 * The values that earlier versions stored, which no document that CAT writes holds as a string.
	 */
	private static final Set<String> EARLIER_VALUES = Set.of("judge", "judged", "judge_selection", "judged_assertions");

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Prevents instantiation.
	 */
	private EarlierNames()
	{
	}

	/**
	 * Returns every place of a document that holds an earlier name.
	 *
	 * @param node the document
	 * @return the JSON path of each property whose name, and of each string whose value, is an earlier name
	 */
	public static List<String> find(JsonNode node)
	{
		List<String> found = new ArrayList<>();
		find(node, "$", found);
		return found;
	}

	/**
	 * Adds every place of a document that holds an earlier name.
	 *
	 * @param node the document
	 * @param path the document's JSON path
	 * @param found receives each place
	 */
	private static void find(JsonNode node, String path, List<String> found)
	{
		if (node.isObject())
		{
			for (Map.Entry<String, JsonNode> entry : node.properties())
			{
				String child = path + "." + entry.getKey();
				if (EARLIER_KEYS.contains(entry.getKey()))
					found.add(child);
				find(entry.getValue(), child, found);
			}
		}
		else if (node.isArray())
		{
			for (int i = 0; i < node.size(); ++i)
				find(node.get(i), path + "[" + i + "]", found);
		}
		else if (node.isString() && EARLIER_VALUES.contains(node.asString()))
			found.add(path + " = " + node.asString());
	}

	/**
	 * Returns a copy of a document that CAT wrote, as an earlier version would have stored it: the evaluator names
	 * replaced by the evaluator names. The property {@code evaluator} that names a harness stays.
	 *
	 * @param node the document
	 * @return the earlier form of the document
	 */
	public static JsonNode earlierForm(JsonNode node)
	{
		return earlierForm(node, "");
	}

	/**
	 * Returns a copy of a document in its earlier form.
	 *
	 * @param node the document
	 * @param name the name of the property that holds {@code node}, or an empty string
	 * @return the earlier form of the document
	 */
	private static JsonNode earlierForm(JsonNode node, String name)
	{
		if (node.isObject())
		{
			ObjectNode converted = JSON.createObjectNode();
			for (Map.Entry<String, JsonNode> entry : node.properties())
			{
				String key = entry.getKey();
				JsonNode value = entry.getValue();
				if (key.equals("evaluator") && (value.isObject() || name.equals("conditions")))
					key = "judge";
				else
					key = RENAMED_KEYS.getOrDefault(key, key);
				converted.set(key, earlierForm(value, entry.getKey()));
			}
			return converted;
		}
		if (node.isArray())
		{
			ArrayNode converted = JSON.createArrayNode();
			for (JsonNode element : node)
				converted.add(earlierForm(element, name));
			return converted;
		}
		if (node.isString())
		{
			String text = node.asString();
			String earlier = switch (name)
			{
				case "state" -> swap(text, "evaluated", "judged");
				case "on_tool_failure", "role" -> swap(text, "evaluator", "judge");
				case "stage" -> swap(text, "evaluator_selection", "judge_selection");
				case "check" -> swap(text, "evaluated_assertions", "judged_assertions");
				case "changed", "unchecked" -> swap(swap(text, "evaluator", "judge"), "evaluator_harness",
					"judge_harness");
				default -> text;
			};
			return JSON.getNodeFactory().stringNode(earlier);
		}
		return node.deepCopy();
	}

	/**
	 * Returns a replacement for a text that equals the current name.
	 *
	 * @param text    the text
	 * @param current the current name
	 * @param earlier the earlier name
	 * @return the earlier name if {@code text} equals the current name, otherwise {@code text}
	 */
	private static String swap(String text, String current, String earlier)
	{
		if (text.equals(current))
			return earlier;
		return text;
	}
}
