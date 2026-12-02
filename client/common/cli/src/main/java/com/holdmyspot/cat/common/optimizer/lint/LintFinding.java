package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * A probable defect of a prompt test that its lint trials show. A failure is a defect of the test; a flag is probably
 * one, and the contract author can instead report the test sound.
 *
 * @param kind        what the trials show
 * @param assertionId the assertion that the finding is about, or an empty string if it is about no one assertion
 * @param trials      the positions of the lint trials that show it, in order
 * @param reason      what the trials show, for the contract author and the user. It names no part.
 */
public record LintFinding(Kind kind, String assertionId, List<Integer> trials, String reason)
{
	/**
	 * Creates a finding.
	 *
	 * @param kind        what the trials show
	 * @param assertionId the assertion that the finding is about, or an empty string if it is about no one assertion
	 * @param trials      the positions of the lint trials that show it, in order
	 * @param reason      what the trials show
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code trials} is empty or {@code reason} is blank
	 */
	public LintFinding
	{
		requireThat(kind, "kind").isNotNull();
		requireThat(assertionId, "assertionId").isNotNull();
		requireThat(trials, "trials").isNotEmpty();
		requireThat(reason, "reason").isNotBlank();
		trials = List.copyOf(trials);
	}

	/**
	 * Indicates whether the finding is a failure of the test, which the contract author must repair, rather than a flag,
	 * which the contract author can report sound.
	 *
	 * @return {@code true} for a failure
	 */
	public boolean isFailure()
	{
		return kind.isFailure();
	}

	/**
	 * What lint trials show about a prompt test.
	 */
	public enum Kind
	{
		/**
		 * A failure: a built-in tool cannot decide an assertion on the trial's record.
		 */
		UNDECIDABLE_TOOL,
		/**
		 * A flag: an effect assertion passed every control trial that decided it, at least one, although the control
		 * trials run without the target prompt that the assertion needs.
		 */
		PASSES_WITHOUT_PROMPT,
		/**
		 * A flag: an assertion failed every lint trial that decided it, at least one, incumbent and control alike.
		 */
		NEVER_PASSES;

		/**
		 * Indicates whether the finding is a failure of the test rather than a flag.
		 *
		 * @return {@code true} for {@link #UNDECIDABLE_TOOL}
		 */
		public boolean isFailure()
		{
			return switch (this)
			{
				case UNDECIDABLE_TOOL -> true;
				case PASSES_WITHOUT_PROMPT, NEVER_PASSES -> false;
			};
		}
	}
}
