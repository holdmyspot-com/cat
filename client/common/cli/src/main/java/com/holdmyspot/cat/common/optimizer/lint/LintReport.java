package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What the checks that run no trial found in one pass over a contract's prompt tests.
 *
 * @param failures the failures, in the order of the contract's tests and then of the checks
 */
public record LintReport(List<LintFailure> failures)
{
	/**
	 * Creates a report.
	 *
	 * @param failures the failures
	 * @throws NullPointerException if {@code failures} is null
	 */
	public LintReport
	{
		requireThat(failures, "failures").isNotNull();
		failures = List.copyOf(failures);
	}

	/**
	 * Returns the failures of one test.
	 *
	 * @param testId the test
	 * @return the test's failures, empty if it passed every check
	 * @throws NullPointerException if {@code testId} is null
	 */
	public List<LintFailure> failures(String testId)
	{
		requireThat(testId, "testId").isNotNull();
		return failures.stream().filter(failure -> failure.testId().equals(testId)).toList();
	}

	/**
	 * Returns the tests that failed a check, which get no lint trial until they are repaired.
	 *
	 * @return the test IDs, in the order of their first failure
	 */
	public Set<String> failedTests()
	{
		return failures.stream().map(LintFailure::testId).collect(Collectors.toCollection(LinkedHashSet::new));
	}
}
