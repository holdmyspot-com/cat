package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * A prompt test's failure of one lint check, which goes to the contract author to repair.
 *
 * @param testId   the failing test
 * @param check    the check that the test failed
 * @param evidence what the check found, without the name of any part of the split
 */
public record LintFailure(String testId, LintCheck check, String evidence)
{
	/**
	 * Creates a failure.
	 *
	 * @param testId   the failing test
	 * @param check    the check that the test failed
	 * @param evidence what the check found
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code testId} or {@code evidence} are blank
	 */
	public LintFailure
	{
		requireThat(testId, "testId").isNotBlank();
		requireThat(check, "check").isNotNull();
		requireThat(evidence, "evidence").isNotBlank();
	}

	/**
	 * Returns the failure as a notice shows it.
	 *
	 * @return the test, the check and the evidence
	 */
	public String message()
	{
		return "Prompt test `" + testId + "` failed " + check + ": " + evidence;
	}
}
