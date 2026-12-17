package com.holdmyspot.cat.codex.optimizer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.evidence.CommandSummary;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryIdentities;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryRefusalException;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryStep;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Expands a trial story into the activity that Codex records for it.
 * <p>
 * Codex records a child's assignment, the text of a child's end and every message that the main agent sends a child
 * only in encrypted form, so the expansion drops those texts the way Codex does. It records the main agent's messages
 * as position markers without text, names a child by its thread, and records a shell command as the command that the
 * app-server ran: {@code /bin/bash -lc} and the script, quoted when the shell would otherwise read part of it.
 */
final class CodexStoryExpander
{
	/**
	 * Names this way of expanding a story.
	 */
	static final String FORM = "codex-story-1";
	private static final String ROOT = "root";
	private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9_@%+=:,./-]+");

	private final String trialId;
	private final List<SessionEvidence.Entry> entries = new ArrayList<>();
	private final List<String> received = new ArrayList<>();
	private final Map<String, Child> children = new HashMap<>();
	private final Map<String, Integer> positions = new HashMap<>();
	/**
	 * The index, in the turn that is expanding, of the last message of each child that the main agent receives a reply
	 * from, after which Codex records the child's end.
	 */
	private final Map<String, Integer> endsAfter = new HashMap<>();
	private final Set<String> ended = new HashSet<>();
	private boolean ranCommand;

	/**
	 * What the expansion knows about a child.
	 *
	 * @param thread the child's thread identity
	 * @param path   the child's agent path, or an empty string
	 */
	private record Child(String thread, String path)
	{
	}

	/**
	 * Expands a story.
	 *
	 * @param story   the story
	 * @param trialId the trial's identifier, from which the identities that Codex records are derived
	 * @return the activity
	 * @throws NullPointerException  if an argument is null
	 * @throws StoryRefusalException if Codex cannot record a step of the story. Codex records every step of the first
	 *                               delivery, so none is refused.
	 */
	static SessionEvidence expand(TrialStory story, String trialId) throws StoryRefusalException
	{
		requireThat(story, "story").isNotNull();
		requireThat(trialId, "trialId").isNotBlank();
		return new CodexStoryExpander(trialId).run(story);
	}

	/**
	 * Creates an expansion.
	 *
	 * @param trialId the trial's identifier
	 */
	private CodexStoryExpander(String trialId)
	{
		this.trialId = trialId;
	}

	/**
	 * Expands every turn of a story.
	 *
	 * @param story the story
	 * @return the activity
	 */
	private SessionEvidence run(TrialStory story)
	{
		int turn = 0;
		for (List<StoryStep> steps : story.turns())
		{
			turn += 1;
			endsAfter.clear();
			Set<String> replying = new HashSet<>();
			for (StoryStep step : steps)
			{
				if (step instanceof StoryStep.ReceiveReply reply)
					replying.add(reply.child());
			}
			for (int i = 0; i < steps.size(); i += 1)
			{
				if (steps.get(i) instanceof StoryStep.WriteMessage message && replying.contains(message.by()))
					endsAfter.put(message.by(), i);
			}
			for (int i = 0; i < steps.size(); i += 1)
				expandStep(turn, steps.get(i), i);
		}
		Duration slowest = Duration.ZERO;
		if (ranCommand)
			slowest = null;
		return new SessionEvidence(entries, received, new CommandSummary(slowest, 0));
	}

	/**
	 * Expands one step.
	 *
	 * @param turn  the one-based turn
	 * @param step  the step
	 * @param index the step's index in the turn
	 */
	private void expandStep(int turn, StoryStep step, int index)
	{
		switch (step)
		{
			case StoryStep.WriteMessage message -> writeMessage(turn, message, index);
			case StoryStep.RunCommand command -> runCommand(turn, command);
			case StoryStep.StartChild start -> startChild(turn, start);
			case StoryStep.ReceiveReply reply -> receiveReply(turn, reply);
		}
	}

	/**
	 * Returns the agent that performs a step.
	 *
	 * @param by the child's label, or {@code null} for the main agent
	 * @return the agent's name in the activity
	 */
	private String agent(String by)
	{
		if (by == null)
			return ROOT;
		return children.get(by).thread();
	}

	/**
	 * Records a message. Codex records the main agent's message without its text.
	 *
	 * @param turn    the one-based turn
	 * @param message the step
	 * @param index   the step's index in the turn
	 */
	private void writeMessage(int turn, StoryStep.WriteMessage message, int index)
	{
		String agent = agent(message.by());
		String text = "";
		if (message.by() != null)
			text = message.text();
		int position = positions.merge(turn + ":" + agent, 1, Integer::sum);
		entries.add(new SessionEvidence.Assistant(turn, agent, position, text));
		Integer last = endsAfter.get(message.by());
		if (last != null && last == index)
			end(turn, message.by());
	}

	/**
	 * Records the end of a child, once.
	 *
	 * @param turn  the one-based turn
	 * @param label the child's label
	 */
	private void end(int turn, String label)
	{
		if (!ended.add(label))
			return;
		Child child = children.get(label);
		entries.add(new SessionEvidence.ChildEvent(turn, ROOT, child.thread(), child.path(),
			SessionEvidence.ChildEvent.Kind.ENDED, ""));
	}

	/**
	 * Records a shell command as the command that the app-server ran.
	 *
	 * @param turn    the one-based turn
	 * @param command the step
	 */
	private void runCommand(int turn, StoryStep.RunCommand command)
	{
		ranCommand = true;
		entries.add(new SessionEvidence.Tool(turn, agent(command.by()), "commandExecution",
			"/bin/bash -lc " + quote(command.command()), true, command.exitStatus(), command.output()));
		if (command.received() != null)
			received.add(command.received());
		else
			received.add(command.output());
	}

	/**
	 * Records the start of a child: the start, with no text, and the {@code spawn_agent} call.
	 *
	 * @param turn  the one-based turn
	 * @param start the step
	 */
	private void startChild(int turn, StoryStep.StartChild start)
	{
		Child child = new Child(StoryIdentities.uuid(trialId, 0, start.child()), start.name());
		children.put(start.child(), child);
		entries.add(new SessionEvidence.ChildEvent(turn, ROOT, child.thread(), child.path(),
			SessionEvidence.ChildEvent.Kind.STARTED, ""));
		entries.add(new SessionEvidence.Tool(turn, ROOT, "spawn_agent", "", false, null, ""));
	}

	/**
	 * Records the message that the main agent received from a child, after the end of the child if it has not ended.
	 *
	 * @param turn  the one-based turn
	 * @param reply the step
	 */
	private void receiveReply(int turn, StoryStep.ReceiveReply reply)
	{
		Child child = children.get(reply.child());
		end(turn, reply.child());
		entries.add(new SessionEvidence.ChildEvent(turn, ROOT, child.thread(), child.path(),
			SessionEvidence.ChildEvent.Kind.RECEIVED, "Message Type: FINAL_ANSWER\nTask name: /root\nSender: " +
			child.path() + "\nPayload:\n" + reply.text()));
	}

	/**
	 * Quotes a script as the shell quotes a word: unchanged if every character is safe, and otherwise between single
	 * quotes with each single quote written as {@code '\''}.
	 *
	 * @param script the script
	 * @return the quoted script
	 */
	private static String quote(String script)
	{
		if (SAFE.matcher(script).matches())
			return script;
		return "'" + script.replace("'", "'\\''") + "'";
	}
}
