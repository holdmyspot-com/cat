package com.holdmyspot.cat.common.optimizer.contract;

import tools.jackson.databind.node.ObjectNode;

/**
 * The names that CAT stores for the assertion evaluator, and how to read the judge names that earlier versions stored.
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
	 * Moves a property that an earlier version stored to its current name.
	 *
	 * @param node    the object that holds the property
	 * @param earlier the property's earlier name
	 * @param current the property's current name
	 */
	public static void rename(ObjectNode node, String earlier, String current)
	{
	}
}
