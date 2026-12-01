package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * What an installer that runs from a version folder does with an install: it completes the install itself, or it
 * hands the install to a copy of the newer installer, which runs every step of it.
 */
public sealed interface Preparation permits Preparation.Completed, Preparation.HandOff
{
	/**
	 * The installer completed the install itself: it found its build active, or it refused or failed before it placed
	 * a copy.
	 *
	 * @param result the install's outcome
	 */
	record Completed(UpdateResult result) implements Preparation
	{
		/**
		 * Creates the outcome.
		 *
		 * @param result the install's outcome
		 * @throws NullPointerException if {@code result} is null
		 */
		public Completed
		{
			requireThat(result, "result").isNotNull();
		}
	}

	/**
	 * The installer hands the install to a copy of the newer installer.
	 *
	 * @param copy     the copy, which the caller runs and then closes
	 * @param warnings the sentences about what did not go as intended before the copy runs, such as that the kept
	 *                 copy of the release was used because the release source could not be reached
	 */
	record HandOff(InstallerCopy copy, List<String> warnings) implements Preparation
	{
		/**
		 * Creates the hand-off.
		 *
		 * @param copy     the copy, which the caller runs and then closes
		 * @param warnings the sentences about what did not go as intended before the copy runs
		 * @throws NullPointerException if any of the arguments are null
		 */
		public HandOff
		{
			requireThat(copy, "copy").isNotNull();
			requireThat(warnings, "warnings").isNotNull();
			warnings = List.copyOf(warnings);
		}
	}
}
