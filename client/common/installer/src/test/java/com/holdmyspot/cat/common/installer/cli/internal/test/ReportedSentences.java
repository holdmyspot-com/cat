package com.holdmyspot.cat.common.installer.cli.internal.test;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Reads the sentences that an installer's result lists besides its message.
 */
final class ReportedSentences
{
	/**
	 * Prevents instantiation.
	 */
	private ReportedSentences()
	{
	}

	/**
	 * Returns the notices and warnings of a result.
	 *
	 * @param result the result object that the installer prints as JSON
	 * @return the notices, then the warnings, separated by spaces
	 */
	static String of(JsonNode result)
	{
		return String.join(" ", of(result, "notices")) + " " + String.join(" ", of(result, "warnings"));
	}

	/**
	 * Returns the sentences that one list of a result holds.
	 *
	 * @param result the result object
	 * @param field  the name of the list, {@code notices} or {@code warnings}
	 * @return the sentences
	 */
	static List<String> of(JsonNode result, String field)
	{
		List<String> sentences = new ArrayList<>();
		for (JsonNode sentence : result.path(field))
			sentences.add(sentence.stringValue());
		return sentences;
	}
}
