package com.holdmyspot.cat.claude.optimizer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryRefusalException;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;

/**
 * Expands a trial story into the activity that Claude records for it.
 */
final class ClaudeStoryExpander
{
	/**
	 * Names this way of expanding a story.
	 */
	static final String FORM = "claude-story-1";

	/**
	 * Expands a story.
	 *
	 * @param story   the story
	 * @param trialId the trial's identifier, from which the identities that Claude records are derived
	 * @return the activity
	 * @throws NullPointerException  if an argument is null
	 * @throws StoryRefusalException if Claude cannot record a step of the story
	 */
	static SessionEvidence expand(TrialStory story, String trialId) throws StoryRefusalException
	{
		requireThat(story, "story").isNotNull();
		requireThat(trialId, "trialId").isNotBlank();
		throw new UnsupportedOperationException("Not implemented");
	}

	/**
	 * Prevents instantiation.
	 */
	private ClaudeStoryExpander()
	{
	}
}
