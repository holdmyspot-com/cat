package com.holdmyspot.cat.common.optimizer.lint;

/**
 * What a lint trial runs on. Each linted test case has one trial of each role: the incumbent trial shows whether an
 * assertion can pass with the target prompt, and the control trial whether an effect assertion passes without it.
 */
public enum LintRole
{
	/**
	 * The trial runs on the incumbent, the project as the campaign found it.
	 */
	INCUMBENT,
	/**
	 * The trial runs on the control source: the incumbent with the target prompt file emptied and its dependents
	 * removed.
	 */
	CONTROL
}
