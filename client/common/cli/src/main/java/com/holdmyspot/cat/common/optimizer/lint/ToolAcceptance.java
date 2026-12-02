package com.holdmyspot.cat.common.optimizer.lint;

import com.holdmyspot.cat.common.optimizer.contract.BuiltInTool;

import java.util.Map;

/**
 * Checks that a built-in tool accepts a test case's values.
 */
@FunctionalInterface
public interface ToolAcceptance
{
	/**
	 * Checks that a tool's arguments, filled with a test case's values, are valid.
	 *
	 * @param tool       the tool
	 * @param textByName the text of each placeholder that a test case defines
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the tool does not accept the values
	 */
	void check(BuiltInTool tool, Map<String, String> textByName);
}
