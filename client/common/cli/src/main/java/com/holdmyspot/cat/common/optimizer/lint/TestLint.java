package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * What lint found about one prompt test that a repair round repairs.
 *
 * @param test     the prompt test
 * @param failures the test's lint check failures
 * @param findings the test's lint trial findings
 */
public record TestLint(String test, List<LintFailure> failures, List<LintFinding> findings)
{
	/**
	 * Creates what lint found about a test.
	 *
	 * @param test     the prompt test
	 * @param failures the test's lint check failures
	 * @param findings the test's lint trial findings
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code test} is blank, a failure concerns another test, or the test has no
	 *                                  failure and no finding
	 */
	public TestLint
	{
		requireThat(test, "test").isNotBlank();
		failures = List.copyOf(failures);
		for (LintFailure failure : failures)
			requireThat(failure.testId(), "failure.testId()").isEqualTo(test, "test");
		findings = List.copyOf(findings);
		if (failures.isEmpty() && findings.isEmpty())
			throw new IllegalArgumentException("Test `" + test + "` has no lint failure or finding to repair");
	}

	/**
	 * Indicates whether the test failed a check or has a failure among its findings, which only a correction
	 * repairs.
	 *
	 * @return {@code true} if a sound report of the test is refused
	 */
	public boolean hasFailure()
	{
		return !failures.isEmpty() || findings.stream().anyMatch(LintFinding::isFailure);
	}
}
