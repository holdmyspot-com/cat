package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * A decision that an agent of a trial makes under instructions: the requirement that the decision must meet, the
 * agent that makes it and the instructions that tell the agent how to make it.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param requirement  the identifier of the requirement that the decision must meet
 * @param recipient    the agent that makes the decision and so must have received its instructions: the name of the
 *                     trial's main agent or the identity of a child, as the trial's events name their actors. Each
 *                     agent has its own context, so what another agent read does not count for this one.
 * @param instructions the instructions that govern the decision, each source once
 * @param conflicting  {@code true} if the instructions were found to direct the decision differently, as when a
 *                     prompt author's reported conflict quotes them against each other; {@code false} if no such
 *                     finding exists. A trial's events cannot show it, so the caller states it.
 */
public record AgentDecision(String requirement, String recipient, List<Instruction> instructions, boolean conflicting)
{
	/**
	 * Creates a decision.
	 *
	 * @param requirement  the identifier of the requirement that the decision must meet
	 * @param recipient    the agent that makes the decision: the name of the trial's main agent or the identity of a
	 *                     child, as the trial's events name their actors
	 * @param instructions the instructions that govern the decision, each source once
	 * @param conflicting  {@code true} if the instructions were found to direct the decision differently
	 * @throws NullPointerException     if {@code requirement}, {@code recipient} or {@code instructions} are null, or
	 *                                  {@code instructions} contains null
	 * @throws IllegalArgumentException if {@code requirement} or {@code recipient} are blank, {@code instructions} is
	 *                                  empty or names a source twice, or {@code conflicting} is {@code true} for
	 *                                  fewer than two instructions
	 */
	public AgentDecision
	{
		requireThat(requirement, "requirement").isNotBlank();
		requireThat(recipient, "recipient").isNotBlank();
		instructions = List.copyOf(instructions);
		requireThat(instructions, "instructions").isNotEmpty();
		requireThat(instructions.stream().map(Instruction::source).toList(), "instructions.sources").
			doesNotContainDuplicates();
		if (conflicting)
			requireThat(instructions, "instructions").size().isGreaterThanOrEqualTo(2);
	}
}
