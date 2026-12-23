package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.contract.RecordedTrial;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Where a trial's recorded events first show an agent acting on a decision, and how much of the decision's
 * instructions the agent had received by then.
 * <p>
 * The components state only what the trial's events record. The {@linkplain #plausible() explanations} that those
 * events leave open are kept apart from them, and a cause that the events cannot show stays
 * {@linkplain #cause() unknown}.
 * <p>
 * The evidence of an {@linkplain Action action} and the call of a {@linkplain Read read} are recorded events that
 * hold a tool call's input and output as the trial recorded them, and {@code locate} does not know whether the trial
 * ran a held-out test case. That evidence must therefore enter neither the brief that a prompt author receives nor
 * the summary of a prompt certification failure, so that no text of a held-out trial reaches a session that shapes
 * a candidate. A {@linkplain #summary() summary} holds neither.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param decision       the affected decision, with the agent that made it and the instructions that govern it
 * @param observed       what the recorded events show of how the instructions reached that agent
 * @param action         the first affected action. For {@link Observation#MISSING_READ} and
 *                       {@link Observation#LATE_READ} it is the agent's first recorded action; otherwise it is the
 *                       agent's first recorded action after the agent had first read each instruction that it read.
 *                       It is the earliest action that those instructions could have affected, not the action that
 *                       broke a requirement, which may be this action or any later one. Empty if the events record
 *                       no action of the agent.
 * @param earlierActions how many actions the agent made before {@code action}. An agent makes them before it first
 *                       reads one of the instructions, so the events cannot show whether one of them already made
 *                       the decision.
 * @param received       what the agent received of each instruction, in the order of the decision's instructions
 */
public record FirstDeparture(AgentDecision decision, Observation observed, Optional<Action> action,
	int earlierActions, List<ReceivedText> received)
{
	/**
	 * A position after every recorded event of a trial, which stands for the first affected action of a departure
	 * whose events record no such action: every read comes before it, and every recorded action is earlier.
	 */
	private static final int END_OF_TRIAL = Integer.MAX_VALUE;

	/**
	 * Locates where a trial's recorded events first show an agent acting on a decision.
	 * <p>
	 * An agent's action is a tool call that reads none of the decision's instructions, a message that the agent wrote,
	 * or a child that it started or wrote to. The agent read an instruction with a tool call only if the call
	 * delivered text of the instruction: at least one non-blank line of that text if the call's input names the
	 * instruction's source, and every non-blank line otherwise. The delivered text, not the call's exit status,
	 * decides: a command that prints the instruction and then exits with a status other than 0 is a read. A call that
	 * names the source and returns none of its text, because it failed or because it changed the source's file, is
	 * therefore an action and no read. That text is the source's file as the trial's project held it when the trial
	 * started. A read delivered each line of the text that the call's output holds, with or without a line-number
	 * prefix, and that an agent of the trial received. Only when the project held no such file, so that the delivered
	 * lines cannot be counted, does the exit status decide: each call that names the source and records no exit
	 * status other than 0 is then a read.
	 * <p>
	 * The first affected action is the agent's first action after it had first read each instruction that it read at
	 * all, that is, the first action after the last of those first reads, because no earlier action could follow
	 * those instructions. It is not the action that broke a requirement: the events cannot show which action did, and
	 * it may be this action or any later one. When the agent never read an instruction that
	 * {@linkplain Instruction#requiresRead() requires a read}, or read one only after its last action, the first
	 * affected action is the agent's first action. When the events record no action of the agent, the departure has
	 * no first affected action and the events support no explanation, whatever the agent read.
	 *
	 * @param trial    the trial's record
	 * @param decision the decision
	 * @return the first departure
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the trial's project cannot be read
	 */
	public static FirstDeparture locate(RecordedTrial trial, AgentDecision decision) throws IOException
	{
		requireThat(trial, "trial").isNotNull();
		requireThat(decision, "decision").isNotNull();
		List<SessionEvidence.Entry> events = new ArrayList<>(trial.activity().entries());
		// The sort is stable, so the events of one turn keep the order in which the trial recorded them
		events.sort(Comparator.comparingInt(SessionEvidence.Entry::turn));
		List<InstructionReads> instructions = new ArrayList<>();
		Set<Integer> readOrders = new HashSet<>();
		for (Instruction instruction : decision.instructions())
		{
			InstructionReads reads = InstructionReads.of(trial, decision.recipient(), instruction, events);
			instructions.add(reads);
			for (Read read : reads.reads())
				readOrders.add(read.order());
		}
		List<Action> actions = actions(decision.recipient(), events, readOrders);
		if (actions.isEmpty())
		{
			Observation unrecorded = Observation.UNRECORDED_ACTION;
			if (readOrders.isEmpty())
				unrecorded = Observation.UNRECORDED_EVENTS;
			return new FirstDeparture(decision, unrecorded, Optional.empty(), 0,
				receivedBefore(END_OF_TRIAL, instructions));
		}

		boolean lacksRequiredRead = false;
		int lastFirstRead = 0;
		for (InstructionReads reads : instructions)
		{
			if (reads.instruction().requiresRead() && reads.reads().isEmpty())
				lacksRequiredRead = true;
			lastFirstRead = Math.max(lastFirstRead, reads.firstRead());
		}
		Action firstAction = actions.getFirst();
		if (lacksRequiredRead)
		{
			return new FirstDeparture(decision, Observation.MISSING_READ, Optional.of(firstAction), 0,
				receivedBefore(firstAction.order(), instructions));
		}
		int readPoint = lastFirstRead;
		Optional<Action> afterReads = actions.stream().
			filter(action -> action.order() > readPoint).
			findFirst();
		if (afterReads.isEmpty())
		{
			return new FirstDeparture(decision, Observation.LATE_READ, Optional.of(firstAction), 0,
				receivedBefore(firstAction.order(), instructions));
		}
		Action affected = afterReads.get();
		List<ReceivedText> received = receivedBefore(affected.order(), instructions);
		return new FirstDeparture(decision, observation(decision, received), afterReads, actions.indexOf(affected),
			received);
	}

	/**
	 * Locates where a trial's recorded events first show an agent acting on each of several decisions, and puts the
	 * earliest departure that the events support first.
	 *
	 * @param trial     the trial's record
	 * @param decisions the decisions
	 * @return one first departure per decision: those whose events {@linkplain #isSupported() support an explanation}
	 *   before the others, and within each of the two groups by the order of the first affected action, a departure
	 *   without one last; departures that are equal in both keep the order of {@code decisions}
	 * @throws NullPointerException if any of the arguments are null, or {@code decisions} contains null
	 * @throws IOException          if the trial's project cannot be read
	 */
	public static List<FirstDeparture> locate(RecordedTrial trial, List<AgentDecision> decisions) throws IOException
	{
		requireThat(trial, "trial").isNotNull();
		requireThat(decisions, "decisions").isNotNull();
		List<FirstDeparture> departures = new ArrayList<>();
		for (AgentDecision decision : decisions)
			departures.add(locate(trial, decision));
		// The sort is stable, so departures that are equal in both keep the order of their decisions
		departures.sort(Comparator.comparing(FirstDeparture::isSupported).
			reversed().
			thenComparingInt(departure -> departure.action().map(Action::order).orElse(END_OF_TRIAL)));
		return departures;
	}

	/**
	 * Creates a first departure.
	 *
	 * @param decision       the affected decision, with the agent that made it and the instructions that govern it
	 * @param observed       what the recorded events show of how the instructions reached that agent
	 * @param action         the first affected action, which is the earliest action that the instructions could
	 *                       have affected and not the action that broke a requirement, or empty if the events record
	 *                       no action of the agent
	 * @param earlierActions how many actions the agent made before {@code action}
	 * @param received       what the agent received of each instruction, in the order of the decision's instructions
	 * @throws NullPointerException     if any of the arguments are null, or {@code received} contains null
	 * @throws IllegalArgumentException if {@code earlierActions} is negative, or {@code received} does not hold one
	 *                                  entry per instruction of {@code decision}, in their order
	 */
	public FirstDeparture
	{
		requireThat(decision, "decision").isNotNull();
		requireThat(observed, "observed").isNotNull();
		requireThat(action, "action").isNotNull();
		requireThat(earlierActions, "earlierActions").isGreaterThanOrEqualTo(0);
		received = List.copyOf(received);
		requireThat(received.stream().map(ReceivedText::instruction).toList(), "received.instructions").
			isEqualTo(decision.instructions(), "decision.instructions()");
	}

	/**
	 * Returns the explanations of the departure that the recorded events leave open. They are possibilities to
	 * examine, not events that the trial recorded.
	 *
	 * @return the explanations that {@link #observed()} directs attention to, and {@link Explanation#TIMING} as well
	 *   if the agent acted before it had read the instructions, in the order of {@link Explanation}'s constants; empty
	 *   if the events support no explanation
	 */
	public Set<Explanation> plausible()
	{
		Set<Explanation> explanations = EnumSet.noneOf(Explanation.class);
		explanations.addAll(observed.explanations());
		if (earlierActions > 0 && !explanations.isEmpty())
			explanations.add(Explanation.TIMING);
		return Collections.unmodifiableSet(explanations);
	}

	/**
	 * Indicates whether the trial's recorded events support at least one explanation of the departure.
	 *
	 * @return {@code true} if {@link #plausible()} is not empty
	 */
	public boolean isSupported()
	{
		return !plausible().isEmpty();
	}

	/**
	 * Returns the cause that the recorded events attribute the departure to.
	 *
	 * @return the only plausible explanation; empty if the cause is unknown, because the events support no explanation
	 *   or cannot distinguish between several
	 */
	public Optional<Explanation> cause()
	{
		Set<Explanation> explanations = plausible();
		if (explanations.size() != 1)
			return Optional.empty();
		return explanations.stream().findFirst();
	}

	/**
	 * Returns the one factor to vary next on development test cases when the recorded events cannot distinguish
	 * between several explanations. Varying one factor while the others stay as they are lets a changed result be
	 * attributed to that factor.
	 *
	 * @return the first of several plausible explanations, in the order that guidance reaches a decision; empty if
	 *   the events support at most one explanation
	 */
	public Optional<Explanation> nextComparison()
	{
		Set<Explanation> explanations = plausible();
		if (explanations.size() < 2)
			return Optional.empty();
		return explanations.stream().findFirst();
	}

	/**
	 * Returns the facts of the departure without its recorded events, so that they may enter a prompt author's brief.
	 *
	 * @return the summary
	 */
	public Summary summary()
	{
		return new Summary(decision.requirement(), decision.recipient(), observed,
			action.map(value -> new ActionPosition(value.order(), value.turn())), earlierActions,
			List.copyOf(plausible()), cause(), nextComparison());
	}

	/**
	 * Returns the actions of an agent.
	 *
	 * @param agent      the agent
	 * @param events     the trial's recorded events, in order
	 * @param readOrders the one-based positions of the events with which the agent read an instruction of the
	 *                   decision
	 * @return the actions, in order
	 */
	private static List<Action> actions(String agent, List<SessionEvidence.Entry> events, Set<Integer> readOrders)
	{
		List<Action> actions = new ArrayList<>();
		for (int index = 0; index < events.size(); ++index)
		{
			SessionEvidence.Entry event = events.get(index);
			int order = index + 1;
			if (!event.agent().equals(agent) || readOrders.contains(order))
				continue;
			boolean isAction = switch (event)
			{
				case SessionEvidence.Tool _ -> true;
				case SessionEvidence.Assistant _ -> true;
				case SessionEvidence.ChildEvent child -> switch (child.kind())
				{
					case STARTED, SENT -> true;
					case RECEIVED, ENDED -> false;
				};
				case SessionEvidence.Hook _ -> false;
				case SessionEvidence.CommandEnd _ -> false;
			};
			if (isAction)
				actions.add(new Action(order, event));
		}
		return actions;
	}

	/**
	 * Returns what an agent had received of each of a decision's instructions before an event.
	 *
	 * @param order        the one-based position of the event among the trial's recorded events, or
	 *                     {@link #END_OF_TRIAL} to count what the agent received in the whole trial
	 * @param instructions the agent's reads of each of the decision's instructions, in their order
	 * @return what the agent had received, in the order of {@code instructions}
	 */
	private static List<ReceivedText> receivedBefore(int order, List<InstructionReads> instructions)
	{
		List<ReceivedText> received = new ArrayList<>();
		for (InstructionReads reads : instructions)
			received.add(reads.before(order));
		return received;
	}

	/**
	 * Returns what the recorded events show for an agent that acted after the first read of each instruction that it
	 * read.
	 *
	 * @param decision the affected decision
	 * @param received what the agent had received of each of the decision's instructions before it acted
	 * @return {@link Observation#TRUNCATED_TEXT} if the agent read an instruction whose text is known and had
	 *   received only part of it; otherwise {@link Observation#UNRECORDED_DELIVERY} if the agent read one of the
	 *   instructions with no tool call or the text of one is unknown; otherwise
	 *   {@link Observation#CONFLICTING_INSTRUCTIONS} if the instructions were found to direct the decision
	 *   differently, and {@link Observation#COMPLETE_TEXT} if they were not
	 */
	private static Observation observation(AgentDecision decision, List<ReceivedText> received)
	{
		boolean deliveryRecorded = true;
		for (ReceivedText text : received)
		{
			boolean textKnown = text.revision().isPresent();
			boolean wasRead = !text.reads().isEmpty();
			if (wasRead && textKnown && text.receivedLines() < text.lines())
				return Observation.TRUNCATED_TEXT;
			if (!wasRead || !textKnown)
				deliveryRecorded = false;
		}
		if (!deliveryRecorded)
			return Observation.UNRECORDED_DELIVERY;
		if (decision.conflicting())
			return Observation.CONFLICTING_INSTRUCTIONS;
		return Observation.COMPLETE_TEXT;
	}

	/**
	 * What a trial's recorded events show of how a decision's instructions reached the agent that made it.
	 */
	public enum Observation
	{
		/**
		 * The events record nothing that the agent did, so they show neither a read nor the absence of one. No
		 * explanation follows.
		 */
		UNRECORDED_EVENTS,
		/**
		 * The events record that the agent read at least one of the instructions and record no action of the agent,
		 * so they show nothing that the agent did with what it read. No explanation follows.
		 */
		UNRECORDED_ACTION,
		/**
		 * The events record what the agent did, but not whether an instruction reached it: the harness can deliver the
		 * instruction without a tool call and the agent read it with none, or the trial's project did not hold the
		 * instruction's file when the trial started, so its text is unknown. No explanation follows.
		 */
		UNRECORDED_DELIVERY,
		/**
		 * The agent acted and never read an instruction that it receives only by reading it: none of its tool calls
		 * delivered text of that instruction. This directs attention to routing.
		 */
		MISSING_READ(Explanation.ROUTING),
		/**
		 * The agent acted, and first read an instruction only after its last action. This directs attention to timing.
		 */
		LATE_READ(Explanation.TIMING),
		/**
		 * The agent had received only part of an instruction's text when it made the first affected action. This
		 * directs attention to delivery.
		 */
		TRUNCATED_TEXT(Explanation.DELIVERY),
		/**
		 * The agent had received the whole text of every instruction when it made the first affected action, and the
		 * instructions direct the decision differently. This directs attention to precedence.
		 */
		CONFLICTING_INSTRUCTIONS(Explanation.PRECEDENCE),
		/**
		 * The agent had received the whole text of every instruction when it made the first affected action. This
		 * directs attention to ambiguity, interactions and placement, which the events cannot tell apart.
		 */
		COMPLETE_TEXT(Explanation.AMBIGUITY, Explanation.INTERACTIONS, Explanation.PLACEMENT);

		private final Set<Explanation> explanations;

		/**
		 * Creates an observation.
		 *
		 * @param explanations the explanations that the observation directs attention to
		 */
		Observation(Explanation... explanations)
		{
			this.explanations = Set.of(explanations);
		}

		/**
		 * Returns the explanations that the observation directs attention to.
		 *
		 * @return the explanations; empty if the observation supports none, so that the cause stays unknown
		 */
		public Set<Explanation> explanations()
		{
			return explanations;
		}
	}

	/**
	 * A possible explanation of a departure, named after what to examine. The constants are in the order that
	 * guidance reaches a decision.
	 */
	public enum Explanation
	{
		/**
		 * Nothing directed the agent to read the instruction.
		 */
		ROUTING,
		/**
		 * The agent read the instruction after the action that the instruction governs.
		 */
		TIMING,
		/**
		 * The agent received less than the instruction's whole text.
		 */
		DELIVERY,
		/**
		 * Nothing told the agent which of two instructions prevails.
		 */
		PRECEDENCE,
		/**
		 * The instruction's wording permits the action that the agent took.
		 */
		AMBIGUITY,
		/**
		 * Other guidance that the agent received changes how it applied the instruction.
		 */
		INTERACTIONS,
		/**
		 * The instruction stands where the agent does not connect it with the decision.
		 */
		PLACEMENT
	}

	/**
	 * The facts of a first departure that hold no recorded tool input or output, no message and no file's content.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param requirementId  the identifier of the requirement that the affected decision concerns
	 * @param agent          the agent that made the decision
	 * @param observed       what the recorded events show of how the instructions reached that agent
	 * @param actionPosition where the {@linkplain FirstDeparture#action() first affected action} stands; empty if the
	 *                       events record no action of the agent
	 * @param earlierActions how many actions the agent made before the first affected action
	 * @param plausible      the {@linkplain FirstDeparture#plausible() explanations} that the events leave open
	 * @param cause          the {@linkplain FirstDeparture#cause() cause}; empty if it is unknown
	 * @param nextComparison the {@linkplain FirstDeparture#nextComparison() factor to vary next}; empty if the events
	 *                       support at most one explanation
	 */
	public record Summary(String requirementId, String agent, Observation observed,
		Optional<ActionPosition> actionPosition, int earlierActions, List<Explanation> plausible,
		Optional<Explanation> cause, Optional<Explanation> nextComparison)
	{
		/**
		 * Creates a summary.
		 *
		 * @param requirementId  the identifier of the requirement that the affected decision concerns
		 * @param agent          the agent that made the decision
		 * @param observed       what the recorded events show of how the instructions reached that agent
		 * @param actionPosition where the first affected action stands; empty if the events record no action
		 * @param earlierActions how many actions the agent made before the first affected action
		 * @param plausible      the explanations that the events leave open, in the order of {@link Explanation}'s
		 *                       constants
		 * @param cause          the cause; empty if it is unknown
		 * @param nextComparison the factor to vary next; empty if the events support at most one explanation
		 * @throws NullPointerException     if any of the arguments are null, or {@code plausible} contains null
		 * @throws IllegalArgumentException if {@code requirementId} or {@code agent} are blank, or
		 *                                  {@code earlierActions} is negative
		 */
		public Summary
		{
			requireThat(requirementId, "requirementId").isNotBlank();
			requireThat(agent, "agent").isNotBlank();
			requireThat(observed, "observed").isNotNull();
			requireThat(actionPosition, "actionPosition").isNotNull();
			requireThat(earlierActions, "earlierActions").isGreaterThanOrEqualTo(0);
			plausible = List.copyOf(plausible);
			requireThat(cause, "cause").isNotNull();
			requireThat(nextComparison, "nextComparison").isNotNull();
		}
	}

	/**
	 * Where a recorded action stands in its trial.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param order the one-based position of the action among the trial's recorded events, ordered by turn and within a
	 *              turn as recorded
	 * @param turn  the one-based turn in which the agent made the action
	 */
	public record ActionPosition(int order, int turn)
	{
		/**
		 * Creates a position.
		 *
		 * @param order the one-based position of the action among the trial's recorded events
		 * @param turn  the one-based turn in which the agent made the action
		 * @throws IllegalArgumentException if {@code order} or {@code turn} are less than 1
		 */
		public ActionPosition
		{
			requireThat(order, "order").isGreaterThanOrEqualTo(1);
			requireThat(turn, "turn").isGreaterThanOrEqualTo(1);
		}
	}

	/**
	 * A recorded action of an agent.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param order    the one-based position of the action among the trial's recorded events, ordered by turn and
	 *                 within a turn as recorded
	 * @param evidence the event that records the action, such as a tool call with its input and output
	 */
	public record Action(int order, SessionEvidence.Entry evidence)
	{
		/**
		 * Creates an action.
		 *
		 * @param order    the one-based position of the action among the trial's recorded events
		 * @param evidence the event that records the action
		 * @throws NullPointerException     if {@code evidence} is null
		 * @throws IllegalArgumentException if {@code order} is less than 1
		 */
		public Action
		{
			requireThat(order, "order").isGreaterThanOrEqualTo(1);
			requireThat(evidence, "evidence").isNotNull();
		}

		/**
		 * Returns the turn in which the agent made the action.
		 *
		 * @return the one-based turn
		 */
		public int turn()
		{
			return evidence.turn();
		}
	}

	/**
	 * A tool call with which an agent read an instruction: a call that delivered text of the instruction, whatever its
	 * exit status, or, if the instruction's text is unknown, a call that names the instruction's source and records
	 * no exit status other than 0.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param order the one-based position of the call among the trial's recorded events, ordered by turn and within
	 *              a turn as recorded
	 * @param call  the tool call
	 * @param lines how many of the instruction's non-blank lines the call delivered; 0 only if the instruction's
	 *              text is unknown, so that its lines cannot be counted
	 */
	public record Read(int order, SessionEvidence.Tool call, int lines)
	{
		/**
		 * Creates a read.
		 *
		 * @param order the one-based position of the call among the trial's recorded events
		 * @param call  the tool call
		 * @param lines how many of the instruction's non-blank lines the call delivered
		 * @throws NullPointerException     if {@code call} is null
		 * @throws IllegalArgumentException if {@code order} is less than 1, or {@code lines} is negative
		 */
		public Read
		{
			requireThat(order, "order").isGreaterThanOrEqualTo(1);
			requireThat(call, "call").isNotNull();
			requireThat(lines, "lines").isGreaterThanOrEqualTo(0);
		}
	}

	/**
	 * What an agent received of one instruction's text.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param instruction   the instruction
	 * @param revision      the SHA-256 digest, in hexadecimal, of the instruction's text as the trial's project held
	 *                      it when the trial started; empty if the project then held no such file
	 * @param lines         how many non-blank lines that text has; 0 if the project held no such file
	 * @param reads         the tool calls with which the agent read the instruction, in the order that it made them,
	 *                      including those that followed the first affected action
	 * @param receivedLines how many of the text's non-blank lines the agent's reads had delivered before the first
	 *                      affected action, or in the whole trial if the events record no such action
	 */
	public record ReceivedText(Instruction instruction, Optional<String> revision, int lines, List<Read> reads,
		int receivedLines)
	{
		/**
		 * Creates the record of what an agent received of one instruction's text.
		 *
		 * @param instruction   the instruction
		 * @param revision      the SHA-256 digest, in hexadecimal, of the instruction's text as the trial's project
		 *                      held it when the trial started; empty if the project then held no such file
		 * @param lines         how many non-blank lines that text has; 0 if the project held no such file
		 * @param reads         the tool calls with which the agent read the instruction, in the order that it made
		 *                      them
		 * @param receivedLines how many of the text's non-blank lines the agent's reads had delivered before the
		 *                      first affected action, or in the whole trial if the events record no such action
		 * @throws NullPointerException     if {@code instruction}, {@code revision} or {@code reads} are null, or
		 *                                  {@code reads} contains null
		 * @throws IllegalArgumentException if {@code lines} is negative, or {@code receivedLines} is negative or
		 *                                  greater than {@code lines}
		 */
		public ReceivedText
		{
			requireThat(instruction, "instruction").isNotNull();
			requireThat(revision, "revision").isNotNull();
			requireThat(lines, "lines").isGreaterThanOrEqualTo(0);
			reads = List.copyOf(reads);
			requireThat(receivedLines, "receivedLines").isBetween(0, true, lines, true);
		}
	}

	/**
	 * The reads of one instruction by the agent that makes a decision.
	 *
	 * @param instruction the instruction
	 * @param revision    the SHA-256 digest, in hexadecimal, of the instruction's text as the trial's project held it
	 *                    when the trial started; empty if the project then held no such file
	 * @param lines       the non-blank lines of that text without trailing whitespace, in order; empty if the project
	 *                    held no such file
	 * @param reads       the tool calls with which the agent read the instruction, in the order that it made them
	 * @param delivered   for each of {@code reads}, the positions in {@code lines} of the lines that the read
	 *                    delivered
	 */
	private record InstructionReads(Instruction instruction, Optional<String> revision, List<String> lines,
		List<Read> reads, List<BitSet> delivered)
	{
		/**
		 * Finds an agent's reads of an instruction among a trial's events.
		 *
		 * @param trial       the trial's record
		 * @param agent       the agent
		 * @param instruction the instruction
		 * @param events      the trial's recorded events, in order
		 * @return the reads
		 * @throws IOException if the trial's project cannot be read
		 */
		static InstructionReads of(RecordedTrial trial, String agent, Instruction instruction,
			List<SessionEvidence.Entry> events) throws IOException
		{
			Optional<String> text = initialText(trial, instruction.source());
			Optional<String> revision = text.map(value -> Sha256.of(value.getBytes(UTF_8)).hex());
			List<String> lines = new ArrayList<>();
			for (String line : text.orElse("").split("\n", -1))
			{
				String stripped = line.stripTrailing();
				if (!stripped.isEmpty())
					lines.add(stripped);
			}
			// A source is named where no character of a longer file name surrounds it, so that
			// `my-rules/safety.md` and `rules/safety.md.bak` do not name `rules/safety.md`
			Pattern source = Pattern.compile("(?<![\\w.-])" + Pattern.quote(portable(instruction.source())) +
				"(?![\\w-]|\\.\\w)");
			List<Read> reads = new ArrayList<>();
			List<BitSet> delivered = new ArrayList<>();
			for (int index = 0; index < events.size(); ++index)
			{
				if (!(events.get(index) instanceof SessionEvidence.Tool call) || !call.agent().equals(agent))
					continue;
				boolean namesSource = source.matcher(portable(call.input())).find();
				// Comparing every line of an output is costly, so it is done only for an output that can hold the text
				boolean mayHoldText = !lines.isEmpty() && (namesSource || call.output().contains(lines.getFirst()));
				BitSet callDelivered = new BitSet();
				if (mayHoldText)
				{
					Set<String> received = trial.receivedLines(call.output());
					for (int line = 0; line < lines.size(); ++line)
					{
						if (received.contains(lines.get(line)))
							callDelivered.set(line);
					}
				}
				// The text that a call returned decides, not its exit status: a command that prints the instruction and
				// then fails on another argument gave the agent the instruction, while a call that names the source and
				// returns none of its text, such as one that the harness refused or one that changed the file, did not.
				// The lines of an unknown text cannot be counted, so there the name and the exit status decide.
				boolean isRead;
				if (lines.isEmpty())
					isRead = namesSource && (call.exitStatus() == null || call.exitStatus() == 0);
				else if (namesSource)
					isRead = !callDelivered.isEmpty();
				else
					isRead = callDelivered.cardinality() == lines.size();
				if (!isRead)
					continue;
				reads.add(new Read(index + 1, call, callDelivered.cardinality()));
				delivered.add(callDelivered);
			}
			return new InstructionReads(instruction, revision, lines, reads, delivered);
		}

		/**
		 * Returns an instruction's text as a trial's project held it when the trial started.
		 *
		 * @param trial  the trial's record
		 * @param source the instruction's source, as a contract names it
		 * @return the text, or empty if the source is no file of that project
		 * @throws IOException if the trial's project cannot be read
		 */
		private static Optional<String> initialText(RecordedTrial trial, String source) throws IOException
		{
			try
			{
				return trial.initial(source);
			}
			catch (InvalidPathException _)
			{
				// A contract may name a source that is no path of this machine, such as a link
				return Optional.empty();
			}
		}

		/**
		 * Returns text in which every path uses single {@code /} separators, so that a source that a contract writes
		 * with {@code /} is found in a tool input that writes it with backslashes, also when the input escapes them.
		 *
		 * @param text the text
		 * @return the text with each run of {@code /} and backslashes replaced by one {@code /}
		 */
		private static String portable(String text)
		{
			return text.replaceAll("[/\\\\]+", "/");
		}

		/**
		 * Returns the position of the agent's first read of the instruction.
		 *
		 * @return the one-based position among the trial's recorded events, or 0 if the agent never read the
		 *   instruction
		 */
		int firstRead()
		{
			if (reads.isEmpty())
				return 0;
			return reads.getFirst().order();
		}

		/**
		 * Returns what the agent had received of the instruction's text before an event.
		 *
		 * @param order the one-based position of the event among the trial's recorded events
		 * @return what the agent had received, counting each line once however many reads delivered it
		 */
		ReceivedText before(int order)
		{
			BitSet received = new BitSet();
			for (int index = 0; index < reads.size(); ++index)
			{
				if (reads.get(index).order() < order)
					received.or(delivered.get(index));
			}
			return new ReceivedText(instruction, revision, lines.size(), reads, received.cardinality());
		}
	}
}
