package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.execution.LintResult;
import com.holdmyspot.cat.common.optimizer.report.LintReport;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Shows how far lint got with a campaign that waits for its first confirmation, as {@code status} and each summary
 * show it.
 * <p>
 * <b>Thread Safety:</b> This class is stateless.
 */
public final class LintStatus
{
	/**
	 * Prevents instantiation.
	 */
	private LintStatus()
	{
	}

	/**
	 * Returns the report of a lint state.
	 *
	 * @param lint     the lint state
	 * @param paused   {@code true} if lint paused for the user's choice
	 * @param replaced the number of held-out test cases that new ones replaced, over every test
	 * @return the report
	 * @throws NullPointerException     if {@code lint} is null
	 * @throws IllegalArgumentException if {@code replaced} is negative
	 */
	public static LintReport of(LintState lint, boolean paused, int replaced)
	{
		requireThat(lint, "lint").isNotNull();
		Set<String> ids = new TreeSet<>(lint.failures().keySet());
		ids.addAll(lint.trials().keySet());
		ids.addAll(lint.passed());
		ids.addAll(lint.changed().keySet());
		List<LintReport.Test> tests = new ArrayList<>();
		for (String test : ids)
			tests.add(test(lint, test, paused));
		return new LintReport(tests, trialCheck(lint), replaced);
	}

	/**
	 * Returns one prompt test's lint.
	 *
	 * @param lint   the lint state
	 * @param test   the test's identifier
	 * @param paused {@code true} if lint paused for the user's choice
	 * @return the test's lint
	 */
	private static LintReport.Test test(LintState lint, String test, boolean paused)
	{
		List<String> issues = new ArrayList<>();
		Optional<TestLint> open = lint.open(test);
		if (open.isPresent())
		{
			for (LintFailure failure : open.get().failures())
				issues.add("the " + failure.check() + " check failed: " + failure.evidence());
			for (LintFinding finding : open.get().findings())
			{
				String kind = "flag";
				if (finding.isFailure())
					kind = "failure";
				issues.add("lint trials " + kind + " on assertion `" + finding.assertionId() + "`: " +
					finding.reason());
			}
		}
		LintResult trials = lint.trials().get(test);
		int decided = 0;
		int total = 0;
		if (trials != null)
		{
			decided = trials.decided();
			total = trials.trialCount();
		}
		int round = 0;
		LintReport.Stage stage;
		if (lint.passed().contains(test) && lint.pending().stream().noneMatch(ended -> ended.test().equals(test)))
		{
			if (List.of().equals(lint.changed().get(test)))
				stage = LintReport.Stage.UNCHANGED;
			else
				stage = LintReport.Stage.PASSED;
		}
		else if (paused)
			stage = LintReport.Stage.PAUSED;
		else if (open.isPresent())
		{
			stage = LintReport.Stage.REPAIRING;
			round = lint.repair().nextRound();
		}
		else if (trials != null && !trials.isFinished())
			stage = LintReport.Stage.TRIALS;
		else
			stage = LintReport.Stage.CHECKING;
		List<LintReport.Change> changes = new ArrayList<>();
		for (LintRevision revision : lint.revisions())
		{
			if (revision.test().equals(test))
				changes.add(new LintReport.Change(revision.round(), revision.cause(), revision.difference()));
		}
		return new LintReport.Test(test, stage, round, decided, total, issues, changes);
	}

	/**
	 * Returns the state of the check, for the whole proposal, that its lint trials can run.
	 *
	 * @param lint the lint state
	 * @return the state
	 */
	private static LintReport.TrialCheck trialCheck(LintState lint)
	{
		if (lint.trialCheck().isEmpty())
			return LintReport.TrialCheck.PASSED;
		List<String> failures = new ArrayList<>();
		for (TrialCheckFailure failure : lint.trialCheck())
			failures.add(failure.evidence());
		int round = 0;
		// Until the round is announced, the user has not been told that the contract author repairs the failures
		if (lint.announced())
			round = lint.repair().nextRound();
		return new LintReport.TrialCheck(failures, round);
	}
}
