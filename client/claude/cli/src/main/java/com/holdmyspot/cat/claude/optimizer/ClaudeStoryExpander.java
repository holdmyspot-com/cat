package com.holdmyspot.cat.claude.optimizer;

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
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/**
 * Expands a trial story into the activity that Claude records for it.
 * <p>
 * Claude records the main agent's messages as position markers without text, records a child's calls and messages
 * under the identity of the {@code Agent} call that started it, gives a child's shell command no exit status, and
 * hands the report of a child that the main agent waited for back inside a frame, which the received text holds and
 * the output of the {@code Agent} call does not.
 */
final class ClaudeStoryExpander
{
	/**
	 * Names this way of expanding a story.
	 */
	static final String FORM = "claude-story-1";
	private static final String ROOT = "root";
	private static final String NO_OUTPUT = "(Bash completed with no output)";
	private static final int TOKENS_BASE = 4000;
	private static final int DURATION_BASE_MS = 3000;
	private static final int DURATION_PER_TOOL_MS = 2000;
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final String trialId;
	private final List<SessionEvidence.Entry> entries = new ArrayList<>();
	private final List<String> received = new ArrayList<>();
	private final Map<String, Child> children = new HashMap<>();
	private final Map<String, Integer> positions = new HashMap<>();
	private boolean ranCommand;

	/**
	 * What the expansion knows about a child.
	 */
	private static final class Child
	{
		private final String label;
		private final String identity;
		private final String name;
		private final int agentIndex;
		private int toolUses;
		private long characters;

		/**
		 * Creates the record of a started child.
		 *
		 * @param label      the child's label in the story
		 * @param identity   the child's identity
		 * @param name       the child's name
		 * @param prompt     the child's assignment, which is the start of the characters that it handled
		 * @param agentIndex the index of the child's {@code Agent} call among the entries
		 */
		private Child(String label, String identity, String name, String prompt, int agentIndex)
		{
			this.label = label;
			this.identity = identity;
			this.name = name;
			this.agentIndex = agentIndex;
			characters = prompt.length();
		}
	}

	/**
	 * Expands a story.
	 *
	 * @param story   the story
	 * @param trialId the trial's identifier, from which the identities that Claude records are derived
	 * @return the activity
	 * @throws NullPointerException  if an argument is null
	 * @throws StoryRefusalException if Claude cannot record a step of the story. Claude records every step of the first
	 *                               delivery, so none is refused.
	 */
	static SessionEvidence expand(TrialStory story, String trialId) throws StoryRefusalException
	{
		requireThat(story, "story").isNotNull();
		requireThat(trialId, "trialId").isNotBlank();
		return new ClaudeStoryExpander(trialId).run(story);
	}

	/**
	 * Creates an expansion.
	 *
	 * @param trialId the trial's identifier
	 */
	private ClaudeStoryExpander(String trialId)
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
			for (StoryStep step : steps)
				expandStep(turn, step);
		}
		Duration slowest = Duration.ZERO;
		if (ranCommand)
			slowest = null;
		return new SessionEvidence(entries, received, new CommandSummary(slowest, 0));
	}

	/**
	 * Expands one step.
	 *
	 * @param turn the one-based turn
	 * @param step the step
	 */
	private void expandStep(int turn, StoryStep step)
	{
		switch (step)
		{
			case StoryStep.WriteMessage message -> writeMessage(turn, message);
			case StoryStep.RunCommand command -> runCommand(turn, command);
			case StoryStep.StartChild start -> startChild(turn, start);
			case StoryStep.ReceiveReply reply -> receiveReply(turn, reply);
		}
	}

	/**
	 * Records a message. Claude records the main agent's message without its text.
	 *
	 * @param turn    the one-based turn
	 * @param message the step
	 */
	private void writeMessage(int turn, StoryStep.WriteMessage message)
	{
		String agent = ROOT;
		String text = "";
		if (message.by() != null)
		{
			Child child = children.get(message.by());
			agent = child.identity;
			text = message.text();
			child.characters += message.text().length();
		}
		int position = positions.merge(turn + ":" + agent, 1, Integer::sum);
		entries.add(new SessionEvidence.Assistant(turn, agent, position, text));
	}

	/**
	 * Records a shell command. The main agent's command carries the exit status and output that Claude reports. A
	 * child's command carries no exit status, and its output is what the child received.
	 *
	 * @param turn    the one-based turn
	 * @param command the step
	 */
	private void runCommand(int turn, StoryStep.RunCommand command)
	{
		ranCommand = true;
		String result = command.output();
		if (command.exitStatus() != 0)
		{
			String detail = "";
			if (!command.output().isEmpty())
				detail = "\n" + command.output();
			result = "Exit code " + command.exitStatus() + detail;
		}
		else if (result.isEmpty())
			result = NO_OUTPUT;
		if (command.by() == null)
		{
			String output = command.output();
			if (command.exitStatus() != 0)
				output = result;
			entries.add(new SessionEvidence.Tool(turn, ROOT, "Bash", command.command(), true, command.exitStatus(),
				output));
		}
		else
		{
			Child child = children.get(command.by());
			child.toolUses += 1;
			child.characters += command.command().length() + command.output().length();
			entries.add(new SessionEvidence.Tool(turn, child.identity, "Bash", command.command(), true, null, result));
		}
		if (command.received() != null)
			result = command.received();
		received.add(result);
	}

	/**
	 * Records the start of a foreground child: the {@code Agent} call and the start of the child.
	 *
	 * @param turn  the one-based turn
	 * @param start the step
	 */
	private void startChild(int turn, StoryStep.StartChild start)
	{
		String identity = "toolu_" + StoryIdentities.base62(trialId, 0, start.child(), 24);
		String input = JSON.createObjectNode().put("description", start.name()).put("prompt", start.prompt()).
			put("run_in_background", false).toString();
		children.put(start.child(), new Child(start.child(), identity, start.name(), start.prompt(), entries.size()));
		entries.add(new SessionEvidence.Tool(turn, ROOT, "Agent", input, false, null, ""));
		entries.add(new SessionEvidence.ChildEvent(turn, ROOT, identity, start.name(),
			SessionEvidence.ChildEvent.Kind.STARTED, start.prompt()));
	}

	/**
	 * Records the report that the main agent received from a child. The output of the {@code Agent} call and the
	 * received child event hold the bare report, and the received text holds the report inside the hand-back frame.
	 *
	 * @param turn  the one-based turn
	 * @param reply the step
	 */
	private void receiveReply(int turn, StoryStep.ReceiveReply reply)
	{
		Child child = children.get(reply.child());
		child.characters += reply.text().length();
		SessionEvidence.Tool call = (SessionEvidence.Tool) entries.get(child.agentIndex);
		entries.set(child.agentIndex, new SessionEvidence.Tool(call.turn(), call.agent(), call.tool(), call.input(),
			call.command(), call.exitStatus(), reply.text()));
		entries.add(new SessionEvidence.ChildEvent(turn, ROOT, child.identity, child.name,
			SessionEvidence.ChildEvent.Kind.RECEIVED, reply.text()));
		received.add(frame(reply, child));
	}

	/**
	 * Returns the report inside the frame that Claude Code puts around the report of a foreground child.
	 *
	 * @param reply the step
	 * @param child the child that wrote the report
	 * @return the framed text
	 */
	private String frame(StoryStep.ReceiveReply reply, Child child)
	{
		String agentId = "a" + StoryIdentities.hex(trialId, 1, child.label, 16);
		long tokens = TOKENS_BASE + (child.characters + 3) / 4;
		long duration = DURATION_BASE_MS + (long) DURATION_PER_TOOL_MS * child.toolUses;
		if (reply.usage() != null)
		{
			tokens = reply.usage().subagentTokens();
			duration = reply.usage().durationMs();
		}
		return HandBackFrame.wrap(reply.text(), agentId, tokens, child.toolUses, duration);
	}
}
