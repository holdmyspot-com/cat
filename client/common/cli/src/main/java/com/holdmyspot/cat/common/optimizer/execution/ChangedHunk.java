package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.inventory.Hunk;

/**
 * A hunk that a prompt author session's edits make, with the text that CAT shows the prompt author.
 *
 * @param hunk the hunk
 * @param text the hunk's removed and added lines, as {@link com.holdmyspot.cat.common.optimizer.inventory.UnifiedDiff}
 *   writes them
 */
public record ChangedHunk(Hunk hunk, String text)
{
	/**
	 * Creates a changed hunk.
	 *
	 * @param hunk the hunk
	 * @param text the hunk's removed and added lines
	 * @throws NullPointerException if an argument is null
	 */
	public ChangedHunk
	{
		requireThat(hunk, "hunk").isNotNull();
		requireThat(text, "text").isNotNull();
	}
}
