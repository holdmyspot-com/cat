package com.holdmyspot.cat.common.optimizer.execution.story.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStoryReader;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Converts the evaluator trials that a contract author once wrote, each with a trial activity, into trial stories.
 * <p>
 * The recorded answer holds the 46 evaluator trials that a Claude contract author wrote for one assertion about
 * children that each create a worktree. It is the answer in the format that stories replace, and it is used to measure
 * what stories save and to check that both harnesses expand what an author wrote.
 */
public final class RecordedAnswerStories
{
	private static final String RESOURCE = "/optimizer/evaluator-selection/recorded-trials-answer.json";

	/**
	 * Reads the recorded answer.
	 *
	 * @return the answer's text
	 * @throws IOException if the resource cannot be read
	 */
	public static String answer() throws IOException
	{
		try (InputStream stream = RecordedAnswerStories.class.getResourceAsStream(RESOURCE))
		{
			requireThat(stream, "resource").isNotNull();
			return new String(stream.readAllBytes(), UTF_8);
		}
	}

	/**
	 * Reads the recorded trials.
	 *
	 * @param json the JSON mapper
	 * @return the trials
	 * @throws IOException if the answer cannot be read
	 */
	public static List<JsonNode> trials(JsonMapper json) throws IOException
	{
		List<JsonNode> trials = new ArrayList<>();
		for (JsonNode trial : json.readTree(answer()).path("trials"))
			trials.add(trial);
		return trials;
	}

	/**
	 * Converts a trial's response and activity into the story that records the same trial. A reply states its text, and
	 * a command states what its agent received, only where the default that the harness applies would differ.
	 *
	 * @param json  the JSON mapper
	 * @param trial the recorded trial
	 * @return the story
	 * @throws IOException if the trial's activity is not one that a story can state
	 */
	public static TrialStory story(JsonMapper json, JsonNode trial) throws IOException
	{
		List<String> received = authorReceived(trial);
		Map<Integer, ArrayNode> turns = new LinkedHashMap<>();
		Map<String, String> lastMessages = new LinkedHashMap<>();
		Map<Integer, Integer> rootMessages = new LinkedHashMap<>();
		int tool = 0;
		String id = trial.path("id").asString();
		for (JsonNode wrapper : trial.path("trial_activity").path("entries"))
		{
			JsonNode entry = wrapper.path("entry");
			int turn = entry.path("turn").asInt();
			ArrayNode steps = turns.computeIfAbsent(turn, _ -> json.createArrayNode());
			String agent = entry.path("agent").asString();
			String by = null;
			if (!agent.equals("root"))
				by = label(agent);
			String type = wrapper.path("type").asString();
			if (type.equals("assistant"))
			{
				int index = 0;
				if (by == null)
				{
					int position = rootMessages.merge(turn, 1, Integer::sum) - 1;
					index = position - surplusMessages(trial, turn);
					if (index < 0)
					{
						// A message of the main agent that has no text, which the response holds no element for
						continue;
					}
				}
				ObjectNode step = steps.addObject();
				writeMessage(step, trial, turn, by, index, entry);
				if (by != null)
					lastMessages.put(by, step.path("text").asString());
			}
			else if (type.equals("tool"))
			{
				String result = received.get(tool);
				tool += 1;
				if (!entry.path("tool").asString().equals("Agent"))
					runCommand(steps.addObject(), id, by, entry, result);
			}
			else if (type.equals("child_event"))
				childEvent(steps.addObject(), id, entry, lastMessages);
			else
				throw new IOException("Trial " + id + " has an entry of type " + type);
		}
		ArrayNode story = json.createArrayNode();
		for (ArrayNode turn : turns.values())
			story.add(turn);
		return TrialStoryReader.read(story, "The recorded trial '" + id + "' ");
	}

	/**
	 * Returns the number of messages of the main agent in a turn that precede the ones that the trial's response holds
	 * an element for. The response holds the messages that have text, and the last messages of a turn are the ones that
	 * the author gave text.
	 *
	 * @param trial the recorded trial
	 * @param turn  the one-based turn
	 * @return the number of messages without a response element
	 */
	private static int surplusMessages(JsonNode trial, int turn)
	{
		int messages = 0;
		for (JsonNode wrapper : trial.path("trial_activity").path("entries"))
		{
			JsonNode entry = wrapper.path("entry");
			if (wrapper.path("type").asString().equals("assistant") && entry.path("turn").asInt() == turn &&
				entry.path("agent").asString().equals("root"))
			{
				messages += 1;
			}
		}
		return Math.max(0, messages - trial.path("trial_response").path(turn - 1).size());
	}

	/**
	 * Writes a message step. A message of the main agent takes the text that the author wrote as the trial's response.
	 *
	 * @param step  the step to fill
	 * @param trial the recorded trial
	 * @param turn  the one-based turn
	 * @param by    the label of the child that wrote the message, or {@code null} for the main agent
	 * @param index the zero-based position among the main agent's messages in the turn
	 * @param entry the assistant entry
	 */
	private static void writeMessage(ObjectNode step, JsonNode trial, int turn, String by, int index, JsonNode entry)
	{
		String text;
		if (by == null)
			text = trial.path("trial_response").path(turn - 1).get(index).asString();
		else
			text = entry.path("text").asString();
		step.put("step", "write_message").put("text", text);
		setBy(step, by);
	}

	/**
	 * Writes a command step. What the agent received is stated only when it differs from the output.
	 *
	 * @param step   the step to fill
	 * @param id     the trial's identifier
	 * @param by     the label of the child that ran the command, or {@code null} for the main agent
	 * @param entry  the tool entry
	 * @param result what the author wrote that the agent received
	 * @throws IOException if the tool is not a shell command
	 */
	private static void runCommand(ObjectNode step, String id, String by, JsonNode entry, String result)
		throws IOException
	{
		String name = entry.path("tool").asString();
		if (!name.equals("Bash"))
			throw new IOException("Trial " + id + " uses the tool " + name);
		step.put("step", "run_command");
		setBy(step, by);
		step.put("command", entry.path("input").asString());
		String output = entry.path("output").asString();
		if (!output.isEmpty())
			step.put("output", output);
		int status = entry.path("exit_status").asInt(0);
		if (status != 0)
			step.put("exit_status", status);
		if (!result.equals(output))
			step.put("received", result);
	}

	/**
	 * Writes the start of a child or the reply that the main agent received. A reply states its text only when it
	 * differs from the child's last message.
	 *
	 * @param step         the step to fill
	 * @param id           the trial's identifier
	 * @param entry        the child event
	 * @param lastMessages the last message of each child
	 * @throws IOException if the event is of a kind that a story has no step for
	 */
	private static void childEvent(ObjectNode step, String id, JsonNode entry, Map<String, String> lastMessages)
		throws IOException
	{
		String child = label(entry.path("child").asString());
		String kind = entry.path("kind").asString();
		if (kind.equals("STARTED"))
		{
			step.put("step", "start_child").put("child", child).put("name", entry.path("name").asString()).
				put("prompt", entry.path("text").asString());
		}
		else if (kind.equals("RECEIVED"))
		{
			step.put("step", "receive_reply").put("child", child);
			String text = entry.path("text").asString();
			if (!text.equals(lastMessages.get(child)))
				step.put("text", text);
		}
		else
			throw new IOException("Trial " + id + " has a child event of kind " + kind);
	}

	/**
	 * Returns what the author wrote that each tool result received, in the order of the tool entries.
	 *
	 * @param trial the recorded trial
	 * @return the received texts
	 */
	public static List<String> authorReceived(JsonNode trial)
	{
		List<String> received = new ArrayList<>();
		for (JsonNode text : trial.path("trial_activity").path("received"))
			received.add(text.asString());
		return received;
	}

	/**
	 * Returns the label of a child from its identity.
	 *
	 * @param child the child identity
	 * @return the label
	 */
	private static String label(String child)
	{
		return child.replaceFirst("^toolu_", "");
	}

	/**
	 * Sets the agent that performs a step when it is not the main agent.
	 *
	 * @param step the step
	 * @param by   the label of the child, or {@code null} for the main agent
	 */
	private static void setBy(ObjectNode step, String by)
	{
		if (by != null)
			step.put("by", by);
	}

	/**
	 * Prevents instantiation.
	 */
	private RecordedAnswerStories()
	{
	}
}
