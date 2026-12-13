package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * A file whose text instructs an agent of a trial, with whether the trial's recorded events can show that an agent
 * did not receive it.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param source       the file as a contract names it: its path relative to the trial's project, with {@code /}
 *                     between names. It is text, not a path of this machine, because a contract may also name a
 *                     source that is no file of the project, whose text a trial's project copy then does not hold.
 * @param requiresRead {@code true} if an agent receives the text only by reading the file with a tool call, which
 *                     the trial's events record, so that events without such a call show that the agent did not
 *                     receive it; {@code false} if the harness can also deliver the text without a tool call, such
 *                     as when a session starts, which the events do not record
 */
public record Instruction(String source, boolean requiresRead)
{
	/**
	 * Creates an instruction.
	 *
	 * @param source       the file as a contract names it: its path relative to the trial's project, with {@code /}
	 *                     between names
	 * @param requiresRead {@code true} if an agent receives the text only by reading the file with a tool call;
	 *                     {@code false} if the harness can also deliver the text without a tool call
	 * @throws NullPointerException     if {@code source} is null
	 * @throws IllegalArgumentException if {@code source} is blank
	 */
	public Instruction
	{
		requireThat(source, "source").isNotBlank();
	}
}
