package com.holdmyspot.cat.common.optimizer.report;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;

import java.nio.file.Path;
import java.util.List;
import java.util.StringJoiner;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What a command's result permits the host agent to do next for a campaign. The launcher derives it from the
 * campaign's stored state and from what the caller may do with the campaign, so that the host agent follows it and
 * never works out the next step from the words of a summary or a message.
 * <p>
 * Only {@link Operation#RUN} names a command. Every other operation leaves the campaign as it is until the user, the
 * process that runs the campaign or the session that owns it acts.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param operation what the host agent does next
 * @param command   the arguments of the launcher command that {@link Operation#RUN} runs, starting with the command's
 *                  name; empty for every other operation
 * @param decision  what {@link Operation#ASK} asks the user to decide, or {@code null} for every other operation
 */
public record Continuation(Operation operation, List<String> command, Decision decision)
{
	/**
	 * The continuation of a campaign that another process runs.
	 */
	public static final Continuation WAIT = new Continuation(Operation.WAIT, List.of(), null);
	/**
	 * The continuation of a campaign that the caller does not own.
	 */
	public static final Continuation RESUME_OWNER = new Continuation(Operation.RESUME_OWNER, List.of(), null);
	/**
	 * The continuation of a campaign that ended, and of a target that has no campaign.
	 */
	public static final Continuation REPORT = new Continuation(Operation.REPORT, List.of(), null);

	/**
	 * What the host agent does next.
	 */
	public enum Operation
	{
		/**
		 * Run the continuation's command now, without asking the user.
		 */
		RUN,
		/**
		 * Show the result and ask the user for the continuation's decision. No command runs until the user answers.
		 */
		ASK,
		/**
		 * Another process runs the campaign. Show the result and run nothing but {@code status} and {@code stop}.
		 */
		WAIT,
		/**
		 * Another session or the other harness owns the campaign. Show the result, whose message names the owner, and
		 * change nothing from this session.
		 */
		RESUME_OWNER,
		/**
		 * The campaign ended, or the target has no campaign. Show the result. No command continues it.
		 */
		REPORT
	}

	/**
	 * What the host agent asks the user to decide.
	 */
	public enum Decision
	{
		/**
		 * The result presents a proposal that the user may confirm, with a prompt certification scope, or answer with
		 * feedback.
		 */
		CONTRACT_CONFIRMATION,
		/**
		 * The result presents a proposal that cannot be confirmed as it is, so the user answers with feedback.
		 */
		CONTRACT_FEEDBACK,
		/**
		 * The user chooses one of the result's choices.
		 */
		CHOICE,
		/**
		 * The result lists no choice, and its description of what the campaign waits for names the way forward.
		 */
		DIRECTION
	}

	/**
	 * Creates a continuation.
	 *
	 * @param operation what the host agent does next
	 * @param command   the arguments of the launcher command that {@link Operation#RUN} runs, starting with the
	 *                  command's name; empty for every other operation
	 * @param decision  what {@link Operation#ASK} asks the user to decide, or {@code null} for every other operation
	 * @throws NullPointerException     if {@code operation} or {@code command} are null, {@code command} contains
	 *                                  null, or {@code decision} is null for {@link Operation#ASK}
	 * @throws IllegalArgumentException if {@code command} is empty for {@link Operation#RUN} or holds arguments for
	 *                                  another operation, an argument is blank, or {@code decision} is not null for an
	 *                                  operation other than {@link Operation#ASK}
	 */
	public Continuation
	{
		requireThat(operation, "operation").isNotNull();
		requireThat(command, "command").isNotNull();
		command = List.copyOf(command);
		for (String argument : command)
			requireThat(argument, "argument").isNotBlank();
		if (operation == Operation.RUN)
			requireThat(command, "command").isNotEmpty();
		else
			requireThat(command, "command").isEmpty();
		if (operation == Operation.ASK)
			requireThat(decision, "decision").isNotNull();
		else
			requireThat(decision, "decision").isNull();
	}

	/**
	 * Returns the continuation that runs a command.
	 *
	 * @param command the arguments of the launcher command, starting with the command's name
	 * @return the continuation
	 * @throws NullPointerException     if {@code command} is null or contains null
	 * @throws IllegalArgumentException if {@code command} is empty or an argument is blank
	 */
	public static Continuation run(List<String> command)
	{
		return new Continuation(Operation.RUN, command, null);
	}

	/**
	 * Returns the continuation that asks the user for a decision.
	 *
	 * @param decision what the user decides
	 * @return the continuation
	 * @throws NullPointerException if {@code decision} is null
	 */
	public static Continuation ask(Decision decision)
	{
		return new Continuation(Operation.ASK, List.of(), decision);
	}

	/**
	 * Returns the continuation that runs {@code continue}, which runs the next slice of a confirmed campaign.
	 *
	 * @param campaignId the campaign's identifier
	 * @return the continuation
	 * @throws NullPointerException     if {@code campaignId} is null
	 * @throws IllegalArgumentException if {@code campaignId} is blank
	 */
	public static Continuation continueCampaign(String campaignId)
	{
		return run(List.of("continue", campaignId));
	}

	/**
	 * Derives a campaign's continuation from its stored state.
	 * <p>
	 * Lint, a guard pilot or a contract author's work that a command left unfinished, and a proposal that waits to be
	 * presented, continue through {@code start} with the target, because only {@code start} runs and presents them.
	 * The work of a confirmed campaign that waits for nothing continues through {@code continue}. A pending decision
	 * is the user's, and a campaign that ended continues through nothing.
	 *
	 * @param campaign   the campaign
	 * @param unfinished {@code true} if a command left lint, the guard pilot or the contract author's work of the
	 *                   proposal that waits for confirmation unfinished
	 * @param choices    the answers that the user may give now
	 * @return the continuation
	 * @throws NullPointerException if {@code campaign} or {@code choices} are null
	 */
	public static Continuation of(Campaign campaign, boolean unfinished, List<ChoiceItem> choices)
	{
		requireThat(campaign, "campaign").isNotNull();
		requireThat(choices, "choices").isNotNull();
		if (campaign.lifecycle() != Lifecycle.ACTIVE)
			return REPORT;
		List<String> start = List.of("start", target(campaign.header()));
		if (unfinished)
			return run(start);
		if (campaign.pending() != null)
			return ask(decision(choices));
		if (!campaign.isConfirmed() || campaign.revisionRequested())
			return run(start);
		return continueCampaign(campaign.header().id());
	}

	/**
	 * Returns the decision that a campaign which waits for the user without presenting a proposal asks for.
	 *
	 * @param choices the answers that the user may give now
	 * @return {@link Decision#CHOICE} if a choice is listed, otherwise {@link Decision#DIRECTION}
	 * @throws NullPointerException if {@code choices} is null
	 */
	public static Decision decision(List<ChoiceItem> choices)
	{
		requireThat(choices, "choices").isNotNull();
		if (choices.isEmpty())
			return Decision.DIRECTION;
		return Decision.CHOICE;
	}

	/**
	 * Returns a campaign's target as {@code start} accepts it from the project root.
	 *
	 * @param header the campaign's header
	 * @return the target relative to the project root with {@code /} between its names, or the target's whole path if
	 *   it is not inside the project root
	 */
	private static String target(Header header)
	{
		Path target = header.target();
		if (!target.startsWith(header.root()) || target.equals(header.root()))
			return target.toString();
		StringJoiner names = new StringJoiner("/");
		for (Path name : header.root().relativize(target))
			names.add(name.toString());
		return names.toString();
	}

	/**
	 * Returns the continuation as a result's JSON carries it: the {@code operation}, the {@code command} as an array
	 * of arguments or null, and the {@code decision} or null.
	 *
	 * @param mapper the mapper that creates the nodes
	 * @return the JSON object
	 * @throws NullPointerException if {@code mapper} is null
	 */
	public ObjectNode toJson(JsonMapper mapper)
	{
		requireThat(mapper, "mapper").isNotNull();
		ObjectNode node = mapper.createObjectNode();
		node.put("operation", EnumNames.lowerCase(operation));
		if (runs())
		{
			ArrayNode arguments = node.putArray("command");
			for (String argument : command)
				arguments.add(argument);
		}
		else
			node.putNull("command");
		if (decision == null)
			node.putNull("decision");
		else
			node.put("decision", EnumNames.lowerCase(decision));
		return node;
	}

	/**
	 * Indicates whether the continuation runs a command.
	 *
	 * @return {@code true} if the operation is {@link Operation#RUN}
	 */
	public boolean runs()
	{
		return operation == Operation.RUN;
	}
}
