package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Replaced;
import com.holdmyspot.cat.common.optimizer.contract.Split;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.execution.LintResult;
import com.holdmyspot.cat.common.optimizer.execution.LintTrial;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The new test cases that replace the held-out ones that lint trials ran. A lint trial's agent and judge read a test
 * case's input and the reply to it, so a held-out test case that a lint trial ran no longer withholds anything from
 * the contract author, who reads lint evidence while it repairs the test. Once the test passes lint, one contract
 * author session writes new test cases for every such test. The test's earlier test cases all count as development
 * from then on, and the new ones are split like any others.
 * <p>
 * <b>Thread Safety:</b> This class is stateless and thread-safe.
 */
public final class FreshHeldOut
{
	/**
	 * Prevents instantiation.
	 */
	private FreshHeldOut()
	{
	}

	/**
	 * Returns the tests that need new test cases: those whose lint trials ran at least one held-out test case. A test
	 * that a matching lint record skipped ran no trial and so needs none, and neither does a test whose trials ran
	 * development test cases only.
	 *
	 * @param contract   the contract whose tests passed lint
	 * @param lintTrials the lint results of the tests whose lint trials ran, by test identifier. A test that a
	 *                   matching lint record skipped has no entry.
	 * @return the identifiers of the tests that need new test cases, in the order of the contract's tests
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code lintTrials} holds a test that {@code contract} does not
	 */
	public static List<String> affected(Contract contract, Map<String, LintResult> lintTrials)
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(lintTrials, "lintTrials").isNotNull();
		for (String id : lintTrials.keySet())
		{
			if (contract.findTest(id).isEmpty())
				throw new IllegalArgumentException("The contract has no prompt test `" + id + "`");
		}
		Split split = contract.split();
		List<String> affected = new ArrayList<>();
		for (PromptTest test : contract.tests())
		{
			LintResult result = lintTrials.get(test.id());
			if (result == null)
				continue;
			Set<TestCase> heldOut = new HashSet<>(split.testCases(test, Part.HELD_OUT));
			for (LintTrial trial : result.trials())
			{
				if (heldOut.contains(trial.testCase()))
				{
					affected.add(test.id());
					break;
				}
			}
		}
		return List.copyOf(affected);
	}

	/**
	 * Returns the test cases that new sets added, which lint trials never run.
	 *
	 * @param contract the contract
	 * @param replaced the earlier test cases that each new set replaced, by test identifier
	 * @return the test cases that each of those tests holds besides its earlier ones, by test identifier. Pass each
	 *   set to {@link LintPlan#testCases}.
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code replaced} holds a test that {@code contract} does not
	 */
	public static Map<String, Set<TestCase>> added(Contract contract, Map<String, Replaced> replaced)
	{
		requireThat(contract, "contract").isNotNull();
		requireThat(replaced, "replaced").isNotNull();
		Map<String, Set<TestCase>> added = new LinkedHashMap<>();
		for (PromptTest test : contract.tests())
		{
			Replaced entry = replaced.get(test.id());
			if (entry == null)
				continue;
			Set<TestCase> earlier = new HashSet<>(entry.earlier());
			Set<TestCase> testCases = new LinkedHashSet<>();
			for (TestCase testCase : test.allTestCases())
			{
				if (!earlier.contains(testCase))
					testCases.add(testCase);
			}
			added.put(test.id(), testCases);
		}
		for (String id : replaced.keySet())
		{
			if (!added.containsKey(id))
				throw new IllegalArgumentException("The contract has no prompt test `" + id + "`");
		}
		return added;
	}

	/**
	 * Runs the checks that run no trial on a contract whose tests hold new sets: held-out secrecy, staging, assertion
	 * preparation and sufficiency. A failure of a test goes to a lint repair round. The judged checks do not run
	 * again, because a new set changes no assertion.
	 *
	 * @param checks   the checks
	 * @param contract the contract with the new sets
	 * @param layout   where the campaign keeps held-out content
	 * @return the outcome of the checks
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static LintOutcome check(LintChecks checks, Contract contract, HeldOutLayout layout)
	{
		requireThat(checks, "checks").isNotNull();
		requireThat(contract, "contract").isNotNull();
		requireThat(layout, "layout").isNotNull();
		Set<String> tests = new HashSet<>();
		for (PromptTest test : contract.tests())
			tests.add(test.id());
		return checks.run(contract, tests, _ -> List.of(), layout);
	}
}
