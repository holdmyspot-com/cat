package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The text of an assertion with one of its conditions changed.
 *
 * @param condition the condition that the text changes
 * @param kind      how the text changes the condition
 * @param text      the whole assertion text with that condition changed
 */
public record AlteredText(String condition, Kind kind, String text)
{
	/**
	 * How an altered text changes a condition.
	 */
	public enum Kind
	{
		/**
		 * The text no longer asks for the condition.
		 */
		REMOVED,
		/**
		 * The text asks for the opposite of the condition.
		 */
		NEGATED
	}

	/**
	 * Creates an altered text.
	 *
	 * @param condition the condition that the text changes
	 * @param kind      how the text changes the condition
	 * @param text      the altered text
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code condition} or {@code text} are blank
	 */
	public AlteredText
	{
		requireThat(condition, "condition").isNotBlank();
		requireThat(kind, "kind").isNotNull();
		requireThat(text, "text").isNotBlank();
	}
}
