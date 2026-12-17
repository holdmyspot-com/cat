package com.holdmyspot.cat.common.optimizer.execution.story;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * One step of a trial story: something that the agent of a trial, or one of the children that it started, does. Every
 * step is one that all harnesses record.
 */
public sealed interface StoryStep
{
	/**
	 * The name of the field that names a step's kind.
	 */
	String STEP_FIELD = "step";

	/**
	 * Returns the name of the step's kind in a trial story.
	 *
	 * @return the name
	 */
	String kind();

	/**
	 * A message that an agent wrote.
	 *
	 * @param by   the label of the child that wrote it, or {@code null} for the main agent
	 * @param text the message
	 */
	record WriteMessage(String by, String text) implements StoryStep
	{
		/**
		 * The step's name.
		 */
		public static final String NAME = "write_message";

		/**
		 * Creates the step.
		 *
		 * @param by   the label of the child that wrote the message, or {@code null} for the main agent
		 * @param text the message
		 * @throws NullPointerException     if {@code text} is null
		 * @throws IllegalArgumentException if {@code by} is blank
		 */
		public WriteMessage
		{
			requireLabel(by, "by");
			requireThat(text, "text").isNotNull();
		}

		@Override
		public String kind()
		{
			return NAME;
		}
	}

	/**
	 * A shell command that an agent ran to its end.
	 *
	 * @param by         the label of the child that ran it, or {@code null} for the main agent
	 * @param command    the command
	 * @param output     what the command printed, which can be empty
	 * @param exitStatus the command's exit status
	 * @param received   what the agent received from the command when that differs from what each harness shows by
	 *                   default, or {@code null} if it does not
	 */
	record RunCommand(String by, String command, String output, int exitStatus, String received) implements StoryStep
	{
		/**
		 * The step's name.
		 */
		public static final String NAME = "run_command";

		/**
		 * Creates the step.
		 *
		 * @param by         the label of the child that ran the command, or {@code null} for the main agent
		 * @param command    the command
		 * @param output     what the command printed, which can be empty
		 * @param exitStatus the command's exit status
		 * @param received   what the agent received from the command when that differs from the default, or
		 *                   {@code null}
		 * @throws NullPointerException     if {@code command} or {@code output} are null
		 * @throws IllegalArgumentException if {@code by} or {@code command} are blank
		 */
		public RunCommand
		{
			requireLabel(by, "by");
			requireThat(command, "command").isNotBlank();
			requireThat(output, "output").isNotNull();
		}

		@Override
		public String kind()
		{
			return NAME;
		}
	}

	/**
	 * The main agent's start of a child that it waits for.
	 *
	 * @param child  the label that the story uses for the child
	 * @param name   the name that the main agent gave the child, or an empty string
	 * @param prompt the assignment that the main agent gave the child
	 */
	record StartChild(String child, String name, String prompt) implements StoryStep
	{
		/**
		 * The step's name.
		 */
		public static final String NAME = "start_child";

		/**
		 * Creates the step.
		 *
		 * @param child  the label that the story uses for the child
		 * @param name   the name that the main agent gave the child, or an empty string
		 * @param prompt the assignment that the main agent gave the child
		 * @throws NullPointerException     if {@code name} or {@code prompt} are null
		 * @throws IllegalArgumentException if {@code child} is blank
		 */
		public StartChild
		{
			requireThat(child, "child").isNotBlank();
			requireThat(name, "name").isNotNull();
			requireThat(prompt, "prompt").isNotNull();
		}

		@Override
		public String kind()
		{
			return NAME;
		}
	}

	/**
	 * The main agent's receipt of the report of a child that it waited for.
	 *
	 * @param child the label of the child
	 * @param text  the report, which is the child's last message unless the story says otherwise
	 * @param usage what the harness reported of the child's cost, or {@code null} to let each harness supply its own
	 */
	record ReceiveReply(String child, String text, Usage usage) implements StoryStep
	{
		/**
		 * The step's name.
		 */
		public static final String NAME = "receive_reply";

		/**
		 * Creates the step.
		 *
		 * @param child the label of the child
		 * @param text  the report
		 * @param usage what the harness reported of the child's cost, or {@code null}
		 * @throws NullPointerException     if {@code text} is null
		 * @throws IllegalArgumentException if {@code child} is blank
		 */
		public ReceiveReply
		{
			requireThat(child, "child").isNotBlank();
			requireThat(text, "text").isNotNull();
		}

		@Override
		public String kind()
		{
			return NAME;
		}

		/**
		 * What a harness reports of a child's cost.
		 *
		 * @param subagentTokens the tokens that the child used
		 * @param durationMs     how long the child ran, in milliseconds
		 */
		public record Usage(long subagentTokens, long durationMs)
		{
			/**
			 * Creates the usage.
			 *
			 * @param subagentTokens the tokens that the child used
			 * @param durationMs     how long the child ran, in milliseconds
			 * @throws IllegalArgumentException if an argument is negative
			 */
			public Usage
			{
				requireThat(subagentTokens, "subagentTokens").isNotNegative();
				requireThat(durationMs, "durationMs").isNotNegative();
			}
		}
	}

	/**
	 * Requires a child label to be absent or not blank.
	 *
	 * @param label the label, or {@code null}
	 * @param name  the name of the label's parameter
	 * @throws IllegalArgumentException if the label is blank
	 */
	private static void requireLabel(String label, String name)
	{
		if (label != null)
			requireThat(label, name).isNotBlank();
	}
}
