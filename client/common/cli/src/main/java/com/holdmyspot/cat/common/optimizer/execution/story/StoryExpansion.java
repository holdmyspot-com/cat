package com.holdmyspot.cat.common.optimizer.execution.story;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;

import java.util.List;
import java.util.Map;

/**
 * What a harness made of a batch of trial stories: the activity that it would have recorded for each story that it
 * can express, and the steps that it cannot.
 *
 * @param form        names the harness's way of expanding a story. A stored trial is expanded again when the form that
 *                    expanded it differs from the harness's current form.
 * @param activities  the activity of each expanded story, by the trial's identifier
 * @param refusals    each step that the harness cannot record, in the order of the stories
 */
public record StoryExpansion(String form, Map<String, SessionEvidence> activities, List<Refusal> refusals)
{
	/**
	 * Creates an expansion.
	 *
	 * @param form       names the harness's way of expanding a story
	 * @param activities the activity of each expanded story, by the trial's identifier
	 * @param refusals   each step that the harness cannot record
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if {@code form} is blank
	 */
	public StoryExpansion
	{
		requireThat(form, "form").isNotBlank();
		requireThat(activities, "activities").isNotNull();
		requireThat(refusals, "refusals").isNotNull();
		activities = Map.copyOf(activities);
		refusals = List.copyOf(refusals);
	}

	/**
	 * A step that a harness cannot record.
	 *
	 * @param trialId the identifier of the trial whose story holds the step
	 * @param turn    the one-based turn of the step
	 * @param step    the one-based position of the step in its turn
	 * @param reason  why the harness cannot record the step
	 */
	public record Refusal(String trialId, int turn, int step, String reason)
	{
		/**
		 * Creates a refusal.
		 *
		 * @param trialId the identifier of the trial whose story holds the step
		 * @param turn    the one-based turn of the step
		 * @param step    the one-based position of the step in its turn
		 * @param reason  why the harness cannot record the step
		 * @throws NullPointerException     if {@code trialId} or {@code reason} are null
		 * @throws IllegalArgumentException if {@code trialId} or {@code reason} are blank, or {@code turn} or
		 *                                  {@code step} are less than 1
		 */
		public Refusal
		{
			requireThat(trialId, "trialId").isNotBlank();
			requireThat(turn, "turn").isGreaterThanOrEqualTo(1);
			requireThat(step, "step").isGreaterThanOrEqualTo(1);
			requireThat(reason, "reason").isNotBlank();
		}
	}
}
