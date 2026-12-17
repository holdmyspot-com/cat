package com.holdmyspot.cat.common.optimizer.execution.story;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The story of one evaluator trial, with the trial's identifier.
 *
 * @param trialId the trial's identifier, which the expanded activity carries back
 * @param story   the story
 */
public record IdentifiedStory(String trialId, TrialStory story)
{
	/**
	 * Creates the pair.
	 *
	 * @param trialId the trial's identifier
	 * @param story   the story
	 * @throws NullPointerException     if {@code story} is null
	 * @throws IllegalArgumentException if {@code trialId} is blank
	 */
	public IdentifiedStory
	{
		requireThat(trialId, "trialId").isNotBlank();
		requireThat(story, "story").isNotNull();
	}
}
