package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The names that CAT stores for the assertion evaluator, and how to read the evaluator names that earlier versions
 * stored.
 */
public final class StoredNames
{
	/**
	 * Prevents instantiation.
	 */
	private StoredNames()
	{
	}

	/**
	 * Returns a property that an earlier version stored under another name.
	 *
	 * @param node    the object that holds the property
	 * @param earlier the property's earlier name
	 * @param current the property's current name
	 * @return the property's value, or {@code null} if the object holds it under neither name
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the object holds the property under both names with different values
	 */
	public static JsonNode get(JsonNode node, String earlier, String current)
	{
		requireThat(node, "node").isNotNull();
		requireThat(earlier, "earlier").isNotNull();
		requireThat(current, "current").isNotNull();
		JsonNode earlierValue = node.get(earlier);
		JsonNode currentValue = node.get(current);
		if (earlierValue == null)
			return currentValue;
		if (currentValue != null && !currentValue.equals(earlierValue))
		{
			throw new IllegalArgumentException("The file holds \"" + earlier + "\" and \"" + current +
				"\" with different values. Remove \"" + earlier + "\".");
		}
		return earlierValue;
	}

	/**
	 * Moves a property that an earlier version stored to its current name. A property that the object holds under
	 * both names with equal values keeps the current name.
	 *
	 * @param node    the object that holds the property
	 * @param earlier the property's earlier name
	 * @param current the property's current name
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the object holds the property under both names with different values
	 */
	public static void rename(ObjectNode node, String earlier, String current)
	{
		JsonNode value = get(node, earlier, current);
		if (!node.has(earlier))
			return;
		node.remove(earlier);
		node.set(current, value);
	}
}
