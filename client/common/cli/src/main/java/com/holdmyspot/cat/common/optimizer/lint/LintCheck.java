package com.holdmyspot.cat.common.optimizer.lint;

/**
 * A check of a prompt test that lint runs without a trial, and whose failure belongs to the test.
 */
public enum LintCheck
{
	/**
	 * The evaluator's verdicts on the test's assertion examples, and the review of its assertion declarations.
	 */
	EVALUATED_ASSERTIONS("assertion examples"),
	/**
	 * Staging of each test case as a trial's workspace.
	 */
	STAGING("staging"),
	/**
	 * Acceptance of each test case's values by the built-in tools, and rendering of the evaluator prompts.
	 */
	ASSERTION_PREPARATION("assertion preparation"),
	/**
	 * Enough distinct expected outcomes and boundary classes in the held-out part for a verdict.
	 */
	SUFFICIENCY("sufficiency"),
	/**
	 * Validation of the new test cases that replace the held-out ones that lint trials ran.
	 */
	NEW_TEST_CASES("new test cases");

	private final String label;

	/**
	 * Creates a check.
	 *
	 * @param label the name that a notice shows
	 */
	LintCheck(String label)
	{
		this.label = label;
	}

	/**
	 * Returns the name that a notice shows. It names no part of the split, because the contract author reads it.
	 *
	 * @return the name
	 */
	@Override
	public String toString()
	{
		return label;
	}
}
