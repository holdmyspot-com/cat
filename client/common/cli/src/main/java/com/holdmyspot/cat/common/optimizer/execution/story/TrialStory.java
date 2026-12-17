package com.holdmyspot.cat.common.optimizer.execution.story;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

/**
 * What the agent of an actions trial did, in the form that no harness owns: the steps of each turn, in order. Each
 * harness expands the story into the activity that it would have recorded.
 *
 * @param turns the steps of each turn, in order. Each turn ends with a message of the main agent.
 */
public record TrialStory(List<List<StoryStep>> turns)
{
	/**
	 * Creates a story.
	 *
	 * @param turns the steps of each turn, in order
	 * @throws NullPointerException     if {@code turns} or any step is null
	 * @throws IllegalArgumentException if {@code turns} is empty
	 */
	public TrialStory
	{
		requireThat(turns, "turns").isNotEmpty();
		List<List<StoryStep>> copy = new ArrayList<>(turns.size());
		for (List<StoryStep> turn : turns)
			copy.add(List.copyOf(turn));
		turns = List.copyOf(copy);
	}

	/**
	 * Returns the trial's response: the messages that the main agent wrote in each turn, in order.
	 *
	 * @return one list of messages for each turn
	 */
	public List<List<String>> responses()
	{
		List<List<String>> responses = new ArrayList<>(turns.size());
		for (List<StoryStep> turn : turns)
		{
			List<String> messages = new ArrayList<>();
			for (StoryStep step : turn)
			{
				if (step instanceof StoryStep.WriteMessage message && message.by() == null)
					messages.add(message.text());
			}
			responses.add(messages);
		}
		return responses;
	}

	/**
	 * Returns the story in the form that an author writes it and a tuned-assertion cache stores it. A field that holds
	 * the value that the reader supplies when the field is absent is left out.
	 *
	 * @param json the JSON mapper
	 * @return the turns, each an array of steps
	 * @throws NullPointerException if {@code json} is null
	 */
	public ArrayNode toJson(JsonMapper json)
	{
		requireThat(json, "json").isNotNull();
		throw new UnsupportedOperationException("Not implemented");
	}
}
