package com.holdmyspot.cat.common.optimizer.execution.story;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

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
		ArrayNode story = json.createArrayNode();
		for (List<StoryStep> turn : turns)
		{
			ArrayNode steps = story.addArray();
			Map<String, String> lastMessages = new HashMap<>();
			for (StoryStep step : turn)
				steps.add(stepJson(json, step, lastMessages));
		}
		return story;
	}

	/**
	 * Returns one step in the form that an author writes it.
	 *
	 * @param json         the JSON mapper
	 * @param step         the step
	 * @param lastMessages the last message of each child so far in the turn, which the method updates
	 * @return the step's JSON
	 */
	private static ObjectNode stepJson(JsonMapper json, StoryStep step, Map<String, String> lastMessages)
	{
		ObjectNode node = json.createObjectNode().put(StoryStep.STEP_FIELD, step.kind());
		switch (step)
		{
			case StoryStep.WriteMessage message ->
			{
				putIfPresent(node, "by", message.by());
				node.put("text", message.text());
				if (message.by() != null)
					lastMessages.put(message.by(), message.text());
			}
			case StoryStep.RunCommand command ->
			{
				putIfPresent(node, "by", command.by());
				node.put("command", command.command());
				if (!command.output().isEmpty())
					node.put("output", command.output());
				if (command.exitStatus() != 0)
					node.put("exit_status", command.exitStatus());
				putIfPresent(node, "received", command.received());
			}
			case StoryStep.StartChild start ->
			{
				node.put("child", start.child());
				if (!start.name().isEmpty())
					node.put("name", start.name());
				node.put("prompt", start.prompt());
			}
			case StoryStep.ReceiveReply reply ->
			{
				node.put("child", reply.child());
				if (!reply.text().equals(lastMessages.get(reply.child())))
					node.put("text", reply.text());
				if (reply.usage() != null)
				{
					node.putObject("usage").put("subagent_tokens", reply.usage().subagentTokens()).
						put("duration_ms", reply.usage().durationMs());
				}
			}
		}
		return node;
	}

	/**
	 * Adds a field unless its value is {@code null}.
	 *
	 * @param node  the object
	 * @param field the field's name
	 * @param value the value, or {@code null}
	 */
	private static void putIfPresent(ObjectNode node, String field, String value)
	{
		if (value != null)
			node.put(field, value);
	}
}
