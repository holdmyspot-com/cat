package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The lint trials of a prompt test: one {@link LintRole#INCUMBENT incumbent} trial and one
 * {@link LintRole#CONTROL control} trial of each test case of both parts, except the test cases that a new held-out
 * set added. A trial's position names it among the test's lint trials: the test case's index times two, plus one for
 * the control trial.
 */
public final class LintPlan
{
	/**
	 * Prevents instantiation.
	 */
	private LintPlan()
	{
	}

	/**
	 * Returns the test cases that a prompt test's lint trials run.
	 *
	 * @param test  the prompt test
	 * @param added the test cases that a new held-out set added to the test, which lint trials never run
	 * @return every other test case of the test, of both parts, in the order of its values file
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static List<TestCase> testCases(PromptTest test, Collection<TestCase> added)
	{
		requireThat(test, "test").isNotNull();
		requireThat(added, "added").isNotNull();
		Set<TestCase> skipped = new HashSet<>(added);
		List<TestCase> testCases = new ArrayList<>();
		for (TestCase testCase : test.allTestCases())
		{
			if (!skipped.contains(testCase))
				testCases.add(testCase);
		}
		return List.copyOf(testCases);
	}

	/**
	 * Returns the number of lint trials of a number of test cases.
	 *
	 * @param testCases the number of test cases
	 * @return two trials per test case
	 * @throws IllegalArgumentException if {@code testCases} is negative
	 */
	public static int trialCount(int testCases)
	{
		requireThat(testCases, "testCases").isNotNegative();
		return 2 * testCases;
	}

	/**
	 * Returns the position of a lint trial.
	 *
	 * @param index the index of the trial's test case among the test cases that the test's lint trials run
	 * @param role  what the trial runs on
	 * @return the position
	 * @throws NullPointerException     if {@code role} is null
	 * @throws IllegalArgumentException if {@code index} is negative
	 */
	public static int position(int index, LintRole role)
	{
		requireThat(index, "index").isNotNegative();
		requireThat(role, "role").isNotNull();
		return 2 * index + role.ordinal();
	}

	/**
	 * Returns the index of a lint trial's test case among the test cases that the test's lint trials run.
	 *
	 * @param position the trial's position
	 * @return the index
	 * @throws IllegalArgumentException if {@code position} is negative
	 */
	public static int testCaseIndex(int position)
	{
		requireThat(position, "position").isNotNegative();
		return position / 2;
	}

	/**
	 * Returns what a lint trial runs on.
	 *
	 * @param position the trial's position
	 * @return the role
	 * @throws IllegalArgumentException if {@code position} is negative
	 */
	public static LintRole role(int position)
	{
		requireThat(position, "position").isNotNegative();
		return LintRole.values()[position % 2];
	}
}
