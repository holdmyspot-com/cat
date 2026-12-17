package com.holdmyspot.cat.common.optimizer.execution.story;

import java.io.IOException;
import java.util.List;

/**
 * Expands trial stories into the activity that one harness records.
 */
public interface StoryExpander
{
	/**
	 * Returns the name of this harness's way of expanding a story. It changes whenever an expansion changes.
	 *
	 * @return the form
	 */
	String form();

	/**
	 * Returns the version of this harness's assertion evaluator, which reads the activity that the expansion makes.
	 *
	 * @return the version
	 */
	int evaluatorVersion();

	/**
	 * Expands a batch of stories.
	 *
	 * @param stories the stories, each with its trial's identifier
	 * @return the activity of each story that the harness can record, and each step that it cannot
	 * @throws NullPointerException if {@code stories} is null
	 * @throws IOException          if the harness cannot be asked, for example because its process fails
	 */
	StoryExpansion expand(List<IdentifiedStory> stories) throws IOException;
}
