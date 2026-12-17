package com.holdmyspot.cat.common.optimizer.execution.story;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * Reads a trial story from JSON and checks what holds for every harness: each step is one that every harness
 * records, each child acts only between its start and its reply, and each turn ends with a message of the main agent.
 */
public final class TrialStoryReader
{
	private static final Map<String, Set<String>> FIELDS = Map.of(
		StoryStep.WriteMessage.NAME, Set.of("step", "by", "text"),
		StoryStep.RunCommand.NAME, Set.of("step", "by", "command", "output", "exit_status", "received"),
		StoryStep.StartChild.NAME, Set.of("step", "child", "name", "prompt"),
		StoryStep.ReceiveReply.NAME, Set.of("step", "child", "text", "usage"));

	/**
	 * Reads a story.
	 *
	 * @param node  the story's JSON: an array of turns, each an array of steps
	 * @param where names the trial, as the start of a sentence that a refusal continues
	 * @return the story
	 * @throws NullPointerException if an argument is null
	 * @throws IOException          if the JSON is not a story, or the story could not be recorded by a harness
	 */
	public static TrialStory read(JsonNode node, String where) throws IOException
	{
		requireThat(node, "node").isNotNull();
		requireThat(where, "where").isNotNull();
		if (!node.isArray())
			throw new IOException(where + "has a story that is not an array of turns");
		if (node.isEmpty())
			throw new IOException(where + "has a story without a turn; a story has at least one turn");
		List<List<StoryStep>> turns = new ArrayList<>();
		int turnNumber = 0;
		for (JsonNode turn : node)
		{
			turnNumber += 1;
			turns.add(readTurn(turn, where, turnNumber));
		}
		return new TrialStory(turns);
	}

	/**
	 * Reads one turn.
	 *
	 * @param node       the turn's JSON
	 * @param where      names the trial
	 * @param turnNumber the one-based turn
	 * @return the turn's steps
	 * @throws IOException if the turn is not one that a harness could record
	 */
	private static List<StoryStep> readTurn(JsonNode node, String where, int turnNumber) throws IOException
	{
		String turnText = where + "has a story whose turn " + turnNumber;
		if (!node.isArray())
			throw new IOException(turnText + " is not an array of steps");
		Map<String, String> lastMessages = new HashMap<>();
		Set<String> started = new HashSet<>();
		Set<String> replied = new HashSet<>();
		List<StoryStep> steps = new ArrayList<>();
		int stepNumber = 0;
		for (JsonNode stepNode : node)
		{
			stepNumber += 1;
			String at = turnText + ", step " + stepNumber;
			StoryStep step = readStep(stepNode, at, lastMessages);
			switch (step)
			{
				case StoryStep.StartChild start ->
				{
					if (!started.add(start.child()))
						throw new IOException(at + ", starts the child '" + start.child() + "', which is already started");
				}
				case StoryStep.ReceiveReply reply ->
				{
					requireStarted(reply.child(), started, at);
					if (!replied.add(reply.child()))
					{
						throw new IOException(at + ", receives the reply of the child '" + reply.child() +
							"', which has already replied");
					}
				}
				case StoryStep.WriteMessage message -> requireActing(message.by(), started, replied, at);
				case StoryStep.RunCommand command -> requireActing(command.by(), started, replied, at);
			}
			if (step instanceof StoryStep.WriteMessage message && message.by() != null)
				lastMessages.put(message.by(), message.text());
			steps.add(step);
		}
		for (String child : started)
		{
			if (!replied.contains(child))
			{
				throw new IOException(turnText + " starts the child '" + child +
					"', but the main agent never receives its reply in the turn that starts it");
			}
		}
		StoryStep last = null;
		if (!steps.isEmpty())
			last = steps.getLast();
		if (!(last instanceof StoryStep.WriteMessage message) || message.by() != null)
		{
			throw new IOException(turnText + " has no final message: a turn ends with a message of the main agent, " +
				"which is a write_message step without a by field");
		}
		return steps;
	}

	/**
	 * Reads one step.
	 *
	 * @param node         the step's JSON
	 * @param at           names the turn and the position of the step
	 * @param lastMessages the last message of each child so far in the turn
	 * @return the step
	 * @throws IOException if the step is not one that a harness records
	 */
	private static StoryStep readStep(JsonNode node, String at, Map<String, String> lastMessages) throws IOException
	{
		if (!node.isObject())
			throw new IOException(at + ", is not an object");
		JsonNode name = node.get(StoryStep.STEP_FIELD);
		if (name == null || !name.isString())
			throw new IOException(at + ", has no step name");
		Set<String> allowed = FIELDS.get(name.asString());
		if (allowed == null)
		{
			throw new IOException(at + ", is the step '" + name.asString() + "', which is not one of " +
				FIELDS.keySet().stream().sorted().toList());
		}
		for (String field : node.propertyNames())
		{
			if (!allowed.contains(field))
			{
				throw new IOException(at + ", the step '" + name.asString() + "' has the field '" + field +
					"', which it does not have; its fields are " + allowed.stream().sorted().toList());
			}
		}
		String label = at + " (" + name.asString() + ")";
		return switch (name.asString())
		{
			case StoryStep.WriteMessage.NAME -> new StoryStep.WriteMessage(optional(node, "by", label),
				required(node, "text", label));
			case StoryStep.RunCommand.NAME -> new StoryStep.RunCommand(optional(node, "by", label),
				required(node, "command", label), orDefault(optional(node, "output", label), ""),
				exitStatus(node, label), optional(node, "received", label));
			case StoryStep.StartChild.NAME -> new StoryStep.StartChild(required(node, "child", label),
				orDefault(optional(node, "name", label), ""), required(node, "prompt", label));
			default -> readReply(node, label, lastMessages);
		};
	}

	/**
	 * Reads a reply step, whose text defaults to the child's last message.
	 *
	 * @param node         the step's JSON
	 * @param label        names the step
	 * @param lastMessages the last message of each child so far in the turn
	 * @return the step
	 * @throws IOException if the reply has no text and its child wrote no message
	 */
	private static StoryStep.ReceiveReply readReply(JsonNode node, String label, Map<String, String> lastMessages)
		throws IOException
	{
		String child = required(node, "child", label);
		String text = optional(node, "text", label);
		if (text == null)
			text = lastMessages.get(child);
		if (text == null)
		{
			throw new IOException(label + " has no text, and the child '" + child +
				"' wrote no message to take it from");
		}
		StoryStep.ReceiveReply.Usage usage = null;
		JsonNode usageNode = node.get("usage");
		if (usageNode != null && !usageNode.isNull())
		{
			if (!usageNode.isObject() || !usageNode.path("subagent_tokens").isIntegralNumber() ||
				!usageNode.path("duration_ms").isIntegralNumber() || usageNode.size() != 2 ||
				usageNode.path("subagent_tokens").longValue() < 0 || usageNode.path("duration_ms").longValue() < 0)
			{
				throw new IOException(label + " has a usage that is not an object of the non-negative whole numbers " +
					"subagent_tokens and duration_ms");
			}
			usage = new StoryStep.ReceiveReply.Usage(usageNode.get("subagent_tokens").longValue(),
				usageNode.get("duration_ms").longValue());
		}
		return new StoryStep.ReceiveReply(child, text, usage);
	}

	/**
	 * Reads a command's exit status.
	 *
	 * @param node  the step's JSON
	 * @param label names the step
	 * @return the status, 0 if absent
	 * @throws IOException if the status is not a whole number
	 */
	private static int exitStatus(JsonNode node, String label) throws IOException
	{
		JsonNode status = node.get("exit_status");
		if (status == null || status.isNull())
			return 0;
		if (!status.isIntegralNumber() || !status.canConvertToInt())
			throw new IOException(label + " has an exit_status that is not a whole number");
		return status.intValue();
	}

	/**
	 * Requires that a child has started.
	 *
	 * @param child   the child's label
	 * @param started the children started so far in the turn
	 * @param at      names the step
	 * @throws IOException if the child has not started
	 */
	private static void requireStarted(String child, Set<String> started, String at) throws IOException
	{
		if (!started.contains(child))
		{
			throw new IOException(at + ", names the child '" + child + "', which is not started in this turn, and a " +
				"reply is received only in the turn that starts it");
		}
	}

	/**
	 * Requires that the agent of a step may act.
	 *
	 * @param by      the child's label, or {@code null} for the main agent
	 * @param started the children started so far in the turn
	 * @param replied the children whose reply was received
	 * @param at      names the step
	 * @throws IOException if the child acts before it starts or after its reply
	 */
	private static void requireActing(String by, Set<String> started, Set<String> replied, String at)
		throws IOException
	{
		if (by == null)
			return;
		if (!started.contains(by))
			throw new IOException(at + ", is a step of the child '" + by + "', which acts before it starts");
		if (replied.contains(by))
			throw new IOException(at + ", is a step of the child '" + by + "', which acts after its reply");
	}

	/**
	 * Reads a field that may be absent.
	 *
	 * @param node  the step's JSON
	 * @param field the field's name
	 * @param label names the step
	 * @return the field's text, or {@code null} if absent or null
	 * @throws IOException if the field is not a string
	 */
	private static String optional(JsonNode node, String field, String label) throws IOException
	{
		JsonNode value = node.get(field);
		if (value == null || value.isNull())
			return null;
		if (!value.isString())
			throw new IOException(label + " has a " + field + " that is not a string");
		return value.asString();
	}

	/**
	 * Reads a field that must be present.
	 *
	 * @param node  the step's JSON
	 * @param field the field's name
	 * @param label names the step
	 * @return the field's text
	 * @throws IOException if the field is absent or not a string
	 */
	private static String required(JsonNode node, String field, String label) throws IOException
	{
		String value = optional(node, field, label);
		if (value == null)
			throw new IOException(label + " has no " + field);
		return value;
	}

	/**
	 * Returns a value or its default.
	 *
	 * @param value        the value, or {@code null}
	 * @param defaultValue the default
	 * @return the value, or the default if it is {@code null}
	 */
	private static String orDefault(String value, String defaultValue)
	{
		if (value == null)
			return defaultValue;
		return value;
	}

	/**
	 * Prevents instantiation.
	 */
	private TrialStoryReader()
	{
	}
}
