package com.holdmyspot.cat.common.optimizer.execution.story;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import tools.jackson.databind.JsonNode;

/**
 * Reads a trial story from JSON and checks what holds for every harness.
 */
public final class TrialStoryReader
{
	/**
	 * Reads a story.
	 *
	 * @param node  the story: an array of turns, each an array of steps
	 * @param where names the trial in a refusal, as a clause that begins a sentence, such as
	 *              {@code The evaluator trial 'x' }
	 * @return the story
	 * @throws NullPointerException if an argument is null
	 * @throws IOException          if the node is not a story: a step is unknown or has an unknown field or lacks a
	 *                              field that it needs, a child acts before it starts or after its reply, a reply
	 *                              comes from a child that was not started or twice, a child is not received in the
	 *                              turn that starts it, or a turn does not end with a message of the main agent. The
	 *                              message names the turn and the step.
	 */
	public static TrialStory read(JsonNode node, String where) throws IOException
	{
		requireThat(node, "node").isNotNull();
		requireThat(where, "where").isNotNull();
		throw new UnsupportedOperationException("Not implemented");
	}

	/**
	 * Prevents instantiation.
	 */
	private TrialStoryReader()
	{
	}
}
