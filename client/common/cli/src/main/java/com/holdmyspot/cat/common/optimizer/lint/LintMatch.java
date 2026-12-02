package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * How a prompt test's lint record compares with the test as it is now.
 */
public sealed interface LintMatch
{
	/**
	 * Every recorded component matches and every recorded test case is still present and unchanged, so the record
	 * stays in force.
	 */
	record Matches() implements LintMatch
	{
	}

	/**
	 * Some components differ, so the test lints again.
	 *
	 * @param components the names of the components that differ, sorted, which the proposal names
	 */
	record Changed(List<String> components) implements LintMatch
	{
		/**
		 * Creates a mismatch.
		 *
		 * @param components the names of the components that differ
		 * @throws NullPointerException     if {@code components} is null
		 * @throws IllegalArgumentException if {@code components} is empty
		 */
		public Changed
		{
			requireThat(components, "components").isNotEmpty();
			components = List.copyOf(components);
		}
	}

	/**
	 * The file does not read, or has another format version, which counts as a mismatch, so the test lints again.
	 *
	 * @param reason why the file was refused, naming the file
	 */
	record Unreadable(String reason) implements LintMatch
	{
		/**
		 * Creates a mismatch.
		 *
		 * @param reason why the file was refused
		 * @throws NullPointerException     if {@code reason} is null
		 * @throws IllegalArgumentException if {@code reason} is blank
		 */
		public Unreadable
		{
			requireThat(reason, "reason").isNotBlank();
		}
	}
}
