package com.holdmyspot.cat.codex.policy;

import java.util.List;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * A command-line option of Codex, with the number of values that it takes and what it changes.
 *
 * @param names  the spellings of the option, such as {@code -p} and {@code --profile}
 * @param arity  the number of values that the option takes
 * @param effect what the option changes
 */
record CodexOption(List<String> names, Arity arity, Effect effect)
{
	/**
	 * The number of values that an option takes.
	 */
	enum Arity
	{
		/**
		 * The option takes no value.
		 */
		FLAG,
		/**
		 * The option takes one value.
		 */
		VALUE,
		/**
		 * The option takes one or more values, up to the next option.
		 */
		VALUES
	}

	/**
	 * What an option changes.
	 */
	enum Effect
	{
		/**
		 * Nothing that decides the sandbox.
		 */
		NONE,
		/**
		 * Overrides a configuration setting with its {@code key=value}.
		 */
		OVERRIDE,
		/**
		 * Turns a feature on.
		 */
		ENABLE,
		/**
		 * Turns a feature off.
		 */
		DISABLE,
		/**
		 * Selects a configuration profile.
		 */
		PROFILE,
		/**
		 * Chooses the sandbox mode.
		 */
		SANDBOX_MODE,
		/**
		 * Adds a folder that commands may write.
		 */
		ADD_DIRECTORY,
		/**
		 * Chooses the {@code workspace-write} sandbox, with approvals that Codex decides itself.
		 */
		APPROVE_FOR_ME,
		/**
		 * Runs commands without a sandbox.
		 */
		BYPASS,
		/**
		 * Skips the user's configuration file.
		 */
		IGNORE_USER_CONFIG,
		/**
		 * Runs the session against a remote server, whose sandbox CAT cannot read.
		 */
		REMOTE_SERVER
	}

	/**
	 * Creates an option.
	 *
	 * @param names  the spellings of the option
	 * @param arity  the number of values that the option takes
	 * @param effect what the option changes
	 * @throws NullPointerException     if any of the arguments are null, or {@code names} contains null
	 * @throws IllegalArgumentException if {@code names} is empty
	 */
	CodexOption
	{
		requireThat(names, "names").isNotEmpty();
		requireThat(arity, "arity").isNotNull();
		requireThat(effect, "effect").isNotNull();
		names = List.copyOf(names);
	}
}
